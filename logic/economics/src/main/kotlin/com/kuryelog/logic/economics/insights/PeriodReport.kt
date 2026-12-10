package com.kuryelog.logic.economics.insights

import com.kuryelog.logic.economics.DayReportCard
import com.kuryelog.logic.economics.EnergyState
import com.kuryelog.logic.orders.Block
import com.kuryelog.logic.orders.Card
import com.kuryelog.logic.orders.OrderHistory
import com.kuryelog.logic.orders.Style
import com.kuryelog.logic.orders.Tile
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.Locale

// S47 C5 — Analiz sayfasının dönem raporu (N4 gün raporunun hafta/ay hâli). Saf: Android'siz test edilir. Toplamlar günlerin [DayFacts.report]
// alanlarının toplamıdır (yeniden hesap yok); ölçülmeyen değer null/"—". Müşteri adı/telefonu hiçbir yerde kullanılmaz.

/** Bir dönemin toplamları. Para ₼, [net] enerji maliyeti düşülmüş. Paydası 0 olan oranlar null. */
data class PeriodTotals(
    val from: String, val to: String, val workedDays: Int, val orders: Int,
    val gross: Double, val tips: Double, val commission: Double,
    val netBeforeEnergy: Double, val energyWh: Double, val energyCost: Double, val net: Double,
    val shiftMin: Double, val km: Double, val measuredTrips: Int, val deliveredTrips: Int,
) {
    val netPerHour: Double? get() = if (shiftMin > 0.0) net / (shiftMin / 60.0) else null
    val netPerOrder: Double? get() = if (orders > 0) net / orders else null
    val netPerKm: Double? get() = if (km > 0.0) net / km else null
    /** Enerji hiç ölçülmediyse (0 Wh) null: "0 Wh/km" ölçülmüş gibi görünmesin. */
    val whPerKm: Double? get() = if (km > 0.0 && energyWh > 0.0) energyWh / km else null
}

object PeriodReport {
    /** Saat dilimi / gün sıralamasına girmek için en az vardiya dakikası. */
    const val MIN_SLOT_MIN = 120.0

    private fun f1(n: Double) = String.format(Locale.US, "%.1f", n)
    private fun f2(n: Double) = String.format(Locale.US, "%.2f", n)

    /** Çalışılan gün = siparişi ya da vardiyası olan gün. [days] boşsa from/to boş. */
    fun totals(days: List<DayFacts>): PeriodTotals {
        val r = days.map { it.report }
        return PeriodTotals(
            from = days.firstOrNull()?.date ?: "", to = days.lastOrNull()?.date ?: "",
            workedDays = days.count { it.report.orders > 0 || it.shiftMin > 0.0 },
            orders = r.sumOf { it.orders }, gross = r.sumOf { it.gross }, tips = r.sumOf { it.tips }, commission = r.sumOf { it.commission },
            netBeforeEnergy = r.sumOf { it.netBeforeEnergy }, energyWh = r.sumOf { it.energyWh }, energyCost = r.sumOf { it.energyCost },
            net = r.sumOf { it.net }, shiftMin = days.sumOf { it.shiftMin }, km = days.sumOf { it.shiftKm },
            measuredTrips = r.sumOf { it.measuredTrips }, deliveredTrips = r.sumOf { it.deliveredTrips },
        )
    }

    /** Net/saat en yüksek gün (vardiyası en az [MIN_SLOT_MIN]); yoksa null. */
    fun bestDay(days: List<DayFacts>): Pair<String, Double>? =
        days.filter { it.shiftMin >= MIN_SLOT_MIN }.map { it.date to it.report.net / (it.shiftMin / 60.0) }.maxByOrNull { it.second }

    /** Vardiya dakikaları yerel saate göre dilimlere bölünür (gece yarısını aşan vardiya iki güne/dilime dağılır). */
    internal fun blockMinutes(days: List<DayFacts>, zone: ZoneId): Map<HourBlock, Double> {
        val out = HashMap<HourBlock, Double>()
        for (d in days) for (span in d.shiftSpans) {
            var t = span.first
            val end = span.last
            while (t < end) {
                val z = Instant.ofEpochMilli(t).atZone(zone)
                val next = minOf(end, z.truncatedTo(ChronoUnit.HOURS).plusHours(1).toInstant().toEpochMilli())
                if (next <= t) break
                out.merge(HourBlock.of(z.hour), (next - t) / 60_000.0, Double::plus)
                t = next
            }
        }
        return out
    }

    /**
     * Net/saat en yüksek saat dilimi: pay = o dilimde teklif edilen teslim siparişlerin neti (enerji maliyeti sipariş enerjisinden düşülür),
     * payda = o dilimdeki vardiya dakikası (en az [MIN_SLOT_MIN]). Yoksa null.
     */
    fun bestBlock(days: List<DayFacts>, zone: ZoneId): Pair<HourBlock, Double>? {
        val minutes = blockMinutes(days, zone)
        val net = HashMap<HourBlock, Double>()
        for (d in days) {
            val perWh = d.report.prices.aznPerWh()
            for (t in d.trips) {
                if (!t.countsAsDelivered) continue
                val n = t.net ?: continue
                val cost = (OrderHistory.energyOf(t)?.coerceAtLeast(0.0) ?: 0.0) * (perWh ?: 0.0)
                val h = Instant.ofEpochMilli(OrderHistory.offerAt(t)).atZone(zone).hour
                net.merge(HourBlock.of(h), n - cost, Double::plus)
            }
        }
        return minutes.filter { it.value >= MIN_SLOT_MIN }.map { (b, m) -> b to (net[b] ?: 0.0) / (m / 60.0) }.maxByOrNull { it.second }
    }

    /** Net/saat değişimi (%); önceki yok/0 ya da bu dönemin net/saati yoksa null. */
    fun trendPct(now: PeriodTotals, before: PeriodTotals?): Double? {
        val a = now.netPerHour ?: return null
        val b = before?.netPerHour?.takeIf { it > 0.0 } ?: return null
        return (a - b) / b * 100.0
    }

    private fun dayName(date: String, tl: (String, String) -> String): String = when (LocalDate.parse(date).dayOfWeek) {
        DayOfWeek.MONDAY -> tl("Pazartesi", "Bazar ertəsi")
        DayOfWeek.TUESDAY -> tl("Salı", "Çərşənbə axşamı")
        DayOfWeek.WEDNESDAY -> tl("Çarşamba", "Çərşənbə")
        DayOfWeek.THURSDAY -> tl("Perşembe", "Cümə axşamı")
        DayOfWeek.FRIDAY -> tl("Cuma", "Cümə")
        DayOfWeek.SATURDAY -> tl("Cumartesi", "Şənbə")
        DayOfWeek.SUNDAY -> tl("Pazar", "Bazar")
    }

    /**
     * Dönem kartları: özet (+ eğilim), en iyi gün/saat, enerji. Dönemde sipariş ve vardiya yoksa boş liste.
     * [zone] saat dilimi içindir (Analiz sayfası yerel saatle); verilmezse cihaz saat dilimi.
     */
    fun cards(days: List<DayFacts>, previous: List<DayFacts>, period: Period, tl: (String, String) -> String, zone: ZoneId = ZoneId.systemDefault()): List<Card> {
        val now = totals(days)
        if (now.orders == 0 && now.shiftMin <= 0.0) return emptyList()
        val week = period == Period.WEEK
        val out = ArrayList<Card>()
        val dash = "—"

        // (1) Özet + eğilim
        val b = mutableListOf<Block>(
            Block.Line(if (week) tl("Bu hafta", "Bu həftə") else tl("Bu ay", "Bu ay"), Style.TITLE),
            Block.Line(tl("Net (enerji maliyeti düşülmüş)", "Xalis (enerji xərci çıxılmış)"), Style.MUTED),
            Block.Big(f2(now.net) + " ₼"),
            Block.Tiles(listOf(
                Tile(now.netPerHour?.let { f1(it) + "₼" } ?: dash, tl("net/saat", "xalis/saat")),
                Tile(now.orders.toString(), tl("sipariş", "sifariş")),
            )),
            Block.Tiles(listOf(
                Tile(if (now.shiftMin > 0.0) f1(now.shiftMin / 60.0) + tl(" sa", " saat") else dash, tl("vardiya", "növbə")),
                Tile(if (now.km > 0.0) f1(now.km) + " km" else dash, tl("mesafe", "məsafə")),
            )),
        )
        trendPct(now, totals(previous).takeIf { previous.isNotEmpty() })?.let { p ->
            val r = Math.round(p)
            val sign = if (r >= 0) "+" else "-"
            val v = Math.abs(r)
            b += Block.Line(
                if (week) tl("Önceki haftaya göre net/saat $sign%$v", "Əvvəlki həftəyə görə xalis/saat $sign$v%")
                else tl("Önceki aya göre net/saat $sign%$v", "Əvvəlki aya görə xalis/saat $sign$v%"),
                if (p >= 0.0) Style.ACCENT_BOLD else Style.BOLD,
            )
        }
        out += Card(b, hero = false, outlined = true)

        // (3) En iyi gün / saat (eşik altı yazılmaz)
        val best = mutableListOf<Block>()
        bestDay(days)?.let { (date, v) -> best += Block.Line(tl("En iyi gün: ", "Ən yaxşı gün: ") + dayName(date, tl) + " " + f1(v) + tl(" ₼/sa", " ₼/saat"), Style.BOLD) }
        bestBlock(days, zone)?.let { (blk, v) -> best += Block.Line(tl("En iyi saat: ", "Ən yaxşı saat: ") + blk.label(tl) + " · " + f1(v) + tl(" ₼/sa", " ₼/saat"), Style.BOLD) }
        if (best.isNotEmpty()) out += Card(best, hero = false, outlined = true)

        // (4) Enerji ve maliyet
        out += energyCard(days, now, tl)
        return out
    }

    private fun energyCard(days: List<DayFacts>, now: PeriodTotals, tl: (String, String) -> String): Card {
        val reports = days.map { it.report }
        val state = when {
            reports.any { it.energyState == EnergyState.COSTED } -> EnergyState.COSTED
            reports.any { it.energyState == EnergyState.NO_PRICE } -> EnergyState.NO_PRICE
            else -> EnergyState.NOT_MEASURED
        }
        val base = reports.first().copy(
            energyWh = now.energyWh, measuredTrips = now.measuredTrips, deliveredTrips = now.deliveredTrips, energyState = state, energyCost = now.energyCost,
        )
        val b = mutableListOf<Block>(Block.Line(tl("Enerji ve maliyet", "Enerji və xərc"), Style.TITLE))
        if (state != EnergyState.NOT_MEASURED) {
            b += Block.Tiles(listOf(
                Tile(Math.round(now.energyWh).toString() + " Wh", tl("enerji", "enerji")),
                Tile(now.whPerKm?.let { Math.round(it).toString() + " Wh/km" } ?: "—", tl("tüketim", "sərfiyyat")),
                Tile(if (state == EnergyState.COSTED) f2(now.energyCost) + "₼" else "—", tl("maliyet", "xərc")),
            ))
        }
        // Fiyat/ölçüm durumu: günlük raporla aynı metin kalıbı (tam gün raporu uzun formülünü tekrarlamayız).
        when (state) {
            EnergyState.COSTED -> b += Block.Line(DayReportCard.missingNote(base, tl).trim().ifEmpty { tl("Enerji maliyeti net'ten düşüldü.", "Enerji xərci xalisdən çıxıldı.") }, Style.MUTED)
            else -> b += Block.Line(DayReportCard.energyNote(base, tl), Style.MUTED)
        }
        return Card(b, hero = false, outlined = true)
    }
}
