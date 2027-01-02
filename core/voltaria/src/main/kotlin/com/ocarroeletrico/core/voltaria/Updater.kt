package com.ocarroeletrico.core.voltaria

import com.ocarroeletrico.core.common.EtagClient
import java.io.File
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** Static weekly bundles on the group's own domain, one per app (each app has its own selection). */
const val VOLTARIA_BUNDLE_BASE_URL = "https://voltaria.ocarroeletrico.com"

fun voltariaBundleUrl(app: String): String = "$VOLTARIA_BUNDLE_BASE_URL/$app/voltaria-bundle-v1.json.gz"

/** At most one conditional GET a week (a failed attempt counts too, so an offline app does not retry on every open). */
const val VOLTARIA_REFRESH_MS = 7 * 24 * 3_600_000L

/**
 * The bundle the app reads: the APK's seed on first start, or the newer copy a weekly refresh
 * wrote. A copy with a schema the app does not know, an incomplete copy, or one built for another
 * app is never kept.
 */
class VoltariaStore(
    private val dir: File,
    private val seed: ByteArray,
    private val expectedApp: String? = null,
) {
    private val bundleFile = File(dir, "voltaria-bundle-v1.json.gz")
    private val metaFile = File(dir, "voltaria-bundle.meta")

    private data class Meta(val etag: String?, val lastCheckedMs: Long)

    private fun readMeta(): Meta {
        val lines = runCatching { metaFile.readLines() }.getOrDefault(emptyList())
        return Meta(lines.getOrNull(0)?.takeIf { it.isNotEmpty() && it != "-" }, lines.getOrNull(1)?.toLongOrNull() ?: 0L)
    }

    private fun writeMeta(meta: Meta) {
        dir.mkdirs()
        metaFile.writeText((meta.etag ?: "-") + "\n" + meta.lastCheckedMs + "\n")
    }

    val etag: String? get() = if (bundleFile.isFile) readMeta().etag else null
    val lastCheckedMs: Long get() = readMeta().lastCheckedMs

    /**
     * The stored bundle, falling back to the seed if the stored copy is missing, unreadable or for
     * another app. When the stored copy is gone, its ETag and check time are cleared too: the next
     * refresh must be unconditional, or a 304 would keep the seed forever.
     */
    fun load(): VoltariaBundle {
        val hadFile = bundleFile.isFile
        val stored = if (hadFile) runCatching { VoltariaBundleReader.read(bundleFile, expectedApp) }.getOrNull() else null
        if (stored != null) return stored
        if (hadFile) {
            bundleFile.delete()
            runCatching { writeMeta(Meta(null, 0L)) }
        } else {
            val meta = readMeta()
            if (meta.etag != null) runCatching { writeMeta(Meta(null, meta.lastCheckedMs)) }
        }
        return VoltariaBundleReader.parseGzip(seed, expectedApp)
    }

    /**
     * Writes a validated bundle atomically. The previous copy is only replaced once the new one is
     * fully written; if the move fails, the previous copy stays and the temporary file is removed.
     */
    internal fun save(bytes: ByteArray, etag: String?, checkedAtMs: Long) {
        dir.mkdirs()
        val tmp = File(dir, bundleFile.name + ".tmp")
        tmp.writeBytes(bytes)
        try {
            try {
                Files.move(tmp.toPath(), bundleFile.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(tmp.toPath(), bundleFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } catch (e: IOException) {
            tmp.delete()
            throw e
        }
        writeMeta(Meta(etag, checkedAtMs))
    }

    internal fun markChecked(etag: String?, checkedAtMs: Long) = writeMeta(Meta(etag, checkedAtMs))
}

sealed class RefreshResult {
    /** Less than a week since the last try. */
    object Skipped : RefreshResult()
    /** 304 Not Modified: the stored copy (or seed) stays. */
    object NotModified : RefreshResult()
    data class Updated(val bundle: VoltariaBundle) : RefreshResult()
    /** The server offered a newer schema: ignored in safety, the old bundle stays. */
    data class Refused(val schema: Int) : RefreshResult()
    data class Failed(val reason: String) : RefreshResult()
}

/**
 * Weekly ETag refresh of the app's Voltaria bundle. A new release with `schema: 1` for this app is
 * validated and swapped in atomically; a `schema: 2`, an incomplete bundle or one built for
 * another app is refused and the old copy stays. Any attempt, failed or not, counts as the week's
 * try, so opening the app offline does not hammer the server.
 */
class VoltariaUpdater(
    private val store: VoltariaStore,
    private val client: EtagClient,
    private val app: String,
    private val url: String = voltariaBundleUrl(app),
    private val clock: () -> Long = System::currentTimeMillis,
) {
    fun refreshIfDue(nowMs: Long = clock()): RefreshResult {
        val last = store.lastCheckedMs
        if (last > 0 && nowMs >= last && nowMs - last < VOLTARIA_REFRESH_MS) return RefreshResult.Skipped
        fun recordAttempt() = runCatching { store.markChecked(store.etag, nowMs) }
        return try {
            val reply = client.get(url, store.etag, MAX_BUNDLE_GZIP_BYTES)
            if (reply.notModified) {
                recordAttempt()
                RefreshResult.NotModified
            } else {
                val bytes = reply.body ?: run {
                    recordAttempt()
                    return RefreshResult.Failed("empty body")
                }
                val bundle = try {
                    VoltariaBundleReader.parseGzip(bytes, app)
                } catch (e: UnsupportedSchemaException) {
                    recordAttempt()
                    return RefreshResult.Refused(e.schema)
                }
                val currentDate = runCatching { store.load().source.date }.getOrDefault("")
                if (isIsoDate(currentDate) && isIsoDate(bundle.source.date) && bundle.source.date < currentDate) {
                    recordAttempt()
                    return RefreshResult.Failed("older bundle (${bundle.source.date} < $currentDate)")
                }
                store.save(bytes, reply.etag, nowMs)
                RefreshResult.Updated(bundle)
            }
        } catch (e: IOException) {
            recordAttempt()
            RefreshResult.Failed(e.message ?: "network error")
        } catch (e: IllegalArgumentException) {
            recordAttempt()
            RefreshResult.Failed(e.message ?: "invalid bundle")
        }
    }

    private fun isIsoDate(s: String): Boolean = s.length == 10 && s[4] == '-' && s[7] == '-'
}
