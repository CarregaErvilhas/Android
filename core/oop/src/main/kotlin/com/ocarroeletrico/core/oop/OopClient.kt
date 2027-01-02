package com.ocarroeletrico.core.oop

import com.ocarroeletrico.core.common.CacheJanitor
import com.ocarroeletrico.core.common.CacheKind
import com.ocarroeletrico.core.common.HttpReply
import com.ocarroeletrico.core.common.HttpTransport
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import java.net.URLEncoder

const val OOP_BASE_URL = "https://olhaoposto.ocarroeletrico.com"

/** A published comment on a station or location, newest first. */
data class Comment(
    val id: String,
    val author: String?,
    val text: String,
    val createdAt: String?,
    val socketId: String? = null,
)

/** One station as olh'o'posto answers `GET /api/v1/stations/{id}`: shown only after the person opens it. */
data class StationDetail(
    val id: String,
    val name: String?,
    val operator: String?,
    val address: String?,
    val municipality: String?,
    val region: String?,
    val status: String?,
    val lifecycle: String?,
    val raw: JsonObject,
) {
    /** Unconfirmed (OSM-n… / CNF-…) places are to be confirmed, never shown as a place to charge. */
    val unconfirmed: Boolean get() = lifecycle == "unconfirmed" || id.startsWith("OSM-n") || id.startsWith("CNF-")
    /** Under construction: never shown as a place to charge. */
    val construction: Boolean get() = lifecycle == "construction" || id.startsWith("OSM-w")
}

data class CommentPage(val targetId: String, val count: Int, val comments: List<Comment>, val url: String?)

sealed class OopException(message: String) : Exception(message) {
    class Http(val status: Int, val code: String?) : OopException("olh'o'posto HTTP $status${code?.let { ": $it" }.orEmpty()}")
    class Protocol(message: String) : OopException(message)
}

/**
 * olh'o'posto's public API. Detail and comments are fetched **only when a station is opened**
 * (`openStation` / `comments`), never in bulk while scrolling, and the last 20 opened stations
 * live in the [CacheJanitor] visited cache, purged after 24 h.
 */
class OopClient(
    private val transport: HttpTransport,
    private val cache: CacheJanitor? = null,
    private val baseUrl: String = OOP_BASE_URL,
) {
    /** Opens one station: returns the cached copy (24 h LRU) or fetches it now. */
    fun openStation(siteId: String): StationDetail {
        require(siteId.isNotBlank() && siteId.length <= 120) { "site id" }
        cache?.get(CacheKind.Visited, "site:$siteId")?.let { bytes ->
            runCatching { parseStation(bytes.toString(Charsets.UTF_8)) }.getOrNull()?.let { return it }
        }
        val reply = transport.get("$baseUrl/api/v1/stations/${encode(siteId)}")
        if (reply.status != 200) throw OopException.Http(reply.status, errorCode(reply))
        val detail = parseStation(reply.text)
        runCatching { cache?.put(CacheKind.Visited, "site:$siteId", reply.body) }
        return detail
    }

    /** Published comments of a station or location, newest first. Only when the person opens the comments. */
    fun comments(targetId: String, location: Boolean = false, limit: Int = 20): CommentPage {
        require(targetId.isNotBlank() && targetId.length <= 120) { "target id" }
        require(limit in 1..100) { "limit must be 1..100" }
        val folder = if (location) "locations" else "stations"
        val reply = transport.get("$baseUrl/api/v1/$folder/${encode(targetId)}/comments?limit=$limit")
        if (reply.status != 200) throw OopException.Http(reply.status, errorCode(reply))
        return parseComments(targetId, reply.text)
    }

    /** The `#CaçaAosPostos` list of missions, read with [readMissions]. */
    fun missionsJson(): String {
        val reply = transport.get("$baseUrl/api/v1/missions")
        if (reply.status != 200) throw OopException.Http(reply.status, errorCode(reply))
        return reply.text
    }

    fun missions(): List<Place> = readMissions(missionsJson())

    /** Posts an answer to a question as a comment on its station. Needs the person's token. */
    fun answer(token: String, stationId: String, text: String): HttpReply {
        require(answerLength(text) in 1..ANSWER_MAX) { "answer must be 1..$ANSWER_MAX characters" }
        return transport.post(
            "$baseUrl/api/v1/stations/${encode(stationId)}/comments",
            answerBody(text).toByteArray(Charsets.UTF_8),
            headers = mapOf("Authorization" to "Bearer $token"),
        )
    }

    private fun parseStation(json: String): StationDetail {
        val o = Json.parseToJsonElement(json) as? JsonObject ?: throw OopException.Protocol("station is not an object")
        val id = o.str("id") ?: throw OopException.Protocol("station has no id")
        val lifecycle = o.str("lifecycle") ?: when {
            o.bool("construction") == true -> "construction"
            o.bool("unconfirmed") == true -> "unconfirmed"
            else -> null
        }
        return StationDetail(
            id = id,
            name = o.str("name"),
            operator = (o["operator"] as? JsonObject)?.str("name") ?: o.str("operator"),
            address = o.str("address"),
            municipality = o.str("municipality"),
            region = o.str("region"),
            status = o.str("status"),
            lifecycle = lifecycle,
            raw = o,
        )
    }

    private fun parseComments(targetId: String, json: String): CommentPage {
        val o = Json.parseToJsonElement(json) as? JsonObject ?: throw OopException.Protocol("comments is not an object")
        val comments = (o["results"] as? JsonArray)?.mapNotNull { e ->
            val c = e as? JsonObject ?: return@mapNotNull null
            val id = c.str("id") ?: return@mapNotNull null
            val text = c.str("text") ?: c.str("body") ?: return@mapNotNull null
            val socket = c["socket"] as? JsonObject
            Comment(id, c.str("author"), text, c.str("created_at") ?: c.str("createdAt"), socket?.str("id"))
        }.orEmpty()
        return CommentPage(targetId, (o["count"] as? JsonPrimitive)?.intOrNull ?: comments.size, comments, o.str("url"))
    }

    private fun errorCode(reply: HttpReply): String? = runCatching {
        (Json.parseToJsonElement(reply.text) as? JsonObject)?.str("error")
    }.getOrNull()

    private fun encode(s: String) = URLEncoder.encode(s, "UTF-8")

    private companion object {
        fun JsonObject.str(key: String): String? = (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
        fun JsonObject.bool(key: String): Boolean? = (get(key) as? JsonPrimitive)?.booleanOrNull
    }
}
