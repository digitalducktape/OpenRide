package looktest

// THROWAWAY 1.8 look test. Each glass pane is worked out once, off the main thread, then drawn as a picture.
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.util.Log
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.*
import kotlin.math.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

const val PAD = 40

class Backdrop(val bmp: Bitmap) {
    private class Lo(val px: FloatArray, val w: Int, val h: Int, val k: Float)
    private val t0 = System.nanoTime()
    private fun blur(div: Int, r: Int, pass: Int): Lo {
        var s = bmp; var d = 1; while (d < div) { s = Bitmap.createScaledBitmap(s, s.width / 2, s.height / 2, true); d *= 2 }
        val w = s.width; val h = s.height; val p = IntArray(w * h); s.getPixels(p, 0, w, 0, 0, w, h)
        var a = FloatArray(w * h * 3); for (i in p.indices) { val c = p[i]; a[i * 3] = ((c shr 16) and 255) / 255f; a[i * 3 + 1] = ((c shr 8) and 255) / 255f; a[i * 3 + 2] = (c and 255) / 255f }
        val inv = 1f / (2 * r + 1)
        repeat(pass) { for (dir in 0..1) { val b = FloatArray(a.size); val n = if (dir == 0) w else h; val m = if (dir == 0) h else w; val st = if (dir == 0) 3 else w * 3; val row = if (dir == 0) w * 3 else 3
            for (j in 0 until m) for (c in 0..2) { val o = j * row + c; var sum = a[o] * r; for (i in 0..r) sum += a[o + min(i, n - 1) * st]
                for (i in 0 until n) { b[o + i * st] = sum * inv; sum += a[o + min(i + r + 1, n - 1) * st] - a[o + max(i - r, 0) * st] } }
            a = b } }
        return Lo(a, w, h, d.toFloat())
    }
    private val soft = blur(8, 3, 3); private val lens = blur(4, 1, 2)
    init { Log.w("LookTest", "blurred photo ready in ${(System.nanoTime() - t0) / 1_000_000} ms") }
    private fun at(l: Lo, x: Float, y: Float, out: FloatArray) { val fx = (x / l.k - .5f).coerceIn(0f, l.w - 1.001f); val fy = (y / l.k - .5f).coerceIn(0f, l.h - 1.001f); val x0 = fx.toInt(); val y0 = fy.toInt(); val u = fx - x0; val v = fy - y0
        val i = (y0 * l.w + x0) * 3; val dn = if (y0 + 1 < l.h) l.w * 3 else 0; val rt = if (x0 + 1 < l.w) 3 else 0; val a = (1 - u) * (1 - v); val b = u * (1 - v); val c = (1 - u) * v; val d = u * v; val p = l.px
        for (k in 0..2) out[k] = p[i + k] * a + p[i + rt + k] * b + p[i + dn + k] * c + p[i + dn + rt + k] * d }

    fun pane(ox: Int, oy: Int, w: Int, h: Int, rad: FloatArray, tint: Int, amount: Float, target: Float): Bitmap {
        val so = FloatArray(3); val le = FloatArray(3)
        var m = 0f; var n = 0; for (y in 0 until h step 12) for (x in 0 until w step 12) { at(soft, ox + x + .5f, oy + y + .5f, so); m += .3f * so[0] + .59f * so[1] + .11f * so[2]; n++ }
        m /= n; val gain = if (m > target) target / m else min(1.25f, target / max(m, .02f)); val out = IntArray(w * h); val bev = min(34f, min(w, h) * .3f); val tc = FloatArray(3) { ((tint shr (16 - 8 * it)) and 255) / 255f }
        for (y in 0 until h) { val py = y + .5f - h / 2f; val sheen = .050f * (1 - y / h.toFloat()).pow(1.5f)
            for (x in 0 until w) {
                val px = x + .5f - w / 2f; val r = rad[if (py < 0) (if (px < 0) 0 else 1) else (if (px < 0) 3 else 2)]
                val qx = abs(px) - w / 2f + r; val qy = abs(py) - h / 2f + r; val d = r - (if (qx > 0 && qy > 0) sqrt(qx * qx + qy * qy) else max(max(qx, qy), 0f)) - min(max(qx, qy), 0f)
                if (d < -.5f) continue
                var sx = ox + x + .5f; var sy = oy + y + .5f; var k = 0f; var rim = 0f
                if (d < 50f) { val nx: Float; val ny: Float
                    if (qx > 0 && qy > 0) { val l = sqrt(qx * qx + qy * qy); nx = qx / l * sign(px); ny = qy / l * sign(py) } else if (qx > qy) { nx = sign(px); ny = 0f } else { nx = 0f; ny = sign(py) }
                    val t = (1 - d / bev).coerceIn(0f, 1f); val bend = t * t * t * 58f; sx -= nx * bend; sy -= ny * bend; k = t * t * .85f
                    val s = nx * -.5f + ny * -.866f; rim = exp(-d / 11f) * .07f * abs(s); if (d < 7f) { val e = d - .8f; val p = max(s, 0f); val q = max(-s, 0f); rim += exp(-e * e / 2.2f) * (.10f + .62f * p.pow(1.4f) + .30f * q * q) } }
                at(soft, sx, sy, so); if (k > 0f) { at(lens, sx, sy, le); for (c in 0..2) so[c] = so[c] * (1 - k) + le[c] * k }
                val lum = .3f * so[0] + .59f * so[1] + .11f * so[2]; var v = 0
                for (c in 0..2) { var q = (lum + (so[c] - lum) * 1.45f) * gain; q = q * (1 - amount) + tc[c] * amount; if (q > .29f) q = .29f + (q - .29f) * .28f; q += .028f + sheen + rim; v = (v shl 8) or (q.coerceIn(0f, 1f) * 255).toInt() }
                val a = (d + .5f).coerceIn(0f, 1f); out[y * w + x] = v or ((a * 255).toInt() shl 24)
            } }
        val body = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); body.setPixels(out, 0, w, 0, 0, w, h)
        val full = Bitmap.createBitmap(w + 2 * PAD, h + 2 * PAD, Bitmap.Config.ARGB_8888); val c = Canvas(full); val path = android.graphics.Path(); val p = PAD.toFloat()
        path.addRoundRect(p + 2, p + 10, p + w - 2, p + h + 8, FloatArray(8) { rad[it / 2] }, android.graphics.Path.Direction.CW)
        c.drawPath(path, Paint(1).apply { color = 0x66000000; maskFilter = BlurMaskFilter(22f, BlurMaskFilter.Blur.NORMAL) }); path.reset(); path.addRoundRect(p, p, p + w, p + h, FloatArray(8) { rad[it / 2] }, android.graphics.Path.Direction.CW)
        c.drawPath(path, Paint(1).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR) }); c.drawBitmap(body, p, p, null); body.recycle(); full.prepareToDraw(); return full
    }
}

/** [over] is a colour laid on top of the finished glass, so a zone change never means working the glass out again. */
fun Modifier.pane(b: Backdrop, tl: Dp, tr: Dp = tl, tint: Color, amount: Float = .30f, target: Float = .235f, over: (() -> Color)? = null) = composed {
    val den = LocalDensity.current; var box by remember { mutableStateOf<IntRect?>(null) }; var img by remember(b) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(box, b) { val r = box ?: return@LaunchedEffect; val lim = min(r.width, r.height) / 2f; val f = with(den) { floatArrayOf(tl.toPx().coerceAtMost(lim), tr.toPx().coerceAtMost(lim), tr.toPx().coerceAtMost(lim), tl.toPx().coerceAtMost(lim)) }
        img = withContext(Dispatchers.Default) { val t = System.nanoTime(); b.pane(r.left, r.top, r.width, r.height, f, tint.toArgb(), amount, target).asImageBitmap().also { Log.w("LookTest", "pane ${r.width}x${r.height} in ${(System.nanoTime() - t) / 1_000_000} ms") } } }
    onGloballyPositioned { val p = it.positionInRoot(); val n = IntRect(IntOffset(p.x.roundToInt(), p.y.roundToInt()), it.size); if (n != box) box = n }.drawBehind {
        val lim = min(size.width, size.height) / 2; val a = CornerRadius(tl.toPx().coerceAtMost(lim)); val e = CornerRadius(tr.toPx().coerceAtMost(lim))
        fun fill(c: Color) { if (a == e) drawRoundRect(c, cornerRadius = a) else drawPath(Path().apply { addRoundRect(RoundRect(0f, 0f, size.width, size.height, a, e, e, a)) }, c) }
        val i = img; if (i == null) fill(tint.copy(alpha = .72f)) else drawImage(i, Offset(-PAD.toFloat(), -PAD.toFloat())); over?.let { fill(it()) }
    }
}
