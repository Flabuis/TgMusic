package com.flabuis.tgmusic.data

import android.content.Context
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** One point of an automation line: x = 0..1 across the transition, y = 0..1 (1 = full). */
data class Pt(val x: Float, val y: Float)

/** The six lines of a transition: volume, bass and highs, for the old and the new track. */
enum class MixParam(val title: String) {
    VOLUME("Громкость"),
    BASS("Басы"),
    HIGHS("Верха"),
}

/**
 * Hand-made transition between two particular tracks (the Mix editor).
 * [style] = a preset, or [MixStyle.CUSTOM] = play [curves] as drawn.
 */
data class MixEdit(
    val style: MixStyle = MixStyle.AUTO,
    /** Length in bars (1 bar = 4 beats). 0 = automatic. */
    val bars: Int = 0,
    /** Shift of the transition against the automatic place, in beats (+ = later). */
    val shiftBeats: Int = 0,
    /** Keys: "old_VOLUME", "new_BASS"... Only used when [style] is CUSTOM. */
    val curves: Map<String, List<Pt>> = emptyMap(),
) {
    fun curve(new: Boolean, p: MixParam): List<Pt> =
        curves[key(new, p)] ?: MixCurves.of(MixStyle.FADE)[key(new, p)]!!

    companion object {
        fun key(new: Boolean, p: MixParam) = (if (new) "new_" else "old_") + p.name
    }
}

/** Lines that show (and, for "Своё", start from) each preset. Always 4 points per line. */
object MixCurves {
    private fun line(vararg v: Float) = listOf(Pt(v[0], v[1]), Pt(v[2], v[3]), Pt(v[4], v[5]), Pt(v[6], v[7]))
    val FLAT = line(0f, 1f, 0.33f, 1f, 0.66f, 1f, 1f, 1f)
    private val DOWN = line(0f, 1f, 0.33f, 0.87f, 0.66f, 0.5f, 1f, 0f)
    private val UP = line(0f, 0f, 0.33f, 0.5f, 0.66f, 0.87f, 1f, 1f)

    fun of(style: MixStyle): Map<String, List<Pt>> {
        val m = HashMap<String, List<Pt>>()
        for (p in MixParam.entries) {
            m[MixEdit.key(false, p)] = FLAT
            m[MixEdit.key(true, p)] = FLAT
        }
        fun set(new: Boolean, p: MixParam, l: List<Pt>) { m[MixEdit.key(new, p)] = l }
        when (style) {
            MixStyle.BLEND -> {
                set(false, MixParam.VOLUME, line(0f, 1f, 0.6f, 1f, 0.8f, 0.7f, 1f, 0f))
                set(true, MixParam.VOLUME, line(0f, 0f, 0.2f, 0.7f, 0.45f, 1f, 1f, 1f))
                set(false, MixParam.BASS, line(0f, 1f, 0.48f, 1f, 0.52f, 0f, 1f, 0f))
                set(true, MixParam.BASS, line(0f, 0f, 0.48f, 0f, 0.52f, 1f, 1f, 1f))
            }
            MixStyle.RISE -> {
                set(false, MixParam.VOLUME, line(0f, 1f, 0.55f, 1f, 0.8f, 0.7f, 1f, 0f))
                set(true, MixParam.VOLUME, line(0f, 0f, 0.25f, 0.7f, 0.5f, 1f, 1f, 1f))
                set(false, MixParam.BASS, line(0f, 1f, 0.3f, 0.6f, 0.9f, 0f, 1f, 0f))
                set(true, MixParam.HIGHS, line(0f, 0f, 0.4f, 0.4f, 0.75f, 1f, 1f, 1f))
            }
            MixStyle.ECHO -> {
                set(false, MixParam.VOLUME, line(0f, 1f, 0.1f, 1f, 0.3f, 0.35f, 1f, 0f))
                set(true, MixParam.VOLUME, line(0f, 0f, 0.2f, 0f, 0.55f, 1f, 1f, 1f))
            }
            else -> {
                set(false, MixParam.VOLUME, DOWN)
                set(true, MixParam.VOLUME, UP)
            }
        }
        return m
    }

    /** Ready-made shapes for one parameter (dropdown in the editor). */
    enum class Shape(val title: String) {
        SMOOTH("Плавно"),
        SWAP("Обмен посередине"),
        EARLY("Рано"),
        LATE("Поздно"),
        NONE("Без изменений"),
    }

    fun shape(s: Shape, new: Boolean): List<Pt> {
        val l = when (s) {
            Shape.SMOOTH -> DOWN
            Shape.SWAP -> line(0f, 1f, 0.48f, 1f, 0.52f, 0f, 1f, 0f)
            Shape.EARLY -> line(0f, 1f, 0.1f, 0.6f, 0.3f, 0f, 1f, 0f)
            Shape.LATE -> line(0f, 1f, 0.7f, 1f, 0.9f, 0.4f, 1f, 0f)
            Shape.NONE -> FLAT
        }
        // the new track does the mirror image: comes in where the old one goes out
        return if (new && s != Shape.NONE) l.map { Pt(it.x, 1f - it.y) } else l
    }

    /** Value of a line at [x] (straight segments between the points). */
    fun valueAt(line: List<Pt>, x: Float): Float {
        if (line.isEmpty()) return 1f
        if (x <= line.first().x) return line.first().y
        for (i in 1 until line.size) {
            val a = line[i - 1]
            val b = line[i]
            if (x <= b.x) {
                val span = b.x - a.x
                return if (span <= 1e-6f) b.y else a.y + (b.y - a.y) * (x - a.x) / span
            }
        }
        return line.last().y
    }
}

/** Saved transitions between pairs of tracks, plus the unsaved one open in the editor. */
object MixEdits {
    private const val TAG = "MixEdits"
    private lateinit var file: File

    private val _saved = MutableStateFlow<Map<String, MixEdit>>(emptyMap())
    val saved: StateFlow<Map<String, MixEdit>> = _saved

    /** (from, to, edit) being tweaked in the editor right now: the player uses it for the preview. */
    @Volatile var draft: Triple<String, String, MixEdit>? = null

    private fun pairKey(from: String, to: String) = "$from>$to"

    fun init(context: Context) {
        file = File(context.filesDir, "mix_edits.json")
        try {
            if (!file.exists()) return
            val root = JSONObject(file.readText())
            val map = HashMap<String, MixEdit>()
            for (k in root.keys()) {
                val o = root.getJSONObject(k)
                val curves = HashMap<String, List<Pt>>()
                o.optJSONObject("curves")?.let { c ->
                    for (ck in c.keys()) {
                        val arr = c.getJSONArray(ck)
                        curves[ck] = (0 until arr.length()).map {
                            val p = arr.getJSONArray(it)
                            Pt(p.getDouble(0).toFloat(), p.getDouble(1).toFloat())
                        }
                    }
                }
                map[k] = MixEdit(
                    style = MixStyle.entries.firstOrNull { it.name == o.optString("style") } ?: MixStyle.AUTO,
                    bars = o.optInt("bars"),
                    shiftBeats = o.optInt("shift"),
                    curves = curves,
                )
            }
            _saved.value = map
        } catch (e: Exception) {
            Log.w(TAG, "load failed", e)
        }
    }

    fun get(from: String, to: String): MixEdit? = _saved.value[pairKey(from, to)]

    /** What the player should use for this pair: the open draft first, then the saved one. */
    fun effective(from: String, to: String): MixEdit? {
        val d = draft
        if (d != null && d.first == from && d.second == to) return d.third
        return get(from, to)
    }

    fun save(from: String, to: String, edit: MixEdit) {
        _saved.value = _saved.value + (pairKey(from, to) to edit)
        write()
    }

    fun remove(from: String, to: String) {
        _saved.value = _saved.value - pairKey(from, to)
        write()
    }

    private fun write() {
        if (!::file.isInitialized) return
        try {
            val root = JSONObject()
            for ((k, e) in _saved.value) {
                val curves = JSONObject()
                for ((ck, line) in e.curves) {
                    curves.put(ck, JSONArray().apply {
                        line.forEach { put(JSONArray().put(it.x.toDouble()).put(it.y.toDouble())) }
                    })
                }
                root.put(k, JSONObject()
                    .put("style", e.style.name)
                    .put("bars", e.bars)
                    .put("shift", e.shiftBeats)
                    .put("curves", curves))
            }
            val tmp = File(file.path + ".tmp")
            tmp.writeText(root.toString())
            tmp.renameTo(file)
        } catch (e: Exception) {
            Log.w(TAG, "save failed", e)
        }
    }
}
