package com.kuryelog.app.map

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.kuryelog.app.core.Ticker
import com.kuryelog.app.ui.WTone
import com.kuryelog.app.ui.WeemType
import com.kuryelog.app.ui.color
import com.kuryelog.app.ui.onSurface
import com.kuryelog.app.ui.palette
import com.kuryelog.logic.core.Lang
import com.kuryelog.logic.map.ui.MapText
import kotlinx.coroutines.launch

/** Işık bekleme sayacı metni: `m:ss`; [sinceMs] beklemenin başı, ışık ancak ≥ 3 sn bekleyince bildirir, bu yüzden ilk görünen değer 0:03'tür. */
internal fun lightWaitText(sinceMs: Long, nowMs: Long): String {
    val s = ((nowMs - sinceMs) / 1000).coerceAtLeast(MIN_SHOWN_S)
    return "${s / 60}:${(s % 60).toString().padStart(2, '0')}"
}

private const val MIN_SHOWN_S = 3L

/** Ortak 1 sn saate abone olur; `onTick`'i her vuruşta çağırır, dönen işlev aboneliği bitirir. Testte yerine sayaç verilir. */
internal typealias LightClock = (onTick: () -> Unit) -> (() -> Unit)

/**
 * Işıkta bekleme sayacı (YolGo `LightWaitChip`, MAP.md 11.9): turuncu `m:ss`; [compact] katlı kart/hap için yalnız süre, değilse "Trafik ışığında bekliyorsun" + süre.
 * Saniyelik yenileme yalnız bu bileşeni yeniden oluşturur (S47 A3); yeni zamanlayıcı açılmaz, [Ticker.shared] kullanılır.
 */
@Composable
internal fun LightWaitRow(
    sinceMs: Long,
    lang: Lang,
    compact: Boolean,
    modifier: Modifier = Modifier,
    nowProvider: () -> Long = System::currentTimeMillis,
    clock: LightClock? = null,
) {
    var now by remember(sinceMs) { mutableLongStateOf(nowProvider()) }
    val scope = rememberCoroutineScope()
    DisposableEffect(sinceMs, clock) {
        val cancel: () -> Unit = clock?.invoke { now = nowProvider() } ?: Ticker.shared.register("light-wait", run = { scope.launch { it() } }) { now = nowProvider() }.let { h -> { h.cancel() } }
        onDispose { cancel() }
    }
    val orange = palette().onSurface(WTone.RESTAURANT).color()
    val text = lightWaitText(sinceMs, now)
    if (compact) {
        Text(text, style = WeemType.numS, color = orange, modifier = modifier.testTag("light-wait"))
    } else {
        Row(modifier.fillMaxWidth().testTag("light-wait"), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text(MapText.LIGHT_WAITING.get(lang), style = WeemType.labelS, color = orange)
            Text(text, style = WeemType.numS, color = orange)
        }
    }
}
