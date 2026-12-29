package dev.digitalducktape.openride.ui.profile

import androidx.lifecycle.ViewModel
import dev.digitalducktape.openride.core.data.FtpHistoryRepository
import dev.digitalducktape.openride.core.data.Profile
import dev.digitalducktape.openride.core.data.ProfileRepository
import dev.digitalducktape.openride.core.profile.ActiveProfileHolder
import dev.digitalducktape.openride.core.ride.FtpValidation
import dev.digitalducktape.openride.core.ride.HeartRateZoneRange
import dev.digitalducktape.openride.core.ride.HeartRateZones
import dev.digitalducktape.openride.core.telemetry.FtpSet
import dev.digitalducktape.openride.core.telemetry.FtpSetFrom
import dev.digitalducktape.openride.core.telemetry.NoOpTelemetry
import dev.digitalducktape.openride.core.telemetry.ProfileCreated
import dev.digitalducktape.openride.core.telemetry.Telemetry
import dev.digitalducktape.openride.core.telemetry.trackSafely
import dev.digitalducktape.openride.core.units.UnitSystem
import java.time.Year
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Profile form state (PRD P0-3: name + avatar required; weight/FTP/birth year/max HR optional —
 * used for calorie estimates, power zones P1-3, HR zones, and export accuracy P1-1). One state
 * for both the create-rider flow and editing the active rider's existing profile.
 *
 * Weight is entered and displayed in the rider's [units] (pounds or kilograms, #103); it is
 * converted to canonical kilograms only at save time.
 *
 * [maxHrInput] stores only a rider-entered custom override — never prefilled with the birth-year
 * estimate — so saving never freezes an estimate into a permanent override.
 */
data class ProfileEditorUiState(
    val name: String = "",
    val nameError: String? = null,
    val avatarEmoji: String = AvatarOptions.defaultEmoji,
    val avatarColor: Int = AvatarOptions.defaultColor,
    val avatarPhotoPath: String? = null,
    val weightInput: String = "",
    val units: UnitSystem = UnitSystem.Imperial,
    val weightError: String? = null,
    val ftpInput: String = "",
    val ftpError: String? = null,
    val birthYearInput: String = "",
    val birthYearError: String? = null,
    val maxHrInput: String = "",
    val maxHrError: String? = null,
    val currentYear: Int = Year.now().value,
    val saved: Boolean = false,
) {
    /** Estimated max HR from [birthYearInput] when valid, else `null`. */
    val estimatedMaxHr: Int?
        get() = birthYearInput.trim().toIntOrNull()?.let { HeartRateZones.estimateMaxHeartRateBpm(it, currentYear) }

    /** Custom max HR override from [maxHrInput] when valid, else `null`. */
    val customMaxHr: Int?
        get() = maxHrInput.trim().toIntOrNull()?.takeIf(HeartRateZones::isValidMaxHeartRate)

    /** Effective max HR driving the live 5-zone preview tiles. */
    val effectiveMaxHr: Int?
        get() = customMaxHr ?: estimatedMaxHr

    /** Non-overlapping Z1..Z5 BPM ranges for [effectiveMaxHr], or empty when unset. */
    val hrZoneRanges: List<HeartRateZoneRange>
        get() = effectiveMaxHr?.let(HeartRateZones::rangesFor) ?: emptyList()
}

/**
 * Create-profile flow (PRD P0-3) and profile editing (feedback: "profile tab should allow
 * profile fields to be updated"), differing only in prefill and what [save] writes:
 *
 * - Create (default): starts blank; saving inserts a new profile and makes it active.
 * - Edit ([editActiveProfile] = `true`): [loadForEdit] prefills from the active rider's
 *   row; saving updates that row in place, preserving fields the form doesn't cover
 *   (paired HR strap).
 */
class ProfileEditorViewModel(
    private val profileRepository: ProfileRepository,
    private val activeProfileHolder: ActiveProfileHolder,
    private val editActiveProfile: Boolean = false,
    private val telemetry: Telemetry = NoOpTelemetry,
    /** The unit the weight is typed in (#103), as Settings had it when the form opened. */
    private val units: UnitSystem = UnitSystem.Imperial,
    /** Calendar year for birth-year validation and Tanaka estimation; injectable for tests. */
    private val currentYear: Int = Year.now().value,
    /** Optional FTP history store; when provided, manual FTP edits are logged cleanly. */
    private val ftpHistoryRepository: FtpHistoryRepository? = null,
) : ViewModel() {
    private val _uiState = MutableStateFlow(ProfileEditorUiState(units = units, currentYear = currentYear))
    val uiState: StateFlow<ProfileEditorUiState> = _uiState.asStateFlow()

    private var loadedForEdit = false

    /**
     * Prefills the form from the active rider's profile when in edit mode. Safe to call
     * repeatedly (LaunchedEffect on the screen); only the first call loads, so in-progress
     * edits are never clobbered by recomposition.
     *
     * Returns `false` when there is no rider to edit (switched away just as the form opened):
     * the form would be blank and could never save, so the caller closes it.
     */
    suspend fun loadForEdit(): Boolean {
        if (!editActiveProfile || loadedForEdit) return true
        val id = activeProfileHolder.activeProfileId.value ?: return false
        val profile = profileRepository.getProfile(id) ?: return false
        loadedForEdit = true
        _uiState.value = ProfileEditorUiState(
            name = profile.name,
            avatarEmoji = profile.avatarEmoji,
            avatarColor = profile.avatarColor,
            avatarPhotoPath = profile.avatarPhotoPath,
            weightInput = profile.weightKg?.let(units::formatWeight) ?: "",
            units = units,
            ftpInput = profile.ftp?.toString() ?: "",
            birthYearInput = profile.birthYear?.toString() ?: "",
            maxHrInput = profile.maxHeartRateBpm?.toString() ?: "",
            currentYear = currentYear,
        )
        return true
    }

    fun onNameChange(name: String) {
        _uiState.value = _uiState.value.copy(name = name, nameError = null)
    }

    fun onAvatarEmojiChange(emoji: String) {
        _uiState.value = _uiState.value.copy(avatarEmoji = emoji)
    }

    fun onAvatarColorChange(color: Int) {
        _uiState.value = _uiState.value.copy(avatarColor = color)
    }

    /** Sets the cropped camera photo (its stored path) as this rider's avatar. */
    fun onPhotoCaptured(path: String) {
        _uiState.value = _uiState.value.copy(avatarPhotoPath = path)
    }

    /** Drops the photo, falling back to the emoji/color avatar. */
    fun onPhotoRemoved() {
        _uiState.value = _uiState.value.copy(avatarPhotoPath = null)
    }

    fun onWeightChange(weight: String) {
        _uiState.value = _uiState.value.copy(weightInput = weight, weightError = null)
    }

    fun onFtpChange(ftp: String) {
        _uiState.value = _uiState.value.copy(ftpInput = ftp, ftpError = null)
    }

    fun onBirthYearChange(birthYear: String) {
        _uiState.value = _uiState.value.copy(birthYearInput = birthYear, birthYearError = null)
    }

    fun onMaxHrChange(maxHr: String) {
        _uiState.value = _uiState.value.copy(maxHrInput = maxHr, maxHrError = null)
    }

    /**
     * Validates the form and, if valid, persists it and returns `true`: creating inserts a
     * new profile and sets it active; editing updates the active rider's row in place. Name
     * is required (non-blank); weight, FTP, birth year, and max HR are optional but must be
     * well-formed if provided. Returns `false` if any field is invalid, surfacing the relevant
     * `*Error` in [ProfileEditorUiState] without touching the repository.
     */
    suspend fun save(): Boolean {
        val current = _uiState.value
        val trimmedName = current.name.trim()

        var next = current
        var valid = true

        if (trimmedName.isBlank()) {
            next = next.copy(nameError = "Name is required")
            valid = false
        }

        val weightKg: Double? = when {
            current.weightInput.isBlank() -> null
            else -> current.weightInput.toDoubleOrNull()?.takeIf { it > 0.0 }
                ?.let(units::weightToKg)
                ?: run {
                    next = next.copy(weightError = "Enter a weight in ${units.weightUnit} greater than 0")
                    valid = false
                    null
                }
        }

        val ftp: Int? = when {
            current.ftpInput.isBlank() -> null
            else -> current.ftpInput.toIntOrNull()?.takeIf(FtpValidation::isValid) ?: run {
                next = next.copy(ftpError = FtpValidation.ERROR_MESSAGE)
                valid = false
                null
            }
        }

        val validYears = HeartRateZones.validBirthYearRange(currentYear)
        val birthYear: Int? = when {
            current.birthYearInput.isBlank() -> null
            else -> current.birthYearInput.trim().toIntOrNull()?.takeIf { it in validYears } ?: run {
                next = next.copy(birthYearError = "Enter a year like 1985.")
                valid = false
                null
            }
        }

        val maxHr: Int? = when {
            current.maxHrInput.isBlank() -> null
            else -> current.maxHrInput.trim().toIntOrNull()?.takeIf(HeartRateZones::isValidMaxHeartRate) ?: run {
                next = next.copy(maxHrError = "Enter ${HeartRateZones.MIN_MAX_HR_BPM} to ${HeartRateZones.MAX_MAX_HR_BPM}.")
                valid = false
                null
            }
        }

        if (!valid) {
            _uiState.value = next
            return false
        }

        if (editActiveProfile) {
            val id = activeProfileHolder.activeProfileId.value ?: return false
            val historyRepo = ftpHistoryRepository
            var ftpBefore: Int? = null
            if (historyRepo != null) {
                val saved = historyRepo.saveProfileWithFtpHistory(
                    profileId = id,
                    buildProfile = { existing ->
                        ftpBefore = checkNotNull(existing).ftp
                        existing.copy(
                            name = trimmedName,
                            avatarEmoji = current.avatarEmoji,
                            avatarColor = current.avatarColor,
                            avatarPhotoPath = current.avatarPhotoPath,
                            weightKg = weightKg,
                            ftp = ftp,
                            birthYear = birthYear,
                            maxHeartRateBpm = maxHr,
                        )
                    },
                )
                if (saved == null) return false
            } else {
                val existing = profileRepository.getProfile(id) ?: return false
                ftpBefore = existing.ftp
                profileRepository.updateProfile(
                    existing.copy(
                        name = trimmedName,
                        avatarEmoji = current.avatarEmoji,
                        avatarColor = current.avatarColor,
                        avatarPhotoPath = current.avatarPhotoPath,
                        weightKg = weightKg,
                        ftp = ftp,
                        birthYear = birthYear,
                        maxHeartRateBpm = maxHr,
                    ),
                )
            }
            if (ftp != null && ftp != ftpBefore) telemetry.trackSafely { FtpSet(FtpSetFrom.MANUAL) }
        } else {
            val newProfile = Profile(
                name = trimmedName,
                avatarEmoji = current.avatarEmoji,
                avatarColor = current.avatarColor,
                avatarPhotoPath = current.avatarPhotoPath,
                weightKg = weightKg,
                ftp = ftp,
                birthYear = birthYear,
                maxHeartRateBpm = maxHr,
            )
            val id = ftpHistoryRepository?.saveProfileWithFtpHistory(
                profileId = null,
                buildProfile = { newProfile },
            ) ?: profileRepository.createProfile(newProfile)
            activeProfileHolder.setActiveProfile(id)
            telemetry.trackSafely { ProfileCreated(hasPhoto = current.avatarPhotoPath != null) }
            if (ftp != null) telemetry.trackSafely { FtpSet(FtpSetFrom.MANUAL) }
        }
        _uiState.value = _uiState.value.copy(saved = true)
        return true
    }
}
