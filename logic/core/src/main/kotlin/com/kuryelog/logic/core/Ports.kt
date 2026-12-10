package com.kuryelog.logic.core

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

/*
 * Modüller arası arayüzler (plan 4.3, CORE.md 1.11). Modüller birbirini yalnız bunlarla görür; tek telefonda aynı süreçte doğrudan
 * çağrılır, 2 telefon modunda `:link` aynı arayüzün uzak uygulamasını takar (A8). Üretici modül yazılana kadar `NONE` uygulamaları
 * "veri yok" der (hiçbir şey uydurmaz).
 */

/** G1 vardiya (`:core` → hepsi). Başlatma ve bitirme elle (`manual`); evden çıkış/eve dönüş kuralın kendisi (CORE.md 1.6). */
interface ShiftPort {
    val state: StateFlow<ShiftState>
    fun start(reason: String = HomeShift.REASON_MANUAL)
    fun stop(reason: String = HomeShift.REASON_MANUAL)
}

/** Teklifler, sipariş aşamaları ve gün özeti (`:orders` → `:map`, `:economics`, `:link`). */
interface OrderEvents {
    val offers: StateFlow<List<OfferSummary>>
    val stages: StateFlow<TripStages>
    val day: StateFlow<DaySummary?>
    /** Açık (aktif) sipariş var: ev kuralı vardiyayı bitirmez (F4.5b; `ShiftMachine.Hooks.busy`). */
    fun busy(): Boolean = stages.value.busy

    object NONE : OrderEvents {
        override val offers: StateFlow<List<OfferSummary>> = MutableStateFlow<List<OfferSummary>>(emptyList()).asStateFlow()
        override val stages: StateFlow<TripStages> = MutableStateFlow(TripStages.EMPTY).asStateFlow()
        override val day: StateFlow<DaySummary?> = MutableStateFlow<DaySummary?>(null).asStateFlow()
    }
}

/**
 * 1 Hz scooter örnekleri arasındaki enerji adımı (RS `ScooterSamples.Step`; `OrderFlow` → `DeliveryCore.addEnergy`'e gider).
 * [usedWh] bataryalardan çıkan, [recoveredWh] içine giren (şarj ya da harici paketin iç paketi beslemesi; G3'te geri kazanım yok),
 * [ms] adımın süresi, [complete] false = harici paket bilindiği hâlde bu adımda okunmadı (D10: Wh değil, yalnız ölçüm boşluğu).
 */
data class EnergyStep(val usedWh: Double, val recoveredWh: Double, val ms: Long, val complete: Boolean = true)

/**
 * 2 telefon modunda zamanında gelmeyen enerji yanıtı (LINK.md 4.6): [fromWallMs]–[toWallMs] penceresi (isteyenin saati) ve blok.
 * `:economics` aynı pencerenin ölçülmemiş satırına düzeltme satırı yazar.
 */
data class LateEnergy(val fromWallMs: Long, val toWallMs: Long, val energy: EnergyBlock)

/**
 * Scooter (`:scooter` → `:orders`, `:economics`, `:map`). Uzak uygulamada (2 telefon, Provider) [energy] bağlıyken kısa bekler;
 * zamanında gelmeyen yanıt sonra [late]'e düşer (tek telefonda boş).
 */
interface ScooterBridge {
    fun orderAccepted(tripId: String, atWallMs: Long)
    fun orderDone(tripId: String, atWallMs: Long)
    /** Kapalı pencere `[from, to]`; ölçülemezse `not_measured` blok, kaynak yoksa null. */
    suspend fun energy(fromWallMs: Long, toWallMs: Long): EnergyBlock?
    /** İç batarya %, kare ≤15 sn tazeyse; yoksa null. */
    fun batteryPct(): Double?
    val live: StateFlow<ScooterLive?>
    /** Bağlantı okurken her saniye bir adım (A5.3, SCOOTER.md 12.2); `:orders` vardiyadayken toplar. `NONE` adım üretmez. */
    val steps: SharedFlow<EnergyStep>
    val late: SharedFlow<LateEnergy> get() = NO_LATE

    object NONE : ScooterBridge {
        override fun orderAccepted(tripId: String, atWallMs: Long) {}
        override fun orderDone(tripId: String, atWallMs: Long) {}
        override suspend fun energy(fromWallMs: Long, toWallMs: Long): EnergyBlock? = null
        override fun batteryPct(): Double? = null
        override val live: StateFlow<ScooterLive?> = MutableStateFlow<ScooterLive?>(null).asStateFlow()
        override val steps: SharedFlow<EnergyStep> = MutableSharedFlow<EnergyStep>().asSharedFlow()
    }

    private companion object {
        val NO_LATE: SharedFlow<LateEnergy> = MutableSharedFlow<LateEnergy>().asSharedFlow()
    }
}

/** Navigasyon (`:map` → `:orders`, `:link`). */
interface NavPort {
    val route: StateFlow<RouteStatus?>
    fun open(target: NavTarget)

    object NONE : NavPort {
        override val route: StateFlow<RouteStatus?> = MutableStateFlow<RouteStatus?>(null).asStateFlow()
        override fun open(target: NavTarget) {}
    }
}

/** Hava (`:map` → `:orders` R15, `:economics`). En çok 90 dk eski; yoksa null. */
interface WeatherPort {
    fun current(): WeatherNow?

    object NONE : WeatherPort {
        override fun current(): WeatherNow? = null
    }
}

/**
 * Menzil girdileri (N5; `:map` uygular, `:economics` tüketir — `economics=core,orders`, `map=core` sınırı korunur; MAP.md 10.6).
 * Batarya: taze BLE % ya da Y9 tahmini; rota: harita verisiyle sürüş kilometresi, süresi ve enerjisi. `NONE` veri uydurmaz.
 */
interface RangePort {
    fun battery(): RangeBattery?

    /** [from] → [to] sürüş; harita hazır değilse ya da rota yoksa null. */
    suspend fun rideTo(fromLat: Double, fromLon: Double, toLat: Double, toLon: Double): RangeLeg?

    object NONE : RangePort {
        override fun battery(): RangeBattery? = null
        override suspend fun rideTo(fromLat: Double, fromLon: Double, toLat: Double, toLon: Double): RangeLeg? = null
    }
}

/**
 * Kalan batarya: [source] `ble_fresh` (taze scooter değeri) ya da `estimator` (Y9 tahmini); [atMs] ölçüm/tahmin anı. [pct] ve [wh] iç paket;
 * S47 B2a: ikinci (harici) paket [externalWh] (yoksa 0) ve yüzdesi [externalPct] (yoksa null); iki paketin toplamı [totalWh].
 */
data class RangeBattery(
    val pct: Double, val wh: Double, val source: String, val atMs: Long, val externalWh: Double = 0.0, val externalPct: Double? = null,
) {
    val totalWh: Double get() = wh + externalWh

    companion object {
        const val BLE_FRESH = "ble_fresh"
        const val ESTIMATOR = "estimator"
    }
}

/** Bir sürüş bacağı: [km], [minutes], [wh]. */
data class RangeLeg(val km: Double, val minutes: Double, val wh: Double)

/**
 * S48-9C: başka uygulamada tek dokunuş ya da tek kaydırma (`:remote` `LocalTap` → ayrı dokunma servisi `TouchService`; `:app` bağlar).
 * Ekran okuma servisi (`WatchService`) bunu görmez, dokunma yetkisi yoktur. Tek kullanıcı müşteri bilgisini açma kuralı
 * (`CustomerInfoOpener`, kullanıcı kararı S48d); otomatik kabul yok. [ready] false iken (servis kapalı ya da uzaktan paylaşım sürüyor)
 * hiçbir şey yapılmaz. Koordinatlar ekran pikseli; sonuç "verildi mi" (yapıldığı doğrulanmaz). `NONE` hiç dokunmaz.
 */
interface TapPort {
    fun ready(): Boolean
    fun tap(x: Int, y: Int): Boolean
    fun swipe(fromX: Int, fromY: Int, toX: Int, toY: Int, durationMs: Int): Boolean

    object NONE : TapPort {
        override fun ready() = false
        override fun tap(x: Int, y: Int) = false
        override fun swipe(fromX: Int, fromY: Int, toX: Int, toY: Int, durationMs: Int) = false
    }
}

/**
 * Bildirim (hepsi → `:core`; G4). Numara yalnız [NotificationIds] tablosundan; YolGo kökenli bildirimler [NotifyPolicy.TIMEOUT_MS]
 * sonra kalkar. Dokununca ne olacağı Android katmanının işi ([tapAction]: vardiya servisine gidecek eylem; null = uygulamayı aç).
 */
interface NotifyPort {
    fun post(n: Notify)
    fun cancel(id: Int)
}

data class Notify(
    val id: Int,
    val channel: String,
    val title: String,
    val text: String,
    /** 0: kendiliğinden kalkmaz. */
    val timeoutMs: Long = 0L,
    val ongoing: Boolean = false,
    val alertOnce: Boolean = true,
    val autoCancel: Boolean = true,
    val tapAction: String? = null,
) {
    init {
        require(NotificationIds.TABLE.values.any { id in it }) { "Bildirim numarası tabloda yok: $id" }
        require(timeoutMs >= 0)
    }
}

/**
 * Modüllerin vardiya işleri ([ShiftMachine.Hooks]) tek yerde (CORE.md 1.11): her modül kendi aşamasında [add] ile takar. Her dinleyici
 * ayrı korunur: birinin hatası ötekileri durdurmaz ([sink]'e kaydedilir). `busy` biri bile evet derse evet; odometre ilk ölçen.
 */
class ShiftListeners(private val sink: () -> FailureSink) : ShiftMachine.Hooks {
    private val list = java.util.concurrent.CopyOnWriteArrayList<Pair<String, ShiftMachine.Hooks>>()

    /** [name] hata kaydının kaynağına eklenir (`shift_start/<name>` gibi). */
    fun add(name: String, hooks: ShiftMachine.Hooks) { list += name to hooks }
    fun remove(hooks: ShiftMachine.Hooks) { list.removeAll { it.second === hooks } }

    private inline fun each(source: String, block: (ShiftMachine.Hooks) -> Unit) {
        for ((name, h) in list) guarded("$source/$name", sink()) { block(h) }
    }

    override fun onNewShift(nowMs: Long, reason: String) = each("shift_start") { it.onNewShift(nowMs, reason) }
    override fun onRunning() = each("shift_orders") { it.onRunning() }
    override fun onFix(fix: GpsFix, speedMps: Double?, nowMs: Long) = each("gps_orders") { it.onFix(fix, speedMps, nowMs) }
    override fun onDistance(m: Double) = each("gps_orders") { it.onDistance(m) }
    override fun onEnd(startMs: Long, nowMs: Long, reason: String) = each("shift_end") { it.onEnd(startMs, nowMs, reason) }
    override fun busy(): Boolean = list.any { (name, h) -> guarded("busy/$name", sink()) { h.busy() } == true }
    override fun odometer(): ShiftDistance.Odo? = list.firstNotNullOfOrNull { (name, h) -> guarded("odometer/$name", sink()) { h.odometer() } }
}
