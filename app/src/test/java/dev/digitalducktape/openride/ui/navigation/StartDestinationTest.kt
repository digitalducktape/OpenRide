package dev.digitalducktape.openride.ui.navigation

import dev.digitalducktape.openride.core.data.Ride
import dev.digitalducktape.openride.core.ride.RideSessionState
import org.junit.Assert.assertEquals
import org.junit.Test

class StartDestinationTest {
    @Test
    fun `a live ride opens on the tabs, not on who's riding`() {
        assertEquals(Destinations.Main, startDestinationFor(RideSessionState.Active, 1L))
        assertEquals(Destinations.Main, startDestinationFor(RideSessionState.Paused, 1L))
    }

    @Test
    fun `everything else asks who's riding`() {
        val saved = Ride(
            id = 7, profileId = 1, startEpochMs = 0, durationSec = 60, avgCadence = 0, maxCadence = 0, avgPower = 0, maxPower = 0,
            avgResistance = 0, outputKj = 0.0, calories = 0,
        )
        assertEquals(Destinations.ProfileSelect, startDestinationFor(RideSessionState.Idle, 1L))
        assertEquals(Destinations.ProfileSelect, startDestinationFor(RideSessionState.Finished(saved), 1L))
        assertEquals(Destinations.ProfileSelect, startDestinationFor(RideSessionState.Active, null))
    }
}
