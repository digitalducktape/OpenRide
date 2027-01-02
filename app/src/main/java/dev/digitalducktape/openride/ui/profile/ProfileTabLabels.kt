package dev.digitalducktape.openride.ui.profile

import dev.digitalducktape.openride.core.data.Profile
import dev.digitalducktape.openride.core.ride.HeartRateZones
import dev.digitalducktape.openride.core.units.UnitSystem
import java.time.Year

/** The Settings tab's derived text, kept out of the composable so it can be unit-tested. */
object ProfileTabLabels {

    /**
     * "185 lb  •  FTP 210W  •  Max HR 180 (est.)" (or any subset), or `null` when none is set.
     * Kept short: a second line would push the Settings page past the screen.
     */
    fun riderDetails(
        profile: Profile,
        units: UnitSystem = UnitSystem.Imperial,
        currentYear: Int = Year.now().value,
    ): String? = buildList {
        profile.weightKg?.let { add("${units.formatWeight(it)} ${units.weightUnit}") }
        profile.ftp?.let { add("FTP ${it}W") }
        val customMaxHr = profile.maxHeartRateBpm?.takeIf(HeartRateZones::isValidMaxHeartRate)
        if (customMaxHr != null) {
            add("Max HR $customMaxHr")
        } else {
            profile.birthYear?.let { HeartRateZones.estimateMaxHeartRateBpm(it, currentYear) }?.let { est ->
                add("Max HR $est (est.)")
            }
        }
    }.takeIf { it.isNotEmpty() }?.joinToString("  •  ")

    /** The loaded GPX route: "Hill loop  •  12.40 mi" ("Loaded route" when the file has no name). */
    fun routeSummary(name: String?, totalDistanceMeters: Double, units: UnitSystem = UnitSystem.Imperial): String =
        "%s  •  %.2f %s".format(name ?: "Loaded route", units.distanceFromMeters(totalDistanceMeters), units.distanceUnit)

    /** The Units row's value: what the rider reads in ("mi  •  mph  •  lb"). */
    fun units(units: UnitSystem): String = "${units.distanceUnit}  •  ${units.speedUnit}  •  ${units.weightUnit}"

    /** The sensors & heart-rate row's value (managed in Grupetto over local DirCon). */
    fun sensorsAndHeartRate(heartRateBpm: Int?, grupettoInstalled: Boolean = true): String = when {
        heartRateBpm != null -> "Live HR · $heartRateBpm bpm  •  Managed in Grupetto"
        grupettoInstalled -> "Managed in Grupetto"
        else -> "Install Grupetto for bike & HR data"
    }

    /** The Reset PRs row's value: what the rider keeps, or that there's nothing to reset. */
    fun resetPrs(hasPrs: Boolean): String = if (hasPrs) "Start fresh. Your rides stay" else "No PRs right now. Your next ride sets them"

    /** The Auto-pause row's value: what happens when the rider stops pedaling. */
    fun autoPause(on: Boolean): String =
        if (on) "On. Stop pedaling and the ride pauses" else "Off. The ride and class keep going"

    /** The Music app row's value: the chosen app, or that none is yet. */
    fun musicApp(label: String?): String = label ?: "Not chosen yet"

    /** The Advanced row's value: what's in there, or the loaded route. */
    fun advancedSummary(totalDistanceMeters: Double?, units: UnitSystem = UnitSystem.Imperial): String =
        if (totalDistanceMeters == null) "Routes, backup, privacy"
        else "Route loaded · %.1f %s".format(units.distanceFromMeters(totalDistanceMeters), units.distanceUnit)

    /** The Import row's value before anything is imported. */
    const val IMPORT_HINT = "From a workout-history CSV"

    /** The Restore row's value when the tablet has no app to pick a file with, as on the Bike+. */
    const val NO_FILE_BROWSER = "No file browser on this tablet"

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
