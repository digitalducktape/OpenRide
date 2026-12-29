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
 * - **Permissions**: normal permissions declared in the manifest (`org.afferfree.permission.BIKE`
 *   for standalone AfferFree; `com.spop.poverlay.permission.AFFERFREE` and
 *   `com.spop.poverlay.beta.permission.AFFERFREE` for Grupetto's embedded provider). Because
 *   Android grants custom normal permissions only at install time, installing a provider after
 *   OpenRide causes `bindService` to throw `SecurityException` until the OpenRide APK is installed
 *   again over the existing app.
 * - **Model**: callback / push via [IAfferFree.subscribe] with an [IMetricsListener], plus an
 *   initial snapshot read via [IAfferFree.getLatest] if a fresh bike reading is already available.
 * - **Sample fields** (`Bundle`): `machine` (`"bike"` / `"bike_plus"` / `"flatiron"` / `"tread"`), `source`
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

    private val stateLock = Any()

    @Volatile
    private var service: IAfferFree? = null
    private var candidateIndex: Int = 0
    private var activeConnectionGen: Long = 0L
    private var activeConnection: ServiceConnection? = null

    /** Outcomes collected across the current candidate pass (sync + async callbacks). */
    private val deniedCandidates = mutableListOf<Pair<String, SecurityException>>()
    private val nullBindingPackages = mutableListOf<String>()
    private val diedPackages = mutableListOf<String>()
    private var lastOtherError: String? = null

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
    override val accessDenied: Boolean get() = failure.denied

    private val listener = object : IMetricsListener.Stub() {
        override fun onMetrics(sample: Bundle?) {
            handleSample(sample)
        }

        override fun onDisconnected() {
            Log.w(TAG, "AfferFree reported sensor disconnect")
            _connectionState.value = ConnectionState.Disconnected
        }
    }

    private fun newConnection(generation: Long, pkg: String): ServiceConnection =
        object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                if (!isCurrentAttempt(generation)) return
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
                    if (!isCurrentAttempt(generation)) {
                        runCatching { iface.unsubscribe(listener) }
                        if (service === iface) service = null
                        unbindQuietly(this)
                        return
                    }
                    rebinder.reset()
                    failure.clear()
                    synchronized(stateLock) { resetPassOutcomesLocked() }
                    runCatching { iface.latest }.getOrNull()?.let { handleSample(it) }
                    // Stay Unavailable until a fresh bike sample arrives.
                } catch (e: RemoteException) {
                    if (!isCurrentAttempt(generation)) return
                    failure.record("subscribe failed ($pkg): $e", e)
                    _connectionState.value = ConnectionState.Unavailable
                } catch (e: SecurityException) {
                    if (!isCurrentAttempt(generation)) return
                    val permNote = CANDIDATE_PERMISSIONS[pkg]?.let { " (requires $it)" }.orEmpty()
                    failure.record(
                        "subscribe denied ($pkg$permNote): $e; $REINSTALL_HINT",
                        e,
                    )
                    _connectionState.value = ConnectionState.Unavailable
                }
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                if (!isCurrentAttempt(generation)) return
                Log.w(TAG, "AfferFree service disconnected: $name")
                service = null
                _connectionState.value = ConnectionState.Disconnected
            }

            override fun onBindingDied(name: ComponentName?) {
                val stillStarted = synchronized(stateLock) {
                    if (generation != activeConnectionGen) return
                    activeConnection = null
                    diedPackages += pkg
                    started
                }
                service = null
                boundPackage = null
                _connectionState.value = ConnectionState.Unavailable
                unbindQuietly(this)
                if (stillStarted && bindNextCandidate()) return
                scheduleRebind()
            }

            override fun onNullBinding(name: ComponentName?) {
                val stillStarted = synchronized(stateLock) {
                    if (generation != activeConnectionGen) return
                    activeConnection = null
                    nullBindingPackages += pkg
                    started
                }
                service = null
                boundPackage = null
                _connectionState.value = ConnectionState.Unavailable
                unbindQuietly(this)
                if (stillStarted && bindNextCandidate()) return
                scheduleRebind()
            }
        }

    private fun isCurrentAttempt(generation: Long): Boolean = synchronized(stateLock) {
        started && generation == activeConnectionGen
    }

    private fun resetPassOutcomesLocked() {
        deniedCandidates.clear()
        nullBindingPackages.clear()
        diedPackages.clear()
        lastOtherError = null
    }

    override fun start() {
        val oldConn: ServiceConnection?
        synchronized(stateLock) {
            started = true
            candidateIndex = 0
            activeConnectionGen++
            oldConn = activeConnection
            activeConnection = null
            resetPassOutcomesLocked()
        }
        oldConn?.let(::unbindQuietly)
        service = null
        boundPackage = null
        failure.pending()
        bindNextCandidate()
    }

    private fun bindNextCandidate(): Boolean {
        while (true) {
            val next = synchronized(stateLock) {
                if (!started || candidateIndex >= candidatePackages.size) {
                    null
                } else {
                    val pkg = candidatePackages[candidateIndex++]
                    val gen = ++activeConnectionGen
                    pkg to gen
                }
            } ?: break

            val (pkg, gen) = next
            val conn = newConnection(gen, pkg)
            val intent = Intent(SERVICE_ACTION).apply { setPackage(pkg) }
            try {
                val bound = context.bindService(intent, conn, Context.BIND_AUTO_CREATE)
                if (bound) {
                    val keep = synchronized(stateLock) {
                        if (started && activeConnectionGen == gen) {
                            activeConnection = conn
                            true
                        } else {
                            false
                        }
                    }
                    if (!keep) {
                        unbindQuietly(conn)
                        return false
                    }
                    boundPackage = pkg
                    Log.d(TAG, "binding $SERVICE_ACTION in $pkg")
                    return true
                }
                unbindQuietly(conn)
            } catch (e: SecurityException) {
                unbindQuietly(conn)
                val permNote = CANDIDATE_PERMISSIONS[pkg]?.let { " (requires $it)" }.orEmpty()
                Log.i(TAG, "bind denied for $pkg$permNote: $e; trying remaining candidates")
                synchronized(stateLock) { deniedCandidates += (pkg to e) }
            } catch (e: Exception) {
                unbindQuietly(conn)
                val err = "bind failed ($pkg): $e"
                Log.w(TAG, err, e)
                synchronized(stateLock) { lastOtherError = err }
            }
        }
        boundPackage = null
        if (!started) return false
        recordPassFailure()
        _connectionState.value = ConnectionState.Unavailable
        return false
    }

    private fun recordPassFailure() {
        val denied: List<Pair<String, SecurityException>>
        val nullPkgs: List<String>
        val diedPkgs: List<String>
        val otherError: String?
        synchronized(stateLock) {
            if (!started) return
            denied = deniedCandidates.toList()
            nullPkgs = nullBindingPackages.toList()
            diedPkgs = diedPackages.toList()
            otherError = lastOtherError
        }
        when {
            denied.isNotEmpty() -> {
                val details = denied.joinToString(", ") { (pkg, _) ->
                    val perm = CANDIDATE_PERMISSIONS[pkg]
                    if (perm != null) "$pkg requires $perm" else pkg
                }
                val nullNote = if (nullPkgs.isNotEmpty()) {
                    "; ${nullPkgs.joinToString()} returned null binding"
                } else {
                    ""
                }
                val lastEx = denied.last().second
                failure.record("bind denied ($details)$nullNote: $lastEx; $REINSTALL_HINT", lastEx)
            }
            otherError != null -> failure.record(otherError)
            diedPkgs.isNotEmpty() -> failure.record("binding died (${diedPkgs.joinToString()})")
            nullPkgs.isNotEmpty() -> failure.record("service returned a null binding (${nullPkgs.joinToString()})")
            else -> failure.record(
                "bindService refused (no AfferFree provider installed: ${candidatePackages.joinToString()})",
            )
        }
    }

    private fun scheduleRebind() {
        val conn = synchronized(stateLock) {
            activeConnectionGen++
            activeConnection.also { activeConnection = null }
        }
        conn?.let(::unbindQuietly)
        if (!started) return
        val delayMs = rebinder.schedule()
        Log.d(TAG, "rebinding $SERVICE_ACTION in ${delayMs}ms")
    }

    private fun rebind() {
        if (!started) return
        synchronized(stateLock) {
            candidateIndex = 0
            resetPassOutcomesLocked()
        }
        if (!bindNextCandidate()) scheduleRebind()
    }

    private fun unbindQuietly(conn: ServiceConnection) {
        try {
            context.unbindService(conn)
        } catch (_: IllegalArgumentException) {
            // Not currently bound — already released, or never bound.
        }
    }

    override fun stop() {
        val conn: ServiceConnection?
        synchronized(stateLock) {
            started = false
            candidateIndex = 0
            activeConnectionGen++
            conn = activeConnection
            activeConnection = null
            resetPassOutcomesLocked()
        }
        rebinder.cancel()
        val currentService = service
        service = null
        runCatching { currentService?.unsubscribe(listener) }
        conn?.let(::unbindQuietly)
        boundPackage = null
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
        const val GRUPETTO_PACKAGE = "com.spop.poverlay"
        const val GRUPETTO_BETA_PACKAGE = "com.spop.poverlay.beta"

        const val PERMISSION_AFFERFREE = "org.afferfree.permission.BIKE"
        const val PERMISSION_GRUPETTO = "com.spop.poverlay.permission.AFFERFREE"
        const val PERMISSION_GRUPETTO_BETA = "com.spop.poverlay.beta.permission.AFFERFREE"

        const val REINSTALL_HINT =
            "Android only grants custom permissions at install time; install the OpenRide APK " +
                "again over the existing app after installing AfferFree or Grupetto"

        /**
         * Packages checked in priority order for `org.afferfree.client.EQUIPMENT`:
         * standalone AfferFree first, then Grupetto release and beta (which embed AfferFree's
         * provider service and yield automatically when standalone `org.afferfree` is running).
         */
        val CANDIDATE_PACKAGES: List<String> = listOf(
            SERVICE_PACKAGE,
            GRUPETTO_PACKAGE,
            GRUPETTO_BETA_PACKAGE,
        )

        /** Normal permission protecting each candidate provider's `EQUIPMENT` service. */
        val CANDIDATE_PERMISSIONS: Map<String, String> = mapOf(
            SERVICE_PACKAGE to PERMISSION_AFFERFREE,
            GRUPETTO_PACKAGE to PERMISSION_GRUPETTO,
            GRUPETTO_BETA_PACKAGE to PERMISSION_GRUPETTO_BETA,
        )

        const val KEY_MACHINE = "machine"
        const val KEY_SOURCE = "source"
        const val KEY_RECEIVED_MS = "receivedElapsedRealtimeMs"
        const val KEY_RPM = "rpm"
        const val KEY_WATTS = "watts"
        const val KEY_RESISTANCE = "resistance"

        const val MACHINE_BIKE = "bike"
        const val MACHINE_BIKE_PLUS = "bike_plus"
        /** A Bike+ with the newer FlatIron board, which AfferFree reads since 0.3.4. */
        const val MACHINE_FLATIRON = "flatiron"
        private val BIKES = setOf(MACHINE_BIKE, MACHINE_BIKE_PLUS, MACHINE_FLATIRON)
        const val SOURCE_SENSOR_DATA = "sensor_data"
        const val SOURCE_METRICS_SERVICE = "metrics_service"

        /** Match AfferFree.maxAgeMs (v0.3.3); workout metrics arrive about once a second. */
        const val USB_MAX_AGE_MS = 500L
        const val SENSOR_DATA_MAX_AGE_MS = 1_000L
        const val METRICS_MAX_AGE_MS = 2_500L

        /**
         * Decodes a fresh bike sample from an AfferFree `Bundle`, or returns `null` if the bundle
         * is null, stale, for a non-bike machine (e.g. Tread), or lacks bike fields.
         */
        internal fun decodeAfferFreeSample(sample: Bundle?, nowElapsedRealtimeMs: Long): BikeMetrics? {
            if (sample == null || !sample.containsKey(KEY_RECEIVED_MS)) return null

            val ageMs = nowElapsedRealtimeMs - sample.getLong(KEY_RECEIVED_MS)
            val maxAgeMs = when (sample.getString(KEY_SOURCE)) {
                SOURCE_SENSOR_DATA -> SENSOR_DATA_MAX_AGE_MS
                SOURCE_METRICS_SERVICE -> METRICS_MAX_AGE_MS
                else -> USB_MAX_AGE_MS
            }
            if (ageMs < 0L || ageMs > maxAgeMs) return null

            if (sample.getString(KEY_MACHINE) !in BIKES) return null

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
