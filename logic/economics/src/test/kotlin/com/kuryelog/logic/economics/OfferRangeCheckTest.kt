package com.kuryelog.logic.economics

import com.kuryelog.logic.capture.CourierParser
import com.kuryelog.logic.capture.OwnLines
import com.kuryelog.logic.core.Clock
import com.kuryelog.logic.core.KuryelogPrefs
import com.kuryelog.logic.core.LogStore
import com.kuryelog.logic.core.RangeBattery
import com.kuryelog.logic.core.RangeLeg
import com.kuryelog.logic.core.RangePort
import com.kuryelog.logic.economics.ShadowMode.RangeMargin
import com.kuryelog.logic.orders.DeliveryCore
import com.kuryelog.logic.orders.OfferSummaries
import com.kuryelog.logic.orders.OnlineSessions
import com.kuryelog.logic.orders.OverlayText
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.ZoneId

/** S47 C2: teklif + iki batarya menzil kontrolü (yalnız gösterim): eşikler, üst sınır, satır metinleri, rozet ve özet bağlaması. */
class OfferRangeCheckTest {
    private val tr = { a: String, _: String -> a }
    private val az = { _: String, b: String -> b }
    private val work = 20.0
    private val need = EconomicsV2.escapeNeedWh(work, 6.4)
    private fun margin(av: Double, home: Double? = 6.4) = RangeMargin(av, "ble_fresh", work, home, home?.let { EconomicsV2.escapeNeedWh(work, it) })

    @Test fun thresholds() {
        assertEquals(RangeVerdict.SHORT, OfferRangeChecks.of(margin(need - 0.1), null, null, 600.0, 0.0)!!.verdict)
        assertEquals(RangeVerdict.TIGHT, OfferRangeChecks.of(margin(need), null, null, 600.0, 0.0)!!.verdict)
        assertEquals(RangeVerdict.TIGHT, OfferRangeChecks.of(margin(need * 1.14), null, null, 600.0, 0.0)!!.verdict)
        assertEquals(RangeVerdict.ENOUGH, OfferRangeChecks.of(margin(need * 1.15), null, null, 600.0, 0.0)!!.verdict)
        assertEquals(need, OfferRangeChecks.of(margin(need), null, null, 600.0, 0.0)!!.needWh, 1e-9)
    }

    @Test fun upperBoundFlagAndUnknowns() {
        val b = OfferRangeChecks.of(margin(500.0, home = null), 2.8, 3.6, 600.0, 0.0)!!
        assertTrue(b.homeKmIsBound); assertEquals(6.4, b.homeKm, 1e-9)
        assertEquals(EconomicsV2.escapeNeedWh(work, 6.4), b.needWh, 1e-9)
        assertFalse(OfferRangeChecks.of(margin(500.0), 2.8, 3.6, 600.0, 0.0)!!.homeKmIsBound)
        assertNull("no home km and no bound", OfferRangeChecks.of(margin(500.0, home = null), 2.8, null, 600.0, 0.0))
        assertNull(OfferRangeChecks.of(margin(500.0, home = null), null, 3.6, 600.0, 0.0))
        assertNull(OfferRangeChecks.of(null, 2.8, 3.6, 600.0, 0.0))
    }

    @Test fun afterPercentNeedsCapacity() {
        assertNull(OfferRangeChecks.of(margin(500.0), null, null, null, 0.0)!!.afterPct)
        val pct = OfferRangeChecks.of(margin(500.0), null, null, 600.0, 0.0)!!.afterPct!!
        val whk = EconomicsV2.pri(EconomicsV2.PRIORS).whPerKm
        assertEquals((500.0 - work - 6.4 * whk) / 600.0 * 100.0, pct, 1e-9)
    }

    @Test fun lines() {
        val enough = OfferRangeChecks.of(margin(need * 2), null, null, 600.0, 0.0)!!
        val pct = Math.round(enough.afterPct!!)
        assertEquals("Menzil yeter · eve dönünce ~%$pct", OfferRangeChecks.line(enough, tr))
        assertEquals("Məsafə çatır · evə qayıdanda ~$pct%", OfferRangeChecks.line(enough, az))
        assertEquals("Menzil yeter", OfferRangeChecks.line(enough.copy(afterPct = null), tr))
        val tight = OfferRangeChecks.of(margin(need), null, null, 600.0, 0.0)!!
        assertEquals("Menzil sınırda · eve ~6.4 km", OfferRangeChecks.line(tight, tr))
        assertEquals("Məsafə sərhəddədir · evə ~6.4 km", OfferRangeChecks.line(tight, az))
        assertEquals("Menzil sınırda · eve ≤6.4 km · 2 batarya", OfferRangeChecks.line(tight.copy(homeKmIsBound = true, bothPacks = true), tr))
        assertEquals("Məsafə sərhəddədir · evə ≤6.4 km · 2 batareya", OfferRangeChecks.line(tight.copy(homeKmIsBound = true, bothPacks = true), az))
        val short = OfferRangeChecks.of(margin(need - 1), null, null, 600.0, 0.0)!!
        assertEquals(OverlayText.rangeWarning(6.4, tr), OfferRangeChecks.line(short, tr))
        assertEquals("Batarya yetmeyebilir · eve ~6.4 km", OfferRangeChecks.line(short, tr))
        assertEquals("Batarya yetmeyebilir · eve ≤6.4 km · 2 batarya", OfferRangeChecks.line(short.copy(homeKmIsBound = true, bothPacks = true), tr))
        for (c in listOf(enough, enough.copy(afterPct = null), tight, tight.copy(homeKmIsBound = true, bothPacks = true), short, short.copy(bothPacks = true, homeKmIsBound = true)))
            for (t in listOf(tr, az)) assertTrue(OfferRangeChecks.line(c, t), OwnLines.isOwn(OfferRangeChecks.line(c, t)))
    }

    // ---- observer wiring -----------------------------------------------------------------------------------------------------

    @get:Rule val tmp = TemporaryFolder()
    private val baku = ZoneId.of("Asia/Baku")
    private val wolt = "com.wolt.courierapp"
    private val t0 = 1791295200000L
    private val dms = "40°22'40\"N 49°53'31\"E"

    private class FakeRange(val ble: RangeBattery, val leg: RangeLeg?) : RangePort {
        override fun battery() = ble
        override suspend fun rideTo(fromLat: Double, fromLon: Double, toLat: Double, toLon: Double): RangeLeg? = leg
    }

    private inner class Rig(battery: RangeBattery, on: Boolean? = null) {
        val prefs = KuryelogPrefs.Memory().apply {
            put(mapOf(KuryelogPrefs.HOME_LAT to "40.4093", KuryelogPrefs.HOME_LON to "49.8671"))
            if (on != null) put(mapOf(KuryelogPrefs.RANGE_WARN to on))
            put(mapOf("commission" to 20f))
        }
        val log = LogStore(File(tmp.root, "logs-${System.nanoTime()}"), now = { t0 }, zone = { baku })
        val obs = EconomicsObserver(object : EconomicsObserver.Env {
            override val log = this@Rig.log
            override val prefs = this@Rig.prefs
            override val clock = object : Clock { override fun wallMs() = t0; override fun monoMs() = t0; override fun zone() = baku }
            override val range: RangePort = FakeRange(battery, RangeLeg(6.4, 21.0, 90.0))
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
        fun badge() = OverlayText.badge(core, sessions, 0, false, { 20.0 }, { "Wolt" }, tr, obs::rangeWarnKm) { obs.rangeLine(it, tr) }
        fun oldBadge() = OverlayText.badge(core, sessions, 0, false, { 20.0 }, { "Wolt" }, tr, obs::rangeWarnKm)
    }

    @Test fun lowBatteryShowsTheOldWarningLineAsTheShortLine() {
        val r = Rig(RangeBattery(6.7, 40.0, RangeBattery.ESTIMATOR, 0L))
        assertEquals(RangeVerdict.SHORT, r.obs.rangeCheck(r.offer)!!.verdict)
        assertEquals("Batarya yetmeyebilir · eve ~6.4 km", r.obs.rangeLine(r.offer, tr))
        assertEquals("the overlay text is the same as before", r.oldBadge(), r.badge())
        assertEquals("short", OfferSummaries.of(true, r.core.pending.values, t0, annotator = r.obs).single().rangeVerdict)
    }

    @Test fun plentyOfBatteryShowsTheEnoughLineAndBothPacksCount() {
        val r = Rig(RangeBattery(98.0, 585.0, RangeBattery.ESTIMATOR, 0L))
        val line = r.obs.rangeLine(r.offer, tr)!!
        assertTrue(line, line.startsWith("Menzil yeter · eve dönünce ~%"))
        assertTrue(r.badge().lines().contains(line))
        assertFalse(r.oldBadge().contains("Menzil"))
        val s = OfferSummaries.of(true, r.core.pending.values, t0, annotator = r.obs).single()
        assertEquals("enough", s.rangeVerdict); assertNotNull(s.rangeAfterPct)
        val two = Rig(RangeBattery(50.0, 299.0, RangeBattery.BLE_FRESH, t0, 280.8, 60.0))
        assertTrue(two.obs.rangeLine(two.offer, tr)!!.endsWith(" · 2 batarya"))
        assertTrue(two.obs.rangeLine(two.offer, az)!!.endsWith(" · 2 batareya"))
    }

    @Test fun switchedOffMeansNoLine() {
        val r = Rig(RangeBattery(6.7, 40.0, RangeBattery.ESTIMATOR, 0L), on = false)
        assertNull(r.obs.rangeLine(r.offer, tr)); assertNull(r.obs.rangeCheck(r.offer))
        assertEquals(r.oldBadge(), r.badge())
        assertNull(OfferSummaries.of(true, r.core.pending.values, t0, annotator = r.obs).single().rangeVerdict)
    }
}
