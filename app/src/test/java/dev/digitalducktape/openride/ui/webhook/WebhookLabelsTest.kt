package dev.digitalducktape.openride.ui.webhook

import dev.digitalducktape.openride.core.webhook.WebhookState
import org.junit.Assert.assertEquals
import org.junit.Test

class WebhookLabelsTest {
    @Test
    fun `unconfigured webhook is off`() {
        assertEquals("Off", WebhookLabels.rowValue(WebhookState(target = null, lastResult = null)))
    }
}
