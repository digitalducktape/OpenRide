package dev.digitalducktape.openride.ui.floating

import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.roundToInt

/**
 * The floating metrics card inside OpenRide (#100): fills its parent (put it last in a [Box]
 * over a screen) and lets the rider drag the card anywhere within it. The system overlay
 * ([dev.digitalducktape.openride.overlay.RideOverlayService]) draws the same
 * [FloatingMetricsCard] over other apps; this is the same card for an OpenRide screen, for
 * example a class video, should one want it.
 *
 * Mode and size are remembered across recomposition and configuration changes; a host that
 * wants them kept between rides passes [initialMode] / [initialSize] and listens for changes.
 */
@Composable
fun FloatingMetricsPanel(
    state: FloatingMetricsState,
    onPauseResume: () -> Unit,
    onEnd: () -> Unit,
    modifier: Modifier = Modifier,
    initialMode: FloatingMode = FloatingMode.Compact,
    initialSize: FloatingSize = FloatingSize.Medium,
    onModeChange: (FloatingMode) -> Unit = {},
    onSizeChange: (FloatingSize) -> Unit = {},
    onClose: (() -> Unit)? = null,
) {
    var mode by rememberSaveable { mutableStateOf(initialMode) }
    var size by rememberSaveable { mutableStateOf(initialSize) }
    var x by rememberSaveable { mutableFloatStateOf(Float.NaN) }
    var y by rememberSaveable { mutableFloatStateOf(Float.NaN) }
    var cardSize by remember { mutableStateOf(IntSize.Zero) }
    val margin = with(LocalDensity.current) { EdgeMargin.toPx() }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val maxX = (constraints.maxWidth - cardSize.width).toFloat().coerceAtLeast(0f)
        val maxY = (constraints.maxHeight - cardSize.height).toFloat().coerceAtLeast(0f)
        // Starts top-right, clear of a screen's own top-left timer; stays on screen as it changes size.
        val left = (if (x.isNaN()) maxX - margin else x).coerceIn(0f, maxX)
        val top = (if (y.isNaN()) margin else y).coerceIn(0f, maxY)

        FloatingMetricsCard(
            state = state,
            mode = mode,
            size = size,
            actions = FloatingMetricsActions(
                onModeChange = { mode = it; onModeChange(it) },
                onSizeChange = { size = it; onSizeChange(it) },
                onPauseResume = onPauseResume,
                onEnd = onEnd,
                onClose = onClose,
            ),
            modifier = Modifier
                .offset { IntOffset(left.roundToInt(), top.roundToInt()) }
                .onSizeChanged { cardSize = it }
                .pointerInput(maxX, maxY) {
                    detectDragGestures { change, drag ->
                        change.consume()
                        // Read the state, not left/top: those are from the composition this
                        // gesture started in, and the card has moved since.
                        val fromX = if (x.isNaN()) maxX - margin else x
                        val fromY = if (y.isNaN()) margin else y
                        x = (fromX + drag.x).coerceIn(0f, maxX)
                        y = (fromY + drag.y).coerceIn(0f, maxY)
                    }
                },
        )
    }
}

private val EdgeMargin = androidx.compose.ui.unit.Dp(24f)
