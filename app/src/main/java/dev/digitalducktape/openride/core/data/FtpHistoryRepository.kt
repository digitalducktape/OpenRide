package dev.digitalducktape.openride.core.data

import androidx.room.RoomDatabase
import androidx.room.withTransaction
import dev.digitalducktape.openride.core.ride.FtpValidation
import kotlinx.coroutines.flow.Flow

/**
 * Coordinates updates to [Profile.ftp] and the append-only [FtpHistoryEntry] log inside a single
 * transaction so live zones, history, and automatic backups never drift out of sync.
 */
class FtpHistoryRepository(
    private val database: RoomDatabase,
    private val profileDao: ProfileDao,
    private val ftpHistoryDao: FtpHistoryDao,
    private val rideDao: RideDao? = null,
    private val epochMillisProvider: () -> Long = System::currentTimeMillis,
) {
    /** Newest-first FTP history for [profileId]. */
    fun observeHistory(profileId: Long): Flow<List<FtpHistoryEntry>> =
        ftpHistoryDao.observeForProfile(profileId)

    suspend fun getHistory(profileId: Long): List<FtpHistoryEntry> =
        ftpHistoryDao.getForProfile(profileId)

    /** Whether a ride has already been accepted into FTP history. */
    suspend fun isRideApplied(rideId: Long): Boolean = ftpHistoryDao.getForRide(rideId) != null

    /**
     * Atomically creates or updates a profile (re-reading the existing row inside the transaction
     * so concurrent changes such as HR strap pairing aren't clobbered) and logs a `BASELINE` or
     * `MANUAL` FTP history entry whenever the saved FTP differs from the latest history row.
     */
    suspend fun saveProfileWithFtpHistory(
        profileId: Long?,
        buildProfile: (existing: Profile?) -> Profile,
        recordedAtMs: Long = epochMillisProvider(),
    ): Long? = database.withTransaction {
        val existing = if (profileId != null) {
            profileDao.getById(profileId) ?: return@withTransaction null
        } else {
            null
        }
        val target = buildProfile(existing)
        val savedId = if (existing == null) {
            profileDao.insert(target)
        } else {
            profileDao.update(target)
            existing.id
        }
        val newFtp = target.ftp
        if (newFtp != null && FtpValidation.isValid(newFtp)) {
            appendManualIfChanged(savedId, newFtp, recordedAtMs)
        }
        savedId
    }

    /**
     * Records a manual FTP update on [profileId] and updates [Profile.ftp] atomically.
     * Logs a `BASELINE` row if the rider has no history yet, or `MANUAL` if [ftpWatts] differs
     * from the latest history entry.
     */
    suspend fun recordManualFtp(
        profileId: Long,
        ftpWatts: Int,
        recordedAtMs: Long = epochMillisProvider(),
    ): Boolean {
        if (!FtpValidation.isValid(ftpWatts)) return false
        return database.withTransaction {
            val profile = profileDao.getById(profileId) ?: return@withTransaction false
            if (profile.ftp != ftpWatts) {
                profileDao.update(profile.copy(ftp = ftpWatts))
            }
            appendManualIfChanged(profileId, ftpWatts, recordedAtMs)
        }
    }

    /**
     * Applies an FTP derived from a completed ride ([FtpSource.TEST_20] or [FtpSource.ESTIMATE])
     * to [Profile.ftp] and appends one history entry atomically. Idempotent per [rideId].
     */
    suspend fun applyRideFtp(
        profileId: Long,
        rideId: Long,
        ftpWatts: Int,
        source: FtpSource,
        scoredAvgWatts: Int? = null,
        recordedAtMs: Long = epochMillisProvider(),
    ): Boolean {
        require(source == FtpSource.TEST_20 || source == FtpSource.ESTIMATE) {
            "applyRideFtp only accepts TEST_20 or ESTIMATE (got $source)"
        }
        if (!FtpValidation.isValid(ftpWatts)) return false
        return database.withTransaction {
            if (ftpHistoryDao.getForRide(rideId) != null) return@withTransaction false
            val profile = profileDao.getById(profileId) ?: return@withTransaction false
            if (rideDao != null) {
                val ride = rideDao.getById(rideId) ?: return@withTransaction false
                if (ride.profileId != profileId) return@withTransaction false
            }
            profileDao.update(profile.copy(ftp = ftpWatts))
            ftpHistoryDao.insert(
                FtpHistoryEntry(
                    profileId = profileId,
                    recordedAtMs = recordedAtMs,
                    ftpWatts = ftpWatts,
                    source = source,
                    rideId = rideId,
                    scoredAvgWatts = scoredAvgWatts,
                ),
            )
            true
        }
    }

    private suspend fun appendManualIfChanged(profileId: Long, ftpWatts: Int, recordedAtMs: Long): Boolean {
        val existingHistory = ftpHistoryDao.getForProfile(profileId)
        val latest = existingHistory.firstOrNull()
        if (latest != null && latest.ftpWatts == ftpWatts) return false
        val source = if (existingHistory.isEmpty()) FtpSource.BASELINE else FtpSource.MANUAL
        ftpHistoryDao.insert(
            FtpHistoryEntry(
                profileId = profileId,
                recordedAtMs = recordedAtMs,
                ftpWatts = ftpWatts,
                source = source,
            ),
        )
        return true
    }
}
