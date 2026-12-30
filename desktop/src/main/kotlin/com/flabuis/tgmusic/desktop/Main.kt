package com.flabuis.tgmusic.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.flabuis.tgmusic.desktop.ui.AccessScreen
import com.flabuis.tgmusic.desktop.ui.ApiKeysScreen
import com.flabuis.tgmusic.desktop.ui.AuthScreen
import com.flabuis.tgmusic.desktop.ui.MainScreen
import com.flabuis.tgmusic.desktop.ui.TgMusicTheme
import com.flabuis.tgmusic.desktop.ui.UpdateBanner
import org.drinkless.tdlib.TdApi
import java.awt.GraphicsEnvironment
import java.io.File

/**
 * Loads tdjni.dll and the DLLs it depends on from the app's resources folder.
 * Dependencies go first: Windows then finds them already in memory when tdjni loads.
 */
private fun loadNative(): String? {
    val dirs = listOfNotNull(
        System.getProperty("compose.application.resources.dir"),
        System.getProperty("user.dir") + "/resources/windows",
        System.getProperty("user.dir"),
    ).map(::File).filter { it.isDirectory }
    val dir = dirs.firstOrNull { File(it, "tdjni.dll").exists() || File(it, "libtdjni.so").exists() }
        ?: return "Не найден tdjni.dll (искал в: ${dirs.joinToString()})"
    val libs = dir.listFiles { f -> f.name.endsWith(".dll") || f.name.endsWith(".so") }.orEmpty()
    val (td, deps) = libs.partition { it.name.contains("tdjni") }
    // A few rounds, in case dependencies need each other in some order.
    val left = deps.toMutableList()
    repeat(3) {
        val iter = left.iterator()
        while (iter.hasNext()) {
            val f = iter.next()
            try {
                System.load(f.absolutePath)
                iter.remove()
            } catch (e: Throwable) {
                // try again next round
            }
        }
    }
    left.forEach { Log.w("Native", "not loaded: ${it.name}") }
    return try {
        td.forEach { System.load(it.absolutePath) }
        null
    } catch (e: Throwable) {
        Log.w("Native", "tdjni", e)
        "Не загрузился tdjni.dll: ${e.message}"
    }
}

/** The usual window size, or less if the screen is small (old 1366x768 monitors). */
private fun startSize(): DpSize {
    val screen = GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds // without the taskbar
    return DpSize(minOf(1200, screen.width).dp, minOf(760, screen.height).dp)
}

fun main() {
    Windows7.prepare()
    Log.w("App", "start ${BuildInfo.VERSION}, java ${System.getProperty("java.version")}, " +
        "${System.getProperty("os.name")} ${System.getProperty("os.version")}")
    val nativeError = loadNative()
    if (nativeError == null) {
        ApiConfig.init()
        Library.init()
        Access.init()
        Player.init()
        Lyrics.start()
        MinecraftBridge.init()
        Td.init()
        Hotkeys.init()
    }
    Updater.start()

    application {
        val state = rememberWindowState(size = remember { startSize() }, position = WindowPosition(Alignment.Center))
        Window(
            onCloseRequest = {
                Hotkeys.shutdown()
                MinecraftBridge.shutdown()
                Player.shutdown()
                exitApplication()
            },
            state = state,
            title = "TgMusic ${BuildInfo.VERSION} (бета)",
            onKeyEvent = {
                // Space = play / pause (text fields take it first), Ctrl+→ / Ctrl+← = next / previous.
                if (it.type != KeyEventType.KeyDown) false
                else when {
                    // Ctrl+Alt+Space is a global shortcut (Hotkeys), so only a bare Space here.
                    it.key == Key.Spacebar && !it.isCtrlPressed && !it.isAltPressed -> { Player.toggle(); true }
                    it.isCtrlPressed && it.key == Key.DirectionRight -> { Player.next(); true }
                    it.isCtrlPressed && it.key == Key.DirectionLeft -> { Player.previous(); true }
                    else -> false
                }
            },
        ) {
            window.minimumSize = java.awt.Dimension(900, 560)
            LaunchedEffect(Unit) {
                repeat(2) { withFrameNanos { } } // the first frame may still switch to another renderer
                Log.w("App", "drawing with ${window.renderApi}")
                Windows7.followAero(window)
            }
            TgMusicTheme {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    Column(Modifier.fillMaxSize()) {
                        UpdateBanner()
                        Box(Modifier.weight(1f).fillMaxSize()) {
                            if (nativeError != null) Fatal(nativeError) else Root()
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Fatal(message: String) {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("TgMusic не смог запуститься", style = MaterialTheme.typography.headlineSmall)
            Text(message, Modifier.padding(top = 12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("Лог: ${File(AppDirs.root, "log.txt").absolutePath}", Modifier.padding(top = 12.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Root() {
    val missingKeys by ApiConfig.missing.collectAsState()
    val auth by Td.authState.collectAsState()
    val access by Access.state.collectAsState()

    if (missingKeys) {
        ApiKeysScreen()
        return
    }
    if (auth !is TdApi.AuthorizationStateReady) {
        AuthScreen(auth)
        return
    }
    LaunchedEffect(Unit) { Access.check(force = true) }
    if (access != Access.State.Allowed) {
        AccessScreen(access)
        return
    }
    MainScreen()
}
