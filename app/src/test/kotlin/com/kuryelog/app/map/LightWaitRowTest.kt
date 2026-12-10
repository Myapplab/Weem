package com.kuryelog.app.map

import android.app.Application
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import com.kuryelog.app.WeemTheme
import com.kuryelog.logic.core.Lang
import com.kuryelog.logic.map.day.DayState
import com.kuryelog.logic.map.day.DayView
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** S48-7: ışık bekleme sayacı — ilk görünen değer 0:03, her vuruşta 1 sn artar, ışık yokken görünmez; katlı hapta da vardır. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w380dp-h844dp-port-xxhdpi")
class LightWaitRowTest {
    @get:Rule val compose = createComposeRule()

    private val since = 1_792_000_000_000L

    @Test
    fun metinIlkDegerUcSaniye() {
        assertEquals("0:03", lightWaitText(since, since + 3_000))
        assertEquals("0:03", lightWaitText(since, since + 2_400))
        assertEquals("1:05", lightWaitText(since, since + 65_000))
    }

    @Test
    fun sayacUcSaniyedenBaslarVeVurusIleIlerler() {
        var now = since + 3_000
        var tick: (() -> Unit)? = null
        val clock: LightClock = { t -> tick = t; { } }
        compose.setContent { WeemTheme(false) { LightWaitRow(since, Lang.TR, compact = false, nowProvider = { now }, clock = clock) } }
        compose.onNode(hasText("0:03"), useUnmergedTree = true).assertExists()
        compose.onNode(hasText("Trafik ışığında bekliyorsun")).assertExists()
        now += 2_000
        compose.runOnIdle { tick!!.invoke() }
        compose.onNode(hasText("0:05"), useUnmergedTree = true).assertExists()
        compose.onAllNodes(hasText("0:03"), useUnmergedTree = true).assertCountEquals(0)
    }

    @Test
    fun azericeMetin() {
        compose.setContent { WeemTheme(false) { LightWaitRow(since, Lang.AZ, compact = false, nowProvider = { since + 3_000 }, clock = { { } }) } }
        compose.onNode(hasText("İşıqforda gözləyirsən")).assertExists()
    }

    @Test
    fun katliHaptaSayacVar() {
        val day = DayView(DayState(), since)
        compose.setContent {
            WeemTheme(false) {
                MapShiftActions(day, false, Lang.TR, onHome = {}, onStats = {}, onEnd = {})
            }
        }
        compose.onNodeWithTag("shift-collapsed").assertExists()
        compose.onNodeWithTag("light-wait", useUnmergedTree = true).assertExists()
    }
}
