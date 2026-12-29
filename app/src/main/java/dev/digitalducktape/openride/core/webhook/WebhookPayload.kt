package dev.digitalducktape.openride.core.webhook

import dev.digitalducktape.openride.core.data.Profile
import dev.digitalducktape.openride.core.data.Ride
import dev.digitalducktape.openride.core.units.UnitSystem
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlin.math.roundToLong
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * What the ride webhook (#105) sends, field for field. docs/WEBHOOK.md lists the same fields for
 * receivers; WebhookPayloadExampleTest keeps the committed example in step with this.
 *
 * Every value is metric whatever the rider's display units: watts, rpm, kilojoules, kilocalories
 * and beats per minute. Times are ISO 8601 in UTC, to the second.
 */
@Serializable
data class WebhookEnvelope(
    val version: Int = VERSION,
    /** The event's own UUID: the same on every retry, so a receiver can drop repeats. */
    val id: String,
    /** [TYPE_RIDE_SAVED] or [TYPE_RIDE_TEST]. Receivers must ignore types they don't know. */
    val type: String,
    /** When this request was sent (not when the ride was saved). */
    val time: String,
    val source: WebhookSource,
    /** Present for [TYPE_RIDE_SAVED]; absent for [TYPE_RIDE_TEST]. */
    val ride: WebhookRide? = null,
) {
    companion object {
        const val VERSION = 1
        const val TYPE_RIDE_SAVED = "ride.saved"
        const val TYPE_RIDE_TEST = "ride.test"
    }
}

/** Which app sent the event. [installId] is a random UUID made once per install of OpenRide. */
@Serializable
data class WebhookSource(
    val app: String = "openride",
    val appVersion: String,
    val installId: String,
)

/** One saved ride's summary. Optional fields ([calories], [avgHeartRate], [distanceMeters]) are left out when absent. */
@Serializable
data class WebhookRide(
    /** [Ride.uuid], stable across reinstalls and backup restores. */
    val id: String,
    /** [Profile.uuid]: stays the same when the rider's name is edited. */
    val riderId: String,
    /** The rider's display name. */
    val rider: String,
    val startedAt: String,
    val durationSec: Int,
    val avgCadence: Int,
    val maxCadence: Int,
    val avgPower: Int,
    val maxPower: Int,
    /** Peloton resistance, 0–100. */
    val avgResistance: Int,
    val outputKj: Double,
    val calories: Int? = null,
    val avgHeartRate: Int? = null,
    val distanceMeters: Double? = null,
)

object WebhookPayloads {
    /** Compact, with absent values left out rather than sent as `null`. */
    val json = Json {
        encodeDefaults = true
        explicitNulls = false
    }

    fun ride(ride: Ride, rider: Profile, avgHeartRate: Int?) = WebhookRide(
        id = ride.uuid,
        riderId = rider.uuid,
        rider = rider.name,
        startedAt = isoUtc(ride.startEpochMs),
        durationSec = ride.durationSec,
        avgCadence = ride.avgCadence,
        maxCadence = ride.maxCadence,
        avgPower = ride.avgPower,
        maxPower = ride.maxPower,
        avgResistance = ride.avgResistance,
        outputKj = ride.outputKj,
        calories = ride.calories,
        avgHeartRate = avgHeartRate,
        distanceMeters = ride.distanceMiles?.let { (UnitSystem.milesToMeters(it) * 100.0).roundToLong() / 100.0 },
    )

    fun encode(envelope: WebhookEnvelope): String = json.encodeToString(WebhookEnvelope.serializer(), envelope)

    /** `2026-12-07T14:05:00Z`: UTC, whole seconds. */
    fun isoUtc(epochMs: Long): String =
        DateTimeFormatter.ISO_INSTANT.format(Instant.ofEpochMilli(epochMs).truncatedTo(ChronoUnit.SECONDS))
}
