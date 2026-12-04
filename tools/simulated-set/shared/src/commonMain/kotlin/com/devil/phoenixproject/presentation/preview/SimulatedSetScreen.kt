package com.devil.phoenixproject.presentation.preview

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.focusable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.devil.phoenixproject.domain.powerloss.PreviewRep
import com.devil.phoenixproject.domain.powerloss.PreviewScenario

import kotlin.math.round

private val PreviewScenario.label: String get() = when (this) {
    PreviewScenario.POWER_LOSS -> "Power loss"
    PreviewScenario.SHORT_RANGE -> "Short range"
    PreviewScenario.MISSING_POWER -> "Missing power"
}

private fun Double.display(): String = (round(this * 10) / 10).toString().removeSuffix(".0")

@Composable
internal fun SimulatedSetScreen(presenter: SimulatedSetPresenter, frame: PreviewFrame) {

    val rep = frame.rep
    val title = when {
        frame.page == PreviewPage.Summary -> "Simulated summary"
        rep == null -> "Simulated set"
        rep.wouldStopReason != null -> "Would stop"
        rep.watts == null -> "Power unavailable"
        rep.warning -> "Near threshold"
        rep.bestOrdinal == rep.ordinal -> "Reference rep"
        else -> "Working rep"
    }
    Surface(modifier = Modifier.fillMaxSize()) {
        key(frame.page, rep?.ordinal) {
            Column(
                Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                val titleFocus = remember { FocusRequester() }
                LaunchedEffect(titleFocus) { titleFocus.requestFocus() }
                Text("Simulated set · Test fixture", style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary)
                Text(title, modifier = Modifier.focusRequester(titleFocus).focusable().semantics { heading() },
                    style = MaterialTheme.typography.headlineLarge)
                Text(if (rep == null) "Choose an example" else "Simulated set / ${frame.scenario.label}",
                    style = MaterialTheme.typography.titleMedium)
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (rep == null) {
                            Text("Cable row · Example threshold")
                            Text("20% loss", style = MaterialTheme.typography.headlineMedium)
                            Text("Step through simulated working reps. Warm-up is excluded. These are examples, not device measurements or training guidance. Nothing is saved.")
                        } else {
                            RepDetails(rep)
                            if (rep.wouldStopReason != null) {
                                Text("No workout was stopped.")
                                Text(when (frame.scenario) {
                                    PreviewScenario.POWER_LOSS -> "Loss is measured against the best working rep, not the warm-up."
                                    PreviewScenario.SHORT_RANGE -> "One active cable fell below 85% of its reference range."
                                    PreviewScenario.MISSING_POWER -> "The four-rep cap is independent of power. Missing samples are not a fatigue signal."
                                })
                            }
                        }
                    }
                }
                if (frame.page == PreviewPage.Setup) {
                    PreviewScenario.entries.forEach { scenario ->
                        FilterChip(selected = frame.scenario == scenario, onClick = { presenter.select(frame, scenario) },
                            label = { Text(scenario.label) })
                    }
                }
                if (frame.page == PreviewPage.Summary) {
                    Text("This was a simulation. No workout was recorded.")
                } else {
                    Button(onClick = { presenter.advance(frame) }, modifier = Modifier.fillMaxWidth()) {
                        Text(when {
                            rep == null -> "View sample reps"
                            rep.wouldStopReason != null -> "View simulated summary"
                            else -> "Next rep"
                        })
                    }
                }
                if (rep != null) {
                    TextButton(onClick = { presenter.select(frame, frame.scenario) }) { Text("Choose another example") }
                }

            }
        }
    }
}

@Composable
private fun RepDetails(rep: PreviewRep) {
    Text("Working rep ${rep.ordinal} · Warm-up excluded")
    val watts = rep.watts?.takeIf { it.isFinite() }
    Text(watts?.let { "${it.display()} W" } ?: "Power unavailable", style = MaterialTheme.typography.headlineMedium)
    rep.bestOrdinal?.let { Text("Best: working rep $it") }
    val loss = rep.lossPercent?.takeIf { watts != null && it.isFinite() }
    loss?.let { Text("${it.display()}% loss") }
    if (watts == null) Text("No usable power samples. No loss or cue can be calculated.")
    if (rep.warning && loss != null) Text("Simulated cue: power loss is near the 20% threshold.")
    rep.wouldStopReason?.let { Text("Would stop: $it", style = MaterialTheme.typography.titleMedium) }
}
