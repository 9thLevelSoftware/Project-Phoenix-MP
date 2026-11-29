package com.devil.phoenixproject.presentation.preview

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.devil.phoenixproject.domain.model.ConnectionState
import com.devil.phoenixproject.domain.model.RoutineFlowState
import com.devil.phoenixproject.domain.model.WorkoutState
import com.devil.phoenixproject.presentation.manager.MachineTeardownState
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine

/** No navigation destination, saved-state handle, or access to session actions. */
@Composable
internal fun rememberSimulatedSetHost(
    connection: StateFlow<ConnectionState>,
    workout: StateFlow<WorkoutState>,
    routine: StateFlow<RoutineFlowState>,
    teardown: StateFlow<MachineTeardownState>,
): SimulatedSetPresenter? {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var resumed by remember(lifecycle) { mutableStateOf(false) }
    var eligible by remember(connection, workout, routine, teardown) { mutableStateOf(false) }
    val presenter = remember(lifecycle, connection, workout, routine, teardown) {
        SimulatedSetPresenter(available = {
            lifecycle.currentState == Lifecycle.State.RESUMED &&
                teardown.value == MachineTeardownState.Ready &&
                canSimulate(true, connection.value, workout.value, routine.value)
        })
    }
    DisposableEffect(lifecycle, presenter) {
        val observer = LifecycleEventObserver { _, event ->
            resumed = event == Lifecycle.Event.ON_RESUME
            if (!resumed) presenter.leave(presenter.frame)
        }
        lifecycle.addObserver(observer)
        onDispose {
            presenter.dispose()
            lifecycle.removeObserver(observer)
        }
    }
    LaunchedEffect(presenter) {
        combine(connection, workout, routine, teardown) { c, w, r, t ->
            t == MachineTeardownState.Ready && canSimulate(true, c, w, r)
        }.collect { allowed ->
            if (!allowed) presenter.leave(presenter.frame)
            eligible = allowed
        }
    }
    return presenter.takeIf { resumed && eligible }
}
