package com.devil.phoenixproject.presentation.manager

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class RoutineEffortCompletionTest {
    @Test fun staleScoreCallbackCannotRateAnotherOwnerOrReopenedCompletion() = runTest {
        val writes = mutableListOf<Triple<String, String, Int>>()
        val controller = RoutineEffortCompletion(backgroundScope, { _, _ -> true }, { owner, run, score ->
            writes.add(Triple(owner, run, score))
        })
        controller.open("first", "run")
        val first = controller.state.value
        controller.open("second", "run")
        controller.select(first, 6)
        controller.open("first", "run")
        controller.select(first, 7)
        assertNull(controller.state.value.score)
        controller.select(controller.state.value, 9)
        runCurrent()
        assertEquals(listOf(Triple("first", "run", 9)), writes)
    }

    @Test fun staleRetryCannotCommitAReopenedCompletion() = runTest {
        var attempts = 0
        val controller = RoutineEffortCompletion(backgroundScope, { _, _ -> true }, { _, _, _ -> true })
        val commit: suspend () -> Unit = { if (++attempts <= 2) error("unavailable") }
        controller.open("owner", "run", commit)
        val firstFailure = controller.state.value
        controller.open("owner", "run", commit)
        controller.retry(firstFailure)
        assertEquals(2, attempts)
        assertEquals(RoutineEffortStatus.UNAVAILABLE, controller.state.value.status)
        controller.retry(controller.state.value)
        assertEquals(3, attempts)
        assertEquals(RoutineEffortStatus.READY, controller.state.value.status)
    }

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
        val rendered = controller.state.value
        controller.select(rendered, 6)
        runCurrent()
        controller.select(rendered, 10)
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
        val rendered = controller.state.value
        controller.select(rendered, 5)
        controller.select(rendered, 11)
        controller.select(rendered, 6)
        runCurrent()
        controller.hide()
        gate.complete(Unit)
        runCurrent()
        assertEquals(listOf(6), writes)
        assertEquals(RoutineEffortStatus.HIDDEN, controller.state.value.status)
    }

    @Test fun failedEligibilityCheckCanRetryWithoutAcceptingAScore() = runTest {
        var checks = 0
        val controller = RoutineEffortCompletion(backgroundScope, { _, _ ->
            if (++checks == 1) error("storage unavailable")
            true
        }, { _, _, _ -> error("no rating was selected") })
        controller.open("owner", "run")
        runCurrent()
        controller.select(controller.state.value, 9)
        assertNull(controller.state.value.score)
        controller.retry(controller.state.value)
        runCurrent()
        assertEquals(RoutineEffortStatus.READY, controller.state.value.status)
    }

    @Test fun retryCommitsBeforeCheckingAndDoesNotReplayCommitAfterCheckFailure() = runTest {
        var commits = 0
        var checks = 0
        val controller = RoutineEffortCompletion(backgroundScope, { _, _ ->
            if (++checks == 1) error("temporarily unavailable")
            true
        }, { _, _, _ -> error("no rating was selected") })
        controller.open("owner", "run") { if (++commits == 1) error("commit failed") }
        runCurrent()
        controller.select(controller.state.value, 7)
        assertEquals(RoutineEffortStatus.UNAVAILABLE, controller.state.value.status)
        assertNull(controller.state.value.score)
        assertEquals(0, checks)
        controller.retry(controller.state.value)
        runCurrent()
        assertEquals(RoutineEffortStatus.UNAVAILABLE, controller.state.value.status)
        controller.retry(controller.state.value)
        runCurrent()
        assertEquals(RoutineEffortStatus.READY, controller.state.value.status)
        assertEquals(2, commits)
        assertEquals(2, checks)
    }

    @Test fun leavingDuringCompletionRetryDoesNotReopenThePrompt() = runTest {
        var attempts = 0
        val gate = CompletableDeferred<Unit>()
        var checks = 0
        val controller = RoutineEffortCompletion(backgroundScope, { _, _ -> ++checks; true }, { _, _, _ -> false })
        try {
            controller.open("owner", "run") {
                if (++attempts == 1) error("commit failed")
                gate.await()
            }
            runCurrent()
            controller.retry(controller.state.value)
            controller.retry(controller.state.value)
            runCurrent()
            controller.hide()
            gate.complete(Unit)
            runCurrent()
            assertEquals(2, attempts)
            assertEquals(0, checks)
            assertEquals(RoutineEffortStatus.HIDDEN, controller.state.value.status)
        } finally {
            gate.complete(Unit)
        }
    }

    @Test fun ineligibleRunNeverAcceptsASelection() = runTest {
        val writes = mutableListOf<Int>()
        val controller = RoutineEffortCompletion(backgroundScope, { _, _ -> false }, { _, _, score -> writes.add(score); true })
        controller.open("owner", "run")
        runCurrent()
        controller.select(controller.state.value, 8)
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
        controller.select(controller.state.value, 8)
        runCurrent()
        assertEquals(RoutineEffortStatus.ERROR, controller.state.value.status)
        succeeds = true
        controller.retry(controller.state.value)
        runCurrent()
        assertEquals(RoutineEffortStatus.SAVED, controller.state.value.status)
    }
}
