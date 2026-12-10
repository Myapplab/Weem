package com.kuryelog.logic.orders

import org.junit.Assert.*
import org.junit.Test

/** S48-5: adım zamanlarından "yürüyor" ve yürüyüşün başlangıcı. */
class WalkDetectorTest {
    private fun WalkDetector.walk(start: Long, n: Int, gap: Long = 700) { for (k in 0 until n) step(start + k * gap) }

    @Test fun sixSteadyStepsWalkAndStartAtTheFirstStep() {
        val d = WalkDetector(); d.walk(10_000, 6)
        assertEquals(10_000L, d.walkingSince(10_000 + 5 * 700 + 100))
    }

    @Test fun threeStepsOrIrregularStepsAreNoWalk() {
        val d = WalkDetector(); d.walk(10_000, 3)
        assertNull(d.walkingSince(12_500))
        val e = WalkDetector()
        for (t in listOf(0L, 100L, 200L, 300L, 400L, 500L, 600L)) e.step(10_000 + t) // titreşim: aralık 0,1 sn
        assertNull(e.walkingSince(10_700))
        val f = WalkDetector()
        for (t in listOf(0L, 1_500L, 3_000L, 4_500L, 6_000L, 7_500L)) f.step(10_000 + t) // aralık > 1,2 sn
        assertNull(f.walkingSince(17_600))
    }

    @Test fun threeSecondsWithoutAStepResets() {
        val d = WalkDetector(); d.walk(10_000, 8)
        val last = 10_000 + 7 * 700L
        assertNotNull(d.walkingSince(last + 2_900))
        assertNull(d.walkingSince(last + 3_100))
        d.walk(last + 4_000, 6)
        assertEquals("a new walk starts at its own first step", last + 4_000, d.walkingSince(last + 4_000 + 5 * 700 + 50))
    }

    @Test fun outOfOrderStepIsIgnored() {
        val d = WalkDetector(); d.walk(10_000, 6); d.step(5_000)
        assertEquals(10_000L, d.walkingSince(10_000 + 5 * 700 + 100))
    }
}
