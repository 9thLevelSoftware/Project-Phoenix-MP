package com.devil.phoenixproject.presentation.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.Icons
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.devil.phoenixproject.data.auth.OAuthProvider
import com.devil.phoenixproject.data.sync.AccountSwitchChoice
import com.devil.phoenixproject.data.sync.AuthEvent
import com.devil.phoenixproject.data.sync.SyncState
import com.devil.phoenixproject.presentation.components.PhoenixDialogButton
import com.devil.phoenixproject.presentation.components.PhoenixDialogActions
import com.devil.phoenixproject.presentation.components.AppleIcon
import com.devil.phoenixproject.presentation.components.DestructiveConfirmDialog
import com.devil.phoenixproject.presentation.components.GoogleIcon
import com.devil.phoenixproject.presentation.components.LoadingIndicator
import com.devil.phoenixproject.presentation.components.LoadingIndicatorSize
import com.devil.phoenixproject.presentation.components.PhoenixActionShape
import com.devil.phoenixproject.presentation.components.PhoenixButton
import com.devil.phoenixproject.presentation.components.PhoenixButtonStyle
import com.devil.phoenixproject.presentation.components.PhoenixMutedText
import com.devil.phoenixproject.presentation.components.PhoenixNavRow
import com.devil.phoenixproject.presentation.components.PhoenixRowSurface
import com.devil.phoenixproject.presentation.components.PhoenixScreenBackground
import com.devil.phoenixproject.presentation.components.PhoenixScreenDefaults
import com.devil.phoenixproject.presentation.components.PhoenixSectionTitle
import com.devil.phoenixproject.presentation.components.PhoenixStatusDot
import com.devil.phoenixproject.presentation.components.phoenixTextFieldColors
import com.devil.phoenixproject.presentation.util.isCompactAccessibilityLayout
import com.devil.phoenixproject.ui.sync.LinkAccountUiState
import com.devil.phoenixproject.ui.sync.LinkAccountViewModel
import com.devil.phoenixproject.ui.theme.AccessibilityTheme
import com.devil.phoenixproject.util.KmpUtils
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import projectphoenix.shared.generated.resources.*
import projectphoenix.shared.generated.resources.account_switch_exclude_all
import projectphoenix.shared.generated.resources.account_switch_message
import projectphoenix.shared.generated.resources.account_switch_title
import projectphoenix.shared.generated.resources.account_switch_upload_never_synced
import projectphoenix.shared.generated.resources.action_login
import projectphoenix.shared.generated.resources.auth_apple
import projectphoenix.shared.generated.resources.auth_apple_failed
import projectphoenix.shared.generated.resources.auth_google
import projectphoenix.shared.generated.resources.auth_google_failed
import projectphoenix.shared.generated.resources.auth_or_continue_with
import projectphoenix.shared.generated.resources.delete_portal_account
import projectphoenix.shared.generated.resources.delete_portal_account_caption
import projectphoenix.shared.generated.resources.label_email
import projectphoenix.shared.generated.resources.label_password
import projectphoenix.shared.generated.resources.label_premium
import projectphoenix.shared.generated.resources.last_synced
import projectphoenix.shared.generated.resources.never_synced
import projectphoenix.shared.generated.resources.ownership_conflict_action
import projectphoenix.shared.generated.resources.ownership_conflict_message
import projectphoenix.shared.generated.resources.ownership_conflict_title
import projectphoenix.shared.generated.resources.Res
import projectphoenix.shared.generated.resources.sync_now
import projectphoenix.shared.generated.resources.sync_paused_subscription_required
import projectphoenix.shared.generated.resources.syncing
import projectphoenix.shared.generated.resources.unlink_account

/**
 * Account deletion lives on the portal (F-080, owner decision: no in-app deletion).
 * `/profile` hosts the Danger Zone flow with its 30-day grace period.
 */
internal const val PORTAL_ACCOUNT_DELETION_URL = "https://phoenix-portal.com/profile"

@Composable
internal fun AccountSwitchDialog(
    previousUserLabel: String,
    newUserLabel: String,
    onUploadNeverSynced: () -> Unit,
    onExcludeAllExisting: () -> Unit,
) {
    AlertDialog(
        // Choice is required: sync stays paused until one is picked.
        onDismissRequest = { },
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
        ),
        title = { Text(stringResource(Res.string.account_switch_title)) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(Res.string.account_switch_message, newUserLabel, previousUserLabel))
            }
        },
        confirmButton = {
            // Both choices are consequential, so each gets a full-width block.
            PhoenixDialogActions(
                confirmLabel = stringResource(Res.string.account_switch_upload_never_synced),
                onConfirm = onUploadNeverSynced,
                modifier = Modifier.fillMaxWidth(),
                dismissLabel = stringResource(Res.string.account_switch_exclude_all),
                onDismiss = onExcludeAllExisting,
                stacked = true,
            )
        },
    )
}

@Composable
internal fun OwnershipConflictDialog(
    message: String,
    onStopUploading: () -> Unit,
) {
    AlertDialog(
        // Terminal until the recovery action is taken.
        onDismissRequest = { },
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
        ),
        title = { Text(stringResource(Res.string.ownership_conflict_title)) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(Res.string.ownership_conflict_message, message))
            }
        },
        confirmButton = {
            PhoenixDialogButton(
                label = stringResource(Res.string.ownership_conflict_action),
                onClick = onStopUploading,
                modifier = Modifier.fillMaxWidth(),
            )
        },
    )
}

@Composable
fun LinkAccountScreen() {
    // Get ViewModel from Koin - rememberKoinInject ensures stable instance across recompositions
    val viewModel: LinkAccountViewModel = koinInject()

    // Cancel pending coroutines when the screen leaves composition
    // Use rememberUpdatedState to capture the current viewModel for disposal
    val currentViewModel by rememberUpdatedState(viewModel)
    DisposableEffect(Unit) {
        onDispose {
            currentViewModel.clear()
        }
    }

    val uiState by viewModel.uiState.collectAsState()
    val isAuthenticated by viewModel.isAuthenticated.collectAsState()
    val currentUser by viewModel.currentUser.collectAsState()
    val syncState by viewModel.syncState.collectAsState()
    val lastSyncTime by viewModel.lastSyncTime.collectAsState()
    var showUnlinkConfirmDialog by remember { mutableStateOf(false) }

    when (val state = syncState) {
        is SyncState.AccountMismatch -> AccountSwitchDialog(
            previousUserLabel = state.previousUserLabel,
            newUserLabel = state.newUserLabel,
            onUploadNeverSynced = {
                viewModel.resolveAccountMismatch(AccountSwitchChoice.UPLOAD_NEVER_SYNCED)
            },
            onExcludeAllExisting = {
                viewModel.resolveAccountMismatch(AccountSwitchChoice.EXCLUDE_ALL_EXISTING)
            },
        )
        is SyncState.OwnershipConflict -> OwnershipConflictDialog(
            message = state.message,
            onStopUploading = { viewModel.stopUploadingPreSwitchData() },
        )
        else -> Unit
    }

    val snackbarHostState = remember { SnackbarHostState() }

    // Observe auth events for user feedback
    LaunchedEffect(Unit) {
        viewModel.authEvents.collect { event ->
            when (event) {
                is AuthEvent.SessionExpired -> {
                    snackbarHostState.showSnackbar(getString(Res.string.link_session_expired, event.reason))
                }

                is AuthEvent.RefreshFailed -> {
                    val message = getString(
                        if (event.isRecoverable) {
                            Res.string.link_connection_issue
                        } else {
                            Res.string.link_sign_in_again
                        },
                    )
                    snackbarHostState.showSnackbar(message)
                }

                AuthEvent.LoggedOut -> {
                    // Navigation handled elsewhere
                }
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        PhoenixScreenBackground {
            // A scrolling column, so the account rows stay reachable on short screens
            // (landscape, small displays, large font scale).
            Column(
                modifier = Modifier
                    .widthIn(max = PhoenixScreenDefaults.MaxContentWidth)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(PhoenixScreenDefaults.ContentPadding),
                verticalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.SectionSpacing),
            ) {
                if (isAuthenticated && currentUser != null) {
                    // Logged in state
                    LinkedAccountContent(
                        user = currentUser!!,
                        syncState = syncState,
                        lastSyncTime = lastSyncTime,
                        onSync = { viewModel.sync() },
                        onForceFullResync = { viewModel.forceFullResync() },
                        onRequestLogout = { showUnlinkConfirmDialog = true },
                    )
                } else {
                    // Login form (sign up happens via Phoenix Portal). Strings
                    // are read here so they can be passed to the ViewModel as
                    // localized fallbacks — VMs in this project don't have
                    // direct access to compose-resources.
                    val googleFailedFallback = stringResource(Res.string.auth_google_failed)
                    val appleFailedFallback = stringResource(Res.string.auth_apple_failed)
                    LoginForm(
                        uiState = uiState,
                        onLogin = { email, password -> viewModel.login(email, password) },
                        onGoogleLogin = { viewModel.loginWithGoogle(googleFailedFallback) },
                        onAppleLogin = { viewModel.loginWithApple(appleFailedFallback) },
                        onClearError = { viewModel.clearError() },
                    )
                }
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }

    if (showUnlinkConfirmDialog) {
        val accountLabel = currentUser?.email?.takeIf { it.isNotBlank() }
            ?: stringResource(Res.string.link_this_portal_account)
        DestructiveConfirmDialog(
            title = stringResource(Res.string.unlink_account),
            message = stringResource(Res.string.link_unlink_confirm_message, accountLabel),
            confirmText = stringResource(Res.string.unlink_account),
            onConfirm = {
                showUnlinkConfirmDialog = false
                viewModel.logout()
            },
            onDismiss = { showUnlinkConfirmDialog = false },
        )
    }
}

@Composable
private fun LinkedAccountContent(
    user: com.devil.phoenixproject.data.sync.PortalUser,
    syncState: SyncState,
    lastSyncTime: Long,
    onSync: () -> Unit,
    onForceFullResync: () -> Unit,
    onRequestLogout: () -> Unit,
) {
    val syncing = syncState is SyncState.Syncing || syncState is SyncState.SyncingWithProgress
    val dotColor = when (syncState) {
        is SyncState.Error,
        is SyncState.NotAuthenticated,
        is SyncState.NotPremium,
        is SyncState.AccountMismatch,
        is SyncState.OwnershipConflict,
        -> MaterialTheme.colorScheme.error
        is SyncState.PartialSuccess -> AccessibilityTheme.colors.warning
        else -> AccessibilityTheme.colors.success
    }
    val stackPremium = isCompactAccessibilityLayout()

    Column {
        PhoenixSectionTitle(stringResource(Res.string.link_linked_account))
        Column(verticalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing)) {
            // Not an activity row: sync errors and progress must wrap in full.
            PhoenixRowSurface {
                Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    PhoenixStatusDot(dotColor)
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = user.email,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                        user.displayName?.let { name -> PhoenixMutedText(name) }
                        ProvideTextStyle(MaterialTheme.typography.bodySmall) {
                            CompositionLocalProvider(
                                LocalContentColor provides MaterialTheme.colorScheme.onSurfaceVariant,
                            ) {
                                SyncStatus(syncState, lastSyncTime)
                            }
                        }
                        if (user.isPremium && stackPremium) {
                            PremiumPill(modifier = Modifier.padding(top = 8.dp))
                        }
                    }
                    if (user.isPremium && !stackPremium) {
                        Spacer(modifier = Modifier.width(8.dp))
                        PremiumPill()
                    }
                }
            }
            PhoenixButton(
                label = stringResource(Res.string.sync_now),
                onClick = onSync,
                modifier = Modifier.fillMaxWidth(),
                style = PhoenixButtonStyle.Primary,
                icon = Icons.Default.Sync,
                enabled = !syncing,
            )
        }
    }

    Column {
        PhoenixSectionTitle(stringResource(Res.string.link_account_section))
        Column(verticalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing)) {
            // Force full resync option for when delta sync misses data
            PhoenixNavRow(
                title = stringResource(Res.string.link_force_full_resync),
                onClick = onForceFullResync,
                leadingIcon = Icons.Default.Sync,
                enabled = !syncing,
            )
            val uriHandler = LocalUriHandler.current
            PhoenixNavRow(
                title = stringResource(Res.string.delete_portal_account),
                onClick = { runCatching { uriHandler.openUri(PORTAL_ACCOUNT_DELETION_URL) } },
                detail = stringResource(Res.string.delete_portal_account_caption),
                leadingIcon = Icons.Default.Person,
                endIcon = Icons.AutoMirrored.Filled.OpenInNew,
            )
            PhoenixButton(
                label = stringResource(Res.string.unlink_account),
                onClick = onRequestLogout,
                modifier = Modifier.fillMaxWidth(),
                style = PhoenixButtonStyle.Destructive,
                icon = Icons.Default.LinkOff,
            )
        }
    }
}

@Composable
private fun PremiumPill(modifier: Modifier = Modifier) {
    Surface(modifier = modifier, shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Text(
            text = stringResource(Res.string.label_premium),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun SyncStatus(syncState: SyncState, lastSyncTime: Long) {
    // Sync status
    when (syncState) {
        is SyncState.Syncing -> {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp))
            Text(stringResource(Res.string.syncing))
        }

        is SyncState.SyncingWithProgress -> {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp))
            Text(stringResource(Res.string.link_syncing_progress, syncState.pagesProcessed, syncState.entitiesFetched))
        }

        is SyncState.Success -> {
            Text(stringResource(Res.string.last_synced, formatSyncTimestamp(syncState.syncTime)))
        }

        is SyncState.Error -> {
            Text(
                text = stringResource(Res.string.link_sync_error, syncState.message),
                color = MaterialTheme.colorScheme.error,
            )
        }

        is SyncState.NotPremium -> SyncPausedStatus(lastSyncTime)

        is SyncState.NotAuthenticated -> {
            Text(
                text = stringResource(Res.string.link_auth_failed),
                color = MaterialTheme.colorScheme.error,
            )
        }

        is SyncState.Idle -> {
            if (lastSyncTime > 0) {
                Text(stringResource(Res.string.last_synced, formatSyncTimestamp(lastSyncTime)))
            } else {
                Text(stringResource(Res.string.never_synced))
            }
        }

        is SyncState.PartialSuccess -> {
            Text(
                text = stringResource(
                    Res.string.link_sync_partial,
                    syncState.pullError ?: stringResource(Res.string.link_unknown_error),
                ),
                color = AccessibilityTheme.colors.warning,
            )
        }

        is SyncState.AccountMismatch -> {
            Text(
                text = stringResource(Res.string.link_sync_paused_other_account),
                color = MaterialTheme.colorScheme.error,
            )
        }

        is SyncState.OwnershipConflict -> {
            Text(
                text = stringResource(Res.string.link_upload_refused, syncState.message),
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

/** "Sync paused — subscription required", with the last successful sync kept as secondary text. */
@Composable
private fun SyncPausedStatus(lastSyncTime: Long) {
    Text(
        text = stringResource(Res.string.sync_paused_subscription_required),
        color = MaterialTheme.colorScheme.error,
    )
    if (lastSyncTime > 0) {
        Text(
            text = stringResource(Res.string.last_synced, formatSyncTimestamp(lastSyncTime)),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun LoginForm(
    uiState: LinkAccountUiState,
    onLogin: (String, String) -> Unit,
    onGoogleLogin: () -> Unit,
    onAppleLogin: () -> Unit,
    onClearError: () -> Unit,
) {
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }

    PhoenixMutedText(stringResource(Res.string.link_login_subtitle))

    Column {
        PhoenixSectionTitle(stringResource(Res.string.action_login))
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(
                value = email,
                onValueChange = {
                    email = it
                    onClearError()
                },
                label = { Text(stringResource(Res.string.label_email)) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                shape = PhoenixActionShape,
                colors = phoenixTextFieldColors(),
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
            )

            OutlinedTextField(
                value = password,
                onValueChange = {
                    password = it
                    onClearError()
                },
                label = { Text(stringResource(Res.string.label_password)) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                shape = PhoenixActionShape,
                colors = phoenixTextFieldColors(),
                singleLine = true,
                visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                trailingIcon = {
                    IconButton(onClick = { showPassword = !showPassword }) {
                        Icon(
                            imageVector = if (showPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                            contentDescription = stringResource(
                                if (showPassword) Res.string.link_cd_hide_password else Res.string.link_cd_show_password,
                            ),
                        )
                    }
                },
            )

            // Error message
            if (uiState is LinkAccountUiState.Error) {
                Text(
                    text = uiState.message,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
            }

            PhoenixButton(
                label = stringResource(Res.string.action_login),
                onClick = { onLogin(email, password) },
                modifier = Modifier.fillMaxWidth(),
                style = PhoenixButtonStyle.Primary,
                enabled = email.isNotBlank() && password.isNotBlank(),
                loading = uiState is LinkAccountUiState.Loading,
            )
        }
    }

    // OAuth sign-in. Reuses the same Supabase GoTrue backend the web
    // portal uses, so a user who signed up on the portal via Google /
    // Apple lands in the same account here — no separate provisioning.
    // Sign-up stays on the web, so this surface is sign-in-only.
    Column {
        PhoenixSectionTitle(stringResource(Res.string.auth_or_continue_with))

        // Track which provider (if any) initiated the active load so we
        // can render an inline spinner inside that specific button —
        // otherwise the user sees three dimmed buttons with no feedback
        // while the system browser warms up.
        val loadingProvider = (uiState as? LinkAccountUiState.Loading)?.provider
        val anyLoading = uiState is LinkAccountUiState.Loading

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing),
            verticalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing),
            maxItemsInEachRow = if (isCompactAccessibilityLayout()) 1 else 2,
        ) {
            PhoenixButton(
                label = stringResource(Res.string.auth_google),
                onClick = onGoogleLogin,
                modifier = Modifier.weight(1f),
                enabled = !anyLoading,
                height = 60.dp,
                leading = {
                    if (loadingProvider == OAuthProvider.GOOGLE) {
                        LoadingIndicator(LoadingIndicatorSize.Small)
                    } else {
                        GoogleIcon(modifier = Modifier.size(18.dp))
                    }
                },
            )
            PhoenixButton(
                label = stringResource(Res.string.auth_apple),
                onClick = onAppleLogin,
                modifier = Modifier.weight(1f),
                enabled = !anyLoading,
                height = 60.dp,
                leading = {
                    if (loadingProvider == OAuthProvider.APPLE) {
                        LoadingIndicator(LoadingIndicatorSize.Small)
                    } else {
                        AppleIcon(modifier = Modifier.size(18.dp))
                    }
                },
            )
        }
    }
}

@Composable
private fun formatSyncTimestamp(timestamp: Long): String {
    if (timestamp == 0L) return stringResource(Res.string.link_never)
    val date = KmpUtils.formatTimestamp(timestamp, "MMM dd, yyyy")
    val time = KmpUtils.formatTimestamp(timestamp, "h:mm a")
    return "$date, $time"
}
