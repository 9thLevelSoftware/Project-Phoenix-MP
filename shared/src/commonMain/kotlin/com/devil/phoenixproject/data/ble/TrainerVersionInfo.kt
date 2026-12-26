package com.devil.phoenixproject.data.ble

/**
 * What the trainer reports about itself in the VERSION characteristic
 * (`74e994ac-0e80-4c02-9cd0-76cb31d3959b`). Layout confirmed from the official app v2.3.4.
 *
 * Diagnostic only: nothing here bounds a command.
 */
data class TrainerVersionInfo(
    val hardware: String,
    val firmware: String,
    val maxForceKg: Float,
    /** Meaning unknown. Null when the payload is too short to carry it. */
    val ti: String?,
    /** Firmware feature bits. Null when the payload is too short to carry them. */
    val features: ULong?,
) {
    fun toLogDetails(): String = buildString {
        append("hardware=").append(hardware.ifEmpty { "?" })
        append("; firmware=").append(firmware.ifEmpty { "?" })
        append("; maxForce=").append(maxForceKg)
        append("; ti=").append(ti?.ifEmpty { "?" } ?: "absent")
        append("; features=").append(features?.let { "0x" + it.toString(16).padStart(16, '0') } ?: "absent")
    }
}

private const val TEXT_FIELD_BYTES = 30
private const val FIRMWARE_OFFSET = 30
private const val MAX_FORCE_OFFSET = 60
private const val TI_OFFSET = 64
private const val FEATURES_OFFSET = 94
private const val REQUIRED_BYTES = 64
private const val FULL_BYTES = 102

/** Returns null when [data] is too short to hold the hardware, firmware and maximum force. */
fun parseTrainerVersionInfo(data: ByteArray): TrainerVersionInfo? {
    if (data.size < REQUIRED_BYTES) return null
    return TrainerVersionInfo(
        hardware = readText(data, 0),
        firmware = readText(data, FIRMWARE_OFFSET),
        maxForceKg = getFloatLE(data, MAX_FORCE_OFFSET),
        ti = if (data.size >= FEATURES_OFFSET) readText(data, TI_OFFSET) else null,
        features = if (data.size >= FULL_BYTES) readUInt64LE(data, FEATURES_OFFSET) else null,
    )
}

/** NUL-terminated ASCII in a fixed-width field. Unprintable bytes become '?' so logs stay readable. */
private fun readText(data: ByteArray, offset: Int): String = data
    .slice(offset until offset + TEXT_FIELD_BYTES)
    .takeWhile { it != 0.toByte() }
    .map { byte -> byte.toInt().toChar().takeIf { byte in 0x20..0x7E } ?: '?' }
    .joinToString("")
    .trim()

private fun readUInt64LE(data: ByteArray, offset: Int): ULong = (0 until 8).fold(0uL) { acc, i ->
    acc or ((data[offset + i].toInt() and 0xFF).toULong() shl (8 * i))
}
