package dev.digitalducktape.openride.ui.profile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import dev.digitalducktape.openride.core.route.Route
import dev.digitalducktape.openride.core.units.UnitSystem
import dev.digitalducktape.openride.core.webhook.WebhookState
import dev.digitalducktape.openride.ui.designsystem.OrColors
import dev.digitalducktape.openride.ui.designsystem.OrIcons
import dev.digitalducktape.openride.ui.designsystem.OrSize
import dev.digitalducktape.openride.ui.designsystem.OrSpacing
import dev.digitalducktape.openride.ui.designsystem.OrType
import dev.digitalducktape.openride.ui.designsystem.component.OrSecondaryButton
import dev.digitalducktape.openride.ui.designsystem.component.OrSettingsDivider
import dev.digitalducktape.openride.ui.designsystem.component.OrSettingsGroup
import dev.digitalducktape.openride.ui.designsystem.component.OrSettingsRow
import dev.digitalducktape.openride.ui.designsystem.component.OrSwitch
import dev.digitalducktape.openride.ui.telemetry.TelemetryLabels
import dev.digitalducktape.openride.ui.webhook.WebhookLabels

/** Occasional ride tools, data management, bike settings and privacy. */
@Composable
internal fun AdvancedSettingsScreen(
    activeRoute: Route?,
    units: UnitSystem,
    routeError: String?,
    overlayOn: Boolean,
    importResult: String?,
    importFailed: Boolean,
    webhookState: WebhookState,
    restoreError: String?,
    isHome: Boolean,
    homeError: String?,
    sharing: Boolean,
    onBack: () -> Unit,
    onLoadRoute: () -> Unit,
    onClearRoute: () -> Unit,
    onOverlayInfo: () -> Unit,
    onOverlayChanged: (Boolean) -> Unit,
    onImportHistory: () -> Unit,
    onManageWebhook: () -> Unit,
    onBackUp: () -> Unit,
    onRestore: () -> Unit,
    onHomeChanged: (Boolean) -> Unit,
    onShowTelemetryInfo: () -> Unit,
    onSharingChanged: (Boolean) -> Unit,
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
        Row(
            horizontalArrangement = Arrangement.spacedBy(OrSpacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OrSecondaryButton(text = "‹ Settings", onClick = onBack)
            Text("Advanced", style = OrType.Title, color = OrColors.OnBackground)
        }

        Row(horizontalArrangement = Arrangement.spacedBy(OrSpacing.lg)) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(OrSpacing.md),
            ) {
                OrSettingsGroup(title = "Ride tools") {
                    OrSettingsRow(
                        title = "Route (GPX)",
                        value = routeError
                            ?: activeRoute?.let { ProfileTabLabels.routeSummary(it.name, it.totalDistanceMeters, units) }
                            ?: "No route loaded",
                        valueColor = if (routeError != null) OrColors.Warning else OrColors.OnSurfaceMuted,
                    ) {
                        if (activeRoute != null) {
                            OrSecondaryButton(text = "Clear", onClick = onClearRoute)
                        }
                        OrSecondaryButton(
                            text = if (activeRoute == null) "Load" else "Change",
                            onClick = onLoadRoute,
                        )
                    }
                    OrSettingsDivider()
                    // #100: one switch for the overlay. Turning it on asks Android first when it must.
                    OrSettingsRow(title = "Display OpenRide in other apps") {
                        InfoButton(contentDescription = OverlayInfoLabels.TITLE, onClick = onOverlayInfo)
                        OrSwitch(
                            checked = overlayOn,
                            onCheckedChange = onOverlayChanged,
                            contentDescription = "Display OpenRide in other apps",
                        )
                    }
                }
                OrSettingsGroup(title = "Your ride data") {
                    OrSettingsRow(
                        title = "Import Peloton history",
                        value = importResult ?: ProfileTabLabels.IMPORT_HINT,
                        valueColor = when {
                            importResult == null -> OrColors.OnSurfaceMuted
                            importFailed -> OrColors.Warning
                            else -> OrColors.Success
                        },
                        onClick = onImportHistory,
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
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(OrSpacing.md),
            ) {
                OrSettingsGroup(title = "Backup & restore") {
                    OrSettingsRow(
                        title = "Back up",
                        value = "Also saved after every ride",
                        onClick = onBackUp,
                    )
                    OrSettingsDivider()
                    OrSettingsRow(
                        title = "Restore from file",
                        value = restoreError ?: "Replaces all riders and rides",
                        valueColor = if (restoreError != null) OrColors.Warning else OrColors.OnSurfaceMuted,
                        onClick = onRestore,
                    )
                }
                OrSettingsGroup(title = "Bike & privacy") {
                    OrSettingsRow(
                        title = "Use OpenRide as home",
                        value = homeError ?: "Opens when the bike starts",
                        valueColor = if (homeError != null) OrColors.Warning else OrColors.OnSurfaceMuted,
                    ) {
                        OrSwitch(
                            checked = isHome,
                            onCheckedChange = onHomeChanged,
                            contentDescription = "Use OpenRide as home",
                        )
                    }
                    OrSettingsDivider()
                    OrSettingsRow(
                        title = TelemetryLabels.SETTINGS_TITLE,
                        value = "Applies to every rider",
                    ) {
                        InfoButton(contentDescription = TelemetryLabels.WHATS_COLLECTED, onClick = onShowTelemetryInfo)
                        OrSwitch(
                            checked = sharing,
                            onCheckedChange = onSharingChanged,
                            contentDescription = TelemetryLabels.SETTINGS_TITLE,
                        )
                    }
                }
            }
        }
    }
}

/** An ⓘ that opens a setting's explanation, at the smallest touch size. */
@Composable
private fun InfoButton(contentDescription: String, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(OrSize.TouchMin)) {
        Icon(OrIcons.Info, contentDescription = contentDescription, tint = OrColors.OnSurfaceMuted)
    }
}
