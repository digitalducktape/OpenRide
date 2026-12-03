package dev.digitalducktape.openride.ui.floating

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTransformGestures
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
 * One finger drags it; two fingers pinch it bigger or smaller. Mode, scale and the row's metrics
 * are remembered across recomposition and configuration changes; a host that wants them kept
 * between rides passes the initial values and listens for changes.
 */
@Composable
fun FloatingMetricsPanel(
    state: FloatingMetricsState,
    onPauseResume: () -> Unit,
    onEnd: () -> Unit,
    modifier: Modifier = Modifier,
    initialMode: FloatingMode = FloatingMode.Compact,
    initialScale: Float = FloatingScale.DEFAULT,
    initialRow: List<FloatingMetricId> = FloatingMetricId.DEFAULT_ROW,
    onModeChange: (FloatingMode) -> Unit = {},
    onScaleChange: (Float) -> Unit = {},
    onRowChange: (List<FloatingMetricId>) -> Unit = {},
    onClose: (() -> Unit)? = null,
) {
    var mode by rememberSaveable { mutableStateOf(initialMode) }
    var scale by rememberSaveable { mutableFloatStateOf(FloatingScale.clamp(initialScale)) }
    var rowText by rememberSaveable { mutableStateOf(FloatingMetricId.encode(initialRow)) }
    var details by rememberSaveable { mutableStateOf(false) }
    var background by rememberSaveable { mutableStateOf(FloatingBackground.Solid) }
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
            scale = scale,
            row = FloatingMetricId.decode(rowText),
            details = details,
            background = background,
            actions = FloatingMetricsActions(
                onModeChange = { mode = it; onModeChange(it) },
                onScaleChange = { scale = it; onScaleChange(it) },
                onRowChange = { rowText = FloatingMetricId.encode(it); onRowChange(it) },
                onPauseResume = onPauseResume,
                onEnd = onEnd,
                onClose = onClose,
                onDetailsChange = { details = it },
                onBackgroundChange = { background = it },
            ),
            modifier = Modifier
                .offset { IntOffset(left.roundToInt(), top.roundToInt()) }
                .onSizeChanged { cardSize = it }
                .pointerInput(maxX, maxY) {
                    detectTransformGestures(
                        onGesture = { _, pan, zoom, _ ->
                            // Read the state, not left/top: those are from the composition this
                            // gesture started in, and the card has moved since.
                            val fromX = if (x.isNaN()) maxX - margin else x
                            val fromY = if (y.isNaN()) margin else y
                            x = (fromX + pan.x).coerceIn(0f, maxX)
                            y = (fromY + pan.y).coerceIn(0f, maxY)
                            if (zoom != 1f) scale = FloatingScale.clamp(scale * zoom)
                        },
                    )
                }
                .pointerInput(Unit) {
                    // A pinch's last scale is the one kept.
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        do {
                            val event = awaitPointerEvent()
                        } while (event.changes.any { it.pressed })
                        onScaleChange(scale)
                    }
                },
        )
    }
}

private val EdgeMargin = androidx.compose.ui.unit.Dp(24f)
