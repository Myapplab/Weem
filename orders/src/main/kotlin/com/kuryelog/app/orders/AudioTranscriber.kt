package com.kuryelog.app.orders

import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.annotation.TargetApi
import com.kuryelog.app.core.Store
import com.kuryelog.logic.orders.audio.AudioIndex
import com.kuryelog.logic.orders.audio.AudioLanguage
import java.io.File
import java.util.Locale

/**
 * S48-8: yazıya dökme, yalnız Android'in **cihaz üstü** tanıyıcısıyla (`SpeechRecognizer.createOnDeviceSpeechRecognizer`,
 * `EXTRA_PREFER_OFFLINE`; Android 13+ `EXTRA_AUDIO_SOURCE` ile dosyadan). `.m4a` önce 16 bit PCM'e açılır (geçici dosya, sonra silinir).
 * Dil sırası [AudioLanguage] (cihaz dili, sonra az-AZ → ru-RU → tr-TR); dil yoksa sıradaki denenir. Desteklenmiyorsa ya da metin çıkmazsa
 * `.txt` yazılmaz, dizine `transcript:"none"` (uydurma yok). Her kayıt bir kez denenir. Büyük model paketlenmez; ağ kullanılmaz.
 */
object AudioTranscriber {
    private val main = Handler(Looper.getMainLooper())

    /** İşçi iş parçacığında çağrılır; [done] her durumda bir kez. */
    fun run(ctx: Context, e: AudioIndex.Entry, done: () -> Unit) {
        val app = ctx.applicationContext
        val files = AudioRuntime.files(app)
        fun none(why: String) { Store.guarded(app, "audio_transcript") { files.append(e.day, AudioIndex.transcript(e.trip, e.part, AudioIndex.NONE, null, why)) }; done() }
        if (Build.VERSION.SDK_INT < 33) { none("unsupported"); return }
        if (!SpeechRecognizer.isOnDeviceRecognitionAvailable(app)) { none("unavailable"); return }
        val pcm = File(app.noBackupFilesDir, "audio-tmp.pcm")
        val format = runCatching { decode(files.audio(e.day, e.trip, e.part), pcm) }.getOrNull()
        if (format == null) { pcm.delete(); none("decode"); return }
        recognizeFile(app, e, pcm, format, done)
    }

    @TargetApi(33)
    private fun recognizeFile(app: Context, e: AudioIndex.Entry, pcm: File, format: Pcm, done: () -> Unit) {
        val files = AudioRuntime.files(app)
        val langs = AudioLanguage.order(Locale.getDefault().toLanguageTag())
        main.post { attempt(app, pcm, format, langs, 0, e.durationS) { text, lang, why ->
            pcm.delete()
            Store.guarded(app, "audio_transcript") {
                if (!text.isNullOrBlank()) {
                    files.text(e.day, e.trip, e.part).writeText(text.trim() + "\n")
                    files.append(e.day, AudioIndex.transcript(e.trip, e.part, AudioIndex.DONE, lang))
                } else files.append(e.day, AudioIndex.transcript(e.trip, e.part, AudioIndex.NONE, lang, why))
            }
            done()
        } }
    }

    private class Pcm(val rate: Int, val channels: Int)

    @TargetApi(33)
    private fun attempt(ctx: Context, pcm: File, f: Pcm, langs: List<String>, i: Int, durationS: Int, finish: (String?, String?, String?) -> Unit) {
        val lang = langs.getOrNull(i) ?: return finish(null, null, "language")
        recognize(ctx, pcm, f, lang, (durationS + 60) * 1000L) { text, code ->
            if (text.isNullOrBlank() && (code == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED || code == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE))
                attempt(ctx, pcm, f, langs, i + 1, durationS, finish)
            else finish(text, lang, code?.let { "error_$it" } ?: if (text.isNullOrBlank()) "empty" else null)
        }
    }

    /** Ana iş parçacığında: bölümlü oturum, bölüm sonuçları birleştirilir; [timeoutMs] sonra ne varsa o. */
    @TargetApi(33)
    private fun recognize(ctx: Context, pcm: File, f: Pcm, lang: String, timeoutMs: Long, done: (String?, Int?) -> Unit) {
        val sr = runCatching { SpeechRecognizer.createOnDeviceSpeechRecognizer(ctx) }.getOrNull() ?: return done(null, SpeechRecognizer.ERROR_CLIENT)
        val pfd = runCatching { ParcelFileDescriptor.open(pcm, ParcelFileDescriptor.MODE_READ_ONLY) }.getOrNull() ?: run { sr.destroy(); return done(null, SpeechRecognizer.ERROR_CLIENT) }
        val parts = ArrayList<String>()
        var over = false
        val timeout = Runnable { end(sr, pfd); if (!over) { over = true; done(parts.joinToString(" ").ifBlank { null }, null) } }
        fun finish(code: Int?) {
            if (over) return
            over = true; main.removeCallbacks(timeout); end(sr, pfd)
            done(parts.joinToString(" ").ifBlank { null }, code)
        }
        fun add(b: Bundle?) { b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.takeIf { it.isNotBlank() }?.let(parts::add) }
        sr.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
            override fun onSegmentResults(segmentResults: Bundle) { add(segmentResults) }
            override fun onEndOfSegmentedSession() { finish(null) }
            override fun onResults(results: Bundle?) { add(results); finish(null) }
            override fun onError(error: Int) { finish(if (parts.isEmpty()) error else null) }
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang)
            .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, pfd)
            .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, f.channels)
            .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
            .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, f.rate)
            .putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION, RecognizerIntent.EXTRA_AUDIO_SOURCE)
        main.postDelayed(timeout, timeoutMs)
        runCatching { sr.startListening(intent) }.onFailure { finish(SpeechRecognizer.ERROR_CLIENT) }
    }

    private fun end(sr: SpeechRecognizer, pfd: ParcelFileDescriptor) {
        runCatching { sr.destroy() }; runCatching { pfd.close() }
    }

    /** `.m4a` (AAC) → ham 16 bit PCM; biçim ya da null. Sonsuz döngüye karşı süre sınırı. */
    private fun decode(src: File, out: File): Pcm? {
        if (!src.isFile) return null
        val ex = MediaExtractor()
        try {
            ex.setDataSource(src.path)
            val track = (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true } ?: return null
            ex.selectTrack(track)
            val fmt = ex.getTrackFormat(track)
            var rate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE); var channels = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            val codec = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME)!!)
            try {
                codec.configure(fmt, null, null, 0); codec.start()
                val info = MediaCodec.BufferInfo()
                var inDone = false; var outDone = false
                val until = System.currentTimeMillis() + DECODE_LIMIT_MS
                out.outputStream().buffered().use { o ->
                    while (!outDone && System.currentTimeMillis() < until) {
                        if (!inDone) {
                            val i = codec.dequeueInputBuffer(10_000)
                            if (i >= 0) {
                                val n = ex.readSampleData(codec.getInputBuffer(i)!!, 0)
                                if (n < 0) { codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inDone = true }
                                else { codec.queueInputBuffer(i, 0, n, ex.sampleTime, 0); ex.advance() }
                            }
                        }
                        val j = codec.dequeueOutputBuffer(info, 10_000)
                        if (j >= 0) {
                            val b = codec.getOutputBuffer(j)!!
                            val bytes = ByteArray(info.size); b.position(info.offset); b.get(bytes); o.write(bytes)
                            codec.releaseOutputBuffer(j, false)
                            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outDone = true
                        } else if (j == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                            rate = codec.outputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE); channels = codec.outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        }
                    }
                }
                if (!outDone) return null
            } finally { runCatching { codec.stop() }; runCatching { codec.release() } }
            return Pcm(rate, channels)
        } finally { ex.release() }
    }

    private const val DECODE_LIMIT_MS = 120_000L
}
