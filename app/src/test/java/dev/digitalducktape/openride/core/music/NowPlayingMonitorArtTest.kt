package dev.digitalducktape.openride.core.music

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NowPlayingMonitorArtTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun cover(color: Int) = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }

    private fun meta(title: String, art: Bitmap?) = MediaMetadata.Builder()
        .putString(MediaMetadata.METADATA_KEY_TITLE, title)
        .putString(MediaMetadata.METADATA_KEY_ARTIST, "Artist")
        .putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, art)
        .build()

    private val session = MediaSession(context, "music")
    private val controller = MediaController(context, session.sessionToken)

    private fun monitor(): NowPlayingMonitor {
        Settings.Secure.putString(
            context.contentResolver,
            "enabled_notification_listeners",
            ComponentName(context, NowPlayingListenerService::class.java).flattenToString(),
        )
        shadowOf(controller).setPackageName("com.example.music")
        shadowOf(controller).setPlaybackState(
            PlaybackState.Builder().setState(PlaybackState.STATE_PLAYING, 0, 1f).build(),
        )
        shadowOf(context.getSystemService(MediaSessionManager::class.java)).addController(controller)
        return NowPlayingMonitor(context)
    }

    private fun NowPlayingMonitor.receives(title: String, art: Bitmap?) {
        shadowOf(controller).setMetadata(meta(title, art))
        refresh()
    }

    /** Some apps send the new title first, still with the old cover, then the new cover. */
    @Test
    fun `a cover that arrives after the new title replaces the old one`() {
        val monitor = monitor()
        monitor.receives("One", cover(Color.RED))
        monitor.receives("Two", cover(Color.RED))
        monitor.receives("Two", cover(Color.BLUE))

        assertEquals("Two", monitor.nowPlaying.value?.title)
        assertEquals(Color.BLUE, monitor.nowPlaying.value?.art?.getPixel(4, 4))
    }

    /** Android hands over a new copy of the cover on every update; a new one makes the picture flicker. */
    @Test
    fun `the same cover sent again keeps the picture already shown`() {
        val monitor = monitor()
        monitor.receives("One", cover(Color.RED))
        val shown = monitor.nowPlaying.value?.art
        monitor.receives("One", cover(Color.RED))

        assertNotNull(shown)
        assertSame(shown, monitor.nowPlaying.value?.art)
    }

    @Test
    fun `an update without a cover keeps this song's cover but not the last song's`() {
        val monitor = monitor()
        monitor.receives("One", cover(Color.RED))
        val shown = monitor.nowPlaying.value?.art
        monitor.receives("One", null)
        assertSame(shown, monitor.nowPlaying.value?.art)

        monitor.receives("Two", null)
        assertNull(monitor.nowPlaying.value?.art)
    }
}
