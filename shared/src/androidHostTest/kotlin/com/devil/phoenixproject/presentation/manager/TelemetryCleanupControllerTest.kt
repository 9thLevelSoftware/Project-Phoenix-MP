package com.devil.phoenixproject.presentation.manager

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlCursor
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.db.SqlPreparedStatement
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.devil.phoenixproject.data.maintenance.DatabaseMaintenance
import com.devil.phoenixproject.data.maintenance.TelemetryBackupBytesEstimator
import com.devil.phoenixproject.data.maintenance.TelemetryCompactionService
import com.devil.phoenixproject.data.repository.ProfileMutationBarrier
import com.devil.phoenixproject.data.repository.ProfileRecoveryActivityTracker
import com.devil.phoenixproject.database.PhoenixDatabase
import com.devil.phoenixproject.testutil.FakePreferencesManager
import com.devil.phoenixproject.testutil.createTestSchema
import kotlinx.coroutines.async
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * T4.1 (issue #1425): the cleanup controller state machine — Checking → Ready → Cleaning →
 * Done, Blocked on an active workout or a running backup, the pre-backup path never stopping
 * the export, and (signoff #11) BOTH backup dialog actions running pre-backup cleanup.
 */
class TelemetryCleanupControllerTest {

    @Test
    fun `controller walks checking ready cleaning and done`() {
        val fixture = Fixture()
        val controller = fixture.controller

        runBlocking {
            // Subscribe before open: StateFlow is conflated and Checking can finish before
            // a later subscriber starts. Unconfined resumes the observer at publication.
            val checking = CompletableDeferred<Unit>()
            val observer = launch(Dispatchers.Unconfined, start = CoroutineStart.UNDISPATCHED) {
                controller.state.first { it is TelemetryCleanupUiState.Checking }
                checking.complete(Unit)
            }
            controller.open()
            withTimeout(10_000) { checking.await() }
            observer.join()
            val ready = withTimeout(10_000) { controller.state.first { it is TelemetryCleanupUiState.Ready } }
            assertIs<TelemetryCleanupUiState.Ready>(ready)

            controller.cleanUp()
            val done = withTimeout(10_000) { controller.state.first { it is TelemetryCleanupUiState.Done } }
            assertIs<TelemetryCleanupUiState.Done>(done)
            assertEquals(4, done.result.rowsDeleted, "the seeded idle prefix is trimmed")
        }
    }

    @Test
    fun `blocked on active workout and on running backup`() {
        val workoutGuarded = Fixture(guard = { true })
        runBlocking {
            workoutGuarded.controller.open()
            val blocked = withTimeout(10_000) { workoutGuarded.controller.state.first { it is TelemetryCleanupUiState.Blocked } }
            assertEquals(
                TelemetryCleanupUiState.Blocked(BlockedReason.ACTIVE_WORKOUT),
                blocked,
            )
        }

        val backupRunning = Fixture(backupRunning = { true })
        runBlocking {
            backupRunning.controller.open()
            val blocked = withTimeout(10_000) { backupRunning.controller.state.first { it is TelemetryCleanupUiState.Blocked } }
            assertEquals(
                TelemetryCleanupUiState.Blocked(BlockedReason.BACKUP_RUNNING),
                blocked,
            )
        }
    }

    @Test
    fun `pre backup cleanup never stops the export`() {
        // The delete fails mid-pass (driver throws on DELETE); the export path must still return.
        val fixture = Fixture(failDeletes = true)
        runBlocking {
            fixture.controller.runBeforeManualBackup()
        }
    }

    @Test
    fun `both save and share run pre backup cleanup in the settings dialog`() {
        val root = run {
            var dir = File(System.getProperty("user.dir") ?: ".")
            while (!File(dir, "shared/src/phoneMain").exists()) {
                dir = dir.parentFile ?: break
            }
            dir
        }
        val settingsTab = File(root, "shared/src/phoneMain/kotlin/com/devil/phoenixproject/presentation/screen/SettingsTab.kt").readText()
        val occurrences = Regex("""cleanupController\.runBeforeManualBackup\(\)""").findAll(settingsTab).count()
        assertEquals(2, occurrences, "pre-backup cleanup must run before BOTH Save and Share (signoff #5 / T4.1)")
    }

    @Test
    fun `queued UI stop during first set preserves later set`() {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val ui = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        val fixture = Fixture(scope = CoroutineScope(ui), deleteEntered = entered, releaseDelete = release, secondSet = true)
        try {
            runBlocking {
                withContext(ui) { fixture.controller.open() }
                val ready = withTimeout(10_000) { fixture.controller.state.first { it is TelemetryCleanupUiState.Ready } } as TelemetryCleanupUiState.Ready
                assertEquals(2, ready.report.setsCleanable)
                withContext(ui) { fixture.controller.cleanUp() }
                assertTrue(entered.await(10, TimeUnit.SECONDS), "first transaction reached delete")
                withTimeout(3_000) {
                    withContext(ui) {
                        assertEquals(TelemetryCleanupUiState.Cleaning(0, 2), fixture.controller.state.value)
                        fixture.controller.stopAfterThisSet()
                    }
                }
                release.countDown()
                val done = withTimeout(10_000) { fixture.controller.state.first { it is TelemetryCleanupUiState.Done } } as TelemetryCleanupUiState.Done
                assertEquals(1, done.result.setsCleaned)
                assertTrue(done.result.stoppedAfterSet)
                assertEquals(9, fixture.rowCount("s1"))
                assertEquals(13, fixture.rowCount("s2"))
                assertEquals(com.devil.phoenixproject.data.maintenance.VacuumOutcome.Skipped(com.devil.phoenixproject.data.maintenance.VacuumSkipReason.STOP_REQUESTED), done.result.vacuum)
            }
        } finally {
            release.countDown()
            ui.close()
        }
    }

    @Test
    fun `stop while waiting for set barrier leaves set untouched`() = runBlocking {
        val fixture = Fixture()
        val held = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val checked = CountDownLatch(1)
        val stopped = java.util.concurrent.atomic.AtomicBoolean(false)
        val owner = launch { fixture.barrier.withExclusive { held.complete(Unit); release.await() } }
        try {
            held.await()
            val result = async(Dispatchers.Default) {
                fixture.service.compact(vacuum = false, stopRequested = {
                    val value = stopped.get()
                    if (!value) {
                        // Latch the false outer-check result, then request stop before it returns.
                        // The held barrier prevents the in-barrier check from running yet.
                        stopped.set(true)
                        checked.countDown()
                    }
                    value
                })
            }
            assertTrue(checked.await(10, TimeUnit.SECONDS))
            stopped.set(true)
            release.complete(Unit)
            val done = withTimeout(10_000) { result.await() }
            assertTrue(done.stoppedAfterSet)
            assertTrue(!done.abortedActiveWorkout)
            assertEquals(0, done.setsCleaned)
            assertEquals(13, fixture.rowCount("s1"))
        } finally {
            release.complete(Unit)
            owner.join()
        }
    }

    @Test
    fun `dismissed cleanup cannot publish stale progress or failure after reopening`() {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val ui = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        val fixture = Fixture(scope = CoroutineScope(ui), deleteEntered = entered, releaseDelete = release)
        try {
            runBlocking {
                withContext(ui) { fixture.controller.open() }
                withTimeout(10_000) { fixture.controller.state.first { it is TelemetryCleanupUiState.Ready } }
                withContext(ui) { fixture.controller.cleanUp() }
                assertTrue(entered.await(10, TimeUnit.SECONDS))
                val stale = java.util.concurrent.atomic.AtomicBoolean(false)
                val observer = launch(Dispatchers.Unconfined, start = CoroutineStart.UNDISPATCHED) {
                    fixture.controller.state.collect { if (it is TelemetryCleanupUiState.Cleaning || it is TelemetryCleanupUiState.Failed) stale.set(true) }
                }
                withContext(ui) { fixture.controller.dismiss(); fixture.controller.open() }
                stale.set(false)
                release.countDown()
                withTimeout(10_000) { fixture.controller.state.first { it is TelemetryCleanupUiState.Ready } }
                assertTrue(!stale.get(), "old cleanup must not publish after reopen")
                observer.cancel()
            }
        } finally {
            release.countDown()
            ui.close()
        }
    }

    // ===== Fixture =====

    private class Fixture(
        guard: () -> Boolean = { false },
        backupRunning: () -> Boolean = { false },
        failDeletes: Boolean = false,
        scope: CoroutineScope = CoroutineScope(Dispatchers.Default),
        deleteEntered: CountDownLatch? = null,
        releaseDelete: CountDownLatch? = null,
        secondSet: Boolean = false,
    ) {
        private val driver: SqlDriver = FailingDeleteDriver(
            delegate = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY),
            failDeletes = failDeletes,
            deleteEntered = deleteEntered,
            releaseDelete = releaseDelete,
        ).also(::createTestSchema)
        private val database = PhoenixDatabase(driver)
        private val prefs = FakePreferencesManager()
        private val manager = com.devil.phoenixproject.testutil.FakeDataBackupManager()
        val barrier = ProfileMutationBarrier()
        val service = TelemetryCompactionService(
            database = database,
            preferencesManager = prefs,
            barrier = barrier,
            activityTracker = ProfileRecoveryActivityTracker(),
            workoutSessionGuard = guard,
            databaseMaintenance = DatabaseMaintenance(
                driver = driver,
                availableVolumeBytes = { 64L * 1024L * 1024L * 1024L },
                workoutSessionGuard = guard,
            ),
            backupBytesEstimator = TelemetryBackupBytesEstimator(manager),
        )

        val controller = TelemetryCleanupController(
            service = service,
            workoutSessionGuard = guard,
            isBackupRunning = backupRunning,
            scope = scope,
        )

        fun rowCount(sessionId: String): Int = database.phoenixDatabaseQueries
            .selectArchivalMetricsBySession(sessionId).executeAsList().size

        init {
            val queries = database.phoenixDatabaseQueries
            queries.insertAppliedDataRepair(TelemetryCompactionService.EPOCH_ZERO_REPAIR_KEY, 1L)
            driver.execute(null, "INSERT INTO Exercise (id, name, muscleGroup, muscleGroups, equipment, defaultCableConfig, isBodyweight) VALUES ('ex', 'Ex', 'Chest', 'Chest', 'HANDLES', 'DOUBLE', 0)", 0)
            driver.execute(
                null,
                "INSERT INTO WorkoutSession (id, timestamp, mode, targetReps, weightPerCableKg, exerciseId) VALUES ('s1', 1700000000000, 'OldSchool', 10, 20.0, 'ex')",
                0,
            )
            val positions = listOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 1.5f, 3f, 5.5f, 8f, 11f)
            positions.forEachIndexed { index, offset ->
                driver.execute(
                    null,
                    "INSERT INTO MetricSample (id, sessionId, timestamp, position, positionB, velocity, velocityB, load, loadB, power, status, metric_unit_version) " +
                        "VALUES (${index + 1L}, 's1', ${1700000000000L + index * 250L}, ${100f + offset}, 200.0, 0.0, 0.0, 20.0, 18.0, 0.0, 0, 2)",
                    0,
                )
            }
            val repInsert =
                "INSERT INTO RepMetric (sessionId, repNumber, startTimestamp, endTimestamp, durationMs, concentricDurationMs, " +
                    "concentricPositions, concentricLoadsA, concentricLoadsB, concentricVelocities, concentricTimestamps, " +
                    "eccentricDurationMs, eccentricPositions, eccentricLoadsA, eccentricLoadsB, eccentricVelocities, eccentricTimestamps, " +
                    "peakForceA, peakForceB, avgForceConcentricA, avgForceConcentricB, avgForceEccentricA, avgForceEccentricB, " +
                    "peakVelocity, avgVelocityConcentric, avgVelocityEccentric, rangeOfMotionMm, peakPowerWatts, avgPowerWatts) " +
                    "VALUES ('s1', 1, 1700000010000, 1700000012000, 2000, 1000, '[]', '[]', '[]', '[]', '[]', " +
                    "1000, '[]', '[]', '[]', '[]', '[]', 100.0, 100.0, 90.0, 90.0, 80.0, 80.0, 1.0, 0.8, 0.6, 400.0, 200.0, 150.0)"
            driver.execute(null, repInsert, 0)
            if (secondSet) {
                driver.execute(null, "INSERT INTO WorkoutSession (id, timestamp, mode, targetReps, weightPerCableKg, exerciseId) VALUES ('s2', 1700000020000, 'OldSchool', 10, 20.0, 'ex')", 0)
                driver.execute(null, repInsert.replace("'s1'", "'s2'").replace("1700000010000", "1700000030000").replace("1700000012000", "1700000032000"), 0)
                driver.execute(null, "INSERT INTO MetricSample (id, sessionId, timestamp, position, positionB, velocity, velocityB, load, loadB, power, status, metric_unit_version) SELECT id + 100, 's2', timestamp + 20000, position, positionB, velocity, velocityB, load, loadB, power, status, metric_unit_version FROM MetricSample WHERE sessionId = 's1'", 0)
            }
        }
    }

    /** Fails every DELETE so the pre-backup path must prove it swallows cleanup failures. */
    private class FailingDeleteDriver(
        private val delegate: SqlDriver,
        private val failDeletes: Boolean,
        private val deleteEntered: CountDownLatch?,
        private val releaseDelete: CountDownLatch?,
    ) : SqlDriver by delegate {
        override fun execute(
            identifier: Int?,
            sql: String,
            parameters: Int,
            binders: (SqlPreparedStatement.() -> Unit)?,
        ): QueryResult<Long> {
            if (sql.trimStart().startsWith("DELETE")) {
                if (failDeletes) throw IllegalStateException("injected delete failure")
                deleteEntered?.countDown()
                releaseDelete?.await(15, TimeUnit.SECONDS)
            }
            return delegate.execute(identifier, sql, parameters, binders)
        }

        override fun <R> executeQuery(
            identifier: Int?,
            sql: String,
            mapper: (SqlCursor) -> QueryResult<R>,
            parameters: Int,
            binders: (SqlPreparedStatement.() -> Unit)?,
        ): QueryResult<R> = delegate.executeQuery(identifier, sql, mapper, parameters, binders)
    }
}
