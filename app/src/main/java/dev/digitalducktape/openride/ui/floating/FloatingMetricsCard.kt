package dev.digitalducktape.openride.ui.floating

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.digitalducktape.openride.core.ride.LiveAggregates
import dev.digitalducktape.openride.core.ride.PowerZone
import dev.digitalducktape.openride.core.ride.RideSessionState
import dev.digitalducktape.openride.core.sensor.BikeMetrics
import dev.digitalducktape.openride.core.sensor.ConnectionState
import dev.digitalducktape.openride.ui.designsystem.OrColors
import dev.digitalducktape.openride.ui.designsystem.OrIcons
import dev.digitalducktape.openride.ui.designsystem.OrShapes
import dev.digitalducktape.openride.ui.designsystem.OrSize
import dev.digitalducktape.openride.ui.designsystem.OrSpacing
import dev.digitalducktape.openride.ui.designsystem.OrType
import dev.digitalducktape.openride.ui.designsystem.component.OrAccentButton
import dev.digitalducktape.openride.ui.designsystem.component.OrChip
import dev.digitalducktape.openride.ui.designsystem.component.OrSecondaryButton
import dev.digitalducktape.openride.ui.designsystem.component.OrSwitch
import dev.digitalducktape.openride.ui.designsystem.hrZoneColor
import dev.digitalducktape.openride.ui.designsystem.zoneColor
import dev.digitalducktape.openride.ui.designsystem.zoneNumeralColor
import dev.digitalducktape.openride.ui.ride.HrZoneGauge
import dev.digitalducktape.openride.ui.ride.InRideUiState
import dev.digitalducktape.openride.ui.ride.IntervalBlocks
import dev.digitalducktape.openride.ui.ride.IntervalLabels
import dev.digitalducktape.openride.ui.ride.PowerZoneGauge
import dev.digitalducktape.openride.ui.ride.TIMER_ACCENT_WINDOW_SEC
import dev.digitalducktape.openride.ui.ride.intervalColor
import dev.digitalducktape.openride.ui.ride.spaceOnly
import dev.digitalducktape.openride.ui.theme.OpenRideTheme
import kotlin.math.roundToInt

/**
 * What the floating card's buttons do. The card knows nothing about where it lives: the
 * system overlay ([dev.digitalducktape.openride.overlay.RideOverlayService]) and the
 * in-app host ([FloatingMetricsPanel]) each pass their own.
 *
 * @param onOpenApp brings OpenRide forward; `null` hides the button (inside OpenRide itself).
 * @param onClose hides the card for the rest of the ride; `null` hides the option.
 */
class FloatingMetricsActions(
    val onModeChange: (FloatingMode) -> Unit,
    /** A new scale for the card, from the card's settings ([FloatingScale.PRESETS]). */
    val onScaleChange: (Float) -> Unit,
    /** The rider's new choice of compact-row metrics. */
    val onRowChange: (List<FloatingMetricId>) -> Unit,
    val onPauseResume: () -> Unit,
    val onEnd: () -> Unit,
    val onOpenApp: (() -> Unit)? = null,
    val onClose: (() -> Unit)? = null,
    /** "More stats" opened or closed on the full card. */
    val onDetailsChange: (Boolean) -> Unit = {},
    /** See-through switched on or off in the card's settings. */
    val onSeeThroughChange: (Boolean) -> Unit = {},
)

/**
 * The floating live-metrics card (#100): a [FloatingMode.Bubble], a one-row
 * [FloatingMode.Compact] card, or the [FloatingMode.Expanded] card. Stateless apart from the
 * End confirmation and the settings panel, so any host can show it: over other apps, or over
 * an OpenRide screen.
 *
 * The full card leads with the three bike numbers, heart rate and the last minute's graph. Averages, bests
 * and the rest fold away under "More stats" ([details]). Everything about the card itself (its
 * size, the row's metrics, shrinking or hiding it) sits behind one "Card settings" button, so
 * the header has just two controls.
 *
 * [modifier] goes on the card's surface, so a host can add its drag handling there. A tap on
 * the surface (not a button) steps the mode: bubble → compact → expanded → compact.
 *
 * @param scale the card's size, [FloatingScale.MIN]..[FloatingScale.MAX] (hosts pinch to change it).
 * @param row the compact row's metrics, chosen by the rider in the card's settings.
 * @param details "More stats" is open on the full card.
 * @param seeThrough the app underneath shows through the card; text then gets a halo.
 */
@Composable
fun FloatingMetricsCard(
    state: FloatingMetricsState,
    mode: FloatingMode,
    scale: Float,
    row: List<FloatingMetricId>,
    actions: FloatingMetricsActions,
    modifier: Modifier = Modifier,
    details: Boolean = false,
    seeThrough: Boolean = false,
) {
    val density = LocalDensity.current
    val clamped = FloatingScale.clamp(scale)
    val scaled = remember(density, clamped) { Density(density.density * clamped, density.fontScale * clamped) }
    CompositionLocalProvider(LocalDensity provides scaled, LocalSeeThrough provides seeThrough) {
        val tap = Modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
            actions.onModeChange(if (mode == FloatingMode.Compact) FloatingMode.Expanded else FloatingMode.Compact)
        }
        when (mode) {
            FloatingMode.Bubble -> Bubble(state.ride, modifier.then(tap))
            FloatingMode.Compact -> Compact(state.ride, row, actions, modifier.then(tap))
            FloatingMode.Expanded -> Expanded(state, clamped, row, details, seeThrough, actions, modifier.then(tap))
        }
    }
}

/** A card that says the ride was saved, shown by a host after the rider ends it from the card. */
@Composable
fun FloatingRideSavedCard(onOpenApp: (() -> Unit)?, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.cardSurface().padding(start = OrSpacing.md, end = OrSpacing.xs, top = OrSpacing.sm, bottom = OrSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(OrSpacing.md),
    ) {
        Text("Ride saved to History", style = OrType.Subtitle, color = OrColors.OnBackground)
        if (onOpenApp != null) OrAccentButton(text = "See summary", onClick = onOpenApp, icon = OrIcons.OpenApp)
        CardIcon(OrIcons.Close, "Dismiss", onDismiss)
    }
}

// --- Type scale ---------------------------------------------------------------------------------
// One hierarchy across the three views: a big number, a smaller unit beside it, a quiet label.

private val PrimaryValue = TextStyle(fontSize = 40.sp, lineHeight = 44.sp, fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum")
private val CompactHeroValue = TextStyle(
    fontSize = 36.sp,
    lineHeight = 38.sp,
    fontWeight = FontWeight.Bold,
    fontFeatureSettings = "tnum",
    platformStyle = PlatformTextStyle(includeFontPadding = false),
)
private val CompactSecondaryValue = TextStyle(
    fontSize = 26.sp,
    lineHeight = 30.sp,
    fontWeight = FontWeight.Bold,
    fontFeatureSettings = "tnum",
    platformStyle = PlatformTextStyle(includeFontPadding = false),
)
private val CompactEyebrow = TextStyle(
    fontSize = 12.sp,
    lineHeight = 14.sp,
    fontWeight = FontWeight.SemiBold,
    letterSpacing = 0.6.sp,
    platformStyle = PlatformTextStyle(includeFontPadding = false),
)
private val CompactUnit = TextStyle(
    fontSize = 12.sp,
    lineHeight = 14.sp,
    fontWeight = FontWeight.SemiBold,
    platformStyle = PlatformTextStyle(includeFontPadding = false),
)
private val Unit_ = TextStyle(fontSize = 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold)
private val Label = TextStyle(fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium)
private val Clock = TextStyle(fontSize = 28.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum")
private val BubbleHero = TextStyle(fontSize = 30.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum")
private val BubbleValue = TextStyle(fontSize = 20.sp, lineHeight = 21.sp, fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum")
private val BubbleUnit = TextStyle(fontSize = 11.sp, lineHeight = 13.sp, fontWeight = FontWeight.SemiBold)

private val CardColor = OrColors.Background // Exact match to the docked RideMetricsDock surface (#121519)

/** The card is see-through; false outside a card (the "Ride saved" card). */
private val LocalSeeThrough = staticCompositionLocalOf { false }

/** The card's fill: solid so it reads cleanly over any app, or translucent so video shows through. */
private const val SolidAlpha = 0.98f
private const val SeeThroughAlpha = 0.72f

@Composable
private fun cardAlpha(): Float = if (LocalSeeThrough.current) SeeThroughAlpha else SolidAlpha

/** A soft dark halo, so white text holds up over a bright video when the card is see-through. */
private val TextHalo = Shadow(color = Color.Black.copy(alpha = 0.85f), offset = Offset(0f, 1f), blurRadius = 6f)

/** [this] with the halo when the card is see-through. */
@Composable
private fun TextStyle.onCard(): TextStyle =
    if (LocalSeeThrough.current) copy(shadow = TextHalo) else this

@Composable
private fun Modifier.cardSurface(): Modifier {
    // Same sleek rounded-rectangle surface and hairline border as the docked metrics bar, just lifted free.
    val outline = Color.White.copy(alpha = if (LocalSeeThrough.current) 0.22f else 0.14f)
    return clip(OrShapes.Medium).background(CardColor.copy(alpha = cardAlpha())).border(1.dp, outline, OrShapes.Medium)
}

/**
 * The bubble: output across the top half, cadence and resistance in the two bottom quarters, so
 * the three bike numbers stay in view at the smallest size. The ring takes the zone's colour (the
 * rider's accent without an FTP), so effort reads at a glance.
 */
@Composable
private fun Bubble(ride: InRideUiState, modifier: Modifier) {
    val ring = ride.currentZone?.let { zoneColor(it) } ?: OrColors.Accent
    val divider = OrColors.Outline
    val cadence = FloatingMetricsLabels.metric(FloatingMetricId.Cadence, ride)?.value ?: "--"
    val resistance = FloatingMetricsLabels.metric(FloatingMetricId.Resistance, ride)?.value ?: "--"
    val output = FloatingMetricsLabels.output(ride)
    Box(
        modifier = modifier
            .size(BubbleSize)
            .clip(CircleShape)
            .background(CardColor.copy(alpha = cardAlpha()))
            .drawBehind {
                val w = 1.dp.toPx()
                val mid = size.height / 2
                drawLine(divider, Offset(0f, mid), Offset(size.width, mid), w)
                drawLine(divider, Offset(size.width / 2, mid), Offset(size.width / 2, size.height), w)
            }
            .border(4.dp, ring, CircleShape)
            .clearAndSetSemantics {
                contentDescription = if (ride.isPaused) "Paused. $output watts, $cadence rpm, resistance $resistance percent"
                else "$output watts, $cadence rpm, resistance $resistance percent"
            },
    ) {
        Column(Modifier.fillMaxSize()) {
            Column(
                Modifier.weight(1f).fillMaxWidth().padding(top = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(output, style = BubbleHero.onCard(), color = outputColor(ride), maxLines = 1)
                Text(
                    if (ride.isPaused) "paused" else "W",
                    style = BubbleUnit.onCard(),
                    color = if (ride.isPaused) OrColors.Warning else OrColors.OnSurfaceMuted,
                )
            }
            Row(Modifier.weight(1f).fillMaxWidth()) {
                BubbleQuarter(cadence, "rpm", Modifier.weight(1f).padding(start = 12.dp))
                BubbleQuarter(resistance, "%", Modifier.weight(1f).padding(end = 12.dp))
            }
        }
    }
}

/** One bottom quarter of the bubble: a number over its unit, near the middle where the circle is widest. */
@Composable
private fun BubbleQuarter(value: String, unit: String, modifier: Modifier) {
    Column(
        modifier.fillMaxHeight().padding(top = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(value, style = BubbleValue.onCard(), color = OrColors.OnBackground, maxLines = 1, textAlign = TextAlign.Center)
        Text(unit, style = BubbleUnit.onCard(), color = OrColors.OnSurfaceMuted)
    }
}

@Composable
private fun Compact(ride: InRideUiState, row: List<FloatingMetricId>, actions: FloatingMetricsActions, modifier: Modifier) {
    val metrics = FloatingMetricsLabels.compact(ride, row)
    val status = FloatingMetricsLabels.status(ride)
    val interval = FloatingMetricsLabels.interval(ride)
    val cue = ride.intervalCue
    Row(
        modifier = modifier
            .cardSurface()
            .padding(start = OrSpacing.md, end = OrSpacing.xs, top = OrSpacing.sm, bottom = OrSpacing.sm),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(OrSpacing.md),
    ) {
        // A guided workout's countdown takes the clock's place, so the strip stays compact.
        val clockLabel = status ?: interval?.second ?: if (ride.guidedWorkout != null) "Workout done" else "TIME"
        val clockColor = if (cue != null && cue.remainingSec in 1..TIMER_ACCENT_WINDOW_SEC) {
            intervalColor(cue.segment.kind)
        } else {
            OrColors.OnBackground
        }
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Box(Modifier.height(CompactEyebrowHeight), contentAlignment = Alignment.Center) {
                Text(
                    text = clockLabel,
                    style = CompactEyebrow.onCard(),
                    color = if (status != null) OrColors.Warning else cardLabelColor(),
                    maxLines = 1,
                )
            }
            Box(Modifier.height(CompactValueHeight), contentAlignment = Alignment.BottomCenter) {
                Text(
                    text = interval?.first ?: FloatingMetricsLabels.time(ride),
                    style = CompactSecondaryValue.onCard(),
                    color = clockColor,
                    maxLines = 1,
                )
            }
        }
        CompactDivider(Modifier.align(Alignment.CenterVertically))
        Row(
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(OrSpacing.sm),
        ) {
            metrics.forEachIndexed { idx, metric ->
                if (idx > 0) CompactDivider(Modifier.align(Alignment.CenterVertically))
                CompactMetricCell(metric, ride)
            }
        }
        CompactDivider(Modifier.align(Alignment.CenterVertically))
        Box(Modifier.align(Alignment.CenterVertically)) {
            Controls {
                PauseResumeIcon(ride, actions.onPauseResume)
                CardIcon(OrIcons.Expand, "Show full card") { actions.onModeChange(FloatingMode.Expanded) }
            }
        }
    }
}

private val CompactEyebrowHeight = 16.dp
private val CompactValueHeight = 38.dp

@Composable
private fun CompactDivider(modifier: Modifier = Modifier) {
    Box(
        modifier
            .width(1.dp)
            .height(40.dp)
            .background(Color.White.copy(alpha = if (LocalSeeThrough.current) 0.22f else 0.14f)),
    )
}

@Composable
private fun CompactMetricCell(metric: FloatingMetric, ride: InRideUiState) {
    val isOutput = metric.id == FloatingMetricId.Output
    val isHr = metric.id == FloatingMetricId.HeartRate
    val showPowerGauge = isOutput && ride.hasFtp
    val showHrGauge = isHr && ride.hasHeartRateZones
    val valueStyle = if (isOutput) CompactHeroValue else CompactSecondaryValue
    val valueColor = metricColor(metric.id, ride)
    val showInlineUnit = metric.id == FloatingMetricId.Speed ||
        metric.id == FloatingMetricId.Distance ||
        metric.id == FloatingMetricId.TotalOutput
    val minCellWidth = when {
        isOutput -> 94.dp
        isHr -> 82.dp
        else -> 0.dp
    }
    Column(
        modifier = Modifier
            .width(IntrinsicSize.Max)
            .widthIn(min = minCellWidth),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(
            modifier = Modifier.height(CompactEyebrowHeight),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (isHr) {
                val heartTint = when {
                    !ride.heartRateConnected -> OrColors.Warning
                    ride.currentHrZone != null -> hrZoneColor(ride.currentHrZone)
                    else -> Color(0xFFFF6B81)
                }
                Icon(
                    imageVector = OrIcons.Heart,
                    contentDescription = null,
                    tint = heartTint,
                    modifier = Modifier.size(11.dp),
                )
            }
            Text(
                text = compactLabel(metric.id),
                style = CompactEyebrow.onCard(),
                color = cardLabelColor(),
                maxLines = 1,
                softWrap = false,
            )
            if (isOutput) {
                ride.currentZone?.let { zone -> CompactZoneBadge(zone.number, zoneColor(zone)) }
            } else if (isHr) {
                ride.currentHrZone?.let { zone -> CompactZoneBadge(zone.number, hrZoneColor(zone)) }
            }
        }
        Box(
            modifier = Modifier.height(CompactValueHeight),
            contentAlignment = Alignment.BottomCenter,
        ) {
            if (isOutput || isHr) {
                Text(
                    text = "888",
                    style = valueStyle,
                    color = valueColor,
                    maxLines = 1,
                    modifier = Modifier.spaceOnly(),
                )
            }
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = metric.value,
                    style = valueStyle.onCard(),
                    color = valueColor,
                    maxLines = 1,
                    modifier = Modifier.alignByBaseline(),
                )
                if (showInlineUnit) {
                    Spacer(Modifier.width(2.dp))
                    Text(
                        text = metric.unit,
                        style = CompactUnit.onCard(),
                        color = cardLabelColor(),
                        maxLines = 1,
                        modifier = Modifier.alignByBaseline(),
                    )
                }
            }
        }
        if (showPowerGauge) {
            PowerZoneGauge(
                zone = ride.currentZone,
                powerWatts = ride.metrics.powerWatts.takeIf { ride.sensorsAvailable },
                ftpWatts = ride.ftp,
                modifier = Modifier.fillMaxWidth(),
                segmentHeight = 7.dp,
                gap = 2.dp,
                headroom = 0.dp,
                trackBackground = Color.Transparent,
                inactiveSegmentAlpha = 0.35f,
                showMatchstick = false,
            )
        } else if (showHrGauge) {
            HrZoneGauge(
                zone = ride.currentHrZone,
                bpm = ride.heartRateBpm?.takeIf { ride.heartRateConnected },
                maxHeartRateBpm = ride.maxHeartRateBpm,
                modifier = Modifier.fillMaxWidth(),
                segmentHeight = 7.dp,
                gap = 2.dp,
                headroom = 0.dp,
                trackBackground = Color.Transparent,
                inactiveSegmentAlpha = 0.35f,
                showThermometer = false,
            )
        }
    }
}

private fun compactLabel(id: FloatingMetricId): String = when (id) {
    FloatingMetricId.Cadence -> "CAD"
    FloatingMetricId.Output -> "OUTPUT"
    FloatingMetricId.Resistance -> "RES %"
    FloatingMetricId.HeartRate -> "HR"
    FloatingMetricId.Speed -> "SPEED"
    FloatingMetricId.Distance -> "DIST"
    FloatingMetricId.TotalOutput -> "TOTAL"
}

@Composable
private fun CompactZoneBadge(number: Int, color: Color) {
    Text(
        text = "Z$number",
        style = CompactEyebrow.copy(
            fontSize = 11.sp,
            lineHeight = 13.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.sp,
        ),
        color = OrColors.OnBackground,
        maxLines = 1,
        modifier = Modifier
            .background(color.copy(alpha = 0.24f), OrShapes.Pill)
            .border(1.dp, color, OrShapes.Pill)
            .padding(horizontal = 5.dp, vertical = 1.dp)
            .clearAndSetSemantics {}, // The gauge announces this zone, so TalkBack only reads it once.
    )
}

@Composable
private fun Expanded(
    state: FloatingMetricsState,
    scale: Float,
    row: List<FloatingMetricId>,
    details: Boolean,
    seeThrough: Boolean,
    actions: FloatingMetricsActions,
    modifier: Modifier,
) {
    val ride = state.ride
    var confirmingEnd by remember { mutableStateOf(false) }
    var settingsOpen by remember { mutableStateOf(false) }

    // The settings panel is always solid, so its options read over any video; the rider's
    // see-through comes back on Done.
    CompositionLocalProvider(LocalSeeThrough provides (seeThrough && !settingsOpen)) {
        Column(modifier = modifier.cardSurface().width(ExpandedWidth).padding(OrSpacing.lg)) {
            // Header: the clock and why it isn't moving, then two controls.
            Row(verticalAlignment = Alignment.CenterVertically) {
                val status = FloatingMetricsLabels.status(ride)
                val cue = ride.intervalCue
                val interval = FloatingMetricsLabels.interval(ride)
                Text(
                    interval?.first ?: FloatingMetricsLabels.time(ride),
                    style = Clock.onCard(),
                    color = if (cue != null && cue.remainingSec in 1..TIMER_ACCENT_WINDOW_SEC) {
                        intervalColor(cue.segment.kind)
                    } else {
                        OrColors.OnBackground
                    },
                )
                Spacer(Modifier.width(OrSpacing.md))
                when {
                    status != null -> Pill(status, OrColors.Warning)
                    cue != null && interval != null -> Column {
                        Text(interval.second, style = OrType.Subtitle.onCard(), color = OrColors.OnBackground, maxLines = 1)
                        Text("Aim for ${IntervalLabels.cadence(cue.segment.effectiveCadence)} rpm", style = Label.onCard(), color = cardLabelColor(), maxLines = 1)
                    }
                    ride.guidedWorkout != null -> Pill("Workout done", OrColors.Success)
                }
                Spacer(Modifier.weight(1f))
                if (settingsOpen) {
                    TextAction("Done") { settingsOpen = false }
                } else {
                    Controls {
                        CardIcon(OrIcons.Settings, "Card settings") { settingsOpen = true }
                        CardIcon(OrIcons.Collapse, "Show less") { actions.onModeChange(FloatingMode.Compact) }
                    }
                }
            }

            if (settingsOpen) {
                CardSettings(scale, row, seeThrough, actions)
                return@Column
            }

            val workout = ride.guidedWorkout
            if (workout != null && ride.intervalCue != null) {
                Spacer(Modifier.height(OrSpacing.sm))
                IntervalBlocks(workout, ride.intervalPositionSec, Modifier.fillMaxWidth().height(44.dp), ground = OrColors.Surface)
            }

            Spacer(Modifier.height(OrSpacing.md))
            // Equal-size live readings, including HR when a strap is paired or streaming.
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(OrSpacing.sm),
            ) {
                FloatingMetricsLabels.primary(ride).forEach { metric ->
                    MetricStat(
                        metric = metric,
                        ride = ride,
                        valueStyle = PrimaryValue,
                        modifier = Modifier.weight(1f),
                        swatch = graphSwatch(metric.id, ride),
                        includePowerGauge = false,
                    )
                }
            }

            // Full-width labeled Power Zone meter (1-7 + exact watt boundary lines) when FTP is set.
            val ftp = ride.ftp?.takeIf { it > 0 }
            if (ftp != null) {
                Spacer(Modifier.height(OrSpacing.sm))
                ExpandedPowerZoneBar(ride = ride, ftpWatts = ftp, modifier = Modifier.fillMaxWidth())
            }

            Spacer(Modifier.height(OrSpacing.md))
            LiveGraph(
                power = state.powerHistory,
                cadence = state.cadenceHistory,
                powerColor = graphPowerColor(ride),
                ftpWatts = ftp,
                modifier = Modifier.fillMaxWidth(),
            )

            // More stats: folded away by default; the rider opens it once and it stays open.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = OrSize.TouchMin)
                    .clickable { actions.onDetailsChange(!details) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("More stats", style = Label.onCard(), color = OrColors.OnSurfaceMuted)
                Icon(
                    OrIcons.Expand,
                    contentDescription = if (details) "Hide more stats" else "Show more stats",
                    tint = OrColors.OnSurfaceMuted,
                    modifier = Modifier.size(20.dp).rotate(if (details) 180f else 0f),
                )
            }
            AnimatedVisibility(visible = details, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                DetailsGrid(FloatingMetricsLabels.details(ride))
            }

            Spacer(Modifier.height(if (details) OrSpacing.md else OrSpacing.sm))
            if (confirmingEnd) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrSpacing.sm)) {
                    Text("End and save?", style = OrType.Body.onCard(), color = OrColors.OnBackground, modifier = Modifier.weight(1f))
                    OrSecondaryButton(text = "Keep riding", onClick = { confirmingEnd = false }, modifier = Modifier.buttonScrim())
                    OrAccentButton(text = "End ride", onClick = {
                        confirmingEnd = false
                        actions.onEnd()
                    })
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrSpacing.md)) {
                    OrSecondaryButton(
                        text = if (ride.isPaused) "Resume" else "Pause",
                        icon = if (ride.isPaused) OrIcons.Play else OrIcons.Pause,
                        onClick = actions.onPauseResume,
                        modifier = Modifier.buttonScrim(),
                    )
                    OrSecondaryButton(text = "End", icon = OrIcons.Stop, onClick = { confirmingEnd = true }, modifier = Modifier.buttonScrim())
                    Spacer(Modifier.weight(1f))
                    actions.onOpenApp?.let { TextAction("Open OpenRide", OrIcons.OpenApp, it) }
                }
            }
        }
    }
}

/**
 * The card's own settings, in place of the numbers: its size, what the collapsed row shows,
 * and shrinking or hiding it.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CardSettings(scale: Float, row: List<FloatingMetricId>, seeThrough: Boolean, actions: FloatingMetricsActions) {
    Column(Modifier.padding(top = OrSpacing.md), verticalArrangement = Arrangement.spacedBy(OrSpacing.sm)) {
        SettingsHeading("Card size")
        Row(horizontalArrangement = Arrangement.spacedBy(OrSpacing.sm)) {
            val current = FloatingScale.label(scale)
            FloatingScale.PRESETS.forEachIndexed { i, preset ->
                val name = FloatingScale.NAMES[i]
                OrChip(text = name, selected = current == FloatingScale.label(preset), onClick = { actions.onScaleChange(preset) })
            }
        }
        Text("Or pinch the card to any size.", style = Label.onCard(), color = OrColors.OnSurfaceMuted)

        Spacer(Modifier.height(OrSpacing.xs))
        // One switch, the whole row a target: easy to hit from the saddle.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = OrSize.TouchMin)
                .clip(OrShapes.Small)
                .clickable { actions.onSeeThroughChange(!seeThrough) },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                SettingsHeading("See-through")
                Text("Shows the app behind the card", style = Label, color = OrColors.OnSurfaceMuted)
            }
            OrSwitch(checked = seeThrough, onCheckedChange = actions.onSeeThroughChange, contentDescription = "See-through")
        }

        Spacer(Modifier.height(OrSpacing.xs))
        SettingsHeading("Collapsed row shows (up to ${FloatingMetricId.MAX_ROW})")
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(OrSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(OrSpacing.sm),
        ) {
            FloatingMetricId.entries.forEach { id ->
                OrChip(text = id.label, selected = id in row, onClick = { actions.onRowChange(FloatingMetricId.toggle(row, id)) })
            }
        }

        Spacer(Modifier.height(OrSpacing.xs))
        Row(horizontalArrangement = Arrangement.spacedBy(OrSpacing.sm)) {
            OrSecondaryButton(text = "Shrink to bubble", onClick = { actions.onModeChange(FloatingMode.Bubble) })
            actions.onClose?.let { OrSecondaryButton(text = "Hide until I leave OpenRide", onClick = it) }
        }
    }
}

@Composable
private fun SettingsHeading(text: String) {
    Text(text, style = OrType.Caption.copy(fontWeight = FontWeight.SemiBold).onCard(), color = OrColors.OnBackground)
}

/** "More stats": two columns of label and value. Live metrics stay in the main row. */
@Composable
private fun DetailsGrid(items: List<Pair<String, String>>) {
    Column(verticalArrangement = Arrangement.spacedBy(OrSpacing.xs)) {
        items.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(OrSpacing.lg)) {
                pair.forEach { (label, value) ->
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                        Text(label, style = Label.onCard(), color = cardLabelColor(), modifier = Modifier.weight(1f))
                        Text(value, style = OrType.Caption.copy(fontWeight = FontWeight.SemiBold).onCard(), color = OrColors.OnBackground)
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

/** White secondary text over video has better contrast than the muted solid-card text. */
@Composable
private fun cardLabelColor(): Color = if (LocalSeeThrough.current) OrColors.OnBackground else OrColors.OnSurfaceMuted

/** Both zone-enabled metrics use the same value, unit, label and bottom-aligned gauge layout. */
@Composable
private fun MetricStat(
    metric: FloatingMetric,
    ride: InRideUiState,
    valueStyle: TextStyle,
    modifier: Modifier,
    swatch: Color? = null,
    includePowerGauge: Boolean = true,
) {
    val powerGauge = includePowerGauge && metric.id == FloatingMetricId.Output && ride.hasFtp
    val hrGauge = metric.id == FloatingMetricId.HeartRate && ride.hasHeartRateZones
    val powerZone = ride.currentZone
    val hrZone = ride.currentHrZone
    val labelBadge: (@Composable () -> Unit)? = when {
        metric.id == FloatingMetricId.Output && powerZone != null -> ({
            CompactZoneBadge(powerZone.number, zoneColor(powerZone))
        })
        metric.id == FloatingMetricId.HeartRate && hrZone != null -> ({
            CompactZoneBadge(hrZone.number, hrZoneColor(hrZone))
        })
        else -> null
    }
    Stat(
        value = metric.value,
        unit = metric.unit,
        label = metric.label,
        valueStyle = valueStyle,
        modifier = modifier,
        valueColor = metricColor(metric.id, ride),
        swatch = swatch,
        labelBadge = labelBadge,
        // Reserve the normal three-digit width even without zones, so the rail does not
        // resize at 99/100 watts or when the HR signal changes digits.
        minimumValue = if (metric.id == FloatingMetricId.Output || metric.id == FloatingMetricId.HeartRate) "888" else null,
        footer = when {
            powerGauge -> ({ FloatingPowerGauge(ride) })
            hrGauge -> ({ FloatingHrGauge(ride) })
            else -> null
        },
    )
}

/** A number with its unit beside it, a quiet label under it, and an optional zone footer. */
@Composable
private fun Stat(
    value: String,
    unit: String?,
    label: String,
    valueStyle: TextStyle,
    modifier: Modifier = Modifier,
    valueColor: Color = OrColors.OnBackground,
    labelColor: Color = cardLabelColor(),
    swatch: Color? = null,
    labelBadge: (@Composable () -> Unit)? = null,
    minimumValue: String? = null,
    footer: (@Composable () -> Unit)? = null,
) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(contentAlignment = Alignment.Center) {
            if (minimumValue != null) {
                StatValue(minimumValue, unit, valueStyle, valueColor, Modifier.spaceOnly())
            }
            StatValue(value, unit, valueStyle, valueColor)
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (swatch != null) {
                Box(Modifier.size(width = 12.dp, height = 3.dp).background(swatch, CircleShape))
            }
            Text(label, style = Label.onCard(), color = labelColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
            labelBadge?.invoke()
        }
        if (footer != null) {
            Spacer(Modifier.height(OrSpacing.xs))
            footer()
        }
    }
}

/** Full-width labeled FTP meter inside the Expanded floating card (~340 dp bar with 1–7 + watt boundaries). */
@Composable
private fun ExpandedPowerZoneBar(
    ride: InRideUiState,
    ftpWatts: Int,
    modifier: Modifier = Modifier,
) {
    val zone = if (ride.sensorsAvailable) ride.currentZone else null
    val pctFtp = if (ride.sensorsAvailable) {
        ((ride.metrics.powerWatts.toDouble() / ftpWatts.toDouble()) * 100.0).roundToInt().coerceIn(0, 999)
    } else {
        null
    }
    Row(
        modifier = modifier
            .background(OrColors.Surface.copy(alpha = if (LocalSeeThrough.current) 0.55f else 1f), OrShapes.Small)
            .padding(horizontal = OrSpacing.md, vertical = OrSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(OrSpacing.md),
    ) {
        Column(
            modifier = Modifier.width(96.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = "ZONE ${zone?.number ?: "-"}",
                style = CompactEyebrow.copy(fontWeight = FontWeight.Bold).onCard(),
                color = OrColors.OnBackground,
                maxLines = 1,
            )
            Text(
                text = zone?.label ?: "Offline",
                style = CompactEyebrow.copy(fontSize = 12.sp, letterSpacing = 0.sp).onCard(),
                color = cardLabelColor(),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }
        PowerZoneGauge(
            zone = zone,
            powerWatts = ride.metrics.powerWatts.takeIf { ride.sensorsAvailable },
            ftpWatts = ftpWatts,
            modifier = Modifier.weight(1f),
            segmentHeight = 14.dp,
            gap = 2.dp,
            headroom = 0.dp,
            trackBackground = Color.Transparent,
            inactiveSegmentAlpha = 0.35f,
            showZoneNumbers = true,
            showBoundaryWatts = true,
            uniformSegmentHeight = true,
            showMatchstick = false,
        )
        Column(
            modifier = Modifier.width(60.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = "FTP",
                style = CompactEyebrow.copy(fontSize = 12.sp).onCard(),
                color = cardLabelColor(),
                maxLines = 1,
            )
            Text(
                text = pctFtp?.let { "$it%" } ?: "--",
                style = Label.copy(fontSize = 18.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum").onCard(),
                color = OrColors.OnBackground,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
private fun StatValue(value: String, unit: String?, style: TextStyle, color: Color, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.Bottom) {
        Text(value, style = style.onCard(), color = color, maxLines = 1, modifier = Modifier.alignByBaseline())
        if (unit != null) {
            Spacer(Modifier.width(3.dp))
            Text(unit, style = Unit_.onCard(), color = cardLabelColor(), modifier = Modifier.alignByBaseline())
        }
    }
}

private val InRideUiState.hasFtp: Boolean get() = ftp != null && ftp > 0

@Composable
private fun FloatingPowerGauge(ride: InRideUiState) {
    PowerZoneGauge(
        zone = ride.currentZone,
        powerWatts = ride.metrics.powerWatts.takeIf { ride.sensorsAvailable },
        ftpWatts = ride.ftp,
        modifier = Modifier.fillMaxWidth(),
        segmentHeight = 7.dp,
        gap = 2.dp,
        headroom = 0.dp,
        trackBackground = Color.Transparent,
        inactiveSegmentAlpha = 0.35f,
        showMatchstick = false,
    )
}

@Composable
private fun FloatingHrGauge(ride: InRideUiState) {
    HrZoneGauge(
        zone = ride.currentHrZone,
        bpm = ride.heartRateBpm?.takeIf { ride.heartRateConnected },
        maxHeartRateBpm = ride.maxHeartRateBpm,
        modifier = Modifier.fillMaxWidth(),
        segmentHeight = 7.dp,
        gap = 2.dp,
        headroom = 0.dp,
        trackBackground = Color.Transparent,
        inactiveSegmentAlpha = 0.35f,
        showThermometer = false,
    )
}

/** A short status or zone tag beside the clock. */
@Composable
private fun Pill(text: String, color: Color) {
    Text(
        text,
        style = Label.copy(fontWeight = FontWeight.SemiBold).onCard(),
        color = color,
        modifier = Modifier
            .clip(OrShapes.Pill)
            .background(if (LocalSeeThrough.current) CardColor.copy(alpha = ScrimAlpha) else Color.Transparent)
            .background(color.copy(alpha = 0.16f))
            .padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

/** A quiet text button (Done, Open OpenRide). */
@Composable
private fun TextAction(text: String, icon: ImageVector? = null, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .heightIn(min = OrSize.TouchMin)
            .widthIn(min = OrSize.TouchMin)
            .buttonScrim()
            .clip(OrShapes.Small)
            .clickable(onClick = onClick)
            .padding(horizontal = OrSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(text, style = OrType.Button.onCard(), color = OrColors.Accent)
        if (icon != null) Icon(icon, contentDescription = null, tint = OrColors.Accent, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun PauseResumeIcon(ride: InRideUiState, onClick: () -> Unit) {
    if (ride.isPaused) CardIcon(OrIcons.Play, "Resume ride", onClick) else CardIcon(OrIcons.Pause, "Pause ride", onClick)
}

@Composable
private fun CardIcon(icon: ImageVector, description: String, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(OrSize.TouchMin)) {
        Icon(icon, contentDescription = description, tint = OrColors.OnBackground)
    }
}

/**
 * A group of the card's controls. On a see-through card the group sits on one dark pill, so its
 * icons hold up over a white video; on a solid card it's just a row.
 */
@Composable
private fun Controls(content: @Composable () -> Unit) {
    val scrim = if (LocalSeeThrough.current) Modifier.background(CardColor.copy(alpha = ScrimAlpha), OrShapes.Pill)
    else Modifier
    Row(
        scrim,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(OrSpacing.sm),
    ) { content() }
}

/** A dark backing for a button on a see-through card; nothing on a solid one. */
@Composable
private fun Modifier.buttonScrim(): Modifier =
    if (LocalSeeThrough.current) background(CardColor.copy(alpha = ScrimAlpha), OrShapes.Small) else this

private const val ScrimAlpha = 0.7f

/** Output and heart rate in their zone colours on solid cards; other numbers plain. */
@Composable
private fun metricColor(id: FloatingMetricId, ride: InRideUiState): Color = when (id) {
    FloatingMetricId.Output -> outputColor(ride)
    FloatingMetricId.HeartRate -> heartRateColor(ride)
    else -> OrColors.OnBackground
}

/** Heart rate stays crisp white so Output is the single zone-colored numeral; heart/pill/gauge carry HR zone color. */
@Composable
private fun heartRateColor(ride: InRideUiState): Color = OrColors.OnBackground

/** Output in its zone's colour (Z1 stays white for contrast), plain white without an FTP or on a see-through card. */
@Composable
private fun outputColor(ride: InRideUiState): Color =
    // Over video a zone colour can match what's behind it, so a see-through card keeps the number
    // white and leaves the zone to the ring, gauge, graph and tag.
    if (LocalSeeThrough.current) OrColors.OnBackground
    else zoneNumeralColor(ride.currentZone)

/** The output line takes the zone's colour, or the rider's accent without an FTP. */
@Composable
private fun graphPowerColor(ride: InRideUiState): Color = ride.currentZone?.let { zoneColor(it) } ?: OrColors.Accent

/** Grey, so it never reads as a zone colour. */
private val CadenceLine = OrColors.OnSurfaceMuted

/** The graph line a big number is drawn as, if any. */
@Composable
private fun graphSwatch(id: FloatingMetricId, ride: InRideUiState): Color? = when (id) {
    FloatingMetricId.Output -> graphPowerColor(ride)
    FloatingMetricId.Cadence -> CadenceLine
    else -> null
}

/**
 * The last minute of output and cadence as two lines, each on its own scale from zero (#100: "live
 * power and cadence graphs"). Fixed to [FloatingMetricsState.HISTORY_SECONDS] wide, so the lines
 * fill in from the left over the first minute rather than stretching. The swatches under the
 * numbers above say which line is which.
 */
@Composable
private fun LiveGraph(
    power: List<Int>,
    cadence: List<Int>,
    powerColor: Color,
    ftpWatts: Int?,
    modifier: Modifier,
) {
    val baseline = OrColors.Divider
    val seeThrough = LocalSeeThrough.current
    Canvas(modifier.height(GraphHeight).clearAndSetGraphSemantics()) {
        drawLine(baseline, start = Offset(0f, size.height), end = Offset(size.width, size.height))
        val step = size.width / (FloatingMetricsState.HISTORY_SECONDS - 1)
        val powerPeak = (maxOf(power.maxOrNull() ?: 0, ftpWatts ?: 0) * 1.25f).coerceAtLeast(1f)
        if (ftpWatts != null && ftpWatts > 0) {
            val ftpY = (size.height - (ftpWatts.toFloat() / powerPeak) * size.height).coerceIn(2.dp.toPx(), size.height - 2.dp.toPx())
            drawLine(
                color = Color.White.copy(alpha = 0.38f),
                start = Offset(0f, ftpY),
                end = Offset(size.width, ftpY),
                strokeWidth = 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f),
            )
        }
        // Cadence on its own scale (at least 120 rpm).
        if (cadence.size >= 2) {
            val peak = (maxOf(cadence.max(), 120) * 1.25f).coerceAtLeast(1f)
            val path = Path()
            cadence.forEachIndexed { i, value ->
                val x = i * step
                val y = size.height - (value.toFloat() / peak) * size.height
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            if (seeThrough) {
                drawPath(path, OrColors.Background, style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round))
            }
            drawPath(path, CadenceLine, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))
        }
        // Output trace: zone-colored by segment when FTP is set (matching the docked sparkline).
        if (power.size >= 2) {
            val strokePx = 3.dp.toPx()
            if (ftpWatts != null && ftpWatts > 0) {
                for (i in 1 until power.size) {
                    val x0 = (i - 1) * step
                    val y0 = size.height - (power[i - 1].toFloat() / powerPeak) * size.height
                    val x1 = i * step
                    val y1 = size.height - (power[i].toFloat() / powerPeak) * size.height
                    val segColor = zoneColor(PowerZone.forPower(power[i - 1], ftpWatts))
                    if (seeThrough) {
                        drawLine(OrColors.Background, Offset(x0, y0), Offset(x1, y1), strokeWidth = strokePx + 2.dp.toPx(), cap = StrokeCap.Round)
                    }
                    drawLine(segColor, Offset(x0, y0), Offset(x1, y1), strokeWidth = strokePx, cap = StrokeCap.Round)
                }
            } else {
                val path = Path()
                power.forEachIndexed { i, value ->
                    val x = i * step
                    val y = size.height - (value.toFloat() / powerPeak) * size.height
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                if (seeThrough) {
                    drawPath(path, OrColors.Background, style = Stroke(width = strokePx + 2.dp.toPx(), cap = StrokeCap.Round))
                }
                drawPath(path, powerColor, style = Stroke(width = strokePx, cap = StrokeCap.Round))
            }
        }
    }
}

/** The graph says "Last minute of output and cadence" to TalkBack, in place of the legend it no longer shows. */
private fun Modifier.clearAndSetGraphSemantics(): Modifier =
    clearAndSetSemantics { contentDescription = "Last minute of output and cadence" }

private val BubbleSize = 124.dp
/** Fixed, not "at least": its graph and header fill what they're given, which over another app is the whole screen. */
private val ExpandedWidth = 560.dp
private val GraphHeight = 72.dp

@Preview(widthDp = 1280, heightDp = 720, backgroundColor = 0xFF444444, showBackground = true)
@Composable
private fun FloatingMetricsCardPreview() = FloatingMetricsPreviewContent(210, 185, false)

@Preview(widthDp = 1280, heightDp = 720, backgroundColor = 0xFF777777, showBackground = true)
@Composable
private fun FloatingMetricsSeeThroughPreview() = FloatingMetricsPreviewContent(210, 185, true)

@Preview(widthDp = 1280, heightDp = 720, backgroundColor = 0xFF777777, showBackground = true)
@Composable
private fun FloatingMetricsWithoutZonesPreview() = FloatingMetricsPreviewContent(null, null, true)

@Preview(widthDp = 1280, heightDp = 720, backgroundColor = 0xFF444444, showBackground = true)
@Composable
private fun FloatingMetricsSolidWithoutZonesPreview() = FloatingMetricsPreviewContent(null, null, false)

@Composable
private fun FloatingMetricsPreviewContent(ftp: Int?, maxHr: Int?, seeThrough: Boolean) {
    val ride = InRideUiState(
        elapsedSec = 754,
        sessionState = RideSessionState.Active,
        metrics = BikeMetrics(cadenceRpm = 88, resistancePercent = 42, powerWatts = 186, speedMph = 19.4),
        aggregates = LiveAggregates(avgCadence = 84, maxCadence = 102, avgPower = 161, maxPower = 244, avgResistance = 39, outputKj = 121.394),
        distanceMiles = 3.92,
        ftp = ftp,
        maxHeartRateBpm = maxHr,
        heartRateBpm = 138,
        heartRateConnectionState = ConnectionState.Connected,
        heartRatePaired = true,
    )
    val state = FloatingMetricsState(ride, List(60) { 150 + (it * 7) % 60 }, List(60) { 80 + (it * 3) % 15 })
    val actions = FloatingMetricsActions({}, {}, {}, {}, {}, onOpenApp = {}, onClose = {})
    val row = FloatingMetricId.DEFAULT_ROW
    OpenRideTheme {
        Column(Modifier.padding(OrSpacing.md), verticalArrangement = Arrangement.spacedBy(OrSpacing.md)) {
            Row(horizontalArrangement = Arrangement.spacedBy(OrSpacing.md), verticalAlignment = Alignment.CenterVertically) {
                FloatingMetricsCard(state, FloatingMode.Bubble, 1f, row, actions, seeThrough = seeThrough)
                FloatingMetricsCard(state, FloatingMode.Compact, 1f, row, actions, seeThrough = seeThrough)
            }
            FloatingMetricsCard(state, FloatingMode.Expanded, 1f, row, actions, details = true, seeThrough = seeThrough)
        }
    }
}
