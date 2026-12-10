package dev.digitalducktape.openride.core.webhook

import java.io.BufferedInputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI

/** Posts one webhook request and returns the HTTP status. Throws [IOException] when there's no answer. */
fun interface WebhookTransport {
    @Throws(IOException::class)
    fun post(uri: URI, headers: Map<String, String>, body: ByteArray): Int
}

/**
 * The real transport. Redirects are never followed: a redirect could lead from an allowed address
 * to one [WebhookUrlRule] refuses, so a 3xx is reported to the rider instead.
 *
 * - **https** goes through [HttpURLConnection], with the app's network security config as it is.
 * - **http** (only ever a home-network address; the sender checks [WebhookUrlRule] first) is
 *   written straight to a socket as one HTTP/1.1 request. The app's config doesn't permit
 *   cleartext, and opening it up app-wide would also open the class player's WebView and every
 *   other fetcher; this keeps them all exactly as they are.
 */
class DefaultWebhookTransport(
    private val connectTimeoutMs: Int = 10_000,
    private val readTimeoutMs: Int = 20_000,
) : WebhookTransport {

    override fun post(uri: URI, headers: Map<String, String>, body: ByteArray): Int =
        if (uri.scheme.equals("https", ignoreCase = true)) postHttps(uri, headers, body) else postPlain(uri, headers, body)

    private fun postHttps(uri: URI, headers: Map<String, String>, body: ByteArray): Int {
        val connection = uri.toURL().openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.connectTimeout = connectTimeoutMs
            connection.readTimeout = readTimeoutMs
            connection.doOutput = true
            connection.setFixedLengthStreamingMode(body.size)
            headers.forEach { (name, value) -> connection.setRequestProperty(name, value) }
            connection.outputStream.use { it.write(body) }
            val status = connection.responseCode
            // Read a little of the answer so the connection closes cleanly; its content isn't used.
            runCatching { (connection.errorStream ?: connection.inputStream)?.use { it.skipUpTo(MAX_RESPONSE_BYTES) } }
            return status
        } finally {
            connection.disconnect()
        }
    }

    private fun postPlain(uri: URI, headers: Map<String, String>, body: ByteArray): Int {
        val host = uri.host.removePrefix("[").removeSuffix("]")
        val port = if (uri.port == -1) 80 else uri.port
        val target = (uri.rawPath?.ifEmpty { null } ?: "/") + (uri.rawQuery?.let { "?$it" } ?: "")
        val hostHeader = if (uri.port == -1) uri.host else "${uri.host}:${uri.port}"
        val head = buildString {
            append("POST ").append(target).append(" HTTP/1.1\r\n")
            append("Host: ").append(hostHeader).append("\r\n")
            headers.forEach { (name, value) -> append(name).append(": ").append(value).append("\r\n") }
            append("Content-Length: ").append(body.size).append("\r\n")
            append("Connection: close\r\n\r\n")
        }
        Socket().use { socket ->
            socket.connect(InetSocketAddress(host, port), connectTimeoutMs)
            socket.soTimeout = readTimeoutMs
            val out = socket.getOutputStream()
            out.write(head.toByteArray(Charsets.ISO_8859_1))
            out.write(body)
            out.flush()
            return readStatus(BufferedInputStream(socket.getInputStream()))
        }
    }

    companion object {
        private const val MAX_RESPONSE_BYTES = 4096L

        /** The status from `HTTP/1.1 204 No Content`, skipping any `100 Continue`. */
        internal fun readStatus(input: InputStream): Int {
            while (true) {
                val statusLine = input.readLine() ?: throw IOException("The server closed the connection without answering")
                val status = statusLine.split(' ').getOrNull(1)?.toIntOrNull()
                if (!statusLine.startsWith("HTTP/") || status == null) throw IOException("The server's answer wasn't HTTP")
                if (status != 100) return status
                // Skip the 100's (empty) header block, then read the real status line.
                while (input.readLine()?.isNotEmpty() == true) Unit
            }
        }

        private fun InputStream.readLine(): String? {
            val line = StringBuilder()
            while (true) {
                val b = read()
                if (b == -1) return if (line.isEmpty()) null else line.toString()
                if (b == '\n'.code) return line.toString().removeSuffix("\r")
                if (line.length < 8192) line.append(b.toChar())
            }
        }

        private fun InputStream.skipUpTo(max: Long) {
            var left = max
            val buffer = ByteArray(1024)
            while (left > 0) {
                val n = read(buffer, 0, minOf(buffer.size.toLong(), left).toInt())
                if (n <= 0) return
                left -= n
            }
        }
    }
}
