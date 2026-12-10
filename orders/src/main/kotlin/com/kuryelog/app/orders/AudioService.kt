package com.kuryelog.app.orders

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.MediaRecorder
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import com.kuryelog.app.core.Store
import com.kuryelog.logic.core.LogTime
import com.kuryelog.logic.core.NotificationIds
import com.kuryelog.logic.orders.audio.AudioIndex
import com.kuryelog.logic.orders.audio.AudioPart
import com.kuryelog.logic.orders.audio.AudioRule

/**
 * S48-8: kayıt ön plan servisi (`foregroundServiceType="microphone|shortService"`). Kayıt sürerken kalıcı bildirim görünür; sistemin
 * mikrofon göstergesi gizlenmez. Mono 16 kHz AAC (`.m4a`, 32 kb/sn). Android 14+ arka plandan mikrofonlu ön planı reddederse servis
 * çökmemek için kısa ön plana geçip hemen biter ve "Kaydı başlat" bildirimi kalır ([AudioRuntime.blockedStart]). Ağ yok.
 */
class AudioService : Service() {
    private var recorder: MediaRecorder? = null
    private var trip: String? = null
    private var part: AudioPart? = null
    private var day: String? = null
    private var startMs = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val t = intent?.getStringExtra(EXTRA_TRIP); val p = AudioPart.of(intent?.getStringExtra(EXTRA_PART))
        val s = if (t != null && p != null) AudioRule.Start(t, p, intent.getLongExtra(EXTRA_AT, 0L)) else null
        val n = notification(this, p)
        if (!foreground(n)) {
            // Mikrofonlu ön plan verilmedi: çökmemek için kısa ön plan, sonra hemen dur.
            runCatching { if (Build.VERSION.SDK_INT >= 34) startForeground(NotificationIds.AUDIO_FGS, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE) else startForeground(NotificationIds.AUDIO_FGS, n) }
            if (s != null) AudioRuntime.blockedStart(this, s, null)
            stopNow(); return START_NOT_STICKY
        }
        // Servis gelene dek kural kaydı bitirmiş olabilir (alış/teslim): eski parça kaydedilmez.
        if (s == null || !AudioRuntime.wanted(s)) { stopNow(); return START_NOT_STICKY }
        if (recorder != null) finishRecording(AudioRule.NEXT)
        if (!begin(s)) { AudioRuntime.ended(s.tripId, s.part.key); stopNow() }
        return START_NOT_STICKY
    }

    private fun foreground(n: Notification): Boolean = runCatching {
        startForeground(NotificationIds.AUDIO_FGS, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE); true
    }.getOrDefault(false)

    private fun begin(s: AudioRule.Start): Boolean {
        if (!AudioRuntime.micGranted(this)) return false
        val now = System.currentTimeMillis()
        val d = LogTime.day(now, java.time.ZoneId.systemDefault())
        val file = AudioRuntime.files(this).audio(d, s.tripId, s.part)
        return try {
            file.parentFile?.mkdirs()
            @Suppress("DEPRECATION")
            val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(this) else MediaRecorder()
            r.setAudioSource(MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioChannels(1)
            r.setAudioSamplingRate(SAMPLE_RATE)
            r.setAudioEncodingBitRate(BIT_RATE)
            // Kural üst süreyi kendisi uygular; bu yalnız emniyet (kural duyamazsa).
            r.setMaxDuration((s.part.maxMs + 30_000L).toInt())
            r.setOutputFile(file.path)
            r.setOnInfoListener { _, what, _ -> if (what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED) { finishRecording(AudioRule.MAX); stopNow() } }
            r.setOnErrorListener { _, _, _ -> finishRecording("error"); stopNow() }
            r.prepare(); r.start()
            recorder = r; trip = s.tripId; part = s.part; day = d; startMs = now
            current = this
            true
        } catch (e: Exception) {
            runCatching { recorder?.release() }; recorder = null
            file.delete()
            AudioRuntime.event(this, "audio_failed", s, e.javaClass.simpleName)
            false
        }
    }

    /** Kaydı kapatır, dizine `recording` satırı yazar (yarım ya da boş dosya silinir). */
    private fun finishRecording(reason: String) {
        val r = recorder ?: return
        recorder = null
        val t = trip; val p = part; val d = day
        val ok = runCatching { r.stop() }.isSuccess
        runCatching { r.release() }
        if (current === this) current = null
        if (t == null || p == null || d == null) return
        AudioRuntime.ended(t, p.key)
        Store.guarded(this, "audio_index") {
            val files = AudioRuntime.files(this)
            val f = files.audio(d, t, p)
            if (!ok || f.length() == 0L) { f.delete(); f.parentFile?.takeIf { it.list().isNullOrEmpty() }?.delete() }
            else files.append(d, AudioIndex.recording(t, p, startMs, System.currentTimeMillis(), reason))
        }
    }

    private fun stopNow() {
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        stopSelf()
    }

    override fun onDestroy() {
        finishRecording(AudioRule.OFF)
        super.onDestroy()
    }

    companion object {
        const val EXTRA_TRIP = "audio.trip"
        const val EXTRA_PART = "audio.part"
        const val EXTRA_AT = "audio.at"
        const val SAMPLE_RATE = 16_000
        const val BIT_RATE = 32_000
        @Volatile private var current: AudioService? = null
        val recording get() = current != null

        fun intent(ctx: Context, s: AudioRule.Start): Intent = Intent(ctx, AudioService::class.java)
            .putExtra(EXTRA_TRIP, s.tripId).putExtra(EXTRA_PART, s.part.key).putExtra(EXTRA_AT, s.at)

        /** Kural "bitir" dedi: aynı sipariş ve parçaysa kayıt kapanır, servis durur (ana iş parçacığında). */
        fun finish(tripId: String, part: AudioPart, reason: String) {
            val s = current ?: return
            if (s.trip != tripId || s.part != part) return
            s.finishRecording(reason); s.stopNow()
        }

        private fun notification(ctx: Context, part: AudioPart?): Notification {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel(NotificationIds.CHANNEL_AUDIO, Orders.tl(ctx, "Ses kaydı sürüyor", "Səs yazısı gedir"), NotificationManager.IMPORTANCE_LOW))
            val where = when (part) { AudioPart.RESTAURANT -> Orders.tl(ctx, "restoranda", "restoranda"); AudioPart.CUSTOMER -> Orders.tl(ctx, "müşteride", "müştəridə"); null -> "" }
            return Notification.Builder(ctx, NotificationIds.CHANNEL_AUDIO).setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentTitle(Orders.tl(ctx, "Ses kaydı sürüyor", "Səs yazısı gedir") + if (where.isEmpty()) "" else " · $where")
                .setContentText(Orders.tl(ctx, "Yalnız bu telefonda kalır. Ayar: Siparişler ayarları.", "Yalnız bu telefonda qalır. Ayar: Sifariş ayarları."))
                .setOngoing(true).setCategory(Notification.CATEGORY_SERVICE).setVisibility(Notification.VISIBILITY_PRIVATE).build()
        }
    }
}

/** "Kaydı başlat" bildirimine dokununca: uygulama önde iken servis başlar ([AudioRuntime.resume]); arayüzü yok, hemen kapanır. */
class AudioStartActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Store.guarded(this, "audio_resume") { AudioRuntime.resume(this) }
        finish()
    }
}
