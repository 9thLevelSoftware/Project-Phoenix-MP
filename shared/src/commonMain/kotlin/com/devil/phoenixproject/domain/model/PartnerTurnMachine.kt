package com.devil.phoenixproject.domain.model

/**
 * In-memory, single-writer turn reducer. No timers, BLE, recovery or repository access.
 * Supply a new unique sessionId per session and timestamps from one monotonic millisecond clock.
 * The coordinator must serialize inputs and effect dispatch; never relabel a late event with the
 * current token. Staging requires fresh independent machine/owner evidence for this selection.
 */
class PartnerTurnMachine(
    sessionId: String,
    first: PartnerTurnParticipant,
    second: PartnerTurnParticipant,
    private val auto: Boolean,
    private val strapOwner: PartnerTurnOwner? = null,
) {
    private val roster = mutableMapOf(first.owner to first, second.owner to second)
    private val deadlines = mutableMapOf<PartnerTurnOwner, Long>()
    private var lease: PartnerTurnLease? = null
    private var commit: PartnerTurnEffect.Commit? = null
    private var endedAt = 0L

    init {
        require(sessionId.isNotBlank() && first.owner != second.owner)
        require(strapOwner == null || strapOwner in roster)
    }

    var token = PartnerTurnToken(sessionId, 0)
        private set
    var selected = first.takeIf { auto }
        private set
    var phase = if (auto) PartnerTurnPhase.Review else PartnerTurnPhase.Selecting
        private set

    private fun move(next: PartnerTurnPhase) {
        token = token.copy(generation = token.generation + 1)
        phase = next
    }

    private fun canSelect(t: PartnerTurnToken) = t == token &&
        (phase == PartnerTurnPhase.Selecting || phase == PartnerTurnPhase.Review)

    /** Manual selection, skipping the proposed owner, or repeating an owner never starts a set. */
    fun select(t: PartnerTurnToken, owner: PartnerTurnOwner) {
        if (!canSelect(t)) return
        selected = roster[owner] ?: return
        move(PartnerTurnPhase.Review)
    }

    fun continueAlone(t: PartnerTurnToken, owner: PartnerTurnOwner) {
        if (!canSelect(t) || owner !in roster) return
        roster.keys.retainAll(setOf(owner))
        select(t, owner)
    }

    fun revise(t: PartnerTurnToken, participant: PartnerTurnParticipant) {
        if (!canSelect(t)) return
        val old = roster[participant.owner] ?: return
        if (participant.settingsRevision <= old.settingsRevision) return
        roster[participant.owner] = participant
        if (selected?.owner == participant.owner) selected = participant
        move(phase)
    }

    fun stage(t: PartnerTurnToken, verifiedSafeAndRestorable: Boolean = false): PartnerTurnEffect.Stage? {
        val participant = selected ?: return null
        if (t != token || phase != PartnerTurnPhase.Review || !verifiedSafeAndRestorable || participant.rom == null) return null
        move(PartnerTurnPhase.Staging)
        return PartnerTurnEffect.Stage(participant)
    }

    fun staged(t: PartnerTurnToken, success: Boolean) {
        if (t == token && phase == PartnerTurnPhase.Staging) move(if (success) PartnerTurnPhase.Ready else PartnerTurnPhase.Review)
    }

    fun restUntil(owner: PartnerTurnOwner): Long? = deadlines[owner]
    fun isRested(owner: PartnerTurnOwner, now: Long): Boolean = owner in roster && now >= (deadlines[owner] ?: 0)

    fun start(t: PartnerTurnToken, now: Long): PartnerTurnEffect.Start? {
        val participant = selected ?: return null
        if (t != token || phase != PartnerTurnPhase.Ready || !isRested(participant.owner, now)) return null
        move(PartnerTurnPhase.Active)
        val active = PartnerTurnLease(token, participant, now)
        lease = active
        return PartnerTurnEffect.Start(active)
    }

    fun acceptsHeartRate(window: PartnerTurnLease, owner: PartnerTurnOwner, sampledAt: Long, now: Long, maxAge: Long): Boolean =
        phase == PartnerTurnPhase.Active && window == lease && owner == strapOwner && owner == window.participant.owner &&
            sampledAt >= window.openedAtMillis && sampledAt <= now && now - sampledAt <= maxAge

    fun complete(t: PartnerTurnToken, at: Long): PartnerTurnEffect.Stop? {
        val active = lease ?: return null
        if (t != token || phase != PartnerTurnPhase.Active || at < active.openedAtMillis) return null
        endedAt = at
        val rest = active.participant.restMillis
        deadlines[active.participant.owner] = at + rest.coerceAtMost(Long.MAX_VALUE - at)
        move(PartnerTurnPhase.Stopping)
        return PartnerTurnEffect.Stop(active)
    }

    /** Call ONLY on separately observed safe state, never on success of the stop command write. */
    fun stopConfirmed(t: PartnerTurnToken): PartnerTurnEffect.Commit? {
        if (t != token || phase != PartnerTurnPhase.Stopping) return null
        val sealed = checkNotNull(lease)
        lease = null
        return when (val owner = sealed.participant.owner) {
            PartnerTurnOwner.Guest -> { advance(); null }
            is PartnerTurnOwner.Profile -> PartnerTurnEffect.Commit(owner, sealed, endedAt).also {
                commit = it
                move(PartnerTurnPhase.Saving)
            }
        }
    }

    fun stopUnknown(t: PartnerTurnToken) {
        if (t == token && phase == PartnerTurnPhase.Stopping) move(PartnerTurnPhase.Unknown)
    }

    fun saved(t: PartnerTurnToken, success: Boolean) {
        if (t != token || phase != PartnerTurnPhase.Saving) return
        if (success) { commit = null; advance() } else move(PartnerTurnPhase.SaveFailed)
    }

    fun retrySave(t: PartnerTurnToken): PartnerTurnEffect.Commit? {
        if (t != token || phase != PartnerTurnPhase.SaveFailed) return null
        move(PartnerTurnPhase.Saving)
        return checkNotNull(commit)
    }

    private fun advance() {
        selected = if (auto) roster.values.firstOrNull { it.owner != selected?.owner } ?: roster.values.first() else null
        move(if (auto) PartnerTurnPhase.Review else PartnerTurnPhase.Selecting)
    }

    /** Disconnect/background/start uncertainty. A possibly loaded machine is never unlocked here. */
    fun interrupt(t: PartnerTurnToken) {
        if (t != token) return
        when (phase) {
            PartnerTurnPhase.Active, PartnerTurnPhase.Stopping -> move(PartnerTurnPhase.Unknown)
            PartnerTurnPhase.Review, PartnerTurnPhase.Staging, PartnerTurnPhase.Ready -> move(PartnerTurnPhase.Review)
            PartnerTurnPhase.Selecting -> move(PartnerTurnPhase.Selecting)
            PartnerTurnPhase.Saving, PartnerTurnPhase.SaveFailed, PartnerTurnPhase.Unknown -> Unit
        }
    }
}
