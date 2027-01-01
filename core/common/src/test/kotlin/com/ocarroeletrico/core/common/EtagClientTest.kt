package com.ocarroeletrico.core.common

import com.sun.net.httpserver.HttpServer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicReference

class EtagClientTest {
    private var server: HttpServer? = null

    @After
    fun stop() { server?.stop(0) }

    @Test
    fun conditionalGetSendsIfNoneMatchAndHandles304() {
        val seen = AtomicReference<String?>(null)
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/bundle.json.gz") { ex ->
                val inm = ex.requestHeaders.getFirst("If-None-Match")
                seen.set(inm)
                if (inm == "\"v1-abc\"") {
                    ex.responseHeaders.add("ETag", "\"v1-abc\"")
                    ex.sendResponseHeaders(304, -1)
                    ex.close()
                } else {
                    val body = byteArrayOf(31, 139.toByte(), 8, 0)
                    ex.responseHeaders.add("ETag", "\"v1-abc\"")
                    ex.responseHeaders.add("Content-Type", "application/gzip")
                    ex.sendResponseHeaders(200, body.size.toLong())
                    ex.responseBody.use { it.write(body) }
                }
            }
            start()
        }
        val client = EtagClient(JvmHttpTransport("test-agent"))
        val url = "http://127.0.0.1:${server!!.address.port}/bundle.json.gz"

        val first = client.get(url)
        assertFalse(first.notModified)
        assertEquals(200, first.status)
        assertEquals("\"v1-abc\"", first.etag)
        assertArrayEquals(byteArrayOf(31, 139.toByte(), 8, 0), first.body)
        assertNull(seen.get())

        val second = client.get(url, first.etag)
        assertTrue(second.notModified)
        assertEquals(304, second.status)
        assertNull(second.body)
        assertEquals("\"v1-abc\"", seen.get())
    }
}
