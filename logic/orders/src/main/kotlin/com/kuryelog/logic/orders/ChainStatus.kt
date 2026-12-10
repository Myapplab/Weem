package com.kuryelog.logic.orders

import org.json.JSONObject

/**
 * S48-4 E4: kabul zinciri tanısı (Siparişler → Araçlar "zincir" satırları). Son teklif için halkalar yalnız bugünün kayıtlarından
 * (`orders.jsonl`, `events.jsonl`) okunur, yeni veri uydurulmaz: teklif okundu → kabul → restoran adresi → koordinat → rota açıldı.
 * Her satır "Halka: durum · SS:dd:ss"; durum bilinmiyorsa "yok" / "bekleniyor". Adres, ad ve koordinat metne girmez.
 */
object ChainStatus {
    /** [orders] ve [events] bugünün satırları (eskiden yeniye); teklif yoksa boş. */
    fun lines(orders: List<JSONObject>, events: List<JSONObject>, tl: (String, String) -> String): List<String> {
        val offer = orders.lastOrNull { it.optString("type") == "offer" } ?: return emptyList()
        val offerId = offer.optString("offer_id").takeIf { it.isNotEmpty() }
        val offerAt = clock(offer.optString("t"))
        val out = ArrayList<String>()
        out += "${tl("Teklif okundu", "Təklif oxundu")}: ${offerAt ?: tl("yok", "yox")}"

        fun after(r: JSONObject, types: Set<String>) = r.optString("type") in types && offerId != null && r.optString("offer_id") == offerId
        val accepted = orders.lastOrNull { after(it, setOf("accepted")) }
        val unconfirmed = orders.lastOrNull { after(it, setOf("accept_unconfirmed")) }
        val tap = (accepted ?: unconfirmed)?.optString("tap_at")?.takeIf { it.isNotEmpty() }?.let(::clock)
        val resolved = orders.lastOrNull { after(it, setOf("rejected", "offer_unconfirmed")) }
        val kabul = when {
            accepted != null -> tl("anlaşıldı", "müəyyən edildi") + " " + (clock(accepted.optString("t")) ?: "") + (tap?.let { " (" + tl("dokunuş", "toxunuş") + " $it)" } ?: "")
            unconfirmed != null -> tl("dokunuldu, doğrulanamadı", "toxunuldu, təsdiqlənmədi") + (tap?.let { " $it" } ?: "")
            resolved != null -> tl("kabul edilmedi", "qəbul edilmədi")
            else -> tl("bekleniyor", "gözlənilir")
        }
        out += "${tl("Kabul", "Qəbul")}: ${kabul.trim()}"

        val tripId = accepted?.optString("id")?.takeIf { it.isNotEmpty() }
        if (tripId == null) return out
        val snapshot = orders.lastOrNull { it.optString("id") == tripId && it.has("record") }
        val address = snapshot?.optJSONObject("record")?.optJSONArray("pickups")?.optJSONObject(0)?.optString("address").orEmpty().isNotBlank()
        out += "${tl("Restoran adresi", "Restoran ünvanı")}: ${if (address) tl("okundu", "oxundu") else tl("yok", "yox")}"

        fun ev(vararg types: String) = events.lastOrNull { it.optString("type") in types && it.optString("trip") == tripId }
        val coord = ev("restaurant_coordinate")
        val coordFail = ev("restaurant_coordinate_unavailable")
        out += "${tl("Koordinat", "Koordinat")}: " + when {
            coord != null -> (if (coord.optString("source") == "plus_code") "Plus Code" else "Geocoder") + " " + (clock(coord.optString("t")) ?: "")
            coordFail != null -> tl("çözülemedi", "həll edilmədi") + " (" + coordFail.optString("reason") + ") " + (clock(coordFail.optString("t")) ?: "")
            else -> if (address) tl("bekleniyor", "gözlənilir") else tl("yok", "yox")
        }.trim()
        val route = ev("order_route_open", "yolgo_venue")
        out += "${tl("Rota", "Marşrut")}: " + when {
            route == null -> tl("açılmadı", "açılmadı")
            route.optString("type") == "yolgo_venue" -> tl("kurye uygulamasından (Navigate)", "kuryer tətbiqindən (Navigate)")
            else -> tl("kendiliğinden", "avtomatik")
        } + (route?.let { " " + (clock(it.optString("t")) ?: "") } ?: "")
        return out.map { it.trim() }
    }

    /** "2026-10-17T13:11:00.123+0400" → "13:11:00"; okunamazsa null. */
    private fun clock(ts: String): String? = ts.takeIf { it.length >= 19 && it[10] == 'T' }?.substring(11, 19)
}
