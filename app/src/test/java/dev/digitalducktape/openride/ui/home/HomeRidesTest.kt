package dev.digitalducktape.openride.ui.home

import dev.digitalducktape.openride.core.data.Ride
import dev.digitalducktape.openride.core.units.UnitSystem
import java.time.LocalDateTime
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HomeRidesTest {
    private fun at(time: String) = LocalDateTime.parse(time).toInstant(ZoneOffset.UTC).toEpochMilli()

    private fun ride(time: String, min: Int = 30, kj: Double = 200.0) = Ride(
        profileId = 1, startEpochMs = at(time), durationSec = min * 60, avgCadence = 80, maxCadence = 100,
        avgPower = 150, maxPower = 300, avgResistance = 40, outputKj = kj, calories = null,
    )

    private fun classRide(time: String, id: String, title: String?, finished: Boolean?, kj: Double? = null) = ride(time).copy(
        videoId = id, classTitle = title, classCreator = title?.let { "Hill Club" }, classLengthSec = title?.let { 1812 },
        classFinished = finished, classOutputKj = kj,
    )

    private fun from(vararg newestFirst: Ride) = HomeRides.from(newestFirst.toList(), at("2026-12-23T21:00:00"), ZoneOffset.UTC)

    @Test
    fun `the week counts from Monday`() {
        val rides = from(ride("2026-12-23T07:00:00", min = 45, kj = 310.4), ride("2026-12-21T00:00:00", min = 20, kj = 120.0), ride("2026-12-20T23:59:00"))
        assertEquals("This week: 2 rides · 65 min · 430 kJ", rides.weekLabel)
        assertEquals("This week: 1 ride · 30 min · 200 kJ", from(ride("2026-12-22T07:00:00")).weekLabel)
        assertEquals("No rides yet this week", from(ride("2026-12-20T23:59:00")).weekLabel)
    }

    @Test
    fun `offers the last finished class with the result to beat`() {
        val again = from(
            ride("2026-12-23T07:00:00"),
            classRide("2026-12-22T07:00:00", "peek", "20 min intervals", finished = false, kj = 12.0),
            classRide("2026-12-20T07:00:00", "climb", "30 min climb", finished = true, kj = 254.0),
            classRide("2026-12-09T07:00:00", "climb", "30 min climb", finished = true, kj = 268.0),
        ).rideAgain!!

        assertEquals("climb", again.video.id)
        assertEquals("30 min climb", again.video.title)
        assertEquals("Hill Club", again.video.channelName)
        assertEquals(1812, again.video.durationSec)
        assertEquals("Try to beat your PR", again.actionLabel)
        assertEquals("Your PR: 268 kJ on Dec 9", again.resultLabel)
    }

    @Test
    fun `lists the classes before it, newest first and each once`() {
        val home = from(
            classRide("2026-12-23T07:00:00", "peek", "20 min intervals", finished = false, kj = 12.0),
            classRide("2026-12-22T07:00:00", "climb", "30 min climb", finished = true, kj = 254.0),
            classRide("2026-12-21T07:00:00", "hills", "45 min hills", finished = true, kj = 400.0),
            classRide("2026-12-20T07:00:00", "climb", "30 min climb", finished = true, kj = 268.0),
            classRide("2026-12-19T07:00:00", "old", "10 min old", finished = true, kj = 60.0),
        )
        assertEquals("climb", home.rideAgain!!.video.id)
        assertEquals(listOf("peek", "hills"), home.recent.map { it.video.id })
        assertEquals(listOf("Last ridden Dec 23", "Your PR: 400 kJ on Dec 21"), home.recent.map { it.resultLabel })
    }

    @Test
    fun `with nothing finished it offers the last class started, with nothing to beat`() {
        val again = from(classRide("2026-12-22T07:00:00", "peek", "20 min intervals", finished = false, kj = 12.0)).rideAgain!!

        assertEquals("peek", again.video.id)
        assertEquals("Ride again", again.actionLabel)
        assertEquals("Last ridden Dec 22", again.resultLabel)
    }

    @Test
    fun `a class from before names were kept can't be offered`() {
        assertNull(from(classRide("2026-12-22T07:00:00", "old", title = null, finished = null), ride("2026-12-21T07:00:00")).rideAgain)
    }

    @Test
    fun `includes weekly and lifetime distance in the chosen units when rides have distance`() {
        val list = listOf(
            ride("2026-12-23T07:00:00", min = 45, kj = 310.4).copy(distanceMiles = 10.0),
            ride("2026-12-21T00:00:00", min = 20, kj = 120.0).copy(distanceMiles = 5.0),
            ride("2026-12-20T23:59:00").copy(distanceMiles = 100.0),
        )
        val imperial = HomeRides.from(list, at("2026-12-23T21:00:00"), ZoneOffset.UTC, UnitSystem.Imperial)
        assertEquals("This week: 2 rides · 65 min · 15.0 mi · 430 kJ", imperial.weekLabel)
        assertEquals("Lifetime: 115.0 mi", imperial.lifetimeDistanceLabel)

        val metric = HomeRides.from(list, at("2026-12-23T21:00:00"), ZoneOffset.UTC, UnitSystem.Metric)
        assertEquals("This week: 2 rides · 65 min · 24.1 km · 430 kJ", metric.weekLabel)
        assertEquals("Lifetime: 185.1 km", metric.lifetimeDistanceLabel)

        assertNull(from(ride("2026-12-22T07:00:00")).lifetimeDistanceLabel)
    }
}
