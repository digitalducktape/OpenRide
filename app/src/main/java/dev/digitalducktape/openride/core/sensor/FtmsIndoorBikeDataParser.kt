package dev.digitalducktape.openride.core.sensor

import kotlin.math.roundToInt

/**
 * Decoded Bluetooth SIG FTMS **Indoor Bike Data** (`0x2AD2`, FTMS specification §4.9) sample.
 *
 * Fields absent from the packet's flag mask are `null` (except [metrics], which derives speed from
 * power via [pelotonSpeedMphFromPower] if the packet omits Instantaneous Speed, and defaults
 * absent numeric fields to 0).
 */
data class FtmsIndoorBikeData(
    val metrics: BikeMetrics,
    val speedMph: Double?,
    val cadenceRpm: Int?,
    val resistancePercent: Int?,
    val powerWatts: Int?,
    val heartRateBpm: Int?,
)

/**
 * Decodes standard Bluetooth SIG FTMS Indoor Bike Data (`0x2AD2`) payloads.
 *
 * Follows the exact little-endian field order in FTMS §4.9 (bits 0..12; reserved bits 13..15 carry
 * no fields). Grupetto sends whole-number resistance levels (`0..100`) in the signed 16-bit
 * Resistance Level field when bit 5 is set. Malformed or truncated packets return `null` rather
 * than throwing into the socket reader.
 */
object FtmsIndoorBikeDataParser {
    private const val FLAG_MORE_DATA = 0x0001
    private const val FLAG_AVERAGE_SPEED = 0x0002
    private const val FLAG_INSTANTANEOUS_CADENCE = 0x0004
    private const val FLAG_AVERAGE_CADENCE = 0x0008
    private const val FLAG_TOTAL_DISTANCE = 0x0010
    private const val FLAG_RESISTANCE_LEVEL = 0x0020
    private const val FLAG_INSTANTANEOUS_POWER = 0x0040
    private const val FLAG_AVERAGE_POWER = 0x0080
    private const val FLAG_EXPENDED_ENERGY = 0x0100
    private const val FLAG_HEART_RATE = 0x0200
    private const val FLAG_METABOLIC_EQUIVALENT = 0x0400
    private const val FLAG_ELAPSED_TIME = 0x0800
    private const val FLAG_REMAINING_TIME = 0x1000

    private const val KM_PER_MILE = 1.60934
    private const val MIN_VALID_BPM = 25
    private const val MAX_VALID_BPM = 250

    /**
     * Parses a raw `0x2AD2` payload, returning `null` if truncated or if no cycling measurement
     * field (speed, cadence, resistance, or power) is present.
     */
    fun parse(bytes: ByteArray): FtmsIndoorBikeData? {
        if (bytes.size < 2) return null
        val flags = readUInt16LE(bytes, 0)
        var offset = 2

        var speedMph: Double? = null
        var cadenceRpm: Int? = null
        var resistancePercent: Int? = null
        var powerWatts: Int? = null
        var heartRateBpm: Int? = null

        // Bit 0 is inverted in FTMS §4.9: Instantaneous Speed is present when More Data is clear.
        if ((flags and FLAG_MORE_DATA) == 0) {
            if (offset + 2 > bytes.size) return null
            val rawSpeedHundredthsKmh = readUInt16LE(bytes, offset)
            offset += 2
            speedMph = (rawSpeedHundredthsKmh / 100.0 / KM_PER_MILE).coerceAtLeast(0.0)
        }

        if ((flags and FLAG_AVERAGE_SPEED) != 0) {
            if (offset + 2 > bytes.size) return null
            offset += 2
        }

        if ((flags and FLAG_INSTANTANEOUS_CADENCE) != 0) {
            if (offset + 2 > bytes.size) return null
            val rawHalfRpm = readUInt16LE(bytes, offset)
            offset += 2
            cadenceRpm = (rawHalfRpm / 2.0).roundToInt().coerceAtLeast(0)
        }

        if ((flags and FLAG_AVERAGE_CADENCE) != 0) {
            if (offset + 2 > bytes.size) return null
            offset += 2
        }

        if ((flags and FLAG_TOTAL_DISTANCE) != 0) {
            if (offset + 3 > bytes.size) return null
            offset += 3
        }

        if ((flags and FLAG_RESISTANCE_LEVEL) != 0) {
            if (offset + 2 > bytes.size) return null
            val rawResistance = readSInt16LE(bytes, offset)
            offset += 2
            resistancePercent = rawResistance.coerceIn(0, 100)
        }

        if ((flags and FLAG_INSTANTANEOUS_POWER) != 0) {
            if (offset + 2 > bytes.size) return null
            val rawWatts = readSInt16LE(bytes, offset)
            offset += 2
            powerWatts = rawWatts.coerceAtLeast(0)
        }

        if ((flags and FLAG_AVERAGE_POWER) != 0) {
            if (offset + 2 > bytes.size) return null
            offset += 2
        }

        if ((flags and FLAG_EXPENDED_ENERGY) != 0) {
            // Total Energy (uint16) + Energy per Hour (uint16) + Energy per Minute (uint8).
            if (offset + 5 > bytes.size) return null
            offset += 5
        }

        if ((flags and FLAG_HEART_RATE) != 0) {
            if (offset + 1 > bytes.size) return null
            val rawBpm = bytes[offset].toInt() and 0xFF
            offset += 1
            heartRateBpm = rawBpm.takeIf { it in MIN_VALID_BPM..MAX_VALID_BPM }
        }

        if ((flags and FLAG_METABOLIC_EQUIVALENT) != 0) {
            if (offset + 1 > bytes.size) return null
            offset += 1
        }

        if ((flags and FLAG_ELAPSED_TIME) != 0) {
            if (offset + 2 > bytes.size) return null
            offset += 2
        }

        if ((flags and FLAG_REMAINING_TIME) != 0) {
            if (offset + 2 > bytes.size) return null
            offset += 2
        }

        if (speedMph == null && cadenceRpm == null && resistancePercent == null && powerWatts == null) {
            return null
        }

        val watts = powerWatts ?: 0
        val resolvedSpeed = speedMph ?: pelotonSpeedMphFromPower(watts.toDouble())
        val metrics = BikeMetrics(
            cadenceRpm = cadenceRpm ?: 0,
            resistancePercent = resistancePercent ?: 0,
            powerWatts = watts,
            speedMph = resolvedSpeed,
        )
        return FtmsIndoorBikeData(
            metrics = metrics,
            speedMph = speedMph,
            cadenceRpm = cadenceRpm,
            resistancePercent = resistancePercent,
            powerWatts = powerWatts,
            heartRateBpm = heartRateBpm,
        )
    }

    private fun readUInt16LE(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xFF) or ((bytes[offset + 1].toInt() and 0xFF) shl 8)

    private fun readSInt16LE(bytes: ByteArray, offset: Int): Int =
        readUInt16LE(bytes, offset).toShort().toInt()
}
