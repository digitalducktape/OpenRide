package dev.digitalducktape.openride.overlay

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.ComposeView
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import dev.digitalducktape.openride.MainActivity
import dev.digitalducktape.openride.R
import dev.digitalducktape.openride.appContainer
import dev.digitalducktape.openride.core.ride.RideSessionManager
import dev.digitalducktape.openride.core.ride.RideSessionState
import dev.digitalducktape.openride.core.telemetry.OverlayView
import dev.digitalducktape.openride.ui.floating.FloatingMode
import dev.digitalducktape.openride.ui.designsystem.riderAccent
import dev.digitalducktape.openride.ui.floating.FloatingMetricsActions
import dev.digitalducktape.openride.ui.floating.FloatingMetricsCard
import dev.digitalducktape.openride.ui.floating.FloatingMetricsState
import dev.digitalducktape.openride.ui.floating.FloatingScale
import dev.digitalducktape.openride.ui.floating.FloatingRideSavedCard
import dev.digitalducktape.openride.ui.floating.toFloatingMetrics
import dev.digitalducktape.openride.ui.ride.LiveRideFeed
import dev.digitalducktape.openride.ui.theme.OpenRideTheme
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Keeps an app ride recording while another app is in front, and floats its live metrics over
 * that app (#100).
 *
 * A foreground service for the whole of a Just Ride or class ride ([RideOverlayPolicy.serviceWanted];
 * [start] is called when one begins), so Android keeps the process, the sensor binding and the
 * ride's 1 Hz ticker alive with OpenRide in the background. The ride itself is still the one
 * [RideSessionManager]: ending it here saves it to History exactly as the ride screen would.
 *
 * While OpenRide is not in front and the rider allows it ("display over other apps", and the
 * Profile switch), it adds a [FloatingMetricsCard] window over the other app. The rider drags
 * it anywhere (dragging is handled on the view, with raw screen coordinates, since the window
 * moves under the finger), taps it between compact and expanded, minimises it to a bubble, or
 * hides it until they next leave OpenRide. Mode, size and position are kept in
 * [RideOverlaySettings].
 */
class RideOverlayService : Service(), LifecycleOwner, SavedStateRegistryOwner {

    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedStateController = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val savedStateRegistry: SavedStateRegistry get() = savedStateController.savedStateRegistry

    private lateinit var scope: CoroutineScope
    private lateinit var windowManager: WindowManager
    private val rides: RideSessionManager get() = appContainer.rideSessionManager
    private val settings: RideOverlaySettings get() = appContainer.rideOverlaySettings

    private val hidden = MutableStateFlow(false)
    private val endedHere = MutableStateFlow(false)
    private val savedDismissed = MutableStateFlow(false)
    private val content = MutableStateFlow(OverlayContent.None)
    /** The card's scale mid-pinch; saved to [settings] when the fingers lift. */
    private val pinchScale = MutableStateFlow<Float?>(null)
    private lateinit var metrics: StateFlow<FloatingMetricsState>

    /** The latest start request: stopping by it never stops a service a newer ride just asked for. */
    private var lastStartId = 0

    private var frame: DragFrame? = null
    /** The window's position when the current drag began; drags move it by the finger's total travel. */
    private var dragFromX = 0
    private var dragFromY = 0
    private var params: WindowManager.LayoutParams? = null
    /** Where the rider put the card; null until the window's first layout. Resizing never changes it. */
    private var spot: OverlaySpot? = null

    override fun onCreate() {
        super.onCreate()
        savedStateController.performRestore(null)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        scope = MainScope()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager

        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification(), foregroundType())

        val container = appContainer
        // Collected from now, so the card's power graph already has the last minute when it appears.
        metrics = LiveRideFeed(
            container.rideSessionManager,
            container.bikeDataSource,
            container.profileRepository,
            container.activeProfileHolder,
            container.heartRateDataSource,
            container.routeHolder,
            sensorsOffline = container.sensorsOffline,
            units = container.unitsSettings.system,
        ).uiState.toFloatingMetrics().stateIn(scope, SharingStarted.Eagerly, FloatingMetricsState())

        val appInFront = ProcessLifecycleOwner.get().lifecycle.currentStateFlow
            .map { it.isAtLeast(Lifecycle.State.STARTED) }
            .distinctUntilChanged()

        scope.launch {
            // Hidden lasts until the rider next leaves OpenRide.
            appInFront.collect { if (it) hidden.value = false }
        }
        scope.launch {
            // A new ride can reach this same service before it stops: its "saved" card starts afresh.
            rides.state.collect {
                if (it == RideSessionState.Active) {
                    endedHere.value = false
                    savedDismissed.value = false
                }
            }
        }
        scope.launch {
            val saved = combine(endedHere, savedDismissed, ::Pair)
            combine(rides.state, appInFront, settings.prefs, hidden, saved) { state, inFront, prefs, isHidden, (ended, dismissed) ->
                RideOverlayPolicy.decide(
                    state = state,
                    isGameRide = rides.isGameRide,
                    appInFront = inFront,
                    enabled = prefs.enabled,
                    // Read each time: the rider grants it in Android's settings, outside the app.
                    permitted = Settings.canDrawOverlays(this@RideOverlayService),
                    hidden = isHidden,
                    endedHere = ended,
                    savedDismissed = dismissed,
                )
            }.distinctUntilChanged().collect(::apply)
        }
        scope.launch {
            // Usage metrics (#100): which view the card is on screen in, for ride_end.
            combine(content, settings.prefs.map { it.mode }) { shown, mode ->
                if (shown == OverlayContent.Metrics && frame != null) mode.telemetryView() else null
            }.distinctUntilChanged().collect { view -> appContainer.rideSessionTracker?.overlayShowing(view) }
        }
        scope.launch {
            // The overlay window keeps the screen on through the ride and brief pauses, as the ride screen does.
            rides.keepAwake.collect { awake -> updateParams { setKeepScreenOn(awake) } }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStartId = startId
        if (intent?.action == ACTION_SHOW) hidden.value = false
        // Not sticky: a ride doesn't survive the process, so a restarted service would have nothing to show.
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        removeWindow()
        scope.cancel()
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        super.onDestroy()
    }

    private fun apply(decision: OverlayDecision) {
        when (decision) {
            OverlayDecision.StopService -> {
                removeWindow()
                // Only if no newer start came in; otherwise the next decision (a new ride) keeps it.
                if (stopSelfResult(lastStartId)) ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            }
            is OverlayDecision.Show -> {
                content.value = decision.content
                if (decision.content == OverlayContent.None) removeWindow() else addWindow()
            }
        }
    }

    // --- The window ---------------------------------------------------------------------------

    @SuppressLint("ClickableViewAccessibility")
    private fun addWindow() {
        if (frame != null) return
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        val prefs = settings.prefs.value
        val metricsDm = resources.displayMetrics
        val margin = (EDGE_MARGIN_DP * metricsDm.density).toInt()
        val layout = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            // Not focusable: the app underneath keeps the keyboard and every touch outside the card.
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = if (prefs.x == RideOverlayPrefs.UNPLACED) 0 else prefs.x
            y = if (prefs.y == RideOverlayPrefs.UNPLACED) margin else prefs.y
            setKeepScreenOn(rides.keepAwake.value)
        }
        val view = DragFrame(
            this,
            onDragStart = { params?.let { dragFromX = it.x; dragFromY = it.y } },
            onDrag = { dx, dy ->
                updateParams { x = dragFromX + dx; y = dragFromY + dy }
                // Kept as it goes, so a number changing width mid-drag doesn't pull the card back.
                val view = frame
                val layout = params
                if (view != null && layout != null) spot = OverlaySpot(layout.x, layout.y, view.width, view.height)
            },
            onDragEnd = {
                spot?.let { s -> settings.update { it.copy(x = s.x, y = s.y, width = s.width, height = s.height) } }
            },
            onPinch = { factor ->
                val from = pinchScale.value ?: settings.prefs.value.scale
                pinchScale.value = FloatingScale.clamp(from * factor)
            },
            onPinchEnd = {
                pinchScale.value?.let { scale -> settings.update { it.copy(scale = scale) } }
                pinchScale.value = null
            },
        ).apply {
            setViewTreeLifecycleOwner(this@RideOverlayService)
            setViewTreeSavedStateRegistryOwner(this@RideOverlayService)
            addView(ComposeView(context).apply { setContent { OverlayContent() } })
            // A card that changes size (compact → expanded) must stay on screen. Only on a real
            // size change: updating the window lays it out again, which would call this again.
            addOnLayoutChangeListener { v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
                if (right - left == oldRight - oldLeft && bottom - top == oldBottom - oldTop) return@addOnLayoutChangeListener
                if (v.width == 0) return@addOnLayoutChangeListener
                val from = spot ?: prefs.spot(
                    // First time: top-right, where video players usually keep the least.
                    unplacedX = metricsDm.widthPixels - v.width - margin,
                    unplacedY = margin,
                    width = v.width,
                    height = v.height,
                ).also { spot = it }
                updateParams {
                    val (newX, newY) = from.place(v.width, v.height, metricsDm.widthPixels, metricsDm.heightPixels)
                    x = newX
                    y = newY
                }
            }
        }
        try {
            windowManager.addView(view, layout)
            frame = view
            params = layout
        } catch (e: RuntimeException) {
            // The permission went between the check and here (BadTokenException / SecurityException).
            Log.w(TAG, "Couldn't add the floating metrics window", e)
        }
    }

    private fun removeWindow() {
        val view = frame ?: return
        frame = null
        params = null
        spot = null
        runCatching { windowManager.removeView(view) }
        if (lifecycleRegistry.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
        }
    }

    /** Changes the window's layout, keeping the card fully on screen. */
    private fun updateParams(change: WindowManager.LayoutParams.() -> Unit) {
        val view = frame ?: return
        val layout = params ?: return
        val before = Triple(layout.x, layout.y, layout.flags)
        layout.change()
        val dm = resources.displayMetrics
        layout.x = layout.x.coerceIn(0, (dm.widthPixels - view.width).coerceAtLeast(0))
        layout.y = layout.y.coerceIn(0, (dm.heightPixels - view.height).coerceAtLeast(0))
        if (Triple(layout.x, layout.y, layout.flags) != before) runCatching { windowManager.updateViewLayout(view, layout) }
    }

    private fun WindowManager.LayoutParams.setKeepScreenOn(on: Boolean) {
        flags = if (on) {
            flags or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        } else {
            flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON.inv()
        }
    }

    @Composable
    private fun OverlayContent() {
        val rider by appContainer.activeProfile.collectAsState()
        val shown by content.collectAsState()
        val state by metrics.collectAsState()
        val prefs by settings.prefs.collectAsState()
        val pinching by pinchScale.collectAsState()
        OpenRideTheme(accent = riderAccent(rider?.avatarColor)) {
            when (shown) {
                OverlayContent.Metrics -> FloatingMetricsCard(
                    state = state,
                    mode = prefs.mode,
                    scale = pinching ?: prefs.scale,
                    row = prefs.row,
                    details = prefs.details,
                    seeThrough = prefs.seeThrough,
                    actions = FloatingMetricsActions(
                        onModeChange = { mode -> used { settings.update { it.copy(mode = mode) } } },
                        onScaleChange = { scale -> used { settings.update { it.copy(scale = scale) } } },
                        onRowChange = { row -> used { settings.update { it.copy(row = row) } } },
                        onPauseResume = {
                            used { if (rides.state.value == RideSessionState.Paused) rides.resume() else rides.pause() }
                        },
                        onEnd = {
                            appContainer.rideSessionTracker?.markEndedFromOverlay()
                            endedHere.value = true
                            scope.launch { rides.stop() }
                        },
                        onOpenApp = { used(::openApp) },
                        onClose = { used { hidden.value = true } },
                        onDetailsChange = { open -> used { settings.update { it.copy(details = open) } } },
                        onSeeThroughChange = { on -> used { settings.update { it.copy(seeThrough = on) } } },
                    ),
                )
                OverlayContent.Saved -> FloatingRideSavedCard(onOpenApp = ::openApp, onDismiss = { savedDismissed.value = true })
                OverlayContent.None -> Unit
            }
        }
    }

    /** Runs a card action, noting for usage metrics that the rider used the card this ride. */
    private inline fun used(action: () -> Unit) {
        appContainer.rideSessionTracker?.markOverlayUsed()
        action()
    }

    private fun FloatingMode.telemetryView(): OverlayView = when (this) {
        FloatingMode.Bubble -> OverlayView.BUBBLE
        FloatingMode.Compact -> OverlayView.ROW
        FloatingMode.Expanded -> OverlayView.FULL
    }

    /** Brings OpenRide forward (single task: where the rider left it, or the summary after an end here). */
    private fun openApp() {
        startActivity(
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT),
        )
    }

    // --- The notification Android requires of a foreground service ------------------------------

    private fun notification(): Notification {
        val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Ride in progress", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Shown while OpenRide records a ride, so it keeps recording behind other apps"
                setShowBadge(false)
            },
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val show = PendingIntent.getService(
            this, 1, Intent(this, RideOverlayService::class.java).setAction(ACTION_SHOW), PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_ride)
            .setContentTitle("Ride in progress")
            .setContentText("OpenRide keeps recording while you use other apps")
            .setContentIntent(open)
            .addAction(0, "Show metrics", show)
            .setOngoing(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_WORKOUT)
            .build()
    }

    private fun foregroundType(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0

    /**
     * The window's root: lets taps through to the card, and takes over a touch once it moves
     * past the touch slop (moving the window by the finger's raw screen movement) or a second
     * finger comes down (pinching the card bigger or smaller).
     */
    internal class DragFrame(
        context: Context,
        private val onDragStart: () -> Unit,
        /** The finger's travel since it went down, in whole pixels (not per event: rounding each lost ~40 %). */
        private val onDrag: (dx: Int, dy: Int) -> Unit,
        private val onDragEnd: () -> Unit,
        private val onPinch: (factor: Float) -> Unit,
        private val onPinchEnd: () -> Unit,
    ) : FrameLayout(context) {
        private val slop = ViewConfiguration.get(context).scaledTouchSlop
        private var pinching = false
        private val scaleDetector = ScaleGestureDetector(
            context,
            object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                override fun onScale(detector: ScaleGestureDetector): Boolean {
                    onPinch(detector.scaleFactor)
                    return true
                }
            },
        )
        private var downX = 0f
        private var downY = 0f
        private var dragging = false

        override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
            // The detector sees the touch from its start, while a child (a button) still has it,
            // so the second finger's arrival is not missed. Once this frame intercepts, events go
            // to onTouchEvent instead, so none is fed twice (a DOWN on no child may be: harmless).
            scaleDetector.onTouchEvent(ev)
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> down(ev)
                MotionEvent.ACTION_POINTER_DOWN -> {
                    pinching = true
                    return true
                }
                // From here onTouchEvent moves the window by the travel since touch-down, so the
                // card catches up the slop and stays under the finger (bike test, 2026-12-02).
                MotionEvent.ACTION_MOVE -> if (!dragging && hypot(ev.rawX - downX, ev.rawY - downY) > slop) {
                    dragging = true
                    onDragStart()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> dragging = false
            }
            return dragging || pinching
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(ev: MotionEvent): Boolean {
            scaleDetector.onTouchEvent(ev)
            if (ev.actionMasked == MotionEvent.ACTION_POINTER_DOWN) {
                // The drag ends where the pinch starts, and that spot is kept.
                if (dragging) onDragEnd()
                dragging = false
                pinching = true
            }
            if (pinching) {
                // A pinch never turns into a drag: the window would jump as fingers lift one by one.
                if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) {
                    pinching = false
                    dragging = false
                    onPinchEnd()
                }
                return true
            }
            when (ev.actionMasked) {
                // No child took the touch (the gap between buttons): drags start from here too.
                MotionEvent.ACTION_DOWN -> down(ev)
                MotionEvent.ACTION_MOVE -> {
                    if (!dragging && hypot(ev.rawX - downX, ev.rawY - downY) > slop) {
                        dragging = true
                        onDragStart()
                    }
                    if (dragging) onDrag((ev.rawX - downX).roundToInt(), (ev.rawY - downY).roundToInt())
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (dragging) onDragEnd()
                    dragging = false
                }
            }
            return true
        }

        /**
         * Measures the card against the whole screen. A wrap-content window is first measured at
         * Android's preferred dialog width (870 px on the bike) and only retried wider when a view
         * reports MEASURED_STATE_TOO_SMALL, which Compose never does: the card's last buttons were
         * squeezed out (bike test, 2026-12-02). The service keeps the window on screen.
         */
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val dm = resources.displayMetrics
            super.onMeasure(
                MeasureSpec.makeMeasureSpec(dm.widthPixels, MeasureSpec.AT_MOST),
                MeasureSpec.makeMeasureSpec(dm.heightPixels, MeasureSpec.AT_MOST),
            )
        }

        private fun down(ev: MotionEvent) {
            downX = ev.rawX
            downY = ev.rawY
            dragging = false
            pinching = false
        }
    }

    companion object {
        private const val TAG = "RideOverlay"
        private const val CHANNEL_ID = "ride_in_progress"
        private const val NOTIFICATION_ID = 100
        private const val ACTION_SHOW = "dev.digitalducktape.openride.overlay.SHOW"
        private const val EDGE_MARGIN_DP = 24

        /** Starts the service for a ride that has just begun (the app is in front, so Android allows it). */
        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, RideOverlayService::class.java))
        }

        /** Whether the rider has allowed "display over other apps". */
        fun permitted(context: Context): Boolean = Settings.canDrawOverlays(context)

        /** Android's "display over other apps" page for OpenRide. */
        fun permissionIntent(context: Context): Intent =
            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, android.net.Uri.parse("package:${context.packageName}"))
    }
}
