package dev.digitalducktape.openride.ui.ride

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.digitalducktape.openride.core.ride.PowerZone
import dev.digitalducktape.openride.ui.designsystem.OrColors
import dev.digitalducktape.openride.ui.designsystem.OrZoneColors
import kotlinx.coroutines.delay

private val PowerPeakHotAccent = Color(0xFFFFE29A)

/**
 * Compact 7-zone FTP power spectrum gauge with a live white position marker:
 * - Seven equal-width segments in [OrZoneColors] at 32% alpha; the active zone pops to 100%.
 * - A crisp 3 dp white vertical marker (1 dp dark outline) interpolates continuously across the
 *   active zone's exact %FTP boundaries (with Z7 mapped 150%..200% FTP).
 * - In Z7, segment 7 grows taller toward 200% FTP and fires a short bounded burst of pulses
 *   with flat-Canvas sparks before settling at a steady hot highlight so the PowerVR GX6250 never
 *   runs an unbounded redraw loop (docs/MAIN_UI_REFRESH.md §0 rule 4).
 */
@Composable
fun PowerZoneGauge(
    zone: PowerZone?,
    powerWatts: Int?,
    ftpWatts: Int?,
    modifier: Modifier = Modifier,
    segmentHeight: Dp = 6.dp,
    gap: Dp = 3.dp,
    inactiveColor: Color = OrColors.Outline,
) {
    val activeIndex = zone?.let { it.number - 1 }
    val rawPos = PowerZone.positionInGauge(powerWatts, ftpWatts)
    val pegged = PowerZone.isPeggedInZ7(powerWatts, ftpWatts)
    val hasLiveSignal = rawPos != null
    val animatedPos by animateFloatAsState(
        targetValue = rawPos ?: 0f,
        animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
        label = "powerZoneGaugePos",
    )

    val peggedPulse = remember { Animatable(0f) }
    LaunchedEffect(pegged) {
        if (!pegged) {
            peggedPulse.snapTo(0f)
            return@LaunchedEffect
        }
        repeat(POWER_PEGGED_BURST_PULSES) {
            peggedPulse.animateTo(1f, animationSpec = tween(durationMillis = 140, easing = FastOutSlowInEasing))
            peggedPulse.animateTo(0.35f, animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing))
            delay(90L)
        }
        peggedPulse.animateTo(0.65f, animationSpec = tween(durationMillis = 160, easing = FastOutSlowInEasing))
    }

    val description = when {
        pegged -> "Power zone 7 neuromuscular, pegged"
        zone != null -> "Power zone ${zone.number}, ${zone.label}"
        else -> "Power zones"
    }
    val canvasHeight = segmentHeight + 8.dp
    val showSparks = pegged && segmentHeight >= 6.dp

    Canvas(
        modifier = modifier
            .height(canvasHeight)
            .semantics { contentDescription = description },
    ) {
        val count = PowerZone.entries.size
        val gapPx = gap.toPx()
        val sparkReservePx = if (showSparks) 7.dp.toPx() else 0f
        val trackWidth = (size.width - sparkReservePx).coerceAtLeast(1f)
        val totalGap = gapPx * (count - 1)
        val segWidth = ((trackWidth - totalGap) / count).coerceAtLeast(1f)
        val baseBarHeight = segmentHeight.toPx()
        val cornerPx = 2.dp.toPx()
        val pulse = peggedPulse.value
        val z7Start = (count - 1).toFloat() / count.toFloat()
        val z7Ramp = if (hasLiveSignal) ((animatedPos - z7Start) / (1f - z7Start)).coerceIn(0f, 1f) else 0f
        val maxGrowPx = baseBarHeight * 0.65f

        for (i in 0 until count) {
            val left = i * (segWidth + gapPx)
            val isActiveSeg = i == activeIndex
            val isZ7Seg = i == count - 1
            val isPeggedSeg = pegged && isZ7Seg
            val segHeight = when {
                isPeggedSeg -> baseBarHeight + maxGrowPx + 1.5.dp.toPx() * pulse
                isZ7Seg && z7Ramp > 0f -> baseBarHeight + maxGrowPx * z7Ramp
                else -> baseBarHeight
            }
            val segTop = (size.height - segHeight) / 2f
            val baseColor = OrZoneColors[i]
            val segColor = when {
                isPeggedSeg -> lerp(baseColor, PowerPeakHotAccent, 0.38f * pulse)
                isZ7Seg && isActiveSeg && z7Ramp > 0f -> lerp(baseColor, PowerPeakHotAccent, 0.14f * z7Ramp)
                !hasLiveSignal && activeIndex == null -> inactiveColor
                isActiveSeg -> baseColor
                else -> baseColor.copy(alpha = 0.32f)
            }
            drawRoundRect(
                color = segColor,
                topLeft = Offset(left, segTop),
                size = Size(segWidth, segHeight),
                cornerRadius = CornerRadius(cornerPx, cornerPx),
            )
        }

        if (hasLiveSignal) {
            val scaled = (animatedPos * count).coerceIn(0f, count.toFloat())
            val segIdx = if (scaled >= count.toFloat()) count - 1 else scaled.toInt().coerceIn(0, count - 1)
            val localFrac = if (scaled >= count.toFloat()) 1f else (scaled - segIdx).coerceIn(0f, 1f)
            val outlinePx = 1.dp.toPx()
            val markerW = if (pegged) (3.5.dp + 0.8.dp * pulse).toPx() else 3.dp.toPx()
            val maxMarkerH = (size.height - outlinePx * 2f).coerceAtLeast(baseBarHeight)
            val markerH = (
                baseBarHeight + 4.dp.toPx() +
                    (2.dp.toPx() * z7Ramp) +
                    if (pegged) 1.5.dp.toPx() * pulse else 0f
                ).coerceAtMost(maxMarkerH)
            val rawX = segIdx * (segWidth + gapPx) + localFrac * segWidth
            val centerX = rawX.coerceIn(markerW / 2f + outlinePx, trackWidth - markerW / 2f - outlinePx)
            val markerTop = (size.height - markerH) / 2f

            drawRoundRect(
                color = OrColors.Background,
                topLeft = Offset(centerX - markerW / 2f - outlinePx, markerTop - outlinePx),
                size = Size(markerW + outlinePx * 2f, markerH + outlinePx * 2f),
                cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
            )
            drawRoundRect(
                color = if (pegged) lerp(Color.White, PowerPeakHotAccent, 0.55f * pulse) else Color.White,
                topLeft = Offset(centerX - markerW / 2f, markerTop),
                size = Size(markerW, markerH),
                cornerRadius = CornerRadius(1.5.dp.toPx(), 1.5.dp.toPx()),
            )

            if (showSparks) {
                val originX = trackWidth + 1.dp.toPx()
                val centerY = size.height / 2f
                val kick = 1.2.dp.toPx() * pulse
                val strokePx = 1.8.dp.toPx()
                val peakRed = OrZoneColors.last()
                val alpha = 0.65f + 0.35f * pulse
                drawLine(
                    color = peakRed.copy(alpha = alpha),
                    start = Offset(originX + kick * 0.3f, centerY - 2.dp.toPx()),
                    end = Offset(originX + 3.2.dp.toPx() + kick, centerY - 5.dp.toPx()),
                    strokeWidth = strokePx,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = PowerPeakHotAccent.copy(alpha = alpha),
                    start = Offset(originX + 0.4.dp.toPx() + kick * 0.4f, centerY),
                    end = Offset(originX + 4.8.dp.toPx() + kick, centerY),
                    strokeWidth = strokePx * 1.1f,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = peakRed.copy(alpha = alpha),
                    start = Offset(originX + kick * 0.3f, centerY + 2.dp.toPx()),
                    end = Offset(originX + 3.2.dp.toPx() + kick, centerY + 5.dp.toPx()),
                    strokeWidth = strokePx,
                    cap = StrokeCap.Round,
                )
            }
        }
    }
}

private const val POWER_PEGGED_BURST_PULSES = 6
