package com.flabuis.tgmusic.player

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.Process
import android.util.Log
import com.flabuis.tgmusic.td.Td
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.drinkless.tdlib.TdApi
import org.json.JSONObject
import java.io.File
import java.nio.ByteOrder
import java.util.concurrent.Executors
import kotlin.coroutines.coroutineContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** What the mixer knows about one track. All times are in ms from the start of the track. */
data class TrackInfo(
    val bpm: Float,
    /** How sure we are about the tempo (0..1). Below [CONFIDENT] it's not used for beat sync. */
    val confidence: Float,
    /** Position of one beat; all other beats are this + k * (60000 / bpm). */
    val beatMs: Long,
    /** Sound starts here (silence at the very beginning skipped). */
    val startMs: Long,
    /** The quiet intro ends here, the track is at full strength. */
    val introEndMs: Long,
    /** The last loud part ends here, the outro begins. */
    val outroStartMs: Long,
    /** Sound ends here (silence at the very end skipped). */
    val endMs: Long,
    /** 0..11 = C..B major, 12..23 = C..B minor. -1 = unknown. */
    val key: Int,
) {
    val confident: Boolean get() = confidence >= CONFIDENT && bpm > 0f
    val beatLenMs: Float get() = if (bpm > 0f) 60000f / bpm else 0f

    /** Camelot wheel code, like "8A" (A = minor, B = major). */
    val camelot: String
        get() {
            if (key !in 0..23) return ""
            val minor = key >= 12
            val pc = key % 12
            val majorPc = if (minor) (pc + 3) % 12 else pc // relative major
            val num = ((majorPc * 7) % 12 + 7) % 12 + 1
            return "$num${if (minor) "A" else "B"}"
        }

    /** Keys that sound fine together: same number, or a neighbour with the same letter. */
    fun keyFits(other: TrackInfo): Boolean {
        val a = camelot
        val b = other.camelot
        if (a.isEmpty() || b.isEmpty()) return true
        val na = a.dropLast(1).toInt()
        val nb = b.dropLast(1).toInt()
        if (na == nb) return true
        val d = min((na - nb + 12) % 12, (nb - na + 12) % 12)
        return d == 1 && a.last() == b.last()
    }

    companion object {
        const val CONFIDENT = 0.25f
    }
}

/** Loudness picture of a whole track for the editor: [fps] values per second, 0..255. */
class Wave(val fps: Float, val full: ByteArray, val bass: ByteArray) {
    /** 0..1 at [ms] (0 outside the track). */
    fun full(ms: Float): Float = at(full, ms)
    fun bass(ms: Float): Float = at(bass, ms)
    private fun at(a: ByteArray, ms: Float): Float {
        val i = (ms / 1000f * fps).toInt()
        return if (i in a.indices) (a[i].toInt() and 0xFF) / 255f else 0f
    }
}

internal class Analysis(val info: TrackInfo, val wave: Wave)

/**
 * Listens to a whole track once (decodes it to sound, without playing) and works out the
 * tempo, where the beats are, the key, and where the intro and outro are. The result is
 * saved, so each track is analysed only once. Runs on one low-priority thread so the
 * phone doesn't lag.
 */
object MixAnalyzer {
    private const val TAG = "MixAnalyzer"
    private const val VERSION = 2 // 2: + waveforms for the editor

    private lateinit var cacheFile: File
    private lateinit var waveDir: File
    private val waves = object : LinkedHashMap<String, Wave>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Wave>?) = size > 6
    }
    private val _infos = MutableStateFlow<Map<String, TrackInfo>>(emptyMap())
    /** mediaId -> analysis, for the UI (BPM and key under the title). */
    val infos: StateFlow<Map<String, TrackInfo>> = _infos

    private val busy = HashSet<String>()
    private val _failed = MutableStateFlow<Set<String>>(emptySet())
    /** Tracks that couldn't be analysed (broken file, too short...). */
    val failed: StateFlow<Set<String>> = _failed
    /** Someone is waiting on screen for these (the editor): fast lane. */
    private val urgentIds = HashSet<String>()
    /** Downloads we started ourselves (safe to bump their priority). */
    private val ours = HashSet<Int>()

    private val worker = Executors.newSingleThreadExecutor { r ->
        Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
            r.run()
        }, "mix-analyzer").apply { priority = Thread.MIN_PRIORITY }
    }.asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun init(context: Context) {
        cacheFile = File(context.filesDir, "mix_analysis.json")
        waveDir = File(context.filesDir, "mix_wave").apply { mkdirs() }
        scope.launch { load() }
    }

    fun get(mediaId: String): TrackInfo? = _infos.value[mediaId]

    /**
     * Analyse the track when it's on the phone. [prefetch] = also download it quietly
     * (for the next track; the current one is being downloaded by the player anyway).
     * [urgent] = the editor is open and waiting: download it right away and analyse at
     * normal speed instead of the quiet background lane.
     */
    @Synchronized
    fun request(mediaId: String, prefetch: Boolean, urgent: Boolean = false) {
        if (!::cacheFile.isInitialized) return
        if (mediaId in _infos.value) return
        if (urgent) {
            urgentIds += mediaId
            // one more try for a track that failed before
            if (mediaId in _failed.value) _failed.value = _failed.value - mediaId
        }
        if (mediaId in busy || mediaId in _failed.value) return
        val fileId = mediaId.substringAfterLast('_').toIntOrNull() ?: return
        busy += mediaId
        scope.launch {
            try {
                val path = waitForFile(mediaId, fileId, prefetch)
                if (path != null) {
                    val fast = isUrgent(mediaId)
                    val res = withContext(if (fast) Dispatchers.Default else worker) { analyze(path, gentle = !fast) }
                    if (res != null) {
                        saveWave(mediaId, res.wave)
                        _infos.value = _infos.value + (mediaId to res.info)
                        save()
                    } else markFailed(mediaId)
                }
            } catch (e: Exception) {
                Log.w(TAG, "analysis failed for $mediaId", e)
                markFailed(mediaId)
            } finally {
                synchronized(this@MixAnalyzer) {
                    busy -= mediaId
                    urgentIds -= mediaId
                }
            }
        }
    }

    @Synchronized private fun isUrgent(id: String) = id in urgentIds
    @Synchronized private fun markFailed(id: String) { _failed.value = _failed.value + id }

    /** Waits (up to 10 min) until the file is fully downloaded; returns its path. */
    private suspend fun waitForFile(mediaId: String, fileId: Int, prefetch: Boolean): String? {
        var bumped = false
        repeat(1200) {
            val fast = isUrgent(mediaId)
            val f = try { Td.send(TdApi.GetFile(fileId)) } catch (e: Exception) { null }
            if (f != null) {
                if (f.local.isDownloadingCompleted && f.local.path.isNotEmpty()) return f.local.path
                val active = f.local.isDownloadingActive
                when {
                    // nobody downloads it: start (quietly, or fast if the editor waits)
                    !active && (prefetch || fast) -> {
                        Td.sendAsync(TdApi.DownloadFile(fileId, if (fast) 24 else 4, 0, 0, false))
                        synchronized(this) { ours += fileId }
                        bumped = fast
                    }
                    // our own quiet download, but now the editor waits: speed it up.
                    // (A download started by the player is left alone, it's streaming.)
                    active && fast && !bumped && synchronized(this) { fileId in ours } -> {
                        Td.sendAsync(TdApi.DownloadFile(fileId, 24, 0, 0, false))
                        bumped = true
                    }
                }
            }
            delay(if (fast) 500 else 2000)
        }
        return null
    }

    // ---------- Waveforms ----------

    private fun waveFile(mediaId: String) = File(waveDir, mediaId.replace(Regex("[^0-9A-Za-z_-]"), "_") + ".bin")

    private fun saveWave(mediaId: String, w: Wave) {
        try {
            java.io.DataOutputStream(waveFile(mediaId).outputStream().buffered()).use {
                it.writeFloat(w.fps)
                it.writeInt(w.full.size)
                it.write(w.full)
                it.write(w.bass)
            }
            synchronized(waves) { waves[mediaId] = w }
        } catch (e: Exception) {
            Log.w(TAG, "wave save failed", e)
        }
    }

    /** Waveform of an analysed track, or null if there's none yet. */
    suspend fun wave(mediaId: String): Wave? {
        synchronized(waves) { waves[mediaId] }?.let { return it }
        if (!::waveDir.isInitialized) return null
        return withContext(Dispatchers.IO) {
            try {
                val f = waveFile(mediaId)
                if (!f.exists()) return@withContext null
                java.io.DataInputStream(f.inputStream().buffered()).use {
                    val fps = it.readFloat()
                    val n = it.readInt()
                    val full = ByteArray(n).also { a -> it.readFully(a) }
                    val bass = ByteArray(n).also { a -> it.readFully(a) }
                    Wave(fps, full, bass).also { w -> synchronized(waves) { waves[mediaId] = w } }
                }
            } catch (e: Exception) {
                null
            }
        }
    }

    // ---------- Cache ----------

    private fun load() {
        try {
            if (!cacheFile.exists()) return
            val json = JSONObject(cacheFile.readText())
            if (json.optInt("v") != VERSION) return
            val items = json.getJSONObject("items")
            val map = HashMap<String, TrackInfo>()
            for (id in items.keys()) {
                val o = items.getJSONObject(id)
                map[id] = TrackInfo(
                    bpm = o.getDouble("bpm").toFloat(),
                    confidence = o.getDouble("conf").toFloat(),
                    beatMs = o.getLong("beat"),
                    startMs = o.getLong("start"),
                    introEndMs = o.getLong("intro"),
                    outroStartMs = o.getLong("outro"),
                    endMs = o.getLong("end"),
                    key = o.getInt("key"),
                )
            }
            _infos.value = map + _infos.value
        } catch (e: Exception) {
            Log.w(TAG, "cache load failed", e)
        }
    }

    @Synchronized
    private fun save() {
        try {
            val items = JSONObject()
            for ((id, i) in _infos.value) {
                items.put(id, JSONObject().apply {
                    put("bpm", i.bpm.toDouble())
                    put("conf", i.confidence.toDouble())
                    put("beat", i.beatMs)
                    put("start", i.startMs)
                    put("intro", i.introEndMs)
                    put("outro", i.outroStartMs)
                    put("end", i.endMs)
                    put("key", i.key)
                })
            }
            val tmp = File(cacheFile.path + ".tmp")
            tmp.writeText(JSONObject().put("v", VERSION).put("items", items).toString())
            tmp.renameTo(cacheFile)
        } catch (e: Exception) {
            Log.w(TAG, "cache save failed", e)
        }
    }

    // ---------- Analysis ----------

    /** Decodes the file and feeds the sound to [Features], chunk by chunk (nothing big in memory). */
    private suspend fun analyze(path: String, gentle: Boolean): Analysis? {
        val ex = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            ex.setDataSource(path)
            val track = (0 until ex.trackCount).firstOrNull {
                ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: return null
            ex.selectTrack(track)
            val format = ex.getTrackFormat(track)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: return null
            var sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var isFloat = false

            val c = MediaCodec.createDecoderByType(mime)
            codec = c
            c.configure(format, null, null, 0)
            c.start()

            var features = Features(sampleRate)
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var chunks = 0
            while (true) {
                if (!inputDone) {
                    val i = c.dequeueInputBuffer(10_000)
                    if (i >= 0) {
                        val buf = c.getInputBuffer(i)!!
                        val n = ex.readSampleData(buf, 0)
                        if (n < 0) {
                            c.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            c.queueInputBuffer(i, 0, n, ex.sampleTime, 0)
                            ex.advance()
                        }
                    }
                }
                val o = c.dequeueOutputBuffer(info, 10_000)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val f = c.outputFormat
                    sampleRate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    isFloat = f.containsKey("pcm-encoding") && f.getInteger("pcm-encoding") == 4 // ENCODING_PCM_FLOAT
                    if (features.isEmpty) features = Features(sampleRate)
                } else if (o >= 0) {
                    val buf = c.getOutputBuffer(o)
                    if (buf != null && info.size > 0) {
                        buf.position(info.offset)
                        buf.limit(info.offset + info.size)
                        buf.order(ByteOrder.nativeOrder())
                        if (isFloat) {
                            val fb = buf.asFloatBuffer()
                            while (fb.remaining() >= channels) {
                                var s = 0f
                                for (ch in 0 until channels) s += fb.get()
                                features.add(s / channels)
                            }
                        } else {
                            val sb = buf.asShortBuffer()
                            while (sb.remaining() >= channels) {
                                var s = 0f
                                for (ch in 0 until channels) s += sb.get()
                                features.add(s / (channels * 32768f))
                            }
                        }
                    }
                    c.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                    // let the rest of the phone breathe
                    if (++chunks % 64 == 0) {
                        coroutineContext.ensureActive()
                        if (gentle) Thread.sleep(2)
                    }
                }
            }
            return features.result()
        } catch (e: Exception) {
            Log.w(TAG, "decode failed: $path", e)
            return null
        } finally {
            try { codec?.stop() } catch (_: Exception) {}
            try { codec?.release() } catch (_: Exception) {}
            ex.release()
        }
    }
}

/**
 * Streaming feature extractor. The sound is first slowed down to ~11 kHz (enough for beats
 * and notes), then every 256 samples (~23 ms) we store how loud the track is and how loud
 * the bass is. Every ~0.37 s we look at which notes sound (for the key).
 */
private class Features(inputRate: Int) {
    private val decim = max(1, (inputRate / 11025f).roundToInt())
    private val rate = inputRate.toFloat() / decim
    private val fps = rate / HOP

    private var decimSum = 0f
    private var decimCount = 0

    private val bassAlpha = 1f - exp(-2f * PI.toFloat() * 150f / rate)
    private var bassLp = 0f
    private var hopEnergy = 0f
    private var hopBass = 0f
    private var hopCount = 0

    private val env = FloatList()
    private val bassEnv = FloatList()

    private val ring = FloatArray(FFT)
    private var ringPos = 0
    private var hopsSinceChroma = 0
    private val chroma = DoubleArray(12)
    private val re = FloatArray(FFT)
    private val im = FloatArray(FFT)
    private val window = FloatArray(FFT) { (0.5 - 0.5 * cos(2 * PI * it / (FFT - 1))).toFloat() }
    private val binPc = IntArray(FFT / 2) { k ->
        val f = k * rate / FFT
        if (f < 100f || f > 2000f) -1
        else ((12 * log2(f / 440f)).roundToInt() + 9 + 1200) % 12 // C = 0
    }

    val isEmpty: Boolean get() = env.size == 0 && decimCount == 0

    fun add(sample: Float) {
        decimSum += sample
        if (++decimCount < decim) return
        val x = decimSum / decim
        decimSum = 0f
        decimCount = 0

        bassLp += bassAlpha * (x - bassLp)
        hopEnergy += x * x
        hopBass += bassLp * bassLp
        ring[ringPos] = x
        ringPos = (ringPos + 1) % FFT

        if (++hopCount == HOP) {
            env.add(sqrt(hopEnergy / HOP))
            bassEnv.add(sqrt(hopBass / HOP))
            hopEnergy = 0f
            hopBass = 0f
            hopCount = 0
            if (++hopsSinceChroma >= 16 && env.size * HOP >= FFT) {
                hopsSinceChroma = 0
                addChroma()
            }
        }
    }

    private fun addChroma() {
        for (i in 0 until FFT) {
            re[i] = ring[(ringPos + i) % FFT] * window[i]
            im[i] = 0f
        }
        fft(re, im)
        for (k in 1 until FFT / 2) {
            val pc = binPc[k]
            if (pc < 0) continue
            chroma[pc] += sqrt(sqrt((re[k] * re[k] + im[k] * im[k]).toDouble()))
        }
    }

    fun result(): Analysis? {
        val n = env.size
        if (n < fps * 20) return null // shorter than 20 s: nothing to mix
        val e = env.toArray()
        val msPerFrame = 1000f / fps
        fun ms(frame: Float) = (frame * msPerFrame).toLong()

        // --- silence at the edges ---
        val peak = e.max()
        val silence = peak * 0.02f
        val first = e.indexOfFirst { it > silence }.coerceAtLeast(0)
        val last = e.indexOfLast { it > silence }.let { if (it < 0) n - 1 else it }

        // --- intro / outro: where the smoothed loudness reaches the loud level ---
        val smooth = movingAverage(e, (fps * 2).toInt())
        val sorted = smooth.copyOfRange(first, last + 1).sorted()
        val loud = sorted[(sorted.size * 0.7f).toInt().coerceIn(0, sorted.size - 1)]
        var introEnd = (first..last).firstOrNull { smooth[it] >= loud * 0.75f } ?: first
        var outroStart = (last downTo first).firstOrNull { smooth[it] >= loud * 0.75f } ?: last
        if (outroStart < introEnd) { introEnd = first; outroStart = last }

        // --- onset curve: sudden rises of the bass (kicks) and of the whole sound ---
        val b = bassEnv.toArray()
        val onset = FloatArray(n)
        for (i in 1 until n) {
            val db = ln(1f + 100f * b[i]) - ln(1f + 100f * b[i - 1])
            val de = ln(1f + 100f * e[i]) - ln(1f + 100f * e[i - 1])
            onset[i] = max(0f, db) + 0.5f * max(0f, de)
        }
        val local = movingAverage(onset, (fps / 2).toInt())
        for (i in 0 until n) onset[i] = max(0f, onset[i] - local[i])

        // --- tempo: which beat spacing repeats the most (autocorrelation) ---
        val minLag = (fps * 60 / 200).toInt()
        val maxLag = (fps * 60 / 60).toInt()
        val acf = FloatArray(maxLag + 2)
        var zero = 0f
        for (i in first..last) zero += onset[i] * onset[i]
        for (lag in minLag - 1..maxLag + 1) {
            var s = 0f
            var i = first
            while (i + lag <= last) { s += onset[i] * onset[i + lag]; i++ }
            acf[lag] = s
        }
        var bestLag = -1
        var bestScore = 0f
        for (lag in minLag..maxLag) {
            val bpm = 60f * fps / lag
            val octave = log2(bpm / 120f)
            val score = acf[lag] * exp(-0.5f * (octave / 0.9f) * (octave / 0.9f))
            if (score > bestScore && acf[lag] >= acf[lag - 1] && acf[lag] >= acf[lag + 1]) {
                bestScore = score; bestLag = lag
            }
        }
        var bpm = 0f
        var conf = 0f
        var beatMs = 0L
        if (bestLag > 0 && zero > 0f) {
            // sub-frame accuracy: fit a parabola through the peak
            val y0 = acf[bestLag - 1]; val y1 = acf[bestLag]; val y2 = acf[bestLag + 1]
            val den = y0 - 2 * y1 + y2
            val shift = if (abs(den) > 1e-9f) (0.5f * (y0 - y2) / den).coerceIn(-0.5f, 0.5f) else 0f
            val period = bestLag + shift
            bpm = 60f * fps / period
            conf = (acf[bestLag] / zero).coerceIn(0f, 1f) * 2.5f
            conf = conf.coerceAtMost(1f)

            // --- beat phase: shift a comb with that spacing until it hits the most kicks ---
            var bestPhase = 0
            var bestSum = -1f
            for (phase in 0 until ceil(period).toInt()) {
                var s = 0f
                var t = first + phase.toFloat()
                while (t < last) { s += onset[t.toInt()]; t += period }
                if (s > bestSum) { bestSum = s; bestPhase = phase }
            }
            beatMs = ms(first + bestPhase.toFloat())
            while (bpm < 80f) bpm *= 2f
            while (bpm >= 170f) bpm /= 2f
        }

        val info = TrackInfo(
            bpm = bpm,
            confidence = conf,
            beatMs = beatMs,
            startMs = ms(first.toFloat()),
            introEndMs = ms(introEnd.toFloat()),
            outroStartMs = ms(outroStart.toFloat()),
            endMs = ms(last + 1f),
            key = detectKey(),
        )
        return Analysis(info, makeWave(e, b))
    }

    /** ~21 values per second, each the loudest of 2 frames, scaled to the track's own peak. */
    private fun makeWave(e: FloatArray, b: FloatArray): Wave {
        val n = e.size / 2
        val full = FloatArray(n) { max(e[it * 2], e[it * 2 + 1]) }
        val bass = FloatArray(n) { max(b[it * 2], b[it * 2 + 1]) }
        fun bytes(a: FloatArray): ByteArray {
            val peak = (a.maxOrNull() ?: 0f).coerceAtLeast(1e-6f)
            return ByteArray(a.size) { (sqrt(a[it] / peak) * 255f).toInt().coerceIn(0, 255).toByte() }
        }
        return Wave(fps / 2f, bytes(full), bytes(bass))
    }

    /** Compares the notes heard with typical major / minor key profiles (Krumhansl). */
    private fun detectKey(): Int {
        if (chroma.sum() <= 0.0) return -1
        var best = -1
        var bestR = -2.0
        for (mode in 0..1) {
            val profile = if (mode == 0) MAJOR else MINOR
            for (tonic in 0 until 12) {
                val r = correlation(DoubleArray(12) { chroma[(it + tonic) % 12] }, profile)
                if (r > bestR) { bestR = r; best = tonic + 12 * mode }
            }
        }
        return best
    }

    private fun correlation(a: DoubleArray, b: DoubleArray): Double {
        val ma = a.average(); val mb = b.average()
        var num = 0.0; var da = 0.0; var db = 0.0
        for (i in a.indices) {
            num += (a[i] - ma) * (b[i] - mb)
            da += (a[i] - ma) * (a[i] - ma)
            db += (b[i] - mb) * (b[i] - mb)
        }
        return if (da == 0.0 || db == 0.0) 0.0 else num / sqrt(da * db)
    }

    private fun movingAverage(x: FloatArray, width: Int): FloatArray {
        val w = max(1, width)
        val out = FloatArray(x.size)
        var sum = 0f
        for (i in x.indices) {
            sum += x[i]
            if (i >= w) sum -= x[i - w]
            out[i] = sum / min(i + 1, w)
        }
        // centre it (otherwise everything is late by half the window)
        val half = w / 2
        return FloatArray(x.size) { out[min(x.size - 1, it + half)] }
    }

    private fun fft(re: FloatArray, im: FloatArray) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
            j = j xor bit
            if (i < j) {
                var t = re[i]; re[i] = re[j]; re[j] = t
                t = im[i]; im[i] = im[j]; im[j] = t
            }
        }
        var len = 2
        while (len <= n) {
            val ang = -2 * PI / len
            val wr = cos(ang).toFloat(); val wi = sin(ang).toFloat()
            var i = 0
            while (i < n) {
                var cr = 1f; var ci = 0f
                for (k in 0 until len / 2) {
                    val a = i + k; val b = a + len / 2
                    val xr = re[b] * cr - im[b] * ci
                    val xi = re[b] * ci + im[b] * cr
                    re[b] = re[a] - xr; im[b] = im[a] - xi
                    re[a] += xr; im[a] += xi
                    val ncr = cr * wr - ci * wi
                    ci = cr * wi + ci * wr
                    cr = ncr
                }
                i += len
            }
            len = len shl 1
        }
    }

    companion object {
        const val HOP = 256
        const val FFT = 4096
        val MAJOR = doubleArrayOf(6.35, 2.23, 3.48, 2.33, 4.38, 4.09, 2.52, 5.19, 2.39, 3.66, 2.29, 2.88)
        val MINOR = doubleArrayOf(6.33, 2.68, 3.52, 5.38, 2.60, 3.53, 2.54, 4.75, 3.98, 2.69, 3.34, 3.17)
    }
}

/** Growable float array without boxing (a 5-minute track = ~13 000 values). */
private class FloatList {
    private var data = FloatArray(8192)
    var size = 0
        private set

    fun add(v: Float) {
        if (size == data.size) data = data.copyOf(size * 2)
        data[size++] = v
    }

    fun toArray(): FloatArray = data.copyOf(size)
}
