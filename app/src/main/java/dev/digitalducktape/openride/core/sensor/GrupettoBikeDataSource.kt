package dev.digitalducktape.openride.core.sensor

import android.content.Context
import android.os.Build
import android.util.Log
import com.spop.poverlay.control.supportsBikeControl
import com.spop.poverlay.sensor.SensorSelection
import com.spop.poverlay.sensor.interfaces.EquipmentProvider
import com.spop.poverlay.sensor.interfaces.EquipmentSensorInterface
import com.spop.poverlay.sensor.interfaces.EquipmentStatus
import com.spop.poverlay.sensor.interfaces.SensorInterface
import com.spop.poverlay.sensor.interfaces.directMachine
import com.spop.poverlay.sensor.selectSensorForCurrentDevice
import com.spop.poverlay.util.readPelotonPlatform
import dev.digitalducktape.openride.BuildConfig
import dev.digitalducktape.openride.core.telemetry.BikeSensor
import dev.digitalducktape.openride.core.telemetry.BikeSensorState
import dev.digitalducktape.openride.core.telemetry.NoOpTelemetry
import dev.digitalducktape.openride.core.telemetry.SensorPath
import dev.digitalducktape.openride.core.telemetry.Telemetry
import dev.digitalducktape.openride.core.telemetry.trackSafely
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.afferfree.Machine
import org.afferfree.attachedMachine
import org.afferfree.canProbeG700Bike
import org.afferfree.isOriginalBike

/**
 * Adapts the shared `:peloton-sensors` ([EquipmentSensorInterface]) and `:afferfree` hardware
 * drivers to OpenRide's [BikeDataSource] contract.
 *
 * Keeps a single underlying [sensorInterface] instance so [dev.digitalducktape.openride.core.ble.OpenRideBikeBridge]
 * shares the exact same live hardware connection without duplicate binder or USB sessions.
 *
 * Active hardware collection follows [boardWanted]: when OpenRide is backgrounded and idle, all
 * collectors cancel and [EquipmentSensorInterface]'s `WhileSubscribed(1_000)` tears down its
 * Binder/USB session so Peloton's stock software can reclaim the bike cleanly.
 */
class GrupettoBikeDataSource internal constructor(
    val sensorInterface: SensorInterface,
    val equipmentStatus: StateFlow<EquipmentStatus>,
    private val scope: CoroutineScope,
    private val boardWanted: Flow<Boolean> = flowOf(true),
    private val appInForeground: StateFlow<Boolean> = MutableStateFlow(true),
    private val requestUsbAccess: suspend (automatic: Boolean) -> Unit = {},
    private val telemetry: Telemetry = NoOpTelemetry,
    val platform: String? = null,
    val directController: Machine? = null,
    private val nanoClock: () -> Long = System::nanoTime,
) : BikeDataSource {

    companion object {
        private const val TAG = "GrupettoBikeSource"
        private const val SENSOR_UNAVAILABLE_AFTER_MS = 30_000L
        internal const val USB_PROMPT_DEBOUNCE_NS = 2_000_000_000L

        fun create(
            context: Context,
            scope: CoroutineScope,
            boardWanted: Flow<Boolean>,
            appInForeground: StateFlow<Boolean>,
            telemetry: Telemetry = NoOpTelemetry,
        ): GrupettoBikeDataSource {
            val appContext = context.applicationContext
            val platform = readPelotonPlatform(appContext)
            val directController = directMachine(platform) {
                val usb = attachedMachine(appContext)
                if (usb == Machine.NONE && isOriginalBike(Build.MODEL)) Machine.BIKE else usb
            }
            val selection = selectSensorForCurrentDevice(
                platform = platform,
                attached = directController,
                forced = false,
            )
            val equipment = EquipmentSensorInterface(
                context = appContext,
                scope = scope,
                machine = directController ?: Machine.NONE,
                controlSupported = supportsBikeControl(
                    isPeloton = Build.BRAND == "Peloton",
                    platform = platform,
                    model = Build.MODEL,
                    controller = directController,
                ),
                native = selection.nativeReader(preferAfferFree = false),
                allowV1Fallback = selection == SensorSelection.BikePlus &&
                    canProbeG700Bike(Build.MODEL, platform, directController),
                debugLogging = BuildConfig.TELEMETRY_DEBUG_EVENTS,
            )
            return GrupettoBikeDataSource(
                sensorInterface = equipment,
                equipmentStatus = equipment.status,
                scope = scope,
                boardWanted = boardWanted,
                appInForeground = appInForeground,
                requestUsbAccess = { automatic ->
                    withContext(Dispatchers.IO) {
                        runCatching { equipment.requestUsbAccess(automatic = automatic) }
                            .onFailure { Log.w(TAG, "USB access request failed: ${it.message}") }
                    }
                },
                telemetry = telemetry,
                platform = platform,
                directController = directController,
            )
        }
    }

    private val _metrics = MutableStateFlow(BikeMetrics.ZERO)
    override val metrics: StateFlow<BikeMetrics> = _metrics.asStateFlow()

    private val _connectionState = MutableStateFlow<ConnectionState>(ConnectionState.Unavailable)
    override val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()

    private val _providerPermissionBlocked = MutableStateFlow(false)
    val providerPermissionBlocked: StateFlow<Boolean> = _providerPermissionBlocked.asStateFlow()

    private val _needsUsbPermission = MutableStateFlow(false)
    val needsUsbPermission: StateFlow<Boolean> = _needsUsbPermission.asStateFlow()

    private val jobsLock = Any()
    private val upstreamConnectionState = MutableStateFlow<ConnectionState>(ConnectionState.Unavailable)
    private val framesReceived = AtomicLong(0L)
    private val everConnected = AtomicBoolean(false)
    private val connectedReported = AtomicBoolean(false)
    private val unavailableReported = AtomicBoolean(false)
    private val collectorsActive = AtomicBoolean(false)
    private val usbPromptedThisCycle = AtomicBoolean(false)
    private val lastManualUsbPromptNanos = AtomicLong(Long.MIN_VALUE)
    @Volatile private var lastObservedConnected = false
    @Volatile private var lastObservedProvider: EquipmentProvider? = null

    /** Explicit rider-initiated USB access prompt (also safe to call from the warning banner). */
    fun requestUsbPermission() {
        val now = nanoClock()
        val prev = lastManualUsbPromptNanos.get()
        if (prev != Long.MIN_VALUE && now - prev < USB_PROMPT_DEBOUNCE_NS) return
        if (!lastManualUsbPromptNanos.compareAndSet(prev, now)) return
        launchUsbAccess(automatic = false)
    }

    private fun launchUsbAccess(automatic: Boolean) {
        synchronized(jobsLock) {
            if (!collectorsActive.get()) return
            activeJobs += scope.launch { requestUsbAccess(automatic) }
        }
    }

    @Volatile private var latestPowerWatts = 0
    @Volatile private var latestCadenceRpm = 0
    @Volatile private var latestResistancePercent = 0
    @Volatile private var latestSpeedMph = 0.0

    private var lifecycleJob: Job? = null
    private val activeJobs: MutableList<Job> = mutableListOf()

    fun start() {
        synchronized(jobsLock) {
            if (lifecycleJob != null) return
            lifecycleJob = scope.launch {
                boardWanted.distinctUntilChanged().collect { wanted ->
                    if (wanted) {
                        startCollectors()
                    } else {
                        stopCollectors()
                    }
                }
            }
        }
    }

    fun stop() {
        val jobToCancel = synchronized(jobsLock) {
            lifecycleJob.also { lifecycleJob = null }
        }
        jobToCancel?.cancel()
        stopCollectors()
    }

    private fun startCollectors() {
        synchronized(jobsLock) {
            if (activeJobs.isNotEmpty()) return
            collectorsActive.set(true)
            framesReceived.set(0L)
            lastObservedConnected = false
            lastObservedProvider = null
            usbPromptedThisCycle.set(false)
            lastManualUsbPromptNanos.set(Long.MIN_VALUE)

            activeJobs += scope.launch {
                sensorInterface.power.collect { watts ->
                    latestPowerWatts = watts.coerceAtLeast(0f).roundToInt()
                    onTelemetrySample()
                }
            }
            activeJobs += scope.launch {
                sensorInterface.cadence.collect { rpm ->
                    latestCadenceRpm = rpm.coerceAtLeast(0f).roundToInt()
                    onTelemetrySample()
                }
            }
            activeJobs += scope.launch {
                sensorInterface.resistance.collect { resistance ->
                    latestResistancePercent = resistance.roundToInt().coerceIn(0, 100)
                    onTelemetrySample()
                }
            }
            activeJobs += scope.launch {
                sensorInterface.speed.collect { speedMph ->
                    latestSpeedMph = speedMph.coerceAtLeast(0f).toDouble()
                    if (equipmentStatus.value.connected) {
                        publishMetrics()
                    }
                }
            }
            activeJobs += scope.launch {
                equipmentStatus.collect { status ->
                    if (status.connected != lastObservedConnected || status.provider != lastObservedProvider) {
                        // Reset frame counter on provider/connect transitions so placeholder 0f
                        // emissions from an unattached EquipmentSensorInterface never spoof frames.
                        framesReceived.set(0L)
                        lastObservedConnected = status.connected
                        lastObservedProvider = status.provider
                    }
                    _providerPermissionBlocked.value = status.standalonePermissionDenied
                    _needsUsbPermission.value = status.needsBikePlusUsb
                    if (
                        status.needsBikePlusUsb &&
                        appInForeground.value &&
                        usbPromptedThisCycle.compareAndSet(false, true)
                    ) {
                        // Prompt once per foreground cycle so a missed/timed-out dialog recovers
                        // when returning to OpenRide without popping over another app during a ride.
                        launchUsbAccess(automatic = false)
                    }
                    refreshUpstreamConnection(status, fromSample = false)
                }
            }
            activeJobs += scope.watchFrames(
                upstream = upstreamConnectionState,
                frames = { framesReceived.get() },
                into = _connectionState,
            )
            activeJobs += scope.launch {
                delay(SENSOR_UNAVAILABLE_AFTER_MS)
                if (
                    !connectedReported.get() &&
                    unavailableReported.compareAndSet(false, true)
                ) {
                    telemetry.trackSafely { BikeSensor(BikeSensorState.UNAVAILABLE, null) }
                }
            }
        }
    }

    private fun stopCollectors() {
        val jobsToCancel = synchronized(jobsLock) {
            collectorsActive.set(false)
            activeJobs.toList().also { activeJobs.clear() }
        }
        jobsToCancel.forEach { it.cancel() }
        framesReceived.set(0L)
        lastObservedConnected = false
        lastObservedProvider = null
        latestPowerWatts = 0
        latestCadenceRpm = 0
        latestResistancePercent = 0
        latestSpeedMph = 0.0
        _metrics.value = BikeMetrics.ZERO
        _needsUsbPermission.value = false
        _providerPermissionBlocked.value = false
        upstreamConnectionState.value = ConnectionState.Unavailable
        _connectionState.value = ConnectionState.Unavailable
    }

    private fun onTelemetrySample() {
        val status = equipmentStatus.value
        if (!status.connected) return
        framesReceived.incrementAndGet()
        publishMetrics()
        refreshUpstreamConnection(status, fromSample = true)
    }

    private fun publishMetrics() {
        _metrics.value = BikeMetrics(
            cadenceRpm = latestCadenceRpm,
            resistancePercent = latestResistancePercent,
            powerWatts = latestPowerWatts,
            speedMph = latestSpeedMph,
        )
    }

    private fun refreshUpstreamConnection(status: EquipmentStatus, fromSample: Boolean) {
        val hasFrames = framesReceived.get() > 0L
        val next = when {
            status.standalonePermissionDenied || status.terminalError -> ConnectionState.Unavailable
            status.connected && hasFrames -> {
                everConnected.set(true)
                reportConnectedOnce(status.provider)
                ConnectionState.Connected
            }
            everConnected.get() -> ConnectionState.Disconnected
            else -> ConnectionState.Unavailable
        }
        upstreamConnectionState.value = next
        // Never let a status-only emission override watchFrames's Disconnected silence state back
        // to Connected; only a real decoded sample (or a non-Connected drop) writes _connectionState.
        if (next != ConnectionState.Connected || fromSample) {
            _connectionState.value = next
        }
    }

    private fun reportConnectedOnce(provider: EquipmentProvider?) {
        if (!connectedReported.compareAndSet(false, true)) return
        val path = when (provider) {
            EquipmentProvider.Affernet -> if (platform?.equals("v1", ignoreCase = true) == true) {
                SensorPath.IV1_INTERFACE
            } else {
                SensorPath.BIKE_INTERFACE
            }
            EquipmentProvider.SensorData -> SensorPath.IV1_INTERFACE
            EquipmentProvider.Metrics -> SensorPath.METRICS
            EquipmentProvider.Installed -> SensorPath.AFFERFREE
            EquipmentProvider.BuiltIn -> SensorPath.DIRECT
            null -> null
        }
        Log.i(TAG, "Connected via shared Peloton sensor library (provider=${provider?.label ?: "direct"})")
        telemetry.trackSafely { BikeSensor(BikeSensorState.CONNECTED, path) }
    }
}
