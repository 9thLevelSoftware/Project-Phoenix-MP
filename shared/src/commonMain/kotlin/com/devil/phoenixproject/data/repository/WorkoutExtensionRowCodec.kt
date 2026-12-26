package com.devil.phoenixproject.data.repository

import com.devil.phoenixproject.domain.model.EccentricLoad
import com.devil.phoenixproject.domain.model.EchoLevel
import com.devil.phoenixproject.domain.model.Exercise
import com.devil.phoenixproject.domain.model.ExerciseCableIntent
import com.devil.phoenixproject.domain.model.PRType
import com.devil.phoenixproject.domain.model.RackItemBehavior
import com.devil.phoenixproject.domain.model.RepCountTiming
import com.devil.phoenixproject.domain.model.RoutineExercise
import com.devil.phoenixproject.domain.model.ScalingBasis
import com.devil.phoenixproject.domain.model.WarmupSet
import com.devil.phoenixproject.domain.powerloss.PowerLossConfig
import com.devil.phoenixproject.domain.powerloss.TargetMode
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/** Private wire shapes. Preserve the frozen editor configuration, not just catalog references. */
@Serializable
private data class StoredExercise(
    val name: String,
    val muscleGroup: String,
    val muscleGroups: String,
    val equipment: String,
    val id: String?,
    val isFavorite: Boolean,
    val isCustom: Boolean,
    val timesPerformed: Int,
    val cableIntent: ExerciseCableIntent?,
    val displayName: String,
    val mvtOverrideMs: Float?,
    val isBodyweightOverride: Boolean?,
) {
    fun restore() = Exercise(
        name = name,
        muscleGroup = muscleGroup,
        muscleGroups = muscleGroups,
        equipment = equipment,
        id = id,
        isFavorite = isFavorite,
        isCustom = isCustom,
        timesPerformed = timesPerformed,
        cableIntent = cableIntent,
        displayName = displayName,
        mvtOverrideMs = mvtOverrideMs,
        isBodyweightOverride = isBodyweightOverride,
    )

    companion object {
        fun from(row: Exercise) = StoredExercise(
            name = row.name,
            muscleGroup = row.muscleGroup,
            muscleGroups = row.muscleGroups,
            equipment = row.equipment,
            id = row.id,
            isFavorite = row.isFavorite,
            isCustom = row.isCustom,
            timesPerformed = row.timesPerformed,
            cableIntent = row.cableIntent,
            displayName = row.displayName,
            mvtOverrideMs = row.mvtOverrideMs,
            isBodyweightOverride = row.isBodyweightOverride,
        )
    }
}

@Serializable
private data class StoredPowerLossConfig(
    val targetMode: TargetMode,
    val thresholdPercent: Int,
    val maxWorkingReps: Int,
    val requireTwoConsecutive: Boolean,
    val savedNominalReps: Int?,
) {
    fun restore() = PowerLossConfig(
        targetMode = targetMode,
        thresholdPercent = thresholdPercent,
        maxWorkingReps = maxWorkingReps,
        requireTwoConsecutive = requireTwoConsecutive,
        savedNominalReps = savedNominalReps,
    )

    companion object {
        fun from(row: PowerLossConfig) = StoredPowerLossConfig(
            targetMode = row.targetMode,
            thresholdPercent = row.thresholdPercent,
            maxWorkingReps = row.maxWorkingReps,
            requireTwoConsecutive = row.requireTwoConsecutive,
            savedNominalReps = row.savedNominalReps,
        )
    }
}

@Serializable
private data class StoredRoutineExercise(
    val id: String,
    val exercise: StoredExercise,
    val orderIndex: Int,
    val setReps: List<Int?>,
    val weightPerCableKg: Float,
    val setWeightsPerCableKg: List<Float>,
    val programMode: String,
    val eccentricLoad: EccentricLoad,
    val echoLevel: EchoLevel,
    val progressionKg: Float,
    val setRestSeconds: List<Int>,
    val setEchoLevels: List<EchoLevel?>,
    val duration: Int?,
    val isAMRAP: Boolean,
    val perSetRestTime: Boolean,
    val stallDetectionEnabled: Boolean,
    val dropSetEnabled: Boolean,
    val dropSetMinWeightKg: Float?,
    val repCountTiming: RepCountTiming,
    val stopAtTop: Boolean,
    val supersetId: String?,
    val orderInSuperset: Int,
    val usePercentOfPR: Boolean,
    val weightPercentOfPR: Int,
    val prTypeForScaling: PRType,
    val setWeightsPercentOfPR: List<Int>,
    val scalingBasis: ScalingBasis?,
    val warmupSets: List<WarmupSet>,
    val defaultRackItemIds: List<String>,
    val rackBehaviorOverrides: Map<String, RackItemBehavior>,
    val durationSyncKnown: Boolean,
    val isLaunchAdjustedDuration: Boolean,
    val isLaunchAdjustedByRoutineModifier: Boolean,
    val powerLoss: StoredPowerLossConfig,
) {
    fun restore() = RoutineExercise(
        id = id,
        exercise = exercise.restore(),
        orderIndex = orderIndex,
        setReps = setReps,
        weightPerCableKg = weightPerCableKg,
        setWeightsPerCableKg = setWeightsPerCableKg,
        programMode = programModeFromSnapshotName(programMode),
        eccentricLoad = eccentricLoad,
        echoLevel = echoLevel,
        progressionKg = progressionKg,
        setRestSeconds = setRestSeconds,
        setEchoLevels = setEchoLevels,
        duration = duration,
        isAMRAP = isAMRAP,
        perSetRestTime = perSetRestTime,
        stallDetectionEnabled = stallDetectionEnabled,
        dropSetEnabled = dropSetEnabled,
        dropSetMinWeightKg = dropSetMinWeightKg,
        repCountTiming = repCountTiming,
        stopAtTop = stopAtTop,
        supersetId = supersetId,
        orderInSuperset = orderInSuperset,
        usePercentOfPR = usePercentOfPR,
        weightPercentOfPR = weightPercentOfPR,
        prTypeForScaling = prTypeForScaling,
        setWeightsPercentOfPR = setWeightsPercentOfPR,
        scalingBasis = scalingBasis,
        warmupSets = warmupSets,
        defaultRackItemIds = defaultRackItemIds,
        rackBehaviorOverrides = rackBehaviorOverrides,
        durationSyncKnown = durationSyncKnown,
        isLaunchAdjustedDuration = isLaunchAdjustedDuration,
        isLaunchAdjustedByRoutineModifier = isLaunchAdjustedByRoutineModifier,
        powerLoss = powerLoss.restore(),
    )

    companion object {
        fun from(row: RoutineExercise) = StoredRoutineExercise(
            id = row.id,
            exercise = StoredExercise.from(row.exercise),
            orderIndex = row.orderIndex,
            setReps = row.setReps,
            weightPerCableKg = row.weightPerCableKg,
            setWeightsPerCableKg = row.setWeightsPerCableKg,
            programMode = row.programMode.toSnapshotName(),
            eccentricLoad = row.eccentricLoad,
            echoLevel = row.echoLevel,
            progressionKg = row.progressionKg,
            setRestSeconds = row.setRestSeconds,
            setEchoLevels = row.setEchoLevels,
            duration = row.duration,
            isAMRAP = row.isAMRAP,
            perSetRestTime = row.perSetRestTime,
            stallDetectionEnabled = row.stallDetectionEnabled,
            dropSetEnabled = row.dropSetEnabled,
            dropSetMinWeightKg = row.dropSetMinWeightKg,
            repCountTiming = row.repCountTiming,
            stopAtTop = row.stopAtTop,
            supersetId = row.supersetId,
            orderInSuperset = row.orderInSuperset,
            usePercentOfPR = row.usePercentOfPR,
            weightPercentOfPR = row.weightPercentOfPR,
            prTypeForScaling = row.prTypeForScaling,
            setWeightsPercentOfPR = row.setWeightsPercentOfPR,
            scalingBasis = row.scalingBasis,
            warmupSets = row.warmupSets,
            defaultRackItemIds = row.defaultRackItemIds,
            rackBehaviorOverrides = row.rackBehaviorOverrides,
            durationSyncKnown = row.durationSyncKnown,
            isLaunchAdjustedDuration = row.isLaunchAdjustedDuration,
            isLaunchAdjustedByRoutineModifier = row.isLaunchAdjustedByRoutineModifier,
            powerLoss = StoredPowerLossConfig.from(row.powerLoss),
        )
    }
}

internal object ExtensionRowCodec : KSerializer<RoutineExercise> {
    private val wire = StoredRoutineExercise.serializer()
    override val descriptor = wire.descriptor
    override fun serialize(encoder: Encoder, value: RoutineExercise) = wire.serialize(encoder, StoredRoutineExercise.from(value))
    override fun deserialize(decoder: Decoder) = wire.deserialize(decoder).restore()
}
