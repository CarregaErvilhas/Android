package com.ocarroeletrico.core.pricing

import com.ocarroeletrico.core.common.HttpReply
import com.ocarroeletrico.core.common.HttpTransport
import com.ocarroeletrico.core.common.PowSolver
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put

const val OHMIGO_BASE_URL = "https://ohmigo.ocarroeletrico.com"

/** The API accepts at most 25 site ids per call (one canonical 15 km cell batch). */
const val OHMIGO_MAX_SITE_IDS = 25

/** One option (a CEME tariff, ad hoc price, direct offer or OPC direct price) as ohmigo answers it. */
class QuoteOption(private val json: JsonObject) {
    val tariffId: String? get() = json.str("tariffId")
    val offerId: String? get() = json.str("offerId")
    val kind: String? get() = json.str("kind")
    val label: String? get() = json.str("label")
    val provider: String? get() = json.str("provider")
    val audience: String? get() = json.str("audience")
    val total: Double? get() = json.dbl("total")
    val yours: Boolean? get() = json.bool("yours")
    val notYours: Boolean? get() = json.bool("notYours")
    val listed: Boolean? get() = json.bool("listed")
    val raw: JsonObject get() = json

    /** The server's `yours`, or, when the server sent none, whether the tariff is in the person's wallet. */
    fun isYours(myTariffIds: List<String>): Boolean =
        yours ?: (tariffId != null && tariffId in myTariffIds && notYours != true)
}

/** The person's wallet against the rest of the market on one station. */
data class WalletSplit(
    val yours: List<QuoteOption>,
    val others: List<QuoteOption>,
    /** Cheapest option outside the wallet, when it is cheaper than the best of the wallet. */
    val savingOutside: QuoteOption? = null,
    val savingEur: Double = 0.0,
)

/** Splits options into "Com a tua carteira" and "Outras opções neste posto". */
fun splitOptions(options: List<QuoteOption>, myTariffIds: List<String> = emptyList()): WalletSplit {
    val (mine, rest) = options.partition { it.isYours(myTariffIds) }
    val bestMine = mine.mapNotNull { it.total }.minOrNull()
    val bestOther = rest.filter { it.total != null }.minByOrNull { it.total!! }
    val saving = if (bestMine != null && bestOther?.total != null && bestOther.total!! < bestMine) bestMine - bestOther.total!! else 0.0
    return WalletSplit(mine, rest, if (saving > 0.0) bestOther else null, saving)
}

/** The body of `POST /api/v1/quote`. Built field by field: there is no place to put coordinates or a nickname. */
data class QuoteRequest(
    val siteIds: List<String>,
    val car: QuoteCar,
    val tariffIds: List<String> = emptyList(),
    val audiences: List<String> = emptyList(),
    /** ISO 8601 with a UTC offset, between 7 days ago and 365 days ahead. */
    val startTime: String? = null,
    val lang: String = "pt",
    val detail: Boolean = false,
    val monthKwh: Map<String, Double> = emptyMap(),
    val tariffsShown: Int? = null,
) {
    init {
        require(siteIds.isNotEmpty() && siteIds.size <= OHMIGO_MAX_SITE_IDS) { "siteIds must be 1..$OHMIGO_MAX_SITE_IDS" }
        require(siteIds.all { it.length in 1..80 }) { "site id length" }
        require(tariffIds.size <= 20) { "at most 20 tariff ids" }
        require(tariffsShown == null || tariffsShown in 1..20) { "tariffsShown must be 1..20" }
        require(monthKwh.size <= 50) { "at most 50 month_kwh entries" }
        require(lang == "pt" || lang == "en") { "lang must be pt or en" }
    }

    fun toJson(): JsonObject = buildJsonObject {
        put("site_ids", buildJsonArray { for (id in siteIds.distinct()) add(JsonPrimitive(id)) })
        put("car", buildJsonObject {
            put("batteryKwh", car.batteryKwh)
            car.volts?.let { put("volts", it) }
            put("startPct", car.startPct)
            put("targetPct", car.targetPct)
            car.acKw?.let { put("acKw", it) }
            car.dcKw?.let { put("dcKw", it) }
            car.dc10to80Minutes?.let { put("dc10to80Minutes", it) }
            // The API wants at least two points when a curve is sent.
            if (car.curve.size >= 2) put("curve", buildJsonArray {
                for (p in car.curve) add(buildJsonObject { put("soc", p.soc); put("kw", p.kw) })
            })
            if (car.connectors.isNotEmpty()) put("connectors", buildJsonArray { for (c in car.connectors) add(JsonPrimitive(c)) })
        })
        if (tariffIds.isNotEmpty()) put("tariff_ids", buildJsonArray { for (t in tariffIds.distinct()) add(JsonPrimitive(t)) })
        if (audiences.isNotEmpty()) put("audiences", buildJsonArray { for (a in audiences) add(JsonPrimitive(a)) })
        startTime?.let { put("start_time", it) }
        put("lang", lang)
        if (detail) put("detail", true)
        if (monthKwh.isNotEmpty()) put("month_kwh", buildJsonObject { for ((k, v) in monthKwh) put(k, v) })
        tariffsShown?.let { put("tariffs_shown", it) }
    }
}

/** One site of the answer, already with the server's `yours` tags. */
data class SiteQuote(
    val siteId: String,
    val found: Boolean,
    val operator: String?,
    val address: String?,
    val city: String?,
    val region: String?,
    val headline: QuoteOption?,
    val best: QuoteOption?,
    val options: List<QuoteOption>,
    val assumptions: List<String>,
    val sockets: List<JsonObject>,
    val status: String?,
    val total: Double?,
    val totalDetail: JsonObject? = null,
    val pointId: String?,
    val kw: Double?,
    val connector: String?,
    val plug: String?,
    val dc: Boolean?,
    val regime: String?,
    val opc: JsonObject?,
    val session: JsonObject?,
    val promos: JsonArray?,
    val cemeUnavailable: Boolean,
) {
    val totalComplete: Boolean? get() = totalDetail?.bool("complete")
    fun split(myTariffIds: List<String> = emptyList()): WalletSplit = splitOptions(options, myTariffIds)
}

data class QuoteResponse(
    val generatedAt: String?,
    val liveAgeSeconds: Long?,
    val liveFresh: Boolean?,
    val lang: String?,
    val sites: List<SiteQuote>,
) {
    fun site(id: String): SiteQuote? = sites.firstOrNull { it.siteId == id }

    companion object {
        fun parse(json: String): QuoteResponse {
            val root = Json.parseToJsonElement(json) as? JsonObject ?: throw OhmigoException.Protocol("quote is not an object")
            return QuoteResponse(
                generatedAt = root.str("generatedAt"),
                liveAgeSeconds = root.long("liveAgeSeconds"),
                liveFresh = root.bool("liveFresh"),
                lang = root.str("lang"),
                sites = (root["sites"] as? JsonArray)?.mapNotNull { (it as? JsonObject)?.let(::parseSite) }.orEmpty(),
            )
        }

        private fun parseSite(o: JsonObject): SiteQuote? {
            val id = o.str("siteId") ?: return null
            return SiteQuote(
                siteId = id,
                found = o.bool("found") ?: true,
                operator = o.str("operator"),
                address = o.str("address"),
                city = o.str("city"),
                region = o.str("region"),
                headline = (o["headline"] as? JsonObject)?.let(::QuoteOption),
                best = (o["best"] as? JsonObject)?.let(::QuoteOption),
                options = (o["options"] as? JsonArray)?.filterIsInstance<JsonObject>().orEmpty().map(::QuoteOption),
                assumptions = (o["assumptions"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty(),
                sockets = (o["sockets"] as? JsonArray)?.filterIsInstance<JsonObject>().orEmpty(),
                status = o.str("status"),
                total = (o["total"] as? JsonObject)?.dbl("eur") ?: o.dbl("total"),
                totalDetail = o["total"] as? JsonObject,
                pointId = o.str("pointId"),
                kw = o.dbl("kw"),
                connector = o.str("connector"),
                plug = o.str("plug"),
                dc = o.bool("dc"),
                regime = o.str("regime"),
                opc = o["opc"] as? JsonObject,
                session = o["session"] as? JsonObject,
                promos = o["promos"] as? JsonArray,
                cemeUnavailable = o.bool("cemeUnavailable") ?: false,
            )
        }
    }
}

sealed class OhmigoException(message: String) : Exception(message) {
    class Http(val status: Int, val code: String?) : OhmigoException("ohmigo HTTP $status${code?.let { ": $it" }.orEmpty()}")
    class RateLimited(val retryAfterSeconds: Int) : OhmigoException("ohmigo rate limit: retry in ${retryAfterSeconds}s")
    class Protocol(message: String) : OhmigoException(message)
}

/** The anonymous session token: random `sid`, valid 24 h, kept in RAM only and never persisted. */
data class OhmigoSession(val token: String, val expiresAtMs: Long)

/**
 * Client of `ohmigo`'s HTTP API (`/api/v1/session/challenge`, `/api/v1/session`, `/api/v1/quote`).
 * Prices come from the same `quote.js`/`charging.js` as `/mcp`: the app does zero pricing maths.
 */
class OhmigoClient(
    private val transport: HttpTransport,
    private val baseUrl: String = OHMIGO_BASE_URL,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private var session: OhmigoSession? = null

    val hasSession: Boolean get() = session != null

    /** The current session, minting one (challenge + micro-PoW) when missing or near expiry. */
    fun ensureSession(nowMs: Long = clock()): OhmigoSession {
        val current = session
        if (current != null && current.expiresAtMs - 60_000L > nowMs) return current
        return mintSession(nowMs)
    }

    fun invalidateSession() { session = null }

    private fun mintSession(nowMs: Long): OhmigoSession {
        val challengeReply = transport.get("$baseUrl/api/v1/session/challenge")
        if (challengeReply.status != 200) throw OhmigoException.Http(challengeReply.status, errorCode(challengeReply))
        val challengeObj = Json.parseToJsonElement(challengeReply.text) as? JsonObject ?: throw OhmigoException.Protocol("challenge is not an object")
        val challenge = challengeObj.str("challenge") ?: throw OhmigoException.Protocol("challenge missing")
        val difficulty = challengeObj.int("difficulty") ?: throw OhmigoException.Protocol("difficulty missing")
        if (challenge.length !in 1..PowSolver.MAX_CHALLENGE_LENGTH || difficulty !in 0..PowSolver.MAX_DIFFICULTY) {
            throw OhmigoException.Protocol("challenge parameters out of bounds")
        }
        val nonce = try {
            PowSolver.solve(challenge, difficulty)
        } catch (e: RuntimeException) {
            throw OhmigoException.Protocol(e.message ?: "proof of work failed")
        }
        val body = buildJsonObject { put("challenge", challenge); put("nonce", nonce) }.toString()
        val reply = transport.post("$baseUrl/api/v1/session", body.toByteArray(Charsets.UTF_8))
        if (reply.status != 200) throw OhmigoException.Http(reply.status, errorCode(reply))
        val obj = Json.parseToJsonElement(reply.text) as? JsonObject ?: throw OhmigoException.Protocol("session is not an object")
        val token = obj.str("token") ?: throw OhmigoException.Protocol("session token missing")
        val expiresIn = obj.long("expiresIn") ?: 86_400L
        return OhmigoSession(token, nowMs + expiresIn * 1000L).also { session = it }
    }

    fun quote(request: QuoteRequest): QuoteResponse {
        val body = request.toJson().toString().toByteArray(Charsets.UTF_8)
        val first = sendQuote(body)
        val reply = if (first.status == 401) {
            // Expired or rotated secret: a fresh anonymous session and one more try.
            invalidateSession()
            sendQuote(body)
        } else first
        return when (reply.status) {
            200 -> QuoteResponse.parse(reply.text)
            429 -> {
                val retry = reply.header("retry-after")?.toIntOrNull()
                    ?: runCatching { (Json.parseToJsonElement(reply.text) as JsonObject).int("retryAfterSeconds") }.getOrNull()
                    ?: 60
                throw OhmigoException.RateLimited(retry)
            }
            else -> throw OhmigoException.Http(reply.status, errorCode(reply))
        }
    }

    private fun sendQuote(body: ByteArray): HttpReply {
        val token = ensureSession().token
        return transport.post(
            "$baseUrl/api/v1/quote",
            body,
            headers = mapOf("Authorization" to "Bearer $token"),
        )
    }

    private fun errorCode(reply: HttpReply): String? = runCatching {
        (Json.parseToJsonElement(reply.text) as? JsonObject)?.str("error")
    }.getOrNull()
}
