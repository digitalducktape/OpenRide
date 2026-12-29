package dev.digitalducktape.openride.ui.ride

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createAndroidComposeRule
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
import dev.digitalducktape.openride.ui.designsystem.BikeWindow
import dev.digitalducktape.openride.ui.designsystem.OrColors
import dev.digitalducktape.openride.ui.designsystem.OrIcons
import dev.digitalducktape.openride.ui.designsystem.OrShapes
import dev.digitalducktape.openride.ui.designsystem.OrSpacing
import dev.digitalducktape.openride.ui.designsystem.OrType
import dev.digitalducktape.openride.ui.theme.OpenRideTheme
import java.io.File
import kotlin.math.sin
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Writes full-screen PNGs of Just Ride when -Popenride.snapshots=<dir> is passed. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w1280dp-h672dp-land-hdpi")
class InRideSnapshots {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun ride(
        watts: Int = 179,
        bpm: Int? = 138,
        ftp: Int? = 200,
        maxHr: Int? = 185,
        paired: Boolean = true,
        autoPaused: Boolean = false,
        manualPaused: Boolean = false,
        sensorsOffline: Boolean = false,
    ) = InRideUiState(
        elapsedSec = 615,
        sessionState = if (autoPaused || manualPaused) RideSessionState.Paused else RideSessionState.Active,
        autoPaused = autoPaused,
        sensorsOffline = sensorsOffline,
        metrics = BikeMetrics(cadenceRpm = if (autoPaused) 0 else 84, resistancePercent = 47, powerWatts = watts, speedMph = if (autoPaused) 0.0 else 19.2),
        aggregates = LiveAggregates(avgCadence = 81, maxCadence = 90, avgPower = 168, maxPower = maxOf(watts, 195), avgResistance = 44, outputKj = 103.32),
        distanceMiles = 3.25,
        goal = RideGoal.Duration(1_800),
        ftp = ftp,
        maxHeartRateBpm = maxHr,
        heartRateBpm = bpm,
        heartRatePaired = paired,
        heartRateConnectionState = when {
            !paired -> ConnectionState.Unavailable
            bpm == null -> ConnectionState.Disconnected
            else -> ConnectionState.Connected
        },
        recentSamples = List(150) { t ->
            val wave = sin(t / 14.0)
            RideSample(0L, t, cadence = 82 + (wave * 9).toInt(), resistance = 45, power = 175 + (wave * 70).toInt(), heartRateBpm = 134 + (wave * 8).toInt())
        },
    )

    @Test
    fun snapshots() {
        val dir = System.getProperty("openride.snapshots")
        assumeTrue(dir != null)

        val cases = mapOf(
            "just-ride-zones" to ride(),
            "just-ride-plain" to ride(ftp = null, maxHr = null),
            "just-ride-no-strap" to ride(paired = false, bpm = null),
            "just-ride-strap-lost" to ride(bpm = null),
            "just-ride-sprint" to ride(watts = 410, bpm = 184),
            "just-ride-auto-paused" to ride(watts = 0, autoPaused = true),
            "just-ride-manual-paused" to ride(manualPaused = true),
            "intervals-warmup" to ride().copy(goal = RideGoal.Intervals(IntervalWorkout.FourByFour), elapsedSec = 95),
            "intervals-hard" to ride().copy(goal = RideGoal.Intervals(IntervalWorkout.FourByFour), elapsedSec = 1_075),
            "intervals-recovery-no-ftp" to ride(ftp = null).copy(goal = RideGoal.Intervals(IntervalWorkout.FourByFour), elapsedSec = 1_300),
            "intervals-paused" to ride(manualPaused = true).copy(goal = RideGoal.Intervals(IntervalWorkout.FourByFour), elapsedSec = 1_075),
            "intervals-done" to ride().copy(goal = RideGoal.Intervals(IntervalWorkout.FourByFour), elapsedSec = 2_710),
            "just-ride-sensors-offline" to ride(sensorsOffline = true),
        )
        var state by mutableStateOf(cases.values.first())
        compose.setContent {
            OpenRideTheme {
                InRideContent(state, onPauseResume = {}, onEndRide = {}, onStayPaused = {}, modifier = Modifier.size(BikeWindow.Width, BikeWindow.Height))
            }
        }
        cases.forEach { (name, case) ->
            state = case
            compose.waitForIdle()
            val root = compose.activity.window.decorView
            val bmp = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
            root.draw(Canvas(bmp))
            File(dir, "$name.png").apply { parentFile?.mkdirs() }.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    /** Just Ride as it is on the bike, where the music panel is always there. */
    @Test
    fun intervalSnapshotsWithMusic() {
        val dir = System.getProperty("openride.snapshots")
        assumeTrue(dir != null)
        fun at(sec: Int, workout: IntervalWorkout = IntervalWorkout.FourByFour, state: InRideUiState = ride()) =
            state.copy(goal = RideGoal.Intervals(workout), elapsedSec = sec)
        val short = IntervalWorkout.PRESETS.map { it.second }.minBy { it.hardSec }
        val route = RoutePosition(distanceAlongMeters = 1_609.34, totalDistanceMeters = 4_828.02, elevationMeters = 120.0, gradePercent = 3.5)
        val cases = mapOf(
            "warmup" to at(95),
            "hard" to at(1_075),
            "recovery" to at(1_300).let { it.copy(metrics = it.metrics.copy(cadenceRpm = 86)) },
            "short" to at(short.warmUpSec + 25, short),
            "route" to at(1_075).copy(routePosition = route),
            "route-paused" to at(1_075, state = ride(manualPaused = true)).copy(routePosition = route),
            "sensors-lost" to at(1_075, state = ride(sensorsOffline = true)),
            "paused" to at(1_075, state = ride(manualPaused = true)),
            "auto-paused" to at(1_075, state = ride(watts = 0, autoPaused = true)),
            "cooldown-end" to at(IntervalWorkout.FourByFour.totalSec - 9),
            "done" to at(IntervalWorkout.FourByFour.totalSec + 10),
        )
        var state by mutableStateOf(cases.values.first())
        compose.setContent {
            OpenRideTheme {
                InRideContent(
                    state, onPauseResume = {}, onEndRide = {}, onStayPaused = {}, modifier = Modifier.size(BikeWindow.Width, BikeWindow.Height),
                    musicPanel = { MusicStandIn() },
                )
            }
        }
        cases.forEach { (name, case) ->
            state = case
            compose.waitForIdle()
            val root = compose.activity.window.decorView
            val bmp = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
            root.draw(Canvas(bmp))
            File(dir, "blocks-$name.png").apply { parentFile?.mkdirs() }.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test
    fun raceSnapshots() {
        val dir = System.getProperty("openride.snapshots")
        assumeTrue(dir != null)
        fun race(you: Double, justRide: Double, length: Double, finished: Boolean = false) = TimedRace(
            RaceStandings(
                order = mapOf(Racer.YOU to you, Racer.THIS_CLASS to justRide, Racer.LENGTH_BEST to length).entries.sortedByDescending { it.value }.map { it.key },
                kj = mapOf(Racer.LENGTH_BEST to length, Racer.THIS_CLASS to justRide, Racer.YOU to you),
                finalKj = if (finished) mapOf(Racer.LENGTH_BEST to length, Racer.THIS_CLASS to justRide) else mapOf(Racer.LENGTH_BEST to 312.0, Racer.THIS_CLASS to 298.0),
                gaining = !finished,
            ),
            timedSec = 1_800, finished = finished,
        )
        var music by mutableStateOf(false)
        var race by mutableStateOf(race(103.0, 101.0, 107.0))
        var celebrate by mutableStateOf(false)
        compose.setContent {
            OpenRideTheme {
                InRideContent(
                    if (race.finished) ride().copy(elapsedSec = 1_803) else ride(),
                    onPauseResume = {}, onEndRide = {}, onStayPaused = {}, modifier = Modifier.size(BikeWindow.Width, BikeWindow.Height),
                    race = race, celebrate = celebrate,
                    musicPanel = { if (music) Box(Modifier.width(392.dp).height(160.dp).background(OrColors.Surface, OrShapes.Medium)) },
                )
            }
        }
        fun save(name: String) {
            val root = compose.activity.window.decorView
            val bmp = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
            root.draw(Canvas(bmp))
            File(dir, "$name.png").apply { parentFile?.mkdirs() }.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        compose.waitForIdle()
        save("just-ride-race")
        music = true
        compose.waitForIdle()
        save("just-ride-race-music")
        compose.mainClock.autoAdvance = false
        celebrate = true
        race = race(320.0, 298.0, 312.0, finished = true)
        listOf(1_900L, 700L, 3_600L, 9_000L).forEachIndexed { i, ms ->
            compose.mainClock.advanceTimeBy(ms)
            save("just-ride-record-$i")
        }
    }

    /** The music panel's size and look; the real one needs the running app and a music session. */
    @Composable
    private fun MusicStandIn() = Row(
        Modifier.width(392.dp).background(OrColors.Surface, OrShapes.Medium).padding(OrSpacing.md),
        horizontalArrangement = Arrangement.spacedBy(OrSpacing.md),
    ) {
        Box(Modifier.size(128.dp).background(Color(0xFF7A5CC8), OrShapes.Small))
        Column(Modifier.weight(1f).height(128.dp)) {
            Text("Song title", style = OrType.Title, color = OrColors.OnBackground)
            Text("Artist", style = OrType.Subtitle, color = OrColors.OnSurfaceMuted, modifier = Modifier.weight(1f))
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                listOf(OrIcons.SkipPrevious, OrIcons.Pause, OrIcons.SkipNext).forEach {
                    Box(Modifier.size(64.dp), Alignment.Center) { Icon(it, null, tint = OrColors.OnBackground, modifier = Modifier.size(40.dp)) }
                }
            }
        }
    }
}
