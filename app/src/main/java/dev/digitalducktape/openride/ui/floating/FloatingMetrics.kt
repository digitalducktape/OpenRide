package dev.digitalducktape.openride.ui.floating

import dev.digitalducktape.openride.ui.common.TimeFormat
import dev.digitalducktape.openride.ui.ride.InRideUiState
import dev.digitalducktape.openride.ui.ride.IntervalLabels
import kotlin.math.abs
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

    /** One row: the time and the rider's chosen metrics ([FloatingMetricId.DEFAULT_ROW] to start). */
    Compact,

    /** Everything: averages and bests, speed, distance, total output, zone, graphs, controls. */
    Expanded,
}

/**
 * The numbers the compact row can show, in the order it shows them. The rider picks which from
 * the expanded card (#100: "customizable metrics"); the expanded card always shows them all.
 */
enum class FloatingMetricId(val label: String, val unit: String) {
    Output("Output", "W"),
    Cadence("Cadence", "rpm"),
    Resistance("Resistance", "%"),
    HeartRate("Heart rate", "bpm"),
    Speed("Speed", "mph"),
    Distance("Distance", "mi"),
    TotalOutput("Total output", "kJ"),
    ;

    companion object {
        /** The row before the rider changes it: the bike's own three, and heart rate with a strap. */
        val DEFAULT_ROW: List<FloatingMetricId> = listOf(Output, Cadence, Resistance, HeartRate)

        /** More than this and the row is wider than half the screen at the medium size. */
        const val MAX_ROW = 5

        /**
         * [current] with [id] switched on or off, kept in display order. Never empties the row,
         * and never passes [MAX_ROW]: those taps are ignored.
         */
        fun toggle(current: List<FloatingMetricId>, id: FloatingMetricId): List<FloatingMetricId> {
            val next = if (id in current) current - id else current + id
            if (next.isEmpty() || next.size > MAX_ROW) return current
            return entries.filter { it in next }
        }

        /** Parses [encode]'s output; anything unreadable falls back to [DEFAULT_ROW]. */
        fun decode(text: String?): List<FloatingMetricId> {
            val ids = text.orEmpty().split(',').mapNotNull { name -> entries.firstOrNull { it.name == name } }
            return ids.distinct().take(MAX_ROW).ifEmpty { DEFAULT_ROW }
        }

        fun encode(ids: List<FloatingMetricId>): String = ids.joinToString(",") { it.name }
    }
}

/**
 * The card's scale: the rider makes it bigger to read from the saddle or smaller to see more of
 * the video. Pinching sets any scale in [MIN]..[MAX]; the size button steps through [PRESETS].
 */
object FloatingScale {
    const val MIN = 0.7f
    const val MAX = 1.6f
    const val DEFAULT = 1f
    val PRESETS = listOf(0.85f, 1f, 1.2f)
    private val LABELS = listOf("S", "M", "L")

    /** The presets as the card's settings name them. */
    val NAMES = listOf("Small", "Medium", "Large")

    fun clamp(scale: Float): Float = scale.coerceIn(MIN, MAX)

    /** The next preset above [scale], round to the smallest after the largest. */
    fun next(scale: Float): Float = PRESETS.firstOrNull { it > scale + 0.01f } ?: PRESETS.first()

    /** The preset nearest [scale], as the size button shows it. */
    fun label(scale: Float): String = LABELS[PRESETS.indices.minBy { abs(PRESETS[it] - scale) }]
}

/** What the card draws: the live ride plus the last minute of output and cadence for its graph. */
data class FloatingMetricsState(
    val ride: InRideUiState = InRideUiState(),
    /** One watt reading per ridden second, oldest first, at most [HISTORY_SECONDS]. */
    val powerHistory: List<Int> = emptyList(),
    /** One rpm reading per ridden second, alongside [powerHistory]. */
    val cadenceHistory: List<Int> = emptyList(),
) {
    companion object {
        const val HISTORY_SECONDS = 60
    }
}

/** One number on the card ("Output" / "182" / "W"); speed and distance take the rider's units (#103). */
data class FloatingMetric(val id: FloatingMetricId, val value: String, val unit: String = id.unit) {
    val label: String get() = id.label
}

/**
 * The card's numbers as text, kept out of the composables so they're plain-JUnit testable. Live
 * readings show "--" while the sensors are offline (PRD P0-9: never a fake zero); the ride's
 * own totals (time, averages, bests, distance, total output) stay, since those were really ridden.
 */
object FloatingMetricsLabels {
    private const val DASH = "--"

    fun time(ride: InRideUiState): String = TimeFormat.elapsed(ride.elapsedSec)

    fun output(ride: InRideUiState): String = live(ride) { "${it.metrics.powerWatts}" }

    /** [id]'s number now; `null` for heart rate until a strap is paired, so the row leaves it out. */
    fun metric(id: FloatingMetricId, ride: InRideUiState): FloatingMetric? {
        val value = when (id) {
            FloatingMetricId.Output -> output(ride)
            FloatingMetricId.Cadence -> live(ride) { "${it.metrics.cadenceRpm}" }
            FloatingMetricId.Resistance -> live(ride) { "${it.metrics.resistancePercent}" }
            FloatingMetricId.HeartRate -> if (!ride.heartRateTileVisible) {
                return null
            } else if (ride.heartRateConnected) {
                ride.heartRateBpm?.toString() ?: DASH
            } else {
                DASH
            }
            FloatingMetricId.Speed -> live(ride) { "%.1f".format(it.units.speed(it.metrics.speedMph)) }
            FloatingMetricId.Distance -> "%.2f".format(ride.units.distance(ride.distanceMiles))
            FloatingMetricId.TotalOutput -> "%.0f".format(ride.liveOutputKj)
        }
        val unit = when (id) {
            FloatingMetricId.Speed -> ride.units.speedUnit
            FloatingMetricId.Distance -> ride.units.distanceUnit
            else -> id.unit
        }
        return FloatingMetric(id, value, unit)
    }

    /** The compact row: the rider's [chosen] metrics, less heart rate without a strap. */
    fun compact(ride: InRideUiState, chosen: List<FloatingMetricId> = FloatingMetricId.DEFAULT_ROW): List<FloatingMetric> =
        chosen.mapNotNull { metric(it, ride) }

    /** The expanded card's big numbers, each with its average and best under it. */
    fun primary(ride: InRideUiState): List<FloatingMetric> =
        listOf(FloatingMetricId.Output, FloatingMetricId.Cadence, FloatingMetricId.Resistance).mapNotNull { metric(it, ride) }

    /** The expanded card's second row: everything else. */
    fun secondary(ride: InRideUiState): List<FloatingMetric> =
        listOf(FloatingMetricId.Speed, FloatingMetricId.Distance, FloatingMetricId.TotalOutput, FloatingMetricId.HeartRate)
            .mapNotNull { metric(it, ride) }

    /**
     * The expanded card's "More stats": averages and bests, then everything the big three leave out.
     * Each is a label and a value with its unit ("Avg output", "161 W").
     */
    fun details(ride: InRideUiState): List<Pair<String, String>> = buildList {
        add("Avg output" to "${ride.aggregates.avgPower} W")
        add("Best output" to "${ride.aggregates.maxPower} W")
        add("Avg cadence" to "${ride.aggregates.avgCadence} rpm")
        add("Best cadence" to "${ride.aggregates.maxCadence} rpm")
        add("Avg resistance" to "${ride.aggregates.avgResistance} %")
        listOf(FloatingMetricId.Speed, FloatingMetricId.Distance, FloatingMetricId.TotalOutput, FloatingMetricId.HeartRate)
            .forEach { id -> metric(id, ride)?.let { add(it.label to "${it.value} ${it.unit}") } }
    }

    /** "avg 160 · best 240" under a primary number; resistance has no best (none is tracked). */
    fun avgBest(id: FloatingMetricId, ride: InRideUiState): String? = when (id) {
        FloatingMetricId.Output -> "avg ${ride.aggregates.avgPower} · best ${ride.aggregates.maxPower}"
        FloatingMetricId.Cadence -> "avg ${ride.aggregates.avgCadence} · best ${ride.aggregates.maxCadence}"
        FloatingMetricId.Resistance -> "avg ${ride.aggregates.avgResistance}"
        else -> null
    }

    /** The state line beside the time: why the clock isn't moving, if it isn't. */
    fun status(ride: InRideUiState): String? = when {
        !ride.sensorsAvailable -> "Sensors offline"
        ride.autoPaused -> "Auto-paused"
        ride.isPaused -> "Paused"
        else -> null
    }

    /** An interval workout's countdown and part ("3:07" to "Hard 2 of 4"), or null without a workout. */
    fun interval(ride: InRideUiState): Pair<String, String>? {
        val workout = ride.intervalWorkout ?: return null
        val cue = ride.intervalCue ?: return "Done" to "Workout"
        return IntervalLabels.countdown(cue.remainingSec) to IntervalLabels.name(cue.segment, workout)
    }

    /** "Z3 Tempo", or null without an FTP (or with the sensors down). */
    fun zone(ride: InRideUiState): String? = ride.currentZone?.let { "Z${it.number} ${it.label}" }

    /** "Z3", or null without a max HR (or while HR is disconnected / non-positive). */
    fun hrZone(ride: InRideUiState): String? = ride.currentHrZone?.let { "Z${it.number}" }

    private inline fun live(ride: InRideUiState, value: (InRideUiState) -> String): String =
        if (ride.sensorsAvailable) value(ride) else DASH
}

/**
 * Adds this second's [reading] of the ride to [history] when the ride clock has moved on from
 * [previous] (once per ridden second, so pauses leave no flat line), dropping the oldest past
 * [FloatingMetricsState.HISTORY_SECONDS]. Offline seconds are skipped, not drawn as zero.
 */
fun nextHistory(history: List<Int>, previous: InRideUiState?, next: InRideUiState, reading: (InRideUiState) -> Int): List<Int> {
    if (next.elapsedSec < (previous?.elapsedSec ?: 0)) return emptyList() // a new ride
    if (previous == null || next.elapsedSec == previous.elapsedSec || !next.sensorsAvailable) return history
    return (history + reading(next)).takeLast(FloatingMetricsState.HISTORY_SECONDS)
}

/** The live ride as the floating card's state, with the graphs built up as it rides. */
fun Flow<InRideUiState>.toFloatingMetrics(): Flow<FloatingMetricsState> =
    scan(FloatingMetricsState() to null as InRideUiState?) { (state, previous), ride ->
        FloatingMetricsState(
            ride = ride,
            powerHistory = nextHistory(state.powerHistory, previous, ride) { it.metrics.powerWatts },
            cadenceHistory = nextHistory(state.cadenceHistory, previous, ride) { it.metrics.cadenceRpm },
        ) to ride
    }.drop(1).map { it.first }
