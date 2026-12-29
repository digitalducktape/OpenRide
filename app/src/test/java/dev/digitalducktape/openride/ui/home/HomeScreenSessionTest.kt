package dev.digitalducktape.openride.ui.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.digitalducktape.openride.core.ride.ActiveSessionInfo
import dev.digitalducktape.openride.core.ride.RideGoal
import dev.digitalducktape.openride.core.ride.RideSessionState
import dev.digitalducktape.openride.ui.classes.ClassTake
import dev.digitalducktape.openride.ui.classes.ClassTakes
import dev.digitalducktape.openride.ui.classes.previewVideos
import dev.digitalducktape.openride.ui.main.AppNotices
import dev.digitalducktape.openride.ui.theme.OpenRideTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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
        tap("Try to beat your PR", "Details", "45 min", "Enter Games")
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

    /** 528 dp is the room between the bars; at 476 dp the Games tile only just fits. */
    @Test
    fun startRideAndGamesFitWithAnyNotices() {
        data class Case(val height: Int, val sensorsOffline: Boolean, val update: Boolean, val games: String)
        val cases = listOf(
            Case(528, sensorsOffline = false, update = false, games = "Enter Games"),
            Case(476, sensorsOffline = false, update = false, games = "Enter Games"),
            Case(475, sensorsOffline = false, update = false, games = "Games"),
            Case(528, sensorsOffline = true, update = false, games = "Games"),
            Case(528, sensorsOffline = false, update = true, games = "Games"),
            Case(528, sensorsOffline = true, update = true, games = "Games"),
        )
        var case by mutableStateOf(cases.first())
        compose.setContent {
            OpenRideTheme {
                Column(Modifier.height(case.height.dp)) {
                    AppNotices(case.sensorsOffline, "1.7.0".takeIf { case.update }, onOpenUpdate = {}, onDismissUpdate = {})
                    Box(Modifier.weight(1f)) { HomeScreen(HomeUiState(), {}, {}, {}, {}, {}, { did += "games" }) }
                }
            }
        }
        cases.forEach {
            case = it
            compose.waitForIdle()
            val start = compose.onNodeWithText("Start ride").getUnclippedBoundsInRoot()
            assertTrue("Start ride is ${start.height} in $it", start.height >= 55.5.dp)
            val chip = compose.onNodeWithText("Other").getUnclippedBoundsInRoot()
            assertTrue("the goals are ${chip.height} in $it", chip.height >= 43.5.dp && chip.bottom <= start.top)
            did.clear()
            tap(it.games)
            assertEquals("$it", listOf<Any>("games"), did)
        }
    }

    @Test
    fun nothingIsClaimedAboutClassesUntilTheHistoryHasLoaded() {
        show(HomeUiState())
        compose.onNodeWithText("Browse classes").assertDoesNotExist()
        compose.onNodeWithText("Start ride").assertIsDisplayed()
    }
}
