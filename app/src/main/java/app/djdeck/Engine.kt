package app.djdeck

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.net.Uri
import android.os.Process
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.djdeck.audio.PcmDecoder
import app.djdeck.audio.PcmRenderer
import kotlinx.coroutines.*
import kotlin.concurrent.thread
import kotlin.math.*

class Track(val pcm: ShortArray, val sr: Int) {
    @Volatile var frames = 0
    @Volatile var done = false
    @Volatile var loud = FloatArray(0)
    @Volatile var wave = FloatArray(0)
    @Volatile var bpm = 0.0
    @Volatile var beat0 = 0.0
}

class Deck {
    @Volatile var track: Track? = null
    @Volatile var playing = false
    @Volatile var scratching = false
    @Volatile var scratchVel = 0f
    @Volatile var bend = 0f
    @Volatile var rate = 1f
    @Volatile var volume = 0.8f
    @Volatile var pos = 0.0
    @Volatile var ears = false
    @Volatile var level = 0f
    fun shift(sec: Double) { track?.let { seek = (pos + sec * it.sr).coerceIn(0.0, max(0.0, it.frames - 1.0)) } }
    val tone = Tone()
    @Volatile private var seek = -1.0
    var name by mutableStateOf("Выбрать трек")
    private var cue = 0.0
    private var preview = false
    private var job: Job? = null
    private var owner: Track? = null            // только аудиопоток
    private val renderer = PcmRenderer()

    val seconds get() = track?.let { pos / it.sr } ?: 0.0
    val progress get() = track?.let { (pos / max(1, it.frames - 1)).toFloat().coerceIn(0f, 1f) } ?: 0f

    fun load(ctx: Context, scope: CoroutineScope, uri: Uri, title: String) {
        job?.cancel()
        playing = false; track = null; cue = 0.0; pos = 0.0; seek = -1.0; name = title
        job = scope.launch(Dispatchers.Default) {
            var t: Track? = null
            try {
                val n = PcmDecoder.decode(ctx, uri, { isActive }, { sr, us ->
                    val sec = if (us > 0) min(600.0, us / 1e6 + 1) else 360.0
                    Track(ShortArray((sec * sr).toInt() * 2), sr).also { t = it }.pcm
                }, { f ->
                    ensureActive()
                    t?.let { it.frames = f; if (f >= it.sr) track = it }
                })
                t?.let { x ->
                    x.frames = n; x.done = true
                    x.loud = FloatArray(24) { i ->
                        var sum = 0L; var c = 0
                        var p = (n.toLong() * i / 24).toInt()
                        val end = (n.toLong() * (i + 1) / 24).toInt()
                        while (p < end) { sum += abs(x.pcm[p * 2].toInt()); c++; p += 64 }
                        if (c == 0) 0f else (sum / c / 9000f).coerceAtMost(1f)
                    }
                    analyze(x.pcm, n, x.sr).let { x.wave = it.wave; x.beat0 = it.beat0; x.bpm = it.bpm }
                    ensureActive()
                    track = x
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Throwable) { name = "Ошибка: ${e.message}" }
        }
    }

    fun togglePlay() {
        val t = track ?: return
        if (preview) { preview = false; return }
        if (!playing && pos >= t.frames - 2) seek = 0.0
        playing = !playing
    }
    fun cueDown() {
        val t = track ?: return
        if (playing) { playing = false; seek = cue }
        else if (abs(pos - cue) > t.sr * 0.05) cue = pos
        else { preview = true; playing = true }
    }
    fun cueUp() { if (preview) { preview = false; playing = false; seek = cue } }
    fun seekTo(f: Float) { track?.let { seek = f * (it.frames - 1).toDouble() } }

    fun sync(o: Deck) {
        val t = track ?: return
        val ot = o.track ?: return
        if (t.bpm <= 0 || ot.bpm <= 0) return
        var want = ot.bpm * o.rate / t.bpm
        while (want > 1.5) want /= 2
        while (want < 0.75) want *= 2
        rate = want.toFloat().coerceIn(0.92f, 1.08f)
        if (playing && o.playing) {
            fun phase(x: Track, p: Double) = (p / x.sr - x.beat0) * x.bpm / 60
            var d = phase(ot, o.pos) - phase(t, pos)
            d -= round(d)
            seek = (pos + d * 60 / t.bpm * t.sr).coerceAtLeast(0.0)
        }
    }

    /** Кусок трека от from до текущей позиции, в 12 бит, не длиннее 10 секунд. */
    fun cut(from: Double): Clip? {
        val t = track ?: return null
        var a = min(from, pos).toInt().coerceIn(0, t.frames)
        var b = max(from, pos).toInt().coerceIn(a, min(t.frames, a + t.sr * 10))
        // короткое нажатие или пауза: берём 2 секунды от текущего места
        if (b - a < t.sr / 2) b = min(t.frames, a + t.sr * 2)
        a = max(0, min(a, b - t.sr / 2))
        if (b <= a) return null
        return Clip(ShortArray((b - a) * 2) { (t.pcm[a * 2 + it].toInt() and -16).toShort() }, t.sr)
    }

    fun render(out: ShortArray, n: Int, outRate: Int) {
        val t = track
        if (t !== owner) { owner = t; renderer.position = 0.0; renderer.velocity = 0f }
        if (t == null) { out.fill(0); return }
        val s = seek
        if (s >= 0) { renderer.position = s; seek = -1.0 }
        val target = t.sr.toFloat() / outRate * (if (scratching) scratchVel else if (playing) rate + bend else 0f)
        // разгон мотора плавный, а темп и подталкивание срабатывают быстро
        val near = playing && abs(target - renderer.velocity) < 0.18f
        fun a(tau: Double) = (1 - exp(-1 / (tau * outRate))).toFloat()
        val end = renderer.render(t.pcm, n, out, scratching, target, false, t.frames, t.done,
            a(0.003), a(if (near) 0.01 else 0.09), a(if (near) 0.01 else 0.22))
        pos = renderer.position
        if (end && playing && !scratching) playing = false
    }
}

class Engine(ctx: Context) {
    val a = Deck()
    val b = Deck()
    @Volatile var cross = 0.5f
    val sampler = Sampler()
    val slots = mutableStateListOf<Clip?>().apply { addAll(demoClips()) }
    var sel by mutableIntStateOf(0)
    private val sr = ctx.getSystemService(AudioManager::class.java)
        .getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)?.toIntOrNull() ?: 48000
    @Volatile private var running = false
    private var worker: Thread? = null

    fun start() {
        if (running) return
        running = true
        worker = thread(name = "mix") {
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
            while (running) play()
        }
    }
    fun stop() { running = false; worker?.join(500) }

    private fun play() {
        val n = 256
        val minBytes = AudioTrack.getMinBufferSize(sr, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT)
        val out = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
            .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(sr).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
            .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
            .setBufferSizeInBytes(max(minBytes, n * 8)).build()
        val x = ShortArray(n * 2); val y = ShortArray(n * 2); val mix = ShortArray(n * 2)
        val fa = FloatArray(n * 2); val fb = FloatArray(n * 2); val fs = FloatArray(n * 2)
        var ga = 0f; var gb = 0f
        fun clip(v: Float) = v.toInt().coerceIn(-32768, 32767).toShort()
        out.play()
        while (running) {
            val c = cross
            val na = a.volume * min(1f, 2 * (1 - c)) * 0.8f
            val nb = b.volume * min(1f, 2 * c) * 0.8f
            a.render(x, n, sr); b.render(y, n, sr)
            for (i in x.indices) { fa[i] = x[i].toFloat(); fb[i] = y[i].toFloat() }
            a.tone.process(fa, sr); b.tone.process(fb, sr)
            sampler.fill(fs, sr)
            fun peak(p: FloatArray): Float { var m = 0f; for (i in p.indices step 4) m = max(m, abs(p[i])); return m / 32768f }
            a.level = max(peak(fa) * a.volume, a.level * 0.93f)
            b.level = max(peak(fb) * b.volume, b.level * 0.93f)
            val ea = a.ears; val eb = b.ears
            for (i in 0 until n) {
                val f = i.toFloat() / n
                val g = ga + (na - ga) * f; val h = gb + (nb - gb) * f
                val j = i * 2
                val l = fa[j] * g + fb[j] * h + fs[j]
                val r = fa[j + 1] * g + fb[j + 1] * h + fs[j + 1]
                if (ea || eb) {
                    // слева общий звук в моно, справа наушники
                    mix[j] = clip((l + r) / 2)
                    mix[j + 1] = clip(((if (ea) fa[j] + fa[j + 1] else 0f) + (if (eb) fb[j] + fb[j + 1] else 0f)) / 2)
                } else { mix[j] = clip(l); mix[j + 1] = clip(r) }
            }
            ga = na; gb = nb
            if (out.write(mix, 0, mix.size) < 0) break
        }
        out.release()
    }
}
