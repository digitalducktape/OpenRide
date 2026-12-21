package dev.digitalducktape.openride.ui.ride

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HrZoneGaugeStageTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun `rawStage maps 90, 95, and 98 pct max HR boundaries with exact integer math`() {
        val maxHr = 184
        // 90% = 165.6 -> 166; 95% = 174.8 -> 175; 98% = 180.32 -> 181
        assertEquals(HrThermometerStage.Normal, HrThermometerStage.rawStage(null, maxHr))
        assertEquals(HrThermometerStage.Normal, HrThermometerStage.rawStage(0, maxHr))
        assertEquals(HrThermometerStage.Normal, HrThermometerStage.rawStage(-5, maxHr))
        assertEquals(HrThermometerStage.Normal, HrThermometerStage.rawStage(180, 0))
        assertEquals(HrThermometerStage.Normal, HrThermometerStage.rawStage(165, maxHr))
        assertEquals(HrThermometerStage.Warm, HrThermometerStage.rawStage(166, maxHr))
        assertEquals(HrThermometerStage.Warm, HrThermometerStage.rawStage(174, maxHr))
        assertEquals(HrThermometerStage.Hot, HrThermometerStage.rawStage(175, maxHr))
        assertEquals(HrThermometerStage.Hot, HrThermometerStage.rawStage(180, maxHr))
        assertEquals(HrThermometerStage.Redline, HrThermometerStage.rawStage(181, maxHr))
        assertEquals(HrThermometerStage.Redline, HrThermometerStage.rawStage(192, maxHr))
    }

    @Test
    fun `bufferedStage holds 3 bpm below each entry threshold and clears immediately on drop`() {
        val maxHr = 184 // entries: 166, 175, 181; holds: 163, 172, 178
        assertEquals(HrThermometerStage.Redline, HrThermometerStage.bufferedStage(HrThermometerStage.Redline, 178, maxHr))
        assertEquals(HrThermometerStage.Hot, HrThermometerStage.bufferedStage(HrThermometerStage.Redline, 177, maxHr))
        assertEquals(HrThermometerStage.Hot, HrThermometerStage.bufferedStage(HrThermometerStage.Hot, 172, maxHr))
        assertEquals(HrThermometerStage.Warm, HrThermometerStage.bufferedStage(HrThermometerStage.Hot, 171, maxHr))
        assertEquals(HrThermometerStage.Warm, HrThermometerStage.bufferedStage(HrThermometerStage.Warm, 163, maxHr))
        assertEquals(HrThermometerStage.Normal, HrThermometerStage.bufferedStage(HrThermometerStage.Warm, 162, maxHr))
        assertEquals(HrThermometerStage.Normal, HrThermometerStage.bufferedStage(HrThermometerStage.Redline, null, maxHr))
        assertEquals(HrThermometerStage.Normal, HrThermometerStage.bufferedStage(HrThermometerStage.Redline, 0, maxHr))
    }

    @Test
    fun `wobbling between lower stages during hold still demotes without resetting timer`() {
        var bpm by mutableIntStateOf(184)
        var latestStage = HrThermometerStage.Normal
        compose.setContent {
            latestStage = rememberHrThermometerStage(
                bpm = bpm,
                maxHeartRateBpm = 184,
                demoteHoldMs = 150L,
            )
        }
        compose.waitForIdle()
        assertEquals(HrThermometerStage.Redline, latestStage)

        // Drop below Redline hold (178) into Hot (175), wait 80ms, wobble to Warm (168), wait 120ms -> must demote to Warm!
        bpm = 175
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(80L)
        compose.waitForIdle()
        assertEquals(HrThermometerStage.Redline, latestStage)

        bpm = 168
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(120L)
        compose.waitForIdle()
        assertEquals(HrThermometerStage.Warm, latestStage)
    }
}
