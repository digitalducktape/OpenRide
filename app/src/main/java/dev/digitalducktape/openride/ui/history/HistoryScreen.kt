package dev.digitalducktape.openride.ui.history

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.digitalducktape.openride.core.ride.RideGoal
import dev.digitalducktape.openride.ui.classes.LengthFilter
import dev.digitalducktape.openride.ui.common.Crown
import dev.digitalducktape.openride.ui.common.CrownGold
import dev.digitalducktape.openride.ui.common.GameBadge
import dev.digitalducktape.openride.ui.designsystem.BikePreview
import dev.digitalducktape.openride.ui.designsystem.OrColors
import dev.digitalducktape.openride.ui.designsystem.OrSpacing
import dev.digitalducktape.openride.ui.designsystem.OrType
import dev.digitalducktape.openride.ui.designsystem.component.OrEmptyState
import dev.digitalducktape.openride.ui.designsystem.component.OrEyebrow
import dev.digitalducktape.openride.ui.designsystem.component.OrLabel
import dev.digitalducktape.openride.ui.designsystem.component.OrListRow
import dev.digitalducktape.openride.ui.designsystem.component.OrSecondaryButton
import dev.digitalducktape.openride.ui.designsystem.component.OrStatBand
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
 * History tab (PRD P0-5), stateless: the lifetime and personal-records bands across the top,
 * then the rides (newest first; tap one for its [dev.digitalducktape.openride.ui.ride.RideSummaryScreen],
 * or **Ride again** for the same class or goal) on the left and the month calendar with ride days marked on the right. Only the ride list
 * scrolls. The list never touches per-ride samples, which keeps 100+ rows smooth.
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
        verticalArrangement = Arrangement.spacedBy(OrSpacing.lg),
    ) {
        if (uiState.rows.isEmpty()) {
            OrEmptyState(message = HistoryLabels.EMPTY_MESSAGE)
            return@Column
        }

        Row(horizontalArrangement = Arrangement.spacedBy(OrSpacing.xl), verticalAlignment = Alignment.CenterVertically) {
            OrStatBand(title = "Lifetime", stats = HistoryLabels.lifetime(uiState.stats, uiState.units), spacing = OrSpacing.lg)
            OrStatBand(title = "Personal records", stats = HistoryLabels.records(uiState.stats), spacing = OrSpacing.lg)
            if (uiState.stats.hasPrs) {
                Spacer(Modifier.weight(1f))
                OrSecondaryButton(text = "Reset PRs", onClick = onResetPrs)
            }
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
                val classRecords = HistoryLabels.classRecords(uiState.stats)
                // A six-week month with the return-to-ride strip showing leaves no room for them.
                BoxWithConstraints(modifier = Modifier.weight(1f)) {
                    if (classRecords.isNotEmpty() && maxHeight >= ClassRecordsHeight) ClassRecords(classRecords)
                }
            }
        }
    }
}

private val ClassRecordsHeight = 60.dp

/** One compact line under the calendar, [ClassRecordsHeight] tall with its title and gap. */
@Composable
private fun ClassRecords(records: List<OrStatValue>) {
    Column(modifier = Modifier.padding(top = OrSpacing.md), verticalArrangement = Arrangement.spacedBy(OrSpacing.xs)) {
        OrEyebrow(text = "Best by class length (kJ)", color = OrColors.Accent)
        Row(horizontalArrangement = Arrangement.spacedBy(OrSpacing.md)) {
            records.forEach { record ->
                Row(horizontalArrangement = Arrangement.spacedBy(OrSpacing.xs)) {
                    OrLabel(text = record.label, style = OrType.Caption, color = OrColors.OnSurfaceMuted)
                    OrLabel(text = record.value, style = OrType.Caption.copy(fontWeight = FontWeight.Bold), color = OrColors.OnBackground)
                }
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
        row.gameBadge?.let { GameBadge(it, modifier = Modifier.padding(top = OrSpacing.xs)) }
    }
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
