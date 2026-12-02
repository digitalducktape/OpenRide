package dev.digitalducktape.openride.ui.floating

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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.digitalducktape.openride.core.ride.LiveAggregates
import dev.digitalducktape.openride.core.ride.RideSessionState
import dev.digitalducktape.openride.core.sensor.BikeMetrics
import dev.digitalducktape.openride.ui.designsystem.OrColors
import dev.digitalducktape.openride.ui.designsystem.OrIcons
import dev.digitalducktape.openride.ui.designsystem.OrShapes
import dev.digitalducktape.openride.ui.designsystem.OrSize
import dev.digitalducktape.openride.ui.designsystem.OrSpacing
import dev.digitalducktape.openride.ui.designsystem.OrType
import dev.digitalducktape.openride.ui.designsystem.component.OrAccentButton
import dev.digitalducktape.openride.ui.designsystem.component.OrChip
import dev.digitalducktape.openride.ui.designsystem.component.OrEyebrow
import dev.digitalducktape.openride.ui.designsystem.component.OrSecondaryButton
import dev.digitalducktape.openride.ui.designsystem.zoneColor
import dev.digitalducktape.openride.ui.ride.InRideUiState
import dev.digitalducktape.openride.ui.theme.OpenRideTheme

/**
 * What the floating card's buttons do. The card knows nothing about where it lives: the
 * system overlay ([dev.digitalducktape.openride.overlay.RideOverlayService]) and the
 * in-app host ([FloatingMetricsPanel]) each pass their own.
 *
 * @param onOpenApp brings OpenRide forward; `null` hides the button (inside OpenRide itself).
 * @param onClose hides the card for the rest of the ride; `null` hides the button.
 */
class FloatingMetricsActions(
    val onModeChange: (FloatingMode) -> Unit,
    /** A new scale for the card, from its size button ([FloatingScale.next]). */
    val onScaleChange: (Float) -> Unit,
    /** The rider's new choice of compact-row metrics. */
    val onRowChange: (List<FloatingMetricId>) -> Unit,
    val onPauseResume: () -> Unit,
    val onEnd: () -> Unit,
    val onOpenApp: (() -> Unit)? = null,
    val onClose: (() -> Unit)? = null,
)

/**
 * The floating live-metrics card (#100): a [FloatingMode.Bubble], a one-row
 * [FloatingMode.Compact] card, or the [FloatingMode.Expanded] card with averages, bests, the
 * power graph and the ride controls. Stateless apart from the End confirmation, so any host
 * can show it: over other apps, or over an OpenRide screen.
 *
 * [modifier] goes on the card's surface, so a host can add its drag handling there. A tap on
 * the surface (not a button) steps the mode: bubble → compact → expanded → compact.
 *
 * @param scale the card's size, [FloatingScale.MIN]..[FloatingScale.MAX] (hosts pinch to change it).
 * @param row the compact row's metrics, chosen by the rider from the expanded card.
 */
@Composable
fun FloatingMetricsCard(
    state: FloatingMetricsState,
    mode: FloatingMode,
    scale: Float,
    row: List<FloatingMetricId>,
    actions: FloatingMetricsActions,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val clamped = FloatingScale.clamp(scale)
    val scaled = remember(density, clamped) { Density(density.density * clamped, density.fontScale * clamped) }
    CompositionLocalProvider(LocalDensity provides scaled) {
        val tap = Modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
            actions.onModeChange(if (mode == FloatingMode.Compact) FloatingMode.Expanded else FloatingMode.Compact)
        }
        when (mode) {
            FloatingMode.Bubble -> Bubble(state.ride, modifier.then(tap))
            FloatingMode.Compact -> Compact(state.ride, row, actions, modifier.then(tap))
            FloatingMode.Expanded -> Expanded(state, clamped, row, actions, modifier.then(tap))
        }
    }
}

/** A card that says the ride was saved, shown by a host after the rider ends it from the card. */
@Composable
fun FloatingRideSavedCard(onOpenApp: (() -> Unit)?, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.cardSurface().padding(OrSpacing.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(OrSpacing.md),
    ) {
        Text("Ride saved to History", style = OrType.Subtitle, color = OrColors.OnBackground)
        if (onOpenApp != null) OrAccentButton(text = "See summary", onClick = onOpenApp, icon = OrIcons.OpenApp)
        CardIcon(OrIcons.Close, "Dismiss", onDismiss)
    }
}

private val CardBackground = Color(0xF0181C22) // OrColors.Surface at 94 %: legible over bright video

private fun Modifier.cardSurface(): Modifier =
    background(CardBackground, OrShapes.Large).border(1.dp, OrColors.Outline, OrShapes.Large)

@Composable
private fun Bubble(ride: InRideUiState, modifier: Modifier) {
    // The ring takes the zone's colour (the rider's accent without an FTP), so effort reads at a glance.
    val ring = ride.currentZone?.let { zoneColor(it) } ?: OrColors.Accent
    Box(
        modifier = modifier
            .size(BubbleSize)
            .background(CardBackground, CircleShape)
            .border(4.dp, ring, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(FloatingMetricsLabels.output(ride), style = OrType.MetricSecondary, color = OrColors.OnBackground)
            OrEyebrow(if (ride.isPaused) "PAUSED" else "WATTS")
        }
    }
}

@Composable
private fun Compact(ride: InRideUiState, row: List<FloatingMetricId>, actions: FloatingMetricsActions, modifier: Modifier) {
    Row(
        modifier = modifier.cardSurface().padding(start = OrSpacing.md, end = OrSpacing.xs, top = OrSpacing.sm, bottom = OrSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(OrSpacing.md),
    ) {
        Number(FloatingMetricsLabels.time(ride), FloatingMetricsLabels.status(ride)?.uppercase() ?: "TIME")
        FloatingMetricsLabels.compact(ride, row).forEach { metric ->
            Number(metric.value, "${metric.label} ${metric.unit}", color = metricColor(metric.id, ride))
        }
        Row {
            PauseResumeIcon(ride, actions.onPauseResume)
            CardIcon(OrIcons.Expand, "Show more") { actions.onModeChange(FloatingMode.Expanded) }
            CardIcon(OrIcons.Minimize, "Minimise") { actions.onModeChange(FloatingMode.Bubble) }
        }
    }
}

@Composable
private fun Expanded(
    state: FloatingMetricsState,
    scale: Float,
    row: List<FloatingMetricId>,
    actions: FloatingMetricsActions,
    modifier: Modifier,
) {
    val ride = state.ride
    var confirmingEnd by remember { mutableStateOf(false) }
    var customising by remember { mutableStateOf(false) }

    Column(
        modifier = modifier.cardSurface().width(ExpandedWidth).padding(OrSpacing.md),
        verticalArrangement = Arrangement.spacedBy(OrSpacing.sm),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(FloatingMetricsLabels.time(ride), style = OrType.MetricSecondary, color = OrColors.OnBackground)
            Spacer(Modifier.width(OrSpacing.md))
            Column {
                FloatingMetricsLabels.status(ride)?.let { Text(it, style = OrType.Caption, color = OrColors.Warning) }
                FloatingMetricsLabels.zone(ride)?.let { Text(it, style = OrType.Caption, color = outputColor(ride)) }
            }
            Spacer(Modifier.weight(1f))
            CardIcon(OrIcons.Settings, if (customising) "Done choosing metrics" else "Choose the row's metrics") {
                customising = !customising
            }
            // The size button names the nearest size now; a tap moves to the next (pinching sets any size).
            Box(
                modifier = Modifier
                    .size(OrSize.TouchMin)
                    .clickable { actions.onScaleChange(FloatingScale.next(scale)) },
                contentAlignment = Alignment.Center,
            ) {
                Text(FloatingScale.label(scale), style = OrType.Button, color = OrColors.OnSurfaceMuted)
            }
            CardIcon(OrIcons.Collapse, "Show less") { actions.onModeChange(FloatingMode.Compact) }
            CardIcon(OrIcons.Minimize, "Minimise") { actions.onModeChange(FloatingMode.Bubble) }
            actions.onClose?.let { CardIcon(OrIcons.Close, "Hide until you next leave OpenRide", it) }
        }

        if (customising) {
            RowChooser(row, actions.onRowChange)
            return@Column
        }

        Row(horizontalArrangement = Arrangement.spacedBy(OrSpacing.lg)) {
            FloatingMetricsLabels.primary(ride).forEach { metric ->
                Column {
                    Number(metric.value, "${metric.label} ${metric.unit}", color = metricColor(metric.id, ride))
                    FloatingMetricsLabels.avgBest(metric.id, ride)?.let {
                        Text(it, style = OrType.Caption, color = OrColors.OnSurfaceMuted)
                    }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(OrSpacing.lg)) {
            FloatingMetricsLabels.secondary(ride).forEach { Number(it.value, "${it.label} ${it.unit}", small = true) }
        }

        LiveGraph(
            power = state.powerHistory,
            cadence = state.cadenceHistory,
            powerColor = graphPowerColor(ride),
            modifier = Modifier.fillMaxWidth(),
        )

        if (confirmingEnd) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrSpacing.md)) {
                Text("End and save this ride?", style = OrType.Body, color = OrColors.OnBackground)
                OrAccentButton(text = "End ride", onClick = {
                    confirmingEnd = false
                    actions.onEnd()
                })
                OrSecondaryButton(text = "Keep riding", onClick = { confirmingEnd = false })
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(OrSpacing.md)) {
                OrSecondaryButton(
                    text = if (ride.isPaused) "Resume" else "Pause",
                    icon = if (ride.isPaused) OrIcons.Play else OrIcons.Pause,
                    onClick = actions.onPauseResume,
                )
                OrSecondaryButton(text = "End ride", icon = OrIcons.Stop, onClick = { confirmingEnd = true })
                actions.onOpenApp?.let { OrSecondaryButton(text = "OpenRide", icon = OrIcons.OpenApp, onClick = it) }
            }
        }
    }
}

/** A value over its label; the label carries the unit, so the row stays narrow. */
@Composable
private fun Number(value: String, label: String, color: Color = OrColors.OnBackground, small: Boolean = false) {
    Column(horizontalAlignment = Alignment.Start) {
        Text(
            value,
            style = if (small) OrType.Subtitle else OrType.MetricSecondary,
            color = color,
            textAlign = TextAlign.Start,
        )
        OrEyebrow(label)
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
 * The compact row's chooser, in place of the numbers while the rider customises: one chip per
 * metric, in row order. [FloatingMetricId.toggle] keeps at least one and at most
 * [FloatingMetricId.MAX_ROW]. Heart rate shows in the row only once a strap is paired.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RowChooser(row: List<FloatingMetricId>, onRowChange: (List<FloatingMetricId>) -> Unit) {
    Text("The row shows (up to ${FloatingMetricId.MAX_ROW})", style = OrType.Body, color = OrColors.OnBackground)
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(OrSpacing.sm),
        verticalArrangement = Arrangement.spacedBy(OrSpacing.sm),
    ) {
        FloatingMetricId.entries.forEach { id ->
            OrChip(
                text = id.label.lowercase().replaceFirstChar { it.uppercase() },
                selected = id in row,
                onClick = { onRowChange(FloatingMetricId.toggle(row, id)) },
            )
        }
    }
}

/** Output in its zone's colour, plain text without an FTP; the other numbers plain. */
@Composable
private fun metricColor(id: FloatingMetricId, ride: InRideUiState): Color =
    if (id == FloatingMetricId.Output) outputColor(ride) else OrColors.OnBackground

/** Output in its zone's colour, plain text without an FTP. */
@Composable
private fun outputColor(ride: InRideUiState): Color = ride.currentZone?.let { zoneColor(it) } ?: OrColors.OnBackground

/** The output line takes the zone's colour, or the rider's accent without an FTP. */
@Composable
private fun graphPowerColor(ride: InRideUiState): Color = ride.currentZone?.let { zoneColor(it) } ?: OrColors.Accent

/**
 * The last minute of output and cadence as two lines, each on its own scale from zero (#100: "live power and cadence graphs"). Fixed to
 * [FloatingMetricsState.HISTORY_SECONDS] wide, so the lines fill in from the left over the first
 * minute rather than stretching. A legend names the two colours.
 */
@Composable
private fun LiveGraph(power: List<Int>, cadence: List<Int>, powerColor: Color, modifier: Modifier) {
    // Grey, so it never reads as a zone colour (zone 2's blue was too close to Info's).
    val cadenceColor = OrColors.OnSurfaceMuted
    Column(modifier) {
        Row(horizontalArrangement = Arrangement.spacedBy(OrSpacing.md)) {
            Text("OUTPUT", style = OrType.Eyebrow, color = powerColor)
            Text("CADENCE", style = OrType.Eyebrow, color = cadenceColor)
            Text("LAST MINUTE", style = OrType.Eyebrow, color = OrColors.OnSurfaceMuted)
        }
        val baseline = OrColors.Divider
        Canvas(Modifier.fillMaxWidth().height(GraphHeight)) {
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
            line(cadence, cadenceColor, 2.dp.toPx(), floorPeak = 120)
            line(power, powerColor, 3.dp.toPx(), floorPeak = 0)
        }
    }
}

private val BubbleSize = 104.dp
/** Fixed, not "at least": its graph and header fill what they're given, which over another app is the whole screen. */
private val ExpandedWidth = 600.dp
private val GraphHeight = 64.dp

@Preview(widthDp = 700, heightDp = 560, backgroundColor = 0xFF444444, showBackground = true)
@Composable
private fun FloatingMetricsCardPreview() {
    val ride = InRideUiState(
        elapsedSec = 754,
        sessionState = RideSessionState.Active,
        metrics = BikeMetrics(cadenceRpm = 88, resistancePercent = 42, powerWatts = 186, speedMph = 19.4),
        aggregates = LiveAggregates(avgCadence = 84, maxCadence = 102, avgPower = 161, maxPower = 244, avgResistance = 39),
        distanceMiles = 3.92,
        ftp = 210,
        heartRatePaired = true,
    )
    val state = FloatingMetricsState(ride, List(60) { 150 + (it * 7) % 60 }, List(60) { 80 + (it * 3) % 15 })
    val actions = FloatingMetricsActions({}, {}, {}, {}, {}, onOpenApp = {}, onClose = {})
    val row = FloatingMetricId.DEFAULT_ROW
    OpenRideTheme {
        Column(Modifier.padding(OrSpacing.md), verticalArrangement = Arrangement.spacedBy(OrSpacing.md)) {
            FloatingMetricsCard(state, FloatingMode.Bubble, 1f, row, actions)
            FloatingMetricsCard(state, FloatingMode.Compact, 1f, row, actions)
            FloatingMetricsCard(state, FloatingMode.Expanded, 1f, row, actions)
        }
    }
}
