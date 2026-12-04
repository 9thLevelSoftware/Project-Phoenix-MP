package com.devil.phoenixproject.presentation.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.devil.phoenixproject.presentation.util.LocalWindowSizeClass
import com.devil.phoenixproject.presentation.util.isCompactAccessibilityLayout
import org.jetbrains.compose.resources.stringResource
import projectphoenix.shared.generated.resources.*
import projectphoenix.shared.generated.resources.Res

/**
 * Bottom action bar shown during selection mode in RoutineEditorScreen. Cancel lives in the
 * selection header above the list. Each cell keeps its longer spoken name.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SelectionActionBar(
    visible: Boolean,
    selectedCount: Int,
    canAddToSuperset: Boolean,
    canRemoveFromSuperset: Boolean,
    hasExistingSupersets: Boolean,
    onCopy: () -> Unit,
    onDelete: () -> Unit,
    onAddToSuperset: () -> Unit,
    onRemoveFromSuperset: () -> Unit,
    onBulkWeightAdjust: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = visible,
        enter = slideInVertically { it },
        exit = slideOutVertically { it },
        modifier = modifier,
    ) {
        val showAddToSuperset = selectedCount > 0 && (hasExistingSupersets || canAddToSuperset)
        val superset = stringResource(Res.string.routine_editor_batch_superset)
        val unlink = stringResource(Res.string.routine_editor_batch_unlink)
        val weights = stringResource(Res.string.routine_editor_batch_weights)
        val supersetDescription = stringResource(Res.string.add_to_superset)
        val unlinkDescription = stringResource(Res.string.cd_remove_superset)
        val weightsDescription = stringResource(Res.string.cd_adjust_weights)
        val copyDescription = stringResource(Res.string.cd_copy_selected)
        val deleteDescription = stringResource(Res.string.cd_delete_selected)
        // Five columns break words on narrow phones.
        val perRow = if (isCompactAccessibilityLayout() || LocalWindowSizeClass.current.widthDp < 400.dp) 3 else 5
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) {
            FlowRow(
                modifier = Modifier
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .fillMaxWidth()
                    .padding(8.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
                maxItemsInEachRow = perRow,
            ) {
                val item = Modifier.weight(1f)
                fun named(name: String) = item.semantics { contentDescription = name }
                if (showAddToSuperset) {
                    BatchAction(Icons.Default.Link, superset, onAddToSuperset, named(supersetDescription))
                }
                if (canRemoveFromSuperset) {
                    BatchAction(Icons.Default.LinkOff, unlink, onRemoveFromSuperset, named(unlinkDescription))
                }
                BatchAction(Icons.AutoMirrored.Filled.TrendingUp, weights, onBulkWeightAdjust, named(weightsDescription))
                BatchAction(Icons.Default.ContentCopy, stringResource(Res.string.action_copy), onCopy, named(copyDescription))
                BatchAction(
                    Icons.Default.Delete,
                    stringResource(Res.string.action_delete),
                    onDelete,
                    named(deleteDescription),
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}
