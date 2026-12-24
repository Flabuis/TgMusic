@file:OptIn(
    ExperimentalMaterial3ExpressiveApi::class,
    ExperimentalMaterial3Api::class,
    ExperimentalSharedTransitionApi::class,
    ExperimentalFoundationApi::class,
)

package com.flabuis.tgmusic.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.SizeTransform
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.graphicsLayer
import com.flabuis.tgmusic.data.BulkDownload
import com.flabuis.tgmusic.data.HomeLayout
import com.flabuis.tgmusic.data.HomeSort
import sh.calvin.reorderable.rememberReorderableLazyGridState
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.unit.DpOffset
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.material3.ripple
import androidx.compose.ui.input.pointer.pointerInput
import com.flabuis.tgmusic.data.Downloads
import com.flabuis.tgmusic.data.Settings
import com.flabuis.tgmusic.data.Updater
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import com.flabuis.tgmusic.anime.AnimeDownloadsScreen
import com.flabuis.tgmusic.anime.AnimeHomeScreen
import com.flabuis.tgmusic.anime.AnimeOfflineScreen
import com.flabuis.tgmusic.anime.AnimePageScreen
import com.flabuis.tgmusic.anime.AnimeResult
import com.flabuis.tgmusic.anime.AnimeVideoScreen
import com.flabuis.tgmusic.anime.BotMessage
import com.flabuis.tgmusic.anime.WatchEntry
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import com.flabuis.tgmusic.data.Channel
import com.flabuis.tgmusic.data.Library
import com.flabuis.tgmusic.data.Track
import com.flabuis.tgmusic.player.MixAnalyzer
import com.flabuis.tgmusic.player.PlayerConnection
import com.flabuis.tgmusic.td.Td
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

private sealed interface Screen {
    data object Home : Screen
    data object Picker : Screen
    data class Playlist(val channel: Channel) : Screen
    data class AddMusic(val channel: Channel) : Screen
    data object NowPlaying : Screen
    data object Settings : Screen
    data object Lyrics : Screen
    data class MixEditor(val pair: MixPair) : Screen
    data object Equalizer : Screen
    data object Stats : Screen
    data object AnimeHome : Screen
    data class AnimePage(val result: AnimeResult, val resume: WatchEntry?) : Screen
    data class AnimeVideo(val title: String, val thumb: Int?, val card: BotMessage?, val resume: WatchEntry?) : Screen
    data object AnimeSaved : Screen
    data class AnimeOffline(val title: String, val episode: Int, val startMs: Long) : Screen
}

@Composable
fun MainApp() {
    var stack by remember { mutableStateOf(listOf<Screen>(Screen.Home)) }
    // which way we're going, so "back" animates in reverse
    var forward by remember { mutableStateOf(true) }
    val current = stack.last()
    val push: (Screen) -> Unit = { forward = true; stack = stack + it }
    val pop: () -> Unit = { if (stack.size > 1) { forward = false; stack = stack.dropLast(1) } }
    BackHandler(enabled = stack.size > 1) { pop() }

    LaunchedEffect(Unit) { Updater.checkInBackground() }

    // Nothing picked yet: go straight to the picker.
    val selected by Library.selected.collectAsState()
    LaunchedEffect(Unit) {
        if (selected.isEmpty()) stack = listOf(Screen.Home, Screen.Picker)
    }

    Column(Modifier.fillMaxSize()) {
        SharedTransitionLayout(Modifier.weight(1f)) {
        AnimatedContent(
            targetState = current,
            transitionSpec = { screenTransition(initialState, targetState, forward) },
            modifier = Modifier.fillMaxSize(),
            label = "screen",
        ) { screen ->
            CompositionLocalProvider(
                LocalSharedScope provides this@SharedTransitionLayout,
                LocalScreenScope provides this@AnimatedContent,
            ) {
            when (screen) {
                Screen.Home -> HomeScreen(
                    onOpen = { push(Screen.Playlist(it)) },
                    onPick = { push(Screen.Picker) },
                    onSettings = { push(Screen.Settings) },
                    onStats = { push(Screen.Stats) },
                )
                Screen.Picker -> PickerScreen(onDone = pop)
                is Screen.Playlist -> PlaylistScreen(screen.channel, onBack = pop, onAdd = { push(Screen.AddMusic(screen.channel)) })
                is Screen.AddMusic -> AddMusicScreen(screen.channel, onBack = pop)
                Screen.NowPlaying -> NowPlayingScreen(
                    onClose = pop,
                    onLyrics = { push(Screen.Lyrics) },
                    onMix = { push(Screen.MixEditor(it)) },
                )
                is Screen.MixEditor -> MixEditorScreen(screen.pair, onBack = pop)
                Screen.Settings -> SettingsScreen(onBack = pop, onOpenAnime = { push(Screen.AnimeHome) }, onOpenEq = { push(Screen.Equalizer) })
                Screen.Equalizer -> EqualizerScreen(onBack = pop)
                Screen.Stats -> StatsScreen(onBack = pop)
                Screen.Lyrics -> LyricsScreen(onClose = pop)
                Screen.AnimeHome -> AnimeHomeScreen(
                    onBack = pop,
                    onOpen = { r, resume -> push(Screen.AnimePage(r, resume)) },
                    onContinue = { e -> push(Screen.AnimeVideo(e.title, e.thumbFileId, null, e)) },
                    onOffline = { title, episode, pos -> push(Screen.AnimeOffline(title, episode, pos)) },
                    onDownloads = { push(Screen.AnimeSaved) },
                )
                is Screen.AnimePage -> AnimePageScreen(
                    result = screen.result,
                    resume = screen.resume,
                    onBack = pop,
                    onWatch = { card, resume -> push(Screen.AnimeVideo(screen.result.title, screen.result.thumbFileId, card, resume)) },
                )
                is Screen.AnimeVideo -> AnimeVideoScreen(screen.title, screen.thumb, screen.card, screen.resume, onBack = pop)
                Screen.AnimeSaved -> AnimeDownloadsScreen(
                    onBack = pop,
                    onPlay = { d, start -> push(Screen.AnimeOffline(d.title, d.episode, start)) },
                )
                is Screen.AnimeOffline -> AnimeOfflineScreen(
                    screen.title, screen.episode, screen.startMs,
                    onBack = pop,
                    // the offline screen gives way to the online one
                    onOnline = { e -> pop(); push(Screen.AnimeVideo(e.title, null, null, e)) },
                )
            }
            }
        }
        }
        if (current != Screen.NowPlaying && current != Screen.Lyrics && current !is Screen.AnimeVideo && current !is Screen.AnimeOffline) {
            MiniPlayer(onOpen = { push(Screen.NowPlaying) })
        }

    }
}

private val screenSpring = spring<Float>(dampingRatio = 0.85f, stiffness = 380f)

/**
 * Screen-to-screen animations.
 * Playlist open/close: the chat avatar flies into the header (shared element) while the
 * home screen sinks back and the playlist rises out of it; closing plays it in reverse.
 * Other screens slide sideways, and "back" slides the other way.
 */
private fun AnimatedContentTransitionScope<Screen>.screenTransition(
    from: Screen,
    to: Screen,
    forward: Boolean,
): ContentTransform {
    val player = setOf(Screen.NowPlaying, Screen.Lyrics)
    return when {
        to in player -> (slideInVertically { it / 3 } + fadeIn()) togetherWith fadeOut()
        from in player -> fadeIn() togetherWith (slideOutVertically { it / 3 } + fadeOut())
        from == Screen.Home && to is Screen.Playlist ->
            (fadeIn(tween(260, delayMillis = 60)) + scaleIn(screenSpring, initialScale = 0.92f)) togetherWith
                (fadeOut(tween(180)) + scaleOut(screenSpring, targetScale = 1.06f))
        from is Screen.Playlist && to == Screen.Home ->
            (fadeIn(tween(260, delayMillis = 40)) + scaleIn(screenSpring, initialScale = 1.06f)) togetherWith
                (fadeOut(tween(180)) + scaleOut(screenSpring, targetScale = 0.92f))
        forward ->
            (slideInHorizontally(spring(dampingRatio = 0.85f, stiffness = 380f)) { it / 4 } + fadeIn(tween(220))) togetherWith
                (slideOutHorizontally(spring(dampingRatio = 0.85f, stiffness = 380f)) { -it / 8 } + fadeOut(tween(160)))
        else ->
            (slideInHorizontally(spring(dampingRatio = 0.85f, stiffness = 380f)) { -it / 8 } + fadeIn(tween(220))) togetherWith
                (slideOutHorizontally(spring(dampingRatio = 0.85f, stiffness = 380f)) { it / 4 } + fadeOut(tween(160)))
    }
}

/** Expressive shapes for playlist avatars, picked per item. */
private val avatarShapes = listOf(
    MaterialShapes.Cookie9Sided,
    MaterialShapes.Clover4Leaf,
    MaterialShapes.Sunny,
    MaterialShapes.SoftBurst,
    MaterialShapes.Cookie6Sided,
    MaterialShapes.Flower,
    MaterialShapes.Pentagon,
    MaterialShapes.Cookie12Sided,
)

@Composable
private fun avatarShape(index: Int): Shape = avatarShapes[Math.floorMod(index, avatarShapes.size)].toShape()

/** Each chat keeps its own shape wherever it's shown, whatever the order. */
@Composable
private fun chatShape(chatId: Long): Shape = avatarShape(chatId.hashCode())

// ---------- Home ----------

@Composable
private fun HomeScreen(onOpen: (Channel) -> Unit, onPick: () -> Unit, onSettings: () -> Unit, onStats: () -> Unit) {
    val channels by Library.selected.collectAsState()
    LaunchedEffect(Unit) { Library.refreshTitles() }
    var menu by remember { mutableStateOf(false) }
    var viewMenu by remember { mutableStateOf(false) }
    val layout by Settings.homeLayout.collectAsState()
    val sort by Settings.homeSort.collectAsState()
    val savedOrder by Library.chatOrder.collectAsState()
    val haptic = LocalHapticFeedback.current

    // Order shown right now; changes live while a playlist is being dragged.
    var order by remember(channels, sort, savedOrder) { mutableStateOf(Library.ordered(channels, sort, savedOrder)) }
    var moved by remember { mutableStateOf(false) }
    val onMove: (Any, Any) -> Unit = { fromKey, toKey ->
        val from = order.indexOfFirst { it.id == fromKey }
        val to = order.indexOfFirst { it.id == toKey }
        if (from >= 0 && to >= 0) {
            order = order.toMutableList().apply { add(to, removeAt(from)) }
            moved = true
            haptic.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
        }
    }
    val onDragStopped: () -> Unit = {
        if (moved) {
            moved = false
            // dragging means "my own order" from now on
            Library.saveChatOrder(order.map { it.id })
            if (sort != HomeSort.CUSTOM) Settings.setHomeSort(HomeSort.CUSTOM)
        }
    }

    Column(Modifier.fillMaxSize()) {
        LargeFlexibleTopAppBar(
            title = { Text("TgMusic") },
            // see-through, so the live background shows behind the title
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = Color.Transparent,
                scrolledContainerColor = Color.Transparent,
            ),
            subtitle = {
                Text(if (channels.isEmpty()) "Музыка из твоего Telegram" else "${channels.size} ${playlistsWord(channels.size)}")
            },
            actions = {
                BluetoothButton()
                if (channels.isNotEmpty()) {
                    Box {
                        IconButton(onClick = { viewMenu = true }, shapes = IconButtonDefaults.shapes()) {
                            Icon(if (layout == HomeLayout.GRID) AppIcons.GridView else AppIcons.ViewList, "Вид")
                        }
                        ViewMenu(expanded = viewMenu, layout = layout, sort = sort, onDismiss = { viewMenu = false })
                    }
                }
                IconButton(onClick = onStats, shapes = IconButtonDefaults.shapes()) {
                    Icon(AppIcons.Insights, "Итоги года")
                }
                IconButton(onClick = onSettings, shapes = IconButtonDefaults.shapes()) {
                    Icon(Icons.Default.Settings, "Настройки")
                }
                Box {
                    IconButton(onClick = { menu = true }, shapes = IconButtonDefaults.shapes()) {
                        Icon(Icons.Default.MoreVert, "Меню")
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("Выбрать чаты с музыкой") }, onClick = { menu = false; onPick() })
                        DropdownMenuItem(text = { Text("Выйти из аккаунта") }, onClick = {
                            menu = false
                            PlayerConnection.stop()
                            Library.clear()
                            Td.sendAsync(TdApi.LogOut())
                        })
                    }
                }
            },
        )

        if (channels.isEmpty()) {
            Column(
                Modifier.fillMaxSize().padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier.size(120.dp).clip(MaterialShapes.Cookie9Sided.toShape())
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(AppIcons.Note, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
                }
                Spacer(Modifier.height(20.dp))
                Text("Плейлистов пока нет", style = MaterialTheme.typography.titleLargeEmphasized)
                Spacer(Modifier.height(6.dp))
                Text(
                    "Выбери каналы или группы, где лежит музыка",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(20.dp))
                Button(onClick = onPick, shapes = ButtonDefaults.shapes()) { Text("Выбрать чаты") }
            }
            return@Column
        }

        // Grid <-> list: a soft crossfade with a little zoom.
        AnimatedContent(
            targetState = layout,
            transitionSpec = {
                (fadeIn(tween(220, delayMillis = 60)) + scaleIn(screenSpring, initialScale = 0.96f)) togetherWith
                    fadeOut(tween(150))
            },
            modifier = Modifier.fillMaxSize(),
            label = "homeLayout",
        ) { mode ->
            when (mode) {
                HomeLayout.GRID -> PlaylistGrid(channels, order, onOpen, onMove, onDragStopped)
                HomeLayout.LIST -> PlaylistList(channels, order, onOpen, onMove, onDragStopped)
            }
        }
    }
}

/** "Вид" menu: big tiles or a list, and the order of playlists. */
@Composable
private fun ViewMenu(expanded: Boolean, layout: HomeLayout, sort: HomeSort, onDismiss: () -> Unit) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        Text(
            "Вид",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
        HomeLayout.entries.forEach { l ->
            DropdownMenuItem(
                text = { Text(l.title) },
                leadingIcon = { Icon(if (l == HomeLayout.GRID) AppIcons.GridView else AppIcons.ViewList, null) },
                trailingIcon = { if (l == layout) Icon(AppIcons.Check, null, tint = MaterialTheme.colorScheme.primary) },
                onClick = { Settings.setHomeLayout(l); onDismiss() },
            )
        }
        Text(
            "Порядок",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
        HomeSort.entries.forEach { s ->
            DropdownMenuItem(
                text = { Text(s.title) },
                trailingIcon = { if (s == sort) Icon(AppIcons.Check, null, tint = MaterialTheme.colorScheme.primary) },
                onClick = { Settings.setHomeSort(s); onDismiss() },
            )
        }
        Text(
            "Зажми плейлист и перетащи,\nчтобы поменять порядок",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
    }
}

@Composable
private fun ShuffleAllButton(channels: List<Channel>) {
    val scope = rememberCoroutineScope()
    var shuffling by remember { mutableStateOf(false) }
    Button(
        onClick = {
            shuffling = true
            scope.launch {
                try {
                    val all = channels.flatMap { Library.loadTracks(it.id) }.distinctBy { it.fileId }
                    if (all.isNotEmpty()) PlayerConnection.playQueue(all, all.indices.random(), shuffle = true)
                } catch (_: Exception) {
                } finally {
                    shuffling = false
                }
            }
        },
        enabled = !shuffling,
        shapes = ButtonDefaults.shapes(),
        modifier = Modifier.fillMaxWidth().height(64.dp),
    ) {
        if (shuffling) {
            LoadingIndicator(Modifier.size(32.dp), color = MaterialTheme.colorScheme.onPrimary)
        } else {
            Icon(AppIcons.Shuffle, null)
            Spacer(Modifier.width(10.dp))
            Text("Перемешать всё", style = MaterialTheme.typography.titleMediumEmphasized)
        }
    }
}

/** Big tiles, two per row (the original look). */
@Composable
private fun PlaylistGrid(
    channels: List<Channel>,
    order: List<Channel>,
    onOpen: (Channel) -> Unit,
    onMove: (Any, Any) -> Unit,
    onDragStopped: () -> Unit,
) {
    val gridState = rememberLazyGridState()
    val reorder = rememberReorderableLazyGridState(gridState) { from, to -> onMove(from.key, to.key) }
    val haptic = LocalHapticFeedback.current
    LazyVerticalGrid(
        state = gridState,
        columns = GridCells.Fixed(2),
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(key = "update", span = { GridItemSpan(2) }) { UpdateBanner() }
        item(key = "shuffle", span = { GridItemSpan(2) }) { ShuffleAllButton(channels) }
        items(order.size, key = { order[it].id }) { i ->
            val ch = order[i]
            ReorderableItem(reorder, key = ch.id) { dragging ->
                val scale by animateFloatAsState(if (dragging) 1.06f else 1f, spring(dampingRatio = 0.5f), label = "tileDrag")
                Box(Modifier.scale(scale)) {
                    PlaylistCard(
                        ch,
                        chatShape(ch.id),
                        dragHandle = Modifier.longPressDraggableHandle(
                            onDragStarted = { haptic.performHapticFeedback(HapticFeedbackType.LongPress) },
                            onDragStopped = { onDragStopped() },
                        ),
                    ) { onOpen(ch) }
                }
            }
        }
    }
}

/** Compact list: small avatar, name and track count on one line. */
@Composable
private fun PlaylistList(
    channels: List<Channel>,
    order: List<Channel>,
    onOpen: (Channel) -> Unit,
    onMove: (Any, Any) -> Unit,
    onDragStopped: () -> Unit,
) {
    val listState = rememberLazyListState()
    val reorder = rememberReorderableLazyListState(listState) { from, to -> onMove(from.key, to.key) }
    val haptic = LocalHapticFeedback.current
    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(key = "update") { UpdateBanner() }
        item(key = "shuffle") {
            Box(Modifier.padding(horizontal = 4.dp, vertical = 8.dp)) { ShuffleAllButton(channels) }
        }
        items(order, key = { it.id }) { ch ->
            ReorderableItem(reorder, key = ch.id) { dragging ->
                val elevation by animateDpAsState(if (dragging) 10.dp else 0.dp, label = "rowDrag")
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    shadowElevation = elevation,
                    color = if (dragging) MaterialTheme.colorScheme.surfaceContainerHigh else Color.Transparent,
                ) {
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp))
                            .combinedClickable(onClick = { onOpen(ch) }, onLongClick = {})
                            .longPressDraggableHandle(
                                onDragStarted = { haptic.performHapticFeedback(HapticFeedbackType.LongPress) },
                                onDragStopped = { onDragStopped() },
                            )
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ChatAvatar(ch, Modifier.sharedFlight(chatAvatarKey(ch.id)).size(56.dp), chatShape(ch.id))
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                ch.title,
                                style = MaterialTheme.typography.titleMediumEmphasized,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                playlistSubtitle(ch),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        // the handle drags right away; the rest of the row needs a long press
                        Icon(
                            AppIcons.DragHandle, "Перетащить",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(40.dp).padding(8.dp).draggableHandle(
                                onDragStarted = { haptic.performHapticFeedback(HapticFeedbackType.LongPress) },
                                onDragStopped = { onDragStopped() },
                            ),
                        )
                    }
                }
            }
        }
    }
}

private fun playlistSubtitle(ch: Channel): String {
    val count = Library.cachedTracks(ch.id)?.size
    return if (count != null) "$count ${tracksWord(count)}" else if (ch.isGroup) "Группа" else "Канал"
}

@Composable
private fun PlaylistCard(ch: Channel, shape: Shape, dragHandle: Modifier = Modifier, onClick: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))
            // long press is not a tap, so letting go after a drag doesn't open the playlist
            .combinedClickable(onClick = onClick, onLongClick = {})
            .then(dragHandle)
            .padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        ChatAvatar(ch, Modifier.sharedFlight(chatAvatarKey(ch.id)).fillMaxWidth().aspectRatio(1f), shape)
        Spacer(Modifier.height(10.dp))
        Text(
            ch.title,
            style = MaterialTheme.typography.titleMediumEmphasized,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            playlistSubtitle(ch),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

/** Telegram avatar of a chat, or a colored letter if it has none. */
@Composable
internal fun ChatAvatar(ch: Channel, modifier: Modifier, shape: Shape) {
    var photo by remember(ch.id) { mutableStateOf(Library.cachedPhoto(ch.id)) }
    LaunchedEffect(ch.id) { if (photo == null) photo = Library.chatPhoto(ch.id) }
    val p = photo
    TdImage(
        fileId = p?.big?.id ?: p?.small?.id,
        mini = p?.minithumbnail?.data,
        modifier = modifier.clip(shape),
    ) {
        LetterCover(ch.title, Modifier.fillMaxSize())
    }
}

// ---------- Picker ----------

@Composable
private fun PickerScreen(onDone: () -> Unit) {
    var channels by remember { mutableStateOf<List<Channel>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val picked = remember { mutableStateListOf<Long>().apply { addAll(Library.selected.value.map { it.id }) } }

    LaunchedEffect(Unit) {
        try {
            channels = Library.loadMyChannels()
        } catch (e: Exception) {
            error = e.message
        }
    }

    Column(Modifier.fillMaxSize()) {
        TopBar("Каналы и группы", onBack = onDone)
        Text(
            "Отметь, где лежит музыка — каждый чат станет плейлистом",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
        )
        val list = channels
        when {
            error != null -> MessageScreen("Не получилось загрузить: $error")
            list == null -> LoadingScreen("Ищу твои каналы и группы…")
            list.isEmpty() -> MessageScreen("Не нашёл каналов и групп, где ты владелец или админ")
            else -> {
                LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(vertical = 8.dp)) {
                    items(list, key = { it.id }) { ch ->
                        val checked = ch.id in picked
                        Row(
                            Modifier.fillMaxWidth()
                                .clickable { if (checked) picked.remove(ch.id) else picked.add(ch.id) }
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ChatAvatar(ch, Modifier.size(48.dp), CircleShape)
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                Text(ch.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLargeEmphasized)
                                Text(
                                    (if (ch.isGroup) "группа" else "канал") + if (ch.isOwner) " · твоя" else " · ты админ",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Checkbox(checked = checked, onCheckedChange = { if (it) picked.add(ch.id) else picked.remove(ch.id) })
                        }
                    }
                }
                Button(
                    onClick = {
                        Library.setSelected(list.filter { it.id in picked })
                        onDone()
                    },
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.fillMaxWidth().padding(16.dp).height(60.dp),
                ) { Text("Готово (${picked.size})", style = MaterialTheme.typography.titleMediumEmphasized) }
            }
        }
    }
}

// ---------- Playlist ----------

/** Lowercase, ё→е, only letters and digits: so "Ne Otdam" and "ne otdam!" match. */
private fun normTrack(s: String) = s.lowercase().replace('ё', 'е').filter { it.isLetterOrDigit() }

/**
 * Reorders [tracks] by a pasted list like "1. Artist — Title". Lines that are headers or
 * match nothing are skipped; tracks the list doesn't mention keep their order at the end.
 * Returns the new order and how many tracks the list matched.
 */
internal fun orderFromText(tracks: List<Track>, text: String): Pair<List<Track>, Int> {
    val left = tracks.toMutableList()
    val result = mutableListOf<Track>()
    for (raw in text.lines()) {
        val line = raw.trim().replace(Regex("^\\d+[.)]\\s*"), "")
        val full = normTrack(line)
        if (full.length < 2) continue
        val titlePart = normTrack(line.substringAfter(" — ", line.substringAfter(" - ", line)))
        val hit = left.firstOrNull { normTrack(it.artist + it.title) == full }
            ?: left.firstOrNull { normTrack(it.title) == titlePart }
            ?: left.filter { normTrack(it.title).length >= 3 && full.contains(normTrack(it.title)) }
                .maxByOrNull { it.title.length }
            // Shortened names: "Admiring You" for "Admiring You - Private Pure Love Train (…)".
            ?: left.firstOrNull { titlePart.length >= 4 && normTrack(it.title).startsWith(titlePart) }
        if (hit != null) {
            result += hit
            left -= hit
        }
    }
    return (result + left) to result.size
}

@Composable
private fun PlaylistScreen(channel: Channel, onBack: () -> Unit, onAdd: () -> Unit) {
    var tracks by remember { mutableStateOf(Library.cachedTracks(channel.id)) }
    var loading by remember { mutableStateOf(tracks == null) }
    var error by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var reload by remember { mutableStateOf(0) }
    var menu by remember { mutableStateOf(false) }
    val player by PlayerConnection.state.collectAsState()
    val haptic = LocalHapticFeedback.current
    val context = LocalContext.current

    LaunchedEffect(channel.id, reload) {
        if (tracks != null && reload == 0) return@LaunchedEffect
        loading = true
        error = null
        try {
            tracks = Library.loadTracks(channel.id, force = reload > 0)
        } catch (e: Exception) {
            error = e.message
        }
        loading = false
    }

    val all = tracks.orEmpty()
    val canReorder = query.isBlank()
    val shown = if (canReorder) all else all.filter {
        it.title.contains(query, ignoreCase = true) || it.artist.contains(query, ignoreCase = true)
    }

    var menuFor by remember { mutableStateOf<String?>(null) }
    var movedDuringDrag by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<Track?>(null) }
    val scope = rememberCoroutineScope()

    deleting?.let { track ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Удалить трек?") },
            text = { Text("«${track.title}» удалится из «${channel.title}» в Telegram у всех. Вернуть не получится.") },
            confirmButton = {
                TextButton(onClick = {
                    deleting = null
                    scope.launch {
                        try {
                            PlayerConnection.removeFromQueue(track.mediaId)
                            Library.deleteTrack(track)
                            tracks = Library.cachedTracks(channel.id)
                        } catch (e: Exception) {
                            error = e.message
                        }
                    }
                }) { Text("Удалить", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Отмена") } },
        )
    }

    val listState = rememberLazyListState()
    val reorderState = rememberReorderableLazyListState(listState) { from, to ->
        val list = tracks ?: return@rememberReorderableLazyListState
        val fromIndex = list.indexOfFirst { it.mediaId == from.key }
        val toIndex = list.indexOfFirst { it.mediaId == to.key }
        if (fromIndex >= 0 && toIndex >= 0) {
            tracks = list.toMutableList().apply { add(toIndex, removeAt(fromIndex)) }
            movedDuringDrag = true
            menuFor = null
            haptic.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
        }
    }

    Column(Modifier.fillMaxSize()) {
        TopBar("", onBack = onBack) {
            IconButton(onClick = onAdd, shapes = IconButtonDefaults.shapes()) {
                Icon(AppIcons.Add, "Добавить музыку")
            }
            IconButton(onClick = { searching = !searching; if (!searching) query = "" }, shapes = IconButtonDefaults.shapes()) {
                Icon(Icons.Default.Search, "Поиск")
            }
            IconButton(onClick = { reload++ }, enabled = !loading, shapes = IconButtonDefaults.shapes()) {
                Icon(Icons.Default.Refresh, "Обновить")
            }
            Box {
                IconButton(onClick = { menu = true }, shapes = IconButtonDefaults.shapes()) {
                    Icon(Icons.Default.MoreVert, "Меню")
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text("Скопировать список треков") },
                        enabled = all.isNotEmpty(),
                        onClick = {
                            menu = false
                            val text = all.mapIndexed { i, t ->
                                val name = if (t.artist.isBlank()) t.title else "${t.artist} — ${t.title}"
                                "${i + 1}. $name"
                            }.joinToString("\n")
                            val clipboard = context.getSystemService(android.content.ClipboardManager::class.java)
                            clipboard.setPrimaryClip(android.content.ClipData.newPlainText(channel.title, text))
                            android.widget.Toast.makeText(context, "Скопировано треков: ${all.size}", android.widget.Toast.LENGTH_SHORT).show()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Вставить порядок из буфера") },
                        enabled = all.isNotEmpty(),
                        onClick = {
                            menu = false
                            val clipboard = context.getSystemService(android.content.ClipboardManager::class.java)
                            val text = clipboard.primaryClip?.takeIf { it.itemCount > 0 }
                                ?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                            val (ordered, matched) = orderFromText(all, text)
                            val msg = if (matched == 0) {
                                "В буфере нет списка треков"
                            } else {
                                tracks = ordered
                                Library.saveOrder(channel.id, ordered)
                                val missed = all.size - matched
                                if (missed == 0) "Порядок применён: все ${all.size} треков"
                                else "Порядок применён: $matched из ${all.size}, остальные в конце"
                            }
                            android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_LONG).show()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Сбросить свой порядок") },
                        enabled = Library.hasCustomOrder(channel.id),
                        onClick = {
                            menu = false
                            Library.resetOrder(channel.id)
                            tracks = Library.cachedTracks(channel.id)
                        },
                    )
                }
            }
        }

        when {
            loading && all.isEmpty() -> LoadingScreen("Собираю треки…")
            error != null && all.isEmpty() -> MessageScreen("Ошибка: $error")
            all.isEmpty() && !loading -> MessageScreen("Здесь нет аудио")
            else -> LazyColumn(state = listState, modifier = Modifier.weight(1f), contentPadding = PaddingValues(bottom = 12.dp)) {
                item(key = "header") {
                    PlaylistHeader(channel, shown, all, loading)
                }
                if (searching) {
                    item(key = "search") {
                        OutlinedTextField(
                            value = query,
                            onValueChange = { query = it },
                            placeholder = { Text("Название или исполнитель") },
                            singleLine = true,
                            shape = RoundedCornerShape(28.dp),
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                    }
                }
                items(shown, key = { it.mediaId }) { t ->
                    ReorderableItem(reorderState, key = t.mediaId, enabled = canReorder) { isDragging ->
                        val elevation by animateDpAsState(if (isDragging) 10.dp else 0.dp, label = "drag")
                        val scale by animateFloatAsState(if (isDragging) 1.03f else 1f, spring(dampingRatio = 0.5f), label = "dragScale")
                        Surface(
                            shadowElevation = elevation,
                            shape = RoundedCornerShape(20.dp),
                            color = if (isDragging) MaterialTheme.colorScheme.surfaceContainerHigh else Color.Transparent,
                            modifier = Modifier.padding(horizontal = 8.dp).scale(scale),
                        ) {
                            Column {
                                TrackRow(
                                    track = t,
                                    isCurrent = t.mediaId == player.mediaId,
                                    isPlaying = player.isPlaying,
                                    // Hold: menu opens right away. Hold and move: drag (menu closes).
                                    // Only a short tap plays the track.
                                    dragHandle = if (canReorder) Modifier.longPressDraggableHandle(
                                        onDragStarted = { movedDuringDrag = false },
                                        onDragStopped = {
                                            if (movedDuringDrag) tracks?.let { Library.saveOrder(channel.id, it) }
                                        },
                                    ) else Modifier,
                                    onLongClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        menuFor = t.mediaId
                                    },
                                ) {
                                    if (menuFor != null) {
                                        menuFor = null // a tap closes an open menu first
                                    } else {
                                        val index = shown.indexOf(t)
                                        PlayerConnection.playQueue(shown, index, shuffle = player.shuffle)
                                    }
                                }
                                TrackMenu(
                                    track = t,
                                    expanded = menuFor == t.mediaId,
                                    isCurrent = t.mediaId == player.mediaId,
                                    onDismiss = { menuFor = null },
                                    onDelete = { menuFor = null; deleting = t },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Menu on long press, opening right under the track (inline, so dragging still works). */
@Composable
private fun TrackMenu(
    track: Track,
    expanded: Boolean,
    isCurrent: Boolean,
    onDismiss: () -> Unit,
    onDelete: () -> Unit,
) {
    AnimatedVisibility(
        visible = expanded,
        enter = expandVertically(spring(dampingRatio = 0.7f, stiffness = 500f)) + fadeIn(),
        exit = shrinkVertically() + fadeOut(),
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHighest,
            modifier = Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, bottom = 8.dp),
        ) {
            Column(Modifier.padding(vertical = 6.dp)) {
                MenuRow(AppIcons.Next, "Играть следующим") { onDismiss(); PlayerConnection.playNext(track) }
                if (isCurrent) {
                    MenuRow(AppIcons.RepeatOne, "Повторить один раз") { onDismiss(); PlayerConnection.repeatCurrentOnce() }
                }
                if (PlayerConnection.isInQueue(track.mediaId)) {
                    MenuRow(AppIcons.RemoveQueue, "Убрать из очереди") { onDismiss(); PlayerConnection.removeFromQueue(track.mediaId) }
                }
                MenuRow(AppIcons.Delete, "Удалить из чата", danger = true, onClick = onDelete)
            }
        }
    }
}

@Composable
private fun MenuRow(icon: ImageVector, text: String, danger: Boolean = false, onClick: () -> Unit) {
    val color = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = color, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(14.dp))
        Text(text, color = color, style = MaterialTheme.typography.bodyLarge)
    }
}

/** Track change: slides the way you skipped (next = from the right, back = from the left). */
private fun <S> AnimatedContentTransitionScope<S>.trackChange(): ContentTransform {
    val dir = PlayerConnection.direction
    return (slideInHorizontally(spring(dampingRatio = 0.8f, stiffness = 300f)) { it * dir / 2 } +
        fadeIn() + scaleIn(initialScale = 0.9f)) togetherWith
        (slideOutHorizontally(spring(dampingRatio = 0.8f, stiffness = 300f)) { -it * dir / 2 } +
            fadeOut() + scaleOut(targetScale = 0.9f))
}

/**
 * Cover on the full player, with parallax: the new cover flies in across the whole width
 * and springs into place, the old one recedes slower and only part of the way, shrinking
 * as if it drops back behind the new one.
 */
private fun <S> AnimatedContentTransitionScope<S>.coverChange(): ContentTransform {
    val dir = PlayerConnection.direction
    val enter = slideInHorizontally(spring(dampingRatio = 0.72f, stiffness = 230f)) { it * dir } +
        scaleIn(spring(dampingRatio = 0.6f, stiffness = 260f), initialScale = 0.84f) +
        fadeIn(tween(160))
    val exit = slideOutHorizontally(spring(dampingRatio = 1f, stiffness = 260f)) { -it * dir * 2 / 5 } +
        scaleOut(tween(320, easing = FastOutSlowInEasing), targetScale = 0.78f) +
        fadeOut(tween(260))
    return (enter togetherWith exit).using(SizeTransform(clip = false))
}

/** easeOutBack: overshoots a little and settles, like a drum that rolls one step too far. */
private val DrumEasing = CubicBezierEasing(0.34f, 1.56f, 0.64f, 1f)

/**
 * Title and artist roll like a slot-machine drum: next track comes up from below,
 * previous drops in from above. [delayMs] lets the artist line follow the title a beat later.
 */
private fun <S> AnimatedContentTransitionScope<S>.drumRoll(delayMs: Int = 0): ContentTransform {
    val dir = if (PlayerConnection.direction < 0) -1 else 1
    val enter = slideInVertically(tween(440, delayMillis = delayMs, easing = DrumEasing)) { it * dir } +
        fadeIn(tween(220, delayMillis = delayMs))
    val exit = slideOutVertically(tween(240, delayMillis = delayMs, easing = FastOutLinearInEasing)) { -it * dir } +
        fadeOut(tween(180, delayMillis = delayMs))
    return (enter togetherWith exit).using(SizeTransform(clip = true))
}

@Composable
private fun PlaylistHeader(channel: Channel, shown: List<Track>, all: List<Track>, loading: Boolean) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        ChatAvatar(channel, Modifier.sharedFlight(chatAvatarKey(channel.id)).size(168.dp), chatShape(channel.id))
        Spacer(Modifier.height(16.dp))
        Text(
            channel.title,
            style = MaterialTheme.typography.headlineMediumEmphasized,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            "${shown.size} ${tracksWord(shown.size)} · зажми трек, чтобы перетащить",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
            textAlign = TextAlign.Center,
        )
        if (loading) {
            Spacer(Modifier.height(8.dp))
            LinearWavyProgressIndicator(Modifier.fillMaxWidth(0.5f))
        }
        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = { PlayerConnection.playQueue(shown, 0) },
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier.weight(1f).height(56.dp),
            ) {
                Icon(AppIcons.Play, null)
                Spacer(Modifier.width(6.dp))
                Text("Слушать", style = MaterialTheme.typography.titleMediumEmphasized, maxLines = 1)
            }
            Button(
                onClick = { if (shown.isNotEmpty()) PlayerConnection.playQueue(shown, shown.indices.random(), shuffle = true) },
                shapes = ButtonDefaults.shapes(),
                colors = ButtonDefaults.filledTonalButtonColors(),
                modifier = Modifier.weight(1f).height(56.dp),
            ) {
                Icon(AppIcons.Shuffle, null)
                Spacer(Modifier.width(6.dp))
                Text("Случайно", style = MaterialTheme.typography.titleMediumEmphasized, maxLines = 1)
            }
        }
        if (!loading && all.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            DownloadAllCard(channel, all)
        }
        Spacer(Modifier.height(12.dp))
    }
}

/** "Скачать всё": every track of the playlist plus its lyrics, for listening offline. */
@Composable
private fun DownloadAllCard(channel: Channel, tracks: List<Track>) {
    val jobs by BulkDownload.progress.collectAsState()
    val job = jobs[channel.id]
    val done by Downloads.done.collectAsState()
    LaunchedEffect(tracks) { tracks.forEach { Downloads.check(it.fileId) } }
    val total = tracks.size
    val saved = maxOf(tracks.count { it.fileId in done }, job?.downloaded ?: 0)
    val running = job?.running == true

    val title: String
    val subtitle: String
    when {
        running -> {
            title = "Скачиваю: $saved из $total"
            subtitle = "Тексты: ${job!!.lyricsChecked} из $total, нашлось ${job.lyricsFound} · нажми, чтобы остановить"
        }
        job != null -> {
            title = if (saved >= total) "Всё скачано" else "Скачано $saved из $total"
            subtitle = "Тексты нашлись для ${job.lyricsFound} ${tracksWord(job.lyricsFound)} — работают без интернета"
        }
        saved >= total -> {
            title = "Все треки уже на телефоне"
            subtitle = "Нажми, чтобы скачать ещё и тексты песен"
        }
        else -> {
            title = "Скачать всё"
            subtitle = if (saved > 0) "$saved из $total уже на телефоне · тексты песен тоже скачаются"
                       else "$total ${tracksWord(total)} и их тексты — чтобы слушать без интернета"
        }
    }
    val progress by animateFloatAsState(
        if (job == null || total == 0) 0f else (saved + job.lyricsChecked).toFloat() / (total * 2),
        spring(dampingRatio = 1f, stiffness = 120f),
        label = "bulkProgress",
    )

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            Modifier.clickable {
                if (running) BulkDownload.cancel(channel.id, tracks) else BulkDownload.start(channel.id, tracks)
            }.padding(horizontal = 14.dp, vertical = 12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(44.dp).clip(MaterialShapes.Cookie6Sided.toShape())
                        .background(MaterialTheme.colorScheme.secondaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    if (running) {
                        LoadingIndicator(Modifier.size(32.dp), color = MaterialTheme.colorScheme.onSecondaryContainer)
                    } else {
                        Icon(
                            if (saved >= total) AppIcons.Saved else AppIcons.Download, null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleSmallEmphasized)
                    Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (running) Icon(AppIcons.Close, "Остановить", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            AnimatedVisibility(visible = running, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                LinearWavyProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                )
            }
        }
    }
}

@Composable
private fun TrackRow(
    track: Track,
    isCurrent: Boolean,
    isPlaying: Boolean,
    dragHandle: Modifier,
    onLongClick: () -> Unit,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val currentClick by rememberUpdatedState(onClick)
    val currentLong by rememberUpdatedState(onLongClick)
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
            .indication(interaction, ripple())
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = { offset ->
                        val press = PressInteraction.Press(offset)
                        interaction.emit(press)
                        val released = tryAwaitRelease()
                        interaction.emit(if (released) PressInteraction.Release(press) else PressInteraction.Cancel(press))
                    },
                    // a long press is never a tap, so letting go doesn't switch the track
                    onLongPress = { currentLong() },
                    onTap = { currentClick() },
                )
            }
            .then(dragHandle)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val coverShape = if (isCurrent) MaterialShapes.Cookie9Sided.toShape() else RoundedCornerShape(14.dp)
        Box(Modifier.size(56.dp), contentAlignment = Alignment.Center) {
            TdImage(track.coverSmall, track.mini, Modifier.fillMaxSize().clip(coverShape)) {
                LetterCover(track.title, Modifier.fillMaxSize(), small = true)
            }
            if (isCurrent) {
                Box(
                    Modifier.fillMaxSize().clip(coverShape).background(Color.Black.copy(alpha = 0.35f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(if (isPlaying) AppIcons.Pause else AppIcons.Play, null, tint = Color.White)
                }
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                track.title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                style = if (isCurrent) MaterialTheme.typography.bodyLargeEmphasized else MaterialTheme.typography.bodyLarge,
            )
            Text(
                track.artist,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        val downloaded by Downloads.done.collectAsState()
        LaunchedEffect(track.fileId) { Downloads.check(track.fileId) }
        if (track.fileId in downloaded) {
            Icon(
                AppIcons.Saved, "Скачан",
                Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.width(8.dp))
        }
        if (track.duration > 0) {
            Text(
                formatTime(track.duration * 1000L),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

// ---------- Player ----------

@Composable
internal fun rememberPosition(): State<Long> {
    val pos = remember { mutableLongStateOf(PlayerConnection.positionMs) }
    LaunchedEffect(Unit) {
        // Every frame: the controller estimates the position between updates, so it moves smoothly.
        while (true) {
            withFrameMillis { pos.longValue = PlayerConnection.positionMs }
        }
    }
    return pos
}

@Composable
private fun MiniPlayer(onOpen: () -> Unit) {
    val s by PlayerConnection.state.collectAsState()
    if (!s.hasMedia) return
    // Position is read only inside the progress lambda: the bar redraws, the mini player doesn't recompose.
    val posState = rememberPosition()
    val duration = s.durationMs
    // swipe left = next track, right = previous; the track follows the finger and springs back
    var swipe by remember { mutableFloatStateOf(0f) }
    val swipeScope = rememberCoroutineScope()

    Surface(
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shadowElevation = 6.dp,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Column(
            Modifier
                .pointerInput(Unit) {
                    val threshold = 64.dp.toPx()
                    val tracker = VelocityTracker()
                    detectHorizontalDragGestures(
                        onDragStart = { tracker.resetTracking() },
                        onDragEnd = {
                            val v = tracker.calculateVelocity().x
                            val from = swipe
                            if (from < -threshold || v < -1500f) PlayerConnection.swipeNext()
                            else if (from > threshold || v > 1500f) PlayerConnection.swipePrevious()
                            swipeScope.launch {
                                animate(from, 0f, initialVelocity = v, animationSpec = spring(dampingRatio = 0.55f, stiffness = 380f)) { x, _ ->
                                    swipe = x
                                }
                            }
                        },
                        onDragCancel = {
                            swipeScope.launch {
                                animate(swipe, 0f, animationSpec = spring(dampingRatio = 0.55f, stiffness = 380f)) { x, _ -> swipe = x }
                            }
                        },
                        onHorizontalDrag = { change, dx ->
                            change.consume()
                            tracker.addPosition(change.uptimeMillis, change.position)
                            // past the threshold it gets heavier, like a rubber band
                            val heavy = kotlin.math.abs(swipe) > threshold
                            swipe += dx * (if (heavy) 0.45f else 1f)
                        },
                    )
                }
                .clickable(onClick = onOpen)
                .padding(start = 10.dp, end = 10.dp, top = 10.dp, bottom = 8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AnimatedContent(
                    targetState = s,
                    contentKey = { it.mediaId },
                    transitionSpec = { trackChange() },
                    modifier = Modifier.weight(1f).graphicsLayer {
                        translationX = swipe
                        alpha = 1f - (kotlin.math.abs(swipe) / size.width).coerceIn(0f, 0.6f)
                        rotationZ = swipe / size.width * 4f
                    },
                    label = "miniTrack",
                ) { st ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TdImage(st.coverSmall, null, Modifier.size(48.dp).clip(RoundedCornerShape(14.dp))) {
                            LetterCover(st.title, Modifier.fillMaxSize(), small = true)
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(st.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLargeEmphasized)
                            Text(
                                s.error ?: st.artist,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (s.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                PlayPauseButton(s.isPlaying, s.isBuffering, size = 48)
                IconButton(onClick = PlayerConnection::next, shapes = IconButtonDefaults.shapes()) {
                    Icon(AppIcons.Next, "Дальше")
                }
            }
            Spacer(Modifier.height(6.dp))
            LinearWavyProgressIndicator(
                progress = { if (duration > 0) (posState.value.toFloat() / duration).coerceIn(0f, 1f) else 0f },
                amplitude = { if (s.isPlaying) 1f else 0f },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            )
        }
    }
}

/** Play button that morphs: circle when paused, rounded square when playing. */
@Composable
private fun PlayPauseButton(isPlaying: Boolean, isBuffering: Boolean, size: Int) {
    val corner by animateDpAsState(
        if (isPlaying) (size * 0.3f).dp else (size / 2f).dp,
        spring(dampingRatio = 0.45f, stiffness = 400f),
        label = "playCorner",
    )
    Box(
        Modifier.size(size.dp).clip(RoundedCornerShape(corner))
            .background(MaterialTheme.colorScheme.primary)
            .clickable { PlayerConnection.togglePlay() },
        contentAlignment = Alignment.Center,
    ) {
        if (isBuffering && !isPlaying) {
            LoadingIndicator(Modifier.size((size * 0.7f).dp), color = MaterialTheme.colorScheme.onPrimary)
        } else {
            Icon(
                if (isPlaying) AppIcons.Pause else AppIcons.Play,
                if (isPlaying) "Пауза" else "Играть",
                tint = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.size((size * 0.45f).dp),
            )
        }
    }
}

@Composable
private fun NowPlayingScreen(onClose: () -> Unit, onLyrics: () -> Unit, onMix: (MixPair) -> Unit) {
    val s by PlayerConnection.state.collectAsState()

    LaunchedEffect(s.hasMedia) { if (!s.hasMedia) onClose() }
    HideAppBackgroundWhileOpen(afterMs = 700)

    val coverScale by animateFloatAsState(
        if (s.isPlaying) 1f else 0.86f,
        spring(dampingRatio = 0.5f, stiffness = 300f),
        label = "coverScale",
    )
    val coverCorner by animateDpAsState(if (s.isPlaying) 36.dp else 64.dp, spring(dampingRatio = 0.6f), label = "coverCorner")
    val coverBeat by Settings.coverBeat.collectAsState()
    val coverBounce = rememberBounce(coverBeat && s.isPlaying)

    val live by Settings.liveBackground.collectAsState()
    val palette = rememberCoverPalette(
        s.coverLarge ?: s.coverSmall,
        listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.tertiary),
    )
    val topTint = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
    val baseColor = MaterialTheme.colorScheme.background
    // The screen's background; drawn once behind everything and again inside the glass buttons.
    val screenBackground: @Composable () -> Unit = {
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(topTint, baseColor)))) {
            if (live) LiveBackground(colors = palette, base = baseColor, intensity = 0.85f, playing = s.isPlaying)
        }
    }
    val backdrop = remember { Backdrop() }
    Box(Modifier.fillMaxSize().then(with(backdrop) { Modifier.trackBackdrop() })) {
        screenBackground()
        Column(Modifier.fillMaxSize().padding(horizontal = 24.dp)) {
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose, shapes = IconButtonDefaults.shapes()) { Icon(AppIcons.Down, "Свернуть") }
                Text(
                    "Сейчас играет",
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.labelLargeEmphasized,
                )
                val mixOn by Settings.mixOn.collectAsState()
                val nextId = s.nextMediaId
                val curId = s.mediaId
                if (mixOn && nextId != null && curId != null) {
                    IconButton(
                        onClick = {
                            onMix(MixPair(
                                fromId = curId, fromTitle = s.title, fromArtist = s.artist,
                                fromCover = s.coverSmall, fromDuration = s.durationMs,
                                toId = nextId, toTitle = s.nextTitle, toArtist = s.nextArtist, toCover = s.nextCover,
                            ))
                        },
                        shapes = IconButtonDefaults.shapes(),
                    ) { Icon(AppIcons.Tune, "Переход к следующему треку") }
                }
                IconButton(onClick = onLyrics, shapes = IconButtonDefaults.shapes()) {
                    Icon(AppIcons.Lyrics, "Текст песни")
                }
            }
            Spacer(Modifier.height(12.dp))
            // Свайп по обложке: конверт уезжает в сторону, под ним крутится пластинка.
            val vinylOn by Settings.vinylMode.collectAsState()
            val flip = remember { Animatable(if (vinylOn) 1f else 0f) }
            val flipDir = remember { mutableFloatStateOf(-1f) }
            val scope = rememberCoroutineScope()
            val showDisc by remember { derivedStateOf { flip.value > 0.001f } }
            val showCover by remember { derivedStateOf { flip.value < 0.999f } }
            Box(
                Modifier.weight(1f, fill = false)
                    .aspectRatio(1f, matchHeightConstraintsFirst = true)
                    .align(Alignment.CenterHorizontally)
                    .scale(coverScale)
                    .graphicsLayer {
                        // read only here: each beat just redraws the layer, nothing recomposes
                        val b = 1f + coverBounce.value * 0.06f
                        scaleX = b
                        scaleY = b
                    }
                    .pointerInput(Unit) {
                        var from = 0f
                        var moved = 0f
                        detectHorizontalDragGestures(
                            onDragStart = { from = flip.value; moved = 0f },
                            onDragEnd = {
                                val target = if (from < 0.5f) {
                                    if (flip.value > 0.3f) 1f else 0f
                                } else {
                                    if (flip.value < 0.7f) 0f else 1f
                                }
                                Settings.setVinylMode(target == 1f)
                                scope.launch {
                                    flip.animateTo(target, spring(dampingRatio = 0.8f, stiffness = 260f))
                                }
                            },
                            onDragCancel = {
                                scope.launch { flip.animateTo(if (from < 0.5f) 0f else 1f, spring(dampingRatio = 0.8f)) }
                            },
                        ) { change, dx ->
                            change.consume()
                            moved += dx
                            if (from < 0.5f && kotlin.math.abs(moved) > 2f) flipDir.floatValue = if (moved < 0f) -1f else 1f
                            val delta = kotlin.math.abs(moved) / (size.width * 0.8f)
                            val p = if (from < 0.5f) from + delta else from - delta
                            scope.launch { flip.snapTo(p.coerceIn(0f, 1f)) }
                        }
                    },
            ) {
                if (showDisc) {
                    VinylDisc(
                        coverId = s.coverLarge,
                        fallbackId = s.coverSmall,
                        title = s.title,
                        isPlaying = s.isPlaying,
                        modifier = Modifier.fillMaxSize().graphicsLayer {
                            val p = flip.value
                            val k = 0.9f + 0.1f * p
                            scaleX = k
                            scaleY = k
                            alpha = (p * 2.5f).coerceAtMost(1f)
                        },
                    )
                }
                if (showCover) AnimatedContent(
                    targetState = s,
                    contentKey = { it.mediaId },
                    transitionSpec = { coverChange() },
                    modifier = Modifier.fillMaxSize().graphicsLayer {
                        val p = flip.value
                        translationX = flipDir.floatValue * size.width * 1.05f * p
                        rotationZ = flipDir.floatValue * 10f * p
                        alpha = 1f - (p - 0.5f).coerceAtLeast(0f) * 2f
                    },
                    label = "cover",
                ) { st ->
                    Surface(shape = RoundedCornerShape(coverCorner), shadowElevation = 16.dp, modifier = Modifier.fillMaxSize()) {
                        TdImage(st.coverLarge, null, Modifier.fillMaxSize(), maxPx = 1080, fallbackId = st.coverSmall) {
                            LetterCover(st.title, Modifier.fillMaxSize())
                        }
                    }
                }
            }
            Spacer(Modifier.height(28.dp))
            val mixOn by Settings.mixOn.collectAsState()
            val mixInfos by MixAnalyzer.infos.collectAsState()
            Column(Modifier.fillMaxWidth()) {
                AnimatedContent(
                    targetState = s,
                    contentKey = { it.mediaId },
                    transitionSpec = { drumRoll() },
                    label = "title",
                ) { st ->
                    Text(
                        st.title,
                        style = MaterialTheme.typography.headlineSmallEmphasized,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Spacer(Modifier.height(4.dp))
                AnimatedContent(
                    targetState = s,
                    contentKey = { it.mediaId },
                    transitionSpec = { drumRoll(delayMs = 70) },
                    label = "artist",
                ) { st ->
                    Column(Modifier.fillMaxWidth()) {
                        Text(
                            st.artist,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val mix = st.mediaId?.let { mixInfos[it] }
                        if (mixOn && mix != null && mix.bpm > 0f) {
                            Spacer(Modifier.height(2.dp))
                            Text(
                                listOf("${(mix.bpm + 0.5f).toInt()} BPM", mix.camelot).filter { it.isNotEmpty() }.joinToString(" · "),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
            s.error?.let {
                Spacer(Modifier.height(4.dp))
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.height(16.dp))

            SeekSection(durationMs = s.durationMs, isPlaying = s.isPlaying)
            Spacer(Modifier.height(16.dp))
            // Glass button group: prev / PLAY / next. They light up with the bass.
            val beat by rememberBeat(s.isPlaying)
            val dark = isAppInDarkTheme()
            val ink = if (dark) Color.White else Color.Black
            val playCorner by animateDpAsState(if (s.isPlaying) 24.dp else 40.dp, spring(dampingRatio = 0.45f, stiffness = 500f), label = "glassPlay")
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GlassButton(
                    onClick = PlayerConnection::previous,
                    beat = beat, backdrop = backdrop, background = screenBackground, dark = dark,
                    start = 36.dp, end = 16.dp,
                    modifier = Modifier.weight(1f).height(80.dp),
                ) { Icon(AppIcons.Previous, "Назад", Modifier.size(32.dp), tint = ink) }
                GlassButton(
                    onClick = { PlayerConnection.togglePlay() },
                    beat = beat, backdrop = backdrop, background = screenBackground, dark = dark, strong = true,
                    start = playCorner, end = playCorner,
                    modifier = Modifier.weight(1.5f).height(80.dp),
                ) {
                    if (s.isBuffering && !s.isPlaying) {
                        LoadingIndicator(Modifier.size(48.dp), color = ink)
                    } else {
                        Icon(
                            if (s.isPlaying) AppIcons.Pause else AppIcons.Play,
                            if (s.isPlaying) "Пауза" else "Играть",
                            Modifier.size(40.dp),
                            tint = ink,
                        )
                    }
                }
                GlassButton(
                    onClick = PlayerConnection::next,
                    beat = beat, backdrop = backdrop, background = screenBackground, dark = dark,
                    start = 16.dp, end = 36.dp,
                    modifier = Modifier.weight(1f).height(80.dp),
                ) { Icon(AppIcons.Next, "Дальше", Modifier.size(32.dp), tint = ink) }
            }
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                ToggleIcon(AppIcons.Shuffle, "Перемешать", s.shuffle, PlayerConnection::toggleShuffle)
                ToggleIcon(
                    if (s.repeatMode == Player.REPEAT_MODE_ONE) AppIcons.RepeatOne else AppIcons.Repeat,
                    "Повтор",
                    s.repeatMode != Player.REPEAT_MODE_OFF,
                    PlayerConnection::cycleRepeat,
                )
            }
            Spacer(Modifier.height(32.dp))
        }
    }
}

/** Wide play button: pill when paused, squarer when playing, squishes when pressed. */
@Composable
private fun BigPlayButton(isPlaying: Boolean, isBuffering: Boolean, modifier: Modifier) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val corner by animateDpAsState(
        when {
            pressed -> 14.dp
            isPlaying -> 24.dp
            else -> 40.dp
        },
        spring(dampingRatio = 0.45f, stiffness = 500f),
        label = "bigPlayCorner",
    )
    Box(
        modifier.clip(RoundedCornerShape(corner))
            .background(MaterialTheme.colorScheme.primary)
            .clickable(interactionSource = interaction, indication = ripple()) { PlayerConnection.togglePlay() },
        contentAlignment = Alignment.Center,
    ) {
        if (isBuffering && !isPlaying) {
            LoadingIndicator(Modifier.size(48.dp), color = MaterialTheme.colorScheme.onPrimary)
        } else {
            Icon(
                if (isPlaying) AppIcons.Pause else AppIcons.Play,
                if (isPlaying) "Пауза" else "Играть",
                tint = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.size(40.dp),
            )
        }
    }
}

/** Wavy progress line with a thumb exactly at the playback position; tap or drag to seek. */
/**
 * Seek bar and times. The position changes every frame, so it is read only here:
 * this small part recomposes, the rest of the player screen (cover, glass buttons) doesn't.
 */
@Composable
private fun SeekSection(durationMs: Long, isPlaying: Boolean) {
    val posState = rememberPosition()
    var dragging by remember { mutableStateOf<Float?>(null) }
    val duration = durationMs.coerceAtLeast(1)
    val value = dragging ?: (posState.value.toFloat() / duration).coerceIn(0f, 1f)
    WavySeekBar(
        value = value,
        playing = isPlaying,
        enabled = durationMs > 0,
        onDrag = { dragging = it },
        onDragEnd = {
            dragging?.let { PlayerConnection.seekTo((it * duration).toLong()) }
            dragging = null
        },
    )
    Row(Modifier.fillMaxWidth()) {
        // Whole seconds only: the text changes once a second, not every frame.
        val shownSec by remember { derivedStateOf { posState.value / 1000 } }
        val shownPos = dragging?.let { (it * duration).toLong() } ?: (shownSec * 1000)
        Text(formatTime(shownPos), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.weight(1f))
        Text(formatTime(durationMs), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun WavySeekBar(
    value: Float,
    playing: Boolean,
    enabled: Boolean,
    onDrag: (Float) -> Unit,
    onDragEnd: () -> Unit,
) {
    val thumbColor = MaterialTheme.colorScheme.primary
    BoxWithConstraints(
        Modifier.fillMaxWidth().height(44.dp)
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures { offset ->
                    onDrag((offset.x / size.width).coerceIn(0f, 1f))
                    onDragEnd()
                }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectHorizontalDragGestures(
                    onDragStart = { offset -> onDrag((offset.x / size.width).coerceIn(0f, 1f)) },
                    onDragEnd = onDragEnd,
                    onDragCancel = onDragEnd,
                ) { change, _ ->
                    change.consume()
                    onDrag((change.position.x / size.width).coerceIn(0f, 1f))
                }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        val thumbWidth = 4.dp
        LinearWavyProgressIndicator(
            progress = { value },
            amplitude = { if (playing) 1f else 0f },
            modifier = Modifier.fillMaxWidth(),
        )
        Box(
            Modifier.offset(x = (maxWidth * value - thumbWidth / 2).coerceIn(0.dp, maxWidth - thumbWidth))
                .size(thumbWidth, 28.dp)
                .clip(CircleShape)
                .background(thumbColor)
        )
    }
}

@Composable
private fun ToggleIcon(icon: ImageVector, description: String, active: Boolean, onClick: () -> Unit) {
    if (active) {
        FilledIconButton(onClick = onClick, shapes = IconButtonDefaults.shapes()) { Icon(icon, description) }
    } else {
        IconButton(onClick = onClick, shapes = IconButtonDefaults.shapes()) {
            Icon(icon, description, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

// ---------- Shared bits ----------

@Composable
internal fun TopBar(title: String, onBack: (() -> Unit)? = null, actions: @Composable () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            IconButton(onClick = onBack, shapes = IconButtonDefaults.shapes()) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Назад")
            }
        } else {
            Spacer(Modifier.width(12.dp))
        }
        Text(
            title,
            style = MaterialTheme.typography.titleLargeEmphasized,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(start = 4.dp),
        )
        actions()
    }
}

/** Placeholder when there's no picture: a color from the name and the first letter. */
@Composable
internal fun LetterCover(seed: String, modifier: Modifier, small: Boolean = false) {
    val scheme = MaterialTheme.colorScheme
    val palette = listOf(
        scheme.primaryContainer to scheme.onPrimaryContainer,
        scheme.secondaryContainer to scheme.onSecondaryContainer,
        scheme.tertiaryContainer to scheme.onTertiaryContainer,
    )
    val (bg, fg) = palette[Math.floorMod(seed.hashCode(), palette.size)]
    Box(modifier.background(bg), contentAlignment = Alignment.Center) {
        if (small) {
            Icon(AppIcons.Note, null, tint = fg)
        } else {
            Text(
                seed.trim().firstOrNull()?.uppercase() ?: "♪",
                color = fg,
                style = MaterialTheme.typography.displayMediumEmphasized,
            )
        }
    }
}

private fun formatTime(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(total / 60, total % 60)
}

private fun tracksWord(n: Int) = plural(n, "трек", "трека", "треков")
private fun playlistsWord(n: Int) = plural(n, "плейлист", "плейлиста", "плейлистов")

private fun plural(n: Int, one: String, few: String, many: String): String {
    val mod100 = n % 100
    val mod10 = n % 10
    return when {
        mod100 in 11..14 -> many
        mod10 == 1 -> one
        mod10 in 2..4 -> few
        else -> many
    }
}

/** Live background behind the whole app (incl. under the status bar), in the playing track's colors. */
@Composable
fun AppLiveBackground() {
    val player by PlayerConnection.state.collectAsState()
    val live by Settings.liveBackground.collectAsState()
    // Fades in slowly when music starts (and out when it stops) instead of popping up.
    val shown by animateFloatAsState(
        if (live && player.hasMedia) 1f else 0f,
        tween(if (live && player.hasMedia) 1600 else 700, easing = FastOutSlowInEasing),
        label = "liveFade",
    )
    // Player and lyrics paint their own full-screen background on top: don't draw this one under them.
    if (shown <= 0.001f || IdleGuard.lyricsOpen || AppBackground.covered > 0) return
    val palette = rememberCoverPalette(
        player.coverLarge ?: player.coverSmall,
        listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.tertiary),
    )
    Box(Modifier.fillMaxSize().graphicsLayer { alpha = shown }) {
        LiveBackground(
            colors = palette,
            base = MaterialTheme.colorScheme.background,
            intensity = 0.5f,
            playing = player.isPlaying,
        )
    }
}

/** How many open screens fully cover the app's live background (it isn't drawn while > 0). */
object AppBackground {
    var covered by mutableIntStateOf(0)
}

/**
 * For screens with their own opaque full-screen background. Waits for the open animation
 * first, so the screen underneath doesn't lose its background while it is still visible.
 */
@Composable
fun HideAppBackgroundWhileOpen(afterMs: Long) {
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(afterMs)
        AppBackground.covered++
        try {
            kotlinx.coroutines.awaitCancellation()
        } finally {
            AppBackground.covered--
        }
    }
}

/**
 * Bass hits passed through a real spring (weight on a spring): on each kick it jumps up,
 * overshoots a little and settles. 0 when [enabled] is false. Updated every frame, so read
 * it only inside graphicsLayer / draw blocks.
 */
@Composable
private fun rememberBounce(enabled: Boolean): State<Float> {
    val value = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(enabled) {
        var x = value.floatValue
        var v = 0f
        var last = 0L
        val k = 420f // stiffness
        val c = 2f * 0.32f * kotlin.math.sqrt(k) // damping (< 1 = bouncy)
        while (true) {
            withFrameNanos { now ->
                val dt = if (last == 0L) 0f else ((now - last) / 1e9f).coerceAtMost(0.05f)
                last = now
                val target = if (enabled) LiveClock.bass else 0f
                // small steps so the spring stays stable on slow frames
                var left = dt
                while (left > 0f) {
                    val h = minOf(left, 0.008f)
                    v += (k * (target - x) - c * v) * h
                    x += v * h
                    left -= h
                }
                value.floatValue = x.coerceIn(-0.3f, 1.3f)
            }
            if (!enabled && kotlin.math.abs(x) < 0.001f && kotlin.math.abs(v) < 0.001f) {
                value.floatValue = 0f
                break
            }
        }
    }
    return value
}
