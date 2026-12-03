package com.devil.phoenixproject.presentation.screen

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.devil.phoenixproject.domain.model.Exercise
import com.devil.phoenixproject.domain.model.WeightUnit
import com.devil.phoenixproject.domain.model.oneRepMaxInputUnitLabel
import com.devil.phoenixproject.presentation.components.PhoenixActionShape
import com.devil.phoenixproject.presentation.components.PhoenixButton
import com.devil.phoenixproject.presentation.components.PhoenixButtonStyle
import com.devil.phoenixproject.presentation.components.PhoenixMutedText
import com.devil.phoenixproject.presentation.components.PhoenixRowSurface
import com.devil.phoenixproject.presentation.components.PhoenixScreenBackground
import com.devil.phoenixproject.presentation.components.PhoenixScreenDefaults
import com.devil.phoenixproject.presentation.components.PhoenixSectionTitle
import com.devil.phoenixproject.presentation.components.phoenixTextFieldColors
import com.devil.phoenixproject.presentation.util.ResponsiveDimensions
import com.devil.phoenixproject.ui.theme.Spacing
import com.devil.phoenixproject.util.KmpUtils
import com.devil.phoenixproject.util.UnitConverter
import org.jetbrains.compose.resources.stringResource
import projectphoenix.shared.generated.resources.*
import projectphoenix.shared.generated.resources.Res

/**
 * One Rep Max Input Screen
 *
 * Displayed when user selects the 5/3/1 (Wendler) template to collect
 * their 1RM values for the main lifts.
 *
 * @param mainLiftNames List of exercise names that need 1RM input (e.g., ["Bench Press", "Squat", "Shoulder Press", "Deadlift"])
 * @param exerciseByName Resolved exercise metadata used to label combined-load inputs safely
 * @param existingOneRepMaxValues Pre-fill values from stored data (exercise name to 1RM in kg)
 * @param weightUnit User's preferred weight unit (KG or LB)
 * @param kgToDisplay Conversion function from kg to display unit
 * @param displayToKg Conversion function from display unit back to kg
 * @param onConfirm Callback with exercise name to 1RM mapping (always in kg) when user continues
 * @param onCancel Callback when user cancels
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OneRepMaxInputScreen(
    mainLiftNames: List<String>,
    exerciseByName: Map<String, Exercise?> = emptyMap(),
    existingOneRepMaxValues: Map<String, Float> = emptyMap(),
    weightUnit: WeightUnit = WeightUnit.KG,
    kgToDisplay: (Float, WeightUnit) -> Float = { kg, unit -> if (unit == WeightUnit.LB) UnitConverter.kgToLb(kg) else kg },
    displayToKg: (Float, WeightUnit) -> Float = { display, unit -> if (unit == WeightUnit.LB) display / UnitConverter.KG_TO_LB else display },
    onConfirm: (Map<String, Float>) -> Unit,
    onCancel: () -> Unit,
) {
    // Unit label based on user preference
    val unitLabel = stringResource(if (weightUnit == WeightUnit.LB) Res.string.label_lbs else Res.string.label_kg)
    // State: Map of exercise name to text input value (displayed in user's preferred unit)
    val inputValues = remember(existingOneRepMaxValues, exerciseByName, weightUnit) {
        mutableStateMapOf<String, String>().apply {
            // Initialize with existing values converted to display unit
            mainLiftNames.forEach { name ->
                val existingValueKg = existingOneRepMaxValues[name]
                if (existingValueKg != null && existingValueKg > 0f) {
                    // Convert from kg to display unit without truncating fractional loads
                    val displayValue = kgToDisplay(existingValueKg, weightUnit)
                    val formatted = if (kotlin.math.abs(displayValue - displayValue.toInt()) < 0.05f) {
                        displayValue.toInt().toString()
                    } else {
                        KmpUtils.formatFloat(displayValue, 1)
                    }
                    put(name, formatted)
                } else {
                    put(name, "")
                }
            }
        }
    }

    // Track validation errors
    val validationErrors = remember { mutableStateMapOf<String, Boolean>() }

    // Check if at least one value is entered and all non-empty values are valid
    val hasAtLeastOneValue = inputValues.values.any { it.isNotBlank() }
    val allValidOrEmpty = inputValues.all { (_, value) ->
        value.isBlank() || (value.toFloatOrNull()?.let { it > 0f && it.isFinite() } == true)
    }
    val canContinue = hasAtLeastOneValue && allValidOrEmpty

    val contentMaxWidth = ResponsiveDimensions.contentMaxWidth()
    val widthModifier = if (contentMaxWidth != null) {
        Modifier.widthIn(max = contentMaxWidth).fillMaxWidth()
    } else {
        Modifier.fillMaxWidth()
    }

    val submit = {
        // Parse valid inputs and convert back to kg, use 0 for empty
        val oneRepMaxValues = inputValues.mapNotNull { (name, value) ->
            val displayValue = value.toFloatOrNull()
            if (displayValue != null && displayValue > 0) {
                // Convert display value back to kg for storage
                val kgValue = displayToKg(displayValue, weightUnit)
                name to kgValue
            } else if (value.isBlank()) {
                name to 0f
            } else {
                null
            }
        }.toMap()
        onConfirm(oneRepMaxValues)
    }

    // Use Column with weight(1f) scroll area + docked bottom bar (zero overlap at large font scales)
    PhoenixScreenBackground {
        Column(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.TopCenter,
            ) {
                Column(
                    modifier = widthModifier
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = PhoenixScreenDefaults.HorizontalPadding, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    // Title
                    Text(
                        text = stringResource(Res.string.orm_input_title),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    // Header with instructions
                    Column(verticalArrangement = Arrangement.spacedBy(Spacing.extraSmall)) {
                        PhoenixMutedText(stringResource(Res.string.orm_input_subtitle_1))
                        PhoenixMutedText(stringResource(Res.string.orm_input_subtitle_2))
                    }

                    // One row per lift
                    Column(verticalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing)) {
                        mainLiftNames.forEach { exerciseName ->
                            OneRepMaxInputField(
                                exerciseName = exerciseName,
                                value = inputValues[exerciseName] ?: "",
                                onValueChange = { newValue ->
                                    inputValues[exerciseName] = newValue
                                    // Validate input
                                    val isValid = newValue.isBlank() || newValue.toFloatOrNull() != null
                                    validationErrors[exerciseName] = !isValid
                                },
                                isError = validationErrors[exerciseName] == true,
                                unitLabel = exerciseByName[exerciseName].oneRepMaxInputUnitLabel(unitLabel),
                            )
                        }
                    }

                    // Help text
                    Column {
                        PhoenixSectionTitle(stringResource(Res.string.orm_input_what_is_title))
                        PhoenixMutedText(stringResource(Res.string.orm_input_what_is_body))
                    }
                }
            }

            // Bottom action bar
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    modifier = widthModifier
                        .navigationBarsPadding()
                        .padding(horizontal = PhoenixScreenDefaults.HorizontalPadding, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing),
                ) {
                    PhoenixButton(
                        label = stringResource(Res.string.rest_continue),
                        onClick = submit,
                        modifier = Modifier.fillMaxWidth(),
                        style = PhoenixButtonStyle.Primary,
                        enabled = canContinue,
                        height = 60.dp,
                    )
                    val cancel: @Composable (Modifier) -> Unit = { modifier ->
                        PhoenixButton(
                            label = stringResource(Res.string.action_cancel),
                            onClick = onCancel,
                            modifier = modifier,
                            height = 60.dp,
                        )
                    }
                    val skip: @Composable (Modifier) -> Unit = { modifier ->
                        PhoenixButton(
                            label = stringResource(Res.string.orm_input_skip_for_now),
                            // Continue with zeros for all lifts
                            onClick = { onConfirm(mainLiftNames.associateWith { 0f }) },
                            modifier = modifier,
                            icon = Icons.Default.SkipNext,
                            height = 60.dp,
                        )
                    }
                    // Side by side as drawn; stacked where half a line would break a label apart.
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        val stacked = maxWidth < 340.dp || LocalDensity.current.fontScale > 1.15f
                        Column(verticalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing)) {
                            if (stacked) {
                                skip(Modifier.fillMaxWidth())
                                cancel(Modifier.fillMaxWidth())
                            } else {
                                Row(
                                    modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Max),
                                    horizontalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing),
                                ) {
                                    cancel(Modifier.weight(1f).fillMaxHeight())
                                    skip(Modifier.weight(1f).fillMaxHeight())
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * One lift: its name, a compact weight field with the unit inside, and any error below.
 */
@Composable
private fun OneRepMaxInputField(
    exerciseName: String,
    value: String,
    onValueChange: (String) -> Unit,
    isError: Boolean,
    unitLabel: String = "kg",
) {
    // The field takes its own line when the name would be squeezed, or the unit is a phrase.
    val stacked = LocalDensity.current.fontScale > 1.15f || unitLabel.length > 4
    PhoenixRowSurface(shape = MaterialTheme.shapes.medium) {
        Column(
            modifier = Modifier.padding(start = 14.dp, top = 10.dp, end = 10.dp, bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(Spacing.extraSmall),
        ) {
            val name: @Composable (Modifier) -> Unit = { modifier ->
                Text(
                    text = exerciseName,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = modifier,
                )
            }
            val field: @Composable (Modifier) -> Unit = { modifier ->
                OutlinedTextField(
                    value = value,
                    onValueChange = onValueChange,
                    placeholder = { Text(stringResource(Res.string.orm_placeholder), maxLines = 1) },
                    suffix = { Text(unitLabel, style = MaterialTheme.typography.labelLarge) },
                    modifier = modifier,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    isError = isError,
                    textStyle = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    shape = PhoenixActionShape,
                    colors = phoenixTextFieldColors(),
                )
            }
            if (stacked) {
                name(Modifier)
                field(Modifier.fillMaxWidth())
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    name(Modifier.weight(1f))
                    field(Modifier.width(150.dp))
                }
            }
            if (isError) {
                Text(
                    text = stringResource(Res.string.enter_valid_number),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    textAlign = TextAlign.End,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}
