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
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import com.kuryelog.logic.app.Text as Str

/** S48-12: bina sorusu satırı (TR/AZ metin, Evet/Hayır/X geri çağrıları, etiket). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w390dp-h844dp-port-xxhdpi")
class BuildingAskRowTest {
    @get:Rule val compose = createComposeRule()

    @Test fun turkishCallbacks() {
        val got = ArrayList<Boolean?>()
        compose.setContent { WeemTheme(dark = false) { BuildingAskRow(Lang.TR, { got += true }, { got += false }, { got += null }) } }
        compose.onNodeWithTag("building-ask").assertIsDisplayed()
        compose.onNodeWithText("Scooter binaya girebildi mi?").assertIsDisplayed()
        compose.onNodeWithText("Evet").performClick()
        compose.onNodeWithText("Hayır").performClick()
        compose.onNodeWithContentDescription(Str.CLOSE.get(Lang.TR)).performClick()
        assertEquals(listOf(true, false, null), got)
    }

    @Test fun azerbaijani() {
        compose.setContent { WeemTheme(dark = false) { BuildingAskRow(Lang.AZ, {}, {}, {}) } }
        compose.onNodeWithText("Skuter binaya girə bildi?").assertIsDisplayed()
        compose.onNodeWithText("Bəli").assertIsDisplayed()
        compose.onNodeWithText("Xeyr").assertIsDisplayed()
    }
}
