package dev.digitalducktape.openride.ui.ride

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import dev.digitalducktape.openride.core.ride.FtpTestWorkout
import dev.digitalducktape.openride.core.ride.GuidedAudioPrefs
import dev.digitalducktape.openride.core.ride.GuidedTonePlayer
import dev.digitalducktape.openride.core.ride.GuidedWorkout
import dev.digitalducktape.openride.core.ride.IntervalCue
import dev.digitalducktape.openride.core.ride.IntervalKind
import dev.digitalducktape.openride.core.ride.IntervalSegment
import dev.digitalducktape.openride.core.ride.IntervalWorkout
import dev.digitalducktape.openride.core.ride.RideGoal
import dev.digitalducktape.openride.core.ride.RideSessionState
import dev.digitalducktape.openride.ui.common.TimeFormat
import dev.digitalducktape.openride.ui.designsystem.OrColors
import dev.digitalducktape.openride.ui.designsystem.OrHeartRateZoneColors
import dev.digitalducktape.openride.ui.designsystem.OrIcons
import dev.digitalducktape.openride.ui.designsystem.OrShapes
import dev.digitalducktape.openride.ui.designsystem.OrSpacing
import dev.digitalducktape.openride.ui.designsystem.OrType
import dev.digitalducktape.openride.ui.designsystem.component.OrChip
import dev.digitalducktape.openride.ui.designsystem.component.OrEyebrow
import dev.digitalducktape.openride.ui.designsystem.component.OrSecondaryButton
import kotlinx.coroutines.launch

/** The guided workout's text, kept out of the composables so it's plain-JUnit testable. */
object IntervalLabels {
    /** "3:07", "0:42": what's left of a segment. */
    fun countdown(sec: Int): String = "%d:%02d".format(sec / 60, sec % 60)

    /** "4 min", "30 s", "1:30": a segment's length. */
    fun length(sec: Int): String = when {
        sec < 60 -> "$sec s"
        sec % 60 == 0 -> "${sec / 60} min"
        else -> countdown(sec)
    }

    /** "Hard 2 of 4", "Warm-up", "20-min FTP test". */
    fun name(segment: IntervalSegment, workout: GuidedWorkout): String = workout.segmentTitle(segment)

    fun next(segment: IntervalSegment?): String =
        segment?.let { "Next: ${it.displayLabel} · ${length(it.durationSec)}" } ?: "Last part"

    /** Focal effort cue shown in the centered pill above the ride metrics. */
    fun effortCue(segment: IntervalSegment): String = segment.effortCue ?: when (segment.kind) {
        IntervalKind.WarmUp -> "4–5 / 10 · Easy, building"
        IntervalKind.Hard -> "8–9 / 10 · Hard"
        IntervalKind.Recovery -> "2–3 / 10 · Easy"
        IntervalKind.Cooldown -> "Easy spin"
        IntervalKind.Scored -> "All-out steady"
    }

    /** Clean top-left subline describing what follows (no duplicate effort text). */
    fun nextLine(cue: IntervalCue, workout: GuidedWorkout): String {
        if (cue.segment.scored) return "Best steady effort you can hold"
        val next = cue.next ?: return if (workout is FtpTestWorkout) "Ride complete next" else "Last part"
        if (next.scored) return "Next: 20-min FTP test"
        if (cue.segment.kind == IntervalKind.Cooldown && next.kind == IntervalKind.Cooldown) {
            return "Next: ${next.displayLabel}"
        }
        return "Next: ${length(next.durationSec)} ${next.displayLabel.lowercase()}"
    }

    /** "Effort 8–9 / 10, then 3 min recovery": what this part asks for and what follows it. */
    fun ask(cue: IntervalCue): String {
        val kind = cue.segment.kind
        val effort = if (kind.effort.first().isDigit()) "Effort ${kind.effort}" else kind.effort
        if (cue.segment.scored && cue.remainingSec > GuidedWorkout.FINAL_MINUTE_SEC) return effort
        return effort + (cue.next?.let { ", then ${length(it.durationSec)} ${it.displayLabel.lowercase()}" } ?: ", last part")
    }

    fun cadence(range: IntRange): String = "${range.first}–${range.last}"

    /** Header status replacing `● Recording` during an FTP test so scoring state is unmistakable. */
    data class HeaderStatus(val text: String, val tone: HeaderStatusTone)

    enum class HeaderStatusTone { Muted, Warning, Success }

    fun ftpHeaderStatus(uiState: InRideUiState): HeaderStatus? {
        val test = (uiState.goal as? RideGoal.FtpTest)?.workout ?: return null
        if (uiState.isPaused) {
            return HeaderStatus("❚❚ Paused", HeaderStatusTone.Warning)
        }
        val live = uiState.ftpTestLive
        if (live?.inScoredBlock == true) {
            return HeaderStatus("● Measuring FTP", HeaderStatusTone.Warning)
        }
        val scored = test.scoredSegment
        val pos = uiState.intervalPositionSec
        if (scored != null && pos < scored.startSec) {
            val untilSec = (scored.startSec - pos).coerceAtLeast(1)
            return HeaderStatus("● Test starts in ${TimeFormat.elapsed(untilSec)}", HeaderStatusTone.Muted)
        }
        val completed = live?.completedOutcome
        val derived = completed?.derivedFtpWatts
        return if (derived != null) {
            val prev = live.currentProfileFtp?.takeIf { it > 0 }
            val delta = prev?.let { derived - it }?.takeIf { it > 0 }?.let { " (+$it)" }.orEmpty()
            HeaderStatus("✓ Test done · FTP $derived W$delta", HeaderStatusTone.Success)
        } else {
            HeaderStatus("✓ Test done · Not scored", HeaderStatusTone.Muted)
        }
    }

    /** "4 × 4 min", for Home's goal button. */
    fun short(workout: IntervalWorkout): String = "${workout.rounds} × ${length(workout.hardSec)}"

    /** "4 × 4 min intervals · 45 min" or "20 min FTP test · 39 min". */
    fun summary(workout: GuidedWorkout): String = workout.summaryLabel

    /** "Hard 2 of 4 · 3:07 left", or null without a workout or once it's complete. */
    fun left(ride: InRideUiState): String? {
        val workout = ride.guidedWorkout ?: return null
        return ride.intervalCue?.let { "${name(it.segment, workout)} · ${countdown(it.remainingSec)} left" }
    }

    fun cadence(kind: IntervalKind): String = "${kind.cadence.first}–${kind.cadence.last}"

    /** The one-line version for the class player's narrow side strip: "HARD 3:07". */
    fun strip(ride: InRideUiState): String? {
        ride.guidedWorkout ?: return null
        val cue = ride.intervalCue ?: return "WORKOUT DONE"
        return "${cue.segment.displayLabel.uppercase()} ${countdown(cue.remainingSec)}"
    }
}

/** Colours for large numerals and bars, from the design system's verified ramp. */
fun intervalColor(kind: IntervalKind): Color = when (kind) {
    IntervalKind.WarmUp, IntervalKind.Cooldown -> OrHeartRateZoneColors[1]
    IntervalKind.Hard -> OrHeartRateZoneColors[4]
    IntervalKind.Recovery -> OrHeartRateZoneColors[2]
    IntervalKind.Scored -> OrHeartRateZoneColors[3]
}

/**
 * Shared Sound / Muted cue selector with live `2 · 1 · GO` beep preview and reactive
 * hardware-volume warning, used by both [dev.digitalducktape.openride.ui.home.IntervalDialog]
 * and [FtpTestStartDialog]. Cancels any in-flight preview on re-tap, mute, or dialog dismissal.
 */
@Composable
internal fun GuidedAudioCueSection(
    leadingContent: @Composable () -> Unit,
    audioPrefs: GuidedAudioPrefs,
    onSetMuted: (Boolean) -> Unit,
    onPreviewSound: (suspend () -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var mediaMuted by remember { mutableStateOf(GuidedTonePlayer.isMediaMuted()) }

    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                mediaMuted = GuidedTonePlayer.isMediaMuted()
            }
        }
        val registered = runCatching {
            ContextCompat.registerReceiver(
                context,
                receiver,
                IntentFilter("android.media.VOLUME_CHANGED_ACTION"),
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            true
        }.getOrDefault(false)
        onDispose {
            GuidedTonePlayer.cancelPreview()
            if (registered) runCatching { context.unregisterReceiver(receiver) }
        }
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            leadingContent()
            Row(horizontalArrangement = Arrangement.spacedBy(OrSpacing.xs)) {
                OrChip(
                    text = "Sound",
                    selected = !audioPrefs.muted,
                    onClick = {
                        if (audioPrefs.muted) onSetMuted(false)
                        mediaMuted = GuidedTonePlayer.isMediaMuted()
                        onPreviewSound?.let { preview -> scope.launch { preview() } }
                    },
                )
                OrChip(
                    text = "Muted",
                    selected = audioPrefs.muted,
                    onClick = {
                        GuidedTonePlayer.cancelPreview()
                        if (!audioPrefs.muted) onSetMuted(true)
                    },
                )
            }
        }
        if (!audioPrefs.muted && mediaMuted) {
            Text(
                text = "Media volume is muted — turn up bike volume to hear cues.",
                style = OrType.Caption,
                color = OrColors.Warning,
                modifier = Modifier.padding(top = OrSpacing.xs),
            )
        }
    }
}

/**
 * Shared recording status indicator for Just Ride and Guided workouts: steady green while saving
 * samples, amber when paused (never gray and never flashing).
 */
@Composable
internal fun RecordingIndicator(
    isPaused: Boolean,
    modifier: Modifier = Modifier,
    ftpStatus: IntervalLabels.HeaderStatus? = null,
) {
    if (ftpStatus != null) {
        val color = when (ftpStatus.tone) {
            IntervalLabels.HeaderStatusTone.Muted -> OrColors.OnSurfaceMuted
            IntervalLabels.HeaderStatusTone.Warning -> OrColors.Warning
            IntervalLabels.HeaderStatusTone.Success -> OrColors.Success
        }
        OrEyebrow(ftpStatus.text, color = color, modifier = modifier)
    } else if (isPaused) {
        OrEyebrow("❚❚ Paused", color = OrColors.Warning, modifier = modifier)
    } else {
        OrEyebrow("● Recording", color = OrColors.Success, modifier = modifier)
    }
}

private val EffortCuePillShape = RoundedCornerShape(16.dp)

/** Final-seconds window where the countdown accents in the segment's color as a transition warning. */
internal const val TIMER_ACCENT_WINDOW_SEC = 5

/**
 * Prominent centered effort target pill rendered above Cadence / Output / Resistance for all
 * non-scored guided segments (Intervals + FTP warm-up/openers/settle/cooldown) so the rider's
 * target effort is a focal point rather than buried in the top-left corner.
 */
@Composable
internal fun GuidedEffortCuePill(
    cue: IntervalCue,
    modifier: Modifier = Modifier,
) {
    val popScale = remember { Animatable(1f) }
    var lastSegIndex by remember { mutableStateOf<Int?>(null) }

    LaunchedEffect(cue.index) {
        if (lastSegIndex != null && lastSegIndex != cue.index) {
            popScale.snapTo(1f)
            popScale.animateTo(1.06f, animationSpec = spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMedium))
            popScale.animateTo(1f, animationSpec = spring(dampingRatio = 0.75f, stiffness = Spring.StiffnessLow))
        }
        lastSegIndex = cue.index
    }

    AnimatedContent(
        targetState = cue.segment,
        transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(160)) },
        label = "guided-effort-cue",
        modifier = modifier,
    ) { seg ->
        val accent = intervalColor(seg.kind)
        val raw = IntervalLabels.effortCue(seg)
        val parts = raw.split(" · ", limit = 2)
        val primary = parts[0]
        val secondary = parts.getOrNull(1)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(OrSpacing.sm),
            modifier = Modifier
                .graphicsLayer {
                    scaleX = popScale.value
                    scaleY = popScale.value
                }
                .clip(EffortCuePillShape)
                .background(accent.copy(alpha = 0.18f))
                .border(2.dp, accent, EffortCuePillShape)
                .padding(horizontal = OrSpacing.xl, vertical = OrSpacing.sm + 2.dp),
        ) {
            Text(
                text = primary,
                fontSize = 28.sp,
                lineHeight = 32.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 0.5.sp,
                color = OrColors.OnBackground,
                maxLines = 1,
            )
            if (!secondary.isNullOrBlank()) {
                Text(
                    text = "·",
                    fontSize = 24.sp,
                    lineHeight = 28.sp,
                    fontWeight = FontWeight.Bold,
                    color = accent.copy(alpha = 0.75f),
                    maxLines = 1,
                )
                Text(
                    text = secondary,
                    fontSize = 24.sp,
                    lineHeight = 28.sp,
                    fontWeight = FontWeight.Bold,
                    color = accent,
                    maxLines = 1,
                )
            }
        }
    }
}

/** A guided workout in the timer's place: what's left of this part, what follows, total/remaining workout time, and status. */
@Composable
internal fun IntervalHeader(uiState: InRideUiState, cue: IntervalCue, countdownShown: Boolean = false) {
    val workout = uiState.guidedWorkout ?: return
    val totalLeftSec = (workout.totalSec - uiState.intervalPositionSec).coerceAtLeast(0)
    val ftpStatus = IntervalLabels.ftpHeaderStatus(uiState)
    val timerColor = if (cue.remainingSec in 1..TIMER_ACCENT_WINDOW_SEC) {
        intervalColor(cue.segment.kind)
    } else {
        OrColors.OnBackground
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrSpacing.lg)) {
        Text(IntervalLabels.countdown(cue.remainingSec), style = OrType.MetricPrimary, color = timerColor, maxLines = 1)
        Column {
            Text(IntervalLabels.name(cue.segment, workout), style = OrType.ScreenTitle, color = OrColors.OnBackground, maxLines = 1)
            Text(
                text = IntervalLabels.nextLine(cue, workout),
                style = OrType.Body,
                color = OrColors.OnBackground.copy(alpha = 0.85f),
                maxLines = 1,
            )
            Row(Modifier.padding(top = OrSpacing.xs), Arrangement.spacedBy(OrSpacing.sm)) {
                OrEyebrow("Elapsed ${TimeFormat.elapsed(uiState.elapsedSec)}", modifier = Modifier.alignByBaseline())
                OrEyebrow("· ${TimeFormat.elapsed(totalLeftSec)} left", modifier = Modifier.alignByBaseline())
                // An FTP test's status reaches the middle of the screen, where 3-2-1 and GO! are drawn.
                val roomForStatus = ftpStatus == null || !countdownShown
                if (roomForStatus && (uiState.sessionState == RideSessionState.Active || uiState.autoPaused)) {
                    RecordingIndicator(
                        isPaused = uiState.isPaused,
                        ftpStatus = ftpStatus,
                        modifier = Modifier.alignByBaseline(),
                    )
                }
            }
        }
    }
}

/**
 * Steps through the workout's parts from the right pocket of the zone-box row (right above the
 * interval blocks, well away from End and across the screen from music). An `INTERVAL` eyebrow
 * labels the pair while directional chevrons (`‹` / `›`, or a finish flag on the final FTP
 * cooldown step) keep them visually distinct from music transport (`▶|`).
 */
@Composable
internal fun IntervalSkipButtons(
    onSkip: (forward: Boolean) -> Unit,
    modifier: Modifier = Modifier,
    backLabel: String = "Prev",
    backDescription: String = "Previous interval",
    backEnabled: Boolean = true,
    showNext: Boolean = true,
    nextLabel: String = "Next",
    nextDescription: String = "Next interval",
    nextEnabled: Boolean = true,
    isFinishAction: Boolean = false,
) {
    val padding = PaddingValues(horizontal = 12.dp)
    val buttonWidth = 140.dp
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(0.dp),
    ) {
        OrEyebrow("Interval")
        Row(horizontalArrangement = Arrangement.spacedBy(OrSpacing.md)) {
            OrSecondaryButton(
                text = backLabel,
                icon = OrIcons.ChevronLeft,
                enabled = backEnabled,
                contentPadding = padding,
                modifier = Modifier
                    .width(buttonWidth)
                    .semantics { contentDescription = backDescription },
                onClick = { onSkip(false) },
            )
            if (showNext) {
                OrSecondaryButton(
                    text = nextLabel,
                    trailingIcon = if (isFinishAction) OrIcons.Flag else OrIcons.Chevron,
                    enabled = nextEnabled,
                    contentPadding = padding,
                    modifier = Modifier
                        .width(buttonWidth)
                        .semantics { contentDescription = nextDescription },
                    onClick = { onSkip(true) },
                )
            }
        }
    }
}

/**
 * The cadence to aim for, under the rider's own, in the shape of the power zone beside it: the range in a
 * pill, then where the rider is against it. A tick as well as green while they are in range.
 */
@Composable
internal fun CadenceTarget(kind: IntervalKind, cadenceRpm: Int) {
    val inRange = cadenceRpm in kind.cadence
    Text(
        (if (inRange) "✓ " else "Aim for ") + IntervalLabels.cadence(kind),
        style = OrType.Subtitle,
        color = if (inRange) OrColors.Success else OrColors.OnBackground,
        maxLines = 1,
        modifier = Modifier.background(OrColors.Surface, OrShapes.Pill).padding(horizontal = OrSpacing.md, vertical = OrSpacing.sm),
    )
    val at by animateFloatAsState(CadenceScale.at(cadenceRpm), label = "cadence")
    Canvas(Modifier.padding(top = OrSpacing.sm).width(176.dp).height(12.dp)) {
        val bar = 6.dp.toPx()
        val top = (size.height - bar) / 2
        val round = CornerRadius(bar / 2)
        drawRoundRect(OrColors.Outline, Offset(0f, top), Size(size.width, bar), round)
        val from = CadenceScale.at(kind.cadence.first) * size.width
        val to = CadenceScale.at(kind.cadence.last) * size.width
        drawRoundRect(OrColors.Success, Offset(from, top), Size(to - from, bar), round)
        val marker = 3.dp.toPx()
        drawRoundRect(Color.White, Offset(at * (size.width - marker), 0f), Size(marker, size.height), CornerRadius(marker / 2))
    }
}

/** Where a cadence sits along the target's bar, 0 to 1. */
internal object CadenceScale {
    private const val LOW = 60
    private const val HIGH = 120
    fun at(rpm: Int): Float = ((rpm - LOW).toFloat() / (HIGH - LOW)).coerceIn(0f, 1f)
}
