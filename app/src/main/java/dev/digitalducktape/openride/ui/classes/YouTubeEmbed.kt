package dev.digitalducktape.openride.ui.classes

/**
 * Builds the host page for the in-app class player (superseding the earlier intent-based
 * handoff): a full-viewport YouTube embed on the privacy-enhanced
 * `youtube-nocookie.com` domain, driven through YouTube's official IFrame Player API so the
 * app can keep the video in step with the ride:
 *
 * - `openridePause()` / `openrideResume()` (called from the WebView via `evaluateJavascript`)
 *   pause/resume playback when the *ride* pauses — whether from the Pause button or the
 *   freewheel auto-pause.
 * - `openrideSetMuted(true|false)` silences or restores the class's own audio (#72), so a rider
 *   can listen to their own music instead. This is the fallback for a WebView that can't be
 *   muted as a whole; where it can, VideoRideScreen does that and never calls this. Muting rebuilds the player at the same second with
 *   `mute: 1`, rather than calling `mute()`: Android gives the sound to one app at a time, and
 *   the WebView only stays out of that when its video has been silent from its first frame. A
 *   video muted part-way keeps its claim, so the rider's music app starting would pause the
 *   class (bike test, 2026-11-11). Unmuting is `unMute()`, which takes the sound back from the
 *   music app, as starting any class does.
 * - When the player reaches ENDED, the page notifies the app through the injected
 *   `OpenRideBridge` JavaScript interface so the workout can finish, or offer a cooldown.
 *
 * The bike tablet can't keep up with YouTube's default pick (#73), so [H264_PREFERENCE_SCRIPT]
 * has the page report the codecs it decodes badly as unsupported, the way a browser without
 * them would. YouTube then chooses the stream itself, as it always does (except on an old
 * WebView, see [html]), and its own quality menu (the player's gear) still works for a rider who
 * wants to pick by hand.
 *
 * ToS constraints (PRD Non-Goal #5) still shape the parameters: YouTube's own player chrome
 * stays enabled (`"controls": 1`), playback control goes through the official player API
 * only (the one exception is the old-WebView quality in [html], which that API no longer
 * offers), and nothing is ever downloaded or cached — the WebView streams from YouTube's player
 * exactly like a browser would.
 */
object YouTubeEmbed {

    /** Base URL handed to `WebView.loadDataWithBaseURL` so the embed runs in a real
     *  https origin (required for YouTube's player to allow playback). */
    const val BASE_URL = "https://www.youtube-nocookie.com"

    /** Name of the JavaScript interface the hosting WebView injects (see VideoRideScreen);
     *  the page calls `OpenRideBridge.onVideoEnded()` when playback completes. */
    const val BRIDGE_NAME = "OpenRideBridge"

    /** YouTube video ids are URL-safe by construction; anything else is rejected outright
     *  rather than escaped, since a non-matching id can only be a bug or an injection. */
    private val VIDEO_ID = Regex("^[A-Za-z0-9_-]{5,20}$")

    /**
     * @param startMuted build the player silent from its first frame (a class started over the
     *   rider's music, on a WebView that can't be muted as a whole).
     * @param hideCaptions start the class with captions off (the rider's setting). YouTube has no
     *   player parameter that turns captions *off* (`cc_load_policy` only forces them on), so the
     *   page unloads the captions module once the player is ready and again whenever YouTube
     *   reloads it. The player's CC button still turns them back on.
     * @param oldWebView the WebView can't run document-start scripts, so the page sets up the
     *   player's frame itself: [H264_PREFERENCE_SCRIPT], and 1080p from the first frame. On the
     *   original Bike's tablet (WebView 91) the picture freezes for good when Auto steps up from
     *   720p to 1080p. Playing one quality avoids the step; the rider can still pick another from
     *   the player's gear, which doesn't freeze.
     * @param startPaused the ride is paused as the player is built. A pause sent with
     *   `evaluateJavascript` before the page has loaded is lost, so it has to be in the page.
     * @param startSec where to start: the ride's bookmark when a class is reopened.
     */
    fun html(
        videoId: String,
        startMuted: Boolean = false,
        hideCaptions: Boolean = false,
        oldWebView: Boolean = false,
        startPaused: Boolean = false,
        startSec: Double = 0.0,
    ): String {
        require(VIDEO_ID.matches(videoId)) { "Not a YouTube video id: $videoId" }
        val startAt = if (startSec.isFinite()) startSec.toInt().coerceAtLeast(0) else 0
        return """
            <!doctype html>
            <html>
            <head>
            <meta name="viewport" content="width=device-width, initial-scale=1">
            <style>
              html, body { margin: 0; height: 100%; background: #000; overflow: hidden; }
              #player { position: absolute; inset: 0; width: 100%; height: 100%; border: 0; }
            </style>
            </head>
            <body>
            <div id="player"></div>
            <script>
              var player = null;
              // On a WebView without document-start scripts, reach into the player's frame (it
              // shares this page's origin) as it loads, until the video is playing.
              var oldWebView = $oldWebView;
              var preferH264 = $PREFER_H264;
              var frameTimer = null;
              function watchPlayerFrame() {
                if (!oldWebView) { return; }
                clearInterval(frameTimer);
                var qualitySet = false;
                frameTimer = setInterval(function () {
                  var frame = document.querySelector('iframe');
                  if (!frame) { return; }
                  try {
                    preferH264(frame.contentWindow);
                    var inner = frame.contentDocument.getElementById('movie_player');
                    if (!qualitySet && inner && inner.setPlaybackQualityRange) {
                      inner.setPlaybackQualityRange('hd1080', 'hd1080');
                      qualitySet = true;
                    }
                  } catch (err) { /* not ready */ }
                }, 4);
              }
              // The ride can pause before the player finishes bootstrapping; remember the
              // latest requested state and apply it in onReady.
              var wantPaused = $startPaused;
              // Likewise the rider's mute choice (#72).
              var wantMuted = $startMuted;
              // The rider's "hide captions" setting: cleared across a short post-PLAYING startup
              // window so late-loading YouTube ASR tracks ("[Music]") and muted-autoplay captions
              // don't pop back up, while still letting a rider who taps the CC button mid-ride
              // turn captions back on and keep them.
              var hideCaptions = $hideCaptions;
              var captionsDropped = false;
              var hasPlayed = false;
              var captionTimers = [];
              var pauseTimer = null;
              var positionTimer = null;
              var pauseConfirmed = false;
              var pauseIgnoreUntil = 0;
              var resumeIgnoreUntil = 0;
              var muteIgnoreUntil = 0;

              function clearPauseTimer() {
                if (pauseTimer) { clearTimeout(pauseTimer); pauseTimer = null; }
              }

              function clearPositionTimer() {
                if (positionTimer) { clearInterval(positionTimer); positionTimer = null; }
              }

              // Where the player on screen was asked to start, and whether it has got there.
              var builtAt = 0;
              var positionConfirmed = false;

              function reportPosition(p) {
                if (window.$BRIDGE_NAME && window.$BRIDGE_NAME.onPosition && p && p.getCurrentTime) {
                  // A player told to start at 14:46 reads 0 until it has seeked there; passing
                  // that on would wipe the ride's bookmark.
                  if (!positionConfirmed && builtAt >= 1 && p.getCurrentTime() < 1) { return; }
                  positionConfirmed = true;
                  window.$BRIDGE_NAME.onPosition(p.getCurrentTime());
                }
              }

              // A live stream has no place to come back to: it rejoins live.
              function isLiveVideo(p) {
                var videoData = p.getVideoData ? p.getVideoData() : null;
                return !!(videoData && videoData.isLive);
              }

              function startPositionTimer(p) {
                clearPositionTimer();
                reportPosition(p);
                positionTimer = setInterval(function () {
                  if (player === p && p.getPlayerState && p.getPlayerState() === YT.PlayerState.PLAYING) {
                    reportPosition(p);
                  } else {
                    clearPositionTimer();
                  }
                }, 2000);
              }

              function clearCaptionTimers() {
                while (captionTimers.length) { clearTimeout(captionTimers.pop()); }
              }

              function dropCaptions(p, finishWindow) {
                if (!hideCaptions || captionsDropped || !p) { return; }
                try {
                  var loaded = p.getOptions ? p.getOptions() : [];
                  var hasCap = loaded.indexOf('captions') >= 0;
                  var hasCc = loaded.indexOf('cc') >= 0;
                  if (hasCap || hasCc || hasPlayed) {
                    // Explicitly clear the active track before unloading the module: YouTube's
                    // ASR captions often ignore unloadModule() alone or re-activate on muted start.
                    if (p.setOption) {
                      try { p.setOption('captions', 'track', {}); } catch (_) {}
                      try { p.setOption('cc', 'track', {}); } catch (_) {}
                    }
                    if (p.unloadModule) {
                      try { p.unloadModule('captions'); } catch (_) {}
                      try { p.unloadModule('cc'); } catch (_) {}
                    }
                  }
                  if (finishWindow) { captionsDropped = true; }
                } catch (err) { /* YouTube renamed its module: captions simply show, as before. */ }
              }

              function scheduleCaptionSweeps(p) {
                if (!hideCaptions || captionsDropped) { return; }
                clearCaptionTimers();
                [600, 1800, 3600].forEach(function (ms, idx, arr) {
                  var isLast = idx === arr.length - 1;
                  captionTimers.push(setTimeout(function () {
                    if (player === p) { dropCaptions(p, isLast); }
                  }, ms));
                });
              }

              // Whether the player on screen was built silent, the only kind of silence
              // that lets the rider's music play alongside.
              var builtMuted = false;

              function buildPlayer(startSec) {
                builtMuted = wantMuted;
                builtAt = startSec;
                positionConfirmed = false;
                watchPlayerFrame();
                player = new YT.Player('player', {
                  host: '$BASE_URL',
                  videoId: '$videoId',
                  playerVars: {
                    "autoplay": 1, "playsinline": 1, "controls": 1, "rel": 0, "modestbranding": 1,
                    "mute": wantMuted ? 1 : 0, "start": Math.floor(startSec)
                  },
                  events: {
                    onReady: function (e) {
                      if (e.target !== player) { return; }
                      // Muted while this player was still loading: start over, silent.
                      if (wantMuted && !builtMuted) { rebuildPlayer(); return; }
                      if (wantMuted && e.target.mute) { e.target.mute(); }
                      if (wantPaused) {
                        pauseConfirmed = false;
                        pauseIgnoreUntil = Date.now() + 1200;
                        e.target.pauseVideo();
                      } else {
                        e.target.playVideo();
                      }
                      dropCaptions(e.target, false);
                    },
                    // The captions module often loads after onReady (with the video's tracks).
                    onApiChange: function (e) {
                      if (e.target !== player) { return; }
                      dropCaptions(e.target, false);
                    },
                    onStateChange: function (e) {
                      if (e.target !== player) { return; }
                      if (e.data === YT.PlayerState.ENDED) {
                        clearPauseTimer();
                        clearPositionTimer();
                        if (window.$BRIDGE_NAME) {
                          window.$BRIDGE_NAME.onVideoEnded();
                        }
                        return;
                      }
                      // The length is only known once the video is playing (telemetry, #85).
                      if (e.data === YT.PlayerState.PLAYING) {
                        clearInterval(frameTimer);
                        clearPauseTimer();
                        if (wantPaused) {
                          if (!pauseConfirmed || Date.now() < pauseIgnoreUntil || document.visibilityState !== 'visible') {
                            if (e.target && e.target.pauseVideo) { e.target.pauseVideo(); }
                          } else {
                            wantPaused = false;
                            pauseConfirmed = false;
                            if (window.$BRIDGE_NAME && window.$BRIDGE_NAME.onPlayerResumed) {
                              window.$BRIDGE_NAME.onPlayerResumed();
                            }
                          }
                        }
                        if (!hasPlayed) {
                          hasPlayed = true;
                          dropCaptions(e.target, false);
                          scheduleCaptionSweeps(e.target);
                        }
                        var isLive = isLiveVideo(e.target);
                        if (!isLive && window.$BRIDGE_NAME && window.$BRIDGE_NAME.onDuration && e.target.getDuration) {
                          window.$BRIDGE_NAME.onDuration(e.target.getDuration());
                        }
                        if (!isLive) {
                          startPositionTimer(e.target);
                        } else {
                          clearPositionTimer();
                        }
                        return;
                      }
                      // Sync direct YouTube Pause taps back into the ride after a short debounce
                      // so timeline scrubbing and background app-switching don't pause the ride.
                      if (e.data === YT.PlayerState.PAUSED) {
                        clearPositionTimer();
                        // Exactly where it stopped, or was scrubbed to while paused.
                        if (!isLiveVideo(e.target)) { reportPosition(e.target); }
                        if (wantPaused) {
                          pauseConfirmed = true;
                          return;
                        }
                        if (hasPlayed && document.visibilityState === 'visible' && Date.now() >= resumeIgnoreUntil) {
                          clearPauseTimer();
                          pauseTimer = setTimeout(function () {
                            pauseTimer = null;
                            if (
                              player === e.target &&
                              !wantPaused &&
                              document.visibilityState === 'visible' &&
                              e.target.getPlayerState &&
                              e.target.getPlayerState() === YT.PlayerState.PAUSED &&
                              window.$BRIDGE_NAME &&
                              window.$BRIDGE_NAME.onPlayerPaused
                            ) {
                              wantPaused = true;
                              pauseConfirmed = true;
                              window.$BRIDGE_NAME.onPlayerPaused();
                            }
                          }, 450);
                        }
                        return;
                      }
                      clearPauseTimer();
                      clearPositionTimer();
                    },
                    // YouTube's numeric error code and nothing else (telemetry, #85).
                    onError: function (e) {
                      if (e.target !== player) { return; }
                      clearInterval(frameTimer);
                      if (window.$BRIDGE_NAME) { window.$BRIDGE_NAME.onPlayerError(e.data); }
                    }
                  }
                });
              }

              function rebuildPlayer() {
                var at = player.getCurrentTime ? player.getCurrentTime() : 0;
                // Rebuilt before it got to its start: still start there.
                if (!positionConfirmed && at < 1) { at = builtAt; }
                clearCaptionTimers();
                clearPauseTimer();
                clearPositionTimer();
                pauseConfirmed = false;
                captionsDropped = false;
                hasPlayed = false;
                player.destroy();
                buildPlayer(at);
              }

              function onYouTubeIframeAPIReady() { buildPlayer($startAt); }

              function openridePause() {
                clearPauseTimer();
                wantPaused = true;
                var alreadyPaused = !!(player && player.getPlayerState && player.getPlayerState() === YT.PlayerState.PAUSED);
                pauseConfirmed = alreadyPaused;
                pauseIgnoreUntil = alreadyPaused ? 0 : Date.now() + 1200;
                if (!alreadyPaused && player && player.pauseVideo) { player.pauseVideo(); }
              }

              function openrideSetMuted(muted) {
                if (muted === wantMuted) { return; }
                wantMuted = muted;
                muteIgnoreUntil = Date.now() + 1200;
                // A player still loading picks the choice up in onReady.
                if (!player || !player.getCurrentTime) { return; }
                if (muted) { rebuildPlayer(); } else { player.unMute(); }
              }

              // Mirror WebView-level mute into YouTube's own speaker icon without rebuilding.
              function openrideSyncMuted(muted) {
                wantMuted = muted;
                builtMuted = true;
                muteIgnoreUntil = Date.now() + 800;
                if (!player) { return; }
                if (muted) {
                  if (player.mute) { player.mute(); }
                } else {
                  if (player.unMute) { player.unMute(); }
                }
              }

              // YouTube's IFrame API has no mute-change event; poll isMuted() lightly while
              // visible so tapping YouTube's own speaker button stays in sync with OpenRide.
              setInterval(function () {
                if (!hasPlayed || !player || !player.isMuted || document.visibilityState !== 'visible') { return; }
                if (Date.now() < muteIgnoreUntil) { return; }
                var mutedNow = !!player.isMuted();
                if (mutedNow !== wantMuted) {
                  wantMuted = mutedNow;
                  if (window.$BRIDGE_NAME && window.$BRIDGE_NAME.onPlayerMutedChanged) {
                    window.$BRIDGE_NAME.onPlayerMutedChanged(mutedNow);
                  }
                }
              }, 400);

              function openrideResume() {
                clearPauseTimer();
                pauseConfirmed = false;
                pauseIgnoreUntil = 0;
                wantPaused = false;
                var alreadyPlaying = !!(player && player.getPlayerState && player.getPlayerState() === YT.PlayerState.PLAYING);
                resumeIgnoreUntil = alreadyPlaying ? 0 : Date.now() + 1200;
                if (!alreadyPlaying && player && player.playVideo) { player.playVideo(); }
              }

              var tag = document.createElement('script');
              tag.src = 'https://www.youtube.com/iframe_api';
              document.body.appendChild(tag);
            </script>
            </body>
            </html>
        """.trimIndent()
    }

    /** The call that mutes or unmutes the class's audio (#72), for `WebView.evaluateJavascript`. */
    fun muteScript(muted: Boolean): String = "openrideSetMuted($muted)"

    /** The mute button's label: what a tap does next. */
    fun muteLabel(muted: Boolean): String = if (muted) "Unmute class" else "Mute class"

    /**
     * Where [H264_PREFERENCE_SCRIPT] runs: the host page and the player's iframe (both on
     * [BASE_URL]), and `youtube.com` should the player ever be served from there.
     */
    val PLAYER_ORIGINS: Set<String> = setOf(BASE_URL, "https://www.youtube.com")

    /**
     * Makes YouTube send H.264 (#73). Run at document start in the player's frame, before
     * YouTube's player asks what the device can play, it answers "no" for VP8, VP9 and AV1
     * through the three ways a page can ask: `MediaSource.isTypeSupported`,
     * `HTMLMediaElement.canPlayType` and `navigator.mediaCapabilities.decodingInfo`.
     *
     * Why: measured on a Gen 2 bike (MT8173, 2026-11-11) with a 1080p60 scenic ride and 30-70
     * Mbps to spare. Left alone, YouTube picked VP9 1080p60, the tablet dropped about 40% of its
     * frames, and the player stepped down to 720p and then 480p30 within 45 seconds. With this
     * script it played H.264 at 720p60 dropping about 2%. The original Bike has no hardware VP9
     * decoder at all (the issue's report). H.264 tops out at 1080p, which is the screen.
     */
    val H264_PREFERENCE_SCRIPT: String get() = "($PREFER_H264)(window);"

    /** [H264_PREFERENCE_SCRIPT] as a function of the window to patch. */
    private val PREFER_H264: String = """
        function (window) {
          if (window.__openrideH264) { return; }
          window.__openrideH264 = true;
          var avoid = /vp0?9|vp8|av01/i;
          var ms = window.MediaSource;
          if (ms && ms.isTypeSupported) {
            var isTypeSupported = ms.isTypeSupported.bind(ms);
            ms.isTypeSupported = function (type) { return !avoid.test(String(type)) && isTypeSupported(type); };
          }
          var canPlayType = window.HTMLMediaElement.prototype.canPlayType;
          window.HTMLMediaElement.prototype.canPlayType = function (type) {
            return avoid.test(String(type)) ? '' : canPlayType.call(this, type);
          };
          var mc = window.navigator.mediaCapabilities;
          if (mc && mc.decodingInfo) {
            var decodingInfo = mc.decodingInfo.bind(mc);
            mc.decodingInfo = function (config) {
              if (config && config.video && avoid.test(String(config.video.contentType))) {
                return Promise.resolve({ supported: false, smooth: false, powerEfficient: false });
              }
              return decodingInfo(config);
            };
          }
        }
    """.trimIndent()
}
