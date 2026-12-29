package dev.digitalducktape.openride.core.ride

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Audio preferences for guided workouts (intervals and FTP test). */
data class GuidedAudioPrefs(
    val muted: Boolean = false,
)

/** Remembers the last interval workout and audio cue preference, so it's one tap to ride again. */
interface IntervalSettings {
    var workout: IntervalWorkout
    val audioPrefs: StateFlow<GuidedAudioPrefs>
    fun setMuted(muted: Boolean)
}

/** A store that keeps interval and audio settings in memory, for tests. */
class InMemoryIntervalSettings(
    override var workout: IntervalWorkout = IntervalWorkout.FourByFour,
    initialAudio: GuidedAudioPrefs = GuidedAudioPrefs(),
) : IntervalSettings {
    private val _audioPrefs = MutableStateFlow(initialAudio)
    override val audioPrefs: StateFlow<GuidedAudioPrefs> = _audioPrefs.asStateFlow()

    override fun setMuted(muted: Boolean) {
        _audioPrefs.value = _audioPrefs.value.copy(muted = muted)
    }
}

/** The real store: SharedPreferences. The 4 × 4 and countdown beeps until the rider changes them. */
class SharedPrefsIntervalSettings(context: Context) : IntervalSettings {
    private val prefs = context.applicationContext.getSharedPreferences("intervals", Context.MODE_PRIVATE)
    private val _audioPrefs = MutableStateFlow(GuidedAudioPrefs(muted = prefs.getBoolean("audio_muted", false)))
    override val audioPrefs: StateFlow<GuidedAudioPrefs> = _audioPrefs.asStateFlow()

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
    override fun setMuted(muted: Boolean) {
        prefs.edit().putBoolean("audio_muted", muted).apply()
        _audioPrefs.value = _audioPrefs.value.copy(muted = muted)
    }
}
