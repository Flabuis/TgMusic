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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import com.flabuis.tgmusic.player.PlayerConnection
import com.flabuis.tgmusic.ui.AppIcons
import kotlinx.coroutines.delay
import java.io.File
import kotlin.math.roundToInt

// ---------- List of downloaded episodes ----------

@Composable
fun AnimeDownloadsScreen(onBack: () -> Unit, onPlay: (AnimeDownload, startMs: Long) -> Unit) {
    val items by AnimeDownloads.items.collectAsState()
    val history by AnimeHistory.entries.collectAsState()
    var confirm by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { AnimeDownloads.ensureService() }
    val groups = items.groupBy { it.title }.entries.sortedByDescending { e -> e.value.maxOf { it.added } }

    Column(Modifier.fillMaxSize()) {
        BackBar(onBack, "Скачанные серии")
        val used = items.filter { it.state == DlState.DONE }.sumOf { it.size }
        Text(
            "Занято ${formatBytes(used)} · свободно ${formatBytes(AnimeDownloads.freeSpace())}",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp),
        )
        if (items.isEmpty()) {
            Text(
                "Тут будут серии для просмотра без интернета. Скачать можно в плеере кнопкой «Скачать».",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(32.dp),
            )
            return@Column
        }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(vertical = 8.dp)) {
            groups.forEach { (title, list) ->
                item(key = "t:$title") {
                    val done = list.filter { it.state == DlState.DONE }
                    Row(
                        Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.width(48.dp).aspectRatio(0.7f).clip(RoundedCornerShape(12.dp))) {
                            PosterImage(list.firstNotNullOfOrNull { it.poster }, null, title, Modifier.fillMaxSize())
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(title, style = MaterialTheme.typography.titleMediumEmphasized, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(
                                "${done.size} сер. · ${formatBytes(done.sumOf { it.size })}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        IconButton(onClick = { confirm = title }) { Icon(AppIcons.Delete, "Удалить всё") }
                    }
                }
                items(list.sortedBy { it.episode }, key = { it.id }) { d ->
                    DownloadRow(
                        d,
                        onPlay = {
                            val h = history.firstOrNull { it.title == d.title }
                            onPlay(d, if (h != null && h.episode == d.episode) h.positionMs else 0L)
                        },
                        onRetry = { AnimeDownloads.retry(d.id) },
                        onRemove = { AnimeDownloads.remove(d.id) },
                    )
                }
            }
        }
    }

    confirm?.let { title ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text("Удалить все серии?") },
            text = { Text("Скачанные серии «$title» удалятся с телефона. Смотреть онлайн можно будет как раньше.") },
            confirmButton = { TextButton(onClick = { AnimeDownloads.removeTitle(title); confirm = null }) { Text("Удалить") } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Отмена") } },
        )
    }
}

@Composable
private fun DownloadRow(d: AnimeDownload, onPlay: () -> Unit, onRetry: () -> Unit, onRemove: () -> Unit) {
    val done = d.state == DlState.DONE
    Row(
        Modifier.fillMaxWidth().clickable(enabled = done, onClick = onPlay)
            .padding(start = 28.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(44.dp)
                .clip(if (done) MaterialShapes.Cookie9Sided.toShape() else RoundedCornerShape(14.dp))
                .background(if (done) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                d.episode.toString(),
                style = MaterialTheme.typography.titleMediumEmphasized,
                color = if (done) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
            )
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text("Серия ${d.episode}", style = MaterialTheme.typography.bodyLargeEmphasized)
            when (d.state) {
                DlState.DONE -> Text(
                    listOfNotNull(
                        d.voice,
                        d.quality,
                        formatBytes(d.size),
                        if (d.durationSec > 0) "${d.durationSec / 60} мин" else null,
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                DlState.LOADING -> {
                    LinearWavyProgressIndicator(progress = { d.progress }, modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp))
                    Text(
                        "${(d.progress * 100).roundToInt()}% · ${formatBytes(d.done)} из ${formatBytes(d.size)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                DlState.QUEUED -> Text(
                    "В очереди",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                DlState.FAILED -> Text(
                    d.error ?: "Не скачалась",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
        when (d.state) {
            DlState.DONE -> IconButton(onClick = onPlay) { Icon(AppIcons.Play, "Смотреть") }
            DlState.FAILED -> TextButton(onClick = onRetry) { Text("Ещё раз") }
            else -> {}
        }
        IconButton(onClick = onRemove) {
            Icon(if (done) AppIcons.Delete else AppIcons.Close, if (done) "Удалить" else "Отменить")
        }
    }
}

// ---------- Offline player ----------

@AndroidOptIn(UnstableApi::class)
@Composable
fun AnimeOfflineScreen(
    title: String,
    episode: Int,
    startMs: Long,
    onBack: () -> Unit,
    /** No more downloaded episodes: carry on with the bot from [WatchEntry.episode]. */
    onOnline: (WatchEntry) -> Unit,
) {
    val all by AnimeDownloads.items.collectAsState()
    val eps = remember(all) {
        all.filter { it.title == title && it.state == DlState.DONE && it.path != null }
            .groupBy { it.episode }.map { (_, l) -> l.maxBy { it.added } }
            .sortedBy { it.episode }
    }
    var current by rememberSaveable { mutableIntStateOf(episode) }
    var seekTo by remember { mutableLongStateOf(startMs) }
    var fullscreen by remember { mutableStateOf(false) }
    var askDelete by remember { mutableStateOf(false) }
    val player = rememberVideoPlayer()
    val position by rememberPlayerPosition(player)
    val item = eps.firstOrNull { it.episode == current }
    val latestEps by rememberUpdatedState(eps)
    val latestItem by rememberUpdatedState(item)

    fun save() {
        val d = latestItem ?: return
        val dur = player.duration.takeIf { it > 0 } ?: 0L
        val pos = player.currentPosition
        AnimeHistory.save(
            WatchEntry(
                title = title, query = title, thumbFileId = null,
                episode = d.episode, total = d.total, positionMs = pos, durationMs = dur,
                updated = System.currentTimeMillis(),
                watched = if (dur > 0 && pos > dur * 0.85) setOf(d.episode) else emptySet(),
                voice = d.voice, poster = d.poster,
            )
        )
    }

    fun open(n: Int) {
        save()
        seekTo = -1
        current = n
    }

    LaunchedEffect(item?.id) {
        val d = item ?: return@LaunchedEffect
        player.setMediaItem(MediaItem.fromUri(Uri.fromFile(File(d.path!!))))
        player.prepare()
        if (seekTo > 0) player.seekTo(seekTo)
        seekTo = -1
        player.play()
    }

    DisposableEffect(Unit) {
        PlayerConnection.pause()
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState != Player.STATE_ENDED) return
                save()
                latestEps.firstOrNull { it.episode > current }?.let { current = it.episode }
            }
        }
        player.addListener(listener)
        onDispose {
            save()
            player.removeListener(listener)
        }
    }

    LaunchedEffect(Unit) {
        while (true) {
            delay(5_000)
            if (player.isPlaying) save()
        }
    }

    FullscreenEffect(fullscreen)
    BackHandler(enabled = fullscreen) { fullscreen = false }

    Column(Modifier.fillMaxSize().background(if (fullscreen) Color.Black else Color.Transparent)) {
        if (!fullscreen) BackBar(onBack, title)
        VideoBox(
            player = player,
            fullscreen = fullscreen,
            onFullscreen = { fullscreen = it },
            opening = item?.opening,
            positionMs = position,
            busy = null,
            modifier = if (fullscreen) Modifier.fillMaxSize() else Modifier.fillMaxWidth().aspectRatio(16f / 9f),
        )
        if (fullscreen) return@Column
        if (item == null) {
            Text(
                "Этой серии больше нет на телефоне",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(32.dp),
            )
            return@Column
        }

        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
            Text(
                "Серия ${item.episode}" + (item.total?.let { " из $it" } ?: ""),
                style = MaterialTheme.typography.titleLargeEmphasized,
            )
            Text(
                listOfNotNull(item.voice, item.quality, "с телефона").joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val next = eps.firstOrNull { it.episode > item.episode }
                if (next != null) {
                    Button(onClick = { open(next.episode) }, shapes = ButtonDefaults.shapes()) {
                        Icon(AppIcons.Next, null)
                        Spacer(Modifier.width(6.dp))
                        Text("Серия ${next.episode}")
                    }
                } else if (item.total == null || item.episode < item.total) {
                    FilledTonalButton(
                        onClick = {
                            save()
                            val h = AnimeHistory.get(title)
                            onOnline(
                                WatchEntry(
                                    title = title, query = title, thumbFileId = null,
                                    episode = item.episode + 1, total = item.total, positionMs = 0, durationMs = 0,
                                    updated = System.currentTimeMillis(), watched = emptySet(),
                                    botMessageId = h?.botMessageId ?: 0L,
                                    voice = item.voice ?: h?.voice,
                                    poster = item.poster ?: h?.poster,
                                )
                            )
                        },
                        shapes = ButtonDefaults.shapes(),
                    ) {
                        Icon(AppIcons.Next, null)
                        Spacer(Modifier.width(6.dp))
                        Text("Серия ${item.episode + 1} онлайн")
                    }
                }
                TextButton(onClick = { askDelete = true }) {
                    Icon(AppIcons.Delete, null)
                    Spacer(Modifier.width(6.dp))
                    Text("Удалить серию")
                }
            }

            if (eps.size > 1) {
                Spacer(Modifier.height(16.dp))
                Text("Скачанные серии", style = MaterialTheme.typography.titleSmallEmphasized)
                Spacer(Modifier.height(6.dp))
                eps.chunked(5).forEach { row ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { d ->
                            val isCurrent = d.episode == item.episode
                            Box(
                                Modifier.weight(1f).height(48.dp)
                                    .clip(if (isCurrent) MaterialShapes.Cookie9Sided.toShape() else RoundedCornerShape(14.dp))
                                    .background(if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh)
                                    .clickable(enabled = !isCurrent) { open(d.episode) },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    d.episode.toString(),
                                    color = if (isCurrent) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                    style = MaterialTheme.typography.titleMediumEmphasized,
                                )
                            }
                        }
                        repeat(5 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (askDelete && item != null) {
        AlertDialog(
            onDismissRequest = { askDelete = false },
            title = { Text("Удалить серию ${item.episode}?") },
            text = { Text("Файл удалится с телефона, ${formatBytes(item.size)} освободится.") },
            confirmButton = {
                TextButton(onClick = {
                    askDelete = false
                    save()
                    player.stop()
                    val next = eps.firstOrNull { it.episode > item.episode } ?: eps.lastOrNull { it.episode < item.episode }
                    AnimeDownloads.remove(item.id)
                    if (next != null) open(next.episode) else onBack()
                }) { Text("Удалить") }
            },
            dismissButton = { TextButton(onClick = { askDelete = false }) { Text("Отмена") } },
        )
    }
}
