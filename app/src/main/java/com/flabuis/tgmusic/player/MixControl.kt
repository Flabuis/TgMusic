package com.flabuis.tgmusic.player

/**
 * Direct line from the transition editor to the player (same app process).
 * Set by [PlaybackService] while it runs.
 */
object MixControl {
    /** Play the transition after track `mediaId`, starting from position `ms` of that track. */
    @Volatile var preview: ((mediaId: String, ms: Long) -> Unit)? = null
    /** Stop the preview: cut the transition and pause. */
    @Volatile var stop: (() -> Unit)? = null
}
