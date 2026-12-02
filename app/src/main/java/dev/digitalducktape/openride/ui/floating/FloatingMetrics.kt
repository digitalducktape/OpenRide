package dev.digitalducktape.openride.ui.floating

import dev.digitalducktape.openride.ui.common.TimeFormat
import dev.digitalducktape.openride.ui.ride.InRideUiState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.scan

/**
 * The floating metrics card's three sizes of content (#100). Tapping the card walks
 * [Compact] ⇄ [Expanded]; minimising makes it a [Bubble] that a tap brings back.
 */
enum class FloatingMode {
    /** Output only, in a small round chip: out of the way, one tap from the rest. */
    Bubble,

    /** One row: time, output, cadence, resistance (and heart rate with a strap). */
    Compact,

    /** Everything: averages and bests, speed, distance, total output, zone, power graph, controls. */
    Expanded,
}

/** The card's scale: the rider makes it bigger to read from the saddle or smaller to see more video. */
enum class FloatingSize(val scale: Float, val label: String) {
    Small(0.85f, "S"),
    Medium(1f, "M"),
    Large(1.2f, "L"),
    ;

    /** The next size round: S → M → L → S. */
    fun next(): FloatingSize = entries[(ordinal + 1) % entries.size]
}

/** What the card draws: the live ride plus the last minute of output for its graph. */
data class FloatingMetricsState(
    val ride: InRideUiState = InRideUiState(),
    /** One watt reading per ridden second, oldest first, at most [HISTORY_SECONDS]. */
    val powerHistory: List<Int> = emptyList(),
) {
    companion object {
        const val HISTORY_SECONDS = 60
    }
}

/** One number on the card ("OUTPUT" / "182" / "W"). */
data class FloatingMetric(val label: String, val value: String, val unit: String)

/**
 * The card's numbers as text, kept out of the composables so they're plain-JUnit testable. Live
 * readings show "--" while the sensors are offline (PRD P0-9: never a fake zero); the ride's
 * own totals (time, averages, bests, total output) stay, since those were really ridden.
 */
object FloatingMetricsLabels {
    private const val DASH = "--"

    fun time(ride: InRideUiState): String = TimeFormat.elapsed(ride.elapsedSec)

    fun output(ride: InRideUiState): String = live(ride) { "${it.metrics.powerWatts}" }

    /** The one-row set: output, cadence, resistance, and heart rate once a strap is paired. */
    fun compact(ride: InRideUiState): List<FloatingMetric> = buildList {
        add(FloatingMetric("OUTPUT", output(ride), "W"))
        add(FloatingMetric("CADENCE", live(ride) { "${it.metrics.cadenceRpm}" }, "RPM"))
        add(FloatingMetric("RESIST", live(ride) { "${it.metrics.resistancePercent}" }, "%"))
        if (ride.heartRateTileVisible) add(heartRate(ride))
    }

    /** The expanded grid's second row: what the compact row leaves out. */
    fun secondary(ride: InRideUiState): List<FloatingMetric> = buildList {
        add(FloatingMetric("SPEED", live(ride) { "%.1f".format(it.metrics.speedMph) }, "MPH"))
        add(FloatingMetric("DISTANCE", "%.2f".format(ride.distanceMiles), "MI"))
        add(FloatingMetric("TOTAL", "%.0f".format(ride.liveOutputKj), "KJ"))
        if (ride.heartRateTileVisible) add(heartRate(ride))
    }

    /** "avg 160 · best 240" under a primary number; resistance has no best (none is tracked). */
    fun avgBest(label: String, ride: InRideUiState): String? = when (label) {
        "OUTPUT" -> "avg ${ride.aggregates.avgPower} · best ${ride.aggregates.maxPower}"
        "CADENCE" -> "avg ${ride.aggregates.avgCadence} · best ${ride.aggregates.maxCadence}"
        "RESIST" -> "avg ${ride.aggregates.avgResistance}"
        else -> null
    }

    /** The state line beside the time: why the clock isn't moving, if it isn't. */
    fun status(ride: InRideUiState): String? = when {
        !ride.sensorsAvailable -> "Sensors offline"
        ride.autoPaused -> "Auto-paused"
        ride.isPaused -> "Paused"
        else -> null
    }

    /** "Z3 Tempo", or null without an FTP (or with the sensors down). */
    fun zone(ride: InRideUiState): String? = ride.currentZone?.let { "Z${it.number} ${it.label}" }

    private fun heartRate(ride: InRideUiState) =
        FloatingMetric("HEART", if (ride.heartRateConnected) ride.heartRateBpm?.toString() ?: DASH else DASH, "BPM")

    private inline fun live(ride: InRideUiState, value: (InRideUiState) -> String): String =
        if (ride.sensorsAvailable) value(ride) else DASH
}

/**
 * Adds this second's output to [history] when the ride clock has moved on from [previous]
 * (once per ridden second, so pauses leave no flat line), dropping the oldest past
 * [FloatingMetricsState.HISTORY_SECONDS]. Offline seconds are skipped, not drawn as zero.
 */
fun nextPowerHistory(history: List<Int>, previous: InRideUiState?, next: InRideUiState): List<Int> {
    if (next.elapsedSec < (previous?.elapsedSec ?: 0)) return emptyList() // a new ride
    if (previous == null || next.elapsedSec == previous.elapsedSec || !next.sensorsAvailable) return history
    return (history + next.metrics.powerWatts).takeLast(FloatingMetricsState.HISTORY_SECONDS)
}

/** The live ride as the floating card's state, with the output graph built up as it rides. */
fun Flow<InRideUiState>.toFloatingMetrics(): Flow<FloatingMetricsState> =
    scan(FloatingMetricsState() to null as InRideUiState?) { (state, previous), ride ->
        FloatingMetricsState(ride, nextPowerHistory(state.powerHistory, previous, ride)) to ride
    }.drop(1).map { it.first }
