package dev.digitalducktape.openride.core.units

import android.content.Context
import dev.digitalducktape.openride.core.profile.WeightUnits
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The units the rider reads (#103): miles, mph and pounds, or kilometres, km/h and kilograms.
 * Display only: the ride counts and stores distance in miles and the database keeps kilograms,
 * so history, exports and the games are the same whichever the rider picks.
 */
enum class UnitSystem(
    val distanceUnit: String,
    val speedUnit: String,
    val weightUnit: String,
) {
    Imperial("mi", "mph", "lb"),
    Metric("km", "km/h", "kg"),
    ;

    /** A distance ridden in miles, in this system's unit. */
    fun distance(miles: Double): Double = if (this == Metric) miles * KM_PER_MILE else miles

    /** A distance in miles, formatted with its unit for display ("8.4 mi", "13.5 km"). */
    fun formatDistance(miles: Double): String = "${formatDistanceValue(miles)} $distanceUnit"

    /** A distance in miles as a formatted number without its unit ("8.4", "13.5"), for stat tiles. */
    fun formatDistanceValue(miles: Double): String = "%.1f".format(distance(miles))

    /** A distance in metres (routes), in this system's unit. */
    fun distanceFromMeters(meters: Double): Double = distance(meters / METERS_PER_MILE)

    /** A speed in mph, in this system's unit. */
    fun speed(mph: Double): Double = if (this == Metric) mph * KM_PER_MILE else mph

    /** A weight for display and the form's prefill, to a tenth without a trailing ".0" ("185", "83.9"). */
    fun formatWeight(kg: Double): String = when (this) {
        Imperial -> WeightUnits.formatLbs(kg)
        Metric -> tenths(kg)
    }

    /** A weight the rider typed in this system's unit, as kilograms. */
    fun weightToKg(entered: Double): Double = when (this) {
        Imperial -> WeightUnits.lbsToKg(entered)
        Metric -> entered
    }

    companion object {
        const val METERS_PER_MILE = 1609.344
        const val KM_PER_MILE = METERS_PER_MILE / 1000.0

        fun milesToMeters(miles: Double): Double = miles * METERS_PER_MILE

        fun kmToMiles(km: Double): Double = km / KM_PER_MILE

        private fun tenths(value: Double): String {
            val t = (value * 10).roundToInt()
            return if (t % 10 == 0) "${t / 10}" else "${t / 10}.${t % 10}"
        }
    }
}

/** Where the rider's [UnitSystem] lives: one choice for the whole app, not per rider. */
interface UnitsSettings {
    val system: StateFlow<UnitSystem>
    fun set(value: UnitSystem)
}

/** A store that keeps the choice in memory, for tests. */
class InMemoryUnitsSettings(initial: UnitSystem = UnitSystem.Imperial) : UnitsSettings {
    private val state = MutableStateFlow(initial)
    override val system: StateFlow<UnitSystem> = state.asStateFlow()
    override fun set(value: UnitSystem) {
        state.value = value
    }
}

/** The real store: SharedPreferences. Imperial until the rider picks, as before #103. */
class SharedPrefsUnitsSettings(context: Context) : UnitsSettings {
    private val prefs = context.applicationContext.getSharedPreferences("units", Context.MODE_PRIVATE)
    private val state = MutableStateFlow(read())
    override val system: StateFlow<UnitSystem> = state.asStateFlow()

    override fun set(value: UnitSystem) {
        if (value == state.value) return
        prefs.edit().putString(KEY_SYSTEM, value.name).apply()
        state.value = value
    }

    private fun read(): UnitSystem =
        prefs.getString(KEY_SYSTEM, null)
            ?.let { saved -> UnitSystem.entries.firstOrNull { it.name == saved } }
            ?: UnitSystem.Imperial

    private companion object {
        const val KEY_SYSTEM = "system"
    }
}
