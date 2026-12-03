package dev.digitalducktape.openride.ui.floating

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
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

    @Test fun snapshots() {
        val dir = System.getProperty("openride.snapshots")
        assumeTrue(dir != null)
        val cases = listOf(
            Triple("row", FloatingMode.Compact, false),
            Triple("full", FloatingMode.Expanded, false),
            Triple("full-more-stats", FloatingMode.Expanded, true),
            Triple("bubble", FloatingMode.Bubble, false),
        )
        var case by mutableStateOf(cases.first())
        compose.setContent {
            OpenRideTheme {
                Box(Modifier.testTag("shot").background(Color(0xFF3A4A5A)).padding(24.dp)) {
                    FloatingMetricsCard(
                        history, case.second, 1f, FloatingMetricId.DEFAULT_ROW,
                        FloatingMetricsActions({}, {}, {}, {}, {}, onOpenApp = {}, onClose = {}),
                        details = case.third,
                    )
                }
            }
        }
        cases.forEach { c ->
            case = c
            compose.waitForIdle()
            save(File(dir, "${c.first}.png"))
        }
        case = cases[1]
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
