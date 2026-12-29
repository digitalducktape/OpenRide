package dev.digitalducktape.openride.core.content

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Whether a YouTube class starts with its captions hidden. On by default (rider's ask, 2026-12-23):
 * they cover the class. The class WebView keeps no storage between rides, so YouTube's own CC
 * button doesn't stick; a rider who wants captions every time turns this off once, which leaves
 * them to YouTube. The CC button still works mid-class either way.
 */
interface ClassCaptionsSettings {
    val hidden: StateFlow<Boolean>
    fun set(hide: Boolean)
}

/** A store that keeps the choice in memory, for tests. */
class InMemoryClassCaptionsSettings(initial: Boolean = true) : ClassCaptionsSettings {
    private val state = MutableStateFlow(initial)
    override val hidden: StateFlow<Boolean> = state.asStateFlow()
    override fun set(hide: Boolean) {
        state.value = hide
    }
}

/** The real store: SharedPreferences. Captions stay hidden until the rider asks for them. */
class SharedPrefsClassCaptionsSettings(context: Context) : ClassCaptionsSettings {
    private val prefs = context.applicationContext.getSharedPreferences("classes", Context.MODE_PRIVATE)
    private val state = MutableStateFlow(prefs.getBoolean(KEY_HIDE_CAPTIONS, true))
    override val hidden: StateFlow<Boolean> = state.asStateFlow()

    override fun set(hide: Boolean) {
        if (hide == state.value) return
        prefs.edit().putBoolean(KEY_HIDE_CAPTIONS, hide).apply()
        state.value = hide
    }

    private companion object {
        const val KEY_HIDE_CAPTIONS = "hide_captions"
    }
}
