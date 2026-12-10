package com.kuryelog.logic.economics.insights

import com.kuryelog.logic.orders.TripRecord

/**
 * S47 C3b: restoran bekleme tablosunun ([RestaurantWaits.table]) 10 dk önbellekli okuyucusu; teklif rozeti ve sipariş kartı aynı nesneyi
 * kullanır. [trips] tablonun kaynağı (saklı + canlı siparişler), [now] saat. Yalnız restoran adı; müşteri verisi yok. Saf.
 */
class RestaurantWaitBook(private val trips: () -> List<TripRecord>, private val now: () -> Long) {
    private var table: List<RestaurantWait> = emptyList()
    private var at = Long.MIN_VALUE

    @Synchronized private fun table(): List<RestaurantWait> {
        val t = now()
        if (at != Long.MIN_VALUE && t - at in 0 until CACHE_MS) return table
        table = RestaurantWaits.table(trips(), t); at = t
        return table
    }

    /** [name] restoranının bekleme kaydı; ad yoksa ya da tabloda yoksa null. */
    @Synchronized fun of(name: String?): RestaurantWait? = if (RestaurantWaits.key(name) == null) null else RestaurantWaits.lookup(name, table())

    /** Sipariş kartı satırı ("Bu restoranda bekleme ort. 11 dk (6 sipariş)"): restoran bilinmiyorsa ya da örnek < [RestaurantWaits.MIN_SAMPLES] ise null. */
    fun cardLine(name: String?, tl: (String, String) -> String): String? =
        of(name)?.takeIf { it.samples >= RestaurantWaits.MIN_SAMPLES }?.let { RestaurantWaits.line(it, tl) }

    companion object { const val CACHE_MS = 600_000L }
}
