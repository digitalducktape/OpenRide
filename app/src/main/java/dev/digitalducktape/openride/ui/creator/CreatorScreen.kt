package dev.digitalducktape.openride.ui.creator

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.digitalducktape.openride.core.ride.RideEntryResult
import dev.digitalducktape.openride.core.content.PlaylistSummary
import dev.digitalducktape.openride.core.content.Video
import dev.digitalducktape.openride.ui.classes.VideoShelf
import dev.digitalducktape.openride.ui.designsystem.BikePreview
import dev.digitalducktape.openride.ui.designsystem.OrColors
import dev.digitalducktape.openride.ui.designsystem.OrIcons
import dev.digitalducktape.openride.ui.designsystem.OrSize
import dev.digitalducktape.openride.ui.designsystem.OrSpacing
import dev.digitalducktape.openride.ui.designsystem.OrType
import dev.digitalducktape.openride.ui.designsystem.component.OrBanner
import dev.digitalducktape.openride.ui.designsystem.component.OrBannerTone
import dev.digitalducktape.openride.ui.designsystem.component.OrEmptyState
import dev.digitalducktape.openride.ui.designsystem.component.OrIconButton
import dev.digitalducktape.openride.ui.designsystem.component.OrLoading
import dev.digitalducktape.openride.ui.designsystem.component.OrScreenHeader
import dev.digitalducktape.openride.ui.designsystem.component.OrSpinner
import dev.digitalducktape.openride.ui.theme.OpenRideTheme
import kotlinx.coroutines.launch

/**
 * A creator's page, connected to its [CreatorViewModel] (the Route half of the Route/Screen
 * split): loads the creator on entry and resolves class entry through the shared ride handler.
 */
@Composable
fun CreatorRoute(
    viewModel: CreatorViewModel,
    onRideRequest: (() -> RideEntryResult) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val takenVideos by viewModel.takenVideos.collectAsStateWithLifecycle(initialValue = emptyMap())

    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { viewModel.load() }

    val context = LocalContext.current
    LaunchedEffect(Unit) {
        viewModel.messages.collect { message -> Toast.makeText(context, message, Toast.LENGTH_SHORT).show() }
    }

    CreatorScreen(
        uiState = uiState,
        takenVideos = takenVideos,
        onVideoSelected = { video -> onRideRequest { viewModel.startRideForVideo(video) } },
        onPlaylistVisible = { playlistId -> viewModel.loadPlaylist(playlistId) },
        onRefresh = { scope.launch { viewModel.load() } },
        onBack = onBack,
        modifier = modifier,
    )
}

/**
 * A creator's page, stateless, reached by tapping their shelf name on the Classes tab: a header
 * with Back and their name, then a LATEST shelf of their recent classes and one shelf per
 * playlist they've curated. Back is always there, even when the creator has gone.
 */
@Composable
fun CreatorScreen(
    uiState: CreatorUiState,
    takenVideos: Map<String, Long>,
    onVideoSelected: (Video) -> Unit,
    onPlaylistVisible: suspend (String) -> Unit,
    onRefresh: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(OrColors.Background)
            .padding(start = OrSpacing.ScreenGutter, end = OrSpacing.ScreenGutter, bottom = OrSpacing.lg),
    ) {
        OrScreenHeader(
            title = (uiState as? CreatorUiState.Loaded)?.displayName ?: "Creator",
            onBack = onBack,
            backLabel = "Classes",
            actions = {
                if (uiState is CreatorUiState.Loaded) {
                    OrIconButton(icon = OrIcons.Refresh, contentDescription = "Refresh classes", onClick = onRefresh)
                }
            },
        )
        when (uiState) {
            CreatorUiState.Loading -> OrLoading()
            // A rider stranded here (their source was deleted while they navigated) still has Back.
            CreatorUiState.NotFound -> OrEmptyState(message = "That creator is no longer in your catalog")
            is CreatorUiState.Loaded -> LoadedCreator(
                state = uiState,
                takenVideos = takenVideos,
                onVideoSelected = onVideoSelected,
                onPlaylistVisible = onPlaylistVisible,
            )
        }
    }
}

@Composable
private fun LoadedCreator(
    state: CreatorUiState.Loaded,
    takenVideos: Map<String, Long>,
    onVideoSelected: (Video) -> Unit,
    onPlaylistVisible: suspend (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(OrSpacing.sm)) {
        if (state.refreshFailed) {
            OrBanner(text = "Couldn't refresh this creator. Showing the last saved list", tone = OrBannerTone.Warning)
        }
        LazyColumn(contentPadding = PaddingValues(bottom = OrSpacing.lg)) {
            item {
                VideoShelf(
                    title = "Latest",
                    videos = state.latest,
                    takenVideos = takenVideos,
                    onVideoSelected = onVideoSelected,
                )
            }
            items(state.playlistRows, key = { it.playlist.id }) { row ->
                LaunchedEffect(row.playlist.id) {
                    if (PlaylistShelf.needsLoad(row)) onPlaylistVisible(row.playlist.id)
                }
                val shelf = PlaylistShelf.of(row)
                VideoShelf(
                    title = row.playlist.title,
                    videos = row.videos,
                    takenVideos = takenVideos,
                    onVideoSelected = onVideoSelected,
                    body = when (shelf) {
                        PlaylistShelf.Loading -> {
                            { OrSpinner(modifier = Modifier.padding(top = OrSpacing.sm), size = OrSize.IconInline + OrSpacing.xs) }
                        }
                        PlaylistShelf.Failed -> {
                            {
                                Box(Modifier.fillMaxWidth().padding(top = OrSpacing.xs)) {
                                    Text(text = PlaylistShelf.Failed.MESSAGE, style = OrType.Body, color = OrColors.OnSurfaceMuted)
                                }
                            }
                        }
                        PlaylistShelf.Videos -> null
                    },
                )
            }
        }
    }
}

@BikePreview
@Composable
private fun CreatorScreenPreview() {
    val video = Video("a", "45 min climb, steady tempo", "", "Hill Club", 45 * 60, 1)
    OpenRideTheme {
        CreatorScreen(
            uiState = CreatorUiState.Loaded(
                displayName = "Hill Club",
                latest = listOf(video, video.copy(id = "b", title = "20 min intervals")),
                playlistRows = listOf(
                    PlaylistRow(PlaylistSummary("p1", "Climbs", "", 12), isLoading = true),
                    PlaylistRow(PlaylistSummary("p2", "Recovery", "", 4), loadFailed = true),
                ),
                refreshFailed = true,
            ),
            takenVideos = emptyMap(),
            onVideoSelected = {},
            onPlaylistVisible = {},
            onRefresh = {},
            onBack = {},
        )
    }
}
