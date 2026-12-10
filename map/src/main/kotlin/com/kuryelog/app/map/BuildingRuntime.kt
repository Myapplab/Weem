package com.kuryelog.app.map

import android.content.Context
import com.kuryelog.logic.map.buildings.BuildingAccessBook
import com.kuryelog.logic.map.buildings.BuildingAsk
import com.kuryelog.logic.map.geo.GeoPoint
import com.kuryelog.logic.map.graph.AtomicFile
import com.kuryelog.logic.map.nav.NavFix
import com.kuryelog.logic.map.roads.RoadFiles
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File

/**
 * S48-12 bina erişimi Android çalışma zamanı: defter `files/map/buildings.v1.json` ([BuildingAccessBook]); gün motorunun "delivered" olayında (yalnız müşteri teslimi)
 * soru açılır ([BuildingAsk]; nokta = müşteri hedefi → varış noktası → son fix), fix hızıyla görünür/gizlenir. Ayar `askBuildingAccess` kapalıysa soru yok.
 * 2 telefon: gün motoru Receiver'da çalışır, soru ve defter orada; Provider ↔ Receiver eşitlemesi sonra.
 */
class BuildingRuntime private constructor(private val app: Context) {
    private val lock = Any()
    private val mapDir = File(app.filesDir, "map")
    private val files = object : RoadFiles {
        override fun read(name: String): String? = File(mapDir, name).takeIf { it.isFile }?.let { runCatching { it.readText() }.getOrNull() }
        override fun write(name: String, text: String) {
            mapDir.mkdirs()
            AtomicFile.write(File(mapDir, name), text.toByteArray())
        }
    }
    val book = BuildingAccessBook(files)
    private val ask = BuildingAsk()
    private val questionFlow = MutableStateFlow<BuildingAsk.Question?>(null)

    /** Görünür soru (sürerken null; durunca geri gelir; 20 dk sonra düşer). */
    val question: StateFlow<BuildingAsk.Question?> get() = questionFlow

    init {
        DayRuntime.get(app).addStepListener { step ->
            for (e in step.events) if (e.type == "delivered") runCatching { onDelivered((e.data["n"] as? Number)?.toInt()) }
        }
    }

    private fun onDelivered(n: Int?) {
        if (!MapSettingsRepo.settings(app).value.askBuildingAccess) return
        val now = System.currentTimeMillis()
        val point = n?.let { DayRuntime.get(app).deliveredPoint(it) } ?: NavRuntime.get(app).lastFix?.let { GeoPoint(it.lat, it.lon) }
        synchronized(lock) {
            ask.onDelivered(point, now, book)
            questionFlow.value = ask.visible(null, now)
        }
    }

    /** Konum akışı (`NavRuntime`): hıza göre görünürlük. */
    fun onFix(f: NavFix) {
        synchronized(lock) {
            if (ask.pending == null && questionFlow.value == null) return
            questionFlow.value = ask.visible(f.speedMps, System.currentTimeMillis())
        }
    }

    /** Evet / Hayır / atla (null); cevap anında 12 m içinde restoran/fast food/kafe varsa bina `venue`. */
    fun answer(ok: Boolean?) {
        synchronized(lock) {
            val p = ask.pending?.point
            val venue = ok != null && p != null && runCatching { MapPois.foodNear(app, p, VENUE_M) }.getOrDefault(false)
            ask.answer(ok, System.currentTimeMillis(), book, venue)
            questionFlow.value = null
        }
    }

    /** Bu noktanın binası (30 m) için erişim; bilinmiyorsa null. */
    fun accessAt(p: GeoPoint): BuildingAccessBook.Access? = book.lookup(p.lat, p.lon)?.let { book.access(it) }

    /** Kutudaki işaretlenecek binalar. */
    fun markers(south: Double, west: Double, north: Double, east: Double): List<BuildingAccessBook.Building> = book.inBox(south, west, north, east)

    /** Kutudaki binaların harita işaretleri (kimlik `bld-<anahtar>`; POI `poi-…` ile çakışmaz). */
    fun mapMarkers(south: Double, west: Double, north: Double, east: Double): List<MapMarker> = markersOf(book, markers(south, west, north, east))

    companion object {
        private const val VENUE_M = 12.0

        /** Erişim → işaret türü; cevapsız bina atlanır. */
        fun markersOf(book: BuildingAccessBook, list: List<BuildingAccessBook.Building>): List<MapMarker> = list.mapNotNull { b ->
            val kind = when (book.access(b) ?: return@mapNotNull null) {
                BuildingAccessBook.Access.YES -> MarkerKind.BUILDING_OK
                BuildingAccessBook.Access.NO -> MarkerKind.BUILDING_NO
                BuildingAccessBook.Access.MIXED -> MarkerKind.BUILDING_MIXED
            }
            MapMarker("bld-${b.key}", GeoPoint(b.lat, b.lon), kind, if (b.venue) "v" else "")
        }
        @Volatile private var instance: BuildingRuntime? = null

        fun get(ctx: Context): BuildingRuntime = instance ?: synchronized(this) { instance ?: BuildingRuntime(ctx.applicationContext).also { instance = it } }

        /** Robolectric/önizleme: kurulmadıysa null (ekranlar ve testler çalışma zamanı kurmaz). */
        fun peek(): BuildingRuntime? = instance
    }
}
