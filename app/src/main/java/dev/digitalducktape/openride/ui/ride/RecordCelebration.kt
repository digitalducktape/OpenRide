package dev.digitalducktape.openride.ui.ride

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import dev.digitalducktape.openride.core.ride.NewRecord
import dev.digitalducktape.openride.ui.common.CROWN_BASE
import dev.digitalducktape.openride.ui.common.Crown
import dev.digitalducktape.openride.ui.common.CrownGold
import dev.digitalducktape.openride.ui.designsystem.OrColors
import kotlin.coroutines.coroutineContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

val NewRecord.headline: String
    get() = if (overClass != null && overLength != null) "Two new personal records!" else "New personal record!"

/**
 * What was beaten and by how much. [lengthLabel] is the class's length ("30 min"), and [justRide] set
 * for a Just Ride of that time instead. The first ride back after a reset beat nothing, so it only says what it set.
 */
fun NewRecord.detail(lengthLabel: String, justRide: Boolean = false): String {
    val anyClass = "any $lengthLabel ride"
    val own = if (justRide) "a $lengthLabel Just Ride" else "this class"
    return when {
        overClass == kj && overLength == kj -> "Your new best on $own and $anyClass"
        overClass == kj && overLength != null -> "Your new best on $own · +${gainLabel(overLength)} on $anyClass"
        overClass == kj || overLength == kj -> "Your new best on ${if (overClass == kj) own else anyClass}"
        overClass == null -> "${gainLabel(overLength!!)} more than your best on $anyClass"
        overLength == null -> "${gainLabel(overClass)} more than your best ${if (justRide) "$lengthLabel Just Ride" else "on this class"}"
        else -> "+${gainLabel(overClass)} on ${if (justRide) "Just Ride" else "this class"} · +${gainLabel(overLength)} on $anyClass"
    }
}

private fun gainLabel(kj: Double): String = (if (kj < 1) "%.1f kJ" else "%.0f kJ").format(kj)

/** The crown swoops in, shakes harder and harder, pops, and then hops about happily until it settles. */
private const val FLY_SEC = 0.95f
private const val POP_SEC = 1.55f
private const val HAPPY_SEC = 2.15f
private const val SHAKES = 3
private const val SPARK_SEC = 1.3f

/** How long it is squished on the ground between two hops, and how long it takes to come to rest after the last. */
private const val SQUISH_SEC = 0.15f
private const val REST_SEC = 0.55f

/** With [HappyCrown]'s `leaves`, it's gone by the end. */
private const val LEAVE_SEC = 1.2f

/** Further than any corner of the bike's screen, wherever the crown's place is. */
private val FlyIn = 900.dp

/**
 * The way the crown comes flying in, spinning all along: from somewhere at the sides or below, and in
 * a curve through the bottom of the screen. Another one every time.
 */
class CrownFlight(random: Random = Random.Default) {
    private val from = random.nextDouble(-15.0, 195.0).toFloat()
    private val around = (if (from < 90) 1 else -1) * random.nextDouble(45.0, 100.0).toFloat()
    private val way = if (from < 90) -1 else 1
    private val spin = way * random.nextDouble(400.0, 720.0).toFloat()

    /** At [part] of the way, changing size and wobbling as it goes. */
    fun pose(part: Float): CrownPose {
        val left = (1 - part) * (1 - part)
        val angle = (from + around * part) * PI.toFloat() / 180
        return CrownPose(
            size = lerp(0.7f, 1f, part) + 0.16f * sin(part * 3 * PI.toFloat()),
            tall = 1 + 0.28f * sin(part * 5 * PI.toFloat()),
            tilt = spin * left,
            away = Offset(cos(angle), sin(angle)) * left,
            flop = 0.25f * sin(part * 4 * PI.toFloat()),
            pivot = 0.5f,
        )
    }

    /** How far the crown and the shock waves have left to turn, in degrees, [part] of the way through the pop: once around. */
    fun twirl(part: Float): Float = way * 360f * (1 - easeOut(part.coerceIn(0f, 1f)))
}

/** One hop: how high in crown heights, and where it comes down in crown widths from its place. */
private data class Hop(val height: Float, val side: Float) {
    val airSec = 0.72f * sqrt(height)
    val stretch = 0.34f * sqrt(height)
    val squish = 0.5f * sqrt(height)
}

private val Hops = listOf(
    Hop(0.55f, -0.17f), Hop(0.55f, 0.17f), Hop(0.28f, -0.1f), Hop(0.28f, 0.1f), Hop(0.4f, -0.05f), Hop(0.2f, 0f), Hop(0.1f, 0f),
)
private val SHOW_SEC = HAPPY_SEC + Hops.map { SQUISH_SEC + it.airSec }.sum() + SQUISH_SEC + REST_SEC

/** @property x and [y] are parts of the canvas, y from where the show is centered; [reach] is how far sparks fly. */
private class Burst(val startSec: Float, val x: Float, val y: Float, val reach: Dp, sparks: Int) {
    /** Direction and reach of each spark: evenly spread, a third of them falling short to fill the middle. */
    val sparks: List<Pair<Offset, Float>> = Random(sparks + (x * 100).toInt()).let { random ->
        List(sparks) {
            val angle = (it + random.nextFloat() * 0.6f) / sparks * 2 * PI.toFloat()
            Offset(cos(angle), sin(angle)) to if (it % 3 == 0) 0.4f + random.nextFloat() * 0.25f else 0.75f + random.nextFloat() * 0.25f
        }
    }
}

private val Bursts = listOf(
    Burst(POP_SEC, 0.5f, 0f, 170.dp, sparks = 40),
    Burst(POP_SEC + 0.2f, 0.2f, -0.05f, 135.dp, sparks = 32),
    Burst(POP_SEC + 0.45f, 0.8f, -0.05f, 135.dp, sparks = 32),
)
internal val FIREWORKS_END_SEC = maxOf(POP_SEC + 0.7f, Bursts.maxOf { it.startSec } + SPARK_SEC)

/** ~30 fps frame floor: stays below two 60 Hz vsyncs (~33.3 ms) and 2×16 ms test ticks so it never aliases to 20 fps. */
private const val FRAME_MIN_NS = 28_000_000L

/**
 * Advances a clock from 0 to [durationSec] at ~30 fps on Compose's frame clock, invoking [onFrame] only on emitted
 * frames (plus the exact terminal [durationSec] frame) so Canvas/graphicsLayer redraws are skipped on odd vsyncs.
 * Respects [MotionDurationScale]: snaps straight to [durationSec] when animations are turned off.
 */
internal suspend fun animateAt30Fps(durationSec: Float, onFrame: (Float) -> Unit) {
    if (durationSec <= 0f) {
        onFrame(durationSec)
        return
    }
    var elapsedSec = 0f
    var lastFrameNs = Long.MIN_VALUE
    var lastEmitNs = Long.MIN_VALUE
    while (true) {
        val scale = coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
        if (scale <= 0f) {
            onFrame(durationSec)
            return
        }
        val frameNs = withFrameNanos { it }
        if (lastFrameNs == Long.MIN_VALUE) {
            lastFrameNs = frameNs
            lastEmitNs = frameNs
            onFrame(0f)
            continue
        }
        val dtNs = (frameNs - lastFrameNs).coerceAtLeast(0L)
        lastFrameNs = frameNs
        elapsedSec += (dtNs / 1_000_000_000f) / scale
        if (elapsedSec >= durationSec) {
            onFrame(durationSec)
            return
        }
        if (frameNs - lastEmitNs >= FRAME_MIN_NS) {
            lastEmitNs = frameNs
            onFrame(elapsedSec)
        }
    }
}

/** A [HappyCrown] and [Fireworks] that belong together. Clocks are read only while drawing. */
class Celebration(
    val sec: () -> Float,
    val flight: CrownFlight = CrownFlight(),
    val crownSec: () -> Float = sec,
    val fireworksSec: () -> Float = crownSec,
    val planeSec: () -> Float = sec,
)

/**
 * A show that runs once if [play], and otherwise stands at the end. With Android's animations turned
 * off it goes straight there too.
 */
@Composable
fun rememberCelebration(play: Boolean, record: NewRecord?): Celebration {
    val active = play && record != null
    val clock = remember { mutableFloatStateOf(if (active) 0f else SHOW_SEC) }
    val fireworksClock = remember { mutableFloatStateOf(if (active) 0f else FIREWORKS_END_SEC) }
    LaunchedEffect(clock) {
        if (active) {
            animateAt30Fps(SHOW_SEC) { t ->
                clock.floatValue = t
                if (t >= POP_SEC && fireworksClock.floatValue < FIREWORKS_END_SEC) {
                    fireworksClock.floatValue = minOf(t, FIREWORKS_END_SEC)
                }
            }
        }
    }
    return remember { Celebration(clock::floatValue, fireworksSec = fireworksClock::floatValue) }
}

/**
 * How the crown stands. It keeps its bulk: as it gets shorter it gets wider, and the other way around.
 *
 * @property size how big it is, before [tall] squishes (under 1) or stretches it.
 * @property tilt in degrees.
 * @property away where it still is on its [CrownFlight]; it sets out from a length of 1.
 * @property side and [hop] are how far it is from its place, in crown widths and heights.
 * @property flop how far its points trail behind the rest of it ([Crown]).
 * @property pivot how far down the crown it turns and changes size around: its base when it stands.
 */
data class CrownPose(
    val size: Float = 1f,
    val tall: Float = 1f,
    val tilt: Float = 0f,
    val away: Offset = Offset.Zero,
    val side: Float = 0f,
    val hop: Float = 0f,
    val flop: Float = 0f,
    val pivot: Float = CROWN_BASE,
) {
    val scaleX: Float get() = size * tall.pow(-0.8f)
    val scaleY: Float get() = size * tall
}

fun crownPose(sec: Float, flight: CrownFlight): CrownPose = when {
    sec >= SHOW_SEC -> CrownPose()
    sec < FLY_SEC -> flight.pose(sec / FLY_SEC)
    sec < POP_SEC -> {
        val part = (sec - FLY_SEC) / (POP_SEC - FLY_SEC)
        val turn = part * SHAKES * 2 * PI.toFloat()
        CrownPose(lerp(1f, 0.8f, part), tilt = lerp(8f, 18f, part) * sin(turn), flop = -0.16f * sin(part * PI.toFloat()) * cos(turn))
    }
    sec < HAPPY_SEC -> {
        // Out to its biggest almost at once, then a spring back to its own size, wobbling like jelly.
        val since = sec - POP_SEC
        val calm = 1 - (since / (HAPPY_SEC - POP_SEC)).pow(4)
        val spring = 1 + 0.6f * exp(-6f * (since - 0.08f)) * cos(16f * (since - 0.08f)) * calm
        CrownPose(
            size = if (since < 0.08f) lerp(0.8f, 1.6f, since / 0.08f) else spring,
            tall = 1 + 0.25f * exp(-3f * since) * sin(21f * since) * calm,
            tilt = flight.twirl(since / (HAPPY_SEC - POP_SEC)),
            // In the air for the twirl, and back on its feet as it ends.
            pivot = lerp(CROWN_BASE, 0.5f, minOf(since / 0.08f, (HAPPY_SEC - sec) / 0.3f, 1f)),
        )
    }
    else -> hopping(sec - HAPPY_SEC)
}

/** Squish, spring up, stretch, come down on the other side, squish again; a little lower most times. */
private fun hopping(sec: Float): CrownPose {
    var since = sec
    var last: Hop? = null
    var from = 0f
    for (next in Hops) {
        if (since < SQUISH_SEC) return squished(since / SQUISH_SEC, last, next, from)
        since -= SQUISH_SEC
        val way = next.side - (last?.side ?: 0f)
        if (since < next.airSec) {
            val part = since / next.airSec
            val speed = abs(1 - 2 * part)
            return CrownPose(
                tall = 1 + next.stretch * speed - 0.05f * (1 - speed),
                tilt = 40f * way * sin(part * PI.toFloat()),
                side = lerp(from, next.side, part),
                hop = next.height * (1 - speed * speed),
                flop = -next.flop(way) * cos(part * PI.toFloat()),
            )
        }
        since -= next.airSec
        from = next.side
        last = next
    }
    if (since < SQUISH_SEC) return squished(since / SQUISH_SEC, last, null, from)
    since -= SQUISH_SEC
    val calm = 1 - since / REST_SEC
    return CrownPose(tall = 1 + 0.12f * calm * calm * sin(since * 24f))
}

/** On the ground between [last] and [next]: flattened by the landing, its points swinging over for the way back. */
private fun squished(part: Float, last: Hop?, next: Hop?, side: Float): CrownPose {
    val upright = 1 + lerp(last?.stretch ?: 0f, next?.stretch ?: 0f, part)
    val flattest = 1 - maxOf(last?.squish ?: 0f, next?.squish ?: 0f)
    val swungFrom = last?.let { it.flop(it.side - cameFrom(it)) } ?: 0f
    val swingsTo = next?.let { -it.flop(it.side - side) } ?: 0f
    return CrownPose(
        tall = lerp(upright, flattest, sin(part * PI.toFloat())),
        side = side,
        flop = lerp(swungFrom, swingsTo, part),
    )
}

private fun cameFrom(hop: Hop): Float = Hops.getOrNull(Hops.indexOf(hop) - 1)?.side ?: 0f

private fun Hop.flop(way: Float): Float = (1.1f * way).coerceIn(-0.3f, 0.3f)

private fun easeOut(part: Float): Float = 1 - (1 - part) * (1 - part) * (1 - part)

/**
 * The crown of a new record, in its [crownPose].
 *
 * @param leaves whether it fades away as it calms down, rather than settle in its place.
 */
@Composable
fun HappyCrown(show: Celebration, modifier: Modifier = Modifier, leaves: Boolean = false) {
    // Only invalidate the Canvas when the crown's shear actually changes (stays 0 during pop/twirl and rest).
    val flop = remember(show) { derivedStateOf { crownPose(show.crownSec(), show.flight).flop } }
    Crown(
        modifier.size(96.dp, 72.dp).graphicsLayer {
            val now = show.crownSec()
            val pose = crownPose(now, show.flight)
            scaleX = pose.scaleX
            scaleY = pose.scaleY
            rotationZ = pose.tilt
            translationX = pose.away.x * FlyIn.toPx() + pose.side * size.width
            translationY = pose.away.y * FlyIn.toPx() - pose.hop * size.height
            transformOrigin = TransformOrigin(0.5f, pose.pivot)
            if (leaves) alpha = ((SHOW_SEC - now) / LEAVE_SEC).coerceIn(0f, 1f)
        },
        flop = { flop.value },
    )
}

/**
 * The shock wave of the crown's pop and three silent fireworks for a [NewRecord], in gold and in the
 * color of whatever was beaten. Drawn only, so it never gets in the way of a tap, and there is nothing
 * left of it when it's over.
 *
 * @param centerY the height of the pop, as a part of the canvas.
 */
@Composable
fun Fireworks(record: NewRecord, show: Celebration, centerY: Float, modifier: Modifier = Modifier) {
    val colors = remember(record) {
        val beaten = listOfNotNull(OrColors.Info.takeIf { record.overClass != null }, OrColors.Warning.takeIf { record.overLength != null })
        listOf(listOf(CrownGold, OrColors.DefaultAccent), listOf(CrownGold, beaten.first()), listOf(CrownGold, beaten.last()))
    }
    val waves = remember { WaveBrushes() }
    Canvas(modifier.clipToBounds()) {
        val now = show.fireworksSec()
        if (now < POP_SEC || now >= FIREWORKS_END_SEC) return@Canvas
        val center = Offset(size.width / 2, size.height * centerY)
        waves.ensureCenter(center)
        shockWave(waves.gold, now - POP_SEC, 0.7f, center, reach = 600.dp, width = 14.dp, show.flight)
        shockWave(waves.accent, now - POP_SEC - 0.08f, 0.6f, center, reach = 400.dp, width = 9.dp, show.flight)
        Bursts.forEachIndexed { i, burst ->
            val age = (now - burst.startSec) / SPARK_SEC
            if (age in 0f..1f) drawBurst(burst, age, Offset(size.width * burst.x, size.height * (centerY + burst.y)), colors[i])
        }
    }
}

private val GoldWaveColors = listOf(CrownGold.copy(alpha = 0.12f), CrownGold, CrownGold.copy(alpha = 0.12f), CrownGold, CrownGold.copy(alpha = 0.12f))
private val AccentWaveColors = listOf(
    OrColors.DefaultAccent.copy(alpha = 0.12f),
    OrColors.DefaultAccent,
    OrColors.DefaultAccent.copy(alpha = 0.12f),
    OrColors.DefaultAccent,
    OrColors.DefaultAccent.copy(alpha = 0.12f),
)

private class WaveBrushes {
    private var lastCenter = Offset.Unspecified
    lateinit var gold: Brush
    lateinit var accent: Brush

    fun ensureCenter(center: Offset) {
        if (center == lastCenter) return
        lastCenter = center
        gold = Brush.sweepGradient(GoldWaveColors, center)
        accent = Brush.sweepGradient(AccentWaveColors, center)
    }
}

/** A ring that races out from the pop, thinning and fading as it goes. Two bright arms turn with the crown, flung out by its twirl. */
private fun DrawScope.shockWave(brush: Brush, since: Float, lasts: Float, center: Offset, reach: Dp, width: Dp, flight: CrownFlight) {
    val part = since / lasts
    if (part !in 0f..1f) return
    rotate(flight.twirl(part), center) {
        drawCircle(
            brush,
            lerp(50.dp.toPx(), reach.toPx(), easeOut(part)),
            center,
            alpha = 1 - part,
            style = Stroke(lerp(width.toPx(), 2.dp.toPx(), part)),
        )
    }
}

/** Sparks shoot out, slow down and sink, turning from streaks into dots that fade. */
private fun DrawScope.drawBurst(burst: Burst, age: Float, center: Offset, colors: List<Color>) {
    val reach = burst.reach.toPx()
    val out = easeOut(age)
    val sink = Offset(0f, 34.dp.toPx() * age * age)
    val length = lerp(28.dp.toPx(), 3.dp.toPx(), age)
    val strokeWidth = 3.5.dp.toPx()
    val alpha = ((1 - age) * 2).coerceAtMost(1f)
    burst.sparks.forEachIndexed { i, (direction, far) ->
        val tip = center + direction * (reach * far * out) + sink
        val tail = tip - direction * length.coerceAtMost(reach * far * out)
        drawLine(colors[i % colors.size], tail, tip, strokeWidth, StrokeCap.Round, alpha = alpha)
    }
}
