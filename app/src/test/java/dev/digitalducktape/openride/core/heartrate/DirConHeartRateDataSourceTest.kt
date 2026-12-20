package dev.digitalducktape.openride.core.heartrate

import dev.digitalducktape.openride.core.sensor.ConnectionState
import java.net.ServerSocket
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DirConHeartRateDataSourceTest {

    @Test
    fun `discovers 0x180D, enables 0x2A37 notifications, and streams UINT8 and UINT16 bpm`() = runBlocking {
        val server = ServerSocket(0)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val source = DirConHeartRateDataSource(
            scope = scope,
            host = "127.0.0.1",
            port = server.localPort,
            retryDelayMs = 50L,
            servicePollDelayMs = 50L,
            readTimeoutMs = 200,
        )

        val serverThread = thread(isDaemon = true) {
            server.accept().use { client ->
                val input = client.getInputStream()
                val output = client.getOutputStream()

                val discover = DirConWire.readFrame(input)!!
                assertEquals(DirConWire.MSG_DISCOVER_SERVICES, discover.messageId)
                val servicesPayload = ByteArray(DirConWire.UUID_LENGTH).also {
                    DirConWire.writeUuid(DirConHeartRateDataSource.HEART_RATE_SERVICE_UUID, it, 0)
                }
                output.write(
                    DirConWire.encodeFrame(
                        messageId = DirConWire.MSG_DISCOVER_SERVICES,
                        sequenceNumber = discover.sequenceNumber,
                        payload = servicesPayload,
                    ),
                )
                output.flush()

                val enable = DirConWire.readFrame(input)!!
                assertEquals(DirConWire.MSG_ENABLE_NOTIFICATIONS, enable.messageId)
                val enableParsed = DirConWire.parseCharacteristicPayload(enable.payload)!!
                assertEquals(DirConHeartRateDataSource.HEART_RATE_MEASUREMENT_UUID, enableParsed.first)
                assertEquals(1, enableParsed.second.size)
                assertEquals(1, enableParsed.second[0].toInt())
                output.write(
                    DirConWire.encodeFrame(
                        messageId = DirConWire.MSG_ENABLE_NOTIFICATIONS,
                        sequenceNumber = enable.sequenceNumber,
                        payload = enable.payload.copyOfRange(0, DirConWire.UUID_LENGTH),
                    ),
                )

                // UINT8 HR payload: [flags=0x00, bpm=146]
                output.write(
                    DirConWire.encodeNotification(
                        DirConHeartRateDataSource.HEART_RATE_MEASUREMENT_UUID,
                        byteArrayOf(0x00, 146.toByte()),
                    ),
                )
                // Out-of-range 0 BPM must be ignored.
                output.write(
                    DirConWire.encodeNotification(
                        DirConHeartRateDataSource.HEART_RATE_MEASUREMENT_UUID,
                        byteArrayOf(0x00, 0x00),
                    ),
                )
                // UINT16 HR payload: [flags=0x01, lo=174, hi=0]
                output.write(
                    DirConWire.encodeNotification(
                        DirConHeartRateDataSource.HEART_RATE_MEASUREMENT_UUID,
                        byteArrayOf(0x01, 174.toByte(), 0x00),
                    ),
                )
                output.flush()
                Thread.sleep(500)
            }
        }

        try {
            source.start()
            val bpm = withTimeout(3_000) { source.bpm.first { it == 174 } }
            assertEquals(174, bpm)
            assertEquals(ConnectionState.Connected, source.connectionState.value)
        } finally {
            source.stop()
            scope.cancel()
            server.close()
            serverThread.join(1_000)
        }
    }

    @Test
    fun `waits quietly when 0x180D is absent and picks up HR once server republishes it`() = runBlocking {
        val server = ServerSocket(0)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val attempts = AtomicInteger(0)
        val source = DirConHeartRateDataSource(
            scope = scope,
            host = "127.0.0.1",
            port = server.localPort,
            retryDelayMs = 50L,
            servicePollDelayMs = 50L,
            readTimeoutMs = 200,
        )

        val ftmsUuid = UUID.fromString("00001826-0000-1000-8000-00805f9b34fb")
        val serverThread = thread(isDaemon = true) {
            server.accept().use { client ->
                val input = client.getInputStream()
                val output = client.getOutputStream()

                // First discovery: only FTMS (Watch not connected yet).
                val d1 = DirConWire.readFrame(input)!!
                attempts.incrementAndGet()
                val ftmsOnly = ByteArray(DirConWire.UUID_LENGTH).also { DirConWire.writeUuid(ftmsUuid, it, 0) }
                output.write(DirConWire.encodeFrame(DirConWire.MSG_DISCOVER_SERVICES, d1.sequenceNumber, payload = ftmsOnly))
                output.flush()

                // Second discovery: FTMS + 0x180D (Watch connected).
                val d2 = DirConWire.readFrame(input)!!
                attempts.incrementAndGet()
                val both = ByteArray(DirConWire.UUID_LENGTH * 2).also {
                    DirConWire.writeUuid(ftmsUuid, it, 0)
                    DirConWire.writeUuid(DirConHeartRateDataSource.HEART_RATE_SERVICE_UUID, it, DirConWire.UUID_LENGTH)
                }
                output.write(DirConWire.encodeFrame(DirConWire.MSG_DISCOVER_SERVICES, d2.sequenceNumber, payload = both))
                output.flush()

                val enable = DirConWire.readFrame(input)!!
                output.write(
                    DirConWire.encodeFrame(
                        DirConWire.MSG_ENABLE_NOTIFICATIONS,
                        enable.sequenceNumber,
                        payload = enable.payload.copyOfRange(0, DirConWire.UUID_LENGTH),
                    ),
                )
                output.write(
                    DirConWire.encodeNotification(
                        DirConHeartRateDataSource.HEART_RATE_MEASUREMENT_UUID,
                        byteArrayOf(0x00, 132.toByte()),
                    ),
                )
                output.flush()
                Thread.sleep(500)
            }
        }

        try {
            source.start()
            val bpm = withTimeout(3_000) { source.bpm.first { it == 132 } }
            assertEquals(132, bpm)
            assertEquals(2, attempts.get())
        } finally {
            source.stop()
            scope.cancel()
            server.close()
            serverThread.join(1_000)
        }
    }

    @Test
    fun `clears stale bpm after staleTimeoutMs when notifications stop`() = runBlocking {
        val server = ServerSocket(0)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val fakeClock = AtomicLong(1_000L)
        val source = DirConHeartRateDataSource(
            scope = scope,
            host = "127.0.0.1",
            port = server.localPort,
            retryDelayMs = 50L,
            servicePollDelayMs = 50L,
            readTimeoutMs = 80,
            staleTimeoutMs = 5_000L,
            clockMs = { fakeClock.get() },
        )

        val serverThread = thread(isDaemon = true) {
            runCatching {
                server.accept().use { client ->
                    val input = client.getInputStream()
                    val output = client.getOutputStream()

                    val discover = DirConWire.readFrame(input)!!
                    val services = ByteArray(DirConWire.UUID_LENGTH).also {
                        DirConWire.writeUuid(DirConHeartRateDataSource.HEART_RATE_SERVICE_UUID, it, 0)
                    }
                    output.write(DirConWire.encodeFrame(DirConWire.MSG_DISCOVER_SERVICES, discover.sequenceNumber, payload = services))
                    output.flush()

                    val enable = DirConWire.readFrame(input)!!
                    output.write(
                        DirConWire.encodeFrame(
                            DirConWire.MSG_ENABLE_NOTIFICATIONS,
                            enable.sequenceNumber,
                            payload = enable.payload.copyOfRange(0, DirConWire.UUID_LENGTH),
                        ),
                    )
                    output.write(
                        DirConWire.encodeNotification(
                            DirConHeartRateDataSource.HEART_RATE_MEASUREMENT_UUID,
                            byteArrayOf(0x00, 155.toByte()),
                        ),
                    )
                    output.flush()

                    // Go silent after one sample; wait until client closes.
                    Thread.sleep(1_500)
                }
            }
        }

        try {
            source.start()
            withTimeout(3_000) { source.bpm.first { it == 155 } }
            assertEquals(ConnectionState.Connected, source.connectionState.value)

            // Advance past 5 s stale threshold.
            fakeClock.set(7_000L)
            withTimeout(3_000) { source.bpm.first { it == null } }
            withTimeout(3_000) { source.connectionState.first { it == ConnectionState.Disconnected } }
            assertNull(source.bpm.value)
            assertEquals(ConnectionState.Disconnected, source.connectionState.value)
        } finally {
            source.stop()
            scope.cancel()
            server.close()
            serverThread.join(1_000)
        }
    }
}
