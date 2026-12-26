package com.devil.phoenixproject.presentation.manager

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** One instance per routine execution; the owner is not necessarily the profile lifting a set. */
internal class RoutineCommitBarrier(val ownerProfileId: String, val routineSessionId: String) {
    internal class Attempt internal constructor(val setId: String?) {
        private val outcome = MutableStateFlow<Result<Unit>?>(null)
        internal val isFailed get() = outcome.value?.isFailure == true
        fun succeeded() { outcome.compareAndSet(null, Result.success(Unit)) }
        fun failed(cause: Throwable) { outcome.compareAndSet(null, Result.failure(cause)) }
        internal suspend fun await() = outcome.filterNotNull().first()

        private val writer = Mutex()

        /** The block must return only after the actual local transaction succeeds. */
        suspend fun record(commit: suspend () -> Unit) = writer.withLock {
            outcome.value?.let { return@withLock it.getOrThrow() }
            try {
                commit()
                succeeded()
            } catch (e: Throwable) {
                failed(e)
                throw e
            }
        }
    }

    private data class State(val sealed: Boolean = false, val attempts: Map<String, Attempt> = emptyMap())
    private val state = MutableStateFlow(State())
    private val finishMutex = Mutex()
    private var finishEffects: Result<Unit>? = null
    private var exportDone = false

    /** Register synchronously at capture, before dispatching a writer or publishing a finishable state. */
    fun register(sessionId: String, setId: String?): Attempt {
        while (true) {
            val current = state.value
            val previous = current.attempts[sessionId]
            check(previous == null || previous.setId == setId) { "Changed set identity for $sessionId" }
            if (previous != null && !previous.isFailed) return previous
            check(!current.sealed || previous != null) { "Unexpected late commit $sessionId for $routineSessionId" }
            val attempt = Attempt(setId)
            if (state.compareAndSet(current, current.copy(attempts = current.attempts + (sessionId to attempt)))) return attempt
        }
    }

    /** Close admission under the transition owner, even if finish will run in a child coroutine. */
    fun seal() { state.updateAndGet { it.copy(sealed = true) } }

    /** Export failures are retryable without repeating teardown/credit or touching set history. */
    suspend fun finish(
        onCommitted: () -> Unit,
        backupEnabled: () -> Boolean,
        export: suspend (ownerProfileId: String, routineSessionId: String) -> Unit,
    ): Result<Unit> = finishMutex.withLock {
        seal()
        for ((sessionId, attempt) in state.value.attempts) {
            val failure = attempt.await().exceptionOrNull() ?: continue
            return@withLock Result.failure(IllegalStateException("Routine $routineSessionId, session $sessionId, set ${attempt.setId} not committed", failure))
        }
        // A thrown teardown may already have dispatched side effects. Never repeat it blindly.
        val effects = finishEffects ?: runCatching(onCommitted).also { finishEffects = it }
        effects.exceptionOrNull()?.let { if (it is CancellationException) throw it else return@withLock effects }
        if (!exportDone) {
            try {
                if (backupEnabled()) export(ownerProfileId, routineSessionId)
                exportDone = true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return@withLock Result.failure(e)
            }
        }
        Result.success(Unit)
    }
}
