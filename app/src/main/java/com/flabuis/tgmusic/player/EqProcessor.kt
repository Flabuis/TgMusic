package com.flabuis.tgmusic.player

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import com.flabuis.tgmusic.data.EqState
import com.flabuis.tgmusic.data.Equalizer
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/**
 * The equalizer itself: 10 peaking filters (one per band) applied to the sound before it goes
 * to the speaker. Our own, not Android's audiofx.Equalizer: that one differs from phone to phone
 * and would have to be re-attached to every new player during crossfade.
 */
@UnstableApi
class EqProcessor : BaseAudioProcessor() {
    private var sampleRate = 44100
    private var channels = 2
    private var isFloat = false

    private var applied: EqState? = null
    private val bands = Equalizer.FREQS.size
    /** Per band: b0, b1, b2, a1, a2 (already divided by a0). */
    private val coef = Array(bands) { FloatArray(5) }
    private val use = BooleanArray(bands)
    /** Per channel and band: x1, x2, y1, y2. */
    private var hist = FloatArray(0)

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        val enc = inputAudioFormat.encoding
        if (enc != C.ENCODING_PCM_16BIT && enc != C.ENCODING_PCM_FLOAT) return AudioFormat.NOT_SET
        sampleRate = inputAudioFormat.sampleRate
        channels = inputAudioFormat.channelCount
        isFloat = enc == C.ENCODING_PCM_FLOAT
        hist = FloatArray(channels * bands * 4)
        applied = null
        return inputAudioFormat
    }

    /** RBJ "peaking EQ" filter for each band, recomputed only when settings change. */
    private fun refresh(s: EqState) {
        if (s === applied) return
        applied = s
        val q = 1.41f // about one octave wide, bands are an octave apart
        for (b in 0 until bands) {
            val f = Equalizer.FREQS[b]
            val g = s.gains[b]
            use[b] = g != 0f && f < sampleRate * 0.45f
            if (!use[b]) continue
            val a = 10.0.pow(g / 40.0)
            val w0 = 2 * PI * f / sampleRate
            val alpha = sin(w0) / (2 * q)
            val cw = cos(w0)
            val a0 = 1 + alpha / a
            coef[b][0] = ((1 + alpha * a) / a0).toFloat()
            coef[b][1] = (-2 * cw / a0).toFloat()
            coef[b][2] = ((1 - alpha * a) / a0).toFloat()
            coef[b][3] = (-2 * cw / a0).toFloat()
            coef[b][4] = ((1 - alpha / a) / a0).toFloat()
        }
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size == 0) return
        val out = replaceOutputBuffer(size)
        val s = Equalizer.state
        if (!s.active) {
            out.put(inputBuffer)
            out.flip()
            return
        }
        refresh(s)
        val input = inputBuffer.order(ByteOrder.nativeOrder())
        val pre = s.preamp
        val sampleBytes = if (isFloat) 4 else 2
        while (input.remaining() >= sampleBytes * channels) {
            for (c in 0 until channels) {
                var x = if (isFloat) input.float else input.short / 32768f
                x *= pre
                var base = c * bands * 4
                for (b in 0 until bands) {
                    if (use[b]) {
                        val k = coef[b]
                        val y = k[0] * x + k[1] * hist[base] + k[2] * hist[base + 1] -
                            k[3] * hist[base + 2] - k[4] * hist[base + 3]
                        hist[base + 1] = hist[base]
                        hist[base] = x
                        hist[base + 3] = hist[base + 2]
                        hist[base + 2] = y
                        x = y
                    }
                    base += 4
                }
                x = x.coerceIn(-1f, 1f)
                if (isFloat) out.putFloat(x) else out.putShort((x * 32767f).toInt().toShort())
            }
        }
        out.flip()
    }

    // No reset on flush: ExoPlayer flushes the whole sound chain on every tempo change, and
    // filters restarted from silence in the middle of a song gave a click each time.

    override fun onReset() {
        applied = null
        hist = FloatArray(0)
    }
}
