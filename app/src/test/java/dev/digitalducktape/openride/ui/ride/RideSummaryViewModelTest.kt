@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package dev.digitalducktape.openride.ui.ride

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.digitalducktape.openride.core.data.GameResult
import dev.digitalducktape.openride.core.data.InMemoryDatabaseRule
import dev.digitalducktape.openride.core.data.Profile
import dev.digitalducktape.openride.core.data.ProfileRepository
import dev.digitalducktape.openride.core.data.Ride
import dev.digitalducktape.openride.core.data.RideRepository
import dev.digitalducktape.openride.core.data.RideSample
import dev.digitalducktape.openride.core.ride.ClassStage
import dev.digitalducktape.openride.core.ride.FakeBikeDataSource
import dev.digitalducktape.openride.core.ride.NewRecord
import dev.digitalducktape.openride.core.ride.RideSessionManager
import dev.digitalducktape.openride.core.ride.RideSessionState
import dev.digitalducktape.openride.core.telemetry.DeletedRideType
import dev.digitalducktape.openride.core.telemetry.ExportFormat
import dev.digitalducktape.openride.core.telemetry.RecordingTelemetry
import dev.digitalducktape.openride.core.telemetry.RideDeleted
import dev.digitalducktape.openride.core.telemetry.RideEntry
import dev.digitalducktape.openride.core.telemetry.RideExport
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RideSummaryViewModelTest {

    @get:Rule val database = InMemoryDatabaseRule()
    private val db get() = database.db
    private lateinit var rideRepository: RideRepository
    private lateinit var profileRepository: ProfileRepository
    private var profileId: Long = 0L

    @Before
    fun setUp() = runTest {
        rideRepository = RideRepository(db, db.rideDao())
        profileRepository = ProfileRepository(db.profileDao())
        profileId = profileRepository.createProfile(
            Profile(name = "Ed", avatarEmoji = "🚴", avatarColor = 0xFF00AAFF.toInt(), weightKg = null, ftp = null),
        )
    }

    @Test
    fun `load fetches the ride by id`() = runTest {
        val manager = RideSessionManager(FakeBikeDataSource(), rideRepository, backgroundScope) { 0L }
        manager.start(profileId, entry = RideEntry.HOME_QUICK_START, route = false)
        advanceTimeBy(2_000)
        runCurrent()
        val ride = manager.stop()
        requireNotNull(ride)

        val viewModel = RideSummaryViewModel(rideRepository, profileRepository, manager, ride.id)
        viewModel.load()

        assertNotNull(viewModel.ride.value)
        assertEquals(ride.id, viewModel.ride.value?.id)
    }

    @Test
    fun `load also fetches the ride's full sample series`() = runTest {
        val fakeBikeDataSource = FakeBikeDataSource()
        val manager = RideSessionManager(fakeBikeDataSource, rideRepository, backgroundScope) { 0L }
        manager.start(profileId, entry = RideEntry.HOME_QUICK_START, route = false)
        fakeBikeDataSource.setMetrics(cadenceRpm = 90, resistancePercent = 50, powerWatts = 200)
        advanceTimeBy(3_000)
        runCurrent()
        val ride = manager.stop()
        requireNotNull(ride)

        val viewModel = RideSummaryViewModel(rideRepository, profileRepository, manager, ride.id)
        viewModel.load()

        assertEquals(3, viewModel.samples.value.size)
        assertEquals((0 until 3).toList(), viewModel.samples.value.map { it.tSec })
        assertTrue(viewModel.samples.value.all { it.power == 200 })
    }

    @Test
    fun `a game ride loads its badge and segment results`() = runTest {
        val gameRides = RideRepository(db, db.rideDao(), db.gameResultDao())
        val rideId = gameRides.saveRide(
            Ride(
                profileId = profileId, startEpochMs = 0, durationSec = 1210, avgCadence = 80, maxCadence = 90,
                avgPower = 150, maxPower = 200, avgResistance = 40, outputKj = 180.0, calories = 173,
                gamePlan = "just-ride:demo:minutes:20",
            ),
            emptyList(),
        )
        db.gameResultDao().insertAll(listOf(GameResult(rideId, 0, "demo", "free", "standard", 0, 1200, 900.0, 2, null, false, "{}")))
        val manager = RideSessionManager(FakeBikeDataSource(), gameRides, backgroundScope) { 0L }

        val viewModel = RideSummaryViewModel(gameRides, profileRepository, manager, rideId)
        viewModel.load()

        assertEquals("Demo · 20 min", viewModel.gameBadge.value)
        assertEquals(listOf("1. Demo"), viewModel.gameResults.value.map { it.title })
        assertEquals(2, viewModel.gameResults.value.single().stars)
    }

    @Test
    fun `an ordinary ride has no game results`() = runTest {
        val manager = RideSessionManager(FakeBikeDataSource(), rideRepository, backgroundScope) { 0L }
        manager.start(profileId, entry = RideEntry.HOME_QUICK_START, route = false)
        advanceTimeBy(1_000)
        runCurrent()
        val ride = requireNotNull(manager.stop())

        val viewModel = RideSummaryViewModel(rideRepository, profileRepository, manager, ride.id)
        viewModel.load()

        assertNull(viewModel.gameBadge.value)
        assertTrue(viewModel.gameResults.value.isEmpty())
    }

    @Test
    fun `dismiss resets the session when it was Finished`() = runTest {
        val manager = RideSessionManager(FakeBikeDataSource(), rideRepository, backgroundScope) { 0L }
        manager.start(profileId, entry = RideEntry.HOME_QUICK_START, route = false)
        advanceTimeBy(1_000)
        runCurrent()
        val ride = manager.stop()
        requireNotNull(ride)

        val viewModel = RideSummaryViewModel(rideRepository, profileRepository, manager, ride.id)
        viewModel.dismiss()

        assertEquals(RideSessionState.Idle, manager.state.value)
    }

    @Test
    fun `dismiss is a no-op when the session isn't Finished (history detail case)`() = runTest {
        val manager = RideSessionManager(FakeBikeDataSource(), rideRepository, backgroundScope) { 0L }
        manager.start(profileId, entry = RideEntry.HOME_QUICK_START, route = false)
        advanceTimeBy(1_000)
        runCurrent()
        val ride = manager.stop()
        requireNotNull(ride)
        manager.reset() // back to Idle, simulating an unrelated older ride being viewed later

        val viewModel = RideSummaryViewModel(rideRepository, profileRepository, manager, ride.id)
        viewModel.dismiss()

        assertEquals(RideSessionState.Idle, manager.state.value)
    }

    @Test
    fun `dismissing an older summary preserves the pending finished ride`() = runTest {
        val olderId = savedRide()
        val manager = RideSessionManager(FakeBikeDataSource(), rideRepository, backgroundScope) { 0L }
        manager.start(profileId, entry = RideEntry.HOME_QUICK_START, route = false)
        val finished = requireNotNull(manager.stop())
        val viewModel = RideSummaryViewModel(rideRepository, profileRepository, manager, olderId)

        viewModel.dismiss()
        assertEquals(RideSessionState.Finished(finished), manager.state.value)
        viewModel.deleteRide()
        assertEquals(RideSessionState.Finished(finished), manager.state.value)
    }

    // --- FTP suggestion (T13/#13) ------------------------------------------------------------

    private fun longRideOf(power: Int): Ride = Ride(
        profileId = profileId,
        startEpochMs = 0L,
        durationSec = 1200,
        avgCadence = 90,
        maxCadence = 90,
        avgPower = power,
        maxPower = power,
        avgResistance = 50,
        outputKj = power * 1200 / 1000.0,
        calories = null,
    )

    @Test
    fun `suggestedFtp is null for a ride shorter than 20 minutes`() = runTest {
        val manager = RideSessionManager(FakeBikeDataSource(), rideRepository, backgroundScope) { 0L }
        manager.start(profileId, entry = RideEntry.HOME_QUICK_START, route = false)
        advanceTimeBy(5_000)
        runCurrent()
        val ride = manager.stop()
        requireNotNull(ride)

        val viewModel = RideSummaryViewModel(rideRepository, profileRepository, manager, ride.id)
        viewModel.load()

        assertNull(viewModel.suggestedFtp.value)
    }

    @Test
    fun `suggestedFtp is 95pct of the best 20-minute average for a 20-minute-plus ride`() = runTest {
        val samples = (0 until 1200).map { t -> RideSample(rideId = 0L, tSec = t, cadence = 90, resistance = 50, power = 200) }
        val rideId = rideRepository.saveRide(longRideOf(power = 200), samples)
        val manager = RideSessionManager(FakeBikeDataSource(), rideRepository, backgroundScope) { 0L }

        val viewModel = RideSummaryViewModel(rideRepository, profileRepository, manager, rideId)
        viewModel.load()

        assertEquals(190, viewModel.suggestedFtp.value) // 95% of 200W
    }

    private suspend fun TestScope.summaryAtFtp(ftp: Int?): RideSummaryViewModel {
        profileRepository.updateProfile(requireNotNull(profileRepository.getProfile(profileId)).copy(ftp = ftp))
        val samples = (0 until 1200).map { t -> RideSample(rideId = 0L, tSec = t, cadence = 90, resistance = 50, power = 200) }
        val rideId = rideRepository.saveRide(longRideOf(power = 200), samples) // estimates 190 W
        val manager = RideSessionManager(FakeBikeDataSource(), rideRepository, backgroundScope) { 0L }
        return RideSummaryViewModel(rideRepository, profileRepository, manager, rideId).also { it.load() }
    }

    @Test
    fun `an estimate that doesn't beat the rider's FTP is not suggested`() = runTest {
        assertNull(summaryAtFtp(240).suggestedFtp.value)
        assertNull(summaryAtFtp(190).suggestedFtp.value)
    }

    @Test
    fun `a higher estimate is suggested beside the FTP it would replace`() = runTest {
        val viewModel = summaryAtFtp(180)
        assertEquals(190, viewModel.suggestedFtp.value)
        assertEquals(180, viewModel.currentFtp.value)

        viewModel.applySuggestedFtp()

        assertEquals(190, profileRepository.getProfile(profileId)?.ftp)
        assertEquals(180, viewModel.currentFtp.value) // still says what it went up from
    }

    @Test
    fun `applySuggestedFtp updates the profile that logged the ride and flips ftpApplied`() = runTest {
        val samples = (0 until 1200).map { t -> RideSample(rideId = 0L, tSec = t, cadence = 90, resistance = 50, power = 200) }
        val rideId = rideRepository.saveRide(longRideOf(power = 200), samples)
        val manager = RideSessionManager(FakeBikeDataSource(), rideRepository, backgroundScope) { 0L }

        val viewModel = RideSummaryViewModel(rideRepository, profileRepository, manager, rideId)
        viewModel.load()
        assertEquals(false, viewModel.ftpApplied.value)

        viewModel.applySuggestedFtp()

        assertEquals(190, profileRepository.getProfile(profileId)?.ftp)
        assertTrue(viewModel.ftpApplied.value)
    }

    // --- Export (T14/#14) ---------------------------------------------------------------------

    @Test
    fun `tcxContent and sampleCsvContent are null before load`() = runTest {
        val manager = RideSessionManager(FakeBikeDataSource(), rideRepository, backgroundScope) { 0L }
        manager.start(profileId, entry = RideEntry.HOME_QUICK_START, route = false)
        advanceTimeBy(1_000)
        runCurrent()
        val ride = manager.stop()
        requireNotNull(ride)

        val viewModel = RideSummaryViewModel(rideRepository, profileRepository, manager, ride.id)

        assertEquals(null, viewModel.tcxContent())
        assertEquals(null, viewModel.sampleCsvContent())
    }

    @Test
    fun `tcxContent and sampleCsvContent reflect the loaded ride and samples`() = runTest {
        val fakeBikeDataSource = FakeBikeDataSource()
        val manager = RideSessionManager(fakeBikeDataSource, rideRepository, backgroundScope) { 0L }
        manager.start(profileId, entry = RideEntry.HOME_QUICK_START, route = false)
        fakeBikeDataSource.setMetrics(cadenceRpm = 90, resistancePercent = 50, powerWatts = 200)
        advanceTimeBy(2_000)
        runCurrent()
        val ride = manager.stop()
        requireNotNull(ride)

        val viewModel = RideSummaryViewModel(rideRepository, profileRepository, manager, ride.id)
        viewModel.load()

        val tcx = viewModel.tcxContent()
        requireNotNull(tcx)
        assertTrue(tcx.contains("TrainingCenterDatabase"))
        assertTrue(tcx.contains("<Watts>200</Watts>"))

        val csv = viewModel.sampleCsvContent()
        requireNotNull(csv)
        assertEquals("t_sec,cadence,resistance,power\n0,90,50,200\n1,90,50,200\n", csv)
    }

    @Test
    fun `applySuggestedFtp is a no-op when the ride is too short to have a suggestion`() = runTest {
        val manager = RideSessionManager(FakeBikeDataSource(), rideRepository, backgroundScope) { 0L }
        manager.start(profileId, entry = RideEntry.HOME_QUICK_START, route = false)
        advanceTimeBy(5_000)
        runCurrent()
        val ride = manager.stop()
        requireNotNull(ride)

        val viewModel = RideSummaryViewModel(rideRepository, profileRepository, manager, ride.id)
        viewModel.load()
        viewModel.applySuggestedFtp()

        assertEquals(null, profileRepository.getProfile(profileId)?.ftp)
        assertEquals(false, viewModel.ftpApplied.value)
    }

    @Test
    fun `deleteRide removes the ride from history and clears a finished session`() = runTest {
        val manager = RideSessionManager(FakeBikeDataSource(), rideRepository, backgroundScope) { 0L }
        manager.start(profileId, entry = RideEntry.HOME_QUICK_START, route = false)
        advanceTimeBy(2_000)
        runCurrent()
        val ride = requireNotNull(manager.stop())
        val viewModel = RideSummaryViewModel(rideRepository, profileRepository, manager, ride.id)
        viewModel.load()

        viewModel.deleteRide()

        assertNull(rideRepository.getRide(ride.id))
        assertTrue(rideRepository.getSamples(ride.id).isEmpty())
        assertNull(viewModel.ride.value)
        assertNull(viewModel.tcxContent())
        assertEquals(RideSessionState.Idle, manager.state.value)
    }

    private suspend fun savedRide(videoId: String? = null, gamePlan: String? = null): Long =
        RideRepository(db, db.rideDao(), db.gameResultDao()).saveRide(
            Ride(
                profileId = profileId, startEpochMs = 0, durationSec = 600, avgCadence = 80, maxCadence = 90,
                avgPower = 150, maxPower = 200, avgResistance = 40, outputKj = 90.0, calories = 80,
                videoId = videoId, gamePlan = gamePlan,
            ),
            emptyList(),
        )

    private suspend fun TestScope.deleteWith(telemetry: RecordingTelemetry, rideId: Long) {
        val manager = RideSessionManager(FakeBikeDataSource(), rideRepository, backgroundScope) { 0L }
        val viewModel = RideSummaryViewModel(rideRepository, profileRepository, manager, rideId, telemetry)
        viewModel.load()
        viewModel.deleteRide()
    }

    @Test
    fun `deleting a plain ride reports just_ride`() = runTest {
        val telemetry = RecordingTelemetry()
        deleteWith(telemetry, savedRide())
        assertEquals(listOf(RideDeleted(DeletedRideType.JUST_RIDE)), telemetry.events)
    }

    @Test
    fun `deleting a class ride reports class`() = runTest {
        val telemetry = RecordingTelemetry()
        deleteWith(telemetry, savedRide(videoId = "abc"))
        assertEquals(listOf(RideDeleted(DeletedRideType.CLASS)), telemetry.events)
    }

    @Test
    fun `deleting a games ride reports games`() = runTest {
        val telemetry = RecordingTelemetry()
        deleteWith(telemetry, savedRide(gamePlan = "circuit-20"))
        assertEquals(listOf(RideDeleted(DeletedRideType.GAMES)), telemetry.events)
    }

    @Test
    fun `exporting reports the format only when there is something to export`() = runTest {
        val telemetry = RecordingTelemetry()
        val manager = RideSessionManager(FakeBikeDataSource(), rideRepository, backgroundScope) { 0L }
        val viewModel = RideSummaryViewModel(rideRepository, profileRepository, manager, savedRide(), telemetry)

        viewModel.tcxContent()
        viewModel.sampleCsvContent()
        assertEquals(emptyList<Any>(), telemetry.events)

        viewModel.load()
        viewModel.tcxContent()
        viewModel.sampleCsvContent()
        assertEquals(listOf(RideExport(ExportFormat.TCX), RideExport(ExportFormat.CSV_RIDE)), telemetry.events)
    }

    @Test
    fun `load finds the earlier takes of the ride's class`() = runTest {
        suspend fun take(at: Long) = rideRepository.saveRide(
            Ride(
                profileId = profileId, startEpochMs = at, durationSec = 1800, avgCadence = 80, maxCadence = 90, avgPower = 150,
                maxPower = 200, avgResistance = 40, outputKj = 270.0, calories = null, videoId = "classA", classFinished = true,
            ),
            emptyList(),
        )
        val first = take(1_000)
        val second = take(2_000)
        take(3_000)
        val manager = RideSessionManager(FakeBikeDataSource(), rideRepository, backgroundScope) { 0L }

        val viewModel = RideSummaryViewModel(rideRepository, profileRepository, manager, second)
        viewModel.load()

        assertEquals(listOf(first), viewModel.earlierTakes.value.map { it.id })
    }

    @Test
    fun `a record counts against the class and every other of its length`() = runTest {
        suspend fun ride(at: Long, video: String, kj: Double, finished: Boolean = true, lengthSec: Int? = 1_800) = rideRepository.saveRide(
            Ride(
                profileId = profileId, startEpochMs = at, durationSec = 1800, avgCadence = 80, maxCadence = 90, avgPower = 150,
                maxPower = 200, avgResistance = 40, outputKj = kj, calories = null, videoId = video, classFinished = finished,
                classOutputKj = kj, classLengthSec = lengthSec,
            ),
            emptyList(),
        )
        suspend fun recordOf(id: Long) = RideSummaryViewModel(
            rideRepository, profileRepository, RideSessionManager(FakeBikeDataSource(), rideRepository, backgroundScope) { 0L }, id,
        ).apply { load() }.also { assertFalse("not just ridden", it.celebrate) }.record.value

        assertNull("the first of its length has nothing to beat", recordOf(ride(1_000, "a", 200.0)))
        ride(2_000, "long", 900.0, lengthSec = 3_600)
        ride(3_000, "a", 900.0, finished = false)
        assertEquals(NewRecord(210.0, overClass = null, overLength = 10.0), recordOf(ride(4_000, "b", 210.0)))
        assertEquals(NewRecord(205.0, overClass = 5.0, overLength = null), recordOf(ride(5_000, "a", 205.0)))
        assertEquals(NewRecord(220.0, overClass = 15.0, overLength = 10.0), recordOf(ride(6_000, "a", 220.0)))
        assertEquals("length unknown", NewRecord(230.0, overClass = 10.0, overLength = null), recordOf(ride(7_000, "a", 230.0, lengthSec = null)))
        assertNull(recordOf(ride(8_000, "a", 150.0)))
        assertNull("cut short", recordOf(ride(9_000, "a", 950.0, finished = false)))
    }

    @Test
    fun `the summary celebrates only a class that skipped its own complete screen`() = runTest {
        suspend fun celebrates(videoEnded: Boolean): Boolean {
            val manager = RideSessionManager(FakeBikeDataSource(), rideRepository, backgroundScope) { 0L }
            manager.start(profileId, videoId = "classA", entry = RideEntry.CLASSES, route = false)
            advanceTimeBy(2_000)
            runCurrent()
            if (videoEnded) manager.classPlayback.setStage("classA", ClassStage.COMPLETE)
            val ride = requireNotNull(manager.stop(classFinished = true))
            val viewModel = RideSummaryViewModel(rideRepository, profileRepository, manager, ride.id)
            viewModel.load()
            return viewModel.celebrate
        }
        assertTrue(celebrates(videoEnded = false))
        assertFalse(celebrates(videoEnded = true))
    }

    @Test
    fun `the first ride back after a reset is a record, and the old ones no longer are`() = runTest {
        suspend fun ride(at: Long, kj: Double) = rideRepository.saveRide(
            Ride(
                profileId = profileId, startEpochMs = at, durationSec = 1800, avgCadence = 80, maxCadence = 90, avgPower = 150,
                maxPower = 200, avgResistance = 40, outputKj = kj, calories = null, videoId = "a", classFinished = true,
                classOutputKj = kj, classLengthSec = 1_800,
            ),
            emptyList(),
        )
        suspend fun summaryOf(id: Long) = RideSummaryViewModel(
            rideRepository, profileRepository, RideSessionManager(FakeBikeDataSource(), rideRepository, backgroundScope) { 0L }, id,
        ).apply { load() }
        ride(1_000, 200.0)
        val old = ride(2_000, 220.0)
        assertEquals(20.0, summaryOf(old).record.value!!.overClass!!, 0.001)

        rideRepository.resetPrs(profileId)

        assertNull(summaryOf(old).record.value)
        assertEquals(NewRecord(150.0, overClass = 150.0, overLength = 150.0, bestEver = false), summaryOf(ride(3_000, 150.0)).record.value)
        assertEquals("only since the reset", listOf(150.0), summaryOf(ride(4_000, 140.0)).earlierTakes.value.map { it.classOutputKj })
        assertEquals(NewRecord(230.0, overClass = 80.0, overLength = 80.0, bestEver = true), summaryOf(ride(5_000, 230.0)).record.value)
    }

    @Test
    fun `a timed Just Ride has records of its own, and celebrates them once`() = runTest {
        suspend fun ride(at: Long, kj: Double, minutes: Int = 30, video: String? = null) = rideRepository.saveRide(
            Ride(
                profileId = profileId, startEpochMs = at, durationSec = minutes * 60, avgCadence = 80, maxCadence = 90, avgPower = 150, maxPower = 200,
                avgResistance = 40, outputKj = kj, calories = null, videoId = video, classFinished = true, classOutputKj = kj,
                classLengthSec = (minutes * 60).takeIf { minutes == 30 }, goalSec = (minutes * 60).takeIf { video == null },
            ),
            emptyList(),
        )
        suspend fun recordOf(id: Long) = RideSummaryViewModel(
            rideRepository, profileRepository, RideSessionManager(FakeBikeDataSource(), rideRepository, backgroundScope) { 0L }, id,
        ).apply { load() }.record.value

        ride(1_000, 200.0, video = "a")
        assertNull(recordOf(ride(2_000, 150.0)))
        assertEquals(NewRecord(160.0, overClass = 10.0, overLength = null), recordOf(ride(3_000, 160.0)))
        assertEquals(NewRecord(210.0, overClass = 50.0, overLength = 10.0), recordOf(ride(4_000, 210.0)))
        assertNull("another time", recordOf(ride(5_000, 300.0, minutes = 25)))
        assertEquals("never the best of a length", NewRecord(310.0, overClass = 10.0, overLength = null), recordOf(ride(6_000, 310.0, minutes = 25)))

        suspend fun celebrates(seen: Boolean): Boolean {
            val manager = RideSessionManager(FakeBikeDataSource(), rideRepository, backgroundScope) { 0L }
            manager.start(profileId, entry = RideEntry.HOME_QUICK_START, route = false)
            manager.recordCelebrated = seen
            return RideSummaryViewModel(rideRepository, profileRepository, manager, requireNotNull(manager.stop()).id).celebrate
        }
        assertTrue("the time was up while the rider was in another app", celebrates(seen = false))
        assertFalse(celebrates(seen = true))
    }
}
