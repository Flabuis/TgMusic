package com.flabuis.tgmusic.data

import android.content.Context
import android.media.MediaMetadataRetriever
import com.flabuis.tgmusic.td.Td
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.drinkless.tdlib.TdApi
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Full-size album art embedded in the audio file itself (ID3 / FLAC picture), like Telegram shows.
 * Telegram's own thumbnail next to the track is tiny (≈90–320 px) and looks blurry on the big cover.
 *
 * Such covers go through [com.flabuis.tgmusic.ui.ImageCache] as a negative id: -audioFileId.
 */
object CoverArt {
    private lateinit var dir: File

    /** What to show if the file has no cover inside: audioFileId -> picture file id. */
    private val fallbacks = ConcurrentHashMap<Int, Int>()
    private val missing = ConcurrentHashMap.newKeySet<Int>()

    fun init(context: Context) {
        dir = File(context.cacheDir, "covers").apply { mkdirs() }
    }

    /** Id to use as the big cover of a track: its embedded art, then [fallback]. */
    fun idFor(audioFileId: Int, fallback: Int?): Int {
        if (fallback != null) fallbacks[audioFileId] = fallback
        return -audioFileId
    }

    fun isEmbedded(id: Int) = id < 0
    fun fallbackOf(id: Int): Int? = fallbacks[-id]

    /**
     * Picture bytes from the audio file, or null if there is none.
     * Doesn't start downloads of its own (that would fight with playback): waits while the player
     * downloads the file from the start, the cover sits at the very beginning.
     */
    suspend fun bytes(id: Int): ByteArray? {
        val audioId = -id
        if (audioId in missing) return null
        File(dir, "$audioId.img").takeIf { it.exists() }?.let { return withContext(Dispatchers.IO) { it.readBytes() } }

        var tryAt = 256 * 1024L // retry with a longer piece of file if the cover is big
        repeat(120) { // up to a minute
            val f = Td.send(TdApi.GetFile(audioId)).local
            val done = f.isDownloadingCompleted
            if (f.path.isNotEmpty() && (done || f.downloadedPrefixSize >= tryAt)) {
                val pic = withContext(Dispatchers.IO) { read(f.path) }
                if (pic != null) {
                    withContext(Dispatchers.IO) { File(dir, "$audioId.img").writeBytes(pic) }
                    return pic
                }
                if (done) {
                    missing += audioId
                    return null
                }
                tryAt *= 2
            }
            delay(500)
        }
        return null
    }

    /** Path of the saved cover (for the notification), if it's already been read. */
    suspend fun path(id: Int): String? {
        bytes(id) ?: return null
        return File(dir, "${-id}.img").absolutePath
    }

    private fun read(path: String): ByteArray? {
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(path)
            r.embeddedPicture
        } catch (e: Exception) {
            null
        } finally {
            try { r.release() } catch (_: Exception) {}
        }
    }
}
