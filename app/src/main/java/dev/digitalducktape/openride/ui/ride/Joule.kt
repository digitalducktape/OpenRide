package dev.digitalducktape.openride.ui.ride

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
import androidx.compose.ui.util.lerp
import dev.digitalducktape.openride.ui.common.drawCrown
import kotlin.math.cos
import kotlin.math.sin
/**
 * What Joule is up to.
 *
 * @property turn 0 looks at the rider, 1 looks to the left.
 * @property wave how far a paw is up.
 * @property blink and [wink] close both eyes, or only one.
 * @property tip how far its crown is raised to the rider.
 */
data class JoulePose(val turn: Float = 0f, val wave: Float = 0f, val blink: Float = 0f, val wink: Float = 0f, val tip: Float = 0f)

/**
 * Joule, OpenRide's golden retriever, from the chest up, with the middle of his head at [center]. The head is a ball that turns: everything on it sits at some
 * angle around it, and moves, narrows or goes out of sight as he looks away. He is drawn in units, his head about 35 of them wide.
 *
 * @param crown whether he wears one, which he does for a record.
 * @param lively how much he pants and his ears blow about, down to 0 for sitting still.
 */
fun DrawScope.drawJoule(center: Offset, sec: Float, pose: JoulePose, crown: Boolean, lively: Float = 1f) {
    val turned = pose.turn * 1.08f
    val wind = lively * sin(sec * 15f)
    val pant = lively * sin(sec * 12f)
    fun across(angle: Float, depth: Float = 1f) = HEAD * depth * sin(angle - turned)

    translate(center.x, center.y + 0.6f * pant) {
        // The chest, down in the cockpit.
        part(FurLight) {
            moveTo(-12f, 8f)
            cubicTo(-16f, 14f, -18f, 20f, -14f, 21f)
            cubicTo(-18f, 25f, -15f, 29f, -11f, 31f)
            lineTo(13f, 31f)
            cubicTo(18f, 28f, 19f, 23f, 15f, 21f)
            cubicTo(19f, 18f, 17f, 12f, 13f, 8f)
            close()
        }
        fun ear(side: Int) {
            val at = Offset(across(side * 1.35f, 1.02f), -9.5f)
            // Down beside the face, except that the wind has got hold of the one behind.
            val lift = if (side > 0) lerp(-42f, -62f, pose.turn) + 9f * wind else 17f + 5f * wind
            translate(at.x, at.y) {
                rotate(lift, Offset.Zero) {
                    val flap = Path().apply {
                        moveTo(-3.5f, -3.5f)
                        cubicTo(-8f, 3f, -9f, 12f, -6.5f, 16f)
                        cubicTo(-7f, 19f, -4.5f, 20.5f, -2.5f, 19.5f)
                        cubicTo(-1f, 23f, 2.5f, 22.5f, 3f, 19.5f)
                        cubicTo(8f, 16f, 8.5f, 4f, 4.5f, -3.5f)
                        close()
                    }
                    part(EarGold, flap)
                    clipPath(flap) { drawOval(FurDark.copy(alpha = 0.55f), Offset(-9f, 11f), Size(18f, 16f)) }
                }
            }
        }
        val farEarBehind = pose.turn > 0.3f
        if (farEarBehind) ear(side = -1)
        val head = Path().apply {
            moveTo(0f, -HEAD)
            cubicTo(11f, -HEAD - 0.5f, 17.5f, -10f, 17.5f, -1f)
            cubicTo(17.5f, 4f, 20.5f, 8f, 18f, 12f)
            cubicTo(13f, 17f, 6f, 18f, 0f, 18f)
            cubicTo(-6f, 18f, -13f, 17f, -18f, 12f)
            cubicTo(-20.5f, 8f, -17.5f, 4f, -17.5f, -1f)
            cubicTo(-17.5f, -10f, -11f, -HEAD - 0.5f, 0f, -HEAD)
            close()
        }
        part(Fur, head)
        clipPath(head) {
            drawOval(FurShade, Offset(-20f + 5f * pose.turn, 9f), Size(42f, 16f))
            // The light blaze up between the eyes.
            drawOval(FurLight, Offset(across(0f, 0.95f) - 4.5f, -14f), Size(9f, 24f))
            drawOval(Color.White.copy(alpha = 0.25f), Offset(-9f, -16f), Size(12f, 4f))
        }

        val snout = across(0f, 1.12f)
        val narrow = cos(turned)
        // A wide open grin with the tongue out, blown back along the cheek when it looks ahead.
        blob(Ink) {
            moveTo(snout - 9f, 7f)
            cubicTo(snout - 8f, 21f, snout + 8f, 21f, snout + 9f, 7f)
            close()
        }
        blob(Color(0xFF8C2F39)) {
            moveTo(snout - 7.4f, 7f)
            cubicTo(snout - 6.6f, 18.6f, snout + 6.6f, 18.6f, snout + 7.4f, 7f)
            close()
        }
        val tip = Offset(snout + lerp(0f, 9f, pose.turn) + 0.8f * wind, 21.5f - 2f * pose.turn + 1.3f * pant)
        part(Tongue, outline = 1.1f) {
            moveTo(snout - 4f, 10f)
            cubicTo(snout - 5f, 16f, tip.x - 5f, tip.y + 3f, tip.x, tip.y + 2.4f)
            cubicTo(tip.x + 5.4f, tip.y + 2f, snout + 5f, 16f, snout + 4f, 10f)
            close()
        }
        drawLine(Color(0xFFD9566B), Offset(snout, 12f), Offset(lerp(snout, tip.x, 0.7f), tip.y - 2f), 0.9f, StrokeCap.Round)
        part(Cream, outline = 1.1f) {
            addOval(Rect(Offset(snout - 5.2f * narrow - 0.8f, 6f), 7.2f))
            addOval(Rect(Offset(snout + 5.2f * narrow + 0.8f, 6f), 7.2f))
        }
        blob(Cream) { addOval(Rect(snout - 7f, -4f, snout + 7f, 9f)) }
        listOf(-1, 1).forEach { side ->
            listOf(5f to 6f, 7.4f to 7.6f, 6f to 9.2f).forEach { (x, y) -> drawCircle(FurDark, 0.55f, Offset(snout + side * x * lerp(1f, 0.75f, pose.turn), y)) }
        }

        fun eye(side: Int) {
            val angle = side * 0.49f
            val wide = cos(angle - turned)
            if (wide < 0.25f) return
            val at = Offset(across(angle), -5.3f)
            val open = 1 - maxOf(pose.blink, if (side > 0) pose.wink else 0f)
            if (open < 0.3f) {
                // Shut in a smile.
                val lid = Path().apply {
                    moveTo(at.x - 3.6f * wide, at.y + 0.8f)
                    quadraticTo(at.x, at.y - 3.4f, at.x + 3.6f * wide, at.y + 0.8f)
                }
                drawPath(lid, Ink, style = Stroke(1.7f, cap = StrokeCap.Round))
            } else {
                drawOval(Ink, at - Offset(4.1f * wide, 5.2f * open), Size(8.2f * wide, 10.4f * open))
                drawOval(Color(0xFF6B3D18), at - Offset(2.9f * wide, 0.8f * open), Size(5.8f * wide, 5.2f * open))
                drawCircle(Color.White, 1.8f * open, at + Offset(-1.1f * wide, -2.1f * open))
                drawCircle(Color.White, 0.7f * open, at + Offset(1.3f * wide, 1.7f * open))
            }
            val brow = Path().apply {
                moveTo(at.x - 3f * wide, at.y - 7.4f - 0.8f * pose.wave)
                quadraticTo(at.x + side, at.y - 9.8f - 1.6f * pose.wave, at.x + 3.2f * wide, at.y - 7.4f - 0.4f * pose.wave)
            }
            drawPath(brow, FurDark, style = Stroke(1.7f, cap = StrokeCap.Round))
        }
        eye(-1)
        eye(1)

        val nose = across(0f, 1.62f)
        part(Ink, outline = 0.6f) {
            moveTo(nose - 4.4f, -3f)
            cubicTo(nose - 4f, -5.4f, nose + 4f, -5.4f, nose + 4.4f, -3f)
            cubicTo(nose + 4.4f, 0f, nose + 1.4f, 2.4f, nose, 2.4f)
            cubicTo(nose - 1.4f, 2.4f, nose - 4.4f, 0f, nose - 4.4f, -3f)
            close()
        }
        drawOval(Color.White.copy(alpha = 0.8f), Offset(nose - 2.6f, -4f), Size(3.2f, 1.5f))

        if (!farEarBehind) ear(side = -1)
        ear(side = 1)
        if (crown) translate(-10f - 2f * pose.turn, -30.5f - 5f * pose.tip) { rotate(5f + 3f * wind - 24f * pose.tip, Offset(10f, 14f)) { drawCrown(20f, flop = 0.05f * wind) } }
    }
}

/** One of his paws, on an arm from [shoulder]. An [open] one shows its pads, as he waves. */
fun DrawScope.drawPaw(shoulder: Offset, paw: Offset, open: Boolean) {
    drawLine(Ink, shoulder, paw, 11f, StrokeCap.Round)
    drawLine(Fur, shoulder, paw, 7.6f, StrokeCap.Round)
    part(FurLight, outline = 1.7f) { addOval(Rect(paw, 5.8f)) }
    if (open) {
        drawOval(PadPink, paw + Offset(-2.4f, 0f), Size(4.8f, 3.6f))
        listOf(-3.2f to -1.4f, 0f to -3f, 3.2f to -1.4f).forEach { (x, y) -> drawCircle(PadPink, 1.15f, paw + Offset(x, y)) }
    } else {
        listOf(-1.7f, 1.7f).forEach { drawLine(FurDark, paw + Offset(it, 1.6f), paw + Offset(it, 4.4f), 1f, StrokeCap.Round) }
    }
}

private const val HEAD = 17f
internal val Ink = Color(0xFF0B0D10)
internal val LimeDark = Color(0xFF93BF22)
private val Fur = Color(0xFFEDAE4B)
private val FurLight = Color(0xFFF8CF85)
private val FurShade = Color(0xFFDB9636)
private val FurDark = Color(0xFFC47A26)
private val EarGold = Color(0xFFDD9A38)
private val Cream = Color(0xFFFFEBC8)
private val Tongue = Color(0xFFFF8093)
private val PadPink = Color(0xFFD98C7A)

internal fun DrawScope.blob(color: Color, shape: Path.() -> Unit) = drawPath(Path().apply(shape), color)

internal fun DrawScope.part(color: Color, outline: Float = 1.9f, shape: Path.() -> Unit) = part(color, Path().apply(shape), outline)

/** One piece with a dark line around it. */
internal fun DrawScope.part(color: Color, shape: Path, outline: Float = 1.9f) {
    drawPath(shape, Ink, style = Stroke(2 * outline, join = StrokeJoin.Round))
    drawPath(shape, color)
}
