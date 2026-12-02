package com.flabuis.tgmusic.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import com.flabuis.tgmusic.data.LiveStyle
import androidx.core.graphics.ColorUtils
import androidx.palette.graphics.Palette
import com.flabuis.tgmusic.player.BassMeter
import com.flabuis.tgmusic.data.Settings
import androidx.compose.runtime.collectAsState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/** A few colors from the album cover for the live background. */
@Composable
fun rememberCoverPalette(fileId: Int?, fallback: List<Color>): List<Color> {
    var colors by remember(fileId) { mutableStateOf<List<Color>?>(null) }
    LaunchedEffect(fileId) {
        val id = fileId ?: return@LaunchedEffect
        val bmp = try { ImageCache.load(id) } catch (e: Exception) { null } ?: return@LaunchedEffect
        colors = withContext(Dispatchers.Default) {
            val p = Palette.from(bmp.asAndroidBitmap()).maximumColorCount(16).generate()
            val picked = ArrayList<Int>(4)
            listOfNotNull(
                p.vibrantSwatch, p.darkVibrantSwatch, p.mutedSwatch, p.lightVibrantSwatch,
                p.lightMutedSwatch, p.dominantSwatch, p.darkMutedSwatch,
            ).forEach { sw ->
                val c = glowable(sw.rgb)
                // skip near-copies: a dark cover otherwise gives four almost identical blacks
                if (picked.size < 4 && picked.none { colorDistance(it, c) < 14.0 }) picked += c
            }
            // Black-and-white covers boil down to one grey: add a lighter and a darker shade of it.
            if (picked.size == 1) {
                picked += shade(picked[0], +0.14f)
                picked += shade(picked[0], -0.12f)
            }
            picked.map { Color(it) }.takeIf { it.size >= 2 }
        }
    }
    return colors ?: fallback
}

/**
 * Cover colors are often almost black (dark or black-and-white art). Drawn as glowing blobs on a
 * black screen they're invisible, so the background looks dead even though it pulses with the bass.
 * Pull every color into a visible lightness range; greys become a silver glow.
 */
private fun glowable(rgb: Int): Int {
    val hsl = FloatArray(3)
    ColorUtils.colorToHSL(rgb, hsl)
    val grey = hsl[1] < 0.15f
    hsl[2] = hsl[2].coerceIn(if (grey) 0.5f else 0.4f, 0.72f)
    return ColorUtils.HSLToColor(hsl)
}

private fun shade(rgb: Int, dl: Float): Int {
    val hsl = FloatArray(3)
    ColorUtils.colorToHSL(rgb, hsl)
    hsl[2] = (hsl[2] + dl).coerceIn(0.35f, 0.8f)
    return ColorUtils.HSLToColor(hsl)
}

private fun colorDistance(a: Int, b: Int): Double {
    val la = DoubleArray(3)
    val lb = DoubleArray(3)
    ColorUtils.colorToLAB(a, la)
    ColorUtils.colorToLAB(b, lb)
    return ColorUtils.distanceEuclidean(la, lb)
}

/** Shared animation state of the live background. */
object LiveClock {
    var time by mutableFloatStateOf(0f)
    var bass by mutableFloatStateOf(0f)
    var energy by mutableFloatStateOf(0f)
    var mood by mutableFloatStateOf(0.4f)
    /** Jumps forward on every bass hit: used to stir the colors in the "Заливка" style. */
    var kick by mutableFloatStateOf(0f)
}

/**
 * Where the glowing blobs are right now, in screen pixels. Written by the full-screen
 * background while it draws (no allocations, no recomposition), read by the sung lyric
 * line to cast its radial shadow away from the nearest light.
 */
object LiveLights {
    const val MAX = 12
    val x = FloatArray(MAX)
    val y = FloatArray(MAX)
    val radius = FloatArray(MAX)
    /** 0..1 how bright that blob is this frame. */
    val power = FloatArray(MAX)
    @Volatile var count = 0

    internal fun put(i: Int, center: Offset, r: Float, p: Float) {
        if (i >= MAX) return
        x[i] = center.x; y[i] = center.y; radius[i] = r; power[i] = p.coerceIn(0f, 1f)
    }
}

/** Runs the live background clock. Call exactly once, at the app root. */
@Composable
fun DriveLiveClock(playing: Boolean) {
    LaunchedEffect(playing) {
        var last = 0L
        // Warm-up after pressing play: the beat reaction grows over ~1.5 s instead of
        // kicking in at full strength on the very first frame.
        var warm = 0f
        while (true) {
            withFrameNanos { now ->
                val dt = if (last == 0L) 0f else ((now - last) / 1e9f).coerceAtMost(0.05f)
                last = now
                if (playing) warm = (warm + dt / 1.5f).coerceAtMost(1f)
                val ease = warm * warm * (3f - 2f * warm) // smoothstep
                val targetBass = if (playing) BassMeter.bass * ease else 0f
                val targetEnergy = if (playing) BassMeter.energy * ease else 0f
                with(LiveClock) {
                    // fast attack, slower release: looks like it breathes with the kick
                    bass += (targetBass - bass) * (if (targetBass > bass) 0.45f else 0.08f)
                    energy += (targetEnergy - energy) * 0.1f
                    mood += (BassMeter.mood - mood) * 0.02f
                    // calm songs drift slowly, energetic ones swirl
                    time += dt * (0.12f + mood * 0.5f + energy * 0.15f)
                    kick += dt * bass * 2.2f
                }
            }
        }
    }
}

/**
 * Living background: soft color blobs drifting around.
 * They swell on bass hits, and move faster and warmer on energetic songs.
 * Everything keeps moving, so nothing burns into an AMOLED screen.
 */
@Composable
fun LiveBackground(
    colors: List<Color>,
    modifier: Modifier = Modifier,
    base: Color = Color.Black,
    intensity: Float = 1f,
    playing: Boolean = true,
    idle: Boolean = false,
    /** Full-screen copy: record blob positions in [LiveLights] for the lyrics shadow. */
    publishLights: Boolean = false,
) {
    val userBrightness by (if (idle) Settings.idleBrightness else Settings.liveBrightness).collectAsState()
    // One shared clock (driven from MainActivity), so every copy of the background
    // — e.g. the one seen through the glass buttons — shows exactly the same picture.
    // The clock is read only inside Canvas: each frame just redraws, nothing recomposes.

    val target = if (colors.isEmpty()) listOf(Color(0xFF4C2C8F), Color(0xFF1E3A8A)) else colors
    // New cover = colors flow into the new ones instead of switching in one frame.
    val palette = target.mapIndexed { i, c ->
        animateColorAsState(c, tween(1200), label = "liveColor$i").value
    }
    val style by Settings.liveStyle.collectAsState()
    if (style == LiveStyle.FLOW) {
        FlowBackground(palette, modifier, intensity * userBrightness, publishLights)
        return
    }
    Canvas(modifier.fillMaxSize()) {
        val time = LiveClock.time
        val bass = LiveClock.bass
        val energy = LiveClock.energy
        val mood = LiveClock.mood
        drawRect(base)
        val w = size.width
        val h = size.height
        val minSide = minOf(w, h)
        val glow = (0.35f + bass * 0.45f + energy * 0.2f) * intensity * userBrightness
        palette.forEachIndexed { i, c ->
            val phase = i * 1.9f
            val center = Offset(
                w * (0.5f + 0.38f * sin(time * (0.7f + i * 0.23f) + phase)),
                h * (0.5f + 0.36f * cos(time * (0.5f + i * 0.31f) + phase * 1.3f)),
            )
            // warmer tint on energetic songs
            val tinted = lerp(c, Color(0xFFFF5A36), (mood - 0.5f).coerceIn(0f, 0.35f))
            val radius = minSide * (0.55f + 0.08f * i) * (1f + bass * 0.35f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(tinted.copy(alpha = max(0f, glow).coerceAtMost(0.9f)), Color.Transparent),
                    center = center,
                    radius = radius,
                ),
                radius = radius,
                center = center,
            )
            if (publishLights) LiveLights.put(i, center, radius, glow)
        }
        if (publishLights) LiveLights.count = minOf(palette.size, LiveLights.MAX)
    }
}

/**
 * "Заливка": the whole screen is painted in the cover's colors. Big color clouds overlap and
 * flow into each other; every bass hit gives them a shove, so they swirl and mix on the beat.
 */
@Composable
private fun FlowBackground(
    palette: List<Color>,
    modifier: Modifier,
    strength: Float,
    publishLights: Boolean,
) {
    // at least 5 clouds, so the screen is always covered
    val clouds = List(maxOf(5, palette.size)) { palette[it % palette.size] }
    val darkest = palette.minBy { it.luminance() }
    Canvas(modifier.fillMaxSize()) {
        val time = LiveClock.time
        val kick = LiveClock.kick
        val bass = LiveClock.bass
        val mood = LiveClock.mood
        val w = size.width
        val h = size.height
        val maxSide = maxOf(w, h)
        // the floor is the darkest cover color, not black: no empty spots anywhere
        drawRect(lerp(darkest, Color.Black, 0.55f))
        val alpha = (0.8f * strength).coerceIn(0f, 1f)
        clouds.forEachIndexed { i, c ->
            val phase = i * 2.4f
            // slow drift plus a push on every beat
            val t = time * 0.8f + kick * (0.6f + i * 0.15f)
            val center = Offset(
                w * (0.5f + 0.55f * sin(t * (0.6f + i * 0.17f) + phase)),
                h * (0.5f + 0.5f * cos(t * (0.45f + i * 0.21f) + phase * 1.7f)),
            )
            val tinted = lerp(c, Color(0xFFFF5A36), (mood - 0.55f).coerceIn(0f, 0.25f))
            val radius = maxSide * (0.6f + 0.06f * (i % 3)) * (1f + bass * 0.22f)
            drawCircle(
                brush = Brush.radialGradient(
                    0f to tinted.copy(alpha = alpha),
                    0.55f to tinted.copy(alpha = alpha * 0.55f),
                    1f to Color.Transparent,
                    center = center,
                    radius = radius,
                ),
                radius = radius,
                center = center,
            )
            if (publishLights) LiveLights.put(i, center, radius, alpha)
        }
        if (publishLights) LiveLights.count = minOf(clouds.size, LiveLights.MAX)
        // a quick flash of the brightest color on strong hits
        if (bass > 0.5f) {
            val brightest = palette.maxBy { it.luminance() }
            drawRect(brightest.copy(alpha = ((bass - 0.5f) * 0.25f * strength).coerceIn(0f, 0.15f)))
        }
        // darker at the bottom, so the title and buttons stay readable
        drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.45f)), startY = h * 0.35f))
    }
}
