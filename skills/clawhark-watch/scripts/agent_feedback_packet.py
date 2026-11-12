#!/usr/bin/env python3
"""Build a compact Agent feedback packet from ClawHark war-log evidence."""

from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path
from typing import Any


SCRIPT_DIR = Path(__file__).resolve().parent
if str(SCRIPT_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPT_DIR))

import analyze_war_logs  # noqa: E402
import agent_field_proof_contract  # noqa: E402
import agent_handoff  # noqa: E402


AGENT_FACE_BACKGROUND_KIND_KEYS = ("agent_face_background", "AgentFaceBackground")
AGENT_FACE_BACKGROUND_DOWNLOAD_OPERATIONS = (
    "agent_face_background_download",
    "agent_face_file_download",
    "agent_face_download",
)
DISPLAY_CADENCE_TARGETS_MS: dict[str, int] = {
    "agent_face_render_interval_ms": 60_000,
    "main_activity_refresh_ms": 60_000,
}
DRIVE_UPLOAD_CEILING_MS = 30 * 60 * 1000
DRIVE_UPLOAD_CEILING_TARGETS_MS: dict[str, int] = {
    "recording_upload_trickle_interval_ms": DRIVE_UPLOAD_CEILING_MS,
    "health_upload_interval_ms": DRIVE_UPLOAD_CEILING_MS,
    "investigation_upload_interval_ms": DRIVE_UPLOAD_CEILING_MS,
    "agent_face_sync_interval_ms": DRIVE_UPLOAD_CEILING_MS,
}
RECORDING_UPLOAD_STRATEGY = "trickle_budgeted"
RECORDING_UPLOAD_FORCE_MAX_FILES = 8
MAX_MIC_CONTINUITY_GAP_MS = 15 * 60 * 1000
AGENT_FACE_PAYLOAD_COMPACTION_EVENT_TYPES = (
    "agent_update_bundle",
    "dynamic_face",
    "complication_insight",
)


def main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "source",
        type=Path,
        help="War-log bundle directory, or analyzer summary JSON when --summary-json is set.",
    )
    parser.add_argument(
        "--summary-json",
        action="store_true",
        help="Read source as an analyze_war_logs.py --json output file instead of a bundle.",
    )
    parser.add_argument(
        "--format",
        choices=("json", "markdown"),
        default="json",
        help="Output format. JSON is the machine contract for Agent.",
    )
    parser.add_argument(
        "--max-feedback-keys",
        type=int,
        default=8,
        help="Maximum per-feedback-key actions to include.",
    )
    args = parser.parse_args(argv)

    summary = load_summary(args.source, args.summary_json)
    packet = build_packet(summary, args.source, args.max_feedback_keys)
    if args.format == "markdown":
        print(render_markdown(packet))
    else:
        print(json.dumps(packet, indent=2, sort_keys=True))
    return 0


def load_summary(source: Path, summary_json: bool) -> dict[str, Any]:
    if summary_json:
        return json.loads(source.read_text())
    if source.is_file():
        return json.loads(source.read_text())
    return analyze_war_logs.analyze(source)


def build_packet(summary: dict[str, Any], source: Path, max_feedback_keys: int) -> dict[str, Any]:
    readiness = as_dict(summary.get("readiness"))
    mic = as_dict(summary.get("mic"))
    hrv = as_dict(summary.get("hrv"))
    drive = as_dict(summary.get("drive"))
    drive_root = as_dict(summary.get("drive_root"))
    agent_face_rejection = as_dict(summary.get("agent_face_rejection"))
    movement = as_dict(summary.get("movement"))
    battery = as_dict(summary.get("battery"))
    battery_profile = as_dict(summary.get("battery_profile"))
    feedback = as_dict(summary.get("priority_feedback"))
    executor = as_dict(summary.get("agent_executor"))
    update_bundle = as_dict(summary.get("agent_update_bundle"))
    overlay_audit = as_dict(summary.get("agent_overlay_audit"))
    watchface_trace = as_dict(summary.get("watchface_decision_trace"))
    samsung = as_dict(summary.get("samsung"))
    stress = as_dict(summary.get("stress"))
    runtime_gaps = as_dict(summary.get("runtime_gaps"))
    package_versions = as_dict(summary.get("package_versions"))
    field_proof = as_dict(summary.get("field_proof"))

    actions = global_actions(
        readiness=readiness,
        mic=mic,
        hrv=hrv,
        drive=drive,
        drive_root=drive_root,
        agent_face_rejection=agent_face_rejection,
        movement=movement,
        battery=battery,
        feedback=feedback,
        executor=executor,
        update_bundle=update_bundle,
        overlay_audit=overlay_audit,
        watchface_trace=watchface_trace,
        samsung=samsung,
        runtime_gaps=runtime_gaps,
        package_versions=package_versions,
    )
    feedback_key_actions = per_feedback_key_actions(feedback, max_feedback_keys)
    skill_pack = agent_handoff.agent_skill_pack(source="agent_feedback_packet.py")
    skill_inputs = agent_skill_inputs(summary, skill_pack)
    return {
        "schema_version": 1,
        "role": "agent_watch_executor_feedback_packet",
        "target": "agent",
        "decision_authority": "Agent",
        "watch_executor_role": "execute_agent_with_jit_overlay_and_safety_feedback",
        "source": {
            "path": str(source),
            "duration_hours": summary.get("duration_hours"),
            "jsonl_files": summary.get("jsonl_files"),
            "events": summary.get("events"),
        },
        "readiness": {
            "all_day_ready": bool(readiness.get("all_day_ready")),
            "watch5_hrv_ready": bool(readiness.get("watch5_hrv_ready")),
            "blockers": list_value(readiness.get("blockers")),
            "warnings": list_value(readiness.get("warnings")),
            "status": readiness_status(readiness),
        },
        "executor_contract": {
            "agent_is_boss": True,
            "watch_is_employee": True,
            "runtime_contract_evidence": {
                "boss_rows": int_value(executor.get("boss_true")),
                "employee_rows": int_value(executor.get("employee_true")),
                "boss_employee_relationship_rows": int_value(
                    dict_value(executor.get("relationships")).get("boss_employee")
                ),
                "allowed_autonomy_complete_rows": int_value(
                    executor.get("allowed_autonomy_complete_rows")
                ),
                "never_allowed_complete_rows": int_value(
                    executor.get("never_allowed_complete_rows")
                ),
                "must_report_overlay_rows": int_value(executor.get("must_report_overlay_true")),
            },
            "allowed_watch_overlays": [
                "mic_recorder_safety",
                "no_contact_or_stale_sensor_truth",
                "cycling_zone_2",
                "acute_physiology",
                "battery_survival",
                "delivery_integrity",
            ],
            "never_allowed": [
                "watch_invents_non_safety_plan",
                "watch_optimizes_by_stopping_microphone",
                "watch_shows_operational_chatter_as_primary_content",
            ],
        },
        "capabilities": {
            "microphone": microphone_capability(mic),
            "runtime_gaps": runtime_gap_capability(runtime_gaps, mic),
            "hrv": hrv_capability(hrv, samsung, stress),
            "drive": drive_capability(drive),
            "drive_root": drive_root_capability(drive_root),
            "agent_face_rejection": agent_face_rejection_capability(agent_face_rejection),
            "movement": movement_capability(movement, executor),
            "background_images": background_image_capability(drive),
            "package_versions": package_version_capability(package_versions),
            "field_proof": field_proof_capability(field_proof),
        },
        "battery": {
            "observed_drain_percent_per_hour": battery.get("observed_drain_percent_per_hour"),
            "projected_runtime_hours": battery.get("projected_runtime_hours"),
            "target_runtime_hours": battery.get("target_runtime_hours"),
            "meets_16h_target": bool(battery.get("meets_16h_target")),
            **battery_mic_proof(mic, executor),
            "runtime_gaps": runtime_gap_capability(runtime_gaps, mic),
            "display_cadence": display_cadence_evidence(battery_profile),
            "upload_trickle": upload_trickle_evidence(
                drive,
                dict_value(summary.get("battery_profile")),
            ),
            "charging_sensor_suppression": charging_sensor_suppression_evidence(executor),
            "latest_average_drain_percent_per_hour": battery.get(
                "latest_average_drain_percent_per_hour"
            ),
        },
        "feedback_loop": {
            "executor_rows": int_value(executor.get("rows")),
            "update_bundle_rows": int_value(update_bundle.get("rows")),
            "update_bundle_standing_directive_rows": int_value(
                update_bundle.get("standing_directive_rows")
            ),
            "update_bundle_standing_directive_names": dict_value(
                update_bundle.get("standing_directive_names")
            ),
            "update_bundle_standing_directive_required_signals": dict_value(
                update_bundle.get("standing_directive_required_signals")
            ),
            "update_bundle_standing_directive_feedback_keys": dict_value(
                update_bundle.get("standing_directive_feedback_keys")
            ),
            "overlay_audit_rows": int_value(overlay_audit.get("rows")),
            "watchface_decision_trace_rows": int_value(watchface_trace.get("rows")),
            "watchface_decision_trace_surfaces": dict_value(watchface_trace.get("surfaces")),
            "watchface_decision_trace_outcomes": dict_value(watchface_trace.get("outcomes")),
            "watchface_decision_trace_why": dict_value(watchface_trace.get("why")),
            "watchface_decision_trace_authority_rows": int_value(
                watchface_trace.get("authority_true")
            ),
            "priority_feedback_events": int_value(feedback.get("events")),
            "priority_feedback_keys": int_value(feedback.get("keys")),
            "target_outcomes": dict_value(feedback.get("target_outcomes")),
            "outcomes": dict_value(feedback.get("outcomes")),
            "competing_modes": dict_value(feedback.get("competing_modes")),
            "competing_priority_sources": dict_value(feedback.get("competing_priority_sources")),
            "protected_competitor_events": int_value(feedback.get("competing_protected_events")),
            "unprotected_competitor_events": int_value(feedback.get("competing_unprotected_events")),
            "feedback_key_actions": feedback_key_actions,
        },
        "agent_skill_inputs": skill_inputs,
        "recommended_actions": actions + [item["action"] for item in feedback_key_actions],
    }


def agent_skill_inputs(
    summary: dict[str, Any],
    skill_pack: dict[str, Any] | None = None,
) -> dict[str, Any]:
    pack = skill_pack or agent_handoff.agent_skill_pack(source="agent_feedback_packet.py")
    pack_validation = agent_handoff.validate_agent_skill_pack(pack)
    skill_inputs = []
    for skill_value in list_value(pack.get("skills")):
        skill = dict_value(skill_value)
        skill_id = str(skill.get("id") or "missing_id")
        evidence = skill_evidence(skill_id, summary)
        skill_inputs.append(
            {
                "skill_id": skill_id,
                "role": "agent_regular_skill_input",
                "target": "agent",
                "decision_authority": "Agent",
                "watch_role": "executor_only",
                "cadence": "regular_drive_payload_cycle",
                "skill_pack_role": pack.get("role"),
                "covers_items": list_value(skill.get("covers_items")),
                "expected_inputs": list_value(skill.get("inputs")),
                "expected_outputs": list_value(skill.get("outputs")),
                "feedback_keys": list_value(skill.get("feedback_keys")),
                "evidence": evidence,
                "evidence_keys": evidence_keys(evidence),
            }
        )
    return {
        "schema_version": 1,
        "role": "agent_skill_input_packet",
        "target": "agent",
        "decision_authority": "Agent",
        "watch_role": "executor_only",
        "relationship": "boss_employee",
        "app_role": "executor_of_agent_decisions",
        "skill_pack_role": pack.get("role"),
        "source_skill_pack_valid": bool(pack_validation.get("ok")),
        "source_skill_pack_missing": dict_value(pack_validation.get("missing")),
        "scope_contract": dict_value(pack.get("scope_contract")),
        "skill_ids_required": list_value(pack.get("skill_ids_required")),
        "scope_items_required": list_value(pack.get("scope_items_required")),
        "watch_may_layer_only": list_value(pack.get("watch_may_layer_only")),
        "watch_must_not": list_value(pack.get("watch_must_not")),
        "skill_inputs": skill_inputs,
    }


def skill_evidence(skill_id: str, summary: dict[str, Any]) -> dict[str, Any]:
    readiness = as_dict(summary.get("readiness"))
    mic = as_dict(summary.get("mic"))
    hrv = as_dict(summary.get("hrv"))
    drive = as_dict(summary.get("drive"))
    drive_root = as_dict(summary.get("drive_root"))
    movement = as_dict(summary.get("movement"))
    battery = as_dict(summary.get("battery"))
    feedback = as_dict(summary.get("priority_feedback"))
    executor = as_dict(summary.get("agent_executor"))
    update_bundle = as_dict(summary.get("agent_update_bundle"))
    overlay_audit = as_dict(summary.get("agent_overlay_audit"))
    watchface_trace = as_dict(summary.get("watchface_decision_trace"))
    samsung = as_dict(summary.get("samsung"))
    stress = as_dict(summary.get("stress"))
    runtime_gaps = as_dict(summary.get("runtime_gaps"))
    runtime_recovery = as_dict(summary.get("runtime_recovery"))
    sleep = as_dict(summary.get("sleep"))
    control_plane = as_dict(summary.get("agent_face_control_plane"))
    event_rates = as_dict(summary.get("event_rates_per_hour"))
    package_versions = as_dict(summary.get("package_versions"))
    field_proof = as_dict(summary.get("field_proof"))

    common = {
        "readiness": selected_fields(
            readiness,
            ("all_day_ready", "watch5_hrv_ready", "blockers", "warnings"),
        ),
        "source": selected_fields(
            summary,
            ("duration_hours", "jsonl_files", "events", "model", "watch_model", "device_model"),
        ),
        "field_proof": field_proof_capability(field_proof),
    }
    if skill_id == "evidence_triage":
        return compact_evidence(
            {
                **common,
                "sensor_quality_proxy": {
                    "mic": microphone_capability(mic),
                    "hrv": hrv_capability(hrv, samsung, stress),
                    "movement": movement_capability(movement, executor),
                    "drive": drive_capability(drive),
                },
                "data_completeness": {
                    "event_rates_per_hour": event_rates,
                    "runtime_gaps": runtime_gap_capability(runtime_gaps, mic),
                    "package_versions": package_version_capability(package_versions),
                    "missing_or_blocked": list_value(readiness.get("blockers"))
                    + list_value(readiness.get("warnings")),
                },
                "drive_control_plane_integrity": selected_fields(
                    control_plane,
                    (
                        "rows",
                        "control_plane_verified_true",
                        "control_plane_verified_false",
                        "payload_fingerprint_verified_true",
                        "payload_fingerprint_conflicts",
                        "control_planes",
                    ),
                ),
                "drive_root_payload": drive_root_capability(drive_root),
                "drive_manifest": selected_fields(
                    drive,
                    (
                        "manifest_rows",
                        "manifest_verified_true",
                        "manifest_kinds",
                        "error_kinds",
                        "operations",
                    ),
                ),
                "priority_feedback_outcomes": selected_fields(
                    feedback,
                    (
                        "events",
                        "keys",
                        "target_outcomes",
                        "outcomes",
                        "competing_modes",
                        "competing_priority_sources",
                    ),
                ),
                "watchface_decision_trace_summary": selected_fields(
                    watchface_trace,
                    ("rows", "surfaces", "outcomes", "why", "authority_true", "issues"),
                ),
                "standing_directive_evidence": selected_fields(
                    update_bundle,
                    (
                        "rows",
                        "standing_directive_rows",
                        "standing_directive_names",
                        "standing_directive_required_signals",
                        "standing_directive_feedback_keys",
                    ),
                ),
            }
        )
    if skill_id == "physiology_and_stress_interpreter":
        return compact_evidence(
            {
                **common,
                "heart_rate": {
                    "events_per_hour": event_rates.get("heart_rate"),
                    "health_snapshot_rows": int_value(as_dict(summary.get("health_snapshot")).get("rows")),
                    "samsung_continuous": selected_fields(
                        samsung,
                        (
                            "heart_rate_continuous_rows",
                            "heart_rate_continuous_heart_rate_bpm",
                            "heart_rate_continuous_status_labels",
                        ),
                    ),
                },
                "hrv_rmssd": hrv_capability(hrv, samsung, stress),
                "stress_model": selected_fields(
                    stress,
                    (
                        "rows",
                        "score",
                        "confidence",
                        "model_versions",
                        "primary_drivers",
                        "drivers",
                        "heart_rate_score",
                        "hrv_score",
                        "eda_score",
                        "heart_rate_weight",
                        "hrv_weight",
                        "eda_weight",
                        "hrv_quality_weight",
                        "heart_rate_component_rows",
                        "hrv_component_rows",
                        "hrv_scored_component_rows",
                        "eda_component_rows",
                        "hr_only_fallback_rows",
                        "hrv_only_fallback_rows",
                    ),
                ),
                "eda_if_available": selected_fields(stress, ("eda_score", "eda_weight", "eda_component_rows")),
                "sleep_recovery_context": {
                    "sleep": selected_fields(sleep, ("rows", "durations", "stages")),
                    "runtime_recovery": selected_fields(runtime_recovery, ("rows", "reasons", "stale_ms")),
                    "physiology_states": dict_value(executor.get("physiology_states")),
                },
                "physiology_baseline_and_recovery": selected_fields(
                    executor,
                    (
                        "physiology_states",
                        "physiology_primary_drivers",
                        "physiology_evidence_rows",
                        "physiology_confidence_positive_rows",
                        "physiology_fresh_signal_rows",
                        "physiology_fresh_signal_count",
                        "physiology_component_score_rows",
                        "physiology_heart_rate_score_rows",
                        "physiology_hrv_score_rows",
                        "physiology_stress_model_score_rows",
                        "physiology_heart_rate_baseline_maturity",
                        "physiology_hrv_baseline_maturity",
                    ),
                ),
                "movement_context": selected_fields(
                    movement,
                    (
                        "stress_movement_blocked_rows",
                        "stress_exercise_blocked_rows",
                        "stress_display_blockers",
                        "activity_states",
                    ),
                ),
            }
        )
    if skill_id == "battery_survival_planner":
        return compact_evidence(
            {
                **common,
                "battery_energy_model": selected_fields(
                    battery,
                    (
                        "observed_drain_percent_per_hour",
                        "projected_runtime_hours",
                        "target_runtime_hours",
                        "meets_16h_target",
                        "latest_average_drain_percent_per_hour",
                    ),
                ),
                "health_jsonl_budget": health_jsonl_budget(summary),
                "display_cadence": display_cadence_evidence(dict_value(summary.get("battery_profile"))),
                "upload_trickle": upload_trickle_evidence(
                    drive,
                    dict_value(summary.get("battery_profile")),
                ),
                "charging_sensor_suppression": charging_sensor_suppression_evidence(executor),
                "mic_proof": battery_mic_proof(mic, executor),
                "mic_contract": microphone_capability(mic),
                "runtime_gaps": runtime_gap_capability(runtime_gaps, mic),
                "cadence_evidence": selected_fields(
                    executor,
                    (
                        "adaptive_battery_interval_rows",
                        "adaptive_battery_mic_always_on_false",
                        "adaptive_battery_non_mic_sensor_tracking_false",
                        "adaptive_battery_charging_sensor_suppressed_true",
                        "battery_pressure_rows",
                        "battery_pressures",
                    ),
                ),
                "drive_upload_load": selected_fields(
                    drive,
                    ("operations", "upload_rows", "manifest_rows", "error_kinds"),
                ),
            }
        )
    if skill_id == "movement_cycling_zone2_coach":
        return compact_evidence(
            {
                **common,
                "cycling_zone2_and_false_positive_risk": selected_fields(
                    movement,
                    (
                        "explicit_biking_rows",
                        "inferred_cycling_candidate_rows",
                        "cycling_inferred_evidence_rows",
                        "biking_face_rows",
                        "zone2_exact_heart_rate_rows",
                        "zone2_target_band_rows",
                        "zone2_payload_target_rows",
                        "zone2_runtime_rows",
                        "stress_movement_blocked_rows",
                        "stress_exercise_blocked_rows",
                        "stress_display_blockers",
                        "exercise_types",
                    ),
                ),
                "motion_rate": selected_fields(
                    movement,
                    (
                        "observed_rate_rows",
                        "step_rate_per_min",
                        "distance_rate_m_per_min",
                        "calories_rate_per_min",
                        "motion_summary_rows",
                        "motion_summary_active_reasons",
                    ),
                ),
                "activity_transition": selected_fields(
                    movement,
                    ("activity_states", "activity_transition_rows", "explicit_activity_rows"),
                ),
                "heart_rate": {
                    "events_per_hour": event_rates.get("heart_rate"),
                    "samsung_continuous": selected_fields(
                        samsung,
                        ("heart_rate_continuous_rows", "heart_rate_continuous_heart_rate_bpm"),
                    ),
                },
            }
        )
    if skill_id == "drive_payload_composer":
        return compact_evidence(
            {
                **common,
                "priority_feedback_outcomes": selected_fields(
                    feedback,
                    (
                        "events",
                        "keys",
                        "target_outcomes",
                        "outcomes",
                        "feedback_key_summaries",
                        "competing_modes",
                        "competing_priority_sources",
                    ),
                ),
                "output_payload_contract": {
                    "decision_authority": "Agent",
                    "watch_role": "executor_only",
                    "control_plane": "Drive",
                    "executor_boundary": "execute_agent_with_jit_overlay_and_safety_feedback",
                },
                "drive_root_payload": drive_root_capability(drive_root),
                "drive_background_image_reference": background_image_capability(drive),
                "drive_manifest": selected_fields(
                    drive,
                    (
                        "manifest_rows",
                        "manifest_verified_true",
                        "manifest_kinds",
                        "account_emails",
                        "operations",
                        "error_kinds",
                    ),
                ),
                "agent_face_control_plane": selected_fields(
                    control_plane,
                    (
                        "rows",
                        "control_plane_verified_true",
                        "payload_fingerprint_verified_true",
                        "standing_directive_rows",
                        "standing_directive_names",
                        "standing_directive_required_signals",
                        "standing_directive_feedback_keys",
                    ),
                ),
                "watchface_decision_trace": selected_fields(
                    watchface_trace,
                    ("rows", "surfaces", "outcomes", "why", "authority_true", "visible_line_rows"),
                ),
            }
        )
    if skill_id == "multi_watch_capability_router":
        return compact_evidence(
            {
                **common,
                "watch_identity": selected_fields(
                    summary,
                    ("model", "watch_model", "device_model", "manufacturer", "family", "watch_family"),
                ),
                "pixel_watch_capabilities": {
                    "movement": movement_capability(movement, executor),
                    "stress_without_samsung_ibi": selected_fields(
                        stress,
                        ("rows", "heart_rate_component_rows", "hrv_component_rows", "eda_component_rows"),
                    ),
                },
                "samsung_watch5_pro_capabilities": {
                    "hrv": hrv_capability(hrv, samsung, stress),
                    "samsung": selected_fields(
                        samsung,
                        (
                            "ibi_ready",
                            "heart_rate_tracker_started_rows",
                            "heart_rate_tracker_disabled_by_policy_rows",
                            "heart_rate_continuous_rows",
                            "heart_rate_continuous_ibi_packet_rows",
                        ),
                    ),
                },
                "shared_capabilities": {
                    "microphone": microphone_capability(mic),
                    "drive": drive_capability(drive),
                    "background_images": background_image_capability(drive),
                    "battery": selected_fields(
                        battery,
                        (
                            "meets_16h_target",
                            "projected_runtime_hours",
                            "observed_drain_percent_per_hour",
                        ),
                    ),
                },
            }
        )
    return compact_evidence(
        {
            **common,
            "summary_keys": sorted(summary),
        }
    )


def validate_agent_skill_inputs(packet: dict[str, Any]) -> dict[str, Any]:
    missing: dict[str, list[str]] = {}
    if packet.get("role") != "agent_skill_input_packet":
        missing["role"] = ["agent_skill_input_packet"]
    if packet.get("target") != "agent":
        missing["target"] = ["agent"]
    if packet.get("decision_authority") != "Agent":
        missing["decision_authority"] = ["Agent"]
    if packet.get("watch_role") != "executor_only":
        missing["watch_role"] = ["executor_only"]
    if packet.get("relationship") != "boss_employee":
        missing["relationship"] = ["boss_employee"]
    if packet.get("app_role") != "executor_of_agent_decisions":
        missing["app_role"] = ["executor_of_agent_decisions"]
    if packet.get("skill_pack_role") != "agent_skill_pack":
        missing["skill_pack_role"] = ["agent_skill_pack"]
    if packet.get("source_skill_pack_valid") is not True:
        missing["source_skill_pack_valid"] = ["true"]

    required_scope = set(agent_handoff.REQUIRED_AGENT_SCOPE_ITEMS)
    scope_items = {str(item) for item in list_value(packet.get("scope_items_required"))}
    missing_scope = sorted(required_scope - scope_items)
    if missing_scope:
        missing["scope_items_required"] = missing_scope

    skill_ids = {str(item) for item in list_value(packet.get("skill_ids_required"))}
    required_skill_ids = set(agent_handoff.REQUIRED_AGENT_SKILL_IDS)
    missing_skill_ids = sorted(required_skill_ids - skill_ids)
    if missing_skill_ids:
        missing["skill_ids_required"] = missing_skill_ids

    present_skill_ids: set[str] = set()
    covered_items: set[str] = set()
    for entry_value in list_value(packet.get("skill_inputs")):
        entry = dict_value(entry_value)
        skill_id = str(entry.get("skill_id") or "missing_id")
        present_skill_ids.add(skill_id)
        if entry.get("role") != "agent_regular_skill_input":
            missing[f"skill_inputs.{skill_id}.role"] = ["agent_regular_skill_input"]
        if entry.get("target") != "agent":
            missing[f"skill_inputs.{skill_id}.target"] = ["agent"]
        if entry.get("decision_authority") != "Agent":
            missing[f"skill_inputs.{skill_id}.decision_authority"] = ["Agent"]
        if entry.get("watch_role") != "executor_only":
            missing[f"skill_inputs.{skill_id}.watch_role"] = ["executor_only"]
        if entry.get("cadence") != "regular_drive_payload_cycle":
            missing[f"skill_inputs.{skill_id}.cadence"] = ["regular_drive_payload_cycle"]
        covers_items = {str(item) for item in list_value(entry.get("covers_items"))}
        covered_items.update(covers_items)
        if not covers_items:
            missing[f"skill_inputs.{skill_id}.covers_items"] = ["non-empty list"]
        unknown_items = sorted(covers_items - required_scope)
        if unknown_items:
            missing[f"skill_inputs.{skill_id}.covers_items.unknown"] = unknown_items
        if not list_value(entry.get("expected_inputs")):
            missing[f"skill_inputs.{skill_id}.expected_inputs"] = ["non-empty list"]
        if not list_value(entry.get("expected_outputs")):
            missing[f"skill_inputs.{skill_id}.expected_outputs"] = ["non-empty list"]
        if not list_value(entry.get("feedback_keys")):
            missing[f"skill_inputs.{skill_id}.feedback_keys"] = ["non-empty list"]
        if not dict_value(entry.get("evidence")):
            missing[f"skill_inputs.{skill_id}.evidence"] = ["non-empty object"]
        if not list_value(entry.get("evidence_keys")):
            missing[f"skill_inputs.{skill_id}.evidence_keys"] = ["non-empty list"]

    missing_present_ids = sorted(required_skill_ids - present_skill_ids)
    if missing_present_ids:
        missing["skill_inputs"] = missing_present_ids
    missing_coverage = sorted(required_scope - covered_items)
    if missing_coverage:
        missing["skill_inputs.coverage"] = missing_coverage
    return {
        "ok": not missing,
        "missing": missing,
        "skill_count": len(present_skill_ids),
        "scope_items_covered": sorted(covered_items),
    }


def global_actions(
    *,
    readiness: dict[str, Any],
    mic: dict[str, Any],
    hrv: dict[str, Any],
    drive: dict[str, Any],
    drive_root: dict[str, Any],
    agent_face_rejection: dict[str, Any],
    movement: dict[str, Any],
    battery: dict[str, Any],
    feedback: dict[str, Any],
    executor: dict[str, Any],
    update_bundle: dict[str, Any],
    overlay_audit: dict[str, Any],
    watchface_trace: dict[str, Any],
    samsung: dict[str, Any],
    runtime_gaps: dict[str, Any],
    package_versions: dict[str, Any],
) -> list[str]:
    actions: list[str] = []
    blockers = set(list_value(readiness.get("blockers")))
    warnings = set(list_value(readiness.get("warnings")))

    if "mic_not_continuously_healthy" in blockers or not bool(mic.get("healthy")):
        actions.append(
            "treat_mic_continuity_as_safety_blocker: Agent must not count battery or UI success "
            "until the watch proves always-on capture with no silenced/inactive gaps."
        )
    elif int_value(mic.get("rows")) > 0:
        actions.append("mic_contract_ok: keep microphone always on; optimize only non-mic work.")
    if package_version_capability(package_versions).get("status") == "fail":
        actions.append(
            "package_version_proof_blocker: collect fresh app/WFF version rows from the current build "
            "before Agent treats this export as field proof."
        )
    gap_capability = runtime_gap_capability(runtime_gaps, mic)
    gap_status = gap_capability.get("status")
    if gap_status == "fail":
        actions.append(
            "runtime_gap_safety_blocker: Agent should treat this as a continuity proof failure, not a "
            "content-planning issue; collect mic_heartbeat/runtime_gap_diagnostic rows until gaps stay below "
            "the 15-minute limit."
        )
    elif gap_status == "warn":
        actions.append(
            "runtime_gap_needs_diagnosis: sampled mic state may be healthy, but the export still has a "
            "whole-system evidence gap; use runtime_gap_diagnostic rows to classify scheduler/process sleep."
        )

    if not bool(battery.get("meets_16h_target")):
        actions.append(
            "battery_needs_field_tuning: reduce non-mic sync/log cadence and preserve mic capture; "
            "do not treat low drain as success if mic evidence is weak."
        )
    if "health_jsonl_churn_above_watch5_soak_limit" in warnings:
        actions.append(
            "reduce_health_jsonl_churn: Agent should ask the executor for summarized health deltas "
            "instead of high-frequency repeated diagnostic rows."
        )

    if bool(readiness.get("watch5_hrv_ready")):
        actions.append("watch5_hrv_proven: Agent can use RMSSD/IBI-backed stress evidence for Watch5 Pro.")
    elif int_value(hrv.get("accepted_rows")) <= 0:
        actions.append(
            "hrv_not_proven: keep stress confidence conservative and request more IBI/accepted RMSSD evidence."
        )

    if int_value(update_bundle.get("rows")) <= 0:
        actions.append(
            "update_bundle_missing: install/run a build with agent_update_bundle rows before declaring "
            "the Agent feedback loop live."
        )
    elif not dict_value(update_bundle.get("standing_directive_required_signals")):
        actions.append(
            "update_bundle_directive_signals_missing: Agent update bundles must report standing "
            "directive required signals so regular collection priorities stay tied to evidence."
        )
    elif not dict_value(update_bundle.get("standing_directive_feedback_keys")):
        actions.append(
            "update_bundle_directive_feedback_missing: Agent update bundles must report standing "
            "directive feedback keys so regular collection priorities remain learnable."
        )
    if int_value(executor.get("rows")) <= 0:
        actions.append(
            "executor_evidence_missing: current export cannot prove Agent boss/watch employee fields."
        )
    elif (
        int_value(executor.get("boss_true")) <= 0
        or int_value(executor.get("employee_true")) <= 0
        or int_value(dict_value(executor.get("relationships")).get("boss_employee")) <= 0
    ):
        actions.append(
            "boss_employee_contract_missing: require runtime rows to prove Agent is boss and watch "
            "is executor before treating the feedback loop as live."
        )
    if int_value(overlay_audit.get("rows")) <= 0 and int_value(feedback.get("events")) > 0:
        actions.append(
            "overlay_audit_missing_for_historical_rows: priority feedback exists, but dedicated local "
            "overlay audit rows require a newer build/export."
        )
    if int_value(watchface_trace.get("rows")) <= 0 and (
        int_value(overlay_audit.get("rows")) > 0 or int_value(executor.get("dynamic_face_rows")) > 0
    ):
        actions.append(
            "watchface_decision_trace_missing: upgrade/export newer rows so every visible state tells Agent "
            "why it executed directly or why the watch applied a just-in-time overlay."
        )

    if int_value(feedback.get("events")) <= 0:
        actions.append("priority_learning_missing: run root/dynamic/tie/protected/mic-preempt smoke payloads.")
    else:
        actions.append("priority_learning_present: use feedback keys and margins to tune future Agent payloads.")

    movement_evidence = movement_cycling_evidence(movement, executor)
    trusted_cycling_rows = int_value(movement_evidence.get("trusted_cycling_rows"))
    zone2_presentation_rows = (
        int_value(movement_evidence.get("biking_face_rows"))
        + int_value(movement_evidence.get("zone2_exact_heart_rate_rows"))
        + int_value(movement_evidence.get("zone2_target_band_rows"))
        + int_value(movement_evidence.get("zone2_guidance_rows"))
        + int_value(movement_evidence.get("zone2_payload_target_rows"))
        + int_value(movement_evidence.get("zone2_runtime_rows"))
    )
    if trusted_cycling_rows > 0 and not bool(movement_evidence.get("zone2_runtime_proven")):
        actions.append(
            "zone2_face_proof_missing: cycling-like evidence exists, but Agent still needs biking_hr rows "
            "with exact Zx HR text, Target Z2 band text, and payload target BPM audit fields."
        )
    elif trusted_cycling_rows <= 0 and zone2_presentation_rows > 0:
        actions.append(
            "cycling_not_proven: Zone 2 face proof is present, but trusted cycling context is missing; "
            "require explicit biking, trusted inferred cycling, activity/exercise cycling, or executor cycling "
            "mode before treating movement as cycling."
        )
    elif trusted_cycling_rows <= 0 and int_value(movement.get("observed_rate_rows")) > 0:
        actions.append(
            "cycling_not_proven: ordinary movement rates are present, but Agent still needs explicit "
            "biking, inferred cycling, or Zone 2 face evidence before treating movement as cycling."
        )
    elif trusted_cycling_rows <= 0 and int_value(movement.get("motion_summary_rows")) > 0:
        actions.append(
            "movement_rate_missing: treat wrist-motion and generic ACTIVE as audit-only; request step/distance/"
            "calorie rates or explicit exercise before movement suppresses stress."
        )

    if dict_value(drive.get("error_kinds")):
        actions.append("drive_degraded: resolve Drive token/upload errors before relying on fresh background/content.")
    if int_value(drive.get("manifest_rows")) <= 0:
        actions.append("drive_manifest_missing: require verified Drive manifest rows for upload/download integrity.")
    if bool(agent_face_rejection.get("present")):
        latest_rejection = as_dict(agent_face_rejection.get("latest")) or as_dict(
            agent_face_rejection.get("marker")
        )
        reason = clean_string(latest_rejection.get("reason")) or "unknown rejection"
        action_required = (
            clean_string(latest_rejection.get("action_required"))
            or "publish_valid_agent_drive_payload"
        )
        actions.append(
            "agent_face_payload_rejected_on_watch: watch rejected the Drive command "
            f"({reason}); Agent must {action_required} and rerun Sync Drive before treating the "
            "command as active."
        )
    if drive_root:
        root_status = drive_root_capability(drive_root)
        failures = list_value(drive_root.get("agent_face_contract_failures"))
        active_command_blockers = list_value(root_status.get("active_command_manifest_blockers"))
        if active_command_blockers:
            actions.append(
                "active_command_manifest_blocker: Drive-root active command proof is unsafe "
                f"({', '.join(str(item) for item in active_command_blockers[:5])}); Agent must publish "
                "one ready active manifest whose agent_face_json.local_sha256 matches the exported "
                "agent_face.json before treating the watch command as live."
            )
        if root_status["status"] == "invalid_payload":
            sample = "; ".join(str(item) for item in failures[:4]) or "missing Agent control-plane contract"
            actions.append(
                "drive_root_payload_invalid: replace ClawHark/agent_face.json with a signed "
                f"Agent control-plane payload before watch execution. Failures: {sample}."
            )
        if bool(drive_root.get("agent_face_payload_expired_at_export_end")):
            actions.append(
                "drive_root_payload_expired: Agent must refresh ClawHark/agent_face.json; the export "
                "proved the Drive root command had already expired."
            )
        duplicate_names = list_value(drive_root.get("drive_root_duplicate_names"))
        if duplicate_names:
            cleanup_summary = drive_root_cleanup_action_summary(drive_root)
            actions.append(
                "drive_root_duplicate_names: archive or delete duplicate active Drive-root names before "
                f"Agent publishes the next command. {cleanup_summary}"
            )
        if drive_root.get("agent_face_json_size_matches_latest_drive_search") is False:
            actions.append(
                "drive_root_payload_stale: downloaded agent_face.json bytes did not match the newest "
                "Drive listing candidate; refresh/export the newest signed Agent command before activation."
            )
        oversize_backgrounds = list_value(drive_root.get("oversize_background_files"))
        if oversize_backgrounds:
            actions.append(
                "drive_background_oversize: resize or replace Drive background files over "
                f"{drive_root.get('background_max_bytes')} bytes: {', '.join(map(str, oversize_backgrounds[:4]))}."
            )
        referenced_background = str(drive_root.get("referenced_background_file") or "").strip()
        referenced_background_search_count = int_value(
            drive_root.get("referenced_background_drive_search_count")
        )
        if (
            referenced_background
            and bool(drive_root.get("drive_root_search_present"))
            and referenced_background_search_count <= 0
        ):
            actions.append(
                "drive_background_missing_from_listing: the payload references "
                f"{referenced_background}, but Drive search did not show an active root file with that name."
            )
        if referenced_background and referenced_background_search_count > 1:
            actions.append(
                "drive_background_duplicate_names: archive or delete duplicate active copies of "
                f"{referenced_background} before Agent references it."
            )
        if drive_root.get("referenced_background_size_matches_latest_drive_search") is False:
            actions.append(
                "drive_background_stale: local referenced background bytes did not match the newest Drive "
                "listing candidate; refresh the background export before activation."
            )
        usable_unreferenced = list_value(drive_root.get("unreferenced_usable_background_files"))
        if not drive_root.get("referenced_background_file") and usable_unreferenced:
            preferred_background = next(
                (str(item) for item in usable_unreferenced if str(item).lower() == "pineapple.png"),
                str(usable_unreferenced[0]),
            )
            actions.append(
                "drive_background_unreferenced: a usable Drive image exists but the payload does not reference it; "
                f"set background_image to {preferred_background} in Agent's next payload."
            )

    if bool(samsung.get("ibi_ready")) and int_value(samsung.get("heart_rate_continuous_ibi_packet_rows")) > 0:
        actions.append("samsung_ibi_ready: Watch5 can provide HRV input without Google Health HRV permissions.")

    return dedupe(actions)


def per_feedback_key_actions(feedback: dict[str, Any], max_feedback_keys: int) -> list[dict[str, Any]]:
    summaries = list_value(feedback.get("feedback_key_summaries"))
    actions: list[dict[str, Any]] = []
    for item in summaries[: max(0, max_feedback_keys)]:
        if not isinstance(item, dict):
            continue
        key = str(item.get("feedback_key") or "unknown")
        outcomes = dict_value(item.get("outcomes"))
        latest = as_dict(item.get("latest_event"))
        protected = int_value(item.get("competing_protected_events"))
        unprotected = int_value(item.get("competing_unprotected_events"))
        action = feedback_key_action(key, outcomes, latest, protected, unprotected)
        actions.append(
            {
                "feedback_key": key,
                "events": int_value(item.get("events")),
                "outcomes": outcomes,
                "competing_modes": dict_value(item.get("competing_modes")),
                "protected_competitor_events": protected,
                "unprotected_competitor_events": unprotected,
                "latest_reason": latest.get("reason"),
                "latest_outcome": latest.get("outcome"),
                "latest_priority_margin": latest.get("priority_margin"),
                "action": action,
            }
        )
    return actions


def feedback_key_action(
    key: str,
    outcomes: dict[str, Any],
    latest: dict[str, Any],
    protected: int,
    unprotected: int,
) -> str:
    if int_value(outcomes.get("preempted")) > 0:
        return (
            f"{key}: safety preempted this context; Agent should change timing/copy or request recovery, "
            "not raise priority against mic/recorder safety."
        )
    if protected > 0:
        return (
            f"{key}: protected local body/safety evidence beat Agent; keep this as an executor overlay and "
            "learn when to avoid showing stale/conflicting companion copy."
        )
    if unprotected > 0 and (
        int_value(outcomes.get("preempted_by_local")) > 0
        or int_value(outcomes.get("lost_to_local")) > 0
    ):
        margin = latest.get("priority_margin")
        return (
            f"{key}: unprotected local evidence beat Agent; consider increasing priority/freshness only "
            f"when the context is still useful. Latest margin={margin}."
        )
    if int_value(outcomes.get("selected")) > 0 or int_value(outcomes.get("selected_drive")) > 0:
        return f"{key}: selection worked; keep similar priority/freshness unless user feedback says otherwise."
    return f"{key}: collect more outcome evidence before tuning."


def microphone_capability(mic: dict[str, Any]) -> dict[str, Any]:
    rows = int_value(mic.get("rows"))
    healthy = bool(mic.get("healthy"))
    continuous = bool(mic.get("continuous"))
    return {
        "status": "proven" if rows > 0 and healthy and continuous else "degraded" if rows > 0 else "missing",
        "rows": rows,
        "healthy": healthy,
        "continuous": continuous,
        "max_evidence_gap_ms": mic.get("max_evidence_gap_ms"),
        "recording_false_rows": int_value(mic.get("recording_false")),
        "audio_record_false_rows": int_value(mic.get("audio_record_false")),
        "mic_hardware_false_rows": int_value(mic.get("mic_hardware_false")),
        "silenced_rows": int_value(mic.get("mic_silenced_true")),
    }


def runtime_gap_capability(runtime_gaps: dict[str, Any], mic: dict[str, Any]) -> dict[str, Any]:
    global_gap = dict_value(runtime_gaps.get("global"))
    mic_gap = dict_value(runtime_gaps.get("mic"))
    movement_gap = dict_value(runtime_gaps.get("movement"))
    diagnostic_gap = dict_value(runtime_gaps.get("diagnostic_gap_ms"))
    diagnostic_rows = int_value(runtime_gaps.get("diagnostic_rows"))
    diagnostic_exceeds = int_value(runtime_gaps.get("diagnostic_exceeds_mic_limit_true"))
    mic_max_gap_ms = int_value(mic_gap.get("max_gap_ms")) or int_value(mic.get("max_evidence_gap_ms"))
    global_max_gap_ms = int_value(global_gap.get("max_gap_ms"))
    movement_max_gap_ms = int_value(movement_gap.get("max_gap_ms"))
    blockers: list[str] = []
    warnings: list[str] = []
    if mic_max_gap_ms > MAX_MIC_CONTINUITY_GAP_MS:
        blockers.append("mic_evidence_gap_exceeds_continuity_limit")
    if diagnostic_exceeds > 0:
        blockers.append("runtime_gap_diagnostic_exceeds_mic_limit")
    if global_max_gap_ms > MAX_MIC_CONTINUITY_GAP_MS:
        warnings.append("whole_system_runtime_gap_exceeds_continuity_limit")
    if diagnostic_rows <= 0 and (
        mic_max_gap_ms > MAX_MIC_CONTINUITY_GAP_MS
        or global_max_gap_ms > MAX_MIC_CONTINUITY_GAP_MS
    ):
        warnings.append("runtime_gap_diagnostic_rows_missing")
    top_event_gaps = [
        {
            "type": item.get("type"),
            "max_gap_ms": item.get("max_gap_ms"),
            "gap_count": item.get("gap_count") or item.get("count") or item.get("points"),
            "points": item.get("points"),
            "start_ms": item.get("start_ms"),
            "end_ms": item.get("end_ms"),
        }
        for item in list_value(runtime_gaps.get("event_types"))[:5]
        if isinstance(item, dict)
    ]
    return {
        "status": "fail" if blockers else "warn" if warnings else "pass",
        "max_allowed_mic_gap_ms": MAX_MIC_CONTINUITY_GAP_MS,
        "diagnostic_rows": diagnostic_rows,
        "diagnostic_channels": dict_value(runtime_gaps.get("diagnostic_channels")),
        "diagnostic_reasons": dict_value(runtime_gaps.get("diagnostic_reasons")),
        "diagnostic_gap_ms": diagnostic_gap,
        "diagnostic_exceeds_mic_limit_true": diagnostic_exceeds,
        "global_max_gap_ms": global_max_gap_ms,
        "mic_max_gap_ms": mic_max_gap_ms,
        "movement_max_gap_ms": movement_max_gap_ms,
        "top_event_type_gaps": top_event_gaps,
        "blockers": blockers,
        "warnings": warnings,
    }


def package_version_capability(package_versions: dict[str, Any]) -> dict[str, Any]:
    current = bool(package_versions.get("current")) or bool(
        package_versions.get("package_versions_current")
    )
    return compact_evidence(
        {
            "status": "pass" if current else "fail",
            "current": current,
            "rows": int_value(package_versions.get("rows")),
            "latest": dict_value(package_versions.get("latest")),
            "expected": dict_value(package_versions.get("expected")),
            "blockers": list_value(package_versions.get("blockers")),
            "app_current": bool(package_versions.get("app_current")),
            "watchface_current": bool(package_versions.get("watchface_current")),
            "app_watchface_version_aligned": bool(
                package_versions.get("app_watchface_version_aligned")
            ),
        }
    )


def field_proof_capability(field_proof: dict[str, Any]) -> dict[str, Any]:
    validation = agent_field_proof_contract.validate_export_field_proof_status(field_proof)
    if not field_proof:
        return {
            "status": validation["status"],
            "missing": ["field_proof_summary_missing"],
            "shape_issues": validation["shape_issues"],
        }
    failing = list_value(validation.get("failing_requirement_ids"))
    warning = list_value(validation.get("warning_requirement_ids"))
    by_id = dict_value(field_proof.get("requirements_by_id"))
    failures = {
        str(requirement_id): list_value(dict_value(by_id.get(requirement_id)).get("blockers"))
        for requirement_id in failing[:12]
    }
    warnings = {
        str(requirement_id): list_value(dict_value(by_id.get(requirement_id)).get("warnings"))
        for requirement_id in warning[:12]
    }
    failure_contract_refs = {
        str(requirement_id): dict_value(dict_value(by_id.get(requirement_id)).get("contract_refs"))
        for requirement_id in failing[:12]
    }
    warning_contract_refs = {
        str(requirement_id): dict_value(dict_value(by_id.get(requirement_id)).get("contract_refs"))
        for requirement_id in warning[:12]
    }
    failure_success_criteria = {
        str(requirement_id): list_value(
            dict_value(by_id.get(requirement_id)).get("success_criteria")
        )
        for requirement_id in failing[:12]
    }
    return compact_evidence(
        {
            "status": validation["status"],
            "reported_status": validation["reported_status"],
            "source_tracker": validation["source_tracker"],
            "requirement_count": int_value(validation.get("requirement_count")),
            "expected_requirement_count": int_value(validation.get("expected_requirement_count")),
            "status_counts": dict_value(validation.get("status_counts")),
            "requirement_ids": list_value(validation.get("requirement_ids")),
            "failing_requirement_ids": failing,
            "warning_requirement_ids": warning,
            "shape_issues": list_value(validation.get("shape_issues")),
            "failure_blockers": failures,
            "warning_reasons": warnings,
            "failure_contract_refs": failure_contract_refs,
            "warning_contract_refs": warning_contract_refs,
            "failure_success_criteria": failure_success_criteria,
        }
    )


def battery_mic_proof(mic: dict[str, Any], executor: dict[str, Any]) -> dict[str, Any]:
    mic_governor_preserved = int_value(executor.get("adaptive_battery_mic_always_on_false")) == 0
    runtime_blockers = []
    if int_value(mic.get("rows")) <= 0:
        runtime_blockers.append("mic_rows_missing")
    if not bool(mic.get("healthy")):
        runtime_blockers.append("mic_not_healthy")
    if not bool(mic.get("continuous")):
        runtime_blockers.append("mic_not_continuous")
    if int_value(mic.get("mic_silenced_true")) > 0:
        runtime_blockers.append("mic_silenced_by_system")
    mic_runtime_proven = not runtime_blockers
    return {
        "mic_governor_preserved": mic_governor_preserved,
        "mic_runtime_proven": mic_runtime_proven,
        "mic_runtime_blockers": runtime_blockers,
        "mic_preserved": mic_governor_preserved and mic_runtime_proven,
    }


def charging_sensor_suppression_evidence(executor: dict[str, Any]) -> dict[str, Any]:
    pressures = dict_value(executor.get("adaptive_battery_pressures"))
    charging_pressure_rows = int_value(pressures.get("Charging"))
    charging_policy_rows = int_value(
        executor.get("adaptive_battery_charging_policy_rows")
    )
    enabled_true = int_value(
        executor.get("adaptive_battery_charging_sensor_policy_enabled_true")
    )
    enabled_false = int_value(
        executor.get("adaptive_battery_charging_sensor_policy_enabled_false")
    )
    suppressed_true = int_value(
        executor.get("adaptive_battery_charging_sensor_suppressed_true_rows")
    )
    suppressed_false = int_value(
        executor.get("adaptive_battery_charging_sensor_suppressed_false_rows")
    )
    non_mic_true = int_value(
        executor.get("adaptive_battery_charging_non_mic_sensor_tracking_true")
    )
    non_mic_false = int_value(
        executor.get("adaptive_battery_charging_non_mic_sensor_tracking_false")
    )
    mic_true = int_value(executor.get("adaptive_battery_charging_mic_always_on_true"))
    mic_false = int_value(executor.get("adaptive_battery_charging_mic_always_on_false"))
    blockers = []
    warnings = []
    if charging_pressure_rows <= 0:
        warnings.append("charging_pressure_rows_missing")
    if charging_pressure_rows > 0 and charging_policy_rows <= 0:
        blockers.append("charging_policy_rows_missing")
    if enabled_false > 0:
        blockers.append("charging_sensor_suppression_policy_disabled")
    if charging_policy_rows > 0 and enabled_true <= 0:
        blockers.append("charging_sensor_suppression_policy_unproven")
    if charging_policy_rows > 0 and enabled_true < charging_policy_rows:
        blockers.append("charging_rows_without_suppression_policy_enabled")
    if charging_pressure_rows > 0 and suppressed_true <= 0:
        blockers.append("charging_rows_without_non_mic_sensor_suppression")
    if suppressed_false > 0:
        blockers.append("charging_sensor_unsuppressed_rows")
    if charging_policy_rows > 0 and suppressed_true < charging_policy_rows:
        blockers.append("charging_rows_without_sensor_suppressed")
    if charging_policy_rows > 0 and non_mic_false <= 0:
        blockers.append("charging_non_mic_sensor_disabled_rows_missing")
    if non_mic_true > 0:
        blockers.append("charging_non_mic_sensor_enabled_rows")
    if charging_policy_rows > 0 and non_mic_false < charging_policy_rows:
        blockers.append("charging_rows_without_non_mic_sensor_disabled")
    if charging_policy_rows > 0 and mic_true <= 0:
        blockers.append("charging_mic_always_on_rows_missing")
    if mic_false > 0:
        blockers.append("charging_mic_always_on_false_rows")
    if charging_policy_rows > 0 and mic_true < charging_policy_rows:
        blockers.append("charging_rows_without_mic_always_on")
    if charging_policy_rows <= 0:
        warnings.append("charging_sensor_suppression_policy_unproven")
    return {
        "status": "fail" if blockers else "warn" if warnings else "pass",
        "charging_pressure_rows": charging_pressure_rows,
        "charging_policy_rows": charging_policy_rows,
        "policy_enabled_rows": enabled_true,
        "policy_disabled_rows": enabled_false,
        "suppressed_rows": suppressed_true,
        "not_suppressed_rows": suppressed_false,
        "non_mic_sensor_tracking_true_rows": non_mic_true,
        "non_mic_sensor_tracking_false_rows": non_mic_false,
        "mic_always_on_rows": mic_true,
        "mic_always_on_false_rows": mic_false,
        "reasons": dict_value(
            executor.get("adaptive_battery_charging_policy_suppression_reasons")
        ),
        "blockers": blockers,
        "warnings": warnings,
    }


def health_jsonl_budget(summary: dict[str, Any]) -> dict[str, Any]:
    compaction = dict_value(summary.get("health_evidence_compaction"))
    agent_face_compaction = dict_value(summary.get("agent_face_payload_compaction"))
    top_bytes = top_event_byte_rows(summary)
    agent_face_payload_compacted_rows = int_value(agent_face_compaction.get("compacted_rows"))
    agent_face_payload_compaction_expected = agent_face_payload_compaction_expected_for(
        summary,
        top_bytes,
        agent_face_payload_compacted_rows,
    )
    agent_face_payload_compaction_warnings: list[str] = []
    if agent_face_payload_compaction_expected and agent_face_payload_compacted_rows <= 0:
        agent_face_payload_compaction_warnings.append("agent_face_payload_compaction_missing")
    return compact_evidence(
        {
            "bytes_per_hour": summary.get("bytes_per_hour_exact") or summary.get("bytes_per_hour"),
            "events_per_hour": summary.get("event_rate_per_hour_exact")
            or summary.get("event_rate_per_hour"),
            "top_event_rates": dict_value(summary.get("event_rates_per_hour")),
            "top_event_bytes": top_bytes,
            "compacted_rows": compaction.get("compacted_rows"),
            "compaction_versions": dict_value(compaction.get("compaction_versions")),
            "compacted_event_types": dict_value(compaction.get("event_types")),
            "omitted_sources": dict_value(compaction.get("omitted_sources")),
            "raw_probe_reference_rows": compaction.get("raw_probe_reference_rows"),
            "agent_face_payload_compaction_expected": agent_face_payload_compaction_expected,
            "agent_face_payload_compaction_warnings": agent_face_payload_compaction_warnings,
            "agent_face_payload_compacted_rows": agent_face_payload_compacted_rows,
            "agent_face_payload_compaction_versions": dict_value(
                agent_face_compaction.get("compaction_versions")
            ),
            "agent_face_payload_compacted_event_types": dict_value(
                agent_face_compaction.get("event_types")
            ),
            "agent_face_payload_compaction_markers": dict_value(
                agent_face_compaction.get("markers")
            ),
            "agent_face_payload_omitted_sources": dict_value(
                agent_face_compaction.get("omitted_sources")
            ),
        }
    )


def agent_face_payload_compaction_expected_for(
    summary: dict[str, Any],
    top_bytes: list[dict[str, Any]],
    compacted_rows: int,
) -> bool:
    if compacted_rows > 0:
        return True
    for field in ("event_rates_per_hour", "event_bytes_by_type", "event_bytes_per_hour"):
        values = dict_value(summary.get(field))
        if any(
            (number_value(values.get(event_type)) or 0.0) > 0.0
            for event_type in AGENT_FACE_PAYLOAD_COMPACTION_EVENT_TYPES
        ):
            return True
    return any(
        str(item.get("type") or "") in AGENT_FACE_PAYLOAD_COMPACTION_EVENT_TYPES
        for item in top_bytes
        if isinstance(item, dict)
    )


def top_event_byte_rows(summary: dict[str, Any]) -> list[dict[str, Any]]:
    provided = [
        item
        for item in list_value(summary.get("top_event_type_bytes"))
        if isinstance(item, dict)
    ]
    if provided:
        return [
            compact_evidence(
                {
                    "type": str(item.get("type") or "unknown"),
                    "bytes": int_value(item.get("bytes")),
                    "bytes_per_hour": number_value(item.get("bytes_per_hour_exact"))
                    or number_value(item.get("bytes_per_hour")),
                    "count": int_value(item.get("count")),
                    "average_bytes": number_value(item.get("average_bytes")),
                }
            )
            for item in provided[:8]
        ]
    count_by_type = {
        str(item.get("type")): int_value(item.get("count"))
        for item in list_value(summary.get("top_event_types"))
        if isinstance(item, dict) and item.get("type") is not None
    }
    rows = sorted(
        (
            compact_evidence(
                {
                    "type": str(event_type),
                    "bytes": bytes_total,
                    "bytes_per_hour": number_value(dict_value(summary.get("event_bytes_per_hour")).get(event_type)),
                    "count": count_by_type.get(str(event_type), 0),
                    "average_bytes": (
                        round(bytes_total / count_by_type[str(event_type)], 1)
                        if count_by_type.get(str(event_type), 0) > 0
                        else None
                    ),
                }
            )
            for event_type, value in dict_value(summary.get("event_bytes_by_type")).items()
            for bytes_total in [int_value(value)]
            if bytes_total > 0
        ),
        key=lambda item: item["bytes"],
        reverse=True,
    )
    return rows[:8]


def display_cadence_evidence(profile: dict[str, Any]) -> dict[str, Any]:
    latest = dict_value(profile.get("latest"))
    counts = dict_value(profile.get("counts"))
    fields: dict[str, Any] = {}
    blockers: list[str] = []
    warnings: list[str] = []
    for key, expected in DISPLAY_CADENCE_TARGETS_MS.items():
        latest_ms = coerce_ms(latest.get(key))
        observed_counts = dict_value(counts.get(key))
        observed_values = sorted(
            value
            for raw in observed_counts.keys()
            for value in [coerce_ms(raw)]
            if value is not None
        )
        field_blockers: list[str] = []
        field_warnings: list[str] = []
        if latest_ms is None and not observed_values:
            field_warnings.append(f"{key}_missing")
        elif latest_ms is not None and latest_ms != expected:
            field_blockers.append(f"{key}_latest_{latest_ms}_expected_{expected}")
        elif latest_ms is None and expected not in observed_values:
            field_blockers.append(f"{key}_observed_without_expected_{expected}")
        if latest_ms == expected and any(value != expected for value in observed_values):
            field_warnings.append(f"{key}_mixed_history")
        blockers.extend(field_blockers)
        warnings.extend(field_warnings)
        fields[key] = {
            "expected_ms": expected,
            "latest_ms": latest_ms,
            "observed_ms_counts": observed_counts,
            "status": "fail" if field_blockers else "warn" if field_warnings else "pass",
            "blockers": field_blockers,
            "warnings": field_warnings,
        }
    status = "fail" if blockers else "warn" if warnings else "pass"
    return compact_evidence(
        {
            "status": status,
            "targets_ms": DISPLAY_CADENCE_TARGETS_MS,
            "fields": fields,
            "proven_60s_app_face_refresh": status == "pass",
            "blockers": blockers,
            "warnings": warnings,
        }
    )


def upload_trickle_evidence(
    drive: dict[str, Any],
    battery_profile: dict[str, Any],
) -> dict[str, Any]:
    upload_ceiling = drive_upload_ceiling_evidence(battery_profile)
    budget_rows = int_value(drive.get("recording_upload_budget_rows"))
    strategies = dict_value(drive.get("recording_upload_strategies"))
    budget_reasons = dict_value(drive.get("recording_upload_budget_reasons"))
    batch_limit = dict_value(drive.get("recording_upload_batch_limit"))
    batch_attempted = dict_value(drive.get("recording_upload_last_batch_attempted"))
    manifest_operations = dict_value(drive.get("manifest_operations"))
    manifest_bytes_by_operation = dict_value(drive.get("manifest_local_bytes_by_operation"))
    legacy_upload_rows = int_value(manifest_operations.get("recording_upload"))
    legacy_upload_bytes = int_value(manifest_bytes_by_operation.get("recording_upload"))
    transfer_rows = int_value(drive.get("drive_transfer_attribution_rows"))
    recording_transfer_rows = int_value(drive.get("drive_transfer_recording_upload_rows"))
    blockers: list[str] = []
    warnings: list[str] = []
    if budget_rows <= 0:
        blockers.append("recording_upload_budget_rows_missing")
    if budget_rows > 0 and int_value(strategies.get(RECORDING_UPLOAD_STRATEGY)) <= 0:
        blockers.append("recording_upload_strategy_not_trickle_budgeted")
    max_limit = number_value(batch_limit.get("max"))
    max_attempted = number_value(batch_attempted.get("max"))
    if max_limit is not None and max_limit > RECORDING_UPLOAD_FORCE_MAX_FILES:
        blockers.append("recording_upload_batch_limit_exceeds_force_cap")
    if max_attempted is not None and max_attempted > RECORDING_UPLOAD_FORCE_MAX_FILES:
        blockers.append("recording_upload_batch_attempted_exceeds_force_cap")
    if (
        max_limit is not None
        and max_attempted is not None
        and max_attempted > max_limit
    ):
        blockers.append("recording_upload_batch_attempted_exceeds_limit")
    if legacy_upload_rows > 0 and transfer_rows <= 0:
        blockers.append("recording_upload_transfer_attribution_missing_for_uploads")
    if legacy_upload_rows > 0 and recording_transfer_rows <= 0:
        blockers.append("recording_upload_transfer_session_missing")
    if legacy_upload_rows >= 32 and budget_rows <= 0:
        blockers.append("legacy_recording_upload_burst_unbudgeted")
    if legacy_upload_bytes >= 500_000_000 and transfer_rows <= 0:
        blockers.append("legacy_recording_upload_bytes_unattributed")
    if legacy_upload_rows == 0 and recording_transfer_rows == 0:
        warnings.append("recording_upload_transfer_not_observed")
    blockers.extend(str(item) for item in list_value(upload_ceiling.get("blockers")))
    warnings.extend(str(item) for item in list_value(upload_ceiling.get("warnings")))
    status = "fail" if blockers else "warn" if warnings else "pass"
    return compact_evidence(
        {
            "status": status,
            "strategy": RECORDING_UPLOAD_STRATEGY,
            "upload_ceiling": upload_ceiling,
            "budget_rows": budget_rows,
            "strategies": strategies,
            "budget_reasons": budget_reasons,
            "batch_limit": batch_limit,
            "last_batch_attempted": batch_attempted,
            "drive_transfer_attribution_rows": transfer_rows,
            "drive_transfer_recording_upload_rows": recording_transfer_rows,
            "legacy_recording_upload_manifest_rows": legacy_upload_rows,
            "legacy_recording_upload_manifest_bytes": legacy_upload_bytes,
            "max_force_batch_files": RECORDING_UPLOAD_FORCE_MAX_FILES,
            "proven_trickle_budgeted": status == "pass",
            "blockers": blockers,
            "warnings": warnings,
        }
    )


def drive_upload_ceiling_evidence(battery_profile: dict[str, Any]) -> dict[str, Any]:
    latest = dict_value(battery_profile.get("latest"))
    counts = dict_value(battery_profile.get("counts"))
    fields: dict[str, Any] = {}
    blockers: list[str] = []
    warnings: list[str] = []
    for key, target in DRIVE_UPLOAD_CEILING_TARGETS_MS.items():
        value = int_value(latest.get(key))
        count_map = dict_value(counts.get(key))
        observed_values = sorted(
            int(str(raw_value))
            for raw_value in count_map.keys()
            if str(raw_value).lstrip("-").isdigit()
        )
        fields[key] = {
            "target_max_ms": target,
            "latest_ms": value,
            "counts": count_map,
            "observed_values_ms": observed_values,
        }
        if value <= 0:
            blockers.append(f"{key}_missing")
        elif value > target:
            blockers.append(f"{key}_latest_{value}_exceeds_{target}")
        for observed in (item for item in observed_values if item > target):
            blockers.append(f"{key}_observed_{observed}_exceeds_{target}")
        if value > 0 and not count_map:
            warnings.append(f"{key}_count_evidence_missing")
    status = "fail" if blockers else "warn" if warnings else "pass"
    return compact_evidence(
        {
            "status": status,
            "target_max_ms": DRIVE_UPLOAD_CEILING_MS,
            "fields": fields,
            "proven_30m_upload_ceiling": status == "pass",
            "blockers": blockers,
            "warnings": warnings,
        }
    )


def hrv_capability(
    hrv: dict[str, Any],
    samsung: dict[str, Any],
    stress: dict[str, Any] | None = None,
) -> dict[str, Any]:
    accepted = int_value(hrv.get("accepted_rows"))
    rejected = int_value(hrv.get("rejected_rows"))
    ibi_packets = int_value(samsung.get("heart_rate_continuous_ibi_packet_rows"))
    status = "proven" if accepted > 0 else "ibi_seen_no_rmssd" if ibi_packets > 0 else "missing"
    quality = dict_value(hrv.get("quality"))
    rejection_reasons = dict_value(hrv.get("rejection_reasons"))
    sensor_gap_reset = int_value(rejection_reasons.get("sensor_gap_reset"))
    quality_average = number_value(quality.get("average"))
    stress_fields = dict_value(stress)
    stress_quality_weight = dict_value(stress_fields.get("hrv_quality_weight"))
    stress_diagnostic_adjustment = dict_value(stress_fields.get("hrv_diagnostic_adjustment"))
    stress_hrv_score = dict_value(stress_fields.get("hrv_score"))
    stress_quality_average = number_value(stress_quality_weight.get("average"))
    clean_rr = dict_value(hrv.get("clean_rr_count"))
    raw_rr = dict_value(hrv.get("raw_rr_count"))
    low_confidence_rr = dict_value(hrv.get("low_confidence_rr_count"))
    clean_rr_average = number_value(clean_rr.get("average"))
    total_windows = accepted + rejected
    quality_audit_counts = {
        "hrv_quality": int_value(quality.get("count")),
        "hrv_clean_rr_count": int_value(clean_rr.get("count")),
        "hrv_raw_rr_count": int_value(raw_rr.get("count")),
        "hrv_low_confidence_rr_count": int_value(low_confidence_rr.get("count")),
        "stress_hrv_score": int_value(stress_hrv_score.get("count")),
        "stress_hrv_scored_component_rows": int_value(stress_fields.get("hrv_scored_component_rows")),
        "stress_hrv_quality_weight": int_value(stress_quality_weight.get("count")),
        "stress_hrv_diagnostic_adjustment": int_value(stress_diagnostic_adjustment.get("count")),
    }
    quality_audit_missing_fields = [
        key for key, count in quality_audit_counts.items() if accepted > 0 and count <= 0
    ]
    quality_audit_ready = accepted > 0 and not quality_audit_missing_fields
    flags: list[str] = []
    if accepted > 0 and quality_audit_missing_fields:
        flags.append("hrv_quality_audit_missing")
    if quality_average is not None and quality_average < 0.4:
        flags.append("accepted_hrv_quality_low")
    if stress_quality_average is not None and stress_quality_average < 0.4:
        flags.append("stress_hrv_quality_weight_low")
    if clean_rr_average is not None and clean_rr_average < 4.0:
        flags.append("clean_rr_average_low")
    if sensor_gap_reset > max(25, accepted):
        flags.append("sensor_gap_reset_churn_high")
    if int_value(hrv.get("clears_accepted_without_previous_rows")) > 0:
        flags.append("legacy_no_prior_reset_clears_present")
    if accepted > 0 and not quality_audit_ready:
        status = "proven_missing_quality_audit"
    return {
        "status": status,
        "accepted_rmssd_windows": accepted,
        "rejected_windows": rejected,
        "quality_audit_ready": quality_audit_ready,
        "quality_audit_missing_fields": quality_audit_missing_fields,
        "quality_audit_counts": quality_audit_counts,
        "sources": dict_value(hrv.get("sources")),
        "rmssd_ms": hrv.get("rmssd_ms"),
        "quality": quality,
        "rejected_quality": hrv.get("rejected_quality"),
        "stress_hrv_quality_weight": stress_quality_weight,
        "stress_hrv_diagnostic_adjustment": stress_diagnostic_adjustment,
        "stress_hrv_score": stress_hrv_score,
        "stress_hrv_scored_component_rows": stress_fields.get("hrv_scored_component_rows"),
        "clean_rr_count": hrv.get("clean_rr_count"),
        "raw_rr_count": hrv.get("raw_rr_count"),
        "low_confidence_rr_count": hrv.get("low_confidence_rr_count"),
        "rejection_reasons": rejection_reasons,
        "sensor_gap_reset_rejections": sensor_gap_reset,
        "sensor_gap_reset_rejection_share": round(sensor_gap_reset / total_windows, 3)
        if total_windows > 0
        else None,
        "clears_accepted_rows": int_value(hrv.get("clears_accepted_rows")),
        "clears_accepted_with_previous_rows": int_value(
            hrv.get("clears_accepted_with_previous_rows")
        ),
        "clears_accepted_without_previous_rows": int_value(
            hrv.get("clears_accepted_without_previous_rows")
        ),
        "preserved_accepted_rows": int_value(hrv.get("preserved_accepted_rows")),
        "confidence_flags": flags,
        "retained_low_confidence": accepted > 0 and bool(flags),
        "samsung_ibi_packets": ibi_packets,
        "samsung_ibi_ready": bool(samsung.get("ibi_ready")),
    }


def drive_capability(drive: dict[str, Any]) -> dict[str, Any]:
    accounts = dict_value(drive.get("account_emails"))
    errors = dict_value(drive.get("error_kinds"))
    manifest_rows = int_value(drive.get("manifest_rows"))
    status = "connected" if accounts and not errors else "degraded" if accounts or errors else "missing"
    return {
        "status": status,
        "account_emails": accounts,
        "errors": errors,
        "manifest_rows": manifest_rows,
        "manifest_verified_true": int_value(drive.get("manifest_verified_true")),
        "operations": dict_value(drive.get("operations")),
    }


def agent_face_rejection_capability(rejection: dict[str, Any]) -> dict[str, Any]:
    if not rejection:
        return {"status": "not_observed"}
    latest = as_dict(rejection.get("latest")) or as_dict(rejection.get("marker"))
    if not bool(rejection.get("present")):
        return {
            "status": "clear",
            "rows": int_value(rejection.get("rows")),
            "marker_present": bool(rejection.get("marker_present")),
        }
    return {
        "status": "rejected",
        "rows": int_value(rejection.get("rows")),
        "marker_present": bool(rejection.get("marker_present")),
        "latest": latest,
        "reasons": as_dict(rejection.get("reasons")),
        "actions_required": as_dict(rejection.get("actions_required")),
        "top_level_keys": as_dict(rejection.get("top_level_keys")),
        "repair_action": (
            clean_string(latest.get("action_required"))
            or "publish_valid_agent_drive_payload"
        ),
    }


def drive_root_capability(drive_root: dict[str, Any]) -> dict[str, Any]:
    if not drive_root:
        return {"status": "not_exported"}
    if not bool(drive_root.get("present")):
        return {"status": "missing"}
    active_command_blockers = drive_root_active_command_manifest_blockers(drive_root)
    if not bool(drive_root.get("agent_face_json_present")):
        status = "payload_missing"
    elif not bool(drive_root.get("agent_face_contract_valid")):
        status = "invalid_payload"
    elif bool(drive_root.get("agent_face_payload_expired_at_export_end")):
        status = "expired_payload"
    elif list_value(drive_root.get("oversize_background_files")):
        status = "background_oversize"
    elif int_value(drive_root.get("referenced_background_drive_search_count")) > 1:
        status = "background_duplicate"
    elif drive_root.get("referenced_background_size_matches_latest_drive_search") is False:
        status = "background_stale"
    elif active_command_blockers:
        status = "active_command_not_ready"
    else:
        status = "ready"
    return {
        "status": status,
        "agent_face_json_present": bool(drive_root.get("agent_face_json_present")),
        "agent_face_contract_valid": bool(drive_root.get("agent_face_contract_valid")),
        "agent_face_contract_failures": list_value(drive_root.get("agent_face_contract_failures")),
        "agent_face_payload_expired_at_export_end": bool(
            drive_root.get("agent_face_payload_expired_at_export_end")
        ),
        "agent_face_age_ms_at_export_end": drive_root.get("agent_face_age_ms_at_export_end"),
        "agent_face_root_visible_line_count": drive_root.get("agent_face_root_visible_line_count"),
        "drive_root_search_present": bool(drive_root.get("drive_root_search_present")),
        "drive_root_duplicate_name_count": int_value(
            drive_root.get("drive_root_duplicate_name_count")
        ),
        "drive_root_duplicate_names": list_value(drive_root.get("drive_root_duplicate_names")),
        "drive_root_cleanup_plan": dict_value(drive_root.get("drive_root_cleanup_plan")),
        "active_command_manifest": dict_value(drive_root.get("active_command_manifest")),
        "active_command_manifest_blockers": active_command_blockers,
        "agent_face_json_drive_search_count": int_value(
            drive_root.get("agent_face_json_drive_search_count")
        ),
        "agent_face_json_size_matches_latest_drive_search": drive_root.get(
            "agent_face_json_size_matches_latest_drive_search"
        ),
        "referenced_background_file": drive_root.get("referenced_background_file"),
        "referenced_background_present": drive_root.get("referenced_background_present"),
        "referenced_background_usable_by_size": drive_root.get("referenced_background_usable_by_size"),
        "referenced_background_drive_search_count": int_value(
            drive_root.get("referenced_background_drive_search_count")
        ),
        "latest_referenced_background_drive_file_id": drive_root.get(
            "latest_referenced_background_drive_file_id"
        ),
        "latest_referenced_background_drive_modified_time": drive_root.get(
            "latest_referenced_background_drive_modified_time"
        ),
        "latest_referenced_background_drive_size_bytes": int_value(
            drive_root.get("latest_referenced_background_drive_size_bytes")
        ),
        "referenced_background_size_matches_latest_drive_search": drive_root.get(
            "referenced_background_size_matches_latest_drive_search"
        ),
        "oversize_background_files": list_value(drive_root.get("oversize_background_files")),
        "unreferenced_usable_background_files": list_value(
            drive_root.get("unreferenced_usable_background_files")
        ),
    }


def drive_root_active_command_manifest_blockers(drive_root: dict[str, Any]) -> list[str]:
    if not drive_root:
        return []
    manifest = dict_value(drive_root.get("active_command_manifest"))
    agent_face = dict_value(manifest.get("agent_face_json"))
    local_sha = clean_string(agent_face.get("local_sha256"))
    exported_sha = clean_string(drive_root.get("agent_face_json_sha256"))
    blockers: list[str] = []
    if not manifest:
        blockers.append("active_command_manifest_missing")
    else:
        if clean_string(manifest.get("status")) != "ready":
            blockers.append("active_command_manifest_status_not_ready")
        if manifest.get("ready") is not True:
            blockers.append("active_command_manifest_ready_false")
        if local_sha is None:
            blockers.append("active_command_manifest_payload_sha_missing")
        if exported_sha is not None and local_sha is not None and exported_sha != local_sha:
            blockers.append("active_command_manifest_payload_sha_mismatch")
    return blockers


def drive_root_cleanup_action_summary(drive_root: dict[str, Any]) -> str:
    plan = dict_value(drive_root.get("drive_root_cleanup_plan"))
    duplicate_actions = list_value(plan.get("duplicate_name_actions"))
    parts: list[str] = []
    for action in duplicate_actions[:4]:
        item = dict_value(action)
        name = str(item.get("name") or "unknown")
        keep = dict_value(item.get("keep"))
        keep_id = keep.get("id") or keep.get("modified_time") or "newest candidate"
        archive_count = int_value(item.get("archive_count"))
        parts.append(f"keep {name} {keep_id}; archive {archive_count} stale candidate(s)")
    if parts:
        required = list_value(plan.get("required_actions"))
        suffix = f" Required plan actions: {', '.join(str(item) for item in required[:4])}." if required else ""
        return "Cleanup targets: " + "; ".join(parts) + "." + suffix
    duplicate_names = list_value(drive_root.get("drive_root_duplicate_names"))
    duplicate_text = ", ".join(
        f"{dict_value(item).get('name', 'unknown')} x{dict_value(item).get('count', '?')}"
        for item in duplicate_names[:4]
    )
    return f"Duplicate names: {duplicate_text}."


def movement_cycling_evidence(
    movement: dict[str, Any],
    executor: dict[str, Any] | None = None,
) -> dict[str, int]:
    executor = executor or {}
    movement_modes = dict_value(executor.get("movement_modes"))
    executor_cycling = sum(
        int_value(count)
        for name, count in movement_modes.items()
        if "cycl" in str(name).lower() or "bik" in str(name).lower()
    )
    executor_generic_active = generic_active_rows(movement_modes)
    activity_states = dict_value(movement.get("activity_states"))
    activity_cycling = sum(
        int_value(count)
        for name, count in activity_states.items()
        if "cycl" in str(name).lower() or "bik" in str(name).lower()
    )
    exercise_types = dict_value(movement.get("exercise_types"))
    exercise_cycling = sum(
        int_value(count)
        for name, count in exercise_types.items()
        if "cycl" in str(name).lower() or "bik" in str(name).lower()
    )
    explicit_biking = int_value(movement.get("explicit_biking_rows"))
    inferred_cycling = int_value(movement.get("inferred_cycling_candidate_rows"))
    inferred_evidence = int_value(movement.get("cycling_inferred_evidence_rows"))
    biking_face = int_value(movement.get("biking_face_rows"))
    zone2_exact_hr = int_value(movement.get("zone2_exact_heart_rate_rows"))
    zone2_target_band = int_value(movement.get("zone2_target_band_rows"))
    zone2_guidance = int_value(movement.get("zone2_guidance_rows"))
    zone2_payload_target = int_value(movement.get("zone2_payload_target_rows"))
    zone2_runtime = int_value(movement.get("zone2_runtime_rows"))
    trusted_cycling_rows = (
        explicit_biking
        + inferred_evidence
        + executor_cycling
        + activity_cycling
        + exercise_cycling
    )
    zone2_blockers = zone2_proof_blockers(
        trusted_cycling_rows=trusted_cycling_rows,
        face_rows=biking_face,
        exact_hr_rows=zone2_exact_hr,
        target_band_rows=zone2_target_band,
        guidance_rows=zone2_guidance,
        payload_target_rows=zone2_payload_target,
        runtime_rows=zone2_runtime,
    )
    return {
        "explicit_biking_rows": explicit_biking,
        "inferred_cycling_candidate_rows": inferred_cycling,
        "cycling_inferred_evidence_rows": inferred_evidence,
        "biking_face_rows": biking_face,
        "zone2_exact_heart_rate_rows": zone2_exact_hr,
        "zone2_target_band_rows": zone2_target_band,
        "zone2_guidance_rows": zone2_guidance,
        "zone2_payload_target_rows": zone2_payload_target,
        "zone2_runtime_rows": zone2_runtime,
        "zone2_runtime_proven": not zone2_blockers,
        "zone2_proof_blockers": zone2_blockers,
        "executor_cycling_mode_rows": executor_cycling,
        "activity_cycling_rows": activity_cycling,
        "exercise_cycling_rows": exercise_cycling,
        "executor_generic_active_rows": executor_generic_active,
        "trusted_cycling_rows": trusted_cycling_rows,
    }


def zone2_proof_blockers(
    *,
    trusted_cycling_rows: int,
    face_rows: int,
    exact_hr_rows: int,
    target_band_rows: int,
    guidance_rows: int,
    payload_target_rows: int,
    runtime_rows: int,
) -> list[str]:
    blockers = []
    if trusted_cycling_rows <= 0:
        blockers.append("trusted_cycling_context_missing")
    if face_rows <= 0:
        blockers.append("biking_face_rows_missing")
    if exact_hr_rows <= 0:
        blockers.append("zone2_exact_heart_rate_rows_missing")
    if target_band_rows <= 0:
        blockers.append("zone2_target_band_rows_missing")
    if guidance_rows <= 0:
        blockers.append("zone2_guidance_rows_missing")
    if payload_target_rows <= 0:
        blockers.append("zone2_payload_target_rows_missing")
    if runtime_rows <= 0:
        blockers.append("zone2_runtime_rows_missing")
    return blockers


def movement_capability(
    movement: dict[str, Any],
    executor: dict[str, Any] | None = None,
) -> dict[str, Any]:
    rates = int_value(movement.get("observed_rate_rows"))
    motion = int_value(movement.get("motion_summary_rows"))
    cycling = movement_cycling_evidence(movement, executor)
    activity_generic_active = generic_active_rows(dict_value(movement.get("activity_states")))
    generic_active_total = (
        int_value(movement.get("active_true"))
        + int_value(cycling.get("executor_generic_active_rows"))
        + activity_generic_active
    )
    if bool(cycling.get("zone2_runtime_proven")):
        status = "cycling_proven"
    elif int_value(cycling.get("trusted_cycling_rows")) > 0:
        status = "cycling_without_zone2_face_proof"
    elif rates > 0:
        status = "movement_rates_only"
    elif generic_active_total > 0:
        status = "generic_active_audit_only"
    elif motion > 0:
        status = "motion_only"
    else:
        status = "missing"
    return {
        "status": status,
        "observed_rate_rows": rates,
        "motion_summary_rows": motion,
        "generic_active_rows": generic_active_total,
        "activity_generic_active_rows": activity_generic_active,
        **cycling,
        "activity_states": dict_value(movement.get("activity_states")),
        "active_reasons": dict_value(movement.get("motion_summary_active_reasons")),
    }


def background_image_capability(drive: dict[str, Any]) -> dict[str, Any]:
    operations = dict_value(drive.get("operations"))
    manifest_operations = dict_value(drive.get("manifest_operations"))
    background_status = dict_value(drive.get("background_status"))
    download_rows = counter_sum(
        operations,
        AGENT_FACE_BACKGROUND_DOWNLOAD_OPERATIONS,
    ) + counter_sum(
        manifest_operations,
        AGENT_FACE_BACKGROUND_DOWNLOAD_OPERATIONS,
    )
    manifest_kinds = dict_value(drive.get("manifest_kinds"))
    manifest_background_rows = counter_sum(manifest_kinds, AGENT_FACE_BACKGROUND_KIND_KEYS)
    verified_status_rows = 1 if bool(background_status.get("verified")) else 0
    status_rows = int_value(background_status.get("status_rows"))
    status = (
        "manifest_verified"
        if manifest_background_rows > 0
        else "runtime_verified"
        if verified_status_rows > 0
        else "download_seen"
        if download_rows > 0
        else "status_seen"
        if status_rows > 0
        else "missing"
    )
    return {
        "status": status,
        "background_download_rows": download_rows,
        "manifest_background_rows": manifest_background_rows,
        "verified_status_rows": verified_status_rows,
        "background_status_rows": status_rows,
        "background_status": background_status,
    }


def readiness_status(readiness: dict[str, Any]) -> str:
    if list_value(readiness.get("blockers")):
        return "blocked"
    if list_value(readiness.get("warnings")):
        return "warn"
    if bool(readiness.get("all_day_ready")):
        return "ready"
    return "unknown"


def render_markdown(packet: dict[str, Any]) -> str:
    readiness = packet["readiness"]
    caps = packet["capabilities"]
    skill_inputs = dict_value(packet.get("agent_skill_inputs"))
    lines = [
        "# Agent Watch Feedback Packet",
        "",
        "Agent is the decision authority. The watch is the executor and may only add just-in-time overlays.",
        "",
        f"- Source: `{packet['source']['path']}`",
        f"- Duration: {packet['source'].get('duration_hours')} h",
        f"- Readiness: {readiness['status']}",
        f"- Blockers: {', '.join(readiness['blockers']) or 'none'}",
        f"- Warnings: {', '.join(readiness['warnings']) or 'none'}",
        "",
        "## Capabilities",
        "",
        f"- Microphone: {caps['microphone']['status']} ({caps['microphone']['rows']} rows)",
        f"- HRV: {caps['hrv']['status']} ({caps['hrv']['accepted_rmssd_windows']} accepted RMSSD windows)",
        f"- Drive: {caps['drive']['status']}",
        f"- Drive root payload: {caps.get('drive_root', {}).get('status', 'not_exported')}",
        f"- Movement: {caps['movement']['status']}",
        f"- Background images: {caps['background_images']['status']}",
        f"- Package versions: {caps['package_versions']['status']}",
        "",
        "## Agent Skill Inputs",
        "",
        (
            f"- Scope coverage: "
            f"{len(list_value(skill_inputs.get('scope_items_required')))} requested items"
        ),
    ]
    for entry_value in list_value(skill_inputs.get("skill_inputs")):
        entry = dict_value(entry_value)
        lines.append(
            f"- {entry.get('skill_id')}: "
            f"{', '.join(str(item) for item in list_value(entry.get('covers_items')))}; "
            f"evidence={', '.join(str(item) for item in list_value(entry.get('evidence_keys')))}"
        )
    lines.extend(
        [
            "",
        "## Recommended Actions",
        "",
        ]
    )
    lines.extend(f"- {action}" for action in packet["recommended_actions"])
    return "\n".join(lines)


def selected_fields(value: dict[str, Any], fields: tuple[str, ...]) -> dict[str, Any]:
    return {
        field: value.get(field)
        for field in fields
        if field in value and has_evidence_value(value.get(field))
    }


def compact_evidence(value: dict[str, Any]) -> dict[str, Any]:
    return {
        key: nested
        for key, item in value.items()
        for nested in [compact_value(item)]
        if has_evidence_value(nested)
    }


def compact_value(value: Any) -> Any:
    if isinstance(value, dict):
        return {
            key: nested
            for key, item in value.items()
            for nested in [compact_value(item)]
            if has_evidence_value(nested)
        }
    if isinstance(value, list):
        return [nested for item in value for nested in [compact_value(item)] if has_evidence_value(nested)]
    return value


def evidence_keys(evidence: dict[str, Any]) -> list[str]:
    return [key for key, value in evidence.items() if has_evidence_value(value)]


def has_evidence_value(value: Any) -> bool:
    if value is None:
        return False
    if value == "" or value == {} or value == []:
        return False
    return True


def as_dict(value: Any) -> dict[str, Any]:
    return value if isinstance(value, dict) else {}


def dict_value(value: Any) -> dict[str, Any]:
    return value if isinstance(value, dict) else {}


def clean_string(value: Any) -> str | None:
    if not isinstance(value, str):
        return None
    stripped = value.strip()
    return stripped if stripped else None


def counter_sum(counter: dict[str, Any], keys: tuple[str, ...]) -> int:
    return sum(int_value(counter.get(key)) for key in keys)


def generic_active_rows(counter: dict[str, Any]) -> int:
    return sum(
        int_value(count)
        for name, count in counter.items()
        if generic_active_label(name)
    )


def generic_active_label(value: Any) -> bool:
    normalized = str(value or "").strip().lower().replace("-", "_").replace(" ", "_")
    return normalized in {
        "active",
        "activeunknown",
        "active_unknown",
        "move",
        "moving",
        "movement",
    } or normalized.endswith("_active")


def list_value(value: Any) -> list[Any]:
    return value if isinstance(value, list) else []


def int_value(value: Any) -> int:
    if isinstance(value, bool):
        return int(value)
    if isinstance(value, int):
        return value
    if isinstance(value, float):
        return int(value)
    return 0


def coerce_ms(value: Any) -> int | None:
    if isinstance(value, bool):
        return None
    if isinstance(value, int):
        return value
    if isinstance(value, float) and value.is_integer():
        return int(value)
    if isinstance(value, str):
        try:
            parsed = float(value)
        except ValueError:
            return None
        if parsed.is_integer():
            return int(parsed)
    return None


def number_value(value: Any) -> float | None:
    if isinstance(value, bool):
        return None
    if isinstance(value, (int, float)):
        return float(value)
    return None


def dedupe(items: list[str]) -> list[str]:
    seen: set[str] = set()
    output: list[str] = []
    for item in items:
        if item in seen:
            continue
        seen.add(item)
        output.append(item)
    return output


if __name__ == "__main__":
    raise SystemExit(main(sys.argv[1:]))
