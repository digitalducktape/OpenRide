@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package dev.digitalducktape.openride.core.ride

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.digitalducktape.openride.core.data.FtpHistoryRepository
import dev.digitalducktape.openride.core.data.FtpSource
import dev.digitalducktape.openride.core.data.FtpTestStatus
import dev.digitalducktape.openride.core.data.InMemoryDatabaseRule
import dev.digitalducktape.openride.core.data.Profile
import dev.digitalducktape.openride.core.data.ProfileRepository
import dev.digitalducktape.openride.core.data.RideRepository
import dev.digitalducktape.openride.core.sensor.BikeMetrics
import dev.digitalducktape.openride.core.sensor.ConnectionState
import dev.digitalducktape.openride.core.telemetry.RideEntry
import dev.digitalducktape.openride.ui.ride.CheckeredFlagMath
import dev.digitalducktape.openride.ui.ride.FtpFinishKind
import dev.digitalducktape.openride.ui.ride.FtpFinishModel
import dev.digitalducktape.openride.ui.ride.FtpTestHudLabels
import dev.digitalducktape.openride.ui.ride.InRideUiState
import dev.digitalducktape.openride.ui.ride.IntervalLabels
import dev.digitalducktape.openride.ui.ride.RideSummaryViewModel
import dev.digitalducktape.openride.ui.ride.miniFireworksOffsetPx
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FtpTestWorkoutTest {
    @get:Rule val database = InMemoryDatabaseRule()

    @Test
    fun `default 20-min FTP test has 39-minute structure, 4-step cooldown, locked scored block, and expected cues`() {
        val test = FtpTestWorkout(targetFtpWatts = 200)
        assertEquals(39 * 60, test.totalSec)
        assertEquals(13, test.segments.size) // warm-up + 3*(opener+easy) + settle + scored + 4 cooldown steps
        assertEquals(4, test.cooldownStepCount)
        assertEquals(211, test.targetScoredAvgWatts) // 200 / 0.95 = 210.52 -> 211

        val scored = test.scoredSegment!!
        assertEquals(14 * 60, scored.startSec)
        assertEquals(20 * 60, scored.durationSec)
        assertFalse(scored.skippable)
        assertTrue(scored.scored)

        val cooldownSteps = test.segments.filter { it.kind == IntervalKind.Cooldown }
        assertEquals(listOf(90, 90, 60, 60), cooldownSteps.map { it.durationSec })
        assertEquals(listOf(85..95, 75..85, 65..75, 55..65), cooldownSteps.map { it.effectiveCadence })
        assertEquals(listOf(25, 20, 15, 10), cooldownSteps.map { it.maxResistancePct })
        assertEquals(listOf(false, true, true, true), cooldownSteps.map { it.quietTransition })
        assertTrue(cooldownSteps.all { it.gentleCadence })

        // Cannot skip out of the scored block, and cannot skip back into it from cooldown.
        assertEquals(scored.startSec + 100, test.skipForward(scored.startSec + 100))
        assertEquals(scored.startSec + 100, test.skipBack(scored.startSec + 100))
        assertEquals(scored.endSec, test.skipBack(scored.endSec + 2))

        // Key audio cues during the test and stepped cooldown (no 3-2-1 before steps 2..4, soft CooldownStep chime on boundary).
        assertEquals(IntervalBeep.Countdown, test.beepAt(scored.startSec - 1))
        assertEquals(IntervalBeep.Go, test.beepAt(scored.startSec))
        assertEquals(IntervalBeep.HalfwayTick, test.beepAt(scored.startSec + 600))
        assertEquals(IntervalBeep.FinalMinuteTick, test.beepAt(scored.endSec - 60))
        assertEquals(IntervalBeep.EaseOff, test.beepAt(scored.endSec))

        val step2Start = cooldownSteps[1].startSec
        assertNull(test.beepAt(step2Start - 3))
        assertNull(test.beepAt(step2Start - 2))
        assertNull(test.beepAt(step2Start - 1))
        assertEquals(IntervalBeep.CooldownStep, test.beepAt(step2Start))
        assertEquals(IntervalBeep.CooldownStep, test.beepAt(cooldownSteps[2].startSec))
        assertEquals(IntervalBeep.CooldownStep, test.beepAt(cooldownSteps[3].startSec))
    }

    @Test
    fun `skipping warm-up and ending right after scored block still produces a valid FTP score without opener contamination`() = runTest {
        val rideRepo = RideRepository(database.db, database.db.rideDao())
        val profileId = ProfileRepository(database.db.profileDao()).createProfile(
            Profile(name = "Sam", avatarEmoji = "🚴", avatarColor = 0xFF00AAFF.toInt(), weightKg = 75.0, ftp = 200),
        )
        val source = FakeBikeDataSource()
        var wallMs = 1_700_000_000_000L
        val manager = RideSessionManager(source, rideRepo, backgroundScope, epochMillisProvider = { wallMs })
        val shortTest = FtpTestWorkout(
            targetFtpWatts = 200,
            warmUpSec = 10,
            openerRounds = 1,
            openerSec = 5,
            openerRecoverySec = 5,
            settleSec = 5,
            scoredSec = 10,
            cooldownSec = 10,
        )

        manager.setGoal(RideGoal.FtpTest(shortTest))
        manager.start(profileId = profileId, entry = RideEntry.HOME_QUICK_START, route = false)

        // Blast huge watts in warm-up (500 W) — must NEVER leak into the scored average.
        source.setMetrics(cadenceRpm = 95, resistancePercent = 60, powerWatts = 500, speedMph = 24.0)
        advanceTimeBy(3_000)
        runCurrent()

        // Skip warm-up, opener, easy, settle right into the scored block.
        repeat(4) { manager.skipInterval(forward = true) }
        assertTrue(manager.ftpTestLive.value!!.inScoredBlock)

        // Hold steady 220 W for all 10 seconds of the scored block.
        source.setMetrics(cadenceRpm = 88, resistancePercent = 45, powerWatts = 220, speedMph = 20.0)
        advanceTimeBy(10_000)
        runCurrent()

        // Now in cooldown; live completedOutcome is already latched with exact final FTP score!
        assertFalse(manager.ftpTestLive.value!!.inScoredBlock)
        assertEquals(FtpTestStatus.VALID, manager.ftpTestLive.value!!.completedOutcome?.status)
        assertEquals(220, manager.ftpTestLive.value!!.completedOutcome?.scoredAvgWatts)
        assertEquals(209, manager.ftpTestLive.value!!.completedDerivedFtpWatts)
        source.setMetrics(cadenceRpm = 60, resistancePercent = 20, powerWatts = 50, speedMph = 10.0)
        advanceTimeBy(2_000)
        runCurrent()

        val saved = manager.stop()!!
        assertEquals(FtpTestStatus.VALID, saved.ftpTestStatus)
        assertEquals(220, saved.ftpTestScoredAvgWatts)
        assertEquals(209, FtpTestScorer.derivedFtp(saved.ftpTestScoredAvgWatts!!)) // 220 * 0.95 = 209
    }

    @Test
    fun `cumulative manual pauses over 15s invalidate FTP test while saving ride`() = runTest {
        val rideRepo = RideRepository(database.db, database.db.rideDao())
        val profileId = ProfileRepository(database.db.profileDao()).createProfile(
            Profile(name = "Sam", avatarEmoji = "🚴", avatarColor = 0xFF00AAFF.toInt(), weightKg = 75.0, ftp = 200),
        )
        val source = FakeBikeDataSource()
        var monoMs = 50_000L
        val manager = RideSessionManager(
            source,
            rideRepo,
            backgroundScope,
            epochMillisProvider = { 1_700_000_000_000L },
            elapsedRealtimeProvider = { monoMs },
        )
        val shortTest = FtpTestWorkout(
            targetFtpWatts = 200,
            warmUpSec = 0,
            openerRounds = 0,
            openerSec = 0,
            openerRecoverySec = 0,
            settleSec = 0,
            scoredSec = 10,
            cooldownSec = 0,
        )

        manager.setGoal(RideGoal.FtpTest(shortTest))
        manager.start(profileId = profileId, entry = RideEntry.HOME_QUICK_START, route = false)
        source.setMetrics(cadenceRpm = 88, resistancePercent = 45, powerWatts = 220, speedMph = 20.0)

        advanceTimeBy(3_000); runCurrent()
        // First pause: 9 s (within 15 s budget)
        manager.pause()
        monoMs += 9_000L
        manager.resume()
        assertFalse(manager.ftpTestLive.value!!.manualPauseExceeded)

        advanceTimeBy(3_000); runCurrent()
        // Second pause: 8 s -> cumulative 17 s > 15 s!
        manager.pause()
        monoMs += 8_000L
        manager.resume()
        assertTrue(manager.ftpTestLive.value!!.manualPauseExceeded)

        advanceTimeBy(4_000); runCurrent()
        val saved = manager.stop()!!
        assertEquals(FtpTestStatus.PAUSED_TOO_LONG, saved.ftpTestStatus)
        assertNull(saved.ftpTestScoredAvgWatts)
    }

    @Test
    fun `auto-pause is suppressed during scored block and sensor dropout invalidates score`() = runTest {
        val rideRepo = RideRepository(database.db, database.db.rideDao())
        val profileId = ProfileRepository(database.db.profileDao()).createProfile(
            Profile(name = "Sam", avatarEmoji = "🚴", avatarColor = 0xFF00AAFF.toInt(), weightKg = 75.0, ftp = 200),
        )
        val source = FakeBikeDataSource()
        val manager = RideSessionManager(
            bikeDataSource = source,
            rideRepository = rideRepo,
            scope = backgroundScope,
            autoPauseThresholdSec = 2,
            autoPauseEnabled = { true },
        )
        val shortTest = FtpTestWorkout(
            targetFtpWatts = 200, warmUpSec = 0, openerRounds = 0, openerSec = 0,
            openerRecoverySec = 0, settleSec = 0, scoredSec = 10, cooldownSec = 0,
        )

        manager.setGoal(RideGoal.FtpTest(shortTest))
        manager.start(profileId = profileId, entry = RideEntry.HOME_QUICK_START, route = false)
        source.setMetrics(cadenceRpm = 88, resistancePercent = 45, powerWatts = 220, speedMph = 20.0)
        advanceTimeBy(3_000); runCurrent()

        // Coast for 4 seconds (> autoPauseThresholdSec=2): must NOT auto-pause!
        source.setMetrics(cadenceRpm = 0, resistancePercent = 0, powerWatts = 0, speedMph = 0.0)
        advanceTimeBy(4_000); runCurrent()
        assertEquals(RideSessionState.Active, manager.state.value)

        // Drop sensor for 3 seconds (70% coverage < 95%): must mark SENSOR_DROPOUT.
        source.setConnectionState(ConnectionState.Disconnected)
        advanceTimeBy(3_000); runCurrent()
        val saved = manager.stop()!!
        assertEquals(FtpTestStatus.SENSOR_DROPOUT, saved.ftpTestStatus)
        assertNull(saved.ftpTestScoredAvgWatts)
    }

    @Test
    fun `too-hot pacing nudge fires once after 30s above 110 percent target in opening 5 minutes`() = runTest {
        val rideRepo = RideRepository(database.db, database.db.rideDao())
        val profileId = ProfileRepository(database.db.profileDao()).createProfile(
            Profile(name = "Sam", avatarEmoji = "🚴", avatarColor = 0xFF00AAFF.toInt(), weightKg = 75.0, ftp = 200),
        )
        val source = FakeBikeDataSource()
        val manager = RideSessionManager(source, rideRepo, backgroundScope)
        val extra = mutableListOf<IntervalBeep>()
        val collectJob = backgroundScope.launch { manager.guidedCueEvents.collect { extra += it } }

        val test = FtpTestWorkout(
            targetFtpWatts = 200, warmUpSec = 0, openerRounds = 0, openerSec = 0,
            openerRecoverySec = 0, settleSec = 0, scoredSec = 60, cooldownSec = 0,
        )
        manager.setGoal(RideGoal.FtpTest(test))
        manager.start(profileId = profileId, entry = RideEntry.HOME_QUICK_START, route = false)
        // Target = 211 W; >110% = >232.1 W -> 260 W triggers nudge at 30s, never fires twice.
        source.setMetrics(cadenceRpm = 92, resistancePercent = 52, powerWatts = 260, speedMph = 22.0)
        advanceTimeBy(45_000); runCurrent()
        assertEquals(1, extra.count { it == IntervalBeep.TooHotNudge })
        collectJob.cancel()
    }

    @Test
    fun `requestFtpTest returns Conflict over an active normal Just Ride without clobbering goal`() = runTest {
        val rideRepo = RideRepository(database.db, database.db.rideDao())
        val profileId = ProfileRepository(database.db.profileDao()).createProfile(
            Profile(name = "Sam", avatarEmoji = "🚴", avatarColor = 0xFF00AAFF.toInt(), weightKg = 75.0, ftp = 200),
        )
        val manager = RideSessionManager(FakeBikeDataSource(), rideRepo, backgroundScope)
        val durationGoal = RideGoal.Duration(30 * 60)
        manager.setGoal(durationGoal)
        manager.start(profileId = profileId, entry = RideEntry.HOME_QUICK_START, route = false)

        val result = manager.requestFtpTest(
            profileId = profileId,
            test = FtpTestWorkout(200),
            entry = RideEntry.HOME_QUICK_START,
            route = false,
        )
        assertTrue("Expected Conflict over active normal Just Ride, got $result", result is RideEntryResult.Conflict)
        assertEquals(durationGoal, manager.goal.value)
    }

    @Test
    fun `skipping into the scored block fires Go cue immediately and live3s excludes warm-up watts`() = runTest {
        val rideRepo = RideRepository(database.db, database.db.rideDao())
        val profileId = ProfileRepository(database.db.profileDao()).createProfile(
            Profile(name = "Sam", avatarEmoji = "🚴", avatarColor = 0xFF00AAFF.toInt(), weightKg = 75.0, ftp = 200),
        )
        val source = FakeBikeDataSource()
        val manager = RideSessionManager(source, rideRepo, backgroundScope)
        val cues = mutableListOf<IntervalBeep>()
        val collectJob = backgroundScope.launch { manager.guidedCueEvents.collect { cues += it } }

        val test = FtpTestWorkout(
            targetFtpWatts = 200, warmUpSec = 10, openerRounds = 0, openerSec = 0,
            openerRecoverySec = 0, settleSec = 0, scoredSec = 20, cooldownSec = 0,
        )
        manager.requestFtpTest(profileId, test, RideEntry.HOME_QUICK_START, route = false)
        source.setMetrics(95, 60, 500, 24.0)
        advanceTimeBy(3_000); runCurrent()

        cues.clear()
        manager.skipInterval(forward = true)
        runCurrent()
        assertEquals(listOf(IntervalBeep.Go), cues)

        // First second of scored block at 200 W: live3s must be 200 W, NOT contaminated by 500 W warm-up!
        source.setMetrics(88, 45, 200, 20.0)
        advanceTimeBy(1_000); runCurrent()
        assertEquals(200, manager.ftpTestLive.value!!.live3sWatts)
        collectJob.cancel()
    }

    @Test
    fun `ride summary applies valid FTP test even when FTP goes down and logs TEST_20`() = runTest {
        val db = database.db
        val profileRepo = ProfileRepository(db.profileDao())
        val rideRepo = RideRepository(db, db.rideDao(), db.gameResultDao(), db.ftpHistoryDao())
        val ftpRepo = FtpHistoryRepository(db, db.profileDao(), db.ftpHistoryDao()) { 1_720_000_000_000L }
        val profileId = profileRepo.createProfile(
            Profile(name = "Sam", avatarEmoji = "🚴", avatarColor = 0xFF00AAFF.toInt(), weightKg = 75.0, ftp = 230),
        )
        val rideId = rideRepo.saveRide(
            dev.digitalducktape.openride.core.data.Ride(
                profileId = profileId, startEpochMs = 1_720_000_000_000L, durationSec = 2340,
                avgCadence = 86, maxCadence = 100, avgPower = 195, maxPower = 240, avgResistance = 44,
                outputKj = 456.3, calories = 438, ftpTestScoredAvgWatts = 210, ftpTestStatus = FtpTestStatus.VALID,
            ),
            emptyList(),
        )
        val manager = RideSessionManager(FakeBikeDataSource(), rideRepo, backgroundScope)
        val telemetry = dev.digitalducktape.openride.core.telemetry.RecordingTelemetry()
        val vm = RideSummaryViewModel(rideRepo, profileRepo, manager, rideId, telemetry, ftpHistoryRepository = ftpRepo)
        vm.load()

        assertNull(vm.suggestedFtp.value) // passive estimator disabled on FTP test rides
        assertFalse(vm.ftpApplied.value)
        vm.applySuggestedFtp()

        assertTrue(vm.ftpApplied.value)
        assertEquals(200, profileRepo.getProfile(profileId)?.ftp) // 210 * 0.95 = 199.5 -> 200
        val entry = ftpRepo.getHistory(profileId).single()
        assertEquals(FtpSource.TEST_20, entry.source)
        assertEquals(210, entry.scoredAvgWatts)
        assertEquals(200, entry.ftpWatts)
        assertEquals(
            listOf<Any>(dev.digitalducktape.openride.core.telemetry.FtpSet(dev.digitalducktape.openride.core.telemetry.FtpSetFrom.TEST)),
            telemetry.events,
        )
    }

    @Test
    fun `pacing prompts and band status behave cleanly across quarters`() {
        assertTrue(FtpTestWorkout.pacingPrompt(60, 1200).contains("SETTLE IN"))
        assertTrue(FtpTestWorkout.pacingPrompt(420, 1200).contains("HOLD STEADY"))
        assertTrue(FtpTestWorkout.pacingPrompt(700, 1200).contains("HALFWAY"))
        assertTrue(FtpTestWorkout.pacingPrompt(960, 1200).contains("DIG IN"))
        assertTrue(FtpTestWorkout.pacingPrompt(1150, 1200).contains("FINAL PUSH"))
        assertEquals(FtpTestHudLabels.BandStatus.OnTrack, FtpTestHudLabels.bandStatus(205, 200))
        assertEquals(FtpTestHudLabels.BandStatus.Above, FtpTestHudLabels.bandStatus(215, 200))
        assertEquals(FtpTestHudLabels.BandStatus.Below, FtpTestHudLabels.bandStatus(185, 200))
    }

    @Test
    fun `FTP finish model, checkered flag math, and header status cover all 4 outcome cases cleanly`() {
        val validHigh = FtpTestOutcome(FtpTestStatus.VALID, scoredAvgWatts = 245) // 233 W
        val newBest = FtpFinishModel.from(validHigh, previousFtp = 224)
        assertEquals(FtpFinishKind.NewBest, newBest.kind)
        assertTrue(newBest.showFlag)
        assertEquals("+9 W vs 224 W", newBest.deltaChip)

        val baseline = FtpFinishModel.from(FtpTestOutcome(FtpTestStatus.VALID, 236), previousFtp = null)
        assertEquals(FtpFinishKind.FirstBaseline, baseline.kind)
        assertTrue(baseline.showFlag)
        assertEquals(224, baseline.derivedFtp)

        val lower = FtpFinishModel.from(FtpTestOutcome(FtpTestStatus.VALID, 220), previousFtp = 224)
        assertEquals(FtpFinishKind.Completed, lower.kind)
        assertTrue(lower.showFlag)
        assertNull(lower.deltaChip)

        val invalid = FtpFinishModel.from(FtpTestOutcome(FtpTestStatus.PAUSED_TOO_LONG, null), previousFtp = 224)
        assertEquals(FtpFinishKind.Invalid, invalid.kind)
        assertFalse(invalid.showFlag)

        // Checkered flag math rises from small, waves in the middle, and tucks cleanly back down.
        assertEquals(0f, CheckeredFlagMath.alpha(0f), 0.01f)
        assertEquals(1f, CheckeredFlagMath.alpha(1.2f), 0.01f)
        assertEquals(0f, CheckeredFlagMath.alpha(CheckeredFlagMath.TOTAL_SEC), 0.01f)
        assertTrue(CheckeredFlagMath.scale(1.2f) > CheckeredFlagMath.scale(0f))
        assertTrue(CheckeredFlagMath.waveEnv(1.2f) > 0.95f)
        assertEquals(0f, CheckeredFlagMath.waveEnv(0.1f), 0.01f)

        // Narrow-stage fireworks helper returns null cleanly instead of throwing IllegalArgumentException.
        assertNull(miniFireworksOffsetPx(widthPx = 420f, reachPx = 74f, minOffsetPx = 212f))
        assertTrue((miniFireworksOffsetPx(widthPx = 680f, reachPx = 74f, minOffsetPx = 212f) ?: 0f) >= 212f)

        // Header status updates across warm-up -> measuring FTP -> test done.
        val test = FtpTestWorkout(targetFtpWatts = 224)
        val warmUpState = InRideUiState(elapsedSec = 60, sessionState = RideSessionState.Active, goal = RideGoal.FtpTest(test))
        assertEquals("● Test starts in 13:00", IntervalLabels.ftpHeaderStatus(warmUpState)?.text)

        val scoredState = warmUpState.copy(
            elapsedSec = 900,
            ftpTestLive = FtpTestLiveState(
                inScoredBlock = true, scoredElapsedSec = 60, scoredDurationSec = 1200,
                scoredAvgWatts = 240, live3sWatts = 242, targetWatts = 236, currentProfileFtp = 224,
                projectedFtpWatts = null, pacingPrompt = "", manualPauseExceeded = false, tooHotWarningActive = false,
            ),
        )
        assertEquals("● Measuring FTP", IntervalLabels.ftpHeaderStatus(scoredState)?.text)

        val cooldownState = scoredState.copy(
            elapsedSec = 2050,
            ftpTestLive = scoredState.ftpTestLive!!.copy(inScoredBlock = false, completedOutcome = validHigh),
        )
        assertEquals("✓ Test done · FTP 233 W (+9)", IntervalLabels.ftpHeaderStatus(cooldownState)?.text)
    }

    @Test
    fun `flash events fire on automatic transitions and cooldown steps, never on countdowns or manual skips`() = runTest {
        val rideRepo = RideRepository(database.db, database.db.rideDao())
        val profileId = ProfileRepository(database.db.profileDao()).createProfile(
            Profile(name = "Sam", avatarEmoji = "🚴", avatarColor = 0xFF00AAFF.toInt(), weightKg = 75.0, ftp = 200),
        )
        val source = FakeBikeDataSource()
        val manager = RideSessionManager(source, rideRepo, backgroundScope)
        val flashes = mutableListOf<GuidedFlashEvent>()
        val collectJob = backgroundScope.launch { manager.guidedFlashEvents.collect { flashes += it } }

        val test = FtpTestWorkout(
            targetFtpWatts = 200, warmUpSec = 5, openerRounds = 0, openerSec = 0,
            openerRecoverySec = 0, settleSec = 0, scoredSec = 5, cooldownSec = 40,
        )
        manager.requestFtpTest(profileId, test, RideEntry.HOME_QUICK_START, route = false)
        source.setMetrics(90, 45, 220, 20.0)

        // Manual skip into scored block -> must NOT emit a flash event!
        manager.skipInterval(forward = true)
        runCurrent()
        assertTrue("Manual skip must not flash", flashes.isEmpty())

        // Tick 5s to complete scored block (EaseOff flash) + 12s into cooldown step 2 (CooldownStep flash).
        advanceTimeBy(17_000); runCurrent()
        assertEquals(listOf(IntervalBeep.EaseOff, IntervalBeep.CooldownStep), flashes.map { it.beep })
        assertFalse(flashes.any { it.beep == IntervalBeep.Countdown })
        collectJob.cancel()
    }
}
