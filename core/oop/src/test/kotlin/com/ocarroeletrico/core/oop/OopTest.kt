package com.ocarroeletrico.core.oop

import com.ocarroeletrico.core.common.CacheJanitor
import com.ocarroeletrico.core.common.CacheKind
import com.ocarroeletrico.core.common.HttpReply
import com.ocarroeletrico.core.common.HttpTransport
import com.ocarroeletrico.core.common.Point
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files

class OopTest {
    private class FakeTransport : HttpTransport {
        val calls = mutableListOf<String>()
        var station = 0
        override fun get(url: String, headers: Map<String, String>, maxBytes: Int): HttpReply {
            calls += "GET $url"
            return when {
                url.endsWith("/api/v1/stations/EZC-AMD-00051") -> { station++; HttpReply(200, STATION.toByteArray()) }
                url.contains("/comments") -> HttpReply(200, COMMENTS.toByteArray())
                url.endsWith("/api/v1/missions") -> HttpReply(200, MISSIONS.toByteArray())
                url.endsWith("/api/v1/stations/GONE") -> HttpReply(404, """{"error":"not_found"}""".toByteArray())
                url.endsWith("/api/v1/stations/OSM-n123") -> HttpReply(200, """{"id":"OSM-n123","name":"A confirmar","lifecycle":"unconfirmed"}""".toByteArray())
                url.endsWith("/api/v1/stations/OSM-w123") -> HttpReply(200, """{"id":"OSM-w123","name":"Em obras","lifecycle":"construction"}""".toByteArray())
                else -> HttpReply(404, "{}".toByteArray())
            }
        }
        override fun post(url: String, body: ByteArray, contentType: String, headers: Map<String, String>, maxBytes: Int): HttpReply {
            calls += "POST $url ${headers["Authorization"]}"
            return HttpReply(200, """{"id":"c3"}""".toByteArray())
        }
        companion object {
            val STATION = """{"id":"EZC-AMD-00051","name":"Amadora Centro","operator":{"name":"EZCharge"},"address":"Rua A","municipality":"Amadora","region":"Lisboa","status":"active"}"""
            val COMMENTS = """{"station":"EZC-AMD-00051","count":2,"url":"u","results":[{"id":"c2","author":"Ana","text":"A tomada 1 está livre","created_at":"2026-12-30T10:00:00Z","socket":{"id":"1"}},{"id":"c1","text":"Junto à porta"}]}"""
            val MISSIONS = """{"v":1,"places":[{"id":"EZC-AMD-00051","lat":38.72,"lon":-9.14,"name":{"pt":"Amadora","en":"Amadora"},"photo":true,"maybe":false,"asks":[]}]}"""
        }
    }

    @Test
    fun stationDetailIsFetchedOnlyWhenOpenedAndKeptInVisitedCache() {
        val dir: File = Files.createTempDirectory("oop-cache").toFile()
        val cache = CacheJanitor(dir)
        val transport = FakeTransport()
        val client = OopClient(transport, cache, "https://oop.test")
        // Nothing is fetched until a station is opened.
        assertTrue(transport.calls.isEmpty())

        val detail = client.openStation("EZC-AMD-00051")
        assertEquals("Amadora Centro", detail.name)
        assertEquals("EZCharge", detail.operator)
        assertFalse(detail.unconfirmed)
        assertFalse(detail.construction)
        assertEquals(1, transport.calls.size)
        assertEquals(1, cache.count(CacheKind.Visited))

        // Opening it again within 24 h comes from the cache: no second request.
        val again = client.openStation("EZC-AMD-00051")
        assertEquals("Amadora Centro", again.name)
        assertEquals(1, transport.calls.size)

        // A 404 is reported, not cached.
        try {
            client.openStation("GONE")
            throw AssertionError("expected 404")
        } catch (e: OopException.Http) {
            assertEquals(404, e.status)
        }
    }

    @Test
    fun unconfirmedAndConstructionPlacesAreFlagged() {
        val client = OopClient(FakeTransport(), null, "https://oop.test")
        val osmn = client.openStation("OSM-n123")
        assertTrue(osmn.unconfirmed)
        val osmw = client.openStation("OSM-w123")
        assertTrue(osmw.construction)
    }

    @Test
    fun commentsParseNewestFirstWithSockets() {
        val transport = FakeTransport()
        val client = OopClient(transport, null, "https://oop.test")
        val page = client.comments("EZC-AMD-00051")
        assertEquals(2, page.count)
        assertEquals(listOf("c2", "c1"), page.comments.map { it.id })
        assertEquals("1", page.comments[0].socketId)
        assertEquals("Ana", page.comments[0].author)
        assertNull(page.comments[1].author)
        assertEquals("GET https://oop.test/api/v1/stations/EZC-AMD-00051/comments?limit=20", transport.calls.last())
    }

    @Test
    fun missionsAndAnswersFollowOopRules() {
        val transport = FakeTransport()
        val client = OopClient(transport, null, "https://oop.test")
        val places = client.missions()
        assertEquals(1, places.size)
        assertEquals("EZC-AMD-00051", places[0].id)
        assertEquals("Amadora", places[0].name.of("pt"))
        assertEquals(1000, ANSWER_MAX)
        assertEquals(19, answerLength("  A tomada está livre  "))
        val body = kotlinx.serialization.json.Json.parseToJsonElement(answerBody("  A tomada está livre  ")) as kotlinx.serialization.json.JsonObject
        assertEquals("A tomada está livre", (body["text"] as kotlinx.serialization.json.JsonPrimitive).content)
        val reply = client.answer("tok", "EZC-AMD-00051", "Está livre")
        assertEquals(200, reply.status)
        assertTrue(transport.calls.last().startsWith("POST https://oop.test/api/v1/stations/EZC-AMD-00051/comments Bearer tok"))
        assertEquals(Unanswered.SignIn, unanswered(401, null))
        assertEquals(Unanswered.Scope, unanswered(403, "missing_scope"))
        assertEquals(Unanswered.DailyLimit, unanswered(429, "daily_limit"))
    }

    @Test
    fun photoCleanupStripsMetadataAndMosaicCoversZones() {
        // Minimal JPEG: SOI, APP1 with EXIF-looking payload, SOS with one scan byte, EOI, then trailing data.
        val jpeg = ByteArrayOutputStream().apply {
            write(byteArrayOf(0xff.toByte(), 0xd8.toByte()))
            write(byteArrayOf(0xff.toByte(), 0xe1.toByte(), 0x00, 0x0a, 'E'.code.toByte(), 'x'.code.toByte(), 'i'.code.toByte(), 'f'.code.toByte(), 0, 0, 0, 0))
            write(byteArrayOf(0xff.toByte(), 0xdb.toByte(), 0x00, 0x04, 1, 2))
            write(byteArrayOf(0xff.toByte(), 0xda.toByte(), 0x00, 0x04, 1, 2, 3, 4, 0xff.toByte(), 0x00, 0x11))
            write(byteArrayOf(0xff.toByte(), 0xd9.toByte()))
            write(byteArrayOf(0xff.toByte(), 0xd8.toByte(), 0x99.toByte(), 0x88.toByte()))
        }.toByteArray()
        assertFalse(PhotoFile.isClean(jpeg))
        val stripped = PhotoFile.strip(jpeg)!!
        assertTrue(PhotoFile.isClean(stripped))
        assertTrue(stripped.size < jpeg.size)

        // A JFIF APP0 with an embedded 1x1 thumbnail: strip removes the thumbnail, isClean rejects it.
        val withThumb = ByteArrayOutputStream().apply {
            write(byteArrayOf(0xff.toByte(), 0xd8.toByte()))
            write(byteArrayOf(0xff.toByte(), 0xe0.toByte(), 0x00, 0x13))
            write("JFIF\u0000".toByteArray())
            write(byteArrayOf(1, 1, 0, 0, 1, 0, 1, 1, 1, 0x11, 0x22, 0x33))
            write(byteArrayOf(0xff.toByte(), 0xdb.toByte(), 0x00, 0x04, 1, 2))
            write(byteArrayOf(0xff.toByte(), 0xd9.toByte()))
        }.toByteArray()
        assertFalse(PhotoFile.isClean(withThumb))
        val cleaned = PhotoFile.strip(withThumb)!!
        assertTrue(PhotoFile.isClean(cleaned))
        assertTrue(cleaned.size < withThumb.size)
        // The JFIF header is kept, with its thumbnail dimensions at zero.
        assertEquals(0xff, cleaned[2].toInt() and 0xff)
        assertEquals(0xe0, cleaned[3].toInt() and 0xff)
        assertEquals(0, cleaned[18].toInt() and 0xff)
        assertEquals(0, cleaned[19].toInt() and 0xff)

        // Mosaic: a 100 x 50 zone over 1000 x 1000 is blocked, and averaging a uniform area keeps the colour.
        val mosaic = Mosaic(Box(0.1f, 0.1f, 0.1f, 0.05f), 1000, 1000)
        assertTrue(mosaic.columns >= 1 && mosaic.rows >= 1)
        val pixels = IntArray(mosaic.w * mosaic.h) { 0xff336699.toInt() }
        val colours = mosaic.colours(pixels)
        assertEquals(mosaic.columns * mosaic.rows, colours.size)
        assertEquals(0xff336699.toInt(), colours[0])

        val zones = listOf(Zone(Box(0.1f, 0.1f, 0.2f, 0.2f), on = true, auto = Target.Face))
        // A face found inside an area that is already hidden is not suggested again.
        assertEquals(1, zones.suggest(Target.Face, listOf(Box(0.15f, 0.15f, 0.05f, 0.05f))).size)
        // A plate somewhere else is added.
        assertEquals(2, zones.suggest(Target.Plate, listOf(Box(0.6f, 0.6f, 0.05f, 0.05f))).size)
        assertNull(PhotoFile.strip(byteArrayOf(0xff.toByte(), 0xd8.toByte(), 0xff.toByte(), 0xe0.toByte(), 0x00, 0x07, 'J'.code.toByte(), 'F'.code.toByte(), 'I'.code.toByte(), 'F'.code.toByte(), 0, 0xff.toByte(), 0xd9.toByte())))
        assertEquals(Point(38.72, -9.14), Spot(Kind.Station, "EZC-AMD-00051", "x", Point(38.72, -9.14)).at)
        assertNull(tooFar(Spot(Kind.Station, "s", "x", Point(38.72, -9.14)), Point(38.72, -9.14)))
        assertNotNull(tooFar(Spot(Kind.Station, "s", "x", Point(38.72, -9.14)), Point(41.15, -8.61)))
        assertEquals(Previous.Keep, previousPlace(Spot(Kind.Station, "s", "x", Point(38.72, -9.14)), Point(38.721, -9.141)))
        assertNotNull(readStation("""{"id":"EZC-AMD-00051","name":"x","lat":38.72,"lon":-9.14,"points":[{"id":"1","compact":"T2","kw":22}]}"""))
        assertTrue(linksFor("EZC-AMD-00051", false).page.endsWith("/postos/EZC-AMD-00051"))
    }
}
