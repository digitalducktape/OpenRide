package dev.digitalducktape.openride.ui.ride

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.digitalducktape.openride.core.ride.FtpTestLiveState
import dev.digitalducktape.openride.core.ride.FtpTestPhase
import dev.digitalducktape.openride.core.ride.FtpTestWorkout
import dev.digitalducktape.openride.ui.designsystem.OrColors
import dev.digitalducktape.openride.ui.designsystem.OrSpacing
import dev.digitalducktape.openride.ui.designsystem.OrType
import dev.digitalducktape.openride.ui.designsystem.component.OrEyebrow
import kotlinx.coroutines.delay

/** Glare-legible accent color for each progressive FTP test coaching phase. */
internal fun ftpPhaseColor(phase: FtpTestPhase): Color = when (phase) {
    FtpTestPhase.SETTLE_IN -> Color(0xFF5DA9FF)
    FtpTestPhase.HOLD_STEADY -> Color(0xFF2DD4BF)
    FtpTestPhase.HALFWAY -> OrColors.Success
    FtpTestPhase.DIG_IN -> OrColors.Warning
    FtpTestPhase.FINAL_PUSH -> Color(0xFFFF4D6A)
}

/** Pure formatting and band-color helpers for the scored 20-minute FTP test HUD. */
object FtpTestHudLabels {
    /** ±4% around target counts as "on track". */
    private const val BAND_TOLERANCE = 0.04

    enum class BandStatus { NoTarget, Below, OnTrack, Above }

    fun bandStatus(watts: Int, targetWatts: Int?): BandStatus {
        val target = targetWatts?.takeIf { it > 0 } ?: return BandStatus.NoTarget
        val ratio = watts.toDouble() / target.toDouble()
        return when {
            ratio < 1.0 - BAND_TOLERANCE -> BandStatus.Below
            ratio > 1.0 + BAND_TOLERANCE -> BandStatus.Above
            else -> BandStatus.OnTrack
        }
    }

    fun targetStatusLine(avgWatts: Int, targetWatts: Int?): String {
        val target = targetWatts?.takeIf { it > 0 } ?: return "Baseline test · steady 8/10 effort"
        val status = when (bandStatus(avgWatts, target)) {
            BandStatus.OnTrack -> "on track"
            BandStatus.Above -> "above target"
            BandStatus.Below -> "below target"
            BandStatus.NoTarget -> ""
        }
        return "Target $target W · $status"
    }

    fun projectedFtpLine(live: FtpTestLiveState): String {
        val projected = live.projectedFtpWatts
        if (projected == null) {
            val unlockMin = FtpTestWorkout.PROJECTED_FTP_UNLOCK_SEC / 60
            return "Projected FTP shows after $unlockMin:00"
        }
        val current = live.currentProfileFtp?.takeIf { it > 0 }
        return if (current != null) {
            val delta = projected - current
            val deltaText = when {
                delta > 0 -> "+$delta W"
                delta < 0 -> "$delta W"
                else -> "even"
            }
            "Est. FTP ≈ $projected W ($deltaText)"
        } else {
            "Est. FTP ≈ $projected W"
        }
    }

    /** Warning headline + subline that temporarily replaces the coaching cue in the same top slot. */
    fun warningCue(live: FtpTestLiveState): Pair<String, String>? = when {
        live.manualPauseExceeded -> "PAUSED OVER 15 S" to "Ride will save without an FTP score"
        live.tooHotWarningActive -> "EASE BACK SLIGHTLY" to "Running hot for the opening 5 min"
        else -> null
    }

    fun bannerText(live: FtpTestLiveState): Pair<String, Boolean> = when {
        live.manualPauseExceeded -> "Paused over 15 s — ride will save without an FTP score" to true
        live.tooHotWarningActive -> "Slightly hot for the opening 5 min — ease back to pace for 20 min" to true
        else -> live.pacingPrompt to false
    }
}

private val CuePillShape = RoundedCornerShape(16.dp)

/**
 * Focused center stage rendered during the 20-minute scored block of an FTP test:
 * - Prominent coaching cue headline (or final-60 s red countdown takeover / warning) ABOVE the
 *   numbers, sharing the top slot cleanly with `3-2-1-GO!` via [hideTopCue] so they never overlap.
 * - Big TEST AVG watts (what gets scored) baseline-aligned beside 3-second smoothed NOW watts.
 * - Projected FTP after minute 5 and concise cadence / resistance / HR readouts below.
 */
@Composable
internal fun FtpTestScoredStage(
    uiState: InRideUiState,
    live: FtpTestLiveState,
    hideTopCue: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val nowBand = FtpTestHudLabels.bandStatus(live.live3sWatts, live.targetWatts)
    val nowColor: Color = when (nowBand) {
        FtpTestHudLabels.BandStatus.OnTrack -> OrColors.Success
        FtpTestHudLabels.BandStatus.Above -> OrColors.Warning
        FtpTestHudLabels.BandStatus.Below -> OrColors.OnBackground
        FtpTestHudLabels.BandStatus.NoTarget -> OrColors.OnBackground
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(OrSpacing.xs),
    ) {
        // Reserve a fixed top slot so TEST AVG / NOW never jump when 3-2-1-GO! hands off to SETTLE IN.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(76.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (!hideTopCue) {
                FtpTopCueSlot(live = live)
            }
        }

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(OrSpacing.xs),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(OrSpacing.xl),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    OrEyebrow(text = "Test Avg (W)", color = OrColors.Accent)
                }
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    OrEyebrow(text = "Now · 3s avg (W)")
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(OrSpacing.xl),
            ) {
                Text(
                    text = live.scoredAvgWatts.toString(),
                    style = OrType.MetricHero,
                    color = OrColors.OnBackground,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    modifier = Modifier.weight(1f).alignByBaseline(),
                )
                Text(
                    text = live.live3sWatts.toString(),
                    style = OrType.MetricHero.copy(fontSize = 96.sp, lineHeight = 104.sp),
                    color = nowColor,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    modifier = Modifier.weight(1f).alignByBaseline(),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(OrSpacing.xl),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Text(
                        text = FtpTestHudLabels.targetStatusLine(live.scoredAvgWatts, live.targetWatts),
                        style = OrType.Body,
                        color = OrColors.OnBackground.copy(alpha = 0.85f),
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                    )
                }
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Text(
                        text = FtpTestHudLabels.projectedFtpLine(live),
                        style = OrType.Body,
                        color = if (live.projectedFtpWatts != null) OrColors.OnBackground.copy(alpha = 0.85f) else OrColors.OnSurfaceMuted,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun FtpTopCueSlot(live: FtpTestLiveState) {
    val warning = FtpTestHudLabels.warningCue(live)
    if (warning != null) {
        val (headline, subline) = warning
        val warnColor = if (live.manualPauseExceeded) Color(0xFFFF4D6A) else OrColors.Warning
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .clip(CuePillShape)
                .background(warnColor)
                .padding(horizontal = OrSpacing.xl, vertical = OrSpacing.sm + 2.dp),
        ) {
            Text(
                text = "⚠ $headline",
                fontSize = 26.sp,
                lineHeight = 30.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 1.sp,
                color = OrColors.OnAccent,
                maxLines = 1,
            )
            Text(
                text = subline,
                fontSize = 17.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.SemiBold,
                color = OrColors.OnAccent.copy(alpha = 0.85f),
                maxLines = 1,
            )
        }
        return
    }

    // Final-60 s takeover: bold red countdown with a pulse on the last 10 seconds.
    if (live.inFinalMinute) {
        val finalRed = ftpPhaseColor(FtpTestPhase.FINAL_PUSH)
        val pulseScale = remember { Animatable(1f) }
        LaunchedEffect(live.scoredRemainingSec) {
            if (live.scoredRemainingSec in 1..10) {
                pulseScale.snapTo(1.10f)
                pulseScale.animateTo(1f, animationSpec = spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMedium))
            } else {
                pulseScale.snapTo(1f)
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(OrSpacing.lg),
            modifier = Modifier
                .clip(CuePillShape)
                .background(finalRed.copy(alpha = 0.14f))
                .border(2.dp, finalRed, CuePillShape)
                .padding(horizontal = OrSpacing.xl, vertical = OrSpacing.sm),
        ) {
            Column(horizontalAlignment = Alignment.End) {
                OrEyebrow("Final push", color = finalRed)
                Text(
                    text = "everything you've got",
                    fontSize = 17.sp,
                    color = OrColors.OnBackground.copy(alpha = 0.80f),
                    maxLines = 1,
                )
            }
            Text(
                text = IntervalLabels.countdown(live.scoredRemainingSec),
                color = finalRed,
                style = OrType.MetricTimer.copy(
                    fontSize = 62.sp,
                    lineHeight = 64.sp,
                    fontWeight = FontWeight.Black,
                ),
                maxLines = 1,
                modifier = Modifier.graphicsLayer {
                    scaleX = pulseScale.value
                    scaleY = pulseScale.value
                },
            )
        }
        return
    }

    // Progressive coaching phase headline with unmistakable ~2.5 s solid-fill pop on phase change.
    val phase = live.phase
    var lastFlashedPhase by remember { mutableStateOf<FtpTestPhase?>(null) }
    var filledFlash by remember { mutableStateOf(false) }
    val popScale = remember { Animatable(1f) }

    LaunchedEffect(phase) {
        if (lastFlashedPhase != null && lastFlashedPhase != phase) {
            filledFlash = true
            popScale.snapTo(1f)
            popScale.animateTo(1.06f, animationSpec = spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMediumLow))
            popScale.animateTo(1f, animationSpec = spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessLow))
            delay(1_100L)
            filledFlash = false
        }
        lastFlashedPhase = phase
    }

    val fillAlpha by animateFloatAsState(
        targetValue = if (filledFlash) 1f else 0.08f,
        animationSpec = tween(durationMillis = if (filledFlash) 220 else 800),
        label = "ftp-cue-fill",
    )
    val headlineColor by animateColorAsState(
        targetValue = if (filledFlash) OrColors.OnAccent else OrColors.OnBackground,
        animationSpec = tween(durationMillis = if (filledFlash) 180 else 600),
        label = "ftp-cue-headline-color",
    )
    val sublineColor by animateColorAsState(
        targetValue = if (filledFlash) OrColors.OnAccent.copy(alpha = 0.85f) else OrColors.OnBackground.copy(alpha = 0.72f),
        animationSpec = tween(durationMillis = if (filledFlash) 180 else 600),
        label = "ftp-cue-subline-color",
    )

    AnimatedContent(
        targetState = phase,
        transitionSpec = {
            (slideInVertically(tween(240)) { it / 2 } + fadeIn(tween(240))) togetherWith
                (slideOutVertically(tween(200)) { -it / 2 } + fadeOut(tween(200)))
        },
        label = "ftp-phase-headline",
    ) { shownPhase ->
        val phaseAccent = ftpPhaseColor(shownPhase)
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .graphicsLayer {
                    scaleX = popScale.value
                    scaleY = popScale.value
                }
                .clip(CuePillShape)
                .background(phaseAccent.copy(alpha = fillAlpha))
                .border(2.dp, phaseAccent, CuePillShape)
                // Exactly fills the 76 dp slot; any taller and it clips the second line.
                .padding(horizontal = OrSpacing.xl, vertical = OrSpacing.sm),
        ) {
            Text(
                text = shownPhase.headline,
                fontSize = 34.sp,
                lineHeight = 38.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 1.5.sp,
                color = headlineColor,
                textAlign = TextAlign.Center,
                maxLines = 1,
            )
            Text(
                text = shownPhase.subline,
                fontSize = 18.sp,
                lineHeight = 22.sp,
                color = sublineColor,
                textAlign = TextAlign.Center,
                maxLines = 1,
            )
        }
    }
}
