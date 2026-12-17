package com.flabuis.tgmusic.desktop

import java.io.File
import java.util.Properties

/** Where the app keeps its data: %APPDATA%\TgMusic on Windows, ~/.tgmusic elsewhere. */
object AppDirs {
    val root: File by lazy {
        val appData = System.getenv("APPDATA")
        val dir = if (!appData.isNullOrBlank()) File(appData, "TgMusic") else File(System.getProperty("user.home"), ".tgmusic")
        dir.apply { mkdirs() }
    }

    fun dir(name: String) = File(root, name).apply { mkdirs() }
}

/** Tiny key-value store on disk, the desktop stand-in for SharedPreferences. */
class Store(name: String) {
    private val file = File(AppDirs.root, "$name.properties")
    private val props = Properties()

    init {
        if (file.exists()) runCatching { file.reader(Charsets.UTF_8).use { props.load(it) } }
    }

    @Synchronized fun getString(key: String): String? = props.getProperty(key)
    fun getInt(key: String, def: Int = 0) = getString(key)?.toIntOrNull() ?: def
    fun getLong(key: String, def: Long = 0) = getString(key)?.toLongOrNull() ?: def
    fun getBoolean(key: String, def: Boolean = false) = getString(key)?.toBooleanStrictOrNull() ?: def
    fun getFloat(key: String, def: Float) = getString(key)?.toFloatOrNull() ?: def

    @Synchronized fun contains(key: String) = props.containsKey(key)

    @Synchronized fun put(key: String, value: Any?) {
        if (value == null) props.remove(key) else props.setProperty(key, value.toString())
        save()
    }

    @Synchronized fun putAll(values: Map<String, Any?>) {
        for ((k, v) in values) if (v == null) props.remove(k) else props.setProperty(k, v.toString())
        save()
    }

    @Synchronized fun remove(key: String) {
        props.remove(key)
        save()
    }

    @Synchronized fun clear() {
        props.clear()
        save()
    }

    private fun save() {
        runCatching {
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writer(Charsets.UTF_8).use { props.store(it, null) }
            if (!tmp.renameTo(file)) {
                file.delete()
                tmp.renameTo(file)
            }
        }
    }
}
