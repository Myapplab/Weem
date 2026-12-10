package com.kuryelog.logic.economics.insights

import com.kuryelog.logic.orders.Card

/** C5 doldurur: hafta/ay raporu ve önceki dönemle karşılaştırma. C0'da yer tutucu (kart yok); imza sabit. */
object PeriodReport {
    @Suppress("UNUSED_PARAMETER")
    fun cards(days: List<DayFacts>, previous: List<DayFacts>, period: Period, tl: (String, String) -> String): List<Card> = emptyList()
}
