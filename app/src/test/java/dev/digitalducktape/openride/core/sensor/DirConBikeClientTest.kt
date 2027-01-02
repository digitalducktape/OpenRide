@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package dev.digitalducktape.openride.core.sensor

import dev.digitalducktape.openride.core.telemetry.BikeSensor
import dev.digitalducktape.openride.core.telemetry.BikeSensorState
import dev.digitalducktape.openride.core.telemetry.RecordingTelemetry
import dev.digitalducktape.openride.core.telemetry.SensorPath
import java.io.ByteArrayOutputStream
import java.net.ServerSocket
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DirConBikeClientTest {

    private fun encodeGrupettoBikeData(
        cadenceRpm: Int,
        resistance: Int,
        powerWatts: Int,
        speedMph: Double = pelotonSpeedMphFromPower(powerWatts.toDouble()),
        heartRate: Int? = null,
    ): ByteArray {
        val flags = 0x0004 or 0x0020 or 0x0040 or (if (heartRate != null) 0x0200 else 0)
        val speedVal = (speedMph * 1.60934 * 100).toInt()
        val cadenceVal = cadenceRpm * 2
        val base = byteArrayOf(
            (flags and 0xFF).toByte(), (flags shr 8).toByte(),
            (speedVal and 0xFF).toByte(), (speedVal shr 8).toByte(),
            (cadenceVal and 0xFF).toByte(), (cadenceVal shr 8).toByte(),
            (resistance and 0xFF).toByte(), (resistance shr 8).toByte(),
            (powerWatts and 0xFF).toByte(), (powerWatts shr 8).toByte(),
        )
        return if (heartRate != null) base + heartRate.toByte() else base
    }

    private fun encodeUuidList(vararg uuids: UUID): ByteArray {
        val out = ByteArray(uuids.size * DirConWire.UUID_LENGTH)
        uuids.forEachIndexed { idx, uuid -> DirConWire.writeUuid(uuid, out, idx * DirConWire.UUID_LENGTH) }
        return out
    }

    @Test
    fun streamsBikeMetricsAndHeartRateOverSingleTcpConnection(): Unit = runBlocking {
        val connections = AtomicInteger(0)
        val server = ServerSocket(0)
        val serverThread = thread(isDaemon = true) {
            runCatching {
                val socket = server.accept()
                connections.incrementAndGet()
                val input = socket.getInputStream()
                val output = socket.getOutputStream()
                while (!socket.isClosed) {
                    val frame = DirConWire.readFrame(input) ?: break
                    when (frame.messageId) {
                        DirConWire.MSG_DISCOVER_SERVICES -> {
                            output.write(
                                DirConWire.encodeFrame(
                                    DirConWire.MSG_DISCOVER_SERVICES,
                                    frame.sequenceNumber,
                                    payload = encodeUuidList(
                                        DirConWire.FTMS_SERVICE_UUID,
                                        DirConWire.HEART_RATE_SERVICE_UUID,
                                    ),
                                ),
                            )
                            output.flush()
                        }
                        DirConWire.MSG_ENABLE_NOTIFICATIONS -> {
                            val parsed = DirConWire.parseCharacteristicPayload(frame.payload)!!
                            output.write(
                                DirConWire.encodeFrame(
                                    DirConWire.MSG_ENABLE_NOTIFICATIONS,
                                    frame.sequenceNumber,
                                    payload = encodeUuidList(parsed.first),
                                ),
                            )
                            if (parsed.first == DirConWire.INDOOR_BIKE_DATA_UUID) {
                                output.write(
                                    DirConWire.encodeNotification(
                                        DirConWire.INDOOR_BIKE_DATA_UUID,
                                        encodeGrupettoBikeData(cadenceRpm = 88, resistance = 42, powerWatts = 175),
                                    ),
                                )
                            } else if (parsed.first == DirConWire.HEART_RATE_MEASUREMENT_UUID) {
                                output.write(
                                    DirConWire.encodeNotification(
                                        DirConWire.HEART_RATE_MEASUREMENT_UUID,
                                        byteArrayOf(0x00, 149.toByte()),
                                    ),
                                )
                            }
                            output.flush()
                        }
                    }
                }
                socket.close()
            }
        }

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val telemetry = RecordingTelemetry()
        val client = DirConBikeClient(
            scope = scope,
            telemetry = telemetry,
            port = server.localPort,
            readTimeoutMs = 200,
            initialRetryDelayMs = 50,
            bikeStaleTimeoutMs = 5_000,
            hrStaleTimeoutMs = 5_000,
        )

        try {
            client.start()
            withTimeout(5_000) {
                client.bike.connectionState.first { it == ConnectionState.Connected }
                client.heartRate.bpm.first { it == 149 }
            }
            assertEquals(1, connections.get())
            assertEquals(88, client.bike.metrics.value.cadenceRpm)
            assertEquals(42, client.bike.metrics.value.resistancePercent)
            assertEquals(175, client.bike.metrics.value.powerWatts)
            assertEquals(ConnectionState.Connected, client.heartRate.connectionState.value)
            assertEquals(DirConOfflineReason.NONE, client.offlineReason.value)
            assertEquals(listOf<Any>(BikeSensor(BikeSensorState.CONNECTED, SensorPath.DIRCON)), telemetry.events)
        } finally {
            client.stop()
            server.close()
            serverThread.join(1_000)
            scope.cancel()
        }
    }

    @Test
    fun prefers2A37OverEmbedded2AD2HeartRateOnce2A37Arrives(): Unit = runBlocking {
        val nowMs = AtomicLong(1_000L)
        val server = ServerSocket(0)
        val secondPhase = CountDownLatch(1)
        val serverThread = thread(isDaemon = true) {
            runCatching {
                val socket = server.accept()
                val input = socket.getInputStream()
                val output = socket.getOutputStream()
                var subscribedCount = 0
                while (!socket.isClosed && subscribedCount < 2) {
                    val frame = DirConWire.readFrame(input) ?: break
                    when (frame.messageId) {
                        DirConWire.MSG_DISCOVER_SERVICES -> {
                            output.write(
                                DirConWire.encodeFrame(
                                    DirConWire.MSG_DISCOVER_SERVICES,
                                    frame.sequenceNumber,
                                    payload = encodeUuidList(
                                        DirConWire.FTMS_SERVICE_UUID,
                                        DirConWire.HEART_RATE_SERVICE_UUID,
                                    ),
                                ),
                            )
                            output.flush()
                        }
                        DirConWire.MSG_ENABLE_NOTIFICATIONS -> {
                            val uuid = DirConWire.parseCharacteristicPayload(frame.payload)!!.first
                            output.write(
                                DirConWire.encodeFrame(
                                    DirConWire.MSG_ENABLE_NOTIFICATIONS,
                                    frame.sequenceNumber,
                                    payload = encodeUuidList(uuid),
                                ),
                            )
                            output.flush()
                            subscribedCount++
                        }
                    }
                }
                // 1) Before any 2A37 arrives, embedded 2AD2 HR is accepted as fallback.
                output.write(
                    DirConWire.encodeNotification(
                        DirConWire.INDOOR_BIKE_DATA_UUID,
                        encodeGrupettoBikeData(80, 40, 150, heartRate = 132),
                    ),
                )
                output.flush()
                secondPhase.await(5, TimeUnit.SECONDS)

                // 2) Once 2A37 arrives, embedded 2AD2 HR must not override or resurrect dropped 2A37.
                output.write(
                    DirConWire.encodeNotification(
                        DirConWire.HEART_RATE_MEASUREMENT_UUID,
                        byteArrayOf(0x00, 160.toByte()),
                    ),
                )
                output.write(
                    DirConWire.encodeNotification(
                        DirConWire.INDOOR_BIKE_DATA_UUID,
                        encodeGrupettoBikeData(82, 40, 155, heartRate = 132),
                    ),
                )
                output.flush()
                Thread.sleep(2_000)
                socket.close()
            }
        }

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val client = DirConBikeClient(
            scope = scope,
            port = server.localPort,
            readTimeoutMs = 150,
            initialRetryDelayMs = 50,
            clockMs = { nowMs.get() },
            bikeStaleTimeoutMs = 4_000,
            hrStaleTimeoutMs = 5_000,
            deadSocketTimeoutMs = 20_000,
        )

        try {
            client.start()
            withTimeout(5_000) {
                client.heartRate.bpm.first { it == 132 }
            }
            secondPhase.countDown()
            withTimeout(5_000) {
                client.heartRate.bpm.first { it == 160 }
            }
            // Wait for the subsequent 2AD2 (with 82 rpm & stale embedded HR 132) and verify HR stays 160.
            withTimeout(5_000) {
                client.bike.metrics.first { it.cadenceRpm == 82 }
            }
            assertEquals(160, client.heartRate.bpm.value)

            // Advance monotonic clock past HR stale timeout: HR clears to null and stays null.
            nowMs.addAndGet(6_000L)
            withTimeout(5_000) {
                client.heartRate.bpm.first { it == null }
            }
            assertEquals(ConnectionState.Disconnected, client.heartRate.connectionState.value)
        } finally {
            client.stop()
            server.close()
            serverThread.join(1_000)
            scope.cancel()
        }
    }

    @Test
    fun reportsNotInstalledAndUnreachableOfflineReasons(): Unit = runBlocking {
        // Bind then close to get an unused localhost port.
        val unusedPort = ServerSocket(0).use { it.localPort }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        val notInstalled = DirConBikeClient(
            scope = scope,
            isGrupettoInstalled = { false },
            port = unusedPort,
            connectTimeoutMs = 200,
            notInstalledRetryDelayMs = 10_000,
        )
        val unreachable = DirConBikeClient(
            scope = scope,
            isGrupettoInstalled = { true },
            port = unusedPort,
            connectTimeoutMs = 200,
            initialRetryDelayMs = 10_000,
        )

        try {
            notInstalled.start()
            unreachable.start()
            withTimeout(5_000) {
                notInstalled.offlineReason.first { it == DirConOfflineReason.GRUPETTO_NOT_INSTALLED }
                unreachable.offlineReason.first { it == DirConOfflineReason.GRUPETTO_UNREACHABLE }
            }
            assertEquals(ConnectionState.Unavailable, notInstalled.bike.connectionState.value)
            assertEquals(ConnectionState.Unavailable, unreachable.bike.connectionState.value)
        } finally {
            notInstalled.stop()
            unreachable.stop()
            scope.cancel()
        }
    }

    @Test
    fun closesSocketImmediatelyWhenWantedBecomesFalse(): Unit = runBlocking {
        val server = ServerSocket(0)
        val peerClosed = CountDownLatch(1)
        val serverThread = thread(isDaemon = true) {
            runCatching {
                val socket = server.accept()
                val input = socket.getInputStream()
                val output = socket.getOutputStream()
                while (!socket.isClosed) {
                    val frame = DirConWire.readFrame(input) ?: break
                    when (frame.messageId) {
                        DirConWire.MSG_DISCOVER_SERVICES -> {
                            output.write(
                                DirConWire.encodeFrame(
                                    DirConWire.MSG_DISCOVER_SERVICES,
                                    frame.sequenceNumber,
                                    payload = encodeUuidList(DirConWire.FTMS_SERVICE_UUID),
                                ),
                            )
                            output.flush()
                        }
                        DirConWire.MSG_ENABLE_NOTIFICATIONS -> {
                            val uuid = DirConWire.parseCharacteristicPayload(frame.payload)!!.first
                            output.write(
                                DirConWire.encodeFrame(
                                    DirConWire.MSG_ENABLE_NOTIFICATIONS,
                                    frame.sequenceNumber,
                                    payload = encodeUuidList(uuid),
                                ),
                            )
                            output.write(
                                DirConWire.encodeNotification(
                                    DirConWire.INDOOR_BIKE_DATA_UUID,
                                    encodeGrupettoBikeData(75, 35, 130),
                                ),
                            )
                            output.flush()
                        }
                    }
                }
                peerClosed.countDown()
                socket.close()
            }
        }

        val wanted = MutableStateFlow(true)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val client = DirConBikeClient(
            scope = scope,
            wanted = wanted,
            port = server.localPort,
            readTimeoutMs = 5_000, // Long blocking read; cancellation must still close socket immediately.
        )

        try {
            client.start()
            withTimeout(5_000) {
                client.bike.connectionState.first { it == ConnectionState.Connected }
            }
            wanted.value = false
            assertTrue("TCP socket should close promptly when unwanted", peerClosed.await(2, TimeUnit.SECONDS))
            withTimeout(2_000) {
                client.bike.connectionState.first { it == ConnectionState.Unavailable }
            }
        } finally {
            client.stop()
            server.close()
            serverThread.join(1_000)
            scope.cancel()
        }
    }

    @Test
    fun sensorLinkWantedWaitsGraceBeforeReleasingAndCancelsOnRide() = runTest {
        val fg = MutableStateFlow(true)
        val riding = MutableStateFlow(false)
        val observed = CopyOnWriteArrayList<Boolean>()
        val job = backgroundScope.launch {
            sensorLinkWanted(fg, riding, grace = 1_000.milliseconds).collect { observed.add(it) }
        }
        runCurrent()
        assertEquals(listOf(true), observed)

        // Brief backgrounding shorter than grace does not release.
        fg.value = false
        advanceTimeBy(500)
        runCurrent()
        assertEquals(listOf(true), observed)

        // Returning to foreground cancels the grace delay.
        fg.value = true
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(listOf(true), observed)

        // Staying backgrounded past grace releases.
        fg.value = false
        advanceTimeBy(1_001)
        runCurrent()
        assertEquals(listOf(true, false), observed)

        // Active ride keeps link wanted even in background.
        riding.value = true
        runCurrent()
        assertEquals(listOf(true, false, true), observed)

        job.cancel()
    }

    @Test
    fun rediscoversHeartRateServiceDynamicallyAndIgnoresContactLost(): Unit = runBlocking {
        val nowMs = AtomicLong(1_000L)
        val discoverCalls = AtomicInteger(0)
        val server = ServerSocket(0)
        val serverThread = thread(isDaemon = true) {
            runCatching {
                val socket = server.accept()
                val input = socket.getInputStream()
                val output = socket.getOutputStream()
                while (!socket.isClosed) {
                    val frame = DirConWire.readFrame(input) ?: break
                    when (frame.messageId) {
                        DirConWire.MSG_DISCOVER_SERVICES -> {
                            val call = discoverCalls.incrementAndGet()
                            val services = if (call == 1) {
                                encodeUuidList(DirConWire.FTMS_SERVICE_UUID)
                            } else {
                                encodeUuidList(DirConWire.FTMS_SERVICE_UUID, DirConWire.HEART_RATE_SERVICE_UUID)
                            }
                            output.write(
                                DirConWire.encodeFrame(
                                    DirConWire.MSG_DISCOVER_SERVICES,
                                    frame.sequenceNumber,
                                    payload = services,
                                ),
                            )
                            output.flush()
                        }
                        DirConWire.MSG_ENABLE_NOTIFICATIONS -> {
                            val uuid = DirConWire.parseCharacteristicPayload(frame.payload)!!.first
                            output.write(
                                DirConWire.encodeFrame(
                                    DirConWire.MSG_ENABLE_NOTIFICATIONS,
                                    frame.sequenceNumber,
                                    payload = encodeUuidList(uuid),
                                ),
                            )
                            if (uuid == DirConWire.INDOOR_BIKE_DATA_UUID) {
                                output.write(
                                    DirConWire.encodeNotification(
                                        DirConWire.INDOOR_BIKE_DATA_UUID,
                                        encodeGrupettoBikeData(85, 44, 165),
                                    ),
                                )
                            } else if (uuid == DirConWire.HEART_RATE_MEASUREMENT_UUID) {
                                // Contact supported (bit 2) + not detected (bit 1 clear) -> ignored
                                output.write(
                                    DirConWire.encodeNotification(
                                        DirConWire.HEART_RATE_MEASUREMENT_UUID,
                                        byteArrayOf(0x04, 120.toByte()),
                                    ),
                                )
                                // Contact supported + detected (0x06) -> accepted
                                output.write(
                                    DirConWire.encodeNotification(
                                        DirConWire.HEART_RATE_MEASUREMENT_UUID,
                                        byteArrayOf(0x06, 152.toByte()),
                                    ),
                                )
                            }
                            output.flush()
                        }
                    }
                }
                socket.close()
            }
        }

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val client = DirConBikeClient(
            scope = scope,
            port = server.localPort,
            readTimeoutMs = 100,
            hrRediscoverIntervalMs = 2_000,
            bikeStaleTimeoutMs = 20_000,
            deadSocketTimeoutMs = 60_000,
            clockMs = { nowMs.get() },
        )

        try {
            client.start()
            withTimeout(5_000) {
                client.bike.connectionState.first { it == ConnectionState.Connected }
            }
            assertNull(client.heartRate.bpm.value)

            // Advance past HR re-discovery interval so client probes DiscoverServices again.
            nowMs.addAndGet(2_500L)
            withTimeout(5_000) {
                client.heartRate.bpm.first { it == 152 }
            }
            assertTrue(discoverCalls.get() >= 2)
        } finally {
            client.stop()
            server.close()
            serverThread.join(1_000)
            scope.cancel()
        }
    }

    @Test
    fun marksBikeDisconnectedWhenStaleAndReconnectsOnDeadSocket(): Unit = runBlocking {
        val nowMs = AtomicLong(1_000L)
        val acceptCount = AtomicInteger(0)
        val server = ServerSocket(0)
        val serverThread = thread(isDaemon = true) {
            runCatching {
                repeat(2) {
                    val socket = server.accept()
                    val conn = acceptCount.incrementAndGet()
                    val input = socket.getInputStream()
                    val output = socket.getOutputStream()
                    while (!socket.isClosed) {
                        val frame = DirConWire.readFrame(input) ?: break
                        when (frame.messageId) {
                            DirConWire.MSG_DISCOVER_SERVICES -> {
                                output.write(
                                    DirConWire.encodeFrame(
                                        DirConWire.MSG_DISCOVER_SERVICES,
                                        frame.sequenceNumber,
                                        payload = encodeUuidList(DirConWire.FTMS_SERVICE_UUID),
                                    ),
                                )
                                output.flush()
                            }
                            DirConWire.MSG_ENABLE_NOTIFICATIONS -> {
                                val uuid = DirConWire.parseCharacteristicPayload(frame.payload)!!.first
                                output.write(
                                    DirConWire.encodeFrame(
                                        DirConWire.MSG_ENABLE_NOTIFICATIONS,
                                        frame.sequenceNumber,
                                        payload = encodeUuidList(uuid),
                                    ),
                                )
                                output.write(
                                    DirConWire.encodeNotification(
                                        DirConWire.INDOOR_BIKE_DATA_UUID,
                                        encodeGrupettoBikeData(if (conn == 1) 70 else 92, 40, if (conn == 1) 120 else 210),
                                    ),
                                )
                                output.flush()
                            }
                        }
                    }
                    socket.close()
                }
            }
        }

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val client = DirConBikeClient(
            scope = scope,
            port = server.localPort,
            readTimeoutMs = 100,
            initialRetryDelayMs = 50,
            bikeStaleTimeoutMs = 4_000,
            deadSocketTimeoutMs = 10_000,
            clockMs = { nowMs.get() },
        )

        try {
            client.start()
            withTimeout(5_000) {
                client.bike.metrics.first { it.powerWatts == 120 }
            }
            // Past bike stale timeout (4 s) -> Disconnected + BIKE_NO_DATA + cleared metrics
            nowMs.addAndGet(5_000L)
            withTimeout(5_000) {
                client.bike.connectionState.first { it == ConnectionState.Disconnected }
            }
            assertEquals(DirConOfflineReason.BIKE_NO_DATA, client.offlineReason.value)
            assertEquals(BikeMetrics.ZERO, client.bike.metrics.value)

            // Past dead-socket timeout (10 s) -> closes wedged socket and reconnects cleanly
            nowMs.addAndGet(6_000L)
            withTimeout(5_000) {
                client.bike.metrics.first { it.powerWatts == 210 }
            }
            assertEquals(ConnectionState.Connected, client.bike.connectionState.value)
            assertEquals(2, acceptCount.get())
        } finally {
            client.stop()
            server.close()
            serverThread.join(1_000)
            scope.cancel()
        }
    }

    @Test
    fun midFrameTimeoutThrowsEofInsteadOfDesyncingStream() {
        // First byte arrives, then second read throws SocketTimeoutException -> must raise EOFException.
        val partialStream = object : java.io.InputStream() {
            private var reads = 0
            override fun read(): Int {
                reads++
                return if (reads == 1) DirConWire.PROTOCOL_VERSION else throw java.net.SocketTimeoutException()
            }
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                throw java.net.SocketTimeoutException()
            }
        }
        val thrown = runCatching { DirConWire.readFrame(partialStream) }.exceptionOrNull()
        assertTrue("Expected EOFException on mid-frame timeout, got $thrown", thrown is java.io.EOFException)
    }
}
