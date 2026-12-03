package com.devil.phoenixproject.data.integration

import com.devil.phoenixproject.domain.model.WorkoutState
import kotlin.math.roundToInt
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

internal const val WATCH_END_DEBOUNCE_MS = 5_000L
internal const val WATCH_ENDED_GRACE_MS = 5_000L
internal const val WATCH_OUTCOME_TIMEOUT_MS = 120_000L
private const val MAX_SPANS = 20

@Serializable
internal data class WatchWorkoutMessage(
    val heartRate: Double? = null,
    val saved: Boolean? = null,
    val end: Boolean? = null,
)

/** Whether a watch workout should be running; brief gaps between sets do not end it. */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun watchWorkoutActivity(
    inWorkoutSession: Flow<Boolean>,
    workoutState: Flow<WorkoutState>,
): Flow<Boolean> = combine(inWorkoutSession, workoutState) { inSession, state ->
    inSession && state !is WorkoutState.RoutineComplete
}
    .distinctUntilChanged()
    .mapLatest { active ->
        if (!active) delay(WATCH_END_DEBOUNCE_MS)
        active
    }
    .distinctUntilChanged()

/**
 * Pairs Phoenix workout sessions with mirrored watch sessions of type [S].
 * Not thread-safe: callers confine it to one thread.
 */
internal class WatchWorkoutTracker<S : Any>(
    private val scope: CoroutineScope,
    private val now: () -> Long,
    private val send: (S, WatchWorkoutMessage) -> Unit,
    private val onHeartRate: (Int) -> Unit,
    private val onHeartRateEnded: () -> Unit,
) {
    private class Span<S>(val session: S, val startMs: Long) {
        var endMs: Long? = null
        val saved = CompletableDeferred<Boolean>()
    }

    var wanted = false
        private set
    private var mirrored: S? = null
    private val spans = mutableListOf<Span<S>>()

    fun start() {
        wanted = true
    }

    fun end() {
        if (!wanted) return
        wanted = false
        mirrored?.let { session -> spanFor(session)?.let(::close) }
        onHeartRateEnded()
    }

    fun attach(session: S, startMs: Long?) {
        mirrored = session
        val span = Span(session, startMs ?: now())
        spans += span
        if (spans.size > MAX_SPANS) spans.removeAt(0)
        if (!wanted) close(span)
    }

    fun detach(session: S) {
        val span = spanFor(session) ?: return
        if (span.endMs == null) span.endMs = now()
        if (mirrored === session) {
            mirrored = null
            onHeartRateEnded()
        }
        scope.launch {
            delay(WATCH_ENDED_GRACE_MS)
            span.saved.complete(false)
        }
    }

    fun receive(session: S, message: WatchWorkoutMessage) {
        message.heartRate?.let { bpm ->
            if (mirrored === session && wanted) onHeartRate(bpm.roundToInt())
        }
        if (message.saved == true) spanFor(session)?.saved?.complete(true)
    }

    /** True when the watch saved a workout overlapping [startMs]..[endMs]. Waits for that watch workout to finish. */
    suspend fun savedWorkoutCovers(startMs: Long, endMs: Long): Boolean {
        val span = spans.lastOrNull { it.startMs <= endMs && (it.endMs ?: Long.MAX_VALUE) >= startMs } ?: return false
        return span.saved.await()
    }

    private fun close(span: Span<S>) {
        if (span.endMs != null) return
        span.endMs = now()
        send(span.session, WatchWorkoutMessage(end = true))
        scope.launch {
            delay(WATCH_OUTCOME_TIMEOUT_MS)
            span.saved.complete(false)
        }
    }

    private fun spanFor(session: S): Span<S>? = spans.lastOrNull { it.session === session }
}
