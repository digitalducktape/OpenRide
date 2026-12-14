package dev.digitalducktape.openride.core.webhook

import java.io.BufferedInputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URI
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** Posts one webhook request and returns the HTTP status. Throws [IOException] when there's no answer. */
fun interface WebhookTransport {
    @Throws(IOException::class)
    fun post(uri: URI, headers: Map<String, String>, body: ByteArray): Int
}

/** Plain HTTP was refused because the name resolved outside the home network. */
class NotOnHomeNetworkException(host: String) : IOException("$host isn't on your home network")

/**
 * The real transport. Redirects are never followed: a redirect could lead from an allowed address
 * to one [WebhookUrlRule] refuses, so a 3xx is reported to the rider instead.
 *
 * - **https** goes through [HttpURLConnection], with the app's network security config as it is.
 * - **http** (only ever a home-network address; the sender checks [WebhookUrlRule] first) is
 *   written straight to a socket as one HTTP/1.1 request. The app's config doesn't permit
 *   cleartext, and opening it up app-wide would also open the class player's WebView and every
 *   other fetcher; this keeps them all exactly as they are. Since this skips the cleartext
 *   policy, the name is resolved here and refused with [NotOnHomeNetworkException] unless every
 *   address it resolves to is private ([WebhookUrlRule.isPrivate]): a search domain or an ISP's
 *   DNS could otherwise turn `umbrel` or `nas.local` into a public server. The socket connects
 *   to the address that was checked.
 *
 * Each request has an overall deadline, [requestDeadlineMs], on both paths: the read timeout
 * restarts with every byte, so a server that trickles its answer could otherwise hold the worker
 * indefinitely. Running past it throws [SocketTimeoutException].
 *
 * @param resolve looks a name up; tests swap it for a fake resolver.
 */
class DefaultWebhookTransport(
    private val connectTimeoutMs: Int = 10_000,
    private val readTimeoutMs: Int = 20_000,
    private val requestDeadlineMs: Long = 30_000,
    private val resolve: (String) -> Array<InetAddress> = InetAddress::getAllByName,
) : WebhookTransport {

    override fun post(uri: URI, headers: Map<String, String>, body: ByteArray): Int =
        if (uri.scheme.equals("https", ignoreCase = true)) postHttps(uri, headers, body) else postPlain(uri, headers, body)

    private fun postHttps(uri: URI, headers: Map<String, String>, body: ByteArray): Int {
        val connection = uri.toURL().openConnection() as HttpURLConnection
        // Blocking I/O isn't interruptible, so a timer closes the connection once the deadline passes.
        val timedOut = AtomicBoolean(false)
        val watchdog = deadlineTimer.schedule(
            Runnable { timedOut.set(true); connection.disconnect() },
            requestDeadlineMs,
            TimeUnit.MILLISECONDS,
        )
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
            if (timedOut.get()) throw deadlineExceeded()
            return status
        } catch (e: IOException) {
            throw if (timedOut.get()) deadlineExceeded() else e
        } finally {
            watchdog.cancel(false)
            connection.disconnect()
        }
    }

    private fun deadlineExceeded() = SocketTimeoutException("No complete answer within ${requestDeadlineMs / 1000} s")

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
        val deadline = Deadline(System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(requestDeadlineMs), requestDeadlineMs)
        val address = resolve(host).let { all ->
            if (all.isEmpty() || !all.all(WebhookUrlRule::isPrivate)) throw NotOnHomeNetworkException(uri.host)
            all.first()
        }
        Socket().use { socket ->
            socket.connect(InetSocketAddress(address, port), deadline.cap(connectTimeoutMs))
            socket.soTimeout = deadline.cap(readTimeoutMs)
            val out = socket.getOutputStream()
            out.write(head.toByteArray(Charsets.ISO_8859_1))
            out.write(body)
            out.flush()
            return readStatus(BufferedInputStream(socket.getInputStream()), deadline) { socket.soTimeout = deadline.cap(readTimeoutMs) }
        }
    }

    /** When the whole request must be done by, in [System.nanoTime] terms. */
    internal class Deadline(private val atNanos: Long, private val totalMs: Long) {
        private fun remainingMs(): Long = TimeUnit.NANOSECONDS.toMillis(atNanos - System.nanoTime())

        /** Throws once the deadline has passed. */
        fun check() {
            if (remainingMs() <= 0) throw SocketTimeoutException("No complete answer within ${totalMs / 1000} s")
        }

        /** [timeoutMs], shortened to what's left of the deadline (at least 1 ms, since 0 means "no timeout"). */
        fun cap(timeoutMs: Int): Int {
            check()
            return minOf(timeoutMs.toLong(), remainingMs()).coerceAtLeast(1).toInt()
        }
    }

    companion object {
        private const val MAX_RESPONSE_BYTES = 4096L

        /** One daemon thread for every request's deadline timer; it never holds the process open. */
        private val deadlineTimer: ScheduledExecutorService by lazy {
            Executors.newSingleThreadScheduledExecutor { task ->
                Thread(task, "ride-webhook-deadline").apply { isDaemon = true }
            }
        }

        /**
         * The status from `HTTP/1.1 204 No Content`, skipping any `100 Continue`. [deadline] is
         * checked before every byte, and [beforeRead] runs then too (to shorten the socket's
         * read timeout to what's left), so a trickling server can't hold the read open past it.
         */
        internal fun readStatus(input: InputStream, deadline: Deadline? = null, beforeRead: () -> Unit = {}): Int {
            while (true) {
                val statusLine = input.readLine(deadline, beforeRead)
                    ?: throw IOException("The server closed the connection without answering")
                val status = statusLine.split(' ').getOrNull(1)?.toIntOrNull()
                if (!statusLine.startsWith("HTTP/") || status == null) throw IOException("The server's answer wasn't HTTP")
                if (status != 100) return status
                // Skip the 100's (empty) header block, then read the real status line.
                while (input.readLine(deadline, beforeRead)?.isNotEmpty() == true) Unit
            }
        }

        private fun InputStream.readLine(deadline: Deadline?, beforeRead: () -> Unit): String? {
            val line = StringBuilder()
            while (true) {
                deadline?.check()
                beforeRead()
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
