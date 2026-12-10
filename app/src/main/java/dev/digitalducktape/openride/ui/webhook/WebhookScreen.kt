package dev.digitalducktape.openride.ui.webhook

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.digitalducktape.openride.core.webhook.WebhookDeliveryResult
import dev.digitalducktape.openride.core.webhook.WebhookState
import dev.digitalducktape.openride.core.webhook.WebhookTarget
import dev.digitalducktape.openride.ui.designsystem.BikePreview
import dev.digitalducktape.openride.ui.designsystem.OrColors
import dev.digitalducktape.openride.ui.designsystem.OrSpacing
import dev.digitalducktape.openride.ui.designsystem.OrType
import dev.digitalducktape.openride.ui.designsystem.component.OrAccentButton
import dev.digitalducktape.openride.ui.designsystem.component.OrEyebrow
import dev.digitalducktape.openride.ui.designsystem.component.OrSecondaryButton
import dev.digitalducktape.openride.ui.designsystem.component.OrSpinner
import dev.digitalducktape.openride.ui.designsystem.component.OrTextField
import dev.digitalducktape.openride.ui.designsystem.component.OrTile
import dev.digitalducktape.openride.ui.designsystem.component.OrTopBar
import dev.digitalducktape.openride.ui.theme.OpenRideTheme

/** The ride webhook screen (#105) connected to its [WebhookViewModel]. */
@Composable
fun WebhookRoute(viewModel: WebhookViewModel, onDone: () -> Unit, modifier: Modifier = Modifier) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val testing by viewModel.testing.collectAsStateWithLifecycle()
    WebhookScreen(
        state = state,
        testing = testing,
        onSave = viewModel::save,
        onRemoveSecret = viewModel::removeSecret,
        onSendTest = viewModel::sendTest,
        onTurnOff = viewModel::turnOff,
        onDone = onDone,
        modifier = modifier,
    )
}

/**
 * The address and optional secret on the left, Send test and the last delivery's result on the
 * right. Once saved, the secret is never shown again: only that one is saved, with Replace and Remove.
 *
 * @param onSave the address and, when not null, a new secret; returns why the address was refused.
 */
@Composable
fun WebhookScreen(
    state: WebhookState,
    testing: Boolean,
    onSave: (url: String, newSecret: String?) -> String?,
    onRemoveSecret: () -> Unit,
    onSendTest: () -> Unit,
    onTurnOff: () -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val saved = state.target
    var url by remember { mutableStateOf(saved?.url.orEmpty()) }
    // Follows a Turn off (or a save) made while the screen is open.
    LaunchedEffect(saved?.url) { url = saved?.url.orEmpty() }
    var secret by remember { mutableStateOf("") }
    var replacingSecret by remember { mutableStateOf(false) }
    var urlError by remember { mutableStateOf<String?>(null) }
    val hasSecret = !saved?.secret.isNullOrEmpty()
    val editingSecret = !hasSecret || replacingSecret
    val unsaved = url.trim() != saved?.url.orEmpty() || (editingSecret && secret.isNotEmpty())

    Column(modifier = modifier.fillMaxSize().background(OrColors.Background)) {
        OrTopBar(
            title = WebhookLabels.TITLE,
            actions = { OrSecondaryButton(text = "Done", onClick = onDone) },
        )
        Row(
            modifier = Modifier
                .weight(1f)
                .padding(start = OrSpacing.ScreenGutter, end = OrSpacing.ScreenGutter, top = OrSpacing.sm, bottom = OrSpacing.lg),
            horizontalArrangement = Arrangement.spacedBy(OrSpacing.lg),
        ) {
            OrTile(modifier = Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                Text(text = WebhookLabels.INTRO, style = OrType.Body, color = OrColors.OnBackground)
                OrTextField(
                    value = url,
                    onValueChange = {
                        url = it
                        urlError = null
                    },
                    label = WebhookLabels.URL_LABEL,
                    placeholder = WebhookLabels.URL_PLACEHOLDER,
                    error = urlError,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth().padding(top = OrSpacing.lg),
                )
                if (editingSecret) {
                    OrTextField(
                        value = secret,
                        onValueChange = { secret = it },
                        label = WebhookLabels.SECRET_LABEL,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(OrSpacing.sm),
                        modifier = Modifier.padding(bottom = OrSpacing.lg),
                    ) {
                        Text(
                            text = WebhookLabels.SECRET_SAVED,
                            style = OrType.Body,
                            color = OrColors.OnBackground,
                            modifier = Modifier.weight(1f),
                        )
                        OrSecondaryButton(text = "Replace", onClick = { replacingSecret = true })
                        OrSecondaryButton(text = "Remove", onClick = onRemoveSecret)
                    }
                }
                Text(text = WebhookLabels.SECRET_HINT, style = OrType.Caption, color = OrColors.OnSurfaceMuted)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(OrSpacing.sm),
                    modifier = Modifier.padding(top = OrSpacing.lg),
                ) {
                    OrAccentButton(
                        text = "Save",
                        enabled = unsaved,
                        onClick = {
                            val newSecret = secret.takeIf { editingSecret && it.isNotEmpty() }
                            urlError = onSave(url, newSecret)
                            if (urlError == null) {
                                secret = ""
                                replacingSecret = false
                            }
                        },
                    )
                    if (replacingSecret) {
                        OrSecondaryButton(text = "Cancel", onClick = {
                            secret = ""
                            replacingSecret = false
                        })
                    }
                    if (saved != null) {
                        OrSecondaryButton(text = "Turn off", onClick = {
                            onTurnOff()
                            secret = ""
                            replacingSecret = false
                            urlError = null
                        })
                    }
                }
            }
            OrTile(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrSpacing.sm)) {
                    OrAccentButton(text = "Send test", enabled = saved != null && !testing && !unsaved, onClick = onSendTest)
                    if (testing) OrSpinner()
                }
                OrEyebrow(text = WebhookLabels.LAST_DELIVERY, modifier = Modifier.padding(top = OrSpacing.xl, bottom = OrSpacing.xs))
                LastResult(state.lastResult)
            }
        }
    }
}

@Composable
private fun LastResult(result: WebhookDeliveryResult?) {
    if (result == null) {
        Text(text = WebhookLabels.NOTHING_SENT, style = OrType.Body, color = OrColors.OnSurfaceMuted)
        return
    }
    Text(text = WebhookLabels.resultHeading(result), style = OrType.Caption, color = OrColors.OnSurfaceMuted)
    Text(
        text = result.detail,
        style = OrType.Body,
        color = if (result.delivered) OrColors.Success else OrColors.Warning,
    )
}

@BikePreview
@Composable
private fun WebhookScreenPreview() {
    OpenRideTheme {
        WebhookScreen(
            state = WebhookState(
                target = WebhookTarget("http://192.168.1.20:8080/openride", "s3cret"),
                lastResult = WebhookDeliveryResult(0L, "ride.saved", delivered = true, detail = "Delivered (HTTP 204)"),
            ),
            testing = false,
            onSave = { _, _ -> null },
            onRemoveSecret = {},
            onSendTest = {},
            onTurnOff = {},
            onDone = {},
        )
    }
}
