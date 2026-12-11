package com.kuryelog.app.orders

import android.app.ActivityManager
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import com.kuryelog.app.core.Store
import com.kuryelog.logic.capture.CourierParser
import com.kuryelog.logic.core.TapPort
import com.kuryelog.logic.orders.CustomerInfoOpener
import com.kuryelog.logic.orders.OrderFlow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * S48-9C ev sahibi (kullanıcı kararı S48d): vardiyada her saniye [OrderFlow.customerInfoStep] (kural `CustomerInfoOpener`, saf) ve eylemi
 * uygular: Wolt'u başlatma niyetiyle öne getirir (dokunuş yok), [TapPort] ile tek dokunuş/kaydırma (`:remote` `TouchService`; okuma
 * servisi dokunmaz), hareket edince WEEM'i öne getirir. Ayar kapalıyken kural hiçbir şey yapmaz. Ağ yok. Cihazda doğrulanmadı.
 */
internal class CustomerInfoRuntime(
    private val app: Context,
    private val flow: OrderFlow,
    private val tap: () -> TapPort,
    private val atLight: () -> Boolean,
    private val singlePhone: () -> Boolean,
) {
    fun start(scope: CoroutineScope) = scope.launch {
        while (true) {
            delay(1_000)
            if (!Store.shiftOn(app)) continue
            val t = tap()
            val dm = app.resources.displayMetrics
            val a = Store.guarded(app, "customer_info") {
                flow.customerInfoStep(System.currentTimeMillis(), atLight(), singlePhone(), weemFront(), t.ready(), dm.widthPixels, dm.heightPixels)
            } ?: continue
            if (a.kind == CustomerInfoOpener.Kind.NONE || a.kind == CustomerInfoOpener.Kind.DONE) continue
            withContext(Dispatchers.Main) { Store.guarded(app, "customer_info_do") { run(a, t) } }
        }
    }

    private fun run(a: CustomerInfoOpener.Action, t: TapPort) {
        when (a.kind) {
            CustomerInfoOpener.Kind.BRING_WOLT -> if (!launch(CourierParser.WOLT.toList())) flow.customerInfoFailed("wolt_not_opened")
            CustomerInfoOpener.Kind.RETURN_WEEM -> if (!launch(listOf(app.packageName))) flow.customerInfoFailed("weem_not_opened")
            CustomerInfoOpener.Kind.TAP -> { val n = a.node ?: return; if (!t.tap(n.centerX, n.centerY)) flow.customerInfoFailed("tap_not_dispatched") }
            CustomerInfoOpener.Kind.SCROLL_UP -> { val s = a.swipe ?: return; if (!t.swipe(s.fromX, s.fromY, s.toX, s.toY, s.durationMs)) flow.customerInfoFailed("scroll_not_dispatched") }
            else -> Unit
        }
    }

    /** Uygulamayı başlatıcı niyetiyle öne getirir (açık görev olduğu yerden sürer); ilk kurulu paket. */
    private fun launch(pkgs: List<String>): Boolean {
        val i = pkgs.firstNotNullOfOrNull { runCatching { app.packageManager.getLaunchIntentForPackage(it) }.getOrNull() } ?: return false
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        return runCatching { app.startActivity(i); true }.getOrDefault(false)
    }

    /** WEEM'in bir ekranı önde ve ekran açık, kilitsiz (sistem üstü pencere sayılmaz: süreç önemi `IMPORTANCE_FOREGROUND`). */
    private fun weemFront(): Boolean {
        val power = app.getSystemService(PowerManager::class.java)
        val lock = app.getSystemService(KeyguardManager::class.java)
        if (power?.isInteractive != true || lock?.isKeyguardLocked != false) return false
        val info = ActivityManager.RunningAppProcessInfo()
        ActivityManager.getMyMemoryState(info)
        return info.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
    }
}
