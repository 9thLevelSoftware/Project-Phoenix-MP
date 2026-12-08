package com.devil.phoenixproject.presentation.powerloss

import androidx.compose.runtime.Composable
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import projectphoenix.shared.generated.resources.*
import projectphoenix.shared.generated.resources.Res

/** Issue #1392: resolves shared power-loss copy against the localized string resources. */
@Composable
internal fun PowerLossText.resolve(): String = when (this) {
    is PowerLossText.Resource -> {
        val resolvedArgs = args.map { arg -> if (arg is PowerLossText) arg.resolve() else arg.toString() }
        stringResource(copy.toStringResource(), *resolvedArgs.toTypedArray())
    }
    is PowerLossText.Joined -> parts.map { it.resolve() }.joinToString(separator)
}

internal fun PowerLossCopy.toStringResource(): StringResource = when (this) {
    PowerLossCopy.SECTION_HEADING -> Res.string.power_loss_section_heading
    PowerLossCopy.REP_TARGET_LABEL -> Res.string.power_loss_rep_target_label
    PowerLossCopy.POWER_TARGET_LABEL -> Res.string.power_loss_power_target_label
    PowerLossCopy.REP_HELPER -> Res.string.power_loss_rep_helper
    PowerLossCopy.POWER_LEAD -> Res.string.power_loss_power_lead
    PowerLossCopy.POWER_HELP -> Res.string.power_loss_power_help
    PowerLossCopy.THRESHOLD_LABEL -> Res.string.power_loss_threshold_label
    PowerLossCopy.PRESET_PERCENT -> Res.string.power_loss_preset_percent
    PowerLossCopy.PRESET_CUSTOM -> Res.string.power_loss_preset_custom
    PowerLossCopy.CUSTOM_THRESHOLD_LABEL -> Res.string.power_loss_custom_threshold_label
    PowerLossCopy.CUSTOM_THRESHOLD_HELPER -> Res.string.power_loss_custom_threshold_helper
    PowerLossCopy.CUSTOM_THRESHOLD_ERROR -> Res.string.power_loss_custom_threshold_error
    PowerLossCopy.HIGH_THRESHOLD_TITLE -> Res.string.power_loss_high_threshold_title
    PowerLossCopy.HIGH_THRESHOLD_BODY -> Res.string.power_loss_high_threshold_body
    PowerLossCopy.MAX_WORKING_REPS_LABEL -> Res.string.power_loss_max_working_reps_label
    PowerLossCopy.MAX_WORKING_REPS_HELPER -> Res.string.power_loss_max_working_reps_helper
    PowerLossCopy.MAX_WORKING_REPS_ERROR -> Res.string.power_loss_max_working_reps_error
    PowerLossCopy.TWO_CONSECUTIVE_LABEL -> Res.string.power_loss_two_consecutive_label
    PowerLossCopy.TWO_CONSECUTIVE_OFF_HELPER -> Res.string.power_loss_two_consecutive_off_helper
    PowerLossCopy.TWO_CONSECUTIVE_ON_HELPER -> Res.string.power_loss_two_consecutive_on_helper
    PowerLossCopy.SHORT_ROM_SAFEGUARD -> Res.string.power_loss_short_rom_safeguard
    PowerLossCopy.SHORT_ROM_SAFEGUARD_HELP -> Res.string.power_loss_short_rom_safeguard_help
    PowerLossCopy.ECHO_NOTE -> Res.string.power_loss_echo_note
    PowerLossCopy.NEAR_LIMIT_CUE -> Res.string.power_loss_near_limit_cue
    PowerLossCopy.NEAR_LIMIT_CUE_FIRST_POSITIVE -> Res.string.power_loss_near_limit_cue_first_positive
    PowerLossCopy.NEAR_LIMIT_CUE_HELP -> Res.string.power_loss_near_limit_cue_help
    PowerLossCopy.LOCAL_DATA_DISCLOSURE -> Res.string.power_loss_local_data_disclosure
    PowerLossCopy.SAVED_REPS_HEADER -> Res.string.power_loss_saved_reps_header
    PowerLossCopy.POWER_ACTIVE_BADGE -> Res.string.power_loss_power_active_badge
    PowerLossCopy.SAVED_REP_READBACK -> Res.string.power_loss_saved_rep_readback
    PowerLossCopy.MODE_CONFIRMATION_TITLE -> Res.string.power_loss_mode_confirmation_title
    PowerLossCopy.MODE_CONFIRMATION_BODY -> Res.string.power_loss_mode_confirmation_body
    PowerLossCopy.MODE_CONFIRMATION_CANCEL -> Res.string.power_loss_mode_confirmation_cancel
    PowerLossCopy.MODE_CONFIRMATION_CONFIRM -> Res.string.power_loss_mode_confirmation_confirm
    PowerLossCopy.INCOMPATIBLE_SAVED_BANNER -> Res.string.power_loss_incompatible_saved_banner
    PowerLossCopy.CAPABILITY_UNAVAILABLE -> Res.string.power_loss_capability_unavailable
    PowerLossCopy.CAPABILITY_UNAVAILABLE_SECONDARY -> Res.string.power_loss_capability_unavailable_secondary
    PowerLossCopy.TARGET_LOCKED -> Res.string.power_loss_target_locked
    PowerLossCopy.TARGET_LOCKED_SHORT -> Res.string.power_loss_target_locked_short
    PowerLossCopy.HUD_POWER_PANEL_LABEL -> Res.string.power_loss_hud_power_panel_label
    PowerLossCopy.HUD_BELOW_TARGET -> Res.string.power_loss_hud_below_target
    PowerLossCopy.HUD_NEAR_LIMIT -> Res.string.power_loss_hud_near_limit
    PowerLossCopy.HUD_WARMUP -> Res.string.power_loss_hud_warmup
    PowerLossCopy.HUD_WARMUP_NOTE -> Res.string.power_loss_hud_warmup_note
    PowerLossCopy.HUD_NO_BASELINE -> Res.string.power_loss_hud_no_baseline
    PowerLossCopy.HUD_FIRST_ATTEMPT_NOTE -> Res.string.power_loss_hud_first_attempt_note
    PowerLossCopy.HUD_INVALID_POWER -> Res.string.power_loss_hud_invalid_power
    PowerLossCopy.HUD_LAST_VALID -> Res.string.power_loss_hud_last_valid
    PowerLossCopy.HUD_CAP_AND_STOP_ACTIVE -> Res.string.power_loss_hud_cap_and_stop_active
    PowerLossCopy.HUD_ROM_REFERENCE_LIMITED -> Res.string.power_loss_hud_rom_reference_limited
    PowerLossCopy.HUD_ROM_REFERENCE_LIMITED_NOTE -> Res.string.power_loss_hud_rom_reference_limited_note
    PowerLossCopy.HUD_ENDING_SET -> Res.string.power_loss_hud_ending_set
    PowerLossCopy.HUD_REFERENCE_RESET -> Res.string.power_loss_hud_reference_reset
    PowerLossCopy.HUD_INTERRUPTED -> Res.string.power_loss_hud_interrupted
    PowerLossCopy.HUD_QUALIFYING_COUNT -> Res.string.power_loss_hud_qualifying_count
    PowerLossCopy.HUD_LATEST_POWER -> Res.string.power_loss_hud_latest_power
    PowerLossCopy.HUD_BEST -> Res.string.power_loss_hud_best
    PowerLossCopy.HUD_TARGET_READBACK -> Res.string.power_loss_hud_target_readback
    PowerLossCopy.HUD_CAP_READBACK -> Res.string.power_loss_hud_cap_readback
    PowerLossCopy.HUD_THRESHOLD_LINE -> Res.string.power_loss_hud_threshold_line
    PowerLossCopy.HUD_PENDING_LINE -> Res.string.power_loss_hud_pending_line
    PowerLossCopy.HUD_COMPLETED_ATTEMPT_LINE -> Res.string.power_loss_hud_completed_attempt_line
    PowerLossCopy.HUD_SHORT_ROM -> Res.string.power_loss_hud_short_rom
    PowerLossCopy.HUD_FALLBACK_TITLE -> Res.string.power_loss_hud_fallback_title
    PowerLossCopy.HUD_FALLBACK_SIGNAL_UNAVAILABLE -> Res.string.power_loss_hud_fallback_signal_unavailable
    PowerLossCopy.HUD_FALLBACK_MODE_NOT_SUPPORTED -> Res.string.power_loss_hud_fallback_mode_not_supported
    PowerLossCopy.HUD_FALLBACK_PLAN_REJECTED -> Res.string.power_loss_hud_fallback_plan_rejected
    PowerLossCopy.REASON_SAMPLE_GAP -> Res.string.power_loss_reason_sample_gap
    PowerLossCopy.REASON_STALE_DATA -> Res.string.power_loss_reason_stale_data
    PowerLossCopy.REASON_REJECTED_SAMPLE -> Res.string.power_loss_reason_rejected_sample
    PowerLossCopy.REASON_CLAMPED_SAMPLE -> Res.string.power_loss_reason_clamped_sample
    PowerLossCopy.REASON_BUFFER_OVERFLOW -> Res.string.power_loss_reason_buffer_overflow
    PowerLossCopy.REASON_INSUFFICIENT_SAMPLES -> Res.string.power_loss_reason_insufficient_samples
    PowerLossCopy.REASON_PHASE_UNAVAILABLE -> Res.string.power_loss_reason_phase_unavailable
    PowerLossCopy.REASON_WARMUP_BOUNDARY_UNCERTAIN -> Res.string.power_loss_reason_warmup_boundary_uncertain
    PowerLossCopy.REP_NUMBER -> Res.string.power_loss_rep_number
    PowerLossCopy.WATTS -> Res.string.power_loss_watts
    PowerLossCopy.PERCENT -> Res.string.power_loss_percent
    PowerLossCopy.MILLIMETERS -> Res.string.power_loss_millimeters
    PowerLossCopy.SECONDS_TENTHS -> Res.string.power_loss_seconds_tenths
    PowerLossCopy.MISSING -> Res.string.power_loss_missing
    PowerLossCopy.CABLE_ROM -> Res.string.power_loss_cable_rom
    PowerLossCopy.DETAIL_PAIR -> Res.string.power_loss_detail_pair
    PowerLossCopy.SUMMARY_CLARIFICATION -> Res.string.power_loss_summary_clarification
    PowerLossCopy.SUMMARY_CONFIG_LINE -> Res.string.power_loss_summary_config_line
    PowerLossCopy.SUMMARY_CAP_UNSET -> Res.string.power_loss_summary_cap_unset
    PowerLossCopy.CONSECUTIVE_ON -> Res.string.power_loss_consecutive_on
    PowerLossCopy.CONSECUTIVE_OFF -> Res.string.power_loss_consecutive_off
    PowerLossCopy.SUMMARY_HELP -> Res.string.power_loss_summary_help
    PowerLossCopy.SUMMARY_UNAVAILABLE -> Res.string.power_loss_summary_unavailable
    PowerLossCopy.SUMMARY_MANUAL -> Res.string.power_loss_summary_manual
    PowerLossCopy.SUMMARY_DISCLOSURE -> Res.string.power_loss_summary_disclosure
    PowerLossCopy.SUMMARY_POWER_LOSS_HEADLINE -> Res.string.power_loss_summary_power_loss_headline
    PowerLossCopy.SUMMARY_POWER_LOSS_HEADLINE_NO_BEST -> Res.string.power_loss_summary_power_loss_headline_no_best
    PowerLossCopy.SUMMARY_SHORT_ROM_HEADLINE -> Res.string.power_loss_summary_short_rom_headline
    PowerLossCopy.SUMMARY_MAX_REPS_HEADLINE -> Res.string.power_loss_summary_max_reps_headline
    PowerLossCopy.SUMMARY_LOSS_AT_STOP -> Res.string.power_loss_summary_loss_at_stop
    PowerLossCopy.DETAILS_EXPAND_LABEL -> Res.string.power_loss_details_expand_label
    PowerLossCopy.DETAILS_SHOW -> Res.string.power_loss_details_show
    PowerLossCopy.DETAILS_HIDE -> Res.string.power_loss_details_hide
    PowerLossCopy.DETAILS_CAPTION -> Res.string.power_loss_details_caption
    PowerLossCopy.ATTEMPT_LABEL -> Res.string.power_loss_attempt_label
    PowerLossCopy.COL_LOSS -> Res.string.power_loss_col_loss
    PowerLossCopy.COL_REFERENCE -> Res.string.power_loss_col_reference
    PowerLossCopy.COL_ROM_CABLE -> Res.string.power_loss_col_rom_cable
    PowerLossCopy.COL_CONCENTRIC -> Res.string.power_loss_col_concentric
    PowerLossCopy.COL_ECCENTRIC -> Res.string.power_loss_col_eccentric
    PowerLossCopy.COL_STATUS -> Res.string.power_loss_col_status
    PowerLossCopy.COL_QUALITY -> Res.string.power_loss_col_quality
    PowerLossCopy.COL_SHORT_ROM -> Res.string.power_loss_col_short_rom
    PowerLossCopy.COL_POWER_LOSS -> Res.string.power_loss_col_power_loss
    PowerLossCopy.QUALIFIED_SHORT_ROM -> Res.string.power_loss_qualified_short_rom
    PowerLossCopy.QUALIFIED_AT_DECISION -> Res.string.power_loss_qualified_at_decision
    PowerLossCopy.BADGE_BEST -> Res.string.power_loss_badge_best
    PowerLossCopy.BADGE_TRIGGER -> Res.string.power_loss_badge_trigger
    PowerLossCopy.BADGE_NEAR_LIMIT -> Res.string.power_loss_badge_near_limit
    PowerLossCopy.BADGE_INVALID -> Res.string.power_loss_badge_invalid
    PowerLossCopy.STATUS_COMPLETED -> Res.string.power_loss_status_completed
    PowerLossCopy.STATUS_PENDING -> Res.string.power_loss_status_pending
    PowerLossCopy.CABLE_INACTIVE -> Res.string.power_loss_cable_inactive
    PowerLossCopy.ROM_UNTRUSTED -> Res.string.power_loss_rom_untrusted
    PowerLossCopy.ROM_PERCENT_OF_REFERENCE -> Res.string.power_loss_rom_percent_of_reference
    PowerLossCopy.TRIGGER_ONLY_ROW -> Res.string.power_loss_trigger_only_row
    PowerLossCopy.EXPORT_ENTRY -> Res.string.power_loss_export_entry
    PowerLossCopy.LEGACY_EXPORT_TITLE -> Res.string.power_loss_legacy_export_title
    PowerLossCopy.LEGACY_EXPORT_DISCLOSURE -> Res.string.power_loss_legacy_export_disclosure
    PowerLossCopy.LEGACY_EXPORT_CONTINUE -> Res.string.power_loss_legacy_export_continue
}
