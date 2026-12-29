package dev.digitalducktape.openride.core.webhook

import dev.digitalducktape.openride.core.data.Profile
import dev.digitalducktape.openride.core.data.Ride
import java.net.URI
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The sender's real output against the committed example (src/test/resources/webhook/ride_saved_example.json),
 * which docs/WEBHOOK.md shows to receivers. A change to what's sent fails here until both are updated.
 */
class WebhookPayloadExampleTest {
    private class Captured(val uri: URI, val headers: Map<String, String>, val body: String)

    private val sent = mutableListOf<Captured>()
    private val transport = WebhookTransport { uri, headers, body ->
        sent += Captured(uri, headers, body.toString(Charsets.UTF_8))
        204
    }
    private val sender = WebhookSender(
        transport = transport,
        appVersion = "1.4.0",
        installId = { "0b7e8a52-3c41-4f6d-9a2e-5d8c1b4f7e60" },
        clock = { 1_796_654_172_345L }, // 2026-12-07T14:36:12.345Z
    )
    private val rider = Profile(
        id = 3,
        name = "Alex",
        avatarEmoji = "🚴",
        avatarColor = 0,
        weightKg = 70.0,
        ftp = 200,
        uuid = "e9c8b7a6-5d4e-4f3a-9b2c-1d0e9f8a7b6c",
    )
    private val ride = Ride(
        id = 41,
        profileId = 3,
        startEpochMs = 1_796_652_300_000L, // 2026-12-07T14:05:00Z
        durationSec = 1800,
        avgCadence = 82,
        maxCadence = 108,
        avgPower = 145,
        maxPower = 310,
        avgResistance = 36,
        outputKj = 261.0,
        calories = 251,
        videoId = "dQw4w9WgXcQ",
        gamePlan = null,
        uuid = "a3d5f7b9-1c2e-4f60-8a9b-c1d2e3f4a5b6",
        distanceMiles = 8.5,
    )
    private val eventId = "6f1c2d3e-4b5a-4c7d-8e9f-0a1b2c3d4e5f"

    private fun example(): JsonObject {
        val text = checkNotNull(javaClass.getResource("/webhook/ride_saved_example.json")).readText()
        return Json.parseToJsonElement(text).jsonObject
    }

    @Test
    fun `ride saved body matches the committed example`() {
        val outcome = sender.send(
            WebhookTarget("http://192.168.0.10:8080/openride", secret = null),
            eventId,
            WebhookEnvelope.TYPE_RIDE_SAVED,
            WebhookPayloads.ride(ride, rider, avgHeartRate = 138),
        )

        assertEquals(SendOutcome.Http(204), outcome)
        val body = sent.single().body
        assertEquals(example(), Json.parseToJsonElement(body))
        assertFalse("sent compact", body.contains('\n'))
    }

    @Test
    fun `docs WEBHOOK md shows the same example`() {
        // Unit tests run from the app module; skip quietly if the docs aren't beside it.
        val doc = java.io.File("../docs/WEBHOOK.md")
        org.junit.Assume.assumeTrue(doc.exists())
        val block = doc.readText().substringAfter("```json\n").substringBefore("```")
        assertEquals(example(), Json.parseToJsonElement(block))
    }

    @Test
    fun `headers carry the send time, the event id and the signature`() {
        sender.send(
            WebhookTarget("https://hooks.example.com/openride/abc", secret = "whsec_test"),
            eventId,
            WebhookEnvelope.TYPE_RIDE_SAVED,
            WebhookPayloads.ride(ride, rider, avgHeartRate = 138),
        )

        val request = sent.single()
        assertEquals("1796654172", request.headers[WebhookSigner.HEADER_TIMESTAMP])
        assertEquals(eventId, request.headers[WebhookSigner.HEADER_DELIVERY])
        assertEquals(
            WebhookSigner.signature("whsec_test", "1796654172", request.body),
            request.headers[WebhookSigner.HEADER_SIGNATURE],
        )
        assertEquals("application/json; charset=utf-8", request.headers["Content-Type"])
    }

    @Test
    fun `no secret, no signature header`() {
        sender.send(WebhookTarget("https://hooks.example.com/x", secret = null), eventId, WebhookEnvelope.TYPE_RIDE_TEST)
        assertNull(sent.single().headers[WebhookSigner.HEADER_SIGNATURE])
    }

    @Test
    fun `missing calories, heart rate, and distance are left out, not sent as null`() {
        sender.send(
            WebhookTarget("https://hooks.example.com/x", secret = null),
            eventId,
            WebhookEnvelope.TYPE_RIDE_SAVED,
            WebhookPayloads.ride(ride.copy(calories = null, distanceMiles = null), rider, avgHeartRate = null),
        )
        val sentRide = Json.parseToJsonElement(sent.single().body).jsonObject["ride"]!!.jsonObject
        assertFalse(sentRide.containsKey("calories"))
        assertFalse(sentRide.containsKey("avgHeartRate"))
        assertFalse(sentRide.containsKey("distanceMeters"))
        assertFalse(sent.single().body.contains("null"))
    }

    @Test
    fun `send test is the envelope alone, typed ride test`() {
        sender.send(WebhookTarget("https://hooks.example.com/x", secret = null), eventId, WebhookEnvelope.TYPE_RIDE_TEST)
        val expected = JsonObject(example().filterKeys { it != "ride" } + ("type" to Json.parseToJsonElement("\"ride.test\"")))
        assertEquals(expected, Json.parseToJsonElement(sent.single().body))
    }

    @Test
    fun `the sender itself refuses plain http to a public address`() {
        val outcome = sender.send(WebhookTarget("http://example.com/hook", secret = null), eventId, WebhookEnvelope.TYPE_RIDE_TEST)
        assertEquals(SendOutcome.NotSent(WebhookUrlRule.PLAIN_HTTP_REFUSED), outcome)
        assertEquals(0, sent.size)
    }
}
