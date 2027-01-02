package dev.digitalducktape.openride.ui.ride

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import dev.digitalducktape.openride.core.ride.HeartRateZone
import dev.digitalducktape.openride.ui.designsystem.OrColors
import dev.digitalducktape.openride.ui.designsystem.OrHeartRateZoneColors
import kotlin.math.PI
import kotlin.math.sin
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

/** Warm pale-gold accent used for high-intensity meniscus and redline highlights. */
internal val PeakHotAccent = Color(0xFFFFE29A)

private val ThermoGlassShell = Color(0xFFD8E2EE)
private val ThermoGlassInterior = Color(0xFF222831)
private val ThermoTickColor = Color(0xDCA7B0BC)
private val ThermoRedlineBody = Color(0xFFF2442B)
private val ThermoHotBody = Color(0xFFEE472D)
private val ThermoHotMercury = Color(0xFFFF4A2E)
private val ThermoWarmMeniscus = Color(0xFFFF9E7A)
private val ThermoHeatShimmer = Color(0xE1FF9A66)

private const val HR_DEMOTE_HOLD_MS = 2_000L
private const val HR_HYSTERESIS_BPM = 3
private const val HR_SHIMMER_FRAME_MS = 100L

/**
 * Three-tier Zone 5 heart-rate thermometer escalation inside 90%..100%+ of max HR:
 * - [Normal]: below 90% max HR (standard crisp white vertical marker).
 * - [Warm]: 90%..<95% max HR -- glass thermometer column emerges upward with red mercury halfway.
 * - [Hot]: 95%..<98% max HR -- thermometer rises taller with mercury near the top.
 * - [Redline]: >=98% max HR (and beyond 100%) -- brimming red-hot mercury + subtle heat shimmer.
 */
internal enum class HrThermometerStage {
    Normal,
    Warm,
    Hot,
    Redline,
    ;

    companion object {
        /** Raw promotion stage using exact integer percentage math (`bpm * 100 >= max * pct`). */
        fun rawStage(bpm: Int?, maxHeartRateBpm: Int?): HrThermometerStage {
            if (bpm == null || bpm <= 0 || maxHeartRateBpm == null || maxHeartRateBpm <= 0) return Normal
            val scaled = bpm.toLong() * 100L
            val max = maxHeartRateBpm.toLong()
            return when {
                scaled >= max * 98L -> Redline
                scaled >= max * 95L -> Hot
                scaled >= max * 90L -> Warm
                else -> Normal
            }
        }

        /**
         * Target stage after applying a [HR_HYSTERESIS_BPM]-bpm demotion buffer so 1-2 bpm sensor
         * wobble near a boundary never flickers the thermometer state.
         */
        fun bufferedStage(
            current: HrThermometerStage,
            bpm: Int?,
            maxHeartRateBpm: Int?,
        ): HrThermometerStage {
            if (bpm == null || bpm <= 0 || maxHeartRateBpm == null || maxHeartRateBpm <= 0) return Normal
            val raw = rawStage(bpm, maxHeartRateBpm)
            if (raw.ordinal >= current.ordinal) return raw
            val redlineHold = ceilBpm(maxHeartRateBpm, 98L) - HR_HYSTERESIS_BPM
            val hotHold = ceilBpm(maxHeartRateBpm, 95L) - HR_HYSTERESIS_BPM
            val warmHold = ceilBpm(maxHeartRateBpm, 90L) - HR_HYSTERESIS_BPM
            return when (current) {
                Normal -> Normal
                Warm -> if (bpm >= warmHold) Warm else Normal
                Hot -> when {
                    bpm >= hotHold -> Hot
                    bpm >= warmHold -> Warm
                    else -> Normal
                }
                Redline -> when {
                    bpm >= redlineHold -> Redline
                    bpm >= hotHold -> Hot
                    bpm >= warmHold -> Warm
                    else -> Normal
                }
            }
        }

        private fun ceilBpm(maxHeartRateBpm: Int, percent: Long): Int =
            ((maxHeartRateBpm.toLong() * percent + 99L) / 100L).toInt()
    }
}

/**
 * Compact 5-zone heart-rate spectrum gauge with a live white position marker that evolves into a
 * rising glass thermometer inside Zone 5:
 * - All five segments sit bottom-anchored on a fixed baseline at full track width (zero horizontal
 *   layout jump when entering Z5 or hitting max HR).
 * - In Z5 (90%..100%+ of [maxHeartRateBpm]), segment 5 grows upward and the white marker becomes a
 *   vertical thermometer (`Warm` at 90%, `Hot` at 95%, brimming `Redline` + subtle heat shimmer at
 *   >=98% and above 100%).
 * - Compact slots (`segmentHeight < 6.dp`) gracefully fall back to the
 *   bottom-anchored raised Z5 bar with a crimson-tipped marker. [headroom] reserves space for the
 *   thermometer above the rail in tight layouts.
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
    animate: Boolean = true,
    headroom: Dp = 0.dp,
    trackBackground: Color = Color.Transparent,
    inactiveSegmentAlpha: Float = 0.35f,
    cumulativeFill: Boolean = true,
    showBoundaryBpm: Boolean = false,
    showThermometer: Boolean = true,
) {
    val activeIndex = zone?.let { it.number - 1 }
    val rawPos = HeartRateZone.positionInGauge(bpm, maxHeartRateBpm)
    val hasLiveSignal = rawPos != null
    val animatedPos by animateFloatAsState(
        targetValue = rawPos ?: 0f,
        animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
        label = "hrZoneGaugePos",
    )
    val boundaryMaxHr = maxHeartRateBpm?.takeIf { showBoundaryBpm && it > 0 }
    val hasBoundaryLabels = boundaryMaxHr != null

    val effectiveStage = rememberHrThermometerStage(bpm = bpm, maxHeartRateBpm = maxHeartRateBpm)

    val thermometerActive = showThermometer && segmentHeight >= 6.dp && effectiveStage != HrThermometerStage.Normal
    val shouldShimmer = animate && thermometerActive && effectiveStage == HrThermometerStage.Redline
    val shimmerPhaseState = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(shouldShimmer) {
        if (!shouldShimmer) {
            shimmerPhaseState.floatValue = 0f
            return@LaunchedEffect
        }
        var tick = 0
        while (isActive) {
            delay(HR_SHIMMER_FRAME_MS)
            tick = (tick + 1) % 24
            shimmerPhaseState.floatValue = tick / 24f
        }
    }

    val shimmerPath = remember { Path() }
    val tickPaint = remember {
        Paint().apply {
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
            isAntiAlias = true
        }
    }
    val description = when {
        thermometerActive && effectiveStage == HrThermometerStage.Redline -> "Heart rate at redline, zone 5 peak"
        zone != null -> "Heart rate zone ${zone.number}, ${zone.label}"
        else -> "No heart rate reading"
    }
    val labelSpace = if (hasBoundaryLabels) 15.dp else 0.dp
    val topMargin = if (hasBoundaryLabels) 4.dp else 8.dp
    val canvasHeight = segmentHeight + topMargin + headroom + labelSpace

    Canvas(
        modifier = modifier
            .height(canvasHeight)
            .zIndex(if (thermometerActive) 1f else 0f)
            .semantics { contentDescription = description },
    ) {
        val count = HeartRateZone.entries.size
        val gapPx = gap.toPx()
        val trackWidth = size.width.coerceAtLeast(1f)
        val backed = trackBackground.alpha > 0f
        val trackInset = if (backed) ZoneGaugeTrackPadding.toPx() else 0f
        val totalGap = gapPx * (count - 1)
        val segWidth = ((trackWidth - 2 * trackInset - totalGap) / count).coerceAtLeast(1f)
        val baseBarHeight = segmentHeight.toPx()
        val bottomLabelPx = labelSpace.toPx()
        val baselineY = size.height - bottomLabelPx - if (backed) trackInset else 2.dp.toPx()
        val cornerPx = 2.dp.toPx()
        val z5Ramp = if (hasLiveSignal) ((animatedPos - 0.8f) / 0.2f).coerceIn(0f, 1f) else 0f

        val z5Height = if (!showThermometer) {
            baseBarHeight
        } else {
            when (effectiveStage) {
                HrThermometerStage.Normal -> if (z5Ramp > 0f) baseBarHeight + 1.5.dp.toPx() * z5Ramp else baseBarHeight
                HrThermometerStage.Warm -> baseBarHeight + (1.5.dp + 1.0.dp * z5Ramp).toPx()
                HrThermometerStage.Hot -> baseBarHeight + 3.0.dp.toPx()
                HrThermometerStage.Redline -> baseBarHeight + 4.5.dp.toPx()
            }
        }

        if (backed) {
            drawZoneGaugeTrack(
                color = trackBackground,
                trackWidth = trackWidth,
                baselineY = baselineY,
                segmentHeight = baseBarHeight,
                lastSegmentHeight = z5Height,
                lastSegmentLeft = trackInset + (count - 1) * (segWidth + gapPx),
            )
        }

        val scaled = if (hasLiveSignal) (animatedPos * count).coerceIn(0f, count.toFloat()) else -1f
        val liveSegIdx = if (hasLiveSignal) {
            if (scaled >= count.toFloat()) count - 1 else scaled.toInt().coerceIn(0, count - 1)
        } else {
            activeIndex ?: -1
        }
        val liveLocalFrac = if (hasLiveSignal) {
            if (scaled >= count.toFloat()) 1f else (scaled - liveSegIdx).coerceIn(0f, 1f)
        } else {
            1f
        }

        val litUpTo = if (hasLiveSignal) liveSegIdx else (activeIndex ?: -1)

        for (i in 0 until count) {
            val left = trackInset + i * (segWidth + gapPx)
            val isActiveSeg = if (hasLiveSignal && cumulativeFill) i == liveSegIdx else i == activeIndex
            val isPassedSeg = cumulativeFill && litUpTo >= 0 && i < litUpTo
            val isZ5Seg = i == count - 1
            val segHeight = if (isZ5Seg && (effectiveStage != HrThermometerStage.Normal || z5Ramp > 0f)) {
                z5Height
            } else {
                baseBarHeight
            }
            val segTop = baselineY - segHeight
            val baseColor = OrHeartRateZoneColors[i]
            val litColor = when {
                isZ5Seg && effectiveStage == HrThermometerStage.Redline -> ThermoRedlineBody
                isZ5Seg && effectiveStage == HrThermometerStage.Hot -> ThermoHotBody
                else -> baseColor
            }
            val dimColor = if (!hasLiveSignal && activeIndex == null) {
                inactiveColor
            } else {
                baseColor.copy(alpha = inactiveSegmentAlpha)
            }

            if (cumulativeFill && hasLiveSignal && i == liveSegIdx && liveLocalFrac < 0.99f) {
                drawRoundRect(
                    color = dimColor,
                    topLeft = Offset(left, segTop),
                    size = Size(segWidth, segHeight),
                    cornerRadius = CornerRadius(cornerPx, cornerPx),
                )
                val fillW = (segWidth * liveLocalFrac).coerceAtLeast(cornerPx)
                drawRoundRect(
                    color = litColor,
                    topLeft = Offset(left, segTop),
                    size = Size(fillW, segHeight),
                    cornerRadius = CornerRadius(cornerPx, cornerPx),
                )
            } else {
                val segColor = when {
                    !hasLiveSignal && activeIndex == null -> inactiveColor
                    isActiveSeg || isPassedSeg || (isZ5Seg && effectiveStage != HrThermometerStage.Normal) -> litColor
                    else -> dimColor
                }
                drawRoundRect(
                    color = segColor,
                    topLeft = Offset(left, segTop),
                    size = Size(segWidth, segHeight),
                    cornerRadius = CornerRadius(cornerPx, cornerPx),
                )
            }
        }

        // Exact whole-BPM thresholds centered directly on the 4 boundary lines (Z1|Z2 .. Z4|Z5).
        if (boundaryMaxHr != null) {
            tickPaint.textSize = 12.sp.toPx()
            tickPaint.color = Color.White.copy(alpha = 0.75f).toArgb()
            val fm = tickPaint.fontMetrics
            val textBaseline = baselineY + 3.dp.toPx() - fm.ascent
            val tickTop = baselineY - baseBarHeight - 1.dp.toPx()
            val tickBottom = baselineY + 2.dp.toPx()
            for (boundary in 1 until count) {
                val boundaryX = trackInset + boundary * segWidth + (boundary - 0.5f) * gapPx
                drawLine(
                    color = Color.White.copy(alpha = 0.28f),
                    start = Offset(boundaryX, tickTop),
                    end = Offset(boundaryX, tickBottom),
                    strokeWidth = 1.dp.toPx(),
                )
                drawContext.canvas.nativeCanvas.drawText(
                    HeartRateZone.entries[boundary].minBpm(boundaryMaxHr).toString(),
                    boundaryX,
                    textBaseline,
                    tickPaint,
                )
            }
        }

        if (hasLiveSignal) {
            val segIdx = liveSegIdx
            val localFrac = liveLocalFrac
            val outlinePx = 1.dp.toPx()
            val markerW = 3.dp.toPx()
            val rawX = trackInset + segIdx * (segWidth + gapPx) + localFrac * segWidth
            val peakInset = minOf(4.dp.toPx(), segWidth / 2f)
            val rightInset = if (thermometerActive) peakInset else markerW / 2f + outlinePx
            val minX = trackInset + if (thermometerActive) {
                (count - 1) * (segWidth + gapPx) + peakInset
            } else {
                rightInset
            }
            val maxX = (trackWidth - trackInset - rightInset).coerceAtLeast(minX)
            val centerX = rawX.coerceIn(minX, maxX)

            if (thermometerActive) {
                drawRisingThermometer(
                    cx = centerX,
                    baselineY = baselineY,
                    barHeight = z5Height,
                    stage = effectiveStage,
                    z5Ramp = z5Ramp,
                    shimmerPhase = shimmerPhaseState.floatValue,
                    shimmerPath = shimmerPath,
                )
            } else {
                val activeBarHeight = if (segIdx == count - 1 && effectiveStage != HrThermometerStage.Normal) {
                    z5Height
                } else {
                    baseBarHeight
                }
                val markerTop = baselineY - activeBarHeight - 2.dp.toPx()
                val markerBottom = baselineY + 1.5.dp.toPx()
                val markerH = (markerBottom - markerTop).coerceAtLeast(baseBarHeight)
                drawRoundRect(
                    color = OrColors.Background,
                    topLeft = Offset(centerX - markerW / 2f - outlinePx, markerTop - outlinePx),
                    size = Size(markerW + outlinePx * 2f, markerH + outlinePx * 2f),
                    cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
                )
                drawRoundRect(
                    color = Color.White,
                    topLeft = Offset(centerX - markerW / 2f, markerTop),
                    size = Size(markerW, markerH),
                    cornerRadius = CornerRadius(1.5.dp.toPx(), 1.5.dp.toPx()),
                )
                if (effectiveStage != HrThermometerStage.Normal) {
                    val tipColor = if (effectiveStage == HrThermometerStage.Redline) PeakHotAccent else ThermoHotMercury
                    drawRoundRect(
                        color = tipColor,
                        topLeft = Offset(centerX - markerW / 2f, markerTop),
                        size = Size(markerW, (markerH * 0.42f).coerceAtLeast(2.dp.toPx())),
                        cornerRadius = CornerRadius(1.5.dp.toPx(), 1.5.dp.toPx()),
                    )
                }
            }
        }
    }
}

@Composable
internal fun rememberHrThermometerStage(
    bpm: Int?,
    maxHeartRateBpm: Int?,
    demoteHoldMs: Long = HR_DEMOTE_HOLD_MS,
): HrThermometerStage {
    val hasLiveSignal = bpm != null && bpm > 0 && maxHeartRateBpm != null && maxHeartRateBpm > 0
    val rawStage = HrThermometerStage.rawStage(bpm, maxHeartRateBpm)
    var heldStage by remember { mutableStateOf(rawStage) }
    val effectiveStage = when {
        !hasLiveSignal -> HrThermometerStage.Normal
        rawStage.ordinal > heldStage.ordinal -> rawStage
        else -> heldStage
    }
    val bufferedTarget = HrThermometerStage.bufferedStage(effectiveStage, bpm, maxHeartRateBpm)
    val latestTarget by rememberUpdatedState(bufferedTarget)
    val demotionPending = hasLiveSignal && bufferedTarget.ordinal < effectiveStage.ordinal

    LaunchedEffect(effectiveStage, demotionPending, hasLiveSignal) {
        if (!hasLiveSignal) {
            heldStage = HrThermometerStage.Normal
            return@LaunchedEffect
        }
        if (effectiveStage != heldStage) {
            heldStage = effectiveStage
        }
        if (demotionPending) {
            delay(demoteHoldMs)
            heldStage = latestTarget
        }
    }
    return effectiveStage
}

private fun DrawScope.drawRisingThermometer(
    cx: Float,
    baselineY: Float,
    barHeight: Float,
    stage: HrThermometerStage,
    z5Ramp: Float,
    shimmerPhase: Float,
    shimmerPath: Path,
) {
    val outlinePx = 1.dp.toPx()
    val tubeW = 5.2.dp.toPx()
    val innerW = 2.8.dp.toPx()
    val bulbR = 3.6.dp.toPx()
    val bulbCy = baselineY - 2.2.dp.toPx()

    val tubeRiseDp = when (stage) {
        HrThermometerStage.Warm -> 9.5f + 3.0f * z5Ramp
        HrThermometerStage.Hot -> 14.5f
        HrThermometerStage.Redline -> 17.0f
        HrThermometerStage.Normal -> 0f
    }
    val tubeTop = baselineY - barHeight - tubeRiseDp.dp.toPx()

    // Soft thermal halo around top of brimming redline thermometer (flat alpha circle, zero blur).
    if (stage == HrThermometerStage.Redline) {
        val pulseAlpha = 0.15f + 0.05f * sin(shimmerPhase * 2.0 * PI).toFloat()
        drawCircle(
            color = ThermoRedlineBody.copy(alpha = pulseAlpha),
            radius = 9.5.dp.toPx(),
            center = Offset(cx, tubeTop + 2.dp.toPx()),
        )
    }

    // Dark casing so the glass thermometer silhouette pops cleanly over both the red bar and dark HUD.
    drawRoundRect(
        color = OrColors.Background,
        topLeft = Offset(cx - tubeW / 2f - outlinePx, tubeTop - outlinePx),
        size = Size(tubeW + outlinePx * 2f, (bulbCy - tubeTop) + outlinePx * 2f),
        cornerRadius = CornerRadius(tubeW / 2f + outlinePx, tubeW / 2f + outlinePx),
    )
    drawCircle(
        color = OrColors.Background,
        radius = bulbR + outlinePx,
        center = Offset(cx, bulbCy),
    )

    // Off-white glass shell + dark hollow inner channel.
    drawRoundRect(
        color = ThermoGlassShell,
        topLeft = Offset(cx - tubeW / 2f, tubeTop),
        size = Size(tubeW, bulbCy - tubeTop),
        cornerRadius = CornerRadius(tubeW / 2f, tubeW / 2f),
    )
    val innerTop = tubeTop + 1.2.dp.toPx()
    drawRoundRect(
        color = ThermoGlassInterior,
        topLeft = Offset(cx - innerW / 2f, innerTop),
        size = Size(innerW, (bulbCy - innerTop).coerceAtLeast(1f)),
        cornerRadius = CornerRadius(innerW / 2f, innerW / 2f),
    )

    // Red mercury bulb + rising mercury column.
    val fillFrac = when (stage) {
        HrThermometerStage.Warm -> (0.42f + 0.20f * z5Ramp).coerceIn(0.42f, 0.65f)
        HrThermometerStage.Hot -> 0.80f
        HrThermometerStage.Redline -> 1.0f
        HrThermometerStage.Normal -> 0f
    }
    val mercuryTop = bulbCy - (bulbCy - innerTop) * fillFrac
    val mercuryColor = if (stage == HrThermometerStage.Redline) ThermoHotMercury else OrHeartRateZoneColors.last()
    drawCircle(
        color = mercuryColor,
        radius = bulbR,
        center = Offset(cx, bulbCy),
    )
    drawRoundRect(
        color = mercuryColor,
        topLeft = Offset(cx - innerW / 2f, mercuryTop),
        size = Size(innerW, (bulbCy - mercuryTop).coerceAtLeast(1f)),
        cornerRadius = CornerRadius(innerW / 2f, innerW / 2f),
    )

    // Bright meniscus highlight at the top of the mercury in Hot/Redline.
    if (stage == HrThermometerStage.Hot || stage == HrThermometerStage.Redline) {
        drawCircle(
            color = if (stage == HrThermometerStage.Redline) PeakHotAccent else ThermoWarmMeniscus,
            radius = 1.2.dp.toPx(),
            center = Offset(cx, mercuryTop + 1.0.dp.toPx()),
        )
    }

    // Two small glass graduation ticks on the right side for instant thermometer readability.
    val tickStroke = 1.1.dp.toPx()
    val tubeSpan = (bulbCy - tubeTop).coerceAtLeast(1f)
    val tickStartX = cx + tubeW / 2f + 0.6.dp.toPx()
    val tickEndX = tickStartX + 1.8.dp.toPx()
    for (frac in floatArrayOf(0.28f, 0.54f)) {
        val ty = tubeTop + tubeSpan * frac
        drawLine(
            color = ThermoTickColor,
            start = Offset(tickStartX, ty),
            end = Offset(tickEndX, ty),
            strokeWidth = tickStroke,
            cap = StrokeCap.Round,
        )
    }

    // Subtle animated heat-shimmer wisps rising above the glass top at Redline (>=98% max HR).
    if (stage == HrThermometerStage.Redline) {
        val shimmerStroke = 1.3.dp.toPx()
        val shimmerHeight = 6.dp.toPx()
        val phaseRad = shimmerPhase * 2.0 * PI
        val waveAmp = 1.0.dp.toPx()
        for (idx in 0..1) {
            val dx = if (idx == 0) -2.4.dp.toPx() else 2.4.dp.toPx()
            val offsetRad = if (idx == 0) 0.0 else PI * 0.75
            shimmerPath.reset()
            val baseShimmerY = tubeTop - 2.dp.toPx()
            for (step in 0..8) {
                val t = step / 8f
                val sx = cx + dx + (sin(t * PI * 2.0 - phaseRad + offsetRad) * waveAmp).toFloat()
                val sy = baseShimmerY - t * shimmerHeight
                if (step == 0) shimmerPath.moveTo(sx, sy) else shimmerPath.lineTo(sx, sy)
            }
            drawPath(
                path = shimmerPath,
                color = ThermoHeatShimmer,
                style = Stroke(width = shimmerStroke, cap = StrokeCap.Round),
            )
        }
    }
}

/** Takes up room without being drawn or read out, so a zone tag can come and go without moving its neighbours. */
internal fun Modifier.spaceOnly(): Modifier = alpha(0f).clearAndSetSemantics {}
