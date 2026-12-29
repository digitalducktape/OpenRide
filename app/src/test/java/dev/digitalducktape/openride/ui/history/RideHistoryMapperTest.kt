package dev.digitalducktape.openride.ui.history

import dev.digitalducktape.openride.core.data.Ride
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import dev.digitalducktape.openride.core.ride.RideGoal
import dev.digitalducktape.openride.core.units.UnitSystem

class RideHistoryMapperTest {

    private val utc = ZoneOffset.UTC

    private fun rideAt(localDate: LocalDate): Ride {
        val epochMs = localDate.atStartOfDay(utc).toInstant().toEpochMilli()
        return Ride(
            id = 1L,
            profileId = 1L,
            startEpochMs = epochMs,
            durationSec = 125,
            avgCadence = 82,
            maxCadence = 101,
            avgPower = 150,
            maxPower = 240,
            avgResistance = 40,
            outputKj = 18.75,
            calories = 20,
        )
    }

    @Test
    fun `maps duration using the shared elapsed formatter`() {
        val row = RideHistoryMapper.map(rideAt(LocalDate.of(2026, 1, 1)), utc)

        assertEquals("02:05", row.durationLabel)
    }

    @Test
    fun `formats the date as month day comma year`() {
        val row = RideHistoryMapper.map(rideAt(LocalDate.of(2026, 3, 14)), utc)

        assertEquals("Mar 14, 2026", row.dateLabel)
    }

    @Test
    fun `formats output kJ as a whole number`() {
        val row = RideHistoryMapper.map(rideAt(LocalDate.of(2026, 1, 1)), utc)

        assertEquals("19 kJ", row.outputKjLabel)
    }

    @Test
    fun `formats avg cadence with an explicit avg label`() {
        val row = RideHistoryMapper.map(rideAt(LocalDate.of(2026, 1, 1)), utc)

        assertEquals("82 rpm avg", row.avgCadenceLabel)
    }

    @Test
    fun `carries the ride id through unchanged`() {
        val ride = rideAt(LocalDate.of(2026, 1, 1)).copy(id = 42L)

        val row = RideHistoryMapper.map(ride, utc)

        assertEquals(42L, row.rideId)
    }

    @Test
    fun `a date near midnight maps using the supplied zone, not UTC implicitly`() {
        // 2026-01-01 23:30 UTC is still 2026-01-01 in a UTC-based zone, but would be
        // 2026-01-02 in a positive-offset zone — this pins the zone parameter actually
        // being used rather than the mapper silently defaulting to the system zone.
        val epochMs = LocalDate.of(2026, 1, 1).atTime(23, 30).toInstant(ZoneOffset.UTC).toEpochMilli()
        val ride = rideAt(LocalDate.of(2026, 1, 1)).copy(startEpochMs = epochMs)

        val rowInUtc = RideHistoryMapper.map(ride, ZoneOffset.UTC)
        val rowAheadOfUtc = RideHistoryMapper.map(ride, ZoneId.of("Asia/Tokyo")) // UTC+9

        assertEquals("Jan 1, 2026", rowInUtc.dateLabel)
        assertEquals("Jan 2, 2026", rowAheadOfUtc.dateLabel)
    }

    @Test
    fun `a class is listed by name, any other ride by date`() {
        val ride = rideAt(LocalDate.of(2026, 3, 14))
        fun titleAndDetail(ride: Ride) = RideHistoryMapper.map(ride, utc).let { it.title to it.detail }

        assertEquals("Mar 14, 2026" to "02:05", titleAndDetail(ride))
        val classRide = ride.copy(videoId = "classA", classTitle = "30 min Climb", classCreator = "Sam Rider", classFinished = true)
        assertEquals("30 min Climb" to "Mar 14, 2026 · 02:05 · Sam Rider", titleAndDetail(classRide))
        assertEquals(
            "30 min Climb" to "Mar 14, 2026 · 02:05 · Sam Rider · Ended early",
            titleAndDetail(classRide.copy(classFinished = false)),
        )
        // Ridden before names were kept.
        assertEquals("Class" to "Mar 14, 2026 · 02:05", titleAndDetail(ride.copy(videoId = "classA")))
    }

    @Test
    fun `Ride again takes the same class, or a Just Ride with the same goal`() {
        val justRide = rideAt(LocalDate.of(2026, 1, 1))
        val timed = RideHistoryMapper.map(justRide.copy(goalSec = 1800), utc)
        assertEquals("02:05 · 30 min goal", timed.detail)
        assertEquals(Redo.OfJustRide(RideGoal.Duration(1800)), timed.redo)
        val output = RideHistoryMapper.map(justRide.copy(goalKj = 250.0), utc)
        assertEquals("02:05 · 250 kJ goal", output.detail)
        assertEquals(Redo.OfJustRide(RideGoal.Output(250.0)), output.redo)
        assertEquals("no goal", Redo.OfJustRide(RideGoal.None), RideHistoryMapper.map(justRide, utc).redo)

        val aClass = justRide.copy(videoId = "climb", classTitle = "30 min climb", classLengthSec = 1812)
        assertEquals("climb", (RideHistoryMapper.map(aClass, utc).redo as Redo.OfClass).video.id)
        assertNull("its name wasn't kept", RideHistoryMapper.map(aClass.copy(classTitle = null), utc).redo)
        assertNull("a game", RideHistoryMapper.map(justRide.copy(gamePlan = "circuit-20"), utc).redo)
    }

    @Test
    fun `the best finished take of each class is its PR`() {
        val take = rideAt(LocalDate.of(2026, 1, 1)).copy(videoId = "climb", classTitle = "30 min climb", classFinished = true)
        val rides = listOf(
            take.copy(id = 1, classOutputKj = 250.0),
            take.copy(id = 2, classOutputKj = 268.0),
            take.copy(id = 3, classOutputKj = 300.0, classFinished = false),
            take.copy(id = 4, videoId = "hills", classOutputKj = 90.0),
            rideAt(LocalDate.of(2026, 1, 1)).copy(id = 5, outputKj = 900.0),
        )
        assertEquals(listOf(2L, 4L), RideHistoryMapper.map(rides, utc).filter { it.isPr }.map { it.rideId })

        val timed = rideAt(LocalDate.of(2026, 1, 1)).copy(videoId = null, goalSec = 1_800, classFinished = true)
        val justRides = listOf(timed.copy(id = 6, classOutputKj = 80.0), timed.copy(id = 7, classOutputKj = 95.0), timed.copy(id = 8, goalSec = 1_200, classOutputKj = 50.0))
        assertEquals("and of each Just Ride time", listOf(7L, 8L), RideHistoryMapper.map(justRides, utc).filter { it.isPr }.map { it.rideId })
        assertEquals("not a class that was cut short", "30 min goal", RideHistoryMapper.map(timed.copy(classFinished = false), utc).run { classNote ?: goalNote })
    }

    @Test
    fun `includes distance in row detail using the chosen unit system`() {
        val ride = rideAt(LocalDate.of(2026, 3, 14)).copy(distanceMiles = 10.0, goalSec = 1800)
        assertEquals("02:05 · 10.0 mi · 30 min goal", RideHistoryMapper.map(ride, utc, units = UnitSystem.Imperial).detail)
        assertEquals("02:05 · 16.1 km · 30 min goal", RideHistoryMapper.map(ride, utc, units = UnitSystem.Metric).detail)
    }
}
