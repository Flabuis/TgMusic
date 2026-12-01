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

    fun neutral() {
        highPassHz = 0f
        lowPassHz = 0f
        dry = 1f
        echoSend = 0f
        echoWet = 0f
    }

    private val idle get() = highPassHz <= 0f && lowPassHz <= 0f && dry == 1f && echoWet == 0f

    private var sampleRate = 44100
    private var channels = 2
    private var isFloat = false
    private var wasIdle = true

    private var hpFor = -1f
    private var lpFor = -1f
    private val hp = FloatArray(5)
    private val lp = FloatArray(5)
    /** Per channel: x1, x2, y1, y2 for the high-pass, then the same for the low-pass. */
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
        hist = FloatArray(channels * 8)
        delayLen = sampleRate * 2 // up to 2 s of echo
        delay = FloatArray(delayLen * channels)
        writePos = 0
        hpFor = -1f
        lpFor = -1f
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
        }
        val hpHz = highPassHz
        val lpHz = lowPassHz
        if (hpHz > 0f && hpHz != hpFor) { design(hp, hpHz, true); hpFor = hpHz }
        if (lpHz > 0f && lpHz != lpFor) { design(lp, lpHz, false); lpFor = lpHz }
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
                var x = if (isFloat) input.float else input.short / 32768f
                val h = c * 8
                if (useHp) {
                    val y = hp[0] * x + hp[1] * hist[h] + hp[2] * hist[h + 1] - hp[3] * hist[h + 2] - hp[4] * hist[h + 3]
                    hist[h + 1] = hist[h]; hist[h] = x
                    hist[h + 3] = hist[h + 2]; hist[h + 2] = y
                    x = y
                }
                if (useLp) {
                    val y = lp[0] * x + lp[1] * hist[h + 4] + lp[2] * hist[h + 5] - lp[3] * hist[h + 6] - lp[4] * hist[h + 7]
                    hist[h + 5] = hist[h + 4]; hist[h + 4] = x
                    hist[h + 7] = hist[h + 6]; hist[h + 6] = y
                    x = y
                }
                val base = c * delayLen
                val echo = delay[base + readPos]
                delay[base + writePos] = x * send + echo * fb
                var y = x * dryG + echo * wet
                y = y.coerceIn(-1f, 1f)
                if (isFloat) out.putFloat(y) else out.putShort((y * 32767f).toInt().toShort())
            }
            writePos = (writePos + 1) % delayLen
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
