package com.kuryelog.logic.economics.insights

import com.kuryelog.logic.capture.CourierObservation
import com.kuryelog.logic.capture.ScreenStage
import com.kuryelog.logic.economics.DayReport
import com.kuryelog.logic.economics.NetSettings
import com.kuryelog.logic.economics.OfferGeo
import com.kuryelog.logic.orders.OfferState
import com.kuryelog.logic.orders.OnlineSessions
import com.kuryelog.logic.orders.OrderHistory
import com.kuryelog.logic.orders.TripPhase
import com.kuryelog.logic.orders.TripRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

/** S47 C1a: kazanç haritası toplama, eşikler, katmanlar, öneri, JSON ve metin. */
class EarningsHeatTest {
    private val baku = ZoneId.of("Asia/Baku")
    private val wolt = "com.wolt.courierapp"
    private val day = "2026-10-15"
    private fun at(h: Int, m: Int = 0, s: Int = 0) = ZonedDateTime.of(LocalDate.parse(day).atTime(h, m, s), baku).toInstant().toEpochMilli()
    private fun tl(tr: String, @Suppress("UNUSED_PARAMETER") az: String) = tr
    private fun azl(@Suppress("UNUSED_PARAMETER") tr: String, az: String) = az

    private val lat = 40.4000
    private val lon = 49.8500
    private val here = HeatGrid.cellOf(lat, lon)!!

    private fun trip(id: String, offerAt: Long, accepted: Long, done: Long?, gross: Double? = 10.0, olat: Double? = lat, olon: Double? = lon,
                     acc: Double? = 10.0, age: Long? = 1_000, inferred: Boolean = false): TripRecord {
        val obs = CourierObservation(wolt, offerAt, ScreenStage.OFFER, true, "test", emptyList(), emptyList(), gross = gross, restaurant = "R")
        val offer = OfferState("o-$id", wolt, offerAt, obs, lat = olat, lon = olon, gpsAccuracyM = acc, gpsAgeMs = age)
        val t = TripRecord(id, wolt, offer, accepted, if (done != null || inferred) TripPhase.FINISHED else TripPhase.TO_RESTAURANT, completedAt = if (inferred) null else done)
        if (inferred) { t.phase = TripPhase.END_UNCONFIRMED; t.deliveredInferredAt = done }
        return t
    }

    private fun facts(trips: List<TripRecord> = emptyList(), shift: List<LongRange> = listOf(at(7)..at(13)),
                      online: List<LongRange> = listOf(at(7)..at(13))): DayFacts {
        val d = OrderHistory.Day(day, trips)
        return DayFacts(day, trips, online.map { OnlineSessions.Closed(wolt, it.first, it.last, true, true, "x", 0, 0, 0) }, shift, 0.0,
            DayReport.build(d, emptyList(), NetSettings.Prices(null, 100.0, null)))
    }

    private fun pts(from: Long, n: Int, stepMs: Long = 10_000, plat: Double = lat, plon: Double = lon, acc: Double? = 10.0) =
        (0 until n).map { GpsPoint(from + it * stepMs, plat, plon, acc, 0.0) }

    private fun stat(c: HeatCell, block: HourBlock = HourBlock.NOON, wait: Double = 100.0, order: Double = 20.0, orders: Int = 4, net: Double = 40.0) =
        HeatStat(c, block, wait, order, orders, net)

    // ── bekleme ─────────────────────────────────────────────────────────────────────────────────────────
    @Test fun waitingTimeAccumulatesInTheCellAndBlock() {
        val s = EarningsHeat.dayStats(facts(), pts(at(9), 61).asSequence(), baku)
        assertEquals(1, s.size)
        assertEquals(here, s[0].cell)
        assertEquals(HourBlock.MORNING, s[0].block)
        assertEquals(10.0, s[0].waitMin, 1e-9)
        assertEquals(0, s[0].orders)
    }

    @Test fun gapsOverThirtySecondsAreNotCounted() {
        val g = listOf(GpsPoint(at(9), lat, lon, 10.0, 0.0), GpsPoint(at(9, 0, 31), lat, lon, 10.0, 0.0), GpsPoint(at(9, 1, 1), lat, lon, 10.0, 0.0))
        val s = EarningsHeat.dayStats(facts(), g.asSequence(), baku)
        assertEquals(0.5, s.single().waitMin, 1e-9)   // yalnız son 30 sn
    }

    @Test fun offlineOutsideShiftAndInsideOrderAreNotWaiting() {
        assertTrue(EarningsHeat.dayStats(facts(online = emptyList()), pts(at(9), 20).asSequence(), baku).isEmpty())
        assertTrue(EarningsHeat.dayStats(facts(shift = listOf(at(10)..at(11))), pts(at(9), 20).asSequence(), baku).isEmpty())
        val inOrder = facts(listOf(trip("a", at(8, 58), at(9), at(9, 20))))
        val s = EarningsHeat.dayStats(inOrder, pts(at(9, 5), 20).asSequence(), baku)
        assertEquals(0.0, s.sumOf { it.waitMin }, 1e-9)
    }

    @Test fun openOrderBlocksWaitingForAtMostAnHour() {
        val open = facts(listOf(trip("a", at(8, 58), at(9), null)))
        assertEquals(0.0, EarningsHeat.dayStats(open, pts(at(9, 30), 20).asSequence(), baku).sumOf { it.waitMin }, 1e-9)
        assertTrue(EarningsHeat.dayStats(open, pts(at(10, 30), 20).asSequence(), baku).sumOf { it.waitMin } > 0.0)
    }

    @Test fun poorOrUnknownAccuracyIsIgnored() {
        assertTrue(EarningsHeat.dayStats(facts(), pts(at(9), 20, acc = 100.0).asSequence(), baku).isEmpty())
        assertTrue(EarningsHeat.dayStats(facts(), pts(at(9), 20, acc = null).asSequence(), baku).isEmpty())
    }

    @Test fun waitIsAttributedToTheFirstPointsCell() {
        val g = listOf(GpsPoint(at(9), lat, lon, 10.0, 0.0), GpsPoint(at(9, 0, 10), lat + 0.01, lon, 10.0, 0.0), GpsPoint(at(9, 0, 20), lat + 0.01, lon, 10.0, 0.0))
        val s = EarningsHeat.dayStats(facts(), g.asSequence(), baku)
        assertEquals(2, s.size)
        assertEquals(10.0 / 60, s.first { it.cell == here }.waitMin, 1e-9)
        assertEquals(10.0 / 60, s.first { it.cell != here }.waitMin, 1e-9)
    }

    @Test fun gpsIsStreamedOnceWithoutBuffering() {
        var pulled = 0
        val seq = generateSequence(0) { if (it < 20_000) it + 1 else null }.map { pulled++; GpsPoint(at(9) + it * 1_000L, lat, lon, 10.0, 0.0) }
        val s = EarningsHeat.dayStats(facts(), seq, baku)
        assertEquals(20_001, pulled)
        assertTrue(s.sumOf { it.waitMin } > 200.0)
    }

    // ── sipariş atfı ────────────────────────────────────────────────────────────────────────────────────
    @Test fun orderUsesOfferPositionAndOfferHourBlock() {
        val t = trip("a", at(22, 58), at(23, 1), at(23, 21), gross = 10.0)
        val s = EarningsHeat.dayStats(facts(listOf(t), shift = emptyList()), emptySequence(), baku).single()
        assertEquals(here, s.cell)
        assertEquals(HourBlock.EVENING, s.block)   // kabul 23:01 (gece) ama teklif 22:58 (akşam)
        assertEquals(1, s.orders)
        assertEquals(10.0, s.net, 1e-9)
        assertEquals(20.0, s.orderMin, 1e-9)
    }

    @Test fun orderFallsBackToNearestGpsWithinAMinute() {
        val t = trip("a", at(9), at(9, 1), at(9, 21), olat = null, olon = null)
        val g = listOf(GpsPoint(at(9, 0, 40), lat + 0.02, lon, 10.0, 0.0), GpsPoint(at(9, 0, 10), lat, lon, 10.0, 0.0), GpsPoint(at(9, 0, 55), lat, lon, 100.0, 0.0))
        val s = EarningsHeat.dayStats(facts(listOf(t), shift = emptyList()), g.asSequence(), baku).single()
        assertEquals(here, s.cell)   // en yakın iyi nokta 09:00:10 (10 sn); 09:00:55 doğruluğu kötü
        assertEquals(1, s.orders)
    }

    @Test fun staleOrInaccurateOfferPositionFallsBackAndMissingBothSkipsTheOrder() {
        val stale = trip("a", at(9), at(9, 1), at(9, 21), age = 45_000)
        val bad = trip("b", at(9), at(9, 1), at(9, 21), acc = 90.0)
        val g = listOf(GpsPoint(at(9, 0, 5), lat + 0.02, lon, 10.0, 0.0))
        val far = HeatGrid.cellOf(lat + 0.02, lon)!!
        assertEquals(far, EarningsHeat.dayStats(facts(listOf(stale), shift = emptyList()), g.asSequence(), baku).single().cell)
        assertEquals(far, EarningsHeat.dayStats(facts(listOf(bad), shift = emptyList()), g.asSequence(), baku).single().cell)
        assertTrue(EarningsHeat.dayStats(facts(listOf(stale), shift = emptyList()), emptySequence(), baku).isEmpty())
        val tooFar = listOf(GpsPoint(at(9, 3), lat, lon, 10.0, 0.0))
        assertTrue(EarningsHeat.dayStats(facts(listOf(stale), shift = emptyList()), tooFar.asSequence(), baku).isEmpty())
    }

    @Test fun undeliveredOrUnpricedOrdersAreNotCountedButUnverifiedDeliveriesAre() {
        val open = trip("a", at(9), at(9, 1), null)
        val unpriced = trip("b", at(9), at(9, 1), at(9, 21), gross = null)
        val inferred = trip("c", at(9), at(9, 1), at(9, 31), inferred = true)
        val s = EarningsHeat.dayStats(facts(listOf(open, unpriced, inferred), shift = emptyList()), emptySequence(), baku).single()
        assertEquals(1, s.orders)
        assertEquals(30.0, s.orderMin, 1e-9)
    }

    @Test fun nightBlockWrapsPastMidnight() {
        val late = trip("a", at(23, 30), at(23, 31), at(23, 50))
        val early = trip("b", at(1, 30), at(1, 31), at(1, 50))
        val s = EarningsHeat.dayStats(facts(listOf(late, early), shift = emptyList()), emptySequence(), baku).single()
        assertEquals(HourBlock.NIGHT, s.block)
        assertEquals(2, s.orders)
    }

    // ── eşikler, birleştirme ────────────────────────────────────────────────────────────────────────────
    @Test fun thresholdsGateNetPerHour() {
        assertEquals(20.0, stat(here, wait = 100.0, order = 20.0, orders = 4, net = 40.0).netPerHour!!, 1e-9)   // 40 / 2 sa
        assertNull(stat(here, orders = 2).netPerHour)
        assertNull(stat(here, wait = 60.0, order = 29.9, orders = 5).netPerHour)
        assertNotNull(stat(here, wait = 60.0, order = 30.0, orders = 3, net = 15.0).netPerHour)
    }

    @Test fun mergeSumsSameCellAndBlockOnly() {
        val a = listOf(stat(here, wait = 30.0, order = 10.0, orders = 2, net = 20.0), stat(here, HourBlock.EVENING, 5.0, 0.0, 0, 0.0))
        val b = listOf(stat(here, wait = 60.0, order = 20.0, orders = 1, net = 9.0), stat(HeatCell(1, 1)))
        val m = EarningsHeat.merge(listOf(a, b))
        assertEquals(3, m.size)
        val s = m.first { it.cell == here && it.block == HourBlock.NOON }
        assertEquals(90.0, s.waitMin, 1e-9); assertEquals(30.0, s.orderMin, 1e-9); assertEquals(3, s.orders); assertEquals(29.0, s.net, 1e-9)
        assertTrue(EarningsHeat.merge(emptyList()).isEmpty())
    }

    // ── katmanlar ───────────────────────────────────────────────────────────────────────────────────────
    private fun ranked(n: Int) = (1..n).map { stat(HeatCell(it, 0), wait = 60.0, order = 60.0, orders = 4, net = it * 2.0) }   // 2 sa → it ₼/sa

    @Test fun tilesSplitInto20_30_50PercentTiers() {
        val t = EarningsHeat.tiles(ranked(10), HourBlock.NOON)
        assertEquals(10, t.size)
        assertEquals(2, t.count { it.tier == 1 }); assertEquals(3, t.count { it.tier == 2 }); assertEquals(5, t.count { it.tier == 3 })
        assertEquals(setOf(9, 10), t.filter { it.tier == 1 }.map { it.cell.row }.toSet())
        assertEquals(10.0, t.first().netPerHour, 1e-9)
        assertEquals(1, EarningsHeat.tiles(ranked(1), HourBlock.NOON).single().tier)
    }

    @Test fun tilesSkipBelowThresholdAndOtherBlocksAndCapAtForty() {
        val mixed = ranked(3) + stat(HeatCell(50, 0), orders = 1) + stat(HeatCell(51, 0), HourBlock.NIGHT)
        assertEquals(3, EarningsHeat.tiles(mixed, HourBlock.NOON).size)
        val many = EarningsHeat.tiles(ranked(60), HourBlock.NOON)
        assertEquals(EarningsHeat.MAX_TILES, many.size)
        assertEquals(60.0, many.first().netPerHour, 1e-9)
        assertEquals(21.0, many.last().netPerHour, 1e-9)
        assertTrue(EarningsHeat.tiles(emptyList(), HourBlock.NOON).isEmpty())
    }

    // ── öneri ───────────────────────────────────────────────────────────────────────────────────────────
    private fun cellNorth(row: Int) = HeatCell(here.row + row, here.col)
    private fun good(c: HeatCell, perHour: Double, orders: Int = 5) = stat(c, wait = 60.0, order = 60.0, orders = orders, net = perHour * 2.0)

    @Test fun hintPicksBestWithinRadiusAndIgnoresFarOnes() {
        val me = HeatGrid.center(here)
        val stats = listOf(good(here, 8.0), good(cellNorth(3), 15.0), good(cellNorth(12), 40.0))   // 12 satır ≈ 6 km: yarıçap dışı
        val h = EarningsHeat.hint(stats, HourBlock.NOON, me)!!
        assertEquals(cellNorth(3), h.cell)
        assertEquals(15.0, h.netPerHour, 1e-9)
        assertEquals(1_500.0, h.distanceM!!, 30.0)
        assertEquals(0.0, h.bearingDeg!!, 1.0)
    }

    @Test fun hintTieGoesToTheNearerCellAndNoneInRangeGivesNull() {
        val me = HeatGrid.center(here)
        val h = EarningsHeat.hint(listOf(good(cellNorth(4), 12.0), good(cellNorth(2), 12.0)), HourBlock.NOON, me)!!
        assertEquals(cellNorth(2), h.cell)
        assertNull(EarningsHeat.hint(listOf(good(cellNorth(12), 40.0)), HourBlock.NOON, me))
        assertNull(EarningsHeat.hint(listOf(good(cellNorth(2), 12.0)), HourBlock.EVENING, me))
        assertNull(EarningsHeat.hint(listOf(stat(cellNorth(2), orders = 1)), HourBlock.NOON, me))
        assertNull(EarningsHeat.hint(listOf(good(cellNorth(2), -3.0)), HourBlock.NOON, me))
    }

    @Test fun hintWithoutPositionTakesTheGlobalBestWithoutDistance() {
        val h = EarningsHeat.hint(listOf(good(here, 8.0), good(cellNorth(40), 22.0)), HourBlock.NOON, null)!!
        assertEquals(cellNorth(40), h.cell)
        assertNull(h.distanceM); assertNull(h.bearingDeg)
    }

    // ── JSON ve metin ───────────────────────────────────────────────────────────────────────────────────
    @Test fun jsonRoundTripAndBadInput() {
        val s = stat(HeatCell(-2, 7), HourBlock.NIGHT, 12.5, 3.25, 6, 18.75)
        assertEquals(s, HeatStat.parse(s.toJson()))
        assertNull(HeatStat.parse(org.json.JSONObject("{}")))
        assertNull(HeatStat.parse(s.toJson().put("block", "YOK")))
        assertNull(HeatStat.parse(s.toJson().put("waitMin", -1)))
    }

    @Test fun hintTextInBothLanguagesWithoutCoordinates() {
        val h = HeatHint(HeatCell(1, 1), 14.2, 1_200.0, 45.0, 9)
        assertEquals("Şimdi en iyi bekleme: ~14 ₼/sa · 1,2 km KD (9 sipariş)", EarningsHeat.hintText(h, ::tl))
        assertEquals("İndi ən yaxşı gözləmə: ~14 ₼/saat · 1,2 km ŞmŞ (9 sifariş)", EarningsHeat.hintText(h, ::azl))
        assertEquals("Şimdi en iyi bekleme: ~14 ₼/sa · 850 m B (9 sipariş)", EarningsHeat.hintText(h.copy(distanceM = 850.0, bearingDeg = 270.0), ::tl))
        assertEquals("Şimdi en iyi bekleme: ~14 ₼/sa · 850 m K (9 sipariş)", EarningsHeat.hintText(h.copy(distanceM = 850.0, bearingDeg = 359.0), ::tl))
        assertEquals("Şimdi en iyi bekleme: ~14 ₼/sa (9 sipariş)", EarningsHeat.hintText(h.copy(distanceM = null, bearingDeg = null), ::tl))
        assertEquals("İndi ən yaxşı gözləmə: ~14 ₼/saat (9 sifariş)", EarningsHeat.hintText(h.copy(distanceM = null, bearingDeg = null), ::azl))
        val text = EarningsHeat.hintText(h, ::tl)
        assertTrue(!text.contains("40.") && !text.contains("49."))
    }

    @Test fun tierColorsAndWidthsFollowTheTier() {
        assertEquals(0xFF2E9E4F.toInt(), EarningsHeat.tierArgb(1, false))
        assertEquals(0xFF4CD27A.toInt(), EarningsHeat.tierArgb(1, true))
        assertEquals(0xFFE0A100.toInt(), EarningsHeat.tierArgb(2, false))
        assertEquals(0xFFFFC83D.toInt(), EarningsHeat.tierArgb(2, true))
        assertEquals(0xFF8A8F98.toInt(), EarningsHeat.tierArgb(3, false))
        assertEquals(0xFFB0B5BD.toInt(), EarningsHeat.tierArgb(3, true))
        // Aralık dışı katman en yakın uca düşer.
        assertEquals(EarningsHeat.tierArgb(1, false), EarningsHeat.tierArgb(0, false))
        assertEquals(EarningsHeat.tierArgb(3, true), EarningsHeat.tierArgb(9, true))
        assertEquals(listOf(4f, 3f, 2f), (1..3).map { EarningsHeat.tierWidthDp(it) })
        // Her katman opak (alfa 0xFF).
        for (t in 1..3) for (d in listOf(false, true)) assertEquals(0xFF, (EarningsHeat.tierArgb(t, d) ushr 24) and 0xFF)
    }

    @Test fun hintOnlyWhenShiftOpenNoRouteNoOpenOrderAndLayerOn() {
        assertTrue(EarningsHeat.hintWanted(shiftActive = true, hasRoute = false, busy = false, layerOn = true))
        assertTrue(!EarningsHeat.hintWanted(shiftActive = false, hasRoute = false, busy = false, layerOn = true))
        assertTrue(!EarningsHeat.hintWanted(shiftActive = true, hasRoute = true, busy = false, layerOn = true))
        assertTrue(!EarningsHeat.hintWanted(shiftActive = true, hasRoute = false, busy = true, layerOn = true))
        assertTrue(!EarningsHeat.hintWanted(shiftActive = true, hasRoute = false, busy = false, layerOn = false))
    }
}
