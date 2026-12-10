package com.kuryelog.logic.economics.insights

import com.kuryelog.logic.economics.OfferGeo
import com.kuryelog.logic.orders.OrderHistory
import com.kuryelog.logic.orders.TripRecord
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * Bir hücre × saat diliminin toplamları: [waitMin] hücrede boş (vardiyada, çevrimiçi, siparişsiz) beklenen dakika, [orderMin] o hücrede
 * teklif alınan siparişlerin kabulden teslime süresi, [orders]/[net] bu siparişlerin sayısı ve net'i. Konum/müşteri verisi içermez.
 */
data class HeatStat(val cell: HeatCell, val block: HourBlock, val waitMin: Double, val orderMin: Double, val orders: Int, val net: Double) {
    /** "Burada beklemeye başlanan bir saatin getirisi" (₼/sa); örnek azsa (MIN_ORDERS, MIN_MIN) null: yanıltıcı tek sipariş çizilmez. */
    val netPerHour: Double?
        get() {
            val min = waitMin + orderMin
            return if (orders >= EarningsHeat.MIN_ORDERS && min >= EarningsHeat.MIN_MIN) net / (min / 60.0) else null
        }

    fun toJson(): JSONObject = JSONObject().put("row", cell.row).put("col", cell.col).put("block", block.name)
        .put("waitMin", waitMin).put("orderMin", orderMin).put("orders", orders).put("net", net)

    companion object {
        fun parse(j: JSONObject): HeatStat? {
            if (!j.has("row") || !j.has("col") || !j.has("orders")) return null
            val block = HourBlock.values().firstOrNull { it.name == j.optString("block") } ?: return null
            val wait = j.optDouble("waitMin", Double.NaN); val ord = j.optDouble("orderMin", Double.NaN); val net = j.optDouble("net", Double.NaN)
            if (!wait.isFinite() || !ord.isFinite() || !net.isFinite() || wait < 0 || ord < 0) return null
            return HeatStat(HeatCell(j.optInt("row"), j.optInt("col")), block, wait, ord, j.optInt("orders"), net)
        }
    }
}

/** Haritada çizilecek hücre; [tier] 1 = en iyi … 3. */
data class HeatTile(val cell: HeatCell, val netPerHour: Double, val tier: Int, val orders: Int)

/** "Şimdi nerede beklemeli" önerisi; konum bilinmiyorsa [distanceM] ve [bearingDeg] null. */
data class HeatHint(val cell: HeatCell, val netPerHour: Double, val distanceM: Double?, val bearingDeg: Double?, val orders: Int)

object EarningsHeat {
    const val MIN_ORDERS = 3
    const val MIN_MIN = 90.0
    const val MAX_GAP_MS = 30_000L
    const val MAX_AGE_DAYS = 60
    const val MAX_ACC_M = 65.0
    const val HINT_MAX_M = 3_000.0
    const val MAX_TILES = 40
    private const val MAX_OFFER_GPS_AGE_MS = 30_000L
    private const val MAX_OFFER_FIX_GAP_MS = 60_000L
    private const val OPEN_ORDER_CAP_MS = 60 * 60_000L

    private class Acc { var wait = 0.0; var orderMin = 0.0; var orders = 0; var net = 0.0 }
    private data class Key(val cell: HeatCell, val block: HourBlock)
    private class Busy(val from: Long, val to: Long)
    private class Pending(val trip: TripRecord, val at: Long, val endMs: Long) { var best: GpsPoint? = null; var bestGap = Long.MAX_VALUE }

    private fun goodFix(p: GpsPoint) = p.accM != null && p.accM <= MAX_ACC_M

    /**
     * Bir günün toplamları. [gps] tek geçişte (Sequence) okunur. Bekleme: ardışık iki iyi GPS noktası ≤ [MAX_GAP_MS] arayla ve ilk noktanın anı
     * vardiya + çevrimiçi içinde, sipariş dışındaysa, aradaki süre ilk noktanın hücresine/saat dilimine yazılır. Sipariş: teslim edilmiş ve net'i olan
     * her sipariş, teklif anı konumunun hücresine (teklif konumu iyiyse o, değilse ≤ 60 sn uzaktaki en yakın iyi GPS noktası; ikisi de yoksa sayılmaz)
     * ve teklif saatinin dilimine yazılır. Eşik altı hücreler de döner ([merge] günleri birleştirir; eşik [HeatStat.netPerHour]'dadır).
     */
    fun dayStats(day: DayFacts, gps: Sequence<GpsPoint>, zone: ZoneId): List<HeatStat> {
        val acc = LinkedHashMap<Key, Acc>()
        fun at(k: Key) = acc.getOrPut(k) { Acc() }
        fun blockOf(ms: Long) = HourBlock.of(Instant.ofEpochMilli(ms).atZone(zone).hour)

        val busy = day.trips.map { t -> Busy(t.acceptedAt, endOf(t) ?: (t.acceptedAt + OPEN_ORDER_CAP_MS)) }
        val pendings = ArrayList<Pending>()
        for (t in day.trips) {
            if (!t.countsAsDelivered || t.net == null) continue
            val end = endOf(t) ?: continue
            val offerAt = OrderHistory.offerAt(t)
            val o = t.offer
            val lat = o?.lat; val lon = o?.lon
            val direct = o != null && lat != null && lon != null && o.gpsAccuracyM.let { it != null && it <= MAX_ACC_M } &&
                o.gpsAgeMs.let { it != null && it in 0..MAX_OFFER_GPS_AGE_MS }
            val cell = if (direct) HeatGrid.cellOf(lat!!, lon!!) else null
            if (cell != null) addOrder(::at, Key(cell, blockOf(offerAt)), t, end)
            else if (!direct) pendings += Pending(t, offerAt, end)
        }

        var prev: GpsPoint? = null
        for (p in gps) {
            for (pd in pendings) {
                val gap = Math.abs(p.atMs - pd.at)
                if (gap <= MAX_OFFER_FIX_GAP_MS && goodFix(p) && gap < pd.bestGap) { pd.best = p; pd.bestGap = gap }
            }
            val a = prev
            prev = p
            if (a == null || !goodFix(a) || !goodFix(p)) continue
            val dt = p.atMs - a.atMs
            if (dt <= 0 || dt > MAX_GAP_MS) continue
            val t = a.atMs
            if (day.shiftSpans.none { t in it } || day.online.none { t >= it.startAt && t <= it.endAt }) continue
            if (busy.any { t >= it.from && t <= it.to }) continue
            val cell = HeatGrid.cellOf(a.lat, a.lon) ?: continue
            at(Key(cell, blockOf(t))).wait += dt / 60_000.0
        }
        for (pd in pendings) {
            val b = pd.best ?: continue
            val cell = HeatGrid.cellOf(b.lat, b.lon) ?: continue
            addOrder(::at, Key(cell, blockOf(pd.at)), pd.trip, pd.endMs)
        }
        return acc.map { (k, v) -> HeatStat(k.cell, k.block, v.wait, v.orderMin, v.orders, v.net) }
    }

    private fun endOf(t: TripRecord): Long? = t.completedAt ?: t.deliveredInferredAt

    private fun addOrder(at: (Key) -> Acc, k: Key, t: TripRecord, end: Long) {
        val a = at(k)
        a.orders += 1
        a.net += t.net ?: 0.0
        a.orderMin += (end - t.acceptedAt).coerceAtLeast(0L) / 60_000.0
    }

    /** Günlerin toplamlarını hücre × dilim başına toplar. */
    fun merge(parts: Collection<List<HeatStat>>): List<HeatStat> {
        val m = LinkedHashMap<Key, HeatStat>()
        for (s in parts.flatten()) {
            val k = Key(s.cell, s.block)
            val o = m[k]
            m[k] = if (o == null) s else HeatStat(s.cell, s.block, o.waitMin + s.waitMin, o.orderMin + s.orderMin, o.orders + s.orders, o.net + s.net)
        }
        return m.values.toList()
    }

    /** [block] için çizilecek hücreler: eşiği geçenler, ₼/sa'ya göre üst %20 → 1, sonraki %30 → 2, kalan → 3; en çok [MAX_TILES] (en iyiler). */
    fun tiles(stats: List<HeatStat>, block: HourBlock): List<HeatTile> {
        val ranked = stats.filter { it.block == block }.mapNotNull { s -> s.netPerHour?.let { s to it } }
            .sortedWith(compareByDescending<Pair<HeatStat, Double>> { it.second }.thenBy { it.first.cell.row }.thenBy { it.first.cell.col })
        val n = ranked.size
        val t1 = Math.ceil(n * 0.2).toInt(); val t2 = Math.ceil(n * 0.5).toInt()
        return ranked.mapIndexed { i, (s, v) -> HeatTile(s.cell, v, if (i < t1) 1 else if (i < t2) 2 else 3, s.orders) }.take(MAX_TILES)
    }

    /**
     * [here] biliniyorsa [HINT_MAX_M] içindeki en yüksek ₼/sa'lı hücre (eşitlikte yakın olan); bilinmiyorsa genel en yüksek (mesafe/yön null).
     * Kazancı pozitif olmayan hücre önerilmez; yoksa null.
     */
    fun hint(stats: List<HeatStat>, block: HourBlock, here: OfferGeo.LatLon?): HeatHint? {
        var best: HeatHint? = null
        for (s in stats) {
            if (s.block != block) continue
            val v = s.netPerHour ?: continue
            if (v <= 0.0) continue
            val c = HeatGrid.center(s.cell)
            val d = here?.let { OfferGeo.haversineKm(it.lat, it.lon, c.lat, c.lon) * 1000.0 }
            if (d != null && d > HINT_MAX_M) continue
            val h = HeatHint(s.cell, v, d, here?.let { bearing(it, c) }, s.orders)
            val b = best
            if (b == null || h.netPerHour > b.netPerHour || (h.netPerHour == b.netPerHour && (h.distanceM ?: 0.0) < (b.distanceM ?: 0.0))) best = h
        }
        return best
    }

    private fun bearing(a: OfferGeo.LatLon, b: OfferGeo.LatLon): Double {
        val r = PI / 180.0
        val dl = (b.lon - a.lon) * r
        val y = sin(dl) * cos(b.lat * r)
        val x = cos(a.lat * r) * sin(b.lat * r) - sin(a.lat * r) * cos(b.lat * r) * cos(dl)
        return (atan2(y, x) / r + 360.0) % 360.0
    }

    /** Katman rengi (ARGB): 1 = yeşil, 2 = sarı, 3 ve ötesi = gri; koyu temada daha açık tonlar (C1b). */
    fun tierArgb(tier: Int, dark: Boolean): Int = when {
        tier <= 1 -> if (dark) 0xFF4CD27A else 0xFF2E9E4F
        tier == 2 -> if (dark) 0xFFFFC83D else 0xFFE0A100
        else -> if (dark) 0xFFB0B5BD else 0xFF8A8F98
    }.toInt()

    /** Katman çizgi kalınlığı (dp): 1 → 4, 2 → 3, 3 ve ötesi → 2 (C1b). */
    fun tierWidthDp(tier: Int): Float = when {
        tier <= 1 -> 4f
        tier == 2 -> 3f
        else -> 2f
    }

    /** "Nerede beklemeli" şeridi yalnız vardiya açık, rota yok, açık sipariş yok ve katman açıkken görünür (C1b). */
    fun hintWanted(shiftActive: Boolean, hasRoute: Boolean, busy: Boolean, layerOn: Boolean): Boolean = shiftActive && !hasRoute && !busy && layerOn

    private val DIRS_TR = listOf("K", "KD", "D", "GD", "G", "GB", "B", "KB")
    private val DIRS_AZ = listOf("Şm", "ŞmŞ", "Ş", "CŞ", "C", "CQ", "Q", "ŞmQ")

    /** "Şimdi en iyi bekleme: ~14 ₼/sa · 1,2 km KD (9 sipariş)"; konum bilinmiyorsa mesafe/yön yok. Koordinat metne girmez. */
    fun hintText(h: HeatHint, tl: (String, String) -> String): String {
        val v = Math.round(h.netPerHour)
        val d = h.distanceM
        val where = if (d == null) "" else {
            val km = if (d < 1000.0) "${Math.round(d)} m" else String.format(Locale.US, "%.1f", d / 1000.0).replace('.', ',') + " km"
            val idx = h.bearingDeg?.let { (Math.round(it / 45.0).toInt() % 8 + 8) % 8 }
            " · " + km + (idx?.let { " " + tl(DIRS_TR[it], DIRS_AZ[it]) } ?: "")
        }
        return tl("Şimdi en iyi bekleme: ~$v ₼/sa$where (${h.orders} sipariş)", "İndi ən yaxşı gözləmə: ~$v ₼/saat$where (${h.orders} sifariş)")
    }
}
