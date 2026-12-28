package dev.digitalducktape.openride.ui.ride

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.digitalducktape.openride.core.data.RideSample
import dev.digitalducktape.openride.core.ride.IntervalWorkout
import dev.digitalducktape.openride.core.ride.LiveAggregates
import dev.digitalducktape.openride.core.ride.RideGoal
import dev.digitalducktape.openride.core.ride.RideSessionState
import dev.digitalducktape.openride.core.sensor.BikeMetrics
import dev.digitalducktape.openride.core.sensor.ConnectionState
import dev.digitalducktape.openride.ui.designsystem.BikeWindow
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
        sensorsOffline: Boolean = false,
    ) = InRideUiState(
        elapsedSec = 615,
        sessionState = if (autoPaused) RideSessionState.Paused else RideSessionState.Active,
        autoPaused = autoPaused,
        sensorsOffline = sensorsOffline,
        metrics = BikeMetrics(cadenceRpm = if (autoPaused) 0 else 84, resistancePercent = 47, powerWatts = watts, speedMph = 19.2),
        aggregates = LiveAggregates(avgCadence = 81, maxCadence = 90, avgPower = 168, maxPower = maxOf(watts, 195), avgResistance = 44),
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
            "intervals-warmup" to ride().copy(goal = RideGoal.Intervals(IntervalWorkout.FourByFour), elapsedSec = 95),
            "intervals-hard" to ride().copy(goal = RideGoal.Intervals(IntervalWorkout.FourByFour), elapsedSec = 1_075),
            "intervals-recovery-no-ftp" to ride(ftp = null).copy(goal = RideGoal.Intervals(IntervalWorkout.FourByFour), elapsedSec = 1_300),
            "intervals-done" to ride().copy(goal = RideGoal.Intervals(IntervalWorkout.FourByFour), elapsedSec = 2_710),
            "just-ride-sensors-offline" to ride(sensorsOffline = true),
        )
        var state by mutableStateOf(cases.values.first())
        compose.setContent {
            OpenRideTheme {
                InRideContent(state, onPauseResume = {}, onEndRide = {}, modifier = Modifier.size(BikeWindow.Width, BikeWindow.Height))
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
}
