package com.example.bluemez.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Lightweight, battery-efficient circular LED ring element.
 *
 * When [isActive] is true, a subtle light pulse rotates smoothly around a thin
 * gradient ring with a gentle ambient glow. When inactive, it renders a clean
 * static dim ring with zero animation frames scheduled.
 */
@Composable
fun CircularLedRing(
    modifier: Modifier = Modifier,
    size: Dp = 52.dp,
    ringWidth: Dp = 2.dp,
    accentColor: Color = MaterialTheme.colorScheme.secondary,
    secondaryAccent: Color = MaterialTheme.colorScheme.primary,
    isActive: Boolean = true,
    showSoftGlow: Boolean = true,
    coreColor: Color = MaterialTheme.colorScheme.surfaceContainer,
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val rotationDeg: Float
    val pulseAlpha: Float

    if (isActive) {
        val transition = rememberInfiniteTransition(label = "led_ring")
        val animRotation by transition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 4200, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "led_rotation"
        )
        val animPulse by transition.animateFloat(
            initialValue = 0.55f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 2200, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "led_pulse"
        )
        rotationDeg = animRotation
        pulseAlpha = animPulse
    } else {
        rotationDeg = 0f
        pulseAlpha = 0.3f
    }

    val clickableModifier = if (onClick != null) {
        Modifier
            .clip(CircleShape)
            .clickable(onClick = onClick)
    } else {
        Modifier.clip(CircleShape)
    }

    Box(
        modifier = modifier
            .size(size)
            .then(clickableModifier),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokePx = ringWidth.toPx()
            val inset = strokePx + if (showSoftGlow) strokePx * 2.2f else strokePx * 0.6f
            val diameter = (this.size.minDimension - inset * 2f).coerceAtLeast(4f)
            val topLeft = Offset((this.size.width - diameter) / 2f, (this.size.height - diameter) / 2f)
            val arcSize = Size(diameter, diameter)

            // Subtle outer ambient glow when active
            if (showSoftGlow && isActive) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            accentColor.copy(alpha = 0.16f * pulseAlpha),
                            Color.Transparent
                        ),
                        center = center,
                        radius = this.size.minDimension / 2f
                    ),
                    radius = this.size.minDimension / 2f,
                    center = center
                )
            }

            // Inner glossy core circle
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        coreColor.copy(alpha = 0.96f),
                        coreColor
                    ),
                    center = Offset(center.x, center.y - diameter * 0.18f),
                    radius = diameter * 0.68f
                ),
                radius = (diameter / 2f - strokePx * 0.9f).coerceAtLeast(2f),
                center = center
            )

            // Base thin ring track
            drawArc(
                color = accentColor.copy(alpha = if (isActive) 0.22f else 0.18f),
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokePx)
            )

            if (isActive) {
                // Traveling LED light pulse around the ring
                rotate(degrees = rotationDeg, pivot = center) {
                    val sweepBrush = Brush.sweepGradient(
                        0.0f to Color.Transparent,
                        0.52f to Color.Transparent,
                        0.78f to secondaryAccent.copy(alpha = 0.55f * pulseAlpha),
                        0.94f to accentColor.copy(alpha = 0.95f * pulseAlpha),
                        1.0f to Color.Transparent,
                        center = center
                    )
                    drawArc(
                        brush = sweepBrush,
                        startAngle = 0f,
                        sweepAngle = 360f,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = strokePx * 1.25f, cap = StrokeCap.Round)
                    )
                }
            }
        }
        content()
    }
}

/**
 * Compact LED status indicator pill with a glowing dot.
 */
@Composable
fun LedStatusPill(
    label: String,
    color: Color,
    modifier: Modifier = Modifier,
    isPulsing: Boolean = false
) {
    val dotAlpha = if (isPulsing) {
        val transition = rememberInfiniteTransition(label = "status_dot")
        val a by transition.animateFloat(
            initialValue = 0.45f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1600, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "dot_alpha"
        )
        a
    } else 1f

    Surface(
        shape = CircleShape,
        color = color.copy(alpha = 0.14f),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(color.copy(alpha = dotAlpha))
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = color,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Modifier helper that cleanly pads top-level screens away from status bars and display cutouts.
 */
@Composable
fun Modifier.topSafeAreaPadding(): Modifier = this.windowInsetsPadding(
    WindowInsets.statusBars
        .union(WindowInsets.displayCutout)
        .only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
)

/**
 * Consistent minimal header for top-level tabs that strictly respects safe areas.
 */
@Composable
fun MinimalScreenHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 6.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        androidx.compose.foundation.layout.Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.secondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (trailing != null) {
            trailing()
        }
    }
}
