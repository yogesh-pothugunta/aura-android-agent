package com.aura.agent.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.aura.agent.model.OrbVisualState
import com.aura.agent.ui.theme.AuraColors
import kotlin.math.cos
import kotlin.math.sin

/**
 * Animated Obsidian Emerald volumetric liquid-light background.
 * Uses smooth drifting jade & champagne gold radial pools behind smoked crystal glass cards.
 */
@Composable
fun ObsidianEmeraldBackdrop(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val infinite = rememberInfiniteTransition(label = "liquid_bg")
    val phase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (Math.PI * 2).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(16000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "phase"
    )

    Box(modifier = modifier.fillMaxSize().background(AuraColors.ObsidianBase)) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height

            val pools = listOf(
                Triple(
                    Offset(w * (0.24f + 0.16f * sin(phase)), h * (0.18f + 0.08f * cos(phase * 0.8f))),
                    w * 0.72f,
                    Color(0x88059669)
                ),
                Triple(
                    Offset(w * (0.82f + 0.12f * cos(phase * 0.9f)), h * (0.34f + 0.10f * sin(phase))),
                    w * 0.62f,
                    Color(0x55B48A3E)
                ),
                Triple(
                    Offset(w * (0.38f + 0.15f * sin(phase + 1.8f)), h * (0.78f + 0.08f * cos(phase))),
                    w * 0.78f,
                    Color(0x70065F46)
                ),
                Triple(
                    Offset(w * (0.80f - 0.10f * cos(phase + 2.5f)), h * (0.86f - 0.06f * sin(phase))),
                    w * 0.56f,
                    Color(0x55047857)
                )
            )

            pools.forEach { (center, radius, color) ->
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(color, color.copy(alpha = 0.16f), Color.Transparent),
                        center = center,
                        radius = radius
                    ),
                    radius = radius,
                    center = center
                )
            }
        }
        content()
    }
}

/**
 * Smoked crystal glass card with warm champagne-gold rim lighting.
 */
@Composable
fun EmeraldGlassCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 24.dp,
    borderColor: Color = AuraColors.GoldRim,
    backgroundColor: Color = AuraColors.GlassSurface,
    contentPadding: Dp = 16.dp,
    content: @Composable BoxScope.() -> Unit
) {
    val shape = RoundedCornerShape(cornerRadius)
    Box(
        modifier = modifier
            .clip(shape)
            .background(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        backgroundColor.copy(alpha = 0.78f),
                        backgroundColor.copy(alpha = 0.52f)
                    )
                )
            )
            .border(
                width = 1.dp,
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color.White.copy(alpha = 0.20f),
                        borderColor,
                        Color.Transparent
                    )
                ),
                shape = shape
            )
            .padding(contentPadding),
        content = content
    )
}

/**
 * Living Molten Jade & Champagne Gold sphere representing Aura's state.
 */
@Composable
fun MoltenJadeOrb(
    state: OrbVisualState,
    size: Dp = 128.dp,
    modifier: Modifier = Modifier
) {
    val infinite = rememberInfiniteTransition(label = "orb")
    val pulse by infinite.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.05f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = when (state) {
                    OrbVisualState.ACTING -> 950
                    OrbVisualState.LISTENING -> 1150
                    OrbVisualState.THINKING -> 1400
                    else -> 2600
                },
                easing = FastOutSlowInEasing
            ),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse"
    )
    val ripple by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(2200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "ripple"
    )

    val isPaused = state == OrbVisualState.PAUSED
    val ringColor = if (isPaused) AuraColors.AmberHold else AuraColors.JadePrimary

    Box(modifier = modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val c = Offset(this.size.width / 2f, this.size.height / 2f)
            val baseR = this.size.minDimension * 0.36f * pulse

            // Expanding halo ripples when active
            if (state != OrbVisualState.IDLE) {
                for (i in 0..1) {
                    val t = (ripple + i * 0.5f) % 1f
                    drawCircle(
                        color = ringColor.copy(alpha = (1f - t) * 0.42f),
                        radius = baseR + t * this.size.minDimension * 0.16f,
                        center = c,
                        style = Stroke(width = 2.dp.toPx())
                    )
                }
            }

            // Soft outer aura glow
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        ringColor.copy(alpha = 0.55f),
                        AuraColors.ChampagneGold.copy(alpha = 0.12f),
                        Color.Transparent
                    ),
                    center = c,
                    radius = baseR * 1.48f
                ),
                radius = baseR * 1.48f,
                center = c
            )

            // Molten Jade & Champagne Gold Core Sphere
            drawCircle(
                brush = Brush.radialGradient(
                    colors = if (isPaused) {
                        listOf(Color(0xFFFEF3C7), AuraColors.AmberHold, Color(0xFF78350F))
                    } else {
                        listOf(
                            Color(0xFFFEF3C7),
                            AuraColors.JadeSoft,
                            AuraColors.JadePrimary,
                            AuraColors.JadeDeep,
                            Color(0xFF022C22)
                        )
                    },
                    center = Offset(c.x - baseR * 0.28f, c.y - baseR * 0.30f),
                    radius = baseR * 1.25f
                ),
                radius = baseR,
                center = c
            )

            // Champagne gold rim highlight
            drawCircle(
                color = AuraColors.ChampagneGold.copy(alpha = 0.35f),
                radius = baseR,
                center = c,
                style = Stroke(width = 1.2.dp.toPx())
            )

            // Glass specular sun highlight
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color.White.copy(alpha = 0.72f), Color.Transparent),
                    center = Offset(c.x - baseR * 0.32f, c.y - baseR * 0.34f),
                    radius = baseR * 0.44f
                ),
                radius = baseR * 0.42f,
                center = Offset(c.x - baseR * 0.32f, c.y - baseR * 0.34f)
            )
        }
    }
}
