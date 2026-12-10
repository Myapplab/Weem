package com.kuryelog.logic.orders.audio

import com.kuryelog.logic.core.BackupExport
import com.kuryelog.logic.core.BackupFiles
import com.kuryelog.logic.core.DailyPack
import com.kuryelog.logic.core.DailyRecords
import com.kuryelog.logic.core.EncryptedBackup
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** S48-8: ses dizini satırları (metin dizinde yok), dosya düzeni, saklama silmesi ve dışa aktarma/yedek dışı kalma. */
class AudioIndexTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun recordingRowFormat() {
        val j = AudioIndex.recording("t1", AudioPart.RESTAURANT, 1_000, 61_500, "picked_up")
        assertEquals(setOf("type", "trip", "part", "start_ms", "end_ms", "duration_s", "reason", "engine"), j.keySet())
        assertEquals("recording", j.getString("type")); assertEquals("restaurant", j.getString("part")); assertEquals(60, j.getInt("duration_s"))
    }

    @Test fun transcriptRowHasNoText() {
        val j = AudioIndex.transcript("t1", AudioPart.CUSTOMER, AudioIndex.DONE, "az-AZ")
        assertEquals(setOf("type", "trip", "part", "engine", "lang", "transcript"), j.keySet())
        assertEquals("done", j.getString("transcript"))
        val none = AudioIndex.transcript("t1", AudioPart.CUSTOMER, AudioIndex.NONE, null, "unsupported")
        assertTrue(none.isNull("lang")); assertEquals("none", none.getString("transcript"))
        assertTrue(runCatching { AudioIndex.transcript("t1", AudioPart.CUSTOMER, "Salam", null) }.isFailure)
    }

    @Test fun filesAndIndexRoundTrip() {
        val f = AudioFiles(tmp.newFolder("audio"))
        val day = "2026-12-10"
        f.audio(day, "t1", AudioPart.RESTAURANT).apply { parentFile.mkdirs(); writeBytes(ByteArray(10)) }
        f.append(day, AudioIndex.recording("t1", AudioPart.RESTAURANT, 0, 30_000, "picked_up"))
        f.audio(day, "t1", AudioPart.CUSTOMER).apply { parentFile.mkdirs(); writeBytes(ByteArray(10)) }
        f.append(day, AudioIndex.recording("t1", AudioPart.CUSTOMER, 40_000, 50_000, "customer_delivered"))
        f.index(day).appendText("bozuk satır\n")
        assertEquals(2, f.pending().size)
        f.text(day, "t1", AudioPart.RESTAURANT).writeText("metin")
        f.append(day, AudioIndex.transcript("t1", AudioPart.RESTAURANT, AudioIndex.DONE, "az-AZ"))
        f.append(day, AudioIndex.transcript("t1", AudioPart.CUSTOMER, AudioIndex.NONE, null))
        val list = f.of("t1")
        assertEquals(listOf(AudioPart.RESTAURANT, AudioPart.CUSTOMER), list.map { it.part })
        assertEquals(listOf("done", "none"), list.map { it.transcript })
        assertEquals(emptyList<AudioIndex.Entry>(), f.pending())
        // Metin yalnız .txt'te, dizinde yok.
        assertFalse(f.index(day).readText().contains("metin"))
        assertEquals("$day/t1/restaurant.m4a", f.audio(day, "t1", AudioPart.RESTAURANT).relativeTo(f.root).invariantSeparatorsPath)
    }

    @Test fun tripIdCannotEscapeTheFolder() {
        assertEquals("______etc_x", AudioFiles.safe("../../etc/x"))
        assertTrue(runCatching { AudioFiles(tmp.root).dayDir("../x") }.isFailure)
    }

    @Test fun retentionDeletesOnlyOldValidDays() {
        val days = listOf("2026-11-09", "2026-11-10", "2026-12-10", "notes", "2026-13-01")
        assertEquals(listOf("2026-11-09"), AudioRetention.expired(days, "2026-12-10", 30))
        assertEquals(listOf("2026-11-09", "2026-11-10"), AudioRetention.expired(days, "2026-12-10", 7))
        assertEquals(emptyList<String>(), AudioRetention.expired(days, "2026-12-10", 90))
        val f = AudioFiles(tmp.newFolder("audio"))
        for (d in listOf("2026-11-01", "2026-12-09")) f.append(d, AudioIndex.recording("t", AudioPart.CUSTOMER, 0, 1, "max"))
        java.io.File(f.root, "keep.txt").writeText("x")
        assertEquals(listOf("2026-11-01"), f.prune("2026-12-10", 30))
        assertEquals(listOf("2026-12-09"), f.days())
        assertEquals(1, f.deleteAll())
        assertTrue(java.io.File(f.root, "keep.txt").isFile)
    }

    /** Ses dosyası gün kayıtları klasörüne düşse bile tam yedek, gün paketi, şifreli yedek ve gün listesi onu almaz (izin listesi). */
    @Test fun audioNeverEntersExportsOrBackups() {
        assertFalse(BackupFiles.logNames.any { it.contains("audio") || it.endsWith(".m4a") || it.endsWith(".txt") })
        val logs = tmp.newFolder("logs"); val files = tmp.newFolder("files")
        val day = java.io.File(logs, "2026-12-10").apply { mkdirs() }
        java.io.File(day, "orders.jsonl").writeText(JSONObject().put("type", "accepted").toString() + "\n")
        java.io.File(day, AudioIndex.FILE).writeText(AudioIndex.recording("t1", AudioPart.CUSTOMER, 0, 1, "max").toString() + "\n")
        java.io.File(day, "audio/t1").apply { mkdirs() }.let { java.io.File(it, "customer.m4a").writeBytes(ByteArray(4)); java.io.File(it, "customer.txt").writeText("x") }
        java.io.File(day, "t1").apply { mkdirs() }.let { java.io.File(it, "restaurant.m4a").writeBytes(ByteArray(4)) }
        fun names(list: List<Pair<String, java.io.File>>?) = list.orEmpty().map { it.first }
        assertEquals(listOf("2026-12-10/orders.jsonl"), names(BackupExport.stage(logs, files, null, null, tmp.newFolder("s1"))))
        assertEquals(listOf("2026-12-10/orders.jsonl"), names(BackupExport.stage(logs, files, "2026-12-10", null, tmp.newFolder("s2"))))
        assertEquals(listOf("2026-12-10/orders.jsonl"), names(DailyPack.stage(logs, files, "2026-12-10", tmp.newFolder("s3"))))
        assertEquals(listOf("2026-12-10/orders.jsonl"), names(EncryptedBackup.stage(logs, files, EncryptedBackup.week("2026-12-10"), tmp.newFolder("s4"))))
        assertEquals(listOf("orders.jsonl"), DailyRecords(logs).files("2026-12-10").map { it.name })
        // Gün silme ses klasörüne dokunmaz (tanınmayan dosyaya inilmez).
        DailyRecords(logs).delete("2026-12-10")
        assertTrue(java.io.File(day, "audio/t1/customer.m4a").isFile)
    }
}
