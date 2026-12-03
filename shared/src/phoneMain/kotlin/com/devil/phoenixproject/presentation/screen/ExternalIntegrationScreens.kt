package com.devil.phoenixproject.presentation.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.progressSemantics
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Inbox
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Scale
import androidx.compose.material.icons.filled.Science
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.devil.phoenixproject.data.integration.EXTERNAL_NON_ACTIVITY_INTEGRATIONS_ENABLED
import com.devil.phoenixproject.data.integration.EXTERNAL_PLAYGROUND_ENABLED
import com.devil.phoenixproject.data.preferences.PreferencesManager
import com.devil.phoenixproject.data.repository.ActiveProfileContext
import com.devil.phoenixproject.data.repository.UserProfileRepository
import com.devil.phoenixproject.domain.model.ExternalBodyMeasurement
import com.devil.phoenixproject.domain.model.ExternalPlaygroundPreview
import com.devil.phoenixproject.domain.model.ExternalProgram
import com.devil.phoenixproject.domain.model.ExternalProgramStats
import com.devil.phoenixproject.domain.model.ExternalRoutine
import com.devil.phoenixproject.domain.model.IntegrationProvider
import com.devil.phoenixproject.domain.model.WeightUnit
import com.devil.phoenixproject.presentation.components.PhoenixActivityRow
import com.devil.phoenixproject.presentation.components.PhoenixButton
import com.devil.phoenixproject.presentation.components.PhoenixButtonStyle
import com.devil.phoenixproject.presentation.components.PhoenixDialogActions
import com.devil.phoenixproject.presentation.components.PhoenixFilterPill
import com.devil.phoenixproject.presentation.components.PhoenixFlatCard
import com.devil.phoenixproject.presentation.components.PhoenixMutedText
import com.devil.phoenixproject.presentation.components.PhoenixNavRow
import com.devil.phoenixproject.presentation.components.PhoenixRowSurface
import com.devil.phoenixproject.presentation.components.PhoenixScreenBackground
import com.devil.phoenixproject.presentation.components.PhoenixScreenDefaults
import com.devil.phoenixproject.presentation.components.PhoenixSectionTitle
import com.devil.phoenixproject.presentation.components.SELECTED_FILL_ALPHA
import com.devil.phoenixproject.presentation.util.isCompactAccessibilityLayout
import com.devil.phoenixproject.presentation.viewmodel.ExternalMeasurementsUiState
import com.devil.phoenixproject.presentation.viewmodel.ExternalMeasurementsViewModel
import com.devil.phoenixproject.presentation.viewmodel.ExternalProgramsViewModel
import com.devil.phoenixproject.presentation.viewmodel.ExternalRoutinesViewModel
import com.devil.phoenixproject.presentation.viewmodel.IntegrationUiEvent
import com.devil.phoenixproject.presentation.viewmodel.IntegrationsUiState
import com.devil.phoenixproject.presentation.viewmodel.IntegrationsViewModel
import com.devil.phoenixproject.ui.theme.DataColors
import com.devil.phoenixproject.util.KmpUtils
import com.devil.phoenixproject.util.UnitConverter
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import projectphoenix.shared.generated.resources.*
import projectphoenix.shared.generated.resources.Res

/** Imported names can be long and share a prefix, so list rows let them wrap. */
private const val IMPORTED_NAME_LINES = 3

@Composable
fun ExternalIntegrationHubScreen(
    onNavigateToActivities: () -> Unit,
    onNavigateToRoutines: () -> Unit,
    onNavigateToPrograms: () -> Unit,
    onNavigateToMeasurements: () -> Unit,
    onSetTitle: (String) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val viewModel: IntegrationsViewModel = koinViewModel()
    val uiState by viewModel.uiState.collectAsState()

    val screenTitle = stringResource(Res.string.integrations_data_title)
    LaunchedEffect(screenTitle) {
        onSetTitle(screenTitle)
    }

    ExternalIntegrationHubContent(
        state = uiState,
        onNavigateToActivities = onNavigateToActivities,
        onNavigateToRoutines = onNavigateToRoutines,
        onNavigateToPrograms = onNavigateToPrograms,
        onNavigateToMeasurements = onNavigateToMeasurements,
        modifier = modifier,
    )
}

@Composable
internal fun ExternalIntegrationHubContent(
    state: IntegrationsUiState,
    onNavigateToActivities: () -> Unit,
    onNavigateToRoutines: () -> Unit,
    onNavigateToPrograms: () -> Unit,
    onNavigateToMeasurements: () -> Unit,
    modifier: Modifier = Modifier,
    showNonActivity: Boolean = EXTERNAL_NON_ACTIVITY_INTEGRATIONS_ENABLED,
) {
    IntegrationList(modifier) {
        item {
            PhoenixNavRow(
                title = stringResource(Res.string.external_workouts),
                detail = stringResource(Res.string.external_imported_activities_count, state.externalActivities.size),
                leadingIcon = Icons.AutoMirrored.Filled.List,
                onClick = onNavigateToActivities,
            )
        }
        if (showNonActivity) {
            item {
                val routinesLabel = if (state.externalRoutines.size == 1) {
                    stringResource(Res.string.routine_count_one)
                } else {
                    stringResource(Res.string.routine_count_other, state.externalRoutines.size)
                }
                val foldersLabel = if (state.externalRoutineFolders.size == 1) {
                    stringResource(Res.string.folder_count_one)
                } else {
                    stringResource(Res.string.folder_count_other, state.externalRoutineFolders.size)
                }
                PhoenixNavRow(
                    title = stringResource(Res.string.external_hevy_routines),
                    detail = stringResource(Res.string.external_routines_folders_summary, routinesLabel, foldersLabel),
                    leadingIcon = Icons.Default.FitnessCenter,
                    onClick = onNavigateToRoutines,
                )
            }
            item {
                PhoenixNavRow(
                    title = stringResource(Res.string.external_liftosaur_programs),
                    detail = stringResource(
                        Res.string.external_programs_stats_summary,
                        state.externalPrograms.size,
                        state.externalProgramStatsByProgramId.size,
                    ),
                    leadingIcon = Icons.Default.Code,
                    onClick = onNavigateToPrograms,
                )
            }
            item {
                PhoenixNavRow(
                    title = stringResource(Res.string.external_measurements),
                    detail = stringResource(Res.string.external_hevy_measurements_summary, state.externalMeasurements.size),
                    leadingIcon = Icons.Default.Scale,
                    onClick = onNavigateToMeasurements,
                )
            }
        }
    }
}

@Composable
fun ExternalRoutinesScreen(
    onRoutineClick: (IntegrationProvider, String) -> Unit,
    onSetTitle: (String) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val viewModel: ExternalRoutinesViewModel = koinViewModel()
    val state by viewModel.uiState.collectAsState()

    val screenTitle = stringResource(Res.string.external_routines_title)
    LaunchedEffect(screenTitle) {
        onSetTitle(screenTitle)
    }

    ExternalRoutinesContent(state.routines, onRoutineClick, modifier)
}

@Composable
internal fun ExternalRoutinesContent(
    routines: List<ExternalRoutine>,
    onRoutineClick: (IntegrationProvider, String) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (routines.isEmpty()) {
        EmptyIntegrationState(
            message = stringResource(Res.string.external_routines_empty),
            icon = Icons.Default.FitnessCenter,
            modifier = modifier,
        )
        return
    }

    val unfiledLabel = stringResource(Res.string.external_unfiled)
    val grouped = remember(routines, unfiledLabel) { routines.groupBy { it.folderName ?: unfiledLabel } }

    IntegrationList(modifier) {
        grouped.forEach { (folder, folderRoutines) ->
            item {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(top = 6.dp),
                ) {
                    Icon(Icons.Default.Folder, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text(folder, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                }
            }
            items(folderRoutines, key = { it.id }) { routine ->
                RoutineRow(routine = routine, onClick = { onRoutineClick(routine.provider, routine.externalId) })
            }
        }
    }
}

@Composable
fun ExternalRoutineDetailScreen(
    providerKey: String,
    externalRoutineId: String,
    onSetTitle: (String) -> Unit = {},
    modifier: Modifier = Modifier,
    weightUnit: WeightUnit? = null,
) {
    val viewModel: ExternalRoutinesViewModel = koinViewModel()
    val state by viewModel.uiState.collectAsState()
    val resolvedWeightUnit = rememberPreferredWeightUnit(weightUnit)
    val routine = remember(state.routines, providerKey, externalRoutineId) {
        state.routines.firstOrNull { it.provider.key == providerKey && it.externalId == externalRoutineId }
    }

    val fallbackTitle = stringResource(Res.string.nav_routine)
    LaunchedEffect(routine?.title, fallbackTitle) {
        onSetTitle(routine?.title ?: fallbackTitle)
    }

    ExternalRoutineDetailContent(routine, resolvedWeightUnit, modifier)
}

@Composable
internal fun ExternalRoutineDetailContent(
    routine: ExternalRoutine?,
    weightUnit: WeightUnit,
    modifier: Modifier = Modifier,
) {
    if (routine == null) {
        EmptyIntegrationState(
            message = stringResource(Res.string.external_routine_not_found),
            icon = Icons.Default.Inbox,
            modifier = modifier,
        )
        return
    }

    IntegrationList(modifier) {
        item {
            Column(modifier = Modifier.padding(bottom = 6.dp)) {
                Text(routine.title, style = MaterialTheme.typography.titleLarge)
                PhoenixMutedText(routine.folderName ?: routine.provider.displayName)
            }
        }
        item {
            IntegrationNote(
                text = stringResource(Res.string.external_mapping_disclaimer),
                modifier = Modifier.padding(bottom = 6.dp),
            )
        }
        items(routine.exercises, key = { it.id }) { exercise ->
            PhoenixRowSurface(shape = MaterialTheme.shapes.medium) {
                Column(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(exercise.title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                    val meta = listOfNotNull(
                        exercise.exerciseType,
                        exercise.primaryMuscleGroups.joinToString(", ").ifBlank { null },
                    ).joinToString(" / ")
                    if (meta.isNotBlank()) PhoenixMutedText(meta)
                    exercise.sets.forEach { set ->
                        val weightPart = set.weightKg?.let { kg ->
                            " @ ${formatExternalWeightKg(kg, weightUnit)}"
                        }.orEmpty()
                        Text(
                            stringResource(
                                Res.string.external_set_row,
                                set.index + 1,
                                set.setType ?: stringResource(Res.string.external_set_type_normal),
                                set.reps?.toString() ?: "-",
                                weightPart,
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun ExternalProgramsScreen(
    onProgramClick: (IntegrationProvider, String) -> Unit,
    onSetTitle: (String) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val viewModel: ExternalProgramsViewModel = koinViewModel()
    val state by viewModel.uiState.collectAsState()

    val screenTitle = stringResource(Res.string.external_programs_title)
    LaunchedEffect(screenTitle) {
        onSetTitle(screenTitle)
    }

    ExternalProgramsContent(state.programs, onProgramClick, modifier)
}

@Composable
internal fun ExternalProgramsContent(
    programs: List<ExternalProgram>,
    onProgramClick: (IntegrationProvider, String) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (programs.isEmpty()) {
        EmptyIntegrationState(
            message = stringResource(Res.string.external_programs_empty),
            icon = Icons.Default.FitnessCenter,
            modifier = modifier,
        )
        return
    }

    IntegrationList(modifier) {
        items(programs, key = { it.id }) { program ->
            ProgramRow(program = program, onClick = { onProgramClick(program.provider, program.externalId) })
        }
    }
}

@Composable
fun ExternalProgramDetailScreen(
    providerKey: String,
    externalProgramId: String,
    onNavigateToPlayground: (IntegrationProvider, String) -> Unit,
    onSetTitle: (String) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val viewModel: ExternalProgramsViewModel = koinViewModel()
    val state by viewModel.uiState.collectAsState()
    val program = remember(state.programs, providerKey, externalProgramId) {
        state.programs.firstOrNull { it.provider.key == providerKey && it.externalId == externalProgramId }
    }

    val fallbackTitle = stringResource(Res.string.nav_program)
    LaunchedEffect(program?.name, fallbackTitle) {
        onSetTitle(program?.name ?: fallbackTitle)
    }

    ExternalProgramDetailContent(
        program = program,
        stats = program?.let { state.statsByProgramId[it.id] },
        onNavigateToPlayground = onNavigateToPlayground,
        modifier = modifier,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ExternalProgramDetailContent(
    program: ExternalProgram?,
    stats: ExternalProgramStats?,
    onNavigateToPlayground: (IntegrationProvider, String) -> Unit,
    modifier: Modifier = Modifier,
    playgroundEnabled: Boolean = EXTERNAL_PLAYGROUND_ENABLED,
) {
    if (program == null) {
        EmptyIntegrationState(
            message = stringResource(Res.string.external_program_not_found),
            icon = Icons.Default.Inbox,
            modifier = modifier,
        )
        return
    }

    val muscleBreakdown = remember(stats?.muscleGroupBreakdownJson) {
        parseMuscleGroupBreakdown(stats?.muscleGroupBreakdownJson)
    }

    IntegrationList(modifier, spacing = PhoenixScreenDefaults.SectionSpacing) {
        item {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Text(program.name, style = MaterialTheme.typography.titleLarge)
                if (program.isCurrent) CurrentPill(stringResource(Res.string.external_current_program))
            }
        }
        item {
            Column {
                PhoenixSectionTitle(stringResource(Res.string.external_stats_title))
                PhoenixFlatCard(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column {
                        val programDays = stats?.days ?: 0
                        Text(
                            if (programDays == 1) {
                                stringResource(Res.string.day_count_one)
                            } else {
                                stringResource(Res.string.day_count_other, programDays)
                            },
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            stringResource(Res.string.external_stats_approx_minutes, stats?.approximateMinutes ?: 0),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            stringResource(Res.string.external_stats_sets, stats?.setCount ?: 0),
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                    if (muscleBreakdown.isNotEmpty()) {
                        Text(
                            stringResource(Res.string.external_muscle_breakdown).uppercase(),
                            style = MaterialTheme.typography.labelSmall,
                        )
                        MuscleBreakdownBars(muscleBreakdown)
                    } else if (!stats?.muscleGroupBreakdownJson.isNullOrBlank()) {
                        PhoenixMutedText(stringResource(Res.string.external_muscle_breakdown_unavailable))
                    }
                }
            }
        }
        if (playgroundEnabled) {
            item {
                PhoenixButton(
                    label = stringResource(Res.string.external_preview_playground),
                    onClick = { onNavigateToPlayground(program.provider, program.externalId) },
                    modifier = Modifier.fillMaxWidth(),
                    icon = Icons.Default.Science,
                    enabled = !program.scriptText.isNullOrBlank(),
                    height = 60.dp,
                )
            }
            item { IntegrationNote(stringResource(Res.string.external_playground_disclaimer)) }
        }
        item {
            PhoenixRowSurface(shape = MaterialTheme.shapes.medium) {
                Text(
                    program.scriptText ?: stringResource(Res.string.external_no_script_text),
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(14.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MuscleBreakdownBars(muscleBreakdown: List<MuscleGroupBreakdownEntry>) {
    val maxValue = muscleBreakdown.maxOf { it.value }.coerceAtLeast(1.0)
    val totalValue = muscleBreakdown.sumOf { it.value }
    val looksLikePercentages = totalValue in 95.0..105.0
    val looksLikeRatios = totalValue in 0.95..1.05 && muscleBreakdown.all { it.value <= 1.0 }
    muscleBreakdown.forEach { entry ->
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val formattedValue = if (entry.direct != null && entry.indirect != null) {
                stringResource(
                    Res.string.external_direct_indirect,
                    UnitConverter.formatDecimal(entry.direct.toFloat()),
                    UnitConverter.formatDecimal(entry.indirect.toFloat()),
                )
            } else {
                when {
                    looksLikeRatios -> "${UnitConverter.formatDecimal((entry.value * 100.0).toFloat())}%"
                    looksLikePercentages -> "${UnitConverter.formatDecimal(entry.value.toFloat())}%"
                    else -> UnitConverter.formatDecimal(entry.value.toFloat())
                }
            }
            // A long value moves below its label instead of squeezing it into single letters.
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    entry.label,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(end = 8.dp),
                )
                Text(formattedValue, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            }
            val fraction = (entry.value / maxValue).toFloat().coerceIn(0f, 1f)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .progressSemantics(fraction)
                    .background(MaterialTheme.colorScheme.surfaceVariant, CircleShape),
            ) {
                Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(DataColors.Volume, CircleShape))
            }
        }
    }
}

@Composable
fun ExternalProgramPlaygroundScreen(
    providerKey: String,
    externalProgramId: String,
    onSetTitle: (String) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val viewModel: ExternalProgramsViewModel = koinViewModel()
    val state by viewModel.uiState.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    val program = remember(state.programs, providerKey, externalProgramId) {
        state.programs.firstOrNull { it.provider.key == providerKey && it.externalId == externalProgramId }
    }

    val screenTitle = stringResource(Res.string.external_playground_title)
    LaunchedEffect(screenTitle) {
        onSetTitle(screenTitle)
    }

    LaunchedEffect(providerKey, externalProgramId) {
        viewModel.clearPreview()
    }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is IntegrationUiEvent.Snackbar -> snackbarHostState.showSnackbar(event.message)
                IntegrationUiEvent.OpenHealthPermissionSettings -> Unit
            }
        }
    }

    ExternalProgramPlaygroundContent(
        program = program,
        preview = state.playgroundPreview?.takeIf { it.programExternalId == externalProgramId },
        isSimulating = state.isSimulating,
        onRun = { viewModel.simulateProgram(it) },
        onCommit = { viewModel.commitPreview(it) },
        onDiscard = { viewModel.clearPreview() },
        snackbarHostState = snackbarHostState,
        modifier = modifier,
    )
}

@Composable
internal fun ExternalProgramPlaygroundContent(
    program: ExternalProgram?,
    preview: ExternalPlaygroundPreview?,
    isSimulating: Boolean,
    onRun: (ExternalProgram) -> Unit,
    onCommit: (ExternalProgram) -> Unit,
    onDiscard: () -> Unit,
    modifier: Modifier = Modifier,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
) {
    if (program == null) {
        EmptyIntegrationState(
            message = stringResource(Res.string.external_program_not_found),
            icon = Icons.Default.Inbox,
            modifier = modifier,
        )
        return
    }

    Box(modifier = modifier.fillMaxSize()) {
        IntegrationList(spacing = PhoenixScreenDefaults.SectionSpacing) {
            item { Text(program.name, style = MaterialTheme.typography.titleLarge) }
            item {
                PhoenixButton(
                    label = stringResource(
                        if (isSimulating) Res.string.external_simulating else Res.string.external_run_preview,
                    ),
                    onClick = { onRun(program) },
                    modifier = Modifier.fillMaxWidth(),
                    style = PhoenixButtonStyle.Primary,
                    icon = Icons.Default.PlayArrow,
                    enabled = !isSimulating,
                )
            }
            item {
                PreviewSection(
                    title = stringResource(Res.string.external_current_workout),
                    text = preview?.currentWorkoutText,
                    placeholder = stringResource(Res.string.external_current_workout_empty),
                )
            }
            item {
                PreviewSection(
                    title = stringResource(Res.string.external_next_workout),
                    text = preview?.nextWorkoutText,
                    placeholder = stringResource(Res.string.external_next_workout_empty),
                )
            }
            item {
                PreviewSection(
                    title = stringResource(Res.string.external_updated_program),
                    text = preview?.updatedProgramText,
                    placeholder = stringResource(Res.string.external_updated_program_empty),
                )
            }
            if (preview?.updatedProgramText != null) {
                item {
                    PhoenixDialogActions(
                        confirmLabel = stringResource(Res.string.external_action_commit),
                        onConfirm = { onCommit(program) },
                        dismissLabel = stringResource(Res.string.action_discard),
                        onDismiss = onDiscard,
                    )
                }
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding(),
        )
    }
}

@Composable
private fun PreviewSection(title: String, text: String?, placeholder: String) {
    Column {
        PhoenixSectionTitle(title)
        PhoenixRowSurface(shape = MaterialTheme.shapes.medium) {
            Text(
                text ?: placeholder,
                style = MaterialTheme.typography.bodyMedium,
                color = if (text == null) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                modifier = Modifier.padding(14.dp),
            )
        }
    }
}

@Composable
fun ExternalMeasurementTrendsScreen(
    onSetTitle: (String) -> Unit = {},
    modifier: Modifier = Modifier,
    weightUnit: WeightUnit? = null,
) {
    val viewModel: ExternalMeasurementsViewModel = koinViewModel()
    val state by viewModel.uiState.collectAsState()
    val resolvedWeightUnit = rememberPreferredWeightUnit(weightUnit)

    val screenTitle = stringResource(Res.string.external_measurements)
    LaunchedEffect(screenTitle) {
        onSetTitle(screenTitle)
    }

    ExternalMeasurementsContent(state, { viewModel.selectType(it) }, resolvedWeightUnit, modifier)
}

@Composable
internal fun ExternalMeasurementsContent(
    state: ExternalMeasurementsUiState,
    onSelectType: (String?) -> Unit,
    weightUnit: WeightUnit,
    modifier: Modifier = Modifier,
) {
    val sides = PhoenixScreenDefaults.HorizontalPadding
    PhoenixScreenBackground(modifier) {
        Column(
            modifier = Modifier
                .widthIn(max = PhoenixScreenDefaults.MaxContentWidth)
                .fillMaxSize()
                .padding(top = PhoenixScreenDefaults.SectionSpacing),
            verticalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing),
        ) {
            if (state.measurementTypes.isNotEmpty()) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = sides),
                    horizontalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing),
                ) {
                    item {
                        PhoenixFilterPill(
                            label = stringResource(Res.string.label_all),
                            selected = state.selectedType == null,
                            onClick = { onSelectType(null) },
                            role = Role.RadioButton,
                        )
                    }
                    items(state.measurementTypes) { type ->
                        PhoenixFilterPill(
                            label = type,
                            selected = state.selectedType == type,
                            onClick = { onSelectType(type) },
                            role = Role.RadioButton,
                        )
                    }
                }
            }
            if (state.measurements.isEmpty()) {
                EmptyIntegrationCard(
                    message = stringResource(
                        if (state.measurementTypes.isEmpty()) {
                            Res.string.external_measurements_empty
                        } else {
                            Res.string.external_measurements_empty_filtered
                        },
                    ),
                    icon = Icons.Default.Scale,
                    modifier = Modifier.padding(horizontal = sides),
                )
            } else {
                val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                LazyColumn(
                    contentPadding = PaddingValues(start = sides, end = sides, top = 6.dp, bottom = 24.dp + navBottom),
                    verticalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing),
                ) {
                    items(state.measurements, key = { it.id }) { measurement ->
                        MeasurementRow(measurement, weightUnit)
                    }
                }
            }
        }
    }
}

/** The scrolling page shared by the integration screens. */
@Composable
private fun IntegrationList(
    modifier: Modifier = Modifier,
    spacing: Dp = PhoenixScreenDefaults.RowSpacing,
    content: LazyListScope.() -> Unit,
) {
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val sides = PhoenixScreenDefaults.HorizontalPadding
    PhoenixScreenBackground(modifier) {
        LazyColumn(
            modifier = Modifier.widthIn(max = PhoenixScreenDefaults.MaxContentWidth).fillMaxSize(),
            contentPadding = PaddingValues(
                start = sides,
                end = sides,
                top = PhoenixScreenDefaults.SectionSpacing,
                bottom = 24.dp + navBottom,
            ),
            verticalArrangement = Arrangement.spacedBy(spacing),
            content = content,
        )
    }
}

@Composable
private fun RoutineRow(routine: ExternalRoutine, onClick: () -> Unit) {
    val count = if (routine.exercises.size == 1) {
        stringResource(Res.string.exercise_count_one)
    } else {
        stringResource(Res.string.exercise_count_other, routine.exercises.size)
    }
    PhoenixActivityRow(
        title = routine.title,
        details = listOf("$count • ${routine.provider.displayName}"),
        dotColor = null,
        showChevron = true,
        onClick = onClick,
        titleMaxLines = IMPORTED_NAME_LINES,
    )
}

@Composable
private fun ProgramRow(program: ExternalProgram, onClick: () -> Unit) {
    val current = stringResource(Res.string.external_status_current)
    PhoenixActivityRow(
        title = program.name,
        details = listOf(program.provider.displayName),
        dotColor = null,
        showChevron = true,
        onClick = onClick,
        titleMaxLines = IMPORTED_NAME_LINES,
        trailing = if (program.isCurrent) {
            {
                Spacer(Modifier.width(8.dp))
                CurrentPill(current)
            }
        } else {
            null
        },
    )
}

@Composable
private fun MeasurementRow(measurement: ExternalBodyMeasurement, preferredWeightUnit: WeightUnit) {
    val value = formatMeasurementValue(measurement.value, measurement.unit, preferredWeightUnit)
    val date = KmpUtils.formatTimestamp(measurement.measuredAt, "MMM dd, yyyy")
    val time = KmpUtils.formatTimestamp(measurement.measuredAt, "h:mm a")
    PhoenixActivityRow(
        title = measurement.measurementType,
        // At large text the date and time no longer fit on one line.
        details = if (isCompactAccessibilityLayout()) listOf(date, time) else listOf("$date • $time"),
        dotColor = DataColors.Volume,
        titleMaxLines = IMPORTED_NAME_LINES,
        trailing = {
            Spacer(Modifier.width(8.dp))
            Text(value, style = MaterialTheme.typography.titleSmall, maxLines = 1)
        },
    )
}

@Composable
private fun CurrentPill(text: String) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.primary.copy(alpha = SELECTED_FILL_ALPHA),
        contentColor = MaterialTheme.colorScheme.primary,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp),
        )
    }
}

/** A note the reader must not miss, wrapped in full. */
@Composable
private fun IntegrationNote(text: String, modifier: Modifier = Modifier) {
    PhoenixRowSurface(modifier = modifier) {
        Row(modifier = Modifier.padding(12.dp)) {
            Icon(
                Icons.Default.Info,
                contentDescription = null,
                tint = DataColors.Volume,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(12.dp))
            Text(text, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun EmptyIntegrationState(
    message: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
) {
    PhoenixScreenBackground(modifier) {
        EmptyIntegrationCard(
            message = message,
            icon = icon,
            modifier = Modifier
                .widthIn(max = PhoenixScreenDefaults.MaxContentWidth)
                .padding(PhoenixScreenDefaults.HorizontalPadding),
        )
    }
}

@Composable
private fun EmptyIntegrationCard(message: String, icon: ImageVector, modifier: Modifier = Modifier) {
    PhoenixRowSurface(
        modifier = modifier.semantics(mergeDescendants = true) {},
        shape = MaterialTheme.shapes.medium,
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(36.dp),
            )
            PhoenixMutedText(message, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun rememberPreferredWeightUnit(override: WeightUnit?): WeightUnit {
    if (override != null) return override
    val profileRepository: UserProfileRepository = koinInject()
    val preferencesManager: PreferencesManager = koinInject()
    val profileContext by profileRepository.activeProfileContext.collectAsState()
    val globalPreferences by preferencesManager.preferencesFlow.collectAsState()
    return (profileContext as? ActiveProfileContext.Ready)?.preferences?.core?.value?.weightUnit
        ?: globalPreferences.weightUnit
}

@Composable
private fun formatExternalWeightKg(weightKg: Double, weightUnit: WeightUnit): String = when (weightUnit) {
    WeightUnit.KG -> "${UnitConverter.formatDecimal(weightKg.toFloat())} ${stringResource(Res.string.label_kg)}"
    WeightUnit.LB -> "${UnitConverter.formatDecimal(UnitConverter.kgToLb(weightKg.toFloat()))} ${stringResource(Res.string.label_lbs)}"
}

@Composable
private fun formatMeasurementValue(
    value: Double,
    sourceUnit: String,
    preferredWeightUnit: WeightUnit,
): String {
    val trimmedUnit = sourceUnit.trim()
    return when {
        trimmedUnit.equals("kg", ignoreCase = true) -> {
            if (preferredWeightUnit == WeightUnit.LB) {
                "${UnitConverter.formatDecimal(UnitConverter.kgToLb(value.toFloat()))} ${stringResource(Res.string.label_lbs)}"
            } else {
                "${UnitConverter.formatDecimal(value.toFloat())} ${stringResource(Res.string.label_kg)}"
            }
        }
        trimmedUnit.equals("lb", ignoreCase = true) || trimmedUnit.equals("lbs", ignoreCase = true) -> {
            if (preferredWeightUnit == WeightUnit.KG) {
                "${UnitConverter.formatDecimal(UnitConverter.lbToKg(value.toFloat()))} ${stringResource(Res.string.label_kg)}"
            } else {
                "${UnitConverter.formatDecimal(value.toFloat())} ${stringResource(Res.string.label_lbs)}"
            }
        }
        trimmedUnit.isBlank() -> UnitConverter.formatDecimal(value.toFloat())
        else -> "${UnitConverter.formatDecimal(value.toFloat())} $trimmedUnit"
    }
}

private data class MuscleGroupBreakdownEntry(
    val label: String,
    val value: Double,
    val direct: Double? = null,
    val indirect: Double? = null,
)

private fun parseMuscleGroupBreakdown(rawJson: String?): List<MuscleGroupBreakdownEntry> {
    if (rawJson.isNullOrBlank()) return emptyList()
    return runCatching {
        val element = Json.parseToJsonElement(rawJson)
        val entries = when (element) {
            is JsonObject -> element.entries.mapNotNull { (key, value) ->
                val label = humanizeMuscleLabel(key)
                when (value) {
                    is JsonPrimitive -> value.doubleOrNull?.takeIf { it.isFinite() && it > 0.0 }?.let {
                        MuscleGroupBreakdownEntry(label = label, value = it)
                    }
                    is JsonObject -> {
                        val numeric = listOf("sets", "count", "percentage", "percent", "value", "total", "direct")
                            .firstNotNullOfOrNull { field ->
                                (value[field] as? JsonPrimitive)?.doubleOrNull?.takeIf { it.isFinite() }
                            } ?: value.values.mapNotNull { (it as? JsonPrimitive)?.doubleOrNull }.sum()
                        val direct = (value["direct"] as? JsonPrimitive)?.doubleOrNull
                        val indirect = (value["indirect"] as? JsonPrimitive)?.doubleOrNull
                        if (numeric.isFinite() && numeric > 0.0) {
                            MuscleGroupBreakdownEntry(
                                label = label,
                                value = numeric,
                                direct = if (direct != null && indirect != null) direct else null,
                                indirect = if (direct != null && indirect != null) indirect else null,
                            )
                        } else {
                            null
                        }
                    }
                    else -> null
                }
            }
            is JsonArray -> element.mapNotNull { item ->
                val obj = item as? JsonObject ?: return@mapNotNull null
                val rawLabel = listOf("muscleGroup", "muscle_group", "muscle", "name", "group", "label")
                    .firstNotNullOfOrNull { key -> (obj[key] as? JsonPrimitive)?.contentOrNull }
                    ?: return@mapNotNull null
                val numeric = listOf("sets", "count", "percentage", "percent", "value", "total")
                    .firstNotNullOfOrNull { key ->
                        (obj[key] as? JsonPrimitive)?.doubleOrNull?.takeIf { it.isFinite() && it > 0.0 }
                    } ?: return@mapNotNull null
                MuscleGroupBreakdownEntry(label = humanizeMuscleLabel(rawLabel), value = numeric)
            }
            else -> emptyList()
        }
        entries.sortedByDescending { it.value }
    }.getOrDefault(emptyList())
}

private fun humanizeMuscleLabel(raw: String): String = raw
    .trim()
    .replace('_', ' ')
    .replace('-', ' ')
    .split(Regex("\\s+"))
    .filter { it.isNotBlank() }
    .joinToString(" ") { word ->
        word.lowercase().replaceFirstChar { ch -> ch.titlecase() }
    }
    .ifBlank { raw }
