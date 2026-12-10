package dev.digitalducktape.openride.ui.webhook

import dev.digitalducktape.openride.core.webhook.WebhookDeliveryResult
import dev.digitalducktape.openride.core.webhook.WebhookEnvelope
import dev.digitalducktape.openride.core.webhook.WebhookState
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The ride webhook's words (#105), on its own screen and its Settings row. */
object WebhookLabels {
    const val TITLE = "Ride webhook"
    const val INTRO =
        "When you finish a ride, OpenRide sends a summary of it to the address below: start time, duration, " +
            "cadence, power, resistance, output, calories, and average heart rate. Nothing is sent until you " +
            "save an address, and only your own rides go to it."
    const val URL_LABEL = "Address (URL)"
    const val URL_PLACEHOLDER = "https://example.com/openride or http://192.168.1.20:8080/ride"
    const val SECRET_LABEL = "Signing secret (optional)"
    const val SECRET_SAVED = "Signing secret: •••••••• (saved)"
    const val SECRET_HINT = "With a secret, each request is signed so your server can tell it came from OpenRide."
    const val LAST_DELIVERY = "Last delivery"
    const val NOTHING_SENT = "Nothing sent yet."
    const val ROW_OFF = "Off. Send each ride to an address you choose"

    /** The Settings row's value: off, or on with the last result. */
    fun rowValue(state: WebhookState): String = when {
        state.target == null -> ROW_OFF
        state.lastResult == null -> "On. Nothing sent yet"
        else -> "On. " + state.lastResult.detail
    }

    /** `Dec 10, 6:42 PM · Send test` */
    fun resultHeading(result: WebhookDeliveryResult, zone: ZoneId = ZoneId.systemDefault()): String {
        val time = DateTimeFormatter.ofPattern("MMM d, h:mm a", Locale.getDefault())
            .format(Instant.ofEpochMilli(result.atEpochMs).atZone(zone))
        val what = if (result.type == WebhookEnvelope.TYPE_RIDE_TEST) "Send test" else "Ride"
        return "$time · $what"
    }
}
