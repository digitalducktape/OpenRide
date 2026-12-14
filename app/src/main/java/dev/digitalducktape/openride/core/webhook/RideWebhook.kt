package dev.digitalducktape.openride.core.webhook

import dev.digitalducktape.openride.core.data.ProfileDao
import dev.digitalducktape.openride.core.data.Ride
import dev.digitalducktape.openride.core.data.RideDao
import dev.digitalducktape.openride.core.telemetry.NoOpTelemetry
import dev.digitalducktape.openride.core.telemetry.Telemetry
import dev.digitalducktape.openride.core.telemetry.WebhookDelivery
import dev.digitalducktape.openride.core.telemetry.WebhookDeliveryOutcome
import dev.digitalducktape.openride.core.telemetry.WebhookResult
import dev.digitalducktape.openride.core.telemetry.WebhookTest
import java.util.UUID
import kotlin.math.roundToInt

/** Queues one `ride.saved` delivery so it outlives the app's process. See [WorkManagerWebhookQueue]. */
fun interface WebhookQueue {
    fun enqueue(delivery: PendingDelivery)
}

/** A queued `ride.saved`: the event id (the same on every retry), the ride and when it was queued. */
data class PendingDelivery(val eventId: String, val rideUuid: String, val queuedAtMs: Long)

/**
 * The ride webhook (#105): an opt-in POST of each saved ride's summary to an address the rider
 * chooses. Off unless the rider saved an address in Settings, per rider.
 *
 * - [onRideSaved] runs after a ride is saved and only queues the delivery; saving never waits on the network.
 * - [deliver] is one attempt, made by [RideWebhookWorker]. The ride is read when sent, so one
 *   deleted meanwhile, or a webhook turned off meanwhile, is dropped quietly.
 * - [sendTest] sends a `ride.test` straight away, for the Send test button.
 *
 * Rides restored from a backup or imported from Peloton history are written straight to the
 * database and never pass through [onRideSaved], so they send nothing.
 *
 * Telemetry: `webhook_delivery` once per ride when its verdict is final (never per retry, never
 * for a dropped ride) and `webhook_test` per Send test, each with only the bucketed
 * [WebhookResult]: never the host, URL, status text or payload.
 */
class RideWebhook(
    private val settings: WebhookSettingsStore,
    private val rideDao: RideDao,
    private val profileDao: ProfileDao,
    private val sender: WebhookSender,
    private val queue: WebhookQueue,
    private val clock: () -> Long = System::currentTimeMillis,
    private val newEventId: () -> String = { UUID.randomUUID().toString() },
    private val telemetry: Telemetry = NoOpTelemetry,
) {
    /** Queues a `ride.saved` for [ride] if its rider has the webhook on. */
    suspend fun onRideSaved(ride: Ride) {
        val rider = profileDao.getById(ride.profileId) ?: return
        if (settings.target(rider.uuid) == null) return
        queue.enqueue(PendingDelivery(newEventId(), ride.uuid, clock()))
    }

    /** One attempt at [delivery], the [attempt]th (from 1). Blocking network I/O: call it off the main thread. */
    suspend fun deliver(delivery: PendingDelivery, attempt: Int): Verdict {
        val ride = rideDao.getByUuid(delivery.rideUuid) ?: return Verdict.DROPPED
        val rider = profileDao.getById(ride.profileId) ?: return Verdict.DROPPED
        val target = settings.target(rider.uuid) ?: return Verdict.DROPPED
        val avgHeartRate = rideDao.getAverageHeartRate(ride.id)?.roundToInt()
        val outcome = sender.send(
            target,
            delivery.eventId,
            WebhookEnvelope.TYPE_RIDE_SAVED,
            WebhookPayloads.ride(ride, rider, avgHeartRate),
        )
        val verdict = WebhookRetry.verdict(outcome, attempt, delivery.queuedAtMs, clock())
        settings.recordResult(
            rider.uuid,
            WebhookDeliveryResult(
                atEpochMs = clock(),
                type = WebhookEnvelope.TYPE_RIDE_SAVED,
                delivered = verdict == Verdict.DELIVERED,
                detail = WebhookResultText.describe(outcome, verdict, attempt),
            ),
        )
        val final = when (verdict) {
            Verdict.DELIVERED -> WebhookDeliveryOutcome.DELIVERED
            Verdict.REJECTED -> WebhookDeliveryOutcome.REJECTED
            Verdict.GAVE_UP -> WebhookDeliveryOutcome.GAVE_UP
            Verdict.RETRY, Verdict.DROPPED -> null
        }
        if (final != null) {
            val reason = if (final == WebhookDeliveryOutcome.DELIVERED) null else outcome.telemetryResult()
            telemetry.track(WebhookDelivery(final, reason))
        }
        return verdict
    }

    /** Sends a `ride.test` to [riderUuid]'s saved address now, records the result and returns it. Blocking. */
    fun sendTest(riderUuid: String): WebhookDeliveryResult {
        val target = settings.target(riderUuid)
        val outcome = if (target == null) {
            SendOutcome.NotSent("Save an address first")
        } else {
            sender.send(target, newEventId(), WebhookEnvelope.TYPE_RIDE_TEST)
        }
        val delivered = outcome is SendOutcome.Http && outcome.status in 200..299
        if (target != null) telemetry.track(WebhookTest(outcome.telemetryResult()))
        return WebhookDeliveryResult(
            atEpochMs = clock(),
            type = WebhookEnvelope.TYPE_RIDE_TEST,
            delivered = delivered,
            detail = WebhookResultText.describe(outcome, verdict = null, attempt = 1),
        ).also { if (target != null) settings.recordResult(riderUuid, it) }
    }
}

/** [this] as `webhook_test`'s `result` and `webhook_delivery`'s `reason`. */
internal fun SendOutcome.telemetryResult(): WebhookResult = when (this) {
    is SendOutcome.Http -> when (status) {
        in 200..299 -> WebhookResult.DELIVERED
        in 500..599 -> WebhookResult.HTTP_5XX
        else -> WebhookResult.HTTP_4XX
    }
    is SendOutcome.NetworkError -> when (kind) {
        SendOutcome.NetworkError.Kind.TIMEOUT -> WebhookResult.TIMEOUT
        SendOutcome.NetworkError.Kind.UNKNOWN_HOST -> WebhookResult.UNKNOWN_HOST
        SendOutcome.NetworkError.Kind.TLS -> WebhookResult.TLS
        SendOutcome.NetworkError.Kind.CONNECTION, SendOutcome.NetworkError.Kind.OTHER -> WebhookResult.CONNECTION
    }
    is SendOutcome.NotSent -> WebhookResult.REFUSED
}

/** The rider-facing text for a result: the HTTP status or the error, enough to debug with. */
object WebhookResultText {
    /** [verdict] is null for a Send test, which isn't retried. */
    fun describe(outcome: SendOutcome, verdict: Verdict?, attempt: Int): String {
        val what = when (outcome) {
            is SendOutcome.Http -> when (outcome.status) {
                in 200..299 -> return "Delivered (HTTP ${outcome.status})"
                in 300..399 -> "HTTP ${outcome.status}: the server redirected. Enter the address it redirects to"
                else -> "HTTP ${outcome.status} from the server"
            }
            is SendOutcome.NetworkError -> outcome.detail
            is SendOutcome.NotSent -> return outcome.reason
        }
        return when (verdict) {
            Verdict.RETRY -> "$what. Trying again (try $attempt of ${WebhookRetry.MAX_ATTEMPTS})"
            Verdict.GAVE_UP -> "$what. Gave up after $attempt tries"
            Verdict.REJECTED -> "$what. Not retried"
            else -> what
        }
    }
}
