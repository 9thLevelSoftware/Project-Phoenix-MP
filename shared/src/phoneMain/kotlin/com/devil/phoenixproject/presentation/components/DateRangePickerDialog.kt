package com.devil.phoenixproject.presentation.components

import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.Icons
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.devil.phoenixproject.util.KmpUtils
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import projectphoenix.shared.generated.resources.*
import projectphoenix.shared.generated.resources.Res

/**
 * Date range options for export filtering
 */
private enum class DateRangeOption(val labelRes: StringResource, val daysBack: Int?) {
    ALL_TIME(Res.string.date_range_all_time, null),
    LAST_7_DAYS(Res.string.date_range_last_7_days, 7),
    LAST_30_DAYS(Res.string.date_range_last_30_days, 30),
    LAST_90_DAYS(Res.string.date_range_last_90_days, 90),
    THIS_YEAR(Res.string.date_range_this_year, 365),
}

/**
 * Dialog for selecting a date range for export filtering.
 * Provides preset ranges.
 */
@Composable
fun DateRangePickerDialog(
    onDateRangeSelected: (startDate: Long?, endDate: Long?) -> Unit,
    onDismiss: () -> Unit,
    filterRecordCount: (startDate: Long?, endDate: Long?) -> Int,
) {
    var selectedOption by remember { mutableStateOf(DateRangeOption.ALL_TIME) }

    // Calculate dates based on selection
    val currentTime = remember { KmpUtils.currentTimeMillis() }
    val (startDate, endDate) = remember(selectedOption) {
        when (selectedOption) {
            DateRangeOption.ALL_TIME -> null to null

            else -> {
                val daysBack = selectedOption.daysBack ?: 0
                val start = currentTime - (daysBack.toLong() * 24 * 60 * 60 * 1000)
                start to null
            }
        }
    }

    // Calculate preview count
    val previewCount = remember(selectedOption, startDate, endDate) {
        filterRecordCount(startDate, endDate)
    }

    PhoenixModalDialogFrame(
        title = stringResource(Res.string.date_range_select_title),
        onDismiss = onDismiss,
        confirmLabel = stringResource(Res.string.action_export),
        onConfirm = { onDateRangeSelected(startDate, endDate) },
        dismissLabel = stringResource(Res.string.action_cancel),
        confirmEnabled = previewCount > 0,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(Icons.Default.CalendarMonth, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            PhoenixMutedText(stringResource(Res.string.date_range_choose_period), modifier = Modifier.weight(1f))
        }
        Column(Modifier.selectableGroup()) {
            DateRangeOption.entries.forEach { option ->
                DateRangeOptionRow(
                    option = option,
                    isSelected = selectedOption == option,
                    onClick = { selectedOption = option },
                )
            }
        }
        // Preview count
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(Res.string.date_range_workouts_to_export),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            Text(
                "$previewCount",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
private fun DateRangeOptionRow(option: DateRangeOption, isSelected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(MaterialTheme.shapes.small)
            .selectable(selected = isSelected, role = Role.RadioButton, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        RadioButton(selected = isSelected, onClick = null)
        Text(
            text = stringResource(option.labelRes),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
        )
    }
}
