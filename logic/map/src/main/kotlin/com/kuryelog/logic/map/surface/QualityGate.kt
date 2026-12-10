package com.kuryelog.logic.map.surface

import com.kuryelog.logic.map.graph.RoadGraph

/**
 * S48-6 ölçüm kapısı (pil): önündeki yol kesinleşmişse titreşim sensörleri ve 500 ms GPS kapanır. Saf; `SurfaceRuntime` saniyede bir sorar.
 * Bilinmeyen durumda (graf, eşleşme ya da taze fix yok; sıfır ofseti hazır değil) açık kalır: bugünkü davranış, güvenli taraf.
 * Bakılan yol `clamp(hız × 10 sn, 60, 150)` m: bulunulan şeritte konumdan ileri, sonra rota varsa rotanın sıradaki kenarı; rotasız yalnız aynı OSM yolu
 * ya da aynı (boş olmayan) adla süren tek çıkış (yan sokakların ölçülmemiş başları sensörü açık tutmasın). Son ihtiyaçtan 12 sn sonra kapanır.
 */
class QualityGate(private val book: QualityBook) {
    /**
     * [speed] m/s; [edge] nav eşleşmesinin kenarı, [forward] çizim yönünde mi; [fraction] kenar boyunca konum (0–1; yoksa şeridin tamamına bakılır);
     * [routeEdges] açık rotanın sürüş kenarları (yürüyüş hariç; yoksa null).
     */
    class Input(
        val nowMs: Long, val offsetReady: Boolean, val fixAgeMs: Long?, val speed: Double, val edge: Int?, val forward: Boolean,
        val fraction: Double?, val routeEdges: List<Int>?,
    )

    private var lastNeed = Long.MIN_VALUE / 2

    /** Bulunulan ölçülebilir şerit (deneme sayımı için); yoksa null. */
    var currentLane: String? = null
        private set

    /** Şerit anahtarı ve boyu (çağıranın [QualityBook.attempt]'i için). */
    var currentLaneLen: Double = 0.0
        private set
    var currentName: String = ""
        private set

    fun wanted(g: RoadGraph?, i: Input): Boolean {
        val edge = i.edge
        currentLane = null
        if (g == null || edge == null || edge !in 0 until g.edgeCount || i.fixAgeMs == null || i.fixAgeMs > QualityScale.FIX_STALE_MS || !i.offsetReady) {
            lastNeed = i.nowMs
            return true
        }
        if (QualityGrid.measurable(g, edge)) {
            currentLane = laneOf(g, edge, if (i.forward) 0 else 1); currentLaneLen = g.edgeLen[edge].toDouble(); currentName = g.nameOf(edge)
        }
        if (needAhead(g, i)) lastNeed = i.nowMs
        return i.nowMs - lastNeed < QualityScale.HOLD_MS
    }

    private fun laneOf(g: RoadGraph, e: Int, dir: Int): String {
        val n = g.edgeFrom[e]
        return QualityGrid.laneKey(g.osmIdOf(e), SurfaceKey.anchor(g.nodeLat[n], g.nodeLon[n]), dir)
    }

    private fun needAhead(g: RoadGraph, i: Input): Boolean {
        var left = (i.speed * QualityScale.AHEAD_S).coerceIn(QualityScale.AHEAD_MIN_M, QualityScale.AHEAD_MAX_M)
        var e = i.edge!!
        var dir = if (i.forward) 0 else 1
        var fraction = i.fraction
        val route = i.routeEdges
        var routeIdx = route?.indexOf(e) ?: -1
        val seen = HashSet<Int>()
        while (left > 0 && seen.add(e)) {
            val len = g.edgeLen[e].toDouble()
            // Çizim yönünde metre: ileri giderken konumdan sona, geri giderken baştan konuma.
            val (a, b) = if (fraction == null) 0.0 to len else {
                val p = fraction.coerceIn(0.0, 1.0) * len
                if (dir == 0) p to minOf(len, p + left) else maxOf(0.0, p - left) to p
            }
            if (QualityGrid.measurable(g, e) && book.needs(laneOf(g, e, dir), len, a, b)) return true
            left -= (b - a)
            if (left <= 0) break
            val exit = if (dir == 0) g.edgeTo[e] else g.edgeFrom[e]
            val next: Int = if (route != null && routeIdx >= 0) {
                routeIdx++
                route.getOrNull(routeIdx) ?: return false
            } else continuation(g, e, exit) ?: return false
            if (next !in 0 until g.edgeCount) return false
            dir = if (g.edgeFrom[next] == exit) 0 else if (g.edgeTo[next] == exit) 1 else return false
            e = next
            fraction = if (dir == 0) 0.0 else 1.0
        }
        return false
    }

    /** Rotasız: aynı OSM yolu ya da aynı (boş olmayan) adla süren tek çıkış kenarı; yoksa ya da birden çoksa null. */
    private fun continuation(g: RoadGraph, e: Int, node: Int): Int? {
        val way = g.osmIdOf(e); val name = g.nameOf(e)
        var found: Int? = null
        for (k in g.adjStart[node] until g.adjStart[node + 1]) {
            val c = g.adjEdge[k]
            if (c == e) continue
            if (g.osmIdOf(c) != way && (name.isEmpty() || g.nameOf(c) != name)) continue
            if (found != null && found != c) return null
            found = c
        }
        return found
    }
}
