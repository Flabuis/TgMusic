package com.flabuis.tgmusic.desktop.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import kotlin.math.roundToInt
import com.flabuis.tgmusic.desktop.Hotkeys
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flabuis.tgmusic.desktop.Access
import com.flabuis.tgmusic.desktop.BuildInfo
import com.flabuis.tgmusic.desktop.Channel
import com.flabuis.tgmusic.desktop.Images
import com.flabuis.tgmusic.desktop.Library
import com.flabuis.tgmusic.desktop.LyricsState
import com.flabuis.tgmusic.desktop.Lyrics
import com.flabuis.tgmusic.desktop.Player
import com.flabuis.tgmusic.desktop.MinecraftBridge
import com.flabuis.tgmusic.desktop.RepeatMode
import com.flabuis.tgmusic.desktop.Store
import com.flabuis.tgmusic.desktop.Td
import com.flabuis.tgmusic.desktop.Track
import com.flabuis.tgmusic.desktop.Updater
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.drinkless.tdlib.TdApi

private val uiStore = Store("ui")

@Composable
fun MainScreen() {
    val channels by Library.selected.collectAsState()
    var current by remember { mutableStateOf(uiStore.getLong("chat").takeIf { it != 0L }) }
    var showPicker by remember { mutableStateOf(false) }
    var showLyrics by remember { mutableStateOf(uiStore.getBoolean("lyrics", true)) }
    val player by Player.state.collectAsState()

    LaunchedEffect(Unit) { Library.refreshTitles() }
    LaunchedEffect(channels) {
        if (channels.isEmpty()) showPicker = true
        else if (channels.none { it.id == current }) current = channels.first().id
    }

    // Background tinted with the color of the playing cover.
    // The big cover often can't be fetched (external album art), so fall back to the small one,
    // and show the tiny preview right away: the live background takes its colors from this.
    val cover by produceState<ImageBitmap?>(null, player.track?.mediaId) {
        val t = player.track ?: run { value = null; return@produceState }
        // Never keep the previous song's cover: start from this song's preview (or nothing).
        value = t.mini?.let { Images.decode(it) }
        // An external album cover can hang in TDLib forever: don't wait for it more than a few seconds.
        val full = t.coverLarge?.let { withTimeoutOrNull(6000) { Images.load(it) } }
            ?: t.coverSmall?.takeIf { it != t.coverLarge }?.let { withTimeoutOrNull(6000) { Images.load(it) } }
        if (full != null) value = full
    }
    val tint = remember(cover) { cover?.let { Images.averageColor(it) } ?: Color(0xFF2A2140) }
    val animTint by animateColorAsState(tint, tween(900))
    val live by LiveSettings.enabled.collectAsState()

    Box(
        Modifier.fillMaxSize().background(
            Brush.verticalGradient(listOf(animTint.copy(alpha = 0.55f).compositeOver(Color(0xFF141218)), Color(0xFF0E0D11)))
        )
    ) {
        if (live) {
            DriveLiveClock(player.playing)
            val palette = rememberCoverPalette(cover, fallback = listOf(Color(0xFF4C2C8F), Color(0xFF1E3A8A)))
            LiveBackground(palette, intensity = 0.8f)
            // Lists and lyrics sit right on top of it: keep the text readable.
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.38f)))
        }
        Column(Modifier.fillMaxSize()) {
            Announcements()
            Row(Modifier.weight(1f).fillMaxWidth()) {
                Sidebar(
                    channels = channels,
                    current = current,
                    onSelect = { current = it; uiStore.put("chat", it) },
                    onPick = { showPicker = true },
                )
                val chat = channels.firstOrNull { it.id == current }
                // Switching chats: the new list slides up and settles with a small bounce.
                AnimatedContent(
                    targetState = chat,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    contentKey = { it?.id },
                    transitionSpec = {
                        (fadeIn(Springs.effects()) + slideInVertically(Springs.spatial()) { it / 12 } +
                            scaleIn(Springs.spatial(), initialScale = 0.97f))
                            .togetherWith(fadeOut(Springs.fastEffects()) + scaleOut(Springs.fastSpatial(), targetScale = 0.98f))
                    },
                    label = "chat",
                ) { c ->
                    if (c != null) TrackList(c) else EmptyHint { showPicker = true }
                }
                AnimatedVisibility(
                    visible = showLyrics,
                    enter = expandHorizontally(Springs.spatial(), expandFrom = Alignment.Start) + fadeIn(Springs.effects()),
                    exit = shrinkHorizontally(Springs.spatial(), shrinkTowards = Alignment.Start) + fadeOut(Springs.fastEffects()),
                ) {
                    LyricsPanel(Modifier.width(360.dp).fillMaxHeight())
                }
            }
            PlayerBar(
                cover = cover,
                lyricsShown = showLyrics,
                onLyrics = { showLyrics = !showLyrics; uiStore.put("lyrics", showLyrics) },
            )
        }
    }

    if (showPicker) ChatPicker(onDismiss = { showPicker = false })
}

private fun Color.compositeOver(bg: Color): Color {
    val a = alpha
    return Color(red * a + bg.red * (1 - a), green * a + bg.green * (1 - a), blue * a + bg.blue * (1 - a))
}

@Composable
private fun Announcements() {
    val list by Access.announcements.collectAsState()
    val a = list.firstOrNull() ?: return
    Surface(color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(a.text, Modifier.weight(1f), color = MaterialTheme.colorScheme.onPrimaryContainer)
            IconButton(onClick = { Access.markSeen(a.id) }) {
                Icon(AppIcons.Close, "Закрыть", tint = MaterialTheme.colorScheme.onPrimaryContainer)
            }
        }
    }
}

@Composable
private fun EmptyHint(onPick: () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Выбери группы с музыкой", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(12.dp))
            FilledTonalButton(onClick = onPick) { Text("Выбрать чаты") }
        }
    }
}

// ---------------- sidebar ----------------

@Composable
private fun Sidebar(channels: List<Channel>, current: Long?, onSelect: (Long) -> Unit, onPick: () -> Unit) {
    var confirmLogout by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    Column(
        Modifier.width(250.dp).fillMaxHeight().background(Color.Black.copy(alpha = 0.25f)).padding(vertical = 12.dp)
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(AppIcons.Note, null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(8.dp))
            Text("TgMusic", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(8.dp))
            Surface(shape = RoundedCornerShape(6.dp), color = MaterialTheme.colorScheme.tertiaryContainer) {
                Text("бета", Modifier.padding(horizontal = 6.dp, vertical = 1.dp), fontSize = 11.sp)
            }
        }
        Spacer(Modifier.height(12.dp))
        LazyColumn(Modifier.weight(1f)) {
            items(channels, key = { it.id }) { ch ->
                val selected = ch.id == current
                val bg by animateColorAsState(
                    if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent, Springs.effects(),
                )
                // the selected chat gets rounder, like the phone's expressive buttons
                val corner by animateDpAsState(if (selected) 20.dp else 12.dp, Springs.fastSpatial())
                Row(
                    Modifier.animateItem(placementSpec = Springs.spatial())
                        .fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp)
                        .clip(RoundedCornerShape(corner))
                        .background(bg)
                        .bouncyClickable { onSelect(ch.id) }
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ChatAvatar(ch, 36.dp)
                    Spacer(Modifier.width(10.dp))
                    Text(ch.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        HorizontalDivider(Modifier.padding(vertical = 8.dp), color = Color.White.copy(alpha = 0.08f))
        TextButton(onClick = onPick, modifier = Modifier.padding(horizontal = 8.dp)) {
            Icon(AppIcons.Edit, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Выбрать чаты")
        }
        TextButton(onClick = { showSettings = true }, modifier = Modifier.padding(horizontal = 8.dp)) {
            Icon(AppIcons.Tune, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Настройки")
        }
        TextButton(onClick = { confirmLogout = true }, modifier = Modifier.padding(horizontal = 8.dp)) {
            Icon(AppIcons.Logout, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Выйти")
        }
        val upd by Updater.state.collectAsState()
        Row(Modifier.padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "v${BuildInfo.VERSION}" + when (upd) {
                    Updater.State.Checking -> " · проверяю…"
                    Updater.State.UpToDate -> " · последняя"
                    else -> ""
                },
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                fontSize = 11.sp,
                modifier = Modifier.weight(1f),
            )
            if (Updater.supported) Text(
                "Обновления",
                color = MaterialTheme.colorScheme.primary,
                fontSize = 11.sp,
                modifier = Modifier.clip(RoundedCornerShape(4.dp)).clickable { Updater.checkNow() }.padding(4.dp),
            )
        }
    }
    if (showSettings) SettingsDialog { showSettings = false }
    if (confirmLogout) AlertDialog(
        onDismissRequest = { confirmLogout = false },
        title = { Text("Выйти из аккаунта?") },
        text = { Text("На телефоне ничего не изменится, выйдет только этот компьютер.") },
        confirmButton = { TextButton(onClick = { confirmLogout = false; Td.sendAsync(TdApi.LogOut()) }) { Text("Выйти") } },
        dismissButton = { TextButton(onClick = { confirmLogout = false }) { Text("Отмена") } },
    )
}

@Composable
private fun ChatAvatar(ch: Channel, size: Dp) {
    val img by produceState<ImageBitmap?>(null, ch.id) {
        val photo = Library.chatPhoto(ch.id)
        value = photo?.small?.id?.let { Images.load(it) } ?: photo?.minithumbnail?.data?.let { Images.decode(it) }
    }
    val bmp = img
    if (bmp != null) {
        Image(bmp, null, Modifier.size(size).clip(CircleShape), contentScale = ContentScale.Crop)
    } else {
        Box(
            Modifier.size(size).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Text(ch.title.take(1).uppercase(), color = MaterialTheme.colorScheme.onPrimaryContainer, fontWeight = FontWeight.Bold)
        }
    }
}

// ---------------- track list ----------------

@Composable
private fun TrackList(chat: Channel) {
    var tracks by remember(chat.id) { mutableStateOf(Library.cachedTracks(chat.id)) }
    var error by remember(chat.id) { mutableStateOf<String?>(null) }
    var reload by remember(chat.id) { mutableStateOf(0) }
    var query by remember(chat.id) { mutableStateOf("") }
    val player by Player.state.collectAsState()

    LaunchedEffect(chat.id, reload) {
        error = null
        try {
            tracks = Library.loadTracks(chat.id, force = reload > 0)
        } catch (e: Exception) {
            error = e.message
        }
    }

    val all = tracks
    val shown = remember(all, query) {
        if (query.isBlank()) all.orEmpty()
        else all.orEmpty().filter { it.title.contains(query, true) || it.artist.contains(query, true) }
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        Row(Modifier.padding(top = 20.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            ChatAvatar(chat, 64.dp)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(chat.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    all?.let { "${it.size} ${plural(it.size)}" } ?: "Загрузка…",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            val playSource = remember { MutableInteractionSource() }
            FilledIconButton(
                onClick = { if (shown.isNotEmpty()) Player.playList(shown, 0) },
                modifier = Modifier.size(48.dp).pressBounce(playSource, 0.85f, 1.06f),
                interactionSource = playSource,
            ) { Icon(AppIcons.Play, "Слушать") }
            Spacer(Modifier.width(8.dp))
            IconButton(onClick = {
                if (shown.isNotEmpty()) {
                    if (!player.shuffle) Player.toggleShuffle()
                    Player.playList(shown, shown.indices.random())
                }
            }) { Icon(AppIcons.Shuffle, "Перемешать") }
            IconButton(onClick = { reload++ }) { Icon(AppIcons.Refresh, "Обновить") }
        }
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Поиск в этом чате") },
            leadingIcon = { Icon(AppIcons.Search, null) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
        )
        Spacer(Modifier.height(8.dp))
        when {
            error != null -> Text("Не загрузилось: $error", color = MaterialTheme.colorScheme.error)
            all == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            shown.isEmpty() -> Text("Ничего нет", color = MaterialTheme.colorScheme.onSurfaceVariant)
            else -> LazyColumn(Modifier.fillMaxSize()) {
                itemsIndexed(shown, key = { _, t -> t.mediaId }) { i, t ->
                    Box(Modifier.animateItem(fadeInSpec = Springs.effects(), placementSpec = Springs.spatial(), fadeOutSpec = Springs.fastEffects())) {
                        TrackRow(t, playing = t.mediaId == player.mediaId) { Player.playList(shown, i) }
                    }
                }
            }
        }
    }
}

private fun plural(n: Int): String {
    val m10 = n % 10
    val m100 = n % 100
    return when {
        m10 == 1 && m100 != 11 -> "трек"
        m10 in 2..4 && m100 !in 12..14 -> "трека"
        else -> "треков"
    }
}

@Composable
private fun TrackRow(t: Track, playing: Boolean, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val bg by animateColorAsState(
        when {
            playing -> MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
            hovered -> Color.White.copy(alpha = 0.05f)
            else -> Color.Transparent
        },
        Springs.effects(),
    )
    val corner by animateDpAsState(if (playing) 18.dp else 10.dp, Springs.fastSpatial())
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(corner))
            .background(bg)
            .bouncyClickable(source, pressed = 0.97f, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TrackCover(t, 44.dp, large = false)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                t.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = if (playing) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                fontWeight = if (playing) FontWeight.SemiBold else FontWeight.Normal,
            )
            Text(t.artist, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
        }
        if (t.duration > 0) Text(formatTime(t.duration * 1000L), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
    }
}

@Composable
fun TrackCover(t: Track?, size: Dp, large: Boolean, preloaded: ImageBitmap? = null) {
    val fileId = if (large) t?.coverLarge else t?.coverSmall ?: t?.coverLarge
    val img by produceState(preloaded ?: fileId?.let { Images.peek(it) }, fileId, preloaded) {
        if (preloaded != null) { value = preloaded; return@produceState }
        // reset on every change, so a cover from the previous track never sticks
        value = fileId?.let { Images.peek(it) } ?: t?.mini?.let { Images.decode(it) }
        fileId?.let { id -> withTimeoutOrNull(8000) { Images.load(id) }?.let { value = it } }
    }
    val shape = RoundedCornerShape(if (large) 12.dp else 8.dp)
    val bmp = img
    if (bmp != null) {
        Image(bmp, null, Modifier.size(size).clip(shape), contentScale = ContentScale.Crop)
    } else {
        Box(Modifier.size(size).clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHighest), contentAlignment = Alignment.Center) {
            Icon(AppIcons.Note, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(size / 2))
        }
    }
}

// ---------------- player bar ----------------

@Composable
private fun PlayerBar(cover: ImageBitmap?, lyricsShown: Boolean, onLyrics: () -> Unit) {
    val s by Player.state.collectAsState()
    val t = s.track
    var dragging by remember { mutableStateOf<Float?>(null) }

    Surface(color = Color.Black.copy(alpha = 0.45f), modifier = Modifier.fillMaxWidth().height(92.dp)) {
        Row(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            // left: what's playing
            // New track: the old one drops away, the new one pops up with a bounce.
            AnimatedContent(
                targetState = t,
                modifier = Modifier.width(300.dp),
                contentKey = { it?.mediaId },
                contentAlignment = Alignment.CenterStart,
                transitionSpec = {
                    (fadeIn(Springs.effects()) + slideInVertically(Springs.fastSpatial()) { it / 2 } +
                        scaleIn(Springs.bouncy(), initialScale = 0.85f))
                        .togetherWith(fadeOut(Springs.fastEffects()) + slideOutVertically(Springs.fastSpatial()) { -it / 3 })
                },
                label = "nowPlaying",
            ) { tr ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TrackCover(tr, 60.dp, large = true, preloaded = cover.takeIf { tr?.mediaId == t?.mediaId })
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(tr?.title ?: "Ничего не играет", maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                        Text(
                            s.error ?: tr?.artist ?: "",
                            maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = 13.sp,
                            color = if (s.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            // center: controls + seek
            Column(Modifier.weight(1f).padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ToggleIcon(AppIcons.Shuffle, "Перемешать", s.shuffle) { Player.toggleShuffle() }
                    BouncyIcon(AppIcons.Previous, "Назад") { Player.previous() }
                    PlayPauseButton(playing = s.playing, loading = s.loading) { Player.toggle() }
                    BouncyIcon(AppIcons.Next, "Дальше") { Player.next() }
                    ToggleIcon(
                        if (s.repeat == RepeatMode.ONE) AppIcons.RepeatOne else AppIcons.Repeat,
                        "Повтор", s.repeat != RepeatMode.OFF,
                    ) { Player.cycleRepeat() }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val dur = s.durationMs.coerceAtLeast(1)
                    val pos = dragging?.let { (it * dur).toLong() } ?: s.positionMs
                    Text(formatTime(pos), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (s.loading) {
                        LinearProgressIndicator(
                            progress = { s.downloadProgress },
                            modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
                        )
                    } else {
                        Slider(
                            value = dragging ?: (s.positionMs.toFloat() / dur).coerceIn(0f, 1f),
                            onValueChange = { dragging = it },
                            onValueChangeFinished = {
                                dragging?.let { Player.seek((it * dur).toLong()) }
                                dragging = null
                            },
                            enabled = t != null,
                            modifier = Modifier.weight(1f).padding(horizontal = 8.dp).height(24.dp),
                        )
                    }
                    Text(formatTime(s.durationMs), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            // right: lyrics + volume
            Row(Modifier.width(260.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.End) {
                LiveMenu()
                ToggleIcon(AppIcons.Lyrics, "Текст", lyricsShown, onLyrics)
                Spacer(Modifier.width(8.dp))
                Icon(AppIcons.Volume, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                Slider(
                    value = s.volume,
                    onValueChange = { Player.setVolume(it) },
                    modifier = Modifier.width(140.dp).padding(start = 8.dp),
                    colors = SliderDefaults.colors(),
                )
            }
        }
    }
}

/** Live background: on/off, style and brightness. */
@Composable
private fun LiveMenu() {
    val on by LiveSettings.enabled.collectAsState()
    val style by LiveSettings.style.collectAsState()
    val brightness by LiveSettings.brightness.collectAsState()
    var open by remember { mutableStateOf(false) }
    Box {
        ToggleIcon(AppIcons.Wallpaper, "Живой фон", on) { open = true }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            Row(
                Modifier.width(260.dp).clickable { LiveSettings.setEnabled(!on) }.padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Живой фон", Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                Switch(checked = on, onCheckedChange = { LiveSettings.setEnabled(it) })
            }
            if (on) {
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                LiveStyle.entries.forEach { s ->
                    DropdownMenuItem(
                        text = { Text(s.title) },
                        onClick = { LiveSettings.setStyle(s) },
                        leadingIcon = { RadioButton(selected = s == style, onClick = { LiveSettings.setStyle(s) }) },
                    )
                }
                Column(Modifier.width(260.dp).padding(horizontal = 16.dp, vertical = 4.dp)) {
                    Text("Яркость", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Slider(value = brightness, onValueChange = { LiveSettings.setBrightness(it) }, valueRange = 0.3f..1.8f)
                }
            }
        }
    }
}

@Composable
private fun ToggleIcon(icon: ImageVector, desc: String, on: Boolean, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val tint by animateColorAsState(
        if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant, Springs.effects(),
    )
    // a little jump every time it's switched
    val jump = remember { Animatable(1f) }
    var first by remember { mutableStateOf(true) }
    LaunchedEffect(on) {
        if (first) { first = false; return@LaunchedEffect }
        jump.snapTo(0.75f)
        jump.animateTo(1f, Springs.bouncy())
    }
    IconButton(
        onClick = onClick,
        interactionSource = source,
        modifier = Modifier.pressBounce(source, 0.85f, 1.08f).graphicsLayer { scaleX = jump.value; scaleY = jump.value },
        colors = IconButtonDefaults.iconButtonColors(contentColor = tint),
    ) { Icon(icon, desc) }
}

@Composable
private fun BouncyIcon(icon: ImageVector, desc: String, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    IconButton(onClick = onClick, interactionSource = source, modifier = Modifier.pressBounce(source, 0.8f, 1.08f)) {
        Icon(icon, desc)
    }
}

/**
 * Play / pause like on the phone: round while paused, a rounded square while playing,
 * the icon swaps with a spin-and-pop, and the whole button squishes on press.
 */
@Composable
private fun PlayPauseButton(playing: Boolean, loading: Boolean, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val corner by animateDpAsState(if (playing) 14.dp else 25.dp, Springs.fastSpatial())
    val width by animateDpAsState(if (playing) 58.dp else 50.dp, Springs.fastSpatial())
    FilledIconButton(
        onClick = onClick,
        interactionSource = source,
        shape = RoundedCornerShape(corner),
        modifier = Modifier.size(width = width, height = 50.dp).pressBounce(source, 0.86f, 1.05f),
    ) {
        AnimatedContent(
            targetState = if (loading) 2 else if (playing) 1 else 0,
            transitionSpec = {
                (scaleIn(Springs.bouncy(), initialScale = 0.4f) + fadeIn(Springs.fastEffects()))
                    .togetherWith(scaleOut(Springs.fastSpatial(), targetScale = 0.4f) + fadeOut(Springs.fastEffects()))
            },
            label = "playIcon",
        ) { st ->
            when (st) {
                2 -> CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                1 -> Icon(AppIcons.Pause, "Пауза")
                else -> Icon(AppIcons.Play, "Играть")
            }
        }
    }
}

// ---------------- lyrics ----------------

@Composable
private fun LyricsPanel(modifier: Modifier) {
    val lyrics by Lyrics.state.collectAsState()
    val player by Player.state.collectAsState()
    val state = if (lyrics.mediaId == player.mediaId) lyrics.state else LyricsState.Loading
    Box(modifier.background(Color.Black.copy(alpha = 0.2f)).padding(16.dp)) {
        when (state) {
            LyricsState.None -> Hint("Включи трек, тут будет текст")
            LyricsState.Loading -> if (player.track == null) Hint("Включи трек, тут будет текст")
                                   else Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            LyricsState.NotFound -> Hint("Текста для этой песни не нашлось")
            is LyricsState.Ready -> {
                val synced = state.synced
                if (synced != null) SyncedLyrics(synced, player.positionMs)
                else LazyColumn { item { Text(state.plain.orEmpty(), lineHeight = 26.sp, fontSize = 17.sp) } }
            }
        }
    }
}

@Composable
private fun Hint(text: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private const val LYRIC_GROW = 1.14f

@Composable
private fun SyncedLyrics(lines: List<com.flabuis.tgmusic.desktop.LyricLine>, positionMs: Long) {
    val list = rememberLazyListState()
    val current = lines.indexOfLast { it.timeMs <= positionMs + 250 }
    val scope = rememberCoroutineScope()
    LaunchedEffect(current) {
        if (current >= 0) list.animateScrollToItem((current - 3).coerceAtLeast(0))
    }
    LazyColumn(state = list, modifier = Modifier.fillMaxSize()) {
        itemsIndexed(lines) { i, line ->
            val active = i == current
            val color by animateColorAsState(
                if (active) Color.White else Color.White.copy(alpha = if (i < current) 0.35f else 0.5f), Springs.slowEffects()
            )
            // the sung line grows with a soft bounce instead of jumping to a bigger font
            val grow by animateFloatAsState(if (active) LYRIC_GROW else 1f, Springs.bouncy())
            Text(
                line.text.ifBlank { "♪" },
                color = color,
                fontSize = 19.sp,
                fontWeight = FontWeight.Bold,
                lineHeight = 28.sp,
                // Lines wrap at width / LYRIC_GROW, so the enlarged sung line still fits the panel
                // (scaling doesn't re-wrap text, it just stretches it past the edge).
                modifier = Modifier.fillMaxWidth(1f / LYRIC_GROW)
                    .graphicsLayer {
                        scaleX = grow; scaleY = grow
                        transformOrigin = TransformOrigin(0f, 0.5f)
                    }
                    .clip(RoundedCornerShape(8.dp))
                    .bouncyClickable(pressed = 0.97f) { scope.launch { Player.seek(line.timeMs) } }
                    .padding(vertical = 8.dp, horizontal = 4.dp),
            )
        }
    }
}

// ---------------- chat picker ----------------

@Composable
private fun ChatPicker(onDismiss: () -> Unit) {
    val selected by Library.selected.collectAsState()
    var all by remember { mutableStateOf<List<Channel>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var picked by remember { mutableStateOf(selected.map { it.id }.toSet()) }
    LaunchedEffect(Unit) {
        try {
            all = Library.loadMyChannels()
        } catch (e: Exception) {
            error = e.message
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Группы с музыкой") },
        text = {
            Box(Modifier.width(420.dp).height(420.dp)) {
                val list = all
                when {
                    error != null -> Text("Не загрузилось: $error", color = MaterialTheme.colorScheme.error)
                    list == null -> Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator()
                        Spacer(Modifier.height(12.dp))
                        Text("Ищу чаты, где ты админ…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    list.isEmpty() -> Text("Не нашёл групп и каналов, где ты владелец или админ")
                    else -> LazyColumn {
                        items(list, key = { it.id }) { ch ->
                            Row(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                                    .clickable { picked = if (ch.id in picked) picked - ch.id else picked + ch.id }
                                    .padding(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(ch.id in picked, onCheckedChange = null)
                                Spacer(Modifier.width(8.dp))
                                ChatAvatar(ch, 32.dp)
                                Spacer(Modifier.width(10.dp))
                                Column {
                                    Text(ch.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        (if (ch.isGroup) "группа" else "канал") + if (ch.isOwner) " · владелец" else " · админ",
                                        fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val list = all.orEmpty()
                    // keep picked chats that didn't load this time (e.g. no admin rights check yet)
                    val kept = selected.filter { it.id in picked && list.none { l -> l.id == it.id } }
                    Library.setSelected(list.filter { it.id in picked } + kept)
                    onDismiss()
                },
                enabled = all != null,
            ) { Text("Готово") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } },
    )
}


// ---------------- settings ----------------

@Composable
private fun SettingsDialog(onDismiss: () -> Unit) {
    val crossfade by Player.crossfadeSec.collectAsState()
    val hotkeys by Hotkeys.enabled.collectAsState()
    val minecraft by MinecraftBridge.enabled.collectAsState()
    val games by MinecraftBridge.clients.collectAsState()
    val mcMode by MinecraftBridge.mode.collectAsState()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Настройки") },
        text = {
            Column(Modifier.width(420.dp)) {
                Text("Кроссфейд", fontWeight = FontWeight.SemiBold)
                Text(
                    if (crossfade == 0) "Выключен: треки идут друг за другом"
                    else "Конец трека плавно перетекает в следующий за $crossfade сек",
                    fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Slider(
                    value = crossfade.toFloat(),
                    onValueChange = { Player.setCrossfade(it.roundToInt()) },
                    valueRange = 0f..12f,
                    steps = 11,
                )
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Текст в Minecraft", fontWeight = FontWeight.SemiBold)
                        Text(
                            when {
                                !minecraft -> "Выключено: мод TgMusic Lyrics не подключится"
                                games > 0 -> "Майн подключён: текст и мини-плеер работают"
                                else -> "Ждёт мод TgMusic Lyrics, запусти майн"
                            },
                            fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = minecraft, onCheckedChange = { MinecraftBridge.setEnabled(it) })
                }
                if (minecraft) {
                    val modes = listOf(
                        "screen" to "На экране — строчки влетают над прицелом",
                        "world" to "3D в мире — висят перед тобой, как таблички",
                    )
                    for ((value, label) in modes) Row(
                        Modifier.fillMaxWidth().clickable { MinecraftBridge.setMode(value) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = mcMode == value, onClick = { MinecraftBridge.setMode(value) })
                        Text(label, fontSize = 13.sp)
                    }
                    if (mcMode == "hidden") Text("Сейчас текст спрятан клавишей J в игре", fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Горячие клавиши везде", fontWeight = FontWeight.SemiBold)
                        Text("Работают, даже когда окно свёрнуто", fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = hotkeys, onCheckedChange = { Hotkeys.setEnabled(it) })
                }
                Spacer(Modifier.height(8.dp))
                val keys = listOf(
                    "Медиаклавиши ⏯ ⏭ ⏮" to "пауза, следующий, предыдущий",
                    "Ctrl + Alt + Пробел" to "пауза / играть",
                    "Ctrl + Alt + PgDn" to "следующий трек",
                    "Ctrl + Alt + PgUp" to "предыдущий трек",
                    "Пробел (в окне)" to "пауза / играть",
                )
                for ((k, v) in keys) Row(Modifier.padding(vertical = 2.dp)) {
                    Text(k, Modifier.width(190.dp), fontSize = 13.sp,
                        color = if (hotkeys || k.startsWith("Пробел")) MaterialTheme.colorScheme.onSurface
                        else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f))
                    Text(v, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Готово") } },
    )
}
