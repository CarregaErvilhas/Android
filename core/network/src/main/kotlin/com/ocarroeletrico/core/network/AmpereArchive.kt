package com.ocarroeletrico.core.network

import com.ocarroeletrico.core.common.CachePolicy
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import java.io.ByteArrayInputStream
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.zip.GZIPInputStream

/** AmpereArchive's mirror of the NAP live status: 1–2 MB gzip instead of the 40 MB NAP feed. */
const val ARCHIVE_STATUS_URL = "https://ohm-age.ocarroeletrico.com/v1/PT/status.json.gz"

/** Values the NAP uses. Anything else becomes "other" and is never read as free. */
val ARCHIVE_STATUSES = setOf("available", "unknown", "charging", "outOfOrder", "inoperative", "blocked", "planned")

/** Beyond this age the archive copy is considered stalled and is not shown as live. */
const val ARCHIVE_MAX_AGE_MS = 10 * 60_000L

const val MAX_ARCHIVE_GZIP_BYTES = 8 shl 20
const val MAX_ARCHIVE_RAW_BYTES = 64 shl 20

data class ArchiveFee(val policy: String, val eur: Double)

/** [status] is one of [ARCHIVE_STATUSES] or "other". */
data class PointStatus(val status: String, val fees: List<ArchiveFee> = emptyList()) {
    /** Free or unknown (a lot of the network reports unknown). Never assume a fault is usable. */
    val usable: Boolean get() = status == "available" || status == "unknown"
}

data class ArchiveStatus(
    /** The feed's own publication time, kept only when it is a real ISO 8601 date-time. */
    val publishedAt: String?,
    /** Keyed "SITE/POINT": point ids repeat across sites, the pair is the identity. */
    val points: Map<String, PointStatus>,
    val otherStatuses: Int = 0,
)

object AmpereArchive {
    private val ISO = Regex("""^(\d{4})-(\d{2})-(\d{2})T([01]\d|2[0-3]):[0-5]\d:[0-5]\d(\.\d{1,9})?(Z|[+-]\d{2}:\d{2})?$""")

    fun pointKey(siteId: String, pointId: String) = "$siteId/$pointId"

    /** Parses the gzip (or plain) status file: `{ publishedAt, points: { "SITE/POINT": { s, f: [{ policy, eur }] } } }`. */
    fun parseStatus(bytes: ByteArray): ArchiveStatus {
        val raw = if (bytes.size >= 2 && bytes[0] == 0x1f.toByte() && bytes[1] == 0x8b.toByte()) gunzip(bytes) else bytes
        require(raw.size <= MAX_ARCHIVE_RAW_BYTES) { "archive status too large" }
        val root = Json.parseToJsonElement(String(raw, Charsets.UTF_8)) as? JsonObject
            ?: throw IllegalArgumentException("archive status is not an object")
        val publishedAt = (root["publishedAt"] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
        val pointsObj = root["points"] as? JsonObject ?: throw IllegalArgumentException("archive status has no points")
        val points = LinkedHashMap<String, PointStatus>()
        var other = 0
        for ((key, value) in pointsObj) {
            val slash = key.lastIndexOf('/')
            if (slash <= 0 || slash == key.length - 1) continue
            val entry = value as? JsonObject ?: continue
            val declared = (entry["s"] as? JsonPrimitive)?.contentOrNull
            val status = if (declared != null && declared in ARCHIVE_STATUSES) declared else "other"
            if (status == "other") other++
            val fees = (entry["f"] as? JsonArray)?.mapNotNull { f ->
                val fo = f as? JsonObject ?: return@mapNotNull null
                val policy = (fo["policy"] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull ?: return@mapNotNull null
                val eur = (fo["eur"] as? JsonPrimitive)?.doubleOrNull ?: return@mapNotNull null
                if (eur.isFinite() && eur >= 0) ArchiveFee(policy, eur) else null
            }.orEmpty()
            points[key] = PointStatus(status, fees)
        }
        return ArchiveStatus(isoTime(publishedAt), points, other)
    }

    private fun hasOffset(value: String): Boolean =
        value.endsWith("Z") || value.getOrNull(19) == '+' || value.getOrNull(19) == '-' ||
            value.drop(19).contains('+') || value.drop(19).contains('-')

    /** The string if it is a real ISO 8601 date-time (02-30 and 25:00 are refused), else null. */
    fun isoTime(value: String?): String? {
        if (value == null || !ISO.matches(value)) return null
        return if (publishedAtMillis(value) != null) value else null
    }

    /** Publication time in epoch milliseconds, or null when missing or not a real date-time. */
    fun publishedAtMillis(value: String?): Long? {
        if (value == null || !ISO.matches(value)) return null
        return runCatching {
            if (hasOffset(value)) OffsetDateTime.parse(value).toInstant().toEpochMilli()
            else LocalDateTime.parse(value).toInstant(ZoneOffset.UTC).toEpochMilli()
        }.getOrNull()
    }

    /** Stale when the publication time is missing, unreadable, or older than [maxAgeMs] at [nowMs]. */
    fun isStale(publishedAt: String?, nowMs: Long, maxAgeMs: Long = ARCHIVE_MAX_AGE_MS): Boolean {
        val at = publishedAtMillis(publishedAt) ?: return true
        return nowMs - at > maxAgeMs
    }

    private fun gunzip(bytes: ByteArray): ByteArray =
        GZIPInputStream(ByteArrayInputStream(bytes)).use { input ->
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(16 * 1024)
            var total = 0
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                total += n
                require(total <= MAX_ARCHIVE_RAW_BYTES) { "archive status too large" }
                out.write(buf, 0, n)
            }
            out.toByteArray()
        }
}

/**
 * The live status kept in RAM only (never on disk), with its age. The app shows how old it is:
 * a stale status is said to be stale, never passed off as live.
 */
class LiveStatusStore(private val clock: () -> Long = System::currentTimeMillis) {
    var status: ArchiveStatus? = null
        private set
    var fetchedAtMs: Long = 0L
        private set
    var etag: String? = null
        private set

    fun update(status: ArchiveStatus, etag: String?, nowMs: Long = clock()) {
        this.status = status
        this.etag = etag
        this.fetchedAtMs = nowMs
    }

    fun clear() {
        status = null
        etag = null
        fetchedAtMs = 0L
    }

    /** Fresh for [ttlMs] (15 min by default). */
    fun isFresh(nowMs: Long = clock(), ttlMs: Long = CachePolicy.LIVE_MS): Boolean =
        status != null && nowMs - fetchedAtMs in 0 until ttlMs

    /** Age of the data in seconds: from the feed's publication time when present, else from our fetch. */
    fun ageSeconds(nowMs: Long = clock()): Long? {
        val s = status ?: return null
        val at = AmpereArchive.publishedAtMillis(s.publishedAt) ?: fetchedAtMs
        return ((nowMs - at).coerceAtLeast(0) / 1000)
    }

    fun point(siteId: String, pointId: String): PointStatus? = status?.points?.get(AmpereArchive.pointKey(siteId, pointId))
}
