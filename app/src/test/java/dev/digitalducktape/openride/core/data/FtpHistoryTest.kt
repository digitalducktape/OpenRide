package dev.digitalducktape.openride.core.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.digitalducktape.openride.core.backup.BackupRepository
import dev.digitalducktape.openride.core.backup.BackupSnapshot
import dev.digitalducktape.openride.core.backup.FtpHistoryBackup
import dev.digitalducktape.openride.core.backup.ProfileBackup
import dev.digitalducktape.openride.core.ride.PowerZone
import dev.digitalducktape.openride.ui.profile.FtpHistoryFormatter
import java.time.ZoneOffset
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FtpHistoryTest {
    @get:Rule val database = InMemoryDatabaseRule()

    @Test
    fun `manual edits log baseline first, then manual, and skip identical no-op saves`() = runTest {
        var now = 1_700_000_000_000L
        val repo = FtpHistoryRepository(database.db, database.db.profileDao(), database.db.ftpHistoryDao()) { now }
        val profileId = ProfileRepository(database.db.profileDao()).createProfile(
            Profile(name = "Sam", avatarEmoji = "🚴", avatarColor = 0xFF00AAFF.toInt(), weightKg = 75.0, ftp = null),
        )

        assertTrue(repo.recordManualFtp(profileId, 200))
        assertEquals(200, database.db.profileDao().getById(profileId)?.ftp)
        assertEquals(listOf(FtpSource.BASELINE), repo.getHistory(profileId).map { it.source })

        // Same value again is a no-op.
        now += 60_000
        assertFalse(repo.recordManualFtp(profileId, 200))
        assertEquals(1, repo.getHistory(profileId).size)

        // New manual value updates Profile.ftp and appends MANUAL.
        now += 86_400_000
        assertTrue(repo.recordManualFtp(profileId, 215))
        assertEquals(215, database.db.profileDao().getById(profileId)?.ftp)
        val history = repo.getHistory(profileId)
        assertEquals(listOf(215, 200), history.map { it.ftpWatts })
        assertEquals(listOf(FtpSource.MANUAL, FtpSource.BASELINE), history.map { it.source })
    }

    @Test
    fun `applyRideFtp is idempotent per ride and deleting the ride keeps history with null rideId`() = runTest {
        val db = database.db
        val profileId = ProfileRepository(db.profileDao()).createProfile(
            Profile(name = "Sam", avatarEmoji = "🚴", avatarColor = 0xFF00AAFF.toInt(), weightKg = 75.0, ftp = 200),
        )
        val rideRepo = RideRepository(db, db.rideDao(), db.gameResultDao(), db.ftpHistoryDao())
        val ftpRepo = FtpHistoryRepository(db, db.profileDao(), db.ftpHistoryDao()) { 1_710_000_000_000L }

        val rideId = rideRepo.saveRide(
            Ride(
                profileId = profileId,
                startEpochMs = 1_710_000_000_000L,
                durationSec = 2340,
                avgCadence = 88,
                maxCadence = 102,
                avgPower = 210,
                maxPower = 260,
                avgResistance = 45,
                outputKj = 491.4,
                calories = 472,
                ftpTestScoredAvgWatts = 230,
                ftpTestStatus = FtpTestStatus.VALID,
            ),
            emptyList(),
        )

        assertTrue(ftpRepo.applyRideFtp(profileId, rideId, 219, FtpSource.TEST_20, scoredAvgWatts = 230))
        // Second tap on same ride is idempotent.
        assertFalse(ftpRepo.applyRideFtp(profileId, rideId, 219, FtpSource.TEST_20, scoredAvgWatts = 230))
        assertEquals(219, db.profileDao().getById(profileId)?.ftp)
        assertEquals(1, ftpRepo.getHistory(profileId).size)
        assertEquals(rideId, ftpRepo.getHistory(profileId).single().rideId)

        // Deleting the ride detaches rideId but keeps the history entry.
        rideRepo.deleteRide(rideId)
        val afterDelete = ftpRepo.getHistory(profileId)
        assertEquals(1, afterDelete.size)
        assertNull(afterDelete.single().rideId)
        assertEquals(219, afterDelete.single().ftpWatts)
    }

    @Test
    fun `backup and restore preserves ftp_history and rides ftp test columns`() = runTest {
        val db = database.db
        val profileId = ProfileRepository(db.profileDao()).createProfile(
            Profile(name = "Sam", avatarEmoji = "🚴", avatarColor = 0xFF00AAFF.toInt(), weightKg = 75.0, ftp = 210),
        )
        val rideRepo = RideRepository(db, db.rideDao(), db.gameResultDao(), db.ftpHistoryDao())
        val ftpRepo = FtpHistoryRepository(db, db.profileDao(), db.ftpHistoryDao()) { 1_710_000_000_000L }
        val rideId = rideRepo.saveRide(
            Ride(
                profileId = profileId, startEpochMs = 1_710_000_000_000L, durationSec = 2340,
                avgCadence = 88, maxCadence = 100, avgPower = 200, maxPower = 250, avgResistance = 44,
                outputKj = 468.0, calories = 450, ftpTestScoredAvgWatts = 221, ftpTestStatus = FtpTestStatus.VALID,
            ),
            emptyList(),
        )
        ftpRepo.applyRideFtp(profileId, rideId, 210, FtpSource.TEST_20, scoredAvgWatts = 221)

        val backupRepo = BackupRepository(db, db.profileDao(), db.rideDao(), null, db.gameResultDao(), db.ftpHistoryDao())
        val json = backupRepo.exportJson()
        val parsed = backupRepo.parse(json)
        backupRepo.restore(parsed)

        val restoredRide = db.rideDao().getById(rideId)!!
        assertEquals(221, restoredRide.ftpTestScoredAvgWatts)
        assertEquals(FtpTestStatus.VALID, restoredRide.ftpTestStatus)
        val restoredHistory = db.ftpHistoryDao().getForProfile(profileId)
        assertEquals(1, restoredHistory.size)
        assertEquals(210, restoredHistory.single().ftpWatts)
        assertEquals(FtpSource.TEST_20, restoredHistory.single().source)
        assertEquals(rideId, restoredHistory.single().rideId)
    }

    @Test
    fun `power zone ranges partition all wattages cleanly and agree with PowerZone forPower across FTPs 10 to 600`() {
        for (ftp in listOf(10, 20, 50, 123, 200, 255, 317, 450, 600)) {
            val ranges = PowerZone.rangesFor(ftp)
            assertEquals(7, ranges.size)
            for (watts in 0..1_200) {
                val expected = PowerZone.forPower(watts, ftp)
                val matched = ranges.filter { r -> watts >= r.minWatts && (r.maxWatts == null || watts <= r.maxWatts) }
                assertEquals("FTP $ftp, watts $watts should match one zone", 1, matched.size)
                assertEquals("FTP $ftp, watts $watts zone mismatch", expected, matched.single().zone)
            }
        }
        assertEquals(emptyList<Any>(), PowerZone.rangesFor(0))
        assertEquals(emptyList<Any>(), PowerZone.rangesFor(5))
        assertEquals(emptyList<Any>(), PowerZone.rangesFor(-50))
    }

    @Test
    fun `restore drops orphaned ftp_history rows safely and seeds baseline for older backups`() = runTest {
        val db = database.db
        val backupRepo = BackupRepository(db, db.profileDao(), db.rideDao(), null, db.gameResultDao(), db.ftpHistoryDao()) { 1_730_000_000_000L }

        // Orphaned profileId=999 must not crash the restore transaction.
        val withOrphan = BackupSnapshot(
            exportedAtEpochMs = 1_730_000_000_000L,
            profiles = listOf(ProfileBackup(1, "Sam", "🚴", 0, 75.0, 210, uuid = "p1")),
            rides = emptyList(),
            samples = emptyList(),
            ftpHistory = listOf(
                FtpHistoryBackup(1, 1, 1_720_000_000_000L, 210, "TEST_20"),
                FtpHistoryBackup(2, 999, 1_720_000_000_000L, 300, "MANUAL"),
            ),
        )
        backupRepo.restore(withOrphan)
        assertEquals(1, db.ftpHistoryDao().getForProfile(1).size)

        // Older backup with empty ftpHistory seeds a BASELINE row for profiles with ftp > 0.
        val olderBackup = BackupSnapshot(
            exportedAtEpochMs = 1_730_000_000_000L,
            profiles = listOf(
                ProfileBackup(1, "Sam", "🚴", 0, 75.0, 215, uuid = "p1"),
                ProfileBackup(2, "Alex", "⚡", 0, null, null, uuid = "p2"),
            ),
            rides = emptyList(),
            samples = emptyList(),
            ftpHistory = emptyList(),
        )
        backupRepo.restore(olderBackup)
        val samSeeded = db.ftpHistoryDao().getForProfile(1)
        assertEquals(1, samSeeded.size)
        assertEquals(FtpSource.BASELINE, samSeeded.single().source)
        assertEquals(215, samSeeded.single().ftpWatts)
        assertEquals(emptyList<FtpHistoryEntry>(), db.ftpHistoryDao().getForProfile(2))
    }

    @Test
    fun `formatter renders baseline label, deltas, and constructive trend`() {
        val entries = listOf(
            FtpHistoryEntry(2, 1, 1_715_000_000_000L, 214, FtpSource.TEST_20, 99, 225),
            FtpHistoryEntry(1, 1, 1_710_000_000_000L, 200, FtpSource.BASELINE),
        )
        val rows = FtpHistoryFormatter.mapRows(entries, ZoneOffset.UTC)
        assertEquals(14, rows[0].deltaWatts)
        assertNull(rows[1].deltaWatts)
        assertEquals("Mar 9, 2024", rows[1].dateLabel)
        assertEquals("Starting FTP", rows[1].sourceLabel)
        assertEquals("Before first test", FtpHistoryFormatter.formatDate(0L, FtpSource.BASELINE, ZoneOffset.UTC))
        assertTrue(FtpHistoryFormatter.trendLabel(entries, ZoneOffset.UTC)!!.startsWith("+14 W since starting"))
        assertEquals("2.85 W/kg", FtpHistoryFormatter.wattsPerKg(214, 75.0))
    }
}
