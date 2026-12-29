package dev.digitalducktape.openride.ui.ride

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioManager
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import dev.digitalducktape.openride.appContainer
import dev.digitalducktape.openride.core.music.MusicApps
import dev.digitalducktape.openride.core.ride.ClassPlayback
import dev.digitalducktape.openride.core.ride.ClassPlaybackTracker
import dev.digitalducktape.openride.core.ride.ClassPlayerToken
import dev.digitalducktape.openride.core.ride.ClassStage
import dev.digitalducktape.openride.core.ride.RaceStandings
import dev.digitalducktape.openride.core.telemetry.ClassFinishChoice
import dev.digitalducktape.openride.core.telemetry.ClassRideTelemetry
import dev.digitalducktape.openride.core.telemetry.MusicAppChosen
import dev.digitalducktape.openride.core.telemetry.MusicAppMapping
import dev.digitalducktape.openride.core.telemetry.MusicPlayerOpen
import dev.digitalducktape.openride.core.telemetry.MusicSurface
import dev.digitalducktape.openride.core.telemetry.NoOpTelemetry
import dev.digitalducktape.openride.core.telemetry.trackSafely
import dev.digitalducktape.openride.ui.classes.LengthFilter
import dev.digitalducktape.openride.ui.classes.YouTubeEmbed
import dev.digitalducktape.openride.ui.designsystem.OrColors
import dev.digitalducktape.openride.ui.designsystem.OrShapes
import dev.digitalducktape.openride.ui.music.FullscreenRailMusicControls
import dev.digitalducktape.openride.ui.music.GutterMiniPlayer
import dev.digitalducktape.openride.ui.music.GutterMusicSetupCard
import dev.digitalducktape.openride.ui.music.LocalNowPlaying
import dev.digitalducktape.openride.ui.music.MusicAccessDialog
import dev.digitalducktape.openride.ui.music.MusicAppPicker
import dev.digitalducktape.openride.ui.music.openMusicAccessSettings
import dev.digitalducktape.openride.ui.music.rememberMusicAccessReporter
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The in-app class player (v2 spec, superseding the T10 YouTube-app handoff): a docked WebView
 * streaming the class through YouTube's own embedded player above a solid 96 dp
 * [RideMetricsDock], with compact corner controls tucked into the left and right 16:9
 * pillarboxes so the video frame, instructor, and captions remain unobstructed.
 *
 * YouTube's native player surface is directly reachable at all times (no permanent full-screen
 * click interceptor), and the Hide HUD control collapses the dock and controls to expand the
 * player without recreating the WebView. [FullscreenControlRail] brings the HUD back.
 *
 * Ride state comes from the same [InRideViewModel] as the plain in-ride screen, and the
 * video tracks it: pausing the ride (Pause button or freewheel auto-pause) pauses the video
 * through the player API, resuming resumes it. The class's place, length and mute live with the
 * ride ([ClassPlaybackTracker]), so leaving this screen and coming back picks the video up where it
 * was. When the video ends under a rider who is still pedaling, [ClassCompletePanel] takes the
 * player's place and asks whether to ride on; otherwise the ride finishes by itself.
 *
 * The rider can mute the class's own audio (#72) to ride to their music instead, which matters
 * most for scenic rides. It's a choice for this ride, not a setting: a class starts with its
 * sound on, so a coached class is never silent by surprise, unless the rider's music is already
 * playing as it opens, when it starts muted and the music carries on. While the class is muted
 * and a track is active, [GutterMiniPlayer] sits directly beneath the right-gutter Music button
 * so playback controls never overlap the video.
 *
 * The mute is the WebView's own (`WebViewCompat.setAudioMuted`) where it has one: the video
 * plays on untouched, and the WebView lets go of the sound, which Android gives to one app at a
 * time, so the music app can play without the class pausing. Unmuting takes the sound back, as
 * starting any class does. An older WebView falls back to the page's `openrideSetMuted`
 * ([YouTubeEmbed]), which has to restart the video where it was (a few seconds of black).
 */
@Composable
fun VideoRideScreen(
    viewModel: InRideViewModel,
    videoId: String,
    onRideEnded: (rideId: Long) -> Unit,
    modifier: Modifier = Modifier,
    classTelemetry: ClassRideTelemetry = remember { ClassRideTelemetry(NoOpTelemetry) },
    /** The rider's "hide class captions" setting, read when the class starts. */
    hideCaptions: Boolean = false,
    raceHidden: Boolean = false,
    onRaceHiddenChange: (Boolean) -> Unit = {},
    onMinimize: () -> Unit = {},
) {
    val uiState by viewModel.uiState.collectAsState(initial = remember { viewModel.currentRide() })
    val classPlayback = viewModel.classPlayback
    val bookmarks by classPlayback.bookmarks.collectAsState()
    val bookmark = bookmarks[videoId] ?: ClassPlayback(videoId)
    val scope = rememberCoroutineScope()
    var minimizing by remember { mutableStateOf(false) }
    var overlayVisible by remember { mutableStateOf(true) }
    var timersCollapsed by rememberSaveable { mutableStateOf(false) }
    var showEndConfirmation by remember { mutableStateOf(false) }
    // A class started over the rider's own music starts muted: they chose the music first
    // (rider, 2026-11-12). Asked once, as the class opens, before it makes any sound; a class
    // reopened during the same ride keeps the choice it had.
    val context = LocalContext.current
    var classMuted by rememberSaveable { mutableStateOf(classPlayback.bookmark(videoId).muted ?: riderMusicPlaying(context)) }
    var musicPanelOpen by rememberSaveable { mutableStateOf(classMuted) }
    var musicSetupOpen by remember { mutableStateOf(false) }
    var pendingMusicControl by rememberSaveable { mutableStateOf(false) }
    var fullscreenMusicOpen by remember { mutableStateOf(false) }
    var pickingMusicApp by remember { mutableStateOf(false) }
    var explainingMusicAccess by remember { mutableStateOf(false) }
    // The ride's clock when the bookmark's position was last confirmed on this screen.
    var anchorElapsedSec by remember(videoId) { mutableIntStateOf(uiState.elapsedSec) }
    val nowPlayingMonitor = LocalNowPlaying.current
    val musicAccess = nowPlayingMonitor?.let { rememberMusicAccessReporter() }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        nowPlayingMonitor?.refresh()
        nowPlayingMonitor?.let { musicAccess?.onResume(it.hasAccess.value) }
        if (pendingMusicControl) {
            // NotificationListenerService can take a moment to bind after returning from Settings;
            // poll briefly before clearing so slow bindings still open controls automatically.
            scope.launch {
                val retryDelaysMs = longArrayOf(350L, 650L, 1_000L)
                for (waitMs in retryDelaysMs) {
                    if (!pendingMusicControl) return@launch
                    delay(waitMs)
                    nowPlayingMonitor?.refresh()
                    if (nowPlayingMonitor?.hasAccess?.value == true && nowPlayingMonitor.nowPlaying.value != null) {
                        classMuted = true
                        musicPanelOpen = true
                        pendingMusicControl = false
                        return@launch
                    }
                }
                pendingMusicControl = false
            }
        }
    }
    val hasMusicAccess = nowPlayingMonitor?.hasAccess?.collectAsState()?.value ?: true
    val nowPlaying = nowPlayingMonitor?.nowPlaying?.collectAsState()?.value
    val defaultMusicPkg = nowPlayingMonitor?.defaultApp?.collectAsState()?.value
    val defaultMusicApp = remember(defaultMusicPkg) {
        defaultMusicPkg?.let { MusicApps.find(context, it) }
    }
    val musicAppToOpen = remember(context, defaultMusicApp) {
        MusicApps.toOpen(chosen = defaultMusicApp, installed = MusicApps.installed(context))
    }
    LaunchedEffect(classMuted, nowPlaying != null) {
        musicPanelOpen = classMuted && nowPlaying != null
    }
    LaunchedEffect(hasMusicAccess, nowPlaying != null, pendingMusicControl) {
        if (hasMusicAccess) {
            musicSetupOpen = false
            if (pendingMusicControl && nowPlaying != null) {
                classMuted = true
                musicPanelOpen = true
                pendingMusicControl = false
            }
        }
    }
    val musicCardVisible = classMuted && musicPanelOpen && nowPlaying != null
    val musicSetupVisible = musicSetupOpen && !hasMusicAccess && nowPlaying == null
    val showFullscreenMusic = classMuted && hasMusicAccess && nowPlaying != null
    LaunchedEffect(overlayVisible, showFullscreenMusic) {
        fullscreenMusicOpen = !overlayVisible && showFullscreenMusic
    }

    val openMusicAppOrPicker: () -> Unit = {
        runCatching {
            context.appContainer.telemetry.trackSafely {
                MusicPlayerOpen(MusicSurface.VIDEO_RIDE)
            }
        }
        if (defaultMusicApp != null && MusicApps.open(context, defaultMusicApp.packageName)) {
            classMuted = true
        } else {
            pickingMusicApp = true
        }
    }
    val remainingSec = VideoHudLabels.remainingSec(
        durationSec = bookmark.durationSec?.toInt()?.takeIf { bookmark.stage == ClassStage.PLAYING },
        anchorVideoSec = bookmark.positionSec.toInt(),
        anchorElapsedSec = anchorElapsedSec,
        currentElapsedSec = uiState.elapsedSec,
    )

    val classLengthSec = bookmark.durationSec?.toInt()
    val lengthLabel = LengthFilter.of(classLengthSec ?: 0).shortLabel
    // Coming back to a class that has already ended doesn't set off its fireworks again.
    val endsHere = remember { bookmark.stage == ClassStage.PLAYING }
    val race by produceState<RaceStandings?>(null, videoId, classLengthSec) {
        if (classLengthSec != null) viewModel.race(classLengthSec).collect { value = it }
    }

    // Shared by the End Ride dialog and the video-completion auto-end. endRide() is a no-op
    // once the ride is over, and the summary follows from ShowSummaryWhenFinished either way,
    // as it does for a ride ended from the floating metrics card (#100).
    val currentElapsedSec by rememberUpdatedState(uiState.elapsedSec)
    LaunchedEffect(classMuted) {
        classTelemetry.muteState(classMuted)
        classPlayback.setMuted(videoId, classMuted)
    }
    LaunchedEffect(Unit) { classTelemetry.captionsHidden(hideCaptions) }
    val racing = race?.racing == true
    LaunchedEffect(racing, raceHidden) { if (racing) viewModel.reportRace(raceHidden) }
    RideBackHandler(
        isPaused = uiState.isPaused,
        dismissTransient = {
            when {
                pickingMusicApp -> {
                    pickingMusicApp = false
                    true
                }
                showEndConfirmation -> {
                    showEndConfirmation = false
                    true
                }
                musicSetupVisible -> {
                    musicSetupOpen = false
                    true
                }
                musicCardVisible && overlayVisible -> {
                    musicPanelOpen = false
                    true
                }
                !overlayVisible -> {
                    overlayVisible = true
                    true
                }
                else -> false
            }
        },
        onPause = viewModel::pause,
        onMinimize = {
            minimizing = true
            onMinimize()
        },
        onEnd = { showEndConfirmation = true },
        onAnswer = viewModel::reportBack,
    )
    var ending by remember { mutableStateOf(false) }
    val endRideAndShowSummary: (finished: Boolean) -> Unit = end@{ finished ->
        // One save at a time: a second tap, or the idle save below, mustn't start another.
        // class_end follows from the session manager, however and wherever the ride ends.
        if (ending || minimizing) return@end
        ending = true
        scope.launch {
            try {
                viewModel.endRide(classFinished = finished)
            } finally {
                ending = false
            }
        }
    }
    // The class ending used to save the ride by itself. While the rider hasn't answered the
    // choice, one who has simply got off still gets that, rather than a ride left unsaved.
    val currentEndRide by rememberUpdatedState(endRideAndShowSummary)
    LaunchedEffect(bookmark.stage) {
        if (bookmark.stage == ClassStage.COMPLETE) {
            viewModel.awaitRiderStopped()
            viewModel.reportClassFinish(ClassFinishChoice.AUTO_SAVED)
            currentEndRide(true)
        }
    }
    ShowSummaryWhenFinished(uiState.sessionState, onRideEnded)

    Column(modifier = modifier.fillMaxSize().background(Color.Black)) {
        // Goal progress runs across the very top edge, clear of the video.
        uiState.goalProgress?.let { GoalHairline(it) }

        Row(modifier = Modifier.weight(1f).fillMaxWidth().background(Color.Black)) {
            if (overlayVisible) {
                Column(Modifier.fillMaxHeight()) {
                    VideoElapsedPanel(
                        uiState = uiState,
                        remainingSec = remainingSec,
                        collapsed = timersCollapsed,
                        onToggleCollapsed = { timersCollapsed = !timersCollapsed },
                    )
                    race?.takeIf { it.racing }?.let {
                        ClassRaceStrip(
                            race = it,
                            lengthLabel = lengthLabel,
                            finished = bookmark.stage != ClassStage.PLAYING,
                            hidden = raceHidden,
                            onHiddenChange = onRaceHiddenChange,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            } else {
                // Pure-black left rail matching FullscreenControlRail so the 16:9 YouTube player
                // stays dead-center and symmetrical with 0% overlap and zero resize on tap.
                Spacer(
                    modifier = Modifier
                        .width(FullscreenRailWidth)
                        .fillMaxHeight()
                        .background(Color.Black),
                )
            }

            // Sits strictly between the left and right rails (or beside FullscreenControlRail
            // when HUD is hidden) so YouTube's player and controls are never overlapped.
            // The finished player is taken down rather than covered: resuming the ride after a
            // pause tells the player to play, which starts an ended video again from 0:00.
            if (bookmark.stage != ClassStage.PLAYING) {
                ClassCompletePanel(
                    stage = bookmark.stage,
                    elapsedSec = uiState.elapsedSec,
                    onKeepRiding = {
                        viewModel.reportClassFinish(ClassFinishChoice.KEPT_RIDING)
                        classPlayback.setStage(videoId, ClassStage.COOLDOWN)
                    },
                    onFinish = {
                        viewModel.reportClassFinish(ClassFinishChoice.FINISHED)
                        endRideAndShowSummary(true)
                    },
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    record = race?.record,
                    lengthLabel = lengthLabel,
                    celebrate = endsHere,
                )
            } else ClassPlayer(
                videoId = videoId,
                playback = classPlayback,
                // A discarded ride is no longer paused; don't let the class play on as the screen leaves.
                paused = uiState.isPaused || minimizing,
                muted = classMuted,
                hideCaptions = hideCaptions,
                onVideoEnded = ended@{
                    if (minimizing) return@ended
                    if (viewModel.pedaledRecently()) {
                        // The class is over even though the ride isn't.
                        classTelemetry.end(currentElapsedSec.toLong(), true)
                        classPlayback.setStage(videoId, ClassStage.COMPLETE)
                    } else {
                        viewModel.reportClassFinish(ClassFinishChoice.AUTO_SAVED)
                        endRideAndShowSummary(true)
                    }
                },
                onPlayerPaused = { if (!minimizing) viewModel.pause() },
                onPlayerResumed = { if (!minimizing) viewModel.resume() },
                onPlayerMutedChanged = { mutedNow ->
                    classMuted = mutedNow
                    if (!mutedNow) {
                        musicPanelOpen = false
                        musicSetupOpen = false
                        pendingMusicControl = false
                    }
                },
                onDuration = { seconds ->
                    classTelemetry.videoDuration(seconds)
                    classPlayback.setDuration(videoId, seconds)
                },
                onPosition = { seconds ->
                    classPlayback.setPosition(videoId, seconds)
                    anchorElapsedSec = currentElapsedSec
                },
                onPlayerError = classTelemetry::playerError,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            )

            if (overlayVisible) {
                Column(
                    modifier = Modifier
                        .width(128.dp)
                        .fillMaxHeight(),
                    horizontalAlignment = Alignment.End,
                ) {
                    VideoRideControls(
                        classMuted = classMuted,
                        isPaused = uiState.isPaused,
                        musicOpen = musicCardVisible || musicSetupVisible,
                        onToggleMute = {
                            val nextMuted = !classMuted
                            classMuted = nextMuted
                            musicPanelOpen = nextMuted && nowPlaying != null
                            if (!nextMuted) {
                                musicSetupOpen = false
                                pendingMusicControl = false
                            }
                        },
                        onPauseResume = { if (uiState.isPaused) viewModel.resume() else viewModel.pause() },
                        onEndRide = { showEndConfirmation = true },
                        onHideHud = { overlayVisible = false },
                        onToggleMusic = {
                            when {
                                nowPlaying != null -> {
                                    classMuted = true
                                    musicSetupOpen = false
                                    pendingMusicControl = false
                                    musicPanelOpen = !musicPanelOpen
                                }
                                !hasMusicAccess -> {
                                    musicSetupOpen = !musicSetupOpen
                                    if (!musicSetupOpen) pendingMusicControl = false
                                }
                                else -> openMusicAppOrPicker()
                            }
                        },
                    )

                    if (musicCardVisible) {
                        // Active track controls (#72) tucked directly beneath the Music button in
                        // the 128 dp right pillarbox so they never cover YouTube's player controls.
                        GutterMiniPlayer(
                            surface = MusicSurface.VIDEO_RIDE,
                            modifier = Modifier.padding(top = 12.dp, end = 12.dp),
                        )
                    } else if (musicSetupVisible) {
                        GutterMusicSetupCard(
                            musicAppLabel = musicAppToOpen?.label,
                            onEnableControls = { explainingMusicAccess = true },
                            onOpenApp = {
                                musicSetupOpen = false
                                pendingMusicControl = false
                                runCatching {
                                    context.appContainer.telemetry.trackSafely {
                                        MusicPlayerOpen(MusicSurface.VIDEO_RIDE)
                                    }
                                }
                                if (musicAppToOpen != null && MusicApps.open(context, musicAppToOpen.packageName)) {
                                    classMuted = true
                                } else {
                                    pickingMusicApp = true
                                }
                            },
                            modifier = Modifier.padding(top = 12.dp, end = 12.dp),
                        )
                    }
                }
            } else {
                FullscreenControlRail(
                    isPaused = uiState.isPaused,
                    onPauseResume = { if (uiState.isPaused) viewModel.resume() else viewModel.pause() },
                    showMusicToggle = showFullscreenMusic,
                    musicExpanded = fullscreenMusicOpen,
                    onRestoreHud = { overlayVisible = true },
                    onToggleMusic = { fullscreenMusicOpen = !fullscreenMusicOpen },
                    expandedMusicContent = {
                        FullscreenRailMusicControls()
                    },
                )
            }
        }

        AnimatedVisibility(
            visible = overlayVisible,
            enter = expandVertically(animationSpec = tween(HUD_ANIM_MS)) + fadeIn(animationSpec = tween(HUD_ANIM_MS)),
            exit = shrinkVertically(animationSpec = tween(HUD_ANIM_MS)) + fadeOut(animationSpec = tween(HUD_ANIM_MS)),
        ) {
            RideMetricsDock(uiState = uiState)
        }

        val hiddenNotice = if (!overlayVisible) VideoHudLabels.hiddenHudNotice(uiState) else null
        AnimatedVisibility(
            visible = hiddenNotice != null,
            enter = expandVertically(animationSpec = tween(150)) + fadeIn(animationSpec = tween(150)),
            exit = shrinkVertically(animationSpec = tween(150)) + fadeOut(animationSpec = tween(150)),
        ) {
            hiddenNotice?.let { notice ->
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(OrColors.Surface)
                        .padding(vertical = 4.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    VideoStatusNotice(notice = notice, compactInline = true)
                }
            }
        }
    }

    if (explainingMusicAccess) {
        MusicAccessDialog(
            onContinue = {
                explainingMusicAccess = false
                pendingMusicControl = true
                nowPlayingMonitor?.let {
                    musicAccess?.onSettingsOpened()
                    openMusicAccessSettings(context, it.listenerComponent)
                }
            },
            onDismiss = { explainingMusicAccess = false },
        )
    }

    if (pickingMusicApp) {
        MusicAppPicker(
            selected = defaultMusicPkg,
            onDismiss = { pickingMusicApp = false },
            onPick = { picked ->
                pickingMusicApp = false
                classMuted = true
                nowPlayingMonitor?.setDefaultApp(picked.packageName)
                runCatching {
                    context.appContainer.telemetry.trackSafely {
                        MusicAppChosen(MusicAppMapping.of(picked.packageName))
                    }
                }
                MusicApps.open(context, picked.packageName)
            },
        )
    }

    if (showEndConfirmation) {
        EndRideDialog(
            elapsedSec = uiState.elapsedSec,
            onSave = {
                showEndConfirmation = false
                endRideAndShowSummary(false)
            },
            onDiscard = {
                showEndConfirmation = false
                if (viewModel.discardRide()) {
                    minimizing = true
                    onMinimize()
                }
            },
            onDismiss = { showEndConfirmation = false },
        )
    }
}

/**
 * The WebView hosting YouTube's embedded player. Created once per [videoId]. [paused]
 * mirrors the *ride's* paused state into the player (see [YouTubeEmbed] for the page-side
 * functions), [muted] silences the class's own audio (#72), and [onVideoEnded] fires — already
 * on the UI thread — when playback completes. It starts at [playback]'s bookmark for the video, and
 * is heard only while it is [playback]'s current player.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun ClassPlayer(
    videoId: String,
    playback: ClassPlaybackTracker,
    paused: Boolean,
    muted: Boolean,
    hideCaptions: Boolean,
    onVideoEnded: () -> Unit,
    onPlayerPaused: () -> Unit,
    onPlayerResumed: () -> Unit,
    onPlayerMutedChanged: (Boolean) -> Unit,
    onDuration: (Double) -> Unit,
    onPosition: (Double) -> Unit,
    onPlayerError: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    var webView by remember { mutableStateOf<WebView?>(null) }
    var player by remember { mutableStateOf<ClassPlayerToken?>(null) }
    val currentOnVideoEnded by rememberUpdatedState(onVideoEnded)
    val currentOnPlayerPaused by rememberUpdatedState(onPlayerPaused)
    val currentOnPlayerResumed by rememberUpdatedState(onPlayerResumed)
    val currentOnPlayerMutedChanged by rememberUpdatedState(onPlayerMutedChanged)
    val currentOnDuration by rememberUpdatedState(onDuration)
    val currentOnPosition by rememberUpdatedState(onPosition)
    val currentOnPlayerError by rememberUpdatedState(onPlayerError)

    AndroidView(
        modifier = modifier,
        factory = { context ->
            val token = playback.attachPlayer()
            player = token
            WebView(context).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
                setBackgroundColor(android.graphics.Color.BLACK)
                settings.javaScriptEnabled = true
                // The class should start without the rider reaching for the screen mid-mount.
                settings.mediaPlaybackRequiresUserGesture = false
                webViewClient = WebViewClient()
                webChromeClient = WebChromeClient()
                addJavascriptInterface(
                    // JS-interface methods arrive on a WebView-internal thread; hop to the
                    // UI thread before touching Compose/navigation state. This player may have
                    // been replaced or destroyed by then, so that is checked after the hop.
                    ClassPlayerBridge(
                        deliver = { event -> post { if (playback.owns(token)) event() } },
                        onEnded = { currentOnVideoEnded() },
                        onPaused = { currentOnPlayerPaused() },
                        onResumed = { currentOnPlayerResumed() },
                        onMutedChanged = { mutedNow -> currentOnPlayerMutedChanged(mutedNow) },
                        onDuration = { seconds -> currentOnDuration(seconds) },
                        onPosition = { seconds -> currentOnPosition(seconds) },
                        onError = { code -> currentOnPlayerError(code) },
                    ),
                    YouTubeEmbed.BRIDGE_NAME,
                )
                // H.264 for the class (#73), set before the page loads so it is in place when
                // the player first asks what the tablet can decode. A WebView too old for
                // document-start scripts leaves it to the page (oldWebView below).
                val documentStartScripts = WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
                if (documentStartScripts) {
                    WebViewCompat.addDocumentStartJavaScript(
                        this,
                        YouTubeEmbed.H264_PREFERENCE_SCRIPT,
                        YouTubeEmbed.PLAYER_ORIGINS,
                    )
                }
                // Silent before the first frame when the class starts muted, so it never
                // takes the sound from the rider's music.
                val webViewMute = WebViewFeature.isFeatureSupported(WebViewFeature.MUTE_AUDIO)
                if (webViewMute) WebViewCompat.setAudioMuted(this, muted)
                loadDataWithBaseURL(
                    YouTubeEmbed.BASE_URL,
                    YouTubeEmbed.html(
                        videoId,
                        startMuted = muted && !webViewMute,
                        hideCaptions = hideCaptions,
                        oldWebView = !documentStartScripts,
                        startPaused = paused,
                        startSec = playback.bookmark(videoId).positionSec,
                    ),
                    "text/html",
                    "utf-8",
                    null,
                )
                webView = this
            }
        },
    )

    val currentPaused by rememberUpdatedState(paused)
    LaunchedEffect(webView, paused) {
        webView?.evaluateJavascript(if (paused) "openridePause()" else "openrideResume()", null)
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        val view = webView ?: return@LifecycleEventEffect
        view.onResume()
        // Returning from another app (e.g. via the floating metrics card) leaves Chromium's
        // WebView hidden for ~200-500 ms; YouTube ignores playVideo() until visibility returns,
        // so re-check after the compositor settles (guarded by getPlayerState() !== 1).
        val sync: () -> Unit = sync@{
            // Destroyed since this was posted: a dead WebView can't be scripted.
            if (webView !== view) return@sync
            val js = if (currentPaused) {
                "if (typeof openridePause === 'function') { openridePause(); }"
            } else {
                "if (typeof openrideResume === 'function' && (!player || !player.getPlayerState || player.getPlayerState() !== 1)) { openrideResume(); }"
            }
            view.evaluateJavascript(js, null)
        }
        sync()
        view.postDelayed(sync, 450L)
        view.postDelayed(sync, 1_100L)
    }

    LaunchedEffect(webView, muted) {
        val view = webView ?: return@LaunchedEffect
        if (WebViewFeature.isFeatureSupported(WebViewFeature.MUTE_AUDIO)) {
            WebViewCompat.setAudioMuted(view, muted)
            view.evaluateJavascript("openrideSyncMuted($muted)", null)
        } else {
            view.evaluateJavascript(YouTubeEmbed.muteScript(muted), null)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            // First, so nothing the page says from here on reaches the ride.
            player?.let(playback::detachPlayer)
            webView?.apply {
                // Stop audio immediately on navigation away (End Ride → summary) rather
                // than whenever the view happens to be garbage collected.
                loadUrl("about:blank")
                destroy()
            }
            webView = null
        }
    }
}

/** Whether something is already playing music as the class opens: the rider's own app. */
private fun riderMusicPlaying(context: Context): Boolean =
    (context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager)?.isMusicActive == true

/**
 * Page → app callback surface injected as `window.OpenRideBridge` (see [YouTubeEmbed]). Every
 * callback goes through [deliver], which picks the thread and drops those of a stale player.
 */
internal class ClassPlayerBridge(
    private val deliver: (event: () -> Unit) -> Unit,
    private val onEnded: () -> Unit,
    private val onPaused: () -> Unit,
    private val onResumed: () -> Unit,
    private val onMutedChanged: (Boolean) -> Unit,
    private val onDuration: (Double) -> Unit,
    private val onPosition: (Double) -> Unit,
    private val onError: (Int) -> Unit,
) {
    @JavascriptInterface
    fun onVideoEnded() = deliver { onEnded() }

    @JavascriptInterface
    fun onPlayerPaused() = deliver { onPaused() }

    @JavascriptInterface
    fun onPlayerResumed() = deliver { onResumed() }

    @JavascriptInterface
    fun onPlayerMutedChanged(muted: Boolean) = deliver { onMutedChanged(muted) }

    /** The video's length in seconds, once the player knows it. */
    @JavascriptInterface
    fun onDuration(seconds: Double) = deliver { onDuration.invoke(seconds) }

    /** The video's playback position in seconds, reported every 2 s while it plays and as it pauses. */
    @JavascriptInterface
    fun onPosition(seconds: Double) = deliver { onPosition.invoke(seconds) }

    /** YouTube's numeric IFrame error code; nothing else crosses over. */
    @JavascriptInterface
    fun onPlayerError(code: Int) = deliver { onError(code) }
}

private const val HUD_ANIM_MS = 180
