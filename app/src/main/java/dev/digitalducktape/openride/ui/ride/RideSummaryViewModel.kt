package dev.digitalducktape.openride.ui.ride

import androidx.lifecycle.ViewModel
import dev.digitalducktape.openride.core.data.FtpHistoryRepository
import dev.digitalducktape.openride.core.data.FtpSource
import dev.digitalducktape.openride.core.data.FtpTestStatus
import dev.digitalducktape.openride.core.data.ProfileRepository
import dev.digitalducktape.openride.core.data.Ride
import dev.digitalducktape.openride.core.data.RideRepository
import dev.digitalducktape.openride.core.data.RideSample
import dev.digitalducktape.openride.core.export.CsvExporter
import dev.digitalducktape.openride.core.export.TcxExporter
import dev.digitalducktape.openride.core.ride.BestEffort
import dev.digitalducktape.openride.core.ride.ClassStage
import dev.digitalducktape.openride.core.ride.FtpEstimator
import dev.digitalducktape.openride.core.ride.FtpTestScorer
import dev.digitalducktape.openride.core.ride.HeartRateZoneSummary
import dev.digitalducktape.openride.core.ride.HeartRateZones
import dev.digitalducktape.openride.core.ride.NewRecord
import dev.digitalducktape.openride.core.ride.PowerZoneSummary
import dev.digitalducktape.openride.core.ride.PowerZones
import dev.digitalducktape.openride.core.ride.RideSessionManager
import dev.digitalducktape.openride.core.ride.RideSessionState
import dev.digitalducktape.openride.core.ride.course
import dev.digitalducktape.openride.core.telemetry.DeletedRideType
import dev.digitalducktape.openride.core.telemetry.ExportFormat
import dev.digitalducktape.openride.core.telemetry.FtpSet
import dev.digitalducktape.openride.core.telemetry.FtpSetFrom
import dev.digitalducktape.openride.core.telemetry.NoOpTelemetry
import dev.digitalducktape.openride.core.telemetry.RideDeleted
import dev.digitalducktape.openride.core.telemetry.RideExport
import dev.digitalducktape.openride.core.telemetry.Telemetry
import dev.digitalducktape.openride.core.telemetry.trackSafely
import dev.digitalducktape.openride.games.session.GameLabels
import dev.digitalducktape.openride.ui.classes.LengthFilter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first

/**
 * Post-ride summary (PRD P0-5), reused unmodified as history's detail view (T8): loads a
 * ride's aggregates *and* its full per-second sample series by [rideId] from Room, rather
 * than being handed the just-stopped [Ride] directly, so a fresh-off-the-bike ride and an
 * older ride tapped from history go through the exact same code path.
 *
 * Also surfaces an FTP suggestion (PRD P1-3): once the ride is at least 20 minutes long,
 * [FtpEstimator] proposes 95% of the ride's best 20-minute average power as an FTP update for
 * the rider who logged it, applied via [applySuggestedFtp]. Only a higher FTP is offered: an easy
 * ride says nothing about what the rider can do.
 */
class RideSummaryViewModel(
    private val rideRepository: RideRepository,
    private val profileRepository: ProfileRepository,
    private val rideSessionManager: RideSessionManager,
    private val rideId: Long,
    private val telemetry: Telemetry = NoOpTelemetry,
    private val ftpHistoryRepository: FtpHistoryRepository? = null,
) : ViewModel() {
    private val _ride = MutableStateFlow<Ride?>(null)
    val ride: StateFlow<Ride?> = _ride.asStateFlow()

    private val _samples = MutableStateFlow<List<RideSample>>(emptyList())
    val samples: StateFlow<List<RideSample>> = _samples.asStateFlow()

    private val _gameResults = MutableStateFlow<List<GameLabels.ResultRow>>(emptyList())
    /** A game session's segment results (#35), ready to show; empty for any other ride. */
    val gameResults: StateFlow<List<GameLabels.ResultRow>> = _gameResults.asStateFlow()

    private val _gameBadge = MutableStateFlow<String?>(null)
    /** "Demo · 20 min" for a game ride, else null. */
    val gameBadge: StateFlow<String?> = _gameBadge.asStateFlow()

    private val _suggestedFtp = MutableStateFlow<Int?>(null)
    /** Suggested FTP in watts, or `null` if the ride is under 20 minutes or doesn't beat [currentFtp]. */
    val suggestedFtp: StateFlow<Int?> = _suggestedFtp.asStateFlow()

    private val _currentFtp = MutableStateFlow<Int?>(null)
    /** The rider's FTP when the summary loaded, before any update made here; `null` if unset. */
    val currentFtp: StateFlow<Int?> = _currentFtp.asStateFlow()

    private val _ftpApplied = MutableStateFlow(false)
    /** `true` once [applySuggestedFtp] has successfully updated the rider's profile. */
    val ftpApplied: StateFlow<Boolean> = _ftpApplied.asStateFlow()

    private val _ftpApplying = MutableStateFlow(false)
    /** `true` while [applySuggestedFtp] is in flight (guards against double-taps). */
    val ftpApplying: StateFlow<Boolean> = _ftpApplying.asStateFlow()

    private val _hrZoneSummary = MutableStateFlow<HeartRateZoneSummary?>(null)
    /** Cached per-zone HR durations for this ride's snapshotted max HR, or `null` if unavailable. */
    val hrZoneSummary: StateFlow<HeartRateZoneSummary?> = _hrZoneSummary.asStateFlow()

    private val _powerZoneSummary = MutableStateFlow<PowerZoneSummary?>(null)
    /** Cached per-zone power durations for this ride's snapshotted FTP (or current profile FTP). */
    val powerZoneSummary: StateFlow<PowerZoneSummary?> = _powerZoneSummary.asStateFlow()

    private val _bestEfforts = MutableStateFlow<List<BestEffort>>(emptyList())
    /** Cached peak rolling-average output efforts for this ride. */
    val bestEfforts: StateFlow<List<BestEffort>> = _bestEfforts.asStateFlow()

    private val _earlierTakes = MutableStateFlow<List<Ride>>(emptyList())
    /** The rider's finished takes of this ride's class before it, or their Just Rides of the same time. */
    val earlierTakes: StateFlow<List<Ride>> = _earlierTakes.asStateFlow()

    private val _record = MutableStateFlow<NewRecord?>(null)
    /** What this ride's class beat, of the rider's rides before it; `null` if nothing. */
    val record: StateFlow<NewRecord?> = _record.asStateFlow()

    /**
     * Whether the rider has yet to be congratulated: the ride has just ended, and without the class
     * complete screen, or for a Just Ride its own, which celebrate by themselves.
     */
    val celebrate: Boolean
        get() {
            val finished = (rideSessionManager.state.value as? RideSessionState.Finished)?.ride?.takeIf { it.id == rideId }
            val videoId = (finished ?: return false).videoId ?: return !rideSessionManager.recordCelebrated
            return rideSessionManager.classPlayback.bookmark(videoId).stage == ClassStage.PLAYING
        }

    suspend fun load() {
        val loadedRide = rideRepository.getRide(rideId)
        val loadedSamples = rideRepository.getSamples(rideId)
        _ride.value = loadedRide
        _samples.value = loadedSamples
        _gameBadge.value = GameLabels.planBadge(loadedRide?.gamePlan)
        _gameResults.value = GameLabels.resultRows(rideRepository.getGameResults(rideId))
        val ftp = loadedRide?.let { profileRepository.getProfile(it.profileId) }?.ftp
        _currentFtp.value = ftp
        val isFtpTest = loadedRide?.ftpTestStatus != null
        _suggestedFtp.value = if (isFtpTest) {
            null
        } else {
            FtpEstimator.estimateFtp(loadedSamples)?.takeIf { it > (ftp ?: 0) }
        }
        _ftpApplied.value = loadedRide != null && ftpHistoryRepository?.isRideApplied(loadedRide.id) == true
        _hrZoneSummary.value = HeartRateZones.summarize(loadedSamples, loadedRide?.maxHeartRateBpm)
        val effectiveFtp = RideSummaryUiState.effectiveFtpFor(loadedRide, ftp)
        _powerZoneSummary.value = PowerZones.summarize(loadedSamples, effectiveFtp)
        _bestEfforts.value = PowerZones.bestEfforts(loadedSamples)
        val earlier = loadedRide?.let { ride ->
            rideRepository.observeHistory(ride.profileId).first().filter { it.classFinished == true && it.startEpochMs < ride.startEpochMs }
        }.orEmpty()
        _earlierTakes.value = loadedRide?.course?.let { course -> earlier.filter { it.countsForPr && it.course == course } }.orEmpty()
        _record.value = loadedRide?.let { recordOf(it, earlier) }
    }

    private fun recordOf(ride: Ride, earlier: List<Ride>): NewRecord? {
        val kj = ride.classOutputKj?.takeIf { it > 0 && ride.countsForPr && ride.classFinished == true } ?: return null
        val length = ride.classLengthSec?.let(LengthFilter::of)
        val takes = earlier.filter { ride.course != null && it.course == ride.course }
        val sameLength = earlier.filter { length != null && it.classLengthSec?.let(length::matches) == true }
        val anyOfLength = if (length == null) emptyList() else sameLength + takes
        // The bests that count, or the ones from before the rider reset their PRs.
        fun List<Ride>.best(counting: Boolean = true) = filter { it.countsForPr == counting }.mapNotNull { it.classOutputKj }.filter { it > 0 }.maxOrNull()
        return NewRecord.of(kj, takes.best(), anyOfLength.best(), takes.best(counting = false), anyOfLength.best(counting = false))
    }

    /**
     * Applies either the completed FTP test result (allowing updates up or down) or the passive
     * [suggestedFtp] to the profile that logged this ride, recording one idempotent history row.
     */
    suspend fun applySuggestedFtp() {
        if (_ftpApplying.value || _ftpApplied.value) return
        val ride = _ride.value ?: return
        val testAvg = ride.ftpTestScoredAvgWatts.takeIf { ride.ftpTestStatus == FtpTestStatus.VALID }
        val (ftp, source) = if (testAvg != null) {
            FtpTestScorer.derivedFtp(testAvg) to FtpSource.TEST_20
        } else {
            (_suggestedFtp.value ?: return) to FtpSource.ESTIMATE
        }
        _ftpApplying.value = true
        try {
            val repo = ftpHistoryRepository
            if (repo != null) {
                val applied = repo.applyRideFtp(
                    profileId = ride.profileId,
                    rideId = ride.id,
                    ftpWatts = ftp,
                    source = source,
                    scoredAvgWatts = testAvg,
                )
                if (applied) {
                    telemetry.trackSafely { FtpSet(if (source == FtpSource.TEST_20) FtpSetFrom.TEST else FtpSetFrom.ESTIMATE) }
                }
            } else {
                val profile = profileRepository.getProfile(ride.profileId) ?: return
                profileRepository.updateProfile(profile.copy(ftp = ftp))
            }
            _ftpApplied.value = true
        } finally {
            _ftpApplying.value = false
        }
    }

    /**
     * TCX export (PRD P1-1) for the loaded ride, or `null` before [load] has populated
     * [ride]/[samples]. Pure/synchronous — the data is already in memory once loaded, so this
     * needs no suspend round-trip; the UI layer writes it to a file and shares it (see
     * [dev.digitalducktape.openride.ui.common.ExportShare]).
     */
    fun tcxContent(): String? = _ride.value?.let { r -> TcxExporter.export(r, _samples.value) }
        ?.also { telemetry.trackSafely { RideExport(ExportFormat.TCX) } }

    /** Per-second sample CSV (bonus alongside PRD P1-2's history CSV) for the loaded ride. */
    fun sampleCsvContent(): String? = _ride.value?.let { CsvExporter.exportRideSamples(_samples.value) }
        ?.also { telemetry.trackSafely { RideExport(ExportFormat.CSV_RIDE) } }

    /**
     * Deletes this ride from history for good (#84), then leaves the session as [dismiss] does,
     * so a ride deleted straight off the bike doesn't linger as the finished session.
     */
    suspend fun deleteRide() {
        // The type is read before the ride goes. Imported rides (#83) carry no marker on Ride,
        // so they report as just_ride here; see the task report.
        val type = _ride.value?.let { r ->
            when {
                r.gamePlan != null -> DeletedRideType.GAMES
                r.videoId != null -> DeletedRideType.CLASS
                else -> DeletedRideType.JUST_RIDE
            }
        }
        rideRepository.deleteRide(rideId)
        type?.let { telemetry.trackSafely { RideDeleted(it) } }
        _ride.value = null
        _samples.value = emptyList()
        dismiss()
    }

    /**
     * Returns to [dev.digitalducktape.openride.core.ride.RideSessionState.Idle] if it was
     * sitting in [dev.digitalducktape.openride.core.ride.RideSessionState.Finished] (the
     * just-stopped-this-ride path). A historical summary cannot dismiss a different finished ride.
     */
    fun dismiss() {
        val finished = rideSessionManager.state.value as? RideSessionState.Finished
        if (finished?.ride?.id == rideId) rideSessionManager.reset()
    }
}
