@file:OptIn(ExperimentalSharedTransitionApi::class)

package com.flabuis.tgmusic.ui

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier

/** Scopes for shared-element transitions between screens (set up in MainApp). */
internal val LocalSharedScope = staticCompositionLocalOf<SharedTransitionScope?> { null }
internal val LocalScreenScope = staticCompositionLocalOf<AnimatedVisibilityScope?> { null }

/** Springy flight of a chat avatar from the home screen into the playlist header and back. */
private val avatarFlight = BoundsTransform { _, _ -> spring(dampingRatio = 0.78f, stiffness = 320f) }

/**
 * Marks an element that "flies" to the element with the same [key] on the next screen.
 * Does nothing outside a screen transition.
 */
@Composable
internal fun Modifier.sharedFlight(key: String): Modifier {
    val shared = LocalSharedScope.current ?: return this
    val screen = LocalScreenScope.current ?: return this
    return with(shared) {
        this@sharedFlight.sharedElement(
            rememberSharedContentState(key),
            animatedVisibilityScope = screen,
            boundsTransform = avatarFlight,
        )
    }
}

internal fun chatAvatarKey(chatId: Long) = "chat-avatar-$chatId"
