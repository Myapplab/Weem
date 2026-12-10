package com.kuryelog.logic.orders.dataset

import com.kuryelog.logic.capture.CourierParser
import com.kuryelog.logic.orders.DeliveryCore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset

class DatasetCatchUpTest {
    private val logs = listOf("2026-12-03", "2026-12-04", "2026-12-05", "2026-12-08", "2026-12-09", "2026-12-10", "bozuk")

    @Test fun skipsTodayAndSealedDaysOldestFirst() =
        assertEquals(listOf("2026-12-03", "2026-12-05", "2026-12-09"), DatasetCatchUp.pending(logs, setOf("2026-12-04", "2026-12-08"), "2026-12-10"))

    @Test fun keepsOnlyTheNewestDays() =
        assertEquals(listOf("2026-12-08", "2026-12-09"), DatasetCatchUp.pending(logs, emptySet(), "2026-12-10", limit = 2))

    @Test fun nothingWhenAllSealedOrFuture() = assertTrue(DatasetCatchUp.pending(listOf("2026-12-11"), emptySet(), "2026-12-10").isEmpty())

    @Test fun recordingFollowsShiftOrPlatformOnline() {
        assertTrue(DatasetCatchUp.recordingOn(true, false)); assertTrue(DatasetCatchUp.recordingOn(false, true))
        assertFalse(DatasetCatchUp.recordingOn(false, false))
    }

    @Test fun statusLine() {
        val tl = { a: String, _: String -> a }
        assertEquals("Kayıt açık · son toplanan gün: 2026-12-09", DatasetCatchUp.statusLine(true, "2026-12-09", tl))
        assertEquals("Kayıt kapalı · son toplanan gün: —", DatasetCatchUp.statusLine(false, null, tl))
    }

    @Test fun rowIsWrittenWithoutCourierFix() {
        val t0 = 1_791_295_200_000L
        val c = DeliveryCore(); c.start()
        c.observe(CourierParser.parse("com.bolt.food.courier", listOf("Decline", "Cook Box by Merkez Lahmacun Nizami", "Mehemmed Naxcivani 15", "~8 min", "~14 min", "22 min, 4,49 ₼"), listOf("22 min, 4,49 ₼", "Decline"), t0))
        val (_, rows) = DatasetRecorder({ ZoneOffset.ofHours(4) }, { "baku" }).rows(c.pending.values.toList(), t0 + 1_000, 1, 1_000, null, null)
        assertEquals(1, rows.size)
        assertTrue(rows[0].isNull("courier")); assertNotNull(rows[0].getJSONObject("field_sources").getString("courier"))
    }
}
