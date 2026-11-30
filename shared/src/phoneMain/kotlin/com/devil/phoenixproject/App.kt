package com.devil.phoenixproject

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import co.touchlab.kermit.Logger
import com.devil.phoenixproject.data.local.DatabaseMigrationFailureCode
import com.devil.phoenixproject.data.integration.intervals.IntervalsConnectionStore
import com.devil.phoenixproject.data.integration.intervals.IntervalsExportCoordinator
import com.devil.phoenixproject.data.integration.intervals.WorkoutCompletionFinalizer
import com.devil.phoenixproject.data.migration.MigrationManager
import com.devil.phoenixproject.data.migration.RequiredMigrationState
import com.devil.phoenixproject.data.integration.fitnesshub.FitnessHubSync
import com.devil.phoenixproject.data.integration.routinefeed.RoutineFeedSync
import com.devil.phoenixproject.data.repository.ActiveProfileContext
import com.devil.phoenixproject.data.repository.ExerciseRepository
import com.devil.phoenixproject.data.repository.UserProfileRepository
import com.devil.phoenixproject.data.sync.SyncTriggerManager
import com.devil.phoenixproject.presentation.screen.EnhancedMainScreen
import com.devil.phoenixproject.presentation.screen.EulaScreen
import com.devil.phoenixproject.presentation.screen.SplashScreen
import com.devil.phoenixproject.presentation.viewmodel.EulaViewModel
import com.devil.phoenixproject.presentation.viewmodel.MainViewModel
import com.devil.phoenixproject.presentation.viewmodel.ThemeViewModel
import com.devil.phoenixproject.ui.theme.PhoenixTheme
import com.devil.phoenixproject.ui.theme.isDynamicColorAvailable
import com.devil.phoenixproject.util.CrashLog
import com.devil.phoenixproject.util.CrashReportAnswer
import com.devil.phoenixproject.util.deleteDatabaseExportArchive
import com.devil.phoenixproject.data.media.ExerciseMediaReconciler
import com.devil.phoenixproject.data.media.ExerciseMediaSessionRegistry
import com.devil.phoenixproject.util.shareDatabaseFiles
import kotlin.time.Clock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import org.koin.mp.KoinPlatform
import projectphoenix.shared.generated.resources.Res
import projectphoenix.shared.generated.resources.action_retry
import projectphoenix.shared.generated.resources.crash_report_dismiss
import projectphoenix.shared.generated.resources.crash_report_message
import projectphoenix.shared.generated.resources.crash_report_share
import projectphoenix.shared.generated.resources.crash_report_title
import projectphoenix.shared.generated.resources.startup_contact_support
import projectphoenix.shared.generated.resources.startup_diagnostic_code
import projectphoenix.shared.generated.resources.startup_dual_databases_message
import projectphoenix.shared.generated.resources.startup_export_database_files
import projectphoenix.shared.generated.resources.startup_export_failed
import projectphoenix.shared.generated.resources.startup_local_data_preserved_title
import projectphoenix.shared.generated.resources.startup_storage_attention_title
import projectphoenix.shared.generated.resources.startup_storage_failed_message
import projectphoenix.shared.generated.resources.startup_support_code
import projectphoenix.shared.generated.resources.startup_initialization_failed_message
import projectphoenix.shared.generated.resources.startup_share_diagnostics
import projectphoenix.shared.generated.resources.startup_share_diagnostics_failed

private const val LAUNCH_SPLASH_DURATION_MS = 2_500L
private const val SUPPORT_EMAIL = "support@phoenix-portal.com"
private val DUAL_DATABASES_DIAGNOSTIC_CODE = "DB_${DatabaseMigrationFailureCode.DUAL_DATABASES.name}"

internal enum class StartupSurface { EULA, SPLASH, MIGRATION_RETRY, MAIN }

internal fun startupSurface(
    eulaAccepted: Boolean,
    splashCompleted: Boolean,
    migrationState: RequiredMigrationState,
): StartupSurface = when {
    !eulaAccepted -> StartupSurface.EULA
    migrationState is RequiredMigrationState.Failed -> StartupSurface.MIGRATION_RETRY
    migrationState != RequiredMigrationState.Ready || !splashCompleted -> StartupSurface.SPLASH
    else -> StartupSurface.MAIN
}

internal enum class StartupFailureAction { EXPORT_DATABASE_FILES, CONTACT_SUPPORT, RETRY }

/**
 * Issue #764: the conflict message tells users to send their database files to support
 * privately, so the support action opens an email to that address (with both codes in the
 * subject) instead of the public issue tracker.
 */
internal fun startupSupportMailtoUri(failure: StartupDependencyResolution.Failed): String {
    val codes = listOfNotNull(
        failure.diagnosticCode,
        failure.supportCode,
        failure.stage.takeUnless { it == StartupStage.UNKNOWN }?.name,
    ).joinToString(" / ")
    val subject = "Project Phoenix startup: $codes"
    return "mailto:$SUPPORT_EMAIL?subject=${encodeMailtoComponent(subject)}"
}

/**
 * Percent-encodes everything outside RFC 3986's unreserved set. That set is ASCII-only, so the
 * check uses explicit ranges: a UTF-8 continuation byte maps to a char in U+FF80..U+FFFF, many of
 * which Char.isLetterOrDigit() accepts.
 */
internal fun encodeMailtoComponent(value: String): String = buildString {
    for (byte in value.encodeToByteArray()) {
        val char = byte.toInt().toChar()
        if (char in 'A'..'Z' || char in 'a'..'z' || char in '0'..'9' || char in "-._~") {
            append(char)
        } else {
            append('%')
            append("0123456789ABCDEF"[(byte.toInt() shr 4) and 0x0F])
            append("0123456789ABCDEF"[byte.toInt() and 0x0F])
        }
    }
}

/**
 * Actions offered on the persisted-file startup failure screen. A database conflict stays
 * fail-closed (Phoenix never picks or deletes a copy itself), so the user gets a read-only export
 * of the files and a support route instead of a dead end. The export action itself is subject
 * to the raw-database-share suppression (signoff decision 5, issue #1384 P3): it can only
 * offer verified non-sensitive diagnostics, never raw DB/WAL/quarantine bytes.
 */
internal fun startupFailureActions(failure: StartupDependencyResolution.Failed): List<StartupFailureAction> = buildList {
    if (failure.diagnosticCode == DUAL_DATABASES_DIAGNOSTIC_CODE) {
        add(StartupFailureAction.EXPORT_DATABASE_FILES)
        add(StartupFailureAction.CONTACT_SUPPORT)
    } else if (failure.diagnosticCode == STARTUP_INITIALIZATION_FAILED) {
        add(StartupFailureAction.CONTACT_SUPPORT)
    }
    if (failure.retryAllowed) add(StartupFailureAction.RETRY)
}

/**
 * INDEPENDENT Intervals.icu recovery (issue #1384 P3, integration-model §7): replays
 * admitted-but-unfinished completion journals and signals one bounded export drain. Runs at
 * initial ready startup and on every ON_RESUME after the startup prerequisites — outside
 * every portal success/auth/debounce gate. Never awaits network: [WorkoutCompletionFinalizer.
 * finalizePending] is local-only replay, and [IntervalsExportCoordinator.signalForeground]
 * just enqueues a coalesced signal into the coordinator's own scope. Non-fatal on error and
 * on missing dependencies: both singletons resolve lazily via Koin `getOrNull`, so this is a
 * safe no-op even before the Intervals module lands.
 */
internal suspend fun runIntervalsRecovery() {
    try {
        val koin = runCatching { KoinPlatform.getKoin() }.getOrNull() ?: return
        // DB replay is real I/O (SQLDelight reads + one transaction per pending
        // completion) and this runs from lifecycle/Main scopes: never on the main thread.
        withContext(Dispatchers.IO) {
            val connectionStore = runCatching { koin.getOrNull<IntervalsConnectionStore>() }.getOrNull()
            if (connectionStore != null) {
                val profileRepo = runCatching { koin.getOrNull<UserProfileRepository>() }.getOrNull()
                val profileId = (profileRepo?.activeProfileContext?.value as? ActiveProfileContext.Ready)?.profile?.id
                    ?: profileRepo?.activeProfile?.value?.id
                try {
                    if (!profileId.isNullOrBlank()) {
                        connectionStore.recoverForProfile(profileId)
                    } else {
                        connectionStore.cleanOrphanSecrets()
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (t: Throwable) {
                    Logger.w(t) { "Intervals connection recovery failed (non-fatal)" }
                }
            }
            runCatching { koin.getOrNull<WorkoutCompletionFinalizer>() }
                .getOrNull()
                ?.let { finalizer ->
                    val outcomes = finalizer.finalizePending()
                    Logger.d { "Intervals recovery: replayed ${outcomes.size} pending completion(s)" }
                }
            runCatching { koin.getOrNull<IntervalsExportCoordinator>() }
                .getOrNull()
                ?.signalForeground()
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        Logger.e(e) { "Intervals recovery failed (non-fatal)" }
    }
}

/**
 * Observes app lifecycle and triggers sync on foreground.
 */
@Composable
private fun AppLifecycleObserver(
    syncTriggerManager: SyncTriggerManager,
    migrationManager: MigrationManager,
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val routineFeedSync: RoutineFeedSync = koinInject()
    val fitnessHubSync: FitnessHubSync = koinInject()

    DisposableEffect(lifecycleOwner, syncTriggerManager) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                scope.launch {
                    val startupReady = try {
                        migrationManager.awaitRequiredMigrations()
                        true
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        Logger.e(e) { "AppLifecycleObserver: awaitRequiredMigrations failed" }
                        false
                    }
                    // INDEPENDENT Intervals recovery (issue #1384 P3): after the startup
                    // prerequisites but outside every portal success/auth/debounce gate, and
                    // never awaited by or gating the portal sync below. Non-fatal on error.
                    if (startupReady) {
                        scope.launch(Dispatchers.IO) { routineFeedSync.syncOnce() }
                        scope.launch(Dispatchers.IO) { fitnessHubSync.syncAutomatically() }
                        runIntervalsRecovery()
                    }
                    try {
                        syncTriggerManager.onAppForeground()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        Logger.e(e) { "AppLifecycleObserver: onAppForeground failed" }
                    }
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }
}

@Composable
internal fun PersistedFileStartupFailureScreen(
    failure: StartupDependencyResolution.Failed,
    onShareDiagnostics: (() -> Boolean)? = null,
    onRetry: () -> Unit,
) {
    val dualDatabases = failure.diagnosticCode == DUAL_DATABASES_DIAGNOSTIC_CODE
    val actions = startupFailureActions(failure)
    val scope = rememberCoroutineScope()
    val uriHandler = LocalUriHandler.current
    var exporting by remember { mutableStateOf(false) }
    var exportFailed by remember { mutableStateOf(false) }
    var shareFailed by remember(failure) { mutableStateOf(false) }
    Box(
        modifier = Modifier.fillMaxSize().background(Color(0xFF1A1A2E)).padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.verticalScroll(rememberScrollState()),
        ) {
            Text("Project Phoenix", color = Color(0xFFFF6B35), fontSize = 24.sp)
            Spacer(Modifier.height(16.dp))
            Text(
                stringResource(
                    if (dualDatabases) {
                        Res.string.startup_storage_attention_title
                    } else {
                        Res.string.startup_local_data_preserved_title
                    },
                ),
                color = Color.White,
                fontSize = 18.sp,
            )
            Spacer(Modifier.height(12.dp))
            Text(
                stringResource(
                    if (dualDatabases) {
                        Res.string.startup_dual_databases_message
                    } else if (failure.diagnosticCode == STARTUP_INITIALIZATION_FAILED) {
                        Res.string.startup_initialization_failed_message
                    } else {
                        Res.string.startup_storage_failed_message
                    },
                ),
                color = Color.White.copy(alpha = 0.7f),
                fontSize = 14.sp,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(16.dp))
            Text(
                stringResource(Res.string.startup_diagnostic_code, failure.diagnosticCode),
                color = Color(0xFFFF6B6B),
                fontSize = 12.sp,
                modifier = Modifier.padding(8.dp),
            )
            failure.supportCode?.let { supportCode ->
                Text(
                    stringResource(Res.string.startup_support_code, supportCode),
                    color = Color(0xFFFFD166),
                    fontSize = 12.sp,
                    modifier = Modifier.padding(8.dp),
                )
            }
            if (StartupFailureAction.EXPORT_DATABASE_FILES in actions) {
                Spacer(Modifier.height(16.dp))
                // Signoff decision 5 (issue #1384 P3, integration-model §7): this action uses
                // the raw-DB share path, which is suppressed build-wide. shareDatabaseFiles()
                // offers verified non-sensitive diagnostics only (candidate file names and
                // byte sizes) — raw DB/WAL/SHM/journal/quarantine bytes are never shared from
                // here, including for unsafe-to-open dual databases, because DELETE cannot
                // scrub SQLite pages/WAL. Explicit JSON training backups remain available.
                Button(
                    enabled = !exporting,
                    onClick = {
                        exporting = true
                        exportFailed = false
                        scope.launch {
                            exportFailed = !shareDatabaseFiles()
                            exporting = false
                        }
                    },
                ) {
                    Text(stringResource(Res.string.startup_export_database_files))
                }
                if (exportFailed) {
                    Text(
                        stringResource(Res.string.startup_export_failed),
                        color = Color(0xFFFF6B6B),
                        fontSize = 12.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(8.dp),
                    )
                }
            }
            if (StartupFailureAction.CONTACT_SUPPORT in actions) {
                TextButton(onClick = { runCatching { uriHandler.openUri(startupSupportMailtoUri(failure)) } }) {
                    Text(stringResource(Res.string.startup_contact_support))
                }
            }
            if (onShareDiagnostics != null) {
                TextButton(onClick = { shareFailed = !onShareDiagnostics() }) {
                    Text(stringResource(Res.string.startup_share_diagnostics))
                }
                if (shareFailed) {
                    Text(
                        stringResource(Res.string.startup_share_diagnostics_failed),
                        color = Color(0xFFFF6B6B),
                        textAlign = TextAlign.Center,
                    )
                }
            }
            if (StartupFailureAction.RETRY in actions) {
                Spacer(Modifier.height(16.dp))
                // A retry may migrate files that changed; never while the export is still reading them.
                Button(enabled = !exporting, onClick = onRetry) {
                    Text(stringResource(Res.string.action_retry))
                }
            }
        }
    }
}

/** Offers the report left by the previous run's crash; see [CrashLog.answer] for when it is deleted. */
@Composable
private fun CrashReportPrompt() {
    var report by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        report = withContext(Dispatchers.Default) { CrashLog.pending() }
    }
    val pending = report ?: return
    val answer = { choice: CrashReportAnswer ->
        CrashLog.answer(choice, pending)
        report = null
    }
    AlertDialog(
        onDismissRequest = { answer(CrashReportAnswer.DISMISSED) },
        title = { Text(stringResource(Res.string.crash_report_title)) },
        text = { Text(stringResource(Res.string.crash_report_message)) },
        confirmButton = {
            TextButton(onClick = { answer(CrashReportAnswer.SHARE) }) {
                Text(stringResource(Res.string.crash_report_share))
            }
        },
        dismissButton = {
            TextButton(onClick = { answer(CrashReportAnswer.NOT_NOW) }) {
                Text(stringResource(Res.string.crash_report_dismiss))
            }
        },
    )
}

@Composable
private fun MigrationRetryScreen(message: String, onRetry: () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            modifier = Modifier.padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(message, textAlign = TextAlign.Center)
            Spacer(Modifier.height(16.dp))
            Button(onClick = onRetry) {
                Text(stringResource(Res.string.action_retry))
            }
        }
    }
}

/**
 * What a platform host shows while startup (database open, schema heal, required migrations)
 * is still resolving on a background dispatcher. It needs no resolved dependencies, and it
 * shows the same splash [AppContent] uses, so a slow cold start is never a blank screen.
 * The saved theme isn't readable yet, so it uses the system theme.
 */
@Composable
fun StartupPendingSurface() {
    PhoenixTheme {
        SplashScreen()
    }
}

/**
 * Shared app content. Platform hosts own DI/lifecycle scoping and pass
 * retained dependencies into this pure UI entry point.
 */
@Composable
fun AppContent(
    mainViewModel: MainViewModel,
    themeViewModel: ThemeViewModel,
    eulaViewModel: EulaViewModel,
    exerciseRepository: ExerciseRepository,
    syncTriggerManager: SyncTriggerManager,
    migrationManager: MigrationManager,
) {
    val themeMode by themeViewModel.themeMode.collectAsState()
    val dynamicColorEnabled by themeViewModel.dynamicColorEnabled.collectAsState()
    val eulaAccepted by eulaViewModel.eulaAccepted.collectAsState()
    val migrationState by migrationManager.requiredMigrationState.collectAsState()
    val dynamicColorAvailable = isDynamicColorAvailable()
    val scope = rememberCoroutineScope()

    var launchSplashCompleted by rememberSaveable { mutableStateOf(false) }
    var launchSplashStartedAtMillis by rememberSaveable { mutableLongStateOf(0L) }

    LaunchedEffect(eulaAccepted, launchSplashCompleted, launchSplashStartedAtMillis) {
        if (!eulaAccepted) {
            launchSplashCompleted = false
            launchSplashStartedAtMillis = 0L
            return@LaunchedEffect
        }

        if (launchSplashCompleted) {
            return@LaunchedEffect
        }

        val now = Clock.System.now().toEpochMilliseconds()
        if (launchSplashStartedAtMillis == 0L) {
            launchSplashStartedAtMillis = now
        }

        val elapsed = (now - launchSplashStartedAtMillis).coerceAtLeast(0L)
        val remaining = (LAUNCH_SPLASH_DURATION_MS - elapsed).coerceAtLeast(0L)

        delay(remaining)
        launchSplashCompleted = true
        launchSplashStartedAtMillis = 0L
    }

    // Startup succeeded, so a database export made from the failure screen is no longer needed.
    LaunchedEffect(Unit) {
        withContext(Dispatchers.Default) { deleteDatabaseExportArchive() }
    }

    // Issue #1358 (SD8): phone-only, reference-aware startup media reconciliation.
    // Silent, non-blocking, never throws (ExerciseMediaReconciler catches all):
    // removes orphan exercise dirs, abandoned staging dirs and unreferenced
    // files inside live dirs; preserves referenced files and active sessions.
    // No commonMain sweep and no tvOS stub exist — media is phone-only.
    LaunchedEffect(Unit) {
        withContext(Dispatchers.Default) {
            try {
                ExerciseMediaReconciler(
                    repository = KoinPlatform.getKoin().get(),
                    mediaStore = KoinPlatform.getKoin().get(),
                ).reconcile(ExerciseMediaSessionRegistry.shared)
            } catch (e: Exception) {
                // Startup must never fail or block on media cleanup.
            }
        }
    }

    // Initial ready-startup Intervals recovery (issue #1384 P3): runs once, when the startup
    // surface first reaches MAIN (EULA accepted + required migrations ready) — independent
    // of the ON_RESUME path and of every portal success/auth/debounce gate. Non-fatal and
    // network-free (see runIntervalsRecovery).
    var intervalsRecoveryStarted by remember { mutableStateOf(false) }
    val startupReady = startupSurface(eulaAccepted, launchSplashCompleted, migrationState) == StartupSurface.MAIN
    LaunchedEffect(startupReady) {
        if (startupReady && !intervalsRecoveryStarted) {
            intervalsRecoveryStarted = true
            runIntervalsRecovery()
        }
    }

    AppLifecycleObserver(syncTriggerManager, migrationManager)

    PhoenixTheme(themeMode = themeMode, dynamicColorEnabled = dynamicColorEnabled) {
        Box(modifier = Modifier.fillMaxSize()) {
            when (startupSurface(eulaAccepted, launchSplashCompleted, migrationState)) {
                StartupSurface.EULA -> EulaScreen(onAccept = eulaViewModel::acceptEula)

                StartupSurface.SPLASH -> SplashScreen()

                StartupSurface.MIGRATION_RETRY -> MigrationRetryScreen(
                    message = (migrationState as RequiredMigrationState.Failed).message,
                    onRetry = {
                        scope.launch(Dispatchers.IO) { migrationManager.retryRequiredMigrations() }
                    },
                )

                StartupSurface.MAIN -> EnhancedMainScreen(
                    viewModel = mainViewModel,
                    exerciseRepository = exerciseRepository,
                    themeMode = themeMode,
                    onThemeModeChange = themeViewModel::setThemeMode,
                    dynamicColorAvailable = dynamicColorAvailable,
                    dynamicColorEnabled = dynamicColorEnabled,
                    onDynamicColorEnabledChange = themeViewModel::setDynamicColorEnabled,
                )
            }
            if (eulaAccepted) CrashReportPrompt()
        }
    }
}
