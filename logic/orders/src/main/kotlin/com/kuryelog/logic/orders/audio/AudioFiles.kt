package com.kuryelog.logic.orders.audio

import org.json.JSONObject
import java.io.File
import java.time.LocalDate

/**
 * S48-8: ses kayıtlarının dizini `audio.jsonl` (gün başına). Satırlar yalnız ekler: `recording` (kayıt bitti) ve `transcript` (yazıya dökme
 * sonucu: `done` ya da `none`). **Metin dizine yazılmaz**; metin yalnız `<parça>.txt`'te. Bir kaydın durumu: transcript satırı yoksa `pending`.
 */
object AudioIndex {
    const val FILE = "audio.jsonl"
    const val RECORDING = "recording"
    const val TRANSCRIPT = "transcript"
    const val PENDING = "pending"
    const val DONE = "done"
    const val NONE = "none"
    /** Kayıt motoru (Android `MediaRecorder`, mono 16 kHz AAC) ve tanıyıcı (Android cihaz üstü `SpeechRecognizer`). */
    const val RECORDER = "android_media_recorder_aac16k"
    const val RECOGNIZER = "android_on_device"

    data class Entry(val day: String, val trip: String, val part: AudioPart, val startMs: Long, val endMs: Long, val reason: String,
                     val transcript: String = PENDING, val engine: String? = null, val lang: String? = null) {
        val durationS get() = ((endMs - startMs).coerceAtLeast(0) / 1000).toInt()
    }

    fun recording(trip: String, part: AudioPart, startMs: Long, endMs: Long, reason: String): JSONObject = JSONObject()
        .put("type", RECORDING).put("trip", trip).put("part", part.key).put("start_ms", startMs).put("end_ms", endMs)
        .put("duration_s", ((endMs - startMs).coerceAtLeast(0) / 1000).toInt()).put("reason", reason).put("engine", RECORDER)

    /** [status] `done` ya da `none`; [lang] denenen/başaran dil ya da null. Metin alanı yok. */
    fun transcript(trip: String, part: AudioPart, status: String, lang: String?, why: String? = null): JSONObject {
        require(status == DONE || status == NONE)
        return JSONObject().put("type", TRANSCRIPT).put("trip", trip).put("part", part.key).put("engine", RECOGNIZER)
            .put("lang", lang ?: JSONObject.NULL).put("transcript", status).also { j -> why?.let { j.put("why", it) } }
    }

    /** Bir günün satırları → kayıtlar (son transcript satırı geçerli); bozuk satır atlanır. */
    fun read(day: String, lines: Sequence<String>): List<Entry> {
        val recs = LinkedHashMap<String, Entry>()
        val texts = HashMap<String, JSONObject>()
        for (line in lines) {
            val j = runCatching { JSONObject(line) }.getOrNull() ?: continue
            val trip = j.optString("trip").takeIf { it.isNotEmpty() } ?: continue
            val part = AudioPart.of(j.optString("part")) ?: continue
            val k = "$trip:${part.key}"
            when (j.optString("type")) {
                RECORDING -> recs[k] = Entry(day, trip, part, j.optLong("start_ms"), j.optLong("end_ms"), j.optString("reason"))
                TRANSCRIPT -> texts[k] = j
            }
        }
        return recs.map { (k, e) ->
            texts[k]?.let { e.copy(transcript = it.optString("transcript", PENDING), engine = it.optString("engine").ifEmpty { null },
                lang = if (it.isNull("lang")) null else it.optString("lang")) } ?: e
        }
    }
}

/**
 * S48-8: ses dosyalarının düzeni: `<kök>/<YYYY-MM-DD>/audio.jsonl` ve `<kök>/<YYYY-MM-DD>/<sipariş>/<parça>.m4a|.txt`. Android'de kök
 * `noBackupFilesDir/audio`: gün kayıtlarının (`files/logs`) dışında, dolayısıyla dışa aktarma, ZIP, şifreli yedek, analiz, veri seti ve
 * 2 telefon yüklerine hiç girmez (hepsi `BackupFiles.logNames` izin listesiyle `files/logs`'tan okur). Saklama süresi dolan gün silinir.
 */
class AudioFiles(val root: File) {
    fun dayDir(day: String): File = File(root, checkedDay(day))
    fun tripDir(day: String, trip: String): File = File(dayDir(day), safe(trip))
    fun audio(day: String, trip: String, part: AudioPart): File = File(tripDir(day, trip), "${part.key}.m4a")
    fun text(day: String, trip: String, part: AudioPart): File = File(tripDir(day, trip), "${part.key}.txt")
    fun index(day: String): File = File(dayDir(day), AudioIndex.FILE)

    @Synchronized fun append(day: String, row: JSONObject) {
        val f = index(day); f.parentFile?.mkdirs(); f.appendText(row.toString() + "\n")
    }

    fun days(): List<String> = root.listFiles().orEmpty().filter { it.isDirectory && validDay(it.name) }.map { it.name }.sorted()
    fun entries(day: String): List<AudioIndex.Entry> = index(day).takeIf { it.isFile }?.useLines { AudioIndex.read(day, it).toList() } ?: emptyList()
    fun all(): List<AudioIndex.Entry> = days().flatMap { entries(it) }
    /** Bir siparişin kayıtları (ses dosyası duranlar), parça sırasıyla. */
    fun of(trip: String): List<AudioIndex.Entry> = all().filter { it.trip == trip && audio(it.day, it.trip, it.part).isFile }.sortedBy { it.part.ordinal }
    /** Yazıya dökülmeyi bekleyenler (ses dosyası duran). */
    fun pending(): List<AudioIndex.Entry> = all().filter { it.transcript == AudioIndex.PENDING && audio(it.day, it.trip, it.part).isFile }

    /** Saklama süresi dolan günleri siler; silinen günler. */
    @Synchronized fun prune(today: String, keepDays: Int): List<String> =
        AudioRetention.expired(days(), today, keepDays).onEach { File(root, it).deleteRecursively() }

    /** "Tümünü sil": yalnız gün klasörleri ve içleri (kökteki başka dosyaya dokunmaz). */
    @Synchronized fun deleteAll(): Int = days().count { File(root, it).deleteRecursively() }

    fun bytes(): Long = root.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    companion object {
        private val DAY = Regex("\\d{4}-\\d{2}-\\d{2}")
        fun validDay(d: String) = DAY.matches(d) && runCatching { LocalDate.parse(d) }.isSuccess
        fun checkedDay(d: String): String { require(validDay(d)) { "Invalid day" }; return d }
        /** Sipariş kimliği klasör adı olur: yalnız `[A-Za-z0-9_-]` (nokta, `/`, `..` yok), en çok 80 karakter. */
        fun safe(trip: String): String = trip.replace(Regex("[^A-Za-z0-9_-]"), "_").take(80).ifEmpty { "_" }
    }
}

/** S48-8: saklama kuralı (saf): bugünden [keepDays] günden eski günler silinir; geçersiz klasör adı hiç silinmez. */
object AudioRetention {
    fun expired(days: List<String>, today: String, keepDays: Int): List<String> {
        val limit = LocalDate.parse(today).minusDays(AudioSettings.retention(keepDays).toLong())
        return days.filter { AudioFiles.validDay(it) && LocalDate.parse(it).isBefore(limit) }
    }
}
