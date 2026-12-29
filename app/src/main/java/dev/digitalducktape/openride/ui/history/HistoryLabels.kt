package dev.digitalducktape.openride.ui.history

import dev.digitalducktape.openride.core.units.UnitSystem
import dev.digitalducktape.openride.ui.common.TimeFormat
import dev.digitalducktape.openride.ui.designsystem.component.OrStatValue
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale

/**
 * The History tab's display strings, worked out from [HistoryStats] (pure, plain-JUnit
 * testable): the lifetime band, the personal-records band, and the calendar's month/week line.
 */
object HistoryLabels {
    fun lifetime(stats: HistoryStats, units: UnitSystem = UnitSystem.Imperial): List<OrStatValue> = listOfNotNull(
        OrStatValue("Rides", formatWhole(stats.totalRides)),
        OrStatValue("Time", TimeFormat.elapsed(stats.totalDurationSec.toInt())),
        stats.totalDistanceMiles?.let { OrStatValue("Distance", units.formatDistanceValue(it), units.distanceUnit) },
        OrStatValue("Output", formatKj(stats.totalOutputKj), "kJ"),
    )

    fun records(stats: HistoryStats): List<OrStatValue> = listOf(
        OrStatValue("Best ride", stats.bestOutputKj?.let(::formatKj) ?: NONE, "kJ"),
        OrStatValue("Best avg", stats.bestAvgPower?.let(::formatWhole) ?: NONE, "W"),
        OrStatValue("Longest", stats.longestRideSec?.let(TimeFormat::elapsed) ?: NONE),
    )

    /** "30 min" to its best in kJ, for each length the rider has finished a class of; may be empty. */
    fun classRecords(stats: HistoryStats): List<OrStatValue> = stats.bestClassKj.map { (length, kj) ->
        OrStatValue(length.shortLabel, formatKj(kj))
    }

    internal fun formatKj(kj: Double): String = String.format(Locale.US, "%,.0f", kj)
    private fun formatWhole(n: Int): String = String.format(Locale.US, "%,d", n)

    /**
     * Compact single-line summary for the calendar's viewed [month] ("12 rides · 64.2 mi"),
     * appending the current week's total when [month] is the current month and the rider rode
     * this week ("12 rides · 64.2 mi · Week: 18.4 mi"). `null` when nothing applies.
     */
    fun calendarSummary(
        stats: HistoryStats,
        month: YearMonth,
        today: LocalDate,
        units: UnitSystem = UnitSystem.Imperial,
    ): String? {
        val monthTotals = stats.monthlyTotals[month]
        val monthPart = monthTotals?.takeIf { it.rides > 0 }?.let { totals ->
            listOfNotNull(
                if (totals.rides == 1) "1 ride" else "${totals.rides} rides",
                totals.distanceMiles?.let(units::formatDistance),
            ).joinToString(" · ")
        }
        val weekPart = stats.thisWeek
            .takeIf { month == YearMonth.from(today) && it.rides > 0 }
            ?.let { week ->
                val metric = week.distanceMiles?.let(units::formatDistance)
                    ?: if (week.rides == 1) "1 ride" else "${week.rides} rides"
                "Week: $metric"
            }
        return listOfNotNull(monthPart, weekPart).joinToString(" · ").ifEmpty { null }
    }

    /** A record nobody holds, after a reset. */
    private const val NONE = "–"

    const val EMPTY_MESSAGE = "No rides yet. Finish a ride to see it here"
}

/** The calendar's grid for one month: Monday-first weeks of seven, `null` outside the month. */
object CalendarGrid {
    fun weeks(month: YearMonth): List<List<LocalDate?>> {
        val leadingBlanks = month.atDay(1).dayOfWeek.value - 1
        val cells: List<LocalDate?> = List(leadingBlanks) { null } + (1..month.lengthOfMonth()).map { month.atDay(it) }
        return cells.chunked(7).map { week -> week + List(7 - week.size) { null } }
    }
}
