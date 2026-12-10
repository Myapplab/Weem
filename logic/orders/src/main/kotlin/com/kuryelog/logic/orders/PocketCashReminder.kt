package com.kuryelog.logic.orders

/** S48-14: one reminder 10 minutes after the shift start when the pocket-cash question is still unanswered. Pure decision. */
object PocketCashReminder {
    const val DELAY_MS = 10 * 60_000L
    enum class Action { WAIT, REMIND, CANCEL }

    fun decide(shiftStartMs: Long, nowMs: Long, answered: Boolean, reminded: Boolean, shiftActive: Boolean): Action = when {
        !shiftActive || answered || reminded -> Action.CANCEL
        nowMs - shiftStartMs >= DELAY_MS -> Action.REMIND
        else -> Action.WAIT
    }
}
