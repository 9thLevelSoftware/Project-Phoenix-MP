package com.devil.phoenixproject.domain.csv

import com.devil.phoenixproject.domain.model.Exercise
import com.devil.phoenixproject.domain.model.ExerciseAlternate
import com.devil.phoenixproject.domain.model.Routine
import com.devil.phoenixproject.domain.model.RoutineExercise
import com.devil.phoenixproject.domain.model.RoutineGroup
import com.devil.phoenixproject.domain.model.Superset
import com.devil.phoenixproject.domain.model.SupersetColors
import com.devil.phoenixproject.domain.model.generateSupersetId
import com.devil.phoenixproject.domain.model.generateUUID
import com.devil.phoenixproject.domain.model.normalizeAlternates
import com.devil.phoenixproject.domain.model.routineCopyName

/** What the user chose for routines that match one they already have. */
enum class RoutineCsvImportMode {
    /** Only valid when nothing in the file matches an existing routine. */
    CREATE_NEW,

    /** Replace each matched routine in place, keeping its id, usage and history. */
    OVERWRITE_MATCHING,

    /** Import each matched routine as a new "(Copy)" routine; nothing existing changes. */
    CREATE_COPIES,
}

enum class RoutineCsvImportAction { CREATE, OVERWRITE, COPY }

/** One routine of the preview. */
data class RoutineCsvPlannedRoutine(
    val name: String,
    val action: RoutineCsvImportAction,
    val exerciseCount: Int,
    val setCount: Int,
    val modes: List<String>,
    val groupName: String?,
    /**
     * The existing routine an [RoutineCsvImportAction.OVERWRITE] replaces. Not shown, but part of
     * equality, so a same-named routine that replaced the target after the preview is a change.
     */
    val targetRoutineId: String? = null,
)

/**
 * Result of planning an import. Nothing has been written: [writes], [newGroups] and
 * [overwriteRoutineIds] are what [com.devil.phoenixproject.data.repository.WorkoutRepository.commitRoutineCsvImport]
 * would store, and only when [canCommit].
 */
data class RoutineCsvImportPlan(
    val mode: RoutineCsvImportMode,
    val routines: List<RoutineCsvPlannedRoutine>,
    val issues: List<RoutineCsvIssue>,
    /** True when at least one routine in the file matches an existing one. */
    val hasMatches: Boolean,
    val newGroups: List<RoutineGroup>,
    val writes: List<Routine>,
    val overwriteRoutineIds: Set<String>,
    /**
     * Problems that do not stop the import: alternates whose exercise is not in the library or
     * is ambiguous are skipped and listed here.
     */
    val warnings: List<RoutineCsvIssue> = emptyList(),
) {
    val canCommit: Boolean get() = issues.isEmpty() && writes.isNotEmpty()
}

/**
 * Turns parsed CSV routines into routines for [profileId], matching routines and exercises
 * (#772). Pure: the caller supplies the profile's routines, groups and the exercise library.
 *
 * - Routines match by `routine_id` among the profile's own live routines (training-cycle
 *   routines excluded), then by exact name ignoring case. A name shared by several routines
 *   cannot be overwritten.
 * - Exercises match by `exercise_id` in the library, then by unique name. An id that is not in
 *   the library is an error; it never falls back to the name, which could pick a different
 *   exercise.
 */
class RoutineCsvImportPlanner(
    private val newId: () -> String = ::generateUUID,
    private val newSupersetId: () -> String = ::generateSupersetId,
) {
    fun plan(
        drafts: List<RoutineCsvRoutineDraft>,
        mode: RoutineCsvImportMode,
        profileId: String,
        existingRoutines: List<Routine>,
        existingGroups: List<RoutineGroup>,
        exerciseLibrary: List<Exercise>,
        nowMs: Long,
    ): RoutineCsvImportPlan {
        val issues = mutableListOf<RoutineCsvIssue>()
        val warnings = mutableListOf<RoutineCsvIssue>()
        val liveRoutines = existingRoutines.filter { it.profileId == profileId && !it.id.startsWith(CYCLE_ROUTINE_PREFIX) }
        val exercisesById = exerciseLibrary.filter { !it.id.isNullOrBlank() }.associateBy { it.id!! }
        val exercisesByName = exerciseLibrary.groupBy { normalizedName(it.name) }

        val matches = drafts.map { draft -> match(draft, liveRoutines) }
        val hasMatches = matches.any { it !is Match.None }

        val profileGroups = existingGroups.filter { it.profileId == profileId }
        val newGroups = mutableListOf<RoutineGroup>()
        fun groupIdFor(name: String, order: Int?): String {
            val key = normalizedName(name)
            profileGroups.firstOrNull { normalizedName(it.name) == key }?.let { return it.id }
            newGroups.firstOrNull { normalizedName(it.name) == key }?.let { return it.id }
            val group = RoutineGroup(
                id = newId(),
                name = name,
                profileId = profileId,
                orderIndex = order ?: (profileGroups.size + newGroups.size),
                createdAt = nowMs,
            )
            newGroups += group
            return group.id
        }

        val takenNames = liveRoutines.map { it.name }.toMutableList()
        val overwriteTargets = mutableMapOf<String, Int>()
        val planned = mutableListOf<RoutineCsvPlannedRoutine>()
        val writes = mutableListOf<Routine>()

        drafts.forEachIndexed { index, draft ->
            val issueCount = issues.size
            val exercises = draft.exercises.map { resolveExercise(it, exercisesById, exercisesByName, issues) }

            val target: Routine?
            val action: RoutineCsvImportAction
            when (val match = matches[index]) {
                Match.None -> {
                    target = null
                    action = RoutineCsvImportAction.CREATE
                }

                is Match.Found -> when (mode) {
                    RoutineCsvImportMode.CREATE_NEW -> {
                        issues += RoutineCsvIssue(draft.line, "'${draft.name}' matches an existing routine. Choose Overwrite or Create copies.")
                        target = null
                        action = RoutineCsvImportAction.CREATE
                    }

                    RoutineCsvImportMode.OVERWRITE_MATCHING -> {
                        overwriteTargets[match.routine.id]?.let { otherLine ->
                            issues += RoutineCsvIssue(draft.line, "'${draft.name}' and line $otherLine both match the same existing routine.")
                        }
                        overwriteTargets[match.routine.id] = draft.line
                        target = match.routine
                        action = RoutineCsvImportAction.OVERWRITE
                    }

                    RoutineCsvImportMode.CREATE_COPIES -> {
                        target = null
                        action = RoutineCsvImportAction.COPY
                    }
                }

                is Match.Ambiguous -> when (mode) {
                    RoutineCsvImportMode.CREATE_COPIES -> {
                        target = null
                        action = RoutineCsvImportAction.COPY
                    }

                    else -> {
                        issues += RoutineCsvIssue(
                            draft.line,
                            "${match.count} routines are named '${draft.name}'. Choose Create copies, or add the routine_id of the one to replace.",
                        )
                        target = null
                        action = RoutineCsvImportAction.CREATE
                    }
                }
            }

            val name = if (action == RoutineCsvImportAction.COPY) routineCopyName(draft.name, takenNames) else draft.name
            takenNames += name
            val groupId = when {
                draft.groupName != null -> groupIdFor(draft.groupName, draft.groupOrder)
                action == RoutineCsvImportAction.OVERWRITE -> target?.groupId
                else -> null
            }

            planned += RoutineCsvPlannedRoutine(
                name = name,
                action = action,
                exerciseCount = draft.exercises.size,
                setCount = draft.exercises.sumOf { it.setReps.size },
                modes = draft.exercises.map { RoutineCsvFormat.modeName(it.mode) }.distinct(),
                groupName = draft.groupName ?: groupId?.let { id -> profileGroups.firstOrNull { it.id == id }?.name },
                targetRoutineId = target?.id,
            )

            if (issues.size == issueCount) {
                val resolvedExercises = exercises.requireNoNulls()
                val alternates = draft.exercises.mapIndexed { flatIndex, row ->
                    resolveAlternates(row, resolvedExercises[flatIndex], exercisesById, exercisesByName, warnings)
                }
                writes += buildRoutine(
                    draft = draft,
                    exercises = resolvedExercises,
                    alternates = alternates,
                    routineId = target?.id ?: newId(),
                    name = name,
                    target = target,
                    profileId = profileId,
                    groupId = groupId,
                    nowMs = nowMs,
                )
            }
        }

        return RoutineCsvImportPlan(
            mode = mode,
            routines = planned,
            issues = issues,
            hasMatches = hasMatches,
            newGroups = newGroups,
            writes = if (issues.isEmpty()) writes else emptyList(),
            overwriteRoutineIds = if (issues.isEmpty()) overwriteTargets.keys else emptySet(),
            warnings = warnings,
        )
    }

    private sealed interface Match {
        data object None : Match

        data class Found(val routine: Routine) : Match

        data class Ambiguous(val count: Int) : Match
    }

    private fun match(draft: RoutineCsvRoutineDraft, liveRoutines: List<Routine>): Match {
        draft.routineId?.let { id -> liveRoutines.firstOrNull { it.id == id } }?.let { return Match.Found(it) }
        val byName = liveRoutines.filter { normalizedName(it.name) == normalizedName(draft.name) }
        return when (byName.size) {
            0 -> Match.None
            1 -> Match.Found(byName.single())
            else -> Match.Ambiguous(byName.size)
        }
    }

    private fun resolveExercise(
        draft: RoutineCsvExerciseDraft,
        byId: Map<String, Exercise>,
        byName: Map<String, List<Exercise>>,
        issues: MutableList<RoutineCsvIssue>,
    ): Exercise? {
        if (draft.exerciseId != null) {
            return byId[draft.exerciseId] ?: run {
                issues += RoutineCsvIssue(
                    draft.line,
                    "exercise_id '${draft.exerciseId}' is not in the exercise library. Remove it to match '${draft.exerciseName}' by name.",
                )
                null
            }
        }
        val candidates = byName[normalizedName(draft.exerciseName)].orEmpty()
        return when (candidates.size) {
            1 -> candidates.single()
            0 -> {
                issues += RoutineCsvIssue(draft.line, "No exercise named '${draft.exerciseName}' in the exercise library.")
                null
            }
            else -> {
                issues += RoutineCsvIssue(
                    draft.line,
                    "${candidates.size} exercises are named '${draft.exerciseName}'. Add the exercise_id: " +
                        candidates.mapNotNull { it.id }.joinToString(", ") + ".",
                )
                null
            }
        }
    }

    /**
     * The row's alternates matched like exercises (id, then unique name ignoring case). An
     * alternate that does not resolve is skipped with a warning: it is optional and must not
     * block the routine.
     */
    private fun resolveAlternates(
        draft: RoutineCsvExerciseDraft,
        prescribed: Exercise,
        byId: Map<String, Exercise>,
        byName: Map<String, List<Exercise>>,
        warnings: MutableList<RoutineCsvIssue>,
    ): List<ExerciseAlternate> {
        val resolved = draft.alternates.mapNotNull { alternate ->
            val nameOnly = alternate.reference.startsWith(RoutineCsvFormat.NAME_ONLY_PREFIX)
            val reference = alternate.reference.removePrefix(RoutineCsvFormat.NAME_ONLY_PREFIX).trim()
            val exercise = byId[reference].takeUnless { nameOnly } ?: run {
                val allCandidates = byName[normalizedName(reference)].orEmpty()
                // A custom exercise travels by name; when it shares the name with catalog
                // exercises, the device's own (unique) custom exercise is taken, with a warning
                // naming the catalog ids so a file can say which one it meant.
                val customMatch = allCandidates.filter { it.isCustom }.singleOrNull()?.takeIf { allCandidates.size > 1 }
                if (customMatch != null) {
                    warnings += RoutineCsvIssue(
                        draft.line,
                        "Alternate '${alternate.reference}' for '${draft.exerciseName}' matched your custom exercise; " +
                            "use the id for the catalog one: " +
                            allCandidates.filter { !it.isCustom }.mapNotNull { it.id }.joinToString(", ") + ".",
                    )
                }
                val candidates = customMatch?.let { listOf(it) } ?: allCandidates
                when (candidates.size) {
                    1 -> candidates.single()
                    0 -> {
                        warnings += RoutineCsvIssue(
                            draft.line,
                            "Alternate '${alternate.reference}' for '${draft.exerciseName}' is not in the exercise library; skipped.",
                        )
                        null
                    }
                    else -> {
                        warnings += RoutineCsvIssue(
                            draft.line,
                            "${candidates.size} exercises are named '${alternate.reference}'; use the id of the alternate for " +
                                "'${draft.exerciseName}': " + candidates.mapNotNull { it.id }.joinToString(", ") + ".",
                        )
                        null
                    }
                }
            }
            exercise?.let { resolvedExercise ->
                if (resolvedExercise.isBodyweight != prescribed.isBodyweight) {
                    warnings += RoutineCsvIssue(
                        draft.line,
                        "Alternate '${alternate.reference}' for '${draft.exerciseName}' is not the same type " +
                            "(cable / bodyweight); skipped.",
                    )
                    null
                } else {
                    ExerciseAlternate(resolvedExercise, alternate.direction)
                }
            }
        }
        return normalizeAlternates(prescribed, resolved)
    }

    private fun buildRoutine(
        draft: RoutineCsvRoutineDraft,
        exercises: List<Exercise>,
        alternates: List<List<ExerciseAlternate>>,
        routineId: String,
        name: String,
        target: Routine?,
        profileId: String,
        groupId: String?,
        nowMs: Long,
    ): Routine {
        // Supersets in order of first appearance; each sits at its first exercise's position.
        val supersetKeys = draft.exercises.mapNotNull { it.supersetKey }.distinct()
        val supersetIds = supersetKeys.associateWith { newSupersetId() }
        // Colours given in the file are kept; the others take the next free colour.
        val usedColors = draft.exercises.mapNotNullTo(mutableSetOf()) { it.supersetColor }
        val supersets = supersetKeys.mapIndexed { number, key ->
            val members = draft.exercises.withIndex().filter { it.value.supersetKey == key }
            val first = members.first().value
            val color = first.supersetColor ?: SupersetColors.next(usedColors).also { usedColors += it }
            Superset(
                id = supersetIds.getValue(key),
                routineId = routineId,
                name = first.supersetName ?: "Superset ${number + 1}",
                colorIndex = color,
                restBetweenSeconds = first.supersetRestSeconds ?: RoutineCsvFormat.DEFAULT_SUPERSET_REST_SECONDS,
                orderIndex = members.minOf { it.index },
            )
        }

        val routineExercises = draft.exercises.mapIndexed { flatIndex, row ->
            val supersetId = row.supersetKey?.let(supersetIds::getValue)
            // Every field the file carried is written through here (Issue #896): an imported
            // exercise restores its advanced settings instead of falling back to constructor
            // defaults. durationSyncKnown and isLaunchAdjustedDuration are runtime/sync state
            // and never in the file.
            RoutineExercise(
                id = newId(),
                exercise = exercises[flatIndex],
                orderIndex = flatIndex,
                setReps = row.setReps,
                weightPerCableKg = row.setWeightsKg.first(),
                setWeightsPerCableKg = row.setWeightsKg,
                programMode = row.mode,
                eccentricLoad = row.eccentricLoad,
                echoLevel = row.echoLevel,
                progressionKg = row.progressionKg,
                setRestSeconds = if (row.restSecondsPerSet.isNotEmpty()) {
                    row.restSecondsPerSet
                } else {
                    List(row.setReps.size) { row.restSeconds }
                },
                setEchoLevels = row.setEchoLevels,
                duration = row.durationSeconds,
                isAMRAP = row.isAmrapFlag ?: row.setReps.all { it == null },
                perSetRestTime = row.perSetRestTime,
                stallDetectionEnabled = row.stallDetectionEnabled,
                dropSetEnabled = row.dropSetEnabled,
                dropSetMinWeightKg = row.dropSetMinWeightKg,
                repCountTiming = row.repCountTiming,
                stopAtTop = row.stopAtTop,
                supersetId = supersetId,
                orderInSuperset = if (supersetId == null) {
                    0
                } else {
                    draft.exercises.take(flatIndex).count { it.supersetKey == row.supersetKey }
                },
                usePercentOfPR = row.usePercentOfPR,
                weightPercentOfPR = row.weightPercentOfPR,
                prTypeForScaling = row.prTypeForScaling,
                setWeightsPercentOfPR = row.setWeightsPercentOfPR,
                scalingBasis = row.scalingBasis,
                warmupSets = row.warmupSets,
                defaultRackItemIds = row.defaultRackItemIds,
                rackBehaviorOverrides = row.rackBehaviorOverrides,
                durationSyncKnown = false,
                isLaunchAdjustedDuration = false,
                alternates = alternates[flatIndex],
            )
        }

        return Routine(
            id = routineId,
            name = name,
            description = draft.description,
            exercises = routineExercises,
            supersets = supersets,
            createdAt = target?.createdAt ?: nowMs,
            lastUsed = target?.lastUsed,
            useCount = target?.useCount ?: 0,
            profileId = profileId,
            groupId = groupId,
            updatedAt = nowMs,
        )
    }

    companion object {
        /** Routines generated for training-cycle templates; never a CSV import target. */
        const val CYCLE_ROUTINE_PREFIX = "cycle_routine_"

        /** Trimmed, lower-case, single-spaced: how routine, group and exercise names are matched. */
        fun normalizedName(name: String): String = name.trim().lowercase().split(Regex("\\s+")).joinToString(" ")
    }
}
