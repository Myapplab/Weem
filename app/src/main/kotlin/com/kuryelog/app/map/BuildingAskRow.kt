package com.kuryelog.app.map

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.kuryelog.app.ui.BtnKind
import com.kuryelog.app.ui.WButton
import com.kuryelog.app.ui.WIconButton
import com.kuryelog.app.ui.WeemIcons
import com.kuryelog.app.ui.WeemRadius
import com.kuryelog.app.ui.WeemSpace
import com.kuryelog.app.ui.WeemType
import com.kuryelog.app.ui.color
import com.kuryelog.app.ui.floating
import com.kuryelog.app.ui.palette
import com.kuryelog.logic.core.Lang
import com.kuryelog.logic.map.ui.MapText
import com.kuryelog.logic.app.Text as Str

/**
 * S48-12 "Scooter binaya girebildi mi?" satırı: metin + **Evet** / **Hayır** (eldivenle: düğmeler ≥ 56 dp) + X (atla, kayıt yok). Teslimden sonra durunca görünür,
 * sürerken gizlenir (kural `BuildingAsk`).
 */
@Composable
internal fun BuildingAskRow(lang: Lang, onYes: () -> Unit, onNo: () -> Unit, onSkip: () -> Unit, modifier: Modifier = Modifier) {
    val p = palette()
    val shape = RoundedCornerShape(WeemRadius.card)
    Surface(shape = shape, color = p.surface.color(), contentColor = p.text.color(), modifier = modifier.fillMaxWidth().floating(shape).testTag("building-ask")) {
        Column(Modifier.padding(WeemSpace.m), verticalArrangement = Arrangement.spacedBy(WeemSpace.s)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(MapText.BUILDING_ASK.get(lang), style = WeemType.titleM, modifier = Modifier.weight(1f))
                WIconButton(WeemIcons.Close, Str.CLOSE.get(lang), onSkip)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(WeemSpace.s)) {
                WButton(MapText.BUILDING_YES.get(lang), onYes, Modifier.weight(1f).heightIn(min = 56.dp).testTag("building-yes"), kind = BtnKind.PRIMARY, ride = true)
                WButton(MapText.BUILDING_NO.get(lang), onNo, Modifier.weight(1f).heightIn(min = 56.dp).testTag("building-no"), kind = BtnKind.WARN_FILLED, ride = true)
            }
        }
    }
}

/** Soru sahibi: [BuildingRuntime.question] görünürken satırı gösterir (ayar kapalıysa soru zaten üretilmez). */
@Composable
internal fun BuildingAskHost(lang: Lang, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val rt = BuildingRuntime.get(ctx)
    val q by rt.question.collectAsState()
    if (q == null) return
    BuildingAskRow(lang, onYes = { rt.answer(true) }, onNo = { rt.answer(false) }, onSkip = { rt.answer(null) }, modifier = modifier)
}
