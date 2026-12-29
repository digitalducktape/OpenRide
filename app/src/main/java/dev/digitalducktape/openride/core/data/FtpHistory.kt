package dev.digitalducktape.openride.core.data

import android.util.Log
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.TypeConverter
import kotlinx.coroutines.flow.Flow

/** How an [FtpHistoryEntry] was recorded. Never rename constants — stored by [name] in Room. */
enum class FtpSource {
    /** Accepted result from a guided 20-minute FTP test. */
    TEST_20,
    /** Rider-typed manual FTP update. */
    MANUAL,
    /** Accepted passive 20-minute estimate from a normal ride summary. */
    ESTIMATE,
    /** Initial FTP already on the profile before history tracking began. */
    BASELINE,
}

/** Outcome of a guided FTP test ride. Never rename constants — stored by [name] in Room. */
enum class FtpTestStatus {
    /** Completed the full scored 20-minute block within pause and sensor-coverage rules. */
    VALID,
    /** Cumulative manual pauses inside the scored block exceeded the allowed budget. */
    PAUSED_TOO_LONG,
    /** Ride ended before the scored block finished. */
    ENDED_EARLY,
    /** Bike sensor coverage during the scored block fell below the required threshold. */
    SENSOR_DROPOUT,
}

/** Room type converters for [FtpSource] and [FtpTestStatus], logging unknown values safely. */
class FtpTypeConverters {
    @TypeConverter
    fun fromFtpSource(source: FtpSource): String = source.name

    @TypeConverter
    fun toFtpSource(raw: String): FtpSource =
        FtpSource.entries.firstOrNull { it.name == raw } ?: run {
            Log.w("FtpTypeConverters", "Unknown FtpSource '$raw'; falling back to MANUAL")
            FtpSource.MANUAL
        }

    @TypeConverter
    fun fromFtpTestStatus(status: FtpTestStatus?): String? = status?.name

    @TypeConverter
    fun toFtpTestStatus(raw: String?): FtpTestStatus? =
        raw?.let { name ->
            FtpTestStatus.entries.firstOrNull { it.name == name } ?: run {
                Log.w("FtpTypeConverters", "Unknown FtpTestStatus '$name'; treating as null")
                null
            }
        }
}

/**
 * Append-only log of FTP values that have driven a rider's power zones ([Profile.ftp] remains
 * the single live source of truth).
 *
 * `rideId` has a real `ON DELETE SET NULL` foreign key to `rides(id)` and a unique index (SQLite
 * allows multiple `NULL`s), guaranteeing at most one history row per ride while keeping the entry
 * intact if the underlying ride is deleted from any code path.
 */
@Entity(
    tableName = "ftp_history",
    foreignKeys = [
        ForeignKey(
            entity = Profile::class,
            parentColumns = ["id"],
            childColumns = ["profileId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = Ride::class,
            parentColumns = ["id"],
            childColumns = ["rideId"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [Index("profileId"), Index(value = ["rideId"], unique = true)],
)
data class FtpHistoryEntry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val profileId: Long,
    val recordedAtMs: Long,
    val ftpWatts: Int,
    val source: FtpSource,
    val rideId: Long? = null,
    val scoredAvgWatts: Int? = null,
)

@Dao
interface FtpHistoryDao {
    @Query("SELECT * FROM ftp_history WHERE profileId = :profileId ORDER BY recordedAtMs DESC, id DESC")
    fun observeForProfile(profileId: Long): Flow<List<FtpHistoryEntry>>

    @Query("SELECT COUNT(*) FROM ftp_history")
    fun observeCount(): Flow<Int>

    @Query("SELECT * FROM ftp_history WHERE profileId = :profileId ORDER BY recordedAtMs DESC, id DESC")
    suspend fun getForProfile(profileId: Long): List<FtpHistoryEntry>

    @Query("SELECT * FROM ftp_history ORDER BY recordedAtMs ASC, id ASC")
    suspend fun getAllOnce(): List<FtpHistoryEntry>

    @Query("SELECT * FROM ftp_history WHERE rideId = :rideId LIMIT 1")
    suspend fun getForRide(rideId: Long): FtpHistoryEntry?

    @Insert
    suspend fun insert(entry: FtpHistoryEntry): Long

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAll(entries: List<FtpHistoryEntry>)

    @Query("UPDATE ftp_history SET rideId = NULL WHERE rideId = :rideId")
    suspend fun detachRide(rideId: Long)

    @Query("DELETE FROM ftp_history")
    suspend fun deleteAll()
}
