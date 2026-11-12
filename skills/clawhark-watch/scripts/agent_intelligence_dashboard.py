#!/usr/bin/env python3
"""Build the Agent intelligence dashboard from watch executor evidence."""

from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path
from typing import Any


SCRIPT_DIR = Path(__file__).resolve().parent
if str(SCRIPT_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPT_DIR))

import agent_handoff  # noqa: E402
import agent_face_payload  # noqa: E402
import agent_battery_simulation  # noqa: E402
import agent_field_proof_contract  # noqa: E402
import agent_watchface_trace  # noqa: E402
import multi_watch_readiness  # noqa: E402


PASS = "pass"
WARN = "warn"
FAIL = "fail"
NOT_REQUIRED = "not_required"
AGENT_FACE_BACKGROUND_KIND_KEYS = ("agent_face_background", "AgentFaceBackground")
AGENT_FACE_BACKGROUND_DOWNLOAD_OPERATIONS = (
    "agent_face_background_download",
    "agent_face_file_download",
    "agent_face_download",
)
WATCH5_MAX_HEALTH_EVENTS_PER_HOUR = 300.0
WATCH5_MAX_HEALTH_BYTES_PER_HOUR = 1_000_000.0
MAX_MIC_CONTINUITY_GAP_MS = 15 * 60 * 1000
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
AGENT_FACE_PAYLOAD_COMPACTION_EVENT_TYPES = (
    "agent_update_bundle",
    "dynamic_face",
    "complication_insight",
)
FIELD_PROOF_SOURCE_TRACKER = agent_field_proof_contract.FIELD_PROOF_SOURCE_TRACKER
FIELD_PROOF_EXPECTED_IDS = agent_field_proof_contract.FIELD_PROOF_REQUIREMENT_IDS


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
        "--pipeline-dir",
        type=Path,
        help="Read manifest.json and per-watch summaries from a agent_export_pipeline.py output directory.",
    )
    parser.add_argument("--primary", help="Primary watch label for Agent action ordering.")
    parser.add_argument("--format", choices=("json", "markdown"), default="json")
    parser.add_argument("--strict", action="store_true", help="Exit non-zero when any item report fails.")
    args = parser.parse_args(argv)

    if args.pipeline_dir:
        dashboard = build_from_pipeline(args.pipeline_dir, args.primary)
    else:
        if not args.watch:
            parser.error("at least one --watch LABEL=SOURCE or --pipeline-dir is required")
        dashboard = build_from_watch_specs(args.watch, args.summary_json, args.primary)
    if args.format == "markdown":
        print(render_markdown(dashboard))
    else:
        print(json.dumps(dashboard, indent=2, sort_keys=True))
    return 1 if args.strict and dashboard["overall_status"] == FAIL else 0


def build_from_pipeline(pipeline_dir: Path, primary_label: str | None = None) -> dict[str, Any]:
    manifest = load_json(pipeline_dir / "manifest.json")
    matrix_path = resolve_artifact(pipeline_dir, dict_value(manifest.get("artifacts")).get("multi_watch_readiness_json"))
    handoff_path = resolve_artifact(pipeline_dir, dict_value(manifest.get("artifacts")).get("agent_handoff_json"))
    battery_simulation_path = resolve_artifact(
        pipeline_dir,
        dict_value(manifest.get("artifacts")).get("agent_battery_simulation_json"),
    )
    matrix = load_json(matrix_path) if matrix_path.is_file() else None
    handoff = load_json(handoff_path) if handoff_path.is_file() else None
    battery_simulation = load_json(battery_simulation_path) if battery_simulation_path.is_file() else None
    watches: list[dict[str, Any]] = []
    for item in list_value(manifest.get("watches")):
        if not isinstance(item, dict):
            continue
        summary_path = resolve_artifact(pipeline_dir, item.get("summary_json"))
        summary = load_json(summary_path)
        watches.append(
            {
                "label": str(item.get("label") or summary_path.stem),
                "family": str(item.get("family") or infer_family_from_summary(item.get("label"), summary)),
                "source": str(item.get("source") or summary_path),
                "ready": bool(item.get("ready")),
                "summary": summary,
            }
        )
    selected_primary = primary_label or manifest.get("primary_watch")
    return build_dashboard(
        watches=watches,
        matrix=matrix,
        handoff=handoff,
        primary_label=str(selected_primary) if selected_primary else None,
        source={"kind": "pipeline", "path": str(pipeline_dir)},
        battery_simulation=battery_simulation,
    )


def build_from_watch_specs(
    watch_specs: list[str],
    summary_json: bool,
    primary_label: str | None = None,
) -> dict[str, Any]:
    watch_reports: list[dict[str, Any]] = []
    watches: list[dict[str, Any]] = []
    for spec in watch_specs:
        label, source = multi_watch_readiness.parse_watch_spec(spec)
        summary = multi_watch_readiness.load_summary(source, summary_json)
        report = multi_watch_readiness.build_watch_report(label, source, summary)
        watch_reports.append(report)
        watches.append(
            {
                "label": label,
                "family": report["family"],
                "source": str(source),
                "ready": bool(report["ready"]),
                "summary": summary,
            }
        )
    matrix = multi_watch_readiness.build_matrix(watch_reports, [])
    battery_simulation = agent_battery_simulation.build_simulation(
        watches=watches,
        source={"kind": "watch_specs", "watch_count": len(watches)},
    )
    return build_dashboard(
        watches=watches,
        matrix=matrix,
        handoff=None,
        primary_label=primary_label or (watches[0]["label"] if watches else None),
        source={"kind": "watch_specs", "watch_count": len(watches)},
        battery_simulation=battery_simulation,
    )


def build_dashboard(
    *,
    watches: list[dict[str, Any]],
    matrix: dict[str, Any] | None,
    handoff: dict[str, Any] | None,
    primary_label: str | None,
    source: dict[str, Any],
    battery_simulation: dict[str, Any] | None = None,
) -> dict[str, Any]:
    if battery_simulation is None:
        battery_simulation = agent_battery_simulation.build_simulation(
            watches=watches,
            source=source,
        )
    battery_simulation_by_label = {
        str(item.get("label")): item
        for item in list_value(dict_value(battery_simulation).get("watches"))
        if isinstance(item, dict)
    }
    watch_cards = [
        build_watch_card(watch, battery_simulation_by_label.get(str(watch.get("label") or "watch")))
        for watch in watches
    ]
    item_reports = build_item_reports(watch_cards, matrix, handoff)
    actions = recommended_actions(item_reports, watch_cards, primary_label)
    overall = combined_status([item["status"] for item in item_reports])
    regular_cycle = agent_handoff.regular_planning_cycle_guidance()
    skill_pack = agent_handoff.agent_skill_pack(
        source="intelligence_dashboard",
        regular_cycle=regular_cycle,
        authority_pack=dict_value(dict_value(handoff).get("agent_decision_authority_pack")),
    )
    return {
        "schema_version": 1,
        "role": "agent_intelligence_dashboard",
        "target": "agent",
        "decision_authority": "Agent",
        "watch_role": "executor_only",
        "source": source,
        "primary_watch": primary_label,
        "overall_status": overall,
        "overall_ready_for_agent_planning": overall != FAIL,
        "matrix": agent_handoff.matrix_summary(matrix),
        "handoff_contract_present": bool(handoff),
        "agent_regular_planning_cycle": regular_cycle,
        "agent_skill_pack": skill_pack,
        "battery_simulation": battery_dashboard_summary(battery_simulation),
        "source_watch_contract": source_watch_contract(watches, watch_cards),
        "watch_count": len(watch_cards),
        "watches": watch_cards,
        "item_reports": item_reports,
        "recommended_agent_actions": actions,
        "drive_payload_guidance": drive_payload_guidance(actions),
    }


def source_watch_contract(watches: list[dict[str, Any]], watch_cards: list[dict[str, Any]]) -> dict[str, Any]:
    source_refs = [
        {
            "label": str(watch.get("label") or "watch"),
            "family": str(watch.get("family") or infer_family_from_summary(watch.get("label"), dict_value(watch.get("summary")))),
            "ready": bool(watch.get("ready")),
            "source": watch.get("source"),
        }
        for watch in watches
    ]
    dashboard_refs = [
        {
            "label": watch.get("label"),
            "family": watch.get("family"),
            "ready": bool(watch.get("ready")),
            "source": watch.get("source"),
        }
        for watch in watch_cards
    ]
    return {
        "schema_version": 1,
        "role": "agent_dashboard_source_watch_contract",
        "decision_authority": "Agent",
        "watch_role": "executor_only",
        "source_watch_count": len(source_refs),
        "dashboard_watch_count": len(dashboard_refs),
        "source_watch_refs": source_refs,
        "dashboard_watch_refs": dashboard_refs,
    }


def build_watch_card(
    watch: dict[str, Any],
    battery_simulation_watch: dict[str, Any] | None = None,
) -> dict[str, Any]:
    summary = dict_value(watch.get("summary"))
    family = str(watch.get("family") or infer_family_from_summary(watch.get("label"), summary))
    quality = sensor_quality_scores(summary, family)
    completeness = data_completeness(summary, family)
    battery_model = battery_energy_model(summary, battery_simulation_watch)
    cycling = cycling_model(summary)
    physiology = physiology_model(summary, family)
    drive = drive_integrity_model(summary)
    feedback = feedback_model(summary)
    field_proof = field_proof_model(summary)
    return {
        "label": str(watch.get("label") or "watch"),
        "family": family,
        "source": watch.get("source"),
        "ready": bool(watch.get("ready")),
        "models": dict_value(summary.get("watch_models")),
        "duration_hours": summary.get("duration_hours"),
        "feedback": feedback,
        "physiology": physiology,
        "sensor_quality": quality,
        "battery_energy": battery_model,
        "cycling": cycling,
        "data_completeness": completeness,
        "drive_control_plane": drive,
        "field_proof": field_proof,
    }


def build_item_reports(
    watch_cards: list[dict[str, Any]],
    matrix: dict[str, Any] | None,
    handoff: dict[str, Any] | None,
) -> list[dict[str, Any]]:
    return [
        item_2_feedback_dashboard(watch_cards, matrix, handoff),
        item_3_physiology_baselines(watch_cards),
        item_4_sensor_quality(watch_cards),
        item_5_battery_energy(watch_cards),
        item_6_cycling_detection(watch_cards),
        item_7_data_completeness(watch_cards),
        item_8_drive_integrity(watch_cards, handoff),
    ]


def item_2_feedback_dashboard(
    watch_cards: list[dict[str, Any]],
    matrix: dict[str, Any] | None,
    handoff: dict[str, Any] | None,
) -> dict[str, Any]:
    missing = [
        watch["label"]
        for watch in watch_cards
        if watch["feedback"]["priority_feedback_events"] <= 0
        or watch["feedback"]["update_bundle_rows"] <= 0
        or not watch["feedback"]["update_bundle_standing_directive_required_signals"]
        or not watch["feedback"]["update_bundle_standing_directive_feedback_keys"]
    ]
    overlay_missing = [
        watch["label"]
        for watch in watch_cards
        if watch["feedback"]["overlay_audit_rows"] <= 0
    ]
    trace_missing = [
        watch["label"]
        for watch in watch_cards
        if "missing_rows" in watch["feedback"]["watchface_decision_trace_contract_issues"]
    ]
    trace_contract_issues = {
        watch["label"]: watch["feedback"]["watchface_decision_trace_contract_issues"]
        for watch in watch_cards
        if watch["feedback"]["watchface_decision_trace_contract_issues"]
    }
    status = FAIL if missing or trace_contract_issues else WARN if overlay_missing or not handoff else PASS
    return item(
        "item_2_feedback_dashboard",
        "Agent feedback dashboard",
        status,
        "Priority feedback, update bundles, handoff context, and visible Agent decision traces are ready."
        if status == PASS
        else "Feedback evidence is missing or incomplete for one or more watches.",
        {
            "matrix_ready": bool(dict_value(matrix).get("overall_ready")),
            "handoff_present": bool(handoff),
            "missing_priority_or_update_rows": missing,
            "missing_overlay_audit_rows": overlay_missing,
            "missing_watchface_decision_trace_rows": trace_missing,
            "watchface_decision_trace_contract_issues": trace_contract_issues,
        },
    )


def item_3_physiology_baselines(watch_cards: list[dict[str, Any]]) -> dict[str, Any]:
    weak = [
        watch["label"]
        for watch in watch_cards
        if watch["physiology"]["status"] != PASS
    ]
    status = WARN if weak else PASS
    return item(
        "item_3_personalized_physiology_baselines",
        "Personalized physiology baselines",
        status,
        "Physiology and stress calibration evidence is sufficient for Agent planning."
        if status == PASS
        else "Some watches need more baseline or stress calibration evidence.",
        {"weak_watches": weak, "watch_models": per_watch(watch_cards, "physiology")},
    )


def item_4_sensor_quality(watch_cards: list[dict[str, Any]]) -> dict[str, Any]:
    failing = []
    weak = []
    for watch in watch_cards:
        scores = dict_value(watch["sensor_quality"].get("scores"))
        if any(int_value(score) < 60 for score in scores.values()):
            failing.append(watch["label"])
        elif any(int_value(score) < 80 for score in scores.values()):
            weak.append(watch["label"])
    status = FAIL if failing else WARN if weak else PASS
    return item(
        "item_4_sensor_quality_scoring",
        "Sensor quality scoring",
        status,
        "All required sensors have strong scored evidence."
        if status == PASS
        else "One or more sensor streams are weak or failing.",
        {"failing_watches": failing, "weak_watches": weak, "watch_scores": per_watch(watch_cards, "sensor_quality")},
    )


def item_5_battery_energy(watch_cards: list[dict[str, Any]]) -> dict[str, Any]:
    failing = [
        watch["label"]
        for watch in watch_cards
        if watch["battery_energy"]["status"] == FAIL
    ]
    weak = [
        watch["label"]
        for watch in watch_cards
        if watch["battery_energy"]["status"] == WARN
    ]
    status = FAIL if failing else WARN if weak else PASS
    return item(
        "item_5_per_watch_battery_energy_model",
        "Per-watch battery energy model",
        status,
        "Per-watch runtime projection meets the 16-hour mic-on target."
        if status == PASS
        else "Battery evidence is missing or does not prove the 16-hour mic-on target.",
        {"failing_watches": failing, "weak_watches": weak, "watch_models": per_watch(watch_cards, "battery_energy")},
    )


def item_6_cycling_detection(watch_cards: list[dict[str, Any]]) -> dict[str, Any]:
    proven = [watch["label"] for watch in watch_cards if watch["cycling"]["zone2_runtime_proven"]]
    false_positive_risks = [
        watch["label"]
        for watch in watch_cards
        if watch["cycling"]["false_positive_risk"] != "low"
    ]
    status = PASS if proven and not false_positive_risks else WARN if proven else WARN
    return item(
        "item_6_stronger_cycling_detection",
        "Stronger cycling and Zone 2 detection",
        status,
        "At least one watch has cycling/Zone 2 runtime proof and low false-positive risk."
        if status == PASS
        else "Cycling detection needs more field proof or false-positive reduction evidence.",
        {
            "zone2_runtime_proven_watches": proven,
            "false_positive_risk_watches": false_positive_risks,
            "watch_models": per_watch(watch_cards, "cycling"),
        },
    )


def item_7_data_completeness(watch_cards: list[dict[str, Any]]) -> dict[str, Any]:
    failing = [
        watch["label"]
        for watch in watch_cards
        if watch["data_completeness"]["status"] == FAIL
    ]
    field_proof_failing = [
        watch["label"]
        for watch in watch_cards
        if watch["field_proof"]["status"] == FAIL
    ]
    field_proof_warning = [
        watch["label"]
        for watch in watch_cards
        if watch["field_proof"]["status"] == WARN
    ]
    status = FAIL if failing or field_proof_failing else WARN if field_proof_warning else PASS
    return item(
        "item_7_data_completeness_audit",
        "Capability-aware data completeness audit",
        status,
        "All required expected signals are present for each watch family."
        if status == PASS
        else "One or more watches are missing required family-specific evidence or field-proof rows.",
        {
            "failing_watches": failing,
            "field_proof_failing_watches": field_proof_failing,
            "field_proof_warning_watches": field_proof_warning,
            "watch_models": per_watch(watch_cards, "data_completeness"),
            "field_proof": per_watch(watch_cards, "field_proof"),
        },
    )


def item_8_drive_integrity(watch_cards: list[dict[str, Any]], handoff: dict[str, Any] | None) -> dict[str, Any]:
    failing = [
        watch["label"]
        for watch in watch_cards
        if watch["drive_control_plane"]["status"] == FAIL
    ]
    weak = [
        watch["label"]
        for watch in watch_cards
        if watch["drive_control_plane"]["status"] == WARN
    ]
    contract = dict_value(dict_value(handoff).get("output_contract"))
    drive_path_ok = contract.get("drive_path") in {None, "ClawHark/agent_face.json"}
    drive_root_blockers_by_watch = {
        watch["label"]: list_value(watch["drive_control_plane"].get("drive_root_blockers"))
        for watch in watch_cards
        if list_value(watch["drive_control_plane"].get("drive_root_blockers"))
    }
    drive_root_cleanup_plan_by_watch = {
        watch["label"]: dict_value(watch["drive_control_plane"].get("drive_root_cleanup_plan"))
        for watch in watch_cards
        if dict_value(watch["drive_control_plane"].get("drive_root_cleanup_plan"))
    }
    active_command_manifest_by_watch = {
        watch["label"]: dict_value(watch["drive_control_plane"].get("active_command_manifest"))
        for watch in watch_cards
        if dict_value(watch["drive_control_plane"].get("active_command_manifest"))
    }
    status = FAIL if failing or not drive_path_ok else WARN if weak or not handoff else PASS
    return item(
        "item_8_drive_control_plane_integrity",
        "Drive control-plane integrity",
        status,
        "Drive account, manifest, payload, and background-image integrity are proven."
        if status == PASS
        else "Drive control-plane proof is incomplete or contradicted.",
        {
            "failing_watches": failing,
            "weak_watches": weak,
            "handoff_present": bool(handoff),
            "drive_path_ok": drive_path_ok,
            "drive_root_blockers_by_watch": drive_root_blockers_by_watch,
            "drive_root_cleanup_plan_by_watch": drive_root_cleanup_plan_by_watch,
            "active_command_manifest_by_watch": active_command_manifest_by_watch,
            "watch_models": per_watch(watch_cards, "drive_control_plane"),
        },
    )


def feedback_model(summary: dict[str, Any]) -> dict[str, Any]:
    feedback = dict_value(summary.get("priority_feedback"))
    update = dict_value(summary.get("agent_update_bundle"))
    overlay = dict_value(summary.get("agent_overlay_audit"))
    executor = dict_value(summary.get("agent_executor"))
    trace = dict_value(summary.get("watchface_decision_trace"))
    trace_contract = agent_watchface_trace.contract_evidence(trace)
    return {
        "executor_rows": int_value(executor.get("rows")),
        "update_bundle_rows": int_value(update.get("rows")),
        "update_bundle_standing_directive_rows": int_value(
            update.get("standing_directive_rows")
        ),
        "update_bundle_standing_directive_names": dict_value(
            update.get("standing_directive_names")
        ),
        "update_bundle_standing_directive_required_signals": dict_value(
            update.get("standing_directive_required_signals")
        ),
        "update_bundle_standing_directive_feedback_keys": dict_value(
            update.get("standing_directive_feedback_keys")
        ),
        "overlay_audit_rows": int_value(overlay.get("rows")),
        "watchface_decision_trace_rows": trace_contract["rows"],
        "watchface_decision_trace_surfaces": dict_value(trace.get("surfaces")),
        "watchface_decision_trace_outcomes": dict_value(trace.get("outcomes")),
        "watchface_decision_trace_why": dict_value(trace.get("why")),
        "watchface_decision_trace_authority_rows": trace_contract["authority_true"],
        "watchface_decision_trace_authority_false_rows": trace_contract["authority_false"],
        "watchface_decision_trace_feedback_rows": trace_contract["feedback_rows"],
        "watchface_decision_trace_evidence_rows": trace_contract["evidence_rows"],
        "watchface_decision_trace_visible_line_rows": trace_contract["visible_line_rows"],
        "watchface_decision_trace_agent_present_rows": trace_contract["agent_present_rows"],
        "watchface_decision_trace_local_dynamic_present_rows": trace_contract["local_dynamic_present_rows"],
        "watchface_decision_trace_local_overlay_present_rows": trace_contract["local_overlay_present_rows"],
        "watchface_decision_trace_payload_drive_backed_rows": trace_contract["payload_drive_backed_rows"],
        "watchface_decision_trace_payload_expired_rows": trace_contract["payload_expired_rows"],
        "watchface_decision_trace_fresh_drive_backed_payload_rows": trace_contract[
            "fresh_drive_backed_payload_rows"
        ],
        "watchface_decision_trace_dynamic_face_rows": trace_contract["dynamic_face_rows"],
        "watchface_decision_trace_complication_insight_rows": trace_contract["complication_insight_rows"],
        "watchface_decision_trace_overlay_audit_rows": trace_contract["overlay_audit_rows"],
        "watchface_decision_trace_contract_ready": trace_contract["contract_ready"],
        "watchface_decision_trace_contract_issues": trace_contract["contract_issues"],
        "priority_feedback_events": int_value(feedback.get("events")),
        "priority_feedback_keys": int_value(feedback.get("keys")),
        "outcomes": dict_value(feedback.get("outcomes")),
        "target_outcomes": dict_value(feedback.get("target_outcomes")),
        "top_feedback_keys": list_value(feedback.get("top_feedback_keys")),
    }


def field_proof_model(summary: dict[str, Any]) -> dict[str, Any]:
    field_proof = dict_value(summary.get("field_proof"))
    return agent_field_proof_contract.validate_export_field_proof_status(field_proof)


def physiology_model(summary: dict[str, Any], family: str) -> dict[str, Any]:
    executor = dict_value(summary.get("agent_executor"))
    stress = dict_value(summary.get("stress"))
    hrv = dict_value(summary.get("hrv"))
    hrv_quality = hrv_quality_report(summary, family)
    movement = dict_value(summary.get("movement"))
    runtime_recovery = dict_value(summary.get("runtime_recovery"))
    sleep = dict_value(summary.get("sleep"))
    event_rates = dict_value(summary.get("event_rates_per_hour"))
    dynamic = dict_value(summary.get("dynamic"))
    hrv_scored = int_value(stress.get("hrv_scored_component_rows"))
    hrv_accepted = int_value(hrv.get("accepted_rows"))
    physiology_rows = int_value(executor.get("physiology_evidence_rows"))
    confidence_rows = int_value(executor.get("physiology_confidence_positive_rows"))
    physiology_fresh_signal_rows = int_value(executor.get("physiology_fresh_signal_rows"))
    physiology_component_score_rows = int_value(executor.get("physiology_component_score_rows"))
    physiology_stress_prior_rows = int_value(executor.get("physiology_stress_prior_rows"))
    heart_rate_baseline_maturity = dict_value(
        executor.get("physiology_heart_rate_baseline_maturity")
    )
    hrv_baseline_maturity = dict_value(executor.get("physiology_hrv_baseline_maturity"))
    physiology_maturity_rows = min(
        int_value(heart_rate_baseline_maturity.get("count")),
        int_value(hrv_baseline_maturity.get("count")),
    )
    stress_rows = int_value(stress.get("rows"))
    heart_rate_rate = number_value(event_rates.get("heart_rate"))
    heart_rate_rows = int_value(stress.get("heart_rate_component_rows")) + int_value(
        dynamic.get("health_snapshot_rows")
    )
    movement_rows = (
        int_value(movement.get("observed_rate_rows"))
        + int_value(movement.get("rows"))
        + int_value(executor.get("movement_evidence_rows"))
    )
    sleep_rows = int_value(sleep.get("rows"))
    recovery_rows = int_value(runtime_recovery.get("rows"))
    physiology_states = dict_value(executor.get("physiology_states"))
    duration_hours = number_value(summary.get("duration_hours")) or 0.0
    eda_rows = int_value(stress.get("eda_component_rows"))
    required_checks = {
        "baseline_duration": duration_hours >= 4.0,
        "heart_rate_baseline": (heart_rate_rate is not None and heart_rate_rate > 0) or heart_rate_rows > 0,
        "stress_calibration": stress_rows > 0 and int_value(stress.get("heart_rate_component_rows")) > 0,
        "physiology_confidence": physiology_rows > 0 and confidence_rows > 0,
        "physiology_graded_signals": physiology_fresh_signal_rows > 0
        and physiology_component_score_rows > 0,
        "physiology_baseline_maturity_fields": physiology_maturity_rows > 0,
        "movement_context": movement_rows > 0 or bool(dict_value(executor.get("movement_modes"))),
        "sleep_or_recovery_context": sleep_rows > 0 or recovery_rows > 0 or bool(physiology_states),
    }
    if family == "samsung_watch5_pro":
        required_checks["watch5_hrv_baseline"] = hrv_accepted > 0
        required_checks["watch5_hrv_scored_stress"] = hrv_scored > 0
        required_checks["watch5_hrv_quality_audit"] = bool(hrv_quality.get("quality_audit_ready"))
    ready_required = sum(1 for ready in required_checks.values() if ready)
    baseline_score = int((ready_required / max(1, len(required_checks))) * 100)
    if eda_rows > 0:
        baseline_score = min(100, baseline_score + 5)
    missing_calibration = [name for name, ready in required_checks.items() if not ready]
    baseline_maturity = (
        "mature"
        if baseline_score >= 85 and not missing_calibration
        else "developing"
        if baseline_score >= 60
        else "insufficient"
    )
    calibration_state = "ready_for_agent_planning" if baseline_maturity == "mature" else "needs_field_collection"
    missing = []
    if physiology_rows <= 0:
        missing.append("physiology_evidence_rows")
    if confidence_rows <= 0:
        missing.append("physiology_confidence_positive_rows")
    if physiology_fresh_signal_rows <= 0:
        missing.append("physiology_fresh_signal_rows")
    if physiology_component_score_rows <= 0:
        missing.append("physiology_component_score_rows")
    if physiology_maturity_rows <= 0:
        missing.append("physiology_baseline_maturity")
    if stress_rows <= 0:
        missing.append("stress_rows")
    if family == "samsung_watch5_pro" and hrv_scored <= 0:
        missing.append("watch5_hrv_scored_stress")
    if family == "samsung_watch5_pro" and not bool(hrv_quality.get("quality_audit_ready")):
        missing.append("watch5_hrv_quality_audit")
    missing = sorted(set(missing + missing_calibration))
    status = PASS if baseline_maturity == "mature" and not missing else WARN
    return {
        "status": status,
        "baseline_maturity": baseline_maturity,
        "baseline_maturity_score": baseline_score,
        "calibration_state": calibration_state,
        "calibration_signals": required_checks,
        "missing_calibration": missing_calibration,
        "duration_hours": duration_hours,
        "physiology_states": physiology_states,
        "primary_drivers": dict_value(executor.get("physiology_primary_drivers")),
        "physiology_evidence_rows": physiology_rows,
        "physiology_confidence_positive_rows": confidence_rows,
        "physiology_fresh_signal_rows": physiology_fresh_signal_rows,
        "physiology_component_score_rows": physiology_component_score_rows,
        "physiology_heart_rate_score_rows": int_value(
            executor.get("physiology_heart_rate_score_rows")
        ),
        "physiology_hrv_score_rows": int_value(executor.get("physiology_hrv_score_rows")),
        "physiology_stress_model_score_rows": int_value(
            executor.get("physiology_stress_model_score_rows")
        ),
        "physiology_stress_prior_rows": physiology_stress_prior_rows,
        "physiology_stress_prior_weight_pct": dict_value(
            executor.get("physiology_stress_prior_weight_pct")
        ),
        "physiology_stress_prior_age_min": dict_value(
            executor.get("physiology_stress_prior_age_min")
        ),
        "stress_prior_rows": int_value(stress.get("prior_rows")),
        "stress_prior_weight": dict_value(stress.get("prior_weight")),
        "stress_prior_age_ms": dict_value(stress.get("prior_age_ms")),
        "stress_prior_sources": dict_value(stress.get("prior_sources")),
        "physiology_fresh_signal_count": dict_value(
            executor.get("physiology_fresh_signal_count")
        ),
        "physiology_heart_rate_baseline_maturity": heart_rate_baseline_maturity,
        "physiology_hrv_baseline_maturity": hrv_baseline_maturity,
        "stress_rows": stress_rows,
        "stress_primary_drivers": dict_value(stress.get("primary_drivers")),
        "heart_rate_baseline_rows": heart_rate_rows,
        "accepted_hrv_rows": hrv_accepted,
        "hrv_scored_component_rows": hrv_scored,
        "hrv_quality": hrv_quality,
        "eda_context": {
            "status": "observed" if eda_rows > 0 else "not_observed",
            "component_rows": eda_rows,
        },
        "sleep_recovery_context": {
            "status": "sleep_observed"
            if sleep_rows > 0
            else "recovery_observed"
            if recovery_rows > 0 or physiology_states
            else "missing",
            "sleep_rows": sleep_rows,
            "recovery_rows": recovery_rows,
            "recovery_reasons": dict_value(runtime_recovery.get("reasons")),
        },
        "movement_context": {
            "rows": movement_rows,
            "activity_states": dict_value(movement.get("activity_states")),
            "movement_modes": dict_value(executor.get("movement_modes")),
        },
        "missing": missing,
    }


def sensor_quality_scores(summary: dict[str, Any], family: str) -> dict[str, Any]:
    samsung = dict_value(summary.get("samsung"))
    compaction = dict_value(summary.get("health_evidence_compaction"))
    hrv_quality = hrv_quality_report(summary, family)
    runtime_gaps = runtime_gap_model(summary)
    scores = {
        "microphone": score_microphone(summary),
        "heart_rate": score_heart_rate(summary),
        "hrv": score_hrv(summary, family),
        "movement": score_movement(summary),
        "battery": score_battery(summary),
        "drive": score_drive(summary),
    }
    if family == "samsung_watch5_pro":
        scores["samsung_ibi"] = score_samsung_ibi(summary)
    reasons = sensor_quality_reasons(summary, family, scores)
    return {
        "status": FAIL if any(value < 60 for value in scores.values()) else WARN if any(value < 80 for value in scores.values()) else PASS,
        "scores": scores,
        "reasons": reasons,
        "hrv_quality": hrv_quality,
        "runtime_gaps": runtime_gaps,
        "raw_probe_evidence": {
            "rows": int_value(samsung.get("raw_sensor_probe_rows")),
            "value_rows": int_value(samsung.get("raw_sensor_probe_value_rows")),
            "reference_rows": int_value(samsung.get("raw_sensor_probe_reference_rows")),
            "reference_event_types": dict_value(samsung.get("raw_sensor_probe_reference_event_types")),
            "reference_value_sensors": dict_value(
                samsung.get("raw_sensor_probe_reference_value_sensors")
            ),
            "compacted_reference_rows": int_value(
                compaction.get("raw_probe_reference_rows")
            ),
            "compacted_reference_event_types": dict_value(
                compaction.get("raw_probe_reference_event_types")
            ),
        },
    }


def battery_energy_model(
    summary: dict[str, Any],
    simulation_watch: dict[str, Any] | None = None,
) -> dict[str, Any]:
    battery = dict_value(summary.get("battery"))
    drive = dict_value(summary.get("drive"))
    executor = dict_value(summary.get("agent_executor"))
    simulation = dict_value(simulation_watch)
    observed = number_value(battery.get("observed_drain_percent_per_hour"))
    projected = number_value(battery.get("projected_runtime_hours"))
    target = number_value(battery.get("target_runtime_hours")) or 16.0
    meets = bool(battery.get("meets_16h_target"))
    mic_governor_preserved = int_value(executor.get("adaptive_battery_mic_always_on_false")) == 0
    missing = []
    if observed is None:
        missing.append("observed_drain_percent_per_hour")
    if projected is None:
        missing.append("projected_runtime_hours")
    if int_value(executor.get("adaptive_battery_interval_rows")) <= 0:
        missing.append("adaptive_battery_interval_rows")
    simulation_status = simulation.get("status")
    simulation_ready = bool(simulation.get("ready_for_field_test")) if simulation else False
    mic_runtime_proven = bool(simulation.get("mic_runtime_proven")) if simulation else False
    mic_runtime_blockers = list_value(simulation.get("mic_runtime_blockers"))
    simulation_charging_sensor_suppression_proven = (
        bool(simulation.get("charging_sensor_suppression_proven")) if simulation else False
    )
    simulation_charging_sensor_suppression_blockers = list_value(
        simulation.get("charging_sensor_suppression_blockers")
    )
    simulation_charging_sensor_suppression_warnings = list_value(
        simulation.get("charging_sensor_suppression_warnings")
    )
    mic_preserved = (
        bool(simulation.get("mic_preserved"))
        if simulation
        else mic_governor_preserved and mic_runtime_proven
    )
    if not simulation:
        missing.append("battery_governor_simulation")
    jsonl_budget = jsonl_budget_model(summary)
    display_cadence = display_cadence_model(summary)
    upload_trickle = upload_trickle_model(summary)
    runtime_gaps = runtime_gap_model(summary)
    charging_sensor_suppression = charging_sensor_suppression_model(summary)
    status = (
        FAIL
        if (
            not mic_preserved
            or (projected is not None and projected < target)
            or simulation_status == FAIL
            or jsonl_budget["status"] == FAIL
            or display_cadence["status"] == FAIL
            or upload_trickle["status"] == FAIL
            or runtime_gaps["status"] == FAIL
            or charging_sensor_suppression["status"] == FAIL
        )
        else WARN
        if (
            missing
            or not meets
            or simulation_status == WARN
            or jsonl_budget["status"] == WARN
            or display_cadence["status"] == WARN
            or upload_trickle["status"] == WARN
            or runtime_gaps["status"] == WARN
            or charging_sensor_suppression["status"] == WARN
        )
        else PASS
    )
    pressure = "unknown"
    if projected is not None:
        pressure = "normal" if projected >= target else "high"
    return {
        "status": status,
        "target_runtime_hours": target,
        "observed_drain_percent_per_hour": observed,
        "projected_runtime_hours": projected,
        "meets_16h_target": meets,
        "adaptive_battery_pressures": dict_value(executor.get("adaptive_battery_pressures")),
        "mic_governor_preserved": mic_governor_preserved,
        "mic_runtime_proven": mic_runtime_proven,
        "mic_runtime_blockers": mic_runtime_blockers,
        "mic_preserved": mic_preserved,
        "pressure": pressure,
        "allowed_actions": non_mic_battery_actions(pressure),
        "drive_transfer_attribution_rows": int_value(drive.get("drive_transfer_attribution_rows")),
        "drive_transfer_session_bytes": dict_value(drive.get("drive_transfer_session_bytes")),
        "drive_transfer_session_uploaded_bytes": dict_value(drive.get("drive_transfer_session_uploaded_bytes")),
        "drive_transfer_session_downloaded_bytes": dict_value(drive.get("drive_transfer_session_downloaded_bytes")),
        "drive_transfer_session_battery_delta_percent": dict_value(
            drive.get("drive_transfer_session_battery_delta_percent")
        ),
        "drive_transfer_session_battery_drain_percent_per_hour": dict_value(
            drive.get("drive_transfer_session_battery_drain_percent_per_hour")
        ),
        "jsonl_budget": jsonl_budget,
        "display_cadence": display_cadence,
        "upload_trickle": upload_trickle,
        "runtime_gaps": runtime_gaps,
        "charging_sensor_suppression": charging_sensor_suppression,
        "simulation_ready_for_field_test": simulation_ready,
        "simulation_status": simulation_status,
        "simulation_missing": list_value(simulation.get("missing")),
        "simulation_charging_sensor_suppression_proven": (
            simulation_charging_sensor_suppression_proven
        ),
        "simulation_charging_sensor_suppression_blockers": (
            simulation_charging_sensor_suppression_blockers
        ),
        "simulation_charging_sensor_suppression_warnings": (
            simulation_charging_sensor_suppression_warnings
        ),
        "simulation_scenarios": [
            {
                "name": item.get("name"),
                "pressure": item.get("pressure"),
                "mic_always_on": item.get("mic_always_on"),
                "non_mic_sensor_tracking_enabled": item.get(
                    "non_mic_sensor_tracking_enabled"
                ),
                "charging_sensor_suppressed": item.get("charging_sensor_suppressed"),
                "agent_face_multiplier": item.get("agent_face_multiplier"),
                "cadence_multiplier": item.get("cadence_multiplier"),
            }
            for item in list_value(simulation.get("scenarios"))
            if isinstance(item, dict)
        ],
        "agent_recommendations": list_value(simulation.get("agent_recommendations")),
        "missing": missing,
    }


def charging_sensor_suppression_model(summary: dict[str, Any]) -> dict[str, Any]:
    executor = dict_value(summary.get("agent_executor"))
    rows = int_value(executor.get("rows"))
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
    non_mic_true = int_value(executor.get("adaptive_battery_charging_non_mic_sensor_tracking_true"))
    non_mic_false = int_value(executor.get("adaptive_battery_charging_non_mic_sensor_tracking_false"))
    mic_true = int_value(executor.get("adaptive_battery_charging_mic_always_on_true"))
    mic_false = int_value(executor.get("adaptive_battery_charging_mic_always_on_false"))
    reasons = dict_value(
        executor.get("adaptive_battery_charging_policy_suppression_reasons")
    )
    blockers: list[str] = []
    warnings: list[str] = []
    if enabled_false > 0:
        blockers.append("charging_sensor_suppression_policy_disabled")
    if charging_pressure_rows <= 0 and rows > 0:
        warnings.append("charging_pressure_rows_missing")
    if charging_pressure_rows > 0 and charging_policy_rows <= 0:
        blockers.append("charging_policy_rows_missing")
    if charging_policy_rows > 0 and enabled_true <= 0:
        blockers.append("charging_sensor_suppression_policy_missing_for_charging_rows")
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
    return {
        "status": FAIL if blockers else WARN if warnings else PASS,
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
        "reasons": reasons,
        "blockers": blockers,
        "warnings": warnings,
    }


def upload_trickle_model(summary: dict[str, Any]) -> dict[str, Any]:
    drive = dict_value(summary.get("drive"))
    upload_ceiling = drive_upload_ceiling_model(summary)
    budget_rows = int_value(drive.get("recording_upload_budget_rows"))
    strategies = dict_value(drive.get("recording_upload_strategies"))
    budget_reasons = dict_value(drive.get("recording_upload_budget_reasons"))
    batch_limit = dict_value(drive.get("recording_upload_batch_limit"))
    batch_attempted = dict_value(drive.get("recording_upload_last_batch_attempted"))
    batch_succeeded = dict_value(drive.get("recording_upload_last_batch_succeeded"))
    batch_failed = dict_value(drive.get("recording_upload_last_batch_failed"))
    batch_remaining = dict_value(drive.get("recording_upload_last_batch_remaining"))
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
    blockers.extend(string_list(upload_ceiling.get("blockers")))
    warnings.extend(string_list(upload_ceiling.get("warnings")))
    status = FAIL if blockers else WARN if warnings else PASS
    return {
        "status": status,
        "strategy": RECORDING_UPLOAD_STRATEGY,
        "upload_ceiling": upload_ceiling,
        "budget_rows": budget_rows,
        "strategies": strategies,
        "budget_reasons": budget_reasons,
        "batch_limit": batch_limit,
        "last_batch_attempted": batch_attempted,
        "last_batch_succeeded": batch_succeeded,
        "last_batch_failed": batch_failed,
        "last_batch_remaining": batch_remaining,
        "drive_transfer_attribution_rows": transfer_rows,
        "drive_transfer_recording_upload_rows": recording_transfer_rows,
        "legacy_recording_upload_manifest_rows": legacy_upload_rows,
        "legacy_recording_upload_manifest_bytes": legacy_upload_bytes,
        "max_force_batch_files": RECORDING_UPLOAD_FORCE_MAX_FILES,
        "proven_trickle_budgeted": status == PASS,
        "blockers": blockers,
        "warnings": warnings,
    }


def drive_upload_ceiling_model(summary: dict[str, Any]) -> dict[str, Any]:
    profile = dict_value(summary.get("battery_profile"))
    latest = dict_value(profile.get("latest"))
    counts = dict_value(profile.get("counts"))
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
        over_limit = [item for item in observed_values if item > target]
        for observed in over_limit:
            blockers.append(f"{key}_observed_{observed}_exceeds_{target}")
        if value > 0 and not count_map:
            warnings.append(f"{key}_count_evidence_missing")
    status = FAIL if blockers else WARN if warnings else PASS
    return {
        "status": status,
        "target_max_ms": DRIVE_UPLOAD_CEILING_MS,
        "fields": fields,
        "proven_30m_upload_ceiling": status == PASS,
        "blockers": blockers,
        "warnings": warnings,
    }


def display_cadence_model(summary: dict[str, Any]) -> dict[str, Any]:
    profile = dict_value(summary.get("battery_profile"))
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
            "status": FAIL if field_blockers else WARN if field_warnings else PASS,
            "blockers": field_blockers,
            "warnings": field_warnings,
        }
    status = FAIL if blockers else WARN if warnings else PASS
    return {
        "status": status,
        "targets_ms": DISPLAY_CADENCE_TARGETS_MS,
        "fields": fields,
        "proven_60s_app_face_refresh": status == PASS,
        "blockers": blockers,
        "warnings": warnings,
    }


def runtime_gap_model(summary: dict[str, Any]) -> dict[str, Any]:
    runtime_gaps = dict_value(summary.get("runtime_gaps"))
    mic = dict_value(summary.get("mic"))
    global_gap = dict_value(runtime_gaps.get("global"))
    mic_gap = dict_value(runtime_gaps.get("mic"))
    movement_gap = dict_value(runtime_gaps.get("movement"))
    diagnostic_gap = dict_value(runtime_gaps.get("diagnostic_gap_ms"))
    diagnostic_rows = int_value(runtime_gaps.get("diagnostic_rows"))
    diagnostic_exceeds = int_value(runtime_gaps.get("diagnostic_exceeds_mic_limit_true"))
    mic_max_gap_ms = number_value(mic_gap.get("max_gap_ms"))
    if mic_max_gap_ms is None:
        mic_max_gap_ms = number_value(mic.get("max_evidence_gap_ms"))
    global_max_gap_ms = number_value(global_gap.get("max_gap_ms"))
    movement_max_gap_ms = number_value(movement_gap.get("max_gap_ms"))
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
    blockers: list[str] = []
    warnings: list[str] = []
    if mic_max_gap_ms is not None and mic_max_gap_ms > MAX_MIC_CONTINUITY_GAP_MS:
        blockers.append("mic_evidence_gap_exceeds_continuity_limit")
    if diagnostic_exceeds > 0:
        blockers.append("runtime_gap_diagnostic_exceeds_mic_limit")
    if global_max_gap_ms is not None and global_max_gap_ms > MAX_MIC_CONTINUITY_GAP_MS:
        warnings.append("whole_system_runtime_gap_exceeds_continuity_limit")
    if diagnostic_rows <= 0 and (
        (mic_max_gap_ms is not None and mic_max_gap_ms > MAX_MIC_CONTINUITY_GAP_MS)
        or (global_max_gap_ms is not None and global_max_gap_ms > MAX_MIC_CONTINUITY_GAP_MS)
    ):
        warnings.append("runtime_gap_diagnostic_rows_missing")
    return {
        "status": FAIL if blockers else WARN if warnings else PASS,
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


def jsonl_budget_model(summary: dict[str, Any]) -> dict[str, Any]:
    event_rate = number_value(summary.get("event_rate_per_hour_exact")) or number_value(
        summary.get("event_rate_per_hour")
    )
    byte_rate = number_value(summary.get("bytes_per_hour_exact")) or number_value(
        summary.get("bytes_per_hour")
    )
    compaction = dict_value(summary.get("health_evidence_compaction"))
    agent_face_compaction = dict_value(summary.get("agent_face_payload_compaction"))
    top_rates = sorted(
        (
            {"type": str(event_type), "events_per_hour": rate}
            for event_type, value in dict_value(summary.get("event_rates_per_hour")).items()
            for rate in [number_value(value)]
            if rate is not None
        ),
        key=lambda item: item["events_per_hour"],
        reverse=True,
    )
    top_bytes = top_event_byte_rows(summary)
    blockers: list[str] = []
    warnings: list[str] = []
    if byte_rate is not None and byte_rate > WATCH5_MAX_HEALTH_BYTES_PER_HOUR * 1.5:
        blockers.append("health_jsonl_bytes_over_budget")
    elif byte_rate is not None and byte_rate > WATCH5_MAX_HEALTH_BYTES_PER_HOUR:
        warnings.append("health_jsonl_bytes_above_target")
    if event_rate is not None and event_rate > WATCH5_MAX_HEALTH_EVENTS_PER_HOUR * 2:
        blockers.append("health_jsonl_events_over_budget")
    elif event_rate is not None and event_rate > WATCH5_MAX_HEALTH_EVENTS_PER_HOUR:
        warnings.append("health_jsonl_events_above_target")
    if (
        (byte_rate is not None and byte_rate > WATCH5_MAX_HEALTH_BYTES_PER_HOUR)
        and int_value(compaction.get("compacted_rows")) <= 0
    ):
        blockers.append("derived_health_compaction_missing")
    agent_face_payload_compacted_rows = int_value(agent_face_compaction.get("compacted_rows"))
    agent_face_payload_compaction_expected = agent_face_payload_compaction_expected_for(
        summary,
        top_bytes,
        agent_face_payload_compacted_rows,
    )
    if agent_face_payload_compaction_expected and agent_face_payload_compacted_rows <= 0:
        warnings.append("agent_face_payload_compaction_missing")
    status = FAIL if blockers else WARN if warnings else PASS
    return {
        "status": status,
        "bytes_per_hour": byte_rate,
        "events_per_hour": event_rate,
        "max_bytes_per_hour": WATCH5_MAX_HEALTH_BYTES_PER_HOUR,
        "max_events_per_hour": WATCH5_MAX_HEALTH_EVENTS_PER_HOUR,
        "blockers": blockers,
        "warnings": warnings,
        "top_event_rates": top_rates[:8],
        "top_event_bytes": top_bytes[:8],
        "compacted_rows": int_value(compaction.get("compacted_rows")),
        "compaction_versions": dict_value(compaction.get("compaction_versions")),
        "compacted_event_types": dict_value(compaction.get("event_types")),
        "omitted_sources": dict_value(compaction.get("omitted_sources")),
        "raw_probe_reference_rows": int_value(compaction.get("raw_probe_reference_rows")),
        "agent_face_payload_compaction_expected": agent_face_payload_compaction_expected,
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
            {
                "type": str(item.get("type") or "unknown"),
                "bytes": int_value(item.get("bytes")),
                "bytes_per_hour": number_value(item.get("bytes_per_hour_exact"))
                or number_value(item.get("bytes_per_hour")),
                "count": int_value(item.get("count")),
                "average_bytes": number_value(item.get("average_bytes")),
            }
            for item in provided
        ]
    count_by_type = {
        str(item.get("type")): int_value(item.get("count"))
        for item in list_value(summary.get("top_event_types"))
        if isinstance(item, dict) and item.get("type") is not None
    }
    return sorted(
        (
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
            for event_type, value in dict_value(summary.get("event_bytes_by_type")).items()
            for bytes_total in [int_value(value)]
            if bytes_total > 0
        ),
        key=lambda item: item["bytes"],
        reverse=True,
    )


def battery_dashboard_summary(simulation: dict[str, Any] | None) -> dict[str, Any]:
    value = dict_value(simulation)
    validation = agent_battery_simulation.validate_simulation(value) if value else {"valid": False}
    return {
        "present": bool(value),
        "role": value.get("role"),
        "status": value.get("overall_status"),
        "ready_for_field_test": bool(value.get("overall_ready_for_field_test")),
        "validation_valid": bool(validation.get("valid")),
        "failing_watches": list_value(value.get("failing_watches")),
        "weak_watches": list_value(value.get("weak_watches")),
        "mic_never_disabled": bool(dict_value(value.get("mic_policy")).get("mic_never_disabled")),
    }


def cycling_model(summary: dict[str, Any]) -> dict[str, Any]:
    movement = dict_value(summary.get("movement"))
    executor = dict_value(summary.get("agent_executor"))
    explicit = int_value(movement.get("explicit_biking_rows"))
    inferred = int_value(movement.get("inferred_cycling_candidate_rows"))
    inferred_evidence = int_value(movement.get("cycling_inferred_evidence_rows"))
    face = int_value(movement.get("biking_face_rows"))
    zone2_exact_hr = int_value(movement.get("zone2_exact_heart_rate_rows"))
    zone2_target_band = int_value(movement.get("zone2_target_band_rows"))
    zone2_guidance = int_value(movement.get("zone2_guidance_rows"))
    zone2_payload_target = int_value(movement.get("zone2_payload_target_rows"))
    zone2_runtime = int_value(movement.get("zone2_runtime_rows"))
    observed_rows = int_value(movement.get("observed_rate_rows"))
    active_true = int_value(movement.get("active_true"))
    movement_modes = dict_value(executor.get("movement_modes"))
    activity_states = dict_value(movement.get("activity_states"))
    exercise_types = dict_value(movement.get("exercise_types"))
    steps_count = numeric_count(movement.get("steps_per_min_observed")) or numeric_count(
        movement.get("steps_per_min")
    )
    distance_count = numeric_count(movement.get("distance_m_per_min_observed")) or numeric_count(
        movement.get("distance_m_per_min")
    )
    calories_count = numeric_count(movement.get("calories_per_min_observed")) or numeric_count(
        movement.get("calories_per_min")
    )
    executor_cycling = sum(
        int_value(count)
        for name, count in movement_modes.items()
        if "cycl" in str(name).lower() or "bik" in str(name).lower()
    )
    activity_cycling = sum(
        int_value(count)
        for name, count in activity_states.items()
        if "cycl" in str(name).lower() or "bik" in str(name).lower()
    )
    exercise_cycling = sum(
        int_value(count)
        for name, count in exercise_types.items()
        if "cycl" in str(name).lower() or "bik" in str(name).lower()
    )
    executor_generic_active = generic_active_rows(movement_modes)
    activity_generic_active = generic_active_rows(activity_states)
    generic_active_rows_total = active_true + executor_generic_active + activity_generic_active
    stale_observed = int_value(movement.get("observed_rate_stale_true"))
    evidence_channels = {
        "explicit_activity": explicit + activity_cycling,
        "exercise": exercise_cycling,
        "inferred_candidate": inferred,
        "trusted_inferred": inferred_evidence,
        "inferred_rate": inferred + inferred_evidence,
        "zone2_face": face,
        "zone2_exact_hr": zone2_exact_hr,
        "zone2_target_band": zone2_target_band,
        "zone2_payload_target": zone2_payload_target,
        "executor_mode": executor_cycling,
        "distance_rate": distance_count,
        "steps_rate": steps_count,
        "calorie_rate": calories_count,
    }
    trusted_cycling_rows = (
        evidence_channels["explicit_activity"]
        + evidence_channels["exercise"]
        + evidence_channels["trusted_inferred"]
        + evidence_channels["executor_mode"]
    )
    zone2_blockers = zone2_proof_blockers(
        trusted_cycling_rows=trusted_cycling_rows,
        face_rows=face,
        exact_hr_rows=zone2_exact_hr,
        target_band_rows=zone2_target_band,
        guidance_rows=zone2_guidance,
        payload_target_rows=zone2_payload_target,
        runtime_rows=zone2_runtime,
    )
    zone2_proven = not zone2_blockers
    false_positive_risk = "low"
    false_positive_risk_reasons: list[str] = []
    if executor_generic_active > 0:
        false_positive_risk_reasons.append("executor_generic_active_rows")
    if activity_generic_active > 0:
        false_positive_risk_reasons.append("activity_generic_active_rows")
    if active_true > 0 and zone2_proven is False and observed_rows == 0:
        false_positive_risk = "medium"
        false_positive_risk_reasons.append("active_rows_without_rate_or_zone2")
    if stale_observed > 0:
        false_positive_risk = "medium"
        false_positive_risk_reasons.append("stale_movement_rate_rows")
    if calories_count > 0 and distance_count == 0 and steps_count == 0 and trusted_cycling_rows == 0:
        false_positive_risk = "medium"
        false_positive_risk_reasons.append("calories_only_movement")
    if active_true > 0 and trusted_cycling_rows == 0 and calories_count > 0:
        false_positive_risk = "high"
        false_positive_risk_reasons.append("active_and_calories_without_trusted_cycling")
    if executor_generic_active > 0 and trusted_cycling_rows == 0 and not zone2_proven:
        false_positive_risk = "high"
        false_positive_risk_reasons.append("active_unknown_without_trusted_cycling")
    return {
        "zone2_runtime_proven": zone2_proven,
        "explicit_biking_rows": explicit,
        "inferred_cycling_candidate_rows": inferred,
        "cycling_inferred_evidence_rows": inferred_evidence,
        "biking_face_rows": face,
        "zone2_exact_heart_rate_rows": zone2_exact_hr,
        "zone2_target_band_rows": zone2_target_band,
        "zone2_guidance_rows": zone2_guidance,
        "zone2_payload_target_rows": zone2_payload_target,
        "zone2_runtime_rows": zone2_runtime,
        "executor_cycling_mode_rows": executor_cycling,
        "executor_generic_active_rows": executor_generic_active,
        "activity_generic_active_rows": activity_generic_active,
        "generic_active_rows": generic_active_rows_total,
        "observed_rate_rows": observed_rows,
        "trusted_cycling_rows": trusted_cycling_rows,
        "evidence_channels": evidence_channels,
        "zone2_proof_blockers": zone2_blockers,
        "false_positive_risk": false_positive_risk,
        "false_positive_risk_reasons": sorted(set(false_positive_risk_reasons)),
        "stress_movement_blocked_rows": int_value(movement.get("stress_movement_blocked_rows")),
        "stress_exercise_blocked_rows": int_value(movement.get("stress_exercise_blocked_rows")),
        "activity_states": activity_states,
        "exercise_types": exercise_types,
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


def data_completeness(summary: dict[str, Any], family: str) -> dict[str, Any]:
    observed = observed_signals(summary, family)
    expected = expected_signals(family)
    missing = [signal for signal in expected if not observed.get(signal)]
    return {
        "status": PASS if not missing else FAIL,
        "family": family,
        "expected_required_signals": expected,
        "observed_signals": observed,
        "missing_required_signals": missing,
        "package_versions": dict_value(summary.get("package_versions")),
    }


def drive_integrity_model(summary: dict[str, Any]) -> dict[str, Any]:
    drive = dict_value(summary.get("drive"))
    drive_root = dict_value(summary.get("drive_root"))
    agent_face_rejection = dict_value(summary.get("agent_face_rejection"))
    drive_root_search = dict_value(drive_root.get("drive_root_search"))
    control = dict_value(summary.get("agent_face_control_plane"))
    control_evidence = multi_watch_readiness.agent_face_control_plane_evidence(summary)
    account_ok = int_value(drive.get("account_rows")) > 0 or bool(dict_value(drive.get("account_emails")))
    manifest_rows = int_value(drive.get("manifest_rows"))
    verified = int_value(drive.get("manifest_verified_true"))
    failed = int_value(drive.get("manifest_success_false")) + int_value(drive.get("manifest_verified_false"))
    control_rows = int_value(control.get("rows"))
    control_verified = int_value(control.get("control_plane_verified_true"))
    control_conflicts = int_value(control.get("control_plane_verified_false"))
    fingerprint_verified = int_value(control.get("payload_fingerprint_verified_true"))
    fingerprint_conflicts = int_value(control.get("payload_fingerprint_verified_false"))
    marker_sha_rows = int_value(control.get("marker_payload_sha256_rows"))
    marker_bytes_rows = int_value(control.get("marker_payload_bytes_rows"))
    directive_rows = int_value(control.get("standing_directive_rows"))
    manifest_kinds = dict_value(drive.get("manifest_kinds"))
    operations = dict_value(drive.get("operations"))
    manifest_operations = dict_value(drive.get("manifest_operations"))
    background = drive_background_observed(drive)
    background_status = dict_value(drive.get("background_status"))
    drive_root_present = bool(drive_root) and bool(
        drive_root.get("present")
        or drive_root.get("drive_root_search_present")
        or drive_root.get("agent_face_json_present")
        or drive_root.get("background_file_count")
    )
    duplicate_names = list_value(drive_root.get("drive_root_duplicate_names")) or list_value(
        drive_root_search.get("duplicate_names")
    )
    duplicate_name_count = int_value(drive_root.get("drive_root_duplicate_name_count")) or int_value(
        drive_root_search.get("duplicate_name_count")
    )
    agent_face_drive_search_count = int_value(
        drive_root.get("agent_face_json_drive_search_count")
    ) or int_value(drive_root_search.get("agent_face_json_count"))
    latest_agent_face_drive_file_id = drive_root.get("latest_agent_face_json_drive_file_id") or drive_root_search.get(
        "latest_agent_face_json_file_id"
    )
    latest_agent_face_drive_modified_time = drive_root.get(
        "latest_agent_face_json_drive_modified_time"
    ) or drive_root_search.get("latest_agent_face_json_modified_time")
    latest_agent_face_drive_size_bytes = int_value(
        drive_root.get("latest_agent_face_json_drive_size_bytes")
    ) or int_value(drive_root_search.get("latest_agent_face_json_size_bytes"))
    drive_root_blockers = drive_root_blocker_names(
        drive_root=drive_root,
        duplicate_names=duplicate_names,
        duplicate_name_count=duplicate_name_count,
        agent_face_drive_search_count=agent_face_drive_search_count,
    )
    if bool(agent_face_rejection.get("present")):
        drive_root_blockers = sorted(set([*drive_root_blockers, "agent_face_payload_rejected_on_watch"]))
    control_failure = bool(dict_value(control_evidence.get("conflicts")))
    control_missing = not bool(control_evidence.get("ready")) and not control_failure
    status = (
        FAIL
        if (
            failed > 0
            or manifest_rows <= 0
            or verified <= 0
            or control_failure
            or control_missing
            or drive_root_blockers
        )
        else WARN
        if not account_ok or not background
        else PASS
    )
    return {
        "status": status,
        "account_ok": account_ok,
        "manifest_rows": manifest_rows,
        "manifest_verified_true": verified,
        "manifest_failed_or_unverified_rows": failed,
        "agent_face_control_plane_rows": control_rows,
        "agent_face_control_plane_verified_true": control_verified,
        "agent_face_control_plane_conflicts": control_conflicts,
        "payload_fingerprint_verified_true": fingerprint_verified,
        "payload_fingerprint_conflicts": fingerprint_conflicts,
        "marker_payload_sha256_rows": marker_sha_rows,
        "marker_payload_bytes_rows": marker_bytes_rows,
        "standing_directive_rows": directive_rows,
        "standing_directive_names": dict_value(control.get("standing_directive_names")),
        "standing_directive_required_signals": dict_value(
            control.get("standing_directive_required_signals")
        ),
        "standing_directive_feedback_keys": dict_value(
            control.get("standing_directive_feedback_keys")
        ),
        "unique_decision_ids": int_value(control.get("unique_decision_ids")),
        "control_plane_missing": list_value(control_evidence.get("missing")),
        "control_plane_conflicts": dict_value(control_evidence.get("conflicts")),
        "background_or_agent_face_evidence": background,
        "background_verified_status_rows": 1 if bool(background_status.get("verified")) else 0,
        "background_status_rows": int_value(background_status.get("status_rows")),
        "background_status": background_status,
        "drive_root_present": drive_root_present,
        "drive_root_search_present": bool(
            drive_root.get("drive_root_search_present") or drive_root_search.get("present")
        ),
        "drive_root_duplicate_name_count": duplicate_name_count,
        "drive_root_duplicate_names": duplicate_names,
        "drive_root_blockers": drive_root_blockers,
        "agent_face_rejection": agent_face_rejection,
        "agent_face_rejection_present": bool(agent_face_rejection.get("present")),
        "agent_face_rejection_rows": int_value(agent_face_rejection.get("rows")),
        "agent_face_rejection_latest": dict_value(agent_face_rejection.get("latest")),
        "drive_root_cleanup_plan": dict_value(drive_root.get("drive_root_cleanup_plan")),
        "active_command_manifest": dict_value(drive_root.get("active_command_manifest")),
        "drive_root_contract_failures": string_list(drive_root.get("agent_face_contract_failures")),
        "agent_face_contract_valid": drive_root.get("agent_face_contract_valid"),
        "agent_face_json_present": drive_root.get("agent_face_json_present"),
        "agent_face_json_bytes": int_value(drive_root.get("agent_face_json_bytes")),
        "agent_face_json_drive_search_count": agent_face_drive_search_count,
        "agent_face_json_size_matches_latest_drive_search": drive_root.get(
            "agent_face_json_size_matches_latest_drive_search"
        ),
        "latest_agent_face_json_drive_file_id": latest_agent_face_drive_file_id,
        "latest_agent_face_json_drive_modified_time": latest_agent_face_drive_modified_time,
        "latest_agent_face_json_drive_size_bytes": latest_agent_face_drive_size_bytes,
        "agent_face_payload_expired_at_export_end": drive_root.get(
            "agent_face_payload_expired_at_export_end"
        ),
        "referenced_background_file": drive_root.get("referenced_background_file"),
        "referenced_background_present": drive_root.get("referenced_background_present"),
        "referenced_background_usable_by_size": drive_root.get(
            "referenced_background_usable_by_size"
        ),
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
        "oversize_background_files": string_list(drive_root.get("oversize_background_files")),
        "unreferenced_usable_background_files": string_list(
            drive_root.get("unreferenced_usable_background_files")
        ),
        "operations": dict_value(drive.get("operations")),
        "manifest_kinds": dict_value(drive.get("manifest_kinds")),
        "error_kinds": dict_value(drive.get("error_kinds")),
        "payload_schema_versions": dict_value(control.get("payload_schema_versions")),
        "decision_authorities": dict_value(control.get("decision_authorities")),
        "watch_roles": dict_value(control.get("watch_roles")),
        "control_planes": dict_value(control.get("control_planes")),
        "executor_boundaries": dict_value(control.get("executor_boundaries")),
    }


def drive_root_blocker_names(
    *,
    drive_root: dict[str, Any],
    duplicate_names: list[Any],
    duplicate_name_count: int,
    agent_face_drive_search_count: int,
) -> list[str]:
    blockers: list[str] = []
    drive_root_active = bool(drive_root) and bool(
        drive_root.get("present")
        or drive_root.get("drive_root_search_present")
        or drive_root.get("agent_face_json_present")
        or drive_root.get("background_file_count")
    )
    active_command_manifest = dict_value(drive_root.get("active_command_manifest"))
    active_command_agent_face = dict_value(active_command_manifest.get("agent_face_json"))
    active_command_payload_sha = clean_string(active_command_agent_face.get("local_sha256"))
    drive_root_payload_sha = clean_string(drive_root.get("agent_face_json_sha256"))
    duplicate_name_values = [
        str(dict_value(item).get("name") or item)
        for item in duplicate_names
        if str(dict_value(item).get("name") or item).strip()
    ]
    if duplicate_name_count > 0 or duplicate_name_values:
        blockers.append("duplicate_drive_root_names")
    if agent_face_drive_search_count > 1 or "agent_face.json" in duplicate_name_values:
        blockers.append("duplicate_agent_face_json")
    if (
        drive_root.get("agent_face_json_size_matches_latest_drive_search") is False
        and agent_face_drive_search_count > 0
    ):
        blockers.append("stale_local_agent_face_json")
    if drive_root.get("agent_face_contract_valid") is False:
        blockers.append("drive_root_payload_invalid")
    if drive_root.get("agent_face_payload_expired_at_export_end") is True:
        blockers.append("drive_root_payload_expired")
    if string_list(drive_root.get("oversize_background_files")):
        blockers.append("oversize_drive_background")
    referenced_background = str(drive_root.get("referenced_background_file") or "").strip()
    if referenced_background and drive_root.get("referenced_background_present") is False:
        blockers.append("referenced_drive_background_missing")
    if referenced_background and drive_root.get("referenced_background_usable_by_size") is False:
        blockers.append("referenced_drive_background_oversize")
    referenced_background_search_count = int_value(
        drive_root.get("referenced_background_drive_search_count")
    )
    drive_root_search_present = bool(
        drive_root.get("drive_root_search_present")
        or dict_value(drive_root.get("drive_root_search")).get("present")
    )
    if referenced_background and drive_root_search_present and referenced_background_search_count <= 0:
        blockers.append("referenced_drive_background_missing_from_listing")
    if referenced_background and referenced_background_search_count > 1:
        blockers.append("duplicate_referenced_drive_background")
    if (
        referenced_background
        and drive_root.get("referenced_background_size_matches_latest_drive_search") is False
    ):
        blockers.append("stale_local_drive_background")
    if drive_root_active:
        if not active_command_manifest:
            blockers.append("active_command_manifest_missing")
        elif clean_string(active_command_manifest.get("status")) != "ready":
            blockers.append("active_command_manifest_status_not_ready")
        if active_command_manifest and active_command_manifest.get("ready") is not True:
            blockers.append("active_command_manifest_ready_false")
        if active_command_manifest and active_command_payload_sha is None:
            blockers.append("active_command_manifest_payload_sha_missing")
        if (
            active_command_manifest
            and drive_root_payload_sha is not None
            and active_command_payload_sha is not None
            and active_command_payload_sha != drive_root_payload_sha
        ):
            blockers.append("active_command_manifest_payload_sha_mismatch")
    return sorted(set(blockers))


def observed_signals(summary: dict[str, Any], family: str) -> dict[str, bool]:
    mic = dict_value(summary.get("mic"))
    battery = dict_value(summary.get("battery"))
    drive = dict_value(summary.get("drive"))
    movement = dict_value(summary.get("movement"))
    hrv = dict_value(summary.get("hrv"))
    hrv_quality = hrv_quality_report(summary, family)
    stress = dict_value(summary.get("stress"))
    executor = dict_value(summary.get("agent_executor"))
    update = dict_value(summary.get("agent_update_bundle"))
    priority = dict_value(summary.get("priority_feedback"))
    trace = dict_value(summary.get("watchface_decision_trace"))
    samsung = dict_value(summary.get("samsung"))
    package_versions = dict_value(summary.get("package_versions"))
    event_rates = dict_value(summary.get("event_rates_per_hour"))
    control_plane = multi_watch_readiness.agent_face_control_plane_evidence(summary)
    physiology_ready = (
        int_value(executor.get("physiology_evidence_rows")) > 0
        and int_value(executor.get("physiology_confidence_positive_rows")) > 0
        and int_value(executor.get("physiology_fresh_signal_rows")) > 0
        and int_value(executor.get("physiology_component_score_rows")) > 0
        and int_value(stress.get("rows")) > 0
    )
    signals = {
        "mic_always_on": bool(mic.get("healthy")) and int_value(mic.get("rows")) > 0,
        "battery_runtime": int_value(battery.get("rows")) > 0 or battery.get("projected_runtime_hours") is not None,
        "drive_account": int_value(drive.get("account_rows")) > 0 or bool(dict_value(drive.get("account_emails"))),
        "drive_manifest": int_value(drive.get("manifest_verified_true")) > 0,
        "drive_control_plane": bool(control_plane.get("ready")),
        "heart_rate": number_value(event_rates.get("heart_rate")) is not None and number_value(event_rates.get("heart_rate")) > 0,
        "movement": int_value(movement.get("observed_rate_rows")) > 0 or int_value(movement.get("rows")) > 0,
        "physiology_baseline": physiology_ready,
        "executor_contract": int_value(executor.get("rows")) > 0 and int_value(executor.get("boss_true")) > 0,
        "watchface_decision_trace": not agent_watchface_trace.contract_issues(trace),
        "agent_update_bundle": int_value(update.get("rows")) > 0,
        "priority_feedback": int_value(priority.get("events")) > 0,
        "drive_background_or_agent_face": (
            drive_background_observed(drive)
        ),
        "accepted_hrv": int_value(hrv.get("accepted_rows")) > 0,
        "hrv_quality_audit": bool(hrv_quality.get("quality_audit_ready")),
        "hrv_scored_stress": int_value(stress.get("hrv_scored_component_rows")) > 0,
        "samsung_ibi": int_value(samsung.get("heart_rate_continuous_ibi_packet_rows")) > 0,
        "package_versions_current": bool(package_versions.get("current"))
        or bool(package_versions.get("package_versions_current")),
    }
    if family != "samsung_watch5_pro":
        signals["accepted_hrv"] = True
        signals["hrv_quality_audit"] = True
        signals["hrv_scored_stress"] = True
        signals["samsung_ibi"] = True
    return signals


def drive_background_observed(drive: dict[str, Any]) -> bool:
    background_status = dict_value(drive.get("background_status"))
    return (
        counter_sum(dict_value(drive.get("manifest_kinds")), AGENT_FACE_BACKGROUND_KIND_KEYS) > 0
        or counter_sum(
            dict_value(drive.get("operations")),
            AGENT_FACE_BACKGROUND_DOWNLOAD_OPERATIONS,
        ) > 0
        or counter_sum(
            dict_value(drive.get("manifest_operations")),
            AGENT_FACE_BACKGROUND_DOWNLOAD_OPERATIONS,
        ) > 0
        or bool(background_status.get("verified"))
        or int_value(background_status.get("status_rows")) > 0
    )


def expected_signals(family: str) -> list[str]:
    base = [
        "mic_always_on",
        "battery_runtime",
        "drive_account",
        "drive_manifest",
        "drive_control_plane",
        "heart_rate",
        "movement",
        "physiology_baseline",
        "executor_contract",
        "watchface_decision_trace",
        "agent_update_bundle",
        "priority_feedback",
        "drive_background_or_agent_face",
        "package_versions_current",
    ]
    if family == "samsung_watch5_pro":
        return base + ["samsung_ibi", "accepted_hrv", "hrv_quality_audit", "hrv_scored_stress"]
    return base


def score_microphone(summary: dict[str, Any]) -> int:
    mic = dict_value(summary.get("mic"))
    if not mic:
        return 0
    score = 100 if bool(mic.get("healthy")) else 50
    if not bool(mic.get("continuous")):
        score -= 30
    if int_value(mic.get("mic_silenced_true")) > 0:
        score -= 40
    return clamp_score(score)


def score_heart_rate(summary: dict[str, Any]) -> int:
    rate = number_value(dict_value(summary.get("event_rates_per_hour")).get("heart_rate"))
    dynamic_rows = int_value(dict_value(summary.get("dynamic")).get("health_snapshot_rows"))
    if rate is not None and rate > 0:
        return 100
    if dynamic_rows > 0:
        return 70
    return 0


def score_hrv(summary: dict[str, Any], family: str) -> int:
    if family != "samsung_watch5_pro" and int_value(dict_value(summary.get("hrv")).get("accepted_rows")) <= 0:
        return 80
    evidence = hrv_quality_report(summary, family)
    accepted = int_value(evidence.get("accepted_rows"))
    rejected = int_value(evidence.get("rejected_rows"))
    if accepted <= 0:
        return 0 if family == "samsung_watch5_pro" else 50
    penalty = 0
    total = max(1, accepted + rejected)
    penalty += min(12, int((rejected / total) * 16))
    sensor_gap_reset = int_value(evidence.get("sensor_gap_reset_rejections"))
    penalty += min(15, int((sensor_gap_reset / total) * 22))
    quality_average = number_value(evidence.get("quality_average"))
    if quality_average is None:
        if family == "samsung_watch5_pro":
            penalty += 8
    elif quality_average < 0.4:
        penalty += 12
    elif quality_average < 0.7:
        penalty += 6
    stress_quality_average = number_value(evidence.get("stress_hrv_quality_weight_average"))
    if stress_quality_average is not None and stress_quality_average < 0.4:
        penalty += 4
    clean_rr_average = number_value(evidence.get("clean_rr_average"))
    if clean_rr_average is not None and clean_rr_average < 4.0:
        penalty += 5
    if int_value(evidence.get("clears_accepted_without_previous_rows")) > 0:
        penalty += min(4, int_value(evidence.get("clears_accepted_without_previous_rows")))
    return clamp_score(100 - penalty)


def hrv_quality_report(summary: dict[str, Any], family: str) -> dict[str, Any]:
    hrv = dict_value(summary.get("hrv"))
    stress = dict_value(summary.get("stress"))
    accepted = int_value(hrv.get("accepted_rows"))
    rejected = int_value(hrv.get("rejected_rows"))
    rejection_reasons = dict_value(hrv.get("rejection_reasons"))
    quality = dict_value(hrv.get("quality"))
    rejected_quality = dict_value(hrv.get("rejected_quality"))
    clean_rr = dict_value(hrv.get("clean_rr_count"))
    raw_rr = dict_value(hrv.get("raw_rr_count"))
    low_confidence_rr = dict_value(hrv.get("low_confidence_rr_count"))
    stress_quality_weight = dict_value(stress.get("hrv_quality_weight"))
    stress_diagnostic_adjustment = dict_value(stress.get("hrv_diagnostic_adjustment"))
    stress_hrv_score = dict_value(stress.get("hrv_score"))
    total_windows = accepted + rejected
    sensor_gap_reset = int_value(rejection_reasons.get("sensor_gap_reset"))
    quality_count = int_value(quality.get("count"))
    clean_rr_count = int_value(clean_rr.get("count"))
    raw_rr_count = int_value(raw_rr.get("count"))
    low_confidence_rr_count = int_value(low_confidence_rr.get("count"))
    stress_quality_count = int_value(stress_quality_weight.get("count"))
    stress_diagnostic_adjustment_count = int_value(stress_diagnostic_adjustment.get("count"))
    stress_hrv_score_count = int_value(stress_hrv_score.get("count"))
    stress_hrv_scored_component_rows = int_value(stress.get("hrv_scored_component_rows"))
    quality_average = number_value(quality.get("average"))
    stress_quality_average = number_value(stress_quality_weight.get("average"))
    clean_rr_average = number_value(clean_rr.get("average"))
    raw_rr_average = number_value(raw_rr.get("average"))
    low_confidence_rr_average = number_value(low_confidence_rr.get("average"))
    clears_with_previous = int_value(hrv.get("clears_accepted_with_previous_rows"))
    clears_without_previous = int_value(hrv.get("clears_accepted_without_previous_rows"))
    preserved_accepted = int_value(hrv.get("preserved_accepted_rows"))
    flags: list[str] = []
    if family == "samsung_watch5_pro" and accepted <= 0:
        flags.append("accepted_rmssd_missing")
    audit_counts = {
        "hrv_quality": quality_count,
        "hrv_clean_rr_count": clean_rr_count,
        "hrv_raw_rr_count": raw_rr_count,
        "hrv_low_confidence_rr_count": low_confidence_rr_count,
        "stress_hrv_score": stress_hrv_score_count,
        "stress_hrv_scored_component_rows": stress_hrv_scored_component_rows,
        "stress_hrv_quality_weight": stress_quality_count,
        "stress_hrv_diagnostic_adjustment": stress_diagnostic_adjustment_count,
    }
    audit_missing_fields = [
        key for key, count in audit_counts.items() if accepted > 0 and count <= 0
    ]
    quality_audit_ready = accepted > 0 and not audit_missing_fields
    if accepted > 0 and audit_missing_fields:
        flags.append("hrv_quality_audit_missing")
    if quality_average is not None and quality_average < 0.4:
        flags.append("accepted_hrv_quality_low")
    if stress_quality_average is not None and stress_quality_average < 0.4:
        flags.append("stress_hrv_quality_weight_low")
    if sensor_gap_reset > max(25, accepted):
        flags.append("sensor_gap_reset_churn_high")
    if clears_without_previous > 0:
        flags.append("legacy_no_prior_reset_clears_present")
    if clean_rr_average is not None and clean_rr_average < 4.0:
        flags.append("clean_rr_average_low")
    retained_low_confidence = accepted > 0 and any(
        flag
        in {
            "accepted_hrv_quality_low",
            "stress_hrv_quality_weight_low",
            "sensor_gap_reset_churn_high",
            "clean_rr_average_low",
        }
        for flag in flags
    )
    if family != "samsung_watch5_pro" and accepted <= 0:
        state = NOT_REQUIRED
    elif accepted <= 0:
        state = FAIL
    elif "hrv_quality_audit_missing" in flags:
        state = WARN
    elif retained_low_confidence:
        state = "low_confidence_retained"
    else:
        state = "usable"
    return {
        "state": state,
        "accepted_rows": accepted,
        "rejected_rows": rejected,
        "quality_audit_ready": quality_audit_ready,
        "quality_audit_missing_fields": audit_missing_fields,
        "quality_audit_counts": audit_counts,
        "retained_low_confidence": retained_low_confidence,
        "quality_average": quality_average,
        "quality_count": quality_count,
        "quality_min": number_value(quality.get("min")),
        "quality_max": number_value(quality.get("max")),
        "rejected_quality_average": number_value(rejected_quality.get("average")),
        "stress_hrv_quality_weight_average": stress_quality_average,
        "stress_hrv_quality_weight_count": stress_quality_count,
        "stress_hrv_diagnostic_adjustment_count": stress_diagnostic_adjustment_count,
        "stress_hrv_score_count": stress_hrv_score_count,
        "stress_hrv_scored_component_rows": stress_hrv_scored_component_rows,
        "stress_hrv_weight_average": number_value(dict_value(stress.get("hrv_weight")).get("average")),
        "clean_rr_average": clean_rr_average,
        "raw_rr_average": raw_rr_average,
        "low_confidence_rr_average": low_confidence_rr_average,
        "sensor_gap_reset_rejections": sensor_gap_reset,
        "rejection_ratio": round(rejected / total_windows, 3) if total_windows > 0 else None,
        "sensor_gap_reset_rejection_share": round(sensor_gap_reset / total_windows, 3)
        if total_windows > 0
        else None,
        "clears_accepted_rows": int_value(hrv.get("clears_accepted_rows")),
        "clears_accepted_with_previous_rows": clears_with_previous,
        "clears_accepted_without_previous_rows": clears_without_previous,
        "preserved_accepted_rows": preserved_accepted,
        "rejection_reasons": rejection_reasons,
        "flags": flags,
    }


def score_movement(summary: dict[str, Any]) -> int:
    movement = dict_value(summary.get("movement"))
    if int_value(movement.get("observed_rate_rows")) > 0:
        return 100
    if int_value(movement.get("rows")) > 0 or int_value(movement.get("motion_summary_rows")) > 0:
        return 70
    return 0


def score_battery(summary: dict[str, Any]) -> int:
    battery = dict_value(summary.get("battery"))
    if bool(battery.get("meets_16h_target")):
        return 100
    projected = number_value(battery.get("projected_runtime_hours"))
    if projected is None:
        return 30
    return clamp_score(int((projected / 16.0) * 100))


def score_drive(summary: dict[str, Any]) -> int:
    drive = dict_value(summary.get("drive"))
    control = dict_value(summary.get("agent_face_control_plane"))
    control_evidence = multi_watch_readiness.agent_face_control_plane_evidence(summary)
    if int_value(drive.get("manifest_success_false")) > 0 or int_value(drive.get("manifest_verified_false")) > 0:
        return 30
    if dict_value(control_evidence.get("conflicts")):
        return 30
    if int_value(drive.get("manifest_verified_true")) > 0 and (
        int_value(drive.get("account_rows")) > 0 or bool(dict_value(drive.get("account_emails")))
    ):
        if bool(control_evidence.get("ready")):
            return 100
        if int_value(control.get("control_plane_verified_true")) > 0:
            return 70
        return 50
    if int_value(drive.get("manifest_rows")) > 0:
        return 70
    return 0


def score_samsung_ibi(summary: dict[str, Any]) -> int:
    samsung = dict_value(summary.get("samsung"))
    if int_value(samsung.get("heart_rate_continuous_ibi_packet_rows")) <= 0:
        return 0
    if int_value(samsung.get("heart_rate_tracker_started_rows")) <= 0 and not bool(samsung.get("heart_rate_tracker_started")):
        return 70
    return 100


def sensor_quality_reasons(summary: dict[str, Any], family: str, scores: dict[str, int]) -> list[str]:
    reasons = []
    for name, score in scores.items():
        if score < 80:
            reasons.append(f"{name}_score_{score}")
    hrv_quality = hrv_quality_report(summary, family)
    for flag in list_value(hrv_quality.get("flags")):
        reasons.append(f"hrv_{flag}")
    quality_average = number_value(hrv_quality.get("quality_average"))
    if quality_average is not None and quality_average < 0.7:
        reasons.append(f"hrv_quality_average_{quality_average:.2f}")
    stress_quality_average = number_value(hrv_quality.get("stress_hrv_quality_weight_average"))
    if stress_quality_average is not None and stress_quality_average < 0.7:
        reasons.append(f"stress_hrv_quality_weight_average_{stress_quality_average:.2f}")
    reset_rejections = int_value(hrv_quality.get("sensor_gap_reset_rejections"))
    if reset_rejections > 0:
        reasons.append(f"hrv_sensor_gap_reset_rejections_{reset_rejections}")
    if family == "samsung_watch5_pro" and scores.get("hrv", 0) < 80:
        reasons.append("watch5_requires_accepted_ibi_rmssd")
    compaction = dict_value(summary.get("health_evidence_compaction"))
    if (
        int_value(compaction.get("compacted_rows")) > 0
        and int_value(compaction.get("raw_probe_reference_rows")) <= 0
        and int_value(dict_value(summary.get("samsung")).get("raw_sensor_probe_rows")) > 0
    ):
        reasons.append("raw_probe_references_missing_from_compacted_rows")
    if int_value(dict_value(summary.get("movement")).get("observed_rate_stale_true")) > 0:
        reasons.append("movement_observed_rate_stale")
    return reasons


def non_mic_battery_actions(pressure: str) -> list[str]:
    if pressure == "high":
        return [
            "increase_recording_upload_interval",
            "increase_health_upload_interval",
            "reduce_investigation_upload_frequency",
            "preserve_microphone_capture",
        ]
    if pressure == "unknown":
        return ["collect_hourly_battery_runtime_rows", "preserve_microphone_capture"]
    return ["keep_current_non_mic_cadence", "preserve_microphone_capture"]


def recommended_actions(
    item_reports: list[dict[str, Any]],
    watch_cards: list[dict[str, Any]],
    primary_label: str | None,
) -> list[dict[str, Any]]:
    actions: list[dict[str, Any]] = []
    primary = next((watch for watch in watch_cards if watch["label"] == primary_label), None)
    if primary is None and watch_cards:
        primary = watch_cards[0]
    for report in item_reports:
        if report["status"] != PASS:
            actions.append(
                {
                    "source_item": report["id"],
                    "priority": "high" if report["status"] == FAIL else "medium",
                    "target": "agent",
                    "action": action_for_report(report),
                }
            )
    if primary is not None:
        feedback = dict_value(primary.get("feedback"))
        if int_value(feedback.get("priority_feedback_events")) > 0:
            actions.append(
                {
                    "source_item": "item_2_feedback_dashboard",
                    "priority": "medium",
                    "target": "agent",
                    "action": (
                        f"use_{primary['label']}_priority_feedback_keys_to_tune_next_agent_face_payload"
                    ),
                }
            )
    return actions


def action_for_report(report: dict[str, Any]) -> str:
    if report["id"] == "item_8_drive_control_plane_integrity":
        evidence = dict_value(report.get("evidence"))
        root_blockers = dict_value(evidence.get("drive_root_blockers_by_watch"))
        if root_blockers:
            flattened = {
                str(blocker)
                for blockers in root_blockers.values()
                for blocker in list_value(blockers)
            }
            if "agent_face_payload_rejected_on_watch" in flattened:
                return (
                    "publish_valid_agent_drive_payload_and_clear_agent_face_rejection_before_next_"
                    "agent_decision"
                )
            if dict_value(evidence.get("drive_root_cleanup_plan_by_watch")):
                return (
                    "execute_drive_root_cleanup_plan_archive_duplicates_publish_one_signed_agent_face_json_"
                    "and_rerun_drive_root_prepublish_before_next_agent_decision"
                )
            return (
                "remove_or_archive_duplicate_drive_root_names_publish_one_signed_agent_face_json_"
                "and_rerun_drive_root_prepublish_before_next_agent_decision"
            )
    if report["id"] == "item_7_data_completeness_audit":
        evidence = dict_value(report.get("evidence"))
        if (
            list_value(evidence.get("field_proof_failing_watches"))
            or list_value(evidence.get("field_proof_warning_watches"))
        ):
            return "collect_post_install_field_proof_requirements_and_rerun_export_pipeline"
    mapping = {
        "item_2_feedback_dashboard": "collect_priority_feedback_update_bundle_overlay_audit_and_drive_backed_trace_rows",
        "item_3_personalized_physiology_baselines": "schedule_baseline_collection_payloads_and_keep_stress_conservative",
        "item_4_sensor_quality_scoring": "request_sensor_quality_recovery_or_reduce_decision_confidence",
        "item_5_per_watch_battery_energy_model": "tune_non_mic_cadences_from_energy_model",
        "item_6_stronger_cycling_detection": "run_field_protocol_cycling_zone2_phase_and_collect_false_positive_evidence",
        "item_7_data_completeness_audit": "request_missing_family_specific_signals_before_acceptance",
        "item_8_drive_control_plane_integrity": "repair_drive_manifest_or_payload_integrity_before_next_agent_decision",
    }
    return mapping.get(report["id"], "inspect_dashboard_report")


def drive_payload_guidance(actions: list[dict[str, Any]]) -> dict[str, Any]:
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
            **agent_handoff.standing_directives_guidance(),
            "cadence_is_regular_not_just_in_time": True,
            "watch_role": "execute_and_report_evidence",
            "agent_role": "choose_priorities_and_adjust_next_payload",
        },
        "recommended_payload_focus": [item["action"] for item in actions[:8]],
        "validation_command": (
            "python3 skills/clawhark-watch/scripts/agent_payload_contract.py --file agent_face.json --strict"
        ),
    }


def item(identifier: str, title: str, status: str, detail: str, evidence: dict[str, Any]) -> dict[str, Any]:
    return {
        "id": identifier,
        "title": title,
        "status": status,
        "detail": detail,
        "evidence": evidence,
    }


def render_markdown(dashboard: dict[str, Any]) -> str:
    lines = [
        "# Agent Intelligence Dashboard",
        "",
        f"Overall status: {dashboard['overall_status']}",
        f"Primary watch: {dashboard.get('primary_watch') or 'none'}",
        f"Agent regular skills: {len(list_value(dict_value(dashboard.get('agent_skill_pack')).get('skills')))}",
        "",
        "## Item Reports",
        "",
    ]
    for report in list_value(dashboard.get("item_reports")):
        lines.append(f"- {report['id']}: {report['status']} - {report['detail']}")
    lines += ["", "## Watch Evidence", ""]
    for watch in list_value(dashboard.get("watches")):
        scores = dict_value(dict_value(watch.get("sensor_quality")).get("scores"))
        missing = list_value(dict_value(watch.get("data_completeness")).get("missing_required_signals"))
        lines.append(
            f"- {watch['label']} ({watch['family']}): ready={str(watch['ready']).lower()}, "
            f"scores={scores}, missing={missing}"
        )
    lines += ["", "## Recommended Agent Actions", ""]
    actions = list_value(dashboard.get("recommended_agent_actions"))
    if actions:
        for action in actions:
            lines.append(f"- {action['priority']}: {action['action']}")
    else:
        lines.append("- none")
    return "\n".join(lines)


def per_watch(watch_cards: list[dict[str, Any]], key: str) -> dict[str, Any]:
    return {watch["label"]: watch[key] for watch in watch_cards}


def combined_status(statuses: list[str]) -> str:
    if any(status == FAIL for status in statuses):
        return FAIL
    if any(status == WARN for status in statuses):
        return WARN
    return PASS


def resolve_artifact(root: Path, value: Any) -> Path:
    raw = str(value or "")
    path = Path(raw)
    return path if path.is_absolute() else root / path


def load_json(path: Path) -> dict[str, Any]:
    return json.loads(path.read_text())


def infer_family_from_summary(label: Any, summary: dict[str, Any]) -> str:
    return multi_watch_readiness.infer_family(str(label or "watch"), summary)


def dict_value(value: Any) -> dict[str, Any]:
    return value if isinstance(value, dict) else {}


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


def string_list(value: Any) -> list[str]:
    return [str(item) for item in list_value(value) if isinstance(item, str) and item.strip()]


def clean_string(value: Any) -> str | None:
    if not isinstance(value, str):
        return None
    stripped = value.strip()
    return stripped if stripped else None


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


def numeric_count(value: Any) -> int:
    return int_value(dict_value(value).get("count"))


def clamp_score(value: int) -> int:
    return max(0, min(100, int(value)))


if __name__ == "__main__":
    raise SystemExit(main(sys.argv[1:]))
