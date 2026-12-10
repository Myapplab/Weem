package com.kuryelog.logic.map.buildings

import com.kuryelog.logic.map.MemoryRoadFiles
import com.kuryelog.logic.map.geo.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** S48-12: teslim sonrası bina sorusu kapısı. */
class BuildingAskTest {
    private val p = GeoPoint(40.37712, 49.85304)
    private val book = BuildingAccessBook(MemoryRoadFiles()) { 0L }

    @Test fun visibleWhenStoppedHiddenWhileRiding() {
        val a = BuildingAsk()
        a.onDelivered(p, 0, book)
        assertNotNull(a.visible(0.2, 1_000))
        assertNull(a.visible(3.0, 2_000))
        assertNull("arada önceki hâl", a.visible(1.2, 3_000))
        assertNotNull(a.visible(0.5, 4_000))
        assertNotNull(a.visible(null, 5_000))
    }

    @Test fun dropsAfterTwentyMinutes() {
        val a = BuildingAsk()
        a.onDelivered(p, 0, book)
        assertNotNull(a.visible(0.0, 19 * 60_000L))
        assertNull(a.visible(0.0, 21 * 60_000L))
        assertNull(a.pending)
    }

    @Test fun newDeliveryReplaces() {
        val a = BuildingAsk()
        a.onDelivered(p, 0, book)
        val q = GeoPoint(40.38, 49.86)
        a.onDelivered(q, 1_000, book)
        assertEquals(q, a.visible(0.0, 2_000)!!.point)
    }

    @Test fun skipWritesNothing() {
        val a = BuildingAsk()
        a.onDelivered(p, 0, book)
        a.answer(null, 1_000, book, false)
        assertNull(a.pending)
        assertTrue(book.buildings.isEmpty())
        a.onDelivered(p, 2_000, book)
        a.answer(false, 3_000, book, false)
        assertEquals(1, book.buildings.size)
    }

    @Test fun noPointOrNoNeedMeansNoQuestion() {
        val a = BuildingAsk()
        a.onDelivered(null, 0, book)
        assertNull(a.visible(0.0, 1))
        book.answer(p.lat, p.lon, true, false, 0)
        a.onDelivered(p, 1_000, book)
        assertNull(a.visible(0.0, 2_000))
    }
}
