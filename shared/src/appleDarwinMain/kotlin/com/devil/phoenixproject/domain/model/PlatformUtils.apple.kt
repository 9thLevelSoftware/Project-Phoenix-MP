package com.devil.phoenixproject.domain.model

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.UnsafeNumber
import kotlinx.cinterop.convert
import platform.Foundation.NSDate
import platform.Foundation.timeIntervalSince1970
import platform.posix.CLOCK_MONOTONIC_RAW
import platform.posix.CLOCK_UPTIME_RAW
import platform.posix.clock_gettime_nsec_np

actual fun currentTimeMillis(): Long = (NSDate().timeIntervalSince1970 * 1000).toLong()

/**
 * Milliseconds from Darwin `CLOCK_MONOTONIC_RAW`, which follows `mach_continuous_time`
 * and keeps counting through sleep. `NSProcessInfo.systemUptime` stops while the
 * device is asleep, so rest armed on that clock under-counted on a locked phone.
 *
 * Darwin clock ids are not Linux ones. Apple Libc `gen/clock_gettime.c` reads
 * `CLOCK_MONOTONIC_RAW` from `mach_continuous_time()` (counts while asleep) and
 * `CLOCK_UPTIME_RAW` from `mach_absolute_time()` (stops while asleep).
 */
@OptIn(ExperimentalForeignApi::class, UnsafeNumber::class)
actual fun elapsedRealtimeMillis(): Long =
    (clock_gettime_nsec_np(CLOCK_MONOTONIC_RAW.convert()) / 1_000_000uL).toLong()

@OptIn(ExperimentalForeignApi::class, UnsafeNumber::class)
internal actual fun diagnosticUptimeMillis(): Long =
    (clock_gettime_nsec_np(CLOCK_UPTIME_RAW.convert()) / 1_000_000uL).toLong()
