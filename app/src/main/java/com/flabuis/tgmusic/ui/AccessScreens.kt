@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.flabuis.tgmusic.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import com.flabuis.tgmusic.data.Access
import com.flabuis.tgmusic.td.Td
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi

/** Main app behind the access check, plus announcements on top. */
@Composable
fun AccessGate(content: @Composable () -> Unit) {
    val state by Access.state.collectAsState()
    // Check on start and every time the app comes back to the front.
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    LaunchedEffect(lifecycle) {
        if (lifecycle.isAtLeast(Lifecycle.State.RESUMED)) Access.check()
    }

    when (val s = state) {
        Access.State.Allowed -> {
            content()
            AnnouncementDialog()
        }
        Access.State.Checking -> LoadingScreen("Проверяю доступ…")
        Access.State.Pending -> PendingScreen()
        Access.State.Denied -> AccessMessage(
            title = "Доступ закрыт",
            text = "Админ закрыл тебе доступ к TgMusic.",
            primary = null,
        )
        is Access.State.Failed -> AccessMessage(
            title = "Не получилось проверить",
            text = s.message,
            primary = "Ещё раз" to suspend { Access.check(force = true) },
        )
    }
}

@Composable
private fun PendingScreen() {
    // Look again every 20 s while the screen is open, so it opens by itself once approved.
    LaunchedEffect(Unit) {
        while (true) {
            delay(20_000)
            Access.check()
        }
    }
    AccessMessage(
        title = "Ждём админа",
        text = "Заявка на доступ отправлена. Как только админ её примет, плеер откроется сам.\n\n" +
            "Админ видит только твой ник, имя и аватарку. Канал доступа уйдёт в архив без звука.",
        primary = "Отправить заявку ещё раз" to suspend { Access.check(force = true, resendRequest = true) },
        loading = true,
    )
}

@Composable
private fun AccessMessage(
    title: String,
    text: String,
    primary: Pair<String, suspend () -> Unit>?,
    loading: Boolean = false,
) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (loading) {
                LoadingIndicator(Modifier.size(64.dp))
            } else {
                Box(
                    Modifier.size(64.dp).clip(MaterialShapes.Cookie9Sided.toShape())
                        .background(MaterialTheme.colorScheme.secondaryContainer),
                )
            }
            Text(title, style = MaterialTheme.typography.headlineSmallEmphasized, textAlign = TextAlign.Center)
            Text(
                text,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(8.dp))
            if (primary != null) {
                Button(
                    onClick = {
                        if (busy) return@Button
                        busy = true
                        scope.launch { try { primary.second() } finally { busy = false } }
                    },
                    enabled = !busy,
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(primary.first) }
            }
            TextButton(onClick = { Td.sendAsync(TdApi.LogOut()) }) { Text("Выйти из аккаунта") }
        }
    }
}

/** Announcements from the access channel, one at a time. */
@Composable
private fun AnnouncementDialog() {
    val list by Access.announcements.collectAsState()
    val a = list.firstOrNull() ?: return
    AlertDialog(
        onDismissRequest = { Access.markSeen(a.id) },
        title = { Text("Объявление") },
        text = { Text(a.text) },
        confirmButton = { TextButton(onClick = { Access.markSeen(a.id) }) { Text("Понятно") } },
    )
}
