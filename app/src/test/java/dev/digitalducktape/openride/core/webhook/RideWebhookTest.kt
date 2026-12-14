package dev.digitalducktape.openride.core.webhook

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.digitalducktape.openride.core.data.InMemoryDatabaseRule
import dev.digitalducktape.openride.core.data.Profile
import dev.digitalducktape.openride.core.data.Ride
import dev.digitalducktape.openride.core.data.RideRepository
import dev.digitalducktape.openride.core.data.RideSample
import dev.digitalducktape.openride.core.telemetry.RecordingTelemetry
import dev.digitalducktape.openride.core.telemetry.WebhookDelivery
import dev.digitalducktape.openride.core.telemetry.WebhookDeliveryOutcome
import dev.digitalducktape.openride.core.telemetry.WebhookResult
import dev.digitalducktape.openride.core.telemetry.WebhookTest
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Queuing on save, one delivery attempt, and Send test, against a real (in-memory) database. */
@RunWith(AndroidJUnit4::class)
class RideWebhookTest {
    @get:Rule val database = InMemoryDatabaseRule()
    private val db get() = database.db

    private val settings = WebhookSettingsStore(ApplicationProvider.getApplicationContext())
    private val queued = mutableListOf<PendingDelivery>()
    private val bodies = mutableListOf<String>()
    private var status = 204
    private var now = 1_796_654_172_345L
    private val telemetry = RecordingTelemetry()
    private lateinit var webhook: RideWebhook
    private lateinit var rider: Profile

    @Before
    fun setUp() = runTest {
        val sender = WebhookSender(
            transport = { _, _, body -> bodies += body.toString(Charsets.UTF_8); status },
            appVersion = "test",
            installId = settings::installId,
            clock = { now },
        )
        webhook = RideWebhook(settings, db.rideDao(), db.profileDao(), sender, queued::add, clock = { now }, newEventId = { "event-1" }, telemetry = telemetry)
        val id = db.profileDao().insert(Profile(name = "Alex", avatarEmoji = "🚴", avatarColor = 0, weightKg = null, ftp = null))
        rider = db.profileDao().getById(id)!!
    }

    private suspend fun saveRide(heartRates: List<Int?> = listOf(null, null)): Ride {
        val ride = Ride(
            profileId = rider.id, startEpochMs = 1_796_652_300_000L, durationSec = heartRates.size, avgCadence = 80,
            maxCadence = 90, avgPower = 150, maxPower = 200, avgResistance = 40, outputKj = 0.3, calories = null,
        )
        val samples = heartRates.mapIndexed { t, hr -> RideSample(0, t, 80, 40, 150, hr) }
        val id = RideRepository(db, db.rideDao()).saveRide(ride, samples)
        return ride.copy(id = id)
    }

    private fun turnOn() = settings.save(rider.uuid, "http://192.168.0.10:8080/openride", "s3cret")

    @Test
    fun `nothing is queued while the rider has no webhook`() = runTest {
        settings.clear(rider.uuid)
        webhook.onRideSaved(saveRide())
        assertTrue(queued.isEmpty())
    }

    @Test
    fun `a saved ride is queued once the rider turned the webhook on`() = runTest {
        turnOn()
        val ride = saveRide()
        webhook.onRideSaved(ride)
        assertEquals(listOf(PendingDelivery("event-1", ride.uuid, now)), queued)
    }

    @Test
    fun `delivers the ride with the rider's ids and the average heart rate of its samples`() = runTest {
        turnOn()
        val ride = saveRide(heartRates = listOf(null, 130, 141, 0))
        val verdict = webhook.deliver(PendingDelivery("event-1", ride.uuid, now), attempt = 1)

        assertEquals(Verdict.DELIVERED, verdict)
        val sent = Json.parseToJsonElement(bodies.single()).jsonObject
        assertEquals("ride.saved", sent["type"]!!.jsonPrimitive.content)
        val sentRide = sent["ride"]!!.jsonObject
        assertEquals(ride.uuid, sentRide["id"]!!.jsonPrimitive.content)
        assertEquals(rider.uuid, sentRide["riderId"]!!.jsonPrimitive.content)
        assertEquals(136, sentRide["avgHeartRate"]!!.jsonPrimitive.int) // (130 + 141) / 2, ignoring null and 0
        assertEquals("Delivered (HTTP 204)", settings.lastResult(rider.uuid)?.detail)
    }

    @Test
    fun `a ride without heart rate sends no avgHeartRate`() = runTest {
        turnOn()
        val ride = saveRide()
        webhook.deliver(PendingDelivery("event-1", ride.uuid, now), attempt = 1)
        assertFalse(Json.parseToJsonElement(bodies.single()).jsonObject["ride"]!!.jsonObject.containsKey("avgHeartRate"))
    }

    @Test
    fun `a ride deleted before delivery is dropped quietly`() = runTest {
        turnOn()
        val ride = saveRide()
        db.rideDao().deleteRide(ride.id)
        assertEquals(Verdict.DROPPED, webhook.deliver(PendingDelivery("event-1", ride.uuid, now), attempt = 1))
        assertTrue(bodies.isEmpty())
        assertNull(settings.lastResult(rider.uuid))
    }

    @Test
    fun `a webhook turned off before delivery is dropped quietly`() = runTest {
        turnOn()
        val ride = saveRide()
        settings.clear(rider.uuid)
        assertEquals(Verdict.DROPPED, webhook.deliver(PendingDelivery("event-1", ride.uuid, now), attempt = 1))
        assertTrue(bodies.isEmpty())
    }

    @Test
    fun `a 5xx is retried with the same event id, and the result says so`() = runTest {
        turnOn()
        val ride = saveRide()
        status = 503
        val delivery = PendingDelivery("event-1", ride.uuid, now)
        assertEquals(Verdict.RETRY, webhook.deliver(delivery, attempt = 1))
        status = 200
        assertEquals(Verdict.DELIVERED, webhook.deliver(delivery, attempt = 2))
        val ids = bodies.map { Json.parseToJsonElement(it).jsonObject["id"]!!.jsonPrimitive.content }
        assertEquals(listOf("event-1", "event-1"), ids)
    }

    @Test
    fun `a 4xx stops and records the status`() = runTest {
        turnOn()
        status = 404
        assertEquals(Verdict.REJECTED, webhook.deliver(PendingDelivery("event-1", saveRide().uuid, now), attempt = 1))
        val result = settings.lastResult(rider.uuid)!!
        assertFalse(result.delivered)
        assertEquals("HTTP 404 from the server. Not retried", result.detail)
    }

    @Test
    fun `send test posts a ride test and records it`() {
        turnOn()
        val result = webhook.sendTest(rider.uuid)
        assertTrue(result.delivered)
        assertEquals("ride.test", Json.parseToJsonElement(bodies.single()).jsonObject["type"]!!.jsonPrimitive.content)
        assertEquals(result, settings.lastResult(rider.uuid))
    }

    @Test
    fun `the secret stays out of everything a rider or a log sees`() {
        turnOn()
        status = 500
        webhook.sendTest(rider.uuid)
        assertFalse(settings.lastResult(rider.uuid)!!.detail.contains("s3cret"))
        assertFalse(bodies.single().contains("s3cret"))
    }

    @Test
    fun `webhook_delivery is sent once, on the final verdict, never per retry`() = runTest {
        turnOn()
        val delivery = PendingDelivery("event-1", saveRide().uuid, now)
        status = 503
        webhook.deliver(delivery, attempt = 1)
        assertTrue(telemetry.events.isEmpty())
        webhook.deliver(delivery, attempt = WebhookRetry.MAX_ATTEMPTS)
        assertEquals(listOf(WebhookDelivery(WebhookDeliveryOutcome.GAVE_UP, WebhookResult.HTTP_5XX)), telemetry.events)
    }

    @Test
    fun `webhook_delivery reports delivered without a reason, and rejected with one`() = runTest {
        turnOn()
        webhook.deliver(PendingDelivery("event-1", saveRide().uuid, now), attempt = 1)
        status = 410
        webhook.deliver(PendingDelivery("event-2", saveRide().uuid, now), attempt = 1)
        assertEquals(
            listOf(
                WebhookDelivery(WebhookDeliveryOutcome.DELIVERED, reason = null),
                WebhookDelivery(WebhookDeliveryOutcome.REJECTED, WebhookResult.HTTP_4XX),
            ),
            telemetry.events,
        )
    }

    @Test
    fun `a dropped ride sends no telemetry`() = runTest {
        turnOn()
        val ride = saveRide()
        db.rideDao().deleteRide(ride.id)
        webhook.deliver(PendingDelivery("event-1", ride.uuid, now), attempt = 1)
        assertTrue(telemetry.events.isEmpty())
    }

    @Test
    fun `send test reports its bucketed result`() {
        turnOn()
        status = 429
        webhook.sendTest(rider.uuid)
        assertEquals(listOf(WebhookTest(WebhookResult.HTTP_4XX)), telemetry.events)
    }

    @Test
    fun `outcomes map to the telemetry buckets`() {
        fun net(kind: SendOutcome.NetworkError.Kind) = SendOutcome.NetworkError(kind, "x").telemetryResult()
        assertEquals(WebhookResult.DELIVERED, SendOutcome.Http(204).telemetryResult())
        assertEquals(WebhookResult.HTTP_4XX, SendOutcome.Http(302).telemetryResult())
        assertEquals(WebhookResult.HTTP_5XX, SendOutcome.Http(502).telemetryResult())
        assertEquals(WebhookResult.TIMEOUT, net(SendOutcome.NetworkError.Kind.TIMEOUT))
        assertEquals(WebhookResult.UNKNOWN_HOST, net(SendOutcome.NetworkError.Kind.UNKNOWN_HOST))
        assertEquals(WebhookResult.TLS, net(SendOutcome.NetworkError.Kind.TLS))
        assertEquals(WebhookResult.CONNECTION, net(SendOutcome.NetworkError.Kind.CONNECTION))
        assertEquals(WebhookResult.CONNECTION, net(SendOutcome.NetworkError.Kind.OTHER))
        assertEquals(WebhookResult.REFUSED, SendOutcome.NotSent("x").telemetryResult())
    }

    @Test
    fun `a name outside the home network is not sent, not retried, and says what to do`() = runTest {
        val sender = WebhookSender(
            transport = { uri, _, _ -> throw NotOnHomeNetworkException(uri.host) },
            appVersion = "test",
            installId = settings::installId,
        )
        val outcome = sender.send(WebhookTarget("http://umbrel:8080/hook", null), "event-1", WebhookEnvelope.TYPE_RIDE_TEST)
        assertEquals(SendOutcome.NotSent("umbrel isn't on your home network. Use https:// or its IP address."), outcome)
        assertEquals(Verdict.REJECTED, WebhookRetry.verdict(outcome, attempt = 1, queuedAtMs = now, nowMs = now))
    }

    @Test
    fun `retainOnly forgets the webhooks of riders that are gone and keeps the rest`() {
        turnOn()
        settings.save("gone-rider", "https://example.com/hook", "x")
        settings.recordResult("gone-rider", WebhookDeliveryResult(1L, "ride.test", true, "ok"))
        val installId = settings.installId()

        settings.retainOnly(setOf(rider.uuid))

        assertNull(settings.target("gone-rider"))
        assertNull(settings.lastResult("gone-rider"))
        assertEquals("http://192.168.0.10:8080/openride", settings.target(rider.uuid)?.url)
        assertEquals(installId, settings.installId())
    }
}
