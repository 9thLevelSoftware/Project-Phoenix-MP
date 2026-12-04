package com.devil.phoenixproject.presentation.preview

import com.devil.phoenixproject.domain.powerloss.PreviewScenario
import kotlin.test.*

class SimulatedSetPresenterTest {
    @Test
    fun interruptValidatedWarningBeforePublicationAndDrainAcrossReplacements() {
        val owner = SimulatedSetPresenter()
        val delayed = mutableListOf<() -> Unit>()
        repeat(3) {
            val setup = owner.frames.value!!
            assertEquals(PreviewPage.Setup, setup.page)
            assertNull(setup.rep)
            owner.advance(setup)
            owner.advance(owner.frames.value!!)
            val best = owner.frames.value!!
            assertEquals(2, best.rep?.ordinal)
            // Freeze exactly between preparing rep 3 with its text cue and committing it.
            val publishWarning = checkNotNull(owner.prepareAdvance(best))
            delayed += { assertFalse(publishWarning()) }
            delayed += { owner.advance(best); owner.select(best, PreviewScenario.SHORT_RANGE) }
            owner.select(best, PreviewScenario.POWER_LOSS)
            val successor = owner.frames.value!!
            assertNotSame(setup.run, successor.run)
            delayed.forEach { it() }
            assertSame(successor, owner.frames.value)
        }
        val retired = owner.frames.value!!
        val pending = checkNotNull(owner.prepareAdvance(retired))
        owner.dispose()
        assertFalse(pending())
        delayed.forEach { it() }
        assertNull(owner.frames.value)
        val replacement = SimulatedSetPresenter()
        val setup = replacement.frames.value!!
        replacement.advance(retired) // Trying to restore a captured frame cannot grant entry.
        assertSame(setup, replacement.frames.value)
        replacement.advance(setup)
        val first = replacement.frames.value!!
        delayed.forEach { it() }; owner.dispose()
        assertEquals(1, first.rep?.ordinal)
        assertSame(first, replacement.frames.value)
    }

    @Test
    fun onlyOnePreparedFrameCanPublishItsTextCue() {
        val owner = SimulatedSetPresenter()
        repeat(2) { owner.advance(owner.frames.value!!) }
        val before = owner.frames.value!!
        val first = owner.prepareAdvance(before)!!
        val duplicate = owner.prepareAdvance(before)!!
        assertTrue(first()); assertFalse(duplicate()); assertFalse(first())
        val warning = owner.frames.value!!
        assertEquals(true, warning.rep?.warning)
        owner.advance(warning)
        owner.advance(owner.frames.value!!)
        assertEquals(PreviewPage.Summary, owner.frames.value?.page)
        assertEquals("Power loss", owner.frames.value?.rep?.wouldStopReason)
        assertNull(owner.prepareAdvance(owner.frames.value!!))
    }
}
