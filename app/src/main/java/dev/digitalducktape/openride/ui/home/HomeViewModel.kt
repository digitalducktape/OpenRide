package dev.digitalducktape.openride.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.digitalducktape.openride.core.data.Profile
import dev.digitalducktape.openride.core.data.ProfileRepository
import dev.digitalducktape.openride.core.profile.ActiveProfileHolder
import dev.digitalducktape.openride.core.ride.RideEntryResult
import dev.digitalducktape.openride.core.ride.RideSessionState
import dev.digitalducktape.openride.core.ride.RideGoal
import dev.digitalducktape.openride.core.ride.RideSessionManager
import dev.digitalducktape.openride.core.telemetry.RideEntry
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

/**
 * Home screen (PRD P0-7): greeting for the active profile plus "Quick Start" and the
 * pre-ride goal picker (PRD P1-3).
 */
class HomeViewModel(
    private val activeProfileHolder: ActiveProfileHolder,
    profileRepository: ProfileRepository,
    private val rideSessionManager: RideSessionManager,
    private val routeLoaded: () -> Boolean,
) : ViewModel() {
    /** `null` while no profile is active, or if the active id doesn't (yet) match a loaded row. */
    val activeProfile: Flow<Profile?> =
        combine(activeProfileHolder.activeProfileId, profileRepository.observeProfiles()) { id, profiles ->
            profiles.firstOrNull { it.id == id }
        }

    /** The pre-ride goal (PRD P1-3), settable here before starting a ride. */
    val goal: StateFlow<RideGoal> = rideSessionManager.goal

    /**
     * The whole screen's state in one value. `WhileSubscribed(5_000)` stops the upstream work
     * while Home is off-screen (or the games activity is in front) but survives a rotation-length
     * gap without restarting.
     */
    val uiState: StateFlow<HomeUiState> = combine(activeProfile, goal, rideSessionManager.state, rideSessionManager.activeSession) { profile, goal, state, session ->
        HomeUiState(profile = profile, goal = goal, sessionState = state, activeSession = session)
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

    /** Requests Just Ride for the selected rider, or reports the current session. */
    fun startQuickRide(): RideEntryResult {
        val profileId = activeProfileHolder.activeProfileId.value ?: return RideEntryResult.Rejected
        return rideSessionManager.requestRide(profileId, entry = RideEntry.HOME_QUICK_START, route = routeLoaded())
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
