package com.flabuis.tgmusic.anime

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject

/** Where you stopped: anime, episode and position, for "Продолжить просмотр". */
data class WatchEntry(
    val title: String,
    val query: String,
    val thumbFileId: Int?,
    val episode: Int,
    val total: Int?,
    val positionMs: Long,
    val durationMs: Long,
    val updated: Long,
    val watched: Set<Int>,
    /** The bot's player message: "continue" starts from it without searching again. */
    val botMessageId: Long = 0L,
    /** Dubbing picked last time, chosen again by itself when the bot asks. */
    val voice: String? = null,
    /** Local copy of the poster (Telegram file ids change after a restart). */
    val poster: String? = null,
)

object AnimeHistory {
    private lateinit var ctx: Context
    private val _entries = MutableStateFlow<List<WatchEntry>>(emptyList())
    val entries: StateFlow<List<WatchEntry>> = _entries

    fun init(context: Context) {
        ctx = context.applicationContext
        val raw = prefs().getString("history", null) ?: return
        _entries.value = try {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                val w = o.optJSONArray("watched")
                WatchEntry(
                    title = o.getString("title"),
                    query = o.optString("query", o.getString("title")),
                    // Telegram file ids are only valid until the app restarts: the poster copy is what lasts.
                    thumbFileId = null,
                    episode = o.optInt("episode", 1),
                    total = o.optInt("total", 0).takeIf { it > 0 },
                    positionMs = o.optLong("pos"),
                    durationMs = o.optLong("dur"),
                    updated = o.optLong("updated"),
                    watched = if (w == null) emptySet() else (0 until w.length()).map { w.getInt(it) }.toSet(),
                    botMessageId = o.optLong("msg"),
                    voice = o.optString("voice").takeIf { it.isNotEmpty() },
                    poster = o.optString("poster").takeIf { it.isNotEmpty() },
                )
            }.sortedByDescending { it.updated }
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun get(title: String): WatchEntry? = _entries.value.firstOrNull { it.title == title }

    fun save(entry: WatchEntry) {
        val old = get(entry.title)
        val merged = entry.copy(
            watched = (old?.watched.orEmpty()) + entry.watched,
            botMessageId = entry.botMessageId.takeIf { it != 0L } ?: old?.botMessageId ?: 0L,
            voice = entry.voice ?: old?.voice,
            poster = entry.poster ?: old?.poster,
            thumbFileId = entry.thumbFileId ?: old?.thumbFileId,
            total = entry.total ?: old?.total,
        )
        _entries.value = (listOf(merged) + _entries.value.filter { it.title != entry.title }).take(30)
        persist()
    }

    fun remove(title: String) {
        _entries.value = _entries.value.filter { it.title != title }
        persist()
    }

    private fun persist() {
        val arr = JSONArray()
        _entries.value.forEach { e ->
            arr.put(
                JSONObject()
                    .put("title", e.title).put("query", e.query).put("thumb", e.thumbFileId ?: 0)
                    .put("episode", e.episode).put("total", e.total ?: 0)
                    .put("pos", e.positionMs).put("dur", e.durationMs).put("updated", e.updated)
                    .put("watched", JSONArray(e.watched.toList()))
                    .put("msg", e.botMessageId).put("voice", e.voice ?: "").put("poster", e.poster ?: "")
            )
        }
        prefs().edit().putString("history", arr.toString()).apply()
    }

    private fun prefs() = ctx.getSharedPreferences("anime", Context.MODE_PRIVATE)
}
