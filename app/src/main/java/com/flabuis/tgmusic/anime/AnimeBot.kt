package com.flabuis.tgmusic.anime

import com.flabuis.tgmusic.td.Td
import com.flabuis.tgmusic.td.TdException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import org.drinkless.tdlib.TdApi
import java.util.concurrent.atomic.AtomicReference

/** One search result from the bot's inline search. */
data class AnimeResult(
    val queryId: Long,
    val resultId: String,
    val title: String,
    val description: String,
    val thumbFileId: Int?,
    val rating: String?,
    val year: String?,
    val episodes: Int?,
)

/** A button under a bot message (only callback buttons can be pressed from here). */
class BotButton(val text: String, val data: ByteArray?) {
    /** Text without emoji and spaces, e.g. "🎞 12" -> "12". */
    val clean: String get() = text.replace(Regex("[^\\p{L}\\p{N}/.:+-]"), "").trim()
    fun has(vararg parts: String) = parts.any { text.contains(it, ignoreCase = true) }
}

/** A message from the bot: text, maybe a photo or a video, and its buttons. */
class BotMessage(
    val id: Long,
    val text: String,
    val photoFileId: Int?,
    val video: TdApi.Video?,
    val buttons: List<List<BotButton>>,
) {
    val allButtons: List<BotButton> get() = buttons.flatten()

    /** The bot asks to pick a dubbing studio first (buttons like "🟢 1-12 🎙 NextVoice 👁 2 тыс. 📽 1080p"). */
    val voiceOptions: List<VoiceOption>
        get() = allButtons.filter { it.data != null && it.has("🎙") }.map { VoiceOption.parse(it) }
    fun find(vararg parts: String): BotButton? = allButtons.firstOrNull { b -> b.data != null && b.has(*parts) }
}

/** One dubbing studio from the bot's list. */
class VoiceOption(val name: String, val episodes: String?, val views: String?, val qualities: String?, val button: BotButton) {
    companion object {
        fun parse(b: BotButton): VoiceOption {
            val t = b.text
            val name = t.substringAfter("🎙").substringBefore("👁").trim().ifBlank { t }
            val episodes = Regex("""(\d+\s*-\s*\d+|\d+)""").find(t.substringBefore("🎙"))?.value
            val views = t.substringAfter("👁", "").substringBefore("📽").trim().ifBlank { null }
            val qualities = Regex("""(\d{3,4}p[,\s\dp]*)""").find(t.substringAfter("📽", ""))?.value?.trim(' ', ',')
            return VoiceOption(name, episodes, views, qualities, b)
        }

        /** The option for a dubbing picked before, by name ("AniLibria" matches "AniLibria.TV"). */
        fun match(options: List<VoiceOption>, name: String?): VoiceOption? {
            fun norm(s: String) = s.lowercase().filter { it.isLetterOrDigit() }
            val want = name?.let { norm(it) }?.takeIf { it.isNotEmpty() } ?: return null
            return options.firstOrNull { norm(it.name) == want }
                ?: options.firstOrNull { o ->
                    val have = norm(o.name)
                    have.length >= 3 && (have.startsWith(want) || want.startsWith(have))
                }
        }
    }
}

/** What's on screen while watching: the episode video plus the controls the bot offers. */
class EpisodeState(val msg: BotMessage) {
    val video: TdApi.Video? get() = msg.video
    val episode: Int? = Regex("""Серия\s+(\d+)\s+из\s+(\d+)""").find(msg.text)?.groupValues?.get(1)?.toIntOrNull()
    val total: Int? = Regex("""Серия\s+(\d+)\s+из\s+(\d+)""").find(msg.text)?.groupValues?.get(2)?.toIntOrNull()
    val voice: String? = Regex("""Озвучка:\s*(.+)""").find(msg.text)?.groupValues?.get(1)?.cleanLabel()
    val quality: String? = Regex("""Качество:\s*(\S+)""").find(msg.text)?.groupValues?.get(1)

    /** Opening start..end in seconds, from "Опенинг: 00;54 - 02:25". */
    val opening: IntRange? = Regex("""Опенинг:.*?(\d{1,2})[:;](\d{2}).*?(\d{1,2})[:;](\d{2})""").find(msg.text)?.let {
        val (m1, s1, m2, s2) = it.destructured
        (m1.toInt() * 60 + s1.toInt())..(m2.toInt() * 60 + s2.toInt())
    }

    /** Episode buttons on the current page: number -> button (current one has 🔵). */
    val episodes: List<Pair<Int, BotButton>> = msg.allButtons.mapNotNull { b ->
        if (b.has("/", "➡", "⬅", "⏩", "⏪", "✅", "🔄", "💬", "📸", "🎥")) return@mapNotNull null
        if (b.text.any { it.isLetter() }) return@mapNotNull null
        val n = b.clean.toIntOrNull() ?: return@mapNotNull null
        n to b
    }
    val currentEpisodeButton: Int? = msg.allButtons.firstOrNull { it.has("🔵") }?.clean?.toIntOrNull()
    val nextPage: BotButton? = msg.allButtons.firstOrNull { it.has("➡") && it.data != null }
    val prevPage: BotButton? = msg.allButtons.firstOrNull { it.has("⬅") && it.data != null }
    val nextEpisode: BotButton? = msg.allButtons.firstOrNull { it.has("⏩") && it.data != null }
    val pageLabel: String? = msg.allButtons.firstOrNull { Regex("""\d+\s*/\s*\d+""").containsMatchIn(it.text) }?.clean

    /** Quality buttons: label like "720", selected one has ✅. */
    val qualities: List<Triple<String, BotButton, Boolean>> = msg.allButtons.mapNotNull { b ->
        if (!b.has("✅", "🔄")) return@mapNotNull null
        val q = Regex("""(2160|1440|1080|720|480|360|240)""").find(b.text)?.value ?: return@mapNotNull null
        Triple(q, b, b.has("✅"))
    }
    val changeVoice: BotButton? = msg.find("озвучк")
}

private fun String.cleanLabel() = replace(Regex("^[^\\p{L}\\p{N}]+"), "").trim()

/**
 * Talks to @AniMetkai the same way you do by hand: inline search, sending the chosen
 * result to the bot, pressing its buttons and reading what it answers.
 *
 * One conversation step at a time: the bot keeps one "player" message and edits it on every
 * press, so two steps at once would mix up whose answer is whose.
 */
object AnimeBot {
    const val USERNAME = "AniMetkai"
    @Volatile private var chatId = 0L
    @Volatile private var botUserId = 0L
    private val turn = Mutex()
    /** Requests whose own result doesn't matter run here, so nobody waits for them. */
    private val background = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** How long one try waits for the bot before looking again / pressing again. */
    private const val TRY_MS = 12_000L

    /** Last raw answer from the bot, for the "what did the bot say" helper screen. */
    @Volatile var lastRaw: BotMessage? = null
        private set

    private suspend fun ensure() {
        if (chatId != 0L) return
        val chat = Td.send(TdApi.SearchPublicChat(USERNAME))
        val type = chat.type as? TdApi.ChatTypePrivate ?: error("@$USERNAME не бот")
        botUserId = type.userId
        Td.watchChat(chat.id)
        chatId = chat.id
    }

    suspend fun search(query: String): List<AnimeResult> {
        ensure()
        val r = Td.send(TdApi.GetInlineQueryResults(botUserId, chatId, null, query, ""))
        return r.results.mapNotNull { res ->
            val (id, title, desc, thumb) = when (res) {
                is TdApi.InlineQueryResultArticle -> listOf(res.id, res.title, res.description, res.thumbnail?.file?.id)
                is TdApi.InlineQueryResultPhoto -> listOf(res.id, res.title, res.description, res.photo.sizes.maxByOrNull { it.width }?.photo?.id)
                is TdApi.InlineQueryResultVideo -> listOf(res.id, res.title, res.description, res.video.thumbnail?.file?.id)
                is TdApi.InlineQueryResultDocument -> listOf(res.id, res.document.fileName, res.description, res.document.thumbnail?.file?.id)
                else -> return@mapNotNull null
            }
            val t = (title as String).cleanLabel()
            if (t.isBlank() || t.startsWith("Найдено")) return@mapNotNull null
            val d = desc as String
            AnimeResult(
                queryId = r.inlineQueryId,
                resultId = id as String,
                title = t,
                description = d,
                thumbFileId = thumb as Int?,
                rating = Regex("""(\d+[.,]\d+)""").find(d)?.value,
                year = Regex("""\b(19|20)\d{2}\b""").find(d)?.value,
                episodes = Regex("""Серий:\s*(\d+)""").find(d)?.groupValues?.get(1)?.toIntOrNull(),
            )
        }
    }

    /** Opens an anime: the bot answers with its card (poster, info, "Смотреть" button). */
    suspend fun open(result: AnimeResult): BotMessage {
        ensure()
        val isCard = { m: BotMessage -> m.video != null || m.find("Смотреть") != null }
        return turn.withLock {
            val current = AtomicReference(result)
            val sendError = AtomicReference<String?>(null)
            val send: suspend () -> Unit = {
                val r = current.get()
                try {
                    Td.send(TdApi.SendInlineQueryResultMessage(chatId, null, null, null, r.queryId, r.resultId, false))
                } catch (e: TdException) {
                    // Search results go stale after a while: search again and send the fresh one.
                    val fresh = try {
                        search(r.title).let { list -> list.firstOrNull { it.title == r.title } ?: list.firstOrNull() }
                    } catch (_: Exception) {
                        null
                    }
                    if (fresh == null) {
                        sendError.set(e.message)
                    } else {
                        current.set(fresh)
                        try {
                            Td.send(TdApi.SendInlineQueryResultMessage(chatId, null, null, null, fresh.queryId, fresh.resultId, false))
                        } catch (e2: TdException) {
                            sendError.set(e2.message)
                        }
                    }
                }
            }
            val since = lastMessageId()
            awaitBot(isCard, since, action = send)
                ?: recent(since).firstOrNull(isCard)
                ?: awaitBot(isCard, since, action = send) // nothing came: send it once more
                ?: recent(since).firstOrNull(isCard)
                ?: error(sendError.get()?.let { "Не получилось отправить боту: $it" } ?: noAnswer())
        }
    }

    /** Searches by title and opens the best match (for "continue" when the old message is gone). */
    suspend fun openByTitle(title: String, query: String): BotMessage {
        val found = search(query)
        val match = found.firstOrNull { it.title == title } ?: found.firstOrNull() ?: error("Бот не нашёл «$title»")
        return open(match)
    }

    /**
     * Presses "Смотреть" on the card. The bot answers with the episode video, or first asks
     * which dubbing to use (then the answer has [BotMessage.voiceOptions]).
     */
    suspend fun watch(card: BotMessage): BotMessage {
        val button = card.find("Смотреть") ?: error("Нет кнопки «Смотреть»")
        return press(card.id, button) { it.video != null || it.voiceOptions.isNotEmpty() }
    }

    /** Picks a dubbing from the bot's list and waits for the video. */
    suspend fun chooseVoice(list: BotMessage, option: VoiceOption): EpisodeState =
        EpisodeState(press(list.id, option.button) { it.video != null })

    /** Presses [button] on the player message and waits for a different video. */
    suspend fun switchTo(st: EpisodeState, button: BotButton): EpisodeState {
        val old = st.video?.video?.id
        return EpisodeState(press(st.msg.id, button) { it.video != null && it.video.video.id != old })
    }

    /**
     * From the player message [start], gets to episode [n]: presses its button, or flips the
     * bot's pages until it shows up. Returns the state with that episode's video.
     */
    suspend fun goTo(start: EpisodeState, n: Int, status: (String) -> Unit = {}): EpisodeState {
        var st = start
        repeat(40) {
            if (st.episode == n && st.video != null) return st
            st.episodes.firstOrNull { it.first == n }?.let { (_, b) ->
                status("Серия $n…")
                return switchTo(st, b)
            }
            val cur = st.episode
            if (cur != null && n == cur + 1) st.nextEpisode?.let {
                status("Серия $n…")
                return switchTo(st, it)
            }
            val nums = st.episodes.map { it.first }
            val page = when {
                nums.isEmpty() -> null
                n > nums.max() -> st.nextPage
                n < nums.min() -> st.prevPage
                else -> null
            } ?: error("Не нашёл у бота серию $n")
            status("Ищу серию $n…")
            val from = st
            st = EpisodeState(
                press(from.msg.id, page) { m ->
                    val eps = EpisodeState(m).episodes.map { it.first }
                    eps.isNotEmpty() && (m.id != from.msg.id || eps != nums)
                }
            )
        }
        error("Не нашёл у бота серию $n")
    }

    /**
     * The player message from last time, if the bot still has it: then "continue" needs no
     * search, no card and no "Смотреть", often not even a single press.
     */
    suspend fun reuse(messageId: Long, total: Int?): EpisodeState? {
        if (messageId == 0L) return null
        ensure()
        val m = try { message(messageId) } catch (e: Exception) { return null }
        val st = EpisodeState(m)
        if (st.video == null || st.episode == null) return null
        if (total != null && st.total != null && st.total != total) return null // the message shows another anime now
        return st
    }

    /**
     * Presses a button and waits for the bot's answer: the same message edited, or a new one.
     * [accept] decides which answer counts (e.g. "has a video"). If nothing comes, looks
     * at the chat again (an update can get lost) and presses once more.
     */
    suspend fun press(messageId: Long, button: BotButton, accept: (BotMessage) -> Boolean = { true }): BotMessage {
        val data = button.data ?: error("Эту кнопку нельзя нажать отсюда")
        ensure()
        return turn.withLock {
            val hint = AtomicReference<String?>(null)
            val alert = CompletableDeferred<Unit>()
            val tap: suspend () -> Unit = {
                // The answer is a popup at most. Many bots answer it late or never, so nobody
                // waits for it: the message the bot sends or edits is what counts.
                try {
                    val a = Td.send(TdApi.GetCallbackQueryAnswer(chatId, messageId, TdApi.CallbackQueryPayloadData(data)))
                    if (a.text.isNotBlank()) {
                        hint.set(a.text)
                        if (a.showAlert) alert.complete(Unit) // "episode isn't out yet" and the like
                    }
                } catch (_: Exception) {
                }
            }
            val since = maxOf(messageId, lastMessageId())
            awaitBot(accept, since, messageId, alert, tap)
                ?: recheck(messageId, since, accept)
                ?: (if (alert.isCompleted) null else awaitBot(accept, since, messageId, alert, tap))
                ?: recheck(messageId, since, accept)
                ?: error(hint.get()?.let { "Бот ответил: $it" } ?: noAnswer())
        }
    }

    suspend fun message(id: Long): BotMessage = parse(Td.send(TdApi.GetMessage(chatId, id)))

    private fun noAnswer() = "Бот не ответил. Проверь, что он работает в Telegram."

    /** The pressed message as it is now, or a bot message that came after [since]. */
    private suspend fun recheck(pressed: Long, since: Long, accept: (BotMessage) -> Boolean): BotMessage? {
        val m = try { message(pressed) } catch (e: Exception) { null }
        if (m != null && accept(m)) return m.also { lastRaw = it }
        return recent(since).firstOrNull(accept)
    }

    /** Bot messages newer than [since], newest first. */
    private suspend fun recent(since: Long): List<BotMessage> = try {
        Td.send(TdApi.GetChatHistory(chatId, 0, 0, 10, false)).messages
            .filter { it.id > since && !it.isOutgoing }
            .map { parse(it) }
            .onEach { lastRaw = it }
    } catch (e: Exception) {
        emptyList()
    }

    private suspend fun lastMessageId(): Long = try {
        Td.send(TdApi.GetChat(chatId)).lastMessage?.id ?: 0L
    } catch (e: Exception) {
        0L
    }

    /**
     * Runs [action] and returns the first bot message that [accept]s: a new one, or an edit of
     * [pressed] or of anything newer than [since]. Null after [TRY_MS] without such a message,
     * or shortly after [stop] completes.
     */
    private suspend fun awaitBot(
        accept: (BotMessage) -> Boolean,
        since: Long,
        pressed: Long? = null,
        stop: CompletableDeferred<Unit>? = null,
        action: suspend () -> Unit,
    ): BotMessage? = coroutineScope {
        val found = CompletableDeferred<BotMessage>()
        // Subscribe before acting, so nothing slips through; off the main thread, so a busy
        // screen can't slow the reading down.
        val listener = launch(Dispatchers.Default, start = CoroutineStart.UNDISPATCHED) {
            Td.watchedEvents.collect { ev ->
                val id = when (ev) {
                    is TdApi.UpdateNewMessage -> if (ev.message.chatId == chatId && !ev.message.isOutgoing) ev.message.id else null
                    is TdApi.UpdateMessageContent -> if (ev.chatId == chatId) ev.messageId else null
                    is TdApi.UpdateMessageEdited -> if (ev.chatId == chatId) ev.messageId else null
                    else -> null
                } ?: return@collect
                if (id != pressed && id <= since) return@collect
                // New messages come complete; for edits TDLib already has the new state.
                val msg = if (ev is TdApi.UpdateNewMessage) parse(ev.message)
                else try { message(id) } catch (e: Exception) { null }
                if (msg != null) {
                    lastRaw = msg
                    if (accept(msg)) found.complete(msg)
                }
            }
        }
        try {
            background.launch { action() }
            withTimeoutOrNull(TRY_MS) {
                if (stop == null) found.await()
                else select<BotMessage?> {
                    found.onAwait { it }
                    stop.onAwait { withTimeoutOrNull(2_500) { found.await() } }
                }
            }
        } finally {
            listener.cancel()
        }
    }

    private fun parse(m: TdApi.Message): BotMessage {
        val (text, photo, video) = when (val c = m.content) {
            is TdApi.MessageText -> Triple(c.text.text, null, null)
            is TdApi.MessagePhoto -> Triple(c.caption.text, c.photo.sizes.maxByOrNull { it.width }?.photo?.id, null)
            is TdApi.MessageVideo -> Triple(c.caption.text, null, c.video)
            is TdApi.MessageAnimation -> Triple(c.caption.text, null, null)
            // Some episodes come as a plain .mp4 file instead of a video
            is TdApi.MessageDocument -> Triple(c.caption.text, null, c.document.asVideo())
            else -> Triple("", null, null)
        }
        val rows = (m.replyMarkup as? TdApi.ReplyMarkupInlineKeyboard)?.rows.orEmpty().map { row ->
            row.map { b -> BotButton(b.text, (b.type as? TdApi.InlineKeyboardButtonTypeCallback)?.data) }
        }
        return BotMessage(m.id, text, photo, video, rows)
    }

    private fun TdApi.Document.asVideo(): TdApi.Video? {
        val isVideo = mimeType.startsWith("video/") ||
            fileName.substringAfterLast('.', "").lowercase() in setOf("mp4", "mkv", "webm", "mov", "m4v")
        if (!isVideo) return null
        return TdApi.Video(0, 0, 0, fileName, mimeType, false, true, minithumbnail, thumbnail, document)
    }
}
