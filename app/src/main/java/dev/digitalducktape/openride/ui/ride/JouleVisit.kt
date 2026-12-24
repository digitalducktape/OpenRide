package dev.digitalducktape.openride.ui.ride

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.digitalducktape.openride.core.ride.Bowl
import dev.digitalducktape.openride.core.ride.Cheer
import dev.digitalducktape.openride.core.ride.JouleNews
import dev.digitalducktape.openride.ui.common.CrownGold
import dev.digitalducktape.openride.ui.designsystem.OrColors
import dev.digitalducktape.openride.ui.designsystem.OrSpacing
import dev.digitalducktape.openride.ui.designsystem.OrType
import dev.digitalducktape.openride.ui.designsystem.component.OrLabel
import dev.digitalducktape.openride.ui.designsystem.component.OrSwitch
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * What Joule is doing, one [Act] after the other. In between he sits still, and nothing is drawn again.
 *
 * @param stays whether he keeps the rider company, with every kilojoule dropping in his bowl. If not, he only shows
 *   up to cheer.
 */
class JouleStage(private val stays: Boolean = true) {
    private val clock = Animatable(0f)
    var act: Act? by mutableStateOf(null)
        private set
    val sec: Float get() = clock.value

    /** Follows the ride until cancelled. [hello] is what he says as he arrives, if anything. */
    suspend fun follow(news: Flow<JouleNews>, hello: () -> Cheer?) = try {
        coroutineScope {
            var latest: JouleNews? = null
            var cheer: JouleNews? = null
            val changed = Channel<Unit>(Channel.CONFLATED)
            launch {
                news.collect {
                    latest = it
                    if (it.cheer != null) cheer = it
                    changed.trySend(Unit)
                }
            }
            changed.receive()
            var bowl = checkNotNull(latest).bowl
            var number = 0
            if (stays) play(Act(Act.Kind.ARRIVE, bowl, bowl, hello()))
            while (true) {
                val next = cheer
                val now = checkNotNull(latest).bowl
                val snack = now.kj - bowl.kj
                if (next?.cheer != null) {
                    cheer = null
                    play(Act(Act.Kind.CHEER, bowl, next.bowl, next.cheer, number = number++))
                    // What was earned up to here went in with it.
                    bowl = next.bowl
                } else if (stays && snack > 0) {
                    play(Act(Act.Kind.SNACK, bowl, now, snack = snack))
                    bowl = now
                } else if (withTimeoutOrNull(IDLE_MS) { changed.receive() } == null && stays) {
                    play(Act(Act.Kind.BLINK, bowl, bowl))
                }
            }
        }
    } finally {
        act = null
    }

    private suspend fun play(next: Act) {
        clock.snapTo(0f)
        act = next
        clock.animateTo(next.length, tween((next.length * 1_000).toInt(), easing = LinearEasing))
        if (!stays) act = null
    }

    private companion object {
        const val IDLE_MS = 6_000L
    }
}

/**
 * Something Joule does.
 *
 * @param from his bowl as it starts, and [to] as it ends.
 * @param snack how many kilojoules drop in.
 * @param number which cheer of the ride it is: he doesn't do the same thing twice in a row.
 */
data class Act(val kind: Kind, val from: Bowl, val to: Bowl, val cheer: Cheer? = null, val snack: Int = 0, val number: Int = 0) {
    enum class Kind { ARRIVE, SNACK, BLINK, CHEER }

    val length: Float
        get() = when (kind) {
            Kind.ARRIVE -> if (cheer == null) 1.4f else 4.5f
            Kind.SNACK -> 1.9f + SNACK_GAP * (snack.coerceAtMost(MOST_SNACKS) - 1)
            Kind.BLINK -> 0.6f
            Kind.CHEER -> when (cheer?.mood) {
                Cheer.Mood.EAGER -> 5.6f
                Cheer.Mood.WILD -> 7.2f
                else -> 6.7f
            }
        }
}

/**
 * Joule himself, with the bowl that has his name on it and a machine that drops in the kibble. He pops up from behind
 * whatever is below this.
 *
 * @param narrow for the column beside a class: no machine, and the words above him.
 */
@Composable
fun Joule(stage: JouleStage, modifier: Modifier = Modifier, narrow: Boolean = false) {
    JouleScene(stage.act ?: return, stage::sec, modifier, narrow)
}

@Composable
internal fun JouleScene(act: Act, sec: () -> Float, modifier: Modifier = Modifier, narrow: Boolean = false) {
    val measurer = rememberTextMeasurer()
    val name = remember { measurer.measure("JOULE", OrType.Title.copy(fontSize = 24.sp, fontWeight = FontWeight.Black, color = Ink)) }
    val count = OrType.Title.copy(fontWeight = FontWeight.Black, color = CrownGold)
    val one = remember { measurer.measure("+1", count.copy(fontSize = 19.sp)) }
    val total = remember(act.to.kj) { measurer.measure("${act.to.kj} kJ", count.copy(fontSize = 26.sp)) }
    val feeding = remember(act, narrow) { Feeding(act, narrow) }
    val words = Modifier.graphicsLayer {
        alpha = during(sec(), 0.7f, act.length - 0.4f, 0.25f)
        translationY = (1 - alpha) * 10.dp.toPx()
    }
    if (narrow) {
        Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
            Column(words.padding(horizontal = OrSpacing.xs), horizontalAlignment = Alignment.CenterHorizontally) {
                OrLabel(act.cheer?.title.orEmpty(), style = OrType.Title.copy(fontSize = 18.sp, textAlign = TextAlign.Center), color = OrColors.OnBackground)
                Text(
                    act.cheer?.line.orEmpty(),
                    style = OrType.Body.copy(fontSize = 14.sp, lineHeight = 17.sp, textAlign = TextAlign.Center),
                    color = OrColors.OnSurfaceMuted,
                )
            }
            Canvas(Modifier.fillMaxWidth().height(168.dp).clipToBounds()) {
                val unit = size.width / 66f
                withTransform({
                    translate(size.width / 2, size.height)
                    scale(unit, unit, Offset.Zero)
                }) { drawAct(sec(), act, feeding, name, unit, narrow = true) }
            }
        }
    } else {
        Row(modifier, verticalAlignment = Alignment.CenterVertically) {
            if (act.cheer != null) {
                Column(words.padding(end = OrSpacing.sm), horizontalAlignment = Alignment.End) {
                    OrLabel(act.cheer.title, style = OrType.ScreenTitle, color = OrColors.OnBackground)
                    OrLabel(act.cheer.line, style = OrType.Body, color = OrColors.OnSurfaceMuted)
                }
            }
            Canvas(Modifier.size(width = 342.dp, height = 122.dp).clipToBounds()) {
                val unit = 2.2.dp.toPx()
                withTransform({
                    translate(size.width - 33f * unit, size.height)
                    scale(unit, unit, Offset.Zero)
                }) {
                    drawAct(sec(), act, feeding, name, unit, narrow = false)
                    drawCount(sec(), act, feeding, one, total, unit)
                }
            }
        }
    }
}

/** Sends Joule home, or back. Where the rider is when he gets on their nerves. */
@Composable
internal fun JouleSwitch(on: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        OrSwitch(checked = on, onCheckedChange = onChange, contentDescription = "Joule keeps you company on Just Rides", modifier = Modifier.alpha(0.6f))
        OrLabel("Joule", style = OrType.Body.copy(fontSize = 14.sp), color = OrColors.OnSurfaceMuted)
    }
}
