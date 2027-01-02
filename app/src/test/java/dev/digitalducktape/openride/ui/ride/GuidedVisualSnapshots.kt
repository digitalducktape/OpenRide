package dev.digitalducktape.openride.ui.ride

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import dev.digitalducktape.openride.core.data.FtpHistoryEntry
import dev.digitalducktape.openride.core.data.FtpSource
import dev.digitalducktape.openride.core.data.FtpTestStatus
import dev.digitalducktape.openride.core.data.Profile
import dev.digitalducktape.openride.core.data.Ride
import dev.digitalducktape.openride.core.data.RideSample
import dev.digitalducktape.openride.core.music.NowPlaying
import dev.digitalducktape.openride.core.ride.FtpTestLiveState
import dev.digitalducktape.openride.core.ride.FtpTestOutcome
import dev.digitalducktape.openride.core.ride.FtpTestPhase
import dev.digitalducktape.openride.core.ride.FtpTestWorkout
import dev.digitalducktape.openride.core.ride.GoalCompletion
import dev.digitalducktape.openride.core.ride.GuidedFlashEvent
import dev.digitalducktape.openride.core.ride.IntervalBeep
import dev.digitalducktape.openride.core.ride.IntervalKind
import dev.digitalducktape.openride.core.ride.IntervalSpec
import dev.digitalducktape.openride.core.ride.IntervalWorkout
import dev.digitalducktape.openride.core.ride.LiveAggregates
import dev.digitalducktape.openride.core.ride.PowerZone
import dev.digitalducktape.openride.core.ride.RecordedSegment
import dev.digitalducktape.openride.core.ride.RecordedWorkout
import dev.digitalducktape.openride.core.ride.RideGoal
import dev.digitalducktape.openride.core.ride.RideSessionState
import dev.digitalducktape.openride.core.sensor.BikeMetrics
import dev.digitalducktape.openride.core.sensor.ConnectionState
import dev.digitalducktape.openride.ui.classes.LengthFilter
import dev.digitalducktape.openride.ui.designsystem.BikeWindow
import dev.digitalducktape.openride.ui.designsystem.OrColors
import dev.digitalducktape.openride.ui.designsystem.OrSize
import dev.digitalducktape.openride.ui.history.HistoryScreen
import dev.digitalducktape.openride.ui.history.HistoryStats
import dev.digitalducktape.openride.ui.history.HistoryUiState
import dev.digitalducktape.openride.ui.history.Redo
import dev.digitalducktape.openride.ui.history.RideHistoryRow
import dev.digitalducktape.openride.ui.home.IntervalDialog
import dev.digitalducktape.openride.ui.music.NowPlayingDockedCard
import dev.digitalducktape.openride.ui.profile.FtpHistoryFormatter
import dev.digitalducktape.openride.ui.profile.FtpHistoryScreen
import dev.digitalducktape.openride.ui.profile.FtpHistoryUiState
import dev.digitalducktape.openride.ui.theme.OpenRideTheme
import java.io.File
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.math.sin
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Renders 1280 × 672 Bike+ PNGs of the new guided-workout, FTP test, History 2×2, and Ride
 * Summary visuals when `-Popenride.snapshots=<dir>` is passed (skipped during normal test runs).
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w1280dp-h672dp-land-hdpi")
class GuidedVisualSnapshots {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun save(dir: String, name: String) {
        val root = compose.activity.window.decorView
        val bmp = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bmp))
        File(dir, "$name.png").apply { parentFile?.mkdirs() }.outputStream().use {
            bmp.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    private fun sampleIntervalRecorded(): RecordedWorkout {
        val w = IntervalWorkout.FourByFour
        val segs = listOf(
            RecordedSegment("WarmUp", "Warm-up", null, 600, 0, 600, avgWatts = 138, avgCadence = 86),
            RecordedSegment("Hard", "Hard", 1, 240, 600, 240, avgWatts = 254, avgCadence = 94),
            RecordedSegment("Recovery", "Recovery", 1, 180, 840, 180, avgWatts = 115, avgCadence = 80),
            RecordedSegment("Hard", "Hard", 2, 240, 1020, 240, avgWatts = 248, avgCadence = 93),
            RecordedSegment("Recovery", "Recovery", 2, 180, 1260, 180, avgWatts = 112, avgCadence = 79),
            RecordedSegment("Hard", "Hard", 3, 240, 1440, 240, avgWatts = 242, avgCadence = 91),
            RecordedSegment("Recovery", "Recovery", 3, 180, 1680, 180, avgWatts = 110, avgCadence = 78),
            RecordedSegment("Hard", "Hard", 4, 240, 1860, 240, avgWatts = 236, avgCadence = 90),
            RecordedSegment("Recovery", "Recovery", 4, 180, 2100, 180, avgWatts = 108, avgCadence = 78),
            RecordedSegment("Cooldown", "Cooldown", null, 420, 2280, 420, avgWatts = 105, avgCadence = 80),
        )
        return RecordedWorkout(
            title = "4 × 4 min intervals",
            kind = RecordedWorkout.KIND_INTERVALS,
            intervalSpec = IntervalSpec.from(w),
            segments = segs,
        )
    }

    private fun sampleFtpRecorded(): RecordedWorkout = RecordedWorkout(
        title = "20-min FTP test",
        kind = RecordedWorkout.KIND_FTP_TEST,
        segments = listOf(
            RecordedSegment("WarmUp", "Warm-up", null, 300, 0, 300, avgWatts = 125, avgCadence = 86),
            RecordedSegment("Hard", "Opener", 1, 60, 300, 60, avgWatts = 215, avgCadence = 96),
            RecordedSegment("Recovery", "Easy", 1, 60, 360, 60, avgWatts = 115, avgCadence = 82),
            RecordedSegment("Hard", "Opener", 2, 60, 420, 60, avgWatts = 220, avgCadence = 96),
            RecordedSegment("Recovery", "Easy", 2, 60, 480, 60, avgWatts = 115, avgCadence = 82),
            RecordedSegment("Hard", "Opener", 3, 60, 540, 60, avgWatts = 222, avgCadence = 96),
            RecordedSegment("Recovery", "Easy", 3, 60, 600, 60, avgWatts = 115, avgCadence = 82),
            RecordedSegment("Recovery", "Settle", null, 180, 660, 180, avgWatts = 120, avgCadence = 84),
            RecordedSegment("Scored", "FTP Test", null, 1200, 840, 1200, avgWatts = 236, avgCadence = 90),
            RecordedSegment("Cooldown", "Cooldown", null, 300, 2040, 300, avgWatts = 105, avgCadence = 78),
        ),
    )

    @Test
    fun inRideGuidedSnapshots() {
        val dir = System.getProperty("openride.snapshots")
        assumeTrue(dir != null)

        val dockSamples = List(90) { i ->
            val watts = if (i < 40) 140 + (sin(i * 0.4) * 10).toInt() else 245 + (sin(i * 0.3) * 12).toInt()
            RideSample(0L, i, 92, 48, watts, 160)
        }
        val base = InRideUiState(
            elapsedSec = 680,
            sessionState = RideSessionState.Active,
            metrics = BikeMetrics(cadenceRpm = 94, resistancePercent = 48, powerWatts = 248, speedMph = 21.8),
            aggregates = LiveAggregates(avgCadence = 88, maxCadence = 102, avgPower = 192, maxPower = 290, avgResistance = 44, outputKj = 130.5),
            distanceMiles = 4.1,
            goal = RideGoal.Intervals(IntervalWorkout.FourByFour),
            ftp = 215,
            maxHeartRateBpm = 185,
            heartRateBpm = 162,
            heartRatePaired = true,
            heartRateConnectionState = ConnectionState.Connected,
            recentSamples = dockSamples,
        )

        var state by mutableStateOf(base)
        var flash by mutableStateOf<IntervalBeep?>(null)
        var flashEvent by mutableStateOf<GuidedFlashEvent?>(null)
        var finishModel by mutableStateOf<FtpFinishModel?>(null)
        var finishStage by mutableStateOf<FtpFinishStage?>(null)
        var flagSec by mutableStateOf<Float?>(null)
        var cardClockSec by mutableStateOf<Float?>(null)
        val sampleTrack = NowPlaying(
            title = "Lose Yourself (Remastered)",
            artist = "Eminem",
            art = null,
            artUri = null,
            isPlaying = true,
            canPrevious = true,
            canNext = true,
            packageName = "com.spotify.music",
        )
        compose.setContent {
            OpenRideTheme {
                InRideContent(
                    uiState = state,
                    onPauseResume = {},
                    onEndRide = {},
                    onStayPaused = {},
                    activeCueFlash = flash,
                    flashEvent = flashEvent,
                    ftpFinishModel = finishModel,
                    forcedFtpFinishStage = finishStage,
                    forcedFtpFlagSec = flagSec,
                    forcedFtpCardClockSec = cardClockSec,
                    dockedMusicPanel = {
                        NowPlayingDockedCard(
                            playing = sampleTrack,
                            onOpenApp = {},
                            onPlayPause = {},
                            onNext = {},
                        )
                    },
                    modifier = Modifier.size(BikeWindow.Width, BikeWindow.Height),
                )
            }
        }

        // 1. Calm mid-Hard segment (cadence 94 in 90–105 -> glowing green TargetFrame!)
        compose.waitForIdle()
        save(dir!!, "inride-intervals-calm")

        // 1b. Cadence below range (82 vs Aim 90–105 -> amber TargetFrame + ↑ arrow!)
        state = base.copy(elapsedSec = 682, metrics = base.metrics.copy(cadenceRpm = 82))
        compose.waitForIdle()
        state = base.copy(elapsedSec = 684, metrics = base.metrics.copy(cadenceRpm = 82))
        compose.waitForIdle()
        state = base.copy(elapsedSec = 686, metrics = base.metrics.copy(cadenceRpm = 82))
        compose.waitForIdle()
        save(dir, "inride-intervals-cadence-low")

        // 2. Coming up pill (T-7 s before Recovery)
        state = base.copy(elapsedSec = 833)
        compose.waitForIdle()
        save(dir, "inride-intervals-nextup")

        // 3. Countdown "3" solid peak hold (~350 ms after beat start)
        compose.mainClock.autoAdvance = false
        state = base.copy(elapsedSec = 597, metrics = base.metrics.copy(powerWatts = 145, cadenceRpm = 88))
        flash = IntervalBeep.Countdown
        compose.mainClock.advanceTimeBy(350L)
        save(dir, "inride-intervals-countdown-3")

        // 3b. Countdown "3" tail fade (~800 ms into beat) — proves NEXT: sub-label stays locked in place
        compose.mainClock.advanceTimeBy(550L)
        save(dir, "inride-intervals-countdown-3-gap")

        // 4. Transition "GO!" mid-burst (step cleanly 598 -> 599 -> 600 like a real clock tick)
        state = base.copy(elapsedSec = 598, metrics = base.metrics.copy(powerWatts = 150, cadenceRpm = 89))
        compose.mainClock.advanceTimeBy(1_000L)
        state = base.copy(elapsedSec = 599, metrics = base.metrics.copy(powerWatts = 160, cadenceRpm = 90))
        compose.mainClock.advanceTimeBy(1_000L)
        state = base.copy(elapsedSec = 600, metrics = base.metrics.copy(powerWatts = 252, cadenceRpm = 96))
        flash = IntervalBeep.Go
        compose.mainClock.advanceTimeBy(300L)
        save(dir, "inride-intervals-countdown-go")

        // 5a. FTP Test scored block right at "GO!" (t = 840 s) — proves zero overlap with TEST AVG / NOW
        val ftpTest = FtpTestWorkout(targetFtpWatts = 215)
        state = base.copy(
            elapsedSec = 840,
            goal = RideGoal.FtpTest(ftpTest),
            metrics = BikeMetrics(cadenceRpm = 92, resistancePercent = 47, powerWatts = 228, speedMph = 21.2),
            ftpTestLive = FtpTestLiveState(
                inScoredBlock = true,
                scoredElapsedSec = 0,
                scoredDurationSec = 1200,
                scoredAvgWatts = 228,
                live3sWatts = 228,
                targetWatts = ftpTest.targetScoredAvgWatts,
                currentProfileFtp = 215,
                projectedFtpWatts = null,
                pacingPrompt = FtpTestWorkout.pacingPrompt(0, 1200),
                manualPauseExceeded = false,
                tooHotWarningActive = false,
            ),
        )
        flash = IntervalBeep.Go
        compose.mainClock.advanceTimeBy(300L)
        save(dir, "inride-ftp-scored-go")

        // 5b. FTP Test scored block HUD (mid-block calm)
        state = state.copy(
            elapsedSec = 1_450, // 10:10 into scored block
            metrics = BikeMetrics(cadenceRpm = 90, resistancePercent = 47, powerWatts = 232, speedMph = 21.4),
            ftpTestLive = FtpTestLiveState(
                inScoredBlock = true,
                scoredElapsedSec = 610,
                scoredDurationSec = 1200,
                scoredAvgWatts = 229,
                live3sWatts = 232,
                targetWatts = ftpTest.targetScoredAvgWatts,
                currentProfileFtp = 215,
                projectedFtpWatts = 218,
                pacingPrompt = FtpTestWorkout.pacingPrompt(610, 1200),
                manualPauseExceeded = false,
                tooHotWarningActive = false,
            ),
        )
        flash = null
        compose.mainClock.advanceTimeBy(1_500L)
        save(dir, "inride-ftp-scored")

        // 5b2. FTP Test final-60s takeover (0:42 red countdown + docked music + HOLD badges)
        state = state.copy(
            elapsedSec = 1_998,
            metrics = BikeMetrics(cadenceRpm = 94, resistancePercent = 49, powerWatts = 244, speedMph = 22.1),
            ftpTestLive = state.ftpTestLive!!.copy(
                scoredElapsedSec = 1_158,
                scoredAvgWatts = 232,
                live3sWatts = 244,
                projectedFtpWatts = 220,
                phase = FtpTestPhase.FINAL_PUSH,
            ),
        )
        compose.mainClock.advanceTimeBy(250L)
        save(dir, "inride-ftp-final-minute")

        // 5b3. FTP Test warm-up (proves `○ Test starts in 12:20` + focal `4–5 / 10 · Easy, building` pill)
        state = base.copy(
            elapsedSec = 100,
            goal = RideGoal.FtpTest(ftpTest),
            metrics = BikeMetrics(cadenceRpm = 88, resistancePercent = 32, powerWatts = 132, speedMph = 17.5),
            ftpTestLive = FtpTestLiveState(
                inScoredBlock = false, scoredElapsedSec = 0, scoredDurationSec = 1200,
                scoredAvgWatts = 0, live3sWatts = 132, targetWatts = ftpTest.targetScoredAvgWatts,
                currentProfileFtp = 215, projectedFtpWatts = null, pacingPrompt = "",
                manualPauseExceeded = false, tooHotWarningActive = false,
            ),
        )
        compose.mainClock.advanceTimeBy(300L)
        save(dir, "inride-ftp-warmup")

        // 5b4. End of 20-min test: Checkered Finish Flag mid-flap (s = 1.15s) over cooldown metrics
        val newBestOutcome = FtpTestOutcome(FtpTestStatus.VALID, scoredAvgWatts = 245) // 233 W vs 215 W (+18 W)
        val cooldownLive = FtpTestLiveState(
            inScoredBlock = false, scoredElapsedSec = 1200, scoredDurationSec = 1200,
            scoredAvgWatts = 245, live3sWatts = 88, targetWatts = ftpTest.targetScoredAvgWatts,
            currentProfileFtp = 215, projectedFtpWatts = 233, pacingPrompt = "",
            manualPauseExceeded = false, tooHotWarningActive = false,
            completedOutcome = newBestOutcome,
        )
        state = base.copy(
            elapsedSec = 2_042,
            goal = RideGoal.FtpTest(ftpTest),
            metrics = BikeMetrics(cadenceRpm = 90, resistancePercent = 22, powerWatts = 88, speedMph = 14.8),
            ftpTestLive = cooldownLive,
        )
        finishModel = FtpFinishModel.from(newBestOutcome, previousFtp = 215)
        finishStage = FtpFinishStage.Flag
        flagSec = 1.15f
        compose.mainClock.advanceTimeBy(100L)
        save(dir, "inride-ftp-finish-flag")

        // 5b5. End of 20-min test: New FTP PR Celebration card + crown + mini fireworks burst
        finishStage = FtpFinishStage.Card
        cardClockSec = 1.35f
        compose.mainClock.advanceTimeBy(100L)
        save(dir, "inride-ftp-finish-pr-card")

        // 5b6. Stepped Cooldown Step 2 (`Ease down · max 20%`, 4 descending stairs, gentle cadence + max 20% caption + soft blue edge flash)
        finishModel = null
        finishStage = null
        flagSec = null
        cardClockSec = null
        state = base.copy(
            elapsedSec = 2_130,
            goal = RideGoal.FtpTest(ftpTest),
            metrics = BikeMetrics(cadenceRpm = 80, resistancePercent = 18, powerWatts = 74, speedMph = 13.5),
            ftpTestLive = cooldownLive,
        )
        flashEvent = GuidedFlashEvent(id = 1L, beep = IntervalBeep.CooldownStep, incomingKind = IntervalKind.Cooldown)
        compose.mainClock.advanceTimeBy(160L)
        save(dir, "inride-ftp-cooldown-step2")
        flashEvent = null

        // 5c. Workout complete inline prompt (pedaling)
        state = base.copy(
            elapsedSec = 2_700,
            goal = RideGoal.Intervals(IntervalWorkout.FourByFour),
            goalCompletion = GoalCompletion.Prompting,
            metrics = BikeMetrics(cadenceRpm = 72, resistancePercent = 30, powerWatts = 95, speedMph = 15.2),
        )
        compose.mainClock.advanceTimeBy(500L)
        save(dir, "inride-workout-complete")

        // 5d. Workout complete inline prompt (auto-paused with idle auto-save countdown)
        state = state.copy(
            sessionState = RideSessionState.Paused,
            autoPaused = true,
            goalAutoSaveRemainingSec = 42,
            metrics = BikeMetrics(cadenceRpm = 0, resistancePercent = 30, powerWatts = 0, speedMph = 0.0),
        )
        compose.mainClock.advanceTimeBy(500L)
        save(dir, "inride-workout-complete-paused")
    }

    @Test
    fun historyAndSummaryAndFtpSnapshots() {
        val dir = System.getProperty("openride.snapshots")
        assumeTrue(dir != null)

        val intervalRec = sampleIntervalRecorded()
        val ftpRec = sampleFtpRecorded()
        val today = LocalDate.of(2026, 12, 29)

        // 6. History 2x2 cards + silhouettes
        var screen by mutableStateOf(0)
        compose.setContent {
            OpenRideTheme {
                when (screen) {
                    0 -> Box(Modifier.size(BikeWindow.Width, BikeWindow.Height).background(OrColors.Background)) {
                        HistoryScreen(
                            uiState = HistoryUiState(
                                rows = listOf(
                                    RideHistoryRow(
                                        1, "Dec 29, 2026", "45:00", "491 kJ", "88 rpm avg",
                                        className = intervalRec.title, workout = intervalRec,
                                        redo = Redo.OfJustRide(RideGoal.Intervals(IntervalWorkout.FourByFour)),
                                    ),
                                    RideHistoryRow(
                                        2, "Dec 27, 2026", "39:00", "463 kJ", "89 rpm avg",
                                        className = ftpRec.title, goalNote = "FTP 224 W", workout = ftpRec,
                                        redo = Redo.OfFtpTest,
                                    ),
                                    RideHistoryRow(
                                        3, "Dec 24, 2026", "45:12", "428 kJ", "86 rpm avg",
                                        className = "45 min Power Zone Endurance Ride", classNote = "Ben Alldis", isPr = true,
                                    ),
                                    RideHistoryRow(
                                        4, "Dec 21, 2026", "30:00", "277 kJ", "84 rpm avg",
                                        goalNote = "30 min goal", redo = Redo.OfJustRide(RideGoal.Duration(1800)),
                                    ),
                                ),
                                stats = HistoryStats(
                                    totalRides = 148,
                                    totalDurationSec = 331_800,
                                    totalOutputKj = 46_240.0,
                                    bestOutputKj = 561.0,
                                    bestAvgPower = 218,
                                    longestRideSec = 4_500,
                                    bestClassKj = mapOf(
                                        LengthFilter.About20 to 185.0,
                                        LengthFilter.About30 to 277.0,
                                        LengthFilter.About45 to 428.0,
                                        LengthFilter.About60 to 540.0,
                                    ),
                                ),
                                rideDates = setOf(
                                    LocalDate.of(2026, 12, 3), LocalDate.of(2026, 12, 7), LocalDate.of(2026, 12, 11),
                                    LocalDate.of(2026, 12, 15), LocalDate.of(2026, 12, 21), LocalDate.of(2026, 12, 24),
                                    LocalDate.of(2026, 12, 27), today,
                                ),
                            ),
                            onRideSelected = {},
                            onRideAgain = {},
                            today = today,
                            modifier = Modifier.size(BikeWindow.Width, BikeWindow.Height - OrSize.TopBar - OrSize.BottomBar),
                        )
                    }
                    1 -> {
                        val samples = List(2700) { t ->
                            val baseW = when {
                                t < 600 -> 135
                                t in 600 until 840 -> 254
                                t in 840 until 1020 -> 115
                                t in 1020 until 1260 -> 248
                                t in 1260 until 1440 -> 112
                                t in 1440 until 1680 -> 242
                                t in 1680 until 1860 -> 110
                                t in 1860 until 2100 -> 236
                                else -> 108
                            }
                            RideSample(1, t, 88, 45, baseW + (sin(t / 10.0) * 8).toInt(), 145)
                        }
                        RideSummaryScreen(
                            uiState = RideSummaryUiState(
                                ride = Ride(
                                    id = 1, profileId = 1, startEpochMs = 1_767_000_000_000L, durationSec = 2700,
                                    avgCadence = 88, maxCadence = 104, avgPower = 182, maxPower = samples.maxOf { it.power }, avgResistance = 44,
                                    outputKj = 491.0, calories = 472, workoutJson = intervalRec.encode(),
                                ),
                                samples = samples,
                            ),
                            onExportTcx = {}, onExportCsv = {}, onApplyFtp = {}, onDelete = {}, onDone = {},
                            modifier = Modifier.size(BikeWindow.Width, BikeWindow.Height),
                        )
                    }
                    2 -> {
                        val samples = List(2340) { t ->
                            val baseW = when {
                                t < 300 -> 125
                                t in 300 until 360 || t in 420 until 480 || t in 540 until 600 -> 220
                                t in 840 until 2040 -> 245
                                else -> 112
                            }
                            RideSample(2, t, 89, 46, baseW + (sin(t / 10.0) * 6).toInt(), 165)
                        }
                        RideSummaryScreen(
                            uiState = RideSummaryUiState(
                                ride = Ride(
                                    id = 2, profileId = 1, startEpochMs = 1_798_329_600_000L, durationSec = 2340,
                                    avgCadence = 89, maxCadence = 102, avgPower = 198, maxPower = samples.maxOf { it.power }, avgResistance = 46,
                                    outputKj = 463.0, calories = 445,
                                    ftpTestScoredAvgWatts = 245, ftpTestStatus = FtpTestStatus.VALID,
                                    workoutJson = ftpRec.encode(),
                                ),
                                samples = samples,
                                currentFtp = 215,
                            ),
                            onExportTcx = {}, onExportCsv = {}, onApplyFtp = {}, onDelete = {}, onDone = {},
                            modifier = Modifier.size(BikeWindow.Width, BikeWindow.Height),
                        )
                    }
                    3 -> {
                        val entries = listOf(
                            FtpHistoryEntry(4, 1, 1_798_329_600_000L, 224, FtpSource.TEST_20, 2, 236),
                            FtpHistoryEntry(3, 1, 1_793_491_200_000L, 215, FtpSource.ESTIMATE, 1),
                            FtpHistoryEntry(2, 1, 1_789_516_800_000L, 208, FtpSource.TEST_20, null, 219),
                            FtpHistoryEntry(1, 1, 1_783_468_800_000L, 198, FtpSource.BASELINE),
                        )
                        FtpHistoryScreen(
                            uiState = FtpHistoryUiState(
                                profile = Profile(1, "Sam", "🚴", 0xFF3D7BD9.toInt(), 76.0, 224),
                                entries = entries,
                                rows = FtpHistoryFormatter.mapRows(entries, ZoneOffset.UTC),
                                zoneRanges = PowerZone.rangesFor(224),
                                wattsPerKgLabel = FtpHistoryFormatter.wattsPerKg(224, 76.0),
                                trendLabel = FtpHistoryFormatter.trendLabel(entries, ZoneOffset.UTC),
                                chartStartLabel = "Start",
                                chartEndLabel = "Dec 27",
                            ),
                            onSaveManualFtp = {}, onStartFtpTest = {}, onDone = {},
                            modifier = Modifier.size(BikeWindow.Width, BikeWindow.Height),
                        )
                    }
                    else -> {
                        // 30-min Power Zone class at 1 Hz so PowerZonesCard + BestEffortsCard + zone-colored Output graph all show.
                        val samples = List(1800) { t ->
                            val base = when {
                                t < 120 -> 105 + (t * 25 / 120)
                                t < 240 -> 142
                                t < 540 -> 170
                                t < 780 -> 202
                                t < 960 -> 136
                                t < 1140 -> 225
                                t < 1200 -> 278
                                t < 1215 -> 355
                                t < 1560 -> 168
                                else -> 102
                            }
                            val ripple = (sin(t * 0.08) * 10).toInt()
                            RideSample(3, t, 86, 44, (base + ripple).coerceAtLeast(85), 148)
                        }
                        RideSummaryScreen(
                            uiState = RideSummaryUiState(
                                ride = Ride(
                                    id = 3, profileId = 1, startEpochMs = 1_798_329_600_000L, durationSec = 1800,
                                    avgCadence = 86, maxCadence = 104, avgPower = 180, maxPower = 365, avgResistance = 44,
                                    outputKj = 324.0, calories = 311, distanceMiles = 9.8,
                                    classTitle = "30 min Power Zone Endurance Ride",
                                    classCreator = "Indoor Cycling Studio",
                                    ftpWatts = 200,
                                ),
                                samples = samples,
                                currentFtp = 200,
                            ),
                            onExportTcx = {}, onExportCsv = {}, onApplyFtp = {}, onDelete = {}, onDone = {},
                            modifier = Modifier.size(BikeWindow.Width, BikeWindow.Height),
                        )
                    }
                }
            }
        }

        compose.waitForIdle(); save(dir!!, "history-2x2-silhouettes")
        screen = 1; compose.waitForIdle(); save(dir, "summary-intervals-bands")
        screen = 2; compose.waitForIdle(); save(dir, "summary-ftp-result")
        screen = 3; compose.waitForIdle(); save(dir, "ftp-history-screen")
        screen = 4; compose.waitForIdle(); save(dir, "summary-power-zones")
    }
}
