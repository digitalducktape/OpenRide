package dev.digitalducktape.openride.ui.navigation

import android.content.Context
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.digitalducktape.openride.AppContainer
import dev.digitalducktape.openride.core.data.Profile
import dev.digitalducktape.openride.core.data.Ride
import dev.digitalducktape.openride.core.ride.RideGoal
import dev.digitalducktape.openride.core.ride.RideSessionState
import dev.digitalducktape.openride.core.telemetry.Consent
import dev.digitalducktape.openride.ui.theme.OpenRideTheme
import java.time.Duration
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The whole app, from launch: the rider says who they are, lands on Home and rides again what they rode before. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w1280dp-h672dp-land-hdpi")
class HomeToClassTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val container = AppContainer(ApplicationProvider.getApplicationContext<Context>())

    private fun open(change: (Ride) -> Ride = { it }) {
        container.telemetryConsent.set(Consent.Declined)
        runBlocking {
            val rider = container.profileRepository.createProfile(Profile(name = "Rider One", avatarEmoji = "🚴", avatarColor = 0, weightKg = null, ftp = 200))
            container.rideRepository.saveRide(
                change(Ride(
                    profileId = rider, startEpochMs = 1_765_000_000_000, durationSec = 1_812, avgCadence = 80, maxCadence = 100,
                    avgPower = 150, maxPower = 300, avgResistance = 40, outputKj = 290.0, calories = null, videoId = "climb",
                    classTitle = "30 min climb", classCreator = "Hill Club", classLengthSec = 1_812, classFinished = true, classOutputKj = 268.0,
                )),
                emptyList(),
            )
        }
        compose.setContent { OpenRideTheme { OpenRideNavHost(container) } }
        // Asked on every launch, even with one rider.
        waitForText("Who's riding?")
        waitForText("Rider One").performClick()
    }

    @Test
    fun `looking at the last class records nothing until it is started`() {
        open()
        waitForText("Details").performClick()
        waitForText("268 kJ, your best")
        assertEquals(RideSessionState.Idle, container.rideSessionManager.state.value)

        waitForText("Back").performClick()
        waitForText("Try to beat your PR")
        waitForText("Details").performClick()
        waitForText("Start class").performClick()
        compose.waitForIdle()
        assertEquals("climb", container.rideSessionManager.activeSession.value?.videoId)
        compose.onNodeWithText("Start class").assertDoesNotExist()
    }

    @Test
    fun `Home starts the last class in one tap`() {
        open()
        waitForText("Try to beat your PR").performClick()
        compose.waitForIdle()
        assertEquals("climb", container.rideSessionManager.activeSession.value?.videoId)
    }

    @Test
    fun `History takes a class again from its page`() {
        open()
        waitForText("History").performClick()
        waitForText("Ride again").performClick()
        waitForText("268 kJ, your best")
        assertEquals(RideSessionState.Idle, container.rideSessionManager.state.value)
        waitForText("Start class").performClick()
        compose.waitForIdle()
        assertEquals("climb", container.rideSessionManager.activeSession.value?.videoId)
    }

    @Test
    fun `History starts a Just Ride again with the goal it had`() {
        open { it.copy(videoId = null, classTitle = null, goalSec = 1_800) }
        waitForText("History").performClick()
        waitForText("Ride again").performClick()
        compose.waitForIdle()
        assertNull(container.rideSessionManager.activeSession.value!!.videoId)
        assertEquals(RideGoal.Duration(1_800), container.rideSessionManager.goal.value)
    }

    @Test
    fun `switching rider asks again`() {
        open()
        waitForText("Try to beat your PR")
        waitForText("Rider One").performClick()
        waitForText("Who's riding?")
        waitForText("Rider One").performClick()
        waitForText("Try to beat your PR")
    }

    @Test
    fun `a length on Home opens the classes of that length`() {
        open()
        waitForText("45 min").performClick()
        waitForText("About 45 min")
    }

    private fun waitForText(text: String): SemanticsNodeInteraction {
        compose.waitUntil(20_000) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200))
            compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()
        }
        return compose.onAllNodesWithText(text).onFirst()
    }
}
