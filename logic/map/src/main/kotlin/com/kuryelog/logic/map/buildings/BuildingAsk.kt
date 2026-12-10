package com.kuryelog.logic.map.buildings

import com.kuryelog.logic.map.geo.GeoPoint

/**
 * S48-12 bina sorusu kapısı (saf): yalnız **müşteri teslimi**nden sonra (restoran durağı asla), defter sormayı isterse soru açılır; yeni teslim eskisini değiştirir,
 * [TTL_MS] sonra düşer. Hız [HIDE_MPS] ve üstündeyken gizli (düşmez), [SHOW_MPS] altında ya da hız bilinmezken görünür (arada önceki hâli korunur).
 */
class BuildingAsk {
    data class Question(val point: GeoPoint, val createdMs: Long)

    private var q: Question? = null
    private var shown = true

    val pending: Question? get() = q

    fun onDelivered(point: GeoPoint?, nowMs: Long, book: BuildingAccessBook) {
        q = point?.takeIf { book.shouldAsk(it.lat, it.lon, nowMs) }?.let { Question(it, nowMs) }
        shown = true
    }

    fun visible(speedMps: Double?, nowMs: Long): Question? {
        val x = q ?: return null
        if (nowMs - x.createdMs > TTL_MS) { q = null; return null }
        shown = when {
            speedMps == null || speedMps < SHOW_MPS -> true
            speedMps >= HIDE_MPS -> false
            else -> shown
        }
        return if (shown) x else null
    }

    /** [ok] null = atla (kayıt yok). */
    fun answer(ok: Boolean?, nowMs: Long, book: BuildingAccessBook, venue: Boolean) {
        val x = q ?: return
        q = null
        if (ok != null) book.answer(x.point.lat, x.point.lon, ok, venue, nowMs)
    }

    companion object {
        const val TTL_MS = 20 * 60_000L
        const val SHOW_MPS = 1.0
        const val HIDE_MPS = 1.5
    }
}
