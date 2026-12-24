package dev.digitalducktape.openride.core.ride

/** Who is in a [ClassRace], in the order they line up while level. */
enum class Racer {
    /** The rider's best finished class of this one's length, ridden at an even pace. */
    LENGTH_BEST,

    /** The rider's best finished take of this very class, or Just Ride of the same time, second by second. */
    THIS_CLASS,
    YOU,
}

/**
 * Where a [ClassRace] stands.
 *
 * @param order the racers, first place first.
 * @param kj what each has at this second of the class.
 * @param finalKj what each past ride finished the class with: the number to beat by the end.
 * @param gaining whether the rider is closing on [target], or pulling clear of it when in front.
 * @param lengthCounts whether this ride can be the rider's best of its length.
 * @param oldBests what the rider's bests were before they reset their PRs.
 * @param passes how many passes worth celebrating there have been; one more means one just happened.
 */
data class RaceStandings(
    val order: List<Racer>,
    val kj: Map<Racer, Double>,
    val finalKj: Map<Racer, Double>,
    val gaining: Boolean = false,
    val passes: Int = 0,
    val lengthCounts: Boolean = true,
    val oldBests: Map<Racer, Double> = emptyMap(),
) {
    /** Whether there is anyone to race; after a reset there may be only a record to set. */
    val racing: Boolean get() = order.size > 1

    /** The racer just ahead of the rider, or just behind when nobody is ahead. */
    val target: Racer get() = order[if (leading) 1 else order.indexOf(Racer.YOU) - 1]
    val leading: Boolean get() = order.first() == Racer.YOU

    /** What the rider has beaten if the class ends here. A take that is also the length's best races once. */
    val record: NewRecord?
        get() {
            val classBest = finalKj[Racer.THIS_CLASS]
            return NewRecord.of(
                kj.getValue(Racer.YOU), classBest, (finalKj[Racer.LENGTH_BEST] ?: classBest).takeIf { lengthCounts },
                oldBests[Racer.THIS_CLASS], oldBests[Racer.LENGTH_BEST].takeIf { lengthCounts },
            )
        }

    fun leads(racer: Racer): Boolean = order.indexOf(Racer.YOU) < order.indexOf(racer)

    /** Kilojoules [racer] is ahead of the rider; negative is behind. */
    fun gapKj(racer: Racer): Double = kj.getValue(racer) - kj.getValue(Racer.YOU)
}

/** A class or timed Just Ride against the rider's own past ones. Fed one [LiveAggregates] a second. */
class ClassRace(
    private val rivals: Map<Racer, ClassPace>,
    private val lengthCounts: Boolean = true,
    private val oldBests: Map<Racer, Double> = emptyMap(),
) {
    private val finalKj = rivals.mapValues { it.value.finalKj }
    private var standings: RaceStandings? = null
    private var tick = 0
    private var outOfOrderSec = 0
    private val aheadSince = mutableMapOf<Racer, Int>()
    private val recent = ArrayDeque<Map<Racer, Double>>()

    /** The standings after another second, or `null` before the class plays and with nobody to race nor a record to set again. */
    fun tick(now: LiveAggregates): RaceStandings? {
        val leads = rivals.mapValues { (_, pace) -> pace.leadKj(now) ?: return null }
        if (leads.isEmpty() && (oldBests.isEmpty() || now.classSec == null)) return null
        val kj = leads.mapValues { now.classOutputKj - it.value } + (Racer.YOU to now.classOutputKj)
        tick++
        recent.addLast(leads)
        if (recent.size > GAIN_WINDOW_SEC + 1) recent.removeFirst()

        val last = standings
        val byOutput = (last?.order ?: Racer.entries.filter { it in kj }).sortedByDescending { kj.getValue(it) }
        outOfOrderSec = if (last == null || byOutput == last.order) 0 else outOfOrderSec + 1
        // A lead has to last before anyone changes places, or two level riders would flicker.
        val order = if (last == null || outOfOrderSec > HOLD_SEC) byOutput else last.order
        val moved = RaceStandings(order, kj, finalKj, passes = last?.passes ?: 0, lengthCounts = lengthCounts, oldBests = oldBests)
        val passed = rivals.keys.filter { moved.leads(it) && last?.leads(it) == false }
        val earned = passed.any { tick - aheadSince.getValue(it) >= CHASE_SEC }
        rivals.keys.forEach { if (moved.leads(it)) aheadSince.remove(it) else aheadSince.getOrPut(it) { tick } }

        return moved.copy(
            gaining = gaining(moved, was = last?.gaining == true),
            passes = moved.passes + if (earned) 1 else 0,
        ).also { standings = it }
    }

    private fun gaining(now: RaceStandings, was: Boolean): Boolean {
        if (!now.racing || recent.size <= GAIN_WINDOW_SEC || (now.leading && -now.gapKj(now.target) > CLEAR_KJ)) return false
        val gained = recent.last().getValue(now.target) - recent.first().getValue(now.target)
        return gained > if (was) 0.0 else GAIN_WATTS * GAIN_WINDOW_SEC / 1000.0
    }

    private companion object {
        const val HOLD_SEC = 2

        /** A pass counts for more after chasing this long; swapping places back and forth doesn't. */
        const val CHASE_SEC = 20

        const val GAIN_WINDOW_SEC = 5
        const val GAIN_WATTS = 10

        /** This far in front the race is won for now, and there's nothing left to urge the rider to. */
        const val CLEAR_KJ = 5.0
    }
}
