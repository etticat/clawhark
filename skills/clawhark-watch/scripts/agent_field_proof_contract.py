"""Shared Agent item 2-8 field-proof contract."""

from __future__ import annotations

from collections import Counter
from typing import Any


FIELD_PROOF_SOURCE_TRACKER = "docs/AGENT_ITEMS_2_8_GOAL_TRACKER.md#field-proof-still-needed"
FIELD_PROOF_STATUSES = {"pass", "warn", "fail"}

FIELD_PROOF_REQUIREMENTS = [
    {
        "id": "battery_attribution_every_runtime_row",
        "goal_item": 3,
        "tracker_requirement": "`battery_attribution_*` fields in every `battery_runtime` row.",
        "event_types": ["battery_runtime"],
        "required_fields": [
            "battery_attribution_schema_version",
            "battery_attribution_confidence",
            "battery_attribution_total_drain_percent_per_hour",
            "battery_attribution_audio_percent_per_hour",
            "battery_attribution_upload_percent_per_hour",
            "battery_attribution_health_sensors_percent_per_hour",
            "battery_attribution_render_percent_per_hour",
            "battery_attribution_idle_percent_per_hour",
            "battery_attribution_evidence",
        ],
        "success_criteria": [
            "every accepted battery_runtime row carries battery attribution schema, confidence, bucket rates, and evidence",
            "audio, upload, health-sensor, render, and idle buckets sum against the observed drain model",
        ],
        "contract_refs": {
            "completion_requirement_ids": ["item_3_adaptive_battery"],
            "dashboard_item_ids": ["item_5_per_watch_battery_energy_model"],
            "watch_check_ids": ["battery_16h_profile"],
        },
    },
    {
        "id": "display_cadence_60s",
        "goal_item": 3,
        "tracker_requirement": "Display cadence proof must pass with 60 second Agent Face and main activity refresh.",
        "event_types": ["battery_runtime", "health_snapshot", "dynamic_face", "complication_insight"],
        "required_fields": [
            "display_cadence_status",
            "agent_face_render_interval_ms",
            "main_activity_refresh_ms",
            "display_cadence_blockers",
        ],
        "success_criteria": [
            "display_cadence.status is pass",
            "latest and count evidence show agent_face_render_interval_ms=60000 and main_activity_refresh_ms=60000",
        ],
        "contract_refs": {
            "completion_requirement_ids": ["item_3_adaptive_battery"],
            "dashboard_item_ids": ["item_5_per_watch_battery_energy_model"],
            "watch_check_ids": ["battery_16h_profile"],
        },
    },
    {
        "id": "recording_upload_trickle_attributed",
        "goal_item": 3,
        "tracker_requirement": "Recording uploads must be trickle-budgeted and attributed to Drive transfer sessions.",
        "event_types": ["drive_manifest", "drive_transfer_attribution", "battery_runtime"],
        "required_fields": [
            "upload_trickle_status",
            "upload_ceiling.status",
            "upload_ceiling.proven_30m_upload_ceiling",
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
        ],
        "success_criteria": [
            "upload_trickle.status is pass with recording_upload_budget_rows > 0",
            "recording trickle, health, investigation, and Agent Face sync intervals are all at or below 30 minutes",
            "recording_upload_last_batch_attempted never exceeds recording_upload_batch_limit",
            "every recording-upload manifest has matching drive_transfer_recording_upload_rows evidence",
        ],
        "contract_refs": {
            "completion_requirement_ids": ["item_3_adaptive_battery", "item_5_drive_manifest"],
            "dashboard_item_ids": ["item_5_per_watch_battery_energy_model"],
            "watch_check_ids": ["battery_16h_profile", "drive_manifest_integrity"],
        },
    },
    {
        "id": "health_jsonl_budget_compaction",
        "goal_item": 3,
        "tracker_requirement": "JSONL byte/event budget proof must identify noisy streams and compaction/omitted-source evidence.",
        "event_types": ["health_snapshot", "battery_runtime", "agent_update_bundle"],
        "required_fields": [
            "health_jsonl_bytes_per_hour",
            "health_jsonl_events_per_hour",
            "health_jsonl_budget_status",
            "health_jsonl_top_event_rates",
            "health_jsonl_top_event_bytes",
            "health_evidence_compaction_version",
            "health_evidence_compaction_omitted_sources",
            "agent_face_payload_compaction_expected",
            "agent_face_payload_compacted_rows",
            "agent_face_payload_compaction_event_types",
            "agent_face_payload_compaction_markers",
            "agent_face_payload_compaction_versions",
            "agent_face_payload_omitted_sources",
        ],
        "success_criteria": [
            "bytes/hour and events/hour are under the configured soak budget",
            "compacted rows and omitted-source evidence are present so raw probes do not dominate all-day logs",
            "Agent Face/update payload rows are compacted when Agent decision rows are present",
        ],
        "contract_refs": {
            "completion_requirement_ids": ["item_3_adaptive_battery", "item_8_agent_feedback_loop"],
            "dashboard_item_ids": ["item_5_per_watch_battery_energy_model"],
        },
    },
    {
        "id": "event_byte_family_attribution",
        "goal_item": 3,
        "tracker_requirement": "`top_event_type_bytes` / `top_event_bytes` must show byte-heavy event families.",
        "event_types": ["health_snapshot", "battery_runtime"],
        "required_fields": [
            "top_event_type_bytes",
            "top_event_bytes",
            "health_jsonl_event_bytes_by_type",
            "health_jsonl_top_event_bytes",
        ],
        "success_criteria": [
            "Agent sees byte-heavy event families separately from high-frequency event families",
            "battery planning can distinguish row churn from payload byte pressure",
        ],
        "contract_refs": {
            "completion_requirement_ids": ["item_3_adaptive_battery"],
            "dashboard_item_ids": ["item_5_per_watch_battery_energy_model"],
        },
    },
    {
        "id": "hrv_reset_churn_control",
        "goal_item": 6,
        "tracker_requirement": "Samsung HRV `sensor_gap_reset` churn must be lower and explainable.",
        "event_types": ["hrv_rmssd", "samsung_heart_rate_continuous", "health_snapshot"],
        "required_fields": [
            "sensor_gap_reset_rejections",
            "sensor_gap_reset_rejection_share",
            "hrv_rmssd_rejected_reason",
            "clears_accepted_hrv",
            "previous_hrv_rmssd_ms",
            "samsung_heart_rate_continuous_clean_ibi_count",
        ],
        "success_criteria": [
            "sensor_gap_reset churn stays below the dashboard/feedback high-churn threshold",
            "reset diagnostics preserve previous accepted RMSSD context instead of erasing usable HRV evidence",
        ],
        "contract_refs": {
            "completion_requirement_ids": ["item_4_capability_layer", "item_6_personal_physiology"],
            "dashboard_item_ids": ["item_4_sensor_quality_scoring"],
            "watch_check_ids": ["hrv_to_ability"],
            "final_install_checks": ["hrv_verified"],
        },
    },
    {
        "id": "hrv_quality_weighted_stress",
        "goal_item": 6,
        "tracker_requirement": "Accepted RMSSD rows must carry HRV quality/count fields and stress quality weighting.",
        "event_types": ["hrv_rmssd", "stress", "samsung_heart_rate_continuous", "health_snapshot"],
        "required_fields": [
            "hrv_quality",
            "hrv_sample_quality",
            "hrv_clean_rr_count",
            "hrv_raw_rr_count",
            "hrv_low_confidence_rr_count",
            "stress_hrv_quality_weight",
            "stress_hrv_diagnostic_adjustment",
        ],
        "success_criteria": [
            "low-confidence HRV remains available to Agent with reduced stress weight",
            "stress never treats HRV as simply present or absent without quality/count evidence",
        ],
        "contract_refs": {
            "completion_requirement_ids": ["item_4_capability_layer", "item_6_personal_physiology"],
            "dashboard_item_ids": [
                "item_3_personalized_physiology_baselines",
                "item_4_sensor_quality_scoring",
            ],
            "watch_check_ids": ["hrv_to_ability"],
            "final_install_checks": ["hrv_verified"],
        },
    },
    {
        "id": "charging_mic_only_sensor_suppression",
        "goal_item": 3,
        "tracker_requirement": "Fresh charging rows must suppress non-mic sensors while microphone stays active.",
        "event_types": ["battery_runtime", "health_snapshot", "mic_heartbeat", "samsung_heart_rate_continuous"],
        "required_fields": [
            "adaptive_battery_charging_sensor_suppression_enabled",
            "adaptive_battery_charging_sensor_suppressed",
            "adaptive_battery_non_mic_sensor_tracking_enabled",
            "adaptive_battery_mic_always_on",
            "adaptive_battery_charging_policy_rows",
            "adaptive_battery_charging_sensor_policy_enabled_false",
            "adaptive_battery_charging_sensor_suppressed_false_rows",
            "adaptive_battery_charging_non_mic_sensor_tracking_true",
            "adaptive_battery_charging_mic_always_on_false",
            "adaptive_battery_charging_sensor_suppressed_true",
            "adaptive_battery_non_mic_sensor_tracking_false",
            "adaptive_battery_mic_always_on_true",
            "mic_session_active",
            "mic_silenced_by_system",
        ],
        "success_criteria": [
            "charging pressure disables non-mic sensors and clears Samsung tracker-start evidence",
            "microphone capture remains active and unsilenced while charging",
        ],
        "contract_refs": {
            "completion_requirement_ids": ["item_2_mic_contract", "item_3_adaptive_battery"],
            "dashboard_item_ids": ["item_5_per_watch_battery_energy_model"],
            "watch_check_ids": ["mic_always_on", "battery_16h_profile"],
            "final_install_checks": ["mic_unsilenced"],
        },
    },
    {
        "id": "generic_active_hidden_from_face",
        "goal_item": 7,
        "tracker_requirement": "No generic Active/MOVE user-facing watchface state while sitting.",
        "event_types": ["dynamic_face", "complication_insight", "watchface_decision_trace", "motion_summary"],
        "required_fields": [
            "dynamic_face_mode",
            "watchface_decision_trace_visible_lines",
            "movement_mode",
            "executor_generic_active_rows",
            "generic_active_rows",
        ],
        "success_criteria": [
            "generic ActiveUnknown/MOVE evidence is audit-only and does not become visible face copy",
            "sitting or still evidence renders as neutral status unless Agent explicitly supplies a face payload",
        ],
        "contract_refs": {
            "completion_requirement_ids": ["item_7_movement_cycling"],
            "dashboard_item_ids": ["item_6_stronger_cycling_detection"],
            "watch_check_ids": ["movement_to_ability", "watchface_decision_trace_contract"],
        },
    },
    {
        "id": "generic_active_false_positive_audit",
        "goal_item": 7,
        "tracker_requirement": "Dashboard/feedback movement evidence must explain generic Active rows as false-positive risk.",
        "event_types": ["user_activity", "motion_summary", "daily_metric", "stress"],
        "required_fields": [
            "generic_active_rows",
            "executor_generic_active_rows",
            "activity_generic_active_rows",
            "false_positive_risk",
            "false_positive_risk_reasons",
        ],
        "success_criteria": [
            "ActiveUnknown/generic Active rows are counted and named as false-positive risk",
            "generic active evidence never satisfies trusted cycling or exercise stress-suppression proof by itself",
        ],
        "contract_refs": {
            "completion_requirement_ids": ["item_7_movement_cycling"],
            "dashboard_item_ids": ["item_6_stronger_cycling_detection"],
            "watch_check_ids": ["movement_to_ability"],
        },
    },
    {
        "id": "zone2_trusted_cycling_only",
        "goal_item": 7,
        "tracker_requirement": "Zone 2 mode may activate only for explicit or trusted cycling evidence.",
        "event_types": ["user_activity", "motion_summary", "daily_metric", "dynamic_face", "stress"],
        "required_fields": [
            "trusted_cycling_context",
            "trusted_cycling_context_rows",
            "explicit_biking_rows",
            "cycling_inferred_evidence_rows",
            "zone2_runtime_rows",
            "stress_exercise_blocked_rows",
        ],
        "success_criteria": [
            "Zone 2 rows are backed by explicit biking/exercise or strong inferred cycling evidence",
            "stress warnings are suppressed or reframed only inside trusted cycling context",
        ],
        "contract_refs": {
            "completion_requirement_ids": ["item_7_movement_cycling"],
            "dashboard_item_ids": ["item_6_stronger_cycling_detection"],
            "watch_check_ids": ["movement_to_ability"],
        },
    },
    {
        "id": "zone2_face_exact_target",
        "goal_item": 7,
        "tracker_requirement": "Zone 2 face proof must include biking_hr, exact `Zx <HR>` text, Target Z2 text, and payload target BPM fields.",
        "event_types": ["dynamic_face", "complication_insight", "user_activity", "motion_summary"],
        "required_fields": [
            "biking_hr",
            "zone2_exact_heart_rate_rows",
            "zone2_target_band_rows",
            "zone2_guidance_rows",
            "zone2_payload_target_rows",
            "zone2_runtime_rows",
            "trusted_cycling_context_rows",
            "accepted_heart_rate",
            "cycling_zone_2_low_bpm",
            "cycling_zone_2_high_bpm",
        ],
        "success_criteria": [
            "visible watchface rows include compact zone text such as Z1 118 and Target Z2 low-high",
            "Agent payload target BPM fields are present and valid before target tuning is accepted",
        ],
        "contract_refs": {
            "completion_requirement_ids": ["item_7_movement_cycling", "item_8_agent_feedback_loop"],
            "dashboard_item_ids": ["item_6_stronger_cycling_detection"],
            "watch_check_ids": ["movement_to_ability", "watchface_decision_trace_contract"],
        },
    },
    {
        "id": "drive_payload_reject_legacy_unsigned",
        "goal_item": 5,
        "tracker_requirement": "Legacy/unsigned Drive payloads must be rejected before watch activation.",
        "event_types": ["drive_manifest", "dynamic_face", "complication_insight", "agent_update_bundle"],
        "required_fields": [
            "agent_face_control_plane_verified",
            "payload_fingerprint_declared_true",
            "payload_fingerprint_verified_true",
            "marker_payload_sha256_rows",
            "decision_authorities.Agent",
            "watch_roles.executor_only",
            "control_planes.Drive",
            "agent_face_contract_valid",
        ],
        "success_criteria": [
            "watch activation rejects stale, unsigned, or invalid Agent Face payloads",
            "Drive payload rows prove Agent authority, executor-only role, and verified payload fingerprint",
        ],
        "contract_refs": {
            "completion_requirement_ids": ["item_5_drive_manifest", "item_8_agent_feedback_loop"],
            "dashboard_item_ids": ["item_8_drive_control_plane_integrity"],
            "watch_check_ids": ["drive_manifest_integrity", "agent_executor_contract"],
            "final_install_checks": [
                "agent_drive_payload_verified",
                "agent_watchface_plan_verified",
            ],
        },
    },
    {
        "id": "drive_root_cleanup_clean",
        "goal_item": 5,
        "tracker_requirement": "Drive root must have one active signed agent_face.json and clean duplicate/background evidence.",
        "event_types": ["drive_manifest", "dynamic_face", "complication_insight"],
        "required_fields": [
            "drive_root_search_present",
            "drive_root_duplicate_name_count",
            "drive_root_blockers",
            "drive_root_cleanup_plan",
            "drive_root_cleanup_plan.status",
            "active_command_manifest",
            "active_command_manifest.status",
            "active_command_manifest.ready",
            "active_command_manifest.agent_face_json.local_sha256",
            "agent_face_rejection",
            "agent_face_rejection.present",
            "agent_face_json_drive_search_count",
            "latest_agent_face_json_drive_file_id",
            "referenced_background_drive_search_count",
            "latest_referenced_background_drive_file_id",
        ],
        "success_criteria": [
            "drive_root_cleanup_plan.status is clean",
            "active_command_manifest.status is ready",
            "active_command_manifest.ready is true",
            "active command manifest identifies the active payload hash",
            "no current on-watch Agent Face payload rejection marker is present",
            "exactly one newest active signed ClawHark/agent_face.json remains and stale duplicates are archived",
            "referenced background names resolve to unique current Drive bytes",
        ],
        "contract_refs": {
            "completion_requirement_ids": ["item_5_drive_manifest", "item_8_agent_feedback_loop"],
            "dashboard_item_ids": ["item_8_drive_control_plane_integrity"],
            "watch_check_ids": ["drive_manifest_integrity", "drive_background_image"],
            "final_install_checks": [
                "agent_drive_payload_verified",
                "agent_drive_background_verified",
            ],
        },
    },
    {
        "id": "raw_probe_cooldown_soak",
        "goal_item": 6,
        "tracker_requirement": "Raw probe cooldown behavior must be proven over a multi-hour soak.",
        "event_types": ["health_snapshot", "samsung_raw_sensor_probe", "hrv_rmssd"],
        "required_fields": [
            "samsung_raw_sensor_probe_ref_at_ms",
            "raw_probe_reference_rows",
            "raw_probe_reference_event_types",
            "health_evidence_compaction_omitted_sources",
            "health_jsonl_events_per_hour",
            "health_jsonl_bytes_per_hour",
        ],
        "success_criteria": [
            "raw probes are referenced through compacted evidence rather than high-rate JSONL loops",
            "multi-hour soak stays inside JSONL event/byte budget while preserving diagnostic references",
        ],
        "contract_refs": {
            "completion_requirement_ids": ["item_4_capability_layer", "item_6_personal_physiology"],
            "dashboard_item_ids": [
                "item_4_sensor_quality_scoring",
                "item_5_per_watch_battery_energy_model",
            ],
            "watch_check_ids": ["hrv_to_ability"],
        },
    },
    {
        "id": "stress_prior_blending",
        "goal_item": 6,
        "tracker_requirement": "`stress_score_blended_with_prior` and `stress_prior_*` fields must exist when sparse physiology uses prior context.",
        "event_types": ["stress", "heart_rate", "hrv_rmssd", "motion_summary"],
        "required_fields": [
            "stress_score_blended_with_prior",
            "stress_prior_score",
            "stress_prior_weight",
            "stress_prior_age_ms",
            "stress_prior_sources",
            "physiology_fresh_signal_rows",
        ],
        "success_criteria": [
            "stress can look back with decayed prior weighting when fresh physiology is sparse",
            "Agent sees prior score, weight, age, and sources instead of a stuck or blank stress value",
        ],
        "contract_refs": {
            "completion_requirement_ids": ["item_6_personal_physiology"],
            "dashboard_item_ids": ["item_3_personalized_physiology_baselines"],
            "watch_check_ids": ["hrv_to_ability", "live_heart_rate"],
        },
    },
    {
        "id": "runtime_gap_diagnostic",
        "goal_item": 2,
        "tracker_requirement": "`runtime_gap_diagnostic` rows must explain long heartbeat/scheduler gaps by channel.",
        "event_types": ["runtime_gap_diagnostic", "mic_heartbeat", "health_snapshot", "motion_summary"],
        "required_fields": [
            "runtime_gap_diagnostic_rows",
            "runtime_gap_diagnostic_channels",
            "runtime_gap_diagnostic_reasons",
            "runtime_gap_ms",
            "runtime_gap_expected_intervals_missed",
            "runtime_gap_mic_max_gap_ms",
            "runtime_gap_global_max_gap_ms",
            "runtime_gap_movement_max_gap_ms",
            "runtime_gap_exceeds_mic_continuity_limit",
        ],
        "success_criteria": [
            "long gaps are tied to mic, movement, global, and event-type evidence",
            "sampled healthy mic rows are not accepted as continuous proof if diagnostic gaps exceed the mic limit",
        ],
        "contract_refs": {
            "completion_requirement_ids": ["item_2_mic_contract", "item_3_adaptive_battery"],
            "dashboard_item_ids": ["item_5_per_watch_battery_energy_model"],
            "watch_check_ids": ["mic_always_on"],
        },
    },
    {
        "id": "package_versions_current_export_and_adb",
        "goal_item": 4,
        "tracker_requirement": "ADB final-install evidence and exported summaries must prove current app/WFF package versions.",
        "event_types": ["final_install_evidence", "adb_probe", "health_snapshot", "multi_watch_readiness"],
        "required_fields": [
            "package_versions_current",
            "package_versions.current",
            "app_version_name",
            "app_version_code",
            "watchface_version_name",
            "watchface_version_code",
            "app_watchface_version_aligned",
        ],
        "success_criteria": [
            "ADB final-install proof shows the installed app and WFF packages match the current Gradle build",
            "fresh exported Drive/war-log summary also reports package_versions.current=true",
        ],
        "contract_refs": {
            "completion_requirement_ids": ["item_4_capability_layer", "final_install_validation"],
            "dashboard_item_ids": ["item_7_data_completeness_audit"],
            "watch_check_ids": ["agent_executor_contract"],
            "final_install_checks": ["package_versions_current"],
        },
    },
]

FIELD_PROOF_REQUIREMENT_IDS: tuple[str, ...] = tuple(
    str(requirement["id"]) for requirement in FIELD_PROOF_REQUIREMENTS
)

FIELD_PROOF_REQUIREMENTS_BY_ID = {
    str(requirement["id"]): requirement for requirement in FIELD_PROOF_REQUIREMENTS
}


def field_proof_expected_requirements() -> dict[str, dict[str, Any]]:
    return {
        str(requirement["id"]): {
            "id": str(requirement["id"]),
            "goal_item": int(requirement["goal_item"]),
            "tracker_requirement": str(requirement["tracker_requirement"]),
            "event_types": tuple(str(value) for value in requirement.get("event_types", ())),
            "required_fields": tuple(str(value) for value in requirement.get("required_fields", ())),
            "success_criteria": tuple(
                str(value) for value in requirement.get("success_criteria", ())
            ),
            "contract_refs": _contract_refs(requirement.get("contract_refs")),
        }
        for requirement in FIELD_PROOF_REQUIREMENTS
    }


def validate_export_field_proof_status(field_proof: dict[str, Any]) -> dict[str, Any]:
    if not field_proof:
        return {
            "status": "fail",
            "reported_status": "fail",
            "source_tracker": None,
            "requirement_count": 0,
            "expected_requirement_count": len(FIELD_PROOF_REQUIREMENT_IDS),
            "status_counts": {},
            "requirement_ids": [],
            "missing_requirement_ids": list(FIELD_PROOF_REQUIREMENT_IDS),
            "extra_requirement_ids": [],
            "failing_requirement_ids": ["field_proof_summary_missing"],
            "warning_requirement_ids": [],
            "shape_issues": ["field_proof_summary_missing"],
        }

    expected_ids = list(FIELD_PROOF_REQUIREMENT_IDS)
    expected_requirements = field_proof_expected_requirements()
    reported_status = str(field_proof.get("status") or "fail")
    requirement_ids = _string_list(field_proof.get("requirement_ids"))
    requirements_by_id = _dict_value(field_proof.get("requirements_by_id"))
    requirements_list = [
        item
        for item in _list_value(field_proof.get("requirements"))
        if isinstance(item, dict) and isinstance(item.get("id"), str)
    ]
    requirements_list_by_id = {str(item.get("id")): item for item in requirements_list}
    requirement_list_ids = [str(item.get("id")) for item in requirements_list]
    status_counts = _dict_value(field_proof.get("status_counts"))
    failing_ids = _string_list(field_proof.get("failing_requirement_ids"))
    warning_ids = _string_list(field_proof.get("warning_requirement_ids"))
    missing_ids = _string_list(field_proof.get("missing_requirement_ids"))
    extra_ids = _string_list(field_proof.get("extra_requirement_ids"))
    computed_status_by_id: dict[str, str] = {}
    shape_issues: list[str] = []

    if reported_status not in FIELD_PROOF_STATUSES:
        shape_issues.append("status_invalid")
    if field_proof.get("schema_version") != 1:
        shape_issues.append("schema_version_not_1")
    if field_proof.get("role") != "agent_export_field_proof_status":
        shape_issues.append("role_not_agent_export_field_proof_status")
    if field_proof.get("source_tracker") != FIELD_PROOF_SOURCE_TRACKER:
        shape_issues.append("source_tracker_mismatch")
    if _int_value(field_proof.get("requirement_count")) != len(expected_ids):
        shape_issues.append("requirement_count_mismatch")
    if _int_value(field_proof.get("expected_requirement_count")) != len(expected_ids):
        shape_issues.append("expected_requirement_count_mismatch")
    if requirement_ids != expected_ids:
        shape_issues.append("requirement_ids_mismatch")
    if requirement_list_ids != expected_ids:
        shape_issues.append("requirements_list_mismatch")
    if sorted(requirements_by_id.keys()) != sorted(expected_ids):
        shape_issues.append("requirements_by_id_mismatch")

    for requirement_id in expected_ids:
        expected = expected_requirements[requirement_id]
        location_statuses: dict[str, str] = {}
        for location, requirement in (
            ("requirements_by_id", _dict_value(requirements_by_id.get(requirement_id))),
            ("requirements_list", _dict_value(requirements_list_by_id.get(requirement_id))),
        ):
            if not requirement:
                continue
            if requirement.get("id") != requirement_id:
                shape_issues.append(f"{location}_{requirement_id}_id_mismatch")
            if _int_value(requirement.get("goal_item")) != expected["goal_item"]:
                shape_issues.append(f"{location}_{requirement_id}_goal_item_mismatch")
            if requirement.get("tracker_requirement") != expected["tracker_requirement"]:
                shape_issues.append(f"{location}_{requirement_id}_tracker_requirement_mismatch")
            requirement_status = str(requirement.get("status") or "")
            blockers = _list_value(requirement.get("blockers"))
            warnings = _list_value(requirement.get("warnings"))
            if requirement_status not in FIELD_PROOF_STATUSES:
                shape_issues.append(f"{location}_{requirement_id}_status_invalid")
            else:
                location_statuses[location] = requirement_status
                if requirement_status == "pass":
                    if blockers:
                        shape_issues.append(f"{location}_{requirement_id}_pass_status_has_blockers")
                    if warnings:
                        shape_issues.append(f"{location}_{requirement_id}_pass_status_has_warnings")
                elif requirement_status == "warn":
                    if blockers:
                        shape_issues.append(f"{location}_{requirement_id}_warn_status_has_blockers")
                    if not warnings:
                        shape_issues.append(f"{location}_{requirement_id}_warn_status_missing_warnings")
                elif not blockers:
                    shape_issues.append(f"{location}_{requirement_id}_fail_status_missing_blockers")
            if requirement.get("source_tracker") != FIELD_PROOF_SOURCE_TRACKER:
                shape_issues.append(f"{location}_{requirement_id}_source_tracker_mismatch")
            if _string_list(requirement.get("event_types")) != list(expected["event_types"]):
                shape_issues.append(f"{location}_{requirement_id}_event_types_mismatch")
            if _string_list(requirement.get("required_fields")) != list(expected["required_fields"]):
                shape_issues.append(f"{location}_{requirement_id}_required_fields_mismatch")
            if _string_list(requirement.get("success_criteria")) != list(
                expected["success_criteria"]
            ):
                shape_issues.append(f"{location}_{requirement_id}_success_criteria_mismatch")
            if _contract_refs(requirement.get("contract_refs")) != expected["contract_refs"]:
                shape_issues.append(f"{location}_{requirement_id}_contract_refs_mismatch")
        by_id_status = location_statuses.get("requirements_by_id")
        list_status = location_statuses.get("requirements_list")
        if by_id_status is not None and list_status is not None and by_id_status != list_status:
            shape_issues.append(f"{requirement_id}_status_mismatch")
        computed_status = by_id_status or list_status
        if computed_status is not None:
            computed_status_by_id[requirement_id] = computed_status

    if missing_ids:
        shape_issues.append("missing_requirement_ids_present")
    if extra_ids:
        shape_issues.append("extra_requirement_ids_present")

    unknown_status_count_keys = sorted(
        str(key) for key in status_counts.keys() if str(key) not in FIELD_PROOF_STATUSES
    )
    if unknown_status_count_keys:
        shape_issues.append("status_counts_has_unknown_status")
    computed_counts = Counter(computed_status_by_id.values())
    for requirement_status in sorted(FIELD_PROOF_STATUSES):
        if _int_value(status_counts.get(requirement_status)) != computed_counts.get(requirement_status, 0):
            shape_issues.append(f"status_counts_{requirement_status}_mismatch")
    computed_failing_ids = [
        requirement_id
        for requirement_id in expected_ids
        if computed_status_by_id.get(requirement_id) == "fail"
    ]
    computed_warning_ids = [
        requirement_id
        for requirement_id in expected_ids
        if computed_status_by_id.get(requirement_id) == "warn"
    ]
    if failing_ids != computed_failing_ids:
        shape_issues.append("failing_requirement_ids_mismatch")
    if warning_ids != computed_warning_ids:
        shape_issues.append("warning_requirement_ids_mismatch")
    if len(computed_status_by_id) == len(expected_ids):
        computed_reported_status = (
            "fail"
            if computed_failing_ids or missing_ids or extra_ids
            else "warn"
            if computed_warning_ids
            else "pass"
        )
        if reported_status != computed_reported_status:
            shape_issues.append("reported_status_mismatch")

    if reported_status == "pass":
        if failing_ids:
            shape_issues.append("pass_status_has_failing_requirement_ids")
        if warning_ids:
            shape_issues.append("pass_status_has_warning_requirement_ids")
        if _int_value(status_counts.get("pass")) != len(expected_ids):
            shape_issues.append("pass_status_count_mismatch")
        if _int_value(status_counts.get("fail")) != 0:
            shape_issues.append("pass_status_has_fail_count")
        if _int_value(status_counts.get("warn")) != 0:
            shape_issues.append("pass_status_has_warn_count")

    status = (
        "fail"
        if shape_issues or reported_status == "fail" or failing_ids
        else "warn"
        if reported_status == "warn" or warning_ids
        else "pass"
    )
    return {
        "status": status,
        "reported_status": reported_status,
        "source_tracker": field_proof.get("source_tracker"),
        "requirement_count": _int_value(field_proof.get("requirement_count")),
        "expected_requirement_count": _int_value(field_proof.get("expected_requirement_count")),
        "status_counts": status_counts,
        "requirement_ids": requirement_ids,
        "missing_requirement_ids": missing_ids,
        "extra_requirement_ids": extra_ids,
        "failing_requirement_ids": failing_ids,
        "warning_requirement_ids": warning_ids,
        "shape_issues": shape_issues,
    }


def _dict_value(value: Any) -> dict[str, Any]:
    return value if isinstance(value, dict) else {}


def _list_value(value: Any) -> list[Any]:
    return value if isinstance(value, list) else []


def _string_list(value: Any) -> list[str]:
    return [str(item) for item in _list_value(value) if isinstance(item, str)]


def _contract_refs(value: Any) -> dict[str, tuple[str, ...]]:
    return {
        str(key): tuple(sorted(_string_list(item)))
        for key, item in _dict_value(value).items()
        if _string_list(item)
    }


def _int_value(value: Any) -> int:
    try:
        return int(value)
    except (TypeError, ValueError):
        return 0
