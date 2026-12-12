package com.devil.phoenixproject.presentation.manager

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class RoutineEffortStatus { HIDDEN, CHECKING, READY, SAVING, SAVED, ERROR }
data class RoutineEffortCompletionState(
    val owner: String = "",
    val run: String = "",
    val score: Int? = null,
    val status: RoutineEffortStatus = RoutineEffortStatus.HIDDEN,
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

    fun open(owner: String, run: String) {
        val token = ++generation
        mutable.value = RoutineEffortCompletionState(owner, run, status = RoutineEffortStatus.CHECKING)
        scope.launch {
            val allowed = try { eligible(owner, run) }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { false }
            if (generation == token) mutable.value = mutable.value.copy(status = if (allowed) RoutineEffortStatus.READY else RoutineEffortStatus.HIDDEN)
        }
    }

    fun hide() { generation++; mutable.value = RoutineEffortCompletionState() }

    fun select(score: Int) {
        if (score !in 6..10 || mutable.value.status !in setOf(RoutineEffortStatus.READY, RoutineEffortStatus.SAVING, RoutineEffortStatus.SAVED, RoutineEffortStatus.ERROR)) return
        val current = mutable.value
        val token = ++generation
        mutable.value = current.copy(score = score, status = RoutineEffortStatus.SAVING)
        writes.trySend(Write(current.owner, current.run, score, token))
    }

    fun retry() {
        val current = mutable.value
        if (current.status == RoutineEffortStatus.ERROR) current.score?.let(::select)
    }
}
