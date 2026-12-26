package com.devil.phoenixproject.presentation.screen

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.DialogProperties
import androidx.navigation.NavController
import co.touchlab.kermit.Logger
import com.devil.phoenixproject.data.preferences.SingleExerciseDefaults
import com.devil.phoenixproject.data.repository.ExerciseRepository
import com.devil.phoenixproject.domain.model.EccentricLoad
import com.devil.phoenixproject.domain.model.EchoLevel
import com.devil.phoenixproject.domain.model.Exercise
import com.devil.phoenixproject.domain.model.ProgramMode
import com.devil.phoenixproject.domain.model.Routine
import com.devil.phoenixproject.domain.model.RoutineExercise
import com.devil.phoenixproject.domain.model.generateUUID
import com.devil.phoenixproject.presentation.components.CreateExerciseDialog
import com.devil.phoenixproject.presentation.components.ExerciseMediaSaveCoordinator
import com.devil.phoenixproject.presentation.components.ExercisePickerContent
import com.devil.phoenixproject.presentation.components.exercisepicker.ExerciseFilterPresentation
import com.devil.phoenixproject.presentation.components.LoadingIndicator
import com.devil.phoenixproject.presentation.components.LoadingIndicatorSize
import com.devil.phoenixproject.presentation.components.StartGateLabel
import com.devil.phoenixproject.presentation.components.WorkoutStartGateNotice
import com.devil.phoenixproject.presentation.components.exercisepicker.ExercisePickerFilterState
import com.devil.phoenixproject.presentation.components.exercisepicker.filterExercisePickerCandidates
import com.devil.phoenixproject.presentation.components.rekeyEquipmentSelection
import com.devil.phoenixproject.presentation.components.toStartGatePresentation
import com.devil.phoenixproject.presentation.manager.DefaultWorkoutSessionManager
import com.devil.phoenixproject.presentation.navigation.NavigationRoutes
import com.devil.phoenixproject.presentation.viewmodel.MainViewModel
import com.devil.phoenixproject.util.CommandLimits
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource
import projectphoenix.shared.generated.resources.Res
import projectphoenix.shared.generated.resources.media_cleanup_pending
import projectphoenix.shared.generated.resources.single_exercise_unavailable
import projectphoenix.shared.generated.resources.start_workout
import projectphoenix.shared.generated.resources.workout_teardown_finishing

/**
 * Single Exercise screen - allows user to pick and configure a single exercise
 * Full implementation with exercise picker and configuration bottom sheet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SingleExerciseScreen(
    navController: NavController,
    viewModel: MainViewModel,
    exerciseRepository: ExerciseRepository,
    initialExerciseId: String? = null,
    createDialogProperties: DialogProperties = DialogProperties(),
) {
    val weightUnit by viewModel.weightUnit.collectAsState()
    val enableVideoPlayback by viewModel.enableVideoPlayback.collectAsState()
    val userPreferences by viewModel.userPreferences.collectAsState()
    val rackItems by viewModel.rackItems.collectAsState()
    val activeProfileId by viewModel.activeProfileId.collectAsState()
    val customEquipmentOverlay by viewModel.customEquipmentOverlay.collectAsState()
    val completedExerciseIdsState by viewModel.completedExerciseIdsState.collectAsState()
    val machineTeardownState by viewModel.machineTeardownState.collectAsState()
    val pickerCompletedExerciseIds = completedExerciseIdsState.ids.takeIf {
        completedExerciseIdsState.profileId == activeProfileId
    } ?: emptySet()

    var exerciseToConfig by remember { mutableStateOf<RoutineExercise?>(null) }
    val startGate = machineTeardownState.toStartGatePresentation(
        requiresMachine = exerciseToConfig?.exercise?.isBodyweight != true,
    )
    val startButtonText = if (startGate.label == StartGateLabel.FINISHING_PREVIOUS_WORKOUT) {
        stringResource(Res.string.workout_teardown_finishing)
    } else {
        stringResource(Res.string.start_workout)
    }
    var isLoadingDefaults by remember { mutableStateOf(false) }
    var missingInitialExerciseMessage by remember { mutableStateOf<String?>(null) }
    var initialExerciseHandled by remember(initialExerciseId) { mutableStateOf(false) }
    var loadingRequestId by remember { mutableStateOf(0) }
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()

    // Track current loading request to cancel and ignore stale rapid selections.
    var loadingJob by remember { mutableStateOf<Job?>(null) }

    // Local state for picker
    var searchQuery by remember { mutableStateOf("") }
    var selectedMuscles by remember { mutableStateOf<Set<String>>(emptySet()) }
    var selectedEquipment by remember { mutableStateOf<Set<String>>(emptySet()) }

    // Issue #1227 (signoff B3): re-key label-keyed equipment selections when the overlay changes.
    var equipmentOverlayForSelection by remember { mutableStateOf(customEquipmentOverlay) }
    LaunchedEffect(customEquipmentOverlay) {
        if (equipmentOverlayForSelection != customEquipmentOverlay) {
            selectedEquipment = rekeyEquipmentSelection(selectedEquipment, equipmentOverlayForSelection, customEquipmentOverlay)
            equipmentOverlayForSelection = customEquipmentOverlay
        }
    }
    var showFavoritesOnly by remember { mutableStateOf(false) }
    var showCustomOnly by remember { mutableStateOf(false) }
    var showEssentialsOnly by remember { mutableStateOf(false) }
    var showPreviouslyCompletedOnly by remember { mutableStateOf(false) }
    var showCreateDialog by remember { mutableStateOf(false) }
    var exerciseToEdit by remember { mutableStateOf<Exercise?>(null) }
    // Issue #1358 SD9: bumped after media save/removal so rows re-query images.
    var mediaRefreshTick by remember { mutableStateOf(0) }

    // Get exercises from repository
    val candidateExercises by remember(searchQuery) {
        when {
            searchQuery.isNotBlank() -> exerciseRepository.searchExercises(searchQuery)
            else -> exerciseRepository.getAllExercises()
        }
    }.collectAsState(initial = emptyList())

    val isCompletedFilterLoading =
        showPreviouslyCompletedOnly && (
            completedExerciseIdsState.isLoading ||
                completedExerciseIdsState.profileId != activeProfileId
            )
    val exercises = remember(
        candidateExercises,
        showFavoritesOnly,
        showCustomOnly,
        showEssentialsOnly,
        selectedMuscles,
        selectedEquipment,
        showPreviouslyCompletedOnly,
        pickerCompletedExerciseIds,
        isCompletedFilterLoading,
    ) {
        if (isCompletedFilterLoading) {
            emptyList()
        } else {
            filterExercisePickerCandidates(
                candidates = candidateExercises,
                filters = ExercisePickerFilterState(
                    showFavoritesOnly = showFavoritesOnly,
                    showCustomOnly = showCustomOnly,
                    selectedMuscles = selectedMuscles,
                    selectedEquipment = selectedEquipment,
                    showPreviouslyCompletedOnly = showPreviouslyCompletedOnly,
                    showEssentialsOnly = showEssentialsOnly,
                ),
                completedExerciseIds = pickerCompletedExerciseIds,
                customEquipmentOverlay = customEquipmentOverlay,
            )
        }
    }

    // Get custom exercise count
    val customExerciseCount by exerciseRepository.getCustomExercises().collectAsState(initial = emptyList())
    val customCount = customExerciseCount.size

    fun openExerciseConfig(selectedExercise: Exercise) {
        val exercise = selectedExercise.toSingleExerciseConfigModel()

        // Cancel any in-progress loading to prevent race conditions
        loadingJob?.cancel()
        val requestId = loadingRequestId + 1
        loadingRequestId = requestId

        // Set loading state to prevent showing dialog before defaults are loaded
        isLoadingDefaults = true

        // Load saved defaults for this exercise asynchronously
        loadingJob = coroutineScope.launch {
            try {
                val savedDefaults = selectedExercise.id?.let { exerciseId ->
                    viewModel.getSingleExerciseDefaults(exerciseId)
                }

                if (loadingRequestId == requestId) {
                    exerciseToConfig = buildSingleExerciseRoutineExercise(
                        exercise = exercise,
                        savedDefaults = savedDefaults,
                    )
                }
            } finally {
                if (loadingRequestId == requestId) {
                    isLoadingDefaults = false
                }
            }
        }
    }

    // Trigger import before resolving a direct Recent Activity exercise link.
    LaunchedEffect(initialExerciseId) {
        exerciseRepository.importExercises()

        val exerciseId = initialExerciseId?.trim()?.takeIf { it.isNotEmpty() } ?: return@LaunchedEffect
        if (initialExerciseHandled) return@LaunchedEffect
        initialExerciseHandled = true

        val exercise = exerciseRepository.getExerciseById(exerciseId)
        if (exercise == null) {
            missingInitialExerciseMessage = getString(Res.string.single_exercise_unavailable)
            return@LaunchedEffect
        }

        openExerciseConfig(exercise)
    }

    LaunchedEffect(missingInitialExerciseMessage) {
        val message = missingInitialExerciseMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        missingInitialExerciseMessage = null
    }

    // Set global title
    LaunchedEffect(Unit) {
        viewModel.updateTopBarTitle("Single Exercise")
    }

    if (showCreateDialog || exerciseToEdit != null) {
        // Issue #1358 (SD5): one session-scoped media coordinator per dialog
        // open owns files and the shared commit/rollback tail for this entry
        // point (SingleExerciseScreen). Dismiss discards the draft only (SD2).
        val mediaStore: com.devil.phoenixproject.data.media.ExerciseMediaStore = org.koin.compose.koinInject()
        val mediaCoordinator = remember { ExerciseMediaSaveCoordinator(mediaStore) }
        var mediaSavedImages by remember { mutableStateOf<List<com.devil.phoenixproject.data.repository.ExerciseImageEntity>>(emptyList()) }
        LaunchedEffect(exerciseToEdit?.id, mediaRefreshTick) {
            mediaSavedImages = exerciseToEdit?.id?.let { exerciseRepository.getImages(it) } ?: emptyList()
        }
        val mediaCleanupPendingMessage = stringResource(Res.string.media_cleanup_pending)
        CreateExerciseDialog(
            existingExercise = exerciseToEdit,
            customEquipmentOverlay = customEquipmentOverlay,
            exerciseRepository = exerciseRepository,
            mediaCoordinator = mediaCoordinator,
            savedImages = mediaSavedImages,
            enablePhotoAttach = enableVideoPlayback,
            dialogProperties = createDialogProperties,
            onSave = { exercise, _delta ->
                // Issue #1358 (SD9): media is committed by the shared
                // coordinator before this runs; re-query so rows and in-use
                // return paths show fresh images (same-id refresh).
                showCreateDialog = false
                exerciseToEdit = null
                mediaRefreshTick += 1
                // SD7: surface the transient "cleanup pending" status.
                if (mediaCoordinator.cleanupPendingNotice) {
                    coroutineScope.launch { snackbarHostState.showSnackbar(mediaCleanupPendingMessage) }
                }
            },
            onDelete = if (exerciseToEdit != null) {
                {
                    // Issue #1358 (P4): delete already ran through the shared
                    // media tail (rows cascade, then files).
                    showCreateDialog = false
                    exerciseToEdit = null
                    mediaRefreshTick += 1
                    if (mediaCoordinator.cleanupPendingNotice) {
                        coroutineScope.launch { snackbarHostState.showSnackbar(mediaCleanupPendingMessage) }
                    }
                }
            } else {
                null
            },
            // Issue #362: view history for the custom exercise being edited. Capture the
            // saved id first, then dismiss the dialog exactly like onDismiss so Back from
            // history returns to the list. The draft is never saved here.
            onViewHistory = {
                val historyId = exerciseToEdit?.id?.takeIf { it.isNotBlank() }
                showCreateDialog = false
                exerciseToEdit = null
                mediaCoordinator.discardAll()
                if (historyId != null) {
                    navController.navigate(NavigationRoutes.ExerciseDetail.createRoute(historyId))
                }
            },
            onDismiss = {
                showCreateDialog = false
                exerciseToEdit = null
                mediaCoordinator.discardAll()
            },
        )
    }

    Scaffold(
        contentWindowInsets = WindowInsets.navigationBars,
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            // Always show the picker content as the background
            ExercisePickerContent(
                filterPresentation = ExerciseFilterPresentation.CompactMenus,
                exercises = exercises,
                customEquipmentOverlay = customEquipmentOverlay,
                searchQuery = searchQuery,
                onSearchQueryChange = { searchQuery = it },
                showFavoritesOnly = showFavoritesOnly,
                onToggleFavorites = { showFavoritesOnly = !showFavoritesOnly },
                showCustomOnly = showCustomOnly,
                onToggleCustom = { showCustomOnly = !showCustomOnly },
                enableEssentialsFilter = true,
                showEssentialsOnly = showEssentialsOnly,
                onToggleEssentials = { showEssentialsOnly = !showEssentialsOnly },
                enablePreviouslyCompletedFilter = true,
                showPreviouslyCompletedOnly = showPreviouslyCompletedOnly,
                onTogglePreviouslyCompleted = {
                    showPreviouslyCompletedOnly = !showPreviouslyCompletedOnly
                },
                customExerciseCount = customCount,
                selectedMuscles = selectedMuscles,
                onToggleMuscle = { muscle ->
                    selectedMuscles = if (selectedMuscles.contains(muscle)) {
                        selectedMuscles - muscle
                    } else {
                        selectedMuscles + muscle
                    }
                },
                selectedEquipment = selectedEquipment,
                onToggleEquipment = { equipment ->
                    selectedEquipment = if (selectedEquipment.contains(equipment)) {
                        selectedEquipment - equipment
                    } else {
                        selectedEquipment + equipment
                    }
                },
                onClearAllFilters = {
                    searchQuery = ""
                    selectedMuscles = emptySet()
                    selectedEquipment = emptySet()
                    showFavoritesOnly = false
                    showCustomOnly = false
                    showEssentialsOnly = false
                    showPreviouslyCompletedOnly = false
                },
                onToggleFavorite = { exercise ->
                    exercise.id?.let { id ->
                        coroutineScope.launch {
                            exerciseRepository.toggleFavorite(id)
                        }
                    }
                },
                onExerciseSelected = { selectedExercise ->
                    openExerciseConfig(selectedExercise)
                },
                exerciseRepository = exerciseRepository,
                enableVideoPlayback = enableVideoPlayback,
                enableCustomExercises = true,
                onCreateExercise = { showCreateDialog = true },
                onEditExercise = { exercise -> exerciseToEdit = exercise },
                isLoading = isCompletedFilterLoading,
                mediaRefreshTick = mediaRefreshTick,
                onViewExerciseDetail = { exercise ->
                    exercise.id?.let { id ->
                        navController.navigate(NavigationRoutes.ExerciseDetail.createRoute(id))
                    }
                },
                fullScreen = true,
            )

            // Show loading indicator while defaults are being loaded
            if (isLoadingDefaults) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    LoadingIndicator(LoadingIndicatorSize.Large)
                }
            }

            // Show bottom sheet as overlay when an exercise is selected and defaults are loaded
            if (!isLoadingDefaults) {
                exerciseToConfig?.let { routineExercise ->
                    ExerciseEditBottomSheet(
                        exercise = routineExercise,
                        weightUnit = weightUnit,
                        enableVideoPlayback = enableVideoPlayback,
                        kgToDisplay = viewModel::kgToDisplay,
                        displayToKg = viewModel::displayToKg,
                        exerciseRepository = exerciseRepository,
                        personalRecordRepository = viewModel.personalRecordRepository,
                        formatWeight = viewModel::formatWeight,
                        rackItems = rackItems,
                        buttonText = startButtonText,
                        weightStepOverride = userPreferences.effectiveWeightIncrementKg, // Issue #266/#410
                        planningMaxWeightPerCableKg = CommandLimits.planningMaxWeightPerCableKg(
                            userPreferences.lastConnectedModel,
                        ),
                        primaryActionEnabled = startGate.startEnabled,
                        primaryActionSupportingContent = {
                            WorkoutStartGateNotice(
                                state = machineTeardownState,
                                onRetry = { viewModel.retryWorkoutTeardown() },
                                onReconnect = { viewModel.reconnectWorkoutTeardown() },
                            )
                        },
                        onSave = { configuredExercise ->
                            Logger.d { "SingleExercise: Start button clicked for ${configuredExercise.exercise.name}" }
                            val tempRoutine = Routine(
                                id = "${DefaultWorkoutSessionManager.TEMP_SINGLE_EXERCISE_PREFIX}${generateUUID()}",
                                name = "Single Exercise: ${configuredExercise.exercise.name}",
                                exercises = listOf(configuredExercise),
                            )

                            // Issue #2 Fix: Use coroutine to await routine loading (including PR weight
                            // resolution) BEFORE calling ensureConnection, to prevent race condition where
                            // onConnected fires before routine is loaded when device is already connected.
                            coroutineScope.launch {
                                Logger.d { "SingleExercise: Loading temp routine (async)" }
                                val loaded = viewModel.loadRoutineAsync(tempRoutine)
                                if (!loaded) {
                                    Logger.e { "SingleExercise: Failed to load routine" }
                                    return@launch
                                }
                                viewModel.updateActiveRackSelection(configuredExercise.defaultRackItemIds)
                                Logger.d { "SingleExercise: Routine loaded, calling ensureConnection" }

                                viewModel.ensureConnection(
                                    onConnected = {
                                        if (configuredExercise.exercise.isBodyweight) {
                                            Logger.d {
                                                "SingleExercise: onConnected callback - entering SetReady for bodyweight prompt"
                                            }
                                            viewModel.enterSetReady(0, 0)
                                            Logger.d { "SingleExercise: Navigating to SetReady for bodyweight prompt" }
                                            navController.navigate(NavigationRoutes.SetReady.route) {
                                                popUpTo(NavigationRoutes.Home.route)
                                            }
                                        } else {
                                            Logger.d { "SingleExercise: onConnected callback - starting workout" }
                                            viewModel.startWorkout()
                                            Logger.d { "SingleExercise: Navigating to ActiveWorkout" }
                                            navController.navigate(NavigationRoutes.ActiveWorkout.route) {
                                                popUpTo(NavigationRoutes.Home.route)
                                            }
                                        }
                                    },
                                    onFailed = {
                                        Logger.e { "SingleExercise: onFailed callback - connection failed" }
                                    },
                                )
                            }

                            exerciseToConfig = null
                        },
                        onDismiss = {
                            exerciseToConfig = null
                        },
                    )
                }
            }
        }
    }
}

private fun Exercise.toSingleExerciseConfigModel(): Exercise = Exercise(
    name = name,
    muscleGroup = muscleGroups.split(",").firstOrNull()?.trim() ?: "Full Body",
    muscleGroups = muscleGroups,
    equipment = equipment,
    id = id,
)

private fun buildSingleExerciseRoutineExercise(
    exercise: Exercise,
    savedDefaults: SingleExerciseDefaults?,
): RoutineExercise = if (savedDefaults != null) {
    RoutineExercise(
        id = generateUUID(),
        exercise = exercise,
        orderIndex = 0,
        setReps = savedDefaults.setReps,
        weightPerCableKg = savedDefaults.weightPerCableKg,
        setWeightsPerCableKg = savedDefaults.setWeightsPerCableKg,
        progressionKg = savedDefaults.progressionKg,
        setRestSeconds = savedDefaults.setRestSeconds,
        programMode = savedDefaults.toProgramMode(),
        eccentricLoad = savedDefaults.getEccentricLoad(),
        echoLevel = savedDefaults.getEchoLevel(),
        duration = savedDefaults.duration.takeIf { it > 0 },
        isAMRAP = savedDefaults.isAMRAP,
        perSetRestTime = savedDefaults.perSetRestTime,
        defaultRackItemIds = savedDefaults.defaultRackItemIds,
    )
} else {
    RoutineExercise(
        id = generateUUID(),
        exercise = exercise,
        orderIndex = 0,
        setReps = listOf(10, 10, 10),
        weightPerCableKg = 20f,
        progressionKg = 0f,
        setRestSeconds = listOf(60, 60, 60),
        programMode = ProgramMode.OldSchool,
        eccentricLoad = EccentricLoad.LOAD_100,
        echoLevel = EchoLevel.HARDER,
    )
}
