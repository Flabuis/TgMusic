package com.flabuis.tgmusic.desktop

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.drinkless.tdlib.TdApi
import org.jetbrains.skia.Image
import java.io.File

/** Covers and avatars from Telegram files, decoded once and kept in a small cache. */
object Images {
    private const val MAX = 120
    private val cache = object : LinkedHashMap<Int, ImageBitmap>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, ImageBitmap>?) = size > MAX
    }

    fun peek(fileId: Int): ImageBitmap? = synchronized(cache) { cache[fileId] }

    suspend fun load(fileId: Int): ImageBitmap? {
        peek(fileId)?.let { return it }
        val file = try {
            Td.send(TdApi.DownloadFile(fileId, 1, 0, 0, true))
        } catch (e: Exception) {
            return null
        }
        if (!file.local.isDownloadingCompleted) return null
        val bmp = withContext(Dispatchers.IO) { decode(File(file.local.path).readBytes()) } ?: return null
        synchronized(cache) { cache[fileId] = bmp }
        return bmp
    }

    fun decode(bytes: ByteArray): ImageBitmap? = try {
        Image.makeFromEncoded(bytes).toComposeImageBitmap()
    } catch (e: Exception) {
        null
    }

    /** Average color of a picture: the background tint behind the player. */
    fun averageColor(bmp: ImageBitmap): Color {
        val w = bmp.width
        val h = bmp.height
        if (w == 0 || h == 0) return Color.Black
        val px = IntArray(w * h)
        bmp.readPixels(px)
        var r = 0L
        var g = 0L
        var b = 0L
        var n = 0L
        val step = maxOf(1, (w * h) / 4096)
        var i = 0
        while (i < px.size) {
            val p = px[i]
            r += (p shr 16) and 0xFF
            g += (p shr 8) and 0xFF
            b += p and 0xFF
            n++
            i += step
        }
        return Color((r / n).toInt(), (g / n).toInt(), (b / n).toInt())
    }
}
