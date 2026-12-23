package dev.digitalducktape.openride.core.backup

import android.content.ContentProvider
import android.content.ContentUris
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.MediaStore
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf

/**
 * The automatic backup against a stand-in for Android's Downloads store, which behaves as seen on
 * the bike: files of an earlier install are hidden but keep their names, a taken name becomes
 * "name (N)", and after 31 of those a file can no longer be published at all.
 */
@RunWith(AndroidJUnit4::class)
class AutoBackupStorageTest {
    private lateinit var downloads: FakeDownloads

    /** A new process: nothing is remembered but what is in storage. */
    private fun store() = MediaStoreAutoBackupStore(ApplicationProvider.getApplicationContext())

    @Before
    fun setUp() {
        downloads = Robolectric.buildContentProvider(FakeDownloads::class.java).create(MediaStore.AUTHORITY).get()
    }

    @Test
    fun `every launch overwrites the same file`() {
        repeat(5) { assertTrue(store().write("{\"launch\":$it}")) }
        assertEquals(1, downloads.mine().size)
        assertEquals("{\"launch\":4}", store().readLatest())
    }

    @Test
    fun `after a reinstall it still keeps one file`() {
        store().write("old install")
        downloads.reinstall()
        repeat(40) { assertTrue("launch $it", store().write("launch $it")) }
        assertEquals(1, downloads.mine().size)
        assertEquals("launch 39", store().readLatest())
        assertEquals("the old install's file is left alone", 2, downloads.rows.size)
    }

    @Test
    fun `it recovers when every renamed copy is taken, and clears its unfinished files`() {
        val base = MediaStoreAutoBackupStore.fileNameFor(ApplicationProvider.getApplicationContext<android.content.Context>().packageName).removeSuffix(".json")
        downloads.addOld("$base.json")
        for (n in 1..31) downloads.addOld("$base ($n).json")
        repeat(3) { downloads.addUnfinished("$base.json") }

        repeat(3) { assertTrue("launch $it", store().write("launch $it")) }

        assertEquals("launch 2", store().readLatest())
        assertEquals("one file, nothing unfinished", listOf(false), downloads.mine().map { it.pending })
        assertEquals("the old install's files are left alone", 32, downloads.rows.count { !it.mine })
    }

    @Test
    fun `a failed save leaves nothing behind and keeps the earlier files`() {
        val base = MediaStoreAutoBackupStore.fileNameFor(ApplicationProvider.getApplicationContext<android.content.Context>().packageName).removeSuffix(".json")
        downloads.addUnfinished("$base.json")
        downloads.refusePublishing = true
        assertEquals(false, store().write("never lands"))
        assertEquals("only the file that was there before", 1, downloads.mine().size)
    }
}

class FakeDownloads : ContentProvider() {
    class Row(val id: Long, var name: String, var pending: Boolean, var mine: Boolean, var modified: Long, var content: ByteArray = ByteArray(0))

    val rows = mutableListOf<Row>()
    var refusePublishing = false
    private var clock = 0L

    fun mine() = rows.filter { it.mine }
    fun reinstall() = rows.forEach { it.mine = false }
    fun addOld(name: String) { add(name, pending = false, mine = false) }
    fun addUnfinished(name: String) { add(name, pending = true, mine = true) }

    private fun add(name: String, pending: Boolean, mine: Boolean): Row {
        clock++
        val row = Row(clock, name, pending, mine, clock)
        rows += row
        val uri = ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, row.id)
        // Streams instead of openFile: Robolectric can't close file descriptors on this JDK.
        shadowOf(context!!.contentResolver).apply {
            registerInputStreamSupplier(uri) { row.content.inputStream() }
            registerOutputStreamSupplier(uri) {
                object : ByteArrayOutputStream() {
                    override fun close() {
                        row.content = toByteArray()
                        row.modified = ++clock
                    }
                }
            }
        }
        return row
    }

    private fun row(uri: Uri) = mine().first { it.id == ContentUris.parseId(uri) }

    override fun onCreate() = true
    override fun getType(uri: Uri): String? = null

    override fun query(uri: Uri, projection: Array<String>?, selection: String?, args: Array<String>?, sort: String?): Cursor {
        val withPending = uri.getQueryParameter("includePending") == "1"
        val pattern = args.orEmpty().last()
        val columns = projection!!
        return MatrixCursor(columns).apply {
            mine().filter { withPending || !it.pending }
                .filter { if (pattern.endsWith("%")) it.name.startsWith(pattern.dropLast(1)) else it.name == pattern }
                .sortedByDescending { it.modified }
                .forEach { r ->
                    addRow(columns.map { c ->
                        when (c) {
                            MediaStore.MediaColumns._ID -> r.id
                            MediaStore.MediaColumns.DISPLAY_NAME -> r.name
                            MediaStore.MediaColumns.IS_PENDING -> if (r.pending) 1 else 0
                            else -> error(c)
                        }
                    })
                }
        }
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri {
        val row = add(values!!.getAsString(MediaStore.MediaColumns.DISPLAY_NAME), pending = true, mine = true)
        return ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, row.id)
    }

    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<String>?): Int {
        val row = row(uri)
        val name = values!!.getAsString(MediaStore.MediaColumns.DISPLAY_NAME) ?: row.name
        if (values.getAsInteger(MediaStore.MediaColumns.IS_PENDING) == 0 && row.pending) {
            check(!refusePublishing)
            val taken = rows.filter { !it.pending }.map { it.name }
            val base = name.removeSuffix(".json")
            row.name = (listOf(name) + (1..31).map { "$base ($it).json" }).firstOrNull { it !in taken }
                ?: throw IllegalStateException("Failed to build unique file: $name")
            row.pending = false
        }
        return 1
    }

    override fun delete(uri: Uri, selection: String?, args: Array<String>?): Int =
        if (rows.remove(row(uri))) 1 else 0
}
