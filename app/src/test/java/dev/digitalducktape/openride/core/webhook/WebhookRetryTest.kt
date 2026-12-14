package dev.digitalducktape.openride.core.webhook

import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLHandshakeException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WebhookRetryTest {
    private val queued = 1_000_000L
    private fun verdict(outcome: SendOutcome, attempt: Int = 1, now: Long = queued + 60_000) =
        WebhookRetry.verdict(outcome, attempt, queued, now)

    private val timeout = SendOutcome.NetworkError(SendOutcome.NetworkError.Kind.TIMEOUT, "Timed out")

    @Test
    fun `any 2xx is delivered`() {
        listOf(200, 201, 202, 204, 299).forEach { assertEquals(Verdict.DELIVERED, verdict(SendOutcome.Http(it))) }
    }

    @Test
    fun `5xx is retried`() {
        listOf(500, 502, 503, 504, 599).forEach { assertEquals(Verdict.RETRY, verdict(SendOutcome.Http(it))) }
    }

    @Test
    fun `408 and 429 are retried, since the server is busy rather than refusing`() {
        listOf(408, 429).forEach { assertEquals("HTTP $it", Verdict.RETRY, verdict(SendOutcome.Http(it))) }
        assertEquals(Verdict.GAVE_UP, verdict(SendOutcome.Http(429), attempt = WebhookRetry.MAX_ATTEMPTS))
    }

    @Test
    fun `network errors and timeouts are retried`() {
        SendOutcome.NetworkError.Kind.entries.forEach { kind ->
            assertEquals(kind.name, Verdict.RETRY, verdict(SendOutcome.NetworkError(kind, "x")))
        }
    }

    @Test
    fun `any other 4xx stops`() {
        listOf(400, 401, 403, 404, 405, 410, 413, 422, 499).forEach {
            assertEquals("HTTP $it", Verdict.REJECTED, verdict(SendOutcome.Http(it)))
        }
    }

    @Test
    fun `redirects and other statuses stop, since redirects aren't followed`() {
        listOf(100, 301, 302, 307, 308, 600).forEach { assertEquals("HTTP $it", Verdict.REJECTED, verdict(SendOutcome.Http(it))) }
    }

    @Test
    fun `an address the rule refuses stops`() {
        assertEquals(Verdict.REJECTED, verdict(SendOutcome.NotSent(WebhookUrlRule.PLAIN_HTTP_REFUSED)))
    }

    @Test
    fun `gives up on the last attempt`() {
        assertEquals(Verdict.RETRY, verdict(timeout, attempt = WebhookRetry.MAX_ATTEMPTS - 1))
        assertEquals(Verdict.GAVE_UP, verdict(timeout, attempt = WebhookRetry.MAX_ATTEMPTS))
        assertEquals(Verdict.GAVE_UP, verdict(SendOutcome.Http(503), attempt = WebhookRetry.MAX_ATTEMPTS))
    }

    @Test
    fun `gives up once the delivery is older than the cap, whatever the attempt`() {
        assertEquals(Verdict.RETRY, verdict(timeout, attempt = 2, now = queued + WebhookRetry.MAX_AGE_MS - 1))
        assertEquals(Verdict.GAVE_UP, verdict(timeout, attempt = 2, now = queued + WebhookRetry.MAX_AGE_MS))
    }

    @Test
    fun `a late success still counts as delivered`() {
        assertEquals(Verdict.DELIVERED, verdict(SendOutcome.Http(200), attempt = WebhookRetry.MAX_ATTEMPTS, now = queued + WebhookRetry.MAX_AGE_MS * 2))
    }

    @Test
    fun `exceptions map to kinds, and an unknown host suggests the IP address`() {
        val url = "http://umbrel.local:8080/hook/SECRET_TOKEN"
        fun kindOf(e: IOException) = WebhookRetry.networkError(e, "umbrel.local", url).kind
        assertEquals(SendOutcome.NetworkError.Kind.TIMEOUT, kindOf(SocketTimeoutException()))
        assertEquals(SendOutcome.NetworkError.Kind.CONNECTION, kindOf(ConnectException("refused")))
        assertEquals(SendOutcome.NetworkError.Kind.TLS, kindOf(SSLHandshakeException("bad cert")))
        assertEquals(SendOutcome.NetworkError.Kind.OTHER, kindOf(IOException("odd")))

        val unknown = WebhookRetry.networkError(UnknownHostException("umbrel.local"), "umbrel.local", url)
        assertEquals(SendOutcome.NetworkError.Kind.UNKNOWN_HOST, unknown.kind)
        assertTrue(unknown.detail, unknown.detail.contains("IP address"))
        assertTrue(unknown.detail.contains("umbrel.local"))
    }

    @Test
    fun `error text never carries the URL or its path`() {
        val url = "https://hooks.example.com/hook/SECRET_TOKEN"
        val error = WebhookRetry.networkError(IOException("failed posting to $url"), "hooks.example.com", url)
        assertFalse(error.detail, error.detail.contains("SECRET_TOKEN"))
    }

    @Test
    fun `a refused connection is described briefly, without the platform's socket details`() {
        val raw = "failed to connect to /192.168.0.23 (port 8080) from /192.168.0.65 (port 39960) after 10000ms: " +
            "isConnected failed: ECONNREFUSED (Connection refused)"
        val error = WebhookRetry.networkError(ConnectException(raw), "192.168.0.23", "http://192.168.0.23:8080/openride")
        assertEquals("Couldn't connect to 192.168.0.23: nothing is listening on that port", error.detail)
        assertEquals(
            "Couldn't connect to 192.168.0.23. Trying again (try 1 of ${WebhookRetry.MAX_ATTEMPTS})",
            WebhookResultText.describe(
                WebhookRetry.networkError(ConnectException("connect timed out"), "192.168.0.23", "http://192.168.0.23/"),
                Verdict.RETRY,
                attempt = 1,
            ),
        )
    }
}
