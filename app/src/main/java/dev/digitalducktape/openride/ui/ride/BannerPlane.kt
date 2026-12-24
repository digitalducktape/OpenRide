package dev.digitalducktape.openride.ui.ride

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import dev.digitalducktape.openride.ui.common.CrownGold
import dev.digitalducktape.openride.ui.common.drawCrown
import dev.digitalducktape.openride.ui.designsystem.OrColors
import dev.digitalducktape.openride.ui.designsystem.OrType
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/** The room it all takes, from the pilot's crown to the wheels. */
val PlaneSky = 184.dp

private val PlaneLength = 156.dp
private val Rope = 30.dp
private val BannerHeight = 48.dp
private val BannerMargin = 20.dp
private val TailCut = 18.dp
private val Outline = 3.dp

/**
 * For the rider's best of all rides this long, on top of the [Fireworks]: a plane crosses from right to
 * left with [message] on a banner behind it, and Joule at the controls, who is just as
 * happy about it. Drawn only, like them, and gone when it's across.
 */
@Composable
fun BannerPlane(message: String, show: Celebration, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    val letters = remember(message) {
        message.map { measurer.measure(it.toString(), OrType.Title.copy(fontSize = 26.sp, fontWeight = FontWeight.Black, color = Ink)) }
    }
    Canvas(modifier.fillMaxWidth().height(PlaneSky).clipToBounds()) {
        val now = show.sec() - PLANE_SEC
        if (now !in 0f..CROSSING_SEC) return@Canvas
        val cloth = letters.sumOf { it.size.width }.toFloat() + 2 * BannerMargin.toPx() + TailCut.toPx()
        val nose = size.width - now / CROSSING_SEC * (size.width + PlaneLength.toPx() + Rope.toPx() + cloth)
        // Everything rides the same wave, the plane first.
        fun sway(x: Float) = size.height * 0.675f + 5.dp.toPx() * sin((x - nose) / 95.dp.toPx() - now * 4f)
        val banner = nose + PlaneLength.toPx() + Rope.toPx()
        val tail = Offset(banner - Rope.toPx() - 2.dp.toPx(), sway(nose))
        drawLine(OrColors.OnSurfaceMuted, tail, Offset(banner, sway(banner) - BannerHeight.toPx() / 2), 1.5.dp.toPx())
        drawLine(OrColors.OnSurfaceMuted, tail, Offset(banner, sway(banner) + BannerHeight.toPx() / 2), 1.5.dp.toPx())
        drawBanner(letters, banner, cloth, ::sway)
        val unit = PlaneLength.toPx() / 100f
        withTransform({
            translate(nose, sway(nose))
            rotate(2.5f * cos(now * 4f), Offset(50f * unit, 0f))
            scale(unit, unit, Offset.Zero)
        }) { drawPlane(now, pilotPose(now)) }
    }
}

private fun DrawScope.drawBanner(letters: List<TextLayoutResult>, left: Float, length: Float, sway: (Float) -> Float) {
    val half = BannerHeight.toPx() / 2
    val steps = 32
    val cloth = Path().apply {
        for (i in 0..steps) (left + length * i / steps).let { x -> if (i == 0) moveTo(x, sway(x) - half) else lineTo(x, sway(x) - half) }
        (left + length - TailCut.toPx()).let { x -> lineTo(x, sway(x)) }
        for (i in steps downTo 0) (left + length * i / steps).let { x -> lineTo(x, sway(x) + half) }
        close()
    }
    drawPath(cloth, Ink, style = Stroke(2 * Outline.toPx(), join = StrokeJoin.Round))
    drawPath(cloth, CrownGold)
    var x = left + BannerMargin.toPx()
    letters.forEach { letter ->
        val middle = Offset(x + letter.size.width / 2f, sway(x + letter.size.width / 2f))
        val slope = atan2(sway(middle.x + 1f) - sway(middle.x - 1f), 2f) * 57.3f
        rotate(slope, middle) { drawText(letter, topLeft = middle - Offset(letter.size.width / 2f, letter.size.height / 2f)) }
        x += letter.size.width
    }
}

/** Eyes on the sky, then a big hello as the plane passes the middle, and one more look and a wink before it leaves. */
fun pilotPose(sec: Float): JoulePose {
    fun during(from: Float, to: Float, ease: Float = 0.35f): Float =
        minOf((sec - from) / ease, (to - sec) / ease).coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }
    return JoulePose(
        turn = 1 - maxOf(during(1.3f, 3.7f), during(4.4f, 5.7f)),
        wave = during(1.7f, 3.5f),
        blink = maxOf(during(0.7f, 0.86f, 0.08f), during(2.2f, 2.36f, 0.08f), during(4f, 4.16f, 0.08f)),
        wink = during(4.85f, 5.3f, 0.1f),
        tip = during(2.6f, 3.2f, 0.25f),
    )
}

// Everything below is drawn in units: the plane is 100 long, its nose at 0 and the middle of its body at y = 0.

/** A chubby little propeller plane heading left. */
private fun DrawScope.drawPlane(sec: Float, pilot: JoulePose) {
    part(SkyDark) {
        moveTo(20f, -13f)
        cubicTo(16f, -19f, 15f, -25f, 19f, -26f)
        cubicTo(26f, -27f, 33f, -20f, 37f, -13f)
        close()
    }
    part(OrColors.DefaultAccent) {
        moveTo(79f, -9f)
        cubicTo(85f, -16f, 86f, -31f, 94f, -33f)
        cubicTo(101f, -34f, 102f, -26f, 100f, -6f)
        close()
    }
    drawOval(Ink, Offset(35f, -20f), Size(40f, 10f))
    drawJoule(Offset(56f, -38.5f), sec, pilot, crown = true)

    val body = Path().apply {
        moveTo(11f, -11f)
        cubicTo(22f, -17f, 44f, -16f, 62f, -14f)
        cubicTo(78f, -13f, 90f, -10f, 99f, -7f)
        cubicTo(103f, -5f, 103f, -1f, 99f, 1f)
        cubicTo(84f, 9f, 66f, 17f, 40f, 18f)
        cubicTo(25f, 18f, 15f, 16f, 11f, 13f)
        cubicTo(7f, 7f, 7f, -5f, 11f, -11f)
        close()
    }
    part(Sky, body)
    clipPath(body) {
        blob(SkyDark) {
            moveTo(0f, 9f)
            cubicTo(30f, 14f, 70f, 8f, 104f, -4f)
            lineTo(104f, 22f)
            lineTo(0f, 22f)
            close()
        }
        blob(Color.White) {
            moveTo(0f, -4f)
            cubicTo(35f, 0f, 70f, -2f, 104f, -8f)
            lineTo(104f, -4.5f)
            cubicTo(70f, 3f, 35f, 5f, 0f, 1.5f)
            close()
        }
        drawOval(Color.White.copy(alpha = 0.45f), Offset(24f, -14.5f), Size(16f, 2.6f))
        // The engine's cowl, rounding off the nose.
        drawOval(Ink, Offset(-12f, -20f), Size(33.6f, 42f))
        drawOval(OrColors.DefaultAccent, Offset(-12f, -20f), Size(32f, 42f))
        drawOval(LimeDark, Offset(-14f, 8f), Size(33f, 20f))
        drawOval(Color.White.copy(alpha = 0.5f), Offset(11.5f, -9f), Size(3.4f, 6f))
    }
    // A windshield to keep the wind off its nose, more or less.
    part(Color(0xFFBFE6FF)) {
        moveTo(23f, -13.5f)
        cubicTo(23f, -19f, 25f, -23f, 28f, -24f)
        cubicTo(29.5f, -21f, 30.5f, -18f, 31f, -14f)
        close()
    }
    drawArm(sec, pilot)

    drawLine(Ink, Offset(27f, 16f), Offset(25f, 25f), 3.4f, StrokeCap.Round)
    drawCircle(Ink, 6.6f, Offset(24.5f, 27f))
    drawCircle(Color(0xFF8E97A3), 2.6f, Offset(24.5f, 27f))
    part(OrColors.DefaultAccent) {
        moveTo(16f, 26f)
        cubicTo(17f, 17f, 31f, 16f, 34f, 26f)
        cubicTo(28f, 23.5f, 22f, 23.5f, 16f, 26f)
        close()
    }
    val wing = Path().apply {
        moveTo(39f, 4f)
        cubicTo(36f, 12f, 33f, 21f, 34f, 27f)
        cubicTo(35f, 33f, 49f, 33f, 54f, 28f)
        cubicTo(60f, 21f, 65f, 12f, 69f, 3f)
        cubicTo(60f, 0f, 47f, 0f, 39f, 4f)
        close()
    }
    part(SkyLight, wing)
    clipPath(wing) {
        blob(OrColors.DefaultAccent) {
            moveTo(28f, 23f)
            cubicTo(38f, 27f, 50f, 26f, 66f, 20f)
            lineTo(66f, 36f)
            lineTo(28f, 36f)
            close()
        }
        drawLine(Color.White.copy(alpha = 0.7f), Offset(42f, 6f), Offset(38f, 18f), 1.8f, StrokeCap.Round)
    }
    part(SkyLight) {
        moveTo(80f, -4f)
        cubicTo(88f, -6f, 100f, -3f, 107f, 1f)
        cubicTo(109f, 4f, 101f, 6f, 95f, 5f)
        cubicTo(89f, 4f, 83f, 1f, 80f, -4f)
        close()
    }

    // The propeller, edge on: its blades seem to grow and shrink as they turn.
    val hub = Offset(6f, 1f)
    drawOval(Color.White.copy(alpha = 0.16f), hub - Offset(3.4f, 25f), Size(6.8f, 50f))
    val blade = Offset(0f, 7f + 17f * abs(cos(sec * 31f)))
    drawLine(Ink, hub - blade, hub + blade, 6.4f, StrokeCap.Round)
    drawLine(Color.White, hub - blade, hub + blade, 3.2f, StrokeCap.Round)
    part(CrownGold) {
        moveTo(9.5f, -5f)
        cubicTo(3f, -5f, 0f, -1f, 0f, 1f)
        cubicTo(0f, 3f, 3f, 7f, 9.5f, 7f)
        close()
    }
}

/** A paw on the edge of the cockpit, or up and waving. */
private fun DrawScope.drawArm(sec: Float, pilot: JoulePose) {
    val swing = 5f * sin(sec * 13f) * pilot.wave
    drawPaw(
        shoulder = Offset(42f, -13f),
        paw = Offset(lerp(38f, 26f, pilot.wave) + swing, lerp(-14f, -36f, pilot.wave) + 0.12f * swing * swing),
        open = pilot.wave > 0.5f,
    )
}

private val Sky = Color(0xFF3FA7F0)
private val SkyLight = Color(0xFF7CC8FA)
private val SkyDark = Color(0xFF2478BD)
