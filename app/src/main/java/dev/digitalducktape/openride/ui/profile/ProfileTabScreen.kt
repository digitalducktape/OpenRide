package dev.digitalducktape.openride.ui.profile

import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import dev.digitalducktape.openride.overlay.RideOverlayService
import dev.digitalducktape.openride.overlay.RideOverlaySettings
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import dev.digitalducktape.openride.ui.designsystem.OrIcons
import dev.digitalducktape.openride.ui.designsystem.OrSize
import dev.digitalducktape.openride.ui.designsystem.component.OrChip
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import dev.digitalducktape.openride.core.backup.MediaStoreAutoBackupStore
import dev.digitalducktape.openride.core.music.MusicApp
import dev.digitalducktape.openride.core.route.RouteHolder
import dev.digitalducktape.openride.ui.common.ExportShare
import dev.digitalducktape.openride.core.data.Profile
import dev.digitalducktape.openride.ui.common.ProfileAvatar
import dev.digitalducktape.openride.ui.designsystem.OrColors
import dev.digitalducktape.openride.ui.designsystem.OrSpacing
import dev.digitalducktape.openride.ui.designsystem.OrType
import dev.digitalducktape.openride.BuildConfig
import dev.digitalducktape.openride.ui.about.AboutLabels
import dev.digitalducktape.openride.ui.designsystem.component.OrConfirmDialog
import dev.digitalducktape.openride.ui.designsystem.component.OrSecondaryButton
import dev.digitalducktape.openride.ui.designsystem.component.OrSettingsDivider
import dev.digitalducktape.openride.ui.designsystem.component.OrSettingsGroup
import dev.digitalducktape.openride.ui.designsystem.component.OrSettingsRow
import dev.digitalducktape.openride.ui.designsystem.component.OrSwitch
import dev.digitalducktape.openride.core.telemetry.Consent
import dev.digitalducktape.openride.core.units.UnitSystem
import dev.digitalducktape.openride.core.units.UnitsSettings
import dev.digitalducktape.openride.core.ride.AutoPauseSettings
import dev.digitalducktape.openride.core.content.ClassCaptionsSettings
import dev.digitalducktape.openride.ui.telemetry.TelemetryLabels
import dev.digitalducktape.openride.ui.webhook.WebhookLabels
import dev.digitalducktape.openride.core.webhook.WebhookState
import dev.digitalducktape.openride.ui.music.MusicAccessDialog
import dev.digitalducktape.openride.ui.music.MusicAppPicker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The Settings tab (named Profile in code; renamed for riders 2026-12-05): one page, no scrolling,
 * in six groups. Rider (profile, units, heart-rate strap), Classes, Music (the app and its
 * controls), Permissions (home screen #47, usage metrics #85, the overlay #100),
 * Data (GPX route, backup and restore, Peloton history import #83, ride webhook #105) and Other (About & support,
 * Android's own settings). Every row is at least 56 dp tall.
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
    /** Whether YouTube classes start with captions hidden (off by default). */
    classCaptionsSettings: ClassCaptionsSettings,
    onEditProfile: () -> Unit,
    onRestoreComplete: () -> Unit,
    onManageHeartRateStrap: () -> Unit,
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
    /** The rider turned the floating metrics on or off (for usage metrics). */
    onOverlaySwitched: (on: Boolean) -> Unit = {},
    /** The rider left for Android's "display over other apps" page. */
    onOverlayPermissionOpened: () -> Unit = {},
    /** Back in front: whether the overlay is permitted now. */
    onOverlayPermissionChecked: (granted: Boolean) -> Unit = {},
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

    // One page, laid out to fit without scrolling (the rider's ask, 2026-10-21; SettingsFitsTest
    // holds it to that). It scrolls only while a notice above takes some of the room. Redone 2026-12-05 in plainer
    // words: every on/off is a switch, everything Android must allow sits under Permissions, and
    // no setting takes two rows.
    val units by unitsSettings.system.collectAsState()
    val autoPause by autoPauseSettings.enabled.collectAsState()
    val captionsHidden by classCaptionsSettings.hidden.collectAsState()
    var showOverlayInfo by remember { mutableStateOf(false) }
    val sharing = consent == Consent.Granted
    val pairedStrap = activeProfile?.pairedHrDeviceAddress != null

    Row(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = OrSpacing.ScreenGutter, end = OrSpacing.ScreenGutter, top = OrSpacing.sm, bottom = OrSpacing.md),
        horizontalArrangement = Arrangement.spacedBy(OrSpacing.lg),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(OrSpacing.md)) {
            OrSettingsGroup(title = "Rider") {
                OrSettingsRow(
                    title = "Edit profile",
                    value = activeProfile?.let { ProfileTabLabels.riderDetails(it, units) } ?: "Name, weight, FTP, max HR, avatar",
                    onClick = onEditProfile,
                )
                OrSettingsDivider()
                OrSettingsRow(title = "Units", value = ProfileTabLabels.units(units)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(OrSpacing.xs), modifier = Modifier.selectableGroup()) {
                        OrChip(
                            text = "Imperial",
                            selected = units == UnitSystem.Imperial,
                            onClick = { unitsSettings.set(UnitSystem.Imperial) },
                        )
                        OrChip(
                            text = "Metric",
                            selected = units == UnitSystem.Metric,
                            onClick = { unitsSettings.set(UnitSystem.Metric) },
                        )
                    }
                }
                OrSettingsDivider()
                OrSettingsRow(
                    title = "Heart-rate strap",
                    value = ProfileTabLabels.heartRateStrap(pairedStrap),
                    valueColor = if (pairedStrap) OrColors.Success else OrColors.OnSurfaceMuted,
                    onClick = onManageHeartRateStrap,
                )
                OrSettingsDivider()
                OrSettingsRow(
                    title = "Auto-pause",
                    value = ProfileTabLabels.autoPause(autoPause),
                ) {
                    OrSwitch(
                        checked = autoPause,
                        onCheckedChange = autoPauseSettings::set,
                        contentDescription = "Auto-pause when you stop pedaling",
                    )
                }
            }

            OrSettingsGroup(title = "Classes") {
                OrSettingsRow(
                    title = "Content sources",
                    value = "Your creators and playlists",
                    onClick = onManageContentSources,
                )
                OrSettingsDivider()
                OrSettingsRow(
                    title = "Hide class captions",
                    value = ProfileTabLabels.classCaptions(captionsHidden),
                ) {
                    OrSwitch(
                        checked = captionsHidden,
                        onCheckedChange = classCaptionsSettings::set,
                        contentDescription = "Start classes with captions hidden",
                    )
                }
            }
        }

        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(OrSpacing.md)) {
            OrSettingsGroup(title = "Music") {
                OrSettingsRow(
                    title = "Music app",
                    value = ProfileTabLabels.musicApp(musicApp?.label),
                    onClick = { pickingMusicApp = true },
                )
                OrSettingsDivider()
                // Android's own switch. Turning it on says what to do there first.
                OrSettingsRow(title = "Show music controls", value = "See and skip songs while you ride") {
                    OrSwitch(
                        checked = musicControlsOn,
                        onCheckedChange = { on -> if (on) explainingMusicAccess = true else onManageMusicControls() },
                        contentDescription = "Show music controls",
                    )
                }
            }

            // What Android has to allow. Switches that need Android's own page go there; it's re-read on resume.
            OrSettingsGroup(title = "Permissions") {
                OrSettingsRow(
                    title = "Set OpenRide as the home screen launcher",
                    value = homeError,
                    valueColor = OrColors.Warning,
                ) {
                    OrSwitch(
                        checked = isHome,
                        onCheckedChange = { on ->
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
                        contentDescription = "Set OpenRide as the home screen launcher",
                    )
                }
                OrSettingsDivider()
                OrSettingsRow(title = TelemetryLabels.SETTINGS_TITLE) {
                    InfoButton(contentDescription = TelemetryLabels.WHATS_COLLECTED, onClick = onShowTelemetryInfo)
                    OrSwitch(
                        checked = sharing,
                        onCheckedChange = viewModel::setSharing,
                        contentDescription = TelemetryLabels.SETTINGS_TITLE,
                    )
                }
                OrSettingsDivider()
                // #100: one switch for the overlay. Turning it on asks Android first when it must.
                OrSettingsRow(title = "Display OpenRide in other apps") {
                    InfoButton(contentDescription = OverlayInfoLabels.TITLE, onClick = { showOverlayInfo = true })
                    OrSwitch(
                        checked = overlayPermitted && overlayPrefs.enabled,
                        onCheckedChange = { on ->
                            rideOverlaySettings.update { it.copy(enabled = on) }
                            onOverlaySwitched(on)
                            if (on && !overlayPermitted) {
                                runCatching {
                                    context.startActivity(RideOverlayService.permissionIntent(context))
                                    onOverlayPermissionOpened()
                                }
                            }
                        },
                        contentDescription = "Display OpenRide in other apps",
                    )
                }
            }
        }

        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(OrSpacing.md)) {
            OrSettingsGroup(title = "Data") {
                OrSettingsRow(
                    title = "Route (GPX)",
                    value = routeError
                        ?: activeRoute?.let { ProfileTabLabels.routeSummary(it.name, it.totalDistanceMeters, units) }
                        ?: "No route loaded",
                    valueColor = if (routeError != null) OrColors.Warning else OrColors.OnSurfaceMuted,
                ) {
                    if (activeRoute != null) {
                        OrSecondaryButton(text = "Clear", onClick = {
                            routeHolder.clear()
                            routeError = null
                        })
                    }
                    OrSecondaryButton(
                        text = if (activeRoute == null) "Load" else "Change",
                        onClick = { pickRouteFile.launch("*/*") },
                    )
                }
                OrSettingsDivider()
                OrSettingsRow(
                    title = "Back up",
                    value = "Also saved after every ride",
                    onClick = {
                        scope.launch {
                            val backup = viewModel.createBackupContent()
                            ExportShare.share(context, "openride_backup.json", backup, "application/json")
                        }
                    },
                )
                OrSettingsDivider()
                OrSettingsRow(
                    title = "Restore from file",
                    value = restoreError ?: "Replaces everything on this bike",
                    valueColor = if (restoreError != null) OrColors.Warning else OrColors.OnSurfaceMuted,
                    onClick = { pickBackupFile.launch("application/json") },
                )
                OrSettingsDivider()
                OrSettingsRow(
                    title = "Import Peloton history",
                    value = importResult ?: ProfileTabLabels.IMPORT_HINT,
                    valueColor = when {
                        importResult == null -> OrColors.OnSurfaceMuted
                        importFailed -> OrColors.Warning
                        else -> OrColors.Success
                    },
                    onClick = { pickHistoryFile.launch("*/*") },
                )
                OrSettingsDivider()
                OrSettingsRow(
                    title = WebhookLabels.TITLE,
                    value = WebhookLabels.rowValue(webhookState),
                    valueColor = when {
                        webhookState.target == null || webhookState.lastResult == null -> OrColors.OnSurfaceMuted
                        webhookState.lastResult.delivered -> OrColors.Success
                        else -> OrColors.Warning
                    },
                    onClick = onManageWebhook,
                )
            }

            OrSettingsGroup(title = "Other") {
                OrSettingsRow(
                    title = "About & support",
                    value = AboutLabels.rowValue(BuildConfig.VERSION_NAME),
                    onClick = onShowAbout,
                )
                OrSettingsDivider()
                // PRD P1-5 (T12): Android's own settings, for when OpenRide is the launcher.
                OrSettingsRow(
                    title = "Android settings",
                    value = "Wi-Fi, Bluetooth, volume, display",
                    onClick = { launchSettings(context, Settings.ACTION_SETTINGS) },
                )
            }
        }
    }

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
}


/** An ⓘ that opens a setting's explanation, at the smallest touch size. */
@Composable
private fun InfoButton(contentDescription: String, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(OrSize.TouchMin)) {
        Icon(OrIcons.Info, contentDescription = contentDescription, tint = OrColors.OnSurfaceMuted)
    }
}
