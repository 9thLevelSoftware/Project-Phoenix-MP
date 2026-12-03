package com.devil.phoenixproject.presentation.components

import com.devil.phoenixproject.presentation.util.isCompactAccessibilityLayout
import androidx.compose.ui.semantics.onClick
import androidx.compose.material3.ButtonDefaults
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.devil.phoenixproject.domain.model.CoreProfilePreferences
import com.devil.phoenixproject.domain.model.LedPreferences
import com.devil.phoenixproject.domain.model.ProfileLocalSafetyPreferences
import com.devil.phoenixproject.domain.model.ScalingBasis
import com.devil.phoenixproject.domain.model.UserProfilePreferences
import com.devil.phoenixproject.domain.model.VbtPreferences
import com.devil.phoenixproject.domain.model.VulgarTier
import com.devil.phoenixproject.domain.model.WeightUnit
import com.devil.phoenixproject.domain.model.WorkoutPreferences
import com.devil.phoenixproject.presentation.viewmodel.ProfilePreferenceSection
import com.devil.phoenixproject.util.ColorSchemes
import com.devil.phoenixproject.util.Constants
import com.devil.phoenixproject.util.KmpUtils
import com.devil.phoenixproject.util.UnitConverter
import kotlin.math.abs
import kotlin.math.roundToInt
import org.jetbrains.compose.resources.stringResource
import projectphoenix.shared.generated.resources.*

@Composable
fun ProfilePreferenceSections(
    profileId: String,
    preferences: UserProfilePreferences,
    localSafety: ProfileLocalSafetyPreferences,
    importedBodyWeightMeasuredAt: Long?,
    busySections: Set<ProfilePreferenceSection>,
    isConnected: Boolean,
    discoModeActive: Boolean,
    onCoreChange: (CoreProfilePreferences) -> Long?,
    onWorkoutChange: (WorkoutPreferences) -> Long?,
    onLedChange: (LedPreferences) -> Long?,
    onVbtChange: (VbtPreferences) -> Long?,
    onLocalSafetyChange: (ProfileLocalSafetyPreferences) -> Long?,
    onRequestAdultsOnlyConfirmation: () -> Unit,
    onUnlockDiscoMode: () -> Long?,
    onUnlockDominatrixMode: () -> Long?,
    onManageEquipmentRack: () -> Unit,
    onManageCustomEquipment: () -> Unit,
    onDiscoModeToggle: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val core = preferences.core.value
    val rack = preferences.rack.value
    // Issue #1227: the profile's custom equipment names (count shown on the card).
    val customEquipment = preferences.customEquipment.value
    val workout = preferences.workout.value
    val led = preferences.led.value
    val vbt = preferences.vbt.value

    key(profileId) {
        Column(
            modifier = modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.SectionSpacing),
        ) {
        MeasurementsPreferenceCard(
            profileId = profileId,
            core = core,
            importedBodyWeightMeasuredAt = importedBodyWeightMeasuredAt,
            enabled = ProfilePreferenceSection.CORE !in busySections,
            onCoreChange = onCoreChange,
        )
        // Issue #1227: custom equipment stays its own entry immediately after the Equipment
        // rack (signoff B11).
        Column {
            PhoenixSectionTitle(stringResource(Res.string.label_equipment))
            Column(verticalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing)) {
                val rackManageLabel = stringResource(Res.string.equipment_rack_manage)
                PhoenixNavRow(
                    title = stringResource(Res.string.equipment_rack_title),
                    detail = "${rack.items.count { it.enabled }}/${rack.items.size}",
                    leadingIcon = Icons.Default.FitnessCenter,
                    onClick = onManageEquipmentRack,
                    modifier = Modifier.semantics { onClick(label = rackManageLabel, action = null) },
                )
                val customManageLabel = stringResource(Res.string.custom_equipment_manage)
                PhoenixNavRow(
                    title = stringResource(Res.string.custom_equipment_title),
                    detail = "${customEquipment.items.size}/24",
                    leadingIcon = Icons.Default.FitnessCenter,
                    onClick = onManageCustomEquipment,
                    modifier = Modifier.semantics { onClick(label = customManageLabel, action = null) },
                )
            }
        }
        WorkoutPreferenceCard(
            workout = workout,
            busySections = busySections,
            onWorkoutChange = onWorkoutChange,
        )
        LedPreferenceCard(
            profileId = profileId,
            led = led,
            busySections = busySections,
            isConnected = isConnected,
            discoModeActive = discoModeActive,
            onLedChange = onLedChange,
            onUnlockDiscoMode = onUnlockDiscoMode,
            onDiscoModeToggle = onDiscoModeToggle,
        )
        VbtPreferenceCard(
            profileId = profileId,
            vbt = vbt,
            localSafety = localSafety,
            busySections = busySections,
            onVbtChange = onVbtChange,
            onRequestAdultsOnlyConfirmation = onRequestAdultsOnlyConfirmation,
            onUnlockDominatrixMode = onUnlockDominatrixMode,
        )
            SafetyPreferenceCard(
            profileId = profileId,
            localSafety = localSafety,
            voiceStopEnabled = workout.voiceStopEnabled,
                busySections = busySections,
                onLocalSafetyChange = onLocalSafetyChange,
            )
        }
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun MeasurementsPreferenceCard(
    profileId: String,
    core: CoreProfilePreferences,
    importedBodyWeightMeasuredAt: Long?,
    enabled: Boolean,
    onCoreChange: (CoreProfilePreferences) -> Long?,
) {
    val authoritativeBodyWeight = core.bodyWeightKg
    var bodyWeightDraft by rememberSaveable(profileId, core.weightUnit, authoritativeBodyWeight) {
        mutableStateOf(displayBodyWeight(authoritativeBodyWeight, core.weightUnit))
    }
    var bodyWeightDraftEdited by rememberSaveable(
        profileId,
        core.weightUnit,
        authoritativeBodyWeight,
    ) {
        mutableStateOf(false)
    }
    LaunchedEffect(profileId, core.weightUnit, authoritativeBodyWeight) {
        bodyWeightDraft = displayBodyWeight(authoritativeBodyWeight, core.weightUnit)
        bodyWeightDraftEdited = false
    }
    val bodyWeightKgToSave = bodyWeightKgForSave(
        authoritativeBodyWeightKg = authoritativeBodyWeight,
        draft = bodyWeightDraft,
        weightUnit = core.weightUnit,
        draftEdited = bodyWeightDraftEdited,
    )
    val bodyWeightInvalid = bodyWeightKgToSave == null

    PreferenceSection(
        title = stringResource(Res.string.profile_measurements),
        verticalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.SectionSpacing),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PreferenceLabel(stringResource(Res.string.settings_weight_unit))
            val unitLabels = mapOf(
                WeightUnit.KG to stringResource(Res.string.label_kg),
                WeightUnit.LB to stringResource(Res.string.label_lbs),
            )
            PhoenixSegmentedControl(
                options = listOf(WeightUnit.KG, WeightUnit.LB),
                selected = core.weightUnit,
                enabled = enabled,
                onSelect = { onCoreChange(coreAfterWeightUnitSelection(core, it)) },
                label = { unitLabels.getValue(it) },
            )
        }

        val unitLabel = if (core.weightUnit == WeightUnit.KG) {
            stringResource(Res.string.label_kg)
        } else {
            stringResource(Res.string.label_lbs)
        }
        val selectedIncrement = displayedWeightIncrement(core)
        ChoiceChips(
            label = stringResource(Res.string.profile_weight_increment),
            options = weightIncrementOptionsFor(core.weightUnit).map {
                it to "${UnitConverter.formatDecimal(it)} $unitLabel"
            },
            selected = weightIncrementOptionsFor(core.weightUnit)
                .firstOrNull { abs(selectedIncrement - it) < 0.001f },
            enabled = enabled,
            onSelected = { increment -> increment?.let { onCoreChange(core.copy(weightIncrement = it)) } },
        )

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PreferenceLabel(stringResource(Res.string.profile_body_weight))
            val saveBodyWeight = {
                if (bodyWeightKgToSave != null) {
                    onCoreChange(core.copy(bodyWeightKg = bodyWeightKgToSave))
                }
            }
            val field: @Composable (Modifier) -> Unit = { fieldModifier ->
                OutlinedTextField(
                    bodyWeightDraft,
                    { candidate ->
                        bodyWeightDraftOrNull(candidate)?.let { draft ->
                            bodyWeightDraft = draft
                            bodyWeightDraftEdited = true
                        }
                    },
                    modifier = fieldModifier,
                    enabled = enabled,
                    singleLine = true,
                    shape = PhoenixActionShape,
                    colors = phoenixTextFieldColors(),
                    label = {
                        Text(
                            if (authoritativeBodyWeight > 0f) {
                                unitLabel
                            } else {
                                stringResource(Res.string.profile_body_weight_unset)
                            },
                        )
                    },
                    isError = bodyWeightDraft.isNotBlank() && bodyWeightInvalid,
                    supportingText = when {
                        bodyWeightDraft.isNotBlank() && bodyWeightInvalid -> {
                            { Text(stringResource(Res.string.profile_body_weight_invalid)) }
                        }
                        importedBodyWeightMeasuredAt != null -> {
                            { Text(stringResource(Res.string.profile_body_weight_imported)) }
                        }
                        else -> null
                    },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Decimal,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(onDone = { saveBodyWeight() }),
                )
            }
            val save: @Composable (Modifier) -> Unit = { buttonModifier ->
                PhoenixButton(
                    label = stringResource(Res.string.action_save),
                    onClick = { saveBodyWeight() },
                    enabled = enabled && !bodyWeightInvalid,
                    style = PhoenixButtonStyle.Primary,
                    height = 56.dp,
                    modifier = buttonModifier,
                )
            }
            if (isCompactAccessibilityLayout()) {
                field(Modifier.fillMaxWidth())
                save(Modifier.fillMaxWidth())
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    field(Modifier.weight(1f))
                    // Lines the button up with the outlined field, which reserves room above for its label.
                    save(Modifier.padding(top = 8.dp))
                }
            }
            TextButton(
                onClick = {
                    bodyWeightDraft = ""
                    bodyWeightDraftEdited = true
                    onCoreChange(core.copy(bodyWeightKg = 0f))
                },
                enabled = enabled && authoritativeBodyWeight > 0f,
                modifier = Modifier.align(Alignment.End).heightIn(min = 48.dp),
            ) {
                Text(stringResource(Res.string.action_clear))
            }
        }
    }
}

/** `summaryCountdownSeconds` value that skips the Set Summary screen ("Automatic"). */
internal const val SET_SUMMARY_SKIP = -1

/** `summaryCountdownSeconds` value that holds the Set Summary until the user continues (#849). */
internal const val SET_SUMMARY_MANUAL = 0

/**
 * Set Summary duration choices in menu order. Issue #849: Manual (0) sits after the longest
 * timed value so it reads as the option beyond 30s; the stored values are unchanged.
 */
internal val SET_SUMMARY_DURATION_OPTIONS = listOf(SET_SUMMARY_SKIP, 5, 10, 15, 20, 25, 30, SET_SUMMARY_MANUAL)

@Composable
private fun WorkoutPreferenceCard(
    workout: WorkoutPreferences,
    busySections: Set<ProfilePreferenceSection>,
    onWorkoutChange: (WorkoutPreferences) -> Long?,
) {
    val enabled = ProfilePreferenceSection.WORKOUT !in busySections

    PreferenceSection(
        title = stringResource(Res.string.profile_workout_behavior),
        contentPadding = SwitchGroupPadding,
        verticalArrangement = Arrangement.Top,
    ) {
        IntegerChoiceRow(
            label = stringResource(Res.string.profile_set_summary),
            value = workout.summaryCountdownSeconds,
            options = SET_SUMMARY_DURATION_OPTIONS,
            enabled = enabled,
            valueLabel = { seconds ->
                when (seconds) {
                    SET_SUMMARY_SKIP -> stringResource(Res.string.profile_automatic)
                    SET_SUMMARY_MANUAL -> stringResource(Res.string.profile_manual)
                    else -> "${seconds}s"
                }
            },
            onSelected = { onWorkoutChange(workout.copy(summaryCountdownSeconds = it)) },
        )
        IntegerChoiceRow(
            label = stringResource(Res.string.profile_autostart_countdown),
            value = workout.autoStartCountdownSeconds,
            options = (2..10).toList(),
            enabled = enabled,
            valueLabel = { "${it}s" },
            onSelected = { onWorkoutChange(workout.copy(autoStartCountdownSeconds = it)) },
        )
        PreferenceSwitchRow(
            label = stringResource(Res.string.profile_auto_start_routine),
            checked = workout.autoStartRoutine,
            enabled = enabled,
            onCheckedChange = { onWorkoutChange(workout.copy(autoStartRoutine = it)) },
        )
        PreferenceSwitchRow(
            label = stringResource(Res.string.profile_motion_start),
            checked = workout.motionStartEnabled,
            enabled = enabled,
            onCheckedChange = { onWorkoutChange(workout.copy(motionStartEnabled = it)) },
        )
        PreferenceSwitchRow(
            label = stringResource(Res.string.profile_master_beeps),
            checked = workout.beepsEnabled,
            enabled = enabled,
            onCheckedChange = { onWorkoutChange(workout.copy(beepsEnabled = it)) },
        )
        PreferenceSwitchRow(
            label = stringResource(Res.string.profile_audio_rep_counter),
            checked = workout.audioRepCountEnabled,
            enabled = enabled,
            onCheckedChange = { onWorkoutChange(workout.copy(audioRepCountEnabled = it)) },
        )
        PreferenceSwitchRow(
            label = stringResource(Res.string.profile_countdown_beeps),
            checked = workout.countdownBeepsEnabled,
            enabled = enabled && workout.beepsEnabled,
            onCheckedChange = { onWorkoutChange(workout.copy(countdownBeepsEnabled = it)) },
        )
        PreferenceSwitchRow(
            label = stringResource(Res.string.profile_rep_completion_sound),
            checked = workout.repSoundEnabled,
            enabled = enabled && workout.beepsEnabled,
            onCheckedChange = { onWorkoutChange(workout.copy(repSoundEnabled = it)) },
        )
        PreferenceSwitchRow(
            label = stringResource(Res.string.profile_gamification),
            checked = workout.gamificationEnabled,
            enabled = enabled,
            onCheckedChange = { onWorkoutChange(workout.copy(gamificationEnabled = it)) },
        )
        PreferenceSwitchRow(
            label = stringResource(Res.string.settings_weight_suggestions_title),
            checked = workout.weightSuggestionsEnabled,
            enabled = enabled,
            onCheckedChange = { onWorkoutChange(workout.copy(weightSuggestionsEnabled = it)) },
        )
        PreferenceSwitchRow(
            label = stringResource(Res.string.settings_voice_stop_enable),
            supporting = stringResource(Res.string.settings_voice_stop_description),
            checked = workout.voiceStopEnabled,
            enabled = enabled,
            onCheckedChange = { onWorkoutChange(workout.copy(voiceStopEnabled = it)) },
        )
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun LedPreferenceCard(
    profileId: String,
    led: LedPreferences,
    busySections: Set<ProfilePreferenceSection>,
    isConnected: Boolean,
    discoModeActive: Boolean,
    onLedChange: (LedPreferences) -> Long?,
    onUnlockDiscoMode: () -> Long?,
    onDiscoModeToggle: (Boolean) -> Unit,
) {
    val enabled = ProfilePreferenceSection.LED !in busySections
    var tapCount by rememberSaveable(profileId, led.discoModeUnlocked, enabled) {
        mutableIntStateOf(0)
    }
    var firstTapAt by rememberSaveable(profileId, led.discoModeUnlocked, enabled) {
        mutableLongStateOf(0L)
    }
    val schemes = listOf(
        0 to Res.string.profile_led_scheme_blue,
        1 to Res.string.profile_led_scheme_green,
        2 to Res.string.profile_led_scheme_teal,
        3 to Res.string.profile_led_scheme_yellow,
        4 to Res.string.profile_led_scheme_pink,
        5 to Res.string.profile_led_scheme_red,
        6 to Res.string.profile_led_scheme_purple,
        7 to Res.string.profile_led_scheme_none,
    )
    val selectedScheme = normalizedLedSchemeIndex(led.colorScheme, schemes.size)
    val selectedSchemeName = stringResource(schemes[selectedScheme].second)

    PreferenceSection(
        title = stringResource(Res.string.profile_led),
        titleModifier = Modifier
            .clickable(enabled = enabled && !led.discoModeUnlocked) {
                val now = KmpUtils.currentTimeMillis()
                if (firstTapAt == 0L || now - firstTapAt > 2000L) {
                    firstTapAt = now
                    tapCount = 1
                } else {
                    tapCount += 1
                }
                if (tapCount >= 7) {
                    onUnlockDiscoMode()
                    tapCount = 0
                    firstTapAt = 0L
                }
            }
            .heightIn(min = 48.dp)
            .padding(vertical = 8.dp),
    ) {
        // Four to a row keeps every scheme in sight with full-size touch targets.
        FlowRow(
            modifier = Modifier.fillMaxWidth().selectableGroup(),
            horizontalArrangement = Arrangement.SpaceBetween,
            maxItemsInEachRow = 4,
        ) {
            schemes.forEach { (index, labelResource) ->
                val label = stringResource(labelResource)
                val selected = selectedScheme == index
                val schemeDescription = stringResource(Res.string.cd_select_led_scheme, label)
                val scheme = ColorSchemes.ALL[index]
                val isNone = index == ColorSchemes.ALL.lastIndex
                val gradient = Brush.linearGradient(
                    colors = scheme.colors.map { Color(it.r, it.g, it.b) },
                )
                val centerStop = scheme.colors[scheme.colors.size / 2]
                val checkTint = profileInitialsColor(Color(centerStop.r, centerStop.g, centerStop.b))
                val offCrossColor = MaterialTheme.colorScheme.onSurfaceVariant
                Box(
                    modifier = Modifier.size(48.dp)
                        .semantics { contentDescription = schemeDescription }
                        .selectable(
                            selected = selected,
                            enabled = enabled,
                            role = Role.RadioButton,
                            onClick = { onLedChange(led.copy(colorScheme = index)) },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    if (selected) {
                        Box(Modifier.size(46.dp).border(2.dp, MaterialTheme.colorScheme.primary, CircleShape))
                    }
                    Box(
                        modifier = Modifier.size(36.dp)
                            .clip(CircleShape)
                            .then(
                                if (isNone) {
                                    Modifier
                                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                        .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape)
                                } else {
                                    Modifier.background(gradient)
                                },
                            ),
                    )
                    if (isNone) {
                        Canvas(Modifier.size(28.dp)) {
                            drawLine(
                                color = offCrossColor,
                                start = androidx.compose.ui.geometry.Offset(2f, 2f),
                                end = androidx.compose.ui.geometry.Offset(size.width - 2f, size.height - 2f),
                                strokeWidth = 3.dp.toPx(),
                            )
                        }
                    }
                    if (selected && !isNone) {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = null,
                            modifier = Modifier.size(24.dp),
                            tint = checkTint,
                        )
                    }
                }
            }
        }
        PhoenixMutedText(stringResource(Res.string.profile_led_selected_scheme, selectedSchemeName))
        if (led.discoModeUnlocked) {
            PreferenceSwitchRow(
                label = stringResource(Res.string.profile_disco_mode),
                supporting = if (isConnected) {
                    null
                } else {
                    stringResource(Res.string.profile_disco_requires_connection)
                },
                checked = discoModeActive,
                enabled = isConnected,
                onCheckedChange = onDiscoModeToggle,
            )
        }
    }
}

@Composable
private fun VbtPreferenceCard(
    profileId: String,
    vbt: VbtPreferences,
    localSafety: ProfileLocalSafetyPreferences,
    busySections: Set<ProfilePreferenceSection>,
    onVbtChange: (VbtPreferences) -> Long?,
    onRequestAdultsOnlyConfirmation: () -> Unit,
    onUnlockDominatrixMode: () -> Long?,
) {
    val sectionEnabled = ProfilePreferenceSection.VBT !in busySections
    val authoritativeVelocityThreshold = vbt.velocityLossThresholdPercent.toFloat()
    var velocityThresholdDraft by rememberSaveable(profileId, authoritativeVelocityThreshold) {
        mutableFloatStateOf(authoritativeVelocityThreshold)
    }
    LaunchedEffect(profileId, authoritativeVelocityThreshold) {
        velocityThresholdDraft = authoritativeVelocityThreshold
    }
    val dominatrixUnlockEligible = localSafety.adultsOnlyConfirmed && vbt.enabled &&
        vbt.verbalEncouragementEnabled && vbt.vulgarModeEnabled && !vbt.dominatrixModeUnlocked
    var dominatrixTapCount by rememberSaveable(
        profileId,
        dominatrixUnlockEligible,
        vbt.dominatrixModeUnlocked,
    ) { mutableIntStateOf(0) }
    var dominatrixFirstTapAt by rememberSaveable(
        profileId,
        dominatrixUnlockEligible,
        vbt.dominatrixModeUnlocked,
    ) { mutableLongStateOf(0L) }

    PreferenceSection(
        contentPadding = SwitchGroupPadding,
        title = stringResource(Res.string.profile_vbt),
        titleModifier = Modifier.clickable(
            enabled = sectionEnabled && dominatrixUnlockEligible,
        ) {
            val now = KmpUtils.currentTimeMillis()
            if (dominatrixFirstTapAt == 0L || now - dominatrixFirstTapAt > 2000L) {
                dominatrixFirstTapAt = now
                dominatrixTapCount = 1
            } else {
                dominatrixTapCount += 1
            }
            if (dominatrixTapCount >= 7) {
                onUnlockDominatrixMode()
                dominatrixTapCount = 0
                dominatrixFirstTapAt = 0L
            }
        }.heightIn(min = 48.dp).padding(vertical = 8.dp),
    ) {
        PreferenceSwitchRow(
            label = stringResource(Res.string.profile_vbt_enabled),
            checked = vbt.enabled,
            enabled = sectionEnabled,
            onCheckedChange = { onVbtChange(vbtAfterEnabledSelection(vbt, it)) },
        )
        PhoenixMutedText(stringResource(Res.string.profile_vbt_history_note))
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            PreferenceLabel(
                stringResource(Res.string.profile_velocity_loss_threshold),
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "${velocityThresholdDraft.roundToInt()}%",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        ExpressiveSlider(
            value = velocityThresholdDraft,
            onValueChange = { velocityThresholdDraft = it.roundToInt().toFloat() },
            onValueChangeFinished = {
                onVbtChange(
                    vbt.copy(
                        velocityLossThresholdPercent = velocityThresholdDraft.roundToInt(),
                    ),
                )
            },
            valueRange = 10f..50f,
            steps = 39,
            enabled = ProfilePreferenceSection.VBT !in busySections && vbt.enabled,
        )
        PreferenceSwitchRow(
            label = stringResource(Res.string.profile_auto_end_velocity_loss),
            checked = vbt.autoEndOnVelocityLoss,
            enabled = sectionEnabled && vbt.enabled,
            onCheckedChange = { onVbtChange(vbt.copy(autoEndOnVelocityLoss = it)) },
        )
        ChoiceChips(
            label = stringResource(Res.string.profile_default_scaling_basis),
            options = listOf(
                ScalingBasis.MAX_WEIGHT_PR to stringResource(Res.string.profile_pr_max_weight),
                ScalingBasis.MAX_VOLUME_PR to stringResource(Res.string.profile_pr_max_volume),
                ScalingBasis.ESTIMATED_1RM to stringResource(Res.string.profile_pr_estimated_one_rep_max),
            ),
            selected = vbt.defaultScalingBasis,
            enabled = sectionEnabled && vbt.enabled,
            onSelected = { onVbtChange(vbt.copy(defaultScalingBasis = it)) },
        )
        PreferenceSwitchRow(
            label = stringResource(Res.string.settings_verbal_encouragement_title),
            checked = vbt.verbalEncouragementEnabled,
            enabled = sectionEnabled && vbt.enabled,
            onCheckedChange = { requested ->
                onVbtChange(vbtAfterVerbalEncouragementSelection(vbt, requested))
            },
        )
        PreferenceSwitchRow(
            label = stringResource(Res.string.settings_vulgar_mode_title),
            supporting = stringResource(Res.string.settings_vulgar_mode_headphone_warning),
            checked = vbt.vulgarModeEnabled,
            enabled = sectionEnabled && vbt.enabled && vbt.verbalEncouragementEnabled,
            onCheckedChange = { requested ->
                if (requested) {
                    if (localSafety.adultsOnlyConfirmed) {
                        onVbtChange(vbtAfterVulgarModeSelection(vbt, true))
                    } else {
                        onRequestAdultsOnlyConfirmation()
                    }
                } else {
                    onVbtChange(vbtAfterVulgarModeSelection(vbt, false))
                }
            },
        )
        ChoiceChips(
            label = stringResource(Res.string.settings_vulgar_mode_tier_label),
            options = listOf(
                VulgarTier.MILD to stringResource(Res.string.settings_vulgar_mode_tier_mild),
                VulgarTier.STRONG to stringResource(Res.string.settings_vulgar_mode_tier_strong),
                VulgarTier.MIX to stringResource(Res.string.settings_vulgar_mode_tier_mix),
            ),
            selected = vbt.vulgarTier,
            enabled = sectionEnabled && vbt.enabled && vbt.verbalEncouragementEnabled && localSafety.adultsOnlyConfirmed && vbt.vulgarModeEnabled,
            onSelected = { onVbtChange(vbt.copy(vulgarTier = it)) },
        )
        val dominatrixEnabled = localSafety.adultsOnlyConfirmed && vbt.enabled &&
            vbt.verbalEncouragementEnabled && vbt.vulgarModeEnabled &&
            vbt.dominatrixModeUnlocked
        if (vbt.dominatrixModeUnlocked) {
            PreferenceSwitchRow(
                label = stringResource(Res.string.settings_dominatrix_mode_title),
                supporting = stringResource(Res.string.settings_dominatrix_mode_description),
                checked = vbt.dominatrixModeActive,
                enabled = sectionEnabled && dominatrixEnabled,
                onCheckedChange = { onVbtChange(vbt.copy(dominatrixModeActive = it)) },
            )
        }
    }
}

@Composable
private fun SafetyPreferenceCard(
    profileId: String,
    localSafety: ProfileLocalSafetyPreferences,
    voiceStopEnabled: Boolean,
    busySections: Set<ProfilePreferenceSection>,
    onLocalSafetyChange: (ProfileLocalSafetyPreferences) -> Long?,
) {
    val enabled = ProfilePreferenceSection.LOCAL_SAFETY !in busySections
    val authoritativeSafeWord = localSafety.safeWord.orEmpty()
    var safeWordDraft by rememberSaveable(profileId, authoritativeSafeWord) {
        mutableStateOf(authoritativeSafeWord)
    }
    var showCalibrationDialog by rememberSaveable(profileId) { mutableStateOf(false) }
    LaunchedEffect(profileId, authoritativeSafeWord) { safeWordDraft = authoritativeSafeWord }

    PreferenceSection(title = stringResource(Res.string.profile_safety)) {
        OutlinedTextField(
            safeWordDraft,
            { safeWordDraft = it.take(40) },
            modifier = Modifier.fillMaxWidth(),
            enabled = enabled,
            singleLine = true,
            shape = PhoenixActionShape,
            colors = phoenixTextFieldColors(),
            label = { Text(stringResource(Res.string.settings_safe_word_label)) },
            placeholder = { Text(stringResource(Res.string.settings_safe_word_hint)) },
        )
        val calibrate: @Composable (Modifier) -> Unit = { buttonModifier ->
            PhoenixButton(
                label = stringResource(Res.string.settings_calibrate_button),
                onClick = { showCalibrationDialog = true },
                enabled = enabled && safeWordDraft.isNotBlank(),
                height = 56.dp,
                modifier = buttonModifier,
            )
        }
        val save: @Composable (Modifier) -> Unit = { buttonModifier ->
            PhoenixButton(
                label = stringResource(Res.string.action_save),
                onClick = {
                    val normalized = safeWordDraft.trim().takeIf { it.isNotEmpty() }
                    onLocalSafetyChange(
                        localSafety.copy(
                            safeWord = normalized,
                            safeWordCalibrated = localSafety.safeWordCalibrated &&
                                normalized == localSafety.safeWord,
                        ),
                    )
                },
                enabled = enabled,
                style = PhoenixButtonStyle.Primary,
                height = 56.dp,
                modifier = buttonModifier,
            )
        }
        if (isCompactAccessibilityLayout()) {
            calibrate(Modifier.fillMaxWidth())
            save(Modifier.fillMaxWidth())
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing)) {
                calibrate(Modifier.weight(1f))
                save(Modifier.weight(1f))
            }
        }
        if (localSafety.safeWordCalibrated) {
            Text(
                stringResource(Res.string.settings_calibrated_badge),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        } else {
            PhoenixMutedText(stringResource(Res.string.settings_calibrate_first))
        }
    }

    if (showCalibrationDialog && safeWordDraft.isNotBlank()) {
        SafeWordCalibrationDialog(
            safeWord = safeWordDraft.trim(),
            onCalibrated = {
                onLocalSafetyChange(
                    localSafety.copy(
                        safeWord = safeWordDraft.trim(),
                        safeWordCalibrated = true,
                    ),
                )
                showCalibrationDialog = false
            },
            onDismiss = { showCalibrationDialog = false },
        )
    }
}

private val SwitchGroupPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)

/** A titled block of preferences: a Home section title over one settings group. */
@Composable
private fun PreferenceSection(
    title: String,
    titleModifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(14.dp),
    verticalArrangement: Arrangement.Vertical = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing),
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        PhoenixSectionTitle(title, titleModifier.fillMaxWidth())
        PhoenixGroupCard(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = contentPadding,
            verticalArrangement = verticalArrangement,
            content = content,
        )
    }
}

@Composable
private fun PreferenceLabel(text: String, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else 0.38f),
        modifier = modifier,
    )
}

@Composable
private fun PreferenceSwitchRow(
    label: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    supporting: String? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 52.dp)
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Switch,
            ) { onCheckedChange(it) }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            PreferenceLabel(label, enabled = enabled)
            supporting?.let { PhoenixMutedText(it) }
        }
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun <T> ChoiceChips(
    options: List<Pair<T, String>>,
    selected: T,
    enabled: Boolean,
    onSelected: (T) -> Unit,
    label: String? = null,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        label?.let { PreferenceLabel(it, enabled = enabled) }
        FlowRow(
            modifier = Modifier.selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            options.forEach { (value, text) ->
                PhoenixFilterPill(
                    label = text,
                    selected = value == selected,
                    onClick = { onSelected(value) },
                    enabled = enabled,
                    role = Role.RadioButton,
                    maxLines = 2,
                )
            }
        }
    }
}

@Composable
private fun IntegerChoiceRow(
    label: String,
    value: Int,
    options: List<Int>,
    enabled: Boolean,
    valueLabel: @Composable (Int) -> String,
    onSelected: (Int) -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PreferenceLabel(label, modifier = Modifier.weight(1f), enabled = enabled)
        Box {
            OutlinedButton(
                onClick = { expanded = true },
                enabled = enabled,
                modifier = Modifier.heightIn(min = 40.dp),
                shape = CircleShape,
                border = BorderStroke(1.dp, controlBorderColor()),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ),
                contentPadding = PaddingValues(start = 14.dp, end = 8.dp),
            ) {
                Text(valueLabel(value))
                Spacer(Modifier.width(4.dp))
                Icon(
                    imageVector = Icons.Default.ArrowDropDown,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                )
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                options.forEach { option ->
                    DropdownMenuItem(
                        text = { Text(valueLabel(option)) },
                        onClick = {
                            expanded = false
                            onSelected(option)
                        },
                    )
                }
            }
        }
    }
}

private fun displayBodyWeight(bodyWeightKg: Float, unit: WeightUnit): String {
    if (!bodyWeightKg.isFinite() || bodyWeightKg <= 0f) return ""
    val display = if (unit == WeightUnit.LB) UnitConverter.kgToLb(bodyWeightKg) else bodyWeightKg
    return UnitConverter.formatDecimal(display)
}

internal fun coreAfterWeightUnitSelection(
    core: CoreProfilePreferences,
    selectedUnit: WeightUnit,
): CoreProfilePreferences {
    if (selectedUnit == core.weightUnit) return core
    val defaultIncrement = when (selectedUnit) {
        WeightUnit.KG -> Constants.DEFAULT_WEIGHT_INCREMENT_KG
        WeightUnit.LB -> Constants.DEFAULT_WEIGHT_INCREMENT_LB
    }
    return core.copy(weightUnit = selectedUnit, weightIncrement = defaultIncrement)
}

internal fun weightIncrementOptionsFor(weightUnit: WeightUnit): List<Float> = when (weightUnit) {
    WeightUnit.KG -> Constants.WEIGHT_INCREMENT_OPTIONS_KG
    WeightUnit.LB -> Constants.WEIGHT_INCREMENT_OPTIONS_LB
}

internal fun displayedWeightIncrement(core: CoreProfilePreferences): Float =
    core.weightIncrement.takeIf { it >= 0f } ?: when (core.weightUnit) {
        WeightUnit.KG -> Constants.DEFAULT_WEIGHT_INCREMENT_KG
        WeightUnit.LB -> Constants.DEFAULT_WEIGHT_INCREMENT_LB
    }

internal fun vbtAfterEnabledSelection(vbt: VbtPreferences, enabled: Boolean): VbtPreferences =
    if (enabled) {
        vbt.copy(enabled = true)
    } else {
        vbt.copy(enabled = false, dominatrixModeActive = false)
    }

internal fun vbtAfterVerbalEncouragementSelection(
    vbt: VbtPreferences,
    enabled: Boolean,
): VbtPreferences = if (enabled) {
    vbt.copy(verbalEncouragementEnabled = true)
} else {
    vbt.copy(
        verbalEncouragementEnabled = false,
        vulgarModeEnabled = false,
        dominatrixModeActive = false,
    )
}

internal fun vbtAfterVulgarModeSelection(
    vbt: VbtPreferences,
    enabled: Boolean,
): VbtPreferences = if (enabled) {
    vbt.copy(vulgarModeEnabled = true)
} else {
    vbt.copy(vulgarModeEnabled = false, dominatrixModeActive = false)
}

private val bodyWeightDraftPattern = Regex("^\\d{0,3}(\\.\\d{0,2})?$")

/** The field's new draft for [candidate], reading a comma as the decimal point; null rejects the edit. */
internal fun bodyWeightDraftOrNull(candidate: String): String? =
    candidate.trim().replace(',', '.').takeIf { it.matches(bodyWeightDraftPattern) }

internal fun bodyWeightKgForSave(
    authoritativeBodyWeightKg: Float,
    draft: String,
    weightUnit: WeightUnit,
    draftEdited: Boolean,
): Float? {
    if (draft.isBlank()) return null
    val bodyWeightKg = if (draftEdited) {
        val displayWeight = draft.toFloatOrNull() ?: return null
        if (weightUnit == WeightUnit.LB) UnitConverter.lbToKg(displayWeight) else displayWeight
    } else {
        authoritativeBodyWeightKg
    }
    return bodyWeightKg.takeIf { it.isFinite() && it in 20f..300f }
}
