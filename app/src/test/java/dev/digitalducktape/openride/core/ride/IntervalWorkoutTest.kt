@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package dev.digitalducktape.openride.core.ride

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.digitalducktape.openride.core.data.InMemoryDatabaseRule
import dev.digitalducktape.openride.core.data.Profile
import dev.digitalducktape.openride.core.data.ProfileRepository
import dev.digitalducktape.openride.core.data.RideRepository
import dev.digitalducktape.openride.core.sensor.ConnectionState
import dev.digitalducktape.openride.core.telemetry.CueSound
import dev.digitalducktape.openride.core.telemetry.DiscardReason
import dev.digitalducktape.openride.core.telemetry.FtpTestResult
import dev.digitalducktape.openride.core.telemetry.GoalFinishChoice
import dev.digitalducktape.openride.core.telemetry.RecordingTelemetry
import dev.digitalducktape.openride.core.telemetry.RideEnd
import dev.digitalducktape.openride.core.telemetry.RideEntry
import dev.digitalducktape.openride.core.telemetry.RideTelemetryTracker
import dev.digitalducktape.openride.ui.history.Redo
import dev.digitalducktape.openride.ui.history.RideHistoryMapper
import dev.digitalducktape.openride.ui.ride.CountdownBurstMath
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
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
class IntervalWorkoutTest {
    @get:Rule val database = InMemoryDatabaseRule()
    private val w = IntervalWorkout.FourByFour

    @Test
    fun `the 4x4 is 45 minutes in ten parts`() {
        assertEquals(45 * 60, w.totalSec)
        assertEquals(10, w.segments.size)
        assertEquals(listOf(1, 2, 3, 4), w.segments.filter { it.kind == IntervalKind.Hard }.map { it.round })
    }

    @Test
    fun `cues change exactly on the boundary and end with the workout`() {
        assertEquals(600, w.cueAt(0)!!.remainingSec)
        assertEquals(1, w.cueAt(599)!!.remainingSec)
        val hard = w.cueAt(600)!!
        assertEquals(IntervalKind.Hard to 240, hard.segment.kind to hard.remainingSec)
        assertEquals(IntervalKind.Recovery, hard.next!!.kind)
        assertNull(w.cueAt(2_699)!!.next)
        assertNull(w.cueAt(2_700))
    }

    @Test
    fun `beeps count down three, fire Go on Hard and EaseOff on Recovery and end`() {
        assertEquals(
            listOf(null, IntervalBeep.Countdown, IntervalBeep.Countdown, IntervalBeep.Countdown, IntervalBeep.Go, null),
            (596..601).map(w::beepAt),
        )
        assertEquals(IntervalBeep.EaseOff, w.beepAt(840))
        assertEquals(IntervalBeep.EaseOff, w.beepAt(2_700))
        assertNull(w.beepAt(2_701))
        assertNull(w.beepAt(0))
        assertEquals(4, (0..3_000).count { w.beepAt(it) == IntervalBeep.Go })
        assertEquals(6, (0..3_000).count { w.beepAt(it) == IntervalBeep.EaseOff })
        assertEquals(30, (0..3_000).count { w.beepAt(it) == IntervalBeep.Countdown })
    }

    @Test
    fun `skip and back move by whole parts`() {
        assertEquals(600, w.skipForward(10))
        assertEquals(2_700, w.skipForward(2_500))
        assertEquals(600, w.skipBack(700))
        assertEquals(0, w.skipBack(603))
        assertEquals(0, w.skipBack(3))
        assertEquals(2_280, w.skipBack(2_800))
    }

    @Test
    fun `a zero-length part is left out`() {
        val short = w.copy(warmUpSec = 0, cooldownSec = 0)
        assertEquals(8, short.segments.size)
        assertEquals(IntervalKind.Hard, short.cueAt(0)!!.segment.kind)
    }

    @Test
    fun `tone synthesizer produces non-empty fade-enveloped PCM for every cue`() {
        for (beep in IntervalBeep.entries) {
            val pcm = GuidedTonePlayer.synthesizePcm(beep, rate = 44_100)
            assertTrue("Empty PCM for $beep", pcm.isNotEmpty())
            assertEquals(0.toShort(), pcm.first())
            assertTrue("Silent PCM for $beep", pcm.any { it != 0.toShort() })
        }
        val beepsGo = GuidedTonePlayer.synthesizePcm(IntervalBeep.Go, 44_100)
        val preview = GuidedTonePlayer.synthesizePreviewPcm(44_100)
        assertTrue(preview.size > beepsGo.size)
    }

    @Test
    fun `countdown burst math produces 3-2-1-GO and EASE OFF beats with smooth zoom-fade curves`() {
        val beat3 = CountdownBurstMath.beatAt(w, w.cueAt(597), 597)!!
        assertEquals("3", beat3.heroText)
        assertFalse(beat3.isFinal)
        assertEquals(IntervalKind.Hard, beat3.tintKind)

        val beatGo = CountdownBurstMath.beatAt(w, w.cueAt(600), 600)!!
        assertEquals("GO!", beatGo.heroText)
        assertTrue(beatGo.isFinal)

        val beatEase = CountdownBurstMath.beatAt(w, w.cueAt(840), 840)!!
        assertEquals("EASE OFF", beatEase.heroText)
        assertEquals(IntervalKind.Recovery, beatEase.tintKind)

        val beatDone = CountdownBurstMath.beatAt(w, w.cueAt(2_700), 2_700)!!
        assertEquals("DONE!", beatDone.heroText)

        // Scale climbs monotonically and alpha starts at 0, peaks at 1, and fades cleanly to 0.
        assertTrue(CountdownBurstMath.scale(0.14f, false) > CountdownBurstMath.scale(0f, false))
        assertTrue(CountdownBurstMath.scale(1f, false) > CountdownBurstMath.scale(0.14f, false))
        assertEquals(0f, CountdownBurstMath.alpha(0f, false), 0.01f)
        assertEquals(1f, CountdownBurstMath.alpha(0.25f, false), 0.01f)
        assertEquals(0f, CountdownBurstMath.alpha(1f, false), 0.01f)
    }

    @Test
    fun `interval workout persists into workoutJson and restores exact workout for History Ride again`() = runTest {
        val rideRepo = RideRepository(database.db, database.db.rideDao())
        val profileId = ProfileRepository(database.db.profileDao()).createProfile(
            Profile(name = "Sam", avatarEmoji = "🚴", avatarColor = 0xFF00AAFF.toInt(), weightKg = 75.0, ftp = 200),
        )
        val shortWorkout = IntervalWorkout(warmUpSec = 2, rounds = 2, hardSec = 3, recoverySec = 2, cooldownSec = 2)
        val source = FakeBikeDataSource()
        val manager = RideSessionManager(source, rideRepo, backgroundScope)

        manager.setGoal(RideGoal.Intervals(shortWorkout))
        manager.start(profileId = profileId, entry = RideEntry.HOME_QUICK_START, route = false)
        source.setMetrics(85, 35, 130, 16.0); advanceTimeBy(2_000); runCurrent() // warm-up
        source.setMetrics(95, 55, 260, 22.0); advanceTimeBy(3_000); runCurrent() // hard 1
        source.setMetrics(80, 30, 110, 15.0); advanceTimeBy(2_000); runCurrent() // rec 1
        source.setMetrics(92, 52, 240, 21.0); advanceTimeBy(3_000); runCurrent() // hard 2
        source.setMetrics(80, 30, 110, 15.0); advanceTimeBy(4_000); runCurrent() // rec 2 + cd

        val saved = manager.stop()!!
        val decoded = RecordedWorkout.decode(saved.workoutJson)!!
        assertEquals(RecordedWorkout.KIND_INTERVALS, decoded.kind)
        assertEquals(shortWorkout, decoded.intervalSpec!!.toWorkout())
        assertEquals(RideGoal.Intervals(shortWorkout), saved.goal)

        val hardReps = decoded.hardReps
        assertEquals(listOf(260, 240), hardReps.map { it.avgWatts })
        val consistency = RecordedWorkout.repConsistencyLabel(hardReps)!!
        assertEquals("▼ 8% fade", consistency.first)
        assertFalse(consistency.second)

        val row = RideHistoryMapper.map(saved)
        assertEquals("2 × 3 s intervals", row.title)
        assertEquals(decoded, row.workout)
        assertEquals(Redo.OfJustRide(RideGoal.Intervals(shortWorkout)), row.redo)

        // Partial (<50%) and zero-watt reps are excluded from hardReps; invalid schema v2 returns null.
        val noisy = RecordedWorkout(
            title = "4 × 4 min intervals",
            kind = RecordedWorkout.KIND_INTERVALS,
            segments = listOf(
                RecordedSegment("Hard", "Hard", 1, 240, 0, 240, avgWatts = 250),
                RecordedSegment("Hard", "Hard", 2, 240, 240, 240, avgWatts = 240),
                RecordedSegment("Hard", "Hard", 3, 240, 480, 240, avgWatts = 0),
                RecordedSegment("Hard", "Hard", 4, 240, 720, 60, avgWatts = 190),
            ),
        )
        assertEquals(listOf(250, 240), noisy.hardReps.map { it.avgWatts })
        assertEquals(null, RecordedWorkout.decode("""{"v":2,"title":"Future","kind":"INTERVALS"}"""))
        assertEquals(null, IntervalSpec(0, rounds = 0, hardSec = 60, recoverySec = 60, cooldownSec = 0).toWorkoutOrNull())
    }

    @Test
    fun `beeper respects mute and stays silent during game rides`() = runTest {
        val rideRepo = RideRepository(database.db, database.db.rideDao())
        val profileId = ProfileRepository(database.db.profileDao()).createProfile(
            Profile(name = "Sam", avatarEmoji = "🚴", avatarColor = 0xFF00AAFF.toInt(), weightKg = 75.0, ftp = 200),
        )
        val shortWorkout = IntervalWorkout(warmUpSec = 5, rounds = 1, hardSec = 5, recoverySec = 0, cooldownSec = 0)
        val settings = InMemoryIntervalSettings(shortWorkout, GuidedAudioPrefs(muted = false))
        val source = FakeBikeDataSource()
        val manager = RideSessionManager(source, rideRepo, backgroundScope)
        val played = mutableListOf<IntervalBeep>()
        IntervalBeeper(manager, settings, play = { beep -> played += beep }).start(backgroundScope)

        manager.setGoal(RideGoal.Intervals(shortWorkout))
        manager.start(profileId = profileId, entry = RideEntry.HOME_QUICK_START, route = false)
        advanceTimeBy(5_100)
        runCurrent()
        assertEquals(
            listOf(
                IntervalBeep.Countdown,
                IntervalBeep.Countdown,
                IntervalBeep.Countdown,
                IntervalBeep.Go,
            ),
            played,
        )

        played.clear()
        settings.setMuted(true)
        advanceTimeBy(5_100)
        runCurrent()
        assertEquals(emptyList<IntervalBeep>(), played)

        manager.discard(DiscardReason.TOO_SHORT)
        settings.setMuted(false)
        manager.setGoal(RideGoal.Intervals(shortWorkout))
        manager.start(profileId = profileId, gamePlan = "demo", entry = RideEntry.GAMES, route = false)
        advanceTimeBy(6_000)
        runCurrent()
        assertEquals(emptyList<IntervalBeep>(), played)
    }

    @Test
    fun `guided workout prompts after DONE settle, supports Back undo, Keep riding, and idle auto-save`() = runTest {
        val rideRepo = RideRepository(database.db, database.db.rideDao())
        val profileId = ProfileRepository(database.db.profileDao()).createProfile(
            Profile(name = "Sam", avatarEmoji = "🚴", avatarColor = 0xFF00AAFF.toInt(), weightKg = 75.0, ftp = 200),
        )
        val shortWorkout = IntervalWorkout(warmUpSec = 0, rounds = 1, hardSec = 4, recoverySec = 0, cooldownSec = 0)
        val source = FakeBikeDataSource()
        val manager = RideSessionManager(source, rideRepo, backgroundScope)

        manager.setGoal(RideGoal.Intervals(shortWorkout))
        manager.start(profileId = profileId, entry = RideEntry.HOME_QUICK_START, route = false)
        source.setMetrics(90, 45, 220, 20.0)
        advanceTimeBy(4_000); runCurrent()
        // Immediately at 4s, DONE! burst is still playing -> not yet prompting.
        assertEquals(GoalCompletion.Running, manager.goalCompletion.value)
        // After 1.2s settle, prompt appears.
        advanceTimeBy(RideSessionManager.GUIDED_DONE_SETTLE_MS); runCurrent()
        assertEquals(GoalCompletion.Prompting, manager.goalCompletion.value)

        // Tapping Back into the last segment clears the prompt cleanly.
        manager.skipInterval(forward = false)
        assertEquals(GoalCompletion.Running, manager.goalCompletion.value)

        // Skipping forward past the end brings up the prompt immediately.
        manager.skipInterval(forward = true)
        assertEquals(GoalCompletion.Prompting, manager.goalCompletion.value)

        // Tapping Keep riding dismisses the prompt and keeps recording indefinitely.
        manager.keepRidingAfterGoal()
        assertEquals(GoalCompletion.KeptRiding, manager.goalCompletion.value)
        advanceTimeBy((RideSessionManager.GOAL_IDLE_SAVE_SEC + 10) * 1_000L); runCurrent()
        assertEquals(RideSessionState.Active, manager.state.value)
        manager.discard(DiscardReason.TOO_SHORT)

        // Stopping pedaling while prompting auto-saves after 60s idle (with countdown remaining).
        manager.setGoal(RideGoal.Duration(targetSec = 3))
        manager.start(profileId = profileId, entry = RideEntry.HOME_QUICK_START, route = false)
        source.setMetrics(85, 40, 180, 18.0)
        advanceTimeBy(3_000); runCurrent()
        assertEquals(GoalCompletion.Prompting, manager.goalCompletion.value)

        // Sensor dropout during prompting must NOT count toward auto-save.
        source.setConnectionState(dev.digitalducktape.openride.core.sensor.ConnectionState.Disconnected)
        advanceTimeBy((RideSessionManager.GOAL_IDLE_SAVE_SEC + 5) * 1_000L); runCurrent()
        assertEquals(GoalCompletion.Prompting, manager.goalCompletion.value)
        assertNull(manager.goalAutoSaveRemainingSec.value)

        // Reconnect and stop pedaling -> auto-pause kicks in; tapping Keep riding resumes active riding!
        source.setConnectionState(dev.digitalducktape.openride.core.sensor.ConnectionState.Connected)
        source.setMetrics(0, 40, 0, 0.0)
        advanceTimeBy(10_000); runCurrent()
        assertEquals(RideSessionState.Paused, manager.state.value)
        assertTrue(manager.autoPaused.value)
        assertTrue((manager.goalAutoSaveRemainingSec.value ?: 0) in 1 until RideSessionManager.GOAL_IDLE_SAVE_SEC)
        manager.keepRidingAfterGoal()
        assertEquals(GoalCompletion.KeptRiding, manager.goalCompletion.value)
        assertEquals(RideSessionState.Active, manager.state.value)
        assertFalse(manager.autoPaused.value)
        manager.discard(DiscardReason.TOO_SHORT)

        // Fresh timed ride: stopping pedaling while prompting auto-saves after 60s idle.
        manager.setGoal(RideGoal.Duration(targetSec = 3))
        manager.start(profileId = profileId, entry = RideEntry.HOME_QUICK_START, route = false)
        source.setMetrics(85, 40, 180, 18.0)
        advanceTimeBy(3_000); runCurrent()
        assertEquals(GoalCompletion.Prompting, manager.goalCompletion.value)

        source.setMetrics(0, 40, 0, 0.0)
        advanceTimeBy((RideSessionManager.GOAL_IDLE_SAVE_SEC + 1) * 1_000L); runCurrent()
        val finished = manager.state.first { it is RideSessionState.Finished }
        // Says nobody ended it, so the floating card can tell a rider who is in another app.
        assertTrue((finished as RideSessionState.Finished).autoSaved)
    }

    /** Rides 5 s of [goal], then [then], and returns the ride_end it sent. */
    private suspend fun kotlinx.coroutines.test.TestScope.endOf(
        goal: RideGoal,
        tracker: RideTelemetryTracker? = null,
        then: suspend RideSessionManager.(FakeBikeDataSource) -> Unit,
    ): RideEnd {
        val profileId = ProfileRepository(database.db.profileDao()).createProfile(
            Profile(name = "Sam", avatarEmoji = "🚴", avatarColor = 0xFF00AAFF.toInt(), weightKg = 75.0, ftp = 200),
        )
        val telemetry = RecordingTelemetry()
        val source = FakeBikeDataSource()
        val manager = RideSessionManager(
            source, RideRepository(database.db, database.db.rideDao()), backgroundScope,
            telemetry = telemetry, rideTracker = tracker,
        )
        manager.setGoal(goal)
        manager.start(profileId = profileId, entry = RideEntry.HOME_QUICK_START, route = false)
        source.setMetrics(90, 45, 220, 20.0)
        advanceTimeBy(5_000); runCurrent()
        manager.then(source)
        manager.state.first { it is RideSessionState.Finished || it == RideSessionState.Idle }
        return telemetry.events.filterIsInstance<RideEnd>().single()
    }

    @Test
    fun `ride_end says how a goal went`() = runTest {
        assertNull(endOf(RideGoal.None) { stop() }.goalFinish)
        assertEquals(GoalFinishChoice.NOT_REACHED, endOf(RideGoal.Duration(60)) { stop() }.goalFinish)
        assertEquals(GoalFinishChoice.NOT_REACHED, endOf(RideGoal.Duration(60)) { discard(DiscardReason.TOO_SHORT) }.goalFinish)
        assertEquals(GoalFinishChoice.FINISHED, endOf(RideGoal.Duration(3)) { stop() }.goalFinish)
        assertEquals(GoalFinishChoice.KEPT_RIDING, endOf(RideGoal.Duration(3)) { keepRidingAfterGoal(); stop() }.goalFinish)
        assertEquals(
            GoalFinishChoice.AUTO_SAVED,
            endOf(RideGoal.Duration(3)) { source ->
                source.setMetrics(0, 40, 0, 0.0)
                advanceTimeBy((RideSessionManager.GOAL_IDLE_SAVE_SEC + 1) * 1_000L); runCurrent()
            }.goalFinish,
        )
    }

    @Test
    fun `ride_end says whether a workout was skipped through and its beeps muted, but only for a workout`() = runTest {
        val muted = RideTelemetryTracker(
            hrConnection = MutableStateFlow(ConnectionState.Unavailable), strapWanted = MutableStateFlow(false),
            strapSaved = MutableStateFlow(false), sensorsOffline = MutableStateFlow(false),
            ownMusic = { false }, scope = backgroundScope, cuesMuted = { true },
        )
        val plain = endOf(RideGoal.Duration(60), muted) { stop() }
        assertNull(plain.cues)
        assertNull(plain.intervalSkipped)

        val ridden = endOf(RideGoal.Intervals(IntervalWorkout.FourByFour), muted) { stop() }
        assertEquals(CueSound.MUTED to false, ridden.cues to ridden.intervalSkipped)

        val skipped = endOf(RideGoal.Intervals(IntervalWorkout.FourByFour)) { skipInterval(forward = true); stop() }
        assertEquals(CueSound.ON to true, skipped.cues to skipped.intervalSkipped)
        assertNull(skipped.ftpTest)
    }

    @Test
    fun `ride_end says whether an FTP test counted`() = runTest {
        val test = FtpTestWorkout(
            targetFtpWatts = 200, warmUpSec = 0, openerRounds = 0, openerSec = 0,
            openerRecoverySec = 0, settleSec = 0, scoredSec = 5, cooldownSec = 0,
        )
        assertEquals(FtpTestResult.VALID, endOf(RideGoal.FtpTest(test)) { stop() }.ftpTest)
        assertEquals(FtpTestResult.ENDED_EARLY, endOf(RideGoal.FtpTest(test.copy(scoredSec = 20))) { stop() }.ftpTest)
    }

    @Test
    fun `going back to an interval saves its fullest attempt, not the parts in between`() = runTest {
        val profileId = ProfileRepository(database.db.profileDao()).createProfile(
            Profile(name = "Sam", avatarEmoji = "🚴", avatarColor = 0xFF00AAFF.toInt(), weightKg = 75.0, ftp = 200),
        )
        val source = FakeBikeDataSource()
        val manager = RideSessionManager(source, RideRepository(database.db, database.db.rideDao()), backgroundScope)
        manager.setGoal(RideGoal.Intervals(IntervalWorkout(warmUpSec = 0, rounds = 2, hardSec = 60, recoverySec = 60, cooldownSec = 0)))
        manager.start(profileId = profileId, entry = RideEntry.HOME_QUICK_START, route = false)
        fun hard(sec: Int) { source.setMetrics(95, 50, 300, 20.0); advanceTimeBy(sec * 1_000L); runCurrent() }
        fun easy(sec: Int) { source.setMetrics(80, 20, 100, 12.0); advanceTimeBy(sec * 1_000L); runCurrent() }

        hard(60)
        easy(4)
        manager.skipInterval(forward = false) // Hard 1 once more
        hard(60)
        easy(60)
        val saved = RecordedWorkout.decode(manager.stop()!!.workoutJson)!!.segments

        assertEquals(listOf(300, 100), saved.take(2).map { it.avgWatts })
        assertEquals(listOf(64 to 60, 124 to 60), saved.take(2).map { it.actualStartSec to it.actualDurationSec })
    }

    @Test
    fun `starting an interval over saves the fullest attempt alone`() = runTest {
        val profileId = ProfileRepository(database.db.profileDao()).createProfile(
            Profile(name = "Sam", avatarEmoji = "🚴", avatarColor = 0xFF00AAFF.toInt(), weightKg = 75.0, ftp = 200),
        )
        val source = FakeBikeDataSource()
        val manager = RideSessionManager(source, RideRepository(database.db, database.db.rideDao()), backgroundScope)
        manager.setGoal(RideGoal.Intervals(IntervalWorkout(warmUpSec = 0, rounds = 1, hardSec = 60, recoverySec = 0, cooldownSec = 0)))
        manager.start(profileId = profileId, entry = RideEntry.HOME_QUICK_START, route = false)
        source.setMetrics(95, 50, 100, 20.0); advanceTimeBy(20_000); runCurrent()
        manager.skipInterval(forward = false) // Hard 1 from the top
        source.setMetrics(95, 50, 300, 20.0); advanceTimeBy(60_000); runCurrent()
        val hard = RecordedWorkout.decode(manager.stop()!!.workoutJson)!!.segments.single()

        assertEquals(Triple(20, 60, 300), Triple(hard.actualStartSec, hard.actualDurationSec, hard.avgWatts))
    }

    @Test
    fun `target range gate uses EMA and hysteresis to prevent boundary strobe`() {
        val gate = dev.digitalducktape.openride.ui.ride.TargetRangeGate()
        val target = 90..105
        // Starts in range at 92 rpm.
        assertEquals(dev.digitalducktape.openride.ui.ride.TargetBand.InRange, gate.update(92, target, nowMs = 0L))
        // Dipping 1 rpm below (89) stays in range thanks to +/-2 exit hysteresis.
        assertEquals(dev.digitalducktape.openride.ui.ride.TargetBand.InRange, gate.update(89, target, nowMs = 1_000L))
        assertEquals(dev.digitalducktape.openride.ui.ride.TargetBand.InRange, gate.update(89, target, nowMs = 3_000L))
        // Sustained drop to 80 eventually exits to Below after 1.5s dwell.
        gate.update(80, target, nowMs = 4_000L)
        gate.update(80, target, nowMs = 5_000L)
        assertEquals(dev.digitalducktape.openride.ui.ride.TargetBand.Below, gate.update(80, target, nowMs = 6_000L))
        // Returning to 94 re-enters InRange after 1.0s dwell.
        gate.update(94, target, nowMs = 7_000L)
        gate.update(94, target, nowMs = 8_000L)
        assertEquals(dev.digitalducktape.openride.ui.ride.TargetBand.InRange, gate.update(94, target, nowMs = 9_500L))
    }

    @Test
    fun `ftp test emits phase chimes and History maps FTP test rows with Ride again`() {
        val ftp = FtpTestWorkout(targetFtpWatts = 220)
        val scoredStart = ftp.scoredSegment!!.startSec
        assertEquals(FtpTestPhase.SETTLE_IN, FtpTestWorkout.phaseAt(0, 1200))
        assertEquals(FtpTestPhase.HOLD_STEADY, FtpTestWorkout.phaseAt(300, 1200))
        assertEquals(FtpTestPhase.HALFWAY, FtpTestWorkout.phaseAt(600, 1200))
        assertEquals(FtpTestPhase.DIG_IN, FtpTestWorkout.phaseAt(900, 1200))
        assertEquals(FtpTestPhase.FINAL_PUSH, FtpTestWorkout.phaseAt(1080, 1200))
        assertEquals(IntervalBeep.PhaseTick, ftp.beepAt(scoredStart + 300))
        assertEquals(IntervalBeep.HalfwayTick, ftp.beepAt(scoredStart + 600))
        assertEquals(IntervalBeep.PhaseTick, ftp.beepAt(scoredStart + 900))
        assertEquals(IntervalBeep.PhaseTick, ftp.beepAt(scoredStart + 1080))
        assertEquals(IntervalBeep.FinalMinuteTick, ftp.beepAt(scoredStart + 1140))

        val ftpRide = dev.digitalducktape.openride.core.data.Ride(
            id = 42, profileId = 1, startEpochMs = 1_798_329_600_000L, durationSec = 2340,
            avgCadence = 90, maxCadence = 102, avgPower = 200, maxPower = 260, avgResistance = 46,
            outputKj = 468.0, calories = 450,
            ftpTestScoredAvgWatts = 236, ftpTestStatus = dev.digitalducktape.openride.core.data.FtpTestStatus.VALID,
        )
        val row = RideHistoryMapper.map(ftpRide)
        assertEquals(Redo.OfFtpTest, row.redo)
    }
}
