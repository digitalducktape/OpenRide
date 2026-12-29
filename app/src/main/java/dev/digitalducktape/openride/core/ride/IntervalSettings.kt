package dev.digitalducktape.openride.core.ride

import android.content.Context

/** Remembers the last interval workout the rider set up, so it's one tap to ride it again. */
interface IntervalSettings {
    var workout: IntervalWorkout
}

/** A store that keeps the workout in memory, for tests. */
class InMemoryIntervalSettings(override var workout: IntervalWorkout = IntervalWorkout.FourByFour) : IntervalSettings

/** The real store: SharedPreferences. The 4 × 4 until the rider changes it. */
class SharedPrefsIntervalSettings(context: Context) : IntervalSettings {
    private val prefs = context.applicationContext.getSharedPreferences("intervals", Context.MODE_PRIVATE)

    override var workout: IntervalWorkout
        get() = IntervalWorkout.FourByFour.let {
            IntervalWorkout(
                warmUpSec = prefs.getInt("warm_up", it.warmUpSec),
                rounds = prefs.getInt("rounds", it.rounds),
                hardSec = prefs.getInt("hard", it.hardSec),
                recoverySec = prefs.getInt("recovery", it.recoverySec),
                cooldownSec = prefs.getInt("cooldown", it.cooldownSec),
            )
        }
        set(value) = prefs.edit()
            .putInt("warm_up", value.warmUpSec)
            .putInt("rounds", value.rounds)
            .putInt("hard", value.hardSec)
            .putInt("recovery", value.recoverySec)
            .putInt("cooldown", value.cooldownSec)
            .apply()
}
