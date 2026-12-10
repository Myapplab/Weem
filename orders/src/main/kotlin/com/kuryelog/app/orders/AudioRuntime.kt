package com.kuryelog.app.orders

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.kuryelog.app.capture.CaptureState
import com.kuryelog.app.core.Store
import com.kuryelog.logic.core.LogTime
import com.kuryelog.logic.core.NotificationIds
import com.kuryelog.logic.orders.CoreEvent
import com.kuryelog.logic.orders.audio.AudioFiles
import com.kuryelog.logic.orders.audio.AudioIndex
import com.kuryelog.logic.orders.audio.AudioRule
import com.kuryelog.logic.orders.audio.AudioSchedule
import com.kuryelog.logic.orders.audio.AudioSettings
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

/**
 * S48-8 Android: varışta ses kaydı. Karar [AudioRule]'da (saf); burada yalnız olayları ve 2 sn'lik denetimi kurala iletmek, kaydı
 * [AudioService]'e (ön plan servisi, tür `microphone`) yaptırmak, saklama süresini uygulamak ve yazıya dökmeyi ([AudioTranscriber]) şarjda ya
 * da vardiya bitince başlatmak. Ses dosyaları `noBackupFilesDir/audio` altında: gün kayıtlarının dışında, hiçbir dışa aktarmaya, yedeğe ya
 * da 2. telefona gitmez; ağ kullanılmaz. Mikrofon izni yoksa sessizce kayıt yok. Kural tek iş parçacığında (ana) çalışır.
 */
// Yalnız uygulama bağlamı tutulur (Activity değil): sızıntı yok.
@SuppressLint("StaticFieldLeak")
object AudioRuntime {
    private val rule = AudioRule()
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    @Volatile private var app: Context? = null
    @Volatile private var started = false
    /** Başlatılamayan kayıt: "Kaydı başlat" dokunuşu bunu başlatır (kural hâlâ o parçadaysa). */
    @Volatile private var blocked: AudioRule.Start? = null
    @Volatile private var transcribing = false
    private var pruneAt = 0L
    private var lastShiftOn = false

    fun root(ctx: Context): File = File(ctx.noBackupFilesDir, "audio")
    fun files(ctx: Context): AudioFiles = AudioFiles(root(ctx))

    /** `:orders` açılışta ([Orders.bind]): 2 sn'lik denetim (vardiya dışında 30 sn). */
    fun start(ctx: Context) {
        if (started) return
        started = true
        app = ctx.applicationContext
        main.post(::loop)
    }

    private fun loop() {
        val ctx = app ?: return
        val shiftOn = Store.guarded(ctx, "audio_tick") { tick(ctx) } ?: false
        main.postDelayed(::loop, if (shiftOn || rule.active != null || transcribing) TICK_MS else IDLE_MS)
    }

    private fun gate(ctx: Context): AudioRule.Gate {
        val cfg = AudioSettings.read(Store.values(ctx))
        return AudioRule.Gate(Store.shiftOn(ctx), CaptureState.receiverRole(), if (micGranted(ctx)) cfg else cfg.copy(restaurant = false, customer = false))
    }

    private fun tick(ctx: Context): Boolean {
        val now = System.currentTimeMillis()
        val g = gate(ctx)
        val loc = Store.log(ctx).lastLocation?.takeIf { now - it.atMs in 0..FRESH_MS }
        apply(ctx, rule.tick(now, g, loc?.lat, loc?.lon))
        if (lastShiftOn && !g.shiftOn) apply(ctx, rule.reset(now))
        lastShiftOn = g.shiftOn
        if (now >= pruneAt) {
            pruneAt = now + PRUNE_MS
            val keep = AudioSettings.read(Store.values(ctx)).retentionDays
            worker.execute { Store.guarded(ctx, "audio_prune") { files(ctx).prune(LogTime.day(now, java.time.ZoneId.systemDefault()), keep) } }
        }
        if (!transcribing && AudioSchedule.transcribeNow(charging(ctx), g.shiftOn, rule.active != null || AudioService.recording)) {
            transcribing = true
            worker.execute {
                val next = Store.guarded(ctx, "audio_pending") { files(ctx).pending().firstOrNull() }
                if (next == null) transcribing = false
                else AudioTranscriber.run(ctx, next) { transcribing = false }
            }
        }
        return g.shiftOn
    }

    /** [OrderFlow.Env.audioEvent]: kilit altında gelir, ana iş parçacığına bırakılır. */
    fun event(ctx: Context, e: CoreEvent, lat: Double?, lon: Double?) {
        val c = ctx.applicationContext
        main.post { Store.guarded(c, "audio_event") { apply(c, rule.event(e.type, e.tripId, e.at, gate(c), lat, lon)) } }
    }

    private fun apply(ctx: Context, actions: List<AudioRule.Action>) {
        for (a in actions) when (a) {
            is AudioRule.Stop -> {
                if (blocked?.let { it.tripId == a.tripId && it.part == a.part } == true) { blocked = null; cancelAlert(ctx) }
                AudioService.finish(a.tripId, a.part, a.reason)
            }
            is AudioRule.Start -> begin(ctx, a)
        }
    }

    private fun begin(ctx: Context, s: AudioRule.Start) {
        if (!micGranted(ctx)) { rule.drop(); return }
        if (!AudioSchedule.enoughSpace(ctx.noBackupFilesDir.usableSpace)) {
            rule.drop(); event(ctx, "audio_storage_full", s)
            alert(ctx, Orders.tl(ctx, "Ses kaydı: yer yok", "Səs yazısı: yer yoxdur"), Orders.tl(ctx, "Telefonda yer açınca kayıt yeniden çalışır.", "Telefonda yer açanda yazı yenidən işləyir."), null)
            return
        }
        try {
            ctx.startForegroundService(AudioService.intent(ctx, s))
        } catch (e: Exception) {
            // Android 12+ arka plandan ön plan servisi başlatmayı reddedebilir: olay + tek dokunuşla başlatma bildirimi.
            blockedStart(ctx, s, e)
        }
    }

    /** Servis başladı ama Android mikrofonlu ön planı vermedi (Android 14+ arka plan kısıtı) ya da başlatma reddedildi. */
    fun blockedStart(ctx: Context, s: AudioRule.Start, e: Throwable?) {
        blocked = s
        event(ctx, "audio_start_blocked", s, e?.javaClass?.simpleName)
        val open = PendingIntent.getActivity(ctx, NotificationIds.AUDIO_ALERT, Intent(ctx, AudioStartActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        alert(ctx, Orders.tl(ctx, "Kaydı başlat", "Yazını başlat"), Orders.tl(ctx, "Android kaydı kendiliğinden başlatmadı. Başlatmak için dokun.", "Android yazını özü başlatmadı. Başlatmaq üçün toxun."), open)
    }

    /** "Kaydı başlat" dokunuşu ([AudioStartActivity], uygulama önde): kural hâlâ o parçadaysa servis şimdi başlar. */
    fun resume(ctx: Context) {
        cancelAlert(ctx)
        val s = blocked ?: return
        blocked = null
        if (wanted(s) && micGranted(ctx)) runCatching { ctx.startForegroundService(AudioService.intent(ctx, s)) }.onFailure { rule.drop(); event(ctx, "audio_start_failed", s, it.javaClass.simpleName) }
    }

    /** Kural hâlâ bu sipariş ve parçayı kaydetmek istiyor mu (ana iş parçacığında). */
    fun wanted(s: AudioRule.Start) = rule.active?.let { it.tripId == s.tripId && it.part == s.part } == true

    /** Servis kendi bitti (üst süre, hata): kural boşa çıkar. */
    fun ended(tripId: String, part: String) {
        main.post { rule.active?.takeIf { it.tripId == tripId && it.part.key == part }?.let { rule.drop() } }
    }

    /** `events.jsonl`'e yalnız durum: parça ve neden (sipariş kimliği, konum ya da ses içeriği yok). */
    fun event(ctx: Context, type: String, s: AudioRule.Start, why: String? = null) {
        Store.guarded(ctx, "audio_log") { Store.event(ctx, type, JSONObject().put("part", s.part.key).also { j -> why?.let { j.put("why", it) } }) }
    }

    fun micGranted(ctx: Context) = ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    private fun charging(ctx: Context) = runCatching { ctx.getSystemService(BatteryManager::class.java).isCharging }.getOrDefault(false)

    private fun nm(ctx: Context) = ctx.getSystemService(NotificationManager::class.java)
    private fun alert(ctx: Context, title: String, text: String, open: PendingIntent?) = runCatching {
        val nm = nm(ctx)
        nm.createNotificationChannel(NotificationChannel(NotificationIds.CHANNEL_AUDIO_ALERT, Orders.tl(ctx, "Ses kaydı uyarısı", "Səs yazısı xəbərdarlığı"), NotificationManager.IMPORTANCE_HIGH))
        val b = Notification.Builder(ctx, NotificationIds.CHANNEL_AUDIO_ALERT).setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle(title).setContentText(text).setAutoCancel(true).setTimeoutAfter(ALERT_TIMEOUT_MS)
        open?.let { b.setContentIntent(it) }
        nm.notify(NotificationIds.AUDIO_ALERT, b.build())
    }
    private fun cancelAlert(ctx: Context) { runCatching { nm(ctx).cancel(NotificationIds.AUDIO_ALERT) } }

    private const val TICK_MS = 2_000L
    private const val IDLE_MS = 30_000L
    private const val FRESH_MS = 30_000L
    private const val PRUNE_MS = 60 * 60_000L
    private const val ALERT_TIMEOUT_MS = 10 * 60_000L

    /** Android 13 öncesi yazıya dökme yok (dosyadan tanıma yok). */
    val transcribeSupported get() = Build.VERSION.SDK_INT >= 33
}
