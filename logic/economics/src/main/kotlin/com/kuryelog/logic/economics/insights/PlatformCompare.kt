package com.kuryelog.logic.economics.insights

import com.kuryelog.logic.economics.OfferScorePage
import com.kuryelog.logic.orders.Block
import com.kuryelog.logic.orders.Card
import com.kuryelog.logic.orders.OrderHistory
import com.kuryelog.logic.orders.Style
import com.kuryelog.logic.orders.Tile
import com.kuryelog.logic.orders.Tone
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/**
 * Bir platformun bir dilimdeki (toplam / saat dilimi / haftanın günü) çevrimiçi süresi ve teslim edilen siparişleri.
 * [net]: `TripRecord.net` toplamı (yalnız teslim edilen ve neti bilinen siparişler); [orderMin]: teklif → teslim dakikaları toplamı,
 * yalnız süresi bilinen [timedOrders] sipariş için. Eşik altı oranlar null (uydurma değer yok).
 */
data class PlatformSlot(
    val platform: String,
    val onlineMin: Double,
    val orders: Int,
    val net: Double,
    val orderMin: Double,
    val timedOrders: Int = orders,
) {
    private val enoughOnline get() = onlineMin >= PlatformCompare.MIN_ONLINE_MIN
    private val enoughOrders get() = orders >= PlatformCompare.MIN_ORDERS
    val netPerOnlineHour: Double? get() = if (enoughOnline) net / (onlineMin / 60.0) else null
    val ordersPerHour: Double? get() = if (enoughOnline) orders / (onlineMin / 60.0) else null
    val netPerOrder: Double? get() = if (enoughOrders) net / orders else null
    val avgOrderMin: Double? get() = if (enoughOrders && timedOrders > 0) orderMin / timedOrders else null
    internal val hasData get() = onlineMin > 0.0 || orders > 0
}

/** S47 C4: Wolt / Bolt Food karşılaştırması (çevrimiçi saat başına net; saat dilimi ve haftanın günü). Salt okunur, müşteri verisi yok. */
object PlatformCompare {
    const val MIN_ONLINE_MIN = 120.0
    const val MIN_ORDERS = 3
    /** İki platformun ₼/sa farkı en az bu oranda değilse kazanan yok. */
    private const val MIN_GAP = 0.10
    private val PLATFORMS = OrderHistory.PLATFORMS
    private const val HOUR_MS = 3_600_000L

    private class Acc(val platform: String) {
        var online = 0.0; var orders = 0; var net = 0.0; var orderMin = 0.0; var timed = 0
        fun slot() = PlatformSlot(platform, online, orders, net, orderMin, timed)
    }

    private fun <K> collect(days: List<DayFacts>, zone: ZoneId, key: (java.time.ZonedDateTime) -> K): Map<K, Map<String, PlatformSlot>> {
        val acc = LinkedHashMap<K, LinkedHashMap<String, Acc>>()
        fun slot(k: K, p: String) = acc.getOrPut(k) { LinkedHashMap() }.getOrPut(p) { Acc(p) }
        for (d in days) {
            for (s in d.online) {
                val p = OfferScorePage.platform(s.pkg)
                if (p !in PLATFORMS || s.endAt <= s.startAt) continue
                // Oturumu yerel saat sınırlarında (tam saat) dilimle; her parça kendi dilim/gününe yazılır.
                var t = s.startAt
                while (t < s.endAt) {
                    val z = Instant.ofEpochMilli(t).atZone(zone)
                    val next = minOf(s.endAt, z.truncatedTo(java.time.temporal.ChronoUnit.HOURS).plusHours(1).toInstant().toEpochMilli())
                    val end = if (next > t) next else t + HOUR_MS
                    slot(key(z), p).online += (minOf(end, s.endAt) - t) / 60_000.0
                    t = end
                }
            }
            for (t in d.trips) {
                val p = OfferScorePage.platform(t.pkg)
                if (p !in PLATFORMS || !t.countsAsDelivered) continue
                val net = t.net ?: continue
                val a = slot(key(Instant.ofEpochMilli(OrderHistory.offerAt(t)).atZone(zone)), p)
                a.orders++; a.net += net
                OrderHistory.totalMinutes(t)?.let { a.orderMin += it; a.timed++ }
            }
        }
        return acc.mapValues { (_, m) -> m.mapValues { it.value.slot() } }
    }

    fun total(days: List<DayFacts>): Map<String, PlatformSlot> =
        collect(days, ZoneId.of("UTC")) { Unit }[Unit].orEmpty().let { m -> ordered(m) }

    private fun ordered(m: Map<String, PlatformSlot>): Map<String, PlatformSlot> =
        PLATFORMS.filter { it in m }.associateWith { m.getValue(it) }

    fun byBlock(days: List<DayFacts>, zone: ZoneId): Map<HourBlock, Map<String, PlatformSlot>> =
        collect(days, zone) { HourBlock.of(it.hour) }.toSortedMap().mapValues { ordered(it.value) }

    fun byWeekday(days: List<DayFacts>, zone: ZoneId): Map<DayOfWeek, Map<String, PlatformSlot>> =
        collect(days, zone) { it.dayOfWeek }.toSortedMap().mapValues { ordered(it.value) }

    /** İkisi de eşik üstünde (≥ [MIN_ONLINE_MIN] dk ve ≥ [MIN_ORDERS] sipariş) ve ₼/sa farkı ≥ %10 ise kazananın adı, yoksa null. */
    fun better(a: PlatformSlot?, b: PlatformSlot?): String? {
        if (a == null || b == null || a.orders < MIN_ORDERS || b.orders < MIN_ORDERS) return null
        val x = a.netPerOnlineHour ?: return null
        val y = b.netPerOnlineHour ?: return null
        val hi = maxOf(x, y); val lo = minOf(x, y)
        if (hi <= lo || hi - lo < MIN_GAP * Math.abs(lo) - 1e-9) return null
        return if (x > y) a.platform else b.platform
    }

    /** [zone] verilmezse cihaz saat dilimi (günler zaten [InsightsSource.zone] gününe göre; Android'de ikisi aynıdır). */
    fun cards(days: List<DayFacts>, tl: (String, String) -> String, zone: ZoneId = ZoneId.systemDefault()): List<Card> {
        val total = collect(days, zone) { Unit }[Unit].orEmpty().let { ordered(it) }.filterValues { it.hasData }
        if (total.isEmpty()) return emptyList()
        val out = ArrayList<Card>()
        val lack = tl("yetersiz veri", "məlumat azdır")
        for ((p, s) in total) {
            val tone = Tone.of(p)
            out += Card(listOf(
                Block.Heading(p, tone),
                Block.Tiles(listOf(
                    Tile(num(s.netPerOnlineHour), tl("₼/çevrimiçi saat", "₼/onlayn saat"), tone),
                    Tile(num(s.ordersPerHour), tl("sipariş/saat", "sifariş/saat"), tone),
                    Tile(num(s.netPerOrder), tl("₼/sipariş", "₼/sifariş"), tone),
                    Tile(num(s.avgOrderMin, 0), tl("ort. dk", "ort. dəq"), tone),
                )),
                Block.Line(tl("Çevrimiçi ${hm(s.onlineMin)} · ${s.orders} sipariş", "Onlayn ${hm(s.onlineMin)} · ${s.orders} sifariş"), Style.MUTED),
            ), tone = tone)
        }
        if (total.size < 2) return out
        val lines = ArrayList<Block>()
        lines += Block.Heading(tl("Saat dilimine göre", "Saat diliminə görə"))
        for ((b, m) in byBlock(days, zone)) {
            if (m.values.none { it.hasData }) continue
            lines += Block.Line("${b.label(tl)}: ${verdict(m, lack, tl)}")
        }
        val dayLines = ArrayList<Block>()
        for ((d, m) in byWeekday(days, zone)) {
            if (m.values.none { it.hasData }) continue
            dayLines += Block.Line("${dayName(d, tl)}: ${verdict(m, lack, tl)}")
        }
        lines += Block.Divider
        lines += Block.Heading(tl("Haftanın gününe göre", "Həftənin gününə görə"))
        lines += dayLines
        lines += Block.Sub(tl("Not: iki uygulama birlikte açıkken süre ikisine de yazılır", "Qeyd: iki tətbiq birlikdə açıq olanda müddət ikisinə də yazılır"))
        out += Card(lines, outlined = true)
        return out
    }

    private fun verdict(m: Map<String, PlatformSlot>, lack: String, tl: (String, String) -> String): String {
        val w = m["Wolt"]; val b = m["Bolt Food"]
        val win = better(w, b)
        if (win != null) {
            val x = m.getValue(win); val y = m.getValue(if (win == "Wolt") "Bolt Food" else "Wolt")
            return tl("$win daha iyi (${num(x.netPerOnlineHour)} ↔ ${num(y.netPerOnlineHour)} ₼/sa)", "$win daha yaxşıdır (${num(x.netPerOnlineHour)} ↔ ${num(y.netPerOnlineHour)} ₼/sa)")
        }
        if (w?.netPerOnlineHour != null && b?.netPerOnlineHour != null && w.orders >= MIN_ORDERS && b.orders >= MIN_ORDERS)
            return tl("fark küçük (${num(w.netPerOnlineHour)} ↔ ${num(b.netPerOnlineHour)} ₼/sa)", "fərq kiçikdir (${num(w.netPerOnlineHour)} ↔ ${num(b.netPerOnlineHour)} ₼/sa)")
        return lack
    }

    private fun dayName(d: DayOfWeek, tl: (String, String) -> String): String = when (d) {
        DayOfWeek.MONDAY -> tl("Pazartesi", "Bazar ertəsi")
        DayOfWeek.TUESDAY -> tl("Salı", "Çərşənbə axşamı")
        DayOfWeek.WEDNESDAY -> tl("Çarşamba", "Çərşənbə")
        DayOfWeek.THURSDAY -> tl("Perşembe", "Cümə axşamı")
        DayOfWeek.FRIDAY -> tl("Cuma", "Cümə")
        DayOfWeek.SATURDAY -> tl("Cumartesi", "Şənbə")
        DayOfWeek.SUNDAY -> tl("Pazar", "Bazar")
    }

    private fun num(v: Double?, digits: Int = 1): String =
        if (v == null || !v.isFinite()) "—" else String.format(Locale.US, "%.${digits}f", v).replace('.', ',')

    private fun hm(min: Double): String {
        val m = Math.round(min)
        return String.format(Locale.US, "%d:%02d", m / 60, m % 60)
    }
}
