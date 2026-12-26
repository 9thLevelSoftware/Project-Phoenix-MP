package com.devil.phoenixproject.data.ble

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class TrainerVersionInfoTest {

    private fun payload(size: Int = 102): ByteArray = ByteArray(102).also { bytes ->
        "leo".encodeToByteArray().copyInto(bytes, 0)
        "1.2.3".encodeToByteArray().copyInto(bytes, 30)
        val force = 100f.toRawBits()
        for (i in 0 until 4) bytes[60 + i] = (force ushr (8 * i)).toByte()
        "abc".encodeToByteArray().copyInto(bytes, 64)
        // Little-endian feature bits 0x0000000003000001
        bytes[94] = 0x01
        bytes[97] = 0x03
    }.copyOf(size)

    @Test
    fun fullPayloadIsParsedAtTheOfficialOffsets() {
        val info = assertNotNull(parseTrainerVersionInfo(payload()))

        assertEquals(TrainerVersionInfo("leo", "1.2.3", 100f, "abc", 0x03000001uL), info)
        assertEquals(
            "hardware=leo; firmware=1.2.3; maxForce=100.0; ti=abc; features=0x0000000003000001",
            info.toLogDetails(),
        )
    }

    @Test
    fun highFeatureBitsSurviveWithoutSignLoss() {
        val bytes = payload().also { it[101] = 0x80.toByte() }

        assertEquals(0x8000000003000001uL, parseTrainerVersionInfo(bytes)?.features)
    }

    @Test
    fun olderShortPayloadStillReportsMaximumForce() {
        val info = assertNotNull(parseTrainerVersionInfo(payload(size = 64)))

        assertEquals(100f, info.maxForceKg)
        assertNull(info.ti)
        assertNull(info.features)
    }

    @Test
    fun payloadWithoutMaximumForceIsRejected() {
        assertNull(parseTrainerVersionInfo(byteArrayOf()))
        assertNull(parseTrainerVersionInfo(payload(size = 63)))
    }

    @Test
    fun unprintableTextIsReplaced() {
        val bytes = payload().also { it[1] = 0x07 }

        assertEquals("l?o", parseTrainerVersionInfo(bytes)?.hardware)
    }
}
