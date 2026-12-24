package dev.digitalducktape.openride.core.ride

import android.content.Context
import androidx.core.content.edit
import kotlin.math.abs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** What Joule is happy about, in two short lines. */
data class Cheer(val title: String, val line: String, val mood: Mood = Mood.HAPPY) {
    enum class Mood {
        HAPPY,

        /** The rider's best is within reach, and he can hardly stand it. */
        EAGER,

        /** The rider has passed it, and the bowl runs over. */
        WILD,
    }
}

/**
 * Joule's bowl. A piece of kibble is a kilojoule.
 *
 * @param full 1 is up to the rim, and over it the bowl runs over.
 * @param kj the ride's output so far.
 * @param bigger whether the bowl has run over before, and he has found a bigger one.
 */
data class Bowl(val full: Float, val kj: Int, val bigger: Boolean = false)

/** A second of the ride, as far as Joule is concerned. */
data class JouleNews(val bowl: Bowl, val cheer: Cheer? = null)

/** A past ride of the rider's own to beat, and what it is called: "30 min", "Just Ride". */
data class Best(val kj: Double, val name: String)

/**
 * When Joule cheers on a ride for [goal]: halfway, with five minutes left, and at the goal, or
 * without one at every 100 kJ. Few enough to look forward to: one that would come too close to
 * another is skipped, and none is made up for later.
 *
 * A bowl filled to the rim is the next of the rider's [bests] to beat, or else the goal. He can't sit still when
 * they are about to pass a best, or when they do. Falling short is never mentioned.
 *
 * @param routine whether he cheers for anything but the bests. During a class he doesn't.
 */
class JouleCheers(private val goal: RideGoal, bests: List<Best> = emptyList(), private val routine: Boolean = true) {
    // Two that are nearly level are passed together.
    private val bests = bests.sortedBy { it.kj }.let { all -> all.filterIndexed { i, best -> all.drop(i + 1).none { it.kj - best.kj < NEAR_KJ } } }
    private var before: Pair<Int, Double>? = null
    private var lastSec: Int? = null
    private var outputCheers = 0

    /** The ride as it stands each second. The first one only says where it already was, on a screen that is opened again. */
    fun tick(sec: Int, kj: Double): JouleNews {
        val (secBefore, kjBefore) = before ?: (sec to kj)
        before = sec to kj
        val cheer = chase(sec, kjBefore, kj) ?: if (routine) milestone(sec, secBefore, kj, kjBefore) else null
        if (cheer != null) lastSec = sec
        // The bowl that a best filled is the one that runs over.
        return JouleNews(bowl(sec, kj, passed = if (cheer?.mood == Cheer.Mood.WILD) kjBefore else kj), cheer)
    }

    private fun bowl(sec: Int, kj: Double, passed: Double): Bowl {
        val best = bests.firstOrNull { passed <= it.kj } ?: bests.lastOrNull()
        val full = when {
            best != null -> if (kj > best.kj) RUNS_OVER else kj / best.kj
            goal is RideGoal.Duration -> sec.toDouble() / goal.targetSec.coerceAtLeast(1)
            goal is RideGoal.Output -> kj / goal.targetKj.coerceAtLeast(1.0)
            else -> kj / 400
        }
        return Bowl(full.coerceAtMost(RUNS_OVER).toFloat(), kj.toInt(), bigger = best != null && bests.first().kj < best.kj && passed > bests.first().kj)
    }

    private fun since(sec: Int): Int = lastSec?.let { sec - it } ?: Int.MAX_VALUE

    private fun chase(sec: Int, kjBefore: Double, kj: Double): Cheer? {
        val left = ((goal as? RideGoal.Duration)?.targetSec ?: return null) - sec
        // The end has a celebration of its own.
        if (left < VISIT_SEC || since(sec) < VISIT_SEC) return null
        val best = bests.firstOrNull { kjBefore <= it.kj } ?: return null
        val near = best.kj - NEAR_KJ
        return when {
            kj > best.kj -> Cheer("${best.name} record!", if (best == bests.last() && bests.size > 1) "Kibble flood!" else "We need a bigger bowl!", Cheer.Mood.WILD)
            // Only with the time to make it, at the pace of the ride so far.
            kjBefore < near && kj >= near && kj / sec * left > NEAR_KJ && since(sec) > QUIET_SEC ->
                Cheer("${NEAR_KJ.toInt()} kJ to go!", "Go get your ${best.name} best!", Cheer.Mood.EAGER)
            else -> null
        }
    }

    private fun milestone(sec: Int, secBefore: Int, kj: Double, kjBefore: Double): Cheer? {
        fun reached(mark: Int) = secBefore < mark && sec >= mark
        fun reached(mark: Double) = kjBefore < mark && kj >= mark
        return when (goal) {
            RideGoal.None -> output(sec, kjBefore, kj, most = 4)
            is RideGoal.Duration -> {
                val target = goal.targetSec
                when {
                    target <= 0 -> null
                    reached(target) -> GOAL
                    since(sec) < VISIT_SEC -> null
                    // With a best to chase, the last minutes belong to that.
                    bests.isEmpty() && target >= 20 * 60 && reached(target - GAP_SEC) -> Cheer("5 minutes left!", "Ears up, here we go.")
                    target >= 2 * GAP_SEC && reached(target / 2) -> HALFWAY
                    listOf(target / 2, target - GAP_SEC, target).any { abs(it - sec) < GAP_SEC } -> null
                    else -> output(sec, kjBefore, kj, most = 1)
                }
            }
            is RideGoal.Output -> when {
                goal.targetKj <= 0 -> null
                reached(goal.targetKj) -> GOAL
                goal.targetKj >= 100 && reached(goal.targetKj / 2) -> HALFWAY
                else -> null
            }
        }
    }

    private fun output(sec: Int, kjBefore: Double, kj: Double, most: Int): Cheer? {
        val hundreds = (kj / 100).toInt()
        if (hundreds <= (kjBefore / 100).toInt() || outputCheers == most || since(sec) < GAP_SEC) return null
        val line = when (outputCheers++) {
            0 -> "That's ${hundreds * 100},000 of me!"
            1 -> "That's quite a pile."
            2 -> "Holy kibble!"
            else -> "That's dinner!"
        }
        return Cheer("${hundreds * 100} kJ!", line)
    }

    private companion object {
        const val GAP_SEC = 5 * 60
        const val QUIET_SEC = 45

        /** A cheer is over in less. */
        const val VISIT_SEC = 8

        /** About a minute away for most riders: soon enough to go for it. */
        const val NEAR_KJ = 10.0
        const val RUNS_OVER = 1.2
        val HALFWAY = Cheer("Halfway!", "I'll guard the snacks.")
        val GOAL = Cheer("You did it!", "Good human!")
    }
}

/** Whether Joule comes along on Just Rides, and whether the rider knows his name yet. */
interface JouleSettings {
    val enabled: StateFlow<Boolean>
    fun set(on: Boolean)

    /** Whether he should say who he is as this ride starts. True for the first few rides. */
    fun introduce(): Boolean
}

/** A store that keeps it in memory, for tests. */
class InMemoryJouleSettings(initial: Boolean = true) : JouleSettings {
    private val state = MutableStateFlow(initial)
    override val enabled: StateFlow<Boolean> = state.asStateFlow()
    override fun set(on: Boolean) {
        state.value = on
    }
    override fun introduce(): Boolean = false
}

/** The real store: SharedPreferences. On until the rider turns it off. */
class SharedPrefsJouleSettings(context: Context) : JouleSettings {
    private val prefs = context.applicationContext.getSharedPreferences("ride", Context.MODE_PRIVATE)
    private val state = MutableStateFlow(prefs.getBoolean(KEY_JOULE, true))
    override val enabled: StateFlow<Boolean> = state.asStateFlow()

    override fun set(on: Boolean) {
        prefs.edit { putBoolean(KEY_JOULE, on) }
        state.value = on
    }

    override fun introduce(): Boolean {
        val met = prefs.getInt(KEY_MET, 0)
        if (met < INTRODUCTIONS) prefs.edit { putInt(KEY_MET, met + 1) }
        return met < INTRODUCTIONS
    }

    private companion object {
        const val KEY_JOULE = "joule"
        const val KEY_MET = "joule_met"
        const val INTRODUCTIONS = 3
    }
}
