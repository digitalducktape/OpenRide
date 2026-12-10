package dev.digitalducktape.openride.ui.webhook

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.digitalducktape.openride.core.webhook.RideWebhook
import dev.digitalducktape.openride.core.webhook.UrlCheck
import dev.digitalducktape.openride.core.webhook.WebhookSettingsStore
import dev.digitalducktape.openride.core.webhook.WebhookState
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
 * secret, and Send test.
 */
class WebhookViewModel(
    private val riderUuid: String,
    private val settings: WebhookSettingsStore,
    private val rideWebhook: RideWebhook,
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
                settings.save(riderUuid, url, newSecret)
                null
            }
        }
    }

    fun removeSecret() {
        val url = state.value.target?.url ?: return
        settings.save(riderUuid, url, "")
    }

    fun turnOff() = settings.clear(riderUuid)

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
