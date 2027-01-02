package com.ocarroeletrico.core.pricing

import com.ocarroeletrico.core.common.HttpReply
import com.ocarroeletrico.core.common.HttpTransport
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class CemeClientTest {
    private class Call(val method: String, val url: String, val body: String, val headers: Map<String, String>)

    private class FakeTransport : HttpTransport {
        val calls = mutableListOf<Call>()
        var sessions = 0
        var expireFirst = false
        var simulateStatus = 200
        var simulateReply = SIMULATE_OK

        override fun get(url: String, headers: Map<String, String>, maxBytes: Int): HttpReply {
            calls += Call("GET", url, "", headers)
            if (headers["Authorization"] == "Bearer web-1" && expireFirst) return HttpReply(401, """{"error":"unauthorized"}""".toByteArray())
            if (url.endsWith("/v1/tariffs")) return HttpReply(200, """{"data":[{"id":"edp-mt-x","ceme":"EDPC","name":"Cartão EDP","kind":"FIXED"}]}""".toByteArray())
            if (url.contains("/v1/omie/daily")) return HttpReply(200, """{"days":[]}""".toByteArray())
            if (url.endsWith("/v1/omie/stats")) return HttpReply(200, """{"stats":true}""".toByteArray())
            if (url.endsWith("/v1/omie/futures")) return HttpReply(200, """{"futures":[]}""".toByteArray())
            if (url.endsWith("/v1/indexed/quarters")) return HttpReply(200, """{"quarters":[]}""".toByteArray())
            return HttpReply(404, "{}".toByteArray())
        }

        override fun post(url: String, body: ByteArray, contentType: String, headers: Map<String, String>, maxBytes: Int): HttpReply {
            calls += Call("POST", url, String(body), headers)
            if (url.endsWith("/v1/session")) {
                sessions++
                return HttpReply(200, """{"token":"web-$sessions","expires_in":86400}""".toByteArray())
            }
            if (url.endsWith("/v1/simulate")) {
                if (headers["Authorization"] == "Bearer web-1" && expireFirst) return HttpReply(401, """{"error":"unauthorized"}""".toByteArray())
                return HttpReply(simulateStatus, simulateReply.toByteArray())
            }
            return HttpReply(404, "{}".toByteArray())
        }
    }

    @Test
    fun sessionIsMintedOnceInRamAndUsedForSimulate() {
        val transport = FakeTransport()
        var now = 1_800_000_000_000L
        val client = CemeClient(transport, "https://ceme.test") { now }
        val response = client.simulate(SimulateRequest(kwh = 40.0, region = "CONT", at = "2026-12-31T12:00:00Z", detail = true, monthKwh = mapOf("edp-mt-x" to 12.0)))
        assertEquals(1, transport.sessions)
        assertEquals("2026-12-31T12:00:00Z", response.at)
        assertEquals(40.0, response.kwh!!, 0.0)
        assertEquals("CONT", response.region)
        assertEquals(0.085, response.omieSpotEurKwh!!, 0.0)
        assertEquals(2, response.data.size)
        val galp = response.data.first { it.id == "galp-mt-y" }
        assertEquals("Galp Electric", galp.name)
        assertEquals(7.60, galp.totalEur!!, 0.0)
        assertTrue(galp.popular)
        val call = transport.calls.first { it.url.endsWith("/v1/simulate") }
        assertEquals("Bearer web-1", call.headers["Authorization"])
        val body = Json.parseToJsonElement(call.body) as JsonObject
        assertEquals("CONT", body["region"]!!.jsonPrimitive.content)
        assertEquals("2026-12-31T12:00:00Z", body["at"]!!.jsonPrimitive.content)
        assertFalse("useSpot" in body)

        now += 60_000
        client.simulate(SimulateRequest(kwh = 10.0))
        assertEquals(1, transport.sessions)
        assertEquals(2, transport.calls.count { it.url.endsWith("/v1/simulate") })

        // A new client starts without a token: the session never goes to disk.
        val freshTransport = FakeTransport()
        val fresh = CemeClient(freshTransport, "https://ceme.test") { now }
        fresh.simulate(SimulateRequest())
        assertEquals(1, freshTransport.sessions)
    }

    @Test
    fun omieAndTariffEndpointsUseBearerAndRefreshOn401() {
        val transport = FakeTransport()
        transport.expireFirst = true
        val client = CemeClient(transport, "https://ceme.test") { 1_800_000_000_000L }
        assertTrue("data" in client.tariffs())
        assertEquals(2, transport.sessions)
        assertTrue("stats" in client.omieStats())
        assertTrue("days" in client.omieDaily(7))
        assertTrue("futures" in client.omieFutures())
        assertTrue("quarters" in client.indexedQuarters())
        val daily = transport.calls.first { it.url.contains("/v1/omie/daily") }
        assertEquals("https://ceme.test/v1/omie/daily?days=7", daily.url)
        assertEquals("Bearer web-2", daily.headers["Authorization"])
    }

    @Test
    fun simulateRejectsBadInputAndReportsServerErrors() {
        try {
            SimulateRequest(kwh = 40.0, region = "XX")
            fail("accepted bad region")
        } catch (expected: IllegalArgumentException) {
            // expected
        }
        try {
            SimulateRequest(kwh = 0.0)
            fail("accepted zero kwh")
        } catch (expected: IllegalArgumentException) {
            // expected
        }
        val transport = FakeTransport()
        transport.simulateStatus = 503
        transport.simulateReply = """{"code":"no_secret","message":"JWT_SECRET missing"}"""
        val client = CemeClient(transport, "https://ceme.test") { 1_800_000_000_000L }
        try {
            client.simulate(SimulateRequest())
            fail("expected Http error")
        } catch (e: CemeException.Http) {
            assertEquals(503, e.status)
            assertEquals("no_secret", e.code)
        }
    }

    private companion object {
        val SIMULATE_OK = """
            {"at":"2026-12-31T12:00:00Z","kwh":40,"region":"CONT","omieSpot":{"eurKwh":0.085},
             "data":[
               {"id":"galp-mt-y","ceme":"Galp","name":"Galp Electric","voltage":"MT","popular":true,"bundle":false,"totalEur":7.60,"vat":1.23,"period":"UNICO","kind":"FIXED"},
               {"id":"edp-mt-x","ceme":"EDP","name":"Cartão EDP","voltage":"MT","popular":true,"bundle":false,"totalEur":8.80,"vat":1.23,"period":"UNICO","kind":"FIXED"}
             ]}
        """.trimIndent()
    }
}
