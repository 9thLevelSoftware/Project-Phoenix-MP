package com.devil.phoenixproject.presentation.manager

import com.devil.phoenixproject.data.preferences.RoutineEffortMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RoutineEffortRunSnapshotTest {
    @Test fun snapshotIsImmutableUntilRunChangesAndRecoveryRestoresIt() {
        val state = RoutineEffortRunSnapshot()
        state.start("owner", "run", RoutineEffortMode.AT_END)
        state.start("owner", "run", RoutineEffortMode.AFTER_EACH_SET)
        assertTrue(state.suppressLiveRpe("owner", "run", false, false))
        assertFalse(state.suppressLiveRpe("other", "run", false, false))
        assertFalse(state.suppressLiveRpe("owner", "run", true, false))
        assertFalse(state.suppressLiveRpe("owner", "run", false, true))
        state.start("owner", "next", RoutineEffortMode.AFTER_EACH_SET)
        assertFalse(state.suppressLiveRpe("owner", "next", false, false))
        state.restore("owner", "run", "AT_END")
        assertEquals("AT_END", state.modeFor("owner", "run"))
        assertTrue(state.suppressLiveRpe("owner", "run", false, false))
        state.restore("owner", "old", "unknown")
        assertEquals("AFTER_EACH_SET", state.modeFor("owner", "old"))
    }
}
