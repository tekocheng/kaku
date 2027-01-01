package com.dev.bootkit.data.network

import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder
import java.util.Locale

data class BootkitHttpResponse(
    val code: Int,
    val finalUri: URI,
    val contentLength: Long,
    private val headers: Map<String, List<String>>,
    private val bodyStream: InputStream?,
    private val connection: HttpURLConnection,
) : Closeable {
    val isSuccessful: Boolean get() = code in 200..299

    fun header(name: String): String? =
        headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value?.firstOrNull()

    fun inputStream(): InputStream? = bodyStream

    override fun close() {
        runCatching { bodyStream?.close() }
        runCatching { connection.disconnect() }
    }
}

object BootkitHttp {
    private const val MAX_REDIRECTS = 5

    private fun effectivePort(uri: URI): Int = if (uri.port != -1) uri.port else 443

    internal fun shouldStripAuthOnRedirect(from: URI, to: URI): Boolean =
        !to.scheme.equals(from.scheme, ignoreCase = true) ||
            !to.host.equals(from.host, ignoreCase = true) ||
            effectivePort(to) != effectivePort(from)

    fun parseHttpsUri(raw: String): URI {
        val uri = runCatching { URI(raw.trim()) }.getOrNull()
            ?: throw IOException("Invalid URL.")
        if (!uri.scheme.equals("https", ignoreCase = true) || uri.host.isNullOrBlank()) {
            throw IOException("Refused non-HTTPS URL.")
        }
        if (!uri.rawUserInfo.isNullOrEmpty()) {
            throw IOException("Refused URL containing userinfo credentials.")
        }
        return uri
    }

    fun isAllowedHttpsUri(uri: URI, allowedHosts: Set<String>): Boolean =
        uri.scheme.equals("https", ignoreCase = true) &&
            uri.rawUserInfo.isNullOrEmpty() &&
            (uri.port == -1 || uri.port == 443) &&
            !uri.host.isNullOrBlank() &&
            uri.host.lowercase(Locale.ROOT) in allowedHosts

    fun resolveRedirectUri(baseUri: URI, location: String): URI {
        val cleanLoc = location.trim()
        if (cleanLoc.isEmpty()) throw IOException("Redirect missing Location header.")
        val resolved = runCatching { baseUri.resolve(cleanLoc) }.getOrNull()
            ?: throw IOException("Invalid redirect Location header.")
        if (!resolved.scheme.equals("https", ignoreCase = true) || resolved.host.isNullOrBlank()) {
            throw IOException("Refused non-HTTPS redirect URL.")
        }
        if (!resolved.rawUserInfo.isNullOrEmpty()) {
            throw IOException("Refused redirect URL containing userinfo credentials.")
        }
        return resolved
    }

    fun encodePathSegment(raw: String): String =
        URLEncoder.encode(raw, "UTF-8").replace("+", "%20").replace("%7E", "~")

    fun encodeQueryComponent(raw: String): String =
        URLEncoder.encode(raw, "UTF-8").replace("+", "%20")

    fun execute(
        url: String,
        method: String = "GET",
        headers: Map<String, String> = emptyMap(),
        jsonBody: String? = null,
        connectTimeoutMs: Int = 15_000,
        readTimeoutMs: Int = 45_000,
        followRedirects: Boolean = true,
        connectionFactory: (URI) -> HttpURLConnection = { uri ->
            (uri.toURL().openConnection() as? HttpURLConnection)
                ?: throw IOException("Unsupported URL connection type.")
        },
    ): BootkitHttpResponse {
        var currentUri = parseHttpsUri(url)
        var currentMethod = method.uppercase(Locale.ROOT)
        var currentBody = jsonBody
        var currentHeaders = headers.toMutableMap()

        var hops = 0
        while (true) {
            val conn = connectionFactory(currentUri)
            conn.instanceFollowRedirects = false
            conn.connectTimeout = connectTimeoutMs
            conn.readTimeout = readTimeoutMs
            conn.requestMethod = currentMethod
            conn.useCaches = false
            val code = try {
                currentHeaders.forEach { (k, v) -> conn.setRequestProperty(k, v) }
                val bodyBytes = currentBody?.toByteArray(Charsets.UTF_8)
                if (bodyBytes != null && currentMethod != "GET" && currentMethod != "HEAD") {
                    conn.doOutput = true
                    if (conn.getRequestProperty("Content-Type").isNullOrBlank()) {
                        conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    }
                    conn.setFixedLengthStreamingMode(bodyBytes.size)
                    conn.outputStream.use { it.write(bodyBytes) }
                }
                conn.responseCode
            } catch (t: Throwable) {
                runCatching { conn.disconnect() }
                throw t
            }

            if (followRedirects && code in setOf(301, 302, 303, 307, 308)) {
                val loc = conn.getHeaderField("Location").orEmpty()
                runCatching { conn.disconnect() }
                hops += 1
                if (hops > MAX_REDIRECTS) throw IOException("Too many redirects (>$MAX_REDIRECTS).")
                val nextUri = resolveRedirectUri(currentUri, loc)
                if (shouldStripAuthOnRedirect(currentUri, nextUri)) {
                    currentHeaders = currentHeaders.filterKeys {
                        !it.equals("Authorization", ignoreCase = true) &&
                            !it.equals("Proxy-Authorization", ignoreCase = true) &&
                            !it.equals("Cookie", ignoreCase = true)
                    }.toMutableMap()
                }
                if (code == 303 || ((code == 301 || code == 302) && currentMethod == "POST")) {
                    currentMethod = "GET"
                    currentBody = null
                    currentHeaders = currentHeaders.filterKeys { !it.equals("Content-Type", ignoreCase = true) }.toMutableMap()
                }
                currentUri = nextUri
                continue
            }

            val stream = if (code in 200..299) {
                runCatching { conn.inputStream }.getOrNull()
            } else {
                conn.errorStream
            }
            val headerMap = conn.headerFields.filterKeys { it != null }.mapKeys { it.key!! }
            return BootkitHttpResponse(
                code = code,
                finalUri = currentUri,
                contentLength = conn.contentLengthLong,
                headers = headerMap,
                bodyStream = stream,
                connection = conn,
            )
        }
    }

    fun copyStreamWithLimit(
        input: InputStream,
        output: OutputStream,
        maxBytes: Long,
        label: String,
        bufSize: Int = 16 * 1024,
        onBeforeRead: () -> Unit = {},
        onChunk: (totalBytes: Long) -> Unit = {},
    ): Long {
        val buf = ByteArray(bufSize)
        var total = 0L
        while (true) {
            onBeforeRead()
            val read = input.read(buf)
            if (read == -1) break
            if (read == 0) continue
            total += read
            if (total > maxBytes) {
                throw IOException("$label exceeded maximum allowed size ($maxBytes bytes).")
            }
            output.write(buf, 0, read)
            onChunk(total)
        }
        return total
    }

    fun readBytesWithLimit(input: InputStream, maxBytes: Long, label: String): ByteArray {
        val out = ByteArrayOutputStream()
        copyStreamWithLimit(input, out, maxBytes, label, bufSize = 8192)
        return out.toByteArray()
    }

    fun readBoundedString(resp: BootkitHttpResponse, maxBytes: Long, label: String): String {
        val inp = resp.inputStream() ?: return ""
        return readBytesWithLimit(inp, maxBytes, label).toString(Charsets.UTF_8)
    }
}
