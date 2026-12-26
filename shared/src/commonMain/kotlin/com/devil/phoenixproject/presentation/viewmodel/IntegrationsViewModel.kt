package com.devil.phoenixproject.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import co.touchlab.kermit.Logger
import com.devil.phoenixproject.data.integration.CsvImportPreview
import com.devil.phoenixproject.data.integration.CsvImporter
import com.devil.phoenixproject.data.integration.ExternalActivityRepository
import com.devil.phoenixproject.data.integration.ExternalExerciseTemplateRepository
import com.devil.phoenixproject.data.integration.ExternalMeasurementRepository
import com.devil.phoenixproject.data.integration.ExternalProgramRepository
import com.devil.phoenixproject.data.integration.ExternalRoutineRepository
import com.devil.phoenixproject.data.integration.HealthBackfillManager
import com.devil.phoenixproject.data.integration.HealthBodyWeightSyncManager
import com.devil.phoenixproject.data.integration.HealthBodyWeightSyncResult
import com.devil.phoenixproject.data.integration.HealthIntegration
import com.devil.phoenixproject.data.integration.IntegrationManager
import com.devil.phoenixproject.data.repository.ActiveProfileContext
import com.devil.phoenixproject.data.repository.SubscriptionStatus
import com.devil.phoenixproject.data.repository.UserProfileRepository
import com.devil.phoenixproject.data.repository.WorkoutRepository
import com.devil.phoenixproject.data.sync.PortalTokenStorage
import com.devil.phoenixproject.domain.model.ExternalActivity
import com.devil.phoenixproject.domain.model.ExternalBodyMeasurement
import com.devil.phoenixproject.domain.model.ExternalProgram
import com.devil.phoenixproject.domain.model.ExternalProgramStats
import com.devil.phoenixproject.domain.model.ExternalRoutine
import com.devil.phoenixproject.domain.model.ExternalRoutineFolder
import com.devil.phoenixproject.domain.model.IntegrationEntitlementState
import com.devil.phoenixproject.domain.model.IntegrationProvider
import com.devil.phoenixproject.domain.model.IntegrationStatus
import com.devil.phoenixproject.domain.model.IntegrationSyncProgress
import com.devil.phoenixproject.domain.model.IntegrationSyncResult
import com.devil.phoenixproject.domain.model.WeightUnit
import com.devil.phoenixproject.domain.model.currentTimeMillis
import com.devil.phoenixproject.isIosPlatform
import com.devil.phoenixproject.util.UnitConverter
import com.devil.phoenixproject.util.rethrowIfCancellation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private val log = Logger.withTag("IntegrationsViewModel")

sealed class IntegrationUiEvent {
    data class Snackbar(val message: String) : IntegrationUiEvent()

    /**
     * Ask the platform UI layer to open Phoenix's Health Connect permission settings.
     *
     * Android can suppress repeated Health Connect permission requests after users
     * disable/revoke access, leaving Phoenix in Health Connect's "Inactive apps" list.
     * In that state the recovery path is the app-specific Health Connect settings
     * screen rather than another permission-contract launch.
     */
    data object OpenHealthPermissionSettings : IntegrationUiEvent()
}

data class IntegrationsUiState(
    val integrationStatuses: Map<IntegrationProvider, IntegrationStatus> = emptyMap(),
    val externalActivities: List<ExternalActivity> = emptyList(),
    val externalRoutines: List<ExternalRoutine> = emptyList(),
    val externalRoutineFolders: List<ExternalRoutineFolder> = emptyList(),
    val externalPrograms: List<ExternalProgram> = emptyList(),
    val externalMeasurements: List<ExternalBodyMeasurement> = emptyList(),
    val latestHealthBodyWeight: ExternalBodyMeasurement? = null,
    val externalProgramStatsByProgramId: Map<String, ExternalProgramStats> = emptyMap(),
    val externalExerciseTemplateCountByProvider: Map<IntegrationProvider, Int> = emptyMap(),
    val activeProgram: ExternalProgram? = null,
    val entitlementStateByProvider: Map<IntegrationProvider, IntegrationEntitlementState> = emptyMap(),
    val operationLoading: Set<String> = emptySet(),
    val isExporting: Boolean = false,
    val isImporting: Boolean = false,
    val importPreview: CsvImportPreview? = null,
    val csvContent: String? = null,
    val errorMessage: String? = null,
    val successMessage: String? = null,
    // Issue #1392 (P5, ui-spec §6): legacy-export omission disclosure + power export.
    val legacyExportConfirmation: com.devil.phoenixproject.presentation.powerloss.LegacyExportConfirmationUi? = null,
    val powerExportResult: com.devil.phoenixproject.data.export.PowerHistoryExportResult? = null,
    val isPowerExporting: Boolean = false,
    val powerExportConfirmationVisible: Boolean = false,
)

class IntegrationsViewModel(
    private val externalActivityRepo: ExternalActivityRepository,
    private val externalRoutineRepo: ExternalRoutineRepository,
    private val externalProgramRepo: ExternalProgramRepository,
    private val externalMeasurementRepo: ExternalMeasurementRepository,
    private val externalTemplateRepo: ExternalExerciseTemplateRepository,
    private val integrationManager: IntegrationManager,
    private val workoutRepository: WorkoutRepository,
    private val healthIntegration: HealthIntegration,
    private val healthBackfillManager: HealthBackfillManager,
    private val healthBodyWeightSyncManager: HealthBodyWeightSyncManager,
    private val userProfileRepository: UserProfileRepository,
    private val portalTokenStorage: PortalTokenStorage,
    // Issue #1392 (P5): versioned power-history export behind the `Export power data` entry.
    private val powerHistoryExporter: com.devil.phoenixproject.data.export.PowerHistoryExporter,
    strongWorker: kotlinx.coroutines.CoroutineDispatcher = kotlinx.coroutines.Dispatchers.Default,
) : ViewModel() {

    internal val strongExport = StrongExportController(
        viewModelScope, workoutRepository, userProfileRepository, powerHistoryExporter, strongWorker,
    )

    /** Resolved active profile ID, reactive to profile switches. */
    val activeProfileId: StateFlow<String> = userProfileRepository.activeProfile
        .map { it?.id ?: "default" }
        .stateIn(viewModelScope, SharingStarted.Eagerly, "default")

    /**
     * Whether the current user has an active paid subscription.
     * Combines local profile subscription status with portal premium status
     * so that either source being paid is sufficient.
     */
    val isPaidUser: StateFlow<Boolean> = combine(
        userProfileRepository.activeProfile,
        portalTokenStorage.currentUser,
    ) { profile, portalUser ->
        val localPaid = profile?.subscriptionStatus == SubscriptionStatus.ACTIVE
        val portalPaid = portalUser?.isPremium == true
        localPaid || portalPaid
    }.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    private val _uiState = MutableStateFlow(IntegrationsUiState())
    val uiState: StateFlow<IntegrationsUiState> = _uiState.asStateFlow()

    private val _healthPermissionRequests = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val healthPermissionRequests: SharedFlow<Unit> = _healthPermissionRequests.asSharedFlow()

    private val _uiEvents = MutableSharedFlow<IntegrationUiEvent>(extraBufferCapacity = 8)
    val uiEvents: SharedFlow<IntegrationUiEvent> = _uiEvents.asSharedFlow()

    init {
        viewModelScope.launch {
            userProfileRepository.activeProfile.collect { profile ->
                val owner = legacyDisclosureProfileId
                if (owner != null && owner != (profile?.id ?: "default")) {
                    legacyDisclosureProfileId = null
                    _uiState.update { it.copy(legacyExportConfirmation = null, powerExportConfirmationVisible = false) }
                }
            }
        }
        viewModelScope.launch {
            // Observe external activities reactively, switching when profile changes
            activeProfileId.flatMapLatest { profileId ->
                externalActivityRepo.getAll(profileId = profileId)
            }.collect { activities ->
                _uiState.update { it.copy(externalActivities = activities) }
            }
        }

        viewModelScope.launch {
            // Observe all integration statuses reactively, switching when profile changes
            activeProfileId.flatMapLatest { profileId ->
                externalActivityRepo.getAllIntegrationStatuses(profileId = profileId)
            }.collect { statuses ->
                val statusMap = statuses.associateBy { it.provider }
                _uiState.update { it.copy(integrationStatuses = statusMap) }
            }
        }

        viewModelScope.launch {
            activeProfileId.flatMapLatest { profileId ->
                externalRoutineRepo.observeRoutines(profileId = profileId)
            }.collect { routines ->
                _uiState.update { it.copy(externalRoutines = routines) }
            }
        }

        viewModelScope.launch {
            activeProfileId.flatMapLatest { profileId ->
                externalRoutineRepo.observeFolders(profileId = profileId)
            }.collect { folders ->
                _uiState.update { it.copy(externalRoutineFolders = folders) }
            }
        }

        viewModelScope.launch {
            activeProfileId.flatMapLatest { profileId ->
                externalProgramRepo.observePrograms(profileId = profileId)
            }.collect { programs ->
                _uiState.update { it.copy(externalPrograms = programs) }
            }
        }

        viewModelScope.launch {
            activeProfileId.flatMapLatest { profileId ->
                externalProgramRepo.observeCurrentProgram(profileId = profileId, provider = IntegrationProvider.LIFTOSAUR)
            }.collect { program ->
                _uiState.update { it.copy(activeProgram = program) }
            }
        }

        viewModelScope.launch {
            activeProfileId.flatMapLatest { profileId ->
                externalProgramRepo.observeProgramStats(profileId = profileId)
            }.collect { stats ->
                _uiState.update { it.copy(externalProgramStatsByProgramId = stats) }
            }
        }

        viewModelScope.launch {
            activeProfileId.flatMapLatest { profileId ->
                externalMeasurementRepo.observeMeasurements(profileId = profileId)
            }.collect { measurements ->
                val latestWeight = measurements
                    .filter { measurement ->
                        measurement.measurementType == HealthBodyWeightSyncManager.MEASUREMENT_TYPE_WEIGHT &&
                            measurement.provider in setOf(IntegrationProvider.APPLE_HEALTH, IntegrationProvider.GOOGLE_HEALTH)
                    }
                    .maxByOrNull { it.measuredAt }
                _uiState.update {
                    it.copy(
                        externalMeasurements = measurements,
                        latestHealthBodyWeight = latestWeight,
                    )
                }
            }
        }

        viewModelScope.launch {
            activeProfileId.flatMapLatest { profileId ->
                externalTemplateRepo.observeTemplateCounts(profileId = profileId)
            }.collect { counts ->
                _uiState.update { it.copy(externalExerciseTemplateCountByProvider = counts) }
            }
        }
    }

    // ─── CSV Export ───────────────────────────────────────────────────────────

    /**
     * Load all sessions for the active profile and generate a Strong-compatible CSV string,
     * storing the result in [IntegrationsUiState.csvContent].
     */
    fun exportCsv(weightUnit: WeightUnit) {
        viewModelScope.launch {
            _uiState.update { it.copy(isExporting = true, errorMessage = null, successMessage = null) }
            try {
                val sessions = workoutRepository.getAllSessions(activeProfileId.value).first()
                val csv = com.devil.phoenixproject.data.integration.CsvExporter.generateStrongCsv(sessions, weightUnit)
                _uiState.update {
                    it.copy(
                        csvContent = csv,
                        successMessage = "Exported ${sessions.size} session(s) to CSV",
                    )
                }
                log.d { "CSV export complete: ${sessions.size} sessions" }
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                log.e(e) { "CSV export failed" }
                _uiState.update { it.copy(errorMessage = "Export failed: ${e.message}") }
            } finally {
                _uiState.update { it.copy(isExporting = false) }
            }
        }
    }

    /** Clear the generated CSV content from state (e.g. after the share sheet is dismissed). */
    fun clearCsvContent() {
        _uiState.update { it.copy(csvContent = null) }
    }

    // ===== Issue #1392 — export entry + legacy-export omission disclosure ======

    private val _exportFlow =
        MutableStateFlow(com.devil.phoenixproject.presentation.powerloss.PowerLossExportFlowState.INITIAL)

    /**
     * A legacy (non-power) CSV export. When the active profile has persisted power-loss
     * evidence, the omission disclosure surfaces first: the CSV format drops power data and
     * the app says so before anything runs (ui-spec §6). Profiles without power data export
     * directly, exactly as before.
     */
    private var legacyDisclosureProfileId: String? = null

    fun requestLegacyExport(weightUnit: WeightUnit) {
        val profileId = userProfileRepository.activeProfile.value?.id ?: "default"
        legacyDisclosureProfileId = profileId
        viewModelScope.launch {
            val hasPowerData = try {
                powerHistoryExporter.hasPowerData(profileId)
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                log.w(e) { "Power-data lookup failed; showing the CSV omission disclosure" }
                true
            }
            if (legacyDisclosureProfileId != profileId || (userProfileRepository.activeProfile.value?.id ?: "default") != profileId) return@launch
            if (!hasPowerData) {
                exportCsv(weightUnit)
                return@launch
            }
            val next = _exportFlow.value.reduce(
                com.devil.phoenixproject.presentation.powerloss.PowerLossExportIntent.RequestLegacyExport,
            )
            _exportFlow.value = next
            _uiState.update {
                it.copy(
                    legacyExportConfirmation = if (next.legacyConfirmationVisible) {
                        com.devil.phoenixproject.presentation.powerloss.legacyExportConfirmation()
                    } else {
                        null
                    },
                )
            }
        }
    }

    /** Choosing JSON is not consent to export the entire profile. */
    fun choosePowerDataExport() {
        if (_uiState.value.legacyExportConfirmation == null) return
        _uiState.update { it.copy(legacyExportConfirmation = null, powerExportConfirmationVisible = true) }
    }

    fun backFromPowerExportConfirmation() {
        if (!_uiState.value.powerExportConfirmationVisible) return
        _uiState.update {
            it.copy(
                powerExportConfirmationVisible = false,
                legacyExportConfirmation = com.devil.phoenixproject.presentation.powerloss.legacyExportConfirmation(),
            )
        }
    }

    fun confirmFullProfilePowerExport() {
        if (!_uiState.value.powerExportConfirmationVisible) return
        if (legacyDisclosureProfileId != (userProfileRepository.activeProfile.value?.id ?: "default")) {
            dismissLegacyExportConfirmation()
            return
        }
        _uiState.update { it.copy(powerExportConfirmationVisible = false) }
        _exportFlow.value = _exportFlow.value.reduce(
            com.devil.phoenixproject.presentation.powerloss.PowerLossExportIntent.ChoosePowerDataExport,
        )
        exportPowerData()
    }

    /** `Export without power details` — the disclosed legacy export proceeds. */
    fun exportWithoutPowerDetails(weightUnit: WeightUnit) {
        if (_uiState.value.legacyExportConfirmation == null ||
            legacyDisclosureProfileId != (userProfileRepository.activeProfile.value?.id ?: "default")
        ) return
        _exportFlow.value = _exportFlow.value.reduce(
            com.devil.phoenixproject.presentation.powerloss.PowerLossExportIntent.ExportWithoutPowerDetails,
        )
        _uiState.value = _uiState.value.copy(legacyExportConfirmation = null)
        exportCsv(weightUnit)
    }

    /** Disclosure dismissed (outside tap / system Back): no export runs. */
    fun dismissLegacyExportConfirmation() {
        legacyDisclosureProfileId = null
        _exportFlow.value = _exportFlow.value.reduce(
            com.devil.phoenixproject.presentation.powerloss.PowerLossExportIntent.DismissLegacyConfirmation,
        )
        _uiState.value = _uiState.value.copy(legacyExportConfirmation = null, powerExportConfirmationVisible = false)
    }

    /**
     * `Export power data` — run the versioned power-history export (P4 codec)
     * for the active profile. The caller owns share/save UX over [IntegrationsUiState.powerExportResult].
     */
    fun exportPowerData() {
        if (_uiState.value.isPowerExporting) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isPowerExporting = true, errorMessage = null)
            try {
                val result = powerHistoryExporter.exportPowerData(activeProfileId.value)
                _uiState.value = _uiState.value.copy(powerExportResult = result)
            } catch (error: Throwable) {
                _uiState.value = _uiState.value.copy(
                    errorMessage = error.message ?: "Power-data export failed",
                )
            } finally {
                _uiState.value = _uiState.value.copy(isPowerExporting = false)
            }
        }
    }

    /** Clear the produced power-history document (after save/share is dismissed). */
    fun clearPowerExportContent() {
        _uiState.value = _uiState.value.copy(powerExportResult = null)
    }

    // ─── CSV Import ───────────────────────────────────────────────────────────

    /**
     * Parse [content] and store a [CsvImportPreview] for the user to review
     * before committing to the database. Uses the active profile and subscription state.
     */
    fun previewCsvImport(
        content: String,
    ) {
        viewModelScope.launch {
            _uiState.update { it.copy(isImporting = true, errorMessage = null, successMessage = null) }
            try {
                val preview = CsvImporter.parse(content, activeProfileId.value, isPaidUser.value)
                _uiState.update { it.copy(importPreview = preview) }
                if (preview.errors.isNotEmpty()) {
                    log.w { "CSV preview has ${preview.errors.size} error(s): ${preview.errors.first()}" }
                }
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                log.e(e) { "CSV preview failed" }
                _uiState.update { it.copy(errorMessage = "Import parse failed: ${e.message}") }
            } finally {
                _uiState.update { it.copy(isImporting = false) }
            }
        }
    }

    /**
     * Commit the previewed activities to the database.
     * No-op when there is no current preview.
     */
    fun confirmImport() {
        val preview = _uiState.value.importPreview ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isImporting = true, errorMessage = null, successMessage = null) }
            try {
                externalActivityRepo.upsertActivities(preview.activities)
                _uiState.update {
                    it.copy(
                        importPreview = null,
                        successMessage = "Imported ${preview.activities.size} workout(s)",
                    )
                }
                log.i { "CSV import committed: ${preview.activities.size} activities" }
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                log.e(e) { "CSV import commit failed" }
                _uiState.update { it.copy(errorMessage = "Import failed: ${e.message}") }
            } finally {
                _uiState.update { it.copy(isImporting = false) }
            }
        }
    }

    /** Discard the current import preview without writing to the database. */
    fun cancelImport() {
        _uiState.update { it.copy(importPreview = null) }
    }

    // ─── Provider Lifecycle ───────────────────────────────────────────────────

    /**
     * Connect [provider] using [apiKey]. Updates integration status reactively
     * via the repository flow once the operation completes.
     */
    fun connectProvider(
        provider: IntegrationProvider,
        apiKey: String,
    ) {
        viewModelScope.launch {
            setOperationLoading(provider, "connect", true)
            try {
                integrationManager.connectProvider(provider, apiKey, activeProfileId.value, isPaidUser.value)
                    .onSuccess { result ->
                        applySyncResult(result)
                        emitSnackbar("Connected to ${provider.displayName}: ${result.progress.summaryLabel()}")
                        log.i { "Connected ${provider.key}: ${result.progress}" }
                    }
                    .onFailure { error ->
                        emitSnackbar("Connect failed: ${error.message}")
                        log.w { "Connect to ${provider.key} failed: ${error.message}" }
                    }
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                log.e(e) { "Unexpected error connecting ${provider.key}" }
                emitSnackbar("Connect failed: ${e.message}")
            } finally {
                setOperationLoading(provider, "connect", false)
            }
        }
    }

    /**
     * Sync [provider] (uses stored portal token — no API key needed).
     */
    fun syncProvider(provider: IntegrationProvider) {
        viewModelScope.launch {
            setOperationLoading(provider, "sync", true)
            try {
                integrationManager.syncProvider(provider, activeProfileId.value, isPaidUser.value)
                    .onSuccess { result ->
                        applySyncResult(result)
                        val prefix = if (result.partial) "Partially synced" else "Synced"
                        emitSnackbar("$prefix ${provider.displayName}: ${result.progress.summaryLabel()}")
                        log.i { "Synced ${provider.key}: ${result.progress}" }
                    }
                    .onFailure { error ->
                        emitSnackbar("Sync failed: ${error.message}")
                        log.w { "Sync ${provider.key} failed: ${error.message}" }
                    }
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                log.e(e) { "Unexpected error syncing ${provider.key}" }
                emitSnackbar("Sync failed: ${e.message}")
            } finally {
                setOperationLoading(provider, "sync", false)
            }
        }
    }

    /**
     * Disconnect [provider] and remove all associated local activities.
     */
    fun disconnectProvider(provider: IntegrationProvider) {
        viewModelScope.launch {
            setOperationLoading(provider, "disconnect", true)
            try {
                integrationManager.disconnectProvider(provider, activeProfileId.value)
                    .onSuccess {
                        emitSnackbar("Disconnected from ${provider.displayName}")
                        log.i { "Disconnected ${provider.key}" }
                    }
                    .onFailure { error ->
                        emitSnackbar("Disconnect failed: ${error.message}")
                        log.w { "Disconnect ${provider.key} failed: ${error.message}" }
                    }
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                log.e(e) { "Unexpected error disconnecting ${provider.key}" }
                emitSnackbar("Disconnect failed: ${e.message}")
            } finally {
                setOperationLoading(provider, "disconnect", false)
            }
        }
    }

    // ─── Health Integration ───────────────────────────────────────────────────

    /**
     * Toggle the platform health integration (Health Connect / HealthKit).
     *
     * When [enable] is true:
     * 1. Checks if the platform health API is available.
     * 2. Requests (or verifies) permissions.
     * 3. Updates the appropriate provider status in the repository.
     *
     * When [enable] is false:
     * - Marks the provider as DISCONNECTED locally (no platform revocation needed).
     */
    fun toggleHealthIntegration(enable: Boolean) {
        viewModelScope.launch {
            val profileId = activeProfileId.value
            val provider = platformHealthProvider()
            _uiState.update { it.copy(errorMessage = null, successMessage = null) }
            try {
                if (!enable) {
                    externalActivityRepo.updateIntegrationStatus(
                        provider = provider,
                        status = com.devil.phoenixproject.domain.model.ConnectionStatus.DISCONNECTED,
                        profileId = profileId,
                    )
                    _uiState.update {
                        it.copy(successMessage = "Health integration disabled")
                    }
                    log.i { "Health integration disabled for ${provider.key}" }
                    return@launch
                }

                val available = healthIntegration.isAvailable()
                if (!available) {
                    _uiState.update {
                        it.copy(errorMessage = "Health app is not available on this device")
                    }
                    return@launch
                }

                if (healthIntegration.hasPermissions() && healthIntegration.hasBodyWeightReadPermission()) {
                    markHealthIntegrationConnected(provider, profileId)
                    return@launch
                }

                if (!isIosPlatform) {
                    _healthPermissionRequests.emit(Unit)
                    log.d { "Requested Android Health Connect permission launcher for ${provider.key}" }
                } else {
                    val granted = healthIntegration.requestPermissions()
                    applyHealthPermissionResult(provider, profileId, granted)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log.e(e) { "Unexpected error toggling health integration" }
                _uiState.update { it.copy(errorMessage = "Health toggle failed: ${e.message}") }
            }
        }
    }

    fun onHealthPermissionResult(granted: Boolean) {
        viewModelScope.launch {
            val profileId = activeProfileId.value
            val provider = platformHealthProvider()
            applyHealthPermissionResult(provider, profileId, granted)
        }
    }

    fun retryHealthPermissions() {
        toggleHealthIntegration(enable = true)
    }

    fun checkHealthPermissionsAfterSettingsReturn() {
        viewModelScope.launch {
            val provider = platformHealthProvider()
            val profileId = activeProfileId.value
            val hasWorkoutWritePermission = healthIntegration.hasPermissions()
            val hasBodyWeightReadPermission = healthIntegration.hasBodyWeightReadPermission()
            if (hasWorkoutWritePermission && hasBodyWeightReadPermission) {
                markHealthIntegrationConnected(provider, profileId)
            } else {
                val missingMessage = when {
                    !hasWorkoutWritePermission -> "Workout write permission is still missing"
                    !hasBodyWeightReadPermission -> "Body weight read permission is still missing"
                    else -> "Health permissions are still missing"
                }
                _uiState.update {
                    it.copy(
                        errorMessage = "$missingMessage. Enable Project Phoenix in Health Connect settings, then retry.",
                        successMessage = null,
                    )
                }
            }
        }
    }

    fun syncPreviousHealthWorkouts() {
        viewModelScope.launch {
            val profileId = activeProfileId.value
            val provider = platformHealthProvider()
            setOperationLoading(provider, "health_backfill", true)
            try {
                healthBackfillManager.syncPreviousWorkouts(
                    provider = provider,
                    profileId = profileId,
                )
                    .onSuccess { result ->
                        externalActivityRepo.updateIntegrationStatus(
                            provider = provider,
                            status = com.devil.phoenixproject.domain.model.ConnectionStatus.CONNECTED,
                            profileId = profileId,
                            lastSyncAt = currentTimeMillis(),
                        )
                        _uiState.update {
                            it.copy(
                                successMessage = "Synced ${result.writtenWorkouts} previous health workout(s)",
                            )
                        }
                        log.i {
                            "Health backfill complete for ${provider.key}: " +
                                "eligible=${result.eligibleWorkouts}, written=${result.writtenWorkouts}, skipped=${result.skippedWorkouts}"
                        }
                    }
                    .onFailure { error ->
                        externalActivityRepo.updateIntegrationStatus(
                            provider = provider,
                            status = com.devil.phoenixproject.domain.model.ConnectionStatus.ERROR,
                            profileId = profileId,
                            errorMessage = error.message,
                        )
                        _uiState.update {
                            it.copy(errorMessage = "Health sync failed: ${error.message}")
                        }
                        log.w(error) { "Health backfill failed for ${provider.key}" }
                    }
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                log.e(e) { "Unexpected error syncing previous health workouts" }
                externalActivityRepo.updateIntegrationStatus(
                    provider = provider,
                    status = com.devil.phoenixproject.domain.model.ConnectionStatus.ERROR,
                    profileId = profileId,
                    errorMessage = e.message,
                )
                _uiState.update { it.copy(errorMessage = "Health sync failed: ${e.message}") }
            } finally {
                setOperationLoading(provider, "health_backfill", false)
            }
        }
    }

    // ─── Utility ─────────────────────────────────────────────────────────────

    /** Clear both error and success messages. */
    fun clearMessages() {
        _uiState.update { it.copy(errorMessage = null, successMessage = null) }
    }

    private suspend fun emitSnackbar(message: String) {
        _uiEvents.emit(IntegrationUiEvent.Snackbar(message))
    }

    private fun setOperationLoading(provider: IntegrationProvider, operation: String, loading: Boolean) {
        val key = "${provider.key}:$operation"
        _uiState.update { state ->
            val next = if (loading) state.operationLoading + key else state.operationLoading - key
            if (loading) {
                state.copy(operationLoading = next, errorMessage = null, successMessage = null)
            } else {
                state.copy(operationLoading = next)
            }
        }
    }

    private fun applySyncResult(result: IntegrationSyncResult) {
        val entitlement = result.entitlementState ?: return
        _uiState.update { state ->
            state.copy(
                entitlementStateByProvider = state.entitlementStateByProvider + (result.provider to entitlement),
            )
        }
    }

    private fun IntegrationSyncProgress.summaryLabel(): String {
        val parts = buildList {
            if (activitiesImported > 0) add("$activitiesImported workouts")
            if (routinesImported > 0) add("$routinesImported routines")
            if (routineFoldersImported > 0) add("$routineFoldersImported folders")
            if (exerciseTemplatesImported > 0) add("$exerciseTemplatesImported templates")
            if (measurementsImported > 0) add("$measurementsImported measurements")
            if (programsImported > 0) add("$programsImported programs")
            if (programStatsImported > 0) add("$programStatsImported stats")
        }
        return parts.ifEmpty { listOf("no new data") }.joinToString(", ")
    }

    private suspend fun applyHealthPermissionResult(
        provider: IntegrationProvider,
        profileId: String,
        granted: Boolean,
    ) {
        val hasWorkoutWritePermission = healthIntegration.hasPermissions()
        val hasBodyWeightReadPermission = healthIntegration.hasBodyWeightReadPermission()
        log.d {
            "Health permission result: granted=$granted, " +
                "hasWorkoutWritePermission=$hasWorkoutWritePermission, " +
                "hasBodyWeightReadPermission=$hasBodyWeightReadPermission for ${provider.key}"
        }
        if (granted && hasWorkoutWritePermission && hasBodyWeightReadPermission) {
            markHealthIntegrationConnected(provider, profileId)
        } else {
            val missingMessage = when {
                !hasWorkoutWritePermission -> "Workout write permission was not granted"
                !hasBodyWeightReadPermission -> "Body weight read permission was not granted"
                else -> "Permission not granted"
            }
            externalActivityRepo.updateIntegrationStatus(
                provider = provider,
                status = com.devil.phoenixproject.domain.model.ConnectionStatus.ERROR,
                profileId = profileId,
                errorMessage = missingMessage,
            )
            _uiState.update {
                it.copy(
                    errorMessage = "Health permissions were not granted. $missingMessage. Enable Project Phoenix in Health Connect settings, then return and retry.",
                    successMessage = null,
                )
            }
            if (!isIosPlatform) {
                emitSnackbar("Opening Health Connect settings so you can re-enable Project Phoenix")
                _uiEvents.emit(IntegrationUiEvent.OpenHealthPermissionSettings)
            }
            log.w {
                "Health permissions not granted for ${provider.key} " +
                    "(granted=$granted, workout=$hasWorkoutWritePermission, bodyWeight=$hasBodyWeightReadPermission)"
            }
        }
    }

    private suspend fun markHealthIntegrationConnected(
        provider: IntegrationProvider,
        profileId: String,
    ) {
        externalActivityRepo.updateIntegrationStatus(
            provider = provider,
            status = com.devil.phoenixproject.domain.model.ConnectionStatus.CONNECTED,
            profileId = profileId,
        )
        val bodyWeightSyncMessage = syncHealthBodyWeightAfterConnect()
        _uiState.update {
            it.copy(
                errorMessage = null,
                successMessage = bodyWeightSyncMessage,
            )
        }
        log.i { "Health integration enabled for ${provider.key}" }
    }

    private suspend fun syncHealthBodyWeightAfterConnect(): String {
        return when (val result = healthBodyWeightSyncManager.syncLatestFromConnectedPlatform()) {
            is HealthBodyWeightSyncResult.Synced -> {
                val weightUnit = (userProfileRepository.activeProfileContext.value as? ActiveProfileContext.Ready)
                    ?.preferences?.core?.value?.weightUnit
                    ?: WeightUnit.KG
                val formattedWeight = UnitConverter.formatWeight(
                    kg = result.sample.weightKg,
                    useLb = weightUnit == WeightUnit.LB,
                )
                "Health integration enabled; body weight updated to $formattedWeight"
            }

            HealthBodyWeightSyncResult.NoEligibleSample -> {
                "Health integration enabled; no eligible scale body weight found"
            }

            HealthBodyWeightSyncResult.PermissionMissing -> {
                "Health integration enabled; body weight read permission is missing"
            }

            is HealthBodyWeightSyncResult.RejectedOutOfRange -> {
                "Health integration enabled; latest body weight is outside Phoenix's 20-300 kg range"
            }

            HealthBodyWeightSyncResult.Unavailable -> {
                "Health integration enabled; body weight sync is unavailable on this device"
            }

            is HealthBodyWeightSyncResult.Failed -> {
                "Health integration enabled; body weight sync failed"
            }

            HealthBodyWeightSyncResult.NotConnected -> {
                "Health integration enabled"
            }
        }
    }

    /**
     * Returns the appropriate [IntegrationProvider] for the current platform's health API.
     * iOS → APPLE_HEALTH; Android → GOOGLE_HEALTH.
     *
     * Uses the project-wide [isIosPlatform] expect/actual boolean defined in Platform.kt.
     */
    private fun platformHealthProvider(): IntegrationProvider = if (isIosPlatform) IntegrationProvider.APPLE_HEALTH else IntegrationProvider.GOOGLE_HEALTH
}
