package com.flabuis.tgmusic.data

import com.flabuis.tgmusic.td.Td
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import org.drinkless.tdlib.TdApi

/** One track from @DeezLoadApp inline search. */
data class DeezResult(
    val queryId: Long,
    val resultId: String,
    val title: String,
    val artist: String,
    val album: String,
    val thumbFileId: Int?,
)

/**
 * Adds music to a group through the @DeezLoadApp inline bot, the same way you do by hand:
 * "@DeezLoadApp name" in the group, then pick a track from the list.
 */
object DeezLoad {
    const val USERNAME = "DeezLoadApp"
    private var botUserId = 0L
    /** One track at a time: otherwise one add could catch another add's audio. */
    private val queue = Mutex()

    private suspend fun ensure() {
        if (botUserId != 0L) return
        val chat = Td.send(TdApi.SearchPublicChat(USERNAME))
        val type = chat.type as? TdApi.ChatTypePrivate ?: error("@$USERNAME не бот")
        botUserId = type.userId
    }

    /** Inline search in [chatId] (the group the track will go to). */
    suspend fun search(chatId: Long, query: String): List<DeezResult> {
        ensure()
        val r = Td.send(TdApi.GetInlineQueryResults(botUserId, chatId, null, query, ""))
        return r.results.mapNotNull { res ->
            when (res) {
                is TdApi.InlineQueryResultArticle -> {
                    val d = res.description
                    val artist = field(d, "Artist")
                    // "GET ALL" / "BACK" and other service items have no artist
                    if (artist == null || res.title.isBlank()) return@mapNotNull null
                    DeezResult(r.inlineQueryId, res.id, res.title.trim(), artist, field(d, "Album").orEmpty(), res.thumbnail?.file?.id)
                }
                is TdApi.InlineQueryResultAudio -> {
                    val a = res.audio
                    DeezResult(
                        r.inlineQueryId, res.id,
                        a.title.ifBlank { a.fileName },
                        a.performer.ifBlank { "Неизвестен" },
                        "",
                        a.albumCoverThumbnail?.file?.id,
                    )
                }
                is TdApi.InlineQueryResultDocument -> {
                    val doc = res.document
                    if (!doc.mimeType.startsWith("audio/")) return@mapNotNull null
                    DeezResult(
                        r.inlineQueryId, res.id,
                        res.title.ifBlank { doc.fileName },
                        field(res.description, "Artist") ?: res.description.ifBlank { "Неизвестен" },
                        field(res.description, "Album").orEmpty(),
                        doc.thumbnail?.file?.id,
                    )
                }
                else -> null
            }
        }
    }

    /** "Artist: X" -> X */
    private fun field(text: String, name: String): String? =
        Regex("""$name:\s*(.+)""", RegexOption.IGNORE_CASE).find(text)?.groupValues?.get(1)?.trim()?.ifBlank { null }

    private fun isAudio(c: TdApi.MessageContent?): Boolean = when (c) {
        is TdApi.MessageAudio -> true
        is TdApi.MessageDocument -> c.document.mimeType.startsWith("audio/")
        else -> false
    }

    /**
     * Sends the chosen track into the group and waits until it's really there.
     * The bot often sends "Please wait" first and swaps it for the audio a bit later.
     * Afterwards the group's track list is reloaded.
     */
    suspend fun addTo(chatId: Long, result: DeezResult) {
        ensure()
        queue.withLock { send(chatId, result) }
        Library.loadTracks(chatId, force = true)
    }

    private suspend fun send(chatId: Long, result: DeezResult) {
        coroutineScope {
            val lock = Any()
            var tempId = 0L
            val early = HashMap<Long, String?>() // send results that came before we knew our message id
            val sent = CompletableDeferred<String?>()
            val audio = CompletableDeferred<Unit>()

            // Listen before sending, so nothing slips through.
            val sendWatch = launch(start = CoroutineStart.UNDISPATCHED) {
                Td.sendResults.collect { (old, err) ->
                    synchronized(lock) {
                        if (tempId == 0L) early[old] = err
                        else if (old == tempId) sent.complete(err)
                    }
                }
            }
            val editWatch = launch(start = CoroutineStart.UNDISPATCHED) {
                Td.messageEvents.collect { ev ->
                    val got = when (ev) {
                        // "Please wait" edited into the track
                        is TdApi.UpdateMessageContent -> ev.chatId == chatId && isAudio(ev.newContent)
                        // or the bot posts the track as a new message
                        is TdApi.UpdateNewMessage -> ev.message.chatId == chatId &&
                            ev.message.viaBotUserId == botUserId && isAudio(ev.message.content)
                        else -> false
                    }
                    if (got) audio.complete(Unit)
                }
            }
            try {
                val msg = Td.send(
                    TdApi.SendInlineQueryResultMessage(chatId, null, null, null, result.queryId, result.resultId, false)
                )
                synchronized(lock) {
                    tempId = msg.id
                    when {
                        msg.sendingState == null -> sent.complete(null) // already on the server
                        early.containsKey(msg.id) -> sent.complete(early[msg.id])
                    }
                }
                // wrapped in a list: a plain null would mean both "sent fine" and "timed out"
                val outcome = withTimeoutOrNull(60_000) { listOf(sent.await()) }
                    ?: error("Telegram долго не отправляет. Проверь интернет.")
                outcome[0]?.let { error("Не отправилось: $it") }

                if (!isAudio(msg.content)) {
                    withTimeoutOrNull(90_000) { audio.await() }
                        ?: error("Бот не прислал трек. Сообщение «Please wait» осталось в группе, глянь в Telegram.")
                }
            } finally {
                sendWatch.cancel()
                editWatch.cancel()
            }
        }
    }
}
