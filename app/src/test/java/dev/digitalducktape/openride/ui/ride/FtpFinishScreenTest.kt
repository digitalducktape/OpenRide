package dev.digitalducktape.openride.ui.ride

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.digitalducktape.openride.core.data.FtpTestStatus
import dev.digitalducktape.openride.core.ride.FtpTestLiveState
import dev.digitalducktape.openride.core.ride.FtpTestOutcome
import dev.digitalducktape.openride.core.ride.FtpTestWorkout
import dev.digitalducktape.openride.core.ride.GuidedFlashEvent
import dev.digitalducktape.openride.core.ride.IntervalBeep
import dev.digitalducktape.openride.core.ride.IntervalKind
import dev.digitalducktape.openride.core.ride.RideGoal
import dev.digitalducktape.openride.core.ride.RideSessionState
import dev.digitalducktape.openride.core.route.RoutePosition
import dev.digitalducktape.openride.core.sensor.BikeMetrics
import dev.digitalducktape.openride.ui.theme.OpenRideTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The minutes after an FTP test's 20 minutes: the finish flag, the result, and the stepped cooldown. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w1280dp-h672dp-land-hdpi")
class FtpFinishScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val test = FtpTestWorkout(targetFtpWatts = 215)
    private val outcome = FtpTestOutcome(FtpTestStatus.VALID, scoredAvgWatts = 245)
    private val cooldown = InRideUiState(
        elapsedSec = checkNotNull(test.scoredSegment).endSec + 2,
        sessionState = RideSessionState.Active,
        goal = RideGoal.FtpTest(test),
        ftp = 215,
        metrics = BikeMetrics(cadenceRpm = 90, resistancePercent = 22, powerWatts = 88, speedMph = 14.8),
        ftpTestLive = FtpTestLiveState(
            inScoredBlock = false, scoredElapsedSec = 1200, scoredDurationSec = 1200, scoredAvgWatts = 245, live3sWatts = 88,
            targetWatts = test.targetScoredAvgWatts, currentProfileFtp = 215, projectedFtpWatts = 233, pacingPrompt = "",
            manualPauseExceeded = false, tooHotWarningActive = false, completedOutcome = outcome,
        ),
    )

    /** Changes the screen's input, then lets [ms] of animation run. */
    private fun after(ms: Long, change: () -> Unit) {
        compose.runOnUiThread(change)
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(ms)
        compose.waitForIdle()
    }

    private fun bounds(text: String) = compose.onNodeWithText(text).assertIsDisplayed().fetchSemanticsNode().boundsInRoot

    @Test
    fun `the cooldown fits between the header and a route, which makes way for the result`() {
        var model by mutableStateOf<FtpFinishModel?>(FtpFinishModel.from(outcome, previousFtp = 215))
        val state = cooldown.copy(
            routePosition = RoutePosition(distanceAlongMeters = 1_609.34, totalDistanceMeters = 4_828.02, elevationMeters = 120.0, gradePercent = 3.5),
        )
        compose.setContent {
            OpenRideTheme {
                InRideContent(
                    state, onPauseResume = {}, onEndRide = {}, onStayPaused = {},
                    dockedMusicPanel = { Box(Modifier.size(296.dp, 56.dp).testTag("music")) },
                    ftpFinishModel = model, forcedFtpFinishStage = FtpFinishStage.Card, forcedFtpCardClockSec = 2.6f,
                )
            }
        }
        val rootCenter = compose.onRoot().fetchSemanticsNode().boundsInRoot.center.x
        val blocks = compose.onNode(hasContentDescription("Now Cooldown 1 of 4", substring = true)).fetchSemanticsNode().boundsInRoot
        val music = compose.onNodeWithTag("music").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        for (label in listOf("✓ 85–95", "max 25%", "Active Recovery")) {
            assertTrue("$label is above the workout", bounds(label).bottom <= blocks.top)
        }
        assertTrue("the result is above the numbers", bounds("Cooldown · easy spin").bottom <= bounds("OUTPUT (W)").top)
        assertTrue("music is below cadence target", music.top >= bounds("✓ 85–95").bottom)
        assertTrue("music is above the workout", music.bottom <= blocks.top)
        assertTrue("Output stays centered", abs(bounds("OUTPUT (W)").center.x - rootCenter) <= 2f)

        after(500L) { model = null }
        val route = bounds("+3.5% grade  •  2.00 mi to go")
        val musicAfter = compose.onNodeWithTag("music").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val nextBtn = compose.onNode(hasContentDescription("Next interval")).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        for (label in listOf("✓ 85–95", "max 25%", "Active Recovery", "OUTPUT (W)")) {
            assertTrue("$label ${bounds(label)} is above the route $route", bounds(label).bottom <= route.top)
        }
        assertTrue("the effort is above the numbers", bounds("Spin it out").bottom <= bounds("OUTPUT (W)").top)
        assertTrue("next interval sits below max resistance", nextBtn.top >= bounds("max 25%").bottom)
        assertTrue("next interval sits below effort pill", nextBtn.top >= bounds("Spin it out").bottom)
        assertTrue("next interval stays above route", nextBtn.bottom <= route.top)
        assertTrue("music sits below cadence target", musicAfter.top >= bounds("✓ 85–95").bottom)
        assertTrue("music stays above route", musicAfter.bottom <= route.top)
    }

    @Test
    fun `stopping the pedals during the result doesn't wave the flag again`() {
        compose.mainClock.autoAdvance = false
        var state by mutableStateOf(cooldown)
        var model by mutableStateOf<FtpFinishModel?>(FtpFinishModel.from(outcome, previousFtp = 215))
        compose.setContent {
            OpenRideTheme {
                InRideContent(
                    state, onPauseResume = {}, onEndRide = {}, onStayPaused = {},
                    ftpFinishModel = model, onDismissFtpFinish = { model = null },
                )
            }
        }
        compose.mainClock.advanceTimeBy(5_000L)
        compose.onNodeWithText("NEW FTP").assertIsDisplayed()

        after(2_000L) { state = cooldown.copy(sessionState = RideSessionState.Paused, autoPaused = true) }
        compose.onAllNodesWithText("NEW FTP").assertCountEquals(0)

        after(500L) { state = cooldown }
        compose.onNodeWithText("NEW FTP").assertIsDisplayed()
        compose.onNodeWithText("233 W").assertIsDisplayed()
    }

    @Test
    fun `a change of interval the sensors missed doesn't flash once they are back`() {
        fun edge(): Int {
            val root = compose.activity.window.decorView
            val bmp = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
            root.draw(Canvas(bmp))
            return bmp.getPixel(0, root.height / 3)
        }
        compose.mainClock.autoAdvance = false
        var state by mutableStateOf(cooldown.copy(elapsedSec = 100))
        var flash by mutableStateOf<GuidedFlashEvent?>(null)
        compose.setContent {
            OpenRideTheme {
                InRideContent(state, onPauseResume = {}, onEndRide = {}, onStayPaused = {}, flashEvent = flash)
            }
        }
        compose.mainClock.advanceTimeBy(500L)
        val calm = edge()

        after(150L) { flash = GuidedFlashEvent(1L, IntervalBeep.Go, IntervalKind.Hard) }
        assertNotEquals("the flash shows in this test", calm, edge())
        compose.mainClock.advanceTimeBy(2_000L)
        assertEquals(calm, edge())

        after(300L) { state = state.copy(sensorsOffline = true) }
        after(1_000L) { flash = GuidedFlashEvent(2L, IntervalBeep.Go, IntervalKind.Hard) }
        after(150L) { state = state.copy(sensorsOffline = false) }
        assertEquals(calm, edge())
    }

    @Test
    fun `the test's status makes way for the countdown in the middle of the screen`() {
        fun shown(text: String) = compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().size
        var state by mutableStateOf(cooldown.copy(elapsedSec = test.totalSec - 20))
        compose.setContent {
            OpenRideTheme { InRideContent(state, onPauseResume = {}, onEndRide = {}, onStayPaused = {}) }
        }
        assertEquals(1, shown("TEST DONE"))
        after(100L) { state = state.copy(elapsedSec = test.totalSec - 2) }
        assertEquals(1, shown("WORKOUT ENDING"))
        assertEquals(0, shown("TEST DONE"))
    }

    @Test
    fun `the result never says the FTP is already set`() {
        val models = listOf(
            FtpFinishModel.from(outcome, previousFtp = null),
            FtpFinishModel.from(outcome, previousFtp = 215),
            FtpFinishModel.from(outcome, previousFtp = 300),
            FtpFinishModel.from(FtpTestOutcome(FtpTestStatus.SENSOR_DROPOUT, null), previousFtp = 215),
        )
        for (said in models.flatMap { listOf(it.eyebrow, it.subline) }) {
            for (claim in listOf("FTP set", "saved", "are ready", "personal best")) assertFalse("\"$said\"", said.contains(claim, ignoreCase = true))
        }
    }
}
