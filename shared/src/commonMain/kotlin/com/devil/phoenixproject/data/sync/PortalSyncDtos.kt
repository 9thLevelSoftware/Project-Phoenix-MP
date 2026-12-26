package com.devil.phoenixproject.data.sync

import com.devil.phoenixproject.data.repository.WorkoutDeletionScope
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.nullable
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonTransformingSerializer
import kotlinx.serialization.json.longOrNull

/**
 * DTOs matching the portal's 3-tier database structure:
 *   workout_sessions → exercises → sets → rep_summaries / rep_telemetry
 *
 * These represent the wire format for mobile → portal sync.
 * The portal stores per-cable weight; the ×2 display multiplier is handled in the portal UI.
 *
 * IMPORTANT: These DTOs serialize as camelCase JSON to match the Edge Function's
 * TypeScript interfaces. The Edge Function handles camelCase→snake_case mapping
 * when inserting into the database.
 */

@Serializable
internal data class ProfileRecoverySourceRpcRequest(
    @SerialName("p_source_profile_id") val sourceProfileId: String?,
    @SerialName("p_workout_session_ids") val workoutSessionIds: List<String>,
    @SerialName("p_routine_ids") val routineIds: List<String>,
    @SerialName("p_cycle_ids") val cycleIds: List<String>,
    @SerialName("p_personal_record_ids") val personalRecordIds: List<String>,
    @SerialName("p_proof_workout_session_ids") val proofWorkoutSessionIds: List<String>,
    @SerialName("p_proof_routine_ids") val proofRoutineIds: List<String>,
    @SerialName("p_proof_cycle_ids") val proofCycleIds: List<String>,
    @SerialName("p_proof_personal_record_ids") val proofPersonalRecordIds: List<String>,
)

@Serializable
internal data class ProfileRecoverySourceRpcRow(
    val verified: Boolean,
    @SerialName("authenticated_owner_user_id") val authenticatedOwnerUserId: String? = null,
    @SerialName("verified_proof_count") val verifiedProofCount: Int = 0,
)

// ─── Top Level: Workout Session ─────────────────────────────────────

/**
 * Maps to portal's `workout_sessions` table.
 *
 * One portal session = one routine run (or one standalone exercise).
 * Multiple mobile WorkoutSessions with the same routineSessionId
 * are grouped into a single PortalWorkoutSessionDto.
 */
@Serializable
data class PortalWorkoutSessionDto(
    val id: String,
    val userId: String,
    val name: String? = null,
    val startedAt: String, // ISO 8601
    /**
     * Client-canonical last-write timestamp (ISO 8601). Required for the
     * server-side LWW gate in Phase 3.2+. If null, the server falls back to
     * `NOW()` (effective server-wins) for backward compatibility with pre-LWW
     * mobile builds. Populate from `WorkoutSession.updatedAt` (epoch millis) in
     * the push adapter. Resolves audit item #1.
     */
    val updatedAt: String? = null,
    val completedAt: String? = null,
    val durationSeconds: Int = 0,
    val totalVolume: Float = 0f, // per-cable kg
    val setCount: Int = 0,
    val exerciseCount: Int = 0,
    val prCount: Int = 0,
    val routineName: String? = null,
    val workoutMode: String? = null, // SCREAMING_SNAKE
    val routineSessionId: String? = null,
    /**
     * Session-level note, authored on the portal website. The portal's session upsert
     * writes `notes = EXCLUDED.notes` on every accepted push, so a push that leaves
     * this null DELETES the note (AF-4). Mobile has no note editor of its own: the
     * adapter fills this from the local SessionNotes side-table that the pull
     * populates, so an accepted push simply hands the portal back its own note.
     */
    val notes: String? = null,
    val exercises: List<PortalExerciseDto> = emptyList(),
    // --- Session enrichment (GAPs 3-6) ---
    // Biomechanics summary
    val avgVelocityMps: Float? = null,
    val avgAsymmetryPct: Float? = null,
    val velocityLossPct: Float? = null,
    val dominantSide: String? = null,
    val strengthProfile: String? = null,
    // Safety & form
    val formScore: Int? = null,
    val deloadWarnings: Int? = null,
    val romViolations: Int? = null,
    val spotterActivations: Int? = null,
    // Force metrics
    val peakForceN: Float? = null,
    val estimatedCalories: Float? = null,
    val heaviestLiftKg: Float? = null,
    // Configuration context
    val eccentricLoad: Int? = null,
    val echoLevel: Int? = null,
    val warmupReps: Int? = null,
    val workingReps: Int? = null,
    /**
     * Unit marker for this session's own measurements (RCA #552): 1 = legacy, 2 = corrected.
     * Null (omitted on the wire) when the origin cannot be proven. Never inherited from a
     * sibling row or the parent.
     */
    @SerialName(METRIC_UNIT_VERSION_WIRE_KEY)
    val metricUnitVersion: Int? = null,
)

// ─── Level 2: Exercise (within a session) ───────────────────────────

/**
 * Maps to portal's `exercises` table.
 * One entry per exercise performed in a workout session.
 */
@Serializable
data class PortalExerciseDto(
    val id: String,
    val sessionId: String,
    val exerciseId: String? = null, // exercise_catalog.id for identity preservation (#404)
    val name: String,
    val muscleGroup: String = "General",
    val orderIndex: Int = 0,
    /**
     * Canonical estimated 1RM (per-cable kg) for this exercise in this session.
     * Mobile contract: OneRepMaxCalculator.estimate from workingReps, falling
     * back to totalReps only when working is 0. Still shipped on every push.
     * Portal store-verbatim of this field is unverified — do not assume the
     * portal writes it unchanged or skips recompute.
     */
    val estimatedOneRepMaxKg: Float? = null,
    /**
     * Velocity-based (VBT) estimated 1RM (per-cable kg) for this exercise,
     * computed on-device from BLE mean concentric velocity (see
     * VelocityOneRepMaxEstimator). This is a SEPARATE metric from the rep-based
     * [estimatedOneRepMaxKg] (Brzycki/Epley hybrid) and must never overwrite it.
     * The adapter attaches the latest passing estimate whose computedAt is at or
     * before this session's timestamp (as-of-session). Null when the exercise has
     * no exerciseId or no passing estimate at or before the session. Portal store-verbatim of
     * this field is unverified; do not assume the portal never recomputes it.
     */
    val velocityEstimatedOneRepMaxKg: Float? = null,
    /**
     * Physical cables used for this exercise: exactly 1 or 2, or null when unknown.
     * The portal rejects the whole push batch for any other value, so always build
     * it via [PortalMappings.cableCountToWire]. Null is omitted on the wire
     * (explicitNulls = false); older portals strip the unknown key.
     */
    val cableCount: Int? = null,
    val sets: List<PortalSetDto> = emptyList(),
)

// ─── Level 3: Set (within an exercise) ──────────────────────────────

/**
 * Maps to portal's `sets` table.
 * One mobile WorkoutSession = one "set" in portal terms (since mobile
 * treats each exercise run as its own session).
 *
 * NOTE: `prType`, `prPhase`, and `prVolume` are SEND-ONLY derivation hints.
 * The portal `sets` table has no columns for them — the push handler reads
 * these fields from the incoming DTO and forwards them into the
 * `personal_records` table insert (see mobile-sync-push/index.ts around the
 * personal_records handling). PRs round-trip via PersonalRecord DTOs, not
 * through set-level columns. This split is intentional: keeping PR state
 * canonical in a single table avoids double-source-of-truth bugs.
 * Resolves audit item #3 (2026-04-19).
 */
@Serializable
data class PortalSetDto(
    val id: String,
    val exerciseId: String,
    val setNumber: Int,
    val targetReps: Int? = null,
    val actualReps: Int = 0,
    val weightKg: Float = 0f, // per-cable
    val rpe: Int? = null,
    val isPr: Boolean = false,
    // The following three fields are send-only PR derivation hints consumed
    // by the portal push handler to construct personal_records rows. They are
    // NOT persisted on the `sets` table. See doc comment above.
    val prType: String? = null, // "MAX_WEIGHT" or "MAX_VOLUME"
    val prPhase: String? = null, // "COMBINED", "CONCENTRIC", or "ECCENTRIC"
    val prVolume: Float? = null, // total volume (weight × reps) for volume PRs
    val notes: String? = null,
    val workoutMode: String? = null, // SCREAMING_SNAKE
    val repSummaries: List<PortalRepSummaryDto> = emptyList(),
)

// ─── Level 4: Rep Summary ───────────────────────────────────────────

/**
 * Maps to portal's `rep_summaries` table.
 * Aggregated metrics for a single rep (derived from RepMetricData + RepBiomechanics).
 */
@Serializable
data class PortalRepSummaryDto(
    val id: String,
    val setId: String,
    val repNumber: Int,
    val meanVelocityMps: Float? = null,
    val peakVelocityMps: Float? = null,
    val meanForceN: Float? = null,
    val peakForceN: Float? = null,
    val powerWatts: Float? = null,
    val peakPowerWatts: Float? = null,
    val powerMethod: String? = null,
    val romMm: Float? = null,
    val tutMs: Int? = null, // concentric + eccentric duration
    val leftForceAvg: Float? = null, // cable A → left
    val rightForceAvg: Float? = null, // cable B → right
    val asymmetryPct: Float? = null,
    val vbtZone: String? = null, // e.g., "EXPLOSIVE", "STRENGTH"
    /** Scalar-row marker (RCA #552). Describes the scalars only, never the curve samples. */
    @SerialName(METRIC_UNIT_VERSION_WIRE_KEY)
    val metricUnitVersion: Int? = null,
)

// ─── Level 4b: Rep Telemetry (raw force curves) ────────────────────

/**
 * Maps to portal's `rep_telemetry` table.
 * Raw time-series data points for force curve visualization.
 *
 * Cable wire format: canonical "A" | "B" from BLE (A = left actuator,
 * B = right actuator). Portal schema (src/schemas/telemetry.ts) accepts
 * the same canonical values; the portal UI layer applies display mapping
 * via `cableDisplayName()`. Resolves audit item #4 (2026-04-19).
 */
@Serializable
data class PortalRepTelemetryDto(
    val id: String,
    val setId: String,
    val timestampMs: Long,
    val forceN: Float? = null,
    val velocityMps: Float? = null,
    val positionMm: Float? = null,
    /** Canonical BLE cable identifier: "A" (left actuator) or "B" (right actuator). */
    val cable: String? = null,
    /**
     * Curve-sample marker (RCA #552). Present only when the samples are proven legacy (1).
     * A corrected row's curves may be historical, so they are sent without a marker.
     */
    @SerialName(METRIC_UNIT_VERSION_WIRE_KEY)
    val metricUnitVersion: Int? = null,
)

/** Exact wire key for the RCA #552 unit marker. Do not rename: the portal reads this key. */
internal const val METRIC_UNIT_VERSION_WIRE_KEY = "metric_unit_version"

// ─── Routine Sync DTOs ──────────────────────────────────────────────

/**
 * Maps to portal's `routines` + `routine_exercises` tables.
 * Includes superset and per-set config that the portal now supports.
 */
@Serializable
data class PortalRoutineSyncDto(
    val id: String,
    val userId: String,
    val name: String,
    val description: String = "",
    val exerciseCount: Int = 0,
    val estimatedDuration: Int = 0,
    val timesCompleted: Int = 0,
    val isFavorite: Boolean = false,
    /** ISO 8601 last-write timestamp for LWW gate (Phase 3.2+). Null falls back to server NOW(). */
    val updatedAt: String? = null,
    val exercises: List<PortalRoutineExerciseSyncDto> = emptyList(),
)

@Serializable
data class PortalRoutineExerciseSyncDto(
    val id: String,
    val routineId: String,
    val exerciseId: String? = null, // exercise_catalog.id (#404)
    val name: String,
    val displayName: String? = null, // Disambiguated name (#404)
    val muscleGroup: String = "General",
    val exerciseEquipment: String? = null, // Equipment snapshot (#404)
    val sets: Int = 3,
    val reps: Int = 10,
    val weight: Float = 0f, // per-cable kg
    val restSeconds: Int = 90,
    val mode: String = "OLD_SCHOOL", // SCREAMING_SNAKE
    val orderIndex: Int = 0,
    // Superset support (new portal columns)
    val supersetId: String? = null,
    val supersetColor: String? = null,
    val supersetOrder: Int? = null,
    // Per-set configuration (new portal columns)
    val perSetWeights: String? = null, // JSON array
    val perSetRest: String? = null, // JSON array
    val perSetReps: String? = null, // JSON array e.g. "[10,8,6]"
    val isAmrap: Boolean = false,
    val isBodyweight: Boolean = false,
    val prPercentage: Float? = null,
    val repCountTiming: String? = null, // "TOP" or "BOTTOM"
    val stopAtPosition: String? = null, // "TOP" or "BOTTOM"
    val stallDetection: Boolean = true,
    val eccentricLoad: String? = null,
    val echoLevel: String? = null,
    val perSetEchoLevels: String? = null, // JSON array of echo level names
    val warmupSets: String? = null, // JSON array of {reps, percentOfWorking}
    val rackBehaviorOverrides: String? = null, // JSON map of rackItemId -> behavior name
    val dropSetEnabled: Boolean = false,
    val dropSetMinWeightKg: Float? = null,
    /**
     * Timed-exercise duration, with three wire states. Kotlin `null` omits the
     * key, [kotlinx.serialization.json.JsonNull] clears the server value, and a
     * positive integer sends seconds. Build this through
     * [PortalSyncAdapter.durationSecondsWire].
     */
    val durationSeconds: JsonPrimitive? = null,
)

// ─── Training Cycle Sync DTOs ─────────────────────────────────────

/**
 * Maps to portal's `training_cycles` table.
 * Mobile TrainingCycle has a simpler schema — computed fields (durationWeeks,
 * workoutDays, restDays) are derived by the adapter from the days list.
 */
@Serializable
data class PortalTrainingCycleSyncDto(
    val id: String,
    val userId: String,
    val name: String,
    val description: String? = null,
    val templateId: String? = null,
    val durationWeeks: Int = 1,
    val workoutDays: Int = 0,
    val restDays: Int = 0,
    val currentWeek: Int = 1,
    val status: String = "draft",
    val startedAt: String? = null, // ISO 8601
    val lastUsedAt: String? = null, // ISO 8601
    /** ISO 8601 last-write timestamp for LWW gate (Phase 3.2+). Null falls back to server NOW(). */
    val updatedAt: String? = null,
    /** Absent/false preserves legacy progression settings; true plus null clears them. */
    val progressionSettingsPresent: Boolean? = null,
    val progressionSettings: String? = null, // JSON
    /**
     * Absent/false preserves legacy remote progress. True plus a value replaces it;
     * true with an omitted/null [progressState] explicitly clears it.
     */
    val progressStatePresent: Boolean? = null,
    val progressState: PortalCycleProgressStateSyncDto? = null,
    val days: List<PortalCycleDaySyncDto> = emptyList(),
    /**
     * The portal's `updated_at` for this cycle as last seen by this device (from a
     * pull's `updatedAt` or a push response's `cycleVersions`), sent back verbatim.
     * The portal keeps name/days edited after this version. Null (omitted on the
     * wire) for cycles never synced; older portals ignore the key.
     */
    val baseUpdatedAt: String? = null,
)

@Serializable
data class PortalCycleProgressStateSyncDto(
    val currentDayNumber: Int,
    val lastCompletedDate: Long? = null,
    val cycleStartDate: Long,
    val lastAdvancedAt: Long? = null,
    val completedDays: List<Int> = emptyList(),
    val missedDays: List<Int> = emptyList(),
    val rotationCount: Int = 0,
)

/**
 * Maps to portal's `cycle_days` table.
 * Mobile CycleDay uses is_rest_day plus echo and eccentric modifiers;
 * this DTO carries dayType, weightAdjustment, and those modifiers.
 */
@Serializable
data class PortalCycleDaySyncDto(
    val id: String,
    val cycleId: String,
    val dayNumber: Int,
    val dayType: String = "workout", // "workout" or "rest"
    val routineId: String? = null,
    val weightAdjustment: Float = 0f,
    val repModifier: Int = 0,
    val restOverride: Int? = null,
    val notes: String? = null,
    /** Presence flags distinguish a complete snapshot clear from legacy omission. */
    val echoLevelPresent: Boolean? = null,
    val echoLevel: String? = null,
    val eccentricLoadPercentPresent: Boolean? = null,
    val eccentricLoadPercent: Int? = null,
)

// ─── RPG/Gamification Sync DTOs ─────────────────────────────────────

@Serializable
data class PortalRpgAttributesSyncDto(
    val userId: String,
    val strength: Int = 0,
    val power: Int = 0,
    val stamina: Int = 0,
    val consistency: Int = 0,
    val mastery: Int = 0,
    val characterClass: String? = null,
    val level: Int = 1,
    val experiencePoints: Int = 0,
)

@Serializable
data class PortalEarnedBadgeSyncDto(
    val userId: String,
    val badgeId: String,
    val badgeName: String,
    val badgeDescription: String? = null,
    val badgeTier: String = "bronze",
    val earnedAt: String, // ISO 8601
)

@Serializable
data class PortalGamificationStatsSyncDto(
    val userId: String,
    val totalWorkouts: Int = 0,
    val totalReps: Int = 0,
    val totalVolumeKg: Float = 0f,
    val longestStreak: Int = 0,
    val currentStreak: Int = 0,
    val totalTimeSeconds: Int = 0,
)

// ─── Phase Statistics (GAP 7) ───────────────────────────────────────

/**
 * Maps to portal's `session_phase_statistics` table.
 * Concentric vs eccentric phase comparison metrics per session.
 */
@Serializable
data class PortalPhaseStatisticsDto(
    val id: String,
    val sessionId: String,
    val concentricKgAvg: Float = 0f,
    val concentricKgMax: Float = 0f,
    val concentricVelAvg: Float = 0f, // m/s (converted from mm/s)
    val concentricVelMax: Float = 0f,
    val concentricWattAvg: Float = 0f,
    val concentricWattMax: Float = 0f,
    val eccentricKgAvg: Float = 0f,
    val eccentricKgMax: Float = 0f,
    val eccentricVelAvg: Float = 0f, // m/s
    val eccentricVelMax: Float = 0f,
    val eccentricWattAvg: Float = 0f,
    val eccentricWattMax: Float = 0f,
)

// ─── VBT Assessment Results (GAP 9) ────────────────────────────────

/**
 * Maps to portal's `vbt_assessments` table.
 *
 * [estimatedOneRepMaxKg] is the AssessmentResult value from the assessment
 * wizard: [com.devil.phoenixproject.domain.assessment.AssessmentEngine] ordinary
 * least-squares extrapolation of the recorded load-velocity points (total kg
 * across both cables), or the heaviest recorded load when that fit is rejected.
 * A manual replacement stays on [userOverrideKg]. This is separate from the
 * Brzycki/Epley hybrid and from [PortalExerciseDto.velocityEstimatedOneRepMaxKg].
 */
@Serializable
data class PortalAssessmentResultDto(
    val id: String,
    val exerciseId: String,
    val estimatedOneRepMaxKg: Float,
    /** JSON array of `{loadKg, velocityMs}` as written by the assessment wizard. */
    val loadVelocityData: String,
    val assessmentSessionId: String? = null,
    val userOverrideKg: Float? = null,
    val createdAt: String, // ISO 8601
)

// ─── Local Profile (profile data separation) ──────────────────────

/**
 * DTO for syncing local device profiles to the portal.
 * The portal stores these in a `local_profiles` table to enable
 * profile-scoped filtering in the web dashboard.
 */
@Serializable
data class LocalProfileDto(val id: String, val name: String, val colorIndex: Int)

/** Permanent workout-deletion mutation sent to the account-level portal ledger. */
@Serializable
data class PortalWorkoutDeletionDto(
    val mutationId: String,
    val scope: WorkoutDeletionScope,
    val portalSessionId: String,
    val componentSessionId: String? = null,
    val deletedAt: String,
)

/**
 * Account-bound ownership repair sent before deletions and ordinary entity
 * writes. Every list contains exact immutable entity ids.
 */
@Serializable
data class PortalOwnershipTransferDto(
    val mutationId: String,
    val sourceProfileId: String? = null,
    val targetProfileId: String,
    val workoutSessionIds: List<String> = emptyList(),
    val routineIds: List<String> = emptyList(),
    val cycleIds: List<String> = emptyList(),
    val personalRecordIds: List<String> = emptyList(),
)

private val LOCAL_ONLY_PROFILE_PREFERENCE_KEYS = setOf(
    "safeword",
    "safewordcalibrated",
    "adultsonlyconfirmed",
    "adultsonlyprompted",
    "localgeneration",
    "dirty",
    "legacymigrationversion",
)

internal enum class ProfilePreferenceWireSafetyViolation {
    INVALID_TEXT_TREE,
    LOCAL_ONLY_KEY,
}

internal fun isPostgresCompatibleText(value: String): Boolean {
    var index = 0
    while (index < value.length) {
        val codeUnit = value[index]
        when {
            codeUnit == '\u0000' -> return false

            codeUnit in '\uD800'..'\uDBFF' -> {
                if (index + 1 >= value.length || value[index + 1] !in '\uDC00'..'\uDFFF') {
                    return false
                }
                index += 1
            }

            codeUnit in '\uDC00'..'\uDFFF' -> return false
        }
        index += 1
    }
    return true
}

internal fun profilePreferenceWireSafetyViolation(
    value: kotlinx.serialization.json.JsonElement,
): ProfilePreferenceWireSafetyViolation? = when (value) {
    is kotlinx.serialization.json.JsonArray -> value.firstNotNullOfOrNull(
        ::profilePreferenceWireSafetyViolation,
    )

    is kotlinx.serialization.json.JsonObject -> {
        value.entries.firstNotNullOfOrNull { (key, child) ->
            val normalizedKey = key
                .filter { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' }
                .lowercase()
            when {
                !isPostgresCompatibleText(key) ->
                    ProfilePreferenceWireSafetyViolation.INVALID_TEXT_TREE

                normalizedKey in LOCAL_ONLY_PROFILE_PREFERENCE_KEYS ->
                    ProfilePreferenceWireSafetyViolation.LOCAL_ONLY_KEY

                else -> profilePreferenceWireSafetyViolation(child)
            }
        }
    }

    is kotlinx.serialization.json.JsonPrimitive -> if (
        value.isString && !isPostgresCompatibleText(value.content)
    ) {
        ProfilePreferenceWireSafetyViolation.INVALID_TEXT_TREE
    } else {
        null
    }
}

private fun requireValueOnlyProfilePreferencePayload(
    value: kotlinx.serialization.json.JsonElement,
) {
    require(profilePreferenceWireSafetyViolation(value) == null) {
        "Profile preference payload is not wire-safe"
    }
}

@Serializable
data class PortalProfilePreferenceSectionMutationDto(
    val localProfileId: String,
    val section: String,
    val documentVersion: Int,
    val baseRevision: Long,
    val clientModifiedAt: String,
    val payload: kotlinx.serialization.json.JsonObject,
) {
    init {
        requireValueOnlyProfilePreferencePayload(payload)
    }
}

@Serializable
data class PortalProfilePreferenceSectionCanonicalDto(
    val localProfileId: String,
    val section: String,
    val documentVersion: Int,
    val serverRevision: Long,
    val serverUpdatedAt: String,
    val payload: kotlinx.serialization.json.JsonObject,
) {
    init {
        requireValueOnlyProfilePreferencePayload(payload)
    }
}

@Serializable
data class ProfilePreferenceSectionRejectionDto(
    val localProfileId: String,
    val section: String,
    val serverRevision: Long,
    val reason: String,
    val canonicalSection: PortalProfilePreferenceSectionCanonicalDto? = null,
)

// ─── Push Response ──────────────────────────────────────────────────

/**
 * Response from the mobile-sync-push Edge Function.
 * syncTime is ISO 8601 (not epoch millis as in the original push wire format).
 * No idMappings — portal uses client-provided UUIDs.
 */
@Serializable
data class PortalSyncPushResponse(
    val syncTime: String, // ISO 8601 from Edge Function
    val personalRecordsInserted: Int = 0,
    val externalActivitiesUpserted: Int = 0,
    /**
     * DEPRECATED: prefer `externalActivityKeys` which now carries per-ack
     * localId/serverId/updatedAt metadata. Retained for one release so older
     * adapters can continue to decode the response. Will be removed alongside
     * Phase 3 LWW rollout.
     */
    @Deprecated(
        message = "Use externalActivityKeys which now carries full ack metadata",
        replaceWith = ReplaceWith("externalActivityKeys"),
    )
    val externalActivityIds: List<String> = emptyList(),
    val externalActivityKeys: List<ExternalActivityAckDto> = emptyList(),
    val profilePreferencesAccepted: Boolean? = null,
    val canonicalProfilePreferenceSections: List<PortalProfilePreferenceSectionCanonicalDto> = emptyList(),
    val profilePreferenceRejections: List<ProfilePreferenceSectionRejectionDto> = emptyList(),
    /** Exact durable-operation ids acknowledged after the portal transaction commits. */
    val acknowledgedWorkoutDeletionIds: List<String> = emptyList(),
    val acknowledgedOwnershipTransferIds: List<String> = emptyList(),
    val acknowledgedDeletedCycleIds: List<String> = emptyList(),
    /** Exact active entity parent ids committed by this request. Missing means no acknowledgement. */
    val acknowledgedWorkoutSessionIds: List<String> = emptyList(),
    val acknowledgedCycleIds: List<String> = emptyList(),
    /**
     * Per-entity LWW rejections. Empty when SYNC_LWW_ENABLED is false on
     * the server or when every incoming row cleared the LWW gate. Phase 3.2.
     */
    val rejections: SyncRejectionsDto = SyncRejectionsDto(),
    /**
     * Routine/cycle ids the server refused to write because they were deleted
     * on the server (portal delete or another device). The pushed row is not
     * re-created; mobile deletes its local copy (delete wins). Absent on older
     * servers, so it defaults to empty.
     */
    val skippedDeleted: SkippedDeletedDto = SkippedDeletedDto(),
    /**
     * cycle id -> server `updated_at` (ISO) for cycles whose pushed structure was
     * applied. The device stores it as the cycle's next baseUpdatedAt. A cycle
     * missing here keeps its previous base. Absent on older portals.
     */
    val cycleVersions: Map<String, String> = emptyMap(),
)

/**
 * `skippedDeleted` push response key: ids dropped from the push because the
 * server holds a deletion tombstone for them. Both lists default to empty.
 */
@Serializable
data class SkippedDeletedDto(
    val routines: List<String> = emptyList(),
    val cycles: List<String> = emptyList(),
)

/**
 * One LWW rejection from the Phase 3.2 push handler. Emitted when the
 * server already has a row with a newer `updated_at` than the incoming
 * mobile row. Mobile logs these and lets the next pull repair convergence.
 * `id` is the entity id (uuid or user_id for single-row-per-user entities).
 */
@Serializable
data class SyncRejectionDto(
    val id: String,
    val serverUpdatedAt: String? = null,
)

/**
 * Per-entity rejection lists returned by the push handler when
 * SYNC_LWW_ENABLED is true. All lists default to empty for backward compat
 * with pre-LWW server responses.
 */
@Serializable
data class SyncRejectionsDto(
    val sessions: List<SyncRejectionDto> = emptyList(),
    val routines: List<SyncRejectionDto> = emptyList(),
    val cycles: List<SyncRejectionDto> = emptyList(),
    val externalActivities: List<SyncRejectionDto> = emptyList(),
    val rpgAttributes: List<SyncRejectionDto> = emptyList(),
    val gamificationStats: List<SyncRejectionDto> = emptyList(),
)

/**
 * Ack returned by mobile-sync-push for each upserted external activity.
 *
 * `localId` and `serverId` are both the client-minted UUID in steady state.
 * They are modeled as separate fields so a future server-side id remap would
 * not require another wire break. `updatedAt` is the server-canonical
 * timestamp used to seed LWW convergence on the mobile side.
 *
 * Older clients that only read `externalId`/`provider` still deserialize
 * correctly because new fields carry defaults. The deprecated
 * `PortalSyncPushResponse.externalActivityIds` alias is retained for one
 * release for callers that relied on it.
 *
 * Resolves audit items #5 and #10 (2026-04-19).
 */
@Serializable
data class ExternalActivityAckDto(
    val externalId: String,
    val provider: String,
    val localId: String? = null,
    val serverId: String? = null,
    val updatedAt: String? = null,
)

/**
 * Dedicated mobile -> portal personal record row.
 *
 * The portal treats this top-level list as authoritative when present and
 * falls back to set-level `isPr` hints only for older clients. Mobile does not
 * send its local Long primary key because the portal schema accepts only UUIDs
 * for `id`; dedupe is by exercise, achievedAt, recordType, workoutPhase, and
 * localProfileId.
 */
@Serializable
data class PortalPersonalRecordDto(
    val id: String? = null,
    val exerciseName: String,
    val exerciseId: String? = null,
    val muscleGroup: String = "General",
    val recordType: String,
    val value: Float? = null,
    val volume: Float? = null,
    val weightKg: Float? = null,
    val reps: Int? = null,
    val workoutPhase: String,
    val sessionId: String? = null,
    val achievedAt: String,
    val updatedAt: String? = null,
    val deletedAt: String? = null,
    val localProfileId: String? = null,
    val workoutMode: String? = null,
)

@Serializable
data class PortalDeletedCycleDto(
    val id: String,
    val updatedAt: String,
)

// ─── Composite Sync Payload ─────────────────────────────────────────

/**
 * Full sync payload sent from mobile to portal.
 * Contains all data types in portal-compatible format.
 */
@Serializable
data class PortalSyncPayload(
    val deviceId: String,
    val platform: String = "android",
    /**
     * Device-clock push watermark for this profile. The portal's push handler
     * declares this field but never reads it (verified against `mobile-sync-push`):
     * it is contract-inert, kept only for wire compatibility. The pull cursor is
     * the field the portal actually honours, and it is sent on the *pull* request.
     */
    val lastSync: Long,
    val sessions: List<PortalWorkoutSessionDto> = emptyList(),
    val telemetry: List<PortalRepTelemetryDto> = emptyList(),
    val routines: List<PortalRoutineSyncDto> = emptyList(),
    val deletedRoutineIds: List<String> = emptyList(),
    val cycles: List<PortalTrainingCycleSyncDto> = emptyList(),
    val deletedCycleIds: List<String> = emptyList(),
    val deletedCycles: List<PortalDeletedCycleDto> = emptyList(),
    val rpgAttributes: PortalRpgAttributesSyncDto? = null,
    val badges: List<PortalEarnedBadgeSyncDto> = emptyList(),
    val gamificationStats: PortalGamificationStatsSyncDto? = null,
    // Phase 3: Extended metrics
    val phaseStatistics: List<PortalPhaseStatisticsDto> = emptyList(),
    val assessments: List<PortalAssessmentResultDto> = emptyList(),
    val customExercises: List<CustomExerciseSyncDto> = emptyList(),
    // Profile data separation: active profile tagging + full profile snapshot
    val profileId: String? = null,
    val profileName: String? = null,
    val allProfiles: List<LocalProfileDto>? = null,
    // External integration activities (paid users only)
    val externalActivities: List<ExternalActivitySyncDto> = emptyList(),
    // Dedicated personal_records rows; authoritative over legacy set PR hints.
    val personalRecords: List<PortalPersonalRecordDto> = emptyList(),
    val profilePreferenceSections: List<PortalProfilePreferenceSectionMutationDto>? = null,
    /** Durable account operations. The portal applies transfers, then deletions, then live writes. */
    val workoutDeletions: List<PortalWorkoutDeletionDto> = emptyList(),
    val ownershipTransfers: List<PortalOwnershipTransferDto> = emptyList(),
)

// ─── External Activities (Integration sync) ──────────────────────────

@Serializable
data class ExternalActivitySyncDto(
    val id: String,
    val externalId: String,
    val provider: String,
    val name: String,
    val activityType: String = "strength",
    val startedAt: String, // ISO-8601
    val durationSeconds: Int = 0,
    val distanceMeters: Double? = null,
    val calories: Int? = null,
    val avgHeartRate: Int? = null,
    val maxHeartRate: Int? = null,
    val elevationGainMeters: Double? = null,
    val rawData: String? = null,
    val syncedAt: String, // ISO-8601
)

// ─── Pull Response DTOs (camelCase — NO @SerialName) ──────────────────
//
// The pull Edge Function returns camelCase JSON keys (e.g., "userId", "startedAt").
// These DTOs have property names matching the camelCase JSON directly.

/**
 * Entity IDs known to the client, used for parity-based sync.
 * Server returns entities NOT in these lists.
 */
@Serializable
data class KnownEntityIds(
    val sessionIds: List<String> = emptyList(),
    val routineIds: List<String> = emptyList(),
    val cycleIds: List<String> = emptyList(),
    val badgeIds: List<String> = emptyList(),
    val personalRecordIds: List<String> = emptyList(),
)

/**
 * Request body for the mobile-sync-pull Edge Function.
 * Uses a typed DTO instead of Map<String, Any> to avoid Kotlinx Serialization
 * "different element types" error with heterogeneous maps.
 *
 * Pagination parameters (Plan 03-05):
 * - cursor: resume from previous response's nextCursor; null for first page
 * - pageSize: entities per page; null uses server default (100)
 */
@Serializable
data class PortalSyncPullRequest(
    val deviceId: String,
    /**
     * Server `syncTime` (epoch millis) of the last completed pull; 0 asks for everything.
     * Combined with [knownEntityIds]: known entities unchanged since lastSync are skipped.
     */
    val lastSync: Long = 0,
    val profileId: String? = null,
    val cursor: String? = null,
    val pageSize: Int? = null,
    /** Entity IDs client already has. Server returns entities NOT in these lists. */
    val knownEntityIds: KnownEntityIds? = null,
)

@Serializable
data class PortalRateLimitResponse(
    val error: String = "",
    val retryAfterSeconds: Int? = null,
)

/**
 * Response from the mobile-sync-pull Edge Function.
 * syncTime is epoch millis (Long), NOT ISO 8601 String like the push response.
 *
 * Pagination fields (added in Plan 03-05):
 * - nextCursor: opaque cursor to pass in next request; null when no more pages
 * - hasMore: true if more pages remain; client should loop until false
 *
 * Backward compatibility: nextCursor and hasMore are optional with defaults.
 */
@Serializable
data class PortalSyncPullResponse(
    val syncTime: Long,
    // Pagination metadata (Plan 03-05)
    val nextCursor: String? = null,
    val hasMore: Boolean = false,
    /** True when the server hit its external-activities cap (500) and omitted the rest. */
    val externalActivitiesHasMore: Boolean = false,
    // Entity data
    val sessions: List<PullWorkoutSessionDto> = emptyList(), // Merged via INSERT OR IGNORE (local wins)
    val routines: List<PullRoutineDto> = emptyList(),
    val cycles: List<PullTrainingCycleDto> = emptyList(),
    val workoutDeletions: List<PulledWorkoutDeletionDto> = emptyList(),
    val ownershipEvents: List<PortalOwnershipEventDto> = emptyList(),
    val personalRecords: List<PullPersonalRecordDto> = emptyList(),
    val rpgAttributes: PullRpgAttributesDto? = null,
    val badges: List<PullBadgeDto> = emptyList(),
    val gamificationStats: PullGamificationStatsDto? = null,
    // Profile data separation: profile list from portal (round-trip)
    val localProfiles: List<LocalProfileDto>? = null,
    val profilePreferenceSections: List<PortalProfilePreferenceSectionCanonicalDto>? = null,
    // External integration activities (paid users only)
    val externalActivities: List<ExternalActivitySyncDto> = emptyList(),
    /**
     * Routine/cycle ids deleted on the server (portal or another device).
     * Sent on the first page only. May include ids this device never held,
     * so mobile treats them as "delete if present" and hard-deletes locally
     * without pushing a tombstone back. Absent on older servers → empty.
     */
    val deletedRoutineIds: List<String> = emptyList(),
    val deletedCycleIds: List<String> = emptyList(),
    val customExercises: List<PullCustomExerciseDto> = emptyList(),
)

@Serializable
data class PullCustomExerciseDto(
    val clientId: String = "",
    val name: String = "",
    val displayName: String? = null,
    val muscleGroup: String = "General",
    val equipment: String? = null,
    val defaultCableConfig: String = "DOUBLE",
    val archived: Boolean = false,
    @Serializable(with = PortalCycleUpdatedAtSerializer::class)
    val deletedAt: String? = null,
    @Serializable(with = PortalCycleUpdatedAtSerializer::class)
    val updatedAt: String? = null,
    @Serializable(with = PortalCycleUpdatedAtSerializer::class)
    val createdAt: String? = null,
)

/** Permanent account-level deletion pulled from the portal. */
@Serializable
data class PulledWorkoutDeletionDto(
    val mutationId: String,
    /** Routes the mutation to a local profile queue; it is not part of target identity. */
    val profileId: String? = null,
    val scope: WorkoutDeletionScope,
    val portalSessionId: String,
    val componentSessionId: String? = null,
    val deletedAt: String,
)

/** Immutable account-level ownership event pulled from the portal. */
@Serializable
data class PortalOwnershipEventDto(
    val mutationId: String,
    val sourceProfileId: String? = null,
    val targetProfileId: String,
    val targetProfileName: String,
    val targetProfileColorIndex: Int,
    val workoutSessionIds: List<String> = emptyList(),
    val routineIds: List<String> = emptyList(),
    val cycleIds: List<String> = emptyList(),
    val personalRecordIds: List<String> = emptyList(),
    val transferredAt: String,
)

/**
 * Pulled workout session -- merged into local DB via INSERT OR IGNORE.
 * Existing local sessions are never REPLACEd by a pull (KD-3).
 * Multi-device scenario: sessions from device A appear on device B after pull.
 */
@Serializable
data class PullWorkoutSessionDto(
    val id: String = "",
    val userId: String = "",
    val name: String? = null,
    val startedAt: String? = null,
    val durationSeconds: Int = 0,
    val totalVolume: Float = 0f,
    val setCount: Int = 0,
    val exerciseCount: Int = 0,
    val prCount: Int = 0,
    val routineName: String? = null,
    val workoutMode: String? = null,
    val routineSessionId: String? = null,
    /**
     * Session-level notes from portal. Persisted by mobile via the
     * SessionNotes side-table (migration 26.sqm) keyed on `routineSessionId`.
     * Resolves audit item #2.
     */
    val notes: String? = null,
    /**
     * Server-canonical last-write timestamp (ISO 8601). Stamped onto newly
     * inserted pulled rows, gates the exercise-tag update on pulled-origin
     * rows, and drives the SessionNotes LWW. It never causes an existing
     * local session row to be rebuilt.
     */
    val updatedAt: String? = null,
    // Session-level config, taken from the first exercise row at push time
    // (PortalSyncAdapter.buildPortalSession). Null when the pushed value was 0.
    val eccentricLoad: Int? = null,
    val echoLevel: Int? = null,
    val warmupReps: Int? = null,
    val workingReps: Int? = null,
    val exercises: List<PullExerciseDto> = emptyList(),
)

@Serializable
data class PullExerciseDto(
    val id: String = "",
    val sessionId: String = "",
    val exerciseId: String? = null, // exercise_catalog.id from portal (#404)
    val name: String = "",
    val muscleGroup: String = "General",
    val orderIndex: Int = 0,
    /** 1 or 2; null/absent = unknown (older portals omit it). Never treat null as 2. */
    val cableCount: Int? = null,
    val sets: List<PullSetDto> = emptyList(),
)

@Serializable
data class PullSetDto(
    val id: String = "",
    val exerciseId: String = "",
    val setNumber: Int = 0,
    val targetReps: Int? = null,
    val actualReps: Int = 0,
    val weightKg: Float = 0f,
    val rpe: Int? = null,
    val isPr: Boolean = false,
    val notes: String? = null,
    val workoutMode: String? = null,
    val repSummaries: List<PullRepSummaryDto> = emptyList(),
)

@Serializable
data class PullRepSummaryDto(
    val id: String = "",
    val setId: String = "",
    val repNumber: Int = 0,
    val meanVelocityMps: Float? = null,
    val peakVelocityMps: Float? = null,
    val meanForceN: Float? = null,
    val peakForceN: Float? = null,
    val powerWatts: Float? = null,
    val peakPowerWatts: Float? = null,
    val powerMethod: String? = null,
    val romMm: Float? = null,
    val tutMs: Int? = null,
    val leftForceAvg: Float? = null,
    val rightForceAvg: Float? = null,
    val asymmetryPct: Float? = null,
    val vbtZone: String? = null,
)

/**
 * Pulled routine with nested exercises.
 */
@Serializable
data class PullRoutineDto(
    val id: String,
    val userId: String = "",
    val name: String,
    val description: String = "",
    val exerciseCount: Int = 0,
    val estimatedDuration: Int = 0,
    val timesCompleted: Int = 0,
    val isFavorite: Boolean = false,
    val updatedAt: Long? = null,
    val exercises: List<@Serializable(with = PullRoutineExerciseWireSerializer::class) PullRoutineExerciseDto> =
        emptyList(),
)

@Serializable
data class PullRoutineExerciseDto(
    val id: String,
    val routineId: String = "",
    val exerciseId: String? = null, // exercise_catalog.id (#404)
    val name: String = "",
    val displayName: String? = null, // Disambiguated name from catalog (#404)
    val muscleGroup: String = "General",
    val exerciseEquipment: String? = null, // Equipment from catalog (#404)
    val sets: Int = 3,
    val reps: Int = 10,
    val weight: Float = 0f,
    val restSeconds: Int = 90,
    val mode: String = "OLD_SCHOOL",
    val orderIndex: Int = 0,
    val supersetId: String? = null,
    val supersetColor: String? = null,
    val supersetOrder: Int? = null,
    val perSetWeights: String? = null,
    val perSetRest: String? = null,
    val perSetReps: String? = null,
    val isAmrap: Boolean = false,
    // Nullable so payloads that omit the field (older Edge Function versions)
    // keep the derived/NULL classification instead of forcing explicit cable (#635).
    val isBodyweight: Boolean? = null,
    val prPercentage: Float? = null,
    val repCountTiming: String? = null,
    val stopAtPosition: String? = null,
    val stallDetection: Boolean = true,
    val eccentricLoad: String? = null,
    val echoLevel: String? = null,
    val perSetEchoLevels: String? = null, // JSON array of echo level names
    val warmupSets: String? = null, // JSON array of {reps, percentOfWorking}
    val rackBehaviorOverrides: String? = null, // JSON map of rackItemId -> behavior name
    val dropSetEnabled: Boolean? = null,
    val dropSetMinWeightKg: Float? = null,
    // Timed-exercise duration in seconds; null for rep-based exercises.
    val durationSeconds: Int? = null,
    // True when the server sent durationSeconds (number or null). Older servers
    // omit it, in which case the existing local value must be preserved.
    val durationSecondsPresent: Boolean = durationSeconds != null,
)

internal object PullRoutineExerciseWireSerializer :
    JsonTransformingSerializer<PullRoutineExerciseDto>(PullRoutineExerciseDto.serializer()) {
    override fun transformDeserialize(element: JsonElement): JsonElement {
        if (element !is JsonObject) return element
        return JsonObject(element + ("durationSecondsPresent" to JsonPrimitive("durationSeconds" in element)))
    }
}

/**
 * Pulled training cycle with nested days.
 */
@Serializable
data class PullTrainingCycleDto(
    val id: String,
    val userId: String = "",
    val name: String,
    val description: String? = null,
    val templateId: String? = null,
    val durationWeeks: Int = 1,
    val workoutDays: Int = 0,
    val restDays: Int = 0,
    val currentWeek: Int? = null,
    val status: String = "draft",
    val startedAt: String? = null,
    val lastUsedAt: String? = null,
    val progressionSettingsPresent: Boolean? = null,
    val progressionSettings: String? = null,
    val progressStatePresent: Boolean? = null,
    val progressState: PortalCycleProgressStateSyncDto? = null,
    val days: List<PullCycleDayDto> = emptyList(),
    /**
     * Server `updated_at` as raw ISO text. Numeric epoch-millis responses from the
     * short-lived mobile contract are accepted and normalized to ISO for compatibility.
     */
    @Serializable(with = PortalCycleUpdatedAtSerializer::class)
    val updatedAt: String? = null,
)

internal object PortalCycleUpdatedAtSerializer : KSerializer<String?> {
    override val descriptor: SerialDescriptor = String.serializer().nullable.descriptor

    override fun deserialize(decoder: Decoder): String? {
        val jsonDecoder = decoder as? JsonDecoder
            ?: throw SerializationException("PortalCycleUpdatedAt requires JSON")
        return when (val element = jsonDecoder.decodeJsonElement()) {
            JsonNull -> null
            is JsonPrimitive -> if (element.isString) {
                element.content
            } else {
                element.longOrNull
                    ?.let { kotlin.time.Instant.fromEpochMilliseconds(it).toString() }
                    ?: throw SerializationException("Cycle updatedAt must be ISO text or epoch milliseconds")
            }
            else -> throw SerializationException("Cycle updatedAt must be a scalar")
        }
    }

    override fun serialize(encoder: Encoder, value: String?) {
        val jsonEncoder = encoder as? JsonEncoder
            ?: throw SerializationException("PortalCycleUpdatedAt requires JSON")
        jsonEncoder.encodeJsonElement(value?.let(::JsonPrimitive) ?: JsonNull)
    }
}

@Serializable
data class PullCycleDayDto(
    val id: String,
    val cycleId: String = "",
    val dayNumber: Int = 1,
    val dayType: String = "workout",
    val routineId: String? = null,
    val weightAdjustment: Float = 0f,
    val repModifier: Int = 0,
    val restOverride: Int? = null,
    val notes: String? = null,
    val echoLevelPresent: Boolean? = null,
    val echoLevel: String? = null,
    val eccentricLoadPercentPresent: Boolean? = null,
    val eccentricLoadPercent: Int? = null,
)

@Serializable
data class PullRpgAttributesDto(
    val userId: String = "",
    val strength: Int = 0,
    val power: Int = 0,
    val stamina: Int = 0,
    val consistency: Int = 0,
    val mastery: Int = 0,
    val characterClass: String? = null,
    val level: Int = 1,
    val experiencePoints: Int = 0,
)

@Serializable
data class PullBadgeDto(
    val userId: String = "",
    val badgeId: String,
    val badgeName: String = "",
    val badgeDescription: String? = null,
    val badgeTier: String = "bronze",
    val earnedAt: String = "", // ISO 8601
)

@Serializable
data class PullGamificationStatsDto(
    val userId: String = "",
    val totalWorkouts: Int = 0,
    val totalReps: Int = 0,
    val totalVolumeKg: Float = 0f,
    val longestStreak: Int = 0,
    val currentStreak: Int = 0,
    val totalTimeSeconds: Int = 0,
)

/**
 * Personal record from pull response.
 * Maps from portal's personal_records table (snake_case in DB, camelCase in response).
 */
@Serializable
data class PullPersonalRecordDto(
    val id: String = "",
    val userId: String = "",
    val exerciseId: String? = null,
    val localProfileId: String? = null,
    val exerciseName: String = "",
    val muscleGroup: String = "General",
    val recordType: String = "1RM",
    val value: Double = 0.0,
    val weightKg: Double? = null,
    val reps: Int? = null,
    val workoutPhase: String? = "COMBINED",
    val sessionId: String? = null,
    val achievedAt: String? = null,
    val updatedAt: String? = null,
    val deletedAt: String? = null,
    val workoutMode: String? = null,
)
