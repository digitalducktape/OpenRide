package dev.digitalducktape.openride.ui.home

import dev.digitalducktape.openride.core.data.Profile
import dev.digitalducktape.openride.core.ride.ActiveSessionInfo
import dev.digitalducktape.openride.core.ride.RideSessionState
import dev.digitalducktape.openride.core.ride.RideGoal

/**
 * Everything the Home tab renders, as one value (docs/MAIN_UI_REFRESH.md §2: one UiState per
 * screen). The update banner is not here: it is app-wide state that `MainScaffold` passes in.
 *
 * @param profile the active rider, or `null` while none is selected or its row hasn't loaded.
 * @param goal the pre-ride goal (PRD P1-3).
 */
data class HomeUiState(
    val profile: Profile? = null,
    val goal: RideGoal = RideGoal.None,
    val sessionState: RideSessionState = RideSessionState.Idle,
    val activeSession: ActiveSessionInfo? = null,
) {
    val goalEditingEnabled: Boolean get() = sessionState == RideSessionState.Idle

    val classInProgress: Boolean get() =
        activeSession?.videoId != null &&
            (sessionState == RideSessionState.Active || sessionState == RideSessionState.Paused)

    val rideActionLabel: String get() = when (sessionState) {
        RideSessionState.Active, RideSessionState.Paused -> {
            // A game keeps its own pause; any other ride resumes as the rider goes back to it.
            val resumes = sessionState == RideSessionState.Paused && activeSession?.isGameRide != true
            (if (resumes) "Resume " else "Return to ") + if (classInProgress) "class" else "ride"
        }
        is RideSessionState.Finished -> "View ride summary"
        RideSessionState.Idle -> "Start ride"
    }

    /** The greeting's name; "Rider" until a profile is loaded. */
    val riderName: String get() = profile?.name ?: "Rider"

    /** "No goal set", "Goal: 30 min", "Goal: 300 kJ". */
    val goalLabel: String get() = goalSummaryLabel(goal)

    /** The goal button's text. */
    val goalActionLabel: String get() = if (goal == RideGoal.None) "Set goal" else "Change goal"
}
