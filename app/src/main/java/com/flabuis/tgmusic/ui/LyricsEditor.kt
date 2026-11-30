@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.flabuis.tgmusic.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.flabuis.tgmusic.data.LyricLine
import com.flabuis.tgmusic.data.Lyrics
import com.flabuis.tgmusic.player.PlayerConnection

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
    val lines = remember(text) {
        text.lines().map { it.trim() }.filter { it.isNotEmpty() }
    }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        if (!syncing) {
            BackHandler(onBack = onClose)
            TextStep(
                text = text,
                onText = { text = it },
                linesCount = lines.size,
                hasCustom = hasCustom,
                onClose = onClose,
                onDelete = {
                    Lyrics.deleteCustom(mediaId)
                    onClose()
                },
                onNext = { syncing = true },
            )
        } else {
            BackHandler { syncing = false }
            // Keep old times if the text still has the same lines (re-timing an existing song).
            val keep = initialTimes?.takeIf { it.size == lines.size }
            SyncStep(
                lines = lines,
                initialTimes = keep,
                onBack = { syncing = false },
                onSave = { times ->
                    Lyrics.saveCustom(mediaId, lines.indices.map { LyricLine(times[it], lines[it]) })
                    onClose()
                },
            )
        }
    }
}

@Composable
private fun EditorTopBar(title: String, onBack: () -> Unit, actions: @Composable () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack, shapes = IconButtonDefaults.shapes()) {
            Icon(AppIcons.Close, "Закрыть")
        }
        Text(
            title,
            style = MaterialTheme.typography.titleLargeEmphasized,
            modifier = Modifier.weight(1f).padding(start = 4.dp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        actions()
    }
}

@Composable
private fun TextStep(
    text: String,
    onText: (String) -> Unit,
    linesCount: Int,
    hasCustom: Boolean,
    onClose: () -> Unit,
    onDelete: () -> Unit,
    onNext: () -> Unit,
) {
    var confirmDelete by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().imePadding()) {
        EditorTopBar("Свой текст", onClose) {
            if (hasCustom) {
                IconButton(onClick = { confirmDelete = true }, shapes = IconButtonDefaults.shapes()) {
                    Icon(AppIcons.Delete, "Удалить свой текст")
                }
            }
        }
        if (confirmDelete) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp)
                    .clip(RoundedCornerShape(16.dp))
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
            Spacer(Modifier.height(8.dp))
        }
        Text(
            "Вставь или напиши текст песни: одна строка — одна строчка на экране. " +
                "Пустые строки выкинутся, для паузы в проигрыше напиши ♪.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp),
        )
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = text,
            onValueChange = onText,
            placeholder = { Text("Первая строчка\nВторая строчка\n…") },
            shape = RoundedCornerShape(20.dp),
            modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp),
        )
        Button(
            onClick = onNext,
            enabled = linesCount > 0,
            shapes = ButtonDefaults.shapes(),
            modifier = Modifier.fillMaxWidth().padding(16.dp).height(56.dp),
        ) {
            Text(if (linesCount > 0) "Дальше: расставить время ($linesCount строк)" else "Дальше: расставить время")
        }
    }
}

private fun shortTime(ms: Long): String {
    val ds = ms / 100
    return "%d:%02d.%d".format(ds / 600, ds / 10 % 60, ds % 10)
}

@Composable
private fun SyncStep(
    lines: List<String>,
    initialTimes: List<Long>?,
    onBack: () -> Unit,
    onSave: (List<Long>) -> Unit,
) {
    val times = remember { mutableStateListOf<Long?>().apply { addAll(initialTimes ?: List(lines.size) { null }) } }
    // Next line waiting for a tap.
    var cursor by remember { mutableIntStateOf(times.indexOfFirst { it == null }.let { if (it < 0) lines.size else it }) }
    val s by PlayerConnection.state.collectAsState()
    val posState = rememberPosition()
    val haptic = LocalHapticFeedback.current
    val listState = rememberLazyListState()
    val done = times.none { it == null }

    // Line playing right now, by the times already set (to check your work).
    // derivedStateOf: recomposes when the line changes, not on every frame.
    val playing by remember {
        derivedStateOf {
            val pos = posState.value
            times.withIndex().filter { it.value != null && it.value!! <= pos + 250 }.maxByOrNull { it.value!! }?.index ?: -1
        }
    }

    LaunchedEffect(cursor) {
        if (cursor in lines.indices) listState.animateScrollToItem((cursor - 2).coerceAtLeast(0))
    }

    Column(Modifier.fillMaxSize()) {
        EditorTopBar("Время строк", onBack) {
            TextButton(
                onClick = { onSave(times.map { it ?: 0L }) },
                enabled = done,
            ) { Text("Сохранить") }
        }
        Text(
            "Включи трек и жми «Тап» ровно когда начинается подсвеченная строка. " +
                "Ошибся — «Отменить» или нажми на строку, чтобы переставить её.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp),
        )
        Spacer(Modifier.height(8.dp))

        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        ) {
            itemsIndexed(lines) { i, line ->
                val isCursor = i == cursor
                val bg by animateColorAsState(
                    when {
                        isCursor -> MaterialTheme.colorScheme.primaryContainer
                        i == playing -> MaterialTheme.colorScheme.secondaryContainer
                        else -> Color.Transparent
                    },
                    tween(250),
                    label = "editLine",
                )
                Row(
                    Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(bg)
                        .clickable {
                            cursor = i
                            // Jump a bit before the line so you hear it coming.
                            times[i]?.let { PlayerConnection.seekTo((it - 2500).coerceAtLeast(0)) }
                                ?: times.getOrNull(i - 1)?.let { PlayerConnection.seekTo((it - 1000).coerceAtLeast(0)) }
                        }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        times[i]?.let { shortTime(it) } ?: "–:––",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (times[i] != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                        modifier = Modifier.width(64.dp),
                    )
                    Text(
                        line,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = if (isCursor || i == playing) FontWeight.Bold else FontWeight.Normal,
                        color = if (isCursor) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }

        // Controls
        Column(
            Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            EditorClock(posState, s.durationMs)
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                FilledTonalButton(onClick = { PlayerConnection.seekTo((posState.value - 5000).coerceAtLeast(0)) }, shapes = ButtonDefaults.shapes()) {
                    Text("−5 с")
                }
                FilledTonalIconButton(
                    onClick = { PlayerConnection.togglePlay() },
                    shapes = IconButtonDefaults.shapes(),
                    modifier = Modifier.size(56.dp),
                ) {
                    Icon(if (s.isPlaying) AppIcons.Pause else AppIcons.Play, if (s.isPlaying) "Пауза" else "Играть")
                }
                FilledTonalButton(onClick = { PlayerConnection.seekTo(0) }, shapes = ButtonDefaults.shapes()) {
                    Text("С начала")
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                FilledTonalButton(
                    onClick = {
                        val prev = (cursor - 1).coerceAtLeast(0)
                        times[prev] = null
                        cursor = prev
                    },
                    enabled = cursor > 0,
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.height(72.dp),
                ) {
                    Icon(AppIcons.Undo, null)
                    Spacer(Modifier.width(6.dp))
                    Text("Отменить")
                }
                if (cursor < lines.size) {
                    Button(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            times[cursor] = posState.value
                            // Find the next line still without a time.
                            val next = (cursor + 1 until lines.size).firstOrNull { times[it] == null }
                            cursor = next ?: lines.size
                        },
                        enabled = s.isPlaying,
                        shapes = ButtonDefaults.shapes(),
                        modifier = Modifier.weight(1f).height(72.dp),
                    ) {
                        Text(if (s.isPlaying) "Тап" else "Сначала включи трек", style = MaterialTheme.typography.titleLargeEmphasized)
                    }
                } else {
                    Button(
                        onClick = { onSave(times.map { it ?: 0L }) },
                        enabled = done,
                        shapes = ButtonDefaults.shapes(),
                        modifier = Modifier.weight(1f).height(72.dp),
                    ) {
                        Icon(AppIcons.Check, null)
                        Spacer(Modifier.width(6.dp))
                        Text("Сохранить", style = MaterialTheme.typography.titleLargeEmphasized)
                    }
                }
            }
        }
    }
}

/** "1:23 / 3:45"; recomposes once a second instead of every frame. */
@Composable
private fun EditorClock(posState: androidx.compose.runtime.State<Long>, durationMs: Long) {
    val sec by remember { derivedStateOf { posState.value / 1000 } }
    Text(
        shortTime(sec * 1000) + if (durationMs > 0) " / " + shortTime(durationMs) else "",
        style = MaterialTheme.typography.titleMedium,
    )
}
