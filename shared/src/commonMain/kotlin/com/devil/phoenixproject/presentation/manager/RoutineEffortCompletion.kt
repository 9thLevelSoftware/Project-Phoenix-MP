package com.devil.phoenixproject.presentation.manager

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class RoutineEffortStatus { HIDDEN, CHECKING, UNAVAILABLE, READY, SAVING, SAVED, ERROR }
data class RoutineEffortCompletionState(
    val owner: String = "",
    val run: String = "",
    val score: Int? = null,
    val status: RoutineEffortStatus = RoutineEffortStatus.HIDDEN,
    val completionId: Long = 0L,
)

/** One app-scoped queue orders accepted selections even after the screen is gone. */
class RoutineEffortCompletion(
    private val scope: CoroutineScope,
    private val eligible: suspend (String, String) -> Boolean,
    private val save: suspend (String, String, Int) -> Boolean,
) {
    private data class Write(val owner: String, val run: String, val score: Int, val generation: Long)
    private val mutable = MutableStateFlow(RoutineEffortCompletionState())
    val state = mutable.asStateFlow()
    private val writes = Channel<Write>(Channel.UNLIMITED)
    private var generation = 0L
    // Only retained while this completion is current and its commit has not succeeded.
    private var pendingCommit: (suspend () -> Unit)? = null

    init {
        scope.launch {
            for (write in writes) {
                val succeeded = try { save(write.owner, write.run, write.score) }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) { false }
                if (generation == write.generation) {
                    mutable.value = mutable.value.copy(status = if (succeeded) RoutineEffortStatus.SAVED else RoutineEffortStatus.ERROR)
                }
            }
        }
    }

    fun open(owner: String, run: String, commit: (suspend () -> Unit)? = null) {
        val token = ++generation
        pendingCommit = commit
        mutable.value = RoutineEffortCompletionState(owner, run, status = RoutineEffortStatus.CHECKING, completionId = token)
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            val status = try {
                commit?.invoke()
                if (generation != token) return@launch
                pendingCommit = null
                if (eligible(owner, run)) RoutineEffortStatus.READY else RoutineEffortStatus.HIDDEN
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                RoutineEffortStatus.UNAVAILABLE
            }
            if (generation == token) mutable.value = mutable.value.copy(status = status)
        }
    }

    fun hide() {
        generation++
        pendingCommit = null
        mutable.value = RoutineEffortCompletionState()
    }

    fun select(rendered: RoutineEffortCompletionState, score: Int) {
        val current = mutable.value
        if (rendered.completionId != current.completionId || rendered.owner != current.owner || rendered.run != current.run) return
        if (score !in 6..10 || current.status !in setOf(RoutineEffortStatus.READY, RoutineEffortStatus.SAVING, RoutineEffortStatus.SAVED, RoutineEffortStatus.ERROR)) return
        val token = ++generation
        mutable.value = current.copy(score = score, status = RoutineEffortStatus.SAVING)
        writes.trySend(Write(current.owner, current.run, score, token))
    }

    fun retry(rendered: RoutineEffortCompletionState) {
        val current = mutable.value
        // Don't retry another completion or a different score's save failure.
        if (rendered != current) return
        when (current.status) {
            RoutineEffortStatus.UNAVAILABLE -> open(current.owner, current.run, pendingCommit)
            RoutineEffortStatus.ERROR -> current.score?.let { select(rendered, it) }
            else -> Unit
        }
    }
}
