package dev.digitalducktape.openride.overlay

import android.content.Context
import dev.digitalducktape.openride.ui.floating.FloatingMetricId
import dev.digitalducktape.openride.ui.floating.FloatingMode
import dev.digitalducktape.openride.ui.floating.FloatingScale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The floating metrics overlay's settings (#100), kept between rides: whether it shows at all,
 * and the mode, scale, row of metrics and position the rider last left it in.
 *
 * @param asked the rider has answered the one-time question about allowing the card.
 * @param x the card's left edge in screen pixels, or [UNPLACED] before the rider first moves it.
 * @param width the card's width when the rider put it there, or 0 if not known; see [OverlaySpot].
 */
data class RideOverlayPrefs(
    val enabled: Boolean = true,
    val asked: Boolean = false,
    val mode: FloatingMode = FloatingMode.Compact,
    val scale: Float = FloatingScale.DEFAULT,
    val row: List<FloatingMetricId> = FloatingMetricId.DEFAULT_ROW,
    /** "More stats" open on the full card. */
    val details: Boolean = false,
    /** The app underneath shows through the card. */
    val seeThrough: Boolean = false,
    val x: Int = UNPLACED,
    val y: Int = UNPLACED,
    val width: Int = 0,
    val height: Int = 0,
) {
    /**
     * The saved [OverlaySpot], for a card now [width] x [height]. That size stands in for one
     * saved without its own (by an earlier version), and the unplaced corner for a card never moved.
     */
    fun spot(unplacedX: Int, unplacedY: Int, width: Int, height: Int): OverlaySpot = when {
        x == UNPLACED || y == UNPLACED -> OverlaySpot(unplacedX, unplacedY, width, height)
        this.width <= 0 || this.height <= 0 -> OverlaySpot(x, y, width, height)
        else -> OverlaySpot(x, y, this.width, this.height)
    }

    /** Ask once, and only a rider who still needs Android's permission and hasn't turned the card off. */
    fun shouldAsk(permitted: Boolean): Boolean = enabled && !asked && !permitted

    companion object {
        const val UNPLACED = Int.MIN_VALUE
    }
}

/** Where [RideOverlayPrefs] live. */
interface RideOverlaySettings {
    val prefs: StateFlow<RideOverlayPrefs>
    fun update(transform: (RideOverlayPrefs) -> RideOverlayPrefs)
}

/** A store that keeps its settings in memory, for tests. */
class InMemoryRideOverlaySettings(initial: RideOverlayPrefs = RideOverlayPrefs()) : RideOverlaySettings {
    private val state = MutableStateFlow(initial)
    override val prefs: StateFlow<RideOverlayPrefs> = state.asStateFlow()
    override fun update(transform: (RideOverlayPrefs) -> RideOverlayPrefs) {
        state.value = transform(state.value)
    }
}

/** The real store: SharedPreferences, so the card comes back where the rider left it. */
class SharedPrefsRideOverlaySettings(context: Context) : RideOverlaySettings {
    private val store = context.applicationContext.getSharedPreferences("ride_overlay", Context.MODE_PRIVATE)
    private val state = MutableStateFlow(read())
    override val prefs: StateFlow<RideOverlayPrefs> = state.asStateFlow()

    override fun update(transform: (RideOverlayPrefs) -> RideOverlayPrefs) {
        val next = transform(state.value)
        if (next == state.value) return
        store.edit()
            .putBoolean(KEY_ENABLED, next.enabled)
            .putBoolean(KEY_ASKED, next.asked)
            .putString(KEY_MODE, next.mode.name)
            .putFloat(KEY_SCALE, next.scale)
            .putString(KEY_ROW, FloatingMetricId.encode(next.row))
            .putBoolean(KEY_DETAILS, next.details)
            .putBoolean(KEY_SEE_THROUGH, next.seeThrough)
            .putInt(KEY_X, next.x)
            .putInt(KEY_Y, next.y)
            .putInt(KEY_WIDTH, next.width)
            .putInt(KEY_HEIGHT, next.height)
            .apply()
        state.value = next
    }

    private fun read() = RideOverlayPrefs(
        enabled = store.getBoolean(KEY_ENABLED, true),
        asked = store.getBoolean(KEY_ASKED, false),
        mode = enumOr(store.getString(KEY_MODE, null), FloatingMode.Compact),
        scale = FloatingScale.clamp(store.getFloat(KEY_SCALE, FloatingScale.DEFAULT)),
        row = FloatingMetricId.decode(store.getString(KEY_ROW, null)),
        details = store.getBoolean(KEY_DETAILS, false),
        seeThrough = store.getBoolean(KEY_SEE_THROUGH, false),
        x = store.getInt(KEY_X, RideOverlayPrefs.UNPLACED),
        y = store.getInt(KEY_Y, RideOverlayPrefs.UNPLACED),
        width = store.getInt(KEY_WIDTH, 0),
        height = store.getInt(KEY_HEIGHT, 0),
    )

    private inline fun <reified E : Enum<E>> enumOr(name: String?, default: E): E =
        enumValues<E>().firstOrNull { it.name == name } ?: default

    private companion object {
        const val KEY_ENABLED = "enabled"
        const val KEY_ASKED = "asked"
        const val KEY_MODE = "mode"
        const val KEY_SCALE = "scale"
        const val KEY_ROW = "row"
        const val KEY_DETAILS = "details"
        const val KEY_SEE_THROUGH = "see_through"
        const val KEY_X = "x"
        const val KEY_Y = "y"
        const val KEY_WIDTH = "width"
        const val KEY_HEIGHT = "height"
    }
}
