package dev.digitalducktape.openride.ui.ride

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.digitalducktape.openride.core.ride.HeartRateZone
import dev.digitalducktape.openride.ui.designsystem.OrColors
import dev.digitalducktape.openride.ui.designsystem.OrShapes
import dev.digitalducktape.openride.ui.designsystem.OrType
import dev.digitalducktape.openride.ui.designsystem.hrZoneColor

/**
 * Compact 5-segment heart-rate zone micro-gauge: illuminates segments `1..zone.number` in the
 * current zone's colour and leaves the remaining segments in [inactiveColor].
 *
 * Filled length conveys effort independently of colour so intensity reads from a metre away even
 * without reading the BPM digits. Drawn as five flat rounded rects in one [Canvas] with zero
 * idle animation loop (docs/MAIN_UI_REFRESH.md §0 rule 4).
 */
@Composable
fun HrZoneGauge(
    zone: HeartRateZone?,
    modifier: Modifier = Modifier,
    segmentHeight: Dp = 5.dp,
    gap: Dp = 3.dp,
    inactiveColor: Color = OrColors.Outline,
) {
    val activeCount = zone?.number ?: 0
    val activeColor = hrZoneColor(zone)
    val description = zone?.let { "Heart rate zone ${it.number}, ${it.label}" } ?: "Heart rate below zone 1"

    Canvas(
        modifier = modifier
            .height(segmentHeight)
            .semantics { contentDescription = description },
    ) {
        val count = HeartRateZone.entries.size
        val gapPx = gap.toPx()
        val totalGap = gapPx * (count - 1)
        val segWidth = ((size.width - totalGap) / count).coerceAtLeast(1f)
        val radius = CornerRadius(size.height / 2f, size.height / 2f)
        for (i in 0 until count) {
            val left = i * (segWidth + gapPx)
            drawRoundRect(
                color = if (i < activeCount) activeColor else inactiveColor,
                topLeft = Offset(left, 0f),
                size = Size(segWidth, size.height),
                cornerRadius = radius,
            )
        }
    }
}

/**
 * Compact neutral-text HR zone pill (`Z3` with a coloured swatch dot on a solid dark surface)
 * for tight slots or translucent/see-through overlays where coloured numerals would lose contrast
 * over video.
 */
@Composable
fun HrZonePill(
    zone: HeartRateZone,
    modifier: Modifier = Modifier,
    containerColor: Color = OrColors.SurfaceRaised,
) {
    Row(
        modifier = modifier
            .clip(OrShapes.Pill)
            .background(containerColor)
            .padding(horizontal = 8.dp, vertical = 2.dp)
            .semantics { contentDescription = "Zone ${zone.number} ${zone.label}" },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .background(hrZoneColor(zone), CircleShape),
        )
        Text(
            text = "Z${zone.number}",
            style = OrType.Badge.copy(fontWeight = FontWeight.Bold),
            color = OrColors.OnBackground,
            maxLines = 1,
        )
    }
}
