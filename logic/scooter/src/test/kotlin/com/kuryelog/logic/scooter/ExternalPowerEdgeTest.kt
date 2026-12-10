package com.kuryelog.logic.scooter

import org.junit.Assert.*
import org.junit.Test

/**
 * S47 B2a, Bulgu 7e (SCOOTER.md 14 bilerek fark): harici paketin V/A'sı taze (3 sn) ama yüzdesi [NinebotMetrics.PACK_CONFIRM_MS]'den eski
 * iken [NinebotMetrics.powerW] yalnız iç paketi toplar; o örnek "iki paket" sayılırsa adım eksik enerjiyle "tam" olur. Artık sayılmaz.
 */
class ExternalPowerEdgeTest {
    private val own = NinebotMetrics.battery(NinebotMetrics.PRIMARY_BMS)
    private val ext = NinebotMetrics.battery(0x08)

    /** İç paket 52,59 V / −0,20 A ve harici 44,00 V / −3,00 A [at]'te; harici yüzde (%58) [pctAt]'te. */
    private fun values(at: Long, pctAt: Long): Collection<NinebotMetrics.Value> {
        val m = NinebotMetrics()
        m.accept(ext[2], byteArrayOf(58, 0), pctAt)
        m.accept(own[0], byteArrayOf(0x8b.toByte(), 0x14), at)
        m.accept(own[1], byteArrayOf(0xec.toByte(), 0xff.toByte()), at)
        m.accept(ext[0], byteArrayOf(0x30, 0x11), at)
        m.accept(ext[1], byteArrayOf(0xd4.toByte(), 0xfe.toByte()), at)
        return m.values()
    }

    @Test fun staleExternalPercentLeavesPowerInternalOnlySoTheSampleIsNotBothPacks() {
        val stale = values(70_000, 0)
        val internal = NinebotMetrics.packPowerW(stale, 70_500, NinebotMetrics.FAST_FRESH_MS, NinebotMetrics.PRIMARY_BMS)!!
        // Güç yalnız iç paket (yüzde 70 sn eski: onaysız) ...
        assertEquals(internal, NinebotMetrics.powerW(stale, 70_500, NinebotMetrics.FAST_FRESH_MS)!!, 1e-9)
        val s = ScooterEnergy.sample(stale, 1_070_500, 70_500, 0x08)
        assertNotNull(s.extV); assertNotNull(s.extA)
        // ... bu yüzden örnek iki paketin gücü değildir.
        assertFalse(s.externalInPower)
        assertFalse(s.bothPacks())
    }

    @Test fun confirmedExternalPercentKeepsTheSampleBothPacks() {
        val ok = values(70_000, 30_000)
        val s = ScooterEnergy.sample(ok, 1_070_500, 70_500, 0x08)
        val sum = NinebotMetrics.packPowerW(ok, 70_500, NinebotMetrics.FAST_FRESH_MS, NinebotMetrics.PRIMARY_BMS)!! +
            NinebotMetrics.packPowerW(ok, 70_500, NinebotMetrics.FAST_FRESH_MS, 0x08)!!
        assertEquals(sum, s.powerW!!, 1e-9)
        assertTrue(s.externalInPower)
        assertTrue(s.bothPacks())
    }

    @Test fun stepsWithInternalOnlyPowerLeaveACoverageGap() {
        val e = ScooterEnergy()
        for (t in 70_000L..130_000L step 1000) e.add(ScooterEnergy.sample(values(t, 0), 1_000_000 + t, t + 500, 0x08))
        assertNull(e.block(1_070_000, 1_130_000)["wh"])
    }
}
