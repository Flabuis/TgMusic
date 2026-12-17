package com.flabuis.tgmusic.desktop

import javafx.scene.media.AudioSpectrumListener
import javafx.scene.media.MediaPlayer
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Bass / loudness of what you hear right now (0..1), for the live background.
 *
 * JavaFX analyses the audio it is actually playing and reports a spectrum every [INTERVAL] seconds.
 * The lowest bands (up to ~170 Hz) are the bass, everything up to ~8 kHz is the overall energy.
 * Same auto gain as the phone app, so quiet and loud songs both move.
 */
object BassMeter {
    private const val BANDS = 256
    private const val INTERVAL = 0.02 // 20 ms, like the chunks on Android
    private const val THRESHOLD = -60

    @Volatile var bass = 0f
        private set
    @Volatile var energy = 0f
        private set
    /** Slow average: calm songs ~0.2, loud/fast ones ~0.8. */
    @Volatile var mood = 0.4f
        private set

    private var bassPeak = 0.05f
    private var energyPeak = 0.05f

    fun reset() {
        bass = 0f
        energy = 0f
    }

    /** Starts measuring [player]. Call on the JavaFX thread, before it plays. */
    fun attach(player: MediaPlayer) {
        player.audioSpectrumNumBands = BANDS
        player.audioSpectrumInterval = INTERVAL
        player.audioSpectrumThreshold = THRESHOLD
        player.audioSpectrumListener = AudioSpectrumListener { _, _, magnitudes, _ -> analyze(magnitudes) }
    }

    private fun analyze(db: FloatArray) {
        if (db.isEmpty()) return
        // Bands are evenly spread from 0 to half the sample rate: at 44.1 kHz each is ~86 Hz wide.
        val bassBands = 2
        val energyBands = (db.size * 0.37f).toInt().coerceAtLeast(bassBands + 1) // ~8 kHz
        var bassSum = 0.0
        var allSum = 0.0
        for (i in 0 until energyBands) {
            val a = amplitude(db[i])
            if (i < bassBands) bassSum += a * a
            allSum += a * a
        }
        val bassRms = sqrt(bassSum / bassBands).toFloat()
        val allRms = sqrt(allSum / energyBands).toFloat()
        bassPeak = max(bassRms, bassPeak * 0.997f).coerceAtLeast(0.01f)
        energyPeak = max(allRms, energyPeak * 0.998f).coerceAtLeast(0.01f)
        val b = (bassRms / bassPeak).coerceIn(0f, 1f)
        val e = (allRms / energyPeak).coerceIn(0f, 1f)
        bass = b * b
        energy = e
        mood += (e * (0.5f + 0.5f * sqrt(b)) - mood) * 0.004f
    }

    /** dB above the threshold -> linear 0..1; anything at the threshold is silence. */
    private fun amplitude(db: Float): Float =
        if (db <= THRESHOLD + 0.5f) 0f else 10.0.pow(db / 20.0).toFloat()
}
