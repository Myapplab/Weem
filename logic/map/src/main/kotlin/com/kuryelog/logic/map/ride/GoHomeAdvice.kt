package com.kuryelog.logic.map.ride

/**
 * S48-16 "eve dön?" uyarısı, harici batarya bitince (saf; WEEM_PLANI 8 S48b): harici paket bitti ([EXT_EMPTY_PCT] ve altı, ya da artık okunmuyor ama bu
 * vardiyada son okunan [EXT_LOST_PCT] ve altı) **ve** ana batarya [Input.mainPct] ve altı **ve** ev [NEAR_HOME_M]'den uzak → siparişte değilse [Advice.ASK_NOW],
 * siparişteyse [Advice.WAIT_ORDER] (teslimden sonra sorulur). Harici paket hiç görülmediyse susar. X sonrası en az [SNOOZE_MS] **ve** ana [SNOOZE_DROP_PCT]
 * puan düşmeden yeniden sorulmaz; Kabul sonrası gün bitene ya da yeni paket (harici > [NEW_PACK_PCT]) görülene kadar sorulmaz.
 */
class GoHomeAdvice {
    data class Input(
        val nowMs: Long, val intPct: Double?, val extPct: Double?, val extLastSeenPct: Double?, val hasOrder: Boolean, val dayActive: Boolean,
        val homeM: Double?, val homeReturning: Boolean, val enabled: Boolean, val mainPct: Double,
    )

    enum class Advice { NONE, ASK_NOW, WAIT_ORDER }

    private var dismissedAt: Long? = null
    private var dismissedPct: Double? = null
    private var accepted = false

    fun evaluate(i: Input): Advice {
        if (!i.dayActive || (i.extPct != null && i.extPct > NEW_PACK_PCT)) reset()
        if (!i.enabled || !i.dayActive || i.homeReturning || accepted) return Advice.NONE
        val home = i.homeM ?: return Advice.NONE
        val main = i.intPct ?: return Advice.NONE
        if (home <= NEAR_HOME_M || main > i.mainPct) return Advice.NONE
        val extEmpty = (i.extPct != null && i.extPct <= EXT_EMPTY_PCT) || (i.extPct == null && i.extLastSeenPct != null && i.extLastSeenPct <= EXT_LOST_PCT)
        if (!extEmpty) return Advice.NONE
        val at = dismissedAt
        if (at != null) {
            val dropped = dismissedPct?.let { main <= it - SNOOZE_DROP_PCT } ?: true
            if (i.nowMs - at < SNOOZE_MS || !dropped) return Advice.NONE
        }
        return if (i.hasOrder) Advice.WAIT_ORDER else Advice.ASK_NOW
    }

    /** X: [intPct] o anki ana batarya yüzdesi. */
    fun dismissed(nowMs: Long, intPct: Double?) {
        dismissedAt = nowMs
        dismissedPct = intPct
    }

    /** "Eve git" (Kabul). */
    fun accepted() { accepted = true }

    /** Gün sonu ya da yeni harici paket. */
    fun reset() {
        dismissedAt = null
        dismissedPct = null
        accepted = false
    }

    companion object {
        const val EXT_EMPTY_PCT = 5.0
        const val EXT_LOST_PCT = 10.0
        const val NEAR_HOME_M = 500.0
        const val SNOOZE_MS = 900_000L
        const val SNOOZE_DROP_PCT = 5.0
        /** Bunun üstünde harici yüzde görülürse paket değişmiştir: sessizlik sıfırlanır. */
        const val NEW_PACK_PCT = 20.0
    }
}
