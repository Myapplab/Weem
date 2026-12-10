package com.kuryelog.logic.map.input

/**
 * S48-4 E2: ağsız adres → koordinat. Kurye uygulamasının adres satırında Plus Code ("9RQW+344 Baku", Bolt restoranları) ya da koordinat
 * varsa [AddressParser] yerelde çözer; düz sokak adresi çözülmez (null: Android `Geocoder` denenir). Sonuç Azerbaycan sınırı içindedir.
 */
object LocalCoordinate {
    /** [lat, lon] ya da null. */
    fun resolve(address: String): DoubleArray? {
        val c = AddressParser.parse(address) as? ParsedDestination.Coordinate ?: return null
        return doubleArrayOf(c.point.lat, c.point.lon)
    }
}
