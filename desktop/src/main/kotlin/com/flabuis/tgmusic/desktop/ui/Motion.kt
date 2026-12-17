package com.flabuis.tgmusic.desktop.ui

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer

/**
 * Springs of Material 3 Expressive, the same as MotionScheme.expressive() in the phone app
 * (on the desktop that one isn't public yet, so the values are copied here).
 * Spatial = position / size / scale, bounces a little. Effects = color / alpha, no bounce.
 */
object Springs {
    fun <T> fastSpatial(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.6f, stiffness = 800f)
    fun <T> spatial(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.8f, stiffness = 380f)
    fun <T> slowSpatial(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.8f, stiffness = 200f)
    fun <T> fastEffects(): FiniteAnimationSpec<T> = spring(dampingRatio = 1f, stiffness = 3800f)
    fun <T> effects(): FiniteAnimationSpec<T> = spring(dampingRatio = 1f, stiffness = 1600f)
    fun <T> slowEffects(): FiniteAnimationSpec<T> = spring(dampingRatio = 1f, stiffness = 800f)
    /** Extra bouncy, for presses and the active lyric line. */
    fun <T> bouncy(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.45f, stiffness = 600f)
}

/** Handed to MaterialTheme, so sliders, switches, menus and the rest move the same way. */
object ExpressiveMotion : MotionScheme {
    override fun <T> defaultSpatialSpec(): FiniteAnimationSpec<T> = Springs.spatial()
    override fun <T> fastSpatialSpec(): FiniteAnimationSpec<T> = Springs.fastSpatial()
    override fun <T> slowSpatialSpec(): FiniteAnimationSpec<T> = Springs.slowSpatial()
    override fun <T> defaultEffectsSpec(): FiniteAnimationSpec<T> = Springs.effects()
    override fun <T> fastEffectsSpec(): FiniteAnimationSpec<T> = Springs.fastEffects()
    override fun <T> slowEffectsSpec(): FiniteAnimationSpec<T> = Springs.slowEffects()
}

/** Squishes while pressed and springs back with a little bounce when released. */
fun Modifier.pressBounce(
    source: MutableInteractionSource,
    pressed: Float = 0.9f,
    hovered: Float = 1f,
): Modifier = composed {
    val isPressed by source.collectIsPressedAsState()
    val isHovered by source.collectIsHoveredAsState()
    val scale by animateFloatAsState(
        when {
            isPressed -> pressed
            isHovered -> hovered
            else -> 1f
        },
        if (isPressed) Springs.fastSpatial() else Springs.bouncy(),
        label = "pressBounce",
    )
    graphicsLayer { scaleX = scale; scaleY = scale }
}

/** clickable + [pressBounce] in one go, for list rows and other plain clickable things. */
@Composable
fun Modifier.bouncyClickable(
    source: MutableInteractionSource = remember { MutableInteractionSource() },
    pressed: Float = 0.96f,
    onClick: () -> Unit,
): Modifier = this.pressBounce(source, pressed).clickable(interactionSource = source, indication = LocalIndication.current, onClick = onClick)
