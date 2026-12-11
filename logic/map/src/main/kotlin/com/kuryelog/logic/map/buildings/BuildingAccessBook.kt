package com.kuryelog.logic.map.buildings

import com.kuryelog.logic.map.geo.Geo
import com.kuryelog.logic.map.roads.RoadFiles
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.math.RoundingMode

/**
 * S48-12 bina erişimi defteri (saf; `files/map/buildings.v1.json`, [com.kuryelog.logic.map.surface.MarkStore] deseni): bina başına ilk cevabın noktası (5 ondalık),
 * son [MAX_ANSWERS] cevap ("scooter binaya girebildi mi?"), en çok [MAX_BUILDINGS] bina (en eski son cevaplı atılır). Adres metni, müşteri adı, sipariş kimliği yok.
 * Okunamayan dosya `damaged-<ms>` kopyası alınıp boş başlar. Rota maliyetine etkisi yok.
 */
class BuildingAccessBook(private val files: RoadFiles, private val nowMs: () -> Long = { System.currentTimeMillis() }) {
    enum class Access { YES, NO, MIXED }
    data class Answer(val atMs: Long, val ok: Boolean)
    data class Building(val key: String, val lat: Double, val lon: Double, val venue: Boolean, val answers: List<Answer>) {
        val lastAtMs: Long get() = answers.maxOfOrNull { it.atMs } ?: 0L
    }

    private val map = LinkedHashMap<String, Building>()
    private val rev = MutableStateFlow(0)
    val revision: StateFlow<Int> get() = rev

    init {
        val raw = files.read(FILE)
        if (!raw.isNullOrEmpty()) {
            val decoded = decode(raw)
            if (decoded == null) files.write("$FILE.damaged-${nowMs()}", raw) else decoded.forEach { map[it.key] = it }
        }
    }

    @get:Synchronized val buildings: List<Building> get() = map.values.toList()

    /** Cevap: [CELL_M] içindeki (ya da aynı hücredeki) binaya eklenir, yoksa yeni bina; [venue] bir kez true olunca kalır. */
    @Synchronized fun answer(lat: Double, lon: Double, ok: Boolean, venue: Boolean, atMs: Long) {
        val old = find(lat, lon)
        val b = if (old == null) Building(BuildingKey.of(lat, lon), round5(lat), round5(lon), venue, listOf(Answer(atMs, ok)))
            else old.copy(venue = old.venue || venue, answers = (old.answers + Answer(atMs, ok)).sortedBy { it.atMs }.takeLast(MAX_ANSWERS))
        map[b.key] = b
        while (map.size > MAX_BUILDINGS) map.remove(map.values.minByOrNull { it.lastAtMs }!!.key)
        write()
        rev.value = rev.value + 1
    }

    /** Son 3 cevabın çoğunluğu; eşitlik → [Access.MIXED]. Cevapsız → null. */
    fun access(b: Building): Access? {
        val last = b.answers.sortedBy { it.atMs }.takeLast(VOTE)
        if (last.isEmpty()) return null
        val yes = last.count { it.ok }
        val no = last.size - yes
        return when { yes > no -> Access.YES; no > yes -> Access.NO; else -> Access.MIXED }
    }

    /** [maxM] içindeki en yakın bina (kendi hücresi ve çevresi). */
    @Synchronized fun lookup(lat: Double, lon: Double, maxM: Double = LOOKUP_M): Building? {
        if (!lat.isFinite() || !lon.isFinite()) return null
        val r = Math.ceil(maxM / BuildingKey.CELL_M).toInt().coerceAtLeast(1)
        return BuildingKey.ring(lat, lon, r).mapNotNull { map[it] }
            .map { it to Geo.haversine(lat, lon, it.lat, it.lon) }.filter { it.second <= maxM }.minByOrNull { it.second }?.first
    }

    /** Kutudaki binalar (en yeni cevaplı önce, en çok [limit]). */
    @Synchronized fun inBox(south: Double, west: Double, north: Double, east: Double, limit: Int = 150): List<Building> =
        map.values.filter { it.lat in south..north && it.lon in west..east }.sortedByDescending { it.lastAtMs }.take(limit)

    /** Sorulsun mu: aynı bina son [RECENT_MS] içinde cevaplandıysa hayır; son 3 cevap aynı ve en yenisi [SETTLED_MS]'den yeniyse hayır. */
    @Synchronized fun shouldAsk(lat: Double, lon: Double, nowMs: Long): Boolean {
        val b = find(lat, lon) ?: return true
        val last = b.answers.sortedBy { it.atMs }
        val newest = last.lastOrNull()?.atMs ?: return true
        if (nowMs - newest < RECENT_MS) return false
        val vote = last.takeLast(VOTE)
        if (vote.size == VOTE && vote.all { it.ok == vote[0].ok } && nowMs - newest < SETTLED_MS) return false
        return true
    }

    /** Aynı bina: aynı hücre ya da [BuildingKey.CELL_M] içindeki en yakın. */
    private fun find(lat: Double, lon: Double): Building? = map[BuildingKey.of(lat, lon)] ?: lookup(lat, lon, BuildingKey.CELL_M)

    private fun write() = files.write(FILE, encode(map.values))

    companion object {
        const val FILE = "buildings.v1.json"
        const val MAX_ANSWERS = 5
        const val MAX_BUILDINGS = 2_000
        const val VOTE = 3
        const val LOOKUP_M = 30.0
        const val RECENT_MS = 6 * 3_600_000L
        const val SETTLED_MS = 30 * 86_400_000L

        private fun round5(x: Double) = BigDecimal(x).setScale(5, RoundingMode.HALF_EVEN).toDouble()

        fun encode(list: Collection<Building>): String = JSONObject().put("v", 1).put("buildings", JSONArray().also { a ->
            for (b in list) a.put(
                JSONObject().put("k", b.key).put("lat", b.lat).put("lon", b.lon).put("venue", b.venue)
                    .put("a", JSONArray().also { x -> for (an in b.answers) x.put(JSONObject().put("t", an.atMs).put("ok", an.ok)) }),
            )
        }).toString()

        /** Bozuk ya da tanınmayan sürüm → null; eksik alanlı bina atlanır. */
        fun decode(raw: String): List<Building>? = try {
            val j = JSONObject(raw)
            if (j.optInt("v") != 1) null else {
                val a = j.optJSONArray("buildings") ?: JSONArray()
                (0 until a.length()).mapNotNull { i ->
                    val o = a.optJSONObject(i) ?: return@mapNotNull null
                    val key = o.optString("k").takeIf { it.startsWith("b:") } ?: return@mapNotNull null
                    val lat = (o.opt("lat") as? Number)?.toDouble() ?: return@mapNotNull null
                    val lon = (o.opt("lon") as? Number)?.toDouble() ?: return@mapNotNull null
                    val ans = o.optJSONArray("a") ?: JSONArray()
                    val answers = (0 until ans.length()).mapNotNull { k ->
                        val x = ans.optJSONObject(k) ?: return@mapNotNull null
                        val t = (x.opt("t") as? Number)?.toLong() ?: return@mapNotNull null
                        Answer(t, x.optBoolean("ok"))
                    }
                    Building(key, lat, lon, o.optBoolean("venue"), answers.sortedBy { it.atMs }.takeLast(MAX_ANSWERS))
                }
            }
        } catch (e: Exception) {
            null
        }
    }
}
