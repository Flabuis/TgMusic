package com.flabuis.tgmusic.data

import kotlin.math.min

/**
 * How much of a lyric line has been sung at a moment, in characters (fractional, so the
 * highlight glides). With word tags it follows them; otherwise it imitates singing.
 *
 * The imitation gives each syllable most of the time and consonants a little, so long words
 * take longer than short ones. The pace comes from the song itself ([tempo]); a line is sung
 * at that pace and then waits, so an instrumental break doesn't stretch the fill over silence.
 */
object Karaoke {
    private const val CYRILLIC_VOWELS = "аеёиоуыэюяіїєґ"
    private const val LATIN_VOWELS = "aeiouyäöüéèêàáíóúåæø"
    /** Fallback pace when the song gives nothing to measure (0.25-0.4 s a syllable). */
    const val DEFAULT_SYLLABLE_MS = 320L
    private const val MIN_SYLLABLE_MS = 250L
    private const val MAX_SYLLABLE_MS = 400L
    private const val LINE_EXTRA_MS = 250L
    /** Sound reaches the ears a little later than the player position says. */
    private const val LEAD_MS = 80L

    /**
     * Singing weight of each character: a syllable's vowel gets 1, consonants a little.
     * Cyrillic: every vowel is a syllable ("по-эт"). Latin: a group of vowels is one syllable
     * ("friend", "rain"), and a silent "e" at the end of a word doesn't count ("time").
     */
    private fun weights(text: CharSequence): FloatArray {
        val w = FloatArray(text.length)
        var i = 0
        while (i < text.length) {
            val c = text[i].lowercaseChar()
            w[i] = when {
                c in CYRILLIC_VOWELS -> 1f
                c in LATIN_VOWELS -> {
                    val prev = if (i > 0) text[i - 1].lowercaseChar() else ' '
                    val next = if (i + 1 < text.length) text[i + 1] else ' '
                    when {
                        prev in LATIN_VOWELS -> 0.18f // same syllable as the vowel before
                        c == 'e' && !next.isLetter() && isSilentE(text, i) -> 0.18f
                        else -> 1f
                    }
                }
                c.isLetterOrDigit() -> 0.18f
                else -> 0.04f
            }
            i++
        }
        return w
    }

    /** "time", "make": the final e is silent if the word has another syllable before it. */
    private fun isSilentE(text: CharSequence, at: Int): Boolean {
        if (at < 2) return false
        val before = text[at - 1].lowercaseChar()
        if (before in LATIN_VOWELS || !before.isLetter() || before == 'l') return false // "free", "little"
        var j = at - 2
        while (j >= 0 && text[j].isLetter()) {
            if (text[j].lowercaseChar() in LATIN_VOWELS) return true
            j--
        }
        return false
    }

    fun syllables(text: CharSequence): Int = weights(text).count { it >= 1f }.coerceAtLeast(1)

    /**
     * How long one syllable takes in this song: lines that run straight into the next one
     * (no long pause after them), their length divided by their syllables; the median of
     * those. Falls back to [DEFAULT_SYLLABLE_MS] when there's too little to measure.
     */
    fun tempo(lines: List<LyricLine>): Long {
        val samples = ArrayList<Double>()
        for (i in 0 until lines.size - 1) {
            val text = lines[i].text
            if (text.isBlank()) continue
            val syl = syllables(text)
            if (syl < 3) continue
            val gap = lines[i + 1].timeMs - lines[i].timeMs
            if (gap <= 0) continue
            val perSyl = gap.toDouble() / syl
            // a pause or a drawn-out note after the line: it says nothing about the pace
            if (perSyl > 700) continue
            samples += perSyl
        }
        if (samples.size < 4) return DEFAULT_SYLLABLE_MS
        samples.sort()
        val median = samples[samples.size / 2]
        // the gap also holds a breath between lines: the singing itself is a bit faster
        return (median * 0.9).toLong().coerceIn(MIN_SYLLABLE_MS / 2, MAX_SYLLABLE_MS * 2)
    }

    /**
     * Characters of [line] sung at [posMs]. [nextMs] is when the next line starts, if any;
     * [syllableMs] is the song's pace from [tempo].
     */
    fun sungChars(line: LyricLine, nextMs: Long?, posMs: Long, syllableMs: Long = DEFAULT_SYLLABLE_MS): Float {
        val text = line.text
        if (text.isEmpty()) return 0f
        val pos = posMs + LEAD_MS
        if (pos <= line.timeMs) return 0f
        line.words?.takeIf { it.isNotEmpty() }?.let { return fromWords(line, it, nextMs, pos, syllableMs) }

        val w = weights(text)
        val guess = w.count { it >= 1f }.coerceAtLeast(1) * syllableMs + LINE_EXTRA_MS
        val room = (nextMs ?: (line.timeMs + guess * 2)) - line.timeMs
        // never past the next line; a little slower than the guess is fine
        val length = min(room * 0.95, guess * 1.15).coerceAtLeast(300.0)
        val f = ((pos - line.timeMs) / length).toFloat().coerceIn(0f, 1f)
        return charAt(w, 0, text.length, f)
    }

    private fun fromWords(line: LyricLine, words: List<LyricWord>, nextMs: Long?, pos: Long, syllableMs: Long): Float {
        val i = words.indexOfLast { it.timeMs <= pos }
        if (i < 0) return 0f
        val word = words[i]
        if (word.end <= word.start) return word.start.toFloat() // end marker: everything before it is sung
        val w = weights(line.text)
        val syl = (word.start until word.end).count { w[it] >= 1f }.coerceAtLeast(1)
        // a word lasts until the next one starts, but not much longer than it takes to sing it
        val nextStart = words.getOrNull(i + 1)?.timeMs ?: nextMs
        val cap = word.timeMs + syl * syllableMs * 3 / 2 + 250L
        val end = min(nextStart ?: cap, cap).coerceAtLeast(word.timeMs + 1)
        val f = ((pos - word.timeMs).toFloat() / (end - word.timeMs)).coerceIn(0f, 1f)
        return charAt(w, word.start, word.end, f)
    }

    /** Position between [from] and [to] where [f] of the singing weight is reached. */
    private fun charAt(w: FloatArray, from: Int, to: Int, f: Float): Float {
        if (f >= 1f) return to.toFloat()
        var total = 0f
        for (i in from until to) total += w[i]
        val target = f * total
        var acc = 0f
        for (i in from until to) {
            if (acc + w[i] >= target) return i + (target - acc) / w[i]
            acc += w[i]
        }
        return to.toFloat()
    }
}
