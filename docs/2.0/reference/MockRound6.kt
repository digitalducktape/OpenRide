package dev.digitalducktape.openride.ui.mockups

// THROWAWAY 1.8 design spike. Not product code; do not commit. Material 3 roles, shapes and spacing, sized for the bike.
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas as ACanvas
import android.graphics.Paint as APaint
import androidx.activity.ComponentActivity
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.text.font.FontWeight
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

private const val PHOTOS6 = "./docs/2.0/reference/photos"
internal val Med = FontWeight.Medium

internal fun shoot6(name: String, x: Float, y: Float, wf: Float, expose: Float = 1f, outW: Int = 1920, outH: Int = 1008): Bitmap {
    val s = BitmapFactory.decodeFile("$PHOTOS6/$name.jpg"); val cw = s.width * wf; val ch = cw * outH / outW; val l = s.width * x; val t = (s.height * y).coerceAtMost(s.height - ch)
    val o = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888); val m = android.graphics.ColorMatrix().apply { setScale(expose, expose, expose, 1f) }
    ACanvas(o).drawBitmap(s, android.graphics.Rect(l.toInt(), t.toInt(), (l + cw).toInt(), (t + ch).toInt()), android.graphics.Rect(0, 0, outW, outH), APaint(APaint.FILTER_BITMAP_FLAG or APaint.ANTI_ALIAS_FLAG).apply { colorFilter = android.graphics.ColorMatrixColorFilter(m) }); return o
}

/** Android's own Material colour engine (hue, chroma, tone). */
internal object Hct {
    private val k = Class.forName("com.android.internal.graphics.cam.Cam")
    private val make = k.getMethod("getInt", Float::class.java, Float::class.java, Float::class.java)
    private val read = k.getMethod("fromInt", Int::class.java)
    fun tone(h: Float, c: Float, t: Float) = Color(make.invoke(null, h, c, t) as Int)
    fun of(argb: Int): Pair<Float, Float> { val o = read.invoke(null, argb)!!; return (k.getMethod("getHue").invoke(o) as Float) to (k.getMethod("getChroma").invoke(o) as Float) }
}

/** The Material roles these screens use, dark theme. Primary is the rider's colour; the rest comes from the photo. */
internal class Roles(photo: Bitmap, rider: Color) {
    val hue: Float
    init { val s = Bitmap.createScaledBitmap(photo, 48, 26, true); val bins = FloatArray(36); for (y in 0 until 26) for (x in 0 until 48) { val (h, c) = Hct.of(s.getPixel(x, y)); if (c > 5) bins[(h / 10).toInt() % 36] += c }
        hue = (0 until 36).maxBy { i -> bins[i] + .6f * (bins[(i + 1) % 36] + bins[(i + 35) % 36]) } * 10f + 5f }
    private val r = Hct.of(rider.toArgb())
    private fun p(t: Float) = Hct.tone(r.first, r.second, t); private fun s(t: Float) = Hct.tone(hue, 16f, t); private fun te(t: Float) = Hct.tone((hue + 60f) % 360f, 24f, t); private fun n(t: Float, c: Float = 6f) = Hct.tone(hue, c, t)
    val primary = p(90f); val onPrimary = p(10f) // the "primary fixed" pair: keeps the rider's colour bright
    val secondary = s(90f); val onSecondary = s(10f); val secondaryContainer = s(42f).copy(alpha = .82f); val onSecondaryContainer = s(98f) // lifted from 30/90 so it stands off glass
    val tertiary = te(90f); val tertiaryContainer = te(85f); val onTertiaryContainer = te(20f)
    val surfaceContainer = n(12f); val onSurface = n(98f, 3f); val onSurfaceVariant = n(92f, 5f)
}
internal val LocalRoles = staticCompositionLocalOf<Roles> { error("roles") }
internal val X: Roles @Composable get() = LocalRoles.current

// Material's shape scale: small 8, medium 12, large 16, extra large 28, full.
internal val sm = 8.dp; internal val md = 12.dp; internal val lg = 16.dp; internal val xl = 28.dp

/** Choices in one track: the chosen one is a whole pill. With nothing to choose ([sel] -1) each is its own button. */
@Composable internal fun Connected(items: List<String>, sel: Int, m: Modifier = Modifier, h: Dp = 56.dp) { val x = X; val one = sel >= 0
    Row(m.height(h).then(if (one) Modifier.clip(Pill).background(x.secondaryContainer).padding(4.dp) else Modifier), Arrangement.spacedBy(if (one) 0.dp else 6.dp)) { items.forEachIndexed { i, s ->
        Box(Modifier.weight(if (s.length > 3) 1.3f else 1f).fillMaxHeight().clip(Pill).background(if (i == sel) x.secondary else if (one) Color.Transparent else x.secondaryContainer), Alignment.Center) { T(s, 20, Med, if (i == sel) x.onSecondary else x.onSecondaryContainer) } } } }
@Composable internal fun Tonal(s: String, m: Modifier) { val x = X; Box(m.clip(Pill).background(x.secondaryContainer), Alignment.Center) { T(s, 20, Med, x.onSecondaryContainer) } }
@Composable internal fun TonalIcon(i: ImageVector, d: Dp = 56.dp) { val x = X; Box(Modifier.size(d).background(x.secondary, CircleShape), Alignment.Center) { Ic(i, 32.dp, x.onSecondary) } }
@Composable internal fun Glass(m: Modifier, b: Backdrop, a: Dp, e: Dp = a, pad: PaddingValues = PaddingValues(lg), h: Alignment = Alignment.TopStart, c: @Composable BoxScope.() -> Unit) = Box(m.pane(b, a, e, e, a, tint = X.surfaceContainer, amount = .30f).padding(pad), h, content = c)

@Composable private fun Blocks6(m: Modifier, rest: Color) = Canvas(m) {
    val d = listOf(.34f to 1.1f, .54f to .9f) + List(4) { listOf(1f to 1.5f, .28f to .9f) }.flatten(); val g = 6f; val u = (size.width - g * (d.size - 1)) / d.sumOf { it.second.toDouble() }.toFloat(); var x = 0f
    d.forEachIndexed { i, (v, w) -> val bw = w * u; val bh = size.height * v; drawRoundRect(when { i == 0 -> OrZoneColors[1]; i == 1 -> OrZoneColors[2]; v == 1f -> Color(0xFFF4B942); else -> rest }, Offset(x, size.height - bh), Size(bw, bh), androidx.compose.ui.geometry.CornerRadius(6f)); x += bw + g }
}
@Composable private fun Cookie6(m: Modifier, c: Color) = Canvas(m) { val p = Path(); for (i in 0..180) { val a = i * 2 * PI.toFloat() / 180; val r = size.minDimension / 2 * (.93f + .07f * cos(8 * a)); val q = Offset(center.x + r * cos(a), center.y + r * sin(a)); if (i == 0) p.moveTo(q.x, q.y) else p.lineTo(q.x, q.y) }; p.close(); drawPath(p, c) }

@Composable internal fun Home6(b: Backdrop, hello: String, album: ImageBitmap, thumb: ImageBitmap, bike: String = "Bike", bikeC: Color = Green, hr: String = "72", over: @Composable BoxScope.() -> Unit = {}) = Box(Modifier.fillMaxSize()) {
    val x = X; Art(b.bmp.asImageBitmap(), Modifier.fillMaxSize())
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0xC0000000), .12f to Color(0x99000000), .24f to Color(0x1F000000), .6f to Color(0x00000000), 1f to Color(0x80000000))))
    Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(top = 16.dp).height(64.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { T("$hello, Ed", 32, Med, x.onSurface); T("This week 2 rides · 62 min · 18.4 mi · 541 kJ   Lifetime 412.5 mi", 18, c = x.onSurface) }
        Glass(Modifier.height(56.dp), b, xl, md, PaddingValues(start = 8.dp, end = 16.dp), Alignment.Center) { Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) { Art(album, Modifier.size(40.dp).clip(CircleShape)); T("Midnight Drive", 18, Med, x.onSurface); Ic(OrIcons.Pause, 28.dp, x.onSurface); Spacer(Modifier.width(4.dp)); Ic(OrIcons.SkipNext, 28.dp, x.onSurface) } }
        Spacer(Modifier.width(8.dp))
        Glass(Modifier.height(56.dp), b, md, xl, PaddingValues(horizontal = 20.dp), Alignment.Center) { Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) { Box(Modifier.size(9.dp).background(bikeC, CircleShape)); T(bike, 18, Med, if (bikeC == Green) x.onSurface else bikeC); Spacer(Modifier.width(6.dp)); Ic(OrIcons.Heart, 20.dp, if (hr == "72") Color(0xFFFFB4AB) else x.onSurfaceVariant.copy(alpha = .6f)); T(hr, 18, Med, if (hr == "72") x.onSurface else x.onSurfaceVariant) } }
        Spacer(Modifier.width(8.dp)); Box(Modifier.size(56.dp).background(x.primary, CircleShape), Alignment.Center) { T("E", 24, Med, x.onPrimary) }
    }
    Glass(Modifier.padding(start = 24.dp, top = 104.dp).size(568.dp, 292.dp), b, xl, pad = PaddingValues(24.dp)) { Column(Modifier.fillMaxSize()) {
        T("Just ride", 57, Med, x.onSurface, sp = -.25f); T("Race your 30 min PR of 312 kJ", 20, c = x.onSurfaceVariant); Spacer(Modifier.weight(1f))
        Connected(listOf("None", "20", "30", "45", "60", "Other"), 2); Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
            Row(Modifier.weight(1.9f).height(64.dp).clip(Pill).background(x.primary), Arrangement.Center, Alignment.CenterVertically) { Ic(OrIcons.Play, 32.dp, x.onPrimary); Spacer(Modifier.width(8.dp)); T("Start 30 min ride", 24, Med, x.onPrimary) }
            Tonal("Intervals", Modifier.weight(1f).height(64.dp))
        } } }
    Row(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 112.dp).height(140.dp), Arrangement.spacedBy(8.dp)) {
        Glass(Modifier.weight(1.62f).fillMaxHeight(), b, xl, md, PaddingValues(start = 12.dp, top = 12.dp, bottom = 12.dp, end = 16.dp)) { Row(Modifier.fillMaxSize(), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
            Art(thumb, Modifier.width(116.dp).fillMaxHeight().clip(RoundedCornerShape(lg, sm, sm, lg))); Column(Modifier.weight(1f)) { T("30 min climb", 22, Med, x.onSurface); T("Ride again", 18, c = x.onSurfaceVariant, m = Modifier.padding(top = 2.dp)); T("PR 268 kJ", 18, c = x.onSurfaceVariant) }; TonalIcon(OrIcons.Play) } }
        Glass(Modifier.weight(1.1f).fillMaxHeight(), b, md) { Column(Modifier.fillMaxSize()) { T("4×4 intervals", 22, Med, x.onSurface); Spacer(Modifier.weight(1f)); Blocks6(Modifier.fillMaxWidth().height(64.dp), x.onSurfaceVariant.copy(alpha = .5f)) } }
        Glass(Modifier.weight(1.2f).fillMaxHeight(), b, md) { Column(Modifier.fillMaxSize()) { T("Find a class", 22, Med, x.onSurface); Spacer(Modifier.weight(1f)); Connected(listOf("20", "30", "45", "60+"), -1) } }
        Glass(Modifier.weight(1.05f).fillMaxHeight(), b, md, xl) { Row(Modifier.fillMaxSize(), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
            Box(Modifier.size(72.dp), Alignment.Center) { Cookie6(Modifier.fillMaxSize(), x.tertiaryContainer); Ic(OrIcons.Games, 36.dp, x.onTertiaryContainer) }; Column { T("Games", 22, Med, x.onSurface); T("Ride to play", 18, c = x.onSurfaceVariant, m = Modifier.padding(top = 2.dp)); T("Beta", 16, Med, x.tertiary) } } }
    }
    Glass(Modifier.align(Alignment.BottomCenter).padding(bottom = 24.dp).height(72.dp), b, 36.dp, pad = PaddingValues(8.dp)) { Row(Modifier.fillMaxHeight()) {
        navItems.forEachIndexed { i, (l, ic) -> val c = if (i == 0) x.onSecondary else x.onSurface; Row(Modifier.fillMaxHeight().clip(Pill).background(if (i == 0) x.secondary else Color.Transparent).padding(horizontal = 24.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Ic(ic, 26.dp, c); T(l, 18, Med, c) } } } }
    over()
}

@Composable private fun Dial6(z: Zone, m: Modifier) = Canvas(m) {
    val st = 16.dp.toPx(); val i0 = 20.dp.toPx(); val sz = Size(size.width - 2 * i0, size.height - 2 * i0); val seg = 31f; val step = 264f / 7
    OrZoneColors.forEachIndexed { i, c -> drawArc(if (i == z.at) z.color else c.copy(alpha = .5f), 138f + i * step + (step - seg) / 2, seg, false, Offset(i0, i0), sz, style = Stroke(if (i == z.at) st * 1.5f else st * .75f, cap = StrokeCap.Round)) }
    rotate(138f + z.at * step + (step - seg) / 2 + seg * z.pos, center) { drawCircle(Color.White, st * .9f, Offset(center.x + sz.width / 2, center.y)) }
}

/** The race, as first drawn: one line, a small dot for each rival and a bigger one for the rider. */
@Composable private fun Race6(m: Modifier) = Column(m) { val x = X
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { T("Just Ride PR  +2 kJ", 18, Med, Sky); Spacer(Modifier.weight(1f)); T("30 min PR  4 kJ to catch", 18, Med, Amber); Spacer(Modifier.width(12.dp)); Ic(OrIcons.Hide, 22.dp, x.onSurfaceVariant) }
    Canvas(Modifier.fillMaxWidth().height(28.dp).padding(top = 4.dp)) { val y = size.height / 2; val at = size.width * .52f
        drawLine(Color.White.copy(alpha = .30f), Offset(4f, y), Offset(size.width - 4f, y), 8f, StrokeCap.Round); drawLine(x.primary, Offset(4f, y), Offset(at, y), 8f, StrokeCap.Round)
        for ((f, c) in listOf(.44f to Sky, .66f to Amber)) { drawCircle(Color(0xFF12161B), 13f, Offset(size.width * f, y)); drawCircle(c, 9.5f, Offset(size.width * f, y)) }
        drawCircle(Color(0xFF12161B), 18f, Offset(at, y)); drawCircle(x.primary, 14f, Offset(at, y)) }
}

@Composable private fun Ride6(b: Backdrop, album: ImageBitmap, z: Zone, hr: String, hz: String, hc: Color, data: List<Float>) = Box(Modifier.fillMaxSize()) {
    val x = X; Art(b.bmp.asImageBitmap(), Modifier.fillMaxSize())
    Box(Modifier.fillMaxSize().background(Brush.radialGradient(0f to z.color.copy(alpha = .38f), .45f to z.color.copy(alpha = .12f), 1f to Color.Transparent, center = Offset(960f, 440f), radius = 900f)))
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0xA6000000), .12f to Color(0x80000000), .26f to Color(0x14000000), .7f to Color(0x00000000), 1f to Color(0x73000000))))
    Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(top = 16.dp).height(72.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.width(300.dp), verticalAlignment = Alignment.Bottom) { T("10:15", 57, FontWeight.Bold, x.onSurface, sp = -.25f); T("  19:45 left", 20, c = x.onSurface, m = Modifier.padding(bottom = 9.dp)) }
        Spacer(Modifier.weight(1f)); Glass(Modifier.width(580.dp).height(72.dp), b, xl, pad = PaddingValues(horizontal = 24.dp, vertical = 12.dp)) { Race6(Modifier.fillMaxWidth()) }; Spacer(Modifier.weight(1f))
        Row(Modifier.width(300.dp), Arrangement.spacedBy(8.dp, Alignment.End)) { Tonal("Pause", Modifier.size(120.dp, 64.dp)); Tonal("End", Modifier.size(96.dp, 64.dp)) }
    }
    @Composable fun side(v: String, l: String, s: String, m: Modifier) = Column(m.size(288.dp, 232.dp).pane(b, xl, tint = z.color, amount = .08f, target = .185f), Arrangement.Center, Alignment.CenterHorizontally) { T(v, 115, FontWeight.Bold, x.onSurface, sp = -3f); T(l, 24, Med, x.onSurface); T(s, 20, c = x.onSurface, m = Modifier.padding(top = 4.dp)) }
    side(z.cad, "Cadence", "avg 81   best 98", Modifier.align(Alignment.TopStart).offset(80.dp, 184.dp)); side(z.res, "Resistance", "avg 44   best 57", Modifier.align(Alignment.TopEnd).offset((-80).dp, 184.dp))
    Box(Modifier.align(Alignment.TopCenter).offset(y = 104.dp).size(392.dp).pane(b, 196.dp, tint = z.color, amount = .15f, target = .175f), Alignment.Center) {
        Dial6(z, Modifier.fillMaxSize()); Column(Modifier.offset(y = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) { T(z.watts, 146, FontWeight.Bold, x.onSurface, sp = -5f); T("watts, ${z.watts.toInt() * 100 / 215}% of FTP", 24, c = x.onSurface); T(z.name, 24, Med, lerp(z.color, Color.White, .4f), Modifier.padding(top = 4.dp)); T("avg 168   best 290", 20, c = x.onSurface, m = Modifier.padding(top = 4.dp)) }
    }
    Row(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 24.dp).height(128.dp), Arrangement.spacedBy(8.dp)) {
        Glass(Modifier.weight(1.05f).fillMaxHeight(), b, xl, md, PaddingValues(start = 12.dp, top = 12.dp, bottom = 12.dp, end = 16.dp)) { Row(Modifier.fillMaxSize(), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) { Art(album, Modifier.size(104.dp).clip(RoundedCornerShape(lg, sm, sm, lg)))
            Column(Modifier.weight(1f)) { Row(verticalAlignment = Alignment.Bottom) { T("Midnight Drive", 22, Med, x.onSurface) }; T("Nova Lane", 18, c = x.onSurfaceVariant); Row(Modifier.padding(top = 2.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Box(Modifier.size(52.dp), Alignment.Center) { Ic(OrIcons.SkipPrevious, 32.dp, x.onSurface) }; Box(Modifier.size(68.dp, 52.dp).background(x.secondary, Pill), Alignment.Center) { Ic(OrIcons.Pause, 32.dp, x.onSecondary) }; Box(Modifier.size(52.dp), Alignment.Center) { Ic(OrIcons.SkipNext, 32.dp, x.onSurface) } } } } }
        Glass(Modifier.weight(.95f).fillMaxHeight(), b, md) { EffortBars(Modifier.fillMaxSize(), gap = .26f, alpha = 1f, data = data) }
        @Composable fun st(v: String, u: String, l: String, c: Color = x.onSurface) = Column { Row(verticalAlignment = Alignment.Bottom) { T(v, 32, FontWeight.Bold, c); T(" $u", 18, c = x.onSurfaceVariant, m = Modifier.padding(bottom = 3.dp)) }; T(l, 18, c = x.onSurfaceVariant, m = Modifier.padding(top = 2.dp)) }
        Glass(Modifier.weight(1.5f).fillMaxHeight(), b, md, xl, PaddingValues(horizontal = 24.dp)) { Row(Modifier.fillMaxSize(), Arrangement.SpaceBetween, Alignment.CenterVertically) { st(hr, "bpm", hz, hc); st("19.2", "mph", "Speed"); st("3.25", "mi", "Distance"); st("103", "kJ", "Total") } }
    }
}

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w1280dp-h672dp-land-hdpi")
class MockRound6 {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun con(a: Color, b: Color): Float { val hi = max(a.luminance(), b.luminance()); val lo = min(a.luminance(), b.luminance()); return (hi + .05f) / (lo + .05f) }

    private fun bake(src: Bitmap, ride: Boolean): Bitmap { val o = src.copy(Bitmap.Config.ARGB_8888, true); val p = APaint(); val st = if (ride) floatArrayOf(0f, .22f, .7f, 1f) else floatArrayOf(0f, .19f, .6f, 1f); val cs = if (ride) intArrayOf(0x99000000.toInt(), 0x14000000, 0, 0x73000000) else intArrayOf(0xB3000000.toInt(), 0x1F000000, 0, 0x80000000.toInt())
        p.shader = android.graphics.LinearGradient(0f, 0f, 0f, 1008f, cs, st, android.graphics.Shader.TileMode.CLAMP); p.isDither = true; ACanvas(o).drawRect(0f, 0f, 1920f, 1008f, p); return o }

    @Test fun assets() {
        val out = File(System.getProperty("openride.snapshots")!!); val sb = StringBuilder()
        fun save(b: Bitmap, n: String) = File(out, "$n.jpg").outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        val all = listOf(Triple("forest", "Good evening", floatArrayOf(0f, .20f, .72f, 1.1f, .85f)), Triple("coast", "Good afternoon", floatArrayOf(.05f, .05f, .95f, .86f, .6f)), Triple("city", "Good evening", floatArrayOf(0f, .20f, .75f, .85f, .5f)), Triple("pines", "Good morning", floatArrayOf(0f, .05f, .85f, .95f, .75f)), Triple("autumn", "Good afternoon", floatArrayOf(0f, .12f, .85f, .88f, .7f)), Triple("winter", "Good morning", floatArrayOf(0f, .15f, .95f, .72f, .55f)))
        fun h(c: Color) = "0x" + Integer.toHexString(c.toArgb()).uppercase()
        for ((n, g, v) in all) { val b = shoot6(n, v[0], v[1], v[2], v[3]); save(bake(b, false), "home_$n"); save(bake(shoot6(n, v[0], v[1], v[2], v[4]), true), "ride_$n"); val x = Roles(b, Lime)
            sb.appendLine("    Place(R.drawable.home_$n, R.drawable.ride_$n, \"$g\", Roles(${listOf(x.primary, x.onPrimary, x.secondary, x.onSecondary, x.secondaryContainer, x.onSecondaryContainer, x.tertiary, x.tertiaryContainer, x.onTertiaryContainer, x.surfaceContainer, x.onSurface, x.onSurfaceVariant).joinToString { h(it) }})),") }
        save(shoot6("autumn", .42f, .34f, .30f, 1f, 200, 200), "album"); save(shoot6("desert", .15f, .40f, .42f, .95f, 240, 240), "thumb"); File(out, "roles.txt").writeText(sb.toString())
    }

    @Test fun round6() {
        val dir = System.getProperty("openride.snapshots"); assumeTrue(dir != null); val log = StringBuilder()
        val (bh, bc) = Hct.of(0xFF6750A4.toInt()); log.appendLine("baseline check: primary T80 ${Integer.toHexString(Hct.tone(bh, bc, 80f).toArgb())} (published d0bcff), secondaryContainer T30 ${Integer.toHexString(Hct.tone(bh, 16f, 30f).toArgb())} (published 4a4458), surfaceContainer T12 ${Integer.toHexString(Hct.tone(bh, 6f, 12f).toArgb())} (published 211f26)")
        val album = shoot6("autumn", .42f, .34f, .30f, 1f, 400, 400).asImageBitmap(); val thumb = shoot6("desert", .15f, .40f, .42f, .95f, 420, 420).asImageBitmap()
        val homes = listOf(Triple("forest", "Good evening", floatArrayOf(0f, .20f, .72f, 1.1f)), Triple("coast", "Good afternoon", floatArrayOf(.05f, .05f, .95f, .86f)), Triple("city", "Good evening", floatArrayOf(0f, .20f, .75f, .85f)), Triple("pines", "Good morning", floatArrayOf(0f, .05f, .85f, .95f)), Triple("autumn", "Good afternoon", floatArrayOf(0f, .12f, .85f, .88f)), Triple("winter", "Good morning", floatArrayOf(0f, .15f, .95f, .72f)))
        val hard = effort.dropLast(9) + listOf(186f, 198f, 214f, 228f, 240f, 252f, 262f, 268f, 271f)
        fun bd(n: String, e: Float? = null) = homes.first { it.first == n }.third.let { Backdrop(shoot6(n, it[0], it[1], it[2], e ?: it[3])) }
        @Composable fun Themed(n: String, e: Float? = null, c: @Composable (Backdrop) -> Unit) { val b = remember { bd(n, e) }; val x = remember { Roles(b.bmp, Lime) }; CompositionLocalProvider(LocalRoles provides x) { c(b) }
            SideEffect { if (log.none { it == '#' } || !log.contains("# $n ")) log.appendLine("# $n hue ${x.hue.toInt()} start ${"%.1f".format(con(x.primary, x.onPrimary))} tonal ${"%.1f".format(con(x.secondaryContainer, x.onSecondaryContainer))} chosen ${"%.1f".format(con(x.secondary, x.onSecondary))} tertiary ${"%.1f".format(con(x.tertiaryContainer, x.onTertiaryContainer))} onSurface/white ${"%.2f".format((x.onSurface.luminance() + .05f) / 1.05f)} variant/white ${"%.2f".format((x.onSurfaceVariant.luminance() + .05f) / 1.05f)}") } }
        val shots = homes.map { (n, g, _) -> "H-home-$n" to @Composable { Themed(n) { Home6(it, g, album, thumb) } } } + listOf(
            "H-ride-forest" to @Composable { Themed("forest", .85f) { Ride6(it, album, Zone(2, "Zone 3 Tempo", "179", "84", "47", Color(0xFF7DEBE0), .53f), "138", "Zone 3", Green, effort) } },
            "H-ride-city" to @Composable { Themed("city", .5f) { Ride6(it, album, Zone(5, "Zone 6 Anaerobic", "271", "96", "55", Color(0xFFFFA25C), .2f), "158", "Zone 4", Amber, hard) } })
        var shot by mutableStateOf(shots.first())
        compose.setContent { OpenRideTheme { key(shot.first) { shot.second() } } }
        shots.forEach { shot = it; compose.waitForIdle(); val r = compose.activity.window.decorView; val b = Bitmap.createBitmap(r.width, r.height, Bitmap.Config.ARGB_8888); r.draw(ACanvas(b)); File(dir!!, "${it.first}.png").apply { parentFile?.mkdirs() }.outputStream().use { o -> b.compress(Bitmap.CompressFormat.PNG, 100, o) }; if ("ride" in it.first) { val c = it.first.endsWith("city")
            fun local(n: String, col: Color, x0: Int, x1: Int, ys: List<IntRange>) { var hi = 0f; for (q in ys) for (y in q) for (px in x0..x1) hi = max(hi, Color(b.getPixel(px, y)).luminance()); log.appendLine("  $n ${"%.1f".format((col.luminance() + .05f) / (hi + .05f))}") }
            local("zone name", lerp(if (c) Color(0xFFFFA25C) else Color(0xFF7DEBE0), Color.White, .4f), 830, 1090, listOf(560..566, 612..616)); local("race left", Color(0xFFF7F9FA), 590, 880, listOf(40..46, 78..82)); local("race right", Color(0xFFF7F9FA), 1050, 1300, listOf(40..46, 78..82)); local("heart rate", if (c) Amber else Green, 1140, 1220, listOf(820..834)) }
            log.appendLine("${it.first} panes ${worst.size} lowest white-text contrast ${"%.1f".format(worst.min())}"); worst.clear() }
        File(dir!!, "contrast.txt").writeText(log.toString())
    }
}
