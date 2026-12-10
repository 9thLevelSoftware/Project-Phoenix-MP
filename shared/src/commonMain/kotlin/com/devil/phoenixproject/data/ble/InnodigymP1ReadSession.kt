package com.devil.phoenixproject.data.ble

import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.withTimeoutOrNull

private const val P1_MAX_EQUIPMENT_TYPE = 0x001F
private const val OBSERVED_PROTOCOL_VERSION = 6

internal fun isInnodigymP1Max(
    name: String?,
    advertisesVendorService: Boolean,
    manufacturerData: ByteArray?,
): Boolean = name.equals("P1 Max", ignoreCase = true) &&
    advertisesVendorService &&
    manufacturerData?.size == 6 &&
    manufacturerData[0] == 0.toByte() &&
    manufacturerData[1] == P1_MAX_EQUIPMENT_TYPE.toByte()

internal data class InnodigymP1Snapshot(
    val info: InnodigymP1Parser.EquipmentInfo,
    val status: ByteArray,
    val telemetry: InnodigymP1Parser.WorkoutTelemetry,
)

/** The input channel must already be subscribed before executing the first request. */
internal suspend fun readInnodigymP1Snapshot(
    send: suspend (ByteArray) -> Unit,
    notifications: ReceiveChannel<ByteArray>,
    responseTimeoutMs: Long = 5_000,
): InnodigymP1Snapshot {
    suspend fun <T : Any> request(command: ByteArray, decode: (ByteArray) -> T?): T {
        val response = withTimeoutOrNull(responseTimeoutMs) {
            send(command)
            notifications.receiveDecoded(decode)
        }
        return checkNotNull(response) { "No valid P1 Max response" }
    }

    val info = request(InnodigymP1Parser.EQUIPMENT_INFO_REQUEST, InnodigymP1Parser::decodeEquipmentInfo)
    check(info.equipmentTypeRaw == P1_MAX_EQUIPMENT_TYPE && info.protocolVersion == OBSERVED_PROTOCOL_VERSION) {
        "Unsupported P1 Max equipment information"
    }
    val status = request(InnodigymP1Parser.EQUIPMENT_STATUS_REQUEST, InnodigymP1Parser::decodeEquipmentStatus)
    val telemetry = request(InnodigymP1Parser.WORKOUT_TELEMETRY_REQUEST, InnodigymP1Parser::decodeWorkoutTelemetry)
    return InnodigymP1Snapshot(info, status, telemetry)
}

private suspend fun <T : Any> ReceiveChannel<ByteArray>.receiveDecoded(decode: (ByteArray) -> T?): T? {
    for (bytes in this) decode(bytes)?.let { return it }
    return null
}
