package dev.digitalducktape.openride.ui.ride

import dev.digitalducktape.openride.core.data.Ride
import dev.digitalducktape.openride.core.data.RideSample
import dev.digitalducktape.openride.core.ride.HeartRateZoneSummary
import dev.digitalducktape.openride.core.ride.HeartRateZones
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
    /** Time-in-zone breakdown from the ride's snapshotted max HR, or `null` when unavailable. */
    val hrZoneSummary: HeartRateZoneSummary? = HeartRateZones.summarize(samples, ride?.maxHeartRateBpm),
    /** The rider's earlier finished takes of this ride's class, newest first. */
    val earlierTakes: List<Ride> = emptyList(),
) {
    /** The tabs to offer: heart rate only when the ride recorded any. */
    val metrics: List<RideMetric> get() = RideMetric.available(samples)

    /** The right-hand column (games, FTP suggestion) only shows when it has something. */
    val hasSideColumn: Boolean get() = gameResults.isNotEmpty() || suggestedFtp != null

    companion object {
        /** The delete confirmation's body (#84): what goes, and that it can't come back. */
        const val DELETE_WARNING =
            "It leaves your history, totals and personal records, along with its graph and any game results. This can't be undone."

        /** Under the FTP suggestion: what it would replace, and where the number comes from. */
        fun ftpBasis(currentFtp: Int?): String =
            (currentFtp?.let { "Up from $it W\n" } ?: "") + "95% of your best 20 minutes"

        /** "45:12 · 380 kcal", or the output in kJ when the bike gave no calories; then the class's creator. */
        fun subtitle(ride: Ride): String = listOfNotNull(
            TimeFormat.elapsed(ride.durationSec),
            ride.calories?.let { "$it kcal" } ?: "%.0f kJ".format(ride.outputKj),
            RideHistoryMapper.classNote(ride),
        ).joinToString(" · ")

        /**
         * How a finished class went against the rider's [earlier] takes of it (newest first), or null
         * when there is nothing to compare. Only the output within the class counts, on both sides.
         */
        fun comparison(ride: Ride, earlier: List<Ride>): String? {
            if (ride.classFinished != true) return null
            val output = ride.classOutputKj?.roundToInt()?.takeIf { it > 0 } ?: return null
            val before = earlier.mapNotNull { it.classOutputKj?.roundToInt() }.filter { it > 0 }
            val change = output - (before.firstOrNull() ?: return null)
            val sinceLast = when {
                change > 0 -> "$change kJ more than last time"
                change < 0 -> "${-change} kJ less than last time"
                else -> "Same output as last time"
            }
            return if (output > before.max()) "Your best on this class · $sinceLast" else sinceLast
        }

        /** The headline stats for [metric] as the design system's stat values. */
        fun stats(metric: RideMetric, ride: Ride, samples: List<RideSample>): List<OrStatValue> =
            RideMetricStats.stats(metric, ride, samples).map { OrStatValue(it.label, it.value, it.unit) }
    }
}
