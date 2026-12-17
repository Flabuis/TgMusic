package com.flabuis.tgmusic.desktop.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flabuis.tgmusic.desktop.Updater

fun formatSize(bytes: Long): String = when {
    bytes < 1024 * 1024 -> "${(bytes / 1024).coerceAtLeast(1)} КБ"
    else -> "%.1f МБ".format(bytes / 1024.0 / 1024.0)
}

/** "Вышла версия…" strip at the top of the window. */
@Composable
fun UpdateBanner() {
    val s by Updater.state.collectAsState()
    var hiddenFor by remember { mutableStateOf<String?>(null) }
    var showNotes by remember { mutableStateOf(false) }

    val visible = when (val st = s) {
        is Updater.State.Available -> hiddenFor != st.version
        is Updater.State.Downloading, Updater.State.Restarting -> true
        is Updater.State.Failed -> hiddenFor != "failed"
        else -> false
    }
    AnimatedVisibility(visible) {
        Surface(color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                when (val st = s) {
                    is Updater.State.Available -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Вышла версия ${st.version}", color = MaterialTheme.colorScheme.onSecondaryContainer)
                                Text(
                                    if (st.full) "Скачается целиком: ${formatSize(st.bytes)}"
                                    else "Скачается только новое: ${formatSize(st.bytes)}",
                                    fontSize = 12.sp, color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.75f),
                                )
                            }
                            if (st.notes.isNotBlank()) TextButton(onClick = { showNotes = !showNotes }) {
                                Text(if (showNotes) "Скрыть" else "Что нового")
                            }
                            TextButton(onClick = { hiddenFor = st.version }) { Text("Потом") }
                            Spacer(Modifier.width(4.dp))
                            Button(onClick = { Updater.install() }) { Text("Обновить") }
                        }
                        if (showNotes) Text(st.notes, Modifier.padding(top = 6.dp), fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSecondaryContainer)
                    }
                    is Updater.State.Downloading -> {
                        Text("Обновление до ${st.version}: ${formatSize(st.done)} из ${formatSize(st.total)}",
                            color = MaterialTheme.colorScheme.onSecondaryContainer)
                        LinearProgressIndicator(
                            progress = { if (st.total > 0) (st.done.toFloat() / st.total).coerceIn(0f, 1f) else 0f },
                            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                        )
                    }
                    Updater.State.Restarting -> Text("Перезапуск с новой версией…", color = MaterialTheme.colorScheme.onSecondaryContainer)
                    is Updater.State.Failed -> Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(st.message, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.onSecondaryContainer)
                        TextButton(onClick = { Updater.checkNow() }) { Text("Ещё раз") }
                        IconButton(onClick = { hiddenFor = "failed" }) { Icon(AppIcons.Close, "Закрыть") }
                    }
                    else -> {}
                }
            }
        }
    }
}
