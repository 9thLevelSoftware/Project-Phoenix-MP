package com.devil.phoenixproject.presentation.powerloss

import com.devil.phoenixproject.domain.model.ProgramMode
import com.devil.phoenixproject.domain.powerloss.PowerLossConfig
import com.devil.phoenixproject.domain.powerloss.PowerLossProtocolFamily
import com.devil.phoenixproject.domain.powerloss.TargetMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Issue #1392 P5 — export entry/legacy omission disclosure and the copy-content
 * guard (no physiological/RPE/efficacy claims, no verified-audible-playback
 * claims), plus the strict persisted-enum reader (unknown target enum NEVER
 * arms POWER).
 */
class PowerLossExportAndCopyGuardTest {

    @Test
    fun `export entry and legacy omission disclosure are exact`() {
        val export = PowerLossExportUi()
        assertEquals("Export Power Data", export.entryLabel.en())
        assertEquals(
            "This format does not include power-loss settings or per-attempt details. Use power-data export to keep them.",
            export.legacyOmissionDisclosure.en(),
        )
        assertEquals("Export Power Data", export.choosePowerDataExportAction.en())
        assertEquals("Export CSV Without Power Data", export.exportWithoutPowerDetailsAction.en())
    }

    @Test
    fun `legacy export confirmation surfaces the disclosure before running`() {
        val confirmation = legacyExportConfirmation()
        assertTrue(confirmation.visible)
        assertEquals(PowerLossUiCopy.LEGACY_EXPORT_DISCLOSURE, confirmation.disclosure)
        assertEquals("CSV Leaves Out Power Data", confirmation.title.en())
        assertEquals("Export Power Data", confirmation.primaryAction.en())
        assertEquals("Export CSV Without Power Data", confirmation.secondaryAction.en())
    }

    @Test
    fun `copy contains no physiological rpe or efficacy claims`() {
        val banned = listOf("RPE", "rpe", "efficacy", "effective for", "muscle", "hypertrophy", "strength gain", "research-backed", "burns", "fat loss")
        allCopy().forEach { copy ->
            banned.forEach { term ->
                assertFalse(copy.contains(term), "Copy must not contain '$term': $copy")
            }
        }
    }

    @Test
    fun `copy contains no verified audible playback claims`() {
        val banned = listOf("guaranteed", "verified audible", "you will hear", "always audible", "audible playback")
        allCopy().forEach { copy ->
            banned.forEach { term ->
                assertFalse(copy.contains(term), "Copy must not claim playback: $copy")
            }
        }
        assertTrue(
            PowerLossUiCopy.NEAR_LIMIT_CUE_HELP.en().contains("if sound is enabled"),
            "Cue copy stays conditional on sound settings",
        )
    }

    @Test
    fun `unknown persisted target enum never arms POWER`() {
        assertEquals(TargetMode.REP_TARGET, PowerLossCapabilityBridge.effectiveTargetMode(null))
        assertEquals(TargetMode.REP_TARGET, PowerLossCapabilityBridge.effectiveTargetMode("SUPER_SET"))
        assertEquals(TargetMode.REP_TARGET, PowerLossCapabilityBridge.effectiveTargetMode("power"))
        assertEquals(TargetMode.POWER, PowerLossCapabilityBridge.effectiveTargetMode("POWER"))

        val unknown = powerLossConfigFromPersisted(
            persistedTargetMode = "TOTALLY_UNKNOWN",
            thresholdPercent = 25,
            savedNominalReps = 12,
        )
        assertEquals(TargetMode.REP_TARGET, unknown.targetMode)
        assertEquals(25, unknown.thresholdPercent, "Remaining persisted values are preserved")
    }

    @Test
    fun `propagation keeps POWER inert for unsupported protocol families`() {
        val config = PowerLossConfig(targetMode = TargetMode.POWER, thresholdPercent = 25, maxWorkingReps = 15)
        for (mode in listOf(ProgramMode.TUT, ProgramMode.TUTBeast, ProgramMode.EccentricOnly)) {
            val settings = powerLossRuntimeSettingsFor(config = config, mode = mode)
            assertEquals(TargetMode.REP_TARGET, settings.targetMode, "mode=$mode must stay inert")
            assertFalse(settings.copy(signalAvailable = true).powerActive, "mode=$mode never arms")
        }
        val supported = powerLossRuntimeSettingsFor(
            config = config,
            mode = ProgramMode.OldSchool,
            savedNominalReps = 12,
        )
        assertEquals(TargetMode.POWER, supported.targetMode)
        assertEquals(PowerLossProtocolFamily.OLD_SCHOOL, supported.protocolFamily)
        assertEquals(12, supported.savedNominalReps)
        assertEquals(25, supported.thresholdPercent)
        assertEquals(15, supported.maxWorkingReps)
        assertTrue(supported.copy(signalAvailable = true).powerActive)
    }

    @Test
    fun `propagation respects the capability gate`() {
        val settings = powerLossRuntimeSettingsFor(
            config = PowerLossConfig(targetMode = TargetMode.POWER),
            mode = ProgramMode.Echo,
        )
        assertEquals(TargetMode.POWER, settings.targetMode, "Config intent is retained")
        assertEquals(PowerLossProtocolFamily.ECHO, settings.protocolFamily)
        // The trainer signal is read at set start; until then the settings never arm POWER.
        assertFalse(settings.signalAvailable)
        assertFalse(settings.powerActive, "POWER never arms without the signed velocity signal")
        assertTrue(settings.copy(signalAvailable = true).powerActive)

        val justLift = powerLossRuntimeSettingsFor(
            config = PowerLossConfig(targetMode = TargetMode.POWER),
            mode = ProgramMode.OldSchool,
            isJustLiftExecutionStyle = true,
        )
        assertEquals(PowerLossProtocolFamily.JUST_LIFT, justLift.protocolFamily)
    }

    @Test
    fun `timed and bodyweight paths run the inert default`() {
        val config = PowerLossConfig(targetMode = TargetMode.POWER, thresholdPercent = 30)
        assertEquals(PowerLossConfig.DEFAULT, powerLossExecutionConfig(config, isTimed = true, isBodyweight = false))
        assertEquals(PowerLossConfig.DEFAULT, powerLossExecutionConfig(config, isTimed = false, isBodyweight = true))
        assertEquals(config, powerLossExecutionConfig(config, isTimed = false, isBodyweight = false))
    }

    /** Every English string the power-loss UI can show. */
    private fun allCopy(): List<String> = PowerLossEnglish.templates.values.toList()
}
