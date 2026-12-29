package dev.digitalducktape.openride.ui.home

import dev.digitalducktape.openride.core.data.Profile
import dev.digitalducktape.openride.core.ride.ActiveSessionInfo
import dev.digitalducktape.openride.core.ride.CLASS_GOAL_MINUTES
import dev.digitalducktape.openride.core.ride.RideSessionState
import dev.digitalducktape.openride.core.ride.RideGoal
import dev.digitalducktape.openride.ui.ride.IntervalLabels

/**
 * Everything the Home tab renders, as one value (docs/MAIN_UI_REFRESH.md §2: one UiState per
 * screen). The update banner is not here: it is app-wide state that `MainScaffold` passes in.
 *
 * @param profile the active rider, or `null` while none is selected or its row hasn't loaded.
 * @param goal the pre-ride goal (PRD P1-3).
 * @param rides what the rider's history gives Home, or `null` until it has loaded.
 */
data class HomeUiState(
    val profile: Profile? = null,
    val goal: RideGoal = RideGoal.None,
    val sessionState: RideSessionState = RideSessionState.Idle,
    val activeSession: ActiveSessionInfo? = null,
    val rides: HomeRides? = null,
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

    val justRideTitle: String get() = when (sessionState) {
        RideSessionState.Active, RideSessionState.Paused -> "Ride in progress"
        is RideSessionState.Finished -> "Your ride is saved"
        RideSessionState.Idle -> "Set a time, or just go"
    }

    /** The greeting's name; "Rider" until a profile is loaded. */
    val riderName: String get() = profile?.name ?: "Rider"

    /** Whether the goal is a guided workout (intervals or FTP test), carried by the Intervals chip. */
    val hasGuidedGoal: Boolean get() = goal is RideGoal.Intervals || goal is RideGoal.FtpTest

    /** Whether the goal is one the time buttons don't offer, so the Other button carries it. */
    val hasOtherGoal: Boolean
        get() = goal != RideGoal.None && !hasGuidedGoal && GOAL_MINUTES.none { goal == minutesGoal(it) }

    /** The last goal button: "Other", or the goal it set ("25 min", "300 kJ"). */
    val otherGoalLabel: String get() = when {
        !hasOtherGoal -> "Other"
        goal is RideGoal.Output -> "%.0f kJ".format(goal.targetKj)
        goal is RideGoal.Duration -> "${goal.targetSec / 60} min"
        else -> "Other"
    }

    /** The intervals button: its name, or the workout it set ("4 × 4 min", "FTP test"). */
    val intervalsLabel: String get() = when (goal) {
        is RideGoal.Intervals -> IntervalLabels.short(goal.workout)
        is RideGoal.FtpTest -> goal.workout.chipLabel
        else -> "Intervals"
    }

    companion object {
        /** The time goals that are one tap away. */
        val GOAL_MINUTES = CLASS_GOAL_MINUTES

        fun minutesGoal(minutes: Int): RideGoal = RideGoal.Duration(minutes * 60)
    }
}
