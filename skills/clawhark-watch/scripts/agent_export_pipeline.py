#!/usr/bin/env python3
"""Run the full post-export Agent evidence pipeline."""

from __future__ import annotations

import argparse
import hashlib
import json
import shutil
import sys
from pathlib import Path
from typing import Any


SCRIPT_DIR = Path(__file__).resolve().parent
if str(SCRIPT_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPT_DIR))

import agent_feedback_packet  # noqa: E402
import agent_battery_simulation  # noqa: E402
import agent_completion_audit  # noqa: E402
import agent_field_proof_contract  # noqa: E402
import agent_field_protocol  # noqa: E402
import agent_handoff  # noqa: E402
import agent_intelligence_dashboard  # noqa: E402
import multi_watch_readiness  # noqa: E402


DEFAULT_REQUIRED_FAMILIES = ["pixel_watch", "samsung_watch5_pro"]

GOAL_STATUS_ITEMS = (
    (2, "item_2_mic_contract", "Always-on mic contract"),
    (3, "item_3_adaptive_battery", "16h adaptive battery governor"),
    (4, "item_4_capability_layer", "Multi-watch capability layer"),
    (5, "item_5_drive_manifest", "Drive manifest and background integrity"),
    (6, "item_6_personal_physiology", "Personal physiology and stress"),
    (7, "item_7_movement_cycling", "Movement and cycling Zone 2"),
    (8, "item_8_agent_feedback_loop", "Agent feedback loop"),
)

SELECTED_DEEP_DIVE_ITEMS = (
    {
        "selected_item_number": 2,
        "selected_improvement": "Reduce non-mic battery cost while preserving always-on microphone capture",
        "scope_items": [
            "item_2_always_on_microphone",
            "item_3_adaptive_battery_governor",
        ],
        "completion_requirement_ids": [
            "item_2_mic_contract",
            "item_3_adaptive_battery",
            "final_install_validation",
        ],
        "dashboard_item_ids": ["item_5_per_watch_battery_energy_model"],
        "watch_check_ids": ["mic_always_on", "battery_16h_profile"],
        "final_install_checks": ["mic_unsilenced"],
    },
    {
        "selected_item_number": 3,
        "selected_improvement": "Require Agent payload self-lint before Drive publish",
        "scope_items": [
            "item_5_drive_sync_manifest",
            "item_8_agent_feedback_loop",
        ],
        "completion_requirement_ids": [
            "item_5_drive_manifest",
            "item_8_agent_feedback_loop",
            "final_install_validation",
        ],
        "dashboard_item_ids": [
            "item_2_feedback_dashboard",
            "item_8_drive_control_plane_integrity",
        ],
        "watch_check_ids": [
            "agent_executor_contract",
            "watchface_decision_trace_contract",
            "agent_update_bundle",
            "priority_feedback_learning",
        ],
        "final_install_checks": [
            "agent_drive_payload_verified",
            "agent_watchface_plan_verified",
            "watchface_decision_trace_verified",
        ],
    },
    {
        "selected_item_number": 4,
        "selected_improvement": "Reject or resize Drive backgrounds before the watch downloads them",
        "scope_items": ["item_5_drive_sync_manifest"],
        "completion_requirement_ids": [
            "item_5_drive_manifest",
            "final_install_validation",
        ],
        "dashboard_item_ids": ["item_8_drive_control_plane_integrity"],
        "watch_check_ids": ["drive_background_image", "drive_manifest_integrity"],
        "final_install_checks": ["agent_drive_background_verified"],
    },
    {
        "selected_item_number": 5,
        "selected_improvement": "Add and prove a real cycling Zone 2 field protocol phase",
        "scope_items": ["item_7_movement_cycling_modes"],
        "completion_requirement_ids": [
            "item_7_movement_cycling",
            "final_install_validation",
        ],
        "dashboard_item_ids": ["item_6_stronger_cycling_detection"],
        "watch_check_ids": ["movement_to_ability"],
        "final_install_checks": [],
    },
    {
        "selected_item_number": 6,
        "selected_improvement": "Keep ActiveUnknown hidden and audit-only unless corroborated",
        "scope_items": ["item_7_movement_cycling_modes"],
        "completion_requirement_ids": ["item_7_movement_cycling"],
        "dashboard_item_ids": ["item_6_stronger_cycling_detection"],
        "watch_check_ids": ["movement_to_ability"],
        "final_install_checks": [],
    },
    {
        "selected_item_number": 7,
        "selected_improvement": "Improve Watch5 HRV window quality and reset diagnostics",
        "scope_items": [
            "item_4_device_capability_layer",
            "item_6_personal_physiology_engine",
        ],
        "completion_requirement_ids": [
            "item_4_capability_layer",
            "item_6_personal_physiology",
            "final_install_validation",
        ],
        "dashboard_item_ids": [
            "item_3_personalized_physiology_baselines",
            "item_4_sensor_quality_scoring",
        ],
        "watch_check_ids": ["hrv_to_ability", "live_heart_rate"],
        "final_install_checks": ["hrv_verified"],
    },
    {
        "selected_item_number": 8,
        "selected_improvement": "Use decayed stress priors plus HRV/HR alignment, not HR alone",
        "scope_items": ["item_6_personal_physiology_engine"],
        "completion_requirement_ids": [
            "item_6_personal_physiology",
            "final_install_validation",
        ],
        "dashboard_item_ids": [
            "item_3_personalized_physiology_baselines",
            "item_4_sensor_quality_scoring",
        ],
        "watch_check_ids": ["hrv_to_ability", "live_heart_rate"],
        "final_install_checks": ["hrv_verified"],
    },
)

CHECK_ACTION_HINTS = {
    "mic_always_on": "Collect fresh recorder-enabled rows with continuous unsilenced mic status and exact ADB dumpsys audio proof.",
    "battery_16h_profile": "Run a fresh 16-hour-profile field window with battery_runtime rows, adaptive non-mic cadence rows, and mic runtime proof.",
    "drive_account": "Collect Drive identity rows proving the OAuth account and no identity lookup blocker.",
    "drive_manifest_integrity": "Collect verified Drive manifest rows for health/audio/investigation uploads plus Agent Face JSON control-plane rows.",
    "drive_background_image": "Use the field-protocol Drive-only background payload and collect matching status metadata plus cached background bytes.",
    "movement_to_ability": "Collect trusted movement evidence; use explicit biking/exercise or strong inferred cycling for Zone 2 instead of wrist-motion-only rows.",
    "agent_executor_contract": "Collect live status/update rows proving Agent boss, watch employee, allowed autonomy, never-allowed behavior, and overlay reporting.",
    "watchface_decision_trace_contract": "Collect visible face/complication traces with fresh Drive-backed payload timing, visible lines, feedback keys, and decision evidence.",
    "agent_update_bundle": "Collect regular Agent update-bundle rows with standing directive names, required signals, and feedback keys.",
    "priority_feedback_learning": "Run the field-protocol priority-learning payloads and collect root/dynamic selected, lost, tie, protected, and mic-preempt feedback.",
    "live_heart_rate": "Collect fresh accepted heart-rate presentation rows or explicit source diagnostics.",
    "hrv_to_ability": "For Watch5, collect accepted RMSSD plus Samsung HEART_RATE_CONTINUOUS tracker-start and IBI sample evidence.",
}

REQUIREMENT_ACTION_HINTS = {
    "agent_intelligence_dashboard": "Regenerate the pipeline from fresh exports until every dashboard item report is pass or acceptable warn.",
    "required_watch_families": "Run fresh post-install exports for both Pixel Watch and Galaxy Watch5 Pro until both family rows are present and ready.",
    "item_2_mic_contract": "Prove always-on microphone continuity and exact unsilenced runtime capture after final install.",
    "item_3_adaptive_battery": "Prove the 16-hour battery governor from field drain data while preserving the always-on mic.",
    "item_4_capability_layer": "Collect capability maps for each watch family, including mic, Drive, HR, movement, background, and Watch5 HRV.",
    "item_5_drive_manifest": "Collect Drive upload/download manifest integrity and Drive-only Agent Face background proof.",
    "item_6_personal_physiology": "Collect physiology baseline, confidence, movement context, and HRV-scored stress evidence.",
    "item_7_movement_cycling": "Collect real cycling or trusted movement evidence and Zone 2 overlay/feedback rows.",
    "item_8_agent_feedback_loop": "Collect Agent update bundles, decision traces, priority feedback, and overlay audit rows.",
    "final_install_validation": "Run final install evidence with ADB probes, watchface tap proof, unsilenced mic proof, Drive background proof, and Watch5 HRV proof.",
    "tests_and_build": "Regenerate canonical final-local-gate command evidence for the current Git HEAD.",
}

FINAL_INSTALL_CHECK_ACTION_HINTS = {
    "adb_connect_failed": "Fix wireless ADB pairing/port reachability first: confirm the current IP:port, re-enable wireless debugging if the port rotated, run bounded `adb connect`, then rerun final install evidence before accepting any runtime facts.",
    "missing_serial": "Provide the watch ADB serial/IP:port and rerun final install evidence; final proof cannot use manual runtime confirmations.",
    "adb_unreachable": "Reconnect or re-enable wireless debugging for the watch, then rerun final install evidence with ADB probes and tap proof.",
    "installed": "Install the ClawHark app APK on the watch and prove it with ADB package evidence.",
    "watchface_package_installed": "Install the ClawHark WFF package and prove it separately from the app APK.",
    "package_versions_current": "Reinstall the current app and WFF APKs; final proof must show both installed package versions match this Gradle build.",
    "watchface_selected": "Select the ClawHark WFF face and prove the selected face with ADB wallpaper/runtime evidence.",
    "tested": "Collect a fresh post-install export for this watch and rerun the pipeline against it.",
    "mic_unsilenced": "Prove an active unsilenced ClawHark MIC session with status bridge and dumpsys audio evidence.",
    "drive_upload_verified": "Collect verified Drive manifest rows from the post-install export.",
    "watchface_opens_clawhark": "Tap the watchface and prove ClawHark opens from the selected face.",
    "agent_executor_contract_verified": "Prove the live Agent boss/watch employee executor contract through ADB status.",
    "watchface_decision_trace_verified": "Prove the live watchface decision trace is Drive-backed, fresh, visible, and learnable.",
    "agent_drive_payload_verified": "Prove the live Drive-backed Agent payload fingerprint and marker metadata.",
    "agent_watchface_plan_verified": "Prove at least three Agent-authored watchface lines from the live Drive payload.",
    "agent_drive_background_verified": "Prove the requested Drive background metadata and cached background bytes match.",
    "hrv_verified": "For Watch5, prove accepted RMSSD from live ADB status or from a ready post-install pipeline whose Watch5 row and readiness matrix are ready; tracker-start and IBI sample diagnostics must back the HRV proof, not capability support alone.",
    "post_install_pipeline_overall_ready": "Keep the machine-derived device component proof, collect the missing field/export evidence, and rerun the post-install export pipeline until the readiness matrix is ready.",
    "overall_ready_false": "Keep any clean final-install component proof, collect fresh post-install field exports, and rerun the pipeline until the accepted manifest is overall_ready=true.",
    "pipeline_overall_ready": "Keep any clean final-install component proof, collect fresh post-install field exports, and rerun the pipeline until the accepted manifest is overall_ready=true.",
    "path_mismatch": "Use final-install evidence generated from the exact pipeline manifest now being audited; do not mix manifests from different runs.",
    "sha256_mismatch": "Do not reuse final-install evidence after rebuilding or mutating the accepted pipeline; rebuild the pipeline, generate final-install evidence pinned to that exact manifest, then run acceptance with --pipeline-dir.",
}

FINAL_INSTALL_CHECK_PREFIX_ACTION_HINTS = {
    "post_install_pipeline_manifest:overall_ready_false": "Keep the machine-derived device component proof; the referenced post-install pipeline is not ready yet. Collect the missing field evidence, rerun the pipeline until overall_ready=true, then regenerate final-install evidence pinned to that ready manifest.",
    "post_install_pipeline_manifest:": "Do not reuse final-install evidence after rebuilding or mutating the accepted pipeline; regenerate final-install evidence against the exact pipeline manifest now being audited.",
}

FINAL_INSTALL_PROOF_BLOCKER_FIELDS = {
    "package_versions_current": "adb_probe.package_version_blockers",
    "agent_executor_contract_verified": "adb_probe.agent_executor_contract_blockers",
    "watchface_decision_trace_verified": "adb_probe.watchface_decision_trace_blockers",
    "agent_drive_payload_verified": "adb_probe.agent_drive_payload_blockers",
    "agent_watchface_plan_verified": "adb_probe.agent_watchface_plan_blockers",
    "agent_drive_background_verified": "adb_probe.agent_drive_background_blockers",
    "hrv_verified": "adb_probe.hrv_blockers",
}

DRIVE_DISPATCH_FINAL_INSTALL_CHECKS = {
    "agent_drive_payload_verified",
    "agent_watchface_plan_verified",
    "agent_drive_background_verified",
}

FINAL_INSTALL_PREFLIGHT_CHECK_PRIORITY = [
    "missing_serial",
    "adb_connect_failed",
    "adb_unreachable",
]

COMPLETION_EVIDENCE_CONTRACTS = {
    "agent_intelligence_dashboard": {
        "event_types": [
            "agent_intelligence_dashboard",
            "agent_next_runtime_evidence",
            "completion_audit",
        ],
        "required_fields": [
            "overall_ready_for_agent_planning",
            "item_reports",
            "agent_skill_pack",
            "agent_regular_planning_cycle",
        ],
        "success_criteria": [
            "dashboard exists as an accepted pipeline artifact",
            "every item 2-8 report is pass or acceptable warn",
            "Agent skill pack and regular planning cycle are valid",
        ],
    },
    "required_watch_families": {
        "event_types": ["multi_watch_readiness", "watch_summary", "feedback_packet"],
        "required_fields": [
            "required_families",
            "family",
            "label",
            "ready",
            "missing_required_families",
            "failed_watches",
        ],
        "success_criteria": [
            "Pixel Watch and Galaxy Watch5 Pro rows are both present",
            "family-specific readiness is evaluated for each watch",
            "no required family is missing from the accepted export",
            "no required watch row has failed readiness checks",
        ],
    },
    "item_2_mic_contract": {
        "event_types": [
            "mic_heartbeat",
            "runtime_gap_diagnostic",
            "health_snapshot",
            "battery_runtime",
            "final_install_evidence",
        ],
        "required_fields": [
            "recorder_enabled",
            "recording",
            "mic_session_active",
            "mic_silenced_by_system",
            "mic_contract_capturing",
            "mic_audio_dumpsys_verified",
            "runtime_gap_ms",
            "runtime_gap_exceeds_mic_continuity_limit",
        ],
        "success_criteria": [
            "microphone is continuously recording when recorder is enabled",
            "ADB dumpsys audio proves the ClawHark MIC session is unsilenced",
            "battery governor never duty-cycles microphone capture",
        ],
    },
    "item_3_adaptive_battery": {
        "event_types": ["battery_runtime", "health_snapshot", "drive_transfer_attribution", "agent_battery_simulation"],
        "required_fields": [
            "battery_profile_name",
            "battery_drain_percent_per_hour",
            "battery_projected_runtime_meets_target",
            "battery_attribution_schema_version",
            "battery_attribution_confidence",
            "battery_attribution_total_drain_percent_per_hour",
            "battery_attribution_audio_percent_per_hour",
            "battery_attribution_upload_percent_per_hour",
            "battery_attribution_health_sensors_percent_per_hour",
            "battery_attribution_render_percent_per_hour",
            "battery_attribution_idle_percent_per_hour",
            "drive_transfer_session_bytes",
            "drive_transfer_session_battery_delta_percent",
            "adaptive_battery_interval_rows",
            "adaptive_battery_mic_always_on_true",
        ],
        "success_criteria": [
            "observed drain projects at least 16 hours",
            "only non-mic cadence changes under battery pressure",
            "simulation and field rows agree on microphone preservation",
        ],
    },
    "item_4_capability_layer": {
        "event_types": ["health_snapshot", "availability", "watch_summary", "feedback_packet"],
        "required_fields": [
            "watch_family",
            "capability_microphones",
            "capability_drive_sync",
            "capability_live_heart_rate",
            "capability_live_hrv",
            "capability_movement",
        ],
        "success_criteria": [
            "capabilities are reported per watch family",
            "Watch5 HRV is capability-aware and evidence-backed",
            "Pixel and Watch5 differences are explicit rather than silently ignored",
        ],
    },
    "item_5_drive_manifest": {
        "event_types": ["drive_manifest", "drive_transfer_attribution", "dynamic_face", "complication_insight"],
        "required_fields": [
            "drive_manifest_verified",
            "drive_manifest_local_sha256",
            "drive_manifest_remote_sha256",
            "drive_transfer_session_operation",
            "drive_transfer_session_bytes",
            "agent_face_control_plane_verified",
            "agent_face_background_drive_file_name",
        ],
        "success_criteria": [
            "Drive upload/download rows verify file identity and integrity",
            "Agent Face payload remains Drive-backed",
            "background image proof comes from Drive metadata and cached bytes only",
        ],
    },
    "item_6_personal_physiology": {
        "event_types": ["heart_rate", "hrv_rmssd", "stress", "motion_summary", "health_snapshot"],
        "required_fields": [
            "physiology_confidence",
            "physiology_evidence",
            "stress_component_weights",
            "stress_hrv_score",
            "stress_score_blended_with_prior",
            "stress_prior_score",
            "stress_prior_weight",
            "stress_prior_age_ms",
            "movement_mode",
            "recovery_context",
        ],
        "success_criteria": [
            "stress uses HR, HRV where available, movement, and confidence weights",
            "low-confidence HRV remains available to Agent with reduced weight",
            "watch display stays conservative when baseline maturity is incomplete",
        ],
    },
    "item_7_movement_cycling": {
        "event_types": ["user_activity", "motion_summary", "daily_metric", "dynamic_face", "stress"],
        "required_fields": [
            "trusted_cycling_context",
            "trusted_cycling_context_rows",
            "explicit_biking_rows",
            "cycling_inferred_evidence_rows",
            "biking_hr",
            "zone2_exact_heart_rate_rows",
            "zone2_target_band_rows",
            "zone2_guidance_rows",
            "zone2_payload_target_rows",
            "zone2_overlay_feedback",
            "false_positive_risk",
        ],
        "success_criteria": [
            "cycling uses explicit or strong inferred evidence instead of wrist noise",
            "Zone 2 face rows show exact HR and zone status during trusted cycling",
            "stress warnings are suppressed or reframed during trusted cycling",
        ],
    },
    "item_8_agent_feedback_loop": {
        "event_types": [
            "agent_update_bundle",
            "watchface_decision_trace",
            "agent_overlay_audit",
            "dynamic_face",
            "complication_insight",
        ],
        "required_fields": [
            "agent_update_bundle_standing_directive_names",
            "watchface_decision_trace_agent_is_authority",
            "watchface_decision_trace_payload_drive_backed",
            "agent_face_priority_feedback_events",
            "watch_executor_must_report_overlay",
        ],
        "success_criteria": [
            "Agent receives regular update bundles and priority feedback",
            "visible face and complication states are traceable to Agent or a bounded overlay",
            "watch remains executor-only and reports every local exception",
        ],
    },
    "final_install_validation": {
        "event_types": ["final_install_evidence", "adb_probe", "multi_watch_readiness"],
        "required_fields": [
            "adb_reachable",
            "installed",
            "watchface_package_installed",
            "package_versions_current",
            "watchface_selected",
            "mic_unsilenced",
            "agent_drive_payload_verified",
            "watchface_decision_trace_verified",
            "hrv_verified",
        ],
        "success_criteria": [
            "ADB reaches every required watch before runtime facts are accepted",
            "app, WFF, tap-to-open, mic, Drive, background, and trace proof are machine-derived",
            "Watch5 HRV is proven by accepted RMSSD plus tracker/IBI diagnostics",
        ],
    },
    "tests_and_build": {
        "event_types": ["command_evidence"],
        "required_fields": [
            "preset",
            "repo_state.git_head",
            "repo_state.worktree_fingerprint",
            "commands",
            "all_passed",
        ],
        "success_criteria": [
            "canonical final-local-gate command evidence was generated for the current Git HEAD",
            "debug unit tests, assembleDebug, py_compile, and git diff --check all passed",
            "worktree fingerprint is clean and matches the audited repository",
        ],
    },
}

FINAL_RUNTIME_PHASES = [
    "Generate command evidence for the current Git HEAD.",
    "Run the field-protocol install commands once at the final deployment point.",
    "Upload the field-protocol Drive payloads for background, priority feedback, mic safety, and cycling Zone 2 phases.",
    "Collect fresh Pixel and Watch5 exports after install.",
    "Run the export pipeline on those fresh exports with command evidence and field protocol attached.",
    "Run final install evidence with ADB probe, tap-watchface, mic, Drive, background, and Watch5 HRV checks.",
    "Run acceptance and replay verification against the same pinned pipeline.",
]

DASHBOARD_EVIDENCE_CONTRACTS = {
    "item_2_feedback_dashboard": {
        "event_types": [
            "watchface_decision_trace",
            "agent_update_bundle",
            "dynamic_face",
            "complication_insight",
            "agent_overlay_audit",
        ],
        "required_fields": [
            "watchface_decision_trace_agent_is_authority",
            "watchface_decision_trace_feedback_key",
            "watchface_decision_trace_evidence_present",
            "watchface_decision_trace_visible_line_count",
            "watchface_decision_trace_payload_drive_backed",
            "agent_update_bundle_feedback_key",
            "agent_face_priority_feedback_events",
            "agent_overlay_audit_schema_version",
        ],
        "feedback_keys": [
            "directive-multi-watch-data-completeness",
            "directive-drive-control-plane-integrity",
        ],
        "success_criteria": [
            "watchface_decision_trace rows exist for dynamic face and complication surfaces",
            "visible lines and feedback keys let Agent learn from what the watch showed",
            "Drive-backed payload rows are fresh and not expired",
        ],
    },
    "item_3_personalized_physiology_baselines": {
        "event_types": [
            "heart_rate",
            "hrv_rmssd",
            "stress",
            "user_activity",
            "motion_summary",
            "health_snapshot",
        ],
        "required_fields": [
            "physiology_confidence",
            "physiology_evidence",
            "stress_component_weights",
            "stress_hrv_score",
            "stress_hrv_weight",
            "stress_hrv_quality_weight",
            "stress_hrv_diagnostic_adjustment",
            "stress_signal_alignment",
            "stress_prior_score",
            "stress_prior_weight",
            "stress_prior_age_ms",
            "movement_mode",
            "recovery_context",
        ],
        "feedback_keys": ["directive-sensor-quality-and-stress"],
        "success_criteria": [
            "physiology confidence becomes positive without hiding low-confidence evidence",
            "stress includes HR, HRV where supported, EDA where available, and movement context",
            "baseline maturity is sufficient for conservative Agent interpretation",
        ],
    },
    "item_4_sensor_quality_scoring": {
        "event_types": [
            "health_snapshot",
            "availability",
            "heart_rate",
            "hrv_rmssd",
            "samsung_heart_rate_continuous",
            "samsung_raw_sensor_probe",
            "motion_summary",
            "drive_manifest",
            "battery_runtime",
        ],
        "required_fields": [
            "heart_rate_quality",
            "samsung_heart_rate_tracker_started",
            "samsung_heart_rate_continuous_clean_ibi_count",
            "samsung_raw_sensor_probe_ref_at_ms",
            "accepted_hrv_or_capability_gap",
            "hrv_quality",
            "hrv_sample_quality",
            "hrv_clean_rr_count",
            "hrv_raw_rr_count",
            "hrv_low_confidence_rr_count",
            "hrv_rmssd_rejected_reason",
            "clears_accepted_hrv",
            "previous_hrv_rmssd_ms",
            "stress_hrv_quality_weight",
            "movement_mode",
            "drive_last_success",
            "mic_session_active",
        ],
        "feedback_keys": [
            "directive-sensor-quality-and-stress",
            "directive-multi-watch-data-completeness",
        ],
        "success_criteria": [
            "weak stream scores recover or are explained by a capability gap",
            "Watch5 HRV uses accepted RMSSD/IBI packets, not support flags alone",
            "mic, Drive, HR, movement, and battery streams are scored together",
        ],
    },
    "item_5_per_watch_battery_energy_model": {
        "event_types": [
            "battery_runtime",
            "health_snapshot",
            "mic_heartbeat",
            "runtime_gap_diagnostic",
            "drive_manifest",
            "drive_transfer_attribution",
        ],
        "required_fields": [
            "battery_profile_name",
            "battery_drain_percent_per_hour",
            "battery_projected_runtime_meets_target",
            "battery_attribution_schema_version",
            "battery_attribution_confidence",
            "battery_attribution_total_drain_percent_per_hour",
            "battery_attribution_audio_percent_per_hour",
            "battery_attribution_upload_percent_per_hour",
            "battery_attribution_health_sensors_percent_per_hour",
            "battery_attribution_render_percent_per_hour",
            "battery_attribution_idle_percent_per_hour",
            "drive_transfer_session_bytes",
            "drive_transfer_session_battery_drain_percent_per_hour",
            "agent_face_render_interval_ms",
            "main_activity_refresh_ms",
            "display_cadence_status",
            "display_cadence_blockers",
            "upload_trickle_status",
            "upload_ceiling_status",
            "upload_ceiling_proven_30m_upload_ceiling",
            "recording_upload_budget_rows",
            "recording_upload_strategy",
            "recording_upload_trickle_interval_ms",
            "health_upload_interval_ms",
            "investigation_upload_interval_ms",
            "agent_face_sync_interval_ms",
            "recording_upload_batch_limit",
            "recording_upload_last_batch_attempted",
            "drive_transfer_recording_upload_rows",
            "legacy_recording_upload_manifest_rows",
            "legacy_recording_upload_manifest_bytes",
            "health_jsonl_bytes_per_hour",
            "health_jsonl_events_per_hour",
            "health_jsonl_budget_status",
            "health_jsonl_top_event_rates",
            "health_jsonl_top_event_bytes",
            "health_jsonl_event_bytes_by_type",
            "runtime_gap_diagnostic_rows",
            "runtime_gap_diagnostic_channels",
            "runtime_gap_diagnostic_reasons",
            "runtime_gap_ms",
            "runtime_gap_expected_intervals_missed",
            "runtime_gap_mic_max_gap_ms",
            "runtime_gap_global_max_gap_ms",
            "charging_sensor_suppression_status",
            "battery_simulation_charging_sensor_suppression_proven",
            "battery_simulation_charging_sensor_suppression_blockers",
            "adaptive_battery_non_mic_sensor_tracking_false",
            "adaptive_battery_charging_sensor_suppressed_true",
            "health_evidence_compaction_version",
            "health_evidence_compaction_omitted_sources",
            "adaptive_battery_interval_rows",
            "adaptive_battery_mic_always_on_true",
            "mic_session_active",
            "mic_silenced_by_system",
        ],
        "feedback_keys": ["directive-battery-16h", "directive-always-on-microphone"],
        "success_criteria": [
            "16 hour projection is based on observed drain, not nominal settings",
            "Agent Face and main activity presentation cadence is proven at 60 seconds or slower",
            "recording uploads prove trickle-budgeted batch limits and transfer attribution",
            "adaptive governor changes only non-mic cadence under battery pressure",
            "always-on microphone remains active and unsilenced through the battery plan",
            "runtime gaps are either below the mic continuity limit or diagnosed explicitly",
        ],
    },
    "item_6_stronger_cycling_detection": {
        "event_types": [
            "user_activity",
            "motion_summary",
            "daily_metric",
            "dynamic_face",
            "complication_insight",
            "stress",
        ],
        "required_fields": [
            "trusted_cycling_context",
            "trusted_cycling_context_rows",
            "explicit_biking_rows",
            "cycling_inferred_evidence_rows",
            "zone2_runtime_rows",
            "zone2_exact_heart_rate_rows",
            "zone2_target_band_rows",
            "zone2_guidance_rows",
            "zone2_payload_target_rows",
            "zone2_overlay_feedback",
            "accepted_heart_rate",
            "stress_exercise_blocked_rows",
            "false_positive_risk",
            "false_positive_risk_reasons",
            "generic_active_rows",
            "executor_generic_active_rows",
        ],
        "feedback_keys": ["directive-cycling-zone-2"],
        "success_criteria": [
            "cycling state is explicit or strongly inferred from multiple movement channels",
            "face switches to Zone 2 coaching with exact HR, zone status, target band, and Agent payload target evidence",
            "stress warnings are suppressed or reframed during trusted cycling",
        ],
    },
    "item_7_data_completeness_audit": {
        "event_types": [
            "health_snapshot",
            "battery_runtime",
            "drive_manifest",
            "dynamic_face",
            "complication_insight",
            "agent_update_bundle",
            "stress",
        ],
        "required_fields": [
            "watch_family",
            "expected_required_signals",
            "observed_signals",
            "missing_required_signals",
            "capability_watch_families",
            "capability_live_heart_rate",
            "capability_movement",
        ],
        "feedback_keys": ["directive-multi-watch-data-completeness"],
        "success_criteria": [
            "Pixel and Watch5 satisfy their own family-specific required signal sets",
            "missing data is reported as capability-aware rather than silently ignored",
            "fresh exports can be audited without reading app source",
        ],
    },
    "item_8_drive_control_plane_integrity": {
        "event_types": [
            "drive_manifest",
            "dynamic_face",
            "complication_insight",
            "agent_update_bundle",
        ],
        "required_fields": [
            "agent_face_control_plane_verified",
            "agent_face_control_plane",
            "payload_fingerprint_declared_true",
            "payload_fingerprint_verified_true",
            "marker_payload_sha256_rows",
            "marker_payload_bytes_rows",
            "payload_schema_versions.1",
            "decision_authorities.Agent",
            "watch_roles.executor_only",
            "control_planes.Drive",
            "executor_boundaries.execute_agent_with_jit_overlay_and_safety_feedback",
            "standing_directive_required_signals",
            "standing_directive_feedback_keys",
            "drive_root_search_present",
            "drive_root_duplicate_name_count",
            "drive_root_blockers",
            "drive_root_cleanup_plan",
            "active_command_manifest",
            "active_command_manifest.status",
            "active_command_manifest.ready",
            "active_command_manifest.agent_face_json.local_sha256",
            "agent_face_rejection",
            "agent_face_rejection.present",
            "agent_face_json_drive_search_count",
            "agent_face_json_size_matches_latest_drive_search",
            "latest_agent_face_json_drive_file_id",
            "agent_face_contract_valid",
            "oversize_background_files",
            "referenced_background_drive_search_count",
            "referenced_background_size_matches_latest_drive_search",
            "latest_referenced_background_drive_file_id",
            "latest_referenced_background_drive_size_bytes",
        ],
        "feedback_keys": ["directive-drive-control-plane-integrity"],
        "success_criteria": [
            "Agent remains the decision authority and Drive remains the control plane",
            "watch executes payloads and may only add just-in-time safety/body overlays",
            "background image evidence is Drive-backed and never bundled locally",
            "Drive root has exactly one active signed agent_face.json command and unique background names",
            "no current on-watch Agent Face payload rejection marker is present",
        ],
    },
}

WATCH_CHECK_EVIDENCE_CONTRACTS = {
    "mic_always_on": {
        "event_types": ["mic_heartbeat", "runtime_gap_diagnostic", "health_snapshot", "battery_runtime"],
        "required_fields": [
            "recorder_enabled",
            "recording",
            "audio_session_id",
            "audio_record_active",
            "mic_hardware_active",
            "mic_session_active",
            "mic_silenced_by_system",
            "mic_contract_capturing",
            "runtime_gap_ms",
            "runtime_gap_exceeds_mic_continuity_limit",
        ],
        "success_criteria": [
            "recorder remains enabled and recording",
            "active MIC session is observable and unsilenced",
            "no evidence gap exceeds the always-on microphone contract",
        ],
    },
    "battery_16h_profile": {
        "event_types": ["battery_runtime", "health_snapshot", "drive_manifest", "drive_transfer_attribution"],
        "required_fields": [
            "battery_profile_name",
            "battery_drain_percent_per_hour",
            "battery_projected_runtime_meets_target",
            "battery_target_max_drain_percent_per_hour",
            "battery_attribution_schema_version",
            "battery_attribution_confidence",
            "battery_attribution_total_drain_percent_per_hour",
            "battery_attribution_audio_percent_per_hour",
            "battery_attribution_upload_percent_per_hour",
            "battery_attribution_health_sensors_percent_per_hour",
            "battery_attribution_render_percent_per_hour",
            "battery_attribution_idle_percent_per_hour",
            "drive_transfer_session_bytes",
            "drive_transfer_session_battery_delta_percent",
            "adaptive_battery_interval_rows",
            "adaptive_battery_mic_always_on_true",
            "recording_upload_interval_ms",
            "health_upload_interval_ms",
        ],
        "success_criteria": [
            "projected runtime is at least 16 hours from observed drain",
            "battery pressure changes only non-mic work cadence",
            "always-on microphone fields remain healthy throughout the profile",
        ],
    },
    "drive_account": {
        "event_types": ["drive_manifest", "health_snapshot"],
        "required_fields": [
            "drive_account_email",
            "drive_account_permission_id",
            "drive_account_identity_at_ms",
            "drive_account_identity_error_kind",
            "drive_last_success",
        ],
        "success_criteria": [
            "OAuth identity is present and stable",
            "Drive identity lookup has no active blocker",
        ],
    },
    "drive_manifest_integrity": {
        "event_types": ["drive_manifest", "drive_transfer_attribution"],
        "required_fields": [
            "drive_manifest_kind",
            "drive_manifest_verified",
            "drive_manifest_operation",
            "drive_manifest_drive_file_id",
            "drive_manifest_local_sha256",
            "drive_manifest_remote_sha256",
            "drive_manifest_error_kind",
            "drive_transfer_session_operation",
            "drive_transfer_session_bytes",
        ],
        "success_criteria": [
            "upload/download manifest rows verify successfully",
            "failed or unverified manifest rows are absent from the accepted field window",
        ],
    },
    "drive_background_image": {
        "event_types": ["drive_manifest", "dynamic_face", "complication_insight"],
        "required_fields": [
            "agent_face_background_drive_file_name",
            "background_metadata_drive_file_name",
            "background_metadata_drive_size_bytes",
            "background_metadata_cached_at_ms",
            "background_file_bytes",
            "agent_drive_background_verified",
        ],
        "success_criteria": [
            "background request comes from Drive payload only",
            "cached background bytes match Drive metadata",
            "no app-bundled local background is accepted as proof",
        ],
    },
    "movement_to_ability": {
        "event_types": ["user_activity", "motion_summary", "daily_metric", "stress"],
        "required_fields": [
            "movement_mode",
            "activity_state",
            "exercise_type",
            "trusted_cycling_context",
            "trusted_cycling_context_rows",
            "cycling_inferred_evidence_rows",
            "false_positive_risk",
        ],
        "success_criteria": [
            "still, passive, active, and cycling states are distinguishable",
            "cycling requires explicit exercise/activity or strong inferred movement evidence",
        ],
    },
    "agent_executor_contract": {
        "event_types": ["health_snapshot", "dynamic_face", "complication_insight", "agent_update_bundle"],
        "required_fields": [
            "agent_is_boss",
            "watch_is_employee",
            "watch_executor_role",
            "agent_execution_owner",
            "agent_execution_outcome",
            "watch_executor_allowed_autonomy",
            "watch_executor_never_allowed",
            "watch_executor_must_report_overlay",
        ],
        "success_criteria": [
            "Agent remains the decision authority",
            "watch only executes or adds bounded just-in-time overlays",
            "overlay and safety preemption facts are reported back to Agent",
        ],
    },
    "watchface_decision_trace_contract": {
        "event_types": ["dynamic_face", "complication_insight", "agent_overlay_audit"],
        "required_fields": [
            "watchface_decision_trace_agent_is_authority",
            "watchface_decision_trace_surface",
            "watchface_decision_trace_visible_line_count",
            "watchface_decision_trace_feedback_key",
            "watchface_decision_trace_payload_drive_backed",
            "watchface_decision_trace_evidence_present",
        ],
        "success_criteria": [
            "visible face and complication states have decision traces",
            "trace includes visible lines, feedback key, evidence, and Drive-backed payload timing",
        ],
    },
    "agent_update_bundle": {
        "event_types": ["agent_update_bundle"],
        "required_fields": [
            "agent_update_bundle_schema_version",
            "agent_update_bundle_role",
            "agent_update_bundle_target",
            "agent_update_bundle_standing_directive_names",
            "agent_update_bundle_standing_directive_required_signals",
            "agent_update_bundle_standing_directive_feedback_keys",
        ],
        "success_criteria": [
            "regular update bundle is emitted for Agent",
            "standing directive names, required signals, and feedback keys are complete",
        ],
    },
    "priority_feedback_learning": {
        "event_types": ["dynamic_face", "complication_insight"],
        "required_fields": [
            "agent_face_priority_feedback_schema_version",
            "agent_face_priority_feedback_events",
            "feedback_key",
            "decision_signature",
            "target",
            "outcome",
            "priority_margin",
        ],
        "success_criteria": [
            "Agent receives selected/lost/tie/protected/mic-preempt feedback",
            "feedback events are signed and include target/outcome/margin context",
        ],
    },
    "live_heart_rate": {
        "event_types": ["heart_rate", "health_snapshot"],
        "required_fields": [
            "heart_rate_bpm",
            "heart_rate_sample_quality",
            "heart_rate_source",
            "heart_rate_age_ms",
            "health_services_measure_data_types",
        ],
        "success_criteria": [
            "heart rate updates are fresh without opening ClawHark",
            "stale or low-quality HR is rejected or downgraded in stress reasoning",
        ],
    },
    "hrv_to_ability": {
        "event_types": ["hrv_rmssd", "samsung_heart_rate_continuous", "health_snapshot"],
        "required_fields": [
            "hrv_rmssd_ms",
            "hrv_quality",
            "hrv_sample_quality",
            "hrv_clean_rr_count",
            "hrv_raw_rr_count",
            "hrv_low_confidence_rr_count",
            "hrv_rmssd_rejected_reason",
            "clears_accepted_hrv",
            "previous_hrv_rmssd_ms",
            "stress_hrv_quality_weight",
            "stress_hrv_diagnostic_adjustment",
            "samsung_heart_rate_tracker_started",
            "samsung_heart_rate_continuous_clean_ibi_count",
            "samsung_heart_rate_continuous_ibi_samples_seen",
            "stress_hrv_weight",
        ],
        "success_criteria": [
            "Watch5 HRV comes from accepted RMSSD/IBI runtime evidence",
            "low-confidence HRV is retained for Agent with reduced stress weight",
            "capability support alone never counts as HRV proof",
        ],
    },
}

FIELD_PROOF_SOURCE_TRACKER = agent_field_proof_contract.FIELD_PROOF_SOURCE_TRACKER

FIELD_PROOF_REQUIREMENTS = agent_field_proof_contract.FIELD_PROOF_REQUIREMENTS


AGENT_SCOPE_BY_COMPLETION_REQUIREMENT = {
    "agent_intelligence_dashboard": [
        "item_2_always_on_microphone",
        "item_3_adaptive_battery_governor",
        "item_4_device_capability_layer",
        "item_5_drive_sync_manifest",
        "item_6_personal_physiology_engine",
        "item_7_movement_cycling_modes",
        "item_8_agent_feedback_loop",
    ],
    "required_watch_families": [
        "item_4_device_capability_layer",
        "item_8_agent_feedback_loop",
    ],
    "item_2_mic_contract": ["item_2_always_on_microphone"],
    "item_3_adaptive_battery": [
        "item_2_always_on_microphone",
        "item_3_adaptive_battery_governor",
    ],
    "item_4_capability_layer": ["item_4_device_capability_layer"],
    "item_5_drive_manifest": ["item_5_drive_sync_manifest"],
    "item_6_personal_physiology": ["item_6_personal_physiology_engine"],
    "item_7_movement_cycling": ["item_7_movement_cycling_modes"],
    "item_8_agent_feedback_loop": ["item_8_agent_feedback_loop"],
    "final_install_validation": [
        "item_2_always_on_microphone",
        "item_3_adaptive_battery_governor",
        "item_4_device_capability_layer",
        "item_5_drive_sync_manifest",
        "item_6_personal_physiology_engine",
        "item_7_movement_cycling_modes",
        "item_8_agent_feedback_loop",
    ],
    "tests_and_build": ["item_8_agent_feedback_loop"],
}

AGENT_SCOPE_BY_DASHBOARD_ITEM = {
    "item_2_feedback_dashboard": ["item_8_agent_feedback_loop"],
    "item_3_personalized_physiology_baselines": ["item_6_personal_physiology_engine"],
    "item_4_sensor_quality_scoring": [
        "item_4_device_capability_layer",
        "item_6_personal_physiology_engine",
    ],
    "item_5_per_watch_battery_energy_model": [
        "item_2_always_on_microphone",
        "item_3_adaptive_battery_governor",
    ],
    "item_6_stronger_cycling_detection": ["item_7_movement_cycling_modes"],
    "item_7_data_completeness_audit": ["item_4_device_capability_layer"],
    "item_8_drive_control_plane_integrity": [
        "item_5_drive_sync_manifest",
        "item_8_agent_feedback_loop",
    ],
}

AGENT_SCOPE_BY_WATCH_CHECK = {
    "mic_always_on": ["item_2_always_on_microphone"],
    "battery_16h_profile": [
        "item_2_always_on_microphone",
        "item_3_adaptive_battery_governor",
    ],
    "drive_account": ["item_5_drive_sync_manifest"],
    "drive_manifest_integrity": ["item_5_drive_sync_manifest"],
    "drive_background_image": ["item_5_drive_sync_manifest"],
    "movement_to_ability": ["item_7_movement_cycling_modes"],
    "agent_executor_contract": ["item_8_agent_feedback_loop"],
    "watchface_decision_trace_contract": ["item_8_agent_feedback_loop"],
    "agent_update_bundle": ["item_8_agent_feedback_loop"],
    "priority_feedback_learning": ["item_8_agent_feedback_loop"],
    "live_heart_rate": [
        "item_4_device_capability_layer",
        "item_6_personal_physiology_engine",
    ],
    "hrv_to_ability": [
        "item_4_device_capability_layer",
        "item_6_personal_physiology_engine",
    ],
}

AGENT_SCOPE_BY_FINAL_INSTALL_CHECK = {
    "adb_connect_failed": ["item_4_device_capability_layer"],
    "adb_unreachable": ["item_4_device_capability_layer"],
    "missing_serial": ["item_4_device_capability_layer"],
    "installed": ["item_4_device_capability_layer"],
    "watchface_package_installed": ["item_4_device_capability_layer"],
    "package_versions_current": ["item_4_device_capability_layer"],
    "watchface_selected": ["item_4_device_capability_layer"],
    "tested": ["item_8_agent_feedback_loop"],
    "mic_unsilenced": ["item_2_always_on_microphone"],
    "drive_upload_verified": ["item_5_drive_sync_manifest"],
    "watchface_opens_clawhark": ["item_8_agent_feedback_loop"],
    "agent_executor_contract_verified": ["item_8_agent_feedback_loop"],
    "watchface_decision_trace_verified": ["item_8_agent_feedback_loop"],
    "agent_drive_payload_verified": ["item_5_drive_sync_manifest"],
    "agent_watchface_plan_verified": ["item_8_agent_feedback_loop"],
    "agent_drive_background_verified": ["item_5_drive_sync_manifest"],
    "hrv_verified": [
        "item_4_device_capability_layer",
        "item_6_personal_physiology_engine",
    ],
    "post_install_pipeline_overall_ready": [
        "item_4_device_capability_layer",
        "item_8_agent_feedback_loop",
    ],
    "overall_ready_false": [
        "item_4_device_capability_layer",
        "item_8_agent_feedback_loop",
    ],
    "pipeline_overall_ready": [
        "item_4_device_capability_layer",
        "item_8_agent_feedback_loop",
    ],
    "path_mismatch": ["item_8_agent_feedback_loop"],
    "sha256_mismatch": ["item_8_agent_feedback_loop"],
}

AGENT_SKILLS_BY_SCOPE_ITEM = {
    "item_2_always_on_microphone": ["battery_survival_planner"],
    "item_3_adaptive_battery_governor": ["battery_survival_planner"],
    "item_4_device_capability_layer": [
        "evidence_triage",
        "multi_watch_capability_router",
    ],
    "item_5_drive_sync_manifest": [
        "drive_payload_composer",
        "evidence_triage",
    ],
    "item_6_personal_physiology_engine": [
        "physiology_and_stress_interpreter",
        "multi_watch_capability_router",
    ],
    "item_7_movement_cycling_modes": [
        "movement_cycling_zone2_coach",
        "physiology_and_stress_interpreter",
    ],
    "item_8_agent_feedback_loop": [
        "drive_payload_composer",
        "evidence_triage",
    ],
}

AGENT_DIRECTIVES_BY_SCOPE_ITEM = {
    "item_2_always_on_microphone": ["directive-always-on-microphone"],
    "item_3_adaptive_battery_governor": [
        "directive-battery-16h",
        "directive-always-on-microphone",
    ],
    "item_4_device_capability_layer": [
        "directive-multi-watch-data-completeness",
        "directive-sensor-quality-and-stress",
    ],
    "item_5_drive_sync_manifest": ["directive-drive-control-plane-integrity"],
    "item_6_personal_physiology_engine": ["directive-sensor-quality-and-stress"],
    "item_7_movement_cycling_modes": [
        "directive-cycling-zone-2",
        "directive-sensor-quality-and-stress",
    ],
    "item_8_agent_feedback_loop": [
        "directive-drive-control-plane-integrity",
        "directive-multi-watch-data-completeness",
    ],
}

AGENT_SKILLS_BY_EVENT_TYPE = {
    "adb_connect": ["evidence_triage", "multi_watch_capability_router"],
    "adb_get_state": ["evidence_triage", "multi_watch_capability_router"],
    "availability": ["evidence_triage", "multi_watch_capability_router"],
    "battery_runtime": ["battery_survival_planner"],
    "agent_battery_simulation": ["battery_survival_planner"],
    "agent_intelligence_dashboard": ["evidence_triage"],
    "agent_next_runtime_evidence": ["evidence_triage"],
    "agent_overlay_audit": ["evidence_triage", "drive_payload_composer"],
    "agent_update_bundle": ["evidence_triage", "drive_payload_composer"],
    "command_evidence": ["evidence_triage"],
    "completion_audit": ["evidence_triage"],
    "complication_insight": ["drive_payload_composer", "evidence_triage"],
    "daily_metric": ["movement_cycling_zone2_coach"],
    "drive_manifest": ["drive_payload_composer", "evidence_triage"],
    "drive_transfer_attribution": ["battery_survival_planner", "drive_payload_composer", "evidence_triage"],
    "dynamic_face": ["drive_payload_composer", "evidence_triage"],
    "feedback_packet": ["evidence_triage"],
    "final_install_evidence": ["evidence_triage"],
    "agent_drive_dispatch_manifest": ["drive_payload_composer", "evidence_triage"],
    "health_snapshot": ["evidence_triage", "multi_watch_capability_router"],
    "heart_rate": ["physiology_and_stress_interpreter"],
    "hrv_rmssd": ["physiology_and_stress_interpreter"],
    "motion_summary": ["movement_cycling_zone2_coach"],
    "multi_watch_readiness": ["evidence_triage", "multi_watch_capability_router"],
    "samsung_heart_rate_continuous": [
        "physiology_and_stress_interpreter",
        "multi_watch_capability_router",
    ],
    "stress": ["physiology_and_stress_interpreter"],
    "user_activity": ["movement_cycling_zone2_coach"],
    "watch_summary": ["evidence_triage", "multi_watch_capability_router"],
    "watchface_decision_trace": ["evidence_triage", "drive_payload_composer"],
}

AGENT_SKILL_OUTPUT_INTENTS = {
    "battery_survival_planner": "Choose non-mic battery cadence and field-collection focus while preserving always-on microphone capture.",
    "drive_payload_composer": "Compose or repair the next Drive control-plane payload, visible watchface lines, feedback key, and Drive-only background references.",
    "evidence_triage": "Prioritize missing proof, stale evidence, and operator/runtime collection steps before any completion claim.",
    "movement_cycling_zone2_coach": "Select cycling/Zone 2 collection or coaching payload details from trusted movement evidence only.",
    "multi_watch_capability_router": "Route proof gaps by watch family and capability so Pixel and Watch5 are held to their supported abilities.",
    "physiology_and_stress_interpreter": "Interpret HR, HRV, EDA where present, movement, recovery, quality, and decayed priors into confidence-aware physiology guidance.",
}


def main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--watch",
        action="append",
        default=[],
        metavar="LABEL=SOURCE",
        help="Watch label and war-log bundle or summary JSON path; repeat for each watch.",
    )
    parser.add_argument(
        "--summary-json",
        action="store_true",
        help="Treat every SOURCE as analyze_war_logs.py --json output.",
    )
    parser.add_argument(
        "--require-family",
        action="append",
        default=[],
        choices=("pixel_watch", "samsung_watch5_pro", "generic_wear_os"),
        help="Require a watch family in the multi-watch matrix.",
    )
    parser.add_argument(
        "--primary",
        help="Watch label whose feedback packet should drive the Agent handoff; defaults to the first watch.",
    )
    parser.add_argument(
        "--output-dir",
        type=Path,
        default=Path("build/agent-export-pipeline"),
        help="Directory where pipeline artifacts are written.",
    )
    parser.add_argument("--max-feedback-keys", type=int, default=8)
    parser.add_argument("--max-actions", type=int, default=8)
    parser.add_argument(
        "--verification-json",
        action="append",
        type=Path,
        default=[],
        help="Optional command/build proof JSON to include in completion_audit artifacts.",
    )
    parser.add_argument(
        "--install-evidence",
        type=Path,
        help=(
            "Optional final install evidence JSON to include in completion_audit artifacts. "
            "Do not use this when the evidence is pinned to this output directory's manifest; "
            "run completion audit or acceptance against the existing --pipeline-dir instead."
        ),
    )
    parser.add_argument(
        "--field-protocol",
        type=Path,
        help="Optional Agent field protocol directory or JSON to include in completion_audit artifacts.",
    )
    parser.add_argument("--strict", action="store_true", help="Exit non-zero when the matrix is not ready.")
    args = parser.parse_args(argv)

    if not args.watch:
        parser.error("at least one --watch LABEL=SOURCE is required")

    result = run_pipeline(
        watch_specs=args.watch,
        summary_json=args.summary_json,
        required_families=args.require_family or DEFAULT_REQUIRED_FAMILIES,
        primary_label=args.primary,
        output_dir=args.output_dir,
        max_feedback_keys=args.max_feedback_keys,
        max_actions=args.max_actions,
        verification_json_paths=args.verification_json,
        install_evidence_path=args.install_evidence,
        field_protocol_path=args.field_protocol,
    )
    print(json.dumps(result["manifest"], indent=2, sort_keys=True))
    return 1 if args.strict and not result["manifest"]["overall_ready"] else 0


def run_pipeline(
    *,
    watch_specs: list[str],
    summary_json: bool,
    required_families: list[str],
    primary_label: str | None,
    output_dir: Path,
    max_feedback_keys: int,
    max_actions: int,
    verification_json_paths: list[Path] | None = None,
    install_evidence_path: Path | None = None,
    field_protocol_path: Path | None = None,
) -> dict[str, Any]:
    reject_install_evidence_for_output_manifest(output_dir, install_evidence_path)
    output_dir.mkdir(parents=True, exist_ok=True)
    summaries_dir = output_dir / "summaries"
    feedback_dir = output_dir / "feedback"
    summaries_dir.mkdir(exist_ok=True)
    feedback_dir.mkdir(exist_ok=True)

    watches: list[dict[str, Any]] = []
    watch_reports: list[dict[str, Any]] = []
    feedback_packets: dict[str, dict[str, Any]] = {}
    for index, spec in enumerate(watch_specs):
        label, source = multi_watch_readiness.parse_watch_spec(spec)
        safe_label = safe_file_label(label)
        summary = multi_watch_readiness.load_summary(source, summary_json)
        summary_path = summaries_dir / f"{safe_label}.summary.json"
        write_json(summary_path, summary)

        feedback_packet = agent_feedback_packet.build_packet(
            summary,
            source,
            max_feedback_keys,
        )
        feedback_json_path = feedback_dir / f"{safe_label}.feedback.json"
        feedback_md_path = feedback_dir / f"{safe_label}.feedback.md"
        write_json(feedback_json_path, feedback_packet)
        feedback_md_path.write_text(agent_feedback_packet.render_markdown(feedback_packet))

        report = multi_watch_readiness.build_watch_report(label, source, summary)
        watch_reports.append(report)
        feedback_packets[label] = feedback_packet
        watches.append(
            {
                "label": label,
                "source": str(source),
                "family": report["family"],
                "summary_json": str(summary_path),
                "feedback_json": str(feedback_json_path),
                "feedback_markdown": str(feedback_md_path),
                "ready": bool(report["ready"]),
                "order": index,
            }
        )

    matrix = multi_watch_readiness.build_matrix(watch_reports, required_families)
    matrix_json_path = output_dir / "multi_watch_readiness.json"
    matrix_md_path = output_dir / "multi_watch_readiness.md"
    write_json(matrix_json_path, matrix)
    matrix_md_path.write_text(multi_watch_readiness.render_markdown(matrix))

    battery_simulation_watches = [
        {
            "label": watch["label"],
            "family": watch["family"],
            "source": watch["source"],
            "ready": watch["ready"],
            "summary": json.loads(Path(watch["summary_json"]).read_text()),
        }
        for watch in watches
    ]
    battery_simulation = agent_battery_simulation.build_simulation(
        watches=battery_simulation_watches,
        source={"kind": "pipeline", "path": str(output_dir)},
    )
    battery_simulation_json_path = output_dir / "agent_battery_simulation.json"
    battery_simulation_md_path = output_dir / "agent_battery_simulation.md"
    write_json(battery_simulation_json_path, battery_simulation)
    battery_simulation_md_path.write_text(
        agent_battery_simulation.render_markdown(battery_simulation)
    )

    selected_primary = primary_label or watches[0]["label"]
    if selected_primary not in feedback_packets:
        raise SystemExit(f"primary watch not found: {selected_primary}")
    handoff = agent_handoff.build_handoff(
        feedback_packets[selected_primary],
        matrix,
        max_actions,
    )
    handoff_json_path = output_dir / "agent_handoff.json"
    handoff_md_path = output_dir / "agent_handoff.md"

    dashboard_watches = [
        {
            "label": watch["label"],
            "family": watch["family"],
            "source": watch["source"],
            "ready": watch["ready"],
            "summary": json.loads(Path(watch["summary_json"]).read_text()),
        }
        for watch in watches
    ]
    intelligence_dashboard = agent_intelligence_dashboard.build_dashboard(
        watches=dashboard_watches,
        matrix=matrix,
        handoff=handoff,
        primary_label=selected_primary,
        source={"kind": "pipeline", "path": str(output_dir)},
        battery_simulation=battery_simulation,
    )
    dashboard_json_path = output_dir / "agent_intelligence_dashboard.json"
    dashboard_md_path = output_dir / "agent_intelligence_dashboard.md"
    write_json(dashboard_json_path, intelligence_dashboard)
    dashboard_md_path.write_text(
        agent_intelligence_dashboard.render_markdown(intelligence_dashboard)
    )
    dashboard_ready = bool(intelligence_dashboard.get("overall_ready_for_agent_planning"))

    handoff = agent_handoff.build_handoff(
        feedback_packets[selected_primary],
        matrix,
        max_actions,
        dashboard=intelligence_dashboard,
    )
    write_json(handoff_json_path, handoff)
    handoff_md_path.write_text(agent_handoff.render_markdown(handoff))
    archived_field_protocol_path = (
        archive_field_protocol(field_protocol_path, output_dir / "field_protocol")
        if field_protocol_path
        else None
    )

    battery_simulation_ready = bool(battery_simulation.get("overall_ready_for_field_test"))
    manifest = {
        "schema_version": 1,
        "role": "agent_export_pipeline_manifest",
        "overall_ready": bool(matrix["overall_ready"]) and dashboard_ready and battery_simulation_ready,
        "matrix_overall_ready": bool(matrix["overall_ready"]),
        "agent_intelligence_dashboard_status": intelligence_dashboard.get("overall_status"),
        "agent_intelligence_dashboard_ready": dashboard_ready,
        "agent_battery_simulation_status": battery_simulation.get("overall_status"),
        "agent_battery_simulation_ready": battery_simulation_ready,
        "primary_watch": selected_primary,
        "required_families": required_families,
        "missing_required_families": matrix["missing_required_families"],
        "failed_watches": matrix["failed_watches"],
        "output_dir": str(output_dir),
        "artifacts": {
            "multi_watch_readiness_json": str(matrix_json_path),
            "multi_watch_readiness_markdown": str(matrix_md_path),
            "agent_handoff_json": str(handoff_json_path),
            "agent_handoff_markdown": str(handoff_md_path),
            "agent_intelligence_dashboard_json": str(dashboard_json_path),
            "agent_intelligence_dashboard_markdown": str(dashboard_md_path),
            "agent_battery_simulation_json": str(battery_simulation_json_path),
            "agent_battery_simulation_markdown": str(battery_simulation_md_path),
        },
        "watches": watches,
    }
    if archived_field_protocol_path:
        manifest["artifacts"]["field_protocol_dir"] = str(archived_field_protocol_path)
        manifest["artifacts"]["field_protocol_json"] = str(
            archived_field_protocol_path / "field_protocol.json"
            if archived_field_protocol_path.is_dir()
            else archived_field_protocol_path
        )
        if archived_field_protocol_path.is_dir():
            manifest["artifacts"]["field_protocol_authority_pack_json"] = str(
                archived_field_protocol_path / agent_field_protocol.AUTHORITY_PACK_FILE_NAME
            )
            manifest["artifacts"]["field_protocol_skill_pack_json"] = str(
                archived_field_protocol_path / agent_field_protocol.SKILL_PACK_FILE_NAME
            )
            manifest["artifacts"]["field_protocol_drive_dispatch_manifest_json"] = str(
                archived_field_protocol_path / agent_field_protocol.DRIVE_DISPATCH_MANIFEST_FILE_NAME
            )
            manifest["artifacts"]["field_protocol_background_image_png"] = str(
                archived_field_protocol_path / agent_field_protocol.BACKGROUND_IMAGE_FILE_NAME
            )
    manifest_path = output_dir / "manifest.json"
    write_json(manifest_path, manifest)
    manifest["artifacts"]["manifest_json"] = str(manifest_path)
    write_json(manifest_path, manifest)

    completion_audit = agent_completion_audit.build_audit(
        pipeline_dir=output_dir,
        required_families=required_families,
        verification_json_paths=verification_json_paths or [],
        install_evidence_path=install_evidence_path,
        field_protocol_path=archived_field_protocol_path,
    )
    completion_json_path = output_dir / "completion_audit.json"
    completion_md_path = output_dir / "completion_audit.md"
    write_json(completion_json_path, completion_audit)
    completion_md_path.write_text(agent_completion_audit.render_markdown(completion_audit))
    manifest["completion_overall_complete"] = bool(completion_audit["overall_complete"])
    manifest["completion_failed_requirements"] = completion_audit["failed_requirements"]
    manifest["completion_unverified_requirements"] = completion_audit["unverified_requirements"]
    manifest["artifacts"]["completion_audit_json"] = str(completion_json_path)
    manifest["artifacts"]["completion_audit_markdown"] = str(completion_md_path)

    next_runtime_evidence = build_next_runtime_evidence_plan(
        output_dir=output_dir,
        watches=watches,
        matrix=matrix,
        dashboard=intelligence_dashboard,
        battery_simulation=battery_simulation,
        completion_audit=completion_audit,
        required_families=required_families,
        field_protocol_path=archived_field_protocol_path,
        verification_json_paths=verification_json_paths or [],
        install_evidence_path=install_evidence_path,
    )
    next_runtime_json_path = output_dir / "agent_next_runtime_evidence.json"
    next_runtime_md_path = output_dir / "agent_next_runtime_evidence.md"
    write_json(next_runtime_json_path, next_runtime_evidence)
    next_runtime_md_path.write_text(render_next_runtime_evidence_markdown(next_runtime_evidence))
    handoff = agent_handoff.build_handoff(
        feedback_packets[selected_primary],
        matrix,
        max_actions,
        dashboard=intelligence_dashboard,
        agent_work_order=dict_value(next_runtime_evidence.get("agent_work_order")),
        agent_skill_execution_plan=dict_value(next_runtime_evidence.get("agent_skill_execution_plan")),
    )
    write_json(handoff_json_path, handoff)
    handoff_md_path.write_text(agent_handoff.render_markdown(handoff))
    manifest["next_runtime_evidence_status"] = next_runtime_evidence["overall_status"]
    manifest["next_runtime_evidence_required_action_count"] = len(
        next_runtime_evidence["required_actions"]
    )
    manifest["artifacts"]["agent_next_runtime_evidence_json"] = str(next_runtime_json_path)
    manifest["artifacts"]["agent_next_runtime_evidence_markdown"] = str(next_runtime_md_path)
    write_json(manifest_path, manifest)
    return {
        "manifest": manifest,
        "matrix": matrix,
        "handoff": handoff,
        "battery_simulation": battery_simulation,
        "intelligence_dashboard": intelligence_dashboard,
        "feedback_packets": feedback_packets,
        "completion_audit": completion_audit,
        "next_runtime_evidence": next_runtime_evidence,
    }


def build_next_runtime_evidence_plan(
    *,
    output_dir: Path,
    watches: list[dict[str, Any]],
    matrix: dict[str, Any],
    dashboard: dict[str, Any],
    battery_simulation: dict[str, Any],
    completion_audit: dict[str, Any],
    required_families: list[str],
    field_protocol_path: Path | None,
    verification_json_paths: list[Path],
    install_evidence_path: Path | None,
) -> dict[str, Any]:
    completion_failed = string_list(completion_audit.get("failed_requirements"))
    completion_unverified = string_list(completion_audit.get("unverified_requirements"))
    watch_plans = [
        watch_next_runtime_plan(watch)
        for watch in list_value(matrix.get("watches"))
        if isinstance(watch, dict)
    ]
    include_dashboard_warnings = not bool(completion_audit.get("overall_complete"))
    dashboard_items = [
        item_next_runtime_plan(item)
        for item in list_value(dashboard.get("item_reports"))
        if isinstance(item, dict)
        and item.get("status") != "pass"
        and (item.get("status") != "warn" or include_dashboard_warnings)
    ]
    completion_requirement_plans = completion_next_runtime_plans(completion_audit)
    final_install_failures = final_install_failed_device_checks(completion_audit)
    final_install_blockers = final_install_failed_device_check_blockers(completion_audit)
    drive_dispatch_plan = build_agent_drive_dispatch_plan(field_protocol_path)
    completion_actions = [
        action
        for plan in completion_requirement_plans
        for action in list_value(plan.get("required_actions"))
    ]
    final_install_actions = final_install_failure_actions(final_install_failures, final_install_blockers)
    final_install_deferred = final_install_deferred_device_checks(final_install_failures)
    watch_actions = [
        action
        for watch in watch_plans
        for action in list_value(watch.get("required_actions"))
    ]
    dashboard_actions = [
        action
        for item in dashboard_items
        for action in list_value(item.get("required_actions"))
    ]
    required_actions = dedupe_actions(
        completion_actions + final_install_actions + watch_actions + dashboard_actions
    )
    attach_drive_dispatch_contracts(required_actions, drive_dispatch_plan)
    goal_status_table = build_goal_status_table(
        completion_requirement_plans=completion_requirement_plans,
        completion_failed=completion_failed,
        completion_unverified=completion_unverified,
        required_actions=required_actions,
    )
    selected_deep_dive_scope_status = build_selected_deep_dive_scope_status(
        goal_status_table=goal_status_table,
        dashboard=dashboard,
        dashboard_item_plans=dashboard_items,
        watch_plans=watch_plans,
        required_actions=required_actions,
    )
    agent_runtime_schedule = build_agent_runtime_schedule(
        required_actions=required_actions,
        final_install_deferred=final_install_deferred,
        watch_plans=watch_plans,
        dashboard_items=dashboard_items,
    )
    field_protocol_ready = field_protocol_path is not None
    command_evidence_ready = bool(verification_json_paths)
    install_evidence_ready = install_evidence_path is not None
    required_artifacts = {
        "field_protocol": str(field_protocol_path) if field_protocol_path else None,
        "field_protocol_drive_dispatch_manifest": str(
            field_protocol_drive_dispatch_manifest_path(field_protocol_path)
        ) if field_protocol_path else None,
        "field_protocol_background_image": str(
            field_protocol_background_image_path(field_protocol_path)
        ) if field_protocol_path else None,
        "command_evidence": [str(path) for path in verification_json_paths],
        "final_install_evidence": str(install_evidence_path) if install_evidence_path else None,
        "pipeline_dir": str(output_dir),
    }
    blockers = []
    if not bool(matrix.get("overall_ready")):
        blockers.append("multi_watch_readiness_not_ready")
    if not bool(dashboard.get("overall_ready_for_agent_planning")):
        blockers.append("agent_dashboard_not_ready")
    if not bool(battery_simulation.get("overall_ready_for_field_test")):
        blockers.append("battery_simulation_not_ready")
    if not bool(completion_audit.get("overall_complete")):
        blockers.append("completion_audit_not_complete")
    if not install_evidence_ready:
        blockers.append("final_install_evidence_missing")
    elif final_install_failures:
        blockers.append("final_install_evidence_failed")
    overall_status = "ready" if not blockers and not required_actions else "needs_runtime_evidence"
    field_proof_requirements = build_field_proof_requirements(required_actions, overall_status)
    final_install_failed_scopes = sorted(final_install_failures)
    plan = {
        "schema_version": 1,
        "role": "agent_next_runtime_evidence_plan",
        "decision_authority": "Agent",
        "watch_role": "executor_only",
        "source": {"kind": "pipeline", "path": str(output_dir)},
        "status": overall_status,
        "overall_status": overall_status,
        "ready_for_completion_claim": overall_status == "ready",
        "required_families": required_families,
        "missing_required_families": string_list(matrix.get("missing_required_families")),
        "failed_watches": string_list(matrix.get("failed_watches")),
        "completion_failed_requirements": completion_failed,
        "completion_unverified_requirements": completion_unverified,
        "completion_requirement_plans": completion_requirement_plans,
        "final_install_failed_device_checks": final_install_failures,
        "final_install_failed_device_check_blockers": final_install_blockers,
        "final_install_deferred_device_checks": final_install_deferred,
        "final_install_failed_scopes": final_install_failed_scopes,
        "blockers": blockers,
        "required_actions": required_actions,
        "required_action_count": len(required_actions),
        "goal_status_table": goal_status_table,
        "selected_deep_dive_scope_status": selected_deep_dive_scope_status,
        "field_proof_requirements": field_proof_requirements,
        "field_proof_requirement_count": field_proof_requirements["requirement_count"],
        "agent_drive_dispatch_plan": drive_dispatch_plan,
        "agent_runtime_schedule": agent_runtime_schedule,
        "watch_plans": watch_plans,
        "dashboard_item_plans": dashboard_items,
        "final_runtime_phases": FINAL_RUNTIME_PHASES,
        "artifact_readiness": {
            "field_protocol_ready": field_protocol_ready,
            "command_evidence_ready": command_evidence_ready,
            "final_install_evidence_ready": install_evidence_ready,
            "final_install_evidence_failed": bool(final_install_failures),
            "required_artifacts": required_artifacts,
        },
        "hard_rules": [
            "Do not stop or duty-cycle the microphone.",
            "Do not hard-code background images in the app.",
            "Do not treat stale exports as final proof.",
            "Agent decides Drive payloads; the watch executes and reports runtime truth.",
        ],
    }
    plan["agent_work_order"] = build_agent_work_order(plan)
    plan["agent_action_graph"] = build_agent_action_graph(plan)
    plan["agent_skill_execution_plan"] = build_agent_skill_execution_plan(plan)
    selected_skill_queues = build_agent_selected_item_skill_queues(plan)
    plan["agent_selected_item_skill_queues"] = selected_skill_queues
    plan["agent_work_order"]["selected_item_skill_queue_count"] = selected_skill_queues[
        "queue_count"
    ]
    plan["agent_work_order"]["selected_item_skill_queues"] = selected_skill_queues
    plan["agent_skill_execution_plan"][
        "selected_item_skill_queue_count"
    ] = selected_skill_queues["queue_count"]
    return plan


def build_field_proof_requirements(
    required_actions: list[dict[str, Any]],
    status: str,
) -> dict[str, Any]:
    requirements = []
    for template in FIELD_PROOF_REQUIREMENTS:
        event_types = string_list(template.get("event_types"))
        required_fields = string_list(template.get("required_fields"))
        action_ids = field_proof_action_ids(template, required_actions)
        requirements.append(
            {
                "schema_version": 1,
                "id": template["id"],
                "goal_item": template["goal_item"],
                "source_tracker": FIELD_PROOF_SOURCE_TRACKER,
                "tracker_requirement": template["tracker_requirement"],
                "event_types": event_types,
                "required_fields": required_fields,
                "success_criteria": string_list(template.get("success_criteria")),
                "contract_refs": dict_value(template.get("contract_refs")),
                "linked_action_ids": action_ids,
                "linked_action_count": len(action_ids),
                "status": status,
                "decision_authority": "Agent",
                "watch_role": "executor_only",
            }
        )
    required_event_types = sorted(
        {
            event_type
            for requirement in requirements
            for event_type in string_list(requirement.get("event_types"))
        }
    )
    required_fields = sorted(
        {
            field
            for requirement in requirements
            for field in string_list(requirement.get("required_fields"))
        }
    )
    return {
        "schema_version": 1,
        "role": "agent_field_proof_requirements",
        "decision_authority": "Agent",
        "watch_role": "executor_only",
        "control_plane": "Drive",
        "not_just_in_time": True,
        "source_tracker": FIELD_PROOF_SOURCE_TRACKER,
        "status": status,
        "requirement_count": len(requirements),
        "requirement_ids": [requirement["id"] for requirement in requirements],
        "event_types": required_event_types,
        "required_fields": required_fields,
        "requirements": requirements,
    }


def field_proof_action_ids(
    requirement: dict[str, Any],
    required_actions: list[dict[str, Any]],
) -> list[str]:
    return sorted(
        {
            str(action.get("action_id") or action_id_for_action(action))
            for action in required_actions
            if isinstance(action, dict) and field_proof_matches_action(requirement, action)
        }
    )


def field_proof_matches_action(requirement: dict[str, Any], action: dict[str, Any]) -> bool:
    refs = dict_value(requirement.get("contract_refs"))
    scope = str(action.get("scope") or "")
    key = str(action.get("key") or "")
    if scope == "completion_audit" and key in string_list(refs.get("completion_requirement_ids")):
        return True
    if scope == "dashboard" and key in string_list(refs.get("dashboard_item_ids")):
        return True
    if scope.startswith("watch:") and key in string_list(refs.get("watch_check_ids")):
        return True
    if scope.startswith("final_install:") and key in string_list(refs.get("final_install_checks")):
        return True
    contract = dict_value(action.get("evidence_contract"))
    requirement_events = set(string_list(requirement.get("event_types")))
    requirement_fields = set(string_list(requirement.get("required_fields")))
    action_events = set(string_list(contract.get("event_types")))
    action_fields = set(string_list(contract.get("required_fields")))
    return bool(requirement_events & action_events and requirement_fields & action_fields)


def build_goal_status_table(
    *,
    completion_requirement_plans: list[dict[str, Any]],
    completion_failed: list[str],
    completion_unverified: list[str],
    required_actions: list[dict[str, Any]],
) -> dict[str, Any]:
    plans_by_id = {
        str(item.get("id")): item
        for item in completion_requirement_plans
        if isinstance(item, dict) and item.get("id")
    }
    failed = set(completion_failed)
    unverified = set(completion_unverified)
    items: list[dict[str, Any]] = []
    summary = {"pass": 0, "fail": 0, "unverified": 0}
    for item_number, requirement_id, area in GOAL_STATUS_ITEMS:
        plan = dict_value(plans_by_id.get(requirement_id))
        status = "fail" if requirement_id in failed else "unverified" if requirement_id in unverified else "pass"
        summary[status] += 1
        contract = dict_value(plan.get("evidence_contract")) or completion_requirement_evidence_contract(
            requirement_id,
            status,
        )
        action_ids = [
            str(action.get("action_id"))
            for action in required_actions
            if isinstance(action, dict)
            and str(action.get("key")) == requirement_id
            and action.get("action_id")
        ]
        items.append(
            {
                "item_number": item_number,
                "requirement_id": requirement_id,
                "area": area,
                "status": status,
                "evidence_state": "ready" if status == "pass" else "needs_runtime_evidence",
                "required_action_ids": sorted(action_ids),
                "required_action_count": len(action_ids),
                "event_types": string_list(contract.get("event_types")),
                "required_fields": string_list(contract.get("required_fields")),
                "success_criteria": string_list(contract.get("success_criteria")),
                "decision_authority": "Agent",
                "watch_role": "executor_only",
            }
        )
    return {
        "schema_version": 1,
        "role": "agent_goal_status_table",
        "decision_authority": "Agent",
        "watch_role": "executor_only",
        "item_count": len(items),
        "summary": summary,
        "items": items,
    }


def build_selected_deep_dive_scope_status(
    *,
    goal_status_table: dict[str, Any],
    dashboard: dict[str, Any],
    dashboard_item_plans: list[dict[str, Any]],
    watch_plans: list[dict[str, Any]],
    required_actions: list[dict[str, Any]],
) -> dict[str, Any]:
    goal_by_id = {
        str(item.get("requirement_id")): dict_value(item)
        for item in list_value(goal_status_table.get("items"))
        if isinstance(item, dict) and item.get("requirement_id")
    }
    dashboard_reports_by_id = {
        str(item.get("id")): dict_value(item)
        for item in list_value(dashboard.get("item_reports"))
        if isinstance(item, dict) and item.get("id")
    }
    dashboard_plans_by_id = {
        str(item.get("id")): dict_value(item)
        for item in dashboard_item_plans
        if isinstance(item, dict) and item.get("id")
    }
    watch_checks = selected_scope_watch_checks(watch_plans)
    action_records = selected_scope_action_records(required_actions)

    items = []
    summary = {"pass": 0, "warn": 0, "fail": 0, "unverified": 0}
    for spec in SELECTED_DEEP_DIVE_ITEMS:
        scope_items = set(string_list(spec.get("scope_items")))
        completion_requirement_ids = set(string_list(spec.get("completion_requirement_ids")))
        dashboard_item_ids = set(string_list(spec.get("dashboard_item_ids")))
        watch_check_ids = set(string_list(spec.get("watch_check_ids")))
        final_install_checks = set(string_list(spec.get("final_install_checks")))

        completion_rows = [
            {
                "requirement_id": requirement_id,
                "status": dict_value(goal_by_id.get(requirement_id)).get("status", "unverified"),
                "required_action_ids": string_list(
                    dict_value(goal_by_id.get(requirement_id)).get("required_action_ids")
                ),
            }
            for requirement_id in sorted(completion_requirement_ids)
        ]
        dashboard_rows = []
        for item_id in sorted(dashboard_item_ids):
            report = dict_value(dashboard_reports_by_id.get(item_id))
            plan = dict_value(dashboard_plans_by_id.get(item_id))
            dashboard_rows.append(
                {
                    "item_id": item_id,
                    "status": report.get("status", plan.get("status", "unverified")),
                    "required_action_ids": [
                        str(action.get("action_id"))
                        for action in list_value(plan.get("required_actions"))
                        if isinstance(action, dict) and action.get("action_id")
                    ],
                }
            )
        watch_rows = [
            row
            for row in watch_checks
            if row.get("check") in watch_check_ids
        ]
        matching_actions = []
        for record in action_records:
            match_reasons = selected_scope_action_match_reasons(
                record,
                scope_items=scope_items,
                completion_requirement_ids=completion_requirement_ids,
                dashboard_item_ids=dashboard_item_ids,
                watch_check_ids=watch_check_ids,
                final_install_checks=final_install_checks,
            )
            if not match_reasons:
                continue
            enriched_record = dict(record)
            enriched_record["match_reasons"] = match_reasons
            enriched_record["relationship"] = selected_scope_action_relationship(
                record,
                match_reasons=match_reasons,
                scope_items=scope_items,
            )
            matching_actions.append(enriched_record)
        matching_actions = sorted(
            matching_actions,
            key=lambda record: (
                0 if record.get("relationship") == "direct" else 1,
                int_value(record.get("priority_rank")),
                str(record.get("action_id") or ""),
            ),
        )
        direct_actions = [
            record for record in matching_actions if record.get("relationship") == "direct"
        ]
        shared_prerequisite_actions = [
            record
            for record in matching_actions
            if record.get("relationship") == "shared_prerequisite"
        ]
        action_ids = unique_strings(
            str(record.get("action_id"))
            for record in matching_actions
            if record.get("action_id")
        )
        status = selected_scope_status(completion_rows, dashboard_rows, watch_rows, action_ids)
        summary[status] = summary.get(status, 0) + 1
        contracts = [
            dict_value(record.get("evidence_contract"))
            for record in matching_actions
        ]
        items.append(
            {
                "selected_item_number": spec.get("selected_item_number"),
                "selected_improvement": spec.get("selected_improvement"),
                "status": status,
                "evidence_state": "ready" if status == "pass" else "needs_runtime_evidence",
                "scope_items": sorted(scope_items),
                "completion_requirement_ids": sorted(completion_requirement_ids),
                "dashboard_item_ids": sorted(dashboard_item_ids),
                "watch_check_ids": sorted(watch_check_ids),
                "final_install_checks": sorted(final_install_checks),
                "completion_requirements": completion_rows,
                "dashboard_items": dashboard_rows,
                "watch_checks": watch_rows,
                "required_action_ids": action_ids,
                "required_action_count": len(action_ids),
                "required_actions": selected_scope_action_summaries(matching_actions),
                "required_action_status_summary": action_status_summary(matching_actions),
                "required_action_relationship_summary": action_relationship_summary(matching_actions),
                "direct_required_action_count": len(
                    unique_strings(
                        str(record.get("action_id"))
                        for record in direct_actions
                        if record.get("action_id")
                    )
                ),
                "direct_required_actions": selected_scope_action_summaries(direct_actions),
                "shared_prerequisite_action_count": len(
                    unique_strings(
                        str(record.get("action_id"))
                        for record in shared_prerequisite_actions
                        if record.get("action_id")
                    )
                ),
                "shared_prerequisite_actions": selected_scope_action_summaries(
                    shared_prerequisite_actions
                ),
                "skill_ids": sorted(
                    {
                        skill_id
                        for scope_item in scope_items
                        for skill_id in AGENT_SKILLS_BY_SCOPE_ITEM.get(scope_item, [])
                    }
                ),
                "directive_feedback_keys": sorted(
                    {
                        key
                        for scope_item in scope_items
                        for key in AGENT_DIRECTIVES_BY_SCOPE_ITEM.get(scope_item, [])
                    }
                ),
                "event_types": sorted(
                    {
                        event_type
                        for contract in contracts
                        for event_type in string_list(contract.get("event_types"))
                    }
                ),
                "required_fields": sorted(
                    {
                        field
                        for contract in contracts
                        for field in string_list(contract.get("required_fields"))
                    }
                ),
                "success_criteria": sorted(
                    {
                        criterion
                        for contract in contracts
                        for criterion in string_list(contract.get("success_criteria"))
                    }
                ),
                "decision_authority": "Agent",
                "watch_role": "executor_only",
            }
        )
    return {
        "schema_version": 1,
        "role": "agent_selected_deep_dive_scope_status",
        "decision_authority": "Agent",
        "watch_role": "executor_only",
        "not_just_in_time": True,
        "source_goal": "user_selected_drive_log_deep_dive_items_2_to_8",
        "selected_item_count": len(items),
        "summary": summary,
        "items": items,
    }


def selected_scope_watch_checks(watch_plans: list[dict[str, Any]]) -> list[dict[str, Any]]:
    rows = []
    for watch in watch_plans:
        if not isinstance(watch, dict):
            continue
        for check in list_value(watch.get("failed_or_unverified_checks")):
            if not isinstance(check, dict):
                continue
            rows.append(
                {
                    "watch_label": watch.get("label"),
                    "watch_family": watch.get("family"),
                    "check": check.get("check"),
                    "status": check.get("status"),
                }
            )
    return rows


def selected_scope_action_records(required_actions: list[dict[str, Any]]) -> list[dict[str, Any]]:
    records = []
    for index, action in enumerate(required_actions):
        if not isinstance(action, dict):
            continue
        contract = dict_value(action.get("evidence_contract"))
        records.append(
            {
                "priority_rank": index + 1,
                "action_id": action.get("action_id") or action_id_for_action(action),
                "scope": action.get("scope"),
                "key": action.get("key"),
                "status": action.get("status"),
                "action": action.get("action"),
                "scope_items": sorted(agent_scope_items_for_action(action, contract)),
                "evidence_contract": contract,
            }
        )
    return records


def selected_scope_action_summaries(records: list[dict[str, Any]]) -> list[dict[str, Any]]:
    summaries = []
    seen = set()
    for record in records:
        action_id = str(record.get("action_id") or "")
        if not action_id or action_id in seen:
            continue
        seen.add(action_id)
        contract = dict_value(record.get("evidence_contract"))
        summaries.append(
            {
                "priority_rank": int_value(record.get("priority_rank")),
                "action_id": action_id,
                "scope": record.get("scope"),
                "key": record.get("key"),
                "status": record.get("status"),
                "action": record.get("action"),
                "scope_items": string_list(record.get("scope_items")),
                "relationship": record.get("relationship", "unknown"),
                "match_reasons": string_list(record.get("match_reasons")),
                "event_types": string_list(contract.get("event_types")),
                "required_fields": string_list(contract.get("required_fields")),
                "success_criteria": string_list(contract.get("success_criteria")),
            }
        )
    return summaries


def action_status_summary(records: list[dict[str, Any]]) -> dict[str, int]:
    summary: dict[str, int] = {}
    for record in records:
        status = str(record.get("status") or "unknown")
        summary[status] = summary.get(status, 0) + 1
    return dict(sorted(summary.items()))


def action_relationship_summary(records: list[dict[str, Any]]) -> dict[str, int]:
    summary: dict[str, int] = {}
    seen = set()
    for record in records:
        action_id = str(record.get("action_id") or "")
        if not action_id or action_id in seen:
            continue
        seen.add(action_id)
        relationship = str(record.get("relationship") or "unknown")
        summary[relationship] = summary.get(relationship, 0) + 1
    return dict(sorted(summary.items()))


def unique_strings(values: Any) -> list[str]:
    result = []
    seen = set()
    for value in values:
        text = str(value)
        if text and text not in seen:
            seen.add(text)
            result.append(text)
    return result


def selected_scope_action_matches(
    record: dict[str, Any],
    *,
    scope_items: set[str],
    completion_requirement_ids: set[str],
    dashboard_item_ids: set[str],
    watch_check_ids: set[str],
    final_install_checks: set[str],
) -> bool:
    return bool(
        selected_scope_action_match_reasons(
            record,
            scope_items=scope_items,
            completion_requirement_ids=completion_requirement_ids,
            dashboard_item_ids=dashboard_item_ids,
            watch_check_ids=watch_check_ids,
            final_install_checks=final_install_checks,
        )
    )


def selected_scope_action_match_reasons(
    record: dict[str, Any],
    *,
    scope_items: set[str],
    completion_requirement_ids: set[str],
    dashboard_item_ids: set[str],
    watch_check_ids: set[str],
    final_install_checks: set[str],
) -> list[str]:
    scope = str(record.get("scope") or "")
    key = str(record.get("key") or "")
    record_scope_items = set(string_list(record.get("scope_items")))
    reasons = [
        f"scope_item:{scope_item}"
        for scope_item in sorted(record_scope_items & scope_items)
    ]
    if scope == "completion_audit" and key in completion_requirement_ids:
        reasons.append(f"completion_requirement:{key}")
    if scope == "dashboard" and key in dashboard_item_ids:
        reasons.append(f"dashboard_item:{key}")
    if scope.startswith("watch:") and key in watch_check_ids:
        watch_label = scope.split(":", 1)[1]
        reasons.append(f"watch_check:{watch_label}:{key}" if watch_label else f"watch_check:{key}")
    if scope.startswith("final_install:") and key.split(":", 1)[0] in final_install_checks:
        reasons.append(f"final_install_check:{key.split(':', 1)[0]}")
    return unique_strings(reasons)


def selected_scope_action_relationship(
    record: dict[str, Any],
    *,
    match_reasons: list[str],
    scope_items: set[str],
) -> str:
    if any(not reason.startswith("scope_item:") for reason in match_reasons):
        return "direct"
    record_scope_items = set(string_list(record.get("scope_items")))
    if record_scope_items and record_scope_items.issubset(scope_items):
        return "direct"
    return "shared_prerequisite"


def selected_scope_status(
    completion_rows: list[dict[str, Any]],
    dashboard_rows: list[dict[str, Any]],
    watch_rows: list[dict[str, Any]],
    action_ids: list[str],
) -> str:
    statuses = [
        str(row.get("status") or "")
        for row in completion_rows + dashboard_rows + watch_rows
        if str(row.get("status") or "")
    ]
    if any(status in {"fail", "failed"} for status in statuses):
        return "fail"
    if any(status == "warn" for status in statuses):
        return "warn"
    if action_ids or any(status in {"unverified", "missing", "unknown"} for status in statuses):
        return "unverified"
    return "pass"


def build_agent_drive_dispatch_plan(field_protocol_path: Path | None) -> dict[str, Any]:
    if field_protocol_path is None:
        return {}
    protocol_path = agent_field_protocol.protocol_json_path(field_protocol_path)
    source_dir = field_protocol_path if field_protocol_path.is_dir() else protocol_path.parent
    dispatch_path = source_dir / agent_field_protocol.DRIVE_DISPATCH_MANIFEST_FILE_NAME
    background_path = source_dir / agent_field_protocol.BACKGROUND_IMAGE_FILE_NAME
    failures: list[str] = []
    manifest: dict[str, Any] = {}
    if dispatch_path.is_file():
        try:
            manifest = json.loads(dispatch_path.read_text())
        except (OSError, json.JSONDecodeError) as exc:
            failures.append(f"drive dispatch manifest unreadable: {exc}")
    if not manifest and protocol_path.is_file():
        try:
            protocol = json.loads(protocol_path.read_text())
            manifest = dict_value(protocol.get("agent_drive_dispatch_manifest"))
        except (OSError, json.JSONDecodeError) as exc:
            failures.append(f"field protocol unreadable: {exc}")
    if not manifest:
        failures.append("drive dispatch manifest missing")

    entries = [entry for entry in list_value(manifest.get("entries")) if isinstance(entry, dict)]
    payload_entries = [
        entry for entry in entries
        if str(entry.get("kind") or "") == "agent_face_payload"
    ]
    background_entries = [
        entry for entry in entries
        if str(entry.get("kind") or "") == "agent_face_background"
    ]
    payload_keys = [
        str(entry.get("payload_key"))
        for entry in payload_entries
        if str(entry.get("payload_key") or "")
    ]
    drive_paths = sorted(
        {
            str(entry.get("drive_path"))
            for entry in entries
            if str(entry.get("drive_path") or "")
        }
    )
    background_entry = background_entries[0] if background_entries else {}
    manifest_sha = sha256_file_or_none(dispatch_path)
    return {
        "schema_version": 1,
        "role": "agent_drive_dispatch_plan",
        "decision_authority": "Agent",
        "watch_role": "executor_only",
        "control_plane": "Drive",
        "not_just_in_time": True,
        "valid": not failures and bool(manifest),
        "failures": failures,
        "source_role": manifest.get("role"),
        "field_protocol_path": str(field_protocol_path),
        "manifest_file": str(dispatch_path),
        "manifest_sha256": manifest_sha,
        "background_file": str(background_path),
        "target_drive_account": manifest.get("target_drive_account"),
        "upload_root": manifest.get("upload_root"),
        "dispatch_order": string_list(manifest.get("dispatch_order")),
        "must_not": string_list(manifest.get("must_not")),
        "verification_fields": string_list(manifest.get("verification_fields")),
        "active_command_manifest_required": bool(
            manifest.get("active_command_manifest_required")
        ),
        "active_command_manifest_success_criteria": string_list(
            manifest.get("active_command_manifest_success_criteria")
        ),
        "entry_count": int(manifest.get("entry_count") or len(entries)),
        "payload_entry_count": int(manifest.get("payload_entry_count") or len(payload_entries)),
        "background_entry_count": int(manifest.get("background_entry_count") or len(background_entries)),
        "payload_keys": payload_keys,
        "required_payload_keys": list(agent_field_protocol.REQUIRED_PAYLOAD_KEYS),
        "drive_paths": drive_paths,
        "background": {
            "source_file": background_entry.get("source_file"),
            "drive_path": background_entry.get("drive_path"),
            "sha256": background_entry.get("sha256"),
            "byte_count": background_entry.get("byte_count"),
            "required_before_payload_keys": string_list(
                background_entry.get("required_before_payload_keys")
            ),
        },
        "payloads": [
            {
                "payload_key": entry.get("payload_key"),
                "source_file": entry.get("source_file"),
                "drive_path": entry.get("drive_path"),
                "sha256": entry.get("sha256"),
                "byte_count": entry.get("byte_count"),
                "decision_id": entry.get("decision_id"),
                "feedback_key": entry.get("feedback_key"),
                "background_image": entry.get("background_image"),
            }
            for entry in payload_entries
        ],
        "required_for_final_install_checks": sorted(DRIVE_DISPATCH_FINAL_INSTALL_CHECKS),
    }


def sha256_file_or_none(path: Path) -> str | None:
    if not path.is_file():
        return None
    try:
        return hashlib.sha256(path.read_bytes()).hexdigest()
    except OSError:
        return None


def field_protocol_drive_dispatch_manifest_path(field_protocol_path: Path | None) -> Path | None:
    if field_protocol_path is None:
        return None
    protocol_path = agent_field_protocol.protocol_json_path(field_protocol_path)
    source_dir = field_protocol_path if field_protocol_path.is_dir() else protocol_path.parent
    return source_dir / agent_field_protocol.DRIVE_DISPATCH_MANIFEST_FILE_NAME


def field_protocol_background_image_path(field_protocol_path: Path | None) -> Path | None:
    if field_protocol_path is None:
        return None
    protocol_path = agent_field_protocol.protocol_json_path(field_protocol_path)
    source_dir = field_protocol_path if field_protocol_path.is_dir() else protocol_path.parent
    return source_dir / agent_field_protocol.BACKGROUND_IMAGE_FILE_NAME


def attach_drive_dispatch_contracts(
    actions: list[dict[str, Any]],
    drive_dispatch_plan: dict[str, Any],
) -> None:
    if not drive_dispatch_plan:
        return
    for action in actions:
        check = str(action.get("key") or "")
        if not str(action.get("scope") or "").startswith("final_install:"):
            continue
        if check not in DRIVE_DISPATCH_FINAL_INSTALL_CHECKS:
            continue
        contract = dict_value(action.get("evidence_contract"))
        dispatch_contract = drive_dispatch_action_contract(check, drive_dispatch_plan)
        action["drive_dispatch_contract"] = dispatch_contract
        contract["drive_dispatch_contract"] = dispatch_contract
        contract["event_types"] = append_unique(
            string_list(contract.get("event_types")),
            ["agent_drive_dispatch_manifest"],
        )
        contract["required_fields"] = append_unique(
            string_list(contract.get("required_fields")),
            [
                "agent_drive_dispatch_manifest",
                "active_command_manifest.status",
                "active_command_manifest.ready",
                "ClawHark/agent_face.json",
                "ClawHark/agent_face_background.png",
            ],
        )
        contract["success_criteria"] = append_unique(
            string_list(contract.get("success_criteria")),
            [
                "Agent/operator uploaded the exact Drive dispatch files and hashes",
                "Drive-root proof reports active_command_manifest.status=ready for the active payload",
                "watch runtime proof matches the Drive dispatch manifest before final acceptance",
            ],
        )
        action["evidence_contract"] = contract


def drive_dispatch_action_contract(check: str, drive_dispatch_plan: dict[str, Any]) -> dict[str, Any]:
    background = dict_value(drive_dispatch_plan.get("background"))
    required_payload_keys = list(agent_field_protocol.REQUIRED_PAYLOAD_KEYS)
    payload_keys = string_list(drive_dispatch_plan.get("payload_keys"))
    return {
        "schema_version": 1,
        "role": "agent_drive_dispatch_action_contract",
        "check": check,
        "decision_authority": "Agent",
        "watch_role": "executor_only",
        "control_plane": "Drive",
        "not_just_in_time": True,
        "manifest_file": drive_dispatch_plan.get("manifest_file"),
        "manifest_sha256": drive_dispatch_plan.get("manifest_sha256"),
        "target_drive_account": drive_dispatch_plan.get("target_drive_account"),
        "upload_root": drive_dispatch_plan.get("upload_root"),
        "drive_paths": string_list(drive_dispatch_plan.get("drive_paths")),
        "payload_entry_count": drive_dispatch_plan.get("payload_entry_count"),
        "background_entry_count": drive_dispatch_plan.get("background_entry_count"),
        "required_payload_keys": required_payload_keys,
        "payload_keys": payload_keys,
        "verification_fields": string_list(drive_dispatch_plan.get("verification_fields")),
        "active_command_manifest_required": bool(
            drive_dispatch_plan.get("active_command_manifest_required")
        ),
        "active_command_manifest_success_criteria": string_list(
            drive_dispatch_plan.get("active_command_manifest_success_criteria")
        ),
        "background_sha256": background.get("sha256"),
        "background_source_file": background.get("source_file"),
        "background_drive_path": background.get("drive_path"),
    }


def append_unique(existing: list[str], values: list[str]) -> list[str]:
    result = list(existing)
    for value in values:
        if value not in result:
            result.append(value)
    return result


def build_agent_skill_execution_plan(plan: dict[str, Any]) -> dict[str, Any]:
    work_order = dict_value(plan.get("agent_work_order"))
    graph = dict_value(plan.get("agent_action_graph"))
    graph_edges = [edge for edge in list_value(graph.get("edges")) if isinstance(edge, dict)]
    task_by_action_id = {
        clean_action_id(task): task
        for task in list_value(work_order.get("action_tasks"))
        if isinstance(task, dict) and clean_action_id(task)
    }
    invocations = []
    for route in list_value(work_order.get("agent_skill_routes")):
        if not isinstance(route, dict):
            continue
        action_ids = string_list(route.get("action_ids"))
        tasks = [dict_value(task_by_action_id.get(action_id)) for action_id in action_ids]
        dependency_edges = [
            {
                "from_action_id": edge.get("from_action_id"),
                "to_action_id": edge.get("to_action_id"),
                "edge_type": edge.get("edge_type"),
            }
            for edge in graph_edges
            if edge.get("from_action_id") in action_ids
        ]
        event_types = sorted(
            {
                event
                for task in tasks
                for event in string_list(dict_value(task.get("contract")).get("event_types"))
            }
        )
        required_fields = sorted(
            {
                field
                for task in tasks
                for field in string_list(dict_value(task.get("contract")).get("required_fields"))
            }
        )
        success_criteria = sorted(
            {
                criterion
                for task in tasks
                for criterion in string_list(dict_value(task.get("contract")).get("success_criteria"))
            }
        )
        deferred_action_ids = sorted(
            {
                action_id
                for task in tasks
                for action_id in string_list(task.get("unblocks_action_ids"))
            }
        )
        deferred_action_ids = sorted(
            set(deferred_action_ids) |
            {
                str(edge.get("to_action_id"))
                for edge in dependency_edges
                if edge.get("to_action_id")
            }
        )
        watch_labels = sorted(
            {
                str(dict_value(task.get("contract")).get("watch_label"))
                for task in tasks
                if dict_value(task.get("contract")).get("watch_label")
            } |
            {
                str(task.get("scope")).split(":", 1)[1]
                for task in tasks
                if str(task.get("scope") or "").startswith("watch:")
            }
        )
        invocations.append(
            {
                "schema_version": 1,
                "skill_id": route.get("skill_id"),
                "decision_authority": "Agent",
                "watch_role": "executor_only",
                "control_plane": "Drive",
                "cadence": route.get("cadence") or "regular_drive_payload_cycle",
                "not_just_in_time": True,
                "action_count": len(action_ids),
                "action_ids": action_ids,
                "deferred_action_ids": deferred_action_ids,
                "dependency_edges": dependency_edges,
                "batch_ids": sorted(
                    {
                        str(task.get("batch_id"))
                        for task in tasks
                        if task.get("batch_id")
                    }
                ),
                "watch_labels": watch_labels,
                "scope_items": string_list(route.get("scope_items")),
                "directive_feedback_keys": string_list(route.get("directive_feedback_keys")),
                "input_event_types": event_types,
                "required_fields": required_fields,
                "success_criteria": success_criteria,
                "action_tasks": [skill_invocation_task_summary(task) for task in tasks],
                "output_contract": skill_invocation_output_contract(),
            }
        )
    covered_action_ids = sorted(
        {
            action_id
            for invocation in invocations
            for action_id in string_list(invocation.get("action_ids"))
        }
    )
    deferred_action_ids = sorted(
        {
            action_id
            for invocation in invocations
            for action_id in string_list(invocation.get("deferred_action_ids"))
        }
    )
    return {
        "schema_version": 1,
        "role": "agent_skill_execution_plan",
        "decision_authority": "Agent",
        "watch_role": "executor_only",
        "control_plane": "Drive",
        "not_just_in_time": True,
        "source_plan_role": plan.get("role"),
        "source_plan_status": plan.get("status") or plan.get("overall_status"),
        "source_action_graph_role": graph.get("role"),
        "source_action_graph_node_count": positive_int_or_zero(graph.get("node_count")),
        "source_action_graph_edge_count": positive_int_or_zero(graph.get("edge_count")),
        "skill_invocation_count": len(invocations),
        "skill_ids": [invocation.get("skill_id") for invocation in invocations],
        "covered_action_count": len(covered_action_ids),
        "covered_action_ids": covered_action_ids,
        "deferred_action_count": len(deferred_action_ids),
        "deferred_action_ids": deferred_action_ids,
        "action_ref_count": sum(positive_int_or_zero(invocation.get("action_count")) for invocation in invocations),
        "deferred_action_ref_count": sum(
            len(string_list(invocation.get("deferred_action_ids")))
            for invocation in invocations
        ),
        "skill_invocations": invocations,
    }


def build_agent_selected_item_skill_queues(plan: dict[str, Any]) -> dict[str, Any]:
    selected_scope = dict_value(plan.get("selected_deep_dive_scope_status"))
    work_order = dict_value(plan.get("agent_work_order"))
    task_by_action_id = {
        clean_action_id(task): task
        for task in list_value(work_order.get("action_tasks"))
        if isinstance(task, dict) and clean_action_id(task)
    }
    items = []
    for item in list_value(selected_scope.get("items")):
        if not isinstance(item, dict):
            continue
        direct_action_ids = [
            str(action.get("action_id"))
            for action in list_value(item.get("direct_required_actions"))
            if isinstance(action, dict) and action.get("action_id")
        ]
        shared_action_ids = [
            str(action.get("action_id"))
            for action in list_value(item.get("shared_prerequisite_actions"))
            if isinstance(action, dict) and action.get("action_id")
        ]
        direct_queues = selected_item_skill_queues_for_actions(
            item=item,
            relationship="direct",
            action_ids=direct_action_ids,
            task_by_action_id=task_by_action_id,
        )
        shared_queues = selected_item_skill_queues_for_actions(
            item=item,
            relationship="shared_prerequisite",
            action_ids=shared_action_ids,
            task_by_action_id=task_by_action_id,
        )
        items.append(
            {
                "schema_version": 1,
                "selected_item_number": item.get("selected_item_number"),
                "selected_improvement": item.get("selected_improvement"),
                "status": item.get("status"),
                "direct_action_count": positive_int_or_zero(
                    item.get("direct_required_action_count")
                ),
                "shared_prerequisite_action_count": positive_int_or_zero(
                    item.get("shared_prerequisite_action_count")
                ),
                "direct_skill_queue_count": len(direct_queues),
                "shared_prerequisite_skill_queue_count": len(shared_queues),
                "direct_skill_queues": direct_queues,
                "shared_prerequisite_skill_queues": shared_queues,
            }
        )
    queue_count = sum(
        positive_int_or_zero(item.get("direct_skill_queue_count")) +
        positive_int_or_zero(item.get("shared_prerequisite_skill_queue_count"))
        for item in items
    )
    return {
        "schema_version": 1,
        "role": "agent_selected_item_skill_queues",
        "decision_authority": "Agent",
        "watch_role": "executor_only",
        "control_plane": "Drive",
        "cadence": "regular_drive_payload_cycle",
        "not_just_in_time": True,
        "selected_item_count": len(items),
        "queue_count": queue_count,
        "items": items,
    }


def selected_item_skill_queues_for_actions(
    *,
    item: dict[str, Any],
    relationship: str,
    action_ids: list[str],
    task_by_action_id: dict[str, dict[str, Any]],
) -> list[dict[str, Any]]:
    grouped: dict[str, list[dict[str, Any]]] = {}
    action_order = {action_id: index for index, action_id in enumerate(action_ids)}
    for action_id in action_ids:
        task = dict_value(task_by_action_id.get(action_id))
        if not task:
            continue
        route = dict_value(task.get("agent_skill_route"))
        for skill_id in string_list(route.get("skill_ids")):
            grouped.setdefault(skill_id, []).append(task)
    queues = [
        selected_item_skill_queue(
            item=item,
            relationship=relationship,
            skill_id=skill_id,
            tasks=tasks,
            action_order=action_order,
        )
        for skill_id, tasks in grouped.items()
    ]
    return sorted(
        queues,
        key=lambda queue: (
            positive_int_or_zero(queue.get("queue_priority")),
            str(queue.get("skill_id") or ""),
        ),
    )


def selected_item_skill_queue(
    *,
    item: dict[str, Any],
    relationship: str,
    skill_id: str,
    tasks: list[dict[str, Any]],
    action_order: dict[str, int],
) -> dict[str, Any]:
    ordered_tasks = sorted(
        tasks,
        key=lambda task: action_order.get(str(task.get("action_id") or ""), 999_999),
    )
    action_ids = unique_strings(
        str(task.get("action_id"))
        for task in ordered_tasks
        if task.get("action_id")
    )
    scope_items = sorted(
        {
            scope_item
            for task in ordered_tasks
            for scope_item in string_list(
                dict_value(task.get("agent_skill_route")).get("scope_items")
            )
        }
    )
    directive_feedback_keys = sorted(
        {
            key
            for task in ordered_tasks
            for key in string_list(
                dict_value(task.get("agent_skill_route")).get("directive_feedback_keys")
            )
        }
    )
    input_event_types = sorted(
        {
            event
            for task in ordered_tasks
            for event in string_list(dict_value(task.get("contract")).get("event_types"))
        }
    )
    required_fields = sorted(
        {
            field
            for task in ordered_tasks
            for field in string_list(dict_value(task.get("contract")).get("required_fields"))
        }
    )
    success_criteria = sorted(
        {
            criterion
            for task in ordered_tasks
            for criterion in string_list(dict_value(task.get("contract")).get("success_criteria"))
        }
    )
    selected_item_number = positive_int_or_zero(item.get("selected_item_number"))
    queue_priority = min(
        (action_order.get(action_id, 999_999) for action_id in action_ids),
        default=999_999,
    ) + 1
    return {
        "schema_version": 1,
        "queue_id": (
            f"selected_item_{selected_item_number}__{relationship}__"
            f"{safe_file_label(skill_id)}"
        ),
        "selected_item_number": selected_item_number,
        "selected_improvement": item.get("selected_improvement"),
        "relationship": relationship,
        "skill_id": skill_id,
        "queue_priority": queue_priority,
        "decision_authority": "Agent",
        "watch_role": "executor_only",
        "control_plane": "Drive",
        "cadence": "regular_drive_payload_cycle",
        "not_just_in_time": True,
        "output_intent": AGENT_SKILL_OUTPUT_INTENTS.get(
            skill_id,
            "Triage the evidence gap and schedule the next regular Agent action.",
        ),
        "action_count": len(action_ids),
        "action_ids": action_ids,
        "batch_ids": sorted(
            {
                str(task.get("batch_id"))
                for task in ordered_tasks
                if task.get("batch_id")
            }
        ),
        "scope_items": scope_items,
        "directive_feedback_keys": directive_feedback_keys,
        "input_event_types": input_event_types,
        "required_fields": required_fields,
        "success_criteria": success_criteria,
        "action_refs": [selected_item_skill_queue_action_ref(task) for task in ordered_tasks],
        "output_contract": selected_item_skill_queue_output_contract(skill_id, relationship),
    }


def selected_item_skill_queue_action_ref(task: dict[str, Any]) -> dict[str, Any]:
    return {
        "action_id": task.get("action_id"),
        "scope": task.get("scope"),
        "key": task.get("key"),
        "status": task.get("status"),
        "batch_id": task.get("batch_id"),
        "cadence": task.get("cadence"),
    }


def selected_item_skill_queue_output_contract(skill_id: str, relationship: str) -> dict[str, Any]:
    contract = skill_invocation_output_contract()
    contract["role"] = "agent_selected_item_skill_queue_output_contract"
    contract["skill_id"] = skill_id
    contract["relationship"] = relationship
    contract["cadence"] = "regular_drive_payload_cycle"
    contract["not_just_in_time"] = True
    contract["must_emit"] = append_unique(
        string_list(contract.get("must_emit")),
        [
            "selected_item_priority_decision",
            "evidence_request_or_drive_payload_patch",
            "field_collection_focus",
            "feedback_keys_to_watch",
        ],
    )
    contract["must_not"] = append_unique(
        string_list(contract.get("must_not")),
        [
            "claim_runtime_completion_without_fresh_export_or_adb_proof",
            "use_shared_prerequisite_as_the_selected_item_primary_instruction",
        ],
    )
    contract["may_emit"] = selected_item_skill_may_emit(skill_id)
    return contract


def selected_item_skill_may_emit(skill_id: str) -> list[str]:
    mapping = {
        "battery_survival_planner": [
            "non_mic_cadence_plan",
            "battery_field_collection_focus",
            "upload_trickle_budget_adjustment",
        ],
        "drive_payload_composer": [
            "agent_face_payload_patch",
            "visible_watchface_lines",
            "drive_only_background_reference",
            "payload_self_lint_fix",
        ],
        "evidence_triage": [
            "runtime_evidence_priority_order",
            "operator_collection_instruction",
            "stale_or_missing_proof_rejection",
        ],
        "movement_cycling_zone2_coach": [
            "cycling_zone2_payload_target",
            "trusted_cycling_field_phase",
            "active_unknown_audit_only_instruction",
        ],
        "multi_watch_capability_router": [
            "per_watch_capability_requirement",
            "pixel_watch_collection_focus",
            "watch5_collection_focus",
        ],
        "physiology_and_stress_interpreter": [
            "stress_confidence_guidance",
            "hrv_quality_collection_focus",
            "decayed_prior_weighting_instruction",
        ],
    }
    return mapping.get(skill_id, ["evidence_triage_instruction"])


def skill_invocation_task_summary(task: dict[str, Any]) -> dict[str, Any]:
    contract = dict_value(task.get("contract"))
    summary = {
        "action_id": task.get("action_id"),
        "scope": task.get("scope"),
        "key": task.get("key"),
        "status": task.get("status"),
        "batch_id": task.get("batch_id"),
        "cadence": task.get("cadence"),
        "event_types": string_list(contract.get("event_types")),
        "required_fields": string_list(contract.get("required_fields")),
        "success_criteria": string_list(contract.get("success_criteria")),
    }
    for key in ("phase", "unblocks_action_ids"):
        values = string_list(task.get(key))
        if values:
            summary[key] = values
    if task.get("phase") and not summary.get("phase"):
        summary["phase"] = task.get("phase")
    return summary


def skill_invocation_output_contract() -> dict[str, Any]:
    return {
        "schema_version": 1,
        "control_plane": "Drive",
        "decision_authority": "Agent",
        "watch_role": "executor_only",
        "executor_boundary": "execute_agent_with_jit_overlay_and_safety_feedback",
        "payload_properties": [
            "decision_authority=Agent",
            "watch_role=executor_only",
            "control_plane=Drive",
            "executor_boundary=execute_agent_with_jit_overlay_and_safety_feedback",
            "standing_directives",
            "feedback_key",
            "visible_watchface_lines",
        ],
        "must_emit": [
            "agent_face_payload_or_evidence_request",
            "standing_directives",
            "feedback_key",
            "visible_watchface_lines_or_collection_focus",
        ],
        "must_not": [
            "stop_or_duty_cycle_microphone",
            "hard_code_background_image",
            "treat_stale_export_as_final_proof",
        ],
        "watch_executor_limits": [
            "microphone must not be stopped or duty-cycled",
            "local background images cannot satisfy background proof",
            "watch may only add bounded just-in-time safety/body/delivery overlays",
            "every overlay must be reported back to Agent",
        ],
    }


def build_agent_action_graph(plan: dict[str, Any]) -> dict[str, Any]:
    actions = [action for action in list_value(plan.get("required_actions")) if isinstance(action, dict)]
    schedule = dict_value(plan.get("agent_runtime_schedule"))
    work_order = dict_value(plan.get("agent_work_order"))
    batch_by_action = runtime_batch_by_action(schedule)
    task_by_action_id = {
        clean_action_id(task): task
        for task in list_value(work_order.get("action_tasks"))
        if isinstance(task, dict) and clean_action_id(task)
    }
    nodes = []
    edges = []
    for action in actions:
        action_id = str(action.get("action_id") or action_id_for_action(action))
        batch = batch_by_action.get(runtime_action_signature(action), {})
        task = dict_value(task_by_action_id.get(action_id))
        route = dict_value(task.get("agent_skill_route"))
        node = {
            "action_id": action_id,
            "node_type": "current_action",
            "scope": action.get("scope"),
            "key": action.get("key"),
            "status": action.get("status"),
            "batch_id": batch.get("id"),
            "batch_priority": batch.get("priority"),
            "cadence": batch.get("cadence"),
            "skill_ids": string_list(route.get("skill_ids")),
            "directive_feedback_keys": string_list(route.get("directive_feedback_keys")),
        }
        for key in ("phase", "blocked_check_count", "unblocks_checks", "unblocks_action_ids"):
            if action.get(key) is not None:
                node[key] = action.get(key)
        nodes.append(node)
        for unblocked in string_list(action.get("unblocks_action_ids")):
            edges.append(
                {
                    "from_action_id": action_id,
                    "to_action_id": unblocked,
                    "edge_type": "unblocks_after_adb_preflight",
                    "scope": str(action.get("scope") or ""),
                    "key": str(action.get("key") or ""),
                }
            )
    deferred_nodes = deferred_action_graph_nodes(plan)
    nodes.extend(deferred_nodes)
    return {
        "schema_version": 1,
        "role": "agent_action_dependency_graph",
        "decision_authority": "Agent",
        "watch_role": "executor_only",
        "not_just_in_time": True,
        "current_action_count": len(actions),
        "deferred_action_count": len(deferred_nodes),
        "node_count": len(nodes),
        "edge_count": len(edges),
        "nodes": nodes,
        "edges": edges,
    }


def deferred_action_graph_nodes(plan: dict[str, Any]) -> list[dict[str, Any]]:
    nodes = []
    for scope, report_value in sorted(dict_value(plan.get("final_install_deferred_device_checks")).items()):
        report = dict_value(report_value)
        checks = string_list(report.get("checks"))
        action_ids = string_list(report.get("deferred_action_ids"))
        blocked_by_action_id = report.get("blocked_by_action_id")
        for index, check in enumerate(checks):
            action_id = action_ids[index] if index < len(action_ids) else final_install_action_id(str(scope), check)
            nodes.append(
                {
                    "action_id": action_id,
                    "node_type": "deferred_final_install_check",
                    "scope": f"final_install:{scope}",
                    "key": check,
                    "status": "failed",
                    "blocked_by_action_ids": [blocked_by_action_id] if blocked_by_action_id else [],
                    "batch_id": "final_install_runtime_proof",
                    "cadence": "after_adb_preflight",
                }
            )
    return nodes


def build_agent_work_order(plan: dict[str, Any]) -> dict[str, Any]:
    actions = [action for action in list_value(plan.get("required_actions")) if isinstance(action, dict)]
    schedule = dict_value(plan.get("agent_runtime_schedule"))
    final_install_deferred = dict_value(plan.get("final_install_deferred_device_checks"))
    selected_scope_status = dict_value(plan.get("selected_deep_dive_scope_status"))
    field_proof = dict_value(plan.get("field_proof_requirements"))
    field_proof_ids = string_list(field_proof.get("requirement_ids"))
    field_proof_event_types = string_list(field_proof.get("event_types"))
    field_proof_required_fields = string_list(field_proof.get("required_fields"))
    batch_by_action = runtime_batch_by_action(schedule)
    action_tasks = [
        agent_work_order_task(action, batch_by_action.get(runtime_action_signature(action), {}))
        for action in actions
    ]
    skill_ids = sorted(
        {
            skill_id
            for task in action_tasks
            for skill_id in string_list(dict_value(task.get("agent_skill_route")).get("skill_ids"))
        }
    )
    directive_feedback_keys = sorted(
        {
            key
            for task in action_tasks
            for key in string_list(
                dict_value(task.get("agent_skill_route")).get("directive_feedback_keys")
            )
        }
    )
    event_types = sorted(
        {
            event
            for task in action_tasks
            for event in string_list(dict_value(task.get("contract")).get("event_types"))
        }
    )
    if dict_value(plan.get("agent_drive_dispatch_plan")):
        event_types = sorted(set(event_types) | {"agent_drive_dispatch_manifest"})
    event_types = sorted(set(event_types) | set(field_proof_event_types))
    feedback_keys = sorted(
        {
            key
            for task in action_tasks
            for key in string_list(dict_value(task.get("contract")).get("feedback_keys"))
        }
    )
    return {
        "schema_version": 1,
        "role": "agent_regular_cycle_work_order",
        "decision_authority": "Agent",
        "watch_role": "executor_only",
        "control_plane": "Drive",
        "not_just_in_time": True,
        "source_plan_role": plan.get("role"),
        "source_plan_status": plan.get("status") or plan.get("overall_status"),
        "source_required_action_count": len(actions),
        "action_task_count": len(action_tasks),
        "schedule_batch_count": positive_int_or_zero(schedule.get("batch_count")),
        "selected_deep_dive_item_count": positive_int_or_zero(
            selected_scope_status.get("selected_item_count")
        ),
        "selected_deep_dive_scope_status": selected_scope_status,
        "final_install_deferred_device_checks": final_install_deferred,
        "deferred_final_install_scope_count": len(final_install_deferred),
        "deferred_final_install_check_count": sum(
            len(string_list(dict_value(report).get("checks")))
            for report in final_install_deferred.values()
        ),
        "field_proof_requirement_count": len(field_proof_ids),
        "field_proof_required_field_count": len(field_proof_required_fields),
        "schedule_batches": [
            {
                "id": batch.get("id"),
                "priority": batch.get("priority"),
                "cadence": batch.get("cadence"),
                "purpose": batch.get("purpose"),
                "action_count": batch.get("action_count"),
            }
            for batch in list_value(schedule.get("batches"))
            if isinstance(batch, dict)
        ],
        "regular_cycle_contract": {
            "cadence": "regular_drive_payload_cycle",
            "inputs": event_types,
            "feedback_keys": feedback_keys,
            "skill_ids": skill_ids,
            "directive_feedback_keys": directive_feedback_keys,
            "field_proof_requirement_ids": field_proof_ids,
            "field_proof_event_types": field_proof_event_types,
            "field_proof_required_fields": field_proof_required_fields,
            "output_control_plane": "Drive",
            "required_payload_properties": [
                "decision_authority=Agent",
                "watch_role=executor_only",
                "control_plane=Drive",
                "executor_boundary=execute_agent_with_jit_overlay_and_safety_feedback",
                "standing_directives",
                "feedback_key",
                "visible_watchface_lines",
            ],
            "watch_executor_limits": [
                "microphone must not be stopped or duty-cycled",
                "local background images cannot satisfy background proof",
                "watch may only add bounded just-in-time safety/body/delivery overlays",
                "every overlay must be reported back to Agent",
            ],
        },
        "skill_route_count": len(skill_ids),
        "agent_skill_routes": agent_work_order_skill_routes(action_tasks),
        "operator_first_action_count": sum(
            1
            for task in action_tasks
            if str(task.get("scope", "")).startswith("final_install:")
            and task.get("batch_id") == "adb_preflight_recovery"
        ),
        "drive_payload_task_count": sum(
            1
            for task in action_tasks
            if task.get("batch_id") in {"agent_dashboard_collection", "watch_field_collection"}
        ),
        "completion_closeout_task_count": sum(
            1
            for task in action_tasks
            if task.get("batch_id") == "completion_audit_closeout"
        ),
        "action_tasks": action_tasks,
    }


def runtime_batch_by_action(schedule: dict[str, Any]) -> dict[tuple[str, str, str, str], dict[str, Any]]:
    mapping: dict[tuple[str, str, str, str], dict[str, Any]] = {}
    for batch in list_value(schedule.get("batches")):
        if not isinstance(batch, dict):
            continue
        for action in list_value(batch.get("actions")):
            if isinstance(action, dict):
                mapping[runtime_action_signature(action)] = batch
    return mapping


def agent_work_order_task(action: dict[str, Any], batch: dict[str, Any]) -> dict[str, Any]:
    contract = dict_value(action.get("evidence_contract"))
    summary = {
        "schema_version": contract.get("schema_version"),
        "event_types": string_list(contract.get("event_types")),
        "required_fields": string_list(contract.get("required_fields")),
        "success_criteria": string_list(contract.get("success_criteria")),
        "proof_blockers": string_list(contract.get("proof_blockers")),
        "feedback_keys": string_list(contract.get("feedback_keys")),
        "drive_target": contract.get("drive_target"),
        "decision_authority": contract.get("decision_authority"),
        "watch_role": contract.get("watch_role"),
    }
    drive_dispatch_contract = dict_value(contract.get("drive_dispatch_contract"))
    if drive_dispatch_contract:
        summary["drive_dispatch_contract"] = drive_dispatch_contract
    for key in (
        "item_id",
        "check",
        "requirement_id",
        "final_install_scope",
        "watch_label",
        "watch_family",
        "affected_watches",
        "status",
    ):
        if contract.get(key) is not None:
            summary[key] = contract.get(key)
    task = {
        "action_id": action.get("action_id") or action_id_for_action(action),
        "scope": action.get("scope"),
        "key": action.get("key"),
        "status": action.get("status"),
        "action": action.get("action"),
        "batch_id": batch.get("id"),
        "batch_priority": batch.get("priority"),
        "cadence": batch.get("cadence"),
        "contract": summary,
    }
    if action.get("phase"):
        task["phase"] = action.get("phase")
    if action.get("blocked_check_count") is not None:
        task["blocked_check_count"] = action.get("blocked_check_count")
    for key in ("unblocks_checks", "unblocks_action_ids"):
        values = string_list(action.get(key))
        if values:
            task[key] = values
    task["agent_skill_route"] = agent_skill_route_for_action(action, summary)
    return task


def agent_skill_route_for_action(action: dict[str, Any], contract: dict[str, Any]) -> dict[str, Any]:
    scope_items = agent_scope_items_for_action(action, contract)

    skill_ids = {
        skill_id
        for scope_item in scope_items
        for skill_id in AGENT_SKILLS_BY_SCOPE_ITEM.get(scope_item, [])
    }
    for event_type in string_list(contract.get("event_types")):
        skill_ids.update(AGENT_SKILLS_BY_EVENT_TYPE.get(event_type, []))
    if not skill_ids:
        skill_ids.add("evidence_triage")

    directive_feedback_keys = {
        key
        for scope_item in scope_items
        for key in AGENT_DIRECTIVES_BY_SCOPE_ITEM.get(scope_item, [])
    }
    directive_feedback_keys.update(string_list(contract.get("feedback_keys")))
    if not directive_feedback_keys:
        directive_feedback_keys.add("directive-multi-watch-data-completeness")

    return {
        "schema_version": 1,
        "decision_authority": "Agent",
        "watch_role": "executor_only",
        "cadence": "regular_drive_payload_cycle",
        "not_just_in_time": True,
        "skill_ids": sorted(skill_ids),
        "scope_items": sorted(scope_items),
        "directive_feedback_keys": sorted(directive_feedback_keys),
        "route_reason": skill_route_reason(action, contract),
    }


def agent_scope_items_for_action(action: dict[str, Any], contract: dict[str, Any]) -> set[str]:
    scope_items = set()
    requirement_id = str(contract.get("requirement_id") or action.get("key") or "")
    item_id = str(contract.get("item_id") or "")
    check = str(contract.get("check") or action.get("key") or "")
    final_check = check.split(":", 1)[0]
    scope_items.update(AGENT_SCOPE_BY_COMPLETION_REQUIREMENT.get(requirement_id, []))
    scope_items.update(AGENT_SCOPE_BY_DASHBOARD_ITEM.get(item_id, []))
    scope_items.update(AGENT_SCOPE_BY_WATCH_CHECK.get(check, []))
    if str(action.get("scope") or "").startswith("final_install:"):
        scope_items.update(AGENT_SCOPE_BY_FINAL_INSTALL_CHECK.get(final_check, []))
    if not scope_items:
        scope_items.add("item_8_agent_feedback_loop")
    return scope_items


def skill_route_reason(action: dict[str, Any], contract: dict[str, Any]) -> str:
    for field, label in (
        ("requirement_id", "completion requirement"),
        ("item_id", "dashboard item"),
        ("check", "watch/final-install check"),
    ):
        value = contract.get(field)
        if value:
            return f"{label} {value}"
    if action.get("scope") or action.get("key"):
        return f"{action.get('scope')}:{action.get('key')}"
    return "fallback evidence triage route"


def agent_work_order_skill_routes(action_tasks: list[dict[str, Any]]) -> list[dict[str, Any]]:
    routes: dict[str, dict[str, Any]] = {}
    for task in action_tasks:
        task_route = dict_value(task.get("agent_skill_route"))
        for skill_id in string_list(task_route.get("skill_ids")):
            route = routes.setdefault(
                skill_id,
                {
                    "skill_id": skill_id,
                    "decision_authority": "Agent",
                    "watch_role": "executor_only",
                    "cadence": "regular_drive_payload_cycle",
                    "not_just_in_time": True,
                    "action_task_count": 0,
                    "action_ids": set(),
                    "scope_items": set(),
                    "directive_feedback_keys": set(),
                },
            )
            route["action_task_count"] += 1
            route["action_ids"].add(str(task.get("action_id") or action_id_for_action(task)))
            route["scope_items"].update(string_list(task_route.get("scope_items")))
            route["directive_feedback_keys"].update(
                string_list(task_route.get("directive_feedback_keys"))
            )
    return [
        {
            **route,
            "action_ids": sorted(route["action_ids"]),
            "scope_items": sorted(route["scope_items"]),
            "directive_feedback_keys": sorted(route["directive_feedback_keys"]),
        }
        for _, route in sorted(routes.items())
    ]


def runtime_action_signature(action: dict[str, Any]) -> tuple[str, str, str, str]:
    return (
        str(action.get("scope") or ""),
        str(action.get("key") or ""),
        str(action.get("status") or ""),
        str(action.get("action") or ""),
    )


def action_id_for_action(action: dict[str, Any]) -> str:
    return "action__" + "__".join(
        slug_component(action.get(key))
        for key in ("scope", "key", "status")
    )


def clean_action_id(action: dict[str, Any]) -> str:
    value = action.get("action_id")
    return str(value) if value else ""


def slug_component(value: Any) -> str:
    text = str(value or "").strip().lower()
    chars: list[str] = []
    last_separator = False
    for char in text:
        if char.isalnum():
            chars.append(char)
            last_separator = False
        elif not last_separator:
            chars.append("_")
            last_separator = True
    slug = "".join(chars).strip("_")
    return slug or "unknown"


def with_action_id(action: dict[str, Any]) -> dict[str, Any]:
    action["action_id"] = action_id_for_action(action)
    return action


def positive_int_or_zero(value: Any) -> int:
    if isinstance(value, bool):
        return 0
    if isinstance(value, int) and value >= 0:
        return value
    return 0


def completion_next_runtime_plans(completion_audit: dict[str, Any]) -> list[dict[str, Any]]:
    plans = []
    for item in list_value(completion_audit.get("requirements")):
        if not isinstance(item, dict):
            continue
        status = str(item.get("status") or "")
        if status == "pass":
            continue
        item_id = str(item.get("id") or "unknown_requirement")
        action_status = completion_requirement_action_status(status)
        evidence = dict_value(item.get("evidence"))
        affected_watches = completion_requirement_affected_watches(item_id, evidence)
        required_action = completion_requirement_action_hint(item_id, evidence)
        plan = {
            "id": item_id,
            "title": item.get("title"),
            "status": status,
            "detail": item.get("detail"),
            "required_action": required_action,
            "evidence_contract": completion_requirement_evidence_contract(item_id, status),
            "required_actions": [
                requirement_action(
                    item_id,
                    action_status,
                    action_text=required_action,
                    affected_watches=affected_watches,
                )
            ],
        }
        if affected_watches:
            plan["affected_watches"] = affected_watches
        if item_id == "final_install_validation":
            plan["failed_device_checks"] = final_install_failed_device_checks(completion_audit)
            plan["failed_device_check_blockers"] = final_install_failed_device_check_blockers(completion_audit)
        plans.append(plan)
    return plans


def completion_requirement_action_status(status: str) -> str:
    return "failed" if status == "fail" else status


def final_install_failed_device_checks(completion_audit: dict[str, Any]) -> dict[str, list[str]]:
    requirement = requirement_by_id(completion_audit, "final_install_validation")
    evidence = dict_value(requirement.get("evidence"))
    failures = dict_value(evidence.get("failed_device_checks"))
    return {
        str(scope): string_list(checks)
        for scope, checks in failures.items()
        if string_list(checks)
    }


def final_install_failed_device_check_blockers(
    completion_audit: dict[str, Any]
) -> dict[str, dict[str, list[str]]]:
    requirement = requirement_by_id(completion_audit, "final_install_validation")
    evidence = dict_value(requirement.get("evidence"))
    blockers = dict_value(evidence.get("failed_device_check_blockers"))
    normalized: dict[str, dict[str, list[str]]] = {}
    for scope, checks_value in blockers.items():
        checks = dict_value(checks_value)
        scope_blockers = {
            str(check): string_list(values)
            for check, values in checks.items()
            if string_list(values)
        }
        if scope_blockers:
            normalized[str(scope)] = scope_blockers
    return normalized


def requirement_by_id(audit: dict[str, Any], requirement_id: str) -> dict[str, Any]:
    for item in list_value(audit.get("requirements")):
        if isinstance(item, dict) and item.get("id") == requirement_id:
            return item
    return {}


def final_install_failure_actions(
    failures: dict[str, list[str]],
    blockers: dict[str, dict[str, list[str]]] | None = None,
) -> list[dict[str, Any]]:
    blockers = blockers or {}
    actions = []
    for scope, checks in failures.items():
        preflight_blocker = final_install_preflight_blocker(checks) if scope != "pipeline" else None
        actionable_checks = [preflight_blocker] if preflight_blocker else checks
        deferred_checks = final_install_deferred_checks(checks) if preflight_blocker else []
        deferred_action_ids = [
            final_install_action_id(scope, deferred_check)
            for deferred_check in deferred_checks
        ]
        for check in actionable_checks:
            proof_blockers = string_list(dict_value(blockers.get(scope)).get(check))
            action = {
                "scope": f"final_install:{scope}",
                "status": "failed",
                "key": check,
                "action": final_install_check_action(check, scope),
                "evidence_contract": final_install_evidence_contract(
                    check,
                    scope=scope,
                    status="failed",
                    proof_blockers=proof_blockers,
                ),
            }
            if proof_blockers:
                action["proof_blockers"] = proof_blockers
            if preflight_blocker and check == preflight_blocker:
                action["phase"] = "adb_preflight"
                action["blocked_check_count"] = len(deferred_checks)
                action["unblocks_checks"] = deferred_checks
                action["unblocks_action_ids"] = deferred_action_ids
            actions.append(with_action_id(action))
    return actions


def final_install_evidence_contract(
    check: str,
    *,
    scope: str,
    status: str,
    proof_blockers: list[str] | None = None,
) -> dict[str, Any]:
    if check in {"adb_connect_failed", "adb_unreachable", "missing_serial"}:
        event_types = ["final_install_evidence", "adb_connect", "adb_get_state"]
        required_fields = [
            "serial",
            "adb_probe.adb_serial",
            "adb_probe.adb_reachable",
            "adb_probe.probe_error",
            "adb_probe.adb_connect_exit_code",
            "adb_probe.adb_connect_failure_kind",
            "adb_probe.adb_connect_recovery_action",
        ]
        success_criteria = [
            "wireless ADB serial is current and reachable",
            "adb get-state returns device before runtime facts are read",
            "failed connect output is classified with a machine recovery action",
        ]
    elif scope == "pipeline" or check in {"overall_ready_false", "pipeline_overall_ready"}:
        event_types = ["final_install_evidence", "pipeline_manifest", "multi_watch_readiness"]
        required_fields = [
            "pipeline_manifest_sha256",
            "pipeline_overall_ready",
            "post_install_pipeline_manifest_sha256",
            "post_install_pipeline_overall_ready",
            "multi_watch_readiness.overall_ready",
        ]
        success_criteria = [
            "final install evidence is pinned to the accepted pipeline manifest",
            "post-install pipeline and readiness matrix are ready",
            "manifest hashes match before install facts are accepted",
        ]
    elif check == "hrv_verified":
        event_types = ["final_install_evidence", "adb_probe", "health_snapshot", "hrv_rmssd"]
        required_fields = [
            "hrv_verified",
            "hrv_accepted_rmssd_present",
            "samsung_tracker_started",
            "samsung_ibi_sample_present",
            "hrv_available",
        ]
        success_criteria = [
            "Watch5 HRV is proven from accepted RMSSD",
            "Samsung tracker startup and IBI sample diagnostics are present",
            "failed/stale readiness matrices cannot set final HRV proof",
        ]
    else:
        event_types = ["final_install_evidence", "adb_probe", "clawhark_status", "multi_watch_readiness"]
        required_fields = [
            check,
            f"{check}_source",
            "adb_probe.status_readable",
            "agent_executor_contract_verified",
            "watchface_decision_trace_verified",
        ]
        diagnostic_field = FINAL_INSTALL_PROOF_BLOCKER_FIELDS.get(check)
        if diagnostic_field:
            required_fields.append(diagnostic_field)
        success_criteria = [
            "fact is proven by its declared machine source",
            "ADB-sourced facts have matching probe fields",
            "matrix-sourced facts are backed by the accepted post-install readiness matrix",
        ]
    contract = {
        "schema_version": 1,
        "final_install_scope": str(scope),
        "check": str(check),
        "status": status,
        "event_types": event_types,
        "required_fields": required_fields,
        "success_criteria": success_criteria,
        "drive_target": "Final install evidence JSON, ADB probe output, and post-install pipeline artifacts",
        "decision_authority": "Agent",
        "watch_role": "executor_only",
    }
    if proof_blockers:
        contract["proof_blockers"] = proof_blockers
        contract["success_criteria"] = success_criteria + [
            "proof blocker list is empty on the next final-install ADB probe"
        ]
    return contract


def final_install_deferred_device_checks(failures: dict[str, list[str]]) -> dict[str, dict[str, Any]]:
    deferred = {}
    for scope, checks in failures.items():
        if scope == "pipeline":
            continue
        preflight_blocker = final_install_preflight_blocker(checks)
        if not preflight_blocker:
            continue
        blocked_checks = final_install_deferred_checks(checks)
        if blocked_checks:
            deferred[str(scope)] = {
                "blocked_by": preflight_blocker,
                "blocked_by_action_id": final_install_action_id(scope, preflight_blocker),
                "checks": blocked_checks,
                "deferred_action_ids": [
                    final_install_action_id(scope, check)
                    for check in blocked_checks
                ],
            }
    return deferred


def final_install_preflight_blocker(checks: list[str]) -> str | None:
    check_set = set(checks)
    for check in FINAL_INSTALL_PREFLIGHT_CHECK_PRIORITY:
        if check in check_set:
            return check
    return None


def final_install_deferred_checks(checks: list[str]) -> list[str]:
    preflight_checks = set(FINAL_INSTALL_PREFLIGHT_CHECK_PRIORITY)
    return [check for check in checks if check not in preflight_checks]


def final_install_action_id(scope: str, check: str) -> str:
    return action_id_for_action(
        {
            "scope": f"final_install:{scope}",
            "key": check,
            "status": "failed",
        }
    )


def final_install_check_action(check: str, scope: str) -> str:
    if check in FINAL_INSTALL_CHECK_ACTION_HINTS:
        return FINAL_INSTALL_CHECK_ACTION_HINTS[check]
    for prefix, action in FINAL_INSTALL_CHECK_PREFIX_ACTION_HINTS.items():
        if check.startswith(prefix):
            return action
    return f"Resolve final install check {check} for {scope}."


def watch_next_runtime_plan(watch: dict[str, Any]) -> dict[str, Any]:
    failed_or_warn = []
    for check in list_value(watch.get("checks")):
        if not isinstance(check, dict):
            continue
        status = str(check.get("status") or "")
        if status in {"pass", "not_required"}:
            continue
        name = str(check.get("name") or "unknown_check")
        evidence_contract = watch_check_evidence_contract(
            name,
            watch_label=str(watch.get("label") or ""),
            watch_family=str(watch.get("family") or ""),
            status=status,
        )
        failed_or_warn.append(
            {
                "check": name,
                "status": status,
                "detail": check.get("detail"),
                "required_action": CHECK_ACTION_HINTS.get(
                    name,
                    f"Collect fresh runtime evidence for {name}.",
                ),
                "evidence_contract": evidence_contract,
            }
        )
    required_actions = [
        with_action_id(
            {
                "scope": f"watch:{watch.get('label')}",
                "status": item["status"],
                "key": item["check"],
                "action": item["required_action"],
                "evidence_contract": item["evidence_contract"],
            }
        )
        for item in failed_or_warn
    ]
    return {
        "label": watch.get("label"),
        "family": watch.get("family"),
        "ready": bool(watch.get("ready")),
        "source": watch.get("source"),
        "failed_or_unverified_checks": failed_or_warn,
        "required_actions": required_actions,
    }


def watch_check_evidence_contract(
    check: str,
    *,
    watch_label: str,
    watch_family: str,
    status: str,
) -> dict[str, Any]:
    template = WATCH_CHECK_EVIDENCE_CONTRACTS.get(check, {})
    return {
        "schema_version": 1,
        "check": check,
        "status": status,
        "watch_label": watch_label,
        "watch_family": watch_family,
        "event_types": list_value(template.get("event_types")),
        "required_fields": list_value(template.get("required_fields")),
        "success_criteria": list_value(template.get("success_criteria")),
        "drive_target": "ClawHark health JSONL and status bridge uploads",
        "decision_authority": "Agent",
        "watch_role": "executor_only",
    }


def item_next_runtime_plan(item: dict[str, Any]) -> dict[str, Any]:
    item_id = str(item.get("id") or "unknown_dashboard_item")
    status = str(item.get("status") or "unknown")
    evidence_contract = dashboard_item_evidence_contract(item_id, dict_value(item.get("evidence")), status)
    return {
        "id": item_id,
        "title": item.get("title"),
        "status": status,
        "detail": item.get("detail"),
        "evidence_contract": evidence_contract,
        "required_actions": [
            with_action_id(
                {
                    "scope": "dashboard",
                    "status": status,
                    "key": item_id,
                    "action": dashboard_item_action(item),
                    "evidence_contract": evidence_contract,
                }
            )
        ],
    }


def dashboard_item_evidence_contract(
    item_id: str,
    evidence: dict[str, Any],
    status: str,
) -> dict[str, Any]:
    template = DASHBOARD_EVIDENCE_CONTRACTS.get(item_id, {})
    contract = {
        "schema_version": 1,
        "item_id": item_id,
        "status": status,
        "affected_watches": dashboard_item_affected_watches(item_id, evidence),
        "event_types": list_value(template.get("event_types")),
        "required_fields": list_value(template.get("required_fields")),
        "feedback_keys": list_value(template.get("feedback_keys")),
        "success_criteria": list_value(template.get("success_criteria")),
        "drive_target": "ClawHark health JSONL and status bridge uploads",
        "decision_authority": "Agent",
        "watch_role": "executor_only",
    }
    missing_by_watch = dashboard_item_missing_by_watch(item_id, evidence)
    if missing_by_watch:
        contract["missing_by_watch"] = missing_by_watch
    return contract


def dashboard_item_affected_watches(item_id: str, evidence: dict[str, Any]) -> list[str]:
    affected = set(string_list(evidence.get("failing_watches")))
    affected.update(string_list(evidence.get("weak_watches")))
    for key in (
        "missing_priority_or_update_rows",
        "missing_overlay_audit_rows",
        "missing_watchface_decision_trace_rows",
        "false_positive_risk_watches",
        "zone2_runtime_proven_watches",
    ):
        affected.update(string_list(evidence.get(key)))
    for key in ("watch_models", "watch_scores", "watchface_decision_trace_contract_issues"):
        affected.update(str(watch) for watch in dict_value(evidence.get(key)).keys())
    if item_id == "item_6_stronger_cycling_detection":
        proven = set(string_list(evidence.get("zone2_runtime_proven_watches")))
        if proven:
            affected.difference_update(proven)
    return sorted(watch for watch in affected if watch)


def dashboard_item_missing_by_watch(item_id: str, evidence: dict[str, Any]) -> dict[str, list[str]]:
    missing: dict[str, list[str]] = {}
    if item_id in {"item_7_data_completeness_audit", "item_8_drive_control_plane_integrity"}:
        for watch, report_value in sorted(dict_value(evidence.get("watch_models")).items()):
            report = dict_value(report_value)
            values = (
                string_list(report.get("missing_required_signals"))
                + string_list(report.get("control_plane_missing"))
                + string_list(report.get("drive_root_blockers"))
            )
            if values:
                missing[str(watch)] = sorted(set(values))
    if item_id == "item_2_feedback_dashboard":
        for watch, issues in sorted(dict_value(evidence.get("watchface_decision_trace_contract_issues")).items()):
            values = string_list(issues)
            if values:
                missing[str(watch)] = values
    if item_id == "item_5_per_watch_battery_energy_model":
        for watch, report_value in sorted(dict_value(evidence.get("watch_models")).items()):
            report = dict_value(report_value)
            display_cadence = dict_value(report.get("display_cadence"))
            upload_trickle = dict_value(report.get("upload_trickle"))
            runtime_gaps = dict_value(report.get("runtime_gaps"))
            charging_sensor_suppression = dict_value(report.get("charging_sensor_suppression"))
            values = (
                string_list(report.get("missing"))
                + string_list(report.get("simulation_missing"))
                + string_list(report.get("simulation_charging_sensor_suppression_blockers"))
                + string_list(report.get("simulation_charging_sensor_suppression_warnings"))
                + string_list(display_cadence.get("blockers"))
                + string_list(display_cadence.get("warnings"))
                + string_list(upload_trickle.get("blockers"))
                + string_list(upload_trickle.get("warnings"))
                + string_list(runtime_gaps.get("blockers"))
                + string_list(runtime_gaps.get("warnings"))
                + string_list(charging_sensor_suppression.get("blockers"))
                + string_list(charging_sensor_suppression.get("warnings"))
            )
            if values:
                missing[str(watch)] = sorted(set(values))
    if item_id == "item_6_stronger_cycling_detection":
        for watch, report_value in sorted(dict_value(evidence.get("watch_models")).items()):
            report = dict_value(report_value)
            values = string_list(report.get("false_positive_risk_reasons"))
            if not bool(report.get("zone2_runtime_proven")):
                values.append("zone2_runtime_proof_missing")
            if values:
                missing[str(watch)] = sorted(set(values))
    return missing


def dashboard_item_action(item: dict[str, Any]) -> str:
    item_id = str(item.get("id") or "unknown_dashboard_item")
    evidence = dict_value(item.get("evidence"))
    if item_id == "item_2_feedback_dashboard":
        watches = sorted(
            set(string_list(evidence.get("missing_priority_or_update_rows"))) |
            set(string_list(evidence.get("missing_overlay_audit_rows"))) |
            set(string_list(evidence.get("missing_watchface_decision_trace_rows")))
        )
        return (
            "Collect watchface_decision_trace, Agent update-bundle, priority-feedback, "
            f"and overlay-audit rows for {format_scope_list(watches)}; traces must be "
            "Drive-backed, visible, learnable, and include feedback keys."
        )
    if item_id == "item_4_sensor_quality_scoring":
        return (
            "Recover weak sensor streams named by the dashboard sensor-quality scores "
            f"for {dashboard_watch_reason_summary(evidence)}; preserve unsilenced mic, "
            "Drive rows, fresh HR/movement, and Watch5 accepted IBI/RMSSD plus HRV "
            "quality/reset diagnostics."
        )
    if item_id == "item_5_per_watch_battery_energy_model":
        watches = format_scope_list(string_list(evidence.get("failing_watches")))
        return (
            f"Collect 16-hour-profile battery_runtime rows, adaptive_battery_interval rows, "
            f"adaptive_battery_mic_always_on=true evidence, 60s app/face refresh cadence fields, "
            f"recording upload trickle-budget rows, JSONL byte/event budget rows, "
            f"charging non-mic sensor suppression rows, "
            f"Drive transfer attribution with recording-upload sessions, and unsilenced mic runtime proof for {watches}; "
            "tune only non-mic cadences."
        )
    if item_id == "item_7_data_completeness_audit":
        return (
            "Collect family-required missing signals before acceptance: "
            f"{dashboard_missing_signal_summary(evidence)}."
        )
    if item_id == "item_8_drive_control_plane_integrity":
        watches = format_scope_list(string_list(evidence.get("failing_watches")))
        drive_root_blockers = dict_value(evidence.get("drive_root_blockers_by_watch"))
        if drive_root_blockers:
            cleanup_summary = drive_root_cleanup_summary(evidence)
            cleanup_sentence = f" Cleanup targets: {cleanup_summary}." if cleanup_summary else ""
            return (
                f"Clean Drive-root command blockers for {watches}: archive or delete duplicate active "
                "agent_face.json/background names, publish exactly one signed Agent "
                "ClawHark/agent_face.json, ensure the local export matches the newest Drive listing "
                "candidate for both the command and referenced background, resize or replace oversized backgrounds, then rerun "
                "agent_payload_contract.py --drive-root ... --drive-root-search ... --strict "
                "before the next Agent decision."
                f"{cleanup_sentence}"
            )
        return (
            f"Collect verified Drive manifest and Agent Face control-plane rows for {watches}: "
            "payload fingerprint declared+verified, marker SHA/bytes, schema v1, Agent "
            "authority, executor_only role, Drive control plane, decision ids, and canonical "
            "standing directive names/signals/feedback keys."
        )
    if item_id == "item_3_personalized_physiology_baselines":
        return (
            "Collect physiology baseline, confidence-positive, stress-calibration, movement, "
            "and sleep/recovery context rows; keep stress conclusions conservative while "
            "baseline maturity is incomplete."
        )
    if item_id == "item_6_stronger_cycling_detection":
        false_positive_summary = dashboard_cycling_false_positive_summary(evidence)
        false_positive_sentence = (
            f" False-positive audit: {false_positive_summary}."
            if false_positive_summary
            else ""
        )
        return (
            "Run the field-protocol cycling Zone 2 phase and collect explicit biking/exercise "
            "or strong inferred cycling rows, biking_hr face rows with exact Zx HR text, Target Z2 "
            "band text, Agent payload target BPM audit fields, stress suppression rows, and "
            "false-positive evidence such as ActiveUnknown/generic Active rows."
            f"{false_positive_sentence}"
        )
    return REQUIREMENT_ACTION_HINTS.get(
        item_id,
        f"Inspect dashboard report {item_id} and collect the missing machine-readable evidence it names.",
    )


def drive_root_cleanup_summary(evidence: dict[str, Any]) -> str:
    plans = dict_value(evidence.get("drive_root_cleanup_plan_by_watch"))
    if not plans:
        plans = {
            watch: dict_value(model).get("drive_root_cleanup_plan")
            for watch, model in dict_value(evidence.get("watch_models")).items()
            if dict_value(dict_value(model).get("drive_root_cleanup_plan"))
        }
    summaries: list[str] = []
    for watch, plan_value in sorted(plans.items()):
        plan = dict_value(plan_value)
        duplicate_parts: list[str] = []
        for action in list_value(plan.get("duplicate_name_actions"))[:4]:
            item = dict_value(action)
            name = str(item.get("name") or "unknown")
            keep = dict_value(item.get("keep"))
            keep_id = keep.get("id") or keep.get("modified_time") or "newest candidate"
            duplicate_parts.append(
                f"keep {name} {keep_id}, archive {int_value(item.get('archive_count'))} stale"
            )
        canonical = dict_value(plan.get("canonical_agent_face_json"))
        canonical_id = canonical.get("id")
        if canonical_id and not any("agent_face.json" in part for part in duplicate_parts):
            duplicate_parts.insert(0, f"keep agent_face.json {canonical_id}")
        suggested_background = plan.get("suggested_background_image")
        if suggested_background:
            duplicate_parts.append(f"set background_image={suggested_background}")
        if duplicate_parts:
            summaries.append(f"{watch}: " + "; ".join(duplicate_parts))
    return " | ".join(summaries)


def dashboard_watch_reason_summary(evidence: dict[str, Any]) -> str:
    watch_scores = dict_value(evidence.get("watch_scores"))
    parts = []
    for label, report_value in sorted(watch_scores.items()):
        report = dict_value(report_value)
        reasons = string_list(report.get("reasons"))[:3]
        if reasons:
            parts.append(f"{label} ({', '.join(reasons)})")
        else:
            parts.append(str(label))
    return "; ".join(parts) if parts else format_scope_list(string_list(evidence.get("failing_watches")))


def dashboard_cycling_false_positive_summary(evidence: dict[str, Any]) -> str:
    watch_models = dict_value(evidence.get("watch_models"))
    parts = []
    for label, report_value in sorted(watch_models.items()):
        report = dict_value(report_value)
        reasons = string_list(report.get("false_positive_risk_reasons"))[:4]
        generic_active = int_value(report.get("generic_active_rows"))
        executor_generic = int_value(report.get("executor_generic_active_rows"))
        details = []
        if reasons:
            details.append("reasons=" + ",".join(reasons))
        if generic_active > 0:
            details.append(f"generic_active_rows={generic_active}")
        if executor_generic > 0:
            details.append(f"executor_generic_active_rows={executor_generic}")
        if details:
            parts.append(f"{label} ({'; '.join(details)})")
    return " | ".join(parts)


def dashboard_missing_signal_summary(evidence: dict[str, Any]) -> str:
    watch_models = dict_value(evidence.get("watch_models"))
    parts = []
    for label, report_value in sorted(watch_models.items()):
        report = dict_value(report_value)
        missing = string_list(report.get("missing_required_signals"))[:6]
        if not missing:
            continue
        suffix = ", ... " if len(string_list(report.get("missing_required_signals"))) > len(missing) else ""
        parts.append(f"{label}: {', '.join(missing)}{suffix}")
    return "; ".join(parts) if parts else "the missing_required_signals named in the dashboard"


def format_scope_list(values: list[str]) -> str:
    clean = [value for value in values if value]
    if not clean:
        return "the affected watches"
    if len(clean) == 1:
        return clean[0]
    if len(clean) == 2:
        return f"{clean[0]} and {clean[1]}"
    return ", ".join(clean[:-1]) + f", and {clean[-1]}"


def completion_requirement_action_hint(requirement_id: str, evidence: dict[str, Any]) -> str:
    if requirement_id == "field_proof_validation":
        affected = completion_requirement_affected_watches(requirement_id, evidence)
        gaps = field_proof_gap_summary(evidence)
        if affected and gaps:
            return (
                f"Collect contract-valid field-proof summaries for {format_scope_list(affected)} only; "
                f"failing requirements: {gaps}."
            )
    if requirement_id == "item_2_mic_contract":
        affected = completion_requirement_affected_watches(requirement_id, evidence)
        gaps = mic_contract_gap_summary(evidence)
        if affected and gaps:
            return (
                f"Collect final-install microphone executor capture proof for {format_scope_list(affected)} only; "
                f"gaps: {gaps}. The microphone must remain always on."
            )
    if requirement_id == "required_watch_families":
        missing = string_list(evidence.get("missing_required_families"))
        failed = completion_requirement_affected_watches(requirement_id, evidence)
        if missing and failed:
            return (
                f"Collect missing required family proof for {format_scope_list(missing)} "
                f"and fix readiness gaps for {format_scope_list(failed)}."
            )
        if missing:
            return f"Collect missing required family proof for {format_scope_list(missing)}."
        if failed:
            return (
                f"Required watch families are already present; fix readiness gaps for "
                f"{format_scope_list(failed)} only before rerunning acceptance."
            )
    if requirement_id == "item_3_adaptive_battery":
        affected = completion_requirement_affected_watches(requirement_id, evidence)
        gaps = battery_completion_gap_summary(evidence)
        if affected and gaps:
            return (
                f"Run the 16-hour battery/governor field proof for {format_scope_list(affected)} only; "
                f"gaps: {gaps}. Preserve the always-on microphone and tune only non-mic work."
            )
    if requirement_id == "item_4_capability_layer":
        affected = completion_requirement_affected_watches(requirement_id, evidence)
        missing = dict_value(evidence.get("missing_executor_capability_maps"))
        if affected and missing:
            return (
                f"Collect missing capability maps for {format_scope_list(affected)} only; "
                f"missing maps: {capability_map_gap_summary(missing)}."
            )
    if requirement_id == "item_5_drive_manifest":
        affected = completion_requirement_affected_watches(requirement_id, evidence)
        gaps = completion_watch_check_gap_summary(
            evidence,
            {
                "drive_account": "drive_account",
                "drive_manifest": "drive_manifest_integrity",
                "background": "drive_background_image",
            },
        )
        if affected and gaps:
            return (
                "Collect Drive upload/download manifest integrity and Drive-only Agent Face "
                f"background proof for {format_scope_list(affected)} only; failing checks: {gaps}."
            )
    if requirement_id == "item_6_personal_physiology":
        affected = completion_requirement_affected_watches(requirement_id, evidence)
        gaps = physiology_gap_summary(evidence)
        if affected and gaps:
            return (
                f"Collect physiology baseline, confidence, movement context, and HRV-scored stress "
                f"evidence for {format_scope_list(affected)} only; gaps: {gaps}."
            )
    if requirement_id == "item_7_movement_cycling":
        affected = completion_requirement_affected_watches(requirement_id, evidence)
        gaps = cycling_completion_gap_summary(evidence)
        if affected and gaps:
            return (
                f"Run the trusted cycling/Zone 2 field-protocol phase for {format_scope_list(affected)} only; "
                f"blockers: {gaps}. Do not treat generic wrist movement as cycling proof."
            )
    if requirement_id == "item_8_agent_feedback_loop":
        affected = completion_requirement_affected_watches(requirement_id, evidence)
        gaps = feedback_loop_gap_summary(evidence)
        if affected and gaps:
            return (
                f"Collect Agent executor/update-bundle/decision-trace feedback proof for "
                f"{format_scope_list(affected)} only; gaps: {gaps}. Agent remains the decision maker."
            )
    if requirement_id == "final_install_validation":
        failures = final_install_failed_device_checks_from_evidence(evidence)
        gaps = final_install_scope_gap_summary(failures)
        if failures and final_install_failures_are_pipeline_readiness_only(failures):
            return (
                "Keep the clean machine-derived final-install component proof; only the "
                "post-install pipeline/readiness gate is blocking final acceptance. "
                f"Fix field/export readiness and rerun final-install evidence against a ready manifest; "
                f"current scopes: {gaps}."
            )
        if failures and gaps:
            return (
                "Resolve final-install runtime proof gaps before claiming completion; "
                f"failing scopes: {gaps}."
            )
    return REQUIREMENT_ACTION_HINTS.get(
        requirement_id,
        f"Collect evidence required by completion audit requirement {requirement_id}.",
    )


def capability_map_gap_summary(missing: dict[str, Any]) -> str:
    parts = []
    for label, values in sorted(missing.items()):
        fields = string_list(values)
        if not fields:
            continue
        shown = fields[:4]
        suffix = ", ..." if len(fields) > len(shown) else ""
        parts.append(f"{label}: {', '.join(shown)}{suffix}")
    return "; ".join(parts) or "capability map details from completion audit"


def completion_watch_check_gap_summary(
    evidence: dict[str, Any],
    check_keys: dict[str, str],
) -> str:
    by_watch: dict[str, list[str]] = {}
    for evidence_key, check_label in check_keys.items():
        report = dict_value(evidence.get(evidence_key))
        affected = set(string_list(report.get("failing")))
        affected.update(string_list(report.get("missing")))
        affected.update(string_list(report.get("warning_or_unverified")))
        for label in affected:
            by_watch.setdefault(label, []).append(check_label)
    parts = []
    for label, checks in sorted(by_watch.items()):
        unique = sorted(set(checks))
        parts.append(f"{label}: {', '.join(unique)}")
    return "; ".join(parts)


def summarized_watch_gaps(by_watch: dict[str, list[str]], limit: int = 5) -> str:
    parts = []
    for label, values in sorted(by_watch.items()):
        unique: list[str] = []
        seen: set[str] = set()
        for value in values:
            if not value or value in seen:
                continue
            unique.append(value)
            seen.add(value)
        if not unique:
            continue
        shown = unique[:limit]
        suffix = ", ..." if len(unique) > len(shown) else ""
        parts.append(f"{label}: {', '.join(shown)}{suffix}")
    return "; ".join(parts)


def add_watch_check_gaps(
    by_watch: dict[str, list[str]],
    evidence: dict[str, Any],
    evidence_key: str,
    label: str | None = None,
) -> None:
    report = dict_value(evidence.get(evidence_key))
    check = label or str(report.get("check") or evidence_key)
    for key in ("failing", "missing", "warning_or_unverified"):
        for watch in string_list(report.get(key)):
            by_watch.setdefault(watch, []).append(check)


def field_proof_gap_summary(evidence: dict[str, Any]) -> str:
    validations = dict_value(evidence.get("watch_validations"))
    if not validations:
        validations = dict_value(evidence.get("failed_watches"))
    by_watch: dict[str, list[str]] = {}
    for label, validation_value in validations.items():
        validation = dict_value(validation_value)
        values = (
            string_list(validation.get("shape_issues"))
            + string_list(validation.get("failing_requirement_ids"))
            + string_list(validation.get("warning_requirement_ids"))
            + [
                f"missing_{missing_id}"
                for missing_id in string_list(validation.get("missing_requirement_ids"))
            ]
        )
        if values:
            by_watch[str(label)] = values
    return summarized_watch_gaps(by_watch, limit=6)


def mic_contract_gap_summary(evidence: dict[str, Any]) -> str:
    by_watch: dict[str, list[str]] = {}
    for watch in string_list(evidence.get("missing_executor_capture_rows")):
        by_watch.setdefault(watch, []).append("executor_capture_rows_missing")
    for watch, count in dict_value(evidence.get("executor_capture_false_rows")).items():
        if int_value(count) > 0:
            by_watch.setdefault(str(watch), []).append("executor_capture_false_rows")
    add_watch_check_gaps(by_watch, evidence, "watch_checks", "mic_always_on")
    return summarized_watch_gaps(by_watch)


def battery_completion_gap_summary(evidence: dict[str, Any]) -> str:
    by_watch: dict[str, list[str]] = {}
    add_watch_check_gaps(by_watch, evidence, "watch_checks", "battery_16h_profile")
    for watch in string_list(evidence.get("not_meeting_target")):
        by_watch.setdefault(watch, []).append("not_meeting_16h_target")
    for watch in string_list(evidence.get("missing_adaptive_interval_rows")):
        by_watch.setdefault(watch, []).append("adaptive_interval_rows_missing")
    for watch in string_list(evidence.get("missing_mic_always_on_profile_rows")):
        by_watch.setdefault(watch, []).append("mic_always_on_profile_rows_missing")
    for watch, values in dict_value(evidence.get("charging_sensor_suppression_completion_blockers")).items():
        by_watch.setdefault(str(watch), []).extend(string_list(values))
    return summarized_watch_gaps(by_watch, limit=6)


def physiology_gap_summary(evidence: dict[str, Any]) -> str:
    by_watch: dict[str, list[str]] = {}
    for watch in string_list(evidence.get("missing_physiology")):
        by_watch.setdefault(watch, []).append("physiology_baseline_missing")
    for watch in string_list(evidence.get("missing_stress")):
        by_watch.setdefault(watch, []).append("stress_rows_missing")
    for watch in string_list(evidence.get("watch5_missing_hrv_scored_stress")):
        by_watch.setdefault(watch, []).append("watch5_hrv_scored_stress_missing")
    return summarized_watch_gaps(by_watch)


def cycling_completion_gap_summary(evidence: dict[str, Any]) -> str:
    by_watch: dict[str, list[str]] = {}
    add_watch_check_gaps(by_watch, evidence, "movement", "movement_to_ability")
    for watch in string_list(evidence.get("missing_executor_movement_rows")):
        by_watch.setdefault(watch, []).append("executor_movement_rows_missing")
    for watch, report_value in dict_value(evidence.get("cycling_runtime_rows")).items():
        report = dict_value(report_value)
        blockers = string_list(report.get("zone2_completion_blockers"))
        if blockers:
            by_watch.setdefault(str(watch), []).extend(blockers)
        elif not bool(report.get("zone2_runtime_proven")) and int_value(report.get("zone2_runtime_rows")) <= 0:
            by_watch.setdefault(str(watch), []).append("zone2_runtime_rows_missing")
    return summarized_watch_gaps(by_watch, limit=10)


def feedback_loop_gap_summary(evidence: dict[str, Any]) -> str:
    by_watch: dict[str, list[str]] = {}
    add_watch_check_gaps(by_watch, evidence, "executor_contract", "agent_executor_contract")
    for watch in string_list(evidence.get("missing_update_rows")):
        by_watch.setdefault(watch, []).append("feedback_loop.update_bundle_rows_missing")
    for watch in string_list(evidence.get("missing_overlay_audit")):
        by_watch.setdefault(watch, []).append("feedback_loop.overlay_audit_rows_missing")
    for watch in string_list(evidence.get("missing_watchface_decision_trace")):
        by_watch.setdefault(watch, []).append("feedback_loop.watchface_decision_trace_rows_missing")
    for watch in string_list(evidence.get("missing_priority_feedback")):
        by_watch.setdefault(watch, []).append("feedback_loop.priority_feedback_missing")
    for watch, trace_value in dict_value(evidence.get("watchface_decision_trace_contract_issues")).items():
        trace = dict_value(trace_value)
        issues = string_list(trace.get("contract_issues"))
        by_watch.setdefault(str(watch), []).extend(
            f"watchface_decision_trace:{issue}" for issue in issues
        )
    for watch, rows in dict_value(evidence.get("operational_chatter_primary_rows")).items():
        if int_value(rows) > 0:
            by_watch.setdefault(str(watch), []).append("operational_chatter_primary_rows")
    for watch, failure_value in dict_value(evidence.get("feedback_packet_failures")).items():
        failure = dict_value(failure_value)
        contract = dict_value(failure.get("contract"))
        issues = string_list(contract.get("issues"))
        if issues:
            by_watch.setdefault(str(watch), []).extend(issues)
        elif not bool(failure.get("ok")):
            by_watch.setdefault(str(watch), []).append("feedback_packet_not_ok")
    for watch, missing in dict_value(evidence.get("missing_agent_face_control_plane")).items():
        by_watch.setdefault(str(watch), []).extend(
            f"agent_face_control_plane:{value}"
            for value in string_list(missing)
        )
    if not by_watch and not bool(evidence.get("agent_decision_brief_ok", True)):
        by_watch["pipeline"] = ["agent_decision_brief_not_ok"]
    return summarized_watch_gaps(by_watch, limit=10)


def final_install_failed_device_checks_from_evidence(evidence: dict[str, Any]) -> dict[str, list[str]]:
    failures = dict_value(evidence.get("failed_device_checks"))
    return {
        str(scope): string_list(checks)
        for scope, checks in failures.items()
        if string_list(checks)
    }


def final_install_scope_gap_summary(failures: dict[str, list[str]]) -> str:
    return summarized_watch_gaps(failures, limit=8)


def final_install_failures_are_pipeline_readiness_only(
    failures: dict[str, list[str]]
) -> bool:
    if not failures:
        return False
    pipeline_checks = {"overall_ready_false", "pipeline_overall_ready"}
    device_pipeline_checks = {
        "post_install_pipeline_manifest:overall_ready_false",
        "post_install_pipeline_overall_ready",
    }
    for scope, checks in failures.items():
        check_set = set(checks)
        if scope == "pipeline":
            if not check_set.issubset(pipeline_checks):
                return False
            continue
        if not check_set.issubset(device_pipeline_checks):
            return False
    return True


def completion_requirement_affected_watches(
    requirement_id: str,
    evidence: dict[str, Any],
) -> list[str]:
    if requirement_id == "field_proof_validation":
        validations = dict_value(evidence.get("watch_validations"))
        if not validations:
            validations = dict_value(evidence.get("failed_watches"))
        affected = []
        for label, validation_value in validations.items():
            validation = dict_value(validation_value)
            has_gap = (
                str(validation.get("status") or "") != "pass"
                or bool(string_list(validation.get("shape_issues")))
                or bool(string_list(validation.get("failing_requirement_ids")))
                or bool(string_list(validation.get("missing_requirement_ids")))
                or bool(string_list(validation.get("warning_requirement_ids")))
            )
            if has_gap:
                affected.append(str(label))
        return sorted(label for label in affected if label.strip())
    if requirement_id == "item_2_mic_contract":
        affected = set(string_list(evidence.get("missing_executor_capture_rows")))
        affected.update(
            str(watch)
            for watch, count in dict_value(evidence.get("executor_capture_false_rows")).items()
            if int_value(count) > 0
        )
        report = dict_value(evidence.get("watch_checks"))
        affected.update(string_list(report.get("failing")))
        affected.update(string_list(report.get("missing")))
        affected.update(string_list(report.get("warning_or_unverified")))
        return sorted(str(label) for label in affected if str(label).strip())
    if requirement_id == "required_watch_families":
        return sorted(
            str(label)
            for label in string_list(evidence.get("failed_watches"))
            if str(label).strip()
        )
    if requirement_id == "item_3_adaptive_battery":
        affected = set()
        report = dict_value(evidence.get("watch_checks"))
        affected.update(string_list(report.get("failing")))
        affected.update(string_list(report.get("missing")))
        affected.update(string_list(report.get("warning_or_unverified")))
        affected.update(string_list(evidence.get("not_meeting_target")))
        affected.update(string_list(evidence.get("missing_adaptive_interval_rows")))
        affected.update(string_list(evidence.get("missing_mic_always_on_profile_rows")))
        affected.update(dict_value(evidence.get("charging_sensor_suppression_completion_blockers")).keys())
        return sorted(str(label) for label in affected if str(label).strip())
    if requirement_id == "item_5_drive_manifest":
        affected = set()
        for key in ("drive_account", "drive_manifest", "background"):
            report = dict_value(evidence.get(key))
            affected.update(string_list(report.get("failing")))
            affected.update(string_list(report.get("missing")))
            affected.update(string_list(report.get("warning_or_unverified")))
        return sorted(str(label) for label in affected if str(label).strip())
    if requirement_id == "item_6_personal_physiology":
        affected = set(string_list(evidence.get("missing_physiology")))
        affected.update(string_list(evidence.get("missing_stress")))
        affected.update(string_list(evidence.get("watch5_missing_hrv_scored_stress")))
        return sorted(str(label) for label in affected if str(label).strip())
    if requirement_id == "item_7_movement_cycling":
        affected = set(string_list(evidence.get("missing_executor_movement_rows")))
        report = dict_value(evidence.get("movement"))
        affected.update(string_list(report.get("failing")))
        affected.update(string_list(report.get("missing")))
        affected.update(string_list(report.get("warning_or_unverified")))
        for label, runtime_value in dict_value(evidence.get("cycling_runtime_rows")).items():
            runtime = dict_value(runtime_value)
            if string_list(runtime.get("zone2_completion_blockers")):
                affected.add(str(label))
        return sorted(str(label) for label in affected if str(label).strip())
    if requirement_id == "item_8_agent_feedback_loop":
        affected = set()
        report = dict_value(evidence.get("executor_contract"))
        affected.update(string_list(report.get("failing")))
        affected.update(string_list(report.get("missing")))
        affected.update(string_list(report.get("warning_or_unverified")))
        affected.update(string_list(evidence.get("missing_update_rows")))
        affected.update(string_list(evidence.get("missing_overlay_audit")))
        affected.update(string_list(evidence.get("missing_watchface_decision_trace")))
        affected.update(string_list(evidence.get("missing_priority_feedback")))
        affected.update(dict_value(evidence.get("watchface_decision_trace_contract_issues")).keys())
        affected.update(dict_value(evidence.get("operational_chatter_primary_rows")).keys())
        affected.update(dict_value(evidence.get("feedback_packet_failures")).keys())
        affected.update(dict_value(evidence.get("missing_agent_face_control_plane")).keys())
        return sorted(str(label) for label in affected if str(label).strip())
    if requirement_id == "final_install_validation":
        failures = final_install_failed_device_checks_from_evidence(evidence)
        return sorted(
            str(scope)
            for scope in failures
            if str(scope).strip() and str(scope) != "pipeline"
        )
    if requirement_id == "item_4_capability_layer":
        affected = set(dict_value(evidence.get("missing_executor_capability_maps")).keys())
        affected.update(dict_value(evidence.get("capability_blocker_rows")).keys())
        affected.update(string_list(evidence.get("watch5_hrv_not_proven")))
        return sorted(str(label) for label in affected if str(label).strip())
    return []


def requirement_action(
    requirement_id: str,
    status: str,
    *,
    action_text: str | None = None,
    affected_watches: list[str] | None = None,
) -> dict[str, Any]:
    action = {
        "scope": "completion_audit",
        "status": status,
        "key": requirement_id,
        "action": action_text
        or REQUIREMENT_ACTION_HINTS.get(
            requirement_id,
            f"Collect evidence required by completion audit requirement {requirement_id}.",
        ),
        "evidence_contract": completion_requirement_evidence_contract(requirement_id, status),
    }
    if affected_watches:
        action["affected_watches"] = affected_watches
    return with_action_id(action)


def completion_requirement_evidence_contract(requirement_id: str, status: str) -> dict[str, Any]:
    template = COMPLETION_EVIDENCE_CONTRACTS.get(
        requirement_id,
        {
            "event_types": ["completion_audit", "acceptance_manifest"],
            "required_fields": ["requirement_id", "status", "evidence", "failed_requirements"],
            "success_criteria": [
                "completion audit requirement has machine-readable evidence",
                "failed or unverified status is cleared by fresh accepted artifacts",
            ],
        },
    )
    return {
        "schema_version": 1,
        "requirement_id": requirement_id,
        "status": status,
        "event_types": list_value(template.get("event_types")),
        "required_fields": list_value(template.get("required_fields")),
        "success_criteria": list_value(template.get("success_criteria")),
        "drive_target": "Completion audit, acceptance manifest, and archived pipeline evidence",
        "decision_authority": "Agent",
        "watch_role": "executor_only",
    }


def dedupe_actions(actions: list[dict[str, Any]]) -> list[dict[str, Any]]:
    seen: set[tuple[str, str, str]] = set()
    result = []
    for action in actions:
        key = (
            str(action.get("scope")),
            str(action.get("key")),
            str(action.get("action")),
        )
        if key in seen:
            continue
        seen.add(key)
        result.append(action)
    return result


def build_agent_runtime_schedule(
    *,
    required_actions: list[dict[str, Any]],
    final_install_deferred: dict[str, dict[str, Any]],
    watch_plans: list[dict[str, Any]],
    dashboard_items: list[dict[str, Any]],
) -> dict[str, Any]:
    batches: list[dict[str, Any]] = []
    preflight_actions = [
        action for action in required_actions
        if action.get("phase") == "adb_preflight"
    ]
    pipeline_actions = [
        action for action in required_actions
        if str(action.get("scope")) == "final_install:pipeline"
    ]
    final_install_runtime_actions = [
        action for action in required_actions
        if str(action.get("scope")).startswith("final_install:")
        and str(action.get("scope")) != "final_install:pipeline"
        and action.get("phase") != "adb_preflight"
    ]
    dashboard_actions = [
        action for action in required_actions
        if str(action.get("scope")) == "dashboard"
    ]
    watch_actions = [
        action for action in required_actions
        if str(action.get("scope")).startswith("watch:")
    ]
    completion_actions = [
        action for action in required_actions
        if str(action.get("scope")) == "completion_audit"
    ]
    append_schedule_batch(
        batches,
        batch_id="adb_preflight_recovery",
        priority=10,
        cadence="next_live_window",
        purpose=(
            "Recover watch reachability before Agent or the operator spends effort on "
            "runtime facts that cannot be read yet."
        ),
        actions=preflight_actions,
        deferred=final_install_deferred,
        success_evidence=[
            "adb connect succeeds for every required network serial",
            "final install evidence can read adb get-state=device before runtime facts",
        ],
    )
    append_schedule_batch(
        batches,
        batch_id="pipeline_manifest_alignment",
        priority=20,
        cadence="after_adb_preflight",
        purpose=(
            "Collect fresh post-install exports and keep final-install evidence pinned to "
            "the exact accepted pipeline manifest."
        ),
        actions=pipeline_actions,
        success_evidence=[
            "accepted pipeline manifest overall_ready=true",
            "final install evidence manifest SHA matches the accepted pipeline",
        ],
    )
    append_schedule_batch(
        batches,
        batch_id="final_install_runtime_proof",
        priority=25,
        cadence="after_adb_preflight",
        purpose=(
            "Collect device-level final-install proof once ADB is reachable and the pipeline "
            "manifest is aligned."
        ),
        actions=final_install_runtime_actions,
        success_evidence=[
            "app and watchface packages are installed and selected",
            "mic, Drive payload, background, watchface tap, decision trace, and Watch5 HRV proofs pass",
        ],
    )
    append_schedule_batch(
        batches,
        batch_id="agent_dashboard_collection",
        priority=30,
        cadence="regular_drive_payload_cycle",
        purpose=(
            "Give Agent the feedback, sensor quality, battery, completeness, and Drive "
            "control-plane evidence it needs for the next regular payload."
        ),
        actions=dashboard_actions,
        item_ids=[
            str(item.get("id"))
            for item in dashboard_items
            if item.get("status") not in {"pass", "warn"}
        ],
        success_evidence=[
            "dashboard item reports become pass or acceptable warn",
            "watchface decision traces include Drive-backed Agent decisions and feedback keys",
        ],
    )
    append_schedule_batch(
        batches,
        batch_id="watch_field_collection",
        priority=40,
        cadence="post_install_field_window",
        purpose=(
            "Collect per-watch runtime streams to each watch's ability after preflight "
            "and install evidence are healthy."
        ),
        actions=watch_actions,
        watch_labels=[
            str(plan.get("label"))
            for plan in watch_plans
            if list_value(plan.get("failed_or_unverified_checks"))
        ],
        success_evidence=[
            "Pixel and Watch5 rows satisfy family-specific readiness checks",
            "Watch5 HRV is backed by accepted RMSSD/IBI evidence when available",
        ],
    )
    append_schedule_batch(
        batches,
        batch_id="completion_audit_closeout",
        priority=50,
        cadence="after_fresh_exports",
        purpose=(
            "Rerun completion and acceptance gates once Agent has fresh evidence from "
            "the previous batches."
        ),
        actions=completion_actions,
        success_evidence=[
            "completion audit has no failed or unverified requirements",
            "acceptance replay verification is valid",
        ],
    )
    return {
        "schema_version": 1,
        "role": "agent_runtime_schedule",
        "decision_authority": "Agent",
        "watch_role": "executor_only",
        "not_just_in_time": True,
        "batch_count": len(batches),
        "batches": batches,
    }


def append_schedule_batch(
    batches: list[dict[str, Any]],
    *,
    batch_id: str,
    priority: int,
    cadence: str,
    purpose: str,
    actions: list[dict[str, Any]],
    success_evidence: list[str],
    deferred: dict[str, dict[str, Any]] | None = None,
    item_ids: list[str] | None = None,
    watch_labels: list[str] | None = None,
) -> None:
    deferred = deferred or {}
    if not actions and not deferred and not item_ids and not watch_labels:
        return
    batch: dict[str, Any] = {
        "id": batch_id,
        "priority": priority,
        "cadence": cadence,
        "purpose": purpose,
        "action_count": len(actions),
        "actions": [schedule_action_reference(action) for action in actions],
        "success_evidence": success_evidence,
    }
    if deferred:
        batch["deferred_device_checks"] = [
            {
                "scope": str(scope),
                "blocked_by": dict_value(report).get("blocked_by"),
                "blocked_by_action_id": dict_value(report).get("blocked_by_action_id"),
                "deferred_check_count": len(string_list(dict_value(report).get("checks"))),
                "checks": string_list(dict_value(report).get("checks")),
                "deferred_action_ids": string_list(dict_value(report).get("deferred_action_ids")),
            }
            for scope, report in sorted(deferred.items())
        ]
    if item_ids:
        batch["dashboard_item_ids"] = sorted(set(item_ids))
    if watch_labels:
        batch["watch_labels"] = sorted(set(watch_labels))
    batches.append(batch)


def schedule_action_reference(action: dict[str, Any]) -> dict[str, Any]:
    reference = {
        "action_id": action.get("action_id") or action_id_for_action(action),
        "scope": action.get("scope"),
        "key": action.get("key"),
        "status": action.get("status"),
        "action": action.get("action"),
    }
    if action.get("phase"):
        reference["phase"] = action.get("phase")
    if action.get("blocked_check_count") is not None:
        reference["blocked_check_count"] = action.get("blocked_check_count")
    for key in ("unblocks_checks", "unblocks_action_ids"):
        values = string_list(action.get(key))
        if values:
            reference[key] = values
    evidence_contract = dict_value(action.get("evidence_contract"))
    if evidence_contract:
        reference["evidence_contract"] = evidence_contract
    return reference


def render_next_runtime_evidence_markdown(plan: dict[str, Any]) -> str:
    status = plan.get("status") or plan.get("overall_status")
    lines = [
        "# Agent Next Runtime Evidence",
        "",
        f"Status: {status}",
        f"Ready for completion claim: {'yes' if plan.get('ready_for_completion_claim') else 'no'}",
        "",
        "## Blockers",
        "",
    ]
    blockers = string_list(plan.get("blockers"))
    lines.extend(f"- {blocker}" for blocker in blockers or ["none"])
    goal_status = dict_value(plan.get("goal_status_table"))
    goal_items = [item for item in list_value(goal_status.get("items")) if isinstance(item, dict)]
    if goal_items:
        lines += [
            "",
            "## Goal Status",
            "",
            "| Item | Area | Status | Required Actions | Evidence Needed |",
            "| --- | --- | --- | ---: | --- |",
        ]
        for item in goal_items:
            fields = string_list(item.get("required_fields"))[:4]
            suffix = ", ..." if len(string_list(item.get("required_fields"))) > len(fields) else ""
            evidence = ", ".join(fields) + suffix if fields else "none"
            lines.append(
                f"| {item.get('item_number')} | {item.get('area')} | {item.get('status')} | "
                f"{item.get('required_action_count')} | {evidence} |"
            )
    selected_scope = dict_value(plan.get("selected_deep_dive_scope_status"))
    selected_items = [
        item for item in list_value(selected_scope.get("items")) if isinstance(item, dict)
    ]
    if selected_items:
        lines += [
            "",
            "## Selected Deep-Dive Items",
            "",
            "| Item | Improvement | Status | Direct Actions | Shared Prereqs | Skills |",
            "| --- | --- | --- | ---: | ---: | --- |",
        ]
        for item in selected_items:
            skills = ", ".join(string_list(item.get("skill_ids"))[:3])
            if len(string_list(item.get("skill_ids"))) > 3:
                skills += ", ..."
            lines.append(
                f"| {item.get('selected_item_number')} | {item.get('selected_improvement')} | "
                f"{item.get('status')} | {item.get('direct_required_action_count')} | "
                f"{item.get('shared_prerequisite_action_count')} | {skills or 'none'} |"
            )
    drive_dispatch = dict_value(plan.get("agent_drive_dispatch_plan"))
    if drive_dispatch:
        background = dict_value(drive_dispatch.get("background"))
        lines += ["", "## Agent Drive Dispatch", ""]
        lines.append(f"- valid: {'yes' if drive_dispatch.get('valid') else 'no'}")
        lines.append(f"- manifest_file: {drive_dispatch.get('manifest_file')}")
        lines.append(f"- target_drive_account: {drive_dispatch.get('target_drive_account')}")
        lines.append(f"- payload_entry_count: {drive_dispatch.get('payload_entry_count')}")
        lines.append(f"- background_entry_count: {drive_dispatch.get('background_entry_count')}")
        lines.append(
            "- active_command_manifest_required: "
            f"{'yes' if drive_dispatch.get('active_command_manifest_required') else 'no'}"
        )
        lines.append(f"- drive_paths: {', '.join(string_list(drive_dispatch.get('drive_paths')))}")
        lines.append(
            f"- payload_keys: {', '.join(string_list(drive_dispatch.get('payload_keys')))}"
        )
        lines.append(
            f"- background: {background.get('source_file')} -> {background.get('drive_path')} "
            f"sha256={background.get('sha256')}"
        )
        failures = string_list(drive_dispatch.get("failures"))
        if failures:
            lines.append(f"- failures: {', '.join(failures)}")
    field_proof = dict_value(plan.get("field_proof_requirements"))
    field_requirements = [
        item for item in list_value(field_proof.get("requirements")) if isinstance(item, dict)
    ]
    if field_requirements:
        lines += ["", "## Field Proof Requirements", ""]
        lines.append(f"- source_tracker: {field_proof.get('source_tracker')}")
        lines.append(f"- requirement_count: {field_proof.get('requirement_count')}")
        lines.append(
            f"- event_types: {', '.join(string_list(field_proof.get('event_types')))}"
        )
        for requirement in field_requirements:
            fields = string_list(requirement.get("required_fields"))[:6]
            suffix = ", ..." if len(string_list(requirement.get("required_fields"))) > len(fields) else ""
            linked = string_list(requirement.get("linked_action_ids"))
            lines.append(
                f"- {requirement.get('id')}: item {requirement.get('goal_item')}; "
                f"fields={', '.join(fields)}{suffix}; "
                f"linked_actions={len(linked)}"
            )
    lines += ["", "## Required Actions", ""]
    for action in list_value(plan.get("required_actions")):
        if not isinstance(action, dict):
            continue
        action_id = action.get("action_id") or action_id_for_action(action)
        lines.append(
            f"- {action_id}: {action.get('scope')} / {action.get('key')} ({action.get('status')}): "
            f"{action.get('action')}"
        )
        contract = dict_value(action.get("evidence_contract"))
        event_types = string_list(contract.get("event_types"))
        if event_types:
            lines.append(f"  evidence_event_types: {', '.join(event_types)}")
        proof_blockers = string_list(action.get("proof_blockers"))
        if proof_blockers:
            lines.append(f"  proof_blockers: {', '.join(proof_blockers)}")
        drive_contract = dict_value(dict_value(action.get("evidence_contract")).get("drive_dispatch_contract"))
        if drive_contract:
            lines.append(f"  drive_dispatch_manifest: {drive_contract.get('manifest_file')}")
            lines.append(f"  drive_dispatch_paths: {', '.join(string_list(drive_contract.get('drive_paths')))}")
        unblocks = string_list(action.get("unblocks_action_ids"))
        if unblocks:
            lines.append(f"  unblocks_action_ids: {', '.join(unblocks)}")
    if not list_value(plan.get("required_actions")):
        lines.append("- none")
    completion_plans = [
        item for item in list_value(plan.get("completion_requirement_plans"))
        if isinstance(item, dict)
    ]
    if completion_plans:
        lines += ["", "## Completion Requirement Plans", ""]
        for item in completion_plans:
            contract = dict_value(item.get("evidence_contract"))
            actions = [action for action in list_value(item.get("required_actions")) if isinstance(action, dict)]
            lines.append(f"### {item.get('id')}")
            lines.append(f"- status: {item.get('status')}")
            lines.append(f"- action_count: {len(actions)}")
            event_types = string_list(contract.get("event_types"))
            if event_types:
                lines.append(f"- evidence_event_types: {', '.join(event_types)}")
            fields = string_list(contract.get("required_fields"))[:8]
            suffix = ", ..." if len(string_list(contract.get("required_fields"))) > len(fields) else ""
            if fields:
                lines.append(f"- required_fields: {', '.join(fields)}{suffix}")
            lines.append("")
    schedule = dict_value(plan.get("agent_runtime_schedule"))
    if schedule:
        lines += ["", "## Agent Runtime Schedule", ""]
        for batch in list_value(schedule.get("batches")):
            if not isinstance(batch, dict):
                continue
            lines.append(f"### {batch.get('priority')} - {batch.get('id')}")
            lines.append(f"- cadence: {batch.get('cadence')}")
            lines.append(f"- purpose: {batch.get('purpose')}")
            lines.append(f"- action_count: {batch.get('action_count')}")
            for deferred in list_value(batch.get("deferred_device_checks")):
                if isinstance(deferred, dict):
                    lines.append(
                        f"- deferred {deferred.get('scope')}: "
                        f"{deferred.get('deferred_check_count')} checks blocked by "
                        f"{deferred.get('blocked_by')}"
                    )
            lines.append("")
    graph = dict_value(plan.get("agent_action_graph"))
    if graph:
        lines += ["", "## Agent Action Graph", ""]
        lines.append(f"- current_action_count: {graph.get('current_action_count')}")
        lines.append(f"- deferred_action_count: {graph.get('deferred_action_count')}")
        lines.append(f"- edge_count: {graph.get('edge_count')}")
        for edge in list_value(graph.get("edges")):
            if isinstance(edge, dict):
                lines.append(
                    f"- {edge.get('from_action_id')} -> {edge.get('to_action_id')} "
                    f"({edge.get('edge_type')})"
                )
        lines.append("")
    skill_plan = dict_value(plan.get("agent_skill_execution_plan"))
    if skill_plan:
        lines += ["", "## Agent Skill Execution Plan", ""]
        lines.append(f"- role: {skill_plan.get('role')}")
        lines.append(f"- control_plane: {skill_plan.get('control_plane')}")
        lines.append(f"- skill_invocation_count: {skill_plan.get('skill_invocation_count')}")
        lines.append(f"- covered_action_count: {skill_plan.get('covered_action_count')}")
        lines.append(f"- deferred_action_count: {skill_plan.get('deferred_action_count')}")
        lines.append(
            f"- selected_item_skill_queue_count: "
            f"{skill_plan.get('selected_item_skill_queue_count')}"
        )
        for invocation in list_value(skill_plan.get("skill_invocations")):
            if not isinstance(invocation, dict):
                continue
            lines.append(
                f"- {invocation.get('skill_id')}: "
                f"{invocation.get('action_count')} actions; "
                f"{len(string_list(invocation.get('deferred_action_ids')))} deferred; "
                f"fields={len(string_list(invocation.get('required_fields')))}; "
                f"batches={', '.join(string_list(invocation.get('batch_ids'))) or 'none'}"
            )
        lines.append("")
    selected_item_skill_queues = dict_value(plan.get("agent_selected_item_skill_queues"))
    selected_queue_items = [
        item for item in list_value(selected_item_skill_queues.get("items"))
        if isinstance(item, dict)
    ]
    if selected_queue_items:
        lines += ["", "## Selected Item Skill Queues", ""]
        lines.append(f"- queue_count: {selected_item_skill_queues.get('queue_count')}")
        lines += [
            "",
            "| Item | Direct Skill Queues | Shared Skill Queues | First Direct Skill |",
            "| --- | ---: | ---: | --- |",
        ]
        for item in selected_queue_items:
            direct_queues = [
                queue for queue in list_value(item.get("direct_skill_queues"))
                if isinstance(queue, dict)
            ]
            first_skill = direct_queues[0].get("skill_id") if direct_queues else "none"
            lines.append(
                f"| {item.get('selected_item_number')} | "
                f"{item.get('direct_skill_queue_count')} | "
                f"{item.get('shared_prerequisite_skill_queue_count')} | "
                f"{first_skill} |"
            )
        lines.append("")
    work_order = dict_value(plan.get("agent_work_order"))
    if work_order:
        regular_cycle = dict_value(work_order.get("regular_cycle_contract"))
        lines += ["", "## Agent Work Order", ""]
        lines.append(f"- role: {work_order.get('role')}")
        lines.append(f"- control_plane: {work_order.get('control_plane')}")
        lines.append(f"- source_required_action_count: {work_order.get('source_required_action_count')}")
        lines.append(f"- action_task_count: {work_order.get('action_task_count')}")
        lines.append(f"- selected_deep_dive_item_count: {work_order.get('selected_deep_dive_item_count')}")
        lines.append(f"- selected_item_skill_queue_count: {work_order.get('selected_item_skill_queue_count')}")
        lines.append(f"- operator_first_action_count: {work_order.get('operator_first_action_count')}")
        lines.append(
            f"- deferred_final_install_scope_count: "
            f"{work_order.get('deferred_final_install_scope_count')}"
        )
        lines.append(
            f"- deferred_final_install_check_count: "
            f"{work_order.get('deferred_final_install_check_count')}"
        )
        lines.append(f"- drive_payload_task_count: {work_order.get('drive_payload_task_count')}")
        lines.append(f"- completion_closeout_task_count: {work_order.get('completion_closeout_task_count')}")
        lines.append(f"- regular_cycle_inputs: {', '.join(string_list(regular_cycle.get('inputs')))}")
        lines.append(f"- regular_cycle_feedback_keys: {', '.join(string_list(regular_cycle.get('feedback_keys')))}")
        lines.append(f"- agent_skill_ids: {', '.join(string_list(regular_cycle.get('skill_ids')))}")
        lines.append(
            "- directive_feedback_keys: "
            f"{', '.join(string_list(regular_cycle.get('directive_feedback_keys')))}"
        )
        skill_routes = [
            route for route in list_value(work_order.get("agent_skill_routes"))
            if isinstance(route, dict)
        ]
        if skill_routes:
            lines += ["", "### Agent Skill Routes", ""]
            for route in skill_routes:
                lines.append(
                    f"- {route.get('skill_id')}: "
                    f"{route.get('action_task_count')} tasks; "
                    f"scope_items={', '.join(string_list(route.get('scope_items')))}; "
                    f"directive_keys={', '.join(string_list(route.get('directive_feedback_keys')))}"
                )
        lines.append("")
    dashboard_plans = [
        item for item in list_value(plan.get("dashboard_item_plans"))
        if isinstance(item, dict) and dict_value(item.get("evidence_contract"))
    ]
    if dashboard_plans:
        lines += ["", "## Dashboard Evidence Contracts", ""]
        for item in dashboard_plans:
            contract = dict_value(item.get("evidence_contract"))
            lines.append(f"### {item.get('id')}")
            lines.append(f"- affected_watches: {format_scope_list(string_list(contract.get('affected_watches')))}")
            lines.append(f"- event_types: {', '.join(string_list(contract.get('event_types')))}")
            lines.append(f"- feedback_keys: {', '.join(string_list(contract.get('feedback_keys')))}")
            fields = string_list(contract.get("required_fields"))[:8]
            suffix = ", ..." if len(string_list(contract.get("required_fields"))) > len(fields) else ""
            lines.append(f"- required_fields: {', '.join(fields)}{suffix}")
            lines.append("")
    lines += ["", "## Watch Plans", ""]
    for watch in list_value(plan.get("watch_plans")):
        if not isinstance(watch, dict):
            continue
        lines.append(f"### {watch.get('label')} ({watch.get('family')})")
        checks = list_value(watch.get("failed_or_unverified_checks"))
        if not checks:
            lines.append("- no watch-specific runtime gaps")
        for check in checks:
            if isinstance(check, dict):
                lines.append(
                    f"- {check.get('check')} ({check.get('status')}): {check.get('required_action')}"
                )
                contract = dict_value(check.get("evidence_contract"))
                event_types = string_list(contract.get("event_types"))
                if event_types:
                    lines.append(f"  evidence_event_types: {', '.join(event_types)}")
        lines.append("")
    final_install_failures = dict_value(plan.get("final_install_failed_device_checks"))
    final_install_blockers = dict_value(plan.get("final_install_failed_device_check_blockers"))
    if final_install_failures:
        lines += ["## Final Install Failures", ""]
        for scope, checks in final_install_failures.items():
            lines.append(f"### {scope}")
            scope_blockers = dict_value(final_install_blockers.get(scope))
            for check in string_list(checks):
                lines.append(f"- {check}: {final_install_check_action(check, scope)}")
                proof_blockers = string_list(scope_blockers.get(check))
                if proof_blockers:
                    lines.append(f"  proof_blockers: {', '.join(proof_blockers)}")
            lines.append("")
    deferred_install = dict_value(plan.get("final_install_deferred_device_checks"))
    if deferred_install:
        lines += ["## Deferred Final Install Checks", ""]
        for scope, report_value in sorted(deferred_install.items()):
            report = dict_value(report_value)
            lines.append(f"### {scope}")
            lines.append(f"- blocked_by: {report.get('blocked_by')}")
            lines.append(f"- blocked_by_action_id: {report.get('blocked_by_action_id')}")
            checks = string_list(report.get("checks"))
            action_ids = string_list(report.get("deferred_action_ids"))
            for index, check in enumerate(checks):
                action_id = action_ids[index] if index < len(action_ids) else ""
                suffix = f" ({action_id})" if action_id else ""
                lines.append(f"- {check}{suffix}")
            lines.append("")
    lines += ["## Final Runtime Phases", ""]
    lines.extend(f"- {phase}" for phase in string_list(plan.get("final_runtime_phases")))
    return "\n".join(lines)


def reject_install_evidence_for_output_manifest(
    output_dir: Path,
    install_evidence_path: Path | None,
) -> None:
    if install_evidence_path is None or not install_evidence_path.is_file():
        return
    try:
        evidence = json.loads(install_evidence_path.read_text())
    except json.JSONDecodeError:
        return
    if not isinstance(evidence, dict):
        return
    output_manifest = (output_dir / "manifest.json").expanduser().resolve()
    references = [evidence.get("pipeline_manifest")]
    references.extend(
        device.get("post_install_pipeline_manifest")
        for device in list_value(evidence.get("devices"))
        if isinstance(device, dict)
    )
    if any(resolves_to_path(reference, output_manifest) for reference in references):
        raise SystemExit(
            "--install-evidence already points at this pipeline output manifest. "
            "Final install evidence is pinned to existing manifest bytes; run "
            "agent_export_pipeline.py first without --install-evidence, then run "
            "agent_completion_audit.py or agent_acceptance_run.py with "
            "--pipeline-dir and that final install evidence."
        )


def resolves_to_path(value: Any, expected_path: Path) -> bool:
    if not isinstance(value, str) or not value.strip():
        return False
    try:
        return Path(value).expanduser().resolve() == expected_path
    except OSError:
        return False


def write_json(path: Path, data: dict[str, Any]) -> None:
    path.write_text(json.dumps(data, indent=2, sort_keys=True) + "\n")


def archive_field_protocol(source: Path, target_dir: Path) -> Path:
    protocol_path = agent_field_protocol.protocol_json_path(source)
    if not protocol_path.is_file():
        return source
    source_dir = source if source.is_dir() else protocol_path.parent
    if source_dir.resolve() == target_dir.resolve():
        return target_dir
    if target_dir.exists():
        shutil.rmtree(target_dir)
    target_dir.mkdir(parents=True, exist_ok=True)
    shutil.copyfile(protocol_path, target_dir / "field_protocol.json")
    markdown = source_dir / "field_protocol.md"
    if markdown.is_file():
        shutil.copyfile(markdown, target_dir / "field_protocol.md")
    authority_pack = source_dir / agent_field_protocol.AUTHORITY_PACK_FILE_NAME
    if authority_pack.is_file():
        shutil.copyfile(authority_pack, target_dir / authority_pack.name)
    skill_pack = source_dir / agent_field_protocol.SKILL_PACK_FILE_NAME
    if skill_pack.is_file():
        shutil.copyfile(skill_pack, target_dir / skill_pack.name)
    drive_dispatch_manifest = source_dir / agent_field_protocol.DRIVE_DISPATCH_MANIFEST_FILE_NAME
    if drive_dispatch_manifest.is_file():
        shutil.copyfile(drive_dispatch_manifest, target_dir / drive_dispatch_manifest.name)
    background_image = source_dir / agent_field_protocol.BACKGROUND_IMAGE_FILE_NAME
    if background_image.is_file():
        shutil.copyfile(background_image, target_dir / background_image.name)
    for key in agent_field_protocol.REQUIRED_PAYLOAD_KEYS:
        payload = source_dir / f"{key}.json"
        if payload.is_file():
            shutil.copyfile(payload, target_dir / payload.name)
    return target_dir


def safe_file_label(label: str) -> str:
    safe = "".join(ch if ch.isalnum() or ch in {"-", "_"} else "_" for ch in label.strip())
    return safe.strip("_") or "watch"


def string_list(value: Any) -> list[str]:
    return [str(item) for item in list_value(value) if isinstance(item, str) and item.strip()]


def list_value(value: Any) -> list[Any]:
    return value if isinstance(value, list) else []


def dict_value(value: Any) -> dict[str, Any]:
    return value if isinstance(value, dict) else {}


def int_value(value: Any) -> int:
    if isinstance(value, bool):
        return 0
    if isinstance(value, int):
        return value
    if isinstance(value, float):
        return int(value)
    if isinstance(value, str) and value.strip().lstrip("-").isdigit():
        return int(value.strip())
    return 0


if __name__ == "__main__":
    raise SystemExit(main(sys.argv[1:]))
