package dev.digitalducktape.openride.ui.home

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.digitalducktape.openride.core.ride.ActiveSessionInfo
import dev.digitalducktape.openride.core.ride.RideGoal
import dev.digitalducktape.openride.core.ride.RideSessionState
import dev.digitalducktape.openride.ui.classes.ClassTake
import dev.digitalducktape.openride.ui.classes.ClassTakes
import dev.digitalducktape.openride.ui.classes.previewVideos
import dev.digitalducktape.openride.ui.theme.OpenRideTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w1280dp-h672dp-land-hdpi")
class HomeScreenSessionTest {
    @get:Rule val compose = createComposeRule()

    private val did = mutableListOf<Any>()

    private fun show(uiState: HomeUiState) = compose.setContent {
        OpenRideTheme {
            HomeScreen(
                uiState = uiState,
                onStartRide = { did += "start" },
                onSetGoal = { did += it },
                onRideAgain = { did += "again ${it.id}" },
                onOpenClass = { did += "open ${it.id}" },
                onBrowseClasses = { did += it.label },
                onOpenGames = { did += "games" },
                onStartNewJustRide = { did += "new" },
            )
        }
    }

    private fun tap(vararg labels: String) = labels.forEach { compose.onNodeWithText(it).performClick() }

    @Test
    fun activeClassOffersReturnAndExplicitNewJustRideButNoGoal() {
        show(HomeUiState(sessionState = RideSessionState.Paused, activeSession = ActiveSessionInfo(1L, "classA", false)))
        compose.onNodeWithText("Ride in progress").assertIsDisplayed()
        compose.onNodeWithText("Other").assertDoesNotExist()
        tap("Resume class", "Start Just Ride")
        assertEquals(listOf<Any>("start", "new"), did)
    }

    @Test
    fun aTimeGoalIsOneTapAndOtherOpensTheForm() {
        show(HomeUiState(goal = RideGoal.Output(300.0)))
        compose.onNodeWithText("300 kJ").assertIsSelected()
        tap("30", "None", "300 kJ")
        assertEquals(listOf<Any>(RideGoal.Duration(30 * 60), RideGoal.None), did)
        compose.onNodeWithText("Ride goal").assertIsDisplayed()
    }

    @Test
    fun theLastClassStartsOrOpensItsPage() {
        val best = ClassTake("Dec 9", "268 kJ", isBest = true)
        show(HomeUiState(rides = HomeRides("No rides yet this week", RideAgain(previewVideos.first(), ClassTakes(listOf(best), best)))))
        compose.onNodeWithText("Your PR: 268 kJ on Dec 9").assertIsDisplayed()
        tap("Try to beat your PR", "Details", "45 min", "Games")
        assertEquals(listOf<Any>("again a", "open a", "About 45 min", "games"), did)
    }

    @Test
    fun anEarlierClassStartsOrOpensItsPage() {
        val best = ClassTake("Dec 9", "268 kJ", isBest = true)
        val again = RideAgain(previewVideos[0], ClassTakes(listOf(best), best))
        val earlier = RideAgain(previewVideos[1], ClassTakes(listOf(best.copy(date = "Dec 2")), best.copy(date = "Dec 2")))
        show(HomeUiState(rides = HomeRides("No rides yet this week", again, listOf(earlier))))
        tap("Ride again", "Your PR: 268 kJ on Dec 2", "Try to beat your PR", "Details")
        assertEquals(listOf<Any>("again ${earlier.video.id}", "open ${earlier.video.id}", "again a", "open a"), did)
    }

    @Test
    fun aRiderWithNoClassYetIsPointedAtThem() {
        show(HomeUiState(rides = HomeRides("No rides yet this week", rideAgain = null)))
        tap("Browse classes")
        assertEquals(listOf<Any>("Any"), did)
    }

    @Test
    fun nothingIsClaimedAboutClassesUntilTheHistoryHasLoaded() {
        show(HomeUiState())
        compose.onNodeWithText("Browse classes").assertDoesNotExist()
        compose.onNodeWithText("Start ride").assertIsDisplayed()
    }
}
