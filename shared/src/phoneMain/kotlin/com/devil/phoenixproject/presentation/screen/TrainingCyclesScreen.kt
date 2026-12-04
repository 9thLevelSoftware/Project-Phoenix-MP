package com.devil.phoenixproject.presentation.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.navigation.NavController
import co.touchlab.kermit.Logger
import com.devil.phoenixproject.data.repository.ActiveCycleAction
import com.devil.phoenixproject.data.repository.CycleConflictDraft
import com.devil.phoenixproject.data.repository.ExerciseRepository
import com.devil.phoenixproject.data.repository.ProfileExerciseBaselineRepository
import com.devil.phoenixproject.data.repository.ProfileExerciseBaselineUpdate
import com.devil.phoenixproject.data.repository.TrainingCycleRepository
import com.devil.phoenixproject.data.repository.WorkoutRepository
import com.devil.phoenixproject.domain.model.CycleOneRepMaxNormalization
import com.devil.phoenixproject.domain.model.CycleProgress
import com.devil.phoenixproject.domain.model.CycleTemplate
import com.devil.phoenixproject.domain.model.Exercise
import com.devil.phoenixproject.domain.model.MissingFiveThreeOneTrainingMax
import com.devil.phoenixproject.domain.model.Routine
import com.devil.phoenixproject.domain.model.TrainingCycle
import com.devil.phoenixproject.domain.model.missingFiveThreeOneTrainingMaxes
import com.devil.phoenixproject.domain.model.normalizeCycleOneRepMaxInputs
import com.devil.phoenixproject.domain.model.oneRepMaxInputPrefillKg
import com.devil.phoenixproject.domain.usecase.TemplateConverter
import com.devil.phoenixproject.presentation.components.DestructiveConfirmDialog
import com.devil.phoenixproject.presentation.components.PhoenixScreenBackground
import com.devil.phoenixproject.presentation.components.cycle.CycleErrorDialog
import com.devil.phoenixproject.presentation.components.cycle.CycleWarningsDialog
import com.devil.phoenixproject.presentation.components.cycle.TemplatePreviewEditSheet
import com.devil.phoenixproject.presentation.components.cycle.TrainingCyclesEmpty
import com.devil.phoenixproject.presentation.components.cycle.TrainingCyclesList
import com.devil.phoenixproject.presentation.components.cycle.UnifiedCycleCreationSheet
import com.devil.phoenixproject.presentation.navigation.NavigationRoutes
import com.devil.phoenixproject.presentation.viewmodel.MainViewModel
import com.devil.phoenixproject.presentation.viewmodel.RoutineResumeEntryPoint
import com.devil.phoenixproject.util.CommandLimits
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import projectphoenix.shared.generated.resources.*
import projectphoenix.shared.generated.resources.Res

/** Stable exercise-library IDs keyed by template exercise name, for ID-first lookups. */
private fun CycleTemplate.exerciseIdsByName(): Map<String, String?> = days.flatMap { it.routine?.exercises ?: emptyList() }
    .associate { it.exerciseName to it.exerciseId }

/**
 * State machine for cycle creation flow
 */
private sealed class CycleCreationState {
    object Idle : CycleCreationState()

    /** Editable preview of the template's structure before creation (Phase 3, #620). */
    data class Previewing(val template: CycleTemplate) : CycleCreationState()
    data class OneRepMaxInput(val template: CycleTemplate) : CycleCreationState()
    data class ModeConfirmation(
        val template: CycleTemplate,
        val oneRepMaxValues: Map<String, Float>,
        val prWeightValues: Map<String, Float> = emptyMap(),
    ) : CycleCreationState()
    data class Creating(val template: CycleTemplate) : CycleCreationState()
}

internal class CycleCreationSubmissionGate {
    private var generation = 0L
    private var activeSubmissionToken: Long? = null

    fun begin(): Long? {
        if (activeSubmissionToken != null) return null
        generation += 1L
        activeSubmissionToken = generation
        return generation
    }

    fun finish(token: Long) {
        if (activeSubmissionToken == token) {
            activeSubmissionToken = null
        }
    }

    fun cancel() {
        generation += 1L
    }

    fun isCurrent(token: Long): Boolean = token == generation
}

/**
 * Training Cycles screen - view and manage rolling workout schedules.
 * Replaces the calendar-bound WeeklyPrograms with flexible Day 1, Day 2, etc.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrainingCyclesScreen(navController: NavController, viewModel: MainViewModel) {
    // Issue #1227: the active profile's custom-equipment overlay for the template sheet's picker.
    val customEquipmentOverlay by viewModel.customEquipmentOverlay.collectAsState()
    val cycleRepository: TrainingCycleRepository = koinInject()
    val exerciseRepository: ExerciseRepository = koinInject()
    val workoutRepository: WorkoutRepository = koinInject()
    val templateConverter: TemplateConverter = koinInject()
    val personalRecordRepository: com.devil.phoenixproject.data.repository.PersonalRecordRepository = koinInject()
    val baselineRepository: ProfileExerciseBaselineRepository = koinInject()
    val userProfileRepository: com.devil.phoenixproject.data.repository.UserProfileRepository = koinInject()
    val activeProfile by userProfileRepository.activeProfile.collectAsState()
    val profileId = activeProfile?.id ?: "default"
    val scope = rememberCoroutineScope()
    val routineResume = rememberRoutineResumeLauncher()
    val creationSubmissionGate = remember { CycleCreationSubmissionGate() }
    DisposableEffect(Unit) {
        onDispose { creationSubmissionGate.cancel() }
    }

    // User preferences for weight unit and increment
    val weightUnit by viewModel.weightUnit.collectAsState()
    val userPreferences by viewModel.userPreferences.collectAsState()

    // Collect cycles from repository
    val cycles by cycleRepository.getAllCycles(profileId).collectAsState(initial = emptyList())
    val activeCycle by cycleRepository.getActiveCycle(profileId).collectAsState(initial = null)
    val routines by viewModel.routines.collectAsState()

    // Issue #620: template-created cycle routines ("cycle_routine_" prefix) are intentionally
    // filtered out of viewModel.routines (Daily Routines list hygiene), so cycle cards could
    // never render their exercise lists. Fetch any cycle-referenced routine missing from the
    // StateFlow directly from the DB and merge for display.
    var cycleRoutines by remember { mutableStateOf<Map<String, Routine>>(emptyMap()) }
    LaunchedEffect(cycles, routines) {
        val knownIds = routines.mapTo(mutableSetOf()) { it.id }
        val missingIds = cycles.asSequence()
            .flatMap { it.days }
            .mapNotNull { it.routineId }
            .distinct()
            .filter { it !in knownIds }
            .toList()
        cycleRoutines = missingIds.mapNotNull { id ->
            workoutRepository.getRoutineById(id)?.let { id to it }
        }.toMap()
    }
    val allRoutines = remember(routines, cycleRoutines) { routines + cycleRoutines.values }

    // Carryover R-24: a 5/3/1 main lift with no baseline for the cycle's profile silently
    // misses its weekly training-max bump. Surface it on the active cycle and let the user set
    // it here, since a mid-cycle user never revisits the cycle-creation 1RM step.
    var missingTrainingMaxes by remember { mutableStateOf<List<MissingFiveThreeOneTrainingMax>>(emptyList()) }
    var trainingMaxRefresh by remember { mutableStateOf(0) }
    var trainingMaxRepair by remember { mutableStateOf<TrainingMaxRepair?>(null) }
    LaunchedEffect(activeCycle, allRoutines, trainingMaxRefresh) {
        val cycle = activeCycle
        missingTrainingMaxes = if (cycle == null) {
            emptyList()
        } else {
            val baselines = baselineRepository.getAllForProfile(cycle.profileId)
                .associate { it.exerciseId to it.oneRepMaxPerCableKg }
            missingFiveThreeOneTrainingMaxes(cycle, allRoutines) { exerciseId -> baselines[exerciseId] }
        }
    }

    // State
    val creationSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showCreationSheet by remember { mutableStateOf(false) }
    var showDeleteConfirmDialog by remember { mutableStateOf<TrainingCycle?>(null) }
    var cycleProgress by remember(profileId) { mutableStateOf<Map<String, CycleProgress>>(emptyMap()) }
    var creationState by remember { mutableStateOf<CycleCreationState>(CycleCreationState.Idle) }
    var showWarningDialog by remember { mutableStateOf<List<String>?>(null) }
    var showErrorDialog by remember { mutableStateOf<String?>(null) }
    var conflictDrafts by remember { mutableStateOf<List<CycleConflictDraft>>(emptyList()) }

    suspend fun refreshConflictDrafts() {
        conflictDrafts = cycleRepository.getCycleConflictDrafts(profileId)
    }

    LaunchedEffect(profileId, cycles) {
        refreshConflictDrafts()
    }

    // Snackbar for feedback
    val snackbarHostState = remember { SnackbarHostState() }

    // Cycle day completion feedback
    val completionEvent by viewModel.cycleDayCompletionEvent.collectAsState()
    LaunchedEffect(completionEvent) {
        completionEvent?.let { event ->
            val message = if (event.isRotationComplete) {
                when {
                    event.tmBumped -> getString(Res.string.cycles_deload_complete)
                    event.newWeekNumber != null -> getString(Res.string.cycles_rotation_complete_week, event.newWeekNumber)
                    else -> getString(Res.string.cycles_cycle_complete_rotation, event.rotationCount + 1)
                }
            } else {
                val dayLabel = event.dayName ?: getString(Res.string.cycles_day_numbered, event.dayNumber)
                getString(Res.string.cycles_day_completed, dayLabel)
            }
            snackbarHostState.showSnackbar(message)
            viewModel.clearCycleDayCompletionEvent()
        }
    }

    // Selected day for viewing different days in the active cycle
    var selectedDayNumber by remember(profileId, activeCycle?.id) { mutableStateOf<Int?>(null) }

    suspend fun loadProgressMap(cycleList: List<TrainingCycle>, activeCycleId: String?): Map<String, CycleProgress> {
        val progressMap = mutableMapOf<String, CycleProgress>()
        cycleList.forEach { cycle ->
            val progress = if (cycle.id == activeCycleId) {
                cycleRepository.applyActiveCycleAction(profileId, cycle.id, ActiveCycleAction.Refresh)
            } else {
                cycleRepository.getCycleProgress(cycle.id)
            }
            progress?.let { progressMap[cycle.id] = it }
        }
        return progressMap
    }

    // Keep selection stable while previewing, but reset it when cycle/day context changes.
    val activeCycleSnapshot = activeCycle
    val activeCurrentDay = cycleProgress[activeCycle?.id]?.currentDayNumber
    LaunchedEffect(activeCycleSnapshot?.id, activeCurrentDay) {
        if (activeCycleSnapshot == null || activeCurrentDay == null) {
            selectedDayNumber = null
            return@LaunchedEffect
        }

        val selectionIsValid = activeCycleSnapshot.days.any { it.dayNumber == selectedDayNumber }
        if (!selectionIsValid || selectedDayNumber == null) {
            selectedDayNumber = activeCurrentDay
        }
    }

    // Load and refresh progress while this screen is open.
    // This keeps manual actions responsive and allows date rollover to apply automatically.
    LaunchedEffect(profileId, cycles, activeCycle?.id) {
        while (true) {
            try {
                cycleProgress = loadProgressMap(cycles, activeCycle?.id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Logger.w("TrainingCycles") { "Progress refresh failed: ${e.message}" }
            }
            delay(60_000L)
        }
    }

    // Repair unassigned workout days (routine deleted/recreated) by matching day name to routine name.
    // Only applies to non-rest days with a missing routineId and a non-generic name.
    LaunchedEffect(cycles, routines) {
        if (routines.isEmpty()) return@LaunchedEffect
        cycles.forEach { cycle ->
            cycle.days
                .filter { day ->
                    !day.isRestDay &&
                        day.routineId == null &&
                        !day.name.isNullOrBlank() &&
                        !day.name.trim().matches(Regex("^Day\\s+\\d+$", RegexOption.IGNORE_CASE))
                }
                .forEach { day ->
                    val matches = routines.filter { it.name.equals(day.name, ignoreCase = true) }
                    if (matches.size == 1) {
                        val matchedRoutine = matches.first()
                        Logger.w { "Repairing cycle day ${day.id}: linking routine '${matchedRoutine.name}' (${matchedRoutine.id})" }
                        cycleRepository.updateCycleDay(day.copy(routineId = matchedRoutine.id))
                    }
                }
        }
    }

    // Set title
    val cyclesTitle = stringResource(Res.string.cycles_title)
    LaunchedEffect(cyclesTitle) {
        viewModel.updateTopBarTitle(cyclesTitle)
    }

    PhoenixScreenBackground {
        if (cycles.isEmpty()) {
            TrainingCyclesEmpty(onCreate = { showCreationSheet = true })
        } else {
            val activeCard = activeCycleSnapshot?.takeIf { it.profileId == profileId }
            val renderedProgress = activeCard?.let { cycleProgress[it.id] }
            fun applyAction(action: ActiveCycleAction) {
                val activeId = activeCard?.id ?: return
                scope.launch {
                    try {
                        val updated = cycleRepository.applyActiveCycleAction(profileId, activeId, action) ?: return@launch
                        cycleProgress = cycleProgress + (activeId to updated)
                        selectedDayNumber = updated.currentDayNumber
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Logger.w(e) { "Cycle action failed for $activeId" }
                        showErrorDialog = e.message ?: "Could not update cycle progress"
                    }
                }
            }
            TrainingCyclesList(
                cycles = cycles,
                activeCycleId = activeCycle?.id,
                activeCard = activeCard,
                cycleProgress = cycleProgress,
                routines = allRoutines,
                missingTrainingMaxes = missingTrainingMaxes,
                onSetTrainingMaxes = {
                    activeCycle?.let { cycle ->
                        val missing = missingTrainingMaxes
                        scope.launch {
                            trainingMaxRepair = TrainingMaxRepair(
                                profileId = cycle.profileId,
                                exerciseByName = missing.associate { lift ->
                                    lift.exerciseName to exerciseRepository.findByIdOrName(lift.exerciseId, lift.exerciseName)
                                },
                            )
                        }
                    }
                },
                selectedDayNumber = selectedDayNumber,
                onDaySelected = { dayNumber -> selectedDayNumber = dayNumber },
                onStartWorkout = { routineId, cycleId, dayNumber ->
                    routineId?.let { rid ->
                        val routine = allRoutines.find { it.id == rid } ?: return@let
                        routineResume.launchCycleRoutine(
                            routine = routine,
                            cycleId = cycleId,
                            dayNumber = dayNumber,
                        )
                    }
                },
                onAdvanceDay = {
                    renderedProgress?.let { applyAction(ActiveCycleAction.SkipRest(it.currentDayNumber)) }
                },
                onJumpToDay = { dayNumber ->
                    renderedProgress?.let {
                        applyAction(ActiveCycleAction.Jump(it.currentDayNumber, dayNumber))
                    }
                },
                onActivate = { cycle ->
                    scope.launch { cycleRepository.setActiveCycle(cycle.id, profileId) }
                },
                onDeactivate = {
                    scope.launch { cycleRepository.clearActiveCycle(profileId) }
                },
                onEdit = { cycleId ->
                    navController.navigate(NavigationRoutes.CycleEditor.createRoute(cycleId))
                },
                onDelete = { cycle -> showDeleteConfirmDialog = cycle },
                onCreate = { showCreationSheet = true },
            )
        }

        // Snackbar for cycle completion feedback
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding(),
        )
    }

    // Unified Cycle Creation Sheet
    if (showCreationSheet) {
        UnifiedCycleCreationSheet(
            sheetState = creationSheetState,
            onSelectTemplate = { template ->
                scope.launch {
                    creationSheetState.hide()
                    showCreationSheet = false
                    // Flow: editable preview → 1RM input (skippable) → mode confirmation
                    // → create. Live %-of-1RM resolution means new users never get 0kg.
                    creationState = CycleCreationState.Previewing(template)
                }
            },
            onCreateCustom = {
                scope.launch {
                    creationSheetState.hide()
                    showCreationSheet = false
                    navController.navigate(NavigationRoutes.CycleEditor.createRoute("new"))
                }
            },
            onDismiss = { showCreationSheet = false },
        )
    }

    trainingMaxRepair?.let { repair ->
        OneRepMaxInputScreen(
            mainLiftNames = repair.exerciseByName.keys.toList(),
            exerciseByName = repair.exerciseByName,
            weightUnit = weightUnit,
            kgToDisplay = viewModel::kgToDisplay,
            displayToKg = viewModel::displayToKg,
            onConfirm = { oneRepMaxValues ->
                scope.launch {
                    try {
                        when (
                            val normalization = normalizeCycleOneRepMaxInputs(
                                inputValues = oneRepMaxValues,
                                exercisesByName = repair.exerciseByName,
                            )
                        ) {
                            is CycleOneRepMaxNormalization.Invalid -> {
                                showErrorDialog = getString(
                                    Res.string.cycles_validation_failed,
                                    normalization.exerciseName,
                                )
                            }

                            is CycleOneRepMaxNormalization.Valid -> {
                                // Persisted baselines are per-cable kg, scoped to the cycle's profile.
                                baselineRepository.setBatch(
                                    profileId = repair.profileId,
                                    updates = normalization.values.values.map { normalizedValue ->
                                        ProfileExerciseBaselineUpdate(
                                            exerciseId = normalizedValue.exerciseId,
                                            oneRepMaxPerCableKg = normalizedValue.perCableKg,
                                        )
                                    },
                                    updatedAt = com.devil.phoenixproject.domain.model.currentTimeMillis(),
                                )
                                trainingMaxRepair = null
                                trainingMaxRefresh++
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (failure: Exception) {
                        showErrorDialog = getString(
                            Res.string.cycles_save_1rm_failed,
                            failure.message ?: getString(Res.string.cycles_unexpected_error),
                        )
                    }
                }
            },
            onCancel = { trainingMaxRepair = null },
        )
    }

    // OneRepMaxInputScreen
    when (val state = creationState) {
        is CycleCreationState.Previewing -> {
            TemplatePreviewEditSheet(
                template = state.template,
                exerciseRepository = exerciseRepository,
                customEquipmentOverlay = customEquipmentOverlay,
                onContinue = { editedTemplate ->
                    creationState = CycleCreationState.OneRepMaxInput(editedTemplate)
                },
                onCancel = {
                    creationSubmissionGate.cancel()
                    creationState = CycleCreationState.Idle
                },
            )
        }

        is CycleCreationState.OneRepMaxInput -> {
            // Extract exercise names from template - show all cable exercises (not just percentage-based)
            // This allows users to enter 1RM values for any exercise they want
            // Priority: percentage-based exercises first, then other cable exercises
            val percentageBasedExercises = state.template.days
                .flatMap { it.routine?.exercises ?: emptyList() }
                .filter { it.isPercentageBased }
                .map { it.exerciseName }
                .distinct()

            val otherCableExercises = state.template.days
                .flatMap { it.routine?.exercises ?: emptyList() }
                .filter { !it.isPercentageBased && it.suggestedMode != null } // Cable exercises only
                .map { it.exerciseName }
                .distinct()
                .filter { it !in percentageBasedExercises } // Avoid duplicates

            val mainLiftNames = percentageBasedExercises + otherCableExercises

            // Template exercises carry stable library IDs — prefer ID-based lookup over the
            // fragile name-only findByName (names can be edited; IDs are stable).
            val templateExerciseIds = state.template.exerciseIdsByName()

            // Load existing 1RM values - prioritize PR value over stored 1RM.
            // Also load PR weight values for showing PR indicators in ModeConfirmation.
            //
            // IMPORTANT: these are published as a single immutable snapshot when loading
            // completes — NOT a mutableStateMap populated in place. OneRepMaxInputScreen
            // seeds its text fields in remember(existingOneRepMaxValues, ...), which keys
            // on the map's identity; in-place mutation never re-seeds, leaving the prefill
            // blank and Continue disabled for returning users (#633 review, P2).
            var existingOneRepMaxValues by remember { mutableStateOf<Map<String, Float>?>(null) }
            var existingExercisesByName by remember { mutableStateOf<Map<String, Exercise?>>(emptyMap()) }
            var existingPrWeightValues by remember { mutableStateOf<Map<String, Float>>(emptyMap()) }
            LaunchedEffect(mainLiftNames, profileId) {
                val oneRepMaxValues = mutableMapOf<String, Float>()
                val exercisesByName = mutableMapOf<String, Exercise?>()
                val prWeights = mutableMapOf<String, Float>()
                mainLiftNames.forEach { exerciseName ->
                    val exercise = exerciseRepository.findByIdOrName(templateExerciseIds[exerciseName], exerciseName)
                    exercisesByName[exerciseName] = exercise
                    exercise?.let { exercise ->
                        val exerciseId = exercise.id ?: return@let

                        // First try to get the PR (best weight ever achieved)
                        val pr = personalRecordRepository.getBestWeightPR(exerciseId, profileId)
                        val prOneRepMax = pr?.oneRepMax

                        // Preserve the cycle-input precedence within the active profile.
                        val valueToUse = prOneRepMax?.takeIf { it > 0f }
                            ?: baselineRepository.get(profileId, exerciseId)
                                ?.oneRepMaxPerCableKg
                                ?.takeIf { it > 0f }

                        valueToUse?.let { oneRepMaxPerCableKg ->
                            // Persisted baselines are per-cable kg. The wizard's confirmed
                            // unified fields accept total load; all other metadata stays unchanged.
                            exercise.oneRepMaxInputPrefillKg(oneRepMaxPerCableKg)?.let { inputValue ->
                                oneRepMaxValues[exerciseName] = inputValue
                            }
                        }

                        // Store the actual PR weight for indicator display
                        pr?.weightPerCableKg?.takeIf { it > 0f }?.let { weight ->
                            prWeights[exerciseName] = weight
                        }
                    }
                }
                existingExercisesByName = exercisesByName.toMap()
                existingPrWeightValues = prWeights.toMap()
                existingOneRepMaxValues = oneRepMaxValues.toMap()
            }

            val loadedOneRepMaxValues = existingOneRepMaxValues
            val loadedExercisesByName = existingExercisesByName
            if (loadedOneRepMaxValues == null) {
                // Local DB lookups — resolves within a frame or two. Gating avoids
                // composing the form before the prefill snapshot exists.
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator()
                }
            } else {
                OneRepMaxInputScreen(
                    mainLiftNames = mainLiftNames,
                    exerciseByName = loadedExercisesByName,
                    existingOneRepMaxValues = loadedOneRepMaxValues,
                    weightUnit = weightUnit,
                    kgToDisplay = viewModel::kgToDisplay,
                    displayToKg = viewModel::displayToKg,
                    onConfirm = { oneRepMaxValues ->
                        val submissionToken = creationSubmissionGate.begin() ?: return@OneRepMaxInputScreen
                        scope.launch {
                            try {
                                val exercisesByName = oneRepMaxValues
                                    .filterValues { it > 0f }
                                    .keys
                                    .associateWith { exerciseName ->
                                        exerciseRepository.findByIdOrName(
                                            templateExerciseIds[exerciseName],
                                            exerciseName,
                                        )
                                    }
                                when (
                                    val normalization = normalizeCycleOneRepMaxInputs(
                                        inputValues = oneRepMaxValues,
                                        exercisesByName = exercisesByName,
                                    )
                                ) {
                                    is CycleOneRepMaxNormalization.Invalid -> {
                                        // Keep the user on the input page and reject the entire
                                        // submission rather than persisting a partial baseline map.
                                        if (creationSubmissionGate.isCurrent(submissionToken)) {
                                            showErrorDialog = getString(
                                                Res.string.cycles_validation_failed,
                                                normalization.exerciseName,
                                            )
                                        }
                                    }

                                    is CycleOneRepMaxNormalization.Valid -> {
                                        if (!creationSubmissionGate.isCurrent(submissionToken)) return@launch
                                        baselineRepository.setBatch(
                                            profileId = profileId,
                                            updates = normalization.values.values.map { normalizedValue ->
                                                ProfileExerciseBaselineUpdate(
                                                    exerciseId = normalizedValue.exerciseId,
                                                    oneRepMaxPerCableKg = normalizedValue.perCableKg,
                                                )
                                            },
                                            updatedAt = com.devil.phoenixproject.domain.model.currentTimeMillis(),
                                        )
                                        if (!creationSubmissionGate.isCurrent(submissionToken)) return@launch
                                        creationState = CycleCreationState.ModeConfirmation(
                                            template = state.template,
                                            oneRepMaxValues = normalization.values.mapValues { it.value.perCableKg },
                                            prWeightValues = existingPrWeightValues,
                                        )
                                    }
                                }
                            } catch (_: CancellationException) {
                                // Cancellation is a user action, not a creation failure.
                                return@launch
                            } catch (failure: Exception) {
                                if (creationSubmissionGate.isCurrent(submissionToken)) {
                                    showErrorDialog = getString(
                                        Res.string.cycles_save_1rm_failed,
                                        failure.message ?: getString(Res.string.cycles_unexpected_error),
                                    )
                                }
                            }
                            finally {
                                creationSubmissionGate.finish(submissionToken)
                            }
                        }
                    },
                    onCancel = {
                        creationSubmissionGate.cancel()
                        creationState = CycleCreationState.Idle
                    },
                )
            }
        }

        is CycleCreationState.ModeConfirmation -> {
            ModeConfirmationScreen(
                template = state.template,
                oneRepMaxValues = state.oneRepMaxValues,
                prWeightValues = state.prWeightValues,
                weightUnit = weightUnit,
                kgToDisplay = viewModel::kgToDisplay,
                weightStepKg = userPreferences.effectiveWeightIncrementKg,
                planningMaxWeightPerCableKg = CommandLimits.planningMaxWeightPerCableKg(
                    userPreferences.lastConnectedModel,
                ),
                onConfirm = { exerciseConfigs ->
                    creationState = CycleCreationState.Creating(state.template)
                    scope.launch {
                        try {
                            // 1. Convert template using TemplateConverter (with user's exercise configs).
                            // Baselines were persisted once when the 1RM input step was confirmed.
                            // Issue #364 fix: Pass profileId so cycle and routines are owned by the active profile
                            val conversionResult = templateConverter.convert(
                                template = state.template,
                                exerciseConfigs = exerciseConfigs,
                                profileId = profileId,
                            )

                            // 2. Save routines FIRST (CycleDay has FK to Routine)
                            // CRITICAL: Must await each save - workoutRepository.saveRoutine is suspend
                            // Using viewModel.saveRoutine() was fire-and-forget (launched coroutine without await)
                            conversionResult.routines.forEach { routine ->
                                // Save routine with active profile's ownership (Issue #364)
                                workoutRepository.saveRoutine(routine.copy(profileId = profileId))
                            }

                            // 3. Save cycle via TrainingCycleRepository (routines now guaranteed to exist)
                            cycleRepository.saveCycle(conversionResult.cycle)

                            // 4. Show warnings if any exercises weren't found
                            if (conversionResult.warnings.isNotEmpty()) {
                                Logger.w { "Some exercises not found: ${conversionResult.warnings}" }
                                showWarningDialog = conversionResult.warnings
                            }

                            // 5. Navigate back or reset state
                            creationState = CycleCreationState.Idle
                            Logger.d { "Successfully created cycle: ${state.template.name}" }
                        } catch (_: CancellationException) {
                            return@launch
                        } catch (e: Exception) {
                            Logger.e(e) { "Failed to create cycle from template" }
                            creationState = CycleCreationState.Idle
                            showErrorDialog = getString(
                                Res.string.cycles_create_failed,
                                e.message ?: getString(Res.string.cycles_unexpected_error),
                            )
                        }
                    }
                },
                onCancel = {
                    creationSubmissionGate.cancel()
                    creationState = CycleCreationState.Idle
                },
            )
        }

        else -> {
            // Idle or Creating state - don't show anything
        }
    }

    // Delete Confirmation Dialog
    showDeleteConfirmDialog?.let { cycle ->
        DestructiveConfirmDialog(
            title = stringResource(Res.string.delete_cycle_title),
            message = stringResource(Res.string.delete_cycle_message, cycle.name),
            confirmText = stringResource(Res.string.action_delete),
            onConfirm = {
                scope.launch {
                    cycleRepository.deleteCycle(cycle.id)
                    showDeleteConfirmDialog = null
                }
            },
            onDismiss = { showDeleteConfirmDialog = null },
        )
    }

    conflictDrafts.firstOrNull()?.let { draft ->
        AlertDialog(
            onDismissRequest = {},
            icon = {
                Icon(
                    Icons.Default.Warning,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.tertiary,
                )
            },
            title = { Text(stringResource(Res.string.cycles_conflict_title)) },
            text = {
                Text(stringResource(Res.string.cycles_conflict_message, draft.cycle.name))
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        scope.launch {
                            cycleRepository.saveCycleDraftAsCopy(draft.id)
                            refreshConflictDrafts()
                        }
                    },
                ) {
                    Text(stringResource(Res.string.cycles_save_local_copy))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        scope.launch {
                            cycleRepository.keepServerCycle(draft.id)
                            refreshConflictDrafts()
                        }
                    },
                ) {
                    Text(stringResource(Res.string.cycles_keep_server_version))
                }
            },
        )
    }

    // Warning Dialog - shows when some exercises weren't found
    showWarningDialog?.let { warnings ->
        CycleWarningsDialog(warnings, onDismiss = { showWarningDialog = null })
    }

    // Error Dialog - shows validation and cycle-creation failures
    showErrorDialog?.let { errorMessage ->
        CycleErrorDialog(errorMessage, onDismiss = { showErrorDialog = null })
    }

    // Cycle day resumes into the active workout or set-ready screen and reports failures here.
    RoutineResumeDialogHost(
        launcher = routineResume,
        viewModel = viewModel,
        entryPoint = RoutineResumeEntryPoint.TRAINING_CYCLES,
        onNavigateActiveWorkout = {
            navController.navigate(NavigationRoutes.ActiveWorkout.route)
        },
        onNavigateSetReady = {
            navController.navigate(NavigationRoutes.SetReady.route)
        },
        onConnectionFailed = { snackbarHostState.showSnackbar(getString(Res.string.cycles_connection_failed_message)) },
        onWorkoutLoadFailed = { snackbarHostState.showSnackbar(getString(Res.string.cycles_missing_routine_message)) },
    )
}

/** Mid-cycle training-max input (carryover R-24): lifts with no baseline for [profileId]. */
private data class TrainingMaxRepair(
    val profileId: String,
    val exerciseByName: Map<String, Exercise?>,
)
