package com.flabuis.tgmusic.data

import android.content.Context
import android.util.Log
import com.flabuis.tgmusic.td.Td
import com.flabuis.tgmusic.td.TdException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.drinkless.tdlib.TdApi

/**
 * Who may use TgMusic.
 *
 * The list of allowed people is a private Telegram channel owned by the admin.
 * After login the app sends a join request to it through the invite link below.
 * The admin approves or declines the request in Telegram; removing someone from
 * the channel locks them out on the next check.
 *
 * Posts in that channel that start with a lifetime ("30m", "2h", "1d", or
 * "30м", "2ч", "1д") are shown in the app as announcements until they expire.
 */
object Access {
    /**
     * Invite link of the access channel, made with "Request admin approval" turned on.
     * Empty = no check, everyone gets in.
     */
    const val INVITE_LINK = "https://t.me/+T7OBXp_fkjQxN2Ji"

    private const val TAG = "Access"
    private const val PREFS = "access"
    private const val RECHECK_MS = 5L * 60 * 1000
    private const val MUTE_FOREVER = 367 * 24 * 3600

    sealed interface State {
        data object Checking : State
        data object Allowed : State
        data object Pending : State
        data object Denied : State
        data class Failed(val message: String) : State
    }

    data class Announcement(val id: Long, val text: String, val expiresAt: Long)

    private lateinit var ctx: Context
    private val lock = Mutex()
    private var lastCheck = 0L

    private val _state = MutableStateFlow<State>(State.Checking)
    val state: StateFlow<State> = _state

    private val _announcements = MutableStateFlow<List<Announcement>>(emptyList())
    /** Not yet seen and not expired, oldest first. */
    val announcements: StateFlow<List<Announcement>> = _announcements

    fun init(context: Context) {
        ctx = context.applicationContext
        // Let people who were already allowed in straight away (and offline);
        // the check in the background can still lock them out.
        if (INVITE_LINK.isBlank() || prefs().getBoolean("allowed", false)) _state.value = State.Allowed
    }

    /** Runs after login and whenever the app comes to the front. */
    suspend fun check(force: Boolean = false, resendRequest: Boolean = false) = lock.withLock {
        if (INVITE_LINK.isBlank()) {
            _state.value = State.Allowed
            return@withLock
        }
        val now = System.currentTimeMillis()
        if (!force && _state.value == State.Allowed && now - lastCheck < RECHECK_MS) return@withLock
        lastCheck = now
        try {
            val result = try {
                resolve(resendRequest)
            } catch (e: TdException) {
                fromError(e.error.message) ?: throw e
            }
            set(result)
        } catch (e: Exception) {
            Log.w(TAG, "check failed", e)
            // No internet etc.: keep whatever we knew.
            if (_state.value == State.Checking) {
                _state.value = State.Failed("Не получилось проверить доступ: ${e.message}")
            }
        }
    }

    fun markSeen(id: Long) {
        val seen = seenIds() + id.toString()
        prefs().edit().putStringSet("seen", seen).apply()
        _announcements.value = _announcements.value.filter { it.id != id }
    }

    /** New login on this phone: forget the previous account's access. */
    fun reset() {
        prefs().edit().clear().apply()
        lastCheck = 0
        _announcements.value = emptyList()
        _state.value = if (INVITE_LINK.isBlank()) State.Allowed else State.Checking
    }

    private fun set(s: State) {
        _state.value = s
        val e = prefs().edit().putBoolean("allowed", s == State.Allowed)
        if (s == State.Allowed || s == State.Denied) e.putBoolean("requested", false)
        e.apply()
    }

    private suspend fun resolve(resendRequest: Boolean): State {
        val me = Td.send(TdApi.GetMe())
        val info = Td.send(TdApi.CheckChatInviteLink(INVITE_LINK))
        if (info.chatId != 0L) {
            when (memberStatus(info.chatId, me.id)) {
                is TdApi.ChatMemberStatusCreator,
                is TdApi.ChatMemberStatusAdministrator,
                is TdApi.ChatMemberStatusMember -> {
                    onMember(info.chatId)
                    return State.Allowed
                }
                is TdApi.ChatMemberStatusBanned -> return State.Denied
                else -> {}
            }
        }
        // Request already sent: just wait for the admin, don't spam Telegram with new ones.
        if (prefs().getBoolean("requested", false) && !resendRequest) return State.Pending
        // Not in the channel: ask to join. With admin approval on, Telegram answers
        // INVITE_REQUEST_SENT, which means the request is waiting for the admin.
        return try {
            when (val r = Td.send(TdApi.JoinChatByInviteLink(INVITE_LINK))) {
                is TdApi.ChatJoinResultSuccess -> {
                    onMember(r.chatId)
                    State.Allowed
                }
                is TdApi.ChatJoinResultDeclined -> State.Denied
                else -> { // request sent, waiting for the admin
                    prefs().edit().putBoolean("requested", true).apply()
                    State.Pending
                }
            }
        } catch (e: TdException) {
            val s = fromError(e.error.message) ?: throw e
            if (s == State.Pending) prefs().edit().putBoolean("requested", true).apply()
            s
        }
    }

    private fun fromError(msg: String): State? = when {
        "INVITE_REQUEST_SENT" in msg -> State.Pending
        "USER_ALREADY_PARTICIPANT" in msg -> State.Allowed
        "BANNED" in msg || "CHANNEL_PRIVATE" in msg -> State.Denied
        "INVITE_HASH" in msg -> State.Failed("Ссылка доступа больше не работает. Напиши админу.")
        else -> null
    }

    private suspend fun memberStatus(chatId: Long, userId: Long): TdApi.ChatMemberStatus? = try {
        Td.send(TdApi.GetChatMember(chatId, TdApi.MessageSenderUser(userId))).status
    } catch (e: TdException) {
        null
    }

    private suspend fun onMember(chatId: Long) {
        quietOnce(chatId)
        try {
            loadAnnouncements(chatId)
        } catch (e: Exception) {
            Log.w(TAG, "announcements", e)
        }
    }

    /** First time in the channel: mute it and move it to the archive, so it doesn't bother anyone. */
    private suspend fun quietOnce(chatId: Long) {
        if (prefs().getBoolean("quiet_$chatId", false)) return
        try {
            val chat = Td.send(TdApi.GetChat(chatId))
            val n = chat.notificationSettings
            n.useDefaultMuteFor = false
            n.muteFor = MUTE_FOREVER
            Td.send(TdApi.SetChatNotificationSettings(chatId, n))
            try {
                Td.send(TdApi.AddChatToList(chatId, TdApi.ChatListArchive()))
            } catch (e: TdException) {
                Log.w(TAG, "archive", e)
            }
            prefs().edit().putBoolean("quiet_$chatId", true).apply()
        } catch (e: Exception) {
            Log.w(TAG, "mute", e)
        }
    }

    private suspend fun loadAnnouncements(chatId: Long) {
        val messages = mutableListOf<TdApi.Message>()
        var from = 0L
        // TDLib may return only a part of the history at first; ask a couple of times.
        repeat(3) {
            if (messages.size >= 20) return@repeat
            val batch = Td.send(TdApi.GetChatHistory(chatId, from, 0, 20, false)).messages
            if (batch.isEmpty()) return@repeat
            messages += batch
            from = batch.last().id
        }
        val now = System.currentTimeMillis() / 1000
        val seen = seenIds()
        _announcements.value = messages
            .distinctBy { it.id }
            .mapNotNull { m ->
                val text = (m.content as? TdApi.MessageText)?.text?.text ?: return@mapNotNull null
                val (seconds, body) = parseLifetime(text) ?: return@mapNotNull null
                val expires = m.date.toLong() + seconds
                if (expires <= now || body.isBlank() || m.id.toString() in seen) null
                else Announcement(m.id, body, expires)
            }
            .sortedBy { it.id }
    }

    private val lifetime = Regex("""(?iu)^\s*(\d{1,4})\s*([mhdмчд])(?![\p{L}\d])\s*""")

    /** "2h Текст" -> (7200, "Текст"); null if the post has no lifetime. */
    internal fun parseLifetime(text: String): Pair<Long, String>? {
        val m = lifetime.find(text) ?: return null
        val n = m.groupValues[1].toLong()
        val unit = when (m.groupValues[2].lowercase()) {
            "m", "м" -> 60L
            "h", "ч" -> 3600L
            else -> 86400L
        }
        return n * unit to text.substring(m.range.last + 1).trim()
    }

    private fun seenIds(): Set<String> = prefs().getStringSet("seen", emptySet()) ?: emptySet()

    private fun prefs() = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
