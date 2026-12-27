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
import androidx.compose.foundation.shape.RoundedCornerShape
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlin.math.ceil
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import java.util.Locale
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

@Composable
private fun Desk(e: Engine) {
    val frame = remember { mutableLongStateOf(0L) }
    var sampler by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { while (true) withFrameNanos { frame.longValue = it } }
    Box(Modifier.fillMaxSize().background(Color(0xFF15171B)).safeDrawingPadding().padding(8.dp)) {
        if (sampler) SamplerView(e) { sampler = false }
        else Column {
            Wave(e.a, Amber, frame)
            Wave(e.b, Cyan, frame)
            Row(Modifier.weight(1f)) {
                DeckView(e.a, e.b, Amber, frame, false, Modifier.weight(1f))
                Column(Modifier.width(200.dp).fillMaxHeight().padding(horizontal = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Pad("Сэмплер", Color(0xFF4A505B), Modifier.fillMaxWidth(), { }) { sampler = true }
                    listOf("Верх", "Середина", "Низ", "Фильтр").forEachIndexed { i, label ->
                        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                            listOf(e.a.tone to Amber, e.b.tone to Cyan).forEachIndexed { side, (t, color) ->
                                if (side == 1) Text(label, color = Color.White, fontSize = 11.sp)
                                Knob(color, frame, { when (i) { 0 -> t.hi; 1 -> t.mid; 2 -> t.low; else -> t.filter } }) {
                                    when (i) { 0 -> t.hi = it; 1 -> t.mid = it; 2 -> t.low = it; else -> t.filter = it }
                                    Unit
                                }
                            }
                        }
                    }
                    Row(Modifier.weight(1f)) {
                        Fader(true, Amber, frame, Modifier.weight(1f).fillMaxHeight(), { e.a.volume }) { e.a.volume = it }
                        Fader(true, Cyan, frame, Modifier.weight(1f).fillMaxHeight(), { e.b.volume }) { e.b.volume = it }
                    }
                    Fader(false, Color.White, frame, Modifier.fillMaxWidth().height(40.dp), { e.cross }) { e.cross = it }
                }
                DeckView(e.b, e.a, Cyan, frame, true, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun Wave(d: Deck, color: Color, frame: LongState) {
    Canvas(Modifier.fillMaxWidth().height(26.dp).padding(vertical = 1.dp)) {
        frame.longValue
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
private fun Knob(color: Color, frame: LongState, get: () -> Float, set: (Float) -> Unit) {
    Canvas(Modifier.size(40.dp).padding(2.dp)
        .pointerInput(Unit) { detectTapGestures(onDoubleTap = { set(0.5f) }) }
        .pointerInput(Unit) { detectVerticalDragGestures { ch, dy -> set((get() - dy / 400f).coerceIn(0f, 1f)); ch.consume() } }) {
        frame.longValue
        drawCircle(Color(0xFF262A31))
        drawCircle(Color(0xFF4A505B), style = Stroke(3.dp.toPx()))
        rotate((get() - 0.5f) * 270f) { drawLine(color, center, Offset(center.x, 2.dp.toPx()), 4.dp.toPx()) }
    }
}

@Composable
private fun DeckView(d: Deck, other: Deck, color: Color, frame: LongState, mirrored: Boolean, modifier: Modifier) {
    val ctx = LocalContext.current
    val scope = loader
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) d.load(ctx.applicationContext, scope, uri, title(ctx, uri))
    }
    val playing by remember { derivedStateOf { frame.longValue; d.playing } }
    val rate by remember { derivedStateOf { frame.longValue; d.rate } }
    val bpm by remember { derivedStateOf { frame.longValue; d.track?.bpm ?: 0.0 } }
    val ears by remember { derivedStateOf { frame.longValue; d.ears } }
    val pitch: @Composable () -> Unit = {
        Column(Modifier.width(48.dp).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(String.format(Locale("ru"), "%+.1f%%", (rate - 1) * 100), color = color,
                modifier = Modifier.clickable { d.rate = 1f }.padding(vertical = 8.dp))
            Fader(true, color, frame, Modifier.weight(1f).fillMaxWidth(), { (d.rate - 1f) / 0.16f + 0.5f }) {
                d.rate = 1f + (it - 0.5f) * 0.16f
            }
        }
    }
    Row(modifier.fillMaxHeight()) {
        if (!mirrored) pitch()
        Column(Modifier.weight(1f)) {
            Text((if (bpm > 0) String.format(Locale("ru"), "%.1f BPM  ", bpm * rate) else "") + d.name, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().clickable { pick.launch(arrayOf("audio/*")) }.padding(6.dp))
            Jog(d, color, frame, Modifier.weight(1f).fillMaxWidth())
            Fader(false, color, frame, Modifier.fillMaxWidth().height(28.dp), { d.progress }) { d.seekTo(it) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pad("CUE", color, Modifier.weight(1f), d::cueDown, d::cueUp)
                Pad(if (playing) "Пауза" else "Пуск", color, Modifier.weight(1f), d::togglePlay) {}
                Pad("Уши", if (ears) color else Color(0xFF4A505B), Modifier.weight(1f), { d.ears = !d.ears }) {}
                Pad("Синхр.", color, Modifier.weight(1f), { d.sync(other) }) {}
            }
        }
        if (mirrored) pitch()
    }
}

@Composable
fun Pad(text: String, color: Color, modifier: Modifier, down: () -> Unit, up: () -> Unit) {
    Box(modifier.height(44.dp).background(Color(0xFF262A31), RoundedCornerShape(8.dp)).border(2.dp, color, RoundedCornerShape(8.dp))
        .pointerInput(Unit) { detectTapGestures(onPress = { down(); tryAwaitRelease(); up() }) },
        contentAlignment = Alignment.Center) { Text(text, color = Color.White) }
}

@Composable
private fun Fader(vertical: Boolean, color: Color, frame: LongState, modifier: Modifier,
                  value: () -> Float, onChange: (Float) -> Unit) {
    Canvas(modifier.pointerInput(Unit) {
        awaitEachGesture {
            var p = awaitFirstDown()
            while (p.pressed) {
                val f = if (vertical) 1f - p.position.y / size.height else p.position.x / size.width
                onChange(f.coerceIn(0f, 1f))
                p.consume()
                val id = p.id
                p = awaitPointerEvent().changes.firstOrNull { it.id == id } ?: break
            }
        }
    }) {
        frame.longValue
        val v = value().coerceIn(0f, 1f)
        val line = Color(0xFF4A505B)
        if (vertical) {
            drawLine(line, Offset(center.x, 0f), Offset(center.x, size.height), 6f)
            drawRect(color, Offset(center.x - 16.dp.toPx(), (1 - v) * (size.height - 14.dp.toPx())), Size(32.dp.toPx(), 14.dp.toPx()))
        } else {
            drawLine(line, Offset(0f, center.y), Offset(size.width, center.y), 6f)
            drawRect(color, Offset(v * (size.width - 14.dp.toPx()), 0f), Size(14.dp.toPx(), size.height))
        }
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
