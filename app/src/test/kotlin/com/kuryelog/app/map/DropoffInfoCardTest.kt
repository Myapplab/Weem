package com.kuryelog.app.map

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.kuryelog.app.WeemTheme
import com.kuryelog.logic.capture.DeliveryDetails
import com.kuryelog.logic.core.Lang
import com.kuryelog.logic.orders.DropoffCard
import com.kuryelog.logic.orders.DropoffCard.State
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** S48-9B: müşteri bilgi kartı: sürüşte tek satır (not yok), dururken not tam, ad ve telefon hiçbir yerde yok, kısaltılmış not uyarısı, dokunuş. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class DropoffInfoCardTest {
    @get:Rule val compose = createComposeRule()

    private val details = DeliveryDetails(name = "Ali Veli", phone = "+994501234567", building = "12B", floor = "5", apartment = "17", doorCode = "1234",
        addressDetails = "Mavi qapı", note = "Zəng et 055 123 45 67, qapıda gözlə…")
    private val info = DropoffCard.Info.of(details)

    private fun show(state: State, pinned: Boolean = false, onToggle: () -> Unit = {}) = compose.setContent {
        WeemTheme(false) { Box(Modifier.width(360.dp), contentAlignment = Alignment.BottomCenter) { DropoffInfoCard(info, state, pinned, Lang.TR, onToggle) } }
    }

    @Test fun hiddenDrawsNothing() { show(State.HIDDEN); compose.onAllNodes(hasTestTag("dropoff-card")).assertCountEquals(0) }

    @Test fun compactIsOneLineWithoutTheNote() {
        show(State.COMPACT)
        compose.onNodeWithTag("dropoff-line", useUnmergedTree = true).assertExists()
        compose.onAllNodes(hasText("Blok 12B · 5. kat · D 17 · Kod 1234", substring = true), useUnmergedTree = true).assertCountEquals(1)
        compose.onAllNodes(hasTestTag("dropoff-notes"), useUnmergedTree = true).assertCountEquals(0)
    }

    @Test fun expandedShowsNoteAndAddressDetailsButNeverNameOrPhone() {
        show(State.EXPANDED)
        compose.onAllNodes(hasText("Mavi qapı", substring = true), useUnmergedTree = true).assertCountEquals(1)
        compose.onAllNodes(hasText("qapıda gözlə", substring = true), useUnmergedTree = true).assertCountEquals(1)
        compose.onAllNodes(hasText("Notes", substring = true), useUnmergedTree = true).assertCountEquals(1)   // kısaltılmış not uyarısı
        compose.onAllNodes(hasText("Ali", substring = true), useUnmergedTree = true).assertCountEquals(0)
        compose.onAllNodes(hasText("994501234567", substring = true), useUnmergedTree = true).assertCountEquals(0)
        compose.onAllNodes(hasText("123 45 67", substring = true), useUnmergedTree = true).assertCountEquals(0)
    }

    @Test fun tapTogglesThePin() {
        var taps = 0
        show(State.COMPACT) { taps++ }
        compose.onNodeWithTag("dropoff-card").performClick()
        assertEquals(1, taps)
    }
}
