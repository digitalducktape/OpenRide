package dev.digitalducktape.openride.ui.profile

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.digitalducktape.openride.core.data.FtpHistoryEntry
import dev.digitalducktape.openride.core.data.FtpHistoryRepository
import dev.digitalducktape.openride.core.data.FtpSource
import dev.digitalducktape.openride.core.data.Profile
import dev.digitalducktape.openride.core.data.ProfileRepository
import dev.digitalducktape.openride.core.profile.ActiveProfileHolder
import dev.digitalducktape.openride.core.ride.PowerZone
import dev.digitalducktape.openride.core.ride.PowerZoneRange
import dev.digitalducktape.openride.core.telemetry.FtpSet
import dev.digitalducktape.openride.core.telemetry.FtpSetFrom
import dev.digitalducktape.openride.core.telemetry.NoOpTelemetry
import dev.digitalducktape.openride.core.telemetry.Telemetry
import dev.digitalducktape.openride.core.telemetry.trackSafely
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn

/** Display-ready row for one [FtpHistoryEntry], plain-JUnit testable. */
data class FtpHistoryRow(
    val id: Long,
    val dateLabel: String,
    val watts: Int,
    val source: FtpSource,
    val sourceLabel: String,
    val deltaWatts: Int?,
    val scoredAvgWatts: Int?,
)

/** One screen state for the FTP & zones page. */
data class FtpHistoryUiState(
    val profile: Profile? = null,
    val entries: List<FtpHistoryEntry> = emptyList(),
    val rows: List<FtpHistoryRow> = emptyList(),
    val zoneRanges: List<PowerZoneRange> = emptyList(),
    val wattsPerKgLabel: String? = null,
    val trendLabel: String? = null,
    val chartStartLabel: String? = null,
    val chartEndLabel: String? = null,
) {
    val currentFtp: Int? get() = profile?.ftp?.takeIf { it > 0 }
}

/** Pure formatting for [FtpHistoryScreen] (dates, deltas, long-term trend, W/kg). */
object FtpHistoryFormatter {
    private val dateFormatter = DateTimeFormatter.ofPattern("MMM d, yyyy")
    private val shortDateFormatter = DateTimeFormatter.ofPattern("MMM d")

    fun sourceLabel(source: FtpSource): String = when (source) {
        FtpSource.TEST_20 -> "20-min test"
        FtpSource.MANUAL -> "Manual"
        FtpSource.ESTIMATE -> "Ride est."
        FtpSource.BASELINE -> "Starting FTP"
    }

    fun formatDate(epochMs: Long, source: FtpSource, zoneId: ZoneId = ZoneId.systemDefault()): String {
        if (source == FtpSource.BASELINE && epochMs <= 0L) return "Before first test"
        return dateFormatter.format(Instant.ofEpochMilli(epochMs).atZone(zoneId).toLocalDate())
    }

    fun formatShortDate(epochMs: Long, source: FtpSource, zoneId: ZoneId = ZoneId.systemDefault()): String {
        if (source == FtpSource.BASELINE) return "Start"
        return shortDateFormatter.format(Instant.ofEpochMilli(epochMs).atZone(zoneId).toLocalDate())
    }

    fun mapRows(entriesNewestFirst: List<FtpHistoryEntry>, zoneId: ZoneId = ZoneId.systemDefault()): List<FtpHistoryRow> =
        entriesNewestFirst.mapIndexed { index, entry ->
            val older = entriesNewestFirst.getOrNull(index + 1)
            FtpHistoryRow(
                id = entry.id,
                dateLabel = formatDate(entry.recordedAtMs, entry.source, zoneId),
                watts = entry.ftpWatts,
                source = entry.source,
                sourceLabel = sourceLabel(entry.source),
                deltaWatts = older?.let { entry.ftpWatts - it.ftpWatts },
                scoredAvgWatts = entry.scoredAvgWatts,
            )
        }

    fun wattsPerKg(ftpWatts: Int?, weightKg: Double?): String? {
        if (ftpWatts == null || ftpWatts <= 0 || weightKg == null || weightKg <= 0.0) return null
        return "%.2f W/kg".format(ftpWatts / weightKg)
    }

    /**
     * Calm, constructive summary line for the hero card: leads with the broader trend over time
     * when at least two entries exist, falling back to the last recorded test or onboarding copy.
     */
    fun trendLabel(entriesNewestFirst: List<FtpHistoryEntry>, zoneId: ZoneId = ZoneId.systemDefault()): String? {
        if (entriesNewestFirst.isEmpty()) return null
        if (entriesNewestFirst.size == 1) {
            val only = entriesNewestFirst.first()
            return if (only.source == FtpSource.TEST_20) {
                "Tested on ${formatDate(only.recordedAtMs, only.source, zoneId)}"
            } else {
                "Take a guided 20-min test to benchmark your fitness."
            }
        }
        val latest = entriesNewestFirst.first()
        val earliest = entriesNewestFirst.last()
        val spanDelta = latest.ftpWatts - earliest.ftpWatts
        val sinceText = if (earliest.source == FtpSource.BASELINE) {
            "since starting"
        } else {
            "since ${formatShortDate(earliest.recordedAtMs, earliest.source, zoneId)}"
        }
        val trendPart = when {
            spanDelta > 0 -> "+$spanDelta W $sinceText"
            spanDelta < 0 -> "$spanDelta W $sinceText"
            else -> "Steady $sinceText"
        }
        val lastTest = entriesNewestFirst.firstOrNull { it.source == FtpSource.TEST_20 }
        return if (lastTest != null) {
            "$trendPart · Last test ${lastTest.ftpWatts} W (${formatShortDate(lastTest.recordedAtMs, lastTest.source, zoneId)})"
        } else {
            trendPart
        }
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class FtpHistoryViewModel(
    private val activeProfileHolder: ActiveProfileHolder,
    profileRepository: ProfileRepository,
    private val ftpHistoryRepository: FtpHistoryRepository,
    private val zoneId: ZoneId = ZoneId.systemDefault(),
    private val telemetry: Telemetry = NoOpTelemetry,
) : ViewModel() {
    private val activeProfile: Flow<Profile?> =
        combine(activeProfileHolder.activeProfileId, profileRepository.observeProfiles()) { id, profiles ->
            profiles.firstOrNull { it.id == id }
        }

    private val history: Flow<List<FtpHistoryEntry>> =
        activeProfileHolder.activeProfileId.flatMapLatest { id ->
            if (id == null) flowOf(emptyList()) else ftpHistoryRepository.observeHistory(id)
        }

    val uiState: StateFlow<FtpHistoryUiState> = combine(activeProfile, history) { profile, entries ->
        val ftp = profile?.ftp?.takeIf { it > 0 }
        val earliest = entries.lastOrNull()
        val latest = entries.firstOrNull()
        FtpHistoryUiState(
            profile = profile,
            entries = entries,
            rows = FtpHistoryFormatter.mapRows(entries, zoneId),
            zoneRanges = ftp?.let(PowerZone::rangesFor) ?: emptyList(),
            wattsPerKgLabel = FtpHistoryFormatter.wattsPerKg(ftp, profile?.weightKg),
            trendLabel = FtpHistoryFormatter.trendLabel(entries, zoneId),
            chartStartLabel = earliest?.let { FtpHistoryFormatter.formatShortDate(it.recordedAtMs, it.source, zoneId) },
            chartEndLabel = latest?.takeIf { entries.size > 1 }
                ?.let { FtpHistoryFormatter.formatShortDate(it.recordedAtMs, it.source, zoneId) },
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = FtpHistoryUiState(),
    )

    suspend fun saveManualFtp(watts: Int): Boolean {
        val profileId = activeProfileHolder.activeProfileId.value ?: return false
        return ftpHistoryRepository.recordManualFtp(profileId, watts)
            .also { changed -> if (changed) telemetry.trackSafely { FtpSet(FtpSetFrom.MANUAL) } }
    }
}
