package com.devil.phoenixproject.domain.model

sealed interface PartnerTurnOwner {
    data class Profile(val id: String) : PartnerTurnOwner {
        init { require(id.isNotBlank()) }
    }
    data object Guest : PartnerTurnOwner
}

sealed interface PartnerTurnLoad {
    data class Classic(val kgPerCable: Float) : PartnerTurnLoad {
        init { require(kgPerCable.isFinite() && kgPerCable >= 0) }
    }
    data class Echo(val level: Int) : PartnerTurnLoad {
        init { require(level in 0..3) }
    }
}

/** Personal calibration snapshot, not evidence that the device can restore it. */
data class PartnerTurnRom(val bottomMm: Float, val topMm: Float) {
    init { require(bottomMm.isFinite() && topMm.isFinite() && bottomMm < topMm) }
}

data class PartnerTurnParticipant(
    val owner: PartnerTurnOwner,
    val name: String,
    val exerciseId: String,
    val exerciseCursor: Int,
    val settingsRevision: Long,
    val load: PartnerTurnLoad,
    val rom: PartnerTurnRom?,
    val progressionStep: Int,
    val restMillis: Long,
) {
    init {
        require(name.isNotBlank() && exerciseId.isNotBlank())
        require(exerciseCursor >= 0 && settingsRevision >= 0 && progressionStep >= 0 && restMillis >= 0)
    }
}

data class PartnerTurnToken(val sessionId: String, val generation: Long)

data class PartnerTurnLease(
    val turnId: PartnerTurnToken,
    val participant: PartnerTurnParticipant,
    val openedAtMillis: Long,
)

enum class PartnerTurnPhase { Selecting, Review, Staging, Ready, Active, Stopping, Saving, SaveFailed, Unknown }

/** Intents only. Consume synchronously on the single coordinator; capture its token for callbacks. */
sealed interface PartnerTurnEffect {
    data class Stage(val participant: PartnerTurnParticipant) : PartnerTurnEffect
    data class Start(val lease: PartnerTurnLease) : PartnerTurnEffect
    data class Stop(val lease: PartnerTurnLease) : PartnerTurnEffect
    data class Commit(val owner: PartnerTurnOwner.Profile, val lease: PartnerTurnLease, val endedAtMillis: Long) : PartnerTurnEffect {
        init { require(owner == lease.participant.owner) }
    }
}
