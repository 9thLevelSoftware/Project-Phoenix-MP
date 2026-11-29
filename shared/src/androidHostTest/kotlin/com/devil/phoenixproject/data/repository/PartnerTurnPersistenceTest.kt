package com.devil.phoenixproject.data.repository

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.devil.phoenixproject.database.PhoenixDatabase
import com.devil.phoenixproject.domain.model.CompletedSet
import com.devil.phoenixproject.domain.model.WorkoutMetric
import com.devil.phoenixproject.domain.model.WorkoutSession
import com.devil.phoenixproject.testutil.FakeExerciseRepository
import com.devil.phoenixproject.testutil.createTestSchema
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PartnerTurnPersistenceTest {
    @get:Rule val folder = TemporaryFolder()
    private val a = PartnerTurnDestination.Profile("alice", "session-a", "set-a")
    private val b = PartnerTurnDestination.Profile("bob", "session-b", "set-b")

    private fun snapshot(p: PartnerTurnDestination.Profile, reps: Int) = PartnerSetRows(
        WorkoutSession(id = p.sessionId, timestamp = 100, mode = "OldSchool", reps = reps,
            weightPerCableKg = 10f, totalReps = reps, workingReps = reps, profileId = p.profileId),
        CompletedSet.create(id = p.setId, sessionId = p.sessionId, setNumber = 1,
            actualReps = reps, actualWeightKg = 10f).copy(completedAt = 200),
        listOf(WorkoutMetric(timestamp = 110, loadA = reps.toFloat(), loadB = 0f, positionA = 0f, positionB = 0f)),
    )

    @Test fun twoOwnersAndColdRetry() = runTest {
        // File-backed JDBC opens multiple connections; configure foreign keys for every connection.
        val url = "jdbc:sqlite:${File(folder.root, "turns.db")}?foreign_keys=on"
        JdbcSqliteDriver(url).use { driver ->
            createTestSchema(driver)
            val db = PhoenixDatabase(driver)
            val repo = SqlDelightWorkoutRepository(db, FakeExerciseRepository())
            for ((i, p) in listOf(a, b).withIndex()) {
                db.phoenixDatabaseQueries.insertProfile(p.profileId, p.profileId, 0, 1, if (i == 0) 1 else 0)
                assertEquals(PartnerRowsResult.Inserted, repo.persistPartnerSetRows(p) { snapshot(p, i + 1) })
            }
        }
        JdbcSqliteDriver(url).use { driver ->
            val db = PhoenixDatabase(driver)
            val repo = SqlDelightWorkoutRepository(db, FakeExerciseRepository())
            assertEquals(PartnerRowsResult.AlreadyInserted, repo.persistPartnerSetRows(b) { snapshot(b, 99) })
            for ((i, p) in listOf(a, b).withIndex()) {
                val q = db.phoenixDatabaseQueries
                assertEquals(listOf(p.sessionId), q.selectAllSessions(p.profileId).executeAsList().map { it.id })
                assertEquals((i + 1).toLong(), q.selectCompletedSetById(p.setId).executeAsOne().actual_reps)
                assertEquals((i + 1).toDouble(), q.selectMetricsBySession(p.sessionId).executeAsOne().load)
            }
            val collision = b.copy(sessionId = a.sessionId)
            assertFailsWith<IllegalStateException> { repo.persistPartnerSetRows(collision) { snapshot(collision, 7) } }
            val missing = b.copy(profileId = "gone", sessionId = "unused")
            assertFailsWith<IllegalStateException> { repo.persistPartnerSetRows(missing) { snapshot(missing, 7) } }
            val reusedSet = b.copy(sessionId = "unused")
            assertFailsWith<IllegalStateException> { repo.persistPartnerSetRows(reusedSet) { snapshot(reusedSet, 7) } }
            assertNull(repo.getSession("unused"))
            assertEquals(PartnerRowsResult.TransientGuest, repo.persistPartnerSetRows(PartnerTurnDestination.Guest) { error("Guest built a durable snapshot") })
        }
    }
}
