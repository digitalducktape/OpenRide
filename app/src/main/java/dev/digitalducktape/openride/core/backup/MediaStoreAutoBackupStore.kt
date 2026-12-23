package dev.digitalducktape.openride.core.backup

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.MediaStore

/**
 * [AutoBackupStore] backed by shared storage: `Download/OpenRide/` via
 * [MediaStore.Downloads] (the scoped-storage-sanctioned way to write there on the tablet's
 * Android 10/11 — no storage permission needed for the app's own files). MediaStore.Downloads
 * and RELATIVE_PATH/IS_PENDING all arrived in API 29, so this works on the oldest firmware
 * the app supports.
 *
 * Downloads is deliberately chosen over the app's private dirs because it survives an
 * uninstall (feedback: "no data loss when the app is updated"). Two recovery paths:
 *
 * - Same install (the database went missing, in-place update gone wrong): [readLatest] finds
 *   the file through MediaStore and [AutoBackupManager] restores silently on launch.
 * - Full uninstall/reinstall, or the app's data cleared in Android's settings: MediaStore
 *   ownership of the old row is severed, so [readLatest] comes back empty — but the file
 *   itself is still sitting in Downloads, where the Profile tab's existing "Restore from file" picker (SAF) can open it.
 *
 * The file name carries the package id ([fileNameFor]) because MediaStore scopes Downloads
 * queries to the *owning* app: the mock and `.real` sensor builds coexist on the tablet, and
 * with one shared name the second one can neither see nor overwrite the first's file — it
 * silently gets `openride-autobackup (1).json` instead, so the backups become
 * indistinguishable from each other. One file per package keeps each build's history its own
 * and still stable across that package's reinstalls.
 *
 * Renamed copies: after a reinstall the previous install's row is hidden from us, so inserting
 * the canonical name makes MediaStore auto-rename ours to `<base> (1).json`. An exact-name
 * lookup would then never find our own row again and every launch would insert another copy
 * ((2), (3), ...). [findExisting] therefore also accepts `<base> (N).json` (see
 * [isOwnBackupName]) and picks the most recently modified, so writes overwrite that row and
 * [readLatest] can restore from it.
 *
 * Running out of names: MediaStore gives up after 31 renamed copies, and publishing then throws,
 * for good. Every save left a hidden unfinished file instead of a backup (seen on a bike:
 * 493 of them, 242 MB). A new file that can't have the usual name gets the time as its number,
 * a failed save removes its own file, and a good one clears our earlier unfinished files.
 */
class MediaStoreAutoBackupStore(context: Context) : AutoBackupStore {
    private val resolver = context.applicationContext.contentResolver
    private val packageName = context.applicationContext.packageName
    private val fileName = fileNameFor(packageName)

    override fun write(json: String): Boolean {
        val existing = runCatching { findExisting() }.getOrNull()
        val uri = existing ?: runCatching { insertNew() }.getOrNull() ?: return false
        val saved = runCatching {
            resolver.openOutputStream(uri, "wt")!!.use { it.write(json.toByteArray(Charsets.UTF_8)) }
            // Unconditional: cheap, and correct for both fresh rows and overwrites (already 0).
            publish(uri)
        }.isSuccess
        when {
            saved -> runCatching { deleteUnfinished() }
            existing == null -> runCatching { resolver.delete(uri, null, null) }
        }
        return saved
    }

    /** Clears IS_PENDING, under a name no other copy has if the usual ones are all taken. */
    private fun publish(uri: Uri) {
        val done = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
        try {
            resolver.update(uri, done, null, null)
        } catch (_: RuntimeException) {
            done.put(MediaStore.Downloads.DISPLAY_NAME, numberedName(System.currentTimeMillis() / 1000))
            resolver.update(uri, done, null, null)
        }
    }

    private fun numberedName(n: Long) = "${fileName.removeSuffix(".json")} ($n).json"

    /** Files of ours that never got published. Hidden from the rider, and useless to them. */
    private fun deleteUnfinished() {
        @Suppress("DEPRECATION") // The replacement needs API 30; the Bike+ is on 29.
        val all = MediaStore.setIncludePending(MediaStore.Downloads.EXTERNAL_CONTENT_URI)
        ownFiles(all).filter { it.pending }.forEach { resolver.delete(it.uri, null, null) }
    }

    override fun readLatest(): String? = runCatching {
        findExisting()?.let { uri ->
            resolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
        }
    }.getOrNull()

    /** The published backup to overwrite or restore from: the newest, whatever its number. */
    private fun findExisting(): Uri? =
        ownFiles(MediaStore.Downloads.EXTERNAL_CONTENT_URI).firstOrNull { !it.pending }?.uri

    private class OwnFile(val uri: Uri, val pending: Boolean)

    /**
     * This install's backup rows in [collection], newest first: the exact [fileName] or a
     * `name (N).json` variant. Names are post-filtered with [isOwnBackupName] so a sibling
     * package's file can never match.
     */
    private fun ownFiles(collection: Uri): List<OwnFile> = resolver.query(
        collection,
        arrayOf(MediaStore.Downloads._ID, MediaStore.Downloads.DISPLAY_NAME, MediaStore.Downloads.IS_PENDING),
        "${MediaStore.Downloads.RELATIVE_PATH} = ? AND ${MediaStore.Downloads.DISPLAY_NAME} LIKE ?",
        arrayOf(RELATIVE_PATH, "${fileName.removeSuffix(".json")}%"),
        "${MediaStore.Downloads.DATE_MODIFIED} DESC, ${MediaStore.Downloads._ID} DESC",
    )?.use { cursor ->
        buildList {
            while (cursor.moveToNext()) {
                if (isOwnBackupName(cursor.getString(1), packageName)) {
                    add(OwnFile(ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cursor.getLong(0)), cursor.getInt(2) == 1))
                }
            }
        }
    }.orEmpty()

    private fun insertNew(): Uri? = resolver.insert(
        MediaStore.Downloads.EXTERNAL_CONTENT_URI,
        ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, fileName)
            put(MediaStore.Downloads.MIME_TYPE, "application/json")
            put(MediaStore.Downloads.RELATIVE_PATH, RELATIVE_PATH)
            put(MediaStore.Downloads.IS_PENDING, 1)
        },
    )

    companion object {
        const val RELATIVE_PATH = "Download/OpenRide/"

        /** Backup file name for [packageName] — see the class doc for why it's namespaced. */
        fun fileNameFor(packageName: String) = "openride-autobackup-$packageName.json"

        /**
         * True if [name] is [packageName]'s backup: the exact [fileNameFor] or MediaStore's
         * `<base> (<digits>).json` rename. Strict full match, so `<pkg>.beta` never matches `<pkg>`.
         */
        fun isOwnBackupName(name: String?, packageName: String): Boolean {
            if (name == null) return false
            val base = Regex.escape(fileNameFor(packageName).removeSuffix(".json"))
            return Regex("$base( \\(\\d+\\))?\\.json").matches(name)
        }
    }
}
