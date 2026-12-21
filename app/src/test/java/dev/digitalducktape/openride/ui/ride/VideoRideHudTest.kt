package dev.digitalducktape.openride.ui.ride

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.digitalducktape.openride.core.data.RideSample
import dev.digitalducktape.openride.core.ride.LiveAggregates
import dev.digitalducktape.openride.core.ride.RideGoal
import dev.digitalducktape.openride.core.ride.RideSessionState
import dev.digitalducktape.openride.core.sensor.BikeMetrics
import dev.digitalducktape.openride.core.sensor.ConnectionState
import dev.digitalducktape.openride.core.units.UnitSystem
import dev.digitalducktape.openride.ui.theme.OpenRideTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w1280dp-h672dp-land-hdpi")
class VideoRideHudTest {

    @get:Rule val compose = createComposeRule()

    @Test
    fun `heartRate maps Off, Waiting, Live, and Lost cleanly`() {
        assertEquals(VideoHrDisplay.Off, VideoHudLabels.heartRate(InRideUiState()))
        assertEquals(
            VideoHrDisplay.Waiting,
            VideoHudLabels.heartRate(InRideUiState(heartRatePaired = true, heartRateConnectionState = ConnectionState.Unavailable)),
        )
        assertEquals(
            VideoHrDisplay.Live(152),
            VideoHudLabels.heartRate(
                InRideUiState(
                    heartRatePaired = false,
                    heartRateConnectionState = ConnectionState.Connected,
                    heartRateBpm = 152,
                ),
            ),
        )
        assertEquals(
            VideoHrDisplay.Lost,
            VideoHudLabels.heartRate(
                InRideUiState(
                    heartRatePaired = true,
                    heartRateConnectionState = ConnectionState.Disconnected,
                    heartRateBpm = null,
                ),
            ),
        )
    }

    @Test
    fun `isLongElapsed flips at one hour and dockNotice flags offline or auto-pause`() {
        assertFalse(VideoHudLabels.isLongElapsed(3_599))
        assertTrue(VideoHudLabels.isLongElapsed(3_600))
        assertNull(VideoHudLabels.dockNotice(InRideUiState()))
        assertEquals(
            VideoDockNotice("BIKE SENSORS OFFLINE", "Check bike connection"),
            VideoHudLabels.dockNotice(InRideUiState(sensorsOffline = true)),
        )
        assertEquals(
            VideoDockNotice("AUTO-PAUSED", "Pedal to resume"),
            VideoHudLabels.dockNotice(InRideUiState(autoPaused = true)),
        )
        assertEquals("GOAL 30:00", VideoHudLabels.goalLabel(RideGoal.Duration(1_800)))
        assertEquals("GOAL 250 KJ", VideoHudLabels.goalLabel(RideGoal.Output(250.0)))
    }

    @Test
    fun `VideoMetricsDock renders live bike metrics, live HR, and trip stats`() {
        val state = InRideUiState(
            elapsedSec = 886,
            sessionState = RideSessionState.Active,
            metrics = BikeMetrics(cadenceRpm = 67, resistancePercent = 44, powerWatts = 99, speedMph = 16.2),
            aggregates = LiveAggregates(avgCadence = 59, maxCadence = 73, avgPower = 81, maxPower = 117, avgResistance = 41),
            distanceMiles = 3.65,
            ftp = 200,
            heartRateBpm = 142,
            heartRateConnectionState = ConnectionState.Connected,
            units = UnitSystem.Imperial,
        )

        compose.setContent {
            OpenRideTheme {
                VideoMetricsDock(uiState = state)
            }
        }

        compose.onNodeWithText("67").assertIsDisplayed()
        compose.onNodeWithText("99").assertIsDisplayed()
        compose.onNodeWithText("44").assertIsDisplayed()
        compose.onNodeWithText("142").assertIsDisplayed()
        compose.onNodeWithText("16.2").assertIsDisplayed()
        compose.onNodeWithText("3.65").assertIsDisplayed()
        compose.onNodeWithText("72").assertIsDisplayed()
    }

    @Test
    fun `VideoMetricsDock renders four-digit watts and disconnected HR cleanly`() {
        val state = InRideUiState(
            elapsedSec = 5_025,
            sessionState = RideSessionState.Active,
            metrics = BikeMetrics(cadenceRpm = 118, resistancePercent = 100, powerWatts = 1234, speedMph = 31.2),
            aggregates = LiveAggregates(avgCadence = 101, maxCadence = 131, avgPower = 612, maxPower = 1388, avgResistance = 88),
            distanceMiles = 41.07,
            heartRatePaired = true,
            heartRateConnectionState = ConnectionState.Disconnected,
        )

        compose.setContent {
            OpenRideTheme {
                VideoMetricsDock(uiState = state)
            }
        }

        compose.onNodeWithText("1234").assertIsDisplayed()
        compose.onNodeWithText("1388").assertIsDisplayed()
        compose.onNodeWithText("Lost").assertIsDisplayed()
    }

    @Test
    fun `VideoMetricsDock hides HR slot when no HR monitor is paired or connected`() {
        val state = InRideUiState(
            elapsedSec = 120,
            sessionState = RideSessionState.Active,
            metrics = BikeMetrics(cadenceRpm = 80, resistancePercent = 40, powerWatts = 140, speedMph = 18.0),
            aggregates = LiveAggregates(avgCadence = 78, maxCadence = 85, avgPower = 135, maxPower = 160, avgResistance = 39),
            distanceMiles = 0.6,
        )

        assertFalse(VideoHudLabels.showHeartRate(state))
        compose.setContent {
            OpenRideTheme {
                VideoMetricsDock(uiState = state)
            }
        }

        compose.onNodeWithText("80").assertIsDisplayed()
        compose.onNodeWithText("HR · BPM").assertDoesNotExist()
    }

    @Test
    fun `VideoMetricsDock replaces zeroed cadence and output with auto-pause notice while keeping resistance and HR`() {
        val state = InRideUiState(
            elapsedSec = 886,
            sessionState = RideSessionState.Paused,
            autoPaused = true,
            metrics = BikeMetrics(cadenceRpm = 0, resistancePercent = 20, powerWatts = 0, speedMph = 0.0),
            aggregates = LiveAggregates(avgCadence = 59, maxCadence = 73, avgPower = 81, maxPower = 117, avgResistance = 44),
            distanceMiles = 3.65,
            heartRateBpm = 142,
            heartRateConnectionState = ConnectionState.Connected,
        )

        compose.setContent {
            OpenRideTheme {
                VideoMetricsDock(uiState = state)
            }
        }

        compose.onNodeWithText("AUTO-PAUSED").assertIsDisplayed()
        compose.onNodeWithText("Pedal to resume").assertIsDisplayed()
        compose.onNodeWithText("20").assertIsDisplayed()
        compose.onNodeWithText("142").assertIsDisplayed()
        compose.onNodeWithText("CADENCE · RPM").assertDoesNotExist()
        compose.onNodeWithText("OUTPUT · WATTS").assertDoesNotExist()
    }

    @Test
    fun `GutterMiniPlayerCard renders track info and triggers open and transport callbacks`() {
        var opened = 0
        var prev = 0
        var playPause = 0
        var next = 0

        compose.setContent {
            OpenRideTheme {
                dev.digitalducktape.openride.ui.music.GutterMiniPlayerCard(
                    playing = dev.digitalducktape.openride.core.music.NowPlaying(
                        packageName = "com.spotify.music",
                        title = "Midnight City",
                        artist = "M83",
                        art = null,
                        artUri = null,
                        isPlaying = true,
                        canPrevious = true,
                        canNext = true,
                    ),
                    onOpenApp = { opened++ },
                    onPrevious = { prev++ },
                    onPlayPause = { playPause++ },
                    onNext = { next++ },
                )
            }
        }

        compose.onNodeWithText("Midnight City").assertIsDisplayed().performClick()
        compose.onNodeWithText("M83").assertIsDisplayed()
        compose.onNodeWithContentDescription("Pause").performClick()
        compose.onNodeWithContentDescription("Previous").performClick()
        compose.onNodeWithContentDescription("Next").performClick()

        assertEquals(1, opened)
        assertEquals(1, playPause)
        assertEquals(1, prev)
        assertEquals(1, next)
    }

    @Test
    fun `VideoRideControls wires mute, pause, end, hide, and music actions with accessible labels`() {
        var muted = 0
        var paused = 0
        var ended = 0
        var hidden = 0
        var music = 0

        compose.setContent {
            OpenRideTheme {
                VideoRideControls(
                    classMuted = false,
                    isPaused = false,
                    musicOpen = false,
                    onToggleMute = { muted++ },
                    onPauseResume = { paused++ },
                    onEndRide = { ended++ },
                    onHideHud = { hidden++ },
                    onToggleMusic = { music++ },
                )
            }
        }

        compose.onNodeWithContentDescription("Mute class").performClick()
        compose.onNodeWithContentDescription("Pause ride").performClick()
        compose.onNodeWithText("End").performClick()
        compose.onNodeWithContentDescription("Hide ride HUD").performClick()
        compose.onNodeWithContentDescription("Music controls").performClick()

        assertEquals(1, muted)
        assertEquals(1, paused)
        assertEquals(1, ended)
        assertEquals(1, hidden)
        assertEquals(1, music)
    }

    @Test
    fun `VideoMetricsDock taps switch and cycle the live effort graph metric`() {
        val samples = List(30) { i ->
            RideSample(
                rideId = 0L,
                tSec = i,
                cadence = 75 + (i % 15),
                resistance = 40 + (i % 10),
                power = 150 + i * 3,
                heartRateBpm = 135 + (i / 2),
            )
        }
        val state = InRideUiState(
            elapsedSec = 30,
            sessionState = RideSessionState.Active,
            metrics = BikeMetrics(cadenceRpm = 88, resistancePercent = 48, powerWatts = 237, speedMph = 19.4),
            aggregates = LiveAggregates(avgCadence = 82, maxCadence = 89, avgPower = 193, maxPower = 237, avgResistance = 44),
            distanceMiles = 0.2,
            ftp = 200,
            heartRateBpm = 149,
            heartRateConnectionState = ConnectionState.Connected,
            recentSamples = samples,
        )

        compose.setContent {
            OpenRideTheme {
                VideoMetricsDock(uiState = state)
            }
        }

        // Starts on Output with live Power Zone label (237 W at 200 FTP = Z5).
        compose.onNodeWithText("OUTPUT · Z5").assertIsDisplayed()
        compose.onNodeWithText("MAX 237").assertIsDisplayed()

        // Tap Cadence cell -> graph switches to Cadence.
        compose.onNodeWithText("CADENCE · RPM").performClick()
        compose.onNodeWithText("CADENCE · 2.5M").assertIsDisplayed()
        compose.onNodeWithText("MAX 89").assertIsDisplayed()

        // Tap graph itself -> cycles to Resistance.
        compose.onNodeWithContentDescription("Effort graph showing Cadence, tap to switch metric").performClick()
        compose.onNodeWithText("RESISTANCE · 2.5M").assertIsDisplayed()

        // Tap HR cell -> switches directly to Heart Rate.
        compose.onNodeWithText("HR · BPM").performClick()
        compose.onNodeWithText("HR · 2.5M").assertIsDisplayed()
        compose.onNodeWithText("MAX 149").assertIsDisplayed()

        // Tap graph again -> wraps back to Output.
        compose.onNodeWithContentDescription("Effort graph showing Heart Rate, tap to switch metric").performClick()
        compose.onNodeWithText("OUTPUT · Z5").assertIsDisplayed()
    }
}
