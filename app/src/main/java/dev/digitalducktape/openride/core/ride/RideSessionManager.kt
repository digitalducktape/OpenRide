package dev.digitalducktape.openride.core.ride

import android.util.Log
import dev.digitalducktape.openride.core.data.Ride
import dev.digitalducktape.openride.core.data.RideRepository
import dev.digitalducktape.openride.core.data.RideSample
import dev.digitalducktape.openride.core.sensor.BikeDataSource
import dev.digitalducktape.openride.core.sensor.BikeMetrics
import dev.digitalducktape.openride.core.sensor.ConnectionState
import dev.digitalducktape.openride.core.telemetry.BackUse
import dev.digitalducktape.openride.core.telemetry.ClassFinishChoice
import dev.digitalducktape.openride.core.telemetry.DiscardReason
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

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
    private val onLifecycleEvent: RideLifecycleSink = RideLifecycleSink { _, _ -> },
    private val onClassEnded: (elapsedSec: Long, finished: Boolean) -> Unit = { _, _ -> },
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
     * How far skips have moved an interval workout ([RideGoal.Intervals]) from the ride's clock:
     * the position in the workout is [elapsedSec] plus this. The ride's own time never changes.
     */
    val intervalOffsetSec: StateFlow<Int> = _intervalOffsetSec.asStateFlow()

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

    private val _activeSession = MutableStateFlow<ActiveSessionInfo?>(null)
    val activeSession: StateFlow<ActiveSessionInfo?> = _activeSession.asStateFlow()

    /**
     * Requests a non-game workout. Returning to the existing workout preserves its recording
     * and pause state. A different workout needs an explicit decision before it may start.
     */
    fun requestRide(
        profileId: Long,
        videoId: String? = null,
        classInfo: ClassInfo? = null,
        entry: RideEntry,
        route: Boolean,
    ): RideEntryResult {
        if (start(profileId, videoId, classInfo = classInfo, entry = entry, route = route)) {
            return RideEntryResult.Started(checkNotNull(activeSession.value))
        }
        return when (val current = state.value) {
            is RideSessionState.Finished -> RideEntryResult.Finished(current.ride.id)
            RideSessionState.Active, RideSessionState.Paused -> {
                val session = activeSession.value ?: return RideEntryResult.Rejected
                if (session.profileId == profileId && session.videoId == videoId && !session.isGameRide) {
                    RideEntryResult.Existing(session)
                } else {
                    RideEntryResult.Conflict(session)
                }
            }
            RideSessionState.Idle -> RideEntryResult.Rejected
        }
    }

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

    private var classEffort = ClassEffort()
    private var lastClassPositionSec: Double? = null
    private var classPositionAgeSec = 0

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
        // A game sets its own efforts: an interval workout left over from Home must not beep over it.
        if (gamePlan != null && _goal.value is RideGoal.Intervals) _goal.value = RideGoal.None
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
        classEffort = ClassEffort()
        lastClassPositionSec = null
        _elapsedSec.value = 0
        _intervalOffsetSec.value = 0
        _distanceMiles.value = 0.0
        _liveAggregates.value = LiveAggregates()
        autoPauseAllowed = true
        recordCelebrated = false
        resetFreewheelTracking()
        classPlayback.clear()

        _activeSession.value = ActiveSessionInfo(profileId, videoId, gamePlan != null)
        _state.value = RideSessionState.Active
        _isRideActive.value = true
        setKeepAwake(true)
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

    /** Moves the interval workout to its next segment, or back one. No-op without a workout or a ride under way. */
    fun skipInterval(forward: Boolean) = synchronized(sessionLock) {
        val workout = (_goal.value as? RideGoal.Intervals)?.workout ?: return
        val current = _state.value
        if (current !is RideSessionState.Active && current !is RideSessionState.Paused) return
        val elapsed = _elapsedSec.value
        val position = elapsed + _intervalOffsetSec.value
        val target = if (forward) workout.skipForward(position) else workout.skipBack(position)
        _intervalOffsetSec.value = target - elapsed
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
        resetFreewheelTracking()
        _state.value = RideSessionState.Active
        _isRideActive.value = true
        setKeepAwake(true)
        startTicker()
        if (!wasAutoPaused) {
            emitLifecycle(RideLifecycleSignal.ACTIVE)
        }
    }

    /**
     * Stops the ride, computes final aggregates, and persists the ride + samples in one
     * transaction (via [RideRepository.saveRide]). Concurrent calls await the same save,
     * owned by [scope]; the first caller's [classFinished] is the one reported. Returns the persisted [Ride], or `null` if no ride is running or saving.
     */
    suspend fun stop(classFinished: Boolean = false): Ride? {
        val save = synchronized(sessionLock) {
            saveInFlight?.takeUnless { it.isCompleted }?.let { return@synchronized it }
            val current = _state.value
            if (current !is RideSessionState.Active && current !is RideSessionState.Paused) return null

            // Publish the shared save before any caller can start it.
            val pending = scope.async(start = CoroutineStart.LAZY) { saveRide(classFinished) }
            saveInFlight = pending
            tickerJob?.cancel()
            tickerJob = null
            resumeWatcherJob?.cancel()
            resumeWatcherJob = null
            _autoPaused.value = false
            _isRideActive.value = false
            setKeepAwake(false)
            pending
        }
        save.start()
        return save.await()
    }

    private suspend fun saveRide(classFinished: Boolean): Ride {
        val (savedSamples, savedDistanceMiles) = synchronized(sessionLock) {
            sampleBuffer.toList() to _distanceMiles.value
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
            _state.value = RideSessionState.Finished(savedRide)
            emitLifecycle(RideLifecycleSignal.FINISHED)
            reportEnd(RideOutcome.SAVED, DiscardReason.NONE, ride.durationSec)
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

        tickerJob?.cancel()
        tickerJob = null
        resumeWatcherJob?.cancel()
        resumeWatcherJob = null
        _autoPaused.value = false
        _isRideActive.value = false
        setKeepAwake(false)
        resetFreewheelTracking()
        _elapsedSec.value = 0
        _intervalOffsetSec.value = 0
        _distanceMiles.value = 0.0
        _liveAggregates.value = LiveAggregates()
        _recentSamples.value = emptyList()
        sampleBuffer.clear()
        _goal.value = RideGoal.None
        classPlayback.clear()
        if (videoId != null) runCatching { onClassEnded(activeSec.toLong(), false) }
        _activeSession.value = null
        _state.value = RideSessionState.Idle
        emitLifecycle(RideLifecycleSignal.DISCARDED)
        reportEnd(RideOutcome.DISCARDED, reason, activeSec)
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

    /** Sends `ride_end`. [activeSec] is riding time only: the ticker runs while Active, so pauses (and a
     *  games hub visit, which pauses the ride) are not in it. Never throws. */
    private fun reportEnd(outcome: RideOutcome, reason: DiscardReason, activeSec: Int) {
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
        _autoPaused.value = false
        resetFreewheelTracking()
        _elapsedSec.value = 0
        _intervalOffsetSec.value = 0
        _distanceMiles.value = 0.0
        _liveAggregates.value = LiveAggregates()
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

                    _liveAggregates.value = LiveAggregates(
                        avgCadence = (sumCadence / n).toInt(),
                        maxCadence = maxCadenceSeen,
                        avgPower = (sumPower / n).toInt(),
                        maxPower = maxPowerSeen,
                        avgResistance = (sumResistance / n).toInt(),
                        // Each 1 Hz power sample represents one second of energy.
                        outputKj = sumPower / 1000.0,
                        classSec = classEffort.second,
                        classOutputKj = classEffort.joules / 1000.0,
                    )

                    // Freewheel detection (PRD #20/T20): once the rider has actually pedaled this
                    // stretch, a run of zero-cadence seconds past the threshold auto-pauses.
                    if (!autoPauseAllowed) {
                        // Setting up a game: sitting still is expected, and doesn't count later.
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
        /** How long a pause keeps the screen and sensors on ([keepAwake]). */
        const val PAUSE_AWAKE_GRACE_MS = 2 * 60_000L
        /** Rolling window length (seconds at 1 Hz) exposed via [recentSamples] for live charts. */
        const val RECENT_SAMPLE_WINDOW_SEC = 150
        private const val KCAL_PER_KJ = 0.96
        private const val SECONDS_PER_HOUR = 3600.0
    }
}
