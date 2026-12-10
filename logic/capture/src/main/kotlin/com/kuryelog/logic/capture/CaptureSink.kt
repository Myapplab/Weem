package com.kuryelog.logic.capture

/**
 * What `:capture` hands to the order side (CAPTURE.md 7.1): `:orders` implements it, `:app` binds it at start-up
 * ([Capture.sink]). Calls come in today's order on the main thread; `:capture` checked recording permission already.
 */
interface CaptureSink {
    /** `OrderTracker.onScreen`: every parsed frame, written to `screens.jsonl` or not. [nodes] (S48-9C B1): the accessibility frame's
     *  visible text nodes with their screen boxes (empty for OCR frames); memory only, never sent anywhere. */
    fun onScreen(pkg: String, texts: List<String>, actions: List<String>, at: Long, source: String,
                 spinner: Boolean, checked: Boolean?, parsed: CourierObservation, nodes: List<ScreenNode> = emptyList())
    /** `OrderTracker.onClick`: one distinct label of a tapped view. */
    fun onClick(pkg: String, label: String, at: Long)
    /** `OrderTracker.notification`: a courier app notification (accessibility event or listener). */
    fun onNotification(pkg: String, text: String, at: Long)
    /** `OrderTracker.navigation`: a navigation app's notification lines (R16); memory only. */
    fun onNavigation(lines: List<String>, at: Long)
    /** `OrderTracker.awaitingPhone`: the dialer is read only while this is true. */
    fun awaitingPhone(now: Long): Boolean
    /** `OrderTracker.dialerPhone`: the dialer's texts; nothing of them is written. */
    fun onDialer(texts: List<String>, at: Long)

    /** Not bound yet: screen reading records its rows and does no order work. */
    object NONE : CaptureSink {
        override fun onScreen(pkg: String, texts: List<String>, actions: List<String>, at: Long, source: String,
                              spinner: Boolean, checked: Boolean?, parsed: CourierObservation, nodes: List<ScreenNode>) = Unit
        override fun onClick(pkg: String, label: String, at: Long) = Unit
        override fun onNotification(pkg: String, text: String, at: Long) = Unit
        override fun onNavigation(lines: List<String>, at: Long) = Unit
        override fun awaitingPhone(now: Long) = false
        override fun onDialer(texts: List<String>, at: Long) = Unit
    }
}

/**
 * S48-9C (B1): one visible node of a courier app frame as the order side needs it: its text (or description when it has no text),
 * its box on the screen in pixels and whether it (or a parent) is tappable. No view id or class; nothing of it is logged or sent.
 */
data class ScreenNode(val text: String, val left: Int, val top: Int, val right: Int, val bottom: Int, val clickable: Boolean) {
    val width get() = right - left
    val height get() = bottom - top
    val centerX get() = (left + right) / 2
    val centerY get() = (top + bottom) / 2

    companion object {
        /** From a `screens.jsonl` node ([CaptureRows.Node]; bounds as `Rect.flattenToString`, "l t r b"); null when the box is unreadable. */
        fun of(n: CaptureRows.Node): ScreenNode? {
            val b = n.bounds.trim().split(Regex("\\s+")).mapNotNull { it.toIntOrNull() }
            if (b.size != 4) return null
            return ScreenNode(n.text.ifBlank { n.desc }, b[0], b[1], b[2], b[3], n.actionable)
        }
    }
}

/** The binding `:app` writes once at start-up (`WeemApplication`). */
object Capture {
    @Volatile var sink: CaptureSink = CaptureSink.NONE
}
