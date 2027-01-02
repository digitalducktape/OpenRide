package dev.digitalducktape.openride.core.sensor

import java.io.EOFException
import java.io.InputStream
import java.nio.ByteBuffer
import java.util.UUID

/**
 * Framing codec for the public Wahoo Direct Connect (DirCon / `_wahoo-fitness-tnp._tcp`)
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

    val FTMS_SERVICE_UUID: UUID = UUID.fromString("00001826-0000-1000-8000-00805f9b34fb")
    val INDOOR_BIKE_DATA_UUID: UUID = UUID.fromString("00002ad2-0000-1000-8000-00805f9b34fb")
    val HEART_RATE_SERVICE_UUID: UUID = UUID.fromString("0000180d-0000-1000-8000-00805f9b34fb")
    val HEART_RATE_MEASUREMENT_UUID: UUID = UUID.fromString("00002a37-0000-1000-8000-00805f9b34fb")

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

    /**
     * Reads one complete frame from [input], or returns `null` on clean EOF.
     *
     * A [java.net.SocketTimeoutException] before the first header byte is propagated to the caller
     * as an idle read timeout (stream remains aligned). Any timeout after at least one byte of a
     * frame has been consumed throws [EOFException] so the caller reconnects instead of desyncing.
     */
    fun readFrame(input: InputStream): Frame? {
        val firstByte = input.read()
        if (firstByte < 0) return null
        val header = ByteArray(HEADER_LENGTH)
        header[0] = firstByte.toByte()
        if (!readRemainingStrict(input, header, 1, HEADER_LENGTH - 1)) return null
        val version = header[0].toInt() and 0xFF
        val messageId = header[1].toInt() and 0xFF
        val seq = header[2].toInt() and 0xFF
        val responseCode = header[3].toInt() and 0xFF
        val length = ((header[4].toInt() and 0xFF) shl 8) or (header[5].toInt() and 0xFF)
        if (length > MAX_PAYLOAD_LENGTH) throw EOFException("DirCon payload length $length exceeds cap")
        val payload = if (length == 0) {
            ByteArray(0)
        } else {
            ByteArray(length).also {
                if (!readRemainingStrict(input, it, 0, length)) return null
            }
        }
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

    private fun readRemainingStrict(input: InputStream, dest: ByteArray, offset: Int, count: Int): Boolean {
        var read = 0
        while (read < count) {
            val n = try {
                input.read(dest, offset + read, count - read)
            } catch (e: java.net.SocketTimeoutException) {
                throw EOFException("Timed out mid-frame after consuming partial DirCon frame").apply { initCause(e) }
            }
            if (n < 0) return false
            read += n
        }
        return true
    }
}
