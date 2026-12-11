package com.kuryelog.logic.orders

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** S48-4 E4: zincir satırları yalnız kayıt satırlarından; adres, ad, koordinat metne girmez. */
class ChainStatusTest {
    private fun ts(clock: String) = "2026-10-11T$clock.000+0400"
    private fun row(type: String, clock: String, vararg kv: Pair<String, Any?>) = JSONObject().put("type", type).put("t", ts(clock)).also { j -> kv.forEach { j.put(it.first, it.second) } }
    private val tr = { a: String, _: String -> a }
    private fun snap(tripId: String, address: String?) = row("record_snapshot", "18:01:09", "id" to tripId, "record" to JSONObject().put("pickups", JSONArray().put(JSONObject().put("restaurant", "Borani").put("address", address))))

    @Test fun noOfferNoLines() = assertTrue(ChainStatus.lines(emptyList(), emptyList(), tr).isEmpty())

    @Test fun fullChain() {
        val orders = listOf(row("offer", "18:01:00", "offer_id" to "o1"), row("accepted", "18:01:05", "offer_id" to "o1", "id" to "t1", "tap_at" to ts("18:01:03")), snap("t1", "Uzeyir str. 17"))
        val events = listOf(row("restaurant_coordinate", "18:01:06", "trip" to "t1", "source" to "plus_code"), row("order_route_open", "18:01:07", "trip" to "t1", "stage" to "restaurant"))
        val l = ChainStatus.lines(orders, events, tr)
        assertEquals("Teklif okundu: 18:01:00", l[0])
        assertEquals("Kabul: anlaşıldı 18:01:05 (dokunuş 18:01:03)", l[1])
        assertEquals("Restoran adresi: okundu", l[2])
        assertEquals("Koordinat: Plus Code 18:01:06", l[3])
        assertEquals("Rota: kendiliğinden 18:01:07", l[4])
        assertFalse(l.joinToString().contains("Uzeyir"))
    }

    @Test fun brokenLinks() {
        val offer = row("offer", "18:01:00", "offer_id" to "o1")
        assertEquals("Kabul: bekleniyor", ChainStatus.lines(listOf(offer), emptyList(), tr)[1])
        val unconf = ChainStatus.lines(listOf(offer, row("accept_unconfirmed", "18:01:25", "offer_id" to "o1", "tap_at" to ts("18:01:03"))), emptyList(), tr)
        assertEquals("Kabul: dokunuldu, doğrulanamadı 18:01:03", unconf[1]); assertEquals(2, unconf.size)
        val acc = row("accepted", "18:01:05", "offer_id" to "o1", "id" to "t1")
        val l = ChainStatus.lines(listOf(offer, acc, snap("t1", null)), listOf(row("restaurant_coordinate_unavailable", "18:01:08", "trip" to "t1", "reason" to "not_found")), tr)
        assertEquals("Restoran adresi: yok", l[2]); assertEquals("Koordinat: çözülemedi (not_found) 18:01:08", l[3]); assertEquals("Rota: açılmadı", l[4])
        val nav = ChainStatus.lines(listOf(offer, acc, snap("t1", "x")), listOf(row("yolgo_venue", "18:02:00", "trip" to "t1")), tr)
        assertEquals("Rota: kurye uygulamasından (Navigate) 18:02:00", nav[4])
    }

    @Test fun usesTheLatestOffer() {
        val l = ChainStatus.lines(listOf(row("offer", "18:01:00", "offer_id" to "o1"), row("offer", "18:09:00", "offer_id" to "o2")), emptyList(), tr)
        assertEquals("Teklif okundu: 18:09:00", l[0])
    }
}
