package com.kuryelog.logic.map.buildings

import com.kuryelog.logic.map.MemoryRoadFiles
import com.kuryelog.logic.map.buildings.BuildingAccessBook.Access
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** S48-12: bina erişimi defteri. */
class BuildingAccessBookTest {
    private val lat = 40.37712
    private val lon = 49.85304
    private fun north(m: Double) = lat + m / 111_195.0
    private val day = 86_400_000L
    private fun book(files: MemoryRoadFiles = MemoryRoadFiles()) = BuildingAccessBook(files) { 0L }

    @Test fun majorityOfLastThree() {
        val b = book()
        b.answer(lat, lon, true, false, 1)
        assertEquals(Access.YES, b.access(b.lookup(lat, lon)!!))
        b.answer(lat, lon, false, false, 2)
        assertEquals(Access.MIXED, b.access(b.lookup(lat, lon)!!))
        b.answer(lat, lon, false, false, 3)
        assertEquals(Access.NO, b.access(b.lookup(lat, lon)!!))
    }

    @Test fun sixthAnswerDropsTheFirst() {
        val b = book()
        for (i in 1..6) b.answer(lat, lon, i != 1, false, i.toLong())
        val x = b.lookup(lat, lon)!!
        assertEquals(5, x.answers.size)
        assertTrue(x.answers.all { it.ok })
        assertEquals(2L, x.answers.first().atMs)
    }

    @Test fun limitDropsOldest() {
        val b = book()
        for (i in 0 until BuildingAccessBook.MAX_BUILDINGS + 1) b.answer(40.0 + i * 0.001, 49.0, true, false, 1_000L + i)
        assertEquals(BuildingAccessBook.MAX_BUILDINGS, b.buildings.size)
        assertNull(b.lookup(40.0, 49.0))
        assertNotNull(b.lookup(40.001, 49.0))
    }

    @Test fun lookupWithinThirtyMetres() {
        val b = book()
        b.answer(lat, lon, true, false, 1)
        assertNotNull(b.lookup(north(29.0), lon))
        assertNull(b.lookup(north(31.0), lon))
        b.answer(north(60.0), lon, false, false, 2)
        assertEquals(Access.YES, b.access(b.lookup(north(10.0), lon)!!))
    }

    @Test fun shouldAskRules() {
        val b = book()
        assertTrue(b.shouldAsk(lat, lon, 0))
        b.answer(lat, lon, true, false, 0)
        assertFalse("6 saat", b.shouldAsk(lat, lon, 5 * 3_600_000L))
        assertTrue(b.shouldAsk(lat, lon, 7 * 3_600_000L))
        b.answer(lat, lon, true, false, day)
        b.answer(lat, lon, true, false, 2 * day)
        assertFalse("3 aynı cevap", b.shouldAsk(lat, lon, 2 * day + 29 * day))
        assertTrue("31. gün", b.shouldAsk(lat, lon, 2 * day + 31 * day))
    }

    @Test fun venueFlagIsKept() {
        val b = book()
        b.answer(lat, lon, true, true, 1)
        b.answer(lat, lon, true, false, 2)
        assertTrue(b.lookup(lat, lon)!!.venue)
    }

    @Test fun jsonRoundTripAndNoPersonalKeys() {
        val files = MemoryRoadFiles()
        val b = book(files)
        b.answer(lat, lon, false, true, 5)
        val raw = files.files.getValue(BuildingAccessBook.FILE)
        assertFalse(Regex("address|name|phone", RegexOption.IGNORE_CASE).containsMatchIn(raw))
        val again = book(files)
        val x = again.lookup(lat, lon)!!
        assertEquals(Access.NO, again.access(x))
        assertTrue(x.venue)
        assertEquals(40.37712, x.lat, 0.0)
    }

    @Test fun damagedFileGivesEmptyBook() {
        val files = MemoryRoadFiles()
        files.files[BuildingAccessBook.FILE] = "{bozuk"
        val b = book(files)
        assertTrue(b.buildings.isEmpty())
        assertTrue(files.files.keys.any { it.startsWith(BuildingAccessBook.FILE + ".damaged-") })
    }

    @Test fun revisionAdvances() {
        val b = book()
        val r = b.revision.value
        b.answer(lat, lon, true, false, 1)
        assertEquals(r + 1, b.revision.value)
    }
}
