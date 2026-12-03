package dev.digitalducktape.openride.ui.floating

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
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
import dev.digitalducktape.openride.core.ride.LiveAggregates
import dev.digitalducktape.openride.core.ride.RideSessionState
import dev.digitalducktape.openride.core.sensor.BikeMetrics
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
@Config(qualifiers = "w1280dp-h800dp-land-xhdpi")
class FloatingCardSnapshots {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val ride = InRideUiState(
        elapsedSec = 1268,
        sessionState = RideSessionState.Active,
        metrics = BikeMetrics(cadenceRpm = 84, resistancePercent = 38, powerWatts = 172, speedMph = 18.9),
        aggregates = LiveAggregates(avgCadence = 81, maxCadence = 97, avgPower = 158, maxPower = 241, avgResistance = 36),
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
            aggregates = LiveAggregates(avgCadence = 101, maxCadence = 131, avgPower = 612, maxPower = 1388, avgResistance = 88),
            distanceMiles = 41.07,
            ftp = null,
        ),
        history.powerHistory.map { it * 6 },
        history.cadenceHistory,
    )
    private val paused = FloatingMetricsState(ride.copy(sessionState = RideSessionState.Paused), history.powerHistory, history.cadenceHistory)

    private data class Shot(
        val name: String,
        val state: FloatingMetricsState,
        val mode: FloatingMode,
        val scale: Float = 1f,
        val details: Boolean = false,
        val background: FloatingBackground = FloatingBackground.Solid,
        val bright: Boolean = false,
    )

    @Test fun snapshots() {
        val dir = System.getProperty("openride.snapshots")
        assumeTrue(dir != null)
        val cases = buildList {
            add(Shot("row", history, FloatingMode.Compact))
            add(Shot("full", history, FloatingMode.Expanded))
            add(Shot("full-more-stats", history, FloatingMode.Expanded, details = true))
            add(Shot("bubble", history, FloatingMode.Bubble))
            add(Shot("bubble-paused", paused, FloatingMode.Bubble))
            add(Shot("bubble-extreme-small", extreme, FloatingMode.Bubble, scale = FloatingScale.MIN))
            add(Shot("row-extreme", extreme, FloatingMode.Compact))
            add(Shot("full-extreme-small", extreme, FloatingMode.Expanded, scale = FloatingScale.MIN, details = true))
            add(Shot("full-extreme-large", extreme, FloatingMode.Expanded, scale = FloatingScale.MAX))
            add(Shot("full-paused", paused, FloatingMode.Expanded))
            FloatingBackground.entries.forEach { bg ->
                val n = bg.name.lowercase()
                add(Shot("bright-full-$n", history, FloatingMode.Expanded, background = bg, bright = true))
                add(Shot("bright-row-$n", history, FloatingMode.Compact, background = bg, bright = true))
                add(Shot("bright-bubble-$n", history, FloatingMode.Bubble, background = bg, bright = true))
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
                    FloatingMetricsCard(
                        shot.state, shot.mode, shot.scale, FloatingMetricId.DEFAULT_ROW,
                        FloatingMetricsActions({}, {}, {}, {}, {}, onOpenApp = {}, onClose = {}),
                        details = shot.details,
                        background = shot.background,
                    )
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
