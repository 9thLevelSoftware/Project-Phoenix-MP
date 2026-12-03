package com.devil.phoenixproject.presentation.screen

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.automirrored.filled.DirectionsBike
import androidx.compose.material.icons.automirrored.filled.DirectionsRun
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.Icons
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.devil.phoenixproject.data.preferences.PreferencesManager
import com.devil.phoenixproject.data.repository.ActiveProfileContext
import com.devil.phoenixproject.data.repository.UserProfileRepository
import com.devil.phoenixproject.domain.model.ExternalActivity
import com.devil.phoenixproject.domain.model.IntegrationProvider
import com.devil.phoenixproject.domain.model.WeightUnit
import com.devil.phoenixproject.presentation.components.EmptyState
import com.devil.phoenixproject.presentation.components.PhoenixFilterPill
import com.devil.phoenixproject.presentation.components.PhoenixMutedText
import com.devil.phoenixproject.presentation.components.PhoenixRowSurface
import com.devil.phoenixproject.presentation.components.PhoenixScreenBackground
import com.devil.phoenixproject.presentation.components.PhoenixScreenDefaults
import com.devil.phoenixproject.presentation.components.ShimmerBox
import com.devil.phoenixproject.presentation.viewmodel.ExternalActivitiesViewModel
import com.devil.phoenixproject.util.KmpUtils
import com.devil.phoenixproject.util.UnitConverter
import kotlin.math.roundToInt
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import projectphoenix.shared.generated.resources.*
import projectphoenix.shared.generated.resources.Res

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExternalActivitiesScreen(
    onSetTitle: (String) -> Unit = {},
    modifier: Modifier = Modifier,
    weightUnit: WeightUnit? = null,
) {
    val viewModel: ExternalActivitiesViewModel = koinViewModel()
    val uiState by viewModel.uiState.collectAsState()
    val resolvedWeightUnit = rememberActivityPreferredWeightUnit(weightUnit)
    val screenTitle = stringResource(Res.string.external_activities_title)
    LaunchedEffect(screenTitle) {
        onSetTitle(screenTitle)
    }

    ExternalActivitiesContent(
        isLoading = uiState.isLoading,
        activities = uiState.activities,
        weightUnit = resolvedWeightUnit,
        modifier = modifier,
    )
}

@Composable
internal fun ExternalActivitiesContent(
    isLoading: Boolean,
    activities: List<ExternalActivity>,
    weightUnit: WeightUnit,
    modifier: Modifier = Modifier,
) {
    // ── Provider filter state ─────────────────────────────────────────────────
    var selectedProvider by remember { mutableStateOf<IntegrationProvider?>(null) }

    val filteredActivities = remember(activities, selectedProvider) {
        if (selectedProvider == null) {
            activities
        } else {
            activities.filter { it.provider == selectedProvider }
        }
    }

    // Providers that actually have activities
    val presentProviders = remember(activities) {
        activities.map { it.provider }.distinct()
    }
    val sides = PhoenixScreenDefaults.HorizontalPadding

    PhoenixScreenBackground(modifier) {
        Column(
            modifier = Modifier
                .widthIn(max = PhoenixScreenDefaults.MaxContentWidth)
                .fillMaxSize()
                .padding(top = PhoenixScreenDefaults.SectionSpacing),
            verticalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.SectionSpacing),
        ) {
            // ── Filter pills ──────────────────────────────────────────────────
            if (presentProviders.isNotEmpty()) {
                FlowRow(
                    modifier = Modifier.padding(horizontal = sides),
                    horizontalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing),
                ) {
                    PhoenixFilterPill(
                        label = stringResource(Res.string.label_all),
                        selected = selectedProvider == null,
                        onClick = { selectedProvider = null },
                    )
                    presentProviders.forEach { provider ->
                        PhoenixFilterPill(
                            label = provider.displayName,
                            selected = selectedProvider == provider,
                            onClick = {
                                selectedProvider = if (selectedProvider == provider) null else provider
                            },
                        )
                    }
                }
            }

            // ── Content ───────────────────────────────────────────────────────
            if (isLoading) {
                // Shimmer placeholders while repository populates the first emission
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = sides),
                    verticalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing),
                ) {
                    repeat(3) {
                        ShimmerBox(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(80.dp),
                        )
                    }
                }
            } else if (filteredActivities.isEmpty()) {
                // Empty state — only shown after loading completes
                EmptyState(
                    icon = Icons.Default.CloudOff,
                    title = stringResource(Res.string.empty_no_external_activities_title),
                    message = stringResource(Res.string.empty_no_external_activities_message),
                )
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(start = sides, end = sides, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing),
                ) {
                    items(filteredActivities, key = { it.id }) { activity ->
                        ExternalActivityItem(activity = activity, weightUnit = weightUnit)
                    }
                }
            }
        }
    }
}

@Composable
private fun ExternalActivityItem(
    activity: ExternalActivity,
    weightUnit: WeightUnit,
) {
    var expanded by remember { mutableStateOf(false) }
    var showTechnicalDetails by remember { mutableStateOf(false) }

    val expandedState = stringResource(Res.string.external_cd_expanded)
    val collapsedState = stringResource(Res.string.external_cd_collapsed)

    val minutes = activity.durationSeconds / 60
    val duration = when {
        activity.durationSeconds <= 0 -> null
        minutes >= 60 -> stringResource(Res.string.external_duration_hm, minutes / 60, minutes % 60)
        else -> stringResource(Res.string.external_duration_m, minutes)
    }
    val meta = listOfNotNull(
        activity.provider.displayName,
        activity.activityType.replaceFirstChar { it.uppercase() }.takeIf { it.isNotBlank() },
        KmpUtils.formatTimestamp(activity.startedAt),
        duration,
    ).joinToString(" • ")
    val metrics = listOfNotNull(
        activity.calories?.let { stringResource(Res.string.external_kcal, it) },
        activity.distanceMeters?.let { formatDistance(it, weightUnit) },
        activity.elevationGainMeters?.let { formatElevation(it, weightUnit) },
        activity.avgHeartRate?.let { stringResource(Res.string.external_avg_bpm, it) },
        activity.maxHeartRate?.let { stringResource(Res.string.external_max_bpm, it) },
    ).joinToString(" • ")

    PhoenixRowSurface(
        onClick = { expanded = !expanded },
        modifier = Modifier.semantics {
            stateDescription = if (expanded) expandedState else collapsedState
        },
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Activity type icon
                Icon(
                    when (activity.activityType.lowercase()) {
                        "run", "running" -> Icons.AutoMirrored.Filled.DirectionsRun
                        "cycling", "ride" -> Icons.AutoMirrored.Filled.DirectionsBike
                        else -> Icons.Default.FitnessCenter
                    },
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        activity.name,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    PhoenixMutedText(meta)
                    if (metrics.isNotEmpty()) PhoenixMutedText(metrics)
                }
                Icon(
                    imageVector = if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp),
                )
            }
            if (expanded) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (metrics.isEmpty()) {
                        PhoenixMutedText(stringResource(Res.string.external_no_additional_metrics))
                    }
                    if (activity.externalId.isNotBlank() || !activity.rawData.isNullOrBlank()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp)
                                .clip(MaterialTheme.shapes.small)
                                .clickable(role = Role.Button) { showTechnicalDetails = !showTechnicalDetails }
                                .semantics {
                                    stateDescription = if (showTechnicalDetails) expandedState else collapsedState
                                }
                                .padding(horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = stringResource(Res.string.external_technical_details),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Icon(
                                imageVector = if (showTechnicalDetails) {
                                    Icons.Default.KeyboardArrowUp
                                } else {
                                    Icons.Default.KeyboardArrowDown
                                },
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                        if (showTechnicalDetails) {
                            Surface(
                                shape = MaterialTheme.shapes.small,
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier.padding(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    if (activity.externalId.isNotBlank()) {
                                        Text(
                                            text = stringResource(Res.string.external_provider_id, activity.externalId),
                                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    activity.rawData?.takeIf { it.isNotBlank() }?.let { raw ->
                                        Text(
                                            text = raw.take(320),
                                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun rememberActivityPreferredWeightUnit(override: WeightUnit?): WeightUnit {
    if (override != null) return override
    val profileRepository: UserProfileRepository = koinInject()
    val preferencesManager: PreferencesManager = koinInject()
    val profileContext by profileRepository.activeProfileContext.collectAsState()
    val globalPreferences by preferencesManager.preferencesFlow.collectAsState()
    return (profileContext as? ActiveProfileContext.Ready)?.preferences?.core?.value?.weightUnit
        ?: globalPreferences.weightUnit
}

@Composable
private fun formatDistance(distanceMeters: Double, weightUnit: WeightUnit): String = when (weightUnit) {
    WeightUnit.LB -> {
        val miles = distanceMeters / 1609.344
        if (miles >= 0.1) {
            stringResource(Res.string.external_distance_mi, UnitConverter.formatDecimal(miles.toFloat()))
        } else {
            stringResource(Res.string.external_distance_ft, (distanceMeters * 3.28084).roundToInt())
        }
    }
    WeightUnit.KG -> {
        if (distanceMeters >= 1000.0) {
            stringResource(Res.string.external_distance_km, UnitConverter.formatDecimal((distanceMeters / 1000.0).toFloat()))
        } else {
            stringResource(Res.string.external_distance_m, distanceMeters.roundToInt())
        }
    }
}

@Composable
private fun formatElevation(elevationMeters: Double, weightUnit: WeightUnit): String = when (weightUnit) {
    WeightUnit.LB -> stringResource(Res.string.external_elev_ft, (elevationMeters * 3.28084).roundToInt())
    WeightUnit.KG -> stringResource(Res.string.external_elev_m, elevationMeters.roundToInt())
}
