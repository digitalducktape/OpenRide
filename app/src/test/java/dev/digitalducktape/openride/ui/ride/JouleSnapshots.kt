package dev.digitalducktape.openride.ui.ride

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.digitalducktape.openride.core.ride.Bowl
import dev.digitalducktape.openride.core.ride.Cheer
import dev.digitalducktape.openride.ui.designsystem.OrColors
import java.io.File
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Writes what Joule does frame by frame when -Popenride.snapshots=<dir> is passed; the second scene is the one beside a class. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w800dp-h240dp-land-hdpi")
class JouleSnapshots {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun snapshots() {
        val dir = System.getProperty("openride.snapshots")
        assumeTrue(dir != null)
        var sec by mutableFloatStateOf(0f)
        val bowl = Bowl(0.5f, 146)
        var act by mutableStateOf(Act(Act.Kind.ARRIVE, bowl, bowl, Cheer("Hi, I'm Joule!", "Every kJ is a snack for me.")))
        compose.setContent {
            Box(Modifier.fillMaxSize().background(OrColors.Background)) {
                Row(Modifier.align(Alignment.BottomEnd), verticalAlignment = Alignment.Bottom) {
                    JouleScene(act, { sec })
                    JouleScene(act, { sec }, Modifier.width(128.dp), narrow = true)
                }
            }
        }
        val step = 0.35f
        val near = Bowl(0.97f, 290)
        listOf(
            act,
            Act(Act.Kind.SNACK, bowl, bowl.copy(kj = 147), snack = 1),
            Act(Act.Kind.SNACK, bowl, bowl.copy(full = 0.53f, kj = 152), snack = 5),
            Act(Act.Kind.CHEER, bowl, bowl, Cheer("Halfway!", "I'll guard the snacks.")),
            Act(Act.Kind.CHEER, near, near, Cheer("10 kJ to go!", "Go get your Just Ride best!", Cheer.Mood.EAGER)),
            Act(Act.Kind.CHEER, near, Bowl(1.2f, 299), Cheer("Just Ride record!", "We need a bigger bowl!", Cheer.Mood.WILD)),
            Act(Act.Kind.SNACK, Bowl(1.2f, 299), Bowl(0.96f, 300, bigger = true), snack = 1),
        ).forEachIndexed { n, it ->
            act = it
            repeat((it.length / step).toInt()) { i ->
                sec = i * step
                compose.waitForIdle()
                val root = compose.activity.window.decorView
                val bmp = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
                root.draw(Canvas(bmp))
                File(dir, "visit-$n-%03d.png".format(i)).apply { parentFile?.mkdirs() }.outputStream().use { out -> bmp.compress(Bitmap.CompressFormat.PNG, 100, out) }
            }
        }
    }
}
