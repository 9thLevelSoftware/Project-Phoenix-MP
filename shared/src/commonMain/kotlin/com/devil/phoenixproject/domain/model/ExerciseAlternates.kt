package com.devil.phoenixproject.domain.model

/**
 * Which way an alternate moves away from the prescribed exercise.
 *
 * [csvToken] is the lower-case name a routine CSV writes in the `alternates` column; [parse]
 * also accepts the common synonyms (`down`/`up`/`same`).
 */
enum class AlternateDirection(val label: String, val csvToken: String) {
    /** Opt down: an easier or more forgiving variation. */
    EASIER("Easier", "easier"),

    /** Opt up: a harder or heavier variation. */
    HARDER("Harder", "harder"),

    /** A sideways swap that trains the same thing. */
    EQUIVALENT("Similar", "equivalent"),
    ;

    companion object {
        /** Direction for a CSV token or stored name, ignoring case; null when not recognised. */
        fun parse(value: String): AlternateDirection? = when (value.trim().lowercase()) {
            "easier", "easy", "down", "opt_down", "opt-down", "optdown", "regression" -> EASIER
            "harder", "hard", "up", "opt_up", "opt-up", "optup", "progression" -> HARDER
            "equivalent", "same", "similar", "equal", "sideways", "swap" -> EQUIVALENT
            else -> null
        }
    }
}

/** One library exercise a routine exercise may be swapped to during a workout. */
data class ExerciseAlternate(
    val exercise: Exercise,
    val direction: AlternateDirection = AlternateDirection.EQUIVALENT,
)

/** Most alternates one routine exercise keeps; more are dropped on import and in the editor. */
const val MAX_ALTERNATES_PER_EXERCISE = 10

/** The exercise the routine prescribes, before any swap made during this workout. */
val RoutineExercise.prescribedExercise: Exercise
    get() = swappedFrom ?: exercise

/** True when this workout runs an alternate instead of the prescribed exercise. */
val RoutineExercise.isSwapped: Boolean
    get() = swappedFrom != null

/**
 * This routine exercise running [replacement] for the rest of the workout, every set setting
 * kept. A null [replacement], or the prescribed exercise itself, swaps back.
 */
fun RoutineExercise.swappedTo(replacement: Exercise?): RoutineExercise {
    val prescribed = prescribedExercise
    return if (replacement == null || sameLibraryExercise(replacement, prescribed)) {
        copy(exercise = prescribed, swappedFrom = null)
    } else {
        copy(exercise = replacement, swappedFrom = prescribed)
    }
}

/**
 * Whether [candidate] can stand in for this routine exercise mid-workout: it must be the same
 * type as the prescribed exercise (cable for cable, bodyweight for bodyweight), so every set
 * setting — load, mode, Echo, warm-ups — still means the same thing.
 */
fun RoutineExercise.canSwapTo(candidate: Exercise): Boolean =
    sameLibraryExercise(candidate, prescribedExercise) || candidate.isBodyweight == prescribedExercise.isBodyweight

/** Routine exercise as the saved template has it: any swap made during a workout undone. */
fun RoutineExercise.asPrescribed(): RoutineExercise =
    if (swappedFrom == null) this else copy(exercise = swappedFrom, swappedFrom = null)

/**
 * Alternates cleaned for storage: no entry for the prescribed exercise itself, no repeats,
 * at most [MAX_ALTERNATES_PER_EXERCISE], order kept.
 */
fun normalizeAlternates(prescribed: Exercise, alternates: List<ExerciseAlternate>): List<ExerciseAlternate> {
    val kept = mutableListOf<ExerciseAlternate>()
    for (alternate in alternates) {
        if (kept.size == MAX_ALTERNATES_PER_EXERCISE) break
        if (sameLibraryExercise(alternate.exercise, prescribed)) continue
        if (kept.any { sameLibraryExercise(it.exercise, alternate.exercise) }) continue
        kept += alternate
    }
    return kept
}

/** Same library exercise: equal ids when both have one, otherwise equal names ignoring case. */
fun sameLibraryExercise(a: Exercise, b: Exercise): Boolean {
    val aId = a.id?.takeIf { it.isNotBlank() }
    val bId = b.id?.takeIf { it.isNotBlank() }
    return if (aId != null && bId != null) aId == bId else a.name.trim().equals(b.name.trim(), ignoreCase = true)
}

private fun alternateKey(exercise: Exercise): String =
    exercise.id?.takeIf { it.isNotBlank() } ?: "name:${exercise.name.trim().lowercase()}"

/**
 * Library exercises related to a prescribed exercise, for swapping when a routine defines no
 * alternates (or to look beyond them). Pure and deterministic.
 *
 * Score: shared primary muscle group (+4), each other shared muscle group (+1), each shared
 * movement word in the name such as "deadlift" or "row" (+3), and a small nudge for favourites
 * and exercises already performed. Only exercises that share at least one muscle group or a
 * movement word are offered.
 */
object RelatedExercises {
    /** Name words that say nothing about the movement pattern. */
    private val STOP_WORDS = setOf(
        "a", "and", "the", "with", "on", "of", "to", "in", "one", "single", "arm", "arms", "leg", "legs",
        "alternating", "alternate", "cable", "cables", "barbell", "dumbbell", "dumbbells", "kettlebell",
        "machine", "band", "banded", "bodyweight", "weighted", "standing", "seated", "lying", "kneeling",
        "incline", "decline", "flat", "wide", "close", "grip", "narrow", "reverse", "neutral", "high", "low",
        "bar", "ez", "smith", "rope", "handle", "handles", "belt", "v", "front", "back", "side", "lateral",
    )

    fun suggest(
        target: Exercise,
        library: List<Exercise>,
        exclude: List<Exercise> = emptyList(),
        limit: Int = 12,
    ): List<Exercise> {
        val targetPrimary = target.muscleGroup.trim().lowercase()
        val targetGroups = muscleGroups(target)
        val targetWords = movementWords(target.name)
        if (targetGroups.isEmpty() && targetWords.isEmpty()) return emptyList()

        val seen = mutableSetOf<String>()
        return library.asSequence()
            .filter { candidate -> !sameLibraryExercise(candidate, target) }
            .filter { candidate -> exclude.none { sameLibraryExercise(it, candidate) } }
            .filter { candidate -> seen.add(alternateKey(candidate)) }
            .mapNotNull { candidate ->
                val groups = muscleGroups(candidate)
                val sharedGroups = groups.intersect(targetGroups)
                val sharedWords = movementWords(candidate.name).intersect(targetWords)
                if (sharedGroups.isEmpty() && sharedWords.isEmpty()) return@mapNotNull null
                val primaryMatch = targetPrimary.isNotEmpty() && candidate.muscleGroup.trim().lowercase() == targetPrimary
                val score = (if (primaryMatch) 4 else 0) +
                    sharedGroups.size +
                    sharedWords.size * 3 +
                    (if (candidate.isFavorite) 1 else 0) +
                    (if (candidate.timesPerformed > 0) 1 else 0)
                candidate to score
            }
            .sortedWith(
                compareByDescending<Pair<Exercise, Int>> { it.second }
                    .thenByDescending { it.first.timesPerformed }
                    .thenBy { it.first.displayName.lowercase() },
            )
            .take(limit)
            .map { it.first }
            .toList()
    }

    private fun muscleGroups(exercise: Exercise): Set<String> =
        (exercise.muscleGroups.split(",") + exercise.muscleGroup)
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }
            .toSet()

    internal fun movementWords(name: String): Set<String> =
        name.lowercase()
            .split(Regex("[^a-z]+"))
            .map { it.removeSuffix("s").ifEmpty { it } }
            .filter { it.length >= 3 && it !in STOP_WORDS && "${it}s" !in STOP_WORDS }
            .toSet()
}
