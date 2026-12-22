package dev.digitalducktape.openride.ui.ride

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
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
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.digitalducktape.openride.core.ride.HeartRateZone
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

/**
 * Display state for the permanent Heart Rate slot in [VideoMetricsDock].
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

/** Centered non-blocking ride status notice rendered inside the dock (never over YouTube). */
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
     * Returns `null` for live streams or before the player reports a positive duration.
     */
    fun remainingSec(
        durationSec: Int?,
        anchorVideoSec: Int,
        anchorElapsedSec: Int,
        currentElapsedSec: Int,
    ): Int? {
        if (durationSec == null || durationSec <= 0) return null
        val estimatedPos = (anchorVideoSec + (currentElapsedSec - anchorElapsedSec).coerceAtLeast(0))
            .coerceIn(0, durationSec)
        return (durationSec - estimatedPos).coerceAtLeast(0)
    }

    fun goalLabel(goal: RideGoal): String? = when (goal) {
        is RideGoal.Duration -> "GOAL ${TimeFormat.elapsed(goal.targetSec)}"
        is RideGoal.Output -> "GOAL %.0f KJ".format(goal.targetKj)
        RideGoal.None -> null
    }

    /** Ride-state notice shown in the dock (or hidden-HUD footer strip), clear of YouTube. */
    fun dockNotice(uiState: InRideUiState): VideoDockNotice? = when {
        !uiState.sensorsAvailable -> VideoDockNotice("BIKE SENSORS OFFLINE", "Check bike connection")
        uiState.autoPaused -> VideoDockNotice("AUTO-PAUSED", "Pedal to resume")
        else -> null
    }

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
private val VideoMetricValueStyle = TextStyle(
    fontSize = 48.sp,
    lineHeight = 52.sp,
    fontWeight = FontWeight.Bold,
    fontFeatureSettings = "tnum",
)
/** A dock number with a gauge under it. */
private val VideoMetricValueWithGaugeStyle = VideoMetricValueStyle.copy(fontSize = 44.sp, lineHeight = 48.sp)
private val VideoHeaderStyle = TextStyle(
    fontSize = 14.sp,
    lineHeight = 18.sp,
    fontWeight = FontWeight.SemiBold,
    letterSpacing = 1.2.sp,
)
private val VideoFlankLabelStyle = TextStyle(
    fontSize = 14.sp,
    lineHeight = 20.sp,
    fontWeight = FontWeight.Medium,
)
private val VideoFlankValueStyle = TextStyle(
    fontSize = 18.sp,
    lineHeight = 22.sp,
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

private val DockHeight = 96.dp
private val PillarboxWidth = 128.dp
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
    val goal = VideoHudLabels.goalLabel(uiState.goal)
    val manuallyPaused = uiState.isPaused && !uiState.autoPaused

    Column(
        modifier = modifier
            .width(PillarboxWidth)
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

        // End ride is the least-used, highest-consequence action: subtle outline rather than
        // screaming neon fill, spaced 16 dp away from Pause to prevent accidental mid-ride taps.
        Surface(
            onClick = onEndRide,
            shape = OrShapes.Small,
            color = Color.Transparent,
            border = BorderStroke(1.dp, OrColors.Outline),
            modifier = Modifier
                .width(RightControlWidth)
                .height(OrSize.Button),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    text = "End",
                    style = OrType.Button,
                    color = OrColors.OnBackground,
                    maxLines = 1,
                )
            }
        }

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

/**
 * Fixed 64 dp solid-black right rail shown in fullscreen (HUD hidden) mode, balanced by an
 * equal 64 dp pure-black left rail so the 16:9 YouTube player stays dead-center with 0% overlap
 * and never shifts or resizes when music controls fade in.
 *
 * At rest: Restore HUD button + optional Music toggle (only when class audio is muted and a
 * media session is active). Defaults open when music is active; tapping Music toggles
 * [expandedMusicContent] (album cover art + vertical Prev / Play-Pause / Next transport buttons)
 * directly inside the same 64 dp rail.
 */
@Composable
fun FullscreenControlRail(
    showMusicToggle: Boolean,
    musicExpanded: Boolean,
    onRestoreHud: () -> Unit,
    onToggleMusic: () -> Unit,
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
        if (showMusicToggle) {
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

/** Single 48×48 right-edge button tucked below YouTube's top-right CC/Share row in fullscreen. */
@Composable
fun RestoreHudButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    HudIconButton(
        icon = OrIcons.FullscreenExit,
        contentDescription = "Show ride HUD",
        containerColor = OrColors.SurfaceRaised,
        contentColor = OrColors.OnBackground,
        borderColor = OrColors.Outline,
        onClick = onClick,
        modifier = modifier
            .padding(top = 72.dp, end = 12.dp)
            .size(OrSize.Button),
    )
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
 * Solid 96 dp bottom telemetry dock for [VideoRideScreen].
 *
 * Sits cleanly beneath the 16:9 class video (0% video obstruction) and consolidates all four
 * primary readings (Cadence, Output, Resistance, Heart Rate) plus Speed / Distance / Total Output
 * into a single 96 dp tier.
 */
@Composable
fun VideoMetricsDock(
    uiState: InRideUiState,
    modifier: Modifier = Modifier,
) {
    val live = uiState.sensorsAvailable
    val dash = VideoHudLabels.DASH
    val dividerColor = OrColors.Outline

    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = DockHeight)
            .background(OrColors.Surface)
            .drawBehind {
                // 1 dp top border drawn inside bounds so it consumes zero extra layout height.
                drawLine(
                    color = dividerColor,
                    start = Offset(0f, 0.5.dp.toPx()),
                    end = Offset(size.width, 0.5.dp.toPx()),
                    strokeWidth = 1.dp.toPx(),
                )
            }
            .padding(horizontal = OrSpacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val showHr = VideoHudLabels.showHeartRate(uiState)
        val dockNotice = VideoHudLabels.dockNotice(uiState)
        // Horizontal weights match the 1280 dp Bike+ budget: 5 cells when HR is configured/live,
        // or 4 wider cells when no HR monitor is paired (matching RideMetricsBar PRD P1-4).
        // During auto-pause, Cadence and Output (both 0) merge into the centered status notice
        // while live Resistance, HR, and Trip stay fixed in place. When sensors go offline,
        // Cadence, Output, and Resistance merge together.
        Crossfade(
            targetState = dockNotice,
            animationSpec = tween(150),
            label = "dockNotice",
            modifier = Modifier.weight(if (showHr) 768f else 900f),
        ) { notice ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                when {
                    notice != null && !live -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = DockHeight)
                                .dockCellDivider(enabled = true),
                            contentAlignment = Alignment.Center,
                        ) {
                            VideoStatusNotice(notice = notice)
                        }
                    }
                    notice != null -> {
                        Box(
                            modifier = Modifier
                                .weight(if (showHr) 528f else 620f)
                                .heightIn(min = DockHeight)
                                .dockCellDivider(enabled = true),
                            contentAlignment = Alignment.Center,
                        ) {
                            VideoStatusNotice(notice = notice)
                        }
                        PrimaryDockCell(
                            header = "RESISTANCE · %",
                            value = "${uiState.metrics.resistancePercent}",
                            valueMinWidth = 82.dp,
                            avg = "${uiState.aggregates.avgResistance}",
                            avgTrend = VideoHudLabels.trend(true, uiState.metrics.resistancePercent, uiState.aggregates.avgResistance),
                            best = null,
                            showRightDivider = true,
                            modifier = Modifier.weight(if (showHr) 240f else 280f),
                        )
                    }
                    else -> {
                        PrimaryDockCell(
                            header = "CADENCE · RPM",
                            value = if (live) "${uiState.metrics.cadenceRpm}" else dash,
                            valueMinWidth = 82.dp,
                            avg = "${uiState.aggregates.avgCadence}",
                            avgTrend = VideoHudLabels.trend(live, uiState.metrics.cadenceRpm, uiState.aggregates.avgCadence),
                            best = "${uiState.aggregates.maxCadence}",
                            showRightDivider = true,
                            modifier = Modifier.weight(if (showHr) 248f else 290f),
                        )
                        PrimaryDockCell(
                            header = "OUTPUT · WATTS",
                            value = if (live) "${uiState.metrics.powerWatts}" else dash,
                            valueMinWidth = 108.dp,
                            valueColor = uiState.currentZone?.let { zoneColor(it) } ?: OrColors.OnBackground,
                            avg = "${uiState.aggregates.avgPower}",
                            avgTrend = VideoHudLabels.trend(live, uiState.metrics.powerWatts, uiState.aggregates.avgPower),
                            best = "${uiState.aggregates.maxPower}",
                            showRightDivider = true,
                            modifier = Modifier.weight(if (showHr) 280f else 330f),
                        )
                        PrimaryDockCell(
                            header = "RESISTANCE · %",
                            value = if (live) "${uiState.metrics.resistancePercent}" else dash,
                            valueMinWidth = 82.dp,
                            avg = "${uiState.aggregates.avgResistance}",
                            avgTrend = VideoHudLabels.trend(live, uiState.metrics.resistancePercent, uiState.aggregates.avgResistance),
                            best = null,
                            showRightDivider = true,
                            modifier = Modifier.weight(if (showHr) 240f else 280f),
                        )
                    }
                }
            }
        }
        if (showHr) {
            HeartRateDockCell(
                display = VideoHudLabels.heartRate(uiState),
                showRightDivider = true,
                zone = uiState.currentHrZone,
                maxHeartRateBpm = uiState.maxHeartRateBpm.takeIf { uiState.hasHeartRateZones },
                modifier = Modifier.weight(200f),
            )
        }
        TripDockCell(
            uiState = uiState,
            modifier = Modifier.weight(if (showHr) 280f else 348f),
        )
    }
}

@Composable
private fun PrimaryDockCell(
    header: String,
    value: String,
    valueMinWidth: androidx.compose.ui.unit.Dp,
    avg: String,
    avgTrend: Boolean?,
    best: String?,
    showRightDivider: Boolean,
    modifier: Modifier = Modifier,
    valueColor: Color = OrColors.OnBackground,
) {
    Column(
        modifier = modifier
            .dockCellDivider(showRightDivider)
            .padding(horizontal = 12.dp, vertical = OrSpacing.sm),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(OrSpacing.xs),
    ) {
        Text(
            text = header,
            style = VideoHeaderStyle,
            color = OrColors.OnSurfaceMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(OrSpacing.md),
        ) {
            Text(
                text = value,
                style = VideoMetricValueStyle,
                color = valueColor,
                textAlign = TextAlign.End,
                maxLines = 1,
                modifier = Modifier.widthIn(min = valueMinWidth),
            )
            Column(
                modifier = Modifier.height(46.dp),
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                AvgBestLine(label = "AVG", value = avg, trend = avgTrend, reserveTrendSlot = true)
                if (best != null) {
                    AvgBestLine(label = "BEST", value = best, trend = null, reserveTrendSlot = false)
                }
            }
        }
    }
}

@Composable
private fun AvgBestLine(
    label: String,
    value: String,
    trend: Boolean?,
    reserveTrendSlot: Boolean = false,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(OrSpacing.xs),
    ) {
        if (trend != null) {
            Icon(
                imageVector = Icons.Filled.ArrowDropDown,
                contentDescription = if (trend) "above average" else "below average",
                tint = if (trend) OrColors.Success else OrColors.OnSurfaceMuted,
                modifier = Modifier
                    .size(18.dp)
                    .rotate(if (trend) 180f else 0f),
            )
        } else if (reserveTrendSlot) {
            Spacer(Modifier.size(18.dp))
        }
        Text(
            text = label,
            style = VideoFlankLabelStyle,
            color = OrColors.OnSurfaceMuted,
            maxLines = 1,
        )
        Text(
            text = value,
            style = VideoFlankValueStyle,
            color = OrColors.OnBackground,
            maxLines = 1,
        )
    }
}

/** Bright coral-red heart icon (6.3:1 on Surface #181C22, WCAG AA compliant and distinct from Danger). */
private val LiveHeartColor = Color(0xFFFF5A6E)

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
        is VideoHrDisplay.Live -> hrZoneColor(zone)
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

    Column(
        modifier = modifier
            .dockCellDivider(showRightDivider)
            // The gauge's room comes out of the padding and the number, so the dock stays 96 dp.
            .padding(horizontal = 12.dp, vertical = if (showZones) 5.dp else OrSpacing.sm),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(if (showZones) 2.dp else OrSpacing.xs),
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
                text = "HR · BPM",
                style = VideoHeaderStyle,
                color = OrColors.OnSurfaceMuted,
                maxLines = 1,
            )
            if (showZones) {
                Text(
                    text = "Z${(zone ?: HeartRateZone.RECOVERY).number}",
                    style = VideoHeaderStyle.copy(fontWeight = FontWeight.Bold),
                    color = OrColors.OnBackground,
                    maxLines = 1,
                    modifier = if (zone == null) Modifier.spaceOnly() else Modifier,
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
                    showZones -> VideoMetricValueWithGaugeStyle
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
                segmentHeight = 6.dp,
            )
        }
    }
}

@Composable
private fun TripDockCell(
    uiState: InRideUiState,
    modifier: Modifier = Modifier,
) {
    val live = uiState.sensorsAvailable
    val dash = VideoHudLabels.DASH
    val speedValue = if (live) "%.1f".format(uiState.units.speed(uiState.metrics.speedMph)) else dash
    val distanceValue = if (live) "%.2f".format(uiState.units.distance(uiState.distanceMiles)) else dash
    val totalValue = "%.0f".format(uiState.liveOutputKj)

    Box(
        modifier = modifier
            .padding(horizontal = 12.dp, vertical = OrSpacing.sm),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.widthIn(max = 240.dp).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(OrSpacing.xs),
        ) {
            TripRow(label = "SPEED", value = speedValue, unit = uiState.units.speedUnit)
            TripRow(label = "DISTANCE", value = distanceValue, unit = uiState.units.distanceUnit)
            TripRow(label = "TOTAL", value = totalValue, unit = "kJ")
        }
    }
}

@Composable
private fun TripRow(
    label: String,
    value: String,
    unit: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = VideoFlankLabelStyle,
            color = OrColors.OnSurfaceMuted,
            maxLines = 1,
            modifier = Modifier.weight(1f),
        )
        Row(
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(OrSpacing.xs),
        ) {
            Text(
                text = value,
                style = VideoTripValueStyle,
                color = OrColors.OnBackground,
                maxLines = 1,
            )
            Text(
                text = unit,
                style = VideoTripUnitStyle,
                color = OrColors.OnSurfaceMuted,
                maxLines = 1,
                modifier = Modifier.padding(bottom = 1.dp),
            )
        }
    }
}

private fun Modifier.dockCellDivider(enabled: Boolean): Modifier =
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
