package dev.digitalducktape.openride.core.telemetry

import dev.digitalducktape.openride.core.ride.CLASS_GOAL_MINUTES
import dev.digitalducktape.openride.core.ride.IntervalWorkout
import dev.digitalducktape.openride.core.ride.RideGoal
import kotlin.reflect.KClass
import kotlin.reflect.full.primaryConstructor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TelemetryEventTest {
    private val channel = ChannelName.of("@kaleigh")

    /** One instance of every event. [allEventsCovered] fails when a new event is not added here. */
    private val all: List<TelemetryEvent> = listOf(
        AppOpen(Tablet.BIKE, Firmware.RQ_250113_A, ProfilesBucket.TWO, Flavor.REAL),
        ScreenView(Screen.HOME),
        TelemetryEnabled(ConsentSource.FIRST_RUN),
        ProfileCreated(hasPhoto = true),
        FtpSet(FtpSetFrom.TEST),
        RideStart(RideType.JUST_RIDE, RideEntry.HOME_QUICK_START, route = false),
        RideEnd(
            RideType.JUST_RIDE, DurationBucket.M15_30, RideOutcome.SAVED, DiscardReason.NONE,
            HrState.CONNECTED, HrDropsBucket.ONE, SensorState.OK, RideMusic.OWN_MUSIC, true,
        ),
        RideConflict(RideConflictChoice.REPLACED),
        ClassStart(channel, ChannelSource.CURATED, ClassCategory.SCENIC, ClassSource.CLASSES),
        ClassEnd(channel, ChannelSource.CUSTOM, DurationBucket.M30_45, DurationBucket.M5_15, false, MuteState.DURING),
        ClassPlayerError(YouTubeErrorCode(150), channel),
        ContentSourceAdded(ChannelName.PLAYLIST, SourceKind.PLAYLIST),
        GamesOpen(GamesEntry.HOME),
        GamesPlanStart(PlanMode.CIRCUIT, GameDifficulty.STANDARD, GameMusic.GAME_MUSIC),
        GameFinish(GameId("balloon_pump"), GameDifficulty.HARD, GameOutcome.COMPLETED, Won.NA, Stars.THREE, GamePlayedBucket.M1_3, GameMusic.OFF),
        GamesVisitEnd(DurationBucket.LT_5M, GamesPlayedBucket.FIVE_PLUS, VisitEndReason.IDLE, VisitMusic.MIXED, false),
        GameMusicSwitch(OnOff.OFF),
        HeadCalibration(CalibrationResult.SUCCESS, CalibrationMode.LEAN_2D),
        MusicPlayerOpen(MusicSurface.TOP_BAR),
        MusicAppChosen(MusicApp.APPLE_MUSIC),
        MusicSetup(MusicSetupChoice.CONTROLS),
        NotificationAccess(GrantResult.GRANTED),
        OverlaySetting(OnOff.ON),
        OverlayPermission(GrantResult.GRANTED),
        HrStrapSelected(HrSelectResult.BT_OFF),
        BikeSensor(BikeSensorState.CONNECTED, SensorPath.POLLING),
        CameraPermission(GrantResult.DENIED),
        BackupExport(SuccessResult.SUCCESS),
        BackupRestore(RestoreResult.BAD_FILE),
        AutoBackupFailed,
        HistoryImport(ImportResult.SUCCESS, ImportedBucket.N1_10, duplicates = true),
        PrsReset,
        RideDeleted(DeletedRideType.GAMES),
        RideExport(ExportFormat.CSV_HISTORY),
        GpxImport(SuccessResult.FAILED, GpxPointsBucket.K2_10K),
        GpxRouteCleared,
        WebhookSetting(OnOff.ON, signed = true, scheme = WebhookScheme.HTTP),
        WebhookTest(WebhookResult.UNKNOWN_HOST),
        WebhookDelivery(WebhookDeliveryOutcome.GAVE_UP, WebhookResult.HTTP_5XX),
        UpdatePrompt(UpdateAction.INSTALL_TAPPED),
        UpdateFailed(UpdateStage.DOWNLOAD),
    )

    @Test
    fun allEventsCovered() {
        assertEquals(TelemetryEvent::class.sealedSubclasses.size, all.size)
        assertEquals(
            TelemetryEvent::class.sealedSubclasses.toSet(),
            all.map { it::class }.toSet(),
        )
    }

    @Test
    fun everyPropValueIsAString() {
        all.forEach { e ->
            val props: Map<String, Any?> = e.props()
            assertTrue(e.name, props.values.all { it is String && it.isNotEmpty() })
            assertTrue(e.name, e.name.matches(Regex("[a-z_]+")))
            assertTrue(e.name, props.keys.all { it.matches(Regex("[a-z_]+")) })
        }
    }

    @Test
    fun onlyChannelIsFreeForm() {
        val allowed: Set<KClass<*>> = setOf(Boolean::class, GameId::class, YouTubeErrorCode::class, ChannelName::class)
        val channelHosts = setOf(ClassStart::class, ClassEnd::class, ClassPlayerError::class, ContentSourceAdded::class)
        TelemetryEvent::class.sealedSubclasses.forEach { k ->
            val params = k.primaryConstructor?.parameters ?: return@forEach
            params.forEach { p ->
                val c = p.type.classifier as KClass<*>
                assertTrue("${k.simpleName}.${p.name}: ${c.simpleName}", c.java.isEnum || c in allowed)
                if (c == ChannelName::class) assertTrue(k.simpleName, k in channelHosts)
            }
        }
    }

    @Test
    fun rideEndCarriesTheOverlayWhenGiven() {
        val e = RideEnd(
            RideType.JUST_RIDE, DurationBucket.M30_45, RideOutcome.SAVED, DiscardReason.NONE,
            HrState.NONE, HrDropsBucket.ZERO, SensorState.OK, RideMusic.NONE, musicControlsUsed = false,
            overlay = OverlayUse.USED, overlayView = OverlayView.ROW, endedFrom = EndedFrom.OVERLAY,
        )
        assertEquals("used", e.props()["overlay"])
        assertEquals("row", e.props()["overlay_view"])
        assertEquals("overlay", e.props()["ended_from"])
    }

    @Test
    fun rideEndCarriesBackAndTheClassFinishOnlyWhenGiven() {
        val e = RideEnd(
            RideType.CLASS, DurationBucket.M30_45, RideOutcome.SAVED, DiscardReason.NONE,
            HrState.NONE, HrDropsBucket.ZERO, SensorState.OK, RideMusic.NONE, musicControlsUsed = false,
        )
        assertTrue("back" !in e.props() && "class_finish" !in e.props())
        val answered = e.copy(back = BackUse.STAYED, classFinish = ClassFinishChoice.KEPT_RIDING, race = RaceUse.HIDDEN).props()
        assertEquals("hidden", answered["race"])
        assertEquals("stayed", answered["back"])
        assertEquals("kept_riding", answered["class_finish"])
    }

    @Test
    fun rideEndCarriesTheGoalAndWorkoutOnlyWhenGiven() {
        val e = RideEnd(
            RideType.JUST_RIDE, DurationBucket.M30_45, RideOutcome.SAVED, DiscardReason.NONE,
            HrState.NONE, HrDropsBucket.ZERO, SensorState.OK, RideMusic.NONE, musicControlsUsed = false,
        )
        val keys = listOf("goal_finish", "ftp_test", "cues", "interval_skipped")
        assertTrue(keys.none { it in e.props() })
        val sent = e.copy(
            goalFinish = GoalFinishChoice.AUTO_SAVED, ftpTest = FtpTestResult.SENSOR_DROPOUT,
            cues = CueSound.MUTED, intervalSkipped = true,
        ).props()
        assertEquals(listOf("auto_saved", "sensor_dropout", "muted", "true"), keys.map { sent[it] })
    }

    @Test
    fun ftpAndConflictEventsSayOnlyWhatWasChosen() {
        assertEquals("ftp_set" to mapOf("source" to "manual"), FtpSet(FtpSetFrom.MANUAL).let { it.name to it.props() })
        assertEquals(
            "ride_conflict" to mapOf("choice" to "returned"),
            RideConflict(RideConflictChoice.RETURNED).let { it.name to it.props() },
        )
    }

    /** docs/TELEMETRY.md promises the full list, so a new event or value has to be written there too. */
    @Test
    fun theDocsListEveryRideEventAndValue() {
        val docs = generateSequence(java.io.File("").absoluteFile) { it.parentFile }
            .map { java.io.File(it, "docs/TELEMETRY.md") }.first { it.exists() }.readText()
        all.forEach { assertTrue(it.name, "`${it.name}`" in docs) }
        val values = GoalFinishChoice.entries + FtpTestResult.entries + CueSound.entries + FtpSetFrom.entries +
            RideConflictChoice.entries + RideEntry.entries + RideGoalKind.entries + Screen.entries
        values.forEach { assertTrue(it.wire, Regex("\\b" + Regex.escape(it.wire) + "\\b") in docs) }
    }

    @Test
    fun aGoalIsSentAsItsKindAndNeverItsNumber() {
        fun sent(goal: RideGoal) =
            RideStart(RideType.JUST_RIDE, RideEntry.HOME_QUICK_START, route = false, goal = RideGoalKind.of(goal)).props()["goal"]
        assertEquals(listOf("20m", "30m", "45m", "60m"), CLASS_GOAL_MINUTES.map { sent(RideGoal.Duration(it * 60)) })
        assertEquals("none", sent(RideGoal.None))
        assertEquals("other_time", sent(RideGoal.Duration(37 * 60)))
        assertEquals("output", sent(RideGoal.Output(312.0)))
        assertEquals("intervals", sent(RideGoal.Intervals(IntervalWorkout.FourByFour)))
    }

    @Test
    fun overlayEvents() {
        assertEquals("overlay_setting" to mapOf("value" to "off"), OverlaySetting(OnOff.OFF).let { it.name to it.props() })
        assertEquals(
            "overlay_permission" to mapOf("result" to "denied"),
            OverlayPermission(GrantResult.DENIED).let { it.name to it.props() },
        )
    }

    @Test
    fun webhookEvents() {
        assertEquals(
            "webhook_setting" to mapOf("value" to "off", "signed" to "false", "scheme" to "https"),
            WebhookSetting(OnOff.OFF, signed = false, scheme = WebhookScheme.HTTPS).let { it.name to it.props() },
        )
        assertEquals("webhook_test" to mapOf("result" to "refused"), WebhookTest(WebhookResult.REFUSED).let { it.name to it.props() })
        assertEquals(
            "webhook_delivery" to mapOf("result" to "delivered"),
            WebhookDelivery(WebhookDeliveryOutcome.DELIVERED, reason = null).let { it.name to it.props() },
        )
        assertEquals(
            mapOf("result" to "rejected", "reason" to "http_4xx"),
            WebhookDelivery(WebhookDeliveryOutcome.REJECTED, WebhookResult.HTTP_4XX).props(),
        )
    }

    @Test
    fun channelTruncatesTo64() {
        assertEquals(64, ChannelName.of("x".repeat(80)).value.length)
        assertEquals("playlist", ChannelName.PLAYLIST.value)
    }

    @Test
    fun gameFinishCompositeProp() {
        val e = GameFinish(
            game = GameId("balloon_pump"), difficulty = GameDifficulty.HARD, outcome = GameOutcome.QUIT,
            won = Won.NO, stars = Stars.ONE, played = GamePlayedBucket.LT_1M, music = GameMusic.OWN_MUSIC,
        )
        assertEquals("balloon_pump/hard", e.props()["game_difficulty"])
        assertEquals(
            mapOf(
                "game" to "balloon_pump", "difficulty" to "hard", "game_difficulty" to "balloon_pump/hard",
                "outcome" to "quit", "won" to "no", "stars" to "1", "played" to "<1m", "music" to "own_music",
            ),
            e.props(),
        )
    }

    @Test
    fun rideEndProps() {
        val e = RideEnd(
            type = RideType.JUST_RIDE, duration = DurationBucket.M5_15, outcome = RideOutcome.DISCARDED,
            discardReason = DiscardReason.TOO_SHORT, hr = HrState.NEVER_CONNECTED, hrDrops = HrDropsBucket.TWO_5,
            sensor = SensorState.DROPPED, music = RideMusic.NONE, musicControlsUsed = false,
        )
        assertEquals("ride_end", e.name)
        assertEquals(
            mapOf(
                "type" to "just_ride", "duration" to "5–15m", "outcome" to "discarded",
                "discard_reason" to "too_short", "hr" to "never_connected", "hr_drops" to "2–5",
                "sensor" to "dropped", "music" to "none", "music_controls_used" to "false",
            ),
            e.props(),
        )
    }

    @Test
    fun rideEndOmitsMusicForNonJustRide() {
        val e = RideEnd(
            RideType.CLASS, DurationBucket.M5_15, RideOutcome.SAVED, DiscardReason.NONE,
            HrState.NONE, HrDropsBucket.ZERO, SensorState.OK, music = null, musicControlsUsed = false,
        )
        assertTrue("music" !in e.props())
    }

    @Test
    fun wireNamesMatchSpec() {
        assertEquals("class", RideType.CLASS.wire)
        assertEquals("bike_plus", Tablet.BIKE_PLUS.wire)
        assertEquals("RQ.250113.A", Firmware.RQ_250113_A.wire)
        assertEquals("other", Firmware.of("something-else").wire)
        assertEquals("QT.250804.A", Firmware.of("QT.250804.A").wire)
        assertEquals("not_recording", DiscardReason.NOT_RECORDING.wire)
        assertEquals("n/a", Won.NA.wire)
        assertEquals("150", YouTubeErrorCode(150).wire)
        assertEquals("app_resumed", VisitEndReason.APP_RESUMED.wire)
    }
}
