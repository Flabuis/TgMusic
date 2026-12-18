package com.flabuis.tgmusic.desktop

import com.github.kwhat.jnativehook.GlobalScreen
import com.github.kwhat.jnativehook.NativeInputEvent
import com.github.kwhat.jnativehook.keyboard.NativeKeyEvent
import com.github.kwhat.jnativehook.keyboard.NativeKeyListener
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.logging.Level
import java.util.logging.Logger

/**
 * Keys that work even when TgMusic is minimized:
 *  - the keyboard's media keys (play/pause, next, previous);
 *  - Ctrl+Alt+Space / Ctrl+Alt+PgDn / Ctrl+Alt+PgUp.
 * Arrows are avoided on purpose: Ctrl+Alt+arrow rotates the screen on many laptops.
 * Keys are only listened to, never swallowed, so other programs keep working as before.
 */
object Hotkeys {
    private const val TAG = "Hotkeys"
    private val store = Store("ui")

    private val _enabled = MutableStateFlow(true)
    val enabled: StateFlow<Boolean> = _enabled

    @Volatile private var registered = false

    private val listener = object : NativeKeyListener {
        override fun nativeKeyPressed(e: NativeKeyEvent) {
            val mods = e.modifiers
            val ctrlAlt = (mods and NativeInputEvent.CTRL_MASK) != 0 && (mods and NativeInputEvent.ALT_MASK) != 0
            when {
                e.keyCode == NativeKeyEvent.VC_MEDIA_PLAY -> Player.toggle()
                e.keyCode == NativeKeyEvent.VC_MEDIA_NEXT -> Player.next()
                e.keyCode == NativeKeyEvent.VC_MEDIA_PREVIOUS -> Player.previous()
                ctrlAlt && e.keyCode == NativeKeyEvent.VC_SPACE -> Player.toggle()
                ctrlAlt && e.keyCode == NativeKeyEvent.VC_PAGE_DOWN -> Player.next()
                ctrlAlt && e.keyCode == NativeKeyEvent.VC_PAGE_UP -> Player.previous()
            }
        }
    }

    fun init() {
        Logger.getLogger(GlobalScreen::class.java.`package`.name).apply {
            level = Level.OFF
            useParentHandlers = false
        }
        _enabled.value = store.getBoolean("hotkeys", true)
        if (_enabled.value) register()
    }

    fun setEnabled(on: Boolean) {
        _enabled.value = on
        store.put("hotkeys", on)
        if (on) register() else unregister()
    }

    private fun register() {
        if (registered) return
        try {
            GlobalScreen.registerNativeHook()
            GlobalScreen.addNativeKeyListener(listener)
            registered = true
        } catch (e: Throwable) {
            Log.w(TAG, "global keys unavailable", e)
        }
    }

    private fun unregister() {
        if (!registered) return
        try {
            GlobalScreen.removeNativeKeyListener(listener)
            GlobalScreen.unregisterNativeHook()
        } catch (e: Throwable) {
            Log.w(TAG, "unregister", e)
        }
        registered = false
    }

    fun shutdown() = unregister()
}
