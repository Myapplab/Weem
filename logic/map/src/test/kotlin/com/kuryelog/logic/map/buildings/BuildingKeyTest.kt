package com.kuryelog.logic.map.buildings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** S48-12: 20 m hücre anahtarı. */
class BuildingKeyTest {
    private val lat = 40.37712
    private val lon = 49.85304
    private fun north(m: Double) = lat + m / 111_320.0

    @Test fun sameDoorSameKey() {
        val (iy, _) = BuildingKey.cell(lat, lon)
        // Hücrenin ortasındaki kapı: 3 m oynama aynı hücrede kalır.
        val mid = (iy + 0.5) * 20.0 / 111_320.0
        assertEquals(BuildingKey.of(mid, lon), BuildingKey.of(mid + 3 / 111_320.0, lon))
    }

    @Test fun twentyFiveMetresIsAnotherCell() = assertNotEquals(BuildingKey.of(lat, lon), BuildingKey.of(north(25.0), lon))

    @Test fun cellEdgeIsFoundByNeighbours() {
        val (iy, _) = BuildingKey.cell(lat, lon)
        val edge = (iy + 1) * 20.0 / 111_320.0
        val below = edge - 1 / 111_320.0
        val above = edge + 1 / 111_320.0
        assertNotEquals(BuildingKey.of(below, lon), BuildingKey.of(above, lon))
        assertTrue(BuildingKey.of(above, lon) in BuildingKey.neighbours(below, lon))
        assertEquals(9, BuildingKey.neighbours(lat, lon).size)
    }

    @Test(expected = IllegalArgumentException::class) fun invalidCoordinate() { BuildingKey.of(Double.NaN, 49.0) }

    @Test(expected = IllegalArgumentException::class) fun outOfRange() { BuildingKey.of(91.0, 49.0) }

    @Test fun format() = assertTrue(Regex("b:-?[0-9]+:-?[0-9]+").matches(BuildingKey.of(lat, lon)))
}
