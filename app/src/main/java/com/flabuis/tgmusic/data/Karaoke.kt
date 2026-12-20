package com.flabuis.tgmusic.data

import kotlin.math.min

/**
 * How much of a lyric line has been sung at a moment, in characters (fractional, so the
 * highlight glides). With word tags it follows them; otherwise it imitates singing.
 *
 * The imitation gives each vowel (≈ a syllable) most of the time and consonants a little, so
 * long words take longer than short ones. A line is "sung" at a believable pace and then
 * waits: an instrumental break before the next line doesn't stretch the fill over silence.
 */
object Karaoke {
    private const val VOWELS = "аеёиоуыэюяaeiouyäöüéèêàáíóúåæøіїєґ"
    /** Time of one syllable and the extra at the start of a line, for the guess. */
    private const val SYLLABLE_MS = 320L
    private const val LINE_EXTRA_MS = 350L
    /** Sound reaches the ears a little later than the player position says. */
    private const val LEAD_MS = 80L

    private fun weight(c: Char): Float = when {
        c.lowercaseChar() in VOWELS -> 1f
        c.isLetterOrDigit() -> 0.18f
        else -> 0.04f
    }

    private fun syllables(text: CharSequence): Int = text.count { it.lowercaseChar() in VOWELS }.coerceAtLeast(1)

    /** Characters of [line] sung at [posMs]. [nextMs] is when the next line starts, if any. */
    fun sungChars(line: LyricLine, nextMs: Long?, posMs: Long): Float {
        val text = line.text
        if (text.isEmpty()) return 0f
        val pos = posMs + LEAD_MS
        if (pos <= line.timeMs) return 0f
        line.words?.takeIf { it.isNotEmpty() }?.let { return fromWords(line, it, nextMs, pos) }

        val guess = syllables(text) * SYLLABLE_MS + LINE_EXTRA_MS
        val room = (nextMs ?: (line.timeMs + guess * 2)) - line.timeMs
        // never past the next line; a bit slower than the guess is fine for drawn-out singing
        val length = min(room * 0.95, guess * 1.3).coerceAtLeast(300.0)
        val f = ((pos - line.timeMs) / length).toFloat().coerceIn(0f, 1f)
        return charAt(text, 0, text.length, f)
    }

    private fun fromWords(line: LyricLine, words: List<LyricWord>, nextMs: Long?, pos: Long): Float {
        val i = words.indexOfLast { it.timeMs <= pos }
        if (i < 0) return 0f
        val w = words[i]
        if (w.end <= w.start) return w.start.toFloat() // end marker: everything before it is sung
        val wordText = line.text.subSequence(w.start, w.end)
        // a word lasts until the next one starts, but not much longer than it takes to sing it
        val nextStart = words.getOrNull(i + 1)?.timeMs ?: nextMs
        val cap = w.timeMs + syllables(wordText) * 450L + 250L
        val end = min(nextStart ?: cap, cap).coerceAtLeast(w.timeMs + 1)
        val f = ((pos - w.timeMs).toFloat() / (end - w.timeMs)).coerceIn(0f, 1f)
        return charAt(line.text, w.start, w.end, f)
    }

    /** Position between [from] and [to] where [f] of the "singing weight" is reached. */
    private fun charAt(text: String, from: Int, to: Int, f: Float): Float {
        if (f >= 1f) return to.toFloat()
        var total = 0f
        for (i in from until to) total += weight(text[i])
        val target = f * total
        var acc = 0f
        for (i in from until to) {
            val w = weight(text[i])
            if (acc + w >= target) return i + (target - acc) / w
            acc += w
        }
        return to.toFloat()
    }
}
