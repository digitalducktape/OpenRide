package dev.digitalducktape.openride.ui.main

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import dev.digitalducktape.openride.core.ride.ActiveSessionInfo
import dev.digitalducktape.openride.core.ride.RideSessionState
import dev.digitalducktape.openride.ui.common.TimeFormat
import dev.digitalducktape.openride.ui.designsystem.OrColors
import dev.digitalducktape.openride.ui.designsystem.OrSpacing
import dev.digitalducktape.openride.ui.designsystem.OrType
import dev.digitalducktape.openride.ui.designsystem.component.OrAccentButton
import dev.digitalducktape.openride.ui.navigation.rideLabel

@Composable
internal fun ReturnToRideStrip(
    session: ActiveSessionInfo,
    state: RideSessionState,
    elapsedSec: Int,
    autoPaused: Boolean,
    onReturn: () -> Unit,
) {
    if (session.isGameRide || state == RideSessionState.Idle) return
    val finished = state is RideSessionState.Finished
    val recording = state == RideSessionState.Active
    Row(
        modifier = Modifier.fillMaxWidth()
            .background(OrColors.SurfaceRaised)
            .padding(horizontal = OrSpacing.ScreenGutter, vertical = OrSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(OrSpacing.lg),
    ) {
        Text(session.rideLabel, style = OrType.Subtitle, color = OrColors.OnBackground)
        Text(
            text = when {
                finished -> "Finished"
                recording -> "● Recording"
                autoPaused -> "Auto-paused"
                else -> "Paused"
            },
            style = OrType.Body,
            color = if (recording) OrColors.Success else OrColors.OnBackground,
        )
        Text(TimeFormat.elapsed(elapsedSec), style = OrType.Subtitle, color = OrColors.OnBackground)
        Spacer(Modifier.weight(1f))
        OrAccentButton(
            when {
                finished -> "View ride summary →"
                recording -> "Return to ride →"
                else -> "Resume ride →"
            },
            onReturn,
        )
    }
}
