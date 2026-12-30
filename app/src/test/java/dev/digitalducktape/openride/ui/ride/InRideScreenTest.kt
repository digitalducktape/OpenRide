package dev.digitalducktape.openride.ui.ride

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.digitalducktape.openride.core.data.RideSample
import dev.digitalducktape.openride.core.ride.IntervalWorkout
import dev.digitalducktape.openride.core.ride.LiveAggregates
import dev.digitalducktape.openride.core.ride.RaceStandings
import dev.digitalducktape.openride.core.ride.Racer
import dev.digitalducktape.openride.core.ride.RideGoal
import dev.digitalducktape.openride.core.ride.RideSessionState
import dev.digitalducktape.openride.core.route.RoutePosition
import dev.digitalducktape.openride.core.sensor.BikeMetrics
import dev.digitalducktape.openride.core.sensor.ConnectionState
import dev.digitalducktape.openride.core.units.UnitSystem
import dev.digitalducktape.openride.ui.theme.OpenRideTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w1280dp-h672dp-land-hdpi")
class InRideScreenTest {

    @get:Rule val compose = createComposeRule()

    @Test
    fun `Just Ride shows the three primary metrics large, above the bar it shares with classes`() {
        var pauses = 0
        var ends = 0
        val samples = List(20) { i ->
            RideSample(rideId = 0L, tSec = i, cadence = 82, resistance = 45, power = 160 + i, heartRateBpm = 144)
        }
        val state = InRideUiState(
            elapsedSec = 615,
            sessionState = RideSessionState.Active,
            metrics = BikeMetrics(cadenceRpm = 84, resistancePercent = 47, powerWatts = 179, speedMph = 19.2),
            aggregates = LiveAggregates(avgCadence = 81, maxCadence = 90, avgPower = 168, maxPower = 195, avgResistance = 44, outputKj = 103.32),
            distanceMiles = 3.25,
            ftp = 200,
            heartRateBpm = 144,
            heartRateConnectionState = ConnectionState.Connected,
            recentSamples = samples,
            units = UnitSystem.Imperial,
        )

        compose.setContent {
            OpenRideTheme {
                InRideContent(
                    uiState = state,
                    onPauseResume = { pauses++ },
                    onEndRide = { ends++ },
                    onStayPaused = {},
                )
            }
        }

        compose.onNodeWithText("10:15").assertIsDisplayed()
        compose.onNodeWithText("Zone 3 · Tempo").assertIsDisplayed()
        compose.onNodeWithText("OUTPUT (W)").assertIsDisplayed()
        compose.onNodeWithText("CADENCE (RPM)").assertIsDisplayed()
        compose.onNodeWithText("144").assertIsDisplayed()
        compose.onNodeWithText("RESISTANCE (%)").assertIsDisplayed()
        // Large in the middle, and again in the bar it shares with classes.
        for (value in listOf("179", "84", "47")) compose.onAllNodesWithText(value).assertCountEquals(2)
        compose.onNodeWithText("168").assertIsDisplayed()
        compose.onNodeWithText("3.25").assertIsDisplayed()
        compose.onNodeWithText("103").assertIsDisplayed()
        compose.onAllNodesWithContentDescription("Power zone 3, Tempo").assertCountEquals(2)
        compose.onNodeWithContentDescription("Effort graph showing Output, tap to switch metric").assertIsDisplayed()
        compose.onNodeWithText("CADENCE · RPM").performClick()
        compose.onNodeWithContentDescription("Effort graph showing Cadence, tap to switch metric").assertIsDisplayed()

        compose.onNodeWithText("Pause").performClick()
        compose.onNodeWithText("End").performClick()
        assertEquals(1, pauses)
        assertEquals(1, ends)
    }

    @Test
    fun `music panel and route progress have separate space from the active dashboard`() {
        val state = InRideUiState(
            sessionState = RideSessionState.Active,
            metrics = BikeMetrics(84, 47, 179, 19.2),
            ftp = 200,
            routePosition = RoutePosition(
                distanceAlongMeters = 1_609.34,
                totalDistanceMeters = 4_828.02,
                elevationMeters = 120.0,
                gradePercent = 3.5,
            ),
        )
        compose.setContent {
            OpenRideTheme {
                InRideContent(
                    state, onPauseResume = {}, onEndRide = {}, onStayPaused = {},
                    // The real panel reserves 392 dp × (128 dp art + two 16 dp insets).
                    musicPanel = { Box(Modifier.size(392.dp, 160.dp).testTag("music")) },
                )
            }
        }

        val music = compose.onNodeWithTag("music").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val route = compose.onNodeWithText("+3.5% grade  •  2.00 mi to go")
            .assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        for (label in listOf("CADENCE (RPM)", "OUTPUT (W)", "RESISTANCE (%)", "Zone 3 · Tempo")) {
            val metric = compose.onNodeWithText(label).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            assertTrue("$label is to the right of music", metric.left >= music.right)
            assertTrue("$label is above the route", metric.bottom <= route.top)
        }
    }

    @Test
    fun `an interval workout fits beside the music and a route, with Back and Skip clear of End`() {
        val skips = mutableListOf<Boolean>()
        val state = InRideUiState(
            elapsedSec = 1_075,
            goal = RideGoal.Intervals(IntervalWorkout.FourByFour),
            sessionState = RideSessionState.Active,
            metrics = BikeMetrics(95, 47, 179, 19.2),
            ftp = 200,
            routePosition = RoutePosition(
                distanceAlongMeters = 1_609.34,
                totalDistanceMeters = 4_828.02,
                elevationMeters = 120.0,
                gradePercent = 3.5,
            ),
        )
        compose.setContent {
            OpenRideTheme {
                InRideContent(
                    state, onPauseResume = {}, onEndRide = {}, onStayPaused = {}, onSkipInterval = { skips += it },
                    musicPanel = { Box(Modifier.size(392.dp, 160.dp).testTag("music")) },
                )
            }
        }
        fun bounds(text: String) = compose.onNodeWithText(text).assertIsDisplayed().fetchSemanticsNode().boundsInRoot

        val header = bounds("ELAPSED 17:55")
        bounds("3:05")
        bounds("Hard 2 of 4")
        val music = compose.onNodeWithTag("music").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue("the music is below the countdown", music.top >= header.bottom)
        val route = bounds("+3.5% grade  •  2.00 mi to go")
        for (label in listOf("✓ 90–105", "CADENCE (RPM)", "RESISTANCE (%)", "Zone 3 · Tempo")) {
            val metric = bounds(label)
            assertTrue("$label is to the right of music", metric.left >= music.right)
            assertTrue("$label is above the route", metric.bottom <= route.top)
            assertTrue("$label is below the countdown", metric.top >= header.bottom)
        }
        val blocks = compose.onNode(hasContentDescription("4 rounds, 45 min. Now Hard 2 of 4")).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue("the workout is below the route", blocks.top >= route.bottom)
        assertTrue("the workout is above the bar", blocks.bottom <= bounds("CADENCE · RPM").top)
        val back = bounds("Previous interval")
        val skip = bounds("Next interval")
        assertTrue("Back clears the countdown's text", back.left > bounds("Next: 3 min recovery").right)
        assertTrue("Effort pill sits to the right of music", bounds("8–9 / 10").left >= music.right)
        assertTrue("Back and Skip are above the metrics", back.bottom <= bounds("CADENCE (RPM)").top)
        val end = bounds("End")
        assertTrue("Skip is well to the left of End", skip.right < end.left - end.width)

        compose.onNodeWithText("Previous interval").performClick()
        compose.onNodeWithText("Next interval").performClick()
        assertEquals(listOf(false, true), skips)
    }

    @Test
    fun `Just Ride makes auto pause central and allows staying paused`() {
        var staysPaused = 0
        val state = InRideUiState(
            elapsedSec = 120,
            sessionState = RideSessionState.Paused,
            autoPaused = true,
            metrics = BikeMetrics(cadenceRpm = 0, resistancePercent = 35, powerWatts = 0, speedMph = 0.0),
            aggregates = LiveAggregates(avgCadence = 75, maxCadence = 88, avgPower = 140, maxPower = 180, avgResistance = 38, outputKj = 16.8),
            heartRateBpm = 138,
            heartRateConnectionState = ConnectionState.Connected,
            ftp = 200,
        )

        compose.setContent {
            OpenRideTheme {
                InRideContent(
                    uiState = state,
                    onPauseResume = {},
                    onEndRide = {},
                    onStayPaused = { staysPaused++ },
                )
            }
        }

        compose.onNodeWithText("Stay paused").assertIsDisplayed().performClick()
        assertEquals(1, staysPaused)
        compose.onNodeWithText("End").assertIsDisplayed()
        compose.onNodeWithText("AUTO-PAUSED").assertIsDisplayed()
        compose.onNodeWithText("Pedal to resume").assertIsDisplayed()
        compose.onNodeWithText("02:00").assertIsDisplayed()
        compose.onNodeWithText("♥ 138 BPM").assertIsDisplayed()
        compose.onAllNodesWithText("OUTPUT (W)").assertCountEquals(0)
        compose.onAllNodesWithText("Zone 1 · Active Recovery").assertCountEquals(0)
    }

    @Test
    fun `manual pause stays prominent while pedaling and Resume invokes ride action`() {
        var resumes = 0
        var state by mutableStateOf(
            InRideUiState(
                elapsedSec = 615,
                sessionState = RideSessionState.Paused,
                metrics = BikeMetrics(cadenceRpm = 84, resistancePercent = 47, powerWatts = 179, speedMph = 19.2),
            ),
        )
        compose.setContent {
            OpenRideTheme {
                InRideContent(state, onPauseResume = { resumes++ }, onEndRide = {}, onStayPaused = {})
            }
        }

        compose.onNodeWithText("PAUSED").assertIsDisplayed()
        compose.onNodeWithText("10:15").assertIsDisplayed()
        compose.onNodeWithText("Ride time stopped").assertIsDisplayed()
        compose.onNodeWithText("Still paused · Tap Resume to record").assertIsDisplayed()
        compose.onNodeWithText("Resume").performClick()
        assertEquals(1, resumes)
        compose.onAllNodesWithText("OUTPUT (W)").assertCountEquals(0)

        state = state.copy(metrics = BikeMetrics.ZERO)
        compose.onNodeWithText("Still paused · Tap Resume to record").assertDoesNotExist()
        compose.onNodeWithText("PAUSED").assertIsDisplayed()
    }

    @Test
    fun `Just Ride displays recorded totals with offline notice and route progress`() {
        val state = InRideUiState(
            elapsedSec = 300,
            sessionState = RideSessionState.Active,
            sensorsOffline = true,
            distanceMiles = 3.25,
            aggregates = LiveAggregates(avgPower = 168, outputKj = 50.4),
            routePosition = RoutePosition(
                distanceAlongMeters = 1_609.34,
                totalDistanceMeters = 4_828.02,
                elevationMeters = 120.0,
                gradePercent = 3.5,
            ),
            units = UnitSystem.Imperial,
        )

        compose.setContent {
            OpenRideTheme {
                InRideContent(
                    uiState = state,
                    onPauseResume = {},
                    onEndRide = {},
                    onStayPaused = {},
                )
            }
        }

        compose.onNodeWithText("SENSOR CONNECTION LOST").assertIsDisplayed()
        compose.onNodeWithText("Your recorded ride is intact").assertIsDisplayed()
        compose.onNodeWithText("05:00").assertIsDisplayed()
        compose.onNodeWithText("3.25 mi  ·  50 kJ").assertIsDisplayed()
        compose.onNodeWithText("Reconnecting to the sensors…").assertIsDisplayed()
        compose.onAllNodesWithText("OUTPUT (W)").assertCountEquals(0)
        compose.onNodeWithText("+3.5% grade  •  2.00 mi to go").assertIsDisplayed()
    }

    @Test
    fun `an interval workout's countdown stays when the sensors drop, since the workout carries on`() {
        val state = InRideUiState(
            elapsedSec = 1_075,
            goal = RideGoal.Intervals(IntervalWorkout.FourByFour),
            sessionState = RideSessionState.Active,
            sensorsOffline = true,
        )
        compose.setContent { OpenRideTheme { InRideContent(state, onPauseResume = {}, onEndRide = {}, onStayPaused = {}) } }

        compose.onNodeWithText("SENSOR CONNECTION LOST").assertIsDisplayed()
        compose.onNodeWithText("3:05").assertIsDisplayed()
        compose.onNodeWithText("Hard 2 of 4").assertIsDisplayed()
        compose.onNodeWithText("Next interval").assertIsDisplayed()
    }

    @Test
    fun `a timed Just Ride shows its race, and the record once its time is up`() {
        fun race(finished: Boolean) = TimedRace(
            RaceStandings(
                order = listOf(Racer.YOU, Racer.THIS_CLASS), kj = mapOf(Racer.THIS_CLASS to 100.0, Racer.YOU to 104.0),
                finalKj = mapOf(Racer.THIS_CLASS to 100.0), lengthCounts = false,
            ),
            timedSec = 1_500, finished = finished,
        )
        var race by mutableStateOf(race(finished = false))
        var hidden = false
        compose.setContent {
            OpenRideTheme {
                InRideContent(
                    InRideUiState(elapsedSec = 1_499, sessionState = RideSessionState.Active), onPauseResume = {}, onEndRide = {}, onStayPaused = {},
                    race = race, onRaceHiddenChange = { hidden = it },
                )
            }
        }
        compose.onNodeWithText("JUST RIDE PR").assertIsDisplayed()
        compose.onAllNodesWithText("New personal record!").assertCountEquals(0)
        compose.onNodeWithText("Hide race").performClick()
        assertTrue(hidden)

        race = race(finished = true)
        compose.onNodeWithText("New personal record!").assertIsDisplayed()
        compose.onNodeWithText("104 kJ · 4 kJ more than your best 25 min Just Ride").assertIsDisplayed()
    }
}
