package com.ocarroeletrico.core.common

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.security.MessageDigest

/**
 * How long each kind of cached file may live. Nothing on disk stays forever: on every start
 * [CacheJanitor.sweep] physically deletes what is past its time, so no forensic trail of the
 * places a person looked at survives.
 */
object CachePolicy {
    /** Live charger status (`status.json.gz`). */
    const val LIVE_MS = 15 * 60_000L
    /** Answers from `POST /api/v1/quote`. */
    const val QUOTE_MS = 15 * 60_000L
    /** Visited station details (photos, comments, usage shards). */
    const val VISITED_MS = 24 * 3_600_000L
    const val VISITED_MAX = 20
    /** Street-map PMTiles blocks not used for this long. */
    const val TILE_MS = 14 * 24 * 3_600_000L
    /** Drafts that were never published. */
    const val DRAFT_MS = 48 * 3_600_000L
}

/**
 * [expiryFromAccess]: the TTL counts from the last read (tiles: blocks not used for 14 days are
 * purged). Otherwise the expiry is fixed when the entry is written: reading a live status after
 * 14 minutes does not extend its 15 minutes, and a draft is gone 48 hours after it was written.
 */
enum class CacheKind(val folder: String, val ttlMs: Long, val maxEntries: Int?, val expiryFromAccess: Boolean = false) {
    Live("live", CachePolicy.LIVE_MS, null),
    Quote("quotes", CachePolicy.QUOTE_MS, null),
    Visited("visited", CachePolicy.VISITED_MS, CachePolicy.VISITED_MAX),
    Tile("tiles", CachePolicy.TILE_MS, null, expiryFromAccess = true),
    Draft("drafts", CachePolicy.DRAFT_MS, null),
}

/**
 * Disk cache with expiry. Keys are hashed before they become file names, so a key can never
 * escape the cache folder and the folder itself does not spell out what was looked at.
 *
 * Each file starts with its fixed expiry time (epoch ms) followed by the payload; the file's own
 * modification time is only the last use, for the LRU limit of visited stations.
 *
 * Position is never cached here: [put] refuses keys that look like coordinates. GPS stays in RAM.
 */
class CacheJanitor(
    private val root: File,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private fun dir(kind: CacheKind) = File(root, kind.folder).also { it.mkdirs() }

    private fun fileFor(kind: CacheKind, key: String) = File(dir(kind), sha256(key).take(40) + ".bin")

    /**
     * Stores [bytes] under [key]. Refuses keys that look like a position: a latitude, a longitude
     * or a coordinate pair belongs in memory only.
     */
    fun put(kind: CacheKind, key: String, bytes: ByteArray) {
        require(key.isNotBlank()) { "empty cache key" }
        require(!looksLikePosition(key)) { "position must never be written to disk" }
        val now = clock()
        val file = fileFor(kind, key)
        writeAtomic(file, now + kind.ttlMs, bytes)
        file.setLastModified(now)
        enforceLimit(kind, now)
    }

    /** The stored bytes, or null when missing or expired. A hit counts as a use (LRU; extends tiles). */
    fun get(kind: CacheKind, key: String): ByteArray? {
        val file = fileFor(kind, key)
        if (!file.isFile) return null
        val now = clock()
        val raw = runCatching { file.readBytes() }.getOrNull()
        if (raw == null || raw.size < HEADER_BYTES) {
            file.delete()
            return null
        }
        val expireAt = ByteBuffer.wrap(raw, 0, HEADER_BYTES).long
        if (now > expireAt) {
            file.delete()
            return null
        }
        if (kind.expiryFromAccess) {
            runCatching {
                RandomAccessFile(file, "rw").use { raf ->
                    raf.seek(0)
                    raf.writeLong(now + kind.ttlMs)
                }
            }
        }
        file.setLastModified(now)
        return raw.copyOfRange(HEADER_BYTES, raw.size)
    }

    fun remove(kind: CacheKind, key: String) {
        fileFor(kind, key).delete()
    }

    fun clear(kind: CacheKind) {
        dir(kind).listFiles()?.forEach { it.delete() }
    }

    /** How many live entries of [kind] are on disk, not counting expired ones. */
    fun count(kind: CacheKind): Int = entries(kind, clock()).size

    fun putDraft(id: String, text: String) = put(CacheKind.Draft, "draft:$id", text.toByteArray(Charsets.UTF_8))

    fun draft(id: String): String? = get(CacheKind.Draft, "draft:$id")?.toString(Charsets.UTF_8)

    fun clearDraft(id: String) = remove(CacheKind.Draft, "draft:$id")

    /**
     * Deletes everything past its expiry and trims the visited-station cache to the newest
     * [CachePolicy.VISITED_MAX]. Call on every app start, before anything reads the cache.
     */
    fun sweep(now: Long = clock()) {
        for (kind in CacheKind.values()) {
            val files = dir(kind).listFiles() ?: continue
            for (f in files) {
                if (!f.isFile) continue
                val expireAt = if (f.name.endsWith(".tmp")) null else runCatching { expireAtOf(f) }.getOrNull()
                if (expireAt == null || now > expireAt) f.delete()
            }
            enforceLimit(kind, now)
        }
    }

    private fun enforceLimit(kind: CacheKind, now: Long) {
        val max = kind.maxEntries ?: return
        val live = entries(kind, now)
        if (live.size <= max) return
        live.sortedByDescending { it.lastModified() }.drop(max).forEach { it.delete() }
    }

    private fun entries(kind: CacheKind, now: Long): List<File> =
        dir(kind).listFiles()?.filter { f ->
            f.isFile && !f.name.endsWith(".tmp") && runCatching {
                val expireAt = expireAtOf(f)
                expireAt != null && now <= expireAt
            }.getOrDefault(false)
        }.orEmpty()

    private fun expireAtOf(file: File): Long? {
        if (file.length() < HEADER_BYTES) return null
        val header = ByteArray(HEADER_BYTES)
        RandomAccessFile(file, "r").use { raf -> raf.readFully(header) }
        return ByteBuffer.wrap(header).long
    }

    private fun writeAtomic(file: File, expireAt: Long, bytes: ByteArray) {
        val payload = ByteArray(HEADER_BYTES + bytes.size)
        ByteBuffer.wrap(payload, 0, HEADER_BYTES).putLong(expireAt)
        System.arraycopy(bytes, 0, payload, HEADER_BYTES, bytes.size)
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeBytes(payload)
        if (!tmp.renameTo(file)) {
            // Never delete the previous file first: a failed replacement keeps the last good copy.
            tmp.delete()
            throw java.io.IOException("could not replace ${file.name}")
        }
    }

    private fun sha256(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    companion object {
        private const val HEADER_BYTES = 8

        // A latitude/longitude pair with any precision, including integers ("38,-9" or "38.75, -9.17").
        private val COORDINATES = Regex("""(?<![\d.])\d{1,3}(?:\.\d+)?\s*[,;/| ]\s*-?\d{1,3}(?:\.\d+)?(?![\d.])""")
        private val POSITION_WORDS = setOf(
            "gps", "lat", "lon", "lng", "latitude", "longitude", "position", "coord", "coords", "fix",
        )

        /** Whether [key] looks like a position that must stay in RAM. */
        fun looksLikePosition(key: String): Boolean {
            if (COORDINATES.containsMatchIn(key)) return true
            return key.lowercase().split(':', '/', '=', ',', ' ', ';', '|').any { it in POSITION_WORDS }
        }
    }
}
