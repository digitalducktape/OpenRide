package dev.digitalducktape.openride.core.backup

import dev.digitalducktape.openride.core.backup.MediaStoreAutoBackupStore.Companion.isOwnBackupName
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaStoreAutoBackupStoreTest {
    private val pkg = "dev.digitalducktape.openride"
    private val base = "openride-autobackup-$pkg"

    @Test
    fun `exact name matches`() = assertTrue(isOwnBackupName("$base.json", pkg))

    @Test
    fun `MediaStore renamed copies match`() {
        assertTrue(isOwnBackupName("$base (1).json", pkg))
        assertTrue(isOwnBackupName("$base (32).json", pkg))
    }

    @Test
    fun `other packages never match`() {
        assertFalse(isOwnBackupName("$base.beta.json", pkg))
        assertFalse(isOwnBackupName("$base.real (1).json", pkg))
        assertFalse(isOwnBackupName("$base.json", "$pkg.beta"))
        assertFalse(isOwnBackupName("$base (2).json", "$pkg.real"))
        assertTrue(isOwnBackupName("$base.real (2).json", "$pkg.real"))
    }

    @Test
    fun `junk names do not match`() {
        assertFalse(isOwnBackupName("$base (abc).json", pkg))
        assertFalse(isOwnBackupName("$base (1).json.tmp", pkg))
        assertFalse(isOwnBackupName("$base(1).json", pkg))
        assertFalse(isOwnBackupName("$base ().json", pkg))
        assertFalse(isOwnBackupName("$base (1)", pkg))
        assertFalse(isOwnBackupName("x$base.json", pkg))
        assertFalse(isOwnBackupName(null, pkg))
    }
}
