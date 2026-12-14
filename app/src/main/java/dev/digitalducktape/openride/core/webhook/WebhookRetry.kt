package dev.digitalducktape.openride.core.webhook

import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException

/** What one webhook request came to. */
sealed interface SendOutcome {
    /** The server answered with [status]. */
    data class Http(val status: Int) : SendOutcome

    /** No answer: [kind] for the decision, [detail] for the rider (never holds the URL). */
    data class NetworkError(val kind: Kind, val detail: String) : SendOutcome {
        enum class Kind { TIMEOUT, UNKNOWN_HOST, CONNECTION, TLS, OTHER }
    }

    /** Not sent: the address breaks [WebhookUrlRule], or no address is set. */
    data class NotSent(val reason: String) : SendOutcome
}

/** What to do after an attempt. */
enum class Verdict {
    /** A 2xx: done. */
    DELIVERED,

    /** Worth trying again later. */
    RETRY,

    /** Retrying won't help (a 4xx, a redirect, a refused address): stop. */
    REJECTED,

    /** Would retry, but the attempts or days ran out: stop. */
    GAVE_UP,

    /** The ride was deleted, or the rider turned the webhook off, before it was sent: drop it quietly. */
    DROPPED,
}

/**
 * The webhook's retry rules (#105): retry on network errors, timeouts, 5xx, 408 and 429 (the
 * server is busy, not refusing the ride); stop on any other status (other 4xx, and 3xx since
 * redirects aren't followed); give up after [MAX_ATTEMPTS] tries or
 * [MAX_AGE_MS], whichever comes first. The waits between tries are WorkManager's exponential
 * backoff from [BACKOFF_INITIAL_MINUTES] (1, 2, 4 … minutes, capped by WorkManager at 5 hours), and
 * only run while the bike is online, so 12 tries span about 18 hours of a server being down.
 */
object WebhookRetry {
    const val MAX_ATTEMPTS = 12
    val MAX_AGE_MS: Long = TimeUnit.DAYS.toMillis(3)
    const val BACKOFF_INITIAL_MINUTES = 1L

    /**
     * @param attempt the attempt just made, from 1.
     * @param queuedAtMs when the delivery was queued (the ride was saved).
     */
    fun verdict(outcome: SendOutcome, attempt: Int, queuedAtMs: Long, nowMs: Long): Verdict {
        val retryable = when (outcome) {
            is SendOutcome.Http -> when (outcome.status) {
                in 200..299 -> return Verdict.DELIVERED
                in 500..599, 408, 429 -> true
                else -> false
            }
            is SendOutcome.NetworkError -> true
            is SendOutcome.NotSent -> false
        }
        return when {
            !retryable -> Verdict.REJECTED
            attempt >= MAX_ATTEMPTS || nowMs - queuedAtMs >= MAX_AGE_MS -> Verdict.GAVE_UP
            else -> Verdict.RETRY
        }
    }

    /**
     * Turns a failed request into a [SendOutcome.NetworkError]. [host] names the server in the
     * rider's message; the full URL never appears (its path often carries a token), and is
     * scrubbed from any exception text that quotes it.
     */
    fun networkError(e: IOException, host: String, url: String): SendOutcome.NetworkError {
        val kind = when (e) {
            is SocketTimeoutException -> SendOutcome.NetworkError.Kind.TIMEOUT
            is UnknownHostException -> SendOutcome.NetworkError.Kind.UNKNOWN_HOST
            is ConnectException, is NoRouteToHostException -> SendOutcome.NetworkError.Kind.CONNECTION
            is SSLException -> SendOutcome.NetworkError.Kind.TLS
            else -> SendOutcome.NetworkError.Kind.OTHER
        }
        val message = e.message?.replace(url, "<webhook URL>")?.take(160)
        val detail = when (kind) {
            SendOutcome.NetworkError.Kind.TIMEOUT -> "Timed out waiting for $host"
            SendOutcome.NetworkError.Kind.UNKNOWN_HOST ->
                "Couldn't find $host. Try its IP address instead, like http://192.168.1.20:8080/…"
            // The platform's text here is long and low-level ("failed to connect to /… (port …) from /…
            // after 10000ms: isConnected failed: ECONNREFUSED …"), so only the gist is kept.
            SendOutcome.NetworkError.Kind.CONNECTION -> "Couldn't connect to $host" + connectionReason(e)
            SendOutcome.NetworkError.Kind.TLS -> "Secure connection to $host failed" + (message?.let { ": $it" } ?: "")
            SendOutcome.NetworkError.Kind.OTHER -> e.javaClass.simpleName + (message?.let { ": $it" } ?: "")
        }
        return SendOutcome.NetworkError(kind, detail)
    }

    /** A short reason for a failed connection, or "" when there's nothing clearer than "couldn't connect". */
    private fun connectionReason(e: IOException): String {
        val text = e.message.orEmpty()
        return when {
            e is NoRouteToHostException || "EHOSTUNREACH" in text || "ENETUNREACH" in text -> ": not reachable from the bike's network"
            "ECONNREFUSED" in text || "refused" in text.lowercase() -> ": nothing is listening on that port"
            else -> ""
        }
    }
}
