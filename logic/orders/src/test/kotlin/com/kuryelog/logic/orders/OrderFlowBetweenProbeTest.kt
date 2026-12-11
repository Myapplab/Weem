package com.kuryelog.logic.orders

import com.kuryelog.logic.core.Clock
import com.kuryelog.logic.core.KuryelogPrefs
import com.kuryelog.logic.core.LogStore
import org.junit.Assert.*
import org.junit.Test
import java.time.ZoneId
import java.util.TimeZone

/** S48-11: `OrderFlow.betweenProbe` salt okuma (boşta/çevrimiçi, kabul sonrası, teslim sonrası). Wolt 2.202.6 metinleri `TripStagesE8Test`'ten; müşteri uydurma. */
class OrderFlowBetweenProbeTest {
    private val wolt = "com.wolt.courierapp"
    private val baku = ZoneId.of("Asia/Baku")
    private fun ms(clock: String) = PlatformHistory.toMs("2026-10-11", clock, TimeZone.getTimeZone(baku))
    private var now = 0L

    private fun flow(): OrderFlow {
        val prefs = KuryelogPrefs.Memory().also {
            it.put(mapOf(KuryelogPrefs.MANUAL_POLICY to 1, KuryelogPrefs.SHIFT to true, KuryelogPrefs.MANUAL_SESSION to true, OrderFlow.MIGRATION_07 to true))
        }
        val dir = java.nio.file.Files.createTempDirectory("between").toFile().also { it.deleteOnExit() }
        val clock = object : Clock { override fun wallMs() = now; override fun monoMs() = now; override fun zone() = baku }
        return OrderFlow(object : OrderFlow.Env {
            override val prefs = prefs
            override val db: CourierRecords = CourierRecords.Memory()
            override val clock: Clock = clock
            override val log = LogStore(dir, now = { now }, zone = { baku })
        }).also { it.start() }
    }

    private fun screen(f: OrderFlow, at: Long, vararg text: String) { now = at; f.onScreen(wolt, text.toList(), emptyList(), at, "ocr") }
    private fun waiting(f: OrderFlow, at: Long) = screen(f, at, "Quieter than usual", "Delivery demand", "l Low", "EXPECTED DEMAND", "Go offline")
    private fun offer(f: OrderFlow, at: Long) = screen(f, at, "Decline", "Pickup 5 min", "AZN 2.61", "Expected earnings for the full delivery",
        "Delivery from", "Borani Sahil", "Route distance", "2 km", "Estimated", "9 - 17 min", "Accept", "Test küç. 1, AZ1000 Baku")
    private fun pickup(f: OrderFlow, at: Long) = screen(f, at, "Pickup 6 min", "Pickup from", "Borani Sahil", "Test küç. 1, AZ1000 Baku")
    private fun card(f: OrderFlow, at: Long) = screen(f, at, "Dropoff 3 min", "Dropoff to", "Test A.", "Test küçəsi 1, AZ1000 Baku", "Entrance", "Floor",
        "Order details", "From", "#330", "Order delivered!")

    @Test fun idleOnlineThenAcceptedThenDelivered() {
        val f = flow()
        waiting(f, ms("18:00")); waiting(f, ms("18:00") + 1_000)
        val idle = f.betweenProbe(ms("18:00") + 1_000)
        assertFalse(idle.busy)
        assertEquals(setOf("wolt"), idle.online)
        assertNull(idle.lastEnded)
        assertNull(idle.accepted)

        offer(f, ms("18:01")); offer(f, ms("18:01") + 1_500); pickup(f, ms("18:01") + 4_000)
        val busy = f.betweenProbe(ms("18:01") + 4_000)
        assertTrue(busy.busy)
        assertNotNull(busy.accepted)
        assertEquals(wolt, busy.accepted!!.pkg)
        assertTrue((busy.offersSeen["wolt"] ?: 0) >= 1)

        card(f, ms("18:12"))
        waiting(f, ms("18:20")); waiting(f, ms("18:20") + 1_500); waiting(f, ms("18:20") + 4_000)
        val after = f.betweenProbe(ms("18:20") + 5_000)
        assertFalse(after.busy)
        assertNull(after.accepted)
        val ended = after.lastEnded!!
        assertTrue(ended.kind in setOf("delivered", "delivered_unverified"))
        assertEquals("wolt", ended.platform)
        assertTrue(ended.atMs in ms("18:12")..(ms("18:20") + 5_000))
    }
}
