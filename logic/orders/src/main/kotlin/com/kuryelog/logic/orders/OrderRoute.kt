package com.kuryelog.logic.orders

import com.kuryelog.logic.core.NavKind
import com.kuryelog.logic.core.NavOrigin
import com.kuryelog.logic.core.NavTarget
import com.kuryelog.logic.core.RouteStatus

/**
 * S48-4 E1: siparişten rota. Sipariş kabul edilir edilmez (restoran koordinatı hazır olunca) restoran rotası, alıştan sonra (müşteri
 * koordinatı hazır olunca) müşteri rotası kendiliğinden açılır; telefon cepteyken kimse Wolt'ta "Navigate"e basmasa da rota gelir.
 *
 * Kurallar: kullanıcının "Navigate"i (`origin=intent`) her zaman kazanır; aynı hedef zaten açıksa, koordinat konuma [MAX_M]'den uzaksa
 * ya da başka bir siparişin/kullanıcının rotası açıkken açmaz; sipariş başına aşama başına bir kez. Etikette ad, telefon, not yok:
 * restoran adı ya da müşteri adres metni (+ "tahmini konum"). Koordinatlar kayda yazılmaz.
 */
class OrderRoute {
    /** Açılmış hedefler: anahtar → (sipariş, koordinat). Süreç belleğinde; yeniden başlayınca aynı aşama bir kez daha açılabilir. */
    private data class Opened(val tripId: String, val lat: Double, val lon: Double)
    private val opened = HashMap<String, Opened>()

    /** Aday: [key] sipariş + aşama (+ müşteri/alış), [intentFor] kullanıcının "Navigate"i bu aşama için var mı. */
    data class Candidate(val key: String, val tripId: String, val kind: NavKind, val lat: Double, val lon: Double, val label: String?, val intentFor: Boolean)
    /** Açılacak hedef ve nedeni (kayda: yalnız aşama + kaynak). */
    data class Request(val key: String, val tripId: String, val target: NavTarget)

    /**
     * Açılacak ilk aday (sipariş kabul sırasıyla) ya da null. [route] son rota durumu, [here] konum (yoksa hiçbir şey açılmaz: 50 km
     * sınırı doğrulanamaz), [id] istek kimliği üretici.
     */
    fun next(candidates: List<Candidate>, route: RouteStatus?, here: Pair<Double, Double>?, now: Long, id: () -> String): Request? {
        if (here == null) return null
        val current = route?.freshTarget(now)
        for (c in candidates) {
            if (c.key in opened) continue
            // Kullanıcı bu aşama için kendisi "Navigate"e bastı: onun hedefi kazanır, bizimki açılmaz (bir daha denenmez).
            if (c.intentFor) { opened[c.key] = Opened(c.tripId, c.lat, c.lon); continue }
            // Aynı hedef zaten açık (kullanıcı ya da önceki istek): tekrar açma.
            if (current != null && VenueArrival.metres(current.lat, current.lon, c.lat, c.lon) < SAME_M) { opened[c.key] = Opened(c.tripId, c.lat, c.lon); continue }
            if (VenueArrival.metres(here.first, here.second, c.lat, c.lon) > MAX_M) continue
            // Açık rota yalnız aynı siparişin kendi (origin=order) rotasıysa ezilir; başka siparişin ya da kullanıcının rotasına dokunulmaz.
            if (current != null && !ours(current, c.tripId)) continue
            opened[c.key] = Opened(c.tripId, c.lat, c.lon)
            return Request(c.key, c.tripId, NavTarget(id(), c.lat, c.lon, c.kind, NavOrigin.ORDER, null, now, c.label))
        }
        return null
    }

    /** [target] bu siparişin daha önce bizim açtığımız rotası mı (kaynak `order`, koordinat aynı siparişin açılmış bir hedefinde). */
    private fun ours(target: RouteStatus.Target, tripId: String): Boolean = target.origin == NavOrigin.ORDER &&
        opened.values.any { it.tripId == tripId && VenueArrival.metres(it.lat, it.lon, target.lat, target.lon) < SAME_M }

    fun forget(tripId: String) { opened.values.removeAll { it.tripId == tripId } ; opened.keys.removeAll { it.startsWith("$tripId:") } }
    fun clear() = opened.clear()

    companion object {
        /** Konuma bu kadar uzak koordinat (yanlış çözülmüş adres) rota açmaz. */
        const val MAX_M = 50_000.0
        /** İki koordinat bu kadar yakınsa aynı hedef sayılır. */
        const val SAME_M = 60.0

        /** Restoran adayı: açık alışın restoran adı ve koordinatı. */
        fun restaurant(t: TripRecord, i: Int, lat: Double, lon: Double, intentFor: Boolean) =
            Candidate("${t.id}:r$i", t.id, NavKind.RESTAURANT, lat, lon, t.pickups.getOrNull(i)?.restaurant?.takeIf { it.isNotBlank() }, intentFor)
        /** Müşteri adayı: yalnız adres metni + "tahmini konum" (ad, telefon, not yok). */
        fun customer(t: TripRecord, c: CustomerRecord, lat: Double, lon: Double, intentFor: Boolean, tl: (String, String) -> String): Candidate {
            val addr = c.details.address?.takeIf { it.isNotBlank() }?.lineSequence()?.first()?.trim()
            val tag = tl("tahmini konum", "təxmini yer")
            return Candidate("${t.id}:c${c.id}", t.id, NavKind.CUSTOMER, lat, lon, if (addr != null) "$addr ($tag)" else tag, intentFor)
        }
    }
}
