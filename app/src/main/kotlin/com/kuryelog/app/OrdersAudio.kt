package com.kuryelog.app

import android.media.MediaPlayer
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import com.kuryelog.app.core.Store
import com.kuryelog.app.orders.AudioRuntime
import com.kuryelog.app.ui.ListRow
import com.kuryelog.app.ui.WTone
import com.kuryelog.app.ui.WeemIcons
import com.kuryelog.app.ui.WeemType
import com.kuryelog.logic.app.Text as Str
import com.kuryelog.logic.orders.audio.AudioIndex
import com.kuryelog.logic.orders.audio.AudioPart
import java.util.Locale

/**
 * S48-8: sipariş kartında "Ses kayıtları": her parça (restoran, müşteri) süresiyle; dokununca oynat/durdur, altında metin (varsa) ya da
 * durumu. Kayıt yoksa hiçbir şey çizilmez. Dosyalar yalnız bu telefonda ([AudioRuntime.root]).
 */
@Composable
fun ColumnScope.AudioRecordings(tripId: String) {
    val ctx = LocalContext.current
    val lang = remember { Store.lang(ctx) }
    val files = remember { AudioRuntime.files(ctx) }
    val list = remember(tripId) { runCatching { files.of(tripId) }.getOrDefault(emptyList()) }
    if (list.isEmpty()) return
    var playing by remember { mutableStateOf<AudioPart?>(null) }
    val player = remember { arrayOfNulls<MediaPlayer>(1) }
    fun stop() { player[0]?.let { runCatching { it.release() } }; player[0] = null; playing = null }
    DisposableEffect(tripId) { onDispose { stop() } }
    Text(Str.AUDIO_TITLE.get(lang), style = WeemType.labelL)
    for (e in list) {
        val text = remember(e) { files.text(e.day, e.trip, e.part).takeIf { it.isFile }?.let { f -> runCatching { f.readText().trim() }.getOrNull() } }
        val title = (if (e.part == AudioPart.RESTAURANT) Str.AUDIO_RESTAURANT else Str.AUDIO_CUSTOMER).get(lang) + " · " +
            String.format(Locale.US, "%d:%02d", e.durationS / 60, e.durationS % 60)
        val status = text ?: when (e.transcript) { AudioIndex.NONE -> Str.AUDIO_NO_TEXT.get(lang); else -> Str.AUDIO_PENDING.get(lang) }
        val on = playing == e.part
        ListRow(
            title, Modifier.testTag("audio_${e.part.key}"), subtitle = status,
            icon = if (on) WeemIcons.Stop else WeemIcons.PlayArrow, iconTone = if (on) WTone.ACCENT else WTone.NEUTRAL,
            subtitleTone = if (text == null) null else WTone.NEUTRAL,
            onClick = {
                val was = on
                stop()
                if (!was) ctx.safely("audio_play") {
                    val mp = MediaPlayer()
                    try {
                        mp.setDataSource(files.audio(e.day, e.trip, e.part).path)
                        mp.setOnCompletionListener { if (player[0] === mp) stop() }
                        mp.prepare(); mp.start()
                        player[0] = mp; playing = e.part
                    } catch (x: Exception) { runCatching { mp.release() }; throw x }
                }
            },
        )
    }
}
