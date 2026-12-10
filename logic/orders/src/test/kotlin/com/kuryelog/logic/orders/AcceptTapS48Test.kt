package com.kuryelog.logic.orders

import com.kuryelog.logic.capture.CourierParser
import org.junit.Assert.*
import org.junit.Test
import java.util.TimeZone

/** S48-4 E3: "Accept" dokunuşu `acceptTap` olarak tutulur; kabul olayına `tapAt`, 20 sn içinde etkin kare gelmezse `accept_unconfirmed`. */
class AcceptTapS48Test {
    private val wolt = "com.wolt.courierapp"
    private val baku = TimeZone.getTimeZone("Asia/Baku")
    private fun obs(at: Long, vararg text: String) = CourierParser.parse(wolt, text.toList(), emptyList(), at, "ocr")
    private val t0 = PlatformHistory.toMs("2026-10-11", "18:01", baku)
    private fun offer(at: Long) = obs(at, "Decline", "Pickup 5 min", "AZN 2.61", "Expected earnings for the full delivery",
        "Delivery from", "Borani Sahil", "Route distance", "2 km", "Estimated", "9 - 17 min", "Accept", "Uzeyir Hajibayli str. 17, AZ1000 Baku")
    private fun pickup(at: Long) = obs(at, "Pickup 6 min", "Pickup from", "Borani Sahil", "Uzeyir Hajibayli str. 17, AZ1000 Baku")

    @Test fun acceptTapIsKeptAndPutOnTheAcceptedEvent() {
        val c = DeliveryCore().also { it.start() }
        c.observe(offer(t0)); c.observe(offer(t0 + 1_500))
        c.click(wolt, "Accept", t0 + 3_000)
        assertEquals(t0 + 3_000, c.acceptTaps[wolt]!!.at)
        val e = c.observe(pickup(t0 + 5_000)).single { it.type == "accepted" }
        assertEquals(t0 + 3_000, e.tapAt); assertEquals("active_screen", e.reason)
        assertTrue("tap spent", c.acceptTaps.isEmpty())
        assertTrue(c.acceptTimeouts(t0 + 60_000).isEmpty())
    }

    @Test fun acceptedWithoutATapHasNoTapAt() {
        val c = DeliveryCore().also { it.start() }
        c.observe(offer(t0)); c.observe(offer(t0 + 1_500))
        assertNull(c.observe(pickup(t0 + 5_000)).single { it.type == "accepted" }.tapAt)
    }

    @Test fun noActiveFrameWithin20sIsAcceptUnconfirmedOnce() {
        val c = DeliveryCore().also { it.start() }
        c.observe(offer(t0)); c.observe(offer(t0 + 1_500))
        c.click(wolt, "Accept", t0 + 3_000)
        assertTrue(c.acceptTimeouts(t0 + 3_000 + DeliveryCore.ACCEPT_CONFIRM_MS).isEmpty())
        val e = c.acceptTimeouts(t0 + 3_001 + DeliveryCore.ACCEPT_CONFIRM_MS).single()
        assertEquals("accept_unconfirmed", e.type); assertEquals(t0 + 3_000, e.tapAt); assertNotNull(e.offerId)
        assertTrue("once", c.acceptTimeouts(t0 + 60_000).isEmpty())
    }

    @Test fun declineTapIsNotAnAcceptTap() {
        val c = DeliveryCore().also { it.start() }
        c.observe(offer(t0)); c.click(wolt, "Decline", t0 + 2_000)
        assertTrue(c.acceptTaps.isEmpty())
    }
}
