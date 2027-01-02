package dev.digitalducktape.openride.ui.ride

import androidx.lifecycle.ViewModel
import dev.digitalducktape.openride.core.data.ProfileRepository
import dev.digitalducktape.openride.core.data.Ride
import dev.digitalducktape.openride.core.data.RideSample
import dev.digitalducktape.openride.core.heartrate.HeartRateDataSource
import dev.digitalducktape.openride.core.profile.ActiveProfileHolder
import dev.digitalducktape.openride.core.ride.ClassPlaybackTracker
import dev.digitalducktape.openride.core.ride.ClassRace
import dev.digitalducktape.openride.core.ride.FtpTestLiveState
import dev.digitalducktape.openride.core.ride.GoalCompletion
import dev.digitalducktape.openride.core.ride.GuidedWorkout
import dev.digitalducktape.openride.core.ride.HR_ZONE_DEBOUNCE_MS
import dev.digitalducktape.openride.core.ride.HeartRateZone
import dev.digitalducktape.openride.core.ride.HrZoneInput
import dev.digitalducktape.openride.core.ride.IntervalBeep
import dev.digitalducktape.openride.core.ride.IntervalCue
import dev.digitalducktape.openride.core.ride.IntervalWorkout
import dev.digitalducktape.openride.core.ride.LiveAggregates
import dev.digitalducktape.openride.core.ride.PowerZone
import dev.digitalducktape.openride.core.ride.RaceStandings
import dev.digitalducktape.openride.core.ride.RideGoal
import dev.digitalducktape.openride.core.ride.RideSessionManager
import dev.digitalducktape.openride.core.ride.RideSessionState
import dev.digitalducktape.openride.core.ride.classLengthSec
import dev.digitalducktape.openride.core.ride.debounceHrZone
import dev.digitalducktape.openride.core.ride.effectiveMaxHeartRateBpm
import dev.digitalducktape.openride.core.ride.guidedWorkout
import java.time.Year
import dev.digitalducktape.openride.core.route.Route
import dev.digitalducktape.openride.core.route.RouteHolder
import dev.digitalducktape.openride.core.route.RoutePosition
import dev.digitalducktape.openride.core.sensor.BikeDataSource
import dev.digitalducktape.openride.core.sensor.BikeMetrics
import dev.digitalducktape.openride.core.sensor.ConnectionState
import dev.digitalducktape.openride.core.sensor.offlineFor
import dev.digitalducktape.openride.core.telemetry.BackUse
import dev.digitalducktape.openride.core.telemetry.ClassFinishChoice
import dev.digitalducktape.openride.core.telemetry.DiscardReason
import dev.digitalducktape.openride.core.units.UnitSystem
import dev.digitalducktape.openride.ui.classes.LengthFilter
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.runningFold
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart

/**
 * Combined snapshot the in-ride screen renders from. Kept as one immutable value (rather
 * than the screen collecting five separate flows) so a single [combine] is the only place
 * that has to reason about how the pieces line up.
 *
 * @param sensorsOffline the app's one "sensors offline" rule said so (issue #56: anything but
 *   Connected, a silent board included, for 10 s): the screen shows the "Sensors not
 *   detected" banner and blank tiles (PRD P0-9) — never a fake zero reading.
 * @param goal the rider's pre-ride target (PRD P1-3), or [RideGoal.None].
 * @param ftp the active rider's FTP in watts, or `null` if not set — drives [currentZone].
 * @param heartRateBpm live bpm from the active profile's paired strap (PRD P1-4, T17), or
 *   `null` if either no strap is paired or it hasn't delivered a reading yet.
 * @param heartRatePaired whether the active profile has a strap paired at all — distinct
 *   from [heartRateBpm] being non-null, since a paired-but-not-yet-connected strap should
 *   still show its tile (as "--"), not hide it entirely.
 * @param heartRateConnectionState the paired strap's live connection state, `Unavailable` if
 *   none is paired.
 */
data class InRideUiState(
    val elapsedSec: Int = 0,
    val sessionState: RideSessionState = RideSessionState.Idle,
    val metrics: BikeMetrics = BikeMetrics.ZERO,
    val aggregates: LiveAggregates = LiveAggregates(),
    val sensorsOffline: Boolean = false,
    val distanceMiles: Double = 0.0,
    val goal: RideGoal = RideGoal.None,
    val ftp: Int? = null,
    val maxHeartRateBpm: Int? = null,
    val heartRateBpm: Int? = null,
    val heartRatePaired: Boolean = false,
    val heartRateConnectionState: ConnectionState = ConnectionState.Unavailable,
    /**
     * Live debounced heart-rate zone (5 zones from [maxHeartRateBpm]), or `null` when max HR is
     * unset, HR is disconnected, or BPM is non-positive. Defaults to the immediate zone for direct
     * snapshot construction in previews and tests; [LiveRideFeed] applies the 2 s debounce.
     */
    val currentHrZone: HeartRateZone? = if (heartRateConnectionState == ConnectionState.Connected) {
        HeartRateZone.forBpm(heartRateBpm, maxHeartRateBpm)
    } else {
        null
    },
    val autoPaused: Boolean = false,
    val route: Route? = null,
    val routePosition: RoutePosition? = null,
    /** Rolling window of recent 1 Hz ride samples (up to 150 s) for live effort charts. */
    val recentSamples: List<RideSample> = emptyList(),
    /** What the rider reads speed and distance in (#103); the numbers above stay mph and miles. */
    val units: UnitSystem = UnitSystem.Imperial,
    /** How far skips have moved a guided workout from the ride's clock. */
    val intervalOffsetSec: Int = 0,
    /** Live pacing state during a guided 20-minute FTP test; null for all other rides. */
    val ftpTestLive: FtpTestLiveState? = null,
    /** Whether a Just Ride / guided workout's target has been reached and is prompting to finish. */
    val goalCompletion: GoalCompletion = GoalCompletion.Running,
    /** Seconds until idle auto-save fires while [goalCompletion] is [GoalCompletion.Prompting], or null while pedaling. */
    val goalAutoSaveRemainingSec: Int? = null,
) {
    /** The guided workout (intervals or FTP test) being ridden, or `null`. */
    val guidedWorkout: GuidedWorkout? get() = goal.guidedWorkout

    /** The interval workout being ridden, or `null` (for non-FTP interval callers). */
    val intervalWorkout: IntervalWorkout? get() = (goal as? RideGoal.Intervals)?.workout
    val intervalPositionSec: Int get() = elapsedSec + intervalOffsetSec

    /** The workout's current part, or `null` without a workout or once it's complete. */
    val intervalCue: IntervalCue? get() = guidedWorkout?.cueAt(intervalPositionSec)

    val sensorsAvailable: Boolean get() = !sensorsOffline
    val isPaused: Boolean get() = sessionState == RideSessionState.Paused

    /** Whether the BPM tile should be shown on shared layouts (Just Ride, floating card): true
     *  once a BLE strap is paired OR a local DirCon HR bridge is actively streaming BPM. */
    val heartRateTileVisible: Boolean get() = heartRatePaired || heartRateConnected

    /** Whether the active profile has a usable positive max HR configured for HR zones. */
    val hasHeartRateZones: Boolean get() = maxHeartRateBpm != null && maxHeartRateBpm > 0

    /** Whether the paired strap is actually live right now (vs. paired but not yet connected). */
    val heartRateConnected: Boolean get() = heartRateConnectionState == ConnectionState.Connected

    /** Live running output in kilojoules, from the same accumulated energy used by [RideSessionManager.stop]. */
    val liveOutputKj: Double get() = aggregates.outputKj

    /** The live power zone (PRD P1-3), or `null` while sensors are down or FTP is unset. */
    val currentZone: PowerZone? get() = if (sensorsAvailable) PowerZone.forPower(metrics.powerWatts, ftp) else null

    /**
     * Fractional progress (0.0-1.0, clamped) toward [goal], or `null` when no goal is set or
     * the goal's target isn't a usable positive value.
     */
    val goalProgress: Double?
        get() = when (val g = goal) {
            RideGoal.None -> null
            is RideGoal.Duration -> (g.targetSec.takeIf { it > 0 })
                ?.let { (elapsedSec.toDouble() / it).coerceIn(0.0, 1.0) }
            is RideGoal.Output -> (g.targetKj.takeIf { it > 0.0 })
                ?.let { (liveOutputKj / it).coerceIn(0.0, 1.0) }
            is RideGoal.Intervals -> (g.workout.totalSec.takeIf { it > 0 })
                ?.let { (intervalPositionSec.toDouble() / it).coerceIn(0.0, 1.0) }
            is RideGoal.FtpTest -> (g.workout.totalSec.takeIf { it > 0 })
                ?.let { (intervalPositionSec.toDouble() / it).coerceIn(0.0, 1.0) }
        }
}

/**
 * In-ride screen (PRD P0-7/P0-9/P0-10/P1-3): the core screen, showing live cadence/resistance/
 * output tiles, the elapsed timer, live power-zone and goal progress, and pause/end controls.
 * A thin [ViewModel] over [LiveRideFeed], which the floating metrics overlay (#100) shares.
 */
class InRideViewModel(
    private val rideSessionManager: RideSessionManager,
    private val bikeDataSource: BikeDataSource,
    profileRepository: ProfileRepository,
    activeProfileHolder: ActiveProfileHolder,
    heartRateDataSource: HeartRateDataSource? = null,
    routeHolder: RouteHolder? = null,
    /** The app's one "sensors offline" rule ([dev.digitalducktape.openride.AppContainer.sensorsOffline]); `null` = not known yet. */
    sensorsOffline: Flow<Boolean?> = bikeDataSource.connectionState.offlineFor(),
    units: Flow<UnitSystem> = flowOf(UnitSystem.Imperial),
    currentYear: () -> Int = { Year.now().value },
    hrZoneDebounceMs: Long = HR_ZONE_DEBOUNCE_MS,
) : ViewModel() {
    private val feed = LiveRideFeed(
        rideSessionManager, bikeDataSource, profileRepository, activeProfileHolder, heartRateDataSource, routeHolder, sensorsOffline,
        units, currentYear, hrZoneDebounceMs,
    )

    val uiState: Flow<InRideUiState> = feed.uiState
    val sessionState = rideSessionManager.state
    val guidedCueEvents = rideSessionManager.guidedCueEvents
    val guidedFlashEvents = rideSessionManager.guidedFlashEvents

    /** The class's bookmark and current player, which outlive this screen with the ride. */
    val classPlayback: ClassPlaybackTracker get() = rideSessionManager.classPlayback

    /**
     * The ride as it stands, for the first frame before [uiState] emits. A reopened class builds
     * its player in that frame, so it must already know the ride is paused.
     */
    fun currentRide(): InRideUiState = InRideUiState(
        elapsedSec = rideSessionManager.elapsedSec.value,
        sessionState = rideSessionManager.state.value,
    )

    /** The time this Just Ride races over; `null` for a class or without one. */
    val timedGoalSec: Int? get() = rideSessionManager.timedGoal?.targetSec

    /** Whether this Just Ride's record has had its celebration, on this screen or an earlier visit to it. */
    var recordCelebrated: Boolean by rideSessionManager::recordCelebrated

    /** Whether the end-of-20-min FTP finish flag & result moment has already been shown for this ride. */
    var ftpFinishCelebrated: Boolean by rideSessionManager::ftpFinishCelebrated

    /** This class or timed Just Ride, [lengthSec] long, against the rider's own best; `null` with nothing to beat or set again. */
    fun race(lengthSec: Int): Flow<RaceStandings?> = flow {
        val race = ClassRace(
            rideSessionManager.raceRivals(lengthSec, LengthFilter.of(lengthSec)::matches),
            lengthCounts = rideSessionManager.timedGoal.let { it == null || it.classLengthSec != null },
            oldBests = rideSessionManager.bestsBeforeReset(LengthFilter.of(lengthSec)::matches),
        )
        // Nobody gains while the ride is paused, and no tick comes to say so.
        emitAll(
            rideSessionManager.liveAggregates.map(race::tick).combine(rideSessionManager.isRideActive) { standings, active ->
                if (active) standings else standings?.copy(gaining = false)
            },
        )
    }

    /** Whether the rider has turned the pedals in the last few recorded seconds. */
    fun pedaledRecently(): Boolean =
        rideSessionManager.recentSamples.value.takeLast(PEDALED_RECENTLY_SEC).any { it.cadence > 0 }

    /**
     * Returns once the rider has been off the pedals for [IDLE_BEFORE_SAVE_SEC] in a row. A pause
     * they pressed themselves doesn't count: they mean to come back. A dead sensor does, as its last
     * reading says nothing about now.
     */
    suspend fun awaitRiderStopped() {
        var idleSec = 0
        while (idleSec < IDLE_BEFORE_SAVE_SEC) {
            delay(1_000)
            val pedaling = bikeDataSource.connectionState.value == ConnectionState.Connected &&
                bikeDataSource.metrics.value.cadenceRpm > 0
            val pausedByRider = rideSessionManager.state.value == RideSessionState.Paused &&
                !rideSessionManager.autoPaused.value
            idleSec = if (pedaling || pausedByRider) 0 else idleSec + 1
        }
    }

    fun pause() = feed.pause()

    fun resume() = feed.resume()

    fun skipInterval(forward: Boolean) = feed.skipInterval(forward)

    fun keepRidingAfterGoal() = rideSessionManager.keepRidingAfterGoal()
    /**
     * Stops the ride and persists it. Deliberately does *not* call
     * [RideSessionManager.reset] — that happens when the summary screen this navigates to is
     * dismissed, so [RideSessionState.Finished] survives long enough for that screen (T8) to
     * rely on it if needed.
     */
    suspend fun endRide(classFinished: Boolean = false): Ride? = feed.endRide(classFinished)

    fun reportBack(use: BackUse) = rideSessionManager.reportBack(use)

    fun reportClassFinish(choice: ClassFinishChoice) = rideSessionManager.reportClassFinish(choice)

    fun reportRace(hidden: Boolean) = rideSessionManager.reportRace(hidden)

    /** Throws the ride away. `false` if it is still there, because a save had already begun. */
    fun discardRide(): Boolean {
        rideSessionManager.discard(DiscardReason.TOO_SHORT)
        return rideSessionManager.state.value == RideSessionState.Idle
    }

    companion object {
        private const val PEDALED_RECENTLY_SEC = 10
        const val IDLE_BEFORE_SAVE_SEC = 60
    }
}

/**
 * The live ride as one [InRideUiState] stream, outside any screen: sourced from
 * [RideSessionManager] (timer/aggregates/goal/distance), [BikeDataSource] (live sensor feed +
 * connectivity), and the active rider's FTP (for power-zone display). The in-ride screens read
 * it through [InRideViewModel]; the floating metrics overlay (#100) reads it directly, since it
 * lives in a service rather than a screen.
 */
class LiveRideFeed(
    private val rideSessionManager: RideSessionManager,
    bikeDataSource: BikeDataSource,
    profileRepository: ProfileRepository,
    activeProfileHolder: ActiveProfileHolder,
    heartRateDataSource: HeartRateDataSource? = null,
    routeHolder: RouteHolder? = null,
    sensorsOffline: Flow<Boolean?> = bikeDataSource.connectionState.offlineFor(),
    /** The rider's units (#103), from [dev.digitalducktape.openride.core.units.UnitsSettings]. */
    units: Flow<UnitSystem> = flowOf(UnitSystem.Imperial),
    /** Calendar year for birth-year max HR estimation; injectable for tests. */
    private val currentYear: () -> Int = { Year.now().value },
    /** Live HR zone transition debounce window; injectable for tests. */
    private val hrZoneDebounceMs: Long = HR_ZONE_DEBOUNCE_MS,
) {
    // profileRepository.observeProfiles() is backed by a Room @Query Flow, which (unlike the
    // rest of this view model's plain in-memory StateFlows) doesn't necessarily emit its first
    // value synchronously on collection. onStart seeds an empty list immediately so the
    // combine below still emits right away (ftp/maxHr = null until the real query result lands),
    // matching every other input to this screen's uiState combine.
    private val profileTargetsFlow: Flow<ProfileTargets> = combine(
        activeProfileHolder.activeProfileId,
        profileRepository.observeProfiles().onStart { emit(emptyList()) },
    ) { id, profiles ->
        val profile = profiles.firstOrNull { it.id == id }
        ProfileTargets(
            ftp = profile?.ftp,
            maxHeartRateBpm = profile?.effectiveMaxHeartRateBpm(currentYear()),
        )
    }

    private val coreFlow: Flow<CoreRideFlow> = combine(
        rideSessionManager.elapsedSec,
        rideSessionManager.state,
        bikeDataSource.metrics,
        rideSessionManager.liveAggregates,
        // An unknown start counts as online: the banner waits for the rule, like the top bar.
        sensorsOffline.onStart { emit(null) },
    ) { elapsedSec, sessionState, metrics, aggregates, offline ->
        CoreRideFlow(elapsedSec, sessionState, metrics, aggregates, offline == true)
    }

    // Live heart rate from Grupetto over DirCon. Tracks whether HR has been seen during the
    // current ride (resetting when idle) so a mid-ride dropout shows `--` dimmed instead of
    // hiding the tile, while a fresh HR-less ride never shows a stale Disconnected state.
    private val heartRateFlow: Flow<HeartRateSnapshot> =
        if (heartRateDataSource == null) {
            flowOf(HeartRateSnapshot(bpm = null, paired = false, state = ConnectionState.Unavailable))
        } else {
            combine(
                heartRateDataSource.bpm,
                heartRateDataSource.connectionState,
                rideSessionManager.state,
            ) { bpm, state, session -> Triple(bpm, state, session) }
                .runningFold(
                    Pair(false, HeartRateSnapshot(bpm = null, paired = false, state = ConnectionState.Unavailable)),
                ) { (seenInRide, _), (bpm, state, session) ->
                    val inRide = session != RideSessionState.Idle
                    val nextSeen = if (!inRide) {
                        false
                    } else {
                        seenInRide || state == ConnectionState.Connected
                    }
                    val effectiveState = when {
                        state == ConnectionState.Connected -> ConnectionState.Connected
                        nextSeen -> state
                        else -> ConnectionState.Unavailable
                    }
                    val effectiveBpm = if (effectiveState == ConnectionState.Connected) bpm else null
                    nextSeen to HeartRateSnapshot(
                        bpm = effectiveBpm,
                        paired = nextSeen,
                        state = effectiveState,
                    )
                }
                .drop(1)
                .map { it.second }
                .distinctUntilChanged()
        }

    private val routeFlow: Flow<Route?> = routeHolder?.activeRoute ?: flowOf(null)

    private val hrZoneFlow: Flow<HeartRateZone?> = combine(heartRateFlow, profileTargetsFlow) { hr, targets ->
        HrZoneInput(
            bpm = hr.bpm,
            connected = hr.state == ConnectionState.Connected,
            maxHeartRateBpm = targets.maxHeartRateBpm,
        )
    }.debounceHrZone(hrZoneDebounceMs)

    private val heartRateAndZoneFlow: Flow<Pair<HeartRateSnapshot, HeartRateZone?>> =
        combine(heartRateFlow, hrZoneFlow) { hr, zone -> hr to zone }

    // Heart rate + debounced HR zone + auto-pause + active route + distance + recent samples
    // folded into one flow so the outer combine stays within combine()'s 5-arg typed limit.
    private val secondaryFlow: Flow<SecondaryFlow> = combine(
        heartRateAndZoneFlow,
        combine(
            rideSessionManager.autoPaused,
            rideSessionManager.goalCompletion,
            rideSessionManager.goalAutoSaveRemainingSec,
        ) { a, g, rem -> Triple(a, g, rem) },
        routeFlow,
        rideSessionManager.distanceMiles,
        rideSessionManager.recentSamples,
    ) { (hr, hrZone), (autoPaused, goalCompletion, autoSaveRem), route, distanceMiles, recentSamples ->
        SecondaryFlow(hr, hrZone, autoPaused, goalCompletion, autoSaveRem, route, distanceMiles, recentSamples)
    }

    private val guidedFlow: Flow<GuidedRideFlow> = combine(
        rideSessionManager.goal,
        rideSessionManager.intervalOffsetSec,
        rideSessionManager.ftpTestLive,
    ) { goal, offsetSec, ftpTestLive ->
        GuidedRideFlow(goal, offsetSec, ftpTestLive)
    }

    val uiState: Flow<InRideUiState> = combine(
        coreFlow,
        guidedFlow,
        profileTargetsFlow,
        secondaryFlow,
        units,
    ) { core, guided, targets, secondary, units ->
        InRideUiState(
            elapsedSec = core.elapsedSec,
            sessionState = core.sessionState,
            metrics = core.metrics,
            aggregates = core.aggregates,
            sensorsOffline = core.sensorsOffline,
            goal = guided.goal,
            ftp = targets.ftp,
            maxHeartRateBpm = targets.maxHeartRateBpm,
            heartRateBpm = secondary.hr.bpm,
            heartRatePaired = secondary.hr.paired,
            heartRateConnectionState = secondary.hr.state,
            currentHrZone = secondary.hrZone,
            autoPaused = secondary.autoPaused,
            route = secondary.route,
            distanceMiles = secondary.distanceMiles,
            recentSamples = secondary.recentSamples,
            units = units,
            intervalOffsetSec = guided.intervalOffsetSec,
            ftpTestLive = guided.ftpTestLive,
            goalCompletion = secondary.goalCompletion,
            goalAutoSaveRemainingSec = secondary.goalAutoSaveRemainingSec,
        )
    }.map { state ->
        // Map the ride's distance onto the active route for the grade/progress overlay (T21).
        state.copy(routePosition = state.route?.positionAt(state.distanceMiles * UnitSystem.METERS_PER_MILE))
    }

    fun pause() = rideSessionManager.pause()

    fun resume() = rideSessionManager.resume()

    fun skipInterval(forward: Boolean) = rideSessionManager.skipInterval(forward)

    /** Stops the ride and persists it (see [InRideViewModel.endRide]). */
    suspend fun endRide(classFinished: Boolean = false): Ride? = rideSessionManager.stop(classFinished)

    private data class ProfileTargets(
        val ftp: Int?,
        val maxHeartRateBpm: Int?,
    )

    private data class CoreRideFlow(
        val elapsedSec: Int,
        val sessionState: RideSessionState,
        val metrics: BikeMetrics,
        val aggregates: LiveAggregates,
        val sensorsOffline: Boolean,
    )

    private data class HeartRateSnapshot(
        val bpm: Int?,
        val paired: Boolean,
        val state: ConnectionState,
    )

    private data class GuidedRideFlow(
        val goal: RideGoal,
        val intervalOffsetSec: Int,
        val ftpTestLive: FtpTestLiveState?,
    )

    private data class SecondaryFlow(
        val hr: HeartRateSnapshot,
        val hrZone: HeartRateZone?,
        val autoPaused: Boolean,
        val goalCompletion: GoalCompletion,
        val goalAutoSaveRemainingSec: Int?,
        val route: Route?,
        val distanceMiles: Double,
        val recentSamples: List<RideSample>,
    )
}
