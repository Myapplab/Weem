package com.kuryelog.app.map

import android.os.SystemClock
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.kuryelog.logic.core.Lang
import com.kuryelog.logic.map.geo.Geo
import com.kuryelog.logic.map.geo.GeoPoint
import com.kuryelog.logic.map.nav.ApproachZoom
import com.kuryelog.logic.map.nav.ArrivalFocus
import com.kuryelog.logic.map.nav.NavController
import com.kuryelog.logic.map.nav.NavState
import com.kuryelog.logic.map.nav.Refollow
import com.kuryelog.logic.map.nav.RouteMeasure
import com.kuryelog.logic.map.roads.RoadState
import com.kuryelog.logic.map.roads.WwQuestion
import com.kuryelog.logic.map.route.Plan
import com.kuryelog.logic.map.route.RideMode
import com.kuryelog.logic.map.settings.MapSettings
import com.kuryelog.logic.map.ui.CameraEase
import com.kuryelog.logic.map.ui.FollowCamera
import com.kuryelog.logic.map.ui.MapCamera
import com.kuryelog.logic.map.ui.RouteLayer
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/*
 * S47 A3 (OPTIMIZASYON 5 #3): harita ekranının GPS fix'i başına değişen parçaları. Rota ilerlemesi, batarya, rota ortalama hızı ve yol öğrenme durumu
 * yalnız onları gösteren küçük bileşenlerde okunur; `LiveMap` gövdesi fix başına yeniden oluşmaz. Kamera döngüsü ve takip bayrakları `MapScreen`'den aynen taşındı.
 */

/** Kamera takip bayrakları ve kamera komutu (S38–S44 kuralları; `MapScreen`'den aynen taşındı). Kare başına yazılan alanlar kompozisyonda okunmaz. */
@Stable
internal class MapCameraControl {
    var follow by mutableStateOf(true)
    var headingUp by mutableStateOf(true)
    var autoZoom by mutableStateOf(true)
    val spot = CameraSpot()
    var navZoom by mutableDoubleStateOf(MapCamera.STANDARD_ZOOM)
    var cameraSeq by mutableIntStateOf(0)
    val cameraState = mutableStateOf<MapCameraCommand?>(null)
    // Takip elle dokunmayla mı bırakıldı (yeni rotada sığdırma da bırakır; o 5 sn sonra kendisi döner).
    var freeByGesture by mutableStateOf(false)
    var lastGestureMs by mutableLongStateOf(0L)
    // S42: yalnız harita (haritaya dokunuş açar/kapatır, elle hareket açar; konuma dönüşte paneller geri gelir).
    var mapOnly by mutableStateOf(false)
    var viewport by mutableStateOf(IntSize.Zero)
    // S44: konuma dönüş kamerayı sıçratmaz; takip kamerası ([FollowCamera]) bulunduğu yerden işarete kayar, zoom da yumuşakça gelir.
    var followSeq by mutableIntStateOf(0)

    fun command(center: GeoPoint, z: Double?, bearing: Double?, force: Boolean = false, animate: Boolean = false) {
        val last = cameraState.value
        // Takipte aynı kamera yeniden gönderilmez (duran işaret, kuzey-yukarıda dönen koni); sığdırma her zaman gider (arada elle kaydırılmış olabilir).
        if (!force && last != null && last.center == center && last.zoom == z && last.bearing == bearing) return
        cameraSeq++
        cameraState.value = MapCameraCommand(cameraSeq, center, zoom = z, bearing = bearing, animate = animate)
    }

    fun recenter(resetZoom: Boolean = true) {
        follow = true
        freeByGesture = false
        mapOnly = false
        if (resetZoom) { autoZoom = true; navZoom = spot.zoom }
        followSeq++
    }
}

/**
 * Kamera etkileri (aynen taşındı): yeni rotada sığdırma, elle dokunmadan sonra takibe dönüş, takip döngüsü. Kalan yol (yaklaşma zoom'u) döngü içinde
 * `navCtl.progress.value`'dan okunur (S47 A3; önceden ekranın en üstünde toplanıp her fix'te ekranı yeniden oluşturuyordu).
 */
@Composable
internal fun FollowCameraEffects(
    cc: MapCameraControl, puckState: State<PuckView?>, nav: NavState, focusOn: Boolean, google: Boolean, navCtl: NavController, runtime: NavRuntime,
) {
    val density = LocalDensity.current
    val navNow by rememberUpdatedState(nav)
    // Yeni rota: bütün rota + konum ekrana sığar, takip durur, 5 sn sonra konuma dönülür.
    LaunchedEffect(nav.seq) {
        if (nav.seq == 0 || !nav.hasRoute || cc.viewport == IntSize.Zero) return@LaunchedEffect
        val pts = RouteLayer.fitPoints(nav.plan, puckState.value?.point ?: navCtl.here())
        val w = with(density) { cc.viewport.width.toDp().value.toDouble() }
        val h = with(density) { cc.viewport.height.toDp().value.toDouble() }
        val cam = if (google) {
            val gp = MapCamera.GOOGLE_PADDING_DP
            RouteLayer.fit(pts, w - gp[0] - gp[2], h - gp[1] - gp[3], IntArray(4) { RouteLayer.GOOGLE_FIT_PAD })
        } else {
            RouteLayer.fit(pts, w, h)
        } ?: return@LaunchedEffect
        cc.follow = false
        cc.freeByGesture = false
        cc.mapOnly = false
        // S44: sığdırma kayarak (önceden tek karede sıçrardı).
        cc.command(GeoPoint(cam.lat, cam.lon), cam.zoom, 0.0, force = true, animate = true)
        val fittedAt = System.currentTimeMillis()
        delay(RouteLayer.REFOLLOW_AFTER_FIT_MS)
        if (!cc.follow && cc.lastGestureMs < fittedAt) cc.recenter()
    }
    // Elle dokunmadan sonra: rota açıkken 10 sn → takip + otomatik zoom; rota yokken hareketteyken 8 sn → takip (ölçek korunur). S42: süre son elle
    // hareketin bittiği andan (kamera durunca) sayılır; önceden dokunuşun başladığı andan sayılıyordu (MAP.md 7.10 "son dokunuştan").
    LaunchedEffect(cc.follow, cc.freeByGesture) {
        if (cc.follow || !cc.freeByGesture) return@LaunchedEffect
        while (true) {
            delay(1_000)
            when (ApproachZoom.refollowAfterGesture(navNow.hasRoute, runtime.speedKmh >= MOVING_KMH, System.currentTimeMillis() - cc.lastGestureMs)) {
                Refollow.FOLLOW_AUTO_ZOOM -> { cc.recenter(); break }
                Refollow.FOLLOW_KEEP_ZOOM -> { cc.recenter(resetZoom = false); break }
                Refollow.NONE -> Unit
            }
        }
    }
    // Takip (S38): işaret her değişince (kayma ~30 fps, pusulayla dönüş) kamera da kayar ve döner; yön-yukarıda kamera yönü işaretin yönü (dururken pusula,
    // hareketteyken GPS yönü + anlık dönüş). Rota açıkken yaklaşma zoom'u, varış odağında ben + hedef aynı karede; yaklaşma zamana bağlı.
    // S44: merkez, yön ve zoom hedefe yumuşakça gelir (konuma dönüş, sığdırmadan takibe, odağa giriş/çıkış); hedefe varılana dek her karede,
    // sonra yalnız işaret değişince çizilir. Rota yokken otomatik zoom standart yakınlığa kayar (önceden konum düğmesinde sıçrardı).
    LaunchedEffect(cc.follow, cc.headingUp, focusOn, cc.followSeq) {
        if (!cc.follow) return@LaunchedEffect
        var lastMs = 0L
        var cam: FollowCamera? = null
        while (true) {
            val p = puckState.value
            if (p == null) { snapshotFlow { puckState.value }.first { it != null }; continue }
            if (!cc.follow) return@LaunchedEffect
            val now = SystemClock.uptimeMillis()
            val dt = if (lastMs == 0L) EASE_STEP_MS else now - lastMs
            lastMs = now
            val spot = cc.spot
            val c = cam ?: FollowCamera.start(spot.center?.lat, spot.center?.lon, spot.bearing, p.point.lat, p.point.lon).also { cam = it }
            val st = navNow
            val dest = st.activeStop?.point
            var target = p.point
            val wantZoom: Double?
            if (focusOn && dest != null && cc.viewport != IntSize.Zero) {
                val shortPx = with(density) { minOf(cc.viewport.width, cc.viewport.height).toDp().value.toInt() }
                val f = ArrivalFocus.focusCamera(p.point.lat, p.point.lon, dest.lat, dest.lon, shortPx)
                target = GeoPoint(f.lat, f.lon)
                wantZoom = f.zoom
            } else if (cc.autoZoom && st.hasRoute) {
                val park = st.plan?.legs?.firstOrNull()?.parkPoint
                // Kalan yol: rota üstündeyse ölçüm, değilse park noktasına kuş uçuşu (MAP.md 7.10).
                val remaining = measuredOf(navCtl.progress.value) ?: park?.let { Geo.haversine(p.point.lat, p.point.lon, it.lat, it.lon) }
                wantZoom = ApproachZoom.zoomFor(runtime.speedKmh, remaining)
            } else {
                wantZoom = if (cc.autoZoom) MapCamera.STANDARD_ZOOM else null
            }
            val z = wantZoom?.let { w ->
                cc.navZoom += (w - cc.navZoom) * CameraEase.factor(if (focusOn) FOCUS_EASE else ZOOM_EASE, EASE_STEP_MS, dt)
                if (abs(w - cc.navZoom) < ZOOM_DONE) cc.navZoom = w
                cc.navZoom
            }
            val (lat, lon, bearing) = c.step(p.point.lat, p.point.lon, target.lat, target.lon, if (cc.headingUp) p.heading else 0.0, dt)
            cc.command(GeoPoint(lat, lon), z, bearing)
            val zoomDone = wantZoom == null || cc.navZoom == wantZoom
            // Hedefe varıldıysa yeni kare yalnız işaret değişince; değilse bir sonraki ekran karesinde.
            if (c.settled && zoomDone) snapshotFlow { puckState.value }.first { it !== p } else withFrameMillis { }
        }
    }
}

/** Rota üstündeyse ölçülen kalan yol (varış odağı ve yaklaşma zoom'u yalnız ölçümle; MAP.md 7.10). */
internal fun measuredOf(m: RouteMeasure?): Double? = m?.takeIf { it.onRoute }?.remainingM

/**
 * Varış odağı (MAP.md 7.10): kalan yol akıştan toplanır, kural aynı (`ArrivalFocusTracker`). Gizliyken (S39) son ölçüm kalır; görünür olunca güncel değerle sürer.
 */
@Composable
internal fun ArrivalFocusEffect(navCtl: NavController, visible: Boolean, hasRoute: Boolean, onUpdate: (hasRoute: Boolean, measured: Double?) -> Unit) {
    val last = remember(navCtl) { arrayOfNulls<Double>(1) }
    val update by rememberUpdatedState(onUpdate)
    LaunchedEffect(navCtl, visible, hasRoute) {
        if (!visible) { update(hasRoute, last[0]); return@LaunchedEffect }
        navCtl.progress.map { measuredOf(it) }.distinctUntilChanged().collect { m ->
            last[0] = m
            update(hasRoute, m)
        }
    }
}

/**
 * Sol göstergeler (A6.7) canlı girdileriyle: rota ilerlemesi, batarya ve rota ortalama hızı burada toplanır (S47 A3). Hız seçenekleri yalnız
 * `settings.paramsFor(batarya %)` sonucu, plan ya da seçimler değişince yeniden hesaplanır (eşik davranışı aynı).
 */
@Composable
internal fun LiveMapMetrics(
    plan: Plan?, mode: RideMode, settings: MapSettings, visible: Boolean, nowMs: Long, lang: Lang,
    progressFlow: StateFlow<RouteMeasure?>, batteryRt: BatteryRuntime,
    onMode: (RideMode) -> Unit, onSpeedChoices: (List<Double>) -> Unit, onRoadDetails: () -> Unit,
) {
    val ctx = LocalContext.current
    val progress by progressFlow.collectWhile(visible)
    val batteryState = batteryRt.state.collectWhile(visible)
    val battery by batteryState
    val routeSpeed by remember { RideLogRuntime.get(ctx) }.routeSpeed.collectWhile(visible)
    val params by remember(settings, batteryState) { derivedStateOf { settings.paramsFor(batteryState.value.percent) } }
    val speeds = remember(plan, params, settings.speedChoices) { speedOptionsFor(plan, params, settings.speedChoices) }
    MapMetrics(
        MapMetricsState(
            plan = plan, mode = mode, measure = progress, battery = battery, scooterSource = batteryRt.live, speeds = speeds, avgKmh = routeSpeed.first, nowMs = nowMs,
            speedChoices = settings.speedChoices, lowBatteryPct = settings.lowBatteryPct,
        ),
        lang,
        onMode = onMode,
        onSpeedChoices = onSpeedChoices,
        onRoadDetails = onRoadDetails,
    )
}

/** Ters yön kartının girdisi: yalnız bu alanlar değişince kart yeniden oluşur (yol öğrenme durumu fix başına yayınlar). */
private data class WwInput(val question: WwQuestion?, val liveName: String?, val liveRatioPct: Int?)

private fun wwInputOf(s: RoadState): WwInput {
    val live = s.live
    val ratio = live?.let { l -> s.k.ww[l.way]?.takeIf { it.passes > 0 }?.let { (it.ratio * 100).roundToInt() } }
    return WwInput(s.question, live?.name, ratio)
}

/**
 * Y12 kartları (MAP.md 9.4.4): kalite sorusu ve ters yön kartı; varış odağında yalnız ters yön kartı. Ters yön sorusunun "~N sn" sayacı için saniyelik saat
 * yalnız soru açıkken ve yalnız bu bileşende (S47 A3).
 */
@Composable
internal fun LiveWrongWay(roads: RoadsRuntime, visible: Boolean, focusOn: Boolean, mapOnly: Boolean, lang: Lang) {
    val qualityAsk by roads.prompt.state.collectAsState()
    val ww by roads.book.states.collectMapWhile(visible, ::wwInputOf)
    var nowMsFast by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val askOpen = ww.question != null
    LaunchedEffect(askOpen) {
        while (askOpen) {
            nowMsFast = System.currentTimeMillis()
            delay(1_000)
        }
    }
    val q = ww.question
    val wwView = if (q != null) {
        WrongWayView(true, q.pass.name, q.pass.incidents, (20 - ((nowMsFast - q.askedAtMs) / 1000).toInt()))
    } else if (ww.liveName != null) {
        WrongWayView(liveName = ww.liveName, liveRatioPct = ww.liveRatioPct)
    } else {
        WrongWayView()
    }
    Column(Modifier.fillMaxWidth()) {
        if (!focusOn && !mapOnly) qualityAsk?.let { RoadPromptCard(it, lang) }
        // Yalnız harita kipinde yalnız ters yön sorusu (20 sn), canlı şerit yok.
        val shown = if (mapOnly) wwView.copy(liveName = null) else wwView
        WrongWayCard(shown, lang, onAnswer = { roads.book.answer(it) }, onReport = { roads.book.reportProblem() }, modifier = Modifier.padding(horizontal = 8.dp))
    }
}

/**
 * S39: [active] değilken akış izlenmez (son değer kalır), etkin olunca güncel değerle sürer. Gizli harita sekmesi (kabuk arkada tutar) her GPS adımında yeniden
 * oluşmasın diye.
 */
@Composable
internal fun <T> StateFlow<T>.collectWhile(active: Boolean): State<T> {
    val state = remember(this) { mutableStateOf(value) }
    LaunchedEffect(this, active) { if (active) collect { state.value = it } }
    return state
}

/** [collectWhile] gibi, ama yalnız [transform] sonucu değişince yayınlar (S47 A3: tam nesne yerine gereken alan). [transform] saf olmalı. */
@Composable
internal fun <T, R> StateFlow<T>.collectMapWhile(active: Boolean, transform: (T) -> R): State<R> {
    val state = remember(this) { mutableStateOf(transform(value)) }
    LaunchedEffect(this, active) { if (active) this@collectMapWhile.map(transform).distinctUntilChanged().collect { state.value = it } }
    return state
}

/** Kameranın son durduğu yer (her karede değişir; durum değil, okuyan yeniden oluşmaz). */
internal class CameraSpot {
    var center: GeoPoint? = null
    var zoom = MapCamera.STANDARD_ZOOM
    var bearing: Double? = null
}

/** Hareket hâli (rota yokken dokunmadan sonra takibe dönüş). */
private const val MOVING_KMH = 3.0
/** Otomatik yakınlık her [EASE_STEP_MS]'lik adımda hedefe bu oranda yaklaşır (YolGo kare başı %4; WEEM 80 ms'de; S38: kare temposundan bağımsız). */
private const val ZOOM_EASE = 0.15
private const val FOCUS_EASE = 0.25
private const val EASE_STEP_MS = 80L
/** Zoom hedefe bu kadar yaklaşınca varılmış sayılır (sonra kare yalnız işaret değişince). */
private const val ZOOM_DONE = 0.005
