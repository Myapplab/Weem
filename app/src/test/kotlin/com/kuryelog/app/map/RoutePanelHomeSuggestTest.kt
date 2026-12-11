package com.kuryelog.app.map

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.kuryelog.app.WeemTheme
import com.kuryelog.logic.core.Lang
import com.kuryelog.logic.map.nav.HomeSuggestReason
import com.kuryelog.logic.map.nav.NavState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import com.kuryelog.logic.app.Text as Str

/** S48-16: "eve dön?" bandı nedene göre metin (harici bitti + ana yüzde); X ve "Eve git" geri çağrıları. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w390dp-h844dp-port-xxhdpi")
class RoutePanelHomeSuggestTest {
    @get:Rule val compose = createComposeRule()

    private fun show(nav: NavState, lang: Lang = Lang.TR, actions: RoutePanelActions = RoutePanelActions()) =
        compose.setContent { WeemTheme(dark = false) { RoutePanel(nav, lang, dark = false, actions = actions) } }

    @Test fun externalEmptyTextWithPercentAndDismiss() {
        var dismissed = 0
        var home = 0
        show(NavState(homeSuggest = true, homeSuggestReason = HomeSuggestReason.EXTERNAL_EMPTY, homeSuggestPct = 48),
            actions = RoutePanelActions(goHome = { home++ }, dismissHomeSuggest = { dismissed++ }))
        compose.onNodeWithTag("route-panel").assertIsDisplayed()
        compose.onNodeWithText("Harici batarya bitti, ana %48 — eve dön?").assertIsDisplayed()
        compose.onNodeWithContentDescription(Str.CLOSE.get(Lang.TR)).performClick()
        assertEquals(1, dismissed)
        compose.onNodeWithText("Eve git").performClick()
        assertEquals(1, home)
    }

    @Test fun azerbaijaniText() {
        show(NavState(homeSuggest = true, homeSuggestReason = HomeSuggestReason.EXTERNAL_EMPTY, homeSuggestPct = 50), lang = Lang.AZ)
        compose.onNodeWithText("Xarici batareya bitdi, əsas %50 — evə qayıdaq?").assertIsDisplayed()
    }

    @Test fun batteryReasonKeepsOldText() {
        show(NavState(homeSuggest = true))
        compose.onNodeWithText("Batarya düşük — eve dön?").assertIsDisplayed()
    }
}
