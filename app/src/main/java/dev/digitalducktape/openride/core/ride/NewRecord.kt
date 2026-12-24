package dev.digitalducktape.openride.core.ride

import kotlin.math.roundToInt

/**
 * A finished class in which the rider beat their best.
 *
 * @property kj what they put out in it.
 * @property overClass kJ more than their best on this class; `null` if that still stands, or this was their first.
 * @property overLength kJ more than their best in any class of this length, likewise.
 */
data class NewRecord(val kj: Double, val overClass: Double?, val overLength: Double?) {
    companion object {
        /** `null` when neither best was beaten by at least the tenth of a kJ the race is told in. */
        fun of(kj: Double, classBest: Double?, lengthBest: Double?): NewRecord? {
            fun over(best: Double?) = best?.let { kj - it }?.takeIf { (it * 10).roundToInt() > 0 }
            return NewRecord(kj, over(classBest), over(lengthBest)).takeIf { it.overClass != null || it.overLength != null }
        }
    }
}
