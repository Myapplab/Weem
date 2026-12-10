package com.kuryelog.logic.map.surface

import com.kuryelog.logic.map.graph.AtomicFile
import com.kuryelog.logic.map.graph.RoadGraph
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Onaylanmış bir pencerenin bir şeritteki aralığı ([fromM]–[toM], kenarın çizim yönünde metre); hız m/s, zamanlar monoton ms. */
class QualitySpan(
    val lane: String, val way: Long, val dir: Int, val name: String, val len: Double, val fromM: Double, val toM: Double,
    val rms: Double, val speed: Double, val peak: Double, val startMs: Long, val endMs: Long, val utc: Long, val leg: String, val day: String,
)

/** Ekran için sayılar: kesinleşen ve bekleyen metre, ölçülemeyen şerit, ölçeğin uç sokakları (ad boşsa way). */
class QualityStats(
    val finalM: Double = 0.0, val pendingM: Double = 0.0, val unmeasurable: Int = 0,
    val bestName: String? = null, val bestWay: Long = 0, val best: Double? = null,
    val worstName: String? = null, val worstWay: Long = 0, val worst: Double? = null,
)

/**
 * S48-6 yol kalitesi günlüğü `files/road-quality-v1/<profilId>.jsonl` (yalnız eklemeli; satır başına bir JSON, sırayla yeniden oynatılır).
 * Satırlar: geçiş (`c`, `lp`), şerit durumu (`s`, `p`, `t`, `x`; son satır geçerli), sıfırlama (`reset`). Puan saklanmaz.
 * Hücre 3 geçişte kesinleşir (ortanca), sonra bir daha ölçülmez; şerit 3 kez geçilince kalan hücreler kapanır (S6-2, E kuralı).
 * Bütün genel yöntemler eşzamanlı; dosya ilk kullanımda okunur.
 */
class QualityBook(private val file: File, private val nowMs: () -> Long = System::currentTimeMillis) {
    private class Lane(val key: String, val way: Long, val anchor: String, val dir: Int, var name: String, var len: Double) {
        var sections = ArrayList<QualitySection>()
        val pending = HashMap<Int, MutableList<CellPass>>()
        var passes = 0
        var tries = 0
        var unmeasurable = false
        var at = 0L
        fun finalized(cell: Int) = sections.any { cell in it }
        val cells get() = QualityGrid.count(len)
        val complete get() = (0 until cells).all { finalized(it) }
    }

    private class Contribution(val cell: Int, val overlap: Double, val rms: Double, val speed: Double, val peak: Double, val endMs: Long)

    private class OpenPass(val lane: String, val id: String, val leg: String, var name: String, var len: Double) {
        val parts = ArrayList<Contribution>()
        val crossed = HashSet<Int>()
        var lastMs = 0L
    }

    private val lanes = LinkedHashMap<String, Lane>()
    private val open = HashMap<String, OpenPass>()
    private val tracker = SurfacePassTracker()
    private val attempts = HashMap<String, Long>()
    private val out = StringBuilder()
    private var lastFlush = 0L
    private var loaded = false
    private var version = 0L
    private val listeners = ArrayList<() -> Unit>()
    private var cachedEnds: Pair<Long, QualityScale.Ends?>? = null
    private var cachedSummaries: Triple<Long, Any, List<SurfaceSummary>>? = null
    private var edgeIndex: Pair<RoadGraph, Map<Long, IntArray>>? = null

    /** Bu kitap [profileId] profilinin dosyası mı. */
    fun matches(profileId: String): Boolean = file.name == "$profileId.jsonl"

    /** Durum değişince (kesinleşen hücre, sıfırlama) çağrılır. */
    @Synchronized fun onChanged(l: () -> Unit) { listeners += l }

    // ---------------- sorgular ----------------

    /** Aralıkta kesinleşmemiş hücre var mı; ölçülemeyen şeritte false. */
    @Synchronized fun needs(lane: String, len: Double, fromM: Double, toM: Double): Boolean {
        load()
        val l = lanes[lane]
        if (l?.unmeasurable == true) return false
        if (l == null) return true
        val n = QualityGrid.count(len)
        val lo = min(fromM, toM); val hi = max(fromM, toM)
        val a = cellAt(lo, n); val b = cellAt(if (hi > lo) hi - 1e-6 else hi, n)
        return (a..b).any { !l.finalized(it) }
    }

    @Synchronized fun ends(): QualityScale.Ends? {
        load()
        cachedEnds?.let { if (it.first == version) return it.second }
        val e = QualityScale.ends(lanes.values.flatMap { l -> l.sections.map { it to it.meters(l.len) } })
        cachedEnds = version to e
        return e
    }

    val ends: QualityScale.Ends? get() = ends()

    val stats: QualityStats @Synchronized get() {
        load()
        var finalM = 0.0; var pendingM = 0.0; var x = 0
        for (l in lanes.values) {
            if (l.unmeasurable) x++
            for (s in l.sections) finalM += s.meters(l.len)
            for ((cell, list) in l.pending) if (list.isNotEmpty() && !l.finalized(cell) && cell < l.cells) pendingM += QualityGrid.length(cell, l.len)
        }
        val e = ends() ?: return QualityStats(finalM, pendingM, x)
        fun laneOf(v: Double) = lanes.values.firstOrNull { l -> l.sections.any { it.value == v && it.meters(l.len) >= QualityScale.END_MIN_M } }
        val b = laneOf(e.best); val w = laneOf(e.worst)
        return QualityStats(finalM, pendingM, x, b?.name, b?.way ?: 0, e.best, w?.name, w?.way ?: 0, e.worst)
    }

    /** Way → sokak adı (boş adlar yok); graf yüklenmeden sokak listesi için. */
    @Synchronized fun names(): Map<Long, String> {
        load()
        val m = HashMap<Long, String>()
        for (l in lanes.values) if (l.name.isNotEmpty()) m[l.way] = l.name
        return m
    }

    /** Şeridin kısımları (ekran için). */
    @Synchronized fun sectionsOf(lane: String): List<QualitySection> { load(); return lanes[lane]?.sections?.toList() ?: emptyList() }

    /** Bütün şeritler: anahtar, ad, uzunluk (ekran için). */
    @Synchronized fun lanes(): List<Triple<String, String, Double>> { load(); return lanes.values.map { Triple(it.key, it.name, it.len) } }

    /**
     * Kesinleşmiş kısımlar `SurfaceSummary` olarak (rota, harita, sokak listesi aynı tüketicileri kullanır). Şeridin kenarı: aynı OSM yolunda,
     * `edgeFrom` çapası eşleşen ve boyu ±2 m tutan kenar; yoksa (harita yenilendi) şerit atlanır. Geçersiz ölçekte güven 0 (rota ve harita kullanmaz).
     */
    @Synchronized fun summaries(g: RoadGraph, profile: SurfaceProfile): List<SurfaceSummary> {
        load()
        val tag = Triple(g, profile.id, profile.impactThreshold)
        cachedSummaries?.let { if (it.first == version && it.second == tag) return it.third }
        val index = edgeIndex?.takeIf { it.first === g }?.second ?: run {
            val m = HashMap<Long, ArrayList<Int>>()
            for (e in 0 until g.edgeCount) m.getOrPut(g.osmIdOf(e)) { ArrayList() }.add(e)
            m.mapValues { it.value.toIntArray() }.also { edgeIndex = g to it }
        }
        val e = ends()
        val valid = e?.valid == true
        val out = ArrayList<SurfaceSummary>()
        for (l in lanes.values) {
            if (l.sections.isEmpty()) continue
            val edge = index[l.way]?.firstOrNull { c ->
                val n = g.edgeFrom[c]
                SurfaceKey.anchor(g.nodeLat[n], g.nodeLon[n]) == l.anchor && kotlin.math.abs(g.edgeLen[c] - l.len) <= 2.0
            } ?: continue
            val edgeLen = g.edgeLen[edge].toDouble()
            for (s in l.sections) {
                val m0 = QualityGrid.start(s.from); val m1 = QualityGrid.end(s.to, l.len)
                val f = ((m0 + m1) / 2 / edgeLen).coerceIn(0.0, 1.0)
                val p = g.geometry(edge, f, f).firstOrNull() ?: continue
                val segLen = m1 - m0
                out += SurfaceSummary(
                    key = "${l.key}/${s.from}", way = l.way, direction = l.dir, segmentIndex = s.from, profile = profile.id,
                    score = if (valid) e!!.score(s.value) else 50.0, confidence = if (valid) 1.0 else 0.0, meters = segLen * QualityScale.PASSES, roughM = 0.0,
                    passes = QualityScale.PASSES, lastAt = l.at, rms = s.rms, accuracy = 0.0, impacts = 0, hardest = s.peak, lat = p.lat, lon = p.lon,
                    calibrated = e?.hard == true, segmentLength = segLen, segmentGridM = QualityScale.CELL_M, speed = s.kmh / 3.6,
                    confirmedShock = s.peak >= profile.impactThreshold,
                )
            }
        }
        cachedSummaries = Triple(version, tag, out)
        return out
    }

    // ---------------- yazımlar ----------------

    @Synchronized fun add(spans: List<QualitySpan>) {
        load()
        for (s in spans) {
            val lane = lane(s.lane, s.name, s.len) ?: continue
            val from = min(s.fromM, s.toM).coerceIn(0.0, s.len); val to = max(s.fromM, s.toM).coerceIn(0.0, s.len)
            if (to <= from) continue
            val id = tracker.pass(s.leg, s.lane, s.endMs, to - from, gridM = 50.0)
            var pass = open[s.lane]
            if (pass != null && pass.id != id) { close(pass); pass = null }
            if (pass == null) pass = OpenPass(s.lane, id, s.leg, s.name, s.len).also { open[s.lane] = it }
            pass.name = s.name; pass.len = s.len
            pass.lastMs = max(pass.lastMs, s.endMs)
            val n = QualityGrid.count(s.len)
            for (cell in cellAt(from, n)..cellAt(to, n)) {
                val overlap = min(to, QualityGrid.end(cell, s.len)) - max(from, QualityGrid.start(cell))
                if (overlap <= 0) continue
                if (lane.finalized(cell)) { pass.crossed += cell; continue }
                pass.parts += Contribution(cell, overlap, s.rms, s.speed, s.peak, s.endMs)
            }
        }
    }

    /** Yürüme/varış sınırı: açık geçişlerden [sinceMs] (ve [untilMs]) arası katkılar silinir; kapanmış geçişe dokunulmaz. */
    @Synchronized fun retract(leg: String, sinceMs: Long, untilMs: Long?) {
        for (p in open.values) if (p.leg == leg) p.parts.removeAll { it.endMs >= sinceMs && (untilMs == null || it.endMs <= untilMs) }
    }

    /** 30 sn katkısız açık geçişi kapatır; 30 sn'de bir diske yazar. */
    @Synchronized fun tick(monoMs: Long) {
        load()
        for (p in open.values.filter { monoMs - it.lastMs >= QualityScale.IDLE_MS }) close(p)
        if (out.isNotEmpty() && nowMs() - lastFlush >= QualityScale.IDLE_MS) flush()
    }

    @Synchronized fun closeAll() {
        load()
        for (p in open.values.toList()) close(p)
        flush()
    }

    /** Kapı şeritte sensörü açtı: deneme sayılır (şerit başına 10 dk'da en çok bir); 10 denemede 3 şerit geçişi yoksa "ölçülemiyor". */
    @Synchronized fun attempt(lane: String, name: String, len: Double, atMs: Long) {
        load()
        val last = attempts[lane]
        if (last != null && atMs - last < 10 * 60_000L) return
        val l = lane(lane, name, len) ?: return
        if (l.unmeasurable || l.complete) return
        attempts[lane] = atMs
        l.tries++
        if (l.tries >= QualityScale.MAX_TRIES && l.passes < QualityScale.PASSES) { l.unmeasurable = true; changed() }
        writeState(l)
    }

    /** "Bu sokağı yeniden ölç": `name:<ad>` ya da `way:<id>` anahtarlı sokağın bütün şeritleri silinir. Silinen şerit sayısı. */
    @Synchronized fun resetStreet(streetKey: String): Int {
        load()
        val n = applyReset(streetKey)
        line(JSONObject().put("v", 1).put("reset", streetKey).put("at", nowMs()))
        flush()
        if (n > 0) changed()
        return n
    }

    @Synchronized fun flush() {
        if (out.isEmpty()) { lastFlush = nowMs(); return }
        runCatching {
            file.parentFile?.mkdirs()
            FileOutputStream(file, true).use { it.write(out.toString().toByteArray(Charsets.UTF_8)); it.fd.sync() }
            out.setLength(0)
        }
        lastFlush = nowMs()
    }

    // ---------------- iç işler ----------------

    private fun cellAt(m: Double, n: Int) = floor(m / QualityScale.CELL_M).toInt().coerceIn(0, n - 1)

    private fun lane(key: String, name: String, len: Double): Lane? {
        lanes[key]?.let { if (name.isNotEmpty()) it.name = name; if (len > 0) it.len = len; return it }
        val (way, anchor, dir) = QualityGrid.parseLane(key) ?: return null
        return Lane(key, way, anchor, dir, name, len).also { lanes[key] = it }
    }

    private fun changed() {
        version++
        listeners.toList().forEach { runCatching { it() } }
    }

    private fun close(p: OpenPass) {
        open.remove(p.lane)
        val l = lanes[p.lane] ?: return
        val counted = ArrayList<Pair<Int, CellPass>>()
        for ((cell, parts) in p.parts.groupBy { it.cell }) {
            if (cell >= l.cells || l.finalized(cell)) continue
            val m = parts.sumOf { it.overlap }
            if (m < QualityScale.COVER * QualityGrid.length(cell, l.len)) continue
            val rms = sqrt(parts.sumOf { it.rms * it.rms * it.overlap } / m)
            val kmh = 3.6 * parts.sumOf { it.speed * it.overlap } / m
            if (kmh < QualityScale.PASS_MIN_KMH || kmh > QualityScale.PASS_MAX_KMH) continue
            counted += cell to CellPass(rms, kmh, parts.maxOf { it.peak })
        }
        val seen = p.crossed.size + counted.size
        val lanePass = seen >= QualityScale.LANE_COVER * l.cells
        if (counted.isEmpty() && !lanePass) return
        val at = nowMs()
        line(JSONObject().put("v", 1).put("k", l.key).put("n", p.name).put("len", p.len).put("at", at).put("lp", if (lanePass) 1 else 0)
            .put("c", JSONArray(counted.map { (c, v) -> JSONArray().put(c).put(v.rms).put(v.kmh).put(v.peak) })))
        val before = l.sections.size to l.sections.sumOf { it.to - it.from + 1 }
        val unmeasurableBefore = l.unmeasurable
        applyPass(l, counted, lanePass, at)
        if (lanePass || before != (l.sections.size to l.sections.sumOf { it.to - it.from + 1 }) || unmeasurableBefore != l.unmeasurable) {
            writeState(l); changed()
        }
    }

    /** Geçişi şeride uygular (canlı ve oynatmada aynı): bekleyene ekle, 3 geçişli hücreyi kesinleştir, şerit 3 kez geçildiyse kapat. */
    private fun applyPass(l: Lane, counted: List<Pair<Int, CellPass>>, lanePass: Boolean, at: Long) {
        l.at = max(l.at, at)
        for ((cell, v) in counted) {
            if (cell >= l.cells || l.finalized(cell)) continue
            val list = l.pending.getOrPut(cell) { ArrayList() }
            if (list.size < QualityScale.PASSES) list += v
        }
        if (lanePass) l.passes++
        settle(l)
    }

    private fun settle(l: Lane) {
        for (cell in l.pending.keys.sorted()) {
            val list = l.pending[cell] ?: continue
            if (list.size >= QualityScale.PASSES) { QualityScale.insert(l.sections, cell, QualityScale.decide(list), l.len); l.pending.remove(cell) }
        }
        if (l.passes >= QualityScale.PASSES) closeLane(l)
        if (l.tries >= QualityScale.MAX_TRIES && l.passes < QualityScale.PASSES) l.unmeasurable = true
    }

    /** E kuralı: geçişi olan hücre eldekilerin ortancasıyla kesinleşir; hiç geçişi olmayan en yakın kısma katılır (eşitlikte küçük indeks). */
    private fun closeLane(l: Lane) {
        for (cell in l.pending.keys.sorted()) {
            val list = l.pending[cell] ?: continue
            if (cell < l.cells && list.isNotEmpty() && !l.finalized(cell)) QualityScale.insert(l.sections, cell, QualityScale.decide(list), l.len)
        }
        l.pending.clear()
        if (l.sections.isEmpty()) return
        val original = l.sections.toList()
        val assign = HashMap<Int, MutableList<Int>>()
        for (cell in 0 until l.cells) {
            if (original.any { cell in it }) continue
            var bestIdx = -1; var bestDist = Int.MAX_VALUE
            original.forEachIndexed { i, s ->
                val d = if (cell < s.from) s.from - cell else cell - s.to
                if (d < bestDist) { bestDist = d; bestIdx = i }
            }
            assign.getOrPut(bestIdx) { ArrayList() }.add(cell)
        }
        if (assign.isEmpty()) return
        val next = ArrayList<QualitySection>()
        original.forEachIndexed { i, s ->
            val cells = assign[i]
            next += if (cells == null) s else QualitySection(min(s.from, cells.min()), max(s.to, cells.max()), s.value, s.rms, s.kmh, s.peak, s.filled + cells.size)
        }
        next.sortBy { it.from }
        QualityScale.mergeAll(next, l.len)
        l.sections = next
    }

    private fun applyReset(key: String): Int {
        val match: (Lane) -> Boolean = when {
            key.startsWith("name:") -> { l -> l.name == key.removePrefix("name:") }
            key.startsWith("way:") -> key.removePrefix("way:").toLongOrNull().let { id -> { l: Lane -> l.way == id } }
            else -> return 0
        }
        val gone = lanes.values.filter(match).map { it.key }
        gone.forEach { lanes.remove(it); open.remove(it); attempts.remove(it) }
        return gone.size
    }

    private fun stateJson(l: Lane): JSONObject = JSONObject().put("v", 1).put("k", l.key).put("n", l.name).put("len", l.len).put("at", max(l.at, 0L))
        .put("p", l.passes).put("t", l.tries).put("x", l.unmeasurable)
        .put("s", JSONArray(l.sections.map { JSONArray().put(it.from).put(it.to).put(it.value).put(it.rms).put(it.kmh).put(it.peak).put(it.filled) }))

    private fun writeState(l: Lane) = line(stateJson(l))

    private fun line(j: JSONObject) { out.append(j.toString()).append('\n') }

    // ---------------- oynatma ----------------

    private fun load() {
        if (loaded) return
        loaded = true
        if (!file.exists()) return
        var count = 0
        val bad = StringBuilder()
        runCatching {
            file.forEachLine(Charsets.UTF_8) { raw ->
                if (raw.isBlank()) return@forEachLine
                count++
                if (!replay(raw)) bad.append(raw).append('\n')
            }
        }
        if (bad.isNotEmpty()) runCatching {
            FileOutputStream(File(file.parentFile, file.name.removeSuffix(".jsonl") + ".unreadable.jsonl"), true).use { it.write(bad.toString().toByteArray(Charsets.UTF_8)) }
        }
        if (count > 3 * lanes.size + 1000) compact()
        version++
    }

    private fun replay(raw: String): Boolean = runCatching {
        val j = JSONObject(raw)
        if (j.optInt("v", 0) != 1) return false
        if (j.has("reset")) { applyReset(j.getString("reset")); return true }
        val key = j.getString("k")
        val len = j.getDouble("len")
        if (len <= 0 || !len.isFinite()) return false
        val l = lane(key, j.optString("n", ""), len) ?: return false
        val at = j.optLong("at", 0L)
        if (j.has("s")) {
            val arr = j.getJSONArray("s")
            val sections = ArrayList<QualitySection>()
            for (i in 0 until arr.length()) {
                val a = arr.getJSONArray(i)
                sections += QualitySection(a.getInt(0), a.getInt(1), a.getDouble(2), a.getDouble(3), a.getDouble(4), a.getDouble(5), a.getInt(6))
            }
            sections.sortBy { it.from }
            l.sections = sections
            l.passes = j.getInt("p"); l.tries = j.optInt("t", 0); l.unmeasurable = j.optBoolean("x", false); l.at = max(l.at, at)
            l.pending.keys.removeAll { l.finalized(it) }
        } else if (j.has("c")) {
            val arr = j.getJSONArray("c")
            val counted = ArrayList<Pair<Int, CellPass>>()
            for (i in 0 until arr.length()) {
                val a = arr.getJSONArray(i)
                counted += a.getInt(0) to CellPass(a.getDouble(1), a.getDouble(2), a.getDouble(3))
            }
            applyPass(l, counted, j.optInt("lp", 0) == 1, at)
        } else return false
        true
    }.getOrDefault(false)

    /** Şerit başına bir durum + (bekleyen varsa) bir geçiş satırı; atomik yeniden yazım. */
    private fun compact() {
        val sb = StringBuilder()
        for (l in lanes.values) {
            sb.append(stateJson(l).toString()).append('\n')
            val pend = l.pending.entries.sortedBy { it.key }.flatMap { (c, list) -> list.map { c to it } }
            if (pend.isNotEmpty()) sb.append(JSONObject().put("v", 1).put("k", l.key).put("n", l.name).put("len", l.len).put("at", l.at).put("lp", 0)
                .put("c", JSONArray(pend.map { (c, v) -> JSONArray().put(c).put(v.rms).put(v.kmh).put(v.peak) }))).append('\n')
        }
        runCatching { AtomicFile.write(file, sb.toString().toByteArray(Charsets.UTF_8)) }
    }
}
