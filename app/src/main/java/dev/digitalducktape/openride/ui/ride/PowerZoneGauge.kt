package dev.digitalducktape.openride.ui.ride

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import dev.digitalducktape.openride.core.ride.PowerZone
import dev.digitalducktape.openride.ui.designsystem.OrColors
import dev.digitalducktape.openride.ui.designsystem.OrZoneColors
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

private val MatchStemIvory = Color(0xFFF6ECDA)
private val MatchStemLit = Color(0xFFFAF0DC)
private val MatchStemCharred = Color(0xFF7A2B1A)
private val MatchHeadRed = Color(0xFFE83A2A)
private val MatchHeadGlint = Color(0xFFFFB899)
private val MatchHeadEmber = Color(0xFFC82D1F)
private val MatchZ7Body = Color(0xFFEA2E4D)
private val FlameSideRed = Color(0xFFE8381C)
private val FlameOuterOrange = Color(0xFFFF5220)
private val FlameMidAmber = Color(0xFFFFB832)
private val FlameCoreWhiteHot = Color(0xFFFFF8D6)
private val FlameHeadGlow = Color(0xD2FFE29A)
private val EmberGold = Color(0xFFFFCE66)
private val EmberOrange = Color(0xFFFF8A38)

private const val POWER_DEMOTE_HOLD_MS = 1_500L
private const val POWER_FIRE_FRAME_MS = 80L

/**
 * Three-tier Zone 7 "burning a match" escalation inside 150%..200%+ of FTP:
 * - [Normal]: below 150% FTP (standard crisp white vertical marker).
 * - [Emerging]: 150%..<180% FTP -- unlit crimson-tipped matchstick rises smoothly out of the marker.
 * - [Lit]: 180%..<195% FTP -- animated flame dances cleanly above the match head (clears `BEST` in dock).
 * - [Blaze]: >=195% FTP (and beyond 200%) -- roaring animated multi-tongue fire engulfs the match head
 *   with rising embers.
 */
internal enum class PowerMatchStage {
    Normal,
    Emerging,
    Lit,
    Blaze,
    ;

    companion object {
        /** Raw promotion stage using exact integer percentage math (`watts * 100 >= ftp * pct`). */
        fun rawStage(powerWatts: Int?, ftpWatts: Int?): PowerMatchStage {
            if (powerWatts == null || powerWatts <= 0 || ftpWatts == null || ftpWatts <= 0) return Normal
            val scaled = powerWatts.toLong() * 100L
            val ftp = ftpWatts.toLong()
            return when {
                scaled >= ftp * 195L -> Blaze
                scaled >= ftp * 180L -> Lit
                scaled >= ftp * 150L -> Emerging
                else -> Normal
            }
        }

        /**
         * Target stage after applying a hysteresis buffer (`187%` / `172%` / `145%` FTP) so brief
         * cadence or wattage dips during a sprint don't snuff out the flame.
         */
        fun bufferedStage(
            current: PowerMatchStage,
            powerWatts: Int?,
            ftpWatts: Int?,
        ): PowerMatchStage {
            if (powerWatts == null || powerWatts <= 0 || ftpWatts == null || ftpWatts <= 0) return Normal
            val raw = rawStage(powerWatts, ftpWatts)
            if (raw.ordinal >= current.ordinal) return raw
            val scaled = powerWatts.toLong() * 100L
            val ftp = ftpWatts.toLong()
            return when (current) {
                Normal -> Normal
                Emerging -> if (scaled >= ftp * 145L) Emerging else Normal
                Lit -> when {
                    scaled >= ftp * 172L -> Lit
                    scaled >= ftp * 145L -> Emerging
                    else -> Normal
                }
                Blaze -> when {
                    scaled >= ftp * 187L -> Blaze
                    scaled >= ftp * 172L -> Lit
                    scaled >= ftp * 145L -> Emerging
                    else -> Normal
                }
            }
        }
    }
}

/**
 * Compact 7-zone FTP power spectrum gauge with a live white position marker that evolves into a
 * "burning match" inside Zone 7:
 * - Seven equal-width segments in [OrZoneColors] sit bottom-anchored on a fixed baseline at full
 *   track width (zero horizontal shift when crossing into Z7 or sprinting past 200% FTP).
 * - In Z7 (150%..200%+ FTP), segment 7 rises upward while the white marker morphs through three
 *   stages: unlit matchstick (`Emerging` at 150%), dancing flame (`Lit` at 180%), and roaring
 *   engulfing fire + rising embers (`Blaze` at >=195% and above 200% FTP).
 * - [headroom] reserves space above the rail for the flame in tight layouts.
 * - The ~12.5 fps flat-Canvas fire ticker runs ONLY during active Lit/Blaze sprints, reads phase
 *   strictly inside the draw lambda (zero recompositions), and reuses a single pre-allocated [Path].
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
    animate: Boolean = true,
    headroom: Dp = 0.dp,
    trackBackground: Color = Color.Transparent,
    inactiveSegmentAlpha: Float = 0.35f,
    cumulativeFill: Boolean = true,
    showZoneNumbers: Boolean = false,
    showBoundaryWatts: Boolean = false,
    uniformSegmentHeight: Boolean = false,
    showMatchstick: Boolean = true,
) {
    val activeIndex = zone?.let { it.number - 1 }
    val rawPos = PowerZone.positionInGauge(powerWatts, ftpWatts)
    val hasLiveSignal = rawPos != null
    val animatedPos by animateFloatAsState(
        targetValue = rawPos ?: 0f,
        animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
        label = "powerZoneGaugePos",
    )
    val ranges = remember(ftpWatts, showBoundaryWatts) {
        if (showBoundaryWatts && ftpWatts != null && ftpWatts >= 10) PowerZone.rangesFor(ftpWatts) else emptyList()
    }
    val hasBoundaryLabels = ranges.size == PowerZone.entries.size

    val effectiveStage = rememberPowerMatchStage(powerWatts = powerWatts, ftpWatts = ftpWatts)

    val matchstickActive = showMatchstick && segmentHeight >= 6.dp && effectiveStage != PowerMatchStage.Normal
    val shouldAnimateFire = animate && matchstickActive &&
        (effectiveStage == PowerMatchStage.Lit || effectiveStage == PowerMatchStage.Blaze)
    val firePhaseState = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(shouldAnimateFire) {
        if (!shouldAnimateFire) {
            firePhaseState.floatValue = 0f
            return@LaunchedEffect
        }
        var tick = 0
        while (isActive) {
            delay(POWER_FIRE_FRAME_MS)
            tick = (tick + 1) % 32
            firePhaseState.floatValue = tick / 32f
        }
    }

    val flamePath = remember { Path() }
    val zoneNumPaint = remember {
        Paint().apply {
            typeface = Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
            isAntiAlias = true
        }
    }
    val tickPaint = remember {
        Paint().apply {
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
            isAntiAlias = true
        }
    }
    val description = when {
        matchstickActive && effectiveStage == PowerMatchStage.Blaze -> "Power zone 7 neuromuscular, full blaze"
        matchstickActive && effectiveStage == PowerMatchStage.Lit -> "Power zone 7 neuromuscular, match lit"
        zone != null -> "Power zone ${zone.number}, ${zone.label}"
        else -> "Power zones"
    }
    val labelSpace = if (hasBoundaryLabels) 15.dp else 0.dp
    val topMargin = if (hasBoundaryLabels) 4.dp else 8.dp
    val canvasHeight = segmentHeight + topMargin + headroom + labelSpace

    Canvas(
        modifier = modifier
            .height(canvasHeight)
            .zIndex(if (matchstickActive) 1f else 0f)
            .semantics { contentDescription = description },
    ) {
        val count = PowerZone.entries.size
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
        val z7Start = (count - 1).toFloat() / count.toFloat()
        val z7Ramp = if (hasLiveSignal) ((animatedPos - z7Start) / (1f - z7Start)).coerceIn(0f, 1f) else 0f

        val z7Height = if (uniformSegmentHeight) {
            baseBarHeight
        } else {
            when (effectiveStage) {
                PowerMatchStage.Normal -> if (z7Ramp > 0f) baseBarHeight + 1.5.dp.toPx() * z7Ramp else baseBarHeight
                PowerMatchStage.Emerging -> baseBarHeight + (1.5.dp + 1.0.dp * z7Ramp).toPx()
                PowerMatchStage.Lit -> baseBarHeight + 3.0.dp.toPx()
                PowerMatchStage.Blaze -> baseBarHeight + 4.5.dp.toPx()
            }
        }

        if (backed) {
            drawZoneGaugeTrack(
                color = trackBackground,
                trackWidth = trackWidth,
                baselineY = baselineY,
                segmentHeight = baseBarHeight,
                lastSegmentHeight = z7Height,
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

        val outlinePx = 1.dp.toPx()
        val markerW = 3.dp.toPx()
        val markerCenterX = if (hasLiveSignal) {
            val rawX = trackInset + liveSegIdx * (segWidth + gapPx) + liveLocalFrac * segWidth
            val peakInset = minOf(3.5.dp.toPx(), segWidth / 2f)
            val rightInset = if (matchstickActive) peakInset else markerW / 2f + outlinePx
            val minX = trackInset + if (matchstickActive) {
                (count - 1) * (segWidth + gapPx) + peakInset
            } else {
                rightInset
            }
            val maxX = (trackWidth - trackInset - rightInset).coerceAtLeast(minX)
            rawX.coerceIn(minX, maxX)
        } else {
            Float.NaN
        }

        val drawZoneNums = showZoneNumbers && baseBarHeight >= 12.dp.toPx()
        val zoneNumCenterOffset = if (drawZoneNums) {
            zoneNumPaint.textSize = (baseBarHeight * 0.72f).coerceAtMost(11.sp.toPx())
            val fm = zoneNumPaint.fontMetrics
            -(fm.ascent + fm.descent) / 2f
        } else {
            0f
        }
        val zoneNumGuardHalfW = if (drawZoneNums) {
            zoneNumPaint.measureText("7") / 2f + markerW / 2f + outlinePx + 2.dp.toPx()
        } else {
            0f
        }

        for (i in 0 until count) {
            val left = trackInset + i * (segWidth + gapPx)
            val isActiveSeg = if (hasLiveSignal && cumulativeFill) i == liveSegIdx else i == activeIndex
            val isPassedSeg = cumulativeFill && litUpTo >= 0 && i < litUpTo
            val isZ7Seg = i == count - 1
            val segHeight = if (isZ7Seg && (effectiveStage != PowerMatchStage.Normal || z7Ramp > 0f)) {
                z7Height
            } else {
                baseBarHeight
            }
            val segTop = baselineY - segHeight
            val baseColor = OrZoneColors[i]
            val litColor = if (isZ7Seg && (effectiveStage == PowerMatchStage.Blaze || effectiveStage == PowerMatchStage.Lit)) {
                MatchZ7Body
            } else {
                baseColor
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
                    isActiveSeg || isPassedSeg || (isZ7Seg && matchstickActive) -> litColor
                    else -> dimColor
                }
                drawRoundRect(
                    color = segColor,
                    topLeft = Offset(left, segTop),
                    size = Size(segWidth, segHeight),
                    cornerRadius = CornerRadius(cornerPx, cornerPx),
                )
            }

            if (drawZoneNums) {
                val segCenterX = left + segWidth / 2f
                val markerOverlapsNum = hasLiveSignal && i == liveSegIdx &&
                    abs(markerCenterX - segCenterX) < zoneNumGuardHalfW
                if (!markerOverlapsNum) {
                    val isCenterCovered = hasLiveSignal && (
                        i < liveSegIdx ||
                            (i == liveSegIdx && (!cumulativeFill || liveLocalFrac >= 0.55f))
                        )
                    val inkColor = when {
                        isCenterCovered && litColor.luminance() > 0.42f -> Color(0xFF101318)
                        isCenterCovered -> Color.White
                        else -> Color.White.copy(alpha = 0.62f)
                    }
                    zoneNumPaint.color = inkColor.toArgb()
                    drawContext.canvas.nativeCanvas.drawText(
                        "${i + 1}",
                        segCenterX,
                        segTop + segHeight / 2f + zoneNumCenterOffset,
                        zoneNumPaint,
                    )
                }
            }
        }

        // Exact Coggan whole-watt thresholds centered directly on the 6 boundary lines (Z1|Z2 .. Z6|Z7).
        if (hasBoundaryLabels) {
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
                    ranges[boundary].minWatts.toString(),
                    boundaryX,
                    textBaseline,
                    tickPaint,
                )
            }
        }

        if (hasLiveSignal) {
            val segIdx = liveSegIdx
            val centerX = markerCenterX

            if (matchstickActive) {
                drawBurningMatchstick(
                    cx = centerX,
                    baselineY = baselineY,
                    barHeight = z7Height,
                    stage = effectiveStage,
                    z7Ramp = z7Ramp,
                    firePhase = firePhaseState.floatValue,
                    flamePath = flamePath,
                )
            } else {
                val activeBarHeight = if (segIdx == count - 1 && effectiveStage != PowerMatchStage.Normal) {
                    z7Height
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
                if (effectiveStage != PowerMatchStage.Normal) {
                    val tipColor = if (effectiveStage == PowerMatchStage.Blaze) FlameMidAmber else MatchHeadRed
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
internal fun rememberPowerMatchStage(
    powerWatts: Int?,
    ftpWatts: Int?,
    demoteHoldMs: Long = POWER_DEMOTE_HOLD_MS,
): PowerMatchStage {
    val hasLiveSignal = powerWatts != null && powerWatts > 0 && ftpWatts != null && ftpWatts > 0
    val rawStage = PowerMatchStage.rawStage(powerWatts, ftpWatts)
    var heldStage by remember { mutableStateOf(rawStage) }
    val effectiveStage = when {
        !hasLiveSignal -> PowerMatchStage.Normal
        rawStage.ordinal > heldStage.ordinal -> rawStage
        else -> heldStage
    }
    val bufferedTarget = PowerMatchStage.bufferedStage(effectiveStage, powerWatts, ftpWatts)
    val latestTarget by rememberUpdatedState(bufferedTarget)
    val demotionPending = hasLiveSignal && bufferedTarget.ordinal < effectiveStage.ordinal

    LaunchedEffect(effectiveStage, demotionPending, hasLiveSignal) {
        if (!hasLiveSignal) {
            heldStage = PowerMatchStage.Normal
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

private fun DrawScope.drawBurningMatchstick(
    cx: Float,
    baselineY: Float,
    barHeight: Float,
    stage: PowerMatchStage,
    z7Ramp: Float,
    firePhase: Float,
    flamePath: Path,
) {
    val outlinePx = 1.dp.toPx()
    val stemW = 2.6.dp.toPx()
    val bottomY = baselineY + 1.5.dp.toPx()
    val rad = firePhase * 2.0 * PI

    when (stage) {
        PowerMatchStage.Normal -> Unit

        PowerMatchStage.Emerging -> {
            // Smoothly slide the unlit matchstick upward as power climbs from 150% toward 180% FTP.
            val emergeFrac = (z7Ramp / 0.6f).coerceIn(0.25f, 1f)
            val stemTop = baselineY - barHeight - (2.2f + 2.4f * emergeFrac).dp.toPx()
            val headRx = 2.2.dp.toPx()
            val headRy = 2.9.dp.toPx()
            val headCy = stemTop - 1.0.dp.toPx()

            drawRoundRect(
                color = OrColors.Background,
                topLeft = Offset(cx - stemW / 2f - outlinePx, stemTop - outlinePx),
                size = Size(stemW + outlinePx * 2f, (bottomY - stemTop) + outlinePx * 2f),
                cornerRadius = CornerRadius(1.6.dp.toPx(), 1.6.dp.toPx()),
            )
            drawOval(
                color = OrColors.Background,
                topLeft = Offset(cx - headRx - outlinePx, headCy - headRy - outlinePx),
                size = Size((headRx + outlinePx) * 2f, (headRy + outlinePx) * 2f),
            )
            drawRoundRect(
                color = MatchStemIvory,
                topLeft = Offset(cx - stemW / 2f, stemTop),
                size = Size(stemW, bottomY - stemTop),
                cornerRadius = CornerRadius(1.2.dp.toPx(), 1.2.dp.toPx()),
            )
            drawOval(
                color = MatchHeadRed,
                topLeft = Offset(cx - headRx, headCy - headRy),
                size = Size(headRx * 2f, headRy * 2f),
            )
            // Subtle specular glint so the crimson tip unmistakably reads as a match head.
            drawOval(
                color = MatchHeadGlint,
                topLeft = Offset(cx - headRx * 0.55f, headCy - headRy * 0.55f),
                size = Size(headRx * 0.55f, headRy * 0.60f),
            )
        }

        PowerMatchStage.Lit -> {
            val stemTop = baselineY - barHeight - 4.0.dp.toPx()
            val headRx = 2.1.dp.toPx()
            val headRy = 2.6.dp.toPx()
            val headCy = stemTop - 0.8.dp.toPx()
            val sway = (sin(rad) * 0.9f + sin(rad * 2.0) * 0.35f).dp.toPx()
            val stretch = 1f + 0.08f * sin(rad * 2.0 + 0.6).toFloat()

            // Faint warm halo behind dancing flame (flat translucent circle, zero blur).
            drawCircle(
                color = FlameOuterOrange.copy(alpha = 0.12f),
                radius = 7.8.dp.toPx(),
                center = Offset(cx + sway * 0.3f, headCy - 5.dp.toPx()),
            )

            // Matchstick stem + visible crimson head.
            drawRoundRect(
                color = OrColors.Background,
                topLeft = Offset(cx - stemW / 2f - outlinePx, stemTop - outlinePx),
                size = Size(stemW + outlinePx * 2f, (bottomY - stemTop) + outlinePx * 2f),
                cornerRadius = CornerRadius(1.6.dp.toPx(), 1.6.dp.toPx()),
            )
            drawOval(
                color = OrColors.Background,
                topLeft = Offset(cx - headRx - outlinePx, headCy - headRy - outlinePx),
                size = Size((headRx + outlinePx) * 2f, (headRy + outlinePx) * 2f),
            )
            drawRoundRect(
                color = MatchStemLit,
                topLeft = Offset(cx - stemW / 2f, stemTop),
                size = Size(stemW, bottomY - stemTop),
                cornerRadius = CornerRadius(1.2.dp.toPx(), 1.2.dp.toPx()),
            )
            drawOval(
                color = MatchHeadEmber,
                topLeft = Offset(cx - headRx, headCy - headRy),
                size = Size(headRx * 2f, headRy * 2f),
            )

            val flameBase = headCy - headRy * 0.35f
            drawTeardropFlame(flamePath, cx, flameBase, 8.4.dp.toPx(), 12.6.dp.toPx() * stretch, 0.4.dp.toPx() + sway, FlameOuterOrange)
            drawTeardropFlame(flamePath, cx, flameBase - 0.4.dp.toPx(), 5.4.dp.toPx(), 8.6.dp.toPx() * stretch, 0.2.dp.toPx() + sway * 0.65f, FlameMidAmber)
            drawTeardropFlame(flamePath, cx, flameBase - 0.8.dp.toPx(), 2.9.dp.toPx(), 4.7.dp.toPx() * stretch, sway * 0.35f, FlameCoreWhiteHot)
        }

        PowerMatchStage.Blaze -> {
            val stemTop = baselineY - barHeight - 3.6.dp.toPx()
            val headCy = stemTop - 0.6.dp.toPx()
            val swayMain = (sin(rad) * 1.15f + cos(rad * 2.0) * 0.45f).dp.toPx()
            val swayLeft = (-2.6f - 0.8f * sin(rad * 2.0 + 0.4).toFloat()).dp.toPx()
            val swayRight = (2.8f + 0.8f * cos(rad * 2.0 + 1.1).toFloat()).dp.toPx()
            val stretchMain = 1f + 0.10f * sin(rad * 2.0).toFloat()
            val stretchSide = 1f + 0.12f * cos(rad * 3.0).toFloat()

            // Soft warm halo around roaring blaze.
            val haloAlpha = 0.15f + 0.04f * sin(rad * 2.0).toFloat()
            drawCircle(
                color = FlameOuterOrange.copy(alpha = haloAlpha),
                radius = 12.dp.toPx(),
                center = Offset(cx + swayMain * 0.25f, headCy - 6.5.dp.toPx()),
            )

            // Matchstick stem with charred top where fire engulfs the head.
            drawRoundRect(
                color = OrColors.Background,
                topLeft = Offset(cx - stemW / 2f - outlinePx, stemTop - outlinePx),
                size = Size(stemW + outlinePx * 2f, (bottomY - stemTop) + outlinePx * 2f),
                cornerRadius = CornerRadius(1.6.dp.toPx(), 1.6.dp.toPx()),
            )
            drawRoundRect(
                color = MatchStemLit,
                topLeft = Offset(cx - stemW / 2f, stemTop),
                size = Size(stemW, bottomY - stemTop),
                cornerRadius = CornerRadius(1.2.dp.toPx(), 1.2.dp.toPx()),
            )
            drawRoundRect(
                color = MatchStemCharred,
                topLeft = Offset(cx - stemW / 2f, stemTop),
                size = Size(stemW, 2.2.dp.toPx()),
                cornerRadius = CornerRadius(0.8.dp.toPx(), 0.8.dp.toPx()),
            )

            // Roaring multi-tongue fire starting below the match head so it fully envelops it.
            val flameBase = stemTop + 2.0.dp.toPx()
            drawTeardropFlame(flamePath, cx - 3.0.dp.toPx(), flameBase - 1.0.dp.toPx(), 6.8.dp.toPx(), 13.0.dp.toPx() * stretchSide, swayLeft, FlameSideRed)
            drawTeardropFlame(flamePath, cx + 2.8.dp.toPx(), flameBase - 0.8.dp.toPx(), 6.6.dp.toPx(), 13.8.dp.toPx() * (2f - stretchSide), swayRight, FlameSideRed)
            drawTeardropFlame(flamePath, cx, flameBase, 13.4.dp.toPx(), 21.5.dp.toPx() * stretchMain, 0.5.dp.toPx() + swayMain, FlameOuterOrange)
            drawTeardropFlame(flamePath, cx, flameBase - 0.8.dp.toPx(), 9.0.dp.toPx(), 15.8.dp.toPx() * stretchMain, swayMain * 0.65f, FlameMidAmber)
            drawTeardropFlame(flamePath, cx, flameBase - 1.6.dp.toPx(), 5.0.dp.toPx(), 9.8.dp.toPx() * stretchMain, swayMain * 0.35f, FlameCoreWhiteHot)

            // Glowing engulfed match-head silhouette inside the white-hot core.
            drawOval(
                color = FlameHeadGlow,
                topLeft = Offset(cx - 1.6.dp.toPx(), headCy - 2.0.dp.toPx()),
                size = Size(3.2.dp.toPx(), 4.0.dp.toPx()),
            )

            // Two lively animated rising embers fading smoothly in & out over each cycle.
            val ember1T = (firePhase + 0.15f) % 1f
            val ember2T = (firePhase + 0.65f) % 1f
            val ember1Alpha = sin(ember1T * PI).toFloat().coerceIn(0f, 1f)
            val ember2Alpha = sin(ember2T * PI).toFloat().coerceIn(0f, 1f)
            drawRisingEmber(
                cx = cx - 2.6.dp.toPx() + sin(ember1T * 2.0 * PI).toFloat() * 1.4.dp.toPx(),
                y = flameBase - (16.5f + ember1T * 9.5f).dp.toPx(),
                radius = (1.15f * (1f - ember1T * 0.4f)).dp.toPx(),
                color = EmberGold.copy(alpha = ember1Alpha),
            )
            drawRisingEmber(
                cx = cx + 2.4.dp.toPx() + cos(ember2T * 2.0 * PI).toFloat() * 1.3.dp.toPx(),
                y = flameBase - (18.0f + ember2T * 9.0f).dp.toPx(),
                radius = (1.0f * (1f - ember2T * 0.4f)).dp.toPx(),
                color = EmberOrange.copy(alpha = ember2Alpha),
            )
        }
    }
}

private fun DrawScope.drawRisingEmber(
    cx: Float,
    y: Float,
    radius: Float,
    color: Color,
) {
    drawCircle(color = color, radius = radius, center = Offset(cx, y))
}

/**
 * Draws a crisp cubic-Bezier teardrop flame anchored at `(cx, baseY)` rising to
 * `(cx + leanX, baseY - height)`, reusing [path] with zero per-frame allocations.
 */
private fun DrawScope.drawTeardropFlame(
    path: Path,
    cx: Float,
    baseY: Float,
    width: Float,
    height: Float,
    leanX: Float,
    color: Color,
) {
    val halfW = width * 0.5f
    val tipX = cx + leanX
    val tipY = baseY - height
    path.reset()
    path.moveTo(cx, baseY)
    path.cubicTo(
        cx - halfW * 1.12f,
        baseY - height * 0.14f,
        cx - halfW * 0.96f + leanX * 0.35f,
        baseY - height * 0.62f,
        tipX,
        tipY,
    )
    path.cubicTo(
        cx + halfW * 0.96f + leanX * 0.35f,
        baseY - height * 0.62f,
        cx + halfW * 1.12f,
        baseY - height * 0.14f,
        cx,
        baseY,
    )
    path.close()
    drawPath(path = path, color = color)
}
