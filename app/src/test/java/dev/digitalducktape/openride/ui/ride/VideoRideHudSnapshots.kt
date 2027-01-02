package dev.digitalducktape.openride.ui.ride

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.digitalducktape.openride.core.data.RideSample
import dev.digitalducktape.openride.core.music.NowPlaying
import dev.digitalducktape.openride.core.ride.ClassStage
import dev.digitalducktape.openride.core.ride.IntervalWorkout
import dev.digitalducktape.openride.core.ride.LiveAggregates
import dev.digitalducktape.openride.core.ride.RaceStandings
import dev.digitalducktape.openride.core.ride.Racer
import dev.digitalducktape.openride.core.ride.RideGoal
import dev.digitalducktape.openride.core.ride.RideSessionState
import dev.digitalducktape.openride.core.sensor.BikeMetrics
import dev.digitalducktape.openride.core.sensor.ConnectionState
import dev.digitalducktape.openride.ui.designsystem.BikeWindow
import dev.digitalducktape.openride.ui.designsystem.OrColors
import dev.digitalducktape.openride.ui.designsystem.OrType
import dev.digitalducktape.openride.ui.music.FullscreenRailTransportColumn
import dev.digitalducktape.openride.ui.music.GutterMiniPlayerCard
import dev.digitalducktape.openride.ui.theme.OpenRideTheme
import java.io.File
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Writes full 1280x672 dp Bike+ PNGs of the compact video HUD when -Popenride.snapshots=<dir> is passed. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w1280dp-h672dp-land-hdpi")
class VideoRideHudSnapshots {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private data class Shot(
        val name: String,
        val state: InRideUiState,
        val classMuted: Boolean = false,
        val hudVisible: Boolean = true,
        val nowPlaying: NowPlaying? = null,
        val graphMetric: EffortGraphMetric = EffortGraphMetric.OUTPUT,
        val remainingSec: Int? = null,
        val stage: ClassStage = ClassStage.PLAYING,
        val race: RaceStandings? = null,
        val raceHidden: Boolean = false,
        val lengthLabel: String = "30 min",
        val celebrate: Boolean = false,
    )

    private fun race(lengthBest: Double?, thisClass: Double, you: Double = 160.0, gaining: Boolean = false, raceEnd: Double = 1.7): RaceStandings {
        val kj = listOfNotNull(lengthBest?.let { Racer.LENGTH_BEST to it }, Racer.THIS_CLASS to thisClass, Racer.YOU to you).toMap()
        return RaceStandings(kj.keys.sortedByDescending { kj.getValue(it) }, kj, (kj - Racer.YOU).mapValues { it.value * raceEnd }, gaining)
    }

    private fun sampleIntervalWave(extreme: Boolean = false): List<RideSample> =
        List(150) { t ->
            val phase = t / 150.0
            val baseW = when {
                phase <= 0.10 -> 95.0
                phase <= 0.28 -> 95.0 + ((phase - 0.10) / 0.18) * 75.0
                phase <= 0.48 -> 170.0 + ((phase - 0.28) / 0.20) * 145.0
                phase <= 0.64 -> 315.0 - ((phase - 0.48) / 0.16) * 225.0
                phase <= 0.84 -> 90.0 + ((phase - 0.64) / 0.20) * 180.0
                else -> 270.0 - ((phase - 0.84) / 0.16) * 45.0
            }
            val scale = if (extreme) 3.8 else 1.0
            val power = (baseW * scale).toInt().coerceAtLeast(55)
            val cadence = (68 + ((baseW - 90.0) / 225.0) * 34.0).toInt().coerceIn(55, 118)
            val resistance = (32 + ((baseW - 90.0) / 225.0) * 26.0).toInt().coerceIn(22, 100)
            val hr = (122 + ((baseW - 90.0) / 225.0) * 50.0).toInt().coerceIn(115, 184)
            RideSample(
                rideId = 0L,
                tSec = t,
                cadence = cadence,
                resistance = resistance,
                power = power,
                heartRateBpm = hr,
            )
        }

    @Test
    fun snapshots() {
        val dir = System.getProperty("openride.snapshots")
        assumeTrue(dir != null)

        val wave = sampleIntervalWave()
        val liveHr = InRideUiState(
            elapsedSec = 886,
            sessionState = RideSessionState.Active,
            metrics = BikeMetrics(cadenceRpm = 88, resistancePercent = 48, powerWatts = 225, speedMph = 19.2),
            aggregates = LiveAggregates(avgCadence = 79, maxCadence = 102, avgPower = 181, maxPower = 315, avgResistance = 44, outputKj = 160.366),
            distanceMiles = 3.65,
            ftp = 200,
            heartRateBpm = 158,
            heartRateConnectionState = ConnectionState.Connected,
            recentSamples = wave,
        )

        // Built whole: `copy` would keep the old zone.
        fun withZones(bpm: Int?) = InRideUiState(
            elapsedSec = liveHr.elapsedSec,
            sessionState = liveHr.sessionState,
            metrics = liveHr.metrics,
            aggregates = liveHr.aggregates,
            distanceMiles = liveHr.distanceMiles,
            ftp = liveHr.ftp,
            maxHeartRateBpm = 185,
            heartRateBpm = bpm,
            heartRatePaired = true,
            recentSamples = wave,
            heartRateConnectionState = if (bpm != null) ConnectionState.Connected else ConnectionState.Disconnected,
        )

        val cases = listOf(
            Shot("video-hud-live-hr", liveHr),
            Shot("video-hud-intervals", liveHr.copy(goal = RideGoal.Intervals(IntervalWorkout.FourByFour), elapsedSec = 1_300)),
            Shot("video-hud-live-hr-no-ftp", liveHr.copy(ftp = null)),
            Shot("video-hud-live-hr-cadence-graph", liveHr, graphMetric = EffortGraphMetric.CADENCE),
            Shot(
                "video-hud-hr-off",
                liveHr.copy(heartRateBpm = null, heartRatePaired = false, heartRateConnectionState = ConnectionState.Unavailable),
            ),
            Shot(
                "video-hud-extreme",
                liveHr.copy(
                    elapsedSec = 5_025,
                    goal = RideGoal.Duration(5_400),
                    metrics = BikeMetrics(cadenceRpm = 118, resistancePercent = 100, powerWatts = 1999, speedMph = 31.2),
                    aggregates = LiveAggregates(avgCadence = 101, maxCadence = 131, avgPower = 999, maxPower = 1999, avgResistance = 88, maxResistance = 100, outputKj = 3075.3),
                    distanceMiles = 41.07,
                    heartRateBpm = 184,
                    recentSamples = sampleIntervalWave(extreme = true),
                ),
            ),
            Shot(
                "video-hud-paused-muted-lost",
                liveHr.copy(
                    sessionState = RideSessionState.Paused,
                    heartRateBpm = null,
                    heartRatePaired = true,
                    heartRateConnectionState = ConnectionState.Disconnected,
                ),
                classMuted = true,
            ),
            Shot(
                "video-hud-autopaused",
                liveHr.copy(
                    sessionState = RideSessionState.Paused,
                    autoPaused = true,
                    metrics = BikeMetrics(cadenceRpm = 0, resistancePercent = 20, powerWatts = 0, speedMph = 0.0),
                ),
                classMuted = true,
                nowPlaying = NowPlaying(
                    packageName = "com.spotify.music",
                    title = "Midnight City",
                    artist = "M83",
                    art = null,
                    artUri = null,
                    isPlaying = true,
                    canPrevious = true,
                    canNext = true,
                ),
            ),
            Shot("video-hud-hidden", liveHr, hudVisible = false),
            Shot(
                "video-hud-hidden-manual-paused",
                liveHr.copy(sessionState = RideSessionState.Paused),
                hudVisible = false,
                classMuted = true,
                nowPlaying = NowPlaying("com.example.music", "Title", "Artist", null, null, isPlaying = true, canPrevious = true, canNext = true),
            ),
            Shot(
                "video-hud-hidden-music",
                liveHr,
                hudVisible = false,
                classMuted = true,
                nowPlaying = NowPlaying("com.example.music", "Title", "Artist", null, null, isPlaying = true, canPrevious = true, canNext = true),
            ),
            Shot("video-hud-hr-z3", withZones(138)),
            Shot("video-hud-remaining", withZones(138), remainingSec = 914),
            Shot("video-hud-hr-z4-graph", withZones(158), graphMetric = EffortGraphMetric.HEART_RATE),
            Shot("video-hud-hr-z5-warm", withZones(168)),
            Shot("video-hud-hr-z5-redline", withZones(184)),
            Shot("video-hud-hr-zones-lost", withZones(null)),
            Shot("video-hud-class-complete", liveHr, stage = ClassStage.COMPLETE),
            Shot("video-hud-cooldown", liveHr, stage = ClassStage.COOLDOWN),
            Shot("video-hud-race-chasing", liveHr, remainingSec = 914, race = race(163.0, 156.0, gaining = true)),
            Shot("video-hud-race-last-kj", liveHr, remainingSec = 914, race = race(160.7, 152.0, gaining = true)),
            Shot("video-hud-race-leading", liveHr, remainingSec = 914, race = race(158.0, 152.0, gaining = true)),
            Shot("video-hud-race-far-behind", liveHr.copy(elapsedSec = 5_025, goal = RideGoal.Output(250.0)), remainingSec = 4_100, race = race(1272.5, 1261.0, you = 1160.0, raceEnd = 1.5), lengthLabel = "10–15 min"),
            Shot("video-hud-race-one-rival", liveHr, remainingSec = 914, race = race(null, 156.0)),
            Shot("video-hud-race-hidden", liveHr, remainingSec = 914, race = race(163.0, 156.0), raceHidden = true),
            Shot("video-hud-race-result", liveHr, stage = ClassStage.COMPLETE, race = race(156.0, 150.0, raceEnd = 1.0)),
            Shot("video-hud-record-class", liveHr, stage = ClassStage.COMPLETE, race = race(170.0, 150.0, raceEnd = 1.0)),
        )

        var shot by mutableStateOf(cases.first())
        compose.setContent {
            OpenRideTheme {
                Column(
                    modifier = Modifier
                        .size(BikeWindow.Width, BikeWindow.Height)
                        .testTag("video_shot")
                        .background(Color.Black),
                ) {
                    shot.state.goalProgress?.let { GoalHairline(it) }
                    Box(modifier = Modifier.weight(1f).fillMaxWidth().background(Color.Black)) {
                        if (shot.stage != ClassStage.PLAYING) {
                            ClassCompletePanel(
                                stage = shot.stage,
                                elapsedSec = shot.state.elapsedSec,
                                onKeepRiding = {},
                                onFinish = {},
                                record = shot.race?.record,
                                lengthLabel = shot.lengthLabel,
                                celebrate = shot.celebrate,
                                modifier = Modifier.padding(horizontal = 128.dp).fillMaxSize(),
                            )
                        } else Box( // Simulated 16:9 YouTube class video area centered inside the black viewport.
                            modifier = Modifier
                                .align(Alignment.Center)
                                .then(
                                    if (shot.hudVisible) Modifier.fillMaxHeight()
                                    else Modifier.padding(horizontal = FullscreenRailWidth).fillMaxWidth(),
                                )
                                .aspectRatio(16f / 9f)
                                .background(
                                    Brush.verticalGradient(
                                        listOf(Color(0xFF4A2C6B), Color(0xFF7B5EA7), Color(0xFF282038)),
                                    ),
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "16:9 YOUTUBE CLASS VIDEO (100% UNOBSTRUCTED)",
                                style = OrType.Subtitle,
                                color = OrColors.OnBackground.copy(alpha = 0.7f),
                            )
                        }
                        if (shot.hudVisible) {
                            Column(Modifier.align(Alignment.TopStart).fillMaxHeight()) {
                                VideoElapsedPanel(uiState = shot.state, remainingSec = shot.remainingSec)
                                shot.race?.let {
                                    ClassRaceStrip(it, shot.lengthLabel, shot.stage != ClassStage.PLAYING, shot.raceHidden, onHiddenChange = {}, modifier = Modifier.weight(1f))
                                }
                            }
                            Column(
                                modifier = Modifier.align(Alignment.TopEnd),
                                horizontalAlignment = Alignment.End,
                            ) {
                                VideoRideControls(
                                    classMuted = shot.classMuted,
                                    isPaused = shot.state.isPaused,
                                    musicOpen = shot.classMuted && shot.nowPlaying != null,
                                    onToggleMute = {},
                                    onPauseResume = {},
                                    onEndRide = {},
                                    onHideHud = {},
                                    onToggleMusic = {},
                                )
                                shot.nowPlaying?.takeIf { shot.classMuted }?.let { track ->
                                    GutterMiniPlayerCard(
                                        playing = track,
                                        onOpenApp = {},
                                        onPrevious = {},
                                        onPlayPause = {},
                                        onNext = {},
                                        modifier = Modifier.padding(top = 12.dp, end = 12.dp),
                                    )
                                }
                            }
                        } else {
                            FullscreenControlRail(
                                isPaused = shot.state.isPaused,
                                onPauseResume = {},
                                showMusicToggle = shot.classMuted && shot.nowPlaying != null,
                                musicExpanded = true,
                                onRestoreHud = {},
                                onToggleMusic = {},
                                modifier = Modifier.align(Alignment.TopEnd),
                                expandedMusicContent = {
                                    shot.nowPlaying?.let { FullscreenRailTransportColumn(it, {}, {}, {}, {}) }
                                },
                            )
                        }
                    }
                    if (shot.hudVisible) {
                        RideMetricsDock(
                            uiState = shot.state,
                            selectedGraphMetric = shot.graphMetric,
                        )
                    } else {
                        VideoHudLabels.hiddenHudNotice(shot.state)?.let { notice ->
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(OrColors.Surface)
                                    .padding(vertical = 4.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                VideoStatusNotice(notice = notice, compactInline = true)
                            }
                        }
                    }
                }
            }
        }

        cases.forEach { c ->
            shot = c
            compose.waitForIdle()
            save(File(dir, "${c.name}.png"))
        }

        // The record's celebration, a tenth of a second apart.
        shot = cases.first()
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        shot = cases.first { it.name == "video-hud-race-result" }.copy(celebrate = true)
        repeat(98) {
            compose.mainClock.advanceTimeBy(100)
            save(File(dir, "record-$it.png"))
        }
    }

    private fun save(file: File) {
        file.parentFile?.mkdirs()
        val bounds = compose.onNodeWithTag("video_shot").fetchSemanticsNode().boundsInRoot
        val root = compose.activity.window.decorView
        val full = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(android.graphics.Canvas(full))
        val bmp = Bitmap.createBitmap(
            full,
            bounds.left.toInt().coerceAtLeast(0),
            bounds.top.toInt().coerceAtLeast(0),
            bounds.width.toInt().coerceAtMost(full.width - bounds.left.toInt().coerceAtLeast(0)),
            bounds.height.toInt().coerceAtMost(full.height - bounds.top.toInt().coerceAtLeast(0)),
        )
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
