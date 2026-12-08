package com.devil.phoenixproject.data.integration

import com.devil.phoenixproject.data.integration.CsvExporter.WEIGHT_MULTIPLIER
import com.devil.phoenixproject.data.repository.normalizeWorkoutModeKey
import com.devil.phoenixproject.domain.model.EchoLevel
import com.devil.phoenixproject.domain.model.ProgramMode
import com.devil.phoenixproject.domain.model.WeightUnit
import com.devil.phoenixproject.domain.model.WorkoutSession
import com.devil.phoenixproject.domain.usecase.EchoAchievedLoadResolver
import com.devil.phoenixproject.util.PhoenixCsvCodec
import com.devil.phoenixproject.util.UnitConverter
import kotlin.time.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.number
import kotlinx.datetime.toLocalDateTime

/**
 * Exports workout sessions to Strong-compatible CSV format.
 *
 * Strong CSV format columns:
 * `Date,Workout Name,Duration,Exercise Name,Set Order,Weight,Reps,Distance,Seconds,Notes,Workout Notes`
 *
 * Weight convention: [WorkoutSession.weightPerCableKg] is PER-CABLE. This exporter
 * multiplies by the session's recorded [WorkoutSession.cableCount] to produce the
 * total weight before any unit conversion. Older dual-cable sessions stored a null
 * cable count and still use [WEIGHT_MULTIPLIER] (2).
 *
 * Each session row represents one "set" in Strong terms. Sessions sharing the same
 * [WorkoutSession.routineSessionId] are grouped under the same workout name and
 * their set order is numbered sequentially per exercise.
 */
object CsvExporter {

    private const val WEIGHT_MULTIPLIER = 2

    private val STRONG_HEADER =
        "Date,Workout Name,Duration,Exercise Name,Set Order,Weight,Reps,Distance,Seconds,Notes,Workout Notes"

    /**
     * Generate a Strong-compatible CSV string from a list of [WorkoutSession] objects.
     *
     * @param sessions The sessions to export. May be empty.
     * @param weightUnit Target weight unit for the Weight column ([WeightUnit.KG] or [WeightUnit.LB]).
     * @param timeZone Zone used to render each row's date; defaults to the device zone.
     * @return A CSV string including the header row. Returns header-only when [sessions] is empty.
     */
    fun generateStrongCsv(
        sessions: List<WorkoutSession>,
        weightUnit: WeightUnit,
        timeZone: TimeZone = TimeZone.currentSystemDefault(),
    ): String {
        if (sessions.isEmpty()) return STRONG_HEADER

        val sb = StringBuilder()
        sb.appendLine(STRONG_HEADER)

        // Group sessions: routine sessions by routineSessionId, standalone by their own id.
        // Within each group, track per-exercise set order.
        val groups = groupSessions(sessions)

        for ((_, groupSessions) in groups) {
            // Per-exercise set counters reset for each workout group.
            val setOrderByExercise = mutableMapOf<String, Int>()

            for (session in groupSessions) {
                val exerciseKey = session.exerciseName ?: session.id
                val setOrder = (setOrderByExercise[exerciseKey] ?: 0) + 1
                setOrderByExercise[exerciseKey] = setOrder

                val row = buildRow(session, setOrder, weightUnit, timeZone)
                sb.appendLine(row)
            }
        }

        // Remove trailing newline added by the last appendLine
        return sb.toString().trimEnd('\r', '\n')
    }

    // -------------------------------------------------------------------------
    // Internal helpers (internal visibility so unit tests can call them directly)
    // -------------------------------------------------------------------------

    /**
     * Group sessions by workout boundary.
     * - Sessions with a non-null [WorkoutSession.routineSessionId] are grouped together.
     * - Standalone sessions each form their own group.
     *
     * Returns a [LinkedHashMap] preserving insertion order so CSV rows stay chronological.
     */
    internal fun groupSessions(sessions: List<WorkoutSession>): LinkedHashMap<String, List<WorkoutSession>> {
        val routineGroups = mutableMapOf<String, MutableList<WorkoutSession>>()
        for (session in sessions) {
            val routineId = session.routineSessionId
            if (routineId != null) {
                routineGroups.getOrPut(routineId) { mutableListOf() }.add(session)
            }
        }

        // Rebuild in original session order so routine groups appear at first sighting.
        val orderedResult = LinkedHashMap<String, List<WorkoutSession>>()
        val seenRoutines = mutableSetOf<String>()

        for (session in sessions) {
            val routineId = session.routineSessionId
            if (routineId != null) {
                if (seenRoutines.add(routineId)) {
                    orderedResult[routineId] = routineGroups[routineId] ?: listOf(session)
                }
            } else {
                orderedResult[session.id] = listOf(session)
            }
        }

        return orderedResult
    }

    /**
     * Build a single Strong CSV row for a session.
     */
    internal fun buildRow(
        session: WorkoutSession,
        setOrder: Int,
        weightUnit: WeightUnit,
        timeZone: TimeZone = TimeZone.currentSystemDefault(),
    ): String {
        val date = formatTimestamp(session.timestamp, timeZone)
        val workoutName = resolveWorkoutName(session)
        // session.duration is stored in milliseconds; formatDuration expects seconds
        val durationSeconds = session.duration / 1000L
        val duration = formatDuration(durationSeconds)
        val exerciseName = session.exerciseName ?: ""
        // Issue #1182: Echo exports the ACHIEVED load (measured peak per cable), never the
        // configured seed; the existing total (cable-count) multiplier is preserved. With no
        // measurement the weight cell reads "Load unavailable" - never "0 kg" (merge-gate R3).
        val weight = EchoAchievedLoadResolver.primaryLoadKg(session)
            ?.let { formatWeight(it, weightUnit, session.cableCount) }
            ?: PhoenixCsvCodec.LOAD_UNAVAILABLE_TEXT
        val reps = if (session.totalReps > 0) session.totalReps else session.reps

        return buildString {
            append(escapeCsvField(date))
            append(',')
            append(escapeCsvField(workoutName))
            append(',')
            append(escapeCsvField(duration))
            append(',')
            append(escapeCsvField(exerciseName))
            append(',')
            append(setOrder)
            append(',')
            append(weight)
            append(',')
            append(reps)
            append(',')
            append("") // Distance — not applicable for cable machines
            append(',')
            append("") // Seconds — not applicable (TUT duration not exported)
            append(',')
            append(escapeCsvField(formatSetNotes(session))) // Notes: mode (and Echo level)
            append(',')
            append("") // Workout Notes
        }
    }

    /**
     * Notes cell for a set: the mode it ran in. Echo adds level and eccentric load,
     * e.g. `Echo HARD, eccentric 100%`; other modes use their display name (`Old School`).
     * An Echo row without [WorkoutSession.echoSettingsRecorded] writes just `Echo`.
     * Sessions store the display name, but older rows may hold the class name
     * (`OldSchool`) or the sync string (`OLD_SCHOOL`); all map to the display name.
     */
    internal fun formatSetNotes(session: WorkoutSession): String {
        val raw = session.mode.trim()
        if (EchoAchievedLoadResolver.isEcho(session)) {
            // Rows saved before migration 66 hold default Echo settings, not the real ones.
            if (!session.echoSettingsRecorded) return "Echo"
            val level = EchoLevel.entries.firstOrNull { it.levelValue == session.echoLevel }
            val levelText = level?.name ?: "level ${session.echoLevel}"
            return "Echo $levelText, eccentric ${session.eccentricLoad}%"
        }
        return ProgramMode.fromSyncString(raw.uppercase())?.displayName
            ?: normalizeWorkoutModeKey(raw)
    }

    /**
     * Format epoch milliseconds to `YYYY-MM-DD HH:MM:SS` in [timeZone].
     */
    internal fun formatTimestamp(epochMs: Long, timeZone: TimeZone = TimeZone.currentSystemDefault()): String {
        val instant = Instant.fromEpochMilliseconds(epochMs)
        val local = instant.toLocalDateTime(timeZone)
        val y = local.year.toString().padStart(4, '0')
        val mo = local.month.number.toString().padStart(2, '0')
        val d = local.day.toString().padStart(2, '0')
        val h = local.hour.toString().padStart(2, '0')
        val mi = local.minute.toString().padStart(2, '0')
        val s = local.second.toString().padStart(2, '0')
        return "$y-$mo-$d $h:$mi:$s"
    }

    /**
     * Format duration in seconds to Strong's `1h 23m` or `45m` format.
     * Zero duration returns `"0m"`.
     */
    internal fun formatDuration(durationSeconds: Long): String {
        if (durationSeconds <= 0L) return "0m"
        val hours = durationSeconds / 3600
        val minutes = (durationSeconds % 3600) / 60
        return if (hours > 0) "${hours}h ${minutes}m" else "${minutes}m"
    }

    /**
     * Format per-cable weight to total weight string.
     *
     * Multiplies by the session's recorded [cableCount]. A null count is an older
     * dual-cable session and still uses [WEIGHT_MULTIPLIER] (2).
     * Converts to lbs when [weightUnit] is [WeightUnit.LB].
     * Returns a plain decimal string with up to 2 decimal places, trimming trailing zeros.
     */
    internal fun formatWeight(
        perCableKg: Float,
        weightUnit: WeightUnit,
        cableCount: Int? = null,
    ): String {
        val totalKg = perCableKg * (cableCount ?: WEIGHT_MULTIPLIER)
        val value = if (weightUnit == WeightUnit.LB) totalKg * UnitConverter.KG_TO_LB else totalKg
        // Format with up to 2 decimal places, strip trailing zeros after decimal
        val rounded = (value * 100).toLong() / 100.0
        val formatted = rounded.toString()
        // Ensure at most 2 decimal places
        val dotIndex = formatted.indexOf('.')
        val trimmed = if (dotIndex >= 0 && formatted.length - dotIndex > 3) {
            formatted.substring(0, dotIndex + 3)
        } else {
            formatted
        }
        return trimmed.trimEnd('0').trimEnd('.')
    }

    /**
     * Resolve a human-readable workout name for the Strong "Workout Name" column.
     * - Routine sessions use [WorkoutSession.routineName] (or "Routine" as fallback).
     * - Standalone sessions use the exercise name, or `"Workout"` as last resort.
     */
    internal fun resolveWorkoutName(session: WorkoutSession): String = when {
        session.routineSessionId != null -> session.routineName ?: "Routine"
        session.exerciseName != null -> session.exerciseName
        else -> "Workout"
    }

    /**
     * Escape a text CSV field value per RFC 4180. Wraps in double-quotes if the value
     * contains a comma, double-quote, newline, or carriage return. Internal
     * double-quotes are doubled.
     *
     * Text starting with `=`, `+`, `-`, `@`, tab or carriage return (the OWASP CSV-injection
     * set) is prefixed with `'` so spreadsheet apps show it as text instead of evaluating
     * it as a formula (CSV formula injection via exercise or routine names). Only text
     * columns go through here; numeric columns (set order, weight, reps, signed progress)
     * are appended as-is, so negative numbers stay numbers. Also used by the Analytics
     * CSV exports (util/CsvExporter platform implementations).
     */
    internal fun escapeCsvField(value: String): String {
        val text = if (value.isNotEmpty() && value[0] in FORMULA_PREFIXES) "'$value" else value
        val needsQuoting = text.contains(',') || text.contains('"') ||
            text.contains('\n') || text.contains('\r')
        return if (needsQuoting) {
            "\"${text.replace("\"", "\"\"")}\""
        } else {
            text
        }
    }

    /**
     * Undo [escapeCsvField]'s formula guard when re-importing our own exports: drops one
     * leading `'` when it is followed by a formula prefix character. Other text is unchanged.
     */
    internal fun unescapeFormulaGuard(value: String): String =
        if (value.length >= 2 && value[0] == '\'' && value[1] in FORMULA_PREFIXES) value.substring(1) else value

    private const val FORMULA_PREFIXES = "=+-@\t\r"
}
