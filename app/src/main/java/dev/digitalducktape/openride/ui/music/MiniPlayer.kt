package dev.digitalducktape.openride.ui.music

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import coil.compose.AsyncImage
import dev.digitalducktape.openride.appContainer
import dev.digitalducktape.openride.core.music.MusicApp
import dev.digitalducktape.openride.core.music.MusicApps
import dev.digitalducktape.openride.core.telemetry.MusicAppMapping
import dev.digitalducktape.openride.core.telemetry.MusicPlayerOpen
import dev.digitalducktape.openride.core.telemetry.MusicAppChosen
import dev.digitalducktape.openride.core.telemetry.MusicSetup
import dev.digitalducktape.openride.core.telemetry.MusicSetupChoice
import dev.digitalducktape.openride.core.telemetry.MusicSurface
import dev.digitalducktape.openride.core.telemetry.NotificationAccessReporter
import dev.digitalducktape.openride.core.telemetry.trackSafely
import dev.digitalducktape.openride.core.music.NowPlaying
import dev.digitalducktape.openride.core.music.NowPlayingMonitor
import dev.digitalducktape.openride.ui.designsystem.OrColors
import dev.digitalducktape.openride.ui.designsystem.OrIcons
import dev.digitalducktape.openride.ui.designsystem.OrShapes
import dev.digitalducktape.openride.ui.designsystem.OrSize
import dev.digitalducktape.openride.ui.designsystem.OrSpacing
import dev.digitalducktape.openride.ui.designsystem.OrType
import dev.digitalducktape.openride.ui.designsystem.component.OrAccentButton
import dev.digitalducktape.openride.ui.designsystem.component.OrLabel
import dev.digitalducktape.openride.ui.designsystem.component.OrSecondaryButton
import kotlinx.coroutines.delay

/** Provided by MainActivity so any screen can show the player without threading it through. */
val LocalNowPlaying = compositionLocalOf<NowPlayingMonitor?> { null }

/**
 * The rider's music in the top bar, from whatever app is playing it (Android's media sessions;
 * no per-service integration): art, song and artist, with previous / play-pause / next. Tapping
 * the song brings the app forward, to change playlist there; Spotify, Apple Music and Pandora
 * don't let another app browse their libraries (bike test, 2026-10-27).
 *
 * With nothing playing it is one button: music setup at first, then the rider's music app. Just
 * Ride has the larger [NowPlayingPanel]; a class video has this one
 * only while the rider has muted the class (#72), since otherwise its own sound is the point.
 */
@Composable
fun MiniPlayer(
    modifier: Modifier = Modifier,
    monitor: NowPlayingMonitor? = LocalNowPlaying.current,
    surface: MusicSurface = MusicSurface.TOP_BAR,
) {
    if (monitor == null) return
    val openApp = rememberOpenPlayingApp(monitor, surface)
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { monitor.refresh() }
    val playing by monitor.nowPlaying.collectAsState()

    val current = playing
    if (current == null) {
        OpenMusicAppButton(monitor, surface, modifier)
        return
    }
    // A fixed width, so the controls stay put as titles change length; long ones scroll.
    Row(
        modifier = modifier
            .width(CompactWidth)
            .clip(OrShapes.Small)
            .background(OrColors.Surface),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .clickable(onClickLabel = "Open the music app", onClick = openApp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(OrSpacing.sm + OrSpacing.xs),
        ) {
            AlbumArt(current, CompactArt)
            Column(modifier = Modifier.weight(1f)) {
                ScrollingText(current.title, OrType.Subtitle, OrColors.OnBackground)
                if (current.artist.isNotBlank()) ScrollingText(current.artist, OrType.Body, OrColors.OnSurfaceMuted)
            }
        }
        TransportButtons(current, monitor, CompactArt, CompactIcon)
    }
}

/**
 * Narrow vertical music controls sized for [VideoRideScreen]'s 128 dp right pillarbox gutter,
 * tucked directly beneath the Music button so active playback controls never overlap YouTube's
 * embedded player.
 */
@Composable
fun GutterMiniPlayer(
    modifier: Modifier = Modifier,
    monitor: NowPlayingMonitor? = LocalNowPlaying.current,
    surface: MusicSurface = MusicSurface.VIDEO_RIDE,
) {
    if (monitor == null) return
    val openApp = rememberOpenPlayingApp(monitor, surface)
    val tracker = LocalContext.current.appContainer.rideTelemetryTracker
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { monitor.refresh() }
    val current by monitor.nowPlaying.collectAsState()
    val playing = current ?: return

    fun controlled(action: () -> Unit): () -> Unit = {
        tracker.markMusicControl()
        action()
    }

    GutterMiniPlayerCard(
        playing = playing,
        onOpenApp = openApp,
        onPrevious = controlled(monitor::previous),
        onPlayPause = controlled(monitor::playPause),
        onNext = controlled(monitor::next),
        modifier = modifier,
    )
}

/**
 * Vertical 48x48 dp transport buttons (Previous / Play-Pause / Next) sized for [VideoRideScreen]'s
 * fixed 64 dp fullscreen right rail so riders can pause or skip tracks without shifting or
 * resizing the 16:9 YouTube player.
 */
@Composable
fun FullscreenRailMusicControls(
    modifier: Modifier = Modifier,
    monitor: NowPlayingMonitor? = LocalNowPlaying.current,
    surface: MusicSurface = MusicSurface.VIDEO_RIDE,
) {
    if (monitor == null) return
    val openApp = rememberOpenPlayingApp(monitor, surface)
    val tracker = LocalContext.current.appContainer.rideTelemetryTracker
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { monitor.refresh() }
    val current by monitor.nowPlaying.collectAsState()
    val playing = current ?: return

    fun controlled(action: () -> Unit): () -> Unit = {
        tracker.markMusicControl()
        action()
    }

    FullscreenRailTransportColumn(
        playing = playing,
        onOpenApp = openApp,
        onPrevious = controlled(monitor::previous),
        onPlayPause = controlled(monitor::playPause),
        onNext = controlled(monitor::next),
        modifier = modifier,
    )
}

@Composable
internal fun FullscreenRailTransportColumn(
    playing: NowPlaying,
    onOpenApp: () -> Unit,
    onPrevious: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(OrSpacing.sm + OrSpacing.xs),
    ) {
        Box(
            modifier = Modifier
                .width(32.dp)
                .height(1.dp)
                .background(OrColors.Divider),
        )
        Box(
            modifier = Modifier
                .size(OrSize.Button)
                .clip(OrShapes.Small)
                .border(1.dp, OrColors.Outline, OrShapes.Small)
                .clickable(onClickLabel = "Open the music app", onClick = onOpenApp),
            contentAlignment = Alignment.Center,
        ) {
            if (playing.art != null || playing.artUri != null) {
                AlbumArt(playing, OrSize.Button)
            } else {
                ArtPlaceholder(OrSize.Button)
            }
        }
        IconButton(
            onClick = onPrevious,
            enabled = playing.canPrevious,
            modifier = Modifier
                .size(OrSize.Button)
                .clip(OrShapes.Small)
                .background(OrColors.Surface)
                .border(1.dp, OrColors.Outline, OrShapes.Small),
        ) {
            Icon(
                imageVector = OrIcons.SkipPrevious,
                contentDescription = "Previous",
                tint = if (playing.canPrevious) OrColors.OnBackground else OrColors.Outline,
                modifier = Modifier.size(GutterIcon),
            )
        }
        IconButton(
            onClick = onPlayPause,
            modifier = Modifier
                .size(OrSize.Button)
                .clip(OrShapes.Small)
                .background(OrColors.SurfaceRaised)
                .border(1.dp, OrColors.Outline, OrShapes.Small),
        ) {
            Icon(
                imageVector = if (playing.isPlaying) OrIcons.Pause else OrIcons.Play,
                contentDescription = if (playing.isPlaying) "Pause" else "Play",
                tint = OrColors.OnBackground,
                modifier = Modifier.size(GutterIcon),
            )
        }
        IconButton(
            onClick = onNext,
            enabled = playing.canNext,
            modifier = Modifier
                .size(OrSize.Button)
                .clip(OrShapes.Small)
                .background(OrColors.Surface)
                .border(1.dp, OrColors.Outline, OrShapes.Small),
        ) {
            Icon(
                imageVector = OrIcons.SkipNext,
                contentDescription = "Next",
                tint = if (playing.canNext) OrColors.OnBackground else OrColors.Outline,
                modifier = Modifier.size(GutterIcon),
            )
        }
    }
}

/**
 * Compact 104 dp inline setup card shown in the VideoRide right gutter when the rider taps Music
 * without Android Notification access granted yet. Explains why playback controls aren't visible
 * yet and lets them either open Notification access settings or launch their music app directly
 * instead of bouncing them into the music app in a silent loop.
 */
@Composable
internal fun GutterMusicSetupCard(
    musicAppLabel: String?,
    onEnableControls: () -> Unit,
    onOpenApp: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val openLabel = musicAppLabel?.let { "Open $it" } ?: "Open app"
    Column(
        modifier = modifier
            .width(GutterWidth)
            .clip(OrShapes.Small)
            .background(OrColors.SurfaceRaised)
            .border(1.dp, OrColors.Outline, OrShapes.Small)
            .padding(OrSpacing.sm),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = "Music controls",
            style = TextStyle(fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold),
            color = OrColors.OnBackground,
            textAlign = TextAlign.Center,
            maxLines = 2,
        )
        Text(
            text = "Allow access to control here.",
            style = TextStyle(fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Normal),
            color = OrColors.OnSurfaceMuted,
            textAlign = TextAlign.Center,
            maxLines = 3,
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = OrSize.Button)
                .clip(OrShapes.Small)
                .background(OrColors.Info)
                .clickable(onClick = onEnableControls)
                .padding(horizontal = 6.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "Enable",
                style = TextStyle(fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold),
                color = OrColors.OnAccent,
                textAlign = TextAlign.Center,
                maxLines = 1,
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = OrSize.Button)
                .clip(OrShapes.Small)
                .background(OrColors.Surface)
                .border(1.dp, OrColors.Outline, OrShapes.Small)
                .clickable(onClick = onOpenApp)
                .padding(horizontal = 6.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = openLabel,
                style = TextStyle(fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold),
                color = OrColors.OnBackground,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            text = "Leaving pauses class.",
            style = TextStyle(fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Normal),
            color = OrColors.OnSurfaceMuted,
            textAlign = TextAlign.Center,
            maxLines = 2,
        )
    }
}

@Composable
internal fun GutterMiniPlayerCard(
    playing: NowPlaying,
    onOpenApp: () -> Unit,
    onPrevious: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .width(GutterWidth)
            .clip(OrShapes.Small)
            .background(OrColors.Surface)
            .border(1.dp, OrColors.Outline, OrShapes.Small)
            .padding(GutterPadding),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(GutterPadding),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(OrShapes.Small)
                .clickable(onClickLabel = "Open the music app", onClick = onOpenApp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (playing.art != null || playing.artUri != null) {
                AlbumArt(playing, GutterArt)
            } else {
                ArtPlaceholder(GutterArt)
            }
            ScrollingText(
                text = playing.title,
                style = OrType.Caption.copy(fontSize = 13.sp, lineHeight = 16.sp),
                color = OrColors.OnBackground,
            )
            if (playing.artist.isNotBlank()) {
                ScrollingText(
                    text = playing.artist,
                    style = OrType.Caption.copy(fontSize = 11.sp, lineHeight = 14.sp),
                    color = OrColors.OnSurfaceMuted,
                )
            }
        }
        IconButton(
            onClick = onPlayPause,
            modifier = Modifier
                .fillMaxWidth()
                .height(GutterButtonHeight)
                .clip(OrShapes.Small)
                .background(OrColors.SurfaceRaised),
        ) {
            Icon(
                imageVector = if (playing.isPlaying) OrIcons.Pause else OrIcons.Play,
                contentDescription = if (playing.isPlaying) "Pause" else "Play",
                tint = OrColors.OnBackground,
                modifier = Modifier.size(GutterIcon),
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(GutterPadding),
        ) {
            IconButton(
                onClick = onPrevious,
                enabled = playing.canPrevious,
                modifier = Modifier
                    .weight(1f)
                    .height(GutterButtonHeight)
                    .clip(OrShapes.Small)
                    .background(OrColors.SurfaceRaised),
            ) {
                Icon(
                    imageVector = OrIcons.SkipPrevious,
                    contentDescription = "Previous",
                    tint = if (playing.canPrevious) OrColors.OnBackground else OrColors.Outline,
                    modifier = Modifier.size(GutterNavIcon),
                )
            }
            IconButton(
                onClick = onNext,
                enabled = playing.canNext,
                modifier = Modifier
                    .weight(1f)
                    .height(GutterButtonHeight)
                    .clip(OrShapes.Small)
                    .background(OrColors.SurfaceRaised),
            ) {
                Icon(
                    imageVector = OrIcons.SkipNext,
                    contentDescription = "Next",
                    tint = if (playing.canNext) OrColors.OnBackground else OrColors.Outline,
                    modifier = Modifier.size(GutterNavIcon),
                )
            }
        }
    }
}

/**
 * Just Ride's music, beside the output: the [MiniPlayer] at a size read from the saddle, with
 * large art and controls. With nothing playing it keeps its place and size, offering the
 * rider's music app, so the screen doesn't shift when a song starts or an app lets go.
 */
@Composable
fun NowPlayingPanel(
    modifier: Modifier = Modifier,
    monitor: NowPlayingMonitor? = LocalNowPlaying.current,
    surface: MusicSurface = MusicSurface.JUST_RIDE,
) {
    if (monitor == null) return
    val openApp = rememberOpenPlayingApp(monitor, surface)
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { monitor.refresh() }
    val hasAccess by monitor.hasAccess.collectAsState()
    val playing by monitor.nowPlaying.collectAsState()

    val current = playing
    Row(
        modifier = modifier
            .width(PanelWidth)
            .clip(OrShapes.Medium)
            .background(OrColors.Surface)
            .padding(OrSpacing.md),
        horizontalArrangement = Arrangement.spacedBy(OrSpacing.md),
    ) {
        if (current != null) {
            Box(modifier = Modifier.clickable(onClickLabel = "Open the music app", onClick = openApp)) {
                AlbumArt(current, PanelArt)
            }
            Column(modifier = Modifier.weight(1f).height(PanelArt)) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clickable(onClickLabel = "Open the music app", onClick = openApp),
                ) {
                    ScrollingText(current.title, OrType.Title, OrColors.OnBackground)
                    if (current.artist.isNotBlank()) ScrollingText(current.artist, OrType.Subtitle, OrColors.OnSurfaceMuted)
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TransportButtons(current, monitor, PanelButton, PanelIcon)
                }
            }
        } else {
            NowPlayingPanelIdle(
                text = MusicSetupLabels.idle(rememberMusicPrompt(monitor), hasAccess),
                button = { OpenMusicAppButton(monitor, surface, it) },
            )
        }
    }
}

/**
 * Compact docked music strip for the bottom-left pocket during a scored 20-minute FTP test:
 * stays quietly dimmed at 55% alpha with a hairline outline (no marquee motion in peripheral
 * vision, hidden altogether when nothing is playing), keeps 56 dp Play/Pause + Next targets for
 * sweaty fingers, and brightens to 100% for 4 s whenever tapped.
 */
@Composable
fun NowPlayingDocked(
    modifier: Modifier = Modifier,
    monitor: NowPlayingMonitor? = LocalNowPlaying.current,
    surface: MusicSurface = MusicSurface.JUST_RIDE,
) {
    if (monitor == null) return
    val openApp = rememberOpenPlayingApp(monitor, surface)
    val tracker = LocalContext.current.appContainer.rideTelemetryTracker
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { monitor.refresh() }
    val playing by monitor.nowPlaying.collectAsState()
    val current = playing ?: return

    NowPlayingDockedCard(
        playing = current,
        onOpenApp = openApp,
        onPlayPause = {
            tracker.markMusicControl()
            monitor.playPause()
        },
        onNext = {
            tracker.markMusicControl()
            monitor.next()
        },
        modifier = modifier,
    )
}

/** Stateless docked music card so previews and snapshots can render an active track directly. */
@Composable
internal fun NowPlayingDockedCard(
    playing: NowPlaying,
    onOpenApp: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var wakeSeq by remember { mutableIntStateOf(0) }
    var awake by remember { mutableStateOf(false) }
    LaunchedEffect(wakeSeq) {
        if (wakeSeq > 0) {
            awake = true
            delay(DockedAwakeMs)
            awake = false
        }
    }
    val cardAlpha by animateFloatAsState(
        targetValue = if (awake) 1f else 0.72f,
        animationSpec = tween(durationMillis = if (awake) 150 else 600),
        label = "docked-music-alpha",
    )

    Row(
        modifier = modifier
            .width(DockedWidth)
            .height(DockedHeight)
            .alpha(cardAlpha)
            .clip(OrShapes.Small)
            .background(OrColors.Background.copy(alpha = 0.85f))
            .border(1.dp, OrColors.Outline, OrShapes.Small)
            .padding(horizontal = OrSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(OrSpacing.sm),
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .clickable(onClickLabel = "Open the music app") {
                    wakeSeq++
                    onOpenApp()
                },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(OrSpacing.sm),
        ) {
            if (playing.art != null || playing.artUri != null) {
                AlbumArt(playing, DockedArt)
            }
            Text(
                text = playing.title,
                style = OrType.Body.copy(fontWeight = FontWeight.Medium),
                color = OrColors.OnBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
        IconButton(
            onClick = {
                wakeSeq++
                onPlayPause()
            },
            modifier = Modifier.size(DockedButton),
        ) {
            Icon(
                imageVector = if (playing.isPlaying) OrIcons.Pause else OrIcons.Play,
                contentDescription = if (playing.isPlaying) "Pause" else "Play",
                tint = OrColors.OnBackground,
                modifier = Modifier.size(DockedIcon),
            )
        }
        IconButton(
            onClick = {
                wakeSeq++
                onNext()
            },
            enabled = playing.canNext,
            modifier = Modifier.size(DockedButton),
        ) {
            Icon(
                imageVector = OrIcons.SkipNext,
                contentDescription = "Next",
                tint = if (playing.canNext) OrColors.OnBackground else OrColors.Outline,
                modifier = Modifier.size(DockedIcon),
            )
        }
    }
}

/** [NowPlayingPanel] with no song: why there isn't one, and the one button that helps. */
@Composable
internal fun RowScope.NowPlayingPanelIdle(text: String, button: @Composable (Modifier) -> Unit) {
    ArtPlaceholder(PanelArt)
    Column(modifier = Modifier.weight(1f).height(PanelArt)) {
        Text(text = "Music", style = OrType.Title, color = OrColors.OnBackground)
        Text(
            text = text,
            style = OrType.Caption,
            color = OrColors.OnSurfaceMuted,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(modifier = Modifier.weight(1f))
        button(Modifier.fillMaxWidth())
    }
}

/** One line that scrolls sideways, again and again, when it's longer than its space. */
@Composable
private fun ScrollingText(text: String, style: TextStyle, color: Color) {
    Text(
        text = text,
        style = style,
        color = color,
        maxLines = 1,
        modifier = Modifier.basicMarquee(iterations = Int.MAX_VALUE, repeatDelayMillis = MarqueePauseMs),
    )
}

@Composable
private fun AlbumArt(playing: NowPlaying, size: Dp) {
    Box(modifier = Modifier.size(size).clip(OrShapes.Small).background(OrColors.SurfaceRaised)) {
        val bitmap = playing.art
        if (bitmap != null) {
            val imageBitmap = remember(bitmap) { bitmap.asImageBitmap() }
            Image(
                bitmap = imageBitmap,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(size),
            )
        } else if (playing.artUri != null) {
            AsyncImage(
                model = playing.artUri,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(size),
            )
        }
    }
}

@Composable
private fun ArtPlaceholder(size: Dp) {
    Box(
        modifier = Modifier.size(size).clip(OrShapes.Small).background(OrColors.SurfaceRaised),
        contentAlignment = Alignment.Center,
    ) {
        Icon(imageVector = OrIcons.MusicNote, contentDescription = null, tint = OrColors.Outline, modifier = Modifier.size(size / 2))
    }
}

/**
 * Previous, play/pause and next. Previous and next stay in place when an app doesn't offer them
 * (Pandora has no previous, and greys out next after its skip limit), so nothing shifts under a thumb.
 */
@Composable
private fun TransportButtons(playing: NowPlaying, monitor: NowPlayingMonitor, buttonSize: Dp, iconSize: Dp) {
    val tracker = LocalContext.current.appContainer.rideTelemetryTracker
    fun controlled(action: () -> Unit): () -> Unit = {
        tracker.markMusicControl()
        action()
    }
    TransportButton(OrIcons.SkipPrevious, "Previous", playing.canPrevious, buttonSize, iconSize, controlled(monitor::previous))
    TransportButton(
        icon = if (playing.isPlaying) OrIcons.Pause else OrIcons.Play,
        label = if (playing.isPlaying) "Pause" else "Play",
        enabled = true,
        buttonSize = buttonSize,
        iconSize = iconSize,
        onClick = controlled(monitor::playPause),
    )
    TransportButton(OrIcons.SkipNext, "Next", playing.canNext, buttonSize, iconSize, controlled(monitor::next))
}

@Composable
private fun TransportButton(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    buttonSize: Dp,
    iconSize: Dp,
    onClick: () -> Unit,
) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(buttonSize)) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (enabled) OrColors.OnBackground else OrColors.Outline,
            modifier = Modifier.size(iconSize),
        )
    }
}

/** Tapping the playing song opens its app; the tap is the `music_player_open` for [surface]. */
@Composable
private fun rememberOpenPlayingApp(monitor: NowPlayingMonitor, surface: MusicSurface): () -> Unit {
    val telemetry = LocalContext.current.appContainer.telemetry
    return remember(monitor, surface, telemetry) {
        {
            telemetry.trackSafely { MusicPlayerOpen(surface) }
            monitor.openApp()
        }
    }
}

/** The rider's music app if it's still installed, else null. */
@Composable
internal fun rememberDefaultMusicApp(monitor: NowPlayingMonitor): MusicApp? {
    val context = LocalContext.current
    val packageName by monitor.defaultApp.collectAsState()
    // Looked up again on resume: the rider may have installed or removed it meanwhile.
    var resumes by remember { mutableStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { resumes++ }
    return remember(packageName, resumes) { packageName?.let { MusicApps.find(context, it) } }
}

@Composable
private fun rememberMusicPrompt(monitor: NowPlayingMonitor): MusicPrompt {
    val hasAccess by monitor.hasAccess.collectAsState()
    val declined by monitor.controlsDeclined.collectAsState()
    return MusicPrompt.of(hasAccess, declined, rememberDefaultMusicApp(monitor))
}

/** Reports whether a trip to Android's Notification access page ended with it granted. */
@Composable
internal fun rememberMusicAccessReporter(): NotificationAccessReporter {
    val context = LocalContext.current
    return remember { NotificationAccessReporter(context.appContainer.telemetry) }
}

/** Nothing playing: [MusicButton] for the rider's own app and access. */
@Composable
private fun OpenMusicAppButton(monitor: NowPlayingMonitor, surface: MusicSurface, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val telemetry = context.appContainer.telemetry
    val access = rememberMusicAccessReporter()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        monitor.refresh()
        access.onResume(monitor.hasAccess.value)
    }
    MusicButton(
        prompt = rememberMusicPrompt(monitor),
        app = rememberDefaultMusicApp(monitor),
        onAppChosen = { picked ->
            monitor.setDefaultApp(picked.packageName)
            telemetry.trackSafely { MusicAppChosen(MusicAppMapping.of(picked.packageName)) }
        },
        onOpenApp = { app ->
            telemetry.trackSafely { MusicPlayerOpen(surface) }
            MusicApps.open(context, app.packageName)
        },
        onDeclineControls = {
            telemetry.trackSafely { MusicSetup(MusicSetupChoice.APP_ONLY) }
            monitor.declineControls()
        },
        onOpenAccessSettings = {
            telemetry.trackSafely { MusicSetup(MusicSetupChoice.CONTROLS) }
            access.onSettingsOpened()
            openMusicAccessSettings(context, monitor.listenerComponent)
        },
        modifier = modifier,
    )
}

/**
 * The rider's music app, chosen from the tablet's music apps as icon tiles; tapping one picks it.
 * Opened from Settings → Music, and from the player's button before an app is chosen.
 */
@Composable
fun MusicAppPicker(
    selected: String?,
    onDismiss: () -> Unit,
    onPick: (MusicApp) -> Unit,
    text: String = MusicSetupLabels.PICK,
) {
    val context = LocalContext.current
    // Re-read on resume: with none installed, the rider goes to the app store and comes back.
    var apps by remember { mutableStateOf(MusicApps.installed(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { apps = MusicApps.installed(context) }
    val store = remember { MusicApps.store(context) }
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .width(PickerWidth)
                .clip(OrShapes.Medium)
                .background(OrColors.Surface)
                .padding(OrSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(OrSpacing.md),
        ) {
            OrLabel(text = "Music app", style = OrType.Title, color = OrColors.OnBackground)
            Text(
                text = if (apps.isEmpty()) MusicSetupLabels.NO_APPS else text,
                style = OrType.Body,
                color = OrColors.OnSurfaceMuted,
            )
            apps.chunked(PickerColumns).forEach { row ->
                // Tiles share the dialog's width; a short last row keeps their size.
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(OrSpacing.md)) {
                    row.forEach { app -> AppTile(app, app.packageName == selected, Modifier.weight(1f)) { onPick(app) } }
                    repeat(PickerColumns - row.size) { Spacer(modifier = Modifier.weight(1f)) }
                }
            }
            Text(MusicSetupLabels.MISSING_APP, style = OrType.Caption, color = OrColors.OnSurfaceMuted)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(OrSpacing.md, Alignment.End),
            ) {
                OrSecondaryButton(text = "Cancel", onClick = onDismiss)
                if (apps.isEmpty() && store != null) {
                    OrAccentButton(
                        text = MusicSetupLabels.open(store),
                        onClick = { MusicApps.open(context, store.packageName) },
                    )
                }
            }
        }
    }
}

@Composable
private fun AppTile(app: MusicApp, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val context = LocalContext.current
    val icon = remember(app.packageName) { appIcon(context, app.packageName) }
    Column(
        modifier = modifier
            .clip(OrShapes.Small)
            .background(OrColors.SurfaceRaised)
            .border(OrSpacing.xs / 2, if (selected) OrColors.Accent else OrColors.SurfaceRaised, OrShapes.Small)
            .clickable(onClick = onClick)
            .padding(vertical = OrSpacing.md, horizontal = OrSpacing.sm),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(OrSpacing.sm),
    ) {
        if (icon != null) {
            Image(bitmap = icon, contentDescription = null, modifier = Modifier.size(TileIcon))
        } else {
            ArtPlaceholder(TileIcon)
        }
        Text(
            text = app.label,
            style = OrType.Body,
            color = if (selected) OrColors.Accent else OrColors.OnBackground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** The app's launcher icon, or null if it can't be drawn. */
private fun appIcon(context: Context, packageName: String): ImageBitmap? = runCatching {
    context.packageManager.getApplicationIcon(packageName).toBitmap(IconPx, IconPx).asImageBitmap()
}.getOrNull()

/**
 * Android's Notification access screen, where the rider turns the player on: straight to
 * OpenRide's own switch where the tablet has that page (Android 11+), else the list of apps.
 */
fun openMusicAccessSettings(context: Context, listener: ComponentName) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        val detail = Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
            .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, listener.flattenToString())
        try {
            context.startActivity(detail)
            return
        } catch (e: ActivityNotFoundException) {
            // Falls through to the list.
        }
    }
    context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
}

/** Top bar: art, title and artist with room for a long title, plus three 56 dp controls. */
private val CompactWidth = 440.dp
private val CompactArt = 56.dp
private val CompactIcon = 32.dp

/** Video-ride right pillarbox gutter: 104 dp wide, 48 dp tall sweaty-thumb controls. */
private val GutterWidth = 104.dp
private val GutterArt = 56.dp
private val GutterPadding = 4.dp
private val GutterButtonHeight = 48.dp
private val GutterIcon = 24.dp
private val GutterNavIcon = 22.dp

/**
 * Just Ride: 392 dp from the left gutter ends clear of the output and its widest line under it
 * (the set-an-FTP hint, about 400 dp centred on the 1280 dp screen); 64 dp controls.
 */
private val PanelWidth = 392.dp
private val PanelArt = 128.dp
private val PanelButton = 64.dp
private val PanelIcon = 40.dp

/** Docked music strip: 296 × 56 dp, 48 dp art, 56 dp touch buttons, no marquee. */
private val DockedWidth = 296.dp
private val DockedHeight = 56.dp
private val DockedArt = 48.dp
private val DockedButton = 56.dp
private val DockedIcon = 28.dp
private const val DockedAwakeMs = 4_000L

/** Three tiles a row in the picker, at the widest a form dialog gets. */
private val PickerWidth = 560.dp
private const val PickerColumns = 3
private val TileIcon = 64.dp
private const val IconPx = 144

private const val MarqueePauseMs = 2_000
