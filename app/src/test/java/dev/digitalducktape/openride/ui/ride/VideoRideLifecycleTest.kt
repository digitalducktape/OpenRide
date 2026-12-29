@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package dev.digitalducktape.openride.ui.ride

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.digitalducktape.openride.core.data.InMemoryDatabaseRule
import dev.digitalducktape.openride.core.data.Profile
import dev.digitalducktape.openride.core.data.ProfileRepository
import dev.digitalducktape.openride.core.data.RideRepository
import dev.digitalducktape.openride.core.profile.ActiveProfileHolder
import dev.digitalducktape.openride.core.ride.ClassStage
import dev.digitalducktape.openride.core.ride.FakeBikeDataSource
import dev.digitalducktape.openride.core.ride.RideSessionManager
import dev.digitalducktape.openride.core.ride.RideSessionState
import dev.digitalducktape.openride.core.sensor.ConnectionState
import dev.digitalducktape.openride.core.telemetry.ClassFinishChoice
import dev.digitalducktape.openride.core.telemetry.DiscardReason
import dev.digitalducktape.openride.core.telemetry.RaceUse
import dev.digitalducktape.openride.core.telemetry.RecordingTelemetry
import dev.digitalducktape.openride.core.telemetry.RideEnd
import dev.digitalducktape.openride.core.telemetry.RideEntry
import dev.digitalducktape.openride.core.telemetry.RideTelemetryTracker
import dev.digitalducktape.openride.ui.classes.YouTubeEmbed
import dev.digitalducktape.openride.ui.theme.OpenRideTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The class screen against a live session, speaking as the page does: through the injected bridge. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w1280dp-h672dp-land-hdpi")
class VideoRideLifecycleTest {
    // Closed last, or the screen may still be reading from it.
    @get:Rule(order = 0) val database = InMemoryDatabaseRule()
    @get:Rule(order = 1) val compose = createAndroidComposeRule<ComponentActivity>()

    private val rideTime = TestScope()
    private val bike = FakeBikeDataSource()
    private lateinit var manager: RideSessionManager
    private val telemetry = RecordingTelemetry()
    private var screenOpen by mutableStateOf(true)
    private var raceHidden by mutableStateOf(false)
    private var summaryFor: Long? = null
    private var profileId = 0L

    @Before
    fun openClass() {
        val tracker = RideTelemetryTracker(
            MutableStateFlow<ConnectionState>(ConnectionState.Unavailable), MutableStateFlow(false), MutableStateFlow(false),
            MutableStateFlow<Boolean?>(null), { false }, rideTime.backgroundScope,
        )
        manager = RideSessionManager(
            bike, RideRepository(database.db, database.db.rideDao()), rideTime.backgroundScope,
            telemetry = telemetry, rideTracker = tracker,
        )
        val profiles = ProfileRepository(database.db.profileDao())
        profileId = runBlocking {
            profiles.createProfile(Profile(name = "Ed", avatarEmoji = "🚴", avatarColor = 0xFF00AAFF.toInt(), weightKg = null, ftp = null))
        }
        startClass()
        val viewModel = InRideViewModel(
            manager, bike, profiles,
            ActiveProfileHolder(ApplicationProvider.getApplicationContext()),
        )
        compose.setContent {
            OpenRideTheme {
                if (screenOpen) {
                    VideoRideScreen(viewModel, VIDEO, onRideEnded = { summaryFor = it }, raceHidden = raceHidden, onRaceHiddenChange = { raceHidden = it })
                }
            }
        }
    }

    @Test
    fun `leaving a class and coming back rebuilds the player where it was`() {
        assertTrue(page().contains("{ buildPlayer(0); }"))
        say { onDuration(1_800.0); onPosition(886.4); onPlayerMutedChanged(true) }

        leave()
        comeBack()

        assertTrue(page().contains("{ buildPlayer(886); }"))
        assertEquals(true, manager.classPlayback.bookmark(VIDEO).muted)
        compose.onNodeWithText("15:14").assertIsDisplayed() // 1800 - 886: known before the player reports
        compose.onNodeWithContentDescription("Unmute class").assertIsDisplayed()
    }

    @Test
    fun `coming back to a paused ride builds the player paused`() {
        assertTrue(page().contains("var wantPaused = false;"))
        leave()
        manager.pause()
        comeBack()

        assertTrue(page().contains("var wantPaused = true;"))
        assertEquals(RideSessionState.Paused, manager.state.value)
    }

    @Test
    fun `a destroyed player cannot pause, end or move the class of the session that follows`() {
        val stale = bridge()
        leave()
        manager.discard(DiscardReason.TOO_SHORT)
        startClass()
        comeBack()
        say { onPosition(12.0) }
        pedal()

        compose.runOnUiThread { stale.onPosition(1_700.0); stale.onPlayerPaused(); stale.onVideoEnded() }
        settle()

        assertEquals(RideSessionState.Active, manager.state.value)
        assertEquals(12.0, manager.classPlayback.bookmark(VIDEO).positionSec, 0.0)
        assertEquals(ClassStage.PLAYING, manager.classPlayback.bookmark(VIDEO).stage)
    }

    @Test
    fun `a callback already posted when its player goes is dropped`() {
        val bridge = bridge()
        compose.runOnUiThread {
            bridge.onPlayerPaused() // queued behind this block
            manager.classPlayback.attachPlayer()
        }
        settle()
        assertEquals(RideSessionState.Active, manager.state.value)
    }

    @Test
    fun `the current player still pauses and resumes the ride`() {
        say { onPlayerPaused() }
        assertEquals(RideSessionState.Paused, manager.state.value)
        say { onPlayerResumed() }
        assertEquals(RideSessionState.Active, manager.state.value)
    }

    @Test
    fun `a class ending under a pedaling rider asks, and Keep riding goes on recording`() {
        pedal()
        say { onVideoEnded() }

        compose.onNodeWithText("Class complete").assertIsDisplayed()
        assertEquals(RideSessionState.Active, manager.state.value)
        // Gone, so that resuming the ride can't replay the class from the start.
        assertNull(webView())

        compose.onNodeWithText("Keep riding").performClick()
        compose.onNodeWithText("Cooldown").assertIsDisplayed()
        val before = manager.elapsedSec.value
        pedal()
        assertTrue(manager.elapsedSec.value > before)
        assertNull(summaryFor)

        compose.onNodeWithText("Finish & save").performClick()
        awaitSummary()
        assertEquals(ClassFinishChoice.KEPT_RIDING, classFinish())
    }

    @Test
    fun `the choice and the cooldown survive leaving the screen`() {
        pedal()
        say { onVideoEnded() }
        leave()
        comeBack()
        compose.onNodeWithText("Keep riding").performClick()
        leave()
        comeBack()
        compose.onNodeWithText("Cooldown").assertIsDisplayed()
        assertNull(webView())
    }

    @Test
    fun `Finish and save ends the ride`() {
        pedal()
        say { onVideoEnded() }
        compose.onNodeWithText("Finish & save").performClick()
        awaitSummary()
        assertEquals(ClassFinishChoice.FINISHED, classFinish())
    }

    @Test
    fun `an unanswered choice saves the ride once the rider has gone`() {
        pedal()
        say { onVideoEnded() }
        bike.setMetrics(cadenceRpm = 0, resistancePercent = 40, powerWatts = 0)
        compose.mainClock.advanceTimeBy(30_000)
        settle()
        assertNull(summaryFor)

        compose.mainClock.advanceTimeBy(32_000)
        awaitSummary()
        assertEquals(ClassFinishChoice.AUTO_SAVED, classFinish())
    }

    @Test
    fun `a class ending with nobody pedaling finishes the ride as before`() {
        rideTime.advanceTimeBy(3_000)
        say { onVideoEnded() }
        awaitSummary()
        assertEquals(ClassFinishChoice.AUTO_SAVED, classFinish())
    }

    @Test
    fun `taking a class again races the first take`() {
        say { onDuration(1_800.0); onPosition(0.0) }
        pedal()
        compose.onNodeWithText("CLASS PR").assertDoesNotExist()
        compose.onNodeWithText("Hide race").assertDoesNotExist()
        say { onVideoEnded() }
        compose.onNodeWithText("Finish & save").performClick()
        awaitSummary()

        leave()
        manager.reset()
        startClass()
        comeBack()
        compose.onNodeWithText("CLASS PR").assertDoesNotExist() // Not playing yet.
        say { onDuration(1_800.0); onPosition(0.0) }
        pedal(watts = 700)
        compose.waitUntil(5_000) { settle(); compose.onAllNodesWithText("+2 ahead").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("CLASS PR").assertIsDisplayed()

        // The result stays up when the class is over.
        say { onVideoEnded() }
        compose.onNodeWithText("Two new personal records!").assertIsDisplayed()
        compose.onNodeWithText("+2 ahead").assertIsDisplayed()

        compose.onNodeWithText("Hide race").performClick()
        compose.onNodeWithText("CLASS PR").assertDoesNotExist()
        compose.onNodeWithText("Show race").performClick()
        compose.onNodeWithText("CLASS PR").assertIsDisplayed()

        // Usage metrics: no race the first time, and this one as the rider left it.
        compose.onNodeWithText("Hide race").performClick()
        compose.onNodeWithText("Finish & save").performClick()
        compose.waitUntil(5_000) { rideTime.runCurrent(); settle(); telemetry.events.count { it is RideEnd } == 2 }
        assertEquals(listOf(RaceUse.NONE, RaceUse.HIDDEN), telemetry.events.filterIsInstance<RideEnd>().map { it.race })
    }

    // --- Helpers -------------------------------------------------------------------------------

    private fun classFinish() = telemetry.events.filterIsInstance<RideEnd>().single().classFinish

    private fun startClass() {
        manager.start(profileId, videoId = VIDEO, entry = RideEntry.CLASSES, route = false)
    }

    private fun pedal(watts: Int = 150) {
        bike.setMetrics(cadenceRpm = 85, resistancePercent = 40, powerWatts = watts)
        rideTime.advanceTimeBy(3_000)
        rideTime.runCurrent()
        settle()
    }

    private fun leave() { screenOpen = false; settle(); assertNull(webView()) }

    private fun comeBack() { screenOpen = true; settle() }

    private fun settle() {
        compose.waitForIdle()
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdle()
    }

    private fun awaitSummary() {
        // The save runs on the session's own clock, not the screen's.
        compose.waitUntil(5_000) { rideTime.runCurrent(); shadowOf(Looper.getMainLooper()).idle(); summaryFor != null }
        assertTrue(manager.state.value is RideSessionState.Finished)
    }

    private fun say(callbacks: ClassPlayerBridge.() -> Unit) {
        val bridge = bridge()
        compose.runOnUiThread { bridge.callbacks() }
        settle()
    }

    private fun bridge(): ClassPlayerBridge {
        compose.waitForIdle()
        return shadowOf(webView()!!).getJavascriptInterface(YouTubeEmbed.BRIDGE_NAME) as ClassPlayerBridge
    }

    private fun page(): String {
        compose.waitForIdle()
        return shadowOf(webView()!!).lastLoadDataWithBaseURL.data
    }

    private fun webView(): WebView? = compose.activity.window.decorView.findWebView()

    private fun View.findWebView(): WebView? = when (this) {
        is WebView -> this
        is ViewGroup -> (0 until childCount).firstNotNullOfOrNull { getChildAt(it).findWebView() }
        else -> null
    }

    private companion object {
        const val VIDEO = "abcdefghijk"
    }
}
