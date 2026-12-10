package com.kuryelog.logic.economics.insights

import com.kuryelog.logic.capture.CourierObservation
import com.kuryelog.logic.capture.ScreenStage
import com.kuryelog.logic.economics.DayReport
import com.kuryelog.logic.economics.NetSettings
import com.kuryelog.logic.orders.Block
import com.kuryelog.logic.orders.Card
import com.kuryelog.logic.orders.OfferState
import com.kuryelog.logic.orders.OrderHistory
import com.kuryelog.logic.orders.PickupRecord
import com.kuryelog.logic.orders.TripPhase
import com.kuryelog.logic.orders.TripRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

/** S47 C5: dönem raporu (toplamlar, en iyi gün/saat, eğilim, kartlar). Yapay tutarlar, müşteri verisi yok. */
class PeriodReportTest {
    private val baku = ZoneId.of("Asia/Baku")
    private val wolt = "com.wolt.courierapp"
    private val hour = 3_600_000L
    private fun tr(a: String, @Suppress("UNUSED_PARAMETER") b: String) = a
    private fun az(@Suppress("UNUSED_PARAMETER") a: String, b: String) = b
    private fun at(day: String, h: Int, m: Int = 0) = ZonedDateTime.of(LocalDate.parse(day).atTime(h, m), baku).toInstant().toEpochMilli()
    private val noPrice = NetSettings.Prices(null, 90.0, null)
    private val priced = NetSettings.Prices(0.10, 100.0, null)

    private fun trip(id: String, offerAt: Long, gross: Double, commission: Double = 0.0, tip: Double = 0.0, usedWh: Double = 0.0, coveredMs: Long = 0): TripRecord {
        val obs = CourierObservation(wolt, offerAt, ScreenStage.OFFER, true, "test", emptyList(), emptyList(), gross = gross, restaurant = "R")
        return TripRecord(id, wolt, OfferState("o-$id", wolt, offerAt, obs), offerAt, TripPhase.FINISHED, mutableListOf(PickupRecord("R", null)),
            completedAt = offerAt + 600_000, commissionPct = commission, tip = tip, usedWh = usedWh, energyCoveredMs = coveredMs)
    }

    private fun day(date: String, trips: List<TripRecord>, spans: List<LongRange>, km: Double = 0.0, prices: NetSettings.Prices = noPrice): DayFacts =
        DayFacts(date, trips, emptyList(), spans, km, DayReport.build(OrderHistory.Day(date, trips), emptyList(), prices))

    private fun span(date: String, h1: Int, h2: Int) = at(date, h1)..at(date, h2)

    private fun lines(cards: List<Card>): List<String> = cards.flatMap { it.blocks }.flatMap {
        when (it) {
            is Block.Line -> listOf(it.text)
            is Block.Big -> listOf(it.text)
            is Block.Tiles -> it.items.map { t -> t.value + " " + t.label }
            else -> emptyList()
        }
    }

    @Test fun totalsSumDayReports() {
        val d1 = day("2026-10-12", listOf(trip("a", at("2026-10-12", 10), 10.0, 10.0, tip = 1.0), trip("b", at("2026-10-12", 12), 20.0)), listOf(span("2026-10-12", 9, 13)), km = 20.0)
        val d2 = day("2026-10-13", listOf(trip("c", at("2026-10-13", 10), 30.0, tip = 2.0)), listOf(span("2026-10-13", 9, 11)), km = 10.0)
        val d3 = day("2026-10-14", emptyList(), emptyList())
        val t = PeriodReport.totals(listOf(d1, d2, d3))
        assertEquals("2026-10-12", t.from); assertEquals("2026-10-14", t.to)
        assertEquals(2, t.workedDays)
        assertEquals(3, t.orders)
        assertEquals(60.0, t.gross, 1e-9); assertEquals(3.0, t.tips, 1e-9); assertEquals(1.0, t.commission, 1e-9)
        assertEquals(62.0, t.net, 1e-9); assertEquals(62.0, t.netBeforeEnergy, 1e-9)
        assertEquals(360.0, t.shiftMin, 1e-9); assertEquals(30.0, t.km, 1e-9)
        assertEquals(62.0 / 6.0, t.netPerHour!!, 1e-9); assertEquals(62.0 / 3.0, t.netPerOrder!!, 1e-9); assertEquals(62.0 / 30.0, t.netPerKm!!, 1e-9)
        assertEquals(listOf(d1, d2, d3).sumOf { it.report.net }, t.net, 1e-9)
    }

    @Test fun emptyPeriodHasNullRatesAndNoCards() {
        val empty = (12..18).map { day("2026-10-$it", emptyList(), emptyList()) }
        val t = PeriodReport.totals(empty)
        assertEquals(0, t.workedDays); assertEquals(0, t.orders)
        assertNull(t.netPerHour); assertNull(t.netPerOrder); assertNull(t.netPerKm); assertNull(t.whPerKm)
        assertTrue(PeriodReport.cards(empty, emptyList(), Period.WEEK, ::tr, baku).isEmpty())
        assertTrue(PeriodReport.cards(emptyList(), emptyList(), Period.MONTH, ::tr, baku).isEmpty())
        assertNull(PeriodReport.bestDay(empty)); assertNull(PeriodReport.bestBlock(empty, baku))
    }

    @Test fun bestDayNeedsMinimumShift() {
        val short = day("2026-10-12", listOf(trip("a", at("2026-10-12", 10), 50.0)), listOf(span("2026-10-12", 10, 11)))   // 60 dk: eşik altı
        val ok = day("2026-10-16", listOf(trip("b", at("2026-10-16", 10), 28.4)), listOf(span("2026-10-16", 9, 11)))        // 120 dk: 14,2/sa
        val low = day("2026-10-14", listOf(trip("c", at("2026-10-14", 10), 10.0)), listOf(span("2026-10-14", 9, 13)))       // 2,5/sa
        val best = PeriodReport.bestDay(listOf(short, ok, low))!!
        assertEquals("2026-10-16", best.first); assertEquals(14.2, best.second, 1e-9)
        assertNull(PeriodReport.bestDay(listOf(short)))
    }

    @Test fun bestBlockAssignsOrdersByOfferHourAndAppliesMinimum() {
        val d = day("2026-10-12",
            listOf(trip("a", at("2026-10-12", 8), 6.0), trip("m", at("2026-10-12", 9), 6.0), trip("e", at("2026-10-12", 20), 30.0)),
            listOf(span("2026-10-12", 7, 11), span("2026-10-12", 19, 23)))
        val (blk, v) = PeriodReport.bestBlock(listOf(d), baku)!!
        assertEquals(HourBlock.EVENING, blk); assertEquals(7.5, v, 1e-9)       // 30 ₼ / 4 sa
        // sabah 12 ₼ / 4 sa = 3 < 7,5; yalnız 1 saatlik akşam vardiyası eşik altı kalır
        val thin = day("2026-10-13", listOf(trip("t", at("2026-10-13", 20), 99.0)), listOf(span("2026-10-13", 20, 21)))
        assertNull(PeriodReport.bestBlock(listOf(thin), baku))
        assertEquals(HourBlock.MORNING, PeriodReport.bestBlock(listOf(d.copy(trips = d.trips.filter { it.id != "e" })), baku)!!.first)
    }

    @Test fun shiftAcrossMidnightSplitsIntoBlocks() {
        // 22:00 → 02:00 ertesi gün: 22–23 akşam (60), 23–02 gece (180)
        val d = day("2026-10-13", emptyList(), listOf(at("2026-10-12", 22)..at("2026-10-13", 2)))
        val m = PeriodReport.blockMinutes(listOf(d), baku)
        assertEquals(60.0, m[HourBlock.EVENING]!!, 1e-9)
        assertEquals(180.0, m[HourBlock.NIGHT]!!, 1e-9)
        assertEquals(240.0, m.values.sum(), 1e-9)
        // gece dilimine düşen sipariş (00:30 teklif) gece diliminin payına girer
        val n = d.copy(trips = listOf(trip("n", at("2026-10-13", 0, 30), 18.0)))
        val (blk, v) = PeriodReport.bestBlock(listOf(n), baku)!!
        assertEquals(HourBlock.NIGHT, blk); assertEquals(6.0, v, 1e-9)   // 18 ₼ / 3 sa
    }

    @Test fun trendNeedsPreviousAndHandlesZero() {
        val a = PeriodReport.totals(listOf(day("2026-10-12", listOf(trip("a", at("2026-10-12", 10), 56.0)), listOf(span("2026-10-12", 9, 13)))))   // 14/sa
        val b = PeriodReport.totals(listOf(day("2026-10-05", listOf(trip("b", at("2026-10-05", 10), 50.0)), listOf(span("2026-10-05", 9, 13)))))   // 12,5/sa
        assertEquals(12.0, PeriodReport.trendPct(a, b)!!, 1e-9)
        assertNull(PeriodReport.trendPct(a, null))
        val zero = PeriodReport.totals(listOf(day("2026-10-05", emptyList(), emptyList())))
        assertNull(PeriodReport.trendPct(a, zero))
        assertNull(PeriodReport.trendPct(zero, b))
    }

    private val cur = listOf(
        day("2026-10-12", listOf(trip("a", at("2026-10-12", 10), 56.0)), listOf(span("2026-10-12", 9, 13)), km = 30.0),
        day("2026-10-16", listOf(trip("e", at("2026-10-16", 20), 70.0)), listOf(span("2026-10-16", 19, 23)), km = 20.0),
    )
    private val prev = listOf(day("2026-10-05", listOf(trip("b", at("2026-10-05", 10), 50.0)), listOf(span("2026-10-05", 9, 13))))

    @Test fun cardsTurkishTextAndTrend() {
        val l = lines(PeriodReport.cards(cur, prev, Period.WEEK, ::tr, baku))
        assertTrue(l.toString(), "Bu hafta" in l)
        assertTrue(l.toString(), "126.00 ₼" in l)
        assertTrue(l.toString(), "15.8₼ net/saat" in l)                 // 126 / 8 sa
        assertTrue("Önceki haftaya göre net/saat +%26" in l)           // (15,75−12,5)/12,5
        assertTrue(l.toString(), "En iyi gün: Cuma 17.5 ₼/sa" in l)
        assertTrue(l.toString(), "En iyi saat: 07–11 · 28.0 ₼/sa" in l)
        assertTrue("50.0 km mesafe" in l)
    }

    @Test fun cardsAzerbaijaniTextAndMonth() {
        val l = lines(PeriodReport.cards(cur, prev, Period.MONTH, ::az, baku))
        assertTrue("Bu ay" in l)
        assertTrue(l.toString(), "Əvvəlki aya görə xalis/saat +26%" in l)
        assertTrue(l.toString(), "Ən yaxşı gün: Cümə 17.5 ₼/saat" in l)
        assertTrue(l.toString(), "Ən yaxşı saat: 07–11 · 28.0 ₼/saat" in l)
        val w = lines(PeriodReport.cards(cur, prev, Period.WEEK, ::az, baku))
        assertTrue("Əvvəlki həftəyə görə xalis/saat +26%" in w)
    }

    @Test fun noPreviousOrBelowThresholdWritesNoTrendNorBest() {
        val oneShort = listOf(day("2026-10-12", listOf(trip("a", at("2026-10-12", 10), 10.0)), listOf(span("2026-10-12", 10, 11))))
        val l = lines(PeriodReport.cards(oneShort, emptyList(), Period.WEEK, ::tr, baku))
        assertFalse(l.toString(), l.any { it.startsWith("Önceki") })
        assertFalse(l.toString(), l.any { it.startsWith("En iyi") })
    }

    @Test fun energyNotMeasuredIsStatedAndNotInvented() {
        val l = lines(PeriodReport.cards(cur, prev, Period.WEEK, ::tr, baku))
        assertTrue(l.toString(), l.any { it.startsWith("Enerji ölçülmedi") })
        assertFalse(l.toString(), l.any { it.endsWith("Wh") })
        val t = PeriodReport.totals(cur)
        assertNull(t.whPerKm)
    }

    @Test fun energyWithoutPriceKeepsDayReportNote() {
        val trips = listOf(trip("a", at("2026-10-12", 10), 40.0, usedWh = 500.0, coveredMs = 600_000), trip("b", at("2026-10-12", 12), 40.0))
        val d = day("2026-10-12", trips, listOf(span("2026-10-12", 9, 13)), km = 25.0)
        val l = lines(PeriodReport.cards(listOf(d), emptyList(), Period.WEEK, ::tr, baku))
        assertTrue(l.toString(), l.any { it.contains("kWh fiyatı girilmediği için maliyet hesaba katılmadı") && it.contains("1 siparişte scooter verisi eksik") })
        assertTrue(l.toString(), "500 Wh enerji" in l)
        assertTrue(l.toString(), "20 Wh/km tüketim" in l)
        assertTrue(l.toString(), "— maliyet" in l)
    }

    @Test fun energyCostedShowsCostAndMissingCount() {
        val trips = listOf(trip("a", at("2026-10-12", 10), 40.0, usedWh = 1000.0, coveredMs = 600_000), trip("b", at("2026-10-12", 12), 40.0))
        val d = day("2026-10-12", trips, listOf(span("2026-10-12", 9, 13)), km = 50.0, prices = priced)   // 1 kWh × 0,10 / 1,0 = 0,10 ₼
        val t = PeriodReport.totals(listOf(d))
        assertEquals(0.10, t.energyCost, 1e-9); assertEquals(79.90, t.net, 1e-9); assertEquals(20.0, t.whPerKm!!, 1e-9)
        val l = lines(PeriodReport.cards(listOf(d), emptyList(), Period.WEEK, ::tr, baku))
        assertTrue(l.toString(), "0.10₼ maliyet" in l)
        assertTrue(l.toString(), l.any { it.contains("1 siparişte scooter verisi eksik") })
        val la = lines(PeriodReport.cards(listOf(d), emptyList(), Period.WEEK, ::az, baku))
        assertTrue(la.toString(), la.any { it.contains("1 sifarişdə skuter məlumatı əskikdir") })
        assertNotNull(la.firstOrNull { it.contains("xərc") })
    }
}
