package com.devil.phoenixproject.data.ble

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class InnodigymP1ReadSessionTest {
    @Test
    fun requiresP1MaxNameServiceAndManufacturerMarker() {
        val manufacturerData = "001f00a85dc3".hexToByteArray()
        assertTrue(isInnodigymP1Max("P1 Max", true, manufacturerData))
        assertFalse(isInnodigymP1Max("P1 Plus", true, manufacturerData))
        assertFalse(isInnodigymP1Max("P1 Max", false, manufacturerData))
        assertFalse(isInnodigymP1Max("P1 Max", true, null))
        assertFalse(isInnodigymP1Max("P1 Max", true, "001e00a85dc3".hexToByteArray()))
    }

    @Test
    fun sendsOnlyTheThreeVerifiedReadsAndDecodesOriginalResponses() = runTest {
        val received = Channel<ByteArray>(Channel.UNLIMITED)
        val sent = mutableListOf<String>()
        val responses = listOf(
            "f51f0001001f00a85dc30002ee00140a0600000000000000000000000982fa",
            "f50f000902000000000000003c28fa",
            "f529000904020206060000005000500031003100830085000000000000000000000000000081f00ffa",
        )

        val snapshot = readInnodigymP1Snapshot(
            send = { request ->
                sent += request.toHexString()
                if (sent.size == 2) received.send(responses[0].hexToByteArray())
                received.send(responses[sent.lastIndex].hexToByteArray())
            },
            notifications = received,
        )

        assertEquals(listOf("f507000126d8fa", "f5080009026157fa", "f5080009041677fa"), sent)
        assertEquals(6, snapshot.info.protocolVersion)
        assertEquals("00000000000000", snapshot.status.toHexString())
        assertEquals(listOf(0x0083, 0x0085), snapshot.telemetry.repetitionFieldsRaw)
    }

    @Test
    fun corruptFrameTimesOutAndPreventsFurtherRequests() = runTest {
        val received = Channel<ByteArray>(Channel.UNLIMITED)
        val sent = mutableListOf<String>()
        assertFailsWith<IllegalStateException> {
            readInnodigymP1Snapshot(
                send = { request ->
                    sent += request.toHexString()
                    received.send("f51f0001001f00a85dc30002ee00140a0600000000000000000000000882fa".hexToByteArray())
                },
                notifications = received,
                responseTimeoutMs = 50,
            )
        }
        assertEquals(listOf("f507000126d8fa"), sent)
    }

    @Test
    fun doesNotContinueAfterAnUnknownProtocolVersion() = runTest {
        val received = Channel<ByteArray>(Channel.UNLIMITED)
        val sent = mutableListOf<String>()
        val failure = assertFailsWith<IllegalStateException> {
            readInnodigymP1Snapshot(
                send = { request ->
                    sent += request.toHexString()
                    received.send("f51f0001001f00a85dc30002ee00140a050000000000000000000000e24ffa".hexToByteArray())
                },
                notifications = received,
            )
        }
        assertEquals("Unsupported P1 Max equipment information", failure.message)
        assertEquals(listOf("f507000126d8fa"), sent)
    }
}
