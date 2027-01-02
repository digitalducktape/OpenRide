package dev.digitalducktape.openride.core.backup

import dev.digitalducktape.openride.core.data.FtpHistoryEntry
import dev.digitalducktape.openride.core.data.FtpSource
import dev.digitalducktape.openride.core.data.FtpTestStatus
import dev.digitalducktape.openride.core.data.GameResult
import dev.digitalducktape.openride.core.data.Profile
import dev.digitalducktape.openride.core.data.Ride
import dev.digitalducktape.openride.core.data.RideSample
import java.util.UUID
import kotlinx.serialization.Serializable

/**
 * Serializable mirrors of the Room entities (PRD P1-8), kept as separate types rather than
 * annotating [Profile]/[Ride]/[RideSample] themselves with `@Serializable` — that keeps the
 * backup file's shape decoupled from Room's own annotations, so a future schema change on one
 * side (e.g. a Room migration) doesn't silently change the other.
 */
/**
 * @param avatarPhotoBase64 the rider's avatar photo bytes, base64-encoded — the photo itself
 *   rather than [Profile.avatarPhotoPath] (an install-specific path that would dangle on any
 *   other device/install). [BackupRepository] attaches it on export and re-materializes a
 *   photo file on restore.
 * @param uuid [Profile.uuid] (#105), so a restore keeps the rider's webhook `riderId`. Absent
 *   from older files, which get a fresh one on restore.
 *
 * The ride webhook's settings (#105) are not part of a profile and never appear here: the
 * backup lands in shared storage, and the webhook URL and secret stay on the bike.
 */
@Serializable
data class ProfileBackup(
    val id: Long,
    val name: String,
    val avatarEmoji: String,
    val avatarColor: Int,
    val weightKg: Double?,
    val ftp: Int?,
    val pairedHrDeviceAddress: String? = null,
    val avatarPhotoBase64: String? = null,
    val uuid: String? = null,
    val birthYear: Int? = null,
    val maxHeartRateBpm: Int? = null,
)

@Serializable
data class RideBackup(
    val id: Long,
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
    /** [Ride.uuid] (#105), so a restore keeps the webhook's `ride.id`. Older files get a fresh one. */
    val uuid: String? = null,
    /** [Ride.maxHeartRateBpm] snapshot when recorded; absent from older backups. */
    val maxHeartRateBpm: Int? = null,
    /** The class columns, added with schema 11; absent from older backups. */
    val classTitle: String? = null,
    val classCreator: String? = null,
    val classLengthSec: Int? = null,
    val classFinished: Boolean? = null,
    val classOutputKj: Double? = null,
    /** Added with schema 13; absent from older backups. */
    val goalSec: Int? = null,
    val goalKj: Double? = null,
    /** Added with schema 14; every ride in an older backup counts. */
    val countsForPr: Boolean = true,
    /** Added with schema 15 (#141); absent from older backups. */
    val distanceMiles: Double? = null,
    /** Added with schema 16; absent from older backups. */
    val ftpTestScoredAvgWatts: Int? = null,
    val ftpTestStatus: String? = null,
    val workoutJson: String? = null,
    /** Added with schema 17; absent from older backups. */
    val ftpWatts: Int? = null,
)

@Serializable
data class RideSampleBackup(
    val rideId: Long,
    val tSec: Int,
    val cadence: Int,
    val resistance: Int,
    val power: Int,
    val heartRateBpm: Int? = null,
    /** Added with schema 12; absent from older backups. */
    val classSec: Int? = null,
)

// avatarPhotoPath deliberately doesn't round-trip here: the path is install-specific, so
// BackupRepository swaps it for the photo *bytes* (avatarPhotoBase64) on export and writes a
// fresh file (new path) on restore.
fun Profile.toBackup() = ProfileBackup(
    id, name, avatarEmoji, avatarColor, weightKg, ftp, pairedHrDeviceAddress,
    uuid = uuid, birthYear = birthYear, maxHeartRateBpm = maxHeartRateBpm,
)
fun ProfileBackup.toEntity() = Profile(
    id, name, avatarEmoji, avatarColor, weightKg, ftp, pairedHrDeviceAddress,
    uuid = uuid ?: UUID.randomUUID().toString(),
    birthYear = birthYear,
    maxHeartRateBpm = maxHeartRateBpm,
)

fun Ride.toBackup() = RideBackup(
    id, profileId, startEpochMs, durationSec, avgCadence, maxCadence, avgPower, maxPower, avgResistance, outputKj, calories, videoId, gamePlan,
    uuid, maxHeartRateBpm, classTitle, classCreator, classLengthSec, classFinished, classOutputKj, goalSec, goalKj, countsForPr, distanceMiles,
    ftpTestScoredAvgWatts, ftpTestStatus?.name, workoutJson, ftpWatts,
)
fun RideBackup.toEntity() = Ride(
    id, profileId, startEpochMs, durationSec, avgCadence, maxCadence, avgPower, maxPower, avgResistance, outputKj, calories, videoId, gamePlan,
    uuid ?: UUID.randomUUID().toString(),
    maxHeartRateBpm, classTitle, classCreator, classLengthSec, classFinished, classOutputKj, goalSec, goalKj, countsForPr, distanceMiles,
    ftpTestScoredAvgWatts, ftpTestStatus?.let { raw -> FtpTestStatus.entries.firstOrNull { it.name == raw } }, workoutJson, ftpWatts,
)

/** A mini-games segment result (#35). */
@Serializable
data class GameResultBackup(
    val rideId: Long,
    val segmentIndex: Int,
    val gameId: String,
    val role: String,
    val difficulty: String,
    val startSec: Int,
    val durationSec: Int,
    val score: Double,
    val stars: Int,
    val won: Boolean?,
    val skipped: Boolean,
    val statsJson: String,
    /** Added with schema 7; older backups read as `""`. */
    val variant: String = "",
    /** Added with schema 8 (the Games hub); older backups read as null (the ride's plan) and 0. */
    val planId: String? = null,
    val planRun: Int = 0,
)

fun GameResult.toBackup() = GameResultBackup(
    rideId, segmentIndex, gameId, role, difficulty, startSec, durationSec, score, stars, won, skipped, statsJson, variant,
    planId, planRun,
)
fun GameResultBackup.toEntity() = GameResult(
    rideId, segmentIndex, gameId, role, difficulty, startSec, durationSec, score, stars, won, skipped, statsJson, variant,
    planId, planRun,
)

fun RideSample.toBackup() = RideSampleBackup(rideId, tSec, cadence, resistance, power, heartRateBpm, classSec)
fun RideSampleBackup.toEntity() = RideSample(rideId, tSec, cadence, resistance, power, heartRateBpm, classSec)

/** One FTP history log row (schema 16). */
@Serializable
data class FtpHistoryBackup(
    val id: Long,
    val profileId: Long,
    val recordedAtMs: Long,
    val ftpWatts: Int,
    val source: String,
    val rideId: Long? = null,
    val scoredAvgWatts: Int? = null,
)

fun FtpHistoryEntry.toBackup() = FtpHistoryBackup(id, profileId, recordedAtMs, ftpWatts, source.name, rideId, scoredAvgWatts)
fun FtpHistoryBackup.toEntity(validRideIds: Set<Long>) = FtpHistoryEntry(
    id = id,
    profileId = profileId,
    recordedAtMs = recordedAtMs,
    ftpWatts = ftpWatts,
    source = FtpSource.entries.firstOrNull { it.name == source } ?: FtpSource.MANUAL,
    rideId = rideId?.takeIf { it in validRideIds },
    scoredAvgWatts = scoredAvgWatts,
)

/**
 * A full-database snapshot (PRD P1-8): every profile, ride, per-second sample, game result, and FTP
 * history entry, plus a [version] field so a future format change can be detected and handled
 * deliberately rather than silently misparsed (PRD's explicit "version field in the format" requirement).
 */
@Serializable
data class BackupSnapshot(
    val version: Int = CURRENT_VERSION,
    val exportedAtEpochMs: Long,
    val profiles: List<ProfileBackup>,
    val rides: List<RideBackup>,
    val samples: List<RideSampleBackup>,
    /** Mini-games results (#35). Absent from older files, which read as none. */
    val gameResults: List<GameResultBackup> = emptyList(),
    /** FTP history log (schema 16). Absent from older files, which read as none. */
    val ftpHistory: List<FtpHistoryBackup> = emptyList(),
) {
    companion object {
        const val CURRENT_VERSION = 1
    }
}
