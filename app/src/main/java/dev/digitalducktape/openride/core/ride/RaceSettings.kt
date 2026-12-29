package dev.digitalducktape.openride.core.ride

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Whether the class player hides the race against the rider's own best. Shown until they hide it. */
interface RaceSettings {
    val hidden: StateFlow<Boolean>
    fun set(hide: Boolean)
}

/** The real store: SharedPreferences, so a rider who hides the race doesn't meet it again every class. */
class SharedPrefsRaceSettings(context: Context) : RaceSettings {
    private val prefs = context.applicationContext.getSharedPreferences("classes", Context.MODE_PRIVATE)
    private val state = MutableStateFlow(prefs.getBoolean(KEY_HIDE_RACE, false))
    override val hidden: StateFlow<Boolean> = state.asStateFlow()

    override fun set(hide: Boolean) {
        prefs.edit().putBoolean(KEY_HIDE_RACE, hide).apply()
        state.value = hide
    }

    private companion object {
        const val KEY_HIDE_RACE = "hide_race"
    }
}
