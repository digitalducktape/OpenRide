package dev.digitalducktape.openride.core.webhook

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class WebhookSignerTest {
    // Expected values computed outside Kotlin, with Python's hmac module:
    // hmac.new(b"whsec_test", b'1765400000.{"version":1}', hashlib.sha256).hexdigest()
    @Test
    fun `signs timestamp dot body with HMAC-SHA256 as sha256 hex`() {
        assertEquals(
            "sha256=c7eef05dd4875ddb364603eacc6b4eb37daf79cf654cf041330d10f250808734",
            WebhookSigner.signature("whsec_test", "1765400000", """{"version":1}"""),
        )
    }

    @Test
    fun `an empty body still signs the timestamp and the dot`() {
        assertEquals(
            "sha256=f31670d374b4c4b3a7f1a80c4ec7a228d50d0e5af63bc9efedc9332ebed1be88",
            WebhookSigner.signature("s3cret", "1765390000", ""),
        )
    }

    @Test
    fun `a different timestamp gives a different signature, so old requests can't be replayed as new`() {
        assertNotEquals(
            WebhookSigner.signature("whsec_test", "1765400000", "{}"),
            WebhookSigner.signature("whsec_test", "1765400001", "{}"),
        )
    }
}
