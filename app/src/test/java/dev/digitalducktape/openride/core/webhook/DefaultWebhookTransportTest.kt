package dev.digitalducktape.openride.core.webhook

import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.net.URI
import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** The plain-http path, which writes the request itself, against a socket server on 127.0.0.1. */
class DefaultWebhookTransportTest {

    /** Serves one connection: captures the request and answers with [response]. */
    private fun serveOnce(response: String, block: (port: Int, request: () -> String) -> Unit) {
        ServerSocket(0).use { server ->
            var captured = ""
            val worker = thread {
                server.accept().use { socket ->
                    val reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.UTF_8))
                    val head = generateSequence { reader.readLine()?.takeIf { it.isNotEmpty() } }.toList()
                    val length = head.first { it.startsWith("Content-Length:") }.substringAfter(":").trim().toInt()
                    val body = CharArray(length).also { var read = 0; while (read < length) read += reader.read(it, read, length - read) }
                    captured = (head + "" + String(body)).joinToString("\n")
                    socket.getOutputStream().write(response.toByteArray(Charsets.ISO_8859_1))
                }
            }
            block(server.localPort) {
                worker.join(5_000)
                captured
            }
        }
    }

    @Test
    fun `posts headers and body and returns the status`() {
        serveOnce("HTTP/1.1 204 No Content\r\nContent-Length: 0\r\n\r\n") { port, request ->
            val status = DefaultWebhookTransport().post(
                URI("http://127.0.0.1:$port/hook/path?x=1"),
                mapOf("Content-Type" to "application/json; charset=utf-8", "X-OpenRide-Delivery" to "abc"),
                """{"version":1}""".toByteArray(),
            )
            assertEquals(204, status)
            val lines = request().lines()
            assertEquals("POST /hook/path?x=1 HTTP/1.1", lines[0])
            assertTrue(lines.contains("Host: 127.0.0.1:$port"))
            assertTrue(lines.contains("X-OpenRide-Delivery: abc"))
            assertTrue(lines.contains("Content-Length: 13"))
            assertEquals("""{"version":1}""", lines.last())
        }
    }

    @Test
    fun `an error status comes back as the status`() {
        serveOnce("HTTP/1.0 503 Service Unavailable\r\n\r\n") { port, _ ->
            assertEquals(503, DefaultWebhookTransport().post(URI("http://127.0.0.1:$port"), emptyMap(), ByteArray(0)))
        }
    }

    @Test
    fun `a 100 Continue is skipped`() {
        serveOnce("HTTP/1.1 100 Continue\r\n\r\nHTTP/1.1 200 OK\r\n\r\n") { port, _ ->
            assertEquals(200, DefaultWebhookTransport().post(URI("http://127.0.0.1:$port/"), emptyMap(), ByteArray(0)))
        }
    }

    @Test
    fun `a server that never answers times out`() {
        ServerSocket(0).use { server ->
            val transport = DefaultWebhookTransport(connectTimeoutMs = 1_000, readTimeoutMs = 300)
            assertThrows(SocketTimeoutException::class.java) {
                transport.post(URI("http://127.0.0.1:${server.localPort}/"), emptyMap(), ByteArray(0))
            }
        }
    }

    @Test
    fun `a name that resolves to a public address is refused before connecting`() {
        val public = arrayOf(InetAddress.getByAddress("umbrel", byteArrayOf(93, 184.toByte(), 216.toByte(), 34)))
        val transport = DefaultWebhookTransport(resolve = { public })
        val e = assertThrows(NotOnHomeNetworkException::class.java) {
            transport.post(URI("http://umbrel:8080/hook"), emptyMap(), ByteArray(0))
        }
        assertEquals("umbrel isn't on your home network", e.message)
    }

    @Test
    fun `a name is refused when any of its addresses is public`() {
        val mixed = arrayOf(
            InetAddress.getByAddress("nas.local", byteArrayOf(192.toByte(), 168.toByte(), 1, 20)),
            InetAddress.getByAddress("nas.local", byteArrayOf(8, 8, 8, 8)),
        )
        assertThrows(NotOnHomeNetworkException::class.java) {
            DefaultWebhookTransport(resolve = { mixed }).post(URI("http://nas.local/"), emptyMap(), ByteArray(0))
        }
    }

    @Test
    fun `a private name connects to the address that was checked and keeps its Host header`() {
        serveOnce("HTTP/1.1 200 OK\r\n\r\n") { port, request ->
            val transport = DefaultWebhookTransport(resolve = { arrayOf(InetAddress.getByAddress("umbrel", byteArrayOf(127, 0, 0, 1))) })
            assertEquals(200, transport.post(URI("http://umbrel:$port/hook"), emptyMap(), ByteArray(0)))
            assertTrue(request().lines().contains("Host: umbrel:$port"))
        }
    }

    @Test
    fun `a server that trickles its answer is cut off at the deadline`() {
        ServerSocket(0).use { server ->
            val worker = thread(isDaemon = true) {
                runCatching {
                    server.accept().use { socket ->
                        val out = socket.getOutputStream()
                        // One byte every 100 ms, never a newline: each read succeeds, so only the deadline ends it.
                        repeat(100) { out.write('H'.code); out.flush(); Thread.sleep(100) }
                    }
                }
            }
            val transport = DefaultWebhookTransport(connectTimeoutMs = 1_000, readTimeoutMs = 1_000, requestDeadlineMs = 600)
            val started = System.nanoTime()
            assertThrows(SocketTimeoutException::class.java) {
                transport.post(URI("http://127.0.0.1:${server.localPort}/"), emptyMap(), ByteArray(0))
            }
            val tookMs = (System.nanoTime() - started) / 1_000_000
            assertTrue("took $tookMs ms", tookMs < 2_000)
            worker.interrupt()
        }
    }
}
