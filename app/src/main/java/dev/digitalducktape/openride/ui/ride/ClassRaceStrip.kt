package dev.digitalducktape.openride.ui.ride

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import dev.digitalducktape.openride.core.ride.RaceStandings
import dev.digitalducktape.openride.core.ride.Racer
import dev.digitalducktape.openride.ui.common.Crown
import dev.digitalducktape.openride.ui.designsystem.OrColors
import dev.digitalducktape.openride.ui.designsystem.OrIcons
import dev.digitalducktape.openride.ui.designsystem.OrShapes
import dev.digitalducktape.openride.ui.designsystem.OrSize
import dev.digitalducktape.openride.ui.designsystem.OrSpacing
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.delay

private val LabelStyle = TextStyle(fontSize = 14.sp, lineHeight = 16.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp)
private val GapStyle = LabelStyle.copy(fontSize = 15.sp, lineHeight = 18.sp, fontFeatureSettings = "tnum")
private val UnitStyle = TextStyle(fontSize = 15.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium)
private val RivalKjStyle = LabelStyle.copy(fontSize = 23.sp, lineHeight = 26.sp, fontFeatureSettings = "tnum")
private val FinalKjStyle = UnitStyle.copy(letterSpacing = (-0.3).sp, fontFeatureSettings = "tnum")

/** Two four-digit numbers side by side. */
private val LongKjStyle = RivalKjStyle.copy(fontSize = 19.sp)
private val YourKjStyle = RivalKjStyle.copy(fontSize = 26.sp, lineHeight = 30.sp)

private val RivalHeight = 82.dp
private val YourHeight = 66.dp
private val CardInset = 15.dp
private val CardWidth = 105.dp
private val CardPadding = 12.dp
private val CardShape = RoundedCornerShape(8.dp)
private val RailX = 7.5.dp

/** Room above the leader for its crown, and under the last card. */
private val CrownRoom = 13.dp
private val BottomRoom = 8.dp

/** Cards sit [MinGap] apart when level, and drift to at most [MaxGap] at [FAR_KJ]. */
private val MinGap = 8.dp
private val MaxGap = 48.dp
private const val FAR_KJ = 10.0

private const val PASS_MS = 1_000
private const val ARROW_FRAME_MS = 50L
private val ArrowSpacing = 16.dp
private val ArrowStep = 1.7.dp

/**
 * The rider's own past rides, raced during a class or a timed Just Ride ([ClassRace][dev.digitalducktape.openride.core.ride.ClassRace]).
 * Beside a class it fills the left pillarbox under the clocks, so it covers neither the video nor a control.
 *
 * Whoever leads is on top and wears the crown, and the space between cards is the gap. Everything
 * holds still while the rider rides steadily: arrows climb the rail only while they gain, and a pass
 * is the one big moment. Losing ground or a place is never made a show of.
 *
 * @param finished the class has played to its end, so a past ride with less output has been beaten for good.
 * @param lengthLabel the length of this class ("30 min"), for the card of the best ride of that length.
 * @param justRide whether this is a Just Ride, which the rider's best one of the same time is then called.
 */
@Composable
fun ClassRaceStrip(
    race: RaceStandings,
    lengthLabel: String,
    finished: Boolean,
    hidden: Boolean,
    onHiddenChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    justRide: Boolean = false,
) {
    Column(modifier.width(VideoPillarboxWidth)) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (!hidden) RaceCards(race, finished) { raceName(it, lengthLabel, justRide) }
        }
        Row(
            modifier = Modifier
                .padding(horizontal = 8.dp, vertical = OrSpacing.sm)
                .fillMaxWidth()
                .height(OrSize.Button)
                .clip(OrShapes.Small)
                .background(OrColors.Surface)
                .border(1.dp, OrColors.Outline, OrShapes.Small)
                .clickable(role = Role.Button) { onHiddenChange(!hidden) },
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(if (hidden) OrIcons.Show else OrIcons.Hide, contentDescription = null, tint = OrColors.OnSurfaceMuted, modifier = Modifier.size(18.dp))
            Text(
                if (hidden) "Show race" else "Hide race",
                style = UnitStyle.copy(fontSize = 14.sp),
                color = if (hidden) OrColors.OnBackground else OrColors.OnSurfaceMuted,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun RaceCards(race: RaceStandings, finished: Boolean, name: (Racer) -> String) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val tops = cardTops(race, maxHeight)
    val y = race.kj.keys.associateWith { racer -> key(racer) { slide(tops.getValue(racer), bouncy = racer == Racer.YOU) } }

    // 0 to 1 through a pass or a new PR, and 1 the rest of the time. One that happened off screen isn't replayed.
    val pass = remember { mutableFloatStateOf(1f) }
    val newPr = finished && race.record != null
    val moments = race.passes + if (newPr) 1 else 0
    var celebrated by remember { mutableIntStateOf(moments) }
    LaunchedEffect(moments) {
        if (moments == celebrated) return@LaunchedEffect
        celebrated = moments
        val durationSec = PASS_MS / 1_000f
        pass.floatValue = 0f
        animateAt30Fps(durationSec) { pass.floatValue = it / durationSec }
    }

    Rail(race, y, gaining = race.gaining && !finished)
    race.kj.keys.forEach { racer ->
        key(racer) {
            val place = Modifier.offset(x = CardInset).graphicsLayer { translationY = y.getValue(racer).value }
            if (racer == Racer.YOU) YourCard(race, newPr, pass::floatValue, place.zIndex(1f)) else RivalCard(race, racer, name(racer), finished, place)
        }
    }
    val leader = race.order.first()
    val crownY = slide(tops.getValue(leader) - CrownRoom, bouncy = false)
    Crown(
        Modifier
            .zIndex(2f)
            .offset(x = 93.dp)
            .size(27.dp, 21.dp)
            .graphicsLayer {
                // Hops as the rider arrives under it.
                val hop = if (race.leading) wave(pass.floatValue / 0.6f) else 0f
                translationY = crownY.value - hop * CrownRoom.toPx()
                rotationZ = 14f - hop * 30f
            }
            .semantics { contentDescription = if (race.leading) "You lead" else "${name(leader)} leads" },
    )
}

/** Where each card's top goes in [height]: first place first, with the gaps in kJ between them. */
private fun cardTops(race: RaceStandings, height: Dp): Map<Racer, Dp> {
    fun size(racer: Racer) = if (racer == Racer.YOU) YourHeight else RivalHeight
    val gaps = race.order.zipWithNext { a, b -> abs(race.kj.getValue(a) - race.kj.getValue(b)) }
    val spare = height - CrownRoom - BottomRoom - race.order.fold(0.dp) { sum, racer -> sum + size(racer) }
    val widest = (spare / gaps.size).coerceIn(MinGap, MaxGap)
    // In half-kJ steps, so that the cards rest between moves.
    val spaces = gaps.map { lerp(MinGap, widest, (((it * 2).roundToInt() / 2.0) / FAR_KJ).coerceAtMost(1.0).toFloat()) }
    var top = CrownRoom + ((spare - spaces.fold(0.dp) { sum, space -> sum + space }) / 2).coerceAtLeast(0.dp)
    return race.order.withIndex().associate { (i, racer) ->
        racer to top.also { top += size(racer) + (spaces.getOrNull(i) ?: 0.dp) }
    }
}

@Composable
private fun slide(to: Dp, bouncy: Boolean): State<Float> = animateFloatAsState(
    targetValue = with(LocalDensity.current) { to.toPx() },
    animationSpec = spring(dampingRatio = if (bouncy) 0.6f else 1f, stiffness = 180f),
    label = "raceCard",
)

@Composable
private fun RivalCard(race: RaceStandings, racer: Racer, name: String, finished: Boolean, modifier: Modifier) {
    val color = raceColor(racer)
    val (gap, gapColor) = VideoHudLabels.raceGap(race, racer)
    // The last kJ of a chase fills the bottom of the card; full means level.
    val chasing = racer == race.target && !race.leading && race.gapKj(racer) < 1.0
    val closed = animateFloatAsState(if (chasing) 1f - race.gapKj(racer).toFloat().coerceIn(0f, 1f) else 0f, tween(600), label = "lastKj")
    Column(
        modifier
            .size(CardWidth, RivalHeight)
            .raceCard(OrColors.Surface, color.copy(alpha = 0.45f), color)
            .drawBehind {
                if (!chasing) return@drawBehind
                val y = size.height - 6.5.dp.toPx()
                val from = CardPadding.toPx()
                val to = size.width - from
                val fill = closed.value
                drawLine(OrColors.Outline, Offset(from, y), Offset(to, y), 4.dp.toPx(), StrokeCap.Round)
                if (fill > 0f) drawLine(OrColors.DefaultAccent, Offset(from, y), Offset(from + (to - from) * fill, y), 4.dp.toPx(), StrokeCap.Round)
            }
            .padding(start = CardPadding, top = 10.dp)
            .semantics(mergeDescendants = true) {},
    ) {
        // "10–15 MIN PR" and "JUST RIDE PR" need squeezing to keep the card's margin.
        Text(name, style = if (name.length > 10) LabelStyle.copy(fontSize = 13.sp, letterSpacing = (-0.6).sp) else LabelStyle, color = color, maxLines = 1, softWrap = false)
        if (finished) Kilojoules(race.finalKj.getValue(racer), RivalKjStyle) else RivalKilojoules(race.kj.getValue(racer), race.finalKj.getValue(racer))
        Text(gap, style = GapStyle, color = gapColor, maxLines = 1, softWrap = false)
    }
}

private val SweepColors = listOf(Color.Transparent, OrColors.OnBackground.copy(alpha = 0.5f), Color.Transparent)

@Composable
private fun YourCard(race: RaceStandings, newPr: Boolean, pass: () -> Float, modifier: Modifier) {
    val density = LocalDensity.current
    val ringStroke = remember(density) { Stroke(with(density) { 3.dp.toPx() }) }
    Column(
        modifier
            .size(CardWidth, YourHeight)
            .graphicsLayer {
                val pop = 1f + wave(pass() / 0.5f) * if (newPr) 0.12f else 0.05f
                scaleX = pop
                scaleY = pop
            }
            .drawBehind {
                // One ring spreads out from the card, as far as the video lets it.
                val spread = pass()
                if (spread < 1f) {
                    val grow = 7.dp.toPx() * spread
                    drawRoundRect(
                        OrColors.DefaultAccent.copy(alpha = (1f - spread) * 0.8f),
                        Offset(-grow, -grow),
                        Size(size.width + 2 * grow, size.height + 2 * grow),
                        CornerRadius(8.dp.toPx() + grow),
                        ringStroke,
                    )
                }
            }
            .raceCard(OrColors.SurfaceRaised, OrColors.DefaultAccent, OrColors.DefaultAccent)
            .drawWithContent {
                drawContent()
                // And one sweep of light crosses it.
                val sweep = (pass() - 0.25f) / 0.6f
                if (sweep in 0f..1f) {
                    val band = 32.dp.toPx()
                    val x = -band + (size.width + band) * sweep
                    drawRect(
                        Brush.horizontalGradient(SweepColors, x, x + band),
                        Offset(x, 0f),
                        Size(band, size.height),
                    )
                }
            }
            .padding(start = CardPadding, top = 10.dp)
            .semantics(mergeDescendants = true) {},
    ) {
        Text(if (newPr) "NEW PR!" else "YOU", style = LabelStyle, color = OrColors.DefaultAccent, maxLines = 1)
        Kilojoules(race.kj.getValue(Racer.YOU), YourKjStyle)
    }
}

@Composable
private fun Kilojoules(kj: Double, style: TextStyle) = Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
    Text("${kj.roundToInt()}", style = style, color = OrColors.OnBackground, maxLines = 1, modifier = Modifier.alignByBaseline())
    Text("kJ", style = UnitStyle, color = OrColors.OnSurfaceMuted, maxLines = 1, modifier = Modifier.alignByBaseline())
}

/** "24 /127": what a past ride had by now, and what it finished on. The unit is on the rider's own card. */
@Composable
private fun RivalKilojoules(kj: Double, finalKj: Double) = Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
    val style = if (finalKj < 999.5) RivalKjStyle else LongKjStyle
    Text("${kj.roundToInt()}", style = style, color = OrColors.OnBackground, maxLines = 1, modifier = Modifier.alignByBaseline())
    Text("/${finalKj.roundToInt()}", style = FinalKjStyle, color = OrColors.OnBackground, maxLines = 1, softWrap = false, modifier = Modifier.alignByBaseline())
}

/** The line the cards hang on. Arrows climb it, between the rider and their target, while they gain. */
@Composable
private fun Rail(race: RaceStandings, y: Map<Racer, State<Float>>, gaining: Boolean) {
    val shown = animateFloatAsState(if (gaining) 1f else 0f, tween(400), label = "raceArrows")
    val climb = remember { mutableFloatStateOf(0f) }
    val density = LocalDensity.current
    val arrowPath = remember(density) {
        val half = with(density) { 3.6.dp.toPx() }
        Path().apply {
            moveTo(-half, half / 2)
            lineTo(0f, -half / 2)
            lineTo(half, half / 2)
        }
    }
    val arrowStroke = remember(density) {
        Stroke(with(density) { 2.2.dp.toPx() }, cap = StrokeCap.Round, join = StrokeJoin.Round)
    }
    val dotStroke = remember(density) { Stroke(with(density) { 1.7.dp.toPx() }) }
    LaunchedEffect(gaining) {
        // Stepped rather than run at the display's rate: it can go on for minutes beside a video.
        while (gaining) {
            delay(ARROW_FRAME_MS)
            climb.floatValue = (climb.floatValue + ArrowStep / ArrowSpacing) % 1f
        }
    }
    // Own RenderNode via clipToBounds so 20 fps arrow climbs never re-record sibling race cards.
    Canvas(Modifier.fillMaxSize().clipToBounds()) {
        val x = RailX.toPx()
        val yourHalfH = YourHeight.toPx() / 2
        val rivalHalfH = RivalHeight.toPx() / 2
        fun middle(racer: Racer) = y.getValue(racer).value + if (racer == Racer.YOU) yourHalfH else rivalHalfH
        var minY = Float.POSITIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        race.kj.keys.forEach { racer ->
            val m = middle(racer)
            if (m < minY) minY = m
            if (m > maxY) maxY = m
        }
        drawLine(OrColors.Outline, Offset(x, minY), Offset(x, maxY), 2.7.dp.toPx(), StrokeCap.Round)
        val alpha = shown.value
        if (alpha > 0f) drawArrows(x, middle(Racer.YOU), middle(race.target), climb.floatValue, alpha, arrowPath, arrowStroke)
        val youRadius = 4.5.dp.toPx()
        val rivalRadius = 3.dp.toPx()
        race.kj.keys.forEach { racer ->
            val at = Offset(x, middle(racer))
            if (racer == Racer.YOU) {
                drawCircle(OrColors.DefaultAccent, youRadius, at)
            } else {
                drawCircle(OrColors.Background, rivalRadius, at)
                drawCircle(raceColor(racer), rivalRadius, at, style = dotStroke)
            }
        }
    }
}

private fun DrawScope.drawArrows(
    x: Float,
    from: Float,
    to: Float,
    climb: Float,
    alpha: Float,
    arrowPath: Path,
    arrowStroke: Stroke,
) {
    val clear = 9.dp.toPx()
    val top = min(from, to) + clear
    val bottom = maxOf(from, to) - clear
    val fade = 10.dp.toPx()
    val spacing = ArrowSpacing.toPx()
    var at = bottom - climb * spacing
    while (at > top) {
        val edge = (min(at - top, bottom - at) / fade).coerceIn(0f, 1f)
        translate(x, at) {
            drawPath(arrowPath, OrColors.DefaultAccent.copy(alpha = edge * alpha), style = arrowStroke)
        }
        at -= spacing
    }
}

private fun Modifier.raceCard(fill: Color, border: Color, edge: Color): Modifier = clip(CardShape)
    .background(fill)
    .border(1.dp, border, CardShape)
    .drawBehind { drawRect(edge, size = Size(4.dp.toPx(), size.height)) }

private fun raceColor(racer: Racer): Color = when (racer) {
    Racer.LENGTH_BEST -> OrColors.Warning
    Racer.THIS_CLASS -> OrColors.Info
    Racer.YOU -> OrColors.DefaultAccent
}

private fun raceName(racer: Racer, lengthLabel: String, justRide: Boolean): String = when (racer) {
    Racer.LENGTH_BEST -> "${lengthLabel.uppercase()} PR"
    Racer.THIS_CLASS -> if (justRide) "JUST RIDE PR" else "CLASS PR"
    Racer.YOU -> "YOU"
}

/** Up and back down as [t] goes from 0 to 1, and 0 after that. */
private fun wave(t: Float): Float = if (t in 0f..1f) sin(t * PI.toFloat()) else 0f
