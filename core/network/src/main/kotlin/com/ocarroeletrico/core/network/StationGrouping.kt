package com.ocarroeletrico.core.network

import com.ocarroeletrico.core.common.metresBetween
import java.text.Normalizer
import java.util.Locale
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * One visual entry in the station list: either a single station or an expandable group of
 * co-located stations from the same operator with the same power profile (only formed when
 * strictly more than 2 stations match, i.e. 3+).
 */
sealed class StationListItem {
    abstract val key: String

    data class Single(val site: ChargerSite) : StationListItem() {
        override val key: String get() = "site:${site.id}"
    }

    data class Group(
        override val key: String,
        val sites: List<ChargerSite>,
        val operator: String,
        val dc: Boolean,
        val maxKw: Int,
    ) : StationListItem() {
        val lead: ChargerSite get() = sites.first()
    }
}

/** Primary power profile of a station: DC takes precedence over AC when both exist, rounded to kW. */
data class PowerProfile(val dc: Boolean, val maxKw: Int)

fun ChargerSite.powerProfile(): PowerProfile? {
    val maxDc = points.asSequence().filter { it.dc }.mapNotNull { it.kw }.filter { it > 0.0 }.maxOrNull()
    if (maxDc != null) return PowerProfile(dc = true, maxKw = maxDc.roundToInt())
    val maxAc = points.asSequence().filter { !it.dc }.mapNotNull { it.kw }.filter { it > 0.0 }.maxOrNull()
    if (maxAc != null) return PowerProfile(dc = false, maxKw = maxAc.roundToInt())
    return null
}

private val COMBINING_MARKS = Regex("\\p{Mn}+")
private val MULTI_SPACE = Regex("\\s+")

internal fun normalizeLocationToken(raw: String?): String {
    if (raw.isNullOrBlank()) return ""
    val nfd = Normalizer.normalize(raw.trim(), Normalizer.Form.NFD)
    return COMBINING_MARKS.replace(nfd, "")
        .lowercase(Locale.ROOT)
        .replace(MULTI_SPACE, " ")
        .trim()
}

private const val ADDRESS_SANITY_METRES = 250.0

/**
 * Whether [candidate] is at the same physical site as [anchor] for grouping purposes:
 * - when both have a non-blank address, matches normalized address + city within a 250 m sanity cap
 *   (so two hubs kilometres apart on the same long avenue are never merged);
 * - when either lacks an address, matches within [proximityMetres] (default 120 m).
 */
fun sameStationPlace(anchor: ChargerSite, candidate: ChargerSite, proximityMetres: Double = 120.0): Boolean {
    val distance = metresBetween(anchor.at, candidate.at)
    val anchorAddr = normalizeLocationToken(anchor.address)
    val candAddr = normalizeLocationToken(candidate.address)
    if (anchorAddr.isNotEmpty() && candAddr.isNotEmpty()) {
        val anchorCity = normalizeLocationToken(anchor.city)
        val candCity = normalizeLocationToken(candidate.city)
        return anchorAddr == candAddr && anchorCity == candCity && distance <= ADDRESS_SANITY_METRES
    }
    return distance <= proximityMetres
}

/** Whether two stations share the same normalized operator, power profile and physical site. */
fun isSameColocatedGroup(anchor: ChargerSite, candidate: ChargerSite, proximityMetres: Double = 120.0): Boolean {
    val opA = normalizeLocationToken(anchor.operator)
    val opB = normalizeLocationToken(candidate.operator)
    if (opA.isEmpty() || opA != opB) return false
    val powerA = anchor.powerProfile() ?: return false
    if (powerA != candidate.powerProfile()) return false
    return sameStationPlace(anchor, candidate, proximityMetres)
}

/**
 * Groups co-located stations from the same operator and power profile when at least [minGroupSize]
 * (default 3, i.e. > 2) match in [sites].
 *
 * - Keeps 1 or 2 matching stations as individual [StationListItem.Single] entries in their exact
 *   original positions.
 * - Places each formed [StationListItem.Group] at the position of its first (best-ranked) member,
 *   preserving the relative order of members inside the group.
 * - Stations without an operator or without a known power profile are never grouped.
 */
fun groupColocatedStations(
    sites: List<ChargerSite>,
    minGroupSize: Int = 3,
    proximityMetres: Double = 120.0,
): List<StationListItem> {
    if (sites.isEmpty()) return emptyList()
    require(minGroupSize >= 2) { "minGroupSize must be >= 2" }

    data class BucketKey(val operatorNorm: String, val power: PowerProfile)
    data class AddressKey(val bucket: BucketKey, val addressNorm: String, val cityNorm: String)
    data class GridKey(val bucket: BucketKey, val latCell: Long, val lonCell: Long)
    class Bucket(val index: Int, val key: BucketKey, val anchor: ChargerSite, val members: MutableList<ChargerSite>)

    // Spatial cell covers >= proximityMetres in both axes for all latitudes up to 60° (Portugal is 32°–42°),
    // so checking the 3x3 neighbourhood guarantees finding every anchor within proximityMetres in O(1).
    val latStep = maxOf(proximityMetres, 1.0) / 110_574.0
    val lonStep = latStep * 2.0
    fun latCellOf(lat: Double): Long = floor(lat / latStep).toLong()
    fun lonCellOf(lon: Double): Long = floor(lon / lonStep).toLong()

    val addressBuckets = HashMap<AddressKey, MutableList<Bucket>>()
    val blankAddressGrid = HashMap<GridKey, MutableList<Bucket>>()
    val allGrid = HashMap<GridKey, MutableList<Bucket>>()
    val bucketOfIndex = arrayOfNulls<Bucket>(sites.size)

    fun nearestGridMatch(
        grid: HashMap<GridKey, MutableList<Bucket>>,
        key: BucketKey,
        site: ChargerSite,
        latCell: Long,
        lonCell: Long,
    ): Bucket? {
        var best: Bucket? = null
        for (dLat in -1L..1L) {
            for (dLon in -1L..1L) {
                val list = grid[GridKey(key, latCell + dLat, lonCell + dLon)] ?: continue
                for (bucket in list) {
                    if (best != null && bucket.index >= best.index) continue
                    if (metresBetween(bucket.anchor.at, site.at) <= proximityMetres) {
                        best = bucket
                    }
                }
            }
        }
        return best
    }

    for (i in sites.indices) {
        val site = sites[i]
        val opNorm = normalizeLocationToken(site.operator)
        val power = site.powerProfile()
        if (opNorm.isEmpty() || power == null) continue
        val key = BucketKey(opNorm, power)
        val addrNorm = normalizeLocationToken(site.address)
        val cityNorm = if (addrNorm.isNotEmpty()) normalizeLocationToken(site.city) else ""
        val latCell = latCellOf(site.lat)
        val lonCell = lonCellOf(site.lon)

        val match: Bucket? = if (addrNorm.isNotEmpty()) {
            var best: Bucket? = null
            addressBuckets[AddressKey(key, addrNorm, cityNorm)]?.let { list ->
                for (bucket in list) {
                    if (metresBetween(bucket.anchor.at, site.at) <= ADDRESS_SANITY_METRES) {
                        best = bucket
                        break
                    }
                }
            }
            val blankMatch = nearestGridMatch(blankAddressGrid, key, site, latCell, lonCell)
            val currentBest = best
            if (blankMatch != null && (currentBest == null || blankMatch.index < currentBest.index)) {
                best = blankMatch
            }
            best
        } else {
            nearestGridMatch(allGrid, key, site, latCell, lonCell)
        }

        if (match != null) {
            match.members += site
            bucketOfIndex[i] = match
        } else {
            val created = Bucket(i, key, site, mutableListOf(site))
            val cellKey = GridKey(key, latCell, lonCell)
            allGrid.getOrPut(cellKey) { mutableListOf() } += created
            if (addrNorm.isNotEmpty()) {
                addressBuckets.getOrPut(AddressKey(key, addrNorm, cityNorm)) { mutableListOf() } += created
            } else {
                blankAddressGrid.getOrPut(cellKey) { mutableListOf() } += created
            }
            bucketOfIndex[i] = created
        }
    }

    val emitted = HashSet<Bucket>()
    val result = ArrayList<StationListItem>(sites.size)
    for (i in sites.indices) {
        val bucket = bucketOfIndex[i]
        if (bucket != null && bucket.members.size >= minGroupSize) {
            if (emitted.add(bucket)) {
                val stableId = bucket.members.minOf { it.id }
                result += StationListItem.Group(
                    key = "group:$stableId:${if (bucket.key.power.dc) "dc" else "ac"}:${bucket.key.power.maxKw}",
                    sites = bucket.members.toList(),
                    operator = bucket.anchor.operator!!.trim(),
                    dc = bucket.key.power.dc,
                    maxKw = bucket.key.power.maxKw,
                )
            }
        } else {
            result += StationListItem.Single(sites[i])
        }
    }
    return result
}
