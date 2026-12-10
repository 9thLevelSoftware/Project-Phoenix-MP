package com.devil.phoenixproject.presentation.screen

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.devil.phoenixproject.data.ble.InnodigymP1DiagnosticResult
import com.devil.phoenixproject.data.ble.InnodigymP1Diagnostics
import com.devil.phoenixproject.presentation.components.PhoenixModalDialogFrame
import com.devil.phoenixproject.presentation.components.PhoenixNavRow
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import projectphoenix.shared.generated.resources.Res
import projectphoenix.shared.generated.resources.action_cancel
import projectphoenix.shared.generated.resources.action_close
import projectphoenix.shared.generated.resources.p1_diagnostics_bluetooth_unavailable
import projectphoenix.shared.generated.resources.p1_diagnostics_description
import projectphoenix.shared.generated.resources.p1_diagnostics_failed
import projectphoenix.shared.generated.resources.p1_diagnostics_in_progress
import projectphoenix.shared.generated.resources.p1_diagnostics_not_found
import projectphoenix.shared.generated.resources.p1_diagnostics_result
import projectphoenix.shared.generated.resources.p1_diagnostics_title

@Composable
internal fun InnodigymP1DiagnosticsRow() {
    val diagnostics: InnodigymP1Diagnostics = koinInject()
    var shown by remember { mutableStateOf(false) }
    val title = stringResource(Res.string.p1_diagnostics_title)

    PhoenixNavRow(
        title = title,
        detail = stringResource(Res.string.p1_diagnostics_description),
        leadingIcon = Icons.Default.BugReport,
        onClick = { shown = true },
    )

    if (shown) {
        var result by remember { mutableStateOf<InnodigymP1DiagnosticResult?>(null) }
        LaunchedEffect(diagnostics) { result = diagnostics.probe() }
        val label = if (result == null) Res.string.action_cancel else Res.string.action_close
        PhoenixModalDialogFrame(
            title = title,
            onDismiss = { shown = false },
            confirmLabel = stringResource(label),
            onConfirm = { shown = false },
        ) {
            val message = when (val outcome = result) {
                null -> stringResource(Res.string.p1_diagnostics_in_progress)
                InnodigymP1DiagnosticResult.BluetoothUnavailable ->
                    stringResource(Res.string.p1_diagnostics_bluetooth_unavailable)
                InnodigymP1DiagnosticResult.NotFound -> stringResource(Res.string.p1_diagnostics_not_found)
                InnodigymP1DiagnosticResult.ReadFailed -> stringResource(Res.string.p1_diagnostics_failed)
                is InnodigymP1DiagnosticResult.Read -> with(outcome.snapshot) {
                    stringResource(
                        Res.string.p1_diagnostics_result,
                        info.protocolVersion,
                        status.toHexString(),
                        telemetry.modeRaw,
                        telemetry.loadFieldsRaw.joinToString(),
                        telemetry.repetitionFieldsRaw.joinToString(),
                    )
                }
            }
            Text(message)
        }
    }
}
