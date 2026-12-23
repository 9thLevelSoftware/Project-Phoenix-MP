package com.devil.phoenixproject.presentation.screen

import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.navigation.compose.rememberNavController
import com.devil.phoenixproject.domain.model.CustomEquipmentItem
import com.devil.phoenixproject.domain.model.Exercise
import com.devil.phoenixproject.domain.model.WorkoutSession
import com.devil.phoenixproject.presentation.components.ExercisePickerDialog
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h800dp-xhdpi")
class SingleExerciseOrderedIdParityTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    // Name order deliberately differs from ID order. One letter section keeps row indices
    // comparable with candidate order; the lazy list keys are actual IDs, not row labels.
    private val essential = "Barbell_Curl"
    private val library = listOf(
        Exercise("Atlas Press", "Chest", equipment = "LONG_BAR", id = "z", isFavorite = true),
        Exercise("Atlas Pull", "Back", equipment = "SINGLE_HANDLE", id = "m"),
        Exercise("Atlas Raise", "Arms", equipment = "BAR", id = essential, isFavorite = true),
        Exercise("Atlas Reach", "Chest", equipment = "", id = "b", isBodyweightOverride = true),
        Exercise("Atlas Row", "Back", equipment = "U_RING", id = "k", isCustom = true),
        Exercise("Atlas Twist", "Core", equipment = "BOTH_HANDLES", id = "a", isCustom = true),
    ).map { it.copy(isBodyweightOverride = it.isBodyweightOverride ?: false) } // Explicit catalogue classification, independent of legacy gear spelling.

    @Test fun completeOrderedIdsMatchAcrossRenderedHosts() {
        val fixture = RoutineCompleteRuntimeFixture()
        val repo = fixture.fakeExerciseRepository
        val profiles = fixture.fakeUserProfileRepository
        val profileId = requireNotNull(profiles.activeProfile.value).id
        fun setGear(label: String) = runBlocking {
            profiles.mutateCustomEquipment(profileId) {
                it.copy(items = listOf(CustomEquipmentItem("U_RING", label, 1L)))
            }
        }
        try {
            library.reversed().forEach(repo::addExercise)
            val completed = setOf("m", "k")
            completed.forEach { fixture.fakeWorkoutRepository.addSession(WorkoutSession(profileId = profileId, exerciseId = it, workingReps = 1)) }
            setGear("Gym Ring")
            var compact by mutableStateOf(false)
            rule.setContent {
                MaterialTheme {
                    if (compact) {
                        SingleExerciseScreen(rememberNavController(), fixture.viewModel, repo)
                    } else {
                        val overlay by fixture.viewModel.customEquipmentOverlay.collectAsState()
                        ExercisePickerDialog(true, {}, {}, repo, fullScreen = true, enableVideoPlayback = false,
                            enablePreviouslyCompletedFilter = true, completedExerciseIds = completed, customEquipmentOverlay = overlay)
                    }
                }
            }
            fun trace(menu: Boolean): Map<String, List<String>> {
                val results = linkedMapOf<String, List<String>>()
                fun check(stage: String, vararg expected: String) {
                    val verticalList = SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange) and
                        SemanticsMatcher.keyIsDefined(SemanticsProperties.IndexForKey)
                    val lists = rule.onAllNodes(verticalList).fetchSemanticsNodes()
                    val actual = if (lists.isEmpty()) {
                        rule.onNodeWithText("No exercises found").assertExists()
                        emptyList()
                    } else {
                        val index = lists.single().config[SemanticsProperties.IndexForKey]
                        library.map { requireNotNull(it.id) }.map { index(it) to it }
                            .filter { it.first >= 0 }.sortedBy { it.first }.map { it.second }
                    }
                    assertEquals("${if (menu) "compact" else "pills"}: $stage", expected.toList(), actual)
                    results[stage] = actual
                }
                fun pill(row: Int, label: String) {
                    val horizontal = SemanticsMatcher.keyIsDefined(SemanticsProperties.HorizontalScrollAxisRange)
                    rule.onAllNodes(horizontal)[row].performScrollToNode(hasText(label))
                    rule.onNode(hasText(label) and hasAnyAncestor(horizontal)).performClick()
                }
                fun option(body: Boolean, count: Int, label: String) {
                    if (menu) {
                        rule.onNodeWithText("${if (body) "Body part" else "Gear"} ($count)").performClick()
                        rule.onNode(hasText(label) and isToggleable()).performScrollTo().performClick()
                        rule.onNodeWithText(if (body) "Body part (" else "Gear (", substring = true).performClick()
                    } else pill(if (body) 1 else 2, label)
                }
                fun query(text: String) = rule.onNode(hasSetTextAction()).performTextReplacement(text)
                val all = arrayOf("z", "m", essential, "b", "k", "a")
                check("baseline", *all)
                option(true, 0, "Chest"); check("one body", "z", "b")
                option(true, 1, "Back"); check("two bodies", "z", "m", "b", "k")
                option(false, 0, "Long Bar"); check("legacy long bar", "z")
                option(false, 1, "Handles"); check("two bodies and two gear", "z", "m")
                option(true, 2, "Chest"); check("deselect body", "m")
                option(false, 2, "Handles"); check("deselect gear", *emptyArray())
                pill(0, "Clear"); check("reset", *all)
                query("AtLas R"); check("search", essential, "b", "k")
                pill(0, "Favorites"); check("search and favorites", essential)
                pill(0, "Clear"); check("reset search and favorites", *all)
                for ((label, ids) in listOf("Favorites" to listOf("z", essential), "Essentials" to listOf(essential),
                    "Custom" to listOf("k", "a"), "Previously completed" to listOf("m", "k"))) {
                    pill(0, label); check(label, *ids.toTypedArray()); pill(0, label)
                }
                option(false, 0, "Bodyweight"); check("bodyweight flag", "b")
                pill(0, "Clear")
                option(false, 0, "Gym Ring"); check("custom token", "k")
                setGear("Travel Ring"); check("rename selected gear", "k")
                option(false, 1, "Travel Ring"); check("deselect renamed gear", *all)
                return results
            }
            val pills = trace(false)
            setGear("Gym Ring")
            rule.runOnIdle { compact = true }
            assertEquals(pills, trace(true))
        } finally {
            fixture.close()
        }
    }
}
