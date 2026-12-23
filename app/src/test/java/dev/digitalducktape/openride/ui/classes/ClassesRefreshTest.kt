package dev.digitalducktape.openride.ui.classes

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.digitalducktape.openride.ui.creator.CreatorScreen
import dev.digitalducktape.openride.ui.creator.CreatorUiState
import dev.digitalducktape.openride.ui.theme.OpenRideTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w1280dp-h672dp-land-hdpi")
class ClassesRefreshTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun `the Classes tab offers Refresh, and a spinner while it works`() {
        var refreshing by mutableStateOf(false)
        var refreshes = 0
        compose.mainClock.autoAdvance = false // the spinner never goes idle
        compose.setContent {
            OpenRideTheme {
                ClassesScreen(
                    state = ClassesScreenState(ClassesBody.Shelves(emptyList()), refreshing = refreshing),
                    onCategorySelected = {},
                    onSortSelected = {},
                    onLengthSelected = {},
                    onHideTakenToggled = {},
                    onVideoSelected = {},
                    onOpenCreator = {},
                    onRetry = { refreshes++ },
                )
            }
        }
        compose.onNodeWithContentDescription("Refresh classes").performClick()
        compose.mainClock.advanceTimeBy(100)
        assertEquals(1, refreshes)

        refreshing = true
        Snapshot.sendApplyNotifications() // with the clock paused, nothing else does
        compose.mainClock.advanceTimeBy(100)
        compose.onNodeWithContentDescription("Refresh classes").assertDoesNotExist()

        refreshing = false
        Snapshot.sendApplyNotifications()
        compose.mainClock.advanceTimeBy(100)
        compose.onNodeWithContentDescription("Refresh classes").assertIsDisplayed()
    }

    @Test
    fun `a creator's page offers Refresh`() {
        var refreshes = 0
        compose.setContent {
            OpenRideTheme {
                CreatorScreen(
                    uiState = CreatorUiState.Loaded("Hill Club", emptyList(), emptyList(), refreshFailed = false),
                    takenVideos = emptyMap(),
                    onVideoSelected = {},
                    onPlaylistVisible = {},
                    onRefresh = { refreshes++ },
                    onBack = {},
                )
            }
        }
        compose.onNodeWithContentDescription("Refresh classes").performClick()
        assertEquals(1, refreshes)
    }
}
