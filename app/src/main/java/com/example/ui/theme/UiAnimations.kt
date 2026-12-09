package com.example.ui.theme

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.navigation.NavBackStackEntry

enum class UiAnimationStyle {
    OFF,
    SUBTLE,
    FLUID,
    EXPRESSIVE
}

@Immutable
data class UiAnimationConfig(
    val style: UiAnimationStyle = UiAnimationStyle.FLUID
) {
    val enabled: Boolean
        get() = style != UiAnimationStyle.OFF

    val navDurationMillis: Int
        get() = when (style) {
            UiAnimationStyle.OFF -> 0
            UiAnimationStyle.SUBTLE -> 180
            UiAnimationStyle.FLUID -> 240
            UiAnimationStyle.EXPRESSIVE -> 310
        }

    val pressedScale: Float
        get() = when (style) {
            UiAnimationStyle.OFF -> 1f
            UiAnimationStyle.SUBTLE -> 0.985f
            UiAnimationStyle.FLUID -> 0.968f
            UiAnimationStyle.EXPRESSIVE -> 0.945f
        }

    val springDamping: Float
        get() = when (style) {
            UiAnimationStyle.OFF -> Spring.DampingRatioNoBouncy
            UiAnimationStyle.SUBTLE -> Spring.DampingRatioNoBouncy
            UiAnimationStyle.FLUID -> Spring.DampingRatioMediumBouncy
            UiAnimationStyle.EXPRESSIVE -> Spring.DampingRatioLowBouncy
        }

    val springStiffness: Float
        get() = when (style) {
            UiAnimationStyle.OFF -> Spring.StiffnessHigh
            UiAnimationStyle.SUBTLE -> Spring.StiffnessMedium
            UiAnimationStyle.FLUID -> Spring.StiffnessMediumLow
            UiAnimationStyle.EXPRESSIVE -> Spring.StiffnessLow
        }

    val backdropDriftMultiplier: Float
        get() = when (style) {
            UiAnimationStyle.OFF -> 0f
            UiAnimationStyle.SUBTLE -> 0.45f
            UiAnimationStyle.FLUID -> 1.0f
            UiAnimationStyle.EXPRESSIVE -> 1.45f
        }
}

val LocalUiAnimationConfig = staticCompositionLocalOf {
    UiAnimationConfig(style = UiAnimationStyle.FLUID)
}

/**
 * Combines standard Material ripple clickable behavior with hardware-composited GPU
 * graphicsLayer spring press scaling. Zero idle tick overhead and zero layout invalidations.
 */
fun Modifier.clickableWithSpring(
    enabled: Boolean = true,
    onClickLabel: String? = null,
    role: Role? = null,
    onClick: () -> Unit
): Modifier = composed {
    val animConfig = LocalUiAnimationConfig.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val targetScale = if (animConfig.enabled && isPressed && enabled) animConfig.pressedScale else 1f
    val scale by animateFloatAsState(
        targetValue = targetScale,
        animationSpec = if (animConfig.enabled) {
            spring(
                dampingRatio = animConfig.springDamping,
                stiffness = animConfig.springStiffness
            )
        } else {
            tween(durationMillis = 0)
        },
        label = "spring_press_scale"
    )

    this
        .graphicsLayer {
            if (scale != 1f) {
                scaleX = scale
                scaleY = scale
            }
        }
        .clickable(
            interactionSource = interactionSource,
            indication = LocalIndication.current,
            enabled = enabled,
            onClickLabel = onClickLabel,
            role = role,
            onClick = onClick
        )
}

fun discEnterTransition(
    config: UiAnimationConfig,
    primaryRoutes: Set<String>
): AnimatedContentTransitionScope<NavBackStackEntry>.() -> EnterTransition = {
    if (!config.enabled) {
        EnterTransition.None
    } else {
        val dur = config.navDurationMillis
        val isPrimaryTab = targetState.destination.route in primaryRoutes &&
            initialState.destination.route in primaryRoutes
        if (isPrimaryTab) {
            fadeIn(animationSpec = tween(dur, easing = FastOutSlowInEasing)) +
                scaleIn(
                    initialScale = if (config.style == UiAnimationStyle.EXPRESSIVE) 0.96f else 0.982f,
                    animationSpec = tween(dur, easing = FastOutSlowInEasing)
                )
        } else {
            fadeIn(animationSpec = tween(dur, easing = FastOutSlowInEasing)) +
                slideInHorizontally(
                    initialOffsetX = { fullWidth -> (fullWidth * 0.08f).toInt() },
                    animationSpec = tween(dur, easing = FastOutSlowInEasing)
                )
        }
    }
}

fun discExitTransition(
    config: UiAnimationConfig,
    primaryRoutes: Set<String>
): AnimatedContentTransitionScope<NavBackStackEntry>.() -> ExitTransition = {
    if (!config.enabled) {
        ExitTransition.None
    } else {
        val dur = (config.navDurationMillis * 0.85f).toInt().coerceAtLeast(1)
        val isPrimaryTab = targetState.destination.route in primaryRoutes &&
            initialState.destination.route in primaryRoutes
        if (isPrimaryTab) {
            fadeOut(animationSpec = tween(dur, easing = FastOutSlowInEasing)) +
                scaleOut(
                    targetScale = 0.985f,
                    animationSpec = tween(dur, easing = FastOutSlowInEasing)
                )
        } else {
            fadeOut(animationSpec = tween(dur, easing = FastOutSlowInEasing)) +
                slideOutHorizontally(
                    targetOffsetX = { fullWidth -> -(fullWidth * 0.05f).toInt() },
                    animationSpec = tween(dur, easing = FastOutSlowInEasing)
                )
        }
    }
}

fun discPopEnterTransition(
    config: UiAnimationConfig
): AnimatedContentTransitionScope<NavBackStackEntry>.() -> EnterTransition = {
    if (!config.enabled) {
        EnterTransition.None
    } else {
        val dur = config.navDurationMillis
        fadeIn(animationSpec = tween(dur, easing = FastOutSlowInEasing)) +
            slideInHorizontally(
                initialOffsetX = { fullWidth -> -(fullWidth * 0.06f).toInt() },
                animationSpec = tween(dur, easing = FastOutSlowInEasing)
            )
    }
}

fun discPopExitTransition(
    config: UiAnimationConfig
): AnimatedContentTransitionScope<NavBackStackEntry>.() -> ExitTransition = {
    if (!config.enabled) {
        ExitTransition.None
    } else {
        val dur = (config.navDurationMillis * 0.9f).toInt().coerceAtLeast(1)
        fadeOut(animationSpec = tween(dur, easing = FastOutSlowInEasing)) +
            slideOutHorizontally(
                targetOffsetX = { fullWidth -> (fullWidth * 0.08f).toInt() },
                animationSpec = tween(dur, easing = FastOutSlowInEasing)
            )
    }
}
