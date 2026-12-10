package com.kuryelog.app.core

import android.util.Log
import com.kuryelog.logic.core.SharedTicker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Süreçteki tek 1 sn'lik saat (S47 A2, `OPTIMIZASYON.md` 5/#4): saf kural [SharedTicker]'da; burada yalnız tek korutin. Etkin abone varken saniyede bir
 * [SharedTicker.beat]; hiç etkin abone yokken saat durur, [poke] (etkinlik değişti) ya da en geç [IDLE_POLL_MS]'lik emniyet yoklamasıyla yeniden başlar.
 * Abonenin işi kendi kapsamında çalışır (`run = { scope.launch { it() } }`).
 */
object Ticker {
    private const val BEAT_MS = 1_000L
    private const val IDLE_POLL_MS = 5_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val wake = Channel<Unit>(Channel.CONFLATED)

    val shared: SharedTicker = SharedTicker(onRegister = { poke() }, onError = { name, e -> Log.w("WeemTicker", name, e) })

    init {
        scope.launch {
            while (true) {
                if (!shared.anyActive) {
                    withTimeoutOrNull(IDLE_POLL_MS) { wake.receive() }
                    continue
                }
                delay(BEAT_MS)
                shared.beat()
            }
        }
    }

    /** Bir abonenin etkinliği değişmiş olabilir: duran saati uyandırır (çalışıyorsa etkisiz). */
    fun poke() {
        wake.trySend(Unit)
    }
}
