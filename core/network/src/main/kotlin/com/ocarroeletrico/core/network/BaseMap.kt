package com.ocarroeletrico.core.network

import com.ocarroeletrico.core.common.METRES_PER_DEGREE
import com.ocarroeletrico.core.common.metresBetween
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt

/** Postos PT's main roads and towns, from OpenStreetMap: one file for the whole country. */
const val BASE_MAP_URL = "https://postos.ocarroeletrico.com/data/basemap.json"

/** [rank]: 0 city, 1 town, 2 village, 3 suburb. */
class Town(val name: String, val lat: Double, val lon: Double, val rank: Int)

/** [rank]: 0 motorway, 1 trunk, 2 primary, 3 other through roads, 4 streets. [line]: longitude, latitude, longitude, latitude... */
class Road(val rank: Int, val line: DoubleArray, val name: String? = null) {
    private val lons = span(0)
    private val lats = span(1)

    private fun span(first: Int): ClosedRange<Double> {
        var (min, max) = line[first] to line[first]
        for (i in first until line.size step 2) { min = minOf(min, line[i]); max = maxOf(max, line[i]) }
        return min..max
    }

    internal fun touches(lats: ClosedRange<Double>, lons: ClosedRange<Double>) =
        this.lats.start <= lats.endInclusive && this.lats.endInclusive >= lats.start &&
            this.lons.start <= lons.endInclusive && this.lons.endInclusive >= lons.start
}

class BaseMap(val towns: List<Town>, val roads: List<Road>) {
    /**
     * What to draw [metres] around a point. The lines are simplified to about 250 m, so where
     * the streets show they would be beside the real road: better none. Far out, the smaller ones are clutter.
     */
    fun around(lat: Double, lon: Double, metres: Double): BaseMap =
        around(lat, lon, halfHeightMetres = metres, halfWidthMetres = metres, detailMetres = metres)

    /**
     * What to draw within a rectangular viewport ([halfHeightMetres] north/south, [halfWidthMetres]
     * east/west), using [detailMetres] to decide which road ranks remain legible.
     */
    fun around(
        lat: Double,
        lon: Double,
        halfHeightMetres: Double,
        halfWidthMetres: Double,
        detailMetres: Double = minOf(halfHeightMetres, halfWidthMetres),
    ): BaseMap {
        val dLat = halfHeightMetres / METRES_PER_DEGREE
        val dLon = halfWidthMetres / (METRES_PER_DEGREE * cos(Math.toRadians(lat)).coerceAtLeast(0.2))
        val lats = lat - dLat..lat + dLat
        val lons = lon - dLon..lon + dLon
        val upTo = if (detailMetres <= STREETS_M) -1 else if (detailMetres < 20_000) 2 else 1
        return BaseMap(
            towns.filter { it.lat in lats && it.lon in lons }
                .sortedWith(compareBy({ it.rank }, { metresBetween(lat, lon, it.lat, it.lon) })),
            roads.filter { it.rank <= upTo && it.touches(lats, lons) },
        )
    }

    companion object {
        fun parse(json: String): BaseMap {
            val o = Json.parseToJsonElement(json) as? JsonObject ?: throw IllegalArgumentException("basemap is not an object")
            val placesArr = o["places"] as? JsonArray ?: throw IllegalArgumentException("basemap has no places")
            val roadsArr = o["roads"] as? JsonArray ?: throw IllegalArgumentException("basemap has no roads")
            val towns = placesArr.mapNotNull { entry ->
                val row = entry as? JsonArray ?: return@mapNotNull null
                if (row.size < 4) return@mapNotNull null
                val name = (row[0] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
                val lon = (row[1] as? JsonPrimitive)?.doubleOrNull?.takeIf { it in -180.0..180.0 } ?: return@mapNotNull null
                val lat = (row[2] as? JsonPrimitive)?.doubleOrNull?.takeIf { it in -90.0..90.0 } ?: return@mapNotNull null
                val rank = (row[3] as? JsonPrimitive)?.intOrNull ?: return@mapNotNull null
                Town(name, lat, lon, rank)
            }
            val roads = roadsArr.mapNotNull { entry ->
                val row = entry as? JsonArray ?: return@mapNotNull null
                if (row.size < 2) return@mapNotNull null
                val rank = (row[0] as? JsonPrimitive)?.intOrNull ?: return@mapNotNull null
                val line = row[1] as? JsonArray ?: return@mapNotNull null
                val coords = line.mapNotNull { (it as? JsonPrimitive)?.doubleOrNull?.takeIf { v -> v.isFinite() } }
                if (coords.size != line.size || coords.size < 4 || coords.size % 2 != 0) return@mapNotNull null
                Road(rank, coords.toDoubleArray())
            }
            return BaseMap(towns, roads)
        }
    }
}

/** Metres east and north of a point. Flat, which is near enough as far as the map shows. */
class Centre(val lat: Double, val lon: Double) {
    private val perLon = METRES_PER_DEGREE * cos(Math.toRadians(lat))
    fun east(lon: Double) = (lon - this.lon) * perLon
    fun north(lat: Double) = (lat - this.lat) * METRES_PER_DEGREE

    /** 0 north, 1 north-east, 2 east... 7 north-west. */
    fun compass(lat: Double, lon: Double) = (Math.toDegrees(atan2(east(lon), north(lat))) / 45).roundToInt().mod(8)
}
