package com.kuryelog.logic.economics.insights

import com.kuryelog.logic.economics.OfferGeo
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor

/** S47 C1a — kazanç haritasının ızgara hücresi (satır = güney→kuzey, sütun = batı→doğu). */
data class HeatCell(val row: Int, val col: Int)

/** Bakü için sabit 500 m ızgara. Başlangıç ve boyut değişmez: kayıtlı hücreler (HeatStat) buna göre okunur. */
object HeatGrid {
    const val CELL_M = 500.0
    const val ORIGIN_LAT = 40.20
    const val ORIGIN_LON = 49.60
    private const val M_PER_DEG_LAT = 111_320.0
    private val D_LAT = CELL_M / M_PER_DEG_LAT
    private val D_LON = CELL_M / (M_PER_DEG_LAT * cos(40.4 * PI / 180.0))

    /** Konumun hücresi; sonlu olmayan ya da geçersiz enlem/boylam için null. */
    fun cellOf(lat: Double, lon: Double): HeatCell? {
        if (!lat.isFinite() || !lon.isFinite() || lat !in -90.0..90.0 || lon !in -180.0..180.0) return null
        return HeatCell(floor((lat - ORIGIN_LAT) / D_LAT).toInt(), floor((lon - ORIGIN_LON) / D_LON).toInt())
    }

    fun center(c: HeatCell): OfferGeo.LatLon = OfferGeo.LatLon(ORIGIN_LAT + (c.row + 0.5) * D_LAT, ORIGIN_LON + (c.col + 0.5) * D_LON)

    /** 4 köşe, saat yönünde: güneybatı, kuzeybatı, kuzeydoğu, güneydoğu. */
    fun corners(c: HeatCell): List<OfferGeo.LatLon> {
        val s = ORIGIN_LAT + c.row * D_LAT; val n = s + D_LAT
        val w = ORIGIN_LON + c.col * D_LON; val e = w + D_LON
        return listOf(OfferGeo.LatLon(s, w), OfferGeo.LatLon(n, w), OfferGeo.LatLon(n, e), OfferGeo.LatLon(s, e))
    }
}
