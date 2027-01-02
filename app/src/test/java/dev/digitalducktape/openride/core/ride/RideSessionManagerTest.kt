@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package dev.digitalducktape.openride.core.ride

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.digitalducktape.openride.core.data.InMemoryDatabaseRule
import dev.digitalducktape.openride.core.data.Profile
import dev.digitalducktape.openride.core.data.ProfileRepository
import dev.digitalducktape.openride.core.data.Ride
import dev.digitalducktape.openride.core.data.RideRepository
import dev.digitalducktape.openride.core.sensor.ConnectionState
import dev.digitalducktape.openride.core.telemetry.DiscardReason
import dev.digitalducktape.openride.core.telemetry.DurationBucket
import dev.digitalducktape.openride.core.telemetry.RecordingTelemetry
import dev.digitalducktape.openride.core.telemetry.RideEnd
import dev.digitalducktape.openride.core.telemetry.RideEntry
import dev.digitalducktape.openride.core.telemetry.RideGoalKind
import dev.digitalducktape.openride.core.telemetry.RideOutcome
import dev.digitalducktape.openride.core.telemetry.RideStart
import dev.digitalducktape.openride.core.telemetry.RideTelemetryTracker
import dev.digitalducktape.openride.core.telemetry.RideType
import dev.digitalducktape.openride.core.telemetry.Telemetry
import dev.digitalducktape.openride.core.telemetry.TelemetryEvent
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.plus
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RideSessionManagerTest {

    @get:Rule val database = InMemoryDatabaseRule()
    private val db get() = database.db
    private lateinit var rideRepository: RideRepository
    private var profileId: Long = 0L
    private lateinit var fakeBikeDataSource: FakeBikeDataSource

    @Before
    fun setUp() = runTest {
        rideRepository = RideRepository(db, db.rideDao())
        profileId = ProfileRepository(db.profileDao()).createProfile(
            Profile(name = "Ed", avatarEmoji = "🚴", avatarColor = 0xFF00AAFF.toInt(), weightKg = 80.0, ftp = 220),
        )
        fakeBikeDataSource = FakeBikeDataSource()
    }

    // --- Initial state -----------------------------------------------------------------

    @Test
    fun `starts Idle with zeroed elapsed and aggregates`() = runTest {
        val manager = RideSessionManager(fakeBikeDataSource, rideRepository, backgroundScope) { 0L }

        assertEquals(RideSessionState.Idle, manager.state.value)
        assertEquals(0, manager.elapsedSec.value)
        assertEquals(LiveAggregates(), manager.liveAggregates.value)
        assertTrue(!manager.isRideActive.value)
    }

    @Test
    fun `session metadata persists across pause and finish and clears on reset or discard`() = runTest {
        val manager = RideSessionManager(fakeBikeDataSource, rideRepository, backgroundScope)
        assertNull(manager.activeSession.value)
        manager.start(profileId, videoId = "classA", entry = RideEntry.CLASSES, route = false)
        val info = ActiveSessionInfo(profileId, "classA", false)
        assertEquals(info, manager.activeSession.value)
        manager.pause()
        assertEquals(info, manager.activeSession.value)
        manager.stop()
        assertEquals(info, manager.activeSession.value)
        manager.reset()
        assertNull(manager.activeSession.value)
        manager.start(profileId, gamePlan = "game", entry = RideEntry.GAMES, route = false)
        assertEquals(ActiveSessionInfo(profileId, null, true), manager.activeSession.value)
        manager.discard(DiscardReason.TOO_SHORT)
        assertNull(manager.activeSession.value)
    }

    @Test
    fun `returning to a class does not end telemetry and saving ends it once`() = runTest {
        val ended = mutableListOf<Pair<Long, Boolean>>()
        val manager = RideSessionManager(
            fakeBikeDataSource, rideRepository, backgroundScope,
            onClassEnded = { elapsed, finished -> ended.add(elapsed to finished) },
        )
        manager.requestRide(profileId, "classA", entry = RideEntry.CLASSES, route = false)
        advanceTimeBy(2_000)
        runCurrent()
        assertTrue(manager.requestRide(profileId, "classA", entry = RideEntry.CLASSES, route = false) is RideEntryResult.Existing)
        manager.pause()
        assertTrue(ended.isEmpty())
        manager.stop(classFinished = true)
        manager.stop()
        assertEquals(listOf(2L to true), ended)
    }

    @Test
    fun `conflicting class preserves original until saved and new class starts after reset`() = runTest {
        val manager = RideSessionManager(fakeBikeDataSource, rideRepository, backgroundScope)
        manager.requestRide(profileId, "classA", entry = RideEntry.CLASSES, route = false)
        assertTrue(manager.requestRide(profileId, "classB", entry = RideEntry.CLASSES, route = false) is RideEntryResult.Conflict)
        val saved = manager.stop()
        assertEquals("classA", saved?.videoId)
        assertTrue(manager.requestRide(profileId, "classB", entry = RideEntry.CLASSES, route = false) is RideEntryResult.Finished)
        manager.reset()
        assertTrue(manager.requestRide(profileId, "classB", entry = RideEntry.CLASSES, route = false) is RideEntryResult.Started)
        assertEquals("classB", manager.activeSession.value?.videoId)
    }

    // --- Distance (#100: kept by the manager, so a view opened mid-ride sees all of it) ------

    @Test
    fun `distance accumulates from speed while Active, freezes while Paused, and resets on discard`() = runTest {
        val manager = RideSessionManager(fakeBikeDataSource, rideRepository, backgroundScope) { 0L }
        fakeBikeDataSource.setMetrics(cadenceRpm = 90, resistancePercent = 40, powerWatts = 150, speedMph = 18.0)

        manager.start(profileId, entry = RideEntry.HOME_QUICK_START, route = false)
        advanceTimeBy(4_000)
        runCurrent()
        assertEquals(0.02, manager.distanceMiles.value, 1e-9) // 4 s at 18 mph

        manager.pause()
        advanceTimeBy(10_000)
        runCurrent()
        assertEquals(0.02, manager.distanceMiles.value, 1e-9)

        manager.discard(DiscardReason.TOO_SHORT)
        assertEquals(0.0, manager.distanceMiles.value, 0.0)
    }

    @Test
    fun `a ride with a games plan is a game ride, and a Just Ride is not`() = runTest {
        val manager = RideSessionManager(fakeBikeDataSource, rideRepository, backgroundScope) { 0L }

        manager.start(profileId, entry = RideEntry.HOME_QUICK_START, route = false)
        assertTrue(!manager.isGameRide)
        manager.discard(DiscardReason.TOO_SHORT)

        manager.start(profileId, gamePlan = "kart", entry = RideEntry.GAMES, route = false)
        assertTrue(manager.isGameRide)
    }

    // --- start() -------------------------------------------------------------------------

    @Test
    fun `start transitions Idle to Active and sets isRideActive`() = runTest {
        val manager = RideSessionManager(fakeBikeDataSource, rideRepository, backgroundScope) { 0L }

        manager.start(profileId, entry = RideEntry.HOME_QUICK_START, route = false)

        assertEquals(RideSessionState.Active, manager.state.value)
        assertTrue(manager.isRideActive.value)
    }

    @Test
    fun `start is a no-op when not Idle`() = runTest {
        val manager = RideSessionManager(fakeBikeDataSource, rideRepository, backgroundScope) { 0L }
        manager.start(profileId, entry = RideEntry.HOME_QUICK_START, route = false)
        advanceTimeBy(2_000)
        runCurrent()
        val elapsedBeforeSecondStart = manager.elapsedSec.value

        manager.start(profileId = 999L, entry = RideEntry.HOME_QUICK_START, route = false) // different profile id, should be ignored

        assertEquals(RideSessionState.Active, manager.state.value)
        assertEquals(elapsedBeforeSecondStart, manager.elapsedSec.value)
    }

    // --- 1 Hz sampling + live aggregates --------------------------------------------------

    @Test
    fun `ticks elapsedSec once per second while Active`() = runTest {
        val manager = RideSessionManager(fakeBikeDataSource, rideRepository, backgroundScope) { 0L }
        manager.start(profileId, entry = RideEntry.HOME_QUICK_START, route = false)

        advanceTimeBy(3_000)
        runCurrent()

        assertEquals(3, manager.elapsedSec.value)
    }

    @Test
    fun `live aggregates reflect avg and max across sampled ticks`() = runTest {
        val manager = RideSessionManager(fakeBikeDataSource, rideRepository, backgroundScope) { 0L }
        manager.start(profileId, entry = RideEntry.HOME_QUICK_START, route = false)

        fakeBikeDataSource.setMetrics(cadenceRpm = 80, resistancePercent = 40, powerWatts = 100)
        advanceTimeBy(1_000)
        runCurrent()

        fakeBikeDataSource.setMetrics(cadenceRpm = 100, resistancePercent = 50, powerWatts = 200)
        advanceTimeBy(1_000)
        runCurrent()

        fakeBikeDataSource.setMetrics(cadenceRpm = 90, resistancePercent = 45, powerWatts = 150)
        advanceTimeBy(1_000)
        runCurrent()

        val aggregates = manager.liveAggregates.value
        assertEquals(90, aggregates.avgCadence) // (80+100+90)/3
        assertEquals(100, aggregates.maxCadence)
        assertEquals(150, aggregates.avgPower) // (100+200+150)/3
        assertEquals(200, aggregates.maxPower)
        assertEquals(45, aggregates.avgResistance) // (40+50+45)/3
    }

    // --- pause()/resume() timer math -------------------------------------------------------

    @Test
    fun `pause stops elapsed accumulation and sampling`() = runTest {
        val manager = RideSessionManager(fakeBikeDataSource, rideRepository, backgroundScope) { 0L }
        manager.start(profileId, entry = RideEntry.HOME_QUICK_START, route = false)
        advanceTimeBy(5_000)
        runCurrent()
        assertEquals(5, manager.elapsedSec.value)

        manager.pause()
        assertEquals(RideSessionState.Paused, manager.state.value)
        assertTrue(!manager.isRideActive.value)

        advanceTimeBy(10_000)
        runCurrent()

        assertEquals(5, manager.elapsedSec.value)
    }

    @Test
    fun `resume continues elapsed accumulation from where it paused`() = runTest {
        val manager = RideSessionManager(fakeBikeDataSource, rideRepository, backgroundScope) { 0L }
        manager.start(profileId, entry = RideEntry.HOME_QUICK_START, route = false)
        advanceTimeBy(5_000)
        runCurrent()
        manager.pause()
        advanceTimeBy(10_000) // time passes while paused; must not count
        runCurrent()

        manager.resume()
        assertEquals(RideSessionState.Active, manager.state.value)
        assertTrue(manager.isRideActive.value)

        advanceTimeBy(3_000)
        runCurrent()

        assertEquals(8, manager.elapsedSec.value) // 5 before pause + 3 after resume
    }

    @Test
    fun `pause is a no-op unless Active`() = runTest {
        val manager = RideSessionManager(fakeBikeDataSource, rideRepository, backgroundScope) { 0L }

        manager.pause() // Idle, should be ignored

        assertEquals(RideSessionState.Idle, manager.state.value)
    }

    @Test
    fun `resume is a no-op unless Paused`() = runTest {
        val manager = RideSessionManager(fakeBikeDataSource, rideRepository, backgroundScope) { 0L }
        manager.start(profileId, entry = RideEntry.HOME_QUICK_START, route = false)

        manager.resume() // already Active, should be ignored

        assertEquals(RideSessionState.Active, manager.state.value)
    }

    // --- stop() persistence + aggregate computation ---------------------------------------

    @Test
    fun `stop hands the saved ride to onRideSaved, and a failure there doesn't reach the ride`() = runTest {
        val told = mutableListOf<Ride>()
        val manager = RideSessionManager(
            fakeBikeDataSource, rideRepository, backgroundScope,
            onRideSaved = { told += it; error("queue unavailable") },
        ) { 0L }
        manager.start(profileId, entry = RideEntry.HOME_QUICK_START, route = false)
        advanceTimeBy(2_000)
        runCurrent()

        val ride = manager.stop()
        runCurrent()

        requireNotNull(ride)
        assertEquals(listOf(ride), told)
        assertEquals(ride, rideRepository.getRide(ride.id))
    }

    @Test
    fun `stop persists the ride and its samples in one transaction`() = runTest {
        val manager = RideSessionManager(fakeBikeDataSource, rideRepository, backgroundScope) { 42_000L }
        manager.start(profileId, entry = RideEntry.HOME_QUICK_START, route = false)

        fakeBikeDataSource.setMetrics(cadenceRpm = 90, resistancePercent = 50, powerWatts = 200)
        advanceTimeBy(4_000)
        runCurrent()

        val ride = manager.stop()

        requireNotNull(ride)
        assertTrue(ride.id > 0)
        assertEquals(profileId, ride.profileId)
        assertEquals(42_000L, ride.startEpochMs)
        assertEquals(4, ride.durationSec)
        assertEquals(90, ride.avgCadence)
        assertEquals(90, ride.maxCadence)
        assertEquals(200, ride.avgPower)
        assertEquals(200, ride.maxPower)
        assertEquals(50, ride.avgResistance)

        val persisted = rideRepository.getRide(ride.id)
        requireNotNull(persisted)
        assertEquals(ride, persisted)

        val samples = rideRepository.getSamples(ride.id)
        assertEquals(4, samples.size)
        assertEquals((0 until 4).toList(), samples.map { it.tSec })
        assertTrue(samples.all { it.cadence == 90 && it.power == 200 && it.resistance == 50 })
    }

    @Test
    fun `stop records the class video id when the ride was started with one`() = runTest {
        val manager = RideSessionManager(fakeBikeDataSource, rideRepository, backgroundScope) { 0L }
        manager.start(profileId, videoId = "dQw4w9WgXcQ", entry = RideEntry.HOME_QUICK_START, route = false)
        advanceTimeBy(2_000)
        runCurrent()

        val ride = manager.stop()

        requireNotNull(ride)
        assertEquals("dQw4w9WgXcQ", ride.videoId)
        assertEquals("dQw4w9WgXcQ", rideRepository.getRide(ride.id)?.videoId)
    }

    @Test
    fun `stop records the game plan when the ride was started with one`() = runTest {
        val manager = RideSessionManager(fakeBikeDataSource, rideRepository, backgroundScope) { 0L }
        manager.start(profileId, gamePlan = "just-ride:demo:minutes:20", entry = RideEntry.HOME_QUICK_START, route = false)
        advanceTimeBy(2_000)
        runCurrent()

        val ride = manager.stop()

        requireNotNull(ride)
        assertEquals("just-ride:demo:minutes:20", rideRepository.getRide(ride.id)?.gamePlan)
        assertNull(ride.videoId)
    }

    @Test
    fun `discard ends the ride without saving it and returns to Idle`() = runTest {
        val manager = RideSessionManager(fakeBikeDataSource, rideRepository, backgroundScope) { 0L }
        manager.start(profileId, gamePlan = "just-ride:demo:open", entry = RideEntry.HOME_QUICK_START, route = false)
        fakeBikeDataSource.setMetrics(cadenceRpm = 80, resistancePercent = 40, powerWatts = 150)
        advanceTimeBy(5_000)
        runCurrent()

        manager.discard(DiscardReason.TOO_SHORT)
        advanceTimeBy(5_000)
        runCurrent()

        assertEquals(RideSessionState.Idle, manager.state.value)
        assertEquals(0, manager.elapsedSec.value)
        assertTrue(!manager.isRideActive.value)
        assertEquals(0, db.rideDao().getAllRidesOnce().size)
        // The next ride starts cleanly.
        manager.start(profileId, entry = RideEntry.HOME_QUICK_START, route = false)
        assertEquals(RideSessionState.Active, manager.state.value)
    }

    @Test
    fun `a quick start ride persists no video id`() = runTest {
        val manager = RideSessionManager(fakeBikeDataSource, rideRepository, backgroundScope) { 0L }
        manager.start(profileId, entry = RideEntry.HOME_QUICK_START, route = false)
        advanceTimeBy(2_000)
        runCurrent()

        val ride = manager.stop()

        requireNotNull(ride)
        assertNull(ride.videoId)
    }

    @Test
    fun `stop computes outputKj and calories from summed power`() = runTest {
        val manager = RideSessionManager(fakeBikeDataSource, rideRepository, backgroundScope) { 0L }
        manager.start(profileId, entry = RideEntry.HOME_QUICK_START, route = false)

        // 3 seconds at 200W = 600 joules = 0.6 kJ.
        fakeBikeDataSource.setMetrics(cadenceRpm = 90, resistancePercent = 50, powerWatts = 200)
        advanceTimeBy(3_000)
        runCurrent()

        val ride = manager.stop()

        requireNotNull(ride)
        assertEquals(0.6, ride.outputKj, 0.0001)
        // kcal ~= kJ * 0.96 (documented approximation), rounded.
        assertEquals(Math.round(0.6 * 0.96).toInt(), ride.calories)
    }

    @Test
    fun `stop transitions to Finished carrying the persisted ride`() = runTest {
        val manager = RideSessionManager(fakeBikeDataSource, rideRepository, backgroundScope) { 0L }
        manager.start(profileId, entry = RideEntry.HOME_QUICK_START, route = false)
        advanceTimeBy(1_000)
        runCurrent()

        val ride = manager.stop()

        requireNotNull(ride)
        assertEquals(RideSessionState.Finished(ride), manager.state.value)
        assertTrue(!manager.isRideActive.value)
    }

    @Test
    fun `stop works from Paused too`() = runTest {
        val manager = RideSessionManager(fakeBikeDataSource, rideRepository, backgroundScope) { 0L }
        manager.start(profileId, entry = RideEntry.HOME_QUICK_START, route = false)
        advanceTimeBy(2_000)
        runCurrent()
        manager.pause()

        val ride = manager.stop()

        requireNotNull(ride)
        assertEquals(2, ride.durationSec)
        assertTrue(manager.state.value is RideSessionState.Finished)
    }

    @Test
    fun `stop is a no-op and returns null when Idle`() = runTest {
        val manager = RideSessionManager(fakeBikeDataSource, rideRepository, backgroundScope) { 0L }

        val ride = manager.stop()

        assertNull(ride)
        assertEquals(RideSessionState.Idle, manager.state.value)
    }

    @Test
    fun `stop with zero elapsed seconds persists a zero-duration ride without crashing`() = runTest {
        val manager = RideSessionManager(fakeBikeDataSource, rideRepository, backgroundScope) { 0L }
        manager.start(profileId, entry = RideEntry.HOME_QUICK_START, route = false)

        val ride = manager.stop()

        requireNotNull(ride)
        assertEquals(0, ride.durationSec)
        assertEquals(0.0, ride.outputKj, 0.0001)
        assertEquals(0, rideRepository.getSamples(ride.id).size)
    }

    @Test
    fun `concurrent stops share one persisted ride`() = runTest {
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val manager = RideSessionManager(
            fakeBikeDataSource, rideRepository, backgroundScope,
            maxHeartRateBpm = { _, _ ->
                entered.complete(Unit)
                release.await()
                null
            },
        ) { 0L }
        manager.start(profileId, entry = RideEntry.HOME_QUICK_START, route = false)
        fakeBikeDataSource.setMetrics(cadenceRpm = 80, resistancePercent = 40, powerWatts = 150)
        advanceTimeBy(1_000)
        runCurrent()
        val first = async { manager.stop() }
        entered.await()
        val second = async { manager.stop() }
        advanceTimeBy(5_000)
        runCurrent()
        release.complete(Unit)
        val ride = first.await()
        assertEquals(ride, second.await())
        requireNotNull(ride)
        assertEquals(1, ride.durationSec)
        assertEquals(1, rideRepository.getSamples(ride.id).size)
        assertEquals(listOf(ride), db.rideDao().getAllRidesOnce())
        assertNull(manager.stop())
    }

    @Test
    fun `cancelling stop caller does not cancel the save`() = runTest {
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val manager = RideSessionManager(
            fakeBikeDataSource, rideRepository, backgroundScope,
            maxHeartRateBpm = { _, _ ->
                entered.complete(Unit)
                release.await()
                null
            },
        ) { 0L }
        manager.start(profileId, entry = RideEntry.HOME_QUICK_START, route = false)
        val caller = async { manager.stop() }
        entered.await()
        caller.cancelAndJoin()
        release.complete(Unit)
        val ride = (manager.state.first { it is RideSessionState.Finished } as RideSessionState.Finished).ride
        assertEquals(listOf(ride), db.rideDao().getAllRidesOnce())
        assertEquals(RideSessionState.Finished(ride), manager.state.value)
    }

    @Test
    fun `fractional average power retains exact live output when saved`() = runTest {
        val manager = RideSessionManager(fakeBikeDataSource, rideRepository, backgroundScope) { 0L }
        manager.start(profileId, entry = RideEntry.HOME_QUICK_START, route = false)
        fakeBikeDataSource.setMetrics(80, 40, 100)
        advanceTimeBy(1_000)
        runCurrent()
        fakeBikeDataSource.setMetrics(80, 40, 101)
        advanceTimeBy(1_000)
        runCurrent()
        val output = manager.liveAggregates.value.outputKj
        assertEquals(100, manager.liveAggregates.value.avgPower)
        assertEquals(0.201, output, 1e-9)
        val ride = requireNotNull(manager.stop())
        assertEquals(output, ride.outputKj, 0.0)
        assertEquals(output, requireNotNull(rideRepository.getRide(ride.id)).outputKj, 0.0)
    }

    @Test
    fun `a sensor dropout records zeros and never auto-pauses the rider`() = runTest {
        val manager = RideSessionManager(
            fakeBikeDataSource, rideRepository, backgroundScope,
            autoPauseThresholdSec = 2,
        ) { 0L }
        manager.start(profileId, entry = RideEntry.HOME_QUICK_START, route = false)
        fakeBikeDataSource.setMetrics(80, 40, 150, 18.0)
        advanceTimeBy(1_000)
        runCurrent()
        // The last reading stays put while the link is down: the rider may well still be pedaling.
        fakeBikeDataSource.setConnectionState(ConnectionState.Disconnected)
        advanceTimeBy(5_000)
        runCurrent()
        assertEquals(RideSessionState.Active, manager.state.value)
        assertFalse(manager.autoPaused.value)
        assertEquals(6, manager.elapsedSec.value)
        assertEquals(0.15, manager.liveAggregates.value.outputKj, 0.0)

        // Back online with nobody pedaling: only now do the zeros count, from the start.
        fakeBikeDataSource.setMetrics(0, 40, 0)
        fakeBikeDataSource.setConnectionState(ConnectionState.Connected)
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(RideSessionState.Active, manager.state.value)
        advanceTimeBy(1_000)
        runCurrent()
        assertTrue(manager.autoPaused.value)

        val ride = requireNotNull(manager.stop())
        val samples = rideRepository.getSamples(ride.id)
        assertEquals(8, samples.size)
        assertTrue(samples.drop(1).all { it.cadence == 0 && it.power == 0 })
        assertEquals(0.005, manager.distanceMiles.value, 1e-9)
        assertEquals(0.15, ride.outputKj, 0.0)
    }

    @Test
    fun `stale metrics from a dead sensor cannot auto resume`() = runTest {
        val manager = RideSessionManager(
            fakeBikeDataSource, rideRepository, backgroundScope,
            autoPauseThresholdSec = 2,
        ) { 0L }
        manager.start(profileId, entry = RideEntry.HOME_QUICK_START, route = false)
        fakeBikeDataSource.setMetrics(80, 40, 150, 18.0)
        advanceTimeBy(1_000)
        runCurrent()
        fakeBikeDataSource.setMetrics(0, 40, 0)
        advanceTimeBy(2_000)
        runCurrent()
        assertTrue(manager.autoPaused.value)

        fakeBikeDataSource.setConnectionState(ConnectionState.Disconnected)
        fakeBikeDataSource.setMetrics(80, 40, 150, 18.0)
        advanceTimeBy(3_000)
        runCurrent()
        assertEquals(RideSessionState.Paused, manager.state.value)

        fakeBikeDataSource.setConnectionState(ConnectionState.Connected)
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(RideSessionState.Active, manager.state.value)
    }

    // --- reset() ---------------------------------------------------------------------------

    @Test
    fun `reset returns Finished to Idle with zeroed state`() = runTest {
        val manager = RideSessionManager(fakeBikeDataSource, rideRepository, backgroundScope) { 0L }
        manager.start(profileId, entry = RideEntry.HOME_QUICK_START, route = false)
        advanceTimeBy(2_000)
        runCurrent()
        manager.stop()

        manager.reset()

        assertEquals(RideSessionState.Idle, manager.state.value)
        assertEquals(0, manager.elapsedSec.value)
        assertEquals(LiveAggregates(), manager.liveAggregates.value)
    }

    @Test
    fun `reset is a no-op unless Finished`() = runTest {
        val manager = RideSessionManager(fakeBikeDataSource, rideRepository, backgroundScope) { 0L }
        manager.start(profileId, entry = RideEntry.HOME_QUICK_START, route = false)

        manager.reset() // Active, should be ignored

        assertEquals(RideSessionState.Active, manager.state.value)
    }

    @Test
    fun `a fresh ride after reset starts sample numbering back at zero`() = runTest {
        val manager = RideSessionManager(fakeBikeDataSource, rideRepository, backgroundScope) { 0L }
        manager.start(profileId, entry = RideEntry.HOME_QUICK_START, route = false)
        advanceTimeBy(2_000)
        runCurrent()
        manager.stop()
        manager.reset()

        manager.start(profileId, entry = RideEntry.HOME_QUICK_START, route = false)
        advanceTimeBy(3_000)
        runCurrent()
        val secondRide = manager.stop()

        requireNotNull(secondRide)
        assertEquals(3, secondRide.durationSec)
        assertEquals((0 until 3).toList(), rideRepository.getSamples(secondRide.id).map { it.tSec })
    }

    // --- Auto-pause / auto-resume on freewheel (T20/#20) -------------------------------------

    @Test
    fun `auto-pauses after the cadence-zero threshold once the rider has pedaled`() = runTest {
        val manager = RideSessionManager(
            fakeBikeDataSource, rideRepository, backgroundScope, autoPauseThresholdSec = 3,
        ) { 0L }
        manager.start(profileId, entry = RideEntry.HOME_QUICK_START, route = false)

        // Pedal for 2 s so the "has pedaled this stretch" gate is satisfied.
        fakeBikeDataSource.setMetrics(cadenceRpm = 85, resistancePercent = 40, powerWatts = 150)
        advanceTimeBy(2_000)
        runCurrent()
        assertEquals(RideSessionState.Active, manager.state.value)

        // Coast: cadence drops to 0. After 3 consecutive zero-cadence seconds → auto-pause.
        fakeBikeDataSource.setMetrics(cadenceRpm = 0, resistancePercent = 40, powerWatts = 0)
        advanceTimeBy(3_000)
        runCurrent()

        assertEquals(RideSessionState.Paused, manager.state.value)
        assertTrue(manager.autoPaused.value)
        assertTrue(!manager.isRideActive.value)
    }

    @Test
    fun `never auto-pauses when the rider has turned auto-pause off, and honours turning it back on`() = runTest {
        var enabled = false
        val manager = RideSessionManager(
            fakeBikeDataSource, rideRepository, backgroundScope, autoPauseThresholdSec = 3,
            autoPauseEnabled = { enabled },
        ) { 0L }
        manager.start(profileId, entry = RideEntry.HOME_QUICK_START, route = false)

        // Pedal, then stop for a cooldown off the bike: the ride keeps running.
        fakeBikeDataSource.setMetrics(cadenceRpm = 85, resistancePercent = 40, powerWatts = 150)
        advanceTimeBy(2_000)
        fakeBikeDataSource.setMetrics(cadenceRpm = 0, resistancePercent = 40, powerWatts = 0)
        advanceTimeBy(30_000)
        runCurrent()
        assertEquals(RideSessionState.Active, manager.state.value)
        assertTrue(!manager.autoPaused.value)

        // Turned back on mid-ride: the next coast after pedaling pauses as usual.
        enabled = true
        fakeBikeDataSource.setMetrics(cadenceRpm = 85, resistancePercent = 40, powerWatts = 150)
        advanceTimeBy(2_000)
        fakeBikeDataSource.setMetrics(cadenceRpm = 0, resistancePercent = 40, powerWatts = 0)
        advanceTimeBy(3_000)
        runCurrent()
        assertEquals(RideSessionState.Paused, manager.state.value)
        assertTrue(manager.autoPaused.value)
    }

    @Test
    fun `does not auto-pause while auto-pause is not allowed, and pedalling then does not count`() = runTest {
        val manager = RideSessionManager(
            fakeBikeDataSource, rideRepository, backgroundScope, autoPauseThresholdSec = 3,
        ) { 0L }
        manager.start(profileId, entry = RideEntry.GAMES, route = false)
        manager.autoPauseAllowed = false

        // A few turns of the pedals while setting up, then sitting still.
        fakeBikeDataSource.setMetrics(cadenceRpm = 8, resistancePercent = 12, powerWatts = 1)
        advanceTimeBy(3_000)
        fakeBikeDataSource.setMetrics(cadenceRpm = 0, resistancePercent = 12, powerWatts = 0)
        advanceTimeBy(10_000)
        runCurrent()
        assertEquals(RideSessionState.Active, manager.state.value)

        // Gameplay starts: still sitting still, and the setup pedalling doesn't count.
        manager.autoPauseAllowed = true
        advanceTimeBy(10_000)
        runCurrent()
        assertEquals(RideSessionState.Active, manager.state.value)

        // Pedal, then coast: the usual rule.
        fakeBikeDataSource.setMetrics(cadenceRpm = 85, resistancePercent = 40, powerWatts = 150)
        advanceTimeBy(2_000)
        fakeBikeDataSource.setMetrics(cadenceRpm = 0, resistancePercent = 40, powerWatts = 0)
        advanceTimeBy(3_000)
        runCurrent()
        assertTrue(manager.autoPaused.value)
    }

    @Test
    fun `turning auto-pause off ends an auto-pause in force, and a new ride has it on`() = runTest {
        val manager = RideSessionManager(
            fakeBikeDataSource, rideRepository, backgroundScope, autoPauseThresholdSec = 3,
        ) { 0L }
        manager.start(profileId, entry = RideEntry.GAMES, route = false)
        fakeBikeDataSource.setMetrics(cadenceRpm = 85, resistancePercent = 40, powerWatts = 150)
        advanceTimeBy(2_000)
        fakeBikeDataSource.setMetrics(cadenceRpm = 0, resistancePercent = 40, powerWatts = 0)
        advanceTimeBy(3_000)
        runCurrent()
        assertTrue(manager.autoPaused.value)

        manager.autoPauseAllowed = false
        assertEquals(RideSessionState.Active, manager.state.value)
        assertTrue(!manager.autoPaused.value)

        manager.stop()
        manager.reset()
        manager.start(profileId, entry = RideEntry.GAMES, route = false)
        assertTrue(manager.autoPauseAllowed)
    }

    @Test
    fun `does not auto-pause a ride whose cadence never left zero`() = runTest {
        val manager = RideSessionManager(
            fakeBikeDataSource, rideRepository, backgroundScope, autoPauseThresholdSec = 3,
        ) { 0L }
        manager.start(profileId, entry = RideEntry.HOME_QUICK_START, route = false)

        // Never pedaled (cadence stays at the default 0) — the "has pedaled" gate blocks it.
        advanceTimeBy(10_000)
        runCurrent()

        assertEquals(RideSessionState.Active, manager.state.value)
        assertTrue(!manager.autoPaused.value)
    }

    @Test
    fun `auto-resumes when cadence returns after an auto-pause`() = runTest {
        val manager = RideSessionManager(
            fakeBikeDataSource, rideRepository, backgroundScope, autoPauseThresholdSec = 3,
        ) { 0L }
        manager.start(profileId, entry = RideEntry.HOME_QUICK_START, route = false)
        fakeBikeDataSource.setMetrics(cadenceRpm = 85, resistancePercent = 40, powerWatts = 150)
        advanceTimeBy(2_000)
        runCurrent()
        fakeBikeDataSource.setMetrics(cadenceRpm = 0, resistancePercent = 40, powerWatts = 0)
        advanceTimeBy(3_000)
        runCurrent()
        assertEquals(RideSessionState.Paused, manager.state.value)
        val elapsedAtPause = manager.elapsedSec.value

        // Rider pedals again → the resume-watcher flips it back to Active on the next poll.
        fakeBikeDataSource.setMetrics(cadenceRpm = 70, resistancePercent = 40, powerWatts = 120)
        advanceTimeBy(1_000)
        runCurrent()

        assertEquals(RideSessionState.Active, manager.state.value)
        assertTrue(!manager.autoPaused.value)
        assertTrue(manager.isRideActive.value)

        // And it keeps timing from where it auto-paused (no time lost/gained while coasting-paused).
        advanceTimeBy(2_000)
        runCurrent()
        assertEquals(elapsedAtPause + 2, manager.elapsedSec.value)
    }

    @Test
    fun `a manual pause does not auto-resume when the rider pedals`() = runTest {
        val manager = RideSessionManager(
            fakeBikeDataSource, rideRepository, backgroundScope, autoPauseThresholdSec = 3,
        ) { 0L }
        manager.start(profileId, entry = RideEntry.HOME_QUICK_START, route = false)
        fakeBikeDataSource.setMetrics(cadenceRpm = 85, resistancePercent = 40, powerWatts = 150)
        advanceTimeBy(2_000)
        runCurrent()

        manager.pause()
        assertTrue(!manager.autoPaused.value)

        // Still pedaling hard — a manual pause must stay paused (no watcher running).
        advanceTimeBy(5_000)
        runCurrent()

        assertEquals(RideSessionState.Paused, manager.state.value)
    }

    @Test
    fun `a manual pause during an auto-pause stops it auto-resuming`() = runTest {
        val manager = RideSessionManager(
            fakeBikeDataSource, rideRepository, backgroundScope, autoPauseThresholdSec = 3,
        ) { 0L }
        manager.start(profileId, entry = RideEntry.HOME_QUICK_START, route = false)
        fakeBikeDataSource.setMetrics(cadenceRpm = 85, resistancePercent = 40, powerWatts = 150)
        advanceTimeBy(2_000)
        runCurrent()
        fakeBikeDataSource.setMetrics(cadenceRpm = 0, resistancePercent = 40, powerWatts = 0)
        advanceTimeBy(3_000)
        runCurrent()
        assertTrue(manager.autoPaused.value)

        manager.pause()
        assertTrue(!manager.autoPaused.value)
        fakeBikeDataSource.setMetrics(cadenceRpm = 85, resistancePercent = 40, powerWatts = 150)
        advanceTimeBy(5_000)
        runCurrent()

        assertEquals(RideSessionState.Paused, manager.state.value)
        manager.resume()
        assertEquals(RideSessionState.Active, manager.state.value)
    }

    @Test
    fun `threshold of zero disables auto-pause entirely`() = runTest {
        val manager = RideSessionManager(
            fakeBikeDataSource, rideRepository, backgroundScope, autoPauseThresholdSec = 0,
        ) { 0L }
        manager.start(profileId, entry = RideEntry.HOME_QUICK_START, route = false)
        fakeBikeDataSource.setMetrics(cadenceRpm = 85, resistancePercent = 40, powerWatts = 150)
        advanceTimeBy(2_000)
        runCurrent()
        fakeBikeDataSource.setMetrics(cadenceRpm = 0, resistancePercent = 40, powerWatts = 0)

        advanceTimeBy(30_000)
        runCurrent()

        assertEquals(RideSessionState.Active, manager.state.value)
        assertTrue(!manager.autoPaused.value)
    }

    @Test
    fun `manual resume after an auto-pause clears the auto-paused flag`() = runTest {
        val manager = RideSessionManager(
            fakeBikeDataSource, rideRepository, backgroundScope, autoPauseThresholdSec = 3,
        ) { 0L }
        manager.start(profileId, entry = RideEntry.HOME_QUICK_START, route = false)
        fakeBikeDataSource.setMetrics(cadenceRpm = 85, resistancePercent = 40, powerWatts = 150)
        advanceTimeBy(2_000)
        runCurrent()
        fakeBikeDataSource.setMetrics(cadenceRpm = 0, resistancePercent = 40, powerWatts = 0)
        advanceTimeBy(3_000)
        runCurrent()
        assertTrue(manager.autoPaused.value)

        manager.resume()

        assertEquals(RideSessionState.Active, manager.state.value)
        assertTrue(!manager.autoPaused.value)
        // The stale resume-watcher must not later re-toggle state; advance well past a poll.
        advanceTimeBy(5_000)
        runCurrent()
        assertEquals(RideSessionState.Active, manager.state.value)
    }

    // --- Ride goals (T13/#13) ----------------------------------------------------------------

    @Test
    fun `goal defaults to None`() = runTest {
        val manager = RideSessionManager(fakeBikeDataSource, rideRepository, backgroundScope) { 0L }

        assertEquals(RideGoal.None, manager.goal.value)
    }

    @Test
    fun `setGoal takes effect while Idle`() = runTest {
        val manager = RideSessionManager(fakeBikeDataSource, rideRepository, backgroundScope) { 0L }

        manager.setGoal(RideGoal.Duration(targetSec = 600))

        assertEquals(RideGoal.Duration(600), manager.goal.value)
    }

    @Test
    fun `setGoal is a no-op once the ride has started`() = runTest {
        val manager = RideSessionManager(fakeBikeDataSource, rideRepository, backgroundScope) { 0L }
        manager.start(profileId, entry = RideEntry.HOME_QUICK_START, route = false)

        manager.setGoal(RideGoal.Output(targetKj = 100.0))

        assertEquals(RideGoal.None, manager.goal.value)
    }

    @Test
    fun `goal persists through the ride and is cleared by reset`() = runTest {
        val manager = RideSessionManager(fakeBikeDataSource, rideRepository, backgroundScope) { 0L }
        manager.setGoal(RideGoal.Duration(targetSec = 300))
        manager.start(profileId, entry = RideEntry.HOME_QUICK_START, route = false)
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(RideGoal.Duration(300), manager.goal.value)

        assertEquals("kept with the ride, to ride it again", RideGoal.Duration(300), manager.stop()?.goal)
        assertEquals(RideGoal.Duration(300), manager.goal.value) // still visible on the summary path

        manager.reset()
        assertEquals(RideGoal.None, manager.goal.value)
    }

    @Test
    fun `an interval workout follows the ride clock through pauses and skips`() = runTest {
        val manager = RideSessionManager(fakeBikeDataSource, rideRepository, backgroundScope) { 0L }
        fun position() = manager.elapsedSec.value + manager.intervalOffsetSec.value
        manager.setGoal(RideGoal.Intervals(IntervalWorkout.FourByFour))
        manager.skipInterval(forward = true) // no ride yet
        assertEquals(0, position())

        manager.start(profileId, entry = RideEntry.HOME_QUICK_START, route = false)
        advanceTimeBy(10_000)
        runCurrent()
        assertEquals(10, position())

        manager.pause()
        advanceTimeBy(60_000)
        runCurrent()
        assertEquals(10, position())

        manager.skipInterval(forward = true)
        assertEquals(600, position())
        manager.resume()
        advanceTimeBy(5_000)
        runCurrent()
        assertEquals(605, position())
        assertEquals(15, manager.elapsedSec.value) // the ride's own time is untouched

        manager.skipInterval(forward = false)
        assertEquals(0, position())

        manager.stop()
        manager.reset()
        assertEquals(0, manager.intervalOffsetSec.value)
    }

    @Test
    fun `interval beeps follow the ride clock and stay quiet while paused`() = runTest {
        val rides = RideSessionManager(fakeBikeDataSource, rideRepository, backgroundScope) { 0L }
        val heard = mutableListOf<Pair<Int, IntervalBeep>>()
        IntervalBeeper(rides) { heard += rides.elapsedSec.value to it }
            .start(backgroundScope + UnconfinedTestDispatcher(testScheduler))
        rides.setGoal(RideGoal.Intervals(IntervalWorkout(0, rounds = 1, hardSec = 10, recoverySec = 10, cooldownSec = 0)))
        rides.start(profileId, entry = RideEntry.HOME_QUICK_START, route = false)
        advanceTimeBy(8_000)
        runCurrent()
        rides.pause()
        advanceTimeBy(60_000)
        runCurrent()
        rides.resume()
        advanceTimeBy(15_000)
        runCurrent()
        val short = IntervalBeep.Countdown
        val ease = IntervalBeep.EaseOff
        assertEquals(listOf(7 to short, 8 to short, 9 to short, 10 to ease, 17 to short, 18 to short, 19 to short, 20 to ease), heard)
    }

    @Test
    fun `an interval workout set on Home stays out of a game`() = runTest {
        val rides = RideSessionManager(fakeBikeDataSource, rideRepository, backgroundScope) { 0L }
        val heard = mutableListOf<IntervalBeep>()
        IntervalBeeper(rides) { heard += it }.start(backgroundScope + UnconfinedTestDispatcher(testScheduler))
        rides.setGoal(RideGoal.Intervals(IntervalWorkout(0, rounds = 1, hardSec = 10, recoverySec = 10, cooldownSec = 0)))
        rides.start(profileId, gamePlan = "visit", entry = RideEntry.GAMES, route = false)
        assertEquals(RideGoal.None, rides.goal.value)
        advanceTimeBy(25_000)
        runCurrent()
        assertEquals(25, rides.elapsedSec.value)
        assertEquals(emptyList<IntervalBeep>(), heard)
    }

    // --- Telemetry (#85) ------------------------------------------------------------------

    private val telemetry = RecordingTelemetry()

    private fun TestScope.telemetryManager(tracker: RideTelemetryTracker? = null) =
        RideSessionManager(fakeBikeDataSource, rideRepository, backgroundScope, telemetry = telemetry, rideTracker = tracker) { 0L }

    @Test
    fun `start emits ride_start with type, entry and route`() = runTest {
        val manager = telemetryManager()
        manager.start(profileId, videoId = "abc", entry = RideEntry.CLASSES, route = true)
        assertEquals(listOf<TelemetryEvent>(RideStart(RideType.CLASS, RideEntry.CLASSES, true, RideGoalKind.NONE)), telemetry.events)
    }

    @Test
    fun `ride_start says what kind of goal was set, but not for games`() = runTest {
        val manager = telemetryManager()
        manager.setGoal(RideGoal.Duration(30 * 60))
        manager.start(profileId, entry = RideEntry.HOME_QUICK_START, route = false)
        manager.discard(DiscardReason.TOO_SHORT)
        manager.setGoal(RideGoal.Output(312.0))
        manager.start(profileId, gamePlan = "visit", entry = RideEntry.GAMES, route = false)
        assertEquals(listOf(RideGoalKind.M30, null), telemetry.events.filterIsInstance<RideStart>().map { it.goal })
    }

    @Test
    fun `start infers just ride and games`() = runTest {
        val a = telemetryManager()
        a.start(profileId, entry = RideEntry.HOME_QUICK_START, route = false)
        a.discard(DiscardReason.TOO_SHORT)
        a.start(profileId, gamePlan = "visit", entry = RideEntry.GAMES, route = false)
        assertEquals(
            listOf(RideType.JUST_RIDE, RideType.JUST_RIDE, RideType.GAMES),
            telemetry.events.map { (it as? RideStart)?.type ?: (it as RideEnd).type },
        )
    }

    @Test
    fun `stop emits saved with the active duration, excluding the pause`() = runTest {
        val manager = telemetryManager()
        manager.start(profileId, entry = RideEntry.HOME_QUICK_START, route = false)
        fakeBikeDataSource.setMetrics(cadenceRpm = 80, resistancePercent = 40, powerWatts = 150)
        advanceTimeBy(10 * 60_000L)
        runCurrent()
        manager.pause()
        advanceTimeBy(20 * 60_000L)
        runCurrent()
        manager.resume()
        manager.stop()

        val end = telemetry.events.last() as RideEnd
        assertEquals(RideOutcome.SAVED, end.outcome)
        assertEquals(DiscardReason.NONE, end.discardReason)
        assertEquals(DurationBucket.M5_15, end.duration)
    }

    @Test
    fun `discard emits the reason`() = runTest {
        val manager = telemetryManager()
        manager.start(profileId, gamePlan = "visit", entry = RideEntry.GAMES, route = false)
        advanceTimeBy(5_000)
        runCurrent()
        manager.discard(DiscardReason.NO_PEDALLING)

        val end = telemetry.events.last() as RideEnd
        assertEquals(RideOutcome.DISCARDED, end.outcome)
        assertEquals(DiscardReason.NO_PEDALLING, end.discardReason)
        assertEquals(DurationBucket.LT_5M, end.duration)
    }

    @Test
    fun `a throwing telemetry never reaches the ride`() = runTest {
        val manager = RideSessionManager(
            fakeBikeDataSource, rideRepository, backgroundScope,
            telemetry = object : Telemetry {
                override fun track(event: TelemetryEvent) = error("boom")
            },
        ) { 0L }
        manager.start(profileId, entry = RideEntry.HOME_QUICK_START, route = false)
        assertEquals(RideSessionState.Active, manager.state.value)
        assertTrue(manager.stop() != null)
        assertTrue(manager.state.value is RideSessionState.Finished)
    }

    // --- Keeping the screen and sensors on through short pauses -----------------------------

    @Test
    fun `a manual pause keeps the display awake for two minutes, then lets it sleep`() = runTest {
        val manager = RideSessionManager(fakeBikeDataSource, rideRepository, backgroundScope) { 0L }
        assertTrue(!manager.keepAwake.value)
        manager.start(profileId, entry = RideEntry.HOME_QUICK_START, route = false)
        assertTrue(manager.keepAwake.value)

        manager.pause()
        assertTrue(!manager.isRideActive.value)
        advanceTimeBy(119_999)
        runCurrent()
        assertTrue(manager.keepAwake.value)

        advanceTimeBy(1)
        runCurrent()
        assertTrue(!manager.keepAwake.value)

        manager.resume()
        assertTrue(manager.keepAwake.value)
    }

    @Test
    fun `an auto-pause gets the same grace, and pedaling again cancels it`() = runTest {
        val manager = RideSessionManager(fakeBikeDataSource, rideRepository, backgroundScope) { 0L }
        manager.start(profileId, entry = RideEntry.HOME_QUICK_START, route = false)
        fakeBikeDataSource.setMetrics(cadenceRpm = 85, resistancePercent = 40, powerWatts = 150)
        advanceTimeBy(2_000)
        fakeBikeDataSource.setMetrics(cadenceRpm = 0, resistancePercent = 40, powerWatts = 0)
        advanceTimeBy(60_000)
        runCurrent()
        assertTrue(manager.autoPaused.value)
        assertTrue(manager.keepAwake.value)

        fakeBikeDataSource.setMetrics(cadenceRpm = 85, resistancePercent = 40, powerWatts = 150)
        advanceTimeBy(200_000) // well past when the abandoned grace would have run out
        runCurrent()
        assertEquals(RideSessionState.Active, manager.state.value)
        assertTrue(manager.keepAwake.value)
    }

    @Test
    fun `each pause gets its own full grace`() = runTest {
        val manager = RideSessionManager(fakeBikeDataSource, rideRepository, backgroundScope) { 0L }
        manager.start(profileId, entry = RideEntry.HOME_QUICK_START, route = false)
        manager.pause()
        advanceTimeBy(110_000)
        manager.resume()
        manager.pause()
        advanceTimeBy(110_000)
        runCurrent()
        assertTrue(manager.keepAwake.value)
    }

    @Test
    fun `ending or discarding a paused ride lets the display sleep at once`() = runTest {
        val manager = RideSessionManager(fakeBikeDataSource, rideRepository, backgroundScope) { 0L }
        manager.start(profileId, entry = RideEntry.HOME_QUICK_START, route = false)
        manager.pause()
        manager.stop()
        assertTrue(!manager.keepAwake.value)
        manager.reset()

        manager.start(profileId, entry = RideEntry.HOME_QUICK_START, route = false)
        manager.pause()
        manager.discard(DiscardReason.TOO_SHORT)
        assertTrue(!manager.keepAwake.value)
    }

    // --- Class playback belongs to the ride ---------------------------------------------------

    @Test
    fun `a class bookmark survives pausing and resuming, and is gone with the ride`() = runTest {
        val manager = RideSessionManager(fakeBikeDataSource, rideRepository, backgroundScope) { 0L }
        manager.start(profileId, videoId = "classAAAAAA", entry = RideEntry.CLASSES, route = false)
        manager.classPlayback.setPosition("classAAAAAA", 886.0)
        manager.pause()
        manager.resume()
        // Selecting a class while one is running changes nothing.
        manager.start(profileId, videoId = "classAAAAAA", entry = RideEntry.CLASSES, route = false)
        assertEquals(886.0, manager.classPlayback.bookmark("classAAAAAA").positionSec, 0.0)

        manager.stop()
        manager.reset()
        assertEquals(0.0, manager.classPlayback.bookmark("classAAAAAA").positionSec, 0.0)
    }

    @Test
    fun `a player left over from the last ride cannot speak for the next one`() = runTest {
        val manager = RideSessionManager(fakeBikeDataSource, rideRepository, backgroundScope) { 0L }
        manager.start(profileId, videoId = "classAAAAAA", entry = RideEntry.CLASSES, route = false)
        val player = manager.classPlayback.attachPlayer()
        manager.discard(DiscardReason.TOO_SHORT)

        manager.start(profileId, videoId = "classAAAAAA", entry = RideEntry.CLASSES, route = false)

        assertTrue(!manager.classPlayback.owns(player))
    }

    // --- What a ride remembers about its class ----------------------------------------------

    private fun TestScope.startClass(rider: Long = profileId): RideSessionManager {
        val manager = RideSessionManager(fakeBikeDataSource, rideRepository, backgroundScope) { 0L }
        manager.start(
            rider, videoId = "classA", classInfo = ClassInfo("10 sec Sprint", "Sam Rider", lengthSec = 12),
            entry = RideEntry.CLASSES, route = false,
        )
        return manager
    }

    /** Rides [sec] seconds at [watts]; with [from], the video plays from there, reporting every 2 s as the player does. */
    private fun TestScope.ride(manager: RideSessionManager, sec: Int, from: Int? = 0, watts: Int = 200) {
        fakeBikeDataSource.setMetrics(cadenceRpm = 90, resistancePercent = 50, powerWatts = watts)
        if (from != null) manager.classPlayback.setDuration("classA", 10.2)
        repeat(sec) { i ->
            if (from != null && i % 2 == 0) manager.classPlayback.setPosition("classA", (from + i).toDouble())
            advanceTimeBy(1_000L)
            runCurrent()
        }
    }

    /** Rides a 10-second class at 200 W for [rideSec] seconds, and leaves the video at [positionSec]. */
    private fun TestScope.rideClass(rideSec: Int, positionSec: Double): RideSessionManager = startClass().also {
        ride(it, rideSec)
        it.classPlayback.setPosition("classA", positionSec)
    }

    @Test
    fun `a class is saved with its name, creator and the player's own length`() = runTest {
        val saved = rideRepository.getRide(rideClass(rideSec = 5, positionSec = 5.0).stop()!!.id)!!

        assertEquals("10 sec Sprint", saved.classTitle)
        assertEquals("Sam Rider", saved.classCreator)
        assertEquals(10, saved.classLengthSec)
        assertEquals(1.0, saved.classOutputKj!!, 0.001)
        assertEquals(false, saved.classFinished)
    }

    @Test
    fun `a class counts as finished from its last tenth`() = runTest {
        assertEquals(false, rideClass(rideSec = 9, positionSec = 9.1).stop()?.classFinished)
        assertEquals(true, rideClass(rideSec = 9, positionSec = 9.2).stop()?.classFinished)
    }

    @Test
    fun `riding on after a class leaves it finished, without adding to its output`() = runTest {
        // Ended from the floating card, which doesn't know the video is over.
        val manager = rideClass(rideSec = 10, positionSec = 10.0)
        manager.classPlayback.setStage("classA", ClassStage.COOLDOWN)
        ride(manager, sec = 5, from = null)
        val saved = manager.stop()!!

        assertEquals(true, saved.classFinished)
        assertEquals(3.0, saved.outputKj, 0.001)
        assertEquals(2.0, saved.classOutputKj!!, 0.001)
    }

    @Test
    fun `a class whose player never reported anything uses the listed length`() = runTest {
        val manager = RideSessionManager(fakeBikeDataSource, rideRepository, backgroundScope) { 0L }
        manager.start(
            profileId, videoId = "classA", classInfo = ClassInfo("Live ride", "Sam Rider", lengthSec = 1800),
            entry = RideEntry.CLASSES, route = false,
        )
        val saved = manager.stop()!!

        assertEquals(1800, saved.classLengthSec)
        assertEquals(false, saved.classFinished)
        assertNull("nothing to compare later", saved.classOutputKj)
    }

    // --- Racing the rider's best take --------------------------------------------------------

    private suspend fun RideSessionManager.rivals() = raceRivals(lengthSec = 10) { it < 60 }

    @Test
    fun `each second is saved with its place in the class, and none while the video stands still`() = runTest {
        val manager = startClass()
        ride(manager, sec = 4)
        ride(manager, sec = 6, from = null)
        ride(manager, sec = 2, from = 4)
        val saved = manager.stop()!!

        // The player goes quiet for 2 s between reports, so a stall shows after a few seconds.
        assertEquals(listOf(0, 1, 2, 3, 4, 5, 6, null, null, null, 4, 5), rideRepository.getSamples(saved.id).map { it.classSec })
        assertEquals(1.8, saved.classOutputKj!!, 0.001)
        assertEquals(2.4, saved.outputKj, 0.001)
    }

    @Test
    fun `the race is against the rider's own best finished take`() = runTest {
        val sam = ProfileRepository(db.profileDao()).createProfile(
            Profile(name = "Sam", avatarEmoji = "🚴", avatarColor = 0, weightKg = null, ftp = null),
        )
        suspend fun take(watts: Int, finished: Boolean = true, rider: Long = profileId) =
            startClass(rider).let { ride(it, sec = 10, watts = watts); it.stop(classFinished = finished) }
        assertEquals("the first take has nothing to race", emptyMap<Racer, ClassPace>(), startClass().rivals())
        take(watts = 100)
        take(watts = 200)
        take(watts = 150)
        take(watts = 300, finished = false)
        take(watts = 400, rider = sam)

        val manager = startClass()
        // It's also the best of its length, and one ride isn't raced twice.
        val best = manager.rivals().also { assertEquals(setOf(Racer.THIS_CLASS), it.keys) }.getValue(Racer.THIS_CLASS)
        assertNull("the class isn't playing yet", best.leadKj(manager.liveAggregates.value))
        ride(manager, sec = 5, watts = 250)
        assertEquals(0.25, best.leadKj(manager.liveAggregates.value)!!, 0.001)

        // What the race ends on is what the summary says.
        ride(manager, sec = 5, from = 5, watts = 100)
        val saved = manager.stop(classFinished = true)!!
        assertEquals(-0.25, best.leadKj(manager.liveAggregates.value)!!, 0.001)
        assertEquals(-0.25, saved.classOutputKj!! - rideRepository.getFinishedTakes(profileId, "classA").maxOf { it.classOutputKj!! }, 0.001)
    }

    @Test
    fun `the best class of the same length races at an even pace`() = runTest {
        suspend fun other(kj: Double, lengthSec: Int = 1800, finished: Boolean = true) = rideRepository.saveRide(
            Ride(
                profileId = profileId, startEpochMs = 0, durationSec = lengthSec, avgCadence = 0, maxCadence = 0, avgPower = 0, maxPower = 0,
                avgResistance = 0, outputKj = kj, calories = null, videoId = "other", classLengthSec = lengthSec, classFinished = finished, classOutputKj = kj,
            ),
            emptyList(),
        )
        other(kj = 90.0)
        other(kj = 100.0)
        other(kj = 200.0, finished = false)
        other(kj = 300.0, lengthSec = 3600)

        val rivals = startClass().raceRivals(lengthSec = 2000) { it < 3000 }

        assertEquals(setOf(Racer.LENGTH_BEST), rivals.keys)
        assertEquals(-50.0, rivals.getValue(Racer.LENGTH_BEST).leadKj(LiveAggregates(classSec = 999))!!, 0.001)
    }

    @Test
    fun `after a reset the old bests are nobody to race, only a record to set again`() = runTest {
        startClass().let { ride(it, sec = 10); it.stop(classFinished = true) }
        val manager = startClass()
        assertEquals("never reset", emptyMap<Racer, Double>(), manager.bestsBeforeReset { it < 60 })

        rideRepository.resetPrs(profileId)

        assertEquals(emptyMap<Racer, ClassPace>(), manager.rivals())
        val old = rideRepository.getFinishedTakes(profileId, "classA").single().classOutputKj!!
        assertEquals(mapOf(Racer.THIS_CLASS to old, Racer.LENGTH_BEST to old), manager.bestsBeforeReset { it < 60 })
    }

    @Test
    fun `a pause doesn't move the race`() = runTest {
        startClass().let { ride(it, sec = 10); it.stop(classFinished = true) }
        val manager = startClass()
        val best = manager.rivals().getValue(Racer.THIS_CLASS)
        ride(manager, sec = 4)
        manager.pause()
        advanceTimeBy(600_000L)
        manager.resume()
        ride(manager, sec = 4, from = 4)

        assertEquals(0.0, best.leadKj(manager.liveAggregates.value)!!, 0.001)
    }

    @Test
    fun `there is nothing to race without a class, or when the takes can't be read`() = runTest {
        val justRide = RideSessionManager(fakeBikeDataSource, rideRepository, backgroundScope) { 0L }
        assertTrue(justRide.rivals().isEmpty())
        justRide.start(profileId, entry = RideEntry.HOME_QUICK_START, route = false)
        assertTrue(justRide.rivals().isEmpty())

        val manager = startClass()
        db.openHelper.writableDatabase.execSQL("ALTER TABLE rides RENAME TO broken")
        assertTrue(manager.rivals().isEmpty())
        assertEquals(RideSessionState.Active, manager.state.value)
    }

    private fun TestScope.startJustRide(sec: Int): RideSessionManager = RideSessionManager(fakeBikeDataSource, rideRepository, backgroundScope) { 0L }.also {
        it.setGoal(RideGoal.Duration(sec))
        it.start(profileId, entry = RideEntry.HOME_QUICK_START, route = false)
    }

    @Test
    fun `a timed Just Ride counts until its time is up, and riding on adds nothing`() = runTest {
        val manager = startJustRide(sec = 10)
        ride(manager, sec = 14, from = null)
        val saved = manager.stop()!!

        assertEquals(true, saved.classFinished)
        assertEquals(2.0, saved.classOutputKj!!, 0.001)
        assertEquals(2.8, saved.outputKj, 0.001)
        assertNull("no class is 10 seconds long", saved.classLengthSec)
        assertEquals((0..9).toList() + List(4) { null }, rideRepository.getSamples(saved.id).map { it.classSec })

        assertEquals("cut short", false, startJustRide(sec = 10).also { ride(it, sec = 9, from = null) }.stop()?.classFinished)
        assertEquals("as long as a class", 1200, startJustRide(sec = 1200).stop()?.classLengthSec)
    }

    @Test
    fun `a timed Just Ride races the best one of the same time, second by second`() = runTest {
        suspend fun justRide(sec: Int, watts: Int, rideSec: Int = sec) =
            startJustRide(sec).let { ride(it, sec = rideSec, from = null, watts = watts); it.stop() }
        justRide(sec = 10, watts = 100, rideSec = 30)
        justRide(sec = 10, watts = 200)
        justRide(sec = 10, watts = 300, rideSec = 9)
        justRide(sec = 12, watts = 400)
        startClass().let { ride(it, sec = 10, watts = 500); it.stop(classFinished = true) }

        // Asked of another ride: the clock of the one that races must not run while the takes are read.
        val rivals = startJustRide(sec = 10).rivals()
        val manager = startJustRide(sec = 10)
        assertEquals("a time of one's own is only compared with itself", setOf(Racer.THIS_CLASS), rivals.keys)
        ride(manager, sec = 5, from = null, watts = 250)
        assertEquals(0.25, rivals.getValue(Racer.THIS_CLASS).leadKj(manager.liveAggregates.value)!!, 0.001)
    }

    @Test
    fun `a Just Ride as long as a class and the class race each other`() = runTest {
        suspend fun saved(kj: Double, videoId: String?) = rideRepository.saveRide(
            Ride(
                profileId = profileId, startEpochMs = 0, durationSec = 1800, avgCadence = 0, maxCadence = 0, avgPower = 0, maxPower = 0, avgResistance = 0,
                outputKj = kj, calories = null, videoId = videoId, goalSec = 1800.takeIf { videoId == null }, classLengthSec = 1800, classFinished = true, classOutputKj = kj,
            ),
            emptyList(),
        )
        saved(kj = 100.0, videoId = "other")
        assertEquals(100.0, startJustRide(sec = 1800).raceRivals(1800) { it == 1800 }.getValue(Racer.LENGTH_BEST).finalKj, 0.001)
        saved(kj = 200.0, videoId = null)
        assertEquals(200.0, startClass().raceRivals(1800) { it == 1800 }.getValue(Racer.LENGTH_BEST).finalKj, 0.001)
    }

    @Test
    fun `a game ride has no race, even with a time to ride`() = runTest {
        val manager = RideSessionManager(fakeBikeDataSource, rideRepository, backgroundScope) { 0L }
        manager.setGoal(RideGoal.Duration(10))
        manager.start(profileId, gamePlan = "demo", entry = RideEntry.HOME_QUICK_START, route = false)
        ride(manager, sec = 10, from = null)

        assertTrue(manager.rivals().isEmpty())
        assertNull(manager.stop()!!.classFinished)
    }

    @Test
    fun `a ride without a class has no class details, even after one with`() = runTest {
        val manager = rideClass(rideSec = 5, positionSec = 5.0)
        manager.stop()
        manager.reset()
        manager.start(profileId, entry = RideEntry.HOME_QUICK_START, route = false)
        val saved = manager.stop()!!

        assertEquals(
            listOf(null, null, null, null, null),
            listOf(saved.classTitle, saved.classCreator, saved.classLengthSec, saved.classFinished, saved.classOutputKj),
        )
    }

    @Test
    fun `ride tracks maxResistance and snapshots FTP at ride start`() = runTest {
        var profileFtp: Int? = 215
        val manager = RideSessionManager(
            bikeDataSource = fakeBikeDataSource,
            rideRepository = rideRepository,
            scope = backgroundScope,
            ftpWattsSnapshot = { profileFtp },
        )
        manager.start(profileId, entry = RideEntry.HOME_QUICK_START, route = false)
        fakeBikeDataSource.setMetrics(cadenceRpm = 85, resistancePercent = 42, powerWatts = 180, speedMph = 18.0)
        advanceTimeBy(1_000L)
        runCurrent()
        fakeBikeDataSource.setMetrics(cadenceRpm = 90, resistancePercent = 58, powerWatts = 240, speedMph = 20.0)
        advanceTimeBy(1_000L)
        runCurrent()
        // Profile FTP changes mid-ride; saved ride must keep the ride-start FTP snapshot (215 W).
        profileFtp = 250
        fakeBikeDataSource.setMetrics(cadenceRpm = 80, resistancePercent = 35, powerWatts = 140, speedMph = 16.0)
        advanceTimeBy(1_000L)
        runCurrent()

        assertEquals(58, manager.liveAggregates.value.maxResistance)
        val saved = manager.stop()!!
        assertEquals(215, saved.ftpWatts)
    }

    @Test
    fun `ftpWattsSnapshot exception degrades gracefully to null without failing save`() = runTest {
        val manager = RideSessionManager(
            bikeDataSource = fakeBikeDataSource,
            rideRepository = rideRepository,
            scope = backgroundScope,
            ftpWattsSnapshot = { error("db busy") },
        )
        manager.start(profileId, entry = RideEntry.HOME_QUICK_START, route = false)
        fakeBikeDataSource.setMetrics(cadenceRpm = 80, resistancePercent = 40, powerWatts = 150, speedMph = 17.0)
        advanceTimeBy(1_000L)
        runCurrent()

        val saved = manager.stop()!!
        assertNull(saved.ftpWatts)
    }
}
