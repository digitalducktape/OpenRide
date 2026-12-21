package dev.digitalducktape.openride.ui.profile

import dev.digitalducktape.openride.core.ride.HeartRateZone
import dev.digitalducktape.openride.core.ride.HeartRateZoneRange
import dev.digitalducktape.openride.core.units.UnitSystem
import org.junit.Assert.assertEquals
import org.junit.Test

class ProfileEditorLabelsTest {

    @Test
    fun `the photo button offers a retake once there is a photo`() {
        assertEquals("Take photo", ProfileEditorLabels.photoAction(hasPhoto = false))
        assertEquals("Retake photo", ProfileEditorLabels.photoAction(hasPhoto = true))
    }

    @Test
    fun `colour swatches are named by their place in the row`() {
        assertEquals("Avatar color 1 of 8", ProfileEditorLabels.colorDescription(0, 8))
        assertEquals("Avatar color 8 of 8", ProfileEditorLabels.colorDescription(7, 8))
    }

    @Test
    fun `icon swatches are named by their emoji`() {
        assertEquals("Avatar icon 🚴", ProfileEditorLabels.emojiDescription("🚴"))
    }

    @Test
    fun `placeholders and HR helper copy follow estimate vs custom override`() {
        assertEquals("e.g. 165", ProfileEditorLabels.weightPlaceholder(UnitSystem.Imperial))
        assertEquals("e.g. 75", ProfileEditorLabels.weightPlaceholder(UnitSystem.Metric))
        assertEquals("e.g. 180", ProfileEditorLabels.maxHrPlaceholder(null))
        assertEquals("Auto", ProfileEditorLabels.maxHrPlaceholder(174))

        assertEquals(
            "Add a birth year or max HR to see your heart rate zones.",
            ProfileEditorLabels.hrZoneHelper(estimatedMaxHr = null, customMaxHr = null),
        )
        assertEquals(
            "Using an estimated max HR of 174 bpm. Enter yours if you know it.",
            ProfileEditorLabels.hrZoneHelper(estimatedMaxHr = 174, customMaxHr = null),
        )
        assertEquals(
            "Zones based on your max HR of 182 bpm.",
            ProfileEditorLabels.hrZoneHelper(estimatedMaxHr = 174, customMaxHr = 182),
        )
    }

    @Test
    fun `zone range labels and spoken descriptions format open-bottom, bounded, and open-ended zones`() {
        val z1 = HeartRateZoneRange(HeartRateZone.RECOVERY, minBpm = 0, maxBpm = 104)
        val z2 = HeartRateZoneRange(HeartRateZone.EASY, minBpm = 105, maxBpm = 121)
        val z5 = HeartRateZoneRange(HeartRateZone.PEAK, minBpm = 157, maxBpm = null)
        assertEquals("<105", ProfileEditorLabels.zoneRangeText(z1))
        assertEquals("105–121", ProfileEditorLabels.zoneRangeText(z2))
        assertEquals("157+", ProfileEditorLabels.zoneRangeText(z5))
        assertEquals("Zone 1, up to 104 bpm", ProfileEditorLabels.zoneRangeDescription(z1))
        assertEquals("Zone 2, 105 to 121 bpm", ProfileEditorLabels.zoneRangeDescription(z2))
        assertEquals("Zone 5, 157 bpm and up", ProfileEditorLabels.zoneRangeDescription(z5))
    }
}
