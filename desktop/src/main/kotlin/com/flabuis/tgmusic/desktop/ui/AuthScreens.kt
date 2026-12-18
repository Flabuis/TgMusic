package com.flabuis.tgmusic.desktop.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.sp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.flabuis.tgmusic.desktop.Access
import com.flabuis.tgmusic.desktop.ApiConfig
import com.flabuis.tgmusic.desktop.Td
import com.flabuis.tgmusic.desktop.TdException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi

@Composable
fun LoadingScreen(text: String = "Загрузка…") {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(Modifier.size(48.dp))
            Spacer(Modifier.height(16.dp))
            Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun CenterColumn(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 420.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) { content() }
    }
}

/** Common layout for every login step. */
@Composable
private fun AuthForm(
    title: String,
    hint: String,
    label: String,
    button: String,
    password: Boolean = false,
    initial: String = "",
    extra: (@Composable () -> Unit)? = null,
    onSubmit: suspend (String) -> Unit,
) {
    var value by remember(title) { mutableStateOf(initial) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    fun submit() {
        if (busy || value.isBlank()) return
        scope.launch {
            busy = true
            error = null
            try {
                onSubmit(value.trim())
            } catch (e: TdException) {
                error = humanError(e.error.message)
            } catch (e: Exception) {
                error = e.message
            } finally {
                busy = false
            }
        }
    }

    CenterColumn {
        Icon(AppIcons.Note, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(56.dp))
        Spacer(Modifier.height(16.dp))
        Text(title, style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(8.dp))
        Text(hint, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(24.dp))
        OutlinedTextField(
            value = value,
            onValueChange = { value = it },
            label = { Text(label) },
            singleLine = true,
            visualTransformation = if (password) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
            modifier = Modifier.fillMaxWidth().onPreviewKeyEvent {
                if (it.type == KeyEventType.KeyUp && it.key == Key.Enter) { submit(); true } else false
            },
        )
        error?.let {
            Spacer(Modifier.height(8.dp))
            Text(it, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
        }
        Spacer(Modifier.height(16.dp))
        Button(onClick = { submit() }, enabled = !busy && value.isNotBlank(), modifier = Modifier.fillMaxWidth().height(48.dp)) {
            if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Text(button)
        }
        if (extra != null) {
            Spacer(Modifier.height(8.dp))
            extra()
        }
    }
}

/** Telegram-style login: scan the code in the phone's Telegram (Settings > Devices > Link Desktop Device). */
@Composable
private fun QrLoginScreen(link: String?, error: String?, onRetry: () -> Unit, onPhone: () -> Unit) {
    CenterColumn {
        Text("Вход по QR-коду", style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(20.dp))
        Box(
            Modifier.size(260.dp).clip(RoundedCornerShape(20.dp)).background(Color.White).padding(14.dp),
            contentAlignment = Alignment.Center,
        ) {
            when {
                error != null -> Text(error, color = Color(0xFFB3261E), textAlign = TextAlign.Center)
                link == null -> CircularProgressIndicator(color = Color(0xFF4C2C8F))
                else -> QrCode(link, Modifier.fillMaxSize())
            }
        }
        Spacer(Modifier.height(20.dp))
        Text(
            "1. Открой Telegram на телефоне\n2. Настройки → Устройства → Подключить устройство\n3. Наведи камеру на код",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            lineHeight = 22.sp,
        )
        Spacer(Modifier.height(16.dp))
        if (error != null) {
            Button(onClick = onRetry) { Text("Повторить") }
            Spacer(Modifier.height(8.dp))
        }
        TextButton(onClick = onPhone) { Text("Войти по номеру телефона") }
    }
}

/** Draws [text] as a QR code. The link changes every ~30 s; TDLib sends the new one by itself. */
@Composable
private fun QrCode(text: String, modifier: Modifier) {
    val matrix = remember(text) {
        QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 0))
    }
    Canvas(modifier) {
        val n = matrix.width
        val cell = size.minDimension / n
        val offset = (size.minDimension - cell * n) / 2
        for (y in 0 until n) for (x in 0 until n) {
            if (matrix.get(x, y)) drawRect(
                Color(0xFF141218),
                topLeft = Offset(offset + x * cell, offset + y * cell),
                size = Size(cell + 0.5f, cell + 0.5f),
            )
        }
    }
}

private fun humanError(msg: String): String = when {
    "PHONE_NUMBER_INVALID" in msg -> "Неверный номер. Пиши с кодом страны: +7…"
    "PHONE_CODE_INVALID" in msg -> "Код неверный"
    "PHONE_CODE_EXPIRED" in msg -> "Код устарел, начни заново"
    "PASSWORD_HASH_INVALID" in msg -> "Пароль неверный"
    "FLOOD" in msg -> "Слишком много попыток, подожди немного"
    else -> msg
}

@Composable
fun ApiKeysScreen() {
    var id by remember { mutableStateOf("") }
    var hash by remember { mutableStateOf("") }
    CenterColumn {
        Text("Ключи Telegram API", style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(8.dp))
        Text(
            "В этой сборке нет ключей. Возьми api_id и api_hash на my.telegram.org.",
            textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(16.dp))
        OutlinedTextField(id, { id = it.filter(Char::isDigit) }, label = { Text("api_id") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(hash, { hash = it.trim() }, label = { Text("api_hash") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(16.dp))
        Button(
            onClick = { ApiConfig.save(id.toInt(), hash) },
            enabled = id.toIntOrNull() != null && hash.length >= 16,
            modifier = Modifier.fillMaxWidth().height(48.dp),
        ) { Text("Сохранить") }
    }
}

@Composable
fun AuthScreen(state: TdApi.AuthorizationState?) {
    // QR by default; the phone number form is one click away.
    var byPhone by remember { mutableStateOf(false) }
    var qrError by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    fun requestQr() {
        scope.launch {
            try {
                qrError = null
                Td.send(TdApi.RequestQrCodeAuthentication(LongArray(0)))
            } catch (e: TdException) {
                qrError = humanError(e.error.message)
            }
        }
    }

    if (!byPhone && (state is TdApi.AuthorizationStateWaitPhoneNumber || state is TdApi.AuthorizationStateWaitOtherDeviceConfirmation)) {
        LaunchedEffect(state is TdApi.AuthorizationStateWaitPhoneNumber) {
            if (state is TdApi.AuthorizationStateWaitPhoneNumber) requestQr()
        }
        QrLoginScreen(
            link = (state as? TdApi.AuthorizationStateWaitOtherDeviceConfirmation)?.link,
            error = qrError,
            onRetry = { requestQr() },
            onPhone = { byPhone = true },
        )
        return
    }

    when (state) {
        null, is TdApi.AuthorizationStateWaitTdlibParameters -> LoadingScreen("Запуск Telegram…")
        is TdApi.AuthorizationStateWaitPhoneNumber, is TdApi.AuthorizationStateWaitOtherDeviceConfirmation -> AuthForm(
            title = "Вход в Telegram",
            hint = "Номер телефона, на котором твои группы с музыкой",
            label = "Телефон, например +77001234567",
            button = "Дальше",
            extra = { TextButton(onClick = { byPhone = false }) { Text("Войти по QR-коду") } },
        ) { Td.send(TdApi.SetAuthenticationPhoneNumber(it, TdApi.PhoneNumberAuthenticationSettings())) }
        is TdApi.AuthorizationStateWaitCode -> AuthForm(
            title = "Код",
            hint = "Telegram прислал код в приложение на телефоне (чат «Telegram»)",
            label = "Код",
            button = "Войти",
        ) { Td.send(TdApi.CheckAuthenticationCode(it)) }
        is TdApi.AuthorizationStateWaitPassword -> AuthForm(
            title = "Облачный пароль",
            hint = state.passwordHint.takeIf { it.isNotBlank() }?.let { "Подсказка: $it" } ?: "Включена двухэтапная проверка",
            label = "Пароль",
            button = "Войти",
            password = true,
        ) { Td.send(TdApi.CheckAuthenticationPassword(it)) }
        is TdApi.AuthorizationStateLoggingOut, is TdApi.AuthorizationStateClosing, is TdApi.AuthorizationStateClosed ->
            LoadingScreen("Выход…")
        else -> CenterColumn {
            Text("Этот шаг входа в бете для ПК пока не поддерживается", textAlign = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            Text(state.javaClass.simpleName, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(16.dp))
            OutlinedButton(onClick = { Td.sendAsync(TdApi.LogOut()) }) { Text("Начать заново") }
        }
    }
}

/** Shown while the access channel decides whether this account may use the app. */
@Composable
fun AccessScreen(state: Access.State) {
    val scope = rememberCoroutineScope()
    LaunchedEffect(state) {
        // Waiting for the admin: look again every 20 seconds.
        if (state == Access.State.Pending) while (true) {
            delay(20_000)
            Access.check(force = true)
        }
    }
    when (state) {
        Access.State.Checking -> LoadingScreen("Проверяю доступ…")
        Access.State.Allowed -> {}
        Access.State.Pending -> CenterColumn {
            Text("Запрос отправлен", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(8.dp))
            Text("Как только админ одобрит, плеер откроется сам.", textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(16.dp))
            OutlinedButton(onClick = { scope.launch { Access.check(force = true) } }) { Text("Проверить ещё раз") }
        }
        Access.State.Denied -> CenterColumn {
            Text("Доступа нет", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(8.dp))
            Text("Админ не пустил этот аккаунт.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(16.dp))
            Row {
                OutlinedButton(onClick = { scope.launch { Access.check(force = true, resendRequest = true) } }) { Text("Попросить снова") }
                Spacer(Modifier.width(8.dp))
                TextButton(onClick = { Td.sendAsync(TdApi.LogOut()) }) { Text("Выйти") }
            }
        }
        is Access.State.Failed -> CenterColumn {
            Text(state.message, textAlign = TextAlign.Center)
            Spacer(Modifier.height(16.dp))
            OutlinedButton(onClick = { scope.launch { Access.check(force = true) } }) { Text("Повторить") }
        }
    }
}
