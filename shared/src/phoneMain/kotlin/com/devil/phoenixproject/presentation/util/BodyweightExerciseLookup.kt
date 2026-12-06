package com.devil.phoenixproject.presentation.util

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import com.devil.phoenixproject.data.repository.ExerciseRepository

/**
 * The subset of [exerciseIds] that the library classifies as bodyweight.
 *
 * A saved bodyweight set or PR records the lifter's effective body load in the same fields a cable
 * set uses for its per-cable load, so a reporting surface must not label those "/cable". Unknown
 * ids, and every id while the lookup is running, read as cable.
 */
@Composable
fun rememberBodyweightExerciseIds(repository: ExerciseRepository, exerciseIds: List<String>): Set<String> {
    val ids by produceState(emptySet<String>(), repository, exerciseIds) {
        value = exerciseIds.distinct().filter { repository.getExerciseById(it)?.isBodyweight == true }.toSet()
    }
    return ids
}
