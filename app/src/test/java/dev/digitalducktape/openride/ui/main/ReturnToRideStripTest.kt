package dev.digitalducktape.openride.ui.main

import androidx.compose.ui.test.assertIsDisplayed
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
class ReturnToRideStripTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun pausedClassShowsStatusAndResumesRide() {
        var returned = 0
        compose.setContent {
            OpenRideTheme {
                ReturnToRideStrip(
                    session = ActiveSessionInfo(profileId = 1L, videoId = "classA", isGameRide = false),
                    state = RideSessionState.Paused,
                    elapsedSec = 75,
                    autoPaused = false,
                    onReturn = { returned++ },
                )
            }
        }
        compose.onNodeWithText("Class").assertIsDisplayed()
        compose.onNodeWithText("Paused").assertIsDisplayed()
        compose.onNodeWithText("01:15").assertIsDisplayed()
        compose.onNodeWithText("Resume ride →").performClick()
        assertEquals(1, returned)
    }
}
