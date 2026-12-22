@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package dev.digitalducktape.openride.ui.ride

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.digitalducktape.openride.core.data.InMemoryDatabaseRule
import dev.digitalducktape.openride.core.data.Profile
import dev.digitalducktape.openride.core.data.ProfileRepository
import dev.digitalducktape.openride.core.data.RideRepository
import dev.digitalducktape.openride.core.data.RideSample
import dev.digitalducktape.openride.core.ride.FakeBikeDataSource
import dev.digitalducktape.openride.core.ride.HeartRateZone
import dev.digitalducktape.openride.core.ride.PowerZone
import dev.digitalducktape.openride.core.ride.RideSessionManager
import dev.digitalducktape.openride.core.telemetry.RideEntry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LiveEffortGraphTest {

    @get:Rule val database = InMemoryDatabaseRule()

    @Test
    fun `EffortGraphMetric cycles with and without heart rate`() {
        assertEquals(EffortGraphMetric.CADENCE, EffortGraphMetric.OUTPUT.next(includeHeartRate = true))
        assertEquals(EffortGraphMetric.RESISTANCE, EffortGraphMetric.CADENCE.next(includeHeartRate = true))
        assertEquals(EffortGraphMetric.HEART_RATE, EffortGraphMetric.RESISTANCE.next(includeHeartRate = true))
        assertEquals(EffortGraphMetric.OUTPUT, EffortGraphMetric.HEART_RATE.next(includeHeartRate = true))

        assertEquals(EffortGraphMetric.OUTPUT, EffortGraphMetric.RESISTANCE.next(includeHeartRate = false))
        assertEquals(EffortGraphMetric.OUTPUT, EffortGraphMetric.HEART_RATE.next(includeHeartRate = false))
    }

    @Test
    fun `EffortGraphMetric extracts each series and preserves null heart rate`() {
        val sample = RideSample(rideId = 1, tSec = 10, cadence = 88, resistance = 46, power = 215, heartRateBpm = 154)
        assertEquals(215, EffortGraphMetric.OUTPUT.extract(sample))
        assertEquals(88, EffortGraphMetric.CADENCE.extract(sample))
        assertEquals(46, EffortGraphMetric.RESISTANCE.extract(sample))
        assertEquals(154, EffortGraphMetric.HEART_RATE.extract(sample))

        val noHr = sample.copy(heartRateBpm = null)
        assertNull(EffortGraphMetric.HEART_RATE.extract(noHr))
    }

    @Test
    fun `smoothSeries handles empty, single, and multi-point inputs`() {
        assertEquals(emptyList<Float>(), EffortGraphMath.smoothSeries(emptyList()))
        assertEquals(listOf(120f), EffortGraphMath.smoothSeries(listOf(120)))
        assertEquals(
            listOf(105f, 120f, 135f),
            EffortGraphMath.smoothSeries(listOf(100, 120, 140)),
        )
    }

    @Test
    fun `yBounds respects minimum ceilings, FTP headroom, and heart-rate zoom floor`() {
        val (outMin, outMax) = EffortGraphMath.yBounds(EffortGraphMetric.OUTPUT, listOf(80, 110), ftp = null)
        assertEquals(0f, outMin, 0.01f)
        assertEquals(250f, outMax, 0.01f)

        val (_, ftpMax) = EffortGraphMath.yBounds(EffortGraphMetric.OUTPUT, listOf(100, 150), ftp = 240)
        assertEquals(300f, ftpMax, 0.01f)

        val (hrMin, hrMax) = EffortGraphMath.yBounds(EffortGraphMetric.HEART_RATE, listOf(130, 165), ftp = null)
        assertEquals(115f, hrMin, 0.01f)
        assertEquals(190f, hrMax, 0.01f)

        val (lowHrMin, _) = EffortGraphMath.yBounds(EffortGraphMetric.HEART_RATE, listOf(55, 70), ftp = null)
        assertEquals(60f, lowHrMin, 0.01f)
    }

    @Test
    fun `headerLabel shows live zone suffix when active and clean metric label otherwise`() {
        assertEquals("OUTPUT · Z5", EffortGraphMath.headerLabel(EffortGraphMetric.OUTPUT, PowerZone.VO2_MAX))
        assertEquals("OUTPUT", EffortGraphMath.headerLabel(EffortGraphMetric.OUTPUT, null))
        assertEquals("CADENCE", EffortGraphMath.headerLabel(EffortGraphMetric.CADENCE, PowerZone.VO2_MAX))
        assertEquals("RESISTANCE", EffortGraphMath.headerLabel(EffortGraphMetric.RESISTANCE, null))
        assertEquals("HR", EffortGraphMath.headerLabel(EffortGraphMetric.HEART_RATE, null))
        assertEquals("HR · Z2", EffortGraphMath.headerLabel(EffortGraphMetric.HEART_RATE, null, heartRateZone = HeartRateZone.EASY))
        assertEquals("MAX --", EffortGraphMath.peakLabel(emptyList()))
        assertEquals("MAX 245", EffortGraphMath.peakLabel(listOf(120, 245, 190)))
    }

    @Test
    fun `PowerZone positionInGauge maps Coggan boundaries across 7 segments and detects Z7 peg`() {
        val ftp = 200
        assertNull(PowerZone.positionInGauge(null, ftp))
        assertNull(PowerZone.positionInGauge(150, null))
        assertEquals(0f, PowerZone.positionInGauge(0, ftp)!!, 0.001f)
        assertEquals(1f / 7f, PowerZone.positionInGauge(110, ftp)!!, 0.002f)  // 55% -> Z2 start
        assertEquals(2f / 7f, PowerZone.positionInGauge(150, ftp)!!, 0.002f)  // 75% -> Z3 start
        assertEquals(3f / 7f, PowerZone.positionInGauge(180, ftp)!!, 0.002f)  // 90% -> Z4 start
        assertEquals(4f / 7f, PowerZone.positionInGauge(210, ftp)!!, 0.002f)  // 105% -> Z5 start
        assertEquals(5f / 7f, PowerZone.positionInGauge(240, ftp)!!, 0.002f)  // 120% -> Z6 start
        assertEquals(6f / 7f, PowerZone.positionInGauge(300, ftp)!!, 0.002f)  // 150% -> Z7 start
        assertEquals(1f, PowerZone.positionInGauge(400, ftp)!!, 0.001f)       // 200% -> pegged
        assertEquals(1f, PowerZone.positionInGauge(520, ftp)!!, 0.001f)       // >200% -> clamped
        assertTrue(!PowerZone.isPeggedInZ7(399, ftp))
        assertTrue(PowerZone.isPeggedInZ7(400, ftp))
    }

    @Test
    fun `RideSessionManager keeps recentSamples bounded to 150 s and preserves across pause`() = runTest {
        val rideRepo = RideRepository(database.db, database.db.rideDao())
        val profileRepo = ProfileRepository(database.db.profileDao())
        val profileId = profileRepo.createProfile(
            Profile(name = "Jim", avatarEmoji = "🚴", avatarColor = 0xFF00AAFF.toInt(), weightKg = null, ftp = 200),
        )
        val bike = FakeBikeDataSource()
        val hr = MutableStateFlow<Int?>(142)
        val manager = RideSessionManager(
            bikeDataSource = bike,
            rideRepository = rideRepo,
            scope = backgroundScope,
            heartRateBpm = hr,
            autoPauseThresholdSec = 0,
        )

        bike.setMetrics(cadenceRpm = 80, resistancePercent = 42, powerWatts = 185, speedMph = 18.0)
        assertTrue(manager.start(profileId = profileId, entry = RideEntry.CLASSES, route = false))

        advanceTimeBy(165_000L)
        runCurrent()

        val recent = manager.recentSamples.value
        assertEquals(RideSessionManager.RECENT_SAMPLE_WINDOW_SEC, recent.size)
        assertEquals(15, recent.first().tSec)
        assertEquals(164, recent.last().tSec)
        assertEquals(185, recent.last().power)
        assertEquals(142, recent.last().heartRateBpm)

        manager.pause()
        assertEquals(RideSessionManager.RECENT_SAMPLE_WINDOW_SEC, manager.recentSamples.value.size)

        manager.stop()
        manager.reset()
        assertTrue(manager.recentSamples.value.isEmpty())
    }
}
