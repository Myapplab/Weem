package com.kuryelog.logic.map.input

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** S48-4 E2: adresteki Plus Code yerelde çözülür; düz sokak adresi çözülmez (Android Geocoder'a kalır). */
class LocalCoordinateTest {
    @Test fun plusCodeInTheAddressLineResolvesLocally() {
        val r = LocalCoordinate.resolve("9RQW+344 Baku")
        assertNotNull(r); assertEquals(40.4, r!![0], 0.2); assertEquals(49.85, r[1], 0.2)
    }

    @Test fun plainStreetAddressDoesNot() {
        assertNull(LocalCoordinate.resolve("Uzeyir Hajibayli str. 17, AZ1000 Baku"))
        assertNull(LocalCoordinate.resolve(""))
    }
}
