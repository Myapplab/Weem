package com.kuryelog.logic.orders

import com.kuryelog.logic.capture.DeliveryDetails
import com.kuryelog.logic.capture.NoteFields

/**
 * S48-9B: müşteriye yaklaşırken (varsayılan 500 m, ayar 300/500/800) haritada müşteri bilgi kartı: sürüşte göz atılacak bina · giriş · kat ·
 * daire · kapı kodu, dururken (ışıkta ya da hız < 3 km/sa en az 2 sn) not ve adres ayrıntısı tam görünür. Kural saf ([state], [Tracker]);
 * metinler [compact]/[expanded]. Yalnız tek telefonda (Receiver'a not gitmez, 2 telefon mesajı yok). Müşteri adı ve telefonu kartta YOK,
 * nottaki telefon [NoteFields.redact] ile gizlenir.
 */
object DropoffCard {
    enum class State { HIDDEN, COMPACT, EXPANDED }

    /** Tercih anahtarı (Int metre; yeni, eskiler değişmez) ve seçenekler. */
    const val KEY = "dropoffCardM"
    const val DEFAULT_M = 500
    val CHOICES = listOf(300, 500, 800)
    /** Bu hızın altında [STILL_MS] kalmak "duruyor" sayılır; ışıkta durma ayrıca yeter. */
    const val STILL_KMH = 3.0
    const val STILL_MS = 2_000L
    /** Nottan gösterilecek en çok karakter. */
    const val NOTE_MAX = 500

    fun thresholdM(stored: Int): Int = stored.takeIf { it in CHOICES } ?: DEFAULT_M

    /**
     * [remainingM] müşteriye kalan rota (rota yoksa kuş uçuşu) ya da bilinmiyor; [customerTarget] hedef müşteri mi (restoran rotasında yok);
     * [speedKmh] null = hareketsiz (hız yok); [stillForMs] hız eşiğin altında kaldığı süre; [pinned] dokunuşla sabitlendi.
     */
    fun state(remainingM: Double?, customerTarget: Boolean, atLight: Boolean, speedKmh: Double?, stillForMs: Long, pinned: Boolean, thresholdM: Int = DEFAULT_M): State {
        if (!customerTarget || remainingM == null || !remainingM.isFinite() || remainingM > thresholdM) return State.HIDDEN
        if (pinned) return State.EXPANDED
        val still = atLight || ((speedKmh == null || speedKmh < STILL_KMH) && stillForMs >= STILL_MS)
        return if (still) State.EXPANDED else State.COMPACT
    }

    /** Durma süresini ve sabitlemeyi tutar; müşteri değişince ([key]) ya da teslimde (null) sıfırlanır. */
    class Tracker {
        private var key: String? = null
        private var stillSince: Long? = null
        var pinned = false
            private set

        fun update(now: Long, key: String?, remainingM: Double?, customerTarget: Boolean, atLight: Boolean, speedKmh: Double?, thresholdM: Int = DEFAULT_M): State {
            if (key != this.key) { this.key = key; pinned = false; stillSince = null }
            if (key == null) return State.HIDDEN
            if (speedKmh == null || speedKmh < STILL_KMH) { if (stillSince == null) stillSince = now } else stillSince = null
            val still = stillSince?.let { now - it } ?: 0L
            return state(remainingM, customerTarget, atLight, speedKmh, still, pinned, thresholdM)
        }

        fun togglePin() { pinned = !pinned }
    }

    /** Kartın gösterdiği alanlar: ad ve telefon yok; not telefonu gizli, en çok [NOTE_MAX] karakter. */
    data class Info(val building: String?, val entrance: String?, val floor: String?, val apartment: String?, val doorCode: String?,
                    val checkId: Boolean, val addressDetails: String?, val note: String?, val noteTruncated: Boolean) {
        val fieldsFilled get() = listOf(building, entrance, floor, apartment, doorCode).count { !it.isNullOrBlank() }
        val hasNote get() = !note.isNullOrBlank()

        companion object {
            fun of(d: DeliveryDetails): Info {
                fun clean(s: String?) = NoteFields.redact(s)?.trim()?.takeIf { it.isNotEmpty() }?.take(NOTE_MAX)
                val note = listOfNotNull(d.note, d.instructions.takeIf { it != d.note }).mapNotNull(::clean).joinToString("\n").takeIf { it.isNotEmpty() }
                return Info(clean(d.building), clean(d.entrance), clean(d.floor), clean(d.apartment), clean(d.doorCode), d.checkId, clean(d.addressDetails), note, d.noteTruncated)
            }
        }
    }

    /** Sürüşte tek satır: Blok · Giriş · Kat · Daire · Kod (yalnız bilinenler); hiçbiri yoksa null. */
    fun compact(i: Info, tl: (String, String) -> String): String? = listOfNotNull(
        i.building?.let { b -> if (b.length <= 4) tl("Blok $b", "Blok $b") else b },
        i.entrance?.let { tl("Giriş $it", "Giriş $it") },
        i.floor?.let { tl("$it. kat", "$it-cu mərtəbə") },
        i.apartment?.let { a -> if (a.startsWith("Oda ")) tl(a, "Otaq " + a.removePrefix("Oda ")) else tl("D $a", "M $a") },
        i.doorCode?.let { "Kod $it" },
    ).takeIf { it.isNotEmpty() }?.joinToString(" · ")

    /** Alan hiç okunmadıysa kartın tek satırı; sabitlenmiş kartın öneki. */
    fun noInfo(tl: (String, String) -> String): String = tl("Müşteri bilgisi yok", "Müştəri məlumatı yoxdur")
    fun pinnedPrefix(tl: (String, String) -> String): String = tl("Sabit · ", "Sabit · ")

    /** Dururken: kimlik kontrolü, adres ayrıntısı, not; kısaltılmışsa uyarı satırı. */
    fun expanded(i: Info, tl: (String, String) -> String): List<String> = listOfNotNull(
        tl("Kimlik kontrolü gerekli", "Şəxsiyyət yoxlaması lazımdır").takeIf { i.checkId },
        i.addressDetails?.let { tl("Adres detayı: ", "Ünvan detalları: ") + it },
        i.note?.let { tl("Not: ", "Qeyd: ") + it },
        tl("Not kısaltılmış — Wolt'ta Notes'u aç", "Qeyd qısaldılıb — Wolt-da Notes bölməsini aç").takeIf { i.noteTruncated },
    )
}
