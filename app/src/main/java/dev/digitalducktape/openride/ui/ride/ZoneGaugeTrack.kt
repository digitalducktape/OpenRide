package dev.digitalducktape.openride.ui.ride

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.dp

/** The floating gauges use a dark pill with matching margins on every side of the spectrum. */
internal val ZoneGaugeTrackPadding = 3.dp

/**
 * Draw the regular pill first, then a taller one behind only the rising final segment. Both share
 * the same bottom, right edge and corner radius, so the outline stays smooth as the segment grows
 * and the main pill never moves.
 */
internal fun DrawScope.drawZoneGaugeTrack(
    color: Color,
    trackWidth: Float,
    baselineY: Float,
    segmentHeight: Float,
    lastSegmentHeight: Float,
    lastSegmentLeft: Float,
) {
    val padding = ZoneGaugeTrackPadding.toPx()
    val trackTop = baselineY - segmentHeight - padding
    val trackHeight = segmentHeight + 2 * padding
    val corner = CornerRadius(trackHeight / 2f)
    drawRoundRect(
        color = color,
        topLeft = Offset(0f, trackTop),
        size = Size(trackWidth, trackHeight),
        cornerRadius = corner,
    )
    if (lastSegmentHeight > segmentHeight) {
        val capLeft = (lastSegmentLeft - 2.dp.toPx()).coerceAtLeast(0f)
        val rise = lastSegmentHeight - segmentHeight
        drawRoundRect(
            color = color,
            topLeft = Offset(capLeft, trackTop - rise),
            size = Size(trackWidth - capLeft, trackHeight + rise),
            cornerRadius = corner,
        )
    }
}
