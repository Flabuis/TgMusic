package com.flabuis.tgmusic.desktop

import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.awt.ComposeWindow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.jetbrains.skiko.GraphicsApi
import java.lang.reflect.Method

/**
 * What Windows 7 needs to run the same player with the same animations.
 * On newer Windows everything here does nothing.
 *
 * The other half is in the build: all DLLs may only use functions Windows 7 has
 * (.github/scripts/win7_check.py) and the C++ runtime lies next to TgMusic.exe (build.gradle.kts).
 */
object Windows7 {
    private const val TAG = "Win7"

    /** Windows 7 calls itself 6.1. */
    val active = System.getProperty("os.name").orEmpty().startsWith("Windows") && System.getProperty("os.version") == "6.1"

    /** First thing in main(), before any window code. */
    fun prepare() {
        if (!active) return
        // No DirectX 12 there: draw with OpenGL straight away instead of failing into it.
        if (System.getProperty("skiko.renderApi") == null) System.setProperty("skiko.renderApi", "OPENGL")
        // The window is painted by Skiko alone. Java's own Direct3D 9 layer would only get in its way.
        System.setProperty("sun.java2d.d3d", "false")
    }

    /*
     * Skiko waits for the next screen refresh with DwmFlush(), and that works only while Aero is on.
     * With the Basic or Classic theme it returns at once: nothing limits the frames any more, and the
     * live background would keep the video card at 100%. So while Aero is off, the video driver's own
     * vsync is switched on, and pace() catches drivers where vsync is disabled in the settings.
     */

    @Volatile private var aero = true

    private val aeroOn: Method? by lazy { method("sun.awt.Win32GraphicsEnvironment", "isDWMCompositionEnabled") }
    private val setSwapInterval: Method? by lazy {
        method("org.jetbrains.skiko.redrawer.WindowsOpenGLRedrawerKt", "access\$setSwapInterval", Int::class.java)
    }

    private fun method(cls: String, name: String, vararg args: Class<*>): Method? = try {
        Class.forName(cls).getMethod(name, *args)
    } catch (e: Throwable) {
        Log.w(TAG, "no $name", e)
        null
    }

    /** Runs on the UI thread while the window is open: that's where its OpenGL context lives. */
    suspend fun followAero(window: ComposeWindow) {
        if (!active) return
        var vsync = false // Skiko starts with the driver's vsync off
        while (true) {
            withFrameNanos { }
            try {
                aero = aeroOn?.invoke(null) as? Boolean ?: true
                if (vsync == aero && window.renderApi == GraphicsApi.OPENGL) {
                    vsync = !aero
                    setSwapInterval?.invoke(null, if (vsync) 1 else 0)
                    Log.w(TAG, if (vsync) "Aero is off, vsync by the driver" else "Aero is on")
                }
            } catch (e: Throwable) {
                Log.w(TAG, "vsync", e)
                return
            }
            delay(1000)
        }
    }

    private val frameNanos by lazy {
        val hz = runCatching {
            java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice.displayMode.refreshRate
        }.getOrDefault(0)
        1_000_000_000L / (if (hz in 30..500) hz else 60)
    }
    private var lastFrame = 0L

    /** Call once per frame of an endless animation. Sleeps only if frames come faster than the screen shows them. */
    suspend fun pace() {
        if (!active || aero) return
        val wait = lastFrame + frameNanos - System.nanoTime()
        // With a working vsync frames are a full refresh apart, give or take a millisecond.
        if (wait > 2_000_000) withContext(Dispatchers.IO) { Thread.sleep(wait / 1_000_000) }
        lastFrame = System.nanoTime()
    }
}
