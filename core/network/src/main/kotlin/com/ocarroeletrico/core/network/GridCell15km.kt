package com.ocarroeletrico.core.network

import kotlin.math.PI
import kotlin.math.asinh
import kotlin.math.floor
import kotlin.math.tan

/** The zoom whose tiles the streets use, and the block zoom that groups them ~15 km wide. */
const val GRID_ZOOM = 14
const val GRID_BLOCK_ZOOM = 11

/** 8 x 8 tiles of ~2 km: about 15 km on a side, the same blocks `Streets.kt` asks the map server for. */
const val GRID_PER_BLOCK = 1 shl (GRID_ZOOM - GRID_BLOCK_ZOOM)

/** `POST /api/v1/quote` accepts at most 25 site ids per call. */
const val MAX_QUOTE_BATCH = 25

/**
 * A fixed ~15 x 15 km cell of a grid aligned with the map's street blocks. To price the stations
 * around a person, the app sends the canonical batch of `site_ids` for the cell they are in,
 * sorted by id: the server learns a cell, never a point, and never which station is nearest.
 * Sorting by distance happens on the phone.
 */
data class GridCell15km(val x: Int, val y: Int) {
    /** The 64 tiles (~2 km each) of the cell. */
    fun tiles(): List<Tile> = List(GRID_PER_BLOCK * GRID_PER_BLOCK) {
        Tile(x * GRID_PER_BLOCK + it % GRID_PER_BLOCK, y * GRID_PER_BLOCK + it / GRID_PER_BLOCK)
    }

    fun contains(lat: Double, lon: Double): Boolean =
        lat in -85.0..85.0 && lon in -180.0..180.0 && of(lat, lon) == this

    /** The cell and its eight neighbours, in a fixed order. */
    fun withNeighbours(): List<GridCell15km> = buildList {
        for (dy in -1..1) for (dx in -1..1) add(GridCell15km(x + dx, y + dy))
    }

    companion object {
        fun tileX(lon: Double): Int = floor((lon + 180) / 360 * (1 shl GRID_ZOOM)).toInt()
        fun tileY(lat: Double): Int = floor((1 - asinh(tan(Math.toRadians(lat))) / PI) / 2 * (1 shl GRID_ZOOM)).toInt()

        fun of(lat: Double, lon: Double): GridCell15km {
            require(lat in -85.0..85.0 && lon in -180.0..180.0) { "coordinates out of range" }
            return GridCell15km(Math.floorDiv(tileX(lon), GRID_PER_BLOCK), Math.floorDiv(tileY(lat), GRID_PER_BLOCK))
        }

        fun of(point: com.ocarroeletrico.core.common.Point): GridCell15km = of(point.lat, point.lon)

        /**
         * All canonical batches for a cell: every distinct site in it, sorted by id (never by
         * distance), chunked into groups of [max] (25, the API limit). In dense cells, quoting
         * every chunk covers every station without revealing which one is nearest.
         */
        fun batches(sites: List<ChargerSite>, cell: GridCell15km, max: Int = MAX_QUOTE_BATCH): List<List<String>> {
            require(max in 1..MAX_QUOTE_BATCH) { "batch size must be 1..$MAX_QUOTE_BATCH" }
            return sites.asSequence()
                .filter { cell.contains(it.lat, it.lon) }
                .map { it.id }
                .distinct()
                .sorted()
                .chunked(max)
                .toList()
        }

        /** All canonical batches for the cell the point falls in. */
        fun batchesFor(sites: List<ChargerSite>, lat: Double, lon: Double, max: Int = MAX_QUOTE_BATCH): List<List<String>> =
            batches(sites, of(lat, lon), max)

        /** First canonical batch for a cell (capped at [max]). */
        fun batch(sites: List<ChargerSite>, cell: GridCell15km, max: Int = MAX_QUOTE_BATCH): List<String> =
            batches(sites, cell, max).firstOrNull().orEmpty()

        /** First canonical batch of the cell the point falls in. */
        fun batchFor(sites: List<ChargerSite>, lat: Double, lon: Double, max: Int = MAX_QUOTE_BATCH): List<String> =
            batch(sites, of(lat, lon), max)
    }
}
