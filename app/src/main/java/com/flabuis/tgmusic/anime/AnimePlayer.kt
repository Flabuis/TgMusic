@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.flabuis.tgmusic.anime

import android.app.Activity
import android.content.pm.ActivityInfo
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.annotation.OptIn as AndroidOptIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.ui.PlayerView
import com.flabuis.tgmusic.td.TgDataSource
import com.flabuis.tgmusic.ui.LetterCover
import com.flabuis.tgmusic.ui.TdImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * A video player for the anime screens: plays Telegram files (tg://) and downloaded ones
 * (file://), keeps the screen on while playing, and is released with the screen.
 */
@AndroidOptIn(UnstableApi::class)
@Composable
internal fun rememberVideoPlayer(): ExoPlayer {
    val context = LocalContext.current
    val view = LocalView.current
    val player = remember {
        val source = ProgressiveMediaSource.Factory(DefaultDataSource.Factory(context, TgDataSource.Factory()))
            // a slow moment in Telegram shouldn't end the episode with an error
            .setLoadErrorHandlingPolicy(DefaultLoadErrorHandlingPolicy(6))
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(source)
            // start after ~0.7 s of video instead of the default 2.5 s
            .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(5_000, 50_000, 700, 1_500).build())
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),
                /* handleAudioFocus = */ true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setSeekBackIncrementMs(10_000)
            .setSeekForwardIncrementMs(10_000)
            .build()
    }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                view.keepScreenOn = isPlaying
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            view.keepScreenOn = false
            player.release()
        }
    }
    return player
}

/** Player position, refreshed twice a second. */
@Composable
internal fun rememberPlayerPosition(player: Player): State<Long> = produceState(0L, player) {
    while (true) {
        value = player.currentPosition
        delay(500)
    }
}

/** Fullscreen: landscape, no system bars; everything back to normal when the screen closes. */
@Composable
internal fun FullscreenEffect(fullscreen: Boolean) {
    val context = LocalContext.current
    val view = LocalView.current
    LaunchedEffect(fullscreen) {
        val activity = context as? Activity ?: return@LaunchedEffect
        val controller = WindowCompat.getInsetsController(activity.window, view)
        if (fullscreen) {
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            val activity = context as? Activity ?: return@onDispose
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            WindowCompat.getInsetsController(activity.window, view).show(WindowInsetsCompat.Type.systemBars())
        }
    }
}

/** Why the video stopped, in words, or null while it plays fine. */
@Composable
internal fun rememberPlayError(player: Player): State<String?> = produceState<String?>(null, player) {
    val listener = object : Player.Listener {
        override fun onPlayerError(error: PlaybackException) {
            value = if (error.cause?.message == "Файл нельзя скачать") "Telegram не даёт скачать это видео"
            else "Видео не грузится. Проверь интернет"
        }
        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_READY) value = null
        }
    }
    player.addListener(listener)
    try {
        kotlinx.coroutines.awaitCancellation()
    } finally {
        player.removeListener(listener)
    }
}

/**
 * The video with its overlays: "skip opening", a busy veil while the bot works and
 * a "try again" when the video stopped loading.
 */
@AndroidOptIn(UnstableApi::class)
@Composable
internal fun VideoBox(
    player: ExoPlayer,
    fullscreen: Boolean,
    onFullscreen: (Boolean) -> Unit,
    opening: IntRange?,
    positionMs: Long,
    busy: String?,
    modifier: Modifier = Modifier,
) {
    val toggle by rememberUpdatedState(onFullscreen)
    val playError by rememberPlayError(player)
    Box(modifier.background(Color.Black)) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    this.player = player
                    setShowNextButton(false)
                    setShowPreviousButton(false)
                    // a spinner instead of a frozen frame while the next part loads
                    setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                    setFullscreenButtonClickListener { full -> toggle(full) }
                }
            },
            update = { it.setFullscreenButtonState(fullscreen) },
            modifier = Modifier.fillMaxSize(),
        )
        if (opening != null && positionMs / 1000 in opening.first until opening.last - 2) {
            Button(
                onClick = { player.seekTo(opening.last * 1000L) },
                shapes = ButtonDefaults.shapes(),
                colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black),
                modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp, 56.dp),
            ) { Text("Пропустить опенинг") }
        }
        val err = playError
        if (err != null && busy == null) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                    Text(err, color = Color.White, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = { player.prepare(); player.play() }, // from the same spot
                        shapes = ButtonDefaults.shapes(),
                        colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black),
                    ) { Text("Ещё раз") }
                }
            }
        }
        busy?.let {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    LoadingIndicator(Modifier.size(56.dp), color = Color.White)
                    Spacer(Modifier.height(8.dp))
                    Text(it, color = Color.White, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 24.dp))
                }
            }
        }
    }
}

private object PosterCache {
    private val cache = object : LruCache<String, ImageBitmap>(16 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
    }

    fun peek(path: String?): ImageBitmap? = path?.let { cache.get(it) }

    suspend fun load(path: String): ImageBitmap? {
        cache.get(path)?.let { return it }
        val bmp = withContext(Dispatchers.IO) {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, bounds)
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= 480 && bounds.outHeight / (sample * 2) >= 480) sample *= 2
            BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
        } ?: return null
        cache.put(path, bmp)
        return bmp
    }
}

/** A poster: the saved copy if there is one, else the Telegram picture, else a letter. */
@Composable
internal fun PosterImage(poster: String?, fileId: Int?, title: String, modifier: Modifier = Modifier) {
    val bitmap by produceState(PosterCache.peek(poster), poster) {
        if (value == null && poster != null) value = PosterCache.load(poster)
    }
    val b = bitmap
    if (b != null) {
        Image(b, null, modifier, contentScale = ContentScale.Crop)
    } else {
        TdImage(fileId, null, modifier) { LetterCover(title, Modifier.fillMaxSize()) }
    }
}
