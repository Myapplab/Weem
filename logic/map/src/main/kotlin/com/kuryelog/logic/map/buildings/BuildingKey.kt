package com.kuryelog.logic.map.buildings

import kotlin.math.cos
import kotlin.math.floor

/**
 * S48-12 bina anahtarı (saf): [CELL_M] metrelik hücre, `b:<iy>:<ix>`. Boylam ölçeği enlemin 0,1°'lik bandında sabit (aynı kapı hep aynı hücre); kapı yönü yok.
 * Restoran/POI kayıtlarıyla birleşmez (önek `b:`).
 */
object BuildingKey {
    const val CELL_M = 20.0
    private const val M_PER_DEG = 111_320.0

    /** (iy, ix); geçersiz koordinat → `IllegalArgumentException`. */
    fun cell(lat: Double, lon: Double): Pair<Long, Long> {
        require(lat.isFinite() && lon.isFinite() && lat in -90.0..90.0 && lon in -180.0..180.0) { "koordinat" }
        val band = Math.round(lat * 10) / 10.0
        val iy = floor(lat * M_PER_DEG / CELL_M).toLong()
        val ix = floor(lon * M_PER_DEG * cos(Math.toRadians(band)) / CELL_M).toLong()
        return iy to ix
    }

    fun of(lat: Double, lon: Double): String = cell(lat, lon).let { (y, x) -> "b:$y:$x" }

    /** Kendi hücresi + 8 komşu. */
    fun neighbours(lat: Double, lon: Double): List<String> = ring(lat, lon, 1)

    /** Kendi hücresi çevresinde [r] halkalık kare (r = 1 → 3×3). */
    fun ring(lat: Double, lon: Double, r: Int): List<String> {
        val (y, x) = cell(lat, lon)
        val out = ArrayList<String>((2 * r + 1) * (2 * r + 1))
        for (dy in -r..r) for (dx in -r..r) out += "b:${y + dy}:${x + dx}"
        return out
    }
}
