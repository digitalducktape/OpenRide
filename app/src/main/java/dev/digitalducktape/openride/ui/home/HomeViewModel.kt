package dev.digitalducktape.openride.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.digitalducktape.openride.core.data.Profile
import dev.digitalducktape.openride.core.data.ProfileRepository
import dev.digitalducktape.openride.core.data.RideRepository
import dev.digitalducktape.openride.core.profile.ActiveProfileHolder
import dev.digitalducktape.openride.core.ride.GuidedAudioPrefs
import dev.digitalducktape.openride.core.ride.InMemoryIntervalSettings
import dev.digitalducktape.openride.core.ride.IntervalSettings
import dev.digitalducktape.openride.core.ride.IntervalWorkout
import dev.digitalducktape.openride.core.ride.RideEntryResult
import dev.digitalducktape.openride.core.ride.RideSessionState
import dev.digitalducktape.openride.core.ride.RideGoal
import dev.digitalducktape.openride.core.ride.RideSessionManager
import dev.digitalducktape.openride.core.telemetry.RideEntry
import dev.digitalducktape.openride.core.units.UnitSystem
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn

/**
 * Home screen (PRD P0-7): "Quick Start" with the pre-ride goal (PRD P1-3), the active rider's
 * week so far, and their last class to take again.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModel(
    private val activeProfileHolder: ActiveProfileHolder,
    profileRepository: ProfileRepository,
    private val rideSessionManager: RideSessionManager,
    rideRepository: RideRepository,
    private val routeLoaded: () -> Boolean,
    private val units: StateFlow<UnitSystem> = MutableStateFlow(UnitSystem.Imperial),
    private val intervalSettings: IntervalSettings = InMemoryIntervalSettings(),
    private val nowEpochMs: () -> Long = System::currentTimeMillis,
) : ViewModel() {
    /** `null` while no profile is active, or if the active id doesn't (yet) match a loaded row. */
    val activeProfile: Flow<Profile?> =
        combine(activeProfileHolder.activeProfileId, profileRepository.observeProfiles()) { id, profiles ->
            profiles.firstOrNull { it.id == id }
        }

    /** The pre-ride goal (PRD P1-3), settable here before starting a ride. */
    val goal: StateFlow<RideGoal> = rideSessionManager.goal

    /** Worked out again each time Home comes back on screen, so a new week starts without a new ride. */
    private val rides: Flow<HomeRides?> = activeProfileHolder.activeProfileId.flatMapLatest { profileId ->
        if (profileId == null) flowOf(null)
        else combine(rideRepository.observeHistory(profileId), units) { history, unitSystem ->
            HomeRides.from(history, nowEpochMs(), units = unitSystem)
        }
    }

    /**
     * The whole screen's state in one value. `WhileSubscribed(5_000)` stops the upstream work
     * while Home is off-screen (or the games activity is in front) but survives a rotation-length
     * gap without restarting.
     */
    val uiState: StateFlow<HomeUiState> = combine(
        activeProfile, goal, rideSessionManager.state, rideSessionManager.activeSession, rides,
    ) { profile, goal, state, session, rides ->
        HomeUiState(profile = profile, goal = goal, sessionState = state, activeSession = session, rides = rides)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = HomeUiState(
            goal = goal.value,
            sessionState = rideSessionManager.state.value,
            activeSession = rideSessionManager.activeSession.value,
        ),
    )

    fun setGoal(goal: RideGoal) = rideSessionManager.setGoal(goal)

    /** The interval workout to open the setup dialog with: the last one used. */
    val lastIntervals: IntervalWorkout get() = intervalSettings.workout

    /** Guided-workout audio cue preference (sound / muted). */
    val audioPrefs: StateFlow<GuidedAudioPrefs> get() = intervalSettings.audioPrefs

    fun setAudioMuted(muted: Boolean) = intervalSettings.setMuted(muted)

    /** Makes [workout] the next ride's goal and remembers it. */
    fun useIntervals(workout: IntervalWorkout) {
        intervalSettings.workout = workout
        setGoal(RideGoal.Intervals(workout))
    }

    /** Requests Just Ride for the selected rider, or reports the current session. */
    fun startQuickRide(entry: RideEntry = RideEntry.HOME_QUICK_START): RideEntryResult {
        val profileId = activeProfileHolder.activeProfileId.value ?: return RideEntryResult.Rejected
        return rideSessionManager.requestRide(profileId, entry = entry, route = routeLoaded())
    }

    /** Just Ride once more from History, with the [goal] it had last time. */
    fun rideAgain(goal: RideGoal): RideEntryResult {
        setGoal(goal)
        return startQuickRide(RideEntry.HISTORY_RIDE_AGAIN)
    }

    fun returnOrStartRide(): RideEntryResult {
        val session = rideSessionManager.activeSession.value
        val profileId = activeProfileHolder.activeProfileId.value
        return when (val state = rideSessionManager.state.value) {
            is RideSessionState.Finished -> RideEntryResult.Finished(state.ride.id)
            RideSessionState.Active, RideSessionState.Paused ->
                if (session != null && !session.isGameRide && session.profileId == profileId) {
                    RideEntryResult.Existing(session)
                } else startQuickRide()
            else -> startQuickRide()
        }
    }
}
