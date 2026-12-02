package dev.digitalducktape.openride.ui.profile

import dev.digitalducktape.openride.core.data.Profile
import dev.digitalducktape.openride.core.profile.WeightUnits

/** The Profile tab's derived text, kept out of the composable so it can be unit-tested. */
object ProfileTabLabels {
    private const val METERS_PER_MILE = 1609.344

    /** "185 lb  •  FTP 210W", either part alone, or `null` when neither is set. */
    fun riderDetails(profile: Profile): String? = buildList {
        profile.weightKg?.let { add("${WeightUnits.formatLbs(it)} lb") }
        profile.ftp?.let { add("FTP ${it}W") }
    }.takeIf { it.isNotEmpty() }?.joinToString("  •  ")

    /** The loaded GPX route: "Hill loop  •  12.40 mi" ("Loaded route" when the file has no name). */
    fun routeSummary(name: String?, totalDistanceMeters: Double): String =
        "%s  •  %.2f mi".format(name ?: "Loaded route", totalDistanceMeters / METERS_PER_MILE)

    /** The heart-rate row's value. */
    fun heartRateStrap(paired: Boolean): String = if (paired) "Paired" else "Not paired"

    /** The home-screen row's value. */
    fun homeScreen(isHome: Boolean): String = if (isHome) "On" else "Off"

    /**
     * The Metrics over other apps row's value (#100). Android's permission comes first: without
     * it the switch does nothing, and the ride records in the background either way.
     */
    fun floatingMetrics(enabled: Boolean, permitted: Boolean): String = when {
        !permitted -> "Off. Needs Android's \"display over other apps\""
        enabled -> "On. Live metrics float over other apps"
        else -> "Off"
    }

    /** The Music app row's value: the chosen app, or what happens until one is chosen. */
    fun musicApp(label: String?): String = label ?: "Not chosen. The player's Music button asks"

    /**
     * The Now playing row's value. Off, it names the permission Android will ask for, and
     * what OpenRide does with it, since Android's own wording says "all notifications".
     */
    fun musicControls(on: Boolean): String =
        if (on) "On. Shows what's playing, with controls" else "Off. Needs Notification access; reads only what's playing"

    /** The Import row's value before anything is imported. */
    const val IMPORT_HINT = "Past rides, from a workout-history CSV"

    /** The Import row's value when the picked file isn't the export. */
    const val IMPORT_FAILED = "That isn't a Peloton workout-history CSV"

    /**
     * The Import row's value after an import: "Imported 336 rides  •  2 other workouts skipped",
     * with only the parts that happened. A file that added nothing says why.
     */
    fun importSummary(summary: WorkoutImportSummary): String {
        val skipped = buildList {
            if (summary.alreadyThere > 0) add("${summary.alreadyThere} already here")
            if (summary.otherWorkouts > 0) add("${count(summary.otherWorkouts, "other workout")} skipped")
            if (summary.unreadableRows > 0) add("${summary.unreadableRows} unreadable")
        }
        val head = if (summary.imported > 0) "Imported ${count(summary.imported, "ride")}" else "No new rides"
        return (listOf(head) + skipped).joinToString("  •  ")
    }

    private fun count(n: Int, noun: String): String = if (n == 1) "1 $noun" else "$n ${noun}s"
}
