package com.kuryelog.logic.economics.insights

import com.kuryelog.logic.core.Lang
import com.kuryelog.logic.orders.Card
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/**
 * "Analiz" sayfasının içeriği: [periods] seçici etiketleri (sıra = [Period]), [rangeLabel] seçili dönemin aralığı, [cards] sırayla C5
 * (dönem raporu), C4 (platform karşılaştırması), C3a (restoran bekleme). [empty] doluysa kart yok, ekran yalnız o metni gösterir.
 */
data class InsightsPage(val title: String, val periods: List<String>, val rangeLabel: String, val cards: List<Card>, val empty: String?)

/** Android çiziminin sayfa yüklenmeden önce gereken sabit metinleri (TR + AZ). */
class InsightsLabels(lang: Lang) {
    private val tl: (String, String) -> String = { tr, az -> if (lang == Lang.AZ) az else tr }
    val title = tl("Analiz", "Təhlil")
    /** Sıra [Period] ile aynı. */
    val periods = listOf(tl("Hafta", "Həftə"), tl("Ay", "Ay"))
    val empty = tl("Henüz yeterli kayıt yok", "Hələ kifayət qədər qeyd yoxdur")
    val loading = tl("Yükleniyor…", "Yüklənir…")
    val earlier = tl("Önceki dönem", "Əvvəlki dövr")
    val later = tl("Sonraki dönem", "Növbəti dövr")
}

/**
 * Dönem aralığı: hafta Pazartesi–Pazar, ay takvim ayı, hepsi [InsightsSource.zone] gününe göre; [offset] 0 = bu dönem, −1 = önceki.
 * Restoran kartı dönemden bağımsız son [RESTAURANT_DAYS] gün. Salt okunur; ağır iş (dosya okuma) [page] içinde olur, arka plan
 * iş parçacığında çağrılmalı.
 */
class Insights(private val src: InsightsSource, lang: Lang) {
    private val tl: (String, String) -> String = { tr, az -> if (lang == Lang.AZ) az else tr }
    private val labels = InsightsLabels(lang)

    fun page(period: Period, offset: Int = 0): InsightsPage {
        val today = LocalDate.parse(src.today())
        val (from, to) = range(today, period, offset)
        val (pFrom, pTo) = range(today, period, offset - 1)
        val byDay = InsightsFacts.tripsByDay(src)
        val days = InsightsFacts.days(src, byDay, from, to)
        val previous = InsightsFacts.days(src, byDay, pFrom, pTo)
        val since = today.minusDays(RESTAURANT_DAYS - 1L).toString()
        val recent = byDay.values.filter { it.date >= since }.flatMap { it.trips }
        val cards = PeriodReport.cards(days, previous, period, tl, src.zone()) + PlatformCompare.cards(days, tl, src.zone()) + RestaurantWaits.cards(recent, src.nowMs(), tl)
        return InsightsPage(
            title = labels.title,
            periods = labels.periods,
            rangeLabel = label(from, to, period),
            cards = cards,
            empty = if (cards.isEmpty()) labels.empty else null,
        )
    }

    companion object {
        const val RESTAURANT_DAYS = 90

        /** [from]..[to] dahil. */
        fun range(today: LocalDate, period: Period, offset: Int): Pair<LocalDate, LocalDate> = when (period) {
            Period.WEEK -> today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).plusWeeks(offset.toLong()).let { it to it.plusDays(6) }
            Period.MONTH -> today.withDayOfMonth(1).plusMonths(offset.toLong()).let { it to it.with(TemporalAdjusters.lastDayOfMonth()) }
        }

        private fun label(from: LocalDate, to: LocalDate, period: Period): String = when (period) {
            Period.WEEK -> String.format(Locale.US, "%02d.%02d.%d – %02d.%02d.%d", from.dayOfMonth, from.monthValue, from.year, to.dayOfMonth, to.monthValue, to.year)
            Period.MONTH -> String.format(Locale.US, "%02d.%d", from.monthValue, from.year)
        }
    }
}
