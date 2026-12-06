package dev.digitalducktape.openride.core.units

import org.junit.Assert.assertEquals
import org.junit.Test

class UnitSystemTest {

    @Test
    fun `imperial shows miles and mph as they are`() {
        assertEquals(12.4, UnitSystem.Imperial.distance(12.4), 0.0)
        assertEquals(18.0, UnitSystem.Imperial.speed(18.0), 0.0)
        assertEquals(1.0, UnitSystem.Imperial.distanceFromMeters(1609.344), 1e-9)
    }

    @Test
    fun `metric turns miles into kilometres and mph into km per hour`() {
        assertEquals(1.609344, UnitSystem.Metric.distance(1.0), 1e-9)
        assertEquals(32.18688, UnitSystem.Metric.speed(20.0), 1e-9)
        assertEquals(5.0, UnitSystem.Metric.distanceFromMeters(5000.0), 1e-9)
    }

    @Test
    fun `each system names its units`() {
        assertEquals(listOf("mi", "mph", "lb"), UnitSystem.Imperial.let { listOf(it.distanceUnit, it.speedUnit, it.weightUnit) })
        assertEquals(listOf("km", "km/h", "kg"), UnitSystem.Metric.let { listOf(it.distanceUnit, it.speedUnit, it.weightUnit) })
    }

    @Test
    fun `weight shows to a tenth without a trailing zero`() {
        assertEquals("176.4", UnitSystem.Imperial.formatWeight(80.0))
        assertEquals("80", UnitSystem.Metric.formatWeight(80.0))
        assertEquals("83.9", UnitSystem.Metric.formatWeight(83.91452))
    }

    @Test
    fun `a typed weight is stored as kilograms`() {
        assertEquals(80.0, UnitSystem.Imperial.weightToKg(176.37), 0.01)
        assertEquals(72.5, UnitSystem.Metric.weightToKg(72.5), 0.0)
    }

    @Test
    fun `the store starts imperial and keeps the pick`() {
        val store = InMemoryUnitsSettings()
        assertEquals(UnitSystem.Imperial, store.system.value)
        store.set(UnitSystem.Metric)
        assertEquals(UnitSystem.Metric, store.system.value)
    }
}
