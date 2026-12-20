/*
 * The bike boards' request and reply formats, ported to Kotlin from AfferFree v0.3.0
 * (https://github.com/doudar/AfferFree: V1, V1Session, V1Status, Titan, BikeStatus).
 * Copyright (c) 2026 Anthony Doud, MIT License; the full text is in THIRD_PARTY_NOTICES.md.
 *
 * Only the requests that *read* were ported. Nothing here can move the Bike+ resistance motor,
 * write calibration or change the board's settings, and nothing should be added that can.
 */
package dev.digitalducktape.openride.core.sensor

import java.io.IOException
import java.nio.ByteBuffer
import kotlin.math.roundToInt

/** One decoded reading as the app's metrics; speed comes from power, as on every other path. */
private fun boardMetrics(rpm: Int, centiwatts: Int, resistance: Int): BikeMetrics {
    val watts = centiwatts / 100.0
    return BikeMetrics(
        cadenceRpm = rpm,
        resistancePercent = resistance,
        powerWatts = watts.roundToInt(),
        speedMph = pelotonSpeedMphFromPower(watts),
    )
}

private fun requireFrame(ok: Boolean, problem: String) {
    if (!ok) throw IOException("bad board reply: $problem")
}

/** The original Bike's sensor board (RB1V): a four-byte request per value, decimal replies. */
internal object OriginalBikeProtocol {
    enum class Query(val id: Int, private val digits: Int) {
        RPM(0x41, 3),
        POWER(0x44, 5),
        RESISTANCE(0x49, 3),
        ;

        /** The request as `SensorData` takes it: four hex bytes separated by commas. */
        val command: String = intArrayOf(0xF5, id, (0xF5 + id) and 0xFF, 0xF6).joinToString(",") { "%02X".format(it) }

        /** The decimal value in this query's own reply; throws [IOException] on anything else. */
        fun decode(frame: ByteArray): Int {
            validate(frame)
            requireFrame(frame.u8(0) == REPLY && frame.u8(1) == id, "not a reply to $name")
            val length = frame.u8(2)
            requireFrame(length == digits || (this == RESISTANCE && length == 4), "length $length for $name")
            // Least significant digit first.
            return (frame.size - 3 downTo 3).fold(0) { value, i ->
                val digit = frame[i] - '0'.code.toByte()
                requireFrame(digit in 0..9, "non-decimal $name")
                value * 10 + digit
            }
        }
    }

    /** Some boards answer the cadence request with cadence, resistance and power in one frame. */
    fun isCombined(frame: ByteArray): Boolean = frame.isNotEmpty() && frame.u8(0) == COMBINED

    fun decodeCombined(frame: ByteArray): BikeMetrics {
        validate(frame)
        requireFrame(frame.size == 11 && frame.u8(0) == COMBINED && frame.u8(1) == Query.RPM.id, "not a combined frame")
        val resistance = frame.u8(4)
        // The emergency brake (the knob pressed down) is reported as resistance 254.
        if (resistance == EMERGENCY_BRAKE) return boardMetrics(rpm = 0, centiwatts = 0, resistance = 100)
        return metrics(rpm = frame.u8(3), centiwatts = (frame.u8(5) * 256 + frame.u8(6)) * 100, resistance = resistance)
    }

    fun decodeSeparate(rpm: ByteArray, power: ByteArray, resistance: ByteArray): BikeMetrics =
        // Power arrives in tenths of a watt.
        metrics(Query.RPM.decode(rpm), Query.POWER.decode(power) * 10, Query.RESISTANCE.decode(resistance))

    /** The bytes of a `SensorData` reply such as `F1 41 03 30 30 30 C5 F6`. */
    fun parseHex(hex: String?): ByteArray {
        if (hex == null || hex == "TIME_OUT") throw IOException("no reply from the board (serial port busy?)")
        requireFrame(hex.length <= MAX_HEX_CHARS, "oversized")
        val fields = hex.trim().split(HEX_SEPARATOR)
        requireFrame(fields.size in 8..11, "${fields.size} bytes")
        return ByteArray(fields.size) { i ->
            val digits = fields[i].map { Character.digit(it, 16) }
            requireFrame(digits.size == 2 && digits.all { it >= 0 }, "not hex")
            (digits[0] * 16 + digits[1]).toByte()
        }
    }

    private fun metrics(rpm: Int, centiwatts: Int, resistance: Int): BikeMetrics {
        requireFrame(rpm in 0..199 && centiwatts in 0..200_000 && resistance in 0..100, "reading out of range")
        return boardMetrics(rpm, centiwatts, resistance)
    }

    private fun validate(frame: ByteArray) {
        val n = frame.size
        requireFrame(n >= 5 && n == frame.u8(2) + 5 && frame.u8(n - 1) == 0xF6, "length or terminator")
        val body = frame.take(n - 2)
        val check = if (isCombined(frame)) body.fold(0) { c, b -> c xor b.toInt() } else body.sumOf { it.toInt() }
        requireFrame(check.toByte() == frame[n - 2], "checksum")
    }

    private fun ByteArray.u8(i: Int): Int = this[i].toInt() and 0xFF

    private const val REPLY = 0xF1
    private const val COMBINED = 0xE1
    private const val EMERGENCY_BRAKE = 254
    private const val MAX_HEX_CHARS = 96
    private val HEX_SEPARATOR = Regex("[,\\s]+")
}

/** The Bike+ controller ("Titan", USB 317e:a005): a fixed 256-byte, big-endian status frame. */
internal object BikePlusProtocol {
    const val VENDOR_ID = 0x317E
    const val PRODUCT_ID = 0xA005
    const val BAUD = 115_200
    const val FRAME_SIZE = 256

    /** The only two requests OpenRide ever sends a Bike+: who are you, and what do you read. */
    val IDENTIFY: ByteArray get() = byteArrayOf(0xF5.toByte(), 0x00, 0x26, 0xF6.toByte())
    val READ_STATUS: ByteArray get() = byteArrayOf(0xF5.toByte(), 0x52, 0x59, 0xF6.toByte())

    /** Throws unless [reply] is a Bike+ controller in its normal (not bootloader) mode. */
    fun checkIdentity(reply: ByteArray) {
        requireFrame(reply.size == FRAME_SIZE, "identity length ${reply.size}")
        val b = ByteBuffer.wrap(reply)
        requireFrame(b.getInt(0) == IDENTITY_HEADER, "identity header")
        requireFrame(b.getInt(4) == STATUS_HEADER, "controller family")
        requireFrame(b.getInt(50) != BOOTLOADER, "controller in update mode")
    }

    fun decodeStatus(frame: ByteArray): BikeMetrics {
        requireFrame(frame.size == FRAME_SIZE, "status length ${frame.size}")
        val b = ByteBuffer.wrap(frame)
        requireFrame(b.getInt(0) == STATUS_HEADER, "status header")
        requireFrame(b.getInt(FRAME_SIZE - 4) == STATUS_TRAILER, "status trailer")
        return boardMetrics(
            rpm = b.getInt(32).coerceIn(0, 250),
            centiwatts = b.getInt(68).coerceIn(0, 250_000),
            resistance = b.getInt(36).coerceIn(0, 100),
        )
    }

    const val IDENTITY_HEADER = 0xDEADFEED.toInt()
    const val STATUS_HEADER = 0xDEADBEEF.toInt()
    const val STATUS_TRAILER = 0xCCDDEEFF.toInt()
    private const val BOOTLOADER = 0xF1FFF0F3.toInt()
}
