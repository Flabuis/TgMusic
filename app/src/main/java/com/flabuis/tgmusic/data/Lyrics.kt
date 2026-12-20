package com.flabuis.tgmusic.data

import android.content.Context
import com.flabuis.tgmusic.BuildConfig
import com.flabuis.tgmusic.player.PlayerConnection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.math.abs

/**
 * One lyric line. [words] is filled only for "enhanced" LRC, where every word has its own
 * time tag (`<00:12.34>word`): then karaoke follows the real singing instead of guessing.
 */
data class LyricLine(val timeMs: Long, val text: String, val words: List<LyricWord>? = null)

/** A word of an enhanced LRC line: when it starts and where it sits in [LyricLine.text]. */
data class LyricWord(val timeMs: Long, val start: Int, val end: Int)

/** Lyrics state together with the track it belongs to. */
data class TrackLyrics(val mediaId: String?, val state: LyricsState)

sealed interface LyricsState {
    data object None : LyricsState
    data object Loading : LyricsState
    data object NotFound : LyricsState
    /** [synced] is null when only plain text exists. */
    data class Ready(val synced: List<LyricLine>?, val plain: String?, val custom: Boolean = false) : LyricsState
}

/**
 * Lyrics for the current track from LRCLIB (free, open, no key).
 * Results are cached on disk, so a song is looked up only once.
 */
object Lyrics {
    private lateinit var cacheDir: File
    /** Lyrics the user timed by hand, one .lrc per track. They win over LRCLIB. */
    private lateinit var userDir: File
    private lateinit var scope: CoroutineScope
    private val _state = MutableStateFlow(TrackLyrics(null, LyricsState.None))
    val state: StateFlow<TrackLyrics> = _state

    private const val NOT_FOUND_RETRY_MS = 3L * 24 * 3600 * 1000
    /** Synced lyrics from LRCLIB are trusted only if their song is this close in length. */
    private const val MAX_DURATION_DIFF_SEC = 3.0

    fun start(context: Context, scope: CoroutineScope) {
        // v2: picked only by matching duration. The old cache had wrong versions of songs in it.
        File(context.filesDir, "lyrics").takeIf { it.exists() }?.deleteRecursively()
        cacheDir = File(context.filesDir, "lyrics2").apply { mkdirs() }
        userDir = File(context.filesDir, "lyrics_user").apply { mkdirs() }
        this.scope = scope
        scope.launch {
            PlayerConnection.state
                .map { Triple(it.mediaId, it.title, it.artist) }
                .distinctUntilChanged()
                .collectLatest { (id, title, artist) ->
                    if (id == null || title.isBlank()) {
                        _state.value = TrackLyrics(id, LyricsState.None)
                        return@collectLatest
                    }
                    _state.value = TrackLyrics(id, LyricsState.Loading)
                    _state.value = TrackLyrics(id, resolve(id, title, artist))
                }
        }
    }

    private suspend fun resolve(id: String, title: String, artist: String): LyricsState = try {
        withContext(Dispatchers.IO) { loadCustom(id) }
            ?: run {
                // Right after a track change the player doesn't know the length yet;
                // without it any version of the song would pass, so wait for it a bit.
                val duration = withTimeoutOrNull(5000) {
                    PlayerConnection.state.first { it.mediaId == id && it.durationMs > 0 }.durationMs
                } ?: 0L
                withContext(Dispatchers.IO) { load(title, artist, duration) }
            }
    } catch (e: Exception) {
        LyricsState.NotFound
    }

    /** Looks up the playing track again, after its lyrics were removed. */
    private fun reloadCurrent() {
        val s = PlayerConnection.state.value
        val id = s.mediaId ?: return
        if (_state.value.mediaId != id) return
        _state.value = TrackLyrics(id, LyricsState.Loading)
        scope.launch {
            val result = resolve(id, s.title, s.artist)
            if (_state.value.mediaId == id) _state.value = TrackLyrics(id, result)
        }
    }

    /** How many songs have found lyrics cached / hand-timed lyrics. */
    fun foundCount(): Int = cacheDir.listFiles()?.size ?: 0
    fun customCount(): Int = userDir.listFiles()?.count { it.name.endsWith(".lrc") } ?: 0

    /** Forgets every found lyrics, so all songs are looked up again with fresh rules. */
    fun clearFound() {
        cacheDir.listFiles()?.forEach { it.delete() }
        reloadCurrent()
    }

    /** Removes every hand-timed lyrics at once. */
    fun deleteAllCustom() {
        userDir.listFiles()?.forEach { it.delete() }
        reloadCurrent()
    }

    /**
     * mediaId is "chat_message_file", but TDLib hands out new file ids every launch.
     * Only chat + message are stable, so the file is keyed by those.
     */
    private fun userKey(mediaId: String): String {
        val parts = mediaId.split('_')
        val stable = if (parts.size >= 3) parts.dropLast(1).joinToString("_") else mediaId
        return stable.replace(Regex("[^A-Za-z0-9_-]"), "_")
    }

    private fun userFile(mediaId: String) = File(userDir, userKey(mediaId) + ".lrc")

    private fun loadCustom(mediaId: String): LyricsState? {
        val f = userFile(mediaId)
        if (!f.exists()) {
            // Saved by 1.0.82 under the old key (with the file id): move it over.
            val old = userDir.listFiles()?.firstOrNull {
                it.name.startsWith(userKey(mediaId) + "_") && it.name.endsWith(".lrc")
            } ?: return null
            old.renameTo(f)
        }
        if (!f.exists()) return null
        val lines = parseLrc(f.readText())
        return if (lines.isEmpty()) null else LyricsState.Ready(lines, null, custom = true)
    }

    /** Saves hand-timed lyrics for a track and shows them right away if it's playing. */
    fun saveCustom(mediaId: String, lines: List<LyricLine>) {
        val sorted = lines.sortedBy { it.timeMs }
        userFile(mediaId).writeText(sorted.joinToString("\n") { lrcLine(it) })
        if (_state.value.mediaId == mediaId) _state.value = TrackLyrics(mediaId, LyricsState.Ready(sorted, null, custom = true))
    }

    /** Removes hand-timed lyrics; the track goes back to whatever LRCLIB has. */
    fun deleteCustom(mediaId: String) {
        userFile(mediaId).delete()
        if (_state.value.mediaId == mediaId) reloadCurrent()
    }

    /** One LRC line; word times go in as <mm:ss.xx> tags, so karaoke keeps them. */
    fun lrcLine(line: LyricLine): String {
        val words = line.words
        if (words.isNullOrEmpty()) return "[${lrcTime(line.timeMs)}]${line.text}"
        val sb = StringBuilder("[${lrcTime(line.timeMs)}]")
        sb.append(line.text, 0, words.first().start.coerceIn(0, line.text.length))
        for (w in words) {
            sb.append('<').append(lrcTime(w.timeMs)).append('>')
            sb.append(line.text, w.start.coerceIn(0, line.text.length), w.end.coerceIn(0, line.text.length))
        }
        return sb.toString()
    }

    /**
     * Text of an .lrc (or .txt) file. UTF-8 if it reads cleanly, otherwise Windows-1251,
     * which old Russian .lrc files often use.
     */
    fun decodeFile(bytes: ByteArray): String {
        val body = if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte())
            bytes.copyOfRange(3, bytes.size) else bytes
        val decoder = Charsets.UTF_8.newDecoder()
            .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
            .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
        return try {
            decoder.decode(java.nio.ByteBuffer.wrap(body)).toString()
        } catch (e: java.nio.charset.CharacterCodingException) {
            String(body, java.nio.charset.Charset.forName("windows-1251"))
        }.replace("\r\n", "\n").replace('\r', '\n')
    }

    /** 83450 -> "01:23.45" */
    fun lrcTime(ms: Long): String {
        val cs = ms / 10
        return "%02d:%02d.%02d".format(cs / 6000, cs / 100 % 60, cs % 100)
    }

    /** Lyrics for [mediaId] only; anything older counts as still loading. */
    fun stateFor(all: TrackLyrics, mediaId: String?): LyricsState =
        if (mediaId != null && all.mediaId == mediaId) all.state else LyricsState.Loading

    /**
     * Looks up and caches lyrics for a track that isn't playing yet (for offline use).
     * True if lyrics were found.
     */
    suspend fun prefetch(title: String, artist: String, durationMs: Long): Boolean {
        if (!::cacheDir.isInitialized || title.isBlank()) return false
        return withContext(Dispatchers.IO) {
            try {
                load(title, artist, durationMs) is LyricsState.Ready
            } catch (e: Exception) {
                false
            }
        }
    }

    private fun load(rawTitle: String, rawArtist: String, durationMs: Long): LyricsState {
        val title = clean(rawTitle)
        val artist = rawArtist.takeUnless { it == "Неизвестен" }?.let { clean(it) }.orEmpty()
        // Length is part of the key: slowed / sped up / live versions are different songs here.
        val durationSec = durationMs / 1000.0
        val file = File(cacheDir, "${(artist + "|" + title + "|" + (durationMs / 1000)).lowercase().hashCode()}.json")

        if (file.exists()) {
            val cached = JSONObject(file.readText())
            if (!cached.optBoolean("none")) return fromJson(cached)
            if (System.currentTimeMillis() - cached.optLong("t") < NOT_FOUND_RETRY_MS) return LyricsState.NotFound
        }

        val results = buildList {
            if (artist.isNotEmpty()) addAll(search("track_name=${enc(title)}&artist_name=${enc(artist)}"))
            if (isEmpty()) addAll(search("q=${enc("$artist $title".trim())}"))
        }.filter { !it.optBoolean("instrumental") }

        fun diff(o: JSONObject) = if (durationSec > 0) abs(o.optDouble("duration", 0.0) - durationSec) else 0.0
        // Synced only from the same version of the song: another length means the lines drift.
        val synced = results
            .filter { !it.isNull("syncedLyrics") && (durationSec <= 0 || diff(it) <= MAX_DURATION_DIFF_SEC) }
            .minByOrNull { diff(it) }
        // Otherwise plain words are still fine from any version.
        val best = synced
            ?: results.filter { !it.isNull("plainLyrics") }.minByOrNull { diff(it) }
            ?: results.filter { !it.isNull("syncedLyrics") }.minByOrNull { diff(it) }

        if (best == null) {
            file.writeText(JSONObject().put("none", true).put("t", System.currentTimeMillis()).toString())
            return LyricsState.NotFound
        }
        val saved = JSONObject()
            .put("synced", best.optString("syncedLyrics").takeIf { best === synced })
            .put(
                "plain",
                if (!best.isNull("plainLyrics")) best.optString("plainLyrics")
                else parseLrc(best.optString("syncedLyrics")).joinToString("\n") { it.text }.takeIf { it.isNotBlank() },
            )
        file.writeText(saved.toString())
        return fromJson(saved)
    }

    private fun fromJson(o: JSONObject): LyricsState {
        val synced = o.optString("synced").takeIf { it.isNotBlank() && !o.isNull("synced") }?.let { parseLrc(it) }
        val plain = o.optString("plain").takeIf { it.isNotBlank() && !o.isNull("plain") }
        return if (synced.isNullOrEmpty() && plain == null) LyricsState.NotFound
               else LyricsState.Ready(synced?.takeIf { it.isNotEmpty() }, plain)
    }

    private val timeTag = Regex("""\[(\d+):(\d+)(?:[.:](\d+))?]""")
    private val wordTag = Regex("""<(\d+):(\d+)(?:[.:](\d+))?>""")

    private fun tagMs(m: MatchResult): Long {
        val min = m.groupValues[1].toLong()
        val sec = m.groupValues[2].toLong()
        val frac = m.groupValues[3]
        val ms = when (frac.length) {
            0 -> 0L
            1 -> frac.toLong() * 100
            2 -> frac.toLong() * 10
            else -> frac.take(3).toLong()
        }
        return min * 60_000 + sec * 1000 + ms
    }

    /**
     * Strips word tags from a line and remembers where each word starts.
     * A tag with no text after it (the last one) only marks the end of singing: it is kept
     * as a word of zero length.
     */
    private fun splitWords(raw: String): Pair<String, List<LyricWord>?> {
        val tags = wordTag.findAll(raw).toList()
        if (tags.isEmpty()) return raw.trim() to null
        val sb = StringBuilder(raw.substring(0, tags.first().range.first))
        val words = mutableListOf<LyricWord>()
        tags.forEachIndexed { i, t ->
            val end = if (i + 1 < tags.size) tags[i + 1].range.first else raw.length
            val piece = raw.substring(t.range.last + 1, end)
            words += LyricWord(tagMs(t), sb.length, sb.length + piece.length)
            sb.append(piece)
        }
        val full = sb.toString()
        val lead = full.length - full.trimStart().length
        val text = full.trim()
        val shifted = words.map {
            LyricWord(it.timeMs, (it.start - lead).coerceIn(0, text.length), (it.end - lead).coerceIn(0, text.length))
        }
        return text to shifted
    }

    /** "[01:23.45] text" -> LyricLine(83450, "text"). Lines can have several time tags. */
    fun parseLrc(lrc: String): List<LyricLine> {
        val out = mutableListOf<LyricLine>()
        for (line in lrc.lines()) {
            val tags = timeTag.findAll(line).toList()
            if (tags.isEmpty()) continue
            val (text, words) = splitWords(line.substring(tags.last().range.last + 1))
            for (t in tags) out += LyricLine(tagMs(t), text, words.takeIf { tags.size == 1 })
        }
        return out.sortedBy { it.timeMs }
    }

    private fun search(query: String): List<JSONObject> {
        val conn = URL("https://lrclib.net/api/search?$query").openConnection() as HttpURLConnection
        conn.connectTimeout = 10_000
        conn.readTimeout = 15_000
        conn.setRequestProperty("User-Agent", "TgMusic/${BuildConfig.VERSION_NAME} (https://github.com/Flabuis/TgMusic)")
        return try {
            if (conn.responseCode != 200) return emptyList()
            val arr = JSONArray(conn.inputStream.bufferedReader().readText())
            (0 until arr.length()).map { arr.getJSONObject(it) }
        } finally {
            conn.disconnect()
        }
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    /** Drops junk like "(Official Video)", "[Bass Boosted]", "feat. X", "| text". */
    private fun clean(s: String): String = s
        .replace(Regex("""[(\[][^)\]]*(official|video|audio|lyrics|bass|boost|slowed|speed|remaster|prod|clip|клип|текст)[^)\]]*[)\]]""", RegexOption.IGNORE_CASE), "")
        .replace(Regex("""\s+(feat\.?|ft\.?)\s+.*$""", RegexOption.IGNORE_CASE), "")
        .substringBefore(" | ")
        .replace('_', ' ')
        .trim()
}
