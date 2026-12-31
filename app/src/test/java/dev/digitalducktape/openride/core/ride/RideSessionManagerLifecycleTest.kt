@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package dev.digitalducktape.openride.core.ride

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.digitalducktape.openride.core.data.InMemoryDatabaseRule
import dev.digitalducktape.openride.core.data.Profile
import dev.digitalducktape.openride.core.data.ProfileRepository
import dev.digitalducktape.openride.core.data.RideRepository
import dev.digitalducktape.openride.core.telemetry.DiscardReason
import dev.digitalducktape.openride.core.telemetry.RideEntry
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RideSessionManagerLifecycleTest {

    @get:Rule val database = InMemoryDatabaseRule()
    private val db get() = database.db
    private lateinit var rideRepository: RideRepository
    private var profileId: Long = 0L
    private lateinit var fakeBikeDataSource: FakeBikeDataSource

    @Before
    fun setUp() = runTest {
        rideRepository = RideRepository(db, db.rideDao())
        profileId = ProfileRepository(db.profileDao()).createProfile(
            Profile(name = "Jim", avatarEmoji = "🚴", avatarColor = 0xFF00AAFF.toInt(), weightKg = 80.0, ftp = 220),
        )
        fakeBikeDataSource = FakeBikeDataSource()
    }

    @Test
    fun `emits ACTIVE, PAUSED, ACTIVE, FINISHED with consistent rideId and handles auto-pause transitions`() = runTest {
        val events = mutableListOf<Pair<RideLifecycleSignal, Int>>()
        val manager = RideSessionManager(
            bikeDataSource = fakeBikeDataSource,
            rideRepository = rideRepository,
            scope = backgroundScope,
            onLifecycleEvent = { signal, rideId -> events += signal to rideId },
            epochMillisProvider = { 1_700_000_000_000L },
        )

        fakeBikeDataSource.setMetrics(cadenceRpm = 85, resistancePercent = 40, powerWatts = 160, speedMph = 18.0)
        assertTrue(manager.start(profileId, entry = RideEntry.HOME_QUICK_START, route = false))
        advanceTimeBy(3_000)
        runCurrent()

        // Freewheel auto-pause must NOT emit a manual PAUSED lifecycle signal
        fakeBikeDataSource.setMetrics(cadenceRpm = 0, resistancePercent = 40, powerWatts = 0, speedMph = 0.0)
        advanceTimeBy(5_000)
        runCurrent()
        assertTrue(manager.autoPaused.value)
        assertEquals(listOf(RideLifecycleSignal.ACTIVE to 1_700_000_000), events)

        // Manual resume from auto-pause should not emit a duplicate ACTIVE
        manager.resume()
        assertEquals(listOf(RideLifecycleSignal.ACTIVE to 1_700_000_000), events)

        // Auto-pause upgraded to manual pause() MUST emit PAUSED, and subsequent resume() MUST emit ACTIVE
        fakeBikeDataSource.setMetrics(cadenceRpm = 85, resistancePercent = 40, powerWatts = 160, speedMph = 18.0)
        advanceTimeBy(2_000)
        runCurrent()
        fakeBikeDataSource.setMetrics(cadenceRpm = 0, resistancePercent = 40, powerWatts = 0, speedMph = 0.0)
        advanceTimeBy(5_000)
        runCurrent()
        assertTrue(manager.autoPaused.value)
        manager.pause()
        manager.resume()

        // Finish from active, and confirm discard() after stop() emits nothing
        val saved = manager.stop()
        assertNotNull(saved)
        manager.discard(DiscardReason.TOO_SHORT)

        assertEquals(
            listOf(
                RideLifecycleSignal.ACTIVE to 1_700_000_000,
                RideLifecycleSignal.PAUSED to 1_700_000_000,
                RideLifecycleSignal.ACTIVE to 1_700_000_000,
                RideLifecycleSignal.FINISHED to 1_700_000_000,
            ),
            events,
        )
    }

    @Test
    fun `emits DISCARDED, ignores idle discard, isolates sink failures, and gives distinct rideIds`() = runTest {
        val events = mutableListOf<Pair<RideLifecycleSignal, Int>>()
        val manager = RideSessionManager(
            bikeDataSource = fakeBikeDataSource,
            rideRepository = rideRepository,
            scope = backgroundScope,
            onLifecycleEvent = { signal, rideId ->
                events += signal to rideId
                if (signal == RideLifecycleSignal.DISCARDED) throw RuntimeException("boom")
            },
            epochMillisProvider = { 1_700_000_123_000L },
        )

        // Idle discard is a no-op
        manager.discard(DiscardReason.TOO_SHORT)
        assertTrue(events.isEmpty())

        assertTrue(manager.start(profileId, entry = RideEntry.HOME_QUICK_START, route = false))
        manager.discard(DiscardReason.TOO_SHORT)
        assertEquals(RideSessionState.Idle, manager.state.value)

        // Second ride starting in the same wall-clock second gets a distinct rideId
        assertTrue(manager.start(profileId, entry = RideEntry.HOME_QUICK_START, route = false))
        manager.discard(DiscardReason.TOO_SHORT)

        assertEquals(
            listOf(
                RideLifecycleSignal.ACTIVE to 1_700_000_123,
                RideLifecycleSignal.DISCARDED to 1_700_000_123,
                RideLifecycleSignal.ACTIVE to 1_700_000_124,
                RideLifecycleSignal.DISCARDED to 1_700_000_124,
            ),
            events,
        )
    }
}
