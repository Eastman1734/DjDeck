package app.djdeck

import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.*

private class Biquad {
    private var b0 = 1.0; private var b1 = 0.0; private var b2 = 0.0; private var a1 = 0.0; private var a2 = 0.0
    private val z = DoubleArray(4)
    fun set(kind: Int, f: Double, sr: Int, db: Double) {
        val w = 2 * PI * min(f, sr * 0.45) / sr; val c = cos(w); val al = sin(w) / 1.4142
        val g = 10.0.pow(db / 40); val k = 2 * sqrt(g) * al
        val v = when (kind) {
            0 -> doubleArrayOf(g*((g+1)-(g-1)*c+k), 2*g*((g-1)-(g+1)*c), g*((g+1)-(g-1)*c-k), (g+1)+(g-1)*c+k, -2*((g-1)+(g+1)*c), (g+1)+(g-1)*c-k)
            1 -> doubleArrayOf(1+al*g, -2*c, 1-al*g, 1+al/g, -2*c, 1-al/g)
            2 -> doubleArrayOf(g*((g+1)+(g-1)*c+k), -2*g*((g-1)+(g+1)*c), g*((g+1)+(g-1)*c-k), (g+1)-(g-1)*c+k, 2*((g-1)-(g+1)*c), (g+1)-(g-1)*c-k)
            3 -> doubleArrayOf((1-c)/2, 1-c, (1-c)/2, 1+al, -2*c, 1-al)
            else -> doubleArrayOf((1+c)/2, -(1+c), (1+c)/2, 1+al, -2*c, 1-al)
        }
        b0 = v[0]/v[3]; b1 = v[1]/v[3]; b2 = v[2]/v[3]; a1 = v[4]/v[3]; a2 = v[5]/v[3]
    }
    fun run(buf: FloatArray) {
        for (i in buf.indices) {
            val s = (i and 1) * 2
            val x = buf[i].toDouble(); val y = b0 * x + z[s]
            z[s] = b1 * x - a1 * y + z[s + 1]; z[s + 1] = b2 * x - a2 * y
            buf[i] = y.toFloat()
        }
    }
}

/** Ручки 0..1, середина 0,5 = без обработки. */
class Tone {
    @Volatile var hi = 0.5f; @Volatile var mid = 0.5f; @Volatile var low = 0.5f; @Volatile var filter = 0.5f
    private val f = Array(4) { Biquad() }
    private fun db(k: Float) = (k - 0.5) * if (k < 0.5f) 52 else 12
    fun process(buf: FloatArray, sr: Int) {
        f[0].set(0, 250.0, sr, db(low)); f[1].set(1, 1000.0, sr, db(mid)); f[2].set(2, 4000.0, sr, db(hi))
        for (i in 0..2) f[i].run(buf)
        val k = filter
        if (abs(k - 0.5f) > 0.03f) {
            if (k < 0.5f) f[3].set(3, 200 * 100.0.pow(k * 2.0), sr, 0.0)
            else f[3].set(4, 20 * 250.0.pow(k * 2.0 - 1), sr, 0.0)
            f[3].run(buf)
        }
    }
}

class Analysis(val wave: FloatArray, val bpm: Double, val beat0: Double)

/** Волна (100 точек в секунду), темп и положение первого удара. */
fun analyze(pcm: ShortArray, frames: Int, sr: Int): Analysis {
    val n = (frames.toLong() * 100 / sr).toInt()
    val wave = FloatArray(n); val en = FloatArray(n)
    for (i in 0 until n) {
        var p = (i.toLong() * sr / 100).toInt(); val end = ((i + 1L) * sr / 100).toInt()
        var peak = 0; var sum = 0f; var c = 0
        while (p < end) { val v = abs((pcm[p * 2] + pcm[p * 2 + 1]) / 2); peak = max(peak, v); sum += v; c++; p += 4 }
        wave[i] = peak / 32768f; en[i] = sum / max(1, c)
    }
    val m = min(n, 12000)
    if (m < 800) return Analysis(wave, 0.0, 0.0)
    val raw = FloatArray(m) { if (it == 0) 0f else max(0f, en[it] - en[it - 1]) }
    val mean = raw.average().toFloat()
    val on = FloatArray(m) { (raw[max(0, it - 1)] + 2 * raw[it] + raw[min(m - 1, it + 1)]) / 4 - mean }
    val ac = DoubleArray(360) { lag -> var s = 0.0; for (i in lag until m) s += on[i] * on[i - lag]; s / (m - lag) }
    var bpm = 0.0; var best = 0.0
    for (t in 700..1800) {
        val lag = 60000.0 / t
        var s = 0.0
        for (k in 1..4) { val x = lag * k; val j = x.toInt(); s += ac[j] + (ac[j + 1] - ac[j]) * (x - j) }
        s *= exp(-0.5 * log2(t / 1250.0).pow(2))
        if (s > best) { best = s; bpm = t / 10.0 }
    }
    if (bpm == 0.0) return Analysis(wave, 0.0, 0.0)
    // уточняем темп и первый удар по всей записи
    var top = 0f; var fine = bpm; var first = 0.0
    for (t in -30..30) {
        val b = bpm + t * 0.02; val period = 6000 / b
        for (ph in 0 until period.toInt()) {
            var s = 0f; var x = ph.toDouble()
            while (x < m - 1) { val k = x.toInt(); s += on[k] + (on[k + 1] - on[k]) * (x - k).toFloat(); x += period }
            if (s > top) { top = s; fine = b; first = ph / 100.0 }
        }
    }
    return Analysis(wave, fine, first)
}

class Clip(val data: ShortArray, val sr: Int, val name: String = "Запись")

/** Пробные звуки, чтобы клавиши играли сразу. */
fun demoClips(): List<Clip> {
    val sr = 30000; val p = 2 * PI
    val rnd = java.util.Random(1)
    fun noise() = rnd.nextDouble() * 2 - 1
    fun saw(f: Double, t: Double) = 2 * ((f * t) % 1) - 1
    fun clip(name: String, make: (Double) -> Double): Clip {
        val d = ShortArray(sr)
        for (n in 0 until sr / 2) { val v = (make(n.toDouble() / sr) * 14000).toInt().toShort(); d[n * 2] = v; d[n * 2 + 1] = v }
        return Clip(d, sr, name)
    }
    return listOf(
        clip("Брейк") { t -> val q = t % 0.25; (if (t < 0.25) sin(p * (110 * q - 160 * q * q)) else noise()) * exp(-q * 18) },
        clip("Бас") { t -> (sin(p * 55 * t) + 0.4 * sin(p * 110 * t)) * exp(-t * 4) },
        clip("Стэб") { t -> (saw(220.0, t) + saw(261.6, t) + saw(329.6, t)) / 3 * exp(-t * 5) },
        clip("Голос") { t -> (0.4 * sin(p * 180 * t) + 0.6 * sin(p * 720 * t) * sin(p * 90 * t)) * sin(p * t) },
        clip("Сирена") { t -> sin(p * 600 * t - 60 * cos(p * 4 * t)) * (1 - 2 * t) },
        clip("Шум") { t -> noise() * exp(-t * 8) })
}
class Voice(val clip: Clip, val semi: Int, val reverse: Boolean, val loop: Boolean) {
    var pos = 0.0; var gain = 1f
    @Volatile var released = false
}

class Sampler {
    private val voices = CopyOnWriteArrayList<Voice>()
    fun start(v: Voice) { while (voices.size >= 8) voices.removeAt(0); voices.add(v) }
    fun stop(v: Voice) { v.released = true }
    fun stopLoops() { voices.filter { it.loop }.forEach { stop(it) } }
    fun fill(out: FloatArray, sr: Int) {
        out.fill(0f)
        for (v in voices) {
            val d = v.clip.data; val len = d.size / 2
            val step = v.clip.sr.toDouble() / sr * 2.0.pow(v.semi / 12.0)
            for (i in 0 until out.size / 2) {
                if (v.pos >= len) { if (v.loop) v.pos %= len else { voices.remove(v); break } }
                // короткое затухание, чтобы не щёлкало
                if (v.released) { v.gain -= 100f / sr; if (v.gain <= 0f) { voices.remove(v); break } }
                val p = if (v.reverse) len - 1 - v.pos.toInt() else v.pos.toInt()
                out[i * 2] += d[p * 2] * 0.8f * v.gain; out[i * 2 + 1] += d[p * 2 + 1] * 0.8f * v.gain
                v.pos += step
            }
        }
    }
}
