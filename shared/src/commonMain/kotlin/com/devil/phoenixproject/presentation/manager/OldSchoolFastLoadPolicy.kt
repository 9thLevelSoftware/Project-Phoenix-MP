package com.devil.phoenixproject.presentation.manager

import com.devil.phoenixproject.domain.model.WorkoutParameters
import kotlinx.atomicfu.locks.reentrantLock
import kotlinx.atomicfu.locks.withLock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Build-scoped availability for the one-set Old School Fast load flow. */
data class OldSchoolFastLoadPolicy(val enabled: Boolean)

data class OldSchoolFastLoadReview(
    val token: Long,
    val parameters: WorkoutParameters,
    val connectionGeneration: Long = 0L,
)

/** Serializes handle-start admission against an explicitly reviewed phone start. */
internal class OldSchoolFastLoadAdmission {
    private sealed interface State {
        data object Idle : State
        data class Review(val value: OldSchoolFastLoadReview) : State
        data class Starting(
            val id: Long,
            val fastLoad: Boolean,
            val parameters: WorkoutParameters,
            val connectionGeneration: Long,
            /** Consent was given on a connection that has since changed; the start must not write. */
            val revoked: Boolean = false,
        ) : State
    }

    private val lock = reentrantLock()
    private var nextId = 0L
    private var state: State = State.Idle
    private val _review = MutableStateFlow<OldSchoolFastLoadReview?>(null)
    val review: StateFlow<OldSchoolFastLoadReview?> = _review.asStateFlow()

    private var connectionGeneration = 0L
    private var connectionEverObserved = false

    fun updateConnectionGeneration(generation: Long) {
        lock.withLock {
            if (connectionEverObserved && generation != connectionGeneration) {
                // A review is discarded outright. An admitted fast start is revoked, not downgraded:
                // the engine refuses the write (isRevoked) so no frame reaches a different trainer.
                // The id stays so finish() still releases the reservation.
                when (val current = state) {
                    is State.Review -> {
                        state = State.Idle
                        _review.value = null
                    }
                    is State.Starting -> if (current.fastLoad) state = current.copy(fastLoad = false, revoked = true)
                    State.Idle -> Unit
                }
            }
            connectionGeneration = generation
            connectionEverObserved = true
        }
    }

    fun arm(parameters: WorkoutParameters): OldSchoolFastLoadReview? = lock.withLock {
        if (state != State.Idle) return null
        val review = OldSchoolFastLoadReview(++nextId, parameters, connectionGeneration)
        state = State.Review(review)
        _review.value = review
        review
    }

    fun claimHandleStart(parameters: WorkoutParameters): Long? = lock.withLock {
        if (state != State.Idle) return null
        val id = ++nextId
        state = State.Starting(id, fastLoad = false, parameters = parameters, connectionGeneration = connectionGeneration)
        id
    }

    fun confirm(token: Long, current: WorkoutParameters, connectionGeneration: Long): Long? = lock.withLock {
        val pending = (state as? State.Review)?.value ?: return null
        if (pending.token != token || pending.parameters != current || pending.connectionGeneration != connectionGeneration) return null
        state = State.Starting(token, fastLoad = true, parameters = pending.parameters, connectionGeneration = connectionGeneration)
        _review.value = null
        token
    }

    /** True when a fast start for [id] lost its consent to a connection change before the write. */
    fun isRevoked(id: Long): Boolean = lock.withLock {
        (state as? State.Starting)?.let { it.id == id && it.revoked } == true
    }

    fun isFastLoad(id: Long, current: WorkoutParameters): Boolean = lock.withLock {
        val starting = state as? State.Starting ?: return false
        starting.id == id && starting.fastLoad && starting.parameters == current &&
            starting.connectionGeneration == connectionGeneration
    }

    fun cancelReview(token: Long? = null) {
        lock.withLock {
            val pending = state as? State.Review ?: return@withLock
            if (token != null && pending.value.token != token) return@withLock
            state = State.Idle
            _review.value = null
        }
    }

    fun finish(id: Long) {
        lock.withLock {
            val starting = state as? State.Starting ?: return@withLock
            if (starting.id != id) return@withLock
            state = State.Idle
            _review.value = null
        }
    }
}