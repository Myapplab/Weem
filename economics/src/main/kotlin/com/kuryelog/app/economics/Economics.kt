package com.kuryelog.app.economics

import android.annotation.SuppressLint
import android.content.Context
import android.os.SystemClock
import com.kuryelog.app.core.Shift
import com.kuryelog.app.core.Store
import com.kuryelog.app.orders.Orders
import com.kuryelog.logic.core.Clock
import com.kuryelog.logic.core.KuryelogPrefs
import com.kuryelog.logic.core.LogStore
import com.kuryelog.logic.core.RangePort
import com.kuryelog.logic.core.ScooterBridge
import com.kuryelog.logic.core.WeatherPort
import com.kuryelog.logic.economics.DaySummaries
import com.kuryelog.logic.economics.EconomicsObserver
import com.kuryelog.logic.economics.OfferScoreBook
import com.kuryelog.logic.economics.insights.Insights
import com.kuryelog.logic.economics.insights.RestaurantWaitBook
import com.kuryelog.logic.economics.insights.LogInsightsSource
import com.kuryelog.logic.core.Lang
import com.kuryelog.logic.orders.LogOrdersSource
import com.kuryelog.logic.orders.TripRecord

/**
 * Android `:economics` (ECONOMICS.md 0, 3): süreçte tek [EconomicsObserver] (RS `OrderTracker`'ın ekonomi kısmı) ve onun ortamı (gün
 * dosyaları, `kuryelog` tercihleri, saat, scooter köprüsü); E4 okuyucusu [OfferScoreBook]. `:app` açılışta [bind] ile `:orders`
 * akışına bağlar (akışın ilk girişinden önce). Ağ yok.
 */
// Yalnız uygulama bağlamı tutulur (Activity değil): sızıntı yok.
@SuppressLint("StaticFieldLeak")
object Economics {
    @Volatile private var instance: EconomicsObserver? = null
    @Volatile private var book: OfferScoreBook? = null
    @Volatile private var waits: RestaurantWaitBook? = null
    @Volatile private var heatStore: EarningsHeatStore? = null

    /** Süreçteki tek ekonomi gözlemcisi (ilk çağrıda kurulur). */
    fun observer(ctx: Context): EconomicsObserver = instance ?: synchronized(this) {
        instance ?: EconomicsObserver(AndroidEnv(ctx.applicationContext)).also { instance = it }
    }

    /** `:app` açılışta, `Orders.bind`'dan önce: kancalar ve teklif özeti eklentisi `:orders` akışına (ECONOMICS.md 3). */
    fun bind(ctx: Context) {
        val o = observer(ctx)
        Orders.bindEconomics(o, o)
    }

    /** E4: puanlar ve benim puanım (Siparişler → "Teklif puanı", sipariş kartı). */
    fun scores(ctx: Context): OfferScoreBook = book ?: synchronized(this) {
        book ?: OfferScoreBook(observer(ctx), Store.log(ctx)::day, Shift.AndroidClock::wallMs).also { book = it }
    }

    /** S47 C3b: restoran bekleme tablosu (teklif rozeti + sipariş kartı); saklı + canlı siparişlerden, 10 dk önbellekli. */
    fun restaurantWaits(ctx: Context): RestaurantWaitBook = waits ?: synchronized(this) {
        waits ?: RestaurantWaitBook({
            val src = LogOrdersSource(Store.log(ctx), Orders.records(ctx), Store.values(ctx), Shift.AndroidClock, Orders.flow(ctx))
            val live = src.live()
            val ids = live.mapTo(HashSet()) { it.id }
            live + src.stored().filter { it.id !in ids }
        }, Shift.AndroidClock::wallMs).also { waits = it }
    }

    /** N4/N8 (A4.2): gün sonu raporu; ayarlar `kuryelog`'tan, enerji gün dosyalarından, her çağrıda taze okunur. */
    fun daySummaries(ctx: Context): DaySummaries = DaySummaries(Store.log(ctx), Store.values(ctx))

    /** S47 C0: Siparişler → "Analiz" sayfasının salt okunur içeriği; veri `OrdersAccess.source` ile aynı dosyalar ve canlı akış. */
    fun insights(ctx: Context, lang: Lang): Insights {
        val log = Store.log(ctx); val prefs = Store.values(ctx)
        val orders = LogOrdersSource(log, Orders.records(ctx), prefs, Shift.AndroidClock, Orders.flow(ctx))
        return Insights(LogInsightsSource(orders, log, prefs), lang)
    }

    /** S47 C1b: haritadaki kazanç katmanının arka plan hesabı (süreçte tek). */
    fun heat(ctx: Context): EarningsHeatStore = heatStore ?: synchronized(this) {
        heatStore ?: EarningsHeatStore(ctx.applicationContext).also { heatStore = it }
    }

    /** Sipariş kartının "Teklif puanı" satırı (`OrdersSource.offerScoreLine`); teklifsiz siparişte null. */
    fun cardLine(ctx: Context, trip: TripRecord, tl: (String, String) -> String): String? = scores(ctx).cardLine(trip, tl)

    private class AndroidEnv(private val ctx: Context) : EconomicsObserver.Env {
        override val log: LogStore get() = Store.log(ctx)
        override val prefs: KuryelogPrefs.Values = Store.values(ctx)
        override val clock: Clock = Shift.AndroidClock
        /** A5.3 köprüsü (`Orders.bindScooter`): bağlı değilse `NONE` → enerji `not_measured`.  */
        override val scooter: ScooterBridge get() = Orders.scooter
        /** A6.7 köprüsü (`Orders.bindWeather`): bağlı değilse `NONE` → hava alanları boş. */
        override val weather: WeatherPort get() = Orders.weather
        override fun monoNs(): Long = SystemClock.elapsedRealtimeNanos()
        /** A10.4e köprüsü (`Orders.bindRange`): bağlı değilse `NONE` → menzil girdisi yok. */
        override val range: RangePort get() = Orders.range
        /** S47 C3b: restoran bekleme tablosu (teklif rozeti). */
        override val restaurantWaits: RestaurantWaitBook get() = Economics.restaurantWaits(ctx)
        /** N5 rota hesabı teklif karesini bekletmez: tek arka plan iş parçacığı. */
        override fun background(task: () -> Unit) = rangeWorker.execute { runCatching(task).onFailure { Store.log(ctx).failure("range_inputs", it) } }
    }

    private val rangeWorker = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "weem-range").apply { isDaemon = true } }
}
