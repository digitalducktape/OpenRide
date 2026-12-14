package dev.digitalducktape.openride.core.webhook

import android.content.Context
import android.content.SharedPreferences
import java.util.UUID
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate

/** The last request's result for one rider, shown under the setting. [detail] never holds the URL or secret. */
data class WebhookDeliveryResult(
    val atEpochMs: Long,
    val type: String,
    val delivered: Boolean,
    val detail: String,
)

/** One rider's webhook as the settings screen shows it. [target] is null while it's off. */
data class WebhookState(
    val target: WebhookTarget?,
    val lastResult: WebhookDeliveryResult?,
)

/**
 * The ride webhook's settings (#105), per rider and keyed by [dev.digitalducktape.openride.core.data.Profile.uuid],
 * in the app's private `ride_webhook` preferences. Off for every rider until they save an address.
 *
 * Deliberately outside the database: nothing here goes into the JSON backup in shared storage,
 * and `ride_webhook.xml` is excluded from Android's own backup and device transfer
 * (res/xml/backup_rules.xml, data_extraction_rules.xml), so the URL and secret stay on this bike.
 * The per-install id lives here for the same reason: a new install gets a new one.
 */
class WebhookSettingsStore(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun target(riderUuid: String): WebhookTarget? {
        val url = prefs.getString(key(riderUuid, URL), null) ?: return null
        return WebhookTarget(url, prefs.getString(key(riderUuid, SECRET), null))
    }

    fun state(riderUuid: String) = WebhookState(target(riderUuid), lastResult(riderUuid))

    /** [state] now and after every change, including results the delivery worker records. */
    fun observe(riderUuid: String): Flow<WebhookState> = callbackFlow {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, changed ->
            if (changed == null || changed.startsWith("$riderUuid.")) trySend(state(riderUuid))
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        trySend(state(riderUuid))
        awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }.conflate()

    /**
     * Saves [url] (already checked against [WebhookUrlRule]). [secret]: a new secret, `""` to
     * remove it, or null to keep the saved one.
     */
    fun save(riderUuid: String, url: String, secret: String?) {
        prefs.edit().apply {
            putString(key(riderUuid, URL), url.trim())
            when {
                secret == null -> Unit
                secret.isEmpty() -> remove(key(riderUuid, SECRET))
                else -> putString(key(riderUuid, SECRET), secret)
            }
        }.apply()
    }

    /** Turns the webhook off for this rider: forgets the address, the secret and the last result. */
    fun clear(riderUuid: String) {
        prefs.edit().apply {
            listOf(URL, SECRET, LAST_AT, LAST_TYPE, LAST_OK, LAST_DETAIL).forEach { remove(key(riderUuid, it)) }
        }.apply()
    }

    /**
     * Forgets the webhook of every rider not in [riderUuids]: after a restore replaced the
     * profiles, so riders that are gone (or came back with new UUIDs from an older backup) leave
     * no address or secret behind.
     */
    fun retainOnly(riderUuids: Set<String>) {
        val stale = prefs.all.keys
            .filter { it != INSTALL_ID && '.' in it }
            .map { it.substringBefore('.') }
            .filterNot { it in riderUuids }
            .toSet()
        stale.forEach(::clear)
    }

    fun lastResult(riderUuid: String): WebhookDeliveryResult? {
        val at = prefs.getLong(key(riderUuid, LAST_AT), 0L).takeIf { it > 0 } ?: return null
        return WebhookDeliveryResult(
            atEpochMs = at,
            type = prefs.getString(key(riderUuid, LAST_TYPE), null).orEmpty(),
            delivered = prefs.getBoolean(key(riderUuid, LAST_OK), false),
            detail = prefs.getString(key(riderUuid, LAST_DETAIL), null).orEmpty(),
        )
    }

    fun recordResult(riderUuid: String, result: WebhookDeliveryResult) {
        prefs.edit()
            .putLong(key(riderUuid, LAST_AT), result.atEpochMs)
            .putString(key(riderUuid, LAST_TYPE), result.type)
            .putBoolean(key(riderUuid, LAST_OK), result.delivered)
            .putString(key(riderUuid, LAST_DETAIL), result.detail)
            .apply()
    }

    /** A random UUID made the first time it's needed, sent as `source.installId`. */
    @Synchronized
    fun installId(): String = prefs.getString(INSTALL_ID, null)
        ?: UUID.randomUUID().toString().also { prefs.edit().putString(INSTALL_ID, it).apply() }

    private fun key(riderUuid: String, field: String) = "$riderUuid.$field"

    companion object {
        const val PREFS_NAME = "ride_webhook"
        private const val INSTALL_ID = "install_id"
        private const val URL = "url"
        private const val SECRET = "secret"
        private const val LAST_AT = "last_at"
        private const val LAST_TYPE = "last_type"
        private const val LAST_OK = "last_ok"
        private const val LAST_DETAIL = "last_detail"
    }
}
