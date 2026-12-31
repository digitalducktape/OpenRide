package dev.digitalducktape.openride

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.core.content.ContextCompat
import dev.digitalducktape.openride.core.telemetry.OwnMusicSignal
import dev.digitalducktape.openride.core.telemetry.OverlayUse
import dev.digitalducktape.openride.core.telemetry.RideTelemetryTracker
import java.time.Instant
import java.time.ZoneId
import androidx.room.Room
import dev.digitalducktape.openride.core.backup.AutoBackupManager
import dev.digitalducktape.openride.core.ble.BikeBridgeUiStatus
import dev.digitalducktape.openride.core.backup.BackupRepository
import dev.digitalducktape.openride.core.backup.MediaStoreAutoBackupStore
import dev.digitalducktape.openride.core.camera.CameraXFaceSource
import dev.digitalducktape.openride.core.camera.DefaultHeadTracker
import dev.digitalducktape.openride.core.camera.FaceObservation
import dev.digitalducktape.openride.core.camera.HeadCalibration
import dev.digitalducktape.openride.core.camera.HeadFixtureCsv
import dev.digitalducktape.openride.core.camera.HeadTracker
import dev.digitalducktape.openride.core.camera.HeadTrackerState
import dev.digitalducktape.openride.core.camera.UnavailableReason
import dev.digitalducktape.openride.core.content.ChannelHandleResolver
import dev.digitalducktape.openride.core.content.ClassCaptionsSettings
import dev.digitalducktape.openride.core.content.ContentSourceRepository
import dev.digitalducktape.openride.core.content.SharedPrefsClassCaptionsSettings
import dev.digitalducktape.openride.core.content.YouTubeContentRepository
import dev.digitalducktape.openride.core.data.MIGRATION_1_2
import dev.digitalducktape.openride.core.data.MIGRATION_2_3
import dev.digitalducktape.openride.core.data.MIGRATION_3_4
import dev.digitalducktape.openride.core.data.MIGRATION_4_5
import dev.digitalducktape.openride.core.data.MIGRATION_5_6
import dev.digitalducktape.openride.core.data.MIGRATION_6_7
import dev.digitalducktape.openride.core.data.MIGRATION_7_8
import dev.digitalducktape.openride.core.data.MIGRATION_8_9
import dev.digitalducktape.openride.core.data.MIGRATION_9_10
import dev.digitalducktape.openride.core.data.MIGRATION_10_11
import dev.digitalducktape.openride.core.data.MIGRATION_11_12
import dev.digitalducktape.openride.core.data.MIGRATION_12_13
import dev.digitalducktape.openride.core.data.FtpHistoryRepository
import dev.digitalducktape.openride.core.data.MIGRATION_13_14
import dev.digitalducktape.openride.core.data.MIGRATION_14_15
import dev.digitalducktape.openride.core.data.MIGRATION_15_16
import dev.digitalducktape.openride.core.webhook.DefaultWebhookTransport
import dev.digitalducktape.openride.core.webhook.RideWebhook
import dev.digitalducktape.openride.core.webhook.WebhookSender
import dev.digitalducktape.openride.core.webhook.WebhookSettingsStore
import dev.digitalducktape.openride.core.webhook.WorkManagerWebhookQueue
import dev.digitalducktape.openride.core.data.OpenRideDatabase
import dev.digitalducktape.openride.core.data.ProfileHeadCalibrationStore
import dev.digitalducktape.openride.core.data.ProfileRepository
import dev.digitalducktape.openride.core.data.RideRepository
import dev.digitalducktape.openride.core.ble.BridgeHeartRateSource
import dev.digitalducktape.openride.core.ble.OpenRideBikeBridge
import dev.digitalducktape.openride.core.heartrate.AndroidBleScanner
import dev.digitalducktape.openride.core.heartrate.BleHeartRateDataSource
import dev.digitalducktape.openride.core.heartrate.BleScanner
import dev.digitalducktape.openride.core.heartrate.HeartRateManager
import dev.digitalducktape.openride.core.heartrate.ManagedHeartRateDataSource
import dev.digitalducktape.openride.core.heartrate.strapWanted
import dev.digitalducktape.openride.core.profile.ActiveProfileHolder
import dev.digitalducktape.openride.core.profile.AvatarPhotoStore
import dev.digitalducktape.openride.core.ride.AutoPauseSettings
import dev.digitalducktape.openride.core.ride.IntervalSettings
import dev.digitalducktape.openride.core.ride.SharedPrefsIntervalSettings
import dev.digitalducktape.openride.core.ride.RaceSettings
import dev.digitalducktape.openride.core.ride.RideLifecycleSink
import dev.digitalducktape.openride.core.ride.RideSessionManager
import dev.digitalducktape.openride.core.ride.SharedPrefsAutoPauseSettings
import dev.digitalducktape.openride.core.ride.SharedPrefsRaceSettings
import dev.digitalducktape.openride.core.ride.effectiveMaxHeartRateBpm
import dev.digitalducktape.openride.core.route.RouteHolder
import dev.digitalducktape.openride.core.telemetry.AptabaseTelemetry
import dev.digitalducktape.openride.core.telemetry.ClassRideTelemetry
import dev.digitalducktape.openride.core.telemetry.NoOpTelemetry
import dev.digitalducktape.openride.ui.navigation.ScreenViewGate
import dev.digitalducktape.openride.core.telemetry.SdkAptabaseClient
import dev.digitalducktape.openride.core.telemetry.SharedPrefsTelemetryConsentStore
import dev.digitalducktape.openride.core.telemetry.MusicPlayerOpen
import dev.digitalducktape.openride.core.telemetry.MusicSurface
import dev.digitalducktape.openride.core.telemetry.Telemetry
import dev.digitalducktape.openride.core.telemetry.trackSafely
import dev.digitalducktape.openride.core.telemetry.TelemetryConsentStore
import dev.digitalducktape.openride.core.units.SharedPrefsUnitsSettings
import dev.digitalducktape.openride.core.units.UnitsSettings
import dev.digitalducktape.openride.core.update.AvailableUpdate
import dev.digitalducktape.openride.core.update.UpdateCheckResult
import dev.digitalducktape.openride.core.update.UpdateRepository
import dev.digitalducktape.openride.games.bridge.CameraPermission
import dev.digitalducktape.openride.games.bridge.GameBridge
import dev.digitalducktape.openride.games.bridge.TrackerLink
import dev.digitalducktape.openride.games.bridge.toTrackerReading
import dev.digitalducktape.openride.games.session.BitmapAvatarRenderer
import dev.digitalducktape.openride.games.session.GameSessionManager
import dev.digitalducktape.openride.games.session.GameVisitManager
import dev.digitalducktape.openride.games.session.VisitNavigator
import dev.digitalducktape.openride.games.session.GamesSettingsStore
import dev.digitalducktape.openride.games.session.SharedPrefsGamesSettingsStore
import dev.digitalducktape.openride.games.session.NowPlayingFeed
import dev.digitalducktape.openride.games.session.OtherMusicDetector
import dev.digitalducktape.openride.core.music.NowPlayingMonitor
import dev.digitalducktape.openride.core.sensor.BikeDataSource
import dev.digitalducktape.openride.core.sensor.ConnectionState
import dev.digitalducktape.openride.core.sensor.GrupettoBikeDataSource
import dev.digitalducktape.openride.core.sensor.MockBikeDataSource
import java.io.File
import dev.digitalducktape.openride.core.data.Profile
import dev.digitalducktape.openride.core.sensor.offlineFor
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import dev.digitalducktape.openride.overlay.RideOverlayPolicy
import dev.digitalducktape.openride.overlay.RideOverlayService
import dev.digitalducktape.openride.overlay.RideOverlaySettings
import dev.digitalducktape.openride.overlay.SharedPrefsRideOverlaySettings
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/**
 * Simple hand-rolled dependency container (no Hilt/DI framework per project scope), owned by
 * [OpenRideApplication] so [MainActivity], the games host and Compose screens can pull their
 * dependencies from one place via constructor injection.
 *
 * [bikeDataSource] is [MockBikeDataSource] by default; [BuildConfig.USE_REAL_BIKE_SENSOR]
 * (default `false`) switches it to [GrupettoBikeDataSource] (backed by the shared
 * `:peloton-sensors` and `:afferfree` modules) alongside [OpenRideBikeBridge] (`:bike-bridge`).
 * Every other layer only depends on the [BikeDataSource] interface, so this toggle is the one
 * place the choice is made.
 */
class AppContainer(private val applicationContext: Context) {
    /** Long-lived scope for singletons that need to run coroutines outside any one screen's lifecycle. */
    private val containerScope = CoroutineScope(SupervisorJob())

    private val database: OpenRideDatabase by lazy {
        Room.databaseBuilder(
            applicationContext,
            OpenRideDatabase::class.java,
            OpenRideDatabase.DATABASE_NAME,
        ).addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12, MIGRATION_12_13, MIGRATION_13_14, MIGRATION_14_15, MIGRATION_15_16).build()
    }

    /** Rider avatar photos on disk (camera capture feature); paths live on [dev.digitalducktape.openride.core.data.Profile.avatarPhotoPath]. */
    val avatarPhotoStore: AvatarPhotoStore by lazy {
        AvatarPhotoStore(File(applicationContext.filesDir, "avatars"))
    }

    val profileRepository: ProfileRepository by lazy {
        ProfileRepository(database.profileDao(), onProfileDeleted = { webhookSettings.clear(it.uuid) })
    }

    /**
     * The active rider, kept loaded for the life of the process so every screen draws with it on
     * its first frame (no rider-less frame, then a pop-in: rider bike test, 2026-10-21). `null`
     * while no rider is selected, or until the profile table's first read.
     */
    val activeProfile: StateFlow<Profile?> by lazy {
        combine(activeProfileHolder.activeProfileId, profileRepository.observeProfiles()) { id, profiles ->
            profiles.firstOrNull { it.id == id }
        }.stateIn(containerScope, SharingStarted.Eagerly, null)
    }

    val rideRepository: RideRepository by lazy {
        RideRepository(database, database.rideDao(), database.gameResultDao(), database.ftpHistoryDao())
    }

    val ftpHistoryRepository: FtpHistoryRepository by lazy {
        FtpHistoryRepository(database, database.profileDao(), database.ftpHistoryDao(), database.rideDao())
    }

    /** Whole-database backup/restore to one shareable file (PRD P1-8, T15). */
    val backupRepository: BackupRepository by lazy {
        BackupRepository(
            database, database.profileDao(), database.rideDao(), avatarPhotoStore, database.gameResultDao(), database.ftpHistoryDao(),
            onProfilesReplaced = webhookSettings::retainOnly,
        )
    }

    /**
     * Rolling automatic backup to shared Downloads storage plus silent restore on an empty
     * database, so an app update/reinstall doesn't lose ride data. Started once from
     * [OpenRideApplication.onCreate].
     */
    val autoBackupManager: AutoBackupManager by lazy {
        AutoBackupManager(
            backupRepository = backupRepository,
            store = MediaStoreAutoBackupStore(applicationContext),
            scope = containerScope,
            dataChanges = combine(
                database.profileDao().observeAll(),
                database.rideDao().observeRideCount(),
                // A game session saves its results just after its ride; FTP history can append on same-watt tests.
                database.gameResultDao().observeCount(),
                database.ftpHistoryDao().observeCount(),
            ) { profiles, rideCount, resultCount, ftpCount -> listOf(profiles, rideCount, resultCount, ftpCount) },
            isDatabaseEmpty = {
                database.profileDao().getAllOnce().isEmpty() && database.rideDao().getAllRidesOnce().isEmpty()
            },
            telemetry = telemetry,
        )
    }

    private val appInForeground: StateFlow<Boolean> by lazy {
        ProcessLifecycleOwner.get().lifecycle.currentStateFlow
            .map { it.isAtLeast(Lifecycle.State.STARTED) }
            .distinctUntilChanged()
            .stateIn(containerScope, SharingStarted.Eagerly, false)
    }

    /** Shared foreground-or-riding gate for both bike hardware sensors and the BLE/DirCon bridge. */
    private val boardWanted: StateFlow<Boolean> by lazy {
        strapWanted(
            foreground = appInForeground,
            // Read on first collection: rideSessionManager takes bikeDataSource.
            rideActive = flow { emitAll(rideSessionManager.keepAwake) },
            grace = 5.seconds,
        ).stateIn(containerScope, SharingStarted.Eagerly, false)
    }

    private val grupettoBikeDataSource: GrupettoBikeDataSource? by lazy {
        if (BuildConfig.USE_REAL_BIKE_SENSOR) {
            GrupettoBikeDataSource.create(
                context = applicationContext,
                scope = containerScope,
                boardWanted = boardWanted,
                appInForeground = appInForeground,
                telemetry = telemetry,
            ).also { it.start() }
        } else {
            null
        }
    }

    val bikeDataSource: BikeDataSource by lazy {
        grupettoBikeDataSource ?: MockBikeDataSource(scope = containerScope)
    }

    /**
     * Two-way HR bridge: receives Bike Studio Watch BPM on `7A4C0002` into [heartRateManager]
     * and mirrors paired BLE chest-strap BPM out to [bikeBridge] without feedback loops.
     */
    val bridgeHeartRateSource: BridgeHeartRateSource by lazy {
        BridgeHeartRateSource(scope = containerScope)
    }

    /**
     * Embedded `:bike-bridge` (FTMS/CPS/HRS/`7A4C` BLE + DirCon + BridgeArbiter), active on real
     * bike builds while [boardWanted] is true so OpenRide runs standalone without Grupetto.
     */
    val bikeBridge: OpenRideBikeBridge? by lazy {
        val realSource = grupettoBikeDataSource ?: return@lazy null
        OpenRideBikeBridge(
            context = applicationContext,
            sensorInterface = realSource.sensorInterface,
            heartRateSource = bridgeHeartRateSource,
            scope = containerScope,
            bridgeWanted = boardWanted,
            platformProvider = { realSource.platform },
            directControllerProvider = { realSource.directController },
        ).also { it.start() }
    }

    /**
     * Whether the bike's sensors count as offline, by the app's one rule (issue #56,
     * [offlineFor]): anything but Connected, a silent board included, for 10 s. `null` until
     * that is known. The top bar, the ride screens and the games all read this, so they agree.
     */
    val sensorsOffline: StateFlow<Boolean?> by lazy {
        bikeDataSource.connectionState.offlineFor().stateIn(containerScope, SharingStarted.Eagerly, null)
    }

    /** Live status of the embedded BLE/DirCon bridge for the top bar, or `null` on mock builds. */
    val bikeBridgeStatus: StateFlow<BikeBridgeUiStatus?> by lazy {
        bikeBridge?.uiStatus ?: MutableStateFlow(null)
    }

    /** `true` when Bike+ direct USB access needs the rider to tap OK on Android's USB prompt. */
    val sensorNeedsUsbPermission: StateFlow<Boolean> by lazy {
        grupettoBikeDataSource?.needsUsbPermission ?: MutableStateFlow(false)
    }

    /** Human-readable sensor backend label (e.g. "Built-in AfferFree", "Affernet") for the status dialog. */
    val sensorProviderLabel: StateFlow<String?> by lazy {
        grupettoBikeDataSource?.equipmentStatus
            ?.map { it.provider?.label }
            ?.distinctUntilChanged()
            ?.stateIn(containerScope, SharingStarted.Eagerly, null)
            ?: MutableStateFlow(null)
    }

    /** Explicitly opens Android's Bike+ USB permission dialog on rider tap. */
    fun requestBikeUsbPermission() {
        grupettoBikeDataSource?.requestUsbPermission()
    }

    /** Retries starting the embedded BLE/DirCon bridge (e.g. after granting API 31+ BT permissions). */
    fun retryBikeBridge() {
        bikeBridge?.retryStart()
    }

    /**
     * `true` when the direct USB reader yielded because an installed AfferFree/Grupetto provider
     * holds the board and Android denied OpenRide permission to bind it.
     */
    val sensorProviderPermissionBlocked: StateFlow<Boolean> by lazy {
        grupettoBikeDataSource?.providerPermissionBlocked
            ?: MutableStateFlow(false)
    }

    val rideSessionManager: RideSessionManager by lazy {
        RideSessionManager(
            bikeDataSource = bikeDataSource,
            rideRepository = rideRepository,
            scope = containerScope,
            heartRateBpm = heartRateManager.bpm,
            autoPauseEnabled = { autoPauseSettings.enabled.value },
            telemetry = telemetry,
            rideTracker = rideSessionTracker,
            onRideSaved = rideWebhook::onRideSaved,
            maxHeartRateBpm = { id, startEpochMs ->
                val profile = activeProfile.value?.takeIf { it.id == id } ?: profileRepository.getProfile(id)
                val rideYear = Instant.ofEpochMilli(startEpochMs).atZone(ZoneId.systemDefault()).year
                profile?.effectiveMaxHeartRateBpm(rideYear)
            },
            onLifecycleEvent = RideLifecycleSink { signal, rideId ->
                bikeBridge?.onLifecycle(signal, rideId)
            },
            onClassEnded = { elapsed, finished -> classRideTelemetry.end(elapsed, finished) },
        )
    }

    /** Per-rider ride webhook settings (#105), kept out of every backup. */
    val webhookSettings: WebhookSettingsStore by lazy { WebhookSettingsStore(applicationContext) }

    /** The opt-in ride webhook (#105): queues each saved ride for riders who turned it on. */
    val rideWebhook: RideWebhook by lazy {
        RideWebhook(
            settings = webhookSettings,
            rideDao = database.rideDao(),
            profileDao = database.profileDao(),
            sender = WebhookSender(
                transport = DefaultWebhookTransport(),
                appVersion = BuildConfig.VERSION_NAME,
                installId = webhookSettings::installId,
            ),
            queue = WorkManagerWebhookQueue(applicationContext),
            telemetry = telemetry,
        )
    }

    /** The tracker rides use: none when this build can't send, so no per-ride work is done for nothing. */
    val rideSessionTracker: RideTelemetryTracker? by lazy {
        if (telemetry === NoOpTelemetry) null else rideTelemetryTracker
    }

    /** Which navigation changes are new `screen_view`s, across both nav hosts (#85). */
    val screenViewGate: ScreenViewGate by lazy { ScreenViewGate() }

    /** Collects `ride_end`'s per-ride props (#85); the mini player marks its button presses on it. */
    val rideTelemetryTracker: RideTelemetryTracker by lazy {
        RideTelemetryTracker(
            hrConnection = heartRateManager.connectionState,
            strapWanted = heartRateManager.strapWanted,
            strapSaved = heartRateManager.strapSaved,
            sensorsOffline = sensorsOffline,
            ownMusic = ownMusicSignal,
            scope = containerScope,
            overlayBlocked = {
                when {
                    !rideOverlaySettings.prefs.value.enabled -> OverlayUse.OFF
                    !RideOverlayService.permitted(applicationContext) -> OverlayUse.NO_PERMISSION
                    else -> null
                }
            },
            cuesMuted = { intervalSettings.audioPrefs.value.muted },
        )
    }

    /** A track is actually playing in the rider's music app (not just open or paused). Also read by the games. */
    val ownMusicSignal: OwnMusicSignal by lazy {
        OwnMusicSignal { nowPlaying.nowPlaying.value?.isPlaying == true }
    }

    /** The floating metrics overlay's settings (#100): on/off, and where and how the rider left the card. */
    val rideOverlaySettings: RideOverlaySettings by lazy { SharedPrefsRideOverlaySettings(applicationContext) }

    /** Miles or kilometres, for the whole app (#103). */
    val unitsSettings: UnitsSettings by lazy { SharedPrefsUnitsSettings(applicationContext) }

    /** Whether rides auto-pause when the rider stops pedaling: on unless the rider turns it off. */
    val autoPauseSettings: AutoPauseSettings by lazy { SharedPrefsAutoPauseSettings(applicationContext) }

    /** Remembers the last interval workout and guided-workout audio cue settings. */
    val intervalSettings: IntervalSettings by lazy { SharedPrefsIntervalSettings(applicationContext) }

    /** Whether YouTube classes start with captions hidden: on unless the rider turns it off (then YouTube decides). */
    val classCaptionsSettings: ClassCaptionsSettings by lazy { SharedPrefsClassCaptionsSettings(applicationContext) }

    /** Whether the rider has put the race in the class player away. */
    val raceSettings: RaceSettings by lazy { SharedPrefsRaceSettings(applicationContext) }

    /**
     * Starts [RideOverlayService] whenever an app ride starts recording ([RideOverlayPolicy.serviceWanted]),
     * so the ride keeps recording with another app in front (#100); the service stops itself when
     * the ride ends. Once per process, from [OpenRideApplication.onCreate].
     */
    fun startRideOverlayWatch() {
        containerScope.launch(Dispatchers.Main) {
            rideSessionManager.state
                .map { RideOverlayPolicy.serviceWanted(it, rideSessionManager.isGameRide) }
                .distinctUntilChanged()
                .collect { wanted -> if (wanted) RideOverlayService.start(applicationContext) }
        }
    }

    /**
     * Camera head lean/standing for the mini-games (#33). The camera only runs while a game sets
     * a tracker mode other than `off`. Each rider's lean extremes are kept in
     * `Profile.headCalibration`.
     */
    val headTracker: HeadTracker by lazy {
        DefaultHeadTracker(
            faceSource = headFaceSource,
            calibrationStore = ProfileHeadCalibrationStore(database.profileDao()),
            activeProfileId = activeProfileHolder.activeProfileId,
            hasCameraPermission = {
                ContextCompat.checkSelfPermission(applicationContext, Manifest.permission.CAMERA) ==
                    PackageManager.PERMISSION_GRANTED
            },
            scope = containerScope,
            frameLog = if (BuildConfig.DEBUG) ::logHeadFrame else null,
            keepCameraOnNoFace = ::trackerLoadSwitchOn,
        )
    }

    /**
     * The mock debug build's tracker load switch: with `files/tracker_load` present, the camera
     * and face detection keep running after a no-face calibration, so a game's frame rate can be
     * measured with the tracker's load and nobody on the bike (docs/GAMES.md, Kart Race). Off in
     * release and `debugReal`, whatever the file says.
     */
    private fun trackerLoadSwitchOn(): Boolean =
        BuildConfig.DEBUG && !BuildConfig.USE_REAL_BIKE_SENSOR &&
            java.io.File(applicationContext.filesDir, TRACKER_LOAD_FILE).exists()

    /**
     * Debug builds: one line per camera frame with the raw and filtered lean, and the face as a
     * fixture CSV row (numbers only) so a ride can be replayed in the unit tests. Silent unless
     * enabled: `adb shell setprop log.tag.HeadTrackerFrames VERBOSE`.
     */
    private fun logHeadFrame(timestampMs: Long, face: FaceObservation?, state: HeadTrackerState) {
        if (!Log.isLoggable(HEAD_FRAMES_TAG, Log.VERBOSE)) return
        Log.v(
            HEAD_FRAMES_TAG,
            String.format(
                java.util.Locale.US,
                "raw=%+.3f lean=%+.3f depth=%+.3f standing=%d state=%d away=%d fixture=%s",
                state.rawLeanX, state.leanX, state.leanDepth, if (state.standing) 1 else 0, state.trackerState.code,
                if (state.lookingAway) 1 else 0,
                HeadFixtureCsv.format(HeadFixtureCsv.Row(timestampMs, "live", face, bikeDataSource.metrics.value.cadenceRpm)),
            ),
        )
    }

    /**
     * The camera under [headTracker]. Only [headTracker] starts and stops it; the debug bench
     * reads its frame-rate stats and taps its frames for fixtures.
     */
    val headFaceSource: CameraXFaceSource by lazy { CameraXFaceSource(applicationContext) }

    /** Scopes the session to whichever rider is currently selected (PRD P0-3). */
    val activeProfileHolder: ActiveProfileHolder by lazy {
        ActiveProfileHolder(applicationContext)
    }

    /** BLE scanning for nearby heart-rate straps (PRD P1-4, T17), used by the pairing screen. */
    val bleScanner: BleScanner by lazy {
        AndroidBleScanner(applicationContext)
    }

    /**
     * Connects to whichever BLE strap is paired for the active profile and exposes a single
     * live bpm/connection-state pair (PRD P1-4, T17). Constructed eagerly from
     * [OpenRideApplication.onCreate] (not just whenever a screen happens to reference it first) so it
     * starts observing the active profile the moment the app launches, same reasoning as
     * [rideSessionManager]'s screen-on observation.
     */
    val heartRateManager: HeartRateManager by lazy {
        HeartRateManager(
            activeProfileHolder = activeProfileHolder,
            profileRepository = profileRepository,
            connectionFactory = { address ->
                mirroringStrapSource(BleHeartRateDataSource(applicationContext, address))
            },
            scope = containerScope,
            wanted = strapWanted(
                foreground = ProcessLifecycleOwner.get().lifecycle.currentStateFlow
                    .map { it.isAtLeast(Lifecycle.State.STARTED) },
                // Read on first collection, not here: rideSessionManager takes this manager's
                // bpm, so touching it while building this one loops forever (a crash on launch).
                rideActive = flow { emitAll(rideSessionManager.keepAwake) },
            ),
            fallbackSourceFactory = { bridgeHeartRateSource },
        )
    }

    /** Mirrors paired BLE chest-strap BPM into [bridgeHeartRateSource] and clears on disconnect/stop. */
    private fun mirroringStrapSource(delegate: ManagedHeartRateDataSource): ManagedHeartRateDataSource =
        object : ManagedHeartRateDataSource by delegate {
            private var mirrorJob: kotlinx.coroutines.Job? = null
            override fun start() {
                delegate.start()
                mirrorJob?.cancel()
                mirrorJob = containerScope.launch {
                    combine(delegate.connectionState, delegate.bpm) { state, bpm ->
                        if (state == ConnectionState.Connected) bpm else null
                    }.distinctUntilChanged().collect { bridgeHeartRateSource.updatePairedStrapBpm(it) }
                }
            }
            override fun stop() {
                mirrorJob?.cancel()
                mirrorJob = null
                bridgeHeartRateSource.updatePairedStrapBpm(null)
                delegate.stop()
            }
        }

    /**
     * Mini-games (#32): the app-scoped side of the Godot bridge. One per process, like the
     * Godot engine itself, so every GameHostActivity (and the engine's one plugin instance)
     * shares it and the same live sensor feed.
     */
    val gameBridge: GameBridge by lazy {
        GameBridge(
            bikeDataSource = bikeDataSource,
            sensorsOffline = sensorsOffline,
            heartRateBpm = heartRateManager.bpm,
            trackerReading = { headTracker.state.value.toTrackerReading() },
            riderMusic = { riderMusic.value },
            musicControl = {
                NowPlayingFeed.control(nowPlaying, it)
                reportGamesMusicReach()
                runCatching {
                    rideTelemetryTracker.markMusicControl()
                    gameVisitManager.markMusicControl()
                }
            },
        ).also { bridge ->
            // The hub's music card: the rider's track, sent as it changes.
            NowPlayingFeed(applicationContext, nowPlaying, bridge::publishNowPlaying, containerScope)
        }
    }

    /**
     * The rider has their own music, so game music stays off (rider's call, 2026-10-27: no
     * switch, sound effects keep playing). With Now playing access, that's the mini player
     * having a track, playing or paused; without it, [otherMusicDetector]'s guess. Checked once
     * a second off the main thread, since the games read it every frame.
     */
    val riderMusic: StateFlow<Boolean> by lazy {
        flow {
            while (true) {
                emit(if (nowPlaying.hasAccess.value) nowPlaying.nowPlaying.value != null else otherMusicDetector.otherMusicActive())
                delay(RIDER_MUSIC_CHECK_MS)
            }
        }.flowOn(Dispatchers.Default).stateIn(containerScope, SharingStarted.Eagerly, false)
    }

    /** The rider's telemetry opt-in (#85). Nothing is sent unless they have granted it. */
    val telemetryConsent: TelemetryConsentStore by lazy { SharedPrefsTelemetryConsentStore(applicationContext) }

    /** The class events of the video ride in progress (#85). */
    val classRideTelemetry: ClassRideTelemetry by lazy { ClassRideTelemetry(telemetry) }

    /** [NoOpTelemetry] unless this build can send (release, with an app key). */
    val telemetry: Telemetry by lazy {
        if (!BuildConfig.TELEMETRY_SEND || BuildConfig.APTABASE_APP_KEY.isBlank()) {
            NoOpTelemetry
        } else {
            AptabaseTelemetry(
                telemetryConsent,
                SdkAptabaseClient(
                    applicationContext,
                    BuildConfig.APTABASE_APP_KEY,
                    BuildConfig.TELEMETRY_DEBUG_EVENTS,
                    BuildConfig.VERSION_NAME,
                ),
            )
        }
    }

    /**
     * Mini-games sessions (#35): walks each session's plan over [gameBridge] and records it as a
     * ride through [rideSessionManager] plus its game results. App-scoped, on the main thread,
     * so a session's ride is saved even after the games host has gone to the back.
     */
    /** The Games hub's settings (#38): game audio and the camera-games switch. */
    val gamesSettings: GamesSettingsStore by lazy { SharedPrefsGamesSettingsStore(applicationContext) }

    /** Read by the Games hub for the rider's bests (#38). */
    val gameResultDao get() = database.gameResultDao()

    /** The plan runner (Games hub): walks one plan at a time over [gameBridge] for [gameVisitManager]. */
    val gameSessionManager: GameSessionManager by lazy {
        GameSessionManager(
            signals = gameBridge,
            scope = gamesScope,
            tracker = gameTrackerLink,
            audioPrefs = { gamesSettings.settings.value.audio },
            log = gamesLog,
            telemetry = telemetry,
            ownMusic = ownMusicSignal,
        )
    }

    /** The head tracker as the games use it: the visit's session and the plans' modes. */
    val gameTrackerLink: TrackerLink by lazy { TrackerLink(headTracker, gameBridge, gamesScope, gamesLog, telemetry) }

    /**
     * The Games hub visit (spec 2026-10-19): the bridge's session from entering games to
     * leaving them, recorded as one ride through [rideSessionManager] plus its game results.
     * App-scoped, on the main thread, so the ride is saved even after the host has gone to the
     * back. `MainActivity` ends a live visit when the app comes back ([GameVisitManager.endIfLive]).
     */
    val gameVisitManager: GameVisitManager by lazy {
        GameVisitManager(
            signals = gameBridge,
            scope = gamesScope,
            runner = gameSessionManager,
            rideSessionManager = rideSessionManager,
            routeLoaded = { routeHolder.activeRoute.value != null },
            gameResultDao = database.gameResultDao(),
            activeProfileId = { activeProfileHolder.activeProfileId.value },
            profile = { profileRepository.getProfile(it) },
            settings = gamesSettings,
            cameraPermission = ::gamesCameraPermission,
            cameraFailed = {
                headTracker.state.value.unavailable.let { it == UnavailableReason.NO_FACE || it == UnavailableReason.NO_CAMERA }
            },
            sameDayExtremes = { profile ->
                HeadCalibration.fromJson(profile.headCalibration)?.isFreshAt(System.currentTimeMillis(), ZoneId.systemDefault()) == true
            },
            tracker = gameTrackerLink,
            pedalling = { bikeDataSource.metrics.value.cadenceRpm > 0 },
            avatar = BitmapAvatarRenderer(applicationContext.cacheDir)::render,
            navigator = visitNavigator,
            log = gamesLog,
            telemetry = telemetry,
            ownMusic = ownMusicSignal,
        )
    }

    /** The games' music card was used: `music_player_open` (games), once per process, since it has no separate open. */
    private fun reportGamesMusicReach() {
        if (!gamesMusicReported.compareAndSet(false, true)) return
        telemetry.trackSafely { MusicPlayerOpen(MusicSurface.GAMES) }
    }

    private val gamesMusicReported = java.util.concurrent.atomic.AtomicBoolean(false)

    /** Where the app goes after a games visit (the ride summary, or the profile editor): consumed by the NavHost. */
    val visitNavigator: VisitNavigator by lazy { VisitNavigator() }

    /**
     * The camera permission as the hub shows it. Android can't tell "never asked" from "denied
     * for good" before asking, so it's `ask` until the host's prompt is refused
     * ([gamesCameraPermissionRefused], set by the host).
     */
    private fun gamesCameraPermission(): CameraPermission = when {
        ContextCompat.checkSelfPermission(applicationContext, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED ->
            CameraPermission.GRANTED
        gamesCameraPermissionRefused -> CameraPermission.DENIED
        else -> CameraPermission.ASK
    }

    /** The rider refused the camera permission and Android won't ask again. */
    @Volatile
    var gamesCameraPermissionRefused = false

    /** The games' main-thread scope: the visit and the plan runner touch their state only on it. */
    val gamesScope: CoroutineScope by lazy { CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate) }

    val gamesLog: (String) -> Unit = { Log.i(GAMES_LOG_TAG, it) }

    /**
     * Tells the rider's own music from the Godot engine's player (#35), for [riderMusic] while
     * Now playing access is off. The games host calls [OtherMusicDetector.engineStarting]
     * before the engine starts.
     */
    val otherMusicDetector: OtherMusicDetector by lazy {
        val audioManager = applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        OtherMusicDetector(
            players = {
                audioManager.activePlaybackConfigurations
                    .filter { it.audioAttributes.usage == AudioAttributes.USAGE_MEDIA }
            },
            musicActive = { audioManager.isMusicActive },
        ).also { detector ->
            audioManager.registerAudioPlaybackCallback(
                object : AudioManager.AudioPlaybackCallback() {
                    override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>?) {
                        detector.observe()
                    }
                },
                Handler(Looper.getMainLooper()),
            )
        }
    }

    /** The Classes tab's configured source list — seeded catalog plus rider additions. */
    val contentSourceRepository: ContentSourceRepository by lazy {
        ContentSourceRepository(database.contentSourceDao())
    }

    /** Curated YouTube-channel content for the Classes browser (PRD P0-6, T9/T10). */
    val contentRepository: YouTubeContentRepository by lazy {
        YouTubeContentRepository(applicationContext, contentSourceRepository)
    }

    /** Resolves pasted channel/playlist links for the Content Sources screen. */
    val channelHandleResolver: ChannelHandleResolver by lazy {
        ChannelHandleResolver()
    }

    /** The currently-loaded GPX route overlay for the ride screen (PRD #21/T21), if any. */
    val routeHolder: RouteHolder by lazy {
        RouteHolder(telemetry = telemetry)
    }

    /** What the rider's music app is playing, for the mini player (top bar and Just Ride). */
    val nowPlaying: NowPlayingMonitor by lazy { NowPlayingMonitor(applicationContext) }

    /** Fetch/download side of the GitHub-native self-updater (PRD #22/T22). */
    val updateRepository: UpdateRepository by lazy {
        UpdateRepository(applicationContext, telemetry = telemetry)
    }

    private val _updateAvailability = MutableStateFlow<AvailableUpdate?>(null)

    /** The newer release found by the last launch check, or null if none / not yet checked. */
    val updateAvailability: StateFlow<AvailableUpdate?> = _updateAvailability.asStateFlow()

    private val _updateBannerDismissed = MutableStateFlow(false)

    /** Whether the rider dismissed the Home update banner this session (resets on relaunch). */
    val updateBannerDismissed: StateFlow<Boolean> = _updateBannerDismissed.asStateFlow()

    /** Hides the Home update banner until the next launch (the update stays reachable via Profile). */
    fun dismissUpdateBanner() {
        _updateBannerDismissed.value = true
    }

    /**
     * Best-effort launch check (PRD #22/T22): asks GitHub for the latest release and, if it's
     * newer, publishes it to [updateAvailability] for the Home banner. Silent on any failure —
     * a launch must never be blocked or interrupted by the updater. Called from [OpenRideApplication].
     */
    suspend fun refreshUpdateAvailability(currentVersionCode: Int, assetInfix: String) {
        val result = updateRepository.check(currentVersionCode, assetInfix)
        if (result is UpdateCheckResult.Available) {
            _updateAvailability.value = result.update
        }
    }
}

private const val GAMES_LOG_TAG = "OpenRideGames"

/** How often [AppContainer.riderMusic] looks again: a song starting reaches the games within a second. */
private const val RIDER_MUSIC_CHECK_MS = 1_000L

/**
 * Builds a [ViewModelProvider.Factory] from a plain lambda, so screens can construct their
 * view models straight from [AppContainer] dependencies (manual DI, no Hilt) while still
 * getting normal [ViewModel] lifecycle/state-retention behavior from Compose Navigation's
 * per-destination [androidx.lifecycle.ViewModelStoreOwner].
 */
private const val HEAD_FRAMES_TAG = "HeadTrackerFrames"
private const val TRACKER_LOAD_FILE = "tracker_load"

fun <T : ViewModel> viewModelFactory(create: () -> T): ViewModelProvider.Factory =
    object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <VM : ViewModel> create(modelClass: Class<VM>): VM = create() as VM
    }
