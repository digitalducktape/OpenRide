package dev.digitalducktape.openride.core.ride

/**
 * What a stretch of a [GuidedWorkout] asks for. [effort] is a human-readable intensity cue;
 * [cadence] is in rpm.
 */
enum class IntervalKind(val label: String, val effort: String, val cadence: IntRange) {
    WarmUp("Warm-up", "Easy, building", 85..95),
    Hard("Hard", "8–9 / 10", 90..105),
    Recovery("Recovery", "2–3 / 10", 80..90),
    Cooldown("Cooldown", "Easy", 80..90),
    Scored("FTP Test", "All-out steady", 85..95),
}

/**
 * One stretch of a [GuidedWorkout], starting [startSec] in.
 * [round] counts from 1 for repeated efforts; `null` outside rounds.
 * [label] optionally overrides [IntervalKind.label] (e.g. "Opener", "Settle").
 * [targetPctFtp] optionally specifies a power target as a fraction of FTP (e.g. `1.0 / 0.95`).
 * [skippable] controls whether Back/Skip may leave this segment (false for a scored FTP block).
 * [scored] marks the segment whose samples are averaged to score an FTP test.
 * [cadenceTarget] optionally overrides [IntervalKind.cadence] (e.g. stepped FTP cooldown).
 * [maxResistancePct] optionally caps resistance for calm cooldown guidance.
 * [gentleCadence] suppresses "too slow" nagging on the cadence frame during recovery/cooldown.
 * [quietTransition] suppresses 3-2-1 countdowns/overlays before entering this segment and uses a soft chime.
 * [effortCue] short focal cue shown above the ride metrics (e.g. "8–9 / 10 · Hard", "Spin it out · max 25%").
 * [blockHeightOverride] optionally sets a custom bar height (0..1) in [IntervalBlocks].
 */
data class IntervalSegment(
    val kind: IntervalKind,
    val round: Int?,
    val startSec: Int,
    val durationSec: Int,
    val label: String? = null,
    val targetPctFtp: Double? = null,
    val skippable: Boolean = true,
    val scored: Boolean = false,
    val cadenceTarget: IntRange? = null,
    val maxResistancePct: Int? = null,
    val gentleCadence: Boolean = false,
    val quietTransition: Boolean = false,
    val effortCue: String? = null,
    val blockHeightOverride: Float? = null,
) {
    val endSec: Int get() = startSec + durationSec
    val displayLabel: String get() = label ?: kind.label
    val effectiveCadence: IntRange get() = cadenceTarget ?: kind.cadence
}

/** Where the rider is in a [GuidedWorkout]: the current [segment], what's left of it, and what follows. */
data class IntervalCue(
    val segment: IntervalSegment,
    val index: Int,
    val remainingSec: Int,
    val next: IntervalSegment?,
)

/** Distinct audio cues a [GuidedWorkout] can trigger on the ride clock. */
enum class IntervalBeep {
    /** 3, 2, 1 seconds before a segment transition. */
    Countdown,
    /** Transition into a hard effort or scored FTP test block. */
    Go,
    /** Transition into recovery, cooldown, or workout completion. */
    EaseOff,
    /** Soft phase-change chime inside a long scored block (Hold steady, Dig in, Final push). */
    PhaseTick,
    /** Halfway checkpoint inside a long scored block. */
    HalfwayTick,
    /** One-minute-remaining checkpoint inside a long scored block. */
    FinalMinuteTick,
    /** At-most-once gentle pacing reminder if starting a scored block too hot. */
    TooHotNudge,
    /** Soft low-volume step-change chime between stepped FTP cooldown stages. */
    CooldownStep,
}

/**
 * Automatic guided-workout transition event for subtle peripheral edge flashes (never emitted on
 * 3-2-1 countdown ticks, manual skips, pause/resume, or the FTP result card).
 */
data class GuidedFlashEvent(
    val id: Long,
    val beep: IntervalBeep,
    val incomingKind: IntervalKind?,
)

/**
 * Any structured workout driven along the ride's elapsed clock (`elapsedSec + intervalOffsetSec`),
 * so pausing the ride pauses the workout too. Shared by custom [IntervalWorkout]s and structured
 * presets such as an FTP test.
 */
sealed interface GuidedWorkout {
    val segments: List<IntervalSegment>
    val totalSec: Int get() = segments.lastOrNull()?.endSec ?: 0

    /** One-line summary for dialogs and goal descriptions (e.g. "4 × 4 min intervals · 45 min"). */
    val summaryLabel: String

    /** Short chip label for Home's goal row (e.g. "4×4", "FTP test"). */
    val chipLabel: String

    /** Compact label for in-ride goal eyebrows (e.g. "45 min workout", "FTP test"). */
    val shortGoalLabel: String

    /** Human-readable title for [segment] in the HUD (e.g. "Hard 2 of 4", "Warm-up"). */
    fun segmentTitle(segment: IntervalSegment): String = segment.displayLabel

    /** The cue at [positionSec], or `null` once the workout is complete. */
    fun cueAt(positionSec: Int): IntervalCue? {
        val position = positionSec.coerceAtLeast(0)
        val index = segments.indexOfFirst { position < it.endSec }
        if (index < 0) return null
        val segment = segments[index]
        return IntervalCue(segment, index, segment.endSec - position, segments.getOrNull(index + 1))
    }

    /** Whether Back/Skip can move from [positionSec]. Non-skippable scored blocks lock skipping. */
    fun canSkipFrom(positionSec: Int): Boolean {
        val cue = cueAt(positionSec) ?: return false
        return cue.segment.skippable
    }

    /** Whether Back can step backwards from [positionSec] (never back into a non-skippable block). */
    fun canSkipBackFrom(positionSec: Int): Boolean {
        val cue = cueAt(positionSec) ?: return segments.lastOrNull()?.skippable == true
        if (!cue.segment.skippable) return false
        val intoSegment = positionSec - cue.segment.startSec
        if (intoSegment > RESTART_SEC || cue.index == 0) return true
        return segments[cue.index - 1].skippable
    }

    /** Where "skip" goes from [positionSec]: the next segment's start, or the workout's end. */
    fun skipForward(positionSec: Int): Int {
        val cue = cueAt(positionSec) ?: return totalSec
        if (!cue.segment.skippable) return positionSec
        return cue.segment.endSec
    }

    /**
     * Where "back" goes: this segment's start, or the previous one's within its first [RESTART_SEC]
     * seconds. Never leaves a non-skippable segment and never jumps back into one.
     */
    fun skipBack(positionSec: Int): Int {
        val cue = cueAt(positionSec) ?: run {
            val last = segments.lastOrNull() ?: return 0
            return if (!last.skippable) positionSec else last.startSec
        }
        if (!cue.segment.skippable) return positionSec
        val intoSegment = positionSec - cue.segment.startSec
        if (intoSegment > RESTART_SEC || cue.index == 0) return cue.segment.startSec
        val previous = segments[cue.index - 1]
        return if (!previous.skippable) cue.segment.startSec else previous.startSec
    }

    /**
     * Audio cue at [positionSec], if any:
     * - Segment start: [IntervalBeep.Go] for hard/scored efforts, [IntervalBeep.EaseOff] for
     *   recovery/cooldown, and [IntervalBeep.EaseOff] when the workout ends
     * - 3, 2, 1 s before each segment change: [IntervalBeep.Countdown]
     * - Long scored segments: [IntervalBeep.FinalMinuteTick] with 60 s left and
     *   [IntervalBeep.HalfwayTick] at midpoint (when strictly longer than 2 min).
     */
    fun beepAt(positionSec: Int): IntervalBeep? {
        if (positionSec <= 0 || positionSec > totalSec) return null
        val cue = cueAt(positionSec) ?: return IntervalBeep.EaseOff
        val segment = cue.segment
        return when {
            positionSec == segment.startSec -> when {
                segment.quietTransition -> IntervalBeep.CooldownStep
                segment.kind in setOf(IntervalKind.Hard, IntervalKind.Scored, IntervalKind.WarmUp) -> IntervalBeep.Go
                else -> IntervalBeep.EaseOff
            }
            cue.remainingSec in 1..COUNTDOWN_SEC && cue.next?.quietTransition != true -> IntervalBeep.Countdown
            segment.scored && segment.durationSec >= SCORED_MARKER_MIN_SEC &&
                cue.remainingSec == FINAL_MINUTE_SEC -> IntervalBeep.FinalMinuteTick
            segment.scored && segment.durationSec > SCORED_MARKER_MIN_SEC &&
                positionSec == segment.startSec + segment.durationSec / 2 -> IntervalBeep.HalfwayTick
            segment.scored && segment.durationSec >= PHASE_CHIME_MIN_SEC &&
                isPhaseChimeBoundary(positionSec - segment.startSec, segment.durationSec) -> IntervalBeep.PhaseTick
            else -> null
        }
    }

    private fun isPhaseChimeBoundary(elapsedInScoredSec: Int, scoredDurationSec: Int): Boolean {
        val quarter = (scoredDurationSec * 0.25).toInt()
        val threeQuarter = (scoredDurationSec * 0.75).toInt()
        val finalPush = (scoredDurationSec * 0.90).toInt()
        return elapsedInScoredSec == quarter ||
            elapsedInScoredSec == threeQuarter ||
            elapsedInScoredSec == finalPush
    }

    companion object {
        const val COUNTDOWN_SEC = 3
        const val RESTART_SEC = 5
        const val SCORED_MARKER_MIN_SEC = 120
        const val PHASE_CHIME_MIN_SEC = 300
        const val FINAL_MINUTE_SEC = 60
    }
}

/**
 * A structured interval workout: warm-up, [rounds] × (hard + recovery), cooldown. A part of zero
 * seconds is left out.
 */
data class IntervalWorkout(
    val warmUpSec: Int,
    val rounds: Int,
    val hardSec: Int,
    val recoverySec: Int,
    val cooldownSec: Int,
) : GuidedWorkout {
    override val segments: List<IntervalSegment> = buildList {
        var start = 0
        fun part(kind: IntervalKind, round: Int?, sec: Int) {
            if (sec <= 0) return
            add(IntervalSegment(kind, round, start, sec))
            start += sec
        }
        part(IntervalKind.WarmUp, null, warmUpSec)
        for (round in 1..rounds) {
            part(IntervalKind.Hard, round, hardSec)
            part(IntervalKind.Recovery, round, recoverySec)
        }
        part(IntervalKind.Cooldown, null, cooldownSec)
    }

    override val summaryLabel: String
        get() = "$rounds × ${formatSegmentLength(hardSec)} intervals · ${formatSegmentLength(totalSec)}"

    override val chipLabel: String
        get() = "$rounds×${formatCompactLength(hardSec)}"

    override val shortGoalLabel: String
        get() = "${formatSegmentLength(totalSec)} workout"

    override fun segmentTitle(segment: IntervalSegment): String =
        segment.round?.let { "${segment.displayLabel} $it of $rounds" } ?: segment.displayLabel

    companion object {
        const val COUNTDOWN_SEC = GuidedWorkout.COUNTDOWN_SEC
        const val RESTART_SEC = GuidedWorkout.RESTART_SEC
        /** 45 minutes: 10 warm-up, 4 × (4 hard + 3 recovery), 7 cooldown. */
        val FourByFour = IntervalWorkout(warmUpSec = 600, rounds = 4, hardSec = 240, recoverySec = 180, cooldownSec = 420)
        val OneMinute = IntervalWorkout(warmUpSec = 600, rounds = 8, hardSec = 60, recoverySec = 60, cooldownSec = 300)
        val ThirtyThirty = IntervalWorkout(warmUpSec = 600, rounds = 12, hardSec = 30, recoverySec = 30, cooldownSec = 300)

        val PRESETS: List<Pair<String, IntervalWorkout>> =
            listOf("4 × 4 min" to FourByFour, "8 × 1 min" to OneMinute, "12 × 30 s" to ThirtyThirty)
    }
}
internal fun formatSegmentLength(sec: Int): String = when {
    sec < 60 -> "$sec s"
    sec % 60 == 0 -> "${sec / 60} min"
    else -> "%d:%02d".format(sec / 60, sec % 60)
}

private fun formatCompactLength(sec: Int): String = when {
    sec < 60 -> "${sec}s"
    sec % 60 == 0 -> "${sec / 60}m"
    else -> "%d:%02d".format(sec / 60, sec % 60)
}
