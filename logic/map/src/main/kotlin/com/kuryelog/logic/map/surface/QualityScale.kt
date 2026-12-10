package com.kuryelog.logic.map.surface

import com.kuryelog.logic.map.graph.RoadGraph
import com.kuryelog.logic.map.graph.WayFlag
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * S48-6 yol kalitesi: kenar (kavşaktan kavşağa) + yön başına 5 m hücre ızgarası. Hücreler kenarın çizim yönünde sayılır (iki yön de aynı ızgarayı
 * kullanır); son hücre kenar sonuna uzar. Şerit anahtarı `<OSM way>/<edgeFrom çapası>/<yön>` (`SurfaceKey.anchor`; graf indeksi değil).
 */
object QualityGrid {
    fun count(len: Double): Int = max(1, floor((len + QualityScale.CELL_M / 2) / QualityScale.CELL_M).toInt())
    fun start(i: Int): Double = i * QualityScale.CELL_M
    fun end(i: Int, len: Double): Double = if (i >= count(len) - 1) len else (i + 1) * QualityScale.CELL_M
    fun length(i: Int, len: Double): Double = end(i, len) - start(i)
    /** [from, to] (dahil) hücrelerinin metresi. */
    fun meters(from: Int, to: Int, len: Double): Double = end(to, len) - start(from)

    fun laneKey(way: Long, anchor: String, dir: Int): String = "$way/$anchor/$dir"

    /** `way/anchor/dir` → üçlü (bozuksa null). Çapa virgül içerir, eğik çizgi içermez. */
    fun parseLane(key: String): Triple<Long, String, Int>? {
        val p = key.split('/')
        if (p.size != 3) return null
        val way = p[0].toLongOrNull() ?: return null
        val dir = p[2].toIntOrNull()?.takeIf { it == 0 || it == 1 } ?: return null
        return Triple(way, p[1], dir)
    }

    /** Ölçülecek kenar: en az 20 m, yasak/kaldırım değil, yaya sınıfı değil. */
    fun measurable(g: RoadGraph, e: Int): Boolean =
        g.edgeLen[e] >= QualityScale.MIN_LANE_M && (g.flagsOf(e) and (WayFlag.RESTRICTED or WayFlag.SIDEWALK)) == 0 && !g.classOf(e).isFootClass
}

/** Bir hücrenin bir geçişteki ölçümü: RMS (m/s²), hız (km/s), en büyük darbe. [value] = hıza göre düzeltilmiş ham değer. */
class CellPass(val rms: Double, val kmh: Double, val peak: Double) {
    val value: Double get() = QualityScale.normalize(rms, kmh)
}

/** Kesinleşmiş kısım: [from]–[to] hücreleri (dahil), uzunluk ağırlıklı ham değer; [filled] = komşudan doldurulan hücre sayısı. */
class QualitySection(val from: Int, val to: Int, val value: Double, val rms: Double, val kmh: Double, val peak: Double, val filled: Int = 0) {
    fun meters(len: Double): Double = QualityGrid.meters(from, to, len)
    operator fun contains(cell: Int) = cell in from..to
}

/**
 * Hücre kararı, %15 birleştirme ve göreli ölçek (saf). Puan saklanmaz: ham değerden ve o anki en iyi/en kötü uçtan her seferinde hesaplanır.
 * Sabitler ilk tahmindir (cihazda denenmedi); `MAP.md` 18.5.
 */
object QualityScale {
    const val CELL_M = 5.0
    /** Hücrenin geçişte sayılması için örtüşen pencere payı. */
    const val COVER = 0.60
    const val PASSES = 3
    const val MERGE = 0.15
    const val REF_KMH = 20.0
    const val SPEED_EXP = 0.7
    const val CLAMP_MIN_KMH = 12.0
    const val CLAMP_MAX_KMH = 30.0
    const val PASS_MIN_KMH = 10.0
    const val PASS_MAX_KMH = 40.0
    const val MIN_LANE_M = 20.0
    const val LANE_COVER = 0.50
    const val MAX_TRIES = 10
    const val END_MIN_M = 20.0
    const val VALID_M = 1000.0
    const val VALID_SPREAD = 1.5
    const val HARD_SPREAD = 2.5
    const val AHEAD_S = 10.0
    const val AHEAD_MIN_M = 60.0
    const val AHEAD_MAX_M = 150.0
    const val HOLD_MS = 12_000L
    const val FIX_STALE_MS = 5_000L
    const val IDLE_MS = 30_000L

    /** ham = RMS ÷ (hız/20 km/s)^0,7; hız 12–30'a kırpılır. */
    fun normalize(rms: Double, kmh: Double): Double = rms / (kmh.coerceIn(CLAMP_MIN_KMH, CLAMP_MAX_KMH) / REF_KMH).pow(SPEED_EXP)

    /** Değere göre ortanca geçiş (tek kötü sürüş elenir). Çift sayıda geçişte üstteki (daha kötü) ortanca: güvenli taraf. */
    fun decide(passes: List<CellPass>): CellPass {
        require(passes.isNotEmpty())
        return passes.sortedBy { it.value }[passes.size / 2]
    }

    fun mergeable(a: Double, b: Double): Boolean = min(a, b) > 0 && abs(a - b) / min(a, b) < MERGE || a == b

    /** İki bitişik kısmı birleştirir: ham, RMS, hız uzunluk ağırlıklı; tepe en büyüğü. */
    fun merge(a: QualitySection, b: QualitySection, len: Double): QualitySection {
        val (l, r) = if (a.from <= b.from) a to b else b to a
        val ml = l.meters(len); val mr = r.meters(len); val m = ml + mr
        fun w(x: Double, y: Double) = if (m <= 0) (x + y) / 2 else (x * ml + y * mr) / m
        return QualitySection(l.from, r.to, w(l.value, r.value), w(l.rms, r.rms), w(l.kmh, r.kmh), max(l.peak, r.peak), l.filled + r.filled)
    }

    /**
     * Kesinleşen hücreyi tekil kısım olarak ekler, sonra bitişik komşularla (arada kesinleşmemiş hücre yok) fark < %15 ise birleştirir; birleşen
     * kısım öbür komşuyla yeniden denenir. İki komşu da uyarsa değeri daha yakın olan önce. [sections] [QualitySection.from] sırasında tutulur.
     */
    fun insert(sections: MutableList<QualitySection>, cell: Int, v: CellPass, len: Double) {
        if (sections.any { cell in it }) return
        val pos = sections.indexOfFirst { it.from > cell }.let { if (it < 0) sections.size else it }
        sections.add(pos, QualitySection(cell, cell, v.value, v.rms, v.kmh, v.peak))
        settle(sections, pos, len)
    }

    private fun settle(sections: MutableList<QualitySection>, start: Int, len: Double) {
        var pos = start
        while (true) {
            val cur = sections[pos]
            val left = sections.getOrNull(pos - 1)?.takeIf { it.to == cur.from - 1 && mergeable(it.value, cur.value) }
            val right = sections.getOrNull(pos + 1)?.takeIf { it.from == cur.to + 1 && mergeable(it.value, cur.value) }
            val useLeft = when {
                left != null && right != null -> abs(left.value - cur.value) <= abs(right.value - cur.value)
                left != null -> true
                right != null -> false
                else -> return
            }
            if (useLeft) {
                sections[pos - 1] = merge(left!!, cur, len); sections.removeAt(pos); pos -= 1
            } else {
                sections[pos] = merge(cur, right!!, len); sections.removeAt(pos + 1)
            }
        }
    }

    /** Bitişik ve %15 içindeki bütün kısım çiftlerini birleştirir (şerit kapanışında doldurmadan sonra). */
    fun mergeAll(sections: MutableList<QualitySection>, len: Double) {
        var i = 0
        while (i < sections.size - 1) {
            val a = sections[i]; val b = sections[i + 1]
            if (b.from == a.to + 1 && mergeable(a.value, b.value)) { sections[i] = merge(a, b, len); sections.removeAt(i + 1); if (i > 0) i-- } else i++
        }
    }

    /** Ölçeğin uçları; [meters] bütün kesinleşmiş metre. */
    class Ends(val best: Double, val worst: Double, val meters: Double) {
        val spread: Double get() = worst / best
        val valid: Boolean get() = meters >= VALID_M && spread >= VALID_SPREAD
        val hard: Boolean get() = valid && spread >= HARD_SPREAD

        /** 0 (en kötü) – 100 (en iyi), logaritmik; uç dışı kısa kısım kırpılır. */
        fun score(value: Double): Double {
            if (value <= 0) return 100.0
            return (100 * ln(worst / value) / ln(worst / best)).coerceIn(0.0, 100.0)
        }
    }

    /** Uçlar yalnız ≥ 20 m kısımlardan (tek çukur ölçeği sıkıştırmasın); eşit uç ya da uygun kısım yoksa null. */
    fun ends(sections: Iterable<Pair<QualitySection, Double>>): Ends? {
        var best = Double.POSITIVE_INFINITY; var worst = Double.NEGATIVE_INFINITY; var meters = 0.0
        for ((s, m) in sections) {
            meters += m
            if (m < END_MIN_M || s.value <= 0 || !s.value.isFinite()) continue
            best = min(best, s.value); worst = max(worst, s.value)
        }
        if (!best.isFinite() || !worst.isFinite() || worst <= best) return null
        return Ends(best, worst, meters)
    }
}
