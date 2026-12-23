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
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.digitalducktape.openride.core.ride.HeartRateZone
import dev.digitalducktape.openride.core.ride.LiveAggregates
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
import dev.digitalducktape.openride.ui.ride.HrZoneGauge
import dev.digitalducktape.openride.ui.ride.HrZonePill
import dev.digitalducktape.openride.ui.ride.InRideUiState
import dev.digitalducktape.openride.ui.ride.PowerZoneGauge
import dev.digitalducktape.openride.ui.ride.spaceOnly
import dev.digitalducktape.openride.ui.theme.OpenRideTheme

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
 * The full card leads with the three bike numbers and the last minute's graph. Averages, bests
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

private val HeroValue = TextStyle(fontSize = 56.sp, lineHeight = 58.sp, fontWeight = FontWeight.Bold)
private val PrimaryValue = TextStyle(fontSize = 40.sp, lineHeight = 44.sp, fontWeight = FontWeight.Bold)
private val RowValue = TextStyle(fontSize = 30.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold)
private val Unit_ = TextStyle(fontSize = 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold)
private val Label = TextStyle(fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium)
private val Clock = TextStyle(fontSize = 28.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold)
private val BubbleHero = TextStyle(fontSize = 30.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold)
private val BubbleValue = TextStyle(fontSize = 20.sp, lineHeight = 21.sp, fontWeight = FontWeight.Bold)
private val BubbleUnit = TextStyle(fontSize = 11.sp, lineHeight = 13.sp, fontWeight = FontWeight.SemiBold)

private val CardColor = Color(0xFF181C22) // OrColors.Surface

/** The card is see-through; false outside a card (the "Ride saved" card). */
private val LocalSeeThrough = staticCompositionLocalOf { false }

/** The card's fill: nearly opaque so it reads over bright video, or half, so the video shows through. */
private const val SolidAlpha = 0.94f
private const val SeeThroughAlpha = 0.5f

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
    // The outline fades with the fill, so a see-through card is mostly numbers over the video.
    val outline = OrColors.Outline.copy(alpha = if (LocalSeeThrough.current) 0.5f else 1f)
    return clip(OrShapes.Large).background(CardColor.copy(alpha = cardAlpha())).border(1.dp, outline, OrShapes.Large)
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
    val showPowerGauge = ride.hasFtp && metrics.any { it.id == FloatingMetricId.Output }
    Row(
        modifier = modifier.cardSurface().padding(start = OrSpacing.lg, end = OrSpacing.xs, top = OrSpacing.sm, bottom = OrSpacing.sm),
        verticalAlignment = if (showPowerGauge) Alignment.Top else Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(OrSpacing.lg),
    ) {
        Stat(
            value = FloatingMetricsLabels.time(ride),
            unit = null,
            label = FloatingMetricsLabels.status(ride) ?: "Time",
            valueStyle = RowValue,
            labelColor = if (FloatingMetricsLabels.status(ride) != null) OrColors.Warning else OrColors.OnSurfaceMuted,
        )
        metrics.forEach { metric ->
            val showHrZones = metric.id == FloatingMetricId.HeartRate && ride.hasHeartRateZones
            val hrZone = ride.currentHrZone
            if (showHrZones) {
                CompactHeartRateStat(
                    metric = metric,
                    zone = hrZone,
                    bpm = ride.heartRateBpm?.takeIf { ride.heartRateConnected },
                    maxHeartRateBpm = ride.maxHeartRateBpm,
                    valueColor = metricColor(metric.id, ride),
                )
            } else {
                val showPowerZones = showPowerGauge && metric.id == FloatingMetricId.Output
                Stat(
                    metric.value, metric.unit, metric.label, RowValue,
                    modifier = if (showPowerZones) Modifier.width(IntrinsicSize.Max) else Modifier,
                    valueColor = metricColor(metric.id, ride),
                    footer = if (showPowerZones) ({ FloatingPowerGauge(ride) }) else null,
                )
            }
        }
        Box(Modifier.align(Alignment.CenterVertically)) {
            Controls {
                PauseResumeIcon(ride, actions.onPauseResume)
                CardIcon(OrIcons.Expand, "Show full card") { actions.onModeChange(FloatingMode.Expanded) }
            }
        }
    }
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
            // Header: the clock and why it isn't moving (or the zone), then two controls.
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(FloatingMetricsLabels.time(ride), style = Clock.onCard(), color = OrColors.OnBackground)
                Spacer(Modifier.width(OrSpacing.md))
                val status = FloatingMetricsLabels.status(ride)
                val zone = FloatingMetricsLabels.zone(ride)
                when {
                    status != null -> Pill(status, OrColors.Warning)
                    zone != null -> Pill(zone, ride.currentZone?.let { zoneColor(it) } ?: OrColors.OnBackground)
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

            Spacer(Modifier.height(OrSpacing.md))
            // The three bike numbers, evenly across the card; output leads, in its zone colour.
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                val big = FloatingMetricsLabels.primary(ride)
                big.forEach { metric ->
                    Stat(
                        value = metric.value,
                        unit = metric.unit,
                        label = metric.label,
                        valueStyle = if (metric.id == FloatingMetricId.Output) HeroValue else PrimaryValue,
                        valueColor = metricColor(metric.id, ride),
                        swatch = graphSwatch(metric.id, ride),
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            if (ride.hasFtp) {
                Row(Modifier.fillMaxWidth()) {
                    Box(Modifier.weight(1f).padding(end = OrSpacing.md)) {
                        FloatingPowerGauge(ride)
                    }
                    Spacer(Modifier.weight(2f))
                }
            }

            Spacer(Modifier.height(OrSpacing.md))
            LiveGraph(state.powerHistory, state.cadenceHistory, graphPowerColor(ride), Modifier.fillMaxWidth())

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
                DetailsGrid(FloatingMetricsLabels.details(ride), ride)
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
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrSpacing.sm)) {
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

/** "More stats": two columns of label and value, with the HR zone gauge on the Heart rate cell. */
@Composable
private fun DetailsGrid(items: List<Pair<String, String>>, ride: InRideUiState) {
    Column(verticalArrangement = Arrangement.spacedBy(OrSpacing.xs)) {
        items.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(OrSpacing.lg)) {
                pair.forEach { (label, value) ->
                    val isHr = label == FloatingMetricId.HeartRate.label && ride.hasHeartRateZones
                    Column(Modifier.weight(1f)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(label, style = Label.onCard(), color = OrColors.OnSurfaceMuted, modifier = Modifier.weight(1f))
                            if (isHr) {
                                // The pill is taller than the text: it keeps its room while the signal is out, so the card keeps its size.
                                Box(if (ride.currentHrZone == null) Modifier.spaceOnly() else Modifier) {
                                    HrZonePill(
                                        zone = ride.currentHrZone ?: HeartRateZone.RECOVERY,
                                        containerColor = if (LocalSeeThrough.current) CardColor.copy(alpha = ScrimAlpha) else OrColors.SurfaceRaised,
                                        modifier = Modifier.padding(end = 6.dp),
                                    )
                                }
                            }
                            Text(value, style = OrType.Caption.copy(fontWeight = FontWeight.SemiBold).onCard(), color = OrColors.OnBackground)
                        }
                        if (isHr) {
                            HrZoneGauge(
                                zone = ride.currentHrZone,
                                bpm = ride.heartRateBpm?.takeIf { ride.heartRateConnected },
                                maxHeartRateBpm = ride.maxHeartRateBpm,
                                modifier = Modifier.fillMaxWidth().padding(top = 3.dp),
                                segmentHeight = 4.dp,
                                gap = 2.dp,
                            )
                        }
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

/**
 * A number with its unit beside it and a quiet label under it ("186 W" / "Output"). [swatch]
 * marks a number with its graph line's colour, so the graph needs no legend.
 */
@Composable
private fun Stat(
    value: String,
    unit: String?,
    label: String,
    valueStyle: TextStyle,
    modifier: Modifier = Modifier,
    valueColor: Color = OrColors.OnBackground,
    labelColor: Color = OrColors.OnSurfaceMuted,
    swatch: Color? = null,
    footer: (@Composable () -> Unit)? = null,
) {
    Column(modifier) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(value, style = valueStyle.onCard(), color = valueColor, maxLines = 1)
            if (unit != null) {
                Spacer(Modifier.width(3.dp))
                Text(unit, style = Unit_.onCard(), color = OrColors.OnSurfaceMuted, modifier = Modifier.padding(bottom = 4.dp))
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (swatch != null) {
                Box(Modifier.size(width = 12.dp, height = 3.dp).background(swatch, CircleShape))
                Spacer(Modifier.width(6.dp))
            }
            Text(label, style = Label.onCard(), color = labelColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        footer?.invoke()
    }
}

private val InRideUiState.hasFtp: Boolean get() = ftp != null && ftp > 0

/** The dock's power spectrum and outlined position marker, sized to the existing Output cell. */
@Composable
private fun FloatingPowerGauge(ride: InRideUiState) {
    PowerZoneGauge(
        zone = ride.currentZone,
        powerWatts = ride.metrics.powerWatts.takeIf { ride.sensorsAvailable },
        ftpWatts = ride.ftp,
        modifier = Modifier.fillMaxWidth(),
        segmentHeight = 6.dp,
        gap = 2.dp,
        allowMatchstick = false,
    )
}

/**
 * Compact-row heart rate stat with the 5-segment gauge tucked inline inside the label row so the
 * BPM numeral stays aligned on the exact same vertical baseline as Output, Cadence and Resistance.
 * On see-through cards, keeps the numeral white and adds a solid-backed zone pill beside the unit.
 * The stat is always as wide as a three-digit reading with its zone, so the card keeps its size
 * when the heart-rate signal drops out and comes back.
 */
@Composable
private fun CompactHeartRateStat(
    metric: FloatingMetric,
    zone: HeartRateZone?,
    bpm: Int?,
    maxHeartRateBpm: Int?,
    valueColor: Color,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        Box {
            CompactHeartRateValue(WidestBpm, metric.unit, HeartRateZone.PEAK, valueColor, Modifier.spaceOnly())
            CompactHeartRateValue(metric.value, metric.unit, zone, valueColor)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            HrZoneGauge(
                zone = zone,
                bpm = bpm,
                maxHeartRateBpm = maxHeartRateBpm,
                modifier = Modifier.width(48.dp),
                segmentHeight = 4.dp,
                gap = 2.dp,
            )
            Spacer(Modifier.width(6.dp))
            Text(
                "HR",
                style = Label.onCard(),
                color = OrColors.OnSurfaceMuted,
                maxLines = 1,
            )
        }
    }
}

/** Three digits, as wide as a heart rate gets. */
private const val WidestBpm = "888"

/** The compact row's heart rate, its unit and, on a see-through card, its zone. */
@Composable
private fun CompactHeartRateValue(value: String, unit: String, zone: HeartRateZone?, valueColor: Color, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.Bottom) {
        Text(value, style = RowValue.onCard(), color = valueColor, maxLines = 1)
        Spacer(Modifier.width(3.dp))
        Text(unit, style = Unit_.onCard(), color = OrColors.OnSurfaceMuted, modifier = Modifier.padding(bottom = 4.dp))
        if (LocalSeeThrough.current && zone != null) {
            Spacer(Modifier.width(6.dp))
            HrZonePill(
                zone = zone,
                containerColor = CardColor.copy(alpha = ScrimAlpha),
                modifier = Modifier.padding(bottom = 4.dp),
            )
        }
    }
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
    Row(scrim, verticalAlignment = Alignment.CenterVertically) { content() }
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

/** Heart rate in its zone's colour, plain text without a max HR (white on a see-through card). */
@Composable
private fun heartRateColor(ride: InRideUiState): Color =
    if (LocalSeeThrough.current) OrColors.OnBackground
    else ride.currentHrZone?.let { hrZoneColor(it) } ?: OrColors.OnBackground

/** Output in its zone's colour, plain text without an FTP (white on a see-through card). */
@Composable
private fun outputColor(ride: InRideUiState): Color =
    // Over video a zone colour can match what's behind it, so a see-through card keeps the number
    // white and leaves the zone to the ring, gauge, graph and tag.
    if (LocalSeeThrough.current) OrColors.OnBackground
    else ride.currentZone?.let { zoneColor(it) } ?: OrColors.OnBackground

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
private fun LiveGraph(power: List<Int>, cadence: List<Int>, powerColor: Color, modifier: Modifier) {
    val baseline = OrColors.Divider
    Canvas(modifier.height(GraphHeight).clearAndSetGraphSemantics()) {
        drawLine(baseline, start = Offset(0f, size.height), end = Offset(size.width, size.height))
        val step = size.width / (FloatingMetricsState.HISTORY_SECONDS - 1)
        // From zero to a little above the minute's peak, so steady riding sits below the top
        // and the two lines part; cadence's scale reaches at least 120 rpm.
        fun line(history: List<Int>, color: Color, width: Float, floorPeak: Int) {
            if (history.size < 2) return
            val peak = (maxOf(history.max(), floorPeak) * 1.25f).coerceAtLeast(1f)
            val path = Path()
            history.forEachIndexed { i, value ->
                val x = i * step
                val y = size.height - (value.toFloat() / peak) * size.height
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawPath(path, color, style = Stroke(width = width, cap = StrokeCap.Round))
        }
        line(cadence, CadenceLine, 2.dp.toPx(), floorPeak = 120)
        line(power, powerColor, 3.dp.toPx(), floorPeak = 0)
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
        aggregates = LiveAggregates(avgCadence = 84, maxCadence = 102, avgPower = 161, maxPower = 244, avgResistance = 39),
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
