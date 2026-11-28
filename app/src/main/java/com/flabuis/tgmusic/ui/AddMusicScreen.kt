@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.flabuis.tgmusic.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.flabuis.tgmusic.data.Channel
import com.flabuis.tgmusic.data.DeezLoad
import com.flabuis.tgmusic.data.DeezResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Adding keeps going even if you leave the screen. */
private val addScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

private sealed interface AddState {
    data object Adding : AddState
    data object Done : AddState
    data class Failed(val message: String) : AddState
}

/** Search on @DeezLoadApp and drop the chosen tracks into [channel]. */
@Composable
fun AddMusicScreen(channel: Channel, onBack: () -> Unit) {
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<DeezResult>?>(null) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var searchNow by remember { mutableStateOf(0) }
    val handled = remember { intArrayOf(0) } // last searchNow already handled
    // keyed by "title|artist": result ids change with every new search
    val states = remember { mutableStateMapOf<String, AddState>() }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current

    LaunchedEffect(Unit) { focus.requestFocus() }

    // Search while typing, after a short pause.
    LaunchedEffect(query, searchNow) {
        val q = query.trim()
        if (q.isEmpty()) {
            results = null
            error = null
            return@LaunchedEffect
        }
        val instant = searchNow != handled[0]
        handled[0] = searchNow
        if (!instant) delay(600)
        loading = true
        error = null
        try {
            results = DeezLoad.search(channel.id, q)
        } catch (e: Exception) {
            error = e.message
        }
        loading = false
    }

    Column(Modifier.fillMaxSize()) {
        TopBar("Добавить в «${channel.title}»", onBack = onBack)
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Трек или исполнитель") },
            leadingIcon = { Icon(Icons.Default.Search, null) },
            singleLine = true,
            shape = RoundedCornerShape(28.dp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { searchNow++; keyboard?.hide() }),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).focusRequester(focus),
        )

        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(vertical = 12.dp)) {
            when {
                loading && results == null -> item {
                    Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) {
                        LoadingIndicator(Modifier.size(64.dp))
                    }
                }
                error != null -> item { AddHint("Не получилось: $error") }
                results?.isEmpty() == true -> item { AddHint("Ничего не нашлось") }
                results == null -> item {
                    AddHint("Ищи по названию. Трек скачает бот @${DeezLoad.USERNAME} и кинет прямо в «${channel.title}».")
                }
            }
            items(results.orEmpty(), key = { it.resultId }) { r ->
                val key = "${r.title}|${r.artist}"
                ResultRow(r, states[key]) {
                    if (states[key] == AddState.Adding || states[key] == AddState.Done) return@ResultRow
                    states[key] = AddState.Adding
                    addScope.launch {
                        states[key] = try {
                            DeezLoad.addTo(channel.id, r)
                            AddState.Done
                        } catch (e: Exception) {
                            AddState.Failed(e.message ?: "ошибка")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ResultRow(r: DeezResult, state: AddState?, onAdd: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp).clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onAdd).padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TdImage(r.thumbFileId, null, Modifier.size(56.dp).clip(RoundedCornerShape(14.dp))) {
            LetterCover(r.title, Modifier.fillMaxSize(), small = true)
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(r.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
            Text(
                listOf(r.artist, r.album).filter { it.isNotBlank() }.joinToString(" · "),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (state is AddState.Failed) {
                Text(
                    state.message,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        AnimatedContent(state, label = "addState") { s ->
            when (s) {
                AddState.Adding -> Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                    LoadingIndicator(Modifier.size(36.dp))
                }
                AddState.Done -> FilledTonalIconButton(onClick = {}, shapes = IconButtonDefaults.shapes()) {
                    Icon(AppIcons.Check, "Добавлен", tint = MaterialTheme.colorScheme.primary)
                }
                else -> FilledTonalIconButton(onClick = onAdd, shapes = IconButtonDefaults.shapes()) {
                    Icon(AppIcons.Add, if (s is AddState.Failed) "Ещё раз" else "Добавить")
                }
            }
        }
    }
}

@Composable
private fun AddHint(text: String) {
    Text(
        text,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(32.dp),
    )
}
