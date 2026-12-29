package dev.digitalducktape.openride.core.ride

/** Identity of the workout owned by the session manager until it is reset or discarded. */
data class ActiveSessionInfo(
    val profileId: Long,
    val videoId: String?,
    val isGameRide: Boolean,
)

sealed interface RideEntryResult {
    data class Started(val session: ActiveSessionInfo) : RideEntryResult
    data class Existing(val session: ActiveSessionInfo) : RideEntryResult
    data class Conflict(val current: ActiveSessionInfo) : RideEntryResult
    data class Finished(val rideId: Long) : RideEntryResult
    /** The request already opened what was asked for (the Games hub, which starts its own ride). */
    data object Opened : RideEntryResult
    data object Rejected : RideEntryResult
}
