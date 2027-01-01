package com.ocarroeletrico.core.network

import com.ocarroeletrico.core.common.Point
import com.ocarroeletrico.core.common.metresBetween
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull

/** Postos PT's network model, the same file ohmigo reads: one JSON for the whole country. */
const val CHARGERS_URL = "https://proximacentauri.ocarroeletrico.com/chargers.json"

/**
 * Postos PT's schema 1 had an optional top-level `hubs` list; schema 2 is the same file without it
 * (sites and their points are unchanged). Anything else is refused, never misread.
 */
const val MAX_CHARGERS_SCHEMA = 2

class UnsupportedChargersSchemaException(val schema: Int) : Exception("unsupported chargers.json schema $schema")

data class ChargerPoint(
    val id: String,
    val kw: Double?,
    val connector: String?,
    val dc: Boolean,
    val phases: Int?,
    val level: String?,
    val regime: String?,
)

data class ChargerSite(
    val id: String,
    val code: String?,
    val lat: Double,
    val lon: Double,
    val region: String?,
    val city: String?,
    val address: String?,
    val operator: String?,
    val operatorId: String?,
    val website: String?,
    val payment: List<String>,
    val points: List<ChargerPoint>,
) {
    val at: Point get() = Point(lat, lon)
}

data class ChargerSet(
    val schema: Int,
    val generatedAt: String,
    val sites: List<ChargerSite>,
) {
    private val index: Map<String, ChargerSite> by lazy { sites.associateBy { it.id } }
    fun site(id: String): ChargerSite? = index[id]
    fun siteByCode(code: String): ChargerSite? = sites.firstOrNull { it.code == code }

    /**
     * The sites within [metres] of a point, nearest first. The sort happens here, on the phone:
     * distance never goes to a server.
     */
    fun near(lat: Double, lon: Double, metres: Double, limit: Int = 50): List<Pair<ChargerSite, Double>> =
        sites.asSequence()
            .map { it to metresBetween(lat, lon, it.lat, it.lon) }
            .filter { it.second <= metres }
            .sortedBy { it.second }
            .take(limit)
            .toList()
}

/** Reads `chargers.json`. Third-party text is shown as it comes; the app never executes it. */
object Chargers {
    fun parse(json: String): ChargerSet {
        val root = Json.parseToJsonElement(json) as? JsonObject ?: throw IllegalArgumentException("chargers.json is not an object")
        val schema = (root["schema"] as? JsonPrimitive)?.intOrNull ?: throw IllegalArgumentException("chargers.json has no schema")
        if (schema !in 1..MAX_CHARGERS_SCHEMA) throw UnsupportedChargersSchemaException(schema)
        val generatedAt = (root["generatedAt"] as? JsonPrimitive)?.contentOrNull.orEmpty()
        val sitesArray = root["sites"] as? JsonArray ?: throw IllegalArgumentException("chargers.json has no sites")
        val sites = sitesArray.mapNotNull { (it as? JsonObject)?.let(::parseSite) }
        return ChargerSet(schema, generatedAt, sites)
    }

    private fun parseSite(o: JsonObject): ChargerSite? {
        val id = o.str("id") ?: return null
        val lat = o.dbl("lat") ?: return null
        val lon = o.dbl("lon") ?: return null
        if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return null
        return ChargerSite(
            id = id,
            code = o.str("code"),
            lat = lat,
            lon = lon,
            region = o.str("region"),
            city = o.str("city"),
            address = o.str("address"),
            operator = o.str("operator"),
            operatorId = o.str("operatorId"),
            website = o.str("website"),
            payment = (o["payment"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty(),
            points = (o["points"] as? JsonArray)?.mapNotNull { (it as? JsonObject)?.let(::parsePoint) }.orEmpty(),
        )
    }

    private fun parsePoint(o: JsonObject): ChargerPoint? {
        val id = o.str("id") ?: return null
        return ChargerPoint(
            id = id,
            kw = o.dbl("kw"),
            connector = o.str("connector"),
            dc = (o["dc"] as? JsonPrimitive)?.booleanOrNull ?: false,
            phases = (o["phases"] as? JsonPrimitive)?.intOrNull,
            level = o.str("level"),
            regime = o.str("regime"),
        )
    }

    private fun JsonObject.str(key: String): String? = (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
    private fun JsonObject.dbl(key: String): Double? = (get(key) as? JsonPrimitive)?.doubleOrNull
}
