package dev.digitalducktape.openride.core.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.UUID

/**
 * A household rider. Every [Ride] is scoped to exactly one profile (PRD P0-3: multi-user
 * profiles are a first-class requirement, not an afterthought).
 *
 * @param weightKg optional, used for calorie estimation / export accuracy (P1-1, P1-3)
 * @param ftp optional functional threshold power in watts, used for power-zone display (P1-3)
 * @param pairedHrDeviceAddress optional BLE MAC address of this rider's paired heart-rate
 *   strap (PRD P1-4, T17) — "remember strap per profile" so each household member doesn't
 *   have to re-pair every ride. Added in schema version 2
 *   ([dev.digitalducktape.openride.core.data.MIGRATION_1_2]); `null` until a strap is paired.
 * @param avatarPhotoPath optional absolute path of a camera photo (already center-cropped,
 *   see [dev.digitalducktape.openride.core.profile.AvatarPhotoStore]) shown in place of the
 *   emoji/color avatar wherever the rider's circle appears. Added in schema version 4
 *   ([dev.digitalducktape.openride.core.data.MIGRATION_3_4]); `null` means emoji avatar.
 * @param headCalibration the rider's camera lean extremes for the mini-games (#33), as
 *   [dev.digitalducktape.openride.core.camera.HeadCalibration] JSON, reused while fresh (the
 *   same day). Added in schema version 6 ([MIGRATION_5_6]); `null` until the first calibration.
 * @param uuid this rider's stable identity (#105), sent as the ride webhook's `riderId` (names
 *   get edited; [id] starts over after a reinstall). Added in schema version 9 ([MIGRATION_8_9]).
 * @param birthYear optional 4-digit birth year, used only to estimate max heart rate when
 *   [maxHeartRateBpm] is not set. Added in schema version 10 ([MIGRATION_9_10]).
 * @param maxHeartRateBpm optional rider-entered max heart rate in bpm, overriding the [birthYear]
 *   estimate for heart-rate zones. Never populated with an estimate. Added in schema version 10
 *   ([MIGRATION_9_10]).
 */
@Entity(tableName = "profiles", indices = [Index(value = ["uuid"], unique = true)])
data class Profile(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val avatarEmoji: String,
    val avatarColor: Int,
    val weightKg: Double?,
    val ftp: Int?,
    // Legacy BLE strap column retained for Room schema and backup compatibility; unused since DirCon.
    val pairedHrDeviceAddress: String? = null,
    val avatarPhotoPath: String? = null,
    val headCalibration: String? = null,
    @ColumnInfo(defaultValue = "") val uuid: String = UUID.randomUUID().toString(),
    val birthYear: Int? = null,
    val maxHeartRateBpm: Int? = null,
)
