package com.devil.phoenixproject.domain.model

import android.os.SystemClock

actual fun currentTimeMillis(): Long = System.currentTimeMillis()

actual fun elapsedRealtimeMillis(): Long = SystemClock.elapsedRealtime()

internal actual fun diagnosticUptimeMillis(): Long = System.nanoTime() / 1_000_000L
