package com.kuryelog.app.map

import android.content.Context
import android.os.SystemClock
import com.kuryelog.app.core.Store
import com.kuryelog.logic.orders.dataset.BetweenOrders
import com.kuryelog.logic.orders.dataset.DailyLogSecret
import com.kuryelog.logic.orders.dataset.DatasetContract
import com.kuryelog.logic.orders.dataset.DatasetFiles
import com.kuryelog.logic.orders.dataset.DatasetManual
import com.kuryelog.logic.orders.dataset.DatasetPack
import com.kuryelog.logic.orders.dataset.DatasetRecorder
import com.kuryelog.logic.orders.dataset.DatasetShifts
import com.kuryelog.logic.orders.dataset.DayLogSnapshot
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.time.ZoneId
import kotlinx.coroutines.launch

/**
 * Teklif veri seti Android çalışma zamanı (Y19; MAP.md 13.6–13.8, 13.11): kök `files/TeklifVeriSeti/`, gün toplama `:core` kilidi altında dondurulan gün klasörü
 * kopyasından ([DayLogSnapshot.copyPrefix]) `rawstats/` + `feed-manifest.json` + mühür + ZIP (`WEEM_teklif_<klasör>.zip`). Tek kilit; gün sınırı telefon saat dilimi.
 */
class AppDatasetRuntime(private val ctx: Context) : DatasetRuntime {
    private val app = ctx.applicationContext
    private val root = File(app.filesDir, "TeklifVeriSeti")
    private val zone: ZoneId get() = ZoneId.systemDefault()

    override suspend fun list(): List<DatasetDayInfo> = synchronized(LOCK) {
        root.mkdirs()
        DatasetPack.list(root, zone, System.currentTimeMillis()).map { info(it) }
    }

    override suspend fun collect(day: String) {
        synchronized(LOCK) {
            root.mkdirs()
            val frozen = File(app.cacheDir, "dataset-source-${System.nanoTime()}")
            try {
                freeze(day, frozen)
                val secret = DailyLogSecret(File(app.noBackupFilesDir, "economics-day-secrets-v3")).forDay(day)
                DatasetPack.collect(root, frozen, day, secret, versionName(), versionCode(), zone, System.currentTimeMillis(), SystemClock.elapsedRealtimeNanos())
            } finally {
                frozen.deleteRecursively()
            }
        }
    }

    /** Gün klasörünün izinli dosyalarının açık tanıtıcıları ve boyları kilit altında alınır; kopya kilit dışında yalnız o boy kadar (yarım satır, sonraki eklemeler yok). */
    private fun freeze(day: String, target: File) {
        DatasetContract.date(day)
        check(target.mkdirs())
        val frozen = ArrayList<Triple<String, FileInputStream, Long>>()
        try {
            Store.locked(app) {
                check(!Store.importing)
                val source = File(Store.logsRoot(app), day)
                for (f in source.listFiles().orEmpty()) {
                    if (f.isFile && f.name in DayLogSnapshot.names && f.canonicalFile.parentFile == source.canonicalFile) frozen.add(Triple(f.name, FileInputStream(f), f.length()))
                }
            }
            for ((name, input, length) in frozen) File(target, name).outputStream().use { DayLogSnapshot.copyPrefix(input, it, length) }
        } finally {
            frozen.forEach { runCatching { it.second.close() } }
        }
    }

    /** Paylaşmadan önce yeniden mühür (seçilen ekler ve canlı satırlarla hash'ler uyuşsun); ZIP dosyasını döner. */
    fun reseal(day: String): File = synchronized(LOCK) {
        DatasetContract.date(day)
        val dir = File(root, DatasetContract.folder(day))
        require(dir.isDirectory)
        File(DatasetPack.seal(root, dir, day, versionName(), versionCode(), zone, System.currentTimeMillis(), SystemClock.elapsedRealtimeNanos()).getString("zip"))
    }

    /** S48-2: mühürlü (toplama tamam + ZIP) günler. */
    fun sealedDays(): Set<String> = synchronized(LOCK) {
        root.mkdirs()
        DatasetPack.list(root, zone, System.currentTimeMillis()).filter { it.optBoolean("collectionComplete") && !it.isNull("zip") }.map { it.getString("day") }.toSet()
    }

    /** S48-2: en son toplanan (tamamlanmış) gün ya da null. */
    fun lastCollectedDay(): String? = synchronized(LOCK) {
        root.mkdirs()
        DatasetPack.list(root, zone, System.currentTimeMillis()).firstOrNull { it.optBoolean("collectionComplete") }?.getString("day")
    }

    /** S48-2: gün günlüğü klasörü olan günler (`YYYY-MM-DD`). */
    fun logDays(): List<String> = Store.logsRoot(app).listFiles().orEmpty().filter { it.isDirectory }.map { it.name }

    /** `shifts.jsonl`: vardiyanın değdiği her güne bir satır (açıkken bitiş null). */
    fun writeShift(startMs: Long, endMs: Long?) = synchronized(LOCK) {
        val row = DatasetShifts.row(startMs, endMs, System.currentTimeMillis(), SystemClock.elapsedRealtimeNanos()) ?: return@synchronized
        for (d in DatasetShifts.days(startMs, endMs, zone)) DatasetFiles.append(root, d, DatasetShifts.FILE, JSONObject(row.toString()))
    }

    /** Canlı teklif satırları (`yolgo-live.jsonl`). */
    fun appendLive(day: String, rows: List<JSONObject>) = synchronized(LOCK) {
        for (r in rows) DatasetFiles.append(root, day, DatasetRecorder.FILE, r)
    }

    /** S48-11: siparişler arası satır (`between.jsonl`, bitiş gününün klasörü). */
    fun appendBetween(day: String, row: JSONObject) = synchronized(LOCK) { DatasetFiles.append(root, day, BetweenOrders.FILE, row) }

    /** S48-11: açık aralığın kalıcı durumu (`.between-open.json`, kökte; mühre girmez); null → silinir. */
    fun saveBetweenOpen(raw: String?) = synchronized(LOCK) {
        root.mkdirs()
        val file = File(root, BetweenOrders.OPEN_FILE)
        if (raw == null) { file.delete(); return@synchronized }
        val temp = File(root, BetweenOrders.OPEN_FILE + ".tmp")
        temp.writeText(raw)
        if (!temp.renameTo(file)) { file.delete(); temp.renameTo(file) }
    }

    fun readBetweenOpen(): String? = synchronized(LOCK) { File(root, BetweenOrders.OPEN_FILE).takeIf { it.isFile }?.let { runCatching { it.readText() }.getOrNull() } }

    /** Elle ekleme (MAP.md 13.9): yapılandırılmış satır ya da seçilen görüntünün opak kopyası + satırı. */
    fun addManual(day: String, row: JSONObject) = synchronized(LOCK) { DatasetFiles.append(root, day, DatasetManual.FILE, row) }

    fun copyScreenshot(day: String, kind: String, uri: android.net.Uri) {
        DatasetContract.date(day)
        require(kind in DatasetManual.SCREENSHOT_KINDS)
        val mime = app.contentResolver.getType(uri)
        require(mime?.startsWith("image/") == true)
        synchronized(LOCK) {
            val dir = DatasetFiles.day(root, day)
            val path = DatasetManual.attachmentPath(kind, java.util.UUID.randomUUID().toString(), mime)
            val temp = File(dir, ".image-${java.util.UUID.randomUUID()}.tmp")
            try {
                app.contentResolver.openInputStream(uri)!!.use { input -> temp.outputStream().buffered().use { input.copyTo(it) } }
                val file = File(dir, path)
                file.parentFile!!.mkdirs()
                check(temp.renameTo(file))
                DatasetFiles.append(root, day, DatasetManual.FILE, DatasetManual.screenshotRow(kind, path, mime!!, System.currentTimeMillis(), SystemClock.elapsedRealtimeNanos()))
            } finally {
                temp.delete()
            }
        }
    }

    private fun info(j: JSONObject): DatasetDayInfo {
        val offers = j.getJSONObject("offers")
        val m = j.getJSONObject("matching")
        fun ratio(k: String) = if (j.isNull(k)) null else j.getDouble(k)
        val missing = j.getJSONArray("missingManual")
        return DatasetDayInfo(
            day = j.getString("day"), folder = j.getString("folder"), wolt = offers.optInt("wolt"), bolt = offers.optInt("bolt"),
            matched = m.optInt("matched"), onlyDayLog = m.optInt("onlyRawstats"), onlyLive = m.optInt("onlyYolgo"),
            routeComputedRatio = ratio("routeComputedRatio"), emptyFieldRatio = ratio("emptyFieldRatio"), scooterCoverageRatio = ratio("scooterCoverageRatio"),
            collectionComplete = j.optBoolean("collectionComplete"), missingManual = (0 until missing.length()).map { missing.getString(it) },
        )
    }

    private fun versionName(): String = runCatching { app.packageManager.getPackageInfo(app.packageName, 0).versionName }.getOrNull().orEmpty()

    @Suppress("DEPRECATION")
    private fun versionCode(): Long = runCatching { app.packageManager.getPackageInfo(app.packageName, 0).let { if (android.os.Build.VERSION.SDK_INT >= 28) it.longVersionCode else it.versionCode.toLong() } }.getOrDefault(0L)

    companion object {
        private val LOCK = Any()
    }
}

/**
 * Teklif veri seti kaydı (Y19; MAP.md 13.3–13.5, 13.11): vardiya açıkken saniyelik tik teklif durumunu [DatasetRecorder]'a verir (okuma/yoklama yok), satırlar
 * `yolgo-live.jsonl`'a eklenir; vardiya açılınca/kapanınca `shifts.jsonl` satırları, kapanışta her gün için toplama ve mühür (hata ötekini durdurmaz).
 */
object DatasetRecording {
    private val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO)
    @Volatile private var started = false

    // S48-11 siparişler arası kayıt (`between.jsonl`): tek kilit altında durum makinesi; açık aralık 30 sn'de bir `.between-open.json`'a.
    private val between = BetweenOrders { ZoneId.systemDefault() }
    private val betweenLock = Any()
    private var betweenRestored = false
    private var betweenSavedAt = 0L
    private var betweenWasOpen = false
    /** Biten vardiyanın başlangıcı: kapanış ile `ShiftHub`'ın kapanması arasındaki tik yeni aralık açmasın. */
    private var betweenEndedShift: Long? = null

    fun start(app: Context) {
        if (started) return
        started = true
        val rt = AppDatasetRuntime(app)
        val recorder = com.kuryelog.logic.orders.dataset.DatasetRecorder({ ZoneId.systemDefault() }, { MapSettingsRepo.settings(app).value.region })
        scope.launch {
            var openFor: Long? = null
            com.kuryelog.app.core.ShiftHub.state.collect { s ->
                val start = s.startedAtMs
                if (s.active && start != null && openFor != start) {
                    openFor = start
                    runCatching { rt.writeShift(start, null) }
                }
                if (!s.active) openFor = null
                com.kuryelog.app.core.Ticker.poke() // vardiya açıldı/kapandı: saat yüklemi değişti
            }
        }
        // S48-2 (a): açılışta kaçan günleri (bugün hariç, mühürlüler atlanır) arka planda topla; hata ötekini durdurmaz.
        scope.launch {
            runCatching {
                val today = com.kuryelog.logic.orders.dataset.DatasetContract.day(System.currentTimeMillis(), ZoneId.systemDefault())
                for (d in com.kuryelog.logic.orders.dataset.DatasetCatchUp.pending(rt.logDays(), rt.sealedDays(), today)) runCatching { rt.collect(d) }
            }
        }
        // S47 A2: süreçteki ortak 1 sn'lik saat; vardiya açıkken ya da (S48-2 b) vardiya kapalı ama Wolt/Bolt çevrimiçiyken.
        scope.launch { runCatching { synchronized(betweenLock) { restoreBetween(rt) } } }
        com.kuryelog.app.core.Ticker.shared.register("between", active = { betweenOn(app) }, run = { scope.launch { it() } }) {
            if (!betweenOn(app)) return@register
            runCatching { synchronized(betweenLock) { tickBetween(app, rt, recorder) } }
        }
        com.kuryelog.app.core.Ticker.shared.register("dataset", active = { recordingOn(app) }, run = { scope.launch { it() } }) {
            if (!recordingOn(app)) return@register
            runCatching {
                val now = System.currentTimeMillis()
                val offers = com.kuryelog.app.orders.Orders.flow(app).exportableOffers(now)
                val fix = NavRuntime.get(app).lastFix?.takeIf { f -> now - f.atMs in -5_000..30_000 && f.accuracyM in 0.0..65.0 }
                val courier = fix?.let { f -> com.kuryelog.logic.orders.dataset.DatasetContract.point(f.lat, f.lon) }
                val (day, rows) = recorder.rows(offers, now, SystemClock.elapsedRealtimeNanos(), SystemClock.elapsedRealtime(), courier, com.kuryelog.app.orders.Orders.weather.current())
                if (rows.isNotEmpty()) rt.appendLive(day, rows)
            }
        }
    }

    /**
     * S48-11: vardiya açıkken ve bu telefon Receiver değilken (2 telefon: sonra; Receiver'da sipariş yok → tek uzun aralık yazılmasın). Provider'da
     * `lastFix` yoksa satır konumsuz yazılır.
     */
    private fun betweenOn(app: Context): Boolean = com.kuryelog.app.core.ShiftHub.state.value.active &&
        com.kuryelog.app.link.LinkHub.role.value != com.kuryelog.logic.link.LinkRole.RECEIVER

    /** Süreç açılışı: kalan açık aralık `gap` ile kapanır (bir kez). Çağıran [betweenLock] altında. */
    private fun restoreBetween(rt: AppDatasetRuntime) {
        if (betweenRestored) return
        betweenRestored = true
        between.restore(rt.readBetweenOpen(), System.currentTimeMillis(), SystemClock.elapsedRealtimeNanos())?.let { (d, r) -> rt.appendBetween(d, r) }
        rt.saveBetweenOpen(null)
    }

    private fun tickBetween(app: Context, rt: AppDatasetRuntime, recorder: DatasetRecorder) {
        restoreBetween(rt)
        val shift = com.kuryelog.app.core.ShiftHub.state.value
        if (shift.startedAtMs != null && shift.startedAtMs == betweenEndedShift) return
        val now = System.currentTimeMillis()
        val mono = SystemClock.elapsedRealtimeNanos()
        val probe = com.kuryelog.app.orders.Orders.flow(app).betweenProbe(now)
        val fix = NavRuntime.get(app).lastFix?.let { BetweenOrders.Fix(it.atMs, it.lat, it.lon, it.accuracyM, it.speedMps) }
        val home = com.kuryelog.app.core.Home.point(app)?.let { it.lat to it.lon }
        val accepted = probe.accepted?.let { o ->
            recorder.feedOffer(o)?.let { DatasetContract.offer(it, now, mono, null, MapSettingsRepo.settings(app).value.region, ZoneId.systemDefault()) }
        }
        val sample = BetweenOrders.Sample(now, mono, probe.busy, probe.online, fix, probe.boostPct, com.kuryelog.app.orders.Orders.weather.current(),
            DayRuntime.get(app).homeReturning(), probe.offersSeen, home, shift.startedAtMs)
        between.tick(sample, probe.lastEnded, accepted)?.let { (d, r) -> rt.appendBetween(d, r) }
        val open = between.isOpen
        if (open != betweenWasOpen || (open && now - betweenSavedAt >= 30_000)) {
            betweenSavedAt = now
            betweenWasOpen = open
            rt.saveBetweenOpen(between.encode())
        }
    }

    private fun recordingOn(app: Context): Boolean = com.kuryelog.logic.orders.dataset.DatasetCatchUp.recordingOn(
        com.kuryelog.app.core.ShiftHub.state.value.active, runCatching { com.kuryelog.app.orders.Orders.flow(app).platformOnline() }.getOrDefault(false))

    /** Vardiya bitti (`ShiftMachine.Hooks.onEnd`): kapanış satırı her güne, sonra her gün için toplama (ayrı iş parçacığı; hata ötekini durdurmaz). */
    fun hooks(app: Context): com.kuryelog.logic.core.ShiftMachine.Hooks = object : com.kuryelog.logic.core.ShiftMachine.Hooks {
        override fun onEnd(startMs: Long, nowMs: Long, reason: String) {
            val rt = AppDatasetRuntime(app)
            Thread({
                // S48-11: açık aralık `shift_end` ile, mühürden önce dosyada.
                runCatching {
                    synchronized(betweenLock) {
                        betweenEndedShift = startMs
                        between.shiftEnd(nowMs, SystemClock.elapsedRealtimeNanos())?.let { (d, r) -> rt.appendBetween(d, r) }
                        betweenWasOpen = false
                        rt.saveBetweenOpen(null)
                    }
                }
                runCatching { rt.writeShift(startMs, nowMs) }
                for (d in com.kuryelog.logic.orders.dataset.DatasetShifts.days(startMs, nowMs, ZoneId.systemDefault())) {
                    runCatching { kotlinx.coroutines.runBlocking { rt.collect(d) } }
                }
            }, "weem-dataset-end").start()
        }
    }
}
