package dev.digitalducktape.openride.overlay

import android.content.Context
import android.view.MotionEvent
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** The floating card's touches: one finger drags it, two resize it. */
@RunWith(AndroidJUnit4::class)
class DragFrameTest {
    private val calls = mutableListOf<String>()
    private val frame = RideOverlayService.DragFrame(
        ApplicationProvider.getApplicationContext<Context>(),
        onDragStart = { calls += "start" },
        onDrag = { dx, dy -> calls += "drag $dx,$dy" },
        onDragEnd = { calls += "end" },
        onPinch = {},
        onPinchEnd = { calls += "pinch end" },
    ).apply { layout(0, 0, 742, 176) }

    private fun touch(action: Int, vararg fingers: Pair<Float, Float>) {
        val ids = fingers.indices.map { i -> MotionEvent.PointerProperties().apply { id = i } }.toTypedArray()
        val at = fingers.map { (px, py) -> MotionEvent.PointerCoords().apply { x = px; y = py; pressure = 1f; size = 1f } }.toTypedArray()
        val event = MotionEvent.obtain(0, 0, action, fingers.size, ids, at, 0, 0, 1f, 1f, 0, 0, 0, 0)
        frame.dispatchTouchEvent(event)
        event.recycle()
    }

    private val secondDown = MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
    private val secondUp = MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)

    @Test
    fun `a drag ends once, when the finger lifts`() {
        touch(MotionEvent.ACTION_DOWN, 100f to 100f)
        touch(MotionEvent.ACTION_MOVE, 300f to 150f)
        touch(MotionEvent.ACTION_UP, 300f to 150f)
        assertEquals(listOf("start", "drag 200,50", "end"), calls)
    }

    @Test
    fun `a second finger ends the drag, so its spot is saved, and the card stops moving`() {
        touch(MotionEvent.ACTION_DOWN, 100f to 100f)
        touch(MotionEvent.ACTION_MOVE, 300f to 150f)
        touch(secondDown, 300f to 150f, 500f to 150f)
        touch(MotionEvent.ACTION_MOVE, 250f to 150f, 600f to 150f)
        touch(secondUp, 250f to 150f, 600f to 150f)
        touch(MotionEvent.ACTION_MOVE, 400f to 170f)
        touch(MotionEvent.ACTION_UP, 400f to 170f)
        assertEquals(listOf("start", "drag 200,50", "end", "pinch end"), calls)
    }

    @Test
    fun `a pinch on its own doesn't save a spot`() {
        touch(MotionEvent.ACTION_DOWN, 100f to 100f)
        touch(secondDown, 100f to 100f, 300f to 100f)
        touch(MotionEvent.ACTION_MOVE, 60f to 100f, 340f to 100f)
        touch(secondUp, 60f to 100f, 340f to 100f)
        touch(MotionEvent.ACTION_UP, 60f to 100f)
        assertEquals(listOf("pinch end"), calls)
    }
}
