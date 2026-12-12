package com.devil.phoenixproject.presentation.manager

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class RoutineEffortCompletionTest {
    @Test fun committedEligibilityAndSkippedSelection() = runTest {
        val writes = mutableListOf<Int>()
        val controller = RoutineEffortCompletion(backgroundScope, { _, _ -> true }, { _, _, score -> writes.add(score); true })
        controller.open("owner", "run")
        runCurrent()
        assertNull(controller.state.value.score)
        assertEquals(RoutineEffortStatus.READY, controller.state.value.status)
        assertEquals(emptyList(), writes)
    }

    @Test fun newerSelectionSurvivesSlowWriteAndStaleAcknowledgement() = runTest {
        val gate = CompletableDeferred<Unit>()
        val writes = mutableListOf<Int>()
        val controller = RoutineEffortCompletion(backgroundScope, { _, _ -> true }, { _, _, score ->
            if (score == 6) gate.await()
            writes.add(score)
            true
        })
        controller.open("owner", "run")
        runCurrent()
        controller.select(6)
        runCurrent()
        controller.select(10)
        gate.complete(Unit)
        runCurrent()
        assertEquals(listOf(6, 10), writes)
        assertEquals(10, controller.state.value.score)
        assertEquals(RoutineEffortStatus.SAVED, controller.state.value.status)
    }

    @Test fun acceptedWriteSurvivesExitAndInvalidValuesAreIgnored() = runTest {
        val gate = CompletableDeferred<Unit>()
        val writes = mutableListOf<Int>()
        val controller = RoutineEffortCompletion(backgroundScope, { _, _ -> true }, { _, _, score ->
            gate.await()
            writes.add(score)
            true
        })
        controller.open("owner", "run")
        runCurrent()
        controller.select(5)
        controller.select(11)
        controller.select(6)
        runCurrent()
        controller.hide()
        gate.complete(Unit)
        runCurrent()
        assertEquals(listOf(6), writes)
        assertEquals(RoutineEffortStatus.HIDDEN, controller.state.value.status)
    }

    @Test fun ineligibleRunNeverAcceptsASelection() = runTest {
        val writes = mutableListOf<Int>()
        val controller = RoutineEffortCompletion(backgroundScope, { _, _ -> false }, { _, _, score -> writes.add(score); true })
        controller.open("owner", "run")
        runCurrent()
        controller.select(8)
        runCurrent()
        assertEquals(RoutineEffortStatus.HIDDEN, controller.state.value.status)
        assertEquals(emptyList(), writes)
    }

    @Test fun failedWriteCanRetryAndOldRunResultCannotReplaceNewRun() = runTest {
        var succeeds = false
        val gate = CompletableDeferred<Unit>()
        val controller = RoutineEffortCompletion(backgroundScope, { _, run -> if (run == "old") gate.await(); true }, { _, _, _ -> succeeds })
        controller.open("owner", "old")
        runCurrent()
        controller.open("owner", "new")
        runCurrent()
        gate.complete(Unit)
        runCurrent()
        assertEquals("new", controller.state.value.run)
        controller.select(8)
        runCurrent()
        assertEquals(RoutineEffortStatus.ERROR, controller.state.value.status)
        succeeds = true
        controller.retry()
        runCurrent()
        assertEquals(RoutineEffortStatus.SAVED, controller.state.value.status)
    }
}
