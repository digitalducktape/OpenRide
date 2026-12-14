package dev.digitalducktape.openride.ui.webhook

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.digitalducktape.openride.core.telemetry.NoOpTelemetry
import dev.digitalducktape.openride.core.telemetry.OnOff
import dev.digitalducktape.openride.core.telemetry.Telemetry
import dev.digitalducktape.openride.core.telemetry.WebhookScheme
import dev.digitalducktape.openride.core.telemetry.WebhookSetting
import dev.digitalducktape.openride.core.webhook.RideWebhook
import dev.digitalducktape.openride.core.webhook.UrlCheck
import dev.digitalducktape.openride.core.webhook.WebhookSettingsStore
import dev.digitalducktape.openride.core.webhook.WebhookState
import dev.digitalducktape.openride.core.webhook.WebhookTarget
import dev.digitalducktape.openride.core.webhook.WebhookUrlRule
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The ride webhook screen (#105) for one rider, [riderUuid]: save or remove the address and the
 * secret, and Send test. Sends `webhook_setting` when the webhook goes from off to on or back
 * (not when an address or secret is changed while it stays on).
 */
class WebhookViewModel(
    private val riderUuid: String,
    private val settings: WebhookSettingsStore,
    private val rideWebhook: RideWebhook,
    private val telemetry: Telemetry = NoOpTelemetry,
) : ViewModel() {
    val state: StateFlow<WebhookState> = settings.observe(riderUuid)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), settings.state(riderUuid))

    private val _testing = MutableStateFlow(false)
    val testing: StateFlow<Boolean> = _testing.asStateFlow()

    /**
     * Saves [url] and, when [newSecret] isn't null, that secret (`""` removes it). Returns why the
     * address can't be used, or null once it's saved.
     */
    fun save(url: String, newSecret: String?): String? {
        if (url.isBlank()) return WebhookUrlRule.NOT_A_URL
        return when (val check = WebhookUrlRule.check(url)) {
            is UrlCheck.Refused -> check.reason
            is UrlCheck.Allowed -> {
                val wasOn = settings.target(riderUuid) != null
                settings.save(riderUuid, url, newSecret)
                if (!wasOn) settings.target(riderUuid)?.let { track(OnOff.ON, it) }
                null
            }
        }
    }

    fun removeSecret() {
        val url = state.value.target?.url ?: return
        settings.save(riderUuid, url, "")
    }

    fun turnOff() {
        val was = settings.target(riderUuid)
        settings.clear(riderUuid)
        if (was != null) track(OnOff.OFF, was)
    }

    private fun track(value: OnOff, target: WebhookTarget) {
        val scheme = if (target.url.trim().startsWith("https:", ignoreCase = true)) WebhookScheme.HTTPS else WebhookScheme.HTTP
        telemetry.track(WebhookSetting(value, signed = !target.secret.isNullOrEmpty(), scheme = scheme))
    }

    fun sendTest() {
        if (_testing.value) return
        _testing.value = true
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { rideWebhook.sendTest(riderUuid) }
            } finally {
                _testing.value = false
            }
        }
    }
}
