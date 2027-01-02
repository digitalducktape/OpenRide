package dev.digitalducktape.openride.ui.mockups

// THROWAWAY 1.8 design spike. Not product code; do not commit. The harder screens, in round 6's look and sizes.
import android.graphics.Bitmap
import android.graphics.Canvas as ACanvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.digitalducktape.openride.ui.designsystem.OrIcons
import dev.digitalducktape.openride.ui.designsystem.OrZoneColors
import dev.digitalducktape.openride.ui.theme.OpenRideTheme
import java.io.File
import kotlin.math.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

internal val Bold = FontWeight.Bold
internal val Hard = Color(0xFFFFCB57); internal val Rest = Color(0xFF7DEBE0); internal val Warm = Color(0xFF7FB2FF); internal val Coral = Color(0xFFFF9C8A); internal val Gold = Color(0xFFFFD36B)
internal val scrimRide = arrayOf(0f to Color(0xA6000000), .12f to Color(0x80000000), .26f to Color(0x14000000), .7f to Color(0x00000000), 1f to Color(0x73000000))
internal val scrimHome = arrayOf(0f to Color(0xC0000000), .12f to Color(0x99000000), .24f to Color(0x1F000000), .6f to Color(0x00000000), 1f to Color(0x80000000))

@Composable internal fun Back(b: Backdrop, home: Boolean = false, glow: Color? = null) { Art(b.bmp.asImageBitmap(), Modifier.fillMaxSize())
    if (glow != null) Box(Modifier.fillMaxSize().background(Brush.radialGradient(0f to glow.copy(alpha = .38f), .45f to glow.copy(alpha = .12f), 1f to Color.Transparent, center = Offset(960f, 440f), radius = 900f)))
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(*(if (home) scrimHome else scrimRide)))) }
@Composable internal fun V(v: String, u: String, c: Color = X.onSurface, size: Int = 32, m: Modifier = Modifier) = Row(m, verticalAlignment = Alignment.Bottom) { T(v, size, Bold, c); T(" $u", 18, c = X.onSurfaceVariant, m = Modifier.padding(bottom = 3.dp)) }

/** One part of a workout: minutes, effort 0 to 1, colour. */
internal class Part(val min: Float, val h: Float, val c: Color, val label: String? = null)
internal val fourByFour = listOf(Part(3.3f, .24f, Warm), Part(3.3f, .34f, Warm), Part(3.4f, .44f, Warm)) + List(4) { listOf(Part(4f, 1f, Hard, "4 min"), Part(3f, .32f, Rest, "3 min")) }.flatten() + listOf(Part(3.5f, .34f, Warm), Part(3.5f, .24f, Warm))
internal val ftpTest = listOf(Part(3f, .25f, Warm), Part(3f, .38f, Warm)) + List(3) { listOf(Part(1f, .95f, Hard), Part(1f, .30f, Rest)) }.flatten() + listOf(Part(2f, .30f, Rest), Part(20f, .86f, Lime, "20 min test"), Part(1.5f, .34f, Warm), Part(1.5f, .26f, Warm), Part(1f, .2f, Warm), Part(1f, .14f, Warm))

@Composable private fun Plan(parts: List<Part>, at: Float, m: Modifier) { val tm = rememberTextMeasurer(); val st = TextStyle(fontSize = 18.sp, fontWeight = Med, color = Color(0xFFFAF9F5))
    Canvas(m) { val g = 5f; val u = (size.width - g * (parts.size - 1)) / parts.sumOf { it.min.toDouble() }.toFloat(); var x = 0f; var t = 0f; var mark = 0f
        parts.forEach { p -> val w = p.min * u; val h = size.height * p.h; val top = size.height - h; val now = at >= t && at < t + p.min; val past = at >= t + p.min; val r = CornerRadius(8f)
            drawRoundRect(p.c.copy(alpha = if (past) .18f else .34f), Offset(x, top), Size(w, h), r)
            if (now) { val d = (at - t) / p.min * w; mark = x + d; clipRect(mark, 0f, x + w, size.height) { drawRoundRect(p.c, Offset(x, top), Size(w, h), r) } }
            if (!past && !now && p.label != null) { val l = tm.measure(p.label, st); if (l.size.width < w) drawText(l, Color(0xFFFAF9F5), Offset(x + (w - l.size.width) / 2, if (p.h > .6f) top + 8f else size.height - l.size.height - 4f)) }
            x += w + g; t += p.min }
        drawRoundRect(Color.Black, Offset(mark - 6f, 0f), Size(12f, size.height), CornerRadius(6f)); drawRoundRect(Color.White, Offset(mark - 3f, 0f), Size(6f, size.height), CornerRadius(3f)) } }

@Composable private fun Top(left: String, lc: Color, l1: String, l2: String, right: @Composable RowScope.() -> Unit, mid: @Composable () -> Unit) = Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(top = 16.dp).height(72.dp), verticalAlignment = Alignment.CenterVertically) {
    Row(Modifier.width(360.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) { T(left, 57, Bold, lc, sp = -.25f); Column { T(l1, 24, Med, X.onSurface); T(l2, 18, c = X.onSurface) } }
    Spacer(Modifier.weight(1f)); mid(); Spacer(Modifier.weight(1f)); Row(Modifier.width(360.dp), Arrangement.spacedBy(8.dp, Alignment.End), Alignment.CenterVertically, right) }
@Composable internal fun PauseEnd() { Tonal("Pause", Modifier.size(120.dp, 64.dp)); Tonal("End", Modifier.size(96.dp, 64.dp)) }
@Composable private fun Hold(a: String, w: Dp) { val x = X; Column(Modifier.size(w, 64.dp).clip(Pill).background(x.secondaryContainer), Arrangement.Center, Alignment.CenterHorizontally) { T(a, 20, Med, x.onSecondaryContainer); T("Hold", 16, c = x.onSecondaryContainer) } }

@Composable internal fun Music(m: Modifier, b: Backdrop, album: ImageBitmap, art: Dp = 104.dp, a: Dp = xl, e: Dp = md) = Glass(m, b, a, e, PaddingValues(start = 12.dp, top = 12.dp, bottom = 12.dp, end = 16.dp)) { Row(Modifier.fillMaxSize(), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) { Art(album, Modifier.size(art).clip(RoundedCornerShape(lg, sm, sm, lg)))
    Column(Modifier.weight(1f)) { T("Midnight Drive", 22, Med, X.onSurface); T("Nova Lane", 18, c = X.onSurfaceVariant); Row(Modifier.padding(top = 2.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Box(Modifier.size(52.dp), Alignment.Center) { Ic(OrIcons.SkipPrevious, 32.dp, X.onSurface) }; Box(Modifier.size(68.dp, 52.dp).background(X.secondary, Pill), Alignment.Center) { Ic(OrIcons.Pause, 32.dp, X.onSecondary) }; Box(Modifier.size(52.dp), Alignment.Center) { Ic(OrIcons.SkipNext, 32.dp, X.onSurface) } } } } }

/** Where the cadence sits against what this part asks for. */
@Composable private fun Aim(now: Int, aim: IntRange, c: Color, m: Modifier) = Canvas(m) { val lo = aim.first - 25f; val hi = aim.last + 15f
    fun px(v: Float) = size.width * ((v - lo) / (hi - lo)).coerceIn(.02f, .98f)
    val y = size.height / 2; val s = 10.dp.toPx()
    drawLine(Color.White.copy(alpha = .22f), Offset(s / 2, y), Offset(size.width - s / 2, y), s, StrokeCap.Round); drawLine(c, Offset(px(aim.first.toFloat()), y), Offset(px(aim.last.toFloat()), y), s, StrokeCap.Round); drawCircle(Color.Black, s * 1.15f, Offset(px(now.toFloat()), y)); drawCircle(Color.White, s * .95f, Offset(px(now.toFloat()), y)) }

@Composable private fun Dial(z: Zone, m: Modifier) = Canvas(m) { val st = 16.dp.toPx(); val i0 = 20.dp.toPx(); val sz = Size(size.width - 2 * i0, size.height - 2 * i0); val seg = 31f; val step = 264f / 7
    OrZoneColors.forEachIndexed { i, c -> drawArc(if (i == z.at) z.color else c.copy(alpha = .5f), 138f + i * step + (step - seg) / 2, seg, false, Offset(i0, i0), sz, style = Stroke(if (i == z.at) st * 1.5f else st * .75f, cap = StrokeCap.Round)) }
    val a = Math.toRadians((138f + z.at * step + (step - seg) / 2 + seg * z.pos).toDouble()); drawCircle(Color.White, st * .9f, Offset(center.x + sz.width / 2 * cos(a).toFloat(), center.y + sz.width / 2 * sin(a).toFloat())) }

private val LeftTop = Modifier.offset(24.dp, 104.dp).size(396.dp, 244.dp); private val LeftLow = Modifier.offset(24.dp, 356.dp).size(396.dp, 140.dp)
private val RightTop = Modifier.offset(860.dp, 104.dp).size(396.dp, 244.dp); private val RightLow = Modifier.offset(860.dp, 356.dp).size(396.dp, 140.dp); private val Round = Modifier.offset(444.dp, 104.dp).size(392.dp)
@Composable private fun Num(b: Backdrop, m: Modifier, v: String, l: String, tint: Color, c: @Composable ColumnScope.() -> Unit) = Column(m.pane(b, xl, tint = tint, amount = .08f, target = .185f).padding(horizontal = 28.dp), Arrangement.Center, Alignment.CenterHorizontally) { T(v, 115, Bold, X.onSurface, sp = -3f); T(l, 24, Med, X.onSurface); c() }

@Composable private fun Intervals(b: Backdrop, album: ImageBitmap, rest: Boolean) = Box(Modifier.fillMaxSize()) { val x = X
    val z = if (rest) Zone(0, "Zone 1 Recovery", "104", "76", "31", Color(0xFFB4C2D2), .85f) else Zone(4, "Zone 5 VO2 max", "242", "94", "48", Color(0xFFFFCB57), .5f); Back(b, glow = z.color)
    Top(if (rest) "0:03" else "2:40", if (rest) Rest else Hard, if (rest) "Recovery 1 of 4" else "Hard 1 of 4", if (rest) "then 4 min hard" else "then 3 min recovery", { PauseEnd() }) {
        if (rest) Row(Modifier.size(456.dp, 72.dp).clip(RoundedCornerShape(xl)).background(Hard).padding(horizontal = 28.dp), Arrangement.spacedBy(24.dp), Alignment.CenterVertically) { T("3", 57, Bold, Color(0xFF2A1C00)); Column { T("Hard 2 of 4", 24, Bold, Color(0xFF2A1C00)); T("Effort 8 to 9 of 10", 18, Med, Color(0xFF2A1C00)) } }
        else Glass(Modifier.size(456.dp, 72.dp), b, xl, pad = PaddingValues(horizontal = 28.dp), h = Alignment.CenterStart) { Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) { Row(verticalAlignment = Alignment.Bottom) { T("Effort ", 20, c = x.onSurface, m = Modifier.padding(bottom = 3.dp)); T("8 to 9", 32, Bold, Hard); T(" of 10", 20, c = x.onSurface, m = Modifier.padding(bottom = 3.dp)) }; Column(horizontalAlignment = Alignment.End) { T("11:20 ridden", 18, Med, x.onSurface); T("33:40 left", 18, c = x.onSurface) } } } }
    val ok = !rest; val aim = if (rest) 80..90 else 90..105; val ac = if (ok) Green else Amber
    Num(b, LeftTop, z.cad, "Cadence", z.color) { Aim(z.cad.toInt(), aim, ac, Modifier.fillMaxWidth().height(28.dp).padding(top = 4.dp)); Row(Modifier.fillMaxWidth().padding(top = 2.dp), Arrangement.SpaceBetween) { T(if (ok) "On target" else "A little faster", 20, Med, ac); T("${aim.first} to ${aim.last}", 20, c = x.onSurface) } }
    Num(b, RightTop, z.res, "Resistance", z.color) { T("avg 44   best 57", 20, c = x.onSurface, m = Modifier.padding(top = 4.dp, bottom = 26.dp)) }
    Box(Round.pane(b, 196.dp, tint = z.color, amount = .15f, target = .175f), Alignment.Center) { Dial(z, Modifier.fillMaxSize()); Column(Modifier.offset(y = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) { T(z.watts, 146, Bold, x.onSurface, sp = -5f); T("watts, ${z.watts.toInt() * 100 / 215}% of FTP", 24, c = x.onSurface); T(z.name, 24, Med, lerp(z.color, Color.White, .4f), Modifier.padding(top = 4.dp)); T("avg 168   best 290", 20, c = x.onSurface, m = Modifier.padding(top = 4.dp)) } }
    Music(LeftLow, b, album, 116.dp, xl, xl)
    Glass(RightLow, b, xl, pad = PaddingValues(horizontal = 28.dp, vertical = 16.dp)) { Column(Modifier.fillMaxSize(), Arrangement.SpaceBetween) { Row(Modifier.fillMaxWidth()) { Row(Modifier.weight(1f), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Ic(OrIcons.Heart, 26.dp, if (rest) Green else Amber); V(if (rest) "141" else "162", "bpm", if (rest) Green else Amber) }; V(if (rest) "14.6" else "21.8", "mph", m = Modifier.weight(.85f)) }; Row(Modifier.fillMaxWidth()) { V(if (rest) "5.02" else "4.10", "mi", m = Modifier.weight(1f)); V(if (rest) "152" else "131", "kJ", m = Modifier.weight(.95f)); V(if (rest) "146" else "126", "kcal") } } }
    Glass(Modifier.align(Alignment.BottomCenter).padding(horizontal = 24.dp).padding(bottom = 24.dp).fillMaxWidth().height(128.dp), b, xl, pad = PaddingValues(16.dp)) { Row(Modifier.fillMaxSize(), Arrangement.spacedBy(20.dp), Alignment.CenterVertically) { Tonal("Previous interval", Modifier.size(180.dp, 64.dp)); Plan(fourByFour, if (rest) 16.95f else 11.33f, Modifier.weight(1f).fillMaxHeight()); Tonal("Next interval", Modifier.size(160.dp, 64.dp)) } }
}

/** Pace, not zones: left of the band is under target, right of it is over. */
@Composable private fun Pace(f: Float, m: Modifier) = Canvas(m) { val st = 14.dp.toPx(); val i0 = 20.dp.toPx(); val sz = Size(size.width - 2 * i0, size.height - 2 * i0); val q = Offset(i0, i0)
    drawArc(Warm.copy(alpha = .45f), 140f, 96f, false, q, sz, style = Stroke(st, cap = StrokeCap.Round)); drawArc(Green, 246f, 48f, false, q, sz, style = Stroke(st * 1.6f, cap = StrokeCap.Round)); drawArc(Amber.copy(alpha = .5f), 304f, 96f, false, q, sz, style = Stroke(st, cap = StrokeCap.Round))
    val a = Math.toRadians((270f + 130f * f).toDouble()); drawCircle(Color.Black.copy(alpha = .6f), st * 1.25f, Offset(center.x + sz.width / 2 * cos(a).toFloat(), center.y + sz.width / 2 * sin(a).toFloat())); drawCircle(Color.White, st * 1.05f, Offset(center.x + sz.width / 2 * cos(a).toFloat(), center.y + sz.width / 2 * sin(a).toFloat())) }

@Composable private fun Ftp(b: Backdrop, album: ImageBitmap) = Box(Modifier.fillMaxSize()) { val x = X; Back(b, glow = Green)
    Top("9:50", Lime, "20 min FTP test", "Measuring now", { Hold("Pause", 120.dp); Hold("End", 96.dp) }) { Glass(Modifier.size(456.dp, 72.dp), b, xl, pad = PaddingValues(horizontal = 28.dp), h = Alignment.CenterStart) { Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) { T("Halfway", 32, Bold, x.onSurface); T("Stay locked in", 20, c = x.onSurface) } } }
    Num(b, LeftTop, "229", "Test average", Green) { T("This is what gets scored", 20, c = x.onSurface, m = Modifier.padding(top = 4.dp)) }
    Num(b, RightTop, "218", "Estimated FTP", Green) { Row(Modifier.padding(top = 4.dp)) { T("3 W up", 20, Med, Green); T(" on your 215", 20, c = x.onSurface) } }
    Box(Round.pane(b, 196.dp, tint = Green, amount = .12f, target = .175f), Alignment.Center) { Pace(.12f, Modifier.fillMaxSize()); Column(Modifier.offset(y = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) { T("232", 146, Bold, x.onSurface, sp = -5f); T("watts now", 24, c = x.onSurface); T("On pace", 24, Med, lerp(Green, Color.White, .4f), Modifier.padding(top = 4.dp)); T("target 226", 20, c = x.onSurface, m = Modifier.padding(top = 4.dp)) } }
    Music(LeftLow, b, album, 116.dp, xl, xl)
    Glass(RightLow, b, xl, pad = PaddingValues(horizontal = 24.dp, vertical = 16.dp)) { Column(Modifier.fillMaxSize(), Arrangement.SpaceBetween) { Row(Modifier.fillMaxWidth()) { V("90", "rpm", m = Modifier.weight(1f)); V("47", "%", m = Modifier.weight(.85f)); V("162", "bpm", Amber, m = Modifier.weight(1f)) }; Row(Modifier.fillMaxWidth()) { V("21.4", "mph", m = Modifier.weight(1f).wrapContentWidth(Alignment.Start, true)); V("131", "kJ", m = Modifier.weight(.85f)); V("4.10", "mi", m = Modifier.weight(1f)) } } }
    Glass(Modifier.align(Alignment.BottomCenter).padding(horizontal = 24.dp).padding(bottom = 24.dp).fillMaxWidth().height(128.dp), b, xl, pad = PaddingValues(16.dp)) { Plan(ftpTest, 24.17f, Modifier.fillMaxSize()) }
}

@Composable internal fun Go(s: String, m: Modifier) { val x = X; Row(m.clip(Pill).background(x.primary), Arrangement.Center, Alignment.CenterVertically) { Ic(OrIcons.Play, 34.dp, x.onPrimary); Spacer(Modifier.width(8.dp)); T(s, 24, Med, x.onPrimary) } }
@Composable private fun Paused(b: Backdrop, album: ImageBitmap, auto: Boolean) = Box(Modifier.fillMaxSize()) { val x = X; Back(b); Box(Modifier.fillMaxSize().background(Color(0x59000000)))
    Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(top = 16.dp).height(72.dp), verticalAlignment = Alignment.CenterVertically) { Spacer(Modifier.weight(1f)); Tonal("End", Modifier.size(96.dp, 64.dp)) }
    Column(Modifier.align(Alignment.TopCenter).offset(y = 104.dp).size(620.dp, 392.dp).pane(b, 40.dp, tint = x.surfaceContainer, amount = .30f).padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        T(if (auto) "Auto-paused" else "Paused", 32, Med, Amber); T("10:15", 115, Bold, x.onSurface, sp = -3f); T("19:45 left. Your time and numbers are safe.", 20, c = x.onSurface); Spacer(Modifier.weight(1f))
        if (auto) { T("Pedal to carry on", 32, Med, x.onSurface); Spacer(Modifier.height(20.dp)); Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Tonal("Stay paused", Modifier.size(200.dp, 64.dp)); Go("Resume", Modifier.size(200.dp, 64.dp)) } }
        else { T("You're pedaling, but this isn't being recorded", 22, Med, Amber); Spacer(Modifier.height(20.dp)); Go("Resume", Modifier.size(320.dp, 72.dp)) } }
    Row(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 24.dp).height(128.dp), Arrangement.spacedBy(8.dp)) { Music(Modifier.weight(1.05f).fillMaxHeight(), b, album)
        Glass(Modifier.weight(.95f).fillMaxHeight(), b, md) { EffortBars(Modifier.fillMaxSize(), gap = .26f, alpha = .7f) }
        @Composable fun st(v: String, u: String, l: String, c: Color = x.onSurface) = Column { V(v, u, c); T(l, 18, c = x.onSurfaceVariant, m = Modifier.padding(top = 2.dp)) }
        Glass(Modifier.weight(1.5f).fillMaxHeight(), b, md, xl, PaddingValues(horizontal = 24.dp)) { Row(Modifier.fillMaxSize(), Arrangement.SpaceBetween, Alignment.CenterVertically) { st("138", "bpm", "Zone 3", Green); st("168", "W", "Average"); st("3.25", "mi", "Distance"); st("103", "kJ", "Total") } } }
}

/** Two or three choices in one track. Every choice is the same whole pill, so nothing looks cut. */
@Composable internal fun Switch2(items: List<String>, sel: Int, h: Dp = 56.dp, pad: Dp = 22.dp) { val x = X; Row(Modifier.height(h).clip(Pill).background(x.secondaryContainer).padding(4.dp)) { items.forEachIndexed { i, s -> Box(Modifier.fillMaxHeight().clip(Pill).background(if (i == sel) x.secondary else Color.Transparent).padding(horizontal = pad), Alignment.Center) { T(s, 20, Med, if (i == sel) x.onSecondary else x.onSecondaryContainer) } } } }

@Composable private fun Side(s: String?, i: ImageVector?, m: Modifier = Modifier.size(104.dp, 56.dp), on: Boolean = false) { val x = X; val c = if (on) x.onSecondary else x.onSecondaryContainer; Row(m.clip(Pill).background(if (on) x.secondary else x.secondaryContainer), Arrangement.Center, Alignment.CenterVertically) { if (i != null) Ic(i, 26.dp, c); if (i != null && s != null) Spacer(Modifier.width(6.dp)); if (s != null) T(s, 18, Med, c) } }
/** The class picture stands in for YouTube's player. Nothing is ever drawn over it. */
@Composable internal fun Class(b: Backdrop, video: ImageBitmap, album: ImageBitmap, off: Boolean = false) = Box(Modifier.fillMaxSize()) { val x = X; Art(b.bmp.asImageBitmap(), Modifier.fillMaxSize()); Art(video, Modifier.offset(128.dp, 0.dp).size(1024.dp, 576.dp))
    Column(Modifier.size(128.dp, 576.dp).padding(start = 8.dp, top = 16.dp, bottom = 16.dp)) { T("14:46", 36, Bold, x.onSurface, sp = -.5f); T("15:14 left", 18, c = x.onSurface); Spacer(Modifier.height(24.dp))
        @Composable fun rival(n: String, v: String, d: String, c: Color, me: Boolean = false) = Row(Modifier.width(120.dp).height(if (me) 80.dp else 100.dp), Arrangement.spacedBy(6.dp)) { Canvas(Modifier.width(18.dp).fillMaxHeight()) { val q = Offset(size.width / 2, size.height / 2); drawLine(Color.White.copy(alpha = .30f), Offset(q.x, if (n == "30 min PR") q.y else 0f), Offset(q.x, if (n == "Class PR") q.y else size.height), 6f); drawCircle(Color(0xFF0B0E0C), if (me) 17f else 13f, q); drawCircle(c, if (me) 13f else 9.5f, q) }; Column(Modifier.fillMaxHeight(), Arrangement.Center) { T(n, 18, Med, if (me) c else x.onSurface); V(v, "kJ", size = 26); if (!me) T(d, 18, c = c) } }
        rival("30 min PR", "163", "3 to catch", Amber); rival("You", "160", "", Lime, true); rival("Class PR", "156", "4 ahead", Sky); Spacer(Modifier.weight(1f)); Side("Race", OrIcons.Hide) }
    Column(Modifier.align(Alignment.TopEnd).size(128.dp, 576.dp).padding(horizontal = 12.dp, vertical = 16.dp), Arrangement.spacedBy(8.dp)) { Side("Pause", null, Modifier.size(104.dp, 64.dp)); Side("End", null, Modifier.size(104.dp, 64.dp)); Spacer(Modifier.height(16.dp)); Side("Mute", OrIcons.VolumeUp); Side("Music", OrIcons.MusicNote); Side(null, OrIcons.Fullscreen) }
    Box(Modifier.align(Alignment.BottomCenter).padding(horizontal = 12.dp).padding(bottom = 8.dp).fillMaxWidth().height(84.dp).pane(b, xl, tint = x.surfaceContainer, amount = .30f, shadow = false).padding(horizontal = 24.dp)) { Row(Modifier.fillMaxSize(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        @Composable fun big(v: String, l: String, a: String, c: Color = x.onSurface) = Row(verticalAlignment = Alignment.CenterVertically) { T(v, 50, Bold, c, sp = -1f); Spacer(Modifier.width(10.dp)); Column { T(l, 18, Med, x.onSurface); T(a, 18, c = x.onSurfaceVariant) } }
        if (off) Row(Modifier.width(520.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) { Ic(OrIcons.Warning, 36.dp, Amber); Column { T("Bike sensors offline", 24, Med, Amber); T("Your ride so far is safe. Check the tablet cable.", 18, c = x.onSurface) } } else { big("88", "Cadence", "avg 79"); big("236", "Zone 5", "avg 181", Hard); big("48", "Resistance", "avg 44") }; EffortBars(Modifier.size(150.dp, 56.dp), gap = .26f, alpha = 1f, data = effort.takeLast(44)); if (off) big("--", "Heart rate", "Reconnecting", x.onSurfaceVariant) else big("158", "bpm", "Zone 4", Amber)
        Column { V(if (off) "--" else "19.2", "mph", size = 22); V("3.65", "mi", size = 22) }; Column { V("160", "kJ", size = 22); V("154", "kcal", size = 22) } } }
}
@Composable private fun Full(b: Backdrop, video: ImageBitmap) = Box(Modifier.fillMaxSize().background(Color.Black)) { Art(video, Modifier.align(Alignment.Center).size(1152.dp, 648.dp))
    Column(Modifier.align(Alignment.CenterEnd).width(64.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) { val s = Modifier.size(52.dp, 64.dp); Side(null, OrIcons.FullscreenExit, s); Side(null, OrIcons.Pause, s); Spacer(Modifier.height(24.dp)); Side(null, OrIcons.MusicNote, s, true); Side(null, OrIcons.SkipPrevious, s); Side(null, OrIcons.Play, s); Side(null, OrIcons.SkipNext, s) } }

@Composable internal fun BoxScope.Nav(b: Backdrop, sel: Int) = Glass(Modifier.align(Alignment.BottomCenter).padding(bottom = 24.dp).height(72.dp), b, 36.dp, pad = PaddingValues(8.dp)) { Row(Modifier.fillMaxHeight()) { navItems.forEachIndexed { i, (l, ic) -> val c = if (i == sel) X.onSecondary else X.onSurface; Row(Modifier.fillMaxHeight().clip(Pill).background(if (i == sel) X.secondary else Color.Transparent).padding(horizontal = 24.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Ic(ic, 26.dp, c); T(l, 18, Med, c) } } } }
@Composable internal fun Header(t: String, s: String, c: @Composable RowScope.() -> Unit) = Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(top = 16.dp).height(64.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Column(Modifier.weight(1f)) { T(t, 32, Med, X.onSurface); if (s.isNotEmpty()) T(s, 18, c = X.onSurface) }; c(); Box(Modifier.size(56.dp).background(X.primary, CircleShape), Alignment.Center) { T("E", 24, Med, X.onPrimary) } }
@Composable internal fun Crown(m: Modifier) = Canvas(m) { val w = size.width; val h = size.height; drawPath(Path().apply { moveTo(0f, h * .15f); lineTo(w * .27f, h * .55f); lineTo(w * .5f, 0f); lineTo(w * .73f, h * .55f); lineTo(w, h * .15f); lineTo(w * .88f, h); lineTo(w * .12f, h); close() }, Gold) }

@Composable private fun History(b: Backdrop) = Box(Modifier.fillMaxSize()) { val x = X; Back(b, home = true); Header("History", "Lifetime 24 rides · 11 h 32 min · 412.5 mi · 7,672 kJ") { Glass(Modifier.height(56.dp), b, xl, pad = PaddingValues(horizontal = 24.dp), h = Alignment.Center) { T("Export CSV", 18, Med, x.onSurface) } }
    Glass(Modifier.offset(24.dp, 96.dp).size(692.dp, 464.dp), b, xl, pad = PaddingValues(start = 24.dp, end = 16.dp, top = 8.dp)) { Column(Modifier.fillMaxSize()) {
        @Composable fun row(t: String, d: String, kj: String, sub: String, pr: Boolean = false, plan: Boolean = false, again: Boolean = true) = Row(Modifier.fillMaxWidth().height(89.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) { Column(Modifier.weight(1f)) { T(t, 22, Med, x.onSurface); T(d, 18, c = x.onSurfaceVariant, m = Modifier.padding(top = 2.dp)) }
            if (plan) Canvas(Modifier.size(104.dp, 36.dp)) { val g = 2f; val u = (size.width - g * (fourByFour.size - 1)) / 45f; var q = 0f; fourByFour.forEach { p -> drawRoundRect(p.c, Offset(q, size.height * (1 - p.h)), Size(p.min * u, size.height * p.h), CornerRadius(3f)); q += p.min * u + g } }
            Column(horizontalAlignment = Alignment.End) { V(kj, "kJ", size = 24); if (pr) Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) { Crown(Modifier.size(20.dp, 14.dp)); T("PR", 18, Bold, Gold) } else T(sub, 18, c = x.onSurfaceVariant) }
            if (again) Box(Modifier.size(56.dp).clip(CircleShape).background(x.secondaryContainer), Alignment.Center) { Ic(OrIcons.Play, 32.dp, x.onSecondaryContainer) } else Spacer(Modifier.width(56.dp)) }
        row("30 min climb", "Wed, Dec 30 · 30:04 · 9.4 mi", "268", "", pr = true); row("4×4 intervals", "Mon, Dec 28 · 45:00 · 14.2 mi", "412", "84 rpm", plan = true); row("Just ride", "Sat, Dec 26 · 30:00 · 9.1 mi · 30 min goal", "271", "80 rpm"); row("Circuit", "Thu, Dec 24 · 20:00 · Game", "180", "78 rpm", again = false); row("45 min endurance", "Tue, Dec 22 · 31:10 · Ended early", "245", "82 rpm") } }
    Glass(Modifier.offset(724.dp, 96.dp).size(532.dp, 176.dp), b, xl, pad = PaddingValues(start = 24.dp, end = 16.dp, top = 8.dp, bottom = 12.dp)) { Column(Modifier.fillMaxSize(), Arrangement.SpaceBetween) { Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically) { Crown(Modifier.size(24.dp, 17.dp)); Spacer(Modifier.width(10.dp)); T("Personal records", 22, Med, x.onSurface); Spacer(Modifier.weight(1f)); T("Reset PRs", 18, Med, x.onSurfaceVariant, Modifier.padding(horizontal = 8.dp)) }
        Row(Modifier.fillMaxWidth()) { for ((l, v) in listOf("20 min" to "188", "30 min" to "312", "45 min" to "412", "60+ min" to "655")) Column(Modifier.weight(1f)) { V(v, "kJ", size = 28); T(l, 18, c = x.onSurfaceVariant) } }; T("Best ride 655 kJ · Best avg 174 W · Longest 1:02:40", 18, c = x.onSurfaceVariant) } }
    Glass(Modifier.offset(724.dp, 280.dp).size(532.dp, 280.dp), b, xl, pad = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 10.dp)) { Column(Modifier.fillMaxSize()) { Row(Modifier.fillMaxWidth().height(48.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) { Box(Modifier.size(48.dp), Alignment.Center) { Ic(OrIcons.Chevron, 30.dp, x.onSurface, Modifier.rotate(180f)) }; Row(verticalAlignment = Alignment.CenterVertically) { T("December", 22, Med, x.onSurface); T("   12 rides · 3,140 kJ", 18, c = x.onSurfaceVariant) }; Box(Modifier.size(48.dp), Alignment.Center) { Ic(OrIcons.Chevron, 30.dp, x.onSurface) } }
        Row(Modifier.fillMaxWidth().height(26.dp)) { for (d in listOf("M", "T", "W", "T", "F", "S", "S")) Box(Modifier.weight(1f), Alignment.Center) { T(d, 18, c = x.onSurfaceVariant) } }; val rode = setOf(2, 5, 8, 12, 15, 18, 20, 22, 24, 26, 28, 30)
        for (w in 0..4) Row(Modifier.fillMaxWidth().weight(1f)) { for (d in 0..6) Box(Modifier.weight(1f).fillMaxHeight(), Alignment.Center) { val n = w * 7 + d; if (n in 1..31) { val on = n in rode; Box(Modifier.size(35.dp).then(if (on) Modifier.background(x.primary, CircleShape) else if (n == 31) Modifier.border(2.dp, x.primary, CircleShape) else Modifier), Alignment.Center) { T("$n", 18, if (on) Bold else FontWeight.Normal, if (on) x.onPrimary else x.onSurface) } } } } } }
    Nav(b, 3) }

@Composable private fun Settings(b: Backdrop) = Box(Modifier.fillMaxSize()) { val x = X; Back(b, home = true); Header("Settings", "") {}
    @Composable fun row(t: String, v: String, vc: Color = x.onSurfaceVariant, end: @Composable () -> Unit = { Ic(OrIcons.Chevron, 30.dp, x.onSurfaceVariant) }) = Row(Modifier.fillMaxWidth().height(76.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) { Column(Modifier.weight(1f)) { T(t, 22, Med, x.onSurface); T(v, 18, c = vc, m = Modifier.padding(top = 2.dp)) }; end() }
    @Composable fun sw(on: Boolean) = Box(Modifier.size(64.dp, 38.dp).clip(Pill).background(if (on) x.primary else x.secondaryContainer).padding(5.dp), if (on) Alignment.CenterEnd else Alignment.CenterStart) { Box(Modifier.size(28.dp).background(if (on) x.onPrimary else x.onSecondaryContainer, CircleShape)) }
    @Composable fun group(m: Modifier, c: @Composable ColumnScope.() -> Unit) = Glass(m, b, xl, pad = PaddingValues(start = 24.dp, end = 20.dp)) { Column(Modifier.fillMaxSize(), Arrangement.SpaceEvenly, content = c) }
    group(Modifier.offset(24.dp, 96.dp).size(612.dp, 272.dp)) { row("Ed", "165 lb, max heart rate 182"); row("FTP 215 W", "Zones, history and the 20 min test"); row("Heart-rate strap", "Paired", Green) }
    group(Modifier.offset(24.dp, 376.dp).size(612.dp, 184.dp)) { row("Units", "Miles and pounds, or km and kg") { Switch2(listOf("Miles", "Kilometers"), 0) }; row("Auto-pause", "Stops the clock when you stop pedaling") { sw(true) } }
    group(Modifier.offset(644.dp, 96.dp).size(612.dp, 184.dp)) { row("Class channels", "6 channels"); row("Hide class captions", "Captions are showing") { sw(false) } }
    group(Modifier.offset(644.dp, 288.dp).size(612.dp, 184.dp)) { row("Music app", "Opens from the music panel"); row("Music controls", "See and change the song while you ride") { sw(true) } }
    Glass(Modifier.offset(644.dp, 480.dp).size(612.dp, 80.dp), b, xl, pad = PaddingValues(12.dp)) { Row(Modifier.fillMaxSize(), Arrangement.spacedBy(8.dp)) { Tonal("Advanced", Modifier.weight(1f).fillMaxHeight()); Tonal("Android settings", Modifier.weight(1.3f).fillMaxHeight()); Tonal("About", Modifier.weight(.8f).fillMaxHeight()) } }
    Nav(b, 4) }

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w1280dp-h672dp-land-hdpi")
class MockRound7 {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    @Test fun round7() {
        val dir = System.getProperty("openride.snapshots"); assumeTrue(dir != null); val log = StringBuilder(); val album = shoot6("autumn", .42f, .34f, .30f, 1f, 400, 400).asImageBitmap(); val video = shoot6("desert", .02f, .18f, .9f, .9f, 1728, 972).asImageBitmap()
        @Composable fun On(n: String, x: Float, y: Float, w: Float, e: Float, dim: Boolean = false, c: @Composable (Backdrop) -> Unit) { val src = remember { shoot6(n, x, y, w, e) }; val b = remember { Backdrop(if (dim) Bitmap.createScaledBitmap(Bitmap.createScaledBitmap(src, 24, 13, true), 1920, 1008, true) else src) }; CompositionLocalProvider(LocalRoles provides remember { Roles(src, Lime) }) { c(b) } }
        val shots = listOf<Pair<String, @Composable () -> Unit>>(
            "J1-intervals-hard" to { On("pines", 0f, .05f, .85f, .75f) { Intervals(it, album, false) } }, "J2-intervals-countdown" to { On("pines", 0f, .05f, .85f, .75f) { Intervals(it, album, true) } },
            "J3-ftp-test" to { On("city", 0f, .20f, .75f, .5f) { Ftp(it, album) } }, "J4-paused" to { On("forest", 0f, .20f, .72f, .85f) { Paused(it, album, false) } }, "J5-auto-paused" to { On("forest", 0f, .20f, .72f, .85f) { Paused(it, album, true) } },
            "J6-class" to { On("forest", 0f, .20f, .72f, .45f, true) { Class(it, video, album) } }, "J7-class-full" to { On("forest", 0f, .20f, .72f, .45f, true) { Full(it, video) } },
            "J8-history" to { On("coast", .05f, .05f, .95f, .86f) { History(it) } }, "J9-settings" to { On("autumn", 0f, .12f, .85f, .88f) { Settings(it) } })
        var shot by mutableStateOf(shots.first()); worst.clear(); compose.setContent { OpenRideTheme { key(shot.first) { shot.second() } } }
        shots.forEach { shot = it; compose.waitForIdle(); val r = compose.activity.window.decorView; val b = Bitmap.createBitmap(r.width, r.height, Bitmap.Config.ARGB_8888); r.draw(ACanvas(b)); File(dir!!, "${it.first}.png").outputStream().use { o -> b.compress(Bitmap.CompressFormat.PNG, 100, o) }; log.appendLine("${it.first} lowest white-text contrast on glass ${worst.minOrNull()?.let { w -> "%.1f".format(w) } ?: "no glass"}"); worst.clear() }
        File(dir!!, "contrast.txt").writeText(log.toString())
    }
}
