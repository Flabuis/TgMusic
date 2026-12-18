package com.flabuis.tgmusic.desktop

import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.toArgb
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Surface
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedWriter
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.abs

/**
 * Link to the Minecraft mod "TgMusic Lyrics".
 *
 * A plain TCP socket on 127.0.0.1 (only this PC can connect), one JSON object per line.
 * TgMusic -> mod:
 *   {"type":"hello","app":"TgMusic","version":"1.0.12","protocol":1}
 *   {"type":"track","id":..,"title":..,"artist":..,"durationMs":..,"color":0xRRGGBB,"cover":"<png base64>"|null}
 *   {"type":"lyrics","id":..,"status":"loading"|"none"|"synced"|"plain","lines":[[ms,"text"],..],"plain":".."}
 *   {"type":"state","id":..,"playing":true,"positionMs":..,"durationMs":..}
 *   {"type":"stop"}   nothing is playing
 *   {"type":"config","mode":"screen"|"world"|"hidden"}
 * mod -> TgMusic:
 *   {"cmd":"toggle"} {"cmd":"next"} {"cmd":"prev"} {"cmd":"seek","ms":12345} {"cmd":"mode","value":"world"}
 */
object MinecraftBridge {
    private const val TAG = "Minecraft"
    const val PORT = 47815
    private const val PROTOCOL = 1

    private val store = Store("ui")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _enabled = MutableStateFlow(true)
    val enabled: StateFlow<Boolean> = _enabled

    /** How the mod shows lyrics: "screen" (over the screen) or "world" (3D, hanging in the world). */
    private val _mode = MutableStateFlow("screen")
    val mode: StateFlow<String> = _mode

    fun setMode(value: String, fromGame: Boolean = false) {
        if (value !in setOf("screen", "world", "hidden")) return
        _mode.value = value
        if (value != "hidden") store.put("mcMode", value)
        if (!fromGame) broadcast(config())
    }

    private fun config() = JSONObject().put("type", "config").put("mode", _mode.value)

    /** How many games are connected right now (shown in the settings). */
    private val _clients = MutableStateFlow(0)
    val clients: StateFlow<Int> = _clients

    private class Client(val socket: Socket, val out: BufferedWriter)

    private val sockets = CopyOnWriteArrayList<Client>()
    @Volatile private var server: ServerSocket? = null
    private var acceptJob: Job? = null

    // The last messages, so a game that connects mid-song gets everything at once.
    @Volatile private var lastTrack: JSONObject? = null
    @Volatile private var lastLyrics: JSONObject? = null
    @Volatile private var lastState: JSONObject? = null

    fun init() {
        _enabled.value = store.getBoolean("minecraft", true)
        _mode.value = store.getString("mcMode")?.takeIf { it == "screen" || it == "world" } ?: "screen"
        watchPlayer()
        if (_enabled.value) startServer()
    }

    fun setEnabled(on: Boolean) {
        _enabled.value = on
        store.put("minecraft", on)
        if (on) startServer() else stopServer()
    }

    // ----- server -----

    @Synchronized
    private fun startServer() {
        if (server != null) return
        val s = try {
            ServerSocket(PORT, 4, InetAddress.getLoopbackAddress())
        } catch (e: Exception) {
            Log.w(TAG, "port $PORT is busy", e)
            return
        }
        server = s
        acceptJob = scope.launch {
            while (isActive && !s.isClosed) {
                val socket = try {
                    s.accept()
                } catch (e: SocketException) {
                    break // closed
                } catch (e: Exception) {
                    Log.w(TAG, "accept", e)
                    continue
                }
                launch { serve(socket) }
            }
        }
        Log.w(TAG, "listening on 127.0.0.1:$PORT")
    }

    @Synchronized
    private fun stopServer() {
        acceptJob?.cancel()
        runCatching { server?.close() }
        server = null
        sockets.forEach { runCatching { it.socket.close() } }
        sockets.clear()
        _clients.value = 0
    }

    private fun serve(socket: Socket) {
        socket.tcpNoDelay = true
        val client = Client(socket, socket.getOutputStream().bufferedWriter(Charsets.UTF_8))
        sockets += client
        _clients.value = sockets.size
        Log.w(TAG, "game connected")
        try {
            send(client, JSONObject().put("type", "hello").put("app", "TgMusic")
                .put("version", BuildInfo.VERSION).put("protocol", PROTOCOL))
            send(client, config())
            lastTrack?.let { send(client, it) }
            lastLyrics?.let { send(client, it) }
            (lastState ?: JSONObject().put("type", "stop")).let { send(client, it) }

            val reader = socket.getInputStream().bufferedReader(Charsets.UTF_8)
            while (true) {
                val line = reader.readLine() ?: break
                if (line.length > 4096) continue
                runCatching { command(JSONObject(line)) }
            }
        } catch (e: Exception) {
            // game closed or the connection broke: nothing to do
        } finally {
            sockets -= client
            _clients.value = sockets.size
            runCatching { socket.close() }
            Log.w(TAG, "game disconnected")
        }
    }

    private fun command(o: JSONObject) {
        when (o.optString("cmd")) {
            "toggle" -> Player.toggle()
            "next" -> Player.next()
            "prev" -> Player.previous()
            // J in the game cycles the mode: keep the setting here in step.
            "mode" -> setMode(o.optString("value"), fromGame = true)
            "seek" -> {
                val d = Player.state.value.durationMs
                val ms = o.optLong("ms", -1)
                if (ms >= 0) Player.seek(if (d > 0) ms.coerceAtMost(d) else ms)
            }
        }
    }

    private fun send(c: Client, o: JSONObject) {
        try {
            synchronized(c) {
                c.out.write(o.toString())
                c.out.write("\n")
                c.out.flush()
            }
        } catch (e: Exception) {
            sockets -= c
            _clients.value = sockets.size
            runCatching { c.socket.close() }
        }
    }

    private fun broadcast(o: JSONObject) {
        for (c in sockets) send(c, o)
    }

    // ----- what is playing -----

    private fun watchPlayer() {
        // Track: title, artist, cover and its color.
        scope.launch {
            Player.state
                .map { it.track }
                .distinctUntilChanged { a, b -> a?.mediaId == b?.mediaId }
                .collectLatest { t ->
                    if (t == null) {
                        lastTrack = null
                        lastLyrics = null
                        lastState = null
                        broadcast(JSONObject().put("type", "stop"))
                        return@collectLatest
                    }
                    val msg = JSONObject()
                        .put("type", "track")
                        .put("id", t.mediaId)
                        .put("title", t.title)
                        .put("artist", t.artist)
                        .put("durationMs", t.duration * 1000L)
                        .put("color", 0x2A2A2A)
                        .put("cover", JSONObject.NULL)
                    lastTrack = msg
                    broadcast(msg)
                    // The cover comes a moment later: no reason to hold the title back for it.
                    val png = cover(t)
                    if (png != null && lastTrack === msg) {
                        val withCover = JSONObject(msg.toString())
                            .put("cover", Base64.getEncoder().encodeToString(png.first))
                            .put("color", png.second)
                        lastTrack = withCover
                        broadcast(withCover)
                    }
                }
        }
        // Lyrics of the current track.
        scope.launch {
            Lyrics.state.collect { l ->
                val id = l.mediaId ?: return@collect
                val msg = JSONObject().put("type", "lyrics").put("id", id)
                when (val s = l.state) {
                    LyricsState.None, LyricsState.Loading -> msg.put("status", "loading")
                    LyricsState.NotFound -> msg.put("status", "none")
                    is LyricsState.Ready -> {
                        if (s.synced != null) {
                            val arr = JSONArray()
                            for (line in s.synced) arr.put(JSONArray().put(line.timeMs).put(line.text))
                            msg.put("status", "synced").put("lines", arr)
                        } else {
                            msg.put("status", "plain").put("plain", s.plain ?: "")
                        }
                    }
                }
                lastLyrics = msg
                broadcast(msg)
            }
        }
        // Position: on play / pause / seek right away, otherwise once a second (the mod counts in between).
        scope.launch {
            var sentPlaying: Boolean? = null
            var sentId: String? = null
            var sentPos = 0L
            var sentAt = 0L
            while (isActive) {
                val s = Player.state.value
                val id = s.mediaId
                if (id != null) {
                    val now = System.currentTimeMillis()
                    val expected = if (sentPlaying == true) sentPos + (now - sentAt) else sentPos
                    val jumped = abs(expected - s.positionMs) > 1500
                    val playing = s.playing && !s.loading
                    if (playing != sentPlaying || id != sentId || jumped || now - sentAt >= 1000) {
                        val msg = JSONObject()
                            .put("type", "state")
                            .put("id", id)
                            .put("playing", playing)
                            .put("positionMs", s.positionMs)
                            .put("durationMs", s.durationMs)
                        lastState = msg
                        if (sockets.isNotEmpty()) broadcast(msg)
                        sentPlaying = playing
                        sentId = id
                        sentPos = s.positionMs
                        sentAt = now
                    }
                }
                delay(150)
            }
        }
    }

    /** Cover as a small PNG (Minecraft textures are PNG) plus its average color. */
    private suspend fun cover(t: Track): Pair<ByteArray, Int>? {
        val fileId = t.coverLarge ?: t.coverSmall ?: return null
        val bmp = Images.load(fileId) ?: return null
        return try {
            val color = Images.averageColor(bmp).toArgb() and 0xFFFFFF
            val src = Image.makeFromBitmap(bmp.asSkiaBitmap())
            val size = 64 // the game's favicon texture wants exactly 64x64
            val surface = Surface.makeRasterN32Premul(size, size)
            // Center crop to a square, like the cover in the app.
            val side = minOf(src.width, src.height).toFloat()
            val l = (src.width - side) / 2f
            val top = (src.height - side) / 2f
            surface.canvas.drawImageRect(src, Rect.makeXYWH(l, top, side, side), Rect.makeWH(size.toFloat(), size.toFloat()))
            val png = surface.makeImageSnapshot().encodeToData(EncodedImageFormat.PNG)?.bytes ?: return null
            png to color
        } catch (e: Exception) {
            Log.w(TAG, "cover", e)
            null
        }
    }

    fun shutdown() = stopServer()
}
