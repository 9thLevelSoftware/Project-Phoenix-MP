package com.devil.phoenixproject.domain.model

/**
 * Static partner-handoff compatibility, not live machine readiness or permission to start.
 * No current transport/mode combination satisfies both requirements:
 *
 * - KableBleRepository.stopWorkout returns the RESET write result after a delay. Neither
 *   that delay nor PhantomBleRepository.stopWorkout setting HandleState.Released is a
 *   device observation that resistance is off for the requested stop.
 * - ProtocolParser reads ROM boundaries in rep notifications. RepCounterFromMachine seeds
 *   local display state from those values; it does not restore them to the machine.
 *   BlePacketFactory.createProgramParams and createEchoControl encode no personal range,
 *   and Phantom emits fixed ranges rather than restoring an owner's calibration.
 *
 * Keep partner Start locked until the actual transport and firmware can demonstrate both
 * operations, including distinct ranges through A → B → A. Solo support is independent.
 */
enum class PartnerMachineCapability {
    UNKNOWN_MACHINE,
    UNKNOWN_MODE,
    STOP_AND_OWNER_ROM_UNVERIFIED,
    ;

    val supportsPartnerTurns: Boolean get() = false

    companion object {
        fun evaluate(model: PhoenixModel?, mode: ProgramMode?): PartnerMachineCapability = when {
            model == null || model == PhoenixModel.Unknown -> UNKNOWN_MACHINE
            mode == null -> UNKNOWN_MODE
            else -> STOP_AND_OWNER_ROM_UNVERIFIED
        }
    }
}
