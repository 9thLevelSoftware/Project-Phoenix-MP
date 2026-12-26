package com.devil.phoenixproject.presentation.manager

import com.devil.phoenixproject.domain.model.ProgramMode
import com.devil.phoenixproject.domain.model.WorkoutParameters
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OldSchoolFastLoadAdmissionTest {
    private fun parameters(weight: Float = 32f) = WorkoutParameters(
        programMode = ProgramMode.OldSchool,
        reps = 8,
        weightPerCableKg = weight,
        isJustLift = true,
    )

    @Test
    fun reviewWinsAndRejectsHandleUntilExplicitConfirmation() {
        val admission = OldSchoolFastLoadAdmission()
        val review = assertNotNull(admission.arm(parameters()))
        assertNull(admission.claimHandleStart(parameters()))
        assertEquals(review.token, admission.confirm(review.token, review.parameters, review.connectionGeneration))
        assertNull(admission.review.value)
        assertTrue(admission.isFastLoad(review.token, review.parameters))
        assertFalse(admission.isFastLoad(review.token, parameters(weight = 41f)))
        admission.finish(review.token)
        assertFalse(admission.isFastLoad(review.token, review.parameters))
    }

    @Test
    fun handleWinsAndReviewCannotArmUntilStartFinishes() {
        val admission = OldSchoolFastLoadAdmission()
        val start = assertNotNull(admission.claimHandleStart(parameters()))
        assertNull(admission.arm(parameters()))
        admission.finish(start)
        assertNotNull(admission.arm(parameters()))
    }

    @Test
    fun staleOrEditedReviewCannotBeConfirmed() {
        val admission = OldSchoolFastLoadAdmission()
        val review = assertNotNull(admission.arm(parameters()))
        assertNull(admission.confirm(review.token + 1, review.parameters, review.connectionGeneration))
        assertNull(admission.confirm(review.token, parameters(weight = 40f), review.connectionGeneration))
        admission.cancelReview(review.token)
        assertNull(admission.confirm(review.token, review.parameters, review.connectionGeneration))
    }

    @Test
    fun connectionGenerationChangeInvalidatesReviewBeforeReconnect() {
        val admission = OldSchoolFastLoadAdmission()
        admission.updateConnectionGeneration(10)
        val review = assertNotNull(admission.arm(parameters()))
        admission.updateConnectionGeneration(11)
        assertNull(admission.review.value)
        assertNull(admission.confirm(review.token, review.parameters, 11))
    }

    @Test
    fun admittedFastStartIsFencedWhenConnectionChangesBeforeWrite() {
        val admission = OldSchoolFastLoadAdmission()
        admission.updateConnectionGeneration(10)
        val review = assertNotNull(admission.arm(parameters()))
        val token = assertNotNull(admission.confirm(review.token, review.parameters, 10))
        assertTrue(admission.isFastLoad(token, review.parameters))
        // Disconnect/reconnect to another trainer between confirmation and the frame write.
        admission.updateConnectionGeneration(11)
        assertFalse(admission.isFastLoad(token, review.parameters))
        assertTrue(admission.isRevoked(token))
        // The reservation is still released so a later set can be reviewed again.
        admission.finish(token)
        assertNotNull(admission.arm(parameters()))
    }

    @Test
    fun admittedFastStartStaysFencedAfterGenerationReturnsToOriginal() {
        val admission = OldSchoolFastLoadAdmission()
        admission.updateConnectionGeneration(10)
        val review = assertNotNull(admission.arm(parameters()))
        val token = assertNotNull(admission.confirm(review.token, review.parameters, 10))
        admission.updateConnectionGeneration(11)
        admission.updateConnectionGeneration(10)
        assertFalse(admission.isFastLoad(token, review.parameters))
        assertTrue(admission.isRevoked(token))
        admission.finish(token)
    }

    @Test
    fun lateCleanupCannotReleaseASuccessorReservation() {
        val admission = OldSchoolFastLoadAdmission()
        val first = assertNotNull(admission.claimHandleStart(parameters()))
        admission.finish(first)
        val second = assertNotNull(admission.claimHandleStart(parameters()))
        admission.finish(first)
        assertNull(admission.arm(parameters()))
        admission.finish(second)
        assertNotNull(admission.arm(parameters()))
    }
}
