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
import dev.digitalducktape.openride.core.music.NowPlaying
import dev.digitalducktape.openride.core.ride.LiveAggregates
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
    )

    @Test
    fun snapshots() {
        val dir = System.getProperty("openride.snapshots")
        assumeTrue(dir != null)

        val liveHr = InRideUiState(
            elapsedSec = 886,
            sessionState = RideSessionState.Active,
            metrics = BikeMetrics(cadenceRpm = 67, resistancePercent = 44, powerWatts = 99, speedMph = 16.2),
            aggregates = LiveAggregates(avgCadence = 59, maxCadence = 73, avgPower = 81, maxPower = 117, avgResistance = 44),
            distanceMiles = 3.65,
            ftp = 180,
            heartRateBpm = 142,
            heartRateConnectionState = ConnectionState.Connected,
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
            heartRateConnectionState = if (bpm != null) ConnectionState.Connected else ConnectionState.Disconnected,
        )

        val cases = listOf(
            Shot("video-hud-live-hr", liveHr),
            Shot(
                "video-hud-hr-off",
                liveHr.copy(heartRateBpm = null, heartRatePaired = false, heartRateConnectionState = ConnectionState.Unavailable),
            ),
            Shot(
                "video-hud-extreme",
                liveHr.copy(
                    elapsedSec = 5_025,
                    goal = RideGoal.Duration(5_400),
                    metrics = BikeMetrics(cadenceRpm = 118, resistancePercent = 100, powerWatts = 1234, speedMph = 31.2),
                    aggregates = LiveAggregates(avgCadence = 101, maxCadence = 131, avgPower = 612, maxPower = 1388, avgResistance = 88),
                    distanceMiles = 41.07,
                    heartRateBpm = 184,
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
                "video-hud-hidden-music",
                liveHr,
                hudVisible = false,
                classMuted = true,
                nowPlaying = NowPlaying("com.example.music", "Title", "Artist", null, null, isPlaying = true, canPrevious = true, canNext = true),
            ),
            Shot("video-hud-hr-z3", withZones(138)),
            Shot("video-hud-hr-z5-warm", withZones(168)),
            Shot("video-hud-hr-z5-redline", withZones(184)),
            Shot("video-hud-hr-zones-lost", withZones(null)),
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
                        // Simulated 16:9 YouTube class video area centered inside the black viewport.
                        Box(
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
                            VideoElapsedPanel(uiState = shot.state, modifier = Modifier.align(Alignment.TopStart))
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
                        VideoMetricsDock(uiState = shot.state)
                    }
                }
            }
        }

        cases.forEach { c ->
            shot = c
            compose.waitForIdle()
            save(File(dir, "${c.name}.png"))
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
