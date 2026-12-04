package com.devil.phoenixproject.presentation.components

import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.devil.phoenixproject.data.ble.ContactReportState
import com.devil.phoenixproject.data.ble.HrmBleManager
import com.devil.phoenixproject.data.ble.HrmCapabilityState
import com.devil.phoenixproject.domain.model.ConnectionState
import com.devil.phoenixproject.presentation.util.isCompactAccessibilityLayout
import com.devil.phoenixproject.ui.theme.AccessibilityTheme
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import projectphoenix.shared.generated.resources.Res
import projectphoenix.shared.generated.resources.action_stop
import projectphoenix.shared.generated.resources.disconnect
import projectphoenix.shared.generated.resources.hrm_action_connect
import projectphoenix.shared.generated.resources.hrm_address_label
import projectphoenix.shared.generated.resources.hrm_auto_reconnect
import projectphoenix.shared.generated.resources.hrm_battery_label
import projectphoenix.shared.generated.resources.hrm_battery_unavailable
import projectphoenix.shared.generated.resources.hrm_chest_strap_tip
import projectphoenix.shared.generated.resources.hrm_connecting_sensor
import projectphoenix.shared.generated.resources.hrm_currently_state
import projectphoenix.shared.generated.resources.hrm_device_label
import projectphoenix.shared.generated.resources.hrm_dynamic_acc
import projectphoenix.shared.generated.resources.hrm_forget
import projectphoenix.shared.generated.resources.hrm_garmin_tip
import projectphoenix.shared.generated.resources.hrm_hrv_unavailable
import projectphoenix.shared.generated.resources.hrm_intro
import projectphoenix.shared.generated.resources.hrm_live_hr_bpm
import projectphoenix.shared.generated.resources.hrm_live_hr_not_standard
import projectphoenix.shared.generated.resources.hrm_live_hr_sensor_error
import projectphoenix.shared.generated.resources.hrm_live_hr_subscribing
import projectphoenix.shared.generated.resources.hrm_live_hr_unavailable_dash
import projectphoenix.shared.generated.resources.hrm_live_hr_unknown
import projectphoenix.shared.generated.resources.hrm_live_hr_waiting
import projectphoenix.shared.generated.resources.hrm_mg_value
import projectphoenix.shared.generated.resources.hrm_pitch
import projectphoenix.shared.generated.resources.hrm_raw_ecg_description
import projectphoenix.shared.generated.resources.hrm_remember_future_sessions
import projectphoenix.shared.generated.resources.hrm_remembered_sensor
import projectphoenix.shared.generated.resources.hrm_reset_tare
import projectphoenix.shared.generated.resources.hrm_roll
import projectphoenix.shared.generated.resources.hrm_rr_hrv_available
import projectphoenix.shared.generated.resources.hrm_save_raw_ecg
import projectphoenix.shared.generated.resources.hrm_scan_for_sensors
import projectphoenix.shared.generated.resources.hrm_scan_other
import projectphoenix.shared.generated.resources.hrm_scanning_nearby
import projectphoenix.shared.generated.resources.hrm_sensor_name_default
import projectphoenix.shared.generated.resources.hrm_skin_contact_detected
import projectphoenix.shared.generated.resources.hrm_skin_contact_not_detected
import projectphoenix.shared.generated.resources.hrm_skin_contact_not_reported
import projectphoenix.shared.generated.resources.hrm_state_off
import projectphoenix.shared.generated.resources.hrm_state_on
import projectphoenix.shared.generated.resources.hrm_status_connected
import projectphoenix.shared.generated.resources.hrm_status_connecting
import projectphoenix.shared.generated.resources.hrm_status_connection_error
import projectphoenix.shared.generated.resources.hrm_status_disconnected
import projectphoenix.shared.generated.resources.hrm_status_scanning
import projectphoenix.shared.generated.resources.hrm_tare_posture
import projectphoenix.shared.generated.resources.hrm_torso_biomechanics_title
import projectphoenix.shared.generated.resources.reconnect
import kotlin.math.roundToInt

/**
 * Capability-gated heart rate sensor settings card (SD2/SD6).
 *
 * Gating rules:
 * - Connected device name (advertised, blank -> "Heart Rate Sensor") + address: always.
 * - Live HR: always after HR observation, with distinct Unknown / waiting-for-first-sample
 *   / failed presentations.
 * - Skin contact: always, three-state wording (not reported / detected / not detected).
 * - Battery: a value ONLY when the battery capability is CONFIRMED — never fabricated.
 * - RR/HRV: only when rrIntervals is CONFIRMED, otherwise "HRV unavailable" (never promised).
 * - "Save raw ECG" + "Torso Biomechanics" + Tare/Reset: ONLY when polarPmd is CONFIRMED.
 * - ECG copy distinguishes the default explanation ("Off by default") from the
 *   current toggle state (SD6).
 */
@Composable
fun HrmSensorSettingsCard(
    modifier: Modifier = Modifier,
    hrmBleManager: HrmBleManager = koinInject(),
) {
    val scope = rememberCoroutineScope()
    val connectionState by hrmBleManager.connectionState.collectAsState()
    val scannedDevices by hrmBleManager.scannedDevices.collectAsState()
    val batteryLevel by hrmBleManager.batteryLevel.collectAsState()
    val hrMeasurement by hrmBleManager.hrMeasurement.collectAsState()
    val capabilities by hrmBleManager.capabilities.collectAsState()

    val rememberedAddress by hrmBleManager.rememberedAddress.collectAsState()
    val rememberedName by hrmBleManager.rememberedName.collectAsState()
    val isAutoReconnectEnabled by hrmBleManager.isAutoReconnectEnabled.collectAsState()
    val isRawEcgStorageEnabled by hrmBleManager.isRawEcgStorageEnabled.collectAsState()

    val torsoPitchDeg by hrmBleManager.torsoPitchDeg.collectAsState()
    val torsoRollDeg by hrmBleManager.torsoRollDeg.collectAsState()
    val dynamicAccMg by hrmBleManager.dynamicAccMg.collectAsState()

    val accessibilityColors = AccessibilityTheme.colors
    val isCompactLayout = isCompactAccessibilityLayout()

    Column(modifier = modifier.fillMaxWidth()) {
        PhoenixSectionTitle(stringResource(Res.string.hrm_sensor_name_default))
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val stackActions = isCompactLayout || maxWidth < 340.dp
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing),
            ) {
                val statusText = when (connectionState) {
                    is ConnectionState.Connected -> stringResource(Res.string.hrm_status_connected)
                    is ConnectionState.Connecting -> stringResource(Res.string.hrm_status_connecting)
                    is ConnectionState.Scanning -> stringResource(Res.string.hrm_status_scanning)
                    is ConnectionState.Error -> stringResource(Res.string.hrm_status_connection_error)
                    is ConnectionState.Disconnected -> stringResource(Res.string.hrm_status_disconnected)
                }
                val statusColor = when (connectionState) {
                    is ConnectionState.Connected -> accessibilityColors.success
                    is ConnectionState.Scanning, is ConnectionState.Connecting -> MaterialTheme.colorScheme.primary
                    is ConnectionState.Error -> MaterialTheme.colorScheme.error
                    is ConnectionState.Disconnected -> MaterialTheme.colorScheme.onSurfaceVariant
                }

                // Body based on ConnectionState
                when (val state = connectionState) {
                    is ConnectionState.Disconnected, is ConnectionState.Error -> {
                        HrmRow(
                            title = statusText,
                            details = listOf(stringResource(Res.string.hrm_intro)),
                            leading = { PhoenixStatusDot(statusColor) },
                        )

                        if (rememberedAddress != null) {
                            HrmRow(
                                title = rememberedName?.takeIf { it.isNotBlank() }
                                    ?: stringResource(Res.string.hrm_sensor_name_default),
                                details = listOf(
                                    stringResource(Res.string.hrm_remembered_sensor),
                                    rememberedAddress.orEmpty(),
                                ),
                                stackAction = stackActions,
                                action = {
                                    TextButton(
                                        onClick = { hrmBleManager.forgetRememberedDevice() },
                                        modifier = Modifier.heightIn(min = 48.dp),
                                    ) {
                                        Text(stringResource(Res.string.hrm_forget), color = MaterialTheme.colorScheme.error)
                                    }
                                },
                            )
                            PhoenixButton(
                                label = stringResource(Res.string.reconnect),
                                onClick = { scope.launch { hrmBleManager.autoReconnectIfRemembered() } },
                                style = PhoenixButtonStyle.Primary,
                                height = 56.dp,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }

                        PhoenixButton(
                            label = stringResource(
                                if (rememberedAddress != null) {
                                    Res.string.hrm_scan_other
                                } else {
                                    Res.string.hrm_scan_for_sensors
                                },
                            ),
                            onClick = { scope.launch { hrmBleManager.startScanning() } },
                            icon = Icons.Default.Refresh,
                            height = 56.dp,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    is ConnectionState.Scanning -> {
                        HrmRow(
                            title = statusText,
                            details = listOf(stringResource(Res.string.hrm_scanning_nearby)),
                            leading = { LoadingIndicator(LoadingIndicatorSize.Small) },
                            stackAction = stackActions,
                            action = {
                                TextButton(
                                    onClick = { scope.launch { hrmBleManager.stopScanning() } },
                                    modifier = Modifier.heightIn(min = 48.dp),
                                ) {
                                    Text(stringResource(Res.string.action_stop))
                                }
                            },
                        )

                        scannedDevices.forEach { device ->
                            HrmRow(
                                title = device.name.ifBlank { stringResource(Res.string.hrm_sensor_name_default) },
                                details = listOf(device.address),
                                stackAction = stackActions,
                                action = {
                                    Button(
                                        onClick = { scope.launch { hrmBleManager.connect(device) } },
                                        modifier = Modifier.heightIn(min = 48.dp),
                                    ) {
                                        Text(stringResource(Res.string.hrm_action_connect))
                                    }
                                },
                            )
                        }

                        PhoenixMutedText(stringResource(Res.string.hrm_garmin_tip))
                        if (scannedDevices.isEmpty()) {
                            PhoenixMutedText(stringResource(Res.string.hrm_chest_strap_tip))
                        }
                    }

                    is ConnectionState.Connecting -> {
                        HrmRow(
                            title = statusText,
                            details = listOf(stringResource(Res.string.hrm_connecting_sensor)),
                            leading = { LoadingIndicator(LoadingIndicatorSize.Small) },
                        )
                    }

                    is ConnectionState.Connected -> {
                        val caps = capabilities
                        // Device info and live metrics
                        PhoenixGroupCard(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                PhoenixStatusDot(statusColor)
                                Column(modifier = Modifier.weight(1f)) {
                                    // Device Name & Address (advertised name; blank -> generic) — always shown.
                                    Text(
                                        stringResource(
                                            Res.string.hrm_device_label,
                                            state.deviceName.ifBlank { stringResource(Res.string.hrm_sensor_name_default) },
                                        ),
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    PhoenixMutedText(stringResource(Res.string.hrm_address_label, state.deviceAddress))
                                }
                                Text(statusText, style = MaterialTheme.typography.labelMedium, color = statusColor)
                            }

                            // Battery — a value ONLY when CONFIRMED; never fabricated.
                            if (caps.battery == HrmCapabilityState.CONFIRMED) {
                                Text(
                                    stringResource(
                                        Res.string.hrm_battery_label,
                                        batteryLevel?.let { "$it%" } ?: "—",
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if ((batteryLevel ?: 100) < 20) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            } else {
                                Text(
                                    stringResource(Res.string.hrm_battery_unavailable),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }

                            // Live HR — distinct Unknown / waiting-for-first-sample / failed states (SD2).
                            when (caps.standardHr) {
                                HrmCapabilityState.UNKNOWN -> Text(
                                    stringResource(Res.string.hrm_live_hr_unknown),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                HrmCapabilityState.CHECKING -> Text(
                                    stringResource(Res.string.hrm_live_hr_subscribing),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                HrmCapabilityState.WAITING_FIRST_SAMPLE -> Text(
                                    stringResource(Res.string.hrm_live_hr_waiting),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                HrmCapabilityState.CONFIRMED -> Text(
                                    hrMeasurement?.hr?.let { stringResource(Res.string.hrm_live_hr_bpm, it) }
                                        ?: stringResource(Res.string.hrm_live_hr_unavailable_dash),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                HrmCapabilityState.ABSENT -> Text(
                                    stringResource(Res.string.hrm_live_hr_not_standard),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.error,
                                )
                                HrmCapabilityState.FAILED -> Text(
                                    stringResource(Res.string.hrm_live_hr_sensor_error),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }

                            // Skin contact — always, three-state wording (SD2).
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                val (contactLabel, contactColor) = when (caps.contact) {
                                    ContactReportState.REPORTED_DETECTED ->
                                        stringResource(Res.string.hrm_skin_contact_detected) to accessibilityColors.success
                                    ContactReportState.REPORTED_NOT_DETECTED ->
                                        stringResource(Res.string.hrm_skin_contact_not_detected) to accessibilityColors.warning
                                    ContactReportState.NOT_REPORTED ->
                                        stringResource(Res.string.hrm_skin_contact_not_reported) to MaterialTheme.colorScheme.onSurfaceVariant
                                }
                                Icon(
                                    if (caps.contact == ContactReportState.REPORTED_DETECTED) {
                                        Icons.Default.CheckCircle
                                    } else {
                                        Icons.Default.Warning
                                    },
                                    contentDescription = null,
                                    tint = contactColor,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    contactLabel,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = contactColor,
                                )
                            }

                            // RR/HRV — only promised when RR intervals were actually observed (SD1).
                            if (caps.rrIntervals == HrmCapabilityState.CONFIRMED) {
                                Text(
                                    stringResource(Res.string.hrm_rr_hrv_available),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = accessibilityColors.connectedGreen,
                                )
                            } else {
                                Text(
                                    stringResource(Res.string.hrm_hrv_unavailable),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }

                        PhoenixGroupCard(
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.Top,
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 48.dp)
                                    .toggleable(
                                        value = isAutoReconnectEnabled,
                                        role = Role.Switch,
                                        onValueChange = { hrmBleManager.setAutoReconnectEnabled(it) },
                                    )
                                    .padding(vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        stringResource(Res.string.hrm_auto_reconnect),
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Text(
                                        stringResource(Res.string.hrm_remember_future_sessions),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Switch(
                                    checked = isAutoReconnectEnabled,
                                    onCheckedChange = null,
                                )
                            }
                            // PMD-gated controls (SD2/SD3): raw ECG storage, Torso Biomechanics and
                            // Tare/Reset only exist for a sensor whose Polar PMD service is CONFIRMED.
                            if (caps.polarPmd == HrmCapabilityState.CONFIRMED) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 48.dp)
                                    .toggleable(
                                        value = isRawEcgStorageEnabled,
                                        role = Role.Switch,
                                        onValueChange = hrmBleManager::setRawEcgStorageEnabled,
                                    )
                                    .padding(vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        stringResource(Res.string.hrm_save_raw_ecg),
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Text(
                                        stringResource(Res.string.hrm_raw_ecg_description),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Text(
                                        stringResource(
                                            Res.string.hrm_currently_state,
                                            stringResource(
                                                if (isRawEcgStorageEnabled) Res.string.hrm_state_on else Res.string.hrm_state_off,
                                            ),
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isRawEcgStorageEnabled) accessibilityColors.success else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Switch(
                                    checked = isRawEcgStorageEnabled,
                                    onCheckedChange = null,
                                )
                            }
                            }
                        }

                        if (caps.polarPmd == HrmCapabilityState.CONFIRMED) {
                            // Torso Biomechanics Posture Section
                            PhoenixGroupCard(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(
                                    stringResource(Res.string.hrm_torso_biomechanics_title),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(stringResource(Res.string.hrm_pitch), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        Text(
                                            text = torsoPitchDeg?.let { "${(it * 10.0).roundToInt() / 10.0}°" } ?: "—",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(stringResource(Res.string.hrm_roll), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        Text(
                                            text = torsoRollDeg?.let { "${(it * 10.0).roundToInt() / 10.0}°" } ?: "—",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(stringResource(Res.string.hrm_dynamic_acc), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        Text(
                                            text = dynamicAccMg?.let { stringResource(Res.string.hrm_mg_value, it) } ?: "—",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                }
                                val tare: @Composable (Modifier) -> Unit = { buttonModifier ->
                                    PhoenixButton(
                                        label = stringResource(Res.string.hrm_tare_posture),
                                        onClick = { hrmBleManager.tareCurrentPosture() },
                                        modifier = buttonModifier,
                                    )
                                }
                                val reset: @Composable (Modifier) -> Unit = { buttonModifier ->
                                    PhoenixButton(
                                        label = stringResource(Res.string.hrm_reset_tare),
                                        onClick = { hrmBleManager.resetPostureTare() },
                                        modifier = buttonModifier,
                                    )
                                }
                                if (stackActions) {
                                    tare(Modifier.fillMaxWidth())
                                    reset(Modifier.fillMaxWidth())
                                } else {
                                    Row(horizontalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing)) {
                                        tare(Modifier.weight(1f))
                                        reset(Modifier.weight(1f))
                                    }
                                }
                            }
                        }

                        PhoenixButton(
                            label = stringResource(Res.string.disconnect),
                            onClick = { scope.launch { hrmBleManager.disconnect() } },
                            style = PhoenixButtonStyle.Destructive,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }
}

/** A sensor entry: optional leading mark, wrapping text and one action, beside or below it. */
@Composable
private fun HrmRow(
    title: String,
    details: List<String>,
    leading: (@Composable () -> Unit)? = null,
    stackAction: Boolean = false,
    action: (@Composable () -> Unit)? = null,
) {
    PhoenixRowSurface {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().heightIn(min = 40.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                leading?.invoke()
                Column(modifier = Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                    details.forEach { PhoenixMutedText(it) }
                }
                if (!stackAction) action?.invoke()
            }
            if (stackAction && action != null) {
                Box(modifier = Modifier.align(Alignment.End)) { action() }
            }
        }
    }
}
