package com.devil.phoenixproject.presentation.manager

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class RoutineCommitBarrierTest {
    @Test
    fun earlierFailureBlocksFinishAndOnlyFailedAttemptCanBeReplaced() = runTest {
        val run = RoutineCommitBarrier("owner", "run")
        val earlier = run.register("s1", "set1")
        val later = run.register("s2", "set2")
        later.succeeded()
        var effects = 0
        var exports = 0
        suspend fun finish() = run.finish({ effects++ }, { true }) { owner, id ->
            assertEquals("owner", owner)
            assertEquals("run", id)
            exports++
        }
        val pending = async(start = CoroutineStart.UNDISPATCHED) { finish() }
        assertFalse(pending.isCompleted)
        assertFailsWith<IllegalStateException> { run.register("s3", null) }
        earlier.failed(IllegalStateException("disk full"))
        assertTrue(pending.await().exceptionOrNull()!!.message!!.contains("s1"))
        assertEquals(0, effects)
        assertEquals(0, exports)
        assertSame(later, run.register("s2", "set2"))
        assertFailsWith<IllegalStateException> { run.register("s1", "different-set") }
        run.register("s1", "set1").succeeded()
        // A stale callback cannot overwrite the retry.
        earlier.failed(IllegalStateException("late"))
        finish().getOrThrow()
        finish().getOrThrow()
        assertEquals(1, effects)
        assertEquals(1, exports)
    }

    @Test
    fun exportRetryDoesNotRepeatFinishAndRechecksPreference() = runTest {
        val run = RoutineCommitBarrier("p", "r")
        var effects = 0
        var exports = 0
        var enabled = true
        suspend fun finish() = run.finish({ effects++ }, { enabled }) { _, _ ->
            exports++
            error("destination unavailable")
        }
        assertTrue(finish().isFailure)
        enabled = false
        finish().getOrThrow()
        enabled = true
        finish().getOrThrow()
        assertEquals(1, effects)
        assertEquals(1, exports)
    }
}
