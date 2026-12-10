package com.kuryelog.logic.economics

import com.kuryelog.logic.economics.EconomicsV2GoldenTest.Companion.run
import com.kuryelog.logic.economics.EconomicsV2GoldenTest.Companion.vector
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/**
 * S47 B2a (ECONOMICS.md 4, WEEM eki): ikinci (harici) paketin kalan Wh'ı taze %'ye `state.scooter.extraWh` olarak eklenir; anahtar yokken
 * sonuç referansla bit bit aynı (golden testler dokunulmadı). `escapeNeedWh` `hardBlocks`'taki kuralın aynısı; `rangeMargin` C2 için.
 */
class SecondBatteryEconomicsTest {
    private fun blocks(r: JSONObject) = r.getJSONArray("blocks").let { a -> (0 until a.length()).map { a.getString(it) } }
    private fun battery(r: JSONObject) = r.getJSONObject("calculation").getJSONObject("battery")

    private fun withExtra(v: JSONObject, extra: Any): JSONObject {
        val inp = EconomicsV2GoldenTest.exactInput(v)
        inp.getJSONObject("state").getJSONObject("scooter").put("extraWh", extra)
        return inp
    }

    @Test fun extraWhLiftsTheEscapeBlockAndAbsentKeepsTheReference() {
        for (id in listOf("E3_battery_escape_block", "S4_stack_battery_escape_block")) {
            val v = vector(id)
            val ref = run(v)
            assertEquals(id, listOf(ShadowMode.BATTERY_ESCAPE), blocks(ref))
            val refWh = battery(ref).getDouble("availableWh")
            // %60 × 468 Wh = 280,8 Wh ikinci paket: aynı teklif artık engellenmez.
            val two = run(v, withExtra(v, 280.8))
            assertFalse(id, ShadowMode.BATTERY_ESCAPE in blocks(two))
            assertEquals(id, "ble_fresh", battery(two).getString("availableSource"))
            assertEquals(id, refWh + 280.8, battery(two).getDouble("availableWh"), 0.0)
            // 0 Wh ekleyen ikinci paket sonucu değiştirmez.
            val out = ArrayList<String>()
            EconomicsV2GoldenTest.diff(EconomicsV2.r6(ref), EconomicsV2.r6(run(v, withExtra(v, 0.0))), id, out, 0.0)
            assertEquals(id, emptyList<String>(), out)
        }
    }

    @Test fun extraWhIsIgnoredOutsideAFreshBlePercent() {
        val v = vector("E3_battery_escape_block")
        val inp = withExtra(v, 280.8)
        val sc = inp.getJSONObject("state").getJSONObject("scooter")
        // Bayat %: tahmin yoksa kaynak bilinmez, extraWh tek başına batarya değildir.
        sc.put("bleAtMs", inp.getLong("nowMs") - 60_000)
        val r = run(v, inp)
        assertEquals("unknown", battery(r).getString("availableSource"))
        assertTrue(battery(r).isNull("availableWh") || !battery(r).has("availableWh"))
    }

    @Test fun escapeNeedWhIsTheHardBlocksFormula() {
        val p = EconomicsV2.pri(EconomicsV2.PRIORS)
        for (work in listOf(0.0, 12.5, 48.0, 133.7)) for (km in listOf(0.0, 2.3, 9.0, 21.4)) for (whk in listOf(null, 0.0, 11.0, 19.25)) {
            val k = whk?.takeIf { it != 0.0 } ?: p.whPerKm
            var old = (work + km * k) * p.escapeFactor
            old += EconomicsV2.pyMax(p.reserveMinWh, p.reserveShare * (work + km * k))
            assertEquals("$work $km $whk", old, EconomicsV2.escapeNeedWh(work, km, whk), 0.0)
        }
    }

    @Test fun rangeMarginOfABlockedSingleAndStackedOffer() {
        val e3 = vector("E3_battery_escape_block")
        val inp = EconomicsV2GoldenTest.exactInput(e3)
        val res = run(e3, inp)
        val m = ShadowMode.rangeMargin(inp, res)!!
        val calc = res.getJSONObject("calculation")
        assertEquals("ble_fresh", m.source)
        assertEquals(18.0 / 100.0 * 597.0 * 0.9, m.availableWh, 1e-9)
        assertEquals(calc.getDouble("energyWh"), m.workWh, 0.0)
        assertEquals(9.0, m.homeKm!!, 0.0)
        val whk = (inp.optJSONObject("vehicle")?.opt("whPerKm") as? Number)?.toDouble()
        assertEquals(EconomicsV2.escapeNeedWh(m.workWh, 9.0, whk), m.needWh!!, 0.0)
        assertTrue("blocked: available below need", m.availableWh < m.needWh!!)

        val s4 = vector("S4_stack_battery_escape_block")
        val sinp = EconomicsV2GoldenTest.exactInput(s4)
        val sres = run(s4, sinp)
        val sm = ShadowMode.rangeMargin(sinp, sres)!!
        assertEquals(sres.getJSONObject("calculation").getDouble("planWh"), sm.workWh, 0.0)
        assertTrue(sm.availableWh < sm.needWh!!)

        // Ev bacağı yoksa ihtiyaç bilinmez; hesap yoksa marj yok.
        inp.getJSONObject("offer").remove("destToChargerKm")
        val noHome = ShadowMode.rangeMargin(inp, run(e3, inp))!!
        assertNull(noHome.homeKm); assertNull(noHome.needWh)
        assertNull(ShadowMode.rangeMargin(null, null))
        assertNull(ShadowMode.rangeMargin(inp, JSONObject().put("verdict", "NO_VERDICT")))
    }
}
