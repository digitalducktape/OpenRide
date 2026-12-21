package dev.digitalducktape.openride.ui.ride

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.digitalducktape.openride.core.ride.HeartRateZone
import dev.digitalducktape.openride.ui.designsystem.OrColors
import dev.digitalducktape.openride.ui.designsystem.OrHeartRateZoneColors
import dev.digitalducktape.openride.ui.designsystem.OrShapes
import dev.digitalducktape.openride.ui.designsystem.OrType
import dev.digitalducktape.openride.ui.designsystem.hrZoneColor
import kotlinx.coroutines.delay

/** Warm pale-hot highlight accent used for Z5 Peak / Max-HR overdrive sizzle sparks. */
internal val PeakHotAccent = Color(0xFFFFE29A)

/**
 * Compact 5-zone heart-rate spectrum gauge with a live white position marker:
 * - All five segments are painted in their zone colours at 32% alpha so the full effort scale
 *   stays calm and visible; the active zone pops to 100% alpha.
 * - When [bpm] and [maxHeartRateBpm] are provided, a crisp 3 dp white vertical marker (with a
 *   1 dp dark outline) slides continuously inside the active zone (Z1 starts visually at 35% max HR).
 * - In Zone 5 (90% to 100% of [maxHeartRateBpm]), segment 5 smoothly grows taller and warms up
 *   as HR approaches max; once pegged at or above 100%, it fires a short bounded burst of pulses
 *   and then settles into a steady hot overdrive state so the PowerVR GX6250 never runs an
 *   unbounded redraw loop (docs/MAIN_UI_REFRESH.md §0 rule 4).
 */
@Composable
fun HrZoneGauge(
    zone: HeartRateZone?,
    modifier: Modifier = Modifier,
    bpm: Int? = null,
    maxHeartRateBpm: Int? = null,
    segmentHeight: Dp = 6.dp,
    gap: Dp = 3.dp,
    inactiveColor: Color = OrColors.Outline,
) {
    val activeIndex = zone?.let { it.number - 1 }
    val rawPos = HeartRateZone.positionInGauge(bpm, maxHeartRateBpm)
    val pegged = HeartRateZone.isPeggedAtMax(bpm, maxHeartRateBpm)
    val hasLiveSignal = rawPos != null
    val animatedPos by animateFloatAsState(
        targetValue = rawPos ?: 0f,
        animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
        label = "hrZoneGaugePos",
    )

    val peggedPulse = remember { Animatable(0f) }
    LaunchedEffect(pegged) {
        if (!pegged) {
            peggedPulse.snapTo(0f)
            return@LaunchedEffect
        }
        repeat(PEGGED_BURST_PULSES) {
            peggedPulse.animateTo(1f, animationSpec = tween(durationMillis = 140, easing = FastOutSlowInEasing))
            peggedPulse.animateTo(0.35f, animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing))
            delay(90L)
        }
        // Settle at a steady hot highlight rather than looping indefinitely on PowerVR GX6250.
        peggedPulse.animateTo(0.65f, animationSpec = tween(durationMillis = 160, easing = FastOutSlowInEasing))
    }

    val description = when {
        pegged -> "Heart rate at maximum, zone 5 peak"
        zone != null -> "Heart rate zone ${zone.number}, ${zone.label}"
        else -> "No heart rate reading"
    }
    val canvasHeight = segmentHeight + 8.dp
    val showSparks = pegged && segmentHeight >= 6.dp

    Canvas(
        modifier = modifier
            .height(canvasHeight)
            .semantics { contentDescription = description },
    ) {
        val count = HeartRateZone.entries.size
        val gapPx = gap.toPx()
        val sparkReservePx = if (showSparks) 7.dp.toPx() else 0f
        val trackWidth = (size.width - sparkReservePx).coerceAtLeast(1f)
        val totalGap = gapPx * (count - 1)
        val segWidth = ((trackWidth - totalGap) / count).coerceAtLeast(1f)
        val baseBarHeight = segmentHeight.toPx()
        val cornerPx = 2.dp.toPx()
        val pulse = peggedPulse.value
        val z5Ramp = if (hasLiveSignal) ((animatedPos - 0.8f) / 0.2f).coerceIn(0f, 1f) else 0f
        val maxGrowPx = baseBarHeight * 0.65f

        for (i in 0 until count) {
            val left = i * (segWidth + gapPx)
            val isActiveSeg = i == activeIndex
            val isZ5Seg = i == count - 1
            val isPeggedSeg = pegged && isZ5Seg
            val segHeight = when {
                isPeggedSeg -> baseBarHeight + maxGrowPx + 1.5.dp.toPx() * pulse
                isZ5Seg && z5Ramp > 0f -> baseBarHeight + maxGrowPx * z5Ramp
                else -> baseBarHeight
            }
            val segTop = (size.height - segHeight) / 2f
            val baseColor = OrHeartRateZoneColors[i]
            val segColor = when {
                isPeggedSeg -> lerp(baseColor, PeakHotAccent, 0.38f * pulse)
                isZ5Seg && isActiveSeg && z5Ramp > 0f -> lerp(baseColor, PeakHotAccent, 0.14f * z5Ramp)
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
                    (2.dp.toPx() * z5Ramp) +
                    if (pegged) 1.5.dp.toPx() * pulse else 0f
                ).coerceAtMost(maxMarkerH)
            val rawX = segIdx * (segWidth + gapPx) + localFrac * segWidth
            val centerX = rawX.coerceIn(markerW / 2f + outlinePx, trackWidth - markerW / 2f - outlinePx)
            val markerTop = (size.height - markerH) / 2f

            // 1 dp dark casing so the white marker pops cleanly over bright yellow/green/red bars.
            drawRoundRect(
                color = OrColors.Background,
                topLeft = Offset(centerX - markerW / 2f - outlinePx, markerTop - outlinePx),
                size = Size(markerW + outlinePx * 2f, markerH + outlinePx * 2f),
                cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
            )
            drawRoundRect(
                color = if (pegged) lerp(Color.White, PeakHotAccent, 0.55f * pulse) else Color.White,
                topLeft = Offset(centerX - markerW / 2f, markerTop),
                size = Size(markerW, markerH),
                cornerRadius = CornerRadius(1.5.dp.toPx(), 1.5.dp.toPx()),
            )

            // Overdrive sizzle sparks contained cleanly inside the reserved right track edge.
            if (showSparks) {
                val originX = trackWidth + 1.dp.toPx()
                val centerY = size.height / 2f
                val kick = 1.2.dp.toPx() * pulse
                val strokePx = 1.8.dp.toPx()
                val peakRed = OrHeartRateZoneColors.last()
                val alpha = 0.65f + 0.35f * pulse
                drawLine(
                    color = peakRed.copy(alpha = alpha),
                    start = Offset(originX + kick * 0.3f, centerY - 2.dp.toPx()),
                    end = Offset(originX + 3.2.dp.toPx() + kick, centerY - 5.dp.toPx()),
                    strokeWidth = strokePx,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = PeakHotAccent.copy(alpha = alpha),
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

private const val PEGGED_BURST_PULSES = 6

/**
 * Compact neutral-text HR zone pill (`Z3` with a coloured swatch dot on a solid dark surface)
 * for tight slots or translucent/see-through overlays where coloured numerals would lose contrast
 * over video.
 */
@Composable
fun HrZonePill(
    zone: HeartRateZone,
    modifier: Modifier = Modifier,
    containerColor: Color = OrColors.SurfaceRaised,
) {
    Row(
        modifier = modifier
            .clip(OrShapes.Pill)
            .background(containerColor)
            .padding(horizontal = 8.dp, vertical = 2.dp)
            .semantics { contentDescription = "Zone ${zone.number} ${zone.label}" },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .background(hrZoneColor(zone), CircleShape),
        )
        Text(
            text = "Z${zone.number}",
            style = OrType.Badge.copy(fontWeight = FontWeight.Bold),
            color = OrColors.OnBackground,
            maxLines = 1,
        )
    }
}
