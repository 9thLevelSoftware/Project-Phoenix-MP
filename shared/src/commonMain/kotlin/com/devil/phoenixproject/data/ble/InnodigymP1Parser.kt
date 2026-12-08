package com.devil.phoenixproject.data.ble

/**
 * Stateless decoder for read-only frames observed on a P1 Max (protocol version 6).
 *
 * CRC-16 parameters: poly 0xE4C5, refin/refout true, init 0xFFFF, xorout 0.
 * The right-shift implementation uses the reflected constant 0xA327. Compute the CRC
 * over the decoded frame from 0xF5 through the payload, with byte 1 restored to the
 * decoded length. The two CRC bytes are little-endian.
 */
internal object InnodigymP1Parser {
    private const val START = 0xF5
    private const val END = 0xFA
    private const val ESCAPE = 0xF0
    private const val MIN_FRAME_SIZE = 7
    private const val TRAILER_SIZE = 3

    private const val EQUIPMENT_INFO = 0x01
    private const val EQUIPMENT_DATA = 0x09
    private const val STATUS = 0x02
    private const val TELEMETRY = 0x04

    val EQUIPMENT_INFO_REQUEST: ByteArray
        get() = "f507000126d8fa".hexToByteArray()
    val EQUIPMENT_STATUS_REQUEST: ByteArray
        get() = "f5080009026157fa".hexToByteArray()
    val WORKOUT_TELEMETRY_REQUEST: ByteArray
        get() = "f5080009041677fa".hexToByteArray()

    data class EquipmentInfo(
        val equipmentTypeRaw: Int,
        val equipmentCodeRaw: Int,
        val protocolVersion: Int,
    )

    /**
     * Fields in wire order. The candidate repetition fields are interpreted as
     * big-endian words. Their byte order, channel mapping, and reset behavior still
     * need confirmation during a set, along with the load scaling.
     */
    data class WorkoutTelemetry(
        val modeRaw: Int,
        val loadFieldsRaw: List<Int>,
        val repetitionFieldsRaw: List<Int>,
    )

    /**
     * Return one complete unescaped frame, including its markers and checksum, or
     * null if it fails validation. Byte 1 is the observed wire length before
     * unescaping. Byte 2 is preserved because its meaning is unresolved.
     */
    fun decodeFrame(wire: ByteArray): ByteArray? {
        if (wire.size < MIN_FRAME_SIZE ||
            wire.u8(0) != START ||
            wire.u8(wire.lastIndex) != END ||
            wire.u8(1) != wire.size
        ) return null

        val decoded = ByteArray(wire.size)
        decoded[0] = wire[0]
        var read = 2
        var written = 2
        while (read < wire.lastIndex) {
            val byte = wire.u8(read++)
            when {
                byte == ESCAPE -> {
                    if (read == wire.lastIndex) return null
                    val suffix = wire.u8(read++)
                    if (suffix > 0x0F) return null
                    decoded[written++] = (ESCAPE or suffix).toByte()
                }
                byte > ESCAPE -> return null
                else -> decoded[written++] = byte.toByte()
            }
        }

        decoded[written++] = wire.last()
        if (written < MIN_FRAME_SIZE) return null
        decoded[1] = written.toByte()

        val checksumOffset = written - TRAILER_SIZE
        val crc = crc16(decoded, checksumOffset)
        if (decoded.u8(checksumOffset) != (crc and 0xFF) ||
            decoded.u8(checksumOffset + 1) != (crc ushr 8)
        ) return null
        return decoded.copyOf(written)
    }

    fun decodeEquipmentInfo(wire: ByteArray): EquipmentInfo? {
        val frame = decodeFrame(wire) ?: return null
        if (frame.size != 31 || frame.u8(3) != EQUIPMENT_INFO) return null

        return EquipmentInfo(
            equipmentTypeRaw = frame.u16BE(4),
            equipmentCodeRaw = frame.u16BE(8),
            protocolVersion = frame.u8(16),
        )
    }

    fun decodeEquipmentStatus(wire: ByteArray): ByteArray? {
        val frame = decodeFrame(wire) ?: return null
        if (frame.size != 15 || frame.u8(3) != EQUIPMENT_DATA || frame.u8(4) != STATUS) return null

        return frame.copyOfRange(5, frame.size - TRAILER_SIZE)
    }

    fun decodeWorkoutTelemetry(wire: ByteArray): WorkoutTelemetry? {
        val frame = decodeFrame(wire) ?: return null
        if (frame.size != 40 || frame.u8(3) != EQUIPMENT_DATA || frame.u8(4) != TELEMETRY) return null

        return WorkoutTelemetry(
            modeRaw = frame.u8(7),
            loadFieldsRaw = listOf(frame.u16BE(11), frame.u16BE(13), frame.u16BE(15), frame.u16BE(17)),
            repetitionFieldsRaw = listOf(frame.u16BE(19), frame.u16BE(21)),
        )
    }

    private fun ByteArray.u8(offset: Int): Int = this[offset].toInt() and 0xFF

    private fun ByteArray.u16BE(offset: Int): Int = (u8(offset) shl 8) or u8(offset + 1)

    private fun crc16(frame: ByteArray, endExclusive: Int): Int {
        var crc = 0xFFFF
        for (index in 0 until endExclusive) {
            crc = crc xor frame.u8(index)
            repeat(8) {
                crc = (crc ushr 1) xor (if ((crc and 1) != 0) 0xA327 else 0)
            }
        }
        return crc
    }
}
