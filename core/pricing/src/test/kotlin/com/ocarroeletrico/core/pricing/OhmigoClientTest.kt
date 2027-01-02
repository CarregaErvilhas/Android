package com.ocarroeletrico.core.pricing

import com.ocarroeletrico.core.common.HttpReply
import com.ocarroeletrico.core.common.HttpTransport
import com.ocarroeletrico.core.common.PowSolver
import com.ocarroeletrico.core.voltaria.CurvePoint
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class OhmigoClientTest {
    private class Call(val method: String, val url: String, val body: String, val headers: Map<String, String>)

    private class FakeTransport : HttpTransport {
        val calls = mutableListOf<Call>()
        var quoteStatus = 200
        var quoteReply: String = QUOTE_OK
        var sessionMintCount = 0
        var expireFirstToken = false

        override fun get(url: String, headers: Map<String, String>, maxBytes: Int): HttpReply {
            calls += Call("GET", url, "", headers)
            if (url.endsWith("/api/v1/session/challenge")) {
                return HttpReply(200, """{"challenge":"chal.1760000000000.8.sig","difficulty":8,"algorithm":"sha256-leading-zero-bits","expiresAt":"2026-12-31T12:05:00Z"}""".toByteArray())
            }
            return HttpReply(404, "{}".toByteArray())
        }

        override fun post(url: String, body: ByteArray, contentType: String, headers: Map<String, String>, maxBytes: Int): HttpReply {
            calls += Call("POST", url, String(body), headers)
            if (url.endsWith("/api/v1/session")) {
                sessionMintCount++
                val obj = Json.parseToJsonElement(String(body)) as JsonObject
                val challenge = obj["challenge"]!!.jsonPrimitive.content
                val nonce = obj["nonce"]!!.jsonPrimitive.content
                if (!PowSolver.verify(challenge, nonce, 8)) return HttpReply(400, """{"error":"invalid proof of work"}""".toByteArray())
                val token = "h.p.s$sessionMintCount"
                return HttpReply(200, """{"token":"$token","expiresIn":86400,"expiresAt":"2027-01-02T12:00:00Z"}""".toByteArray())
            }
            if (url.endsWith("/api/v1/quote")) {
                val auth = headers["Authorization"].orEmpty()
                if (expireFirstToken && auth == "Bearer h.p.s1") return HttpReply(401, """{"error":"valid Bearer session token required"}""".toByteArray())
                if (quoteStatus != 200) return HttpReply(quoteStatus, quoteReply.toByteArray(), mapOf("retry-after" to "30"))
                return HttpReply(200, quoteReply.toByteArray())
            }
            return HttpReply(404, "{}".toByteArray())
        }
    }

    private val car = QuoteCar(batteryKwh = 58.0, startPct = 20, targetPct = 80, acKw = 11.0, dcKw = 120.0)

    @Test
    fun mintsAnAnonymousSessionOnceWithProofOfWork() {
        val transport = FakeTransport()
        var now = 1_800_000_000_000L
        val client = OhmigoClient(transport, "https://ohmigo.test") { now }
        assertFalse(client.hasSession)
        val request = QuoteRequest(siteIds = listOf("GLP-LRA-00156"), car = car, tariffIds = listOf("edp-mt-x"), lang = "pt")
        val first = client.quote(request)
        assertTrue(client.hasSession)
        assertEquals(1, transport.sessionMintCount)
        val challengeCall = transport.calls.first { it.url.endsWith("/session/challenge") }
        assertEquals("https://ohmigo.test/api/v1/session/challenge", challengeCall.url)
        val sessionCall = transport.calls.first { it.url.endsWith("/api/v1/session") && it.method == "POST" }
        val posted = Json.parseToJsonElement(sessionCall.body) as JsonObject
        assertEquals("chal.1760000000000.8.sig", posted["challenge"]!!.jsonPrimitive.content)
        assertTrue(PowSolver.verify("chal.1760000000000.8.sig", posted["nonce"]!!.jsonPrimitive.content, 8))
        val quoteCall = transport.calls.first { it.url.endsWith("/api/v1/quote") }
        assertEquals("Bearer h.p.s1", quoteCall.headers["Authorization"])

        // A second quote reuses the session: no new challenge.
        now += 60_000
        client.quote(request)
        assertEquals(1, transport.sessionMintCount)
        assertEquals(1, transport.calls.count { it.url.endsWith("/session/challenge") })

        // The token is only in RAM: a new client starts without one.
        assertFalse(OhmigoClient(FakeTransport(), "https://ohmigo.test") { now }.hasSession)
        assertEquals(2, first.sites.size)
    }

    @Test
    fun quoteBodyHasOnlyElectricalFieldsAndNoCoordinates() {
        val transport = FakeTransport()
        val client = OhmigoClient(transport, "https://ohmigo.test") { 1_800_000_000_000L }
        val vehicle = Vehicle(
            id = "custom-1", nickname = "Carro da Ana", batteryKwh = 58.0, volts = 400, startPct = 20, targetPct = 80,
            acKw = 11.0, dcKw = 120.0, dc10to80Minutes = 27.0, connectors = listOf("T2", "CCS"),
            curve = listOf(CurvePoint(0.0, 120.0), CurvePoint(50.0, 80.0)),
        )
        client.quote(
            QuoteRequest(
                siteIds = listOf("GLP-LRA-00156", "GLP-MOBI-LSB-00105", "GLP-LRA-00156"),
                car = vehicle.quoteCar(),
                tariffIds = listOf("edp-mt-x"),
                startTime = "2026-12-31T12:00:00Z",
                lang = "pt",
            )
        )
        val body = transport.calls.first { it.url.endsWith("/api/v1/quote") }.body
        assertFalse(body.contains("Carro da Ana"))
        assertFalse(body.contains("nickname"))
        assertFalse(body.contains("lat") || body.contains("lon"))
        val obj = Json.parseToJsonElement(body) as JsonObject
        assertEquals(listOf("GLP-LRA-00156", "GLP-MOBI-LSB-00105"), (obj["site_ids"] as kotlinx.serialization.json.JsonArray).map { it.jsonPrimitive.content })
        val carObj = obj["car"] as JsonObject
        assertEquals(58.0, carObj["batteryKwh"]!!.jsonPrimitive.content.toDouble(), 0.0)
        assertEquals(400, carObj["volts"]!!.jsonPrimitive.int)
        assertEquals(27.0, carObj["dc10to80Minutes"]!!.jsonPrimitive.content.toDouble(), 0.0)
        assertEquals(2, (carObj["curve"] as kotlinx.serialization.json.JsonArray).size)
        assertEquals("edp-mt-x", (obj["tariff_ids"] as kotlinx.serialization.json.JsonArray)[0].jsonPrimitive.content)
        assertEquals("2026-12-31T12:00:00Z", obj["start_time"]!!.jsonPrimitive.content)
        assertTrue("lang" in obj)
    }

    @Test
    fun parsesQuoteOptionsAndSeparatesYoursFromOthers() {
        val client = OhmigoClient(FakeTransport(), "https://ohmigo.test") { 1_800_000_000_000L }
        val response = client.quote(QuoteRequest(siteIds = listOf("GLP-LRA-00156"), car = car, tariffIds = listOf("edp-mt-x")))
        assertEquals("2026-10-28T17:29:02+00:00", response.generatedAt)
        assertEquals(12L, response.liveAgeSeconds)
        assertEquals(true, response.liveFresh)
        val site = response.site("GLP-LRA-00156")!!
        assertTrue(site.found)
        assertEquals("Galp Power OPC", site.operator)
        assertEquals("edp-mt-x", site.headline?.tariffId)
        assertEquals(4.62, site.headline?.total!!, 0.0)
        assertEquals(4.62, site.total!!, 0.0)
        assertEquals(true, site.totalComplete)
        assertEquals("galp-mt-y", site.best?.tariffId)
        assertTrue(site.assumptions.isNotEmpty())
        val split = site.split(listOf("edp-mt-x"))
        assertEquals(listOf("edp-mt-x"), split.yours.map { it.tariffId })
        assertEquals(listOf("galp-mt-y", null), split.others.map { it.tariffId })
        assertEquals(0.52, split.savingEur, 0.0001)
        assertEquals("ceme", split.yours[0].kind)
        assertEquals("adhoc", split.others[1].kind)
        // A site that is not in the dataset comes back as not found.
        val missing = response.site("NOPE")
        assertEquals(null, missing)
    }

    @Test
    fun refreshesSessionOn401AndReportsRateLimit() {
        val transport = FakeTransport()
        transport.expireFirstToken = true
        val client = OhmigoClient(transport, "https://ohmigo.test") { 1_800_000_000_000L }
        val request = QuoteRequest(siteIds = listOf("GLP-LRA-00156"), car = car)
        val response = client.quote(request)
        assertEquals(2, response.sites.size)
        assertEquals(2, transport.sessionMintCount)
        val quotes = transport.calls.filter { it.url.endsWith("/api/v1/quote") }
        assertEquals(2, quotes.size)
        assertEquals("Bearer h.p.s1", quotes[0].headers["Authorization"])
        assertEquals("Bearer h.p.s2", quotes[1].headers["Authorization"])

        transport.expireFirstToken = false
        transport.quoteStatus = 429
        transport.quoteReply = """{"error":"rate limit exceeded","retryAfterSeconds":30}"""
        try {
            client.quote(request)
            fail("expected RateLimited")
        } catch (e: OhmigoException.RateLimited) {
            assertEquals(30, e.retryAfterSeconds)
        }
    }

    @Test
    fun requestValidationMatchesTheApiLimits() {
        try {
            QuoteRequest(siteIds = (1..26).map { "SITE-$it" }, car = car)
            fail("accepted 26 site ids")
        } catch (expected: IllegalArgumentException) {
            // expected
        }
        try {
            QuoteCar(batteryKwh = 58.0, startPct = 80, targetPct = 20)
            fail("accepted target below start")
        } catch (expected: IllegalArgumentException) {
            // expected
        }
        val onePointCurve = car.copy(curve = listOf(CurvePoint(10.0, 100.0)))
        val json = QuoteRequest(siteIds = listOf("A"), car = onePointCurve).toJson().toString()
        assertFalse(json.contains("curve"))
        assertNotNull(QuoteResponse.parse(QUOTE_OK).site("GLP-LRA-00156"))
    }

    private companion object {
        val QUOTE_OK = """
            {"version":"1.2.3","generatedAt":"2026-10-28T17:29:02+00:00","liveAgeSeconds":12,"liveFresh":true,"lang":"pt","sites":[
              {"siteId":"GLP-LRA-00156","found":true,"operator":"Galp Power OPC","address":"Rua X","city":"Leiria","region":"CONT",
               "headline":{"kind":"ceme","tariffId":"edp-mt-x","label":"CEME · Cartão EDP","total":4.62,"yours":true,"listed":true},
               "best":{"kind":"ceme","tariffId":"galp-mt-y","label":"CEME · Galp Electric","total":4.10,"yours":false,"notYours":true,"listed":true},
               "options":[
                 {"kind":"ceme","tariffId":"edp-mt-x","label":"CEME · Cartão EDP","total":4.62,"yours":true,"listed":true},
                 {"kind":"ceme","tariffId":"galp-mt-y","label":"CEME · Galp Electric","total":4.10,"yours":false,"notYours":true,"listed":true},
                 {"kind":"adhoc","label":"Multibanco no posto","total":6.00,"yours":false}
               ],
               "assumptions":["Bateria de 58 kWh, de 20 % a 80 %"],
               "session":{"minutes":24,"kwhBilled":34.8},"pointId":"P1","kw":50,"connector":"CCS","plug":"CCS","dc":true,"regime":"mobie","status":"available","total":{"eur":4.62,"low":4.62,"high":4.62,"complete":true},"opc":{"REGULAR":{"flat":[0.05]}},
               "sockets":[]},
              {"siteId":"NON-EXISTENT-SITE","found":false,"operator":null,"address":null,"city":null,"region":null,"headline":null,"best":null,"options":[],"assumptions":[],"sockets":[]}
            ]}
        """.trimIndent()
    }
}
