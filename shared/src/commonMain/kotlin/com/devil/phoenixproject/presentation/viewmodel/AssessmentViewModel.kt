package com.devil.phoenixproject.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import co.touchlab.kermit.Logger
import com.devil.phoenixproject.data.repository.AssessmentRepository
import com.devil.phoenixproject.data.repository.ExerciseImageEntity
import com.devil.phoenixproject.data.repository.ExerciseRepository
import com.devil.phoenixproject.data.repository.ProfileRecoveryActivityTracker
import com.devil.phoenixproject.domain.assessment.AssessmentEngine
import com.devil.phoenixproject.domain.assessment.AssessmentResult
import com.devil.phoenixproject.domain.assessment.AssessmentSetResult
import com.devil.phoenixproject.domain.assessment.LoadCeiling
import com.devil.phoenixproject.domain.assessment.LoadVelocityPoint
import com.devil.phoenixproject.domain.model.Exercise
import com.devil.phoenixproject.domain.model.WorkoutMetric
import com.devil.phoenixproject.domain.model.assessmentLoadToPerCableKg
import com.devil.phoenixproject.domain.model.assessmentLoadToStoredTotalKg
import com.devil.phoenixproject.domain.model.currentTimeMillis
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Sealed class representing each step of the assessment wizard.
 */
sealed class AssessmentStep {
    data class ExerciseSelection(
        val exercises: List<Exercise> = emptyList(),
        val searchQuery: String = "",
        val showFavoritesOnly: Boolean = false,
        val showEssentialsOnly: Boolean = false,
        val showCustomOnly: Boolean = false,
    ) : AssessmentStep()

    data class Instruction(val exercise: Exercise, val images: List<ExerciseImageEntity> = emptyList()) : AssessmentStep()

    data class ProgressiveLoading(
        val currentSetNumber: Int = 1,
        val suggestedWeightKg: Float = 20f,
        val isTotalLoad: Boolean = true,
        val recordedSets: List<AssessmentSetResult> = emptyList(),
        val latestVelocity: Float? = null,
        val shouldStop: Boolean = false,
        /** True while the user is performing a set and velocity is being captured from BLE. */
        val isCapturing: Boolean = false,
        /** Live mean velocity in m/s being accumulated during capture. Null before any data. */
        val liveVelocityMs: Float? = null,
    ) : AssessmentStep()

    data class Results(
        val estimatedOneRepMaxKg: Float,
        val r2: Float,
        val loadVelocityPoints: List<LoadVelocityPoint>,
        val overrideValueKg: String = "",
    ) : AssessmentStep()

    data object Saving : AssessmentStep()

    data class Complete(val finalOneRepMaxKg: Float, val exerciseName: String) : AssessmentStep()
}

sealed interface AssessmentUiEvent {
    data object SaveFailed : AssessmentUiEvent
}

/**
 * ViewModel for the multi-step strength assessment wizard.
 *
 * Manages wizard state transitions: ExerciseSelection -> Instruction ->
 * ProgressiveLoading -> Results -> Saving -> Complete.
 *
 * The user physically performs sets on the Phoenix machine and logs
 * weight + velocity after each set. The engine estimates 1RM from
 * the load-velocity profile.
 */
class AssessmentViewModel(
    private val exerciseRepository: ExerciseRepository,
    private val assessmentRepository: AssessmentRepository,
    private val assessmentEngine: AssessmentEngine,
    private val profileRecoveryActivityTracker: ProfileRecoveryActivityTracker? = null,
) : ViewModel() {

    private val _currentStep = MutableStateFlow<AssessmentStep>(AssessmentStep.ExerciseSelection())
    val currentStep: StateFlow<AssessmentStep> = _currentStep.asStateFlow()

    private val _exercises = MutableStateFlow<List<Exercise>>(emptyList())
    val exercises: StateFlow<List<Exercise>> = _exercises.asStateFlow()

    private val _events = MutableSharedFlow<AssessmentUiEvent>(extraBufferCapacity = 1)
    val events: SharedFlow<AssessmentUiEvent> = _events.asSharedFlow()

    private var selectedExercise: Exercise? = null
    private var assessmentStartTimeMs: Long = 0L
    private var assessmentResult: AssessmentResult? = null
    private var velocityCaptureJob: Job? = null
    private val capturedVelocities = mutableListOf<Float>()

    private val Exercise?.assessmentMultiplier: Int
        get() = this?.displayMultiplier ?: 1

    private val Exercise?.assessmentLoadCeiling: LoadCeiling
        get() = if (assessmentMultiplier == 2) LoadCeiling.TOTAL else LoadCeiling.PER_CABLE

    init {
        loadExercises()
    }

    private fun loadExercises() {
        viewModelScope.launch {
            exerciseRepository.getAllExercises().collectLatest { exerciseList ->
                _exercises.value = exerciseList
                // Update exercise selection step if we're on it
                val current = _currentStep.value
                if (current is AssessmentStep.ExerciseSelection) {
                    _currentStep.value = current.copy(exercises = exerciseList)
                }
            }
        }
    }

    /**
     * Update the search query and filter exercises in the selection step.
     */
    fun updateSearchQuery(query: String) {
        val current = _currentStep.value
        if (current is AssessmentStep.ExerciseSelection) {
            _currentStep.value = current.copy(searchQuery = query)
        }
    }

    fun toggleFavorites() = updateSelection { it.copy(showFavoritesOnly = !it.showFavoritesOnly) }

    fun toggleEssentials() = updateSelection { it.copy(showEssentialsOnly = !it.showEssentialsOnly) }

    fun toggleCustom() = updateSelection { it.copy(showCustomOnly = !it.showCustomOnly) }

    fun resetSearchAndFilters() = updateSelection {
        it.copy(searchQuery = "", showFavoritesOnly = false, showEssentialsOnly = false, showCustomOnly = false)
    }

    private fun updateSelection(transform: (AssessmentStep.ExerciseSelection) -> AssessmentStep.ExerciseSelection) {
        val current = _currentStep.value
        if (current is AssessmentStep.ExerciseSelection) _currentStep.value = transform(current)
    }

    /**
     * Select an exercise and transition to the Instruction step.
     * Loads exercise demo images; if none found, skips to ProgressiveLoading.
     */
    fun selectExercise(exercise: Exercise) {
        if (profileRecoveryActivityTracker?.setAssessmentActive(true) == false) return
        selectedExercise = exercise
        viewModelScope.launch {
            val exerciseId = exercise.id
            val images = if (exerciseId != null) {
                try {
                    exerciseRepository.getImages(exerciseId)
                } catch (e: Exception) {
                    Logger.w("Failed to load images for ${exercise.name}: ${e.message}")
                    emptyList()
                }
            } else {
                emptyList()
            }

            if (images.isEmpty()) {
                // No images, skip instruction and go straight to loading
                startAssessmentInternal()
            } else {
                _currentStep.value = AssessmentStep.Instruction(
                    exercise = exercise,
                    images = images,
                )
            }
        }
    }

    /**
     * Auto-select an exercise by ID (used when navigating from exercise detail).
     * Uses flow.first{} to wait for exercises to load before searching,
     * avoiding a race where the snapshot may be empty on fast navigation.
     */
    fun selectExerciseById(exerciseId: String) {
        viewModelScope.launch {
            // Wait for the exercises flow to emit a non-empty list, then find the target
            val allExercises = _exercises.first { it.isNotEmpty() }
            val exercise = allExercises.find { it.id == exerciseId }
            if (exercise != null) {
                selectExercise(exercise)
            } else {
                Logger.w("Assessment: Exercise $exerciseId not found in loaded exercises")
            }
        }
    }

    /**
     * Transition from Instruction to ProgressiveLoading step.
     */
    fun startAssessment() {
        startAssessmentInternal()
    }

    private fun startAssessmentInternal() {
        assessmentStartTimeMs = currentTimeMillis()
        val exercise = selectedExercise ?: return

        _currentStep.value = AssessmentStep.ProgressiveLoading(
            currentSetNumber = 1,
            suggestedWeightKg = SAFE_STARTING_LOAD_PER_CABLE_KG * exercise.assessmentMultiplier,
            isTotalLoad = exercise.assessmentMultiplier == 2,
            recordedSets = emptyList(),
            latestVelocity = null,
            shouldStop = false,
        )
    }

    /**
     * Record a completed set during the progressive loading phase.
     *
     * Called after the user physically performs reps on the machine and
     * velocity is captured from the BLE metrics stream.
     *
     * @param loadKg Displayed load in kg, total for unified dual attachments and per cable otherwise
     * @param meanVelocityMs Mean concentric velocity in m/s
     */
    fun recordSet(loadKg: Float, meanVelocityMs: Float) {
        val current = _currentStep.value
        if (current !is AssessmentStep.ProgressiveLoading) return

        val newSet = AssessmentSetResult(
            setNumber = current.currentSetNumber,
            loadKg = loadKg,
            meanVelocityMs = meanVelocityMs,
        )

        val updatedSets = current.recordedSets + newSet
        val shouldStop = assessmentEngine.shouldStopAssessment(meanVelocityMs)

        // Check if we should finish: velocity threshold reached OR 5 sets recorded
        if (shouldStop || updatedSets.size >= 5) {
            // Try to estimate 1RM
            val points = updatedSets.map { LoadVelocityPoint(it.loadKg, it.meanVelocityMs) }
            val result = assessmentEngine.estimateOneRepMax(
                points,
                loadCeiling = selectedExercise.assessmentLoadCeiling,
            )

            if (result != null) {
                assessmentResult = result
                _currentStep.value = AssessmentStep.Results(
                    estimatedOneRepMaxKg = result.estimatedOneRepMaxKg,
                    r2 = result.r2,
                    loadVelocityPoints = result.loadVelocityPoints,
                )
            } else {
                // Not enough valid data for regression - show what we have with a fallback
                // Use the heaviest set as a rough estimate
                val heaviestLoad = updatedSets.maxOf { it.loadKg }
                _currentStep.value = AssessmentStep.Results(
                    estimatedOneRepMaxKg = heaviestLoad,
                    r2 = 0f,
                    loadVelocityPoints = points,
                )
            }
        } else {
            // Continue with next set
            val nextWeight = assessmentEngine.suggestNextWeight(
                loadKg,
                meanVelocityMs,
                loadCeiling = selectedExercise.assessmentLoadCeiling,
            )
            _currentStep.value = AssessmentStep.ProgressiveLoading(
                currentSetNumber = current.currentSetNumber + 1,
                suggestedWeightKg = nextWeight,
                isTotalLoad = current.isTotalLoad,
                recordedSets = updatedSets,
                latestVelocity = meanVelocityMs,
                shouldStop = false,
            )
        }
    }

    /**
     * Accept the assessment result and save to database.
     *
     * @param profileId Immutable owner captured by the assessment navigation route
     * @param overrideKg If non-null and > 0, replaces the estimated 1RM
     */
    fun acceptResult(profileId: String, overrideKg: Float? = null) {
        require(profileId.isNotBlank()) { "Assessment profileId must not be blank" }
        val exercise = selectedExercise ?: return
        val current = _currentStep.value
        if (current !is AssessmentStep.Results) return

        _currentStep.value = AssessmentStep.Saving

        viewModelScope.launch {
            try {
                val finalOneRm = if (overrideKg != null && overrideKg > 0f) {
                    overrideKg
                } else {
                    current.estimatedOneRepMaxKg
                }

                // Serialize load-velocity data as JSON
                val lvDataJson = Json.encodeToString(
                    current.loadVelocityPoints.map {
                        mapOf(
                            "loadKg" to exercise.assessmentLoadToStoredTotalKg(it.loadKg).toString(),
                            "velocityMs" to it.meanVelocityMs.toString(),
                        )
                    },
                )

                val totalReps = current.loadVelocityPoints.size * 3

                val durationMs = currentTimeMillis() - assessmentStartTimeMs
                val avgWeight = current.loadVelocityPoints.map { it.loadKg }.average().toFloat()

                // Convert from wizard UI load (total for dual/unified, per-cable otherwise)
                // to canonical per-cable kg for DB storage.
                assessmentRepository.saveAssessmentSession(
                    exerciseId = exercise.id ?: exercise.name,
                    exerciseName = exercise.displayName,
                    estimatedOneRepMaxKg = exercise.assessmentLoadToStoredTotalKg(current.estimatedOneRepMaxKg),
                    loadVelocityDataJson = lvDataJson,
                    userOverrideKg = if (overrideKg != null &&
                        overrideKg > 0f
                    ) {
                        exercise.assessmentLoadToStoredTotalKg(overrideKg)
                    } else {
                        null
                    },
                    totalReps = totalReps,
                    durationMs = durationMs,
                    weightPerCableKg = exercise.assessmentLoadToPerCableKg(avgWeight),
                    profileId = profileId,
                )

                _currentStep.value = AssessmentStep.Complete(
                    finalOneRepMaxKg = finalOneRm,
                    exerciseName = exercise.displayName,
                )
                profileRecoveryActivityTracker?.setAssessmentActive(false)

                Logger.i("Assessment saved: ${exercise.displayName} -> $finalOneRm kg 1RM")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Logger.e(e) { "Failed to save assessment" }
                _currentStep.value = current
                _events.emit(AssessmentUiEvent.SaveFailed)
            }
        }
    }

    private companion object {
        const val SAFE_STARTING_LOAD_PER_CABLE_KG = 10f
    }

    /**
     * Begin capturing velocity data from BLE metrics during an assessment set.
     * The user physically performs reps on the machine while we observe the metrics flow.
     *
     * @param metricsFlow The live WorkoutMetric StateFlow (from MainViewModel.currentMetric)
     * @param maxDurationMs Maximum capture duration before auto-stopping (default 60s)
     */
    fun startVelocityCapture(metricsFlow: StateFlow<WorkoutMetric?>, maxDurationMs: Long = 60_000) {
        val current = _currentStep.value
        if (current !is AssessmentStep.ProgressiveLoading) return
        if (current.isCapturing) return // Already capturing

        capturedVelocities.clear()
        _currentStep.value = current.copy(isCapturing = true, liveVelocityMs = null)

        velocityCaptureJob = viewModelScope.launch {
            // Velocity noise floor: ignore values below 50 mm/s (0.05 m/s) to filter resting noise
            val noiseFloorMmS = 50.0

            withTimeoutOrNull(maxDurationMs) {
                metricsFlow.collect { metric ->
                    if (metric != null) {
                        // Average velocity across both cables, in mm/s
                        val avgVelocityMmS =
                            (
                                kotlin.math.abs(
                                    metric.velocityA,
                                ) + kotlin.math.abs(metric.velocityB)
                                ) /
                                2.0
                        if (avgVelocityMmS > noiseFloorMmS) {
                            val velocityMs = (avgVelocityMmS / 1000.0).toFloat()
                            capturedVelocities.add(velocityMs)

                            // Update live display with running mean
                            val runningMean = capturedVelocities.average().toFloat()
                            val step = _currentStep.value
                            if (step is AssessmentStep.ProgressiveLoading && step.isCapturing) {
                                _currentStep.value = step.copy(liveVelocityMs = runningMean)
                            }
                        }
                    }
                }
            }

            // Auto-stop after timeout
            stopVelocityCapture()
        }
    }

    /**
     * Stop capturing velocity and record the set with the captured mean velocity.
     * Called when the user presses "End Set" or after the capture timeout.
     */
    fun stopVelocityCapture() {
        velocityCaptureJob?.cancel()
        velocityCaptureJob = null

        val current = _currentStep.value
        if (current !is AssessmentStep.ProgressiveLoading) return

        if (capturedVelocities.isNotEmpty()) {
            val meanVelocity = capturedVelocities.average().toFloat()
            val weight = current.suggestedWeightKg

            // Record the set with captured BLE velocity data
            // The suggested load keeps the selected exercise's displayed weight basis.
            recordSet(weight, meanVelocity)
        } else {
            // No velocity data captured -- return to non-capturing state
            _currentStep.value = current.copy(isCapturing = false, liveVelocityMs = null)
            Logger.w("Assessment: No velocity data captured during set")
        }
        capturedVelocities.clear()
    }

    /**
     * Reset the wizard back to exercise selection.
     */
    fun reset() {
        velocityCaptureJob?.cancel()
        velocityCaptureJob = null
        capturedVelocities.clear()
        selectedExercise = null
        assessmentResult = null
        assessmentStartTimeMs = 0L
        _currentStep.value = AssessmentStep.ExerciseSelection(
            exercises = _exercises.value,
        )
        profileRecoveryActivityTracker?.setAssessmentActive(false)
    }

    override fun onCleared() {
        profileRecoveryActivityTracker?.setAssessmentActive(false)
        super.onCleared()
    }
}
