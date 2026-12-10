package com.kuryelog.logic.orders.audio

import com.kuryelog.logic.capture.RepoSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * S48-8 kaynak taraması (Android katmanının birim testi yok; telefonda denenmedi): ses kodu ağ kullanmaz, ses dosyaları gün kayıtlarının
 * dışında (`noBackupFilesDir/audio`) ve hiçbir dışa aktarma, yedek, veri seti ya da 2 telefon kodu onları okumaz; tanıyıcı cihaz üstü.
 */
class AudioPrivacyTest {
    private fun code(f: File) = f.readLines().filterNot { val t = it.trimStart(); t.startsWith("//") || t.startsWith("*") || t.startsWith("/*") }
    private val audioSources: List<File> by lazy {
        val logic = File(RepoSource.root, "logic/orders/src/main/kotlin/com/kuryelog/logic/orders/audio").listFiles().orEmpty().toList()
        val android = File(RepoSource.root, "orders/src/main/kotlin/com/kuryelog/app/orders").listFiles().orEmpty().filter { it.name.startsWith("Audio") }
        logic + android
    }

    @Test fun audioCodeUsesNoNetwork() {
        assertTrue(audioSources.map { it.name }.containsAll(listOf("AudioRule.kt", "AudioFiles.kt", "AudioRuntime.kt", "AudioService.kt", "AudioTranscriber.kt")))
        val banned = Regex("""\bjava\.net\.|\bjavax\.net\.|\bokhttp3?\b|\bandroid\.net\.|\bio\.ktor\b|\bretrofit2?\b|\bWebView\b|""" +
            """\bURLConnection\b|\bSocket\b|\bInetAddress\b|\bURL\(|\bCronet|\bDownloadManager\b|\bUri\.parse\("http""")
        val bad = audioSources.flatMap { f -> code(f).withIndex().filter { banned.containsMatchIn(it.value) }.map { "${f.name}:${it.index + 1}: ${it.value.trim()}" } }
        assertEquals(emptyList<String>(), bad)
        assertFalse(RepoSource.text("orders/src/main/AndroidManifest.xml").contains("android.permission.INTERNET"))
    }

    @Test fun recognizerIsOnDeviceOnly() {
        val t = RepoSource.text("orders/src/main/kotlin/com/kuryelog/app/orders/AudioTranscriber.kt")
        assertTrue(t.contains("SpeechRecognizer.createOnDeviceSpeechRecognizer(ctx)"))
        assertTrue(t.contains("EXTRA_PREFER_OFFLINE, true"))
        assertFalse(Regex("""SpeechRecognizer\.createSpeechRecognizer\(""").containsMatchIn(t))
        // Başarısızlıkta metin uydurulmaz: dizine yalnız "none".
        assertTrue(t.contains("AudioIndex.NONE"))
    }

    @Test fun audioFilesLiveOutsideTheDayLogs() {
        val r = RepoSource.text("orders/src/main/kotlin/com/kuryelog/app/orders/AudioRuntime.kt")
        assertTrue(r.contains("File(ctx.noBackupFilesDir, \"audio\")"))
        assertFalse(r.contains("logsRoot") || r.contains("Store.log(ctx).dayDir"))
    }

    /** Dışa aktarma, yedek, veri seti, analiz ve 2 telefon / uzaktan kullanım kodu ses dosyalarına hiç değmez. */
    @Test fun noExportBackupOrSecondPhoneReadsAudio() {
        val readers = listOf("app/src/main/kotlin/com/kuryelog/app/RecordExport.kt", "app/src/main/kotlin/com/kuryelog/app/EncryptedBackups.kt",
            "app/src/main/kotlin/com/kuryelog/app/map/AppDatasetRuntime.kt", "logic/core/src/main/kotlin/com/kuryelog/logic/core/BackupExport.kt",
            "logic/core/src/main/kotlin/com/kuryelog/logic/core/EncryptedBackup.kt", "logic/core/src/main/kotlin/com/kuryelog/logic/core/AllExport.kt",
            "logic/core/src/main/kotlin/com/kuryelog/logic/core/DailyPack.kt", "logic/orders/src/main/kotlin/com/kuryelog/logic/orders/AnalysisExport.kt")
            .map { File(RepoSource.root, it) } +
            listOf("link", "remote", "logic/link", "logic/remote").flatMap { m -> File(RepoSource.root, "$m/src/main").walkTopDown().filter { it.isFile && it.extension == "kt" }.toList() }
        val names = Regex("""AudioRuntime|AudioFiles|AudioIndex|audio\.jsonl|\.m4a|noBackupFilesDir,\s*"audio"""")
        val bad = readers.filter { it.isFile }.flatMap { f -> code(f).withIndex().filter { names.containsMatchIn(it.value) }.map { "${f.name}:${it.index + 1}" } }
        assertEquals(emptyList<String>(), bad)
    }

    @Test fun recordingIsVisibleAndWired() {
        val m = RepoSource.text("orders/src/main/AndroidManifest.xml")
        assertTrue(m.contains("android.permission.RECORD_AUDIO") && m.contains("android.permission.FOREGROUND_SERVICE_MICROPHONE"))
        assertTrue(Regex("""AudioService"\s+android:exported="false"\s+android:foregroundServiceType="microphone\|shortService"""").containsMatchIn(m))
        val s = RepoSource.text("orders/src/main/kotlin/com/kuryelog/app/orders/AudioService.kt")
        assertTrue(s.contains("ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE") && s.contains(".setOngoing(true)"))
        assertTrue(s.contains("setAudioChannels(1)") && s.contains("SAMPLE_RATE = 16_000") && s.contains("MediaRecorder.AudioEncoder.AAC"))
        // İzin yoksa sessizce kayıt yok.
        assertTrue(RepoSource.text("orders/src/main/kotlin/com/kuryelog/app/orders/AudioRuntime.kt").contains("if (!micGranted(ctx)) { rule.drop(); return }"))
        assertTrue(RepoSource.text("orders/src/main/kotlin/com/kuryelog/app/orders/Orders.kt").contains("AudioRuntime.start(ctx)"))
        val flow = RepoSource.text("logic/orders/src/main/kotlin/com/kuryelog/logic/orders/OrderFlow.kt")
        assertTrue(flow.contains("if (e.type in com.kuryelog.logic.orders.audio.AudioRule.EVENTS) audioEvent(e, trip)"))
    }
}
