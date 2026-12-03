package com.devil.phoenixproject.presentation.components.charts

import androidx.compose.ui.graphics.Color
import com.devil.phoenixproject.ui.theme.SupersetTheme
import com.devil.phoenixproject.presentation.util.isCompactAccessibilityLayout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.layout.height
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PieChart
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.devil.phoenixproject.presentation.util.LocalPlatformAccessibilitySettings
import com.devil.phoenixproject.presentation.util.ResponsiveDimensions
import kotlin.math.roundToInt
import org.jetbrains.compose.resources.stringResource
import projectphoenix.shared.generated.resources.*
import projectphoenix.shared.generated.resources.Res

/** Hues the four superset colours lack, for the fifth to eighth slice. */
private val extraSliceColors = listOf(
    Color(0xFF06B6D4), // cyan
    Color(0xFF94A3B8), // slate
    Color(0xFFB91C1C), // red
    Color(0xFF84CC16), // lime
)

/**
 * Material 3 Expressive Circle Chart (Donut Chart)
 * Custom Compose Canvas implementation for beautiful donut/pie visualizations
 * Perfect for muscle group distribution and progress tracking
 */
@Composable
fun MuscleGroupCircleChart(
    data: List<Pair<String, Float>>, // Label to value pairs
    modifier: Modifier = Modifier,
) {
    // Data validation - Material 3 Expressive: Handle empty/invalid data gracefully
    val validData = remember(data) { data.filter { it.second > 0f && it.second.isFinite() } }
    if (validData.isEmpty()) {
        EmptyChartState(
            modifier = modifier,
        )
        return
    }

    // At least eight distinct slices: the superset colours first, so neighbours stay apart.
    val colors = SupersetTheme.colors + extraSliceColors

    // Calculate total and normalized values
    val total = validData.sumOf { it.second.toDouble() }.toFloat().coerceAtLeast(1e-6f)
    val normalizedData = remember(validData, total) {
        validData.map { (label, value) -> label to (value / total) }
    }

    // Animation state gated on reduceMotion
    val reduceMotion = LocalPlatformAccessibilitySettings.current.reduceMotion
    val animationProgress = remember { Animatable(if (reduceMotion) 1f else 0f) }

    LaunchedEffect(normalizedData, reduceMotion) {
        if (reduceMotion) {
            animationProgress.snapTo(1f)
        } else {
            animationProgress.snapTo(0f)
            animationProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 1500),
            )
        }
    }

    // Legend beside the ring; stacked under it when large text needs the full width.
    val stacked = isCompactAccessibilityLayout()
    val chartSize = ResponsiveDimensions.chartHeight(baseHeight = if (stacked) 200.dp else 128.dp)
    val gapDegrees = if (normalizedData.size > 1) 3f else 0f

    val ring: @Composable () -> Unit = {
        Canvas(modifier = Modifier.size(chartSize)) {
            val strokeWidth = 22.dp.toPx()
            val radius = (size.minDimension / 2f - strokeWidth / 2f).coerceAtLeast(1f)
            val center = Offset(size.width / 2f, size.height / 2f)
            val progress = animationProgress.value

            var startAngle = -90f // Start from top

            // Draw all donut segments
            normalizedData.forEachIndexed { index, (_, percentage) ->
                val fullSweep = percentage * 360f
                val animatedSweep = fullSweep * progress
                val sweepAngle = if (gapDegrees > 0f) {
                    (animatedSweep - gapDegrees).coerceAtLeast(0f)
                } else {
                    animatedSweep
                }
                val color = colors[index % colors.size]

                if (sweepAngle > 0f) {
                    drawArc(
                        color = color,
                        startAngle = startAngle,
                        sweepAngle = sweepAngle,
                        useCenter = false,
                        topLeft = Offset(
                            center.x - radius,
                            center.y - radius,
                        ),
                        size = Size(radius * 2f, radius * 2f),
                        style = Stroke(
                            width = strokeWidth,
                            cap = if (normalizedData.size == 1) StrokeCap.Round else StrokeCap.Butt,
                        ),
                    )
                }

                startAngle += fullSweep
            }
        }
    }

    val legend: @Composable (Modifier) -> Unit = { legendModifier ->
        Column(
            modifier = legendModifier,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            normalizedData.forEachIndexed { index, (label, fraction) ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(colors[index % colors.size]),
                    )
                    Text(
                        text = label,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "${(fraction * 100f).roundToInt()}%",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }

    if (stacked) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            ring()
            legend(Modifier.fillMaxWidth())
        }
    } else {
        Row(
            modifier = modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            ring()
            legend(Modifier.weight(1f))
        }
    }
}

/**
 * Empty state for charts when no data is available
 */
@Composable
private fun EmptyChartState(modifier: Modifier = Modifier) {
    // Use ResponsiveDimensions for consistent tablet-responsive sizing
    val chartSize = ResponsiveDimensions.chartHeight(baseHeight = 280.dp)
    val message = stringResource(Res.string.chart_no_data)
    ChartEmptyState(
        icon = Icons.Default.PieChart,
        iconDescription = message,
        message = message,
        modifier = modifier
            .fillMaxWidth()
            .height(chartSize + 32.dp),
    )
}
