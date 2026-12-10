package com.kuryelog.logic.orders.dataset

import com.kuryelog.logic.core.WeatherNow
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

/** S48-11: siparişler arası satır (`between.jsonl`) durum makinesi. */
class BetweenOrdersTest {
    private val baku = ZoneId.of("Asia/Baku")
    private val t0 = ZonedDateTime.of(2026, 12, 10, 12, 0, 0, 0, baku).toInstant().toEpochMilli()
    private val lat0 = 40.40
    private val lon0 = 49.85
    private fun north(m: Double) = lat0 + m / 111_195.0

    private fun fix(at: Long, lat: Double = lat0, lon: Double = lon0, acc: Double = 8.0, speed: Double? = null) = BetweenOrders.Fix(at, lat, lon, acc, speed)

    private fun s(
        at: Long, busy: Boolean = false, fix: BetweenOrders.Fix? = fix(at), online: Set<String> = setOf("wolt"), boost: Double? = null, weather: WeatherNow? = null,
        home: Pair<Double, Double>? = null, returning: Boolean = false, offers: Map<String, Int> = emptyMap(),
    ) = BetweenOrders.Sample(at, at * 1000, busy, online, fix, boost, weather, returning, offers, home)

    private fun accepted() = JSONObject().put("offerKey", "offer-1-2").put("platform", "wolt").put("feeAzn", 4.5).put("platformKm", 3.2)
        .put("pickup", JSONObject().put("lat", 40.401).put("lon", 49.851)).put("dropoff", JSONObject.NULL).put("pickupZone", "Z1").put("dropoffZone", JSONObject.NULL)
        .put("shown", JSONObject().put("boostPct", 20.0)).put("courier", JSONObject().put("lat", 1.0))

    /** Teslim → [seconds] sn boşta, kuzeye 5 m/sn → kabul. */
    private fun ride(b: BetweenOrders, seconds: Int, ended: BetweenOrders.Ended? = BetweenOrders.Ended("delivered", t0, "wolt")): Pair<String, JSONObject> {
        for (i in 0..seconds) assertNull(b.tick(s(t0 + i * 1000L, fix = fix(t0 + i * 1000L, north(i * 5.0), speed = 5.0)), ended, null))
        val end = t0 + (seconds + 1) * 1000L
        return b.tick(s(end, busy = true, fix = fix(end, north((seconds + 1) * 5.0), speed = 5.0)), ended, accepted())!!
    }

    @Test fun deliveredToAcceptedIsOneRow() {
        val (day, row) = ride(BetweenOrders { baku }, 120)
        assertEquals("2026-12-10", day)
        assertEquals("between", row.getString("kind"))
        assertEquals("btw-$t0", row.getString("betweenId"))
        assertEquals("delivered", row.getString("startEvent"))
        assertEquals("accepted", row.getString("endEvent"))
        assertFalse(row.getBoolean("censored"))
        assertEquals("wolt", row.getString("prevPlatform"))
        val next = row.getJSONObject("next")
        assertEquals("offer-1-2", next.getString("offerKey"))
        assertEquals(20.0, next.getDouble("boostPct"), 0.0)
        assertFalse(next.has("courier"))
        val start = row.getJSONObject("start")
        assertEquals(40.4, start.getDouble("lat"), 0.0)
        val end = row.getJSONObject("end")
        assertTrue(end.getDouble("lat").toString().substringAfter('.').length <= 5)
        assertTrue(row.getDouble("kmRidden") in 0.55..0.65)
        assertTrue(row.getJSONArray("track").length() > 5)
        assertEquals(4, row.getInt("dayOfWeek"))
        assertEquals("B2", row.getString("hourBlockStart"))
        assertEquals("12:00", row.getString("localStart"))
        assertEquals("free", row.getString("purpose"))
        assertEquals("gps_precise", row.getJSONObject("field_sources").getString("start"))
    }

    @Test fun cancelledOpensAnInterval() {
        val (_, row) = ride(BetweenOrders { baku }, 10, BetweenOrders.Ended("cancelled", t0, "bolt"))
        assertEquals("cancelled", row.getString("startEvent"))
        assertEquals("bolt", row.getString("prevPlatform"))
    }

    @Test fun shiftStartToFirstAccept() {
        val (_, row) = ride(BetweenOrders { baku }, 10, null)
        assertEquals("shift_start", row.getString("startEvent"))
        assertTrue(row.isNull("prevPlatform"))
    }

    @Test fun deliveredToShiftEndIsCensored() {
        val b = BetweenOrders { baku }
        val ended = BetweenOrders.Ended("delivered", t0, "wolt")
        for (i in 0..30) b.tick(s(t0 + i * 1000L), ended, null)
        val (_, row) = b.shiftEnd(t0 + 31_000, 0)!!
        assertEquals("shift_end", row.getString("endEvent"))
        assertTrue(row.getBoolean("censored"))
        assertTrue(row.isNull("next"))
        assertEquals("unavailable", row.getJSONObject("field_sources").getString("next"))
        assertNull(b.shiftEnd(t0 + 40_000, 0))
    }

    @Test fun tickGapClosesAndReopens() {
        val b = BetweenOrders { baku }
        val ended = BetweenOrders.Ended("delivered", t0, "wolt")
        for (i in 0..10) b.tick(s(t0 + i * 1000L), ended, null)
        val (_, row) = b.tick(s(t0 + 10_000 + 121_000), ended, null)!!
        assertEquals("gap", row.getString("endEvent"))
        assertEquals(t0 + 10_000, row.getLong("toMs"))
        assertTrue(row.getBoolean("censored"))
        assertTrue(b.isOpen)
        val (_, second) = b.shiftEnd(t0 + 200_000, 0)!!
        assertEquals("restart", second.getString("startEvent"))
        assertEquals(t0 + 131_000, second.getLong("fromMs"))
    }

    @Test fun midnightIntervalIsOneRowOnEndDay() {
        val b = BetweenOrders { baku }
        val start = ZonedDateTime.of(2026, 12, 10, 23, 59, 0, 0, baku).toInstant().toEpochMilli()
        val ended = BetweenOrders.Ended("delivered", start, "wolt")
        var row: Pair<String, JSONObject>? = null
        for (i in 0..120) row = b.tick(s(start + i * 1000L, busy = i == 120), ended, null) ?: row
        assertEquals("2026-12-11", row!!.first)
        assertEquals("23:59", row.second.getString("localStart"))
    }

    @Test fun staleWeatherIsNull() {
        val b = BetweenOrders { baku }
        b.tick(s(t0, weather = WeatherNow(t0 - 1_300_000, tempC = 5.0)), null, null)
        val (_, row) = b.shiftEnd(t0 + 5_000, 0)!!
        assertTrue(row.isNull("weather"))
        assertEquals("unavailable", row.getJSONObject("field_sources").getString("weather"))
        val b2 = BetweenOrders { baku }
        b2.tick(s(t0, weather = WeatherNow(t0 - 60_000, tempC = 5.0, windKmh = 10.0)), null, null)
        val (_, row2) = b2.shiftEnd(t0 + 5_000, 0)!!
        assertEquals(5.0, row2.getJSONObject("weather").getDouble("temperatureC"), 0.0)
        assertEquals("existing_weather_cache", row2.getJSONObject("field_sources").getString("weather"))
    }

    @Test fun noFixGivesLocationlessRow() {
        val b = BetweenOrders { baku }
        for (i in 0..10) b.tick(s(t0 + i * 1000L, fix = null), null, null)
        val (_, row) = b.shiftEnd(t0 + 11_000, 0)!!
        assertTrue(row.isNull("start"))
        assertTrue(row.isNull("end"))
        assertEquals(0, row.getJSONArray("track").length())
        assertEquals("unavailable", row.getJSONObject("field_sources").getString("start"))
    }

    @Test fun poorAccuracyStaysOutOfTrack() {
        val b = BetweenOrders { baku }
        for (i in 0..60) b.tick(s(t0 + i * 1000L, fix = fix(t0 + i * 1000L, north(i * 10.0), acc = 80.0)), null, null)
        val (_, row) = b.shiftEnd(t0 + 61_000, 0)!!
        assertEquals(0, row.getJSONArray("track").length())
        assertEquals(0.0, row.getDouble("kmRidden"), 0.0)
    }

    @Test fun jumpOverFiveHundredMetresIsNotRidden() {
        val b = BetweenOrders { baku }
        b.tick(s(t0, fix = fix(t0)), null, null)
        b.tick(s(t0 + 1000, fix = fix(t0 + 1000, north(800.0))), null, null)
        b.tick(s(t0 + 2000, fix = fix(t0 + 2000, north(850.0))), null, null)
        val (_, row) = b.shiftEnd(t0 + 3000, 0)!!
        assertEquals(0.05, row.getDouble("kmRidden"), 0.002)
    }

    @Test fun waitAndMovingFitInDuration() {
        val b = BetweenOrders { baku }
        for (i in 0..100) b.tick(s(t0 + i * 3000L, fix = fix(t0 + i * 3000L, north(if (i < 50) 0.0 else i * 15.0), speed = if (i < 50) 0.2 else 5.0)), null, null)
        val (_, row) = b.shiftEnd(t0 + 300_000, 0)!!
        val wait = row.getLong("waitMs")
        val moving = row.getLong("movingMs")
        assertTrue(wait > 0 && moving > 0)
        assertTrue(wait + moving <= row.getLong("durationMs"))
    }

    @Test fun offlineTimeIsCounted() {
        val b = BetweenOrders { baku }
        for (i in 0..10) b.tick(s(t0 + i * 1000L, online = setOf("wolt", "bolt")), null, null)
        for (i in 11..20) b.tick(s(t0 + i * 1000L, online = emptySet()), null, null)
        val (_, row) = b.shiftEnd(t0 + 21_000, 0)!!
        assertEquals(10_000, row.getLong("offlineMs"))
        assertEquals(10_000, row.getJSONObject("onlineMs").getLong("wolt"))
        assertEquals(10_000, row.getJSONObject("onlineMs").getLong("bolt"))
    }

    @Test fun returningHomeSetsPurpose() {
        val b = BetweenOrders { baku }
        b.tick(s(t0), null, null)
        b.tick(s(t0 + 1000, returning = true), null, null)
        b.tick(s(t0 + 2000), null, null)
        assertEquals("returning_home", b.shiftEnd(t0 + 3000, 0)!!.second.getString("purpose"))
    }

    @Test fun homeIsMasked() {
        val b = BetweenOrders { baku }
        val home = lat0 to lon0
        for (i in 0..60) b.tick(s(t0 + i * 1000L, fix = fix(t0 + i * 1000L, north(i * 2.0)), home = home), null, null)
        val (_, row) = b.shiftEnd(t0 + 61_000, 0)!!
        assertEquals(0, row.getJSONArray("track").length())
        assertTrue(row.getBoolean("homeMasked"))
        assertEquals(40.4, row.getJSONObject("start").getDouble("lat"), 0.0)
        assertTrue(row.getJSONObject("end").getDouble("lat").toString().substringAfter('.').length <= 3)
    }

    @Test fun boostAndOffersAreSummarised() {
        val b = BetweenOrders { baku }
        b.tick(s(t0, boost = 10.0, offers = mapOf("wolt" to 3)), null, null)
        b.tick(s(t0 + 1000, boost = 30.0, offers = mapOf("wolt" to 5, "bolt" to 1)), null, null)
        b.tick(s(t0 + 2000, boost = 20.0, offers = mapOf("wolt" to 6, "bolt" to 1)), null, null)
        val (_, row) = b.shiftEnd(t0 + 3000, 0)!!
        val boost = row.getJSONObject("boost")
        assertEquals(10.0, boost.getDouble("startPct"), 0.0)
        assertEquals(20.0, boost.getDouble("endPct"), 0.0)
        assertEquals(30.0, boost.getDouble("maxPct"), 0.0)
        assertEquals(3, row.getJSONObject("offersSeen").getInt("wolt"))
        assertEquals(1, row.getJSONObject("offersSeen").getInt("bolt"))
    }

    @Test fun encodeRestoreClosesWithGapAndKeepsTrack() {
        val b = BetweenOrders { baku }
        val ended = BetweenOrders.Ended("delivered", t0, "wolt")
        for (i in 0..60) b.tick(s(t0 + i * 1000L, fix = fix(t0 + i * 1000L, north(i * 5.0), speed = 5.0)), ended, null)
        val raw = b.encode()
        assertNotNull(raw)
        val again = BetweenOrders { baku }
        val (_, row) = again.restore(raw, t0 + 600_000, 0)!!
        assertEquals("gap", row.getString("endEvent"))
        assertEquals(t0 + 60_000, row.getLong("toMs"))
        assertTrue(row.getBoolean("censored"))
        assertEquals("delivered", row.getString("startEvent"))
        assertTrue(row.getJSONArray("track").length() > 2)
        assertFalse(again.isOpen)
        // Aynı teslim yeniden aralık açmaz (çakışma yok): yeni aralık restart.
        again.tick(s(t0 + 600_000), BetweenOrders.Ended("delivered", t0, "wolt"), null)
        assertEquals("restart", again.shiftEnd(t0 + 601_000, 0)!!.second.getString("startEvent"))
        assertNull(BetweenOrders { baku }.restore("bozuk", 0, 0))
        assertNull(BetweenOrders { baku }.restore(null, 0, 0))
    }

    @Test fun rowHasNoCustomerKeys() {
        val (_, row) = ride(BetweenOrders { baku }, 30)
        val keys = ArrayList<String>()
        fun walk(v: Any?) {
            when (v) {
                is JSONObject -> for (k in v.keys()) { keys += k; walk(v.opt(k)) }
                is JSONArray -> for (i in 0 until v.length()) walk(v.opt(i))
            }
        }
        walk(row)
        val bad = Regex("customer|phone|address|restaurant|tripId", RegexOption.IGNORE_CASE)
        assertTrue(keys.filter { bad.containsMatchIn(it) }.toString(), keys.none { bad.containsMatchIn(it) })
    }

    @Test fun hourBlocks() {
        assertEquals("B0", BetweenOrders.hourBlock(0.0))
        assertEquals("B1", BetweenOrders.hourBlock(480.0))
        assertEquals("B5", BetweenOrders.hourBlock(1439.5))
    }
}
