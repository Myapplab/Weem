package com.kuryelog.logic.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** S48-9C (B1): the frame's node boxes reach the order side as text + box + tappable only. */
class ScreenNodeTest {
    @Test fun nodeKeepsTextBoxAndTappableOnly() {
        val n = ScreenNode.of(CaptureRows.Node("Notes", "", "com.wolt:id/x", "android.widget.TextView", "10 20 110 80", true))!!
        assertEquals(ScreenNode("Notes", 10, 20, 110, 80, true), n)
        assertEquals(60, n.centerX); assertEquals(50, n.centerY); assertEquals(100, n.width); assertEquals(60, n.height)
    }

    @Test fun descriptionStandsInForAMissingText() {
        assertEquals("Customer", ScreenNode.of(CaptureRows.Node("", "Customer", "", "", "0 0 5 5", false))!!.text)
    }

    @Test fun unreadableBoxIsDropped() {
        assertNull(ScreenNode.of(CaptureRows.Node("Notes", "", "", "", "", true)))
        assertNull(ScreenNode.of(CaptureRows.Node("Notes", "", "", "", "1 2 3", true)))
    }
}
