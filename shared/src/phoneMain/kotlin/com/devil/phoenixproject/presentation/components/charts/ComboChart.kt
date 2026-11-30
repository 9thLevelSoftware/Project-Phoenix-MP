package com.devil.phoenixproject.presentation.components.charts

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseInOutCubic
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.devil.phoenixproject.presentation.util.ResponsiveDimensions
import com.devil.phoenixproject.presentation.util.WeightDisplayFormatter
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow
import org.jetbrains.compose.resources.stringResource
import projectphoenix.shared.generated.resources.*
import projectphoenix.shared.generated.resources.Res

/** One x position of a [ComboChart]: a column value and a line value under one x-axis label. */
data class ComboChartPoint(val label: String, val column: Float, val line: Float)

/**
 * Columns on a left axis that starts at zero, a line on its own right axis, both labelled,
 * sharing five grid lines.
 */
@Composable
fun ComboChart(
    points: List<ComboChartPoint>,
    columnLabel: String,
    lineLabel: String,
    modifier: Modifier = Modifier,
    columnColor: Color = MaterialTheme.colorScheme.primary,
    lineColor: Color = MaterialTheme.colorScheme.tertiary,
    animationDuration: Int = 1500,
) {
    if (points.isEmpty()) {
        ComboEmptyChartState(
            message = stringResource(Res.string.chart_no_data),
            modifier = modifier,
        )
        return
    }

    val animationProgress = remember { Animatable(0f) }

    LaunchedEffect(points) {
        animationProgress.snapTo(0f)
        animationProgress.animateTo(
            targetValue = 1f,
            animationSpec = tween(
                durationMillis = animationDuration,
                easing = EaseInOutCubic,
            ),
        )
    }

    val columnTicks = remember(points) { niceAxisTicks(0f, points.maxOf { it.column }) }
    val lineTicks = remember(points) {
        val lineMin = points.minOf { it.line }
        val lineMax = points.maxOf { it.line }
        niceAxisTicks(if (lineMax > lineMin) lineMin else 0f, lineMax)
    }

    val gridColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f)
    val innerDotColor = MaterialTheme.colorScheme.surface
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val tickStyle = MaterialTheme.typography.labelSmall
    val textMeasurer = rememberTextMeasurer()
    val columnTickLayouts = remember(textMeasurer, columnTicks, tickStyle, columnColor) {
        columnTicks.map { textMeasurer.measure(formatAxisTick(it), tickStyle.copy(color = columnColor)) }
    }
    val lineTickLayouts = remember(textMeasurer, lineTicks, tickStyle, lineColor) {
        lineTicks.map { textMeasurer.measure(formatAxisTick(it), tickStyle.copy(color = lineColor)) }
    }
    val dateLayouts = remember(textMeasurer, points, tickStyle, labelColor) {
        points.map { textMeasurer.measure(it.label, tickStyle.copy(color = labelColor), maxLines = 1) }
    }

    Column(modifier = modifier.padding(16.dp)) {
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Canvas(modifier = Modifier.size(12.dp)) {
                    drawRoundRect(
                        color = columnColor,
                        cornerRadius = CornerRadius(2.dp.toPx()),
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = columnLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = labelColor,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Canvas(modifier = Modifier.size(12.dp)) {
                    drawLine(
                        color = lineColor,
                        start = Offset(0f, size.height / 2),
                        end = Offset(size.width, size.height / 2),
                        strokeWidth = 3.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = lineLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = labelColor,
                )
            }
        }

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(ResponsiveDimensions.chartHeight(baseHeight = 200.dp)),
        ) {
            val progress = animationProgress.value
            val gap = 4.dp.toPx()
            val plotLeft = columnTickLayouts.maxOf { it.size.width } + gap
            val plotRight = size.width - lineTickLayouts.maxOf { it.size.width } - gap
            val plotTop = columnTickLayouts.first().size.height / 2f
            val plotBottom = size.height - dateLayouts.maxOf { it.size.height } - gap
            val plotHeight = plotBottom - plotTop
            if (plotRight <= plotLeft || plotHeight <= 0f) return@Canvas
            val slotWidth = (plotRight - plotLeft) / points.size
            fun yOf(value: Float, ticks: List<Float>) =
                plotBottom - (value - ticks.first()) / (ticks.last() - ticks.first()) * plotHeight

            columnTicks.indices.forEach { i ->
                val y = yOf(columnTicks[i], columnTicks)
                drawLine(gridColor, Offset(plotLeft, y), Offset(plotRight, y), strokeWidth = 1.dp.toPx())
                val left = columnTickLayouts[i]
                drawText(left, topLeft = Offset(plotLeft - gap - left.size.width, y - left.size.height / 2f))
                val right = lineTickLayouts[i]
                drawText(right, topLeft = Offset(plotRight + gap, y - right.size.height / 2f))
            }

            points.forEachIndexed { index, point ->
                val barHeight = (plotBottom - yOf(point.column, columnTicks)) * progress
                drawRoundRect(
                    color = columnColor.copy(alpha = 0.8f),
                    topLeft = Offset(plotLeft + slotWidth * (index + 0.2f), plotBottom - barHeight),
                    size = Size(slotWidth * 0.6f, barHeight),
                    cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
                )
            }

            val linePoints = points.mapIndexed { index, point ->
                Offset(
                    plotLeft + slotWidth * (index + 0.5f),
                    plotBottom - (plotBottom - yOf(point.line, lineTicks)) * progress,
                )
            }
            if (linePoints.size >= 2) {
                val linePath = Path().apply {
                    moveTo(linePoints.first().x, linePoints.first().y)
                    linePoints.drop(1).forEach { lineTo(it.x, it.y) }
                }
                drawPath(
                    path = linePath,
                    color = lineColor,
                    style = Stroke(
                        width = 3.dp.toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round,
                    ),
                )
            }
            linePoints.forEach { center ->
                drawCircle(color = lineColor, radius = 5.dp.toPx(), center = center)
                drawCircle(color = innerDotColor, radius = 3.dp.toPx(), center = center)
            }

            val labelStride = ceil((dateLayouts.maxOf { it.size.width } + 2 * gap) / slotWidth).toInt().coerceAtLeast(1)
            var nextLabelRight = Float.POSITIVE_INFINITY
            for (index in points.lastIndex downTo 0 step labelStride) {
                val layout = dateLayouts[index]
                val centerX = plotLeft + slotWidth * (index + 0.5f)
                val left = (centerX - layout.size.width / 2f)
                    .coerceIn(plotLeft, (plotRight - layout.size.width).coerceAtLeast(plotLeft))
                if (left + layout.size.width + gap <= nextLabelRight) {
                    drawText(layout, topLeft = Offset(left, plotBottom + gap))
                    nextLabelRight = left
                }
            }
        }
    }
}

/**
 * Five evenly spaced ticks on 1/2/2.5/5 x 10^n steps that cover [min]..[max]. The first tick
 * is [min] rounded down to a step, so a zero-based axis starts at 0. Steps are at least 1 so
 * one-decimal tick labels never repeat.
 */
internal fun niceAxisTicks(min: Float, max: Float, intervals: Int = 4): List<Float> {
    if (!min.isFinite() || !max.isFinite()) return List(intervals + 1) { it.toFloat() }
    var step = niceStep((max - min) / intervals).coerceAtLeast(1f)
    var start = floor(min / step) * step
    while (start + step * intervals < max) {
        step = niceStep(step * 1.5f)
        start = floor(min / step) * step
    }
    return List(intervals + 1) { start + step * it }
}

private fun niceStep(raw: Float): Float {
    if (!raw.isFinite() || raw <= 0f) return 1f
    val magnitude = 10f.pow(floor(log10(raw)))
    val nice = when (raw / magnitude) {
        in 0f..1f -> 1f
        in 1f..2f -> 2f
        in 2f..2.5f -> 2.5f
        in 2.5f..5f -> 5f
        else -> 10f
    }
    return nice * magnitude
}

/** Axis tick text: `40`, `2.5`, and thousands as `12.5k`. */
internal fun formatAxisTick(value: Float): String = if (value >= 1000f) {
    "${WeightDisplayFormatter.formatDisplayNumber(value / 1000f)}k"
} else {
    WeightDisplayFormatter.formatDisplayNumber(value)
}

@Composable
private fun ComboEmptyChartState(message: String, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(280.dp)
            .padding(16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Default.BarChart,
                contentDescription = stringResource(Res.string.chart_no_data),
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                modifier = Modifier.size(48.dp),
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}
