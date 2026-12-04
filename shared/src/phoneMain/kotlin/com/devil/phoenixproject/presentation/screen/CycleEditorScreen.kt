package com.devil.phoenixproject.presentation.screen

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import co.touchlab.kermit.Logger
import com.devil.phoenixproject.domain.model.*
import com.devil.phoenixproject.presentation.components.BackHandler
import com.devil.phoenixproject.presentation.components.DestructiveConfirmDialog
import com.devil.phoenixproject.presentation.components.PhoenixScreenBackground
import com.devil.phoenixproject.presentation.components.cycle.AddDaySheet
import com.devil.phoenixproject.presentation.components.cycle.CycleEditorContent
import com.devil.phoenixproject.presentation.components.cycle.ProgressionSettingsSheet
import com.devil.phoenixproject.presentation.navigation.NavigationRoutes
import com.devil.phoenixproject.presentation.viewmodel.CycleEditorViewModel
import com.devil.phoenixproject.presentation.viewmodel.MainViewModel
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import projectphoenix.shared.generated.resources.*
import projectphoenix.shared.generated.resources.Res

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CycleEditorScreen(
    cycleId: String,
    navController: androidx.navigation.NavController,
    viewModel: MainViewModel,
    routines: List<Routine>,
    cycleEditorViewModel: CycleEditorViewModel = koinViewModel(),
) {
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    // Collect ViewModel state
    val uiState by cycleEditorViewModel.uiState.collectAsState()

    // Publish the live cycle name. A blank name clears the title so the shell
    // falls back to "Training Cycle".
    LaunchedEffect(uiState.cycleName) {
        viewModel.updateTopBarTitle(uiState.cycleName)
    }

    // Initialize ViewModel with cycle data
    LaunchedEffect(cycleId) {
        cycleEditorViewModel.initialize(cycleId)
    }

    // Dirty-state snapshot vars (content-only: cycleName + description + items + progression).
    // UI-only fields (showAddDaySheet, showProgressionSheet, editingItemIndex, recentRoutineIds,
    // currentRotation, isLoading, isSaving, saveError, lastDeletedItem) are intentionally excluded.
    var snapshotCycleName by remember { mutableStateOf("") }
    var snapshotDescription by remember { mutableStateOf("") }
    var snapshotItems by remember { mutableStateOf<List<CycleItem>>(emptyList()) }
    var snapshotProgression by remember { mutableStateOf<CycleProgression?>(null) }
    var hasSnapshot by remember { mutableStateOf(false) }

    // Discard-changes dialog state (back-navigation guard)
    var showDiscardDialog by remember { mutableStateOf(false) }

    // Capture post-load snapshot so existing cycles open clean. isLoading transitions false→false
    // only once, so hasSnapshot gate prevents re-capture during recompositions.
    LaunchedEffect(uiState.isLoading) {
        if (!uiState.isLoading && !hasSnapshot) {
            snapshotCycleName = uiState.cycleName
            snapshotDescription = uiState.description
            snapshotItems = uiState.items
            snapshotProgression = uiState.progression
            hasSnapshot = true
        }
    }

    // isDirty: true only after snapshot is taken and any content field diverges from snapshot.
    val isDirty = hasSnapshot && (
        uiState.cycleName != snapshotCycleName ||
        uiState.description != snapshotDescription ||
        uiState.items != snapshotItems ||
        uiState.progression != snapshotProgression
    )

    // Back-navigation guard: intercept back only when there are unsaved changes.
    BackHandler(enabled = isDirty) { showDiscardDialog = true }

    // Save function using ViewModel
    fun saveCycle() {
        Logger.d { "CycleEditor: Preview button clicked, starting save..." }
        scope.launch {
            val savedId = cycleEditorViewModel.saveCycle()
            if (savedId != null) {
                // Pop CycleEditor from backstack so back from Preview goes to TrainingCycles
                navController.navigate(NavigationRoutes.CycleReview.createRoute(savedId)) {
                    popUpTo(NavigationRoutes.TrainingCycles.route) { inclusive = false }
                }
            } else {
                // Read error directly from ViewModel (composed state may not have updated yet)
                cycleEditorViewModel.uiState.value.saveError?.let {
                    snackbarHostState.showSnackbar(getString(Res.string.cycle_editor_save_failed, it))
                }
            }
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets.navigationBars,
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        PhoenixScreenBackground {
            CycleEditorContent(
                name = uiState.cycleName,
                onNameChange = { cycleEditorViewModel.updateCycleName(it) },
                description = uiState.description,
                onDescriptionChange = { cycleEditorViewModel.updateDescription(it) },
                canPreview = uiState.cycleName.isNotBlank() && uiState.items.isNotEmpty() && !uiState.isSaving,
                onPreview = { saveCycle() },
                onProgressionSettings = { cycleEditorViewModel.showProgressionSheet(true) },
                items = uiState.items,
                onDelete = { index ->
                    cycleEditorViewModel.deleteItem(index)
                    scope.launch {
                        val result = snackbarHostState.showSnackbar(
                            message = getString(Res.string.cycle_editor_day_removed),
                            actionLabel = getString(Res.string.cycle_editor_undo),
                            duration = SnackbarDuration.Short,
                        )
                        if (result == SnackbarResult.ActionPerformed) {
                            cycleEditorViewModel.undoDelete()
                        } else {
                            cycleEditorViewModel.clearLastDeleted()
                        }
                    }
                },
                onDuplicate = { cycleEditorViewModel.duplicateItem(it) },
                onTap = { cycleEditorViewModel.setEditingItemIndex(it) },
                onMove = { from, to -> cycleEditorViewModel.reorderItems(from, to) },
                onAddWorkout = { cycleEditorViewModel.showAddDaySheet(true) },
                onAddRest = { cycleEditorViewModel.addRestDay() },
                modifier = Modifier.padding(padding),
            )
        }
    }

    // Add Day Sheet
    if (uiState.showAddDaySheet) {
        AddDaySheet(
            routines = routines,
            recentRoutineIds = uiState.recentRoutineIds,
            onSelectRoutine = { routine ->
                cycleEditorViewModel.addWorkoutDay(routine)
            },
            onAddRestDay = { cycleEditorViewModel.addRestDay() },
            onDismiss = { cycleEditorViewModel.showAddDaySheet(false) },
        )
    }

    // Progression Settings Sheet
    if (uiState.showProgressionSheet) {
        uiState.progression?.let { prog ->
            ProgressionSettingsSheet(
                progression = prog,
                currentRotation = uiState.currentRotation,
                onSave = { newProgression ->
                    cycleEditorViewModel.updateProgression(newProgression)
                },
                onDismiss = { cycleEditorViewModel.showProgressionSheet(false) },
            )
        }
    }

    // Discard Changes Dialog (back-navigation guard)
    // onConfirm: navigate back without saving. onDismiss: stay in the editor.
    if (showDiscardDialog) {
        DestructiveConfirmDialog(
            title = stringResource(Res.string.discard_changes_title),
            message = stringResource(Res.string.discard_changes_message),
            confirmText = stringResource(Res.string.action_discard),
            onConfirm = {
                showDiscardDialog = false
                navController.popBackStack()
            },
            onDismiss = { showDiscardDialog = false },
        )
    }

    // Edit sheet - for workout days: change routine; for rest days: convert to workout
    uiState.editingItemIndex?.let { index ->
        val item = uiState.items.getOrNull(index)
        when (item) {
            is CycleItem.Workout -> {
                AddDaySheet(
                    routines = routines,
                    recentRoutineIds = uiState.recentRoutineIds,
                    onSelectRoutine = { routine ->
                        cycleEditorViewModel.changeRoutine(index, routine)
                    },
                    onAddRestDay = {
                        // Convert workout to rest day
                        cycleEditorViewModel.convertToRest(index)
                        cycleEditorViewModel.setEditingItemIndex(null)
                    },
                    onDismiss = { cycleEditorViewModel.setEditingItemIndex(null) },
                    // Post-creation customization (#620): edit this day's routine
                    // exercises in the routine editor. Loads by ID from the DB, so
                    // template-created "cycle_routine_" routines work too.
                    onEditExercises = {
                        cycleEditorViewModel.setEditingItemIndex(null)
                        navController.navigate(
                            NavigationRoutes.RoutineEditor.createRoute(item.routineId),
                        )
                    },
                )
            }

            is CycleItem.Rest -> {
                AddDaySheet(
                    routines = routines,
                    recentRoutineIds = uiState.recentRoutineIds,
                    onSelectRoutine = { routine ->
                        // Convert rest day to workout
                        cycleEditorViewModel.convertToWorkout(index, routine)
                    },
                    onAddRestDay = { /* Already a rest day */ },
                    onDismiss = { cycleEditorViewModel.setEditingItemIndex(null) },
                )
            }

            else -> {
                cycleEditorViewModel.setEditingItemIndex(null)
            }
        }
    }
}
