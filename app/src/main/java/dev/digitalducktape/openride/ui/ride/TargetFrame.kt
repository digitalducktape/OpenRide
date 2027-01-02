package dev.digitalducktape.openride.ui.ride

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.digitalducktape.openride.ui.designsystem.OrColors
import dev.digitalducktape.openride.ui.designsystem.OrSpacing
import dev.digitalducktape.openride.ui.designsystem.OrType
import dev.digitalducktape.openride.ui.designsystem.component.OrEyebrow
import kotlin.math.roundToInt

/** Where the rider sits relative to an active target band (e.g. cadence 90–105 rpm). */
enum class TargetBand { InRange, Below, Above }

/**
 * Pure, JVM-testable smoothing + asymmetric hysteresis gate for [TargetFrame] so crossing a
 * boundary (e.g. 89 <-> 90 rpm) never strobes the glowing frame on the Bike+ screen:
 * - Judges a 3-second EMA rather than single-tick noise.
 * - Enters [TargetBand.InRange] after [ENTER_DWELL_MS] (1.0 s) inside `[lo, hi]`.
 * - Exits [TargetBand.InRange] only after [EXIT_DWELL_MS] (1.5 s) beyond `[lo - EXIT_PAD, hi + EXIT_PAD]`.
 */
internal class TargetRangeGate(
    private val exitPad: Int = DEFAULT_EXIT_PAD,
    private val enterDwellMs: Long = ENTER_DWELL_MS,
    private val exitDwellMs: Long = EXIT_DWELL_MS,
) {
    private var ema: Double? = null
    private var lastRange: IntRange? = null
    private var state: TargetBand? = null
    private var pendingSinceMs: Long? = null

    fun reset() {
        ema = null
        lastRange = null
        state = null
        pendingSinceMs = null
    }

    fun update(value: Int, target: IntRange, nowMs: Long): TargetBand {
        if (lastRange != target) {
            lastRange = target
            ema = value.toDouble()
            pendingSinceMs = null
            val initial = bandFor(value.toDouble(), target, pad = 0)
            state = initial
            return initial
        }
        val prevEma = ema ?: value.toDouble()
        val nextEma = prevEma * (1.0 - EMA_ALPHA) + value.toDouble() * EMA_ALPHA
        ema = nextEma

        val current = state ?: bandFor(nextEma, target, pad = 0).also { state = it }
        if (current == TargetBand.InRange) {
            val outsideBand = bandFor(nextEma, target, pad = exitPad)
            if (outsideBand == TargetBand.InRange) {
                pendingSinceMs = null
            } else {
                val since = pendingSinceMs ?: nowMs.also { pendingSinceMs = it }
                if (nowMs - since >= exitDwellMs) {
                    state = outsideBand
                    pendingSinceMs = null
                }
            }
        } else {
            val strictBand = bandFor(nextEma, target, pad = 0)
            if (strictBand == TargetBand.InRange) {
                val since = pendingSinceMs ?: nowMs.also { pendingSinceMs = it }
                if (nowMs - since >= enterDwellMs) {
                    state = TargetBand.InRange
                    pendingSinceMs = null
                }
            } else {
                // Immediately track Below <-> Above without extra dwell, clearing any enter timer.
                state = strictBand
                pendingSinceMs = null
            }
        }
        return checkNotNull(state)
    }

    private fun bandFor(v: Double, target: IntRange, pad: Int): TargetBand {
        val rounded = v.roundToInt()
        return when {
            rounded < target.first - pad -> TargetBand.Below
            rounded > target.last + pad -> TargetBand.Above
            else -> TargetBand.InRange
        }
    }

    companion object {
        /** ~3 s time constant at 1 Hz updates (alpha ≈ 0.45). */
        private const val EMA_ALPHA = 0.45
        const val DEFAULT_EXIT_PAD = 2
        const val ENTER_DWELL_MS = 1_000L
        const val EXIT_DWELL_MS = 1_500L
    }
}

private val TargetFrameShape = RoundedCornerShape(16.dp)

/**
 * Reusable metric tile that wraps a live metric in a glowing target frame when [target] is active:
 * - **In range:** 3 dp green border + 14% green fill around the metric box; number stays crisp white.
 * - **Out of range:** 1.5 dp amber border (60% alpha) + subtle directional arrow (`↑` / `↓`).
 * - **Gentle mode** (`gentle = true`, used during cooldown): never nags amber/`↑` when spinning
 *   below target, and grants an 8-second grace period after entering a step before nudging `↓` if
 *   still spinning too fast.
 * - **No target:** clean borderless metric layout.
 */
@Composable
internal fun TargetFrameMetric(
    label: String,
    value: Int,
    target: IntRange?,
    targetCaption: String?,
    modifier: Modifier = Modifier,
    inRangeCaption: String? = targetCaption,
    style: TextStyle = OrType.MetricPrimary,
    numberHeight: Dp = 120.dp,
    clockTickKey: Int = 0,
    gentle: Boolean = false,
    stepElapsedSec: Int = Int.MAX_VALUE,
) {
    val gate = remember { TargetRangeGate() }
    var band by remember(target) {
        mutableStateOf(
            if (target == null) {
                null
            } else {
                // Immediate initial visual band for first-frame/snapshot parity; gate updates on 1 Hz ticks.
                when {
                    value < target.first -> TargetBand.Below
                    value > target.last -> TargetBand.Above
                    else -> TargetBand.InRange
                }
            },
        )
    }

    LaunchedEffect(target) {
        gate.reset()
        if (target == null) band = null
    }

    LaunchedEffect(target, clockTickKey) {
        if (target != null) {
            band = gate.update(value, target, nowMs = clockTickKey * 1_000L)
        }
    }

    val effectiveBand = when {
        band == null -> null
        gentle && band == TargetBand.Below -> null
        gentle && band == TargetBand.Above && stepElapsedSec < GENTLE_GRACE_SEC -> null
        else -> band
    }

    val targetBorderColor = when (effectiveBand) {
        TargetBand.InRange -> OrColors.Success
        TargetBand.Below, TargetBand.Above -> OrColors.Warning.copy(alpha = 0.60f)
        null -> if (target != null && gentle) OrColors.Outline.copy(alpha = 0.45f) else Color.Transparent
    }
    val targetFillColor = when (effectiveBand) {
        TargetBand.InRange -> OrColors.Success.copy(alpha = 0.14f)
        TargetBand.Below, TargetBand.Above -> OrColors.Warning.copy(alpha = 0.05f)
        null -> Color.Transparent
    }
    val borderColor by animateColorAsState(
        targetValue = targetBorderColor,
        animationSpec = tween(durationMillis = 300),
        label = "target-frame-border",
    )
    val fillColor by animateColorAsState(
        targetValue = targetFillColor,
        animationSpec = tween(durationMillis = 300),
        label = "target-frame-fill",
    )
    val borderWidth = if (effectiveBand == TargetBand.InRange) 3.dp else 1.5.dp

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .widthIn(min = 196.dp)
                .clip(TargetFrameShape)
                .then(
                    if (target != null) {
                        Modifier
                            .background(fillColor)
                            .border(borderWidth, borderColor, TargetFrameShape)
                            .padding(horizontal = OrSpacing.lg, vertical = OrSpacing.sm)
                    } else {
                        Modifier
                    },
                ),
        ) {
            OrEyebrow(label)
            Box(modifier = Modifier.height(numberHeight), contentAlignment = Alignment.Center) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(OrSpacing.xs),
                ) {
                    Box(modifier = Modifier.widthIn(min = 24.dp), contentAlignment = Alignment.Center) {
                        if (effectiveBand == TargetBand.Below) {
                            Text(
                                text = "↑",
                                color = OrColors.Warning,
                                fontSize = 28.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                            )
                        }
                    }
                    Text(
                        text = value.toString(),
                        style = style,
                        color = OrColors.OnBackground,
                        maxLines = 1,
                    )
                    Box(modifier = Modifier.widthIn(min = 24.dp), contentAlignment = Alignment.Center) {
                        if (effectiveBand == TargetBand.Above) {
                            Text(
                                text = "↓",
                                color = OrColors.Warning,
                                fontSize = 28.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
        val caption = if (effectiveBand == TargetBand.InRange) inRangeCaption else targetCaption
        if (target != null && !caption.isNullOrBlank()) {
            Text(
                text = caption,
                style = OrType.Body,
                color = if (effectiveBand == TargetBand.InRange) OrColors.Success else OrColors.OnSurfaceMuted,
                modifier = Modifier.padding(top = OrSpacing.xs),
            )
        }
    }
}

private const val GENTLE_GRACE_SEC = 8
