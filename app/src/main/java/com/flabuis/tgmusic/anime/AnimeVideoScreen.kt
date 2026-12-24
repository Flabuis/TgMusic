@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)

package com.flabuis.tgmusic.anime

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn as AndroidOptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import com.flabuis.tgmusic.player.PlayerConnection
import com.flabuis.tgmusic.td.Td
import com.flabuis.tgmusic.td.TgDataSource
import com.flabuis.tgmusic.ui.AppIcons
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.roundToInt

@AndroidOptIn(UnstableApi::class)
@Composable
fun AnimeVideoScreen(
    title: String,
    thumbFileId: Int?,
    /** The bot's card from the anime page; null when continuing straight from history. */
    card: BotMessage?,
    resume: WatchEntry?,
    onBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf<EpisodeState?>(null) }
    var busy by remember { mutableStateOf<String?>("Открываю серию…") }
    var error by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var showRaw by remember { mutableStateOf(false) }
    var fullscreen by remember { mutableStateOf(false) }
    var voices by remember { mutableStateOf<BotMessage?>(null) }
    var pendingSeek by remember { mutableLongStateOf(-1L) }
    var collecting by remember { mutableStateOf<String?>(null) }
    var stopCollecting by remember { mutableStateOf(false) }
    var askDownload by remember { mutableStateOf(false) }
    var hideSpeedHint by remember { mutableStateOf(false) }
    var playingLocal by remember { mutableStateOf(false) }
    var poster by remember { mutableStateOf(resume?.poster ?: AnimePosters.pathOf(title)) }
    var voiceWanted by remember { mutableStateOf(resume?.voice ?: AnimeHistory.get(title)?.voice) }
    val history by AnimeHistory.entries.collectAsState()
    val downloads by AnimeDownloads.items.collectAsState()
    val speedLimitedAt by Td.downloadSpeedLimitedAt.collectAsState()
    val watched = history.firstOrNull { it.title == title }?.watched.orEmpty()
    val player = rememberVideoPlayer()
    val position by rememberPlayerPosition(player)
    /** What this screen streamed from Telegram: file id -> remote id. */
    val streamed = remember { HashMap<Int, String>() }
    /** The file in the player now: a bot answer without the video (a page flip) mustn't restart it. */
    var playingId by remember { mutableStateOf<Int?>(null) }

    LaunchedEffect(Unit) {
        AnimeDownloads.ensureService()
        if (poster == null) poster = AnimePosters.save(title, thumbFileId)
    }

    fun saveProgress() {
        val st = state ?: return
        val ep = st.episode ?: return
        val dur = player.duration.takeIf { it > 0 } ?: 0L
        val pos = player.currentPosition
        AnimeHistory.save(
            WatchEntry(
                title = title, query = title, thumbFileId = thumbFileId,
                episode = ep, total = st.total, positionMs = pos, durationMs = dur,
                updated = System.currentTimeMillis(),
                watched = if (dur > 0 && pos > dur * 0.85) setOf(ep) else emptySet(),
                botMessageId = st.msg.id,
                voice = st.voice ?: voiceWanted,
                poster = poster,
            )
        )
    }

    /** Shows the bot's new state; the player follows its video. */
    fun show(next: EpisodeState, keepPosition: Boolean = false) {
        saveProgress()
        if (keepPosition) pendingSeek = player.currentPosition
        state = next
    }

    /** One step with the bot (next episode, quality...); a failure keeps the current video going. */
    fun step(label: String, keepPosition: Boolean = false, block: suspend (EpisodeState) -> EpisodeState) {
        val st = state ?: return
        if (busy != null || collecting != null) return
        scope.launch {
            busy = label
            try {
                show(block(st), keepPosition)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                notice = e.message ?: "Не получилось"
            }
            busy = null
        }
    }

    fun flip(page: BotButton) {
        val st = state ?: return
        if (busy != null || collecting != null) return
        scope.launch {
            busy = "Листаю…"
            try {
                val nums = st.episodes.map { it.first }
                state = EpisodeState(
                    AnimeBot.press(st.msg.id, page) { m ->
                        val eps = EpisodeState(m).episodes.map { it.first }
                        eps.isNotEmpty() && eps != nums
                    }
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                notice = e.message
            }
            busy = null
        }
    }

    DisposableEffect(Unit) {
        PlayerConnection.pause() // music off while watching
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState != Player.STATE_ENDED || collecting != null) return
                val st = state ?: return
                val next = st.nextEpisode ?: st.episode?.let { n -> st.episodes.firstOrNull { it.first == n + 1 }?.second }
                if (next != null) step("Следующая серия…") { AnimeBot.switchTo(it, next) }
            }
        }
        player.addListener(listener)
        onDispose {
            saveProgress()
            player.removeListener(listener)
            streamed.forEach { (id, remote) -> AnimeDownloads.streamStopped(id, remote) }
            streamed.clear()
        }
    }

    // Opening: last time's player message if the bot still has it, else the usual way.
    LaunchedEffect(Unit) {
        try {
            val target = resume?.episode
            val fast: EpisodeState? = if (resume != null && resume.botMessageId != 0L) {
                busy = "Открываю серию ${resume.episode}…"
                val old = AnimeBot.reuse(resume.botMessageId, resume.total)
                if (old != null && target != null && old.episode != target) {
                    // Old buttons may have expired: don't wait long, there's the usual way.
                    withTimeoutOrNull(15_000) {
                        try { AnimeBot.goTo(old, target) { busy = it } } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
                    }
                } else old
            } else null
            val st: EpisodeState = fast ?: run {
                busy = "Открываю «$title»…"
                val c = card ?: AnimeBot.openByTitle(title, resume?.query ?: title)
                busy = "Открываю серию…"
                val first = AnimeBot.watch(c)
                var got = if (first.video != null) EpisodeState(first) else {
                    // The bot asks for a dubbing: take last time's, else let the user pick.
                    val auto = VoiceOption.match(first.voiceOptions, voiceWanted)
                    if (auto == null) {
                        voices = first
                        busy = null
                        return@LaunchedEffect
                    }
                    busy = "Включаю ${auto.name}…"
                    AnimeBot.chooseVoice(first, auto)
                }
                if (target != null && got.episode != target) {
                    got = try {
                        AnimeBot.goTo(got, target) { busy = it }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        notice = "Не нашёл серию $target, открыл ${got.episode ?: "первую"}"
                        got
                    }
                }
                got
            }
            if (resume != null && st.episode == resume.episode) pendingSeek = resume.positionMs
            state = st
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message ?: "Не получилось открыть"
        }
        busy = null
    }

    // The video may arrive a moment before its buttons: re-read the message shortly after.
    LaunchedEffect(state?.msg?.id, state?.video?.video?.id) {
        val st = state ?: return@LaunchedEffect
        delay(700)
        val fresh = try { AnimeBot.message(st.msg.id) } catch (e: Exception) { null } ?: return@LaunchedEffect
        if (fresh.video?.video?.id == st.video?.video?.id && state === st) state = EpisodeState(fresh)
    }

    // New video from the bot -> play it: from the phone if it's downloaded, else stream it.
    val video = state?.video
    LaunchedEffect(video?.video?.id) {
        val v = video ?: return@LaunchedEffect
        if (v.video.id == playingId) return@LaunchedEffect
        playingId = v.video.id
        val local = AnimeDownloads.localFile(v)
        playingLocal = local != null
        if (local == null) {
            AnimeDownloads.streamStarted(v.video)
            streamed[v.video.id] = v.video.remote.id
        }
        // The episode before frees its space (unless it's queued for download).
        streamed.keys.filter { it != v.video.id }.forEach { id -> AnimeDownloads.streamStopped(id, streamed.remove(id) ?: "") }
        player.setMediaItem(MediaItem.fromUri(if (local != null) Uri.fromFile(local) else TgDataSource.uriFor(v.video.id, stream = true)))
        player.prepare()
        if (pendingSeek > 0) player.seekTo(pendingSeek)
        pendingSeek = -1
        player.play()
    }

    LaunchedEffect(Unit) {
        while (true) {
            delay(5_000)
            if (player.isPlaying) saveProgress()
        }
    }

    FullscreenEffect(fullscreen)
    BackHandler(enabled = fullscreen) { fullscreen = false }

    /** Queues this episode and, with [more], the next ones (the bot has to show each of them). */
    fun download(more: Int) {
        val st = state ?: return
        AnimeDownloads.enqueue(title, st, thumbFileId)?.let { notice = it; return }
        val startEp = st.episode ?: return
        val last = minOf(startEp + more, st.total ?: (startEp + more))
        if (last <= startEp) return
        stopCollecting = false
        scope.launch {
            var walk = st
            try {
                for (n in startEp + 1..last) {
                    if (stopCollecting) break
                    collecting = "Собираю серии для скачивания: ${n - startEp} из ${last - startEp}"
                    walk = AnimeBot.goTo(walk, n)
                    AnimeDownloads.enqueue(title, walk, thumbFileId)?.let { notice = it; stopCollecting = true }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                notice = "Собрал не все серии: ${e.message}"
            }
            if (walk !== st) {
                // Back to the episode that's playing, so the bot's buttons fit the screen again.
                collecting = "Возвращаюсь к серии $startEp…"
                try {
                    val back = AnimeBot.goTo(walk, startEp)
                    if (back.video?.video?.id != state?.video?.video?.id) pendingSeek = player.currentPosition
                    state = back
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
            }
            collecting = null
        }
    }

    val st = state
    val idle = busy == null && collecting == null
    Column(Modifier.fillMaxSize().background(if (fullscreen) Color.Black else Color.Transparent)) {
        if (!fullscreen) BackBar(onBack, title)

        VideoBox(
            player = player,
            fullscreen = fullscreen,
            onFullscreen = { fullscreen = it },
            opening = st?.opening,
            positionMs = position,
            busy = busy,
            modifier = if (fullscreen) Modifier.fillMaxSize() else Modifier.fillMaxWidth().aspectRatio(16f / 9f),
        )
        if (fullscreen) return@Column

        if (error != null) {
            BotProblem(error!!)
            return@Column
        }
        if (st == null) return@Column

        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
            notice?.let { NoticeCard(it, onRaw = { showRaw = true }, onClose = { notice = null }) }
            val limited = speedLimitedAt > 0 && System.currentTimeMillis() - speedLimitedAt < 15 * 60_000
            if (limited && !playingLocal && !hideSpeedHint) {
                NoticeCard(
                    "Telegram режет скорость скачивания без Premium. Если видео тормозит, выбери качество пониже или скачай серии заранее.",
                    onClose = { hideSpeedHint = true },
                )
            }

            Text(
                "Серия ${st.episode ?: "?"}" + (st.total?.let { " из $it" } ?: ""),
                style = MaterialTheme.typography.titleLargeEmphasized,
            )
            Text(
                listOfNotNull(st.voice, st.quality, if (playingLocal) "с телефона" else null).joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))

            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                st.nextEpisode?.let { next ->
                    Button(
                        onClick = { step("Следующая серия…") { AnimeBot.switchTo(it, next) } },
                        enabled = idle,
                        shapes = ButtonDefaults.shapes(),
                    ) {
                        Icon(AppIcons.Next, null)
                        Spacer(Modifier.width(6.dp))
                        Text("Следующая")
                    }
                }
                st.changeVoice?.let { b ->
                    FilledTonalButton(
                        onClick = {
                            scope.launch {
                                busy = "Загружаю озвучки…"
                                val old = st.video?.video?.id
                                voices = try {
                                    AnimeBot.press(st.msg.id, b) { it.voiceOptions.isNotEmpty() || it.video?.video?.id != old }
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    notice = e.message
                                    null
                                }
                                busy = null
                            }
                        },
                        enabled = idle,
                        shapes = ButtonDefaults.shapes(),
                    ) { Text("Озвучка") }
                }
                val dl = st.video?.video?.remote?.uniqueId?.let { u -> downloads.firstOrNull { it.id == u } }
                FilledTonalButton(
                    onClick = {
                        when {
                            dl == null -> askDownload = true
                            dl.state == DlState.FAILED -> AnimeDownloads.retry(dl.id)
                            else -> {}
                        }
                    },
                    enabled = idle && st.video != null,
                    shapes = ButtonDefaults.shapes(),
                ) {
                    Icon(if (dl?.state == DlState.DONE) AppIcons.Check else AppIcons.Download, null)
                    Spacer(Modifier.width(6.dp))
                    Text(
                        when (dl?.state) {
                            null -> "Скачать"
                            DlState.QUEUED -> "В очереди"
                            DlState.LOADING -> "Скачиваю ${((dl?.progress ?: 0f) * 100).roundToInt()}%"
                            DlState.DONE -> "Скачано"
                            DlState.FAILED -> "Повторить скачивание"
                        }
                    )
                }
            }

            collecting?.let { text ->
                Spacer(Modifier.height(12.dp))
                Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        LoadingIndicator(Modifier.size(32.dp))
                        Spacer(Modifier.width(12.dp))
                        Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        TextButton(onClick = { stopCollecting = true }, enabled = !stopCollecting) { Text("Стоп") }
                    }
                }
            }

            if (st.qualities.isNotEmpty()) {
                Spacer(Modifier.height(16.dp))
                Text("Качество", style = MaterialTheme.typography.titleSmallEmphasized)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    st.qualities.forEach { (q, b, selected) ->
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.clip(RoundedCornerShape(16.dp)).clickable(enabled = !selected && idle) {
                                step("Меняю качество на ${q}p…", keepPosition = true) { AnimeBot.switchTo(it, b) }
                            },
                        ) {
                            Text(
                                "${q}p",
                                color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            )
                        }
                    }
                }
            }

            if (st.episodes.isNotEmpty()) {
                val saved = downloads.filter { it.title == title && it.state == DlState.DONE }.map { it.episode }.toSet()
                val loading = downloads.filter { it.title == title && it.active }.map { it.episode }.toSet()
                Spacer(Modifier.height(16.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Серии", style = MaterialTheme.typography.titleSmallEmphasized, modifier = Modifier.weight(1f))
                    st.prevPage?.let { b -> TextButton(onClick = { flip(b) }, enabled = idle) { Text("‹ назад") } }
                    st.pageLabel?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    st.nextPage?.let { b -> TextButton(onClick = { flip(b) }, enabled = idle) { Text("дальше ›") } }
                }
                Spacer(Modifier.height(6.dp))
                st.episodes.chunked(5).forEach { row ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { (n, b) ->
                            val current = n == st.episode
                            val seen = n in watched
                            Box(
                                Modifier.weight(1f).height(48.dp)
                                    .clip(if (current) MaterialShapes.Cookie9Sided.toShape() else RoundedCornerShape(14.dp))
                                    .background(
                                        when {
                                            current -> MaterialTheme.colorScheme.primary
                                            seen -> MaterialTheme.colorScheme.secondaryContainer
                                            else -> MaterialTheme.colorScheme.surfaceContainerHigh
                                        }
                                    )
                                    .clickable(enabled = !current && idle) { step("Серия $n…") { AnimeBot.switchTo(it, b) } },
                                contentAlignment = Alignment.Center,
                            ) {
                                val fg = if (current) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                                Text(n.toString(), color = fg, style = MaterialTheme.typography.titleMediumEmphasized)
                                if (!current && (n in saved || n in loading)) {
                                    Icon(
                                        if (n in saved) AppIcons.Check else AppIcons.Download,
                                        "скачана",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).size(12.dp),
                                    )
                                }
                            }
                        }
                        repeat(5 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    // Voice picker: the bot's list of dubbing studios.
    voices?.let { list ->
        val options = list.voiceOptions
        val raw = if (options.isEmpty()) list.allButtons.filter { b ->
            b.data != null && !b.has("назад", "Вернуться", "К аниме", "Главн", "Поиск", "Донат", "Mod", "Настро", "➡", "⬅", "/")
        } else emptyList()
        fun pick(option: VoiceOption?, button: BotButton) {
            voices = null
            voiceWanted = option?.name ?: button.text
            val before = state
            scope.launch {
                busy = "Включаю озвучку…"
                try {
                    val old = before?.video?.video?.id
                    var next = EpisodeState(AnimeBot.press(list.id, button) { it.video != null && it.video.video.id != old })
                    // Mid-episode: stay on it. At the start: the episode to continue.
                    val target = before?.episode ?: resume?.episode
                    if (target != null && next.episode != target) {
                        val got = next
                        next = try {
                            AnimeBot.goTo(got, target) { busy = it }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            notice = "В этой озвучке не нашёл серию $target"
                            got
                        }
                    }
                    if (before != null && next.episode == before.episode) {
                        show(next, keepPosition = true)
                    } else {
                        if (before == null && resume != null && next.episode == resume.episode) pendingSeek = resume.positionMs
                        show(next)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (state == null) error = e.message else notice = e.message
                }
                busy = null
            }
        }
        AlertDialog(
            onDismissRequest = { if (state != null) voices = null },
            confirmButton = {
                TextButton(onClick = { voices = null; if (state == null) onBack() }) { Text("Отмена") }
            },
            title = { Text("Выбери озвучку") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    options.forEach { o ->
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).clickable { pick(o, o.button) },
                        ) {
                            Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                                Text(o.name, style = MaterialTheme.typography.titleMediumEmphasized)
                                Text(
                                    listOfNotNull(o.episodes?.let { "серии $it" }, o.views?.let { "👁 $it" }, o.qualities).joinToString(" · "),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    raw.forEach { b ->
                        Text(
                            b.text,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.fillMaxWidth().clip(CircleShape).clickable { pick(null, b) }
                                .padding(horizontal = 12.dp, vertical = 12.dp),
                        )
                    }
                }
            },
        )
    }

    if (askDownload && st != null) {
        val cur = st.episode ?: 1
        val maxMore = ((st.total ?: cur) - cur).coerceIn(0, 50)
        var more by remember { mutableIntStateOf(0) }
        val each = st.video?.video?.let { if (it.size > 0) it.size else it.expectedSize } ?: 0L
        AlertDialog(
            onDismissRequest = { askDownload = false },
            title = { Text("Скачать серии") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        if (more == 0) "Серия $cur" else "Серии $cur–${cur + more}",
                        style = MaterialTheme.typography.titleMediumEmphasized,
                    )
                    if (maxMore > 0) {
                        Slider(
                            value = more.toFloat(),
                            onValueChange = { more = it.roundToInt() },
                            valueRange = 0f..maxMore.toFloat(),
                            steps = (maxMore - 1).coerceAtLeast(0),
                        )
                        Text(
                            "Сдвинь, чтобы взять и следующие",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (each > 0) {
                        Text("Примерно ${formatBytes(each * (more + 1))}, свободно ${formatBytes(AnimeDownloads.freeSpace())}")
                    }
                    Text(
                        "Качаются по одной в фоне. Потом смотри в Аниме → Скачанные, интернет не нужен." +
                            if (more > 0) " Чтобы собрать серии, приложение пролистает их у бота, видео не прервётся." else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                Button(onClick = { askDownload = false; download(more) }, shapes = ButtonDefaults.shapes()) { Text("Скачать") }
            },
            dismissButton = { TextButton(onClick = { askDownload = false }) { Text("Отмена") } },
        )
    }

    if (showRaw) BotRawDialog(onDismiss = { showRaw = false })
}

/** A short message above the controls: what went wrong, with a peek at the bot's answer. */
@Composable
internal fun NoticeCard(text: String, onRaw: (() -> Unit)? = null, onClose: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.errorContainer,
        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
    ) {
        Row(Modifier.padding(start = 16.dp, top = 6.dp, bottom = 6.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
                Text(text, color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodyMedium)
                if (onRaw != null) {
                    Text(
                        "Что ответил бот",
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(top = 6.dp).clip(RoundedCornerShape(8.dp)).clickable(onClick = onRaw),
                    )
                }
            }
            IconButton(onClick = onClose) {
                Icon(AppIcons.Close, "Закрыть", tint = MaterialTheme.colorScheme.onErrorContainer)
            }
        }
    }
}
