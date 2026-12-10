package com.kuryelog.logic.economics.insights

import com.kuryelog.logic.core.Lang
import com.kuryelog.logic.economics.NetSettings
import com.kuryelog.logic.orders.OnlineSessions
import com.kuryelog.logic.orders.TripRecord
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

/** S47 C0: dönem aralıkları (Asia/Baku), boş durum TR/AZ ve yer tutucularla kart çıkmaması. */
class InsightsPageTest {
    private val baku = ZoneId.of("Asia/Baku")

    private class Fake(private val today: String, private val zone: ZoneId) : InsightsSource {
        val asked = ArrayList<String>()
        override fun zone() = zone
        override fun nowMs() = ZonedDateTime.of(LocalDate.parse(today).atTime(12, 0), zone).toInstant().toEpochMilli()
        override fun today() = today
        override fun days() = emptyList<String>()
        override fun trips() = emptyList<TripRecord>()
        override fun online(day: String): List<OnlineSessions.Closed> { asked += day; return emptyList() }
        override fun shiftSpans(day: String) = emptyList<LongRange>()
        override fun shiftKm(day: String) = 0.0
        override fun energyRows(day: String) = emptyList<JSONObject>()
        override fun gps(day: String) = emptySequence<GpsPoint>()
        override fun prices() = NetSettings.Prices(null, 100.0, null)
    }

    @Test fun weekIsMondayToSundayAndOffsetMovesBack() {
        val thu = LocalDate.parse("2026-10-15")   // Perşembe
        assertEquals(LocalDate.parse("2026-10-12") to LocalDate.parse("2026-10-18"), Insights.range(thu, Period.WEEK, 0))
        assertEquals(LocalDate.parse("2026-10-05") to LocalDate.parse("2026-10-11"), Insights.range(thu, Period.WEEK, -1))
        assertEquals(LocalDate.parse("2026-10-12") to LocalDate.parse("2026-10-18"), Insights.range(LocalDate.parse("2026-10-12"), Period.WEEK, 0))
        assertEquals(LocalDate.parse("2026-10-12") to LocalDate.parse("2026-10-18"), Insights.range(LocalDate.parse("2026-10-18"), Period.WEEK, 0))
    }

    @Test fun monthIsCalendarMonthAcrossYearEnd() {
        val d = LocalDate.parse("2026-01-20")
        assertEquals(LocalDate.parse("2026-01-01") to LocalDate.parse("2026-01-31"), Insights.range(d, Period.MONTH, 0))
        assertEquals(LocalDate.parse("2025-12-01") to LocalDate.parse("2025-12-31"), Insights.range(d, Period.MONTH, -1))
        assertEquals(LocalDate.parse("2026-02-01") to LocalDate.parse("2026-02-28"), Insights.range(d, Period.MONTH, 1))
    }

    @Test fun pageReadsEveryDayOfThePeriodAndLabelsIt() {
        val src = Fake("2026-10-15", baku)
        val p = Insights(src, Lang.TR).page(Period.WEEK)
        assertEquals("12.10.2026 – 18.10.2026", p.rangeLabel)
        // Bu hafta 7 gün + önceki hafta 7 gün okunur.
        assertEquals((5..18).map { "2026-10-%02d".format(it) }, src.asked.sorted())
        assertEquals("10.2026", Insights(src, Lang.TR).page(Period.MONTH).rangeLabel)
        assertEquals("09.2026", Insights(src, Lang.TR).page(Period.MONTH, -1).rangeLabel)
    }

    @Test fun placeholdersYieldNoCardsAndTheEmptyTextInBothLanguages() {
        val tr = Insights(Fake("2026-10-15", baku), Lang.TR).page(Period.WEEK)
        assertTrue(tr.cards.isEmpty())
        assertEquals("Henüz yeterli kayıt yok", tr.empty)
        assertEquals("Analiz", tr.title)
        assertEquals(listOf("Hafta", "Ay"), tr.periods)
        val az = Insights(Fake("2026-10-15", baku), Lang.AZ).page(Period.MONTH)
        assertEquals("Hələ kifayət qədər qeyd yoxdur", az.empty)
        assertEquals("Təhlil", az.title)
        assertEquals(listOf("Həftə", "Ay"), az.periods)
    }

    @Test fun pageCarriesNoCustomerData() {
        val trip = TripRecord("t1", "com.wolt.courierapp", null, ZonedDateTime.of(2026, 10, 15, 9, 0, 0, 0, baku).toInstant().toEpochMilli()).also {
            it.customers["c1"] = com.kuryelog.logic.orders.CustomerRecord("c1", com.kuryelog.logic.capture.DeliveryDetails(name = "Örnek Müşteri", phone = "+994000000000"))
        }
        val src = object : InsightsSource by Fake("2026-10-15", baku) { override fun trips() = listOf(trip) }
        val p = Insights(src, Lang.TR).page(Period.WEEK)
        assertFalse(p.toString().contains("Örnek Müşteri"))
        assertFalse(p.toString().contains("+994"))
        assertNull(p.cards.firstOrNull())
    }
}
