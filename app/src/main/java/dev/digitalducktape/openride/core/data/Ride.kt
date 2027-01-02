package dev.digitalducktape.openride.core.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.UUID

/**
 * A completed (or in-progress-being-saved) ride's aggregate summary, scoped to the profile
 * that rode it. The full per-second series lives in [RideSample] rows sharing this ride's
 * [id] — required for later FIT/TCX export and ride graphs (PRD P0-5) without having to
 * re-derive it from aggregates alone.
 *
 * @param outputKj total mechanical output in kilojoules (Σ power over the ride / 1000)
 * @param calories estimated calorie burn; null when it can't be estimated
 * @param videoId the YouTube video this ride played in the in-app class player (v2), or
 *   `null` for a plain Quick Start ride. Drives the Classes tab's "taken on …" badges.
 *   Added in schema version 3 ([MIGRATION_2_3]).
 * @param gamePlan the mini-games session plan this ride recorded (#35), e.g.
 *   `just-ride:demo:minutes:20` or `circuit-20`, or `null` for any other ride. Its per-segment
 *   results are [GameResult] rows. Added in schema version 6 ([MIGRATION_5_6]).
 * @param uuid this ride's stable identity (#105). [id] counts up per database and starts over
 *   after a reinstall, so anything outside the app (the ride webhook's `ride.id`, a backup's
 *   restore) uses this instead. Added in schema version 9 ([MIGRATION_8_9]).
 * @param maxHeartRateBpm snapshot of the rider's effective max HR when this ride was recorded, so
 *   future profile edits or birthdays do not rewrite historical HR zone summaries. `null` for
 *   rides recorded before schema version 10 ([MIGRATION_9_10]) or without max HR configured.
 * @param classTitle the class's name when it was ridden, kept here because the catalog moves on.
 *   This and the class columns below were added in schema version 11 ([MIGRATION_10_11]); all are
 *   `null` for a ride without a class, and for classes ridden before then.
 * @param classCreator who the class was listed under.
 * @param classLengthSec the class's own length, unlike [durationSec], which is the time ridden.
 * @param classFinished whether the rider got to the end of the class; `null` means nobody knows.
 * @param classOutputKj output within the class's length, so that riding on afterwards doesn't make
 *   one take of a class look better than another.
 *   A Just Ride with a time to ride has the last three as well, for that time; its length only if it is
 *   one that classes have.
 * @param goalSec the time the rider set out to ride, and [goalKj] the output: at most one of them.
 *   Added in schema version 13 ([MIGRATION_12_13]); `null` without a goal, and for rides before then.
 * @param countsForPr whether this ride can be a personal record; cleared for good on every ride the
 *   rider has when they reset their PRs. Added in schema version 14 ([MIGRATION_13_14]).
 * @param distanceMiles total distance ridden in miles, matching the live counter. Added in schema
 *   version 15 ([MIGRATION_14_15]); backfilled from samples for existing rides, `null` when
 *   unknown (such as an earlier import without distance or samples).
 */
@Entity(
    tableName = "rides",
    foreignKeys = [
        ForeignKey(
            entity = Profile::class,
            parentColumns = ["id"],
            childColumns = ["profileId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("profileId"), Index(value = ["uuid"], unique = true)],
)
data class Ride(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val profileId: Long,
    val startEpochMs: Long,
    val durationSec: Int,
    val avgCadence: Int,
    val maxCadence: Int,
    val avgPower: Int,
    val maxPower: Int,
    val avgResistance: Int,
    val outputKj: Double,
    val calories: Int?,
    val videoId: String? = null,
    val gamePlan: String? = null,
    @ColumnInfo(defaultValue = "") val uuid: String = UUID.randomUUID().toString(),
    val maxHeartRateBpm: Int? = null,
    val classTitle: String? = null,
    val classCreator: String? = null,
    val classLengthSec: Int? = null,
    val classFinished: Boolean? = null,
    val classOutputKj: Double? = null,
    val goalSec: Int? = null,
    val goalKj: Double? = null,
    @ColumnInfo(defaultValue = "1") val countsForPr: Boolean = true,
    val distanceMiles: Double? = null,
    /** Average watts across the scored 20-minute FTP test window; null unless this ride completed one. */
    val ftpTestScoredAvgWatts: Int? = null,
    /** Outcome of a guided FTP test ride; null for non-test rides. */
    val ftpTestStatus: FtpTestStatus? = null,
    /** Versioned JSON snapshot of a guided workout (intervals or FTP test) for History silhouettes & Ride again. */
    val workoutJson: String? = null,
    /** Snapshot of the rider's FTP in watts when this ride was recorded, so historical power-zone summaries stay accurate. */
    val ftpWatts: Int? = null,
)
