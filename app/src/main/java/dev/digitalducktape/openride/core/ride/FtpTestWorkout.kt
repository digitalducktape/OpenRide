package dev.digitalducktape.openride.core.ride

import dev.digitalducktape.openride.core.data.FtpTestStatus
import dev.digitalducktape.openride.core.data.RideSample
import kotlin.math.roundToInt

/**
 * Guided 20-minute FTP test (~39 minutes total):
 * 5 min easy warm-up → 3 × (1 min opener / 1 min easy) → 3 min settle → 20 min scored test →
 * 5 min cooldown. Warm-up and cooldown are skippable; the scored 20-minute block is locked so
 * skipping cannot shorten or restart the test.
 */
data class FtpTestWorkout(
    val targetFtpWatts: Int? = null,
    val warmUpSec: Int = DEFAULT_WARMUP_SEC,
    val openerRounds: Int = DEFAULT_OPENER_ROUNDS,
    val openerSec: Int = DEFAULT_OPENER_SEC,
    val openerRecoverySec: Int = DEFAULT_OPENER_RECOVERY_SEC,
    val settleSec: Int = DEFAULT_SETTLE_SEC,
    val scoredSec: Int = DEFAULT_SCORED_SEC,
    val cooldownSec: Int = DEFAULT_COOLDOWN_SEC,
) : GuidedWorkout {

    /** Pacing target during the 20-minute scored block: current FTP ÷ 0.95 (~105% FTP). */
    val targetScoredAvgWatts: Int?
        get() = targetFtpWatts?.takeIf { it > 0 }?.let { (it / FTP_FACTOR).roundToInt() }

    override val segments: List<IntervalSegment> = buildList {
        var start = 0
        fun addSegment(
            kind: IntervalKind,
            durationSec: Int,
            label: String? = null,
            round: Int? = null,
            targetPctFtp: Double? = null,
            skippable: Boolean = true,
            scored: Boolean = false,
        ) {
            if (durationSec <= 0) return
            add(
                IntervalSegment(
                    kind = kind,
                    round = round,
                    startSec = start,
                    durationSec = durationSec,
                    label = label,
                    targetPctFtp = targetPctFtp,
                    skippable = skippable,
                    scored = scored,
                ),
            )
            start += durationSec
        }

        addSegment(IntervalKind.WarmUp, warmUpSec, label = "Warm-up")
        for (round in 1..openerRounds) {
            addSegment(IntervalKind.Hard, openerSec, label = "Opener", round = round, targetPctFtp = 1.0)
            addSegment(IntervalKind.Recovery, openerRecoverySec, label = "Easy", round = round)
        }
        addSegment(IntervalKind.Recovery, settleSec, label = "Settle")
        addSegment(
            kind = IntervalKind.Scored,
            durationSec = scoredSec,
            label = "FTP Test",
            targetPctFtp = 1.0 / FTP_FACTOR,
            skippable = false,
            scored = true,
        )
        addSegment(IntervalKind.Cooldown, cooldownSec, label = "Cooldown")
    }

    /** The scored 20-minute segment inside [segments]. */
    val scoredSegment: IntervalSegment? get() = segments.firstOrNull { it.scored }

    override val summaryLabel: String
        get() = "20 min FTP test · ${formatSegmentLength(totalSec)}"

    override val chipLabel: String = "FTP test"

    override val shortGoalLabel: String = "FTP test"

    override fun segmentTitle(segment: IntervalSegment): String = when {
        segment.scored -> "20-min FTP test"
        segment.round != null -> "${segment.displayLabel} ${segment.round} of $openerRounds"
        else -> segment.displayLabel
    }

    companion object {
        const val FTP_FACTOR = 0.95
        const val DEFAULT_WARMUP_SEC = 5 * 60
        const val DEFAULT_OPENER_ROUNDS = 3
        const val DEFAULT_OPENER_SEC = 60
        const val DEFAULT_OPENER_RECOVERY_SEC = 60
        const val DEFAULT_SETTLE_SEC = 3 * 60
        const val DEFAULT_SCORED_SEC = 20 * 60
        const val DEFAULT_COOLDOWN_SEC = 5 * 60

        /** Projected FTP becomes visible after 5 minutes of the scored block to avoid early noise. */
        const val PROJECTED_FTP_UNLOCK_SEC = 5 * 60

        /** Maximum cumulative manual pause allowed inside the scored block (15 seconds). */
        const val MAX_MANUAL_PAUSE_MS = 15_000L

        /** Minimum sensor-connected coverage required inside the scored block (95%). */
        const val MIN_SENSOR_COVERAGE = 0.95

        /** First-5-minute "too hot" pacing guard thresholds (with hysteresis so the banner never flickers). */
        const val TOO_HOT_WINDOW_SEC = 5 * 60
        const val TOO_HOT_RATIO = 1.10
        const val TOO_HOT_CLEAR_RATIO = 1.05
        const val TOO_HOT_TRIGGER_SEC = 5
        const val TOO_HOT_CLEAR_SEC = 3

        /** Structured coaching phase for [elapsedInScoredSec] within [scoredDurationSec]. */
        fun phaseAt(elapsedInScoredSec: Int, scoredDurationSec: Int = DEFAULT_SCORED_SEC): FtpTestPhase {
            if (scoredDurationSec <= 0) return FtpTestPhase.HOLD_STEADY
            val progress = elapsedInScoredSec.toDouble() / scoredDurationSec.toDouble()
            return when {
                progress < 0.25 -> FtpTestPhase.SETTLE_IN
                progress < 0.50 -> FtpTestPhase.HOLD_STEADY
                progress < 0.75 -> FtpTestPhase.HALFWAY
                progress < 0.90 -> FtpTestPhase.DIG_IN
                else -> FtpTestPhase.FINAL_PUSH
            }
        }

        /** Calm phase-based pacing prompt for [elapsedInScoredSec] within [scoredDurationSec]. */
        fun pacingPrompt(elapsedInScoredSec: Int, scoredDurationSec: Int = DEFAULT_SCORED_SEC): String {
            val phase = phaseAt(elapsedInScoredSec, scoredDurationSec)
            return "${phase.headline} — ${phase.subline}"
        }
    }
}

/** Progressive coaching phases during the 20-minute scored FTP test block. */
enum class FtpTestPhase(val headline: String, val subline: String) {
    SETTLE_IN("SETTLE IN", "don't go out too hot"),
    HOLD_STEADY("HOLD STEADY", "find your rhythm"),
    HALFWAY("HALFWAY", "stay locked in"),
    DIG_IN("DIG IN", "empty the tank soon"),
    FINAL_PUSH("FINAL PUSH", "everything you've got"),
}

/** Live pacing readout during an active [FtpTestWorkout]. */
data class FtpTestLiveState(
    val inScoredBlock: Boolean,
    val scoredElapsedSec: Int,
    val scoredDurationSec: Int,
    val scoredAvgWatts: Int,
    val live3sWatts: Int,
    val targetWatts: Int?,
    val currentProfileFtp: Int?,
    val projectedFtpWatts: Int?,
    val pacingPrompt: String,
    val manualPauseExceeded: Boolean,
    val tooHotWarningActive: Boolean,
    val phase: FtpTestPhase = FtpTestWorkout.phaseAt(scoredElapsedSec, scoredDurationSec),
) {
    val scoredRemainingSec: Int get() = (scoredDurationSec - scoredElapsedSec).coerceAtLeast(0)
    val inFinalMinute: Boolean get() = inScoredBlock && scoredDurationSec >= 120 && scoredRemainingSec in 1..60
}

/** Final scored outcome of an [FtpTestWorkout] ride. */
data class FtpTestOutcome(
    val status: FtpTestStatus,
    val scoredAvgWatts: Int?,
) {
    val derivedFtpWatts: Int?
        get() = scoredAvgWatts?.takeIf { status == FtpTestStatus.VALID }?.let(FtpTestScorer::derivedFtp)
}

/** Pure scorer for the 20-minute FTP test scored block (never a rolling best across warm-up). */
object FtpTestScorer {
    fun derivedFtp(scoredAvgWatts: Int): Int = (scoredAvgWatts * FtpTestWorkout.FTP_FACTOR).roundToInt()

    fun score(
        samples: List<RideSample>,
        scoredStartSampleSec: Int?,
        scoredEndSampleSec: Int?,
        expectedDurationSec: Int,
        connectedScoredSec: Int,
        cumulativeManualPauseMs: Long,
    ): FtpTestOutcome {
        if (
            scoredStartSampleSec == null ||
            scoredEndSampleSec == null ||
            expectedDurationSec <= 0 ||
            (scoredEndSampleSec - scoredStartSampleSec) < expectedDurationSec
        ) {
            return FtpTestOutcome(FtpTestStatus.ENDED_EARLY, scoredAvgWatts = null)
        }
        if (cumulativeManualPauseMs > FtpTestWorkout.MAX_MANUAL_PAUSE_MS) {
            return FtpTestOutcome(FtpTestStatus.PAUSED_TOO_LONG, scoredAvgWatts = null)
        }
        val coverage = connectedScoredSec.toDouble() / expectedDurationSec.toDouble()
        if (coverage < FtpTestWorkout.MIN_SENSOR_COVERAGE) {
            return FtpTestOutcome(FtpTestStatus.SENSOR_DROPOUT, scoredAvgWatts = null)
        }
        val windowSamples = samples.filter { it.tSec >= scoredStartSampleSec && it.tSec < scoredStartSampleSec + expectedDurationSec }
        if (windowSamples.isEmpty() || windowSamples.size < expectedDurationSec) {
            return FtpTestOutcome(FtpTestStatus.ENDED_EARLY, scoredAvgWatts = null)
        }
        val avg = (windowSamples.sumOf { it.power }.toDouble() / windowSamples.size).roundToInt()
        return FtpTestOutcome(FtpTestStatus.VALID, scoredAvgWatts = avg)
    }
}

/** Shared validation bounds for rider-entered FTP values across Edit Profile and Manual FTP dialog. */
object FtpValidation {
    const val MIN_WATTS = 20
    const val MAX_WATTS = 1_500

    fun isValid(watts: Int): Boolean = watts in MIN_WATTS..MAX_WATTS

    const val ERROR_MESSAGE = "Enter an FTP between $MIN_WATTS and $MAX_WATTS watts"
}
