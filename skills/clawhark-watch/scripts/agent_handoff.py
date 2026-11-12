#!/usr/bin/env python3
"""Create a Agent planning handoff from watch executor evidence."""

from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path
from typing import Any


SCRIPT_DIR = Path(__file__).resolve().parent
if str(SCRIPT_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPT_DIR))

import agent_face_payload  # noqa: E402


REQUIRED_REGULAR_PLANNING_INPUTS = {
    "sensor_quality_scores",
    "data_completeness_matrix",
    "battery_energy_model",
    "physiology_baseline_and_recovery",
    "cycling_zone2_and_false_positive_risk",
    "drive_control_plane_integrity",
    "priority_feedback_outcomes",
    "watchface_decision_trace_summary",
    "standing_directive_evidence",
}
REQUIRED_REGULAR_WATCH_ACTIONS = {
    "execute_latest_drive_payload",
    "capture_and_upload_local_truth",
    "emit_watchface_decision_trace",
    "report_priority_feedback",
    "report_standing_directive_evidence",
}
REQUIRED_REGULAR_WATCH_MUST_NOT = {
    "invent_primary_display_plan",
    "stop_or_duty_cycle_microphone",
    "turn_regular_evidence_into_user_chatter",
    "treat_delayed_context_as_live_truth",
}
REQUIRED_BETWEEN_CYCLE_OVERLAYS = {
    "microphone_recorder_safety",
    "no_contact_or_stale_sensor_truth",
    "cycling_zone_2",
    "acute_physiology",
    "battery_survival",
    "delivery_integrity",
}
REQUIRED_AUTHORITY_PAYLOAD_FIELDS = {
    "decision_authority",
    "watch_role",
    "control_plane",
    "executor_boundary",
    "payload_schema_version",
    "decision_id",
    "decision_epoch_ms",
    "expires_at_ms",
    "payload_fingerprint",
    "headline",
    "message",
    "updated_at_ms",
    "watchface_lines",
    "priority",
    "priority_reason",
    "feedback_key",
    "standing_directives",
}
REQUIRED_AUTHORITY_AGENT_DECISIONS = {
    "primary_watchface_copy",
    "priority_and_tie_breaks",
    "drive_background_image_reference",
    "payload_expiry_and_feedback_key",
    "next_field_protocol_focus",
    "standing_data_collection_directives",
}
REQUIRED_AUTHORITY_WATCH_EXECUTIONS = {
    "drive_agent_face_payload",
    "sensor_capture_and_upload",
    "complication_refresh",
    "drive_background_image_download",
    "feedback_and_decision_trace_reporting",
}
REQUIRED_AGENT_SKILL_IDS = {
    "evidence_triage",
    "physiology_and_stress_interpreter",
    "battery_survival_planner",
    "movement_cycling_zone2_coach",
    "drive_payload_composer",
    "multi_watch_capability_router",
}
REQUIRED_AGENT_SCOPE_ITEMS = {
    "item_2_always_on_microphone",
    "item_3_adaptive_battery_governor",
    "item_4_device_capability_layer",
    "item_5_drive_sync_manifest",
    "item_6_personal_physiology_engine",
    "item_7_movement_cycling_modes",
    "item_8_agent_feedback_loop",
}
REQUIRED_SKILL_FORBIDDEN = {
    "invent_primary_display_plan",
    "stop_or_duty_cycle_microphone",
    "show_operational_chatter_as_primary_content",
}


def main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("feedback_packet", type=Path, help="JSON output from agent_feedback_packet.py")
    parser.add_argument("--matrix-json", type=Path, help="Optional JSON output from multi_watch_readiness.py")
    parser.add_argument("--dashboard-json", type=Path, help="Optional JSON output from agent_intelligence_dashboard.py")
    parser.add_argument("--format", choices=("json", "markdown"), default="json")
    parser.add_argument("--max-actions", type=int, default=8)
    args = parser.parse_args(argv)

    feedback = json.loads(args.feedback_packet.read_text())
    matrix = json.loads(args.matrix_json.read_text()) if args.matrix_json else None
    dashboard = json.loads(args.dashboard_json.read_text()) if args.dashboard_json else None
    handoff = build_handoff(feedback, matrix, args.max_actions, dashboard=dashboard)
    if args.format == "markdown":
        print(render_markdown(handoff))
    else:
        print(json.dumps(handoff, indent=2, sort_keys=True))
    return 0


def build_handoff(
    feedback: dict[str, Any],
    matrix: dict[str, Any] | None,
    max_actions: int,
    dashboard: dict[str, Any] | None = None,
    agent_work_order: dict[str, Any] | None = None,
    agent_skill_execution_plan: dict[str, Any] | None = None,
) -> dict[str, Any]:
    feedback_actions = list_value(feedback.get("recommended_actions"))
    action_limit = max(0, max_actions)
    actions = feedback_actions[:action_limit]
    brief = agent_decision_brief(feedback, matrix, dashboard, actions, max_actions)
    regular_cycle = regular_planning_cycle_guidance()
    authority_pack = decision_authority_pack(
        source="handoff",
        regular_cycle=regular_cycle,
    )
    skill_pack = agent_skill_pack(
        source="handoff",
        regular_cycle=regular_cycle,
        authority_pack=authority_pack,
    )
    handoff = {
        "schema_version": 1,
        "role": "agent_face_planning_handoff",
        "target": "agent",
        "decision_authority": "Agent",
        "watch_role": "executor_only",
        "instruction": (
            "Agent decides the next watch display plan. The watch app executes "
            "Agent's Drive-backed agent_face.json and may only add just-in-time "
            "local safety/body/delivery overlays."
        ),
        "output_contract": {
            "drive_path": "ClawHark/agent_face.json",
            "format": "single valid JSON object",
            "validate_with": "python3 skills/clawhark-watch/scripts/agent_payload_contract.py --file agent_face.json --strict",
            "must_include": [
                "decision_authority=Agent",
                "watch_role=executor_only",
                "control_plane=Drive",
                "executor_boundary=execute_agent_with_jit_overlay_and_safety_feedback",
                "payload_schema_version=1",
                "decision_id",
                "decision_epoch_ms",
                "expires_at_ms",
                "payload_fingerprint",
                "headline",
                "message",
                "updated_at_ms",
                "watchface_lines",
                "priority",
                "priority_reason",
                "feedback_key",
                "standing_directives",
            ],
            "integrity": {
                "payload_schema_version": agent_face_payload.AGENT_FACE_PAYLOAD_SCHEMA_VERSION,
                "decision_id": "stable semantic id for this Agent decision",
                "decision_epoch_ms": "Agent decision time in Unix epoch milliseconds",
                "expires_at_ms": "must be after updated_at_ms and within the maximum payload TTL",
                "preferred_ttl_ms": agent_face_payload.DEFAULT_AGENT_PAYLOAD_TTL_MS,
                "max_ttl_ms": agent_face_payload.MAX_AGENT_PAYLOAD_TTL_MS,
                "payload_fingerprint": (
                    "lowercase SHA-256 over canonical JSON with payload_fingerprint omitted; "
                    "use agent_face_payload.py or agent_field_protocol.py to generate it"
                ),
            },
            "watchface_lines": {
                "min_distinct_lines": agent_face_payload.MIN_WATCHFACE_LINES,
                "preferred_lines": agent_face_payload.PREFERRED_WATCHFACE_LINES,
                "max_lines": agent_face_payload.MAX_WATCHFACE_LINES,
                "max_chars_per_line": agent_face_payload.MAX_WATCHFACE_LINE_CHARS,
            },
            "dynamic_face": {
                "use_when": "timely external context is worth taking the full center",
                "minimum_visible_lines": agent_face_payload.MIN_WATCHFACE_LINES,
                "priority_scale": "1-100; local ties win; protected local and safety overlays still win",
            },
            "background_images": {
                "source": "Drive only",
                "field": "background_image",
                "never_bundle_in_app": True,
            },
            "standing_directives": {
                **standing_directives_guidance(),
                "purpose": (
                    "regular Agent-planned collection priorities between just-in-time "
                    "watch executions; the watch reports evidence, Agent adjusts the next payload"
                ),
            },
        },
        "agent_regular_planning_cycle": regular_cycle,
        "priority_contract": agent_face_payload.priority_contract(),
        "agent_decision_authority_pack": authority_pack,
        "agent_skill_pack": skill_pack,
        "executor_evidence": {
            "readiness": dict_value(feedback.get("readiness")),
            "capabilities": dict_value(feedback.get("capabilities")),
            "battery": dict_value(feedback.get("battery")),
            "feedback_loop": dict_value(feedback.get("feedback_loop")),
        },
        "source_feedback_contract": {
            "schema_version": 1,
            "role": "agent_primary_feedback_contract",
            "decision_authority": "Agent",
            "watch_role": "executor_only",
            "selection_rule": "first_n_feedback_recommended_actions_after_feedback_packet_ordering",
            "max_actions": action_limit,
            "source_recommended_action_count": len(feedback_actions),
            "selected_recommended_action_count": len(actions),
        },
        "multi_watch_matrix": matrix_summary(matrix),
        "agent_decision_brief": brief,
        "recommended_actions_for_agent": actions,
        "hard_rules": [
            "Do not ask the watch to stop or duty-cycle the microphone.",
            "Do not use operational upload/backlog chatter as primary visible copy.",
            "Use four short Drive watchface lines for normal center content.",
            "Use dynamic_face only for timely external context with enough visible copy.",
            "Treat protected local/safety wins as executor truth, not as a priority arms race.",
            "Keep feedback_key stable per semantic decision so later exports can teach Agent.",
        ],
    }
    if agent_work_order:
        handoff["agent_work_order"] = agent_work_order
    if agent_skill_execution_plan:
        handoff["agent_skill_execution_plan"] = agent_skill_execution_plan
    return handoff


def decision_authority_pack(
    *,
    source: str,
    regular_cycle: dict[str, Any] | None = None,
) -> dict[str, Any]:
    return {
        "schema_version": 1,
        "role": "agent_decision_authority_pack",
        "target": "agent",
        "source": source,
        "decision_authority": "Agent",
        "watch_role": "executor_only",
        "relationship": "boss_employee",
        "purpose": (
            "Give Agent the reusable decision contract for regular Drive payload "
            "planning while keeping the watch app as an executor with narrow live overlays."
        ),
        "agent_can_use_ai_to": [
            "synthesize_primary_watchface_copy_from_evidence",
            "set_payload_priority_freshness_and_feedback_key",
            "choose_drive_background_image_reference",
            "choose_next_field_protocol_focus",
            "update_standing_data_collection_directives",
            "turn_priority_feedback_into_next_payload_changes",
        ],
        "agent_decides": sorted(REQUIRED_AUTHORITY_AGENT_DECISIONS),
        "watch_executes": sorted(REQUIRED_AUTHORITY_WATCH_EXECUTIONS),
        "watch_may_overlay_only": sorted(REQUIRED_BETWEEN_CYCLE_OVERLAYS),
        "watch_must_report": sorted(REQUIRED_REGULAR_PLANNING_INPUTS),
        "watch_must_not": sorted(REQUIRED_REGULAR_WATCH_MUST_NOT),
        "regular_planning_cycle": regular_cycle or regular_planning_cycle_guidance(),
        "output_payload_contract": {
            "drive_path": "ClawHark/agent_face.json",
            "control_plane": "Drive",
            "executor_boundary": "execute_agent_with_jit_overlay_and_safety_feedback",
            "required_fields": sorted(REQUIRED_AUTHORITY_PAYLOAD_FIELDS),
            "validation_command": (
                "python3 skills/clawhark-watch/scripts/agent_payload_contract.py --file "
                "agent_face.json --strict"
            ),
            "minimum_visible_watchface_lines": agent_face_payload.MIN_WATCHFACE_LINES,
            "preferred_visible_watchface_lines": agent_face_payload.PREFERRED_WATCHFACE_LINES,
            "background_images": {
                "source": "Drive only",
                "never_bundle_or_hard_code": True,
            },
        },
        "feedback_contract": {
            "stable_feedback_key_rule": "stable per semantic Agent decision",
            "priority_feedback_schema_version": agent_face_payload.PRIORITY_FEEDBACK_SCHEMA_VERSION,
            "decision_signature_version": agent_face_payload.AGENT_FACE_DECISION_SIGNATURE_VERSION,
            "learn_from": [
                "selected_or_lost_to_local_outcomes",
                "priority_margin",
                "competing_mode",
                "competing_priority_source",
                "watchface_decision_trace_summary",
                "standing_directive_evidence",
            ],
        },
        "completion_gate": {
            "local_command_evidence": "agent_command_evidence.py --preset final-local-gate --strict",
            "field_protocol_validation": "agent_field_protocol.py --validate $FIELD_PROTOCOL_DIR --strict",
            "acceptance_replay": "agent_acceptance_verify.py --manifest $ACCEPTANCE_DIR/acceptance_manifest.json --strict",
            "device_install_evidence": "agent_final_install_evidence.py --probe-adb --tap-watchface --strict",
        },
    }


def validate_decision_authority_pack(pack: dict[str, Any]) -> dict[str, Any]:
    missing: dict[str, list[str]] = {}
    if pack.get("role") != "agent_decision_authority_pack":
        missing["role"] = ["agent_decision_authority_pack"]
    if pack.get("target") != "agent":
        missing["target"] = ["agent"]
    if pack.get("decision_authority") != "Agent":
        missing["decision_authority"] = ["Agent"]
    if pack.get("watch_role") != "executor_only":
        missing["watch_role"] = ["executor_only"]
    if pack.get("relationship") != "boss_employee":
        missing["relationship"] = ["boss_employee"]

    required_lists = {
        "agent_decides": REQUIRED_AUTHORITY_AGENT_DECISIONS,
        "watch_executes": REQUIRED_AUTHORITY_WATCH_EXECUTIONS,
        "watch_may_overlay_only": REQUIRED_BETWEEN_CYCLE_OVERLAYS,
        "watch_must_report": REQUIRED_REGULAR_PLANNING_INPUTS,
        "watch_must_not": REQUIRED_REGULAR_WATCH_MUST_NOT,
    }
    for field, required in required_lists.items():
        present = {str(item) for item in list_value(pack.get(field))}
        field_missing = sorted(required - present)
        if field_missing:
            missing[field] = field_missing

    cycle_check = validate_regular_planning_cycle(dict_value(pack.get("regular_planning_cycle")))
    if not cycle_check["ok"]:
        missing["regular_planning_cycle"] = sorted(cycle_check["missing"])

    payload = dict_value(pack.get("output_payload_contract"))
    if payload.get("drive_path") != "ClawHark/agent_face.json":
        missing["output_payload_contract.drive_path"] = ["ClawHark/agent_face.json"]
    if payload.get("control_plane") != "Drive":
        missing["output_payload_contract.control_plane"] = ["Drive"]
    if payload.get("executor_boundary") != "execute_agent_with_jit_overlay_and_safety_feedback":
        missing["output_payload_contract.executor_boundary"] = [
            "execute_agent_with_jit_overlay_and_safety_feedback"
        ]
    present_fields = {str(item) for item in list_value(payload.get("required_fields"))}
    missing_payload_fields = sorted(REQUIRED_AUTHORITY_PAYLOAD_FIELDS - present_fields)
    if missing_payload_fields:
        missing["output_payload_contract.required_fields"] = missing_payload_fields
    if "agent_payload_contract.py" not in str(payload.get("validation_command")):
        missing["output_payload_contract.validation_command"] = ["agent_payload_contract.py"]
    background = dict_value(payload.get("background_images"))
    if background.get("never_bundle_or_hard_code") is not True:
        missing["output_payload_contract.background_images.never_bundle_or_hard_code"] = ["true"]

    feedback = dict_value(pack.get("feedback_contract"))
    if "stable" not in str(feedback.get("stable_feedback_key_rule", "")).lower():
        missing["feedback_contract.stable_feedback_key_rule"] = ["stable feedback key rule"]
    if int_value(feedback.get("priority_feedback_schema_version")) != agent_face_payload.PRIORITY_FEEDBACK_SCHEMA_VERSION:
        missing["feedback_contract.priority_feedback_schema_version"] = [
            str(agent_face_payload.PRIORITY_FEEDBACK_SCHEMA_VERSION)
        ]
    if int_value(feedback.get("decision_signature_version")) != agent_face_payload.AGENT_FACE_DECISION_SIGNATURE_VERSION:
        missing["feedback_contract.decision_signature_version"] = [
            str(agent_face_payload.AGENT_FACE_DECISION_SIGNATURE_VERSION)
        ]

    gate = dict_value(pack.get("completion_gate"))
    for field, expected in {
        "local_command_evidence": "agent_command_evidence.py",
        "field_protocol_validation": "agent_field_protocol.py",
        "acceptance_replay": "agent_acceptance_verify.py",
        "device_install_evidence": "agent_final_install_evidence.py",
    }.items():
        if expected not in str(gate.get(field)):
            missing[f"completion_gate.{field}"] = [expected]

    return {
        "ok": not missing,
        "missing": missing,
    }


def agent_skill_pack(
    *,
    source: str,
    regular_cycle: dict[str, Any] | None = None,
    authority_pack: dict[str, Any] | None = None,
) -> dict[str, Any]:
    cycle = regular_cycle or regular_planning_cycle_guidance()
    return {
        "schema_version": 1,
        "role": "agent_skill_pack",
        "target": "agent",
        "source": source,
        "decision_authority": "Agent",
        "watch_role": "executor_only",
        "relationship": "boss_employee",
        "app_role": "executor_of_agent_decisions",
        "purpose": (
            "Give Agent named regular decision skills for turning uploaded "
            "watch evidence into the next Drive payload; the app executes the "
            "result and reports local truth."
        ),
        "authority_pack_role": dict_value(authority_pack).get(
            "role",
            "agent_decision_authority_pack",
        ),
        "scope_contract": {
            "source": "AGENT_EXECUTOR_TRACKER.md",
            "required_items": sorted(REQUIRED_AGENT_SCOPE_ITEMS),
            "rule": (
                "Every requested item 2-8 must be covered by at least one "
                "Agent-owned regular skill; the watch app remains executor-only."
            ),
        },
        "regular_planning_cycle": cycle,
        "skill_ids_required": sorted(REQUIRED_AGENT_SKILL_IDS),
        "scope_items_required": sorted(REQUIRED_AGENT_SCOPE_ITEMS),
        "watch_may_layer_only": sorted(REQUIRED_BETWEEN_CYCLE_OVERLAYS),
        "watch_must_not": sorted(REQUIRED_REGULAR_WATCH_MUST_NOT),
        "skills": [
            agent_regular_skill(
                "evidence_triage",
                [
                    "item_4_device_capability_layer",
                    "item_5_drive_sync_manifest",
                    "item_8_agent_feedback_loop",
                ],
                "Rank evidence quality, gaps, and next collection priorities before Agent writes a payload.",
                [
                    "sensor_quality_scores",
                    "data_completeness_matrix",
                    "drive_control_plane_integrity",
                    "priority_feedback_outcomes",
                    "watchface_decision_trace_summary",
                    "standing_directive_evidence",
                ],
                [
                    "ranked_evidence_gaps",
                    "next_collection_priorities",
                    "confidence_by_watch",
                    "payload_blockers_for_agent",
                ],
                [
                    "directive-sensor-quality-and-stress",
                    "directive-drive-integrity",
                    "directive-priority-learning",
                ],
                [
                    "missing_required_signals_shrink",
                    "standing_directive_rows_increase",
                    "payload_integrity_conflicts_absent",
                ],
            ),
            agent_regular_skill(
                "physiology_and_stress_interpreter",
                [
                    "item_6_personal_physiology_engine",
                    "item_7_movement_cycling_modes",
                ],
                "Interpret stress and recovery from physiology evidence while blocking exercise false positives.",
                [
                    "heart_rate",
                    "hrv_rmssd",
                    "ibi_acceptance",
                    "eda_if_available",
                    "sleep_recovery_context",
                    "physiology_baseline_and_recovery",
                    "movement_context",
                ],
                [
                    "stress_state",
                    "recovery_state",
                    "component_weights",
                    "confidence",
                    "do_not_show_stress_reason",
                ],
                [
                    "directive-sensor-quality-and-stress",
                    "watch5-hrv-stress",
                    "pixel-stress-capability",
                ],
                [
                    "hrv_scored_component_rows",
                    "physiology_confidence_positive_rows",
                    "physiology_fresh_signal_rows",
                    "physiology_component_score_rows",
                    "physiology_baseline_maturity",
                    "stress_exercise_blocked_rows",
                ],
            ),
            agent_regular_skill(
                "battery_survival_planner",
                [
                    "item_2_always_on_microphone",
                    "item_3_adaptive_battery_governor",
                ],
                "Tune non-microphone cadences toward the 16 hour target while preserving always-on microphone capture.",
                [
                    "battery_energy_model",
                    "battery_drain_samples",
                    "upload_cadence",
                    "sensor_cadence",
                    "display_refresh_cadence",
                    "mic_contract",
                    "mic_governor_preserved",
                    "mic_runtime_proven",
                ],
                [
                    "non_mic_cadence_plan",
                    "battery_pressure",
                    "expected_runtime_hours",
                    "mic_governor_preservation_assertion",
                    "runtime_mic_capture_requirement",
                    "mic_preservation_assertion",
                ],
                [
                    "directive-battery-survival",
                    "battery-16h-target",
                    "mic-always-on",
                ],
                [
                    "projected_runtime_hours_at_or_above_16",
                    "adaptive_battery_mic_always_on_false_absent",
                    "upload_cadence_adjusted_without_mic_duty_cycle",
                ],
            ),
            agent_regular_skill(
                "movement_cycling_zone2_coach",
                [
                    "item_7_movement_cycling_modes",
                    "item_8_agent_feedback_loop",
                ],
                "Choose cycling/Zone 2 payload focus when movement evidence says the user is riding.",
                [
                    "cycling_zone2_and_false_positive_risk",
                    "heart_rate",
                    "steps",
                    "distance",
                    "calories",
                    "activity_transition",
                    "motion_rate",
                ],
                [
                    "cycling_state",
                    "zone_2_target_band",
                    "exact_hr_display_request",
                    "stress_suppression_reason",
                    "false_positive_questions",
                ],
                [
                    "field-cycling-zone-2",
                    "directive-movement-cycling-zone2",
                    "watch5-priority-smoke-dynamic-selected",
                ],
                [
                    "trusted_cycling_rows",
                    "zone2_runtime_proven",
                    "stress_exercise_blocked_rows",
                ],
            ),
            agent_regular_skill(
                "drive_payload_composer",
                [
                    "item_5_drive_sync_manifest",
                    "item_8_agent_feedback_loop",
                ],
                "Compose the next Drive Agent Face payload from Agent's chosen priorities and visible copy.",
                [
                    "priority_feedback_outcomes",
                    "output_payload_contract",
                    "active_command_manifest",
                    "drive_background_image_reference",
                    "standing_data_collection_directives",
                    "agent_decision_brief",
                ],
                [
                    "agent_face_json",
                    "watchface_lines",
                    "priority",
                    "priority_reason",
                    "feedback_key",
                    "payload_fingerprint",
                    "active_command_manifest_ready",
                    "background_image_reference",
                ],
                [
                    "field-drive-background-contract",
                    "watch5-root-selected-drive",
                    "watch5-priority-smoke-root-selected",
                ],
                [
                    "payload_fingerprint_verified_true",
                    "active_command_manifest_status_ready",
                    "agent_face_control_plane_verified_true",
                    "watchface_lines_visible_count",
                ],
            ),
            agent_regular_skill(
                "multi_watch_capability_router",
                [
                    "item_4_device_capability_layer",
                    "item_6_personal_physiology_engine",
                    "item_8_agent_feedback_loop",
                ],
                "Route decisions to Pixel and Watch5 according to each watch's proven capability surface.",
                [
                    "multi_watch_readiness_matrix",
                    "pixel_watch_capabilities",
                    "samsung_watch5_pro_capabilities",
                    "sensor_quality_scores",
                    "data_completeness_matrix",
                ],
                [
                    "per_watch_payload_notes",
                    "capability_specific_questions",
                    "watch5_hrv_requirements",
                    "pixel_fallback_requirements",
                ],
                [
                    "directive-watch-capability-router",
                    "watch5-hrv-runtime",
                    "pixel-family-runtime",
                ],
                [
                    "pixel_and_watch5_family_cards_present",
                    "watch5_hrv_rows_proven_when_required",
                    "capability_specific_missing_signals_reported",
                ],
            ),
        ],
        "completion_gate": {
            "field_protocol_validation": "agent_field_protocol.py --validate $FIELD_PROTOCOL_DIR --strict",
            "acceptance_replay": "agent_acceptance_verify.py --manifest $ACCEPTANCE_DIR/acceptance_manifest.json --strict",
            "completion_audit": "agent_completion_audit.py --pipeline-dir $PIPELINE_DIR --strict",
        },
    }


def agent_regular_skill(
    skill_id: str,
    covers_items: list[str],
    purpose: str,
    inputs: list[str],
    outputs: list[str],
    feedback_keys: list[str],
    success_evidence: list[str],
) -> dict[str, Any]:
    return {
        "id": skill_id,
        "role": "agent_regular_decision_skill",
        "target": "agent",
        "decision_authority": "Agent",
        "watch_role": "executor_only",
        "cadence": {
            "mode": "regular_drive_payload_cycle",
            "source": "agent_regular_planning_cycle",
            "minimum_minutes": 15,
            "preferred_minutes": 30,
        },
        "not_just_in_time": True,
        "app_execution_boundary": "execute_agent_with_jit_overlay_and_safety_feedback",
        "covers_items": covers_items,
        "purpose": purpose,
        "inputs": inputs,
        "outputs": outputs,
        "forbidden": sorted(REQUIRED_SKILL_FORBIDDEN),
        "feedback_keys": feedback_keys,
        "success_evidence": success_evidence,
    }


def validate_agent_skill_pack(pack: dict[str, Any]) -> dict[str, Any]:
    missing: dict[str, list[str]] = {}
    if pack.get("role") != "agent_skill_pack":
        missing["role"] = ["agent_skill_pack"]
    if pack.get("target") != "agent":
        missing["target"] = ["agent"]
    if pack.get("decision_authority") != "Agent":
        missing["decision_authority"] = ["Agent"]
    if pack.get("watch_role") != "executor_only":
        missing["watch_role"] = ["executor_only"]
    if pack.get("relationship") != "boss_employee":
        missing["relationship"] = ["boss_employee"]
    if pack.get("app_role") != "executor_of_agent_decisions":
        missing["app_role"] = ["executor_of_agent_decisions"]
    if pack.get("authority_pack_role") != "agent_decision_authority_pack":
        missing["authority_pack_role"] = ["agent_decision_authority_pack"]

    scope_contract = dict_value(pack.get("scope_contract"))
    contract_items = {str(item) for item in list_value(scope_contract.get("required_items"))}
    missing_contract_items = sorted(REQUIRED_AGENT_SCOPE_ITEMS - contract_items)
    if missing_contract_items:
        missing["scope_contract.required_items"] = missing_contract_items
    if "watch app remains executor-only" not in str(scope_contract.get("rule")):
        missing["scope_contract.rule"] = ["watch app remains executor-only"]

    cycle_check = validate_regular_planning_cycle(dict_value(pack.get("regular_planning_cycle")))
    if not cycle_check["ok"]:
        missing["regular_planning_cycle"] = sorted(cycle_check["missing"])

    present_skill_ids = {
        str(skill.get("id"))
        for skill in list_value(pack.get("skills"))
        if isinstance(skill, dict)
    }
    missing_skill_ids = sorted(REQUIRED_AGENT_SKILL_IDS - present_skill_ids)
    if missing_skill_ids:
        missing["skills"] = missing_skill_ids
    required_ids = {str(item) for item in list_value(pack.get("skill_ids_required"))}
    missing_required_ids = sorted(REQUIRED_AGENT_SKILL_IDS - required_ids)
    if missing_required_ids:
        missing["skill_ids_required"] = missing_required_ids
    required_scope_items = {str(item) for item in list_value(pack.get("scope_items_required"))}
    missing_required_scope_items = sorted(REQUIRED_AGENT_SCOPE_ITEMS - required_scope_items)
    if missing_required_scope_items:
        missing["scope_items_required"] = missing_required_scope_items

    allowed_layers = {str(item) for item in list_value(pack.get("watch_may_layer_only"))}
    missing_layers = sorted(REQUIRED_BETWEEN_CYCLE_OVERLAYS - allowed_layers)
    if missing_layers:
        missing["watch_may_layer_only"] = missing_layers
    must_not = {str(item) for item in list_value(pack.get("watch_must_not"))}
    missing_must_not = sorted(REQUIRED_REGULAR_WATCH_MUST_NOT - must_not)
    if missing_must_not:
        missing["watch_must_not"] = missing_must_not

    covered_items: set[str] = set()
    for skill in list_value(pack.get("skills")):
        if not isinstance(skill, dict):
            missing.setdefault("skills.invalid", []).append("skill must be object")
            continue
        skill_id = str(skill.get("id") or "missing_id")
        if skill.get("role") != "agent_regular_decision_skill":
            missing[f"skills.{skill_id}.role"] = ["agent_regular_decision_skill"]
        if skill.get("target") != "agent":
            missing[f"skills.{skill_id}.target"] = ["agent"]
        if skill.get("decision_authority") != "Agent":
            missing[f"skills.{skill_id}.decision_authority"] = ["Agent"]
        if skill.get("watch_role") != "executor_only":
            missing[f"skills.{skill_id}.watch_role"] = ["executor_only"]
        cadence = dict_value(skill.get("cadence"))
        if cadence.get("mode") != "regular_drive_payload_cycle":
            missing[f"skills.{skill_id}.cadence.mode"] = ["regular_drive_payload_cycle"]
        if cadence.get("source") != "agent_regular_planning_cycle":
            missing[f"skills.{skill_id}.cadence.source"] = [
                "agent_regular_planning_cycle"
            ]
        if skill.get("not_just_in_time") is not True:
            missing[f"skills.{skill_id}.not_just_in_time"] = ["true"]
        if (
            skill.get("app_execution_boundary")
            != "execute_agent_with_jit_overlay_and_safety_feedback"
        ):
            missing[f"skills.{skill_id}.app_execution_boundary"] = [
                "execute_agent_with_jit_overlay_and_safety_feedback"
            ]
        covers_items = {str(item) for item in list_value(skill.get("covers_items"))}
        covered_items.update(covers_items)
        if not covers_items:
            missing[f"skills.{skill_id}.covers_items"] = ["non-empty list"]
        unknown_items = sorted(covers_items - REQUIRED_AGENT_SCOPE_ITEMS)
        if unknown_items:
            missing[f"skills.{skill_id}.covers_items.unknown"] = unknown_items
        for field in ("inputs", "outputs", "feedback_keys", "success_evidence"):
            if not list_value(skill.get(field)):
                missing[f"skills.{skill_id}.{field}"] = ["non-empty list"]
        forbidden = {str(item) for item in list_value(skill.get("forbidden"))}
        missing_forbidden = sorted(REQUIRED_SKILL_FORBIDDEN - forbidden)
        if missing_forbidden:
            missing[f"skills.{skill_id}.forbidden"] = missing_forbidden
    missing_covered_scope_items = sorted(REQUIRED_AGENT_SCOPE_ITEMS - covered_items)
    if missing_covered_scope_items:
        missing["skills.coverage"] = missing_covered_scope_items

    gate = dict_value(pack.get("completion_gate"))
    for field, expected in {
        "field_protocol_validation": "agent_field_protocol.py",
        "acceptance_replay": "agent_acceptance_verify.py",
        "completion_audit": "agent_completion_audit.py",
    }.items():
        if expected not in str(gate.get(field)):
            missing[f"completion_gate.{field}"] = [expected]

    return {
        "ok": not missing,
        "missing": missing,
    }


def agent_decision_brief(
    feedback: dict[str, Any],
    matrix: dict[str, Any] | None,
    dashboard: dict[str, Any] | None,
    feedback_actions: list[Any],
    max_actions: int,
) -> dict[str, Any]:
    dashboard_value = dict_value(dashboard)
    dashboard_actions = dashboard_action_summaries(dashboard_value, max_actions)
    focus = dashboard_actions or feedback_action_summaries(feedback_actions, max_actions)
    return {
        "schema_version": 1,
        "role": "agent_decision_brief",
        "target": "agent",
        "decision_authority": "Agent",
        "watch_role": "executor_only",
        "relationship": "Agent is the boss; the watch app is the employee/executor.",
        "decision_boundary": {
            "agent_decides": [
                "primary_watchface_copy",
                "priority_and_tie_breaks",
                "drive_background_image_reference",
                "payload_expiry_and_feedback_key",
                "next_field_protocol_focus",
                "standing_data_collection_directives",
            ],
            "watch_executes": [
                "drive_agent_face_payload",
                "sensor_capture_and_upload",
                "complication_refresh",
                "drive_background_image_download",
            ],
            "watch_may_overlay_only": [
                "microphone_recorder_safety",
                "no_contact_or_stale_sensor_truth",
                "cycling_zone_2",
                "acute_physiology",
                "battery_survival",
                "delivery_integrity",
            ],
            "watch_must_report": [
                "local_overlay_reason",
                "sensor_freshness",
                "payload_integrity_result",
                "priority_feedback_outcome",
            ],
            "watch_must_not": [
                "invent_primary_display_plan",
                "stop_or_duty_cycle_microphone",
                "show_operational_chatter_as_primary_content",
                "replace_agent_priority_with_local_preference",
            ],
        },
        "planning_inputs": {
            "feedback_packet_present": bool(feedback),
            "multi_watch_matrix_present": matrix is not None,
            "intelligence_dashboard_present": bool(dashboard_value),
            "dashboard_status": dashboard_value.get("overall_status"),
            "dashboard_ready_for_planning": bool(
                dashboard_value.get("overall_ready_for_agent_planning")
            ),
            "primary_watch": dashboard_value.get("primary_watch"),
            "matrix_overall_ready": dict_value(matrix).get("overall_ready") if matrix else None,
            "feedback_readiness_status": dict_value(feedback.get("readiness")).get("status"),
        },
        "dashboard_item_reports": dashboard_item_reports(dashboard_value),
        "watch_situation": watch_situation(dashboard_value),
        "next_payload_focus": focus,
        "drive_payload_guidance": merged_drive_payload_guidance(dashboard_value, focus),
        "regular_planning_cycle": regular_planning_cycle_guidance(),
    }


def dashboard_action_summaries(dashboard: dict[str, Any], max_actions: int) -> list[dict[str, Any]]:
    actions = []
    for item in list_value(dashboard.get("recommended_agent_actions"))[: max(0, max_actions)]:
        if not isinstance(item, dict):
            continue
        actions.append(
            {
                "source": "agent_intelligence_dashboard",
                "source_item": item.get("source_item"),
                "priority": item.get("priority"),
                "target": item.get("target"),
                "action": item.get("action"),
            }
        )
    return actions


def feedback_action_summaries(actions: list[Any], max_actions: int) -> list[dict[str, Any]]:
    return [
        {
            "source": "agent_feedback_packet",
            "priority": "medium",
            "target": "agent",
            "action": str(action),
        }
        for action in actions[: max(0, max_actions)]
    ]


def dashboard_item_reports(dashboard: dict[str, Any]) -> list[dict[str, Any]]:
    reports = []
    for report in list_value(dashboard.get("item_reports")):
        if not isinstance(report, dict):
            continue
        reports.append(
            {
                "id": report.get("id"),
                "title": report.get("title"),
                "status": report.get("status"),
                "detail": report.get("detail"),
            }
        )
    return reports


def watch_situation(dashboard: dict[str, Any]) -> list[dict[str, Any]]:
    watches = []
    for watch in list_value(dashboard.get("watches")):
        if not isinstance(watch, dict):
            continue
        physiology = dict_value(watch.get("physiology"))
        cycling = dict_value(watch.get("cycling"))
        battery = dict_value(watch.get("battery_energy"))
        drive = dict_value(watch.get("drive_control_plane"))
        completeness = dict_value(watch.get("data_completeness"))
        sensor = dict_value(watch.get("sensor_quality"))
        watches.append(
            {
                "label": watch.get("label"),
                "family": watch.get("family"),
                "ready": bool(watch.get("ready")),
                "sensor_scores": dict_value(sensor.get("scores")),
                "missing_required_signals": list_value(
                    completeness.get("missing_required_signals")
                ),
                "physiology": {
                    "status": physiology.get("status"),
                    "baseline_maturity": physiology.get("baseline_maturity"),
                    "baseline_maturity_score": physiology.get("baseline_maturity_score"),
                    "calibration_state": physiology.get("calibration_state"),
                    "accepted_hrv_rows": physiology.get("accepted_hrv_rows"),
                    "hrv_scored_component_rows": physiology.get("hrv_scored_component_rows"),
                    "eda_context": dict_value(physiology.get("eda_context")),
                    "sleep_recovery_context": dict_value(
                        physiology.get("sleep_recovery_context")
                    ),
                    "movement_context": dict_value(physiology.get("movement_context")),
                },
                "cycling": {
                    "zone2_runtime_proven": bool(cycling.get("zone2_runtime_proven")),
                    "false_positive_risk": cycling.get("false_positive_risk"),
                    "trusted_cycling_rows": cycling.get("trusted_cycling_rows"),
                    "evidence_channels": dict_value(cycling.get("evidence_channels")),
                    "stress_exercise_blocked_rows": cycling.get(
                        "stress_exercise_blocked_rows"
                    ),
                },
                "battery": {
                    "status": battery.get("status"),
                    "target_runtime_hours": battery.get("target_runtime_hours"),
                    "projected_runtime_hours": battery.get("projected_runtime_hours"),
                    "pressure": battery.get("pressure"),
                    "mic_governor_preserved": bool(battery.get("mic_governor_preserved")),
                    "mic_runtime_proven": bool(battery.get("mic_runtime_proven")),
                    "mic_runtime_blockers": list_value(battery.get("mic_runtime_blockers")),
                    "mic_preserved": bool(battery.get("mic_preserved")),
                },
                "drive_control_plane": {
                    "status": drive.get("status"),
                    "agent_face_control_plane_verified_true": drive.get(
                        "agent_face_control_plane_verified_true"
                    ),
                    "payload_fingerprint_verified_true": drive.get(
                        "payload_fingerprint_verified_true"
                    ),
                    "standing_directive_rows": drive.get("standing_directive_rows"),
                    "standing_directive_names": dict_value(
                        drive.get("standing_directive_names")
                    ),
                    "standing_directive_required_signals": dict_value(
                        drive.get("standing_directive_required_signals")
                    ),
                    "standing_directive_feedback_keys": dict_value(
                        drive.get("standing_directive_feedback_keys")
                    ),
                    "background_or_agent_face_evidence": bool(
                        drive.get("background_or_agent_face_evidence")
                    ),
                },
            }
        )
    return watches


def fallback_drive_payload_guidance(actions: list[dict[str, Any]]) -> dict[str, Any]:
    return {
        "drive_path": "ClawHark/agent_face.json",
        "decision_authority": "Agent",
        "watch_role": "executor_only",
        "control_plane": "Drive",
        "executor_boundary": "execute_agent_with_jit_overlay_and_safety_feedback",
        "required_payload_fields": [
            "decision_authority",
            "watch_role",
            "control_plane",
            "executor_boundary",
            "payload_schema_version",
            "decision_id",
            "decision_epoch_ms",
            "expires_at_ms",
            "payload_fingerprint",
            "headline",
            "message",
            "updated_at_ms",
            "watchface_lines",
            "priority",
            "priority_reason",
            "feedback_key",
            "standing_directives",
        ],
        "required_integrity_fields": [
            "payload_schema_version",
            "decision_id",
            "decision_epoch_ms",
            "expires_at_ms",
            "payload_fingerprint",
        ],
        "watchface_lines": {
            "min_distinct_lines": agent_face_payload.MIN_WATCHFACE_LINES,
            "preferred_lines": agent_face_payload.PREFERRED_WATCHFACE_LINES,
            "max_lines": agent_face_payload.MAX_WATCHFACE_LINES,
            "max_chars_per_line": agent_face_payload.MAX_WATCHFACE_LINE_CHARS,
        },
        "background_images": {
            "source": "Drive only",
            "field": "background_image",
            "never_bundle_in_app": True,
        },
        "standing_directives": {
            **standing_directives_guidance(),
            "cadence_is_regular_not_just_in_time": True,
            "watch_role": "execute_and_report_evidence",
            "agent_role": "choose_priorities_and_adjust_next_payload",
        },
        "recommended_payload_focus": [
            action.get("action") for action in actions if action.get("action")
        ],
        "validation_command": (
            "python3 skills/clawhark-watch/scripts/agent_payload_contract.py --file "
            "agent_face.json --strict"
        ),
    }


def regular_planning_cycle_guidance() -> dict[str, Any]:
    return {
        "schema_version": 1,
        "role": "agent_regular_planning_cycle",
        "decision_authority": "Agent",
        "watch_role": "executor_only",
        "agent_is_not_just_in_time": True,
        "watch_jit_overlay_limited": True,
        "cadence": {
            "planning_mode": "regular_drive_payload_updates",
            "preferred_payload_refresh_minutes": 30,
            "minimum_payload_refresh_minutes": 15,
            "default_payload_ttl_ms": agent_face_payload.DEFAULT_AGENT_PAYLOAD_TTL_MS,
            "max_payload_ttl_ms": agent_face_payload.MAX_AGENT_PAYLOAD_TTL_MS,
        },
        "agent_decides_regularly": [
            "primary_watchface_copy",
            "priority_and_tie_breaks",
            "drive_background_image_reference",
            "payload_expiry_and_feedback_key",
            "next_field_protocol_focus",
            "standing_data_collection_directives",
        ],
        "agent_uses_inputs": sorted(REQUIRED_REGULAR_PLANNING_INPUTS),
        "watch_reports_for_next_cycle": sorted(REQUIRED_REGULAR_PLANNING_INPUTS),
        "watch_executes_each_cycle": sorted(REQUIRED_REGULAR_WATCH_ACTIONS),
        "watch_may_act_between_cycles": sorted(REQUIRED_BETWEEN_CYCLE_OVERLAYS),
        "watch_must_not_between_cycles": sorted(REQUIRED_REGULAR_WATCH_MUST_NOT),
        "payload_update_contract": {
            "drive_path": "ClawHark/agent_face.json",
            "validation_command": (
                "python3 skills/clawhark-watch/scripts/agent_payload_contract.py --file "
                "agent_face.json --strict"
            ),
            "feedback_key_rule": "stable per semantic Agent decision",
            "background_rule": "Drive reference only; never bundled or hard-coded in the app",
            "microphone_rule": "Agent must never request microphone duty cycling",
        },
    }


def validate_regular_planning_cycle(cycle: dict[str, Any]) -> dict[str, Any]:
    missing: dict[str, list[str]] = {}
    if cycle.get("role") != "agent_regular_planning_cycle":
        missing["role"] = ["agent_regular_planning_cycle"]
    if cycle.get("decision_authority") != "Agent":
        missing["decision_authority"] = ["Agent"]
    if cycle.get("watch_role") != "executor_only":
        missing["watch_role"] = ["executor_only"]
    if cycle.get("agent_is_not_just_in_time") is not True:
        missing["agent_is_not_just_in_time"] = ["true"]
    if cycle.get("watch_jit_overlay_limited") is not True:
        missing["watch_jit_overlay_limited"] = ["true"]

    cadence = dict_value(cycle.get("cadence"))
    if cadence.get("planning_mode") != "regular_drive_payload_updates":
        missing["cadence.planning_mode"] = ["regular_drive_payload_updates"]
    preferred = int_value(cadence.get("preferred_payload_refresh_minutes"))
    minimum = int_value(cadence.get("minimum_payload_refresh_minutes"))
    default_ttl = int_value(cadence.get("default_payload_ttl_ms"))
    max_ttl = int_value(cadence.get("max_payload_ttl_ms"))
    if not (minimum > 0 and preferred >= minimum and max_ttl >= default_ttl > 0):
        missing["cadence"] = ["positive refresh minutes and ttl bounds"]

    required_lists = {
        "agent_uses_inputs": REQUIRED_REGULAR_PLANNING_INPUTS,
        "watch_reports_for_next_cycle": REQUIRED_REGULAR_PLANNING_INPUTS,
        "watch_executes_each_cycle": REQUIRED_REGULAR_WATCH_ACTIONS,
        "watch_may_act_between_cycles": REQUIRED_BETWEEN_CYCLE_OVERLAYS,
        "watch_must_not_between_cycles": REQUIRED_REGULAR_WATCH_MUST_NOT,
    }
    for field, required in required_lists.items():
        present = {str(item) for item in list_value(cycle.get(field))}
        field_missing = sorted(required - present)
        if field_missing:
            missing[field] = field_missing

    payload = dict_value(cycle.get("payload_update_contract"))
    if payload.get("drive_path") != "ClawHark/agent_face.json":
        missing["payload_update_contract.drive_path"] = ["ClawHark/agent_face.json"]
    if "agent_payload_contract.py" not in str(payload.get("validation_command")):
        missing["payload_update_contract.validation_command"] = ["agent_payload_contract.py"]
    if "microphone" not in str(payload.get("microphone_rule", "")).lower():
        missing["payload_update_contract.microphone_rule"] = ["microphone rule"]

    return {
        "ok": not missing,
        "missing": missing,
    }


def standing_directives_guidance() -> dict[str, Any]:
    canonical = agent_face_payload.default_standing_directives()
    return {
        "required_names": list(agent_face_payload.REQUIRED_STANDING_DIRECTIVES),
        "required_feedback_keys": [
            directive["feedback_key"]
            for directive in canonical
            if isinstance(directive.get("feedback_key"), str)
        ],
        "required_signals_by_name": {
            directive["name"]: list_value(directive.get("required_signals"))
            for directive in canonical
            if isinstance(directive.get("name"), str)
        },
        "canonical_directives": [
            {
                "name": directive.get("name"),
                "priority": directive.get("priority"),
                "cadence_minutes": directive.get("cadence_minutes"),
                "feedback_key": directive.get("feedback_key"),
                "required_signals": list_value(directive.get("required_signals")),
            }
            for directive in canonical
        ],
        "watch_reports": [
            "standing_directive_names",
            "standing_directive_required_signals",
            "standing_directive_feedback_keys",
        ],
    }


def merged_drive_payload_guidance(
    dashboard: dict[str, Any],
    actions: list[dict[str, Any]],
) -> dict[str, Any]:
    merged = fallback_drive_payload_guidance(actions)
    incoming = dict_value(dashboard.get("drive_payload_guidance"))
    for key, value in incoming.items():
        if isinstance(value, dict) and isinstance(merged.get(key), dict):
            nested = dict_value(merged.get(key)).copy()
            nested.update(value)
            merged[key] = nested
        elif value not in (None, "", []):
            merged[key] = value
    return merged


def matrix_summary(matrix: dict[str, Any] | None) -> dict[str, Any] | None:
    if matrix is None:
        return None
    return {
        "overall_ready": bool(matrix.get("overall_ready")),
        "families_present": list_value(matrix.get("families_present")),
        "missing_required_families": list_value(matrix.get("missing_required_families")),
        "failed_watches": list_value(matrix.get("failed_watches")),
        "watch_status": [
            {
                "label": watch.get("label"),
                "family": watch.get("family"),
                "ready": bool(watch.get("ready")),
                "failed_checks": [
                    check.get("name")
                    for check in list_value(watch.get("checks"))
                    if isinstance(check, dict) and check.get("status") == "fail"
                ],
                "warning_checks": [
                    check.get("name")
                    for check in list_value(watch.get("checks"))
                    if isinstance(check, dict) and check.get("status") == "warn"
                ],
            }
            for watch in list_value(matrix.get("watches"))
            if isinstance(watch, dict)
        ],
    }


def render_markdown(handoff: dict[str, Any]) -> str:
    matrix = handoff.get("multi_watch_matrix")
    brief = dict_value(handoff.get("agent_decision_brief"))
    planning = dict_value(brief.get("planning_inputs"))
    lines = [
        "# Agent Watch Planning Handoff",
        "",
        "Agent decides what to show. The watch app executes the Drive-backed plan and only overlays live local truth.",
        "",
        "## Output",
        "",
        "- Write one valid JSON object to `ClawHark/agent_face.json`.",
        f"- Use {handoff['output_contract']['watchface_lines']['preferred_lines']} short `watchface_lines`; minimum is {handoff['output_contract']['watchface_lines']['min_distinct_lines']}.",
        "- Include `payload_schema_version`, `decision_id`, `decision_epoch_ms`, `expires_at_ms`, and `payload_fingerprint` so the executor can verify provenance.",
        "- Include `updated_at_ms`, `priority`, `priority_reason`, and a stable `feedback_key`.",
        "- Include `standing_directives` so Agent can set regular evidence priorities between payload refreshes.",
        "- Put background images in Drive and reference them with `background_image`; never hard-code them in the app.",
        "",
        "## Current Executor Evidence",
        "",
        f"- Readiness: {dict_value(handoff['executor_evidence'].get('readiness')).get('status')}",
        f"- Microphone: {dict_value(dict_value(handoff['executor_evidence'].get('capabilities')).get('microphone')).get('status')}",
        f"- HRV: {dict_value(dict_value(handoff['executor_evidence'].get('capabilities')).get('hrv')).get('status')}",
        f"- Drive: {dict_value(dict_value(handoff['executor_evidence'].get('capabilities')).get('drive')).get('status')}",
    ]
    if matrix is not None:
        lines += [
            f"- Multi-watch ready: {'yes' if matrix.get('overall_ready') else 'no'}",
            f"- Families present: {', '.join(matrix.get('families_present') or []) or 'none'}",
        ]
    lines += [
        "",
        "## Agent Decision Brief",
        "",
        "- Authority: Agent chooses the primary watchface content and next Drive payload.",
        "- Executor: the watch executes the Drive payload and reports local overlays back.",
        f"- Dashboard present: {'yes' if planning.get('intelligence_dashboard_present') else 'no'}",
        f"- Dashboard status: {planning.get('dashboard_status') or 'unknown'}",
        f"- Ready for planning: {'yes' if planning.get('dashboard_ready_for_planning') else 'no'}",
        f"- Regular Agent skills: {len(list_value(dict_value(handoff.get('agent_skill_pack')).get('skills')))}",
    ]
    for watch in list_value(brief.get("watch_situation")):
        physiology = dict_value(watch.get("physiology"))
        cycling = dict_value(watch.get("cycling"))
        lines.append(
            f"- {watch.get('label')}: physiology={physiology.get('baseline_maturity')}, "
            f"hrv_rows={physiology.get('accepted_hrv_rows')}, "
            f"zone2={'yes' if cycling.get('zone2_runtime_proven') else 'no'}"
        )
    lines += [
        "",
        "## Actions For Agent",
        "",
    ]
    lines.extend(f"- {action}" for action in handoff["recommended_actions_for_agent"])
    work_order = dict_value(handoff.get("agent_work_order"))
    if work_order:
        regular_cycle = dict_value(work_order.get("regular_cycle_contract"))
        lines += [
            "",
            "## Regular-Cycle Work Order",
            "",
            f"- Source plan: {work_order.get('source_plan_role')} / {work_order.get('source_plan_status')}",
            f"- Control plane: {work_order.get('control_plane')}",
            f"- Required actions: {work_order.get('source_required_action_count')}",
            f"- Action tasks: {work_order.get('action_task_count')}",
            f"- Schedule batches: {work_order.get('schedule_batch_count')}",
            f"- Output control plane: {regular_cycle.get('output_control_plane')}",
            f"- Agent skills: {', '.join(list_value(regular_cycle.get('skill_ids'))) or 'none'}",
            f"- Feedback keys: {len(list_value(regular_cycle.get('feedback_keys')))}",
            f"- Directive keys: {len(list_value(regular_cycle.get('directive_feedback_keys')))}",
        ]
    skill_execution_plan = dict_value(handoff.get("agent_skill_execution_plan"))
    if skill_execution_plan:
        lines += [
            "",
            "## Skill Execution Plan",
            "",
            f"- Skill invocations: {skill_execution_plan.get('skill_invocation_count')}",
            f"- Covered actions: {skill_execution_plan.get('covered_action_count')}",
            f"- Deferred actions: {skill_execution_plan.get('deferred_action_count')}",
            f"- Agent skills: {', '.join(list_value(skill_execution_plan.get('skill_ids'))) or 'none'}",
        ]
    return "\n".join(lines)


def dict_value(value: Any) -> dict[str, Any]:
    return value if isinstance(value, dict) else {}


def list_value(value: Any) -> list[Any]:
    return value if isinstance(value, list) else []


def int_value(value: Any) -> int:
    if isinstance(value, bool):
        return int(value)
    if isinstance(value, int):
        return value
    if isinstance(value, float):
        return int(value)
    try:
        return int(str(value))
    except (TypeError, ValueError):
        return 0


if __name__ == "__main__":
    raise SystemExit(main(sys.argv[1:]))
