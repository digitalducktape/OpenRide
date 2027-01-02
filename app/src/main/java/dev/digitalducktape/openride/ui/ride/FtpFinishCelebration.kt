package dev.digitalducktape.openride.ui.ride

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import dev.digitalducktape.openride.core.data.FtpTestStatus
import dev.digitalducktape.openride.core.ride.FtpTestOutcome
import dev.digitalducktape.openride.ui.common.Crown
import dev.digitalducktape.openride.ui.common.CrownGold
import dev.digitalducktape.openride.ui.designsystem.OrColors
import dev.digitalducktape.openride.ui.designsystem.OrShapes
import dev.digitalducktape.openride.ui.designsystem.OrSpacing
import dev.digitalducktape.openride.ui.designsystem.OrType
import dev.digitalducktape.openride.ui.designsystem.component.OrEyebrow
import kotlin.coroutines.coroutineContext
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random
import kotlinx.coroutines.delay

/** Pure, JVM-testable motion curves for the 2.6 s checkered finish line flag animation. */
internal object CheckeredFlagMath {
    const val RISE_END_SEC = 0.50f
    const val WAVE_END_SEC = 2.10f
    const val TOTAL_SEC = 2.60f
    const val FLAP_FREQ_HZ = 2.5f
    const val CLOTH_WAVES = 1.25f

    private fun clamp01(v: Float): Float = v.coerceIn(0f, 1f)

    private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        val t = clamp01((x - edge0) / (edge1 - edge0))
        return t * t * (3f - 2f * t)
    }

    private fun easeOutCubic(t: Float): Float {
        val inv = 1f - clamp01(t)
        return 1f - inv * inv * inv
    }

    private fun easeInCubic(t: Float): Float {
        val c = clamp01(t)
        return c * c * c
    }

    private fun easeOutBack(t: Float, overshoot: Float = 1.6f): Float {
        val c = clamp01(t) - 1f
        return 1f + (overshoot + 1f) * c * c * c + overshoot * c * c
    }

    fun scale(s: Float): Float = when {
        s < RISE_END_SEC -> lerp(0.15f, 1f, easeOutBack(s / RISE_END_SEC))
        s < WAVE_END_SEC -> 1f
        else -> lerp(1f, 0.15f, easeInCubic((s - WAVE_END_SEC) / (TOTAL_SEC - WAVE_END_SEC)))
    }

    fun alpha(s: Float): Float = minOf(s / 0.20f, (TOTAL_SEC - s) / 0.20f).coerceIn(0f, 1f)

    /** Vertical offset in dp: rises up from +48 dp, settles at 0 dp, then sinks back +32 dp. */
    fun liftDp(s: Float): Float {
        val rise = clamp01(s / RISE_END_SEC)
        val fall = clamp01((s - WAVE_END_SEC) / (TOTAL_SEC - WAVE_END_SEC))
        return 48f * (1f - easeOutCubic(rise)) + 32f * easeInCubic(fall)
    }

    fun waveEnv(s: Float): Float =
        smoothstep(0.35f, 0.65f, s) * (1f - smoothstep(2.00f, 2.45f, s))

    fun rotationDeg(s: Float): Float {
        val rise = clamp01(s / RISE_END_SEC)
        val tw = s - RISE_END_SEC
        val swing = -14f * (1f - rise) * cos(3f * PI.toFloat() * rise)
        val sway = 7f * sin(2f * PI.toFloat() * FLAP_FREQ_HZ * tw) * waveEnv(s)
        return swing + sway
    }

    fun clothPhase(tw: Float, u: Float): Float =
        (2.0 * PI * FLAP_FREQ_HZ * tw - 2.0 * PI * CLOTH_WAVES * u).toFloat()

    fun clothDy(u: Float, v: Float, tw: Float, env: Float, amplitudePx: Float): Float =
        amplitudePx * (0.15f + 0.85f * u) * env * sin(clothPhase(tw, u)) * (1f + 0.25f * v)
}

/** Resolved outcome model for the end-of-20-minute FTP test moment. */
internal enum class FtpFinishKind {
    /** Valid score strictly above previous profile FTP. */
    NewBest,
    /** Valid first-time baseline FTP (no previous FTP set). */
    FirstBaseline,
    /** Valid score equal to or below previous FTP (calm, never auto-lowers). */
    Completed,
    /** Invalid test (paused over 15 s or sensor dropout), no flag or celebration. */
    Invalid,
}

internal data class FtpFinishModel(
    val kind: FtpFinishKind,
    val derivedFtp: Int?,
    val previousFtp: Int?,
    val eyebrow: String,
    val subline: String,
    val deltaChip: String? = null,
) {
    val showFlag: Boolean get() = kind != FtpFinishKind.Invalid
    val cardHoldMs: Long
        get() = when (kind) {
            FtpFinishKind.NewBest -> 7_400L
            FtpFinishKind.FirstBaseline -> 5_800L
            FtpFinishKind.Completed -> 4_800L
            FtpFinishKind.Invalid -> 4_500L
        }

    companion object {
        fun from(outcome: FtpTestOutcome, previousFtp: Int?): FtpFinishModel {
            val prev = previousFtp?.takeIf { it > 0 }
            val ftp = outcome.derivedFtpWatts
            if (outcome.status != FtpTestStatus.VALID || ftp == null) {
                val reason = when (outcome.status) {
                    FtpTestStatus.PAUSED_TOO_LONG -> "Paused over 15 seconds. Retest anytime."
                    FtpTestStatus.SENSOR_DROPOUT -> "Sensor signal dropped during the test."
                    else -> "Retest anytime."
                }
                return FtpFinishModel(
                    kind = FtpFinishKind.Invalid,
                    derivedFtp = null,
                    previousFtp = prev,
                    eyebrow = "Test finished",
                    subline = reason,
                )
            }
            return when {
                prev == null -> FtpFinishModel(
                    kind = FtpFinishKind.FirstBaseline,
                    derivedFtp = ftp,
                    previousFtp = null,
                    eyebrow = "Your first FTP",
                    subline = "Set it on the summary to get zones.",
                )
                ftp > prev -> {
                    val gain = ftp - prev
                    FtpFinishModel(
                        kind = FtpFinishKind.NewBest,
                        derivedFtp = ftp,
                        previousFtp = prev,
                        eyebrow = "New FTP",
                        subline = "Nice work. You can set it on the summary.",
                        deltaChip = "+$gain W vs $prev W",
                    )
                }
                ftp == prev -> FtpFinishModel(
                    kind = FtpFinishKind.Completed,
                    derivedFtp = ftp,
                    previousFtp = prev,
                    eyebrow = "Test done",
                    subline = "Right on your FTP. Solid work.",
                )
                else -> FtpFinishModel(
                    kind = FtpFinishKind.Completed,
                    derivedFtp = ftp,
                    previousFtp = prev,
                    eyebrow = "Test done",
                    subline = "You can choose your FTP on the summary.",
                )
            }
        }
    }
}

internal enum class FtpFinishStage { Flag, Card, Done }

/**
 * How far the finish moment for one test has got. Kept by the screen and not by [FtpFinishOverlay],
 * which leaves it while the ride is paused: riders often stop pedaling right after the 20 minutes.
 */
@Stable
internal class FtpFinishProgress(model: FtpFinishModel) {
    var stage by mutableStateOf(if (model.showFlag) FtpFinishStage.Flag else FtpFinishStage.Card)

    /** The result is shown as it ends up, without counting up or fireworks. */
    var settled by mutableStateOf(false)
}

/**
 * End-of-20-min FTP finish moment rendered in the upper-center zone above the cooldown metrics:
 * 1. Checkered finish line flag rises, flaps left/right with real cloth ripple (30 fps), and tucks down.
 * 2. Clean dark FTP result card fades/scales in with NO screen flash; beating previous FTP plays a
 *    compact gold/green spark burst + crown clipped strictly to this zone so metrics stay clear.
 * 3. Tap anywhere on the flag/card to advance or dismiss; auto-clears cleanly into calm cooldown.
 * 4. Interrupted by a pause, it comes back with the result, never with the flag again.
 */
@Composable
internal fun FtpFinishOverlay(
    model: FtpFinishModel,
    onFinished: () -> Unit,
    modifier: Modifier = Modifier,
    progress: FtpFinishProgress = remember(model) { FtpFinishProgress(model) },
    forcedStage: FtpFinishStage? = null,
    forcedFlagSec: Float? = null,
    forcedCardClockSec: Float? = null,
) {
    DisposableEffect(progress) {
        onDispose {
            if (progress.stage == FtpFinishStage.Flag) progress.stage = FtpFinishStage.Card
            progress.settled = true
        }
    }

    val activeStage = forcedStage ?: progress.stage
    if (activeStage == FtpFinishStage.Done) return

    LaunchedEffect(model, activeStage, forcedStage) {
        if (forcedStage != null) return@LaunchedEffect
        val motionScale = coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
        if (motionScale <= 0f && activeStage == FtpFinishStage.Flag) {
            progress.settled = true
            progress.stage = FtpFinishStage.Card
            return@LaunchedEffect
        }
        if (activeStage == FtpFinishStage.Card) {
            delay(model.cardHoldMs)
            progress.stage = FtpFinishStage.Done
            onFinished()
        }
    }

    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .clipToBounds()
            .clickable(interactionSource = interaction, indication = null) {
                if (forcedStage != null) return@clickable
                when (progress.stage) {
                    FtpFinishStage.Flag -> {
                        progress.settled = true
                        progress.stage = FtpFinishStage.Card
                    }
                    FtpFinishStage.Card -> {
                        progress.stage = FtpFinishStage.Done
                        onFinished()
                    }
                    FtpFinishStage.Done -> Unit
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        when (activeStage) {
            FtpFinishStage.Flag -> {
                CheckeredFinishFlag(
                    forcedTimeSec = forcedFlagSec,
                    onDone = {
                        if (forcedStage == null && progress.stage == FtpFinishStage.Flag) {
                            progress.stage = FtpFinishStage.Card
                        }
                    },
                )
            }
            FtpFinishStage.Card -> {
                FtpFinishResultCard(
                    model = model,
                    settledImmediately = progress.settled || forcedStage != null,
                    forcedClockSec = forcedCardClockSec,
                )
            }
            FtpFinishStage.Done -> Unit
        }
    }
}

private val FlagWhite = Color(0xFFF5F7FA)
private val FlagCharcoal = Color(0xFF2B313C)
private val FlagOutline = Color(0xFFA0A8B8)
private val FlagPoleTop = Color(0xFFD9DEE7)
private val FlagPoleBottom = Color(0xFF808898)

/**
 * 30 fps Canvas checkered finish line flag: 8×5 checks rendered across 16 vertical cloth strips
 * (80 quads) with pre-allocated reusable [Path]s and cached brushes so every frame allocates zero
 * heap objects and triggers zero recompositions.
 */
@Composable
internal fun CheckeredFinishFlag(
    modifier: Modifier = Modifier,
    forcedTimeSec: Float? = null,
    onDone: () -> Unit = {},
) {
    val clock = remember { mutableFloatStateOf(forcedTimeSec ?: 0f) }
    LaunchedEffect(forcedTimeSec) {
        if (forcedTimeSec != null) {
            clock.floatValue = forcedTimeSec
            return@LaunchedEffect
        }
        animateAt30Fps(CheckeredFlagMath.TOTAL_SEC) { tSec ->
            clock.floatValue = tSec
        }
        onDone()
    }

    val cellPath = remember { Path() }
    val shadePath = remember { Path() }
    val edgePath = remember { Path() }

    Box(
        modifier = modifier
            .size(width = 180.dp, height = 156.dp)
            .graphicsLayer {
                alpha = CheckeredFlagMath.alpha(clock.floatValue)
            }
            .drawWithCache {
                val scaleToBox = size.height / 216.dp.toPx()
                val poleX = 28.dp.toPx() * scaleToBox + (size.width - 196.dp.toPx() * scaleToBox) * 0.5f
                val poleTopY = 16.dp.toPx() * scaleToBox
                val poleBase = Offset(poleX, 184.dp.toPx() * scaleToBox)
                val poleWidth = 5.dp.toPx() * scaleToBox
                val finialCenter = Offset(poleX, 12.dp.toPx() * scaleToBox)
                val finialRadius = 6.dp.toPx() * scaleToBox
                val clothLeft = poleX + 3.dp.toPx() * scaleToBox
                val clothTop = 22.dp.toPx() * scaleToBox
                val clothW = 144.dp.toPx() * scaleToBox
                val clothH = 90.dp.toPx() * scaleToBox
                val rows = 5
                val strips = 16 // 2 slices per check column across 8 check columns -> smooth wave at low GPU cost
                val cellH = clothH / rows
                val waveAmpPx = 10.dp.toPx() * scaleToBox
                val outlineStroke = Stroke(1.5.dp.toPx())
                // Keep glow radius strictly inside the box so no square clip edge is ever visible.
                val glowRadius = (size.height * 0.44f)
                val glowCenter = Offset(clothLeft + clothW * 0.48f, clothTop + clothH * 0.55f)
                val glowBrush = Brush.radialGradient(
                    colors = listOf(Color.White.copy(alpha = 0.08f), Color.Transparent),
                    center = glowCenter,
                    radius = glowRadius,
                )
                val poleBrush = Brush.verticalGradient(
                    colors = listOf(FlagPoleTop, FlagPoleBottom),
                    startY = poleTopY,
                    endY = poleBase.y,
                )

                onDrawBehind {
                    val s = clock.floatValue
                    val env = CheckeredFlagMath.waveEnv(s)
                    val tw = s - CheckeredFlagMath.RISE_END_SEC
                    val liftPx = CheckeredFlagMath.liftDp(s).dp.toPx() * scaleToBox
                    val rotDeg = CheckeredFlagMath.rotationDeg(s)
                    val sc = CheckeredFlagMath.scale(s)
                    val widthFactor = 1f - 0.05f * env

                    fun xAt(u: Float): Float = clothLeft + u * clothW * widthFactor
                    fun dyAt(u: Float, v: Float): Float = CheckeredFlagMath.clothDy(u, v, tw, env, waveAmpPx)

                    withTransform({
                        translate(top = liftPx)
                        rotate(degrees = rotDeg, pivot = poleBase)
                        scale(scaleX = sc, scaleY = sc, pivot = poleBase)
                    }) {
                        drawCircle(brush = glowBrush, radius = glowRadius, center = glowCenter)
                        drawLine(
                            brush = poleBrush,
                            start = Offset(poleX, poleTopY),
                            end = poleBase,
                            strokeWidth = poleWidth,
                            cap = StrokeCap.Round,
                        )
                        drawCircle(color = CrownGold, radius = finialRadius, center = finialCenter)

                        for (j in 0 until strips) {
                            val u0 = j.toFloat() / strips
                            val u1 = (j + 1).toFloat() / strips
                            val x0 = xAt(u0)
                            val x1 = xAt(u1)
                            val col = j / 2
                            for (r in 0 until rows) {
                                val v0 = r.toFloat() / rows
                                val v1 = (r + 1).toFloat() / rows
                                cellPath.reset()
                                cellPath.moveTo(x0, clothTop + r * cellH + dyAt(u0, v0))
                                cellPath.lineTo(x1, clothTop + r * cellH + dyAt(u1, v0))
                                cellPath.lineTo(x1, clothTop + (r + 1) * cellH + dyAt(u1, v1))
                                cellPath.lineTo(x0, clothTop + (r + 1) * cellH + dyAt(u0, v1))
                                cellPath.close()
                                drawPath(cellPath, if ((col + r) % 2 == 0) FlagWhite else FlagCharcoal)
                            }
                            if (env > 0.01f) {
                                val c = cos(CheckeredFlagMath.clothPhase(tw, (u0 + u1) * 0.5f))
                                shadePath.reset()
                                shadePath.moveTo(x0, clothTop + dyAt(u0, 0f))
                                shadePath.lineTo(x1, clothTop + dyAt(u1, 0f))
                                shadePath.lineTo(x1, clothTop + clothH + dyAt(u1, 1f))
                                shadePath.lineTo(x0, clothTop + clothH + dyAt(u0, 1f))
                                shadePath.close()
                                if (c < 0f) {
                                    drawPath(shadePath, Color.Black.copy(alpha = 0.28f * -c * env))
                                } else {
                                    drawPath(shadePath, Color.White.copy(alpha = 0.12f * c * env))
                                }
                            }
                        }

                        edgePath.reset()
                        edgePath.moveTo(xAt(0f), clothTop + dyAt(0f, 0f))
                        for (k in 1..strips) {
                            val u = k.toFloat() / strips
                            edgePath.lineTo(xAt(u), clothTop + dyAt(u, 0f))
                        }
                        for (k in strips downTo 0) {
                            val u = k.toFloat() / strips
                            edgePath.lineTo(xAt(u), clothTop + clothH + dyAt(u, 1f))
                        }
                        edgePath.close()
                        drawPath(edgePath, FlagOutline, style = outlineStroke)
                    }
                }
            },
    )
}

private val ResultCardShape = RoundedCornerShape(20.dp)
private val ResultCardSurface = Color(0xF0161A22) // 94% alpha dark card
private val ResultCardBorder = Color(0xFF2A303C)
private const val CARD_ANIM_TOTAL_SEC = 2.6f
private const val COUNT_UP_START_SEC = 0.20f
private const val COUNT_UP_END_SEC = 1.00f
private const val MINI_BURST_START_SEC = 0.95f
private const val MINI_BURST_DURATION_SEC = 1.35f

/**
 * Calm dark FTP result card (no screen flash). For [FtpFinishKind.NewBest], counts up the watts
 * from previous FTP to new FTP and plays a compact 30 fps gold/green burst + crown strictly inside
 * this overlay's bounds.
 */
@Composable
private fun FtpFinishResultCard(
    model: FtpFinishModel,
    settledImmediately: Boolean,
    forcedClockSec: Float? = null,
) {
    val clock = remember(model) {
        mutableFloatStateOf(
            when {
                forcedClockSec != null -> forcedClockSec
                settledImmediately -> CARD_ANIM_TOTAL_SEC
                else -> 0f
            },
        )
    }

    LaunchedEffect(model, settledImmediately, forcedClockSec) {
        if (forcedClockSec != null) {
            clock.floatValue = forcedClockSec
            return@LaunchedEffect
        }
        if (settledImmediately) {
            clock.floatValue = CARD_ANIM_TOTAL_SEC
            return@LaunchedEffect
        }
        animateAt30Fps(CARD_ANIM_TOTAL_SEC) { t -> clock.floatValue = t }
    }

    val isInvalid = model.kind == FtpFinishKind.Invalid
    if (isInvalid) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier
                .clip(OrShapes.Small)
                .background(ResultCardSurface)
                .border(1.dp, ResultCardBorder, OrShapes.Small)
                .padding(horizontal = OrSpacing.xl, vertical = OrSpacing.md),
        ) {
            Text(
                text = "Test finished · No FTP score",
                style = OrType.Subtitle,
                color = OrColors.OnBackground,
                textAlign = TextAlign.Center,
            )
            Text(
                text = model.subline,
                style = OrType.Caption,
                color = OrColors.OnSurfaceMuted,
                textAlign = TextAlign.Center,
            )
        }
        return
    }

    val isNewBest = model.kind == FtpFinishKind.NewBest
    val isBaseline = model.kind == FtpFinishKind.FirstBaseline
    val borderColor = when (model.kind) {
        FtpFinishKind.NewBest -> OrColors.Success.copy(alpha = 0.65f)
        FtpFinishKind.FirstBaseline -> CrownGold.copy(alpha = 0.55f)
        else -> ResultCardBorder
    }
    val eyebrowColor = when (model.kind) {
        FtpFinishKind.NewBest -> OrColors.Success
        FtpFinishKind.FirstBaseline -> CrownGold
        else -> OrColors.Accent
    }

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        if (isNewBest) {
            MiniFtpFireworks(
                clockSec = { clock.floatValue },
                modifier = Modifier.fillMaxSize(),
            )
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier
                .widthIn(min = 340.dp, max = 430.dp)
                .graphicsLayer {
                    val enter = (clock.floatValue / 0.32f).coerceIn(0f, 1f)
                    val eased = 1f - (1f - enter).pow(3)
                    alpha = eased
                    val sc = lerp(0.92f, 1f, eased)
                    scaleX = sc
                    scaleY = sc
                }
                .clip(ResultCardShape)
                .background(ResultCardSurface)
                .border(if (isNewBest || isBaseline) 1.5.dp else 1.dp, borderColor, ResultCardShape)
                .padding(horizontal = OrSpacing.xl, vertical = OrSpacing.sm + 4.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(OrSpacing.sm),
            ) {
                if (isNewBest) {
                    Crown(
                        modifier = Modifier
                            .size(26.dp, 20.dp)
                            .graphicsLayer {
                                val pop = ((clock.floatValue - MINI_BURST_START_SEC) / 0.25f).coerceIn(0f, 1f)
                                val sc = if (pop <= 0f) 0.01f else lerp(0.6f, 1f, 1f - (1f - pop).pow(3))
                                scaleX = sc
                                scaleY = sc
                                alpha = pop
                            },
                    )
                }
                OrEyebrow(text = model.eyebrow, color = eyebrowColor)
            }

            val targetFtp = model.derivedFtp ?: 0
            val shownFtp by remember(model) {
                derivedStateOf {
                    if (isNewBest && model.previousFtp != null) {
                        val frac = ((clock.floatValue - COUNT_UP_START_SEC) / (COUNT_UP_END_SEC - COUNT_UP_START_SEC)).coerceIn(0f, 1f)
                        val eased = 1f - (1f - frac).pow(3)
                        lerp(model.previousFtp.toFloat(), targetFtp.toFloat(), eased).roundToInt()
                    } else {
                        targetFtp
                    }
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(OrSpacing.md),
            ) {
                Text(
                    text = "$shownFtp W",
                    style = OrType.MetricPrimary.copy(
                        fontSize = 48.sp,
                        lineHeight = 52.sp,
                        fontWeight = FontWeight.Bold,
                        fontFeatureSettings = "tnum",
                    ),
                    color = OrColors.OnBackground,
                    maxLines = 1,
                )
                model.deltaChip?.let { chip ->
                    Text(
                        text = chip,
                        style = OrType.Subtitle.copy(fontWeight = FontWeight.Bold),
                        color = OrColors.OnAccent,
                        maxLines = 1,
                        modifier = Modifier
                            .graphicsLayer {
                                val pop = ((clock.floatValue - MINI_BURST_START_SEC) / 0.22f).coerceIn(0f, 1f)
                                alpha = pop
                                val sc = lerp(0.8f, 1f, pop)
                                scaleX = sc
                                scaleY = sc
                            }
                            .clip(OrShapes.Pill)
                            .background(OrColors.Success)
                            .padding(horizontal = OrSpacing.md, vertical = OrSpacing.xs),
                    )
                }
            }

            Text(
                text = model.subline,
                style = OrType.Body,
                color = OrColors.OnBackground.copy(alpha = 0.90f),
                textAlign = TextAlign.Center,
                maxLines = 2,
            )
            Text(
                text = "Cooldown · easy spin",
                style = OrType.Body.copy(fontSize = 15.sp, lineHeight = 19.sp),
                color = OrColors.OnBackground.copy(alpha = 0.72f),
                maxLines = 1,
            )
        }
    }
}

private data class MiniSpark(val dirX: Float, val dirY: Float, val reachFrac: Float, val gold: Boolean)

private val MiniLeftSparks: List<MiniSpark> = buildMiniSparks(seed = 17, count = 16)
private val MiniRightSparks: List<MiniSpark> = buildMiniSparks(seed = 43, count = 16)

private fun buildMiniSparks(seed: Int, count: Int): List<MiniSpark> {
    val random = Random(seed)
    return List(count) { i ->
        val angle = (i + random.nextFloat() * 0.55f) / count * 2f * PI.toFloat()
        val reach = if (i % 3 == 0) 0.45f + random.nextFloat() * 0.25f else 0.78f + random.nextFloat() * 0.22f
        MiniSpark(cos(angle), sin(angle), reach, gold = i % 2 == 0)
    }
}

/**
 * Pure burst layout helper so narrow stages (e.g. with Music + Race strip open) never throw or
 * overlap the card. Returns the horizontal offset from center in px, or `null` when too narrow.
 */
internal fun miniFireworksOffsetPx(widthPx: Float, reachPx: Float, minOffsetPx: Float): Float? {
    val maxOffset = widthPx * 0.5f - reachPx
    if (maxOffset < minOffsetPx) return null
    return (widthPx * 0.37f).coerceIn(minOffsetPx, maxOffset)
}

/**
 * Lightweight 30 fps gold & green celebration burst (2 symmetric flanking bursts × 16 sparks)
 * drawn strictly inside the celebration zone with zero per-frame heap allocations.
 */
@Composable
private fun MiniFtpFireworks(
    clockSec: () -> Float,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.clipToBounds()) {
        val now = clockSec()
        val reachPx = (size.height * 0.38f).coerceAtMost(74.dp.toPx())
        val minOffsetPx = 212.dp.toPx()
        val offsetX = miniFireworksOffsetPx(size.width, reachPx, minOffsetPx) ?: return@Canvas

        val gravityPx = 20.dp.toPx()
        val dotRadiusPx = 3.5.dp.toPx()
        val lineStrokePx = 2.dp.toPx()
        val centerX = size.width * 0.5f
        val originY = size.height * 0.48f

        fun drawMiniBurst(sparks: List<MiniSpark>, startSec: Float, originX: Float) {
            val age = (now - startSec) / MINI_BURST_DURATION_SEC
            if (age !in 0f..1f) return
            val travel = 1f - (1f - age).pow(2.5f)
            val alpha = (1f - age).pow(1.4f).coerceIn(0f, 1f)
            val drop = gravityPx * age * age
            val dotR = dotRadiusPx * (1f - 0.4f * age)
            for (i in sparks.indices) {
                val sp = sparks[i]
                val dist = reachPx * sp.reachFrac * travel
                val tailDist = dist * 0.72f
                val headX = originX + sp.dirX * dist
                val headY = originY + sp.dirY * dist + drop
                val tailX = originX + sp.dirX * tailDist
                val tailY = originY + sp.dirY * tailDist + drop * 0.7f
                val baseColor = if (sp.gold) CrownGold else OrColors.Success
                drawLine(
                    color = baseColor.copy(alpha = alpha * 0.65f),
                    start = Offset(tailX, tailY),
                    end = Offset(headX, headY),
                    strokeWidth = lineStrokePx,
                    cap = StrokeCap.Round,
                )
                drawCircle(
                    color = baseColor.copy(alpha = alpha),
                    radius = dotR,
                    center = Offset(headX, headY),
                )
            }
        }

        // Gentle 60 ms stagger keeps motion organic while both bursts open symmetrically on frame.
        drawMiniBurst(MiniLeftSparks, MINI_BURST_START_SEC, centerX - offsetX)
        drawMiniBurst(MiniRightSparks, MINI_BURST_START_SEC + 0.06f, centerX + offsetX)
    }
}
