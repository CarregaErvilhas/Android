package com.ocarroeletrico.core.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream

class AmpereArchiveTest {
    private fun gzip(text: String): ByteArray {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(text.toByteArray()) }
        return out.toByteArray()
    }

    private val json = """
        {"publishedAt":"2026-12-31T12:00:00Z","points":{
          "EZC-AMD-00051/1":{"s":"available","f":[{"policy":"flatRate","eur":0.2}]},
          "EZC-AMD-00051/2":{"s":"charging"},
          "EZC-AMD-00051/3":{"s":"outOfOrder"},
          "EZC-AMD-00051/4":{"s":"teleporting","f":[{"policy":"bad","eur":-1}]},
          "bad-key":{"s":"available"},
          "EZC-AMD-00051/5":{"s":"available","f":[{"policy":"flatRate","eur":"x"}]}
        }}
    """.trimIndent()

    @Test
    fun parsesGzipAndPlainStatusWithAllowList() {
        for (bytes in listOf(json.toByteArray(), gzip(json))) {
            val status = AmpereArchive.parseStatus(bytes)
            assertEquals("2026-12-31T12:00:00Z", status.publishedAt)
            assertEquals(5, status.points.size)
            val one = status.points["EZC-AMD-00051/1"]!!
            assertEquals("available", one.status)
            assertTrue(one.usable)
            assertEquals(listOf(ArchiveFee("flatRate", 0.2)), one.fees)
            assertFalse(status.points["EZC-AMD-00051/2"]!!.usable)
            assertEquals("other", status.points["EZC-AMD-00051/4"]!!.status)
            assertTrue(status.points["EZC-AMD-00051/4"]!!.fees.isEmpty())
            assertEquals(1, status.otherStatuses)
            assertFalse("bad-key" in status.points)
            assertTrue(status.points["EZC-AMD-00051/5"]!!.fees.isEmpty())
            assertTrue(status.points["EZC-AMD-00051/5"]!!.usable)
        }
    }

    @Test
    fun rejectsAMissingPointsObject() {
        try {
            AmpereArchive.parseStatus("""{"publishedAt":"2026-12-31T12:00:00Z"}""".toByteArray())
            throw AssertionError("accepted a status without points")
        } catch (expected: IllegalArgumentException) {
            // expected
        }
    }

    @Test
    fun validatesPublicationTimes() {
        assertEquals("2026-12-31T12:00:00Z", AmpereArchive.isoTime("2026-12-31T12:00:00Z"))
        assertEquals("2026-12-31T12:00:00.123+00:00", AmpereArchive.isoTime("2026-12-31T12:00:00.123+00:00"))
        assertNull(AmpereArchive.isoTime("2026-02-30T12:00:00Z"))
        assertNull(AmpereArchive.isoTime("2026-12-31T25:00:00Z"))
        assertNull(AmpereArchive.isoTime("yesterday"))
        assertNull(AmpereArchive.isoTime(null))
        val now = AmpereArchive.publishedAtMillis("2026-12-31T12:00:00Z")!!
        assertFalse(AmpereArchive.isStale("2026-12-31T12:00:00Z", now + 9 * 60_000))
        assertTrue(AmpereArchive.isStale("2026-12-31T12:00:00Z", now + 11 * 60_000))
        assertTrue(AmpereArchive.isStale(null, now))
        assertEquals(now, AmpereArchive.publishedAtMillis("2026-12-31T12:00:00Z"))
    }

    @Test
    fun liveStoreIsRamOnlyWithFifteenMinuteFreshness() {
        val status = AmpereArchive.parseStatus(json.toByteArray())
        val fetched = 1_800_000_000_000L
        var now = fetched
        val store = LiveStatusStore { now }
        store.update(status, "\"etag-1\"", fetched)
        assertTrue(store.isFresh(fetched))
        assertTrue(store.isFresh(fetched + 14 * 60_000))
        assertFalse(store.isFresh(fetched + 16 * 60_000))
        assertEquals("available", store.point("EZC-AMD-00051", "1")?.status)
        assertNull(store.point("EZC-AMD-00051", "9"))
        assertNotNull(store.ageSeconds(fetched + 60_000))
        store.clear()
        assertNull(store.status)
    }
}
