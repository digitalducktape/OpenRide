package dev.digitalducktape.openride.core.ble

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import com.spop.poverlay.ble.BleServer
import com.spop.poverlay.ble.BleTransportState
import com.spop.poverlay.ble.BleTransportStatus
import com.spop.poverlay.ble.RideLifecycleState
import com.spop.poverlay.core.AppVersionInfo
import com.spop.poverlay.core.BleBridgeConfig
import com.spop.poverlay.core.BridgeArbiterConfig
import com.spop.poverlay.core.BridgeRole
import com.spop.poverlay.core.HeartRateSource
import com.spop.poverlay.dircon.DirConStatus
import com.spop.poverlay.sensor.interfaces.SensorInterface
import dev.digitalducktape.openride.BuildConfig
import dev.digitalducktape.openride.core.ride.RideLifecycleSignal
import dev.digitalducktape.openride.core.ride.RideLifecycleSink
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.afferfree.Machine

/** Snapshot of the embedded BLE/DirCon bridge shown in OpenRide's top-bar status indicator. */
data class BikeBridgeUiStatus(
    val advertisedName: String,
    val serialSuffix: String,
    val bleState: BleTransportState,
    val bleClientCount: Int,
    val dirConStatus: DirConStatus,
    val dirConClientCount: Int,
) {
    val totalClients: Int get() = bleClientCount + dirConClientCount
    val displayLabel: String get() = if (serialSuffix.isNotEmpty()) "$advertisedName · $serialSuffix" else advertisedName
}

/**
 * Hosts `:bike-bridge`'s [BleServer] directly in-process inside OpenRide so riders get standard
 * FTMS/CPS/HRS/DirCon broadcasting, Bike Studio Watch HR input (`7A4C0002`), ride lifecycle push
 * (`7A4C0003`), and standardized Peloton bike naming (`"Peloton Bike+"` / `"Peloton Bike"`)
 * without needing Grupetto installed or running.
 *
 * Participates in `BridgeArbiter` as [BridgeRole.ACTIVE_WORKOUT], cleanly preempting a passive
 * Grupetto bridge if one happens to be installed and releasing the lock whenever OpenRide is
 * backgrounded and idle.
 */
class OpenRideBikeBridge(
    context: Context,
    sensorInterface: SensorInterface,
    heartRateSource: HeartRateSource,
    private val scope: CoroutineScope,
    private val bridgeWanted: Flow<Boolean>,
    platformProvider: (() -> String?)? = null,
    directControllerProvider: (() -> Machine?)? = null,
) : RideLifecycleSink {

    private val appContext = context.applicationContext
    private val bluetoothManager =
        appContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager

    internal val bleServer: BleServer? = bluetoothManager?.let { manager ->
        BleServer(
            context = appContext,
            bluetoothManager = manager,
            sensorInterface = sensorInterface,
            config = BleBridgeConfig(
                versionInfo = AppVersionInfo(
                    appName = "OpenRide",
                    versionName = BuildConfig.VERSION_NAME,
                    versionCode = BuildConfig.VERSION_CODE,
                    buildType = BuildConfig.BUILD_TYPE,
                    debug = BuildConfig.DEBUG,
                ),
                advertisedName = null, // Standardized hardware name ("Peloton Bike+", "Peloton Bike", etc.)
                manufacturerName = "Grupetto",
                platformProvider = platformProvider,
                directControllerProvider = directControllerProvider,
                enableLifecycleBroadcastReceiver = false,
                arbiterConfig = BridgeArbiterConfig(
                    enabled = true,
                    role = BridgeRole.ACTIVE_WORKOUT,
                    ownerId = "openride",
                ),
            ),
            heartRateSource = heartRateSource,
        )
    }

    private val cachedSerialSuffix: String by lazy {
        bleServer?.let { server ->
            runCatching { server.serialNumber().takeLast(4).uppercase() }.getOrDefault("")
        }.orEmpty()
    }

    val uiStatus: StateFlow<BikeBridgeUiStatus?> = bleServer?.let { server ->
        combine(
            server.transportStatus,
            server.dirConStatus,
            server.dirConClientCount,
        ) { ble: BleTransportStatus, dirCon: DirConStatus, dirConClients: Int ->
            BikeBridgeUiStatus(
                advertisedName = server.advertisedDeviceName,
                serialSuffix = cachedSerialSuffix,
                bleState = ble.state,
                bleClientCount = ble.clientCount,
                dirConStatus = dirCon,
                dirConClientCount = dirConClients,
            )
        }.stateIn(scope, SharingStarted.Eagerly, null)
    } ?: MutableStateFlow(null)

    private var lifecycleJob: Job? = null
    private val wantedNow = AtomicBoolean(false)
    private val btReceiverRegistered = AtomicBoolean(false)

    private val bluetoothOnReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != BluetoothAdapter.ACTION_STATE_CHANGED) return
            val state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
            if (state == BluetoothAdapter.STATE_ON && wantedNow.get()) {
                retryStart()
            }
        }
    }

    fun start() {
        val server = bleServer ?: return
        if (lifecycleJob != null) return
        lifecycleJob = scope.launch {
            bridgeWanted.distinctUntilChanged().collect { wanted ->
                wantedNow.set(wanted)
                if (wanted) {
                    registerBluetoothStateWatcher()
                    withContext(Dispatchers.IO) {
                        runCatching { server.start() }
                            .onFailure { Log.w(TAG, "BLE/DirCon bridge start skipped: ${it.message}") }
                    }
                } else {
                    unregisterBluetoothStateWatcher()
                    withContext(Dispatchers.IO) {
                        runCatching { server.stop() }
                            .onFailure { Log.w(TAG, "BLE/DirCon bridge stop warning: ${it.message}") }
                    }
                }
            }
        }
    }

    /** Retries starting the bridge (e.g. after Bluetooth is turned on or API 31+ permissions granted). */
    fun retryStart() {
        val server = bleServer ?: return
        if (!wantedNow.get()) return
        scope.launch(Dispatchers.IO) {
            runCatching { server.start() }
                .onFailure { Log.w(TAG, "BLE/DirCon bridge retry skipped: ${it.message}") }
        }
    }

    fun stop() {
        wantedNow.set(false)
        unregisterBluetoothStateWatcher()
        lifecycleJob?.cancel()
        lifecycleJob = null
        scope.launch(Dispatchers.IO) {
            runCatching { bleServer?.stop() }
                .onFailure { Log.w(TAG, "BLE/DirCon bridge stop warning: ${it.message}") }
        }
    }

    private fun registerBluetoothStateWatcher() {
        if (!btReceiverRegistered.compareAndSet(false, true)) return
        runCatching {
            appContext.registerReceiver(bluetoothOnReceiver, IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED))
        }.onFailure { btReceiverRegistered.set(false) }
    }

    private fun unregisterBluetoothStateWatcher() {
        if (!btReceiverRegistered.compareAndSet(true, false)) return
        runCatching { appContext.unregisterReceiver(bluetoothOnReceiver) }
    }

    override fun onLifecycle(signal: RideLifecycleSignal, rideId: Int) {
        val server = bleServer ?: return
        val state = when (signal) {
            RideLifecycleSignal.ACTIVE -> RideLifecycleState.ACTIVE
            RideLifecycleSignal.PAUSED -> RideLifecycleState.PAUSED
            RideLifecycleSignal.FINISHED -> RideLifecycleState.FINISHED
            RideLifecycleSignal.DISCARDED -> RideLifecycleState.DISCARDED
        }
        runCatching { server.publishRideLifecycle(state, rideId) }
            .onFailure { Log.w(TAG, "In-process ride lifecycle publish skipped: ${it.message}") }
    }

    companion object {
        private const val TAG = "OpenRideBikeBridge"

        /** Runtime Bluetooth permissions needed by `:bike-bridge` on Android 12+ (empty on API <= 30). */
        fun missingBridgeBluetoothPermissions(context: Context, sdkInt: Int = Build.VERSION.SDK_INT): Array<String> {
            if (sdkInt < Build.VERSION_CODES.S) return emptyArray()
            val needed = arrayOf(
                Manifest.permission.BLUETOOTH_CONNECT,
                Manifest.permission.BLUETOOTH_ADVERTISE,
            )
            return needed.filter {
                ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
            }.toTypedArray()
        }
    }
}
