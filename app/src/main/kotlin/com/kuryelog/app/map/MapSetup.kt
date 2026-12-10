package com.kuryelog.app.map

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.kuryelog.app.safely
import com.kuryelog.app.ui.Banner
import com.kuryelog.app.ui.IconBox
import com.kuryelog.app.ui.ListRow
import com.kuryelog.app.ui.RadioRow
import com.kuryelog.app.ui.SettingsGroup
import com.kuryelog.app.ui.WButton
import com.kuryelog.app.ui.WCard
import com.kuryelog.app.ui.WTone
import com.kuryelog.app.ui.WeemIcons
import com.kuryelog.app.ui.WeemSpace
import com.kuryelog.app.ui.WeemType
import com.kuryelog.app.ui.color
import com.kuryelog.app.ui.palette
import com.kuryelog.logic.core.Lang
import com.kuryelog.logic.map.graph.MapDataPhase
import com.kuryelog.logic.map.graph.MapDataState
import com.kuryelog.logic.map.ui.MapText
import com.kuryelog.logic.map.ui.PlaceText
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/* Harita verisi kurulumu (MAP.md 6.9, 2.9): yükleme, ilk açılış adımı ve kurulum kartı. S47 A3'te `MapScreen.kt`'den aynen taşındı. */

private object MapScreenLoad {
    @Volatile var loadedRegion: String? = null
}

/**
 * İlk açılış kurulumunun harita adımı (G5, A7.2): Harita sekmesiyle aynı yükleme (gömülü graf varsa kurar) ve aynı kurulum kartı;
 * graf hazırsa [ready] metni. İndirme denetleyicide sürer, adım değişince durmaz.
 */
@Composable
fun MapDataStep(lang: Lang, ready: String) {
    val data by rememberMapData()
    if (data.graph != null && data.phase != MapDataPhase.BUILDING) {
        Banner(ready, tone = WTone.POSITIVE)
        return
    }
    MapSetup(data, lang)
}

/** Harita verisinin durumu; bölge değişince (süreçte bir kez) diskten yükler (gömülü graf varsa kurar). Sekme ve ilk açılış kurulumu ortak. */
@Composable
internal fun rememberMapData(): State<MapDataState> {
    val ctx = LocalContext.current
    val controller = remember { MapData.controller(ctx) }
    val data = controller.state.collectAsState()
    val settings by MapSettingsRepo.settings(ctx).collectAsState()
    LaunchedEffect(settings.region) {
        if (MapScreenLoad.loadedRegion != settings.region && data.value.phase != MapDataPhase.BUILDING) {
            MapScreenLoad.loadedRegion = settings.region
            // S44: kompozisyon yükleme sürerken iptal olursa (sekme/ilk kurulum adımı değişti) bir sonraki açılışta yeniden yüklenir;
            // önceden runCatching iptali de yutuyordu, bölge "yüklendi" sayılıp graf hiç kurulmayabiliyordu (S40 açığı).
            try { controller.load(settings.region) } catch (e: CancellationException) { MapScreenLoad.loadedRegion = null; throw e } catch (_: Exception) {}
        }
    }
    return data
}

/** Kurulum kartı (bölge seçimi, "İndir ve başla") gerçek denetleyiciyle. */
@Composable
internal fun MapSetup(data: MapDataState, lang: Lang) {
    val ctx = LocalContext.current
    val controller = remember { MapData.controller(ctx) }
    val settings by MapSettingsRepo.settings(ctx).collectAsState()
    val scope = rememberCoroutineScope()
    MapSetupCard(data, settings.region, lang,
        onRegion = { r -> ctx.safely { MapSettingsRepo.update(ctx) { it.copy(region = r) } } },
        onDownload = { scope.launch { runCatching { controller.download(settings.region) } } })
}

/**
 * Graf yokken kurulum kartı (YolGo kurulum ekranı adım 2; MAP.md 6.9, 2.9): bölge seçici, "İndir ve başla", indirme sürerken ilerleme + aşama + "Ekranı açık tut",
 * hata kırmızı, OSM/SRTM atfı; açılırken "Bakü haritası hazırlanıyor…".
 */
@Composable
fun MapSetupCard(state: MapDataState, region: String, lang: Lang, onRegion: (String) -> Unit, onDownload: () -> Unit) {
    val p = palette()
    WCard(Modifier.padding(horizontal = WeemSpace.l, vertical = WeemSpace.s), large = true) {
        if (state.phase == MapDataPhase.CHECKING || state.phase == MapDataPhase.UNPACKING) {
            Text(MapText.SETUP_PREPARING.get(lang), style = WeemType.titleM)
            LinearProgressIndicator(Modifier.fillMaxWidth(), color = p.accent.color(), strokeCap = StrokeCap.Round)
            return@WCard
        }
        Row(horizontalArrangement = Arrangement.spacedBy(WeemSpace.m), verticalAlignment = Alignment.CenterVertically) {
            IconBox(WeemIcons.Layers, tone = WTone.ACCENT)
            Text(MapText.SETUP_TITLE.get(lang), style = WeemType.titleM, modifier = Modifier.weight(1f))
        }
        Text(MapText.SETUP_TEXT.get(lang), style = WeemType.bodyM, color = p.muted.color())
        val building = state.phase == MapDataPhase.BUILDING
        var info by remember { mutableStateOf(false) }
        SettingsGroup(null, dividerInset = 52.dp, selectableGroup = true) {
            ListRow(PlaceText.REGION_WHAT.get(lang), icon = WeemIcons.Info, chevron = true, onClick = { info = true })
            for ((key, label) in listOf("central" to MapText.REGION_CENTRAL.get(lang), "wide" to MapText.REGION_WIDE.get(lang))) {
                RadioRow(label, region == key, { onRegion(key) }, enabled = !building)
            }
        }
        if (info) RegionInfoSheet(lang) { info = false }
        if (building) {
            LinearProgressIndicator(progress = { state.progress.toFloat() }, modifier = Modifier.fillMaxWidth(), color = p.accent.color(), strokeCap = StrokeCap.Round)
            Text("%${(state.progress * 100).roundToInt()} · ${state.stage}", style = WeemType.numS)
            Text(MapText.SETUP_KEEP_ON.get(lang), style = WeemType.bodyS, color = p.muted.color())
        } else {
            WButton(MapText.SETUP_DOWNLOAD.get(lang), onDownload, icon = WeemIcons.Download, ride = true, fill = true)
        }
        state.error?.let { Banner(it, tone = WTone.DANGER) }
        Text(MapText.SETUP_ATTRIBUTION.get(lang), style = WeemType.bodyS, color = p.muted.color())
    }
}
