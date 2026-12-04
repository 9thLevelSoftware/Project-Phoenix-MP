package com.devil.phoenixproject.presentation.screen

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateSetOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.unit.dp
import com.devil.phoenixproject.data.repository.ExerciseRepository
import com.devil.phoenixproject.data.repository.PersonalRecordRepository
import com.devil.phoenixproject.domain.model.Routine
import com.devil.phoenixproject.domain.model.RoutineExercise
import com.devil.phoenixproject.domain.model.RoutineItem
import com.devil.phoenixproject.domain.model.Superset
import com.devil.phoenixproject.domain.model.SupersetColors
import com.devil.phoenixproject.domain.model.WeightUnit
import com.devil.phoenixproject.domain.model.generateSupersetId
import com.devil.phoenixproject.domain.model.generateUUID
import com.devil.phoenixproject.domain.model.normalizeRoutine
import com.devil.phoenixproject.domain.model.reorderExercisesInSuperset
import com.devil.phoenixproject.domain.model.reorderRoutineItems
import com.devil.phoenixproject.presentation.components.BackHandler
import com.devil.phoenixproject.presentation.components.BulkWeightAdjustDialog
import com.devil.phoenixproject.presentation.components.DestructiveConfirmDialog
import com.devil.phoenixproject.presentation.components.EditorDragHandle
import com.devil.phoenixproject.presentation.components.ExercisePickerDialog
import com.devil.phoenixproject.presentation.components.ExerciseRowInSuperset
import com.devil.phoenixproject.presentation.components.ExerciseRowWithConnector
import com.devil.phoenixproject.presentation.components.PhoenixScreenBackground
import com.devil.phoenixproject.presentation.components.PhoenixScreenDefaults
import com.devil.phoenixproject.presentation.components.RenameSupersetDialog
import com.devil.phoenixproject.presentation.components.RestTimePickerDialog
import com.devil.phoenixproject.presentation.components.RoutineEditorEmptyPrompt
import com.devil.phoenixproject.presentation.components.RoutineEditorNameRow
import com.devil.phoenixproject.presentation.components.RoutineEditorSelectionHeader
import com.devil.phoenixproject.presentation.components.SelectionActionBar
import com.devil.phoenixproject.presentation.components.SupersetColorDialog
import com.devil.phoenixproject.presentation.components.SupersetContainer
import com.devil.phoenixproject.presentation.components.SupersetHeader
import com.devil.phoenixproject.presentation.components.SupersetPickerDialog
import com.devil.phoenixproject.presentation.components.routineEditorAddExercise
import com.devil.phoenixproject.presentation.routine.buildDefaultRoutineExerciseForEditor
import com.devil.phoenixproject.presentation.util.ResponsiveDimensions
import com.devil.phoenixproject.util.CommandLimits
import com.devil.phoenixproject.util.UnitConverter
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import projectphoenix.shared.generated.resources.*
import projectphoenix.shared.generated.resources.Res
import projectphoenix.shared.generated.resources.action_delete
import projectphoenix.shared.generated.resources.action_discard
import projectphoenix.shared.generated.resources.action_edit
import projectphoenix.shared.generated.resources.action_save
import projectphoenix.shared.generated.resources.cannot_be_undone
import projectphoenix.shared.generated.resources.delete_all
import projectphoenix.shared.generated.resources.delete_selected_exercises
import projectphoenix.shared.generated.resources.delete_superset_message
import projectphoenix.shared.generated.resources.delete_superset_title
import projectphoenix.shared.generated.resources.discard_changes_message
import projectphoenix.shared.generated.resources.discard_changes_title
import sh.calvin.reorderable.ReorderableColumn
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

// Pending leave-gate discard decision (#1242): confirm leaves forward, cancel stays.
private data class LeaveGateRequest(
    val onConfirmed: () -> Unit,
    val onCancelled: () -> Unit,
)

// State holder for the editor
private data class RoutineEditorState(
    val routineName: String = "",
    val routine: Routine? = null,
    val collapsedSupersets: Set<String> = emptySet(), // Collapsed superset IDs
    val showAddMenu: Boolean = false,
) {
    val items: List<RoutineItem> get() = routine?.getItems() ?: emptyList()
    val exercises: List<RoutineExercise> get() = routine?.exercises ?: emptyList()
    val supersets: List<Superset> get() = routine?.supersets ?: emptyList()
}

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun RoutineEditorScreen(
    routineId: String, // "new" or actual ID
    navController: androidx.navigation.NavController,
    viewModel: com.devil.phoenixproject.presentation.viewmodel.MainViewModel,
    exerciseRepository: ExerciseRepository,
    weightUnit: WeightUnit,
    kgToDisplay: (Float, WeightUnit) -> Float,
    displayToKg: (Float, WeightUnit) -> Float,
    enableVideoPlayback: Boolean,
) {
    // Issue #266/#410: Get user preferences for weight increment
    val userPreferences by viewModel.userPreferences.collectAsState()
    val rackItems by viewModel.rackItems.collectAsState()
    val activeProfileId by viewModel.activeProfileId.collectAsState()
    val customEquipmentOverlay by viewModel.customEquipmentOverlay.collectAsState()
    val completedExerciseIdsState by viewModel.completedExerciseIdsState.collectAsState()
    val pickerCompletedExerciseIds = completedExerciseIdsState.ids.takeIf {
        completedExerciseIdsState.profileId == activeProfileId
    } ?: emptySet()
    val pickerCompletedExerciseIdsLoading =
        completedExerciseIdsState.isLoading || completedExerciseIdsState.profileId != activeProfileId

    // 1. Initialize State
    var state by remember { mutableStateOf(RoutineEditorState()) }
    var showExercisePicker by remember { mutableStateOf(false) }
    var hasInitialized by remember { mutableStateOf(false) }

    // Exercise configuration state - holds exercise being configured (new or edit)
    var exerciseToConfig by remember { mutableStateOf<RoutineExercise?>(null) }
    var isNewExercise by remember { mutableStateOf(false) } // true = adding new, false = editing existing
    var editingIndex by remember { mutableStateOf<Int?>(null) } // index when editing existing

    // Menu state for the exercise context menu
    var exerciseMenuFor by remember { mutableStateOf<String?>(null) } // exercise ID showing menu

    // Selection mode state (for superset creation/management)
    var selectionMode by remember { mutableStateOf(false) }
    val selectedExerciseIds = remember { mutableStateSetOf<String>() }

    // Helper to clear selection
    fun clearSelection() {
        selectedExerciseIds.clear()
        selectionMode = false
    }

    // Helper to check if any selected exercises are in supersets
    fun anySelectedInSuperset(): Boolean = state.exercises.any { it.id in selectedExerciseIds && it.supersetId != null }

    // Dialog state for superset editing
    var supersetToRename by remember { mutableStateOf<Superset?>(null) }
    var supersetToChangeColor by remember { mutableStateOf<Superset?>(null) }
    var supersetToEditRest by remember { mutableStateOf<Superset?>(null) }
    var supersetToDelete by remember { mutableStateOf<Superset?>(null) } // Delete All confirmation

    // Selection mode dialogs
    var showBatchDeleteDialog by remember { mutableStateOf(false) }
    var showSupersetPickerDialog by remember { mutableStateOf(false) }

    // Bulk weight adjust state
    var showBulkAdjust by remember { mutableStateOf(false) }
    // When null, targets all exercises; when set, targets only those exercises
    var bulkAdjustExerciseIds by remember { mutableStateOf<Set<String>?>(null) }

    // Dirty-state snapshot vars (content-only: routineName + exercises + supersets)
    // UI-only fields (collapsedSupersets, showAddMenu) are intentionally excluded.
    var snapshotName by remember { mutableStateOf("") }
    var snapshotExercises by remember { mutableStateOf<List<RoutineExercise>>(emptyList()) }
    var snapshotSupersets by remember { mutableStateOf<List<Superset>>(emptyList()) }
    var hasSnapshot by remember { mutableStateOf(false) }

    // Discard-changes dialog state (back-navigation guard)
    var showDiscardDialog by remember { mutableStateOf(false) }

    // Superset being edited (for add exercise flow)
    var supersetForAddExercise by remember { mutableStateOf<Superset?>(null) }

    // Get PersonalRecordRepository for the bottom sheet
    val personalRecordRepository: PersonalRecordRepository = koinInject()

    // Clear topbar title to allow dynamic title from EnhancedMainScreen
    LaunchedEffect(Unit) {
        viewModel.updateTopBarTitle("")
    }

    // Load routine if editing
    LaunchedEffect(routineId) {
        if (!hasInitialized && routineId != "new") {
            val existing = viewModel.getRoutineById(routineId)
            if (existing != null) {
                state = state.copy(
                    routineName = existing.name,
                    routine = existing,
                )
            }
            hasInitialized = true
        } else if (!hasInitialized) {
            val defaultName = getString(Res.string.routine_editor_new_routine)
            state = state.copy(
                routineName = defaultName,
                routine = Routine(id = "new", name = defaultName),
            )
            hasInitialized = true
        }
    }

    // Capture snapshot once initialization is complete (post-load), so existing routines
    // don't open dirty. The snapshot uses the state written by LaunchedEffect(routineId).
    LaunchedEffect(hasInitialized) {
        if (hasInitialized && !hasSnapshot) {
            snapshotName = state.routineName
            snapshotExercises = state.exercises
            snapshotSupersets = state.supersets
            hasSnapshot = true
        }
    }

    // isDirty: true only after snapshot is taken and any content field diverges from it.
    // Superset.exercises is always emptyList() in state (populated transiently in getItems()
    // only for display), so the Superset comparison is safe. Collapse UI uses
    // state.collapsedSupersets.
    val isDirty = hasSnapshot && (
        state.routineName != snapshotName ||
            state.exercises != snapshotExercises ||
            state.supersets != snapshotSupersets
        )
    val canSaveRoutine = state.exercises.isNotEmpty() && state.routineName.isNotBlank()

    // Leave gate (#1242): registered exactly while this editor is composed. The dirty check
    // reads live state through the delegates, so a later import always sees the current draft.
    // A gate discard request is a second, distinct confirm target: it navigates FORWARD and
    // never pops the back stack (the back path above still pops).
    var leaveGateRequest by remember { mutableStateOf<LeaveGateRequest?>(null) }
    DisposableEffect(routineId) {
        val editorRoutineId = routineId
        val registration = object : RoutineEditorLeaveRegistration {
            override val routineId: String = editorRoutineId

            override fun isDirty(): Boolean = hasSnapshot && (
                state.routineName != snapshotName ||
                    state.exercises != snapshotExercises ||
                    state.supersets != snapshotSupersets
                )

            override fun requestDiscard(onConfirmed: () -> Unit, onCancelled: () -> Unit) {
                leaveGateRequest = LeaveGateRequest(onConfirmed, onCancelled)
            }
        }
        RoutineEditorLeaveGate.register(registration)
        onDispose {
            leaveGateRequest = null
            RoutineEditorLeaveGate.unregister(registration)
        }
    }

    // Drag and Drop State
    val lazyListState = rememberLazyListState()

    // Helper: Update Routine (with optional preserveIntraSupersetOrder for intra-superset reorder)
    fun updateRoutine(
        preserveIntraSupersetOrder: Boolean = false,
        updateFn: (Routine) -> Routine,
    ) {
        state.routine?.let { current ->
            val updated = updateFn(current)
            state = state.copy(routine = normalizeRoutine(updated, preserveIntraSupersetOrder))
        }
    }

    // Helper: Update Exercises
    fun updateExercises(newList: List<RoutineExercise>) {
        updateRoutine { it.copy(exercises = newList) }
    }

    // Helper: Update Superset
    fun updateSuperset(supersetId: String, updateFn: (Superset) -> Superset) {
        updateRoutine { routine ->
            routine.copy(
                supersets = routine.supersets.map { if (it.id == supersetId) updateFn(it) else it },
            )
        }
    }

    // Helper: Delete Superset with all exercises
    fun deleteSupersetWithExercises(supersetId: String) {
        val routine = state.routine ?: return
        val updatedExercises = routine.exercises.filter { it.supersetId != supersetId }
        val updatedSupersets = routine.supersets.filter { it.id != supersetId }
        updateRoutine { it.copy(exercises = updatedExercises, supersets = updatedSupersets) }
    }

    // Helper: Create new superset with selected exercises
    fun createSupersetWithSelected() {
        val routine = state.routine ?: return
        val selectedExercises = state.exercises.filter { it.id in selectedExerciseIds }
        if (selectedExercises.size < 2) return

        val newSupersetId = generateSupersetId()
        val existingColors = routine.supersets.map { it.colorIndex }.toSet()
        val newColor = SupersetColors.next(existingColors)

        // Generate name like "Superset 1", "Superset 2", etc.
        val existingNumbers = routine.supersets
            .mapNotNull { s ->
                Regex("""Superset (\d+)""").find(s.name)?.groupValues?.get(1)?.toIntOrNull()
            }
        val nextNumber = (existingNumbers.maxOrNull() ?: 0) + 1
        val supersetName = "Superset $nextNumber"

        val newSuperset = Superset(
            id = newSupersetId,
            routineId = routine.id,
            name = supersetName,
            colorIndex = newColor,
            orderIndex = selectedExercises.minOf { it.orderIndex },
        )

        val updatedExercises = state.exercises.map { ex ->
            if (ex.id in selectedExerciseIds) {
                val orderInSuperset = selectedExercises.indexOf(ex)
                ex.copy(supersetId = newSupersetId, orderInSuperset = orderInSuperset)
            } else {
                ex
            }
        }

        updateRoutine {
            it.copy(
                exercises = updatedExercises,
                supersets = routine.supersets + newSuperset,
            )
        }
        clearSelection()
    }

    // Helper: Add selected exercises to existing superset
    fun addSelectedToSuperset(superset: Superset) {
        val selectedExercises = state.exercises.filter { it.id in selectedExerciseIds }
        val currentMaxOrder = state.exercises
            .filter { it.supersetId == superset.id }
            .maxOfOrNull { it.orderInSuperset } ?: -1

        val updatedExercises = state.exercises.map { ex ->
            if (ex.id in selectedExerciseIds) {
                val newOrder = currentMaxOrder + 1 + selectedExercises.indexOf(ex)
                ex.copy(supersetId = superset.id, orderInSuperset = newOrder)
            } else {
                ex
            }
        }

        updateExercises(updatedExercises)
        clearSelection()
    }

    // Reorderable state for drag-and-drop on routine items
    val reorderState = rememberReorderableLazyListState(lazyListState) { from, to ->
        val fromIndex = from.index
        val toIndex = to.index

        updateRoutine(preserveIntraSupersetOrder = true) {
            reorderRoutineItems(it, fromIndex, toIndex)
        }
    }

    // Back-navigation guard: intercept back only when there are unsaved changes.
    // When clean (isDirty == false), back falls through to the host default (navigateUp).
    BackHandler(enabled = isDirty) { showDiscardDialog = true }

    Scaffold(
        contentWindowInsets = WindowInsets.navigationBars,
    ) { padding ->
        val contentMaxWidth = ResponsiveDimensions.contentMaxWidth()
        val widthModifier = if (contentMaxWidth != null) {
            Modifier.widthIn(max = contentMaxWidth).fillMaxWidth()
        } else {
            Modifier.fillMaxWidth()
        }
        val saveAction: () -> Unit = {
            // F046: resolve the final routine id first, then rewrite
            // every child Superset.routineId to it. New routines are
            // edited under the draft id "new"; without this remap the
            // saved superset rows keep routineId = "new" and become
            // unreachable by the real routine id.
            val finalRoutineId = if (routineId == "new") generateUUID() else routineId
            val base = state.routine
            val routineToSave = if (base != null) {
                base.copy(
                    id = finalRoutineId,
                    name = state.routineName.trim(),
                    supersets = base.supersets.map { it.copy(routineId = finalRoutineId) },
                )
            } else {
                Routine(
                    id = finalRoutineId,
                    name = state.routineName.trim(),
                )
            }
            viewModel.saveRoutine(routineToSave)
            navController.popBackStack()
        }

        PhoenixScreenBackground(modifier = Modifier.padding(top = padding.calculateTopPadding())) {
            Column(
                modifier = widthModifier.fillMaxHeight(),
            ) {
                // Fixed above the list: drag reorder works on the list's own indices.
                if (selectionMode) {
                    RoutineEditorSelectionHeader(count = selectedExerciseIds.size, onCancel = { clearSelection() })
                } else {
                    RoutineEditorNameRow(
                        name = state.routineName,
                        onNameChange = { state = state.copy(routineName = it) },
                        canSave = canSaveRoutine,
                        onSave = saveAction,
                        canAdjustWeights = state.exercises.isNotEmpty(),
                        onAdjustAllWeights = {
                            bulkAdjustExerciseIds = null // null = target all exercises
                            showBulkAdjust = true
                        },
                    )
                }

            // Exercise list content
            Box(
                modifier = Modifier.weight(1f).fillMaxWidth(),
            ) {
                LazyColumn(
                    state = lazyListState,
                    contentPadding = PaddingValues(
                        start = PhoenixScreenDefaults.HorizontalPadding,
                        top = 4.dp,
                        end = PhoenixScreenDefaults.HorizontalPadding,
                        bottom = 24.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    val routineItems = state.routine?.getItems() ?: emptyList()

                    if (routineItems.isEmpty()) {
                        item { RoutineEditorEmptyPrompt() }
                    }

                    routineItems.forEach { routineItem ->
                        when (routineItem) {
                            is RoutineItem.SupersetItem -> {
                                val superset = routineItem.superset
                                item(key = "superset_${superset.id}") {
                                    ReorderableItem(
                                        state = reorderState,
                                        key = "superset_${superset.id}",
                                    ) { isDragging ->
                                        val elevation by animateDpAsState(if (isDragging) 8.dp else 0.dp)
                                        SupersetContainer(
                                            colorIndex = superset.colorIndex,
                                            modifier = Modifier.shadow(elevation, MaterialTheme.shapes.small),
                                            isDragging = isDragging,
                                        ) {
                                            // Header
                                            val copyName = stringResource(Res.string.routine_editor_copy_suffix, superset.name)
                                            SupersetHeader(
                                                superset = superset,
                                                onRename = { supersetToRename = superset },
                                                onChangeColor = { supersetToChangeColor = superset },
                                                onAddExercise = {
                                                    supersetForAddExercise = superset
                                                    showExercisePicker = true
                                                },
                                                onCopy = {
                                                    // Copy superset with all exercises
                                                    val newSupersetId = generateSupersetId()
                                                    val newSuperset = superset.copy(
                                                        id = newSupersetId,
                                                        name = copyName,
                                                    )
                                                    val copiedExercises = superset.exercises.map { ex ->
                                                        ex.copy(
                                                            id = generateUUID(),
                                                            supersetId = newSupersetId,
                                                        )
                                                    }
                                                    updateRoutine { routine ->
                                                        routine.copy(
                                                            supersets = routine.supersets + newSuperset,
                                                            exercises = routine.exercises + copiedExercises,
                                                        )
                                                    }
                                                },
                                                onDelete = { supersetToDelete = superset },
                                                showDragHandle = !selectionMode,
                                                dragModifier = if (selectionMode) {
                                                    Modifier
                                                } else {
                                                    Modifier.draggableHandle(
                                                        interactionSource = remember { MutableInteractionSource() },
                                                    )
                                                },
                                                onEditRestTime = { supersetToEditRest = superset },
                                            )

                                            // Exercises in superset (nested drag-and-drop reorder)
                                            val sortedExercises = superset.exercises.sortedBy { it.orderInSuperset }
                                            ReorderableColumn(
                                                list = sortedExercises,
                                                verticalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing),
                                                onSettle = { fromIndex, toIndex ->
                                                    val reordered = reorderExercisesInSuperset(
                                                        routine = state.routine ?: return@ReorderableColumn,
                                                        supersetId = superset.id,
                                                        fromIndex = fromIndex,
                                                        toIndex = toIndex,
                                                    )
                                                    updateRoutine(preserveIntraSupersetOrder = true) { reordered }
                                                },
                                            ) { index, exercise, innerIsDragging ->
                                                ReorderableItem {
                                                    val innerElevation by animateDpAsState(
                                                        if (innerIsDragging) 8.dp else 0.dp,
                                                    )
                                                    val handle: (@Composable () -> Unit)? =
                                                        if (!selectionMode && sortedExercises.size > 1) {
                                                            {
                                                                EditorDragHandle(
                                                                    description = stringResource(Res.string.routine_editor_reorder_exercise),
                                                                    modifier = Modifier.draggableHandle(),
                                                                )
                                                            }
                                                        } else {
                                                            null
                                                        }
                                                        ExerciseRowInSuperset(
                                                            exercise = exercise,
                                                            supersetRestSeconds = superset.restBetweenSeconds,
                                                            weightUnit = weightUnit,
                                                            kgToDisplay = kgToDisplay,
                                                            isSelectionMode = selectionMode,
                                                            isSelected = selectedExerciseIds.contains(exercise.id),
                                                            onRestClick = { supersetToEditRest = superset },
                                                            onClick = {
                                                                if (!selectionMode) {
                                                                    exerciseToConfig = exercise
                                                                    isNewExercise = false
                                                                    editingIndex = state.exercises.indexOf(exercise)
                                                                }
                                                            },
                                                            onLongPress = {
                                                                selectionMode = true
                                                                selectedExerciseIds.add(exercise.id)
                                                            },
                                                            onSelectionToggle = {
                                                                if (selectedExerciseIds.contains(exercise.id)) {
                                                                    selectedExerciseIds.remove(exercise.id)
                                                                    if (selectedExerciseIds.isEmpty()) selectionMode = false
                                                                } else {
                                                                    selectedExerciseIds.add(exercise.id)
                                                                }
                                                            },
                                                            dragHandle = handle,
                                                            modifier = Modifier.shadow(innerElevation, MaterialTheme.shapes.small),
                                                        )
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            is RoutineItem.Single -> {
                                val exercise = routineItem.exercise
                                item(key = exercise.id) {
                                    ReorderableItem(
                                        state = reorderState,
                                        key = exercise.id,
                                    ) { isDragging ->
                                        val elevation by animateDpAsState(if (isDragging) 8.dp else 0.dp)
                                        Box {
                                            ExerciseRowWithConnector(
                                                exercise = exercise,
                                                elevation = elevation,
                                                weightUnit = weightUnit,
                                                kgToDisplay = kgToDisplay,
                                                onClick = {
                                                    if (!selectionMode) {
                                                        exerciseToConfig = exercise
                                                        isNewExercise = false
                                                        editingIndex = state.exercises.indexOf(exercise)
                                                    }
                                                },
                                                onMenuClick = { exerciseMenuFor = exercise.id },
                                                dragModifier = if (selectionMode) {
                                                    Modifier
                                                } else {
                                                    Modifier.draggableHandle(
                                                        interactionSource = remember { MutableInteractionSource() },
                                                    )
                                                },
                                                isSelectionMode = selectionMode,
                                                isSelected = selectedExerciseIds.contains(exercise.id),
                                                onLongPress = {
                                                    selectionMode = true
                                                    selectedExerciseIds.add(exercise.id)
                                                },
                                                onSelectionToggle = {
                                                    if (selectedExerciseIds.contains(exercise.id)) {
                                                        selectedExerciseIds.remove(exercise.id)
                                                        if (selectedExerciseIds.isEmpty()) selectionMode = false
                                                    } else {
                                                        selectedExerciseIds.add(exercise.id)
                                                    }
                                                },
                                            )

                                            // Keep the dropdown menu for standalone exercises
                                            DropdownMenu(
                                                expanded = exerciseMenuFor == exercise.id,
                                                onDismissRequest = { exerciseMenuFor = null },
                                            ) {
                                                DropdownMenuItem(
                                                    text = { Text(stringResource(Res.string.action_edit)) },
                                                    onClick = {
                                                        exerciseToConfig = exercise
                                                        isNewExercise = false
                                                        editingIndex = state.exercises.indexOf(exercise)
                                                        exerciseMenuFor = null
                                                    },
                                                    leadingIcon = { Icon(Icons.Default.Edit, null) },
                                                )
                                                DropdownMenuItem(
                                                    text = {
                                                        Text(stringResource(Res.string.action_delete), color = MaterialTheme.colorScheme.error)
                                                    },
                                                    onClick = {
                                                        val remaining = state.exercises.filter { it.id != exercise.id }
                                                        updateExercises(remaining)
                                                        exerciseMenuFor = null
                                                    },
                                                    leadingIcon = {
                                                        Icon(Icons.Default.Delete, null, tint = MaterialTheme.colorScheme.error)
                                                    },
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Last and not reorderable, so item indices above it are unchanged.
                    routineEditorAddExercise(selectionMode) { showExercisePicker = true }
                }
            }

                // Selection mode action bar
                SelectionActionBar(
                    visible = selectionMode,
                    selectedCount = selectedExerciseIds.size,
                    canAddToSuperset = selectedExerciseIds.size >= 2,
                    canRemoveFromSuperset = anySelectedInSuperset(),
                    hasExistingSupersets = state.supersets.isNotEmpty(),
                    onCopy = {
                        // Copy all selected exercises with new IDs (not in supersets)
                        val selectedExercises = state.exercises.filter { it.id in selectedExerciseIds }
                        val copiedExercises = selectedExercises.map { ex ->
                            ex.copy(
                                id = generateUUID(),
                                supersetId = null,
                                orderInSuperset = 0,
                            )
                        }
                        updateExercises(state.exercises + copiedExercises)
                        clearSelection()
                    },
                    onDelete = { showBatchDeleteDialog = true },
                    onAddToSuperset = { showSupersetPickerDialog = true },
                    onBulkWeightAdjust = {
                        bulkAdjustExerciseIds = selectedExerciseIds.toSet()
                        showBulkAdjust = true
                    },
                    onRemoveFromSuperset = {
                        // Remove all selected exercises from their supersets
                        val updatedExercises = state.exercises.map { ex ->
                            if (ex.id in selectedExerciseIds && ex.supersetId != null) {
                                ex.copy(supersetId = null, orderInSuperset = 0)
                            } else {
                                ex
                            }
                        }
                        updateExercises(updatedExercises)

                        clearSelection()
                    },
                )
            }
        }
    }

    // Exercise Picker Dialog
    if (showExercisePicker) {
        ExercisePickerDialog(
            showDialog = true,
            customEquipmentOverlay = customEquipmentOverlay,
            onDismiss = {
                showExercisePicker = false
                supersetForAddExercise = null // Clear superset target on dismiss
            },
            onExerciseSelected = { selectedExercise ->
                val targetSuperset = supersetForAddExercise
                val newEx = buildDefaultRoutineExerciseForEditor(
                    id = generateUUID(),
                    selectedExercise = selectedExercise,
                    orderIndex = state.exercises.size,
                    userPreferences = userPreferences,
                    // If adding to a superset, set the superset reference.
                    supersetId = targetSuperset?.id,
                    orderInSuperset = targetSuperset?.let { ss ->
                        state.exercises.filter { it.supersetId == ss.id }.size
                    } ?: 0,
                )
                exerciseToConfig = newEx
                isNewExercise = true
                editingIndex = null
                showExercisePicker = false
                supersetForAddExercise = null // Clear after use
            },
            exerciseRepository = exerciseRepository,
            enableVideoPlayback = false,
            // Issue #1358 round-4 P1: attach follows the Exercise Demos preference
            // (already collected for ExerciseEditBottomSheet), decoupled from the
            // picker's list-thumbnail suppression above.
            enablePhotoAttach = enableVideoPlayback,
            enablePreviouslyCompletedFilter = true,
            completedExerciseIds = pickerCompletedExerciseIds,
            completedExerciseIdsLoading = pickerCompletedExerciseIdsLoading,
        )
    }

    // Exercise Configuration Bottom Sheet
    exerciseToConfig?.let { exercise ->
        val kgUnit = stringResource(Res.string.label_kg)
        val lbsUnit = stringResource(Res.string.label_lbs)
        ExerciseEditBottomSheet(
            exercise = exercise,
            weightUnit = weightUnit,
            enableVideoPlayback = enableVideoPlayback,
            kgToDisplay = kgToDisplay,
            displayToKg = displayToKg,
            exerciseRepository = exerciseRepository,
            personalRecordRepository = personalRecordRepository,
            formatWeight = { weight, unit ->
                val displayWeight = kgToDisplay(weight, unit)
                if (unit == WeightUnit.LB) {
                    "${UnitConverter.formatDecimal(displayWeight)} $lbsUnit"
                } else {
                    "${UnitConverter.formatDecimal(displayWeight)} $kgUnit"
                }
            },
            rackItems = rackItems,
            weightStepOverride = userPreferences.effectiveWeightIncrementKg, // Issue #266/#410
            planningMaxWeightPerCableKg = CommandLimits.planningMaxWeightPerCableKg(
                userPreferences.lastConnectedModel,
            ),
            onSave = { configuredExercise ->
                if (isNewExercise) {
                    updateExercises(state.exercises + configuredExercise)
                } else {
                    editingIndex?.let { index ->
                        val newList = state.exercises.toMutableList().apply { set(index, configuredExercise) }
                        updateExercises(newList)
                    }
                }
                exerciseToConfig = null
                isNewExercise = false
                editingIndex = null
            },
            onDismiss = {
                exerciseToConfig = null
                isNewExercise = false
                editingIndex = null
            },
            buttonText = stringResource(
                if (isNewExercise) Res.string.routine_editor_add_to_routine else Res.string.action_save,
            ),
        )
    }

    // Rename Superset Dialog
    supersetToRename?.let { superset ->
        var newName by remember(superset.id) { mutableStateOf(superset.name) }
        RenameSupersetDialog(
            name = newName,
            onNameChange = { newName = it },
            onConfirm = {
                updateSuperset(superset.id) { it.copy(name = newName) }
                supersetToRename = null
            },
            onDismiss = { supersetToRename = null },
        )
    }

    // Color Picker Dialog
    supersetToChangeColor?.let { superset ->
        SupersetColorDialog(
            selectedIndex = superset.colorIndex,
            onSelect = { index ->
                updateSuperset(superset.id) { it.copy(colorIndex = index) }
                supersetToChangeColor = null
            },
            onDismiss = { supersetToChangeColor = null },
        )
    }

    // Superset Rest Between Exercises Picker Dialog
    supersetToEditRest?.let { superset ->
        RestTimePickerDialog(
            currentRestSeconds = superset.restBetweenSeconds,
            onSelect = { seconds ->
                updateSuperset(superset.id) { it.copy(restBetweenSeconds = seconds) }
                supersetToEditRest = null
            },
            onDismiss = { supersetToEditRest = null },
        )
    }

    // Delete Superset Confirmation Dialog
    supersetToDelete?.let { superset ->
        DestructiveConfirmDialog(
            title = stringResource(Res.string.delete_superset_title),
            message = stringResource(Res.string.delete_superset_message, superset.name, superset.exerciseCount),
            confirmText = stringResource(Res.string.delete_all),
            onConfirm = {
                deleteSupersetWithExercises(superset.id)
                supersetToDelete = null
            },
            onDismiss = { supersetToDelete = null },
        )
    }

    // Superset Picker Dialog
    if (showSupersetPickerDialog) {
        val supersetsWithExercises = state.supersets.map { superset ->
            superset.copy(
                exercises = state.exercises
                    .filter { it.supersetId == superset.id }
                    .sortedBy { it.orderInSuperset },
            )
        }
        SupersetPickerDialog(
            existingSupersets = supersetsWithExercises,
            canCreateNew = selectedExerciseIds.size >= 2,
            onCreateNew = {
                createSupersetWithSelected()
                showSupersetPickerDialog = false
            },
            onSelectExisting = { superset ->
                addSelectedToSuperset(superset)
                showSupersetPickerDialog = false
            },
            onDismiss = { showSupersetPickerDialog = false },
        )
    }

    // Batch Delete Dialog
    if (showBatchDeleteDialog) {
        DestructiveConfirmDialog(
            title = stringResource(Res.string.delete_selected_exercises, selectedExerciseIds.size),
            message = stringResource(Res.string.cannot_be_undone),
            confirmText = stringResource(Res.string.action_delete),
            onConfirm = {
                val remaining = state.exercises.filter { it.id !in selectedExerciseIds }
                updateExercises(remaining)
                showBatchDeleteDialog = false
                clearSelection()
            },
            onDismiss = { showBatchDeleteDialog = false },
        )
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

    // Leave-gate discard dialog (#1242): the same copy as the back guard, but Confirm runs the
    // import's forward navigation (never popBackStack) and Cancel preserves the draft.
    leaveGateRequest?.let { request ->
        DestructiveConfirmDialog(
            title = stringResource(Res.string.discard_changes_title),
            message = stringResource(Res.string.discard_changes_message),
            confirmText = stringResource(Res.string.action_discard),
            onConfirm = {
                leaveGateRequest = null
                request.onConfirmed()
            },
            onDismiss = {
                leaveGateRequest = null
                request.onCancelled()
            },
        )
    }

    // Bulk Weight Adjust Dialog
    if (showBulkAdjust) {
        // Determine target exercises: selected only (if from selection bar) or all
        val targetExercises = if (bulkAdjustExerciseIds != null) {
            state.exercises.filter { it.id in bulkAdjustExerciseIds!! }
        } else {
            state.exercises
        }

        val kgUnit = stringResource(Res.string.label_kg)
        val lbsUnit = stringResource(Res.string.label_lbs)
        BulkWeightAdjustDialog(
            exercises = targetExercises,
            weightUnit = weightUnit,
            formatWeight = { weight, unit ->
                val displayWeight = kgToDisplay(weight, unit)
                if (unit == WeightUnit.LB) {
                    "${UnitConverter.formatDecimal(displayWeight)} $lbsUnit"
                } else {
                    "${UnitConverter.formatDecimal(displayWeight)} $kgUnit"
                }
            },
            onApply = { adjustedExercises ->
                // Build a map of adjusted exercises by ID for O(1) lookup
                val adjustedById = adjustedExercises.associateBy { it.id }
                // Replace only the targeted exercises in the full list
                val updatedExercises = state.exercises.map { ex ->
                    adjustedById[ex.id] ?: ex
                }
                updateExercises(updatedExercises)
                showBulkAdjust = false
                bulkAdjustExerciseIds = null
                // Clear selection if we came from selection mode
                if (selectionMode) clearSelection()
            },
            onDismiss = {
                showBulkAdjust = false
                bulkAdjustExerciseIds = null
            },
        )
    }
}
