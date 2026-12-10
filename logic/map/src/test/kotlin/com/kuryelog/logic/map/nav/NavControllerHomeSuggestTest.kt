package com.kuryelog.logic.map.nav

import com.kuryelog.logic.map.FakeClock
import com.kuryelog.logic.map.geo.GeoPoint
import com.kuryelog.logic.map.route.RouteEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** S48-16: "eve dön?" bandının nedeni (harici bitti + ana yüzde); açıkken neden değişirse güncellenir; Eve git ve X nedeni temizler. */
class NavControllerHomeSuggestTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val engine = RouteEngine()
    private val nav = NavController(engine, scope, FakeClock()).also { it.setGraph(null); it.setOrigin(GeoPoint(40.40, 49.80)) }

    @After fun close() { engine.dispose(); scope.cancel() }

    @Test fun externalReasonWithPercent() {
        nav.suggestHome(HomeSuggestReason.EXTERNAL_EMPTY, 48)
        val st = nav.state.value
        assertTrue(st.homeSuggest)
        assertEquals(HomeSuggestReason.EXTERNAL_EMPTY, st.homeSuggestReason)
        assertEquals(48, st.homeSuggestPct)
        nav.suggestHome(HomeSuggestReason.EXTERNAL_EMPTY, 47)
        assertEquals(47, nav.state.value.homeSuggestPct)
        nav.dismissHomeSuggest()
        assertFalse(nav.state.value.homeSuggest)
        assertEquals(HomeSuggestReason.BATTERY, nav.state.value.homeSuggestReason)
    }

    @Test fun goHomeClearsReason() {
        nav.setOrder(true, null)
        nav.suggestHome(HomeSuggestReason.EXTERNAL_EMPTY, 48)
        nav.goHome(GeoPoint(40.41, 49.81))
        val st = nav.state.value
        assertFalse(st.homeSuggest)
        assertEquals(HomeSuggestReason.BATTERY, st.homeSuggestReason)
        assertNull(st.homeSuggestPct)
    }

    @Test fun defaultCallKeepsBatteryReason() {
        nav.suggestHome()
        assertEquals(HomeSuggestReason.BATTERY, nav.state.value.homeSuggestReason)
        assertNull(nav.state.value.homeSuggestPct)
    }
}
