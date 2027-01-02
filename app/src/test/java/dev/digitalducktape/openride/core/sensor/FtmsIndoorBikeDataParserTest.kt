package dev.digitalducktape.openride.core.sensor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class FtmsIndoorBikeDataParserTest {

    @Test
    fun parsesGrupettoPacketWithSpeedCadenceResistancePowerAndHr() {
        // Exact wire layout produced by Grupetto's FitnessMachineData.encode():
        // flags = cadence (0x04) | resistance (0x20) | power (0x40) | hr (0x200) = 0x0264 (bit 0 clear -> speed present)
        val speedVal = (18.5 * 1.60934 * 100).toInt() // 2977 -> 29.77 km/h -> ~18.50 mph
        val cadenceVal = 84 * 2 // 168 (0.5 rpm units)
        val resistanceVal = 45
        val powerVal = 192
        val hrVal = 154

        val payload = byteArrayOf(
            0x64, 0x02,
            (speedVal and 0xFF).toByte(), (speedVal shr 8).toByte(),
            (cadenceVal and 0xFF).toByte(), (cadenceVal shr 8).toByte(),
            (resistanceVal and 0xFF).toByte(), (resistanceVal shr 8).toByte(),
            (powerVal and 0xFF).toByte(), (powerVal shr 8).toByte(),
            hrVal.toByte(),
        )

        val parsed = FtmsIndoorBikeDataParser.parse(payload)
        assertNotNull(parsed)
        parsed!!
        assertEquals(84, parsed.cadenceRpm)
        assertEquals(45, parsed.resistancePercent)
        assertEquals(192, parsed.powerWatts)
        assertEquals(154, parsed.heartRateBpm)
        assertEquals(18.5, parsed.metrics.speedMph, 0.02)
        assertEquals(84, parsed.metrics.cadenceRpm)
        assertEquals(45, parsed.metrics.resistancePercent)
        assertEquals(192, parsed.metrics.powerWatts)
    }

    @Test
    fun parsesGrupettoPacketWithoutHr() {
        // flags = 0x0064 (speed, cadence, resistance, power; no HR)
        val payload = byteArrayOf(
            0x64, 0x00,
            0x00, 0x00, // speed 0
            0x00, 0x00, // cadence 0
            0x28, 0x00, // resistance 40
            0x00, 0x00, // power 0
        )

        val parsed = FtmsIndoorBikeDataParser.parse(payload)!!
        assertEquals(0, parsed.cadenceRpm)
        assertEquals(40, parsed.resistancePercent)
        assertEquals(0, parsed.powerWatts)
        assertNull(parsed.heartRateBpm)
        assertEquals(0.0, parsed.metrics.speedMph, 0.001)
    }

    @Test
    fun skipsIntermediateFtmsFieldsAndClampsSignedValues() {
        // flags = avgSpeed(0x02) | cadence(0x04) | avgCadence(0x08) | totalDist(0x10) |
        //         resistance(0x20) | power(0x40) | avgPower(0x80) | energy(0x100) | hr(0x200) |
        //         met(0x400) | elapsed(0x800) | remaining(0x1000) | reserved(0x8000)
        // bit 0 is CLEAR -> speed also present.
        val flags = 0x02 or 0x04 or 0x08 or 0x10 or 0x20 or 0x40 or 0x80 or 0x100 or 0x200 or 0x400 or 0x800 or 0x1000 or 0x8000
        val payload = byteArrayOf(
            (flags and 0xFF).toByte(), (flags shr 8).toByte(),
            0xD0.toByte(), 0x07, // speed: 2000 -> 20.00 km/h
            0x01, 0x02, // avg speed (skip)
            0xB5.toByte(), 0x00, // cadence: 181 -> 90.5 -> rounds to 91 rpm
            0x03, 0x04, // avg cadence (skip)
            0x10, 0x20, 0x30, // total distance uint24 (skip)
            0x78, 0x00, // resistance: 120 -> clamped to 100
            0xFB.toByte(), 0xFF.toByte(), // power: -5 -> clamped to 0
            0x05, 0x06, // avg power (skip)
            0x01, 0x02, 0x03, 0x04, 0x05, // expended energy 5 bytes (skip)
            0xA2.toByte(), // heart rate: 162 bpm
            0x07, // metabolic equivalent (skip)
            0x08, 0x09, // elapsed time (skip)
            0x0A, 0x0B, // remaining time (skip)
        )

        val parsed = FtmsIndoorBikeDataParser.parse(payload)!!
        assertEquals(91, parsed.cadenceRpm)
        assertEquals(100, parsed.resistancePercent)
        assertEquals(0, parsed.powerWatts)
        assertEquals(162, parsed.heartRateBpm)
        assertEquals(20.0 / 1.60934, parsed.metrics.speedMph, 0.01)
    }

    @Test
    fun derivesPelotonSpeedWhenMoreDataOmitsSpeed() {
        // flags = MoreData(0x01) | cadence(0x04) | power(0x40) = 0x0045
        val payload = byteArrayOf(
            0x45, 0x00,
            0xA0.toByte(), 0x00, // 80 rpm
            0x96.toByte(), 0x00, // 150 W
        )

        val parsed = FtmsIndoorBikeDataParser.parse(payload)!!
        assertNull(parsed.speedMph)
        assertNull(parsed.resistancePercent)
        assertEquals(80, parsed.cadenceRpm)
        assertEquals(150, parsed.powerWatts)
        assertEquals(pelotonSpeedMphFromPower(150.0), parsed.metrics.speedMph, 0.001)
    }

    @Test
    fun rejectsMalformedOrTruncatedPackets() {
        assertNull(FtmsIndoorBikeDataParser.parse(ByteArray(0)))
        assertNull(FtmsIndoorBikeDataParser.parse(byteArrayOf(0x00)))
        // Claims speed + cadence + resistance + power (needs 10 bytes), only 6 supplied
        assertNull(FtmsIndoorBikeDataParser.parse(byteArrayOf(0x64, 0x00, 0x00, 0x00, 0x00, 0x00)))
        // Only MoreData + HR (no cycling field at all)
        assertNull(FtmsIndoorBikeDataParser.parse(byteArrayOf(0x01, 0x02, 0x78)))
    }

    @Test
    fun rejectsOutOfRangeEmbeddedHeartRate() {
        val payload = byteArrayOf(
            0x64, 0x02,
            0x00, 0x00, // speed
            0xA0.toByte(), 0x00, // cadence 80
            0x20, 0x00, // resistance 32
            0x64, 0x00, // power 100
            0x00, // HR 0 -> ignored
        )
        val parsed = FtmsIndoorBikeDataParser.parse(payload)!!
        assertNull(parsed.heartRateBpm)
        assertEquals(100, parsed.powerWatts)
    }
}
