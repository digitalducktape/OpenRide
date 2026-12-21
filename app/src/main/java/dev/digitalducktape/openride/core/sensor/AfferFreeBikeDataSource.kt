package dev.digitalducktape.openride.core.sensor

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.IBinder
import android.os.RemoteException
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.afferfree.client.IAfferFree
import org.afferfree.client.IMetricsListener
import kotlin.math.roundToInt

/**
 * [BoundBikeDataSource] for an **AfferFree** `IAfferFree` provider (`org.afferfree.client.EQUIPMENT`,
 * v0.3.0+), served either by the standalone AfferFree app (`org.afferfree`) or by an app that
 * embeds AfferFree's provider service (such as Grupetto `com.spop.poverlay` / `.beta`).
 *
 * AfferFree reads Peloton Bike (built-in serial via SensorData or FTDI USB) and Bike+ (Titan USB)
 * hardware directly and shares live metrics over Binder via [IAfferFree]. Adding it as a candidate
 * path in [AffernetBikeDataSource] lets OpenRide keep streaming live metrics on firmware where
 * `com.onepeloton.affernetservice` rejects third-party callers with `SecurityException`, and lets
 * OpenRide share the single hardware owner alongside Grupetto without fighting over the USB port.
 *
 * ## Protocol (AfferFree 0.3.0 `IAfferFree`)
 *
 * - **Bind**: `Intent("org.afferfree.client.EQUIPMENT").setPackage(pkg)` tried in priority order
 *   across [CANDIDATE_PACKAGES] (`org.afferfree` → `com.spop.poverlay` → `com.spop.poverlay.beta`).
 * - **Permission**: normal permission `org.afferfree.permission.BIKE` (declared in the manifest).
 * - **Model**: callback / push via [IAfferFree.subscribe] with an [IMetricsListener], plus an
 *   initial snapshot read via [IAfferFree.getLatest] if a fresh bike reading is already available.
 * - **Sample fields** (`Bundle`): `machine` (`"bike"` / `"bike_plus"` / `"tread"`), `source`
 *   (`"usb"` / `"sensor_data"`), `receivedElapsedRealtimeMs` (`Long`), `rpm` (`Int`),
 *   `resistance` (`Int`, 0..100), `watts` (`Double`). Speed is derived via
 *   [pelotonSpeedMphFromPower] for parity with the affernet paths.
 *
 * ## Honesty contract
 *
 * Matches [PelotonBikeDataSource] and [PelotonBikeInterfaceDataSource]: [ConnectionState.Connected]
 * is reported only once a fresh bike sample is decoded (non-bike machines such as Tread and stale
 * snapshots are ignored). On devices without any AfferFree provider installed, [start] degrades
 * cleanly to [ConnectionState.Unavailable] and never throws.
 */
class AfferFreeBikeDataSource(
    private val context: Context,
    private val candidatePackages: List<String> = CANDIDATE_PACKAGES,
    private val elapsedRealtimeMs: () -> Long = SystemClock::elapsedRealtime,
) : BoundBikeDataSource {

    private val _metrics = MutableStateFlow(BikeMetrics.ZERO)
    override val metrics: StateFlow<BikeMetrics> = _metrics.asStateFlow()

    private val _connectionState = MutableStateFlow<ConnectionState>(ConnectionState.Unavailable)
    override val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()

    private var service: IAfferFree? = null
    private var candidateIndex: Int = 0

    /** Package currently bound (or being bound), if any. */
    @Volatile
    var boundPackage: String? = null
        private set

    /** True once the service is bound and the [IAfferFree] proxy is available. */
    val isServiceBound: Boolean get() = service != null

    @Volatile
    override var framesReceived: Long = 0L
        private set

    @Volatile
    private var started = false

    private val rebinder = ServiceRebinder { rebind() }

    private val failure = BindFailure(TAG)

    override val bindFailure: String? get() = failure.reason

    private val listener = object : IMetricsListener.Stub() {
        override fun onMetrics(sample: Bundle?) {
            handleSample(sample)
        }

        override fun onDisconnected() {
            Log.w(TAG, "AfferFree reported sensor disconnect")
            _connectionState.value = ConnectionState.Disconnected
        }
    }

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            Log.i(TAG, "AfferFree service connected: $name")
            val iface = IAfferFree.Stub.asInterface(binder)
            if (iface == null) {
                failure.record("service connected with a null binder")
                _connectionState.value = ConnectionState.Unavailable
                return
            }
            service = iface
            try {
                iface.subscribe(listener)
                rebinder.reset()
                failure.clear()
                runCatching { iface.latest }.getOrNull()?.let { handleSample(it) }
                // Stay Unavailable until a fresh bike sample arrives.
            } catch (e: RemoteException) {
                failure.record("subscribe failed: $e", e)
                _connectionState.value = ConnectionState.Unavailable
            } catch (e: SecurityException) {
                failure.record("subscribe denied: $e", e)
                _connectionState.value = ConnectionState.Unavailable
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            Log.w(TAG, "AfferFree service disconnected: $name")
            service = null
            _connectionState.value = ConnectionState.Disconnected
        }

        override fun onBindingDied(name: ComponentName?) {
            service = null
            boundPackage = null
            _connectionState.value = ConnectionState.Unavailable
            unbindQuietly()
            if (started && bindNextCandidate()) return
            failure.record("binding died")
            scheduleRebind()
        }

        override fun onNullBinding(name: ComponentName?) {
            service = null
            boundPackage = null
            _connectionState.value = ConnectionState.Unavailable
            unbindQuietly()
            if (started && bindNextCandidate()) return
            failure.record("service returned a null binding")
            scheduleRebind()
        }
    }

    override fun start() {
        started = true
        candidateIndex = 0
        boundPackage = null
        failure.pending()
        bindNextCandidate()
    }

    private fun bindNextCandidate(): Boolean {
        var lastError: String? = null
        while (candidateIndex < candidatePackages.size) {
            val pkg = candidatePackages[candidateIndex++]
            val intent = Intent(SERVICE_ACTION).apply { setPackage(pkg) }
            try {
                val bound = context.bindService(intent, serviceConnection, Context.BIND_AUTO_CREATE)
                if (bound) {
                    boundPackage = pkg
                    Log.d(TAG, "binding $SERVICE_ACTION in $pkg")
                    return true
                }
                unbindQuietly()
            } catch (e: SecurityException) {
                lastError = "bind denied ($pkg): $e"
                Log.w(TAG, lastError, e)
            } catch (e: Exception) {
                lastError = "bind failed ($pkg): $e"
                Log.w(TAG, lastError, e)
            }
        }
        boundPackage = null
        failure.record(
            lastError ?: "bindService refused (no AfferFree provider installed: ${candidatePackages.joinToString()})",
        )
        _connectionState.value = ConnectionState.Unavailable
        return false
    }

    private fun scheduleRebind() {
        unbindQuietly()
        if (!started) return
        val delayMs = rebinder.schedule()
        Log.d(TAG, "rebinding $SERVICE_ACTION in ${delayMs}ms")
    }

    private fun rebind() {
        if (!started) return
        candidateIndex = 0
        if (!bindNextCandidate()) scheduleRebind()
    }

    private fun unbindQuietly() {
        try {
            context.unbindService(serviceConnection)
        } catch (_: IllegalArgumentException) {
            // Not currently bound — already released, or never bound.
        }
    }

    override fun stop() {
        started = false
        rebinder.cancel()
        runCatching { service?.unsubscribe(listener) }
        unbindQuietly()
        service = null
        boundPackage = null
        candidateIndex = 0
        _connectionState.value = ConnectionState.Unavailable
    }

    private fun handleSample(sample: Bundle?) {
        val decoded = decodeAfferFreeSample(sample, elapsedRealtimeMs()) ?: return
        framesReceived++
        _metrics.value = decoded
        if (_connectionState.value != ConnectionState.Connected) {
            _connectionState.value = ConnectionState.Connected
        }
    }

    internal companion object {
        const val TAG = "AfferFreeBikeSource"
        const val SERVICE_PACKAGE = "org.afferfree"
        const val SERVICE_ACTION = "org.afferfree.client.EQUIPMENT"

        /**
         * Packages checked in priority order for `org.afferfree.client.EQUIPMENT`:
         * standalone AfferFree first, then Grupetto release and beta (which embed AfferFree's
         * provider service and yield automatically when standalone `org.afferfree` is running).
         */
        val CANDIDATE_PACKAGES: List<String> = listOf(
            SERVICE_PACKAGE,
            "com.spop.poverlay",
            "com.spop.poverlay.beta",
        )

        const val KEY_MACHINE = "machine"
        const val KEY_SOURCE = "source"
        const val KEY_RECEIVED_MS = "receivedElapsedRealtimeMs"
        const val KEY_RPM = "rpm"
        const val KEY_WATTS = "watts"
        const val KEY_RESISTANCE = "resistance"

        const val MACHINE_BIKE = "bike"
        const val MACHINE_BIKE_PLUS = "bike_plus"
        const val SOURCE_SENSOR_DATA = "sensor_data"

        /** Matches AfferFree.MAX_AGE_MS / AfferFree.SENSOR_DATA_MAX_AGE_MS (v0.3.0). */
        const val USB_MAX_AGE_MS = 500L
        const val SENSOR_DATA_MAX_AGE_MS = 1_000L

        /**
         * Decodes a fresh bike sample from an AfferFree `Bundle`, or returns `null` if the bundle
         * is null, stale, for a non-bike machine (e.g. Tread), or lacks bike fields.
         */
        internal fun decodeAfferFreeSample(sample: Bundle?, nowElapsedRealtimeMs: Long): BikeMetrics? {
            if (sample == null || !sample.containsKey(KEY_RECEIVED_MS)) return null

            val ageMs = nowElapsedRealtimeMs - sample.getLong(KEY_RECEIVED_MS)
            val maxAgeMs = if (sample.getString(KEY_SOURCE) == SOURCE_SENSOR_DATA) {
                SENSOR_DATA_MAX_AGE_MS
            } else {
                USB_MAX_AGE_MS
            }
            if (ageMs < 0L || ageMs > maxAgeMs) return null

            val machine = sample.getString(KEY_MACHINE)
            if (machine != MACHINE_BIKE && machine != MACHINE_BIKE_PLUS) return null

            if (!sample.containsKey(KEY_RPM) &&
                !sample.containsKey(KEY_WATTS) &&
                !sample.containsKey(KEY_RESISTANCE)
            ) {
                return null
            }

            val rpm = sample.getInt(KEY_RPM, 0).coerceAtLeast(0)
            val resistance = sample.getInt(KEY_RESISTANCE, 0).coerceIn(0, 100)
            val wattsDouble = sample.getDouble(KEY_WATTS, 0.0).coerceAtLeast(0.0)
            val watts = wattsDouble.roundToInt()

            return BikeMetrics(
                cadenceRpm = rpm,
                resistancePercent = resistance,
                powerWatts = watts,
                speedMph = pelotonSpeedMphFromPower(wattsDouble),
            )
        }
    }
}
