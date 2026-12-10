package com.kuryelog.logic.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BootPlanTest {
    @Test fun bootStartsWhatIsConfigured() {
        assertEquals(BootPlan.Plan(home = true, shift = false, link = false), BootPlan.decide(BootPlan.ACTION_BOOT, homeSet = true, shiftOpen = false, linkRoleSet = false))
        assertEquals(BootPlan.Plan(true, true, true), BootPlan.decide(BootPlan.ACTION_REPLACED, true, true, true))
    }

    @Test fun nothingConfiguredStartsNothing() = assertFalse(BootPlan.decide(BootPlan.ACTION_BOOT, false, false, false).any)

    @Test fun unknownOrMissingActionIsIgnored() {
        assertEquals(BootPlan.NONE, BootPlan.decide(null, true, true, true))
        assertEquals(BootPlan.NONE, BootPlan.decide("android.intent.action.QUICKBOOT_POWERON", true, true, true))
        assertTrue(BootPlan.decide(BootPlan.ACTION_BOOT, false, true, false).shift)
    }

    /** S48-3: yeni izinler ve alıcı manifestte KASITLI (telefon açılınca ev izleme + pil muafiyeti isteği); alıcı yalnız iki sistem olayını dinler. */
    @Test fun manifestDeclaresTheBootReceiverAndTheTwoPermissions() {
        val m = RepoSource.text("app/src/main/AndroidManifest.xml")
        assertTrue(m.contains("android.permission.RECEIVE_BOOT_COMPLETED"))
        assertTrue(m.contains("android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS"))
        assertTrue(m.contains("android:name=\".BootReceiver\""))
        assertTrue(m.contains("android.intent.action.BOOT_COMPLETED") && m.contains("android.intent.action.MY_PACKAGE_REPLACED"))
        assertTrue(RepoSource.text("app/src/main/kotlin/com/kuryelog/app/BootReceiver.kt").contains("BootPlan.decide("))
    }
}
