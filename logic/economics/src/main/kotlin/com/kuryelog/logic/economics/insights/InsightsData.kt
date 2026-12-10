package com.kuryelog.logic.economics.insights

import com.kuryelog.logic.core.DailyRecords
import com.kuryelog.logic.core.KuryelogPrefs
import com.kuryelog.logic.core.LogStore
import com.kuryelog.logic.core.LogTime
import com.kuryelog.logic.economics.DayReport
import com.kuryelog.logic.economics.DaySummaries
import com.kuryelog.logic.economics.NetSettings
import com.kuryelog.logic.economics.OfferScorePage
import com.kuryelog.logic.orders.OnlineSessions
import com.kuryelog.logic.orders.OrderFlow
import com.kuryelog.logic.orders.OrderHistory
import com.kuryelog.logic.orders.OrdersSource
import com.kuryelog.logic.orders.TripRecord
import org.json.JSONObject
import java.io.File
import java.time.LocalDate
import java.time.ZoneId

// S47 C0 — "Analiz" sayfasının ortak, salt okunur veri katmanı. Hiçbir şey yazmaz; müşteri adı/telefonu bu katmandan çıkan hiçbir
// değere (GpsPoint, DayFacts dışında TripRecord'un kendisi) eklenmez. Kartları C1a/C3a/C4/C5 doldurur (PeriodReport, PlatformCompare,
// RestaurantWaits); yalnız kendi dosyalarına dokunurlar.

/** `gps.csv` satırı (`t,lat,lon,acc_m,speed_ms,bearing,alt_m`). [accM] ölçülmediyse (dosyada 0) null; [speedMs] negatif/okunamazsa null. */
data class GpsPoint(val atMs: Long, val lat: Double, val lon: Double, val accM: Double?, val speedMs: Double?)

/** Günün saat dilimleri (yerel saat): sabah 07–11, öğle 11–15, öğleden sonra 15–19, akşam 19–23, gece 23–07. */
enum class HourBlock(val from: Int, val to: Int) {
    MORNING(7, 11), NOON(11, 15), AFTERNOON(15, 19), EVENING(19, 23), NIGHT(23, 7);

    /** "07–11", … , "23–07". Saat aralıkları dilden bağımsızdır; [tl] imzası diğer kart etiketleriyle aynı kalsın diye alınır. */
    @Suppress("UNUSED_PARAMETER")
    fun label(tl: (String, String) -> String): String = String.format(java.util.Locale.US, "%02d–%02d", from, to)

    companion object {
        /** [hour] 0–23 (yerel saat). Aralık dışı değer 24'e göre sarılır. */
        fun of(hour: Int): HourBlock {
            val h = ((hour % 24) + 24) % 24
            return values().first { b -> if (b.from < b.to) h in b.from until b.to else h >= b.from || h < b.to }
        }
    }
}

enum class Period { WEEK, MONTH }

/**
 * Analiz sayfasının okuduğu her şey, tek arayüzde (testte sahte, Android'de [LogInsightsSource]). Günler `yyyy-MM-dd` ve [zone]
 * saat dilimindedir; hiçbir üye yazmaz.
 */
interface InsightsSource {
    fun zone(): ZoneId
    fun nowMs(): Long
    fun today(): String
    /** Kayıt günleri (arşivlenenler dahil), yeni → eski ([DailyRecords]). */
    fun days(): List<String>
    /** Saklı + canlı siparişler; canlı kopya saklıyı ezer ([OrderHistory.days] kuralı). Platform süzgeci uygulanmamıştır. */
    fun trips(): List<TripRecord>
    /** `online-sessions.jsonl` (v1 ve v2); bugünde açık oturumlar da vardır. */
    fun online(day: String): List<OnlineSessions.Closed>
    /**
     * `events.jsonl` vardiyaları, günün klasörüne `shift_end` yazılan gün sayılır (gece yarısını aşan vardiya başladığı günü değil biten günü
     * etiketler; `OrdersSource.shiftMinutes` ile aynı). Açık vardiya yalnız bugünde, [nowMs]'e kadar.
     */
    fun shiftSpans(day: String): List<LongRange>
    fun shiftKm(day: String): Double
    /** `economics-energy.jsonl`; bozuk satır atlanır. */
    fun energyRows(day: String): List<JSONObject>
    /** `gps.csv`; bozuk satır atlanır, dosya yoksa boş. Dosyayı tembel okur. */
    fun gps(day: String): Sequence<GpsPoint>
    fun prices(): NetSettings.Prices
}

/** Dosya ve tercihlerden okuyan [InsightsSource]; siparişler/oturumlar/vardiya km'si için [orders] kaynağını kullanır. */
class LogInsightsSource(private val orders: OrdersSource, private val log: LogStore, private val prefs: KuryelogPrefs.Values) : InsightsSource {
    override fun zone(): ZoneId = orders.zone()
    override fun nowMs(): Long = orders.nowMs()
    override fun today(): String = orders.today()
    override fun days(): List<String> = orders.recordDays().map { it.date }

    override fun trips(): List<TripRecord> {
        val byId = LinkedHashMap<String, TripRecord>()
        (orders.stored() + orders.live()).forEach { byId[it.id] = it }
        return byId.values.toList()
    }

    override fun online(day: String): List<OnlineSessions.Closed> =
        if (day == today()) orders.onlineToday()
        else rows(day, OrderFlow.ONLINE_SESSIONS_FILE).mapNotNull { runCatching { OnlineSessions.closed(it) }.getOrNull() }.sortedBy { it.startAt }

    override fun shiftSpans(day: String): List<LongRange> {
        val spans = ArrayList<LongRange>()
        var started: Long? = null
        for (j in rows(day, EVENTS_FILE)) when (j.optString("type")) {
            "shift_start" -> started = LogTime.parseTs(j.optString("t")).takeIf { it > 0 } ?: started
            "shift_end" -> {
                val end = LogTime.parseTs(j.optString("t")).takeIf { it > 0 }
                val min = if (j.has("min") && !j.isNull("min")) j.optDouble("min", Double.NaN).takeIf { it.isFinite() && it >= 0 } else null
                val start = if (end != null && min != null) end - Math.round(min * 60_000.0) else started
                if (end != null && start != null && start <= end) spans += start..end
                started = null
            }
        }
        if (day == today() && KuryelogPrefs.shiftOn(prefs)) {
            val now = nowMs()
            val start = prefs.getLong(KuryelogPrefs.SHIFT_START, 0L).takeIf { it > 0 } ?: started
            if (start != null && start <= now) spans += start..now
        }
        return spans
    }

    override fun shiftKm(day: String): Double = orders.shiftKm(day)
    override fun energyRows(day: String): List<JSONObject> = DaySummaries(log, prefs).energyRows(day)

    override fun gps(day: String): Sequence<GpsPoint> = sequence {
        val f = try { File(log.dayDir(day), GPS_FILE) } catch (e: Exception) { return@sequence }
        if (!f.isFile) return@sequence
        val reader = try { f.bufferedReader() } catch (e: Exception) { return@sequence }
        reader.use { r ->
            while (true) {
                val line = try { r.readLine() } catch (e: Exception) { null } ?: break
                parseGps(line)?.let { yield(it) }
            }
        }
    }

    override fun prices(): NetSettings.Prices = NetSettings.read(prefs)

    private fun rows(day: String, name: String): List<JSONObject> = try {
        val f = File(log.dayDir(day), name)
        if (!f.exists()) emptyList() else f.useLines { s -> s.mapNotNull { runCatching { JSONObject(it) }.getOrNull() }.toList() }
    } catch (e: Exception) { emptyList() }

    companion object {
        const val GPS_FILE = "gps.csv"
        private const val EVENTS_FILE = "events.jsonl"

        /** Bir `gps.csv` satırı; başlık, boş ve bozuk satır, okunamayan saat/konum null. */
        fun parseGps(line: String): GpsPoint? {
            val p = line.trim().split(',')
            if (p.size < 3) return null
            val at = LogTime.parseTs(p[0].trim()).takeIf { it > 0 } ?: return null
            val lat = p[1].trim().toDoubleOrNull()?.takeIf { it.isFinite() && it in -90.0..90.0 } ?: return null
            val lon = p[2].trim().toDoubleOrNull()?.takeIf { it.isFinite() && it in -180.0..180.0 } ?: return null
            val acc = p.getOrNull(3)?.trim()?.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 }
            val speed = p.getOrNull(4)?.trim()?.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 }
            return GpsPoint(at, lat, lon, acc, speed)
        }
    }
}

/** Bir günün okunmuş gerçekleri. [trips]: o gün kabul edilen Wolt/Bolt siparişleri (teslim edilmeyenler dahil), [report]: net/enerji raporu. */
data class DayFacts(
    val date: String,
    val trips: List<TripRecord>,
    val online: List<OnlineSessions.Closed>,
    val shiftSpans: List<LongRange>,
    val shiftKm: Double,
    val report: DayReport,
) {
    /** Vardiyaların toplam dakikası. */
    val shiftMin: Double get() = shiftSpans.sumOf { (it.last - it.first).coerceAtLeast(0L) / 60_000.0 }
}

object InsightsFacts {
    /** [from]..[to] (dahil, eski → yeni) her gün için bir [DayFacts]; verisi olmayan gün de vardır (boş listeler, sıfır rapor). */
    fun days(src: InsightsSource, from: LocalDate, to: LocalDate): List<DayFacts> = days(src, tripsByDay(src), from, to)

    /** Wolt/Bolt siparişleri günlere bölünmüş ([OrderHistory.days]: canlı saklıyı ezer, gün = kabul anının yerel günü). */
    internal fun tripsByDay(src: InsightsSource): Map<String, OrderHistory.Day> {
        val zone = src.zone()
        return OrderHistory.days(src.trips(), emptyList(), null, OfferScorePage::platform) { LogTime.day(it, zone) }.associateBy { it.date }
    }

    internal fun days(src: InsightsSource, byDay: Map<String, OrderHistory.Day>, from: LocalDate, to: LocalDate): List<DayFacts> {
        if (to.isBefore(from)) return emptyList()
        val prices = src.prices()
        val out = ArrayList<DayFacts>()
        var d = from
        while (!d.isAfter(to)) {
            val date = d.toString()
            val day = byDay[date] ?: OrderHistory.Day(date, emptyList())
            out += DayFacts(date, day.trips, src.online(date), src.shiftSpans(date), src.shiftKm(date), DayReport.build(day, src.energyRows(date), prices))
            d = d.plusDays(1)
        }
        return out
    }
}
