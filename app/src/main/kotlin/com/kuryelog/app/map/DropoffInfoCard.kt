package com.kuryelog.app.map

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.kuryelog.app.core.Store
import com.kuryelog.app.orders.Orders
import com.kuryelog.app.ui.WeemRadius
import com.kuryelog.app.ui.WeemSpace
import com.kuryelog.app.ui.WeemType
import com.kuryelog.app.ui.color
import com.kuryelog.app.ui.floating
import com.kuryelog.app.ui.palette
import com.kuryelog.logic.core.Lang
import com.kuryelog.logic.orders.DropoffCard
import kotlinx.coroutines.delay

/**
 * S48-9B: müşteriye yaklaşırken (500 m) harita üstünde müşteri bilgi kartı (yalnız tek telefon). [DropoffCard.State.COMPACT]: büyük tek satır
 * (bina · giriş · kat · daire · kod); [DropoffCard.State.EXPANDED] (dururken ya da dokunuşla sabit): adres ayrıntısı ve not tam. Dokunuş sabitler/çözer.
 * Müşteri adı ve telefonu yok. [HIDDEN] ise hiçbir şey çizmez.
 */
@Composable
fun DropoffInfoCard(info: DropoffCard.Info, state: DropoffCard.State, pinned: Boolean, lang: Lang, onToggle: () -> Unit, modifier: Modifier = Modifier) {
    if (state == DropoffCard.State.HIDDEN) return
    val p = palette()
    val tl = { tr: String, az: String -> if (lang == Lang.AZ) az else tr }
    val shape = RoundedCornerShape(WeemRadius.card)
    val line = DropoffCard.compact(info, tl) ?: DropoffCard.noInfo(tl)
    Surface(
        modifier.testTag("dropoff-card").fillMaxWidth().padding(horizontal = WeemSpace.m).floating(shape)
            .clickable(role = Role.Button, onClick = onToggle),
        shape = shape, color = p.surface.color(), contentColor = p.text.color(),
    ) {
        Column(Modifier.padding(WeemSpace.l), verticalArrangement = Arrangement.spacedBy(WeemSpace.s)) {
            Text((if (pinned) "📌 " else "") + line, style = WeemType.titleL.copy(fontWeight = FontWeight.ExtraBold), modifier = Modifier.testTag("dropoff-line"))
            if (state == DropoffCard.State.EXPANDED) {
                Column(Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState()).testTag("dropoff-notes"), verticalArrangement = Arrangement.spacedBy(WeemSpace.xs)) {
                    DropoffCard.expanded(info, tl).forEach { Text(it, style = WeemType.titleM) }
                }
            }
        }
    }
}

/**
 * Kart sahibi: her saniye akıştan ([com.kuryelog.logic.orders.OrderFlow.dropoff]) müşteriye kalan mesafeyi, hızı ve ışıkta durmayı okur, [DropoffCard.Tracker]
 * kuralını işletir. Yalnız tek telefonda ([singlePhone]); Receiver'a not gitmez. [lightAt] ışıkta bekleniyor mu (gün motoru).
 */
@Composable
fun DropoffHost(lang: Lang, singlePhone: Boolean, lightAt: () -> Boolean, modifier: Modifier = Modifier) {
    if (!singlePhone) return
    val ctx = LocalContext.current
    val tracker = remember { DropoffCard.Tracker() }
    var shown by remember { mutableStateOf<Triple<DropoffCard.Info, DropoffCard.State, Boolean>?>(null) }
    var toggles by remember { mutableStateOf(0) }
    LaunchedEffect(toggles) {
        while (true) {
            val now = System.currentTimeMillis()
            val v = Store.guarded(ctx, "dropoff_card") { Orders.flow(ctx).dropoff(now) }
            val m = DropoffCard.thresholdM(Store.prefs(ctx).getInt(DropoffCard.KEY, DropoffCard.DEFAULT_M))
            val st = tracker.update(now, v?.key, v?.remainingM, v != null, lightAt(), v?.speedKmh, m)
            shown = if (v != null && st != DropoffCard.State.HIDDEN) Triple(v.info, st, tracker.pinned) else null
            delay(1_000)
        }
    }
    shown?.let { (info, st, pinned) ->
        Box(modifier.fillMaxWidth().padding(bottom = WeemSpace.s), contentAlignment = Alignment.BottomCenter) {
            DropoffInfoCard(info, st, pinned, lang, onToggle = { tracker.togglePin(); toggles++ })
        }
    }
}
