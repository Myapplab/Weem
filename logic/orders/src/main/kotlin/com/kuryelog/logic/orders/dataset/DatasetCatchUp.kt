package com.kuryelog.logic.orders.dataset

/**
 * S48-2: teklif veri seti otomatik. Saf kararlar: (a) açılışta kaçan günleri topla, (b) kayıt ne zaman açık, (d) ekrandaki tek durum satırı.
 */
object DatasetCatchUp {
    /** Açılışta en çok bu kadar gün geriye bakılır (eski günlerin hepsi ağır iş olmasın). */
    const val MAX_DAYS = 7

    /**
     * Toplanacak günler, eskiden yeniye. [logDays] gün günlüğü klasörü olan günler (`YYYY-MM-DD`), [sealedDays] mühürlü (toplama tamam + ZIP) günler, [today] bugün.
     * Bugün ve bugünden sonrası, mühürlüler ve geçersiz adlar atlanır; en yeni [limit] gün alınır.
     */
    fun pending(logDays: Collection<String>, sealedDays: Set<String>, today: String, limit: Int = MAX_DAYS): List<String> =
        logDays.filter { runCatching { DatasetContract.date(it) }.isSuccess && it < today && it !in sealedDays }.distinct().sorted().takeLast(limit)

    /** Teklif kaydı açık mı: vardiya açıkken, ya da vardiya kapalıyken Wolt/Bolt çevrimiçiyse (kullanıcı kararı). */
    fun recordingOn(shiftActive: Boolean, platformOnline: Boolean): Boolean = shiftActive || platformOnline

    /** "Kayıt açık · son toplanan gün: 2026-12-09" (TR/AZ); toplanan gün yoksa "—". */
    fun statusLine(recording: Boolean, lastCollectedDay: String?, tl: (String, String) -> String): String {
        val state = if (recording) tl("Kayıt açık", "Qeyd açıqdır") else tl("Kayıt kapalı", "Qeyd bağlıdır")
        return state + " · " + tl("son toplanan gün: ", "son toplanan gün: ") + (lastCollectedDay ?: "—")
    }
}
