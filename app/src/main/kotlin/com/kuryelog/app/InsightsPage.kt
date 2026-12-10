package com.kuryelog.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import com.kuryelog.app.ui.EmptyState
import com.kuryelog.app.ui.Segmented
import com.kuryelog.app.ui.WIconButton
import com.kuryelog.app.ui.WeemIcons
import com.kuryelog.app.ui.WeemSpace
import com.kuryelog.app.ui.WeemType
import com.kuryelog.app.ui.color
import com.kuryelog.app.ui.palette
import com.kuryelog.logic.core.Lang
import com.kuryelog.logic.economics.insights.Insights
import com.kuryelog.logic.economics.insights.InsightsLabels
import com.kuryelog.logic.economics.insights.InsightsPage
import com.kuryelog.logic.economics.insights.Period
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Siparişler → "Analiz" (S47 C0): dönem seçici (Hafta/Ay), önceki/sonraki dönem okları ve `logic/economics/insights` kartları. Dosya
 * okuma ve hesap `Dispatchers.IO`'da; kart içeriği ve metinler mantık katmanından (C1a/C3a/C4/C5 doldurur), burada yalnız çizim.
 */
@Composable
fun InsightsBody(lang: Lang, insights: Insights, modifier: Modifier = Modifier) {
    val p = palette()
    val labels = remember(lang) { InsightsLabels(lang) }
    var period by rememberSaveable { mutableIntStateOf(0) }
    var offset by rememberSaveable { mutableIntStateOf(0) }
    val result by produceState<Result<InsightsPage>?>(null, insights, period, offset) {
        value = null
        value = withContext(Dispatchers.IO) { runCatching { insights.page(Period.values()[period], offset) } }
    }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(WeemSpace.m)) {
        Segmented(labels.periods, period, { period = it; offset = 0 })
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            WIconButton(WeemIcons.ChevronLeft, labels.earlier, { offset-- })
            Text(
                result?.getOrNull()?.rangeLabel ?: labels.loading, Modifier.weight(1f), style = WeemType.titleS, textAlign = TextAlign.Center,
                color = p.muted.color().takeIf { result == null } ?: p.text.color(),
            )
            WIconButton(WeemIcons.ChevronRight, labels.later, { offset++ }, enabled = offset < 0)
        }
        val r = result
        when {
            r == null -> Text(labels.loading, Modifier.fillMaxWidth().padding(vertical = WeemSpace.l), style = WeemType.bodyM, color = p.muted.color(), textAlign = TextAlign.Center)
            r.isFailure -> EmptyState(labels.empty, icon = WeemIcons.History)
            else -> {
                val page = r.getOrThrow()
                page.empty?.let { EmptyState(it, icon = WeemIcons.History) }
                for (card in page.cards) CardView(card)
            }
        }
    }
}
