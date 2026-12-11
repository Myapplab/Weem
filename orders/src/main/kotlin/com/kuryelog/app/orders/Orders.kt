package com.kuryelog.app.orders

import android.annotation.SuppressLint
import android.content.Context
import android.location.Geocoder
import android.os.Handler
import android.os.Looper
import com.kuryelog.app.capture.CaptureState
import com.kuryelog.app.core.CourierDb
import com.kuryelog.app.core.Shift
import com.kuryelog.app.core.Store
import com.kuryelog.logic.capture.Capture
import com.kuryelog.logic.core.Clock
import com.kuryelog.logic.core.KuryelogPrefs
import com.kuryelog.logic.core.Lang
import com.kuryelog.logic.core.LogStore
import com.kuryelog.logic.core.DaySummary
import com.kuryelog.logic.core.NavPort
import com.kuryelog.logic.core.NavTarget
import com.kuryelog.logic.core.OfferSummary
import com.kuryelog.logic.core.OrderEvents
import com.kuryelog.logic.core.ScooterBridge
import com.kuryelog.logic.core.TripStages
import com.kuryelog.logic.core.RangePort
import com.kuryelog.logic.core.WeatherPort
import com.kuryelog.logic.core.ShiftMachine
import com.kuryelog.logic.core.TapPort
import com.kuryelog.logic.orders.CoreEvent
import com.kuryelog.logic.orders.CourierRecords
import com.kuryelog.logic.orders.OfferAnnotator
import com.kuryelog.logic.orders.OrderDaySummary
import com.kuryelog.logic.orders.OrderFlow
import com.kuryelog.logic.orders.OrderObserver
import com.kuryelog.logic.orders.OrderSettings
import com.kuryelog.logic.orders.TripRecord
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Android `:orders` (ORDERS.md 4.14): süreçte tek [OrderFlow] (RS `OrderTracker` nesnesi) ve onun Android'e ait [OrderFlow.Env]'i
 * (`courier.db`, tercihler, gün dosyaları, saat, pil, `Geocoder`, bildirim ve pencere istekleri). `:app` açılışta `Capture.sink`,
 * `CaptureState.host` ve `ShiftListeners`'a bağlar (ORDERS.md 4.2 sırası).
 */
// Yalnız uygulama bağlamı tutulur (Activity değil): sızıntı yok.
@SuppressLint("StaticFieldLeak")
object Orders {
    @Volatile private var app: Context? = null
    @Volatile private var instance: OrderFlow? = null
    @Volatile private var env: AndroidEnv? = null

    /** Süreçteki tek sipariş akışı (ilk çağrıda kurulur). */
    fun flow(ctx: Context): OrderFlow = instance ?: synchronized(this) {
        instance ?: AndroidEnv(ctx.applicationContext.also { app = it }).also { env = it }.let(::OrderFlow).also { instance = it }
    }

    /** Akışın `courier.db` bağlantısı: Siparişler sekmesinin okuyucuları (A3.8) aynı bağlantıyı kullanır. */
    fun records(ctx: Context): CourierRecords { flow(ctx); return env!!.db }

    /** Scooter dikişi (SCOOTER.md 12.2): `:app` bağlayana dek `NONE` (teklif anı pili ve sipariş enerjisi yok). `:orders` `:scooter`'ı tanımaz. */
    @Volatile var scooter: ScooterBridge = ScooterBridge.NONE
        private set
    /** Hava dikişi (R15, MAP.md 10.10): `:app` bağlayana dek `NONE` (teklif satırında hava yok). `:orders` `:map`'i tanımaz. */
    @Volatile var weather: WeatherPort = WeatherPort.NONE
        private set
    fun bindWeather(port: WeatherPort) { weather = port }
    /** N5 menzil dikişi (A10.4e, MAP.md 10.6): `:app` bağlayana dek `NONE` (menzil girdisi ve uyarı yok). */
    @Volatile var range: RangePort = RangePort.NONE
        private set
    fun bindRange(port: RangePort) { range = port }
    /** S48-9C dokunuş dikişi: `:app` `:remote`'un `LocalTap`'ini bağlar; bağlanana dek `NONE` (müşteri bilgisini açma kuralı yalnız Wolt'u öne getirir). */
    @Volatile var tap: TapPort = TapPort.NONE
        private set
    fun bindTap(port: TapPort) { tap = port }
    private var infoJob: Job? = null
    /** S48-9C: müşteri bilgisini açma kuralı ([CustomerInfoRuntime]); `:app` ışıkta durmayı (`:map` gün motoru) ve tek telefon mu (`:link`) verir. */
    fun bindCustomerInfo(ctx: Context, atLight: () -> Boolean, singlePhone: () -> Boolean) {
        if (infoJob != null) return
        val app = ctx.applicationContext
        infoJob = CustomerInfoRuntime(app, flow(app), { tap }, atLight, singlePhone).start(scope)
    }
    /**
     * S48-4 rota dikişi: `:app` bağlayana dek `NONE` (sipariş rotası açılmaz, rota durumu akışa gitmez). Rota durumu ([NavPort.route]) akışa
     * ([OrderFlow.navigation]: D9/M20 hedefi, yinelenen açma denetimi) gider; [OrderFlow.Env.openRoute] [NavPort.open]'a ana iş parçacığında. `:orders` `:map`'i tanımaz.
     */
    @Volatile var navPort: NavPort = NavPort.NONE
        private set
    private var routeJob: Job? = null
    private var walkJob: Job? = null
    /** S48-5: adım sensörü yalnız hedefe ≤ 50 m kalındığında ([OrderFlow.walkArmed]) açılır; 2 sn'de bir denetlenir. */
    private fun startWalkSensor(ctx: Context) {
        if (walkJob != null) return
        val app = ctx.applicationContext
        val flow = flow(app)
        val sensor = WalkSensor(app, flow)
        walkJob = scope.launch {
            while (true) {
                Store.guarded(app, "walk_sensor") { sensor.sync(Store.shiftOn(app) && flow.walkArmed()) }
                delay(2_000)
            }
        }
    }
    fun bindNav(ctx: Context, port: NavPort) {
        navPort = port
        routeJob?.cancel()
        val flow = flow(ctx)
        val app = ctx.applicationContext
        routeJob = scope.launch {
            port.route.collect { r -> Store.guarded(app, "order_nav_route") { flow.navigation(r, System.currentTimeMillis()) } }
        }
    }
    /** S48-4 E2: yerel (ağsız) adres → koordinat, `:app` bağlar (Plus Code); bağlanana dek hep null. `:orders` `:map`'i tanımaz. */
    @Volatile var localCoordinate: (String) -> DoubleArray? = { null }
        private set
    fun bindLocalCoordinate(resolve: (String) -> DoubleArray?) { localCoordinate = resolve }
    private var stepJob: Job? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /**
     * `:app` açılışta: teklif anında scooter pili ve sipariş başına enerji ([OrderFlow.Env.scooter]). Bağlantı okurken her saniyelik adım
     * ekrandaki siparişe gider ([OrderFlow.scooterEnergy]; vardiya kapalıysa yok sayar). Akış kurallarına dokunmaz; hata kaydedilir.
     */
    fun bindScooter(ctx: Context, bridge: ScooterBridge) {
        scooter = bridge
        stepJob?.cancel()
        val flow = flow(ctx)
        val app = ctx.applicationContext
        stepJob = scope.launch {
            bridge.steps.collect { step -> Store.guarded(app, "scooter_energy") { flow.scooterEnergy(step.usedWh, step.recoveredWh, step.ms, step.complete) } }
        }
    }

    @Volatile private var eventsInstance: OrderEvents? = null

    /**
     * WEEM `OrderEvents` (plan 4.3; A8.3, LINK.md 4.2): akış vardiyadayken yarım saniyede, kapalıyken 5 sn'de bir okunur ([OrderFlow.offers],
     * [OrderFlow.stages]); gün özeti ([OrderDaySummary]) 5 sn'de bir. `:map` aşama izleyicisi ve 2 telefon modu (Provider) bunu dinler.
     */
    fun events(ctx: Context): OrderEvents = eventsInstance ?: synchronized(this) {
        eventsInstance ?: FlowEvents(ctx.applicationContext, flow(ctx)).also { eventsInstance = it }
    }

    private class FlowEvents(private val app: Context, private val flow: OrderFlow) : OrderEvents {
        private val offersFlow = MutableStateFlow<List<OfferSummary>>(emptyList())
        private val stagesFlow = MutableStateFlow(TripStages.EMPTY)
        private val dayFlow = MutableStateFlow<DaySummary?>(null)
        override val offers: StateFlow<List<OfferSummary>> = offersFlow.asStateFlow()
        override val stages: StateFlow<TripStages> = stagesFlow.asStateFlow()
        override val day: StateFlow<DaySummary?> = dayFlow.asStateFlow()

        init {
            scope.launch {
                var n = 0
                while (true) {
                    val on = Store.shiftOn(app)
                    Store.guarded(app, "order_events") {
                        offersFlow.value = flow.offers()
                        stagesFlow.value = flow.stages()
                        if (n % DAY_EVERY == 0) dayFlow.value = OrderDaySummary.of(Store.log(app).day(), flow.today())
                    }
                    n++
                    delay(if (on) FAST_MS else SLOW_MS)
                    if (!on) n = 0
                }
            }
        }

        private companion object {
            const val FAST_MS = 500L
            const val SLOW_MS = 5_000L
            /** Vardiyada 10 okumada bir (5 sn); kapalıyken her okumada. */
            const val DAY_EVERY = 10
        }
    }

    /**
     * Ekonomi dikişi (ECONOMICS.md 3): `:app` bağlayana dek `NONE` (ekonomi satırı yazılmaz, teklif özetinde puan yok). `:orders`
     * `:economics`'i tanımaz. Akışın ilk girişinden önce bağlanmalı (`restart`/`restored` kancaları ilk girişte bir kez çalışır):
     * `WeemApplication.onCreate` başında, [bind]'dan önce.
     */
    @Volatile var observer: OrderObserver = OrderObserver.NONE
        private set
    @Volatile var annotator: OfferAnnotator = OfferAnnotator.NONE
        private set
    fun bindEconomics(observer: OrderObserver, annotator: OfferAnnotator) {
        this.observer = observer
        this.annotator = annotator
    }

    /** `:app` açılışta: ekran ve bildirim olayları bu akışa, erişilebilirlik servisinin sipariş işleri [OrdersHost]'a (CAPTURE.md 7.1). */
    fun bind(ctx: Context) {
        Capture.sink = flow(ctx)
        CaptureState.host = OrdersHost
        startWalkSensor(ctx)
        AudioRuntime.start(ctx)
    }
    /** ORDERS.md 4.2: `ShiftListeners` sırası `:app`'te — önce bu (cep nakdi M15, CASH PENDING M17), `core.dailyPack`'ten sonra [shiftHooks]. */
    fun cashPendingHooks(ctx: Context): ShiftMachine.Hooks = flow(ctx).cashPendingHooks
    /** RS `OrderTracker.start/location/tick/distance/hasOpenOrder/stop` (`GpsService`). */
    fun shiftHooks(ctx: Context): ShiftMachine.Hooks = flow(ctx)
    /** ZIP içe aktarmadan sonra (RS `safely("import") { OrderTracker.reloadImportedStats(this) }`). */
    fun reloadImportedStats(ctx: Context) = flow(ctx).reloadImportedStats()

    /** RS `I18n.tl`. */
    fun tl(ctx: Context, tr: String, az: String): String = if (Store.lang(ctx) == Lang.AZ) az else tr
    /** RS `OrderTracker.f2`. */
    fun f2(n: Double): String = String.format(Locale.US, "%.2f", n)

    private class AndroidEnv(private val ctx: Context) : OrderFlow.Env {
        override val log: LogStore get() = Store.log(ctx)
        override val prefs: KuryelogPrefs.Values = Store.values(ctx)
        override val db: CourierRecords by lazy { AndroidCourierRecords(CourierDb(ctx)) }
        override val scooter: ScooterBridge get() = Orders.scooter
        override val weather: WeatherPort get() = Orders.weather
        override val observer: OrderObserver get() = Orders.observer
        override val annotator: OfferAnnotator get() = Orders.annotator
        override val clock: Clock = Shift.AndroidClock
        override fun importing(): Boolean = Store.importing
        override fun phoneBattery(): Int? = Store.phoneBattery(ctx)
        override fun tl(tr: String, az: String): String = Orders.tl(ctx, tr, az)
        /** RS `OrderTracker.resolve/resolveRestaurant`: arka planda `Geocoder`, sonuç ana iş parçacığında. */
        override fun geocode(address: String, done: (DoubleArray?) -> Unit) {
            worker.execute {
                val result = runCatching {
                    @Suppress("DEPRECATION")
                    Geocoder(ctx, Locale.getDefault()).getFromLocationName(address, 3)?.firstOrNull { it.hasLatitude() && it.hasLongitude() }
                }.getOrNull()
                main.post { Store.guarded(ctx, "geocode") { done(result?.let { doubleArrayOf(it.latitude, it.longitude) }) } }
            }
        }
        override fun scooterKmh(): Double? = Orders.scooter.live.value?.takeIf { it.fresh }?.scooter?.speedKmh
        override fun localCoordinate(address: String): DoubleArray? = Orders.localCoordinate(address)
        override fun openRoute(target: NavTarget) { main.post { Store.guarded(ctx, "order_route") { Orders.navPort.open(target) } } }
        override fun askCashTip(trip: TripRecord) { CashTipPrompt.ask(ctx, trip) }
        override fun askPocketCash(shiftStartMs: Long) { PocketCashPrompt.ask(ctx, shiftStartMs) }
        override fun notifyReminder(reminder: OrderFlow.Reminder, update: Boolean) { DeliveryReminder.notify(ctx, reminder, update) }
        override fun audioEvent(e: CoreEvent, lat: Double?, lon: Double?) { AudioRuntime.event(ctx, e, lat, lon) }
    }

    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
}

/** [CourierRecords] üstünde Android `courier.db` (`:core` [CourierDb]). */
class AndroidCourierRecords(private val db: CourierDb) : CourierRecords {
    override fun saveTrip(j: JSONObject) = db.saveTrip(j)
    override fun saveOffer(j: JSONObject, result: String?) = db.saveOffer(j, result)
    override fun trips(day: String?): List<JSONObject> = db.trips(day)
    override fun offer(id: String): JSONObject? = db.offer(id)
    override fun offerCount(day: String, result: String): Int = db.offerCount(day, result)
    override fun session(): JSONObject? = db.session()
    override fun session(j: JSONObject) = db.session(j)
    override fun <T> batch(block: () -> T): T = db.batch(block)
    override fun clear() = db.clear()
}
