package com.kuryelog.app.map

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import com.kuryelog.app.WeemTheme
import com.kuryelog.logic.core.Lang
import com.kuryelog.logic.map.buildings.BuildingAccessBook.Access
import com.kuryelog.logic.map.geo.GeoPoint
import com.kuryelog.logic.map.nav.NavState
import com.kuryelog.logic.map.nav.Stop
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** S48-12: varış kartında bina erişimi uyarısı (kırmızı bina → uyarı, belirsiz → nötr satır; restoran durağında satır yok). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w390dp-h844dp-port-xxhdpi")
class RoutePanelBuildingTest {
    @get:Rule val compose = createComposeRule()
    private val p = GeoPoint(40.41, 49.86)

    private fun show(stop: Stop, access: Access?) = compose.setContent {
        WeemTheme(dark = false) { RoutePanel(NavState(arrived = stop, busy = true), Lang.TR, dark = false, actions = RoutePanelActions(buildingAccess = { access })) }
    }

    @Test fun redBuildingWarns() {
        show(Stop(p, "Müşteri").forOrder(1, false), Access.NO)
        compose.onNodeWithText("Bu binaya scooter girmeyebilir — kapıda bırak").assertIsDisplayed()
    }

    @Test fun mixedIsNeutral() {
        show(Stop(p, "Müşteri").forOrder(1, false), Access.MIXED)
        compose.onNodeWithText("Bu binada scooter girişi belirsiz").assertIsDisplayed()
    }

    @Test fun restaurantStopHasNoLine() {
        show(Stop(p, "Restoran").forOrder(1, true), Access.NO)
        compose.onNodeWithTag("route-arrived").assertIsDisplayed()
        compose.onNodeWithTag("building-warn").assertDoesNotExist()
    }

    @Test fun yesHasNoLine() {
        show(Stop(p, "Müşteri").forOrder(1, false), Access.YES)
        compose.onNodeWithTag("building-warn").assertDoesNotExist()
    }
}
