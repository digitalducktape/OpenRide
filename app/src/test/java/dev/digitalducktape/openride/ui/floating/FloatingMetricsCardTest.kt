package dev.digitalducktape.openride.ui.floating

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.digitalducktape.openride.core.ride.FtpTestWorkout
import dev.digitalducktape.openride.core.ride.IntervalWorkout
import dev.digitalducktape.openride.core.ride.LiveAggregates
import dev.digitalducktape.openride.core.ride.RideGoal
import dev.digitalducktape.openride.core.ride.RideSessionState
import dev.digitalducktape.openride.core.sensor.BikeMetrics
import dev.digitalducktape.openride.core.sensor.ConnectionState
import dev.digitalducktape.openride.ui.ride.InRideUiState
import dev.digitalducktape.openride.ui.theme.OpenRideTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The floating card's controls, as a rider taps them (#100). */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w1280dp-h672dp-land")
class FloatingMetricsCardTest {

    @get:Rule
    val compose = createComposeRule()

    private val ride = InRideUiState(
        elapsedSec = 754,
        sessionState = RideSessionState.Active,
        metrics = BikeMetrics(cadenceRpm = 88, resistancePercent = 42, powerWatts = 186, speedMph = 19.4),
        aggregates = LiveAggregates(avgCadence = 84, maxCadence = 102, avgPower = 161, maxPower = 244, avgResistance = 39, outputKj = 121.394),
        distanceMiles = 3.92,
    )

    /** The ride with a strap, live at [bpm] or lost (`null`), for a rider with or without a max heart rate. */
    private fun withHeartRate(bpm: Int?, maxHr: Int? = 185) = InRideUiState(
        elapsedSec = ride.elapsedSec,
        sessionState = ride.sessionState,
        metrics = ride.metrics,
        aggregates = ride.aggregates,
        distanceMiles = ride.distanceMiles,
        maxHeartRateBpm = maxHr,
        heartRateBpm = bpm,
        heartRatePaired = true,
        heartRateConnectionState = if (bpm != null) ConnectionState.Connected else ConnectionState.Disconnected,
    )

    private var shown by mutableStateOf(ride)
    private var mode by mutableStateOf(FloatingMode.Compact)
    private var scale by mutableStateOf(1f)
    private var row by mutableStateOf(FloatingMetricId.DEFAULT_ROW)
    private var details by mutableStateOf(false)
    private var seeThrough by mutableStateOf(false)
    private var pauses = 0
    private var ends = 0
    private var opens = 0
    private var closes = 0

    private fun show(state: InRideUiState = ride, withAppButtons: Boolean = true) {
        shown = state
        compose.setContent {
            OpenRideTheme {
                FloatingMetricsCard(
                    modifier = Modifier.testTag("card"),
                    state = FloatingMetricsState(shown),
                    mode = mode,
                    scale = scale,
                    row = row,
                    details = details,
                    seeThrough = seeThrough,
                    actions = FloatingMetricsActions(
                        onModeChange = { mode = it },
                        onScaleChange = { scale = it },
                        onRowChange = { row = it },
                        onPauseResume = { pauses++ },
                        onEnd = { ends++ },
                        onOpenApp = if (withAppButtons) ({ opens++ }) else null,
                        onClose = if (withAppButtons) ({ closes++ }) else null,
                        onDetailsChange = { details = it },
                        onSeeThroughChange = { seeThrough = it },
                    ),
                )
            }
        }
    }

    @Test
    fun `the compact row shows the time and the bike's three numbers`() {
        show()
        compose.onNodeWithText("12:34").assertIsDisplayed()
        compose.onNodeWithText("186").assertIsDisplayed()
        compose.onNodeWithText("88").assertIsDisplayed()
        compose.onNodeWithText("42").assertIsDisplayed()
    }

    @Test
    fun `an interval countdown takes the clock's place until the workout is done`() {
        show(ride.copy(goal = RideGoal.Intervals(IntervalWorkout.FourByFour))) // 12:34 in: 2:34 into Hard 1
        compose.onNodeWithText("1:26").assertIsDisplayed()
        compose.onNodeWithText("Hard 1 of 4").assertIsDisplayed()
        compose.onNodeWithText("12:34").assertDoesNotExist()

        mode = FloatingMode.Expanded
        details = true
        compose.onNodeWithText("Aim for 90–105 rpm").assertIsDisplayed()
        compose.onNodeWithText("12:34").assertIsDisplayed() // the ride's own time, under More stats

        mode = FloatingMode.Compact
        shown = ride.copy(goal = RideGoal.Intervals(IntervalWorkout.FourByFour), elapsedSec = 2_710)
        compose.onNodeWithText("45:10").assertIsDisplayed()
        compose.onNodeWithText("Workout done").assertIsDisplayed()
    }

    @Test
    fun `the card asks for each cooldown step's own cadence`() {
        val test = FtpTestWorkout(targetFtpWatts = 200)
        mode = FloatingMode.Expanded
        show(ride.copy(goal = RideGoal.FtpTest(test), elapsedSec = test.totalSec - 30))
        compose.onNodeWithText("Cooldown 4 of 4").assertIsDisplayed()
        compose.onNodeWithText("Aim for 55–65 rpm").assertIsDisplayed()
    }

    @Test
    fun `tapping the card expands it, and show less collapses it`() {
        show()
        // The surface is one merged node whose centre is the Pause button: tap the time instead.
        compose.onNodeWithText("12:34", useUnmergedTree = true).performClick()
        assertEquals(FloatingMode.Expanded, mode)
        assertEquals(0, pauses)
        compose.onNodeWithText("Output", useUnmergedTree = true).assertIsDisplayed()

        compose.onNodeWithContentDescription("Show less").performClick()
        assertEquals(FloatingMode.Compact, mode)

        compose.onNodeWithContentDescription("Show full card").performClick()
        assertEquals(FloatingMode.Expanded, mode)
    }

    @Test
    fun `more stats folds averages and bests away until opened`() {
        mode = FloatingMode.Expanded
        show()
        compose.onNodeWithText("Best output").assertDoesNotExist()
        compose.onNodeWithText("More stats").performClick()
        assertEquals(true, details)
        compose.onNodeWithText("Best output").assertIsDisplayed()
        compose.onNodeWithText("244 W").assertIsDisplayed()
        compose.onNodeWithText("3.92 mi").assertIsDisplayed()
    }

    @Test
    fun `card settings shrink it to a bubble, and a tap brings it back`() {
        mode = FloatingMode.Expanded
        show()
        compose.onNodeWithContentDescription("Card settings").performClick()
        compose.onNodeWithText("Shrink to bubble").performClick()
        assertEquals(FloatingMode.Bubble, mode)
        compose.onNodeWithText("186", useUnmergedTree = true).performClick()
        assertEquals(FloatingMode.Compact, mode)
    }

    @Test
    fun `the bubble shows output, cadence and resistance`() {
        mode = FloatingMode.Bubble
        show()
        compose.onNodeWithContentDescription("186 watts, 88 rpm, resistance 42 percent").assertIsDisplayed()
    }

    @Test
    fun `the bubble says when the ride is paused`() {
        mode = FloatingMode.Bubble
        show(ride.copy(sessionState = RideSessionState.Paused))
        compose.onNodeWithContentDescription("Paused", substring = true).assertIsDisplayed()
    }

    @Test
    fun `card settings switch see-through on and off`() {
        mode = FloatingMode.Expanded
        show()
        compose.onNodeWithContentDescription("Card settings").performClick()
        compose.onNodeWithText("See-through").performClick()
        assertEquals(true, seeThrough)
        // Still in settings after the change, so the rider can switch it back.
        compose.onNodeWithContentDescription("See-through").performClick()
        assertEquals(false, seeThrough)
        compose.onNodeWithText("Done").performClick()
        compose.onNodeWithText("Output", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun `pause works from the compact row`() {
        show()
        compose.onNodeWithContentDescription("Pause ride").performClick()
        assertEquals(1, pauses)
    }

    @Test
    fun `ending asks first, and keep riding cancels`() {
        mode = FloatingMode.Expanded
        show()
        compose.onNodeWithText("End").performClick()
        assertEquals(0, ends)
        compose.onNodeWithText("End and save?").assertIsDisplayed()
        compose.onNodeWithText("Keep riding").performClick()
        assertEquals(0, ends)

        compose.onNodeWithText("End").performClick()
        compose.onNodeWithText("End ride").performClick()
        assertEquals(1, ends)
    }

    @Test
    fun `card settings set the size`() {
        mode = FloatingMode.Expanded
        show()
        compose.onNodeWithContentDescription("Card settings").performClick()
        compose.onNodeWithText("Large").performClick()
        assertEquals(1.2f, scale)
        compose.onNodeWithText("Done").performClick()
        compose.onNodeWithText("More stats").assertIsDisplayed()
    }

    @Test
    fun `card settings choose the collapsed row`() {
        mode = FloatingMode.Expanded
        show()
        compose.onNodeWithContentDescription("Card settings").performClick()
        compose.onNodeWithText("Distance").performClick()
        assertEquals(
            listOf(FloatingMetricId.Cadence, FloatingMetricId.Output, FloatingMetricId.Resistance, FloatingMetricId.HeartRate, FloatingMetricId.Distance),
            row,
        )
        compose.onNodeWithText("Cadence").performClick()
        assertEquals(false, FloatingMetricId.Cadence in row)
    }

    @Test
    fun `inside OpenRide there is no open-app or hide button`() {
        mode = FloatingMode.Expanded
        show(withAppButtons = false)
        compose.onNodeWithText("Open OpenRide").assertDoesNotExist()
        compose.onNodeWithContentDescription("Card settings").performClick()
        compose.onNodeWithText("Hide until I leave OpenRide").assertDoesNotExist()
    }

    @Test
    fun `offline sensors show dashes and say why`() {
        show(ride.copy(sensorsOffline = true))
        compose.onNodeWithText("Sensors offline").assertIsDisplayed()
    }

    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test
    fun `power gauge keeps card width and appears only when FTP is positive outside the bubble`() {
        show()
        for (view in FloatingMode.entries) {
            for (see in listOf(false, true)) {
                mode = view
                seeThrough = see
                shown = ride.copy(ftp = null)
                compose.waitForIdle()
                val without = cardSize()
                for (ftp in listOf(0, 210)) {
                    shown = ride.copy(ftp = ftp)
                    compose.waitForIdle()
                    val size = cardSize()
                    assertEquals("$view see-through $see FTP $ftp", without.width, size.width)
                    if (ftp > 0 && view != FloatingMode.Bubble) {
                        assertTrue("$view grew vertically", size.height > without.height)
                    } else {
                        assertEquals(without.height, size.height)
                    }
                    val gauge = compose.onNodeWithContentDescription("Power zone 3, Tempo")
                    if (ftp > 0 && view != FloatingMode.Bubble) gauge.assertIsDisplayed()
                    else gauge.assertDoesNotExist()
                }
            }
        }
    }

    @Test
    fun `offline power leaves a neutral gauge when FTP is set`() {
        show(ride.copy(ftp = 210, sensorsOffline = true))
        compose.onNodeWithContentDescription("Power zones").assertIsDisplayed()
        compose.onNodeWithContentDescription("Power zone 3, Tempo").assertDoesNotExist()
    }

    // --- Heart-rate zones ---------------------------------------------------------------------

    private fun cardSize() = compose.onNodeWithTag("card").fetchSemanticsNode().size

    @Test
    fun `without a max heart rate no view shows zones`() {
        details = true
        show(withHeartRate(138, maxHr = null))
        for (view in listOf(FloatingMode.Compact, FloatingMode.Expanded)) {
            for (see in listOf(false, true)) {
                mode = view
                seeThrough = see
                compose.waitForIdle()
                val label = if (view == FloatingMode.Compact) "HR" else "Heart rate"
                compose.onNodeWithText(label).assertIsDisplayed()
                compose.onNodeWithText("138", substring = true).assertIsDisplayed()
                compose.onNodeWithText("Z3").assertDoesNotExist()
                compose.onNodeWithContentDescription("zone", substring = true, ignoreCase = true).assertDoesNotExist()
            }
        }
    }

    @Test
    fun `the solid row shows the zone gauge under the heart rate`() {
        show(withHeartRate(138))
        compose.onNodeWithText("138").assertIsDisplayed()
        compose.onNodeWithText("HR").assertIsDisplayed()
        compose.onNodeWithContentDescription("Heart rate zone 3, Aerobic").assertIsDisplayed()
    }

    @Test
    fun `the see-through row keeps the heart rate gauge and names the zone`() {
        seeThrough = true
        show(withHeartRate(138))
        compose.onNodeWithText("138").assertIsDisplayed()
        compose.onNodeWithContentDescription("Heart rate zone 3, Aerobic").assertIsDisplayed()
    }

    @GraphicsMode(GraphicsMode.Mode.NATIVE) // Real fonts, so the sizes are the ones riders see.
    @Test
    fun `the row keeps its size as the heart rate drops out, comes back and changes digits`() {
        show(withHeartRate(138))
        for (see in listOf(false, true)) {
            seeThrough = see
            shown = withHeartRate(138)
            compose.waitForIdle()
            val live = cardSize()
            for (bpm in listOf(null, 88, 184)) {
                shown = withHeartRate(bpm)
                compose.waitForIdle()
                assertEquals("see-through $see at $bpm bpm", live, cardSize())
            }
        }
    }

    @Test
    fun `a lost signal leaves the row without a zone`() {
        seeThrough = true
        show(withHeartRate(null))
        compose.onNodeWithText("--").assertIsDisplayed()
        compose.onNodeWithContentDescription("Zone", substring = true).assertDoesNotExist()
        compose.onNodeWithText("888").assertDoesNotExist()
    }

    @GraphicsMode(GraphicsMode.Mode.NATIVE) // Real fonts, so the sizes are the ones riders see.
    @Test
    fun `expanded primary row keeps the heart rate zone visible and stable when signal drops out`() {
        mode = FloatingMode.Expanded
        show(withHeartRate(138))
        for (see in listOf(false, true)) {
            seeThrough = see
            shown = withHeartRate(138)
            compose.waitForIdle()
            compose.onNodeWithText("138").assertIsDisplayed()
            compose.onNodeWithContentDescription("Heart rate zone 3, Aerobic").assertIsDisplayed()
            val live = cardSize()
            shown = withHeartRate(null)
            compose.waitForIdle()
            compose.onNodeWithText("--").assertIsDisplayed()
            compose.onNodeWithContentDescription("Zone", substring = true).assertDoesNotExist()
            assertEquals("see-through $see", live, cardSize())
        }
    }

    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test
    fun `power and heart rate gauges share a baseline without widening either card`() {
        val liveRide = withHeartRate(138).copy(ftp = 210)
        show(liveRide)
        for (view in listOf(FloatingMode.Compact, FloatingMode.Expanded)) {
            mode = view
            for (see in listOf(false, true)) {
                seeThrough = see
                compose.waitForIdle()
                val card = cardSize()
                val powerGauge = compose.onNodeWithContentDescription("Power zone 3, Tempo", useUnmergedTree = true)
                val hrGauge = compose.onNodeWithContentDescription("Heart rate zone 3, Aerobic", useUnmergedTree = true)
                powerGauge.assertIsDisplayed()
                hrGauge.assertIsDisplayed()
                if (view == FloatingMode.Compact) {
                    assertEquals(powerGauge.fetchSemanticsNode().boundsInRoot.bottom, hrGauge.fetchSemanticsNode().boundsInRoot.bottom, 1f)
                }
                shown = withHeartRate(138, maxHr = null).copy(ftp = null)
                compose.waitForIdle()
                assertEquals(card.width, cardSize().width)
                shown = liveRide
                compose.waitForIdle()
            }
        }
    }

    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test
    fun `compact width stays steady across one two and three digit watts`() {
        show(ride.copy(ftp = 210))
        val threeDigits = cardSize().width
        for (watts in listOf(5, 99, 100, 999)) {
            shown = ride.copy(ftp = 210, metrics = ride.metrics.copy(powerWatts = watts))
            compose.waitForIdle()
            assertEquals(threeDigits, cardSize().width)
        }
    }

    @Test
    fun `peak zones render cleanly without rising markers in compact and expanded`() {
        val highHr = withHeartRate(185)
        show(highHr.copy(ftp = 210, metrics = highHr.metrics.copy(powerWatts = 420)))
        for (view in listOf(FloatingMode.Compact, FloatingMode.Expanded)) {
            mode = view
            compose.onNodeWithContentDescription("Power zone 7, Neuromuscular").assertIsDisplayed()
            compose.onNodeWithContentDescription("Heart rate zone 5, Peak").assertIsDisplayed()
        }
    }

    @Test
    fun `the bubble is the same with zones as without`() {
        mode = FloatingMode.Bubble
        show(withHeartRate(138, maxHr = null))
        for (see in listOf(false, true)) {
            seeThrough = see
            shown = withHeartRate(138, maxHr = null)
            compose.waitForIdle()
            val without = cardSize()
            shown = withHeartRate(138)
            compose.waitForIdle()
            assertEquals(without, cardSize())
            compose.onNodeWithContentDescription("186 watts, 88 rpm, resistance 42 percent").assertIsDisplayed()
            compose.onNodeWithText("138", useUnmergedTree = true).assertDoesNotExist()
        }
    }
}
