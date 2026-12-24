package com.flabuis.tgmusic.anime

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.flabuis.tgmusic.td.Td
import com.flabuis.tgmusic.ui.ImageCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.drinkless.tdlib.TdApi
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

enum class DlState { QUEUED, LOADING, DONE, FAILED }

/** One episode saved (or being saved) on the phone. */
data class AnimeDownload(
    /** The video's unique id in Telegram: the same file is never stored twice. */
    val id: String,
    val title: String,
    val episode: Int,
    val total: Int?,
    val voice: String?,
    val quality: String?,
    val openingStart: Int,
    val openingEnd: Int,
    /** Finds the file in Telegram again after a restart (file ids don't survive it). */
    val remoteId: String,
    val fileName: String,
    val size: Long,
    val durationSec: Int,
    val poster: String?,
    /** The finished episode on the phone. */
    val path: String?,
    val state: DlState,
    val done: Long,
    val error: String?,
    val added: Long,
) {
    val opening: IntRange? get() = if (openingStart >= 0 && openingEnd > openingStart) openingStart..openingEnd else null
    val progress: Float get() = if (size > 0) (done.toFloat() / size).coerceIn(0f, 1f) else 0f
    val active: Boolean get() = state == DlState.QUEUED || state == DlState.LOADING
}

/** Posters kept as plain files: Telegram file ids change after a restart, these don't. */
object AnimePosters {
    private lateinit var dir: File

    fun init(context: Context) {
        dir = File(context.filesDir, "anime/posters").apply { mkdirs() }
    }

    private fun fileFor(title: String): File {
        val hash = MessageDigest.getInstance("SHA-1").digest(title.toByteArray()).joinToString("") { "%02x".format(it) }
        return File(dir, "$hash.jpg")
    }

    fun pathOf(title: String): String? = fileFor(title).takeIf { it.length() > 0 }?.absolutePath

    /** The saved poster of [title], copied from Telegram file [fileId] the first time. */
    suspend fun save(title: String, fileId: Int?): String? {
        pathOf(title)?.let { return it }
        val id = fileId ?: return null
        val src = try { ImageCache.path(id) } catch (e: Exception) { null } ?: return null
        val dst = fileFor(title)
        return withContext(Dispatchers.IO) {
            try {
                File(src).copyTo(dst, overwrite = true)
                dst.absolutePath
            } catch (e: Exception) {
                dst.delete()
                null
            }
        }
    }
}

/**
 * Downloads episodes for watching without internet. One file at a time, below playback in
 * priority; finished files move out of Telegram's cache into the app's own folder, so
 * "clear cache" never eats them and they play even when Telegram is offline.
 *
 * Also looks after streamed episodes: a player tells it what it streams, and once the
 * player lets go, the partial file is deleted unless it's queued for download.
 */
object AnimeDownloads {
    private const val PRIORITY = 16 // playback streams at 32

    private lateinit var ctx: Context
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _items = MutableStateFlow<List<AnimeDownload>>(emptyList())
    val items: StateFlow<List<AnimeDownload>> = _items

    /** Telegram file ids of this run: download id <-> file id. */
    private val fileIds = ConcurrentHashMap<String, Int>()
    private val byFile = ConcurrentHashMap<Int, String>()
    /** Files a player streams right now: their download belongs to the player. */
    private val streaming = ConcurrentHashMap.newKeySet<Int>()
    private val retries = ConcurrentHashMap<String, Int>()
    private val lastTick = ConcurrentHashMap<String, Long>()
    private val finishing = ConcurrentHashMap.newKeySet<String>()
    private val pumping = Mutex()
    private val saving = Mutex()

    private val root: File get() = File(ctx.filesDir, "anime")
    private val videoDir: File get() = File(root, "video").apply { mkdirs() }
    private val listFile: File get() = File(root, "downloads.json")
    private fun prefs() = ctx.getSharedPreferences("anime", Context.MODE_PRIVATE)

    fun init(context: Context) {
        ctx = context.applicationContext
        root.mkdirs()
        AnimePosters.init(ctx)
        _items.value = load()
        scope.launch { Td.fileUpdates.collect { onFile(it) } }
        scope.launch {
            Td.authState.first { it is TdApi.AuthorizationStateReady }
            cleanupStreamed()
            pump()
            // Safety net: an update can get lost in a busy moment.
            while (true) {
                delay(5_000)
                for (d in _items.value) {
                    if (d.state != DlState.LOADING) continue
                    val id = fileIds[d.id] ?: continue
                    val f = try { Td.send(TdApi.GetFile(id)) } catch (e: Exception) { continue }
                    onFile(f)
                }
            }
        }
    }

    // ---------- queue ----------

    /** Queues the episode the bot shows in [st]. Returns what to tell the user if it can't. */
    fun enqueue(title: String, st: EpisodeState, posterFileId: Int?): String? {
        val v = st.video ?: return "Тут нет видео"
        val f = v.video
        val uid = f.remote.uniqueId
        if (uid.isEmpty() || f.remote.id.isEmpty()) return "Эту серию не скачать"
        _items.value.firstOrNull { it.id == uid }?.let { old ->
            if (old.state == DlState.FAILED) retry(uid)
            return null
        }
        val size = if (f.size > 0) f.size else f.expectedSize
        val pending = _items.value.filter { it.active }.sumOf { (it.size - it.done).coerceAtLeast(0) }
        val free = root.usableSpace - pending
        if (size > 0 && free < size + RESERVE) {
            return "Мало места: серия весит ${formatBytes(size)}, а свободно ${formatBytes(free.coerceAtLeast(0))}"
        }
        remember(uid, f.id)
        val item = AnimeDownload(
            id = uid,
            title = title,
            episode = st.episode ?: 1,
            total = st.total,
            voice = st.voice,
            quality = st.quality,
            openingStart = st.opening?.first ?: -1,
            openingEnd = st.opening?.last ?: -1,
            remoteId = f.remote.id,
            fileName = v.fileName,
            size = size,
            durationSec = v.duration,
            poster = AnimePosters.pathOf(title),
            path = null,
            state = DlState.QUEUED,
            done = f.local.downloadedSize,
            error = null,
            added = System.currentTimeMillis(),
        )
        _items.update { it + item }
        persist()
        if (item.poster == null) scope.launch {
            val p = AnimePosters.save(title, posterFileId ?: v.thumbnail?.file?.id) ?: return@launch
            _items.update { list -> list.map { if (it.title == title && it.poster == null) it.copy(poster = p) else it } }
            persist()
        }
        ensureService()
        pump()
        return null
    }

    fun retry(id: String) {
        retries.remove(id)
        edit(id) { it.copy(state = DlState.QUEUED, error = null) }
        ensureService()
        pump()
    }

    /** Cancels a download or deletes a downloaded episode. */
    fun remove(id: String) {
        val item = _items.value.firstOrNull { it.id == id } ?: return
        _items.update { list -> list.filter { it.id != id } }
        persist()
        scope.launch {
            item.path?.let { withContext(Dispatchers.IO) { File(it).delete() } }
            val fileId = fileIds.remove(id)?.also { byFile.remove(it) }
            if (fileId != null && item.state != DlState.DONE && fileId !in streaming) drop(fileId)
            pump()
        }
    }

    fun removeTitle(title: String) = _items.value.filter { it.title == title }.forEach { remove(it.id) }

    /** The downloaded file of this video, if it's on the phone. */
    fun localFile(video: TdApi.Video?): File? {
        val uid = video?.video?.remote?.uniqueId?.takeIf { it.isNotEmpty() } ?: return null
        val d = _items.value.firstOrNull { it.id == uid && it.state == DlState.DONE } ?: return null
        return d.path?.let { File(it) }?.takeIf { it.exists() }
    }

    /** A downloaded copy of this episode (any dubbing), the newest one. */
    fun episode(title: String, episode: Int): AnimeDownload? = _items.value
        .filter { it.title == title && it.episode == episode && it.state == DlState.DONE && it.path != null }
        .filter { File(it.path!!).exists() }
        .maxByOrNull { it.added }

    fun freeSpace(): Long = root.usableSpace

    /** Keeps the app alive while something is downloading (only allowed from the open app). */
    fun ensureService() {
        if (_items.value.none { it.active }) return
        try {
            ContextCompat.startForegroundService(ctx, Intent(ctx, AnimeDownloadService::class.java))
        } catch (e: Exception) {
            // In the background Android may refuse; downloads still go on while the app lives.
        }
    }

    private fun pump() {
        scope.launch { pumping.withLock { pumpNow() } }
    }

    private suspend fun pumpNow() {
        while (true) {
            val list = _items.value
            if (list.any { it.state == DlState.LOADING }) return
            val next = list.firstOrNull { it.state == DlState.QUEUED } ?: return
            val fileId = resolve(next)
            if (fileId == null) {
                edit(next.id) { it.copy(state = DlState.FAILED, error = "Серия пропала из Telegram") }
                continue
            }
            retries.remove(next.id)
            edit(next.id) { it.copy(state = DlState.LOADING, error = null) }
            // A file the player streams downloads anyway (to the end, then the start).
            if (fileId !in streaming) {
                try {
                    Td.send(TdApi.DownloadFile(fileId, PRIORITY, 0, 0, false))
                } catch (e: Exception) {
                    edit(next.id) { it.copy(state = DlState.FAILED, error = e.message) }
                    continue
                }
            }
            val f = try { Td.send(TdApi.GetFile(fileId)) } catch (e: Exception) { null }
            if (f != null) onFile(f)
            return
        }
    }

    private suspend fun resolve(d: AnimeDownload): Int? {
        fileIds[d.id]?.let { return it }
        val f = try { Td.send(TdApi.GetRemoteFile(d.remoteId, null)) } catch (e: Exception) { return null }
        remember(d.id, f.id)
        return f.id
    }

    private fun remember(id: String, fileId: Int) {
        fileIds[id] = fileId
        byFile[fileId] = id
    }

    private fun onFile(f: TdApi.File) {
        val id = byFile[f.id] ?: return
        val d = _items.value.firstOrNull { it.id == id } ?: return
        if (d.state != DlState.LOADING) return
        when {
            f.local.isDownloadingCompleted -> if (finishing.add(id)) scope.launch {
                try { finish(d, f) } finally { finishing.remove(id) }
            }
            !f.local.isDownloadingActive && f.id !in streaming -> stalled(d, f)
            else -> {
                val now = System.currentTimeMillis()
                if (now - (lastTick[id] ?: 0L) < 300) return
                lastTick[id] = now
                retries.remove(id)
                val size = if (f.size > 0) f.size else f.expectedSize
                edit(id, save = false) { it.copy(done = f.local.downloadedSize, size = if (size > 0) size else it.size) }
            }
        }
    }

    /** The download stopped by itself (cancelled, cache cleared, an error): start it again a few times. */
    private fun stalled(d: AnimeDownload, f: TdApi.File) {
        val n = (retries[d.id] ?: 0) + 1
        retries[d.id] = n
        if (!f.local.canBeDownloaded || n > 6) {
            edit(d.id) { it.copy(state = DlState.FAILED, error = "Telegram не отдаёт файл, попробуй позже") }
            pump()
            return
        }
        scope.launch {
            delay(1_500L * n)
            val cur = _items.value.firstOrNull { it.id == d.id }
            if (cur?.state == DlState.LOADING && f.id !in streaming) Td.sendAsync(TdApi.DownloadFile(f.id, PRIORITY, 0, 0, false))
        }
    }

    private suspend fun finish(d: AnimeDownload, f: TdApi.File) {
        val src = File(f.local.path)
        val ext = d.fileName.substringAfterLast('.', "").lowercase().takeIf { it.length in 2..4 } ?: "mp4"
        val dst = File(videoDir, d.id.filter { it.isLetterOrDigit() || it == '-' || it == '_' } + ".$ext")
        val inUse = f.id in streaming
        val ok = withContext(Dispatchers.IO) {
            try {
                dst.delete()
                // Moving is instant (same disk); a file the player still reads gets copied.
                if (!inUse && src.renameTo(dst)) true else {
                    src.copyTo(dst, overwrite = true)
                    true
                }
            } catch (e: Exception) {
                dst.delete()
                false
            }
        }
        if (!ok) {
            edit(d.id) { it.copy(state = DlState.FAILED, error = "Не получилось сохранить. Хватает места?") }
            pump()
            return
        }
        if (!inUse) try { Td.send(TdApi.DeleteFile(f.id)) } catch (_: Exception) { }
        val len = dst.length()
        edit(d.id) { it.copy(state = DlState.DONE, path = dst.absolutePath, done = len, size = len, error = null) }
        pump()
    }

    // ---------- streamed episodes ----------

    /** A player starts streaming [f]. */
    fun streamStarted(f: TdApi.File) {
        streaming += f.id
        val remote = f.remote.id
        if (remote.isNotEmpty()) synchronized(this) {
            prefs().edit().putStringSet("streamed", streamed() + remote).apply()
        }
    }

    /** The player let go of [fileId]: keep downloading it if it's queued, else free the space. */
    fun streamStopped(fileId: Int, remoteId: String) {
        streaming -= fileId
        scope.launch {
            delay(2_000) // the player closes the file first
            if (fileId in streaming) return@launch // playing again
            val d = byFile[fileId]?.let { id -> _items.value.firstOrNull { it.id == id } }
            when (d?.state) {
                DlState.LOADING -> Td.sendAsync(TdApi.DownloadFile(fileId, PRIORITY, 0, 0, false))
                DlState.QUEUED -> {} // its turn will come, the part already loaded stays
                else -> drop(fileId)
            }
            if (remoteId.isNotEmpty()) synchronized(this@AnimeDownloads) {
                prefs().edit().putStringSet("streamed", streamed() - remoteId).apply()
            }
        }
    }

    /** Streamed leftovers from a run that ended suddenly. */
    private suspend fun cleanupStreamed() {
        val left = streamed()
        if (left.isEmpty()) return
        val keep = _items.value.filter { it.state != DlState.DONE }.map { it.id }.toSet()
        for (remote in left) {
            val f = try { Td.send(TdApi.GetRemoteFile(remote, null)) } catch (e: Exception) { continue }
            if (f.id in streaming || f.remote.uniqueId in keep) continue
            drop(f.id)
        }
        synchronized(this) {
            prefs().edit().putStringSet("streamed", streamed() - left).apply()
        }
    }

    private fun streamed(): Set<String> = prefs().getStringSet("streamed", null)?.toSet().orEmpty()

    private suspend fun drop(fileId: Int) {
        try { Td.send(TdApi.CancelDownloadFile(fileId, false)) } catch (_: Exception) { }
        try { Td.send(TdApi.DeleteFile(fileId)) } catch (_: Exception) { }
    }

    // ---------- storage ----------

    private fun edit(id: String, save: Boolean = true, change: (AnimeDownload) -> AnimeDownload) {
        _items.update { list -> list.map { if (it.id == id) change(it) else it } }
        if (save) persist()
    }

    private fun persist() {
        scope.launch(Dispatchers.IO) {
            saving.withLock {
                // Always the newest list, so an older save can't land last.
                val arr = JSONArray()
                _items.value.forEach { arr.put(toJson(it)) }
                val tmp = File(root, "downloads.json.tmp")
                try {
                    tmp.writeText(arr.toString())
                    tmp.renameTo(listFile)
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun load(): List<AnimeDownload> = try {
        val arr = JSONArray(listFile.readText())
        (0 until arr.length()).mapNotNull { i -> fromJson(arr.getJSONObject(i)) }
            // file ids are gone after a restart: unfinished ones queue up again
            .map { if (it.state == DlState.LOADING) it.copy(state = DlState.QUEUED) else it }
            .filter { it.state != DlState.DONE || (it.path != null && File(it.path).exists()) }
    } catch (e: Exception) {
        emptyList()
    }

    private fun toJson(d: AnimeDownload) = JSONObject()
        .put("id", d.id).put("title", d.title).put("episode", d.episode).put("total", d.total ?: 0)
        .put("voice", d.voice ?: "").put("quality", d.quality ?: "")
        .put("op1", d.openingStart).put("op2", d.openingEnd)
        .put("remote", d.remoteId).put("name", d.fileName).put("size", d.size).put("dur", d.durationSec)
        .put("poster", d.poster ?: "").put("path", d.path ?: "").put("state", d.state.name)
        .put("done", d.done).put("error", d.error ?: "").put("added", d.added)

    private fun fromJson(o: JSONObject): AnimeDownload? = try {
        AnimeDownload(
            id = o.getString("id"),
            title = o.getString("title"),
            episode = o.optInt("episode", 1),
            total = o.optInt("total", 0).takeIf { it > 0 },
            voice = o.optString("voice").ifEmpty { null },
            quality = o.optString("quality").ifEmpty { null },
            openingStart = o.optInt("op1", -1),
            openingEnd = o.optInt("op2", -1),
            remoteId = o.getString("remote"),
            fileName = o.optString("name"),
            size = o.optLong("size"),
            durationSec = o.optInt("dur"),
            poster = o.optString("poster").ifEmpty { null },
            path = o.optString("path").ifEmpty { null },
            state = runCatching { DlState.valueOf(o.optString("state")) }.getOrDefault(DlState.QUEUED),
            done = o.optLong("done"),
            error = o.optString("error").ifEmpty { null },
            added = o.optLong("added"),
        )
    } catch (e: Exception) {
        null
    }

    private const val RESERVE = 200L * 1024 * 1024
}

fun formatBytes(bytes: Long): String = when {
    bytes >= 1L shl 30 -> "%.1f ГБ".format(bytes / (1L shl 30).toDouble())
    bytes >= 1L shl 20 -> "%.0f МБ".format(bytes / (1L shl 20).toDouble())
    else -> "%.0f КБ".format(bytes / 1024.0)
}
