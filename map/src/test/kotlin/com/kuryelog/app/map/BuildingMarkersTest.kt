package com.kuryelog.app.map

import android.app.Application
import com.kuryelog.logic.map.buildings.BuildingAccessBook
import com.kuryelog.logic.map.geo.GeoPoint
import com.kuryelog.logic.map.roads.RoadFiles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** S48-12: bina işaretleri — üç tür, restoran binası büyük kare, anahtarlar ayrı, kimlik `bld-`. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class BuildingMarkersTest {
    private val files = object : RoadFiles {
        val m = HashMap<String, String>()
        override fun read(name: String) = m[name]
        override fun write(name: String, text: String) { m[name] = text }
    }

    @Test fun kindsSizesAndKeys() {
        val p = GeoPoint(40.4, 49.85)
        val all = listOf(MarkerKind.BUILDING_OK, MarkerKind.BUILDING_NO, MarkerKind.BUILDING_MIXED).flatMap { k ->
            listOf(MapMarker("a", p, k), MapMarker("b", p, k, "v"))
        }
        assertEquals(all.size, all.map { MarkerBitmaps.key(it, false) }.toSet().size)
        assertTrue(MarkerBitmaps.key(all[0], false) != MarkerBitmaps.key(all[0], true))
        assertEquals(4f, MarkerBitmaps.buildingSide(true) - MarkerBitmaps.buildingSide(false), 0f)
        for (m in all) assertTrue(MarkerBitmaps.of(m, 2f, false).width > 0)
    }

    @Test fun markersFromBook() {
        val book = BuildingAccessBook(files) { 0L }
        book.answer(40.40, 49.85, true, false, 1)
        book.answer(40.41, 49.85, false, true, 2)
        val ms = BuildingRuntime.markersOf(book, book.buildings).associateBy { it.kind }
        assertEquals("", ms.getValue(MarkerKind.BUILDING_OK).label)
        assertEquals("v", ms.getValue(MarkerKind.BUILDING_NO).label)
        assertTrue(ms.values.all { it.id.startsWith("bld-b:") })
    }
}
