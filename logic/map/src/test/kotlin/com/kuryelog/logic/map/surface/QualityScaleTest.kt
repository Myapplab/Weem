package com.kuryelog.logic.map.surface

import org.junit.Assert.*
import org.junit.Test

/** S48-6: 5 m hücre ızgarası, ortanca geçiş, %15 birleştirme ve göreli ölçek. */
class QualityScaleTest {
    /** 20 km/s'te ham değer = RMS. */
    private fun cp(v: Double) = CellPass(v, 20.0, 0.0)

    private fun build(values: List<Double?>, len: Double = values.size * 5.0): MutableList<QualitySection> {
        val s = ArrayList<QualitySection>()
        values.forEachIndexed { i, v -> if (v != null) QualityScale.insert(s, i, cp(v), len) }
        return s
    }

    private fun ranges(s: List<QualitySection>) = s.map { it.from to it.to }

    @Test fun cellCountAndLastCellStretchesToLaneEnd() {
        assertEquals(1, QualityGrid.count(4.0))
        assertEquals(2, QualityGrid.count(12.0))
        assertEquals(3, QualityGrid.count(12.6))
        assertEquals(12.0, QualityGrid.end(1, 12.0), 1e-9)
        assertEquals(10.0, QualityGrid.end(1, 12.6), 1e-9)
        assertEquals(12.6, QualityGrid.end(2, 12.6), 1e-9)
        assertEquals(4.0, QualityGrid.end(0, 4.0), 1e-9)
    }

    @Test fun normalizeKeepsTwentyKmhAndClampsSpeed() {
        assertEquals(.5, QualityScale.normalize(.5, 20.0), 1e-12)
        assertEquals(QualityScale.normalize(.5, 12.0), QualityScale.normalize(.5, 10.0), 1e-12)
        assertEquals(QualityScale.normalize(.5, 30.0), QualityScale.normalize(.5, 40.0), 1e-12)
        assertTrue(QualityScale.normalize(.5, 30.0) < .5)
    }

    @Test fun medianPassDropsOneBadRide() {
        assertEquals(.35, QualityScale.decide(listOf(cp(.3), cp(.9), cp(.35))).value, 1e-12)
    }

    @Test fun workOrderMergeExample() {
        val s = build(listOf(.40, .42, .44, .70, .43))
        assertEquals(listOf(0 to 2, 3 to 3, 4 to 4), ranges(s))
        assertEquals(.42, s[0].value, 1e-9)
        assertEquals(.70, s[1].value, 1e-9)
        assertEquals(.43, s[2].value, 1e-9)
    }

    @Test fun fourteenPercentMergesSixteenDoesNot() {
        assertEquals(1, build(listOf(1.0, 1.14)).size)
        assertEquals(2, build(listOf(1.0, 1.16)).size)
    }

    @Test fun gapPreventsMergeUntilMiddleCellArrives() {
        val s = build(listOf(1.0, null, 1.05))
        assertEquals(2, s.size)
        QualityScale.insert(s, 1, cp(1.02), 15.0)
        assertEquals(listOf(0 to 2), ranges(s))
    }

    @Test fun chainDriftDoesNotBecomeOneSection() {
        assertTrue(build(listOf(1.00, 1.10, 1.20, 1.30)).size > 1)
    }

    @Test fun endsOnlyFromLongSectionsShortExtremeScoresZero() {
        val good = QualitySection(0, 9, .3, .3, 20.0, 0.0) to 50.0
        val bad = QualitySection(10, 19, .9, .9, 20.0, 0.0) to 50.0
        val pit = QualitySection(20, 20, 5.0, 5.0, 20.0, 0.0) to 5.0
        val e = QualityScale.ends(listOf(good, bad, pit))!!
        assertEquals(.3, e.best, 1e-12); assertEquals(.9, e.worst, 1e-12)
        assertEquals(0.0, e.score(5.0), 1e-9)
        assertEquals(105.0, e.meters, 1e-9)
    }

    @Test fun bestIsHundredWorstZeroBetweenIsMonotone() {
        val e = QualityScale.Ends(.2, .8, 2000.0)
        assertEquals(100.0, e.score(.2), 1e-9)
        assertEquals(0.0, e.score(.8), 1e-9)
        assertEquals(50.0, e.score(.4), 1e-9) // geometrik orta
        assertTrue(e.score(.3) > e.score(.5))
    }

    @Test fun worseRoadRaisesOldScoresAndKeepsOrder() {
        val a = QualityScale.Ends(.2, .8, 2000.0)
        val b = QualityScale.Ends(.2, 1.6, 2000.0)
        assertTrue(b.score(.5) > a.score(.5))
        assertTrue(b.score(.3) > b.score(.5))
    }

    @Test fun validAndHardLimits() {
        assertFalse(QualityScale.Ends(.2, .8, 999.0).valid)
        assertTrue(QualityScale.Ends(.2, .8, 1000.0).valid)
        assertFalse(QualityScale.Ends(1.0, 1.49, 5000.0).valid)
        assertTrue(QualityScale.Ends(1.0, 1.5, 5000.0).valid)
        assertFalse(QualityScale.Ends(1.0, 2.49, 5000.0).hard)
        assertTrue(QualityScale.Ends(1.0, 2.5, 5000.0).hard)
    }

    @Test fun equalEndsOrSingleSectionGiveNull() {
        assertNull(QualityScale.ends(listOf(QualitySection(0, 9, .5, .5, 20.0, 0.0) to 50.0)))
        assertNull(QualityScale.ends(listOf(QualitySection(0, 9, .5, .5, 20.0, 0.0) to 50.0, QualitySection(11, 19, .5, .5, 20.0, 0.0) to 45.0)))
        assertNull(QualityScale.ends(emptyList()))
    }
}
