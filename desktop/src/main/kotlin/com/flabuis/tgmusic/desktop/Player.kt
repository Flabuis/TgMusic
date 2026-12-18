package com.flabuis.tgmusic.desktop

import javafx.application.Platform
import javafx.scene.media.Media
import javafx.scene.media.MediaPlayer
import javafx.util.Duration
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
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

enum class RepeatMode { OFF, ALL, ONE }

data class PlayerState(
    val track: Track? = null,
    val playing: Boolean = false,
    /** Downloading the file before it can play. */
    val loading: Boolean = false,
    val downloadProgress: Float = 0f,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val volume: Float = 0.8f,
    val shuffle: Boolean = false,
    val repeat: RepeatMode = RepeatMode.ALL,
    val error: String? = null,
) {
    val mediaId: String? get() = track?.mediaId
}

/**
 * Playback through JavaFX MediaPlayer. The file is downloaded from Telegram first
 * (TDLib keeps it in its cache, so a second play is instant), the next track is fetched in advance.
 * JavaFX plays MP3, AAC/M4A and WAV; FLAC and OGG are skipped with a message for now.
 */
object Player {
    private const val TAG = "Player"
    private val store = Store("player")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _state = MutableStateFlow(PlayerState())
    val state: StateFlow<PlayerState> = _state

    private var queue: List<Track> = emptyList()
    private var order: List<Int> = emptyList() // indexes into queue, shuffled or not
    private var pos = -1

    @Volatile private var mp: MediaPlayer? = null
    /** The previous track while it fades out under the new one. */
    @Volatile private var fading: MediaPlayer? = null
    private var fadeOutJob: Job? = null
    private var fadeInJob: Job? = null
    /** mediaId whose crossfade already started, so it fires once per track. */
    @Volatile private var crossfadeFor: String? = null

    /** Crossfade length in seconds, 0 = off. Same default as the phone app. */
    private val _crossfadeSec = MutableStateFlow(6)
    val crossfadeSec: StateFlow<Int> = _crossfadeSec

    fun setCrossfade(sec: Int) {
        val v = sec.coerceIn(0, 12)
        _crossfadeSec.value = v
        store.put("crossfade", v)
    }
    private var loadJob: Job? = null
    private var prefetchJob: Job? = null
    @Volatile private var fxReady = false

    private val playable = setOf("mp3", "m4a", "aac", "mp4", "wav", "aif", "aiff")

    fun init() {
        _state.update {
            it.copy(
                volume = store.getFloat("volume", 0.8f),
                shuffle = store.getBoolean("shuffle"),
                repeat = runCatching { RepeatMode.valueOf(store.getString("repeat") ?: "ALL") }.getOrDefault(RepeatMode.ALL),
            )
        }
        _crossfadeSec.value = store.getInt("crossfade", 6).coerceIn(0, 12)
        startFx()
        scope.launch {
            while (isActive) {
                val p = mp
                if (p != null && _state.value.playing) {
                    val cur = p.currentTime?.toMillis()?.toLong() ?: 0L
                    val total = p.totalDuration?.toMillis()?.takeIf { !it.isNaN() && !it.isInfinite() }?.toLong()
                    _state.update { s -> s.copy(positionMs = cur, durationMs = total ?: s.durationMs) }
                    if (total != null) maybeCrossfade(cur, total)
                }
                delay(100)
            }
        }
    }

    private fun startFx() {
        val latch = CountDownLatch(1)
        try {
            Platform.startup {
                Platform.setImplicitExit(false)
                latch.countDown()
            }
        } catch (e: IllegalStateException) {
            latch.countDown() // already running
        } catch (e: Throwable) {
            Log.w(TAG, "JavaFX failed to start", e)
            latch.countDown()
            return
        }
        fxReady = latch.await(10, TimeUnit.SECONDS)
    }

    private fun fx(block: () -> Unit) {
        if (!fxReady) return
        if (Platform.isFxApplicationThread()) block() else Platform.runLater(block)
    }

    // ----- crossfade -----

    private fun hasNext() = pos + 1 < order.size || _state.value.repeat == RepeatMode.ALL

    /** Near the end of a track: start the next one under it instead of waiting for silence. */
    private fun maybeCrossfade(cur: Long, total: Long) {
        val fadeMs = _crossfadeSec.value * 1000L
        val id = _state.value.mediaId ?: return
        if (fadeMs <= 0 || crossfadeFor == id || _state.value.loading) return
        if (_state.value.repeat == RepeatMode.ONE || !hasNext()) return
        if (total < fadeMs * 2) return // short tracks just play out
        if (total - cur > fadeMs) return
        crossfadeFor = id
        val old = mp ?: return
        mp = null
        fx { old.onEndOfMedia = null }
        startFadeOut(old, total - cur)
        next(auto = true, crossfade = true)
    }

    private fun startFadeOut(p: MediaPlayer, ms: Long) {
        stopFading()
        fading = p
        fadeOutJob = scope.launch {
            val steps = (ms / 50).coerceAtLeast(1)
            for (i in 1..steps) {
                val k = 1.0 - i.toDouble() / steps
                fx { p.volume = curve(_state.value.volume) * k * k }
                delay(50)
            }
            fx {
                p.stop()
                p.dispose()
            }
            if (fading === p) fading = null
        }
    }

    private fun startFadeIn(p: MediaPlayer, ms: Long) {
        fadeInJob?.cancel()
        fadeInJob = scope.launch {
            val steps = (ms / 50).coerceAtLeast(1)
            for (i in 1..steps) {
                val k = i.toDouble() / steps
                fx { if (mp === p) p.volume = curve(_state.value.volume) * (1 - (1 - k) * (1 - k)) }
                delay(50)
            }
            fx { if (mp === p) p.volume = curve(_state.value.volume) }
        }
    }

    /** Cuts the fading-out track right away (manual skip, pause, new list). */
    private fun stopFading() {
        fadeOutJob?.cancel()
        fadeInJob?.cancel()
        val f = fading ?: return
        fading = null
        fx {
            f.stop()
            f.dispose()
        }
    }

    // ----- queue -----

    /** Plays [tracks] starting from [start]. */
    fun playList(tracks: List<Track>, start: Int) {
        if (tracks.isEmpty()) return
        queue = tracks
        buildOrder(start)
        pos = 0
        stopFading()
        playCurrent()
    }

    private fun buildOrder(first: Int) {
        val rest = queue.indices.filter { it != first }
        order = listOf(first) + if (_state.value.shuffle) rest.shuffled() else rest
    }

    fun toggle() {
        val p = mp
        if (p == null) {
            if (_state.value.track != null) playCurrent()
            return
        }
        if (_state.value.playing) {
            stopFading()
            fx { p.volume = curve(_state.value.volume) }
            fx { p.pause() }
            _state.update { it.copy(playing = false) }
        } else {
            fx { p.play() }
            _state.update { it.copy(playing = true) }
        }
    }

    fun next(auto: Boolean = false, crossfade: Boolean = false) {
        if (order.isEmpty()) return
        if (!crossfade) stopFading()
        if (auto && _state.value.repeat == RepeatMode.ONE) {
            seek(0)
            fx { mp?.play() }
            return
        }
        if (pos + 1 >= order.size) {
            if (_state.value.repeat == RepeatMode.OFF && auto) {
                _state.update { it.copy(playing = false, positionMs = 0) }
                fx { mp?.stop() }
                return
            }
            if (_state.value.shuffle) buildOrder(order[pos])
            pos = if (_state.value.shuffle && order.size > 1) 1 else 0
        } else pos++
        playCurrent(crossfade)
    }

    fun previous() {
        if (order.isEmpty()) return
        if (_state.value.positionMs > 3000 || pos == 0) {
            seek(0)
            return
        }
        pos--
        stopFading()
        playCurrent()
    }

    fun seek(ms: Long) {
        _state.update { it.copy(positionMs = ms) }
        fx { mp?.seek(Duration.millis(ms.toDouble())) }
    }

    fun setVolume(v: Float) {
        val vol = v.coerceIn(0f, 1f)
        _state.update { it.copy(volume = vol) }
        fx { mp?.volume = curve(vol) }
        store.put("volume", vol)
    }

    /** Ears hear loudness logarithmically: a squared slider feels even. */
    private fun curve(v: Float) = (v * v).toDouble()

    fun toggleShuffle() {
        val on = !_state.value.shuffle
        _state.update { it.copy(shuffle = on) }
        store.put("shuffle", on)
        if (order.isNotEmpty()) {
            val current = order[pos]
            buildOrder(current)
            pos = 0
        }
        prefetchNext()
    }

    fun cycleRepeat() {
        val next = when (_state.value.repeat) {
            RepeatMode.OFF -> RepeatMode.ALL
            RepeatMode.ALL -> RepeatMode.ONE
            RepeatMode.ONE -> RepeatMode.OFF
        }
        _state.update { it.copy(repeat = next) }
        store.put("repeat", next.name)
    }

    fun upcoming(limit: Int = 30): List<Track> =
        if (pos < 0) emptyList() else order.drop(pos + 1).take(limit).map { queue[it] }

    // ----- loading and playing -----

    private fun playCurrent(crossfade: Boolean = false) {
        val track = queue.getOrNull(order.getOrNull(pos) ?: return) ?: return
        loadJob?.cancel()
        fadeInJob?.cancel()
        val old = mp
        mp = null
        fx {
            old?.stop()
            old?.dispose()
        }
        val fadeInMs = if (crossfade) _crossfadeSec.value * 1000L else 0L
        _state.update {
            it.copy(track = track, playing = false, loading = true, downloadProgress = 0f, positionMs = 0,
                durationMs = track.duration * 1000L, error = null)
        }
        loadJob = scope.launch {
            val path = try {
                download(track) { p -> _state.update { s -> if (s.mediaId == track.mediaId) s.copy(downloadProgress = p) else s } }
            } catch (e: Exception) {
                Log.w(TAG, "download ${track.title}", e)
                fail(track, "Не скачалось: ${e.message}")
                return@launch
            }
            val playablePath = try {
                playableCopy(track, path)
            } catch (e: Exception) {
                fail(track, e.message ?: "Формат не поддерживается")
                return@launch
            }
            if (!isActive) return@launch
            startMedia(track, playablePath, fadeInMs)
            prefetchNext()
        }
    }

    private suspend fun fail(track: Track, message: String) {
        _state.update { if (it.mediaId == track.mediaId) it.copy(loading = false, playing = false, error = message) else it }
        // Don't get stuck on one broken file: move on after a moment.
        delay(2500)
        if (_state.value.mediaId == track.mediaId && order.size > 1) next(auto = false)
    }

    private fun startMedia(track: Track, file: File, fadeInMs: Long = 0) {
        fx {
            if (_state.value.mediaId != track.mediaId) return@fx
            val player = try {
                MediaPlayer(Media(file.toURI().toString()))
            } catch (e: Exception) {
                Log.w(TAG, "media ${file.name}", e)
                scope.launch { fail(track, "Не получилось открыть файл: ${e.message}") }
                return@fx
            }
            player.volume = if (fadeInMs > 0) 0.0 else curve(_state.value.volume)
            BassMeter.attach(player)
            player.setOnReady {
                val total = player.totalDuration.toMillis().toLong()
                _state.update { s -> if (s.mediaId == track.mediaId) s.copy(durationMs = total, loading = false, playing = true) else s }
                player.play()
                if (fadeInMs > 0) startFadeIn(player, fadeInMs)
            }
            player.setOnEndOfMedia { scope.launch { next(auto = true) } }
            player.setOnError {
                Log.w(TAG, "player error", player.error)
                scope.launch { fail(track, "Ошибка воспроизведения: ${player.error?.message}") }
            }
            mp = player
        }
    }

    /** Downloads the whole file through TDLib and returns its local path. */
    private suspend fun download(track: Track, onProgress: (Float) -> Unit): File {
        val first = Td.send(TdApi.DownloadFile(track.fileId, 32, 0, 0, false))
        if (first.local.isDownloadingCompleted) return File(first.local.path)
        var done: TdApi.File? = null
        val watcher = scope.launch {
            Td.fileUpdates.collect { f ->
                if (f.id != track.fileId) return@collect
                val total = (f.size.takeIf { it > 0 } ?: f.expectedSize).toFloat()
                if (total > 0) onProgress(f.local.downloadedSize / total)
                if (f.local.isDownloadingCompleted) done = f
            }
        }
        try {
            // Synchronous request returns once the file is complete.
            val f = Td.send(TdApi.DownloadFile(track.fileId, 32, 0, 0, true))
            done = f
        } finally {
            watcher.cancel()
        }
        val f = done ?: throw IllegalStateException("файл не скачан")
        if (!f.local.isDownloadingCompleted) throw IllegalStateException("файл не скачан")
        return File(f.local.path)
    }

    /**
     * JavaFX picks the decoder by the file extension, and TDLib can store files without one.
     * Gives a path with the right extension (a copy next to the cache if needed).
     */
    private fun playableCopy(track: Track, file: File): File {
        val ext = file.extension.lowercase().ifEmpty { extFrom(track) }
        if (ext !in playable) {
            throw IllegalStateException(
                "Формат .$ext пока не играет в бете для ПК (работают MP3, M4A, AAC, WAV)"
            )
        }
        if (file.extension.lowercase() == ext) return file
        val dir = AppDirs.dir("play")
        dir.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 3_600_000 }?.forEach { it.delete() }
        val out = File(dir, "${track.fileId}.$ext")
        if (!out.exists() || out.length() != file.length()) {
            Files.copy(file.toPath(), out.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
        return out
    }

    private fun extFrom(track: Track): String {
        track.fileName.substringAfterLast('.', "").lowercase().takeIf { it.isNotEmpty() }?.let { return it }
        return when (track.mime.lowercase()) {
            "audio/mpeg", "audio/mp3" -> "mp3"
            "audio/mp4", "audio/m4a", "audio/x-m4a", "audio/aac" -> "m4a"
            "audio/wav", "audio/x-wav" -> "wav"
            "audio/flac", "audio/x-flac" -> "flac"
            "audio/ogg", "audio/opus" -> "ogg"
            else -> "mp3"
        }
    }

    /** Starts fetching the next track, so it plays without waiting. */
    private fun prefetchNext() {
        prefetchJob?.cancel()
        val nextIdx = order.getOrNull(pos + 1) ?: return
        val t = queue.getOrNull(nextIdx) ?: return
        prefetchJob = scope.launch {
            delay(3000)
            Td.sendAsync(TdApi.DownloadFile(t.fileId, 8, 0, 0, false))
        }
    }

    fun shutdown() {
        stopFading()
        fx {
            mp?.stop()
            mp?.dispose()
            Platform.exit()
        }
    }
}
