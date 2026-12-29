package dev.digitalducktape.openride.ui.history

import dev.digitalducktape.openride.core.data.Ride
import dev.digitalducktape.openride.ui.classes.LengthFilter
import dev.digitalducktape.openride.ui.designsystem.component.OrStatValue
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HistoryStatsTest {

    private fun ride(
        id: Long,
        startEpochMs: Long = 0,
        durationSec: Int = 1200,
        avgPower: Int = 150,
        outputKj: Double = 180.0,
    ) = Ride(
        id = id,
        profileId = 1,
        startEpochMs = startEpochMs,
        durationSec = durationSec,
        avgCadence = 70,
        maxCadence = 90,
        avgPower = avgPower,
        maxPower = 300,
        avgResistance = 40,
        outputKj = outputKj,
        calories = null,
    )

    @Test
    fun `empty history has zero totals and no records`() {
        val stats = HistoryStats.from(emptyList())

        assertEquals(0, stats.totalRides)
        assertEquals(0L, stats.totalDurationSec)
        assertEquals(0.0, stats.totalOutputKj, 0.0)
        assertNull(stats.bestOutputKj)
        assertNull(stats.bestAvgPower)
        assertNull(stats.longestRideSec)
    }

    @Test
    fun `totals sum and records take each ride's best`() {
        val stats = HistoryStats.from(
            listOf(
                ride(1, durationSec = 1200, avgPower = 150, outputKj = 180.0),
                ride(2, durationSec = 2700, avgPower = 210, outputKj = 503.0),
                ride(3, durationSec = 600, avgPower = 120, outputKj = 75.5),
            ),
        )

        assertEquals(3, stats.totalRides)
        assertEquals(4500L, stats.totalDurationSec)
        assertEquals(758.5, stats.totalOutputKj, 0.001)
        assertEquals(503.0, stats.bestOutputKj!!, 0.001)
        assertEquals(210, stats.bestAvgPower)
        assertEquals(2700, stats.longestRideSec)
    }

    @Test
    fun `rideDates collapses rides on the same local day`() {
        val zone = ZoneId.of("UTC")
        val day1Morning = 86_400_000L // 1970-01-02 00:00 UTC
        val day1Evening = day1Morning + 12 * 3_600_000L
        val day2 = day1Morning + 86_400_000L

        val dates = HistoryStats.rideDates(
            listOf(ride(1, day1Morning), ride(2, day1Evening), ride(3, day2)),
            zone,
        )

        assertEquals(
            setOf(LocalDate.of(1970, 1, 2), LocalDate.of(1970, 1, 3)),
            dates,
        )
    }

    @Test
    fun `class records take the best finished class of each length, by output within the class`() {
        fun classRide(lengthSec: Int, kj: Double, finished: Boolean? = true) =
            ride(1, outputKj = 999.0).copy(classLengthSec = lengthSec, classFinished = finished, classOutputKj = kj)

        val stats = HistoryStats.from(
            listOf(
                classRide(45 * 60, 400.0),
                classRide(30 * 60 + 12, 251.0),
                classRide(29 * 60, 262.0),
                classRide(20 * 60, 300.0, finished = false),
                classRide(20 * 60, 300.0, finished = null),
                ride(2),
            ),
        )

        assertEquals(listOf(LengthFilter.About30 to 262.0, LengthFilter.About45 to 400.0), stats.bestClassKj.toList())
        assertEquals(
            listOf(OrStatValue("30 min", "262"), OrStatValue("45 min", "400")),
            HistoryLabels.classRecords(stats),
        )
    }

    @Test
    fun `distance totals group by week, month, and lifetime while keeping unknown distance null`() {
        fun at(iso: String) = LocalDateTime.parse(iso).toInstant(ZoneOffset.UTC).toEpochMilli()
        val now = at("2026-12-23T18:00:00") // Wednesday

        val unknownOnly = HistoryStats.from(listOf(ride(1, at("2026-12-22T08:00:00"))), nowEpochMs = now, zoneId = ZoneOffset.UTC)
        assertNull(unknownOnly.totalDistanceMiles)
        assertNull(unknownOnly.thisWeek.distanceMiles)
        assertNull(unknownOnly.monthlyTotals[YearMonth.of(2026, 12)]?.distanceMiles)

        val mixed = HistoryStats.from(
            listOf(
                ride(1, at("2026-12-23T08:00:00")).copy(distanceMiles = 10.2), // this week & Dec
                ride(2, at("2026-12-21T00:00:00")).copy(distanceMiles = 8.2), // Monday of this week & Dec
                ride(3, at("2026-12-20T23:59:00")).copy(distanceMiles = 12.0), // Sunday before -> Dec, not this week
                ride(4, at("2026-12-10T08:00:00")).copy(distanceMiles = null), // Dec import without distance
                ride(5, at("2026-11-15T08:00:00")).copy(distanceMiles = 5.5), // Nov
            ),
            nowEpochMs = now,
            zoneId = ZoneOffset.UTC,
        )
        assertEquals(35.9, mixed.totalDistanceMiles!!, 1e-6)
        assertEquals(2, mixed.thisWeek.rides)
        assertEquals(18.4, mixed.thisWeek.distanceMiles!!, 1e-6)
        assertEquals(4, mixed.monthlyTotals[YearMonth.of(2026, 12)]!!.rides)
        assertEquals(30.4, mixed.monthlyTotals[YearMonth.of(2026, 12)]!!.distanceMiles!!, 1e-6)
        assertEquals(5.5, mixed.monthlyTotals[YearMonth.of(2026, 11)]!!.distanceMiles!!, 1e-6)
    }
}
