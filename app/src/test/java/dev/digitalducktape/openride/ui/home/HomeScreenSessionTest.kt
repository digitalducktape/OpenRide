package dev.digitalducktape.openride.ui.home

import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.digitalducktape.openride.core.ride.ActiveSessionInfo
import dev.digitalducktape.openride.core.ride.RideSessionState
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

    @Test
    fun activeClassOffersReturnAndExplicitNewJustRideWithGoalEditingDisabled() {
        var returned = 0
        var requestedNew = 0
        compose.setContent {
            OpenRideTheme {
                HomeScreen(
                    uiState = HomeUiState(
                        sessionState = RideSessionState.Paused,
                        activeSession = ActiveSessionInfo(1L, "classA", false),
                    ),
                    onStartRide = { returned++ },
                    onSetGoal = {},
                    onOpenGames = {},
                    onStartNewJustRide = { requestedNew++ },
                )
            }
        }
        compose.onNodeWithText("Set goal").assertIsNotEnabled()
        compose.onNodeWithText("Resume class").performClick()
        compose.onNodeWithText("Start Just Ride").performClick()
        assertEquals(1, returned)
        assertEquals(1, requestedNew)
    }
}
