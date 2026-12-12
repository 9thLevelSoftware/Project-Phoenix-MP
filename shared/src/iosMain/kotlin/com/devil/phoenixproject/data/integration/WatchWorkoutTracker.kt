package com.devil.phoenixproject.data.integration

import com.devil.phoenixproject.presentation.components.WatchLinkState
import com.devil.phoenixproject.presentation.manager.WatchRepCue
import com.devil.phoenixproject.presentation.manager.WatchSetProgress
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

/** Watch heart-rate samples older than this on arrival are dropped. */
internal const val WATCH_HR_MAX_AGE_MS = 10_000L

/** The live watch BPM is cleared when no fresh sample arrives for this long. */
internal const val WATCH_HR_EXPIRY_MS = 15_000L

/** Mirrored sessions kept alive at once; a session leaves when it ends, fails or disconnects. */
private const val MAX_RETAINED_SESSIONS = 8

/** A launched workout whose watch has not reported within this long is logged as unanswered. */
internal const val WATCH_REPLY_TIMEOUT_MS = 60_000L

/**
 * A recording watch sends heart rate, and a heartbeat every 10 s. When the current watch session sends
 * nothing for this long it is treated as stopped, even if HealthKit reported no state change.
 */
internal const val WATCH_SILENCE_MS = 30_000L

/** A watch workout lost mid-workout is relaunched automatically this many times per Phoenix workout; Retry stays offered. */
internal const val WATCH_AUTO_RELAUNCH_LIMIT = 3

/** Wait before an automatic relaunch, so a session that is only reconnecting can come back by itself first. */
internal const val WATCH_AUTO_RELAUNCH_DELAY_MS = 5_000L

/** The [WatchWorkoutMessage.endedOnWatch] reason for the End button on the watch: the user meant it, so no relaunch. */
internal const val WATCH_ENDED_BY_USER = "user"

internal enum class WatchLogLevel { INFO, WARNING }

/**
 * One JSON message on the mirrored session. Every message names the Phoenix [workoutId] it belongs to.
 * Watch → phone: [started] once the watch is recording (with the [lapLength] it was launched with), then
 * [heartRate] measured at [timeMs], an [alive] heartbeat, [watchError] for each failure on the watch, and
 * [endedOnWatch] (the reason) when the watch ends the workout without being told to. [heartbeat] in
 * `started` says the watch sends heartbeats and end reports; only such a watch is relaunched automatically.
 * `started` also names the watch ([watchModel], [watchOs]) and its Phoenix app build ([watchAppBuild]).
 * Phone → watch: [end], or [endAtMs] (wall clock) for a workout recording its recovery, so the watch ends
 * it even if the phone is suspended, with [recoveryStartedAtMs]; and [set], the set in focus, with [startedAtMs] (when the Phoenix workout
 * started, so a relaunched watch keeps its elapsed time), in a message of its own whenever it changes and with
 * every heartbeat (a lost send is repaired), so a watch that cannot decode it loses only that snapshot.
 */
@Serializable
internal data class WatchWorkoutMessage(
    val workoutId: Long? = null,
    val started: Boolean? = null,
    val heartRate: Double? = null,
    val timeMs: Long? = null,
    val end: Boolean? = null,
    val lapLength: Double? = null,
    val watchError: String? = null,
    val endAtMs: Long? = null,
    val alive: Boolean? = null,
    val endedOnWatch: String? = null,
    val heartbeat: Boolean? = null,
    val watchModel: String? = null,
    val watchOs: String? = null,
    val watchAppBuild: String? = null,
    val set: WatchSetProgress? = null,
    val startedAtMs: Long? = null,
    val recoveryStartedAtMs: Long? = null,
    /** A single rep tap, separate from the set snapshots resent with each heartbeat. */
    val repCueAtMs: Long? = null,
) {
    /** "Watch7,1, watchOS 11.2, app build 202612091200", from whichever parts the watch sent. */
    val watchDescription: String?
        get() = listOfNotNull(watchModel, watchOs?.let { "watchOS $it" }, watchAppBuild?.let { "app build $it" })
            .takeIf { it.isNotEmpty() }?.joinToString()
}

/**
 * Pairs each Phoenix workout with the watch workout launched for it, by workout id.
 * Apple Health is not its concern: Phoenix and the watch each save their own workout.
 * Not thread-safe: callers confine it to one thread.
 */
internal class WatchWorkoutTracker<S : Any>(
    private val scope: CoroutineScope,
    private val now: () -> Long,
    /**
     * Launches the watch for [workoutId]; [attempt] scopes the result to this launch. [automatic] marks a
     * relaunch Phoenix made by itself, which the watch ignores for a workout the user ended on it.
     */
    private val launch: (workoutId: Long, attempt: Int, automatic: Boolean) -> Unit,
    private val send: (S, WatchWorkoutMessage) -> Unit,
    /** Returns false when Phoenix ignored the sample (a strap is connected). */
    private val onHeartRate: (Int) -> Boolean,
    private val onHeartRateEnded: () -> Unit,
    /** A Connection Logs line and the workout it is about, if any. */
    private val logLine: (WatchLogLevel, String, Long?) -> Unit = { _, _, _ -> },
) {
    private fun log(level: WatchLogLevel, message: String, workoutId: Long? = currentId) = logLine(level, message, workoutId)

    private var currentId: Long? = null
    private var currentStartedAtMs: Long? = null
    private var mirror: S? = null
    private var heardFromWatch = false
    private var loggedHeartRate = false
    private var replyTimeout: Job? = null
    private var attempt = 0
    private var lastMismatchLogged: Long? = null
    private var recoveryEndsAtMs: Long? = null
    private var recoveryStartedAtMs: Long? = null
    private var recoveryDeadlineSentTo: S? = null
    /** Phoenix's latest set snapshot, and the mirror it was last sent to. */
    private var setProgress: WatchSetProgress? = null
    private var setProgressSentTo: S? = null
    /** Fires when the current mirror goes silent. */
    private var silence: Job? = null
    private var autoRelaunch: Job? = null
    private var autoRelaunches = 0
    /** The launch attempt Phoenix made by itself, if the latest one is. */
    private var automaticAttempt: Int? = null
    /** The current watch sends heartbeats and end reports (it says so in `started` and every heartbeat). */
    private var watchReportsLiveness = false
    /** The session the current workout was last heard on; end reports from earlier sessions are stale. */
    private var latestRecording: S? = null
    /** The user ended the watch workout on the watch: only Retry launches it again. */
    private var endedByUserOnWatch = false
    /** Sessions that ended or failed. They can never record again, so a late message must not revive one. */
    private val deadSessions = ArrayDeque<S>()
    /**
     * Sessions that disconnected. HealthKit invalidates the object and hands it over again ([handedOff]) on
     * reconnection, so nothing queued on it (not even `started`) revives it before that.
     */
    private val disconnectedSessions = ArrayDeque<S>()
    /** Every mirrored session handed to the phone, held from handoff until it ends or disconnects. */
    private val retained = ArrayDeque<S>()
    /**
     * Recently ended workouts; each new handoff or reconnect is told to end them, because [send] cannot
     * report a failure and the watch may have missed the end. The watch ignores an end for another workout.
     */
    private val endedWorkouts = ArrayDeque<Long>()
    private var heartRateExpiry: Job? = null
    private val _state = MutableStateFlow<WatchLinkState>(WatchLinkState.Idle)
    val state: StateFlow<WatchLinkState> = _state.asStateFlow()

    fun workoutStarted(workoutId: Long) {
        if (workoutId == currentId) return
        currentId?.let(::workoutEnded)
        currentId = workoutId
        currentStartedAtMs = now()
        recoveryEndsAtMs = null
        recoveryStartedAtMs = null
        recoveryDeadlineSentTo = null
        setProgressSentTo = null
        endedWorkouts.remove(workoutId)
        loggedHeartRate = false
        autoRelaunches = 0
        watchReportsLiveness = false
        endedByUserOnWatch = false
        latestRecording = null
        log(WatchLogLevel.INFO, "Phoenix workout $workoutId started; launching the Apple Watch workout")
        launchCurrent(workoutId)
    }

    /** The workout finished and records its recovery until [endsAtMs]; the watch is told so it can end it itself. */
    fun workoutRecovering(workoutId: Long, endsAtMs: Long) {
        if (workoutId != currentId) return
        recoveryEndsAtMs = endsAtMs
        recoveryStartedAtMs = now()
        // A watch lost just before End is not relaunched for the recovery.
        autoRelaunch?.cancel()
        autoRelaunch = null
        if (attempt == automaticAttempt && _state.value == WatchLinkState.Connecting) {
            _state.value = WatchLinkState.Failed("watch stopped")
        }
        log(WatchLogLevel.INFO, "Phoenix workout $workoutId finished; the Apple Watch records the recovery (ends by $endsAtMs)")
        mirror?.let(::sendRecoveryDeadline)
    }

    private fun sendRecoveryDeadline(session: S) {
        val workoutId = currentId ?: return
        val endsAtMs = recoveryEndsAtMs ?: return
        if (recoveryDeadlineSentTo === session) return
        recoveryDeadlineSentTo = session
        send(session, WatchWorkoutMessage(workoutId = workoutId, endAtMs = endsAtMs, recoveryStartedAtMs = recoveryStartedAtMs))
    }

    fun cueRep(cue: WatchRepCue) {
        val session = mirror ?: return
        if (cue.workoutId != currentId || recoveryEndsAtMs != null) return
        send(session, WatchWorkoutMessage(workoutId = cue.workoutId, repCueAtMs = cue.atMs))
    }

    /** The set in focus changed: the current watch session is told at once, and any later one when it is first heard. */
    fun setProgress(progress: WatchSetProgress) {
        setProgress = progress
        setProgressSentTo = null
        mirror?.let(::sendSetProgress)
    }

    private fun sendSetProgress(session: S) {
        val workoutId = currentId ?: return
        val progress = setProgress ?: return
        if (setProgressSentTo === session) return
        setProgressSentTo = session
        send(session, WatchWorkoutMessage(workoutId = workoutId, set = progress, startedAtMs = currentStartedAtMs))
    }

    /** Connect watch: launches the watch again for the running workout. False when no workout is running. */
    fun relaunch(): Boolean {
        val workoutId = currentId ?: return false
        log(WatchLogLevel.INFO, "Connect watch: launching the Apple Watch again for workout $workoutId")
        autoRelaunches = 0
        endedByUserOnWatch = false
        launchCurrent(workoutId, automatic = false)
        return true
    }

    /**
     * True while [attempt] is the latest launch of the running workout [workoutId]. An automatic relaunch
     * stops counting once the recovery starts or the user ends the watch workout (checked again just before
     * the watch is launched).
     */
    fun isCurrentAttempt(workoutId: Long, attempt: Int): Boolean =
        workoutId == currentId && attempt == this.attempt &&
            !(attempt == automaticAttempt && (recoveryEndsAtMs != null || endedByUserOnWatch))

    /** startWatchApp reported [reason] for that launch. */
    fun launchFailed(workoutId: Long, attempt: Int, reason: String) {
        if (isCurrentAttempt(workoutId, attempt) && _state.value != WatchLinkState.Connected) {
            _state.value = WatchLinkState.Failed(reason)
        }
    }

    private fun launchCurrent(workoutId: Long, automatic: Boolean = false) {
        autoRelaunch?.cancel()
        autoRelaunch = null
        heardFromWatch = false
        _state.value = WatchLinkState.Connecting
        val launchAttempt = ++attempt
        automaticAttempt = launchAttempt.takeIf { automatic }
        launch(workoutId, launchAttempt, automatic)
        replyTimeout?.cancel()
        replyTimeout = scope.launch {
            delay(WATCH_REPLY_TIMEOUT_MS)
            if (isCurrentAttempt(workoutId, launchAttempt) && !heardFromWatch) {
                log(
                    WatchLogLevel.WARNING,
                    "No message from the Apple Watch for workout $workoutId after ${WATCH_REPLY_TIMEOUT_MS / 1000} s " +
                        "(launch failed, watch app not started, or mirroring to the iPhone failed)",
                )
                if (_state.value == WatchLinkState.Connecting) _state.value = WatchLinkState.Failed("no reply from the watch")
            }
        }
    }

    fun workoutEnded(workoutId: Long) {
        if (workoutId != currentId) return
        currentId = null
        replyTimeout?.cancel()
        replyTimeout = null
        stopWatching()
        log(
            WatchLogLevel.INFO,
            if (mirror != null) "Phoenix workout $workoutId ended; sending end to the Apple Watch"
            else "Phoenix workout $workoutId ended with no mirrored watch session; end queued for the next handoff",
            workoutId,
        )
        mirror?.let { send(it, endMessage(workoutId)) }
        // Queued even when sent: the send may fail, or there was no mirror (watch out of reach or not
        // reported yet). The next handoff or reconnect is told at once.
        endedWorkouts.addLast(workoutId)
        if (endedWorkouts.size > MAX_RETAINED_SESSIONS) endedWorkouts.removeFirst()
        mirror = null
        clearHeartRate()
        _state.value = WatchLinkState.Idle
    }

    /**
     * HealthKit handed over a mirrored session, new or reconnected. It is retained at once; its messages
     * say which workout it is. It is told at once to end every recently ended workout.
     */
    fun handedOff(session: S) {
        disconnectedSessions.removeAll { it === session }
        retain(session)
        log(WatchLogLevel.INFO, "Apple Watch mirrored session handed off (current workout ${currentId ?: "none"})")
        endedWorkouts.filter { it != currentId }.forEach { send(session, endMessage(it)) }
    }

    /** A message from a mirrored watch session, new or reconnected. Its id decides where it belongs. */
    fun receive(session: S, message: WatchWorkoutMessage) {
        val usable = !isDead(session) && !isDisconnected(session)
        if (usable) retain(session)
        message.watchError?.let { error ->
            log(WatchLogLevel.WARNING, "Apple Watch (workout ${message.workoutId}): $error", message.workoutId)
            if (message.workoutId == currentId) {
                heardFromWatch = true
                _state.value = WatchLinkState.Failed(error)
            }
            // A failure report carries the workout it happened in, which may be an earlier one.
            if (message.started != true && message.heartRate == null) return
        }
        val workoutId = message.workoutId ?: return
        // Even from a session already reported ended: the user's End must still stop a pending relaunch.
        message.endedOnWatch?.let { reason -> return endedOnWatch(session, workoutId, reason) }
        // An ended, failed or disconnected session cannot record: a message it sent before (it may arrive after
        // the state change) must not make it the mirror again and show the watch as connected.
        if (!usable) return
        if (workoutId != currentId) {
            // A workout Phoenix already ended (its end was lost, or it reconnected): end it again.
            if (message.started == true || workoutId != lastMismatchLogged) {
                lastMismatchLogged = workoutId
                log(
                    WatchLogLevel.WARNING,
                    "Apple Watch sent workout $workoutId but Phoenix's current workout is ${currentId ?: "none"}; " +
                        "replying end($workoutId)" + (message.lapLength?.let { " (watch launch lapLength $it)" } ?: ""),
                )
            }
            if (mirror === session) dropMirror()
            send(session, endMessage(workoutId))
            return
        }
        heardFromWatch = true
        if (message.started == true) {
            watchReportsLiveness = message.heartbeat == true
            _state.value = WatchLinkState.Connected
            val details = listOfNotNull(message.lapLength?.let { "lapLength $it" }, message.watchDescription)
            log(
                WatchLogLevel.INFO,
                "Apple Watch workout $workoutId is recording" + (details.takeIf { it.isNotEmpty() }?.joinToString(prefix = " (", postfix = ")") ?: ""),
            )
        }
        // A heartbeat also carries the flag, in case `started` was lost.
        if (message.heartbeat == true) watchReportsLiveness = true
        if (message.alive == true) _state.value = WatchLinkState.Connected
        mirror = session
        latestRecording = session
        heard(session, workoutId)
        sendRecoveryDeadline(session)
        // A watch that (re)announces itself may have lost its state with a relaunch, and a send can fail
        // unreported: each heartbeat gets the snapshot again.
        if (message.started == true || message.alive == true) setProgressSentTo = null
        sendSetProgress(session)
        forwardHeartRate(workoutId, message)
    }

    /**
     * The session ended or failed ([final]: it can never record again), or disconnected (it may reconnect):
     * release it, and stop using it as the mirror. Losing the mirror mid-workout relaunches the watch.
     */
    fun detach(session: S, reason: String, final: Boolean = false) {
        retained.removeAll { it === session }
        if (final) markDead(session) else markDisconnected(session)
        if (mirror === session) {
            log(WatchLogLevel.WARNING, "Apple Watch session for workout $currentId $reason")
            dropMirror()
            if (currentId != null) watchLost("watch session $reason", relaunch = true)
        }
    }

    /** The watch reported that it ended [workoutId] itself, for [reason]. */
    private fun endedOnWatch(session: S, workoutId: Long, reason: String) {
        markDead(session)
        if (workoutId != currentId) return
        // The mirror may be gone (a disconnect), but a newer recording still outranks this report.
        val current = latestRecording
        if (current != null && current !== session) {
            // Late news from an earlier session: a newer one is already recording this workout.
            log(WatchLogLevel.INFO, "An earlier Apple Watch session of workout $workoutId reported it ended ($reason)")
            return
        }
        heardFromWatch = true
        watchReportsLiveness = true
        log(WatchLogLevel.WARNING, "Apple Watch ended workout $workoutId itself ($reason)")
        if (mirror === session) dropMirror()
        val byUser = reason == WATCH_ENDED_BY_USER
        if (byUser) endedByUserOnWatch = true
        watchLost(if (byUser) "ended on the watch" else "watch workout ended ($reason)", relaunch = !byUser)
    }

    /** The current mirror sent a message: it is alive, so any pending relaunch is moot; watch for silence. */
    private fun heard(session: S, workoutId: Long) {
        autoRelaunch?.cancel()
        autoRelaunch = null
        silence?.cancel()
        silence = null
        // An older watch app sends no heartbeat, so a pause in its heart rate is not silence.
        if (!watchReportsLiveness) return
        silence = scope.launch {
            delay(WATCH_SILENCE_MS)
            if (currentId != workoutId || mirror !== session) return@launch
            log(
                WatchLogLevel.WARNING,
                "No message from the Apple Watch for workout $workoutId in ${WATCH_SILENCE_MS / 1000} s; treating its workout as stopped",
            )
            dropMirror()
            watchLost("watch stopped responding", relaunch = true)
        }
    }

    /**
     * The watch workout of the running Phoenix workout stopped. Shown as failed (with Retry), and launched
     * again after a short wait unless the user ended it on the watch, the workout is recording its recovery,
     * the watch app is too old to report its state, or the automatic attempts are used up.
     */
    private fun watchLost(reason: String, relaunch: Boolean) {
        silence?.cancel()
        silence = null
        val workoutId = currentId ?: return
        _state.value = WatchLinkState.Failed(reason)
        if (!relaunch || recoveryEndsAtMs != null || endedByUserOnWatch) {
            autoRelaunch?.cancel()
            autoRelaunch = null
            return
        }
        if (autoRelaunch?.isActive == true) return // already scheduled for this loss
        if (!watchReportsLiveness) {
            log(WatchLogLevel.INFO, "This Apple Watch app does not report its state; not relaunching it automatically (tap Retry)")
            return
        }
        if (autoRelaunches >= WATCH_AUTO_RELAUNCH_LIMIT) {
            log(WatchLogLevel.WARNING, "Apple Watch workout $workoutId lost again; not relaunching automatically (tap Retry)")
            return
        }
        val relaunchNumber = ++autoRelaunches
        autoRelaunch?.cancel()
        autoRelaunch = scope.launch {
            delay(WATCH_AUTO_RELAUNCH_DELAY_MS)
            // The session reconnected and spoke meanwhile, the workout ended or is recovering, or the user ended it.
            if (currentId != workoutId || mirror != null || recoveryEndsAtMs != null || endedByUserOnWatch) return@launch
            log(
                WatchLogLevel.INFO,
                "Relaunching the Apple Watch for workout $workoutId automatically ($relaunchNumber of $WATCH_AUTO_RELAUNCH_LIMIT)",
            )
            launchCurrent(workoutId, automatic = true)
        }
    }

    private fun stopWatching() {
        silence?.cancel()
        silence = null
        autoRelaunch?.cancel()
        autoRelaunch = null
    }

    private fun isDead(session: S): Boolean = deadSessions.any { it === session }

    private fun isDisconnected(session: S): Boolean = disconnectedSessions.any { it === session }

    private fun markDisconnected(session: S) {
        if (isDisconnected(session)) return
        disconnectedSessions.addLast(session)
        if (disconnectedSessions.size > MAX_RETAINED_SESSIONS * 2) disconnectedSessions.removeFirst()
    }

    /** Still retained until HealthKit reports its end ([detach]). */
    private fun markDead(session: S) {
        if (isDead(session)) return
        deadSessions.addLast(session)
        if (deadSessions.size > MAX_RETAINED_SESSIONS * 2) deadSessions.removeFirst()
    }

    private fun dropMirror() {
        mirror = null
        clearHeartRate()
    }

    /** True while [session] is held. */
    fun isRetained(session: S): Boolean = retained.any { it === session }

    private fun retain(session: S) {
        if (isRetained(session)) return
        retained.addLast(session)
        if (retained.size > MAX_RETAINED_SESSIONS) {
            val oldest = retained.first { it !== mirror }
            retained.removeAll { it === oldest }
        }
    }

    private fun endMessage(workoutId: Long) = WatchWorkoutMessage(workoutId = workoutId, end = true)

    private fun forwardHeartRate(workoutId: Long, message: WatchWorkoutMessage) {
        val bpm = message.heartRate ?: return
        val sampledAt = message.timeMs ?: return
        val ageMs = now() - sampledAt
        if (ageMs > WATCH_HR_MAX_AGE_MS) {
            logFirstHeartRate { "First Apple Watch heart rate for workout $workoutId dropped: sample is $ageMs ms old" }
            return
        }
        val accepted = onHeartRate(bpm.roundToInt())
        _state.value = WatchLinkState.Connected
        logFirstHeartRate {
            "First Apple Watch heart rate for workout $workoutId received (${ageMs} ms old)" +
                if (accepted) "" else "; ignored because a heart rate strap is connected"
        }
        heartRateExpiry?.cancel()
        heartRateExpiry = scope.launch {
            delay(WATCH_HR_EXPIRY_MS)
            onHeartRateEnded()
        }
    }

    private fun logFirstHeartRate(message: () -> String) {
        if (loggedHeartRate) return
        loggedHeartRate = true
        log(WatchLogLevel.INFO, message())
    }

    private fun clearHeartRate() {
        heartRateExpiry?.cancel()
        heartRateExpiry = null
        onHeartRateEnded()
    }
}
