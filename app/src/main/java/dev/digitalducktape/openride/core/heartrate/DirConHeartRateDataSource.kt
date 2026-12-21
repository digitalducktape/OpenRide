package dev.digitalducktape.openride.core.heartrate

import dev.digitalducktape.openride.core.sensor.ConnectionState
import java.io.EOFException
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.util.UUID
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Local Wahoo Direct Connect (DirCon / `_wahoo-fitness-tnp._tcp`) heart-rate client.
 *
 * Subscribes to standard Bluetooth SIG Heart Rate Measurement (`0x2A37` under service `0x180D`)
 * over a local TCP DirCon server (default `127.0.0.1:8081`, e.g. a companion bridge forwarding
 * Apple Watch or BLE strap HR on the same tablet). Reuses [HeartRateParser] directly for the
 * `0x2A37` payload and never touches the Bluetooth stack, so it cannot collide with paired BLE
 * straps or another app's BLE GATT server.
 *
 * Silently stays [ConnectionState.Unavailable] when no local DirCon server is listening, and
 * clears stale BPM readings if no fresh notification arrives within [staleTimeoutMs].
 */
class DirConHeartRateDataSource(
    private val scope: CoroutineScope,
    private val host: String = DEFAULT_HOST,
    private val port: Int = DEFAULT_PORT,
    private val connectTimeoutMs: Int = DEFAULT_CONNECT_TIMEOUT_MS,
    private val readTimeoutMs: Int = DEFAULT_READ_TIMEOUT_MS,
    private val retryDelayMs: Long = DEFAULT_RETRY_DELAY_MS,
    private val servicePollDelayMs: Long = DEFAULT_SERVICE_POLL_DELAY_MS,
    private val staleTimeoutMs: Long = DEFAULT_STALE_TIMEOUT_MS,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val clockMs: () -> Long = System::currentTimeMillis,
) : ManagedHeartRateDataSource {

    private val _bpm = MutableStateFlow<Int?>(null)
    override val bpm: StateFlow<Int?> = _bpm.asStateFlow()

    private val _connectionState = MutableStateFlow<ConnectionState>(ConnectionState.Unavailable)
    override val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()

    private val lifecycleLock = Any()
    private var readerJob: Job? = null
    @Volatile private var activeSocket: Socket? = null

    override fun start() {
        synchronized(lifecycleLock) {
            if (readerJob?.isActive == true) return
            readerJob = scope.launch(dispatcher) { runLoop() }
        }
    }

    override fun stop() {
        val job: Job?
        val socket: Socket?
        synchronized(lifecycleLock) {
            job = readerJob
            readerJob = null
            socket = activeSocket
            activeSocket = null
        }
        runCatching { socket?.close() }
        job?.cancel()
        _bpm.value = null
        _connectionState.value = ConnectionState.Unavailable
    }

    private suspend fun runLoop() {
        var everConnected = false
        while (currentCoroutineContext().isActive) {
            val socket = Socket()
            try {
                socket.connect(InetSocketAddress(host, port), connectTimeoutMs)
                socket.soTimeout = readTimeoutMs
                activeSocket = socket

                val gotLiveSample = runSession(socket)
                if (gotLiveSample) everConnected = true
            } catch (_: Exception) {
                // Localhost bridge absent or restarted — expected when no companion server runs.
            } finally {
                if (activeSocket === socket) activeSocket = null
                runCatching { socket.close() }
                _bpm.value = null
                _connectionState.value = if (everConnected) {
                    ConnectionState.Disconnected
                } else {
                    ConnectionState.Unavailable
                }
            }
            delay(retryDelayMs)
        }
    }

    /**
     * Runs one TCP DirCon session: waits for `0x180D` to appear in `DiscoverServices`, enables
     * notifications on `0x2A37`, and streams BPM until the peer closes or cancels.
     */
    private suspend fun runSession(socket: Socket): Boolean {
        val input = socket.getInputStream()
        val output = socket.getOutputStream()
        var seq = 1
        var receivedLiveSample = false

        while (currentCoroutineContext().isActive && !socket.isClosed) {
            val discoverSeq = seq++ and 0xFF
            output.write(DirConWire.encodeDiscoverServices(discoverSeq))
            output.flush()

            val discoverReply = readMatchingReply(input, DirConWire.MSG_DISCOVER_SERVICES, discoverSeq)
                ?: return receivedLiveSample

            val hasHeartRateService = discoverReply.responseCode == DirConWire.RESPONSE_SUCCESS &&
                DirConWire.parseUuidList(discoverReply.payload).any { it == HEART_RATE_SERVICE_UUID }

            if (!hasHeartRateService) {
                _bpm.value = null
                _connectionState.value = if (receivedLiveSample) {
                    ConnectionState.Disconnected
                } else {
                    ConnectionState.Unavailable
                }
                delay(servicePollDelayMs)
                continue
            }

            val enableSeq = seq++ and 0xFF
            output.write(DirConWire.encodeEnableNotifications(enableSeq, HEART_RATE_MEASUREMENT_UUID, enabled = true))
            output.flush()

            val enableReply = readMatchingReply(input, DirConWire.MSG_ENABLE_NOTIFICATIONS, enableSeq)
                ?: return receivedLiveSample

            if (enableReply.responseCode != DirConWire.RESPONSE_SUCCESS) {
                delay(servicePollDelayMs)
                continue
            }

            var lastSampleMs = clockMs()

            while (currentCoroutineContext().isActive && !socket.isClosed) {
                val frame = try {
                    DirConWire.readFrame(input) ?: return receivedLiveSample
                } catch (_: SocketTimeoutException) {
                    val elapsed = clockMs() - lastSampleMs
                    if (elapsed >= staleTimeoutMs) {
                        _connectionState.value = if (receivedLiveSample) {
                            ConnectionState.Disconnected
                        } else {
                            ConnectionState.Unavailable
                        }
                        _bpm.value = null
                        // Re-check service discovery in case 0x180D was withdrawn without closing TCP.
                        break
                    }
                    continue
                }

                if (frame.messageId == DirConWire.MSG_UNSOLICITED_NOTIFICATION) {
                    val parsed = DirConWire.parseCharacteristicPayload(frame.payload)
                    if (parsed != null && parsed.first == HEART_RATE_MEASUREMENT_UUID) {
                        val bpm = runCatching { HeartRateParser.parse(parsed.second).bpm }.getOrNull()
                        if (bpm != null && bpm in MIN_VALID_BPM..MAX_VALID_BPM) {
                            lastSampleMs = clockMs()
                            receivedLiveSample = true
                            _bpm.value = bpm
                            _connectionState.value = ConnectionState.Connected
                        }
                    }
                }
            }
        }
        return receivedLiveSample
    }

    /**
     * Reads frames until the reply matching [expectedMsgId]/[expectedSeq] arrives, ignoring any
     * interleaved unsolicited notifications. Returns `null` on EOF or timeout.
     */
    private fun readMatchingReply(
        input: InputStream,
        expectedMsgId: Int,
        expectedSeq: Int,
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
        }
        return null
    }

    companion object {
        const val DEFAULT_HOST = "127.0.0.1"
        const val DEFAULT_PORT = 8081
        const val DEFAULT_CONNECT_TIMEOUT_MS = 1_500
        const val DEFAULT_READ_TIMEOUT_MS = 1_000
        const val DEFAULT_RETRY_DELAY_MS = 3_000L
        const val DEFAULT_SERVICE_POLL_DELAY_MS = 2_000L
        const val DEFAULT_STALE_TIMEOUT_MS = 5_000L

        private const val MIN_VALID_BPM = 25
        private const val MAX_VALID_BPM = 250
        private const val MAX_INTERLEAVED_FRAMES = 32

        val HEART_RATE_SERVICE_UUID: UUID = UUID.fromString("0000180d-0000-1000-8000-00805f9b34fb")
        val HEART_RATE_MEASUREMENT_UUID: UUID = UUID.fromString("00002a37-0000-1000-8000-00805f9b34fb")
    }
}

/**
 * Minimal framing codec for the public Wahoo Direct Connect (DirCon / `_wahoo-fitness-tnp._tcp`)
 * binary wire format: 6-byte big-endian header `[version, msgId, seq, responseCode, lenHi, lenLo]`
 * followed by `len` payload bytes.
 */
internal object DirConWire {
    const val PROTOCOL_VERSION = 1
    const val HEADER_LENGTH = 6
    const val UUID_LENGTH = 16
    const val MAX_PAYLOAD_LENGTH = 4096

    const val MSG_DISCOVER_SERVICES = 0x01
    const val MSG_ENABLE_NOTIFICATIONS = 0x05
    const val MSG_UNSOLICITED_NOTIFICATION = 0x06

    const val RESPONSE_SUCCESS = 0x00

    data class Frame(
        val version: Int,
        val messageId: Int,
        val sequenceNumber: Int,
        val responseCode: Int,
        val payload: ByteArray,
    )

    fun encodeFrame(
        messageId: Int,
        sequenceNumber: Int,
        responseCode: Int = RESPONSE_SUCCESS,
        payload: ByteArray = ByteArray(0),
    ): ByteArray {
        val out = ByteArray(HEADER_LENGTH + payload.size)
        out[0] = PROTOCOL_VERSION.toByte()
        out[1] = (messageId and 0xFF).toByte()
        out[2] = (sequenceNumber and 0xFF).toByte()
        out[3] = (responseCode and 0xFF).toByte()
        out[4] = ((payload.size ushr 8) and 0xFF).toByte()
        out[5] = (payload.size and 0xFF).toByte()
        payload.copyInto(out, HEADER_LENGTH)
        return out
    }

    fun encodeDiscoverServices(sequenceNumber: Int): ByteArray =
        encodeFrame(MSG_DISCOVER_SERVICES, sequenceNumber)

    fun encodeEnableNotifications(sequenceNumber: Int, characteristicUuid: UUID, enabled: Boolean): ByteArray {
        val payload = ByteArray(UUID_LENGTH + 1)
        writeUuid(characteristicUuid, payload, 0)
        payload[UUID_LENGTH] = if (enabled) 0x01 else 0x00
        return encodeFrame(MSG_ENABLE_NOTIFICATIONS, sequenceNumber, payload = payload)
    }

    fun encodeNotification(characteristicUuid: UUID, data: ByteArray): ByteArray {
        val payload = ByteArray(UUID_LENGTH + data.size)
        writeUuid(characteristicUuid, payload, 0)
        data.copyInto(payload, UUID_LENGTH)
        return encodeFrame(MSG_UNSOLICITED_NOTIFICATION, sequenceNumber = 0, payload = payload)
    }

    /** Reads one complete frame from [input], or returns `null` on clean EOF. */
    fun readFrame(input: InputStream): Frame? {
        val header = readExactly(input, HEADER_LENGTH) ?: return null
        val version = header[0].toInt() and 0xFF
        val messageId = header[1].toInt() and 0xFF
        val seq = header[2].toInt() and 0xFF
        val responseCode = header[3].toInt() and 0xFF
        val length = ((header[4].toInt() and 0xFF) shl 8) or (header[5].toInt() and 0xFF)
        if (length > MAX_PAYLOAD_LENGTH) throw EOFException("DirCon payload length $length exceeds cap")
        val payload = if (length == 0) ByteArray(0) else readExactly(input, length) ?: return null
        return Frame(version, messageId, seq, responseCode, payload)
    }

    fun parseUuidList(payload: ByteArray): List<UUID> {
        if (payload.isEmpty() || payload.size % UUID_LENGTH != 0) return emptyList()
        val count = payload.size / UUID_LENGTH
        return List(count) { i -> readUuid(payload, i * UUID_LENGTH) }
    }

    fun parseCharacteristicPayload(payload: ByteArray): Pair<UUID, ByteArray>? {
        if (payload.size < UUID_LENGTH) return null
        val uuid = readUuid(payload, 0)
        val data = payload.copyOfRange(UUID_LENGTH, payload.size)
        return uuid to data
    }

    fun writeUuid(uuid: UUID, dest: ByteArray, offset: Int) {
        val buf = ByteBuffer.wrap(dest, offset, UUID_LENGTH)
        buf.putLong(uuid.mostSignificantBits)
        buf.putLong(uuid.leastSignificantBits)
    }

    fun readUuid(bytes: ByteArray, offset: Int): UUID {
        val buf = ByteBuffer.wrap(bytes, offset, UUID_LENGTH)
        return UUID(buf.long, buf.long)
    }

    private fun readExactly(input: InputStream, count: Int): ByteArray? {
        val buf = ByteArray(count)
        var read = 0
        while (read < count) {
            val n = input.read(buf, read, count - read)
            if (n < 0) return null
            read += n
        }
        return buf
    }
}
