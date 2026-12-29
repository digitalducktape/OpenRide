package dev.digitalducktape.openride.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import dev.digitalducktape.openride.core.content.Video
import dev.digitalducktape.openride.core.data.Profile
import dev.digitalducktape.openride.core.ride.GuidedAudioPrefs
import dev.digitalducktape.openride.core.ride.GuidedTonePlayer
import dev.digitalducktape.openride.core.ride.IntervalWorkout
import dev.digitalducktape.openride.core.ride.RideEntryResult
import dev.digitalducktape.openride.core.ride.RideGoal
import dev.digitalducktape.openride.ui.classes.ClassTake
import dev.digitalducktape.openride.ui.classes.ClassTakes
import dev.digitalducktape.openride.ui.classes.LengthFilter
import dev.digitalducktape.openride.ui.classes.classByline
import dev.digitalducktape.openride.ui.classes.previewVideos
import dev.digitalducktape.openride.ui.designsystem.BikePreview
import dev.digitalducktape.openride.ui.designsystem.OrColors
import dev.digitalducktape.openride.ui.designsystem.OrShapes
import dev.digitalducktape.openride.ui.designsystem.OrSize
import dev.digitalducktape.openride.ui.designsystem.OrSpacing
import dev.digitalducktape.openride.ui.designsystem.OrType
import dev.digitalducktape.openride.ui.designsystem.component.OrAccentButton
import dev.digitalducktape.openride.ui.designsystem.component.OrBetaBadge
import dev.digitalducktape.openride.ui.designsystem.component.OrChip
import dev.digitalducktape.openride.ui.designsystem.component.OrEyebrow
import dev.digitalducktape.openride.ui.designsystem.component.OrLabel
import dev.digitalducktape.openride.ui.designsystem.component.OrPrimaryButton
import dev.digitalducktape.openride.ui.designsystem.component.OrSecondaryButton
import dev.digitalducktape.openride.ui.designsystem.component.OrTile
import dev.digitalducktape.openride.ui.theme.OpenRideTheme

/**
 * Home tab, connected to its [HomeViewModel] (the Route half of docs/MAIN_UI_REFRESH.md §2's
 * Route/Screen split). The shared entry handler resolves the requested workout and any conflict;
 * the class actions belong to the shell, which has the class catalog.
 */
@Composable
fun HomeRoute(
    viewModel: HomeViewModel,
    onRideRequest: (() -> RideEntryResult) -> Unit,
    onRideAgain: (Video) -> Unit,
    onOpenClass: (Video) -> Unit,
    onBrowseClasses: (LengthFilter) -> Unit,
    onOpenGames: () -> Unit,
    modifier: Modifier = Modifier,
    onStartFtpTest: (() -> Unit)? = null,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val audioPrefs by viewModel.audioPrefs.collectAsStateWithLifecycle()
    HomeScreen(
        uiState = uiState,
        onStartRide = { onRideRequest(viewModel::returnOrStartRide) },
        onStartNewJustRide = { onRideRequest(viewModel::startQuickRide) },
        onSetGoal = viewModel::setGoal,
        lastIntervals = { viewModel.lastIntervals },
        audioPrefs = audioPrefs,
        onSetAudioMuted = viewModel::setAudioMuted,
        onPreviewSound = GuidedTonePlayer::playPreview,
        onUseIntervals = viewModel::useIntervals,
        onStartFtpTest = onStartFtpTest,
        onRideAgain = onRideAgain,
        onOpenClass = onOpenClass,
        onBrowseClasses = onBrowseClasses,
        onOpenGames = onOpenGames,
        modifier = modifier,
    )
}

/**
 * Home tab (PRD P0-7), stateless, under the shared top bar (which carries the rider): the week so
 * far, then *Ride again* (the rider's last class, with the result to beat, and the ones before it) beside *Just ride*,
 * which holds the screen's one primary action, **Start ride**, under its time goals, and *Games*
 * (BETA) under that. Along the bottom, classes by length.
 *
 * Laid out for the 1280 × 528 dp between the top and bottom bars; the tiles take whatever height
 * is left, so the shell's notices (update, sensors offline) fit above without scrolling. A notice
 * takes the room for the Games tile, so Games is then a button beside the class lengths.
 */
@Composable
fun HomeScreen(
    uiState: HomeUiState,
    onStartRide: () -> Unit,
    onSetGoal: (RideGoal) -> Unit,
    onRideAgain: (Video) -> Unit,
    onOpenClass: (Video) -> Unit,
    onBrowseClasses: (LengthFilter) -> Unit,
    onOpenGames: () -> Unit,
    modifier: Modifier = Modifier,
    onStartNewJustRide: () -> Unit = onStartRide,
    lastIntervals: () -> IntervalWorkout = { IntervalWorkout.FourByFour },
    audioPrefs: GuidedAudioPrefs = GuidedAudioPrefs(),
    onSetAudioMuted: (Boolean) -> Unit = {},
    onPreviewSound: (suspend () -> Unit)? = null,
    onUseIntervals: (IntervalWorkout) -> Unit = {},
    onStartFtpTest: (() -> Unit)? = null,
) {
    var showGoalDialog by remember { mutableStateOf(false) }
    var showIntervalDialog by remember { mutableStateOf(false) }
    LaunchedEffect(uiState.goalEditingEnabled) {
        if (!uiState.goalEditingEnabled) {
            showGoalDialog = false
            showIntervalDialog = false
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .padding(start = OrSpacing.ScreenGutter, end = OrSpacing.ScreenGutter, bottom = OrSpacing.md),
    ) {
        val roomForGames = maxHeight >= GamesTileFitsFrom
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(OrSpacing.md),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(OrSpacing.lg),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = uiState.rides?.weekLabel.orEmpty(),
                    style = OrType.Body,
                    color = OrColors.OnSurfaceMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                uiState.rides?.lifetimeDistanceLabel?.let { lifetime ->
                    Text(
                        text = lifetime,
                        style = OrType.Body,
                        color = OrColors.OnSurfaceMuted,
                        maxLines = 1,
                    )
                }
            }
            Row(
                // Both tiles share whatever height the shell leaves (less when a notice shows above),
                // so Start sits low, near the rider's hand, and nothing ever scrolls.
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                horizontalArrangement = Arrangement.spacedBy(OrSpacing.lg),
            ) {
                RideAgainTile(
                    rides = uiState.rides,
                    onRideAgain = onRideAgain,
                    onOpenClass = onOpenClass,
                    onBrowseClasses = { onBrowseClasses(LengthFilter.Any) },
                    modifier = Modifier.weight(4f).fillMaxHeight(),
                )
                Column(
                    modifier = Modifier.weight(3f).fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(OrSpacing.md),
                ) {
                    JustRideTile(
                        uiState = uiState,
                        onStartRide = onStartRide,
                        onStartNewJustRide = onStartNewJustRide,
                        onSetGoal = onSetGoal,
                        onOtherGoal = { showGoalDialog = true },
                        onIntervals = { showIntervalDialog = true },
                        modifier = Modifier.fillMaxWidth().weight(1f),
                    )
                    if (roomForGames) GamesTile(onOpenGames = onOpenGames)
                }
            }
            BrowseTile(onBrowseClasses = onBrowseClasses, onOpenGames = onOpenGames.takeUnless { roomForGames })
        }
    }

    if (showIntervalDialog && uiState.goalEditingEnabled) {
        IntervalDialog(
            initial = remember { lastIntervals() },
            audioPrefs = audioPrefs,
            onSetMuted = onSetAudioMuted,
            onPreviewSound = onPreviewSound,
            onStartFtpTest = onStartFtpTest?.let { start ->
                {
                    showIntervalDialog = false
                    start()
                }
            },
            onDismiss = { showIntervalDialog = false },
            onUse = { workout ->
                onUseIntervals(workout)
                showIntervalDialog = false
            },
        )
    }

    if (showGoalDialog && uiState.goalEditingEnabled) {
        GoalDialog(
            currentGoal = uiState.goal,
            onDismiss = { showGoalDialog = false },
            onSave = { newGoal ->
                onSetGoal(newGoal)
                showGoalDialog = false
            },
        )
    }
}

/** The rider's last class, one tap from starting. Empty while [rides] loads, so nothing flashes past. */
@Composable
private fun RideAgainTile(
    rides: HomeRides?,
    onRideAgain: (Video) -> Unit,
    onOpenClass: (Video) -> Unit,
    onBrowseClasses: () -> Unit,
    modifier: Modifier = Modifier,
) {
    OrTile(modifier = modifier, contentPadding = PaddingValues(OrSpacing.lg)) {
        if (rides == null) return@OrTile
        OrEyebrow(text = "Ride again", color = OrColors.Accent)
        val again = rides.rideAgain
        if (again == null) {
            Text(
                text = "Your last class will be here",
                style = OrType.Title,
                color = OrColors.OnBackground,
                modifier = Modifier.padding(top = OrSpacing.sm),
            )
            Text(
                text = "Finish one, then take it again and try to beat it.",
                style = OrType.Body,
                color = OrColors.OnSurfaceMuted,
                modifier = Modifier.padding(top = OrSpacing.xs),
            )
            Spacer(modifier = Modifier.weight(1f))
            OrAccentButton(text = "Browse classes", onClick = onBrowseClasses, modifier = Modifier.fillMaxWidth())
            return@OrTile
        }
        BoxWithConstraints(modifier = Modifier.weight(1f).padding(top = OrSpacing.md)) {
            // A notice above, or a rider with one class so far, leaves the last class the whole tile.
            val room = (maxHeight - CompactHeight - OrSpacing.md) / (RecentRowHeight + OrSpacing.sm)
            val recent = rides.recent.take(room.toInt().coerceAtLeast(0))
            val compact = recent.isNotEmpty()
            Column(verticalArrangement = Arrangement.spacedBy(OrSpacing.sm)) {
                Row(
                    modifier = if (compact) Modifier.padding(bottom = OrSpacing.sm).height(CompactHeight) else Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(OrSpacing.lg),
                ) {
                    ClassThumbnail(again.video, Modifier.heightIn(max = if (compact) CompactHeight else ThumbnailHeight))
                    Column(modifier = Modifier.weight(1f)) {
                        RideAgainText(again, modifier = Modifier.weight(1f))
                        if (compact) RideAgainButtons(again, onRideAgain, onOpenClass)
                    }
                }
                if (!compact) RideAgainButtons(again, onRideAgain, onOpenClass, modifier = Modifier.padding(top = OrSpacing.sm))
                recent.forEach { RecentClassRow(it, onRideAgain, onOpenClass) }
            }
        }
    }
}

@Composable
private fun ClassThumbnail(video: Video, modifier: Modifier = Modifier) = AsyncImage(
    model = video.thumbnailUrl,
    contentDescription = null,
    contentScale = ContentScale.Crop,
    modifier = modifier
        .aspectRatio(16f / 9f, matchHeightConstraintsFirst = true)
        .clip(OrShapes.Small)
        .background(OrColors.SurfaceRaised),
)

@Composable
private fun RideAgainText(again: RideAgain, modifier: Modifier = Modifier) = BoxWithConstraints(modifier = modifier) {
    val roomForCreator = maxHeight >= CreatorFitsFrom
    Column {
        Text(text = again.video.title, style = OrType.Subtitle, color = OrColors.OnBackground, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(text = again.resultLabel, style = OrType.Body, color = OrColors.OnBackground, modifier = Modifier.padding(top = OrSpacing.xs))
        if (roomForCreator) {
            Text(
                text = classByline(again.video),
                style = OrType.Caption,
                color = OrColors.OnSurfaceMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun RideAgainButtons(again: RideAgain, onRideAgain: (Video) -> Unit, onOpenClass: (Video) -> Unit, modifier: Modifier = Modifier) =
    Row(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(OrSpacing.md)) {
        OrAccentButton(text = again.actionLabel, onClick = { onRideAgain(again.video) }, modifier = Modifier.weight(1f))
        OrSecondaryButton(text = "Details", onClick = { onOpenClass(again.video) })
    }

/** An earlier class: tap it for its page, or the button to start it. */
@Composable
private fun RecentClassRow(again: RideAgain, onRideAgain: (Video) -> Unit, onOpenClass: (Video) -> Unit) = Row(
    modifier = Modifier
        .fillMaxWidth()
        .height(RecentRowHeight)
        .clip(OrShapes.Small)
        .background(OrColors.SurfaceRaised)
        .clickable(role = Role.Button) { onOpenClass(again.video) }
        .padding(end = RecentRowInset),
    horizontalArrangement = Arrangement.spacedBy(OrSpacing.md),
    verticalAlignment = Alignment.CenterVertically,
) {
    ClassThumbnail(again.video, Modifier.fillMaxHeight())
    Column(modifier = Modifier.weight(1f)) {
        Text(text = again.video.title, style = OrType.Body.copy(fontWeight = FontWeight.SemiBold), color = OrColors.OnBackground, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(text = again.resultLabel, style = OrType.Caption, color = OrColors.OnSurfaceMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    OrSecondaryButton(text = "Ride again", onClick = { onRideAgain(again.video) })
}

@Composable
private fun JustRideTile(
    uiState: HomeUiState,
    onStartRide: () -> Unit,
    onStartNewJustRide: () -> Unit,
    onSetGoal: (RideGoal) -> Unit,
    onOtherGoal: () -> Unit,
    onIntervals: () -> Unit,
    modifier: Modifier = Modifier,
) {
    OrTile(modifier = modifier, contentPadding = PaddingValues(OrSpacing.lg)) {
        OrEyebrow(text = "Just ride", color = OrColors.Accent)
        Text(
            text = uiState.justRideTitle,
            style = OrType.Title,
            color = OrColors.OnBackground,
            modifier = Modifier.padding(top = OrSpacing.sm),
        )
        // A ride under way keeps the goal it started with.
        if (uiState.goalEditingEnabled) {
            GoalChips(uiState, onSetGoal, onOtherGoal, onIntervals, modifier = Modifier.padding(top = OrSpacing.md))
        }
        Spacer(modifier = Modifier.weight(1f))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(OrSpacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OrPrimaryButton(
                text = uiState.rideActionLabel,
                onClick = onStartRide,
                modifier = Modifier.weight(1f),
            )
            if (uiState.classInProgress) {
                OrSecondaryButton(text = "Start Just Ride", onClick = onStartNewJustRide, modifier = Modifier.height(OrSize.PrimaryAction))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GoalChips(
    uiState: HomeUiState,
    onSetGoal: (RideGoal) -> Unit,
    onOtherGoal: () -> Unit,
    onIntervals: () -> Unit,
    modifier: Modifier,
) {
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(OrSpacing.sm),
        verticalArrangement = Arrangement.spacedBy(OrSpacing.sm),
    ) {
        OrChip(text = "None", selected = uiState.goal == RideGoal.None, onClick = { onSetGoal(RideGoal.None) })
        HomeUiState.GOAL_MINUTES.forEach { minutes ->
            val goal = HomeUiState.minutesGoal(minutes)
            val last = minutes == HomeUiState.GOAL_MINUTES.last()
            OrChip(
                text = if (last) "$minutes min" else "$minutes",
                selected = uiState.goal == goal,
                onClick = { onSetGoal(goal) },
                modifier = Modifier.semantics { contentDescription = "$minutes minute goal" },
            )
        }
        OrChip(text = uiState.otherGoalLabel, selected = uiState.hasOtherGoal, onClick = onOtherGoal)
        OrChip(text = uiState.intervalsLabel, selected = uiState.hasGuidedGoal, onClick = onIntervals)
    }
}

/** The way into Games, under Just ride. The whole tile opens it, like its button. */
@Composable
private fun GamesTile(onOpenGames: () -> Unit, modifier: Modifier = Modifier) {
    OrTile(
        modifier = modifier.fillMaxWidth(),
        onClick = onOpenGames,
        contentPadding = PaddingValues(horizontal = OrSpacing.lg, vertical = OrSpacing.md),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(OrSpacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(horizontalArrangement = Arrangement.spacedBy(OrSpacing.md), verticalAlignment = Alignment.CenterVertically) {
                    OrEyebrow(text = "🎮  Games", color = OrColors.Accent)
                    OrBetaBadge()
                }
                Text(
                    text = "Play your workout",
                    style = OrType.Title,
                    color = OrColors.OnBackground,
                    modifier = Modifier.padding(top = OrSpacing.xs),
                )
            }
            OrSecondaryButton(text = "Enter Games", onClick = onOpenGames)
        }
    }
}

/** Classes by length, and the way into Games when its tile doesn't fit ([onOpenGames] is null when it does). */
@Composable
private fun BrowseTile(onBrowseClasses: (LengthFilter) -> Unit, onOpenGames: (() -> Unit)?, modifier: Modifier = Modifier) {
    OrTile(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = OrSpacing.lg, vertical = OrSpacing.sm + OrSpacing.xs),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(OrSpacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OrLabel(text = "Classes", style = OrType.Subtitle, color = OrColors.OnBackground)
            BrowseLengths.forEach { length ->
                OrSecondaryButton(text = length.label.removePrefix("About "), onClick = { onBrowseClasses(length) })
            }
            if (onOpenGames != null) {
                Spacer(modifier = Modifier.weight(1f))
                OrBetaBadge()
                OrSecondaryButton(text = "Games", onClick = onOpenGames)
            }
        }
    }
}

/** With less height than this, the Games tile would push Start ride off the Just ride tile. */
private val GamesTileFitsFrom = 460.dp

private val ThumbnailHeight = 190.dp

/** The last class with others listed under it, its buttons beside the picture. */
private val CompactHeight = 148.dp
private val RecentRowHeight = 62.dp
private val RecentRowInset = 7.dp

/** Two notices above leave the tile less than this, and the creator's line would be cut in half. */
private val CreatorFitsFrom = 110.dp
private val BrowseLengths = listOf(LengthFilter.About20, LengthFilter.About30, LengthFilter.About45, LengthFilter.About60)

private val previewRider = Profile(
    id = 1,
    name = "Sam",
    avatarEmoji = "🚴",
    avatarColor = 0xFF3D7BD9.toInt(),
    weightKg = null,
    ftp = 210,
)

@BikePreview
@Composable
private fun HomeScreenPreview() {
    val best = ClassTake("Dec 9", "268 kJ", isBest = true)
    OpenRideTheme {
        HomeScreen(
            uiState = HomeUiState(
                profile = previewRider,
                goal = RideGoal.Duration(30 * 60),
                rides = HomeRides(
                    weekLabel = "This week: 2 rides · 62 min · 541 kJ",
                    rideAgain = RideAgain(previewVideos.first(), ClassTakes(listOf(best), best)),
                ),
            ),
            onStartRide = {},
            onSetGoal = {},
            onRideAgain = {},
            onOpenClass = {},
            onBrowseClasses = {},
            onOpenGames = {},
        )
    }
}
