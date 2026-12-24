@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package com.flabuis.tgmusic.anime

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.flabuis.tgmusic.ui.AppIcons
import com.flabuis.tgmusic.ui.LetterCover
import com.flabuis.tgmusic.ui.TdImage
import kotlinx.coroutines.launch

// ---------- Catalog / search ----------

@Composable
fun AnimeHomeScreen(
    onBack: () -> Unit,
    onOpen: (AnimeResult, WatchEntry?) -> Unit,
    /** Continue from history: straight to the player. */
    onContinue: (WatchEntry) -> Unit,
    /** Continue an episode that's downloaded: the offline player. */
    onOffline: (title: String, episode: Int, positionMs: Long) -> Unit,
    onDownloads: () -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var results by remember { mutableStateOf<List<AnimeResult>?>(null) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var forget by remember { mutableStateOf<WatchEntry?>(null) }
    val history by AnimeHistory.entries.collectAsState()
    val downloads by AnimeDownloads.items.collectAsState()
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) { AnimeDownloads.ensureService() }

    fun runSearch(q: String) {
        if (q.isBlank()) return
        loading = true
        error = null
        scope.launch {
            results = try { AnimeBot.search(q.trim()) } catch (e: Exception) { error = e.message; null }
            loading = false
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 4.dp, top = 8.dp, bottom = 8.dp)) {
            IconButton(onClick = onBack, shapes = IconButtonDefaults.shapes()) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Назад")
            }
            Text("Аниме", style = MaterialTheme.typography.headlineMediumEmphasized)
            Spacer(Modifier.width(8.dp))
            Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.tertiary) {
                Text(
                    "BETA",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onTertiary,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }
        }
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Найти аниме") },
            leadingIcon = { Icon(Icons.Default.Search, null) },
            singleLine = true,
            shape = RoundedCornerShape(28.dp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { runSearch(query) }),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        )

        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(vertical = 12.dp)) {
            if (results == null && downloads.isNotEmpty()) {
                item { DownloadsEntry(downloads, onDownloads) }
            }
            if (results == null && history.isNotEmpty()) {
                item {
                    Text(
                        "Продолжить просмотр",
                        style = MaterialTheme.typography.titleMediumEmphasized,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                    )
                }
                item {
                    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(history, key = { it.title }) { e ->
                            val saved = downloads.any { it.title == e.title && it.episode == e.episode && it.state == DlState.DONE }
                            ContinueCard(
                                e,
                                saved = saved,
                                onClick = {
                                    // A downloaded episode plays right away, even without internet.
                                    if (AnimeDownloads.episode(e.title, e.episode) != null) onOffline(e.title, e.episode, e.positionMs)
                                    else onContinue(e)
                                },
                                onLongClick = { forget = e },
                            )
                        }
                    }
                }
            }
            when {
                loading -> item {
                    Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) {
                        LoadingIndicator(Modifier.size(64.dp))
                    }
                }
                error != null -> item { Hint("Не получилось: $error") }
                results?.isEmpty() == true -> item { Hint("Ничего не нашлось") }
                results == null && history.isEmpty() && downloads.isEmpty() -> item {
                    Hint("Ищи по названию. Каталог работает через бота @${AnimeBot.USERNAME}, видео идёт через Telegram.")
                }
            }
            items(results.orEmpty(), key = { it.resultId }) { r ->
                ResultRow(r) { onOpen(r, AnimeHistory.get(r.title)) }
            }
        }
    }

    forget?.let { e ->
        AlertDialog(
            onDismissRequest = { forget = null },
            title = { Text("Убрать из истории?") },
            text = { Text("«${e.title}» пропадёт из «Продолжить просмотр». Скачанные серии останутся.") },
            confirmButton = {
                TextButton(onClick = { AnimeHistory.remove(e.title); forget = null }) { Text("Убрать") }
            },
            dismissButton = { TextButton(onClick = { forget = null }) { Text("Отмена") } },
        )
    }
}

/** "Downloaded episodes" card on the anime home screen, with live progress. */
@Composable
private fun DownloadsEntry(list: List<AnimeDownload>, onClick: () -> Unit) {
    val done = list.filter { it.state == DlState.DONE }
    val active = list.filter { it.active }
    val cur = active.firstOrNull { it.state == DlState.LOADING }
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(24.dp)).clickable(onClick = onClick),
    ) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(AppIcons.Download, null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        "Скачанные серии",
                        style = MaterialTheme.typography.titleMediumEmphasized,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                    Text(
                        buildString {
                            append(if (done.isEmpty()) "пока ни одной" else "${done.size} · ${formatBytes(done.sumOf { it.size })}")
                            if (active.isNotEmpty()) append(" · качается ${active.size}")
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
                Icon(AppIcons.Forward, null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
            }
            if (cur != null) {
                Spacer(Modifier.height(10.dp))
                LinearWavyProgressIndicator(progress = { cur.progress }, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun Hint(text: String) {
    Text(
        text,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(32.dp),
    )
}

@Composable
private fun ContinueCard(e: WatchEntry, saved: Boolean, onClick: () -> Unit, onLongClick: () -> Unit) {
    Column(Modifier.width(140.dp).clip(RoundedCornerShape(20.dp)).combinedClickable(onClick = onClick, onLongClick = onLongClick)) {
        Box(Modifier.fillMaxWidth().aspectRatio(0.7f).clip(RoundedCornerShape(20.dp))) {
            PosterImage(e.poster, e.thumbFileId, e.title, Modifier.fillMaxSize())
            if (saved) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).size(24.dp),
                ) {
                    Icon(AppIcons.Check, "Скачана", tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.padding(4.dp))
                }
            }
            val progress = if (e.durationMs > 0) (e.positionMs.toFloat() / e.durationMs).coerceIn(0f, 1f) else 0f
            LinearWavyProgressIndicator(
                progress = { progress },
                amplitude = { 0f },
                modifier = Modifier.fillMaxWidth().align(Alignment.BottomCenter).padding(8.dp),
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(e.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMediumEmphasized)
        Text(
            "Серия ${e.episode}" + (e.total?.let { " из $it" } ?: ""),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ResultRow(r: AnimeResult, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(72.dp).aspectRatio(0.7f).clip(RoundedCornerShape(14.dp))) {
            TdImage(r.thumbFileId, null, Modifier.fillMaxSize()) { LetterCover(r.title, Modifier.fillMaxSize()) }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(r.title, style = MaterialTheme.typography.titleMediumEmphasized, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                r.rating?.let { Chip("★ $it") }
                r.year?.let { Chip(it) }
                r.episodes?.let { Chip("$it сер.") }
            }
        }
    }
}

@Composable
private fun Chip(text: String) {
    Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

// ---------- Anime page ----------

@Composable
fun AnimePageScreen(
    result: AnimeResult,
    resume: WatchEntry?,
    onBack: () -> Unit,
    onWatch: (card: BotMessage, resume: WatchEntry?) -> Unit,
) {
    var card by remember { mutableStateOf<BotMessage?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(result.resultId) {
        try {
            card = AnimeBot.open(result)
        } catch (e: Exception) {
            error = e.message
        }
    }

    Column(Modifier.fillMaxSize()) {
        BackBar(onBack)
        val c = card
        when {
            error != null -> BotProblem(error!!)
            c == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    LoadingIndicator(Modifier.size(64.dp))
                    Spacer(Modifier.height(12.dp))
                    Text("Открываю «${result.title}»…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            else -> Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
                Box(
                    Modifier.fillMaxWidth(0.6f).aspectRatio(0.7f).align(Alignment.CenterHorizontally)
                        .clip(RoundedCornerShape(28.dp)),
                ) {
                    TdImage(c.photoFileId ?: result.thumbFileId, null, Modifier.fillMaxSize(), fallbackId = result.thumbFileId) {
                        LetterCover(result.title, Modifier.fillMaxSize())
                    }
                }
                Spacer(Modifier.height(16.dp))
                Text(
                    result.title,
                    style = MaterialTheme.typography.headlineSmallEmphasized,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)) {
                    result.rating?.let { Chip("★ $it") }
                    result.year?.let { Chip(it) }
                    result.episodes?.let { Chip("$it сер.") }
                }
                Spacer(Modifier.height(20.dp))
                if (resume != null) {
                    Button(
                        onClick = { onWatch(c, resume) },
                        shapes = ButtonDefaults.shapes(),
                        modifier = Modifier.fillMaxWidth().height(60.dp),
                    ) {
                        Icon(AppIcons.Play, null)
                        Spacer(Modifier.width(8.dp))
                        Text("Продолжить: серия ${resume.episode}", style = MaterialTheme.typography.titleMediumEmphasized)
                    }
                    Spacer(Modifier.height(8.dp))
                }
                Button(
                    onClick = { onWatch(c, null) },
                    shapes = ButtonDefaults.shapes(),
                    colors = if (resume != null) ButtonDefaults.filledTonalButtonColors() else ButtonDefaults.buttonColors(),
                    modifier = Modifier.fillMaxWidth().height(60.dp),
                ) {
                    Icon(AppIcons.Play, null)
                    Spacer(Modifier.width(8.dp))
                    Text("Смотреть", style = MaterialTheme.typography.titleMediumEmphasized)
                }
                Spacer(Modifier.height(20.dp))
                Text(
                    c.text.lines().filterNot { it.contains("VPN", true) || it.contains("Код аниме", true) }.joinToString("\n").trim(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(32.dp))
            }
        }
    }
}

@Composable
internal fun BackBar(onBack: () -> Unit, title: String = "") {
    Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack, shapes = IconButtonDefaults.shapes()) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, "Назад")
        }
        Text(title, style = MaterialTheme.typography.titleMediumEmphasized, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** When the bot answers something unexpected: explain, show what it said, offer to open it. */
@Composable
internal fun BotProblem(message: String) {
    val context = LocalContext.current
    var showRaw by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(message, textAlign = TextAlign.Center)
        Spacer(Modifier.height(16.dp))
        FilledTonalButton(onClick = { showRaw = true }) { Text("Что ответил бот") }
        TextButton(onClick = {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://t.me/${AnimeBot.USERNAME}")))
        }) { Text("Открыть бота в Telegram") }
    }
    if (showRaw) BotRawDialog(onDismiss = { showRaw = false })
}

/** The bot's last answer as it is: text, buttons, whether there was a video. */
@Composable
internal fun BotRawDialog(onDismiss: () -> Unit) {
    val raw = AnimeBot.lastRaw
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Ок") } },
        title = { Text("Последний ответ бота") },
        text = {
            Text(
                if (raw == null) "Бот ничего не прислал"
                else raw.text + "\n\nКнопки:\n" + raw.buttons.joinToString("\n") { row -> row.joinToString(" | ") { it.text } } +
                    "\n\nВидео: " + (if (raw.video != null) "есть" else "нет"),
                modifier = Modifier.verticalScroll(rememberScrollState()),
            )
        },
    )
}
