package com.devil.phoenixproject.domain.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class PartnerMachineCapabilityTest {
    @Test
    fun everyKnownMachineAndProgramLacksConfirmedStopAndOwnerRomRestore() {
        val modes = listOf(ProgramMode.OldSchool, ProgramMode.Pump, ProgramMode.TUT, ProgramMode.TUTBeast, ProgramMode.EccentricOnly, ProgramMode.Echo)
        for (model in listOf(PhoenixModel.VFormTrainer, PhoenixModel.TrainerPlus)) {
            for (mode in modes) {
                val decision = PartnerMachineCapability.evaluate(model, mode)
                assertEquals(PartnerMachineCapability.STOP_AND_OWNER_ROM_UNVERIFIED, decision, "$model / ${mode.displayName}")
                assertFalse(decision.supportsPartnerTurns)
            }
        }
    }

    @Test
    fun missingIdentityOrModeDoesNotFallBackToTrainerPlusOrClassic() {
        for (model in listOf(null, PhoenixModel.Unknown)) {
            val decision = PartnerMachineCapability.evaluate(model, ProgramMode.Echo)
            assertEquals(PartnerMachineCapability.UNKNOWN_MACHINE, decision)
            assertFalse(decision.supportsPartnerTurns)
        }
        val decision = PartnerMachineCapability.evaluate(PhoenixModel.TrainerPlus, null)
        assertEquals(PartnerMachineCapability.UNKNOWN_MODE, decision)
        assertFalse(decision.supportsPartnerTurns)
    }
}
