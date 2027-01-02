package com.ocarroeletrico.core.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MapTest {
    @Test
    fun compassPoints() {
        val c = Centre(40.0, -8.0)
        assertEquals(listOf(0, 1, 2, 4, 6, 7), listOf(1 to 0, 1 to 1, 0 to 1, -1 to 0, 0 to -1, 1 to -1).map { (n, e) -> c.compass(40 + n / 100.0, -8 + e / 76.6) })
    }

    @Test
    fun roadsThatCrossTheMapCountAndOnlyWherePreciseEnough() {
        val map = BaseMap.parse(
            """{"places":[["Vila",-8.01,40.01,2],["Cidade",-8.02,40.0,0],["Longe",-7,40,0]],
            "roads":[[0,[-9,40,-7,40]],[2,[-8.01,40,-8.01,40.01]],[1,[-7,41,-7,42]],[2,[-8,40]]]}"""
        )
        assertEquals(3, map.roads.size)
        assertEquals(listOf("Cidade", "Vila"), map.around(40.0, -8.0, 5_000.0).towns.map { it.name })
        assertEquals(listOf(0, 0, 2, 1, 2, 2, 1), listOf(1_000.0, STREETS_M, STREETS_M + 1, 20_000.0, 5_000.0, 10_000.0, 50_000.0).map { map.around(40.0, -8.0, it).roads.size })
    }

    @Test
    fun tilesOfABlockAreAWhole15kmBlock() {
        val tiles = Streets.tiles(38.7369, -9.1427, 1_000.0)
        assertTrue(tiles.size in 1..4)
        for (t in tiles) assertTrue(t in t.block.tiles)
        assertEquals(64, tiles.first().block.tiles.toSet().size)
        // The block of the centre tile is the same 15 km cell used for quotes. (A tile near the
        // edge of the block, reached by the radius, belongs to the neighbouring block.)
        val cell = GridCell15km.of(38.7369, -9.1427)
        val centreTile = Tile(GridCell15km.tileX(-9.1427), GridCell15km.tileY(38.7369))
        assertEquals(Block(cell.x, cell.y), centreTile.block)
    }

    @Test
    fun firstZoom14TileComesAfterEverySmallerZoom() {
        assertEquals(89_478_485L, Streets.id(Tile(0, 0)))
        val ids = Streets.tiles(38.7369, -9.1427, 1_000.0).first().block.tiles.map(Streets::id).sorted()
        assertEquals(ids.first() + 63, ids.last())
    }

    @Test
    fun rectangularViewportCoversWiderAxis() {
        // Point 4.5 km east of (40.0, -8.0): outside a 3 km square, inside a 6 km x 3 km rectangle.
        val eastLon = -8.0 + 4_500.0 / (com.ocarroeletrico.core.common.METRES_PER_DEGREE * kotlin.math.cos(Math.toRadians(40.0)))
        val map = BaseMap.parse(
            """{"places":[["Este",$eastLon,40.0,1]],"roads":[[0,[$eastLon,39.99,$eastLon,40.01]]]}"""
        )
        assertEquals(emptyList<String>(), map.around(40.0, -8.0, 3_000.0).towns.map { it.name })
        val wide = map.around(40.0, -8.0, halfHeightMetres = 3_000.0, halfWidthMetres = 6_000.0, detailMetres = 3_000.0)
        assertEquals(listOf("Este"), wide.towns.map { it.name })
        assertEquals(1, wide.roads.size)

        val squareTiles = Streets.tiles(40.0, -8.0, 3_000.0)
        val rectTiles = Streets.tiles(40.0, -8.0, halfHeightMetres = 3_000.0, halfWidthMetres = 6_000.0)
        assertTrue(rectTiles.size > squareTiles.size)
        assertTrue(rectTiles.containsAll(squareTiles))
    }
}
