package dev.digitalducktape.openride.core.ride

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Whether a ride auto-pauses when the rider stops pedaling (PRD #20/T20). One choice for the
 * whole app. On by default, as it always was; a rider who cools down off the bike (or just
 * coasts through a class's stretch segment) can turn it off so the ride and the class keep going.
 */
interface AutoPauseSettings {
    val enabled: StateFlow<Boolean>
    fun set(on: Boolean)
}

/** A store that keeps the choice in memory, for tests. */
class InMemoryAutoPauseSettings(initial: Boolean = true) : AutoPauseSettings {
    private val state = MutableStateFlow(initial)
    override val enabled: StateFlow<Boolean> = state.asStateFlow()
    override fun set(on: Boolean) {
        state.value = on
    }
}

/** The real store: SharedPreferences. On until the rider turns it off. */
class SharedPrefsAutoPauseSettings(context: Context) : AutoPauseSettings {
    private val prefs = context.applicationContext.getSharedPreferences("ride", Context.MODE_PRIVATE)
    private val state = MutableStateFlow(prefs.getBoolean(KEY_AUTO_PAUSE, true))
    override val enabled: StateFlow<Boolean> = state.asStateFlow()

    override fun set(on: Boolean) {
        if (on == state.value) return
        prefs.edit().putBoolean(KEY_AUTO_PAUSE, on).apply()
        state.value = on
    }

    private companion object {
        const val KEY_AUTO_PAUSE = "auto_pause"
    }
}
