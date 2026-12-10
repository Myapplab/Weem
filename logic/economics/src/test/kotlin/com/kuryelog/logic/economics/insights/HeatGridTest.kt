package com.kuryelog.logic.economics.insights

import com.kuryelog.logic.economics.OfferGeo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** S47 C1a: 500 m ızgara eşlemesi. */
class HeatGridTest {
    @Test fun originAndKnownPointsMapToExpectedCells() {
        assertEquals(HeatCell(0, 0), HeatGrid.cellOf(40.2001, 49.6001))
        // ~500 m kuzey (0,0045°) bir satır, ~500 m doğu (0,006°) bir sütun yukarı
        assertEquals(HeatCell(1, 0), HeatGrid.cellOf(40.2046, 49.6001))
        assertEquals(HeatCell(0, 1), HeatGrid.cellOf(40.2001, 49.6061))
        // Bakü merkezi
        val c = HeatGrid.cellOf(40.4093, 49.8671)!!
        assertEquals(46, c.row)
        assertEquals(45, c.col)
    }

    @Test fun neighbouringPointsInTheSameCellShareIt() {
        val a = HeatGrid.cellOf(40.4000, 49.8500)
        val b = HeatGrid.cellOf(40.4010, 49.8510)   // ~110 m
        assertEquals(a, b)
        val far = HeatGrid.cellOf(40.4000, 49.8500 + 0.0062)   // ~500+ m doğu
        assertEquals(a!!.col + 1, far!!.col)
        assertEquals(a.row, far.row)
    }

    @Test fun invalidInputGivesNull() {
        assertNull(HeatGrid.cellOf(Double.NaN, 49.0))
        assertNull(HeatGrid.cellOf(40.0, Double.POSITIVE_INFINITY))
        assertNull(HeatGrid.cellOf(95.0, 49.0))
    }

    @Test fun centerLiesInsideItsCellAndCornersAreAbout500mClockwise() {
        val cell = HeatCell(20, 30)
        val c = HeatGrid.center(cell)
        assertEquals(cell, HeatGrid.cellOf(c.lat, c.lon))
        val k = HeatGrid.corners(cell)
        assertEquals(4, k.size)
        // SW, NW, NE, SE
        assertTrue(k[1].lat > k[0].lat && k[0].lon == k[1].lon)
        assertTrue(k[2].lon > k[1].lon && k[2].lat == k[1].lat)
        assertTrue(k[3].lat == k[0].lat && k[3].lon == k[2].lon)
        assertEquals(500.0, OfferGeo.haversineKm(k[0].lat, k[0].lon, k[1].lat, k[1].lon) * 1000.0, 5.0)
        assertEquals(500.0, OfferGeo.haversineKm(k[1].lat, k[1].lon, k[2].lat, k[2].lon) * 1000.0, 5.0)
        // köşeler komşu hücreyle ortak: NE köşesi (row+1, col+1) hücresinin SW köşesi
        assertEquals(HeatGrid.corners(HeatCell(21, 31))[0].lat, k[2].lat, 1e-12)
        assertEquals(HeatGrid.corners(HeatCell(21, 31))[0].lon, k[2].lon, 1e-12)
        assertNotNull(HeatGrid.cellOf(k[0].lat + 1e-9, k[0].lon + 1e-9))
    }
}
