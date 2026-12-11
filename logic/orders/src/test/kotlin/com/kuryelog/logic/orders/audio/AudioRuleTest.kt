package com.kuryelog.logic.orders.audio

import com.kuryelog.logic.core.KuryelogPrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** S48-8: varışta ses kaydı kuralı: başla, bitir, üst süre, 150 m, çift kayıt yok, kapalıyken ve Receiver'da yok. */
class AudioRuleTest {
    private val on = AudioRule.Gate(shiftOn = true, receiver = false, config = AudioConfig(restaurant = true, customer = true))
    private val lat = 40.4093; private val lon = 49.8671

    @Test fun restaurantArrivalStartsAndPickupStops() {
        val r = AudioRule()
        val start = r.event("restaurant_arrived", "t1", 1_000, on, lat, lon)
        assertEquals(listOf(AudioRule.Start("t1", AudioPart.RESTAURANT, 1_000, lat, lon)), start)
        assertEquals(listOf(AudioRule.Stop("t1", AudioPart.RESTAURANT, 60_000, "picked_up")), r.event("picked_up", "t1", 60_000, on))
        assertNull(r.active)
    }

    @Test fun customerArrivalStartsAndDeliveryStops() {
        val r = AudioRule()
        r.event("customer_arrived", "t1", 1_000, on)
        // Alış olayı müşteri kaydını bitirmez; teslim bitirir.
        assertEquals(emptyList<AudioRule.Action>(), r.event("picked_up", "t1", 2_000, on))
        assertEquals(listOf(AudioRule.Stop("t1", AudioPart.CUSTOMER, 3_000, "customer_delivered")), r.event("customer_delivered", "t1", 3_000, on))
    }

    @Test fun otherTripsEventsDoNotStopTheRecording() {
        val r = AudioRule()
        r.event("restaurant_arrived", "t1", 1_000, on)
        assertEquals(emptyList<AudioRule.Action>(), r.event("delivered", "t2", 2_000, on))
        assertEquals("t1", r.active?.tripId)
    }

    @Test fun maxDurationPerPart() {
        val r = AudioRule()
        r.event("restaurant_arrived", "t1", 0, on)
        assertEquals(emptyList<AudioRule.Action>(), r.tick(10 * 60_000L - 1, on))
        assertEquals(listOf(AudioRule.Stop("t1", AudioPart.RESTAURANT, 10 * 60_000L, "max")), r.tick(10 * 60_000L, on))
        r.event("customer_arrived", "t1", 0, on)
        assertEquals(emptyList<AudioRule.Action>(), r.tick(5 * 60_000L - 1, on))
        assertEquals("max", (r.tick(5 * 60_000L, on).single() as AudioRule.Stop).reason)
    }

    @Test fun leavingTheVenueBy150MetresStops() {
        val r = AudioRule()
        r.event("customer_arrived", "t1", 0, on, lat, lon)
        // ~100 m kuzey: sürer; ~200 m: biter.
        assertEquals(emptyList<AudioRule.Action>(), r.tick(1_000, on, lat + 0.0009, lon))
        assertEquals("left", (r.tick(2_000, on, lat + 0.0018, lon).single() as AudioRule.Stop).reason)
    }

    @Test fun unknownVenueEndsOnlyByEventOrMax() {
        val r = AudioRule()
        r.event("restaurant_arrived", "t1", 0, on)
        assertEquals(emptyList<AudioRule.Action>(), r.tick(1_000, on, lat + 1, lon))
    }

    @Test fun onePerTripAndPart() {
        val r = AudioRule()
        assertEquals(1, r.event("restaurant_arrived", "t1", 0, on).size)
        r.event("picked_up", "t1", 1_000, on)
        // İkinci alış (çok restoranlı sipariş) ya da yinelenen varış yeni kayıt açmaz.
        assertEquals(emptyList<AudioRule.Action>(), r.event("restaurant_arrived", "t1", 2_000, on))
        assertNull(r.active)
        // Müşteri parçası ayrı.
        assertEquals(1, r.event("customer_arrived", "t1", 3_000, on).size)
    }

    @Test fun aNewArrivalEndsTheRunningRecordingFirst() {
        val r = AudioRule()
        r.event("customer_arrived", "t1", 0, on)
        val out = r.event("restaurant_arrived", "t2", 1_000, on)
        assertEquals(listOf(AudioRule.Stop("t1", AudioPart.CUSTOMER, 1_000, "next"), AudioRule.Start("t2", AudioPart.RESTAURANT, 1_000)), out)
    }

    @Test fun nothingWhenOffOrReceiverOrShiftOff() {
        for (g in listOf(on.copy(config = AudioConfig.OFF), on.copy(receiver = true), on.copy(shiftOn = false))) {
            val r = AudioRule()
            assertEquals(emptyList<AudioRule.Action>(), r.event("restaurant_arrived", "t1", 0, g))
            assertEquals(emptyList<AudioRule.Action>(), r.event("customer_arrived", "t1", 0, g))
            assertNull(r.active)
        }
        // Yalnız restoran açık: müşteri kaydı yok.
        val r = AudioRule()
        val onlyRestaurant = on.copy(config = AudioConfig(restaurant = true, customer = false))
        assertEquals(emptyList<AudioRule.Action>(), r.event("customer_arrived", "t1", 0, onlyRestaurant))
        assertEquals(1, r.event("restaurant_arrived", "t1", 0, onlyRestaurant).size)
    }

    @Test fun closingTheGateStopsAtTheNextTick() {
        val r = AudioRule()
        r.event("restaurant_arrived", "t1", 0, on)
        assertEquals("off", (r.tick(1_000, on.copy(receiver = true)).single() as AudioRule.Stop).reason)
        r.event("customer_arrived", "t1", 2_000, on)
        assertEquals("off", (r.tick(3_000, on.copy(shiftOn = false)).single() as AudioRule.Stop).reason)
    }

    @Test fun resetEndsAndForgets() {
        val r = AudioRule()
        r.event("restaurant_arrived", "t1", 0, on)
        assertEquals("off", (r.reset(5_000).single() as AudioRule.Stop).reason)
        assertEquals(1, r.event("restaurant_arrived", "t1", 6_000, on).size)
        r.drop(); assertNull(r.active)
    }

    @Test fun settingsDefaultOffAndNeedConsent() {
        val p = KuryelogPrefs.Memory()
        assertEquals(AudioConfig(false, false, 30), AudioSettings.read(p))
        p.put(mapOf(AudioSettings.RESTAURANT to true, AudioSettings.CUSTOMER to true, AudioSettings.RETENTION_DAYS to 7))
        assertFalse(AudioSettings.read(p).anyOn)
        p.put(mapOf(AudioSettings.CONSENT_AT to 123L))
        assertEquals(AudioConfig(true, true, 7), AudioSettings.read(p))
        p.put(mapOf(AudioSettings.RETENTION_DAYS to 5))
        assertEquals(30, AudioSettings.read(p).retentionDays)
    }

    @Test fun scheduleAndLanguage() {
        assertTrue(AudioSchedule.transcribeNow(charging = true, shiftOn = true, recording = false))
        assertTrue(AudioSchedule.transcribeNow(charging = false, shiftOn = false, recording = false))
        assertFalse(AudioSchedule.transcribeNow(charging = false, shiftOn = true, recording = false))
        assertFalse(AudioSchedule.transcribeNow(charging = true, shiftOn = false, recording = true))
        assertFalse(AudioSchedule.enoughSpace(10L * 1024 * 1024))
        assertEquals(listOf("en-US", "az-AZ", "ru-RU", "tr-TR"), AudioLanguage.order("en-US"))
        assertEquals(listOf("ru-RU", "az-AZ", "tr-TR"), AudioLanguage.order("ru_RU"))
        assertEquals(listOf("az-AZ", "ru-RU", "tr-TR"), AudioLanguage.order(null))
    }
}
