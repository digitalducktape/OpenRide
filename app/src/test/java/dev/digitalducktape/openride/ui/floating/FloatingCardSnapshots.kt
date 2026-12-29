package dev.digitalducktape.openride.ui.floating

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.digitalducktape.openride.core.ride.IntervalWorkout
import dev.digitalducktape.openride.core.ride.LiveAggregates
import dev.digitalducktape.openride.core.ride.RideGoal
import dev.digitalducktape.openride.core.ride.RideSessionState
import dev.digitalducktape.openride.core.sensor.BikeMetrics
import dev.digitalducktape.openride.core.sensor.ConnectionState
import dev.digitalducktape.openride.ui.ride.InRideUiState
import dev.digitalducktape.openride.ui.theme.OpenRideTheme
import java.io.File
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Writes PNGs of the card for design review; runs only with -Dopenride.snapshots=<dir>. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w1280dp-h672dp-land-hdpi")
class FloatingCardSnapshots {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val ride = InRideUiState(
        elapsedSec = 1268,
        sessionState = RideSessionState.Active,
        metrics = BikeMetrics(cadenceRpm = 84, resistancePercent = 38, powerWatts = 172, speedMph = 18.9),
        aggregates = LiveAggregates(avgCadence = 81, maxCadence = 97, avgPower = 158, maxPower = 241, avgResistance = 36, outputKj = 200.344),
        distanceMiles = 6.42,
        ftp = 200,
    )
    private val history = FloatingMetricsState(
        ride,
        List(60) { 150 + ((it * 37) % 40) - if (it > 40) 30 else 0 },
        List(60) { 80 + ((it * 13) % 9) },
    )

    /** Long values everywhere: over an hour, four-digit watts, 100 %, no FTP. */
    private val extreme = FloatingMetricsState(
        ride.copy(
            elapsedSec = 5025,
            metrics = BikeMetrics(cadenceRpm = 118, resistancePercent = 100, powerWatts = 1234, speedMph = 31.2),
            aggregates = LiveAggregates(avgCadence = 101, maxCadence = 131, avgPower = 612, maxPower = 1388, avgResistance = 88, outputKj = 3075.3),
            distanceMiles = 41.07,
            ftp = null,
        ),
        history.powerHistory.map { it * 6 },
        history.cadenceHistory,
    )
    private val paused = FloatingMetricsState(ride.copy(sessionState = RideSessionState.Paused), history.powerHistory, history.cadenceHistory)

    /** [history] with a strap, live at [bpm] or lost (`null`). Built whole: `copy` would keep the old zone. */
    private fun heartRate(bpm: Int?, maxHr: Int? = 185) = history.copy(
        ride = InRideUiState(
            elapsedSec = ride.elapsedSec,
            sessionState = ride.sessionState,
            metrics = ride.metrics,
            aggregates = ride.aggregates,
            distanceMiles = ride.distanceMiles,
            ftp = ride.ftp,
            maxHeartRateBpm = maxHr,
            heartRateBpm = bpm,
            heartRatePaired = true,
            heartRateConnectionState = if (bpm != null) ConnectionState.Connected else ConnectionState.Disconnected,
        ),
    )

    private data class Shot(
        val name: String,
        val state: FloatingMetricsState,
        val mode: FloatingMode,
        val scale: Float = 1f,
        val details: Boolean = false,
        val seeThrough: Boolean = false,
        val bright: Boolean = false,
    )

    @Test fun snapshots() {
        val dir = System.getProperty("openride.snapshots")
        assumeTrue(dir != null)
        val cases = buildList {
            add(Shot("row", history, FloatingMode.Compact))
            add(Shot("full", history, FloatingMode.Expanded))
            add(Shot("full-more-stats", history, FloatingMode.Expanded, details = true))
            val intervals = history.copy(ride = ride.copy(goal = RideGoal.Intervals(IntervalWorkout.FourByFour)))
            add(Shot("intervals-row", intervals, FloatingMode.Compact))
            add(Shot("intervals-full", intervals, FloatingMode.Expanded))
            add(Shot("bubble", history, FloatingMode.Bubble))
            add(Shot("bubble-paused", paused, FloatingMode.Bubble))
            add(Shot("bubble-extreme-small", extreme, FloatingMode.Bubble, scale = FloatingScale.MIN))
            add(Shot("row-extreme", extreme, FloatingMode.Compact))
            add(Shot("full-extreme-small", extreme, FloatingMode.Expanded, scale = FloatingScale.MIN, details = true))
            add(Shot("full-extreme-large", extreme, FloatingMode.Expanded, scale = FloatingScale.MAX))
            add(Shot("full-paused", paused, FloatingMode.Expanded))
            // Heart rate: no max heart rate (as before zones), a steady zone, near max, and a lost signal.
            listOf("none" to heartRate(138, maxHr = null), "z3" to heartRate(138), "z5" to heartRate(183), "lost" to heartRate(null)).forEach { (n, state) ->
                listOf(false, true).forEach { on ->
                    val look = if (on) "see-through" else "solid"
                    add(Shot("hr-row-$n-$look", state, FloatingMode.Compact, seeThrough = on))
                    add(Shot("hr-full-$n-$look", state, FloatingMode.Expanded, details = true, seeThrough = on))
                }
            }
            listOf(false, true).forEach { on ->
                val n = if (on) "see-through" else "solid"
                add(Shot("bright-full-$n", history, FloatingMode.Expanded, seeThrough = on, bright = true))
                add(Shot("bright-row-$n", history, FloatingMode.Compact, seeThrough = on, bright = true))
                add(Shot("bright-bubble-$n", history, FloatingMode.Bubble, seeThrough = on, bright = true))
                val peak = heartRate(185).let { it.copy(ride = it.ride.copy(ftp = 210, metrics = it.ride.metrics.copy(powerWatts = 420))) }
                add(Shot("bright-row-both-peak-$n", peak, FloatingMode.Compact, seeThrough = on, bright = true))
                val recovery = heartRate(95).let { it.copy(ride = it.ride.copy(ftp = 210, metrics = it.ride.metrics.copy(powerWatts = 85))) }
                add(Shot("bright-row-recovery-$n", recovery, FloatingMode.Compact, seeThrough = on, bright = true))
                add(Shot("bright-full-recovery-$n", recovery, FloatingMode.Expanded, seeThrough = on, bright = true))
                add(Shot("bright-full-both-peak-$n", peak, FloatingMode.Expanded, details = true, seeThrough = on, bright = true))
                for (ftp in listOf(null, 210)) {
                    for (maxHr in listOf(null, 185)) {
                        val state = heartRate(138, maxHr).let { it.copy(ride = it.ride.copy(ftp = ftp)) }
                        add(Shot("bright-row-ftp-$ftp-hr-$maxHr-$n", state, FloatingMode.Compact, seeThrough = on, bright = true))
                        add(Shot("bright-full-ftp-$ftp-hr-$maxHr-$n", state, FloatingMode.Expanded, details = true, seeThrough = on, bright = true))
                    }
                }
            }
        }
        var shot by mutableStateOf(cases.first())
        compose.setContent {
            OpenRideTheme {
                // "Bright" stands in for a sunny class video: white, a saturated colour and a dark band.
                val backdrop = if (shot.bright) Modifier.background(
                    Brush.linearGradient(listOf(Color.White, Color(0xFFFFD54F), Color(0xFF29B6F6), Color.White, Color(0xFF263238))),
                ) else Modifier.background(Color(0xFF3A4A5A))
                Box(Modifier.testTag("shot").then(backdrop).padding(24.dp)) {
                    // These are independent screenshots, so don't carry the sprint demotion
                    // hold from a peak shot into a recovery shot.
                    key(shot.name) {
                        FloatingMetricsCard(
                            shot.state, shot.mode, shot.scale, FloatingMetricId.DEFAULT_ROW,
                            FloatingMetricsActions({}, {}, {}, {}, {}, onOpenApp = {}, onClose = {}),
                            details = shot.details,
                            seeThrough = shot.seeThrough,
                        )
                    }
                }
            }
        }
        cases.forEach { c ->
            shot = c
            compose.waitForIdle()
            save(File(dir, "${c.name}.png"))
        }
        shot = cases[1]
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Card settings").performClick()
        compose.waitForIdle()
        save(File(dir, "full-settings.png"))
    }

    private fun save(file: File) {
        file.parentFile?.mkdirs()
        val bounds = compose.onNodeWithTag("shot").fetchSemanticsNode().boundsInRoot
        val root = compose.activity.window.decorView
        val full = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(android.graphics.Canvas(full))
        val bmp = Bitmap.createBitmap(
            full, bounds.left.toInt(), bounds.top.toInt(),
            bounds.width.toInt().coerceAtMost(full.width - bounds.left.toInt()),
            bounds.height.toInt().coerceAtMost(full.height - bounds.top.toInt()),
        )
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
