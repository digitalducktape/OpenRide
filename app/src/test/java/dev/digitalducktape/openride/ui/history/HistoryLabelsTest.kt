package dev.digitalducktape.openride.ui.history

import dev.digitalducktape.openride.core.units.UnitSystem
import dev.digitalducktape.openride.ui.designsystem.component.OrStatValue
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoryLabelsTest {

    private val stats = HistoryStats(
        totalRides = 3,
        totalDurationSec = 7_672,
        totalOutputKj = 1_247.5,
        bestOutputKj = 655.1,
        bestAvgPower = 174,
        longestRideSec = 3_760,
    )

    @Test
    fun `lifetime band shows rides, time, distance when known, and whole kJ`() {
        assertEquals(
            listOf(
                OrStatValue("Rides", "3"),
                OrStatValue("Time", "2:07:52"),
                OrStatValue("Output", "1248", "kJ"),
            ),
            HistoryLabels.lifetime(stats),
        )
        val withDistance = stats.copy(totalDistanceMiles = 26.44)
        assertEquals(
            listOf(
                OrStatValue("Rides", "3"),
                OrStatValue("Time", "2:07:52"),
                OrStatValue("Distance", "26.4", "mi"),
                OrStatValue("Output", "1248", "kJ"),
            ),
            HistoryLabels.lifetime(withDistance, UnitSystem.Imperial),
        )
        assertEquals(
            OrStatValue("Distance", "42.6", "km"),
            HistoryLabels.lifetime(withDistance, UnitSystem.Metric)[2],
        )
    }

    @Test
    fun `calendar summary shows viewed month and appends current week on this month`() {
        val dec = YearMonth.of(2026, 12)
        val nov = YearMonth.of(2026, 11)
        val today = LocalDate.of(2026, 12, 23)
        val rich = stats.copy(
            thisWeek = PeriodTotals(rides = 2, durationSec = 3600, distanceMiles = 18.4),
            monthlyTotals = mapOf(
                dec to PeriodTotals(rides = 12, durationSec = 21600, distanceMiles = 64.2),
                nov to PeriodTotals(rides = 1, durationSec = 1800, distanceMiles = null),
            ),
        )
        assertEquals(
            "12 rides · 64.2 mi · Week: 18.4 mi",
            HistoryLabels.calendarSummary(rich, dec, today, UnitSystem.Imperial),
        )
        assertEquals(
            "12 rides · 103.3 km · Week: 29.6 km",
            HistoryLabels.calendarSummary(rich, dec, today, UnitSystem.Metric),
        )
        assertEquals("1 ride", HistoryLabels.calendarSummary(rich, nov, today, UnitSystem.Imperial))
        assertNull(HistoryLabels.calendarSummary(rich, YearMonth.of(2026, 10), today, UnitSystem.Imperial))
    }

    @Test
    fun `records band shows best ride, best average and longest ride`() {
        assertEquals(
            listOf(
                OrStatValue("Best ride", "655", "kJ"),
                OrStatValue("Best avg", "174", "watts"),
                OrStatValue("Longest", "1:02:40"),
            ),
            HistoryLabels.records(stats),
        )
    }

    @Test
    fun `records with no rides read as zero rather than blank`() {
        val empty = HistoryStats.from(emptyList())
        assertEquals(listOf("–", "–", "–"), HistoryLabels.records(empty).map { it.value })
    }

    @Test
    fun `calendar weeks are Monday first, padded to seven, blanks outside the month`() {
        // October 2026 starts on a Thursday and has 31 days: 3 blanks, then 5 weeks.
        val weeks = CalendarGrid.weeks(YearMonth.of(2026, 10))
        assertEquals(5, weeks.size)
        assertTrue(weeks.all { it.size == 7 })
        assertEquals(listOf(null, null, null), weeks.first().take(3))
        assertEquals(LocalDate.of(2026, 10, 1), weeks.first()[3])
        assertEquals(DayOfWeek.THURSDAY, weeks.first()[3]!!.dayOfWeek)
        assertEquals(LocalDate.of(2026, 10, 31), weeks.last()[5])
        assertNull(weeks.last()[6])
        assertEquals(31, weeks.flatten().count { it != null })
    }

    @Test
    fun `a month that starts on Monday and fills four weeks has no blanks`() {
        val weeks = CalendarGrid.weeks(YearMonth.of(2021, 2))
        assertEquals(4, weeks.size)
        assertTrue(weeks.flatten().none { it == null })
    }

    @Test
    fun `a month that needs six rows gets six`() {
        // August 2026 starts on a Saturday: 5 blanks + 31 days = 36 cells.
        assertEquals(6, CalendarGrid.weeks(YearMonth.of(2026, 8)).size)
    }
}
