package dev.digitalducktape.openride.ui.floating

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.digitalducktape.openride.core.ride.LiveAggregates
import dev.digitalducktape.openride.core.ride.RideSessionState
import dev.digitalducktape.openride.core.sensor.BikeMetrics
import dev.digitalducktape.openride.ui.ride.InRideUiState
import dev.digitalducktape.openride.ui.theme.OpenRideTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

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
        aggregates = LiveAggregates(avgCadence = 84, maxCadence = 102, avgPower = 161, maxPower = 244, avgResistance = 39),
        distanceMiles = 3.92,
    )

    private var mode by mutableStateOf(FloatingMode.Compact)
    private var scale by mutableStateOf(1f)
    private var row by mutableStateOf(FloatingMetricId.DEFAULT_ROW)
    private var details by mutableStateOf(false)
    private var background by mutableStateOf(FloatingBackground.Solid)
    private var pauses = 0
    private var ends = 0
    private var opens = 0
    private var closes = 0

    private fun show(state: InRideUiState = ride, withAppButtons: Boolean = true) {
        compose.setContent {
            OpenRideTheme {
                FloatingMetricsCard(
                    state = FloatingMetricsState(state),
                    mode = mode,
                    scale = scale,
                    row = row,
                    details = details,
                    background = background,
                    actions = FloatingMetricsActions(
                        onModeChange = { mode = it },
                        onScaleChange = { scale = it },
                        onRowChange = { row = it },
                        onPauseResume = { pauses++ },
                        onEnd = { ends++ },
                        onOpenApp = if (withAppButtons) ({ opens++ }) else null,
                        onClose = if (withAppButtons) ({ closes++ }) else null,
                        onDetailsChange = { details = it },
                        onBackgroundChange = { background = it },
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
    fun `card settings make the card see-through, and stay readable while open`() {
        mode = FloatingMode.Expanded
        show()
        compose.onNodeWithContentDescription("Card settings").performClick()
        compose.onNodeWithText("Clear").performClick()
        assertEquals(FloatingBackground.Clear, background)
        // Still in settings after the change, so the rider can switch again.
        compose.onNodeWithText("Half").performClick()
        assertEquals(FloatingBackground.Half, background)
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
            listOf(FloatingMetricId.Output, FloatingMetricId.Cadence, FloatingMetricId.Resistance, FloatingMetricId.HeartRate, FloatingMetricId.Distance),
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
}
