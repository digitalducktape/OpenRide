package dev.digitalducktape.openride.ui.home

import dev.digitalducktape.openride.core.data.Profile
import dev.digitalducktape.openride.core.ride.IntervalWorkout
import dev.digitalducktape.openride.core.ride.RideGoal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeUiStateTest {

    private val rider = Profile(name = "Ed", avatarEmoji = "🚴", avatarColor = 0, weightKg = null, ftp = null)

    @Test
    fun `greets the active rider by name, or Rider while none is loaded`() {
        assertEquals("Ed", HomeUiState(profile = rider).riderName)
        assertEquals("Rider", HomeUiState().riderName)
    }

    @Test
    fun `a goal the time buttons offer leaves the last one as Other`() {
        for (goal in listOf(RideGoal.None, RideGoal.Duration(20 * 60), RideGoal.Duration(60 * 60))) {
            assertFalse(HomeUiState(goal = goal).hasOtherGoal)
            assertEquals("Other", HomeUiState(goal = goal).otherGoalLabel)
        }
    }

    @Test
    fun `any other goal is named on the last button`() {
        assertTrue(HomeUiState(goal = RideGoal.Duration(25 * 60)).hasOtherGoal)
        assertEquals("25 min", HomeUiState(goal = RideGoal.Duration(25 * 60)).otherGoalLabel)
        assertEquals("300 kJ", HomeUiState(goal = RideGoal.Output(targetKj = 300.0)).otherGoalLabel)
    }

    @Test
    fun `an interval workout is named on its own button`() {
        assertEquals("Intervals", HomeUiState().intervalsLabel)
        val state = HomeUiState(goal = RideGoal.Intervals(IntervalWorkout.FourByFour))
        assertEquals("4 × 4 min", state.intervalsLabel)
        assertFalse(state.hasOtherGoal)
        assertEquals("Other", state.otherGoalLabel)
    }
}
