package dev.digitalducktape.openride.ui.ride

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.digitalducktape.openride.core.data.RideSample
import dev.digitalducktape.openride.core.ride.LiveAggregates
import dev.digitalducktape.openride.core.ride.RaceStandings
import dev.digitalducktape.openride.core.ride.Racer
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
import org.robolectric.annotation.GraphicsMode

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
            VideoDockNotice("BIKE SENSORS OFFLINE", "Check the tablet cable"),
            VideoHudLabels.dockNotice(InRideUiState(sensorsOffline = true)),
        )
        assertEquals(
            VideoDockNotice("AUTO-PAUSED", "Pedal to resume"),
            VideoHudLabels.dockNotice(InRideUiState(autoPaused = true)),
        )
        val manuallyPaused = InRideUiState(sessionState = RideSessionState.Paused)
        assertEquals(
            VideoDockNotice("PAUSED", "Ride time stopped"),
            VideoHudLabels.hiddenHudNotice(manuallyPaused),
        )
        assertEquals(
            VideoDockNotice("AUTO-PAUSED", "Pedal to resume"),
            VideoHudLabels.hiddenHudNotice(manuallyPaused.copy(autoPaused = true)),
        )
        assertEquals(
            VideoDockNotice("BIKE SENSORS OFFLINE", "Check the tablet cable"),
            VideoHudLabels.hiddenHudNotice(manuallyPaused.copy(sensorsOffline = true)),
        )
        assertNull(VideoHudLabels.hiddenHudNotice(InRideUiState(sessionState = RideSessionState.Active)))
        assertEquals("GOAL 30:00", VideoHudLabels.goalLabel(RideGoal.Duration(1_800)))
        assertEquals("GOAL 250 KJ", VideoHudLabels.goalLabel(RideGoal.Output(250.0)))
    }

    @Test
    fun `RideMetricsDock renders live bike metrics, live HR, and trip stats`() {
        val state = InRideUiState(
            elapsedSec = 886,
            sessionState = RideSessionState.Active,
            metrics = BikeMetrics(cadenceRpm = 67, resistancePercent = 44, powerWatts = 99, speedMph = 16.2),
            aggregates = LiveAggregates(avgCadence = 59, maxCadence = 73, avgPower = 81, maxPower = 117, avgResistance = 41, outputKj = 71.766),
            distanceMiles = 3.65,
            ftp = 200,
            heartRateBpm = 142,
            heartRateConnectionState = ConnectionState.Connected,
            units = UnitSystem.Imperial,
        )

        compose.setContent {
            OpenRideTheme {
                RideMetricsDock(uiState = state)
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
    fun `RideMetricsDock preserves recorded distance and total output when bike sensors are offline`() {
        val state = InRideUiState(
            elapsedSec = 886,
            sessionState = RideSessionState.Active,
            sensorsOffline = true,
            metrics = BikeMetrics(cadenceRpm = 67, resistancePercent = 44, powerWatts = 99, speedMph = 16.2),
            aggregates = LiveAggregates(avgPower = 81, outputKj = 71.766),
            distanceMiles = 3.65,
        )

        compose.setContent {
            OpenRideTheme { RideMetricsDock(uiState = state) }
        }

        compose.onNodeWithText("BIKE SENSORS OFFLINE").assertIsDisplayed()
        compose.onNodeWithText("--").assertIsDisplayed()
        compose.onNodeWithText("3.65").assertIsDisplayed()
        compose.onNodeWithText("72").assertIsDisplayed()
        compose.onNodeWithText("16.2").assertDoesNotExist()
    }

    @Test
    fun `RideMetricsDock renders four-digit watts and disconnected HR cleanly`() {
        val state = InRideUiState(
            elapsedSec = 5_025,
            sessionState = RideSessionState.Active,
            metrics = BikeMetrics(cadenceRpm = 118, resistancePercent = 100, powerWatts = 1234, speedMph = 31.2),
            aggregates = LiveAggregates(avgCadence = 101, maxCadence = 131, avgPower = 612, maxPower = 1388, avgResistance = 88, outputKj = 3075.3),
            distanceMiles = 41.07,
            heartRatePaired = true,
            heartRateConnectionState = ConnectionState.Disconnected,
        )

        compose.setContent {
            OpenRideTheme {
                RideMetricsDock(uiState = state)
            }
        }

        compose.onNodeWithText("1234").assertIsDisplayed()
        compose.onNodeWithText("1388").assertIsDisplayed()
        compose.onNodeWithText("Lost").assertIsDisplayed()
    }

    /** A class ride with a strap, live at [bpm] or lost (`null`), for a rider with or without a max heart rate. */
    private fun heartRateRide(bpm: Int?, maxHr: Int?, ftp: Int? = null, watts: Int = 99) = InRideUiState(
        elapsedSec = 886,
        sessionState = RideSessionState.Active,
        metrics = BikeMetrics(cadenceRpm = 67, resistancePercent = 44, powerWatts = watts, speedMph = 16.2),
        aggregates = LiveAggregates(avgCadence = 59, maxCadence = 73, avgPower = 81, maxPower = 117, avgResistance = 41, outputKj = 71.766),
        distanceMiles = 3.65,
        ftp = ftp,
        maxHeartRateBpm = maxHr,
        heartRateBpm = bpm,
        heartRatePaired = true,
        heartRateConnectionState = if (bpm != null) ConnectionState.Connected else ConnectionState.Disconnected,
    )

    @Test
    fun `RideMetricsDock shows the heart-rate zone and its gauge once a max heart rate is set`() {
        compose.setContent {
            OpenRideTheme { RideMetricsDock(uiState = heartRateRide(138, maxHr = 185)) }
        }
        compose.onNodeWithText("138").assertIsDisplayed()
        compose.onNodeWithText("Z3").assertIsDisplayed()
        compose.onNodeWithContentDescription("Heart rate zone 3, Aerobic").assertIsDisplayed()
    }

    @Test
    fun `RideMetricsDock shows no zones without a max heart rate`() {
        compose.setContent {
            OpenRideTheme { RideMetricsDock(uiState = heartRateRide(138, maxHr = null)) }
        }
        compose.onNodeWithText("138").assertIsDisplayed()
        compose.onNodeWithText("Z3").assertDoesNotExist()
        compose.onNodeWithContentDescription("Heart rate zone", substring = true).assertDoesNotExist()
        compose.onNodeWithContentDescription("No heart rate reading").assertDoesNotExist()
    }

    /** Real fonts: the default graphics mode's stand-in text metrics are shorter and would hide a taller dock. */
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test
    fun `RideMetricsDock keeps its height with zones, live or lost`() {
        var state by mutableStateOf(heartRateRide(138, maxHr = null))
        compose.setContent {
            OpenRideTheme { RideMetricsDock(uiState = state, modifier = Modifier.testTag("dock")) }
        }
        fun height() = compose.onNodeWithTag("dock").fetchSemanticsNode().size.height
        val withoutZones = height()
        for (bpm in listOf(138, 184, null)) {
            state = heartRateRide(bpm, maxHr = 185)
            compose.waitForIdle()
            assertEquals("at $bpm bpm", withoutZones, height())
        }
        // Both gauges at once, up to the burning match and the red-hot thermometer.
        for (watts in listOf(99, 320, 420)) {
            state = heartRateRide(184, maxHr = 185, ftp = 200, watts = watts)
            compose.waitForIdle()
            assertEquals("at $watts W with an FTP", withoutZones, height())
        }
        state = heartRateRide(null, maxHr = 185)
        compose.waitForIdle()
        // The signal is out: the zone's name goes, the gauge stays as an empty track.
        compose.onNodeWithText("Lost").assertIsDisplayed()
        compose.onNodeWithText("Z1").assertDoesNotExist()
        compose.onNodeWithContentDescription("No heart rate reading").assertIsDisplayed()
    }

    @Test
    fun `RideMetricsDock hides HR slot when no HR monitor is paired or connected`() {
        val state = InRideUiState(
            elapsedSec = 120,
            sessionState = RideSessionState.Active,
            metrics = BikeMetrics(cadenceRpm = 80, resistancePercent = 40, powerWatts = 140, speedMph = 18.0),
            aggregates = LiveAggregates(avgCadence = 78, maxCadence = 85, avgPower = 135, maxPower = 160, avgResistance = 39, outputKj = 16.2),
            distanceMiles = 0.6,
        )

        assertFalse(VideoHudLabels.showHeartRate(state))
        compose.setContent {
            OpenRideTheme {
                RideMetricsDock(uiState = state)
            }
        }

        compose.onNodeWithText("80").assertIsDisplayed()
        compose.onNodeWithText("HR").assertDoesNotExist()
    }

    @Test
    fun `RideMetricsDock replaces zeroed cadence and output with auto-pause notice while keeping resistance and HR`() {
        val state = InRideUiState(
            elapsedSec = 886,
            sessionState = RideSessionState.Paused,
            autoPaused = true,
            metrics = BikeMetrics(cadenceRpm = 0, resistancePercent = 20, powerWatts = 0, speedMph = 0.0),
            aggregates = LiveAggregates(avgCadence = 59, maxCadence = 73, avgPower = 81, maxPower = 117, avgResistance = 44, outputKj = 71.766),
            distanceMiles = 3.65,
            heartRateBpm = 142,
            heartRateConnectionState = ConnectionState.Connected,
        )

        compose.setContent {
            OpenRideTheme {
                RideMetricsDock(uiState = state)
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
    fun `remainingSec tracks duration minus anchored playback position and clamps at zero`() {
        assertNull(VideoHudLabels.remainingSec(null, 0, 0, 100))
        assertNull(VideoHudLabels.remainingSec(0, 0, 0, 100))
        // 30-min video, last reported at 2:00, one second ago -> 27:59 remaining
        assertEquals(1_679, VideoHudLabels.remainingSec(1_800, anchorVideoSec = 120, anchorElapsedSec = 120, currentElapsedSec = 121))
        // Rider scrubbed to 10:00 at elapsed 120s, then rode 2s -> position 602s -> 1198s remaining
        assertEquals(1_198, VideoHudLabels.remainingSec(1_800, anchorVideoSec = 600, anchorElapsedSec = 120, currentElapsedSec = 122))
        // Never negative (including anchor past duration or backwards elapsed delta)
        assertEquals(0, VideoHudLabels.remainingSec(1_800, anchorVideoSec = 1_798, anchorElapsedSec = 100, currentElapsedSec = 103))
        assertEquals(0, VideoHudLabels.remainingSec(1_800, anchorVideoSec = 1_900, anchorElapsedSec = 100, currentElapsedSec = 100))
        assertEquals(1_200, VideoHudLabels.remainingSec(1_800, anchorVideoSec = 600, anchorElapsedSec = 120, currentElapsedSec = 100))
    }

    @Test
    fun `the race says ahead, behind or level in words, not only in colour`() {
        fun gap(best: Double, you: Double, leading: Boolean = you > best) = VideoHudLabels.raceGap(
            RaceStandings(
                if (leading) listOf(Racer.YOU, Racer.THIS_CLASS) else listOf(Racer.THIS_CLASS, Racer.YOU),
                mapOf(Racer.THIS_CLASS to best, Racer.YOU to you),
                finalKj = emptyMap(),
            ),
            Racer.THIS_CLASS,
        ).first

        assertEquals("3 to catch", gap(best = 163.4, you = 160.4))
        assertEquals("+4 ahead", gap(best = 156.0, you = 160.0))
        assertEquals("the difference of the rounded numbers", "1 to catch", gap(best = 160.6, you = 160.4))
        assertEquals("Even", gap(best = 160.2, you = 160.0))
        assertEquals("Just ahead", gap(best = 160.0, you = 160.2))
        assertEquals("a pass not made yet", "Even", gap(best = 160.0, you = 160.2, leading = false))
    }

    /** The ride goes on while the rider is in another app or the class buffers, but the video doesn't. */
    @Test
    fun `remainingSec stops counting when the player stops reporting its position`() {
        fun after(sec: Int) = VideoHudLabels.remainingSec(1_800, anchorVideoSec = 600, anchorElapsedSec = 120, currentElapsedSec = 120 + sec)

        assertEquals(after(10), after(60))
        assertTrue("within a few seconds of the video", 1_200 - after(60)!! <= 4)
    }

    @Test
    fun `VideoElapsedPanel renders both ELAPSED and REMAINING when duration is known`() {
        compose.setContent {
            OpenRideTheme {
                VideoElapsedPanel(
                    uiState = InRideUiState(elapsedSec = 116, goal = RideGoal.Duration(1_800)),
                    remainingSec = 1_684,
                )
            }
        }

        compose.onNodeWithText("ELAPSED").assertIsDisplayed()
        compose.onNodeWithText("01:56").assertIsDisplayed()
        compose.onNodeWithText("REMAINING").assertIsDisplayed()
        compose.onNodeWithText("28:04").assertIsDisplayed()
        compose.onNodeWithText("GOAL 30:00").assertIsDisplayed()
    }

    @Test
    fun `GutterMusicSetupCard explains Notification access and wires Enable and Open actions`() {
        var enabled = 0
        var opened = 0
        compose.setContent {
            OpenRideTheme {
                dev.digitalducktape.openride.ui.music.GutterMusicSetupCard(
                    musicAppLabel = "Spotify",
                    onEnableControls = { enabled++ },
                    onOpenApp = { opened++ },
                )
            }
        }

        compose.onNodeWithText("Music controls").assertIsDisplayed()
        compose.onNodeWithText("Enable").performClick()
        compose.onNodeWithText("Open Spotify").performClick()
        assertEquals(1, enabled)
        assertEquals(1, opened)
    }

    @Test
    fun `VideoElapsedPanel collapses into TIME shade while keeping PAUSED visible`() {
        var toggled = 0
        compose.setContent {
            OpenRideTheme {
                VideoElapsedPanel(
                    uiState = InRideUiState(
                        elapsedSec = 116,
                        sessionState = RideSessionState.Paused,
                        autoPaused = false,
                        goal = RideGoal.Duration(1_800),
                    ),
                    remainingSec = 1_684,
                    collapsed = true,
                    onToggleCollapsed = { toggled++ },
                )
            }
        }

        compose.onNodeWithText("TIME").assertIsDisplayed().performClick()
        compose.onNodeWithText("PAUSED").assertIsDisplayed()
        compose.onNodeWithText("01:56").assertDoesNotExist()
        compose.onNodeWithText("28:04").assertDoesNotExist()
        assertEquals(1, toggled)
    }

    @Test
    fun `FullscreenControlRail keeps ride pause and resume separate from music transport`() {
        var ridePaused by mutableStateOf(false)
        var rideToggles = 0
        var restored = 0
        var toggled = 0
        var openedApp = 0
        var prev = 0
        var playPause = 0
        var next = 0
        compose.setContent {
            OpenRideTheme {
                FullscreenControlRail(
                    isPaused = ridePaused,
                    onPauseResume = {
                        rideToggles++
                        ridePaused = !ridePaused
                    },
                    showMusicToggle = true,
                    musicExpanded = true,
                    onRestoreHud = { restored++ },
                    onToggleMusic = { toggled++ },
                    expandedMusicContent = {
                        dev.digitalducktape.openride.ui.music.FullscreenRailTransportColumn(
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
                            onOpenApp = { openedApp++ },
                            onPrevious = { prev++ },
                            onPlayPause = { playPause++ },
                            onNext = { next++ },
                        )
                    },
                )
            }
        }

        compose.onNodeWithText("● REC").assertIsDisplayed()
        compose.onNodeWithContentDescription("Pause ride").performClick()
        compose.onNodeWithText("PAUSED").assertIsDisplayed()
        compose.onNodeWithContentDescription("Resume ride").performClick()
        compose.onNodeWithText("● REC").assertIsDisplayed()
        assertEquals(2, rideToggles)
        assertEquals(0, playPause)
        compose.onNodeWithContentDescription("Show ride HUD").performClick()
        compose.onNodeWithContentDescription("Hide music player").performClick()
        compose.onNodeWithContentDescription("Previous").performClick()
        compose.onNodeWithContentDescription("Pause").performClick()
        compose.onNodeWithContentDescription("Next").performClick()
        assertEquals(1, restored)
        assertEquals(1, toggled)
        assertEquals(1, prev)
        assertEquals(1, playPause)
        assertEquals(2, rideToggles)
        assertEquals(1, next)
    }

    @Test
    fun `the heart-rate graph names the live zone only once a max heart rate is set`() {
        var state by mutableStateOf(heartRateRide(138, maxHr = 185))
        compose.setContent {
            OpenRideTheme { RideMetricsDock(uiState = state, selectedGraphMetric = EffortGraphMetric.HEART_RATE) }
        }
        compose.onNodeWithText("HR · Z3").assertIsDisplayed()

        state = heartRateRide(138, maxHr = null)
        compose.waitForIdle()
        compose.onNodeWithText("HR · Z3").assertDoesNotExist()
        // Both the HR dock cell header and the effort graph header now show "HR".
        compose.onAllNodesWithText("HR").assertCountEquals(2)
        compose.onNodeWithContentDescription("Effort graph showing Heart Rate, tap to switch metric").assertIsDisplayed()
    }

    @Test
    fun `RideMetricsDock centers cadence, output and resistance with graph left and HR right`() {
        compose.setContent { OpenRideTheme { RideMetricsDock(uiState = heartRateRide(138, maxHr = 185)) } }

        fun left(label: String) = compose.onNodeWithText(label).fetchSemanticsNode().boundsInRoot.left
        val graph = compose.onNodeWithContentDescription("Effort graph showing Output, tap to switch metric")
            .fetchSemanticsNode().boundsInRoot.left
        val shown = listOf(left("SPEED"), graph, left("CADENCE · RPM"), left("OUTPUT · WATTS"), left("RESISTANCE · %"), left("HR"), left("TOTAL"))
        assertEquals(shown.sorted(), shown)
    }

    @Test
    fun `RideMetricsDock without notices keeps its numbers through an auto-pause`() {
        val state = InRideUiState(
            sessionState = RideSessionState.Paused,
            autoPaused = true,
            metrics = BikeMetrics(cadenceRpm = 0, resistancePercent = 20, powerWatts = 0, speedMph = 0.0),
            aggregates = LiveAggregates(avgCadence = 59, maxCadence = 73, avgPower = 81, maxPower = 117, avgResistance = 44, outputKj = 71.766),
        )
        compose.setContent { OpenRideTheme { RideMetricsDock(uiState = state, showNotices = false) } }

        compose.onNodeWithText("AUTO-PAUSED").assertDoesNotExist()
        compose.onNodeWithText("81").assertIsDisplayed()
        compose.onNodeWithText("73").assertIsDisplayed()
    }

    @Test
    fun `RideMetricsDock taps switch and cycle the live effort graph metric`() {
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
            aggregates = LiveAggregates(avgCadence = 82, maxCadence = 89, avgPower = 193, maxPower = 237, avgResistance = 44, outputKj = 5.79),
            distanceMiles = 0.2,
            ftp = 200,
            heartRateBpm = 149,
            heartRateConnectionState = ConnectionState.Connected,
            recentSamples = samples,
        )

        compose.setContent {
            OpenRideTheme {
                RideMetricsDock(uiState = state)
            }
        }

        // Starts on Output with live Power Zone label (237 W at 200 FTP = Z5).
        compose.onNodeWithText("OUTPUT · Z5").assertIsDisplayed()
        compose.onNodeWithText("MAX 237").assertIsDisplayed()

        // Tap Cadence cell -> graph switches to Cadence.
        compose.onNodeWithText("CADENCE · RPM").performClick()
        compose.onNodeWithText("CADENCE").assertIsDisplayed()
        compose.onNodeWithText("MAX 89").assertIsDisplayed()

        // Tap graph itself -> cycles to Resistance.
        compose.onNodeWithContentDescription("Effort graph showing Cadence, tap to switch metric").performClick()
        compose.onNodeWithText("RESISTANCE").assertIsDisplayed()

        // Tap HR cell -> switches directly to Heart Rate.
        compose.onNodeWithText("HR").performClick()
        compose.onNodeWithContentDescription("Effort graph showing Heart Rate, tap to switch metric").assertIsDisplayed()
        compose.onNodeWithText("MAX 149").assertIsDisplayed()

        // Tap graph again -> wraps back to Output.
        compose.onNodeWithContentDescription("Effort graph showing Heart Rate, tap to switch metric").performClick()
        compose.onNodeWithText("OUTPUT · Z5").assertIsDisplayed()
    }

    @Test
    fun `VideoHudLabels percentOfFtp caps at 999 and calories matches KCAL_PER_KJ`() {
        assertNull(VideoHudLabels.percentOfFtp(200, null))
        assertNull(VideoHudLabels.percentOfFtp(200, 0))
        assertEquals(100, VideoHudLabels.percentOfFtp(200, 200))
        assertEquals(999, VideoHudLabels.percentOfFtp(5000, 200))
        assertEquals(0, VideoHudLabels.percentOfFtp(-50, 200))
        assertEquals(96, VideoHudLabels.calories(100.0))
    }
}
