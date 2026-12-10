package com.kuryelog.logic.orders

import com.kuryelog.logic.capture.DeliveryDetails
import com.kuryelog.logic.orders.DropoffCard.State
import org.junit.Assert.*
import org.junit.Test

/** S48-9B: müşteriye 500 m kala bilgi kartı: eşik, hedef türü, dururken büyür, hareket edince küçülür, sabitleme, teslimde kapanır, gizlilik. */
class DropoffCardTest {
    private val tr = { a: String, _: String -> a }
    private fun s(remaining: Double? = 400.0, customer: Boolean = true, light: Boolean = false, speed: Double? = 20.0, still: Long = 0, pinned: Boolean = false, m: Int = 500) =
        DropoffCard.state(remaining, customer, light, speed, still, pinned, m)

    @Test fun thresholdIsFiveHundredMetresByDefault() {
        assertEquals(State.HIDDEN, s(remaining = 501.0)); assertEquals(State.COMPACT, s(remaining = 500.0)); assertEquals(State.HIDDEN, s(remaining = null))
        assertEquals(State.COMPACT, s(remaining = 700.0, m = 800)); assertEquals(State.HIDDEN, s(remaining = 350.0, m = 300))
        assertEquals(500, DropoffCard.thresholdM(0)); assertEquals(300, DropoffCard.thresholdM(300)); assertEquals(500, DropoffCard.thresholdM(123))
    }

    @Test fun notOnTheRestaurantRoute() { assertEquals(State.HIDDEN, s(customer = false, light = true, still = 9_000)) }

    @Test fun growsWhenStoppedAtALightOrStillTwoSeconds() {
        assertEquals(State.EXPANDED, s(light = true))
        assertEquals(State.EXPANDED, s(speed = 0.0, still = 2_000))
        assertEquals("not yet 2 s", State.COMPACT, s(speed = 0.0, still = 1_900))
        assertEquals("moving", State.COMPACT, s(speed = 12.0, still = 9_000))
        assertEquals("no speed = not moving", State.EXPANDED, s(speed = null, still = 3_000))
    }

    @Test fun pinnedStaysExpandedWhileMoving() { assertEquals(State.EXPANDED, s(speed = 25.0, pinned = true)); assertEquals(State.HIDDEN, s(remaining = 900.0, pinned = true)) }

    @Test fun trackerShrinksWhenMovingPinsAndClosesOnDelivery() {
        val t = DropoffCard.Tracker()
        assertEquals(State.COMPACT, t.update(0, "c1", 400.0, true, false, 18.0))
        assertEquals(State.COMPACT, t.update(1_000, "c1", 380.0, true, false, 0.0))
        assertEquals(State.EXPANDED, t.update(3_100, "c1", 380.0, true, false, 0.0))
        assertEquals("moves again: compact", State.COMPACT, t.update(4_000, "c1", 370.0, true, false, 15.0))
        assertEquals("a new stop needs 2 s again", State.COMPACT, t.update(5_000, "c1", 370.0, true, false, 0.0))
        t.togglePin(); assertEquals(State.EXPANDED, t.update(5_500, "c1", 370.0, true, false, 20.0))
        assertEquals("delivered: closes and forgets the pin", State.HIDDEN, t.update(6_000, null, null, true, false, 0.0)); assertFalse(t.pinned)
        assertEquals("next customer starts compact", State.COMPACT, t.update(7_000, "c2", 300.0, true, false, 20.0))
    }

    private val d = DeliveryDetails(name = "Ali Veli", phone = "+994501234567", address = "Test küçəsi 1", building = "12B", entrance = "2", floor = "5",
        apartment = "17", doorCode = "1234", checkId = true, addressDetails = "Mavi qapı", note = "Zəng et: 055 123 45 67, qapıda gözlə")

    @Test fun cardNeverHasNameOrPhoneAndRedactsThePhoneInTheNote() {
        val i = DropoffCard.Info.of(d)
        val all = (listOfNotNull(DropoffCard.compact(i, tr)) + DropoffCard.expanded(i, tr)).joinToString("\n")
        assertFalse(all.contains("Ali")); assertFalse(all.contains("994501234567")); assertFalse(all.contains("123 45 67"))
        assertTrue(all.contains("Mavi qapı")); assertTrue(all.contains("qapıda gözlə"))
        assertEquals("Blok 12B · Giriş 2 · 5. kat · D 17 · Kod 1234", DropoffCard.compact(i, tr))
    }

    @Test fun compactListsOnlyKnownFieldsAndTruncatedNoteSaysSo() {
        val i = DropoffCard.Info.of(DeliveryDetails(apartment = "Oda 4", note = "Uzun not…"))
        assertEquals("Oda 4", DropoffCard.compact(i, tr))
        assertNull(DropoffCard.compact(DropoffCard.Info.of(DeliveryDetails(name = "X")), tr))
        assertTrue(DropoffCard.expanded(i, tr).last().contains("Notes"))
        assertEquals(1, i.fieldsFilled); assertTrue(i.hasNote); assertTrue(i.noteTruncated)
        assertEquals(DropoffCard.NOTE_MAX, DropoffCard.Info.of(DeliveryDetails(note = "a".repeat(900))).note!!.length)
    }
}
