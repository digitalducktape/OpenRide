package looktest

// THROWAWAY 1.8 look test: made-up numbers, no sensors, no rides, no network. Delete after the test.
import android.graphics.BitmapFactory
import android.os.Bundle
import android.util.Log
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import dev.digitalducktape.openride.ui.designsystem.OrIcons
import kotlin.math.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

class Roles(a: Long, b: Long, c: Long, d: Long, e: Long, f: Long, g: Long, h: Long, i: Long, j: Long, k: Long, l: Long) {
    val primary = Color(a); val onPrimary = Color(b); val secondary = Color(c); val onSecondary = Color(d); val secondaryContainer = Color(e); val onSecondaryContainer = Color(f)
    val tertiary = Color(g); val tertiaryContainer = Color(h); val onTertiaryContainer = Color(i); val surface = Color(j); val onSurface = Color(k); val onSurfaceVariant = Color(l)
}
class Place(val home: Int, val ride: Int, val hello: String, val roles: Roles)
private val places = listOf(
    Place(R.drawable.home_forest, R.drawable.ride_forest, "Good evening", Roles(0xFFC6F24E, 0xFF151F00, 0xFFD2E8D3, 0xFF0D1F12, 0xD1546857, 0xFFEAFFEA, 0xFFBEEAF6, 0xFFB0DCE7, 0xFF01363F, 0xFF1C211C, 0xFFFAF9F5, 0xFFE6E9E3)),
    Place(R.drawable.home_coast, R.drawable.ride_coast, "Good afternoon", Roles(0xFFC6F24E, 0xFF151F00, 0xFFCCE8EA, 0xFF051F22, 0xD14F686A, 0xFFEAFDFF, 0xFFD7E2FF, 0xFFC5D4F8, 0xFF21304C, 0xFF1A2121, 0xFFF9F9F9, 0xFFE5E9E9)),
    Place(R.drawable.home_city, R.drawable.ride_city, "Good evening", Roles(0xFFC6F24E, 0xFF151F00, 0xFFD7E3F8, 0xFF101C2B, 0xD1586475, 0xFFF8F9FF, 0xFFF3DAFF, 0xFFE6CBF2, 0xFF3B2947, 0xFF1D2024, 0xFFFAF9FB, 0xFFE7E8ED)),
    Place(R.drawable.home_pines, R.drawable.ride_pines, "Good morning", Roles(0xFFC6F24E, 0xFF151F00, 0xFFD1E5F4, 0xFF0A1E28, 0xD1536672, 0xFFF5FAFF, 0xFFE6DEFF, 0xFFD8CFF8, 0xFF322C4C, 0xFF1C2023, 0xFFFAF9FB, 0xFFE6E8EC)),
    Place(R.drawable.home_autumn, R.drawable.ride_autumn, "Good afternoon", Roles(0xFFC6F24E, 0xFF151F00, 0xFFF0E2BB, 0xFF221B04, 0xD16D6344, 0xFFFFF8EF, 0xFFC6ECCB, 0xFFB9DEBE, 0xFF173721, 0xFF221F17, 0xFFFEF8F1, 0xFFEEE7DC)),
    Place(R.drawable.home_winter, R.drawable.ride_winter, "Good morning", Roles(0xFFC6F24E, 0xFF151F00, 0xFFD4E4F6, 0xFF0D1D2A, 0xD1556574, 0xFFF7F9FF, 0xFFECDCFF, 0xFFDFCDF6, 0xFF372A4A, 0xFF1C2024, 0xFFFAF9FB, 0xFFE7E8EC)),
)
private val zoneColors = listOf(0xFF6E7B8B, 0xFF3D7BD9, 0xFF2FA8A0, 0xFF35C46A, 0xFFF2B22B, 0xFFEF7D2E, 0xFFE8442D).map { Color(it) }
private val zoneBright = listOf(0xFFB4C2D2, 0xFF7FB2FF, 0xFF7DEBE0, 0xFF6BE398, 0xFFFFCB57, 0xFFFFA25C, 0xFFFF7C66).map { Color(it) }
private val zoneNames = listOf("Zone 1 Recovery", "Zone 2 Endurance", "Zone 3 Tempo", "Zone 4 Threshold", "Zone 5 VO2 max", "Zone 6 Anaerobic", "Zone 7 Sprint")
private val limits = listOf(60, 110, 150, 180, 210, 240, 290, 340)
private fun zoneOf(w: Int) = (1..6).count { w >= limits[it] }
private val Green = Color(0xFF4CD68E); private val Amber = Color(0xFFFFC36B); private val Sky = Color(0xFF7CCBFF)
private val Med = FontWeight.Medium; private val Pill = RoundedCornerShape(50)
private val sm = 8.dp; private val md = 12.dp; private val lg = 16.dp; private val xl = 28.dp

private val LocalRoles = staticCompositionLocalOf<Roles> { error("roles") }
private val X: Roles @Composable get() = LocalRoles.current

@Composable private fun T(s: String, size: Int, w: FontWeight = FontWeight.Normal, c: Color = X.onSurface, m: Modifier = Modifier, sp: Float = 0f) =
    Text(s, m, color = c, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis, style = TextStyle(fontSize = size.sp, lineHeight = (size * 1.14f).sp, fontWeight = w, letterSpacing = sp.sp, fontFeatureSettings = "tnum"))
@Composable private fun Ic(i: ImageVector, d: Dp, c: Color = X.onSurface) = Icon(i, null, Modifier.size(d), tint = c)
@Composable private fun Glass(m: Modifier, b: Backdrop, a: Dp, e: Dp = a, pad: PaddingValues = PaddingValues(lg), h: Alignment = Alignment.TopStart, c: @Composable BoxScope.() -> Unit) = Box(m.pane(b, a, e, tint = X.surface).padding(pad), h, content = c)
@Composable private fun Modifier.photoTap(f: () -> Unit) = clickable(remember { MutableInteractionSource() }, null, onClick = f)

@Composable private fun Connected(items: List<String>, sel: Int, m: Modifier = Modifier, pick: (Int) -> Unit = {}) { val x = X; val one = sel >= 0
    Row(m.height(56.dp).then(if (one) Modifier.clip(Pill).background(x.secondaryContainer).padding(4.dp) else Modifier), Arrangement.spacedBy(if (one) 0.dp else 6.dp)) { items.forEachIndexed { i, s -> val bg by animateColorAsState(if (i == sel) x.secondary else if (one) x.secondary.copy(alpha = 0f) else x.secondaryContainer, label = "")
        Box(Modifier.weight(if (s.length > 3) 1.3f else 1f).fillMaxHeight().clip(Pill).background(bg).clickable { pick(i) }, Alignment.Center) { T(s, 20, Med, if (i == sel) x.onSecondary else x.onSecondaryContainer) } } } }
@Composable private fun Tonal(s: String, m: Modifier, f: () -> Unit = {}) { val x = X; Box(m.clip(Pill).background(x.secondaryContainer).clickable(onClick = f), Alignment.Center) { T(s, 20, Med, x.onSecondaryContainer) } }

@Composable private fun Blocks(m: Modifier, rest: Color) = Canvas(m) {
    val d = listOf(.34f to 1.1f, .54f to .9f) + List(4) { listOf(1f to 1.5f, .28f to .9f) }.flatten(); val g = 6f; val u = (size.width - g * (d.size - 1)) / d.sumOf { it.second.toDouble() }.toFloat(); var x = 0f
    d.forEachIndexed { i, (v, w) -> val bw = w * u; val bh = size.height * v; drawRoundRect(when { i == 0 -> zoneColors[1]; i == 1 -> zoneColors[2]; v == 1f -> Color(0xFFF4B942); else -> rest }, Offset(x, size.height - bh), Size(bw, bh), CornerRadius(6f)); x += bw + g }
}
@Composable private fun Cookie(m: Modifier, c: Color) = Spacer(m.drawWithCache { val p = Path(); val mid = Offset(size.width / 2, size.height / 2); for (i in 0..180) { val a = i * 2 * PI.toFloat() / 180; val r = size.minDimension / 2 * (.93f + .07f * cos(8 * a)); val q = Offset(mid.x + r * cos(a), mid.y + r * sin(a)); if (i == 0) p.moveTo(q.x, q.y) else p.lineTo(q.x, q.y) }; p.close(); onDrawBehind { drawPath(p, c) } })
@Composable private fun art(id: Int) = ImageBitmap.imageResource(id)

@Composable private fun Home(b: Backdrop, hello: String, next: () -> Unit, start: () -> Unit) = Box(Modifier.fillMaxSize().photoTap(next)) {
    val x = X; var goal by remember { mutableIntStateOf(2) }; val goals = listOf("None", "20", "30", "45", "60", "Other"); Image(remember(b) { b.bmp.asImageBitmap() }, null, Modifier.fillMaxSize())
    Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(top = 16.dp).height(64.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { T("$hello, Ed", 32, Med); T("This week 2 rides · 62 min · 18.4 mi · 541 kJ   Lifetime 412.5 mi", 18) }
        Glass(Modifier.height(56.dp), b, xl, md, PaddingValues(start = 8.dp, end = 16.dp), Alignment.Center) { Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) { Image(art(R.drawable.album), null, Modifier.size(40.dp).clip(CircleShape)); T("Midnight Drive", 18, Med); Ic(OrIcons.Pause, 28.dp); Spacer(Modifier.width(4.dp)); Ic(OrIcons.SkipNext, 28.dp) } }
        Spacer(Modifier.width(8.dp))
        Glass(Modifier.height(56.dp), b, md, xl, PaddingValues(horizontal = 20.dp), Alignment.Center) { Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) { Box(Modifier.size(9.dp).background(Green, CircleShape)); T("Bike", 18, Med); Spacer(Modifier.width(6.dp)); Ic(OrIcons.Heart, 20.dp, Color(0xFFFFB4AB)); T("72", 18, Med) } }
        Spacer(Modifier.width(8.dp)); Box(Modifier.size(56.dp).background(x.primary, CircleShape), Alignment.Center) { T("E", 24, Med, x.onPrimary) }
    }
    Glass(Modifier.padding(start = 24.dp, top = 104.dp).size(568.dp, 292.dp), b, xl, pad = PaddingValues(24.dp)) { Column(Modifier.fillMaxSize()) {
        T("Just ride", 57, Med, sp = -.25f); T("Race your 30 min PR of 312 kJ", 20, c = x.onSurfaceVariant); Spacer(Modifier.weight(1f)); Connected(goals, goal) { goal = it }; Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
            Row(Modifier.weight(1.9f).height(64.dp).clip(Pill).background(x.primary).clickable(onClick = start), Arrangement.Center, Alignment.CenterVertically) { Ic(OrIcons.Play, 32.dp, x.onPrimary); Spacer(Modifier.width(8.dp)); T(if (goal in 1..4) "Start ${goals[goal]} min ride" else "Start ride", 24, Med, x.onPrimary) }
            Tonal("Intervals", Modifier.weight(1f).height(64.dp)) } } }
    Glass(Modifier.align(Alignment.TopEnd).padding(top = 340.dp, end = 24.dp).height(56.dp), b, xl, pad = PaddingValues(horizontal = 20.dp), h = Alignment.Center) { T("Test build. Tap the photo to change it.", 18, Med) }
    Row(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 112.dp).height(140.dp), Arrangement.spacedBy(8.dp)) {
        Glass(Modifier.weight(1.62f).fillMaxHeight(), b, xl, md, PaddingValues(start = 12.dp, top = 12.dp, bottom = 12.dp, end = 16.dp)) { Row(Modifier.fillMaxSize(), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
            Image(art(R.drawable.thumb), null, Modifier.size(116.dp).clip(RoundedCornerShape(lg, sm, sm, lg))); Column(Modifier.weight(1f)) { T("30 min climb", 22, Med); T("Ride again", 18, c = x.onSurfaceVariant, m = Modifier.padding(top = 2.dp)); T("PR 268 kJ", 18, c = x.onSurfaceVariant) }
            Box(Modifier.size(56.dp).clip(CircleShape).background(x.secondary).clickable(onClick = start), Alignment.Center) { Ic(OrIcons.Play, 32.dp, x.onSecondary) } } }
        Glass(Modifier.weight(1.1f).fillMaxHeight(), b, md) { Column(Modifier.fillMaxSize()) { T("4×4 intervals", 22, Med); Spacer(Modifier.weight(1f)); Blocks(Modifier.fillMaxWidth().height(64.dp), x.onSurfaceVariant.copy(alpha = .5f)) } }
        Glass(Modifier.weight(1.2f).fillMaxHeight(), b, md) { Column(Modifier.fillMaxSize()) { T("Find a class", 22, Med); Spacer(Modifier.weight(1f)); Connected(listOf("20", "30", "45", "60+"), -1) } }
        Glass(Modifier.weight(1.05f).fillMaxHeight(), b, md, xl) { Row(Modifier.fillMaxSize(), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
            Box(Modifier.size(72.dp), Alignment.Center) { Cookie(Modifier.fillMaxSize(), x.tertiaryContainer); Ic(OrIcons.Games, 36.dp, x.onTertiaryContainer) }; Column { T("Games", 22, Med); T("Ride to play", 18, c = x.onSurfaceVariant, m = Modifier.padding(top = 2.dp)); T("Beta", 16, Med, x.tertiary) } } }
    }
    Glass(Modifier.align(Alignment.BottomCenter).padding(bottom = 24.dp).height(72.dp), b, 36.dp, pad = PaddingValues(8.dp)) { Row(Modifier.fillMaxHeight()) {
        listOf("Home" to OrIcons.Home, "Classes" to OrIcons.Classes, "Games" to OrIcons.Games, "History" to OrIcons.History, "Settings" to OrIcons.Settings).forEachIndexed { i, (l, ic) -> val c = if (i == 0) x.onSecondary else x.onSurface; Row(Modifier.fillMaxHeight().clip(Pill).background(if (i == 0) x.secondary else Color.Transparent).padding(horizontal = 24.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Ic(ic, 26.dp, c); T(l, 18, Med, c) } } } }
}

/** One made-up second of riding. */
@Immutable private data class Now(val t: Int, val watts: Int, val cad: Int, val res: Int, val kj: Float, val miles: Float, val past: List<Int>)
private fun wattsAt(t: Int) = (182 + 84 * sin(t / 13f) + 26 * sin(t / 4.1f) + 7 * sin(t * 2.3f)).roundToInt().coerceIn(62, 335)
private fun nowAt(t: Int) = wattsAt(t).let { w -> Now(t, w, (72 + w / 12), (26 + w / 9), 103f + t * .176f, 3.25f + t * .0053f, List(72) { wattsAt(t - 71 + it) }) }

@Composable private fun Ride(b: Backdrop, next: () -> Unit, end: () -> Unit) = Box(Modifier.fillMaxSize().photoTap(next)) {
    val x = X; var paused by remember { mutableStateOf(false) }; var n by remember { mutableStateOf(nowAt(615)) }; LaunchedEffect(paused) { while (!paused) { delay(1000); n = nowAt(n.t + 1) } }
    val z = zoneOf(n.watts); val zc = animateColorAsState(zoneBright[z], tween(700), label = ""); val at = animateFloatAsState(z + ((n.watts - limits[z]).toFloat() / (limits[z + 1] - limits[z])).coerceIn(.06f, .94f), tween(900, easing = FastOutSlowInEasing), label = "")
    Image(remember(b) { b.bmp.asImageBitmap() }, null, Modifier.fillMaxSize())
    Spacer(Modifier.fillMaxSize().drawWithCache { val g = Brush.radialGradient(0f to Color.White.copy(alpha = .38f), .45f to Color.White.copy(alpha = .12f), 1f to Color.Transparent, center = Offset(960f, 440f), radius = 900f); onDrawBehind { drawRect(g, colorFilter = ColorFilter.tint(zc.value, BlendMode.SrcIn)) } })
    Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(top = 16.dp).height(72.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.width(300.dp), verticalAlignment = Alignment.Bottom) { T("%d:%02d".format(n.t / 60, n.t % 60), 57, FontWeight.Bold, sp = -.25f); val l = (1800 - n.t).coerceAtLeast(0); T("  %d:%02d left".format(l / 60, l % 60), 20, m = Modifier.padding(bottom = 9.dp)) }
        Spacer(Modifier.weight(1f)); Glass(Modifier.width(580.dp).height(72.dp), b, xl, pad = PaddingValues(horizontal = 24.dp, vertical = 12.dp)) { Column {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { T("Just Ride PR  +2 kJ", 18, Med, Sky); T("30 min PR  4 kJ to catch", 18, Med, Amber) }
            val done = (n.t / 1800f).coerceIn(.05f, .9f); Canvas(Modifier.fillMaxWidth().height(28.dp).padding(top = 4.dp)) { val y = size.height / 2; val p = size.width * done; val k = Color(0xFF12161B)
                drawLine(Color.White.copy(alpha = .30f), Offset(4f, y), Offset(size.width - 4f, y), 8f, StrokeCap.Round); drawLine(x.primary, Offset(4f, y), Offset(p, y), 8f, StrokeCap.Round)
                for ((f, c) in listOf(done - .05f to Sky, done + .09f to Amber)) { drawCircle(k, 13f, Offset(size.width * f, y)); drawCircle(c, 9.5f, Offset(size.width * f, y)) }; drawCircle(k, 18f, Offset(p, y)); drawCircle(x.primary, 14f, Offset(p, y)) } } }; Spacer(Modifier.weight(1f))
        Row(Modifier.width(300.dp), Arrangement.spacedBy(8.dp, Alignment.End)) { Tonal(if (paused) "Resume" else "Pause", Modifier.size(120.dp, 64.dp)) { paused = !paused }; Tonal("End", Modifier.size(96.dp, 64.dp), end) }
    }
    @Composable fun side(v: Int, l: String, s: String, m: Modifier) = Column(m.size(288.dp, 232.dp).pane(b, xl, tint = x.surface, amount = .10f, target = .17f) { zc.value.copy(alpha = .07f) }, Arrangement.Center, Alignment.CenterHorizontally) { T("$v", 115, FontWeight.Bold, sp = -3f); T(l, 24, Med); T(s, 20, m = Modifier.padding(top = 4.dp)) }
    side(n.cad, "Cadence", "avg 81   best 98", Modifier.align(Alignment.TopStart).offset(80.dp, 184.dp)); side(n.res, "Resistance", "avg 44   best 57", Modifier.align(Alignment.TopEnd).offset((-80).dp, 184.dp))
    Box(Modifier.align(Alignment.TopCenter).offset(y = 104.dp).size(392.dp).pane(b, 196.dp, tint = x.surface, amount = .10f, target = .16f) { zc.value.copy(alpha = .10f) }, Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) { val st = 16.dp.toPx(); val i0 = 20.dp.toPx(); val sz = Size(size.width - 2 * i0, size.height - 2 * i0); val step = 264f / 7; val seg = 31f
            zoneColors.forEachIndexed { i, c -> drawArc(if (i == z) zc.value else c.copy(alpha = .5f), 138f + i * step + (step - seg) / 2, seg, false, Offset(i0, i0), sz, style = Stroke(if (i == z) st * 1.5f else st * .75f, cap = StrokeCap.Round)) }
            val k = at.value.toInt().coerceIn(0, 6); val a = Math.toRadians((138f + k * step + (step - seg) / 2 + seg * (at.value - k)).toDouble()); drawCircle(Color.White, st * .9f, Offset(center.x + sz.width / 2 * cos(a).toFloat(), center.y + sz.width / 2 * sin(a).toFloat())) }
        Column(Modifier.offset(y = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) { T("${n.watts}", 146, FontWeight.Bold, sp = -5f); T("watts", 24); T(zoneNames[z], 24, Med, lerp(zoneBright[z], Color.White, .4f), Modifier.padding(top = 4.dp)); T("avg 168   best 335", 20, m = Modifier.padding(top = 4.dp)) }
    }
    Row(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 24.dp).height(128.dp), Arrangement.spacedBy(8.dp)) {
        Glass(Modifier.weight(1.05f).fillMaxHeight(), b, xl, md, PaddingValues(start = 12.dp, top = 12.dp, bottom = 12.dp, end = 16.dp)) { Row(Modifier.fillMaxSize(), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) { Image(art(R.drawable.album), null, Modifier.size(104.dp).clip(RoundedCornerShape(lg, sm, sm, lg)))
            Column(Modifier.weight(1f)) { T("Midnight Drive", 22, Med); T("Nova Lane", 18, c = x.onSurfaceVariant); Row(Modifier.padding(top = 2.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Box(Modifier.size(52.dp), Alignment.Center) { Ic(OrIcons.SkipPrevious, 32.dp) }; Box(Modifier.size(68.dp, 52.dp).background(x.secondary, Pill), Alignment.Center) { Ic(OrIcons.Pause, 32.dp, x.onSecondary) }; Box(Modifier.size(52.dp), Alignment.Center) { Ic(OrIcons.SkipNext, 32.dp) } } } } }
        Glass(Modifier.weight(.95f).fillMaxHeight(), b, md) { Canvas(Modifier.fillMaxSize()) { val s = size.width / n.past.size; n.past.forEachIndexed { i, w -> val bh = size.height * (w / 335f).coerceIn(.08f, 1f); drawRect(zoneColors[zoneOf(w)], Offset(i * s, size.height - bh), Size(s * .74f, bh)) } } }
        @Composable fun st(v: String, u: String, l: String, c: Color = x.onSurface) = Column { Row(verticalAlignment = Alignment.Bottom) { T(v, 32, FontWeight.Bold, c); T(" $u", 18, c = x.onSurfaceVariant, m = Modifier.padding(bottom = 3.dp)) }; T(l, 18, c = x.onSurfaceVariant, m = Modifier.padding(top = 2.dp)) }
        val hr = 104 + n.watts / 5
        Glass(Modifier.weight(1.5f).fillMaxHeight(), b, md, xl, PaddingValues(horizontal = 24.dp)) { Row(Modifier.fillMaxSize(), Arrangement.SpaceBetween, Alignment.CenterVertically) { st("$hr", "bpm", if (hr > 148) "Zone 4" else "Zone 3", if (hr > 148) Amber else Green); st("%.1f".format(12 + n.watts / 27f), "mph", "Speed"); st("%.2f".format(n.miles), "mi", "Distance"); st("${n.kj.toInt()}", "kJ", "Total") } }
    }
}

class LookActivity : ComponentActivity() {
    private fun hideBars() { WindowCompat.setDecorFitsSystemWindows(window, false); WindowInsetsControllerCompat(window, window.decorView).apply { systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE; hide(WindowInsetsCompat.Type.systemBars()) } }
    override fun onWindowFocusChanged(hasFocus: Boolean) { super.onWindowFocusChanged(hasFocus); if (hasFocus) hideBars() }
    override fun onCreate(s: Bundle?) { super.onCreate(s); window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); hideBars()
        setContent { var riding by remember { mutableStateOf(false) }; var at by remember { mutableIntStateOf(0) }; val p = places[at]; val res = LocalContext.current.resources; var ready by remember { mutableStateOf<Triple<Backdrop, Boolean, Place>?>(null) }
            LaunchedEffect(riding, at) { val t = System.nanoTime(); val r = riding; val b = withContext(Dispatchers.Default) { Backdrop(BitmapFactory.decodeResource(res, if (r) p.ride else p.home, BitmapFactory.Options().apply { inScaled = false })) }; ready = Triple(b, r, p); Log.w("LookTest", "${if (r) "ride" else "home"} photo loaded and blurred in ${(System.nanoTime() - t) / 1_000_000} ms") }
            BackHandler(riding) { riding = false }; val next = { at = (at + 1) % places.size }
            MaterialTheme(darkColorScheme()) { Box(Modifier.fillMaxSize().background(Color.Black)) { ready?.let { (b, r, q) -> CompositionLocalProvider(LocalRoles provides q.roles, LocalContentColor provides q.roles.onSurface) { if (r) Ride(b, next) { riding = false } else Home(b, q.hello, next) { riding = true } } } } } } }
}
