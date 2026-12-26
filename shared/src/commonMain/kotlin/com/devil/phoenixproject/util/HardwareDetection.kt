package com.devil.phoenixproject.util

import com.devil.phoenixproject.domain.model.PhoenixModel

/**
 * Trainer hardware detection from the advertised device name.
 *
 * **The name does not reliably identify the model.** A confirmed Trainer+ advertises a `Vee_*`
 * name and is reported here as a V-Form. Do not use the result to raise a limit or enable a
 * feature.
 *
 * Since KD-9 the detected model is the sole input to [CommandLimits.maxWeightPerCableKg]. That
 * is safe only because every model, including `Unknown`, has the same 100 kg/cable ceiling, so
 * a wrong guess cannot widen what may be commanded. Also:
 * - `Unknown` **fails closed** to the lowest known ceiling (100 kg/cable), so a name we do not
 *   recognise can never widen what may be commanded.
 * - The scan filter only admits `Vee_*` and `VIT*` names, so a connected device almost always
 *   resolves to one of the two models; `Unknown` is mostly the disconnected/teardown case.
 * - Firmware caps force and per-rep progression regardless (A-001/A-011); this bound is
 *   defense in depth, not the only thing standing between the user and an overload.
 *
 * The trainer's own VERSION characteristic (`74e994ac-0e80-4c02-9cd0-76cb31d3959b`) carries a
 * hardware codename and its maximum force; see
 * [com.devil.phoenixproject.data.ble.parseTrainerVersionInfo]. It is only logged today. Once
 * the codename of each model is known, it should replace this heuristic.
 */
object HardwareDetection {

    /**
     * Detect the model from the advertised device name.
     * - `Vee_` prefix -> V-Form Trainer (100 kg/cable)
     * - `VIT` prefix  -> Trainer+ (100 kg/cable)
     * - anything else -> [PhoenixModel.Unknown], which fails closed to 100 kg/cable.
     */
    fun detectModel(deviceName: String): PhoenixModel = when {
        deviceName.startsWith("Vee_", ignoreCase = true) -> PhoenixModel.VFormTrainer
        deviceName.startsWith("VIT", ignoreCase = true) -> PhoenixModel.TrainerPlus
        else -> PhoenixModel.Unknown
    }

    // getCapabilities()/HardwareCapabilities were deleted here: they returned a flat
    // maxResistanceKg = 200f for every device, had no callers, and became a second and
    // contradictory limit source once CommandLimits owned the per-cable ceiling.
}
