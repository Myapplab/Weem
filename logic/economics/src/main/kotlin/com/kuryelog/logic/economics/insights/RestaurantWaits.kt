package com.kuryelog.logic.economics.insights

import com.kuryelog.logic.orders.Block
import com.kuryelog.logic.orders.Card
import com.kuryelog.logic.orders.OfferMatch
import com.kuryelog.logic.orders.Style
import com.kuryelog.logic.orders.TripRecord
import java.util.Locale

/** Restoran başına bekleme (alışa varış → paket alındı), her zaman son 90 gün, dönemden bağımsız. [name] yalnız restoran adıdır (müşteri verisi yok). */
data class RestaurantWait(val key: String, val name: String, val samples: Int, val avgMin: Double, val medianMin: Double, val lastAt: Long, val slow: Boolean)

/** C3a: restoran bekleme süresi öğrenmesi ve Analiz kartları. */
object RestaurantWaits {
    const val MIN_SAMPLES = 3
    const val SLOW_MEDIAN_MIN = 8.0
    const val MAX_AGE_DAYS = 90
    const val MAX_WAIT_MIN = 60.0
    private const val SLOW_ROWS = 10
    private const val FAST_ROWS = 5

    /** Karşılaştırma anahtarı: kırp, [Locale.ROOT] küçük harf, noktalama at, art arda boşluk tek; boş → null. */
    fun key(name: String?): String? {
        val k = (name ?: return null).trim().lowercase(Locale.ROOT)
            .replace(Regex("[^\\p{L}\\p{N}\\s]+"), "").replace(Regex("\\s+"), " ").trim()
        return k.ifEmpty { null }
    }

    private class Acc(var name: String, var nameAt: Long, val mins: ArrayList<Double> = ArrayList(), var lastAt: Long = 0L)

    /** Her [com.kuryelog.logic.orders.PickupRecord] ayrı örnek (varış + alış varsa, 0 ≤ fark ≤ [MAX_WAIT_MIN], alış son 90 günde). Ortalamaya göre değil anahtara göre gruplanır. */
    fun table(trips: List<TripRecord>, nowMs: Long): List<RestaurantWait> {
        val since = nowMs - MAX_AGE_DAYS * 86_400_000L
        val acc = LinkedHashMap<String, Acc>()
        for (t in trips) for (p in t.pickups) {
            val a = p.arrivedAt ?: continue
            val d = p.pickedAt ?: continue
            if (d < since || d > nowMs) continue
            val min = (d - a) / 60_000.0
            if (min < 0.0 || min > MAX_WAIT_MIN) continue
            val k = key(p.restaurant) ?: continue
            val x = acc.getOrPut(k) { Acc(p.restaurant!!.trim(), d) }
            x.mins += min
            if (d >= x.lastAt) x.lastAt = d
            if (d >= x.nameAt) { x.nameAt = d; x.name = p.restaurant!!.trim() }
        }
        return acc.map { (k, x) ->
            val s = x.mins.sorted()
            val n = s.size
            val med = if (n % 2 == 1) s[n / 2] else (s[n / 2 - 1] + s[n / 2]) / 2.0
            RestaurantWait(k, x.name, n, s.average(), med, x.lastAt, n >= MIN_SAMPLES && med >= SLOW_MEDIAN_MIN)
        }.sortedWith(compareByDescending<RestaurantWait> { it.medianMin }.thenBy { it.key })
    }

    /** Önce anahtar eşitliği; yoksa [OfferMatch.similar] (OCR titremesi), en çok örneklisi. Ad boşsa null. */
    fun lookup(name: String?, table: List<RestaurantWait>): RestaurantWait? {
        val k = key(name) ?: return null
        table.firstOrNull { it.key == k }?.let { return it }
        return table.filter { OfferMatch.similar(name, it.name) }.maxByOrNull { it.samples }
    }

    private fun fmt(min: Double): String = Math.round(min).toString()

    /** "Bu restoranda bekleme ort. 11 dk (6 sipariş)". */
    fun line(w: RestaurantWait, tl: (String, String) -> String): String {
        val m = fmt(w.avgMin)
        return tl("Bu restoranda bekleme ort. $m dk (${w.samples} sipariş)", "Bu restoranda gözləmə ort. $m dəq (${w.samples} sifariş)")
    }

    private fun row(w: RestaurantWait, tl: (String, String) -> String): Block.Line {
        val med = fmt(w.medianMin); val avg = fmt(w.avgMin)
        return Block.Line(tl("${w.name} · medyan $med dk · ort. $avg dk (${w.samples} sipariş)", "${w.name} · median $med dəq · ort. $avg dəq (${w.samples} sifariş)"))
    }

    /** "En çok bekleten" (10) ve "En hızlı" (5); yalnız [MIN_SAMPLES] örnekli restoranlar. Veri yoksa boş liste. */
    fun cards(trips: List<TripRecord>, nowMs: Long, tl: (String, String) -> String): List<Card> {
        val ok = table(trips, nowMs).filter { it.samples >= MIN_SAMPLES }
        if (ok.isEmpty()) return emptyList()
        val slowest = ok.take(SLOW_ROWS)
        val taken = slowest.map { it.key }.toSet()
        val fastest = ok.asReversed().filter { it.key !in taken }.take(FAST_ROWS)
        val out = ArrayList<Card>()
        val note = tl("Son $MAX_AGE_DAYS gün, en az $MIN_SAMPLES sipariş", "Son $MAX_AGE_DAYS gün, ən azı $MIN_SAMPLES sifariş")
        out += Card(listOf(Block.Heading(tl("En çok bekleten", "Ən çox gözlədən")), Block.Line(note, Style.MUTED)) + slowest.map { row(it, tl) })
        if (fastest.isNotEmpty())
            out += Card(listOf(Block.Heading(tl("En hızlı", "Ən sürətli")), Block.Line(note, Style.MUTED)) + fastest.map { row(it, tl) })
        return out
    }
}
