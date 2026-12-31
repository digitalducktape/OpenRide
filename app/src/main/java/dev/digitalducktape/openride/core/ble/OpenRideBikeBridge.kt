package dev.digitalducktape.openride.core.ble

import android.bluetooth.BluetoothManager
import android.content.Context
import android.util.Log
import com.spop.poverlay.ble.BleServer
import com.spop.poverlay.ble.RideLifecycleState
import com.spop.poverlay.core.AppVersionInfo
import com.spop.poverlay.core.BleBridgeConfig
import com.spop.poverlay.core.BridgeArbiterConfig
import com.spop.poverlay.core.BridgeRole
import com.spop.poverlay.core.HeartRateSource
import com.spop.poverlay.sensor.interfaces.SensorInterface
import dev.digitalducktape.openride.BuildConfig
import dev.digitalducktape.openride.core.ride.RideLifecycleSignal
import dev.digitalducktape.openride.core.ride.RideLifecycleSink
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import org.afferfree.Machine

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

    private val bluetoothManager =
        context.applicationContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager

    internal val bleServer: BleServer? = bluetoothManager?.let { manager ->
        BleServer(
            context = context.applicationContext,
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

    private var lifecycleJob: Job? = null

    fun start() {
        val server = bleServer ?: return
        if (lifecycleJob != null) return
        lifecycleJob = scope.launch {
            bridgeWanted.distinctUntilChanged().collect { wanted ->
                if (wanted) {
                    runCatching { server.start() }
                        .onFailure { Log.w(TAG, "BLE/DirCon bridge start skipped: ${it.message}") }
                } else {
                    runCatching { server.stop() }
                        .onFailure { Log.w(TAG, "BLE/DirCon bridge stop warning: ${it.message}") }
                }
            }
        }
    }

    fun stop() {
        lifecycleJob?.cancel()
        lifecycleJob = null
        runCatching { bleServer?.stop() }
            .onFailure { Log.w(TAG, "BLE/DirCon bridge stop warning: ${it.message}") }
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

    private companion object {
        const val TAG = "OpenRideBikeBridge"
    }
}
