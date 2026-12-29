package dev.digitalducktape.openride.ui.navigation

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import dev.digitalducktape.openride.AppContainer
import dev.digitalducktape.openride.BuildConfig
import dev.digitalducktape.openride.core.ride.FtpTestWorkout
import dev.digitalducktape.openride.core.ride.GuidedTonePlayer
import dev.digitalducktape.openride.core.ride.RideSessionState
import dev.digitalducktape.openride.core.telemetry.RideEntry
import dev.digitalducktape.openride.games.session.VisitDestination
import dev.digitalducktape.openride.viewModelFactory
import dev.digitalducktape.openride.ui.classes.ClassChoice
import dev.digitalducktape.openride.ui.classes.ClassPage
import dev.digitalducktape.openride.ui.classes.ClassTakes
import dev.digitalducktape.openride.ui.creator.CreatorRoute
import dev.digitalducktape.openride.ui.creator.CreatorViewModel
import dev.digitalducktape.openride.ui.sources.ContentSourcesRoute
import dev.digitalducktape.openride.ui.webhook.WebhookRoute
import dev.digitalducktape.openride.ui.webhook.WebhookViewModel
import dev.digitalducktape.openride.ui.sources.ContentSourcesViewModel
import dev.digitalducktape.openride.ui.about.AboutRoute
import dev.digitalducktape.openride.ui.update.UpdateRoute
import dev.digitalducktape.openride.ui.update.UpdateViewModel
import dev.digitalducktape.openride.ui.main.MainScaffold
import dev.digitalducktape.openride.ui.profile.FtpHistoryRoute
import dev.digitalducktape.openride.ui.profile.FtpHistoryViewModel
import dev.digitalducktape.openride.ui.profile.ProfileEditorRoute
import dev.digitalducktape.openride.ui.profile.ProfileEditorViewModel
import dev.digitalducktape.openride.ui.profile.ProfileSelectRoute
import dev.digitalducktape.openride.ui.profile.ProfileSelectViewModel
import dev.digitalducktape.openride.ui.telemetry.TelemetryInfoScreen
import dev.digitalducktape.openride.ui.profile.HrPairingRoute
import dev.digitalducktape.openride.ui.profile.HrPairingViewModel
import dev.digitalducktape.openride.ui.ride.FtpTestStartDialog
import dev.digitalducktape.openride.ui.ride.InRideScreen
import dev.digitalducktape.openride.ui.ride.InRideViewModel
import dev.digitalducktape.openride.ui.ride.VideoRideScreen
import dev.digitalducktape.openride.ui.ride.RideSummaryRoute
import dev.digitalducktape.openride.ui.ride.RideSummaryViewModel
import kotlinx.coroutines.flow.map

/**
 * Where the app opens: on "Who's riding?", or straight on the tabs when a ride is still recording
 * or paused. Android can close the screen and keep the ride; asking who's riding then would let
 * someone else's targets and heart-rate strap onto a ride that saves to the first rider.
 */
internal fun startDestinationFor(ride: RideSessionState, activeProfileId: Long?): String {
    val riding = ride == RideSessionState.Active || ride == RideSessionState.Paused
    return if (riding && activeProfileId != null) Destinations.Main else Destinations.ProfileSelect
}

/**
 * The app's single outer [androidx.navigation.NavHost] (T11). Start destination is profile
 * select (PRD P0-8: fresh launch always lands there), unless a ride is still going
 * ([startDestinationFor]). [Destinations.Main] hosts its own
 * nested tab graph (see [MainScaffold]) so starting/ending a ride and switching riders can
 * push/pop that whole tabbed section as one unit.
 */
@Composable
fun OpenRideNavHost(appContainer: AppContainer) {
    val navController = rememberNavController()
    ReportScreenViews(navController, appContainer.telemetry, appContainer.screenViewGate)

    // After a games visit (consume once): its ride summary, or the profile editor for the FTP nudge.
    val visitDestination by appContainer.visitNavigator.pending.collectAsState()
    LaunchedEffect(visitDestination) {
        val destination = visitDestination ?: return@LaunchedEffect
        when (destination) {
            is VisitDestination.RideSummary -> navController.navigate(Destinations.rideSummary(destination.rideId))
            VisitDestination.EditProfile -> navController.navigate(Destinations.ProfileEdit)
        }
        appContainer.visitNavigator.consume(destination)
    }

    // Asked once per screen: the graph's start mustn't move while the rider is using it.
    val startDestination = rememberSaveable {
        startDestinationFor(appContainer.rideSessionManager.state.value, appContainer.activeProfileHolder.activeProfileId.value)
    }

    // The class whose page is open. In memory only: a restarted app goes back from the page instead.
    var chosenClass by remember { mutableStateOf<ClassChoice?>(null) }
    val openClassPage = { choice: ClassChoice ->
        chosenClass = choice
        navController.navigate(Destinations.ClassPage) { launchSingleTop = true }
    }

    NavHost(
        navController = navController,
        startDestination = startDestination,
        // No transitions anywhere, as in the tabs (MainScaffold).
        enterTransition = { EnterTransition.None },
        exitTransition = { ExitTransition.None },
        popEnterTransition = { EnterTransition.None },
        popExitTransition = { ExitTransition.None },
    ) {
        composable(Destinations.ProfileSelect) {
            val viewModel: ProfileSelectViewModel = viewModel(
                factory = viewModelFactory {
                    ProfileSelectViewModel(
                        appContainer.profileRepository,
                        appContainer.activeProfileHolder,
                        appContainer.telemetry,
                        appContainer.telemetryConsent,
                    )
                },
            )
            ProfileSelectRoute(
                viewModel = viewModel,
                onProfileSelected = {
                    navController.navigate(Destinations.Main) {
                        popUpTo(Destinations.ProfileSelect) { inclusive = true }
                    }
                },
                onAddRider = { navController.navigate(Destinations.ProfileCreate) },
                onShowTelemetryInfo = { navController.navigate(Destinations.TelemetryInfo) },
            )
        }

        composable(Destinations.TelemetryInfo) {
            TelemetryInfoScreen(onDone = { navController.popBackStack() })
        }

        composable(Destinations.ProfileCreate) {
            val viewModel: ProfileEditorViewModel = viewModel(
                factory = viewModelFactory {
                    ProfileEditorViewModel(
                        appContainer.profileRepository,
                        appContainer.activeProfileHolder,
                        telemetry = appContainer.telemetry,
                        units = appContainer.unitsSettings.system.value,
                        ftpHistoryRepository = appContainer.ftpHistoryRepository,
                    )
                },
            )
            ProfileEditorRoute(
                viewModel = viewModel,
                avatarPhotoStore = appContainer.avatarPhotoStore,
                title = "Add rider",
                onSaved = {
                    navController.navigate(Destinations.Main) {
                        popUpTo(Destinations.ProfileSelect) { inclusive = true }
                    }
                },
                onCancel = { navController.popBackStack() },
            )
        }

        composable(Destinations.ProfileEdit) {
            val viewModel: ProfileEditorViewModel = viewModel(
                factory = viewModelFactory {
                    ProfileEditorViewModel(
                        appContainer.profileRepository,
                        appContainer.activeProfileHolder,
                        editActiveProfile = true,
                        telemetry = appContainer.telemetry,
                        units = appContainer.unitsSettings.system.value,
                        ftpHistoryRepository = appContainer.ftpHistoryRepository,
                    )
                },
            )
            ProfileEditorRoute(
                viewModel = viewModel,
                avatarPhotoStore = appContainer.avatarPhotoStore,
                title = "Edit profile",
                onSaved = { navController.popBackStack() },
                onCancel = { navController.popBackStack() },
            )
        }

        composable(
            route = Destinations.FtpHistory,
            arguments = listOf(
                navArgument(Destinations.AutoOpenTestArg) {
                    type = NavType.BoolType
                    defaultValue = false
                },
            ),
        ) { backStackEntry ->
            val viewModel: FtpHistoryViewModel = viewModel(
                factory = viewModelFactory {
                    FtpHistoryViewModel(
                        appContainer.activeProfileHolder,
                        appContainer.profileRepository,
                        appContainer.ftpHistoryRepository,
                        telemetry = appContainer.telemetry,
                    )
                },
            )
            val rider = appContainer.activeProfile.collectAsState().value
            val audioPrefs by appContainer.intervalSettings.audioPrefs.collectAsState()
            val requestRide = rememberRideEntryHandler(appContainer.rideSessionManager, navController, appContainer.telemetry)
            val autoOpen = backStackEntry.arguments?.getBoolean(Destinations.AutoOpenTestArg) == true
            var showStartDialog by rememberSaveable { mutableStateOf(autoOpen) }

            FtpHistoryRoute(
                viewModel = viewModel,
                onStartFtpTest = { showStartDialog = true },
                onDone = { navController.popBackStack() },
            )

            if (showStartDialog) {
                FtpTestStartDialog(
                    currentFtp = rider?.ftp,
                    audioPrefs = audioPrefs,
                    onSetMuted = appContainer.intervalSettings::setMuted,
                    onPreviewSound = GuidedTonePlayer::playPreview,
                    onDismiss = { showStartDialog = false },
                    onStart = {
                        showStartDialog = false
                        val riderId = rider?.id ?: return@FtpTestStartDialog
                        val test = FtpTestWorkout(targetFtpWatts = rider.ftp)
                        requestRide {
                            appContainer.rideSessionManager.requestFtpTest(
                                profileId = riderId,
                                test = test,
                                entry = RideEntry.FTP_PAGE,
                                route = appContainer.routeHolder.activeRoute.value != null,
                            )
                        }
                    },
                )
            }
        }

        composable(Destinations.Main) {
            MainScaffold(appContainer = appContainer, outerNavController = navController, onOpenClassPage = openClassPage)
        }

        composable(Destinations.HrPairing) {
            val viewModel: HrPairingViewModel = viewModel(
                factory = viewModelFactory {
                    HrPairingViewModel(
                        appContainer.bleScanner,
                        appContainer.profileRepository,
                        appContainer.activeProfileHolder,
                        appContainer.heartRateManager,
                        appContainer.telemetry,
                    )
                },
            )
            HrPairingRoute(
                viewModel = viewModel,
                onDone = { navController.popBackStack() },
            )
        }

        composable(Destinations.AppUpdate) {
            val viewModel: UpdateViewModel = viewModel(
                factory = viewModelFactory {
                    UpdateViewModel(
                        appContainer.updateRepository,
                        currentVersionCode = BuildConfig.VERSION_CODE,
                        currentVersionName = BuildConfig.VERSION_NAME,
                        assetInfix = BuildConfig.UPDATE_APK_ASSET_INFIX,
                        telemetry = appContainer.telemetry,
                    )
                },
            )
            UpdateRoute(
                viewModel = viewModel,
                onDone = { navController.popBackStack() },
            )
        }

        composable(Destinations.About) {
            AboutRoute(
                versionName = BuildConfig.VERSION_NAME,
                onDone = { navController.popBackStack() },
                onCheckForUpdates = { navController.navigate(Destinations.AppUpdate) },
            )
        }

        composable(Destinations.Webhook) {
            // Per rider: the rider whose Settings opened it. None (a restore just ran) goes back.
            val rider = appContainer.activeProfile.collectAsState().value
            if (rider == null) {
                LaunchedEffect(Unit) { navController.popBackStack() }
                return@composable
            }
            val viewModel: WebhookViewModel = viewModel(
                key = "webhook-${rider.uuid}",
                factory = viewModelFactory {
                    WebhookViewModel(rider.uuid, appContainer.webhookSettings, appContainer.rideWebhook, appContainer.telemetry)
                },
            )
            WebhookRoute(viewModel = viewModel, onDone = { navController.popBackStack() })
        }

        composable(Destinations.ContentSources) {
            val viewModel: ContentSourcesViewModel = viewModel(
                factory = viewModelFactory {
                    ContentSourcesViewModel(
                        appContainer.contentSourceRepository,
                        appContainer.channelHandleResolver,
                        appContainer.telemetry,
                    )
                },
            )
            ContentSourcesRoute(
                viewModel = viewModel,
                onBack = { navController.popBackStack() },
            )
        }

        composable(Destinations.InRide) {
            val viewModel: InRideViewModel = viewModel(
                factory = viewModelFactory {
                    InRideViewModel(
                        appContainer.rideSessionManager,
                        appContainer.bikeDataSource,
                        appContainer.profileRepository,
                        appContainer.activeProfileHolder,
                        appContainer.heartRateManager,
                        appContainer.routeHolder,
                        sensorsOffline = appContainer.sensorsOffline,
                        units = appContainer.unitsSettings.system,
                    )
                },
            )
            InRideScreen(
                viewModel = viewModel,
                raceHidden = appContainer.raceSettings.hidden.collectAsState().value,
                onRaceHiddenChange = appContainer.raceSettings::set,
                onMinimize = { navController.popBackStack(Destinations.Main, inclusive = false) },
                onRideEnded = { rideId ->
                    navController.navigate(Destinations.rideSummary(rideId)) {
                        popUpTo(Destinations.Main) { inclusive = false }
                        launchSingleTop = true
                    }
                },
            )
        }

        composable(
            route = Destinations.VideoRide,
            arguments = listOf(navArgument(Destinations.VideoIdArg) { type = NavType.StringType }),
        ) { backStackEntry ->
            val videoId = backStackEntry.arguments?.getString(Destinations.VideoIdArg).orEmpty()
            val viewModel: InRideViewModel = viewModel(
                factory = viewModelFactory {
                    InRideViewModel(
                        appContainer.rideSessionManager,
                        appContainer.bikeDataSource,
                        appContainer.profileRepository,
                        appContainer.activeProfileHolder,
                        appContainer.heartRateManager,
                        appContainer.routeHolder,
                        sensorsOffline = appContainer.sensorsOffline,
                        units = appContainer.unitsSettings.system,
                    )
                },
            )
            VideoRideScreen(
                viewModel = viewModel,
                videoId = videoId,
                classTelemetry = appContainer.classRideTelemetry,
                hideCaptions = appContainer.classCaptionsSettings.hidden.collectAsState().value,
                raceHidden = appContainer.raceSettings.hidden.collectAsState().value,
                onRaceHiddenChange = appContainer.raceSettings::set,
                onMinimize = { navController.popBackStack(Destinations.Main, inclusive = false) },
                onRideEnded = { rideId ->
                    navController.navigate(Destinations.rideSummary(rideId)) {
                        popUpTo(Destinations.Main) { inclusive = false }
                        launchSingleTop = true
                    }
                },
            )
        }

        composable(
            route = Destinations.Creator,
            arguments = listOf(navArgument(Destinations.SourceIdArg) { type = NavType.LongType }),
        ) { backStackEntry ->
            val sourceId = backStackEntry.arguments?.getLong(Destinations.SourceIdArg) ?: 0L
            val viewModel: CreatorViewModel = viewModel(
                key = "creator_$sourceId",
                factory = viewModelFactory {
                    CreatorViewModel(
                        appContainer.contentRepository,
                        appContainer.rideSessionManager,
                        appContainer.activeProfileHolder,
                        appContainer.rideRepository,
                        sourceId,
                        routeLoaded = { appContainer.routeHolder.activeRoute.value != null },
                        classTelemetry = appContainer.classRideTelemetry,
                    )
                },
            )
            val requestRide = rememberRideEntryHandler(appContainer.rideSessionManager, navController, appContainer.telemetry)
            CreatorRoute(
                viewModel = viewModel,
                onClassChosen = { appContainer.rideSessionManager.chooseClass(it, openClassPage, requestRide) },
                onBack = { navController.popBackStack() },
            )
        }

        composable(Destinations.ClassPage) {
            val choice = chosenClass
            val riderId = appContainer.activeProfileHolder.activeProfileId.collectAsState().value
            if (choice == null || riderId == null) {
                LaunchedEffect(Unit) { navController.popBackStack() }
                return@composable
            }
            val takes by remember(choice, riderId) {
                appContainer.rideRepository.observeHistory(riderId).map { ClassTakes.of(it, choice.video.id) }
            }.collectAsState(initial = null)
            val requestRide = rememberRideEntryHandler(appContainer.rideSessionManager, navController, appContainer.telemetry)
            ClassPage(
                video = choice.video,
                takes = takes,
                onStart = { requestRide(choice.start) },
                onBack = { navController.popBackStack() },
            )
        }

        composable(
            route = Destinations.RideSummary,
            arguments = listOf(navArgument(Destinations.RideIdArg) { type = NavType.LongType }),
        ) { backStackEntry ->
            val rideId = backStackEntry.arguments?.getLong(Destinations.RideIdArg) ?: 0L
            val viewModel: RideSummaryViewModel = viewModel(
                key = "ride_summary_$rideId",
                factory = viewModelFactory {
                    RideSummaryViewModel(
                        appContainer.rideRepository,
                        appContainer.profileRepository,
                        appContainer.rideSessionManager,
                        rideId,
                        appContainer.telemetry,
                        appContainer.ftpHistoryRepository,
                    )
                },
            )
            val units by appContainer.unitsSettings.system.collectAsState()
            val activeRiderId = appContainer.activeProfileHolder.activeProfileId.collectAsState().value
            val summaryRide = viewModel.ride.collectAsState().value
            RideSummaryRoute(
                viewModel = viewModel,
                onDismiss = { navController.popBackStack() },
                units = units,
                onConfirmWithFtpTest = if (summaryRide != null && summaryRide.profileId == activeRiderId) {
                    {
                        val finishedId = (appContainer.rideSessionManager.state.value as? RideSessionState.Finished)?.ride?.id
                        if (finishedId == rideId) {
                            appContainer.rideSessionManager.reset()
                        }
                        navController.navigate(Destinations.ftpHistory(autoOpenTest = true)) {
                            popUpTo(Destinations.Main) { inclusive = false }
                            launchSingleTop = true
                        }
                    }
                } else {
                    null
                },
            )
        }
    }
}
