package dev.digitalducktape.openride.ui.ride

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import dev.digitalducktape.openride.core.telemetry.BackUse
import dev.digitalducktape.openride.ui.designsystem.OrColors
import dev.digitalducktape.openride.ui.designsystem.OrIcons
import dev.digitalducktape.openride.ui.designsystem.OrShapes
import dev.digitalducktape.openride.ui.designsystem.OrSize
import dev.digitalducktape.openride.ui.designsystem.OrSpacing
import dev.digitalducktape.openride.ui.designsystem.OrType
import dev.digitalducktape.openride.ui.designsystem.component.OrLabel
import dev.digitalducktape.openride.ui.designsystem.component.OrPrimaryButton

/**
 * What Back offers mid-ride: pause the ride and go, or end it. Staying is the main button. End
 * asks once more, like the ride screen's own End: it sits next to Pause and can't be undone.
 * Switching to another app doesn't come through here, and keeps recording.
 */
@Composable
internal fun LeaveRideDialog(
    isPaused: Boolean,
    onDismiss: () -> Unit,
    onPause: () -> Unit,
    onEnd: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .width(480.dp)
                .clip(OrShapes.Medium)
                .background(OrColors.Surface)
                .padding(OrSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(OrSpacing.sm),
        ) {
            OrLabel(
                text = "Leave ride screen?",
                style = OrType.Title,
                color = OrColors.OnBackground,
                modifier = Modifier.padding(bottom = OrSpacing.sm),
            )
            if (isPaused) {
                LeaveOption(OrIcons.Pause, "Leave it paused", "Come back to pick it up", onPause)
            } else {
                LeaveOption(OrIcons.Pause, "Pause ride", "The clock stops until you resume", onPause)
            }
            LeaveOption(OrIcons.Stop, "End ride", "Saves it and shows your summary", onEnd)
            OrPrimaryButton(
                text = "Stay in ride",
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth().padding(top = OrSpacing.sm),
            )
        }
    }
}

@Composable
private fun LeaveOption(icon: ImageVector, title: String, result: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 72.dp)
            .clip(OrShapes.Small)
            .background(OrColors.SurfaceRaised)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = OrSpacing.md, vertical = OrSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(OrSpacing.md),
    ) {
        Icon(icon, contentDescription = null, tint = OrColors.Accent, modifier = Modifier.size(OrSize.NavIcon))
        Column {
            Text(title, style = OrType.Subtitle, color = OrColors.OnBackground)
            Text(result, style = OrType.Caption, color = OrColors.OnSurfaceMuted)
        }
    }
}

@Composable
internal fun RideBackHandler(
    isPaused: Boolean,
    dismissTransient: () -> Boolean,
    onPause: () -> Unit,
    onMinimize: () -> Unit,
    onEnd: () -> Unit,
    /** The rider's answer, for usage metrics. */
    onAnswer: (BackUse) -> Unit,
) {
    var showLeaveDialog by remember { mutableStateOf(false) }
    BackHandler {
        if (!dismissTransient()) showLeaveDialog = true
    }
    if (showLeaveDialog) {
        LeaveRideDialog(
            isPaused = isPaused,
            onDismiss = {
                showLeaveDialog = false
                onAnswer(BackUse.STAYED)
            },
            onPause = {
                showLeaveDialog = false
                onAnswer(BackUse.PAUSED)
                onPause()
                onMinimize()
            },
            onEnd = {
                showLeaveDialog = false
                onAnswer(BackUse.END)
                onEnd()
            },
        )
    }
}
