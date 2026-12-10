package com.kuryelog.logic.orders.dataset

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** S48-11: rota izi seyreltme (≥ 10 sn ve ≥ 25 m, en çok 360 nokta). */
class TrackThinnerTest {
    private val lat0 = 40.4
    private val lon0 = 49.85
    /** Kuzeye ~[m] metre. */
    private fun north(m: Double) = lat0 + m / 111_195.0

    @Test fun firstPointAlwaysEnters() {
        val t = TrackThinner()
        assertTrue(t.add(0, lat0, lon0))
        assertEquals(1, t.points.size)
    }

    @Test fun notBeforeTenSeconds() {
        val t = TrackThinner()
        t.add(0, lat0, lon0)
        assertFalse(t.add(9_999, north(100.0), lon0))
        assertTrue(t.add(10_000, north(100.0), lon0))
    }

    @Test fun notBeforeTwentyFiveMetres() {
        val t = TrackThinner()
        t.add(0, lat0, lon0)
        assertFalse(t.add(60_000, north(20.0), lon0))
        assertTrue(t.add(70_000, north(30.0), lon0))
    }

    @Test fun standingFiveMinutesGivesOnePoint() {
        val t = TrackThinner()
        for (s in 0..300) t.add(s * 1000L, lat0 + (s % 3) * 1e-6, lon0)
        assertEquals(1, t.points.size)
        assertFalse(t.truncated)
    }

    @Test fun overflowThinsAndMarksTruncated() {
        val t = TrackThinner()
        for (i in 0 until 1000) t.add(i * 10_000L, north(i * 30.0), lon0)
        assertTrue(t.truncated)
        assertTrue(t.points.size < 360)
        assertEquals(0L, t.points.first().third)
        val times = t.points.map { it.third }
        assertEquals(times.sorted(), times)
    }
}
