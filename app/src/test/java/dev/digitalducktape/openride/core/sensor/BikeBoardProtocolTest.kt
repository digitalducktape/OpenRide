package dev.digitalducktape.openride.core.sensor

import java.io.IOException
import java.nio.ByteBuffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** The board formats behind the built-in reader ([DirectBikeDataSource]). */
class BikeBoardProtocolTest {
    private val v1 = OriginalBikeProtocol

    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }

    /** A well-formed reply to [query] carrying [digits], which go out least significant first. */
    private fun reply(query: OriginalBikeProtocol.Query, digits: String): ByteArray {
        val body = bytes(0xF1, query.id, digits.length) + digits.reversed().toByteArray()
        return body + bytes(body.sumOf { it.toInt() } and 0xFF, 0xF6)
    }

    private fun combined(rpm: Int, resistance: Int, watts: Int): ByteArray {
        val body = bytes(0xE1, 0x41, 6, rpm, resistance, watts / 256, watts % 256, 0, 0)
        return body + bytes(body.fold(0) { c, b -> c xor b.toInt() } and 0xFF, 0xF6)
    }

    @Test
    fun `commands are the four-byte requests a real bike answered`() {
        assertEquals("F5,41,36,F6", OriginalBikeProtocol.Query.RPM.command)
        assertEquals("F5,44,39,F6", OriginalBikeProtocol.Query.POWER.command)
        assertEquals("F5,49,3E,F6", OriginalBikeProtocol.Query.RESISTANCE.command)
    }

    @Test
    fun `decodes the replies captured from an RB1VQ standing still`() {
        // 2026-12-19, SensorData 2.8.3585: 0 rpm, 0 W, resistance 12 on the app at the time.
        val metrics = v1.decodeSeparate(
            rpm = v1.parseHex("F1 41 03 30 30 30 C5 F6 "),
            power = v1.parseHex("F1 44 05 30 30 30 30 30 2A F6 "),
            resistance = v1.parseHex("F1 49 03 32 31 30 D0 F6 "),
        )
        assertEquals(BikeMetrics(cadenceRpm = 0, resistancePercent = 12, powerWatts = 0, speedMph = 0.0), metrics)
    }

    @Test
    fun `decodes a ride - digits are least significant first and power is in tenths of a watt`() {
        val metrics = v1.decodeSeparate(
            rpm = reply(OriginalBikeProtocol.Query.RPM, "085"),
            power = reply(OriginalBikeProtocol.Query.POWER, "01534"),
            resistance = reply(OriginalBikeProtocol.Query.RESISTANCE, "0042"),
        )
        assertEquals(85, metrics.cadenceRpm)
        assertEquals(153, metrics.powerWatts)
        assertEquals(42, metrics.resistancePercent)
        assertEquals(pelotonSpeedMphFromPower(153.4), metrics.speedMph, 1e-9)
    }

    @Test
    fun `decodes a combined frame, and the emergency brake as a full stop`() {
        val frame = combined(rpm = 90, resistance = 45, watts = 300)
        assertTrue(v1.isCombined(frame))
        val metrics = v1.decodeCombined(frame)
        assertEquals(Triple(90, 45, 300), Triple(metrics.cadenceRpm, metrics.resistancePercent, metrics.powerWatts))

        val braked = v1.decodeCombined(combined(rpm = 60, resistance = 254, watts = 120))
        assertEquals(BikeMetrics(cadenceRpm = 0, resistancePercent = 100, powerWatts = 0, speedMph = 0.0), braked)
    }

    @Test
    fun `refuses anything that isn't a whole, intact reply`() {
        fun refused(block: () -> Unit) = assertThrows(IOException::class.java) { block() }
        val rpm = OriginalBikeProtocol.Query.RPM
        refused { v1.parseHex(null) }
        refused { v1.parseHex("TIME_OUT") }
        refused { v1.parseHex("F1 41 03 30") }
        refused { v1.parseHex("F1 41 03 30 30 ZZ C5 F6") }
        refused { v1.parseHex("F1 41 03 30 30 +1 C5 F6") }
        refused { rpm.decode(v1.parseHex("F1 41 03 30 30 30 C6 F6")) } // checksum
        refused { rpm.decode(reply(OriginalBikeProtocol.Query.RESISTANCE, "012")) } // another value's reply
        refused { v1.decodeCombined(combined(rpm = 250, resistance = 10, watts = 10)) } // impossible cadence
    }

    private fun frame(fill: ByteBuffer.() -> Unit): ByteArray = ByteBuffer.allocate(256).apply(fill).array()

    private fun status(rpm: Int, resistance: Int, centiwatts: Int) = frame {
        putInt(0, BikePlusProtocol.STATUS_HEADER)
        putInt(32, rpm)
        putInt(36, resistance)
        putInt(68, centiwatts)
        putInt(252, BikePlusProtocol.STATUS_TRAILER)
    }

    @Test
    fun `Bike+ is only ever asked to identify itself and to report`() {
        assertArrayEquals(bytes(0xF5, 0x00, 0x26, 0xF6), BikePlusProtocol.IDENTIFY)
        assertArrayEquals(bytes(0xF5, 0x52, 0x59, 0xF6), BikePlusProtocol.READ_STATUS)
    }

    @Test
    fun `decodes a Bike+ status frame`() {
        val metrics = BikePlusProtocol.decodeStatus(status(rpm = 88, resistance = 51, centiwatts = 20_460))
        assertEquals(Triple(88, 51, 205), Triple(metrics.cadenceRpm, metrics.resistancePercent, metrics.powerWatts))
    }

    @Test
    fun `refuses a damaged Bike+ frame and any other controller`() {
        fun refused(block: () -> Unit) = assertThrows(IOException::class.java) { block() }
        refused { BikePlusProtocol.decodeStatus(status(80, 40, 100).also { it[255] = 0 }) }
        refused { BikePlusProtocol.decodeStatus(ByteArray(255)) }

        val identity = frame {
            putInt(0, BikePlusProtocol.IDENTITY_HEADER)
            putInt(4, BikePlusProtocol.STATUS_HEADER)
        }
        BikePlusProtocol.checkIdentity(identity)
        refused { BikePlusProtocol.checkIdentity(status(0, 0, 0)) }
        refused { BikePlusProtocol.checkIdentity(identity.also { ByteBuffer.wrap(it).putInt(50, 0xF1FFF0F3.toInt()) }) }
    }

    @Test
    fun `only original Bike models are read through SensorData`() {
        listOf("PLTN-RB1VQ", "RB1V", "PLTN-RB1VO-2", "pltn-rb1vq").forEach { model ->
            assertEquals(model, model != "RB1V", SensorDataLink.isOriginalBike(model))
        }
        listOf(null, "", "PLTN-TTR01", "PLTN-RTR01", "Pixel 8", "PLTN-RB1VQX").forEach { model ->
            assertEquals("$model", false, SensorDataLink.isOriginalBike(model))
        }
    }

    @Test
    fun `a newer tablet is a regular Bike only when Peloton's setting or its own service says so`() {
        fun regular(model: String?, platform: String?, readsBikes: Boolean = false, device: String? = null) =
            SensorDataLink.isOriginalBikeOnNewTablet(model, device, { platform }, { readsBikes })

        assertEquals(true, regular("G700", "v1"))
        assertEquals(true, regular("PLTN-ATR01", " V1 "))
        assertEquals(true, regular("PLTN-RTR01", "v1", device = "g700"))
        // Nothing set: only if the tablet's own service offers to read a bike.
        assertEquals(true, regular("G700", null, readsBikes = true))
        assertEquals(false, regular("G700", " "))
        // A Bike+ or another machine on the same tablet, whatever the service offers.
        listOf("titan", "tread", "row", "v2").forEach { assertEquals(it, false, regular("G700", it, readsBikes = true)) }
        // Other tablets keep the path they had.
        listOf(null, "", "PLTN-RB1VQ", "PLTN-TTR01", "Pixel 8").forEach {
            assertEquals("$it", false, regular(it, "v1", readsBikes = true, device = "topaz"))
        }
    }

    @Test
    fun `the tablet's second platform setting counts only when the first is blank or withheld`() {
        fun platform(first: () -> String?, second: () -> String?) = SensorDataLink.platform { key ->
            if (key == "peloton_platform") first() else second().also { assertEquals("peloton_platform_variant", key) }
        }
        fun withheld(): String? = throw SecurityException("not for this app")

        assertEquals("v1", platform({ "v1" }, { null }))
        assertEquals("v1", platform({ null }, { "v1" }))
        assertEquals("v1", platform({ " " }, { "v1" }))
        assertEquals("v1", platform(::withheld) { "v1" })
        // The other setting can't turn a known bike into something else, or a Bike+ into a Bike.
        assertEquals("v1", platform({ "v1" }, { "titan" }))
        assertEquals("titan", platform({ "titan" }, { "v1" }))
        // Neither can be read: the same as nothing set, never a crash.
        assertEquals(null, platform(::withheld, ::withheld))
    }
}
