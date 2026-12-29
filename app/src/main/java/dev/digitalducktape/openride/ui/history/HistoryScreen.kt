package dev.digitalducktape.openride.ui.history

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.digitalducktape.openride.core.ride.IntervalKind
import dev.digitalducktape.openride.core.ride.RecordedWorkout
import dev.digitalducktape.openride.core.ride.RideGoal
import dev.digitalducktape.openride.ui.ride.intervalColor
import dev.digitalducktape.openride.ui.classes.LengthFilter
import dev.digitalducktape.openride.ui.common.Crown
import dev.digitalducktape.openride.ui.common.CrownGold
import dev.digitalducktape.openride.ui.common.GameBadge
import dev.digitalducktape.openride.ui.designsystem.BikePreview
import dev.digitalducktape.openride.ui.designsystem.OrColors
import dev.digitalducktape.openride.ui.designsystem.OrShapes
import dev.digitalducktape.openride.ui.designsystem.OrSpacing
import dev.digitalducktape.openride.ui.designsystem.OrType
import dev.digitalducktape.openride.ui.designsystem.component.OrEmptyState
import dev.digitalducktape.openride.ui.designsystem.component.OrEyebrow
import dev.digitalducktape.openride.ui.designsystem.component.OrListRow
import dev.digitalducktape.openride.ui.designsystem.component.OrSecondaryButton
import dev.digitalducktape.openride.ui.designsystem.component.OrStatValue
import dev.digitalducktape.openride.ui.designsystem.component.OrTile
import dev.digitalducktape.openride.ui.theme.OpenRideTheme
import java.time.LocalDate
import java.time.YearMonth

/**
 * History tab, connected to its [HistoryViewModel] (the Route half of the Route/Screen split).
 * Draws nothing until the rides are read, then everything at once, so "No rides yet" never
 * flashes before the list. Export CSV lives in the shared top bar (`MainScaffold`).
 */
@Composable
fun HistoryRoute(
    viewModel: HistoryViewModel,
    onRideSelected: (rideId: Long) -> Unit,
    onRideAgain: (Redo) -> Unit,
    onResetPrs: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val loaded = uiState ?: return
    HistoryScreen(uiState = loaded, onRideSelected = onRideSelected, onRideAgain = onRideAgain, modifier = modifier, onResetPrs = onResetPrs)
}

/**
 * History tab (PRD P0-5), stateless: a clean 2 × 2 grid.
 * - Top row: matched `Lifetime` and crowned `Personal records` cards (including all-time bests by
 *   class length so every PR lives in one place).
 * - Bottom row: the all-time scrollable ride list on the left, and the strictly month-scoped
 *   calendar tile on the right (everything inside it changes with ‹ ›).
 */
@Composable
fun HistoryScreen(
    uiState: HistoryUiState,
    onRideSelected: (rideId: Long) -> Unit,
    onRideAgain: (Redo) -> Unit,
    modifier: Modifier = Modifier,
    today: LocalDate = LocalDate.now(),
    onResetPrs: () -> Unit = {},
) {
    var month by rememberSaveable { mutableStateOf(YearMonth.from(today)) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(start = OrSpacing.ScreenGutter, end = OrSpacing.ScreenGutter, top = OrSpacing.sm, bottom = OrSpacing.lg),
        verticalArrangement = Arrangement.spacedBy(OrSpacing.md),
    ) {
        if (uiState.rows.isEmpty()) {
            OrEmptyState(message = HistoryLabels.EMPTY_MESSAGE)
            return@Column
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(OrSpacing.lg),
        ) {
            LifetimeCard(
                stats = HistoryLabels.lifetime(uiState.stats, uiState.units),
                modifier = Modifier.weight(1f).fillMaxHeight(),
            )
            PersonalRecordsCard(
                stats = uiState.stats,
                onResetPrs = onResetPrs,
                modifier = Modifier.weight(1f).fillMaxHeight(),
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth().weight(1f),
            horizontalArrangement = Arrangement.spacedBy(OrSpacing.lg),
        ) {
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxHeight(),
                verticalArrangement = Arrangement.spacedBy(OrSpacing.sm),
                contentPadding = PaddingValues(bottom = OrSpacing.sm),
            ) {
                items(uiState.rows, key = { it.rideId }) { row ->
                    RideRow(row = row, onClick = { onRideSelected(row.rideId) }, onRideAgain = onRideAgain)
                }
            }
            OrTile(
                modifier = Modifier.weight(1f).fillMaxHeight(),
                contentPadding = PaddingValues(horizontal = OrSpacing.lg, vertical = OrSpacing.md),
            ) {
                RideCalendar(
                    month = month,
                    rideDates = uiState.rideDates,
                    onMonthChange = { month = it },
                    today = today,
                    subtitle = HistoryLabels.calendarSummary(uiState.stats, month, today, uiState.units),
                )
            }
        }
    }
}

private val StatHeroStyle = OrType.StatValue.copy(
    fontSize = 24.sp,
    lineHeight = 28.sp,
    fontWeight = FontWeight.SemiBold,
    fontFeatureSettings = "tnum",
)

private val ClassPrLengths = listOf(
    LengthFilter.About20,
    LengthFilter.About30,
    LengthFilter.About45,
    LengthFilter.About60,
)

@Composable
private fun LifetimeCard(
    stats: List<OrStatValue>,
    modifier: Modifier = Modifier,
) {
    OrTile(
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = OrSpacing.lg, vertical = OrSpacing.md),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OrEyebrow(text = "Lifetime", color = OrColors.OnSurfaceMuted)
        }
        StatCardRow(stats = stats, modifier = Modifier.padding(top = OrSpacing.xs))
    }
}

@Composable
private fun PersonalRecordsCard(
    stats: HistoryStats,
    onResetPrs: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val hasClassPrs = stats.bestClassKj.isNotEmpty()
    val overallRecords = HistoryLabels.records(stats)

    OrTile(
        modifier = modifier.border(1.5.dp, CrownGold.copy(alpha = 0.45f), OrShapes.Medium),
        contentPadding = PaddingValues(horizontal = OrSpacing.lg, vertical = OrSpacing.md),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(OrSpacing.sm),
            ) {
                Crown(Modifier.size(18.dp, 14.dp))
                OrEyebrow(text = "Personal records", color = CrownGold)
            }
            if (stats.hasPrs) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .clip(OrShapes.Small)
                        .clickable(role = Role.Button, onClick = onResetPrs)
                        .semantics { contentDescription = "Reset PRs" }
                        .padding(horizontal = OrSpacing.sm),
                ) {
                    Text(
                        text = "Reset PRs",
                        style = OrType.Caption.copy(fontWeight = FontWeight.SemiBold),
                        color = OrColors.OnSurfaceMuted,
                    )
                }
            }
        }

        if (hasClassPrs) {
            val lengthSlots = ClassPrLengths.map { length ->
                val kj = stats.bestClassKj[length]
                OrStatValue(
                    label = length.shortLabel,
                    value = kj?.let(HistoryLabels::formatKj) ?: "–",
                    unit = if (kj != null) "kJ" else null,
                )
            }
            StatCardRow(stats = lengthSlots, modifier = Modifier.padding(top = OrSpacing.xs))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = OrSpacing.xs + 2.dp)
                    .height(1.dp)
                    .background(OrColors.Divider),
            )
            val footer = overallRecords.joinToString(" · ") { rec ->
                val withUnit = rec.unit?.let { "${rec.value} $it" } ?: rec.value
                "${rec.label} $withUnit"
            }
            Text(
                text = footer,
                style = OrType.Caption.copy(fontFeatureSettings = "tnum"),
                color = OrColors.OnSurfaceMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        } else {
            Spacer(Modifier.weight(1f))
            StatCardRow(stats = overallRecords, modifier = Modifier.padding(top = OrSpacing.sm))
            Spacer(Modifier.weight(1f))
        }
    }
}

@Composable
private fun StatCardRow(
    stats: List<OrStatValue>,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(OrSpacing.md),
    ) {
        stats.forEach { stat ->
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    Text(
                        text = stat.value,
                        style = StatHeroStyle,
                        color = OrColors.OnBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (stat.unit != null) {
                        Text(
                            text = stat.unit,
                            style = OrType.Caption,
                            color = OrColors.OnSurfaceMuted,
                            maxLines = 1,
                            modifier = Modifier.padding(bottom = 3.dp),
                        )
                    }
                }
                Text(
                    text = stat.label,
                    style = OrType.Caption,
                    color = OrColors.OnSurfaceMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun RideRow(row: RideHistoryRow, onClick: () -> Unit, onRideAgain: (Redo) -> Unit) {
    OrListRow(
        onClick = onClick,
        trailing = {
            Text(text = row.outputKjLabel, style = OrType.Subtitle, color = OrColors.OnBackground)
            if (row.isPr) {
                Row(horizontalArrangement = Arrangement.spacedBy(OrSpacing.xs), verticalAlignment = Alignment.CenterVertically) {
                    Crown(Modifier.size(20.dp, 15.dp))
                    Text(text = "PR", style = OrType.Caption.copy(fontWeight = FontWeight.Bold), color = CrownGold)
                }
            } else {
                Text(text = row.avgCadenceLabel, style = OrType.Caption, color = OrColors.OnSurfaceMuted)
            }
        },
        action = row.redo?.let { redo -> { OrSecondaryButton(text = "Ride again", onClick = { onRideAgain(redo) }) } },
    ) {
        Text(row.title, style = OrType.Subtitle, color = OrColors.OnBackground, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(row.detail, style = OrType.Caption, color = OrColors.OnSurfaceMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        row.workout?.takeIf { it.segments.isNotEmpty() }?.let { recorded ->
            WorkoutSilhouette(
                workout = recorded,
                modifier = Modifier
                    .padding(top = OrSpacing.xs)
                    .width(128.dp)
                    .height(18.dp),
            )
        }
        row.gameBadge?.let { GameBadge(it, modifier = Modifier.padding(top = OrSpacing.xs)) }
    }
}

/** Compact single-Canvas block silhouette of a recorded guided workout for smooth History scrolling. */
@Composable
private fun WorkoutSilhouette(
    workout: RecordedWorkout,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clipToBounds()
            .drawWithCache {
                val segs = workout.segments.filter { it.plannedSec > 0 }
                if (segs.isEmpty()) return@drawWithCache onDrawBehind {}
                val total = segs.sumOf { it.plannedSec }.coerceAtLeast(1).toFloat()
                val gapPx = minOf(1.5.dp.toPx(), (size.width / segs.size) * 0.15f)
                val totalGaps = gapPx * (segs.size - 1).coerceAtLeast(0)
                val availableW = (size.width - totalGaps).coerceAtLeast(1f)
                val radius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
                val rawWidths = segs.map { seg -> (availableW * (seg.plannedSec / total)).coerceAtLeast(1.5f) }
                val rawSum = rawWidths.sum().coerceAtLeast(1f)
                val scale = availableW / rawSum
                var x = 0f
                val bars = segs.mapIndexed { idx, seg ->
                    val w = rawWidths[idx] * scale
                    val heightFrac = when (seg.intervalKind) {
                        IntervalKind.Hard -> 1f
                        IntervalKind.Scored -> 0.92f
                        IntervalKind.Recovery -> 0.36f
                        IntervalKind.WarmUp, IntervalKind.Cooldown -> 0.52f
                    }
                    val h = size.height * heightFrac
                    val barAlpha = if (seg.actualDurationSec > 0) 0.88f else 0.25f
                    val bar = Triple(Offset(x, size.height - h), Size(w, h), intervalColor(seg.intervalKind).copy(alpha = barAlpha))
                    x += w + gapPx
                    bar
                }
                onDrawBehind {
                    bars.forEach { (topLeft, sz, color) ->
                        drawRoundRect(color = color, topLeft = topLeft, size = sz, cornerRadius = radius)
                    }
                }
            },
    )
}

@BikePreview
@Composable
private fun HistoryScreenPreview() {
    val today = LocalDate.of(2026, 10, 21)
    OpenRideTheme {
        HistoryScreen(
            uiState = HistoryUiState(
                rows = listOf(
                    RideHistoryRow(
                        3, "Oct 21, 2026", "45:12", "412 kJ", "84 rpm avg",
                        className = "45 min Power Zone Endurance Ride", classNote = "Ben Alldis", isPr = true,
                    ),
                    RideHistoryRow(2, "Oct 20, 2026", "20:00", "180 kJ", "78 rpm avg", gameBadge = "Demo · 20 min"),
                    RideHistoryRow(1, "Oct 3, 2026", "1:02:40", "655 kJ", "88 rpm avg", goalNote = "60 min goal", redo = Redo.OfJustRide(RideGoal.Duration(3600))),
                ),
                stats = HistoryStats(3, 7672, 1247.5, 655.1, 174, 3760, mapOf(LengthFilter.About45 to 412.0)),
                rideDates = setOf(LocalDate.of(2026, 10, 3), LocalDate.of(2026, 10, 20), today),
            ),
            onRideSelected = {},
            onRideAgain = {},
            today = today,
        )
    }
}
