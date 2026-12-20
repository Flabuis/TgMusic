package com.flabuis.tgmusic.player

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.source.ShuffleOrder
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.flabuis.tgmusic.data.ListenStats
import com.flabuis.tgmusic.data.MixCurves
import com.flabuis.tgmusic.data.MixEdit
import com.flabuis.tgmusic.data.MixEdits
import com.flabuis.tgmusic.data.MixParam
import com.flabuis.tgmusic.data.MixStyle
import com.flabuis.tgmusic.data.Settings
import com.flabuis.tgmusic.td.TgDataSource
import com.flabuis.tgmusic.ui.ImageCache
import com.flabuis.tgmusic.ui.MainActivity
import com.flabuis.tgmusic.widget.WidgetState
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.cos
import kotlin.math.sin

/** Background playback: notification, lock screen and headphone buttons come from MediaSession. */
@UnstableApi
class PlaybackService : MediaSessionService() {

    private var session: MediaSession? = null
    private val scope = MainScope()
    private var fadeJob: Job? = null
    private var fadingOut: ExoPlayer? = null

    private val musicAttributes = AudioAttributes.Builder()
        .setUsage(C.USAGE_MEDIA)
        .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
        .build()

    private val listener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (!isPlaying) BassMeter.reset()
            refreshWidget()
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val p = session?.player as? ExoPlayer ?: return
            mediaItem?.let { loadArtwork(p, it) }
            refreshWidget()
        }

        override fun onPlayerError(error: PlaybackException) {
            // the preloaded next player shares this listener: only the audible one is rescued here
            val p = session?.player as? ExoPlayer ?: return
            if (p.playerError === error) recover(p, error)
        }
    }

    // ---------- Recovery after a playback failure ----------

    private var tempoJob: Job? = null
    /** Players that failed once: they go on at normal speed, without tempo matching. */
    private var noTempo: ExoPlayer? = null
    private var failedItem: String? = null
    private var failedAt = 0L
    private var skips = 0

    /**
     * Sound processing or decoding broke: pick the track up where it stopped; if it breaks again
     * right away, go to the next one. Network errors are left alone, or being offline would
     * skip through the whole queue.
     */
    private fun recover(p: ExoPlayer, error: PlaybackException) {
        if (error.errorCode in 2000..2999) return
        tempoJob?.cancel()
        noTempo = p
        val id = p.currentMediaItem?.mediaId
        val now = SystemClock.elapsedRealtime()
        if (now - failedAt > 30_000) skips = 0
        val again = id == failedItem && now - failedAt < 30_000
        failedItem = id
        failedAt = now
        if (again) {
            if (skips >= 3 || !p.hasNextMediaItem()) return
            skips++
            p.seekToNextMediaItem()
        }
        p.setPlaybackSpeed(1f)
        p.prepare()
    }

    /** A player that measures the bass and streams from Telegram. */
    private fun newPlayer(): ExoPlayer {
        val fx = MixFx()
        // Audio is measured on its way to the speaker and shown in sync with what you hear.
        val renderers = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean,
            ): AudioSink = MeteringAudioSink(
                DefaultAudioSink.Builder(context)
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .setAudioProcessors(arrayOf(EqProcessor(), fx))
                    .build()
            )
        }
        // Tempo stays in ExoPlayer's own Sonic. Tempo inside AudioTrack (setPlaybackParams) made
        // the sound freeze for about a second right after a transition, and it also makes the
        // AudioTrack buffer 8x longer, so effects were heard seconds after the volume changes.
        return ExoPlayer.Builder(this, renderers)
            .setMediaSourceFactory(ProgressiveMediaSource.Factory(TgDataSource.Factory()))
            .setAudioAttributes(musicAttributes, /* handleAudioFocus = */ true)
            .setHandleAudioBecomingNoisy(true) // pause when headphones are unplugged
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
            .also {
                it.addListener(listener)
                fxs[it] = fx
            }
    }

    private val fxs = HashMap<ExoPlayer, MixFx>()

    private fun releasePlayer(p: ExoPlayer) {
        fxs.remove(p)
        if (noTempo === p) noTempo = null
        p.release()
    }

    override fun onCreate() {
        super.onCreate()
        val openApp = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        session = MediaSession.Builder(this, newPlayer())
            .setSessionActivity(openApp)
            .setCallback(object : MediaSession.Callback {
                // Items coming from a controller lose their URI, so rebuild it from mediaId.
                override fun onAddMediaItems(
                    mediaSession: MediaSession,
                    controller: MediaSession.ControllerInfo,
                    mediaItems: MutableList<MediaItem>
                ): ListenableFuture<MutableList<MediaItem>> {
                    val resolved = mediaItems.map { item ->
                        val fileId = item.mediaId.substringAfterLast('_').toIntOrNull()
                        if (fileId == null) item
                        else item.buildUpon().setUri(TgDataSource.uriFor(fileId)).build()
                    }.toMutableList()
                    return Futures.immediateFuture(resolved)
                }
            })
            .build()

        watchForCrossfade()
        MixControl.preview = { id, at -> scope.launch { previewMix(id, at) } }
        MixControl.stop = { scope.launch { abortTransition(); session?.player?.pause() } }
        vibrateWithBass()
        countListening()
    }

    // ---------- Listening stats (yearly report) ----------

    /**
     * Once a second: adds the time actually heard to the current track. A listen counts as
     * a play after 30 seconds (or half of a short track); replaying with "repeat one" or
     * jumping back to the start counts again.
     */
    private fun countListening() {
        scope.launch {
            var last = SystemClock.elapsedRealtime()
            var key: String? = null
            var heard = 0L
            var counted = false
            var lastPos = 0L
            while (isActive) {
                delay(1000)
                val now = SystemClock.elapsedRealtime()
                val dt = (now - last).coerceIn(0L, 3000L)
                last = now
                val p = session?.player
                if (p == null || !p.isPlaying) {
                    ListenStats.flush()
                    continue
                }
                val item = p.currentMediaItem ?: continue
                val pos = p.currentPosition
                if (item.mediaId != key || (pos < 5000 && lastPos > pos + 10_000)) {
                    key = item.mediaId
                    heard = 0
                    counted = false
                }
                lastPos = pos
                heard += dt
                val dur = p.duration
                val needed = if (dur > 0 && dur != C.TIME_UNSET) minOf(30_000L, dur / 2) else 30_000L
                val newPlay = !counted && heard >= needed
                if (newPlay) counted = true
                val meta = item.mediaMetadata
                ListenStats.add(
                    mediaId = item.mediaId,
                    title = meta.title?.toString().orEmpty(),
                    artist = meta.artist?.toString().orEmpty(),
                    cover = meta.extras?.getInt(EXTRA_COVER_SMALL) ?: 0,
                    deltaMs = dt,
                    newPlay = newPlay,
                )
            }
        }
    }

    // ---------- Bass vibration ----------

    /** Buzzes on each bass hit; the harder the kick, the stronger the buzz. */
    private fun vibrateWithBass() {
        val vibrator = if (Build.VERSION.SDK_INT >= 31) {
            (getSystemService(VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
        } else {
            @Suppress("DEPRECATION") getSystemService(VIBRATOR_SERVICE) as Vibrator
        }
        if (!vibrator.hasVibrator()) return
        scope.launch {
            var prev = 0f
            var lastBuzz = 0L
            while (isActive) {
                delay(15)
                if (!Settings.bassVibration.value || session?.player?.isPlaying != true) {
                    prev = 0f
                    continue
                }
                val bass = BassMeter.bass
                val now = System.currentTimeMillis()
                // a hit = bass jumps up sharply (not just stays loud)
                if (bass > 0.3f && bass - prev > 0.15f && now - lastBuzz > 110) {
                    lastBuzz = now
                    val ms = (18 + bass * 32).toLong()
                    val effect = if (vibrator.hasAmplitudeControl()) {
                        VibrationEffect.createOneShot(ms, (40 + bass * 215).toInt().coerceIn(1, 255))
                    } else {
                        VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE)
                    }
                    if (Build.VERSION.SDK_INT >= 33) {
                        vibrator.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_MEDIA))
                    } else {
                        @Suppress("DEPRECATION") vibrator.vibrate(effect)
                    }
                }
                prev = bass
            }
        }
    }

    // ---------- Crossfade and Mix ----------

    /** Next player, already loaded and waiting silently a few seconds before the transition. */
    private var armed: ExoPlayer? = null
    private var armedPlan: MixPlan? = null
    private var analysisKey: String? = null

    /** Watches the end of each track and starts the next one early, overlapping. */
    private fun watchForCrossfade() {
        scope.launch {
            while (isActive) {
                val p = session?.player as? ExoPlayer
                if (p == null || fadeJob?.isActive == true || !p.isPlaying) {
                    delay(150)
                    continue
                }
                if (Settings.mixOn.value) requestAnalysis(p)
                val plan = planFor(p)
                if (plan == null) {
                    disarm()
                    delay(100)
                    continue
                }
                val pos = p.currentPosition
                val ap = armedPlan
                if (ap != null && (ap.itemId != plan.itemId || ap.startAt != plan.startAt || ap.nextStart != plan.nextStart)) disarm()
                val left = plan.startAt - pos
                when {
                    left > 3000 -> { disarm(); delay(100) }
                    left > 300 -> {
                        if (armed == null) arm(p, plan)
                        delay(if (left > 600) 100 else 20)
                    }
                    left > 0 -> {
                        // land exactly on the beat
                        delay(left)
                        if (session?.player === p && p.isPlaying) startTransition(p, plan)
                    }
                    else -> {
                        // late (user seeked into the end): overlap whatever is left, no beat sync
                        val end = plan.startAt + plan.length
                        val rest = end - pos
                        if (rest >= 500) {
                            disarm()
                            startTransition(p, MixPlan(plan.itemId, plan.nextId, pos, rest, plan.style, plan.nextStart, 1f, plan.beatMs))
                        } else delay(100)
                    }
                }
            }
        }
    }

    /** Ask the analyzer about the current and the next track (it remembers what it already did). */
    private fun requestAnalysis(p: ExoPlayer) {
        val cur = p.currentMediaItem?.mediaId ?: return
        val next = if (p.hasNextMediaItem()) p.getMediaItemAt(p.nextMediaItemIndex).mediaId else ""
        val key = "$cur|$next"
        if (key == analysisKey) return
        analysisKey = key
        MixAnalyzer.request(cur, prefetch = false)
        if (next.isNotEmpty()) MixAnalyzer.request(next, prefetch = true)
    }

    private fun planFor(p: ExoPlayer): MixPlan? {
        if (p.repeatMode == Player.REPEAT_MODE_ONE || !p.hasNextMediaItem()) return null
        val duration = p.duration
        if (duration == C.TIME_UNSET) return null
        val curId = p.currentMediaItem?.mediaId ?: return null
        val nextId = p.getMediaItemAt(p.nextMediaItemIndex).mediaId
        val mix = Settings.mixOn.value
        if (mix) {
            val a = MixAnalyzer.get(curId)
            val b = MixAnalyzer.get(nextId)
            if (a != null && b != null) {
                MixPlanner.plan(curId, nextId, duration, a, b, Settings.mixStyle.value, MixEdits.effective(curId, nextId))
                    ?.let { return it }
            }
        }
        var fadeMs = Settings.crossfadeSec.value * 1000L
        if (mix && fadeMs <= 0) fadeMs = 6000 // Mix on but the track isn't analysed yet
        if (fadeMs <= 0 || duration < fadeMs * 3) return null
        return MixPlan(curId, nextId, duration - fadeMs, fadeMs, MixStyle.FADE, 0L, 1f, 0f)
    }

    /** Stops a running transition at once: the old track goes silent, the new one plays as is. */
    private fun abortTransition() {
        fadeJob?.cancel()
        fadeJob = null
        tempoJob?.cancel()
        fadingOut?.let { releasePlayer(it) }
        fadingOut = null
        (session?.player as? ExoPlayer)?.let {
            it.volume = 1f
            fxs[it]?.neutral()
            it.setPlaybackSpeed(1f)
        }
        disarm()
    }

    /** Editor's "listen": jump to a few seconds before the transition of [fromId] and play. */
    private fun previewMix(fromId: String, atMs: Long) {
        abortTransition()
        val p = session?.player as? ExoPlayer ?: return
        val idx = (0 until p.mediaItemCount).firstOrNull { p.getMediaItemAt(it).mediaId == fromId } ?: return
        p.seekTo(idx, atMs.coerceAtLeast(0L))
        p.play()
    }

    /** Loads the next track a few seconds early, paused and silent, so it starts exactly on time. */
    private fun arm(old: ExoPlayer, plan: MixPlan) {
        val next = newPlayer()
        val items = (0 until old.mediaItemCount).map { old.getMediaItemAt(it) }
        next.setMediaItems(items, old.nextMediaItemIndex, plan.nextStart)
        next.repeatMode = old.repeatMode
        if (old.shuffleModeEnabled) {
            next.setShuffleOrder(ShuffleOrder.DefaultShuffleOrder(shuffleOrderOf(old), System.nanoTime()))
            next.shuffleModeEnabled = true
        }
        next.volume = 0f
        next.playWhenReady = false
        if (plan.speed != 1f) next.setPlaybackSpeed(plan.speed)
        next.prepare()
        armed = next
        armedPlan = plan
    }

    private fun disarm() {
        armed?.let { releasePlayer(it) }
        armed = null
        armedPlan = null
    }

    /**
     * Two players at once: the new one starts the next track and becomes the session player
     * (notification, app UI follow it), the old one goes out underneath with the chosen effect.
     */
    private fun startTransition(old: ExoPlayer, plan: MixPlan) {
        var next = armed
        val wanted = if (old.hasNextMediaItem()) old.getMediaItemAt(old.nextMediaItemIndex).mediaId else null
        if (next == null || armedPlan !== plan || next.currentMediaItem?.mediaId != wanted) {
            disarm()
            arm(old, plan)
            next = armed!!
        }
        armed = null
        armedPlan = null

        // The old player must only finish its current song and then stop. Without this it
        // moved on to the next song by itself, and you heard that song start a second time.
        old.removeListener(listener)
        val current = old.currentMediaItemIndex
        if (current + 1 < old.mediaItemCount) old.removeMediaItems(current + 1, old.mediaItemCount)
        if (current > 0) old.removeMediaItems(0, current)
        old.shuffleModeEnabled = false
        old.repeatMode = Player.REPEAT_MODE_OFF

        // Only the new player keeps audio focus; the old one just finishes quietly.
        old.setAudioAttributes(musicAttributes, false)
        old.setHandleAudioBecomingNoisy(false)
        if (next.playerError != null) { // failed while waiting silently
            next.setPlaybackSpeed(1f)
            noTempo = next
            next.prepare()
        }
        next.play()
        PlayerConnection.markForward()
        session?.player = next

        val fxOld = fxs[old]
        val fxNew = fxs[next]
        fxOld?.echoDelayMs = if (plan.beatMs > 0f) plan.beatMs * 0.75f else 375f
        fadingOut = old
        fadeJob = scope.launch {
            while (true) {
                // paused during the transition: stop both; resumed: both go on
                if (!next.playWhenReady) {
                    if (old.playWhenReady) old.pause()
                } else if (!old.playWhenReady && old.playbackState != Player.STATE_ENDED) old.play()

                // progress follows the old track, so a pause doesn't break the transition
                val t = ((old.currentPosition - plan.startAt).toFloat() / plan.length).coerceIn(0f, 1f)
                applyCurve(plan.style, t, plan, old, next, fxOld, fxNew)
                // Two loud tracks at full volume together go over the top and the speaker wheezes.
                val sum = old.volume + next.volume
                if (sum > 1f) {
                    old.volume = old.volume / sum
                    next.volume = next.volume / sum
                }
                if (t >= 1f || old.playbackState == Player.STATE_ENDED || old.playbackState == Player.STATE_IDLE) break
                delay(30)
            }
            next.volume = 1f
            fxNew?.neutral()
            releasePlayer(old)
            fadingOut = null
            // Back to the track's own tempo, slowly enough not to be heard. Every speed change
            // drains the sound chain once, so there are few of them: steps of a fraction of a
            // percent, under a second apart, are not heard, and there are no clicks to pile up.
            if (plan.speed != 1f && noTempo !== next) tempoJob = scope.launch {
                val steps = 10
                for (i in 1..steps) {
                    delay(800)
                    if (session?.player !== next || noTempo === next) break
                    next.setPlaybackSpeed(plan.speed + (1f - plan.speed) * i / steps)
                }
            }
        }
    }

    /** Volumes and effects of both tracks at moment [t] (0 = start of the transition, 1 = end). */
    private fun applyCurve(style: MixStyle, t: Float, plan: MixPlan, old: ExoPlayer, next: ExoPlayer, fxOld: MixFx?, fxNew: MixFx?) {
        fun ramp(from: Float, to: Float) = ((t - from) / (to - from)).coerceIn(0f, 1f)
        fun up(x: Float) = sin(x * PI / 2).toFloat()
        fun down(x: Float) = cos(x * PI / 2).toFloat()
        /** 0 = off, 1 = [max] Hz; sweeps evenly by ear (exponentially). */
        fun sweep(x: Float, min: Float, max: Float) = if (x <= 0.01f) 0f else min * (max / min).pow(x)

        when (style) {
            MixStyle.CUSTOM -> {
                // lines drawn in the editor; read live, so tweaks are heard during the preview
                val e = MixEdits.effective(plan.itemId, plan.nextId) ?: MixEdit(style = MixStyle.CUSTOM)
                fun v(new: Boolean, p: MixParam) = MixCurves.valueAt(e.curve(new, p), t).coerceIn(0f, 1f)
                old.volume = v(false, MixParam.VOLUME)
                next.volume = v(true, MixParam.VOLUME)
                fxOld?.bassDb = shelfDb(v(false, MixParam.BASS))
                fxOld?.highsDb = shelfDb(v(false, MixParam.HIGHS))
                fxNew?.bassDb = shelfDb(v(true, MixParam.BASS))
                fxNew?.highsDb = shelfDb(v(true, MixParam.HIGHS))
            }
            MixStyle.FADE, MixStyle.AUTO -> {
                // equal-power curve: loudness stays even in the middle
                next.volume = up(t)
                old.volume = down(t)
            }
            MixStyle.BLEND -> {
                // both play in tempo; at the middle the bass jumps from the old track to the new one
                val w = if (plan.beatMs > 0f) (plan.beatMs / plan.length).coerceIn(0.02f, 0.1f) else 0.05f
                val x = ramp(0.5f - w, 0.5f + w)
                val swap = x * x * (3 - 2 * x)
                fxNew?.highPassHz = sweep(1f - swap, 30f, 300f)
                fxOld?.highPassHz = sweep(swap, 30f, 300f)
                next.volume = up(ramp(0f, 0.45f))
                old.volume = down(ramp(0.6f, 1f))
            }
            MixStyle.RISE -> {
                // old one rises away through a filter, new one comes out of a muffled sound
                fxOld?.highPassHz = sweep(ramp(0f, 0.9f), 30f, 2500f)
                old.volume = down(ramp(0.55f, 1f))
                val open = ramp(0f, 0.75f)
                fxNew?.lowPassHz = if (open >= 1f) 0f else 300f * (18000f / 300f).pow(open)
                next.volume = up(ramp(0f, 0.5f))
            }
            MixStyle.ECHO -> {
                // old track is cut, only its echo in tempo stays and dies away
                val cut = ramp(0.1f, 0.3f)
                fxOld?.echoFeedback = 0.55f
                fxOld?.echoWet = 0.7f
                fxOld?.echoSend = 1f - cut
                fxOld?.dry = 1f - cut
                old.volume = down(ramp(0.5f, 1f))
                next.volume = up(ramp(0.2f, 0.55f))
            }
        }
    }

    /** Line value 0..1 -> EQ gain: 1 = untouched, 0 = practically gone (-40 dB). */
    private fun shelfDb(v: Float): Float =
        if (v >= 0.995f) 0f else (20f * log10(v.coerceAtLeast(0.01f))).coerceAtLeast(-40f)

    /** Current shuffled play order of [p], so the new player continues the same shuffle. */
    private fun shuffleOrderOf(p: ExoPlayer): IntArray {
        val timeline = p.currentTimeline
        val order = ArrayList<Int>(timeline.windowCount)
        var i = timeline.getFirstWindowIndex(true)
        while (i != C.INDEX_UNSET && order.size < timeline.windowCount) {
            order += i
            i = timeline.getNextWindowIndex(i, Player.REPEAT_MODE_OFF, true)
        }
        return if (order.size == timeline.windowCount) order.toIntArray() else IntArray(timeline.windowCount) { it }
    }

    // ---------- Home screen widget ----------

    private var widgetJob: Job? = null

    /** Tells the widget what's playing (title, cover, play/pause). */
    private fun refreshWidget() {
        val p = session?.player ?: return
        val item = p.currentMediaItem ?: return
        val meta = item.mediaMetadata
        val playing = p.isPlaying || (p.playWhenReady && p.playbackState == Player.STATE_BUFFERING)
        widgetJob?.cancel()
        widgetJob = scope.launch {
            val cover = meta.artworkUri?.path
                ?: (meta.extras?.getInt(EXTRA_COVER_SMALL) ?: 0).takeIf { it != 0 }?.let { id ->
                    try { ImageCache.path(id) } catch (e: Exception) { null }
                }
            try {
                WidgetState.update(
                    this@PlaybackService,
                    title = meta.title?.toString() ?: "TgMusic",
                    artist = meta.artist?.toString() ?: "",
                    playing = playing,
                    coverPath = cover,
                )
            } catch (_: Exception) {
            }
        }
    }

    // ---------- Artwork ----------

    /** Puts the album cover into the notification / lock screen once it's downloaded. */
    private fun loadArtwork(player: ExoPlayer, item: MediaItem) {
        if (item.mediaMetadata.artworkUri != null) return
        val large = item.mediaMetadata.extras?.getInt(EXTRA_COVER_LARGE) ?: 0
        val small = item.mediaMetadata.extras?.getInt(EXTRA_COVER_SMALL) ?: 0
        if (large == 0 && small == 0) return
        scope.launch {
            val path = listOf(large, small).filter { it != 0 }.distinct().firstNotNullOfOrNull { id ->
                try { ImageCache.path(id) } catch (e: Exception) { null }
            } ?: return@launch
            for (i in 0 until player.mediaItemCount) {
                val current = player.getMediaItemAt(i)
                if (current.mediaId == item.mediaId) {
                    player.replaceMediaItem(
                        i,
                        current.buildUpon().setMediaMetadata(
                            current.mediaMetadata.buildUpon().setArtworkUri(Uri.fromFile(File(path))).build()
                        ).build()
                    )
                    refreshWidget()
                    break
                }
            }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = session?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        MixControl.preview = null
        MixControl.stop = null
        ListenStats.flush()
        scope.cancel()
        disarm()
        fadingOut?.release()
        fadingOut = null
        fxs.clear()
        session?.run {
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }
}
