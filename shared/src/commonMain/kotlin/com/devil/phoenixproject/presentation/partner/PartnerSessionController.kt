package com.devil.phoenixproject.presentation.partner

import co.touchlab.kermit.Logger
import com.devil.phoenixproject.data.repository.UserProfile
import com.devil.phoenixproject.data.repository.UserProfileRepository
import com.devil.phoenixproject.data.repository.WorkoutRepository
import com.devil.phoenixproject.data.sync.SyncTriggerManager
import com.devil.phoenixproject.domain.model.EccentricLoad
import com.devil.phoenixproject.domain.model.EchoLevel
import com.devil.phoenixproject.domain.model.Routine
import com.devil.phoenixproject.domain.model.RoutineFlowState
import com.devil.phoenixproject.domain.model.WorkoutState
import com.devil.phoenixproject.domain.model.currentTimeMillis
import com.devil.phoenixproject.presentation.manager.DefaultWorkoutSessionManager
import com.devil.phoenixproject.presentation.manager.PartnerSetPolicy
import com.devil.phoenixproject.presentation.manager.PartnerSetReadyValues
import com.devil.phoenixproject.presentation.manager.SetAttribution
import com.devil.phoenixproject.presentation.manager.SetPersistence
import com.devil.phoenixproject.util.KmpUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Issue #1428: how the turn passes to the next lifter. */
internal enum class PartnerSwapMode {
    /** The next lifter's SetReady opens ready to start. */
    AUTO,

    /** The next lifter's SetReady waits for a Swap tap first. */
    MANUAL,
}

/** Issue #1428: who wears the heart-rate strap. Only that lifter's sets record heart rate. */
internal enum class PartnerStrapOwner { PRIMARY, PARTNER, NOBODY }

/** Issue #1428: one lifter. [profileId] is null for a guest, whose sets are never saved. */
internal data class PartnerParticipant(
    val id: String,
    val profileId: String?,
    val name: String?,
    val colorIndex: Int?,
) {
    val isGuest: Boolean get() = profileId == null
}

/** Issue #1428: what the setup screen chose. A null [partnerProfileId] is a guest. */
internal data class PartnerSetup(
    val partnerProfileId: String?,
    val partnerLiftsFirst: Boolean = false,
    val swapMode: PartnerSwapMode = PartnerSwapMode.AUTO,
    val swapTimerSeconds: Int = 0,
    val strapOwner: PartnerStrapOwner = PartnerStrapOwner.PRIMARY,
)

/** Issue #1428: a pending handover to [participantId] at [step]. Start waits while it blocks. */
internal data class PartnerHandover(
    val participantId: String,
    val step: Pair<Int, Int>,
    val awaitingSwap: Boolean,
    val timerRemainingSeconds: Int,
) {
    val blocksStart: Boolean get() = awaitingSwap || timerRemainingSeconds > 0
}

/**
 * Issue #1428: a lifter's own settings for one routine exercise, kept apart from the other
 * lifter's. A null field follows the routine; presence alone means the lifter has already lifted
 * that exercise (so a partner's history seed no longer applies).
 */
internal data class PartnerExerciseSettings(
    val weightPerCableKg: Float? = null,
    val reps: Int? = null,
    val progressionKg: Float? = null,
    val echoLevel: EchoLevel? = null,
    val eccentricLoad: EccentricLoad? = null,
)

internal data class PartnerTurnKey(val participantId: String, val exerciseIndex: Int, val setIndex: Int)

/** Issue #1428: the whole partner workout, replaced atomically on every change. */
internal data class PartnerSessionState(
    val routineId: String,
    val primary: PartnerParticipant,
    val partner: PartnerParticipant,
    /** Turn order for every new routine step (participant ids). */
    val order: List<String>,
    /** Lifters still taking turns; a drop-out leaves this set. */
    val activeIds: Set<String>,
    val swapMode: PartnerSwapMode,
    val swapTimerSeconds: Int,
    val strapOwnerId: String?,
    /** The partner's own routine session, so their sets group apart from the owner's. */
    val partnerRoutineSessionId: String,
    /** The routine step the turn queue belongs to, once SetReady has shown one. */
    val step: Pair<Int, Int>? = null,
    /** Lifters still to lift [step], head first. */
    val queue: List<String> = emptyList(),
    /** The head has started a set that has not been captured yet. */
    val headInFlight: Boolean = false,
    val lastLifterId: String? = null,
    val lastLiftedStep: Pair<Int, Int>? = null,
    val handover: PartnerHandover? = null,
    val completedHandover: Pair<String, Pair<Int, Int>>? = null,
    /** The routine defaults SetReady was given for the current head, for spotting edits. */
    val presentedDefaults: PartnerSetReadyValues? = null,
    val presentedParticipantId: String? = null,
    val exerciseSettings: Map<String, Map<Int, PartnerExerciseSettings>> = emptyMap(),
    val turnValues: Map<PartnerTurnKey, PartnerSetReadyValues> = emptyMap(),
    /** The partner's last-used settings per exercise id, loaded from their history. */
    val partnerSeeds: Map<String, PartnerExerciseSettings> = emptyMap(),
    /** The partner's own body weight for bodyweight exercises; 0 when unknown or a guest. */
    val partnerBodyWeightKg: Float = 0f,
    /** The routine owner has a saved set in this run, before or during the partner workout. */
    val routineOwnerLifted: Boolean = false,
    val partnerSavedSets: Int = 0,
) {
    val participants: List<PartnerParticipant> get() = listOf(primary, partner)

    fun participant(id: String?): PartnerParticipant? = participants.firstOrNull { it.id == id }

    /** The turn order of the lifters still in. */
    val activeOrder: List<String> get() = order.filter { it in activeIds }

    /** Whose turn it is now. Before the first SetReady, whoever lifts first. */
    val currentLifter: PartnerParticipant?
        get() = participant(queue.firstOrNull() ?: activeOrder.firstOrNull())

    /** Who lifts after [currentLifter]: the rest of this step, else the next step's first lifter. */
    val nextLifter: PartnerParticipant?
        get() {
            if (activeIds.size < 2) return null
            val following = queue.drop(1).firstOrNull() ?: activeOrder.firstOrNull { it != currentLifter?.id }
            return participant(following)
        }

    val isPartnered: Boolean get() = activeIds.size >= 2

    val lastLifter: PartnerParticipant? get() = participant(lastLifterId)

    val canStart: Boolean get() = handover?.blocksStart != true
}

/**
 * Issue #1428: runs a two-person partner workout on top of the shared routine engine.
 *
 * Every turn is an ordinary set: the engine's set end (RESET, teardown-ready gate) and the next
 * lifter's standard calibration reps are untouched. This controller only decides whose turn it
 * is, what SetReady opens with for that lifter, and who each set is recorded under; it plugs into
 * the engine through [PartnerSetPolicy] on the coordinator, which is null outside a partner
 * workout.
 */
internal class PartnerSessionController(
    private val session: DefaultWorkoutSessionManager,
    private val userProfileRepository: UserProfileRepository,
    private val workoutRepository: WorkoutRepository,
    private val scope: CoroutineScope,
    private val syncTriggerManager: SyncTriggerManager? = null,
    private val newRoutineSessionId: () -> String = KmpUtils::randomUUID,
    /** A profile's own body weight (kg), or null when it has none. */
    private val bodyWeightKgFor: suspend (profileId: String) -> Float? = { null },
) {
    private val coordinator get() = session.coordinator
    private val _state = MutableStateFlow<PartnerSessionState?>(null)

    /** The active partner workout, or null. */
    val state: StateFlow<PartnerSessionState?> = _state.asStateFlow()

    /** The profiles on this device: the setup picker's partners and each lifter's avatar. */
    val profiles: StateFlow<List<UserProfile>> get() = userProfileRepository.allProfiles

    /** The routine owner: the active profile. */
    val activeProfile: StateFlow<UserProfile?> get() = userProfileRepository.activeProfile

    private var swapTimerJob: Job? = null
    private var swapTimerKey: Pair<String, Pair<Int, Int>>? = null

    private val policy = object : PartnerSetPolicy {
        override fun attributionForNextSet(): SetAttribution? = takeAttributionForNextSet()

        override fun repeatsStep(exerciseIndex: Int, setIndex: Int): Boolean {
            val s = _state.value ?: return false
            if (s.step != (exerciseIndex to setIndex)) return false
            val pending = if (s.headInFlight) s.queue.drop(1) else s.queue
            return pending.any { it in s.activeIds }
        }

        // Every turn hands over through SetReady while a partner workout runs, including after
        // the owner drops out: autoplay would start the next set at whatever load is loaded.
        override val suppressesAutoplay: Boolean
            get() = _state.value != null

        override fun routineOwnerEarnsCycleCredit(): Boolean = _state.value?.routineOwnerLifted ?: true

        override fun routineOwnerTurnPendingAt(exerciseIndex: Int, setIndex: Int): Boolean {
            val s = _state.value ?: return false
            if (s.step != (exerciseIndex to setIndex) || PRIMARY_ID !in s.activeIds) return false
            val pending = if (s.headInFlight) s.queue.drop(1) else s.queue
            return PRIMARY_ID in pending
        }

        override fun onSetCaptured(attribution: SetAttribution?, exerciseIndex: Int, setIndex: Int) =
            recordCapturedSet(attribution, exerciseIndex to setIndex)

        override fun onSetStartFailed() {
            _state.update { s -> s?.copy(headInFlight = false) }
        }

        override fun overlaySetReady(defaults: PartnerSetReadyValues): PartnerSetReadyValues =
            _state.value?.let { planOverlay(it, defaults)?.values } ?: defaults

        override fun onSetReadyPublished(defaults: PartnerSetReadyValues) = commitOverlay(defaults)
    }

    init {
        scope.launch {
            try {
                combine(coordinator.routineFlowState, coordinator.loadedRoutine) { flow, routine ->
                    flow to routine?.id
                }.distinctUntilChanged().collect { (flow, routineId) ->
                    val s = _state.value ?: return@collect
                    when {
                        flow is RoutineFlowState.Complete -> finish(markPartnerComplete = true, routineCompleted = true)
                        flow is RoutineFlowState.NotInRoutine || routineId != s.routineId -> finish(markPartnerComplete = false)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Logger.e(e) { "Partner workout routine observer failed" }
            }
        }
        scope.launch {
            try {
                userProfileRepository.activeProfile.collect { profile ->
                    val s = _state.value ?: return@collect
                    if (profile != null && profile.id != s.primary.profileId) finish(markPartnerComplete = true)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Logger.e(e) { "Partner workout profile observer failed" }
            }
        }
    }

    /** True while [routine] is loaded and idle enough to start a partner workout on it. */
    fun canBegin(routine: Routine?): Boolean {
        if (routine == null || routine.exercises.isEmpty()) return false
        if (routine.id.startsWith(DefaultWorkoutSessionManager.TEMP_SINGLE_EXERCISE_PREFIX)) return false
        if (coordinator.loadedRoutine.value?.id != routine.id) return false
        val flow = coordinator.routineFlowState.value
        if (flow !is RoutineFlowState.Overview && flow !is RoutineFlowState.SetReady) return false
        return coordinator.workoutState.value is WorkoutState.Idle
    }

    /**
     * Starts a partner workout on the loaded routine. The partner's history seeds load first, so
     * their first SetReady already shows their own last-used values.
     */
    suspend fun begin(setup: PartnerSetup): Boolean {
        val routine = coordinator.loadedRoutine.value
        val primaryProfile = userProfileRepository.activeProfile.value
        if (!canBegin(routine) || routine == null || primaryProfile == null) return false
        if (setup.swapTimerSeconds !in 0..MAX_SWAP_TIMER_SECONDS) return false
        val partnerProfile = setup.partnerProfileId?.let { id ->
            userProfileRepository.allProfiles.value.firstOrNull { it.id == id } ?: return false
        }
        if (partnerProfile?.id == primaryProfile.id) return false

        val primary = PartnerParticipant(PRIMARY_ID, primaryProfile.id, primaryProfile.name, primaryProfile.colorIndex)
        val partner = PartnerParticipant(PARTNER_ID, partnerProfile?.id, partnerProfile?.name, partnerProfile?.colorIndex)
        val seeds = partnerProfile?.let { loadPartnerSeeds(routine, it.id) }.orEmpty()
        val partnerBodyWeightKg = partnerProfile?.let { loadBodyWeightKg(it.id) } ?: 0f
        val ownerLiftedEarlier = routineOwnerLiftedEarlier(primaryProfile.id)
        if (!canBegin(coordinator.loadedRoutine.value) || coordinator.loadedRoutine.value?.id != routine.id) return false

        val strapOwnerId = when (setup.strapOwner) {
            PartnerStrapOwner.PRIMARY -> PRIMARY_ID
            PartnerStrapOwner.PARTNER -> PARTNER_ID.takeIf { partnerProfile != null }
            PartnerStrapOwner.NOBODY -> null
        }
        val order = if (setup.partnerLiftsFirst) listOf(PARTNER_ID, PRIMARY_ID) else listOf(PRIMARY_ID, PARTNER_ID)
        _state.value = PartnerSessionState(
            routineId = routine.id,
            primary = primary,
            partner = partner,
            order = order,
            activeIds = setOf(PRIMARY_ID, PARTNER_ID),
            swapMode = setup.swapMode,
            swapTimerSeconds = setup.swapTimerSeconds,
            strapOwnerId = strapOwnerId,
            partnerRoutineSessionId = newRoutineSessionId(),
            partnerSeeds = seeds,
            partnerBodyWeightKg = partnerBodyWeightKg,
            routineOwnerLifted = ownerLiftedEarlier,
        )
        coordinator.partnerPolicy = policy
        // A SetReady already on screen re-opens for whoever lifts first.
        (coordinator.routineFlowState.value as? RoutineFlowState.SetReady)?.let { ready ->
            session.enterSetReady(ready.exerciseIndex, ready.setIndex)
        }
        return true
    }

    /** Start gate for the SetReady Start button: false while a handover is pending. */
    fun startAllowed(): Boolean = _state.value?.canStart ?: true

    /** MANUAL swap: the next lifter is at the machine. Starts the swap timer, if any. */
    fun confirmSwap() {
        _state.update { s ->
            val h = s?.handover ?: return@update s
            if (!h.awaitingSwap) return@update s
            if (s.swapTimerSeconds > 0) {
                s.copy(handover = h.copy(awaitingSwap = false, timerRemainingSeconds = s.swapTimerSeconds))
            } else {
                s.copy(handover = null, completedHandover = h.participantId to h.step)
            }
        }
        syncSwapTimer()
    }

    /** Ends the swap timer early. */
    fun skipSwapTimer() {
        _state.update { s ->
            val h = s?.handover ?: return@update s
            if (h.awaitingSwap) return@update s
            s.copy(handover = null, completedHandover = h.participantId to h.step)
        }
        syncSwapTimer()
    }

    /** The current lifter sits this set out. With nobody left on the step, the routine moves on. */
    fun skipTurn(): Boolean {
        val ready = idleSetReady() ?: return false
        val step = ready.exerciseIndex to ready.setIndex
        var before: PartnerSessionState? = null
        var remaining: List<String>? = null
        _state.update { s ->
            if (s == null || s.step != step || s.queue.isEmpty()) return@update s
            before = s
            val queue = s.queue.drop(1)
            remaining = queue
            s.copy(queue = queue, headInFlight = false, handover = null)
        }
        val queue = remaining ?: return false
        if (queue.any { it in (_state.value?.activeIds ?: emptySet()) }) {
            session.enterSetReady(step.first, step.second)
            return true
        }
        if (advancePastStep(step)) return true
        // Nothing moved on (the routine could not finish from here): the skipped lifter keeps
        // their turn rather than leaving a step nobody can lift.
        val restored = before ?: return false
        _state.update { s ->
            if (s == null || s.step != step) s else s.copy(queue = restored.queue, handover = restored.handover)
        }
        syncSwapTimer()
        return false
    }

    /**
     * Swaps who lifts first, for this step's remaining turns and every later step. Allowed on an
     * idle SetReady or on the routine overview, never while a set runs.
     */
    fun changeOrder(): Boolean {
        val ready = idleSetReady()
        if (ready == null && !idleOverview()) return false
        val step = ready?.let { it.exerciseIndex to it.setIndex }
        var changed = false
        var headChanged = false
        _state.update { s ->
            if (s == null || !s.isPartnered || s.headInFlight) return@update s
            changed = true
            val bothPending = s.queue.count { it in s.activeIds } == 2
            val queue = if (bothPending && (step == null || s.step == step)) s.queue.reversed() else s.queue
            headChanged = queue.firstOrNull() != s.queue.firstOrNull()
            s.copy(order = s.order.reversed(), queue = queue, handover = if (headChanged) null else s.handover)
        }
        if (step != null && headChanged) session.enterSetReady(step.first, step.second)
        return changed
    }

    /**
     * [participantId] stops taking turns. If the routine owner is left, the partner workout ends
     * and the routine continues solo; if the partner is left, they carry on alone under their own
     * profile (or unsaved, for a guest).
     */
    fun dropOut(participantId: String): Boolean {
        val current = _state.value ?: return false
        if (participantId !in current.activeIds || !current.isPartnered) return false
        if (current.activeIds - participantId == setOf(PRIMARY_ID)) {
            endPartnerWorkout()
            return true
        }
        val ready = idleSetReady()
        var queueAfter: List<String> = emptyList()
        var headChanged = false
        _state.update { s ->
            if (s == null) return@update s
            val queue = s.queue - participantId
            queueAfter = queue
            headChanged = queue.firstOrNull() != s.queue.firstOrNull()
            s.copy(
                activeIds = s.activeIds - participantId,
                queue = queue,
                handover = if (headChanged) null else s.handover,
            )
        }
        syncSwapTimer()
        if (ready != null && headChanged) {
            val step = ready.exerciseIndex to ready.setIndex
            if (queueAfter.isNotEmpty()) session.enterSetReady(step.first, step.second) else advancePastStep(step)
        }
        return true
    }

    /** Ends the partner workout; the routine continues solo for the routine owner. */
    fun endPartnerWorkout() {
        val ready = idleSetReady()
        val ended = _state.value
        val step = ready?.let { it.exerciseIndex to it.setIndex }
        val ownerStillToLift = ended == null || ended.step != step || PRIMARY_ID in ended.queue
        finish(markPartnerComplete = true)
        if (step == null) return
        if (ownerStillToLift) {
            // A SetReady showing the partner's values re-opens with the owner's routine values.
            session.enterSetReady(step.first, step.second)
        } else {
            // The owner has already lifted this step; carry on from the next one.
            advancePastStep(step)
        }
    }

    private fun takeAttributionForNextSet(): SetAttribution? {
        var attribution: SetAttribution? = null
        _state.update { s ->
            if (s == null) {
                attribution = null
                return@update null
            }
            val lifterId = s.queue.firstOrNull { it in s.activeIds } ?: s.activeOrder.firstOrNull()
            val lifter = s.participant(lifterId)
            if (lifter == null) {
                attribution = null
                return@update s
            }
            attribution = s.attributionFor(lifter)
            s.copy(headInFlight = true).withStartedValues(lifter.id)
        }
        return attribution
    }

    private fun PartnerSessionState.attributionFor(lifter: PartnerParticipant): SetAttribution {
        val profileId = lifter.profileId
        return if (profileId == null) {
            SetAttribution(
                participantId = lifter.id,
                profileId = GUEST_PROFILE_ID,
                persistence = SetPersistence.DISCARD,
                recordHeartRate = false,
                // A guest's body weight is unknown; never record the owner's in its place.
                bodyWeightKg = 0f,
            )
        } else {
            SetAttribution(
                participantId = lifter.id,
                profileId = profileId,
                persistence = SetPersistence.SAVE,
                recordHeartRate = strapOwnerId == lifter.id,
                routineSessionId = partnerRoutineSessionId.takeIf { lifter.id == PARTNER_ID },
                // The owner's turns keep the owner's session body weight.
                bodyWeightKg = partnerBodyWeightKg.takeIf { lifter.id == PARTNER_ID },
            )
        }
    }

    /** Remembers what the lifter is starting with, so their next SetReady opens with it. */
    private fun PartnerSessionState.withStartedValues(lifterId: String): PartnerSessionState {
        val ready = coordinator.routineFlowState.value as? RoutineFlowState.SetReady ?: return this
        val defaults = presentedDefaults ?: return this
        if (presentedParticipantId != lifterId ||
            defaults.exerciseIndex != ready.exerciseIndex ||
            defaults.setIndex != ready.setIndex
        ) {
            return this
        }
        val started = defaults.copy(
            weightPerCableKg = ready.adjustedWeight,
            reps = ready.adjustedReps,
            progressionKg = ready.adjustedProgressionKg,
            echoLevel = ready.echoLevel ?: defaults.echoLevel,
            eccentricLoad = ready.eccentricLoadPercent?.let(EccentricLoad::nearest) ?: defaults.eccentricLoad,
            reinitializeWarmups = false,
        )
        val settings = PartnerExerciseSettings(
            weightPerCableKg = started.weightPerCableKg.takeUnless { it == defaults.weightPerCableKg },
            reps = started.reps.takeUnless { it == defaults.reps },
            progressionKg = started.progressionKg.takeUnless { it == defaults.progressionKg },
            echoLevel = started.echoLevel.takeUnless { it == defaults.echoLevel },
            eccentricLoad = started.eccentricLoad.takeUnless { it == defaults.eccentricLoad },
        )
        val turn = PartnerTurnKey(lifterId, defaults.exerciseIndex, defaults.setIndex)
        if (lifterId == PRIMARY_ID) {
            // The owner keeps solo semantics: an edit belongs to the set it was made on only.
            return copy(turnValues = turnValues + (turn to started))
        }
        val byExercise = exerciseSettings[lifterId].orEmpty() + (defaults.exerciseIndex to settings)
        return copy(
            exerciseSettings = exerciseSettings + (lifterId to byExercise),
            turnValues = turnValues + (turn to started),
        )
    }

    private fun recordCapturedSet(attribution: SetAttribution?, step: Pair<Int, Int>) {
        _state.update { s ->
            if (s == null) return@update null
            val lifterId = attribution?.participantId ?: PRIMARY_ID
            val queue = if (s.step == step) s.queue - lifterId else s.queue
            val ownerSaved = attribution == null ||
                (lifterId == PRIMARY_ID && attribution.persistence == SetPersistence.SAVE)
            val partnerSaved = lifterId == PARTNER_ID && attribution?.persistence == SetPersistence.SAVE
            s.copy(
                queue = queue,
                headInFlight = false,
                lastLifterId = lifterId,
                lastLiftedStep = step,
                routineOwnerLifted = s.routineOwnerLifted || ownerSaved,
                partnerSavedSets = s.partnerSavedSets + if (partnerSaved) 1 else 0,
            )
        }
    }

    private class OverlayPlan(val values: PartnerSetReadyValues, val next: PartnerSessionState)

    /**
     * What SetReady at [defaults]' step shows for whoever's turn it is, and the state once it is
     * shown. Pure, so a SetReady that is never published changes nothing.
     */
    private fun planOverlay(s: PartnerSessionState, defaults: PartnerSetReadyValues): OverlayPlan? {
        val step = defaults.exerciseIndex to defaults.setIndex
        val sameStep = s.step == step && s.queue.any { it in s.activeIds }
        val queue = if (sameStep) s.queue.filter { it in s.activeIds } else s.activeOrder
        val headId = queue.firstOrNull() ?: return null
        val swapping = s.isPartnered && s.lastLifterId != null && s.lastLifterId != headId
        val handover = when {
            !swapping -> null
            s.handover?.let { it.participantId == headId && it.step == step } == true -> s.handover
            s.completedHandover == (headId to step) -> null
            s.swapMode == PartnerSwapMode.MANUAL -> PartnerHandover(headId, step, awaitingSwap = true, timerRemainingSeconds = 0)
            s.swapTimerSeconds > 0 -> PartnerHandover(headId, step, awaitingSwap = false, timerRemainingSeconds = s.swapTimerSeconds)
            else -> null
        }
        val values = s.valuesFor(headId, defaults).copy(
            // Someone else has just lifted set 0, so the new lifter runs the warm-ups too.
            reinitializeWarmups = step.second == 0 && s.lastLiftedStep == step && s.lastLifterId != headId,
        )
        val next = s.copy(
            step = step,
            queue = queue,
            headInFlight = false,
            handover = handover,
            completedHandover = if (handover == null && swapping) headId to step else s.completedHandover,
            presentedDefaults = defaults,
            presentedParticipantId = headId,
        )
        return OverlayPlan(values, next)
    }

    private fun commitOverlay(defaults: PartnerSetReadyValues) {
        _state.update { s -> s?.let { planOverlay(it, defaults)?.next ?: it } }
        if (_state.value?.handover != null) scope.launch { syncSwapTimer() }
    }

    /**
     * The routine owner keeps solo semantics: each set opens with its programmed default unless
     * the owner edited that very set. The partner's values carry forward from their last-used
     * values for the exercise, or from their history.
     */
    private fun PartnerSessionState.valuesFor(lifterId: String, defaults: PartnerSetReadyValues): PartnerSetReadyValues {
        turnValues[PartnerTurnKey(lifterId, defaults.exerciseIndex, defaults.setIndex)]?.let { return it }
        if (lifterId == PRIMARY_ID) return defaults
        val settings = exerciseSettings[lifterId]?.get(defaults.exerciseIndex)
            ?: defaults.exerciseId?.let(partnerSeeds::get)
            ?: return defaults
        return defaults.copy(
            weightPerCableKg = settings.weightPerCableKg ?: defaults.weightPerCableKg,
            reps = settings.reps ?: defaults.reps,
            progressionKg = settings.progressionKg ?: defaults.progressionKg,
            echoLevel = settings.echoLevel ?: defaults.echoLevel,
            eccentricLoad = settings.eccentricLoad ?: defaults.eccentricLoad,
        )
    }

    private suspend fun loadPartnerSeeds(routine: Routine, profileId: String): Map<String, PartnerExerciseSettings> {
        val seeds = mutableMapOf<String, PartnerExerciseSettings>()
        for (entry in routine.exercises) {
            val exerciseId = entry.exercise.id ?: continue
            if (exerciseId in seeds || entry.exercise.isBodyweight) continue
            val last = try {
                workoutRepository.getRecentCompletedSessionsForExercise(exerciseId, profileId, limit = 1).firstOrNull()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Logger.w(e) { "Partner history seed failed for $exerciseId" }
                null
            } ?: continue
            // Only a set in the same mode says anything about this entry's load.
            if (last.mode != entry.programMode.displayName) continue
            seeds[exerciseId] = PartnerExerciseSettings(
                weightPerCableKg = last.weightPerCableKg.takeIf { it.isFinite() && it >= 0f },
                progressionKg = last.progressionKg.takeIf { it.isFinite() },
                echoLevel = EchoLevel.entries.firstOrNull { it.levelValue == last.echoLevel },
                eccentricLoad = EccentricLoad.nearest(last.eccentricLoad),
            )
        }
        return seeds
    }

    private suspend fun loadBodyWeightKg(profileId: String): Float? = try {
        bodyWeightKgFor(profileId)?.takeIf { it.isFinite() && it > 0f }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Logger.w(e) { "Partner body weight lookup failed" }
        null
    }

    /**
     * Whether the routine owner already has a saved set in this run, from before the partner
     * workout began: the captured sets of this run, else the owner's saved routine sessions.
     */
    private suspend fun routineOwnerLiftedEarlier(ownerProfileId: String): Boolean {
        if (coordinator._completedRoutineSetKeys.value.isNotEmpty()) return true
        val routineSessionId = coordinator.currentRoutineSessionId ?: return false
        return try {
            workoutRepository.getSessionsForRoutineSession(ownerProfileId, routineSessionId).isNotEmpty()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Logger.w(e) { "Routine owner history lookup failed" }
            false
        }
    }

    /** SetReady with no set running or summarised: the only time turns may be re-ordered on screen. */
    private fun idleSetReady(): RoutineFlowState.SetReady? {
        val ready = coordinator.routineFlowState.value as? RoutineFlowState.SetReady ?: return null
        if (coordinator.workoutState.value !is WorkoutState.Idle) return null
        if (coordinator.workoutJob?.isActive == true) return null
        return ready
    }

    private fun idleOverview(): Boolean =
        coordinator.routineFlowState.value is RoutineFlowState.Overview &&
            coordinator.workoutState.value is WorkoutState.Idle &&
            coordinator.workoutJob?.isActive != true

    private fun advancePastStep(step: Pair<Int, Int>): Boolean {
        _state.update { s -> s?.copy(handover = null) }
        return if (session.hasNextStep(step.first, step.second)) {
            session.setReadySkip()
            true
        } else {
            session.finishRoutineFromSetReady()
        }
    }

    private fun syncSwapTimer() {
        val handover = _state.value?.handover
        if (handover == null || handover.awaitingSwap || handover.timerRemainingSeconds <= 0) {
            swapTimerJob?.cancel()
            swapTimerJob = null
            swapTimerKey = null
            return
        }
        val key = handover.participantId to handover.step
        if (swapTimerJob?.isActive == true && swapTimerKey == key) return
        swapTimerJob?.cancel()
        swapTimerKey = key
        swapTimerJob = scope.launch {
            while (true) {
                delay(1_000L)
                var finished = false
                _state.update { s ->
                    val h = s?.handover
                    if (s == null || h == null || (h.participantId to h.step) != key || h.awaitingSwap) {
                        finished = true
                        return@update s
                    }
                    val remaining = h.timerRemainingSeconds - 1
                    if (remaining <= 0) {
                        finished = true
                        s.copy(handover = null, completedHandover = key)
                    } else {
                        s.copy(handover = h.copy(timerRemainingSeconds = remaining))
                    }
                }
                if (finished) break
            }
        }
    }

    /**
     * Ends the partner workout. [routineCompleted] is true only when the routine itself has just
     * completed: its completion reads whose set was last, so that is left as it is.
     */
    private fun finish(markPartnerComplete: Boolean, routineCompleted: Boolean = false) {
        val ended = _state.getAndUpdate { null } ?: return
        if (coordinator.partnerPolicy === policy) coordinator.partnerPolicy = null
        // Solo again: the strap owner's heart-rate cool-down no longer depends on a partner set.
        if (!routineCompleted) coordinator.lastCapturedSetRecordedHeartRate = true
        swapTimerJob?.cancel()
        swapTimerJob = null
        swapTimerKey = null
        val partnerProfileId = ended.partner.profileId ?: return
        if (!markPartnerComplete || ended.partnerSavedSets == 0) return
        scope.launch {
            try {
                workoutRepository.markRoutineWorkoutComplete(
                    profileId = partnerProfileId,
                    routineSessionId = ended.partnerRoutineSessionId,
                    completedAtMs = currentTimeMillis(),
                )
                syncTriggerManager?.onWorkoutCompleted()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Logger.e(e) { "Failed to mark the partner's routine workout complete" }
            }
        }
    }

    internal companion object {
        const val PRIMARY_ID = "primary"
        const val PARTNER_ID = "partner"

        /** Never written: guest sets are discarded. Kept distinct from every real profile id. */
        const val GUEST_PROFILE_ID = "partner-guest"
        const val MAX_SWAP_TIMER_SECONDS = 600
        val SWAP_TIMER_OPTIONS_SECONDS = listOf(0, 30, 60, 90, 120)
    }
}
