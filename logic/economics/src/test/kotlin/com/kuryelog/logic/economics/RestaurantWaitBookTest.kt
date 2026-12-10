package com.kuryelog.logic.economics

import com.kuryelog.logic.capture.CourierParser
import com.kuryelog.logic.capture.OwnLines
import com.kuryelog.logic.core.Clock
import com.kuryelog.logic.core.KuryelogPrefs
import com.kuryelog.logic.core.LogStore
import com.kuryelog.logic.core.OfferSummary
import com.kuryelog.logic.economics.insights.RestaurantWaitBook
import com.kuryelog.logic.orders.DeliveryCore
import com.kuryelog.logic.orders.OfferSummaries
import com.kuryelog.logic.orders.OnlineSessions
import com.kuryelog.logic.orders.OverlayText
import com.kuryelog.logic.orders.PickupRecord
import com.kuryelog.logic.orders.TripRecord
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.ZoneId

/** S47 C3b: restoran bekleme rozeti (yalnız yavaş restoranda, adsız), 10 dk önbellek, özet gidiş-dönüşü ve sipariş kartı satırı. */
class RestaurantWaitBookTest {
    private val tr = { a: String, _: String -> a }
    private val az = { _: String, b: String -> b }
    private val t0 = 1791295200000L
    private val day = 86_400_000L
    private var seq = 0

    private fun trips(name: String, mins: List<Double>) = mins.map {
        TripRecord("t${seq++}", "wolt", null, t0 - day, pickups = mutableListOf(PickupRecord(name, null, arrivedAt = t0 - day - (it * 60_000).toLong(), pickedAt = t0 - day)))
    }

    @Test fun bookCachesTenMinutes() {
        var now = t0; var calls = 0
        val book = RestaurantWaitBook({ calls++; trips("Izmir Doner", listOf(10.0, 12.0, 14.0)) }, { now })
        assertNotNull(book.of("Izmir Doner")); book.of("izmir doner"); assertEquals(1, calls)
        now += RestaurantWaitBook.CACHE_MS - 1; book.of("Izmir Doner"); assertEquals(1, calls)
        now += 1; book.of("Izmir Doner"); assertEquals(2, calls)
        assertNull(book.of(null)); assertNull(book.of("Başka Yer"))
    }

    @Test fun cardLineNeedsThreeSamplesAndIsBilingual() {
        val book = RestaurantWaitBook({ trips("Pizza", listOf(5.0, 6.0, 7.0)) + trips("Kebap", listOf(5.0, 6.0)) }, { t0 })
        assertEquals("Bu restoranda bekleme ort. 6 dk (3 sipariş)", book.cardLine("Pizza", tr))
        assertEquals("Bu restoranda gözləmə ort. 6 dəq (3 sifariş)", book.cardLine("Pizza", az))
        assertNull(book.cardLine("Kebap", tr)); assertNull(book.cardLine(null, tr)); assertNull(book.cardLine("Yok", tr))
    }

    @Test fun slowRestaurantTextAndOwnLine() {
        assertEquals("Restoran yavaş · ort. 11 dk", OverlayText.slowRestaurant(11.0, tr))
        assertEquals("Restoran ləngdir · ort. 11 dəq", OverlayText.slowRestaurant(11.0, az))
        assertEquals("Restoran yavaş · ort. 12 dk", OverlayText.slowRestaurant(11.5, tr))
        for (t in listOf(tr, az)) assertTrue(OwnLines.isOwn(OverlayText.slowRestaurant(11.0, t)))
        assertTrue(OwnLines.isOwn("Restoran yavaş · ort. 9 dk"))
        assertFalse("a restaurant card line is not WEEM's own", OwnLines.isOwn("Restoran yavaş mı"))
    }

    @get:Rule val tmp = TemporaryFolder()
    private val baku = ZoneId.of("Asia/Baku")
    private val wolt = "com.wolt.courierapp"
    private val dms = "40°22'40\"N 49°53'31\"E"

    private inner class Rig(history: List<TripRecord>?) {
        val log = LogStore(File(tmp.root, "logs-${System.nanoTime()}"), now = { t0 }, zone = { baku })
        val obs = EconomicsObserver(object : EconomicsObserver.Env {
            override val log = this@Rig.log
            override val prefs = KuryelogPrefs.Memory().apply { put(mapOf("commission" to 20f)) }
            override val clock = object : Clock { override fun wallMs() = t0; override fun monoMs() = t0; override fun zone() = baku }
            override val restaurantWaits = history?.let { h -> RestaurantWaitBook({ h }, { t0 }) }
        })
        val core = DeliveryCore().apply { start() }
        val sessions = OnlineSessions()
        init {
            val o = CourierParser.parse(wolt, listOf("Ready in 3 min", "Decline", "₼2.31", "2 stops (2.8 km) • 8–16 min", "Izmir Doner",
                "Neftchilar ave. 1", "Customer drop-off", dms, "Accept"), listOf("Accept", "Decline"), t0, "accessibility")
            sessions.observe(o)
            val before = core.pending.values.associateBy { it.id }
            obs.frame(o, core.observe(o), before, core, sessions.openSessions(), t0)
        }
        val offer get() = core.pending.getValue(wolt)
        fun badge(names: Boolean = false) = OverlayText.badge(core, sessions, 0, names, { 20.0 }, { "Wolt" }, tr, obs::rangeWarnKm, { obs.pickupWaitLine(it, tr) }) { obs.rangeLine(it, tr) }
        fun oldBadge() = OverlayText.badge(core, sessions, 0, false, { 20.0 }, { "Wolt" }, tr, obs::rangeWarnKm) { obs.rangeLine(it, tr) }
    }

    @Test fun slowRestaurantAddsLineAndSummaryField() {
        val r = Rig(trips("Izmir Doner", listOf(10.0, 12.0, 14.0)))
        assertEquals("Restoran yavaş · ort. 12 dk", r.obs.pickupWaitLine(r.offer, tr))
        assertEquals("Restoran ləngdir · ort. 12 dəq", r.obs.pickupWaitLine(r.offer, az))
        assertTrue(r.badge().lines().contains("Restoran yavaş · ort. 12 dk"))
        assertFalse("no restaurant name in the badge", r.badge().contains("Izmir"))
        val s = OfferSummaries.of(true, r.core.pending.values, t0, annotator = r.obs).single()
        assertEquals(12.0, s.pickupWaitMin!!, 1e-9)
        assertEquals(12.0, OfferSummary.parse(s.toJson())!!.pickupWaitMin!!, 1e-9)
    }

    @Test fun notSlowOrUnknownMeansNoLineAndTheOldBadge() {
        for (h in listOf(trips("Izmir Doner", listOf(2.0, 3.0, 4.0)), trips("Izmir Doner", listOf(10.0, 12.0)), trips("Başka", listOf(10.0, 12.0, 14.0)), null)) {
            val r = Rig(h)
            assertNull(r.obs.pickupWaitLine(r.offer, tr))
            assertEquals(r.oldBadge(), r.badge())
            assertNull(OfferSummaries.of(true, r.core.pending.values, t0, annotator = r.obs).single().pickupWaitMin)
        }
    }

    @Test fun summaryWithoutFieldParsesAsNull() {
        val s = OfferSummary("k", com.kuryelog.logic.core.CourierPlatform.WOLT, 1L, 2L, true)
        assertNull(OfferSummary.parse(s.toJson())!!.pickupWaitMin)
    }
}
