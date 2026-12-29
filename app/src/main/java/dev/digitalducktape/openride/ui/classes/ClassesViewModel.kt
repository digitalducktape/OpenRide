package dev.digitalducktape.openride.ui.classes

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.digitalducktape.openride.core.content.ChannelSection
import dev.digitalducktape.openride.core.content.ContentCategory
import dev.digitalducktape.openride.core.telemetry.ChannelName
import dev.digitalducktape.openride.core.telemetry.ChannelSource
import dev.digitalducktape.openride.core.content.Video
import dev.digitalducktape.openride.core.content.YouTubeContentRepository
import dev.digitalducktape.openride.core.data.RideRepository
import dev.digitalducktape.openride.core.profile.ActiveProfileHolder
import dev.digitalducktape.openride.core.ride.ClassInfo
import dev.digitalducktape.openride.core.ride.RideEntryResult
import dev.digitalducktape.openride.core.ride.RideSessionManager
import dev.digitalducktape.openride.core.telemetry.ClassRideTelemetry
import dev.digitalducktape.openride.core.telemetry.ClassSource
import dev.digitalducktape.openride.core.telemetry.NoOpTelemetry
import dev.digitalducktape.openride.core.telemetry.RideEntry
import dev.digitalducktape.openride.core.telemetry.channelFor
import kotlin.random.Random
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

/**
 * Classes tab (PRD P0-6, T10): loads each configured channel's videos via
 * [YouTubeContentRepository] and exposes them as one row per channel.
 *
 * [refresh] is a plain `suspend fun` driven from the screen's `LaunchedEffect`/
 * `rememberCoroutineScope`, rather than something this class launches on `viewModelScope`
 * itself — the same pattern
 * [dev.digitalducktape.openride.ui.profile.ProfileCreateViewModel.save] uses, so the load
 * can be driven directly from `runTest` in tests without depending on `viewModelScope`'s
 * Main-dispatcher wiring.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ClassesViewModel(
    private val contentRepository: YouTubeContentRepository,
    private val rideSessionManager: RideSessionManager,
    private val activeProfileHolder: ActiveProfileHolder,
    rideRepository: RideRepository,
    private val routeLoaded: () -> Boolean,
    private val random: Random = Random.Default,
    private val classTelemetry: ClassRideTelemetry = ClassRideTelemetry(NoOpTelemetry),
) : ViewModel() {

    private val _uiState = MutableStateFlow<ClassesUiState>(ClassesUiState.Loading)
    val uiState: StateFlow<ClassesUiState> = _uiState.asStateFlow()

    private val _filters = MutableStateFlow(ClassFilters())
    val filters: StateFlow<ClassFilters> = _filters.asStateFlow()

    /**
     * One-shot user notices (e.g. a refused non-startable class). `extraBufferCapacity = 1` with
     * no replay lets [startRideForVideo]'s non-suspending `tryEmit` succeed without dropping the
     * message, while a rider who wasn't collecting doesn't later get a stale toast.
     */
    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    /**
     * Bumped whenever Random sort is (re-)selected, so the shuffle is stable while the rider
     * scrolls but reshuffles when they ask for a new order.
     */
    private val shuffleSeed = MutableStateFlow(random.nextLong())

    private val loadedSections: StateFlow<List<ChannelSection>> = _uiState
        .map { state -> (state as? ClassesUiState.Loaded)?.sections.orEmpty() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /**
     * When the active profile last finished each class, keyed by video id (v2 "taken" badges).
     * Live Room flow, so finishing a video ride badges its card as soon as the rider is
     * back on this tab. A class ended early isn't in it, so this is exactly the set of
     * *completed* classes the "Hide completed" filter acts on.
     */
    val takenVideos: StateFlow<Map<String, Long>> =
        activeProfileHolder.activeProfileId.flatMapLatest { profileId ->
            if (profileId == null) {
                flowOf(emptyMap())
            } else {
                rideRepository.observeTakenVideos(profileId)
                    .map { taken -> taken.associate { it.videoId to it.lastTakenEpochMs } }
            }
        }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    /** Creator rows for browse mode — narrowed to the chosen category and hide-completed state. */
    val rows: StateFlow<List<ChannelSection>> =
        combine(loadedSections, _filters, takenVideos) { sections, filters, taken ->
            ClassFiltering.rows(sections, filters, taken.keys).filter { it.videos.isNotEmpty() }
        }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** The flat grid, or `null` while the tab should show creator rows instead. */
    val gridVideos: StateFlow<List<Video>?> =
        combine(loadedSections, _filters, shuffleSeed, takenVideos) { sections, filters, seed, taken ->
            if (filters.isDefaultBrowse) {
                null
            } else {
                ClassFiltering.grid(sections, filters, Random(seed), taken.keys)
            }
        }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun setCategory(category: CategoryFilter) {
        _filters.value = _filters.value.copy(category = category)
    }

    fun setSort(sort: ClassSort) {
        if (sort == ClassSort.Random) shuffleSeed.value = random.nextLong()
        _filters.value = _filters.value.copy(sort = sort)
    }

    fun setLength(length: LengthFilter) {
        _filters.value = _filters.value.copy(length = length)
    }

    /** Shows every class of [length], newest first, dropping a category or sort left from an earlier visit. */
    fun showLength(length: LengthFilter) {
        _filters.value = ClassFilters(length = length, hideTaken = _filters.value.hideTaken)
    }

    fun setHideTaken(hide: Boolean) {
        _filters.value = _filters.value.copy(hideTaken = hide)
    }

    /**
     * A uniformly random class from everything the current filters allow — the Random Ride
     * button. Returns `null` when nothing matches (button is disabled in that state), and
     * deliberately ignores the *sort*, which only affects presentation order. Only [Video.startable]
     * videos are eligible, so Random Ride never lands the rider on a class that won't start.
     */
    fun randomVideo(): Video? =
        ClassFiltering.grid(
            loadedSections.value,
            _filters.value.copy(sort = ClassSort.Newest),
            random,
            takenVideos.value.keys,
        ).filter { it.startable }.randomOrNull(random)

    /**
     * Requests a random eligible class using the same session rules as a selected class.
     */
    fun startRandomRide(): RideEntryResult = randomVideo()?.let { startRideForVideo(it) } ?: RideEntryResult.Rejected

    /**
     * Fetches (or re-fetches) all configured channels. Safe to call repeatedly — in particular,
     * every time the rider returns to the Classes tab, since `ClassesScreen`'s
     * `LaunchedEffect(Unit) { refresh() }` re-fires on every recomposition of that effect scope
     * (tab re-entry, returning from a ride, etc.), not just the first.
     *
     * Only resets to [ClassesUiState.Loading] on a cold start — when nothing has loaded yet.
     * Once something is loaded, a re-fetch keeps showing it while the new one is in flight
     * rather than blanking the tab to a full-screen spinner on every single visit; the eventual
     * [ClassesUiState.Loaded] write below still replaces it once the new fetch completes.
     */
    suspend fun refresh() {
        _uiState.update { (it as? ClassesUiState.Loaded)?.copy(refreshing = true) ?: ClassesUiState.Loading }
        try {
            val sections = contentRepository.channelSections()
            _uiState.value = ClassesUiState.Loaded(
                sections = sections,
                anyRefreshFailed = sections.any { it.refreshFailed },
            )
        } finally {
            // Leaving the tab cancels the fetch; don't come back to a spinner that isn't doing anything.
            _uiState.update { (it as? ClassesUiState.Loaded)?.copy(refreshing = false) ?: it }
        }
    }

    /**
     * Starts a ride session for the active profile ahead of navigating to the in-app video
     * player, returns to the same class, or reports a conflict or pending summary. The video's
     * id is recorded on the persisted ride for the "taken" badges.
     *
     * A video that can't be verified ([refusesUnverified]) is refused with a transient [messages]
     * notice, and stays refused until a page fetch re-verifies it.
     *
     * @param from where the rider picked the class, which only telemetry tells apart.
     */
    fun startRideForVideo(video: Video, from: ClassSource = ClassSource.CLASSES): RideEntryResult {
        val profileId = activeProfileHolder.activeProfileId.value ?: return RideEntryResult.Rejected
        if (rideSessionManager.refusesUnverified(video, profileId)) {
            _messages.tryEmit(UNVERIFIED_CLASS_MESSAGE)
            return RideEntryResult.Rejected
        }
        val classInfo = ClassInfo(video.title, video.channelName, video.durationSec)
        val entry = when (from) {
            ClassSource.HOME -> RideEntry.HOME_RIDE_AGAIN
            ClassSource.HISTORY -> RideEntry.HISTORY_RIDE_AGAIN
            ClassSource.CLASSES -> RideEntry.CLASSES
            ClassSource.CREATOR -> RideEntry.CREATOR
        }
        val result = rideSessionManager.requestRide(profileId, video.id, classInfo, entry, routeLoaded())
        if (result is RideEntryResult.Started) reportClassStart(video, from)
        return result
    }

    /** `class_start`: the channel comes from the row the class was listed in (matched by video id). */
    private fun reportClassStart(video: Video, source: ClassSource) {
        runCatching {
            val section = loadedSections.value.firstOrNull { s -> s.videos.any { it.id == video.id } }
            if (section != null) {
                val (channel, channelSource) = channelFor(section.channelId, section.sourceType, section.channelName)
                classTelemetry.start(channel, channelSource, section.category, source)
            } else {
                // Not in any loaded row: taken again from Home or History, maybe before the rows ever loaded. The video's own
                // channel name could be a playlist uploader's, which must never be sent, so it goes as unknown.
                classTelemetry.start(
                    ChannelName.of(""), ChannelSource.CUSTOM, ContentCategory.Scenic, source,
                )
            }
        }
    }
}
