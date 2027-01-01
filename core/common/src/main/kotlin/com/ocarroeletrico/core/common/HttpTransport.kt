package com.ocarroeletrico.core.common

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** One HTTP answer, as bytes. Headers keep their original names; look them up with [header]. */
data class HttpReply(
    val status: Int,
    val body: ByteArray = ByteArray(0),
    val headers: Map<String, String> = emptyMap(),
) {
    val text: String get() = String(body, Charsets.UTF_8)

    fun header(name: String): String? =
        headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value
}

/** The tiny slice of HTTP the clients need. Tests swap in a fake; the apps use [JvmHttpTransport]. */
interface HttpTransport {
    fun get(url: String, headers: Map<String, String> = emptyMap(), maxBytes: Int = DEFAULT_MAX_BYTES): HttpReply

    fun post(
        url: String,
        body: ByteArray,
        contentType: String = "application/json; charset=utf-8",
        headers: Map<String, String> = emptyMap(),
        maxBytes: Int = DEFAULT_MAX_BYTES,
    ): HttpReply

    fun delete(url: String, headers: Map<String, String> = emptyMap(), maxBytes: Int = DEFAULT_MAX_BYTES): HttpReply =
        throw UnsupportedOperationException("DELETE not supported by this transport")

    companion object {
        const val DEFAULT_MAX_BYTES = 8 shl 20
    }
}

/** Plain `HttpURLConnection`: no Google Play Services, works on JVM and Android alike. */
class JvmHttpTransport(
    private val userAgent: String,
    private val connectTimeoutMs: Int = 15_000,
    private val readTimeoutMs: Int = 30_000,
) : HttpTransport {
    override fun get(url: String, headers: Map<String, String>, maxBytes: Int): HttpReply =
        request("GET", url, null, null, headers, maxBytes)

    override fun post(url: String, body: ByteArray, contentType: String, headers: Map<String, String>, maxBytes: Int): HttpReply =
        request("POST", url, body, contentType, headers, maxBytes)

    override fun delete(url: String, headers: Map<String, String>, maxBytes: Int): HttpReply =
        request("DELETE", url, null, null, headers, maxBytes)

    private fun request(
        method: String,
        url: String,
        body: ByteArray?,
        contentType: String?,
        headers: Map<String, String>,
        maxBytes: Int,
    ): HttpReply {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = connectTimeoutMs
            connection.readTimeout = readTimeoutMs
            connection.requestMethod = method
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("User-Agent", userAgent)
            connection.setRequestProperty("Accept", "application/json, */*")
            for ((k, v) in headers) connection.setRequestProperty(k, v)
            if (body != null) {
                connection.doOutput = true
                if (contentType != null) connection.setRequestProperty("Content-Type", contentType)
                connection.setFixedLengthStreamingMode(body.size)
                connection.outputStream.use { it.write(body) }
            }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val bytes = stream?.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                var total = 0
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    total += n
                    if (total > maxBytes) throw IOException("response larger than $maxBytes bytes: $url")
                    out.write(buf, 0, n)
                }
                out.toByteArray()
            } ?: ByteArray(0)
            val replyHeaders = buildMap {
                for ((k, v) in connection.headerFields) if (k != null && v != null) put(k, v.joinToString(", "))
            }
            return HttpReply(status, bytes, replyHeaders)
        } finally {
            connection.disconnect()
        }
    }
}

/** Answer of a conditional GET. [notModified]: the server answered 304, keep what you have. */
data class EtagReply(val notModified: Boolean, val status: Int, val body: ByteArray?, val etag: String?)

/**
 * GET with `If-None-Match`: the weekly Voltaria refresh and the app update manifest both use it.
 * A 304 is about 200 bytes and leaves the stored copy alone.
 */
class EtagClient(private val transport: HttpTransport) {
    fun get(url: String, etag: String? = null, maxBytes: Int = HttpTransport.DEFAULT_MAX_BYTES): EtagReply {
        val headers = if (etag != null) mapOf("If-None-Match" to etag) else emptyMap()
        val reply = transport.get(url, headers, maxBytes)
        return when (reply.status) {
            304 -> EtagReply(notModified = true, status = 304, body = null, etag = etag)
            200 -> EtagReply(notModified = false, status = 200, body = reply.body, etag = reply.header("ETag"))
            else -> throw IOException("HTTP ${reply.status} for $url")
        }
    }
}
