package com.ocarroeletrico.core.common

import java.io.File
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

enum class CacheKind(val folder: String, val ttlMs: Long, val maxEntries: Int?) {
    Live("live", CachePolicy.LIVE_MS, null),
    Quote("quotes", CachePolicy.QUOTE_MS, null),
    Visited("visited", CachePolicy.VISITED_MS, CachePolicy.VISITED_MAX),
    Tile("tiles", CachePolicy.TILE_MS, null),
    Draft("drafts", CachePolicy.DRAFT_MS, null),
}

/**
 * Disk cache with expiry. Keys are hashed before they become file names, so a key can never
 * escape the cache folder and the folder itself does not spell out what was looked at.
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
        val file = fileFor(kind, key)
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeBytes(bytes)
        val now = clock()
        if (!tmp.renameTo(file)) {
            file.delete()
            tmp.renameTo(file)
        }
        file.setLastModified(now)
        enforceLimit(kind, now)
    }

    /** The stored bytes, or null when missing or past its TTL. A hit counts as a use (LRU). */
    fun get(kind: CacheKind, key: String): ByteArray? {
        val file = fileFor(kind, key)
        if (!file.isFile) return null
        val now = clock()
        if (expired(file, kind.ttlMs, now)) {
            file.delete()
            return null
        }
        file.setLastModified(now)
        return file.readBytes()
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
     * Deletes everything past its TTL and trims the visited-station cache to the newest
     * [CachePolicy.VISITED_MAX]. Call on every app start, before anything reads the cache.
     */
    fun sweep(now: Long = clock()) {
        for (kind in CacheKind.values()) {
            val files = dir(kind).listFiles() ?: continue
            for (f in files) {
                if (!f.isFile) continue
                if (f.name.endsWith(".tmp") || expired(f, kind.ttlMs, now)) f.delete()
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
        dir(kind).listFiles()?.filter { it.isFile && !it.name.endsWith(".tmp") && !expired(it, kind.ttlMs, now) }.orEmpty()

    private fun expired(file: File, ttlMs: Long, now: Long) = now - file.lastModified() > ttlMs

    private fun sha256(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    companion object {
        private val COORDINATES = Regex("""-?\d{1,3}\.\d{3,}\s*[,;/ ]\s*-?\d{1,3}\.\d{3,}""")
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
