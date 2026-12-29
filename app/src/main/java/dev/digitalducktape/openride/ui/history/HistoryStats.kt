package dev.digitalducktape.openride.ui.history

import dev.digitalducktape.openride.core.data.Ride
import dev.digitalducktape.openride.ui.classes.LengthFilter
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/** Totals for one time period (a week or a calendar month). [distanceMiles] is `null` when no ride in it has distance. */
data class PeriodTotals(
    val rides: Int = 0,
    val durationSec: Int = 0,
    val distanceMiles: Double? = null,
)

/**
 * Lifetime aggregates, period totals (weekly and per calendar month), and personal records for the
 * History tab (v2 metrics spec, #141): everything is derived from the profile's persisted [Ride]
 * rows — no per-second samples touched, keeping the tab cheap however long the history gets.
 * Pure logic, plain-JUnit testable.
 */
data class HistoryStats(
    val totalRides: Int,
    val totalDurationSec: Long,
    val totalOutputKj: Double,
    /** Personal records; all `null` while no ride counts for them. */
    val bestOutputKj: Double?,
    val bestAvgPower: Int?,
    val longestRideSec: Int?,
    /** Best output within a finished class, for each class length that has one, shortest first. */
    val bestClassKj: Map<LengthFilter, Double> = emptyMap(),
    /** Sum of [Ride.distanceMiles] across rides that recorded distance, or `null` when none did. */
    val totalDistanceMiles: Double? = null,
    /** Totals for the current Monday-first local week. */
    val thisWeek: PeriodTotals = PeriodTotals(),
    /** Totals keyed by local [YearMonth], for the calendar's month header. */
    val monthlyTotals: Map<YearMonth, PeriodTotals> = emptyMap(),
) {
    val hasPrs: Boolean get() = bestOutputKj != null

    companion object {
        fun from(
            rides: List<Ride>,
            counted: List<Ride> = rides.filter { it.countsForPr },
            nowEpochMs: Long = System.currentTimeMillis(),
            zoneId: ZoneId = ZoneId.systemDefault(),
        ): HistoryStats {
            val monday = Instant.ofEpochMilli(nowEpochMs).atZone(zoneId).toLocalDate()
                .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            val mondayEpochMs = monday.atStartOfDay(zoneId).toInstant().toEpochMilli()
            val weekRides = rides.filter { it.startEpochMs >= mondayEpochMs }
            val byMonth = rides.groupBy { YearMonth.from(Instant.ofEpochMilli(it.startEpochMs).atZone(zoneId).toLocalDate()) }
                .mapValues { (_, group) -> periodTotals(group) }
            return HistoryStats(
                totalRides = rides.size,
                totalDurationSec = rides.sumOf { it.durationSec.toLong() },
                totalOutputKj = rides.sumOf { it.outputKj },
                bestOutputKj = counted.maxOfOrNull { it.outputKj },
                bestAvgPower = counted.maxOfOrNull { it.avgPower },
                longestRideSec = counted.maxOfOrNull { it.durationSec },
                bestClassKj = bestClassKj(counted.filter { it.classFinished == true }),
                totalDistanceMiles = totalDistance(rides),
                thisWeek = periodTotals(weekRides),
                monthlyTotals = byMonth,
            )
        }

        private fun totalDistance(rides: List<Ride>): Double? =
            rides.mapNotNull { it.distanceMiles }.takeIf { it.isNotEmpty() }?.sum()

        private fun periodTotals(rides: List<Ride>): PeriodTotals = PeriodTotals(
            rides = rides.size,
            durationSec = rides.sumOf { it.durationSec },
            distanceMiles = totalDistance(rides),
        )

        private fun bestClassKj(finished: List<Ride>): Map<LengthFilter, Double> =
            (LengthFilter.entries - LengthFilter.Any).mapNotNull { length ->
                finished.filter { it.classLengthSec != null && length.matches(it.classLengthSec) }
                    .mapNotNull { it.classOutputKj }
                    .maxOrNull()
                    ?.let { length to it }
            }.toMap()

        /** The set of local dates with at least one ride — the calendar's marked days. */
        fun rideDates(rides: List<Ride>, zoneId: ZoneId = ZoneId.systemDefault()): Set<LocalDate> =
            rides.map { Instant.ofEpochMilli(it.startEpochMs).atZone(zoneId).toLocalDate() }.toSet()
    }
}
