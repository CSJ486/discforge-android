package com.example.ui.theme

import android.os.Build
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CardColors
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

enum class GlassIntensity {
    SUBTLE, BALANCED, FROSTED
}

@Immutable
data class LiquidGlassConfig(
    val enabled: Boolean = true,
    val dynamicColorEnabled: Boolean = true,
    val isDarkTheme: Boolean = true,
    val intensity: GlassIntensity = GlassIntensity.BALANCED
)

val LocalLiquidGlassConfig = staticCompositionLocalOf {
    LiquidGlassConfig(enabled = false, dynamicColorEnabled = false, isDarkTheme = true)
}

/**
 * Hardware-friendly Liquid Glass ambient backdrop.
 *
 * Uses cached radial gradients derived dynamically from MaterialTheme.colorScheme and applies
 * a guarded RenderEffect blur (API 31+) strictly on the static background orb layer so scrolling
 * LazyColumns remain locked at full refresh rate with zero per-frame blur overhead or crashes.
 */
@Composable
fun LiquidGlassBackdrop(
    modifier: Modifier = Modifier,
    config: LiquidGlassConfig = LocalLiquidGlassConfig.current,
    content: @Composable BoxScope.() -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val animConfig = LocalUiAnimationConfig.current
    val driftMultiplier = if (config.enabled) animConfig.backdropDriftMultiplier else 0f

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colorScheme.background)
    ) {
        if (config.enabled) {
            val isDark = config.isDarkTheme
            val glowScale = when (config.intensity) {
                GlassIntensity.SUBTLE -> 0.72f
                GlassIntensity.BALANCED -> 1.0f
                GlassIntensity.FROSTED -> 1.24f
            }
            val blurRadius = when (config.intensity) {
                GlassIntensity.SUBTLE -> 22.dp
                GlassIntensity.BALANCED -> 32.dp
                GlassIntensity.FROSTED -> 44.dp
            }
            val primaryGlow = colorScheme.primary.copy(alpha = ((if (isDark) 0.24f else 0.19f) * glowScale).coerceAtMost(0.40f))
            val secondaryGlow = colorScheme.secondary.copy(alpha = ((if (isDark) 0.20f else 0.16f) * glowScale).coerceAtMost(0.36f))
            val tertiaryGlow = colorScheme.tertiary.copy(alpha = ((if (isDark) 0.16f else 0.14f) * glowScale).coerceAtMost(0.32f))
            val blurModifier = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                Modifier.blur(blurRadius, BlurredEdgeTreatment.Rectangle)
            } else {
                Modifier
            }
            val motionModifier = if (driftMultiplier > 0f) {
                val infiniteTransition = rememberInfiniteTransition(label = "liquid_glass_orb_drift")
                val driftX by infiniteTransition.animateFloat(
                    initialValue = -1f,
                    targetValue = 1f,
                    animationSpec = infiniteRepeatable(
                        animation = tween(durationMillis = 12000, easing = FastOutSlowInEasing),
                        repeatMode = RepeatMode.Reverse
                    ),
                    label = "orb_drift_x"
                )
                val driftY by infiniteTransition.animateFloat(
                    initialValue = 1f,
                    targetValue = -1f,
                    animationSpec = infiniteRepeatable(
                        animation = tween(durationMillis = 15500, easing = FastOutSlowInEasing),
                        repeatMode = RepeatMode.Reverse
                    ),
                    label = "orb_drift_y"
                )
                Modifier.graphicsLayer {
                    val ampPx = 22.dp.toPx() * driftMultiplier
                    translationX = driftX * ampPx
                    translationY = driftY * ampPx
                    scaleX = 1.08f
                    scaleY = 1.08f
                }
            } else {
                Modifier
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .then(motionModifier)
                    .then(blurModifier)
                    .drawWithCache {
                        val w = size.width.coerceAtLeast(1f)
                        val h = size.height.coerceAtLeast(1f)
                        val orb1 = Brush.radialGradient(
                            colors = listOf(primaryGlow, Color.Transparent),
                            center = Offset(w * 0.16f, h * 0.14f),
                            radius = maxOf(w, h) * 0.56f
                        )
                        val orb2 = Brush.radialGradient(
                            colors = listOf(secondaryGlow, Color.Transparent),
                            center = Offset(w * 0.86f, h * 0.38f),
                            radius = maxOf(w, h) * 0.52f
                        )
                        val orb3 = Brush.radialGradient(
                            colors = listOf(tertiaryGlow, Color.Transparent),
                            center = Offset(w * 0.34f, h * 0.86f),
                            radius = maxOf(w, h) * 0.54f
                        )
                        onDrawBehind {
                            drawRect(orb1)
                            drawRect(orb2)
                            drawRect(orb3)
                        }
                    }
            )
        }
        CompositionLocalProvider(LocalContentColor provides colorScheme.onBackground) {
            content()
        }
    }
}

/**
 * Translucent tinted Material 3 CardColors that adapt to Liquid Glass mode while ALWAYS
 * preserving high-contrast contentColor (avoiding contentColorFor mismatch black-text fallback).
 */
@Composable
fun glassCardColors(
    defaultContainerColor: Color = MaterialTheme.colorScheme.surfaceContainer,
    elevated: Boolean = false,
    contentColor: Color? = null
): CardColors {
    val glass = LocalLiquidGlassConfig.current
    val resolvedContent = contentColor
        ?: MaterialTheme.colorScheme.contentColorFor(defaultContainerColor)
            .takeOrElse { MaterialTheme.colorScheme.onSurface }
    if (!glass.enabled) {
        return CardDefaults.cardColors(
            containerColor = defaultContainerColor,
            contentColor = resolvedContent,
            disabledContainerColor = defaultContainerColor.copy(alpha = 0.6f),
            disabledContentColor = resolvedContent.copy(alpha = 0.38f)
        )
    }
    val baseAlpha = when {
        glass.isDarkTheme && elevated -> 0.80f
        glass.isDarkTheme -> 0.66f
        elevated -> 0.86f
        else -> 0.74f
    }
    val intensityOffset = when (glass.intensity) {
        GlassIntensity.SUBTLE -> 0.10f
        GlassIntensity.BALANCED -> 0f
        GlassIntensity.FROSTED -> -0.08f
    }
    val alpha = (baseAlpha + intensityOffset).coerceIn(0.54f, 0.94f)
    return CardDefaults.cardColors(
        containerColor = defaultContainerColor.copy(alpha = alpha),
        contentColor = resolvedContent,
        disabledContainerColor = defaultContainerColor.copy(alpha = alpha * 0.65f),
        disabledContentColor = resolvedContent.copy(alpha = 0.38f)
    )
}

/**
 * Adds Liquid Glass translucent tint wash, subtle top specular sheen, and diagonal rim lighting
 * around any shape using drawWithCache (zero per-frame allocations, smooth 60/120fps scrolling).
 */
fun Modifier.liquidGlassRim(
    shape: Shape? = null,
    borderWidth: Dp = 1.dp,
    accentColor: Color? = null,
    drawInnerSheen: Boolean = true
): Modifier = composed {
    val glass = LocalLiquidGlassConfig.current
    if (!glass.enabled) return@composed this

    val colorScheme = MaterialTheme.colorScheme
    val resolvedShape = shape ?: MaterialTheme.shapes.medium
    val isDark = glass.isDarkTheme
    val effectiveAccent = accentColor ?: colorScheme.primary
    val topHighlight = Color.White.copy(alpha = if (isDark) 0.34f else 0.88f)
    val midAccentRim = effectiveAccent.copy(alpha = if (isDark) 0.30f else 0.24f)
    val bottomEdgeRim = colorScheme.outline.copy(alpha = if (isDark) 0.20f else 0.22f)
    val tintTop = effectiveAccent.copy(alpha = if (isDark) 0.08f else 0.05f)
    val sheenTop = Color.White.copy(alpha = if (isDark) 0.09f else 0.34f)

    this
        .clip(resolvedShape)
        .drawWithCache {
            val strokePx = borderWidth.toPx().coerceAtLeast(1f)
            val outline = resolvedShape.createOutline(size, layoutDirection, this)
            val rimBrush = Brush.linearGradient(
                colors = listOf(topHighlight, midAccentRim, bottomEdgeRim),
                start = Offset.Zero,
                end = Offset(size.width, size.height)
            )
            val sheenBrush = Brush.verticalGradient(
                colors = listOf(sheenTop, tintTop, Color.Transparent),
                startY = 0f,
                endY = (size.height * 0.55f).coerceAtLeast(1f)
            )
            val outlinePath = when (outline) {
                is Outline.Generic -> outline.path
                is Outline.Rounded -> Path().apply { addRoundRect(outline.roundRect) }
                is Outline.Rectangle -> null
            }

            onDrawWithContent {
                if (drawInnerSheen) {
                    drawRect(brush = sheenBrush)
                }
                drawContent()
                val half = strokePx / 2f
                when (outline) {
                    is Outline.Rectangle -> drawRect(
                        brush = rimBrush,
                        topLeft = Offset(half, half),
                        size = Size((size.width - strokePx).coerceAtLeast(0f), (size.height - strokePx).coerceAtLeast(0f)),
                        style = Stroke(width = strokePx)
                    )
                    is Outline.Rounded -> {
                        val rr = outline.roundRect
                        val tlRadius = rr.topLeftCornerRadius.x
                        if (tlRadius == rr.topRightCornerRadius.x &&
                            tlRadius == rr.bottomLeftCornerRadius.x &&
                            tlRadius == rr.bottomRightCornerRadius.x
                        ) {
                            drawRoundRect(
                                brush = rimBrush,
                                topLeft = Offset(half, half),
                                size = Size((size.width - strokePx).coerceAtLeast(0f), (size.height - strokePx).coerceAtLeast(0f)),
                                cornerRadius = CornerRadius((tlRadius - half).coerceAtLeast(0f)),
                                style = Stroke(width = strokePx)
                            )
                        } else if (outlinePath != null) {
                            drawPath(path = outlinePath, brush = rimBrush, style = Stroke(width = strokePx))
                        }
                    }
                    is Outline.Generic -> {
                        if (outlinePath != null) {
                            drawPath(path = outlinePath, brush = rimBrush, style = Stroke(width = strokePx))
                        }
                    }
                }
            }
        }
}

/**
 * Crisp horizontal specular hairline rim for TopAppBar (bottom edge) or NavigationBar (top edge).
 */
fun Modifier.liquidGlassBarRim(isTopBar: Boolean): Modifier = composed {
    val glass = LocalLiquidGlassConfig.current
    if (!glass.enabled) return@composed this

    val colorScheme = MaterialTheme.colorScheme
    val isDark = glass.isDarkTheme
    val lineStart = Color.White.copy(alpha = if (isDark) 0.28f else 0.78f)
    val lineMid = colorScheme.primary.copy(alpha = if (isDark) 0.34f else 0.28f)
    val lineEnd = colorScheme.outline.copy(alpha = if (isDark) 0.16f else 0.18f)

    this.drawWithCache {
        val strokePx = 1.dp.toPx().coerceAtLeast(1f)
        val brush = Brush.horizontalGradient(listOf(lineStart, lineMid, lineEnd))
        onDrawWithContent {
            drawContent()
            val y = if (isTopBar) (size.height - strokePx / 2f) else (strokePx / 2f)
            drawLine(
                brush = brush,
                start = Offset(0f, y),
                end = Offset(size.width, y),
                strokeWidth = strokePx
            )
        }
    }
}

/**
 * Vertical trailing specular rim for NavigationRail on tablets/foldables.
 */
fun Modifier.liquidGlassRailRim(): Modifier = composed {
    val glass = LocalLiquidGlassConfig.current
    if (!glass.enabled) return@composed this

    val colorScheme = MaterialTheme.colorScheme
    val isDark = glass.isDarkTheme
    val lineTop = Color.White.copy(alpha = if (isDark) 0.28f else 0.76f)
    val lineMid = colorScheme.primary.copy(alpha = if (isDark) 0.30f else 0.24f)
    val lineBottom = colorScheme.outline.copy(alpha = if (isDark) 0.16f else 0.18f)

    this.drawWithCache {
        val strokePx = 1.dp.toPx().coerceAtLeast(1f)
        val brush = Brush.verticalGradient(listOf(lineTop, lineMid, lineBottom))
        onDrawWithContent {
            drawContent()
            val x = size.width - strokePx / 2f
            drawLine(
                brush = brush,
                start = Offset(x, 0f),
                end = Offset(x, size.height),
                strokeWidth = strokePx
            )
        }
    }
}
