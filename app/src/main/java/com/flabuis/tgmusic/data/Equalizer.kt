package com.flabuis.tgmusic.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.max
import kotlin.math.pow

/** Ready-made settings, in dB for each of the 10 bands. */
enum class EqPreset(val title: String, val gains: List<Float>?) {
    FLAT("Ровно", List(10) { 0f }),
    BASS("Бас-буст", listOf(6f, 5.5f, 4.5f, 2.5f, 0.5f, 0f, 0f, 0f, 0f, 0f)),
    VOCAL("Вокал", listOf(-2f, -2f, -1f, 1f, 3f, 4f, 3.5f, 2f, 0f, -1f)),
    ELECTRO("Электроника", listOf(4.5f, 4f, 1.5f, 0f, -2f, 1f, 0.5f, 1.5f, 4f, 4.5f)),
    ROCK("Рок", listOf(4f, 3f, 2f, 0.5f, -1f, -1f, 1f, 2.5f, 3.5f, 4f)),
    CAR("В машине", listOf(4f, 3.5f, 2f, 0f, -1f, 0f, 1f, 2.5f, 3f, 3f)),
    CUSTOM("Свой", null),
}

/** What the audio thread reads: one immutable object, swapped whole on every change. */
class EqState(val enabled: Boolean, val gains: FloatArray) {
    /** Turned down a bit when bands are boosted, so loud parts don't crackle. */
    val preamp: Float = 10f.pow(-max(0f, gains.maxOrNull() ?: 0f) * 0.75f / 20f)
    val active: Boolean get() = enabled && gains.any { it != 0f }
}

/** 10-band equalizer settings. The sound itself is processed in player/EqProcessor. */
object Equalizer {
    val FREQS = floatArrayOf(31f, 62f, 125f, 250f, 500f, 1000f, 2000f, 4000f, 8000f, 16000f)
    val LABELS = listOf("31", "62", "125", "250", "500", "1к", "2к", "4к", "8к", "16к")
    const val MAX_DB = 12f

    private lateinit var ctx: Context

    private val _enabled = MutableStateFlow(false)
    val enabled: StateFlow<Boolean> = _enabled
    private val _gains = MutableStateFlow(List(10) { 0f })
    val gains: StateFlow<List<Float>> = _gains
    private val _preset = MutableStateFlow(EqPreset.FLAT)
    val preset: StateFlow<EqPreset> = _preset

    @Volatile var state = EqState(false, FloatArray(10))
        private set

    fun init(context: Context) {
        ctx = context.applicationContext
        val p = prefs()
        _enabled.value = p.getBoolean("on", false)
        _gains.value = p.getString("gains", null)?.split(',')?.mapNotNull { it.toFloatOrNull() }
            ?.takeIf { it.size == 10 } ?: List(10) { 0f }
        _preset.value = EqPreset.entries.firstOrNull { it.name == p.getString("preset", null) } ?: EqPreset.FLAT
        publish()
    }

    fun setEnabled(on: Boolean) {
        _enabled.value = on
        publish()
        save()
    }

    /** While dragging a band. Call [save] when the finger is lifted. */
    fun setGain(band: Int, db: Float) {
        _gains.value = _gains.value.toMutableList().also { it[band] = db.coerceIn(-MAX_DB, MAX_DB) }
        _preset.value = EqPreset.CUSTOM
        if (!_enabled.value) _enabled.value = true // touching a band means you want to hear it
        publish()
    }

    fun applyPreset(p: EqPreset) {
        val g = p.gains ?: return
        _gains.value = g
        _preset.value = p
        if (p != EqPreset.FLAT) _enabled.value = true
        publish()
        save()
    }

    private fun publish() {
        state = EqState(_enabled.value, _gains.value.toFloatArray())
    }

    fun save() {
        prefs().edit()
            .putBoolean("on", _enabled.value)
            .putString("gains", _gains.value.joinToString(","))
            .putString("preset", _preset.value.name)
            .apply()
    }

    private fun prefs() = ctx.getSharedPreferences("equalizer", Context.MODE_PRIVATE)
}
