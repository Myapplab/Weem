package com.kuryelog.logic.economics

import com.kuryelog.logic.economics.ShadowMode.RangeMargin
import com.kuryelog.logic.orders.OverlayText

/** S47 C2: teklif + iki batarya menzil kontrolünün sonucu: kalan enerji iş + eve dönüşe yeter mi. */
enum class RangeVerdict(val key: String) { ENOUGH("enough"), TIGHT("tight"), SHORT("short") }

/**
 * [availableWh] iki paketin toplamı (B2a), [needWh] kaçış kuralının istediği enerji, [afterPct] iş ve eve dönüşten sonra tahmini kalan yüzde
 * (kapasite bilinmiyorsa null), [homeKm] eve km ([homeKmIsBound]: bırakış noktası bilinmiyor, üst sınır), [bothPacks] ikinci paket sayıldı.
 */
data class OfferRangeCheck(val verdict: RangeVerdict, val availableWh: Double, val needWh: Double, val afterPct: Double?,
                           val homeKm: Double, val homeKmIsBound: Boolean, val bothPacks: Boolean)

/** Yalnız gösterim: kabul/ret her zaman kuryede; v2 sonucu ve puanı bundan etkilenmez. Uydurma veri yok: bilinmiyorsa null. */
object OfferRangeChecks {
    /** Mevcut enerji gereken enerjinin bu katından azsa "sınırda". */
    const val TIGHT_FACTOR = 1.15

    /**
     * [margin] v2 değerlendirmesinden; eve km yoksa üst sınır = [shownKm] + [hereToHomeKm] (üçgen eşitsizliği: bırakış → ev ≤ bırakış → konum + konum → ev,
     * bırakış → konum yaklaşık kartın km'si) ve [OfferRangeCheck.homeKmIsBound]. Hiçbiri yoksa null. [totalCapacityWh] bilinmiyorsa `afterPct` null.
     */
    fun of(margin: RangeMargin?, shownKm: Double?, hereToHomeKm: Double?, totalCapacityWh: Double?, externalWh: Double, whPerKm: Double? = null): OfferRangeCheck? {
        margin ?: return null
        if (!margin.availableWh.isFinite() || !margin.workWh.isFinite()) return null
        val exact = margin.homeKm?.takeIf { it.isFinite() && it >= 0 }
        val bound = if (exact == null && shownKm != null && hereToHomeKm != null && shownKm >= 0 && hereToHomeKm >= 0) shownKm + hereToHomeKm else null
        val homeKm = exact ?: bound ?: return null
        val need = (if (exact != null) margin.needWh else null) ?: EconomicsV2.escapeNeedWh(margin.workWh, homeKm, whPerKm)
        val verdict = when {
            margin.availableWh < need -> RangeVerdict.SHORT
            margin.availableWh < need * TIGHT_FACTOR -> RangeVerdict.TIGHT
            else -> RangeVerdict.ENOUGH
        }
        val whk = whPerKm?.takeIf { it != 0.0 } ?: EconomicsV2.pri(EconomicsV2.PRIORS).whPerKm
        val after = totalCapacityWh?.takeIf { it > 0 && it.isFinite() }?.let { cap ->
            (margin.availableWh - margin.workWh - homeKm * whk) / cap * 100.0
        }
        return OfferRangeCheck(verdict, margin.availableWh, need, after, homeKm, exact == null, externalWh > 0)
    }

    /** SHORT: var olan N5 metni ([OverlayText.rangeWarning]); iki paket ve üst sınır eklerle. */
    fun line(c: OfferRangeCheck, tl: (String, String) -> String): String = when (c.verdict) {
        RangeVerdict.ENOUGH -> OverlayText.rangeEnough(c.afterPct, c.bothPacks, tl)
        RangeVerdict.TIGHT -> OverlayText.rangeTight(c.homeKm, c.homeKmIsBound, c.bothPacks, tl)
        RangeVerdict.SHORT -> OverlayText.rangeWarning(c.homeKm, tl, c.homeKmIsBound, c.bothPacks)
    }
}
