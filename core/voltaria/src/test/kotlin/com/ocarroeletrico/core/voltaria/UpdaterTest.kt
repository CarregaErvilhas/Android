package com.ocarroeletrico.core.voltaria

import com.ocarroeletrico.core.common.EtagClient
import com.ocarroeletrico.core.common.JvmHttpTransport
import com.sun.net.httpserver.HttpServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import java.util.zip.GZIPOutputStream

class UpdaterTest {
    private var server: HttpServer? = null
    private val dir: File = Files.createTempDirectory("voltaria-store").toFile()

    @After
    fun stop() { server?.stop(0) }

    private fun gzip(text: String): ByteArray {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(text.toByteArray()) }
        return out.toByteArray()
    }

    private fun bundleJson(schema: Int, title: String) =
        "{\"schema\":$schema,\"app\":\"carro\",\"source\":{\"commit\":\"abc\",\"date\":\"2026-12-31\"},\"groups\":[{\"id\":\"casa\",\"skills\":[\"x\"]}]," +
            "\"skills\":[{\"name\":\"x\",\"slug\":\"x\",\"group\":\"casa\",\"area\":\"a\",\"title\":\"$title\",\"description\":\"d\",\"body\":\"b\",\"sha256\":\"${"0".repeat(64)}\"}]," +
            "\"incentives\":{\"schema\":2,\"entries\":[]}}"

    private fun serve(etag: String, body: ByteArray, hits: AtomicInteger, seenInm: AtomicReference<String?>) {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/voltaria-bundle-v1.json.gz") { ex ->
                hits.incrementAndGet()
                val inm = ex.requestHeaders.getFirst("If-None-Match")
                seenInm.set(inm)
                ex.responseHeaders.add("ETag", etag)
                if (inm == etag) {
                    ex.sendResponseHeaders(304, -1)
                    ex.close()
                } else {
                    ex.sendResponseHeaders(200, body.size.toLong())
                    ex.responseBody.use { it.write(body) }
                }
            }
            start()
        }
    }

    @Test
    fun updatesWeeklyOverEtagAndRefusesUnknownSchema() {
        val hits = AtomicInteger()
        val seenInm = AtomicReference<String?>()
        val v1 = gzip(bundleJson(1, "Primeira"))
        val v2Bad = gzip(bundleJson(2, "Schema dois"))
        val v1New = gzip(bundleJson(1, "Segunda"))
        serve("\"v1\"", v1, hits, seenInm)
        val url = "http://127.0.0.1:${server!!.address.port}/voltaria-bundle-v1.json.gz"

        val seed = gzip(bundleJson(1, "Semente"))
        val store = VoltariaStore(dir, seed)
        var now = 1_800_000_000_000L
        val updater = VoltariaUpdater(store, EtagClient(JvmHttpTransport("test")), url) { now }

        assertEquals("Semente", store.load().skills.first().title)

        // First refresh: new bundle replaces the seed.
        val first = updater.refreshIfDue()
        assertTrue(first is RefreshResult.Updated)
        assertEquals("Primeira", store.load().skills.first().title)
        assertEquals("\"v1\"", store.etag)
        assertEquals(1, hits.get())

        // Within a week: no request at all.
        now += 3 * 24 * 3_600_000L
        assertEquals(RefreshResult.Skipped, updater.refreshIfDue())
        assertEquals(1, hits.get())

        // After a week: conditional GET, 304 leaves the copy alone.
        now += 5 * 24 * 3_600_000L
        assertEquals(RefreshResult.NotModified, updater.refreshIfDue())
        assertEquals("\"v1\"", seenInm.get())
        assertEquals("Primeira", store.load().skills.first().title)
        assertEquals(2, hits.get())

        // Server now offers schema 2: refused, old copy stays.
        server!!.stop(0)
        serve("\"v2\"", v2Bad, hits, seenInm)
        val url2 = "http://127.0.0.1:${server!!.address.port}/voltaria-bundle-v1.json.gz"
        val updater2 = VoltariaUpdater(store, EtagClient(JvmHttpTransport("test")), url2) { now }
        now += 8 * 24 * 3_600_000L
        val refused = updater2.refreshIfDue()
        assertTrue(refused is RefreshResult.Refused)
        assertEquals(2, (refused as RefreshResult.Refused).schema)
        assertEquals("Primeira", store.load().skills.first().title)

        // A valid newer schema 1 bundle is swapped in atomically.
        server!!.stop(0)
        serve("\"v3\"", v1New, hits, seenInm)
        val url3 = "http://127.0.0.1:${server!!.address.port}/voltaria-bundle-v1.json.gz"
        val updater3 = VoltariaUpdater(store, EtagClient(JvmHttpTransport("test")), url3) { now }
        now += 8 * 24 * 3_600_000L
        val updated = updater3.refreshIfDue()
        assertTrue(updated is RefreshResult.Updated)
        assertEquals("Segunda", store.load().skills.first().title)
        assertEquals("\"v3\"", store.etag)
        // The refused schema never became the stored ETag, so the next request still asked from "v1".
        assertEquals("\"v1\"", seenInm.get())
    }
}
