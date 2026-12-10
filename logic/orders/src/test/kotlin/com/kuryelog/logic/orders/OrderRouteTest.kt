package com.kuryelog.logic.orders

import com.kuryelog.logic.core.NavKind
import com.kuryelog.logic.core.NavOrigin
import com.kuryelog.logic.core.RouteStatus
import org.junit.Assert.*
import org.junit.Test

/** S48-4 E1: siparişten rota kuralı (saf). Kabul → restoran, alış → müşteri; Navigate kazanır; çift açma, uzak koordinat, başkasının rotası. */
class OrderRouteTest {
    private val now = 1_000_000L
    private val here = 40.3777 to 49.8920
    private fun north(m: Double) = 40.3777 + m / 111_195.0
    private var n = 0
    private val id = { "req-${++n}" }
    private fun trip(tid: String = "t1") = TripRecord(tid, "com.wolt.courierapp", null, 0).also { it.pickups.add(PickupRecord("Borani Sahil", "Uzeyir Hajibayli str. 17", null)) }
    private fun restaurant(t: TripRecord = trip(), la: Double = north(2_000.0), intent: Boolean = false) = OrderRoute.restaurant(t, 0, la, 49.8920, intent)
    private fun customer(t: TripRecord = trip(), address: String? = "Test küçəsi 1, AZ1000 Baku", intent: Boolean = false): OrderRoute.Candidate {
        val c = CustomerRecord("c1", com.kuryelog.logic.capture.DeliveryDetails(name = "Ali Veli", address = address))
        return OrderRoute.customer(t, c, north(3_000.0), 49.8920, intent) { tr, _ -> tr }
    }
    private fun target(origin: NavOrigin, la: Double, kind: NavKind = NavKind.RESTAURANT) =
        RouteStatus(RouteStatus.Target(la, 49.8920, kind, origin, now - 5_000, null), null, now)

    @Test fun acceptedOrderOpensItsRestaurantOnce() {
        val r = OrderRoute()
        val req = r.next(listOf(restaurant()), null, here, now, id)!!
        assertEquals(NavKind.RESTAURANT, req.target.kind); assertEquals(NavOrigin.ORDER, req.target.origin); assertEquals("Borani Sahil", req.target.label)
        assertEquals(now, req.target.requestedAtMs)
        assertNull("one request per stage", r.next(listOf(restaurant()), null, here, now + 1_000, id))
    }

    @Test fun pickedUpOrderOpensTheCustomerWithAnEstimateLabelAndNoNameOrPhone() {
        val r = OrderRoute()
        val req = r.next(listOf(customer()), null, here, now, id)!!
        assertEquals(NavKind.CUSTOMER, req.target.kind)
        assertEquals("Test küçəsi 1, AZ1000 Baku (tahmini konum)", req.target.label)
        assertFalse(req.target.label!!.contains("Ali"))
        assertEquals("tahmini konum", r.next(listOf(customer(trip("t2"), address = null)), null, here, now, id)!!.target.label)
    }

    @Test fun theCouriersNavigateWins() {
        val r = OrderRoute()
        assertNull(r.next(listOf(restaurant(intent = true)), null, here, now, id))
        assertNull("not retried later either", r.next(listOf(restaurant()), null, here, now + 10_000, id))
        // A fresh intent target at the same coordinate also counts as already open.
        val r2 = OrderRoute()
        assertNull(r2.next(listOf(restaurant()), target(NavOrigin.INTENT, north(2_000.0)), here, now, id))
    }

    @Test fun sameTargetAlreadyOpenIsNotOpenedAgain() {
        val r = OrderRoute()
        assertNull(r.next(listOf(restaurant()), target(NavOrigin.MAP, north(2_020.0)), here, now, id))
    }

    @Test fun farCoordinateOrUnknownPositionOpensNothing() {
        val r = OrderRoute()
        assertNull(r.next(listOf(restaurant(la = north(60_000.0))), null, here, now, id))
        assertNull(r.next(listOf(restaurant()), null, null, now, id))
        assertNotNull("a later fix near it opens it", r.next(listOf(restaurant()), null, here, now, id))
    }

    @Test fun anotherOrdersOrTheCouriersRouteIsNeverReplaced() {
        val r = OrderRoute()
        // Order t1's customer route is open (ours).
        val first = r.next(listOf(customer()), null, here, now, id)!!
        val ours = RouteStatus(RouteStatus.Target(first.target.lat, first.target.lon, NavKind.CUSTOMER, NavOrigin.ORDER, now, null), null, now)
        // A second order's restaurant must not replace it; the same order's next stage may.
        val t2 = trip("t2")
        assertNull(r.next(listOf(restaurant(t2)), ours, here, now + 5_000, id))
        val t1 = trip("t1")
        assertNotNull(r.next(listOf(restaurant(t1, la = north(500.0))), ours, here, now + 5_000, id))
        // The courier's own route (not order) stays.
        val mine = target(NavOrigin.MAP, north(9_000.0))
        assertNull(r.next(listOf(restaurant(trip("t3"))), mine, here, now + 5_000, id))
        // Once it is gone the waiting order opens.
        assertNotNull(r.next(listOf(restaurant(trip("t3"))), null, here, now + 6_000, id))
    }

    @Test fun orderTargetsNeverBindAsAPickupTarget() {
        // E8: only a courier-app "Navigate" (origin intent) ties a target to a pickup; our own origin=order target must not loop back into it.
        val t = trip().let { TripRecord(it.id, it.pkg, null, 0).also { x -> x.pickups.add(PickupRecord("Borani Sahil", null)) } }
        val ours = RouteStatus.Target(north(2_000.0), 49.8920, NavKind.RESTAURANT, NavOrigin.ORDER, now, "com.wolt.courierapp")
        assertNull(NavBinding.pickupOf(ours, listOf(t), ScreenTrail(), now))
    }
}
