package com.devil.phoenixproject.presentation.manager

import com.devil.phoenixproject.data.ble.HrmBleManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * How long the recovery runs after End: the 5-minute cooldown, which starts once the last set is
 * saved, plus margin for that save.
 */
internal const val RECOVERY_MS = 330_000L

/** The watch ends a recovering workout itself this long after the phone should have, if the phone is suspended. */
internal const val WATCH_RECOVERY_GRACE_MS = 30_000L

/**
 * Baseline and recovery from [hrm]. The recovery runs its 5-minute cooldown (HRR60/HRR300) and lasts
 * [RECOVERY_MS] unless the user stops the cooldown. A heart-rate gap can cancel the cooldown, but the
 * recovery, and the watch workout recording it, carries on.
 */
internal class HrmWorkoutHeartRate(private val hrm: HrmBleManager, private val scope: CoroutineScope) : WorkoutHeartRate {
    private var recovery: Job? = null

    override fun startBaseline() = hrm.startBaseline()

    override fun endBaseline() = hrm.endBaseline()

    override fun startRecovery(onEnded: () -> Unit) {
        recovery?.cancel()
        hrm.triggerCooldown()
        recovery = scope.launch {
            var timedOut = false
            try {
                timedOut = withTimeoutOrNull(RECOVERY_MS) { hrm.cooldownStoppedByUser.first() } == null
            } finally {
                // Only the deadline stops the cooldown (or drops one still waiting for its set): a cancelled
                // recovery leaves it to the new set, and a stopped one already ended.
                if (timedOut) hrm.cancelCooldown()
                onEnded()
            }
        }
    }

    override fun stopRecovery() {
        recovery?.cancel()
        recovery = null
    }
}
