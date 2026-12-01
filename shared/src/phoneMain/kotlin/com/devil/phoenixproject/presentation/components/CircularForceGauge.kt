package com.devil.phoenixproject.presentation.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.progressSemantics
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlin.math.min

/**
 * Circular Force Gauge
 * Visualizes current force load and concentric/eccentric phase.
 *
 * The centre text is sized from the ring, not the system font scale, so it always fits inside it.
 *
 * @param currentForce The current force value (e.g., in kg or lbs).
 * @param maxForce The maximum expected force for the scale (default: 100f).
 * @param velocity Cable velocity in mm/s (positive = concentric, negative = eccentric).
 * @param label Main text to display in center (e.g. "25").
 * @param subLabel Secondary text (e.g. "kg / cable").
 */
@Composable
fun CircularForceGauge(
    currentForce: Float,
    maxForce: Float = 100f,
    velocity: Double,
    label: String,
    subLabel: String? = null,
    modifier: Modifier = Modifier,
) {
    val phaseColor = when (movementPhase(velocity)) {
        MovementPhase.CONCENTRIC -> MaterialTheme.colorScheme.primary
        MovementPhase.ECCENTRIC -> MaterialTheme.colorScheme.tertiary
        MovementPhase.STATIC -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
    }

    val progress = (currentForce / maxForce).coerceIn(0f, 1f)
    val animatedProgress by animateFloatAsState(
        targetValue = progress,
        animationSpec = tween(durationMillis = 100),
    )

    BoxWithConstraints(
        contentAlignment = Alignment.Center,
        modifier = modifier.aspectRatio(1f).progressSemantics(progress),
    ) {
        Canvas(modifier = Modifier.fillMaxSize().padding(16.dp)) {
            val strokeWidth = size.width * 0.08f
            val diameter = min(size.width, size.height) - strokeWidth
            val radius = diameter / 2f

            // Background Track
            drawArc(
                color = Color.Gray.copy(alpha = 0.2f),
                startAngle = 135f,
                sweepAngle = 270f,
                useCenter = false,
                topLeft = Offset((size.width - diameter) / 2f, (size.height - diameter) / 2f),
                size = Size(diameter, diameter),
                style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
            )

            // Active Arc
            drawArc(
                color = phaseColor,
                startAngle = 135f,
                sweepAngle = 270f * animatedProgress,
                useCenter = false,
                topLeft = Offset((size.width - diameter) / 2f, (size.height - diameter) / 2f),
                size = Size(diameter, diameter),
                style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
            )
        }

        val ring = minOf(maxWidth, maxHeight)
        val labelStyle = with(LocalDensity.current) {
            MaterialTheme.typography.displayMedium.copy(fontSize = (ring * 0.24f).toSp(), lineHeight = (ring * 0.28f).toSp())
        }
        val subLabelStyle = with(LocalDensity.current) {
            MaterialTheme.typography.titleMedium.copy(fontSize = (ring * 0.08f).toSp(), lineHeight = (ring * 0.1f).toSp())
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = label,
                style = labelStyle,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                softWrap = false,
            )
            if (subLabel != null) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = subLabel,
                    style = subLabelStyle,
                    color = phaseColor,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}
