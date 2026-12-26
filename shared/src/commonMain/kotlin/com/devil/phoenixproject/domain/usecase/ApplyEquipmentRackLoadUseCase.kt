package com.devil.phoenixproject.domain.usecase

import com.devil.phoenixproject.domain.model.RackItem
import com.devil.phoenixproject.domain.model.RackItemBehavior
import com.devil.phoenixproject.domain.model.RackLoadContribution
import com.devil.phoenixproject.domain.model.RackLoadAdjustment
import com.devil.phoenixproject.util.Constants

class ApplyEquipmentRackLoadUseCase {
    fun calculate(
        programmedWeightPerCableKg: Float,
        physicalCableCount: Int,
        selectedItems: List<RackItem>,
        isEchoMode: Boolean,
        validatorMinimumPerCableKg: Float = Constants.MIN_WEIGHT_KG,
        behaviorOverrides: Map<String, RackItemBehavior> = emptyMap(),
    ): RackLoadAdjustment {
        val cableCount = physicalCableCount.coerceIn(1, 2)
        val uniqueItems = selectedItems.distinctBy { it.id }
        val externalAddedLoadKg = uniqueItems.loadFor(RackItemBehavior.ADDED_RESISTANCE, behaviorOverrides)
        val counterweightKg = uniqueItems.loadFor(RackItemBehavior.COUNTERWEIGHT, behaviorOverrides)
        val loadContributions = uniqueItems.loadContributions(behaviorOverrides)
        val displayLoadKg = (
            programmedWeightPerCableKg.coerceAtLeast(0f) * cableCount +
                externalAddedLoadKg -
                counterweightKg
            ).coerceAtLeast(0f)
        val adjustedMachineWeightPerCableKg = if (isEchoMode) {
            programmedWeightPerCableKg
        } else {
            (programmedWeightPerCableKg - (counterweightKg / cableCount))
                .coerceIn(
                    // F373: clamp the lower bound below the upper one. A caller-supplied
                    // validatorMinimumPerCableKg above it would make coerceIn(min, max) have
                    // min > max and throw.
                    validatorMinimumPerCableKg.coerceIn(
                        Constants.MIN_WEIGHT_KG,
                        Constants.LEGACY_MAX_STORED_WEIGHT_PER_CABLE_KG,
                    ),
                    // Not the 100 kg command ceiling: capping here would hide an over-limit stored
                    // weight from CommandLimits.resolve, which caps the send and tells the user.
                    Constants.LEGACY_MAX_STORED_WEIGHT_PER_CABLE_KG,
                )
        }

        return RackLoadAdjustment(
            selectedItems = uniqueItems,
            externalAddedLoadKg = externalAddedLoadKg,
            counterweightKg = counterweightKg,
            displayLoadKg = displayLoadKg,
            adjustedMachineWeightPerCableKg = adjustedMachineWeightPerCableKg,
            loadContributions = loadContributions,
        )
    }

    /**
     * Resolve effective behavior: override if present, otherwise global.
     */
    private fun List<RackItem>.loadFor(
        behavior: RackItemBehavior,
        overrides: Map<String, RackItemBehavior> = emptyMap(),
    ): Float = filter { item ->
        val effectiveBehavior = overrides[item.id] ?: item.behavior
        item.enabled && effectiveBehavior == behavior
    }.sumOf { it.weightKg.toDouble() }.toFloat()

    private fun List<RackItem>.loadContributions(
        overrides: Map<String, RackItemBehavior> = emptyMap(),
    ): List<RackLoadContribution> = mapNotNull { item ->
        if (!item.enabled) return@mapNotNull null

        val effectiveBehavior = overrides[item.id] ?: item.behavior
        when (effectiveBehavior) {
            RackItemBehavior.ADDED_RESISTANCE,
            RackItemBehavior.COUNTERWEIGHT -> RackLoadContribution(
                itemId = item.id,
                itemName = item.name,
                behavior = effectiveBehavior,
                weightKg = item.weightKg,
            )

            RackItemBehavior.DISPLAY_ONLY -> null
        }
    }
}
