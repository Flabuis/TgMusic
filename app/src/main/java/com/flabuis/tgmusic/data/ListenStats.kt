package com.flabuis.tgmusic.data

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Calendar

/**
 * Listening history for the yearly report: how long and how often each track was heard,
 * minutes per day and per hour of the day. One small JSON file per year.
 */
object ListenStats {
    private lateinit var dir: File
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val years = HashMap<Int, YearData>()
    private val lock = Any()
    private var dirty = false
    private var lastSave = 0L

    private val _version = MutableStateFlow(0)
    /** Bumps whenever the numbers change, so an open report can refresh. */
    val version: StateFlow<Int> = _version

    class TrackStat(
        var title: String,
        var artist: String,
        var chatTitle: String,
        var cover: Int,
        var plays: Int = 0,
        var ms: Long = 0,
    )

    class YearData(
        val tracks: HashMap<String, TrackStat> = HashMap(),
        /** Seconds heard on each day of the year (index = day of year - 1). */
        val daySec: IntArray = IntArray(366),
        /** Milliseconds heard in each hour of the day. */
        val hourMs: LongArray = LongArray(24),
    )

    fun init(context: Context) {
        dir = File(context.filesDir, "listen_stats").apply { mkdirs() }
    }

    /** Years that have any listening, newest first (the current year is always there). */
    fun years(): List<Int> {
        val now = Calendar.getInstance().get(Calendar.YEAR)
        val onDisk = dir.listFiles().orEmpty().mapNotNull { it.name.removeSuffix(".json").toIntOrNull() }
        return (onDisk + now + synchronized(lock) { years.keys }).distinct().sortedDescending()
    }

    /**
     * Called by the player about once a second while music is audible.
     * [newPlay] = this listen just got long enough to count as one play.
     */
    fun add(
        mediaId: String,
        title: String,
        artist: String,
        cover: Int,
        deltaMs: Long,
        newPlay: Boolean,
    ) {
        if (deltaMs <= 0 && !newPlay) return
        val cal = Calendar.getInstance()
        val year = cal.get(Calendar.YEAR)
        val chatId = mediaId.substringBefore('_').toLongOrNull()
        val chatTitle = Library.selected.value.firstOrNull { it.id == chatId }?.title.orEmpty()
        synchronized(lock) {
            val data = loadLocked(year)
            val t = data.tracks.getOrPut(mediaId) { TrackStat(title, artist, chatTitle, cover) }
            // names and covers can change (renamed chat, edited tags): keep the latest
            t.title = title
            t.artist = artist
            if (chatTitle.isNotEmpty()) t.chatTitle = chatTitle
            if (cover != 0) t.cover = cover
            t.ms += deltaMs
            if (newPlay) t.plays++
            val day = cal.get(Calendar.DAY_OF_YEAR) - 1
            data.daySec[day] += ((deltaMs + 500) / 1000).toInt()
            data.hourMs[cal.get(Calendar.HOUR_OF_DAY)] += deltaMs
            dirty = true
        }
        val now = System.currentTimeMillis()
        if (newPlay || now - lastSave > 30_000) flush()
    }

    /** Writes unsaved numbers to disk (cheap when nothing changed). */
    fun flush() {
        val snapshots: List<Pair<Int, String>> = synchronized(lock) {
            if (!dirty) return
            dirty = false
            lastSave = System.currentTimeMillis()
            years.map { (y, d) -> y to toJson(d).toString() }
        }
        _version.value++
        io.launch {
            for ((year, json) in snapshots) {
                try {
                    val tmp = File(dir, "$year.json.tmp")
                    tmp.writeText(json)
                    tmp.renameTo(File(dir, "$year.json"))
                } catch (_: Exception) {
                }
            }
        }
    }

    /** A copy of one year's numbers, safe to crunch on another thread. */
    fun snapshot(year: Int): YearData = synchronized(lock) {
        val d = loadLocked(year)
        YearData(
            tracks = HashMap(d.tracks.mapValues { (_, t) ->
                TrackStat(t.title, t.artist, t.chatTitle, t.cover, t.plays, t.ms)
            }),
            daySec = d.daySec.copyOf(),
            hourMs = d.hourMs.copyOf(),
        )
    }

    private fun loadLocked(year: Int): YearData = years.getOrPut(year) {
        val f = File(dir, "$year.json")
        if (!f.exists()) YearData() else try { fromJson(JSONObject(f.readText())) } catch (e: Exception) { YearData() }
    }

    private fun toJson(d: YearData): JSONObject {
        val tracks = JSONObject()
        for ((id, t) in d.tracks) {
            tracks.put(
                id,
                JSONObject().put("t", t.title).put("a", t.artist).put("c", t.chatTitle)
                    .put("cv", t.cover).put("p", t.plays).put("ms", t.ms)
            )
        }
        return JSONObject()
            .put("tracks", tracks)
            .put("days", JSONArray(d.daySec.toList()))
            .put("hours", JSONArray(d.hourMs.toList()))
    }

    private fun fromJson(o: JSONObject): YearData {
        val data = YearData()
        o.optJSONObject("tracks")?.let { tr ->
            for (id in tr.keys()) {
                val t = tr.getJSONObject(id)
                data.tracks[id] = TrackStat(
                    title = t.optString("t"),
                    artist = t.optString("a"),
                    chatTitle = t.optString("c"),
                    cover = t.optInt("cv"),
                    plays = t.optInt("p"),
                    ms = t.optLong("ms"),
                )
            }
        }
        o.optJSONArray("days")?.let { a -> for (i in 0 until minOf(a.length(), 366)) data.daySec[i] = a.optInt(i) }
        o.optJSONArray("hours")?.let { a -> for (i in 0 until minOf(a.length(), 24)) data.hourMs[i] = a.optLong(i) }
        return data
    }
}

// ---------- The report itself ----------

data class TopTrack(val title: String, val artist: String, val cover: Int?, val plays: Int, val ms: Long)
data class TopArtist(val name: String, val plays: Int, val ms: Long, val cover: Int?, val tracks: Int)
data class TopChat(val title: String, val ms: Long)

data class YearReport(
    val year: Int,
    val totalMs: Long,
    val plays: Int,
    val uniqueTracks: Int,
    val uniqueArtists: Int,
    val topTracks: List<TopTrack>,
    val topArtists: List<TopArtist>,
    val topChats: List<TopChat>,
    /** Milliseconds per month, January first. */
    val monthMs: LongArray,
    val hourMs: LongArray,
    val activeDays: Int,
    val longestStreak: Int,
    /** Day of year (0-based) with the most listening, and its seconds. */
    val bestDay: Pair<Int, Int>?,
) {
    val isEmpty get() = totalMs < 60_000

    companion object {
        private const val UNKNOWN = "Неизвестен"

        fun build(year: Int, d: ListenStats.YearData): YearReport {
            val stats = d.tracks.values.filter { it.ms > 0 || it.plays > 0 }
            // the same song can sit in several channels: count it once
            val songs = stats.groupBy { "${it.artist.lowercase().trim()}|${it.title.lowercase().trim()}" }
                .values.map { same ->
                    val best = same.maxBy { it.ms }
                    TopTrack(
                        best.title, best.artist,
                        same.firstOrNull { it.cover != 0 }?.cover,
                        same.sumOf { it.plays }, same.sumOf { it.ms },
                    )
                }
            val topTracks = songs.sortedWith(compareByDescending<TopTrack> { it.plays }.thenByDescending { it.ms }).take(10)

            val artists = songs.filter { it.artist.isNotBlank() && it.artist != UNKNOWN }
                .groupBy { it.artist.lowercase().trim() }
                .values.map { list ->
                    val top = list.maxBy { it.ms }
                    TopArtist(top.artist, list.sumOf { it.plays }, list.sumOf { it.ms }, list.firstNotNullOfOrNull { it.cover }, list.size)
                }
                .sortedByDescending { it.ms }

            val chats = stats.filter { it.chatTitle.isNotBlank() }
                .groupBy { it.chatTitle }
                .map { (title, list) -> TopChat(title, list.sumOf { it.ms }) }
                .sortedByDescending { it.ms }
                .take(5)

            val cal = Calendar.getInstance().apply { clear(); set(Calendar.YEAR, year) }
            val daysInYear = cal.getActualMaximum(Calendar.DAY_OF_YEAR)
            val months = LongArray(12)
            var streak = 0
            var longest = 0
            var active = 0
            var best: Pair<Int, Int>? = null
            for (day in 0 until daysInYear) {
                val sec = d.daySec[day]
                cal.set(Calendar.DAY_OF_YEAR, day + 1)
                months[cal.get(Calendar.MONTH)] += sec * 1000L
                // a day "counts" after a minute of music
                if (sec >= 60) {
                    active++
                    streak++
                    longest = maxOf(longest, streak)
                } else streak = 0
                if (sec > 0 && (best == null || sec > best.second)) best = day to sec
            }

            return YearReport(
                year = year,
                totalMs = stats.sumOf { it.ms },
                plays = stats.sumOf { it.plays },
                uniqueTracks = songs.count { it.plays > 0 },
                uniqueArtists = artists.size,
                topTracks = topTracks,
                topArtists = artists.take(5),
                topChats = chats,
                monthMs = months,
                hourMs = d.hourMs,
                activeDays = active,
                longestStreak = longest,
                bestDay = best,
            )
        }
    }
}
