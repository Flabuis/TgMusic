@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.flabuis.tgmusic.ui

import android.app.Activity
import android.view.WindowManager
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.text.drawText
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.ColorUtils
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.palette.graphics.Palette
import com.flabuis.tgmusic.data.Karaoke
import com.flabuis.tgmusic.data.LyricLine
import com.flabuis.tgmusic.data.Settings
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.layout.offset
import com.flabuis.tgmusic.data.Lyrics
import com.flabuis.tgmusic.data.LyricsState
import com.flabuis.tgmusic.player.PlayerConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * "Radial shadow" like in Alight Motion, lit by the live background: the nearest glowing
 * blob is the light, and the line casts a shadow stretched away from it. The shadow turns
 * as the blob drifts and gets stronger when it's close and bright (bass hits).
 *
 * Cheap on purpose: the text is laid out once, and each frame only this one line redraws
 * a few faded copies of that layout. No blur, no recomposition.
 * [strength] 0..1 fades the effect in and out.
 */
@Composable
private fun RadialGlowText(
    text: String,
    color: Color,
    style: androidx.compose.ui.text.TextStyle,
    strength: Float,
    modifier: Modifier = Modifier,
    fontWeight: FontWeight? = null,
    /** Karaoke: characters sung so far (read while drawing only), painted over in [sungColor]. */
    sung: (() -> Float)? = null,
    sungColor: Color = color,
    sungGlow: Float = 1f,
) {
    val layout = remember { arrayOfNulls<androidx.compose.ui.text.TextLayoutResult>(1) }
    val origin = remember { FloatArray(2) }
    // Smoothed light: x, y (screen px) and shadow amount. NaN = not started yet.
    val smooth = remember { floatArrayOf(Float.NaN, Float.NaN, 0f) }
    val shadowSize by Settings.shadowSize.collectAsState()
    val shadowReach by Settings.shadowReach.collectAsState()
    Box(modifier) {
        Text(
            text,
            color = color,
            style = style,
            fontWeight = fontWeight,
            onTextLayout = { layout[0] = it },
            modifier = Modifier
                .onGloballyPositioned {
                    val p = it.positionInWindow()
                    origin[0] = p.x; origin[1] = p.y
                }
                .drawBehind {
                    // Only the sung line redraws every frame. Other lines must not even read
                    // the clock, or all of them (blurred ones too) redraw 60-120 times a second.
                    if (strength < 0.01f) return@drawBehind
                    // Reading the clock subscribes this draw to every frame.
                    LiveClock.time
                    val l = layout[0] ?: return@drawBehind
                    if (LiveLights.count == 0) return@drawBehind
                    // Text center in screen pixels.
                    val cx = origin[0] + size.width / 2f
                    val cy = origin[1] + size.height / 2f
                    // Blend all lights, the ones shining on us the most count the most
                    // (squared weights), so the light glides between blobs instead of jumping.
                    var wSum = 0f
                    var lx = 0f
                    var ly = 0f
                    var strongest = 0f
                    for (i in 0 until LiveLights.count) {
                        val dx = cx - LiveLights.x[i]
                        val dy = cy - LiveLights.y[i]
                        val d = kotlin.math.sqrt(dx * dx + dy * dy)
                        val reach = (1f - d / (LiveLights.radius[i] * shadowReach)).coerceIn(0f, 1f)
                        val light = reach * LiveLights.power[i]
                        val w = light * light
                        wSum += w
                        lx += LiveLights.x[i] * w
                        ly += LiveLights.y[i] * w
                        if (light > strongest) strongest = light
                    }
                    val targetAmount = if (wSum > 1e-5f) (strongest * 1.6f).coerceAtMost(1f) else 0f
                    if (wSum > 1e-5f) {
                        lx /= wSum
                        ly /= wSum
                        if (smooth[0].isNaN()) { smooth[0] = lx; smooth[1] = ly }
                        // ~0.4 s to catch up with where the light moved
                        smooth[0] += (lx - smooth[0]) * 0.06f
                        smooth[1] += (ly - smooth[1]) * 0.06f
                    }
                    // Strength follows slowly too: no flicker on every kick.
                    smooth[2] += (targetAmount - smooth[2]) * 0.05f
                    val amount = smooth[2] * strength
                    if (amount < 0.02f || smooth[0].isNaN()) return@drawBehind
                    // Light position in this text's own coordinates: scaling around it
                    // pushes copies away from the light, which is exactly a radial shadow.
                    val pivot = androidx.compose.ui.geometry.Offset(
                        smooth[0] - origin[0],
                        smooth[1] - origin[1],
                    )
                    val copies = 8
                    for (i in copies downTo 1) {
                        val k = i / copies.toFloat()
                        val sc = 1f + 0.08f * shadowSize * k
                        scale(sc, sc, pivot) {
                            drawText(l, color = Color.Black.copy(alpha = amount * 0.16f * (1.1f - k)))
                        }
                    }
                }
                .drawWithContent {
                    drawContent()
                    val fill = sung ?: return@drawWithContent
                    val l = layout[0] ?: return@drawWithContent
                    drawSung(l, fill(), sungColor, sungGlow * (1f - 0.6f * strength))
                },
        )
    }
}

/**
 * Paints the sung part of a line over it: whole visual lines that are done, and the current
 * one up to the sung character with a short soft edge. The sung words glow, and the word
 * being sung right now glows the most, so it's easy to see where the singer is.
 * [glow] 0..1 fades the glow (the line that was just sung lets it go smoothly).
 */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawSung(
    l: androidx.compose.ui.text.TextLayoutResult,
    chars: Float,
    color: Color,
    glow: Float,
) {
    if (chars <= 0f) return
    val text = l.layoutInput.text
    val len = text.length
    if (len == 0) return
    val soft = if (glow > 0.01f) androidx.compose.ui.graphics.Shadow(color.copy(alpha = 0.55f * glow), blurRadius = 10.dp.toPx() * glow) else null
    if (chars >= len) {
        drawText(l, color = color, shadow = soft)
        return
    }
    val idx = chars.toInt().coerceIn(0, len - 1)
    val box = l.getBoundingBox(idx)
    val x = box.left + box.width * (chars - idx)
    val current = l.getLineForOffset(idx)
    val edge = 12.dp.toPx()
    val front = Brush.horizontalGradient(listOf(color, color.copy(alpha = 0f)), startX = x - edge / 2, endX = x + edge / 2)
    for (ln in 0..current) {
        val top = l.getLineTop(ln)
        val bottom = l.getLineBottom(ln)
        if (ln < current) {
            clipRect(left = 0f, top = top, right = size.width, bottom = bottom) { drawText(l, color = color, shadow = soft) }
        } else {
            clipRect(left = 0f, top = top, right = x + edge / 2, bottom = bottom) {
                drawText(l, brush = front, shadow = soft)
            }
        }
    }
    // the word being sung: a second, stronger glow over just that word
    if (glow > 0.01f) {
        var start = idx
        while (start > 0 && !text[start - 1].isWhitespace()) start--
        if (l.getLineForOffset(start) == current) {
            val left = l.getBoundingBox(start).left
            clipRect(left = left - edge, top = l.getLineTop(current), right = x + edge / 2, bottom = l.getLineBottom(current)) {
                drawText(
                    l,
                    brush = front,
                    shadow = androidx.compose.ui.graphics.Shadow(color.copy(alpha = 0.9f * glow), blurRadius = 18.dp.toPx() * glow),
                )
            }
        }
    }
}

/** Not-yet-sung part of a karaoke line: a dark, fully opaque shade of the text color. */
private fun unsungColor(text: Color): Color = lerp(text, Color.Black, 0.62f).copy(alpha = 1f)

/** Index of the line being sung right now (-1 before the first line). */
private fun activeLine(lines: List<LyricLine>, posMs: Long): Int =
    lines.indexOfLast { it.timeMs <= posMs + 250 }

/** Deep color picked from the album cover, like Spotify's lyrics background. */
@Composable
fun rememberCoverColor(fileId: Int?, fallback: Color): Color {
    var picked by remember(fileId) { mutableStateOf<Color?>(null) }
    LaunchedEffect(fileId) {
        val id = fileId ?: return@LaunchedEffect
        val bmp = try { ImageCache.load(id) } catch (e: Exception) { null } ?: return@LaunchedEffect
        picked = withContext(Dispatchers.Default) {
            val p = Palette.from(bmp.asAndroidBitmap()).generate()
            val rgb = (p.darkVibrantSwatch ?: p.vibrantSwatch ?: p.darkMutedSwatch ?: p.dominantSwatch)?.rgb
            rgb?.let { Color(ColorUtils.blendARGB(it, android.graphics.Color.BLACK, 0.35f)) }
        }
    }
    return animateColorAsState(picked ?: fallback, tween(600), label = "coverColor").value
}

/** The lyrics screen already shows the text, so the idle screen stays off while it's open. */
object IdleGuard {
    var lyricsOpen by mutableStateOf(false)
}

// ---------- Full-screen lyrics ----------

@Composable
fun LyricsScreen(onClose: () -> Unit) {
    DisposableEffect(Unit) {
        IdleGuard.lyricsOpen = true
        onDispose { IdleGuard.lyricsOpen = false }
    }
    val s by PlayerConnection.state.collectAsState()
    val allLyrics by Lyrics.state.collectAsState()
    val lyrics = Lyrics.stateFor(allLyrics, s.mediaId)
    // Position changes every frame: pass it down as State so only what really needs it redraws.
    val posState = rememberPosition()
    val bg = rememberCoverColor(s.coverLarge ?: s.coverSmall, MaterialTheme.colorScheme.primaryContainer)

    // Own lyrics editor for this exact track; closes if the track changes under it.
    var editingId by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(s.mediaId) { if (editingId != null && editingId != s.mediaId) editingId = null }
    val editId = editingId
    if (editId != null) {
        val ready = lyrics as? LyricsState.Ready
        LyricsEditor(
            mediaId = editId,
            initialText = ready?.synced?.joinToString("\n") { it.text } ?: ready?.plain.orEmpty(),
            initialTimes = ready?.synced?.map { it.timeMs },
            hasCustom = ready?.custom == true,
            onClose = { editingId = null },
        )
        return
    }

    val live by Settings.liveBackground.collectAsState()
    val palette = rememberCoverPalette(s.coverLarge ?: s.coverSmall, listOf(bg))
    // Darker base so the glowing blobs stand out, like the player screen.
    if (live) LiveBackground(colors = palette, base = lerp(bg, Color.Black, 0.45f), intensity = 1f, playing = s.isPlaying, publishLights = true)
    Column(Modifier.fillMaxSize().background(if (live) Color.Transparent else bg)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose, shapes = IconButtonDefaults.shapes()) {
                Icon(AppIcons.Down, "Свернуть", tint = Color.White)
            }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(s.title, color = Color.White, style = MaterialTheme.typography.titleSmallEmphasized, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(s.artist, color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (s.mediaId != null && lyrics !is LyricsState.Loading) {
                IconButton(onClick = { editingId = s.mediaId }, shapes = IconButtonDefaults.shapes()) {
                    Icon(AppIcons.Edit, "Свой текст", tint = Color.White)
                }
            } else {
                Spacer(Modifier.width(48.dp))
            }
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (val l = lyrics) {
                LyricsState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    LoadingIndicator(Modifier.size(64.dp), color = Color.White)
                }
                LyricsState.NotFound, LyricsState.None -> Column(
                    Modifier.fillMaxSize().padding(32.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        "Текст для этого трека не нашёлся",
                        color = Color.White.copy(alpha = 0.8f),
                        style = MaterialTheme.typography.titleMediumEmphasized,
                        textAlign = TextAlign.Center,
                    )
                    if (s.mediaId != null) {
                        Spacer(Modifier.height(20.dp))
                        androidx.compose.material3.Button(
                            onClick = { editingId = s.mediaId },
                            shapes = androidx.compose.material3.ButtonDefaults.shapes(),
                            colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                                containerColor = Color.White,
                                contentColor = Color.Black,
                            ),
                        ) {
                            Icon(AppIcons.Edit, null)
                            Spacer(Modifier.width(8.dp))
                            Text("Сделать свой")
                        }
                    }
                }
                is LyricsState.Ready -> {
                    val synced = l.synced
                    if (synced != null) {
                        androidx.compose.runtime.key(s.mediaId) { SyncedLyrics(synced, posState, glow = live) }
                    } else {
                        PlainLyrics(l.plain.orEmpty())
                    }
                }
            }
        }

        // Thin progress at the bottom, like Spotify. Read inside the lambda: redraw only, no recomposition.
        val duration = s.durationMs
        LinearWavyProgressIndicator(
            progress = { if (duration > 0) (posState.value.toFloat() / duration).coerceIn(0f, 1f) else 0f },
            amplitude = { if (s.isPlaying) 1f else 0f },
            color = Color.White,
            trackColor = Color.White.copy(alpha = 0.25f),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 20.dp),
        )
    }
}

/** Text color picked in Customization (or a bright color from the cover). */
@Composable
fun rememberLyricsColor(): Color {
    val chosen by Settings.lyricsColor.collectAsState()
    val s by PlayerConnection.state.collectAsState()
    if (chosen != 0) return Color(chosen)
    val palette = rememberCoverPalette(s.coverLarge ?: s.coverSmall, listOf(Color.White))
    // brighten the cover color so it reads well on the dark background
    return lerp(palette.first(), Color.White, 0.35f)
}

@Composable
private fun SyncedLyrics(lines: List<LyricLine>, posState: androidx.compose.runtime.State<Long>, glow: Boolean) {
    // Recompose only when the line changes, not on every frame.
    val active by remember(lines) { androidx.compose.runtime.derivedStateOf { activeLine(lines, posState.value) } }
    val textColor = rememberLyricsColor()
    val karaoke by Settings.karaoke.collectAsState()
    // the song's own singing pace, measured once per lyrics
    val tempo = remember(lines) { Karaoke.tempo(lines) }
    val listState = rememberLazyListState()
    val dragged by listState.interactionSource.collectIsDraggedAsState()
    var lastUserScroll by remember { mutableLongStateOf(0L) }
    LaunchedEffect(dragged) { if (dragged) lastUserScroll = System.currentTimeMillis() }

    // Follow the song, unless the user scrolled by hand in the last few seconds.
    // Glide to the line with a smooth curve instead of jumping.
    LaunchedEffect(active) {
        if (active < 0 || System.currentTimeMillis() - lastUserScroll <= 3000) return@LaunchedEffect
        val info = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == active }
        if (info != null) {
            listState.animateScrollBy(info.offset.toFloat(), tween(750, easing = FastOutSlowInEasing))
        } else {
            listState.animateScrollToItem(active)
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(top = maxHeight * 0.3f, bottom = maxHeight * 0.6f),
            modifier = Modifier.fillMaxSize(),
        ) {
            itemsIndexed(lines) { index, line ->
                val isActive = index == active
                val distance = if (active < 0) index + 1 else kotlin.math.abs(index - active)
                // Spotify look: sung line white, already sung dimmed, upcoming dark.
                val color by animateColorAsState(
                    when {
                        // karaoke: the line starts dim and fills up as it's sung
                        // solid, not see-through: the radial shadow behind must not show through the letters
                        isActive && karaoke -> unsungColor(textColor)
                        isActive -> textColor
                        index < active -> textColor.copy(alpha = 0.5f)
                        else -> Color.Black.copy(alpha = 0.55f)
                    },
                    tween(450),
                    label = "lineColor",
                )
                val scale by animateFloatAsState(
                    if (isActive) 1f else 0.93f,
                    spring(dampingRatio = 0.55f, stiffness = 260f),
                    label = "lineScale",
                )
                // Lines further from the current one get softly blurred (Android 12+).
                val blur by animateDpAsState(
                    when (distance) {
                        0 -> 0.dp
                        1 -> 1.5.dp
                        2 -> 2.5.dp
                        else -> 3.5.dp
                    },
                    tween(500),
                    label = "lineBlur",
                )
                // Active line rises a little into place.
                val lift by animateFloatAsState(if (isActive) 0f else 6f, spring(dampingRatio = 0.6f), label = "lineLift")
                // Radial glow on the sung line only, when the live background is on.
                val glowStrength by animateFloatAsState(if (isActive && glow) 1f else 0f, tween(450), label = "lineGlow")
                // the line just sung keeps its fill and fades to "already sung", no jump
                val sungColor by animateColorAsState(
                    if (isActive) textColor else textColor.copy(alpha = 0.5f),
                    tween(450),
                    label = "sungColor",
                )
                val sungGlow by animateFloatAsState(if (isActive) 1f else 0f, tween(450), label = "sungGlow")
                val nextMs = lines.getOrNull(index + 1)?.timeMs
                RadialGlowText(
                    line.text.ifBlank { "♪" },
                    color = color,
                    style = MaterialTheme.typography.headlineSmallEmphasized,
                    strength = glowStrength,
                    fontWeight = FontWeight.Bold,
                    sung = when {
                        !karaoke || line.text.isBlank() -> null
                        isActive -> ({ Karaoke.sungChars(line, nextMs, posState.value, tempo) })
                        index == active - 1 -> ({ Float.MAX_VALUE })
                        else -> null
                    },
                    sungColor = sungColor,
                    sungGlow = sungGlow,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { PlayerConnection.seekTo(line.timeMs) }
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                            translationY = lift * density
                            transformOrigin = TransformOrigin(0f, 0.5f)
                        }
                        .blur(blur, BlurredEdgeTreatment.Unbounded)
                        .padding(horizontal = 24.dp, vertical = 10.dp),
                )
            }
        }
    }
}

@Composable
private fun PlainLyrics(text: String) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp)) {
        Text(
            "Без синхронизации",
            color = Color.White.copy(alpha = 0.6f),
            style = MaterialTheme.typography.labelLarge,
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text,
            color = rememberLyricsColor(),
            style = MaterialTheme.typography.titleLargeEmphasized,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(120.dp))
    }
}

// ---------- Idle screen ----------

/**
 * After 20 seconds without touches (app open, music loaded) the screen goes dark
 * and shows the current lyric line. A tap brings everything back.
 */
@Composable
fun IdleOverlay(content: @Composable () -> Unit) {
    var lastTouch by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var idle by remember { mutableStateOf(false) }
    val s by PlayerConnection.state.collectAsState()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val lifecycleState by lifecycle.currentStateFlow.collectAsState()
    val resumed = lifecycleState.isAtLeast(Lifecycle.State.RESUMED)

    val lyricsOpen = IdleGuard.lyricsOpen
    LaunchedEffect(lastTouch, s.hasMedia, resumed, lyricsOpen) {
        if (!resumed || lyricsOpen) {
            idle = false
            return@LaunchedEffect
        }
        if (!s.hasMedia || idle) return@LaunchedEffect
        delay(20_000)
        idle = true
    }

    Box(
        Modifier.fillMaxSize().pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    awaitPointerEvent(PointerEventPass.Initial)
                    if (!idle) lastTouch = System.currentTimeMillis()
                }
            }
        }
    ) {
        content()
        AnimatedVisibility(
            visible = idle,
            enter = fadeIn(tween(450)),
            exit = fadeOut(tween(350)),
        ) {
            IdleScreen(
                onWake = {
                    idle = false
                    lastTouch = System.currentTimeMillis()
                },
                enterModifier = Modifier.animateEnterExit(
                    enter = slideInVertically(spring(dampingRatio = 0.8f, stiffness = 200f)) { it / 8 } +
                        fadeIn(tween(400, delayMillis = 150)),
                    exit = fadeOut(tween(200)),
                ),
            )
        }
    }
}

@Composable
private fun IdleScreen(onWake: () -> Unit, enterModifier: Modifier) {
    val s by PlayerConnection.state.collectAsState()
    val allLyrics by Lyrics.state.collectAsState()
    val lyrics = Lyrics.stateFor(allLyrics, s.mediaId)
    val posState = rememberPosition()
    val context = LocalContext.current

    // Screen brightness stays as it is; only keep the screen awake while music plays.
    DisposableEffect(s.isPlaying) {
        val window = (context as? Activity)?.window
        if (s.isPlaying) window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }

    Box(
        Modifier.fillMaxSize()
            .background(Color.Black)
            // Swallow every touch so nothing underneath reacts; wake up when the finger lifts.
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        event.changes.forEach { it.consume() }
                        if (event.changes.none { it.pressed }) onWake()
                    }
                }
            },
    ) {
        val live by Settings.liveBackground.collectAsState()
        if (live) {
            val palette = rememberCoverPalette(s.coverLarge ?: s.coverSmall, listOf(Color(0xFF4C2C8F), Color(0xFF0E4A7A)))
            LiveBackground(colors = palette, base = Color.Black, intensity = 0.45f, playing = s.isPlaying, idle = true, publishLights = true)
        }
        // Text slowly wanders a few dp so no pixel stays lit in one place (OLED burn-in).
        // Applied in graphicsLayer: sub-pixel smooth, and the screen doesn't recompose every frame.
        val drift = rememberInfiniteTransition(label = "drift")
        val dx = drift.animateFloat(-10f, 10f, infiniteRepeatable(tween(47_000), RepeatMode.Reverse), label = "dx")
        val dy = drift.animateFloat(-14f, 14f, infiniteRepeatable(tween(61_000), RepeatMode.Reverse), label = "dy")
        Column(
            enterModifier.fillMaxSize()
                .graphicsLayer {
                    translationX = dx.value * density
                    translationY = dy.value * density
                }
                .padding(horizontal = 32.dp, vertical = 48.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Spacer(Modifier.weight(1f))
            val idleText = rememberLyricsColor()
            val karaoke by Settings.karaoke.collectAsState()
            val synced = (lyrics as? LyricsState.Ready)?.synced
            val tempo = remember(synced) { synced?.let { Karaoke.tempo(it) } ?: Karaoke.DEFAULT_SYLLABLE_MS }
            if (synced != null) {
                val active by remember(synced) { androidx.compose.runtime.derivedStateOf { activeLine(synced, posState.value) } }
                AnimatedContent(
                    targetState = active,
                    transitionSpec = {
                        (slideInVertically(tween(300)) { it / 2 } + fadeIn(tween(300))) togetherWith
                            (slideOutVertically(tween(250)) { -it / 2 } + fadeOut(tween(200)))
                    },
                    label = "idleLine",
                ) { i ->
                    Column {
                        // Same radial glow as on the lyrics screen, only on the current line.
                        val line = synced.getOrNull(i)
                        val sing = karaoke && line != null && line.text.isNotBlank()
                        RadialGlowText(
                            line?.text?.ifBlank { "♪" } ?: "♪",
                            color = if (sing) unsungColor(idleText) else idleText,
                            style = MaterialTheme.typography.displaySmallEmphasized,
                            strength = if (live) 1f else 0f,
                            fontWeight = FontWeight.Bold,
                            sung = if (sing && line != null) {
                                val nextMs = synced.getOrNull(i + 1)?.timeMs
                                ({ Karaoke.sungChars(line, nextMs, posState.value, tempo) })
                            } else null,
                            sungColor = idleText,
                        )
                        synced.getOrNull(i + 1)?.let {
                            Spacer(Modifier.height(16.dp))
                            Text(
                                it.text.ifBlank { "♪" },
                                color = idleText.copy(alpha = 0.3f),
                                style = MaterialTheme.typography.headlineSmallEmphasized,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
            } else {
                Text(s.title, color = idleText, style = MaterialTheme.typography.displaySmallEmphasized, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                Text(s.artist, color = Color.White.copy(alpha = 0.5f), style = MaterialTheme.typography.headlineSmall)
            }
            Spacer(Modifier.weight(1f))

            Row(verticalAlignment = Alignment.CenterVertically) {
                TdImage(s.coverSmall, null, Modifier.size(44.dp).clip(RoundedCornerShape(12.dp))) {
                    LetterCover(s.title, Modifier.fillMaxSize(), small = true)
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(s.title, color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.bodyLargeEmphasized, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(s.artist, color = Color.White.copy(alpha = 0.45f), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Spacer(Modifier.height(12.dp))
            val duration = s.durationMs
            LinearWavyProgressIndicator(
                progress = { if (duration > 0) (posState.value.toFloat() / duration).coerceIn(0f, 1f) else 0f },
                amplitude = { if (s.isPlaying) 1f else 0f },
                color = Color.White.copy(alpha = 0.7f),
                trackColor = Color.White.copy(alpha = 0.15f),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "Нажми, чтобы вернуться",
                color = Color.White.copy(alpha = 0.3f),
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
        }
    }
}
