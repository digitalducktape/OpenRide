package dev.digitalducktape.openride.ui.main

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import dev.digitalducktape.openride.ui.designsystem.component.OrSecondaryButton
import dev.digitalducktape.openride.ui.designsystem.component.OrAccentButton
import dev.digitalducktape.openride.ui.common.ExportShare
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import dev.digitalducktape.openride.core.webhook.WebhookState
import kotlinx.coroutines.flow.flowOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import dev.digitalducktape.openride.ui.navigation.ReportScreenViews
import dev.digitalducktape.openride.AppContainer
import dev.digitalducktape.openride.core.ble.OpenRideBikeBridge
import dev.digitalducktape.openride.ui.profile.OverlayAsk
import dev.digitalducktape.openride.overlay.RideOverlayService
import dev.digitalducktape.openride.core.ride.RideSessionState
import dev.digitalducktape.openride.viewModelFactory
import dev.digitalducktape.openride.core.sensor.ConnectionState
import dev.digitalducktape.openride.core.ride.FtpTestWorkout
import dev.digitalducktape.openride.core.ride.GuidedTonePlayer
import dev.digitalducktape.openride.core.ride.RideEntryResult
import dev.digitalducktape.openride.core.telemetry.RideEntry
import dev.digitalducktape.openride.ui.ride.FtpTestStartDialog
import dev.digitalducktape.openride.ui.navigation.chooseClass
import dev.digitalducktape.openride.ui.navigation.rememberRideEntryHandler
import dev.digitalducktape.openride.ui.navigation.requestGames
import dev.digitalducktape.openride.ui.designsystem.component.OrConfirmDialog
import dev.digitalducktape.openride.ui.classes.ClassesRoute
import dev.digitalducktape.openride.core.music.MusicApps
import dev.digitalducktape.openride.core.telemetry.ClassSource
import dev.digitalducktape.openride.core.telemetry.GamesEntry
import dev.digitalducktape.openride.core.telemetry.GamesOpen
import dev.digitalducktape.openride.core.telemetry.MusicAppChosen
import dev.digitalducktape.openride.core.telemetry.MusicAppMapping
import dev.digitalducktape.openride.core.telemetry.NotificationAccessReporter
import dev.digitalducktape.openride.core.telemetry.OverlaySetting
import dev.digitalducktape.openride.core.telemetry.PrsReset
import dev.digitalducktape.openride.core.telemetry.Screen
import dev.digitalducktape.openride.core.telemetry.ScreenView
import dev.digitalducktape.openride.core.telemetry.OverlayPermissionReporter
import dev.digitalducktape.openride.core.telemetry.OnOff
import dev.digitalducktape.openride.core.telemetry.trackSafely
import dev.digitalducktape.openride.ui.music.MiniPlayer
import dev.digitalducktape.openride.ui.music.openMusicAccessSettings
import dev.digitalducktape.openride.ui.designsystem.OrColors
import dev.digitalducktape.openride.ui.designsystem.OrSpacing
import dev.digitalducktape.openride.ui.designsystem.component.OrNavBar
import dev.digitalducktape.openride.ui.designsystem.component.OrNavBarItem
import dev.digitalducktape.openride.ui.designsystem.component.OrTopBar
import dev.digitalducktape.openride.ui.classes.ClassChoice
import dev.digitalducktape.openride.ui.classes.ClassesViewModel
import dev.digitalducktape.openride.ui.games.GamesLauncherScreen
import dev.digitalducktape.openride.ui.games.launchGames
import dev.digitalducktape.openride.ui.history.HistoryRoute
import dev.digitalducktape.openride.ui.history.HistoryViewModel
import dev.digitalducktape.openride.ui.history.Redo
import dev.digitalducktape.openride.ui.home.HomeRoute
import dev.digitalducktape.openride.ui.home.HomeViewModel
import dev.digitalducktape.openride.ui.navigation.Destinations
import dev.digitalducktape.openride.ui.navigation.MainTabs
import dev.digitalducktape.openride.ui.profile.ProfileTabScreen
import dev.digitalducktape.openride.ui.profile.ProfileTabViewModel

/**
 * The tabbed section of the app (docs/MAIN_UI_REFRESH.md §3, "Shell"): the shared [OrTopBar]
 * (the tab's title, the screen's own actions, the rider), a nested `NavHost` for the tabs, and
 * the [OrNavBar] along the bottom (Home / Classes / Games / History / Profile, see
 * [TopLevelDestination]), as on the stock bike software. Starting a ride or switching riders navigates the
 * *outer* nav controller (passed in), which lives one level up in
 * [dev.digitalducktape.openride.ui.navigation.OpenRideNavHost] — those flows intentionally
 * leave this tabbed chrome behind rather than becoming a fifth tab.
 */
@Composable
fun MainScaffold(
    appContainer: AppContainer,
    outerNavController: NavHostController,
    onOpenClassPage: (ClassChoice) -> Unit,
    modifier: Modifier = Modifier,
) {
    val innerNavController = rememberNavController()
    val backStackEntry by innerNavController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route

    // Single top, state saved/restored per tab.
    fun navigateToTab(route: String) {
        innerNavController.navigate(route) {
            popUpTo(innerNavController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    val activeProfile by appContainer.activeProfile.collectAsState()

    // Every tab's view model, made here when the tabs first show rather than when each tab is
    // first opened, so their data is already loaded and a tab draws whole on its first frame
    // (rider bike test, 2026-10-21: History and Profile filled in piece by piece).
    val homeViewModel: HomeViewModel = viewModel(
        factory = viewModelFactory {
            HomeViewModel(
                appContainer.activeProfileHolder,
                appContainer.profileRepository,
                appContainer.rideSessionManager,
                appContainer.rideRepository,
                routeLoaded = { appContainer.routeHolder.activeRoute.value != null },
                units = appContainer.unitsSettings.system,
                intervalSettings = appContainer.intervalSettings,
            )
        },
    )
    val classesViewModel: ClassesViewModel = viewModel(
        factory = viewModelFactory {
            ClassesViewModel(
                appContainer.contentRepository,
                appContainer.rideSessionManager,
                appContainer.activeProfileHolder,
                appContainer.rideRepository,
                routeLoaded = { appContainer.routeHolder.activeRoute.value != null },
                classTelemetry = appContainer.classRideTelemetry,
            )
        },
    )
    val historyViewModel: HistoryViewModel = viewModel(
        factory = viewModelFactory {
            HistoryViewModel(
                appContainer.activeProfileHolder,
                appContainer.rideRepository,
                appContainer.telemetry,
                units = appContainer.unitsSettings.system,
            )
        },
    )
    val profileViewModel: ProfileTabViewModel = viewModel(
        factory = viewModelFactory {
            ProfileTabViewModel(
                appContainer.activeProfileHolder,
                appContainer.profileRepository,
                appContainer.backupRepository,
                appContainer.rideRepository,
                appContainer.telemetry,
                appContainer.telemetryConsent,
            )
        },
    )
    val classRows by classesViewModel.rows.collectAsState()
    val classGrid by classesViewModel.gridVideos.collectAsState()
    val history by historyViewModel.uiState.collectAsState()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val manager = appContainer.rideSessionManager
    val session by manager.activeSession.collectAsState()
    val sessionState by manager.state.collectAsState()
    val elapsed by manager.elapsedSec.collectAsState()
    val autoPaused by manager.autoPaused.collectAsState()
    val requestRide = rememberRideEntryHandler(manager, outerNavController, appContainer.telemetry)
    val chooseClass = { choice: ClassChoice -> manager.chooseClass(choice, onOpenClassPage, requestRide) }
    var showRiderWarning by remember { mutableStateOf(false) }

    fun openGames(from: GamesEntry) = requestRide {
        manager.requestGames {
            appContainer.telemetry.trackSafely { GamesOpen(from) }
            launchGames(context)
        }
    }

    fun returnToRide() = requestRide {
        when (val state = manager.state.value) {
            is RideSessionState.Finished -> RideEntryResult.Finished(state.ride.id)
            RideSessionState.Active, RideSessionState.Paused ->
                manager.activeSession.value?.let { RideEntryResult.Existing(it) } ?: RideEntryResult.Rejected
            RideSessionState.Idle -> RideEntryResult.Rejected
        }
    }

    var confirmResetPrs by remember { mutableStateOf(false) }
    var ftpTestFrom by remember { mutableStateOf<RideEntry?>(null) }
    ftpTestFrom?.let { from ->
        val audioPrefs by appContainer.intervalSettings.audioPrefs.collectAsState()
        FtpTestStartDialog(
            currentFtp = activeProfile?.ftp,
            audioPrefs = audioPrefs,
            onSetMuted = appContainer.intervalSettings::setMuted,
            onPreviewSound = GuidedTonePlayer::playPreview,
            onDismiss = { ftpTestFrom = null },
            onStart = {
                ftpTestFrom = null
                val riderId = activeProfile?.id ?: return@FtpTestStartDialog
                val test = FtpTestWorkout(targetFtpWatts = activeProfile?.ftp)
                requestRide {
                    manager.requestFtpTest(
                        profileId = riderId,
                        test = test,
                        entry = from,
                        route = appContainer.routeHolder.activeRoute.value != null,
                    )
                }
            },
        )
    }
    if (confirmResetPrs) {
        OrConfirmDialog(
            title = "Reset PRs for ${activeProfile?.name ?: "this rider"}?",
            text = "Are you sure? This is permanent. Every PR and crown goes, and you start fresh. Your rides and totals stay.",
            confirmText = "Reset PRs",
            onDismiss = { confirmResetPrs = false },
            onConfirm = {
                confirmResetPrs = false
                historyViewModel.resetPrs()
                appContainer.telemetry.trackSafely { PrsReset }
            },
        )
    }

    if (showRiderWarning) {
        OrConfirmDialog(
            title = "Ride in progress",
            text = "End your current ride before switching riders.",
            confirmText = "Return to ride",
            destructive = false,
            onConfirm = {
                showRiderWarning = false
                returnToRide()
            },
            onDismiss = { showRiderWarning = false },
        )
    }

    // null until the shared rule first answers: the dot stays neutral rather than claiming "connected".
    val sensorsOffline by appContainer.sensorsOffline.collectAsState()
    val sensorProviderPermissionBlocked by appContainer.sensorProviderPermissionBlocked.collectAsState()
    val sensorNeedsUsbPermission by appContainer.sensorNeedsUsbPermission.collectAsState()
    val sensorProviderLabel by appContainer.sensorProviderLabel.collectAsState()
    val bikeBridgeStatus by appContainer.bikeBridgeStatus.collectAsState()
    var showBikeStatusDialog by remember { mutableStateOf(false) }
    var missingBridgeBtPermissions by remember {
        mutableStateOf(OpenRideBikeBridge.missingBridgeBluetoothPermissions(context))
    }
    val bridgeBtPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        missingBridgeBtPermissions = OpenRideBikeBridge.missingBridgeBluetoothPermissions(context)
        if (missingBridgeBtPermissions.isEmpty()) {
            appContainer.retryBikeBridge()
        }
    }
    val heartRateState by appContainer.heartRateManager.connectionState.collectAsState()
    val heartRateBpm by appContainer.heartRateManager.bpm.collectAsState()
    val availableUpdate by appContainer.updateAvailability.collectAsState()
    val updateBannerDismissed by appContainer.updateBannerDismissed.collectAsState()
    val currentTab = TopLevelDestination.fromRoute(currentRoute) ?: TopLevelDestination.Start
    // Re-checked on every resume by the top bar's player, which is on every tab.
    val musicControlsOn by appContainer.nowPlaying.hasAccess.collectAsState()
    val defaultMusicApp by appContainer.nowPlaying.defaultApp.collectAsState()
    val notificationAccess = remember { NotificationAccessReporter(appContainer.telemetry) }
    val overlayPermission = remember { OverlayPermissionReporter(appContainer.telemetry) }
    var overlayPermitted by remember { mutableStateOf(RideOverlayService.permitted(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        // The grant is made in Settings: re-read it, then say how the visit went.
        appContainer.nowPlaying.refresh()
        notificationAccess.onResume(appContainer.nowPlaying.hasAccess.value)
        overlayPermitted = RideOverlayService.permitted(context)
        overlayPermission.onResume(overlayPermitted)
        missingBridgeBtPermissions = OpenRideBikeBridge.missingBridgeBluetoothPermissions(context)
    }

    val rideState by appContainer.rideSessionManager.state.collectAsState()
    if (rideState == RideSessionState.Idle) {
        OverlayAsk(settings = appContainer.rideOverlaySettings, permitted = overlayPermitted, onOpenSettings = {
            runCatching {
                context.startActivity(RideOverlayService.permissionIntent(context))
                overlayPermission.onSettingsOpened()
            }
        })
    }

    if (showBikeStatusDialog) {
        BikeStatusDialog(
            sensorsOffline = sensorsOffline,
            sensorProviderLabel = sensorProviderLabel,
            needsUsbPermission = sensorNeedsUsbPermission,
            providerPermissionBlocked = sensorProviderPermissionBlocked,
            bridgeStatus = bikeBridgeStatus,
            missingBluetoothPermissions = missingBridgeBtPermissions,
            onRequestUsbPermission = appContainer::requestBikeUsbPermission,
            onRequestBluetoothPermissions = {
                val missing = OpenRideBikeBridge.missingBridgeBluetoothPermissions(context)
                if (missing.isNotEmpty()) {
                    bridgeBtPermissionLauncher.launch(missing)
                } else {
                    appContainer.retryBikeBridge()
                }
            },
            onDismiss = { showBikeStatusDialog = false },
        )
    }

    Column(modifier = modifier.fillMaxSize().background(OrColors.Background)) {
        OrTopBar(
            title = currentTab.label,
            // Each tab's own buttons, drawn with the bar in the same frame as the tab.
            actions = {
                when (currentTab) {
                    TopLevelDestination.Classes -> OrAccentButton(
                        text = "Random ride",
                        enabled = classGrid?.isNotEmpty() ?: classRows.any { it.videos.isNotEmpty() },
                        onClick = {
                            classesViewModel.randomVideo()?.let { video -> chooseClass(ClassChoice(video) { classesViewModel.startRideForVideo(video) }) }
                        },
                    )
                    TopLevelDestination.History -> if (history?.rows?.isNotEmpty() == true) {
                        OrSecondaryButton(text = "Export CSV", onClick = {
                            scope.launch {
                                val csv = historyViewModel.historyCsvContent()
                                ExportShare.share(context, "ride_history.csv", csv, "text/csv")
                            }
                        })
                    }
                    else -> {}
                }
            },
            trailing = {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(OrSpacing.lg),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MiniPlayer()
                    val currentBridgeStatus = bikeBridgeStatus
                    if (currentBridgeStatus != null) {
                        BikeStatusChip(
                            sensorsOffline = sensorsOffline,
                            bridgeStatus = currentBridgeStatus,
                            onClick = { showBikeStatusDialog = true },
                        )
                    } else {
                        SensorStatus(
                            offline = sensorsOffline,
                            onClick = { showBikeStatusDialog = true },
                        )
                    }
                    HeartRateStatus(
                        paired = activeProfile?.pairedHrDeviceAddress != null ||
                            heartRateState == ConnectionState.Connected,
                        state = heartRateState,
                        bpm = heartRateBpm,
                    )
                    // The rider's own name switches rider (rider's ask, 2026-10-21): straight to the
                    // picker, which leaves the tabs; picking anyone, them included, comes back.
                    RiderChip(profile = activeProfile, onClick = {
                        when (manager.state.value) {
                            RideSessionState.Active, RideSessionState.Paused -> showRiderWarning = true
                            is RideSessionState.Finished -> returnToRide()
                            RideSessionState.Idle -> {
                                profileViewModel.switchRider()
                                outerNavController.navigate(Destinations.ProfileSelect) {
                                    popUpTo(Destinations.Main) { inclusive = true }
                                }
                            }
                        }
                    })
                }
            },
        )
        AppNotices(
            sensorsOffline = sensorsOffline == true,
            sensorOfflineText = if (sensorProviderPermissionBlocked) SensorProviderPermissionText else SensorOfflineText,
            usbPermissionNeeded = sensorNeedsUsbPermission,
            onRequestUsbPermission = appContainer::requestBikeUsbPermission,
            updateVersionName = availableUpdate?.versionName?.takeUnless { updateBannerDismissed },
            onOpenUpdate = { outerNavController.navigate(Destinations.AppUpdate) },
            onDismissUpdate = { appContainer.dismissUpdateBanner() },
        )
        session?.let {
            ReturnToRideStrip(
                session = it,
                state = sessionState,
                elapsedSec = elapsed,
                autoPaused = autoPaused,
                onReturn = ::returnToRide,
            )
        }
        ReportScreenViews(innerNavController, appContainer.telemetry, appContainer.screenViewGate)
        NavHost(
            navController = innerNavController,
            startDestination = TopLevelDestination.Start.route,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            // No transitions (rider, 2026-10-21): the default cross-fade left the old tab's
            // top-bar actions showing mid-fade and felt inconsistent.
            enterTransition = { EnterTransition.None },
            exitTransition = { ExitTransition.None },
            popEnterTransition = { EnterTransition.None },
            popExitTransition = { ExitTransition.None },
        ) {
            composable(MainTabs.Home) {
                HomeRoute(
                    viewModel = homeViewModel,
                    onRideRequest = requestRide,
                    onRideAgain = { video -> requestRide { classesViewModel.startRideForVideo(video, from = ClassSource.HOME) } },
                    onOpenClass = { video ->
                        chooseClass(ClassChoice(video) { classesViewModel.startRideForVideo(video, from = ClassSource.HOME) })
                    },
                    onBrowseClasses = { length ->
                        classesViewModel.showLength(length)
                        navigateToTab(MainTabs.Classes)
                    },
                    onOpenGames = { openGames(GamesEntry.HOME) },
                    onStartFtpTest = { ftpTestFrom = RideEntry.HOME_QUICK_START },
                )
            }
            composable(MainTabs.Classes) {
                ClassesRoute(
                    viewModel = classesViewModel,
                    onClassChosen = chooseClass,
                    onOpenCreator = { sourceId ->
                        outerNavController.navigate(Destinations.creator(sourceId))
                    },
                )
            }
            composable(MainTabs.Games) {
                // A launcher: the Games hub inside Godot holds the picker, circuits and settings.
                val saving by appContainer.gameVisitManager.saving.collectAsState()
                GamesLauncherScreen(saving = saving, onEnter = { openGames(GamesEntry.TAB) })
            }
            composable(MainTabs.History) {
                HistoryRoute(
                    viewModel = historyViewModel,
                    onRideSelected = { rideId ->
                        outerNavController.navigate(Destinations.rideSummary(rideId))
                    },
                    onRideAgain = { redo ->
                        when (redo) {
                            is Redo.OfClass -> chooseClass(ClassChoice(redo.video) { classesViewModel.startRideForVideo(redo.video, from = ClassSource.HISTORY) })
                            is Redo.OfJustRide -> requestRide { homeViewModel.rideAgain(redo.goal) }
                            Redo.OfFtpTest -> ftpTestFrom = RideEntry.HISTORY_RIDE_AGAIN
                        }
                    },
                    onResetPrs = { confirmResetPrs = true },
                )
            }
            composable(MainTabs.Profile) {
                val webhookState by remember(activeProfile?.uuid) {
                    activeProfile?.uuid?.let(appContainer.webhookSettings::observe) ?: flowOf(WebhookState(null, null))
                }.collectAsState(initial = WebhookState(null, null))
                ProfileTabScreen(
                    viewModel = profileViewModel,
                    activeProfile = activeProfile,
                    rideOverlaySettings = appContainer.rideOverlaySettings,
                    unitsSettings = appContainer.unitsSettings,
                    autoPauseSettings = appContainer.autoPauseSettings,
                    classCaptionsSettings = appContainer.classCaptionsSettings,
                    onOverlaySwitched = { on ->
                        appContainer.telemetry.trackSafely { OverlaySetting(if (on) OnOff.ON else OnOff.OFF) }
                    },
                    onOverlayPermissionOpened = overlayPermission::onSettingsOpened,
                    onAdvancedOpened = { appContainer.telemetry.trackSafely { ScreenView(Screen.ADVANCED_SETTINGS) } },
                    onOverlayPermissionChecked = overlayPermission::onResume,
                    onEditProfile = { outerNavController.navigate(Destinations.ProfileEdit) },
                    onOpenFtpHistory = { outerNavController.navigate(Destinations.ftpHistory()) { launchSingleTop = true } },
                    onRestoreComplete = {
                        // The active profile (and possibly its id entirely) may no longer be
                        // meaningful after a restore, so route back to profile select the same
                        // way "Switch rider" does rather than staying on a now-stale screen.
                        outerNavController.navigate(Destinations.ProfileSelect) {
                            popUpTo(Destinations.Main) { inclusive = true }
                        }
                    },
                    onManageHeartRateStrap = {
                        // Lives in the outer nav graph (see OpenRideNavHost), same reasoning as
                        // "switch rider": pairing is a full-screen flow, not a fifth tab.
                        outerNavController.navigate(Destinations.HrPairing)
                    },
                    onResetPrs = { confirmResetPrs = true }.takeIf { history?.stats?.hasPrs == true },
                    onShowAbout = { outerNavController.navigate(Destinations.About) },
                    onShowTelemetryInfo = { outerNavController.navigate(Destinations.TelemetryInfo) },
                    onManageContentSources = {
                        outerNavController.navigate(Destinations.ContentSources)
                    },
                    webhookState = webhookState,
                    onManageWebhook = { outerNavController.navigate(Destinations.Webhook) },
                    routeHolder = appContainer.routeHolder,
                    musicApp = remember(defaultMusicApp) { defaultMusicApp?.let { MusicApps.find(context, it) } },
                    onMusicAppChosen = {
                        appContainer.nowPlaying.setDefaultApp(it.packageName)
                        appContainer.telemetry.trackSafely { MusicAppChosen(MusicAppMapping.of(it.packageName)) }
                    },
                    musicControlsOn = musicControlsOn,
                    onManageMusicControls = {
                        notificationAccess.onSettingsOpened()
                        openMusicAccessSettings(context, appContainer.nowPlaying.listenerComponent)
                    },
                )
            }
        }
        OrNavBar {
            TopLevelDestination.entries.forEach { destination ->
                OrNavBarItem(
                    label = destination.label,
                    icon = destination.icon,
                    emoji = destination.emoji,
                    selected = currentRoute == destination.route,
                    onClick = { navigateToTab(destination.route) },
                )
            }
        }
    }
}
