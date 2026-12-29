package dev.digitalducktape.openride.ui.profile

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.digitalducktape.openride.core.data.FtpHistoryEntry
import dev.digitalducktape.openride.core.data.FtpSource
import dev.digitalducktape.openride.core.ride.FtpValidation
import dev.digitalducktape.openride.core.ride.PowerZone
import dev.digitalducktape.openride.core.ride.PowerZoneRange
import dev.digitalducktape.openride.ui.designsystem.OrColors
import dev.digitalducktape.openride.ui.designsystem.OrShapes
import dev.digitalducktape.openride.ui.designsystem.OrSpacing
import dev.digitalducktape.openride.ui.designsystem.OrType
import dev.digitalducktape.openride.ui.designsystem.component.OrAccentButton
import dev.digitalducktape.openride.ui.designsystem.component.OrEyebrow
import dev.digitalducktape.openride.ui.designsystem.component.OrFormDialog
import dev.digitalducktape.openride.ui.designsystem.component.OrSecondaryButton
import dev.digitalducktape.openride.ui.designsystem.component.OrTextField
import dev.digitalducktape.openride.ui.designsystem.component.OrTile
import dev.digitalducktape.openride.ui.designsystem.component.OrTopBar
import dev.digitalducktape.openride.ui.designsystem.zoneColor
import kotlinx.coroutines.launch

@Composable
fun FtpHistoryRoute(
    viewModel: FtpHistoryViewModel,
    onStartFtpTest: () -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    FtpHistoryScreen(
        uiState = uiState,
        onSaveManualFtp = { watts -> scope.launch { viewModel.saveManualFtp(watts) } },
        onStartFtpTest = onStartFtpTest,
        onDone = onDone,
        modifier = modifier,
    )
}

/**
 * Dedicated FTP overview, 7-zone breakdown, trend sparkline, and test launch screen.
 * Designed for the bike's 1280 × 672 dp landscape window with two side-by-side tiles.
 */
@Composable
fun FtpHistoryScreen(
    uiState: FtpHistoryUiState,
    onSaveManualFtp: (Int) -> Unit,
    onStartFtpTest: () -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showManualDialog by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(OrColors.Background),
    ) {
        OrTopBar(
            title = "FTP & zones",
            actions = {
                OrSecondaryButton(text = "Done", onClick = onDone)
            },
        )
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    start = OrSpacing.ScreenGutter,
                    end = OrSpacing.ScreenGutter,
                    top = OrSpacing.sm,
                    bottom = OrSpacing.lg,
                ),
            horizontalArrangement = Arrangement.spacedBy(OrSpacing.lg),
        ) {
            FtpOverviewTile(
                uiState = uiState,
                onEditManual = { showManualDialog = true },
                onStartFtpTest = onStartFtpTest,
                modifier = Modifier.weight(1f).fillMaxHeight(),
            )
            FtpHistoryTile(
                uiState = uiState,
                modifier = Modifier.weight(1f).fillMaxHeight(),
            )
        }
    }

    if (showManualDialog) {
        ManualFtpDialog(
            initialFtp = uiState.currentFtp,
            onDismiss = { showManualDialog = false },
            onSave = { watts ->
                onSaveManualFtp(watts)
                showManualDialog = false
            },
        )
    }
}

@Composable
private fun FtpOverviewTile(
    uiState: FtpHistoryUiState,
    onEditManual: () -> Unit,
    onStartFtpTest: () -> Unit,
    modifier: Modifier = Modifier,
) {
    OrTile(
        modifier = modifier,
        contentPadding = PaddingValues(OrSpacing.lg),
    ) {
        OrEyebrow("Current FTP")
        Row(
            modifier = Modifier.padding(top = OrSpacing.xs),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(OrSpacing.md),
        ) {
            Text(
                text = uiState.currentFtp?.let { "$it W" } ?: "Not set",
                style = OrType.MetricPrimary,
                color = OrColors.OnBackground,
                maxLines = 1,
            )
            uiState.wattsPerKgLabel?.let { wpkg ->
                Text(
                    text = wpkg,
                    style = OrType.Subtitle,
                    color = OrColors.Accent,
                    modifier = Modifier.padding(bottom = OrSpacing.sm),
                    maxLines = 1,
                )
            }
        }
        Text(
            text = uiState.trendLabel
                ?: "FTP is the power you can hold for about an hour. It sets your 7 training zones.",
            style = OrType.Body,
            color = OrColors.OnSurfaceMuted,
            modifier = Modifier.padding(top = OrSpacing.xs),
        )

        OrEyebrow("Power zones", modifier = Modifier.padding(top = OrSpacing.lg))
        PowerZonePreviewStrip(
            ranges = uiState.zoneRanges,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = OrSpacing.sm),
        )

        Spacer(Modifier.weight(1f))
        Text(
            text = "Note: bike calibration changes can shift watts 5–15% without a change in fitness.",
            style = OrType.Caption,
            color = OrColors.OnSurfaceMuted,
            modifier = Modifier.padding(bottom = OrSpacing.md),
        )
        val hasProfile = uiState.profile != null
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(OrSpacing.md),
        ) {
            OrSecondaryButton(
                text = "Edit manually",
                enabled = hasProfile,
                onClick = onEditManual,
                modifier = Modifier.weight(1f),
            )
            OrAccentButton(
                text = "Take FTP test",
                enabled = hasProfile,
                onClick = onStartFtpTest,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun PowerZonePreviewStrip(
    ranges: List<PowerZoneRange>,
    modifier: Modifier = Modifier,
) {
    val byZone = ranges.associateBy { it.zone }
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(OrSpacing.xs),
    ) {
        PowerZone.entries.forEach { zone ->
            val range = byZone[zone]
            val rangeText = range?.formatRange() ?: "–"
            val description = if (range != null) {
                "Zone ${zone.number} ${zone.label}, $rangeText watts"
            } else {
                "Zone ${zone.number}, not set"
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(OrShapes.Small)
                    .background(OrColors.SurfaceRaised)
                    .clearAndSetSemantics { contentDescription = description },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .background(if (range != null) zoneColor(zone) else OrColors.Outline),
                )
                Column(
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = "Z${zone.number}",
                        style = OrType.Badge,
                        color = if (range != null) OrColors.OnBackground else OrColors.OnSurfaceMuted,
                        maxLines = 1,
                    )
                    Text(
                        text = rangeText,
                        style = OrType.Caption.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontFeatureSettings = "tnum",
                        ),
                        color = if (range != null) OrColors.OnBackground else OrColors.OnSurfaceMuted,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun FtpHistoryTile(
    uiState: FtpHistoryUiState,
    modifier: Modifier = Modifier,
) {
    OrTile(
        modifier = modifier,
        contentPadding = PaddingValues(OrSpacing.lg),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            OrEyebrow("History")
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(OrSpacing.md),
            ) {
                LegendItem(filled = true, label = "Test")
                LegendItem(filled = false, label = "Manual / est.")
            }
        }

        if (uiState.entries.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "No FTP history yet. Take a 20-minute FTP test or enter your FTP to start tracking.",
                    style = OrType.Body,
                    color = OrColors.OnSurfaceMuted,
                )
            }
            return@OrTile
        }

        FtpHistorySparkline(
            entriesChronological = remember(uiState.entries) { uiState.entries.reversed() },
            startLabel = uiState.chartStartLabel.orEmpty(),
            endLabel = uiState.chartEndLabel,
            modifier = Modifier
                .fillMaxWidth()
                .height(156.dp)
                .padding(top = OrSpacing.sm, bottom = OrSpacing.md),
        )

        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            verticalArrangement = Arrangement.spacedBy(OrSpacing.xs),
        ) {
            items(uiState.rows, key = { it.id }) { row ->
                FtpHistoryListRow(row)
            }
        }
    }
}

@Composable
private fun LegendItem(filled: Boolean, label: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        val accent = OrColors.Accent
        val surface = OrColors.Surface
        Canvas(modifier = Modifier.size(10.dp)) {
            val r = size.minDimension / 2f
            if (filled) {
                drawCircle(color = accent, radius = r)
            } else {
                drawCircle(color = surface, radius = r)
                drawCircle(color = accent, radius = r - 1.dp.toPx(), style = Stroke(width = 2.dp.toPx()))
            }
        }
        Text(text = label, style = OrType.Caption, color = OrColors.OnSurfaceMuted)
    }
}

@Composable
private fun FtpHistorySparkline(
    entriesChronological: List<FtpHistoryEntry>,
    startLabel: String,
    endLabel: String?,
    modifier: Modifier = Modifier,
) {
    val minWatts = entriesChronological.minOf { it.ftpWatts }
    val maxWatts = entriesChronological.maxOf { it.ftpWatts }
    val pad = ((maxWatts - minWatts) * 0.2).toInt().coerceAtLeast(10)
    val low = (minWatts - pad).coerceAtLeast(0)
    val high = maxWatts + pad
    val accent = OrColors.Accent
    val grid = OrColors.Divider
    val surface = OrColors.Surface

    Column(modifier = modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier
                    .width(56.dp)
                    .fillMaxHeight()
                    .padding(end = OrSpacing.sm),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.End,
            ) {
                Text("$high W", style = OrType.Caption, color = OrColors.OnSurfaceMuted, maxLines = 1)
                Text("$low W", style = OrType.Caption, color = OrColors.OnSurfaceMuted, maxLines = 1)
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .drawWithCache {
                        val insetX = 12.dp.toPx()
                        val insetY = 10.dp.toPx()
                        val plotW = (size.width - insetX * 2).coerceAtLeast(1f)
                        val plotH = (size.height - insetY * 2).coerceAtLeast(1f)
                        val count = entriesChronological.size
                        val points = entriesChronological.mapIndexed { idx, entry ->
                            val x = if (count == 1) insetX + plotW / 2f else insetX + plotW * (idx.toFloat() / (count - 1))
                            val norm = ((entry.ftpWatts - low).toFloat() / (high - low).coerceAtLeast(1)).coerceIn(0f, 1f)
                            val y = insetY + plotH * (1f - norm)
                            Offset(x, y) to entry.source
                        }
                        val linePath = if (points.size >= 2) {
                            Path().apply {
                                moveTo(points.first().first.x, points.first().first.y)
                                points.drop(1).forEach { (pt, _) -> lineTo(pt.x, pt.y) }
                            }
                        } else {
                            null
                        }
                        val lineStroke = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                        val dotStroke = Stroke(width = 2.dp.toPx())
                        val gridStrokeW = 1.dp.toPx()
                        val dotRadius = 5.dp.toPx()

                        onDrawBehind {
                            for (frac in listOf(0f, 0.5f, 1f)) {
                                val y = insetY + plotH * frac
                                drawLine(grid, Offset(insetX, y), Offset(insetX + plotW, y), strokeWidth = gridStrokeW)
                            }
                            if (linePath != null) {
                                drawPath(path = linePath, color = accent, style = lineStroke)
                            }
                            points.forEach { (pt, source) ->
                                if (source == FtpSource.TEST_20) {
                                    drawCircle(color = accent, radius = dotRadius, center = pt)
                                } else {
                                    drawCircle(color = surface, radius = dotRadius, center = pt)
                                    drawCircle(color = accent, radius = dotRadius, center = pt, style = dotStroke)
                                }
                            }
                        }
                    },
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 56.dp, top = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(text = startLabel, style = OrType.Caption, color = OrColors.OnSurfaceMuted)
            if (endLabel != null) {
                Text(text = endLabel, style = OrType.Caption, color = OrColors.OnSurfaceMuted)
            }
        }
    }
}

@Composable
private fun FtpHistoryListRow(row: FtpHistoryRow) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(OrShapes.Small)
            .background(OrColors.SurfaceRaised)
            .padding(horizontal = OrSpacing.md, vertical = OrSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(OrSpacing.md),
    ) {
        val isTest = row.source == FtpSource.TEST_20
        Box(
            modifier = Modifier
                .size(10.dp)
                .clip(CircleShape)
                .then(
                    if (isTest) {
                        Modifier.background(OrColors.Accent)
                    } else {
                        Modifier.border(1.5.dp, OrColors.Accent, CircleShape)
                    },
                ),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(text = row.dateLabel, style = OrType.Body, color = OrColors.OnBackground, maxLines = 1)
            val detail = row.scoredAvgWatts?.let { "${row.sourceLabel} · 20-min avg $it W" } ?: row.sourceLabel
            Text(text = detail, style = OrType.Caption, color = OrColors.OnSurfaceMuted, maxLines = 1)
        }
        row.deltaWatts?.takeIf { it != 0 }?.let { delta ->
            Text(
                text = if (delta > 0) "+$delta W" else "$delta W",
                style = OrType.Caption.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"),
                color = if (delta > 0) OrColors.Success else OrColors.OnSurfaceMuted,
                maxLines = 1,
            )
        }
        Text(
            text = "${row.watts} W",
            style = OrType.Subtitle.copy(fontFeatureSettings = "tnum"),
            color = OrColors.OnBackground,
            maxLines = 1,
        )
    }
}

@Composable
private fun ManualFtpDialog(
    initialFtp: Int?,
    onDismiss: () -> Unit,
    onSave: (Int) -> Unit,
) {
    var input by remember { mutableStateOf(initialFtp?.toString() ?: "") }
    var error by remember { mutableStateOf<String?>(null) }

    OrFormDialog(
        title = "Set FTP manually",
        confirmText = "Save",
        onConfirm = {
            val watts = input.trim().toIntOrNull()
            if (watts == null || !FtpValidation.isValid(watts)) {
                error = FtpValidation.ERROR_MESSAGE
            } else {
                onSave(watts)
            }
        },
        onDismiss = onDismiss,
    ) {
        OrTextField(
            value = input,
            onValueChange = {
                input = it
                error = null
            },
            label = "FTP (watts)",
            placeholder = "e.g. 210",
            supportingText = "Updates your 7 power zones and logs a manual entry in history.",
            error = error,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        )
    }
}
