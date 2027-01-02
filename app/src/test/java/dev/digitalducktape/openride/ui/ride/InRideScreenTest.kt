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
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.digitalducktape.openride.core.data.RideSample
import dev.digitalducktape.openride.core.ride.FtpTestLiveState
import dev.digitalducktape.openride.core.ride.FtpTestWorkout
import dev.digitalducktape.openride.core.ride.IntervalWorkout
import kotlin.math.abs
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
            aggregates = LiveAggregates(avgCadence = 81, maxCadence = 90, avgPower = 168, maxPower = 195, avgResistance = 44, maxResistance = 52, outputKj = 103.32),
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
        compose.onNodeWithText("Tempo").assertIsDisplayed()
        compose.onNodeWithText("90%").assertIsDisplayed()
        compose.onNodeWithText("OUTPUT (W)").assertIsDisplayed()
        compose.onNodeWithText("CADENCE (RPM)").assertIsDisplayed()
        compose.onNodeWithText("144").assertIsDisplayed()
        compose.onNodeWithText("RESISTANCE (%)").assertIsDisplayed()
        // Each primary metric appears once in the hero, without duplication in the bottom bar.
        for (value in listOf("179", "84", "47")) compose.onAllNodesWithText(value).assertCountEquals(1)
        compose.onNodeWithText("168").assertIsDisplayed()
        compose.onNodeWithText("3.25").assertIsDisplayed()
        compose.onNodeWithText("103").assertIsDisplayed()
        compose.onAllNodesWithContentDescription("Power zone 3, Tempo").assertCountEquals(1)
        compose.onNodeWithContentDescription("Effort graph showing Output, tap to switch metric").assertIsDisplayed()
        compose.onNodeWithContentDescription("Effort graph showing Output, tap to switch metric").performClick()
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
                    dockedMusicPanel = { Box(Modifier.size(320.dp, 64.dp).testTag("music")) },
                )
            }
        }

        val music = compose.onNodeWithTag("music").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val route = compose.onNodeWithText("+3.5% grade  •  2.00 mi to go")
            .assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        for (label in listOf("CADENCE (RPM)", "OUTPUT (W)", "RESISTANCE (%)", "Tempo")) {
            val metric = compose.onNodeWithText(label).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            assertTrue("$label is below docked music", metric.top >= music.bottom)
            assertTrue("$label is above the route", metric.bottom <= route.top)
        }
    }

    @Test
    fun `an interval workout stays centered with music in the left pocket and skip buttons in the right pocket`() {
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
                    dockedMusicPanel = { Box(Modifier.size(296.dp, 56.dp).testTag("music")) },
                )
            }
        }
        fun bounds(text: String) = compose.onNodeWithText(text).assertIsDisplayed().fetchSemanticsNode().boundsInRoot

        val rootCenter = compose.onRoot().fetchSemanticsNode().boundsInRoot.center.x
        val header = bounds("ELAPSED 17:55")
        bounds("3:05")
        bounds("Hard 2 of 4")
        val music = compose.onNodeWithTag("music").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val route = bounds("+3.5% grade  •  2.00 mi to go")
        val zoneGauge = compose.onNode(hasContentDescription("Power zone 3, Tempo")).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue("Output stays dead centered", abs(bounds("OUTPUT (W)").center.x - rootCenter) <= 2f)
        assertTrue("Zone gauge stays centered", abs(zoneGauge.center.x - rootCenter) <= 30f)

        for (label in listOf("✓ 90–105", "CADENCE (RPM)", "RESISTANCE (%)", "Tempo")) {
            val metric = bounds(label)
            assertTrue("$label is above the route", metric.bottom <= route.top)
            assertTrue("$label is below the countdown", metric.top >= header.bottom)
        }
        assertTrue("music sits in left pocket left of zone box", music.right <= zoneGauge.left)
        assertTrue("music clears cadence target above", music.top >= bounds("✓ 90–105").bottom)
        assertTrue("music stays above route", music.bottom <= route.top)

        val blocks = compose.onNode(hasContentDescription("4 rounds, 45 min. Now Hard 2 of 4")).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue("the workout is below the route", blocks.top >= route.bottom)
        assertTrue("the workout is above the bar", blocks.bottom <= bounds("SPEED").top)
        compose.onNodeWithText("INTERVAL").assertIsDisplayed()
        val back = compose.onNodeWithContentDescription("Previous interval").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val skip = compose.onNodeWithContentDescription("Next interval").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val end = bounds("End")
        assertTrue("Prev sits right of zone box", back.left >= zoneGauge.right)
        assertTrue("Skip sits below Resistance", skip.top >= bounds("RESISTANCE (%)").bottom)
        assertTrue("Skip is well below End", skip.top >= end.bottom + end.height * 2f)
        assertTrue("Skip stays above route", skip.bottom <= route.top)

        compose.onNodeWithContentDescription("Previous interval").performClick()
        compose.onNodeWithContentDescription("Next interval").performClick()
        assertEquals(listOf(false, true), skips)
    }

    @Test
    fun `scored FTP test centers docked music between status lines above a route`() {
        val test = FtpTestWorkout(targetFtpWatts = 215)
        val scoredStart = checkNotNull(test.scoredSegment).startSec
        val state = InRideUiState(
            elapsedSec = scoredStart + 600,
            goal = RideGoal.FtpTest(test),
            sessionState = RideSessionState.Active,
            metrics = BikeMetrics(90, 47, 232, 21.4),
            ftp = 215,
            routePosition = RoutePosition(
                distanceAlongMeters = 1_609.34,
                totalDistanceMeters = 4_828.02,
                elevationMeters = 120.0,
                gradePercent = 3.5,
            ),
            ftpTestLive = FtpTestLiveState(
                inScoredBlock = true,
                scoredElapsedSec = 600,
                scoredDurationSec = 1200,
                scoredAvgWatts = 229,
                live3sWatts = 232,
                targetWatts = 226,
                currentProfileFtp = 215,
                projectedFtpWatts = 218,
                pacingPrompt = "",
                manualPauseExceeded = false,
                tooHotWarningActive = false,
                completedOutcome = null,
            ),
        )
        compose.setContent {
            OpenRideTheme {
                InRideContent(
                    state, onPauseResume = {}, onEndRide = {}, onStayPaused = {},
                    dockedMusicPanel = { Box(Modifier.size(296.dp, 56.dp).testTag("music")) },
                )
            }
        }
        val rootCenter = compose.onRoot().fetchSemanticsNode().boundsInRoot.center.x
        val music = compose.onNodeWithTag("music").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val route = compose.onNodeWithText("+3.5% grade  •  2.00 mi to go").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val target = compose.onNodeWithText("Target 226 W · on track").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val estFtp = compose.onNodeWithText("Est. FTP ≈ 218 W (+3 W)").assertIsDisplayed().fetchSemanticsNode().boundsInRoot

        assertTrue("music is centered horizontally", abs(music.center.x - rootCenter) <= 2f)
        assertTrue("music sits between target and Est. FTP lines", music.left >= target.right && music.right <= estFtp.left)
        assertTrue("music stays above route", music.bottom <= route.top)
        assertTrue("target stays above route", target.bottom <= route.top)
        assertTrue("Est. FTP stays above route", estFtp.bottom <= route.top)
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
        compose.onNodeWithContentDescription("Next interval").assertIsDisplayed()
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

    @Test
    fun `HeroPowerZoneBox keeps bar bounds identical from Active Recovery 0 pct to Neuromuscular 999 pct`() {
        var state by mutableStateOf(
            InRideUiState(
                elapsedSec = 600,
                sessionState = RideSessionState.Active,
                metrics = BikeMetrics(cadenceRpm = 70, resistancePercent = 25, powerWatts = 0, speedMph = 0.0),
                ftp = 200,
            ),
        )
        compose.setContent {
            OpenRideTheme {
                InRideContent(state, onPauseResume = {}, onEndRide = {}, onStayPaused = {})
            }
        }
        compose.onNodeWithText("Active Recovery").assertIsDisplayed()
        compose.onNodeWithText("0%").assertIsDisplayed()
        val z1Bounds = compose.onNode(hasContentDescription("Power zone 1, Active Recovery")).fetchSemanticsNode().boundsInRoot

        state = state.copy(metrics = state.metrics.copy(powerWatts = 1999))
        compose.waitForIdle()
        compose.onNodeWithText("Neuromuscular").assertIsDisplayed()
        compose.onNodeWithText("999%").assertIsDisplayed()
        val z7Bounds = compose.onNode(hasContentDescription("Power zone 7, Neuromuscular")).fetchSemanticsNode().boundsInRoot

        assertEquals(z1Bounds.left, z7Bounds.left, 0.5f)
        assertEquals(z1Bounds.right, z7Bounds.right, 0.5f)
        assertEquals(z1Bounds.width, z7Bounds.width, 0.5f)
    }
}
