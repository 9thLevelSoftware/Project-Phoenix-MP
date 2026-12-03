package com.devil.phoenixproject.presentation.components.exercisepicker

import com.devil.phoenixproject.domain.model.Exercise
import com.devil.phoenixproject.presentation.viewmodel.AssessmentStep
import kotlin.test.Test
import kotlin.test.assertEquals

class AssessmentPickerFiltersTest {
    private val exercises = listOf(
        Exercise(id = "Barbell_Curl", name = "Barbell Curl", muscleGroup = "Arms", equipment = "BAR", isFavorite = true, isCustom = true),
        Exercise(id = "other", name = "Barbell Curl Variation", muscleGroup = "Arms", equipment = "BAR", isFavorite = true, isCustom = true),
        Exercise(id = "Barbell_Squat", name = "Squat", muscleGroup = "Legs", equipment = "BAR", isFavorite = false, isCustom = false),
        Exercise(id = "custom", name = "Custom Curl", muscleGroup = "Arms", equipment = "BAR", isFavorite = false, isCustom = true),
    )

    @Test
    fun queryAndChipsIntersectInOriginalOrder() {
        fun ids(step: AssessmentStep.ExerciseSelection) = filterAssessmentCandidates(step).map { it.id }
        val base = AssessmentStep.ExerciseSelection(exercises = exercises)
        assertEquals(listOf("Barbell_Curl", "other", "Barbell_Squat", "custom"), ids(base))
        assertEquals(listOf("Barbell_Curl", "other"), ids(base.copy(showFavoritesOnly = true)))
        assertEquals(listOf("Barbell_Curl", "Barbell_Squat"), ids(base.copy(showEssentialsOnly = true)))
        assertEquals(listOf("Barbell_Curl", "other", "custom"), ids(base.copy(showCustomOnly = true)))
        assertEquals(listOf("Barbell_Curl"), ids(base.copy(searchQuery = "cUrL", showFavoritesOnly = true, showEssentialsOnly = true, showCustomOnly = true)))
        assertEquals(emptyList(), ids(base.copy(searchQuery = "missing")))
    }
}
