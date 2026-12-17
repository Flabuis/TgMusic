package com.flabuis.tgmusic.desktop

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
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

data class LyricLine(val timeMs: Long, val text: String)

data class TrackLyrics(val mediaId: String?, val state: LyricsState)

sealed interface LyricsState {
    data object None : LyricsState
    data object Loading : LyricsState
    data object NotFound : LyricsState
    data class Ready(val synced: List<LyricLine>?, val plain: String?) : LyricsState
}

/** Lyrics for the playing track from LRCLIB, cached on disk. Same matching rules as on Android. */
object Lyrics {
    private val cacheDir by lazy { AppDirs.dir("lyrics") }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _state = MutableStateFlow(TrackLyrics(null, LyricsState.None))
    val state: StateFlow<TrackLyrics> = _state

    private const val NOT_FOUND_RETRY_MS = 3L * 24 * 3600 * 1000
    private const val MAX_DURATION_DIFF_SEC = 3.0

    fun start() {
        scope.launch {
            Player.state
                .map { it.track }
                .distinctUntilChanged { a, b -> a?.mediaId == b?.mediaId }
                .collectLatest { t ->
                    if (t == null) {
                        _state.value = TrackLyrics(null, LyricsState.None)
                        return@collectLatest
                    }
                    _state.value = TrackLyrics(t.mediaId, LyricsState.Loading)
                    val duration = withTimeoutOrNull(8000) {
                        Player.state.first { it.mediaId == t.mediaId && it.durationMs > 0 && !it.loading }.durationMs
                    } ?: (t.duration * 1000L)
                    val result = try {
                        withContext(Dispatchers.IO) { load(t.title, t.artist, duration) }
                    } catch (e: Exception) {
                        LyricsState.NotFound
                    }
                    _state.value = TrackLyrics(t.mediaId, result)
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

    /** "[01:23.45] text" -> LyricLine(83450, "text"). Lines can have several time tags. */
    fun parseLrc(lrc: String): List<LyricLine> {
        val out = mutableListOf<LyricLine>()
        for (line in lrc.lines()) {
            val tags = timeTag.findAll(line).toList()
            if (tags.isEmpty()) continue
            val text = line.substring(tags.last().range.last + 1).trim()
            for (t in tags) {
                val min = t.groupValues[1].toLong()
                val sec = t.groupValues[2].toLong()
                val frac = t.groupValues[3]
                val ms = when (frac.length) {
                    0 -> 0L
                    1 -> frac.toLong() * 100
                    2 -> frac.toLong() * 10
                    else -> frac.take(3).toLong()
                }
                out += LyricLine(min * 60_000 + sec * 1000 + ms, text)
            }
        }
        return out.sortedBy { it.timeMs }
    }

    private fun search(query: String): List<JSONObject> {
        val conn = URL("https://lrclib.net/api/search?$query").openConnection() as HttpURLConnection
        conn.connectTimeout = 10_000
        conn.readTimeout = 15_000
        conn.setRequestProperty("User-Agent", "TgMusic/${BuildInfo.VERSION} Desktop (https://github.com/Flabuis/TgMusic)")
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
