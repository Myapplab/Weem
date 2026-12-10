package com.kuryelog.app.map

import android.app.Application
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.kuryelog.app.WeemTheme
import com.kuryelog.logic.core.Lang
import com.kuryelog.logic.map.surface.QualitySection
import com.kuryelog.logic.map.surface.SurfaceSummary
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A10.4b: Yol puanları paneli ve Yollarım'a bağlantısı (YolGo `road_score_ui_test` "quality tab is a plain street list…" ve "road quality shows a reference
 * score…" sınamaları; veri `SurfaceData` ile doğrudan). Cihazda denenmedi: sensör, servis ve yüzen panel.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class SurfaceScreensTest {
    @get:Rule val compose = createComposeRule()

    /** S48-6 kısım özeti: göreli puan (0–100) ve güven (geçerli ölçek 1, değilse 0). */
    private fun piece(way: Long, index: Int, score: Double, confidence: Double = 1.0, length: Double = 50.0, direction: Int = 0) =
        SurfaceSummary("$way/40.000000,49.000000/$direction/$index", way, direction, index, "g3-default", score, confidence, length * 3, 0.0, 3, 0, .4, 0.0, 0, 2.0, 40.0, 49.0,
            segmentLength = length, segmentGridM = 5.0, speed = 5.0)

    // Bilerek değişti (S48-6): puan Y14 kalibrasyon referansından değil, göreli ölçekten (1 + puan × 0,09). "Yol #4" geçersiz ölçekte (güven 0).
    private val data = SurfaceData(
        listOf(1L to 40.0, 2L to 10.0, 3L to 90.0).flatMap { (way, score) -> (0 until 4).map { piece(way, it * 10, score) } } + piece(123, 0, 50.0, confidence = 0.0),
        mapOf(1L to "Yol #1", 2L to "Yol #2", 3L to "Yol #3"),
    )

    @Test fun streetListIsWorstFirstTooFewLast() {
        val rows = streetRows(data, Lang.TR)
        assertEquals(listOf("Yol #2" to "1,9", "Yol #1" to "4,6", "Yol #3" to "9,1", "isimsiz yol" to "ölçüm az"), rows.map { it.title to it.score })
        assertEquals("4 parça · 200 m", rows.first().subtitle)
    }

    @Test fun sectionRowsShowRangeDirectionScoreAndNeighbourFill() {
        val pieces = listOf(piece(1, 6, 50.0, length = 15.0, direction = 1), piece(1, 0, 100.0, length = 30.0), piece(1, 9, 0.0, confidence = 0.0, length = 5.0))
        val sections = mapOf(pieces[1].key to QualitySection(0, 5, .3, .3, 18.0, 1.5, filled = 2))
        val rows = sectionRows(pieces, sections, Lang.TR)
        assertEquals(listOf("0–30 m · → · 10,0", "45–50 m · → · —", "30–45 m · ← · 5,5"), rows.map { it.title })
        assertEquals("RMS 0.300 m/s² · 18 km/sa · darbe 1.5 m/s² · komşudan 2", rows.first().subtitle)
    }

    @Test fun panelShowsScaleLineInBothStates() {
        compose.setContent { WeemTheme(false) { SurfaceQualityPanel(Lang.TR, "Yol ölçülüyor", emptyList(), false, {}, { _, _ -> }, {}, scale = "Ölçek oluşuyor: 640 / 1000 m") } }
        compose.onNodeWithTag("surface-scale").assertExists()
        compose.onNodeWithText("Ölçek oluşuyor: 640 / 1000 m").assertExists()
    }

    @Test fun panelShowsValidScaleLine() {
        compose.setContent { WeemTheme(false) { SurfaceQualityPanel(Lang.TR, "Yol ölçülüyor", emptyList(), false, {}, { _, _ -> }, {}, scale = "En iyi: Nizami · En kötü: Füzuli · 1.2 km kesinleşti") } }
        compose.onNodeWithText("En iyi: Nizami · En kötü: Füzuli · 1.2 km kesinleşti").assertExists()
    }

    @Test fun panelShowsIntroStateRowsAndForwardsTaps() {
        val rows = streetRows(data, Lang.TR)
        val taps = ArrayList<String>()
        var layer = false
        compose.setContent {
            WeemTheme(false) { SurfaceQualityPanel(Lang.TR, "Yol ölçülüyor", rows, layer, { layer = it; taps += "layer $it" }, { k, t -> taps += "street $k $t" }, { taps += "setup" }) }
        }
        compose.onNodeWithText("Yol puanları").assertExists()
        compose.onNodeWithTag("surface-state").assertExists()
        compose.onAllNodes(hasText("Belirsiz", substring = true)).assertCountEquals(0)
        compose.onNodeWithTag("street-name:Yol #2").performClick()
        compose.onNodeWithTag("surface-setup").performClick()
        compose.onNodeWithText("Haritada yüzey renkleri").performClick()
        assertEquals(listOf("street name:Yol #2 Yol #2", "setup", "layer true"), taps)
        compose.onAllNodesWithText("Henüz fiziksel yol ölçümü yok").assertCountEquals(0)
    }

    @Test fun emptyPanelSaysThereIsNoMeasurementYet() {
        compose.setContent { WeemTheme(false) { SurfaceQualityPanel(Lang.AZ, "Yol ölçülür", emptyList(), false, {}, { _, _ -> }, {}) } }
        compose.onNodeWithText("Hələ fiziki yol ölçməsi yoxdur").assertExists()
        compose.onNodeWithText("Yol balları").assertExists()
    }

    @Test fun roadsScreenRendersTheSurfaceSlotOnlyInTheQualityTab() {
        compose.setContent {
            WeemTheme(false) { RoadsScreen(RoadsScreenState(), Lang.TR, RoadsActions(), onBack = {}, surface = { androidx.compose.material3.Text("YÜZEY-BÖLÜMÜ") }) }
        }
        compose.onNodeWithText("YÜZEY-BÖLÜMÜ").assertExists()
        compose.onNodeWithTag("roads-tab-1").performClick()
        compose.onAllNodesWithText("YÜZEY-BÖLÜMÜ").assertCountEquals(0)
    }
}
