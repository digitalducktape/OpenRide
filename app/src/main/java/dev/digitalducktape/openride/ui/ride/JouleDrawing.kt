package dev.digitalducktape.openride.ui.ride

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.util.lerp
import dev.digitalducktape.openride.core.ride.Cheer.Mood
import dev.digitalducktape.openride.ui.common.CrownGold
import dev.digitalducktape.openride.ui.designsystem.OrColors
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

// Everything about Joule is made of jelly: it pops up too far and settles, and gives when it is hit.
// Drawn in units, with the edge he pops up from at y = 0 and his middle at x = 0.

/** From 0 to 1 and back, over [ease] seconds at each end. */
internal fun during(sec: Float, from: Float, to: Float, ease: Float = 0.3f): Float =
    minOf((sec - from) / ease, (to - sec) / ease).coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }

/** How far up something is that pops up at [from], a little too far at first, and ducks at [to]. */
private fun popped(sec: Float, from: Float, to: Float): Float {
    val t = ((sec - from) / 0.45f).coerceIn(0f, 1f) - 1
    val down = ((sec - to) / 0.4f).coerceIn(0f, 1f)
    return (1 + 2.9f * t * t * t + 1.9f * t * t) * (1 - down * down)
}

/** How jelly shakes [since] seconds after it was hit: squashed first, then back and forth, less and less. */
private fun jelly(since: Float, speed: Float = 20f, fade: Float = 5.5f): Float =
    if (since < 0) 0f else exp(-fade * since) * sin(since * speed)

/** The kibble of one [act]: when each piece leaves the machine and where in the bowl it lands. */
internal class Feeding(act: Act, private val narrow: Boolean) {
    class Piece(val at: Float, val x: Float, val size: Float)

    /** One for each kilojoule as it is earned, and a treat with a cheer. A record is one that hardly fits through the door. */
    val pieces: List<Piece> = when (act.kind) {
        Act.Kind.SNACK -> List(act.snack.coerceAtMost(MOST_SNACKS)) { i -> Piece(0.3f + SNACK_GAP * i, Landing[(act.from.kj + i) % Landing.size], KIBBLE) }
        Act.Kind.CHEER -> when (act.cheer?.mood) {
            Mood.EAGER -> listOf(Piece(1.5f, 0f, KIBBLE))
            Mood.WILD -> listOf(Piece(2.1f, 0f, 7.5f))
            else -> List(9) { i -> Piece(if (i < 3) 1.1f + 0.32f * i else 1.8f + 0.075f * i, Landing[i % Landing.size], KIBBLE) }
        }
        else -> emptyList()
    }
    val giant: Piece? = pieces.firstOrNull().takeIf { act.cheer?.mood == Mood.WILD }

    /** When [piece] lands in the bowl. A big one takes its time. */
    fun lands(piece: Piece): Float = piece.at + if (piece === giant) ROLL * 2.4f + FALL else ROLL + FALL

    /** How much of it has landed, from 0 to 1. */
    fun landed(sec: Float): Float = if (pieces.isEmpty()) 1f else pieces.count { sec >= lands(it) } / pieces.size.toFloat()

    /** How squashed the bowl is by what fell in it. */
    fun squash(sec: Float): Float =
        pieces.fold(0f) { sum, it -> sum + (if (it === giant) 0.34f else 0.07f) * jelly(sec - lands(it)) }.coerceIn(-0.3f, 0.34f)

    /** How far the machine bulges as a piece squeezes out. */
    fun bulge(sec: Float): Float = pieces.fold(0f) { most, it ->
        val before = (sec - it.at + if (it === giant) 1f else 0.18f) / if (it === giant) 1f else 0.18f
        maxOf(most, if (before in 0f..1f) before * before else jelly(sec - it.at + 0.08f, speed = 26f).coerceAtLeast(0f) * 0.8f)
    }

    /** Where [piece] is and how far it has rolled, or `null` before it is out and once it is in the bowl. [top] is the heap's. */
    fun place(piece: Piece, sec: Float, top: Float): Pair<Offset, Float>? {
        val roll = if (piece === giant) ROLL * 2.4f else ROLL
        val t = sec - piece.at
        val bowl = Offset((if (narrow) 0f else BOWL_X) + piece.x, top)
        val fall = ((t - roll) / FALL).coerceIn(0f, 1f)
        return when {
            t < 0 || t >= roll + FALL -> null
            narrow -> Offset(bowl.x, lerp(-95f, top, (t / (roll + FALL)).let { it * it })) to t * 300f
            t < roll -> {
                // Down the slide, faster and faster.
                val u = (t / roll).let { it * it * 0.75f + it * 0.25f }
                val a = lerpOffset(SlideTop, SlideBend, u)
                val b = lerpOffset(SlideBend, SlideLip, u)
                lerpOffset(a, b, u) - Offset(0f, piece.size) to u * 420f
            }
            else -> {
                val lip = SlideLip - Offset(0f, piece.size)
                Offset(lerp(lip.x, bowl.x, fall), lerp(lip.y, bowl.y, fall * fall) - 24f * fall * (1 - fall)) to 420f + fall * 260f
            }
        }
    }
}

private fun lerpOffset(a: Offset, b: Offset, t: Float) = Offset(lerp(a.x, b.x, t), lerp(a.y, b.y, t))

/** When he has seen enough of his bowl and turns to the rider. */
private val Act.party: Float get() = if (cheer?.mood == Mood.WILD) 3.3f else 3.2f

/** How he looks and what he does at [sec] into [act]: at his bowl while it fills, then at the rider. */
internal fun joulePose(sec: Float, act: Act): JoulePose {
    val end = act.length - 0.5f
    fun blink(at: Float) = during(sec, at, at + 0.16f, 0.07f)
    return when (act.kind) {
        Act.Kind.ARRIVE -> JoulePose(blink = blink(0.8f), wave = if (act.cheer == null) 0f else during(sec, 1f, end))
        Act.Kind.BLINK -> JoulePose(blink = blink(0.2f))
        Act.Kind.SNACK -> JoulePose(turn = 0.92f * during(sec, 0.1f, end), blink = blink(end - 0.1f))
        Act.Kind.CHEER -> {
            val mood = act.cheer?.mood
            val trick = if (mood == Mood.HAPPY) act.number % 3 else -1
            JoulePose(
                turn = 0.92f * if (mood == Mood.EAGER) maxOf(during(sec, 0.9f, 2.6f), during(sec, 3.7f, 4.7f)) else during(sec, 0.9f, act.party),
                wave = if (mood == Mood.WILD || trick == 0) during(sec, act.party + 0.1f, end) else 0f,
                blink = maxOf(blink(0.75f), blink(act.party - 0.1f), blink(end - 0.3f)),
                wink = if (trick == 1) during(sec, act.party + 0.6f, act.party + 1.3f, 0.1f) else 0f,
            )
        }
    }
}

/** [act] at [sec]. Beside a class ([narrow]) he stands behind his bowl instead of next to it, and only for as long as it takes. */
internal fun DrawScope.drawAct(sec: Float, act: Act, feeding: Feeding, name: TextLayoutResult, unit: Float, narrow: Boolean) {
    // When things pop up and duck again; long ago and never if he is here to stay.
    val arrives = narrow || act.kind == Act.Kind.ARRIVE
    val out = if (narrow) act.length - 0.55f else NEVER
    fun up(from: Float, to: Float = out) = popped(sec, if (arrives) from else -NEVER, to)
    fun wobble(from: Float) = if (arrives) jelly(sec - from - 0.3f, speed = 17f) else 0f

    val bowlX = if (narrow) 0f else BOWL_X
    val newBowl = act.from.bigger != act.to.bigger
    val start = if (newBowl) act.to.full else act.from.full
    val full = lerp(start, act.to.full, feeding.landed(sec))
    val top = MOUTH - 7f * ((full - 0.8f) / 0.2f).coerceIn(0f, 1.2f)
    withTransform({ translate(0f, if (narrow) -17f else 0f) }) {
        // Behind it, he waits for the bowl to hide the rest of him.
        val at = if (narrow) 0.45f else 0.2f
        drawVisitor(sec, act, up(at, out - 0.1f), wobble(at), hold = up(at - 0.2f), behindBowl = narrow)
    }
    if (!narrow) drawFeeder(sec, feeding, up(0.1f), wobble(0.15f))
    val bowlAt = if (narrow) 0f else 0.45f
    val drop = 32f * (1 - if (newBowl) popped(sec, 0f, NEVER) else up(bowlAt, out + 0.1f))
    val squash = feeding.squash(sec) + 0.14f * if (newBowl) jelly(sec - 0.3f, speed = 17f) else wobble(bowlAt)
    val nervous = if (act.cheer?.mood == Mood.EAGER) 3f * during(sec, 1.2f, act.length - 0.5f) * sin(sec * 19f) else 0f
    val scale = if (act.to.bigger) 1.1f else 1f
    withTransform({
        translate(bowlX, drop)
        rotate(nervous, Offset.Zero)
        scale(scale * (1 + 0.6f * squash), scale * (1 - squash), Offset.Zero)
    }) {
        drawBowl(full, act.to.bigger, name, unit) {
            withTransform({ translate(-bowlX, -drop) }) {
                feeding.pieces.forEach { piece -> feeding.place(piece, sec, top)?.let { (at, turned) -> kibble(at, piece.size, turned, stretch = 0.12f) } }
            }
        }
    }
    feeding.giant?.let { drawSpill(sec - feeding.lands(it), bowlX) }
}

private fun DrawScope.drawVisitor(sec: Float, act: Act, up: Float, wobble: Float, hold: Float, behindBowl: Boolean) {
    val pose = joulePose(sec, act)
    val mood = act.cheer?.mood
    val trick = if (act.kind == Act.Kind.CHEER && mood == Mood.HAPPY) act.number % 3 else -1
    val end = act.length - 0.6f
    // Hops on every third cheer and for a record, and a wobble whenever he lands.
    val hops = if (mood == Mood.WILD || trick == 2) during(sec, act.party, end - 0.3f, 0.1f) else 0f
    val hop = hops * abs(sin((sec - act.party) * PI.toFloat() / 0.45f))
    // A happy little bob for every piece.
    val bob = if (act.kind == Act.Kind.SNACK) 0.06f * jelly(sec - 1f, speed = 15f) else 0f
    val eager = if (mood == Mood.EAGER) during(sec, 1.2f, end) else 0f
    val squash = 0.16f * wobble + bob + hops * (0.05f - 0.12f * hop)
    val tilt = 11f * during(sec, act.party + 0.3f, end - 0.4f) * if (trick == 1) 1f else if (act.kind == Act.Kind.CHEER) 0.3f * sin(sec * 7f) else 0f
    withTransform({
        translate(0.7f * eager * sin(sec * 31f), 50f * (1 - up) - 6f * hop)
        scale(1 + 0.7f * squash, 1 - squash, Offset.Zero)
        rotate(tilt, Offset(0f, -8f))
    }) { drawJoule(Offset(0f, -28.5f), sec, pose, crown = false, lively = during(sec, 0f, act.length, 0.2f)) }

    if (behindBowl && pose.wave < 0.1f) return
    // His paws have hold of the edge before the rest of him is up. For a record both go up.
    val low = 12f * (1 - hold)
    val tap = 2.5f * abs(sin(sec * 11f)) * eager
    for (side in listOf(-1, 1)) {
        val wave = if (side > 0 || mood == Mood.WILD) pose.wave else 0f
        val swing = 4.5f * sin(sec * 13f + side) * wave
        drawPaw(
            Offset(side * (16f + 2f * wave), 9f + low - 6f * wave),
            Offset(side * (14f + 12f * wave) + swing, -2.5f + low - 24f * wave + 0.12f * swing * swing - if (side > 0) tap else 0f),
            open = wave > 0.5f,
        )
    }
}

/** His bowl, filled to [fill], with [falling] behind its front as it drops in. */
private fun DrawScope.drawBowl(fill: Float, bigger: Boolean, name: TextLayoutResult, unit: Float, falling: () -> Unit) {
    val mouth = Rect(-25f, MOUTH - 5.5f, 25f, MOUTH + 5.5f)
    drawOval(Ink, mouth.topLeft - Offset(2f, 2f), Size(mouth.width + 4f, mouth.height + 4f))
    drawOval(Color(0xFF4A5D12), mouth.topLeft, mouth.size)
    // Down in the bowl at first, then level with the rim, then a heap.
    val level = MOUTH + 7.5f * (1 - fill / 0.8f).coerceAtLeast(0f)
    val heap = 7f * ((fill - 0.8f) / 0.2f).coerceIn(0f, 1.2f)
    if (fill > 0.02f) {
        drawOval(KibbleDark, Offset(-21f, level - 3.5f), Size(42f, 9f))
        Heap.forEachIndexed { i, (x, y) -> kibble(Offset(x, level + 1f - heap * y - if (i % 2 == 0) 1.6f else 0f), KIBBLE, i * 50f, light = i % 2 == 1) }
    }
    falling()
    val color = if (bigger) CrownGold else OrColors.DefaultAccent
    val front = Path().apply {
        moveTo(-25f, MOUTH)
        cubicTo(-22f, MOUTH + 7.4f, 22f, MOUTH + 7.4f, 25f, MOUTH)
        cubicTo(26f, -11f, 28f, -5f, 29.5f, -1f)
        cubicTo(29.5f, 1f, 27f, 1f, 26f, 1f)
        lineTo(-26f, 1f)
        cubicTo(-27f, 1f, -29.5f, 1f, -29.5f, -1f)
        cubicTo(-28f, -5f, -26f, -11f, -25f, MOUTH)
        close()
    }
    part(color, front)
    clipPath(front) {
        blob(if (bigger) Color(0xFFD9A021) else LimeDark) {
            moveTo(-30f, -2.4f)
            cubicTo(-12f, 0.4f, 12f, 0.4f, 30f, -2.4f)
            lineTo(30f, 2f)
            lineTo(-30f, 2f)
            close()
        }
        // The light on its rim.
        val rim = Path().apply {
            moveTo(-23.5f, MOUTH + 2.4f)
            cubicTo(-20f, MOUTH + 8.6f, 20f, MOUTH + 8.6f, 23.5f, MOUTH + 2.4f)
        }
        drawPath(rim, Color.White.copy(alpha = 0.55f), style = Stroke(1.1f, cap = StrokeCap.Round))
    }
    if (fill > 1.05f) Over.forEachIndexed { i, (x, y) -> kibble(Offset(x, MOUTH + y), KIBBLE, i * 70f, light = i % 2 == 0) }
    withTransform({ scale(1 / unit, 1 / unit, Offset.Zero) }) {
        drawText(name, topLeft = Offset(-name.size.width / 2f, -5.6f * unit - name.size.height / 2f))
    }
}

/**
 * The kilojoules coming out of the bowl. Each piece sends up its own [one] as it lands, which grows, floats up and
 * pops; when they come fast there is a stream of them. A cheer sends up hearts, and then the ride's [total].
 */
internal fun DrawScope.drawCount(sec: Float, act: Act, feeding: Feeding, one: TextLayoutResult, total: TextLayoutResult, unit: Float) {
    fun number(text: TextLayoutResult): DrawScope.(Float) -> Unit = { shown ->
        withTransform({ scale(1 / unit, 1 / unit, Offset.Zero) }) {
            drawText(text, topLeft = -Offset(text.size.width / 2f, text.size.height / 2f), alpha = shown)
        }
    }
    val cheers = act.kind == Act.Kind.CHEER
    if (cheers && act.cheer?.mood != Mood.HAPPY) return
    feeding.pieces.forEachIndexed { i, piece ->
        val t = (sec - feeding.lands(piece)) / (0.85f + 0.1f * (i % 3))
        val rise = 1 - (1 - t) * (1 - t)
        val column = if (cheers) Columns[i % Columns.size] else Columns[(act.from.kj + i) % Columns.size] * 0.6f
        val at = Offset(BOWL_X + column * (0.5f + 0.5f * rise), MOUTH - 4f - 24f * rise)
        bubble(t, at, reach = 6f, popAt = 0.8f, sparks = 5) { shown -> if (cheers) heart(shown) else number(one)(shown) }
    }
    if (cheers) {
        val t = (sec - feeding.pieces.maxOf(feeding::lands) - 0.55f) / 1.7f
        val rise = 1 - (1 - (t / 0.3f).coerceIn(0f, 1f)).let { it * it * it }
        bubble(t, Offset(BOWL_X, MOUTH - 2f - 22f * rise - 1.2f * sin(sec * 5f) * rise), reach = total.size.width / unit * 0.55f, popAt = 0.9f, sparks = 11, draw = number(total))
    }
}

private fun DrawScope.heart(shown: Float) = drawPath(Heart, Color(0xFFFF6B81).copy(alpha = shown))

/** Something that swells up a little too far, settles, and pops like a soap bubble, [t] from 0 to 1. [draw] is told how visible it is. */
private fun DrawScope.bubble(t: Float, at: Offset, reach: Float, popAt: Float, sparks: Int, draw: DrawScope.(Float) -> Unit) {
    if (t !in 0f..1f) return
    val grown = (t / (popAt * 0.4f)).coerceIn(0f, 1f) - 1
    val pop = ((t - popAt) / (1 - popAt)).coerceIn(0f, 1f)
    val size = (0.25f + 0.75f * (1 + 2.7f * grown * grown * grown + 1.7f * grown * grown)) * (1 + 0.5f * pop)
    withTransform({
        translate(at.x, at.y)
        scale(size, size, Offset.Zero)
    }) { draw((t / (popAt * 0.25f)).coerceIn(0f, 1f) * (1 - pop)) }
    if (pop <= 0f) return
    repeat(sparks) { i ->
        val turn = 2 * PI.toFloat() * (i + 0.3f) / sparks
        val way = Offset(cos(turn), 0.75f * sin(turn))
        val from = reach * (0.7f + 0.6f * pop)
        drawLine(CrownGold.copy(alpha = 1 - pop), at + way * from, at + way * (from + reach * 0.35f * (1 - pop)), 1.1f, StrokeCap.Round)
    }
}

/** What the big one knocks out of the bowl [since] it landed: up, down on the edge, a few bounces and away. */
private fun DrawScope.drawSpill(since: Float, bowlX: Float) {
    if (since !in 0f..2.4f) return
    val random = Random(7)
    repeat(16) { i ->
        val fromX = random.nextFloat() * 36f - 18f
        val speedX = fromX * 1.6f + random.nextFloat() * 30f - 15f
        var speedY = 50f + random.nextFloat() * 45f
        var height = 21f
        var t = since
        // Each bounce is half as fast as the last.
        for (bounce in 0..2) {
            val lands = (speedY + sqrt(speedY * speedY + 2 * GRAVITY * height)) / GRAVITY
            if (t < lands) break
            t -= lands
            speedY = (speedY + GRAVITY * 0.05f) * 0.5f
            height = 0f
        }
        val y = (height + speedY * t - GRAVITY * t * t / 2).coerceAtLeast(0f)
        val gone = ((since - 1.8f) / 0.5f).coerceIn(0f, 1f)
        if (gone < 1f) kibble(Offset(bowlX + fromX + speedX * since * 0.8f, -y - 2.4f), KIBBLE * (1 - gone), since * 400f + i * 40f, light = i % 2 == 0)
    }
}

/** A gumball machine for kibble, with a slide down to the bowl. */
private fun DrawScope.drawFeeder(sec: Float, feeding: Feeding, up: Float, wobble: Float) {
    val bulge = feeding.bulge(sec)
    val strain = if (feeding.giant != null) during(sec, 1.1f, 2.15f, 0.2f) * sin(sec * 48f) else 0f
    val squash = 0.16f * wobble
    withTransform({
        translate(FEEDER_X + 0.7f * strain, 60f * (1 - up))
        scale(1 + 0.6f * squash, 1 - squash, Offset.Zero)
    }) {
        val slide = Path().apply {
            val at = Offset(FEEDER_X, 0f)
            (SlideTop - at).let { moveTo(it.x - 3f, it.y) }
            quadraticTo((SlideBend - at).x, (SlideBend - at).y, (SlideLip - at).x, (SlideLip - at).y)
        }
        drawPath(slide, Ink, style = Stroke(8.6f, cap = StrokeCap.Round))
        drawPath(slide, CrownGold, style = Stroke(5f, cap = StrokeCap.Round))

        // The jar, and the kibble in it that shakes as some of it leaves.
        val jar = Offset(0f, -38.5f - 1.5f * bulge)
        drawCircle(Ink, 13.9f, jar)
        drawCircle(Color(0xFFD9EFFB), 12f, jar)
        val inside = Path().apply { addOval(Rect(jar, 12f)) }
        clipPath(inside) {
            Jar.forEachIndexed { i, (x, y) -> kibble(jar + Offset(x + 0.8f * bulge * sin(sec * 40f + i), y - bulge * abs(cos(sec * 33f + i))), 3.1f, i * 60f, light = i % 3 == 0) }
        }
        val shine = Path().apply { addArc(Rect(jar, 9.2f), 190f, 55f) }
        drawPath(shine, Color.White, style = Stroke(1.8f, cap = StrokeCap.Round))
        // The lid jumps when a big one gets out.
        val lid = feeding.giant?.let { 9f * during(sec, it.at, it.at + 0.5f, 0.22f) } ?: (1.6f * bulge)
        withTransform({
            translate(0f, jar.y - 11f - lid)
            rotate(lid * 2f, Offset.Zero)
        }) {
            part(OrColors.DefaultAccent) {
                moveTo(-9f, 1.5f)
                cubicTo(-8f, -4.5f, 8f, -4.5f, 9f, 1.5f)
                close()
            }
        }

        // Its belly, which is where a piece squeezes through.
        withTransform({ scale(1 + 0.13f * bulge, 1 - 0.05f * bulge, Offset(0f, 0f)) }) {
            val belly = Path().apply {
                moveTo(-9f, -28f)
                cubicTo(-10f, -20f, -17f, -14f, -15f, 1.5f)
                lineTo(15f, 1.5f)
                cubicTo(17f, -14f, 10f, -20f, 9f, -28f)
                close()
            }
            part(MachineBlue, belly)
            clipPath(belly) {
                drawOval(MachineDark, Offset(-20f, -5f), Size(40f, 12f))
                drawLine(Color.White.copy(alpha = 0.5f), Offset(-9.5f, -17f), Offset(-11.5f, -8f), 2f, StrokeCap.Round)
            }
            val crank = Offset(0f, -12f)
            drawCircle(Ink, 6.6f, crank)
            drawCircle(CrownGold, 4.9f, crank)
            val turned = feeding.pieces.fold(0f) { sum, it -> sum + ((sec - it.at + 0.2f) / 0.3f).coerceIn(0f, 1f) } * 1.4f + 0.5f
            val handle = Offset(cos(turned), sin(turned)) * 4.6f
            drawLine(Ink, crank - handle, crank + handle, 2.4f, StrokeCap.Round)
        }
        val door = SlideTop - Offset(FEEDER_X + 2.5f, 4f)
        val open = 1 + 0.35f * bulge
        drawOval(Ink, door - Offset(4.8f, 5.4f) * open, Size(9.6f, 10.8f) * open)
        drawOval(Color(0xFF3A2413), door - Offset(3f, 3.6f) * open, Size(6f, 7.2f) * open)
    }
}

/** A piece of kibble, longer than wide while it moves ([stretch]), which shows as it rolls. */
private fun DrawScope.kibble(at: Offset, size: Float, turned: Float, light: Boolean = false, stretch: Float = 0.06f) = withTransform({
    translate(at.x, at.y)
    rotate(turned, Offset.Zero)
}) {
    val half = Size(size * (1 + stretch), size * (1 - stretch))
    drawOval(Ink, Offset(-half.width - 0.9f, -half.height - 0.9f), Size(2 * half.width + 1.8f, 2 * half.height + 1.8f))
    drawOval(if (light) KibbleLight else Kibble, Offset(-half.width, -half.height), Size(2 * half.width, 2 * half.height))
    drawCircle(KibbleShine, 0.24f * size, Offset(-0.35f * half.width, -0.4f * half.height))
}

/** A few that come together roll out one by one; any more would take too long. */
internal const val MOST_SNACKS = 6
internal const val SNACK_GAP = 0.2f
private const val NEVER = 1_000f
private const val BOWL_X = -57f
private const val FEEDER_X = -104f

/** The middle of the bowl's opening. */
private const val MOUTH = -17.5f
private const val KIBBLE = 2.9f
private const val ROLL = 0.3f
private const val FALL = 0.34f
private const val GRAVITY = 190f

private val SlideTop = Offset(FEEDER_X + 11f, -25f)
private val SlideBend = Offset(FEEDER_X + 20f, -18f)
private val SlideLip = Offset(FEEDER_X + 29f, -23.5f)
private val Landing = listOf(-5f, 6f, 0f, 11f, -10f, 3f, -13f, 8f)

/** Where the numbers go up, spread out so that a stream of them stays readable. */
private val Columns = listOf(-4f, 15f, -19f, 6f, 23f, -12f)

/** Across the bowl, and how far up the heap. */
private val Heap = listOf(-17f to 0f, 17f to 0f, -12f to 0.35f, 12f to 0.35f, -6f to 0.3f, 6f to 0.3f, 0f to 0.2f, -8f to 0.85f, 8f to 0.85f, 0f to 1.25f, -4f to 0.8f, 4f to 0.75f)

/** What hangs over the rim once it runs over. */
private val Over = listOf(-19f to 3.5f, -13f to 6f, 16f to 5f, 21f to 2f, 4f to 6.8f)
private val Jar = listOf(-9f to 6f, -4f to 8f, 2f to 9f, 7f to 7f, -7f to 1f, -1f to 3f, 5f to 2f, 10f to 1.5f, -3.5f to -2.5f, 2.5f to -2.5f)
private val Heart = Path().apply {
    moveTo(0f, 3.6f)
    cubicTo(-6.5f, -1f, -3.4f, -5.2f, 0f, -2f)
    cubicTo(3.4f, -5.2f, 6.5f, -1f, 0f, 3.6f)
    close()
}
private val Kibble = Color(0xFFB0682C)
private val KibbleLight = Color(0xFFCB8440)
private val KibbleDark = Color(0xFF6E3D17)
private val KibbleShine = Color(0xFFE9B27A)
private val MachineBlue = Color(0xFF3FA7F0)
private val MachineDark = Color(0xFF2478BD)
