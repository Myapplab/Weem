package com.kuryelog.logic.core

import org.junit.Assert.*
import org.junit.Test

/** S47 A2: süreçteki tek ortak saat ([SharedTicker]); Android `Ticker` yalnız saniyede bir [SharedTicker.beat] çağırır. */
class SharedTickerTest {
    private val errors = mutableListOf<Pair<String, Throwable>>()
    private var registered = 0
    private val ticker = SharedTicker(onRegister = { registered++ }, onError = { n, e -> errors += n to e })
    private val inline: (() -> Unit) -> Unit = { it() }

    @Test fun everyTicksFiresOnlyOnItsBeat() {
        var a = 0
        var b = 0
        ticker.register("a", run = inline) { a++ }
        ticker.register("b", everyTicks = 3, run = inline) { b++ }
        repeat(7) { ticker.beat() }
        assertEquals(7, a)
        assertEquals(2, b)
    }

    @Test fun inactiveSubscriberIsSkippedAndItsCounterWaits() {
        var on = false
        var n = 0
        ticker.register("x", everyTicks = 2, active = { on }, run = inline) { n++ }
        repeat(5) { ticker.beat() }
        assertEquals(0, n)
        on = true
        ticker.beat()
        assertEquals(0, n)
        ticker.beat()
        assertEquals(1, n)
    }

    @Test fun beatIsFalseWhenNoSubscriberIsActive() {
        assertFalse(ticker.beat())
        assertFalse(ticker.anyActive)
        var on = false
        ticker.register("x", active = { on }, run = inline) {}
        assertFalse(ticker.beat())
        assertFalse(ticker.anyActive)
        on = true
        assertTrue(ticker.anyActive)
        assertTrue(ticker.beat())
    }

    @Test fun fireNowRunsOnceAtRegistrationThenOnBeats() {
        var n = 0
        ticker.register("now", fireNow = true, run = inline) { n++ }
        assertEquals(1, n)
        assertEquals(1, registered)
        ticker.beat()
        assertEquals(2, n)
        var m = 0
        ticker.register("later", run = inline) { m++ }
        assertEquals(0, m)
    }

    @Test fun busySubscriberIsNotStartedAgain() {
        val pending = mutableListOf<() -> Unit>()
        var n = 0
        ticker.register("slow", run = { pending += it }) { n++ }
        ticker.beat()
        ticker.beat()
        ticker.beat()
        assertEquals(1, pending.size)
        pending.removeAt(0)()
        assertEquals(1, n)
        ticker.beat()
        assertEquals(1, pending.size)
        pending.removeAt(0)()
        assertEquals(2, n)
    }

    @Test fun cancelInsideABeatStopsTheLaterSubscriber() {
        var second = 0
        lateinit var h2: SharedTicker.Handle
        ticker.register("first", run = inline) { h2.cancel() }
        h2 = ticker.register("second", run = inline) { second++ }
        ticker.beat()
        ticker.beat()
        assertEquals(0, second)
        assertEquals(1, ticker.size)
    }

    @Test fun cancelBeforeDispatchedWorkRunsSkipsIt() {
        val pending = mutableListOf<() -> Unit>()
        var n = 0
        val h = ticker.register("q", run = { pending += it }) { n++ }
        ticker.beat()
        h.cancel()
        pending.single()()
        assertEquals(0, n)
    }

    @Test fun oneFailingSubscriberDoesNotStopTheOthers() {
        var after = 0
        ticker.register("bad", run = inline) { throw IllegalStateException("x") }
        ticker.register("badActive", active = { throw IllegalArgumentException("y") }, run = inline) {}
        ticker.register("good", run = inline) { after++ }
        ticker.beat()
        ticker.beat()
        assertEquals(2, after)
        assertEquals(listOf("bad", "badActive", "bad", "badActive"), errors.map { it.first })
    }

    @Test fun failedSubscriberIsNotLeftBusy() {
        var n = 0
        ticker.register("flaky", run = inline) {
            n++
            if (n == 1) throw IllegalStateException("once")
        }
        ticker.beat()
        ticker.beat()
        assertEquals(2, n)
    }

    @Test fun sameBeatRunsInRegistrationOrder() {
        val order = mutableListOf<String>()
        for (name in listOf("nav", "roads", "reminder", "ridelog")) ticker.register(name, run = inline) { order += name }
        ticker.beat()
        assertEquals(listOf("nav", "roads", "reminder", "ridelog"), order)
    }
}
