package dev.digitalducktape.openride.ui.ride

import dev.digitalducktape.openride.core.data.FtpTestStatus
import dev.digitalducktape.openride.core.data.Ride
import dev.digitalducktape.openride.core.data.RideSample
import dev.digitalducktape.openride.core.ride.BestEffort
import dev.digitalducktape.openride.core.ride.FtpTestScorer
import dev.digitalducktape.openride.core.ride.HeartRateZoneSummary
import dev.digitalducktape.openride.core.ride.HeartRateZones
import dev.digitalducktape.openride.core.ride.NewRecord
import dev.digitalducktape.openride.core.ride.PowerZoneSummary
import dev.digitalducktape.openride.core.ride.PowerZones
import dev.digitalducktape.openride.core.ride.RecordedWorkout
import dev.digitalducktape.openride.core.units.UnitSystem
import dev.digitalducktape.openride.games.session.GameLabels
import dev.digitalducktape.openride.ui.common.TimeFormat
import dev.digitalducktape.openride.ui.designsystem.component.OrStatValue
import dev.digitalducktape.openride.ui.history.RideHistoryMapper
import kotlin.math.roundToInt

/**
 * Everything the Ride summary draws, in one value, gathered from [RideSummaryViewModel]'s flows
 * by `RideSummaryRoute`. [ride] is `null` until it has loaded from Room.
 */
data class RideSummaryUiState(
    val ride: Ride? = null,
    val samples: List<RideSample> = emptyList(),
    /** "Demo · 20 min" for a game ride (#35), else null. */
    val gameBadge: String? = null,
    val gameResults: List<GameLabels.ResultRow> = emptyList(),
    /** Suggested FTP in watts, or `null` for a ride under 20 minutes or one that doesn't beat [currentFtp]. */
    val suggestedFtp: Int? = null,
    val currentFtp: Int? = null,
    val ftpApplied: Boolean = false,
    val ftpApplying: Boolean = false,
    /** Time-in-zone breakdown from the ride's snapshotted max HR, or `null` when unavailable. */
    val hrZoneSummary: HeartRateZoneSummary? = HeartRateZones.summarize(samples, ride?.maxHeartRateBpm),
    /** Time-in-zone breakdown from the ride's snapshotted FTP (or current FTP fallback), or `null` when unavailable. */
    val powerZoneSummary: PowerZoneSummary? = PowerZones.summarize(
        samples,
        effectiveFtpFor(ride, currentFtp),
    ),
    /** Peak rolling-average output efforts (5 s / 1 min / 5 min / 20 min) from the ride's 1 Hz series. */
    val bestEfforts: List<BestEffort> = PowerZones.bestEfforts(samples),
    /** The rider's earlier finished takes of this ride's class, newest first. */
    val earlierTakes: List<Ride> = emptyList(),
    /** Set when this ride's class beat the rider's best. */
    val record: NewRecord? = null,
    val units: UnitSystem = UnitSystem.Imperial,
) {
    /** The tabs to offer: heart rate only when the ride recorded any. */
    val metrics: List<RideMetric> get() = RideMetric.available(samples)

    /** Effective FTP for this ride's summary graph and power-zone breakdown. */
    val effectiveFtp: Int?
        get() = effectiveFtpFor(ride, currentFtp)

    /** The right-hand column shows games, FTP cards, power zones, or best efforts whenever any are available. */
    val hasSideColumn: Boolean
        get() = gameResults.isNotEmpty() ||
            suggestedFtp != null ||
            ride?.ftpTestStatus != null ||
            powerZoneSummary != null ||
            bestEfforts.isNotEmpty()

    /** Derived FTP from a valid guided 20-minute FTP test ride, or null. */
    val ftpTestDerivedFtp: Int?
        get() = ride?.takeIf { it.ftpTestStatus == FtpTestStatus.VALID }
            ?.ftpTestScoredAvgWatts
            ?.let(FtpTestScorer::derivedFtp)

    /** Decoded recorded guided workout (intervals or FTP test) for summary bands & per-rep breakdown. */
    val recordedWorkout: RecordedWorkout? by lazy { RecordedWorkout.decode(ride?.workoutJson) }

    companion object {
        /** Resolves the ride's snapshotted FTP when present, falling back to the rider's current FTP for older rides. */
        fun effectiveFtpFor(ride: Ride?, currentFtp: Int?): Int? =
            ride?.ftpWatts?.takeIf { it > 0 } ?: currentFtp?.takeIf { it > 0 }

        /** The delete confirmation's body (#84): what goes, and that it can't come back. */
        const val DELETE_WARNING =
            "It leaves your history, totals and personal records, along with its graph and any game results. This can't be undone."

        /** Under the FTP suggestion: what it would replace, and where the number comes from. */
        fun ftpBasis(currentFtp: Int?): String =
            (currentFtp?.let { "Up from $it W\n" } ?: "") + "95% of your best 20 minutes"

        /** Calm comparison text for a completed valid 20-minute FTP test (handles drops constructively). */
        fun ftpTestComparison(newFtp: Int, currentFtp: Int?): String = when {
            currentFtp == null || currentFtp <= 0 -> "Sets your 7 power zones for future rides."
            newFtp > currentFtp -> "+${newFtp - currentFtp}\u00A0W vs $currentFtp\u00A0W"
            newFtp < currentFtp -> "Was $currentFtp\u00A0W · zones match today's legs"
            else -> "Matches your current $currentFtp\u00A0W"
        }

        /** Calm explanation when a guided FTP test finished without a valid FTP score. */
        fun ftpTestInvalidReason(status: FtpTestStatus): String = when (status) {
            FtpTestStatus.PAUSED_TOO_LONG -> "Manual pauses during the 20-min block exceeded 15 s. Your ride and totals were saved normally."
            FtpTestStatus.ENDED_EARLY -> "Ended before the full 20-min test block finished. Your ride and totals were saved normally."
            FtpTestStatus.SENSOR_DROPOUT -> "Bike sensor connection dropped during the 20-min test. Your ride and totals were saved normally."
            FtpTestStatus.VALID -> ""
        }

        /** "45:12 · 14.2 mi · 380 kcal", or the output in kJ when the bike gave no calories; then the class's creator. */
        fun subtitle(ride: Ride, units: UnitSystem = UnitSystem.Imperial): String = listOfNotNull(
            TimeFormat.elapsed(ride.durationSec),
            ride.distanceMiles?.let(units::formatDistance),
            ride.calories?.let { "$it kcal" } ?: "%.0f kJ".format(ride.outputKj),
            RideHistoryMapper.classNote(ride),
        ).joinToString(" · ")

        /**
         * How far a finished class fell short of the best of the rider's [earlier] takes of it, in the
         * race's tenths of a kJ, or null when there is nothing to compare or it's a [NewRecord]. Only the
         * output that counts toward the class does, on both sides.
         */
        fun comparison(ride: Ride, earlier: List<Ride>): String? {
            if (ride.classFinished != true) return null
            val output = ride.classOutputKj?.takeIf { it > 0 } ?: return null
            val best = earlier.mapNotNull { it.classOutputKj }.filter { it > 0 }.maxOrNull() ?: return null
            val tenths = ((output - best) * 10).roundToInt()
            return when {
                tenths > 0 -> null
                tenths < 0 -> "%.1f kJ behind your best".format(-tenths / 10.0)
                else -> "Level with your best"
            }
        }

        /** The headline stats for [metric] as the design system's stat values. */
        fun stats(metric: RideMetric, ride: Ride, samples: List<RideSample>): List<OrStatValue> =
            RideMetricStats.stats(metric, ride, samples).map { OrStatValue(it.label, it.value, it.unit) }
    }
}
