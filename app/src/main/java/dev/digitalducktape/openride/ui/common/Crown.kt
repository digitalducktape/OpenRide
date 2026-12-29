package dev.digitalducktape.openride.ui.common

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale

val CrownGold = Color(0xFFFFD166)
private val CrownX = floatArrayOf(4f, 2f, 12f, 20f, 28f, 38f, 36f)
private val CrownY = floatArrayOf(27f, 8f, 16f, 3f, 16f, 8f, 27f)
private val CrownStroke = Stroke(5f, join = StrokeJoin.Round)
private val CrownBase: Path by lazy(LazyThreadSafetyMode.NONE) {
    Path().apply { fillCrownPath(0f) }
}

private fun Path.fillCrownPath(flop: Float) {
    val baseY = CrownY[0]
    for (i in CrownX.indices) {
        val x = CrownX[i] + flop * (baseY - CrownY[i])
        val y = CrownY[i]
        if (i == 0) moveTo(x, y) else lineTo(x, y)
    }
    close()
}

/** How far down the crown its base is: what it stands on. */
const val CROWN_BASE = 0.9f

/**
 * The best: whoever leads a class race, and a ride that is a PR. Drawn 4:3 at whatever size [modifier] sets.
 *
 * @param flop how far its points lean over while the base stays put, for a crown that isn't stiff; 0 is upright.
 */
@Composable
fun Crown(modifier: Modifier = Modifier, flop: () -> Float = { 0f }) {
    val scratch = remember { Path() }
    Canvas(modifier) { drawCrown(size.width, flop(), scratch) }
}

/** A [Crown] of [width], for a drawing it is only a part of. */
fun DrawScope.drawCrown(width: Float, flop: Float = 0f, scratch: Path? = null) {
    val unit = width / 40f
    val crown = if (flop == 0f) {
        CrownBase
    } else {
        (scratch ?: Path()).apply {
            rewind()
            fillCrownPath(flop)
        }
    }
    scale(unit, unit, Offset.Zero) {
        drawPath(crown, Color.Black, style = CrownStroke)
        drawPath(crown, CrownGold)
    }
}
