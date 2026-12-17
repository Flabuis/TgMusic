package com.flabuis.tgmusic.desktop

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import java.io.File
import java.io.IOException
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Log file next to the app data (%APPDATA%\TgMusic\log.txt), so a broken beta can be debugged. */
object Log {
    private val file by lazy { File(AppDirs.root, "log.txt").also { if (it.length() > 2_000_000) it.delete() } }
    private val fmt = SimpleDateFormat("dd.MM HH:mm:ss")

    @Synchronized
    fun w(tag: String, msg: String, e: Throwable? = null) {
        val line = buildString {
            append(fmt.format(Date())).append(" [").append(tag).append("] ").append(msg)
            if (e != null) {
                val sw = StringWriter()
                e.printStackTrace(PrintWriter(sw))
                append('\n').append(sw)
            }
        }
        System.err.println(line)
        runCatching { file.appendText(line + "\n") }
    }
}

class TdException(val error: TdApi.Error) : IOException("${error.code}: ${error.message}")

/** Telegram API keys: from the build (GitHub Secrets) or typed in by the user. */
object ApiConfig {
    private val store = Store("api")
    val missing = MutableStateFlow(false)

    fun init() {
        if (BuildInfo.TG_API_ID != 0 && BuildInfo.TG_API_HASH.isNotEmpty()) {
            store.putAll(mapOf("id" to BuildInfo.TG_API_ID, "hash" to BuildInfo.TG_API_HASH))
        }
        missing.value = apiId() == 0 || apiHash().isEmpty()
    }

    fun apiId(): Int = if (BuildInfo.TG_API_ID != 0) BuildInfo.TG_API_ID else store.getInt("id")
    fun apiHash(): String = BuildInfo.TG_API_HASH.ifEmpty { store.getString("hash").orEmpty() }

    fun save(id: Int, hash: String) {
        store.putAll(mapOf("id" to id, "hash" to hash.trim()))
        missing.value = false
        Td.onApiConfigReady()
    }
}

/** Thin Kotlin wrapper around the TDLib Java client (same as on Android). */
object Td {
    private const val TAG = "Td"

    @Volatile private var client: Client? = null
    @Volatile private var waitingForParams = false

    private val _authState = MutableStateFlow<TdApi.AuthorizationState?>(null)
    val authState: StateFlow<TdApi.AuthorizationState?> = _authState

    private val _fileUpdates = MutableSharedFlow<TdApi.File>(extraBufferCapacity = 512)
    val fileUpdates: SharedFlow<TdApi.File> = _fileUpdates

    fun init() {
        try {
            Client.execute(TdApi.SetLogVerbosityLevel(1))
        } catch (e: Throwable) {
            Log.w(TAG, "Can't set log level", e)
        }
        createClient()
    }

    private fun createClient() {
        client = Client.create(
            { onUpdate(it) },
            { Log.w(TAG, "update error", it) },
            { Log.w(TAG, "error", it) },
        )
    }

    private fun onUpdate(obj: TdApi.Object) {
        when (obj) {
            is TdApi.UpdateAuthorizationState -> {
                val state = obj.authorizationState
                _authState.value = state
                when (state) {
                    is TdApi.AuthorizationStateWaitTdlibParameters -> sendParameters()
                    is TdApi.AuthorizationStateClosed -> {
                        Access.reset()
                        Library.clear()
                        createClient()
                    }
                    else -> {}
                }
            }
            is TdApi.UpdateFile -> _fileUpdates.tryEmit(obj.file)
            is TdApi.UpdateChatTitle -> Library.onTitleChanged(obj.chatId, obj.title)
            is TdApi.UpdateChatPhoto -> Library.onPhotoChanged(obj.chatId)
        }
    }

    fun onApiConfigReady() {
        if (waitingForParams) sendParameters()
    }

    private fun sendParameters() {
        if (ApiConfig.apiId() == 0 || ApiConfig.apiHash().isEmpty()) {
            waitingForParams = true
            return
        }
        waitingForParams = false
        val params = TdApi.SetTdlibParameters().apply {
            useTestDc = false
            databaseDirectory = AppDirs.dir("tdlib").absolutePath
            filesDirectory = AppDirs.dir("tdfiles").absolutePath
            databaseEncryptionKey = ByteArray(0)
            useFileDatabase = true
            useChatInfoDatabase = true
            useMessageDatabase = true
            useSecretChats = false
            apiId = ApiConfig.apiId()
            apiHash = ApiConfig.apiHash()
            systemLanguageCode = "ru"
            deviceModel = "PC"
            systemVersion = System.getProperty("os.name") ?: "Windows"
            applicationVersion = "TgMusic Desktop ${BuildInfo.VERSION}"
        }
        client?.send(params) { result ->
            if (result is TdApi.Error) Log.w(TAG, "setTdlibParameters: ${result.message}")
        }
    }

    /** Sends a request and suspends until the result arrives. Throws [TdException] on error. */
    @Suppress("UNCHECKED_CAST")
    suspend fun <T : TdApi.Object> send(function: TdApi.Function<T>): T =
        suspendCancellableCoroutine { cont ->
            val c = client
            if (c == null) {
                cont.resumeWithException(IOException("TDLib not ready"))
                return@suspendCancellableCoroutine
            }
            c.send(function) { result ->
                if (!cont.isActive) return@send
                if (result is TdApi.Error) cont.resumeWithException(TdException(result))
                else cont.resume(result as T)
            }
        }

    /** Fire-and-forget request. */
    fun sendAsync(function: TdApi.Function<*>) {
        client?.send(function, null)
    }
}
