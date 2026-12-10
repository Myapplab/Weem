package com.kuryelog.app.map

import android.content.Context
import android.os.SystemClock
import com.kuryelog.app.core.ShiftHub
import com.kuryelog.logic.map.day.DayState
import com.kuryelog.logic.map.nav.NavController
import com.kuryelog.logic.map.calibration.RoadCalibrationRecord
import com.kuryelog.logic.map.nav.SurfaceInputs
import com.kuryelog.logic.map.graph.RoadGraph
import com.kuryelog.logic.map.surface.QualityBook
import com.kuryelog.logic.map.surface.QualityGate
import com.kuryelog.logic.map.surface.RawDiagnostics
import com.kuryelog.logic.map.surface.SurfaceFeed
import com.kuryelog.logic.map.surface.SurfaceFeedConfig
import com.kuryelog.logic.map.surface.SurfaceLeg
import com.kuryelog.logic.map.surface.SurfaceProcessor
import com.kuryelog.logic.map.surface.SurfaceProfile
import com.kuryelog.logic.map.surface.SurfaceRow
import com.kuryelog.logic.map.surface.SurfaceStore
import com.kuryelog.logic.map.surface.SurfaceSummary
import com.kuryelog.logic.map.surface.SurfaceView
import java.io.File
import java.util.UUID
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Y13 yüzey ve titreşim ölçümünün çalışma zamanı (A10.4b; MAP.md 9, YolGo `SurfaceController` + `TelemetryService`): gün açıkken sensörler [SurfaceSensors]
 * ile açılır, satırlar [SurfaceFeed] → [SurfaceProcessor] → [SurfaceStore] (`files/surface-v2/`). Etap kimliği [SurfaceLeg] (gün + sipariş aşaması + gerçek
 * navigasyon hedefi; rotasız sürüş "serbest" etapta). Hareket kapısı yalnız scooterla yolda giderken ölçer; yürüme, başka araç ve tekerlek dururken telefon
 * hareketi elenir. Duraklatma günün kimliğine bağlıdır. Hiçbir siparişi ilerletmez, Wolt/Bolt'a dokunmaz. Cihazda denenmedi.
 */
class SurfaceRuntime internal constructor(
    private val app: Context,
    private val nav: NavController,
    private val scope: CoroutineScope,
    private val vehicleId: () -> String,
    /** Yol adları (OSM way id → ad; boş = adsız): sokak puanı için. */
    private val names: () -> Map<Long, String>,
) {
    val store = SurfaceStore(File(app.filesDir, "surface-v2"))
    private val prefs = MapPrefsStore(app)
    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "weem-surface-io").apply { isDaemon = true } }

    private fun graph(): RoadGraph? = MapData.controller(app).state.value.graph

    /** S48-6 yol kalitesi (`files/road-quality-v1/<profil>.jsonl`): yeni profil = yeni dosya = yeni ölçek. */
    @Volatile var book: QualityBook = bookFor(store.profile.id)
        private set
    @Volatile private var gate = QualityGate(book)
    @Volatile private var measuring = false

    private fun bookFor(profileId: String) = QualityBook(File(app.filesDir, "road-quality-v1/$profileId.jsonl")).also { b -> b.onChanged { refreshSummaries() } }

    private val processor = SurfaceProcessor(
        store, ::graph, { BatteryRuntime.get(app).live.value?.scooter?.speedKmh }, quality = book,
    )
    private val feed: SurfaceFeed = SurfaceFeed(
        boot = UUID.randomUUID().toString(), emit = ::onRow, elapsedRealtimeNs = SystemClock::elapsedRealtimeNanos, utcNow = System::currentTimeMillis,
        activityAvailable = { sensors.stepsAvailable() },
    )
    private val sensors: SurfaceSensors = SurfaceSensors(app, feed)

    /** Ham tanı kaydı (A10.4c; `files/surface-raw-v2/`, son 10 dk): anahtar kapalıyken hiçbir ham örnek yazılmaz. */
    private val raw = RawDiagnostics(File(app.filesDir, "surface-raw-v2"))

    private val viewFlow = MutableStateFlow(SurfaceView())
    private val summariesFlow = MutableStateFlow<List<SurfaceSummary>>(emptyList())

    /** Hareket kapısının kararı, tamponda bekleyen ve kaydedilen pencere sayısı. */
    val view: StateFlow<SurfaceView> get() = viewFlow

    /** S48-6 kısım özetleri (5 m hücrelerden kesinleşmiş kısımlar; kitap ya da graf değişince). */
    val summaries: StateFlow<List<SurfaceSummary>> get() = summariesFlow

    /** Etiket: "smooth" (bilinen düzgün yüzey) / "rough" (bilinen bozuk yüzey) / null — kontrollü kalibrasyon; normal sürüşler referansı değiştirmez. */
    @Volatile var calibrationLabel: String? = null
        private set

    @Volatile private var day: String? = null
    @Volatile private var lastConfig: SurfaceFeedConfig? = null

    val paused: Boolean get() = processor.gate.manualPaused

    /** Ham tanı kaydı açık mı (tercih `surface.raw.debug`). */
    var rawEnabled: Boolean
        get() = prefs.getBool(RAW_DEBUG) == true
        set(on) {
            prefs.setBool(RAW_DEBUG, on)
            applyRaw()
        }

    private fun applyRaw() {
        if (!rawEnabled) { feed.rawSink = null; raw.clear(); return }
        // Yazım hatasında (disk dolu vb.) kayıt kendini kapatır; ölçüm etkilenmez.
        feed.rawSink = { s ->
            runCatching { raw.append(s.day, s.boot, s.atNs / 1_000_000, s.toJson()) }.onFailure { feed.rawSink = null; prefs.setBool(RAW_DEBUG, false); raw.close() }
        }
    }

    /** Ham kaydı JSONL olarak önbelleğe yazar; kayıt yoksa null. */
    fun exportRaw(): File? {
        val out = File(app.cacheDir, "WEEM-surface-raw-last-10-minutes.jsonl")
        return if (raw.export(out) > 0) out else null
    }

    /** Etkinlik tanıma izni verilince/geri alınınca sensörler yeniden kaydedilir (adım dedektörü izne bağlı). */
    fun motionPermissionChanged() {
        sensors.setActive(false)
        evaluate()
    }

    /** Adım dedektörü kullanılabilir mi (donanım + izin). */
    fun stepsAvailable(): Boolean = sensors.stepsAvailable()

    init {
        refreshSummaries()
        scope.launch { MapData.controller(app).state.map { it.graph }.distinctUntilChanged().collect { refreshSummaries() } }
        DayDeletionRuntime.get(app).deleteSurface = ::deleteDate
        applyRaw()
        nav.surfaceInputs = ::routeInputs
        scope.launch {
            while (isActive) {
                evaluate()
                delay(EVAL_MS)
            }
        }
    }

    /** Kayıtlı kalibrasyon sürüşleri (bozuk kayıt atlanır). */
    fun calibrationRecords(): List<RoadCalibrationRecord> =
        runCatching { RoadCalibrationService.store(app).sessions() }.getOrDefault(emptyList()).mapNotNull { runCatching { RoadCalibrationRecord.fromJson(it) }.getOrNull() }

    /**
     * Rota hesabının yüzey girdisi (S48-6): kesinleşmiş kısımlar; sokak haritası boş, `CostModel` kısmın kendi puanını kullanır.
     * Geçersiz ölçekte kısımların güveni 0: rota etkilenmez.
     */
    fun routeInputs(): SurfaceInputs {
        val pieces = summariesFlow.value
        return if (pieces.isEmpty()) SurfaceInputs.NONE else SurfaceInputs(pieces)
    }

    /** Sokak adları: kitaptaki şerit adları (graf yüklenmeden de) üstüne yol bilgisinin adları. */
    fun streetNames(): Map<Long, String> = HashMap(book.names()).also { it.putAll(names().filterValues { v -> v.isNotEmpty() }) }

    /** Kısım özetlerini arka planda yeniden kurar (kitap önbellekli; graf yoksa boş). */
    private fun refreshSummaries() {
        io.execute {
            val g = graph()
            summariesFlow.value = if (g == null) emptyList() else runCatching { book.summaries(g, store.profile) }.getOrDefault(emptyList())
        }
    }

    private fun onRow(row: SurfaceRow) {
        io.execute {
            runCatching { processor.process(listOf(row)) }
            viewFlow.value = processor.view
        }
    }

    private fun currentDay(): DayState? = DayRuntime.get(app).view.value.state.takeIf { it.active }

    /** Gün, etap, duraklama ve profil değişince hattı yeniden ayarlar; gün kapanınca sensörler kapanır. */
    @Synchronized
    private fun evaluate() {
        val d = currentDay()
        val dayId = d?.startedAtMs?.let { "yolgo-$it" }
        if (dayId != day) {
            day = dayId; calibrationLabel = null
            processor.pause(dayId != null && prefs.getString(PAUSED_DAY) == dayId)
        }
        val navState = nav.state.value
        val leg = d?.let { SurfaceLeg.actual(it, navState.activeStop, navState.hasRoute) }
        val vehicle = vehicleId()
        var profile = store.profile
        if (profile.vehicleId != vehicle) {
            // Araç değişti: yeni kurulum = yeni profil (eski ölçümler korunur).
            profile = SurfaceProfile(id = "$vehicle-${System.currentTimeMillis()}", name = "$vehicle · yeni montaj", vehicleId = vehicle)
            runCatching { store.saveProfile(profile) }
        }
        if (!book.matches(profile.id)) switchBook(profile.id)
        val config = SurfaceFeedConfig(day = dayId, leg = leg, eligible = leg != null, paused = processor.gate.manualPaused, calibrationLabel = calibrationLabel, profile = profile)
        if (config != lastConfig) {
            lastConfig = config
            feed.configure(config)
        }
        val on = dayId != null && ShiftHub.state.value.active && leg != null && !config.paused
        val want = on && gateWanted()
        sensors.setActive(want, keepOffset = on)
        val b = book
        if (measuring && !want) io.execute { b.flush() }
        measuring = want
        val now = SystemClock.elapsedRealtime()
        io.execute { runCatching { b.tick(now) } }
    }

    /** S48-6 ölçüm kapısı: önündeki yol kesinleşmişse false (sensörler ve 500 ms GPS kapanır). */
    private fun gateWanted(): Boolean {
        val g = graph()
        val m = nav.match
        val fix = nav.fix
        val fraction = if (g != null && m != null && fix != null && m.edge in 0 until g.edgeCount)
            g.nearestEdges(fix.lat, fix.lon, 30.0, accept = { it == m.edge }, limit = 1).firstOrNull()?.fraction else null
        val route = nav.state.value.plan?.legs?.flatMap { l -> l.segs.filter { !it.walk }.map { it.edge } }
            ?.fold(ArrayList<Int>()) { acc, e -> if (acc.lastOrNull() != e) acc += e; acc }
        val input = QualityGate.Input(
            nowMs = SystemClock.elapsedRealtime(), offsetReady = feed.offsetReady, fixAgeMs = fix?.let { System.currentTimeMillis() - it.atMs },
            speed = fix?.speedMps ?: 0.0, edge = m?.edge, forward = m?.forward ?: true, fraction = fraction, routeEdges = route,
        )
        val wanted = runCatching { gate.wanted(g, input) }.getOrDefault(true)
        val lane = gate.currentLane
        if (wanted && lane != null) {
            val len = gate.currentLaneLen; val name = gate.currentName; val b = book
            io.execute { runCatching { if (b.needs(lane, len, 0.0, len)) b.attempt(lane, name, len, System.currentTimeMillis()) } }
        }
        return wanted
    }

    /** Profil değişti: açık geçişler eski dosyaya kapatılır, yeni dosya yeni ölçek. */
    private fun switchBook(profileId: String) {
        val old = book
        val next = bookFor(profileId)
        book = next; gate = QualityGate(next)
        io.execute { runCatching { old.closeAll() }; processor.quality = next }
        refreshSummaries()
    }

    /** Ölçümü duraklat/sürdür (günün kimliğine bağlı; yeni gün duraklamayı taşımaz). */
    fun pause(paused: Boolean) {
        val id = day
        processor.pause(paused)
        if (paused && id != null) prefs.setString(PAUSED_DAY, id) else prefs.remove(PAUSED_DAY)
        evaluate()
    }

    /** Kontrollü kalibrasyon etiketi: "smooth", "rough" ya da null (kapalı). */
    fun setCalibrationLabel(label: String?) {
        calibrationLabel = label?.takeIf { it == "smooth" || it == "rough" }
        evaluate()
    }

    /** Montaj yönü: telefon sabit gidonda ve scooter dururken son güvenilir yönelim (dünya "yukarı" vektörü); koşul sağlanmıyorsa null. */
    fun mountCandidate(): DoubleArray? = feed.mountCandidate()

    /** "Montaj yönünü kaydet": doğrulanan yönle yeni bir kurulum profili açar (eski ölçümler korunur); doğrulanamazsa false. */
    fun saveMount(): Boolean {
        val up = mountCandidate() ?: return false
        val p = store.profile
        store.saveProfile(SurfaceProfile.fromJson(p.toJson().put("id", "${vehicleId()}-mount-${System.currentTimeMillis()}").put("mount", org.json.JSONArray(up.toList())).put("version", 1).put("bands", org.json.JSONObject())))
        evaluate()
        return true
    }

    /** Gün silindi: tampondaki ve kayıtlı o güne ait ölçümler gider. */
    fun deleteDate(date: String): Set<String> {
        val ids = runCatching { store.deleteDate(date) }.getOrDefault(emptyList())
        ids.forEach { processor.dropDay(it); raw.removeDay(it) }
        return ids.toSet()
    }

    private companion object {
        const val PAUSED_DAY = "surface.paused.day"
        const val RAW_DEBUG = "surface.raw.debug"
        const val EVAL_MS = 1_000L
    }
}
