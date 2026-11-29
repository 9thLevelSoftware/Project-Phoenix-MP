package com.devil.phoenixproject.domain.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PartnerTurnMachineTest {
    private val a = PartnerTurnOwner.Profile("a")
    private val b = PartnerTurnOwner.Profile("b")
    private val alice = PartnerTurnParticipant(a, "Alice", "row", 1, 9, PartnerTurnLoad.Classic(12f), PartnerTurnRom(3f, 43f), 2, 100)
    private val bob = PartnerTurnParticipant(b, "Bob", "curl", 3, 4, PartnerTurnLoad.Echo(2), PartnerTurnRom(8f, 56f), 7, 200)
    private fun machine(second: PartnerTurnParticipant = bob, auto: Boolean = true) =
        PartnerTurnMachine("session", alice, second, auto, strapOwner = a)

    private fun PartnerTurnMachine.begin(at: Long): PartnerTurnLease {
        val stage = assertIs<PartnerTurnEffect.Stage>(stage(token, verifiedSafeAndRestorable = true))
        val callback = token
        staged(callback, true)
        val press = token
        val start = assertIs<PartnerTurnEffect.Start>(start(press, at))
        assertNull(start(press, at))
        assertEquals(stage.participant, start.lease.participant)
        return start.lease
    }

    private fun PartnerTurnMachine.end(at: Long): PartnerTurnEffect.Commit? {
        val active = token
        assertIs<PartnerTurnEffect.Stop>(complete(active, at))
        assertNull(complete(active, at + 1))
        val waiting = token
        assertNull(start(waiting, at))
        val effect = stopConfirmed(waiting)
        assertNull(stopConfirmed(waiting))
        return effect
    }

    @Test fun alternatingLoadsRestAndRetriesKeepTheirOriginalOwner() {
        val m = machine()
        val first = m.begin(10)
        assertTrue(m.acceptsHeartRate(first, a, sampledAt = 10, now = 11, maxAge = 2))
        assertFalse(m.acceptsHeartRate(first, b, 10, 11, 2))
        assertFalse(m.acceptsHeartRate(first, a, 9, 11, 5))
        assertFalse(m.acceptsHeartRate(first, a, 10, 15, 2))
        val commit = m.end(20)!!
        assertEquals(a, commit.owner)
        assertEquals(first, commit.lease)
        assertEquals(120L, m.restUntil(a))
        val saving = m.token
        m.saved(saving, false)
        assertNull(m.start(m.token, 40))
        assertEquals(commit, m.retrySave(m.token))
        m.saved(saving, true)
        assertEquals(PartnerTurnPhase.Saving, m.phase)
        m.saved(m.token, true)
        val second = m.begin(45)
        assertEquals(bob, second.participant)
        assertFalse(m.acceptsHeartRate(second, a, 45, 45, 0))
        assertFalse(m.acceptsHeartRate(first, a, 45, 45, 0))
        assertEquals(b, m.end(55)!!.owner)
        m.saved(m.token, true)
        assertEquals(255L, m.restUntil(b))
        assertEquals(alice, m.selected)
        assertIs<PartnerTurnEffect.Stage>(m.stage(m.token, true))
        m.staged(m.token, true)
        assertNull(m.start(m.token, 119))
        assertTrue(m.isRested(a, 120))
        assertEquals(PartnerTurnPhase.Ready, m.phase)
        val again = assertIs<PartnerTurnEffect.Start>(m.start(m.token, 120)).lease
        assertEquals(alice, again.participant)
        assertFalse(first.turnId == again.turnId)
    }

    @Test fun manualGuestNeedsSelectionAndNeverProducesCommit() {
        val guest = bob.copy(owner = PartnerTurnOwner.Guest)
        val m = machine(guest, auto = false)
        assertNull(m.stage(m.token, true))
        m.select(m.token, guest.owner)
        assertEquals(guest, m.begin(1).participant)
        assertNull(m.end(4))
        assertEquals(PartnerTurnPhase.Selecting, m.phase)
        assertNull(m.selected)
        m.select(m.token, a)
        assertEquals(alice, m.begin(6).participant)
    }

    @Test fun interruptionAndStopTimeoutNeverTurnIntoReadiness() {
        val m = machine()
        assertNull(m.stage(m.token, false))
        assertNull(m.start(m.token, 1))
        assertIs<PartnerTurnEffect.Stage>(m.stage(m.token, true))
        val old = m.token
        m.interrupt(old)
        m.staged(old, true)
        assertNull(m.start(m.token, 2))
        m.begin(3)
        assertIs<PartnerTurnEffect.Stop>(m.complete(m.token, 4))
        val pending = m.token
        m.stopUnknown(pending)
        assertEquals(PartnerTurnPhase.Unknown, m.phase)
        assertNull(m.stopConfirmed(pending))
        assertNull(m.stage(m.token, true))
        assertNull(m.start(m.token, 1000))
    }

    @Test fun futureTurnControlsCannotRetagAnActiveLease() {
        for (first in listOf(a, b)) {
            val other = if (first == a) b else a
            val m = machine()
            m.select(m.token, first)
            val lease = m.begin(1)
            m.select(m.token, other)
            m.continueAlone(m.token, other)
            assertEquals(first, m.selected?.owner)
            assertEquals(lease, m.end(3)!!.lease)
            m.saved(m.token, true)
            assertEquals(other, m.selected?.owner)
            m.select(m.token, first) // skip the proposed turn; repeat the outgoing owner
            m.continueAlone(m.token, first)
            m.select(m.token, other)
            assertEquals(first, m.begin(300).participant.owner)
            m.end(310)
            m.saved(m.token, true)
            assertEquals(first, m.selected?.owner)
        }
    }

    @Test fun freshRevisionAndCalibrationAreRequiredAfterReview() {
        val m = machine()
        val invalid = alice.copy(rom = null, settingsRevision = 10)
        m.revise(m.token, invalid)
        assertNull(m.stage(m.token, true))
        m.revise(m.token, alice)
        assertEquals(invalid, m.selected)
        val revised = alice.copy(exerciseCursor = 2, progressionStep = 3, settingsRevision = 11)
        m.revise(m.token, revised)
        assertIs<PartnerTurnEffect.Stage>(m.stage(m.token, true))
        val firstAttempt = m.token
        m.staged(firstAttempt, false)
        m.staged(firstAttempt, true)
        assertNull(m.start(m.token, 7))
        assertEquals(revised, m.begin(8).participant)
        m.revise(m.token, alice.copy(settingsRevision = 12))
        assertEquals(revised, m.end(10)!!.lease.participant)
    }

    @Test fun activeDisconnectFencesWindowAndLateCallbacksEvenInNewSession() {
        val m = machine()
        val old = m.begin(5)
        val active = m.token
        m.interrupt(active)
        assertEquals(PartnerTurnPhase.Unknown, m.phase)
        assertFalse(m.acceptsHeartRate(old, a, 6, 6, 0))
        assertNull(m.complete(active, 8))
        val fresh = PartnerTurnMachine("fresh", alice, bob, true)
        val next = fresh.begin(5)
        fresh.interrupt(active)
        assertNull(fresh.complete(active, 8))
        assertEquals(PartnerTurnPhase.Active, fresh.phase)
        assertFalse(fresh.acceptsHeartRate(next, a, 6, 6, 0)) // unassigned strap
        assertFalse(fresh.acceptsHeartRate(old, a, 6, 6, 0))
    }

    @Test fun duplicateProfileCannotEnterSetup() {
        assertFailsWith<IllegalArgumentException> { machine(bob.copy(owner = a)) }
    }
}
