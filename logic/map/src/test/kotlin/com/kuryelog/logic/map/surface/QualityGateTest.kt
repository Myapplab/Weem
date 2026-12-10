package com.kuryelog.logic.map.surface

import com.kuryelog.logic.map.graph.GraphBuilder
import com.kuryelog.logic.map.graph.OsmRaw
import com.kuryelog.logic.map.graph.OsmWay
import com.kuryelog.logic.map.graph.RoadGraph
import com.kuryelog.logic.map.route.TestGraphs.lat
import com.kuryelog.logic.map.route.TestGraphs.lon
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.math.min

/** S48-6 ölçüm kapısı: önü kesinleşmişse sensör kapanır; bilinmeyende açık. */
class QualityGateTest {
    @get:Rule val tmp = TemporaryFolder()

    /** Kuzeye Nizami (way 1: 0→400, way 2: 400→800), 400'de doğuya Yan (way 3), 800'de 15 m Kısa (way 4), 0'da batıya kaldırım (way 5). */
    private val g: RoadGraph = OsmRaw().let { raw ->
        raw.addNode(1, lat(0.0), lon(0.0)); raw.addNode(2, lat(400.0), lon(0.0)); raw.addNode(3, lat(800.0), lon(0.0))
        raw.addNode(4, lat(400.0), lon(200.0)); raw.addNode(5, lat(815.0), lon(0.0)); raw.addNode(6, lat(0.0), lon(-100.0))
        fun road(name: String) = mapOf("highway" to "residential", "name" to name)
        raw.addWay(OsmWay(1, listOf(1, 2), road("Nizami"))); raw.addWay(OsmWay(2, listOf(2, 3), road("Nizami")))
        raw.addWay(OsmWay(3, listOf(2, 4), road("Yan"))); raw.addWay(OsmWay(4, listOf(3, 5), road("Kisa")))
        raw.addWay(OsmWay(5, listOf(1, 6), mapOf("highway" to "footway")))
        GraphBuilder.buildRoadGraph(raw) { _, _ -> 0.0 }
    }

    private fun edge(way: Long) = (0 until g.edgeCount).first { g.osmIdOf(it) == way }
    private fun len(e: Int) = g.edgeLen[e].toDouble()
    private fun lane(e: Int, dir: Int = 0) = g.edgeFrom[e].let { QualityGrid.laneKey(g.osmIdOf(e), SurfaceKey.anchor(g.nodeLat[it], g.nodeLon[it]), dir) }
    private val e1 get() = edge(1)
    private val e2 get() = edge(2)
    private val e3 get() = edge(3)

    private fun book() = QualityBook(File(tmp.root, "q.jsonl"))

    /** Üç geçişle [from]–[to] kesinleşir (şeridin ≥ %50'si ise şerit de kapanır). */
    private fun finalize(b: QualityBook, e: Int, from: Double = 0.0, to: Double = len(e)) {
        for (leg in listOf("a", "b", "c")) {
            val spans = ArrayList<QualitySpan>()
            var m = from; var t = 1000L
            while (m < to) { val x = min(to, m + 10); t += 1800; spans += QualitySpan(lane(e), g.osmIdOf(e), 0, g.nameOf(e), len(e), m, x, .5, 20 / 3.6, 0.0, t - 1500, t, 0, "$leg$e", "d"); m = x }
            b.add(spans); b.closeAll()
        }
    }

    private fun input(now: Long = 100_000, e: Int? = e1, atM: Double? = 0.0, speed: Double = 5.0, route: List<Int>? = null, offset: Boolean = true, age: Long? = 1000) =
        QualityGate.Input(now, offset, age, speed, e, true, if (e == null || atM == null) null else atM / len(e), route)

    @Test fun unknownStateKeepsSensorsOn() {
        val b = book(); finalize(b, e1); finalize(b, e2)
        val gate = QualityGate(b)
        assertTrue(gate.wanted(null, input()))
        assertTrue(gate.wanted(g, input(e = null)))
        assertTrue(gate.wanted(g, input(age = null)))
        assertTrue(gate.wanted(g, input(age = 6000)))
        assertTrue(gate.wanted(g, input(offset = false)))
    }

    @Test fun finalizedAheadClosesAfterTwelveSeconds() {
        val b = book(); finalize(b, e1); finalize(b, e2)
        val gate = QualityGate(b)
        assertTrue(gate.wanted(g, input(now = 0, age = null)))
        assertTrue(gate.wanted(g, input(now = 11_000, atM = 200.0)))
        assertFalse(gate.wanted(g, input(now = 12_000, atM = 200.0)))
    }

    @Test fun unmeasuredCellWithinSixtyMetersOpensSixtyOneDoesNot() {
        val b = book(); finalize(b, e1, 0.0, 195.0)
        assertFalse(QualityGate(b).wanted(g, input(atM = 134.0)))
        assertTrue(QualityGate(b).wanted(g, input(atM = 136.0)))
    }

    @Test fun fastLookAheadIsCappedAtOneHundredFifty() {
        val b = book(); finalize(b, e1, 0.0, 195.0)
        assertFalse(QualityGate(b).wanted(g, input(atM = 44.0, speed = 20.0)))
        assertTrue(QualityGate(b).wanted(g, input(atM = 46.0, speed = 20.0)))
    }

    @Test fun routeOpensBeforeTurningIntoUnmeasuredStreet() {
        val b = book(); finalize(b, e1); finalize(b, e2)
        assertTrue(QualityGate(b).wanted(g, input(atM = 350.0, route = listOf(e1, e3))))
        assertFalse("rotasız yan sokak bakılmaz", QualityGate(b).wanted(g, input(atM = 350.0)))
    }

    @Test fun withoutRouteSameNamedContinuationOpens() {
        val b = book(); finalize(b, e1)
        assertTrue(QualityGate(b).wanted(g, input(atM = 350.0)))
        assertFalse(QualityGate(b).wanted(g, input(atM = 300.0)))
    }

    @Test fun shortEdgeAndSidewalkAreIgnored() {
        val b = book()
        assertFalse(QualityGate(b).wanted(g, input(e = edge(4), atM = 0.0)))
        assertFalse(QualityGate(b).wanted(g, input(e = edge(5), atM = 0.0)))
    }

    @Test fun unmeasurableLaneDoesNotOpen() {
        val b = book(); finalize(b, e1)
        for (i in 0 until 10) b.attempt(lane(e2), "Nizami", len(e2), i * 11 * 60_000L)
        assertFalse(QualityGate(b).wanted(g, input(e = e2, atM = 100.0)))
        assertTrue(QualityGate(b).wanted(g, input(e = e3, atM = 0.0)))
    }
}
