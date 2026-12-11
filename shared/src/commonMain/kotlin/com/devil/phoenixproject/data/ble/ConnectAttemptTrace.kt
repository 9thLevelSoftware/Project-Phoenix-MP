package com.devil.phoenixproject.data.ble

import com.juul.kable.State
import kotlinx.atomicfu.locks.reentrantLock
import kotlinx.atomicfu.locks.withLock

/**
 * Issue #1490: how far one physical connect attempt got, for the Settings log export.
 *
 * Kable reports `Connected` only after the link is up and services are discovered, so the
 * furthest stage tells "the phone never linked" apart from "the link came up but discovery
 * stalled". Times are milliseconds from the start of the attempt.
 */
internal class ConnectAttemptTrace(private val startedAtMs: Long) {
    enum class Stage(val label: String) {
        LINK("link setup"),
        SERVICES("service discovery"),
        OBSERVES("notification setup"),
        CONNECTED("connected"),
    }

    private val lock = reentrantLock()
    private val reachedAtMs = arrayOfNulls<Long>(Stage.entries.size)

    /** Recorded from Kable's state flow; a conflated flow may skip a stage, never reorder one. */
    fun record(state: State, atMs: Long) {
        val stage = when (state) {
            State.Connecting.Bluetooth -> Stage.LINK
            State.Connecting.Services -> Stage.SERVICES
            State.Connecting.Observes -> Stage.OBSERVES
            is State.Connected -> Stage.CONNECTED
            else -> return
        }
        lock.withLock {
            if (reachedAtMs[stage.ordinal] == null) reachedAtMs[stage.ordinal] = atMs - startedAtMs
        }
    }

    /** The furthest stage reached, or null if Kable never started link setup. */
    fun furthest(): Stage? = lock.withLock { Stage.entries.lastOrNull { reachedAtMs[it.ordinal] != null } }

    /** e.g. `link=+0ms; services=-; observes=-; connected=-; elapsedMs=15000` */
    fun describe(nowMs: Long): String = lock.withLock {
        Stage.entries.joinToString("; ", postfix = "; elapsedMs=${nowMs - startedAtMs}") { stage ->
            "${stage.name.lowercase()}=${reachedAtMs[stage.ordinal]?.let { "+${it}ms" } ?: "-"}"
        }
    }
}
