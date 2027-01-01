package com.ocarroeletrico.core.voltaria

import com.ocarroeletrico.core.common.EtagClient
import java.io.File
import java.io.IOException

/** Static weekly bundle on the group's own domain. Only tagged Voltaria releases are published there. */
const val VOLTARIA_BUNDLE_URL = "https://voltaria.ocarroeletrico.com/voltaria-bundle-v1.json.gz"

/** At most one conditional GET a week. */
const val VOLTARIA_REFRESH_MS = 7 * 24 * 3_600_000L

/**
 * The bundle the app reads: the APK's seed on first start, or the newer copy a weekly refresh
 * wrote. A copy with a schema the app does not know is never kept.
 */
class VoltariaStore(private val dir: File, private val seed: ByteArray) {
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

    val etag: String? get() = readMeta().etag
    val lastCheckedMs: Long get() = readMeta().lastCheckedMs

    /** The stored bundle, falling back to the seed if the stored copy is missing or unreadable. */
    fun load(): VoltariaBundle {
        val stored = if (bundleFile.isFile) runCatching { VoltariaBundleReader.read(bundleFile) }.getOrNull() else null
        if (stored != null) return stored
        if (bundleFile.isFile) bundleFile.delete()
        return VoltariaBundleReader.parseGzip(seed)
    }

    /** Writes a validated bundle atomically: a crash leaves either the old copy or the new one. */
    internal fun save(bytes: ByteArray, etag: String?, checkedAtMs: Long) {
        dir.mkdirs()
        val tmp = File(dir, bundleFile.name + ".tmp")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(bundleFile)) {
            bundleFile.delete()
            if (!tmp.renameTo(bundleFile)) throw IOException("could not replace the Voltaria bundle")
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
 * Weekly ETag refresh of the Voltaria bundle. A new release with `schema: 1` is validated and
 * swapped in atomically; a `schema: 2` (or anything else) is refused and the old copy stays.
 */
class VoltariaUpdater(
    private val store: VoltariaStore,
    private val client: EtagClient,
    private val url: String = VOLTARIA_BUNDLE_URL,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    fun refreshIfDue(nowMs: Long = clock()): RefreshResult {
        val last = store.lastCheckedMs
        if (last > 0 && nowMs >= last && nowMs - last < VOLTARIA_REFRESH_MS) return RefreshResult.Skipped
        return try {
            val reply = client.get(url, store.etag, MAX_BUNDLE_GZIP_BYTES)
            if (reply.notModified) {
                store.markChecked(store.etag, nowMs)
                RefreshResult.NotModified
            } else {
                val bytes = reply.body ?: return RefreshResult.Failed("empty body")
                val bundle = try {
                    VoltariaBundleReader.parseGzip(bytes)
                } catch (e: UnsupportedSchemaException) {
                    store.markChecked(store.etag, nowMs)
                    return RefreshResult.Refused(e.schema)
                }
                store.save(bytes, reply.etag, nowMs)
                RefreshResult.Updated(bundle)
            }
        } catch (e: IOException) {
            RefreshResult.Failed(e.message ?: "network error")
        } catch (e: IllegalArgumentException) {
            RefreshResult.Failed(e.message ?: "invalid bundle")
        }
    }
}
