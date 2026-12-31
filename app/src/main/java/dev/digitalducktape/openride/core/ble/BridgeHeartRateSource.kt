package dev.digitalducktape.openride.core.ble

import com.spop.poverlay.core.HeartRateSource
import dev.digitalducktape.openride.core.heartrate.ManagedHeartRateDataSource
import dev.digitalducktape.openride.core.sensor.ConnectionState
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Two-way heart-rate adapter bridging OpenRide's [dev.digitalducktape.openride.core.heartrate.HeartRateManager]
 * and `:bike-bridge`'s [com.spop.poverlay.ble.BleServer] without feedback loops:
 *
 * - **Watch -> OpenRide:** Live BPM pushed by a paired watch (e.g. Bike Studio Watch on `7A4C0002`)
 *   arrives in [onExternalHeartRate] and is exposed as a [ManagedHeartRateDataSource] fallback for
 *   `HeartRateManager`, clearing to [ConnectionState.Disconnected] / `null` after [staleAfterMs].
 * - **Chest strap -> Zwift/FTMS/HRS:** OpenRide's paired BLE chest strap BPM is mirrored via
 *   [updatePairedStrapBpm] (cleared immediately on strap disconnect). Outbound [heartRate] prefers
 *   the paired strap when connected, falling back to the watch BPM.
 */
class BridgeHeartRateSource(
    private val scope: CoroutineScope,
    private val nowNanos: () -> Long = System::nanoTime,
    private val staleAfterMs: Long = DEFAULT_STALE_AFTER_MS,
) : HeartRateSource, ManagedHeartRateDataSource {

    private val watchBpm = MutableStateFlow<Int?>(null)
    private val watchConnectionState = MutableStateFlow<ConnectionState>(ConnectionState.Unavailable)
    private val strapBpm = MutableStateFlow<Int?>(null)
    private val lastWatchSampleNanos = AtomicLong(0L)
    private val active = AtomicBoolean(false)
    private val watchdogLock = Any()
    @Volatile private var watchAddress: String? = null
    private var watchdogJob: Job? = null

    /** Inbound watch HR exposed to OpenRide's `HeartRateManager` as its fallback source. */
    override val bpm: StateFlow<Int?> = watchBpm.asStateFlow()

    override val connectionState: StateFlow<ConnectionState> = watchConnectionState.asStateFlow()

    /** Outbound HR read by `:bike-bridge`'s `BleServer` (FTMS/HRS/DirCon). Strap takes priority over watch. */
    override val heartRate: StateFlow<Int?> = combine(strapBpm, watchBpm) { strap, watch ->
        strap ?: watch
    }.stateIn(scope, SharingStarted.Eagerly, null)

    override val hasConnectedDevice: StateFlow<Boolean> = combine(strapBpm, watchConnectionState) { strap, watchState ->
        strap != null || watchState == ConnectionState.Connected
    }.stateIn(scope, SharingStarted.Eagerly, false)

    /** Mirrors OpenRide's paired BLE chest-strap BPM; pass `null` immediately when the strap disconnects. */
    fun updatePairedStrapBpm(bpm: Int?) {
        strapBpm.value = bpm?.takeIf { it in MIN_VALID_BPM..MAX_VALID_BPM }
    }

    override fun onExternalHeartRate(address: String, name: String?, bpm: Int) {
        if (bpm !in MIN_VALID_BPM..MAX_VALID_BPM) return
        watchAddress = address
        lastWatchSampleNanos.set(nowNanos())
        watchBpm.value = bpm
        watchConnectionState.value = ConnectionState.Connected
        if (active.get()) {
            ensureWatchdogLocked()
        }
    }

    override fun onExternalHeartRateDisconnected(address: String) {
        if (watchAddress == null || watchAddress == address) {
            clearWatch(disconnected = true)
        }
    }

    override fun start() {
        synchronized(watchdogLock) {
            active.set(true)
            if (lastWatchSampleNanos.get() != 0L) {
                ensureWatchdogLocked()
            }
        }
    }

    override fun stop() {
        val jobToCancel = synchronized(watchdogLock) {
            active.set(false)
            watchdogJob.also { watchdogJob = null }
        }
        jobToCancel?.cancel()
        clearWatch(disconnected = false)
    }

    private fun ensureWatchdogLocked() {
        synchronized(watchdogLock) {
            if (!active.get() || watchdogJob?.isActive == true) return
            val staleAfterNanos = staleAfterMs * NANOS_PER_MS
            watchdogJob = scope.launch {
                while (isActive && active.get()) {
                    val last = lastWatchSampleNanos.get()
                    if (last == 0L) break
                    delay(WATCHDOG_POLL_MS)
                    val currentLast = lastWatchSampleNanos.get()
                    if (currentLast == 0L) break
                    if (
                        nowNanos() - currentLast > staleAfterNanos &&
                        lastWatchSampleNanos.compareAndSet(currentLast, 0L)
                    ) {
                        clearWatch(disconnected = true)
                        break
                    }
                }
                synchronized(watchdogLock) {
                    if (watchdogJob?.isActive == false) {
                        watchdogJob = null
                    }
                }
            }
        }
    }

    private fun clearWatch(disconnected: Boolean) {
        lastWatchSampleNanos.set(0L)
        watchAddress = null
        watchBpm.value = null
        watchConnectionState.value = if (disconnected && watchConnectionState.value == ConnectionState.Connected) {
            ConnectionState.Disconnected
        } else {
            ConnectionState.Unavailable
        }
    }

    companion object {
        const val DEFAULT_STALE_AFTER_MS = 10_000L
        private const val WATCHDOG_POLL_MS = 1_000L
        private const val NANOS_PER_MS = 1_000_000L
        private const val MIN_VALID_BPM = 1
        private const val MAX_VALID_BPM = 255
    }
}
