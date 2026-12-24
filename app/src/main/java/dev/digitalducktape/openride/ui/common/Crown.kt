package dev.digitalducktape.openride.ui.common

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke

val CrownGold = Color(0xFFFFD166)
private val CrownPoints = listOf(4f to 27f, 2f to 8f, 12f to 16f, 20f to 3f, 28f to 16f, 38f to 8f, 36f to 27f)

/** How far down the crown its base is: what it stands on. */
const val CROWN_BASE = 0.9f

/**
 * The best: whoever leads a class race, and a ride that is a PR. Drawn 4:3 at whatever size [modifier] sets.
 *
 * @param flop how far its points lean over while the base stays put, for a crown that isn't stiff; 0 is upright.
 */
@Composable
fun Crown(modifier: Modifier = Modifier, flop: () -> Float = { 0f }) = Canvas(modifier) { drawCrown(size.width, flop()) }

/** A [Crown] of [width], for a drawing it is only a part of. */
fun DrawScope.drawCrown(width: Float, flop: Float = 0f) {
    val unit = width / 40f
    val crown = Path().apply {
        CrownPoints.forEachIndexed { i, (x, y) ->
            val leant = x + flop * (CrownPoints.first().second - y)
            if (i == 0) moveTo(leant * unit, y * unit) else lineTo(leant * unit, y * unit)
        }
        close()
    }
    drawPath(crown, Color.Black, style = Stroke(5f * unit, join = StrokeJoin.Round))
    drawPath(crown, CrownGold)
}
