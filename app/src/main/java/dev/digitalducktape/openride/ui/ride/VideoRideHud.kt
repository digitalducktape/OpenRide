package dev.digitalducktape.openride.ui.ride

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.launch
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.digitalducktape.openride.core.ride.ClassPlayback.Companion.MAX_POSITION_AGE_SEC
import dev.digitalducktape.openride.core.ride.HeartRateZone
import dev.digitalducktape.openride.core.ride.KCAL_PER_KJ
import dev.digitalducktape.openride.core.ride.PowerZone
import dev.digitalducktape.openride.core.ride.RaceStandings
import dev.digitalducktape.openride.core.ride.Racer
import dev.digitalducktape.openride.core.ride.RideGoal
import dev.digitalducktape.openride.core.sensor.ConnectionState
import dev.digitalducktape.openride.ui.common.TimeFormat
import dev.digitalducktape.openride.ui.designsystem.OrColors
import dev.digitalducktape.openride.ui.designsystem.OrIcons
import dev.digitalducktape.openride.ui.designsystem.OrShapes
import dev.digitalducktape.openride.ui.designsystem.OrSize
import dev.digitalducktape.openride.ui.designsystem.OrSpacing
import dev.digitalducktape.openride.ui.designsystem.OrType
import dev.digitalducktape.openride.ui.designsystem.hrZoneColor
import dev.digitalducktape.openride.ui.designsystem.zoneColor
import dev.digitalducktape.openride.ui.designsystem.zoneNumeralColor
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlin.math.roundToInt

/**
 * Display state for the permanent Heart Rate slot in [RideMetricsDock].
 *
 * Keeping the slot fixed avoids horizontal layout jumps if an Apple Watch / DirCon bridge or
 * BLE strap connects mid-ride.
 */
sealed interface VideoHrDisplay {
    /** No BLE strap paired and no local HR bridge active. */
    data object Off : VideoHrDisplay

    /** A paired strap (or connecting source) has not sent its first valid BPM yet. */
    data object Waiting : VideoHrDisplay

    /** Live heart-rate sample is flowing. */
    data class Live(val bpm: Int) : VideoHrDisplay

    /** Previously live source dropped or went stale. */
    data object Lost : VideoHrDisplay
}

/** Centered non-blocking ride status notice rendered inside [RideMetricsDock] (or the video hidden-HUD footer strip). */
data class VideoDockNotice(
    val status: String,
    val instruction: String? = null,
)

/** Pure formatting & state helpers for the compact video-ride HUD (plain-JUnit testable). */
object VideoHudLabels {
    const val DASH = "--"

    fun elapsed(elapsedSec: Int): String = TimeFormat.elapsed(elapsedSec)

    /** True once the clock crosses 1 hour (`H:MM:SS`) so the pillarbox timer scales to fit. */
    fun isLongElapsed(elapsedSec: Int): Boolean = elapsedSec >= 3_600

    /**
     * Remaining seconds in the class video, anchored at the player's last reported position so
     * manual timeline scrubs stay accurate between periodic position updates from the player.
     * Without an update for [MAX_POSITION_AGE_SEC] the video isn't playing (the rider is in another
     * app, or it's buffering), so the countdown waits for it while the ride's clock goes on.
     * Returns `null` for live streams or before the player reports a positive duration.
     */
    fun remainingSec(
        durationSec: Int?,
        anchorVideoSec: Int,
        anchorElapsedSec: Int,
        currentElapsedSec: Int,
    ): Int? {
        if (durationSec == null || durationSec <= 0) return null
        val estimatedPos = (anchorVideoSec + (currentElapsedSec - anchorElapsedSec).coerceIn(0, MAX_POSITION_AGE_SEC))
            .coerceIn(0, durationSec)
        return (durationSec - estimatedPos).coerceAtLeast(0)
    }

    /**
     * A race card's last line, from the rounded kJ on the cards so that the numbers add up. Words and
     * not only colour say who is ahead.
     */
    fun raceGap(race: RaceStandings, rival: Racer): Pair<String, Color> {
        val gap = race.kj.getValue(rival).roundToInt() - race.kj.getValue(Racer.YOU).roundToInt()
        return when {
            gap > 0 -> "$gap to catch" to OrColors.Warning
            gap < 0 -> "+${-gap} ahead" to OrColors.Success
            race.leads(rival) -> "Just ahead" to OrColors.Success
            else -> "Even" to OrColors.OnBackground
        }
    }

    fun goalLabel(goal: RideGoal): String? = when (goal) {
        is RideGoal.Duration -> "GOAL ${TimeFormat.elapsed(goal.targetSec)}"
        is RideGoal.Output -> "GOAL %.0f KJ".format(goal.targetKj)
        is RideGoal.Intervals -> "INTERVALS"
        is RideGoal.FtpTest -> "FTP TEST"
        RideGoal.None -> null
    }

    /** Ride-state notice shown in [RideMetricsDock] (or the video hidden-HUD footer strip). */
    fun dockNotice(uiState: InRideUiState): VideoDockNotice? = when {
        !uiState.sensorsAvailable -> VideoDockNotice("BIKE SENSORS OFFLINE", "Check the tablet cable")
        uiState.autoPaused -> VideoDockNotice("AUTO-PAUSED", "Pedal to resume")
        else -> null
    }

    /** Hidden HUD also needs a manual-pause notice, since its elapsed panel is hidden. */
    fun hiddenHudNotice(uiState: InRideUiState): VideoDockNotice? =
        dockNotice(uiState) ?: if (uiState.isPaused) VideoDockNotice("PAUSED", "Ride time stopped") else null

    /** True when the rider has a paired HR strap or an active/recently-dropped HR bridge. */
    fun showHeartRate(uiState: InRideUiState): Boolean =
        uiState.heartRateTileVisible ||
            uiState.heartRateConnected ||
            uiState.heartRateConnectionState == ConnectionState.Disconnected

    /** Maps [InRideUiState]'s HR fields to the visual states of the dock's HR cell. */
    fun heartRate(uiState: InRideUiState): VideoHrDisplay {
        val bpm = uiState.heartRateBpm
        return when {
            uiState.heartRateConnected && bpm != null -> VideoHrDisplay.Live(bpm)
            uiState.heartRateConnectionState == ConnectionState.Disconnected -> VideoHrDisplay.Lost
            uiState.heartRatePaired || uiState.heartRateConnected -> VideoHrDisplay.Waiting
            else -> VideoHrDisplay.Off
        }
    }

    /** Direction of current reading vs running average, or `null` when offline or equal. */
    fun trend(live: Boolean, current: Int, avg: Int): Boolean? =
        if (!live || current == avg) null else current > avg

    /** Estimated calories burned matching [KCAL_PER_KJ]. */
    fun calories(outputKj: Double): Int =
        (outputKj * KCAL_PER_KJ).roundToInt()

    /** Whole-percent of FTP for the dock's Output header (`OUTPUT · 107% FTP`), capped at 999%. */
    fun percentOfFtp(powerWatts: Int, ftpWatts: Int?): Int? =
        ftpWatts?.takeIf { it > 0 }?.let { ((powerWatts.toDouble() / it.toDouble()) * 100.0).roundToInt().coerceIn(0, 999) }
}

// --- Video HUD typography (derived locally so shared OrType / OrTokensTest floors stay untouched) ---

private val VideoTimerStyle = TextStyle(
    fontSize = 36.sp,
    lineHeight = 40.sp,
    fontWeight = FontWeight.Bold,
    fontFeatureSettings = "tnum",
)
private val VideoTimerLongStyle = TextStyle(
    fontSize = 26.sp,
    lineHeight = 32.sp,
    fontWeight = FontWeight.Bold,
    fontFeatureSettings = "tnum",
)
private val VideoElapsedLabelStyle = TextStyle(
    fontSize = 16.sp,
    lineHeight = 20.sp,
    fontWeight = FontWeight.SemiBold,
    letterSpacing = 1.4.sp,
)
private val VideoRemainingLabelStyle = TextStyle(
    fontSize = 14.sp,
    lineHeight = 18.sp,
    fontWeight = FontWeight.SemiBold,
    letterSpacing = 0.8.sp,
)
private val DockNoFontPadding = PlatformTextStyle(includeFontPadding = false)
private val DockLabelColor = OrColors.OnBackground.copy(alpha = 0.85f)

private val VideoMetricValueStyle = TextStyle(
    fontSize = 48.sp,
    lineHeight = 48.sp,
    fontWeight = FontWeight.Bold,
    fontFeatureSettings = "tnum",
    platformStyle = DockNoFontPadding,
)
/** Bold dock numeral in a narrow cell or with an 8 dp gauge underneath. */
private val VideoMetricValueCompactStyle = TextStyle(
    fontSize = 44.sp,
    lineHeight = 44.sp,
    fontWeight = FontWeight.Bold,
    fontFeatureSettings = "tnum",
    platformStyle = DockNoFontPadding,
)
/** Four-digit sprint wattage (`>= 1000 W`) drops to 40 sp Bold so AVG/BEST flanks stay clear. */
private val VideoMetricValueSprintStyle = TextStyle(
    fontSize = 40.sp,
    lineHeight = 44.sp,
    fontWeight = FontWeight.Bold,
    fontFeatureSettings = "tnum",
    platformStyle = DockNoFontPadding,
)
private val VideoHeaderStyle = TextStyle(
    fontSize = 14.sp,
    lineHeight = 16.sp,
    fontWeight = FontWeight.Medium,
    letterSpacing = 1.0.sp,
    platformStyle = DockNoFontPadding,
)
private val VideoFlankLabelStyle = TextStyle(
    fontSize = 14.sp,
    lineHeight = 16.sp,
    fontWeight = FontWeight.Medium,
)
private val VideoFlankValueStyle = TextStyle(
    fontSize = 18.sp,
    lineHeight = 20.sp,
    fontWeight = FontWeight.SemiBold,
    fontFeatureSettings = "tnum",
)
private val VideoTripValueStyle = TextStyle(
    fontSize = 20.sp,
    lineHeight = 24.sp,
    fontWeight = FontWeight.SemiBold,
    fontFeatureSettings = "tnum",
)
private val VideoTripUnitStyle = TextStyle(
    fontSize = 14.sp,
    lineHeight = 20.sp,
    fontWeight = FontWeight.Medium,
)
private val VideoStatusTitleStyle = TextStyle(
    fontSize = 20.sp,
    lineHeight = 24.sp,
    fontWeight = FontWeight.Bold,
    letterSpacing = 1.6.sp,
)
private val VideoStatusSubtitleStyle = TextStyle(
    fontSize = 16.sp,
    lineHeight = 20.sp,
    fontWeight = FontWeight.Medium,
)
private val VideoStatusInlineStyle = TextStyle(
    fontSize = 16.sp,
    lineHeight = 20.sp,
)

internal val DockHeight = 112.dp
internal val VideoPillarboxWidth = 128.dp
internal val FullscreenRailWidth = 64.dp
private val RightControlWidth = 104.dp

/**
 * Elapsed and optional Remaining clocks tucked cleanly inside the left 128 dp pillarbox beside
 * the 16:9 class video, keeping the instructor's head and upper frame completely clear.
 *
 * When [onToggleCollapsed] is supplied, tapping anywhere on the timer stack collapses the clocks
 * (and goal) smoothly into a compact top `TIME` shade pill so riders can avoid clock-watching
 * during hard efforts while keeping any manual `PAUSED` indicator visible beneath the shade.
 */
@Composable
fun VideoElapsedPanel(
    uiState: InRideUiState,
    modifier: Modifier = Modifier,
    remainingSec: Int? = null,
    collapsed: Boolean = false,
    onToggleCollapsed: (() -> Unit)? = null,
) {
    val longElapsed = VideoHudLabels.isLongElapsed(uiState.elapsedSec)
    // A guided workout shows its current part here instead: "HARD 3:07".
    val goal = IntervalLabels.strip(uiState) ?: VideoHudLabels.goalLabel(uiState.goal)
    val manuallyPaused = uiState.isPaused && !uiState.autoPaused

    Column(
        modifier = modifier
            .width(VideoPillarboxWidth)
            .padding(horizontal = OrSpacing.xs, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AnimatedContent(
            targetState = collapsed,
            transitionSpec = {
                (fadeIn(animationSpec = tween(durationMillis = 160)) + expandVertically(
                    animationSpec = tween(durationMillis = 160, easing = FastOutSlowInEasing),
                    expandFrom = Alignment.Top,
                )) togetherWith (fadeOut(animationSpec = tween(durationMillis = 120)) + shrinkVertically(
                    animationSpec = tween(durationMillis = 120, easing = FastOutSlowInEasing),
                    shrinkTowards = Alignment.Top,
                ))
            },
            contentAlignment = Alignment.TopCenter,
            label = "videoTimerShade",
        ) { isCollapsed ->
            if (isCollapsed) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Surface(
                        onClick = { onToggleCollapsed?.invoke() },
                        shape = OrShapes.Small,
                        color = OrColors.SurfaceRaised,
                        border = BorderStroke(1.dp, OrColors.Outline),
                        modifier = Modifier
                            .width(RightControlWidth)
                            .height(OrSize.Button)
                            .semantics { contentDescription = "Show ride timers" },
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
                        ) {
                            Text(
                                text = "TIME",
                                style = VideoRemainingLabelStyle,
                                color = OrColors.OnSurfaceMuted,
                                maxLines = 1,
                            )
                            Icon(
                                imageVector = OrIcons.Expand,
                                contentDescription = null,
                                tint = OrColors.OnSurfaceMuted,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                    if (manuallyPaused) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = "PAUSED",
                            style = VideoRemainingLabelStyle,
                            color = OrColors.Warning,
                            maxLines = 1,
                        )
                    }
                }
            } else {
                val collapseModifier = if (onToggleCollapsed != null) {
                    Modifier
                        .fillMaxWidth()
                        .clip(OrShapes.Small)
                        .clickable(
                            role = Role.Button,
                            onClickLabel = "Hide ride timers",
                            onClick = onToggleCollapsed,
                        )
                        .padding(vertical = 4.dp)
                } else {
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                }
                Column(
                    modifier = collapseModifier,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterHorizontally),
                    ) {
                        Text(
                            text = if (manuallyPaused) "PAUSED" else "ELAPSED",
                            style = VideoElapsedLabelStyle,
                            color = if (manuallyPaused) OrColors.Warning else OrColors.OnSurfaceMuted,
                            maxLines = 1,
                        )
                        if (onToggleCollapsed != null) {
                            Icon(
                                imageVector = OrIcons.Collapse,
                                contentDescription = null,
                                tint = OrColors.OnSurfaceMuted,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .padding(top = 4.dp)
                            .height(44.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = VideoHudLabels.elapsed(uiState.elapsedSec),
                            style = if (longElapsed) VideoTimerLongStyle else VideoTimerStyle,
                            color = OrColors.OnBackground,
                            maxLines = 1,
                        )
                    }
                    if (remainingSec != null) {
                        val longRemaining = VideoHudLabels.isLongElapsed(remainingSec)
                        Spacer(Modifier.height(20.dp))
                        Text(
                            text = "REMAINING",
                            style = VideoRemainingLabelStyle,
                            color = OrColors.OnSurfaceMuted,
                            maxLines = 1,
                        )
                        Box(
                            modifier = Modifier
                                .padding(top = 4.dp)
                                .height(44.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = VideoHudLabels.elapsed(remainingSec),
                                style = if (longRemaining) VideoTimerLongStyle else VideoTimerStyle,
                                color = OrColors.Info,
                                maxLines = 1,
                            )
                        }
                    }
                    if (goal != null) {
                        Spacer(Modifier.height(16.dp))
                        Box(
                            modifier = Modifier
                                .width(96.dp)
                                .height(1.dp)
                                .background(OrColors.Divider),
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = goal,
                            style = VideoFlankLabelStyle,
                            color = OrColors.OnSurfaceMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Native dock-styled status notice for auto-pause / offline sensors, rendered inside the bottom
 * dock (merging Cadence + Output during auto-pause, plus Resistance when offline) or in a compact
 * single-line footer strip when the HUD is hidden so nothing ever overlays YouTube's player.
 *
 * The warning indicator breathes gently (GPU-only alpha) to signal pause clearly from the saddle
 * while keeping the recovery instruction steady and easy to read.
 */
@Composable
fun VideoStatusNotice(
    notice: VideoDockNotice,
    modifier: Modifier = Modifier,
    compactInline: Boolean = false,
) {
    val pulseAlpha = remember { Animatable(1f) }
    LaunchedEffect(Unit) {
        while (isActive) {
            delay(400L)
            pulseAlpha.animateTo(0.42f, animationSpec = tween(durationMillis = 1_100, easing = FastOutSlowInEasing))
            pulseAlpha.animateTo(1f, animationSpec = tween(durationMillis = 1_100, easing = FastOutSlowInEasing))
        }
    }

    if (compactInline) {
        Row(
            modifier = modifier
                .heightIn(min = 40.dp)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .graphicsLayer { alpha = pulseAlpha.value }
                    .clip(CircleShape)
                    .background(OrColors.Warning),
            )
            Text(
                text = buildAnnotatedString {
                    withStyle(
                        SpanStyle(
                            color = OrColors.Warning,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.2.sp,
                        ),
                    ) {
                        append(notice.status)
                    }
                    if (notice.instruction != null) {
                        withStyle(
                            SpanStyle(
                                color = OrColors.OnBackground,
                                fontWeight = FontWeight.Medium,
                            ),
                        ) {
                            append(" · ${notice.instruction}")
                        }
                    }
                },
                style = VideoStatusInlineStyle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    } else {
        Column(
            modifier = modifier.padding(horizontal = 16.dp, vertical = OrSpacing.sm),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.graphicsLayer { alpha = pulseAlpha.value },
            ) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(OrColors.Warning),
                )
                Text(
                    text = notice.status,
                    style = VideoStatusTitleStyle,
                    color = OrColors.Warning,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (notice.instruction != null) {
                Text(
                    text = notice.instruction,
                    style = VideoStatusSubtitleStyle,
                    color = OrColors.OnBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * Compact ride controls tucked cleanly inside the right 128 dp pillarbox:
 * - Row 1: 48×48 Mute + 48×48 Pause/Resume icon buttons (8 dp gap)
 * - Row 2 (16 dp below): subtle outlined 104×48 End button (still opens confirm dialog)
 * - Row 3 (16 dp below): 104×48 Hide HUD / Fullscreen toggle
 * - Row 4 (16 dp below): 104×48 always-visible Music button (mutes class & toggles MiniPlayer)
 */
@Composable
fun VideoRideControls(
    classMuted: Boolean,
    isPaused: Boolean,
    musicOpen: Boolean,
    onToggleMute: () -> Unit,
    onPauseResume: () -> Unit,
    onEndRide: () -> Unit,
    onHideHud: () -> Unit,
    onToggleMusic: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .padding(top = 12.dp, end = 12.dp)
            .width(RightControlWidth),
        verticalArrangement = Arrangement.spacedBy(OrSpacing.md),
        horizontalAlignment = Alignment.End,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(OrSpacing.sm)) {
            HudIconButton(
                icon = if (classMuted) OrIcons.VolumeOff else OrIcons.VolumeUp,
                contentDescription = if (classMuted) "Unmute class" else "Mute class",
                containerColor = OrColors.SurfaceRaised,
                contentColor = if (classMuted) OrColors.Warning else OrColors.OnBackground,
                onClick = onToggleMute,
                modifier = Modifier.size(OrSize.Button),
            )
            HudIconButton(
                icon = if (isPaused) OrIcons.Play else OrIcons.Pause,
                contentDescription = if (isPaused) "Resume ride" else "Pause ride",
                containerColor = if (isPaused) OrColors.Accent else OrColors.SurfaceRaised,
                contentColor = if (isPaused) OrColors.OnAccent else OrColors.OnBackground,
                onClick = onPauseResume,
                modifier = Modifier.size(OrSize.Button),
            )
        }

        RideEndButton(onClick = onEndRide)

        HudIconButton(
            icon = OrIcons.Fullscreen,
            contentDescription = "Hide ride HUD",
            containerColor = OrColors.SurfaceRaised,
            contentColor = OrColors.OnBackground,
            onClick = onHideHud,
            modifier = Modifier
                .width(RightControlWidth)
                .height(OrSize.Button),
        )

        val musicActive = musicOpen
        Surface(
            onClick = onToggleMusic,
            shape = OrShapes.Small,
            color = OrColors.SurfaceRaised,
            border = if (musicActive) BorderStroke(1.dp, OrColors.Info) else null,
            modifier = Modifier
                .width(RightControlWidth)
                .height(OrSize.Button)
                .semantics {
                    contentDescription = if (musicActive) "Hide music player" else "Music controls"
                },
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
            ) {
                Icon(
                    imageVector = OrIcons.MusicNote,
                    contentDescription = null,
                    tint = if (musicActive) OrColors.Info else OrColors.OnBackground,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    text = "Music",
                    style = VideoFlankValueStyle,
                    color = if (musicActive) OrColors.Info else OrColors.OnBackground,
                    maxLines = 1,
                )
            }
        }
    }
}

private const val HOLD_TRIGGER_MS = 1_200

/**
 * Shared top-right Pause/Resume + End stack for [InRideScreen] (Just Ride), matching
 * [VideoRideControls]'s 104 dp right-edge muscle memory (Pause on top, subtle outlined End
 * 16 dp below). When [requireHoldToTrigger] is true (inside a scored 20-min FTP test block),
 * Pause and End require a 1.2 s continuous press with a live fill bar so a towel wipe cannot
 * accidentally pause or interrupt the test.
 */
@Composable
internal fun RidePauseEndControls(
    isPaused: Boolean,
    onPauseResume: () -> Unit,
    onEndRide: () -> Unit,
    modifier: Modifier = Modifier,
    requireHoldToTrigger: Boolean = false,
) {
    val containerColor = if (isPaused) OrColors.Accent else OrColors.SurfaceRaised
    val contentColor = if (isPaused) OrColors.OnAccent else OrColors.OnBackground
    val holdPause = requireHoldToTrigger && !isPaused
    Column(
        modifier = modifier.width(IntrinsicSize.Max),
        verticalArrangement = Arrangement.spacedBy(OrSpacing.md),
        horizontalAlignment = Alignment.End,
    ) {
        HoldableControlButton(
            requireHold = holdPause,
            onTrigger = onPauseResume,
            shape = OrShapes.Small,
            color = containerColor,
            fillColor = OrColors.Warning,
            border = if (isPaused) null else BorderStroke(1.dp, OrColors.Outline),
            contentDescriptionText = if (holdPause) "Hold to pause" else if (isPaused) "Resume" else "Pause",
            modifier = Modifier
                .widthIn(min = RightControlWidth)
                .fillMaxWidth()
                .height(OrSize.Button),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = OrSpacing.sm + OrSpacing.xs),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(OrSpacing.xs + 2.dp, Alignment.CenterHorizontally),
                ) {
                    Icon(
                        imageVector = if (isPaused) OrIcons.Play else OrIcons.Pause,
                        contentDescription = null,
                        tint = contentColor,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = if (isPaused) "Resume" else "Pause",
                        style = VideoFlankValueStyle,
                        color = contentColor,
                        maxLines = 1,
                    )
                }
                if (holdPause) {
                    Text(
                        text = "HOLD",
                        fontSize = 14.sp,
                        lineHeight = 15.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.2.sp,
                        color = OrColors.OnBackground,
                        maxLines = 1,
                    )
                }
            }
        }

        RideEndButton(
            onClick = onEndRide,
            requireHold = requireHoldToTrigger,
            modifier = Modifier
                .widthIn(min = RightControlWidth)
                .fillMaxWidth(),
        )
    }
}

/**
 * Shared outlined End button used by both [VideoRideControls] and [RidePauseEndControls].
 * End ride is the least-used, highest-consequence action: subtle outline rather than screaming
 * accent fill, spaced 16 dp below Pause to prevent accidental mid-ride taps.
 */
@Composable
internal fun RideEndButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    requireHold: Boolean = false,
) {
    HoldableControlButton(
        requireHold = requireHold,
        onTrigger = onClick,
        shape = OrShapes.Small,
        color = Color.Transparent,
        fillColor = Color(0xFFFF4D6A),
        border = BorderStroke(1.dp, OrColors.Outline),
        contentDescriptionText = if (requireHold) "Hold to end" else "End",
        modifier = modifier
            .widthIn(min = RightControlWidth)
            .height(OrSize.Button),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = OrSpacing.sm),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = "End",
                style = OrType.Button,
                color = OrColors.OnBackground,
                maxLines = 1,
            )
            if (requireHold) {
                Text(
                    text = "HOLD",
                    fontSize = 14.sp,
                    lineHeight = 15.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.2.sp,
                    color = OrColors.OnBackground,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun HoldableControlButton(
    requireHold: Boolean,
    onTrigger: () -> Unit,
    shape: Shape,
    color: Color,
    fillColor: Color,
    border: BorderStroke?,
    contentDescriptionText: String,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    if (!requireHold) {
        Surface(
            onClick = onTrigger,
            shape = shape,
            color = color,
            border = border,
            modifier = modifier,
        ) {
            Box(contentAlignment = Alignment.Center) { content() }
        }
        return
    }

    val scope = rememberCoroutineScope()
    val progress = remember { Animatable(0f) }
    val latestOnTrigger by rememberUpdatedState(onTrigger)

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clip(shape)
            .background(color)
            .then(if (border != null) Modifier.border(border, shape) else Modifier)
            .drawBehind {
                val p = progress.value
                if (p > 0f) {
                    val fillW = size.width * p
                    drawRect(color = fillColor.copy(alpha = 0.28f), size = Size(fillW, size.height))
                    drawRect(
                        color = fillColor,
                        topLeft = Offset(0f, size.height - 3.dp.toPx()),
                        size = Size(fillW, 3.dp.toPx()),
                    )
                }
            }
            .semantics(mergeDescendants = true) {
                contentDescription = contentDescriptionText
                onClick(label = contentDescriptionText) {
                    latestOnTrigger()
                    true
                }
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    val holdJob = scope.launch {
                        progress.snapTo(0f)
                        progress.animateTo(
                            targetValue = 1f,
                            animationSpec = tween(durationMillis = HOLD_TRIGGER_MS, easing = LinearEasing),
                        )
                        latestOnTrigger()
                        progress.snapTo(0f)
                    }
                    waitForUpOrCancellation()
                    if (holdJob.isActive) {
                        holdJob.cancel()
                        scope.launch { progress.snapTo(0f) }
                    }
                }
            },
    ) {
        content()
    }
}

/**
 * Fixed 64 dp solid-black right rail shown in fullscreen (HUD hidden) mode, balanced by an
 * equal 64 dp pure-black left rail so the 16:9 YouTube player stays dead-center with 0% overlap
 * and never shifts or resizes when music controls fade in.
 *
 * At rest: Restore HUD and dedicated ride Pause/Resume, plus an optional Music toggle
 * (only when class audio is muted and a media session is active). Defaults open when music is active; tapping Music toggles
 * [expandedMusicContent] (album cover art + vertical Prev / Play-Pause / Next transport buttons)
 * directly inside the same 64 dp rail.
 */
@Composable
fun FullscreenControlRail(
    showMusicToggle: Boolean,
    musicExpanded: Boolean,
    onRestoreHud: () -> Unit,
    onToggleMusic: () -> Unit,
    isPaused: Boolean,
    onPauseResume: () -> Unit,
    modifier: Modifier = Modifier,
    expandedMusicContent: @Composable () -> Unit = {},
) {
    val showExpanded = showMusicToggle && musicExpanded

    Column(
        modifier = modifier
            .width(FullscreenRailWidth)
            .fillMaxHeight()
            .background(Color.Black)
            .padding(top = 16.dp, bottom = OrSpacing.md),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(OrSpacing.sm + OrSpacing.xs),
    ) {
        HudIconButton(
            icon = OrIcons.FullscreenExit,
            contentDescription = "Show ride HUD",
            containerColor = OrColors.SurfaceRaised,
            contentColor = OrColors.OnBackground,
            borderColor = OrColors.Outline,
            onClick = onRestoreHud,
            modifier = Modifier.size(OrSize.Button),
        )
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(OrSpacing.xs),
        ) {
            Text("RIDE", style = VideoHeaderStyle, color = OrColors.OnSurfaceMuted)
            HudIconButton(
                icon = if (isPaused) OrIcons.Play else OrIcons.Pause,
                contentDescription = if (isPaused) "Resume ride" else "Pause ride",
                containerColor = if (isPaused) OrColors.Accent else OrColors.SurfaceRaised,
                contentColor = if (isPaused) OrColors.OnAccent else OrColors.OnBackground,
                borderColor = if (isPaused) null else OrColors.Outline,
                onClick = onPauseResume,
                modifier = Modifier.size(OrSize.Button),
            )
            Text(
                if (isPaused) "PAUSED" else "● REC",
                style = VideoHeaderStyle.copy(letterSpacing = 0.sp),
                color = if (isPaused) OrColors.Warning else OrColors.Success,
                maxLines = 1,
            )
        }
        if (showMusicToggle) {
            Box(Modifier.width(40.dp).height(1.dp).background(OrColors.Outline))
            Text("MUSIC", style = VideoHeaderStyle, color = OrColors.OnSurfaceMuted)
            HudIconButton(
                icon = OrIcons.MusicNote,
                contentDescription = if (showExpanded) "Hide music player" else "Show music player",
                containerColor = if (showExpanded) OrColors.Info.copy(alpha = 0.2f) else OrColors.SurfaceRaised,
                contentColor = if (showExpanded) OrColors.Info else OrColors.OnBackground,
                borderColor = if (showExpanded) OrColors.Info else OrColors.Outline,
                onClick = onToggleMusic,
                modifier = Modifier.size(OrSize.Button),
            )
        }
        AnimatedVisibility(
            visible = showExpanded,
            enter = fadeIn(animationSpec = tween(durationMillis = 150)),
            exit = fadeOut(animationSpec = tween(durationMillis = 150)),
        ) {
            expandedMusicContent()
        }
    }
}

@Composable
private fun HudIconButton(
    icon: ImageVector,
    contentDescription: String,
    containerColor: Color,
    contentColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    borderColor: Color? = null,
) {
    val borderMod = if (borderColor != null) {
        Modifier.border(1.dp, borderColor, OrShapes.Small)
    } else {
        Modifier
    }
    Box(
        modifier = modifier
            .clip(OrShapes.Small)
            .background(containerColor)
            .then(borderMod)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = contentColor,
            modifier = Modifier.size(OrSize.IconInline),
        )
    }
}

/**
 * Solid bottom telemetry dock (at least 96 dp tall, tuned for the 1280 × 672 dp Bike+ window)
 * shared by [VideoRideScreen] and [InRideScreen].
 *
 * Consolidates Cadence, Output (with optional 7-zone FTP gauge), Resistance, a rolling 2.5-minute
 * [EffortGraphDockCell], optional Heart Rate, and Speed / Distance / Total Output into a single
 * tier. The three numbers a rider reads together stay side by side, in the order of Just Ride's big
 * ones, with the moving graph after them. Auto-pause / sensors-offline notices show inline unless
 * [showNotices] is off, for a screen that already says so itself. Tapping any primary
 * metric cell focuses that metric on the graph; tapping the graph cycles through the available
 * metrics. [selectedGraphMetric] is optional for callers (such as snapshot tests) that pin a
 * specific metric externally; otherwise the dock manages selection internally.
 */
@Composable
fun RideMetricsDock(
    uiState: InRideUiState,
    modifier: Modifier = Modifier,
    selectedGraphMetric: EffortGraphMetric? = null,
    onSelectGraphMetric: ((EffortGraphMetric) -> Unit)? = null,
    showNotices: Boolean = true,
    primaryInHero: Boolean = false,
) {
    val live = uiState.sensorsAvailable
    val dash = VideoHudLabels.DASH
    val dividerColor = OrColors.Outline
    val showHr = VideoHudLabels.showHeartRate(uiState)
    val dockNotice = if (showNotices) VideoHudLabels.dockNotice(uiState) else null

    var localMetric by rememberSaveable { mutableStateOf(EffortGraphMetric.OUTPUT) }
    val rawMetric = selectedGraphMetric ?: localMetric
    val activeMetric = if (rawMetric == EffortGraphMetric.HEART_RATE && !showHr) {
        EffortGraphMetric.OUTPUT
    } else {
        rawMetric
    }
    val selectMetric: (EffortGraphMetric) -> Unit = { metric ->
        localMetric = metric
        onSelectGraphMetric?.invoke(metric)
    }
    val cycleMetric: () -> Unit = {
        selectMetric(activeMetric.next(includeHeartRate = showHr))
    }

    val riderAccent = OrColors.Accent
    val outputIndicatorColor = uiState.currentZone?.let { zoneColor(it) } ?: riderAccent

    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = DockHeight)
            .background(OrColors.Surface)
            .drawBehind {
                // 1 dp top border centered at y = 0.5 dp so the stroke stays strictly inside bounds.
                drawLine(
                    color = dividerColor,
                    start = Offset(0f, 0.5.dp.toPx()),
                    end = Offset(size.width, 0.5.dp.toPx()),
                    strokeWidth = 1.dp.toPx(),
                )
            }
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Shared 298 | 660 | 298 grid across every ride screen:
        // - Left (298): Speed/Distance (plus Sparkline on Video Ride)
        // - Center (660): Cadence 200 | Output 260 | Resistance 200 (or wide 660 dp Sparkline on Just Ride/Intervals)
        // - Right (298): HR 164 + Total/Cal 134 (or Total 149 | Cal 149 when HR is unpaired — center never moves)
        val speedValue = if (live) "%.1f".format(uiState.units.speed(uiState.metrics.speedMph)) else dash
        val distanceValue = "%.2f".format(uiState.units.distance(uiState.distanceMiles))
        val totalValue = "%.0f".format(uiState.liveOutputKj)
        val caloriesValue = "${VideoHudLabels.calories(uiState.liveOutputKj)}"

        Row(
            modifier = Modifier.weight(298f),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (primaryInHero) {
                SecondaryStatDockCell(
                    header = "SPEED",
                    value = speedValue,
                    unit = uiState.units.speedUnit,
                    showRightDivider = true,
                    modifier = Modifier.weight(149f),
                )
                SecondaryStatDockCell(
                    header = "DISTANCE",
                    value = distanceValue,
                    unit = uiState.units.distanceUnit,
                    showRightDivider = true,
                    modifier = Modifier.weight(149f),
                )
            } else {
                DualStatDockCell(
                    topLabel = "SPEED",
                    topValue = speedValue,
                    topUnit = uiState.units.speedUnit,
                    bottomLabel = "DIST",
                    bottomValue = distanceValue,
                    bottomUnit = uiState.units.distanceUnit,
                    showRightDivider = true,
                    modifier = Modifier.weight(112f),
                )
                EffortGraphDockCell(
                    metric = activeMetric,
                    samples = uiState.recentSamples,
                    currentZone = uiState.currentZone,
                    ftp = uiState.ftp,
                    showRightDivider = true,
                    onClick = cycleMetric,
                    heartRateZone = uiState.currentHrZone,
                    modifier = Modifier.weight(186f),
                )
            }
        }

        if (primaryInHero) {
            EffortGraphDockCell(
                metric = activeMetric,
                samples = uiState.recentSamples,
                currentZone = uiState.currentZone,
                ftp = uiState.ftp,
                showRightDivider = true,
                onClick = cycleMetric,
                heartRateZone = uiState.currentHrZone,
                showZoneInHeader = false,
                modifier = Modifier.weight(660f),
            )
        } else {
            Crossfade(
                targetState = dockNotice,
                animationSpec = tween(150),
                label = "dockNotice",
                modifier = Modifier.weight(660f),
            ) { notice ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val bestResistance = maxOf(
                        uiState.aggregates.maxResistance,
                        uiState.aggregates.avgResistance,
                        if (live) uiState.metrics.resistancePercent else 0,
                    )
                    if (notice != null && !live) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = DockHeight)
                                .dockCellDivider(enabled = true),
                            contentAlignment = Alignment.Center,
                        ) {
                            VideoStatusNotice(notice = notice)
                        }
                    } else {
                        if (notice != null) {
                            Box(
                                modifier = Modifier
                                    .weight(460f)
                                    .heightIn(min = DockHeight)
                                    .dockCellDivider(enabled = true),
                                contentAlignment = Alignment.Center,
                            ) {
                                VideoStatusNotice(notice = notice)
                            }
                        } else {
                            PrimaryDockCell(
                                header = "CADENCE · RPM",
                                value = if (live) "${uiState.metrics.cadenceRpm}" else dash,
                                valueStyle = VideoMetricValueCompactStyle,
                                avg = "${uiState.aggregates.avgCadence}",
                                avgTrend = VideoHudLabels.trend(live, uiState.metrics.cadenceRpm, uiState.aggregates.avgCadence),
                                best = "${uiState.aggregates.maxCadence}",
                                showRightDivider = true,
                                selectedIndicatorColor = if (activeMetric == EffortGraphMetric.CADENCE) OrColors.Success else null,
                                onClick = { selectMetric(EffortGraphMetric.CADENCE) },
                                modifier = Modifier.weight(200f),
                            )
                            val hasFtp = uiState.ftp != null && uiState.ftp > 0
                            val activeZone = if (live) uiState.currentZone else null
                            val pctFtp = if (live) VideoHudLabels.percentOfFtp(uiState.metrics.powerWatts, uiState.ftp) else null
                            val outputHeader = if (pctFtp != null) "OUTPUT · $pctFtp% FTP" else "OUTPUT · WATTS"
                            val outputStyle = when {
                                live && uiState.metrics.powerWatts >= 1000 -> VideoMetricValueSprintStyle
                                else -> VideoMetricValueStyle
                            }
                            PrimaryDockCell(
                                header = outputHeader,
                                value = if (live) "${uiState.metrics.powerWatts}" else dash,
                                valueStyle = outputStyle,
                                valueColor = if (live) zoneNumeralColor(activeZone) else OrColors.OnSurfaceMuted,
                                avg = "${uiState.aggregates.avgPower}",
                                avgTrend = VideoHudLabels.trend(live, uiState.metrics.powerWatts, uiState.aggregates.avgPower),
                                best = "${uiState.aggregates.maxPower}",
                                showRightDivider = true,
                                selectedIndicatorColor = if (activeMetric == EffortGraphMetric.OUTPUT) outputIndicatorColor else null,
                                onClick = { selectMetric(EffortGraphMetric.OUTPUT) },
                                headerBadge = if (hasFtp) {
                                    {
                                        DockZoneBadge(
                                            text = "Z${(activeZone ?: PowerZone.ACTIVE_RECOVERY).number}",
                                            zoneColor = activeZone?.let { zoneColor(it) },
                                            visible = activeZone != null,
                                        )
                                    }
                                } else {
                                    null
                                },
                                footer = if (hasFtp) {
                                    {
                                        PowerZoneGauge(
                                            zone = activeZone,
                                            powerWatts = if (live) uiState.metrics.powerWatts else null,
                                            ftpWatts = uiState.ftp,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 4.dp),
                                            segmentHeight = 8.dp,
                                            gap = 2.dp,
                                            inactiveSegmentAlpha = 0.35f,
                                            showBoundaryWatts = true,
                                        )
                                    }
                                } else {
                                    null
                                },
                                modifier = Modifier.weight(260f),
                            )
                        }
                        PrimaryDockCell(
                            header = "RESISTANCE · %",
                            value = if (live) "${uiState.metrics.resistancePercent}" else dash,
                            valueStyle = VideoMetricValueCompactStyle,
                            avg = "${uiState.aggregates.avgResistance}",
                            avgTrend = VideoHudLabels.trend(live, uiState.metrics.resistancePercent, uiState.aggregates.avgResistance),
                            best = "$bestResistance",
                            showRightDivider = true,
                            selectedIndicatorColor = if (activeMetric == EffortGraphMetric.RESISTANCE) OrColors.Warning else null,
                            onClick = { selectMetric(EffortGraphMetric.RESISTANCE) },
                            modifier = Modifier.weight(200f),
                        )
                    }
                }
            }
        }

        Row(
            modifier = Modifier.weight(298f),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (showHr) {
                HeartRateDockCell(
                    display = VideoHudLabels.heartRate(uiState),
                    showRightDivider = true,
                    zone = uiState.currentHrZone,
                    maxHeartRateBpm = uiState.maxHeartRateBpm.takeIf { uiState.hasHeartRateZones },
                    compact = true,
                    selectedIndicatorColor = if (activeMetric == EffortGraphMetric.HEART_RATE) {
                        uiState.currentHrZone?.let { hrZoneColor(it) } ?: LiveHeartColor
                    } else {
                        null
                    },
                    onClick = { selectMetric(EffortGraphMetric.HEART_RATE) },
                    modifier = Modifier.weight(164f),
                )
                DualStatDockCell(
                    topLabel = "TOTAL",
                    topValue = totalValue,
                    topUnit = "kJ",
                    bottomLabel = "CAL",
                    bottomValue = caloriesValue,
                    bottomUnit = "kcal",
                    showRightDivider = false,
                    modifier = Modifier.weight(134f),
                )
            } else {
                SecondaryStatDockCell(
                    header = "TOTAL",
                    value = totalValue,
                    unit = "kJ",
                    showRightDivider = true,
                    modifier = Modifier.weight(149f),
                )
                SecondaryStatDockCell(
                    header = "CALORIES",
                    value = caloriesValue,
                    unit = "kcal",
                    showRightDivider = false,
                    modifier = Modifier.weight(149f),
                )
            }
        }
    }
}

@Composable
private fun DockZoneBadge(
    text: String,
    zoneColor: Color?,
    visible: Boolean,
) {
    val border = zoneColor?.copy(alpha = 0.85f) ?: OrColors.Outline
    Box(
        modifier = Modifier
            .then(if (!visible) Modifier.spaceOnly() else Modifier)
            .clip(OrShapes.Pill)
            .background(OrColors.SurfaceRaised)
            .border(1.5.dp, border, OrShapes.Pill)
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = VideoHeaderStyle.copy(
                lineHeight = 16.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.4.sp,
            ),
            color = OrColors.OnBackground,
            maxLines = 1,
        )
    }
}

@Composable
private fun PrimaryDockCell(
    header: String,
    value: String,
    valueStyle: TextStyle,
    avg: String,
    avgTrend: Boolean?,
    best: String?,
    showRightDivider: Boolean,
    modifier: Modifier = Modifier,
    valueColor: Color = OrColors.OnBackground,
    selectedIndicatorColor: Color? = null,
    onClick: (() -> Unit)? = null,
    headerBadge: (@Composable () -> Unit)? = null,
    footer: (@Composable () -> Unit)? = null,
) {
    val clickMod = if (onClick != null) {
        Modifier.clickable(role = Role.Button, onClick = onClick)
    } else {
        Modifier
    }
    Column(
        modifier = modifier
            .heightIn(min = DockHeight)
            .dockCellDivider(showRightDivider)
            .dockSelectionBar(if (footer != null) null else selectedIndicatorColor)
            .then(clickMod)
            .padding(
                horizontal = 6.dp,
                vertical = if (footer != null) 4.dp else 6.dp,
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(if (footer != null) 1.dp else 2.dp, Alignment.CenterVertically),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = header,
                style = VideoHeaderStyle,
                color = if (selectedIndicatorColor != null) OrColors.OnBackground else DockLabelColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            headerBadge?.invoke()
        }
        Row(
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            DockFlankColumn(
                label = "AVG",
                value = avg,
                trend = avgTrend,
                reserveTrendSlot = true,
            )
            Text(
                text = value,
                style = valueStyle,
                color = valueColor,
                textAlign = TextAlign.Center,
                maxLines = 1,
            )
            if (best != null) {
                DockFlankColumn(
                    label = "BEST",
                    value = best,
                    trend = null,
                    reserveTrendSlot = false,
                )
            }
        }
        footer?.invoke()
    }
}

@Composable
private fun DockFlankColumn(
    label: String,
    value: String,
    trend: Boolean?,
    reserveTrendSlot: Boolean = false,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(0.dp),
        modifier = Modifier
            .widthIn(min = 38.dp)
            .padding(bottom = 2.dp),
    ) {
        Text(
            text = label,
            style = VideoFlankLabelStyle.copy(fontSize = 12.sp, lineHeight = 14.sp, letterSpacing = 0.6.sp),
            color = OrColors.OnSurfaceMuted,
            maxLines = 1,
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(1.dp),
        ) {
            if (trend != null) {
                Icon(
                    imageVector = Icons.Filled.ArrowDropDown,
                    contentDescription = if (trend) "above average" else "below average",
                    tint = if (trend) OrColors.Success else OrColors.OnSurfaceMuted,
                    modifier = Modifier
                        .size(16.dp)
                        .rotate(if (trend) 180f else 0f),
                )
            } else if (reserveTrendSlot) {
                Spacer(Modifier.size(16.dp))
            }
            Text(
                text = value,
                style = VideoFlankValueStyle,
                color = OrColors.OnBackground,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun SecondaryStatDockCell(
    header: String,
    value: String,
    unit: String,
    showRightDivider: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .heightIn(min = DockHeight)
            .dockCellDivider(showRightDivider)
            .padding(horizontal = 8.dp, vertical = OrSpacing.sm),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(OrSpacing.xs, Alignment.CenterVertically),
    ) {
        Text(
            text = header,
            style = VideoHeaderStyle,
            color = DockLabelColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Row(
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = value,
                style = OrType.MetricSecondary.copy(
                    fontSize = 34.sp,
                    lineHeight = 36.sp,
                    fontWeight = FontWeight.Bold,
                    fontFeatureSettings = "tnum",
                    platformStyle = DockNoFontPadding,
                ),
                color = OrColors.OnBackground,
                maxLines = 1,
            )
            Text(
                text = unit,
                style = VideoTripUnitStyle,
                color = OrColors.OnSurfaceMuted,
                maxLines = 1,
                modifier = Modifier.padding(bottom = 2.dp),
            )
        }
    }
}

/** Two stacked label-over-value pairs in a compact flank cell (Speed/Dist or Total/Cal). */
@Composable
private fun DualStatDockCell(
    topLabel: String,
    topValue: String,
    topUnit: String,
    bottomLabel: String,
    bottomValue: String,
    bottomUnit: String,
    showRightDivider: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .heightIn(min = DockHeight)
            .dockCellDivider(showRightDivider)
            .padding(horizontal = 6.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
    ) {
        DualStatItem(label = topLabel, value = topValue, unit = topUnit)
        DualStatItem(label = bottomLabel, value = bottomValue, unit = bottomUnit)
    }
}

@Composable
private fun DualStatItem(
    label: String,
    value: String,
    unit: String,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = label,
            style = VideoFlankLabelStyle.copy(fontSize = 12.sp, lineHeight = 14.sp, letterSpacing = 0.8.sp),
            color = OrColors.OnSurfaceMuted,
            maxLines = 1,
        )
        Row(
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = value,
                style = VideoTripValueStyle.copy(
                    fontSize = 22.sp,
                    lineHeight = 24.sp,
                    fontWeight = FontWeight.Bold,
                    platformStyle = DockNoFontPadding,
                ),
                color = OrColors.OnBackground,
                maxLines = 1,
            )
            Text(
                text = unit,
                style = VideoTripUnitStyle.copy(fontSize = 12.sp, lineHeight = 16.sp),
                color = OrColors.OnSurfaceMuted,
                maxLines = 1,
                modifier = Modifier.padding(bottom = 1.dp),
            )
        }
    }
}

/** Bright coral-red heart icon (6.3:1 on Surface #181C22, WCAG AA compliant and distinct from Danger). */
internal val LiveHeartColor = Color(0xFFFF5A6E)

/**
 * The dock's heart rate. With a [maxHeartRateBpm] it also shows the live [zone]: the heart and the
 * number take its colour, its name sits beside the header and [HrZoneGauge] runs underneath. The
 * name and gauge keep their places while the signal is out.
 */
@Composable
private fun HeartRateDockCell(
    display: VideoHrDisplay,
    showRightDivider: Boolean,
    modifier: Modifier = Modifier,
    zone: HeartRateZone? = null,
    maxHeartRateBpm: Int? = null,
    compact: Boolean = false,
    selectedIndicatorColor: Color? = null,
    onClick: (() -> Unit)? = null,
) {
    val showZones = maxHeartRateBpm != null
    val heartIcon = when (display) {
        VideoHrDisplay.Off -> OrIcons.HeartOutline
        else -> OrIcons.Heart
    }
    val heartTint = when (display) {
        VideoHrDisplay.Off -> OrColors.OnSurfaceMuted
        VideoHrDisplay.Waiting -> OrColors.Info
        is VideoHrDisplay.Live -> zone?.let { hrZoneColor(it) } ?: LiveHeartColor
        VideoHrDisplay.Lost -> OrColors.Warning
    }
    val liveBpm = (display as? VideoHrDisplay.Live)?.bpm
    val pulseScale = remember { Animatable(1f) }
    LaunchedEffect(liveBpm) {
        if (liveBpm == null || liveBpm <= 0) {
            pulseScale.snapTo(1f)
            return@LaunchedEffect
        }
        val periodMs = (60_000L / liveBpm.coerceIn(40, 210))
        while (isActive) {
            pulseScale.animateTo(1.22f, animationSpec = tween(110, easing = FastOutSlowInEasing))
            pulseScale.animateTo(1f, animationSpec = tween(170, easing = FastOutSlowInEasing))
            val restMs = (periodMs - 280L).coerceAtLeast(100L)
            delay(restMs)
        }
    }
    val mainText = when (display) {
        is VideoHrDisplay.Live -> "${display.bpm}"
        else -> VideoHudLabels.DASH
    }
    val mainColor = when (display) {
        is VideoHrDisplay.Live -> OrColors.OnBackground
        else -> OrColors.OnSurfaceMuted
    }
    val stateLabel = when (display) {
        VideoHrDisplay.Off -> "Off"
        VideoHrDisplay.Waiting -> "Waiting"
        VideoHrDisplay.Lost -> "Lost"
        is VideoHrDisplay.Live -> null
    }
    val stateColor = when (display) {
        VideoHrDisplay.Lost -> OrColors.Warning
        else -> OrColors.OnSurfaceMuted
    }

    val clickMod = if (onClick != null) {
        Modifier.clickable(role = Role.Button, onClick = onClick)
    } else {
        Modifier
    }

    Column(
        modifier = modifier
            .heightIn(min = DockHeight)
            .dockCellDivider(showRightDivider)
            .dockSelectionBar(if (showZones) null else selectedIndicatorColor)
            .then(clickMod)
            // Keep vertical padding symmetric with the Output cell so both gauges and boundary numbers align.
            .padding(horizontal = if (compact) 8.dp else 12.dp, vertical = if (showZones) 4.dp else OrSpacing.sm),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(if (showZones) 1.dp else OrSpacing.xs, Alignment.CenterVertically),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = heartIcon,
                contentDescription = null,
                tint = heartTint,
                modifier = Modifier
                    .size(16.dp)
                    .graphicsLayer {
                        val s = pulseScale.value
                        scaleX = s
                        scaleY = s
                    },
            )
            Text(
                text = "HR",
                style = VideoHeaderStyle,
                color = if (selectedIndicatorColor != null) OrColors.OnBackground else DockLabelColor,
                maxLines = 1,
            )
            if (showZones) {
                DockZoneBadge(
                    text = "Z${(zone ?: HeartRateZone.RECOVERY).number}",
                    zoneColor = zone?.let { hrZoneColor(it) },
                    visible = zone != null,
                )
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(OrSpacing.sm),
        ) {
            Text(
                text = mainText,
                style = when {
                    display == VideoHrDisplay.Off -> VideoMetricValueStyle.copy(fontSize = 32.sp, fontWeight = FontWeight.Medium)
                    compact || showZones -> VideoMetricValueCompactStyle
                    else -> VideoMetricValueStyle
                },
                color = mainColor,
                maxLines = 1,
            )
            if (stateLabel != null) {
                Text(
                    text = stateLabel,
                    style = VideoFlankLabelStyle,
                    color = stateColor,
                    maxLines = 1,
                )
            }
        }
        if (showZones) {
            HrZoneGauge(
                zone = zone,
                bpm = liveBpm,
                maxHeartRateBpm = maxHeartRateBpm,
                modifier = Modifier.fillMaxWidth(),
                segmentHeight = 8.dp,
                gap = 2.dp,
                inactiveSegmentAlpha = 0.35f,
                showBoundaryBpm = true,
            )
        }
    }
}

internal fun Modifier.dockCellDivider(enabled: Boolean): Modifier =
    if (!enabled) {
        this
    } else {
        drawBehind {
            val inset = 12.dp.toPx()
            drawLine(
                color = OrColors.Outline,
                start = Offset(size.width - 0.5.dp.toPx(), inset),
                end = Offset(size.width - 0.5.dp.toPx(), size.height - inset),
                strokeWidth = 1.dp.toPx(),
            )
        }
    }

private fun Modifier.dockSelectionBar(color: Color?): Modifier =
    if (color == null) {
        this
    } else {
        drawBehind {
            val inset = 14.dp.toPx()
            val barHeight = 3.dp.toPx()
            drawLine(
                color = color,
                start = Offset(inset, size.height - barHeight / 2f),
                end = Offset(size.width - inset, size.height - barHeight / 2f),
                strokeWidth = barHeight,
            )
        }
    }
