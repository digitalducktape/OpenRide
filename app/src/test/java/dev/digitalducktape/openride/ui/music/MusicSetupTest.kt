package dev.digitalducktape.openride.ui.music

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.Canvas
import android.service.media.MediaBrowserService
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.digitalducktape.openride.core.music.MusicApp
import dev.digitalducktape.openride.core.music.MusicApps
import dev.digitalducktape.openride.core.music.NowPlayingMonitor
import dev.digitalducktape.openride.ui.designsystem.BikeWindow
import dev.digitalducktape.openride.ui.theme.OpenRideTheme
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

/** Music from nothing: one button, one app to pick, Android's switch explained, then the app opens. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w1280dp-h672dp-land-hdpi")
class MusicSetupTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private var hasAccess by mutableStateOf(false)
    private var declined by mutableStateOf(false)
    private var app by mutableStateOf<MusicApp?>(null)
    private var settingsOpened = 0
    private val opened = mutableListOf<String>()
    private var opens = true

    /** Installs an app that can be opened; a music app also serves a media browser. */
    private fun install(packageName: String, label: String, music: Boolean = true) {
        val pm = shadowOf(context.packageManager)
        val launcher = ComponentName(packageName, "$packageName.Main")
        pm.addActivityIfNotPresent(launcher)
        pm.addIntentFilterForActivity(launcher, IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) })
        pm.getInternalMutablePackageInfo(packageName).applicationInfo!!.nonLocalizedLabel = label
        if (!music) return
        val browser = ComponentName(packageName, "$packageName.Browser")
        pm.addServiceIfNotPresent(browser)
        pm.addIntentFilterForService(browser, IntentFilter(MediaBrowserService.SERVICE_INTERFACE))
    }

    private fun show() = compose.setContent {
        OpenRideTheme {
            MusicButton(
                prompt = MusicPrompt.of(hasAccess, declined, app),
                app = app,
                onAppChosen = { app = it },
                onOpenApp = { opened += it.packageName; opens },
                onDeclineControls = { declined = true },
                onOpenAccessSettings = { settingsOpened++ },
            )
        }
    }

    private fun tap(text: String) = compose.onNodeWithText(text).performClick()

    private fun dialogs(): Int {
        compose.waitForIdle()
        return compose.onAllNodes(isDialog()).fetchSemanticsNodes().size
    }

    /** With -Popenride.snapshots=<dir>, writes the open dialog there for design review. */
    private fun snapshot(name: String) {
        val dir = System.getProperty("openride.snapshots") ?: return
        val file = File(dir, "$name.png").apply { parentFile?.mkdirs() }
        compose.waitForIdle()
        val view = ShadowDialog.getLatestDialog().window!!.decorView
        val image = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(image))
        file.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun `setup picks an app, explains Android's switch, then leaves one button that opens the app`() {
        install("com.spotify.music", "Spotify")
        install("com.apple.android.music", "Apple Music")
        show()
        tap(MusicSetupLabels.SET_UP)
        compose.onNodeWithText(MusicSetupLabels.PICK_FIRST).assertIsDisplayed()
        compose.onNodeWithText(MusicSetupLabels.MISSING_APP).assertIsDisplayed()
        snapshot("music-pick")
        tap("Spotify")
        compose.onNodeWithText(MusicSetupLabels.ACCESS_TITLE).assertIsDisplayed()
        assertEquals("the app waits until setup is done", emptyList<String>(), opened)
        snapshot("music-access")
        tap(MusicSetupLabels.CONTINUE)
        assertEquals(1, settingsOpened)
        assertEquals(0, dialogs())

        hasAccess = true
        tap("Open Spotify")
        assertEquals(listOf("com.spotify.music"), opened)
        assertEquals(0, dialogs())
    }

    @Test
    fun `going without the controls opens the app and isn't asked again`() {
        install("com.spotify.music", "Spotify")
        app = MusicApp("com.spotify.music", "Spotify")
        show()
        tap(MusicSetupLabels.SET_UP)
        tap("Just open Spotify")
        assertEquals(0, settingsOpened)
        tap("Open Spotify")
        assertEquals(listOf("com.spotify.music", "com.spotify.music"), opened)
        assertEquals(0, dialogs())
    }

    @Test
    fun `coming back without turning it on offers setup again, with the app remembered`() {
        app = MusicApp("com.spotify.music", "Spotify")
        show()
        repeat(2) {
            tap(MusicSetupLabels.SET_UP)
            tap(MusicSetupLabels.CONTINUE)
        }
        assertEquals(2, settingsOpened)
    }

    @Test
    fun `an app that won't open asks for another`() {
        hasAccess = true
        app = MusicApp("com.spotify.music", "Spotify")
        opens = false
        show()
        tap("Open Spotify")
        assertEquals(1, dialogs())
    }

    @Test
    fun `just opening an app that has gone asks for another`() {
        app = MusicApp("com.spotify.music", "Spotify")
        opens = false
        show()
        tap(MusicSetupLabels.SET_UP)
        tap("Just open Spotify")
        compose.onNodeWithText(MusicSetupLabels.NO_APPS).assertIsDisplayed()
    }

    @Test
    fun `a music app installed again while OpenRide was away is noticed`() {
        val monitor = NowPlayingMonitor(context).apply { setDefaultApp("com.spotify.music") }
        var found: MusicApp? = null
        compose.setContent { found = rememberDefaultMusicApp(monitor) }
        compose.waitForIdle()
        assertNull(found)
        compose.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        install("com.spotify.music", "Spotify")
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.waitForIdle()
        assertEquals("Spotify", found?.label)
    }

    @Test
    fun `with no music app the picker opens the tablet's own store`() {
        install("com.aurora.store", "Aurora Store", music = false)
        assertEquals("com.aurora.store", MusicApps.store(context)?.packageName)
        show()
        tap(MusicSetupLabels.SET_UP)
        compose.onNodeWithText(MusicSetupLabels.NO_APPS).assertIsDisplayed()
        compose.onNodeWithText(MusicSetupLabels.MISSING_APP).assertIsDisplayed()
        snapshot("music-no-apps")
        tap("Open Aurora Store")
        assertEquals("com.aurora.store", shadowOf(context as android.app.Application).nextStartedActivity.component?.packageName)
        assertEquals("the picker waits for the rider to come back", 1, dialogs())
    }

    @Test
    fun `with no store either there is no button to nowhere`() {
        assertNull(MusicApps.store(context))
        show()
        tap(MusicSetupLabels.SET_UP)
        compose.onNodeWithText(MusicSetupLabels.NO_APPS).assertIsDisplayed()
        compose.onNodeWithText("Cancel").assertIsDisplayed()
    }

    @Test
    fun `the explanation fits on the bike's screen`() {
        app = MusicApp("com.apple.android.music", "Apple Music")
        show()
        tap(MusicSetupLabels.SET_UP)
        for (text in MusicSetupLabels.ACCESS_STEPS + listOf(MusicSetupLabels.ACCESS_NOTE, "Just open Apple Music", MusicSetupLabels.CONTINUE)) {
            val node = compose.onNodeWithText(text).assertIsDisplayed()
            assertTrue("$text ${node.getBoundsInRoot()}", node.getBoundsInRoot().bottom < BikeWindow.Height - 16.dp)
        }
    }

    @Test
    fun `the picker fits on the bike's screen with nine apps`() {
        for (i in 1..9) install("music.app$i", "Music $i")
        show()
        tap(MusicSetupLabels.SET_UP)
        for (text in listOf("Music 9", MusicSetupLabels.MISSING_APP, "Cancel")) {
            val node = compose.onNodeWithText(text).assertIsDisplayed()
            assertTrue("$text ${node.getBoundsInRoot()}", node.getBoundsInRoot().bottom < BikeWindow.Height - 16.dp)
        }
        snapshot("music-nine-apps")
    }

    @Test
    fun `going without the controls is remembered`() {
        assertFalse(NowPlayingMonitor(context).controlsDeclined.value)
        NowPlayingMonitor(context).declineControls()
        assertTrue(NowPlayingMonitor(context).controlsDeclined.value)
    }
}
