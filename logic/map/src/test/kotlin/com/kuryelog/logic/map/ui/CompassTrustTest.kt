package com.kuryelog.logic.map.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** S47 B1: pusula doğruluk ve manyetik alan güvenilirliği kuralları. */
class CompassTrustTest {
    @Test
    fun `rapor yokken güvenilir`() {
        val t = CompassTrust()
        assertTrue(t.trusted(0))
        assertTrue(t.trusted(60_000))
    }

    @Test
    fun `durum 1 hemen güvensiz, durum 3 üç sn sonra güvenli`() {
        val t = CompassTrust()
        t.onStatus(1, 1_000)
        assertFalse(t.trusted(1_000))

        t.onStatus(3, 2_000)
        assertFalse(t.trusted(2_000))
        assertFalse(t.trusted(4_999))
        assertTrue(t.trusted(5_000))
    }

    @Test
    fun `durum eksi 1, 0 ve bilinmeyen değerler güvenilmez, durum 2 güvenli`() {
        val t = CompassTrust()
        t.onStatus(-1, 100)
        assertFalse(t.trusted(100))

        t.onStatus(0, 200)
        assertFalse(t.trusted(200))

        t.onStatus(4, 300)
        assertFalse(t.trusted(300))

        t.onStatus(2, 1_000)
        assertFalse(t.trusted(3_999))
        assertTrue(t.trusted(4_000))
    }

    @Test
    fun `alan 120 uT güvensiz, 45 uT üç sn sonra güvenli`() {
        val t = CompassTrust()
        t.onField(120.0, 1_000)
        assertFalse(t.trusted(1_000))

        t.onField(45.0, 2_000)
        assertFalse(t.trusted(4_999))
        assertTrue(t.trusted(5_000))
    }

    @Test
    fun `alan sınırları ve kesintisiz iyileşme penceresi`() {
        val t = CompassTrust()
        t.onField(20.0, 0)
        t.onField(70.0, 100)
        assertTrue(t.trusted(100))

        t.onField(19.9, 200)
        assertFalse(t.trusted(200))

        t.onField(45.0, 1_000)
        // Süre dolmadan araya yine girişim girerse 3 sn baştan sayılır.
        t.onField(Double.NaN, 2_500)
        assertFalse(t.trusted(2_500))

        t.onField(45.0, 3_000)
        assertFalse(t.trusted(5_999))
        assertTrue(t.trusted(6_000))
    }

    @Test
    fun `alan iyi olsa da durum kötüyse güven dönmez`() {
        val t = CompassTrust()
        t.onStatus(1, 0)
        t.onField(45.0, 1_000)
        assertFalse(t.trusted(10_000))

        t.onStatus(3, 11_000)
        // Alan zaten iyiydi, durum 11_000'de düzeldi -> 14_000'de güven döner.
        assertFalse(t.trusted(13_999))
        assertTrue(t.trusted(14_000))
    }
}
