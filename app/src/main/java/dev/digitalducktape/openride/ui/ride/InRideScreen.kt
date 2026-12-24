package dev.digitalducktape.openride.ui.ride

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.digitalducktape.openride.core.ride.Cheer
import dev.digitalducktape.openride.core.ride.InMemoryJouleSettings
import dev.digitalducktape.openride.core.ride.JouleSettings
import dev.digitalducktape.openride.core.ride.NewRecord
import dev.digitalducktape.openride.core.ride.PowerZone
import dev.digitalducktape.openride.core.ride.RaceStandings
import dev.digitalducktape.openride.core.ride.RideGoal
import dev.digitalducktape.openride.core.ride.RideSessionState
import dev.digitalducktape.openride.core.route.RoutePosition
import dev.digitalducktape.openride.core.units.UnitSystem
import dev.digitalducktape.openride.ui.classes.LengthFilter
import dev.digitalducktape.openride.ui.common.TimeFormat
import dev.digitalducktape.openride.ui.designsystem.OrColors
import dev.digitalducktape.openride.ui.designsystem.OrIcons
import dev.digitalducktape.openride.ui.designsystem.OrShapes
import dev.digitalducktape.openride.ui.designsystem.OrSpacing
import dev.digitalducktape.openride.ui.designsystem.OrType
import dev.digitalducktape.openride.ui.designsystem.component.OrEyebrow
import dev.digitalducktape.openride.ui.designsystem.component.OrLabel
import dev.digitalducktape.openride.ui.designsystem.component.OrPrimaryButton
import dev.digitalducktape.openride.ui.designsystem.component.OrSecondaryButton
import dev.digitalducktape.openride.ui.designsystem.zoneColor
import dev.digitalducktape.openride.ui.music.NowPlayingPanel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The core screen (PRD P0-7/P0-9/P0-10, v2 redesign spec): bike-app arrangement — elapsed
 * timer top-left with the goal hairline across the top edge, a three-metric dashboard or
 * prominent ride status in the center, and [RideMetricsDock] pinned along the bottom edge.
 * Keep-screen-on is driven from [dev.digitalducktape.openride.MainActivity] observing
 * [dev.digitalducktape.openride.core.ride.RideSessionManager.keepAwake] directly, not
 * from this screen, so the flag can't be left dangling across navigation/recomposition.
 */
@Composable
fun InRideScreen(
    viewModel: InRideViewModel,
    onRideEnded: (rideId: Long) -> Unit,
    modifier: Modifier = Modifier,
    onMinimize: () -> Unit = {},
    raceHidden: Boolean = false,
    onRaceHiddenChange: (Boolean) -> Unit = {},
    joule: JouleSettings = remember { InMemoryJouleSettings() },
) {
    val uiState by viewModel.uiState.collectAsState(initial = remember { viewModel.currentRide() })
    val scope = rememberCoroutineScope()
    var showEndConfirmation by remember { mutableStateOf(false) }
    RideBackHandler(
        isPaused = uiState.isPaused,
        dismissTransient = {
            if (showEndConfirmation) {
                showEndConfirmation = false
                true
            } else false
        },
        onPause = viewModel::pause,
        onMinimize = onMinimize,
        onEnd = { showEndConfirmation = true },
    )
    ShowSummaryWhenFinished(uiState.sessionState, onRideEnded)

    val timedSec = viewModel.timedGoalSec
    val standings by produceState<RaceStandings?>(null, timedSec) {
        if (timedSec != null) viewModel.race(timedSec).collect { value = it }
    }
    val race = standings?.let { TimedRace(it, timedSec ?: 0, finished = uiState.elapsedSec >= (timedSec ?: 0), hidden = raceHidden) }
    // Once a ride, however often the rider comes back to this screen.
    val celebrate = remember { !viewModel.recordCelebrated }
    LaunchedEffect(race?.record != null) { if (race?.record != null) viewModel.recordCelebrated = true }

    val jouleOn by joule.enabled.collectAsState()
    val stage = remember { JouleStage() }
    // A record has a show of its own, and he may be flying the plane in it. He is back at his bowl after that.
    val inTheShow by produceState(false, race?.record != null) {
        if (race?.record != null && celebrate) {
            value = true
            delay((celebrationSec(race.record) * 1_000).toLong())
        }
        value = false
    }
    // He keeps off the buttons of a paused ride.
    val follows = jouleOn && uiState.sensorsAvailable && !uiState.isPaused && !inTheShow
    if (follows) {
        LaunchedEffect(viewModel) {
            stage.follow(viewModel.jouleNews) { if (uiState.elapsedSec < 60 && joule.introduce()) Cheer("Hi, I'm Joule!", "Every kJ is a snack for me.") else null }
        }
    }

    InRideContent(
        uiState = uiState,
        onPauseResume = { if (uiState.isPaused) viewModel.resume() else viewModel.pause() },
        onEndRide = { showEndConfirmation = true },
        onStayPaused = { viewModel.pause() },
        modifier = modifier,
        race = race,
        onRaceHiddenChange = onRaceHiddenChange,
        celebrate = celebrate,
        joule = stage,
        jouleOn = jouleOn,
        onJouleChange = joule::set,
    )

    if (showEndConfirmation) {
        EndRideDialog(
            elapsedSec = uiState.elapsedSec,
            onSave = {
                showEndConfirmation = false
                // The summary follows from ShowSummaryWhenFinished, as for a ride ended from the floating card.
                scope.launch { viewModel.endRide() }
            },
            onDiscard = {
                showEndConfirmation = false
                if (viewModel.discardRide()) onMinimize()
            },
            onDismiss = { showEndConfirmation = false },
        )
    }
}

/** A Just Ride of [timedSec] against the rider's own best; [finished] once that time is up, though the ride may go on. */
internal data class TimedRace(val standings: RaceStandings, val timedSec: Int, val finished: Boolean, val hidden: Boolean = false) {
    val record: NewRecord? get() = standings.record.takeIf { finished }

    /** Like a class of the same length ("30 min"), or a time of the rider's own ("25 min"). */
    val lengthLabel: String
        get() = if (standings.lengthCounts) LengthFilter.of(timedSec).shortLabel else "${timedSec / 60} min"
}

/** Stateless body of [InRideScreen], extracted for direct Compose testing and previews. */
@Composable
internal fun InRideContent(
    uiState: InRideUiState,
    onPauseResume: () -> Unit,
    onEndRide: () -> Unit,
    onStayPaused: () -> Unit,
    modifier: Modifier = Modifier,
    race: TimedRace? = null,
    onRaceHiddenChange: (Boolean) -> Unit = {},
    celebrate: Boolean = false,
    joule: JouleStage = remember { JouleStage() },
    jouleOn: Boolean = true,
    onJouleChange: (Boolean) -> Unit = {},
    musicPanel: @Composable () -> Unit = { NowPlayingPanel() },
) = Box(modifier.fillMaxSize().background(OrColors.Background)) {
    val showDashboard = uiState.sensorsAvailable && !uiState.isPaused
    val manualPause = uiState.isPaused && !uiState.autoPaused

    // The sparks fly behind the numbers, which the rider still needs.
    val record = race?.record
    val show = if (record != null) rememberCelebration(celebrate, record) else null
    if (record != null && show != null) Fireworks(record, show, centerY = 0.2f, modifier = Modifier.fillMaxSize())

    Column(Modifier.fillMaxSize()) {
        uiState.goalProgress?.let { GoalHairline(it) }

        // Independent layout regions keep music, metrics and route progress from drawing over
        // one another, including in the 1280 × 672 dp Bike+ window.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(128.dp)
                .padding(top = OrSpacing.md, start = OrSpacing.ScreenGutter, end = OrSpacing.ScreenGutter),
        ) {
            Column(modifier = Modifier.align(Alignment.TopStart)) {
                if (showDashboard) {
                    Text(
                        text = TimeFormat.elapsed(uiState.elapsedSec),
                        style = OrType.MetricTimer,
                        color = OrColors.OnBackground,
                    )
                    OrEyebrow(
                        if (uiState.goal != RideGoal.None) "Elapsed · ${goalShortLabel(uiState.goal)}" else "Elapsed",
                    )
                    if (uiState.sessionState == RideSessionState.Active) {
                        OrEyebrow("● Recording", color = OrColors.Success)
                    }
                } else {
                    if (!uiState.sensorsAvailable && uiState.isPaused) {
                        OrEyebrow(if (uiState.autoPaused) "Auto-paused" else "Paused", color = OrColors.Warning)
                    }
                    if (uiState.goal != RideGoal.None) OrEyebrow(goalShortLabel(uiState.goal))
                }
            }

            if (manualPause && uiState.sensorsAvailable) {
                // Resume is the primary action in the center stage. Keep End in its usual place.
                RideEndButton(onClick = onEndRide, modifier = Modifier.align(Alignment.BottomEnd))
            } else {
                RidePauseEndControls(
                    isPaused = uiState.isPaused,
                    onPauseResume = onPauseResume,
                    onEndRide = onEndRide,
                    modifier = Modifier.align(Alignment.TopEnd),
                )
            }
        }

        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = OrSpacing.ScreenGutter),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(OrSpacing.lg),
        ) {
            race?.takeIf { it.standings.racing }?.let {
                ClassRaceStrip(
                    race = it.standings,
                    lengthLabel = it.lengthLabel,
                    finished = it.finished,
                    hidden = it.hidden,
                    onHiddenChange = onRaceHiddenChange,
                    modifier = Modifier.fillMaxHeight(),
                    justRide = true,
                )
            }
            musicPanel()
            Box(
                modifier = Modifier.weight(1f).fillMaxHeight(),
                contentAlignment = Alignment.Center,
            ) {
                when {
                    !uiState.sensorsAvailable -> BikeConnectionLostStage(uiState)
                    uiState.isPaused -> PausedStage(uiState, onPauseResume, onStayPaused)
                    else -> PrimaryDashboard(uiState)
                }
                if (showDashboard) {
                    Row(Modifier.align(Alignment.BottomEnd), verticalAlignment = Alignment.Bottom) {
                        Joule(joule)
                        JouleSwitch(jouleOn, onJouleChange, Modifier.padding(start = OrSpacing.sm, bottom = OrSpacing.sm))
                    }
                }
            }
        }

        uiState.routePosition?.let { position ->
            RouteProgressRow(
                routeName = uiState.route?.name,
                position = position,
                units = uiState.units,
                modifier = Modifier.padding(horizontal = OrSpacing.ScreenGutter, vertical = OrSpacing.md),
            )
        }

        // The class's bar. The stage above already says when the ride is paused or offline.
        RideMetricsDock(uiState = uiState, showNotices = false)
    }

    if (record != null && show != null) {
        // Between the plane and the numbers.
        Column(Modifier.align(Alignment.TopCenter).padding(top = 100.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            HappyCrown(show)
            OrLabel(record.headline, style = OrType.ScreenTitle, color = OrColors.OnBackground, modifier = Modifier.padding(top = OrSpacing.xs))
            OrLabel(
                "%.0f kJ · %s".format(record.kj, record.detail(race.lengthLabel, justRide = true)),
                style = OrType.Body,
                color = OrColors.OnBackground,
            )
        }
        record.banner(race.lengthLabel)?.let { BannerPlane(it, show) }
    }
}

/**
 * Opens the ride's summary once it has finished, wherever it was ended: this screen's End
 * button, the class video finishing, or the floating metrics card over another app (#100), in
 * which case this runs as the rider comes back to OpenRide.
 */
@Composable
internal fun ShowSummaryWhenFinished(sessionState: RideSessionState, onRideEnded: (rideId: Long) -> Unit) {
    val finished = sessionState as? RideSessionState.Finished ?: return
    LaunchedEffect(finished.ride.id) { onRideEnded(finished.ride.id) }
}

/** The goal's progress as a hairline along the top edge, in the rider's colour. */
@Composable
internal fun GoalHairline(progress: Double, modifier: Modifier = Modifier) {
    LinearProgressIndicator(
        progress = { progress.toFloat() },
        modifier = modifier.fillMaxWidth().height(OrSpacing.xs),
        color = OrColors.Accent,
        trackColor = OrColors.Divider,
        drawStopIndicator = {},
        gapSize = 0.dp,
    )
}

/** The primary bike controls and effort, in the rider's natural scanning order. */
@Composable
private fun PrimaryDashboard(uiState: InRideUiState) {
    val zone = uiState.currentZone
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        PrimaryMetric(
            label = "Cadence (RPM)",
            value = uiState.metrics.cadenceRpm.toString(),
            modifier = Modifier.weight(1f),
        )
        Column(
            modifier = Modifier.weight(1.6f),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            PrimaryMetric(
                label = "Output (W)",
                value = uiState.metrics.powerWatts.toString(),
                style = OrType.MetricHero,
                color = zone?.let { zoneColor(it) } ?: OrColors.OnBackground,
                modifier = Modifier.fillMaxWidth(),
            )
            if (zone != null) {
                ZoneChip(zone)
            } else if (uiState.ftp == null) {
                Text(
                    text = "Set an FTP in your profile to see power zones",
                    style = OrType.Body,
                    color = OrColors.OnSurfaceMuted,
                    textAlign = TextAlign.Center,
                )
            }
            if ((uiState.ftp ?: 0) > 0) {
                PowerZoneGauge(
                    zone = zone,
                    powerWatts = uiState.metrics.powerWatts,
                    ftpWatts = uiState.ftp,
                    modifier = Modifier.padding(top = OrSpacing.sm).width(280.dp),
                    segmentHeight = 6.dp,
                    gap = OrSpacing.xs,
                )
            }
        }
        PrimaryMetric(
            label = "Resistance (%)",
            value = uiState.metrics.resistancePercent.toString(),
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun PrimaryMetric(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    style: TextStyle = OrType.MetricPrimary,
    color: Color = OrColors.OnBackground,
) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        OrEyebrow(label)
        Box(modifier = Modifier.height(120.dp), contentAlignment = Alignment.Center) {
            Text(text = value, style = style, color = color, maxLines = 1)
        }
    }
}

@Composable
private fun PausedStage(
    uiState: InRideUiState,
    onResume: () -> Unit,
    onStayPaused: () -> Unit,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(OrSpacing.sm),
    ) {
        Text(
            text = if (uiState.autoPaused) "AUTO-PAUSED" else "PAUSED",
            style = OrType.StatValue,
            color = OrColors.Warning,
        )
        Text(
            text = TimeFormat.elapsed(uiState.elapsedSec),
            style = OrType.MetricPrimary,
            color = OrColors.OnBackground,
        )
        Text("Ride time stopped", style = OrType.Body, color = OrColors.OnSurfaceMuted)

        if (uiState.autoPaused) {
            Text("Pedal to resume", style = OrType.Title, color = OrColors.OnBackground)
            OrSecondaryButton("Stay paused", onClick = onStayPaused, modifier = Modifier.width(200.dp))
            if (uiState.heartRateConnected && uiState.heartRateBpm != null) {
                Text("♥ ${uiState.heartRateBpm} BPM", style = OrType.Subtitle, color = OrColors.OnBackground)
            }
        } else {
            if (uiState.sensorsAvailable && uiState.metrics.cadenceRpm > 0) {
                Text(
                    "Still paused · Tap Resume to record",
                    style = OrType.Title,
                    color = OrColors.Warning,
                    textAlign = TextAlign.Center,
                )
            }
            OrPrimaryButton("Resume", onClick = onResume, icon = OrIcons.Play, modifier = Modifier.width(200.dp))
        }
    }
}

@Composable
private fun BikeConnectionLostStage(uiState: InRideUiState) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(OrSpacing.sm),
    ) {
        Text(
            text = "BIKE CONNECTION LOST",
            style = OrType.StatValue,
            color = OrColors.Warning,
            textAlign = TextAlign.Center,
        )
        Text("Your recorded ride is intact", style = OrType.Title, color = OrColors.OnBackground)
        Text(
            text = TimeFormat.elapsed(uiState.elapsedSec),
            style = OrType.MetricPrimary,
            color = OrColors.OnBackground,
        )
        OrEyebrow("Recorded ride time")
        Text(
            text = "%.2f %s  ·  %.0f kJ".format(
                uiState.units.distance(uiState.distanceMiles), uiState.units.distanceUnit, uiState.liveOutputKj,
            ),
            style = OrType.Title,
            color = OrColors.OnBackground,
        )
        Text("Reconnecting to bike…", style = OrType.Body, color = OrColors.OnSurfaceMuted)
    }
}

/**
 * The current zone: its colour as a swatch and its name in text colour, since zones 1, 2 and 7
 * are too dark to read as text on the ground (see [dev.digitalducktape.openride.ui.designsystem.OrZoneColors]).
 */
@Composable
private fun ZoneChip(zone: PowerZone, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .background(OrColors.Surface, OrShapes.Pill)
            .padding(horizontal = OrSpacing.md, vertical = OrSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(OrSpacing.sm + OrSpacing.xs),
    ) {
        Box(Modifier.size(OrSpacing.md).background(zoneColor(zone), CircleShape))
        Text(
            text = "Zone ${zone.number} · ${zone.label}",
            style = OrType.Subtitle,
            color = OrColors.OnBackground,
        )
    }
}

/**
 * Progress along the loaded GPX route (PRD #21/T21) — grade, percent complete and distance
 * remaining, advancing purely with accumulated ride distance. Display-only: Gen 2 has no
 * auto-resistance, so nothing here drives the bike.
 */
@Composable
private fun RouteProgressRow(
    routeName: String?,
    position: RoutePosition,
    units: UnitSystem,
    modifier: Modifier = Modifier,
) {
    val remaining = units.distanceFromMeters(position.remainingMeters)
    Column(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = routeName ?: "Route",
                style = OrType.Body,
                color = OrColors.OnSurfaceMuted,
                maxLines = 1,
            )
            Text(
                text = "%+.1f%% grade  •  %.2f %s to go".format(position.gradePercent, remaining, units.distanceUnit),
                style = OrType.Body,
                color = OrColors.OnSurfaceMuted,
                maxLines = 1,
            )
        }
        LinearProgressIndicator(
            progress = { position.progressFraction.toFloat() },
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = OrSpacing.sm)
                .height(OrSpacing.xs),
            color = OrColors.Info,
            trackColor = OrColors.Divider,
            drawStopIndicator = {},
            gapSize = 0.dp,
        )
    }
}

/** Compact goal readout for the timer's sub-label (PRD P1-3) — the top-edge hairline
 *  carries the progress itself. */
private fun goalShortLabel(goal: RideGoal): String = when (goal) {
    is RideGoal.Duration -> "Goal ${TimeFormat.elapsed(goal.targetSec)}"
    is RideGoal.Output -> "Goal %.0f kJ".format(goal.targetKj)
    RideGoal.None -> ""
}
