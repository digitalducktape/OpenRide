package dev.digitalducktape.openride.core.ride

import android.util.Log
import dev.digitalducktape.openride.core.data.FtpTestStatus
import dev.digitalducktape.openride.core.data.Ride
import dev.digitalducktape.openride.core.data.RideRepository
import dev.digitalducktape.openride.core.data.RideSample
import dev.digitalducktape.openride.core.sensor.BikeDataSource
import dev.digitalducktape.openride.core.sensor.BikeMetrics
import dev.digitalducktape.openride.core.sensor.ConnectionState
import dev.digitalducktape.openride.core.telemetry.BackUse
import dev.digitalducktape.openride.core.telemetry.ClassFinishChoice
import dev.digitalducktape.openride.core.telemetry.DiscardReason
import dev.digitalducktape.openride.core.telemetry.FtpTestResult
import dev.digitalducktape.openride.core.telemetry.GoalFinishChoice
import dev.digitalducktape.openride.core.telemetry.RideGoalKind
import dev.digitalducktape.openride.core.telemetry.NoOpTelemetry
import dev.digitalducktape.openride.core.telemetry.RideEnd
import dev.digitalducktape.openride.core.telemetry.RideEntry
import dev.digitalducktape.openride.core.telemetry.RideOutcome
import dev.digitalducktape.openride.core.telemetry.RideStart
import dev.digitalducktape.openride.core.telemetry.RideSummary
import dev.digitalducktape.openride.core.telemetry.RideTelemetryTracker
import dev.digitalducktape.openride.core.telemetry.RideType
import dev.digitalducktape.openride.core.telemetry.Telemetry
import dev.digitalducktape.openride.core.telemetry.TelemetryBuckets
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Lifecycle of a Just Ride or guided workout once its target/timer is reached. */
enum class GoalCompletion { Running, Prompting, KeptRiding }

/** A no-op heart-rate source: no strap paired, so every sample records a `null` bpm. */
private val NO_HEART_RATE: StateFlow<Int?> = MutableStateFlow(null).asStateFlow()

/**
 * Drives a single ride from start to finish: `Idle -> Active <-> Paused -> Finished`.
 *
 * While [RideSessionState.Active], an internal 1 Hz coroutine ticker (using the same
 * "tick via `delay`, driven by an injected [CoroutineScope]" pattern as
 * [dev.digitalducktape.openride.core.sensor.MockBikeDataSource], so tests can drive it with
 * virtual time) both advances [elapsedSec] and samples [BikeDataSource.metrics] into an
 * in-memory buffer. Pausing cancels the ticker so neither the elapsed timer nor the sample
 * buffer advance; resuming starts a fresh ticker that continues exactly where the old one
 * left off — no time or samples are lost or duplicated across a pause/resume cycle.
 *
 * [stop] computes final aggregates from the buffer and persists the ride + full sample
 * series via [RideRepository] in one transaction, then transitions to
 * [RideSessionState.Finished].
 *
 * @param scope coroutine scope the 1 Hz ticker and persistence run on. Pass a `TestScope`'s
 *   `backgroundScope` in tests to drive the simulation with virtual time.
 * @param heartRateBpm live bpm from whichever strap is currently paired (PRD P1-4, T17) —
 *   sampled into each [RideSample.heartRateBpm] alongside cadence/resistance/power. Defaults
 *   to a source that's always `null` (no strap), so every existing call site that doesn't
 *   care about heart rate is unaffected. Production wiring passes
 *   [dev.digitalducktape.openride.core.heartrate.HeartRateManager.bpm]; tests can pass a
 *   plain `MutableStateFlow<Int?>`.
 * @param autoPauseThresholdSec consecutive seconds of zero cadence — *after the rider has
 *   actually pedaled during the current Active stretch* — that trigger an automatic pause
 *   (PRD #20/T20, freewheel detection). Gating on "has pedaled" means a ride whose cadence
 *   simply starts at (or never leaves) zero never auto-pauses: this is specifically about a
 *   *spinning* rider coasting to a stop, not a sensor reading zero because nobody's on the
 *   bike. Auto-pause auto-resumes the instant cadence returns. Set to `0` (or negative) to
 *   disable auto-pause entirely; the default of 3 s matches the stock bike's freewheel feel.
 * @param autoPauseEnabled the rider's setting ([AutoPauseSettings]), read every tick so a change
 *   applies mid-ride. `false` never auto-pauses: the ride and the class keep running while the
 *   rider coasts or steps off for a cooldown. Defaults to on, as before.
 * @param telemetry receives `ride_start` / `ride_end` (#85); a failure there never reaches the ride.
 * @param rideTracker collects the per-ride props of `ride_end`; `null` sends defaults.
 * @param epochMillisProvider supplies the ride's start wall-clock time; injectable so tests
 *   don't depend on real time.
 * @param onRideSaved told about each ride once it's saved, on [scope] so [stop] never waits for
 *   it; production queues the ride webhook (#105). A failure there never reaches the ride.
 * @param maxHeartRateBpm resolves the rider's effective max HR for the ride's start year so it can
 *   be snapshotted on the saved [Ride]. Defaults to `null` (no HR zones configured).
 */
class RideSessionManager(
    private val bikeDataSource: BikeDataSource,
    private val rideRepository: RideRepository,
    private val scope: CoroutineScope,
    private val heartRateBpm: StateFlow<Int?> = NO_HEART_RATE,
    private val autoPauseThresholdSec: Int = 3,
    private val autoPauseEnabled: () -> Boolean = { true },
    private val telemetry: Telemetry = NoOpTelemetry,
    private val rideTracker: RideTelemetryTracker? = null,
    private val onRideSaved: suspend (Ride) -> Unit = {},
    private val maxHeartRateBpm: suspend (profileId: Long, rideStartEpochMs: Long) -> Int? = { _, _ -> null },
    private val ftpWattsSnapshot: suspend (profileId: Long) -> Int? = { null },
    private val onLifecycleEvent: RideLifecycleSink = RideLifecycleSink { _, _ -> },
    private val onClassEnded: (elapsedSec: Long, finished: Boolean) -> Unit = { _, _ -> },
    /** Monotonic elapsed-realtime clock for pause budgets so NTP/wall-clock jumps can't corrupt them. */
    private val elapsedRealtimeProvider: () -> Long = {
        runCatching { android.os.SystemClock.elapsedRealtime() }.getOrElse { System.currentTimeMillis() }
    },
    private val epochMillisProvider: () -> Long = System::currentTimeMillis,
) {
    private val _state = MutableStateFlow<RideSessionState>(RideSessionState.Idle)
    val state: StateFlow<RideSessionState> = _state.asStateFlow()

    private val _elapsedSec = MutableStateFlow(0)
    val elapsedSec: StateFlow<Int> = _elapsedSec.asStateFlow()

    private val _liveAggregates = MutableStateFlow(LiveAggregates())
    val liveAggregates: StateFlow<LiveAggregates> = _liveAggregates.asStateFlow()

    private val _recentSamples = MutableStateFlow<List<RideSample>>(emptyList())
    /**
     * Bounded rolling window (up to [RECENT_SAMPLE_WINDOW_SEC] 1 Hz samples) of the active ride's
     * live metrics, backing the real-time effort graph without copying the full session buffer.
     */
    val recentSamples: StateFlow<List<RideSample>> = _recentSamples.asStateFlow()

    private val _distanceMiles = MutableStateFlow(0.0)
    /**
     * Distance ridden so far, from the bike's speed, one tick at a time while Active (never while
     * Paused), persisted on [Ride.distanceMiles] when saved (#141). Kept here, not per screen, so a
     * view that appears mid-ride (the floating overlay, #100) shows the whole ride's distance.
     */
    val distanceMiles: StateFlow<Double> = _distanceMiles.asStateFlow()

    private val _goal = MutableStateFlow<RideGoal>(RideGoal.None)
    /** The rider's pre-ride target (PRD P1-3), if any. Set via [setGoal] before [start]. */
    val goal: StateFlow<RideGoal> = _goal.asStateFlow()

    private val _intervalOffsetSec = MutableStateFlow(0)
    /**
     * How far skips have moved a guided workout ([RideGoal.Intervals] or [RideGoal.FtpTest]) from
     * the ride's clock: the position in the workout is [elapsedSec] plus this. The ride's own time
     * never changes.
     */
    val intervalOffsetSec: StateFlow<Int> = _intervalOffsetSec.asStateFlow()

    private val _ftpTestLive = MutableStateFlow<FtpTestLiveState?>(null)
    /** Live pacing state during a guided [FtpTestWorkout]; `null` for any other ride. */
    val ftpTestLive: StateFlow<FtpTestLiveState?> = _ftpTestLive.asStateFlow()

    private val _guidedCueEvents = MutableSharedFlow<IntervalBeep>(extraBufferCapacity = 16)
    /**
     * Unified buffered stream of guided-workout cues (countdown, go, ease-off, checkpoints,
     * skips, and pacing nudges) consumed by [IntervalBeeper].
     */
    val guidedCueEvents: SharedFlow<IntervalBeep> = _guidedCueEvents.asSharedFlow()

    private val _guidedFlashEvents = MutableSharedFlow<GuidedFlashEvent>(extraBufferCapacity = 16)
    /**
     * Automatic guided-workout visual edge-flash events (never emitted on 3-2-1 countdown ticks,
     * manual skips, pause/resume, or the FTP result card).
     */
    val guidedFlashEvents: SharedFlow<GuidedFlashEvent> = _guidedFlashEvents.asSharedFlow()
    private var nextFlashEventId: Long = 0L
    /**
     * `true` only while [RideSessionState.Active], i.e. recording. Deliberately `false` while
     * [RideSessionState.Paused]; [keepAwake] is the one that covers a short break too.
     */
    private val _isRideActive = MutableStateFlow(false)
    val isRideActive: StateFlow<Boolean> = _isRideActive.asStateFlow()

    /**
     * `true` while the ride needs the display and the sensors: all of
     * [RideSessionState.Active] and the first [PAUSE_AWAKE_GRACE_MS] of a pause, so a drink or a
     * towel doesn't cost the screen or the readings that auto-resume waits for. The activity and
     * the floating overlay map it to `FLAG_KEEP_SCREEN_ON` (PRD P0-10), and the USB board and HR
     * strap are held by it. Bounded, so a bike left paused still sleeps. Kept here so that leaving
     * and reopening a screen can't restart the grace.
     */
    private val _keepAwake = MutableStateFlow(false)
    val keepAwake: StateFlow<Boolean> = _keepAwake.asStateFlow()
    private val awakeLock = Any()
    private var pauseGraceJob: Job? = null

    /** What the ride remembers about its class, and which player may speak for it. */
    val classPlayback = ClassPlaybackTracker()

    /**
     * `true` while the ride is paused *because the rider stopped pedaling* (PRD #20/T20), as
     * opposed to a manual [pause]. Only an auto-pause auto-resumes when cadence returns; a
     * manual pause stays paused until [resume]. Lets the UI label the two differently while
     * both still report [RideSessionState.Paused].
     */
    private val _autoPaused = MutableStateFlow(false)
    val autoPaused: StateFlow<Boolean> = _autoPaused.asStateFlow()

    private val _goalCompletion = MutableStateFlow(GoalCompletion.Running)
    val goalCompletion: StateFlow<GoalCompletion> = _goalCompletion.asStateFlow()
    private val _goalAutoSaveRemainingSec = MutableStateFlow<Int?>(null)
    val goalAutoSaveRemainingSec: StateFlow<Int?> = _goalAutoSaveRemainingSec.asStateFlow()
    private var goalCompletionJob: Job? = null

    private val _activeSession = MutableStateFlow<ActiveSessionInfo?>(null)
    val activeSession: StateFlow<ActiveSessionInfo?> = _activeSession.asStateFlow()

    /**
     * Requests a non-game workout. Returning to the existing workout preserves its recording
     * and pause state. A different workout (including starting an FTP test while a regular Just
     * Ride is active) returns [RideEntryResult.Conflict] so the rider decides explicitly.
     *
     * When [goal] is supplied, it is applied atomically only if a new ride actually starts —
     * never leaking a stale goal when a conflict or rejection occurs.
     */
    fun requestRide(
        profileId: Long,
        videoId: String? = null,
        classInfo: ClassInfo? = null,
        entry: RideEntry,
        route: Boolean,
        goal: RideGoal? = null,
    ): RideEntryResult = synchronized(sessionLock) {
        if (_state.value == RideSessionState.Idle) {
            val previousGoal = _goal.value
            if (goal != null) _goal.value = goal
            if (start(profileId, videoId, classInfo = classInfo, entry = entry, route = route)) {
                return@synchronized RideEntryResult.Started(checkNotNull(activeSession.value))
            }
            if (goal != null) _goal.value = previousGoal
            return@synchronized RideEntryResult.Rejected
        }
        return@synchronized when (val current = _state.value) {
            is RideSessionState.Finished -> RideEntryResult.Finished(current.ride.id)
            RideSessionState.Active, RideSessionState.Paused -> {
                val session = activeSession.value ?: return@synchronized RideEntryResult.Rejected
                val requestingFtpTest = goal is RideGoal.FtpTest
                val activeIsFtpTest = _goal.value is RideGoal.FtpTest
                if (
                    session.profileId == profileId &&
                    session.videoId == videoId &&
                    !session.isGameRide &&
                    (!requestingFtpTest || activeIsFtpTest)
                ) {
                    RideEntryResult.Existing(session)
                } else {
                    RideEntryResult.Conflict(session)
                }
            }
            RideSessionState.Idle -> RideEntryResult.Rejected
        }
    }

    /** Atomically requests a guided 20-minute FTP test ride for [profileId]. */
    fun requestFtpTest(
        profileId: Long,
        test: FtpTestWorkout,
        entry: RideEntry,
        route: Boolean,
    ): RideEntryResult = requestRide(
        profileId = profileId,
        entry = entry,
        route = route,
        goal = RideGoal.FtpTest(test),
    )

    private var profileId: Long = 0
    private var videoId: String? = null
    private var classInfo: ClassInfo? = null
    private var gamePlan: String? = null
    private var rideType: RideType = RideType.JUST_RIDE

    /** Whether the current ride belongs to a Games hub visit (#35), which owns its controls. */
    val isGameRide: Boolean get() = activeSession.value?.isGameRide == true
    private var rideStartEpochMs: Long = 0
    private var currentLifecycleRideId: Int = 0
    private var tickerJob: Job? = null
    private var resumeWatcherJob: Job? = null
    @Volatile
    private var startFtpWatts: Int? = null
    private var ftpSnapshotJob: Job? = null
    // Freewheel tracking for the current Active stretch (reset on every entry into Active).
    private var zeroCadenceStreak: Int = 0
    private var hasPedaledThisStretch: Boolean = false
    // Serializes session transitions with a complete recording tick and stop admission.
    private val sessionLock = Any()
    private var saveInFlight: Deferred<Ride>? = null
    private val isSaving: Boolean get() = saveInFlight?.isCompleted == false
    private val sampleBuffer = mutableListOf<RideSample>()

    private var sumCadence: Long = 0
    private var sumPower: Long = 0
    private var sumResistance: Long = 0
    private var maxCadenceSeen: Int = 0
    private var maxPowerSeen: Int = 0
    private var maxResistanceSeen: Int = 0

    private var classEffort = ClassEffort()
    private var lastClassPositionSec: Double? = null
    private var classPositionAgeSec = 0

    /** Each workout segment's fullest unbroken attempt (the latest, on a tie), as sample times. */
    private val guidedSegmentBounds = mutableMapOf<Int, IntRange>()
    /** The attempt being ridden now; a skip starts a new one, so it never spans what came between. */
    private var guidedRun: Pair<Int, IntRange>? = null
    private var intervalSkipped = false

    // Scored-block tracking for an active FtpTestWorkout (guarded by sessionLock).
    private var scoredStartSampleSec: Int? = null
    private var scoredEndSampleSec: Int? = null
    private var scoredSamplesCount: Int = 0
    private var scoredConnectedSec: Int = 0
    private var scoredPowerSum: Long = 0L
    private var cumulativeScoredManualPauseMs: Long = 0L
    private var scoredManualPauseStartedMs: Long? = null
    private var tooHotStreakSec: Int = 0
    private var tooHotClearStreakSec: Int = 0
    private var tooHotActive: Boolean = false
    private var tooHotNudgeFired: Boolean = false
    private var latchedFtpOutcome: FtpTestOutcome? = null

    /**
     * Starts a new ride for [profileId]. No-op if not currently [RideSessionState.Idle].
     * [videoId] is the class the ride plays in the in-app player (v2), recorded on the
     * persisted ride for the Classes tab's "taken" badges; `null` for a Quick Start.
     * [classInfo] is what that class is called, saved with it.
     * [gamePlan] is the mini-games session plan the ride records (#35), saved as
     * [Ride.gamePlan]; `null` for any other ride. [entry] and [route] (a GPX route is loaded) only
     * feed `ride_start` telemetry.
     *
     * @return true if this call started a ride, false if one was already running (nothing changed).
     */
    fun start(
        profileId: Long,
        videoId: String? = null,
        gamePlan: String? = null,
        classInfo: ClassInfo? = null,
        entry: RideEntry,
        route: Boolean,
    ): Boolean = synchronized(sessionLock) {
        if (_state.value != RideSessionState.Idle) return false

        this.profileId = profileId
        this.videoId = videoId
        this.classInfo = classInfo
        this.gamePlan = gamePlan
        // A game sets its own efforts: a guided workout left over from Home must not beep over it.
        if (gamePlan != null && _goal.value.guidedWorkout != null) _goal.value = RideGoal.None
        rideStartEpochMs = epochMillisProvider()
        val candidateRideId = (rideStartEpochMs / 1000L).toInt().takeIf { it != 0 } ?: 1
        currentLifecycleRideId = if (candidateRideId == currentLifecycleRideId) {
            (candidateRideId + 1).takeIf { it != 0 } ?: 1
        } else {
            candidateRideId
        }
        sampleBuffer.clear()
        _recentSamples.value = emptyList()
        sumCadence = 0
        sumPower = 0
        sumResistance = 0
        maxCadenceSeen = 0
        maxPowerSeen = 0
        maxResistanceSeen = 0
        classEffort = ClassEffort()
        lastClassPositionSec = null
        _elapsedSec.value = 0
        _intervalOffsetSec.value = 0
        resetFtpTestTracking()
        _distanceMiles.value = 0.0
        _liveAggregates.value = LiveAggregates()
        startFtpWatts = null
        ftpSnapshotJob?.cancel()
        ftpSnapshotJob = scope.launch {
            startFtpWatts = try {
                ftpWattsSnapshot(profileId)?.takeIf { it > 0 }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        }
        autoPauseAllowed = true
        recordCelebrated = false
        ftpFinishCelebrated = false
        cancelGoalCompletionLocked()
        resetFreewheelTracking()
        classPlayback.clear()

        _activeSession.value = ActiveSessionInfo(profileId, videoId, gamePlan != null)
        _state.value = RideSessionState.Active
        _isRideActive.value = true
        setKeepAwake(true)
        (_goal.value as? RideGoal.FtpTest)?.workout?.let { test ->
            updateFtpTestLive(test, connected = false, latestWatts = 0, sampleTick = false)
        }
        startTicker()
        rideType = when {
            videoId != null -> RideType.CLASS
            gamePlan != null -> RideType.GAMES
            else -> RideType.JUST_RIDE
        }
        runCatching {
            rideTracker?.begin(rideType)
            telemetry.track(RideStart(rideType, entry, route, RideGoalKind.of(goal.value).takeIf { rideType != RideType.GAMES }))
        }
        emitLifecycle(RideLifecycleSignal.ACTIVE)
        return true
    }

    /** Whether the rider has seen the celebration of this ride's record, if it's a timed Just Ride with one. */
    var recordCelebrated: Boolean = false

    /** Whether the end-of-20-min FTP finish flag & result moment has already been shown for this ride. */
    var ftpFinishCelebrated: Boolean = false

    /**
     * Whether the freewheel auto-pause may fire. A game plan turns it off while the rider is
     * setting up (the intro card, a camera calibration): nobody pedals then, and a pause menu
     * over the setup screen is only confusing. Turning it off also ends an auto-pause already
     * in force and forgets any pedalling so far, so gameplay starts with a fresh stretch.
     * Every ride starts with it on.
     */
    var autoPauseAllowed: Boolean = true
        set(value) = synchronized(sessionLock) {
            if (field == value) return
            field = value
            if (!value) {
                if (_autoPaused.value) resume() else resetFreewheelTracking()
            }
        }

    /** Clears the per-stretch freewheel counters so a fresh Active stretch can't inherit a
     *  stale zero-cadence streak (which would auto-pause the moment it starts). */
    private fun resetFreewheelTracking() {
        zeroCadenceStreak = 0
        hasPedaledThisStretch = false
    }

    /**
     * Changes the mini-games plan the ride will be saved with ([Ride.gamePlan]): a Games hub
     * visit starts its ride with its first plan's id and switches to `visit` once it plays a
     * second plan. No-op unless [RideSessionState.Active] or [RideSessionState.Paused].
     */
    fun setGamePlan(gamePlan: String?) = synchronized(sessionLock) {
        if (isSaving) return
        val current = _state.value
        if (current !is RideSessionState.Active && current !is RideSessionState.Paused) return
        this.gamePlan = gamePlan
        _activeSession.value = _activeSession.value?.copy(isGameRide = gamePlan != null)
    }

    /**
     * Sets the rider's pre-ride goal (PRD P1-3). Only takes effect while
     * [RideSessionState.Idle] — a goal is a pre-ride decision, not something that changes
     * mid-ride — so this is a no-op once [start] has moved past Idle.
     */
    fun setGoal(goal: RideGoal) = synchronized(sessionLock) {
        if (_state.value != RideSessionState.Idle) return
        _goal.value = goal
    }

    /** Clears FTP test and guided-segment tracking for a fresh ride or after discard/reset. */
    private fun resetFtpTestTracking() {
        guidedSegmentBounds.clear()
        guidedRun = null
        intervalSkipped = false
        scoredStartSampleSec = null
        scoredEndSampleSec = null
        scoredSamplesCount = 0
        scoredConnectedSec = 0
        scoredPowerSum = 0L
        cumulativeScoredManualPauseMs = 0L
        scoredManualPauseStartedMs = null
        tooHotStreakSec = 0
        tooHotClearStreakSec = 0
        tooHotActive = false
        tooHotNudgeFired = false
        latchedFtpOutcome = null
        ftpFinishCelebrated = false
        _ftpTestLive.value = null
    }

    /** True when the current ride position sits inside a scored FTP test segment. */
    private fun isInScoredSegment(): Boolean {
        val workout = (_goal.value as? RideGoal.FtpTest)?.workout ?: return false
        val pos = _elapsedSec.value + _intervalOffsetSec.value
        return workout.cueAt(pos)?.segment?.scored == true
    }

    private fun closeOpenScoredManualPause() {
        val started = scoredManualPauseStartedMs ?: return
        cumulativeScoredManualPauseMs += (elapsedRealtimeProvider() - started).coerceAtLeast(0L)
        scoredManualPauseStartedMs = null
    }

    /**
     * Updates live FTP test pacing state and returns `true` when freewheel auto-pause should be
     * suppressed (inside the scored block or within the final 3 seconds before it begins).
     */
    private fun updateFtpTestLive(
        test: FtpTestWorkout,
        connected: Boolean,
        latestWatts: Int,
        sampleTick: Boolean,
    ): Boolean {
        if (sampleTick) {
            val sampleTSec = _elapsedSec.value - 1
            val sampleCue = test.cueAt(sampleTSec + _intervalOffsetSec.value)
            if (sampleCue?.segment?.scored == true) {
                if (scoredStartSampleSec == null) scoredStartSampleSec = sampleTSec
                scoredSamplesCount++
                if (connected) scoredConnectedSec++
                scoredPowerSum += latestWatts
                scoredEndSampleSec = sampleTSec + 1

                val targetWatts = test.targetScoredAvgWatts
                if (targetWatts != null && scoredSamplesCount <= FtpTestWorkout.TOO_HOT_WINDOW_SEC) {
                    if (!connected) {
                        // Freeze streaks during brief sensor dropouts instead of clearing an active warning.
                    } else if (!tooHotActive) {
                        if (latestWatts > targetWatts * FtpTestWorkout.TOO_HOT_RATIO) {
                            tooHotStreakSec++
                            if (tooHotStreakSec >= FtpTestWorkout.TOO_HOT_TRIGGER_SEC) {
                                tooHotActive = true
                                tooHotClearStreakSec = 0
                                if (!tooHotNudgeFired) {
                                    tooHotNudgeFired = true
                                    _guidedCueEvents.tryEmit(IntervalBeep.TooHotNudge)
                                    emitFlashLocked(IntervalBeep.TooHotNudge, IntervalKind.Scored)
                                }
                            }
                        } else {
                            tooHotStreakSec = 0
                        }
                    } else {
                        if (latestWatts < targetWatts * FtpTestWorkout.TOO_HOT_CLEAR_RATIO) {
                            tooHotClearStreakSec++
                            if (tooHotClearStreakSec >= FtpTestWorkout.TOO_HOT_CLEAR_SEC) {
                                tooHotActive = false
                                tooHotStreakSec = 0
                                tooHotClearStreakSec = 0
                            }
                        } else {
                            tooHotClearStreakSec = 0
                        }
                    }
                } else {
                    tooHotActive = false
                    tooHotStreakSec = 0
                    tooHotClearStreakSec = 0
                }
            }
        }

        val nowPos = _elapsedSec.value + _intervalOffsetSec.value
        val nowCue = test.cueAt(nowPos)
        val inScoredNow = nowCue?.segment?.scored == true
        val scoredAvg = if (scoredSamplesCount > 0) (scoredPowerSum.toDouble() / scoredSamplesCount).roundToInt() else 0
        // Only average samples belonging to the scored block so warm-up/settle watts never bleed in.
        val live3sCount = if (inScoredNow) scoredSamplesCount.coerceAtMost(3) else sampleBuffer.size.coerceAtMost(3)
        val recent = if (live3sCount > 0) sampleBuffer.takeLast(live3sCount) else emptyList()
        val live3s = if (recent.isEmpty()) 0 else (recent.sumOf { it.power }.toDouble() / recent.size).roundToInt()
        val projected = if (scoredSamplesCount >= FtpTestWorkout.PROJECTED_FTP_UNLOCK_SEC && scoredAvg > 0) {
            FtpTestScorer.derivedFtp(scoredAvg)
        } else {
            null
        }
        val scoredSegment = test.scoredSegment
        val scoredDuration = scoredSegment?.durationSec ?: test.scoredSec
        val elapsedInScored = if (inScoredNow) {
            (nowPos - checkNotNull(nowCue).segment.startSec).coerceIn(0, scoredDuration)
        } else {
            scoredSamplesCount.coerceIn(0, scoredDuration)
        }
        if (latchedFtpOutcome == null && !inScoredNow && scoredSegment != null && nowPos >= scoredSegment.endSec && scoredStartSampleSec != null) {
            closeOpenScoredManualPause()
            latchedFtpOutcome = FtpTestScorer.score(
                samples = sampleBuffer,
                scoredStartSampleSec = scoredStartSampleSec,
                scoredEndSampleSec = scoredEndSampleSec,
                expectedDurationSec = scoredDuration,
                connectedScoredSec = scoredConnectedSec,
                cumulativeManualPauseMs = cumulativeScoredManualPauseMs,
            )
        }

        _ftpTestLive.value = FtpTestLiveState(
            inScoredBlock = inScoredNow,
            scoredElapsedSec = elapsedInScored,
            scoredDurationSec = scoredDuration,
            scoredAvgWatts = scoredAvg,
            live3sWatts = live3s,
            targetWatts = test.targetScoredAvgWatts,
            currentProfileFtp = test.targetFtpWatts,
            projectedFtpWatts = projected,
            pacingPrompt = FtpTestWorkout.pacingPrompt(elapsedInScored, scoredDuration),
            manualPauseExceeded = cumulativeScoredManualPauseMs > FtpTestWorkout.MAX_MANUAL_PAUSE_MS,
            tooHotWarningActive = tooHotActive,
            phase = FtpTestWorkout.phaseAt(elapsedInScored, scoredDuration),
            completedOutcome = latchedFtpOutcome,
        )
        val enteringScoredSoon = nowCue?.next?.scored == true && nowCue.remainingSec <= GuidedWorkout.COUNTDOWN_SEC
        return inScoredNow || enteringScoredSoon
    }

    /** Moves the guided workout to its next segment, or back one. No-op without a workout, during a non-skippable block, or while idle. */
    fun skipInterval(forward: Boolean) = synchronized(sessionLock) {
        val workout = _goal.value.guidedWorkout ?: return
        val current = _state.value
        if (current !is RideSessionState.Active && current !is RideSessionState.Paused) return
        val elapsed = _elapsedSec.value
        val position = elapsed + _intervalOffsetSec.value
        val target = if (forward) workout.skipForward(position) else workout.skipBack(position)
        if (target == position) return
        _intervalOffsetSec.value = target - elapsed
        guidedRun = null
        intervalSkipped = true
        if (!isGameRide) {
            workout.beepAt(target)
                ?.takeUnless { it == IntervalBeep.CooldownStep }
                ?.let { _guidedCueEvents.tryEmit(it) }
        }
        if (workout is FtpTestWorkout) {
            updateFtpTestLive(workout, connected = false, latestWatts = 0, sampleTick = false)
        }
        if (isGoalReachedLocked()) {
            triggerGoalPromptLocked(delayPromptMs = 0L)
        } else if (_goalCompletion.value != GoalCompletion.Running) {
            cancelGoalCompletionLocked()
        }
    }

    /**
     * Manually pauses timer/sampling. A manual pause is deliberately *not* an [autoPaused] one,
     * so it will not auto-resume when the rider starts pedaling again — only [resume] brings it
     * back. During an auto-pause it turns that pause into a manual one (a game's pause button
     * can be pressed while freewheeling, #35); otherwise it is a no-op unless
     * [RideSessionState.Active].
     */
    fun pause() = synchronized(sessionLock) {
        if (isSaving) return
        if (_state.value == RideSessionState.Paused && _autoPaused.value) {
            resumeWatcherJob?.cancel()
            resumeWatcherJob = null
            _autoPaused.value = false
            emitLifecycle(RideLifecycleSignal.PAUSED)
            return
        }
        if (_state.value != RideSessionState.Active) return

        tickerJob?.cancel()
        tickerJob = null
        _autoPaused.value = false
        _state.value = RideSessionState.Paused
        _isRideActive.value = false
        if (isInScoredSegment() && scoredManualPauseStartedMs == null) {
            scoredManualPauseStartedMs = elapsedRealtimeProvider()
        }
        startPauseGrace()
        emitLifecycle(RideLifecycleSignal.PAUSED)
    }

    /**
     * Resumes timer/sampling from where it left off (whether the pause was manual or an
     * auto-pause). No-op unless [RideSessionState.Paused]. Cancels any freewheel resume-watcher
     * and starts the current Active stretch's freewheel tracking fresh.
     */
    fun resume() = synchronized(sessionLock) {
        if (isSaving) return
        if (_state.value != RideSessionState.Paused) return

        val wasAutoPaused = _autoPaused.value
        resumeWatcherJob?.cancel()
        resumeWatcherJob = null
        _autoPaused.value = false
        closeOpenScoredManualPause()
        resetFreewheelTracking()
        _state.value = RideSessionState.Active
        _isRideActive.value = true
        setKeepAwake(true)
        startTicker()
        (_goal.value as? RideGoal.FtpTest)?.workout?.let { test ->
            updateFtpTestLive(test, connected = false, latestWatts = 0, sampleTick = false)
        }
        if (!wasAutoPaused) {
            emitLifecycle(RideLifecycleSignal.ACTIVE)
        }
    }

    /** Dismisses the goal-complete prompt so the rider can keep spinning until they tap End.
     *  If freewheel auto-pause had already engaged while prompting, resumes active riding cleanly. */
    fun keepRidingAfterGoal() = synchronized(sessionLock) {
        if (_goalCompletion.value != GoalCompletion.Prompting) return
        goalCompletionJob?.cancel()
        goalCompletionJob = null
        _goalAutoSaveRemainingSec.value = null
        _goalCompletion.value = GoalCompletion.KeptRiding
        if (_state.value == RideSessionState.Paused && _autoPaused.value) {
            resume()
        }
    }

    private fun cancelGoalCompletionLocked(exceptJob: Job? = null) {
        if (goalCompletionJob != null && goalCompletionJob != exceptJob) {
            goalCompletionJob?.cancel()
        }
        goalCompletionJob = null
        _goalAutoSaveRemainingSec.value = null
        _goalCompletion.value = GoalCompletion.Running
    }

    private fun isGoalReachedLocked(): Boolean {
        if (videoId != null || gamePlan != null) return false
        return when (val g = _goal.value) {
            RideGoal.None -> false
            is RideGoal.Duration -> g.targetSec > 0 && _elapsedSec.value >= g.targetSec
            is RideGoal.Output -> g.targetKj > 0.0 && _liveAggregates.value.outputKj >= g.targetKj
            is RideGoal.Intervals -> g.workout.totalSec > 0 && (_elapsedSec.value + _intervalOffsetSec.value) >= g.workout.totalSec
            is RideGoal.FtpTest -> g.workout.totalSec > 0 && (_elapsedSec.value + _intervalOffsetSec.value) >= g.workout.totalSec
        }
    }

    private fun triggerGoalPromptLocked(delayPromptMs: Long = 0L) {
        if (_goalCompletion.value != GoalCompletion.Running) return
        if (goalCompletionJob?.isActive == true) return
        if (delayPromptMs <= 0L) {
            _goalCompletion.value = GoalCompletion.Prompting
        }
        goalCompletionJob = scope.launch {
            if (delayPromptMs > 0L) {
                delay(delayPromptMs)
                val ready = synchronized(sessionLock) {
                    val activeOrPaused = _state.value == RideSessionState.Active || _state.value == RideSessionState.Paused
                    if (activeOrPaused && _goalCompletion.value == GoalCompletion.Running && isGoalReachedLocked()) {
                        _goalCompletion.value = GoalCompletion.Prompting
                        true
                    } else {
                        false
                    }
                }
                if (!ready) return@launch
            }
            var idleSec = 0
            while (idleSec < GOAL_IDLE_SAVE_SEC) {
                delay(TICK_INTERVAL_MS)
                val stillPrompting = synchronized(sessionLock) {
                    _goalCompletion.value == GoalCompletion.Prompting &&
                        (_state.value == RideSessionState.Active || _state.value == RideSessionState.Paused)
                }
                if (!stillPrompting) return@launch
                val connected = bikeDataSource.connectionState.value == ConnectionState.Connected
                val pedaling = connected && bikeDataSource.metrics.value.cadenceRpm > 0
                val pausedByRider = synchronized(sessionLock) {
                    _state.value == RideSessionState.Paused && !_autoPaused.value
                }
                // Never count disconnected sensor seconds toward auto-save while BikeConnectionLostStage hides the prompt.
                idleSec = if (!connected || pedaling || pausedByRider) 0 else idleSec + 1
                _goalAutoSaveRemainingSec.value = if (idleSec > 0) (GOAL_IDLE_SAVE_SEC - idleSec).coerceAtLeast(0) else null
            }
            val callerJob = currentCoroutineContext()[Job]
            val shouldStop = synchronized(sessionLock) {
                if (_goalCompletion.value == GoalCompletion.Prompting &&
                    (_state.value == RideSessionState.Active || _state.value == RideSessionState.Paused)
                ) {
                    if (goalCompletionJob == callerJob) goalCompletionJob = null
                    _goalAutoSaveRemainingSec.value = null
                    true
                } else {
                    false
                }
            }
            if (shouldStop) stop(classFinished = false, autoSaved = true)
        }
    }

    /**
     * Stops the ride, computes final aggregates, and persists the ride + samples in one
     * transaction (via [RideRepository.saveRide]). Concurrent calls await the same save,
     * owned by [scope]; the first caller's [classFinished] is the one reported. Returns the persisted [Ride], or `null` if no ride is running or saving.
     */
    suspend fun stop(classFinished: Boolean = false): Ride? = stop(classFinished, autoSaved = false)

    private suspend fun stop(classFinished: Boolean, autoSaved: Boolean): Ride? {
        val callerJob = currentCoroutineContext()[Job]
        val save = synchronized(sessionLock) {
            saveInFlight?.takeUnless { it.isCompleted }?.let { return@synchronized it }
            val current = _state.value
            if (current !is RideSessionState.Active && current !is RideSessionState.Paused) return null

            val goalFinish = goalFinishLocked(autoSaved)
            // Publish the shared save before any caller can start it.
            val pending = scope.async(start = CoroutineStart.LAZY) { saveRide(classFinished, autoSaved, goalFinish) }
            saveInFlight = pending
            tickerJob?.cancel()
            tickerJob = null
            resumeWatcherJob?.cancel()
            resumeWatcherJob = null
            cancelGoalCompletionLocked(exceptJob = callerJob)
            _autoPaused.value = false
            _isRideActive.value = false
            setKeepAwake(false)
            pending
        }
        save.start()
        return save.await()
    }

    /**
     * How a Just Ride's goal went, for `ride_end`; null for any other ride. Read before the prompt is
     * cleared. Ending the ride any way at all once the goal is reached counts as finishing.
     */
    private fun goalFinishLocked(autoSaved: Boolean): GoalFinishChoice? = when {
        _goal.value == RideGoal.None || videoId != null || gamePlan != null -> null
        autoSaved -> GoalFinishChoice.AUTO_SAVED
        _goalCompletion.value == GoalCompletion.KeptRiding -> GoalFinishChoice.KEPT_RIDING
        _goalCompletion.value == GoalCompletion.Prompting || isGoalReachedLocked() -> GoalFinishChoice.FINISHED
        else -> GoalFinishChoice.NOT_REACHED
    }

    private suspend fun saveRide(classFinished: Boolean, autoSaved: Boolean, goalFinish: GoalFinishChoice?): Ride {
        var savedDistanceMiles = 0.0
        val (savedSamples, ftpOutcome, workoutJson) = synchronized(sessionLock) {
            closeOpenScoredManualPause()
            savedDistanceMiles = _distanceMiles.value
            val samplesCopy = sampleBuffer.toList()
            val guided = _goal.value.guidedWorkout
            val outcome = (guided as? FtpTestWorkout)?.let { test ->
                latchedFtpOutcome ?: FtpTestScorer.score(
                    samples = samplesCopy,
                    scoredStartSampleSec = scoredStartSampleSec,
                    scoredEndSampleSec = scoredEndSampleSec,
                    expectedDurationSec = test.scoredSegment?.durationSec ?: test.scoredSec,
                    connectedScoredSec = scoredConnectedSec,
                    cumulativeManualPauseMs = cumulativeScoredManualPauseMs,
                )
            }
            val recordedJson = guided?.takeIf { !isGameRide }?.let { workout ->
                RecordedWorkout.capture(workout, samplesCopy, guidedSegmentBounds.toMap()).encode()
            }
            Triple(samplesCopy, outcome, recordedJson)
        }
        val aggregates = _liveAggregates.value
        val outputKj = aggregates.outputKj
        // Common indoor-cycling approximation: kcal ~= kJ x 0.96 (roughly accounting for
        // human mechanical efficiency without needing rider weight for this formula).
        val calories = (outputKj * KCAL_PER_KJ).roundToInt()
        // A failed lookup only costs the ride its heart-rate zones, never the save.
        val rideMaxHr = try {
            maxHeartRateBpm(profileId, rideStartEpochMs)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        // Wait briefly for the ride-start FTP snapshot (if still in flight), then fall back if unavailable.
        ftpSnapshotJob?.join()
        val rideFtpWatts = startFtpWatts ?: try {
            ftpWattsSnapshot(profileId)?.takeIf { it > 0 }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }

        val playback = videoId?.let(classPlayback::bookmark)
        // The player knows the length best; the catalog's stands in until it has reported one.
        val timed = timedGoal
        val classLengthSec = if (timed != null) timed.classLengthSec else playback?.durationSec?.roundToInt() ?: classInfo?.lengthSec

        val ride = Ride(
            profileId = profileId,
            startEpochMs = rideStartEpochMs,
            durationSec = _elapsedSec.value,
            avgCadence = aggregates.avgCadence,
            maxCadence = aggregates.maxCadence,
            avgPower = aggregates.avgPower,
            maxPower = aggregates.maxPower,
            avgResistance = aggregates.avgResistance,
            outputKj = outputKj,
            calories = calories,
            videoId = videoId,
            gamePlan = gamePlan,
            maxHeartRateBpm = rideMaxHr,
            classTitle = classInfo?.title,
            classCreator = classInfo?.creator,
            classLengthSec = classLengthSec,
            classFinished = if (timed != null) _elapsedSec.value >= timed.targetSec else playback?.let { classFinished || it.finished },
            classOutputKj = aggregates.classSec?.let { aggregates.classOutputKj },
            goalSec = (goal.value as? RideGoal.Duration)?.targetSec,
            goalKj = (goal.value as? RideGoal.Output)?.targetKj,
            distanceMiles = savedDistanceMiles,
            ftpTestScoredAvgWatts = ftpOutcome?.scoredAvgWatts,
            ftpTestStatus = ftpOutcome?.status,
            workoutJson = workoutJson,
            ftpWatts = rideFtpWatts,
        )

        val rideId = rideRepository.saveRide(ride, savedSamples)
        val savedRide = ride.copy(id = rideId)
        scope.launch {
            try {
                onRideSaved(savedRide)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Never the URL: only that queuing failed.
                Log.w(TAG, "Couldn't queue the ride webhook: ${e.javaClass.simpleName}")
            }
        }
        synchronized(sessionLock) {
            if (videoId != null) runCatching { onClassEnded(savedRide.durationSec.toLong(), classFinished) }
            _state.value = RideSessionState.Finished(savedRide, autoSaved)
            emitLifecycle(RideLifecycleSignal.FINISHED)
            reportEnd(RideOutcome.SAVED, DiscardReason.NONE, ride.durationSec, goalFinish, savedRide.ftpTestStatus, guidedUse())
        }
        return savedRide
    }

    /**
     * Ends the ride without saving it and returns to [RideSessionState.Idle]. Used by the
     * mini-games (#35) for sessions too short or empty to belong in History. No-op unless
     * [RideSessionState.Active]/[RideSessionState.Paused]. [reason] only feeds `ride_end` telemetry.
     */
    fun discard(reason: DiscardReason) = synchronized(sessionLock) {
        if (isSaving) return
        val current = _state.value
        if (current !is RideSessionState.Active && current !is RideSessionState.Paused) return

        val activeSec = _elapsedSec.value
        val goalFinish = goalFinishLocked(autoSaved = false)
        val guided = guidedUse()

        tickerJob?.cancel()
        tickerJob = null
        resumeWatcherJob?.cancel()
        resumeWatcherJob = null
        ftpSnapshotJob?.cancel()
        ftpSnapshotJob = null
        startFtpWatts = null
        cancelGoalCompletionLocked()
        _autoPaused.value = false
        _isRideActive.value = false
        setKeepAwake(false)
        resetFreewheelTracking()
        _elapsedSec.value = 0
        _intervalOffsetSec.value = 0
        resetFtpTestTracking()
        _distanceMiles.value = 0.0
        _liveAggregates.value = LiveAggregates()
        startFtpWatts = null
        ftpSnapshotJob?.cancel()
        ftpSnapshotJob = scope.launch {
            startFtpWatts = try {
                ftpWattsSnapshot(profileId)?.takeIf { it > 0 }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        }
        _recentSamples.value = emptyList()
        sampleBuffer.clear()
        _goal.value = RideGoal.None
        classPlayback.clear()
        if (videoId != null) runCatching { onClassEnded(activeSec.toLong(), false) }
        _activeSession.value = null
        _state.value = RideSessionState.Idle
        emitLifecycle(RideLifecycleSignal.DISCARDED)
        reportEnd(RideOutcome.DISCARDED, reason, activeSec, goalFinish, ftpTest = null, guided)
    }

    /** The rider's answer to Back's "Leave ride screen?". Only feeds `ride_end` telemetry. */
    fun reportBack(use: BackUse) {
        rideTracker?.markBack(use)
    }

    /** What followed a class that played to its end. Only feeds `ride_end` telemetry. */
    fun reportClassFinish(choice: ClassFinishChoice) {
        rideTracker?.markClassFinish(choice)
    }

    /** The ride has a race on its screen, [hidden] or not. Only feeds `ride_end` telemetry. */
    fun reportRace(hidden: Boolean) {
        rideTracker?.markRace(hidden)
    }

    /** What `ride_end` says about a workout: whether Previous or Next interval was used. */
    private class GuidedUse(val skipped: Boolean)

    /** Null unless this ride is a guided workout. */
    private fun guidedUse(): GuidedUse? =
        if (_goal.value.guidedWorkout != null && !isGameRide) GuidedUse(intervalSkipped) else null

    /** Sends `ride_end`. [activeSec] is riding time only: the ticker runs while Active, so pauses (and a
     *  games hub visit, which pauses the ride) are not in it. Never throws. */
    private fun reportEnd(
        outcome: RideOutcome,
        reason: DiscardReason,
        activeSec: Int,
        goalFinish: GoalFinishChoice?,
        ftpTest: FtpTestStatus?,
        guided: GuidedUse?,
    ) {
        runCatching {
            val summary = rideTracker?.end() ?: RideSummary.EMPTY
            telemetry.track(
                RideEnd(
                    type = rideType,
                    duration = TelemetryBuckets.rideDuration(activeSec.toLong()),
                    outcome = outcome,
                    discardReason = reason,
                    hr = summary.hr,
                    hrDrops = summary.hrDrops,
                    sensor = summary.sensor,
                    music = summary.music,
                    musicControlsUsed = summary.musicControlsUsed,
                    overlay = summary.overlay,
                    overlayView = summary.overlayView,
                    // Only a saved ride was "ended"; a discard is the app's call, not the rider's.
                    endedFrom = summary.endedFrom.takeIf { outcome == RideOutcome.SAVED },
                    back = summary.back,
                    classFinish = summary.classFinish,
                    race = summary.race,
                    goalFinish = goalFinish,
                    ftpTest = ftpTest?.let(FtpTestResult::of),
                    cues = guided?.let { summary.cues },
                    intervalSkipped = guided?.skipped,
                ),
            )
        }
    }

    /** Returns to [RideSessionState.Idle], ready for another ride. No-op unless [RideSessionState.Finished]. */
    fun reset() = synchronized(sessionLock) {
        if (_state.value !is RideSessionState.Finished) return

        saveInFlight = null
        resumeWatcherJob?.cancel()
        resumeWatcherJob = null
        ftpSnapshotJob?.cancel()
        ftpSnapshotJob = null
        startFtpWatts = null
        cancelGoalCompletionLocked()
        _autoPaused.value = false
        resetFreewheelTracking()
        _elapsedSec.value = 0
        _intervalOffsetSec.value = 0
        resetFtpTestTracking()
        _distanceMiles.value = 0.0
        _liveAggregates.value = LiveAggregates()
        startFtpWatts = null
        ftpSnapshotJob?.cancel()
        ftpSnapshotJob = scope.launch {
            startFtpWatts = try {
                ftpWattsSnapshot(profileId)?.takeIf { it > 0 }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        }
        _recentSamples.value = emptyList()
        sampleBuffer.clear()
        _goal.value = RideGoal.None
        classPlayback.clear()
        _activeSession.value = null
        _state.value = RideSessionState.Idle
    }

    private fun startTicker() {
        tickerJob = scope.launch {
            while (isActive) {
                delay(TICK_INTERVAL_MS)

                synchronized(sessionLock) {
                    if (!isActive) return@launch
                    val connected = bikeDataSource.connectionState.value == ConnectionState.Connected
                    val metrics = if (connected) bikeDataSource.metrics.value else BikeMetrics.ZERO
                    // Before the elapsed tick, so a screen that wakes on elapsedSec reads this second's distance.
                    _distanceMiles.value += metrics.speedMph / SECONDS_PER_HOUR

                    val newElapsed = _elapsedSec.value + 1
                    _elapsedSec.value = newElapsed
                    val classSec = classSecond()
                    sampleBuffer.add(
                        RideSample(
                            rideId = 0L, // resolved to the real generated id by RideRepository.saveRide
                            tSec = newElapsed - 1,
                            cadence = metrics.cadenceRpm,
                            resistance = metrics.resistancePercent,
                            power = metrics.powerWatts,
                            heartRateBpm = heartRateBpm.value,
                            classSec = classSec,
                        ),
                    )
                    val windowStart = (sampleBuffer.size - RECENT_SAMPLE_WINDOW_SEC).coerceAtLeast(0)
                    _recentSamples.value = sampleBuffer.subList(windowStart, sampleBuffer.size).toList()
                    val n = sampleBuffer.size

                    sumCadence += metrics.cadenceRpm
                    sumPower += metrics.powerWatts
                    sumResistance += metrics.resistancePercent
                    classEffort.add(classSec, metrics.powerWatts)
                    maxCadenceSeen = max(maxCadenceSeen, metrics.cadenceRpm)
                    maxPowerSeen = max(maxPowerSeen, metrics.powerWatts)
                    maxResistanceSeen = max(maxResistanceSeen, metrics.resistancePercent)

                    _liveAggregates.value = LiveAggregates(
                        avgCadence = (sumCadence / n).toInt(),
                        maxCadence = maxCadenceSeen,
                        avgPower = (sumPower / n).toInt(),
                        maxPower = maxPowerSeen,
                        avgResistance = (sumResistance / n).toInt(),
                        maxResistance = maxResistanceSeen,
                        // Each 1 Hz power sample represents one second of energy.
                        outputKj = sumPower / 1000.0,
                        classSec = classEffort.second,
                        classOutputKj = classEffort.joules / 1000.0,
                    )

                    val guidedWorkout = _goal.value.guidedWorkout
                    if (guidedWorkout != null && !isGameRide) {
                        val sampleTSec = newElapsed - 1
                        guidedWorkout.cueAt(sampleTSec + _intervalOffsetSec.value)?.let { segCue ->
                            val run = (guidedRun?.takeIf { it.first == segCue.index }?.second?.first ?: sampleTSec)..sampleTSec
                            guidedRun = segCue.index to run
                            val fullest = guidedSegmentBounds[segCue.index]
                            if (fullest == null || run.last - run.first >= fullest.last - fullest.first) {
                                guidedSegmentBounds[segCue.index] = run
                            }
                        }
                        val nextPos = newElapsed + _intervalOffsetSec.value
                        guidedWorkout.beepAt(nextPos)?.let { beep ->
                            _guidedCueEvents.tryEmit(beep)
                            if (beep != IntervalBeep.Countdown) {
                                emitFlashLocked(beep, guidedWorkout.cueAt(nextPos)?.segment?.kind)
                            }
                        }
                    }
                    val ftpTest = guidedWorkout as? FtpTestWorkout
                    val suppressAutoPause = if (ftpTest != null) {
                        updateFtpTestLive(ftpTest, connected = connected, latestWatts = metrics.powerWatts, sampleTick = true)
                    } else {
                        false
                    }
                    if (_goalCompletion.value == GoalCompletion.Running && isGoalReachedLocked()) {
                        triggerGoalPromptLocked(delayPromptMs = if (guidedWorkout != null) GUIDED_DONE_SETTLE_MS else 0L)
                    }

                    // Freewheel detection (PRD #20/T20): once the rider has actually pedaled this
                    // stretch, a run of zero-cadence seconds past the threshold auto-pauses.
                    // Suppressed inside a scored FTP test block (and its 3s lead-in) so coasting counts honestly.
                    if (!autoPauseAllowed || suppressAutoPause) {
                        // Setting up a game or inside the scored FTP test block: never auto-pause.
                    } else if (metrics.cadenceRpm > 0) {
                        hasPedaledThisStretch = true
                        zeroCadenceStreak = 0
                    } else if (connected && hasPedaledThisStretch) {
                        // A dropped sensor's zeros say nothing about the pedals, so they don't count.
                        zeroCadenceStreak++
                        if (autoPauseThresholdSec > 0 && autoPauseEnabled() && zeroCadenceStreak >= autoPauseThresholdSec) {
                            autoPause()
                            return@launch
                        }
                    }
                }
            }
        }
    }

    /** The time a Just Ride is raced over; `null` for any other ride, and for one without a time. */
    val timedGoal: RideGoal.Duration?
        get() = (_goal.value as? RideGoal.Duration)?.takeIf { videoId == null && gamePlan == null }

    /**
     * Which second of the class the rider is in, or `null` while its video isn't moving. A timed Just
     * Ride is a class without a video: it runs with the clock, and is over when its time is up.
     */
    private fun classSecond(): Int? {
        timedGoal?.let { goal -> return (_elapsedSec.value - 1).takeIf { it < goal.targetSec } }
        val playback = videoId?.let(classPlayback::bookmark) ?: return null
        // A live stream reports no length, and no place that a later take could come back to.
        val lengthSec = playback.durationSec?.toInt()?.takeIf { playback.stage == ClassStage.PLAYING } ?: return null
        classPositionAgeSec = if (playback.positionSec == lastClassPositionSec) classPositionAgeSec + 1 else 0
        lastClassPositionSec = playback.positionSec
        if (classPositionAgeSec > ClassPlayback.MAX_POSITION_AGE_SEC) return null
        return (playback.positionSec.toInt() + classPositionAgeSec).coerceAtMost(lengthSec)
    }

    /**
     * The rider's own past rides that this class, [lengthSec] long, can race: the best finished take of
     * it, and the best finished class of [sameLength]. One ride that is both races once, as the take.
     * A timed Just Ride races the same way ([course]).
     */
    suspend fun raceRivals(lengthSec: Int, sameLength: (Int) -> Boolean): Map<Racer, ClassPace> {
        val session = activeSession.value ?: return emptyMap()
        val timed = timedGoal
        val course: Any = videoId ?: timed?.targetSec ?: return emptyMap()
        return try {
            val finished = rideRepository.observeHistory(session.profileId).first()
                .filter { it.countsForPr && it.classFinished == true && (it.classOutputKj ?: 0.0) > 0 }
                .sortedByDescending { it.classOutputKj }
            val take = finished.filter { it.course == course }
                .firstNotNullOfOrNull { ride -> ClassPace.of(rideRepository.getSamples(ride.id))?.let { ride.id to it } }
            val lengthBest = finished.firstOrNull { it.classLengthSec?.let(sameLength) == true }.takeIf { timed == null || timed.classLengthSec != null }
            buildMap {
                if (lengthBest != null && lengthBest.id != take?.first) {
                    put(Racer.LENGTH_BEST, ClassPace.even(lengthBest.classOutputKj!!, lengthSec))
                }
                if (take != null) put(Racer.THIS_CLASS, take.second)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emptyMap() // Only costs the ride its race.
        }
    }

    /** What [raceRivals] would have had to beat before the rider reset their PRs, in kJ; empty if they never did. */
    suspend fun bestsBeforeReset(sameLength: (Int) -> Boolean): Map<Racer, Double> {
        val session = activeSession.value ?: return emptyMap()
        val timed = timedGoal
        val course: Any = videoId ?: timed?.targetSec ?: return emptyMap()
        return try {
            val old = rideRepository.observeHistory(session.profileId).first()
                .filter { !it.countsForPr && it.classFinished == true && (it.classOutputKj ?: 0.0) > 0 }
            buildMap {
                old.filter { it.course == course }.maxOfOrNull { it.classOutputKj!! }?.let { put(Racer.THIS_CLASS, it) }
                old.filter { it.classLengthSec?.let(sameLength) == true }.maxOfOrNull { it.classOutputKj!! }?.let { put(Racer.LENGTH_BEST, it) }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emptyMap() // Only costs the ride its celebration.
        }
    }

    /**
     * Auto-pauses because the rider stopped pedaling (PRD #20/T20). Unlike [pause], this marks
     * [autoPaused] and starts a watcher that auto-resumes the moment cadence returns.
     */
    private fun autoPause() {
        if (_state.value != RideSessionState.Active) return

        tickerJob?.cancel()
        tickerJob = null
        _autoPaused.value = true
        _state.value = RideSessionState.Paused
        _isRideActive.value = false
        startPauseGrace()
        startResumeWatcher()
    }

    /**
     * While auto-paused, polls cadence at the same 1 Hz cadence as the main ticker and
     * auto-resumes as soon as the rider pedals again. Only ever runs for an auto-pause — a
     * manual [pause] starts no watcher, so it never auto-resumes.
     */
    private fun startResumeWatcher() {
        resumeWatcherJob = scope.launch {
            while (isActive) {
                delay(TICK_INTERVAL_MS)
                synchronized(sessionLock) {
                    if (!isActive || _state.value != RideSessionState.Paused || !_autoPaused.value) return@launch
                    if (bikeDataSource.connectionState.value == ConnectionState.Connected &&
                        bikeDataSource.metrics.value.cadenceRpm > 0
                    ) {
                        resumeWatcherJob = null
                        _autoPaused.value = false
                        resetFreewheelTracking()
                        _state.value = RideSessionState.Active
                        _isRideActive.value = true
                        setKeepAwake(true)
                        startTicker()
                        return@launch
                    }
                }
            }
        }
    }

    /** Settles [keepAwake] now, ending any pause grace. */
    private fun setKeepAwake(awake: Boolean) = synchronized(awakeLock) {
        pauseGraceJob?.cancel()
        pauseGraceJob = null
        _keepAwake.value = awake
    }

    /** Leaves [keepAwake] on for a while after a pause begins. */
    private fun startPauseGrace() = synchronized(awakeLock) {
        pauseGraceJob?.cancel()
        pauseGraceJob = scope.launch {
            delay(PAUSE_AWAKE_GRACE_MS)
            // Under the lock, so a resume at this very moment can't be overruled.
            synchronized(awakeLock) { if (isActive) _keepAwake.value = false }
        }
    }

    private fun emitFlashLocked(beep: IntervalBeep, incomingKind: IntervalKind?) {
        nextFlashEventId++
        _guidedFlashEvents.tryEmit(GuidedFlashEvent(id = nextFlashEventId, beep = beep, incomingKind = incomingKind))
    }

    private fun emitLifecycle(signal: RideLifecycleSignal) {
        val rideId = currentLifecycleRideId
        try {
            onLifecycleEvent.onLifecycle(signal, rideId)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Best-effort companion broadcast must never disrupt ride state or persistence.
        }
    }

    companion object {
        private const val TAG = "RideSessionManager"
        private const val TICK_INTERVAL_MS = 1000L
        /** Idle seconds with zero cadence while prompting after a goal finishes before auto-saving. */
        const val GOAL_IDLE_SAVE_SEC = 60
        /** Let the final "DONE!" zoom-fade finish before swapping in the Workout complete prompt. */
        const val GUIDED_DONE_SETTLE_MS = 1_200L
        /** How long a pause keeps the screen and sensors on ([keepAwake]). */
        const val PAUSE_AWAKE_GRACE_MS = 2 * 60_000L
        /** Rolling window length (seconds at 1 Hz) exposed via [recentSamples] for live charts. */
        const val RECENT_SAMPLE_WINDOW_SEC = 150
        private const val SECONDS_PER_HOUR = 3600.0
    }
}
