package dev.digitalducktape.openride.core.webhook

import java.io.IOException

/** Where one rider's webhook goes: the address and the optional signing secret. */
data class WebhookTarget(val url: String, val secret: String?)

/**
 * Builds and sends one webhook request (#105): the [WebhookEnvelope] stamped with the send time,
 * the `X-OpenRide-*` headers, and the signature when the rider set a secret. Checks
 * [WebhookUrlRule] on every send; a plain-HTTP name that resolves outside the home network
 * ([NotOnHomeNetworkException]) is not sent and not retried. Blocking: call it off the main thread.
 *
 * Nothing here logs; the URL and secret are never written anywhere but the request itself.
 *
 * @param installId the per-install UUID sent as `source.installId`.
 */
class WebhookSender(
    private val transport: WebhookTransport,
    private val appVersion: String,
    private val installId: () -> String,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    fun send(target: WebhookTarget, eventId: String, type: String, ride: WebhookRide? = null): SendOutcome {
        val uri = when (val check = WebhookUrlRule.check(target.url)) {
            is UrlCheck.Allowed -> check.uri
            is UrlCheck.Refused -> return SendOutcome.NotSent(check.reason)
        }
        val now = clock()
        val body = WebhookPayloads.encode(
            WebhookEnvelope(
                id = eventId,
                type = type,
                time = WebhookPayloads.isoUtc(now),
                source = WebhookSource(appVersion = appVersion, installId = installId()),
                ride = ride,
            ),
        )
        val timestamp = (now / 1000).toString()
        val headers = linkedMapOf(
            "Content-Type" to "application/json; charset=utf-8",
            "User-Agent" to "OpenRide/$appVersion",
            WebhookSigner.HEADER_TIMESTAMP to timestamp,
            WebhookSigner.HEADER_DELIVERY to eventId,
        )
        target.secret?.takeIf { it.isNotEmpty() }?.let { secret ->
            headers[WebhookSigner.HEADER_SIGNATURE] = WebhookSigner.signature(secret, timestamp, body)
        }
        return try {
            SendOutcome.Http(transport.post(uri, headers, body.toByteArray(Charsets.UTF_8)))
        } catch (e: NotOnHomeNetworkException) {
            SendOutcome.NotSent("${uri.host} isn't on your home network. Use https:// or its IP address.")
        } catch (e: IOException) {
            WebhookRetry.networkError(e, host = uri.host, url = target.url.trim())
        }
    }
}
