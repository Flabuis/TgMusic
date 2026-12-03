package com.flabuis.tgmusic.player

import com.flabuis.tgmusic.data.MixEdit
import com.flabuis.tgmusic.data.MixStyle
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToLong

/** How one transition goes. Times are positions in the OLD track. */
class MixPlan(
    val itemId: String,
    val nextId: String,
    val startAt: Long,
    val length: Long,
    /** Never AUTO here. CUSTOM = play the edit's lines. */
    val style: MixStyle,
    /** Where the next track starts (on its beat, after its leading silence). */
    val nextStart: Long,
    /** Speed of the next track while they overlap, so its tempo matches. 1 = as is. */
    val speed: Float,
    /** Beat length of the old track, 0 = unknown. */
    val beatMs: Float,
)

/** Works out where and how two tracks are mixed. Shared by the player and the editor. */
object MixPlanner {
    /** Used for bars and dragging when the tempo is unknown. */
    const val FALLBACK_BEAT = 500f

    /** Speed for the next track so both play at the same tempo, or null if they're too far apart. */
    fun tempoMatch(a: TrackInfo, b: TrackInfo): Float? {
        if (!a.confident || !b.confident) return null
        return listOf(b.bpm, b.bpm * 2, b.bpm / 2)
            .map { a.bpm / it }
            .filter { abs(it - 1f) <= 0.08f }
            .minByOrNull { abs(it - 1f) }
    }

    /** What "Авто" turns into for this pair. */
    fun autoStyle(a: TrackInfo, b: TrackInfo): MixStyle {
        val speed = tempoMatch(a, b)
        return when {
            speed != null && a.keyFits(b) -> MixStyle.BLEND
            speed != null -> MixStyle.RISE
            a.confident -> MixStyle.ECHO
            else -> MixStyle.FADE
        }
    }

    fun defaultBars(style: MixStyle): Int = when (style) {
        MixStyle.BLEND, MixStyle.RISE, MixStyle.CUSTOM -> 4
        else -> 2
    }

    /**
     * [duration] of the old track; [globalStyle] from the settings; [edit] = hand-made
     * transition for this pair, if there is one.
     */
    fun plan(
        curId: String,
        nextId: String,
        duration: Long,
        a: TrackInfo,
        b: TrackInfo,
        globalStyle: MixStyle,
        edit: MixEdit?,
    ): MixPlan? {
        val end = if (a.endMs in 1..duration) a.endMs else duration
        val speed = tempoMatch(a, b)
        val chosen = edit?.style ?: globalStyle
        val style = if (chosen == MixStyle.AUTO) autoStyle(a, b) else chosen
        val beat = if (a.confident) a.beatLenMs else 0f
        val gridBeat = if (beat > 0f) beat else FALLBACK_BEAT
        val bars = edit?.bars?.takeIf { it > 0 } ?: defaultBars(style)
        val want = (gridBeat * 4 * bars).toLong().coerceIn(1500L, 40_000L)

        // Start at the outro if it's about the right place, otherwise just before the end.
        var start = end - want
        if (a.outroStartMs in (end - want * 3 / 2)..(end - want / 2)) start = a.outroStartMs
        if (beat > 0f) {
            // snap to the bar (4 beats), so phrases line up
            val bar = beat * 4
            start = (a.beatMs + Math.round((start - a.beatMs) / bar) * bar).toLong()
            while (end - start < minOf(2500L, want)) start -= bar.toLong()
        }
        // hand-made shift (dragging the waves in the editor)
        if (edit != null && edit.shiftBeats != 0) start += (edit.shiftBeats * gridBeat).roundToLong()
        start = start.coerceAtMost(end - 1000)
        if (start < 15_000) return null
        val length = minOf(want, duration - start).coerceAtLeast(1000L)

        var nextStart = b.startMs
        if (b.confident) {
            val nb = b.beatLenMs
            nextStart = (b.beatMs + ceil((b.startMs - b.beatMs) / nb) * nb).toLong()
        }
        return MixPlan(curId, nextId, start, length, style, nextStart.coerceAtLeast(0L), speed ?: 1f, beat)
    }
}
