package com.devil.phoenixproject.presentation.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.devil.phoenixproject.data.ble.HrmBleManager
import com.devil.phoenixproject.data.ble.HrmCapabilityState
import com.devil.phoenixproject.domain.model.ConnectionState
import com.devil.phoenixproject.domain.model.AccSample
import com.devil.phoenixproject.domain.model.RrBeat
import com.devil.phoenixproject.domain.model.currentTimeMillis
import com.devil.phoenixproject.presentation.util.CapWorkoutFontScale
import com.devil.phoenixproject.util.HrmTelemetryUtils
import com.devil.phoenixproject.util.HrmTelemetryUtils.computeRollingRmssd
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import kotlin.math.sqrt

private const val MAX_ECG_DISPLAY_SAMPLES = 260 // ~2 seconds at 130 Hz
private val MIN_ECG_WIDTH = 64.dp

@Composable
fun HrmWorkoutStrip(
    modifier: Modifier = Modifier,
    hrmBleManager: HrmBleManager? = null,
) {
    if (hrmBleManager == null) return
    val connectionState by hrmBleManager.connectionState.collectAsState()
    val isConnected = connectionState is ConnectionState.Connected
    val isExternalHeartRateActive by hrmBleManager.isExternalHeartRateActive.collectAsState()

    AnimatedVisibility(
        visible = isConnected || isExternalHeartRateActive,
        enter = fadeIn() + expandVertically(),
        exit = fadeOut() + shrinkVertically(),
    ) {
        HrmWorkoutStripContent(
            modifier = modifier,
            hrmBleManager = hrmBleManager,
        )
    }
}

@Composable
private fun HrmWorkoutStripContent(
    modifier: Modifier = Modifier,
    hrmBleManager: HrmBleManager,
) {
    val scope = rememberCoroutineScope()
    val hrMeasurement by hrmBleManager.hrMeasurement.collectAsState()
    val isContactDetected by hrmBleManager.isContactDetected.collectAsState()
    val capabilities by hrmBleManager.capabilities.collectAsState()
    val hasContact = hrMeasurement?.contactDetected == true && isContactDetected

    // Sliding window of RR beats for RMSSD calculation
    val recentBeats = remember { mutableStateListOf<RrBeat>() }
    var rollingRmssd by remember { mutableStateOf<Double?>(null) }
    var latestRrMs by remember { mutableStateOf<Double?>(null) }

    // Rolling ECG samples (µV)
    val ecgSamples = remember { mutableStateListOf<Int>() }

    // Wipe display buffers cleanly when skin contact is lost
    LaunchedEffect(hasContact) {
        if (!hasContact) {
            ecgSamples.clear()
            recentBeats.clear()
            latestRrMs = null
            rollingRmssd = null
        }
    }

    // Latest accelerometer sample and filtered posture StateFlows
    val latestAcc by hrmBleManager.latestAcc.collectAsState()
    val latestAccSample = latestAcc?.samples?.lastOrNull()
    val torsoPitchDeg by hrmBleManager.torsoPitchDeg.collectAsState()
    val torsoRollDeg by hrmBleManager.torsoRollDeg.collectAsState()
    val dynamicAccMg by hrmBleManager.dynamicAccMg.collectAsState()

    DisposableEffect(Unit) {
        onDispose {
            hrmBleManager.releaseTelemetryPreviewAsync()
        }
    }

    // 2. Stream collectors
    LaunchedEffect(Unit) {
        hrmBleManager.rrBeats.collect { beat ->
            val now = currentTimeMillis()
            latestRrMs = beat.rrIntervalMs
            recentBeats.add(beat)
            // Retain beats within sliding 60s window
            while (recentBeats.isNotEmpty() && recentBeats.first().timestampMs < now - 60_000L) {
                recentBeats.removeAt(0)
            }
            rollingRmssd = computeRollingRmssd(recentBeats, windowMs = 60_000L, currentTimeMs = now)
        }
    }

    LaunchedEffect(Unit) {
        hrmBleManager.ecgStream.collect { ecg ->
            ecgSamples.addAll(ecg.samplesMicrovolts)
            while (ecgSamples.size > MAX_ECG_DISPLAY_SAMPLES) {
                ecgSamples.removeAt(0)
            }
        }
    }

    CapWorkoutFontScale {
        Surface(
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 2.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = MaterialTheme.shapes.medium,
            tonalElevation = 4.dp,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        ) {
            val hasPolarPmd = capabilities.polarPmd == HrmCapabilityState.CONFIRMED
            HrmStripRow(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                heart = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(end = 8.dp),
                    ) {
                        Icon(
                            Icons.Default.Favorite,
                            contentDescription = "Heart Rate",
                            tint = if (hasContact) Color(0xFFFF1744) else Color(0xFFFF9100),
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Column {
                            val hr = hrMeasurement?.hr ?: 0
                            Text(
                                text = if (hr > 0) "$hr" else "—",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.ExtraBold,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = "BPM",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                },
                // HRV only when RR intervals are actually observed (SD1: HRV is never promised).
                hrv = {
                    if (capabilities.rrIntervals == HrmCapabilityState.CONFIRMED) {
                        Column(
                            modifier = Modifier.padding(horizontal = 6.dp),
                            horizontalAlignment = Alignment.Start,
                        ) {
                            TelemetryLine("RR: ", HrmTelemetryUtils.formatMs(latestRrMs), MaterialTheme.colorScheme.onSurface)
                            TelemetryLine("RMSSD: ", HrmTelemetryUtils.formatMs(rollingRmssd), Color(0xFF00E676))
                        }
                    } else {
                        Text(
                            text = "HRV unavailable",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 6.dp),
                        )
                    }
                },
                // ECG and posture with 1-tap tare exist only for sensors with CONFIRMED Polar PMD (SD2/SD3).
                ecg = if (hasPolarPmd) {
                    {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(38.dp)
                                .padding(horizontal = 6.dp)
                                .clip(MaterialTheme.shapes.small)
                                .background(Color(0xFF0D1B2A))
                                .border(0.5.dp, Color(0xFF1E3A5F), MaterialTheme.shapes.small),
                            contentAlignment = Alignment.Center,
                        ) {
                            EcgWaveformCanvas(
                                samples = ecgSamples,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .fillMaxHeight()
                                    .padding(horizontal = 2.dp, vertical = 2.dp),
                            )
                        }
                    }
                } else {
                    null
                },
                posture = if (hasPolarPmd) {
                    {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(start = 4.dp),
                        ) {
                            Column(horizontalAlignment = Alignment.End) {
                                TelemetryLine(
                                    "Hinge: ",
                                    torsoPitchDeg?.let { "${(it * 10).roundToInt() / 10.0}°" } ?: "—",
                                    if (torsoPitchDeg != null) Color(0xFFFF9800) else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                TelemetryLine(
                                    "Tilt: ",
                                    torsoRollDeg?.let { "${(it * 10).roundToInt() / 10.0}°" } ?: "—",
                                    if (torsoRollDeg != null) Color(0xFF00BCD4) else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                // A third line would make the strip taller than the Tare target at larger text.
                                if (LocalDensity.current.fontScale <= 1f) {
                                    Text(
                                        text = dynamicAccMg?.let { "$it mG" } ?: (latestAccSample?.let { acc ->
                                            val magnitudeG = sqrt((acc.xMg.toDouble() * acc.xMg + acc.yMg.toDouble() * acc.yMg + acc.zMg.toDouble() * acc.zMg)) / 1000.0
                                            "${(magnitudeG * 100).roundToInt() / 100.0} G"
                                        } ?: "—"),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = FontFamily.Monospace,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }

                            Surface(
                                onClick = { hrmBleManager.tareCurrentPosture() },
                                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                                shape = MaterialTheme.shapes.small,
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.5f)),
                            ) {
                                Box(
                                    modifier = Modifier.padding(horizontal = 8.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = "0° Tare",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    )
                                }
                            }
                        }
                    }
                } else {
                    null
                },
            )
        }
    }
}

@Composable
private fun TelemetryLine(label: String, value: String, valueColor: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace,
            color = valueColor,
        )
    }
}

/**
 * Heart rate, HRV, ECG and posture in one row. Heart rate and posture (with its Tare target)
 * always keep their size. HRV is left out when it does not fit beside them, and the ECG takes
 * the width that is left, or is left out when that is under [MIN_ECG_WIDTH].
 */
@Composable
private fun HrmStripRow(
    heart: @Composable () -> Unit,
    hrv: @Composable () -> Unit,
    ecg: (@Composable () -> Unit)?,
    posture: (@Composable () -> Unit)?,
    modifier: Modifier = Modifier,
) {
    Layout(
        contents = listOf(heart, hrv, ecg ?: {}, posture ?: {}),
        modifier = modifier.fillMaxWidth(),
    ) { (heartMeasurables, hrvMeasurables, ecgMeasurables, postureMeasurables), constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val width = constraints.maxWidth
        val heartPlaceable = heartMeasurables.single().measure(loose)
        val posturePlaceable = postureMeasurables.singleOrNull()
            ?.measure(loose.copy(maxWidth = (width - heartPlaceable.width).coerceAtLeast(0)))
        var room = width - heartPlaceable.width - (posturePlaceable?.width ?: 0)
        val hrvPlaceable = hrvMeasurables.single().measure(loose).takeIf { it.width <= room }
        room -= hrvPlaceable?.width ?: 0
        val ecgPlaceable = ecgMeasurables.singleOrNull()
            ?.takeIf { room >= MIN_ECG_WIDTH.roundToPx() }
            ?.measure(loose.copy(minWidth = room, maxWidth = room))
        val row = listOfNotNull(heartPlaceable, hrvPlaceable, ecgPlaceable, posturePlaceable)
        val height = row.maxOf { it.height }
        val gap = ((width - row.sumOf { it.width }) / (row.size - 1).coerceAtLeast(1)).coerceAtLeast(0)
        layout(width, height) {
            var x = 0
            row.forEach {
                it.placeRelative(x, (height - it.height) / 2)
                x += it.width + gap
            }
        }
    }
}

/**
 * Real-time hardware-accelerated Canvas waveform plotting 130 Hz ECG samples (µV).
 */
@Composable
internal fun EcgWaveformCanvas(
    samples: List<Int>,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val width = size.width
        val height = size.height
        val midY = height / 2f

        // Draw center baseline grid line
        drawLine(
            color = Color(0xFF1B2A4A),
            start = Offset(0f, midY),
            end = Offset(width, midY),
            strokeWidth = 1f,
        )

        if (samples.size < 2) return@Canvas

        // Dynamic autoscale: nominal range ±1500 µV
        val maxAbsVal = samples.takeLast(130).maxOfOrNull { kotlin.math.abs(it) }?.toFloat()?.coerceAtLeast(800f) ?: 1500f
        val scaleY = (height * 0.42f) / maxAbsVal

        val stepX = width / (MAX_ECG_DISPLAY_SAMPLES - 1).toFloat()
        val path = Path()

        val startIndex = (MAX_ECG_DISPLAY_SAMPLES - samples.size).coerceAtLeast(0)
        samples.forEachIndexed { i, sampleUv ->
            val x = (startIndex + i) * stepX
            val y = (midY - (sampleUv * scaleY)).coerceIn(1f, height - 1f)
            if (i == 0) {
                path.moveTo(x, y)
            } else {
                path.lineTo(x, y)
            }
        }

        drawPath(
            path = path,
            color = Color(0xFF00E5FF),
            style = Stroke(
                width = 1.5.dp.toPx(),
                cap = StrokeCap.Round,
                join = StrokeJoin.Round,
            ),
        )
    }
}
