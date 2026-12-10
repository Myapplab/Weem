package com.kuryelog.logic.economics.insights

import com.kuryelog.logic.capture.CourierObservation
import com.kuryelog.logic.capture.ScreenStage
import com.kuryelog.logic.economics.DayReport
import com.kuryelog.logic.economics.NetSettings
import com.kuryelog.logic.orders.Block
import com.kuryelog.logic.orders.OfferState
import com.kuryelog.logic.orders.OnlineSessions
import com.kuryelog.logic.orders.OrderHistory
import com.kuryelog.logic.orders.PickupRecord
import com.kuryelog.logic.orders.Tone
import com.kuryelog.logic.orders.TripPhase
import com.kuryelog.logic.orders.TripRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.ZoneId

/** S47 C4: Wolt / Bolt Food karşılaştırması: oturum bölme, eşikler, %10 kuralı, tek platform, teslimsiz sipariş, TR/AZ metin. */
class PlatformCompareTest {
    private val baku = ZoneId.of("Asia/Baku")
    private val wolt = "com.wolt.courierapp"
    private val bolt = "ee.mtakso.driver"
    private fun tr(t: String, @Suppress("UNUSED_PARAMETER") a: String) = t
    private fun az(@Suppress("UNUSED_PARAMETER") t: String, a: String) = a
    private fun ms(date: String, h: Int, m: Int = 0) = LocalDateTime.parse("${date}T%02d:%02d:00".format(h, m)).atZone(baku).toInstant().toEpochMilli()

    private fun session(pkg: String, from: Long, to: Long) = OnlineSessions.Closed(pkg, from, to, true, true, "offline", 0, 0, 0)

    private fun trip(id: String, pkg: String, at: Long, gross: Double?, delivered: Boolean = true, minutes: Long = 20): TripRecord {
        val obs = CourierObservation(pkg, at, ScreenStage.OFFER, true, "test", emptyList(), emptyList(), gross = gross, restaurant = "R")
        return TripRecord(id, pkg, OfferState("o-$id", pkg, at, obs), at, if (delivered) TripPhase.FINISHED else TripPhase.TO_RESTAURANT,
            mutableListOf(PickupRecord("R", null)), completedAt = if (delivered) at + minutes * 60_000 else null)
    }

    private fun day(date: String, trips: List<TripRecord> = emptyList(), online: List<OnlineSessions.Closed> = emptyList()) =
        DayFacts(date, trips, online, emptyList(), 0.0, DayReport.build(OrderHistory.Day(date, trips), emptyList(), NetSettings.Prices(null, 100.0, null)))

    private fun slot(p: String, min: Double, orders: Int, net: Double) = PlatformSlot(p, min, orders, net, orders * 20.0)

    @Test fun sessionIsSplitAcrossBlocksAndMidnightWeekdays() {
        // 2026-10-15 Perşembe 22:30 → 23:30 Bolt; 22:30–23:00 EVENING, 23:00–23:30 NIGHT. 23:00 → 00:30 NIGHT (90 dk), 00:00 sonrası Cuma 30 dk.
        val d = day("2026-10-15", online = listOf(session(bolt, ms("2026-10-15", 22, 30), ms("2026-10-16", 0, 30))))
        val blocks = PlatformCompare.byBlock(listOf(d), baku)
        assertEquals(30.0, blocks.getValue(HourBlock.EVENING).getValue("Bolt Food").onlineMin, 1e-6)
        assertEquals(90.0, blocks.getValue(HourBlock.NIGHT).getValue("Bolt Food").onlineMin, 1e-6)
        val wd = PlatformCompare.byWeekday(listOf(d), baku)
        assertEquals(90.0, wd.getValue(DayOfWeek.THURSDAY).getValue("Bolt Food").onlineMin, 1e-6)
        assertEquals(30.0, wd.getValue(DayOfWeek.FRIDAY).getValue("Bolt Food").onlineMin, 1e-6)
        assertEquals(120.0, PlatformCompare.total(listOf(d)).getValue("Bolt Food").onlineMin, 1e-6)
    }

    @Test fun ordersGoToTheOfferHourBlockAndOnlyDeliveredCount() {
        val at = ms("2026-10-15", 19, 5)
        val d = day("2026-10-15", trips = listOf(trip("a", wolt, at, 10.0), trip("b", wolt, at + 60_000, 7.0, delivered = false), trip("c", wolt, ms("2026-10-15", 9), null)))
        val s = PlatformCompare.byBlock(listOf(d), baku)
        assertEquals(1, s.getValue(HourBlock.EVENING).getValue("Wolt").orders)
        assertEquals(10.0, s.getValue(HourBlock.EVENING).getValue("Wolt").net, 1e-6)
        assertEquals(20.0, s.getValue(HourBlock.EVENING).getValue("Wolt").avgOrderMin ?: 20.0, 1e-6) // eşik altı olsa da hata yok
        assertNull(s[HourBlock.MORNING])   // neti bilinmeyen sipariş sayılmaz
        assertEquals(1, PlatformCompare.total(listOf(d)).getValue("Wolt").orders)
    }

    @Test fun thresholdsGateEveryRatio() {
        val few = slot("Wolt", 119.0, 2, 20.0)
        assertNull(few.netPerOnlineHour); assertNull(few.ordersPerHour); assertNull(few.netPerOrder); assertNull(few.avgOrderMin)
        val ok = slot("Wolt", 120.0, 3, 30.0)
        assertEquals(15.0, ok.netPerOnlineHour!!, 1e-9)
        assertEquals(1.5, ok.ordersPerHour!!, 1e-9)
        assertEquals(10.0, ok.netPerOrder!!, 1e-9)
        assertEquals(20.0, ok.avgOrderMin!!, 1e-9)
    }

    @Test fun betterNeedsTenPercentAndBothAboveThreshold() {
        val w = slot("Wolt", 120.0, 4, 22.0)     // 11,0 ₼/sa
        assertEquals("Bolt Food", PlatformCompare.better(w, slot("Bolt Food", 120.0, 4, 24.2)))   // tam %10
        assertNull(PlatformCompare.better(w, slot("Bolt Food", 120.0, 4, 24.0)))                  // %9,1
        assertEquals("Wolt", PlatformCompare.better(slot("Bolt Food", 120.0, 4, 20.0), w))
        assertNull(PlatformCompare.better(w, slot("Bolt Food", 60.0, 4, 40.0)))                   // çevrimiçi eşik altı
        assertNull(PlatformCompare.better(w, slot("Bolt Food", 120.0, 2, 40.0)))                  // sipariş eşik altı
        assertNull(PlatformCompare.better(w, null)); assertNull(PlatformCompare.better(null, null))
    }

    private fun both(): List<DayFacts> {
        // Perşembe akşam: Wolt 3 saat 5 sipariş × 6 ₼ (10 ₼/sa), Bolt 3 saat 5 sipariş × 9 ₼ (15 ₼/sa).
        val f = ms("2026-10-15", 19); val t = ms("2026-10-15", 22)
        val wt = (0 until 5).map { trip("w$it", wolt, f + it * 1_800_000L, 6.0) }
        val bt = (0 until 5).map { trip("b$it", bolt, f + it * 1_800_000L, 9.0) }
        return listOf(day("2026-10-15", wt + bt, listOf(session(wolt, f, t), session(bolt, f, t))))
    }

    @Test fun cardsShowBoxesAndVerdictLinesInTurkish() {
        val cards = PlatformCompare.cards(both(), ::tr, baku)
        assertEquals(3, cards.size)
        assertEquals(Tone.WOLT, cards[0].tone); assertEquals(Tone.BOLT, cards[1].tone)
        val text = cards.toString()
        assertTrue(text, text.contains("19–23: Bolt Food daha iyi (15,0 ↔ 10,0 ₼/sa)"))
        assertTrue(text, text.contains("Perşembe: Bolt Food daha iyi (15,0 ↔ 10,0 ₼/sa)"))
        assertTrue(text, text.contains("iki uygulama birlikte açıkken süre ikisine de yazılır"))
        assertTrue(text, text.contains("₼/çevrimiçi saat"))
        assertFalse(text.contains("azərbaycan"))
    }

    @Test fun cardsInAzerbaijani() {
        val text = PlatformCompare.cards(both(), ::az, baku).toString()
        assertTrue(text, text.contains("19–23: Bolt Food daha yaxşıdır (15,0 ↔ 10,0 ₼/sa)"))
        assertTrue(text, text.contains("Cümə axşamı: "))
        assertTrue(text, text.contains("iki tətbiq birlikdə açıq olanda müddət ikisinə də yazılır"))
        assertFalse(text.contains("Perşembe"))
    }

    @Test fun insufficientDataTextWhenUnderThreshold() {
        val f = ms("2026-10-15", 19)
        val d = day("2026-10-15", listOf(trip("w", wolt, f, 6.0), trip("b", bolt, f, 9.0)), listOf(session(wolt, f, f + 3_600_000), session(bolt, f, f + 3_600_000)))
        assertTrue(PlatformCompare.cards(listOf(d), ::tr, baku).toString().contains("19–23: yetersiz veri"))
        assertTrue(PlatformCompare.cards(listOf(d), ::az, baku).toString().contains("19–23: məlumat azdır"))
        // Eşik altı kutuda "—".
        val box = PlatformCompare.cards(listOf(d), ::tr, baku)[0].blocks.filterIsInstance<Block.Tiles>().single().items
        assertEquals(listOf("—", "—", "—", "—"), box.map { it.value })
    }

    @Test fun singlePlatformGivesOnlyItsBoxAndNothingWithoutData() {
        val f = ms("2026-10-15", 10)
        val d = day("2026-10-15", online = listOf(session(wolt, f, f + 3 * 3_600_000L)))
        val cards = PlatformCompare.cards(listOf(d), ::tr, baku)
        assertEquals(1, cards.size)
        assertEquals(Tone.WOLT, cards[0].tone)
        assertTrue(PlatformCompare.cards(listOf(day("2026-10-15")), ::tr, baku).isEmpty())
        assertTrue(PlatformCompare.cards(emptyList(), ::tr, baku).isEmpty())
    }

    @Test fun noCustomerDataInCards() {
        val text = PlatformCompare.cards(both(), ::tr, baku).toString()
        assertNotNull(text)
        assertFalse(text.contains("+994"))
    }
}
