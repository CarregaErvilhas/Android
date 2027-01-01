package com.ocarroeletrico.core.network

/** Postos PT's per-site usage files on R2 proximacentauri: 256 gzip shards rebuilt hourly from the AmpereArchive. */
const val SITES_USAGE_URL = "https://proximacentauri.ocarroeletrico.com/data/sites/"

/**
 * A site's usage file is the FNV-1a 32 hash of its NAP id, mod 256, as two lowercase hex digits
 * (the same `shardOf` as Postos PT's `uso.js` and `site_history.shard_of`).
 */
object Shards {
    const val COUNT = 256

    fun fnv1a32(id: String): Int {
        var hash = -0x7ee3623b // 0x811c9dc5 as a signed Int
        for (byte in id.toByteArray(Charsets.UTF_8)) {
            hash = hash xor (byte.toInt() and 0xff)
            hash *= 0x01000193
        }
        return hash
    }

    /** Two hex digits, 00..ff. */
    fun shardOf(id: String): String = "%02x".format(fnv1a32(id) and 0xff)

    fun url(id: String): String = SITES_USAGE_URL + shardOf(id) + ".json.gz"
}
