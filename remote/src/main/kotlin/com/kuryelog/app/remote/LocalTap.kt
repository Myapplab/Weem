package com.kuryelog.app.remote

import com.kuryelog.logic.core.TapPort
import com.kuryelog.logic.remote.GesturePart
import com.kuryelog.logic.remote.GestureStroke
import com.kuryelog.logic.remote.HostView
import com.kuryelog.logic.remote.Px

/**
 * S48-9C (kullanıcı kararı S48d): bu telefonda tek dokunuş / tek kaydırma, ayrı dokunma servisi [TouchService] üzerinden. Yalnız
 * müşteri bilgisini açma kuralı (`CustomerInfoOpener`) kullanır; ekran okuma servisi dokunmaz. Servis bağlı değilse ya da uzaktan
 * paylaşım sürüyorsa (öteki telefonun dokunuşlarıyla karışmasın) hiçbir şey yapmaz. Sabit süreli, tek çizgi; rastgelelik yok.
 * Cihazda doğrulanmadı.
 */
object LocalTap : TapPort {
    const val TAP_MS = 60
    const val MAX_SWIPE_MS = 1_000

    override fun ready(): Boolean = TouchService.current != null && RemoteHub.hostView.value.state == HostView.State.OFF

    override fun tap(x: Int, y: Int): Boolean = one(listOf(Px(x, y)), TAP_MS)

    override fun swipe(fromX: Int, fromY: Int, toX: Int, toY: Int, durationMs: Int): Boolean =
        one(listOf(Px(fromX, fromY), Px(toX, toY)), durationMs.coerceIn(TAP_MS, MAX_SWIPE_MS))

    private fun one(points: List<Px>, ms: Int): Boolean {
        if (!ready() || points.any { it.x < 0 || it.y < 0 }) return false
        val s = TouchService.current ?: return false
        s.play(GesturePart(listOf(GestureStroke(0, points, 0, ms, continues = false, willContinue = false))))
        return true
    }
}
