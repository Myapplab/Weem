package com.kuryelog.logic.map.surface

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.math.min

/** S48-6 yol kalitesi günlüğü: geçiş, hücre kararı, şerit kapanışı, oynatma, sıfırlama. */
class QualityBookTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun file(name: String = "g3-default") = File(tmp.root, "road-quality-v1/$name.jsonl")
    private fun book(name: String = "g3-default") = QualityBook(file(name))
    private fun lane(way: Long = 100, dir: Int = 0) = QualityGrid.laneKey(way, "40.000000,49.000000", dir)

    private fun span(lane: String, from: Double, to: Double, end: Long, leg: String, rms: Double = .5, kmh: Double = 20.0, len: Double = 50.0, name: String = "Nizami") =
        QualitySpan(lane, QualityGrid.parseLane(lane)!!.first, QualityGrid.parseLane(lane)!!.third, name, len, from, to, rms, kmh / 3.6, 0.0, end - 1500, end, 0L, leg, "2026-12-10")

    /** 10 m'lik pencerelerle bir geçiş, sonra kapatılır. */
    private fun ride(b: QualityBook, leg: String, lane: String = lane(), rms: Double = .5, kmh: Double = 20.0, from: Double = 0.0, to: Double = 50.0,
                     len: Double = 50.0, name: String = "Nizami", step: Double = 10.0) {
        var m = from; var t = 10_000L
        val spans = ArrayList<QualitySpan>()
        while (m < to) { val e = min(to, m + step); t += 1800; spans += span(lane, m, e, t, leg, rms, kmh, len, name); m = e }
        b.add(spans); b.closeAll()
    }

    @Test fun thirdPassDecidesFourthDoesNotChange() {
        val b = book()
        ride(b, "a"); ride(b, "b")
        assertTrue(b.sectionsOf(lane()).isEmpty())
        assertTrue(b.stats.pendingM > 0)
        ride(b, "c")
        val s = b.sectionsOf(lane()).single()
        assertEquals(0 to 9, s.from to s.to); assertEquals(.5, s.value, 1e-9)
        ride(b, "d", rms = 2.0)
        assertEquals(.5, b.sectionsOf(lane()).single().value, 1e-9)
    }

    @Test fun fiftyNinePercentCoverIsNotCounted() {
        val b = book()
        for (leg in listOf("a", "b", "c")) ride(b, leg, from = 0.0, to = 2.95)
        assertTrue(b.sectionsOf(lane()).isEmpty())
        val c = book("other")
        for (leg in listOf("a", "b", "c")) ride(c, leg, from = 0.0, to = 3.0)
        assertEquals(0 to 0, c.sectionsOf(lane()).single().let { it.from to it.to })
    }

    @Test fun slowPassIsNotCounted() {
        val b = book()
        for (leg in listOf("a", "b", "c")) ride(b, leg, kmh = 8.0)
        assertTrue(b.sectionsOf(lane()).isEmpty())
        assertEquals(0.0, b.stats.pendingM, 1e-9)
    }

    @Test fun twoDirectionsAreSeparate() {
        val b = book()
        for (leg in listOf("a", "b", "c")) ride(b, leg, lane = lane(dir = 0))
        assertEquals(1, b.sectionsOf(lane(dir = 0)).size)
        assertTrue(b.sectionsOf(lane(dir = 1)).isEmpty())
        assertTrue(b.needs(lane(dir = 1), 50.0, 0.0, 50.0))
        assertFalse(b.needs(lane(dir = 0), 50.0, 0.0, 50.0))
    }

    @Test fun backAndForthInOneLegIsOnePass() {
        val b = book()
        val spans = ArrayList<QualitySpan>()
        var t = 10_000L
        for (k in 0 until 3) for (m in 0 until 5) { t += 1800; spans += span(lane(), m * 10.0, m * 10.0 + 10, t, "a") }
        b.add(spans); b.closeAll()
        ride(b, "b")
        assertTrue(b.sectionsOf(lane()).isEmpty())
    }

    @Test fun windowIsSplitOverCellsByOverlap() {
        val b = book()
        for (leg in listOf("a", "b", "c")) { b.add(listOf(span(lane(), 2.0, 11.6, 20_000, leg))); b.closeAll() }
        val s = b.sectionsOf(lane()).single()
        assertEquals(0 to 1, s.from to s.to)
    }

    @Test fun laneClosesAfterThreeLanePassesAndFillsEntryCells() {
        val b = book()
        for (leg in listOf("a", "b", "c")) ride(b, leg, from = 10.0, to = 50.0)
        val s = b.sectionsOf(lane()).single()
        assertEquals(0 to 9, s.from to s.to)
        assertEquals(2, s.filled)
        assertFalse(b.needs(lane(), 50.0, 0.0, 50.0))
    }

    @Test fun tenTriesMakeLaneUnmeasurable() {
        val b = book()
        for (i in 0 until 10) b.attempt(lane(), "Nizami", 50.0, i * 11 * 60_000L)
        assertFalse(b.needs(lane(), 50.0, 0.0, 50.0))
        assertEquals(1, b.stats.unmeasurable)
    }

    @Test fun attemptsAreThrottledToTenMinutes() {
        val b = book()
        for (i in 0 until 20) b.attempt(lane(), "Nizami", 50.0, i * 60_000L)
        assertTrue(b.needs(lane(), 50.0, 0.0, 50.0))
    }

    @Test fun retractRemovesOnlyFromOpenPass() {
        val b = book()
        b.add(listOf(span(lane(), 0.0, 10.0, 5_000, "a")))
        b.retract("a", 4_000, null)
        b.closeAll()
        assertEquals(0.0, b.stats.pendingM, 1e-9)
        ride(b, "b")
        val before = b.stats.pendingM
        b.retract("b", 0, null)
        assertEquals(before, b.stats.pendingM, 1e-9)
        assertTrue(before > 0)
    }

    @Test fun tickClosesIdlePassAfterThirtySeconds() {
        val b = book()
        b.add(listOf(span(lane(), 0.0, 10.0, 1_000, "a")))
        b.tick(20_000)
        assertEquals(0.0, b.stats.pendingM, 1e-9)
        b.tick(31_000)
        assertTrue(b.stats.pendingM > 0)
    }

    @Test fun replayRestoresSameSectionsAndEnds() {
        val b = book()
        for (leg in listOf("a", "b", "c")) { ride(b, leg, lane = lane(1), rms = .3); ride(b, leg + "x", lane = lane(2), rms = .9) }
        ride(b, "p", lane = lane(3))
        b.flush()
        val r = book()
        for (k in listOf(lane(1), lane(2))) {
            val x = b.sectionsOf(k).map { listOf(it.from, it.to, it.value, it.filled) }
            assertEquals(x, r.sectionsOf(k).map { listOf(it.from, it.to, it.value, it.filled) })
        }
        assertEquals(b.ends!!.best, r.ends!!.best, 1e-12)
        assertEquals(b.ends!!.worst, r.ends!!.worst, 1e-12)
        assertEquals(b.stats.pendingM, r.stats.pendingM, 1e-9)
    }

    @Test fun brokenLineIsSkippedAndCopied() {
        val b = book()
        for (leg in listOf("a", "b", "c")) ride(b, leg)
        file().appendText("{bozuk\n")
        val r = book()
        assertEquals(1, r.sectionsOf(lane()).size)
        val bad = File(file().parentFile, "g3-default.unreadable.jsonl")
        assertTrue(bad.readText().contains("{bozuk"))
    }

    @Test fun compactionKeepsState() {
        val b = book()
        for (leg in listOf("a", "b", "c")) ride(b, leg, rms = .4)
        ride(b, "d", lane = lane(7))
        repeat(1200) { file().appendText("""{"v":1,"reset":"name:Yok","at":1}""" + "\n") }
        val r = book()
        assertEquals(1, r.sectionsOf(lane()).size)
        assertTrue(file().readLines().size < 20)
        val again = book()
        assertEquals(r.sectionsOf(lane()).single().value, again.sectionsOf(lane()).single().value, 1e-12)
        assertEquals(r.stats.pendingM, again.stats.pendingM, 1e-9)
        assertTrue(again.stats.pendingM > 0)
    }

    @Test fun resetStreetRemovesAllWaysWithSameNameThenMeasuresAgain() {
        val b = book()
        for (leg in listOf("a", "b", "c")) { ride(b, leg, lane = lane(1)); ride(b, leg + "x", lane = lane(2)) }
        assertEquals(2, b.resetStreet("name:Nizami"))
        assertTrue(b.sectionsOf(lane(1)).isEmpty() && b.sectionsOf(lane(2)).isEmpty())
        assertTrue(b.needs(lane(1), 50.0, 0.0, 50.0))
        for (leg in listOf("d", "e", "f")) ride(b, leg, lane = lane(1))
        assertEquals(1, b.sectionsOf(lane(1)).size)
        assertTrue(book().sectionsOf(lane(2)).isEmpty())
    }

    @Test fun otherProfileFileIsSeparate() {
        val b = book()
        for (leg in listOf("a", "b", "c")) ride(b, leg)
        assertTrue(book("scooter-2").sectionsOf(lane()).isEmpty())
    }
}
