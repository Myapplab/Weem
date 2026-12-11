package com.kuryelog.logic.orders.dataset

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.ZoneId
import java.util.zip.ZipFile

/** S48-11: `between.jsonl` gün klasöründe; mühür onu manifest `files`'a ve ZIP'e alır, özet `betweenRows` sayar (dosya yoksa 0). */
class DatasetPackBetweenTest {
    @get:Rule val tmp = TemporaryFolder()
    private val baku = ZoneId.of("Asia/Baku")

    @Test fun betweenFileIsSealedAndCounted() {
        val root = tmp.newFolder("TeklifVeriSeti")
        val day = "2026-12-10"
        DatasetFiles.append(root, day, BetweenOrders.FILE, JSONObject().put("kind", "between").put("fromMs", 1))
        DatasetFiles.append(root, day, BetweenOrders.FILE, JSONObject().put("kind", "between").put("fromMs", 2))
        File(root, BetweenOrders.OPEN_FILE).writeText("{}")
        val dir = DatasetFiles.day(root, day)
        val out = DatasetPack.seal(root, dir, day, "1", 1, baku, 0, 0)
        assertEquals(2L, out.getLong("betweenRows"))
        val manifest = JSONObject(File(dir, "manifest.json").readText())
        val files = manifest.getJSONArray("files")
        val between = (0 until files.length()).map { files.getJSONObject(it) }.single { it.getString("name") == BetweenOrders.FILE }
        assertEquals(2, between.getInt("rows"))
        ZipFile(out.getString("zip")).use { zip -> assertTrue(zip.entries().toList().any { it.name.endsWith("/" + BetweenOrders.FILE) }) }
    }

    @Test fun missingFileCountsZero() {
        val root = tmp.newFolder("TeklifVeriSeti")
        val dir = DatasetFiles.day(root, "2026-12-10")
        assertEquals(0L, DatasetPack.summary(dir, baku, 0).getLong("betweenRows"))
    }
}
