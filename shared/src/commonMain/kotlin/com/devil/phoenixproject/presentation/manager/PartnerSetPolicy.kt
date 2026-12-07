package com.devil.phoenixproject.presentation.manager

import com.devil.phoenixproject.domain.model.EccentricLoad
import com.devil.phoenixproject.domain.model.EchoLevel

/** Issue #1428: whether a finished set is written to its lifter's history. */
internal enum class SetPersistence {
    /** Saved like any set: history, PRs, gamification and sync, under [SetAttribution.profileId]. */
    SAVE,

    /** A guest set: it runs and is summarised normally, but nothing is written anywhere. */
    DISCARD,
}

/**
 * Issue #1428: who a set belongs to in a partner workout.
 *
 * The attribution rides on the execution seed and lease next to, never instead of, the lease
 * profile. The lease profile stays the routine owner: it holds the execution, rest-transition and
 * runtime-document authority for the whole routine, whoever is lifting. Only what a set RECORDS
 * follows the attribution.
 *
 * @property participantId the partner session's own id for the lifter (stable across swaps).
 * @property profileId the profile the set is saved under. Ignored for [SetPersistence.DISCARD].
 * @property recordHeartRate false when the heart-rate strap belongs to someone else, so no HR
 *   recording, stamping, freeze, flush or cool-down is attached to this set.
 * @property routineSessionId groups this lifter's saved sets into their own routine session.
 *   Null keeps the routine owner's session.
 */
internal data class SetAttribution(
    val participantId: String,
    val profileId: String,
    val persistence: SetPersistence,
    val recordHeartRate: Boolean,
    val routineSessionId: String? = null,
) {
    init {
        require(participantId.isNotBlank())
        require(profileId.isNotBlank())
        require(routineSessionId == null || routineSessionId.isNotBlank())
    }
}

/** The profile a set is recorded under: its attribution, else the lease (routine) owner. */
internal val ExecutionLease.attributedProfileId: String
    get() = attribution?.profileId ?: profileId

/** True for a guest set: run it, summarise it, never persist it. */
internal val ExecutionLease.discardsSet: Boolean
    get() = attribution?.persistence == SetPersistence.DISCARD

/** Heart-rate telemetry belongs to this set only when its lifter wears the strap. */
internal val ExecutionLease.recordsHeartRate: Boolean
    get() = attribution?.recordHeartRate ?: true

/**
 * True when the set is the routine owner's own saved set. Only those sets feed routine-owner
 * bookkeeping: routine calories, cycle progress, drop-set offers and per-profile defaults.
 */
internal val ExecutionLease.creditsRoutineOwner: Boolean
    get() = attribution.let { it == null || (it.persistence == SetPersistence.SAVE && it.profileId == profileId) }

/** The routine session a saved set is grouped into. */
internal fun ExecutionLease.attributedRoutineSessionId(routineOwnerSessionId: String?): String? =
    attribution?.routineSessionId ?: routineOwnerSessionId

/**
 * Issue #1428: the values a SetReady screen opens with, before and after the partner overlay.
 * Weights are per cable.
 */
internal data class PartnerSetReadyValues(
    val exerciseIndex: Int,
    val setIndex: Int,
    val exerciseId: String?,
    val weightPerCableKg: Float,
    val reps: Int,
    val progressionKg: Float,
    val echoLevel: EchoLevel,
    val eccentricLoad: EccentricLoad,
    /** Set by the overlay when a repeated set 0 must run its variable warm-ups for a new lifter. */
    val reinitializeWarmups: Boolean = false,
)

/**
 * Issue #1428: the engine's only view of a partner workout. Installed on [WorkoutCoordinator] by
 * the partner session controller; null (the default) is ordinary solo behaviour everywhere.
 *
 * Implementations must be thread-safe: the engine calls them from its own scope and, on the VBT
 * auto-end path, from [kotlinx.coroutines.Dispatchers.Default].
 */
internal interface PartnerSetPolicy {
    /** Attribution for the set that is starting now. Null leaves it with the routine owner. */
    fun attributionForNextSet(): SetAttribution?

    /**
     * True when the routine step just lifted at ([exerciseIndex], [setIndex]) still has a partner
     * turn pending, so successor resolution re-presents the same step instead of moving on.
     */
    fun repeatsStep(exerciseIndex: Int, setIndex: Int): Boolean

    /** Partner turns hand over through SetReady: no rest countdown and no automatic start. */
    val suppressesAutoplay: Boolean

    /** Whether finishing the routine credits the routine owner's training cycle. */
    fun routineOwnerEarnsCycleCredit(): Boolean

    /** Called once per set when its result is captured, before successor resolution. */
    fun onSetCaptured(attribution: SetAttribution?, exerciseIndex: Int, setIndex: Int)

    /** Replaces SetReady defaults with the values of the lifter whose turn it is. */
    fun overlaySetReady(defaults: PartnerSetReadyValues): PartnerSetReadyValues
}
