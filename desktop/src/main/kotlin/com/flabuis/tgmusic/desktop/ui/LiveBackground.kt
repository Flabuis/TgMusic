package com.flabuis.tgmusic.desktop.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Shader
import com.flabuis.tgmusic.desktop.BassMeter
import com.flabuis.tgmusic.desktop.Store
import com.flabuis.tgmusic.desktop.Windows7
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** Look of the live background (same two styles as on the phone). */
enum class LiveStyle(val title: String) {
    GLOW("Свечение"),
    FLOW("Заливка"),
}

/** Live background settings, kept between launches. */
object LiveSettings {
    private val store = Store("ui")

    private val _enabled = MutableStateFlow(store.getBoolean("live_bg", true))
    val enabled: StateFlow<Boolean> = _enabled

    private val _style = MutableStateFlow(
        LiveStyle.entries.firstOrNull { it.name == store.getString("live_style") } ?: LiveStyle.GLOW
    )
    val style: StateFlow<LiveStyle> = _style

    private val _brightness = MutableStateFlow(store.getFloat("live_brightness", 1f))
    /** 0.3..1.8, 1 = default. */
    val brightness: StateFlow<Float> = _brightness

    fun setEnabled(on: Boolean) { _enabled.value = on; store.put("live_bg", on) }
    fun setStyle(s: LiveStyle) { _style.value = s; store.put("live_style", s.name) }
    fun setBrightness(v: Float) { _brightness.value = v; store.put("live_brightness", v) }
}

/** Shared animation state of the live background. */
object LiveClock {
    var time by mutableFloatStateOf(0f)
    var bass by mutableFloatStateOf(0f)
    var energy by mutableFloatStateOf(0f)
    var mood by mutableFloatStateOf(0.4f)
    /** Jumps forward on every bass hit: stirs the colors in the "Заливка" style. */
    var kick by mutableFloatStateOf(0f)
}

/** Runs the live background clock. Call once, only while the background is shown. */
@Composable
fun DriveLiveClock(playing: Boolean) {
    LaunchedEffect(playing) {
        var last = 0L
        // Warm-up after pressing play: the beat reaction grows over ~1.5 s.
        var warm = 0f
        while (true) {
            withFrameNanos { now ->
                val dt = if (last == 0L) 0f else ((now - last) / 1e9f).coerceAtMost(0.05f)
                last = now
                if (playing) warm = (warm + dt / 1.5f).coerceAtMost(1f)
                val ease = warm * warm * (3f - 2f * warm)
                BassMeter.tick()
                val targetBass = if (playing) BassMeter.bass * ease else 0f
                val targetEnergy = if (playing) BassMeter.energy * ease else 0f
                with(LiveClock) {
                    // fast attack, slower release: breathes with the kick
                    // Same feel as the phone at 60 fps, but by time, not per frame:
                    // on a 144 Hz monitor it would otherwise react twice as fast and twitch.
                    bass += (targetBass - bass) * follow(dt, if (targetBass > bass) 36f else 5f)
                    energy += (targetEnergy - energy) * follow(dt, 6.3f)
                    mood += (BassMeter.mood - mood) * follow(dt, 1.2f)
                    time += dt * (0.12f + mood * 0.5f + energy * 0.15f)
                    kick += dt * bass * 2.2f
                }
            }
            Windows7.pace()
        }
    }
}

/** Share of the gap to close this frame, for a smoothing rate given per second. */
private fun follow(dt: Float, rate: Float) = 1f - kotlin.math.exp(-dt * rate)

/** A few distinct colors from the album cover, made bright enough to glow on black. */
@Composable
fun rememberCoverPalette(cover: ImageBitmap?, fallback: List<Color>): List<Color> {
    var colors by remember(cover) { mutableStateOf<List<Color>?>(null) }
    LaunchedEffect(cover) {
        val bmp = cover ?: return@LaunchedEffect
        colors = withContext(Dispatchers.Default) { CoverColors.extract(bmp) }
    }
    return colors ?: fallback
}

/**
 * Living background: soft color blobs drifting around.
 * They swell on bass hits, and move faster and warmer on energetic songs.
 */
@Composable
fun LiveBackground(
    colors: List<Color>,
    modifier: Modifier = Modifier,
    base: Color = Color.Black,
    intensity: Float = 1f,
) {
    val userBrightness by LiveSettings.brightness.collectAsState()
    val target = if (colors.isEmpty()) listOf(Color(0xFF4C2C8F), Color(0xFF1E3A8A)) else colors
    // New cover = colors flow into the new ones instead of switching in one frame.
    val palette = target.mapIndexed { i, c ->
        animateColorAsState(c, tween(1200), label = "liveColor$i").value
    }
    val style by LiveSettings.style.collectAsState()
    if (style == LiveStyle.FLOW) {
        FlowBackground(palette, modifier, intensity * userBrightness)
        return
    }
    val paint = remember { ditherPaint() }
    // The clock is read only inside Canvas: each frame just redraws, nothing recomposes.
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
            val tinted = lerp(c, Color(0xFFFF5A36), (mood - 0.5f).coerceIn(0f, 0.35f))
            val radius = minSide * (0.55f + 0.08f * i) * (1f + bass * 0.35f)
            val a = max(0f, glow).coerceAtMost(0.9f)
            glowCircle(paint, center, radius, tinted, GLOW_STOPS, GLOW_FALLOFF, a)
        }
    }
}

/**
 * "Заливка": the whole window is painted in the cover's colors. Big color clouds overlap and
 * flow into each other; every bass hit gives them a shove.
 */
@Composable
private fun FlowBackground(palette: List<Color>, modifier: Modifier, strength: Float) {
    val clouds = List(maxOf(5, palette.size)) { palette[it % palette.size] }
    val darkest = palette.minBy { it.luminance() }
    val brightest = palette.maxBy { it.luminance() }
    val paint = remember { ditherPaint() }
    Canvas(modifier.fillMaxSize()) {
        val time = LiveClock.time
        val kick = LiveClock.kick
        val bass = LiveClock.bass
        val mood = LiveClock.mood
        val w = size.width
        val h = size.height
        val maxSide = maxOf(w, h)
        drawRect(lerp(darkest, Color.Black, 0.55f))
        val alpha = (0.8f * strength).coerceIn(0f, 1f)
        clouds.forEachIndexed { i, c ->
            val phase = i * 2.4f
            val t = time * 0.8f + kick * (0.6f + i * 0.15f)
            val center = Offset(
                w * (0.5f + 0.55f * sin(t * (0.6f + i * 0.17f) + phase)),
                h * (0.5f + 0.5f * cos(t * (0.45f + i * 0.21f) + phase * 1.7f)),
            )
            val tinted = lerp(c, Color(0xFFFF5A36), (mood - 0.55f).coerceIn(0f, 0.25f))
            val radius = maxSide * (0.6f + 0.06f * (i % 3)) * (1f + bass * 0.22f)
            glowCircle(paint, center, radius, tinted, FLOW_STOPS, FLOW_FALLOFF, alpha)
        }
        if (bass > 0.5f) {
            drawRect(brightest.copy(alpha = ((bass - 0.5f) * 0.25f * strength).coerceIn(0f, 0.15f)))
        }
    }
}

/*
 * Soft blobs on a dark screen are where 8-bit color shows its steps: Compose's own gradient brush
 * isn't dithered on the desktop, so a big dark glow turns into visible rings and streaks.
 * Drawing through Skia with dithering on, and with a smooth (not linear) falloff, hides them.
 */
private val GLOW_STOPS = floatArrayOf(0f, 0.15f, 0.3f, 0.45f, 0.6f, 0.75f, 0.9f, 1f)
private val GLOW_FALLOFF = smoothFalloff(GLOW_STOPS, 1.6f)
private val FLOW_STOPS = floatArrayOf(0f, 0.2f, 0.4f, 0.55f, 0.7f, 0.85f, 1f)
private val FLOW_FALLOFF = floatArrayOf(1f, 0.88f, 0.7f, 0.55f, 0.33f, 0.12f, 0f)

/** (1 - t)^power, eased to exactly zero at the edge. */
private fun smoothFalloff(stops: FloatArray, power: Float) = FloatArray(stops.size) {
    val t = stops[it]
    val v = Math.pow((1.0 - t), power.toDouble()).toFloat()
    v * (1f - t * t * t)
}

private fun ditherPaint() = Paint().apply {
    isAntiAlias = true
    isDither = true
}

private fun DrawScope.glowCircle(
    paint: Paint, center: Offset, radius: Float, color: Color,
    stops: FloatArray, falloff: FloatArray, alpha: Float,
) {
    if (radius <= 0f || alpha <= 0f) return
    val colors = IntArray(stops.size) { color.copy(alpha = (alpha * falloff[it]).coerceIn(0f, 1f)).toArgb() }
    val shader = Shader.makeRadialGradient(center.x, center.y, radius, colors, stops)
    paint.shader = shader
    drawIntoCanvas { it.nativeCanvas.drawCircle(center.x, center.y, radius, paint) }
    shader.close()
}

/**
 * Picks up to 4 distinct colors from a cover. There is no androidx Palette on the desktop, so:
 * group sampled pixels by hue (greys by lightness), prefer big and vivid groups, drop near-copies.
 */
internal object CoverColors {
    fun extract(bmp: ImageBitmap): List<Color>? {
        val w = bmp.width
        val h = bmp.height
        if (w == 0 || h == 0) return null
        val px = IntArray(w * h)
        bmp.readPixels(px)
        // 18 hue buckets for colored pixels + 4 lightness buckets for greys
        val count = IntArray(22)
        val sumR = LongArray(22)
        val sumG = LongArray(22)
        val sumB = LongArray(22)
        val sumS = FloatArray(22)
        val hsl = FloatArray(3)
        val step = maxOf(1, px.size / 6000)
        var i = 0
        while (i < px.size) {
            val p = px[i]
            i += step
            if ((p ushr 24) < 128) continue // transparent
            val r = (p shr 16) and 0xFF
            val g = (p shr 8) and 0xFF
            val b = p and 0xFF
            rgbToHsl(r, g, b, hsl)
            val bucket = if (hsl[1] < 0.15f || hsl[2] < 0.06f || hsl[2] > 0.95f) {
                18 + (hsl[2] * 4).toInt().coerceIn(0, 3)
            } else {
                (hsl[0] / 20f).toInt().coerceIn(0, 17)
            }
            count[bucket]++
            sumR[bucket] += r.toLong(); sumG[bucket] += g.toLong(); sumB[bucket] += b.toLong()
            sumS[bucket] += hsl[1]
        }
        val total = count.sum().takeIf { it > 0 } ?: return null
        val ranked = (0 until 22)
            .filter { count[it] > total / 100 } // ignore specks
            .sortedByDescending { count[it].toFloat() / total * (0.35f + sumS[it] / count[it]) }
        val picked = ArrayList<Int>(4)
        for (bk in ranked) {
            val n = count[bk]
            val c = glowable(rgb((sumR[bk] / n).toInt(), (sumG[bk] / n).toInt(), (sumB[bk] / n).toInt()))
            // skip near-copies: a dark cover otherwise gives four almost identical blacks
            if (picked.size < 4 && picked.none { labDistance(it, c) < 14.0 }) picked += c
        }
        // Black-and-white covers boil down to one grey: add a lighter and a darker shade of it.
        if (picked.size == 1) {
            picked += shade(picked[0], +0.14f)
            picked += shade(picked[0], -0.12f)
        }
        return picked.map { Color(it) }.takeIf { it.size >= 2 }
    }

    /** Pull a color into a visible lightness range; greys become a silver glow. */
    private fun glowable(c: Int): Int {
        val hsl = FloatArray(3)
        rgbToHsl((c shr 16) and 0xFF, (c shr 8) and 0xFF, c and 0xFF, hsl)
        val grey = hsl[1] < 0.15f
        hsl[2] = hsl[2].coerceIn(if (grey) 0.5f else 0.4f, 0.72f)
        return hslToRgb(hsl)
    }

    private fun shade(c: Int, dl: Float): Int {
        val hsl = FloatArray(3)
        rgbToHsl((c shr 16) and 0xFF, (c shr 8) and 0xFF, c and 0xFF, hsl)
        hsl[2] = (hsl[2] + dl).coerceIn(0.35f, 0.8f)
        return hslToRgb(hsl)
    }

    private fun rgb(r: Int, g: Int, b: Int) = (0xFF shl 24) or (r shl 16) or (g shl 8) or b

    private fun rgbToHsl(r8: Int, g8: Int, b8: Int, out: FloatArray) {
        val r = r8 / 255f
        val g = g8 / 255f
        val b = b8 / 255f
        val mx = max(r, max(g, b))
        val mn = min(r, min(g, b))
        val d = mx - mn
        val l = (mx + mn) / 2f
        val h: Float
        val s: Float
        if (d == 0f) {
            h = 0f; s = 0f
        } else {
            h = when (mx) {
                r -> ((g - b) / d) % 6f
                g -> (b - r) / d + 2f
                else -> (r - g) / d + 4f
            } * 60f
            s = d / (1f - abs(2f * l - 1f))
        }
        out[0] = (h + 360f) % 360f
        out[1] = s.coerceIn(0f, 1f)
        out[2] = l.coerceIn(0f, 1f)
    }

    private fun hslToRgb(hsl: FloatArray): Int {
        val h = hsl[0]
        val s = hsl[1]
        val l = hsl[2]
        val c = (1f - abs(2f * l - 1f)) * s
        val m = l - 0.5f * c
        val x = c * (1f - abs((h / 60f) % 2f - 1f))
        val (r, g, b) = when ((h / 60f).toInt()) {
            0 -> Triple(c, x, 0f)
            1 -> Triple(x, c, 0f)
            2 -> Triple(0f, c, x)
            3 -> Triple(0f, x, c)
            4 -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        fun ch(v: Float) = ((v + m) * 255f).toInt().coerceIn(0, 255)
        return rgb(ch(r), ch(g), ch(b))
    }

    private fun labDistance(a: Int, b: Int): Double {
        val la = lab(a)
        val lb = lab(b)
        return sqrt((la[0] - lb[0]).let { it * it } + (la[1] - lb[1]).let { it * it } + (la[2] - lb[2]).let { it * it })
    }

    private fun lab(c: Int): DoubleArray {
        fun lin(v: Int): Double {
            val s = v / 255.0
            return if (s <= 0.04045) s / 12.92 else Math.pow((s + 0.055) / 1.055, 2.4)
        }
        val r = lin((c shr 16) and 0xFF)
        val g = lin((c shr 8) and 0xFF)
        val b = lin(c and 0xFF)
        val x = (r * 0.4124 + g * 0.3576 + b * 0.1805) / 0.95047
        val y = r * 0.2126 + g * 0.7152 + b * 0.0722
        val z = (r * 0.0193 + g * 0.1192 + b * 0.9505) / 1.08883
        fun f(t: Double) = if (t > 0.008856) cbrt(t) else 7.787 * t + 16.0 / 116.0
        val fx = f(x)
        val fy = f(y)
        val fz = f(z)
        return doubleArrayOf(116 * fy - 16, 500 * (fx - fy), 200 * (fy - fz))
    }
}
