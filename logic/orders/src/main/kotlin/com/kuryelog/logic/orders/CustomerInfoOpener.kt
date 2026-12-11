package com.kuryelog.logic.orders

import com.kuryelog.logic.capture.CourierObservation
import com.kuryelog.logic.capture.CourierParser
import com.kuryelog.logic.capture.ScreenNode
import com.kuryelog.logic.capture.ScreenStage

/**
 * S48-9C (kullanıcı kararı S48d): tek telefonda müşteriye ≤ 500 m kala, **dururken** (ışıkta ya da hız < 3 km/sa en az 2 sn) WEEM önde
 * ise Wolt'u öne getirir ve müşteri bilgisini gösterir: karede tanınan müşteri bölümü düğmesine ("Notes", "Customer"…) bir dokunuş, yoksa
 * ekranın ortasında bir kez yukarı kaydırma. Teslim başına en çok **1 deneme**; teslim/kabul/ret/varış denetimi dokunuş yerinin üstünde
 * ya da teslim kaydırıcısı/teklif karedeyse hiç dokunmaz. Hareket başlayınca (> 8 km/sa) WEEM'i geri öne getirir (ayar, varsayılan açık).
 * Saf durum makinesi: her saniye [step]; Android ev sahibi eylemi uygular, her eylem içeriksiz kayda yazılır. Otomatik kabul YOK, rastgelelik YOK.
 * Ayar varsayılan kapalı ([KEY]). Wolt düğüm adları cihazda doğrulanmadı.
 */
class CustomerInfoOpener {
    enum class Kind { NONE, BRING_WOLT, TAP, SCROLL_UP, RETURN_WEEM, DONE }

    /** Kaydırma yolu (ekran pikseli) ve süresi. */
    data class Swipe(val fromX: Int, val fromY: Int, val toX: Int, val toY: Int, val durationMs: Int)

    /** [reason] kayıt için (içerik yok); [node] dokunulacak düğüm, [label] onun tanınan etiketi (Wolt arayüz metni, müşteri verisi değil). */
    data class Action(val kind: Kind, val reason: String = "", val node: ScreenNode? = null, val label: String? = null, val swipe: Swipe? = null)

    /** Son Wolt erişilebilirlik karesi: [decision] teklif, kabul/ret/teslim denetimi ya da "Slide to confirm" görünüyor (dokunuş yasak);
     *  [controls] denetimlerin kutuları. */
    data class Frame(val at: Long, val nodes: List<ScreenNode>, val decision: Boolean, val controls: List<ScreenNode>) {
        companion object {
            fun of(o: CourierObservation, nodes: List<ScreenNode>, at: Long): Frame {
                val controls = nodes.filter { isControl(it.text) }
                val decision = o.deliverControl || o.stage == ScreenStage.OFFER ||
                    controls.any { CourierParser.isAccept(it.text) || CourierParser.isDecline(it.text) || CourierParser.isDeliver(it.text) } ||
                    nodes.any { CourierParser.norm(it.text).contains("slide to confirm") }
                return Frame(at, nodes, decision, controls)
            }
        }
    }

    /**
     * [key] teslim (sipariş:müşteri; müşteri aşaması değilse null), [remainingM] müşteriye kalan, [speedKmh] taze hız (bilinmiyorsa null:
     * ne duruyor ne hareket ediyor), [weemFront] WEEM ekranı önde ve ekran açık/kilitsiz, [frame] son Wolt karesi, [touchReady] dokunma
     * servisi hazır, [screenW]/[screenH] ekran pikseli (0 = bilinmiyor: kaydırma yok).
     */
    data class Input(
        val enabled: Boolean, val returnToWeem: Boolean, val singlePhone: Boolean,
        val key: String?, val remainingM: Double?, val atLight: Boolean, val speedKmh: Double?,
        val weemFront: Boolean, val frame: Frame?, val touchReady: Boolean, val screenW: Int = 0, val screenH: Int = 0,
    )

    private enum class Phase { IDLE, OPENED, WAIT_RETURN, FINISHED }

    private var key: String? = null
    private var phase = Phase.IDLE
    private var stillSince: Long? = null
    private var openedAt = 0L
    private var frameSince = 0L
    /** Wolt'u bu kural öne getirdi (yalnız o zaman WEEM'e dönülür). */
    private var brought = false

    fun step(now: Long, i: Input): Action {
        if (i.key != key) reset(i.key)
        if (i.key == null || !i.enabled) return NONE
        val speed = i.speedKmh
        if (speed != null && speed < DropoffCard.STILL_KMH) { if (stillSince == null) stillSince = now } else stillSince = null
        val still = i.atLight || stillSince?.let { now - it >= DropoffCard.STILL_MS } == true
        val moving = speed != null && speed > MOVE_KMH
        return when (phase) {
            Phase.IDLE -> start(now, i, still)
            Phase.OPENED -> gesture(now, i, still, moving)
            Phase.WAIT_RETURN -> when {
                i.weemFront -> { phase = Phase.FINISHED; NONE }
                moving && brought && i.returnToWeem -> { phase = Phase.FINISHED; Action(Kind.RETURN_WEEM, "moving") }
                else -> NONE
            }
            Phase.FINISHED -> NONE
        }
    }

    private fun start(now: Long, i: Input, still: Boolean): Action {
        val m = i.remainingM
        if (!i.singlePhone || m == null || !m.isFinite() || m > MAX_M || !still) return NONE
        // Wolt (kurye kendisi açmış) ya da başka bir uygulama önde, ekran kapalı/kilitli: karışılmaz, dokunulmaz, deneme harcanmaz.
        if (!i.weemFront) return NONE
        phase = Phase.OPENED; openedAt = now; frameSince = now; brought = true
        return Action(Kind.BRING_WOLT, if (i.atLight) "light" else "still")
    }

    private fun gesture(now: Long, i: Input, still: Boolean, moving: Boolean): Action {
        if (moving) {
            phase = Phase.FINISHED
            return if (brought && i.returnToWeem) Action(Kind.RETURN_WEEM, "moved_before_gesture") else done("moved_before_gesture")
        }
        val f = i.frame?.takeIf { it.at >= frameSince }
        if (f == null) return if (now - openedAt > WAIT_FRAME_MS) done("no_wolt_frame") else NONE
        if (!i.touchReady) return done("no_touch_service")
        if (f.decision) return done("decision_control")
        if (!still) return NONE
        target(f.nodes)?.let { (n, label) ->
            if (f.controls.any { near(it, n, TAP_MARGIN_PX) }) return done("control_near_target")
            phase = Phase.WAIT_RETURN
            return Action(Kind.TAP, "target", n, label)
        }
        if (f.nodes.any { CourierParser.norm(it.text) in INFO }) return done("already_visible")
        val s = swipe(i.screenW, i.screenH) ?: return done("no_screen_size")
        val path = ScreenNode("", s.fromX - SWIPE_MARGIN_PX, s.toY, s.fromX + SWIPE_MARGIN_PX, s.fromY, false)
        if (f.controls.any { near(it, path, SWIPE_MARGIN_PX) }) return done("control_under_swipe")
        phase = Phase.WAIT_RETURN
        return Action(Kind.SCROLL_UP, "no_target", swipe = s)
    }

    /** Deneme bitti (dokunuş yok); hareket başlayınca WEEM'e dönüş yine olabilir. */
    private fun done(reason: String): Action { phase = Phase.WAIT_RETURN; return Action(Kind.DONE, reason) }

    private fun reset(k: String?) { key = k; phase = Phase.IDLE; stillSince = null; openedAt = 0L; frameSince = 0L; brought = false }

    companion object {
        /** Tercih anahtarları (Boolean; yeni, eskiler değişmez): özellik (varsayılan kapalı) ve hareketle WEEM'e dönüş (varsayılan açık). */
        const val KEY = "customerInfoOpen"
        const val RETURN_KEY = "customerInfoReturn"
        const val MAX_M = 500.0
        const val MOVE_KMH = 8.0
        /** Wolt öne getirildikten sonra karesi bu sürede gelmezse deneme biter. */
        const val WAIT_FRAME_MS = 8_000L
        const val MIN_NODE_PX = 24
        /** Dokunulacak düğümün ve kaydırma yolunun denetimlere en az uzaklığı. */
        const val TAP_MARGIN_PX = 16
        const val SWIPE_MARGIN_PX = 48
        const val SWIPE_MS = 400
        private val NONE = Action(Kind.NONE)

        /** Dokunulabilecek müşteri bölümü etiketleri, öncelik sırasıyla (tam eşleşme, `CourierParser.norm`; ayrıştırıcının bölüm adları). */
        val TARGETS = listOf("notes", "customer notes", "customer", "customer info", "customer details", "customer drop-off", "dropoff to", "drop off to", "address details")
        /** Görünürse müşteri bilgisi zaten açık sayılır (dokunulacak düğme yoksa kaydırma yapılmaz). */
        val INFO = setOf("address details", "notes", "instructions", "additional note", "door code", "entrance code", "floor", "apartment", "entrance")

        /** Kabul/ret/teslim/varış/alış denetimi, arama ve sohbet: dokunuş ve kaydırma bunlara yaklaşmaz. */
        fun isControl(text: String): Boolean {
            val n = CourierParser.norm(text)
            return CourierParser.isAccept(text) || CourierParser.isDecline(text) || CourierParser.isDeliver(text) || CourierParser.isArrive(text) ||
                CourierParser.isCollect(text) || n.contains("slide to") || n in setOf("call", "chat", "send a message", "get help", "delivery issues?")
        }

        /** Tanınan, dokunulabilir, yeterince büyük ilk müşteri bölümü düğümü (öncelik [TARGETS] sırası); yoksa null. */
        fun target(nodes: List<ScreenNode>): Pair<ScreenNode, String>? {
            for (label in TARGETS) {
                val n = nodes.firstOrNull { it.clickable && it.left >= 0 && it.top >= 0 && it.width >= MIN_NODE_PX && it.height >= MIN_NODE_PX &&
                    CourierParser.norm(it.text) == label } ?: continue
                return n to label
            }
            return null
        }

        /** Ekranın ortasında, %62'den %32'ye yukarı (içerik yukarı kayar, alt bölüm açılır). */
        fun swipe(w: Int, h: Int): Swipe? = if (w <= 0 || h <= 0) null else Swipe(w / 2, (h * 0.62).toInt(), w / 2, (h * 0.32).toInt(), SWIPE_MS)

        private fun near(a: ScreenNode, b: ScreenNode, m: Int): Boolean =
            a.left - m < b.right && b.left < a.right + m && a.top - m < b.bottom && b.top < a.bottom + m
    }
}
