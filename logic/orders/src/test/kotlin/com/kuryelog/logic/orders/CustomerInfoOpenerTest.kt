package com.kuryelog.logic.orders

import com.kuryelog.logic.capture.CourierParser
import com.kuryelog.logic.capture.ScreenNode
import com.kuryelog.logic.orders.CustomerInfoOpener.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** S48-9C (S48d): Wolt'u öne getirip müşteri bilgisini gösterme kuralı. */
class CustomerInfoOpenerTest {
    private val notes = ScreenNode("Notes", 40, 900, 400, 980, true)
    private val slider = ScreenNode("Slide to confirm", 0, 2100, 1080, 2250, true)
    /** [Frame.of] ile aynı kural (gözlemsiz: teslim denetimi ve teklif yalnız düğümlerden). */
    private fun frame(at: Long, vararg n: ScreenNode) =
        CustomerInfoOpener.Frame.of(com.kuryelog.logic.capture.CourierParser.parse("com.wolt.courierapp", emptyList(), emptyList(), at, "accessibility"), n.toList(), at)

    private fun input(
        remainingM: Double? = 400.0, speed: Double? = 0.0, light: Boolean = false, weemFront: Boolean = true,
        frame: CustomerInfoOpener.Frame? = null, touch: Boolean = true, enabled: Boolean = true, key: String? = "t1:c1",
        returnToWeem: Boolean = true, singlePhone: Boolean = true,
    ) = CustomerInfoOpener.Input(enabled, returnToWeem, singlePhone, key, remainingM, light, speed, weemFront, frame, touch, 1080, 2400)

    /** Dururken 2 sn sonra Wolt öne gelir (t = 2000). */
    private fun brought(o: CustomerInfoOpener, i: CustomerInfoOpener.Input = input()): Long {
        assertEquals(Kind.NONE, o.step(0, i).kind)
        assertEquals(Kind.BRING_WOLT, o.step(2_000, i).kind)
        return 2_000
    }

    @Test fun settingOffDoesNothing() {
        val o = CustomerInfoOpener()
        for (t in 0..10_000L step 1_000) assertEquals(Kind.NONE, o.step(t, input(enabled = false)).kind)
    }

    @Test fun nothingWhileMovingAndBringsWoltOnceStillForTwoSeconds() {
        val o = CustomerInfoOpener()
        for (t in 0..10_000L step 1_000) assertEquals(Kind.NONE, o.step(t, input(speed = 20.0)).kind)
        assertEquals(Kind.NONE, o.step(11_000, input(speed = 1.0)).kind)
        assertEquals(Kind.NONE, o.step(12_000, input(speed = 1.0)).kind)
        assertEquals(Kind.BRING_WOLT, o.step(13_000, input(speed = 1.0)).kind)
    }

    @Test fun atALightBringsWoltAtOnce() {
        val a = CustomerInfoOpener().step(0, input(speed = 0.0, light = true))
        assertEquals(Kind.BRING_WOLT, a.kind)
        assertEquals("light", a.reason)
    }

    @Test fun nothingBeyond500Metres() {
        val o = CustomerInfoOpener()
        for (t in 0..10_000L step 1_000) assertEquals(Kind.NONE, o.step(t, input(remainingM = 501.0, light = true)).kind)
        for (t in 0..10_000L step 1_000) assertEquals(Kind.NONE, o.step(t, input(remainingM = null, light = true)).kind)
    }

    @Test fun nothingOnTwoPhonesOrWhenAnotherAppIsInFront() {
        val o = CustomerInfoOpener()
        assertEquals(Kind.NONE, o.step(0, input(light = true, singlePhone = false)).kind)
        assertEquals(Kind.NONE, o.step(1_000, input(light = true, weemFront = false)).kind)
        // Deneme harcanmadı: WEEM öne gelince yine olur.
        assertEquals(Kind.BRING_WOLT, o.step(2_000, input(light = true)).kind)
    }

    @Test fun tapsTheRecognisedCustomerNodeOnce() {
        val o = CustomerInfoOpener()
        val t = brought(o)
        assertEquals(Kind.NONE, o.step(t + 500, input(weemFront = false)).kind)
        val f = frame(t + 600, ScreenNode("Ahmet", 40, 500, 400, 560, false), notes)
        val a = o.step(t + 1_000, input(weemFront = false, frame = f))
        assertEquals(Kind.TAP, a.kind)
        assertEquals(notes, a.node)
        assertEquals("notes", a.label)
        for (k in 2..20) assertEquals(Kind.NONE, o.step(t + k * 1_000L, input(weemFront = false, frame = frame(t + k * 1_000L, notes))).kind)
    }

    @Test fun neverTouchesWhileTheDeliverSliderIsOnScreen() {
        val o = CustomerInfoOpener()
        val t = brought(o)
        val a = o.step(t + 1_000, input(weemFront = false, frame = frame(t + 500, notes, slider)))
        assertEquals(Kind.DONE, a.kind)
        assertEquals("decision_control", a.reason)
        val o2 = CustomerInfoOpener()
        val t2 = brought(o2)
        assertEquals("decision_control", o2.step(t2 + 1_000, input(weemFront = false, frame = frame(t2 + 500, notes, ScreenNode("Delivered", 0, 2100, 1080, 2250, true)))).reason)
        for (k in 2..10) assertTrue(o.step(t + k * 1_000L, input(weemFront = false, frame = frame(t + k * 1_000L, notes))).kind !in setOf(Kind.TAP, Kind.SCROLL_UP))
    }

    @Test fun neverTouchesAnOfferOrAcceptButton() {
        val o = CustomerInfoOpener()
        val t = brought(o)
        val a = o.step(t + 1_000, input(weemFront = false, frame = frame(t + 500, notes, ScreenNode("Accept", 0, 2000, 1080, 2200, true))))
        assertEquals(Kind.DONE, a.kind)
    }

    @Test fun doesNotTapUnrecognisedNodesAndScrollsUpOnceInstead() {
        val o = CustomerInfoOpener()
        val t = brought(o)
        val f = frame(t + 500, ScreenNode("Ahmet Q.", 40, 500, 400, 560, true), ScreenNode("Call", 800, 500, 1000, 560, true))
        val a = o.step(t + 1_000, input(weemFront = false, frame = f))
        assertEquals(Kind.SCROLL_UP, a.kind)
        val s = a.swipe!!
        assertEquals(540, s.fromX); assertTrue(s.fromY > s.toY)
        assertEquals(null, a.node)
        for (k in 2..10) assertEquals(Kind.NONE, o.step(t + k * 1_000L, input(weemFront = false, frame = f.copy(at = t + k * 1_000L))).kind)
    }

    @Test fun noScrollWhenAControlLiesUnderThePath() {
        val o = CustomerInfoOpener()
        val t = brought(o)
        val f = frame(t + 500, ScreenNode("I have arrived", 0, 1100, 1080, 1250, true))
        val a = o.step(t + 1_000, input(weemFront = false, frame = f))
        assertEquals(Kind.DONE, a.kind)
        assertEquals("control_under_swipe", a.reason)
    }

    @Test fun noTapWhenAControlTouchesTheTarget() {
        val o = CustomerInfoOpener()
        val t = brought(o)
        val f = frame(t + 500, notes, ScreenNode("Call", 405, 900, 600, 980, true))
        assertEquals("control_near_target", o.step(t + 1_000, input(weemFront = false, frame = f)).reason)
    }

    @Test fun smallOrUntappableNodesAreNotTargets() {
        assertEquals(null, CustomerInfoOpener.target(listOf(ScreenNode("Notes", 0, 0, 10, 10, true))))
        assertEquals(null, CustomerInfoOpener.target(listOf(ScreenNode("Notes", 0, 0, 300, 80, false))))
        assertEquals(null, CustomerInfoOpener.target(listOf(ScreenNode("Notes from the restaurant", 0, 0, 300, 80, true))))
        assertNotNull(CustomerInfoOpener.target(listOf(ScreenNode("NOTES", 0, 0, 300, 80, true))))
    }

    @Test fun alreadyVisibleInfoNeedsNoGesture() {
        val o = CustomerInfoOpener()
        val t = brought(o)
        val a = o.step(t + 1_000, input(weemFront = false, frame = frame(t + 500, ScreenNode("Address details", 40, 900, 400, 980, false))))
        assertEquals("already_visible", a.reason)
    }

    @Test fun withoutTheTouchServiceOnlyWoltIsBroughtForward() {
        val o = CustomerInfoOpener()
        val t = brought(o, input(touch = false))
        val a = o.step(t + 1_000, input(weemFront = false, touch = false, frame = frame(t + 500, notes)))
        assertEquals(Kind.DONE, a.kind)
        assertEquals("no_touch_service", a.reason)
    }

    @Test fun staleFrameFromBeforeTheSwitchIsNotUsed() {
        val o = CustomerInfoOpener()
        val t = brought(o)
        assertEquals(Kind.NONE, o.step(t + 1_000, input(weemFront = false, frame = frame(t - 100, notes))).kind)
        assertEquals("no_wolt_frame", o.step(t + CustomerInfoOpener.WAIT_FRAME_MS + 1, input(weemFront = false, frame = frame(t - 100, notes))).reason)
    }

    @Test fun oneAttemptPerDeliveryAndANewOneForTheNextCustomer() {
        val o = CustomerInfoOpener()
        val t = brought(o)
        o.step(t + 1_000, input(weemFront = false, frame = frame(t + 500, notes)))
        // Kurye WEEM'e döndü, yine duruyor: ikinci deneme yok.
        for (k in 2..20) assertEquals(Kind.NONE, o.step(t + k * 1_000L, input(light = true)).kind)
        // Sonraki müşteri.
        assertEquals(Kind.BRING_WOLT, o.step(t + 30_000, input(light = true, key = "t1:c2")).kind)
    }

    @Test fun movingBringsWeemBackOnce() {
        val o = CustomerInfoOpener()
        val t = brought(o)
        o.step(t + 1_000, input(weemFront = false, frame = frame(t + 500, notes)))
        assertEquals(Kind.NONE, o.step(t + 2_000, input(weemFront = false, speed = 6.0)).kind)
        val a = o.step(t + 3_000, input(weemFront = false, speed = 15.0))
        assertEquals(Kind.RETURN_WEEM, a.kind)
        assertEquals(Kind.NONE, o.step(t + 4_000, input(weemFront = false, speed = 15.0)).kind)
    }

    @Test fun movingBeforeTheGestureReturnsWithoutTouching() {
        val o = CustomerInfoOpener()
        val t = brought(o)
        val a = o.step(t + 1_000, input(weemFront = false, speed = 12.0, frame = frame(t + 500, notes)))
        assertEquals(Kind.RETURN_WEEM, a.kind)
        assertEquals(Kind.NONE, o.step(t + 2_000, input(weemFront = false, speed = 0.0, light = true, frame = frame(t + 1_500, notes))).kind)
    }

    @Test fun returnSettingOffKeepsWolt() {
        val o = CustomerInfoOpener()
        val t = brought(o, input(returnToWeem = false))
        o.step(t + 1_000, input(weemFront = false, returnToWeem = false, frame = frame(t + 500, notes)))
        assertEquals(Kind.NONE, o.step(t + 2_000, input(weemFront = false, returnToWeem = false, speed = 20.0)).kind)
    }

    /** Kurye Wolt'u kendisi açmışsa (WEEM önde değil) kural karışmaz: dokunuş yok, deneme harcanmaz. */
    @Test fun woltOpenedByTheCourierIsLeftAlone() {
        val o = CustomerInfoOpener()
        for (t in 0..10_000L step 1_000) assertEquals(Kind.NONE, o.step(t, input(weemFront = false, light = true, frame = frame(t, notes))).kind)
        assertEquals(Kind.BRING_WOLT, o.step(11_000, input(light = true)).kind)
    }

    @Test fun unknownSpeedIsNeitherStillNorMoving() {
        val o = CustomerInfoOpener()
        for (t in 0..10_000L step 1_000) assertEquals(Kind.NONE, o.step(t, input(speed = null)).kind)
    }

    @Test fun controlsAndSwipePath() {
        assertTrue(CustomerInfoOpener.isControl("Slide to confirm"))
        assertTrue(CustomerInfoOpener.isControl("Delivered"))
        assertTrue(CustomerInfoOpener.isControl("Call"))
        assertFalse(CustomerInfoOpener.isControl("Notes"))
        assertEquals(null, CustomerInfoOpener.swipe(0, 2400))
    }
}
