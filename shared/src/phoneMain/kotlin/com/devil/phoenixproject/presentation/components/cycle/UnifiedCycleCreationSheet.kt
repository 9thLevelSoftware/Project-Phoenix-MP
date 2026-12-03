package com.devil.phoenixproject.presentation.components.cycle

import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.shape.CircleShape
import com.devil.phoenixproject.presentation.components.PhoenixSectionTitle
import com.devil.phoenixproject.presentation.components.PhoenixScreenDefaults
import com.devil.phoenixproject.presentation.components.PhoenixMutedText
import com.devil.phoenixproject.presentation.components.PhoenixButton
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.devil.phoenixproject.domain.model.CycleTemplates
import com.devil.phoenixproject.domain.model.CycleTemplate
import com.devil.phoenixproject.presentation.components.PhoenixSheetHeader
import org.jetbrains.compose.resources.stringResource
import projectphoenix.shared.generated.resources.*
import projectphoenix.shared.generated.resources.Res

/**
 * Bottom sheet for creating training cycles.
 * Offers prebuilt templates or a custom cycle starting from scratch.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UnifiedCycleCreationSheet(
    onSelectTemplate: (CycleTemplate) -> Unit,
    onCreateCustom: () -> Unit,
    onDismiss: () -> Unit,
    sheetState: SheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
) {

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        // The page colour, darker or lighter than every control so they stay visible in both themes.
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        CycleCreationContent(onSelectTemplate, onCreateCustom, onDismiss)
    }
}

@Composable
internal fun CycleCreationContent(
    onSelectTemplate: (CycleTemplate) -> Unit,
    onCreateCustom: () -> Unit,
    onDismiss: () -> Unit,
) {
    val templates = remember { CycleTemplates.all() }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(bottom = 24.dp),
    ) {
        PhoenixSheetHeader(
            title = stringResource(Res.string.cycle_create_sheet_title),
            subtitle = stringResource(Res.string.cycle_create_sheet_subtitle),
            onClose = onDismiss,
        )

        Column(
            modifier = Modifier.padding(horizontal = PhoenixScreenDefaults.HorizontalPadding),
            verticalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.SectionSpacing),
        ) {
            Column {
                PhoenixSectionTitle(stringResource(Res.string.cycle_create_templates_header))
                Column(verticalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing)) {
                    templates.forEach { template ->
                        TemplateCard(
                            template = template,
                            onClick = { onSelectTemplate(template) },
                        )
                    }
                }
            }

            Column {
                PhoenixSectionTitle(stringResource(Res.string.cycle_create_or_scratch))
                PhoenixButton(
                    label = stringResource(Res.string.cycle_create_custom_button),
                    onClick = onCreateCustom,
                    modifier = Modifier.fillMaxWidth(),
                    icon = Icons.Default.Add,
                    height = 60.dp,
                )
            }
        }
    }
}

/**
 * Template card displaying template name, description, day breakdown, and 1RM badge if required.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TemplateCard(template: CycleTemplate, onClick: () -> Unit) {
    val restBadgeLabel = stringResource(Res.string.cycles_rest_badge)
    // Build day breakdown string (e.g., "Day 1: Push A, Day 2: Pull A, ...")
    val dayBreakdown = template.days.joinToString(" / ") { day ->
        if (day.isRestDay) restBadgeLabel else (day.routine?.name ?: day.name)
    }

    CycleSheetRow(onClick = onClick, chevronDescription = stringResource(Res.string.cd_select_template)) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = template.name,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
            )
            if (template.requiresOneRepMax) {
                TemplateBadge(
                    stringResource(Res.string.config_meta_1rm),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.22f),
                    ink = MaterialTheme.colorScheme.primary,
                )
            }
            TemplateBadge(
                stringResource(Res.string.day_count_other, template.days.size),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                ink = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        PhoenixMutedText(template.description, modifier = Modifier.padding(top = 4.dp))
        Text(
            text = dayBreakdown,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

@Composable
private fun TemplateBadge(text: String, color: Color, ink: Color) {
    Surface(color = color, contentColor = ink, shape = CircleShape) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelSmall,
        )
    }
}
