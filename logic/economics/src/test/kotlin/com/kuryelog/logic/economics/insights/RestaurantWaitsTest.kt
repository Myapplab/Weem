package com.kuryelog.logic.economics.insights

import com.kuryelog.logic.orders.Block
import com.kuryelog.logic.orders.PickupRecord
import com.kuryelog.logic.orders.TripRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** S47 C3a: restoran bekleme tablosu, eşikler, ad eşleşmesi ve TR/AZ metinler. */
class RestaurantWaitsTest {
    private val now = 1_800_000_000_000L
    private val day = 86_400_000L
    private val tr = { t: String, _: String -> t }
    private val az = { _: String, a: String -> a }
    private var seq = 0

    private fun trip(vararg p: PickupRecord) = TripRecord("t${seq++}", "wolt", null, now - day, pickups = p.toMutableList())
    private fun pick(name: String?, waitMin: Double, agoMs: Long = day, arrived: Boolean = true) =
        PickupRecord(name, null, arrivedAt = if (arrived) now - agoMs - (waitMin * 60_000).toLong() else null, pickedAt = now - agoMs)
    private fun many(name: String, mins: List<Double>) = mins.map { trip(pick(name, it)) }

    @Test fun keyNormalizesWithRootLocale() {
        assertEquals("burger king", RestaurantWaits.key("  Burger   King. "))
        assertEquals("istanbul", RestaurantWaits.key("İstanbul"))   // Locale.ROOT: birleşik nokta atılır
        assertEquals("əli kəbab", RestaurantWaits.key("Əli, Kəbab!"))
        assertNull(RestaurantWaits.key("  ..  "))
        assertNull(RestaurantWaits.key(null))
    }

    @Test fun sampleThresholdAndMedianAndSlow() {
        val trips = many("Pizza", listOf(10.0, 12.0, 20.0)) + many("Kebap", listOf(10.0, 12.0))
        val t = RestaurantWaits.table(trips, now)
        val p = t.first { it.key == "pizza" }
        assertEquals(3, p.samples); assertEquals(12.0, p.medianMin, 1e-6); assertEquals(14.0, p.avgMin, 1e-6); assertTrue(p.slow)
        assertFalse(t.first { it.key == "kebap" }.slow)   // 2 örnek: medyan 11 olsa da yavaş değil
        assertEquals(11.0, t.first { it.key == "kebap" }.medianMin, 1e-6)
        assertFalse(RestaurantWaits.table(many("Hızlı", listOf(2.0, 3.0, 4.0)), now).single().slow)
    }

    @Test fun outliersAndMissingTimesAreDropped() {
        val trips = many("A", listOf(5.0, 5.0, 5.0)) + trip(pick("A", 61.0)) + trip(pick("A", 5.0, arrived = false)) +
            trip(PickupRecord("A", null, arrivedAt = now - day, pickedAt = now - day - 60_000)) + trip(pick(null, 5.0))
        val a = RestaurantWaits.table(trips, now).single()
        assertEquals(3, a.samples)
        assertEquals(60.0, RestaurantWaits.table(listOf(trip(pick("B", 60.0))), now).single().medianMin, 1e-3)
    }

    @Test fun ninetyDayWindow() {
        val trips = listOf(trip(pick("A", 5.0, agoMs = 89 * day)), trip(pick("A", 5.0, agoMs = 91 * day)))
        assertEquals(1, RestaurantWaits.table(trips, now).single().samples)
    }

    @Test fun multiplePickupsCountSeparately() {
        val t = trip(pick("A", 4.0), pick("B", 9.0), pick("A", 6.0))
        val tb = RestaurantWaits.table(listOf(t), now)
        assertEquals(1, tb.first { it.key == "a" }.samples - 1)
        assertEquals(2, tb.first { it.key == "a" }.samples)
        assertEquals(5.0, tb.first { it.key == "a" }.avgMin, 1e-6)
    }

    @Test fun lookupExactThenSimilar() {
        val tb = RestaurantWaits.table(many("Burger King", listOf(5.0, 6.0, 7.0)) + many("Dominos", listOf(9.0, 9.0, 9.0)), now)
        assertEquals("burger king", RestaurantWaits.lookup("burger  king.", tb)!!.key)
        assertNotNull(RestaurantWaits.lookup("Burg3r King", tb))   // OCR titremesi
        assertEquals("dominos", RestaurantWaits.lookup("Dominos", tb)!!.key)
        assertNull(RestaurantWaits.lookup("Sushi", tb))
        assertNull(RestaurantWaits.lookup(null, tb))
        assertNull(RestaurantWaits.lookup("..", tb))
    }

    @Test fun lineAndCardsTexts() {
        val trips = many("Pizza", listOf(10.0, 12.0, 11.0, 11.0, 12.0, 10.0))
        val w = RestaurantWaits.table(trips, now).single()
        assertEquals("Bu restoranda bekleme ort. 11 dk (6 sipariş)", RestaurantWaits.line(w, tr))
        assertEquals("Bu restoranda gözləmə ort. 11 dəq (6 sifariş)", RestaurantWaits.line(w, az))
        val cards = RestaurantWaits.cards(trips, now, tr)
        assertEquals(1, cards.size)   // tek restoran: "En hızlı" boş kalır
        assertTrue((cards[0].blocks[0] as Block.Heading).text == "En çok bekleten")
        assertTrue(RestaurantWaits.cards(trips, now, az)[0].blocks.filterIsInstance<Block.Line>().any { it.text.contains("sifariş") })
        assertTrue(RestaurantWaits.cards(emptyList(), now, tr).isEmpty())
        assertTrue(RestaurantWaits.cards(many("A", listOf(5.0, 5.0)), now, tr).isEmpty())
    }

    @Test fun cardsLimitRowsAndSplitFastFromSlow() {
        val trips = (1..20).flatMap { i -> many("R$i x", listOf(i.toDouble(), i.toDouble(), i.toDouble())) }
        val cards = RestaurantWaits.cards(trips, now, tr)
        assertEquals(2, cards.size)
        val slow = cards[0].blocks.filterIsInstance<Block.Line>().drop(1)
        val fast = cards[1].blocks.filterIsInstance<Block.Line>().drop(1)
        assertEquals(10, slow.size); assertEquals(5, fast.size)
        assertTrue(slow[0].text.startsWith("R20 x")); assertTrue(fast[0].text.startsWith("R1 x"))
    }
}
