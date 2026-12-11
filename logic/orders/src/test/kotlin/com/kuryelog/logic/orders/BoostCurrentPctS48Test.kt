package com.kuryelog.logic.orders

import com.kuryelog.logic.capture.CourierParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.TimeZone

/** S48-11: `BoostLog.currentPct` (teklif kartı olmadan Wolt boost yüzdesi): plan dilimi, taze ve etkin ana ekran, bayat → null, Bolt çarpanı → null. */
class BoostCurrentPctS48Test {
    private val wolt = "com.wolt.courierapp"
    private val bolt = "com.bolt.food.courier"
    private val baku = TimeZone.getTimeZone("Asia/Baku")
    private fun ms(day: String, clock: String) = PlatformHistory.toMs(day, clock, baku)
    private fun obs(pkg: String, at: Long, vararg text: String) = CourierParser.parse(pkg, text.toList(), emptyList(), at, "ocr")
    private val list = arrayOf("Earn extra", "Coming up later", "Today", "Hər sifariş üçün əlavə 15%", "18:00-19:00")

    @Test fun planSliceGivesThePercentage() {
        val b = BoostLog()
        b.observe(obs(wolt, ms("2026-10-16", "17:12"), *list), "2026-10-16", null)
        assertEquals(15.0, b.currentPct(wolt, ms("2026-10-16", "18:30"))!!, 1e-9)
        assertNull(b.currentPct(wolt, ms("2026-10-16", "19:30")))
    }

    @Test fun freshActiveHomeElseNull() {
        val b = BoostLog()
        val t0 = ms("2026-10-16", "12:00")
        val home = obs(wolt, t0, "Expect a task soon", "Delivery demand", "Medium").copy(bonusPct = 25, boostPct = null, boostSlots = emptyList())
        b.observe(home, "2026-10-16", null)
        assertEquals(25.0, b.currentPct(wolt, t0 + 60_000)!!, 1e-9)
        assertNull("bayat", b.currentPct(wolt, t0 + 31 * 60_000L))
        val announced = BoostLog()
        announced.observe(home.copy(bonusPct = null, boostPct = 30, boostStartsInMin = 240), "2026-10-16", null)
        assertNull("duyurulmuş, etkin değil", announced.currentPct(wolt, t0 + 1_000))
    }

    @Test fun boltMultiplierIsNotAPercentage() {
        val b = BoostLog()
        val t0 = ms("2026-10-16", "12:00")
        b.observe(obs(bolt, t0, "1.6x", "Looking for orders", "Go offline"), "2026-10-16", null)
        assertNull(b.currentPct(bolt, t0 + 1_000))
    }
}
