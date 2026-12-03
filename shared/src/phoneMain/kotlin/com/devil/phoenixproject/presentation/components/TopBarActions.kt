package com.devil.phoenixproject.presentation.components

import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Actions the current screen adds to the shell's top bar. Each screen owns its own entry, so a
 * screen leaving after the next one has arrived cannot remove the newcomer's actions.
 */
@Stable
class TopBarActionsState {
    private val entries = mutableStateListOf<TopBarActionsEntry>()

    /** The most recently registered actions, or null when no screen has any. */
    val current: (@Composable RowScope.() -> Unit)?
        get() = entries.lastOrNull()?.content

    /** Whether the current actions leave the shell's sync status in place beside them. */
    val keepsSyncStatus: Boolean
        get() = entries.lastOrNull()?.keepsSyncStatus == true

    internal fun add(entry: TopBarActionsEntry) {
        entries.add(entry)
    }

    internal fun remove(entry: TopBarActionsEntry) {
        entries.remove(entry)
    }
}

internal class TopBarActionsEntry(val keepsSyncStatus: Boolean, val content: @Composable RowScope.() -> Unit)

val LocalTopBarActions = staticCompositionLocalOf<TopBarActionsState?> { null }

/**
 * The shell's screen-dependent actions: the current screen's own, plus [syncStatus] when the screen
 * has none or leaves room for it.
 */
@Composable
fun RowScope.ShellScreenActions(state: TopBarActionsState, syncStatus: @Composable () -> Unit) {
    state.current?.invoke(this)
    if (state.current == null || state.keepsSyncStatus) syncStatus()
}

/**
 * Shows [content] in the shell's top bar while the caller stays in composition. The actions take the
 * sync status icon's room unless [keepsSyncStatus] says there is room for both.
 */
@Composable
fun TopBarActions(keepsSyncStatus: Boolean = false, content: @Composable RowScope.() -> Unit) {
    val state = LocalTopBarActions.current ?: return
    val latest by rememberUpdatedState(content)
    val entry = remember { TopBarActionsEntry(keepsSyncStatus) { latest() } }
    DisposableEffect(state, entry) {
        state.add(entry)
        onDispose { state.remove(entry) }
    }
}
