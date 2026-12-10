package com.kuryelog.logic.map.ui

/**
 * Pusula güvenilirliği (S47 B1): Android sensör doğruluğu LOW/UNRELIABLE/diğer ya da manyetik alan büyüklüğü
 * [FIELD_MIN_UT, FIELD_MAX_UT] dışındayken (scooter motoru/mıknatısı) pusula yönü kullanılmaz.
 * Güven hemen düşer; geri gelmesi için [REGAIN_MS] kesintisiz iyi durum gerekir. Hiç rapor gelmediyse true.
 */
class CompassTrust {
    private var statusOk = true
    private var fieldOk = true
    private var trustedNow = true
    private var goodSinceMs: Long? = null

    /** Android SensorManager.SENSOR_STATUS_*: 3 HIGH, 2 MEDIUM, 1 LOW, 0 UNRELIABLE, diğer (−1) → güvenilmez. */
    fun onStatus(status: Int, nowMs: Long) {
        statusOk = status in MIN_STATUS..MAX_STATUS
        update(nowMs)
    }

    /** Manyetik alan büyüklüğü (µT); [FIELD_MIN_UT, FIELD_MAX_UT] dışı = girişim. */
    fun onField(microTesla: Double, nowMs: Long) {
        fieldOk = microTesla in FIELD_MIN_UT..FIELD_MAX_UT
        update(nowMs)
    }

    /** Güven hemen düşer; geri gelmesi için REGAIN_MS kesintisiz iyi durum gerekir. Hiç rapor gelmediyse true (bugünkü davranış). */
    fun trusted(nowMs: Long): Boolean {
        update(nowMs)
        return trustedNow
    }

    private fun update(nowMs: Long) {
        if (!statusOk || !fieldOk) {
            trustedNow = false
            goodSinceMs = null
            return
        }
        if (trustedNow) return
        val since = goodSinceMs
        if (since == null) {
            goodSinceMs = nowMs
        } else if (nowMs - since >= REGAIN_MS) {
            trustedNow = true
            goodSinceMs = null
        }
    }

    companion object {
        const val FIELD_MIN_UT = 20.0
        const val FIELD_MAX_UT = 70.0
        const val REGAIN_MS = 3_000L
        const val MIN_STATUS = 2
        private const val MAX_STATUS = 3
    }
}
