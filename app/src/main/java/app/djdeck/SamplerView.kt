package app.djdeck

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlin.math.abs

@Composable
fun SamplerView(e: Engine, back: () -> Unit) {
    var rev by remember { mutableStateOf(false) }
    var loop by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("Играйте клавишами. Запись: держите кнопку деки") }
    val grey = Color(0xFF4A505B)
    val amber = Color(0xFFFFB020)
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pad("Деки", grey, Modifier.width(96.dp), back) {}
            listOf(e.a to "А", e.b to "Б").forEach { (d, letter) ->
                var from by remember { mutableDoubleStateOf(0.0) }
                Pad("Держать: запись с деки $letter", if (letter == "А") amber else Color(0xFF38C6F4), Modifier.weight(1f),
                    { from = d.pos; note = "Запись с деки $letter…" }) {
                        val c = d.cut(from)
                        note = if (c == null) "На деке $letter нет трека: сначала загрузите его"
                        else { e.slots[e.sel] = c; "Записано в ячейку ${e.sel + 1}, секунд: " + "%.1f".format(c.data.size / 2.0 / c.sr) }
                    }
            }
        }
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f).fillMaxHeight().background(Color(0xFFB9D37A))) {
            Text(note, color = Color(0xFF1D2A12), modifier = Modifier.padding(6.dp))
            Canvas(Modifier.weight(1f).fillMaxWidth()) {
                val data = e.slots[e.sel]?.data ?: return@Canvas
                val bars = 200
                for (i in 0 until bars) {
                    val from = (data.size.toLong() * i / bars).toInt()
                    var peak = 0
                    for (j in from until minOf(data.size, from + data.size / bars) step 8) peak = maxOf(peak, abs(data[j].toInt()))
                    val x = size.width * i / bars
                    val h = size.height / 2 * peak / 32768f + 1
                    drawLine(Color(0xFF1D2A12), Offset(x, center.y - h), Offset(x, center.y + h), 3f)
                }
            }
            }
            Column(Modifier.width(300.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (row in 0..1) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (i in row * 3 until row * 3 + 3) Pad(e.slots[i]?.name ?: "пусто",
                        if (e.sel == i) amber else grey, Modifier.weight(1f), { e.sel = i }) {}
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pad("Реверс", if (rev) amber else grey, Modifier.weight(1f), { rev = !rev }) {}
                    Pad("Петля", if (loop) amber else grey, Modifier.weight(1f), { loop = !loop }) {}
                }
            }
        }
        val steps = intArrayOf(0, 2, 4, 5, 7, 9, 11)
        val white = List(14) { it / 7 * 12 + steps[it % 7] - 12 }
        val blacks = (0 until 14).filter { it % 7 != 2 && it % 7 != 6 }
        val held = remember { mutableStateMapOf<Long, Int>() }   // палец -> клавиша
        DisposableEffect(Unit) { onDispose { e.sampler.stopLoops() } }
        // одна область на всю клавиатуру: палец можно вести с клавиши на клавишу
        BoxWithConstraints(Modifier.fillMaxWidth().height(160.dp).pointerInput(Unit) {
            val voices = HashMap<Long, Voice>()
            fun keyAt(at: Offset, w: Float, half: Float, blackHeight: Float): Int {
                if (at.y < blackHeight) blacks.firstOrNull { abs(at.x - w * (it + 1)) < half }?.let { return white[it] + 1 }
                return white[(at.x / w).toInt().coerceIn(0, 13)]
            }
            awaitPointerEventScope {
                while (true) {
                    for (c in awaitPointerEvent().changes) {
                        val id = c.id.value
                        val key = if (c.pressed) keyAt(c.position, size.width / 14f, 18.dp.toPx(), 96.dp.toPx()) else null
                        if (key != held[id]) {
                            // при переходе прежняя нота гаснет; после отпускания сэмпл доигрывает
                            voices.remove(id)?.let { if (key != null || it.loop) e.sampler.stop(it) }
                            if (key == null) held.remove(id)
                            else {
                                held[id] = key
                                e.slots[e.sel]?.let { clip ->
                                    val v = Voice(clip, key, rev, loop)
                                    e.sampler.start(v)
                                    voices[id] = v
                                }
                            }
                        }
                        c.consume()
                    }
                }
            }
        }) {
            val w = maxWidth / 14
            for (i in 0 until 14) Box(Modifier.offset(x = w * i).size(w, 160.dp)
                .background(if (white[i] in held.values) amber else Color(0xFFEEF0F3)).border(1.dp, Color(0xFF15171B)))
            for (i in blacks) Box(Modifier.offset(x = w * (i + 1) - 18.dp).size(36.dp, 96.dp)
                .background(if (white[i] + 1 in held.values) amber else Color(0xFF0B0C0E)))
        }
    }
}
