package com.devil.phoenixproject.presentation.components

import androidx.compose.ui.semantics.semantics
import androidx.compose.material.icons.filled.Delete
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.devil.phoenixproject.data.media.ExerciseMediaDelta
import com.devil.phoenixproject.data.repository.ExerciseImageEntity
import com.devil.phoenixproject.data.repository.ExerciseRepository
import com.devil.phoenixproject.domain.model.Exercise
import com.devil.phoenixproject.domain.model.ExerciseCategory
import com.devil.phoenixproject.ui.theme.Spacing
import com.devil.phoenixproject.ui.theme.screenBackgroundBrush
import com.devil.phoenixproject.util.rememberMediaPicker
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import projectphoenix.shared.generated.resources.*
import projectphoenix.shared.generated.resources.Res

/**
 * Dialog for creating or editing custom exercises.
 * Users can specify:
 * - Exercise name (required)
 * - Muscle group (required)
 * - Resistance type (Cables or Bodyweight)
 * - Equipment accessory (Cables only; issue #970, via CustomExerciseEquipment)
 * - Cable configuration (defaults to DOUBLE)
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateExerciseDialog(
    existingExercise: Exercise? = null,
    customEquipmentOverlay: Map<String, String> = emptyMap(),
    exerciseRepository: ExerciseRepository? = null,
    mediaCoordinator: ExerciseMediaSaveCoordinator? = null,
    savedImages: List<ExerciseImageEntity> = emptyList(),
    enablePhotoAttach: Boolean = true,
    /**
     * Test seam (issue #1358 N1): window properties for the host [Dialog]. The
     * default is production-identical; the Robolectric harness passes
     * `usePlatformDefaultWidth = false` to dodge the Dialog+TextField
     * AppNotIdleException quirk. Never pass anything else from production.
     */
    dialogProperties: DialogProperties = DialogProperties(),
    onSave: (Exercise, ExerciseMediaDelta) -> Unit,
    onDelete: (() -> Unit)? = null,
    onViewHistory: (() -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    var name by remember(existingExercise) { mutableStateOf(existingExercise?.name ?: "") }
    var selectedMuscleGroup by remember(existingExercise) {
        mutableStateOf(
            existingExercise?.muscleGroup?.let { mg ->
                ExerciseCategory.entries.find { it.displayName.equals(mg, ignoreCase = true) }
            } ?: ExerciseCategory.CHEST,
        )
    }
    // Key on the whole exercise: classification now also depends on
    // isBodyweightOverride, not just the equipment string (#635).
    var usesCables by remember(existingExercise) {
        mutableStateOf(existingExercise?.let { !it.isBodyweight } ?: true)
    }
    // Issue #970: equipment preselect + preserved-unknown-token state. The listed
    // option token (explicit pick or known preselect) and the preserved unrecognized
    // existing token (BARBELL, CABLE, comma lists, ...) are tracked separately so a
    // save-without-change never coerces an unknown token to HANDLES.
    val equipmentPreselect = remember(existingExercise, customEquipmentOverlay) {
        preselectCustomEquipment(existingExercise, customEquipmentOverlay)
    }
    var selectedEquipmentToken by remember(existingExercise) {
        mutableStateOf(equipmentPreselect.selectedToken.takeIf { equipmentPreselect.isListedOption })
    }
    var preservedEquipmentToken by remember(existingExercise) {
        mutableStateOf(
            equipmentPreselect.selectedToken.takeIf {
                !equipmentPreselect.isListedOption && equipmentPreselect.usesCables
            },
        )
    }
    val selectedOrPreservedEquipmentToken = selectedEquipmentToken ?: preservedEquipmentToken ?: ""
    val equipmentFieldLabel = labelForCustomEquipmentToken(
        selectedOrPreservedEquipmentToken.ifBlank { "HANDLES" },
        customEquipmentOverlay,
    )

    var showMuscleGroupDropdown by remember { mutableStateOf(false) }
    var showEquipmentDropdown by remember { mutableStateOf(false) }
    var showError by remember { mutableStateOf(false) }
    var showDeleteConfirmation by remember { mutableStateOf(false) }

    // Issue #1358 (Phase 1): media draft state + picker (SD2/SD5).
    val coroutineScope = rememberCoroutineScope()
    val mediaPicker = rememberMediaPicker()
    var showMediaPicker by remember { mutableStateOf(false) }
    var isSavingExercise by remember { mutableStateOf(false) }
    var saveErrorText by remember { mutableStateOf<String?>(null) }
    val mediaSaveFailedMessage = stringResource(Res.string.media_save_media_failed)
    val mediaSaveFailedGenericMessage = stringResource(Res.string.media_save_failed)
    val mediaDeleteFailedMessage = stringResource(Res.string.media_delete_failed)

    if (showMediaPicker && mediaCoordinator != null) {
        mediaPicker.LaunchPhotoPicker { result ->
            showMediaPicker = false
            mediaCoordinator.onPickResult(result, existingCount = savedImages.size)
        }
    }

    val backgroundGradient = screenBackgroundBrush()

    // Issue #362: TalkBack label for the History button. Resolved outside the
    // clearAndSetSemantics block, which is not composable.
    val historyContentDescription = stringResource(Res.string.cd_exercise_history_detail)

    val isEditMode = existingExercise != null

    Dialog(onDismissRequest = onDismiss, properties = dialogProperties) {
        Surface(
            modifier = Modifier
                .widthIn(max = 560.dp)
                .fillMaxWidth()
                .wrapContentHeight(),
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainerHighest,
            tonalElevation = 6.dp,
        ) {
            Box(modifier = Modifier.fillMaxWidth().background(backgroundGradient)) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = Spacing.medium),
                ) {
                    // The header brings its own insets; the fields and buttons line up with its title.
                    PhoenixSheetHeader(
                        title = stringResource(if (isEditMode) Res.string.create_exercise_edit_title else Res.string.create_exercise),
                        onClose = onDismiss,
                    )

                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                    )

                    Column(
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(start = 20.dp, end = 20.dp, top = Spacing.medium),
                    ) {

                    // Exercise Name
                    val nameLabel = stringResource(Res.string.exercise_name_label)
                    FieldHeading(nameLabel)
                    ConfirmEditTextField(
                        value = name,
                        onValueChange = {
                            name = it
                            showError = false
                        },
                        modifier = Modifier.fillMaxWidth().semantics { contentDescription = nameLabel },
                        singleLine = true,
                        isError = showError && name.isBlank(),
                    )

                    if (showError && name.isBlank()) {
                        Text(
                            stringResource(Res.string.create_exercise_name_required),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(
                                start = Spacing.medium,
                                top = Spacing.extraSmall,
                            ),
                        )
                    }

                    Spacer(modifier = Modifier.height(Spacing.medium))

                    // Muscle Group Dropdown
                    FieldHeading(stringResource(Res.string.create_exercise_muscle_group_required))

                    Box {
                        OutlinedTextField(
                            value = selectedMuscleGroup.displayName,
                            onValueChange = {},
                            readOnly = true,
                            trailingIcon = {
                                Icon(
                                    Icons.Default.KeyboardArrowDown,
                                    stringResource(Res.string.create_exercise_cd_select_muscle),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = PhoenixActionShape,
                            colors = phoenixTextFieldColors(),
                        )

                        // Transparent clickable overlay
                        Box(
                            modifier = Modifier
                                .matchParentSize()
                                .clickable { showMuscleGroupDropdown = true },
                        )

                        DropdownMenu(
                            expanded = showMuscleGroupDropdown,
                            onDismissRequest = { showMuscleGroupDropdown = false },
                        ) {
                            ExerciseCategory.entries.forEach { category ->
                                DropdownMenuItem(
                                    text = { Text(category.displayName) },
                                    onClick = {
                                        selectedMuscleGroup = category
                                        showMuscleGroupDropdown = false
                                    },
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(Spacing.medium))

                    // Resistance Type
                    FieldHeading(stringResource(Res.string.create_exercise_resistance_type))

                    // Issue #1358 visual QA F1: chips size to their labels and wrap as
                    // whole items (never mid-word) at accessibility text scales.
                    ResistanceTypeSelector(
                        usesCables = usesCables,
                        onUsesCablesChange = { usesCables = it },
                    )

                    // Equipment (issue #970): single-select accessory dropdown, shown only
                    // for Cables. Same outlined-field + overlay + DropdownMenu pattern as the
                    // Muscle Group dropdown; BODYWEIGHT hides it and is saved instead.
                    if (usesCables) {
                        Spacer(modifier = Modifier.height(Spacing.medium))

                        FieldHeading(stringResource(Res.string.label_equipment))
                        Box {
                            OutlinedTextField(
                                value = equipmentFieldLabel,
                                onValueChange = {},
                                readOnly = true,
                                trailingIcon = {
                                    Icon(
                                        Icons.Default.KeyboardArrowDown,
                                        stringResource(Res.string.label_equipment),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                },
                                modifier = Modifier.fillMaxWidth(),
                                shape = PhoenixActionShape,
                            colors = phoenixTextFieldColors(),
                            )

                            // Transparent clickable overlay
                            Box(
                                modifier = Modifier
                                    .matchParentSize()
                                    .clickable { showEquipmentDropdown = true },
                            )

                            DropdownMenu(
                                expanded = showEquipmentDropdown,
                                onDismissRequest = { showEquipmentDropdown = false },
                            ) {
                                // Issue #1227: official six in their exact order first, then the
                                // profile's custom names (signoff B9 — never edit the official list).
                                customEquipmentDropdownOptions(customEquipmentOverlay).forEach { (token, label) ->
                                    DropdownMenuItem(
                                        text = { Text(label) },
                                        onClick = {
                                            selectedEquipmentToken = token
                                            preservedEquipmentToken = null
                                            showEquipmentDropdown = false
                                        },
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(Spacing.large))
                    }

                    // Issue #1358 (Phase 1): photo attach/manage section (SD2/SD10/SD12).
                    if (mediaCoordinator != null) {
                        Spacer(modifier = Modifier.height(Spacing.large))
                        ExerciseMediaAttachments(
                            coordinator = mediaCoordinator,
                            savedImages = savedImages,
                            enableAttach = enablePhotoAttach,
                            onRequestPick = {
                                // R1: the busy state is owned from picker LAUNCH
                                // through provider loading to the terminal
                                // result — Save stays disabled in between.
                                mediaCoordinator.onPickerLaunched()
                                showMediaPicker = true
                            },
                        )
                    }

                    Spacer(modifier = Modifier.height(Spacing.large))

                    // History (issue #362): edit mode + a host that opted in + a saved id.
                    // Full-width, above Delete/Save so localized labels never truncate.
                    if (isEditMode && onViewHistory != null && existingExercise?.id?.isNotBlank() == true) {
                        OutlinedButton(
                            onClick = { onViewHistory.invoke() },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(56.dp)
                                .clearAndSetSemantics {
                                    contentDescription = historyContentDescription
                                    role = Role.Button
                                    onClick(label = historyContentDescription) {
                                        onViewHistory()
                                        true
                                    }
                                },
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            ),
                            shape = MaterialTheme.shapes.medium,
                        ) {
                            Text(stringResource(Res.string.action_history))
                        }

                        Spacer(modifier = Modifier.height(Spacing.small))
                    }

                    if (isEditMode && onDelete != null) {
                        PhoenixButton(
                            label = stringResource(Res.string.action_delete),
                            onClick = { showDeleteConfirmation = true },
                            modifier = Modifier.fillMaxWidth(),
                            style = PhoenixButtonStyle.Destructive,
                            icon = Icons.Default.Delete,
                            height = 56.dp,
                        )
                    }

                    // Issue #1358: inline save/delete error (retryable draft; SD6)
                    saveErrorText?.let { message ->
                        Spacer(modifier = Modifier.height(Spacing.small))
                        Text(
                            text = message,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    }

                    Spacer(modifier = Modifier.height(Spacing.small))

                    // Buttons
                    PhoenixDialogActions(
                        modifier = Modifier.padding(horizontal = 20.dp),
                        confirmLabel = stringResource(if (isEditMode) Res.string.action_save else Res.string.action_create),
                        onConfirm = {
                            if (name.isBlank()) {
                                showError = true
                            } else {
                                // Issue #970: BODYWEIGHT when Bodyweight is selected; otherwise
                                // the picked accessory token, or the preserved unrecognized
                                // existing token on save-without-change (never coerced).
                                val equipmentValue = equipmentTokenForCustomSave(
                                    usesCables = usesCables,
                                    selectedOrPreservedToken = selectedOrPreservedEquipmentToken,
                                )
                                val exercise = Exercise(
                                    id = existingExercise?.id,
                                    name = name.trim(),
                                    muscleGroup = selectedMuscleGroup.displayName,
                                    muscleGroups = selectedMuscleGroup.displayName,
                                    equipment = equipmentValue,
                                    isFavorite = existingExercise?.isFavorite ?: false,
                                    isCustom = true,
                                )
                                // Issue #1358 (SD5/SD6): the shared coordinator runs the
                                // create/update -> files -> rows -> cleanup tail for BOTH
                                // entry points. A media failure keeps the minted id and the
                                // draft retryable; only success closes the dialog.
                                val coordinator = mediaCoordinator
                                val repo = exerciseRepository
                                if (coordinator != null && repo != null) {
                                    val delta = ExerciseMediaDelta(
                                        pendingAdditions = coordinator.stagedAdditions.toList(),
                                        pendingRemovals = coordinator.queuedRemovals.toList(),
                                    )
                                    isSavingExercise = true
                                    saveErrorText = null
                                    coroutineScope.launch {
                                        val outcome = coordinator.saveWithMedia(
                                            draftExercise = exercise,
                                            editingExerciseId = existingExercise?.id,
                                            repository = repo,
                                        )
                                        isSavingExercise = false
                                        when (outcome) {
                                            is CustomExerciseSaveOutcome.Saved -> {
                                                onSave(outcome.exercise, delta)
                                            }
                                            is CustomExerciseSaveOutcome.MediaFailed -> {
                                                // SD6: exercise kept; retry adds media only.
                                                // Finding C: surface the specific message
                                                // (e.g. which photos need re-selection).
                                                saveErrorText = coordinator.errorMessage
                                                    ?: mediaSaveFailedMessage
                                            }
                                            is CustomExerciseSaveOutcome.Failed -> {
                                                saveErrorText = coordinator.errorMessage
                                                    ?: mediaSaveFailedGenericMessage
                                            }
                                        }
                                    }
                                } else {
                                    onSave(exercise, ExerciseMediaDelta.EMPTY)
                                }
                            }
                        },
                        dismissLabel = stringResource(Res.string.action_cancel),
                        onDismiss = onDismiss,
                        confirmEnabled = !isSavingExercise &&
                                !showMediaPicker &&
                                mediaCoordinator?.phase !is MediaPhase.Copying &&
                                mediaCoordinator?.phase !is MediaPhase.Picking,
                    )
                }
            }
        }
    }

    // Delete Confirmation Dialog (issue #1358: photo-aware copy)
    if (showDeleteConfirmation) {
        PhoenixModalDialogFrame(
            title = stringResource(Res.string.delete_exercise_title),
            onDismiss = { showDeleteConfirmation = false },
            confirmLabel = stringResource(Res.string.action_delete),
            onConfirm = {
                showDeleteConfirmation = false
                // Issue #1358 (P4/SD7): shared delete tail — rows cascade
                // first, then managed files; a DB failure preserves files.
                val deleteId = existingExercise?.id
                val coordinator = mediaCoordinator
                val repo = exerciseRepository
                if (deleteId != null && coordinator != null && repo != null) {
                    coroutineScope.launch {
                        when (coordinator.deleteExerciseWithMedia(deleteId, repo)) {
                            is CustomExerciseSaveOutcome.Saved -> onDelete?.invoke()
                            else -> saveErrorText = mediaDeleteFailedMessage
                        }
                    }
                } else {
                    onDelete?.invoke()
                }
            },
            dismissLabel = stringResource(Res.string.action_cancel),
            isDestructive = true,
        ) {
            Text(stringResource(Res.string.delete_exercise_media_message))
        }
    }
}

/**
 * Issue #1358 visual QA F1: the Cables/Bodyweight choice. Pills size to their
 * label's intrinsic width and the row wraps whole pills to the next line
 * (FlowRow) instead of forcing 50/50 slots, so "Bodyweight" never breaks
 * mid-word at accessibility text scales.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ResistanceTypeSelector(
    usesCables: Boolean,
    onUsesCablesChange: (Boolean) -> Unit,
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Spacing.small),
    ) {
        PhoenixFilterPill(
            label = stringResource(Res.string.label_cables),
            selected = usesCables,
            onClick = { onUsesCablesChange(true) },
            role = Role.RadioButton,
        )
        PhoenixFilterPill(
            label = stringResource(Res.string.label_bodyweight),
            selected = !usesCables,
            onClick = { onUsesCablesChange(false) },
            role = Role.RadioButton,
        )
    }
}

@Composable
private fun FieldHeading(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(bottom = 6.dp),
    )
}
