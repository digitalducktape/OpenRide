package dev.digitalducktape.openride.core.ride

/** Lifecycle transitions published to the embedded BLE bike bridge (`7A4C0003`). */
enum class RideLifecycleSignal(val wireValue: String) {
    ACTIVE("ACTIVE"),
    PAUSED("PAUSED"),
    FINISHED("FINISHED"),
    DISCARDED("DISCARDED"),
}

/**
 * Fire-and-forget sink invoked by [RideSessionManager] on explicit ride start, manual pause,
 * resume, finish/save, and discard. Never throws back into ride session logic.
 */
fun interface RideLifecycleSink {
    fun onLifecycle(signal: RideLifecycleSignal, rideId: Int)
}
