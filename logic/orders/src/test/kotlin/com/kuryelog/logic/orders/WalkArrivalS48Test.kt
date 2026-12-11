package com.kuryelog.logic.orders

import com.kuryelog.logic.capture.CourierParser
import com.kuryelog.logic.core.GpsFix
import org.junit.Assert.*
import org.junit.Test

/** S48-5: yürüyüşle varış (restoran: yalnız Wolt, müşteri). Eski varış kuralları değişmeden; ilk gelen kalır, yürüyüş yalnız bekleme (D9) varışını düzeltir. */
class WalkArrivalS48Test {
    private val wolt = "com.wolt.courierapp"
    private fun obs(at: Long, vararg text: String, actions: List<String> = emptyList()) = CourierParser.parse(wolt, text.toList(), actions, at, "ocr")
    private fun offer(at: Long) = obs(at, "Decline", "Ready in 1 min", "₼3.94", "2 stops (4.2 km) • 11–19 min", "Test Restoran",
        "Test küç. 1, Baku, AZ1025", "Customer drop-off", "40°22'00.0\"N 49°50'00.0\"E, Baku", "Accept", actions = listOf("Decline", "Accept"))
    private fun pickup(at: Long) = obs(at, "Pickup from", "TEST RESTORAN", "Test küç. 1, AZ1010 Baku", "Collect order", "#014", "Test A.",
        "Collect", "Cancel this delivery", actions = listOf("Collect", "Cancel this delivery"))
    private fun card(at: Long) = obs(at, "Dropoff to", "Test A.", "Test küçəsi 39k, Bakı", "Address details", "Order details",
        "From", "Test Restoran", "#408", "Difficulties with the delivery?", "Send a message")
    private val lat0 = 40.3777; private val lon0 = 49.8920
    private val place = VenueArrival.Venue(lat0, lon0, VenueArrival.SOURCE_GEOCODE)

    private fun atRestaurant(): Pair<DeliveryCore, TripRecord> {
        val c = DeliveryCore().also { it.start() }
        c.observe(offer(10_000)); c.click(wolt, "Accept", 14_000); c.observe(pickup(15_000))
        return c to c.active(wolt)!!.also { assertEquals(TripPhase.TO_RESTAURANT, it.phase) }
    }
    private fun atCustomer(): Pair<DeliveryCore, TripRecord> {
        val (c, _) = atRestaurant(); c.observe(card(600_000))
        return c to c.active(wolt)!!.also { assertEquals(TripPhase.TO_CUSTOMER, it.phase) }
    }
    private fun WalkArrival.walk(start: Long, n: Int = 8) { for (k in 0 until n) detector.step(start + k * 700L) }
    /** Konum [north] m kuzeyde; çağrı anı [now]. */
    private fun WalkArrival.at(c: DeliveryCore, now: Long, north: Double, kmh: Double? = 0.0, acc: Float = 5f, scooter: Double? = null,
                               nav: ArrivalDistance.Source? = null): List<CoreEvent> {
        val fix = GpsFix(0, now, lat0 + north / 111_195.0, lon0, accuracy = acc)
        return arrivals(c, fix, now, kmh, scooter, now, { _, _ -> place }, { _, _ -> nav }, { _, _ -> place }, { _ -> nav })
    }

    @Test fun walkingStartedInsideFiftyMetresIsTheRestaurantArrivalAtTheFirstStep() {
        val (c, t) = atRestaurant(); val w = WalkArrival()
        assertTrue(w.at(c, 90_000, 49.0).isEmpty()); assertTrue(w.armed)          // parked 49 m from the door: armed
        w.walk(100_000)
        val ev = w.at(c, 105_900, 49.0).single()
        assertEquals("restaurant_arrived", ev.type); assertEquals(WalkArrival.SOURCE_WALK_GEOCODE, ev.reason)
        assertEquals("the walk's first step, not the moment it was noticed", 100_000L, t.pickups.single().arrivedAt)
        assertEquals(TripPhase.WAITING, t.phase)
    }

    @Test fun walkingOutsideFiftyMetresOrWithoutAFreshFixIsNothing() {
        val (c, t) = atRestaurant(); val w = WalkArrival()
        w.walk(100_000)
        assertTrue(w.at(c, 105_900, 80.0).isEmpty()); assertFalse(w.armed)
        assertTrue("accuracy 40 m says nothing", w.at(c, 105_900, 10.0, acc = 40f).isEmpty())
        val stale = GpsFix(0, 60_000, lat0, lon0, accuracy = 5f)
        assertTrue(w.arrivals(c, stale, 60_000, 0.0, null, 105_900, { _, _ -> place }, { _, _ -> null }, { _, _ -> place }, { null }).isEmpty())
        assertNull(t.pickups.single().arrivedAt)
    }

    @Test fun ridingSpeedShakeIsNoWalk() {
        val (c, t) = atRestaurant(); val w = WalkArrival(); w.walk(100_000)
        assertTrue("GPS 15 km/h", w.at(c, 105_900, 20.0, kmh = 15.0).isEmpty())
        assertTrue("scooter 12 km/h", w.at(c, 105_900, 20.0, scooter = 12.0).isEmpty())
        assertNull(t.pickups.single().arrivedAt)
        assertEquals(1, w.at(c, 105_900, 20.0, scooter = 0.0).size)
    }

    @Test fun walkingInFromOutsideTakesTheMomentItGotThere() {
        val (c, t) = atRestaurant(); val w = WalkArrival(); w.walk(100_000)
        assertTrue(w.at(c, 104_000, 120.0).isEmpty())
        w.at(c, 105_900, 30.0)
        assertEquals("the last moment it was seen outside", 104_000L, t.pickups.single().arrivedAt)
    }

    @Test fun firstArrivalStaysAndOnlyTheDwellArrivalIsCorrected() {
        for (src in listOf("user_arrived_action", VenueArrival.SOURCE_NEAR_GEOCODE)) {
            val (c, t) = atRestaurant(); val w = WalkArrival(); w.walk(100_000)
            t.pickups.single().arrivedAt = 50_000; t.pickups.single().arrivalSource = src
            assertTrue(src, w.at(c, 105_900, 20.0).isEmpty()); assertEquals(50_000L, t.pickups.single().arrivedAt)
        }
        val (c, t) = atRestaurant(); val w = WalkArrival(); w.walk(100_000)
        c.venueArrived(t.id, 0, 50_000, VenueArrival.SOURCE_GEOCODE, 60_000)
        val ev = w.at(c, 105_900, 20.0).single()
        assertEquals("restaurant_arrival_corrected", ev.type); assertEquals(100_000L, t.pickups.single().arrivedAt)
        assertEquals(WalkArrival.SOURCE_WALK_GEOCODE, t.pickups.single().arrivalSource)
        assertTrue("walk arrival is final", w.at(c, 106_500, 20.0).isEmpty())
    }

    @Test fun afterTheCollectThereIsNoRestaurantWalk() {
        val (c, t) = atCustomer(); val w = WalkArrival(); w.walk(700_000)
        val ev = w.at(c, 705_900, 20.0)
        assertEquals(listOf("customer_arrived"), ev.map { it.type })
        assertNull("restaurant untouched", t.pickups.single().arrivedAt)
    }

    @Test fun customerWalkIsTheCustomerArrival() {
        val (c, t) = atCustomer(); val w = WalkArrival()
        w.at(c, 690_000, 40.0); w.walk(700_000)
        val ev = w.at(c, 705_900, 40.0).single()
        assertEquals(WalkArrival.SOURCE_WALK_CUSTOMER, ev.reason)
        val cu = t.customers.values.single()
        assertEquals(700_000L, cu.arrivedAt); assertEquals(TripPhase.AT_CUSTOMER, t.phase)
    }

    @Test fun walkBeforeTheLegStartedDoesNotCount() {
        val (c, t) = atCustomer(); val w = WalkArrival(); w.walk(100_000)       // before the pickup of this leg
        assertTrue(w.at(c, 105_900, 20.0).isEmpty()); assertNull(t.customers.values.single().arrivedAt)
    }
}
