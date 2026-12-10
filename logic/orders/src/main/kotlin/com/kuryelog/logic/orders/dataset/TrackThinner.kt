package com.kuryelog.logic.orders.dataset

import com.kuryelog.logic.core.HomeShift

/**
 * S48-11: siparişler arası rota izinin seyreltilmesi (saf). Nokta = önceki noktadan en az [minGapMs] **ve** en az [minStepM] sonra; ilk nokta hep girer,
 * dururken nokta üretilmez. [maxPoints] dolunca her ikinci nokta atılır, iki eşik iki katına çıkar, [truncated] = true (satır ~10 KB'ı geçmesin).
 */
class TrackThinner(minGapMs: Long = 10_000, minStepM: Double = 25.0, private val maxPoints: Int = 360) {
    private var gapMs = minGapMs
    private var stepM = minStepM
    private val list = ArrayList<Triple<Double, Double, Long>>()

    /** `(lat, lon, atMs)` sırasıyla. */
    val points: List<Triple<Double, Double, Long>> get() = list.toList()
    var truncated: Boolean = false
        private set

    /** Nokta alındıysa true. */
    fun add(atMs: Long, lat: Double, lon: Double): Boolean {
        if (!lat.isFinite() || !lon.isFinite()) return false
        val last = list.lastOrNull()
        if (last != null && (atMs - last.third < gapMs || HomeShift.distM(last.first, last.second, lat, lon) < stepM)) return false
        list.add(Triple(lat, lon, atMs))
        if (list.size >= maxPoints) thin()
        return true
    }

    private fun thin() {
        val kept = list.filterIndexed { i, _ -> i % 2 == 0 }
        list.clear()
        list.addAll(kept)
        gapMs *= 2
        stepM *= 2
        truncated = true
    }

    /** Kalıcı durum (süreç ölümü sonrası iz korunur). */
    fun state(): Triple<Long, Double, Boolean> = Triple(gapMs, stepM, truncated)

    /** [state] ve [points] geri yüklenir. */
    fun restore(gapMs: Long, stepM: Double, truncated: Boolean, points: List<Triple<Double, Double, Long>>) {
        this.gapMs = gapMs
        this.stepM = stepM
        this.truncated = truncated
        list.clear()
        list.addAll(points.take(maxPoints - 1))
    }
}
