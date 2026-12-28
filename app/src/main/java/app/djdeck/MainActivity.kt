package app.djdeck

import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.view.HapticFeedbackConstants
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.shape.RoundedCornerShape
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlin.math.ceil
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.min

private val Amber = Color(0xFFFFB020)
private val Cyan = Color(0xFF38C6F4)
private val loader = CoroutineScope(SupervisorJob())

class MainActivity : ComponentActivity() {
    private lateinit var engine: Engine
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        engine = Engine(applicationContext)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
        setContent { Desk(engine) }
    }
    override fun onStart() { super.onStart(); engine.start() }
    // выбор файла тоже вызывает onStop, поэтому играющую деку не трогаем
    override fun onStop() { if (!engine.a.playing && !engine.b.playing) engine.stop(); super.onStop() }
    override fun onDestroy() { engine.stop(); super.onDestroy() }
}

private val Grey = Color(0xFF4A505B)
private val Panel = Color(0xFF1E2127)

@Composable
private fun Desk(e: Engine) {
    val frame = remember { mutableLongStateOf(0L) }
    var sampler by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { while (true) withFrameNanos { frame.longValue = it } }
    Box(Modifier.fillMaxSize().background(Color(0xFF101216)).safeDrawingPadding().padding(6.dp)) {
        if (sampler) SamplerView(e) { sampler = false }
        else Column {
            Wave(e.a, Amber, frame)
            Wave(e.b, Cyan, frame)
            Row(Modifier.weight(1f).padding(top = 4.dp)) {
                DeckView(e.a, e.b, Amber, frame, false, Modifier.weight(1f))
                Column(Modifier.width(220.dp).fillMaxHeight().padding(horizontal = 8.dp)
                    .background(Panel, RoundedCornerShape(12.dp)).padding(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    BigKey("СЭМПЛЕР", Grey, false, Modifier.fillMaxWidth().height(40.dp), {}) { sampler = true }
                    Row(Modifier.weight(1f)) {
                        Fader(true, Amber, frame, Modifier.weight(1f).fillMaxHeight(), { e.a.volume }, 1f) { e.a.volume = it }
                        Meter(e.a, frame)
                        Spacer(Modifier.width(4.dp))
                        Meter(e.b, frame)
                        Fader(true, Cyan, frame, Modifier.weight(1f).fillMaxHeight(), { e.b.volume }, 1f) { e.b.volume = it }
                    }
                    BigKey("БАС  А ⇄ Б", Color.White, false, Modifier.fillMaxWidth().height(48.dp), {
                        val toB = e.b.tone.low < 0.1f
                        e.a.tone.low = if (toB) 0f else 0.5f
                        e.b.tone.low = if (toB) 0.5f else 0f
                    })
                    Fader(false, Color.White, frame, Modifier.fillMaxWidth().height(60.dp), { e.cross }, 0f, true) { e.cross = it }
                }
                DeckView(e.b, e.a, Cyan, frame, true, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun Meter(d: Deck, frame: LongState) {
    Canvas(Modifier.width(8.dp).fillMaxHeight()) {
        frame.longValue
        val h = size.height / 16
        for (i in 0 until 16) {
            val c = if (i > 13) Color.Red else if (i > 10) Amber else Color(0xFF5FD17A)
            drawRect(c.copy(alpha = if (d.level * 16 > i) 1f else 0.15f), Offset(0f, size.height - (i + 1) * h), Size(size.width, h - 2f))
        }
    }
}

/** Волна трека: ведя по ней пальцем, ищут точное место. */
@Composable
private fun Wave(d: Deck, color: Color, frame: LongState) {
    Canvas(Modifier.fillMaxWidth().height(30.dp).padding(vertical = 1.dp)
        .pointerInput(d) { detectHorizontalDragGestures { ch, dx -> d.shift(-dx.toDouble() / size.width * 8.0 * d.rate); ch.consume() } }) {
        frame.longValue
        drawRect(Panel)
        val t = d.track ?: return@Canvas
        val wave = t.wave
        val span = 8.0 * d.rate
        val from = d.pos / t.sr - span / 2
        for (i in 0 until 240) {
            val time = from + span * i / 240
            if (time < 0) continue
            val h = (wave.getOrNull((time * 100).toInt()) ?: continue) * size.height / 2 + 1
            val x = size.width * i / 240
            drawLine(color, Offset(x, center.y - h), Offset(x, center.y + h), 4f)
        }
        if (t.bpm > 0) {
            val beat = 60 / t.bpm
            var s = t.beat0 + ceil((from - t.beat0) / beat) * beat
            while (s < from + span) {
                val x = ((s - from) / span * size.width).toFloat()
                drawLine(Color.White.copy(alpha = 0.5f), Offset(x, 0f), Offset(x, size.height), 2f)
                s += beat
            }
        }
        drawLine(Color.White, Offset(center.x, 0f), Offset(center.x, size.height), 5f)
    }
}

@Composable
private fun DeckView(d: Deck, other: Deck, color: Color, frame: LongState, mirrored: Boolean, modifier: Modifier) {
    val ctx = LocalContext.current
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) d.load(ctx.applicationContext, loader, uri, title(ctx, uri))
    }
    var eq by remember { mutableStateOf(false) }
    val playing by remember { derivedStateOf { frame.longValue; d.playing } }
    val rate by remember { derivedStateOf { frame.longValue; d.rate } }
    val bpm by remember { derivedStateOf { frame.longValue; d.track?.bpm ?: 0.0 } }
    val ears by remember { derivedStateOf { frame.longValue; d.ears } }
    val pitch: @Composable () -> Unit = {
        Column(Modifier.width(52.dp).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(String.format(Locale("ru"), "%+.1f%%", (rate - 1) * 100), color = color, fontSize = 12.sp,
                modifier = Modifier.clickable { d.rate = 1f }.padding(vertical = 6.dp))
            Fader(true, color, frame, Modifier.weight(1f).fillMaxWidth(), { (d.rate - 1f) / 0.16f + 0.5f }, 0.4f, true) {
                d.rate = 1f + (it - 0.5f) * 0.16f
            }
        }
    }
    Column(modifier.fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.height(40.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text((if (bpm > 0) String.format(Locale("ru"), "%.1f  ", bpm * rate) else "") + d.name, color = Color.White,
                fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).clickable { pick.launch(arrayOf("audio/*")) })
            BigKey("СИНХР", color, false, Modifier.width(64.dp).fillMaxHeight(), { d.sync(other) })
            BigKey("УШИ", color, ears, Modifier.width(56.dp).fillMaxHeight(), { d.ears = !d.ears })
        }
        Row(Modifier.weight(1f)) {
            if (!mirrored) pitch()
            if (eq) Eq(d, color, frame, Modifier.weight(1f).fillMaxHeight())
            else Jog(d, color, frame, Modifier.weight(1f).fillMaxHeight())
            if (mirrored) pitch()
        }
        // пуск всегда у внешнего края, под большим пальцем
        CompositionLocalProvider(LocalLayoutDirection provides if (mirrored) LayoutDirection.Rtl else LayoutDirection.Ltr) {
            Row(Modifier.height(60.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BigKey(if (playing) "ПАУЗА" else "ПУСК", color, playing, Modifier.weight(1.3f).fillMaxHeight(), d::togglePlay)
                BigKey("CUE", color, false, Modifier.weight(1f).fillMaxHeight(), d::cueDown, d::cueUp)
                BigKey(if (eq) "ДИСК" else "ЗВУК", Grey, eq, Modifier.weight(1f).fillMaxHeight(), { eq = !eq })
            }
        }
    }
}

/** Вместо диска: четыре высоких ползунка тембра и фильтра. */
@Composable
private fun Eq(d: Deck, color: Color, frame: LongState, modifier: Modifier) {
    Row(modifier.padding(horizontal = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        listOf("НИЗ", "СРЕД", "ВЕРХ", "ФИЛЬТР").forEachIndexed { i, label ->
            val get: () -> Float = { when (i) { 0 -> d.tone.low; 1 -> d.tone.mid; 2 -> d.tone.hi; else -> d.tone.filter } }
            val set: (Float) -> Unit = { v -> when (i) { 0 -> d.tone.low = v; 1 -> d.tone.mid = v; 2 -> d.tone.hi = v; else -> d.tone.filter = v }; Unit }
            Column(Modifier.weight(1f)) {
                Fader(true, color, frame, Modifier.weight(1f).fillMaxWidth(), get, 1f, true, set)
                // нажатие: вырезать полосу или вернуть в середину
                BigKey(label, color, false, Modifier.fillMaxWidth().height(40.dp), {
                    set(if (i == 3 || abs(get() - 0.5f) > 0.02f) 0.5f else 0f)
                })
            }
        }
    }
}

@Composable
private fun BigKey(text: String, color: Color, lit: Boolean, modifier: Modifier, down: () -> Unit, up: () -> Unit = {}) {
    var held by remember { mutableStateOf(false) }
    val view = LocalView.current
    val shape = RoundedCornerShape(10.dp)
    Box(modifier.background(if (lit || held) color else Color(0xFF262A31), shape).border(2.dp, color, shape)
        .pointerInput(Unit) {
            detectTapGestures(onPress = {
                held = true
                view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                down(); tryAwaitRelease()
                held = false
                up()
            })
        }, contentAlignment = Alignment.Center) {
        Text(text, color = if (lit || held) Color(0xFF101216) else Color.White, fontSize = 13.sp,
            fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable
fun Pad(text: String, color: Color, modifier: Modifier, down: () -> Unit, up: () -> Unit) =
    BigKey(text, color, false, modifier.height(44.dp), down, up)

/** sens = 0: ползунок прыгает к пальцу; иначе двигается от текущего значения, без скачков. */
@Composable
private fun Fader(vertical: Boolean, color: Color, frame: LongState, modifier: Modifier, value: () -> Float,
                  sens: Float = 0f, middle: Boolean = false, onChange: (Float) -> Unit) {
    Canvas(modifier.pointerInput(Unit) {
        awaitEachGesture {
            var p = awaitFirstDown()
            var v = value()
            var last = if (vertical) p.position.y else p.position.x
            while (p.pressed) {
                val now = if (vertical) p.position.y else p.position.x
                val len = if (vertical) size.height else size.width
                v = if (sens == 0f) { if (vertical) 1f - now / len else now / len }
                    else v + (if (vertical) last - now else now - last) / len * sens
                v = v.coerceIn(0f, 1f)
                last = now
                onChange(v)
                p.consume()
                val id = p.id
                p = awaitPointerEvent().changes.firstOrNull { it.id == id } ?: break
            }
        }
    }) {
        frame.longValue
        val len = if (vertical) size.height else size.width
        val mid = (if (vertical) size.width else size.height) / 2
        val cap = 26.dp.toPx()
        val wide = min(mid * 2, 56.dp.toPx())
        fun at(along: Float, across: Float) = if (vertical) Offset(across, along) else Offset(along, across)
        val v = value().coerceIn(0f, 1f)
        val pos = cap / 2 + (if (vertical) 1f - v else v) * (len - cap)
        val zero = if (middle) len / 2 else if (vertical) len - cap / 2 else cap / 2
        drawLine(Color(0xFF07080A), at(cap / 2, mid), at(len - cap / 2, mid), 8.dp.toPx())
        for (i in 0..10) {
            val t = cap / 2 + i * (len - cap) / 10
            drawLine(Grey, at(t, mid - wide / 2), at(t, mid - wide / 2 + 6.dp.toPx()), 2f)
        }
        drawLine(color.copy(alpha = 0.7f), at(zero, mid), at(pos, mid), 6.dp.toPx())
        drawRoundRect(Color(0xFF3A404A), at(pos - cap / 2, mid - wide / 2),
            if (vertical) Size(wide, cap) else Size(cap, wide), CornerRadius(6.dp.toPx()))
        drawLine(color, at(pos, mid - wide / 2 + 6f), at(pos, mid + wide / 2 - 6f), 3.dp.toPx())
    }
}

private fun angle(o: Offset) = Math.toDegrees(atan2(o.y.toDouble(), o.x.toDouble())).toFloat()

@Composable
private fun Jog(d: Deck, color: Color, frame: LongState, modifier: Modifier) {
    Canvas(modifier.pointerInput(d) {
        awaitEachGesture {
            val down = awaitFirstDown()
            val c = Offset(size.width / 2f, size.height / 2f)
            val r = min(size.width, size.height) / 2f
            val from = (down.position - c).getDistance()
            if (from > r) return@awaitEachGesture
            val edge = from > r * 0.86f          // обод подталкивает, середина скретчит
            if (!edge) { d.scratchVel = 0f; d.scratching = true }
            try {
                var prev = angle(down.position - c)
                var time = down.uptimeMillis
                var v = 0f
                while (true) {
                    val ev = withTimeoutOrNull(25) { awaitPointerEvent() }
                    if (ev == null) { v = 0f; d.scratchVel = 0f; d.bend = 0f; continue }
                    val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                    if (!ch.pressed) break
                    val now = angle(ch.position - c)
                    var da = now - prev
                    if (da > 180f) da -= 360f
                    if (da < -180f) da += 360f
                    v = v * 0.4f + da / (ch.uptimeMillis - time).coerceIn(1L, 30L) * 1000f / 200f * 0.6f
                    if (edge) d.bend = (v * 0.08f).coerceIn(-0.1f, 0.1f)
                    else d.scratchVel = v.coerceIn(-10f, 10f)
                    prev = now
                    time = ch.uptimeMillis
                    ch.consume()
                }
            } finally { d.scratching = false; d.bend = 0f }
        }
    }) {
        frame.longValue
        val r = size.minDimension / 2f
        val turn = ((d.seconds * 200) % 360).toFloat()
        drawCircle(Color(0xFF2B2F36), r)
        rotate(turn) {
            drawCircle(Color(0xFFAEB4BD), r * 0.93f, style = Stroke(r * 0.04f,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(r * 0.02f, r * 0.04f))))
        }
        drawCircle(Color(0xFF08090A), r * 0.88f)
        val loud = d.track?.loud
        for (i in 0 until 24) drawCircle(Color.White.copy(alpha = 0.04f + 0.22f * (loud?.getOrNull(i) ?: 0f)),
            r * (0.84f - i * 0.019f), style = Stroke(2f))
        rotate(turn) {
            drawCircle(color, r * 0.36f)
            drawRect(Color(0xFF15171B), center + Offset(-r * 0.03f, -r * 0.32f), Size(r * 0.06f, r * 0.18f))
        }
        val shine = Color.White.copy(alpha = 0.14f)
        val no = Color.Transparent
        drawCircle(Brush.sweepGradient(0f to no, 0.08f to shine, 0.18f to no, 0.5f to no, 0.58f to shine,
            0.68f to no, 1f to no, center = center), r * 0.88f)
        drawCircle(Color(0xFFD9DDE3), r * 0.04f)
        val pivot = center + Offset(r * 0.82f, -r * 0.78f)
        val tip = lerp(center + Offset(r * 0.76f, -r * 0.1f), center + Offset(r * 0.4f, r * 0.08f), d.progress)
        drawCircle(Color(0xFF5B616B), r * 0.1f, pivot)
        drawLine(Color(0xFFD9DDE3), pivot, tip, r * 0.035f, StrokeCap.Round)
        drawCircle(Color.White, r * 0.045f, tip)
    }
}

private fun title(ctx: Context, uri: Uri): String =
    ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
        ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "Трек"
