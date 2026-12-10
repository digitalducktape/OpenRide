package dev.digitalducktape.openride.core.webhook

import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Signs a webhook request (#105) with the rider's secret: HMAC-SHA256 over
 * `timestamp + "." + body`, where the timestamp is the [HEADER_TIMESTAMP] value (Unix seconds
 * when the request is sent). Signing the timestamp with the body lets a receiver refuse old
 * requests replayed later.
 */
object WebhookSigner {
    const val HEADER_TIMESTAMP = "X-OpenRide-Timestamp"
    const val HEADER_DELIVERY = "X-OpenRide-Delivery"
    const val HEADER_SIGNATURE = "X-OpenRide-Signature"

    /** The [HEADER_SIGNATURE] value: `sha256=` and the lowercase hex HMAC. */
    fun signature(secret: String, timestamp: String, body: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(secret.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        val digest = mac.doFinal("$timestamp.$body".toByteArray(Charsets.UTF_8))
        return "sha256=" + digest.joinToString("") { "%02x".format(it) }
    }
}
