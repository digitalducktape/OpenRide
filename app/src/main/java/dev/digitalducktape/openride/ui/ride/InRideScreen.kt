package dev.digitalducktape.openride.ui.ride

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.digitalducktape.openride.core.ride.FtpTestPhase
import dev.digitalducktape.openride.core.ride.FtpTestWorkout
import dev.digitalducktape.openride.core.ride.GoalCompletion
import dev.digitalducktape.openride.core.ride.GuidedWorkout
import dev.digitalducktape.openride.core.ride.IntervalBeep
import dev.digitalducktape.openride.core.ride.IntervalKind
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
import dev.digitalducktape.openride.ui.designsystem.component.OrAccentButton
import dev.digitalducktape.openride.ui.designsystem.component.OrConfirmDialog
import dev.digitalducktape.openride.ui.designsystem.component.OrEyebrow
import dev.digitalducktape.openride.ui.designsystem.component.OrLabel
import dev.digitalducktape.openride.ui.designsystem.component.OrPrimaryButton
import dev.digitalducktape.openride.ui.designsystem.component.OrSecondaryButton
import dev.digitalducktape.openride.ui.designsystem.zoneColor
import dev.digitalducktape.openride.ui.music.NowPlayingDocked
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
) {
    val uiState by viewModel.uiState.collectAsState(initial = remember { viewModel.currentRide() })
    val scope = rememberCoroutineScope()
    var showEndConfirmation by remember { mutableStateOf(false) }
    var activeCueFlash by remember { mutableStateOf<IntervalBeep?>(null) }
    LaunchedEffect(viewModel) {
        viewModel.guidedCueEvents.collect { cue ->
            activeCueFlash = cue
            delay(650L)
            if (activeCueFlash == cue) activeCueFlash = null
        }
    }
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
        onAnswer = viewModel::reportBack,
    )
    ShowSummaryWhenFinished(uiState.sessionState, onRideEnded)

    val timedSec = viewModel.timedGoalSec
    val standings by produceState<RaceStandings?>(null, timedSec) {
        if (timedSec != null) viewModel.race(timedSec).collect { value = it }
    }
    val race = standings?.let { TimedRace(it, timedSec ?: 0, finished = uiState.elapsedSec >= (timedSec ?: 0), hidden = raceHidden) }
    val racing = standings?.racing == true
    LaunchedEffect(racing, raceHidden) { if (racing) viewModel.reportRace(raceHidden) }
    // Once a ride, however often the rider comes back to this screen.
    val celebrate = remember { !viewModel.recordCelebrated }
    LaunchedEffect(race?.record != null) { if (race?.record != null) viewModel.recordCelebrated = true }

    InRideContent(
        uiState = uiState,
        onPauseResume = { if (uiState.isPaused) viewModel.resume() else viewModel.pause() },
        onEndRide = { showEndConfirmation = true },
        onStayPaused = { viewModel.pause() },
        onSkipInterval = viewModel::skipInterval,
        activeCueFlash = activeCueFlash,
        onKeepRiding = viewModel::keepRidingAfterGoal,
        onFinishAndSave = { scope.launch { viewModel.endRide() } },
        modifier = modifier,
        race = race,
        onRaceHiddenChange = onRaceHiddenChange,
        celebrate = celebrate,
    )

    if (showEndConfirmation) {
        val scoredLive = uiState.ftpTestLive?.takeIf { it.inScoredBlock }
        if (scoredLive != null) {
            OrConfirmDialog(
                title = "End FTP test early?",
                text = "Your 20-minute effort won't be scored (${IntervalLabels.countdown(scoredLive.scoredRemainingSec)} left). Your ride and totals will still be saved.",
                confirmText = "End test",
                dismissText = "Keep going",
                destructive = true,
                onDismiss = { showEndConfirmation = false },
                onConfirm = {
                    showEndConfirmation = false
                    scope.launch { viewModel.endRide() }
                },
            )
        } else {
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
    onSkipInterval: (forward: Boolean) -> Unit = {},
    activeCueFlash: IntervalBeep? = null,
    onKeepRiding: () -> Unit = {},
    onFinishAndSave: () -> Unit = onEndRide,
    race: TimedRace? = null,
    onRaceHiddenChange: (Boolean) -> Unit = {},
    celebrate: Boolean = false,
    musicPanel: @Composable () -> Unit = { NowPlayingPanel() },
    dockedMusicPanel: @Composable () -> Unit = { NowPlayingDocked() },
) = Box(modifier.fillMaxSize().background(OrColors.Background)) {
    val showDashboard = uiState.sensorsAvailable && !uiState.isPaused
    val manualPause = uiState.isPaused && !uiState.autoPaused
    val showingGoalComplete = uiState.sensorsAvailable &&
        uiState.goalCompletion == GoalCompletion.Prompting &&
        (!uiState.isPaused || uiState.autoPaused)
    // Keep the top-left timer and guided bar anchored when auto-pause engages during the prompt
    // so stopping pedaling after a finished workout causes zero layout jump.
    val showRideHeaderAndBar = showDashboard || showingGoalComplete

    // Dock & shrink the left music card cleanly as 3-2-1 begins into the scored FTP block, and
    // expand it back as 3-2-1 begins into Cooldown.
    val cue = uiState.intervalCue
    val inScoredBlock = uiState.ftpTestLive?.inScoredBlock == true
    val enteringScoredCountdown = cue?.next?.scored == true && cue.remainingSec <= GuidedWorkout.COUNTDOWN_SEC
    val exitingScoredCountdown = inScoredBlock && cue?.next?.kind == IntervalKind.Cooldown && cue.remainingSec <= GuidedWorkout.COUNTDOWN_SEC
    val useDockedMusic = (inScoredBlock && !exitingScoredCountdown) || enteringScoredCountdown

    // Single topStageOwner: GuidedCountdownStage owns the top-center slot during 3-2-1 and the
    // initial 2 s of GO! / COOL DOWN, so FtpTopCueSlot yields cleanly with zero overlap.
    val countdownOwnsTop = showDashboard &&
        uiState.guidedWorkout != null &&
        !showingGoalComplete &&
        (
            (cue != null && cue.remainingSec in 1..GuidedWorkout.COUNTDOWN_SEC) ||
                (cue != null && uiState.intervalPositionSec in cue.segment.startSec..(cue.segment.startSec + 1) && uiState.intervalPositionSec > 0) ||
                (cue == null && uiState.intervalPositionSec == uiState.guidedWorkout?.totalSec)
            )

    // Hoist the PR celebration to one call site so tapping Keep riding never replays fireworks.
    val record = race?.record
    val celebration = if (record != null) rememberCelebration(celebrate, record) else null
    if (!showingGoalComplete && record != null && celebration != null) {
        Fireworks(record, celebration, centerY = 0.2f, modifier = Modifier.fillMaxSize())
    }

    Column(Modifier.fillMaxSize()) {
        // An interval workout's blocks along the bottom already shows how far along it is.
        if (uiState.intervalCue == null) uiState.goalProgress?.let { GoalHairline(it) }

        // Independent layout regions keep music, metrics and route progress from drawing over
        // one another, including in the 1280 × 672 dp Bike+ window.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(128.dp)
                .padding(top = OrSpacing.md, start = OrSpacing.ScreenGutter, end = OrSpacing.ScreenGutter),
        ) {
            Column(modifier = Modifier.align(Alignment.TopStart)) {
                // The workout runs on the ride's clock, so it carries on, and stays in view, without the sensors.
                if (cue != null && !uiState.isPaused) {
                    IntervalHeader(uiState, cue)
                } else if (showRideHeaderAndBar) {
                    Text(
                        text = TimeFormat.elapsed(uiState.elapsedSec),
                        style = OrType.MetricTimer,
                        color = OrColors.OnBackground,
                    )
                    OrEyebrow(
                        goalHeaderEyebrow(uiState),
                        color = if (uiState.guidedWorkout != null && cue == null) OrColors.Success else OrColors.OnSurfaceMuted,
                    )
                    if (uiState.sessionState == RideSessionState.Active || uiState.autoPaused) {
                        RecordingIndicator(isPaused = uiState.isPaused)
                    }
                } else {
                    if (!uiState.sensorsAvailable && uiState.isPaused) {
                        OrEyebrow(if (uiState.autoPaused) "Auto-paused" else "Paused", color = OrColors.Warning)
                    }
                    if (uiState.goal != RideGoal.None) OrEyebrow(IntervalLabels.left(uiState) ?: goalShortLabel(uiState.goal))
                }
            }

            val guided = uiState.guidedWorkout
            if (guided != null && !countdownOwnsTop && (cue == null || cue.segment.skippable)) {
                val pos = uiState.intervalPositionSec
                val backLabel = if (cue == null) {
                    "◀ ${guided.segments.lastOrNull()?.displayLabel ?: "Previous interval"}"
                } else {
                    "Previous interval"
                }
                IntervalSkipButtons(
                    onSkip = onSkipInterval,
                    backLabel = backLabel,
                    backEnabled = guided.canSkipBackFrom(pos),
                    showNext = cue != null,
                    nextEnabled = guided.canSkipFrom(pos),
                    modifier = Modifier.align(Alignment.TopEnd).padding(end = SkipClearOfEnd),
                )
            }

            if (manualPause && uiState.sensorsAvailable) {
                // Resume is the primary action in the center stage. Keep End in its usual place.
                RideEndButton(onClick = onEndRide, modifier = Modifier.align(Alignment.BottomEnd))
            } else {
                RidePauseEndControls(
                    isPaused = uiState.isPaused,
                    onPauseResume = onPauseResume,
                    onEndRide = onEndRide,
                    requireHoldToTrigger = inScoredBlock && !uiState.isPaused,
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
            if (!useDockedMusic) {
                musicPanel()
            }
            Box(
                modifier = Modifier.weight(1f).fillMaxHeight(),
                contentAlignment = Alignment.Center,
            ) {
                when {
                    !uiState.sensorsAvailable -> SensorConnectionLostStage(uiState)
                    showingGoalComplete -> GoalCompletePanel(
                        title = goalCompleteTitle(uiState.goal),
                        autoPaused = uiState.autoPaused,
                        autoSaveRemainingSec = uiState.goalAutoSaveRemainingSec,
                        onKeepRiding = onKeepRiding,
                        onFinish = onFinishAndSave,
                        record = record,
                        lengthLabel = race?.lengthLabel.orEmpty(),
                        celebration = celebration,
                        modifier = Modifier.fillMaxSize(),
                    )
                    uiState.isPaused -> PausedStage(uiState, onPauseResume, onStayPaused)
                    inScoredBlock -> FtpTestScoredStage(
                        uiState = uiState,
                        live = uiState.ftpTestLive!!,
                        hideTopCue = countdownOwnsTop,
                    )
                    else -> PrimaryDashboard(uiState)
                }

                // Dimmed docked music strip tucked into the bottom-left pocket during the scored
                // FTP block so the rider can still skip a track while keeping the watts centered.
                androidx.compose.animation.AnimatedVisibility(
                    visible = useDockedMusic && showDashboard && !showingGoalComplete,
                    enter = fadeIn(tween(420)) + slideInVertically(tween(420)) { it / 2 },
                    exit = fadeOut(tween(260)) + slideOutVertically(tween(260)) { it / 2 },
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(bottom = OrSpacing.sm),
                ) {
                    dockedMusicPanel()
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

        uiState.guidedWorkout?.takeIf { uiState.intervalCue != null }?.let {
            // Edge to edge and down to the bar, lower when a route or scored FTP test needs the room.
            val blockHeight = if (inScoredBlock) 74.dp else if (uiState.routePosition != null) 84.dp else 128.dp
            IntervalBlocks(
                it,
                uiState.intervalPositionSec,
                Modifier.fillMaxWidth().height(blockHeight),
                lengths = true,
            )
        }

        // The class's bar. The stage above already says when the ride is paused or offline.
        RideMetricsDock(uiState = uiState, showNotices = false)
    }

    if (showDashboard && uiState.guidedWorkout != null && !showingGoalComplete) {
        GuidedCountdownStage(
            uiState = uiState,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 8.dp)
                .height(180.dp),
        )
    }

    if (!showingGoalComplete && record != null && celebration != null) {
        // Between the plane and the numbers.
        Column(Modifier.align(Alignment.TopCenter).padding(top = 100.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            HappyCrown(celebration)
            OrLabel(record.headline, style = OrType.ScreenTitle, color = OrColors.OnBackground, modifier = Modifier.padding(top = OrSpacing.xs))
            OrLabel(
                "%.0f kJ · %s".format(record.kj, record.detail(race.lengthLabel, justRide = true)),
                style = OrType.Body,
                color = OrColors.OnBackground,
            )
        }
    }

    // Draw peripheral screen-edge glow ON TOP of the dock & stage (no pointer input, so zero touch blocking)
    // and keep it in composition across pauses so resuming inside Final Push doesn't re-fire the pulse.
    FtpEdgeGlowOverlay(live = uiState.ftpTestLive, drawEnabled = showDashboard && inScoredBlock)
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

/** Keeps Back and Skip a good hand's width from Pause and End. */
private val SkipClearOfEnd = 280.dp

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
    val cueKind = uiState.intervalCue?.segment?.kind
    val metricTopInset = if (cueKind != null && uiState.sensorsAvailable) OrSpacing.sm else 0.dp
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        TargetFrameMetric(
            label = "Cadence (RPM)",
            value = uiState.metrics.cadenceRpm,
            target = cueKind?.cadence?.takeIf { uiState.sensorsAvailable },
            targetCaption = cueKind?.let { "Aim ${IntervalLabels.cadence(it)}" },
            inRangeCaption = cueKind?.let { "✓ ${IntervalLabels.cadence(it)}" },
            clockTickKey = uiState.elapsedSec,
            modifier = Modifier.weight(1f),
        )
        Column(
            modifier = Modifier.weight(1.6f).padding(top = metricTopInset),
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
            modifier = Modifier.weight(1f).padding(top = metricTopInset),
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
private fun SensorConnectionLostStage(uiState: InRideUiState) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(OrSpacing.sm),
    ) {
        Text(
            text = "SENSOR CONNECTION LOST",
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
        Text("Reconnecting to the sensors…", style = OrType.Body, color = OrColors.OnSurfaceMuted)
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

/**
 * Single lightweight `drawBehind` peripheral edge-glow pulse (800 ms) during a scored FTP test so
 * a rider with their head down catches phase changes, final-minute entry, and Too Hot warnings in
 * peripheral vision without layout cost.
 */
@Composable
private fun FtpEdgeGlowOverlay(
    live: dev.digitalducktape.openride.core.ride.FtpTestLiveState?,
    drawEnabled: Boolean,
) {
    val pulseAlpha = remember { Animatable(0f) }
    val defaultGlowColor = OrColors.Accent
    var glowColor by remember { mutableStateOf(live?.let { ftpPhaseColor(it.phase) } ?: defaultGlowColor) }
    var lastPhase by remember { mutableStateOf<FtpTestPhase?>(null) }
    var lastFinalMinute by remember { mutableStateOf(false) }
    var lastTooHot by remember { mutableStateOf(false) }

    val triggerColor: Color? = when {
        !drawEnabled || live == null -> null
        live.tooHotWarningActive && !lastTooHot -> OrColors.Warning
        live.inFinalMinute && !lastFinalMinute -> ftpPhaseColor(FtpTestPhase.FINAL_PUSH)
        lastPhase != null && lastPhase != live.phase -> ftpPhaseColor(live.phase)
        else -> null
    }

    LaunchedEffect(live?.phase, live?.inFinalMinute, live?.tooHotWarningActive, drawEnabled) {
        if (live != null && drawEnabled) {
            val nextColor = triggerColor
            lastPhase = live.phase
            lastFinalMinute = live.inFinalMinute
            lastTooHot = live.tooHotWarningActive
            if (nextColor != null) {
                glowColor = nextColor
                pulseAlpha.snapTo(0f)
                pulseAlpha.animateTo(0.45f, animationSpec = tween(durationMillis = 180))
                pulseAlpha.animateTo(0f, animationSpec = tween(durationMillis = 620))
            }
        } else if (live == null) {
            lastPhase = null
            lastFinalMinute = false
            lastTooHot = false
            pulseAlpha.snapTo(0f)
        }
    }

    if (!drawEnabled) return

    Box(
        modifier = Modifier
            .fillMaxSize()
            .drawBehind {
                val a = pulseAlpha.value
                if (a <= 0.005f) return@drawBehind
                val depth = 28.dp.toPx()
                val c = glowColor.copy(alpha = a)
                drawRect(
                    brush = Brush.verticalGradient(listOf(c, Color.Transparent), 0f, depth),
                    size = Size(size.width, depth),
                )
                drawRect(
                    brush = Brush.verticalGradient(listOf(Color.Transparent, c), size.height - depth, size.height),
                    topLeft = Offset(0f, size.height - depth),
                    size = Size(size.width, depth),
                )
                drawRect(
                    brush = Brush.horizontalGradient(listOf(c, Color.Transparent), 0f, depth),
                    size = Size(depth, size.height),
                )
                drawRect(
                    brush = Brush.horizontalGradient(listOf(Color.Transparent, c), size.width - depth, size.width),
                    topLeft = Offset(size.width - depth, 0f),
                    size = Size(depth, size.height),
                )
            },
    )
}

/** Compact goal readout for the timer's sub-label (PRD P1-3) — the top-edge hairline
 *  carries the progress itself. */
private fun goalShortLabel(goal: RideGoal): String = when (goal) {
    is RideGoal.Duration -> "Goal ${TimeFormat.elapsed(goal.targetSec)}"
    is RideGoal.Output -> "Goal %.0f kJ".format(goal.targetKj)
    is RideGoal.Intervals -> "Workout complete"
    is RideGoal.FtpTest -> "FTP test complete"
    RideGoal.None -> ""
}

private fun goalHeaderEyebrow(uiState: InRideUiState): String = when (val g = uiState.goal) {
    RideGoal.None -> "Elapsed"
    is RideGoal.Duration -> {
        val left = (g.targetSec - uiState.elapsedSec).coerceAtLeast(0)
        if (left > 0) {
            "Elapsed · ${TimeFormat.elapsed(left)} left of ${TimeFormat.elapsed(g.targetSec)}"
        } else {
            "Elapsed · ${TimeFormat.elapsed(g.targetSec)} goal done"
        }
    }
    is RideGoal.Output -> "Elapsed · %.0f / %.0f kJ".format(uiState.liveOutputKj, g.targetKj)
    is RideGoal.Intervals -> "${TimeFormat.elapsed(g.workout.totalSec)} workout done"
    is RideGoal.FtpTest -> "${TimeFormat.elapsed(g.workout.totalSec)} FTP test done"
}

private fun goalCompleteTitle(goal: RideGoal): String = when (goal) {
    is RideGoal.Duration -> "Time's up"
    is RideGoal.Output -> "Goal reached"
    is RideGoal.Intervals -> "Workout complete"
    is RideGoal.FtpTest -> "FTP test complete"
    RideGoal.None -> "Ride complete"
}
