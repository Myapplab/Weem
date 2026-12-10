package com.kuryelog.app.map

import android.app.Application
import com.kuryelog.logic.map.geo.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** S48-7: ışık bekleme işareti modeli — nabız 900 ms, ölçek 0,85 ↔ 1,15; iki yüzeyin ortak anahtarı ve bit eşlemi. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class LightWaitPulseTest {
    @Test
    fun nabizOlcegi085ile115ArasindaDokuzYuzMsDonguyle() {
        val scales = (0 until LightWaitPulse.STEPS).map { LightWaitPulse.scale(it) }
        assertEquals(0.85f, scales.min(), 0f)
        assertEquals(1.15f, scales.max(), 0f)
        assertEquals(LightWaitPulse.stepAt(0), LightWaitPulse.stepAt(LightWaitPulse.PERIOD_MS))
        assertEquals((0 until LightWaitPulse.STEPS).toSet(), (0L until 900L step 50).map { LightWaitPulse.stepAt(it) }.toSet())
    }

    @Test
    fun isaretIkiYuzeydeAyniAnahtarlaVeAdimaGoreFarkliBitEsleme() {
        val a = LightWaitPulse.marker(GeoPoint(40.4, 49.85), 0)
        val b = LightWaitPulse.marker(GeoPoint(40.4, 49.85), 2)
        assertEquals(MarkerKind.LIGHT_WAIT, a.kind)
        assertNotEquals(MarkerBitmaps.key(a, false), MarkerBitmaps.key(b, false))
        assertNotEquals(MarkerBitmaps.key(a, false), MarkerBitmaps.key(a, true))
        val bmp = MarkerBitmaps.of(a, 2f, false)
        assertTrue(bmp.width > 0 && bmp.height > 0)
    }
}
