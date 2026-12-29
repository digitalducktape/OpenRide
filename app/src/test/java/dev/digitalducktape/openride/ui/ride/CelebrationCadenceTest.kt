package dev.digitalducktape.openride.ui.ride

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.viewinterop.AndroidView
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.digitalducktape.openride.core.ride.NewRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w800dp-h480dp-land-hdpi")
class CelebrationCadenceTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun hasDirtyView(view: View): Boolean {
        if (view.isDirty) return true
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                if (hasDirtyView(view.getChildAt(i))) return true
            }
        }
        return false
    }

    @Test
    fun `Fireworks only invalidates during POP_SEC to FIREWORKS_END_SEC while HappyCrown runs at 30 fps`() {
        compose.mainClock.autoAdvance = false
        val record = NewRecord(kj = 300.0, overClass = 10.0, overLength = 15.0)
        lateinit var fireworksHost: ComposeView
        lateinit var crownHost: ComposeView

        compose.setContent {
            val show = rememberCelebration(play = true, record = record)
            Box(Modifier.fillMaxSize()) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        ComposeView(ctx).also { view ->
                            fireworksHost = view
                            view.setContent {
                                Fireworks(record, show, centerY = 0.3f, modifier = Modifier.fillMaxSize())
                            }
                        }
                    },
                )
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        ComposeView(ctx).also { view ->
                            crownHost = view
                            view.setContent { HappyCrown(show) }
                        }
                    },
                )
            }
        }
        val root = compose.activity.window.decorView
        val bmp = Bitmap.createBitmap(root.width.coerceAtLeast(1), root.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        compose.mainClock.advanceTimeByFrame()
        compose.runOnIdle { root.draw(canvas) }

        fun pump(frames: Int): Pair<Int, Int> {
            var fwDirty = 0
            var crownDirty = 0
            repeat(frames) {
                compose.mainClock.advanceTimeByFrame()
                compose.runOnIdle {
                    if (hasDirtyView(fireworksHost)) {
                        fwDirty++
                        fireworksHost.draw(canvas)
                    }
                    if (hasDirtyView(crownHost)) {
                        crownDirty++
                        crownHost.draw(canvas)
                    }
                }
            }
            return fwDirty to crownDirty
        }

        // 0 .. 1.4 s (before POP_SEC = 1.55 s): Crown is flying/shaking at ~30 fps, Fireworks is 100% idle (0).
        val (fwBeforePop, crownBeforePop) = pump(88)
        assertEquals("Fireworks must not invalidate before POP_SEC", 0, fwBeforePop)
        assertTrue("expected ~30 fps (~35..50 dirty frames) for HappyCrown in 1.4s, got $crownBeforePop", crownBeforePop in 35..50)

        // 1.4 s .. 3.5 s (covers full 1.55 s .. 3.30 s Fireworks window): Fireworks draws ~52..58 times at 30 fps.
        val (fwActive, crownMid) = pump(132)
        assertTrue("expected ~30 fps (~45..62 dirty frames) for Fireworks burst window, got $fwActive", fwActive in 45..62)
        assertTrue("expected ~30 fps (~55..75 dirty frames) for HappyCrown over 2.1s, got $crownMid", crownMid in 55..75)

        // 3.5 s .. 5.5 s (after FIREWORKS_END_SEC = 3.30 s, while Crown is still hopping): Fireworks must be 0.
        val (fwAfterBursts, crownHopping) = pump(125)
        assertEquals("Fireworks must stop invalidating after FIREWORKS_END_SEC", 0, fwAfterBursts)
        assertTrue("expected ~30 fps (~50..70 dirty frames) for HappyCrown hopping, got $crownHopping", crownHopping in 50..70)

        // Advance past SHOW_SEC (~6.15 s) to ~7.0 s, then verify both are 0 while settled.
        pump(95)
        val (fwIdle, crownIdle) = pump(100)
        assertEquals("Fireworks must stay idle after show", 0, fwIdle)
        assertEquals("HappyCrown must stay idle after SHOW_SEC", 0, crownIdle)
    }
}
