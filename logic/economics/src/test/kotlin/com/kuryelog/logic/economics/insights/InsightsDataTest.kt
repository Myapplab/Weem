package com.kuryelog.logic.economics.insights

import com.kuryelog.logic.core.Clock
import com.kuryelog.logic.core.KuryelogPrefs
import com.kuryelog.logic.core.LogStore
import com.kuryelog.logic.core.LogTime
import com.kuryelog.logic.orders.CourierRecords
import com.kuryelog.logic.orders.LogOrdersSource
import com.kuryelog.logic.orders.RecordJson
import com.kuryelog.logic.orders.TripPhase
import com.kuryelog.logic.orders.TripRecord
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

/** S47 C0: Analiz veri katmanı ([LogInsightsSource], [InsightsFacts], [HourBlock]); geçici klasörde sentetik kayıtlar. */
class InsightsDataTest {
    @get:Rule val tmp = TemporaryFolder()
    private val baku = ZoneId.of("Asia/Baku")
    private val wolt = "com.wolt.courierapp"
    private val min = 60_000L
    private fun at(day: String, h: Int, m: Int = 0) = ZonedDateTime.of(LocalDate.parse(day).atTime(h, m), baku).toInstant().toEpochMilli()

    private class FakeClock(var now: Long, val zoneId: ZoneId) : Clock {
        override fun wallMs() = now
        override fun monoMs() = now
        override fun zone() = zoneId
    }

    private inner class Rig(now: Long) {
        val clock = FakeClock(now, baku)
        val log = LogStore(File(tmp.root, "logs"), now = { clock.now }, zone = { baku })
        val db = CourierRecords.Memory()
        val prefs = KuryelogPrefs.Memory()
        val orders = LogOrdersSource(log, db, prefs, clock)
        val src = LogInsightsSource(orders, log, prefs)
        fun write(day: String, name: String, vararg lines: String) {
            val dir = log.dayDir(day).apply { mkdirs() }
            File(dir, name).appendText(lines.joinToString("") { it + "\n" })
        }
    }

    private fun trip(id: String, acceptedAt: Long) = TripRecord(id, wolt, null, acceptedAt, TripPhase.FINISHED).also { it.completedAt = acceptedAt + 20 * min }
    private fun ts(t: Long) = LogTime.ts(t, baku)

    @Test fun gpsCsvParsesHeaderBadRowsAndUnmeasuredFields() {
        val rig = Rig(at("2026-10-16", 12))
        rig.write("2026-10-16", "gps.csv",
            "t,lat,lon,acc_m,speed_ms,bearing,alt_m",
            "${ts(at("2026-10-16", 9))},40.4093,49.8671,12.5,3.2,90,10",
            "bozuk satır",
            "${ts(at("2026-10-16", 9, 1))},99.0,49.8671,5,1,0,0",
            "${ts(at("2026-10-16", 9, 2))},40.41,49.87,0,-1,0,0",
            "${ts(at("2026-10-16", 9, 3))},40.42")
        val pts = rig.src.gps("2026-10-16").toList()
        assertEquals(2, pts.size)   // başlık, bozuk satır, geçersiz enlem ve eksik sütun atlanır
        assertEquals(GpsPoint(at("2026-10-16", 9), 40.4093, 49.8671, 12.5, 3.2), pts[0])
        assertNull(pts[1].accM); assertNull(pts[1].speedMs)   // 0 doğruluk = ölçülmedi, negatif hız okunamaz
        assertTrue(rig.src.gps("2026-10-15").toList().isEmpty())
    }

    @Test fun onlineSessionsReadV1AndV2Rows() {
        val rig = Rig(at("2026-10-16", 12))
        val s = at("2026-10-15", 10)
        rig.write("2026-10-15", "online-sessions.jsonl",
            JSONObject().put("schemaVersion", 1).put("pkg", wolt).put("startAtMs", s).put("endAtMs", s + 60 * min).put("offersSeen", 4).put("accepted", 2).put("delivered", 2).toString(),
            JSONObject().put("schemaVersion", 2).put("pkg", wolt).put("sessionId", "wolt-x").put("startAtMs", s + 120 * min).put("endAtMs", s + 180 * min)
                .put("offersSeen", 1).put("accepted", 1).put("delivered", 1).put("rejected", 0).toString(),
            "bozuk")
        val rows = rig.src.online("2026-10-15")
        assertEquals(2, rows.size)
        assertEquals(4, rows[0].offers)
        assertEquals("wolt-x", rows[1].id)
        assertTrue(rig.src.online("2026-10-14").isEmpty())
    }

    @Test fun shiftSpansReadEndedOpenAndMidnightShifts() {
        val rig = Rig(at("2026-10-16", 15))
        // Biten vardiya 10:00–12:00 (min = 120).
        rig.write("2026-10-16", "events.jsonl",
            JSONObject().put("t", ts(at("2026-10-16", 10))).put("type", "shift_start").toString(),
            JSONObject().put("t", ts(at("2026-10-16", 12))).put("type", "shift_end").put("min", 120.0).put("km", 14.0).toString(),
            "bozuk")
        // Gece yarısını aşan vardiya: 15 Ekim 23:00 → 16 Ekim 01:00, shift_end 16'ya yazılmış.
        rig.write("2026-10-15", "events.jsonl", JSONObject().put("t", ts(at("2026-10-15", 23))).put("type", "shift_start").toString())
        rig.write("2026-10-16", "events.jsonl", JSONObject().put("t", ts(at("2026-10-16", 1))).put("type", "shift_end").put("min", 120.0).toString())
        var spans = rig.src.shiftSpans("2026-10-16")
        assertEquals(listOf(at("2026-10-16", 1) - 120 * min..at("2026-10-16", 1)), spans.take(0) + spans.filter { it.last == at("2026-10-16", 1) })
        assertTrue(spans.contains(at("2026-10-16", 10)..at("2026-10-16", 12)))
        // Açık vardiya: bugünse nowMs'e kadar.
        rig.prefs.put(mapOf(KuryelogPrefs.SHIFT to true, KuryelogPrefs.MANUAL_SESSION to true, KuryelogPrefs.SHIFT_START to at("2026-10-16", 14)))
        spans = rig.src.shiftSpans("2026-10-16")
        assertEquals(at("2026-10-16", 14)..at("2026-10-16", 15), spans.last())
        assertEquals(14.0, rig.src.shiftKm("2026-10-16"), 1e-9)
        // Geçmiş günde açık vardiya eklenmez.
        assertTrue(rig.src.shiftSpans("2026-10-15").none { it.last == at("2026-10-16", 15) })
    }

    @Test fun daysListAndFactsCoverTheRangeIncludingEmptyDays() {
        val rig = Rig(at("2026-10-16", 15))
        rig.write("2026-10-14", "events.jsonl", "{}")
        rig.write("2026-10-16", "events.jsonl", "{}")
        assertEquals(listOf("2026-10-16", "2026-10-14"), rig.src.days())
        rig.db.saveTrip(RecordJson.trip(trip("t1", at("2026-10-14", 9))))
        rig.db.saveTrip(RecordJson.trip(trip("t2", at("2026-10-16", 23, 30))))
        val facts = InsightsFacts.days(rig.src, LocalDate.parse("2026-10-14"), LocalDate.parse("2026-10-16"))
        assertEquals(listOf("2026-10-14", "2026-10-15", "2026-10-16"), facts.map { it.date })
        assertEquals(listOf(1, 0, 1), facts.map { it.trips.size })
        assertEquals(0.0, facts[1].shiftMin, 0.0)
        assertTrue(InsightsFacts.days(rig.src, LocalDate.parse("2026-10-16"), LocalDate.parse("2026-10-14")).isEmpty())
    }

    @Test fun liveTripsOverrideStoredCopies() {
        val rig = Rig(at("2026-10-16", 15))
        val stored = trip("a", at("2026-10-16", 9))
        rig.db.saveTrip(RecordJson.trip(stored))
        assertEquals(1, rig.src.trips().size)
        assertEquals(TripPhase.FINISHED, rig.src.trips().single().phase)
    }

    @Test fun hourBlocksCoverAllHours() {
        assertEquals(HourBlock.MORNING, HourBlock.of(7)); assertEquals(HourBlock.MORNING, HourBlock.of(10))
        assertEquals(HourBlock.NOON, HourBlock.of(11)); assertEquals(HourBlock.AFTERNOON, HourBlock.of(15))
        assertEquals(HourBlock.EVENING, HourBlock.of(19)); assertEquals(HourBlock.EVENING, HourBlock.of(22))
        assertEquals(HourBlock.NIGHT, HourBlock.of(23)); assertEquals(HourBlock.NIGHT, HourBlock.of(0)); assertEquals(HourBlock.NIGHT, HourBlock.of(6))
        assertEquals(HourBlock.NIGHT, HourBlock.of(24)); assertEquals(HourBlock.NIGHT, HourBlock.of(-1))
        assertEquals(listOf("07–11", "11–15", "15–19", "19–23", "23–07"), HourBlock.values().map { it.label { tr, _ -> tr } })
        assertFalse((0..23).any { runCatching { HourBlock.of(it) }.isFailure })
    }
}
