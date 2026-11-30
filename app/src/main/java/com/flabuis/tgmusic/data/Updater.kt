package com.flabuis.tgmusic.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings as AndroidSettings
import android.util.Log
import androidx.core.content.FileProvider
import com.flabuis.tgmusic.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.DataInputStream
import java.io.EOFException
import java.io.File
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.InflaterInputStream
import java.util.zip.ZipFile

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    /**
     * [url]/[size]: full APK for this phone. [patchUrl]/[patchSize]: small patch from the
     * installed version, if there is one; the full APK is the fallback.
     */
    data class Available(
        val version: String, val code: Int, val notes: String, val url: String, val size: Long,
        val patchUrl: String? = null, val patchSize: Long = 0,
    ) : UpdateState {
        val downloadSize: Long get() = if (patchUrl != null) patchSize else size
    }
    data class Downloading(val version: String, val progress: Float) : UpdateState
    data class Ready(val version: String, val file: File) : UpdateState
    data class Failed(val message: String) : UpdateState
}

/** Checks GitHub releases of TgMusic and installs a newer APK. */
object Updater {
    private const val LATEST = "https://api.github.com/repos/Flabuis/TgMusic/releases/latest"
    private const val CHECK_EVERY_MS = 3L * 3600 * 1000
    private const val TAG = "Updater"
    private val ABIS = listOf("arm64-v8a", "armeabi-v7a")

    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state

    private var lastCheck = 0L
    private lateinit var appContext: Context

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    /** Quiet check on app start; shows nothing if offline or nothing new. */
    suspend fun checkInBackground() {
        if (System.currentTimeMillis() - lastCheck < CHECK_EVERY_MS) return
        if (_state.value !is UpdateState.Idle && _state.value !is UpdateState.UpToDate) return
        val result = check()
        if (result is UpdateState.Failed) _state.value = UpdateState.Idle
    }

    suspend fun check(): UpdateState {
        _state.value = UpdateState.Checking
        lastCheck = System.currentTimeMillis()
        val result = try {
            withContext(Dispatchers.IO) { fetchLatest() }
        } catch (e: Exception) {
            UpdateState.Failed("Не удалось проверить: ${e.message}")
        }
        _state.value = result
        return result
    }

    private fun fetchLatest(): UpdateState {
        val conn = URL(LATEST).openConnection() as HttpURLConnection
        conn.setRequestProperty("Accept", "application/vnd.github+json")
        conn.setRequestProperty("User-Agent", "TgMusic/${BuildConfig.VERSION_NAME}")
        conn.connectTimeout = 10_000
        conn.readTimeout = 15_000
        try {
            when (conn.responseCode) {
                200 -> {}
                404 -> return UpdateState.Failed("Репозиторий закрыт или релизов нет")
                else -> return UpdateState.Failed("GitHub ответил ${conn.responseCode}")
            }
            val json = JSONObject(conn.inputStream.bufferedReader().readText())
            val tag = json.optString("tag_name") // "v1.0.27"
            val code = tag.substringAfterLast('.').toIntOrNull() ?: return UpdateState.UpToDate
            if (code <= BuildConfig.VERSION_CODE) return UpdateState.UpToDate
            val assets = json.optJSONArray("assets") ?: return UpdateState.UpToDate
            val list = (0 until assets.length()).map { assets.getJSONObject(it) }
            fun named(name: String) = list.firstOrNull { it.optString("name") == name }
            val version = tag.removePrefix("v")
            // Full APK: the one for this processor, else the universal one.
            val abi = Build.SUPPORTED_ABIS.firstOrNull { it in ABIS }
            val apk = abi?.let { named("TgMusic-$version-$it.apk") }
                ?: named("TgMusic-$version.apk")
                ?: list.firstOrNull { it.optString("name").endsWith(".apk") }
                ?: return UpdateState.UpToDate
            // Patch from exactly the installed build.
            val patch = installedVariant()?.let { named("TgMusic-${BuildConfig.VERSION_NAME}-to-$version-$it.patch") }
            return UpdateState.Available(
                version = version,
                code = code,
                notes = json.optString("body").trim(),
                url = apk.optString("browser_download_url"),
                size = apk.optLong("size"),
                patchUrl = patch?.optString("browser_download_url"),
                patchSize = patch?.optLong("size") ?: 0,
            )
        } finally {
            conn.disconnect()
        }
    }

    suspend fun download(context: Context, update: UpdateState.Available) {
        _state.value = UpdateState.Downloading(update.version, 0f)
        try {
            val file = withContext(Dispatchers.IO) {
                val dir = File(context.cacheDir, "updates").apply { mkdirs() }
                dir.listFiles()?.forEach { it.delete() }
                val out = File(dir, "TgMusic-${update.version}.apk")
                val patched = update.patchUrl?.let { url ->
                    try {
                        val patch = File(dir, "update.patch")
                        fetch(url, patch, update.patchSize) { p ->
                            _state.value = UpdateState.Downloading(update.version, p * 0.8f)
                        }
                        _state.value = UpdateState.Downloading(update.version, 0.85f)
                        applyPatch(File(context.applicationInfo.sourceDir), patch, out)
                        patch.delete()
                        out
                    } catch (e: Exception) {
                        // Anything off (other build installed, broken download): take the full APK.
                        Log.w(TAG, "patch failed, downloading the full APK", e)
                        out.delete()
                        null
                    }
                }
                patched ?: out.also { f ->
                    fetch(update.url, f, update.size) { p ->
                        _state.value = UpdateState.Downloading(update.version, p)
                    }
                }
            }
            _state.value = UpdateState.Ready(update.version, file)
            install(context, file)
        } catch (e: Exception) {
            _state.value = UpdateState.Failed(e.message ?: "Ошибка загрузки")
        }
    }

    private fun fetch(from: String, out: File, expectedSize: Long, onProgress: (Float) -> Unit) {
        var url = URL(from)
        var conn: HttpURLConnection
        // GitHub redirects to its file storage; follow it by hand to be safe.
        var hops = 0
        while (true) {
            conn = url.openConnection() as HttpURLConnection
            conn.instanceFollowRedirects = false
            conn.setRequestProperty("User-Agent", "TgMusic/${BuildConfig.VERSION_NAME}")
            conn.connectTimeout = 15_000
            conn.readTimeout = 30_000
            val code = conn.responseCode
            if (code in 300..399 && hops++ < 5) {
                url = URL(url, conn.getHeaderField("Location"))
                conn.disconnect()
                continue
            }
            if (code != 200) throw IllegalStateException("Ошибка загрузки: $code")
            break
        }
        val total = conn.contentLengthLong.takeIf { it > 0 } ?: expectedSize
        try {
            conn.inputStream.use { input ->
                out.outputStream().use { output ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    var lastEmit = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        output.write(buf, 0, n)
                        done += n
                        if (done - lastEmit > 128 * 1024 && total > 0) {
                            lastEmit = done
                            onProgress(done.toFloat() / total)
                        }
                    }
                }
            }
        } finally {
            conn.disconnect()
        }
    }

    /**
     * Which build is installed: "arm64-v8a", "armeabi-v7a" or "universal",
     * by the native libraries inside our own APK.
     */
    private fun installedVariant(): String? = try {
        ZipFile(appContext.applicationInfo.sourceDir).use { zip ->
            val found = ABIS.filter { abi -> zip.getEntry("lib/$abi/libtdjni.so") != null }
            when (found.size) {
                0 -> null
                1 -> found[0]
                else -> "universal"
            }
        }
    } catch (e: Exception) {
        Log.w(TAG, "variant", e)
        null
    }

    /** Rebuilds the new APK from the installed one and a patch made by .github/scripts/mkpatch.py. */
    private fun applyPatch(old: File, patch: File, out: File) {
        DataInputStream(patch.inputStream().buffered()).use { head ->
            val magic = ByteArray(9).also { head.readFully(it) }
            if (String(magic, Charsets.US_ASCII) != "TGMPATCH1") throw IllegalStateException("bad patch")
            val newSize = readLong(head)
            val hash = ByteArray(32).also { head.readFully(it) }
            val body = DataInputStream(InflaterInputStream(head).buffered(256 * 1024))
            val sha = MessageDigest.getInstance("SHA-256")
            RandomAccessFile(old, "r").use { src ->
                out.outputStream().buffered(256 * 1024).use { dst ->
                    val a = ByteArray(64 * 1024)
                    val b = ByteArray(64 * 1024)
                    var oldPos = 0L
                    var written = 0L
                    while (written < newSize) {
                        val diffLen = readLong(body)
                        val extraLen = readLong(body)
                        val seek = readLong(body)
                        if (diffLen < 0 || extraLen < 0 || written + diffLen + extraLen > newSize) {
                            throw IllegalStateException("bad patch")
                        }
                        // diff: old bytes + patch bytes
                        var left = diffLen
                        src.seek(oldPos)
                        while (left > 0) {
                            val n = minOf(left, a.size.toLong()).toInt()
                            body.readFully(a, 0, n)
                            src.readFully(b, 0, n)
                            for (i in 0 until n) a[i] = (a[i] + b[i]).toByte()
                            dst.write(a, 0, n)
                            sha.update(a, 0, n)
                            left -= n
                        }
                        // extra: new bytes as is
                        left = extraLen
                        while (left > 0) {
                            val n = minOf(left, a.size.toLong()).toInt()
                            body.readFully(a, 0, n)
                            dst.write(a, 0, n)
                            sha.update(a, 0, n)
                            left -= n
                        }
                        written += diffLen + extraLen
                        oldPos += diffLen + seek
                    }
                }
            }
            if (!sha.digest().contentEquals(hash)) throw IllegalStateException("patched APK doesn't match")
        }
    }

    private fun readLong(input: DataInputStream): Long {
        var v = 0L
        for (i in 0 until 8) {
            val b = input.read()
            if (b < 0) throw EOFException()
            v = v or (b.toLong() shl (8 * i))
        }
        return v
    }

    /** Opens Android's installer. If installing from TgMusic isn't allowed yet, opens that setting first. */
    fun install(context: Context, file: File) {
        if (Build.VERSION.SDK_INT >= 26 && !context.packageManager.canRequestPackageInstalls()) {
            context.startActivity(
                Intent(AndroidSettings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            return
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        context.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    fun dismiss() {
        _state.value = UpdateState.Idle
    }
}
