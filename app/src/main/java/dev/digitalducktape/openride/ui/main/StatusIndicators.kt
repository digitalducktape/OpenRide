package dev.digitalducktape.openride.ui.main

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.spop.poverlay.ble.BleTransportState
import com.spop.poverlay.dircon.DirConConstants
import com.spop.poverlay.dircon.DirConStatus
import dev.digitalducktape.openride.BuildConfig
import dev.digitalducktape.openride.core.ble.BikeBridgeUiStatus
import dev.digitalducktape.openride.core.sensor.ConnectionState
import dev.digitalducktape.openride.ui.designsystem.OrColors
import dev.digitalducktape.openride.ui.designsystem.OrShapes
import dev.digitalducktape.openride.ui.designsystem.OrSize
import dev.digitalducktape.openride.ui.designsystem.OrSpacing
import dev.digitalducktape.openride.ui.designsystem.OrType
import dev.digitalducktape.openride.ui.designsystem.component.OrAccentButton
import dev.digitalducktape.openride.ui.designsystem.component.OrLabel
import dev.digitalducktape.openride.ui.designsystem.component.OrSecondaryButton

/** What the top bar's sensor dot shows. */
enum class SensorDot(val description: String) {
    /** Not known yet: the offline check hasn't had its first answer (it waits `SensorOfflineAfter`). */
    Checking("Checking the bike sensors"),
    Connected("Bike sensors connected"),
    Offline("Bike sensors offline"),
    ;

    companion object {
        /** `null` (no answer yet) is [Checking], never a green "connected" it can't vouch for. */
        fun of(offline: Boolean?): SensorDot = when (offline) {
            null -> Checking
            true -> Offline
            false -> Connected
        }
    }
}

/** What the top bar's compact BLE/DirCon bridge indicator shows. */
enum class BridgeIndicatorTone {
    Connected,
    Ready,
    Starting,
    Stopped,
    Unavailable,
}

fun bridgeIndicatorTone(status: BikeBridgeUiStatus): BridgeIndicatorTone {
    val bleUp = status.bleState == BleTransportState.Advertising
    val dirConUp = status.dirConStatus == DirConStatus.Listening
    val anyStarting = status.bleState == BleTransportState.Starting ||
        status.dirConStatus == DirConStatus.Starting
    val anyUnavailable = status.bleState == BleTransportState.Unavailable ||
        status.dirConStatus == DirConStatus.Failed
    return when {
        status.totalClients > 0 -> BridgeIndicatorTone.Connected
        bleUp || dirConUp -> BridgeIndicatorTone.Ready
        anyStarting -> BridgeIndicatorTone.Starting
        anyUnavailable -> BridgeIndicatorTone.Unavailable
        else -> BridgeIndicatorTone.Stopped
    }
}

fun bridgeIndicatorLabel(status: BikeBridgeUiStatus): String =
    if (status.totalClients > 0) "Bridge · ${status.totalClients}" else "Bridge"

fun bikeStatusChipLabel(sensorsOffline: Boolean?, bridgeStatus: BikeBridgeUiStatus): String = when {
    sensorsOffline == true -> "Sensors"
    bridgeStatus.totalClients > 0 -> "Bike · ${bridgeStatus.totalClients}"
    else -> "Bike"
}

fun bridgeIndicatorDescription(status: BikeBridgeUiStatus): String = when {
    status.totalClients == 1 -> "Bike bridge active, 1 app connected (${status.displayLabel})"
    status.totalClients > 1 -> "Bike bridge active, ${status.totalClients} apps connected (${status.displayLabel})"
    status.bleState == BleTransportState.Advertising -> "Bike bridge broadcasting as ${status.displayLabel}"
    status.dirConStatus == DirConStatus.Listening -> "Bike bridge listening on Wi-Fi (${status.displayLabel})"
    status.bleState == BleTransportState.Starting || status.dirConStatus == DirConStatus.Starting ->
        "Bike bridge starting"
    status.bleState == BleTransportState.Unavailable || status.dirConStatus == DirConStatus.Failed ->
        "Bike bridge unavailable"
    else -> "Bike bridge stopped"
}

/**
 * The bike's sensors in the top bar (used on mock builds where the embedded bridge is absent):
 * a neutral dot until the first answer, green while they report, amber once silent for
 * `SensorOfflineAfter`. Tapping opens [BikeStatusDialog] when [onClick] is supplied.
 */
@Composable
fun SensorStatus(
    offline: Boolean?,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    val dot = SensorDot.of(offline)
    val color = when (dot) {
        SensorDot.Checking -> OrColors.OnSurfaceMuted
        SensorDot.Connected -> OrColors.Success
        SensorDot.Offline -> OrColors.Warning
    }
    val clickModifier = if (onClick != null) {
        Modifier
            .defaultMinSize(minHeight = OrSize.TouchMin)
            .clip(OrShapes.Pill)
            .clickable(role = Role.Button, onClickLabel = "Show bike status", onClick = onClick)
            .padding(horizontal = OrSpacing.sm, vertical = OrSpacing.xs)
    } else {
        Modifier
    }
    Row(
        modifier = modifier
            .then(clickModifier)
            .semantics { contentDescription = dot.description },
        horizontalArrangement = Arrangement.spacedBy(OrSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(12.dp).background(color, CircleShape))
        OrLabel(
            text = "Sensors",
            style = OrType.Caption,
            color = if (dot == SensorDot.Offline) OrColors.Warning else OrColors.OnSurfaceMuted,
            modifier = if (onClick != null) Modifier.clearAndSetSemantics {} else Modifier,
        )
    }
}

/**
 * Unified compact top-bar chip for both bike sensors and the embedded BLE/DirCon bridge on real
 * bike builds. Combining the two dots into a single tappable pill saves horizontal space on tight
 * 1280 dp tabs (such as Classes with "Random ride" + MiniPlayer + HR + RiderChip) while giving
 * one obvious touch target to open [BikeStatusDialog].
 */
@Composable
fun BikeStatusChip(
    sensorsOffline: Boolean?,
    bridgeStatus: BikeBridgeUiStatus,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val sensorDot = SensorDot.of(sensorsOffline)
    val sensorColor = when (sensorDot) {
        SensorDot.Checking -> OrColors.OnSurfaceMuted
        SensorDot.Connected -> OrColors.Success
        SensorDot.Offline -> OrColors.Warning
    }
    val bridgeTone = bridgeIndicatorTone(bridgeStatus)
    val bridgeColor = when (bridgeTone) {
        BridgeIndicatorTone.Connected, BridgeIndicatorTone.Ready -> OrColors.Success
        BridgeIndicatorTone.Starting, BridgeIndicatorTone.Stopped -> OrColors.OnSurfaceMuted
        BridgeIndicatorTone.Unavailable -> OrColors.Warning
    }
    val label = remember(sensorsOffline, bridgeStatus) { bikeStatusChipLabel(sensorsOffline, bridgeStatus) }
    val textColor = when {
        sensorDot == SensorDot.Offline || bridgeTone == BridgeIndicatorTone.Unavailable -> OrColors.Warning
        bridgeTone == BridgeIndicatorTone.Connected -> OrColors.OnBackground
        else -> OrColors.OnSurfaceMuted
    }
    val description = remember(sensorDot, bridgeStatus) {
        "${sensorDot.description}. ${bridgeIndicatorDescription(bridgeStatus)}"
    }
    Row(
        modifier = modifier
            .defaultMinSize(minHeight = OrSize.TouchMin)
            .clip(OrShapes.Pill)
            .clickable(role = Role.Button, onClickLabel = "Show bike status", onClick = onClick)
            .padding(horizontal = OrSpacing.sm, vertical = OrSpacing.xs)
            .semantics { contentDescription = description },
        horizontalArrangement = Arrangement.spacedBy(OrSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(10.dp).background(sensorColor, CircleShape))
            Box(Modifier.size(10.dp).background(bridgeColor, CircleShape))
        }
        OrLabel(
            text = label,
            style = OrType.Caption,
            color = textColor,
            modifier = Modifier.clearAndSetSemantics {},
        )
    }
}

/** Unified detail dialog opened by tapping [BikeStatusChip] or [SensorStatus] in the top bar. */
@Composable
fun BikeStatusDialog(
    sensorsOffline: Boolean?,
    sensorProviderLabel: String?,
    needsUsbPermission: Boolean,
    providerPermissionBlocked: Boolean,
    bridgeStatus: BikeBridgeUiStatus?,
    missingBluetoothPermissions: Array<String>,
    onRequestUsbPermission: () -> Unit,
    onRequestBluetoothPermissions: () -> Unit,
    onDismiss: () -> Unit,
    grupettoCoreVersion: String = BuildConfig.GRUPETTO_CORE_VERSION,
) {
    val sensorText = when {
        needsUsbPermission -> "USB permission needed"
        providerPermissionBlocked -> "Permission blocked"
        sensorsOffline == true -> "Offline"
        sensorsOffline == false && !sensorProviderLabel.isNullOrBlank() -> "Connected · $sensorProviderLabel"
        sensorsOffline == false -> "Connected"
        !sensorProviderLabel.isNullOrBlank() -> sensorProviderLabel
        else -> "Connecting"
    }
    val bleText = bridgeStatus?.let { status ->
        when (status.bleState) {
            BleTransportState.Advertising -> if (status.bleClientCount > 0) {
                "Advertising · ${status.bleClientCount} connected"
            } else {
                "Advertising"
            }
            BleTransportState.Starting -> "Starting"
            BleTransportState.Unavailable -> if (missingBluetoothPermissions.isNotEmpty()) {
                "Permission needed"
            } else {
                "Unavailable"
            }
            BleTransportState.Stopped -> "Stopped"
        }
    }
    val dirConPort = DirConConstants.TcpPort
    val dirConText = bridgeStatus?.let { status ->
        when (status.dirConStatus) {
            DirConStatus.Listening -> if (status.dirConClientCount > 0) {
                "Listening (TCP $dirConPort) · ${status.dirConClientCount} connected"
            } else {
                "Listening (TCP $dirConPort)"
            }
            DirConStatus.Starting -> "Starting"
            DirConStatus.Failed -> "Unavailable"
            DirConStatus.Stopped -> "Stopped"
        }
    }
    val needsBtGrant = bridgeStatus != null && missingBluetoothPermissions.isNotEmpty()
    val hasPrimaryAction = needsUsbPermission || needsBtGrant

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = OrColors.Surface,
        shape = OrShapes.Medium,
        title = { OrLabel(text = "Bike status", style = OrType.Title, color = OrColors.OnBackground) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(OrSpacing.sm)) {
                BikeStatusDetailRow("Sensors", sensorText)
                if (bridgeStatus != null) {
                    BikeStatusDetailRow("Bike name", bridgeStatus.displayLabel)
                    BikeStatusDetailRow("Bluetooth", bleText.orEmpty())
                    BikeStatusDetailRow("Wi-Fi DirCon", dirConText.orEmpty())
                }
                HorizontalDivider(color = OrColors.Divider, modifier = Modifier.padding(top = OrSpacing.xs))
                Text(
                    text = "Powered by Grupetto core $grupettoCoreVersion",
                    style = OrType.Caption,
                    color = OrColors.OnSurfaceMuted,
                )
            }
        },
        dismissButton = if (hasPrimaryAction) {
            { OrSecondaryButton(text = "Close", onClick = onDismiss) }
        } else {
            null
        },
        confirmButton = {
            when {
                needsUsbPermission -> OrAccentButton(
                    text = "Allow USB",
                    onClick = {
                        onDismiss()
                        onRequestUsbPermission()
                    },
                )
                needsBtGrant -> OrAccentButton(
                    text = "Allow Bluetooth",
                    onClick = {
                        onDismiss()
                        onRequestBluetoothPermissions()
                    },
                )
                else -> OrSecondaryButton(text = "Done", onClick = onDismiss)
            }
        },
    )
}

@Composable
private fun BikeStatusDetailRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(OrSpacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OrLabel(text = label, style = OrType.Caption, color = OrColors.OnSurfaceMuted)
        Text(
            text = value,
            style = OrType.Body,
            color = OrColors.OnBackground,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f),
        )
    }
}

/**
 * The heart-rate strap in the top bar: the live bpm while connected, a muted "HR" while a paired
 * strap is out of reach, and nothing at all when the rider has no strap.
 */
@Composable
fun HeartRateStatus(paired: Boolean, state: ConnectionState, bpm: Int?, modifier: Modifier = Modifier) {
    if (!paired) return
    val live = state == ConnectionState.Connected && bpm != null
    // Not Danger: a live heart is good news, and red reads as a fault (or as End) on this bar.
    val color = if (live) OrColors.OnBackground else OrColors.OnSurfaceMuted
    Row(
        modifier = modifier.semantics { contentDescription = if (live) "Heart rate $bpm" else "Heart-rate strap not connected" },
        horizontalArrangement = Arrangement.spacedBy(OrSpacing.xs + OrSpacing.xs / 2),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.Favorite, contentDescription = null, tint = color, modifier = Modifier.size(OrSize.IconInline))
        OrLabel(text = if (live) "$bpm" else "HR", style = OrType.Caption, color = if (live) OrColors.OnBackground else OrColors.OnSurfaceMuted)
    }
}
