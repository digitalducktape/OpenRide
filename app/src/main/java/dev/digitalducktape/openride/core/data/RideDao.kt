package dev.digitalducktape.openride.core.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * Note: the "insert ride + samples in one transaction" requirement (PRD T4 AC) is
 * implemented in [RideRepository] via `RoomDatabase.withTransaction`, not with a
 * `@Transaction`-annotated default-body method here — Room's Kotlin DAO codegen needs
 * `-Xjvm-default` for default interface methods to work reliably with `@Transaction`,
 * which this project doesn't otherwise need, so the transaction boundary lives one layer
 * up instead.
 */
/** One row of [RideDao.observeTakenVideos]: a class and when it was last taken. */
data class TakenVideo(val videoId: String, val lastTakenEpochMs: Long)

@Dao
interface RideDao {
    @Insert
    suspend fun insertRide(ride: Ride): Long

    @Insert
    suspend fun insertSamples(samples: List<RideSample>)

    @Query("SELECT * FROM rides WHERE profileId = :profileId ORDER BY startEpochMs DESC")
    fun observeHistory(profileId: Long): Flow<List<Ride>>

    @Query("SELECT * FROM rides WHERE id = :rideId")
    suspend fun getById(rideId: Long): Ride?

    @Query("SELECT * FROM ride_samples WHERE rideId = :rideId ORDER BY tSec ASC")
    suspend fun getSamples(rideId: Long): List<RideSample>

    /** The ride the webhook queue (#105) holds by [Ride.uuid]; null once the ride is deleted. */
    @Query("SELECT * FROM rides WHERE uuid = :uuid")
    suspend fun getByUuid(uuid: String): Ride?

    /**
     * Mean of this ride's recorded heart-rate samples (#105), or null when it has none: rides
     * without a paired strap record `null`, and a reading of 0 means no contact, so neither counts.
     */
    @Query("SELECT AVG(heartRateBpm) FROM ride_samples WHERE rideId = :rideId AND heartRateBpm > 0")
    suspend fun getAverageHeartRate(rideId: Long): Double?

    /**
     * Deletes one ride (#84). Its samples and game results go with it: both tables reference
     * the ride with `ON DELETE CASCADE`.
     */
    @Query("DELETE FROM rides WHERE id = :rideId")
    suspend fun deleteRide(rideId: Long)

    /** Starts this profile's personal records over: none of the rides it has count toward them any more. */
    @Query("UPDATE rides SET countsForPr = 0 WHERE profileId = :profileId")
    suspend fun resetPrs(profileId: Long)

    /** When each of this profile's rides started: what a history import (#83) already has. */
    @Query("SELECT startEpochMs FROM rides WHERE profileId = :profileId")
    suspend fun getStartTimes(profileId: Long): List<Long>

    /** Total ride count across all profiles — a cheap "did ride data change?" signal for
     *  [dev.digitalducktape.openride.core.backup.AutoBackupManager] (samples only ever change
     *  together with their ride, so ride count covers both). */
    @Query("SELECT COUNT(*) FROM rides")
    fun observeRideCount(): Flow<Int>

    /**
     * Most recent take of each class this profile has finished (v2 "taken" badges). A class ridden
     * before [Ride.classFinished] existed keeps its badge.
     */
    @Query(
        "SELECT videoId, MAX(startEpochMs) AS lastTakenEpochMs FROM rides " +
            "WHERE profileId = :profileId AND videoId IS NOT NULL " +
            "AND (classFinished IS NULL OR classFinished = 1) GROUP BY videoId",
    )
    fun observeTakenVideos(profileId: Long): Flow<List<TakenVideo>>

    /** This profile's rides that finished [videoId] before [beforeEpochMs], newest first. */
    @Query(
        "SELECT * FROM rides WHERE profileId = :profileId AND videoId = :videoId " +
            "AND classFinished = 1 AND startEpochMs < :beforeEpochMs ORDER BY startEpochMs DESC",
    )
    suspend fun getFinishedTakes(profileId: Long, videoId: String, beforeEpochMs: Long): List<Ride>

    // --- Backup & restore (PRD P1-8, T15) ---------------------------------------------------

    @Query("SELECT * FROM rides")
    suspend fun getAllRidesOnce(): List<Ride>

    @Query("SELECT * FROM ride_samples")
    suspend fun getAllSamplesOnce(): List<RideSample>

    /**
     * Bulk-inserts [rides] as-is, preserving each row's existing (non-zero) [Ride.id] — see
     * [ProfileDao.insertAll]'s doc for why this matters for a backup round-trip.
     */
    @Insert
    suspend fun insertRides(rides: List<Ride>)

    @Query("DELETE FROM rides")
    suspend fun deleteAllRides()

    @Query("DELETE FROM ride_samples")
    suspend fun deleteAllSamples()
}
