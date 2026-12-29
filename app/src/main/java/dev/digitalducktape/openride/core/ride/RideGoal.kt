package dev.digitalducktape.openride.core.ride

import dev.digitalducktape.openride.core.data.Ride

/**
 * A rider's optional pre-ride target (PRD P1-3: "time or cadence/power target"). Set before
 * [RideSessionManager.start] via [RideSessionManager.setGoal]; progress toward it is derived
 * by the UI layer from live ride state, not stored on the goal itself.
 */
sealed interface RideGoal {
    /** No goal set — the default. */
    data object None : RideGoal

    /** Elapsed-time target, in seconds. */
    data class Duration(val targetSec: Int) : RideGoal

    /** Total mechanical output target, in kilojoules (matches [dev.digitalducktape.openride.core.data.Ride.outputKj]). */
    data class Output(val targetKj: Double) : RideGoal

    /** A structured interval workout, followed along the ride's clock. */
    data class Intervals(val workout: IntervalWorkout) : RideGoal
}

/** The times that stand for a class length, so that a Just Ride of one of them and a class can be compared. */
val CLASS_GOAL_MINUTES = listOf(20, 30, 45, 60)

/** The class length this time stands for; `null` for a time of the rider's own, which is only compared with itself. */
val RideGoal.Duration.classLengthSec: Int? get() = targetSec.takeIf { it % 60 == 0 && it / 60 in CLASS_GOAL_MINUTES }

/** What a ride can be raced on again: its class, or for a Just Ride the time it was set to. */
val Ride.course: Any? get() = videoId ?: goalSec?.takeIf { gamePlan == null }

/** The goal this ride was ridden with. */
val Ride.goal: RideGoal
    get() = goalSec?.let(RideGoal::Duration) ?: goalKj?.let(RideGoal::Output) ?: RideGoal.None
