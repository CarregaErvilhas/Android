package com.ocarroeletrico.core.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShardsAndGridTest {
    private fun site(id: String, lat: Double, lon: Double) =
        ChargerSite(id, id, lat, lon, "CONT", "Lisboa", null, null, null, null, emptyList(), emptyList())

    @Test
    fun shardHashMatchesPostosPt() {
        assertEquals("fa", Shards.shardOf("GLP-GDM-00060"))
        assertEquals("07", Shards.shardOf("EZC-AMD-00051"))
        assertEquals("5d", Shards.shardOf("MOBI-AMD-00001"))
        assertEquals("29", Shards.shardOf("á"))
        assertEquals("https://proximacentauri.ocarroeletrico.com/data/sites/07.json.gz", Shards.url("EZC-AMD-00051"))
    }

    @Test
    fun cellIsAbout15kmAndAlignedWithStreetBlocks() {
        val a = GridCell15km.of(38.7369, -9.1427)
        val b = GridCell15km.of(38.74, -9.15)
        assertEquals(a, b)
        val tiles = a.tiles()
        assertEquals(64, tiles.size)
        assertEquals(64, tiles.toSet().size)
        assertTrue(tiles.all { it.block == Block(a.x, a.y) })
        val far = GridCell15km.of(41.1579, -8.6291)
        assertFalse(a == far)
        assertTrue(a.withNeighbours().size == 9 && a in a.withNeighbours())
    }

    @Test
    fun batchIsCanonicalSortedByIdNeverByDistance() {
        val lisbon = GridCell15km.of(38.7369, -9.1427)
        val sites = listOf(
            site("ZZZ-1", 38.737, -9.143), // nearest
            site("AAA-9", 38.81, -9.30), // in the same cell (971,784), far
            site("MMM-5", 38.75, -9.20),
            site("PORTO-1", 41.1579, -8.6291),
        )
        val batch = GridCell15km.batch(sites, lisbon)
        assertEquals(listOf("AAA-9", "MMM-5", "ZZZ-1"), batch)
        // Same input, same batch; shuffling the input changes nothing.
        assertEquals(batch, GridCell15km.batch(sites.reversed(), lisbon))
        assertFalse("PORTO-1" in batch)
        assertEquals(batch, GridCell15km.batchFor(sites, 38.7369, -9.1427))
    }

    @Test
    fun batchNeverExceedsTheApiLimitOf25() {
        val lisbon = GridCell15km.of(38.7369, -9.1427)
        val many = (1..60).map { site("SITE-%03d".format(it), 38.75, -9.15) }
        val batch = GridCell15km.batch(many, lisbon)
        assertEquals(25, batch.size)
        assertEquals(batch.sorted(), batch)
        assertEquals("SITE-001", batch.first())
        try {
            GridCell15km.batch(many, lisbon, 26)
            throw AssertionError("accepted more than 25")
        } catch (expected: IllegalArgumentException) {
            // expected
        }
    }

    @Test
    fun batchesChunkDenseCellAndDeduplicateIds() {
        val lisbon = GridCell15km.of(38.7369, -9.1427)
        val duplicated = (1..60).map { site("SITE-%03d".format(it), 38.75, -9.15) } +
            listOf(site("SITE-001", 38.75, -9.15), site("SITE-060", 38.75, -9.15))
        val chunks = GridCell15km.batches(duplicated.reversed(), lisbon)
        assertEquals(3, chunks.size)
        assertEquals(listOf(25, 25, 10), chunks.map { it.size })
        assertEquals((1..60).map { "SITE-%03d".format(it) }, chunks.flatten())
    }
}
