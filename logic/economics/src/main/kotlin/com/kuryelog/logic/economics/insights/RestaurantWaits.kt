package com.kuryelog.logic.economics.insights

import com.kuryelog.logic.orders.Card
import com.kuryelog.logic.orders.TripRecord

/** C3a doldurur: restoranlarda bekleme (her zaman son 90 gün, dönemden bağımsız). C0'da yer tutucu (kart yok); imza sabit. */
object RestaurantWaits {
    @Suppress("UNUSED_PARAMETER")
    fun cards(trips: List<TripRecord>, nowMs: Long, tl: (String, String) -> String): List<Card> = emptyList()
}
