@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)

package com.flabuis.tgmusic.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.flabuis.tgmusic.data.Downloads
import com.flabuis.tgmusic.data.Library
import com.flabuis.tgmusic.data.MixCurves
import com.flabuis.tgmusic.data.MixEdit
import com.flabuis.tgmusic.data.MixEdits
import com.flabuis.tgmusic.data.MixParam
import com.flabuis.tgmusic.data.MixStyle
import com.flabuis.tgmusic.data.Pt
import com.flabuis.tgmusic.data.Settings
import com.flabuis.tgmusic.data.Track
import com.flabuis.tgmusic.player.MixAnalyzer
import com.flabuis.tgmusic.player.MixControl
import com.flabuis.tgmusic.player.MixPlan
import com.flabuis.tgmusic.player.MixPlanner
import com.flabuis.tgmusic.player.PlayerConnection
import com.flabuis.tgmusic.player.TrackInfo
import com.flabuis.tgmusic.player.Wave
import kotlin.math.hypot
import kotlin.math.roundToInt

/** Two neighbouring tracks of the queue: the transition goes from [fromId] into [toId]. */
data class MixPair(
    val fromId: String,
    val fromTitle: String,
    val fromArtist: String,
    val fromCover: Int?,
    val fromDuration: Long,
    val toId: String,
    val toTitle: String,
    val toArtist: String,
    val toCover: Int?,
)

private val VolumeColor = Color(0xFF4FC3F7)
private val BassColor = Color(0xFFFFD54F)
private val HighsColor = Color(0xFFF48FB1)
private val WaveFull = Color(0xFF3949AB)
private val WaveBass = Color(0xFFE0893A)
private val WaveCore = Color(0xFFECE3D0)
private val Playhead = Color(0xFF4CE65C)

private fun MixParam.color() = when (this) {
    MixParam.VOLUME -> VolumeColor
    MixParam.BASS -> BassColor
    MixParam.HIGHS -> HighsColor
}

/** Part of the track around the transition shown on each side of it (share of its length). */
private const val PAD = 0.25f

/**
 * Transition editor, like Mix in Spotify: both waves one above the other, lines for volume,
 * bass and highs of each track, length in bars, presets. Drag the waves to move the
 * transition, drag the points to reshape a line. "▶" plays it; changes are heard live.
 */
@Composable
fun MixEditorScreen(start: MixPair, onBack: () -> Unit) {
    // the second track can be swapped for any downloaded one
    var pair by remember { mutableStateOf(start) }
    var picking by remember { mutableStateOf(false) }
    val ui by PlayerConnection.state.collectAsState()
    if (picking) {
        MixTrackPicker(
            exclude = pair.fromId,
            onDismiss = { picking = false },
            onPick = { t ->
                picking = false
                // so the transition really plays: the chosen track goes next in the queue
                if (ui.nextMediaId != t.mediaId) PlayerConnection.playNext(t)
                pair = pair.copy(toId = t.mediaId, toTitle = t.title, toArtist = t.artist, toCover = t.coverSmall)
            },
        )
    }
    val infos by MixAnalyzer.infos.collectAsState()
    val a = infos[pair.fromId]
    val b = infos[pair.toId]
    LaunchedEffect(pair.toId) {
        MixAnalyzer.request(pair.fromId, prefetch = true, urgent = true)
        MixAnalyzer.request(pair.toId, prefetch = true, urgent = true)
    }
    val waveA by produceState<Wave?>(null, a) { if (a != null) value = MixAnalyzer.wave(pair.fromId) }
    val waveB by produceState<Wave?>(null, b) { if (b != null) value = MixAnalyzer.wave(pair.toId) }

    val savedEdits by MixEdits.saved.collectAsState()
    val saved = savedEdits["${pair.fromId}>${pair.toId}"]
    var edit by remember(pair.toId) { mutableStateOf(saved ?: MixEdit()) }
    // the player hears the unsaved version while the editor is open
    LaunchedEffect(edit, pair.toId) { MixEdits.draft = Triple(pair.fromId, pair.toId, edit) }
    DisposableEffect(Unit) { onDispose { MixEdits.draft = null } }

    val globalStyle by Settings.mixStyle.collectAsState()
    val plan = if (a != null && b != null) {
        MixPlanner.plan(pair.fromId, pair.toId, pair.fromDuration.takeIf { it > 0 } ?: a.endMs, a, b, globalStyle, edit)
    } else null
    var param by remember { mutableStateOf(MixParam.VOLUME) }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack, shapes = IconButtonDefaults.shapes()) { Icon(AppIcons.Close, "Закрыть") }
            Text(
                "Переход",
                style = MaterialTheme.typography.titleLargeEmphasized,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (saved != null || edit != MixEdit()) {
                IconButton(
                    onClick = {
                        edit = MixEdit()
                        MixEdits.remove(pair.fromId, pair.toId)
                    },
                    shapes = IconButtonDefaults.shapes(),
                ) { Icon(AppIcons.Undo, "Сбросить") }
            }
            Button(
                onClick = {
                    MixEdits.save(pair.fromId, pair.toId, edit)
                    if (!Settings.mixOn.value) Settings.setMixOn(true)
                },
                enabled = edit != saved,
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier.padding(end = 8.dp),
            ) { Text(if (edit == saved) "Сохранено" else "Сохранить") }
        }

        Column(Modifier.verticalScroll(rememberScrollState())) {
            TrackRow(pair.fromTitle, pair.fromArtist, pair.fromCover, a, a?.endMs ?: pair.fromDuration)
            when {
                a == null || b == null -> Box(Modifier.fillMaxWidth().height(340.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        LoadingIndicator()
                        Spacer(Modifier.height(12.dp))
                        val failed by MixAnalyzer.failed.collectAsState()
                        val bad = listOfNotNull(
                            pair.fromTitle.takeIf { a == null && pair.fromId in failed },
                            pair.toTitle.takeIf { b == null && pair.toId in failed },
                        )
                        val waiting = listOfNotNull(
                            pair.fromTitle.takeIf { a == null && pair.fromId !in failed },
                            pair.toTitle.takeIf { b == null && pair.toId !in failed },
                        )
                        Text(
                            if (bad.isNotEmpty()) "Не получилось разобрать: ${bad.joinToString(", ")}. Попробуй выбрать другой трек."
                            else "Разбираю: ${waiting.joinToString(", ")}.\nТемп, биты, тональность. Если трек не скачан, сначала скачаю.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(horizontal = 32.dp),
                        )
                    }
                }
                plan == null -> Box(Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) {
                    Text("Трек слишком короткий для перехода", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                else -> key(pair.toId) { WaveEditor(pair, plan, waveA, waveB, edit, param, onEdit = { edit = it }) }
            }
            TrackRow(pair.toTitle, pair.toArtist, pair.toCover, b, b?.endMs ?: 0L, onClick = { picking = true })

            if (plan != null) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "Пресеты",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                )
                Row(
                    Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf(MixStyle.AUTO, MixStyle.CUSTOM, MixStyle.FADE, MixStyle.RISE, MixStyle.BLEND, MixStyle.ECHO).forEach { st ->
                        val label = if (st == MixStyle.AUTO && edit.style == MixStyle.AUTO) "Авто · ${plan.style.title}" else st.title
                        FilterChip(
                            selected = edit.style == st,
                            onClick = {
                                val bars = barsOf(edit, plan)
                                edit = if (st == MixStyle.CUSTOM && edit.style != MixStyle.CUSTOM) {
                                    edit.copy(style = st, bars = bars, curves = MixCurves.of(plan.style))
                                } else edit.copy(style = st, bars = bars)
                            },
                            label = { Text(label) },
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                MixParam.entries.forEach { p ->
                    ParamRow(
                        p, selected = param == p, custom = edit.style == MixStyle.CUSTOM,
                        onSelect = { param = p },
                        onShape = { shape ->
                            val base = shownCurves(edit, plan)
                            val curves = base + mapOf(
                                MixEdit.key(false, p) to MixCurves.shape(shape, false),
                                MixEdit.key(true, p) to MixCurves.shape(shape, true),
                            )
                            edit = edit.copy(style = MixStyle.CUSTOM, bars = barsOf(edit, plan), curves = curves)
                            param = p
                        },
                    )
                }
                Text(
                    "Тяни волны влево-вправо, чтобы сдвинуть переход по битам. " +
                        "Точки на линиях выбранного параметра можно двигать, тогда пресет станет «Своё». " +
                        "Пока редактор открыт, плеер играет переход с твоими изменениями.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(20.dp),
                )
            }
        }
    }
}

private fun barsOf(edit: MixEdit, plan: MixPlan): Int =
    edit.bars.takeIf { it > 0 } ?: MixPlanner.defaultBars(plan.style)

/** Lines on screen: hand-drawn ones for "Своё", otherwise the preset's. */
private fun shownCurves(edit: MixEdit, plan: MixPlan): Map<String, List<Pt>> =
    if (edit.style == MixStyle.CUSTOM) MixCurves.of(MixStyle.FADE) + edit.curves else MixCurves.of(plan.style)

@Composable
private fun TrackRow(
    title: String,
    artist: String,
    cover: Int?,
    info: TrackInfo?,
    durationMs: Long,
    onClick: (() -> Unit)? = null,
) {
    Row(
        Modifier.fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TdImage(cover, null, Modifier.size(52.dp).clip(RoundedCornerShape(12.dp))) {
            LetterCover(title, Modifier.fillMaxSize(), small = true)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                if (onClick != null) "$artist · сменить ▾" else artist,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(
                if (info != null && info.bpm > 0f) "${(info.bpm + 0.5f).toInt()} bpm" else "— bpm",
                style = MaterialTheme.typography.labelLarge,
            )
            Spacer(Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                val camelot = info?.camelot.orEmpty()
                if (camelot.isNotEmpty()) {
                    val num = camelot.dropLast(1).toIntOrNull() ?: 1
                    Surface(shape = RoundedCornerShape(6.dp), color = Color.hsv((num - 1) * 30f, 0.5f, 0.95f)) {
                        Text(
                            camelot,
                            color = Color.Black,
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                }
                if (durationMs > 0) {
                    val s = durationMs / 1000
                    Text(
                        "%d:%02d".format(s / 60, s % 60),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun ParamRow(
    p: MixParam,
    selected: Boolean,
    custom: Boolean,
    onSelect: () -> Unit,
    onShape: (MixCurves.Shape) -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(if (selected) MaterialTheme.colorScheme.surfaceContainerHigh else Color.Transparent)
            .clickable(onClick = onSelect)
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(4.dp, 22.dp).clip(RoundedCornerShape(2.dp)).background(p.color()))
        Spacer(Modifier.width(12.dp))
        Text(p.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        Box {
            Text(
                (if (custom) "Своё" else "Как в пресете") + " ▾",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { menu = true }.padding(6.dp),
            )
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                MixCurves.Shape.entries.forEach { s ->
                    DropdownMenuItem(text = { Text(s.title) }, onClick = { menu = false; onShape(s) })
                }
            }
        }
    }
}

@Composable
private fun WaveEditor(
    pair: MixPair,
    plan: MixPlan,
    waveA: Wave?,
    waveB: Wave?,
    edit: MixEdit,
    param: MixParam,
    onEdit: (MixEdit) -> Unit,
) {
    val curves = shownCurves(edit, plan)
    val ui by PlayerConnection.state.collectAsState()
    val beat = if (plan.beatMs > 0f) plan.beatMs else MixPlanner.FALLBACK_BEAT

    // green line: where the playback is, in transition units (0..1)
    var head by remember { mutableFloatStateOf(-9f) }
    val curUi by rememberUpdatedState(ui)
    val curPlan by rememberUpdatedState(plan)
    LaunchedEffect(Unit) {
        while (true) {
            withFrameNanos { }
            val p = curPlan
            val pos = PlayerConnection.positionMs.toFloat()
            head = when (curUi.mediaId) {
                pair.fromId -> (pos - p.startAt) / p.length
                pair.toId -> (pos - p.nextStart) / p.speed / p.length
                else -> -9f
            }
        }
    }
    // The playhead moves every frame; recompose only when "previewing" itself flips.
    val previewing by remember { derivedStateOf { curUi.isPlaying && head in -0.6f..1.3f } }

    val latestEdit by rememberUpdatedState(edit)
    val latestCurves by rememberUpdatedState(curves)
    val latestParam by rememberUpdatedState(param)
    val handleColor = MaterialTheme.colorScheme.surface
    val windowColor = MaterialTheme.colorScheme.surfaceContainerHigh

    Box(Modifier.fillMaxWidth().height(372.dp)) {
        Canvas(
            Modifier.fillMaxSize().pointerInput(Unit) {
                var drag: Pair<Boolean, Int>? = null
                var shiftStart = 0
                var accX = 0f
                detectDragGestures(
                    onDragStart = { pos ->
                        val g = Geometry(size.width.toFloat(), size.height.toFloat(), density)
                        accX = 0f
                        shiftStart = latestEdit.shiftBeats
                        drag = null
                        var best = 28.dp.toPx()
                        for (new in listOf(false, true)) {
                            val line = latestCurves[MixEdit.key(new, latestParam)] ?: continue
                            line.forEachIndexed { i, pt ->
                                val d = hypot(pos.x - g.x(pt.x), pos.y - g.y(new, pt.y))
                                if (d < best) { best = d; drag = new to i }
                            }
                        }
                    },
                    onDrag = { change, amount ->
                        change.consume()
                        val g = Geometry(size.width.toFloat(), size.height.toFloat(), density)
                        val d = drag
                        val e = latestEdit
                        if (d != null) {
                            val (new, i) = d
                            val key = MixEdit.key(new, latestParam)
                            val line = latestCurves[key] ?: return@detectDragGestures
                            val x = when (i) {
                                0 -> 0f
                                line.lastIndex -> 1f
                                else -> g.tOf(change.position.x).coerceIn(line[i - 1].x + 0.01f, line[i + 1].x - 0.01f)
                            }
                            val y = g.valueOf(new, change.position.y)
                            val newLine = line.toMutableList().also { it[i] = Pt(x, y) }
                            onEdit(e.copy(
                                style = MixStyle.CUSTOM,
                                bars = barsOf(e, curPlan),
                                curves = latestCurves + (key to newLine),
                            ))
                        } else {
                            // dragging the waves left = transition later in the old track
                            accX += amount.x
                            val pxPerBeat = g.span * beat / curPlan.length
                            val shift = shiftStart - (accX / pxPerBeat).roundToInt()
                            if (shift != e.shiftBeats) onEdit(e.copy(shiftBeats = shift))
                        }
                    },
                    onDragEnd = { drag = null },
                )
            },
        ) {
            val g = Geometry(size.width, size.height, density)
            // the transition window
            drawRoundRect(
                windowColor.copy(alpha = 0.7f),
                topLeft = Offset(g.x(0f), 0f),
                size = Size(g.x(1f) - g.x(0f), g.bottom),
                cornerRadius = CornerRadius(20.dp.toPx()),
            )
            // beat grid, stronger on bars
            val beats = (plan.length / beat).toInt()
            for (k in 0..beats) {
                val x = g.x(k * beat / plan.length)
                drawLine(
                    Color.White.copy(alpha = if (k % 4 == 0) 0.16f else 0.05f),
                    Offset(x, 0f), Offset(x, g.bottom), strokeWidth = 1.dp.toPx(),
                )
            }
            // waves
            drawWave(g, waveA, new = false) { t -> plan.startAt + t * plan.length }
            drawWave(g, waveB, new = true) { t -> plan.nextStart + t * plan.length * plan.speed }
            // lines: the chosen parameter on top, thicker, with handles
            val order = MixParam.entries.sortedBy { it == param }
            for (p in order) for (new in listOf(false, true)) {
                val line = curves[MixEdit.key(new, p)] ?: continue
                val path = Path()
                line.forEachIndexed { i, pt ->
                    if (i == 0) path.moveTo(g.x(pt.x), g.y(new, pt.y)) else path.lineTo(g.x(pt.x), g.y(new, pt.y))
                }
                val chosen = p == param
                drawPath(
                    path,
                    p.color().copy(alpha = if (chosen) 1f else 0.5f),
                    style = Stroke(width = (if (chosen) 3.dp else 2.dp).toPx()),
                )
                if (chosen) line.forEach { pt ->
                    val c = Offset(g.x(pt.x), g.y(new, pt.y))
                    drawCircle(p.color(), 7.dp.toPx(), c)
                    drawCircle(handleColor, 3.dp.toPx(), c)
                }
            }
            // playback position
            if (head in -PAD..(1 + PAD)) {
                val x = g.x(head)
                drawLine(Playhead, Offset(x, 0f), Offset(x, g.bottom), strokeWidth = 3.dp.toPx())
            }
        }

        var barsMenu by remember { mutableStateOf(false) }
        // play button and length sit under the waves, so they never cover the points
        Row(
            Modifier.align(Alignment.BottomCenter),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
        FilledTonalIconButton(
            onClick = {
                if (previewing) MixControl.stop?.invoke()
                else MixControl.preview?.invoke(pair.fromId, curPlan.startAt - 4000)
            },
            modifier = Modifier.size(44.dp),
        ) {
            Icon(if (previewing) AppIcons.Stop else AppIcons.Play, if (previewing) "Стоп" else "Послушать")
        }

        Box {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                modifier = Modifier.clip(CircleShape).clickable { barsMenu = true },
            ) {
                Text(
                    "${barsOf(edit, plan)} ${barsWord(barsOf(edit, plan))} ▾",
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            DropdownMenu(expanded = barsMenu, onDismissRequest = { barsMenu = false }) {
                listOf(1, 2, 4, 8, 16).forEach { n ->
                    DropdownMenuItem(
                        text = { Text("$n ${barsWord(n)}") },
                        onClick = { barsMenu = false; onEdit(edit.copy(bars = n)) },
                    )
                }
            }
        }
        }
    }
}

private fun barsWord(n: Int): String {
    val m10 = n % 10
    val m100 = n % 100
    return when {
        m10 == 1 && m100 != 11 -> "такт"
        m10 in 2..4 && m100 !in 12..14 -> "такта"
        else -> "тактов"
    }
}

/** Screen <-> transition coordinates. Top half = old track, bottom half = new track. */
private class Geometry(val w: Float, val h: Float, density: Float) {
    val bottom = h - 56f * density // room for the play button and length
    private val gap = 10f * density
    val span = w / (1 + 2 * PAD) // pixels per whole transition
    fun x(t: Float) = (t + PAD) * span
    fun tOf(x: Float) = x / span - PAD
    private fun top(new: Boolean) = if (new) bottom / 2 + gap else gap
    private fun bot(new: Boolean) = if (new) bottom - gap else bottom / 2 - gap
    fun y(new: Boolean, v: Float) = bot(new) - v * (bot(new) - top(new))
    fun valueOf(new: Boolean, y: Float) = ((bot(new) - y) / (bot(new) - top(new))).coerceIn(0f, 1f)
    fun center(new: Boolean) = (top(new) + bot(new)) / 2
    fun half(new: Boolean) = (bot(new) - top(new)) / 2
}

private fun DrawScope.drawWave(g: Geometry, wave: Wave?, new: Boolean, timeAt: (Float) -> Float) {
    if (wave == null) return
    val step = 3.dp.toPx()
    val c = g.center(new)
    val half = g.half(new)
    var x = 0f
    while (x < size.width) {
        val t = g.tOf(x)
        // the old track fades out of view after the window, the new one before it
        val alpha = if ((!new && t > 1f) || (new && t < 0f)) 0.3f else 1f
        val ms = timeAt(t)
        val full = wave.full(ms)
        val bass = wave.bass(ms)
        val sw = step * 0.7f
        drawLine(WaveFull.copy(alpha = alpha), Offset(x, c - full * half), Offset(x, c + full * half), strokeWidth = sw)
        drawLine(WaveBass.copy(alpha = alpha), Offset(x, c - bass * half * 0.75f), Offset(x, c + bass * half * 0.75f), strokeWidth = sw)
        val core = minOf(full, bass) * 0.35f
        drawLine(WaveCore.copy(alpha = alpha), Offset(x, c - core * half), Offset(x, c + core * half), strokeWidth = sw)
        x += step
    }
}

/** All downloaded tracks from the user's groups, with search: pick the one to mix into. */
@Composable
private fun MixTrackPicker(exclude: String, onDismiss: () -> Unit, onPick: (Track) -> Unit) {
    val channels by Library.selected.collectAsState()
    val done by Downloads.done.collectAsState()
    val infos by MixAnalyzer.infos.collectAsState()
    val all by produceState<List<Track>?>(null, channels) {
        val list = channels.flatMap { ch ->
            Library.cachedTracks(ch.id) ?: try { Library.loadTracks(ch.id) } catch (e: Exception) { emptyList() }
        }.distinctBy { it.fileId }
        list.forEach { Downloads.check(it.fileId) }
        value = list
    }
    var query by remember { mutableStateOf("") }
    val shown = remember(all, done, query) {
        val q = query.trim().lowercase()
        all.orEmpty().filter {
            it.fileId in done && it.mediaId != exclude &&
                (q.isEmpty() || it.title.lowercase().contains(q) || it.artist.lowercase().contains(q))
        }
    }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Text(
            "С каким треком свести",
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(horizontal = 20.dp),
        )
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Поиск по скачанным") },
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        )
        when {
            all == null -> Box(Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) { LoadingIndicator() }
            shown.isEmpty() -> Text(
                if (query.isBlank()) "Скачанных треков нет. Скачай группу целиком или послушай треки, они сохраняются."
                else "Ничего не нашлось",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(24.dp),
            )
            else -> LazyColumn(Modifier.fillMaxWidth().heightIn(max = 520.dp)) {
                items(shown, key = { it.mediaId }) { t ->
                    val info = infos[t.mediaId]
                    Row(
                        Modifier.fillMaxWidth().clickable { onPick(t) }.padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TdImage(t.coverSmall, t.mini, Modifier.size(44.dp).clip(RoundedCornerShape(10.dp))) {
                            LetterCover(t.title, Modifier.fillMaxSize(), small = true)
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(t.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                            Text(
                                t.artist, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (info != null && info.bpm > 0f) {
                            Text(
                                "${(info.bpm + 0.5f).toInt()} · ${info.camelot}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}
