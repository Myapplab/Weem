package com.kuryelog.logic.orders

/**
 * S48-5: adım zamanlarından (Android `TYPE_STEP_DETECTOR` olay saati, duvar saatine çevrilmiş) "yürüyor" ve yürüyüşün başlangıcı.
 * Kural: son [WINDOW_MS] içinde en az [MIN_STEPS] adım, ardışık aralıklar [MIN_GAP_MS]–[MAX_GAP_MS] (düzensiz ya da çok sık titreşim yürüyüş sayılmaz);
 * [RESET_MS] adımsız kalınca sıfırlanır. Başlangıç = o yürüyüşün ilk adımı (varış saati bu). Saf, bellekte.
 */
class WalkDetector {
    private val run = ArrayList<Long>()

    /** Bir adım [atMs]'de. Sıra dışı (eski) adım yok sayılır. */
    fun step(atMs: Long) {
        val last = run.lastOrNull()
        if (last != null) {
            if (atMs <= last) return
            val gap = atMs - last
            if (gap > RESET_MS || gap !in MIN_GAP_MS..MAX_GAP_MS) run.clear()
        }
        run.add(atMs)
        if (run.size > MAX_KEPT) run.removeAt(0)
    }

    /** [now]'da yürüyorsa yürüyüşün ilk adımının saati, değilse null. */
    fun walkingSince(now: Long): Long? {
        val last = run.lastOrNull() ?: return null
        if (now - last > RESET_MS) return null
        if (run.count { now - it <= WINDOW_MS } < MIN_STEPS) return null
        return run.first()
    }

    fun clear() = run.clear()

    companion object {
        const val WINDOW_MS = 8_000L
        const val MIN_STEPS = 6
        const val MIN_GAP_MS = 300L
        const val MAX_GAP_MS = 1_200L
        const val RESET_MS = 3_000L
        private const val MAX_KEPT = 64
    }
}
