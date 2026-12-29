package dev.digitalducktape.openride.core.ride

/** What a stretch of an [IntervalWorkout] asks for. [effort] is out of 10; [cadence] is in rpm. */
enum class IntervalKind(val label: String, val effort: String, val cadence: IntRange) {
    WarmUp("Warm-up", "Easy, building", 85..95),
    Hard("Hard", "8–9 / 10", 90..105),
    Recovery("Recovery", "2–3 / 10", 80..90),
    Cooldown("Cooldown", "Easy", 80..90),
}

/** One stretch of the workout, starting [startSec] in. [round] counts from 1; `null` outside the rounds. */
data class IntervalSegment(val kind: IntervalKind, val round: Int?, val startSec: Int, val durationSec: Int) {
    val endSec: Int get() = startSec + durationSec
}

/** Where the rider is in the workout: the current [segment], what's left of it, and what follows. */
data class IntervalCue(val segment: IntervalSegment, val index: Int, val remainingSec: Int, val next: IntervalSegment?)

/** The sound a second of the workout makes, if any. */
enum class IntervalBeep { Countdown, Change }

/**
 * A structured interval workout: warm-up, [rounds] × (hard + recovery), cooldown. A part of zero
 * seconds is left out. The workout has no clock of its own: a position in it is the ride's elapsed
 * time (plus any skips), so a paused ride pauses the workout too.
 */
data class IntervalWorkout(
    val warmUpSec: Int,
    val rounds: Int,
    val hardSec: Int,
    val recoverySec: Int,
    val cooldownSec: Int,
) {
    val segments: List<IntervalSegment> = buildList {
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

    val totalSec: Int = segments.lastOrNull()?.endSec ?: 0

    /** The cue at [positionSec], or `null` once the workout is complete. */
    fun cueAt(positionSec: Int): IntervalCue? {
        val position = positionSec.coerceAtLeast(0)
        val index = segments.indexOfFirst { position < it.endSec }
        if (index < 0) return null
        val segment = segments[index]
        return IntervalCue(segment, index, segment.endSec - position, segments.getOrNull(index + 1))
    }

    /** Where "skip" goes from [positionSec]: the next segment's start, or the workout's end. */
    fun skipForward(positionSec: Int): Int = cueAt(positionSec)?.segment?.endSec ?: totalSec

    /** Where "back" goes: this segment's start, or the previous one's within its first [RESTART_SEC] seconds. */
    fun skipBack(positionSec: Int): Int {
        val cue = cueAt(positionSec) ?: return segments.lastOrNull()?.startSec ?: 0
        val intoSegment = positionSec - cue.segment.startSec
        return if (intoSegment > RESTART_SEC || cue.index == 0) cue.segment.startSec else segments[cue.index - 1].startSec
    }

    /** Three countdown beeps before each change, then a longer one as the next segment starts (or the workout ends). */
    fun beepAt(positionSec: Int): IntervalBeep? {
        if (positionSec <= 0 || positionSec > totalSec) return null
        val cue = cueAt(positionSec) ?: return IntervalBeep.Change
        return when {
            cue.remainingSec <= COUNTDOWN_SEC -> IntervalBeep.Countdown
            positionSec == cue.segment.startSec -> IntervalBeep.Change
            else -> null
        }
    }

    companion object {
        const val COUNTDOWN_SEC = 3
        const val RESTART_SEC = 5

        /** 45 minutes: 10 warm-up, 4 × (4 hard + 3 recovery), 7 cooldown. */
        val FourByFour = IntervalWorkout(warmUpSec = 600, rounds = 4, hardSec = 240, recoverySec = 180, cooldownSec = 420)
        val OneMinute = IntervalWorkout(warmUpSec = 600, rounds = 8, hardSec = 60, recoverySec = 60, cooldownSec = 300)
        val ThirtyThirty = IntervalWorkout(warmUpSec = 600, rounds = 12, hardSec = 30, recoverySec = 30, cooldownSec = 300)

        val PRESETS: List<Pair<String, IntervalWorkout>> =
            listOf("4 × 4 min" to FourByFour, "8 × 1 min" to OneMinute, "12 × 30 s" to ThirtyThirty)
    }
}
