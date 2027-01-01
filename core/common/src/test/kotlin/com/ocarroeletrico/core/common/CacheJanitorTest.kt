package com.ocarroeletrico.core.common

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.nio.file.Files

class CacheJanitorTest {
    private val root: File = Files.createTempDirectory("cache-janitor").toFile()
    private var now = 1_700_000_000_000L
    private val cache = CacheJanitor(root) { now }

    private fun advance(ms: Long) { now += ms }

    @Test
    fun liveStatusAndQuotesExpireAfter15Minutes() {
        cache.put(CacheKind.Live, "status:PT", byteArrayOf(1, 2, 3))
        cache.put(CacheKind.Quote, "quote:cell:123", "{\"ok\":true}".toByteArray())
        advance(14 * 60_000L)
        assertArrayEquals(byteArrayOf(1, 2, 3), cache.get(CacheKind.Live, "status:PT"))
        assertNotNull(cache.get(CacheKind.Quote, "quote:cell:123"))
        advance(2 * 60_000L)
        assertNull(cache.get(CacheKind.Live, "status:PT"))
        assertNull(cache.get(CacheKind.Quote, "quote:cell:123"))
    }

    @Test
    fun visitedStationsAreLruCappedAt20AndPurgedAfter24Hours() {
        for (i in 1..25) {
            advance(1_000)
            cache.put(CacheKind.Visited, "site:SITE-$i", "detail-$i".toByteArray())
        }
        assertEquals(20, cache.count(CacheKind.Visited))
        // The 5 oldest fell out.
        assertNull(cache.get(CacheKind.Visited, "site:SITE-1"))
        assertNull(cache.get(CacheKind.Visited, "site:SITE-5"))
        assertNotNull(cache.get(CacheKind.Visited, "site:SITE-6"))
        assertNotNull(cache.get(CacheKind.Visited, "site:SITE-25"))

        // A hit refreshes the entry: SITE-6 is now the newest, SITE-7 the oldest.
        advance(1_000)
        assertNotNull(cache.get(CacheKind.Visited, "site:SITE-6"))
        advance(1_000)
        cache.put(CacheKind.Visited, "site:SITE-26", "detail-26".toByteArray())
        assertNotNull(cache.get(CacheKind.Visited, "site:SITE-6"))
        assertNull(cache.get(CacheKind.Visited, "site:SITE-7"))

        // 24 h after the last write, sweep deletes what expired.
        advance(CachePolicy.VISITED_MS + 1_000)
        cache.sweep()
        assertEquals(0, cache.count(CacheKind.Visited))
        assertEquals(0, root.resolve(CacheKind.Visited.folder).listFiles()!!.size)
    }

    @Test
    fun tileBlocksArePurgedAfter14DaysWithoutUse() {
        cache.put(CacheKind.Tile, "tile:11:1000:700", byteArrayOf(9))
        advance(13 * 24 * 3_600_000L)
        // A read counts as a use: the 14-day inactivity clock starts again.
        assertNotNull(cache.get(CacheKind.Tile, "tile:11:1000:700"))
        advance(2 * 24 * 3_600_000L)
        assertNotNull(cache.get(CacheKind.Tile, "tile:11:1000:700"))
        // 14 days without any use: gone at the next sweep.
        advance(CachePolicy.TILE_MS + 1_000)
        cache.sweep()
        assertEquals(0, cache.count(CacheKind.Tile))
    }

    @Test
    fun liveStatusExpiryDoesNotSlideWithReads() {
        cache.put(CacheKind.Live, "status:PT", byteArrayOf(1))
        advance(14 * 60_000L)
        assertNotNull(cache.get(CacheKind.Live, "status:PT"))
        // Read again at 14 min, still gone at 16 min: the TTL is fixed at write time.
        advance(2 * 60_000L)
        assertNull(cache.get(CacheKind.Live, "status:PT"))
    }

    @Test
    fun draftsAreDeletedAfter48Hours() {
        cache.putDraft("answer:EZC-AMD-00051", "A tomada está junto à porta")
        advance(47 * 3_600_000L)
        assertEquals("A tomada está junto à porta", cache.draft("answer:EZC-AMD-00051"))
        advance(2 * 3_600_000L)
        assertNull(cache.draft("answer:EZC-AMD-00051"))
        cache.sweep()
        assertEquals(0, root.resolve(CacheKind.Draft.folder).listFiles()!!.size)
    }

    @Test
    fun positionIsNeverWrittenToDisk() {
        for (key in listOf("gps:38.757,-9.175", "lat:38.757", "lon", "position", "38.757, -9.175", "coords/38.757/-9.175", "38.75,-9.17", "38,-9", "38.7, -9.1")) {
            try {
                cache.put(CacheKind.Live, key, byteArrayOf(1))
                fail("position key accepted: $key")
            } catch (expected: IllegalArgumentException) {
                // expected
            }
        }
        assertFalse(CacheJanitor.looksLikePosition("site:GLP-MOBI-LSB-00105"))
        assertFalse(CacheJanitor.looksLikePosition("tile:11:1000:700"))
        assertFalse(CacheJanitor.looksLikePosition("status:PT"))
        assertFalse(CacheJanitor.looksLikePosition("quote:123,456"))
        assertFalse(CacheJanitor.looksLikePosition("live:12/34"))
        assertTrue(CacheJanitor.looksLikePosition("38.757183,-9.175313"))
        assertTrue(CacheJanitor.looksLikePosition("38.75:-9.17"))
        assertTrue(CacheJanitor.looksLikePosition("38.75_-9.17"))
        assertTrue(CacheJanitor.looksLikePosition("lat38.75"))
        assertTrue(CacheJanitor.looksLikePosition("lat=38.757"))
        assertTrue(CacheJanitor.looksLikePosition("gps:foo"))
    }

    @Test
    fun sweepRemovesExpiredFilesFromEveryFolder() {
        cache.put(CacheKind.Live, "status:PT", byteArrayOf(1))
        cache.put(CacheKind.Quote, "quote:a", byteArrayOf(2))
        cache.put(CacheKind.Tile, "tile:1", byteArrayOf(3))
        advance(3 * 24 * 3_600_000L)
        cache.sweep()
        // Live and quote are gone; the tile still has 11 of its 14 days left.
        assertEquals(0, root.resolve(CacheKind.Live.folder).listFiles()!!.size)
        assertEquals(0, root.resolve(CacheKind.Quote.folder).listFiles()!!.size)
        assertEquals(1, cache.count(CacheKind.Tile))
        advance(CachePolicy.TILE_MS)
        cache.sweep()
        for (kind in CacheKind.values()) assertEquals(0, root.resolve(kind.folder).listFiles()!!.size)
    }
}
