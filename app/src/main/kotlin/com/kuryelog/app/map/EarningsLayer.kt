package com.kuryelog.app.map

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import com.kuryelog.logic.core.Lang
import com.kuryelog.logic.economics.OfferGeo
import com.kuryelog.logic.economics.insights.EarningsHeat
import com.kuryelog.logic.economics.insights.HeatGrid
import com.kuryelog.logic.economics.insights.HeatStat
import com.kuryelog.logic.economics.insights.HeatTile
import com.kuryelog.logic.economics.insights.HourBlock
import com.kuryelog.logic.map.geo.GeoPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId

/*
 * S47 C1b: kazanç haritası katmanı ve "nerede beklemeli" önerisi. Karar ve toplama `logic/economics` (EarningsHeat, HeatGrid); burada yalnız çizim.
 * Harita yüzeyi dolgu çizmez: her hücre kapalı kare çizgi (MapLine). Hesap arka planda (EarningsHeatStore); liste ve öneri ana iş parçacığında kurulmaz.
 * Konum (fix başına değişen işaret) kompozisyonda okunmaz; öneri döngüsü kendi korutininde 15 sn'de bir örnekler (S47 A3 kuralı).
 */

internal object EarningsLayer {
    /** Hücre başına bir kapalı kare (köşeler + ilk köşe); katmana göre renk ve kalınlık, rota ve yol çizgilerinin altında (z = -1). */
    fun lines(tiles: List<HeatTile>, dark: Boolean): List<MapLine> = tiles.map { t ->
        val corners = HeatGrid.corners(t.cell).map { GeoPoint(it.lat, it.lon) }
        MapLine(
            "heat-${t.cell.row}-${t.cell.col}", corners + corners.first(), EarningsHeat.tierArgb(t.tier, dark),
            EarningsHeat.tierWidthDp(t.tier), LinePattern.SOLID, -1,
        )
    }

    /** Şimdiki saatin dilimi (telefonun saat dilimi; Bakü sabit UTC+4). */
    fun blockAt(nowMs: Long): HourBlock = HourBlock.of(Instant.ofEpochMilli(nowMs).atZone(ZoneId.systemDefault()).hour)
}

/** Kazanç katmanının çizgileri; hesap [Dispatchers.Default]'ta, anahtarlar (toplamlar, dilim, tema, açık/kapalı). Kapalıyken boş liste. */
@Composable
internal fun rememberEarningsLines(on: Boolean, stats: List<HeatStat>, block: HourBlock, dark: Boolean): State<List<MapLine>> =
    produceState(emptyList<MapLine>(), on, stats, block, dark) {
        value = if (!on || stats.isEmpty()) emptyList() else withContext(Dispatchers.Default) { EarningsLayer.lines(EarningsHeat.tiles(stats, block), dark) }
    }

/**
 * "Şimdi en iyi bekleme" metni; [wanted] false ya da öneri yoksa null. Konum [puck]'tan korutinde okunur (kompozisyon abone olmaz), 15 sn'de bir
 * yeniden hesaplanır; yalnız metin değişince ekran yeniden oluşur. Koordinat metne girmez.
 */
@Composable
internal fun rememberEarningsHint(wanted: Boolean, stats: List<HeatStat>, block: HourBlock, puck: State<PuckView?>, lang: Lang): State<String?> =
    produceState<String?>(null, wanted, stats, block, lang) {
        if (!wanted || stats.isEmpty()) { value = null; return@produceState }
        while (true) {
            val here = puck.value?.point?.let { OfferGeo.LatLon(it.lat, it.lon) }
            value = withContext(Dispatchers.Default) {
                EarningsHeat.hint(stats, block, here)?.let { h -> EarningsHeat.hintText(h) { tr, az -> if (lang == Lang.AZ) az else tr } }
            }
            delay(HINT_EVERY_MS)
        }
    }

private const val HINT_EVERY_MS = 15_000L
