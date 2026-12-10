package com.kuryelog.app.economics

import android.content.Context
import android.os.SystemClock
import com.kuryelog.app.core.Shift
import com.kuryelog.app.core.Store
import com.kuryelog.app.orders.Orders
import com.kuryelog.logic.economics.insights.EarningsHeat
import com.kuryelog.logic.economics.insights.HeatStat
import com.kuryelog.logic.economics.insights.InsightsFacts
import com.kuryelog.logic.economics.insights.LogInsightsSource
import com.kuryelog.logic.orders.LogOrdersSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import java.io.File
import java.time.LocalDate
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * S47 C1b: kazanç haritasının arka plan hesabı. Son [EarningsHeat.MAX_AGE_DAYS] günün [EarningsHeat.dayStats] toplamları tek iş parçacığında çıkar
 * (`gps.csv` büyüktür; ana iş parçacığına dokunulmaz). Geçmiş günler `cacheDir/insights/heat-v1/<gün>.json` önbelleğine yazılır (yedeğe ve dışa
 * aktarmaya girmez, silinirse yeniden hesaplanır); bugün önbelleğe yazılmaz. [refresh] en sık [MIN_INTERVAL_MS]'de bir hesaplar; aradaki istekler
 * tek bir ertelenmiş hesapta birleşir. Müşteri adı/telefonu ve konum metni bu katmandan geçmez (yalnız ızgara hücresi + toplamlar).
 */
class EarningsHeatStore(context: Context) {
    private val app = context.applicationContext
    private val worker = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "weem-heat").apply { isDaemon = true } }
    private val flow = MutableStateFlow<List<HeatStat>>(emptyList())

    /** Son hesaplanan toplamlar (hücre × saat dilimi); henüz hesap yoksa boş. */
    val stats: StateFlow<List<HeatStat>> = flow.asStateFlow()

    private var queued = false
    private var lastStartMs = 0L
    private var everStarted = false

    /** Hesabı ister: son hesaptan [MIN_INTERVAL_MS] geçtiyse hemen, değilse süre dolunca (bekleyen istek varsa yenisi eklenmez). */
    @Synchronized fun refresh() {
        if (queued) return
        queued = true
        val wait = if (!everStarted) 0L else (lastStartMs + MIN_INTERVAL_MS - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
        worker.schedule({ run() }, wait, TimeUnit.MILLISECONDS)
    }

    private fun run() {
        synchronized(this) { queued = false; everStarted = true; lastStartMs = SystemClock.elapsedRealtime() }
        try { flow.value = compute() } catch (e: Throwable) { runCatching { Store.log(app).failure("earnings_heat", e) } }
    }

    private fun compute(): List<HeatStat> {
        val log = Store.log(app)
        val orders = LogOrdersSource(log, Orders.records(app), Store.values(app), Shift.AndroidClock, Orders.flow(app))
        val src = LogInsightsSource(orders, log, Store.values(app))
        val zone = src.zone()
        val today = LocalDate.parse(src.today())
        val first = today.minusDays((EarningsHeat.MAX_AGE_DAYS - 1).toLong())
        val dir = File(app.cacheDir, "insights/heat-v1")
        val parts = LinkedHashMap<String, List<HeatStat>>()
        var missingFrom: LocalDate? = null
        var d = first
        while (!d.isAfter(today)) {
            val date = d.toString()
            val cached = if (d == today) null else readCache(File(dir, "$date.json"))
            if (cached != null) parts[date] = cached else if (missingFrom == null) missingFrom = d
            d = d.plusDays(1)
        }
        val from = missingFrom
        if (from != null) {
            for (facts in InsightsFacts.days(src, from, today)) {
                if (parts.containsKey(facts.date)) continue
                val one = EarningsHeat.dayStats(facts, src.gps(facts.date), zone)
                parts[facts.date] = one
                if (facts.date != today.toString()) writeCache(dir, facts.date, one)
            }
        }
        pruneCache(dir, first)
        return EarningsHeat.merge(parts.values)
    }

    private fun readCache(f: File): List<HeatStat>? = try {
        if (!f.isFile) null else {
            val a = JSONArray(f.readText())
            val out = ArrayList<HeatStat>(a.length())
            for (i in 0 until a.length()) out += HeatStat.parse(a.getJSONObject(i)) ?: return null
            out
        }
    } catch (e: Exception) { null }

    private fun writeCache(dir: File, date: String, stats: List<HeatStat>) {
        try {
            dir.mkdirs()
            val tmp = File(dir, "$date.json.tmp")
            tmp.writeText(JSONArray().also { a -> stats.forEach { a.put(it.toJson()) } }.toString())
            if (!tmp.renameTo(File(dir, "$date.json"))) tmp.delete()
        } catch (e: Exception) { /* önbellek yazılamazsa bir sonraki hesapta yeniden hesaplanır */ }
    }

    /** [first]'ten eski gün dosyalarını siler (önbellek sınırsız büyümesin). */
    private fun pruneCache(dir: File, first: LocalDate) {
        val limit = first.toString()
        dir.listFiles()?.forEach { f -> if (f.name.endsWith(".json") && f.name.removeSuffix(".json") < limit) f.delete() }
    }

    companion object {
        /** İki hesap arası en az süre (10 dk). */
        const val MIN_INTERVAL_MS = 10 * 60_000L
    }
}
