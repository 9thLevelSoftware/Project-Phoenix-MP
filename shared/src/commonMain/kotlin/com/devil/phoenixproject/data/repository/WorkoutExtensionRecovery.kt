@file:kotlinx.serialization.UseSerializers(ExtensionRowCodec::class)

package com.devil.phoenixproject.data.repository

import com.devil.phoenixproject.domain.model.Routine
import com.devil.phoenixproject.domain.model.RoutineExercise
import kotlinx.serialization.Serializable

enum class WorkoutExtensionPhase { HELD, UP_NEXT, IN_PROGRESS }

@Serializable
data class WorkoutExtensionSnapshot(
    val generation: Long,
    val phase: WorkoutExtensionPhase,
    val rows: List<RoutineExercise>,
) {
    init {
        require(generation > 0)
        require(rows.isNotEmpty() || phase == WorkoutExtensionPhase.HELD)
        require(rows.distinctBy { it.id }.size == rows.size)
        require(rows.zipWithNext().all { (left, right) -> left.orderIndex < right.orderIndex })
        require(rows.all {
            it.id.isNotBlank() && it.supersetId == null && it.orderInSuperset == 0 && it.orderIndex >= 0 &&
                it.setReps.isNotEmpty() && it.weightPerCableKg.isFinite() && it.weightPerCableKg >= 0 &&
                it.setWeightsPerCableKg.all { kg -> kg.isFinite() && kg >= 0 } && it.powerLoss.isValid()
        })
    }
}

/** Apply only to the freshly loaded (ordered and launch-resolved) template, never save the result. */
fun ActiveWorkoutRuntimeDocument.effectiveRoutineForRecovery(template: Routine): Routine? {
    if (template.id != routineId || template.profileId != profileId) return null
    val snapshot = extension ?: return template
    val rows = snapshot.rows
    val firstOrder = rows.firstOrNull()?.orderIndex
    if (firstOrder != null && (template.exercises.any { it.orderIndex >= firstOrder } ||
            template.supersets.any { it.orderIndex >= firstOrder })) return null
    val savedIds = template.exercises.mapTo(mutableSetOf()) { it.id }
    if (rows.any { it.id in savedIds }) return null
    val effective = template.copy(exercises = template.exercises + rows)
    val source = effective.exercises.getOrNull(sourceExerciseIndex) ?: return null
    if (source.id != routineExerciseId || sourceSetIndex !in source.setReps.indices) return null
    when (snapshot.phase) {
        WorkoutExtensionPhase.UP_NEXT -> {
            // With uneven superset lengths the template's terminal executable set need not
            // belong to its physically last row. Ask the navigation owner about that case.
            if (rows.size == 1 && source.id !in savedIds) return null
            if (rows.size > 1 && source.id != rows[rows.lastIndex - 1].id) return null
            if (sourceSetIndex != source.setReps.lastIndex) return null
        }
        WorkoutExtensionPhase.HELD -> {
            if (rows.isNotEmpty() && source.id != rows.last().id) return null
            if (sourceSetIndex != source.setReps.lastIndex) return null
        }
        WorkoutExtensionPhase.IN_PROGRESS -> if (source.id != rows.last().id) return null
    }
    return effective
}
