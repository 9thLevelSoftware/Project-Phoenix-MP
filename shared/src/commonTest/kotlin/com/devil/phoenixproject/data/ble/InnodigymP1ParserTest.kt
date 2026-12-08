package com.devil.phoenixproject.data.ble

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class InnodigymP1ParserTest {
    // BlueZ notifications from a physical P1 Max, radio WLT3266_R22_V227.02.23.
    private val equipmentInfo = "F5 1F 00 01 00 1F 00 A8 5D C3 00 02 EE 00 14 0A 06 " +
        "00 00 00 00 00 00 00 00 00 00 00 09 82 FA"
    private val equipmentStatus = "F5 0F 00 09 02 00 00 00 00 00 00 00 3C 28 FA"
    private val workoutTelemetry = "F5 29 00 09 04 02 02 06 06 00 00 00 50 00 50 00 31 00 31 " +
        "00 83 00 85 00 00 00 00 00 00 00 00 00 00 00 00 00 00 81 F0 0F FA"

    @Test
    fun `read requests match the captured commands`() {
        val requests = listOf(
            InnodigymP1Parser.EQUIPMENT_INFO_REQUEST to "F5 07 00 01 26 D8 FA",
            InnodigymP1Parser.EQUIPMENT_STATUS_REQUEST to "F5 08 00 09 02 61 57 FA",
            InnodigymP1Parser.WORKOUT_TELEMETRY_REQUEST to "F5 08 00 09 04 16 77 FA",
        )
        for ((actual, expected) in requests) {
            assertContentEquals(hex(expected), actual)
            assertContentEquals(actual, InnodigymP1Parser.decodeFrame(actual))
        }
    }

    @Test
    fun `decodes captured equipment info`() {
        val info = assertNotNull(InnodigymP1Parser.decodeEquipmentInfo(hex(equipmentInfo)))

        assertEquals(6, info.protocolVersion)
        assertEquals(0x001F, info.equipmentTypeRaw)
        assertEquals(0x5DC3, info.equipmentCodeRaw)
    }

    @Test
    fun `decodes captured equipment status as raw bytes`() {
        val status = assertNotNull(InnodigymP1Parser.decodeEquipmentStatus(hex(equipmentStatus)))

        assertContentEquals(ByteArray(7), status)
    }

    @Test
    fun `decodes captured workout telemetry without assigning units`() {
        val telemetry = assertNotNull(InnodigymP1Parser.decodeWorkoutTelemetry(hex(workoutTelemetry)))

        assertEquals(6, telemetry.modeRaw)
        assertEquals(listOf(0x0050, 0x0050, 0x0031, 0x0031), telemetry.loadFieldsRaw)
        assertEquals(listOf(0x0083, 0x0085), telemetry.repetitionFieldsRaw)
    }

    @Test
    fun `restores length and unescapes payload and CRC bytes`() {
        val wire = hex("F5 0B 00 01 F0 05 00 F0 09 7A FA")

        assertContentEquals(hex("F5 09 00 01 F5 00 F9 7A FA"), InnodigymP1Parser.decodeFrame(wire))
    }

    @Test
    fun `rejects an incorrect CRC`() {
        assertNull(InnodigymP1Parser.decodeFrame(hex("F5 0F 00 09 02 00 00 00 00 00 00 00 3D 28 FA")))
    }

    @Test
    fun `rejects a truncated frame`() {
        val wire = hex(workoutTelemetry)
        for (size in wire.indices) {
            assertNull(InnodigymP1Parser.decodeFrame(wire.copyOf(size)), "prefix length $size")
        }
    }

    @Test
    fun `rejects an incorrect wire length even when the decoded CRC would match`() {
        val wire = hex(workoutTelemetry)
        wire[1] = 0x28

        assertNull(InnodigymP1Parser.decodeFrame(wire))
    }

    @Test
    fun `rejects invalid escapes and unescaped reserved bytes`() {
        assertNull(InnodigymP1Parser.decodeFrame(hex("F5 08 00 01 26 D8 F0 FA")))
        assertNull(InnodigymP1Parser.decodeFrame(hex("F5 08 00 01 F0 10 D8 FA")))
        assertNull(InnodigymP1Parser.decodeFrame(hex("F5 09 00 01 F5 00 F9 7A FA")))
    }

    @Test
    fun `response decoders reject valid frames with short payloads`() {
        val validShort = hex("F5 08 00 01 00 83 53 FA")
        assertNotNull(InnodigymP1Parser.decodeFrame(validShort))
        assertNull(InnodigymP1Parser.decodeEquipmentInfo(validShort))
        assertNull(InnodigymP1Parser.decodeEquipmentStatus(InnodigymP1Parser.EQUIPMENT_STATUS_REQUEST))
        assertNull(InnodigymP1Parser.decodeWorkoutTelemetry(InnodigymP1Parser.WORKOUT_TELEMETRY_REQUEST))
    }

    @Test
    fun `response decoders reject unexpected opcodes at the expected lengths`() {
        val wrongInfo = hex(
            "F5 1F 00 03 00 1F 00 A8 5D C3 00 02 EE 00 14 0A 06 " +
                "00 00 00 00 00 00 00 00 00 00 00 A1 EA FA",
        )
        val wrongStatus = hex("F5 0F 00 09 03 00 00 00 00 00 00 00 D1 33 FA")
        val wrongTelemetry = hex(
            "F5 28 00 09 03 02 02 06 06 00 00 00 50 00 50 00 31 00 31 00 83 00 85 " +
                "00 00 00 00 00 00 00 00 00 00 00 00 00 00 D0 C8 FA",
        )
        assertEquals(31, assertNotNull(InnodigymP1Parser.decodeFrame(wrongInfo)).size)
        assertEquals(15, assertNotNull(InnodigymP1Parser.decodeFrame(wrongStatus)).size)
        assertEquals(40, assertNotNull(InnodigymP1Parser.decodeFrame(wrongTelemetry)).size)
        assertNull(InnodigymP1Parser.decodeEquipmentInfo(wrongInfo))
        assertNull(InnodigymP1Parser.decodeEquipmentStatus(wrongStatus))
        assertNull(InnodigymP1Parser.decodeWorkoutTelemetry(wrongTelemetry))
    }

    private fun hex(value: String): ByteArray =
        value.split(' ').map { it.toInt(16).toByte() }.toByteArray()
}
