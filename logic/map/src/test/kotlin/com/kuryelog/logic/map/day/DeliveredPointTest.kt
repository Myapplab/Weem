package com.kuryelog.logic.map.day

import com.kuryelog.logic.map.geo.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** S48-12: bina sorusunun noktası: müşteri hedefi → varış noktası → null. */
class DeliveredPointTest {
    @Test fun priority() {
        val o = OrderRec(1, 0)
        assertNull(DayController.pointOf(o))
        o.custLat = 40.1; o.custLon = 49.1
        assertEquals(GeoPoint(40.1, 49.1), DayController.pointOf(o))
        o.customerTarget = GeoPoint(40.2, 49.2)
        assertEquals(GeoPoint(40.2, 49.2), DayController.pointOf(o))
    }
}
