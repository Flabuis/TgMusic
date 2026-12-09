package com.flabuis.tgmusic.player

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Effects for track transitions (Mix): a high-pass filter (cuts the bass), a low-pass filter
 * (makes the sound muffled) and an echo. Each player has its own copy; the mixer moves the
 * knobs while two tracks overlap. With all knobs at rest the sound passes untouched.
 */
@UnstableApi
class MixFx : BaseAudioProcessor() {
    /** Cut everything below this frequency, Hz. 0 = off. */
    @Volatile var highPassHz = 0f
    /** Cut everything above this frequency, Hz. 0 = off. */
    @Volatile var lowPassHz = 0f
    /** Volume of the original sound (the echo is mixed on top). */
    @Volatile var dry = 1f
    /** How much of the sound goes into the echo. */
    @Volatile var echoSend = 0f
    /** Volume of the echo. */
    @Volatile var echoWet = 0f
    @Volatile var echoDelayMs = 375f
    @Volatile var echoFeedback = 0.5f
    /** Bass up/down (low shelf ~250 Hz), dB. 0 = untouched. */
    @Volatile var bassDb = 0f
    /** Highs up/down (high shelf ~2.5 kHz), dB. 0 = untouched. */
    @Volatile var highsDb = 0f

    fun neutral() {
        highPassHz = 0f
        lowPassHz = 0f
        bassDb = 0f
        highsDb = 0f
        dry = 1f
        echoSend = 0f
        echoWet = 0f
    }

    private val idle get() = highPassHz <= 0f && lowPassHz <= 0f && bassDb == 0f && highsDb == 0f && dry == 1f && echoWet == 0f

    private var sampleRate = 44100
    private var channels = 2
    private var isFloat = false
    private var wasIdle = true
    /** Share of processed sound, 0..1: rises over ~10 ms when effects switch on, so no click. */
    private var mixIn = 1f

    private var hpFor = -1f
    private var lpFor = -1f
    private val hp = FloatArray(5)
    private val lp = FloatArray(5)
    private var lsFor = 1f
    private var hsFor = 1f
    private val ls = FloatArray(5)
    private val hs = FloatArray(5)
    /** Per channel: x1, x2, y1, y2 for the high-pass, low-pass, low shelf, high shelf. */
    private var hist = FloatArray(0)

    private var delay = FloatArray(0)
    private var delayLen = 0
    private var writePos = 0

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        val enc = inputAudioFormat.encoding
        if (enc != C.ENCODING_PCM_16BIT && enc != C.ENCODING_PCM_FLOAT) return AudioFormat.NOT_SET
        sampleRate = inputAudioFormat.sampleRate
        channels = inputAudioFormat.channelCount
        isFloat = enc == C.ENCODING_PCM_FLOAT
        hist = FloatArray(channels * 16)
        delayLen = sampleRate * 2 // up to 2 s of echo
        delay = FloatArray(delayLen * channels)
        writePos = 0
        hpFor = -1f
        lpFor = -1f
        lsFor = 1f
        hsFor = 1f
        return inputAudioFormat
    }

    /** RBJ biquad, 2nd order Butterworth (Q = 0.707). */
    private fun design(out: FloatArray, hz: Float, highPass: Boolean) {
        val f = hz.coerceIn(20f, sampleRate * 0.45f)
        val w0 = 2 * PI * f / sampleRate
        val alpha = sin(w0) / (2 * 0.7071)
        val cw = cos(w0)
        val a0 = 1 + alpha
        if (highPass) {
            out[0] = ((1 + cw) / 2 / a0).toFloat()
            out[1] = (-(1 + cw) / a0).toFloat()
            out[2] = out[0]
        } else {
            out[0] = ((1 - cw) / 2 / a0).toFloat()
            out[1] = ((1 - cw) / a0).toFloat()
            out[2] = out[0]
        }
        out[3] = (-2 * cw / a0).toFloat()
        out[4] = ((1 - alpha) / a0).toFloat()
    }

    /** RBJ shelf (slope 1): boosts or cuts everything below / above [hz] by [db]. */
    private fun designShelf(out: FloatArray, hz: Float, db: Float, high: Boolean) {
        val a = Math.pow(10.0, db / 40.0)
        val w0 = 2 * PI * hz.coerceIn(20f, sampleRate * 0.45f) / sampleRate
        val cw = cos(w0)
        val alpha = sin(w0) / 2 * Math.sqrt(2.0)
        val sq = 2 * Math.sqrt(a) * alpha
        val b0: Double; val b1: Double; val b2: Double; val a0: Double; val a1: Double; val a2: Double
        if (!high) {
            b0 = a * ((a + 1) - (a - 1) * cw + sq)
            b1 = 2 * a * ((a - 1) - (a + 1) * cw)
            b2 = a * ((a + 1) - (a - 1) * cw - sq)
            a0 = (a + 1) + (a - 1) * cw + sq
            a1 = -2 * ((a - 1) + (a + 1) * cw)
            a2 = (a + 1) + (a - 1) * cw - sq
        } else {
            b0 = a * ((a + 1) + (a - 1) * cw + sq)
            b1 = -2 * a * ((a - 1) + (a + 1) * cw)
            b2 = a * ((a + 1) + (a - 1) * cw - sq)
            a0 = (a + 1) - (a - 1) * cw + sq
            a1 = 2 * ((a - 1) - (a + 1) * cw)
            a2 = (a + 1) - (a - 1) * cw - sq
        }
        out[0] = (b0 / a0).toFloat(); out[1] = (b1 / a0).toFloat(); out[2] = (b2 / a0).toFloat()
        out[3] = (a1 / a0).toFloat(); out[4] = (a2 / a0).toFloat()
    }

    /** One biquad step for channel history at [h]. */
    private fun biquad(c: FloatArray, x: Float, h: Int): Float {
        val y = c[0] * x + c[1] * hist[h] + c[2] * hist[h + 1] - c[3] * hist[h + 2] - c[4] * hist[h + 3]
        hist[h + 1] = hist[h]; hist[h] = x
        hist[h + 3] = hist[h + 2]; hist[h + 2] = y
        return y
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size == 0) return
        val out = replaceOutputBuffer(size)
        if (idle || delayLen < 2) {
            wasIdle = true
            out.put(inputBuffer)
            out.flip()
            return
        }
        if (wasIdle) { // starting again: forget old filter and echo state
            wasIdle = false
            hist.fill(0f)
            delay.fill(0f)
            mixIn = 0f
        }
        val wetStep = 100f / sampleRate
        val hpHz = highPassHz
        val lpHz = lowPassHz
        if (hpHz > 0f && hpHz != hpFor) { design(hp, hpHz, true); hpFor = hpHz }
        if (lpHz > 0f && lpHz != lpFor) { design(lp, lpHz, false); lpFor = lpHz }
        val lsDb = bassDb
        val hsDb = highsDb
        if (lsDb != 0f && lsDb != lsFor) { designShelf(ls, 250f, lsDb, false); lsFor = lsDb }
        if (hsDb != 0f && hsDb != hsFor) { designShelf(hs, 2500f, hsDb, true); hsFor = hsDb }
        val useLs = lsDb != 0f
        val useHs = hsDb != 0f
        val useHp = hpHz > 0f
        val useLp = lpHz > 0f
        val dryG = dry
        val send = echoSend
        val wet = echoWet
        val fb = echoFeedback
        val d = (echoDelayMs * sampleRate / 1000f).toInt().coerceIn(1, delayLen - 1)

        val input = inputBuffer.order(ByteOrder.nativeOrder())
        val sampleBytes = if (isFloat) 4 else 2
        while (input.remaining() >= sampleBytes * channels) {
            val readPos = (writePos - d + delayLen) % delayLen
            for (c in 0 until channels) {
                val raw = if (isFloat) input.float else input.short / 32768f
                var x = raw
                val h = c * 16
                if (useHp) x = biquad(hp, x, h)
                if (useLp) x = biquad(lp, x, h + 4)
                if (useLs) x = biquad(ls, x, h + 8)
                if (useHs) x = biquad(hs, x, h + 12)
                val base = c * delayLen
                val echo = delay[base + readPos]
                delay[base + writePos] = x * send + echo * fb
                var y = x * dryG + echo * wet
                y = raw + (y - raw) * mixIn
                y = y.coerceIn(-1f, 1f)
                if (isFloat) out.putFloat(y) else out.putShort((y * 32767f).toInt().toShort())
            }
            writePos = (writePos + 1) % delayLen
            if (mixIn < 1f) mixIn = (mixIn + wetStep).coerceAtMost(1f)
        }
        out.flip()
    }

    override fun onFlush() {
        hist.fill(0f)
        delay.fill(0f)
    }

    override fun onReset() {
        hist = FloatArray(0)
        delay = FloatArray(0)
        delayLen = 0
    }
}
