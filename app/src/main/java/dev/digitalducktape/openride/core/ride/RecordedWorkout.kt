package dev.digitalducktape.openride.core.ride

import dev.digitalducktape.openride.core.data.RideSample
import kotlin.math.roundToInt
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Template parameters for a custom [IntervalWorkout], saved so History's "Ride again" restores it. */
@Serializable
data class IntervalSpec(
    val warmUpSec: Int,
    val rounds: Int,
    val hardSec: Int,
    val recoverySec: Int,
    val cooldownSec: Int,
) {
    /** Returns a validated [IntervalWorkout], or null if this persisted spec has invalid bounds. */
    fun toWorkoutOrNull(): IntervalWorkout? {
        if (rounds !in 1..20 || hardSec !in 1..1_200 || recoverySec !in 0..1_200) return null
        if (warmUpSec !in 0..1_800 || cooldownSec !in 0..1_800) return null
        return IntervalWorkout(
            warmUpSec = warmUpSec,
            rounds = rounds,
            hardSec = hardSec,
            recoverySec = recoverySec,
            cooldownSec = cooldownSec,
        )
    }

    fun toWorkout(): IntervalWorkout = toWorkoutOrNull() ?: IntervalWorkout(
        warmUpSec = warmUpSec.coerceIn(0, 1_800),
        rounds = rounds.coerceIn(1, 20),
        hardSec = hardSec.coerceIn(1, 1_200),
        recoverySec = recoverySec.coerceIn(0, 1_200),
        cooldownSec = cooldownSec.coerceIn(0, 1_800),
    )

    companion object {
        fun from(workout: IntervalWorkout) = IntervalSpec(
            warmUpSec = workout.warmUpSec,
            rounds = workout.rounds,
            hardSec = workout.hardSec,
            recoverySec = workout.recoverySec,
            cooldownSec = workout.cooldownSec,
        )
    }
}

/** One resolved segment of a saved guided ride, with actual ride timestamps and precomputed averages. */
@Serializable
data class RecordedSegment(
    val kind: String,
    val label: String,
    val round: Int? = null,
    val plannedSec: Int,
    val actualStartSec: Int,
    val actualDurationSec: Int,
    val avgWatts: Int = 0,
    val avgCadence: Int = 0,
) {
    val intervalKind: IntervalKind
        get() = IntervalKind.entries.firstOrNull { it.name == kind } ?: IntervalKind.WarmUp

    val actualEndSec: Int get() = actualStartSec + actualDurationSec

    /** Compact label for graph headers ("WU", "H1", "R", "FTP", "CD"). */
    val shortGraphLabel: String
        get() = when (intervalKind) {
            IntervalKind.WarmUp -> "WU"
            IntervalKind.Hard -> round?.let { "H$it" } ?: "H"
            IntervalKind.Recovery -> "R"
            IntervalKind.Cooldown -> "CD"
            IntervalKind.Scored -> "FTP"
        }
}

/**
 * Versioned snapshot of a guided workout saved on [dev.digitalducktape.openride.core.data.Ride.workoutJson]
 * so History rows can draw the workout silhouette, Ride again can reload the exact interval setup,
 * and Ride Summary can draw shaded segment bands and per-rep average watts without re-scanning samples.
 */
@Serializable
data class RecordedWorkout(
    val v: Int = CURRENT_VERSION,
    val title: String,
    val kind: String,
    val intervalSpec: IntervalSpec? = null,
    val segments: List<RecordedSegment> = emptyList(),
) {
    /**
     * Completed Hard reps (excluding FTP warm-up openers and partial final reps under 50% of
     * planned duration), for the summary per-rep consistency strip.
     */
    val hardReps: List<RecordedSegment>
        get() = if (kind == KIND_INTERVALS) {
            segments.filter { seg ->
                seg.intervalKind == IntervalKind.Hard &&
                    seg.plannedSec > 0 &&
                    seg.avgWatts > 0 &&
                    seg.actualDurationSec >= (seg.plannedSec * 0.5).roundToInt().coerceAtLeast(1)
            }
        } else {
            emptyList()
        }

    fun encode(): String = json.encodeToString(serializer(), this)

    companion object {
        const val CURRENT_VERSION = 1
        const val KIND_INTERVALS = "INTERVALS"
        const val KIND_FTP_TEST = "FTP_TEST"

        private val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

        fun decode(raw: String?): RecordedWorkout? {
            if (raw.isNullOrBlank()) return null
            return runCatching { json.decodeFromString(serializer(), raw) }
                .getOrNull()
                ?.takeIf { it.v in 1..CURRENT_VERSION }
        }

        /**
         * Builds a [RecordedWorkout] from [workout], the ride's recorded [samples], and the
         * per-segment inclusive sample time bounds (`segmentIndex -> startTSec..endTSec`).
         */
        fun capture(
            workout: GuidedWorkout,
            samples: List<RideSample>,
            segmentBounds: Map<Int, IntRange>,
        ): RecordedWorkout {
            val title = when (workout) {
                is IntervalWorkout -> "${workout.rounds} × ${formatSegmentLength(workout.hardSec)} intervals"
                is FtpTestWorkout -> "20-min FTP test"
            }
            val kind = when (workout) {
                is IntervalWorkout -> KIND_INTERVALS
                is FtpTestWorkout -> KIND_FTP_TEST
            }
            val spec = (workout as? IntervalWorkout)?.let(IntervalSpec::from)
            val recordedSegments = workout.segments.mapIndexedNotNull { idx, seg ->
                if (seg.durationSec <= 0) return@mapIndexedNotNull null
                val range = segmentBounds[idx]
                if (range == null || range.isEmpty()) {
                    RecordedSegment(
                        kind = seg.kind.name,
                        label = seg.displayLabel,
                        round = seg.round,
                        plannedSec = seg.durationSec,
                        actualStartSec = seg.startSec,
                        actualDurationSec = 0,
                    )
                } else {
                    val segSamples = samples.filter { it.tSec in range }
                    val avgW = if (segSamples.isNotEmpty()) {
                        (segSamples.sumOf { it.power }.toDouble() / segSamples.size).roundToInt()
                    } else 0
                    val avgC = if (segSamples.isNotEmpty()) {
                        (segSamples.sumOf { it.cadence }.toDouble() / segSamples.size).roundToInt()
                    } else 0
                    RecordedSegment(
                        kind = seg.kind.name,
                        label = seg.displayLabel,
                        round = seg.round,
                        plannedSec = seg.durationSec,
                        actualStartSec = range.first,
                        actualDurationSec = range.last - range.first + 1,
                        avgWatts = avgW,
                        avgCadence = avgC,
                    )
                }
            }
            return RecordedWorkout(
                v = CURRENT_VERSION,
                title = title,
                kind = kind,
                intervalSpec = spec,
                segments = recordedSegments,
            )
        }

        /**
         * Consistency summary across [reps] comparing first-half average watts to second-half
         * average watts (e.g. "✓ Steady", "▲ +4% build", "▼ 6% fade"), resisting single-rep outliers.
         */
        fun repConsistencyLabel(reps: List<RecordedSegment>): Pair<String, Boolean>? {
            val valid = reps.filter { it.avgWatts > 0 }
            if (valid.size < 2) return null
            val mid = valid.size / 2
            val firstHalfAvg = valid.take(mid).map { it.avgWatts }.average()
            val secondHalfAvg = valid.takeLast(mid).map { it.avgWatts }.average()
            if (firstHalfAvg <= 0.0 || secondHalfAvg <= 0.0) return null
            val pct = (((secondHalfAvg - firstHalfAvg) / firstHalfAvg) * 100.0).roundToInt()
            return when {
                pct in -3..3 -> "✓ Steady" to true
                pct > 3 -> "▲ +$pct% build" to true
                else -> "▼ ${-pct}% fade" to false
            }
        }
    }
}
