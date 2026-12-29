package dev.digitalducktape.openride.ui.ride

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.digitalducktape.openride.core.data.Ride
import dev.digitalducktape.openride.core.data.RideSample
import dev.digitalducktape.openride.core.ride.HeartRateZone
import dev.digitalducktape.openride.core.ride.HeartRateZoneSummary
import dev.digitalducktape.openride.core.units.UnitSystem
import dev.digitalducktape.openride.games.session.GameLabels
import dev.digitalducktape.openride.ui.classes.LengthFilter
import dev.digitalducktape.openride.ui.common.Crown
import dev.digitalducktape.openride.ui.common.CrownGold
import dev.digitalducktape.openride.ui.common.ExportShare
import dev.digitalducktape.openride.ui.common.GameBadge
import dev.digitalducktape.openride.ui.common.TimeFormat
import dev.digitalducktape.openride.ui.designsystem.BikePreview
import dev.digitalducktape.openride.ui.designsystem.OrColors
import dev.digitalducktape.openride.ui.designsystem.OrIcons
import dev.digitalducktape.openride.ui.designsystem.OrShapes
import dev.digitalducktape.openride.ui.designsystem.OrSpacing
import dev.digitalducktape.openride.ui.designsystem.OrType
import dev.digitalducktape.openride.ui.designsystem.component.OrAccentButton
import dev.digitalducktape.openride.ui.designsystem.component.OrChip
import dev.digitalducktape.openride.ui.designsystem.component.OrConfirmDialog
import dev.digitalducktape.openride.ui.designsystem.component.OrEmptyState
import dev.digitalducktape.openride.ui.designsystem.component.OrEyebrow
import dev.digitalducktape.openride.ui.designsystem.component.OrIconButton
import dev.digitalducktape.openride.ui.designsystem.component.OrLabel
import dev.digitalducktape.openride.ui.designsystem.component.OrPrimaryButton
import dev.digitalducktape.openride.ui.designsystem.component.OrSecondaryButton
import dev.digitalducktape.openride.ui.designsystem.component.OrStarRating
import dev.digitalducktape.openride.ui.designsystem.component.OrStatBand
import dev.digitalducktape.openride.ui.designsystem.hrZoneColor
import dev.digitalducktape.openride.ui.theme.OpenRideTheme
import kotlinx.coroutines.launch

/**
 * Ride summary connected to its [RideSummaryViewModel] (the Route half of the Route/Screen
 * split): loads the ride by id, writes the TCX / CSV exports to a share sheet, applies the FTP
 * suggestion, and resets a just-finished session on Done before leaving.
 */
@Composable
fun RideSummaryRoute(
    viewModel: RideSummaryViewModel,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    units: UnitSystem = UnitSystem.Imperial,
) {
    val ride by viewModel.ride.collectAsStateWithLifecycle()
    val samples by viewModel.samples.collectAsStateWithLifecycle()
    val suggestedFtp by viewModel.suggestedFtp.collectAsStateWithLifecycle()
    val currentFtp by viewModel.currentFtp.collectAsStateWithLifecycle()
    val ftpApplied by viewModel.ftpApplied.collectAsStateWithLifecycle()
    val gameBadge by viewModel.gameBadge.collectAsStateWithLifecycle()
    val gameResults by viewModel.gameResults.collectAsStateWithLifecycle()
    val hrZoneSummary by viewModel.hrZoneSummary.collectAsStateWithLifecycle()
    val earlierTakes by viewModel.earlierTakes.collectAsStateWithLifecycle()
    val record by viewModel.record.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var confirmDelete by remember { mutableStateOf(false) }

    val dismiss = {
        viewModel.dismiss()
        onDismiss()
    }
    BackHandler(enabled = !confirmDelete, onBack = dismiss)

    LaunchedEffect(Unit) { viewModel.load() }

    Box(modifier) {
        RideSummaryScreen(
            uiState = RideSummaryUiState(
                ride, samples, gameBadge, gameResults, suggestedFtp, currentFtp, ftpApplied, hrZoneSummary, earlierTakes, record, units,
            ),
            onExportTcx = {
                val id = ride?.id
                viewModel.tcxContent()?.let { tcx ->
                    ExportShare.share(context, "ride_$id.tcx", tcx, "application/vnd.garmin.tcx+xml")
                }
            },
            onExportCsv = {
                val id = ride?.id
                viewModel.sampleCsvContent()?.let { csv -> ExportShare.share(context, "ride_$id.csv", csv, "text/csv") }
            },
            onApplyFtp = { scope.launch { viewModel.applySuggestedFtp() } },
            onDelete = { confirmDelete = true },
            onDone = dismiss,
        )
        record?.let {
            val show = rememberCelebration(play = viewModel.celebrate, it)
            Fireworks(it, show, centerY = 0.5f, modifier = Modifier.fillMaxSize())
            HappyCrown(show, modifier = Modifier.align(Alignment.Center), leaves = true)
        }
    }

    if (confirmDelete) {
        OrConfirmDialog(
            title = "Delete this ride?",
            text = RideSummaryUiState.DELETE_WARNING,
            confirmText = "Delete ride",
            destructive = true,
            onDismiss = { confirmDelete = false },
            onConfirm = {
                confirmDelete = false
                scope.launch {
                    viewModel.deleteRide()
                    onDismiss()
                }
            },
        )
    }
}

/**
 * Post-ride summary and history detail (PRD P0-5, v2 metrics spec), stateless. One screen, no
 * scrolling (the rider's ask, 2026-10-21): a header with delete (#84), the exports and Done, then the metric
 * chips, the selected metric's TOTAL / AVG / MAX band and its graph on the left and, when there
 * is any, the games and the FTP suggestion on the right. Only a very long circuit's game list
 * scrolls, inside its column. The same screen serves a ride just stopped and one from History.
 */
@Composable
fun RideSummaryScreen(
    uiState: RideSummaryUiState,
    onExportTcx: () -> Unit,
    onExportCsv: () -> Unit,
    onApplyFtp: () -> Unit,
    onDelete: () -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var selectedMetric by remember { mutableStateOf(RideMetric.Output) }
    val current = uiState.ride
    if (current == null) {
        OrEmptyState(message = "Loading…", modifier = modifier.background(OrColors.Background))
        return
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(OrColors.Background)
            .padding(horizontal = OrSpacing.ScreenGutter, vertical = OrSpacing.lg),
        verticalArrangement = Arrangement.spacedBy(OrSpacing.md),
    ) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f).padding(end = OrSpacing.lg)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrSpacing.md)) {
                    Text(
                        text = current.classTitle ?: "Ride complete",
                        style = OrType.ScreenTitle,
                        color = OrColors.OnBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    uiState.gameBadge?.let { GameBadge(it) }
                }
                Text(
                    text = RideSummaryUiState.subtitle(current, uiState.units),
                    style = OrType.Body,
                    color = OrColors.OnSurfaceMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                RideSummaryUiState.comparison(current, uiState.earlierTakes)?.let {
                    OrLabel(text = it, style = OrType.Body, color = OrColors.Accent)
                }
                uiState.record?.let { record ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrSpacing.sm)) {
                        Crown(Modifier.size(28.dp, 21.dp))
                        OrLabel(text = record.headline, style = OrType.Subtitle, color = CrownGold)
                    }
                    OrLabel(text = record.detail(classLengthLabel(current), justRide = current.videoId == null), style = OrType.Body, color = OrColors.OnBackground)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(OrSpacing.md), verticalAlignment = Alignment.CenterVertically) {
                // Apart from Done, at the far end of the row, and behind a confirmation.
                OrIconButton(icon = OrIcons.Delete, contentDescription = "Delete ride", onClick = onDelete)
                OrSecondaryButton(text = "Export TCX", onClick = onExportTcx)
                OrSecondaryButton(text = "Export CSV", onClick = onExportCsv)
                OrPrimaryButton(text = "Done", onClick = onDone)
            }
        }

        Row(modifier = Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(OrSpacing.xl)) {
            Column(modifier = Modifier.weight(3f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(OrSpacing.md)) {
                Row(horizontalArrangement = Arrangement.spacedBy(OrSpacing.sm)) {
                    uiState.metrics.forEach { metric ->
                        OrChip(text = metric.chipLabel, selected = metric == selectedMetric, onClick = { selectedMetric = metric })
                    }
                }
                OrStatBand(
                    stats = RideSummaryUiState.stats(selectedMetric, current, uiState.samples),
                    labelColor = OrColors.Accent,
                    spacing = OrSpacing.xxl,
                )
                val hrZoneSummary = uiState.hrZoneSummary.takeIf { selectedMetric == RideMetric.HeartRate }
                val graphZoneBands = remember(hrZoneSummary) {
                    val maxHr = hrZoneSummary?.maxHeartRateBpm ?: return@remember emptyList()
                    HeartRateZone.entries.map { zone ->
                        MetricZoneBand(
                            minValue = zone.minBpm(maxHr),
                            maxValue = zone.upperBoundaryBpm(maxHr),
                            color = hrZoneColor(zone),
                        )
                    }
                }
                MetricGraph(
                    points = RideMetricStats.points(selectedMetric, uiState.samples),
                    zoneBands = graphZoneBands,
                    modifier = Modifier.fillMaxWidth().weight(1f),
                )
                hrZoneSummary?.let { summary ->
                    HrTimeInZoneStrip(
                        summary = summary,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            if (uiState.hasSideColumn) {
                Column(modifier = Modifier.weight(2f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(OrSpacing.lg)) {
                    if (uiState.gameResults.isNotEmpty()) {
                        GameResultsList(rows = uiState.gameResults, modifier = Modifier.fillMaxWidth().weight(1f, fill = false))
                    }
                    uiState.suggestedFtp?.let { ftp ->
                        FtpSuggestionCard(
                            suggestedFtp = ftp,
                            currentFtp = uiState.currentFtp,
                            applied = uiState.ftpApplied,
                            onApply = onApplyFtp,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }
}

/** "OUTPUT" as a chip label: "Output", "Heart rate". */
private val RideMetric.chipLabel: String
    get() = label.lowercase().replaceFirstChar { it.uppercase() }

/**
 * Post-ride HR time-in-zone distribution shown below the Heart rate graph when the ride recorded
 * a max HR snapshot: one 14 dp proportional stacked bar and five equal-width duration columns.
 */
@Composable
private fun HrTimeInZoneStrip(
    summary: HeartRateZoneSummary,
    modifier: Modifier = Modifier,
) {
    val subtitle = "Max HR ${summary.maxHeartRateBpm} bpm"

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(OrSpacing.sm)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            OrEyebrow(text = "Time in zone")
            Text(
                text = subtitle,
                style = OrType.Caption.copy(fontFeatureSettings = "tnum"),
                color = OrColors.OnSurfaceMuted,
                maxLines = 1,
            )
        }
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(14.dp)
                .clip(OrShapes.Pill)
                .background(OrColors.SurfaceRaised),
        ) {
            val total = summary.totalHrSec.coerceAtLeast(1).toFloat()
            var x = 0f
            HeartRateZone.entries.forEach { zone ->
                val sec = summary.secondsIn(zone)
                if (sec > 0) {
                    val w = size.width * (sec / total)
                    drawRect(hrZoneColor(zone), topLeft = Offset(x, 0f), size = Size(w, size.height))
                    x += w
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(OrSpacing.sm),
        ) {
            HeartRateZone.entries.forEach { zone ->
                val sec = summary.secondsIn(zone)
                val duration = TimeFormat.elapsed(sec)
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clearAndSetSemantics {
                            contentDescription = "Zone ${zone.number} ${zone.label}, $duration"
                        },
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(Modifier.size(10.dp).background(hrZoneColor(zone), CircleShape))
                        Text(
                            text = "Z${zone.number}",
                            style = OrType.Badge,
                            color = OrColors.OnBackground,
                            maxLines = 1,
                        )
                    }
                    Text(
                        text = duration,
                        style = OrType.Caption.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontFeatureSettings = "tnum",
                        ),
                        color = if (sec > 0) OrColors.OnBackground else OrColors.OnSurfaceMuted,
                        maxLines = 1,
                        modifier = Modifier.padding(start = 16.dp),
                    )
                }
            }
        }
    }
}

/** A game session's segments (#35): each game, its role and difficulty, score and stars. */
@Composable
private fun GameResultsList(rows: List<GameLabels.ResultRow>, modifier: Modifier = Modifier) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(OrSpacing.sm)) {
        OrEyebrow(text = "Games")
        LazyColumn(verticalArrangement = Arrangement.spacedBy(OrSpacing.sm)) {
            items(rows) { row ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(color = OrColors.Surface, shape = OrShapes.Small)
                        .padding(horizontal = OrSpacing.md, vertical = OrSpacing.sm + OrSpacing.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        OrLabel(text = row.title, style = OrType.Subtitle, color = OrColors.OnBackground)
                        OrLabel(text = row.detail, style = OrType.Caption, color = OrColors.OnSurfaceMuted)
                    }
                    if (!row.skipped) OrStarRating(stars = row.stars)
                }
            }
        }
    }
}

/** "30 min" for a class or Just Ride of about that, and the exact minutes of a Just Ride no class is as long as. */
private fun classLengthLabel(ride: Ride?): String =
    ride?.classLengthSec?.let { LengthFilter.of(it).shortLabel } ?: "${(ride?.goalSec ?: 0) / 60} min"

/**
 * Shown once a ride's per-second series spans at least 20 minutes (PRD P1-3) and beats the
 * rider's FTP: 95% of the ride's best 20-minute average power, offered as an FTP update.
 */
@Composable
private fun FtpSuggestionCard(
    suggestedFtp: Int,
    currentFtp: Int?,
    applied: Boolean,
    onApply: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.background(OrColors.Surface, OrShapes.Small).padding(OrSpacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            OrLabel(text = "Estimated FTP: $suggestedFtp W", style = OrType.Subtitle, color = OrColors.OnBackground)
            Text(text = RideSummaryUiState.ftpBasis(currentFtp), style = OrType.Caption, color = OrColors.OnSurfaceMuted)
        }
        if (applied) {
            OrLabel(text = "FTP updated", style = OrType.Button, color = OrColors.Success)
        } else {
            OrAccentButton(text = "Update FTP", onClick = onApply)
        }
    }
}

@BikePreview
@Composable
private fun RideSummaryScreenPreview() {
    val ride = Ride(
        id = 7, profileId = 1, startEpochMs = 0, durationSec = 25 * 60, avgCadence = 82, maxCadence = 104,
        avgPower = 168, maxPower = 312, avgResistance = 41, outputKj = 252.0, calories = null,
    )
    val samples = (0..1500 step 10).map { t ->
        RideSample(rideId = 7, tSec = t, cadence = 80 + (t / 10) % 15, resistance = 40, power = 140 + (t / 7) % 90)
    }
    OpenRideTheme {
        RideSummaryScreen(
            uiState = RideSummaryUiState(
                ride = ride,
                samples = samples,
                gameBadge = "Demo · 20 min",
                gameResults = listOf(
                    GameLabels.ResultRow("Tug of War", "Work · Normal · 1,240", 2, skipped = false),
                    GameLabels.ResultRow("Safe Cracker", "Recovery · Easy · 860", 3, skipped = false),
                ),
                suggestedFtp = 214,
                currentFtp = 200,
            ),
            onExportTcx = {},
            onExportCsv = {},
            onApplyFtp = {},
            onDelete = {},
            onDone = {},
        )
    }
}
