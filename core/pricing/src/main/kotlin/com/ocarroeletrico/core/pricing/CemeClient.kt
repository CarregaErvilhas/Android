package com.ocarroeletrico.core.pricing

import com.ocarroeletrico.core.common.HttpReply
import com.ocarroeletrico.core.common.HttpTransport
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

const val CEME_BASE_URL = "https://ceme.ocarroeletrico.com"

sealed class CemeException(message: String) : Exception(message) {
    class Http(val status: Int, val code: String?) : CemeException("CEME HTTP $status${code?.let { ": $it" }.orEmpty()}")
    class Protocol(message: String) : CemeException(message)
}

/** One loading slice of `/v1/simulate`'s `profile`, on a quarter-hour UTC boundary. */
data class Slice(val at: String, val kwh: Double)

/** The body of `POST /v1/simulate`: a tariff simulation without a specific station. */
data class SimulateRequest(
    val kwh: Double = 40.0,
    /** ISO date-time; defaults to now on the server. */
    val at: String? = null,
    /** CONT (mainland), MAD (Madeira) or AZO (Azores): the VAT region. */
    val region: String = "CONT",
    val omie: Double? = null,
    val omieVazio: Double? = null,
    val omieFora: Double? = null,
    val useSpot: Boolean = false,
    val detail: Boolean = false,
    val profile: List<Slice>? = null,
    /** { tariff id: kWh already charged this month with it }, for KWH_GRATIS promotions. */
    val monthKwh: Map<String, Double> = emptyMap(),
) {
    init {
        require(region in REGIONS) { "region must be CONT, MAD or AZO" }
        require(kwh > 0.0 && kwh <= 1000.0) { "kwh must be > 0 and <= 1000" }
        require(profile == null || profile.size in 1..400) { "profile must have 1..400 slices" }
        require(monthKwh.size <= 100) { "at most 100 monthKwh entries" }
        for (v in listOfNotNull(omie, omieVazio, omieFora)) require(v > 0.0) { "OMIE prices must be positive" }
    }

    fun toJson(): JsonObject = buildJsonObject {
        put("region", region)
        put("kwh", kwh)
        at?.let { put("at", it) }
        omie?.let { put("omie", it) }
        omieVazio?.let { put("omieVazio", it) }
        omieFora?.let { put("omieFora", it) }
        if (useSpot) put("useSpot", true)
        if (detail) put("detail", true)
        if (profile != null) put("profile", buildJsonArray {
            for (s in profile) add(buildJsonObject { put("at", s.at); put("kwh", s.kwh) })
        })
        if (monthKwh.isNotEmpty()) put("monthKwh", buildJsonObject { for ((k, v) in monthKwh) put(k, v) })
    }

    companion object {
        val REGIONS = setOf("CONT", "MAD", "AZO")
    }
}

/** One tariff in the simulator's answer. */
data class TariffResult(
    val id: String,
    val ceme: String?,
    val name: String?,
    val voltage: String?,
    val popular: Boolean,
    val bundle: Boolean,
    val totalEur: Double?,
    val vat: Double?,
    val period: String?,
    val kind: String?,
)

data class SimulateResponse(
    val at: String?,
    val kwh: Double?,
    val region: String?,
    val omieSpotEurKwh: Double?,
    val data: List<TariffResult>,
    val raw: JsonObject,
)

/**
 * Client of CEME-v2 (`/v1/session`, `/v1/simulate`, `/v1/omie/stats`, `/v1/omie/daily`,
 * `/v1/omie/futures`, `/v1/indexed/quarters`).
 * The web session token is anonymous, valid 24 h and kept in RAM only.
 */
class CemeClient(
    private val transport: HttpTransport,
    private val baseUrl: String = CEME_BASE_URL,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private var token: String? = null
    private var expiresAtMs: Long = 0L

    fun invalidateSession() {
        token = null
        expiresAtMs = 0L
    }

    /** The web session token, minting one with `POST /v1/session` when missing or near expiry. */
    fun ensureSession(nowMs: Long = clock()): String {
        val current = token
        if (current != null && expiresAtMs - 60_000L > nowMs) return current
        val reply = transport.post("$baseUrl/v1/session", ByteArray(0))
        if (reply.status != 200) throw CemeException.Http(reply.status, errorCode(reply))
        val obj = Json.parseToJsonElement(reply.text) as? JsonObject ?: throw CemeException.Protocol("session is not an object")
        val fresh = obj.str("token") ?: throw CemeException.Protocol("session token missing")
        val expiresIn = obj.long("expires_in") ?: obj.long("expiresIn") ?: 86_400L
        token = fresh
        expiresAtMs = nowMs + expiresIn * 1000L
        return fresh
    }

    fun simulate(request: SimulateRequest): SimulateResponse {
        val reply = authedPost("/v1/simulate", request.toJson().toString())
        if (reply.status != 200) throw failure(reply)
        val obj = Json.parseToJsonElement(reply.text) as? JsonObject ?: throw CemeException.Protocol("simulate is not an object")
        val data = (obj["data"] as? JsonArray)?.mapNotNull { (it as? JsonObject)?.let(::parseTariff) }.orEmpty()
        val spot = (obj["omieSpot"] as? JsonObject)?.dbl("eurKwh")
        return SimulateResponse(obj.str("at"), obj.dbl("kwh"), obj.str("region"), spot, data, obj)
    }

    /** The CEME tariff list (`GET /v1/tariffs`). */
    fun tariffs(): JsonObject = authedGet("/v1/tariffs")

    /** OMIE day-ahead prices (`GET /v1/omie/stats`). */
    fun omieStats(): JsonObject = authedGet("/v1/omie/stats")

    /** OMIE daily summaries for the last [days] days (`GET /v1/omie/daily`). */
    fun omieDaily(days: Int = 30): JsonObject {
        require(days in 1..366) { "days must be 1..366" }
        return authedGet("/v1/omie/daily?days=$days")
    }

    /** OMIP futures (`GET /v1/omie/futures`). */
    fun omieFutures(): JsonObject = authedGet("/v1/omie/futures")

    /** Indexed tariff quarters (`GET /v1/indexed/quarters`). */
    fun indexedQuarters(): JsonObject = authedGet("/v1/indexed/quarters")

    private fun authedGet(path: String): JsonObject {
        var reply = transport.get("$baseUrl$path", mapOf("Authorization" to "Bearer ${ensureSession()}"))
        if (reply.status == 401) {
            invalidateSession()
            reply = transport.get("$baseUrl$path", mapOf("Authorization" to "Bearer ${ensureSession()}"))
        }
        if (reply.status != 200) throw failure(reply)
        return Json.parseToJsonElement(reply.text) as? JsonObject ?: throw CemeException.Protocol("$path did not answer an object")
    }

    private fun authedPost(path: String, body: String): HttpReply {
        val bytes = body.toByteArray(Charsets.UTF_8)
        var reply = transport.post("$baseUrl$path", bytes, headers = mapOf("Authorization" to "Bearer ${ensureSession()}"))
        if (reply.status == 401) {
            invalidateSession()
            reply = transport.post("$baseUrl$path", bytes, headers = mapOf("Authorization" to "Bearer ${ensureSession()}"))
        }
        return reply
    }

    private fun failure(reply: HttpReply): CemeException = when (reply.status) {
        401 -> CemeException.Http(401, "unauthorized")
        429 -> CemeException.Http(429, "rate_limited")
        else -> CemeException.Http(reply.status, errorCode(reply))
    }

    private fun errorCode(reply: HttpReply): String? = runCatching {
        val obj = Json.parseToJsonElement(reply.text) as? JsonObject ?: return null
        obj.str("code") ?: obj.str("error")
    }.getOrNull()

    private fun parseTariff(o: JsonObject): TariffResult? {
        val id = o.str("id") ?: return null
        return TariffResult(
            id = id,
            ceme = o.str("ceme"),
            name = o.str("name"),
            voltage = o.str("voltage"),
            popular = o.bool("popular") ?: false,
            bundle = o.bool("bundle") ?: false,
            totalEur = o.dbl("totalEur"),
            vat = o.dbl("vat"),
            period = o.str("period"),
            kind = o.str("kind"),
        )
    }
}
