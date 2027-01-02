package com.ocarroeletrico.app

import android.content.Context
import com.ocarroeletrico.core.network.BASE_MAP_URL
import com.ocarroeletrico.core.network.BaseMap
import com.ocarroeletrico.core.network.Block
import com.ocarroeletrico.core.network.STREETS_URL
import com.ocarroeletrico.core.network.Streets
import com.ocarroeletrico.core.network.Tile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Result of loading PMTiles street blocks for the active viewport. */
data class AroundStreets(val streets: List<Streets>, val missing: Boolean)

/**
 * Privacy-preserving street and basemap store:
 * - Fetches `basemap.json` once for the whole country (14-day TTL).
 * - Fetches PMTiles streets strictly as whole ~15 km [Block]s from [STREETS_URL] (14-day TTL),
 *   never requesting individual ~2 km tiles or sending coordinates.
 * - Sweeps files older than 14 days on app open via [sweepExpired].
 */
class StreetMapStore(context: Context) {
    private val dir = File(context.cacheDir, "streets")
    private val lock = Mutex()

    @Volatile
    private var cachedBaseMap: BaseMap? = null
    @Volatile
    private var pmtilesName: String? = null

    private var tiles = emptyMap<Tile, Streets>()
    private var detailed = true

    /** Removes cached basemap and street blocks older than 14 days (called on app startup). */
    fun sweepExpired(nowMs: Long = System.currentTimeMillis()) {
        val children = dir.listFiles() ?: return
        for (file in children) {
            val age = nowMs - file.lastModified()
            if (age < 0L || age > MAX_AGE_MS || file.name.endsWith(".tmp")) {
                file.delete()
            }
        }
    }

    /** Country-wide main roads and town labels; cached on disk for 14 days. */
    suspend fun baseMap(): BaseMap? {
        cachedBaseMap?.let { return it }
        return lock.withLock {
            cachedBaseMap?.let { return it }
            withContext(Dispatchers.IO) {
                val file = File(dir, "basemap.json")
                val cached = runCatching {
                    if (file.isFile && isFresh(file)) BaseMap.parse(file.readText(Charsets.UTF_8)) else null
                }.getOrNull()
                if (cached != null) {
                    cachedBaseMap = cached
                    return@withContext cached
                }
                val fresh = runCatching {
                    val bytes = fetchBytes(BASE_MAP_URL, maxBytes = MAX_BASEMAP_BYTES)
                    val parsed = BaseMap.parse(String(bytes, Charsets.UTF_8))
                    // Best-effort disk persistence: full storage must not discard validated map data.
                    try { writeAtomic(file, bytes) } catch (_: Exception) { /* ignore cache write failure */ }
                    parsed
                }.getOrNull()
                if (fresh != null) {
                    cachedBaseMap = fresh
                    return@withContext fresh
                }
                // Offline fallback to an older local copy if still readable.
                runCatching {
                    if (file.isFile) BaseMap.parse(file.readText(Charsets.UTF_8)) else null
                }.getOrNull()?.also { cachedBaseMap = it }
            }
        }
    }

    /** Loads the requested [wanted] tiles by downloading only whole 15 km blocks. */
    suspend fun around(wanted: Set<Tile>, small: Boolean): AroundStreets = lock.withLock {
        if (wanted.isEmpty()) return@withLock AroundStreets(emptyList(), missing = false)
        withContext(Dispatchers.IO) {
            var missing = false
            if (small != detailed) tiles = emptyMap()
            detailed = small
            val now = tiles.filterKeys { it in wanted }.toMutableMap()
            val byBlock = (wanted - now.keys).groupBy { it.block }
            for ((block, blockTiles) in byBlock) {
                ensureActive()
                try {
                    val unpacked = loadBlock(block)
                    for (t in blockTiles) {
                        val raw = unpacked[t]
                        now[t] = if (raw != null) parseTile(t, raw, small) else Streets(emptyList(), emptyList())
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    missing = true
                }
            }
            tiles = now
            AroundStreets(now.values.toList(), missing)
        }
    }

    private fun parseTile(tile: Tile, bytes: ByteArray, small: Boolean): Streets = try {
        Streets.parse(tile, bytes, small)
    } catch (e: Exception) {
        blockFile(tile.block).delete()
        throw e
    }

    private fun blockFile(block: Block) = File(dir, "${block.x}-${block.y}")

    private fun isFresh(file: File): Boolean {
        val age = System.currentTimeMillis() - file.lastModified()
        return age in 0 until MAX_AGE_MS
    }

    private fun loadBlock(block: Block): Map<Tile, ByteArray> {
        val file = blockFile(block)
        val old = runCatching { if (file.isFile) Streets.unpack(file.readBytes()) else null }.getOrNull()
        if (old != null && isFresh(file)) return old
        return try {
            val name = resolvePmtilesName()
            val bytes = Streets.download(block) { from, length ->
                fetchBytes("$STREETS_URL/$name", rangeFrom = from, rangeLength = length, maxBytes = MAX_BLOCK_BYTES)
            }
            val unpacked = Streets.unpack(bytes)
            // Persist only after validating, and keep returning the unpacked block if cache write fails.
            try { writeAtomic(file, bytes) } catch (_: Exception) { /* ignore cache write failure */ }
            unpacked
        } catch (e: Exception) {
            old ?: throw e
        }
    }

    private fun resolvePmtilesName(): String {
        pmtilesName?.let { return it }
        val manifest = String(fetchBytes("$STREETS_URL/current.json", maxBytes = 64 * 1024), Charsets.UTF_8)
        val obj = Json.parseToJsonElement(manifest) as? JsonObject ?: throw IOException("Invalid current.json")
        val name = (obj["pmtiles"] as? JsonPrimitive)?.contentOrNull ?: throw IOException("Missing pmtiles field")
        if (!PMTILES_NAME.matches(name)) throw IOException("Invalid pmtiles name")
        pmtilesName = name
        return name
    }

    private fun writeAtomic(target: File, bytes: ByteArray) {
        dir.mkdirs()
        val tmp = File(dir, "${target.name}.${System.nanoTime()}.tmp")
        try {
            tmp.writeBytes(bytes)
            if (!tmp.renameTo(target)) {
                target.writeBytes(bytes)
                tmp.delete()
            }
        } catch (e: Exception) {
            tmp.delete()
            throw e
        }
    }

    private fun fetchBytes(
        url: String,
        rangeFrom: Long = 0L,
        rangeLength: Int = 0,
        maxBytes: Int,
    ): ByteArray {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 15_000
            conn.readTimeout = 30_000
            conn.instanceFollowRedirects = false
            conn.setRequestProperty("User-Agent", "OCarroEletrico-Android/${BuildConfig.VERSION_NAME}")
            if (rangeLength > 0) {
                conn.setRequestProperty("Range", "bytes=$rangeFrom-${rangeFrom + rangeLength - 1}")
            }
            val code = conn.responseCode
            val expected = if (rangeLength > 0) HttpURLConnection.HTTP_PARTIAL else HttpURLConnection.HTTP_OK
            if (code != expected) throw IOException("HTTP $code")
            conn.inputStream.use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                var total = 0
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    total += n
                    if (total > maxBytes) throw IOException("Response exceeded $maxBytes bytes")
                    out.write(buf, 0, n)
                }
                return out.toByteArray()
            }
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        private const val MAX_AGE_MS = 14L * 86_400_000L
        private const val MAX_BASEMAP_BYTES = 4 shl 20
        private const val MAX_BLOCK_BYTES = 8 shl 20
        private val PMTILES_NAME = Regex("^[A-Za-z0-9._-]+\\.pmtiles$")
    }
}
