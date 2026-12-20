package dev.digitalducktape.openride.core.webhook

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dev.digitalducktape.openride.OpenRideApplication
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Makes one attempt at a queued `ride.saved` (#105). WorkManager keeps the queue across the
 * process being killed between rides, waits for a network, and backs off between tries;
 * [WebhookRetry] decides when to stop.
 */
class RideWebhookWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val delivery = PendingDelivery(
            eventId = inputData.getString(KEY_EVENT_ID) ?: return Result.failure(),
            rideUuid = inputData.getString(KEY_RIDE_UUID) ?: return Result.failure(),
            queuedAtMs = inputData.getLong(KEY_QUEUED_AT, 0L),
        )
        val webhook = (applicationContext as OpenRideApplication).appContainer.rideWebhook
        val verdict = withContext(Dispatchers.IO) { webhook.deliver(delivery, attempt = runAttemptCount + 1) }
        return when (verdict) {
            Verdict.RETRY -> Result.retry()
            Verdict.DELIVERED, Verdict.DROPPED -> Result.success()
            Verdict.REJECTED, Verdict.GAVE_UP -> Result.failure()
        }
    }

    companion object {
        internal const val KEY_EVENT_ID = "eventId"
        internal const val KEY_RIDE_UUID = "rideUuid"
        internal const val KEY_QUEUED_AT = "queuedAtMs"
        const val TAG = "ride-webhook"
    }
}

/** [WebhookQueue] on WorkManager: one unique job per ride, so a ride is never queued twice. */
class WorkManagerWebhookQueue(private val context: Context) : WebhookQueue {
    override fun enqueue(delivery: PendingDelivery) {
        val request = OneTimeWorkRequestBuilder<RideWebhookWorker>()
            .setInputData(
                workDataOf(
                    RideWebhookWorker.KEY_EVENT_ID to delivery.eventId,
                    RideWebhookWorker.KEY_RIDE_UUID to delivery.rideUuid,
                    RideWebhookWorker.KEY_QUEUED_AT to delivery.queuedAtMs,
                ),
            )
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, WebhookRetry.BACKOFF_INITIAL_MINUTES, TimeUnit.MINUTES)
            .addTag(RideWebhookWorker.TAG)
            .build()
        WorkManager.getInstance(context)
            .enqueueUniqueWork("${RideWebhookWorker.TAG}-${delivery.rideUuid}", ExistingWorkPolicy.KEEP, request)
    }
}
