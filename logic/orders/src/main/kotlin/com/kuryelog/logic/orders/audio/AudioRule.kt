package com.kuryelog.logic.orders.audio

import com.kuryelog.logic.core.KuryelogPrefs
import com.kuryelog.logic.orders.VenueArrival

/** S48-8: kaydın parçası (dosya adı [key]) ve üst süresi. */
enum class AudioPart(val key: String, val maxMs: Long) {
    RESTAURANT("restaurant", 10 * 60_000L),
    CUSTOMER("customer", 5 * 60_000L);

    companion object {
        fun of(key: String?): AudioPart? = entries.firstOrNull { it.key == key }
    }
}

/** S48-8 ayarları (tercih dosyası `kuryelog`, yeni anahtarlar; VERI_SOZLESMESI 5.1). Varsayılan kapalı; rıza ([CONSENT_AT]) yoksa ikisi de kapalı sayılır. */
data class AudioConfig(val restaurant: Boolean, val customer: Boolean, val retentionDays: Int = AudioSettings.DEFAULT_RETENTION) {
    fun on(part: AudioPart) = when (part) { AudioPart.RESTAURANT -> restaurant; AudioPart.CUSTOMER -> customer }
    val anyOn get() = restaurant || customer

    companion object { val OFF = AudioConfig(false, false) }
}

object AudioSettings {
    /** Bool (false): restoranda kayıt. */
    const val RESTAURANT = "audio.restaurant"
    /** Bool (false): müşteride kayıt. */
    const val CUSTOMER = "audio.customer"
    /** Int (30): saklama günü, yalnız [RETENTION_CHOICES]. */
    const val RETENTION_DAYS = "audio.retentionDays"
    /** Long (0): yasal uyarının onaylandığı an (duvar saati); 0 = onaylanmadı. */
    const val CONSENT_AT = "audio.consentAt"
    val RETENTION_CHOICES = listOf(7, 30, 90)
    const val DEFAULT_RETENTION = 30

    fun retention(days: Int) = if (days in RETENTION_CHOICES) days else DEFAULT_RETENTION
    fun consented(p: KuryelogPrefs.Values) = p.getLong(CONSENT_AT, 0L) > 0L
    fun read(p: KuryelogPrefs.Values): AudioConfig {
        val ok = consented(p)
        return AudioConfig(ok && p.getBoolean(RESTAURANT, false), ok && p.getBoolean(CUSTOMER, false), retention(p.getInt(RETENTION_DAYS, DEFAULT_RETENTION)))
    }
}

/**
 * S48-8: varışta ses kaydının kuralı (saf; bellekte). Sipariş olaylarından başlar ve biter:
 * `restaurant_arrived` → restoran kaydı, `customer_arrived` → müşteri kaydı; restoran kaydı `picked_up` ile, her kayıt siparişin teslim/bitiş
 * olayıyla, mekândan [LEAVE_M] uzaklaşınca ya da parçanın üst süresinde ([AudioPart.maxMs]) biter. Aynı sipariş + parça için tek kayıt
 * (ikinci varış yeni kayıt açmaz); aynı anda tek kayıt (yenisi gelirse eskisi `next` ile biter). Vardiya kapalıysa, ayar kapalıysa ya da
 * telefon 2 telefon modunda Receiver ise kayıt yok.
 */
class AudioRule {
    sealed interface Action
    data class Start(val tripId: String, val part: AudioPart, val at: Long, val lat: Double? = null, val lon: Double? = null) : Action
    data class Stop(val tripId: String, val part: AudioPart, val at: Long, val reason: String) : Action

    /** Kaydın izni: vardiya, rol ve ayar. */
    data class Gate(val shiftOn: Boolean, val receiver: Boolean, val config: AudioConfig) {
        fun allows(part: AudioPart) = shiftOn && !receiver && config.on(part)
    }

    /** Süren kayıt ya da null. */
    var active: Start? = null
        private set
    private val done = HashSet<String>()

    fun event(type: String, tripId: String?, at: Long, gate: Gate, lat: Double? = null, lon: Double? = null): List<Action> {
        if (tripId == null) return emptyList()
        val out = ArrayList<Action>()
        val a = active
        if (a != null && a.tripId == tripId) {
            val end = when {
                type == PICKED_UP && a.part == AudioPart.RESTAURANT -> PICKED_UP
                type in ORDER_ENDS -> type
                else -> null
            }
            if (end != null) { out += Stop(a.tripId, a.part, at, end); active = null }
        }
        val part = when (type) { RESTAURANT_ARRIVED -> AudioPart.RESTAURANT; CUSTOMER_ARRIVED -> AudioPart.CUSTOMER; else -> return out }
        if (!gate.allows(part)) return out
        if (!done.add(key(tripId, part))) return out
        active?.let { out += Stop(it.tripId, it.part, at, NEXT) }
        val s = Start(tripId, part, at, lat, lon)
        active = s; out += s
        return out
    }

    /** Her birkaç saniyede: kapı kapandıysa, üst süre dolduysa ya da [lat]/[lon] mekândan [LEAVE_M]'den uzaksa kayıt biter. */
    fun tick(now: Long, gate: Gate, lat: Double? = null, lon: Double? = null): List<Action> {
        val a = active ?: return emptyList()
        val reason = when {
            !gate.allows(a.part) -> OFF
            now - a.at >= a.part.maxMs -> MAX
            lat != null && lon != null && a.lat != null && a.lon != null && VenueArrival.metres(lat, lon, a.lat, a.lon) > LEAVE_M -> LEFT
            else -> return emptyList()
        }
        active = null
        return listOf(Stop(a.tripId, a.part, now, reason))
    }

    /** Android kaydı başlatamadı ya da kayıt kendiliğinden bitti: kural boşa çıkar (aynı parça yeniden denenmez). */
    fun drop() { active = null }

    /** Vardiya bitince: süren kayıt biter, "tek kayıt" belleği temizlenir. */
    fun reset(now: Long): List<Action> {
        val out = active?.let { listOf(Stop(it.tripId, it.part, now, OFF)) } ?: emptyList()
        active = null; done.clear()
        return out
    }

    companion object {
        const val LEAVE_M = 150.0
        const val RESTAURANT_ARRIVED = "restaurant_arrived"
        const val CUSTOMER_ARRIVED = "customer_arrived"
        const val PICKED_UP = "picked_up"
        /** Siparişin teslim ya da bitiş olayları: o siparişin her kaydı biter. */
        val ORDER_ENDS = setOf("customer_delivered", "delivered", "delivered_inferred", "end_unconfirmed")
        /** Kurala giden olay türleri ([OrderFlow] yalnız bunları iletir). */
        val EVENTS = setOf(RESTAURANT_ARRIVED, CUSTOMER_ARRIVED, PICKED_UP) + ORDER_ENDS
        const val NEXT = "next"
        const val OFF = "off"
        const val MAX = "max"
        const val LEFT = "left"
        private fun key(trip: String, part: AudioPart) = "$trip:${part.key}"
    }
}

/** S48-8: yazıya dökme ne zaman: kayıt sürmüyorken, telefon şarjdayken ya da vardiya bittikten sonra (pil). */
object AudioSchedule {
    fun transcribeNow(charging: Boolean, shiftOn: Boolean, recording: Boolean) = !recording && (charging || !shiftOn)
    /** Bundan az boş yer varsa kayıt başlamaz (olay + bildirim). */
    const val MIN_FREE_BYTES = 50L * 1024 * 1024
    fun enoughSpace(freeBytes: Long) = freeBytes >= MIN_FREE_BYTES
}

/** S48-8: tanıma dili: cihaz dili, sonra az-AZ → ru-RU → tr-TR (yinelenen yok). */
object AudioLanguage {
    val FALLBACK = listOf("az-AZ", "ru-RU", "tr-TR")
    fun order(device: String?): List<String> =
        (listOfNotNull(device?.trim()?.replace('_', '-')?.takeIf { it.isNotEmpty() }) + FALLBACK).distinctBy { it.lowercase() }
}
