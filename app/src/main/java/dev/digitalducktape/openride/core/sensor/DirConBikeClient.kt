package dev.digitalducktape.openride.core.sensor

import android.os.SystemClock
import android.util.Log
import dev.digitalducktape.openride.core.heartrate.HeartRateDataSource
import dev.digitalducktape.openride.core.heartrate.HeartRateParser
import dev.digitalducktape.openride.core.telemetry.BikeSensor
import dev.digitalducktape.openride.core.telemetry.BikeSensorState
import dev.digitalducktape.openride.core.telemetry.NoOpTelemetry
import dev.digitalducktape.openride.core.telemetry.SensorPath
import dev.digitalducktape.openride.core.telemetry.Telemetry
import dev.digitalducktape.openride.core.telemetry.trackSafely
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Single shared local Wahoo Direct Connect (DirCon / `_wahoo-fitness-tnp._tcp`) client feeding
 * both bike telemetry ([bike]) and heart rate ([heartRate]) over one persistent TCP connection to
 * Grupetto (`127.0.0.1:8081` by default).
 *
 * Keeping one connection lets Grupetto count OpenRide as a single connected app, avoids duplicate
 * discovery/socket traffic, and guarantees bike + HR readings come from the same live hub:
 *
 * - **Bike metrics (`0x1826` / `0x2AD2`)**: parsed via [FtmsIndoorBikeDataParser] (cadence,
 *   resistance, watts, speed). [ConnectionState.Connected] is reported only after a real bike
 *   frame decodes (PRD P0-9).
 * - **Heart rate (`0x180D` / `0x2A37`, with `0x2AD2` bit-9 fallback)**: parsed via
 *   [HeartRateParser]. Once `0x2A37` delivers HR on a connection, `0x2AD2`'s embedded HR field is
 *   ignored for that connection so a stale bit-9 value can never resurrect a dropped strap.
 * - **Lifecycle**: connects only while [wanted] is `true` (foreground or active ride with a grace
 *   window via [sensorLinkWanted]). Cancelling the connection explicitly closes the blocking
 *   [Socket] so `InputStream.read()` unblocks immediately and Grupetto's client counter drops.
 */
class DirConBikeClient(
    private val scope: CoroutineScope,
    private val wanted: Flow<Boolean> = flowOf(true),
    private val isGrupettoInstalled: () -> Boolean = { true },
    private val telemetry: Telemetry = NoOpTelemetry,
    private val host: String = DEFAULT_HOST,
    private val port: Int = DEFAULT_PORT,
    private val connectTimeoutMs: Int = DEFAULT_CONNECT_TIMEOUT_MS,
    private val readTimeoutMs: Int = DEFAULT_READ_TIMEOUT_MS,
    private val initialRetryDelayMs: Long = DEFAULT_INITIAL_RETRY_DELAY_MS,
    private val maxRetryDelayMs: Long = DEFAULT_MAX_RETRY_DELAY_MS,
    private val notInstalledRetryDelayMs: Long = DEFAULT_NOT_INSTALLED_RETRY_DELAY_MS,
    private val servicePollDelayMs: Long = DEFAULT_SERVICE_POLL_DELAY_MS,
    private val hrRediscoverIntervalMs: Long = DEFAULT_HR_REDISCOVER_INTERVAL_MS,
    private val maxHrRediscoverIntervalMs: Long = DEFAULT_MAX_HR_REDISCOVER_INTERVAL_MS,
    private val bikeStaleTimeoutMs: Long = DEFAULT_BIKE_STALE_TIMEOUT_MS,
    private val hrStaleTimeoutMs: Long = DEFAULT_HR_STALE_TIMEOUT_MS,
    private val deadSocketTimeoutMs: Long = DEFAULT_DEAD_SOCKET_TIMEOUT_MS,
    private val sensorUnavailableAfterMs: Long = DEFAULT_SENSOR_UNAVAILABLE_AFTER_MS,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val clockMs: () -> Long = SystemClock::elapsedRealtime,
) {
    private val _metrics = MutableStateFlow(BikeMetrics.ZERO)
    private val _bikeConnectionState = MutableStateFlow<ConnectionState>(ConnectionState.Unavailable)

    private val _hrBpm = MutableStateFlow<Int?>(null)
    private val _hrConnectionState = MutableStateFlow<ConnectionState>(ConnectionState.Unavailable)

    private val _offlineReason = MutableStateFlow(DirConOfflineReason.NONE)
    val offlineReason: StateFlow<DirConOfflineReason> = _offlineReason.asStateFlow()

    private val _wantedState = MutableStateFlow(true)
    /** Whether OpenRide currently wants the DirCon connection (false = released on purpose). */
    val wantedState: StateFlow<Boolean> = _wantedState.asStateFlow()

    /** Bike telemetry view consumed by rides, overlays, and mini-games. */
    val bike: BikeDataSource = object : BikeDataSource {
        override val metrics: StateFlow<BikeMetrics> = _metrics.asStateFlow()
        override val connectionState: StateFlow<ConnectionState> = _bikeConnectionState.asStateFlow()
    }

    /** Heart-rate view consumed by rides, top bar, and mini-games. */
    val heartRate: HeartRateDataSource = object : HeartRateDataSource {
        override val bpm: StateFlow<Int?> = _hrBpm.asStateFlow()
        override val connectionState: StateFlow<ConnectionState> = _hrConnectionState.asStateFlow()
    }

    private val lifecycleLock = Any()
    private var watchJob: Job? = null
    private var unavailabilityJob: Job? = null
    @Volatile private var activeSocket: Socket? = null

    private val connectedReported = AtomicBoolean(false)
    private val unavailableReported = AtomicBoolean(false)

    /** Begins observing [wanted] and connecting to DirCon whenever wanted. Idempotent; never throws. */
    fun start() {
        synchronized(lifecycleLock) {
            if (watchJob?.isActive == true) return
            watchJob = scope.launch(dispatcher) {
                var connectionJob: Job? = null
                try {
                    wanted.distinctUntilChanged().collect { isWanted ->
                        _wantedState.value = isWanted
                        if (isWanted) {
                            armUnavailabilityTimerOnce()
                            if (connectionJob?.isActive != true) {
                                connectionJob = launch(dispatcher) { runReconnectLoop() }
                            }
                        } else {
                            connectionJob?.cancel()
                            closeActiveSocket()
                            connectionJob?.join()
                            connectionJob = null
                            _metrics.value = BikeMetrics.ZERO
                            _hrBpm.value = null
                            _hrConnectionState.value = ConnectionState.Unavailable
                            _bikeConnectionState.value = ConnectionState.Unavailable
                            _offlineReason.value = DirConOfflineReason.NONE
                        }
                    }
                    // If a finite `wanted` flow (e.g. flowOf(true)) completes while active,
                    // keep the running connection alive until stop() cancels watchJob.
                    connectionJob?.join()
                } finally {
                    connectionJob?.cancel()
                    closeActiveSocket()
                }
            }
        }
    }

    private fun armUnavailabilityTimerOnce() {
        synchronized(lifecycleLock) {
            if (unavailabilityJob != null || connectedReported.get()) return
            unavailabilityJob = scope.launch {
                delay(sensorUnavailableAfterMs)
                if (!connectedReported.get() && unavailableReported.compareAndSet(false, true)) {
                    telemetry.trackSafely { BikeSensor(BikeSensorState.UNAVAILABLE, null) }
                }
            }
        }
    }

    /** Stops the client and closes any open TCP socket immediately. */
    fun stop() {
        val wJob: Job?
        val uJob: Job?
        synchronized(lifecycleLock) {
            wJob = watchJob
            watchJob = null
            uJob = unavailabilityJob
            unavailabilityJob = null
        }
        closeActiveSocket()
        uJob?.cancel()
        wJob?.cancel()
        _metrics.value = BikeMetrics.ZERO
        _hrBpm.value = null
        _hrConnectionState.value = ConnectionState.Unavailable
        _bikeConnectionState.value = ConnectionState.Unavailable
        _offlineReason.value = DirConOfflineReason.NONE
    }

    private fun closeActiveSocket() {
        val socket = synchronized(lifecycleLock) {
            activeSocket.also { activeSocket = null }
        }
        runCatching { socket?.close() }
    }

    private suspend fun runReconnectLoop() {
        var retryDelayMs = initialRetryDelayMs
        var everReceivedBikeFrame = false
        val loopJob = currentCoroutineContext()[Job]
        try {
            while (loopJob?.isActive != false) {
                val socket = Socket()
                val registered = synchronized(lifecycleLock) {
                    if (loopJob?.isActive != false) {
                        activeSocket = socket
                        true
                    } else {
                        false
                    }
                }
                if (!registered) {
                    runCatching { socket.close() }
                    break
                }
                var bikeFramesThisSession = 0
                try {
                    socket.connect(InetSocketAddress(host, port), connectTimeoutMs)
                    socket.soTimeout = readTimeoutMs
                    _offlineReason.value = DirConOfflineReason.BIKE_NO_DATA

                    val sessionResult = runSession(
                        socket = socket,
                        everReceivedBikeBefore = everReceivedBikeFrame,
                        onBikeFrame = {
                            bikeFramesThisSession++
                            everReceivedBikeFrame = true
                            if (bikeFramesThisSession >= STABLE_FRAMES_BEFORE_BACKOFF_RESET) {
                                retryDelayMs = initialRetryDelayMs
                            }
                        },
                    )
                    if (sessionResult.receivedBikeFrame) {
                        everReceivedBikeFrame = true
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    val installed = runCatching { isGrupettoInstalled() }.getOrDefault(true)
                    _offlineReason.value = if (installed) {
                        DirConOfflineReason.GRUPETTO_UNREACHABLE
                    } else {
                        DirConOfflineReason.GRUPETTO_NOT_INSTALLED
                    }
                } finally {
                    synchronized(lifecycleLock) {
                        if (activeSocket === socket) activeSocket = null
                    }
                    runCatching { socket.close() }
                    _metrics.value = BikeMetrics.ZERO
                    _hrBpm.value = null
                    _hrConnectionState.value = ConnectionState.Unavailable
                    _bikeConnectionState.value = if (everReceivedBikeFrame) {
                        ConnectionState.Disconnected
                    } else {
                        ConnectionState.Unavailable
                    }
                }

                if (loopJob?.isActive == false) break

                val waitMs = if (_offlineReason.value == DirConOfflineReason.GRUPETTO_NOT_INSTALLED) {
                    notInstalledRetryDelayMs
                } else {
                    val current = retryDelayMs
                    if (bikeFramesThisSession < STABLE_FRAMES_BEFORE_BACKOFF_RESET) {
                        retryDelayMs = (retryDelayMs * 2).coerceAtMost(maxRetryDelayMs)
                    }
                    current
                }
                delay(waitMs)
            }
        } finally {
            closeActiveSocket()
        }
    }

    private data class SessionResult(val receivedBikeFrame: Boolean)

    private suspend fun runSession(
        socket: Socket,
        everReceivedBikeBefore: Boolean,
        onBikeFrame: () -> Unit,
    ): SessionResult {
        val input = socket.getInputStream()
        val output = socket.getOutputStream()
        var seq = 1

        var bikeSubscribed = false
        var hrSubscribed = false
        var receivedBikeFrame = false
        var saw2A37OnSession = false
        var hrEverConnected = false

        var lastBikeSampleMs: Long? = null
        var lastHrSampleMs: Long? = null
        var lastAnyFrameMs = clockMs()
        var lastDiscoverMs = 0L
        var nextHrRediscoverMs = hrRediscoverIntervalMs

        fun handleNotification(frame: DirConWire.Frame) {
            if (frame.messageId != DirConWire.MSG_UNSOLICITED_NOTIFICATION) return
            runCatching {
                val parsed = DirConWire.parseCharacteristicPayload(frame.payload) ?: return@runCatching
                val (uuid, data) = parsed
                val now = clockMs()
                lastAnyFrameMs = now

                when (uuid) {
                    DirConWire.INDOOR_BIKE_DATA_UUID -> {
                        val decoded = FtmsIndoorBikeDataParser.parse(data) ?: return@runCatching
                        lastBikeSampleMs = now
                        receivedBikeFrame = true
                        _metrics.value = decoded.metrics
                        _bikeConnectionState.value = ConnectionState.Connected
                        _offlineReason.value = DirConOfflineReason.NONE
                        onBikeFrame()
                        if (connectedReported.compareAndSet(false, true)) {
                            unavailabilityJob?.cancel()
                            Log.i(TAG, "connected to DirCon bike telemetry on $host:$port")
                            telemetry.trackSafely { BikeSensor(BikeSensorState.CONNECTED, SensorPath.DIRCON) }
                        }
                        // Fallback to embedded 2AD2 HR only if 2A37 has not delivered HR on this session.
                        val embeddedHr = decoded.heartRateBpm
                        if (!saw2A37OnSession && embeddedHr != null) {
                            lastHrSampleMs = now
                            hrEverConnected = true
                            _hrBpm.value = embeddedHr
                            _hrConnectionState.value = ConnectionState.Connected
                        }
                    }

                    DirConWire.HEART_RATE_MEASUREMENT_UUID -> {
                        val measurement = HeartRateParser.parse(data)
                        if (measurement.sensorContactDetected == false) return@runCatching
                        val bpm = measurement.bpm
                        if (bpm !in MIN_VALID_BPM..MAX_VALID_BPM) return@runCatching
                        saw2A37OnSession = true
                        lastHrSampleMs = now
                        hrEverConnected = true
                        _hrBpm.value = bpm
                        _hrConnectionState.value = ConnectionState.Connected
                    }
                }
            }
        }

        fun discoverAndSubscribe(): Boolean {
            lastDiscoverMs = clockMs()
            val discoverSeq = seq++ and 0xFF
            output.write(DirConWire.encodeDiscoverServices(discoverSeq))
            output.flush()

            val discoverReply = readMatchingReply(
                input = input,
                expectedMsgId = DirConWire.MSG_DISCOVER_SERVICES,
                expectedSeq = discoverSeq,
                onNotification = ::handleNotification,
            ) ?: return false

            if (discoverReply.responseCode != DirConWire.RESPONSE_SUCCESS) return true
            val services = DirConWire.parseUuidList(discoverReply.payload).toSet()

            if (!bikeSubscribed && DirConWire.FTMS_SERVICE_UUID in services) {
                val subSeq = seq++ and 0xFF
                output.write(
                    DirConWire.encodeEnableNotifications(subSeq, DirConWire.INDOOR_BIKE_DATA_UUID, enabled = true),
                )
                output.flush()
                val reply = readMatchingReply(
                    input = input,
                    expectedMsgId = DirConWire.MSG_ENABLE_NOTIFICATIONS,
                    expectedSeq = subSeq,
                    onNotification = ::handleNotification,
                ) ?: return false
                if (reply.responseCode == DirConWire.RESPONSE_SUCCESS) {
                    bikeSubscribed = true
                    lastAnyFrameMs = clockMs()
                }
            }

            if (!hrSubscribed && DirConWire.HEART_RATE_SERVICE_UUID in services) {
                val subSeq = seq++ and 0xFF
                output.write(
                    DirConWire.encodeEnableNotifications(subSeq, DirConWire.HEART_RATE_MEASUREMENT_UUID, enabled = true),
                )
                output.flush()
                val reply = readMatchingReply(
                    input = input,
                    expectedMsgId = DirConWire.MSG_ENABLE_NOTIFICATIONS,
                    expectedSeq = subSeq,
                    onNotification = ::handleNotification,
                ) ?: return false
                if (reply.responseCode == DirConWire.RESPONSE_SUCCESS) {
                    hrSubscribed = true
                }
            }

            return true
        }

        if (!discoverAndSubscribe()) return SessionResult(receivedBikeFrame)

        while (currentCoroutineContext().isActive && !socket.isClosed) {
            val now = clockMs()

            // Re-discover if FTMS wasn't ready yet, or with backoff if HR service wasn't present.
            if (!bikeSubscribed && now - lastDiscoverMs >= servicePollDelayMs) {
                if (!discoverAndSubscribe()) return SessionResult(receivedBikeFrame)
            } else if (bikeSubscribed && !hrSubscribed && now - lastDiscoverMs >= nextHrRediscoverMs) {
                if (!discoverAndSubscribe()) return SessionResult(receivedBikeFrame)
                if (!hrSubscribed) {
                    nextHrRediscoverMs = (nextHrRediscoverMs * 2).coerceAtMost(maxHrRediscoverIntervalMs)
                }
            }

            if (!bikeSubscribed && !hrSubscribed) {
                delay(servicePollDelayMs)
                continue
            }

            val frame = try {
                DirConWire.readFrame(input) ?: return SessionResult(receivedBikeFrame)
            } catch (_: SocketTimeoutException) {
                null
            }

            if (frame != null) {
                handleNotification(frame)
            }

            val checkNow = clockMs()
            val bikeLast = lastBikeSampleMs
            if (bikeLast != null && checkNow - bikeLast >= bikeStaleTimeoutMs) {
                _metrics.value = BikeMetrics.ZERO
                _bikeConnectionState.value = ConnectionState.Disconnected
                _offlineReason.value = DirConOfflineReason.BIKE_NO_DATA
            } else if (!receivedBikeFrame) {
                _bikeConnectionState.value = if (everReceivedBikeBefore) {
                    ConnectionState.Disconnected
                } else {
                    ConnectionState.Unavailable
                }
                _offlineReason.value = DirConOfflineReason.BIKE_NO_DATA
            }

            val hrLast = lastHrSampleMs
            if (hrLast != null && checkNow - hrLast >= hrStaleTimeoutMs) {
                _hrBpm.value = null
                _hrConnectionState.value = if (hrEverConnected) {
                    ConnectionState.Disconnected
                } else {
                    ConnectionState.Unavailable
                }
            }

            // Recover from a wedged loopback socket that stopped pushing without sending FIN.
            if (bikeSubscribed && checkNow - lastAnyFrameMs >= deadSocketTimeoutMs) {
                Log.w(TAG, "DirCon socket silent for ${deadSocketTimeoutMs}ms; reconnecting")
                return SessionResult(receivedBikeFrame)
            }
        }

        return SessionResult(receivedBikeFrame)
    }

    /**
     * Reads frames until the reply matching [expectedMsgId]/[expectedSeq] arrives, processing any
     * interleaved unsolicited notifications via [onNotification] instead of dropping them.
     */
    private fun readMatchingReply(
        input: InputStream,
        expectedMsgId: Int,
        expectedSeq: Int,
        onNotification: (DirConWire.Frame) -> Unit,
    ): DirConWire.Frame? {
        repeat(MAX_INTERLEAVED_FRAMES) {
            val frame = try {
                DirConWire.readFrame(input)
            } catch (_: SocketTimeoutException) {
                return null
            } ?: return null

            if (frame.messageId == expectedMsgId && frame.sequenceNumber == expectedSeq) {
                return frame
            }
            if (frame.messageId == DirConWire.MSG_UNSOLICITED_NOTIFICATION) {
                onNotification(frame)
            }
        }
        return null
    }

    companion object {
        private const val TAG = "DirConBikeClient"

        const val DEFAULT_HOST = "127.0.0.1"
        const val DEFAULT_PORT = 8081
        const val DEFAULT_CONNECT_TIMEOUT_MS = 1_500
        const val DEFAULT_READ_TIMEOUT_MS = 1_000
        const val DEFAULT_INITIAL_RETRY_DELAY_MS = 500L
        const val DEFAULT_MAX_RETRY_DELAY_MS = 5_000L
        const val DEFAULT_NOT_INSTALLED_RETRY_DELAY_MS = 15_000L
        const val DEFAULT_SERVICE_POLL_DELAY_MS = 2_000L
        const val DEFAULT_HR_REDISCOVER_INTERVAL_MS = 10_000L
        const val DEFAULT_MAX_HR_REDISCOVER_INTERVAL_MS = 60_000L
        const val DEFAULT_BIKE_STALE_TIMEOUT_MS = 4_000L
        const val DEFAULT_HR_STALE_TIMEOUT_MS = 5_000L
        const val DEFAULT_DEAD_SOCKET_TIMEOUT_MS = 10_000L
        const val DEFAULT_SENSOR_UNAVAILABLE_AFTER_MS = 30_000L

        private const val MIN_VALID_BPM = 25
        private const val MAX_VALID_BPM = 250
        private const val MAX_INTERLEAVED_FRAMES = 64
        private const val STABLE_FRAMES_BEFORE_BACKOFF_RESET = 3
    }
}

/**
 * Whether OpenRide needs the local DirCon link right now: while in the foreground or while a ride
 * is active/paused. Letting go waits [grace] so quick app switches (e.g. tapping Open Grupetto or
 * switching music) do not flap the TCP socket.
 */
@OptIn(ExperimentalCoroutinesApi::class)
fun sensorLinkWanted(
    foreground: Flow<Boolean>,
    rideActive: Flow<Boolean>,
    grace: Duration = 30.seconds,
): Flow<Boolean> =
    combine(foreground, rideActive) { inFront, riding -> inFront || riding }
        .distinctUntilChanged()
        .transformLatest { wanted ->
            if (!wanted) delay(grace)
            emit(wanted)
        }
        .distinctUntilChanged()
