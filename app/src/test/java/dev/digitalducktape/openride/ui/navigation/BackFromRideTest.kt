package dev.digitalducktape.openride.ui.navigation

import android.content.Context
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.digitalducktape.openride.AppContainer
import dev.digitalducktape.openride.core.data.Profile
import dev.digitalducktape.openride.core.ride.RideSessionState
import dev.digitalducktape.openride.ui.theme.OpenRideTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/** The rider's report: leave Just Ride with Back, come back in, and the clock must carry on. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w1280dp-h672dp-land-hdpi")
class BackFromRideTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `the clock carries on after Back and returning to Just Ride`() {
        val container = AppContainer(ApplicationProvider.getApplicationContext<Context>())
        val id = runBlocking { container.profileRepository.createProfile(Profile(name = "Rider One", avatarEmoji = "🚴", avatarColor = 0, weightKg = null, ftp = 200)) }
        container.activeProfileHolder.setActiveProfile(id)
        compose.setContent { OpenRideTheme { OpenRideNavHost(container) } }

        waitForText("Rider One").performClick()
        waitForText("Start ride").performClick()
        val manager = container.rideSessionManager
        ride { manager.elapsedSec.value >= 3 }

        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        waitForText("Pause ride").performClick()
        compose.waitForIdle()
        assertEquals(RideSessionState.Paused, manager.state.value)
        val left = manager.elapsedSec.value

        waitForText("Resume ride").performClick()
        assertEquals(RideSessionState.Active, manager.state.value)
        waitForText("%02d:%02d".format((left + 1) / 60, (left + 1) % 60)).assertIsDisplayed()
    }

    private fun waitForText(text: String): SemanticsNodeInteraction {
        ride { compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }
        return compose.onAllNodesWithText(text).onFirst()
    }

    /** Lets the app's own clock run until [done]. */
    private fun ride(done: () -> Boolean) = compose.waitUntil(20_000) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200))
        done()
    }
}
