package dev.digitalducktape.openride.core.ride

import kotlin.math.roundToInt

/**
 * A finished class in which the rider beat their best.
 *
 * @property kj what they put out in it.
 * @property overClass kJ more than their best on this class; `null` if that still stands, or this was their first.
 * @property overLength kJ more than their best in any class of this length, likewise.
 *   Either is all of [kj] for the first ride back after a reset, where there was a best before it.
 * @property bestEver whether nothing the rider has ever done at this length beats it, reset or not.
 */
data class NewRecord(val kj: Double, val overClass: Double?, val overLength: Double?, val bestEver: Boolean = true) {
    companion object {
        /**
         * `null` when neither best was beaten by at least the tenth of a kJ the race is told in.
         *
         * @param oldClassBest the best on this class from before the rider reset their PRs, and [oldLengthBest]
         *   likewise: with nothing since, they have a record to set again.
         */
        fun of(kj: Double, classBest: Double?, lengthBest: Double?, oldClassBest: Double? = null, oldLengthBest: Double? = null): NewRecord? {
            fun over(best: Double?, old: Double?) = (best ?: old?.let { 0.0 })?.let { kj - it }?.takeIf { (it * 10).roundToInt() > 0 }
            return NewRecord(kj, over(classBest, oldClassBest), over(lengthBest, oldLengthBest), bestEver = oldLengthBest == null || kj > oldLengthBest)
                .takeIf { it.overClass != null || it.overLength != null }
        }
    }
}
