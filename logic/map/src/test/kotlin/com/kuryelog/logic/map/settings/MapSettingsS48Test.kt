package com.kuryelog.logic.map.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** S48-16/12: `settings.v1`'e eklenen alanlar; eski kayıt varsayılanla okunur. */
class MapSettingsS48Test {
    private fun roundTrip(s: MapSettings) = MapSettingsCodec.decode(MapSettingsCodec.toJson(s).toString())

    @Test fun goHomeFieldsRoundTripAndDefault() {
        val old = MapSettingsCodec.decode("""{"turnPenaltyS":8}""")
        assertTrue(old.goHomeExternalAlert)
        assertEquals(50.0, old.goHomeMainPct, 0.0)
        val back = roundTrip(MapSettings(goHomeExternalAlert = false, goHomeMainPct = 40.0))
        assertFalse(back.goHomeExternalAlert)
        assertEquals(40.0, back.goHomeMainPct, 0.0)
    }
}
