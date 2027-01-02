package dev.digitalducktape.openride.ui.profile

import android.content.ActivityNotFoundException
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import dev.digitalducktape.openride.BuildConfig
import dev.digitalducktape.openride.core.content.ClassCaptionsSettings
import dev.digitalducktape.openride.core.data.Profile
import dev.digitalducktape.openride.core.music.MusicApp
import dev.digitalducktape.openride.core.ride.AutoPauseSettings
import dev.digitalducktape.openride.core.route.RouteHolder
import dev.digitalducktape.openride.core.telemetry.Consent
import dev.digitalducktape.openride.core.units.UnitSystem
import dev.digitalducktape.openride.core.units.UnitsSettings
import dev.digitalducktape.openride.core.webhook.WebhookState
import dev.digitalducktape.openride.overlay.RideOverlayService
import dev.digitalducktape.openride.overlay.RideOverlaySettings
import dev.digitalducktape.openride.ui.about.AboutLabels
import dev.digitalducktape.openride.ui.common.ExportShare
import dev.digitalducktape.openride.ui.designsystem.OrColors
import dev.digitalducktape.openride.ui.designsystem.OrShapes
import dev.digitalducktape.openride.ui.designsystem.OrSpacing
import dev.digitalducktape.openride.ui.designsystem.component.OrChip
import dev.digitalducktape.openride.ui.designsystem.component.OrConfirmDialog
import dev.digitalducktape.openride.ui.designsystem.component.OrSecondaryButton
import dev.digitalducktape.openride.ui.designsystem.component.OrSettingsDivider
import dev.digitalducktape.openride.ui.designsystem.component.OrSettingsGroup
import dev.digitalducktape.openride.ui.designsystem.component.OrSettingsRow
import dev.digitalducktape.openride.ui.designsystem.component.OrSwitch
import dev.digitalducktape.openride.ui.music.MusicAccessDialog
import dev.digitalducktape.openride.ui.music.MusicAppPicker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class SettingsPage {
    Main,
    Advanced,
}

/**
 * The Settings tab (named Profile in code; renamed for riders 2026-12-05), in two pages. The main
 * page holds everyday choices: your profile, ride preferences, classes and music, with a row for
 * Android settings, About & support and Advanced ([AdvancedSettingsScreen]). Neither page scrolls
 * (SettingsFitsTest holds them to that) except while a notice above takes some of the room.
 *
 * This owns both pages' actions and state, including Android permission and file flows, so dialogs
 * and picker results don't depend on which page is showing.
 */
@Composable
fun ProfileTabScreen(
    viewModel: ProfileTabViewModel,
    /** The app's always-loaded rider (`AppContainer.activeProfile`), so the first frame has it. */
    activeProfile: Profile?,
    /** The floating metrics overlay's on/off (#100). */
    rideOverlaySettings: RideOverlaySettings,
    /** Miles or kilometres for the whole app (#103). */
    unitsSettings: UnitsSettings,
    /** Whether rides auto-pause when the rider stops pedaling (on by default). */
    autoPauseSettings: AutoPauseSettings,
    /** Whether YouTube classes start with captions hidden (on by default). */
    classCaptionsSettings: ClassCaptionsSettings,
    onEditProfile: () -> Unit,
    onRestoreComplete: () -> Unit,
    /** Asks whether to start the rider's personal records over; null while they have none. */
    onResetPrs: (() -> Unit)?,
    onShowAbout: () -> Unit,
    onShowTelemetryInfo: () -> Unit,
    onManageContentSources: () -> Unit,
    /** The active rider's ride webhook (#105), for its row; opened with [onManageWebhook]. */
    webhookState: WebhookState,
    onManageWebhook: () -> Unit,
    routeHolder: RouteHolder,
    /** The app the music player's button opens, chosen here; null before one is. */
    musicApp: MusicApp?,
    onMusicAppChosen: (MusicApp) -> Unit,
    /** Whether the rider has given OpenRide Notification access, which the mini player needs. */
    musicControlsOn: Boolean,
    onManageMusicControls: () -> Unit,
    modifier: Modifier = Modifier,
    /** Live heart-rate bpm from Grupetto over DirCon, or null when no HR source is active. */
    heartRateBpm: Int? = null,
    /** Launches Grupetto so the rider can manage bike sensors and heart-rate straps; null if not installed. */
    onOpenGrupetto: (() -> Unit)? = null,
    /** The rider turned the floating metrics on or off (for usage metrics). */
    onOverlaySwitched: (on: Boolean) -> Unit = {},
    /** The rider left for Android's "display over other apps" page. */
    onOverlayPermissionOpened: () -> Unit = {},
    /** Back in front: whether the overlay is permitted now. */
    onOverlayPermissionChecked: (granted: Boolean) -> Unit = {},
    /** Opens the FTP & zones / history / test screen. */
    onOpenFtpHistory: () -> Unit = {},
    /** The Advanced page opened. It isn't a nav destination, so it reports itself (usage metrics). */
    onAdvancedOpened: () -> Unit = {},
) {
    val activeRoute by routeHolder.activeRoute.collectAsState()
    val consent by viewModel.consent.collectAsState()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    var pendingRestoreContent by remember { mutableStateOf<String?>(null) }
    var restoreError by remember { mutableStateOf<String?>(null) }

    var routeError by remember { mutableStateOf<String?>(null) }

    // Peloton history import (#83): the last import's outcome, or why the file was refused.
    var importResult by remember { mutableStateOf<String?>(null) }
    var importFailed by remember { mutableStateOf(false) }
    var pickingMusicApp by remember { mutableStateOf(false) }
    var explainingMusicAccess by remember { mutableStateOf(false) }

    // The home-screen alias (#47, #63). Re-read on resume: the default is picked in a system
    // dialog or the Home settings page, outside this screen.
    var isHome by remember { mutableStateOf(HomeScreenLauncher.isHome(context)) }
    var homeError by remember { mutableStateOf<String?>(null) }
    var confirmHomeOff by remember { mutableStateOf(false) }
    // Floating metrics (#100): Android's permission is granted on its own settings page, so re-read on resume too.
    val overlayPrefs by rideOverlaySettings.prefs.collectAsState()
    var overlayPermitted by remember { mutableStateOf(RideOverlayService.permitted(context)) }
    LifecycleResumeEffect(Unit) {
        isHome = HomeScreenLauncher.isHome(context)
        overlayPermitted = RideOverlayService.permitted(context)
        onOverlayPermissionChecked(overlayPermitted)
        onPauseOrDispose {}
    }
    val chooseDefaultHome = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        isHome = HomeScreenLauncher.settleAfterChoosing(context)
    }

    // GPX route import (PRD #21/T21). GetContent rather than a typed picker because GPX has no
    // reliably-registered MIME type across file providers — "*/*" keeps every provider listing it.
    val pickRouteFile = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val loaded = runCatching {
            context.contentResolver.openInputStream(uri)?.use { routeHolder.load(it) }
        }.getOrNull()
        routeError = if (loaded == null) "Couldn't read that file as a GPX route" else null
    }

    // "*/*" for the same reason as the route: providers disagree on CSV's MIME type.
    val pickHistoryFile = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val text = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } }.getOrNull()
            }
            val summary = text?.let { viewModel.importWorkoutHistory(it).getOrNull() }
            importFailed = summary == null
            importResult = summary?.let(ProfileTabLabels::importSummary) ?: ProfileTabLabels.IMPORT_FAILED
        }
    }

    val pickBackupFile = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val text = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
        if (text != null) pendingRestoreContent = text
    }

    val units by unitsSettings.system.collectAsState()
    val autoPause by autoPauseSettings.enabled.collectAsState()
    val captionsHidden by classCaptionsSettings.hidden.collectAsState()
    var showOverlayInfo by remember { mutableStateOf(false) }
    var page by rememberSaveable { mutableStateOf(SettingsPage.Main) }
    val mainScroll = rememberScrollState()
    val advancedScroll = rememberScrollState()

    BackHandler(enabled = page == SettingsPage.Advanced) { page = SettingsPage.Main }

    if (showOverlayInfo) OverlayInfoDialog(onDismiss = { showOverlayInfo = false })

    if (confirmHomeOff) {
        OrConfirmDialog(
            title = "Stop using OpenRide as home?",
            text = "The bike will start into another home app instead. You can turn this back on here.",
            confirmText = "Turn off",
            onDismiss = { confirmHomeOff = false },
            onConfirm = {
                confirmHomeOff = false
                HomeScreenLauncher.setEnabled(context, false)
                isHome = HomeScreenLauncher.isHome(context)
            },
        )
    }

    if (explainingMusicAccess) {
        MusicAccessDialog(
            onContinue = {
                explainingMusicAccess = false
                onManageMusicControls()
            },
            onDismiss = { explainingMusicAccess = false },
        )
    }

    if (pickingMusicApp) {
        MusicAppPicker(
            selected = musicApp?.packageName,
            onDismiss = { pickingMusicApp = false },
            onPick = {
                pickingMusicApp = false
                onMusicAppChosen(it)
            },
        )
    }

    // Destructive confirmation (tap-to-confirm, matching the End Ride pattern elsewhere in the
    // app) — restoring wipes every profile and ride currently on the device.
    pendingRestoreContent?.let { content ->
        OrConfirmDialog(
            title = "Restore backup?",
            text = "This replaces ALL profiles and ride history on this device with the backup file's contents. This can't be undone.",
            confirmText = "Restore",
            destructive = true,
            onDismiss = { pendingRestoreContent = null },
            onConfirm = {
                pendingRestoreContent = null
                scope.launch {
                    viewModel.restoreFromContent(content).fold(
                        onSuccess = {
                            restoreError = null
                            onRestoreComplete()
                        },
                        onFailure = { error ->
                            restoreError = "Restore failed: ${error.message ?: "invalid backup file"}"
                        },
                    )
                }
            },
        )
    }

    when (page) {
        SettingsPage.Main -> EverydaySettings(
            activeProfile = activeProfile,
            units = units,
            autoPause = autoPause,
            captionsHidden = captionsHidden,
            musicApp = musicApp,
            musicControlsOn = musicControlsOn,
            routeDistanceMeters = activeRoute?.totalDistanceMeters,
            onEditProfile = onEditProfile,
            onOpenFtpHistory = onOpenFtpHistory,
            heartRateBpm = heartRateBpm,
            onOpenGrupetto = onOpenGrupetto,
            onResetPrs = onResetPrs,
            onUnitsChanged = unitsSettings::set,
            onAutoPauseChanged = autoPauseSettings::set,
            onManageContentSources = onManageContentSources,
            onCaptionsChanged = classCaptionsSettings::set,
            onPickMusicApp = { pickingMusicApp = true },
            // Android's own switch. Turning it on says what to do there first.
            onMusicControlsChanged = { on -> if (on) explainingMusicAccess = true else onManageMusicControls() },
            onAndroidSettings = { launchSettings(context, Settings.ACTION_SETTINGS) },
            onShowAbout = onShowAbout,
            onAdvanced = {
                page = SettingsPage.Advanced
                onAdvancedOpened()
            },
            modifier = modifier.fillMaxSize().verticalScroll(mainScroll),
        )
        SettingsPage.Advanced -> AdvancedSettingsScreen(
            activeRoute = activeRoute,
            units = units,
            routeError = routeError,
            overlayOn = overlayPermitted && overlayPrefs.enabled,
            importResult = importResult,
            importFailed = importFailed,
            webhookState = webhookState,
            restoreError = restoreError,
            isHome = isHome,
            homeError = homeError,
            sharing = consent == Consent.Granted,
            onBack = { page = SettingsPage.Main },
            onLoadRoute = { pickRouteFile.launch("*/*") },
            onClearRoute = {
                routeHolder.clear()
                routeError = null
            },
            onOverlayInfo = { showOverlayInfo = true },
            onOverlayChanged = { on ->
                rideOverlaySettings.update { it.copy(enabled = on) }
                onOverlaySwitched(on)
                if (on && !overlayPermitted) {
                    runCatching {
                        context.startActivity(RideOverlayService.permissionIntent(context))
                        onOverlayPermissionOpened()
                    }
                }
            },
            onImportHistory = { pickHistoryFile.launch("*/*") },
            onManageWebhook = onManageWebhook,
            onBackUp = {
                scope.launch {
                    val backup = viewModel.createBackupContent()
                    ExportShare.share(context, "openride_backup.json", backup, "application/json")
                }
            },
            onRestore = {
                // The Bike+ ships with no file browser; unhandled, that closes the app and loses a live ride.
                try {
                    pickBackupFile.launch("application/json")
                } catch (_: ActivityNotFoundException) {
                    restoreError = ProfileTabLabels.NO_FILE_BROWSER
                }
            },
            onHomeChanged = { on ->
                if (!on) {
                    if (HomeScreenLauncher.hasOtherHome(context)) confirmHomeOff = true
                    else homeError = "No other home app to fall back to"
                } else {
                    homeError = null
                    HomeScreenLauncher.setEnabled(context, true)
                    isHome = HomeScreenLauncher.isHome(context)
                    if (!isHome) chooseDefaultHome.launch(HomeScreenLauncher.chooseDefaultIntent(context))
                }
            },
            onShowTelemetryInfo = onShowTelemetryInfo,
            onSharingChanged = viewModel::setSharing,
            modifier = modifier.fillMaxSize().verticalScroll(advancedScroll),
        )
    }
}

@Composable
private fun EverydaySettings(
    activeProfile: Profile?,
    units: UnitSystem,
    autoPause: Boolean,
    captionsHidden: Boolean,
    musicApp: MusicApp?,
    musicControlsOn: Boolean,
    routeDistanceMeters: Double?,
    onEditProfile: () -> Unit,
    onOpenFtpHistory: () -> Unit,
    heartRateBpm: Int?,
    onOpenGrupetto: (() -> Unit)?,
    onResetPrs: (() -> Unit)?,
    onUnitsChanged: (UnitSystem) -> Unit,
    onAutoPauseChanged: (Boolean) -> Unit,
    onManageContentSources: () -> Unit,
    onCaptionsChanged: (Boolean) -> Unit,
    onPickMusicApp: () -> Unit,
    onMusicControlsChanged: (Boolean) -> Unit,
    onAndroidSettings: () -> Unit,
    onShowAbout: () -> Unit,
    onAdvanced: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(
            start = OrSpacing.ScreenGutter,
            end = OrSpacing.ScreenGutter,
            top = OrSpacing.sm,
            bottom = OrSpacing.md,
        ),
        verticalArrangement = Arrangement.spacedBy(OrSpacing.md),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(OrSpacing.lg)) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(OrSpacing.md),
            ) {
                OrSettingsGroup(title = "Your profile") {
                    OrSettingsRow(
                        title = "Edit profile",
                        value = activeProfile?.let { ProfileTabLabels.riderDetails(it, units) }
                            ?: "Name, weight, FTP, max HR, avatar",
                        onClick = onEditProfile,
                        trailing = {
                            OrSecondaryButton(
                                text = activeProfile?.ftp?.takeIf { it > 0 }?.let { "FTP · $it W" } ?: "FTP & test",
                                onClick = onOpenFtpHistory,
                            )
                        },
                    )
                    OrSettingsDivider()
                    OrSettingsRow(
                        title = "Sensors & heart rate",
                        value = ProfileTabLabels.sensorsAndHeartRate(heartRateBpm, grupettoInstalled = onOpenGrupetto != null),
                        valueColor = if (heartRateBpm != null) OrColors.Success else OrColors.OnSurfaceMuted,
                        onClick = onOpenGrupetto,
                    )
                    OrSettingsDivider()
                    OrSettingsRow(title = "Reset PRs", value = ProfileTabLabels.resetPrs(onResetPrs != null), onClick = onResetPrs)
                }
                OrSettingsGroup(title = "Ride preferences") {
                    OrSettingsRow(title = "Units", value = ProfileTabLabels.units(units)) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(OrSpacing.xs),
                            modifier = Modifier.selectableGroup(),
                        ) {
                            OrChip(
                                text = "Imperial",
                                selected = units == UnitSystem.Imperial,
                                onClick = { onUnitsChanged(UnitSystem.Imperial) },
                            )
                            OrChip(
                                text = "Metric",
                                selected = units == UnitSystem.Metric,
                                onClick = { onUnitsChanged(UnitSystem.Metric) },
                            )
                        }
                    }
                    OrSettingsDivider()
                    OrSettingsRow(title = "Auto-pause", value = ProfileTabLabels.autoPause(autoPause)) {
                        OrSwitch(
                            checked = autoPause,
                            onCheckedChange = onAutoPauseChanged,
                            contentDescription = "Auto-pause when you stop pedaling",
                        )
                    }
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(OrSpacing.md),
            ) {
                OrSettingsGroup(title = "Classes") {
                    OrSettingsRow(
                        title = "Content sources",
                        value = "Creators and playlists",
                        onClick = onManageContentSources,
                    )
                    OrSettingsDivider()
                    OrSettingsRow(title = "Hide captions at start") {
                        OrSwitch(
                            checked = captionsHidden,
                            onCheckedChange = onCaptionsChanged,
                            contentDescription = "Start classes with captions hidden",
                        )
                    }
                }
                OrSettingsGroup(title = "Music") {
                    OrSettingsRow(
                        title = "Music app",
                        value = ProfileTabLabels.musicApp(musicApp?.label),
                        onClick = onPickMusicApp,
                    )
                    OrSettingsDivider()
                    OrSettingsRow(title = "Show music controls", value = "See and skip songs while you ride") {
                        OrSwitch(
                            checked = musicControlsOn,
                            onCheckedChange = onMusicControlsChanged,
                            contentDescription = "Show music controls",
                        )
                    }
                }
            }
        }

        SettingsUtilityRow(
            routeDistanceMeters = routeDistanceMeters,
            units = units,
            onAndroidSettings = onAndroidSettings,
            onShowAbout = onShowAbout,
            onAdvanced = onAdvanced,
        )
    }
}

@Composable
private fun SettingsUtilityRow(
    routeDistanceMeters: Double?,
    units: UnitSystem,
    onAndroidSettings: () -> Unit,
    onShowAbout: () -> Unit,
    onAdvanced: () -> Unit,
) {
    Row(
        modifier = Modifier.height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(OrSpacing.lg),
    ) {
        OrSettingsRow(
            title = "Android settings",
            value = "Wi-Fi, Bluetooth, volume, display",
            modifier = Modifier.weight(1f).fillMaxHeight().clip(OrShapes.Medium).background(OrColors.Surface),
            onClick = onAndroidSettings,
        )
        OrSettingsRow(
            title = "About & support",
            value = AboutLabels.version(BuildConfig.VERSION_NAME),
            modifier = Modifier.weight(1f).fillMaxHeight().clip(OrShapes.Medium).background(OrColors.Surface),
            onClick = onShowAbout,
        )
        OrSettingsRow(
            title = "Advanced",
            value = ProfileTabLabels.advancedSummary(routeDistanceMeters, units),
            modifier = Modifier.weight(1f).fillMaxHeight().clip(OrShapes.Medium).background(OrColors.Surface),
            onClick = onAdvanced,
        )
    }
}
