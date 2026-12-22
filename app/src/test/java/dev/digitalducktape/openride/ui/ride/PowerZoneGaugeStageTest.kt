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
class PowerZoneGaugeStageTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun `rawStage maps 150, 180, and 195 pct FTP boundaries with exact integer math`() {
        val ftp = 200 // 150% = 300W, 180% = 360W, 195% = 390W
        assertEquals(PowerMatchStage.Normal, PowerMatchStage.rawStage(null, ftp))
        assertEquals(PowerMatchStage.Normal, PowerMatchStage.rawStage(0, ftp))
        assertEquals(PowerMatchStage.Normal, PowerMatchStage.rawStage(-10, ftp))
        assertEquals(PowerMatchStage.Normal, PowerMatchStage.rawStage(400, 0))
        assertEquals(PowerMatchStage.Normal, PowerMatchStage.rawStage(299, ftp))
        assertEquals(PowerMatchStage.Emerging, PowerMatchStage.rawStage(300, ftp))
        assertEquals(PowerMatchStage.Emerging, PowerMatchStage.rawStage(359, ftp))
        assertEquals(PowerMatchStage.Lit, PowerMatchStage.rawStage(360, ftp))
        assertEquals(PowerMatchStage.Lit, PowerMatchStage.rawStage(389, ftp))
        assertEquals(PowerMatchStage.Blaze, PowerMatchStage.rawStage(390, ftp))
        assertEquals(PowerMatchStage.Blaze, PowerMatchStage.rawStage(520, ftp))
    }

    @Test
    fun `bufferedStage holds hysteresis bands and clears immediately on sensor drop`() {
        val ftp = 200 // demote buffers: 187% = 374W, 172% = 344W, 145% = 290W
        assertEquals(PowerMatchStage.Blaze, PowerMatchStage.bufferedStage(PowerMatchStage.Blaze, 374, ftp))
        assertEquals(PowerMatchStage.Lit, PowerMatchStage.bufferedStage(PowerMatchStage.Blaze, 373, ftp))
        assertEquals(PowerMatchStage.Lit, PowerMatchStage.bufferedStage(PowerMatchStage.Lit, 344, ftp))
        assertEquals(PowerMatchStage.Emerging, PowerMatchStage.bufferedStage(PowerMatchStage.Lit, 343, ftp))
        assertEquals(PowerMatchStage.Emerging, PowerMatchStage.bufferedStage(PowerMatchStage.Emerging, 290, ftp))
        assertEquals(PowerMatchStage.Normal, PowerMatchStage.bufferedStage(PowerMatchStage.Emerging, 289, ftp))
        assertEquals(PowerMatchStage.Normal, PowerMatchStage.bufferedStage(PowerMatchStage.Blaze, null, ftp))
        assertEquals(PowerMatchStage.Normal, PowerMatchStage.bufferedStage(PowerMatchStage.Blaze, 0, ftp))
    }

    @Test
    fun `wobbling between lower stages during hold still demotes without resetting timer`() {
        var watts by mutableIntStateOf(420)
        var latestStage = PowerMatchStage.Normal
        compose.setContent {
            latestStage = rememberPowerMatchStage(
                powerWatts = watts,
                ftpWatts = 200,
                demoteHoldMs = 150L,
            )
        }
        compose.waitForIdle()
        assertEquals(PowerMatchStage.Blaze, latestStage)

        // Drop below Blaze hold (374W) into Lit (360W), wait 80ms, wobble to Emerging (330W), wait 120ms -> must demote to Emerging!
        watts = 360
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(80L)
        compose.waitForIdle()
        assertEquals(PowerMatchStage.Blaze, latestStage)

        watts = 330
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(120L)
        compose.waitForIdle()
        assertEquals(PowerMatchStage.Emerging, latestStage)
    }
}
