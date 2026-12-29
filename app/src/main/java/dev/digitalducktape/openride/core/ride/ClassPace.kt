package dev.digitalducktape.openride.core.ride

import dev.digitalducktape.openride.core.data.RideSample

/**
 * The output that counts toward a class: what the rider does while its video moves forward. Riding
 * through an ad, a stall or the cooldown adds nothing, and neither does a stretch played again, so
 * two takes of a class can be compared second by second.
 */
class ClassEffort {
    /** The furthest second of the class reached, or `null` before it has played. */
    var second: Int? = null
        private set
    var joules: Long = 0
        private set

    /** Adds one second of riding at [watts], [classSec] seconds into the class ([RideSample.classSec]). */
    fun add(classSec: Int?, watts: Int) {
        val furthest = second ?: 0
        if (classSec == null || classSec < furthest - JITTER_SEC) return
        second = maxOf(furthest, classSec)
        joules += watts
    }

    private companion object {
        /** The place is an estimate between the player's reports, so it can step back a little. */
        const val JITTER_SEC = 2
    }
}

/** How much output a past ride had by each second of a class: what the next take races. */
class ClassPace private constructor(private val joulesBySecond: LongArray) {

    /** What the ride finished the class with. */
    val finalKj: Double get() = joulesBySecond.last() / 1000.0

    /** Kilojoules the current take is ahead of this one at the same point of the class; negative is behind. */
    fun leadKj(now: LiveAggregates): Double? {
        val second = now.classSec ?: return null
        return now.classOutputKj - joulesBySecond[second.coerceAtMost(joulesBySecond.lastIndex)] / 1000.0
    }

    companion object {
        /** [outputKj] spread evenly over a class of [lengthSec]: all that's known of a ride of another class. */
        fun even(outputKj: Double, lengthSec: Int): ClassPace =
            ClassPace(LongArray(lengthSec.coerceAtLeast(1)) { (outputKj * 1000 * (it + 1) / lengthSec).toLong() })

        /** `null` for a ride that didn't record its place in the class (before schema version 12). */
        fun of(samples: List<RideSample>): ClassPace? {
            val last = samples.maxOfOrNull { it.classSec ?: -1 }?.takeIf { it >= 0 } ?: return null
            val bySecond = LongArray(last + 1)
            val effort = ClassEffort()
            var filled = 0
            for (sample in samples) {
                val before = effort.joules
                effort.add(sample.classSec, sample.power)
                val second = effort.second ?: continue
                // A stretch that was skipped had no output in it.
                while (filled < second) bySecond[filled++] = before
                bySecond[second] = effort.joules
            }
            return ClassPace(bySecond)
        }
    }
}
