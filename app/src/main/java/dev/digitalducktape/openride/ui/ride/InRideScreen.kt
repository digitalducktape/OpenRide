package dev.digitalducktape.openride.ui.ride

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.Icon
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
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.digitalducktape.openride.core.ride.FtpTestPhase
import dev.digitalducktape.openride.core.ride.FtpTestWorkout
import dev.digitalducktape.openride.core.ride.GoalCompletion
import dev.digitalducktape.openride.core.ride.GuidedFlashEvent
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
import dev.digitalducktape.openride.ui.designsystem.component.OrConfirmDialog
import dev.digitalducktape.openride.ui.designsystem.component.OrEyebrow
import dev.digitalducktape.openride.ui.designsystem.component.OrLabel
import dev.digitalducktape.openride.ui.designsystem.component.OrPrimaryButton
import dev.digitalducktape.openride.ui.designsystem.component.OrSecondaryButton
import dev.digitalducktape.openride.ui.designsystem.zoneNumeralColor
import dev.digitalducktape.openride.ui.music.NowPlayingDocked
import kotlin.coroutines.coroutineContext
import kotlin.math.roundToInt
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
    var latestFlashEvent by remember { mutableStateOf<GuidedFlashEvent?>(null) }
    LaunchedEffect(viewModel) {
        viewModel.guidedFlashEvents.collect { event ->
            latestFlashEvent = event
        }
    }
    var ftpFinishModel by remember { mutableStateOf<FtpFinishModel?>(null) }
    val completedFtpOutcome = uiState.ftpTestLive?.completedOutcome
    LaunchedEffect(completedFtpOutcome) {
        if (completedFtpOutcome != null && !viewModel.ftpFinishCelebrated) {
            viewModel.ftpFinishCelebrated = true
            ftpFinishModel = FtpFinishModel.from(
                outcome = completedFtpOutcome,
                previousFtp = uiState.ftpTestLive?.currentProfileFtp,
            )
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
        flashEvent = latestFlashEvent,
        ftpFinishModel = ftpFinishModel,
        onDismissFtpFinish = { ftpFinishModel = null },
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
    flashEvent: GuidedFlashEvent? = null,
    ftpFinishModel: FtpFinishModel? = null,
    onDismissFtpFinish: () -> Unit = {},
    forcedFtpFinishStage: FtpFinishStage? = null,
    forcedFtpFlagSec: Float? = null,
    forcedFtpCardClockSec: Float? = null,
    onKeepRiding: () -> Unit = {},
    onFinishAndSave: () -> Unit = onEndRide,
    race: TimedRace? = null,
    onRaceHiddenChange: (Boolean) -> Unit = {},
    celebrate: Boolean = false,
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

    // Keep the workout dead-centered in every mode by placing the compact 296 x 56 dp docked music
    // strip in one of three mutually exclusive slots:
    //  1. Top-center header on Just Ride / paused / finished workouts (when the timer is top-left).
    //  2. Left 296 dp pocket beside the centered 600 dp HeroPowerZoneBox on Intervals & FTP warm-up/cooldown.
    //  3. Bottom-center pocket during the scored 20-min FTP block, between Target and Est. FTP lines.
    val cue = uiState.intervalCue
    val inScoredBlock = uiState.ftpTestLive?.inScoredBlock == true
    val inFtpCooldown = uiState.guidedWorkout is FtpTestWorkout && cue?.segment?.kind == IntervalKind.Cooldown
    val musicInHeader = uiState.sensorsAvailable && !showingGoalComplete && !inScoredBlock &&
        (uiState.guidedWorkout == null || cue == null || uiState.isPaused)
    val musicInZonePocket = showDashboard && !showingGoalComplete && !inScoredBlock &&
        uiState.guidedWorkout != null && cue != null
    val musicInScoredBottom = showDashboard && !showingGoalComplete && inScoredBlock

    val ftpFinishActive = ftpFinishModel != null && showDashboard && !showingGoalComplete && !inScoredBlock
    // Here, so a pause in the middle of it doesn't start it over.
    val ftpFinishProgress = remember(ftpFinishModel) { ftpFinishModel?.let(::FtpFinishProgress) }
    // The flag and result need a tall slot above the numbers. A route gives up its row for them, and
    // for the rest of the cooldown has it back.
    val tallCueSlot = ftpFinishActive || (inFtpCooldown && uiState.routePosition == null)
    val suppressCountdownFinalLabel = ftpFinishModel?.showFlag == true && cue?.segment?.kind == IntervalKind.Cooldown

    // Single topStageOwner: GuidedCountdownStage owns the top-center slot during 3-2-1 and the
    // initial 2 s of GO! / COOL DOWN, so FtpTopCueSlot and GuidedEffortCuePill yield cleanly.
    val countdownOwnsTop = showDashboard &&
        uiState.guidedWorkout != null &&
        !showingGoalComplete &&
        (
            (cue != null && cue.remainingSec in 1..GuidedWorkout.COUNTDOWN_SEC && cue.next?.quietTransition != true) ||
                (
                    cue != null &&
                        !cue.segment.quietTransition &&
                        !suppressCountdownFinalLabel &&
                        uiState.intervalPositionSec in cue.segment.startSec..(cue.segment.startSec + 1) &&
                        uiState.intervalPositionSec > 0
                    ) ||
                (cue == null && uiState.intervalPositionSec == uiState.guidedWorkout?.totalSec)
            )
    val comingUpOwnsTop = showDashboard &&
        uiState.guidedWorkout != null &&
        !showingGoalComplete &&
        !inScoredBlock &&
        !ftpFinishActive &&
        cue != null &&
        cue.next?.quietTransition != true &&
        cue.remainingSec in (GuidedWorkout.COUNTDOWN_SEC + 1)..CountdownBurstMath.NEXT_UP_LEAD_SEC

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
                    IntervalHeader(uiState, cue, countdownShown = countdownOwnsTop)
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
                        RecordingIndicator(
                            isPaused = uiState.isPaused,
                            ftpStatus = IntervalLabels.ftpHeaderStatus(uiState),
                        )
                    }
                } else {
                    if (!uiState.sensorsAvailable && uiState.isPaused) {
                        OrEyebrow(if (uiState.autoPaused) "Auto-paused" else "Paused", color = OrColors.Warning)
                    }
                    if (uiState.goal != RideGoal.None) OrEyebrow(IntervalLabels.left(uiState) ?: goalShortLabel(uiState.goal))
                }
            }

            if (musicInHeader) {
                Box(modifier = Modifier.align(Alignment.TopCenter)) {
                    dockedMusicPanel()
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
                    requireHoldToTrigger = inScoredBlock && !uiState.isPaused,
                    modifier = Modifier.align(Alignment.TopEnd),
                )
            }
        }

        val guided = uiState.guidedWorkout
        val canShowIntervalSkip = guided != null && (cue == null || cue.segment.skippable)
        val intervalSkipVisible = canShowIntervalSkip && !countdownOwnsTop
        val intervalSkipInZonePocket = showDashboard && !showingGoalComplete && !inScoredBlock && cue != null
        val intervalSkipContent: (@Composable () -> Unit)? = if (guided != null && canShowIntervalSkip) {
            val pos = uiState.intervalPositionSec
            val lastSegName = guided.segments.lastOrNull()?.displayLabel
            val backLabel = if (cue == null) lastSegName ?: "Prev" else "Prev"
            val backDescription = if (cue == null && lastSegName != null) {
                "Back to $lastSegName interval"
            } else {
                "Previous interval"
            }
            val isFinishStep = guided is FtpTestWorkout &&
                cue != null &&
                cue.next == null &&
                cue.segment.kind == IntervalKind.Cooldown
            val nextLabel = if (isFinishStep) "Finish ride" else "Next"
            val nextDescription = if (isFinishStep) "Finish ride" else "Next interval"
            {
                IntervalSkipButtons(
                    onSkip = onSkipInterval,
                    backLabel = backLabel,
                    backDescription = backDescription,
                    backEnabled = guided.canSkipBackFrom(pos),
                    showNext = cue != null,
                    nextLabel = nextLabel,
                    nextDescription = nextDescription,
                    nextEnabled = guided.canSkipFrom(pos),
                    isFinishAction = isFinishStep,
                )
            }
        } else {
            null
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
                    else -> PrimaryDashboard(
                        uiState = uiState,
                        hideTopCue = countdownOwnsTop || ftpFinishActive,
                        showComingUp = comingUpOwnsTop,
                        reserveFinishHeader = tallCueSlot,
                        startPocket = if (musicInZonePocket) dockedMusicPanel else null,
                        endPocket = if (intervalSkipInZonePocket && intervalSkipContent != null) {
                            {
                                androidx.compose.animation.AnimatedVisibility(
                                    visible = intervalSkipVisible,
                                    enter = fadeIn(tween(200)),
                                    exit = fadeOut(tween(200)),
                                ) {
                                    intervalSkipContent()
                                }
                            }
                        } else {
                            null
                        },
                        modifier = if (tallCueSlot) {
                            Modifier.align(Alignment.BottomCenter).padding(bottom = OrSpacing.xs)
                        } else {
                            Modifier
                        },
                    )
                }

                if (ftpFinishActive) {
                    FtpFinishOverlay(
                        model = checkNotNull(ftpFinishModel),
                        onFinished = onDismissFtpFinish,
                        progress = checkNotNull(ftpFinishProgress),
                        forcedStage = forcedFtpFinishStage,
                        forcedFlagSec = forcedFtpFlagSec,
                        forcedCardClockSec = forcedFtpCardClockSec,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .widthIn(max = 680.dp)
                            .height(146.dp),
                    )
                }

                // Fallback bottom-right interval skip buttons when PrimaryDashboard is not active
                // (paused, sensors lost, goal complete, or finished workout).
                if (!intervalSkipInZonePocket && intervalSkipVisible && intervalSkipContent != null) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(bottom = OrSpacing.sm),
                    ) {
                        intervalSkipContent()
                    }
                }

                // Dimmed docked music strip centered at the bottom during the scored 20-min FTP block,
                // tucked cleanly between Target and Est. FTP lines so watts stay dead centered.
                androidx.compose.animation.AnimatedVisibility(
                    visible = musicInScoredBottom,
                    enter = fadeIn(tween(420)) + slideInVertically(tween(420)) { it / 2 },
                    exit = fadeOut(tween(260)) + slideOutVertically(tween(260)) { it / 2 },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = OrSpacing.sm),
                ) {
                    dockedMusicPanel()
                }
            }
        }

        uiState.routePosition?.takeUnless { ftpFinishActive }?.let { position ->
            RouteProgressRow(
                routeName = uiState.route?.name,
                position = position,
                units = uiState.units,
                modifier = Modifier.padding(
                    horizontal = OrSpacing.ScreenGutter,
                    vertical = if (uiState.guidedWorkout != null) OrSpacing.sm else OrSpacing.md,
                ),
            )
        }

        uiState.guidedWorkout?.takeIf { uiState.intervalCue != null }?.let {
            // Edge to edge and down to the bar; stay at 74 dp across the scored FTP test and its
            // stepped cooldown so the metric row never jumps when the flag/result hands off to cooldown.
            val blockHeight = if (inScoredBlock || inFtpCooldown || ftpFinishActive) 74.dp else if (uiState.routePosition != null) 84.dp else 128.dp
            IntervalBlocks(
                it,
                uiState.intervalPositionSec,
                Modifier.fillMaxWidth().height(blockHeight),
                lengths = true,
            )
        }

        // Shared 298 | 660 | 298 dock grid: keep the center sparkline stable across pauses on
        // Just Ride and non-scored Intervals so auto-pause doesn't shuffle the dock layout.
        RideMetricsDock(
            uiState = uiState,
            showNotices = false,
            primaryInHero = !showingGoalComplete && !inScoredBlock,
        )
    }

    if (showDashboard && uiState.guidedWorkout != null && !showingGoalComplete && !ftpFinishActive) {
        GuidedCountdownStage(
            uiState = uiState,
            suppressFinalLabel = suppressCountdownFinalLabel,
            showComingUpPill = false,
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

    // Draw peripheral screen-edge transition flash ON TOP of the dock & stage (no pointer input,
    // zero per-frame recomposition) for all guided workouts.
    GuidedTransitionFlashOverlay(
        flashEvent = flashEvent,
        live = uiState.ftpTestLive,
        drawEnabled = showDashboard && uiState.guidedWorkout != null && !showingGoalComplete,
    )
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
private fun PrimaryDashboard(
    uiState: InRideUiState,
    hideTopCue: Boolean = false,
    showComingUp: Boolean = false,
    reserveFinishHeader: Boolean = false,
    startPocket: (@Composable () -> Unit)? = null,
    endPocket: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val zone = uiState.currentZone
    val cue = uiState.intervalCue
    val cueSegment = cue?.segment
    val isPlainJustRide = cueSegment == null
    val live = uiState.sensorsAvailable
    val ftp = uiState.ftp?.takeIf { it > 0 }
    val cadenceRange = cueSegment?.effectiveCadence
    val stepElapsedSec = cueSegment?.let { (uiState.intervalPositionSec - it.startSec).coerceAtLeast(0) } ?: Int.MAX_VALUE
    val metricTopInset = if (cueSegment != null && live) OrSpacing.sm else 0.dp
    val workout = uiState.guidedWorkout
    val showEffortSlot = cue != null && workout != null && !reserveFinishHeader
    val showCooldownCueSlot = cue != null && workout != null && reserveFinishHeader
    val guidedNumberHeight = if (showCooldownCueSlot) 80.dp else 90.dp

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(if (showEffortSlot) OrSpacing.xs else 0.dp),
    ) {
        if (showEffortSlot || showCooldownCueSlot) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(if (showCooldownCueSlot) 144.dp else 52.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (!hideTopCue) {
                    if (showComingUp) {
                        GuidedComingUpPill(workout = workout!!, next = cue!!.next)
                    } else {
                        GuidedEffortCuePill(cue = cue!!)
                    }
                }
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            if (isPlainJustRide) {
                HeroFlankedMetric(
                    label = "Cadence (RPM)",
                    value = uiState.metrics.cadenceRpm.toString(),
                    avg = uiState.aggregates.avgCadence.toString(),
                    avgTrend = VideoHudLabels.trend(live, uiState.metrics.cadenceRpm, uiState.aggregates.avgCadence),
                    best = uiState.aggregates.maxCadence.toString(),
                    modifier = Modifier.weight(1f),
                )
            } else {
                TargetFrameMetric(
                    label = "Cadence (RPM)",
                    value = uiState.metrics.cadenceRpm,
                    target = cadenceRange?.takeIf { live },
                    targetCaption = cadenceRange?.let { "Aim ${IntervalLabels.cadence(it)}" },
                    inRangeCaption = cadenceRange?.let { "✓ ${IntervalLabels.cadence(it)}" },
                    numberHeight = guidedNumberHeight,
                    clockTickKey = uiState.elapsedSec,
                    gentle = cueSegment?.gentleCadence == true,
                    stepElapsedSec = stepElapsedSec,
                    modifier = Modifier.weight(1f),
                )
            }
            Column(
                modifier = Modifier.weight(1.6f).padding(top = metricTopInset),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (isPlainJustRide) {
                    HeroFlankedMetric(
                        label = "Output (W)",
                        value = uiState.metrics.powerWatts.toString(),
                        avg = uiState.aggregates.avgPower.toString(),
                        avgTrend = VideoHudLabels.trend(live, uiState.metrics.powerWatts, uiState.aggregates.avgPower),
                        best = uiState.aggregates.maxPower.toString(),
                        style = OrType.MetricHero,
                        valueColor = zoneNumeralColor(zone),
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    PrimaryMetric(
                        label = "Output (W)",
                        value = uiState.metrics.powerWatts.toString(),
                        style = if (showCooldownCueSlot) OrType.MetricPrimary else OrType.MetricHero.copy(fontSize = 84.sp, lineHeight = 88.sp),
                        color = zoneNumeralColor(zone),
                        numberHeight = guidedNumberHeight,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (uiState.ftp == null) {
                    Text(
                        text = "Set an FTP in your profile to see power zones",
                        style = OrType.Body,
                        color = OrColors.OnSurfaceMuted,
                        textAlign = TextAlign.Center,
                    )
                }
            }
            Column(
                modifier = Modifier.weight(1f).padding(top = metricTopInset),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (isPlainJustRide) {
                    val bestResistance = maxOf(
                        uiState.aggregates.maxResistance,
                        uiState.aggregates.avgResistance,
                        if (live) uiState.metrics.resistancePercent else 0,
                    )
                    HeroFlankedMetric(
                        label = "Resistance (%)",
                        value = uiState.metrics.resistancePercent.toString(),
                        avg = uiState.aggregates.avgResistance.toString(),
                        avgTrend = VideoHudLabels.trend(live, uiState.metrics.resistancePercent, uiState.aggregates.avgResistance),
                        best = bestResistance.toString(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    PrimaryMetric(
                        label = "Resistance (%)",
                        value = uiState.metrics.resistancePercent.toString(),
                        numberHeight = guidedNumberHeight,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                val maxRes = cueSegment?.maxResistancePct?.takeIf { live }
                if (maxRes != null) {
                    val overCap = uiState.metrics.resistancePercent > maxRes
                    Text(
                        text = "max $maxRes%",
                        style = OrType.Body,
                        color = if (overCap) OrColors.Warning else OrColors.OnSurfaceMuted,
                        maxLines = 1,
                        modifier = Modifier.padding(top = OrSpacing.xs),
                    )
                }
            }
        }
        val compactBox = showEffortSlot || showCooldownCueSlot
        if (ftp != null || startPocket != null || endPocket != null) {
            // Unified Hero FTP meter across Just Ride and Intervals: fixed 600 dp box dead center,
            // leaving symmetric 296 dp left (docked music) and right (Prev/Next interval) pockets.
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = if (compactBox) OrSpacing.xs else OrSpacing.sm),
            ) {
                if (startPocket != null) {
                    Box(modifier = Modifier.align(Alignment.CenterStart).widthIn(max = 296.dp)) {
                        startPocket()
                    }
                }
                if (ftp != null) {
                    HeroPowerZoneBox(
                        zone = zone,
                        powerWatts = uiState.metrics.powerWatts,
                        ftpWatts = ftp,
                        compactVertical = compactBox,
                        modifier = Modifier.align(Alignment.Center),
                    )
                } else {
                    Spacer(Modifier.height(56.dp).align(Alignment.Center))
                }
                if (endPocket != null) {
                    Box(modifier = Modifier.align(Alignment.CenterEnd).widthIn(max = 296.dp)) {
                        endPocket()
                    }
                }
            }
        }
    }
}

@Composable
private fun HeroFlankedMetric(
    label: String,
    value: String,
    avg: String,
    avgTrend: Boolean?,
    best: String,
    modifier: Modifier = Modifier,
    style: TextStyle = OrType.MetricPrimary,
    valueColor: Color = OrColors.OnBackground,
) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        OrEyebrow(label, color = OrColors.OnBackground.copy(alpha = 0.85f))
        Box(modifier = Modifier.height(120.dp), contentAlignment = Alignment.Center) {
            Row(
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(OrSpacing.md),
            ) {
                HeroFlankStat(label = "AVG", value = avg, trend = avgTrend, reserveTrendSlot = true)
                Text(text = value, style = style, color = valueColor, maxLines = 1)
                HeroFlankStat(label = "BEST", value = best, trend = null, reserveTrendSlot = false)
            }
        }
    }
}

@Composable
private fun HeroFlankStat(
    label: String,
    value: String,
    trend: Boolean?,
    reserveTrendSlot: Boolean,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.padding(bottom = 12.dp),
    ) {
        OrEyebrow(label, color = OrColors.OnSurfaceMuted)
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (trend != null) {
                Icon(
                    imageVector = Icons.Filled.ArrowDropDown,
                    contentDescription = if (trend) "above average" else "below average",
                    tint = if (trend) OrColors.Success else OrColors.OnSurfaceMuted,
                    modifier = Modifier
                        .size(22.dp)
                        .rotate(if (trend) 180f else 0f),
                )
            } else if (reserveTrendSlot) {
                Spacer(Modifier.size(22.dp))
            }
            Text(
                text = value,
                style = OrType.MetricFlank,
                color = OrColors.OnBackground,
                maxLines = 1,
            )
        }
    }
}

/**
 * Fixed-width (600 dp) Hero power-zone readout shared by Just Ride and Intervals:
 * - Left (`120 dp`, centered): `ZONE` / bold zone numeral / zone word underneath (never squishes bar).
 * - Center (`weight(1f)` = locked `308 dp`): 16 dp cumulative 7-segment [PowerZoneGauge] with `1..7`
 *   inside the segments and exact Coggan watt thresholds centered on the 6 boundary lines below.
 * - Right (`84 dp`, centered): `FTP` / bold tabular `%` (capped at `999%`) + matching bottom spacer.
 */
@Composable
private fun HeroPowerZoneBox(
    zone: PowerZone?,
    powerWatts: Int,
    ftpWatts: Int,
    modifier: Modifier = Modifier,
    compactVertical: Boolean = false,
) {
    val pctFtp = ((powerWatts.toDouble() / ftpWatts.toDouble()) * 100.0).roundToInt().coerceIn(0, 999)
    val eyebrowStyle = OrType.Eyebrow.copy(
        fontSize = 14.sp,
        lineHeight = if (compactVertical) 16.sp else 18.sp,
        letterSpacing = 1.4.sp,
    )
    val bigNumStyle = OrType.MetricFlank.copy(
        fontSize = if (compactVertical) 24.sp else 30.sp,
        lineHeight = if (compactVertical) 26.sp else 32.sp,
        fontWeight = FontWeight.Bold,
        fontFeatureSettings = "tnum",
    )
    val labelLineHeight = if (compactVertical) 16.sp else 18.sp
    Row(
        modifier = modifier
            .width(600.dp)
            .background(OrColors.Surface, OrShapes.Small)
            .padding(horizontal = 20.dp, vertical = if (compactVertical) 4.dp else 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Column(
            modifier = Modifier.width(128.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(if (compactVertical) 0.dp else 2.dp),
        ) {
            Text(text = "ZONE", style = eyebrowStyle, color = OrColors.OnSurfaceMuted, maxLines = 1)
            Text(
                text = zone?.number?.toString() ?: "-",
                style = bigNumStyle,
                color = zoneNumeralColor(zone),
                maxLines = 1,
                softWrap = false,
            )
            Text(
                text = zone?.label ?: "",
                style = OrType.Caption.copy(
                    fontSize = if (compactVertical) 14.sp else 15.sp,
                    lineHeight = labelLineHeight,
                    fontWeight = FontWeight.SemiBold,
                ),
                color = OrColors.OnBackground,
                maxLines = 1,
                softWrap = false,
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(if (compactVertical) 6.dp else 12.dp))
            PowerZoneGauge(
                zone = zone,
                powerWatts = powerWatts,
                ftpWatts = ftpWatts,
                modifier = Modifier.fillMaxWidth(),
                segmentHeight = if (compactVertical) 14.dp else 16.dp,
                gap = 2.dp,
                inactiveSegmentAlpha = 0.35f,
                showZoneNumbers = true,
                showBoundaryWatts = true,
                uniformSegmentHeight = true,
                showMatchstick = false,
            )
        }
        Column(
            modifier = Modifier.width(96.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(if (compactVertical) 0.dp else 2.dp),
        ) {
            Text(text = "FTP", style = eyebrowStyle, color = OrColors.OnSurfaceMuted, maxLines = 1)
            Text(
                text = "$pctFtp%",
                style = bigNumStyle,
                color = OrColors.OnBackground,
                maxLines = 1,
                softWrap = false,
            )
            Spacer(Modifier.height(if (compactVertical) 16.dp else 18.dp))
        }
    }
}

@Composable
private fun PrimaryMetric(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    style: TextStyle = OrType.MetricPrimary,
    color: Color = OrColors.OnBackground,
    numberHeight: Dp = 120.dp,
) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        OrEyebrow(label)
        Box(modifier = Modifier.height(numberHeight), contentAlignment = Alignment.Center) {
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
 * Unified lightweight `drawBehind` peripheral edge-flash overlay for ALL guided workouts so a rider
 * with their head down (or muted / wearing loud headphones) catches every automatic transition:
 * - Major transitions (`Go`, `EaseOff`, `PhaseTick`, `HalfwayTick`): 40 dp edge, 0.55 alpha, 900 ms.
 * - Alerts (`FinalMinuteTick`, `TooHotNudge`): 32 dp edge, 0.45 alpha, two quick pulses.
 * - Cooldown sub-steps (`CooldownStep`): calm 20 dp cool-blue edge, 0.25 alpha, 600 ms.
 * Never fires on 3-2-1 countdown ticks, manual skips, pause/resume, or the FTP result card.
 * Reads animated alpha strictly inside `drawBehind` for zero per-frame recomposition.
 */
@Composable
private fun GuidedTransitionFlashOverlay(
    flashEvent: GuidedFlashEvent?,
    live: dev.digitalducktape.openride.core.ride.FtpTestLiveState?,
    drawEnabled: Boolean,
) {
    val accentColor = OrColors.Accent
    val warningColor = OrColors.Warning
    val successColor = OrColors.Success
    val pulseAlpha = remember { Animatable(0f) }
    var glowColor by remember { mutableStateOf(accentColor) }
    var glowDepthDp by remember { mutableStateOf(40.dp) }
    var lastHandledId by remember { mutableStateOf<Long?>(null) }

    LaunchedEffect(flashEvent?.id, drawEnabled) {
        // A change that came while nothing could be drawn is old news by the time it can.
        val isNew = flashEvent != null && flashEvent.id != lastHandledId
        lastHandledId = flashEvent?.id
        if (!drawEnabled) {
            pulseAlpha.snapTo(0f)
            return@LaunchedEffect
        }
        val event = flashEvent?.takeIf { isNew } ?: return@LaunchedEffect

        val isAlert = event.beep == IntervalBeep.FinalMinuteTick || event.beep == IntervalBeep.TooHotNudge
        val isSoft = event.beep == IntervalBeep.CooldownStep
        glowColor = when (event.beep) {
            IntervalBeep.TooHotNudge -> warningColor
            IntervalBeep.FinalMinuteTick -> ftpPhaseColor(FtpTestPhase.FINAL_PUSH)
            IntervalBeep.PhaseTick, IntervalBeep.HalfwayTick -> live?.let { ftpPhaseColor(it.phase) } ?: accentColor
            IntervalBeep.CooldownStep -> intervalColor(IntervalKind.Cooldown)
            else -> event.incomingKind?.let(::intervalColor) ?: successColor
        }
        glowDepthDp = when {
            isSoft -> 20.dp
            isAlert -> 32.dp
            else -> 40.dp
        }
        val peakAlpha = when {
            isSoft -> 0.25f
            isAlert -> 0.45f
            else -> 0.55f
        }

        val motionScale = coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
        if (motionScale <= 0f) {
            pulseAlpha.snapTo(peakAlpha)
            delay(300L)
            pulseAlpha.snapTo(0f)
            return@LaunchedEffect
        }

        if (isAlert) {
            repeat(2) { idx ->
                pulseAlpha.snapTo(0f)
                pulseAlpha.animateTo(peakAlpha, animationSpec = tween(durationMillis = 120, easing = FastOutSlowInEasing))
                pulseAlpha.animateTo(0f, animationSpec = tween(durationMillis = 230, easing = FastOutSlowInEasing))
                if (idx == 0) delay(150L)
            }
        } else if (isSoft) {
            pulseAlpha.snapTo(0f)
            pulseAlpha.animateTo(peakAlpha, animationSpec = tween(durationMillis = 150, easing = FastOutSlowInEasing))
            pulseAlpha.animateTo(0f, animationSpec = tween(durationMillis = 450, easing = FastOutSlowInEasing))
        } else {
            pulseAlpha.snapTo(0f)
            pulseAlpha.animateTo(peakAlpha, animationSpec = tween(durationMillis = 120, easing = FastOutSlowInEasing))
            pulseAlpha.animateTo(0f, animationSpec = tween(durationMillis = 780, easing = FastOutSlowInEasing))
        }
    }

    if (!drawEnabled) return

    // Cache the 4 edge brushes once per color/depth change and animate opacity purely on the
    // GPU layer (graphicsLayer) so fades trigger zero recompositions and zero per-frame allocations.
    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = pulseAlpha.value }
            .drawWithCache {
                val depth = glowDepthDp.toPx()
                val topBrush = Brush.verticalGradient(listOf(glowColor, Color.Transparent), 0f, depth)
                val bottomBrush = Brush.verticalGradient(listOf(Color.Transparent, glowColor), size.height - depth, size.height)
                val leftBrush = Brush.horizontalGradient(listOf(glowColor, Color.Transparent), 0f, depth)
                val rightBrush = Brush.horizontalGradient(listOf(Color.Transparent, glowColor), size.width - depth, size.width)
                onDrawBehind {
                    drawRect(brush = topBrush, size = Size(size.width, depth))
                    drawRect(brush = bottomBrush, topLeft = Offset(0f, size.height - depth), size = Size(size.width, depth))
                    drawRect(brush = leftBrush, size = Size(depth, size.height))
                    drawRect(brush = rightBrush, topLeft = Offset(size.width - depth, 0f), size = Size(depth, size.height))
                }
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
