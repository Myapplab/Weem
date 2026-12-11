package com.kuryelog.logic.orders

import org.junit.Assert.assertEquals
import org.junit.Test

class PocketCashReminderTest {
    private val s = 1_000_000L
    @Test fun waitsUntilTenMinutes() = assertEquals(PocketCashReminder.Action.WAIT, PocketCashReminder.decide(s, s + 599_999, false, false, true))
    @Test fun remindsAtTenMinutes() = assertEquals(PocketCashReminder.Action.REMIND, PocketCashReminder.decide(s, s + 600_000, false, false, true))
    @Test fun onlyOnce() = assertEquals(PocketCashReminder.Action.CANCEL, PocketCashReminder.decide(s, s + 700_000, false, true, true))
    @Test fun answeredCancels() = assertEquals(PocketCashReminder.Action.CANCEL, PocketCashReminder.decide(s, s + 700_000, true, false, true))
    @Test fun shiftEndCancels() = assertEquals(PocketCashReminder.Action.CANCEL, PocketCashReminder.decide(s, s + 700_000, false, false, false))
}
