@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.flabuis.tgmusic.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flabuis.tgmusic.data.ListenStats
import com.flabuis.tgmusic.data.TopArtist
import com.flabuis.tgmusic.data.TopTrack
import com.flabuis.tgmusic.data.YearReport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToLong
import kotlin.math.sin

/** Yearly report: minutes, top tracks and artists, months, hours of the day. */
@Composable
fun StatsScreen(onBack: () -> Unit) {
    val years = remember { ListenStats.years() }
    var year by remember { mutableIntStateOf(years.first()) }
    val version by ListenStats.version.collectAsState()
    // kept between refreshes, so live updates don't blank the screen or replay the animations
    val reports = remember { mutableStateMapOf<Int, YearReport>() }
    LaunchedEffect(year, version) {
        reports[year] = withContext(Dispatchers.Default) { YearReport.build(year, ListenStats.snapshot(year)) }
    }

    Column(Modifier.fillMaxSize()) {
        TopBar("Итоги года", onBack = onBack)
        if (years.size > 1) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                years.forEach { y ->
                    FilterChip(selected = y == year, onClick = { year = y }, label = { Text(y.toString()) })
                }
            }
            Spacer(Modifier.height(8.dp))
        }
        AnimatedContent(
            targetState = year,
            transitionSpec = {
                (fadeIn(tween(240, delayMillis = 60)) + scaleIn(spring(0.8f, 300f), initialScale = 0.94f)) togetherWith
                    fadeOut(tween(160))
            },
            modifier = Modifier.fillMaxSize(),
            label = "statsYear",
        ) { y ->
            val r = reports[y]
            when {
                r == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { LoadingIndicator() }
                r.isEmpty -> EmptyReport(y)
                else -> ReportCards(r)
            }
        }
    }
}

// ---------- Layout ----------

@Composable
private fun ReportCards(r: YearReport) {
    val started = remember { System.currentTimeMillis() }
    var i = 0
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Reveal(i++, started) { shown -> HeroCard(r, shown) }
        Reveal(i++, started) { shown ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatTile(
                    r.plays.toLong(), plural(r.plays, "прослушивание", "прослушивания", "прослушиваний"),
                    MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer,
                    MaterialShapes.Cookie6Sided.toShape(), shown, Modifier.weight(1f),
                )
                StatTile(
                    r.uniqueTracks.toLong(), plural(r.uniqueTracks, "трек", "трека", "треков"),
                    MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer,
                    MaterialShapes.Clover4Leaf.toShape(), shown, Modifier.weight(1f),
                )
            }
        }
        Reveal(i++, started) { shown ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatTile(
                    r.uniqueArtists.toLong(), plural(r.uniqueArtists, "исполнитель", "исполнителя", "исполнителей"),
                    MaterialTheme.colorScheme.surfaceContainerHighest, MaterialTheme.colorScheme.onSurface,
                    MaterialShapes.Sunny.toShape(), shown, Modifier.weight(1f),
                )
                StatTile(
                    r.activeDays.toLong(), plural(r.activeDays, "день с музыкой", "дня с музыкой", "дней с музыкой"),
                    MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer,
                    MaterialShapes.Pentagon.toShape(), shown, Modifier.weight(1f),
                )
            }
        }
        r.topTracks.firstOrNull()?.let { top -> Reveal(i++, started) { shown -> TrackOfYear(top, shown) } }
        if (r.topTracks.size > 1) Reveal(i++, started) { shown -> TopTracksCard(r.topTracks, shown) }
        if (r.topArtists.isNotEmpty()) Reveal(i++, started) { shown -> TopArtistsCard(r.topArtists, shown) }
        Reveal(i++, started) { shown -> MonthsCard(r.monthMs, shown) }
        Reveal(i++, started) { shown -> HoursCard(r.hourMs, shown) }
        Reveal(i++, started) { shown -> StreakRow(r, shown) }
        if (r.topChats.size > 1) Reveal(i++, started) { shown -> ChatsCard(r, shown) }
        Spacer(Modifier.height(24.dp))
    }
}

/**
 * A card that rises into place the first time it scrolls into view. The ones visible right away
 * come in one after another; [content] gets `true` once it's on screen, to start its own animation.
 */
@Composable
private fun Reveal(index: Int, started: Long, content: @Composable (Boolean) -> Unit) {
    var seen by remember { mutableStateOf(false) }
    var shown by remember { mutableStateOf(false) }
    val anim = remember { Animatable(0f) }
    LaunchedEffect(seen) {
        if (!seen) return@LaunchedEffect
        val wait = 90L * index - (System.currentTimeMillis() - started)
        if (wait > 0) delay(wait)
        shown = true
        anim.animateTo(1f, spring(dampingRatio = 0.7f, stiffness = 200f))
    }
    Box(
        Modifier
            .onGloballyPositioned { if (!seen && it.boundsInWindow().height > 0f) seen = true }
            .graphicsLayer {
                val v = anim.value
                alpha = v.coerceIn(0f, 1f)
                translationY = (1f - v) * 72.dp.toPx()
                val s = 0.9f + 0.1f * v
                scaleX = s
                scaleY = s
            }
    ) { content(shown) }
}

/** Counts up from zero to [target] once [run] turns true; later changes glide over. */
@Composable
private fun countUp(target: Long, run: Boolean, durationMs: Int = 1500): Long {
    val a = remember { Animatable(0f) }
    LaunchedEffect(target, run) {
        if (run) a.animateTo(target.toFloat(), tween(durationMs, easing = FastOutSlowInEasing))
    }
    return a.value.roundToLong()
}

/** 0 -> 1 with a bouncy spring once [run] is true, after [delayMs]. */
@Composable
private fun grow(run: Boolean, delayMs: Long = 0, stiffness: Float = 120f): Float {
    val a = remember { Animatable(0f) }
    LaunchedEffect(run) {
        if (!run) return@LaunchedEffect
        if (delayMs > 0) delay(delayMs)
        a.animateTo(1f, spring(dampingRatio = 0.62f, stiffness = stiffness))
    }
    return a.value
}

@Composable
private fun Card(
    color: Color = MaterialTheme.colorScheme.surfaceContainer,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    Surface(shape = RoundedCornerShape(32.dp), color = color, modifier = modifier.fillMaxWidth()) {
        Box(Modifier.padding(20.dp), content = content)
    }
}

@Composable
private fun CardTitle(text: String, color: Color = MaterialTheme.colorScheme.primary) {
    Text(text, style = MaterialTheme.typography.titleMediumEmphasized, color = color)
}

// ---------- Cards ----------

@Composable
private fun HeroCard(r: YearReport, shown: Boolean) {
    val scheme = MaterialTheme.colorScheme
    val spin = rememberInfiniteTransition(label = "heroSpin")
    val angle by spin.animateFloat(0f, 360f, infiniteRepeatable(tween(24_000, easing = LinearEasing)), label = "a")
    val breathe by spin.animateFloat(0.92f, 1.06f, infiniteRepeatable(tween(3200), RepeatMode.Reverse), label = "b")
    val minutes = countUp(r.totalMs / 60_000, shown, 1800)
    val pop = grow(shown, 200, 160f)

    Surface(shape = RoundedCornerShape(36.dp), color = scheme.primary, modifier = Modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().height(280.dp)) {
            // slowly turning shapes behind the number
            Box(
                Modifier.size(220.dp).align(Alignment.TopEnd).offset(x = 70.dp, y = (-60).dp)
                    .graphicsLayer { rotationZ = angle; scaleX = pop * breathe; scaleY = pop * breathe }
                    .clip(MaterialShapes.Cookie12Sided.toShape())
                    .background(scheme.onPrimary.copy(alpha = 0.12f))
            )
            Box(
                Modifier.size(130.dp).align(Alignment.BottomStart).offset(x = (-40).dp, y = 40.dp)
                    .graphicsLayer { rotationZ = -angle * 1.5f; scaleX = pop; scaleY = pop }
                    .clip(MaterialShapes.SoftBurst.toShape())
                    .background(scheme.onPrimary.copy(alpha = 0.10f))
            )
            Column(Modifier.padding(24.dp).align(Alignment.BottomStart)) {
                Text(
                    r.year.toString(),
                    style = MaterialTheme.typography.labelLarge,
                    color = scheme.onPrimary.copy(alpha = 0.8f),
                )
                Spacer(Modifier.height(4.dp))
                Text("Ты слушал музыку", style = MaterialTheme.typography.titleLargeEmphasized, color = scheme.onPrimary)
                Text(
                    formatNumber(minutes),
                    style = MaterialTheme.typography.displayLargeEmphasized.copy(fontSize = 76.sp, lineHeight = 80.sp),
                    fontWeight = FontWeight.Black,
                    color = scheme.onPrimary,
                )
                Text(
                    plural(minutes.toInt(), "минуту", "минуты", "минут") + " · " + heroLine(r.totalMs),
                    style = MaterialTheme.typography.bodyLarge,
                    color = scheme.onPrimary.copy(alpha = 0.85f),
                )
            }
        }
    }
}

private fun heroLine(ms: Long): String {
    val hours = ms / 3_600_000
    val days = ms / 86_400_000.0
    return when {
        days >= 1.0 -> "это ${formatNumber(hours)} ч, ${"%.1f".format(Locale.forLanguageTag("ru"), days)} суток без перерыва"
        hours >= 1 -> "это ${duration(ms)}"
        else -> "и это только начало"
    }
}

@Composable
private fun StatTile(
    value: Long,
    label: String,
    bg: Color,
    fg: Color,
    shape: Shape,
    shown: Boolean,
    modifier: Modifier = Modifier,
) {
    val n = countUp(value, shown)
    val pop = grow(shown, 150)
    Surface(shape = RoundedCornerShape(28.dp), color = bg, modifier = modifier.height(132.dp)) {
        Box(Modifier.fillMaxSize()) {
            Box(
                Modifier.size(64.dp).align(Alignment.TopEnd).offset(x = 14.dp, y = (-14).dp)
                    .graphicsLayer { scaleX = pop; scaleY = pop; rotationZ = 90f * (1f - pop) }
                    .clip(shape).background(fg.copy(alpha = 0.14f))
            )
            Column(Modifier.align(Alignment.BottomStart).padding(16.dp)) {
                Text(
                    formatNumber(n),
                    style = MaterialTheme.typography.displaySmallEmphasized,
                    fontWeight = FontWeight.Bold,
                    color = fg,
                    maxLines = 1,
                )
                Text(label, style = MaterialTheme.typography.bodyMedium, color = fg.copy(alpha = 0.8f), maxLines = 2)
            }
        }
    }
}

@Composable
private fun TrackOfYear(t: TopTrack, shown: Boolean) {
    val scheme = MaterialTheme.colorScheme
    val pop = grow(shown, 120, 140f)
    val spin = rememberInfiniteTransition(label = "trackSpin")
    val angle by spin.animateFloat(0f, 360f, infiniteRepeatable(tween(18_000, easing = LinearEasing)), label = "a")
    Card(color = scheme.tertiaryContainer) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(132.dp), contentAlignment = Alignment.Center) {
                // a spinning flower behind the cover, like a record label
                Box(
                    Modifier.fillMaxSize().graphicsLayer { rotationZ = angle; scaleX = pop; scaleY = pop }
                        .clip(MaterialShapes.Flower.toShape()).background(scheme.tertiary.copy(alpha = 0.35f))
                )
                TdImage(
                    fileId = t.cover,
                    mini = null,
                    maxPx = 360,
                    modifier = Modifier.size(104.dp)
                        .graphicsLayer { scaleX = pop; scaleY = pop }
                        .clip(MaterialShapes.Cookie9Sided.toShape()),
                ) { LetterCover(t.title, Modifier.fillMaxSize()) }
            }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                CardTitle("Трек года", scheme.onTertiaryContainer.copy(alpha = 0.75f))
                Spacer(Modifier.height(4.dp))
                Text(
                    t.title,
                    style = MaterialTheme.typography.headlineSmallEmphasized,
                    color = scheme.onTertiaryContainer,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(t.artist, color = scheme.onTertiaryContainer.copy(alpha = 0.8f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(10.dp))
                val plays = countUp(t.plays.toLong(), shown, 1200)
                Surface(shape = RoundedCornerShape(50), color = scheme.tertiary) {
                    Text(
                        "${formatNumber(plays)} ${plural(plays.toInt(), "раз", "раза", "раз")} · ${duration(t.ms)}",
                        style = MaterialTheme.typography.labelLarge,
                        color = scheme.onTertiary,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun TopTracksCard(tracks: List<TopTrack>, shown: Boolean) {
    val scheme = MaterialTheme.colorScheme
    val list = tracks.take(10)
    val max = list.maxOf { it.plays }.coerceAtLeast(1)
    Card {
        Column {
            CardTitle("Топ треков")
            Spacer(Modifier.height(12.dp))
            list.forEachIndexed { idx, t ->
                val g = grow(shown, 120L + idx * 70L)
                val barColor = scheme.secondaryContainer.copy(alpha = 0.7f)
                val frac = t.plays.toFloat() / max
                Box(
                    Modifier.fillMaxWidth().padding(vertical = 3.dp)
                        .graphicsLayer { alpha = g.coerceIn(0f, 1f); translationX = (1f - g) * 40.dp.toPx() }
                        .clip(RoundedCornerShape(18.dp))
                        // bar behind the row: how many plays compared to number one
                        .drawBehind {
                            drawRect(barColor, size = Size(size.width * frac * g.coerceIn(0f, 1f), size.height))
                        }
                ) {
                    Row(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "${idx + 1}",
                            style = MaterialTheme.typography.titleLargeEmphasized,
                            color = if (idx == 0) scheme.primary else scheme.onSurfaceVariant,
                            modifier = Modifier.width(30.dp),
                        )
                        TdImage(
                            fileId = t.cover, mini = null, maxPx = 160,
                            modifier = Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)),
                        ) { LetterCover(t.title, Modifier.fillMaxSize(), small = true) }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(t.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                t.artist, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "${t.plays}×",
                            style = MaterialTheme.typography.labelLarge,
                            color = scheme.primary,
                        )
                    }
                }
            }
        }
    }
}

private val artistShapes = listOf(
    MaterialShapes.Clover4Leaf,
    MaterialShapes.Cookie9Sided,
    MaterialShapes.Sunny,
    MaterialShapes.Pentagon,
    MaterialShapes.Cookie6Sided,
)

@Composable
private fun TopArtistsCard(artists: List<TopArtist>, shown: Boolean) {
    val scheme = MaterialTheme.colorScheme
    Card(color = scheme.secondaryContainer) {
        Column {
            CardTitle("Любимые исполнители", scheme.onSecondaryContainer.copy(alpha = 0.75f))
            Spacer(Modifier.height(14.dp))
            val first = artists.first()
            val pop = grow(shown, 100, 150f)
            Row(verticalAlignment = Alignment.CenterVertically) {
                ArtistAvatar(first, artistShapes[0].toShape(), 96.dp, Modifier.graphicsLayer {
                    scaleX = pop; scaleY = pop; rotationZ = -30f * (1f - pop)
                })
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        first.name,
                        style = MaterialTheme.typography.headlineSmallEmphasized,
                        color = scheme.onSecondaryContainer,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        "${duration(first.ms)} · ${first.tracks} ${plural(first.tracks, "трек", "трека", "треков")}",
                        color = scheme.onSecondaryContainer.copy(alpha = 0.8f),
                    )
                }
            }
            if (artists.size > 1) Spacer(Modifier.height(12.dp))
            artists.drop(1).forEachIndexed { idx, a ->
                val g = grow(shown, 220L + idx * 80L)
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 6.dp)
                        .graphicsLayer { alpha = g.coerceIn(0f, 1f); translationX = (1f - g) * 40.dp.toPx() },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "${idx + 2}",
                        style = MaterialTheme.typography.titleMediumEmphasized,
                        color = scheme.onSecondaryContainer.copy(alpha = 0.6f),
                        modifier = Modifier.width(26.dp),
                    )
                    ArtistAvatar(a, artistShapes[(idx + 1) % artistShapes.size].toShape(), 48.dp)
                    Spacer(Modifier.width(12.dp))
                    Text(
                        a.name, style = MaterialTheme.typography.titleMedium, color = scheme.onSecondaryContainer,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                    )
                    Text(duration(a.ms), style = MaterialTheme.typography.labelLarge, color = scheme.onSecondaryContainer.copy(alpha = 0.8f))
                }
            }
        }
    }
}

@Composable
private fun ArtistAvatar(a: TopArtist, shape: Shape, size: Dp, modifier: Modifier = Modifier) {
    TdImage(fileId = a.cover, mini = null, maxPx = 256, modifier = modifier.size(size).clip(shape)) {
        LetterCover(a.name, Modifier.fillMaxSize(), small = size < 64.dp)
    }
}

private val monthLetters = listOf("Я", "Ф", "М", "А", "М", "И", "И", "А", "С", "О", "Н", "Д")
private val monthsPrepositional = listOf(
    "январе", "феврале", "марте", "апреле", "мае", "июне",
    "июле", "августе", "сентябре", "октябре", "ноябре", "декабре",
)
private val monthsGenitive = listOf(
    "января", "февраля", "марта", "апреля", "мая", "июня",
    "июля", "августа", "сентября", "октября", "ноября", "декабря",
)

@Composable
private fun MonthsCard(months: LongArray, shown: Boolean) {
    val scheme = MaterialTheme.colorScheme
    val max = months.max().coerceAtLeast(1)
    val peak = months.indices.maxBy { months[it] }
    Card {
        Column {
            CardTitle("По месяцам")
            Spacer(Modifier.height(4.dp))
            Text(
                "Больше всего музыки — в ${monthsPrepositional[peak]}: ${duration(months[peak])}",
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(16.dp))
            Row(
                Modifier.fillMaxWidth().height(150.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                months.forEachIndexed { m, ms ->
                    val g = grow(shown, 80L + m * 45L, 160f)
                    val frac = (ms.toFloat() / max).coerceAtLeast(if (ms > 0) 0.04f else 0.02f)
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
                            Box(
                                Modifier.fillMaxWidth().fillMaxHeight(frac * g.coerceAtLeast(0f))
                                    .clip(RoundedCornerShape(topStart = 10.dp, topEnd = 10.dp, bottomStart = 4.dp, bottomEnd = 4.dp))
                                    .background(if (m == peak) scheme.primary else scheme.secondaryContainer)
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            monthLetters[m],
                            style = MaterialTheme.typography.labelSmall,
                            color = if (m == peak) scheme.primary else scheme.onSurfaceVariant,
                            fontWeight = if (m == peak) FontWeight.Bold else FontWeight.Normal,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HoursCard(hours: LongArray, shown: Boolean) {
    val scheme = MaterialTheme.colorScheme
    val max = hours.max().coerceAtLeast(1)
    val peak = hours.indices.maxBy { hours[it] }
    val parts = listOf(0..5 to "ночной", 6..11 to "утренний", 12..17 to "дневной", 18..23 to "вечерний")
    val who = parts.maxBy { (range, _) -> range.sumOf { hours[it] } }.second
    val g = grow(shown, 150, 90f)
    val peakColor = scheme.primary
    val restColor = scheme.tertiary.copy(alpha = 0.55f)
    val track = scheme.surfaceContainerHighest

    Card {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                CardTitle("Время суток")
                Spacer(Modifier.height(6.dp))
                Text("Ты — $who слушатель", style = MaterialTheme.typography.titleLargeEmphasized)
                Spacer(Modifier.height(4.dp))
                Text(
                    "Чаще всего музыка играет около ${"%02d".format(peak)}:00",
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(12.dp))
            Box(Modifier.size(140.dp), contentAlignment = Alignment.Center) {
                // a clock face: one ray per hour, longer = more music at that hour
                Canvas(Modifier.fillMaxSize().graphicsLayer { rotationZ = -90f * (1f - g) }) {
                    val c = Offset(size.width / 2, size.height / 2)
                    val inner = size.minDimension * 0.22f
                    val outer = size.minDimension * 0.5f
                    val stroke = size.minDimension * 0.045f
                    for (h in 0 until 24) {
                        val a = (h / 24f) * 2 * PI.toFloat() - PI.toFloat() / 2
                        val dir = Offset(cos(a), sin(a))
                        drawLine(track, c + dir * inner, c + dir * outer, stroke, StrokeCap.Round)
                        val v = hours[h].toFloat() / max * g.coerceIn(0f, 1.2f)
                        if (v > 0f) {
                            val end = inner + (outer - inner) * v.coerceAtMost(1.05f)
                            drawLine(if (h == peak) peakColor else restColor, c + dir * inner, c + dir * end, stroke, StrokeCap.Round)
                        }
                    }
                }
                Text(
                    "%02d".format(peak),
                    style = MaterialTheme.typography.titleLargeEmphasized,
                    color = scheme.primary,
                    modifier = Modifier.graphicsLayer { alpha = g.coerceIn(0f, 1f) },
                )
            }
        }
    }
}

@Composable
private fun StreakRow(r: YearReport, shown: Boolean) {
    val scheme = MaterialTheme.colorScheme
    val streak = countUp(r.longestStreak.toLong(), shown, 1200)
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Surface(shape = RoundedCornerShape(28.dp), color = scheme.primaryContainer, modifier = Modifier.weight(1f).height(150.dp)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.SpaceBetween) {
                Text("Серия", style = MaterialTheme.typography.titleSmall, color = scheme.onPrimaryContainer.copy(alpha = 0.75f))
                Column {
                    Text(
                        formatNumber(streak),
                        style = MaterialTheme.typography.displaySmallEmphasized,
                        fontWeight = FontWeight.Bold,
                        color = scheme.onPrimaryContainer,
                    )
                    Text(
                        plural(streak.toInt(), "день", "дня", "дней") + " подряд",
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onPrimaryContainer.copy(alpha = 0.8f),
                    )
                }
            }
        }
        Surface(shape = RoundedCornerShape(28.dp), color = scheme.surfaceContainerHigh, modifier = Modifier.weight(1f).height(150.dp)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.SpaceBetween) {
                Text("Самый музыкальный день", style = MaterialTheme.typography.titleSmall, color = scheme.onSurfaceVariant)
                val best = r.bestDay
                Column {
                    Text(
                        if (best == null) "—" else dayName(r.year, best.first),
                        style = MaterialTheme.typography.titleLargeEmphasized,
                        color = scheme.onSurface,
                    )
                    if (best != null) Text(
                        duration(best.second * 1000L),
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.primary,
                    )
                }
            }
        }
    }
}

@Composable
private fun ChatsCard(r: YearReport, shown: Boolean) {
    val scheme = MaterialTheme.colorScheme
    val max = r.topChats.maxOf { it.ms }.coerceAtLeast(1)
    Card {
        Column {
            CardTitle("Плейлисты")
            Spacer(Modifier.height(12.dp))
            r.topChats.forEachIndexed { idx, c ->
                val g = grow(shown, 100L + idx * 90L, 80f)
                Column(Modifier.padding(vertical = 6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            c.title, style = MaterialTheme.typography.titleSmall, maxLines = 1,
                            overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                        )
                        Text(duration(c.ms), style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant)
                    }
                    Spacer(Modifier.height(6.dp))
                    LinearWavyProgressIndicator(
                        progress = { (c.ms.toFloat() / max * g).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth(),
                        color = if (idx == 0) scheme.primary else scheme.tertiary,
                        trackColor = scheme.surfaceContainerHighest,
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyReport(year: Int) {
    val spin = rememberInfiniteTransition(label = "emptySpin")
    val angle by spin.animateFloat(0f, 360f, infiniteRepeatable(tween(16_000, easing = LinearEasing)), label = "a")
    val pop = grow(true, 0, 160f)
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(140.dp).graphicsLayer { scaleX = pop; scaleY = pop }, contentAlignment = Alignment.Center) {
            Box(
                Modifier.fillMaxSize().graphicsLayer { rotationZ = angle }
                    .clip(MaterialShapes.Cookie12Sided.toShape())
                    .background(MaterialTheme.colorScheme.primaryContainer)
            )
            Icon(AppIcons.Note, null, Modifier.size(52.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
        }
        Spacer(Modifier.height(24.dp))
        Text("Итоги $year копятся", style = MaterialTheme.typography.headlineSmallEmphasized)
        Spacer(Modifier.height(8.dp))
        Text(
            "Включи что-нибудь: приложение считает, что и сколько ты слушаешь, и здесь появятся минуты, любимые треки и исполнители.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
    }
}

// ---------- Text helpers ----------

private fun formatNumber(n: Long): String = String.format(Locale.forLanguageTag("ru"), "%,d", n)

private fun duration(ms: Long): String {
    val totalMin = ms / 60_000
    val h = totalMin / 60
    val m = totalMin % 60
    return when {
        h > 0 && m > 0 -> "${formatNumber(h)} ч $m мин"
        h > 0 -> "${formatNumber(h)} ч"
        else -> "${m.coerceAtLeast(if (ms > 0) 1 else 0)} мин"
    }
}

private fun dayName(year: Int, dayIndex: Int): String {
    val cal = java.util.Calendar.getInstance().apply {
        clear()
        set(java.util.Calendar.YEAR, year)
        set(java.util.Calendar.DAY_OF_YEAR, dayIndex + 1)
    }
    return "${cal.get(java.util.Calendar.DAY_OF_MONTH)} ${monthsGenitive[cal.get(java.util.Calendar.MONTH)]}"
}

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
