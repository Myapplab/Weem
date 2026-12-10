package com.kuryelog.app.map

import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.kuryelog.app.BuildConfig
import com.kuryelog.app.ShiftCard
import com.kuryelog.app.core.Home
import com.kuryelog.app.core.ShiftHub
import com.kuryelog.app.economics.Economics
import com.kuryelog.app.safely
import com.kuryelog.app.ui.ConfirmDialog
import com.kuryelog.app.ui.NoticeDialog
import com.kuryelog.app.ui.WeemRadius
import com.kuryelog.app.ui.WeemSpace
import com.kuryelog.app.ui.WeemType
import com.kuryelog.logic.core.Lang
import com.kuryelog.logic.core.NavOrigin
import com.kuryelog.logic.economics.insights.EarningsHeat
import com.kuryelog.logic.map.geo.Geo
import com.kuryelog.logic.map.geo.GeoPoint
import com.kuryelog.logic.map.graph.MapDataState
import com.kuryelog.logic.map.graph.Poi
import com.kuryelog.logic.map.graph.WayFlag
import com.kuryelog.logic.map.nav.ArrivalFocusTracker
import com.kuryelog.logic.map.nav.NavHaptic
import com.kuryelog.logic.map.route.QualityRating
import com.kuryelog.logic.map.route.RideMode
import com.kuryelog.logic.map.ui.BikewayLayerRules
import com.kuryelog.logic.map.ui.BikewayMenu
import com.kuryelog.logic.map.ui.LocateAction
import com.kuryelog.logic.map.ui.LocateButtonRules
import com.kuryelog.logic.map.ui.LongPressAction
import com.kuryelog.logic.map.ui.LongPressMenu
import com.kuryelog.logic.map.ui.MapCamera
import com.kuryelog.logic.map.ui.MapPalette
import com.kuryelog.logic.map.ui.MapStyles
import com.kuryelog.logic.map.ui.MapText
import com.kuryelog.logic.map.ui.PoiLayerRules
import com.kuryelog.logic.map.ui.PressedPlace
import com.kuryelog.logic.map.ui.PressedRoad
import com.kuryelog.logic.map.ui.RouteLayer
import com.kuryelog.logic.map.ui.RouteLights
import com.kuryelog.logic.map.ui.SurfaceLayerRules
import com.kuryelog.logic.map.ui.Toasts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Harita sekmesi (MAP.md 6.2, 6.3, 6.9): graf yokken vardiya kartı + kurulum kartı (harita yüzeyi yok); graf hazırsa harita yüzeyi (altlık `mapStyle`, tema) + HUD.
 * Kamera takip ve konum düğmesi kuralları 6.5; ekran açık = vardiya açık ya da durak var. Navigasyon (A6.6; MAP.md 7.10, 7.11, 8.8): rota çizgileri ve rozetler, yeni rotada
 * sığdırma, yaklaşma zoom'u, varış odağı, dokunmadan sonra takibe dönüş, rota paneli, bildirim şeridi, arama, uzun basış hedef satırları, Eve dön. Gün motoru (A6.8; MAP.md 11):
 * gün kartı gerçek durumdan, toast ve titreşim, yer ve ışık işaretleri, bisiklet yolu katmanı, uzun basış ışık/kaldırım/bisiklet/işletme satırları. Sol göstergeler ve hava A6.7,
 * İstatistik A6.9'da bağlanır.
 */
@Composable
fun MapScreen(lang: Lang, dark: Boolean, visible: Boolean = true) {
    val ctx = LocalContext.current
    val data by rememberMapData()
    val settings by MapSettingsRepo.settings(ctx).collectAsState()
    val shift by ShiftHub.state.collectAsState()
    // Ekran açık: gün açık ya da durak var (YolGo `gün açık || durak var`).
    val navState by remember { NavRuntime.get(ctx) }.controller.state.collectAsState()
    // S39: kabuk haritayı başka sekmedeyken arkada tutar; ekran yalnız harita görünürken açık tutulur (önceki davranış).
    val keepOn = visible && (shift.active || navState.stops.isNotEmpty())
    val view = LocalView.current
    DisposableEffect(keepOn) {
        view.keepScreenOn = keepOn
        onDispose { view.keepScreenOn = false }
    }
    if (data.graph == null) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            ShiftCard(lang, Modifier.padding(horizontal = WeemSpace.l, vertical = WeemSpace.s))
            MapSetup(data, lang)
        }
        return
    }
    MapScreenLayers { LiveMap(lang, dark, data, settings, shift.active, shift.startedAtMs, shift.interrupted, visible) }
}

/**
 * S37: harita, arama, Yollarım ve İstatistik üst üste. Kabuk sekmeyi bir Column'a koyar; Box'sız tam ekran katmanlar haritanın altına, ekran dışına
 * düşüyordu (arama yazılınca sonuç görünmüyordu).
 */
@Composable
internal fun MapScreenLayers(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize()) { content() }
}

@Composable
private fun LiveMap(
    lang: Lang, dark: Boolean, data: MapDataState, settings: com.kuryelog.logic.map.settings.MapSettings, active: Boolean, startedAtMs: Long?, interrupted: Boolean,
    visible: Boolean,
) {
    val ctx = LocalContext.current
    val uri = LocalUriHandler.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val runtime = remember { NavRuntime.get(ctx) }
    val navCtl = runtime.controller
    val settings by MapSettingsRepo.settings(ctx).collectAsState()
    // S39: gizliyken sık değişen akışlar izlenmez (son değer kalır; görünür olunca güncel değerle sürer): arkadaki harita her GPS adımında yeniden oluşmaz.
    // S47 A3: fix başına değişen rota ilerlemesi, batarya, rota hızı ve yol öğrenme durumu burada okunmaz; onları gösteren küçük bileşenler okur (MapLiveParts).
    val nav by navCtl.state.collectWhile(visible)
    val toast by navCtl.toast.collectAsState()
    val searchView by runtime.search.view.collectAsState()
    // Hava (Y10) ve batarya (Y9): çalışma zamanları uygulama açılışında kurulur; harita görünürlüğü `NavRuntime.setVisible` ile hava yenilemesine de iletilir.
    val weather = remember { WeatherRuntime.get(ctx) }
    val batteryRt = remember { BatteryRuntime.get(ctx) }
    val weatherState by weather.state.collectAsState()
    val weatherStrip by weather.strip.collectAsState()
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            nowMs = System.currentTimeMillis()
        }
    }
    // Bildirim izni (Android 13+): gün açık ve hava bildirimi açıkken bir kez sorulur.
    val needsPermission by weather.needsPermission.collectAsState()
    val askPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { weather.permissionAsked() }
    LaunchedEffect(needsPermission, visible) {
        if (needsPermission && visible) {
            weather.permissionAsked()
            askPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    // Konum: harita sekmesi önde (MAP.md 7.6); arka planda gün açık ya da yalnız-nav iken NavRuntime sürer.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, runtime, visible) {
        val obs = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_START) runtime.setVisible(visible)
            if (e == Lifecycle.Event.ON_STOP) runtime.setVisible(false)
        }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs); runtime.setVisible(false) }
    }
    val shown by rememberUpdatedState(visible)
    LaunchedEffect(navCtl) { navCtl.haptics.collect { if (shown) vibrate(ctx, it) } }
    val base = MapStyles.resolve(settings.mapStyle, BuildConfig.MAPS_ENABLED)
    val basemap by Basemap.state.collectAsState()
    val google = base == com.kuryelog.logic.map.ui.BaseMap.GOOGLE
    // S38: işaret ve kamera kare başına değişir; bu sekme onları okumaz (yalnız yüzey okur), yoksa her karede bütün harita ekranı yeniden oluşuyordu.
    val puckState = rememberMapPuck(enabled = visible, graph = data.graph)
    // Takip bayrakları ve kamera komutu (MapLiveParts; S47 A3'te aynen taşındı).
    val cc = remember { MapCameraControl() }
    // Açık gün kartının dışına basış kartı katlar; o basışın harita dokunuşu yalnız haritayı açmaz.
    var cardCollapsedAt by remember { mutableLongStateOf(0L) }
    val focusTracker = remember { ArrivalFocusTracker() }
    var focusOn by remember { mutableStateOf(false) }
    var askHome by remember { mutableStateOf(false) }
    var askEnd by remember { mutableStateOf(false) }
    var statsOpen by remember { mutableStateOf(false) }
    var statsFocus by remember { mutableStateOf<Long?>(null) }
    var taskAt by remember { mutableStateOf<GeoPoint?>(null) }
    var panelOpen by remember { mutableStateOf(false) }
    var searching by remember { mutableStateOf(false) }
    var pressed by remember { mutableStateOf<GeoPoint?>(null) }
    val dayRt = runtime.day
    val dayView by dayRt.view.collectWhile(visible)
    var banner by remember { mutableStateOf<DayBanner?>(null) }
    var bannerSeq by remember { mutableLongStateOf(0L) }
    var bikeRev by remember { mutableIntStateOf(0) }
    var lightsRev by remember { mutableIntStateOf(0) }
    var poiRev by remember { mutableIntStateOf(0) }
    // Simge seçiminin kamerası: yalnız belirgin kayma ya da yakınlık değişince güncellenir (PoiLayerRules.refreshNeeded).
    var poiCenter by remember { mutableStateOf<GeoPoint?>(null) }
    var poiZoom by remember { mutableDoubleStateOf(MapCamera.STANDARD_ZOOM) }
    var poiEdit by remember { mutableStateOf<PoiEditTarget?>(null) }
    // Gün motoru: toast ve titreşim yalnız harita görünürken (kaçan toast sonradan gösterilmez; MAP.md 11.14).
    LaunchedEffect(dayRt) {
        dayRt.steps.collect { step ->
            if (!shown) return@collect
            step.toasts.lastOrNull()?.let { t -> banner = DayBanner(++bannerSeq, t.text, t.tone.toTone(), 5) }
            if (step.haptic) vibrate(ctx, NavHaptic.HEAVY)
        }
    }
    // Y12 (A6.11): yol öğrenme şeridi ("Onaylandı", "Kötü nokta", "Yol yok" …), ters yön sorusu ve kalite kartı.
    val roads = runtime.roads
    // Y12 katmanı yalnız `ghostRev` değişince (yol öğrenme durumu fix başına yayınlar; tam nesne burada okunmaz).
    val ghostRev by roads.book.states.collectMapWhile(visible) { it.ghostRev }
    var roadsOpen by remember { mutableStateOf(false) }
    LaunchedEffect(roads) {
        // Açılışta son şerit yeniden gösterilmez (kaçan şerit sonradan gösterilmez; MAP.md 11.14 ile aynı).
        roads.toast.drop(1).collect { t -> if (shown) banner = t?.let { DayBanner(++bannerSeq, it.text, it.tone, it.seconds, it.actionLabel, it.onAction) } }
    }
    // Hata ya da bekleyen adres gelince rota paneli kendiliğinden açılır (YolGo `RouteFab`).
    LaunchedEffect(nav.error, nav.pending) { if (nav.error != null || nav.pending != null) { panelOpen = true; cc.mapOnly = false } }
    // Varış odağı yalnız ölçümle (MAP.md 7.10); kalan yol akıştan toplanır, ekran fix başına yeniden oluşmaz (S47 A3).
    ArrivalFocusEffect(navCtl, visible, nav.hasRoute) { hasRoute, measured -> focusOn = focusTracker.update(hasRoute, false, measured) }
    // Yeni rotada sığdırma, dokunmadan sonra takibe dönüş ve takip döngüsü (MapLiveParts; aynen taşındı).
    FollowCameraEffects(cc, puckState, nav, focusOn, google, navCtl, runtime)
    val mode = LocateButtonRules.cameraModeOf(cc.follow, cc.headingUp)
    val day = dayView
    val lines = remember(nav.plans, nav.mode, dark) { RouteLayer.strokes(nav, MapPalette.of(dark)).map { it.toMapLine() } }
    // S38: rotanın üstündeki trafik ışıkları büyük ve uzaktan görünür (plan değişince bir kez hesaplanır).
    val routeLights = remember(nav.plan) { nav.plan?.let { plan -> RouteLights(plan.legs.map { l -> l.ride.map { GeoPoint(it.lat, it.lon) } }) }?.takeUnless { it.isEmpty } }
    val routeMarkers = remember(nav.plans, nav.mode, nav.reached) { RouteLayer.pins(nav).map { it.toMarker() } }
    // Bisiklet yolu katmanı (MAP.md 5.1): OSM düz, elle işaretli kesikli; rota çizgilerinin altında.
    val graph = data.graph
    // Y12 katmanı (MAP.md 9.8.7): "yol yok" gri kesikli (5 px), ana caddede ters yön izinli kesim yeşil kesikli (4 px); `ghostRev` değişince yeniden.
    val roadLines = remember(graph, ghostRev) {
        val g = graph ?: return@remember emptyList<MapLine>()
        val inputs = roads.book.forPlan(g)
        inputs.ghost.map { e -> MapLine("ghost-$e", g.geometry(e).map { GeoPoint(it.lat, it.lon) }, 0xCC9E9E9E.toInt(), 5f, LinePattern.DASH, -1) } +
            inputs.wrongWayEdges.map { e -> MapLine("wwseg-$e", g.geometry(e).map { GeoPoint(it.lat, it.lon) }, 0xE62EBD59.toInt(), 4f, LinePattern.DASH, -1) }
    }
    val bikeLines = remember(graph, bikeRev, settings.showBikewayLayer, dark) {
        if (graph == null) emptyList()
        else BikewayLayerRules.lines(graph, runtime.bikeway.marks, settings.showBikewayLayer, dark).map { l ->
            MapLine("bike-${l.edge}", graph.geometry(l.edge).map { GeoPoint(it.lat, it.lon) }, (0xD9 shl 24) or l.rgb, l.width.toFloat(), if (l.dashed) LinePattern.DASH else LinePattern.SOLID, -1)
        }
    }
    // Y13 (A10.4b) "Haritada yüzey renkleri": S48-6'dan beri kesinleşmiş 5 m hücre kısımları (geçerli ölçekte düz); geçersiz ölçek çizilmez.
    // Yalnız katman açıkken dinlenir (ölçüm her kesimde yayınlar; kapalıyken harita sekmesi boşa yeniden oluşmasın).
    // Kısım sayısı binleri bulabilir: çizgi hesabı ana iş parçacığında değil; yeni hesap gelene dek önceki çizgiler kalır.
    val surfacePieces = if (settings.showQualityLayer) runtime.surface.summaries.collectAsState().value else emptyList()
    val surfaceLines by produceState(emptyList<MapLine>(), graph, surfacePieces, settings.showQualityLayer) {
        value = withContext(Dispatchers.Default) {
            if (graph == null) emptyList()
            else SurfaceLayerRules.lines(graph, surfacePieces, settings.showQualityLayer).map { l ->
                MapLine("surface-${l.key}", l.points, ((l.alpha * 255).toInt() shl 24) or l.rgb, l.width.toFloat(), if (l.dashed) LinePattern.DASH else LinePattern.SOLID, -1)
            }
        }
    }
    // Yer ve ışık işaretleri (MAP.md 5.3): düzeltilmiş yerler + ışık işaretleri, yakınlığa ve görünür kutuya (S38: 1,6 kat payla) göre süzülür.
    // A10.7 (OPTIMIZASYON 5 #5): binlerce yer arasından seçim ana iş parçacığında değil; yeni seçim gelene dek önceki işaretler kalır.
    val poiMarkers by produceState(emptyList<MapMarker>(), poiCenter, poiZoom, cc.viewport, poiRev, lightsRev, data.pois, routeLights, google) {
        val c = poiCenter
        val viewport = cc.viewport
        if (c == null || viewport == IntSize.Zero) { value = emptyList(); return@produceState }
        val wDp = with(density) { viewport.width.toDp().value.toDouble() }
        val hDp = with(density) { viewport.height.toDp().value.toDouble() }
        val z = poiZoom
        val lights = routeLights
        value = withContext(Dispatchers.Default) {
            val box = PoiLayerRules.bounds(c.lat, c.lon, wDp, hDp, z, PoiLayerRules.SELECT_MARGIN)
            val all = PoiLayerRules.withLights(MapPois.all(ctx), dayRt.lightSpots())
            val chosen = if (google) PoiLayerRules.selectGoogle(all, c.lat, c.lon, z, lights) else PoiLayerRules.select(all, box, z, route = lights)
            chosen.mapIndexed { i, p ->
                p.toMarker(i, onRoute = p.kind == 'l' && lights?.near(p.lat, p.lon) == true)
            }
        }
    }
    // S48-12: bina erişimi işaretleri (katman açık ve yakınlık ≥ 15); defter değişince yeniden seçilir. Bina listede önce: POI'lerin altında çizilir.
    val buildingRt = remember { BuildingRuntime.get(ctx) }
    val buildingRev by buildingRt.book.revision.collectAsState()
    val showBuildings = settings.showBuildingLayer
    val buildingMarkers by produceState(emptyList<MapMarker>(), poiCenter, poiZoom, cc.viewport, buildingRev, showBuildings) {
        val c = poiCenter
        val viewport = cc.viewport
        if (!showBuildings || c == null || viewport == IntSize.Zero || poiZoom < BUILDING_MIN_ZOOM) { value = emptyList(); return@produceState }
        val wDp = with(density) { viewport.width.toDp().value.toDouble() }
        val hDp = with(density) { viewport.height.toDp().value.toDouble() }
        val z = poiZoom
        value = withContext(Dispatchers.Default) {
            val box = PoiLayerRules.bounds(c.lat, c.lon, wDp, hDp, z, PoiLayerRules.SELECT_MARGIN)
            buildingRt.mapMarkers(box.south, box.west, box.north, box.east)
        }
    }
    // S48-7: süren ışık beklemesinin yerinde nabız atan işaret; nabız adımı yalnız ışık bekleme sürerken (≈225 ms) değişir.
    val lightAt = day.lightAt
    val pulseStep by produceState(0, lightAt != null && visible) {
        if (lightAt == null || !visible) { value = 0; return@produceState }
        while (true) {
            value = LightWaitPulse.stepAt(SystemClock.elapsedRealtime())
            delay(LightWaitPulse.PERIOD_MS / LightWaitPulse.STEPS)
        }
    }
    val markers = remember(buildingMarkers, routeMarkers, poiMarkers, lightAt, if (lightAt == null) 0 else pulseStep) {
        if (lightAt == null) buildingMarkers + routeMarkers + poiMarkers else buildingMarkers + routeMarkers + poiMarkers + LightWaitPulse.marker(lightAt, pulseStep)
    }
    // S47 C1b: kazanç haritası. Toplamlar arka planda (EarningsHeatStore); katman yalnız açıkken hesaplanır/çizilir, kapalıyken harita aynı.
    // Konum (fix başına) burada okunmaz: öneri döngüsü kendi korutininde örnekler (rememberEarningsHint); ekran yalnız metin değişince yeniden oluşur.
    val heat = remember { Economics.heat(ctx) }
    val heatStats by heat.stats.collectAsState()
    val earningsOn = settings.showEarningsLayer
    val deliveredCount = day.state.delivered
    LaunchedEffect(earningsOn, deliveredCount) { if (earningsOn) heat.refresh() }
    val heatBlock = EarningsLayer.blockAt(nowMs)
    val earningsLines by rememberEarningsLines(earningsOn, heatStats, heatBlock, dark)
    val hintWanted = EarningsHeat.hintWanted(
        shiftActive = active, hasRoute = nav.hasRoute || nav.busy || nav.pending != null,
        busy = day.state.current != null || day.state.queuedOrders.isNotEmpty(), layerOn = earningsOn,
    )
    val earningsHint by rememberEarningsHint(hintWanted, heatStats, heatBlock, puckState, lang)
    val baseLines = remember(surfaceLines, bikeLines, roadLines, earningsLines) { earningsLines + surfaceLines + bikeLines + roadLines }
    // S42 (kullanıcı): harita iki parmakla döndürülür (elle hareket: takip durur; konum düğmesi yönü geri getirir).
    val model = remember(base, dark, lines, baseLines, markers) { MapSurfaceModel(base = base, dark = dark, lines = lines, baseLines = baseLines, markers = markers, rotateGestures = true) }
    // Ok yalnız rota açık ve hareketteyken (YolGo); dönüşü gerçek zamanlı yön. Dururken nokta + yön konisi (pusula).
    val hasRoute = rememberUpdatedState(nav.hasRoute)
    val surfacePuck = remember(puckState) {
        derivedStateOf {
            puckState.value?.let { p -> MapPuck(p.point, course = if (p.moving) p.heading else null, beam = p.heading, arrow = hasRoute.value, accuracyM = p.accuracyM) }
        }
    }
    val live = remember(surfacePuck) { MapLive(surfacePuck, cc.cameraState) }
    // S47 A3: olaylar ve eylemler bir kez kurulur (okudukları durum nesneleri sabit); ekran her yeniden oluştuğunda yeni nesne verilmez.
    val events = remember(density) { MapSurfaceEvents(
        // S42 (kullanıcı): dokunuş yalnız haritayı açar/kapatır (S37'de kaldırılmıştı); elle kaydırma, yakınlaştırma ve döndürme de paneller gizler.
        onTap = { if (!focusOn && SystemClock.uptimeMillis() - cardCollapsedAt > TAP_AFTER_COLLAPSE_MS) cc.mapOnly = !cc.mapOnly },
        onLongPress = { pressed = it },
        onGesture = {
            cc.follow = false; cc.autoZoom = false; cc.freeByGesture = true; cc.lastGestureMs = System.currentTimeMillis()
            if (!focusOn) cc.mapOnly = true
        },
        onCameraIdle = { c, z, b ->
            cc.spot.center = c; cc.spot.zoom = z; cc.spot.bearing = b
            if (cc.freeByGesture && !cc.follow) cc.lastGestureMs = System.currentTimeMillis()
            // Takipte kamera her karede durur: simge seçimi her karede değil, belirgin değişimde (S38).
            val pc = poiCenter
            val wDp = with(density) { cc.viewport.width.toDp().value.toDouble() }
            val hDp = with(density) { cc.viewport.height.toDp().value.toDouble() }
            if (pc == null || PoiLayerRules.refreshNeeded(pc.lat, pc.lon, poiZoom, c.lat, c.lon, z, wDp, hDp)) { poiCenter = c; poiZoom = z }
        },
    ) }
    val panelActions = remember(navCtl, runtime) { RoutePanelActions(
        acceptPending = { navCtl.acceptPending(it) }, dismissPending = navCtl::dismissPending, retry = { navCtl.requestReplan() },
        clear = { navCtl.clearRoute(); panelOpen = false }, dismissArrived = navCtl::dismissArrived, goHome = runtime::goHome,
        dismissHomeSuggest = runtime::dismissHomeSuggest,
        buildingAccess = { pt -> BuildingRuntime.get(ctx).accessAt(pt) },
    ) }
    val tabActions = remember(cc) {
        MapTabActions(
            onLocate = {
                // Takipte ama elle yakınlaştırılmışsa yalnız standart yakınlığa döner (MAP.md 6.5).
                if (cc.follow && !cc.autoZoom) cc.recenter()
                else when (LocateButtonRules.locateActionFor(LocateButtonRules.cameraModeOf(cc.follow, cc.headingUp))) {
                    LocateAction.RECENTER -> cc.recenter()
                    LocateAction.HEADING_UP -> { cc.headingUp = true; cc.recenter() }
                    LocateAction.NORTH_UP -> { cc.headingUp = false; cc.recenter() }
                }
            },
            onRouteFab = { panelOpen = !panelOpen },
            onSearch = { searching = true },
            onWeatherRefresh = { weather.refresh(force = true) },
            onShowPanels = { cc.mapOnly = false },
            onCardCollapse = { cardCollapsedAt = SystemClock.uptimeMillis() },
        )
    }
    MapTab(
        state = MapTabState(
            day = day, nav = nav, cameraMode = mode, weatherStrip = weatherStrip, nowMs = nowMs, arrivalFocus = focusOn,
            weather = WeatherView(weatherState.report, weatherState.failed, weatherState.busy),
            routeOpen = panelOpen && nav.hasPanelInfo(), mapOnly = cc.mapOnly, earningsHint = earningsHint,
        ),
        lang = lang,
        mapSurface = {
            Box(Modifier.fillMaxSize().onSizeChanged { cc.viewport = it }) {
                MapSurface(model, events, Modifier.fillMaxSize(), userAgent = MapStyles.userAgent(BuildConfigInfo.versionName(ctx)), live = live)
                MapStyles.attribution(base, embedded = basemap is Basemap.State.Ready)?.let { a ->
                    Text(
                        a.text, style = WeemType.labelS, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.align(Alignment.BottomStart).padding(4.dp)
                            .background(MaterialTheme.colorScheme.surface.copy(alpha = .8f), RoundedCornerShape(WeemRadius.badge))
                            .clickable { a.url?.let { u -> runCatching { uri.openUri(u) } } }.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
        },
        onHome = { askHome = true },
        onStats = { statsFocus = dayRt.activeDay()?.startedAtMs ?: dayRt.lastDay()?.startedAtMs; statsOpen = true },
        onEnd = { askEnd = true },
        actions = tabActions,
        toast = { NavToastBanner(toast, dark); DayToastBanner(banner, dark) },
        routePanel = { if (panelOpen && nav.hasPanelInfo()) RoutePanel(nav, lang, dark, panelActions) },
        // Y12 kartları (MAP.md 9.4.4): varış odağında yalnız ters yön kartı; yalnız-harita kipinde hiçbiri (MapTab çizmez).
        wrongWay = {
            LiveWrongWay(roads, visible, focusOn, cc.mapOnly, lang)
            // S48-12: teslimden sonra durunca "scooter binaya girebildi mi?" (sürerken gizli).
            BuildingAskHost(lang)
        },
        // Sol göstergeler (A6.7); vardiya kapalıyken ya da yarıda kalmışken başlat/bitir kartı üstte.
        metrics = {
            LiveMapMetrics(
                nav.plan, nav.mode, settings, visible, nowMs, lang, navCtl.progress, batteryRt,
                onMode = { m: RideMode -> navCtl.setMode(m) },
                onSpeedChoices = { list -> ctx.safely { MapSettingsRepo.update(ctx) { it.copy(speedChoices = list) } } },
                onRoadDetails = { roadsOpen = true },
            )
        },
        topCard = { if (!active || interrupted) ShiftCard(lang, Modifier.padding(bottom = WeemSpace.m), floating = true) },
    )
    if (searching) {
        BackHandler { searching = false; runtime.search.clear() }
        SearchOverlay(
            searchView, lang,
            onQuery = runtime.search::query,
            onSubmit = { text ->
                searching = false
                runtime.search.clear()
                runtime.launch { navCtl.search(text) }
            },
            onPick = { item ->
                scope.launch {
                    val sel = runtime.search.select(item) ?: return@launch
                    val p = sel.point ?: return@launch
                    searching = false
                    navCtl.goTo(p, sel.title, restaurant = sel.restaurant, origin = NavOrigin.SEARCH)
                }
            },
            onClose = { searching = false; runtime.search.clear() },
        )
    }
    pressed?.let { p ->
        // Uzun basış (MAP.md 6.7): hedef satırları A6.6; ışık, kaldırım, bisiklet yolu ve işletme satırları A6.8; öteki yol satırları A6.9–A6.11.
        val g = data.graph
        val hit = remember(p, g, bikeRev) { g?.nearestEdge(p.lat, p.lon, LongPressMenu.ROAD_RADIUS_M) }
        val place = remember(p, poiRev) { MapPois.nearestBusiness(ctx, p, LongPressMenu.PLACE_RADIUS_M) }
        val road = remember(hit, bikeRev) {
            if (g == null || hit == null) null else {
                val flags = g.flagsOf(hit.edge)
                val info = roads.pressed(g, hit.edge)
                PressedRoad(
                    g.nameOf(hit.edge), g.classOf(hit.edge).isMainRoad, (flags and (WayFlag.ONEWAY_FWD or WayFlag.ONEWAY_BWD)) != 0, info.wwAllowed, info.blocked,
                    BikewayMenu.action(g, hit.edge, runtime.bikeway.marks), rateSubtitle = info.rateSubtitle, badRatioTitle = info.badRatioTitle,
                )
            }
        }
        val rows = remember(lang, road, place) { LongPressMenu.rows(road, place?.let { PressedPlace(it.kind, it.name) }, lang).filter { it.action in DAY_ROWS } }
        LongPressSheet(rows, onDismiss = { pressed = null }, onThumb = { good ->
            pressed = null
            if (g != null && hit != null) roads.rateThumb(g, hit.edge, if (good) QualityRating.GOOD else QualityRating.BAD)
        }, thumbHints = LongPressMenu.thumbHints(lang), onPick = { a ->
            pressed = null
            when (a) {
                LongPressAction.GO_TO -> navCtl.goTo(p)
                LongPressAction.ADD_STOP -> navCtl.addStop(p)
                LongPressAction.PICK_AS_RESTAURANT -> navCtl.goTo(p, restaurant = true)
                LongPressAction.GO_TO_RESTAURANT -> place?.let { navCtl.goTo(GeoPoint(it.lat, it.lon), it.name, restaurant = true) }
                LongPressAction.CURB_WAIT -> dayRt.markSidewalk(p, remove = false)
                LongPressAction.CURB_REMOVE -> dayRt.markSidewalk(p, remove = true)
                LongPressAction.LIGHT_HERE -> { dayRt.markLight(p.lat, p.lon, true); lightsRev++ }
                LongPressAction.NO_LIGHT -> {
                    // "Işık yok": 25 m içindeki ışığın yeri, yoksa basılan nokta.
                    val spot = dayRt.lightSpots().filter { Geo.haversine(p.lat, p.lon, it.lat, it.lon) <= LongPressMenu.LIGHT_RADIUS_M }
                        .minByOrNull { Geo.haversine(p.lat, p.lon, it.lat, it.lon) }?.let { GeoPoint(it.lat, it.lon) }
                        ?: MapPois.base(ctx)?.nearest('l', p.lat, p.lon, LongPressMenu.LIGHT_RADIUS_M)?.let { GeoPoint(it.lat, it.lon) }
                        ?: p
                    dayRt.markLight(spot.lat, spot.lon, false); lightsRev++
                }
                LongPressAction.BIKEWAY -> if (g != null && hit != null) {
                    val toasts = Toasts()
                    BikewayMenu.toggleWithUndo(runtime.bikeway, toasts, g, hit.edge, g.nameOf(hit.edge), lang)
                    runtime.reloadBikeway(); bikeRev++
                    toasts.current?.let { t ->
                        val undo = t.onAction
                        banner = DayBanner(++bannerSeq, t.text, t.tone, t.seconds, t.actionLabel, undo?.let { u -> { u(); runtime.reloadBikeway(); bikeRev++ } })
                    }
                }
                LongPressAction.POI_EDIT -> poiEdit = PoiEditTarget(p, place)
                LongPressAction.ADD_TASK -> taskAt = p
                LongPressAction.RATE_ROAD -> if (g != null && hit != null) roads.openRate(g, hit.edge)
                LongPressAction.NO_ROAD_HERE -> if (g != null && hit != null) roads.markGhost(g, hit.edge, all = false)
                LongPressAction.NO_STREET -> if (g != null && hit != null) roads.markGhost(g, hit.edge, all = true)
                LongPressAction.WRONG_WAY_SEGMENT -> if (g != null && hit != null) roads.toggleWwSegment(g, hit.edge)
                LongPressAction.BLOCK_ROAD -> if (g != null && hit != null) roads.toggleBlock(g, hit.edge)
                else -> Unit
            }
        })
    }
    poiEdit?.let { t ->
        PoiEditDialog(
            initial = t.place, lang = lang, onDismiss = { poiEdit = null },
            onSave = { name, kind ->
                val orig = t.place
                MapPois.save(ctx, if (orig == null) Poi(t.point.lat, t.point.lon, kind, name) else Poi(orig.lat, orig.lon, kind, name, orig.osmRef), orig)
                poiRev++
                poiEdit = null
            },
        )
    }
    if (roadsOpen) {
        // Yollarım (A6.11): Harita'nın alt ekranı; ses tuşları burada da yakalanır.
        RoadsHost(lang, onBack = { roadsOpen = false })
    }
    if (statsOpen) {
        // İstatistik (A6.9): tam ekran; elle günü bitirince o güne odaklı açılır.
        StatsHost(lang, focusStartMs = statsFocus, onBack = { statsOpen = false })
    }
    taskAt?.let { p ->
        // Uzun basış satırı 4 (MAP.md 6.7): düzeltilmiş nokta ile günlük iş düzenleyicisi.
        val rt = remember { TaskRuntime.get(ctx) }
        val label = String.format(java.util.Locale.US, "%.5f, %.5f", p.lat, p.lon)
        TaskEditorSheet(
            lang, java.time.ZoneId.systemDefault(), System.currentTimeMillis(),
            TaskActions(onAdd = rt::add, onDelete = rt::delete, resolve = { text -> runtime.resolvePlace(text)?.let { FoundPlace(it.label, it.point) } }),
            FoundPlace(label, p), onDismiss = { taskAt = null },
        )
    }
    if (askHome) {
        val hasHome = remember { Home.point(ctx) != null }
        if (hasHome) ConfirmDialog(
            title = MapText.HOME.get(lang), text = MapText.HOME_ASK.get(lang), confirm = MapText.HOME.get(lang), dismiss = MapText.CANCEL.get(lang),
            onConfirm = { askHome = false; runtime.goHome() }, onDismiss = { askHome = false },
        )
        else NoticeDialog(MapText.HOME_MISSING.get(lang), MapText.CANCEL.get(lang), { askHome = false }, title = MapText.HOME.get(lang))
    }
    if (askEnd) {
        ConfirmDialog(
            title = MapText.END_ASK.get(lang), text = MapText.END_TEXT.get(lang), confirm = MapText.END_CONFIRM.get(lang), dismiss = MapText.CANCEL.get(lang), danger = true,
            onConfirm = {
                askEnd = false
                // Elle bitişten sonra İstatistik o güne odaklı açılır, rota temizlenir (MAP.md 12.8, 11.14).
                val start = dayRt.activeDay()?.startedAtMs
                ctx.safely { ShiftHub.stop() }
                navCtl.clearRoute()
                if (start != null) { statsFocus = start; statsOpen = true }
            },
            onDismiss = { askEnd = false },
        )
    }
}

/** S42: gün kartını katlayan basıştan sonra bu süre içindeki harita dokunuşu yalnız haritayı açıp kapatmaz (MapLibre tek dokunuşu bırakışta onaylar). */
private const val TAP_AFTER_COLLAPSE_MS = 1_000L

private val DAY_ROWS = setOf(
    LongPressAction.GO_TO, LongPressAction.ADD_STOP, LongPressAction.GO_TO_RESTAURANT, LongPressAction.PICK_AS_RESTAURANT, LongPressAction.CURB_WAIT,
    LongPressAction.CURB_REMOVE, LongPressAction.BIKEWAY, LongPressAction.LIGHT_HERE, LongPressAction.NO_LIGHT, LongPressAction.POI_EDIT,
    LongPressAction.ADD_TASK,
    // Y12 ve sokak kapatma (A6.11). "Saatli çift yön izni" (ROAD_HOURS) saat düzenleyicisiyle sonra.
    LongPressAction.RATE_ROAD, LongPressAction.BAD_RATIO, LongPressAction.BLOCK_ROAD, LongPressAction.WRONG_WAY_SEGMENT,
    LongPressAction.NO_ROAD_HERE, LongPressAction.NO_STREET,
)

/** Yer düzeltme penceresinin hedefi: basılan nokta ve (varsa) düzeltilen yer. */
private class PoiEditTarget(val point: GeoPoint, val place: Poi?)

/** Navigasyon titreşimi (YolGo `HapticFeedback`): seçim kısa, güçlü orta, uyarı uzun. */
private fun vibrate(ctx: android.content.Context, h: NavHaptic) {
    runCatching {
        val ms = when (h) {
            NavHaptic.SELECTION -> 15L
            NavHaptic.HEAVY -> 60L
            NavHaptic.VIBRATE -> 400L
        }
        ctx.getSystemService(Vibrator::class.java)?.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))
    }
}

internal object BuildConfigInfo {
    fun versionName(ctx: android.content.Context): String = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "?"
}

/** S48-12: bina işaretleri bu yakınlıktan itibaren. */
private const val BUILDING_MIN_ZOOM = 15.0
