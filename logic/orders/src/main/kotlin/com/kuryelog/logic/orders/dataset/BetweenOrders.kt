package com.kuryelog.logic.orders.dataset

import com.kuryelog.logic.core.HomeShift
import com.kuryelog.logic.core.WeatherNow
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.ZoneId

/**
 * S48-11 siparişler arası kayıt (saf durum makinesi; MAP.md 13, `between.jsonl`): bir satır = bir "boş" aralık, sipariş bitişi (ya da vardiya başı) → sonraki
 * kabul (ya da vardiya sonu / tik boşluğu / süreç ölümü). Satırda müşteri adı, telefon, adres metni, restoran adı, `tripId` yok; konum 5 ondalık, ev çevresi
 * ([HOME_MASK_M]) ize girmez ve başlangıç/bitiş 3 ondalığa yuvarlanır. Satır bitiş gününün klasörüne yazılır. Çağıran saniyelik tikte [tick]'i çağırır (tek kilit).
 */
class BetweenOrders(private val zone: () -> ZoneId = { ZoneId.systemDefault() }) {
    data class Fix(val atMs: Long, val lat: Double, val lon: Double, val accuracyM: Double, val speedMps: Double?)

    /** Bir tikin girdisi. [online] "wolt" / "bolt"; [offersSeen] süreçteki kümülatif teklif sayısı (platform → adet); [home] ev noktası ya da null. */
    data class Sample(
        val wallMs: Long, val monoNs: Long, val busy: Boolean, val online: Set<String>, val fix: Fix?, val boostPct: Double?, val weather: WeatherNow?,
        val returningHome: Boolean, val offersSeen: Map<String, Int>, val home: Pair<Double, Double>?, val shiftStartMs: Long? = null,
    )

    /** Son biten sipariş: [kind] `delivered|delivered_unverified|cancelled|unconfirmed`, [platform] "wolt" / "bolt" ya da null. */
    data class Ended(val kind: String, val atMs: Long, val platform: String?)

    private class Open(val fromMs: Long, val startEvent: String, val prevPlatform: String?) {
        var start: DoubleArray? = null
        var startMasked = false
        var end: DoubleArray? = null
        var endMasked = false
        var anchor: DoubleArray? = null
        var km = 0.0
        var movingMs = 0L
        var waitMs = 0L
        val onlineMs = linkedMapOf("wolt" to 0L, "bolt" to 0L)
        var offlineMs = 0L
        var offersStart: Map<String, Int>? = null
        var offersEnd: Map<String, Int> = emptyMap()
        var boostSeen = false
        var boostStart: Double? = null
        var boostEnd: Double? = null
        var boostMax: Double? = null
        var weather: WeatherNow? = null
        var returning = false
        var homeSkipped = false
        val track = TrackThinner()
    }

    private var open: Open? = null
    private var lastTick: Long? = null
    /** Bu ana kadar biten aralıklar yazıldı: daha eski [Ended] yeniden aralık açmaz (çakışma yok). */
    private var usedUntil = Long.MIN_VALUE
    private var hadInterval = false

    val isOpen: Boolean get() = open != null

    /** Tik: (gün, satır) ya da null. [accepted] kabul edilen teklifin [DatasetContract.offer] satırı (busy iken) ya da null. */
    fun tick(s: Sample, lastEnded: Ended?, accepted: JSONObject?): Pair<String, JSONObject>? {
        val prev = lastTick
        lastTick = s.wallMs
        var row: Pair<String, JSONObject>? = null
        var cur = open
        if (cur != null && prev != null && s.wallMs - prev > GAP_MS) {
            row = finish(cur, prev, "gap", null, s.wallMs, s.monoNs)
            cur = null
        }
        if (cur == null) {
            if (!s.busy) {
                cur = begin(s, lastEnded, afterGap = row != null)
                open = cur
                observe(cur, s, 0)
            }
            return row
        }
        val dt = if (prev == null) 0L else (s.wallMs - prev).coerceIn(0L, MAX_TICK_MS)
        observe(cur, s, dt)
        return if (s.busy) finish(cur, s.wallMs, "accepted", accepted, s.wallMs, s.monoNs) else null
    }

    /** Vardiya sonu: açık aralık `shift_end` ile kapanır; durum sıfırlanır. */
    fun shiftEnd(wallMs: Long, monoNs: Long): Pair<String, JSONObject>? {
        val row = open?.let { finish(it, maxOf(wallMs, it.fromMs), "shift_end", null, wallMs, monoNs) }
        open = null
        lastTick = null
        hadInterval = false
        usedUntil = maxOf(usedUntil, wallMs)
        return row
    }

    /** Açık aralığın kalıcı durumu (yoksa null: dosya silinir). */
    fun encode(): String? {
        val o = open ?: return null
        fun arr(a: DoubleArray?): Any = a?.let { JSONArray().put(it[0]).put(it[1]) } ?: JSONObject.NULL
        val (gap, step, truncated) = o.track.state()
        val pts = JSONArray()
        for ((la, lo, at) in o.track.points) pts.put(JSONArray().put(la).put(lo).put(at))
        return JSONObject().put("v", 1).put("fromMs", o.fromMs).put("startEvent", o.startEvent).put("prevPlatform", o.prevPlatform ?: JSONObject.NULL)
            .put("start", arr(o.start)).put("startMasked", o.startMasked).put("end", arr(o.end)).put("endMasked", o.endMasked).put("anchor", arr(o.anchor))
            .put("km", o.km).put("movingMs", o.movingMs).put("waitMs", o.waitMs).put("onlineMs", JSONObject(o.onlineMs as Map<*, *>)).put("offlineMs", o.offlineMs)
            .put("offersStart", o.offersStart?.let { JSONObject(it as Map<*, *>) } ?: JSONObject.NULL).put("offersEnd", JSONObject(o.offersEnd as Map<*, *>))
            .put("boostSeen", o.boostSeen).put("boostStart", o.boostStart ?: JSONObject.NULL).put("boostEnd", o.boostEnd ?: JSONObject.NULL)
            .put("boostMax", o.boostMax ?: JSONObject.NULL).put("weather", o.weather?.toJson() ?: JSONObject.NULL).put("returning", o.returning)
            .put("homeSkipped", o.homeSkipped).put("trackGapMs", gap).put("trackStepM", step).put("trackTruncated", truncated).put("track", pts)
            .put("lastTick", lastTick ?: o.fromMs).put("usedUntil", usedUntil).toString()
    }

    /** Süreç açılışı: [encode] edilmiş açık aralık `gap` ile (bitiş = son tik, sansürlü, iz korunur) kapanır; bozuk/boş → null. */
    fun restore(raw: String?, wallMs: Long, monoNs: Long): Pair<String, JSONObject>? {
        val j = raw?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return null
        if (j.optInt("v") != 1) return null
        return runCatching {
            fun arr(k: String): DoubleArray? = j.optJSONArray(k)?.let { doubleArrayOf(it.getDouble(0), it.getDouble(1)) }
            fun num(k: String): Double? = if (j.isNull(k)) null else j.getDouble(k)
            fun counts(o: JSONObject?): Map<String, Int>? = o?.let { x -> x.keys().asSequence().associateWith { x.getInt(it) } }
            val o = Open(j.getLong("fromMs"), j.getString("startEvent"), if (j.isNull("prevPlatform")) null else j.getString("prevPlatform"))
            o.start = arr("start"); o.startMasked = j.optBoolean("startMasked"); o.end = arr("end"); o.endMasked = j.optBoolean("endMasked")
            o.anchor = arr("anchor"); o.km = j.optDouble("km", 0.0); o.movingMs = j.optLong("movingMs"); o.waitMs = j.optLong("waitMs")
            j.optJSONObject("onlineMs")?.let { m -> for (k in o.onlineMs.keys.toList()) o.onlineMs[k] = m.optLong(k) }
            o.offlineMs = j.optLong("offlineMs"); o.offersStart = counts(j.optJSONObject("offersStart")); o.offersEnd = counts(j.optJSONObject("offersEnd")).orEmpty()
            o.boostSeen = j.optBoolean("boostSeen"); o.boostStart = num("boostStart"); o.boostEnd = num("boostEnd"); o.boostMax = num("boostMax")
            o.weather = j.optJSONObject("weather")?.let { WeatherNow.parse(it) }; o.returning = j.optBoolean("returning"); o.homeSkipped = j.optBoolean("homeSkipped")
            val pts = j.optJSONArray("track") ?: JSONArray()
            o.track.restore(j.optLong("trackGapMs", 10_000), j.optDouble("trackStepM", 25.0), j.optBoolean("trackTruncated"),
                (0 until pts.length()).map { i -> pts.getJSONArray(i).let { Triple(it.getDouble(0), it.getDouble(1), it.getLong(2)) } })
            usedUntil = maxOf(usedUntil, j.optLong("usedUntil", Long.MIN_VALUE))
            val last = maxOf(j.optLong("lastTick", o.fromMs), o.fromMs)
            open = null
            lastTick = null
            hadInterval = true
            finish(o, last, "gap", null, wallMs, monoNs)
        }.getOrNull()
    }

    private fun begin(s: Sample, lastEnded: Ended?, afterGap: Boolean): Open {
        val ended = lastEnded?.takeIf { it.atMs > usedUntil && s.wallMs - it.atMs in 0..ENDED_FRESH_MS && it.kind in START_KINDS }
        if (ended != null) return Open(ended.atMs, ended.kind, ended.platform)
        val midShift = s.shiftStartMs != null && s.wallMs - s.shiftStartMs > GAP_MS
        return Open(s.wallMs, if (afterGap || hadInterval || midShift) "restart" else "shift_start", null)
    }

    private fun observe(o: Open, s: Sample, dt: Long) {
        if (s.online.isEmpty()) o.offlineMs += dt
        for (p in s.online) if (p in o.onlineMs) o.onlineMs[p] = o.onlineMs.getValue(p) + dt
        if (o.offersStart == null) o.offersStart = s.offersSeen
        o.offersEnd = s.offersSeen
        if (!o.boostSeen) {
            o.boostSeen = true
            o.boostStart = s.boostPct
            o.weather = s.weather?.takeIf { s.wallMs - it.fetchedAtMs in 0..DatasetRecorder.MAX_WEATHER_AGE_MS }
        }
        o.boostEnd = s.boostPct
        s.boostPct?.let { b -> o.boostMax = maxOf(o.boostMax ?: b, b) }
        if (s.returningHome) o.returning = true
        val f = s.fix?.takeIf { valid(it, s.wallMs) }
        if (f == null) return
        val nearHome = s.home?.let { HomeShift.distM(it.first, it.second, f.lat, f.lon) <= HOME_MASK_M } == true
        val p = doubleArrayOf(f.lat, f.lon)
        if (o.start == null) { o.start = p; o.startMasked = nearHome }
        o.end = p
        o.endMasked = nearHome
        if (nearHome) o.homeSkipped = true else o.track.add(maxOf(f.atMs, o.fromMs), f.lat, f.lon)
        val a = o.anchor
        var d: Double? = null
        if (a == null) o.anchor = p
        else {
            d = HomeShift.distM(a[0], a[1], f.lat, f.lon)
            if (d > JUMP_M) o.anchor = p
            else if (d >= ANCHOR_M) { o.km += d; o.anchor = p }
        }
        val still = f.speedMps?.let { it < STILL_MPS } ?: (d == null || d < ANCHOR_M)
        if (still) o.waitMs += dt else o.movingMs += dt
    }

    private fun valid(f: Fix, now: Long) = f.accuracyM in 0.0..MAX_ACCURACY_M && now - f.atMs in -5_000L..30_000L &&
        f.lat.isFinite() && f.lon.isFinite() && f.lat in -90.0..90.0 && f.lon in -180.0..180.0

    private fun finish(o: Open, toMs: Long, endEvent: String, accepted: JSONObject?, wallMs: Long, monoNs: Long): Pair<String, JSONObject> {
        open = null
        hadInterval = true
        usedUntil = maxOf(usedUntil, toMs)
        val z = zone()
        val at = Instant.ofEpochMilli(o.fromMs).atZone(z)
        fun point(a: DoubleArray?, masked: Boolean): Any = when {
            a == null -> JSONObject.NULL
            masked -> DatasetContract.point(a[0], a[1]) ?: JSONObject.NULL
            else -> JSONObject().put("lat", round(a[0], 5)).put("lon", round(a[1], 5))
        }
        val track = JSONArray()
        for ((la, lo, t) in o.track.points) track.put(JSONArray().put(round(la, 5)).put(round(lo, 5)).put(((t - o.fromMs) / 1000).coerceAtLeast(0)))
        val offers = JSONObject()
        for (p in listOf("wolt", "bolt")) offers.put(p, ((o.offersEnd[p] ?: 0) - (o.offersStart?.get(p) ?: 0)).coerceAtLeast(0))
        val boost = if (o.boostMax == null) JSONObject.NULL else JSONObject().put("startPct", o.boostStart ?: JSONObject.NULL)
            .put("endPct", o.boostEnd ?: JSONObject.NULL).put("maxPct", o.boostMax)
        val w = o.weather
        val weather = if (w == null) JSONObject.NULL else JSONObject().put("temperatureC", w.tempC ?: JSONObject.NULL).put("windKmh", w.windKmh ?: JSONObject.NULL)
            .put("rainMm", w.rainMm ?: JSONObject.NULL).put("fetchedAtMs", w.fetchedAtMs)
        val next = if (endEvent != "accepted" || accepted == null) JSONObject.NULL else JSONObject().also { n ->
            for (k in listOf("offerKey", "platform", "feeAzn", "platformKm", "pickup", "dropoff", "pickupZone", "dropoffZone")) n.put(k, accepted.opt(k) ?: JSONObject.NULL)
            n.put("boostPct", accepted.optJSONObject("shown")?.opt("boostPct") ?: JSONObject.NULL)
        }
        val flags = JSONObject().put("start", if (o.start == null) "unavailable" else "gps_precise").put("end", if (o.end == null) "unavailable" else "gps_precise")
            .put("track", if (track.length() == 0) "unavailable" else "gps_precise").put("weather", if (w == null) "unavailable" else "existing_weather_cache")
            .put("boost", if (o.boostMax == null) "unavailable" else "wolt_plan").put("next", if (next == JSONObject.NULL) "unavailable" else "feed_v2")
        val row = DatasetContract.common(wallMs, monoNs).put("kind", "between").put("betweenId", "btw-${o.fromMs}").put("fromMs", o.fromMs).put("toMs", toMs)
            .put("durationMs", toMs - o.fromMs).put("startEvent", o.startEvent).put("endEvent", endEvent).put("censored", endEvent != "accepted")
            .put("dayOfWeek", at.dayOfWeek.value).put("hourBlockStart", hourBlock(at.hour * 60.0 + at.minute + at.second / 60.0))
            .put("localStart", String.format(java.util.Locale.ROOT, "%02d:%02d", at.hour, at.minute)).put("timezone", z.id)
            .put("start", point(o.start, o.startMasked)).put("end", point(o.end, o.endMasked)).put("track", track).put("trackTruncated", o.track.truncated)
            .put("homeMasked", o.homeSkipped || o.startMasked || o.endMasked).put("kmRidden", round(o.km / 1000.0, 3))
            .put("movingMs", o.movingMs).put("waitMs", o.waitMs).put("onlineMs", JSONObject().put("wolt", o.onlineMs["wolt"]).put("bolt", o.onlineMs["bolt"]))
            .put("offlineMs", o.offlineMs).put("offersSeen", offers).put("boost", boost).put("weather", weather)
            .put("purpose", if (o.returning) "returning_home" else "free").put("prevPlatform", o.prevPlatform ?: JSONObject.NULL).put("next", next)
            .put("field_sources", flags)
        return DatasetContract.day(toMs, z) to row
    }

    companion object {
        const val FILE = "between.jsonl"
        const val OPEN_FILE = ".between-open.json"
        /** İki tik arası bundan uzunsa aralık `gap` ile kapanır. */
        const val GAP_MS = 120_000L
        /** Süre sayımında bir tik en çok bu kadar sayılır. */
        const val MAX_TICK_MS = 5_000L
        /** Son biten sipariş bundan yeniyse aralık onun bitişinden başlar ([com.kuryelog.logic.core.TripStages.ENDED_KEEP_MS]). */
        const val ENDED_FRESH_MS = 600_000L
        const val MAX_ACCURACY_M = 65.0
        const val HOME_MASK_M = 150.0
        const val ANCHOR_M = 10.0
        const val JUMP_M = 500.0
        const val STILL_MPS = 1.0
        private val START_KINDS = setOf("delivered", "delivered_unverified", "cancelled", "unconfirmed")

        /** `OfferGeo.HOUR_BLOCKS` ile aynı (`:orders` `:economics`'e bağlanamaz; `BetweenHourBlockTest` eşitliği denetler). */
        private val HOUR_BLOCKS = listOf(Triple("B0", 0, 480), Triple("B1", 480, 705), Triple("B2", 705, 900), Triple("B3", 900, 1080),
            Triple("B4", 1080, 1290), Triple("B5", 1290, 1440))

        fun hourBlock(minuteOfDay: Double): String {
            val m = ((minuteOfDay % 1440.0) + 1440.0) % 1440.0
            for ((b, lo, hi) in HOUR_BLOCKS) if (lo <= m && m < hi) return b
            return "B0"
        }

        private fun round(x: Double, digits: Int) = BigDecimal(x).setScale(digits, RoundingMode.HALF_EVEN).toDouble()
    }
}
