package com.devil.phoenixproject.presentation.manager

import com.devil.phoenixproject.data.preferences.RoutineEffortMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal data class RoutineEffortRun(val owner: String, val run: String, val mode: RoutineEffortMode)

internal class RoutineEffortRunSnapshot {
    private val mutable = MutableStateFlow<RoutineEffortRun?>(null)
    val value = mutable.asStateFlow()

    fun start(owner: String, run: String, mode: RoutineEffortMode) {
        if (mutable.value?.let { it.owner == owner && it.run == run } != true) {
            mutable.value = RoutineEffortRun(owner, run, mode)
        }
    }

    fun restore(owner: String, run: String, mode: String) {
        mutable.value = RoutineEffortRun(owner, run, RoutineEffortMode.entries.firstOrNull { it.name == mode } ?: RoutineEffortMode.AFTER_EACH_SET)
    }

    fun modeFor(owner: String, run: String): String = mutable.value
        ?.takeIf { it.owner == owner && it.run == run }?.mode?.name ?: RoutineEffortMode.AFTER_EACH_SET.name

    fun suppressLiveRpe(owner: String, run: String, partner: Boolean, justLift: Boolean): Boolean =
        !partner && !justLift && modeFor(owner, run) == RoutineEffortMode.AT_END.name
}
