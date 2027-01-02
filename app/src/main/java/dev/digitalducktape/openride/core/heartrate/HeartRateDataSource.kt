package dev.digitalducktape.openride.core.heartrate

import dev.digitalducktape.openride.core.sensor.ConnectionState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Live heart-rate feed (supplied via Grupetto over local DirCon on real builds, or
 * [NoOpHeartRateDataSource] in mock/test builds). Mirrors
 * [dev.digitalducktape.openride.core.sensor.BikeDataSource]'s narrow interface shape.
 */
interface HeartRateDataSource {
    /** Latest heart rate in bpm, or `null` when no live reading is available. */
    val bpm: StateFlow<Int?>

    /** Whether a live heart-rate feed is currently connected. */
    val connectionState: StateFlow<ConnectionState>
}

/** Silent [HeartRateDataSource] for mock/test builds that do not open local DirCon sockets. */
object NoOpHeartRateDataSource : HeartRateDataSource {
    override val bpm: StateFlow<Int?> = MutableStateFlow<Int?>(null).asStateFlow()
    override val connectionState: StateFlow<ConnectionState> =
        MutableStateFlow<ConnectionState>(ConnectionState.Unavailable).asStateFlow()
}
