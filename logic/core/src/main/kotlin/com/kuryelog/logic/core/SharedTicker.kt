package com.kuryelog.logic.core

import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Süreçteki tek ortak saat (S47 A2, `OPTIMIZASYON.md` 5/#4): ayrı ayrı `while { delay(1_000) }` döngüleri yerine aboneler buraya kaydolur, Android katmanı
 * (`com.kuryelog.app.core.Ticker`) saniyede bir [beat] çağırır. Saf: zaman dışarıdan sürülür. Hiç etkin abone yoksa [beat] false döner, saat durabilir.
 *
 * - Abonenin işi kendi kapsamında çalışır: [register]'ın `run` parametresi verilen işi (abonenin `onTick`'i) dağıtır (Android'de `scope.launch { it() }`).
 * - Önceki çağrısı bitmemiş (meşgul) abone o vuruşta atlanır; üst üste binme yok. Eski döngü 1 sn'den uzun süren gövdede kayardı; burada o vuruş atlanır.
 * - Aynı vuruşta aboneler kayıt sırasıyla dağıtılır; bir abonenin istisnası ([onError]'a gider) ötekileri durdurmaz; vuruş içinde iptal edilen abone çalışmaz.
 *
 * @param onRegister her kayıttan sonra (duran saati uyandırmak için; Android `Ticker.poke`).
 * @param onError abonenin `active`/`run`/`onTick` istisnası (abone adıyla). `run` işi başka iş parçacığına attıysa oradaki istisna o kapsamındır.
 */
class SharedTicker(
    private val onRegister: () -> Unit = {},
    private val onError: (name: String, error: Throwable) -> Unit = { _, _ -> },
) {
    fun interface Handle {
        fun cancel()
    }

    private class Sub(
        val name: String,
        val everyTicks: Int,
        val active: () -> Boolean,
        val run: (tick: () -> Unit) -> Unit,
        val onTick: () -> Unit,
    ) {
        @Volatile var cancelled = false
        val busy = AtomicBoolean(false)
        /** Etkin geçen vuruş sayısı ([everyTicks] için; yalnız [beat] iş parçacığı yazar). */
        var beats = 0L
    }

    private val subs = CopyOnWriteArrayList<Sub>()

    /**
     * [everyTicks] etkin vuruşta bir; [active] false iken atlanır (sayaç da ilerlemez); [fireNow] kayıtta, etkinse, hemen bir kez (LinkHub/Theft "önce tik").
     * [run] işi abonenin kendi kapsamında çalıştırır (dispatch); önceki çağrısı bitmeden yenisi başlatılmaz.
     */
    fun register(
        name: String,
        everyTicks: Int = 1,
        fireNow: Boolean = false,
        active: () -> Boolean = { true },
        run: (tick: () -> Unit) -> Unit,
        onTick: () -> Unit,
    ): Handle {
        require(everyTicks >= 1) { "everyTicks >= 1" }
        val s = Sub(name, everyTicks, active, run, onTick)
        subs.add(s)
        if (fireNow && isActive(s)) dispatch(s)
        onRegister()
        return Handle {
            s.cancelled = true
            subs.remove(s)
        }
    }

    /** Bir vuruş: sırası gelen etkin aboneleri çalıştırır; dönüş = en az bir etkin abone var mı (yoksa saat durabilir). */
    fun beat(): Boolean {
        var any = false
        for (s in subs) {
            if (s.cancelled || !isActive(s)) continue
            any = true
            if (++s.beats % s.everyTicks != 0L) continue
            dispatch(s)
        }
        return any
    }

    /** Şu an en az bir etkin abone var mı (duran saat uyanmalı mı). */
    val anyActive: Boolean get() = subs.any { !it.cancelled && isActive(it) }

    /** Kayıtlı abone sayısı (tanı ve test). */
    val size: Int get() = subs.size

    private fun isActive(s: Sub): Boolean = try {
        s.active()
    } catch (e: Throwable) {
        onError(s.name, e)
        false
    }

    private fun dispatch(s: Sub) {
        if (!s.busy.compareAndSet(false, true)) return // önceki çağrı sürüyor: bu vuruş atlanır
        val tick = {
            try {
                if (!s.cancelled) s.onTick()
            } finally {
                s.busy.set(false)
            }
        }
        try {
            s.run(tick)
        } catch (e: Throwable) {
            // `run` işi aynı iş parçacığında çalıştırdıysa istisna buraya gelir (busy `finally`'de bırakıldı); dağıtamadıysa da bırakılır.
            s.busy.set(false)
            onError(s.name, e)
        }
    }
}
