@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.flabuis.tgmusic.ui

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.platform.LocalContext
import com.flabuis.tgmusic.data.LyricWord
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.toPath
import com.flabuis.tgmusic.data.LyricLine
import com.flabuis.tgmusic.data.Lyrics
import com.flabuis.tgmusic.player.PlayerConnection
import kotlinx.coroutines.delay

// Springs used across the editor: bouncy for things that pop, snappy for layout.
private fun <T> bouncy() = spring<T>(dampingRatio = 0.45f, stiffness = 600f)
private fun <T> snappy() = spring<T>(dampingRatio = 0.75f, stiffness = 700f)
private fun <T> soft() = spring<T>(dampingRatio = 0.8f, stiffness = 300f)

private fun splitLines(text: String) = text.lines().map { it.trim() }.filter { it.isNotEmpty() }

/** "[Chorus]", "[Куплет 2]": section labels from lyrics sites, not lines to sing. */
private val sectionTag = Regex("""^\[[^\]\d:][^\]]*]$""")

/**
 * Times for [lines] taken from what was timed before, matched by text in order,
 * so editing a word or adding a line keeps the rest of the work.
 */
private fun matchTimes(known: List<Pair<String, Long?>>, lines: List<String>): List<Long?> {
    var from = 0
    return lines.map { line ->
        val hit = (from until minOf(known.size, from + 6)).firstOrNull { known[it].first == line }
        if (hit != null) {
            from = hit + 1
            known[hit].second
        } else null
    }
}

/**
 * Hand-made synced lyrics: paste the text, then tap along with the song
 * at the moment each line starts. Saved as .lrc for this track only.
 */
@Composable
fun LyricsEditor(
    mediaId: String,
    initialText: String,
    initialTimes: List<Long>?,
    hasCustom: Boolean,
    onClose: () -> Unit,
) {
    var text by remember { mutableStateOf(initialText) }
    var syncing by remember { mutableStateOf(false) }
    var touched by remember { mutableStateOf(false) }
    var askClose by remember { mutableStateOf(false) }
    // Everything timed so far, by line text; survives going back to fix the text.
    var known: List<Pair<String, Long?>> by remember {
        val raw = initialText.lines().map { it.trim() }
        val start: List<Pair<String, Long?>> =
            if (initialTimes != null && initialTimes.size == raw.size) raw.zip(initialTimes).filter { it.first.isNotEmpty() }
            else emptyList()
        mutableStateOf(start)
    }
    val lines = remember(text) { splitLines(text) }
    // Word times from an imported enhanced .lrc, by line text, with the line time they belong to.
    var wordTimes by remember { mutableStateOf<Map<String, Pair<Long, List<LyricWord>>>>(emptyMap()) }
    val requestClose = { if (touched) askClose = true else onClose() }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        AnimatedContent(
            targetState = syncing,
            transitionSpec = {
                val dir = if (targetState) 1 else -1
                (slideInHorizontally(soft()) { it * dir / 3 } + fadeIn(tween(220)) + scaleIn(soft(), initialScale = 0.96f)) togetherWith
                    (slideOutHorizontally(soft()) { -it * dir / 4 } + fadeOut(tween(160)) + scaleOut(soft(), targetScale = 0.96f))
            },
            label = "editorStep",
        ) { sync ->
            if (!sync) {
                BackHandler(onBack = requestClose)
                TextStep(
                    text = text,
                    onText = { text = it; touched = true },
                    lines = lines,
                    timedCount = matchTimes(known, lines).count { it != null },
                    hasCustom = hasCustom,
                    onClose = requestClose,
                    onDelete = {
                        Lyrics.deleteCustom(mediaId)
                        onClose()
                    },
                    onNext = {
                        // Pasted a ready .lrc: take its times too, not just the words.
                        val parsed = Lyrics.parseLrc(text).filter { it.text.isNotBlank() }
                        if (parsed.isNotEmpty()) {
                            text = parsed.joinToString("\n") { it.text }
                            known = parsed.map { it.text to it.timeMs }
                            wordTimes = parsed.mapNotNull { l -> l.words?.let { l.text to (l.timeMs to it) } }.toMap()
                        }
                        syncing = true
                    },
                )
            } else {
                SyncStep(
                    lines = lines,
                    initialTimes = matchTimes(known, lines),
                    onBack = { times ->
                        known = lines.zip(times)
                        syncing = false
                    },
                    onChange = { touched = true },
                    onSave = { times ->
                        Lyrics.saveCustom(mediaId, lines.indices.map { i ->
                            // word times move together with their line if it was shifted
                            val words = wordTimes[lines[i]]?.let { (oldStart, ws) ->
                                val shift = times[i] - oldStart
                                ws.map { it.copy(timeMs = it.timeMs + shift) }
                            }
                            LyricLine(times[i], lines[i], words)
                        })
                        onClose()
                    },
                )
            }
        }
    }

    if (askClose) {
        AlertDialog(
            onDismissRequest = { askClose = false },
            title = { Text("Выйти без сохранения?") },
            text = { Text("Текст и расставленное время пропадут.") },
            confirmButton = {
                TextButton(onClick = { askClose = false; onClose() }) { Text("Выйти") }
            },
            dismissButton = {
                TextButton(onClick = { askClose = false }) { Text("Остаться") }
            },
        )
    }
}

@Composable
private fun EditorTopBar(
    title: String,
    subtitle: String?,
    backIcon: Boolean,
    onBack: () -> Unit,
    actions: @Composable () -> Unit = {},
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack, shapes = IconButtonDefaults.shapes()) {
            Icon(if (backIcon) AppIcons.Back else AppIcons.Close, if (backIcon) "Назад" else "Закрыть")
        }
        Column(Modifier.weight(1f).padding(start = 4.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.titleLargeEmphasized,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle != null) {
                // Numbers roll up as they change.
                AnimatedContent(
                    targetState = subtitle,
                    transitionSpec = {
                        (slideInVertically(bouncy()) { it } + fadeIn()) togetherWith (slideOutVertically(snappy()) { -it } + fadeOut())
                    },
                    label = "subtitle",
                ) {
                    Text(it, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        actions()
    }
}

// ---------- Step 1: the words ----------

@Composable
private fun TextStep(
    text: String,
    onText: (String) -> Unit,
    lines: List<String>,
    timedCount: Int,
    hasCustom: Boolean,
    onClose: () -> Unit,
    onDelete: () -> Unit,
    onNext: () -> Unit,
) {
    var confirmDelete by remember { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    var importError by remember { mutableStateOf<String?>(null) }
    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        importError = null
        val loaded = try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                // lyrics are tiny; anything huge is the wrong file
                val bytes = input.readBytes()
                if (bytes.size > 512 * 1024) null else Lyrics.decodeFile(bytes)
            }
        } catch (e: Exception) {
            null
        }
        when {
            loaded == null -> importError = "Не получилось прочитать файл"
            loaded.isBlank() -> importError = "Файл пустой"
            else -> onText(loaded.trim())
        }
    }
    val hasLrc = remember(text) { Lyrics.parseLrc(text).isNotEmpty() }
    val cleanable = remember(text) { text.lines().any { sectionTag.matches(it.trim()) } }

    Column(Modifier.fillMaxSize().imePadding()) {
        EditorTopBar(
            "Свой текст",
            subtitle = when {
                lines.isEmpty() -> "Пока пусто"
                timedCount > 0 -> "${lines.size} строк, со временем $timedCount"
                else -> "${lines.size} строк"
            },
            backIcon = false,
            onBack = onClose,
        ) {
            if (hasCustom) {
                IconButton(onClick = { confirmDelete = !confirmDelete }, shapes = IconButtonDefaults.shapes()) {
                    Icon(AppIcons.Delete, "Удалить свой текст")
                }
            }
        }

        AnimatedVisibility(
            visible = confirmDelete,
            enter = expandVertically(snappy()) + fadeIn() + scaleIn(bouncy(), initialScale = 0.9f),
            exit = shrinkVertically(snappy()) + fadeOut() + scaleOut(snappy(), targetScale = 0.9f),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 8.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(MaterialTheme.colorScheme.errorContainer)
                    .padding(start = 16.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "Удалить твой текст? Вернётся найденный, если он есть.",
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { confirmDelete = false }) { Text("Нет") }
                TextButton(onClick = onDelete) { Text("Удалить") }
            }
        }

        // Quick tools: paste, open a file, clean up, and a note when a ready .lrc was pasted.
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilledTonalButton(
                onClick = {
                    val clip = clipboard.getText()?.text.orEmpty()
                    if (clip.isNotBlank()) onText(if (text.isBlank()) clip else text.trimEnd() + "\n" + clip)
                },
                shapes = ButtonDefaults.shapes(),
                contentPadding = PaddingValues(horizontal = 14.dp),
                modifier = Modifier.height(40.dp),
            ) {
                Icon(AppIcons.Paste, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Вставить")
            }
            FilledTonalButton(
                // .lrc has no proper file type on Android, so any file can be picked
                onClick = { pickFile.launch(arrayOf("*/*")) },
                shapes = ButtonDefaults.shapes(),
                contentPadding = PaddingValues(horizontal = 14.dp),
                modifier = Modifier.height(40.dp),
            ) {
                Icon(AppIcons.FileOpen, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Из файла .lrc")
            }
            AnimatedVisibility(
                visible = cleanable,
                enter = scaleIn(bouncy(), initialScale = 0.5f) + fadeIn(),
                exit = scaleOut(snappy(), targetScale = 0.5f) + fadeOut(),
            ) {
                FilledTonalButton(
                    onClick = { onText(text.lines().filterNot { sectionTag.matches(it.trim()) }.joinToString("\n")) },
                    shapes = ButtonDefaults.shapes(),
                    contentPadding = PaddingValues(horizontal = 14.dp),
                    modifier = Modifier.height(40.dp),
                ) {
                    Icon(AppIcons.Broom, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Убрать [Припев]")
                }
            }
            if (text.isNotEmpty()) {
                TextButton(onClick = { onText("") }) { Text("Очистить") }
            }
        }

        AnimatedVisibility(
            visible = importError != null,
            enter = expandVertically(snappy()) + fadeIn(),
            exit = shrinkVertically(snappy()) + fadeOut(),
        ) {
            Text(
                importError.orEmpty(),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp).fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.errorContainer)
                    .clickable { importError = null }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            )
        }

        AnimatedVisibility(
            visible = hasLrc,
            enter = expandVertically(snappy()) + fadeIn(),
            exit = shrinkVertically(snappy()) + fadeOut(),
        ) {
            Text(
                "В тексте уже есть время [мм:сс] — подхвачу его, останется только поправить.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp).fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.tertiaryContainer)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            )
        }

        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = text,
            onValueChange = onText,
            placeholder = {
                Text(
                    "Одна строка здесь — одна строчка на экране.\nПустые строки выкинутся, для паузы в проигрыше напиши ♪.\n\nМожно вставить готовый .lrc.",
                )
            },
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp),
        )

        val enabled = lines.isNotEmpty()
        val pop by animateFloatAsState(if (enabled) 1f else 0.94f, bouncy(), label = "nextPop")
        Button(
            onClick = onNext,
            enabled = enabled,
            shapes = ButtonDefaults.shapes(),
            modifier = Modifier.fillMaxWidth().padding(16.dp).height(64.dp)
                .graphicsLayer { scaleX = pop; scaleY = pop },
        ) {
            Text("Расставить время", style = MaterialTheme.typography.titleMediumEmphasized)
            Spacer(Modifier.width(8.dp))
            Icon(AppIcons.Forward, null)
        }
    }
}

// ---------- Step 2: tapping along ----------

/** 83450 -> "1:23.4" */
private fun shortTime(ms: Long): String {
    val ds = ms / 100
    return "%d:%02d.%d".format(ds / 600, ds / 10 % 60, ds % 10)
}

private fun shiftLabel(ms: Long): String =
    if (ms == 0L) "0 с" else (if (ms > 0) "+" else "−") + "%.1f с".format(kotlin.math.abs(ms) / 1000.0)

@Composable
private fun SyncStep(
    lines: List<String>,
    initialTimes: List<Long?>,
    onBack: (List<Long?>) -> Unit,
    onChange: () -> Unit,
    onSave: (List<Long>) -> Unit,
) {
    val times = remember { mutableStateListOf<Long?>().apply { addAll(initialTimes) } }
    // Line waiting for the next tap.
    var cursor by remember { mutableIntStateOf(times.indexOfFirst { it == null }.let { if (it < 0) lines.size else it }) }
    // Line opened for fine tuning (its buttons are shown), -1 for none.
    var selected by remember { mutableIntStateOf(-1) }
    var showShift by remember { mutableStateOf(false) }
    var shiftTotal by remember { mutableLongStateOf(0L) }
    var tapCount by remember { mutableIntStateOf(0) }
    // Undo history: whole snapshots, the lists are tiny.
    val history = remember { ArrayDeque<Pair<List<Long?>, Int>>() }
    var historySize by remember { mutableIntStateOf(0) }
    // Seek after fine tuning, so you hear the result; debounced for fast presses.
    var previewAt by remember { mutableLongStateOf(-1L) }
    var previewTick by remember { mutableIntStateOf(0) }

    val s by PlayerConnection.state.collectAsState()
    val posState = rememberPosition()
    val haptic = LocalHapticFeedback.current
    val listState = rememberLazyListState()
    val timedCount = times.count { it != null }
    val done = timedCount == lines.size

    fun checkpoint() {
        history.addLast(times.toList() to cursor)
        if (history.size > 300) history.removeFirst()
        historySize = history.size
        onChange()
    }

    fun undo() {
        val (t, c) = history.removeLastOrNull() ?: return
        times.clear(); times.addAll(t)
        cursor = c
        selected = -1
        historySize = history.size
        haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
    }

    fun tap() {
        if (cursor !in lines.indices) return
        checkpoint()
        val wasTimed = times[cursor] != null
        times[cursor] = PlayerConnection.positionMs
        selected = -1
        tapCount++
        haptic.performHapticFeedback(HapticFeedbackType.Confirm)
        // Next line still without a time; when re-timing a finished song, just go on down.
        val next = (cursor + 1 until lines.size).firstOrNull { times[it] == null }
            ?: times.indexOfFirst { it == null }.takeIf { it >= 0 }
        cursor = next ?: if (wasTimed && cursor + 1 < lines.size) cursor + 1 else lines.size
    }

    fun nudge(i: Int, delta: Long) {
        val t = times[i] ?: return
        checkpoint()
        val nt = (t + delta).coerceAtLeast(0)
        times[i] = nt
        haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
        previewAt = (nt - 1500).coerceAtLeast(0)
        previewTick++
    }

    LaunchedEffect(previewTick) {
        if (previewAt < 0) return@LaunchedEffect
        delay(350)
        PlayerConnection.seekTo(previewAt)
        if (!PlayerConnection.state.value.isPlaying) PlayerConnection.togglePlay()
    }

    BackHandler { onBack(times.toList()) }

    // Line playing right now, by the times already set (to check your work).
    // derivedStateOf: recomposes when the line changes, not on every frame.
    val playing by remember {
        derivedStateOf {
            val pos = posState.value
            var best = -1
            var bestT = -1L
            times.forEachIndexed { i, t -> if (t != null && t <= pos + 150 && t >= bestT) { best = i; bestT = t } }
            best
        }
    }
    // Times that go backwards compared to an earlier line: likely a mistap.
    val outOfOrder by remember {
        derivedStateOf {
            var maxSoFar = -1L
            times.map { t ->
                if (t == null) false else (t < maxSoFar).also { maxSoFar = maxOf(maxSoFar, t) }
            }
        }
    }

    val viewportHalf = with(LocalDensity.current) { 120.dp.roundToPx() }
    LaunchedEffect(cursor) {
        if (cursor in lines.indices) listState.animateScrollToItem(cursor, -viewportHalf)
    }
    // When everything is timed, the list follows the song so you can check it.
    LaunchedEffect(playing, done) {
        if (cursor >= lines.size && selected < 0 && playing >= 0) listState.animateScrollToItem(playing, -viewportHalf)
    }

    val screenOpened = remember { SystemClock.uptimeMillis() }

    Column(Modifier.fillMaxSize()) {
        EditorTopBar(
            "Время строк",
            subtitle = if (done) "Готово, ${lines.size} из ${lines.size}" else "$timedCount из ${lines.size}",
            backIcon = true,
            onBack = { onBack(times.toList()) },
        ) {
            IconButton(onClick = { showShift = !showShift }, shapes = IconButtonDefaults.shapes()) {
                Icon(AppIcons.Tune, "Сдвинуть всё")
            }
            AnimatedVisibility(
                visible = done,
                enter = scaleIn(bouncy(), initialScale = 0.3f) + fadeIn(),
                exit = scaleOut(snappy(), targetScale = 0.3f) + fadeOut(),
            ) {
                Button(
                    onClick = { onSave(times.map { it ?: 0L }) },
                    shapes = ButtonDefaults.shapes(),
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    modifier = Modifier.padding(start = 4.dp, end = 4.dp),
                ) { Text("Сохранить") }
            }
        }

        val progress by animateFloatAsState(timedCount.toFloat() / lines.size.coerceAtLeast(1), soft(), label = "timedProgress")
        LinearWavyProgressIndicator(
            progress = { progress },
            amplitude = { if (s.isPlaying && !done) 1f else 0f },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
        )

        AnimatedVisibility(
            visible = showShift,
            enter = expandVertically(snappy()) + fadeIn() + scaleIn(bouncy(), initialScale = 0.92f),
            exit = shrinkVertically(snappy()) + fadeOut(),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Сдвинуть все строки", style = MaterialTheme.typography.titleSmall)
                    AnimatedContent(
                        targetState = shiftTotal,
                        transitionSpec = {
                            val up = targetState > initialState
                            (slideInVertically(bouncy()) { if (up) it else -it } + fadeIn()) togetherWith
                                (slideOutVertically(snappy()) { if (up) -it else it } + fadeOut())
                        },
                        label = "shift",
                    ) {
                        Text(
                            if (it == 0L) "если всё спешит или опаздывает" else "уже сдвинуто на ${shiftLabel(it)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                listOf(-100L to "−0.1", 100L to "+0.1").forEach { (d, label) ->
                    FilledTonalButton(
                        onClick = {
                            checkpoint()
                            for (i in times.indices) times[i] = times[i]?.let { (it + d).coerceAtLeast(0) }
                            shiftTotal += d
                            haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        },
                        enabled = timedCount > 0,
                        shapes = ButtonDefaults.shapes(),
                        contentPadding = PaddingValues(horizontal = 12.dp),
                        modifier = Modifier.padding(start = 6.dp).height(40.dp),
                    ) { Text(label) }
                }
            }
        }

        AnimatedVisibility(
            visible = timedCount == 0,
            enter = expandVertically(snappy()) + fadeIn(),
            exit = shrinkVertically(snappy()) + fadeOut(),
        ) {
            Text(
                "Включи трек и жми большую кнопку ровно когда начинается подсвеченная строка. " +
                    "Нажми на строку, чтобы переставить её или поправить по 0.1 с.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp),
            )
        }

        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
        ) {
            itemsIndexed(lines) { i, line ->
                // End of this line: the next timed line after it, for the "playing" fill.
                val end = (i + 1 until lines.size).firstNotNullOfOrNull { times[it] }
                SyncLine(
                    index = i,
                    text = line,
                    time = times[i],
                    endMs = end,
                    isCursor = i == cursor,
                    isPlaying = i == playing,
                    isSelected = i == selected,
                    isWrong = outOfOrder.getOrElse(i) { false },
                    posState = posState,
                    animateIn = SystemClock.uptimeMillis() - screenOpened < 500,
                    onClick = {
                        if (selected == i) {
                            selected = -1
                        } else {
                            selected = if (times[i] != null) i else -1
                            cursor = i
                            // Jump a bit before the line so you hear it coming.
                            times[i]?.let { PlayerConnection.seekTo((it - 2500).coerceAtLeast(0)) }
                                ?: (i - 1 downTo 0).firstNotNullOfOrNull { times[it] }?.let { PlayerConnection.seekTo((it - 1000).coerceAtLeast(0)) }
                        }
                    },
                    onNudge = { d -> nudge(i, d) },
                    onSetHere = {
                        checkpoint()
                        times[i] = PlayerConnection.positionMs
                        haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                    },
                    onClear = {
                        checkpoint()
                        times[i] = null
                        cursor = i
                        selected = -1
                    },
                )
            }
        }

        // Controls
        Column(
            Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp))
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .navigationBarsPadding()
                .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 16.dp),
        ) {
            SyncTimeline(
                posState = posState,
                durationMs = s.durationMs,
                times = times,
                cursor = cursor,
                modifier = Modifier.fillMaxWidth().height(36.dp),
            )
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                EditorClock(posState, s.durationMs, Modifier.weight(1f))
                FilledTonalButton(
                    onClick = { PlayerConnection.seekTo((posState.value - 5000).coerceAtLeast(0)) },
                    shapes = ButtonDefaults.shapes(),
                    contentPadding = PaddingValues(horizontal = 12.dp),
                    modifier = Modifier.height(44.dp),
                ) { Text("−5 с") }
                Spacer(Modifier.width(8.dp))
                PlayPauseButton(s.isPlaying) { PlayerConnection.togglePlay() }
                Spacer(Modifier.width(8.dp))
                FilledTonalButton(
                    onClick = { PlayerConnection.seekTo(posState.value + 5000) },
                    shapes = ButtonDefaults.shapes(),
                    contentPadding = PaddingValues(horizontal = 12.dp),
                    modifier = Modifier.height(44.dp),
                ) { Text("+5 с") }
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                FilledTonalButton(
                    onClick = { undo() },
                    enabled = historySize > 0,
                    shapes = ButtonDefaults.shapes(),
                    contentPadding = PaddingValues(0.dp),
                    modifier = Modifier.size(88.dp),
                ) {
                    Icon(AppIcons.Undo, "Отменить", Modifier.size(28.dp))
                }
                val mode = when {
                    cursor >= lines.size -> PadMode.Save
                    !s.isPlaying -> PadMode.Start
                    else -> PadMode.Tap
                }
                TapPad(
                    mode = mode,
                    lineNumber = cursor + 1,
                    lineText = lines.getOrNull(cursor),
                    tapCount = tapCount,
                    onClick = {
                        when (mode) {
                            PadMode.Tap -> tap()
                            PadMode.Start -> PlayerConnection.togglePlay()
                            PadMode.Save -> if (done) onSave(times.map { it ?: 0L })
                        }
                    },
                    modifier = Modifier.weight(1f).height(88.dp),
                )
            }
        }
    }
}

@Composable
private fun SyncLine(
    index: Int,
    text: String,
    time: Long?,
    endMs: Long?,
    isCursor: Boolean,
    isPlaying: Boolean,
    isSelected: Boolean,
    isWrong: Boolean,
    posState: State<Long>,
    animateIn: Boolean,
    onClick: () -> Unit,
    onNudge: (Long) -> Unit,
    onSetHere: () -> Unit,
    onClear: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val bg by animateColorAsState(
        when {
            isCursor -> colors.primaryContainer
            isSelected -> colors.secondaryContainer
            isPlaying -> colors.surfaceContainerHighest
            else -> colors.surface
        },
        spring(stiffness = Spring.StiffnessMediumLow),
        label = "lineBg",
    )
    val scale by animateFloatAsState(if (isCursor) 1.03f else 1f, bouncy(), label = "lineScale")
    val corner by animateDpAsState(if (isCursor || isSelected) 28.dp else 14.dp, snappy(), label = "lineCorner")
    val fill = colors.primary.copy(alpha = 0.14f)

    // Lines drop in one after another when the screen opens.
    val appear = remember { Animatable(if (animateIn) 0f else 1f) }
    LaunchedEffect(Unit) {
        if (appear.value < 1f) {
            delay(index.coerceAtMost(14) * 28L)
            appear.animateTo(1f, spring(dampingRatio = 0.6f, stiffness = 300f))
        }
    }

    Column(
        Modifier.fillMaxWidth()
            .padding(vertical = 2.dp)
            .graphicsLayer {
                val a = appear.value
                alpha = a.coerceIn(0f, 1f)
                translationY = (1f - a) * 48.dp.toPx()
                scaleX = scale
                scaleY = scale
                transformOrigin = TransformOrigin(0f, 0.5f)
            }
            .clip(RoundedCornerShape(corner))
            .background(bg)
            .drawBehind {
                // How far into this line the song is; read here so only this draw reruns each frame.
                if (isPlaying && time != null) {
                    val len = ((endMs ?: (time + 4000)) - time).coerceAtLeast(1)
                    val f = ((posState.value - time).toFloat() / len).coerceIn(0f, 1f)
                    drawRect(fill, size = Size(size.width * f, size.height))
                }
            }
            .clickable(onClick = onClick),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TimeChip(time, isWrong, isCursor)
            Spacer(Modifier.width(10.dp))
            Text(
                text,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (isCursor || isPlaying) FontWeight.Bold else FontWeight.Normal,
                color = when {
                    isCursor -> colors.onPrimaryContainer
                    isSelected -> colors.onSecondaryContainer
                    time == null -> colors.onSurfaceVariant
                    else -> colors.onSurface
                },
                modifier = Modifier.weight(1f),
            )
        }
        AnimatedVisibility(
            visible = isSelected && time != null,
            enter = expandVertically(spring(dampingRatio = 0.7f, stiffness = 500f)) + fadeIn() +
                slideInVertically(bouncy()) { -it / 2 },
            exit = shrinkVertically(snappy()) + fadeOut(),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilledTonalButton(onClick = { onNudge(-100) }, shapes = ButtonDefaults.shapes(), contentPadding = PaddingValues(horizontal = 10.dp), modifier = Modifier.height(40.dp)) {
                    Text("−0.1")
                }
                FilledTonalButton(onClick = { onNudge(100) }, shapes = ButtonDefaults.shapes(), contentPadding = PaddingValues(horizontal = 10.dp), modifier = Modifier.height(40.dp)) {
                    Text("+0.1")
                }
                FilledTonalButton(onClick = onSetHere, shapes = ButtonDefaults.shapes(), contentPadding = PaddingValues(horizontal = 10.dp), modifier = Modifier.height(40.dp)) {
                    Text("Сюда")
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onClear, contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Text("Сбросить")
                }
            }
        }
    }
}

/** Time of a line; pops in with a bounce when it gets set. */
@Composable
private fun TimeChip(time: Long?, isWrong: Boolean, isCursor: Boolean) {
    val colors = MaterialTheme.colorScheme
    val chipBg by animateColorAsState(
        when {
            time == null -> Color.Transparent
            isWrong -> colors.errorContainer
            isCursor -> colors.primary
            else -> colors.secondaryContainer
        },
        spring(stiffness = Spring.StiffnessMedium),
        label = "chipBg",
    )
    Box(Modifier.width(68.dp), contentAlignment = Alignment.CenterStart) {
        AnimatedContent(
            targetState = time,
            transitionSpec = {
                (scaleIn(spring(dampingRatio = 0.4f, stiffness = 700f), initialScale = 0.4f) + fadeIn(tween(120))) togetherWith
                    (scaleOut(snappy(), targetScale = 1.4f) + fadeOut(tween(120))) using SizeTransform(clip = false)
            },
            label = "chip",
        ) { t ->
            Text(
                t?.let { shortTime(it) } ?: "–:––",
                style = MaterialTheme.typography.labelLarge,
                color = when {
                    t == null -> colors.outline
                    isWrong -> colors.onErrorContainer
                    isCursor -> colors.onPrimary
                    else -> colors.onSecondaryContainer
                },
                modifier = Modifier.clip(CircleShape).background(chipBg).padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
    }
}

private enum class PadMode { Start, Tap, Save }

/**
 * The big tap button: squishes under the finger, sends a ripple ring on every tap
 * and spins a morphing cookie with the number of the line being timed.
 */
@Composable
private fun TapPad(
    mode: PadMode,
    lineNumber: Int,
    lineText: String?,
    tapCount: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val squish by animateFloatAsState(if (pressed) 0.93f else 1f, spring(dampingRatio = 0.4f, stiffness = 900f), label = "padSquish")
    val morphT by animateFloatAsState(if (pressed) 1f else 0f, spring(dampingRatio = 0.5f, stiffness = 500f), label = "padMorph")
    val spin by animateFloatAsState(tapCount * 72f, spring(dampingRatio = 0.55f, stiffness = 180f), label = "padSpin")
    val corner by animateDpAsState(if (pressed) 20.dp else 44.dp, spring(dampingRatio = 0.5f, stiffness = 700f), label = "padCorner")

    val container by animateColorAsState(
        when (mode) {
            PadMode.Tap -> colors.primary
            PadMode.Start -> colors.secondaryContainer
            PadMode.Save -> colors.tertiary
        },
        spring(stiffness = Spring.StiffnessMediumLow),
        label = "padColor",
    )
    val content by animateColorAsState(
        when (mode) {
            PadMode.Tap -> colors.onPrimary
            PadMode.Start -> colors.onSecondaryContainer
            PadMode.Save -> colors.onTertiary
        },
        spring(stiffness = Spring.StiffnessMediumLow),
        label = "padContent",
    )

    // Ripple ring from the cookie on each tap.
    val ring = remember { Animatable(1f) }
    LaunchedEffect(tapCount) {
        if (tapCount == 0) return@LaunchedEffect
        ring.snapTo(0f)
        ring.animateTo(1f, tween(520))
    }

    val morph = remember { Morph(MaterialShapes.Cookie9Sided.normalized(), MaterialShapes.Sunny.normalized()) }
    val androidPath = remember { android.graphics.Path() }
    val matrix = remember { android.graphics.Matrix() }

    Row(
        modifier
            .graphicsLayer { scaleX = squish; scaleY = squish }
            .clip(RoundedCornerShape(corner))
            .background(container)
            .drawBehind {
                val r = ring.value
                if (r < 1f) {
                    val c = Offset(16.dp.toPx() + 28.dp.toPx(), size.height / 2)
                    drawCircle(content.copy(alpha = 0.28f * (1f - r)), radius = size.width * 1.1f * r, center = c)
                }
            }
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(56.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize().graphicsLayer { rotationZ = spin }) {
                androidPath.rewind()
                morph.toPath(morphT.coerceIn(0f, 1f), androidPath)
                matrix.setScale(size.width, size.height)
                androidPath.transform(matrix)
                drawPath(androidPath.asComposePath(), content.copy(alpha = 0.22f))
            }
            AnimatedContent(
                targetState = mode to lineNumber,
                transitionSpec = {
                    (scaleIn(bouncy(), initialScale = 0.3f) + fadeIn()) togetherWith (scaleOut(snappy(), targetScale = 1.8f) + fadeOut())
                },
                label = "padNumber",
            ) { (m, n) ->
                when (m) {
                    PadMode.Save -> Icon(AppIcons.Check, null, tint = content)
                    PadMode.Start -> Icon(AppIcons.Play, null, tint = content)
                    PadMode.Tap -> Text("$n", style = MaterialTheme.typography.titleLargeEmphasized, color = content)
                }
            }
        }
        Spacer(Modifier.width(12.dp))
        AnimatedContent(
            targetState = Triple(mode, lineNumber, lineText),
            transitionSpec = {
                (slideInVertically(bouncy()) { it } + fadeIn()) togetherWith (slideOutVertically(snappy()) { -it } + fadeOut())
            },
            modifier = Modifier.weight(1f),
            label = "padText",
        ) { (m, _, line) ->
            Column {
                Text(
                    when (m) {
                        PadMode.Tap -> "Тап"
                        PadMode.Start -> "Включить трек"
                        PadMode.Save -> "Сохранить"
                    },
                    style = MaterialTheme.typography.headlineSmallEmphasized,
                    color = content,
                )
                val sub = when (m) {
                    PadMode.Save -> "все строки на месте"
                    else -> line
                }
                if (sub != null) {
                    Text(
                        sub,
                        style = MaterialTheme.typography.bodyMedium,
                        color = content.copy(alpha = 0.8f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

private fun Modifier.fillMaxSize() = this.fillMaxSize()

/** Round when paused, squarer while playing, like the expressive media buttons. */
@Composable
private fun PlayPauseButton(playing: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val corner by animateDpAsState(
        when {
            pressed -> 12.dp
            playing -> 18.dp
            else -> 28.dp
        },
        spring(dampingRatio = 0.45f, stiffness = 700f),
        label = "playCorner",
    )
    val width by animateDpAsState(if (playing) 72.dp else 56.dp, spring(dampingRatio = 0.55f, stiffness = 600f), label = "playWidth")
    Box(
        Modifier.size(width, 56.dp)
            .clip(RoundedCornerShape(corner))
            .background(MaterialTheme.colorScheme.primary)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        AnimatedContent(
            targetState = playing,
            transitionSpec = {
                (scaleIn(bouncy(), initialScale = 0.4f) + fadeIn()) togetherWith (scaleOut(snappy(), targetScale = 0.4f) + fadeOut())
            },
            label = "playIcon",
        ) { p ->
            Icon(if (p) AppIcons.Pause else AppIcons.Play, if (p) "Пауза" else "Играть", tint = MaterialTheme.colorScheme.onPrimary)
        }
    }
}

/**
 * Whole song at a glance: a tick for every timed line, the playhead,
 * tap or drag to jump. Position is read only while drawing.
 */
@Composable
private fun SyncTimeline(
    posState: State<Long>,
    durationMs: Long,
    times: List<Long?>,
    cursor: Int,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    var dragMs by remember { mutableLongStateOf(-1L) }
    val grab by animateFloatAsState(if (dragMs >= 0) 1f else 0f, bouncy(), label = "grab")
    val track = colors.surfaceContainerHighest
    val tick = colors.onSurfaceVariant.copy(alpha = 0.55f)
    val tickHot = colors.tertiary
    val head = colors.primary

    Canvas(
        modifier
            .pointerInput(durationMs) {
                detectTapGestures { o ->
                    if (durationMs > 0) PlayerConnection.seekTo((o.x / size.width * durationMs).toLong().coerceIn(0, durationMs))
                }
            }
            .pointerInput(durationMs) {
                detectHorizontalDragGestures(
                    onDragStart = { o -> if (durationMs > 0) dragMs = (o.x / size.width * durationMs).toLong().coerceIn(0, durationMs) },
                    onDragEnd = { if (dragMs >= 0) PlayerConnection.seekTo(dragMs); dragMs = -1 },
                    onDragCancel = { dragMs = -1 },
                ) { change, _ ->
                    if (durationMs > 0) dragMs = (change.position.x / size.width * durationMs).toLong().coerceIn(0, durationMs)
                }
            },
    ) {
        val h = size.height
        val cy = h / 2
        val trackH = 6.dp.toPx()
        drawRoundRect(track, Offset(0f, cy - trackH / 2), Size(size.width, trackH), CornerRadius(trackH / 2))
        if (durationMs <= 0) return@Canvas
        val pos = if (dragMs >= 0) dragMs else posState.value
        val px = (pos.toFloat() / durationMs).coerceIn(0f, 1f) * size.width
        drawRoundRect(head.copy(alpha = 0.35f), Offset(0f, cy - trackH / 2), Size(px, trackH), CornerRadius(trackH / 2))
        val tickW = 2.dp.toPx()
        times.forEachIndexed { i, t ->
            if (t == null) return@forEachIndexed
            val x = (t.toFloat() / durationMs).coerceIn(0f, 1f) * size.width
            val hot = i == cursor - 1
            val th = if (hot) h * 0.8f else h * 0.45f
            drawRoundRect(if (hot) tickHot else tick, Offset(x - tickW / 2, cy - th / 2), Size(tickW, th), CornerRadius(tickW))
        }
        val r = 7.dp.toPx() + 4.dp.toPx() * grab
        drawCircle(head, r, Offset(px, cy))
    }
}

/** "1:23 / 3:45"; recomposes once a second instead of every frame. */
@Composable
private fun EditorClock(posState: State<Long>, durationMs: Long, modifier: Modifier = Modifier) {
    val sec by remember { derivedStateOf { posState.value / 1000 } }
    Text(
        "%d:%02d".format(sec / 60, sec % 60) + if (durationMs > 0) " / " + "%d:%02d".format(durationMs / 60000, durationMs / 1000 % 60) else "",
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier,
    )
}
