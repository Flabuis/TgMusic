package com.flabuis.tgmusic.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import kotlin.math.exp
import kotlin.math.min

/** 33⅓ оборота в минуту = 200 градусов в секунду. */
private const val SPIN_DEG_PER_SEC = 200f

/**
 * Виниловая пластинка с обложкой трека в центре.
 *
 * Чтобы не лагало на слабом телефоне:
 *  - бороздки рисуются один раз (drawWithCache) и перерисовываются только при смене размера;
 *  - диск с этикеткой лежат в своём слое, каждый кадр меняется только угол поворота слоя,
 *    содержимое заново не рисуется и ничего не перекомпоновывается;
 *  - блик и тень стоят неподвижно в отдельном слое, свет не крутится вместе с пластинкой;
 *  - цикл кадров живёт, только пока пластинка крутится: на паузе она плавно
 *    останавливается, и цикл выключается совсем.
 */
@Composable
internal fun VinylDisc(
    coverId: Int?,
    fallbackId: Int?,
    title: String,
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
) {
    val angle = remember { mutableFloatStateOf(0f) }
    val speed = remember { mutableFloatStateOf(0f) }

    LaunchedEffect(isPlaying) {
        var last = 0L
        val target = if (isPlaying) SPIN_DEG_PER_SEC else 0f
        // разгон быстрый, остановка подольше, как у настоящего проигрывателя
        val tau = if (isPlaying) 0.35f else 0.9f
        while (true) {
            withFrameNanos { now ->
                val dt = if (last == 0L) 0f else ((now - last) / 1e9f).coerceAtMost(0.05f)
                last = now
                val k = 1f - exp(-dt / tau)
                speed.floatValue += (target - speed.floatValue) * k
                angle.floatValue = (angle.floatValue + speed.floatValue * dt) % 360f
            }
            if (!isPlaying && speed.floatValue < 0.5f) {
                speed.floatValue = 0f
                break
            }
        }
    }

    Box(modifier.shadow(18.dp, CircleShape, clip = false)) {
        // Крутящаяся часть: диск + этикетка. Каждый кадр меняется только rotationZ.
        Box(
            Modifier.fillMaxSize().graphicsLayer { rotationZ = angle.floatValue },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.fillMaxSize().drawWithCache {
                val r = min(size.width, size.height) / 2f
                val c = Offset(size.width / 2f, size.height / 2f)
                val body = Brush.radialGradient(
                    0f to Color(0xFF1C1C1C),
                    0.4f to Color(0xFF0E0E0E),
                    0.97f to Color(0xFF151515),
                    1f to Color(0xFF050505),
                    center = c, radius = r,
                )
                val groove = Stroke(width = (r * 0.004f).coerceAtLeast(1f))
                val grooveColor = Color.White.copy(alpha = 0.05f)
                val grooveDark = Color.Black.copy(alpha = 0.35f)
                // небольшая неровность, чтобы при вращении было видно, что диск крутится
                val mark = Brush.sweepGradient(
                    0f to Color.Transparent,
                    0.02f to Color.White.copy(alpha = 0.05f),
                    0.05f to Color.Transparent,
                    0.5f to Color.Transparent,
                    0.52f to Color.White.copy(alpha = 0.04f),
                    0.56f to Color.Transparent,
                    1f to Color.Transparent,
                    center = c,
                )
                onDrawBehind {
                    drawCircle(body, r, c)
                    var rr = r * 0.97f
                    var i = 0
                    while (rr > r * 0.40f) {
                        drawCircle(if (i % 3 == 0) grooveColor else grooveDark, rr, c, style = groove)
                        rr -= r * 0.012f
                        i++
                    }
                    // пустые дорожки между песнями
                    drawCircle(Color.Black.copy(alpha = 0.6f), r * 0.72f, c, style = Stroke(r * 0.01f))
                    drawCircle(Color.Black.copy(alpha = 0.6f), r * 0.55f, c, style = Stroke(r * 0.01f))
                    drawCircle(mark, r * 0.97f, c)
                }
            }) {}
            // этикетка с обложкой
            Box(Modifier.fillMaxSize(0.38f).clip(CircleShape)) {
                TdImage(coverId, null, Modifier.fillMaxSize(), maxPx = 480, fallbackId = fallbackId) {
                    LetterCover(title, Modifier.fillMaxSize())
                }
            }
            // дырка под шпиндель
            Canvas(Modifier.fillMaxSize(0.035f)) {
                drawCircle(Color(0xFF0A0A0A))
                drawCircle(Color.White.copy(alpha = 0.25f), style = Stroke(1.5f))
            }
        }
        // Неподвижный блик: свет падает сбоку, пластинка крутится под ним.
        Canvas(Modifier.fillMaxSize().drawWithCache {
            val c = Offset(size.width / 2f, size.height / 2f)
            val sheen = Brush.sweepGradient(
                0f to Color.Transparent,
                0.08f to Color.White.copy(alpha = 0.10f),
                0.16f to Color.Transparent,
                0.5f to Color.Transparent,
                0.58f to Color.White.copy(alpha = 0.08f),
                0.66f to Color.Transparent,
                1f to Color.Transparent,
                center = c,
            )
            val r = min(size.width, size.height) / 2f
            onDrawBehind {
                // только по винилу, этикетку не трогаем
                drawCircle(sheen, r * 0.69f, c, style = Stroke(r * 0.58f))
            }
        }) {}
    }
}
