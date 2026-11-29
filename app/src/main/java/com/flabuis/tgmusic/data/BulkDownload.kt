package com.flabuis.tgmusic.data

import com.flabuis.tgmusic.td.Td
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi
import java.util.concurrent.ConcurrentHashMap

/** Progress of "download the whole playlist" for one chat. */
data class BulkProgress(
    val total: Int,
    val downloaded: Int,
    val lyricsChecked: Int,
    val lyricsFound: Int,
    val running: Boolean,
)

/**
 * Downloads every track of a playlist for offline listening, plus its lyrics
 * (synced ones when LRCLIB has them), so the lyrics screen works without internet too.
 * Runs in its own scope: leaving the playlist screen doesn't stop it.
 */
object BulkDownload {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val jobs = ConcurrentHashMap<Long, Job>()

    private val _progress = MutableStateFlow<Map<Long, BulkProgress>>(emptyMap())
    val progress: StateFlow<Map<Long, BulkProgress>> = _progress

    fun isRunning(chatId: Long) = jobs[chatId]?.isActive == true

    fun start(chatId: Long, tracks: List<Track>) {
        if (isRunning(chatId) || tracks.isEmpty()) return
        val list = tracks.distinctBy { it.fileId }
        set(chatId, BulkProgress(list.size, 0, 0, 0, true))
        jobs[chatId] = scope.launch {
            try {
                // 1. Queue every file in TDLib (low priority, so playback still goes first).
                val left = list.map { it.fileId }.toMutableSet()
                for (t in list) {
                    val f = try { Td.send(TdApi.GetFile(t.fileId)) } catch (e: Exception) { null }
                    if (f?.local?.isDownloadingCompleted == true) {
                        left -= t.fileId
                        Downloads.check(t.fileId)
                    } else {
                        Td.sendAsync(TdApi.DownloadFile(t.fileId, 1, 0, 0, false))
                    }
                }
                edit(chatId) { it.copy(downloaded = list.size - left.size) }

                // 2. Lyrics, one by one (LRCLIB is free, no need to hammer it).
                //    Meanwhile the files keep downloading in the background.
                val watcher = launch {
                    while (isActive && left.isNotEmpty()) {
                        for (id in left.toList()) {
                            val f = try { Td.send(TdApi.GetFile(id)) } catch (e: Exception) { null }
                            if (f?.local?.isDownloadingCompleted == true) {
                                left -= id
                                Downloads.check(id)
                            }
                        }
                        edit(chatId) { it.copy(downloaded = list.size - left.size) }
                        delay(1500)
                    }
                }
                var checked = 0
                var found = 0
                for (t in list) {
                    if (!isActive) break
                    if (Lyrics.prefetch(t.title, t.artist, t.duration * 1000L)) found++
                    checked++
                    edit(chatId) { it.copy(lyricsChecked = checked, lyricsFound = found) }
                }
                watcher.join()
            } finally {
                edit(chatId) { it.copy(running = false) }
                jobs.remove(chatId)
            }
        }
    }

    /** Stops the download; files already saved stay on the phone. */
    fun cancel(chatId: Long, tracks: List<Track>) {
        jobs.remove(chatId)?.cancel()
        scope.launch {
            for (t in tracks) {
                val f = try { Td.send(TdApi.GetFile(t.fileId)) } catch (e: Exception) { continue }
                if (!f.local.isDownloadingCompleted && f.local.isDownloadingActive) {
                    Td.sendAsync(TdApi.CancelDownloadFile(t.fileId, true))
                }
            }
        }
        _progress.update { it - chatId }
    }

    private fun set(chatId: Long, p: BulkProgress) = _progress.update { it + (chatId to p) }

    private fun edit(chatId: Long, change: (BulkProgress) -> BulkProgress) =
        _progress.update { m -> m[chatId]?.let { m + (chatId to change(it)) } ?: m }
}
