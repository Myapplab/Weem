package com.kuryelog.logic.map.ride

import com.kuryelog.logic.map.ride.GoHomeAdvice.Advice
import org.junit.Assert.assertEquals
import org.junit.Test

/** S48-16: harici batarya bitince "eve dön?" kararı. */
class GoHomeAdviceTest {
    private fun inp(
        int: Double? = 50.0, ext: Double? = 5.0, last: Double? = ext, order: Boolean = false, day: Boolean = true, home: Double? = 3_000.0,
        returning: Boolean = false, enabled: Boolean = true, now: Long = 0,
    ) = GoHomeAdvice.Input(now, int, ext, last, order, day, home, returning, enabled, 50.0)

    @Test fun externalNeverSeenIsSilent() = assertEquals(Advice.NONE, GoHomeAdvice().evaluate(inp(ext = null, last = null)))

    @Test fun thresholds() {
        assertEquals(Advice.NONE, GoHomeAdvice().evaluate(inp(ext = 6.0, int = 50.0)))
        assertEquals(Advice.NONE, GoHomeAdvice().evaluate(inp(ext = 5.0, int = 51.0)))
        assertEquals(Advice.ASK_NOW, GoHomeAdvice().evaluate(inp(ext = 5.0, int = 50.0)))
    }

    @Test fun lostPackUsesLastSeen() {
        assertEquals(Advice.ASK_NOW, GoHomeAdvice().evaluate(inp(ext = null, last = 8.0)))
        assertEquals(Advice.NONE, GoHomeAdvice().evaluate(inp(ext = null, last = 40.0)))
    }

    @Test fun duringOrderWaitsThenAsks() {
        val a = GoHomeAdvice()
        assertEquals(Advice.WAIT_ORDER, a.evaluate(inp(order = true)))
        assertEquals(Advice.ASK_NOW, a.evaluate(inp(order = false)))
    }

    @Test fun nearOrNoHomeIsSilent() {
        assertEquals(Advice.NONE, GoHomeAdvice().evaluate(inp(home = 400.0)))
        assertEquals(Advice.NONE, GoHomeAdvice().evaluate(inp(home = null)))
    }

    @Test fun dayOffSettingOffOrReturningIsSilent() {
        assertEquals(Advice.NONE, GoHomeAdvice().evaluate(inp(day = false)))
        assertEquals(Advice.NONE, GoHomeAdvice().evaluate(inp(enabled = false)))
        assertEquals(Advice.NONE, GoHomeAdvice().evaluate(inp(returning = true)))
    }

    @Test fun dismissSnoozesFifteenMinutesAndFivePoints() {
        val a = GoHomeAdvice()
        assertEquals(Advice.ASK_NOW, a.evaluate(inp(int = 50.0)))
        a.dismissed(0, 50.0)
        assertEquals(Advice.NONE, a.evaluate(inp(int = 40.0, now = 14 * 60_000L)))
        assertEquals(Advice.NONE, a.evaluate(inp(int = 46.0, now = 15 * 60_000L)))
        assertEquals(Advice.ASK_NOW, a.evaluate(inp(int = 45.0, now = 15 * 60_000L)))
    }

    @Test fun acceptSilencesUntilNewPack() {
        val a = GoHomeAdvice()
        assertEquals(Advice.ASK_NOW, a.evaluate(inp()))
        a.accepted()
        assertEquals(Advice.NONE, a.evaluate(inp(int = 20.0, now = 3_600_000)))
        assertEquals(Advice.NONE, a.evaluate(inp(ext = 25.0)))
        assertEquals(Advice.ASK_NOW, a.evaluate(inp(ext = 4.0)))
    }

    @Test fun dayEndResetsAccept() {
        val a = GoHomeAdvice()
        a.accepted()
        a.evaluate(inp(day = false))
        assertEquals(Advice.ASK_NOW, a.evaluate(inp()))
    }
}
