package com.kuryelog.logic.orders

import com.kuryelog.logic.capture.CourierParser
import com.kuryelog.logic.core.GpsFix

/**
 * S48-5: yürüyüşle varış. Scooter kapıdan uzağa park edilince 5 m / 10 m kuralları ([VenueArrival]) geç ya da hiç tetiklenmez; hedefe
 * ≤ [WALK_M] kalınca kural "kurulur", telefon taşıyan kurye yürümeye başlayınca (adım dedektörü, [WalkDetector]) varış saati = yürüyüşün
 * ilk adımı (yürüyüş hedefe girmeden başladıysa hedefe girdiği an). Restoran yalnız Wolt (bugünkü GPS varışı gibi), müşteri her platform.
 * Öncelik: ilk gelen varış kalır; yürüyüş yalnız bekleme (D9) varışını düzeltir, platformun "Arrived"ı ve kurye dokunuşu ezilmez.
 * Hız kapısı: GPS hızı < [GPS_KMH]; taze scooter hızı varsa < [SCOOTER_KMH] (sürerken titreşim sahte adım sayar). Saf; bellekte.
 */
class WalkArrival(val detector: WalkDetector = WalkDetector()) {
    /** Hedefin 50 m dışında en son görüldüğü an (anahtar: sipariş + aşama): yürüyüş hedefe girmeden başladıysa varış girdiği andır. */
    private val outsideAt = HashMap<String, Long>()

    /** Konuma göre kurulu bir hedef var mı: Android adım sensörü yalnız o zaman dinlenir (pil). */
    var armed = false
        private set

    /**
     * Her konumda: [venue] alış koordinatı, [customerCoord] müşteri koordinatı, [nav]/[customerNav] taze rota mesafesi (varsa GPS'ten önce),
     * [fix] son konum (duvar saatinde [fixAt]), [scooterKmh] taze scooter hızı ya da null.
     */
    fun arrivals(core: DeliveryCore, fix: GpsFix?, fixAt: Long, speedKmh: Double?, scooterKmh: Double?, now: Long,
                 venue: (TripRecord, Int) -> VenueArrival.Venue?, nav: (TripRecord, Int) -> ArrivalDistance.Source?,
                 customerCoord: (TripRecord, CustomerRecord) -> VenueArrival.Venue?, customerNav: (TripRecord) -> ArrivalDistance.Source?): List<CoreEvent> {
        val out = ArrayList<CoreEvent>()
        val live = HashSet<String>(); val seen = HashSet<String>()
        val walking = detector.walkingSince(now)
        val slow = (speedKmh == null || speedKmh < GPS_KMH) && (scooterKmh == null || scooterKmh < SCOOTER_KMH)
        fun distance(v: VenueArrival.Venue?, n: ArrivalDistance.Source?, from: Long): ArrivalDistance.Source? =
            n?.takeIf { it.kind != ArrivalDistance.GPS && now - it.at in 0..ArrivalDistance.FRESH_MS && it.at >= from }
                ?: if (v != null && fix != null && now - fixAt in 0..ArrivalDistance.FRESH_MS && fixAt >= from)
                    ArrivalDistance.Source(VenueArrival.metres(fix.lat, fix.lon, v.lat, v.lon), fixAt, ArrivalDistance.GPS, if (fix.hasAccuracy) fix.accuracy.toDouble() else null)
                else null
        for (t in core.trips.values.toList()) {
            if (!t.active) continue
            if (t.pkg in CourierParser.WOLT && t.pickups.isNotEmpty() && t.pickups.any { it.pickedAt == null }) {
                val i = t.pickups.indexOfLast { it.pickedAt == null }
                val p = t.pickups[i]
                val dwelt = p.arrivedAt != null && p.arrivalSource in VenueArrival.DWELL_SOURCES
                if (p.arrivedAt == null || dwelt) {
                    val v = venue(t, i); val from = VenueArrival.from(t, i)
                    val d = distance(v, nav(t, i), from)
                    val key = "${t.id}:r$i"; seen += key
                    if (d != null && !ArrivalDistance.near(d, WALK_M)) outsideAt[key] = now
                    if (d != null && ArrivalDistance.near(d, WALK_M)) {
                        live += key
                        val since = outsideAt[key] ?: Long.MIN_VALUE
                        if (walking != null && slow && walking >= from) {
                            val source = if (v?.source == VenueArrival.SOURCE_YOLGO) SOURCE_WALK_YOLGO else SOURCE_WALK_GEOCODE
                            out += core.venueArrived(t.id, i, maxOf(walking, since), source, now, replace = dwelt)
                        }
                    }
                }
            }
            if (t.phase == TripPhase.TO_CUSTOMER) {
                val c = t.customers[t.currentCustomer ?: continue]?.takeIf { it.arrivedAt == null && it.deliveredAt == null } ?: continue
                val from = (listOfNotNull(t.pickups.lastOrNull()?.pickedAt) + t.customers.values.mapNotNull { it.deliveredAt }).maxOrNull() ?: t.acceptedAt
                val d = distance(customerCoord(t, c), customerNav(t), from)
                val key = "${t.id}:c${c.id}"; seen += key
                if (d != null && !ArrivalDistance.near(d, WALK_M)) outsideAt[key] = now
                if (d != null && ArrivalDistance.near(d, WALK_M)) {
                    live += key
                    val since = outsideAt[key] ?: Long.MIN_VALUE
                    if (walking != null && slow && walking >= from) out += core.customerArrived(t.id, maxOf(walking, since), SOURCE_WALK_CUSTOMER, now)
                }
            }
        }
        outsideAt.keys.retainAll(seen)
        armed = live.isNotEmpty()
        return out
    }

    fun clear() { outsideAt.clear(); detector.clear(); armed = false }

    companion object {
        /** Hedefe bu kadar yakın kalınca yürüyüş kuralı kurulur. */
        const val WALK_M = 50.0
        const val GPS_KMH = 10.0
        const val SCOOTER_KMH = 3.0
        const val SOURCE_WALK_GEOCODE = "gps_walk_geocode"
        const val SOURCE_WALK_YOLGO = "gps_walk_yolgo_target"
        const val SOURCE_WALK_CUSTOMER = "gps_walk"
    }
}
