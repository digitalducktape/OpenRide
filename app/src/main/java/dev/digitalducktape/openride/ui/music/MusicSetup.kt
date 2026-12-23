package dev.digitalducktape.openride.ui.music

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import dev.digitalducktape.openride.core.music.MusicApp
import dev.digitalducktape.openride.ui.designsystem.OrColors
import dev.digitalducktape.openride.ui.designsystem.OrIcons
import dev.digitalducktape.openride.ui.designsystem.OrShapes
import dev.digitalducktape.openride.ui.designsystem.OrSpacing
import dev.digitalducktape.openride.ui.designsystem.OrType
import dev.digitalducktape.openride.ui.designsystem.component.OrAccentButton
import dev.digitalducktape.openride.ui.designsystem.component.OrSecondaryButton

/** What the music button does while no song is showing. */
enum class MusicPrompt {
    /** Pick an app, then let OpenRide see what it plays. */
    SetUp,

    /** Only the app is missing: it was never picked, or it's gone. */
    ChooseApp,
    OpenApp,
    ;

    companion object {
        /** [declined]: the rider chose to go without the controls, so don't ask at every tap. */
        fun of(hasAccess: Boolean, declined: Boolean, app: MusicApp?): MusicPrompt = when {
            !hasAccess && !declined -> SetUp
            app == null -> ChooseApp
            else -> OpenApp
        }
    }
}

/** The music setup's words, kept out of the composables. */
object MusicSetupLabels {
    const val SET_UP = "Set up music"
    const val CHOOSE = "Choose music app"
    const val PICK_FIRST = "Which app do you play music with? OpenRide opens it for you."
    const val PICK = "OpenRide opens it for you to pick music. What it plays shows in the ride."
    const val NO_APPS = "OpenRide can't find a music app on this tablet. Install one, then come back here."

    /** Metrolist, for one, can't be found until its welcome steps are done. */
    const val MISSING_APP = "Don't see your app? Open it and finish its setup, then come back."

    const val ACCESS_TITLE = "Show your music in OpenRide"
    const val ACCESS_INTRO = "See the song and skip tracks without leaving your ride. Android has to allow it:"
    val ACCESS_STEPS = listOf(
        "1.  On the next screen, turn on OpenRide.",
        "2.  Tap Allow when Android asks.",
        "3.  Tap the back arrow at the bottom to return.",
    )
    const val ACCESS_NOTE = "Android calls this notification access. OpenRide doesn't read or store your notifications."
    const val CONTINUE = "Continue"
    const val NOT_NOW = "Not now"

    fun open(app: MusicApp): String = "Open ${app.label}"
    fun justOpen(app: MusicApp): String = "Just open ${app.label}"

    /** The line under "Music" on Just Ride while no song shows. */
    fun idle(prompt: MusicPrompt, hasAccess: Boolean): String = when {
        prompt == MusicPrompt.SetUp -> "See and control your songs here"
        !hasAccess -> "Turn on music controls in Settings to see songs here"
        else -> "Nothing playing"
    }
}

private enum class SetupStep { PickApp, AllowAccess }

/**
 * The one music button while nothing plays. The first tap walks the rider through picking an app
 * and Android's Notification access switch, explained before Android's own page opens; after
 * that it opens the app.
 */
@Composable
internal fun MusicButton(
    prompt: MusicPrompt,
    app: MusicApp?,
    onAppChosen: (MusicApp) -> Unit,
    /** Returns false when the app can't be opened, e.g. it was uninstalled. */
    onOpenApp: (MusicApp) -> Boolean,
    onDeclineControls: () -> Unit,
    onOpenAccessSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var step by remember { mutableStateOf<SetupStep?>(null) }

    OrSecondaryButton(
        text = when (prompt) {
            MusicPrompt.SetUp -> MusicSetupLabels.SET_UP
            MusicPrompt.ChooseApp -> MusicSetupLabels.CHOOSE
            MusicPrompt.OpenApp -> app?.let(MusicSetupLabels::open) ?: MusicSetupLabels.CHOOSE
        },
        icon = OrIcons.MusicNote,
        onClick = {
            when {
                app == null -> step = SetupStep.PickApp
                prompt == MusicPrompt.SetUp -> step = SetupStep.AllowAccess
                !onOpenApp(app) -> step = SetupStep.PickApp
            }
        },
        modifier = modifier,
    )

    when (step) {
        SetupStep.PickApp -> MusicAppPicker(
            selected = app?.packageName,
            onDismiss = { step = null },
            onPick = { picked ->
                onAppChosen(picked)
                if (prompt == MusicPrompt.SetUp) {
                    step = SetupStep.AllowAccess
                } else {
                    step = null
                    onOpenApp(picked)
                }
            },
            text = if (prompt == MusicPrompt.SetUp) MusicSetupLabels.PICK_FIRST else MusicSetupLabels.PICK,
        )
        SetupStep.AllowAccess -> MusicAccessDialog(
            declineText = app?.let(MusicSetupLabels::justOpen) ?: MusicSetupLabels.NOT_NOW,
            onDecline = {
                onDeclineControls()
                step = if (app == null || onOpenApp(app)) null else SetupStep.PickApp
            },
            onContinue = {
                step = null
                onOpenAccessSettings()
            },
            onDismiss = { step = null },
        )
        null -> {}
    }
}

/** What Android is about to ask and how to get back, before its Notification access page opens. */
@Composable
internal fun MusicAccessDialog(
    onContinue: () -> Unit,
    onDismiss: () -> Unit,
    declineText: String = MusicSetupLabels.NOT_NOW,
    onDecline: () -> Unit = onDismiss,
) {
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .width(560.dp)
                .clip(OrShapes.Medium)
                .background(OrColors.Surface)
                .padding(OrSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(OrSpacing.md),
        ) {
            Text(MusicSetupLabels.ACCESS_TITLE, style = OrType.Title, color = OrColors.OnBackground)
            Text(MusicSetupLabels.ACCESS_INTRO, style = OrType.Body, color = OrColors.OnSurfaceMuted)
            Column(verticalArrangement = Arrangement.spacedBy(OrSpacing.sm)) {
                MusicSetupLabels.ACCESS_STEPS.forEach {
                    Text(it, style = OrType.Subtitle, color = OrColors.OnBackground)
                }
            }
            Text(MusicSetupLabels.ACCESS_NOTE, style = OrType.Caption, color = OrColors.OnSurfaceMuted)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(OrSpacing.md, Alignment.End),
            ) {
                OrSecondaryButton(text = declineText, onClick = onDecline)
                OrAccentButton(text = MusicSetupLabels.CONTINUE, onClick = onContinue)
            }
        }
    }
}
