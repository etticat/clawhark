#!/usr/bin/env python3
"""Audit whether the Agent executor goal is actually complete."""

from __future__ import annotations

import argparse
import hashlib
import json
import sys
from pathlib import Path
from typing import Any


SCRIPT_DIR = Path(__file__).resolve().parent
REPO_ROOT = SCRIPT_DIR.parents[2]
DEFAULT_TRACKER = REPO_ROOT / "docs" / "AGENT_EXECUTOR_TRACKER.md"
if str(SCRIPT_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPT_DIR))

import agent_command_evidence  # noqa: E402
import agent_face_payload  # noqa: E402
import agent_acceptance_verify  # noqa: E402
import agent_battery_simulation  # noqa: E402
import agent_field_proof_contract  # noqa: E402
import agent_final_install_evidence  # noqa: E402
import agent_field_protocol  # noqa: E402
import agent_handoff  # noqa: E402
import agent_watchface_trace  # noqa: E402
import multi_watch_readiness  # noqa: E402

PASS = "pass"
FAIL = "fail"
UNVERIFIED = "unverified"
NOT_REQUIRED = "not_required"
DEFAULT_REQUIRED_FAMILIES = ["pixel_watch", "samsung_watch5_pro"]
FINAL_INSTALL_FACT_CHECKS = [
    "installed",
    "watchface_package_installed",
    "package_versions_current",
    "watchface_selected",
    "tested",
    "mic_unsilenced",
    "drive_upload_verified",
    "watchface_opens_clawhark",
    "agent_executor_contract_verified",
    "watchface_decision_trace_verified",
    "agent_drive_payload_verified",
    "agent_watchface_plan_verified",
    "agent_drive_background_verified",
    "rotation_locked",
]
FINAL_INSTALL_PROOF_BLOCKER_FIELDS = {
    "package_versions_current": "adb_probe.package_version_blockers",
    "agent_executor_contract_verified": "agent_executor_contract_blockers",
    "watchface_decision_trace_verified": "watchface_decision_trace_blockers",
    "agent_drive_payload_verified": "agent_drive_payload_blockers",
    "agent_watchface_plan_verified": "agent_watchface_plan_blockers",
    "agent_drive_background_verified": "agent_drive_background_blockers",
    "hrv_verified": "hrv_blockers",
}
ALLOWED_FINAL_INSTALL_SOURCES = {
    "adb_probe",
    "post_install_pipeline_matrix",
    "external_confirmation",
}
REQUIRED_FINAL_INSTALL_SOURCES = {
    "installed": {"adb_probe"},
    "watchface_package_installed": {"adb_probe"},
    "package_versions_current": {"adb_probe"},
    "watchface_selected": {"adb_probe"},
    "tested": {"adb_probe", "post_install_pipeline_matrix"},
    "mic_unsilenced": {"adb_probe"},
    "drive_upload_verified": {"post_install_pipeline_matrix"},
    "watchface_opens_clawhark": {"adb_probe"},
    "agent_executor_contract_verified": {"adb_probe"},
    "watchface_decision_trace_verified": {"adb_probe"},
    "agent_drive_payload_verified": {"adb_probe"},
    "agent_watchface_plan_verified": {"adb_probe"},
    "agent_drive_background_verified": {"adb_probe"},
    "rotation_locked": {"adb_probe"},
    "hrv_verified": {"adb_probe", "post_install_pipeline_matrix"},
}
EXECUTOR_ROLE_DECISION_CONTRACT = {
    "DirectAgentExecutor": ("ExecuteAgent", "Agent"),
    "JustInTimeOverlay": ("ApplyLocalOverlay", "WatchOverlay"),
    "SafetyRecovery": ("SafetyPreempt", "WatchSafety"),
}


def main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("pipeline_dir", type=Path, help="Output directory from agent_export_pipeline.py")
    parser.add_argument(
        "--tracker",
        type=Path,
        default=DEFAULT_TRACKER,
        help="Local tracker that records the requested item 2-8 scope.",
    )
    parser.add_argument(
        "--require-family",
        action="append",
        choices=("pixel_watch", "samsung_watch5_pro", "generic_wear_os"),
        help="Required watch family. Defaults to Pixel plus Samsung Watch5 Pro.",
    )
    parser.add_argument(
        "--verification-json",
        action="append",
        type=Path,
        default=[],
        help="JSON file with command/build proof, e.g. {\"commands\":[{\"name\":\"...\",\"exit_code\":0}]}",
    )
    parser.add_argument(
        "--install-evidence",
        type=Path,
        help="JSON file proving final per-watch install/runtime validation after the final install.",
    )
    parser.add_argument(
        "--field-protocol",
        type=Path,
        help="Directory or JSON from agent_field_protocol.py used before the final field run.",
    )
    parser.add_argument("--format", choices=("json", "markdown"), default="json")
    parser.add_argument("--strict", action="store_true", help="Exit non-zero unless every requirement passes.")
    args = parser.parse_args(argv)

    required_families = args.require_family or DEFAULT_REQUIRED_FAMILIES
    audit = build_audit(
        pipeline_dir=args.pipeline_dir,
        tracker_path=args.tracker,
        required_families=required_families,
        verification_json_paths=args.verification_json,
        install_evidence_path=args.install_evidence,
        field_protocol_path=args.field_protocol,
    )
    if args.format == "markdown":
        print(render_markdown(audit))
    else:
        print(json.dumps(audit, indent=2, sort_keys=True))
    return 1 if args.strict and not audit["overall_complete"] else 0


def build_audit(
    *,
    pipeline_dir: Path,
    tracker_path: Path = DEFAULT_TRACKER,
    required_families: list[str] | None = None,
    verification_json_paths: list[Path] | None = None,
    install_evidence_path: Path | None = None,
    field_protocol_path: Path | None = None,
) -> dict[str, Any]:
    required = required_families or DEFAULT_REQUIRED_FAMILIES
    verification_paths = verification_json_paths or []
    pipeline_dir = pipeline_dir.resolve()
    tracker_path = tracker_path.resolve()

    manifest_path = pipeline_dir / "manifest.json"
    matrix_path = pipeline_dir / "multi_watch_readiness.json"
    handoff_path = pipeline_dir / "agent_handoff.json"
    manifest = load_json_or_none(manifest_path)
    matrix = load_json_or_none(matrix_path)
    handoff = load_json_or_none(handoff_path)
    artifacts = dict_value(manifest.get("artifacts") if isinstance(manifest, dict) else None)
    dashboard_path = resolve_artifact(pipeline_dir, artifacts.get("agent_intelligence_dashboard_json"))
    battery_simulation_path = resolve_artifact(pipeline_dir, artifacts.get("agent_battery_simulation_json"))
    dashboard = load_json_or_none(dashboard_path)
    battery_simulation = load_json_or_none(battery_simulation_path)
    matrix_overall_ready = bool(matrix.get("overall_ready")) if isinstance(matrix, dict) else False
    watch_reports = [
        {**watch, "_matrix_overall_ready": matrix_overall_ready}
        for watch in list_value(matrix.get("watches") if isinstance(matrix, dict) else None)
        if isinstance(watch, dict)
    ]
    watch_summaries = load_watch_summaries(pipeline_dir, manifest)
    watch_feedback_packets = load_watch_feedback_packets(pipeline_dir, manifest)
    verification = load_verification(verification_paths)
    install_evidence = load_json_or_none(install_evidence_path) if install_evidence_path else None
    field_protocol = load_field_protocol_validation(field_protocol_path)

    context = {
        "pipeline_dir": str(pipeline_dir),
        "tracker": str(tracker_path),
        "required_families": required,
        "manifest": manifest,
        "matrix": matrix,
        "handoff": handoff,
        "dashboard": dashboard,
        "dashboard_path": str(dashboard_path),
        "battery_simulation": battery_simulation,
        "battery_simulation_path": str(battery_simulation_path),
        "watch_reports": watch_reports,
        "watch_summaries": watch_summaries,
        "watch_feedback_packets": watch_feedback_packets,
        "verification": verification,
        "install_evidence": install_evidence,
        "field_protocol": field_protocol,
    }
    requirements = [
        tracker_scope_requirement(context),
        pipeline_artifacts_requirement(context, manifest_path, matrix_path, handoff_path),
        field_protocol_requirement(context),
        agent_intelligence_dashboard_requirement(context),
        field_proof_validation_requirement(context),
        required_families_requirement(context),
        mic_contract_requirement(context),
        battery_governor_requirement(context),
        capability_layer_requirement(context),
        drive_manifest_requirement(context),
        physiology_requirement(context),
        movement_cycling_requirement(context),
        agent_feedback_loop_requirement(context),
        tests_and_build_requirement(context),
        final_install_requirement(context),
    ]
    failed = [item["id"] for item in requirements if item["status"] == FAIL]
    unverified = [item["id"] for item in requirements if item["status"] == UNVERIFIED]
    return {
        "schema_version": 1,
        "role": "agent_executor_completion_audit",
        "decision_authority": "Agent",
        "watch_role": "executor_only",
        "overall_complete": not failed and not unverified,
        "overall_status": "complete" if not failed and not unverified else "failed" if failed else "incomplete",
        "failed_requirements": failed,
        "unverified_requirements": unverified,
        "pipeline_dir": str(pipeline_dir),
        "tracker": str(tracker_path),
        "required_families": required,
        "requirements": requirements,
    }


def load_field_protocol_validation(path: Path | None) -> dict[str, Any]:
    if path is None:
        return {"path": None, "validation": None}
    protocol_path = agent_field_protocol.protocol_json_path(path)
    if not protocol_path.is_file():
        return {
            "path": str(path),
            "validation": {
                "valid": False,
                "failures": [f"{protocol_path} missing"],
                "warnings": [],
                "phase_count": 0,
                "payload_count": 0,
            },
        }
    try:
        protocol = json.loads(protocol_path.read_text())
    except json.JSONDecodeError as error:
        return {
            "path": str(path),
            "validation": {
                "valid": False,
                "failures": [f"{protocol_path} is not valid JSON: {error}"],
                "warnings": [],
                "phase_count": 0,
                "payload_count": 0,
            },
        }
    validation = agent_field_protocol.validate_protocol(
        protocol,
        path if path.is_dir() else protocol_path.parent,
        require_payload_files=True,
    )
    return {"path": str(path), "validation": validation}


def tracker_scope_requirement(context: dict[str, Any]) -> dict[str, Any]:
    tracker_path = Path(context["tracker"])
    if not tracker_path.is_file():
        return requirement(
            "tracker_scope",
            "Tracker preserves the original item 2-8 scope",
            FAIL,
            "Tracker file is missing.",
            {"path": str(tracker_path)},
        )
    text = tracker_path.read_text()
    fragments = [
        "Agent owns the decision plan",
        "The watch executes that plan",
        "The microphone must remain always on",
        "End-to-end tests on Pixel Watch and Galaxy Watch5 Pro",
    ] + [f"| {index} |" for index in range(2, 9)]
    missing = [fragment for fragment in fragments if fragment not in text]
    return requirement(
        "tracker_scope",
        "Tracker preserves the original item 2-8 scope",
        PASS if not missing else FAIL,
        "Tracker includes the Agent boss/watch employee invariant and item 2-8 table."
        if not missing
        else "Tracker no longer proves the full requested scope.",
        {"missing_fragments": missing},
    )


def pipeline_artifacts_requirement(
    context: dict[str, Any],
    manifest_path: Path,
    matrix_path: Path,
    handoff_path: Path,
) -> dict[str, Any]:
    manifest = dict_value(context.get("manifest"))
    missing = [
        str(path)
        for path in [manifest_path, matrix_path, handoff_path]
        if not path.is_file()
    ]
    watch_artifacts: list[str] = []
    for watch in list_value(manifest.get("watches")):
        if not isinstance(watch, dict):
            continue
        for key in ["summary_json", "feedback_json", "feedback_markdown"]:
            resolved = resolve_artifact(Path(context["pipeline_dir"]), watch.get(key))
            watch_artifacts.append(str(resolved))
            if not resolved.is_file():
                missing.append(str(resolved))
    artifacts = dict_value(manifest.get("artifacts"))
    for key in [
        "multi_watch_readiness_json",
        "agent_handoff_json",
        "agent_intelligence_dashboard_json",
        "agent_intelligence_dashboard_markdown",
        "agent_battery_simulation_json",
        "agent_battery_simulation_markdown",
    ]:
        resolved = resolve_artifact(Path(context["pipeline_dir"]), artifacts.get(key))
        if not resolved.is_file():
            missing.append(str(resolved))
    return requirement(
        "pipeline_artifacts",
        "Pipeline emits reproducible Agent evidence artifacts",
        PASS if not missing and manifest.get("role") == "agent_export_pipeline_manifest" else FAIL,
        "Pipeline manifest, matrix, handoff, summaries, and feedback packets are present."
        if not missing
        else "One or more required pipeline artifacts are missing.",
        {
            "missing_artifacts": sorted(set(missing)),
            "watch_artifacts": watch_artifacts,
            "manifest_role": manifest.get("role"),
        },
    )


def field_protocol_requirement(context: dict[str, Any]) -> dict[str, Any]:
    field_protocol = dict_value(context.get("field_protocol"))
    validation = dict_value(field_protocol.get("validation"))
    path = field_protocol.get("path")
    if not path:
        return requirement(
            "field_protocol",
            "Field protocol proves Agent-planned evidence phases before final acceptance",
            UNVERIFIED,
            "No Agent field protocol artifact was provided.",
            {"path": None},
        )
    status = PASS if bool(validation.get("valid")) else FAIL
    return requirement(
        "field_protocol",
        "Field protocol proves Agent-planned evidence phases before final acceptance",
        status,
        "Field protocol payloads, phases, and expected priority-learning contract are valid."
        if status == PASS
        else "Field protocol artifact is missing, malformed, or fails strict validation.",
        {
            "path": path,
            "valid": bool(validation.get("valid")),
            "failures": list_value(validation.get("failures")),
            "warnings": list_value(validation.get("warnings")),
            "phase_count": int_value(validation.get("phase_count")),
            "payload_count": int_value(validation.get("payload_count")),
            "payload_feedback_key_count": int_value(
                validation.get("payload_feedback_key_count")
            ),
            "phase_expected_feedback_key_count": int_value(
                validation.get("phase_expected_feedback_key_count")
            ),
            "required_phases": list_value(validation.get("required_phases")),
            "required_payloads": list_value(validation.get("required_payloads")),
        },
    )


def agent_intelligence_dashboard_requirement(context: dict[str, Any]) -> dict[str, Any]:
    dashboard = dict_value(context.get("dashboard"))
    required_items = {
        "item_2_feedback_dashboard",
        "item_3_personalized_physiology_baselines",
        "item_4_sensor_quality_scoring",
        "item_5_per_watch_battery_energy_model",
        "item_6_stronger_cycling_detection",
        "item_7_data_completeness_audit",
        "item_8_drive_control_plane_integrity",
    }
    reports = [
        item
        for item in list_value(dashboard.get("item_reports"))
        if isinstance(item, dict)
    ]
    present_items = {str(item.get("id")) for item in reports}
    missing_items = sorted(required_items - present_items)
    failing_items = sorted(
        str(item.get("id"))
        for item in reports
        if item.get("status") == FAIL and str(item.get("id")) in required_items
    )
    regular_cycle = agent_handoff.validate_regular_planning_cycle(
        dict_value(dashboard.get("agent_regular_planning_cycle"))
    )
    skill_pack = agent_handoff.validate_agent_skill_pack(
        dict_value(dashboard.get("agent_skill_pack"))
    )
    dashboard_ok = (
        dashboard.get("role") == "agent_intelligence_dashboard"
        and dashboard.get("decision_authority") == "Agent"
        and dashboard.get("watch_role") == "executor_only"
        and dashboard.get("target") == "agent"
        and bool(dashboard.get("overall_ready_for_agent_planning"))
        and dashboard.get("overall_status") != FAIL
        and not missing_items
        and not failing_items
        and regular_cycle["ok"]
        and skill_pack["ok"]
    )
    return requirement(
        "agent_intelligence_dashboard",
        "Agent intelligence dashboard is present and usable for planning",
        PASS if dashboard_ok else FAIL,
        "Dashboard item 2-8 reports are present and none block Agent planning."
        if dashboard_ok
        else "Dashboard artifact is missing, malformed, or has failing item 2-8 reports.",
        {
            "path": context.get("dashboard_path"),
            "role": dashboard.get("role"),
            "decision_authority": dashboard.get("decision_authority"),
            "watch_role": dashboard.get("watch_role"),
            "target": dashboard.get("target"),
            "overall_status": dashboard.get("overall_status"),
            "overall_ready_for_agent_planning": bool(
                dashboard.get("overall_ready_for_agent_planning")
            ),
            "missing_item_reports": missing_items,
            "failing_item_reports": failing_items,
            "regular_planning_cycle": regular_cycle,
            "agent_skill_pack": skill_pack,
        },
    )


def required_families_requirement(context: dict[str, Any]) -> dict[str, Any]:
    matrix = dict_value(context.get("matrix"))
    present = set(list_value(matrix.get("families_present")))
    required = list_value(context.get("required_families"))
    missing = [family for family in required if family not in present]
    matrix_missing = list_value(matrix.get("missing_required_families"))
    failed_watches = list_value(matrix.get("failed_watches"))
    family_coverage_complete = not missing and not matrix_missing
    watch_readiness_complete = not failed_watches
    status = PASS if family_coverage_complete and watch_readiness_complete else FAIL
    if status == PASS:
        detail = "Required watch families are present and the readiness matrix has no failed watches."
    elif not family_coverage_complete:
        detail = "Required family coverage is incomplete."
    else:
        detail = "Required watch families are present, but per-watch readiness is incomplete."
    return requirement(
        "required_watch_families",
        "Pixel Watch and Galaxy Watch5 Pro are proven to their abilities",
        status,
        detail,
        {
            "families_present": sorted(present),
            "required_families": required,
            "missing_required_families": missing or matrix_missing,
            "failed_watches": failed_watches,
            "family_coverage_complete": family_coverage_complete,
            "watch_readiness_complete": watch_readiness_complete,
        },
    )


def field_proof_validation_requirement(context: dict[str, Any]) -> dict[str, Any]:
    summaries = context_watch_summaries(context)
    if not summaries:
        return requirement(
            "field_proof_validation",
            "Analyzer field-proof summaries are complete and contract-valid",
            UNVERIFIED,
            "No watch summaries were available for field-proof validation.",
            {"watch_count": 0, "watch_validations": {}},
        )

    validations: dict[str, Any] = {}
    failed: dict[str, Any] = {}
    for label, summary in summaries.items():
        validation = agent_field_proof_contract.validate_export_field_proof_status(
            dict_value(summary.get("field_proof"))
        )
        validation_report = {
            "status": validation.get("status"),
            "reported_status": validation.get("reported_status"),
            "source_tracker": validation.get("source_tracker"),
            "requirement_count": validation.get("requirement_count"),
            "expected_requirement_count": validation.get("expected_requirement_count"),
            "status_counts": dict_value(validation.get("status_counts")),
            "failing_requirement_ids": list_value(validation.get("failing_requirement_ids")),
            "warning_requirement_ids": list_value(validation.get("warning_requirement_ids")),
            "missing_requirement_ids": list_value(validation.get("missing_requirement_ids")),
            "extra_requirement_ids": list_value(validation.get("extra_requirement_ids")),
            "shape_issues": list_value(validation.get("shape_issues")),
        }
        validations[label] = validation_report
        if validation.get("status") != PASS:
            failed[label] = validation_report

    status = FAIL if failed else PASS
    return requirement(
        "field_proof_validation",
        "Analyzer field-proof summaries are complete and contract-valid",
        status,
        "Each watch summary has a shared-contract-valid field-proof pass across all Agent item 2-8 requirements."
        if status == PASS
        else "One or more watch summaries have missing, failing, warned, or malformed field-proof evidence.",
        {
            "watch_count": len(summaries),
            "failed_watches": failed,
            "watch_validations": validations,
        },
    )


def mic_contract_requirement(context: dict[str, Any]) -> dict[str, Any]:
    check_status = all_watch_checks(context, "mic_always_on")
    executor = per_summary_executor(context)
    missing_executor = [
        label
        for label, data in executor.items()
        if int_value(data.get("mic_contract_capturing_true")) <= 0
    ]
    false_rows = {
        label: int_value(data.get("mic_contract_capturing_false"))
        for label, data in executor.items()
        if int_value(data.get("mic_contract_capturing_false")) > 0
    }
    hard_rules = list_value(dict_value(context.get("handoff")).get("hard_rules"))
    has_no_duty_cycle_rule = any("duty-cycle the microphone" in str(rule) for rule in hard_rules)
    status = combine_statuses(
        check_status["status"],
        FAIL if false_rows else PASS,
        UNVERIFIED if missing_executor else PASS,
        PASS if has_no_duty_cycle_rule else FAIL,
    )
    return requirement(
        "item_2_mic_contract",
        "Item 2: provable always-on microphone contract",
        status,
        "Mic continuity, executor capture rows, and Agent no-duty-cycle rule are proven."
        if status == PASS
        else "Always-on microphone proof is incomplete or contradicted.",
        {
            "watch_checks": check_status,
            "missing_executor_capture_rows": missing_executor,
            "executor_capture_false_rows": false_rows,
            "handoff_has_no_duty_cycle_rule": has_no_duty_cycle_rule,
        },
    )


def battery_governor_requirement(context: dict[str, Any]) -> dict[str, Any]:
    check_status = all_watch_checks(context, "battery_16h_profile")
    summaries = context_watch_summaries(context)
    simulation = dict_value(context.get("battery_simulation"))
    simulation_validation = (
        agent_battery_simulation.validate_simulation(simulation)
        if simulation
        else {"valid": False, "failures": ["missing"], "watch_failures": {}}
    )
    missing_profile = []
    mic_false = {}
    missing_intervals = []
    not_meeting_target = []
    charging_proof_blockers = {}
    for label, summary in summaries.items():
        executor = dict_value(summary.get("agent_executor"))
        battery = dict_value(summary.get("battery"))
        if not bool(battery.get("meets_16h_target")):
            not_meeting_target.append(label)
        if int_value(executor.get("adaptive_battery_mic_always_on_true")) <= 0:
            missing_profile.append(label)
        false_count = int_value(executor.get("adaptive_battery_mic_always_on_false"))
        if false_count > 0:
            mic_false[label] = false_count
        if int_value(executor.get("adaptive_battery_interval_rows")) <= 0:
            missing_intervals.append(label)
        blockers = charging_sensor_suppression_completion_blockers(summary)
        if blockers:
            charging_proof_blockers[label] = blockers
    status = combine_statuses(
        check_status["status"],
        FAIL if not_meeting_target or mic_false or charging_proof_blockers else PASS,
        FAIL if not bool(simulation_validation.get("valid")) else PASS,
        FAIL if simulation and not bool(simulation.get("overall_ready_for_field_test")) else PASS,
        UNVERIFIED if missing_profile or missing_intervals else PASS,
    )
    return requirement(
        "item_3_adaptive_battery",
        "Item 3: adaptive 16-hour battery governor with mic preserved",
        status,
        "16-hour battery profile, executor intervals, and mic-preserved battery rows are proven."
        if status == PASS
        else "Battery-governor proof is incomplete or would compromise the mic contract.",
        {
            "watch_checks": check_status,
            "not_meeting_target": not_meeting_target,
            "missing_mic_always_on_profile_rows": missing_profile,
            "mic_always_on_false_rows": mic_false,
            "missing_adaptive_interval_rows": missing_intervals,
            "charging_sensor_suppression_completion_blockers": charging_proof_blockers,
            "battery_simulation_path": context.get("battery_simulation_path"),
            "battery_simulation_ready": bool(simulation.get("overall_ready_for_field_test")),
            "battery_simulation_status": simulation.get("overall_status"),
            "battery_simulation_validation": simulation_validation,
        },
    )


def charging_sensor_suppression_completion_blockers(summary: dict[str, Any]) -> list[str]:
    executor = dict_value(summary.get("agent_executor"))
    pressures = dict_value(executor.get("adaptive_battery_pressures"))
    charging_rows = named_counter_count(pressures, {"charging"})
    charging_policy_rows = int_value(
        executor.get("adaptive_battery_charging_policy_rows")
    )
    policy_enabled_rows = int_value(
        executor.get("adaptive_battery_charging_sensor_policy_enabled_true")
    )
    policy_disabled_rows = int_value(
        executor.get("adaptive_battery_charging_sensor_policy_enabled_false")
    )
    suppressed_rows = int_value(
        executor.get("adaptive_battery_charging_sensor_suppressed_true_rows")
    )
    unsuppressed_rows = int_value(
        executor.get("adaptive_battery_charging_sensor_suppressed_false_rows")
    )
    non_mic_enabled_rows = int_value(
        executor.get("adaptive_battery_charging_non_mic_sensor_tracking_true")
    )
    non_mic_disabled_rows = int_value(
        executor.get("adaptive_battery_charging_non_mic_sensor_tracking_false")
    )
    mic_always_on_rows = int_value(
        executor.get("adaptive_battery_charging_mic_always_on_true")
    )
    mic_always_on_false_rows = int_value(
        executor.get("adaptive_battery_charging_mic_always_on_false")
    )
    reasons = dict_value(executor.get("adaptive_battery_charging_policy_suppression_reasons"))
    reason_rows = named_counter_count(reasons, {"charging_mic_only"})
    blockers = []
    if charging_rows <= 0:
        blockers.append("charging_pressure_rows_missing")
    if charging_policy_rows <= 0:
        blockers.append("charging_policy_rows_missing")
    if policy_enabled_rows <= 0:
        blockers.append("charging_sensor_suppression_policy_unproven")
    if policy_disabled_rows > 0:
        blockers.append("charging_sensor_suppression_policy_disabled")
    if charging_policy_rows > 0 and policy_enabled_rows < charging_policy_rows:
        blockers.append("charging_rows_without_suppression_policy_enabled")
    if charging_rows > 0 and suppressed_rows <= 0:
        blockers.append("charging_rows_without_non_mic_sensor_suppression")
    if unsuppressed_rows > 0:
        blockers.append("charging_sensor_unsuppressed_rows")
    if charging_policy_rows > 0 and suppressed_rows < charging_policy_rows:
        blockers.append("charging_rows_without_sensor_suppressed")
    if non_mic_disabled_rows <= 0:
        blockers.append("charging_non_mic_sensor_disabled_rows_missing")
    if non_mic_enabled_rows > 0:
        blockers.append("charging_non_mic_sensor_enabled_rows")
    if charging_policy_rows > 0 and non_mic_disabled_rows < charging_policy_rows:
        blockers.append("charging_rows_without_non_mic_sensor_disabled")
    if mic_always_on_rows <= 0:
        blockers.append("charging_mic_always_on_rows_missing")
    if mic_always_on_false_rows > 0:
        blockers.append("charging_mic_always_on_false_rows")
    if charging_policy_rows > 0 and mic_always_on_rows < charging_policy_rows:
        blockers.append("charging_rows_without_mic_always_on")
    if charging_policy_rows > 0 and reason_rows < charging_policy_rows:
        blockers.append("charging_sensor_suppression_reason_missing")
    return blockers


def capability_layer_requirement(context: dict[str, Any]) -> dict[str, Any]:
    heart_rate = all_watch_checks(context, "live_heart_rate")
    movement = all_watch_checks(context, "movement_to_ability")
    hrv = all_watch_checks(context, "hrv_to_ability", allow_not_required=True)
    missing_capabilities: dict[str, list[str]] = {}
    blockers: dict[str, int] = {}
    required_maps = [
        ("capability_watch_families", ("capability_watch_families",)),
        ("capability_microphones", ("capability_microphones",)),
        ("capability_drive_sync", ("capability_drive_sync",)),
        ("capability_live_heart_rate", ("capability_live_heart_rate",)),
        ("capability_movement", ("capability_movement",)),
        (
            "capability_background_images",
            ("capability_background_images", "capability_drive_background_images"),
        ),
    ]
    for label, executor in per_summary_executor(context).items():
        missing = [
            canonical
            for canonical, accepted_keys in required_maps
            if not any(dict_value(executor.get(key)) for key in accepted_keys)
        ]
        if missing:
            missing_capabilities[label] = missing
        blocker_rows = int_value(executor.get("capability_blocker_rows"))
        if blocker_rows > 0:
            blockers[label] = blocker_rows
    watch5_hrv = [
        item["label"]
        for item in list_value(context.get("watch_reports"))
        if item.get("family") == "samsung_watch5_pro"
        and check_by_name(item, "hrv_to_ability").get("status") != PASS
    ]
    status = combine_statuses(
        heart_rate["status"],
        movement["status"],
        hrv["status"],
        FAIL if watch5_hrv or blockers else PASS,
        UNVERIFIED if missing_capabilities else PASS,
    )
    return requirement(
        "item_4_capability_layer",
        "Item 4: device capability layer handles each watch to its abilities",
        status,
        "Per-watch HR, HRV-to-ability, movement, and executor capability evidence are present."
        if status == PASS
        else "Capability-layer evidence is missing, failed, or too weak for one watch.",
        {
            "heart_rate": heart_rate,
            "hrv": hrv,
            "movement": movement,
            "watch5_hrv_not_proven": watch5_hrv,
            "missing_executor_capability_maps": missing_capabilities,
            "capability_blocker_rows": blockers,
        },
    )


def drive_manifest_requirement(context: dict[str, Any]) -> dict[str, Any]:
    drive_account = all_watch_checks(context, "drive_account")
    drive_manifest = all_watch_checks(context, "drive_manifest_integrity")
    background = all_watch_checks(context, "drive_background_image")
    handoff = dict_value(context.get("handoff"))
    background_contract = dict_value(dict_value(handoff.get("output_contract")).get("background_images"))
    drive_only = background_contract.get("source") == "Drive only"
    never_bundled = bool(background_contract.get("never_bundle_in_app"))
    failed_or_unverified = {}
    control_plane_evidence: dict[str, Any] = {}
    missing_control_plane: dict[str, list[str]] = {}
    conflicting_control_plane: dict[str, dict[str, Any]] = {}
    for label, summary in context_watch_summaries(context).items():
        drive = dict_value(summary.get("drive"))
        failed = int_value(drive.get("manifest_success_false")) + int_value(drive.get("manifest_verified_false"))
        if failed > 0:
            failed_or_unverified[label] = failed
        control = multi_watch_readiness.agent_face_control_plane_evidence(summary)
        control_plane_evidence[label] = control
        conflicts = dict_value(control.get("conflicts"))
        missing = list_value(control.get("missing"))
        if conflicts:
            conflicting_control_plane[label] = conflicts
        if missing:
            missing_control_plane[label] = missing
    status = combine_statuses(
        drive_account["status"],
        drive_manifest["status"],
        background["status"],
        FAIL if failed_or_unverified or conflicting_control_plane or missing_control_plane else PASS,
        PASS if drive_only and never_bundled else FAIL,
    )
    return requirement(
        "item_5_drive_manifest",
        "Item 5: Drive sync manifest and Drive-only background images",
        status,
        "Drive account, upload/download manifest integrity, and Drive-only background contract are proven."
        if status == PASS
        else "Drive or background-image proof is incomplete or violates the Drive-only contract.",
        {
            "drive_account": drive_account,
            "drive_manifest": drive_manifest,
            "background": background,
            "failed_or_unverified_manifest_rows": failed_or_unverified,
            "agent_face_control_plane": control_plane_evidence,
            "missing_agent_face_control_plane": missing_control_plane,
            "conflicting_agent_face_control_plane": conflicting_control_plane,
            "handoff_background_contract": background_contract,
        },
    )


def physiology_requirement(context: dict[str, Any]) -> dict[str, Any]:
    missing_physiology = []
    missing_stress = []
    watch5_missing_hrv_stress = []
    evidence: dict[str, Any] = {}
    family_by_label = {
        str(item.get("label")): item.get("family")
        for item in list_value(context.get("watch_reports"))
        if isinstance(item, dict)
    }
    for label, summary in context_watch_summaries(context).items():
        executor = dict_value(summary.get("agent_executor"))
        stress = dict_value(summary.get("stress"))
        label_evidence = {
            "physiology_states": dict_value(executor.get("physiology_states")),
            "physiology_confidence_positive_rows": int_value(
                executor.get("physiology_confidence_positive_rows")
            ),
            "physiology_evidence_rows": int_value(executor.get("physiology_evidence_rows")),
            "physiology_fresh_signal_rows": int_value(
                executor.get("physiology_fresh_signal_rows")
            ),
            "physiology_component_score_rows": int_value(
                executor.get("physiology_component_score_rows")
            ),
            "physiology_heart_rate_baseline_maturity": dict_value(
                executor.get("physiology_heart_rate_baseline_maturity")
            ),
            "physiology_hrv_baseline_maturity": dict_value(
                executor.get("physiology_hrv_baseline_maturity")
            ),
            "physiology_heart_rate_score_rows": int_value(
                executor.get("physiology_heart_rate_score_rows")
            ),
            "physiology_hrv_score_rows": int_value(executor.get("physiology_hrv_score_rows")),
            "physiology_stress_model_score_rows": int_value(
                executor.get("physiology_stress_model_score_rows")
            ),
            "stress_rows": int_value(stress.get("rows")),
            "heart_rate_component_rows": int_value(stress.get("heart_rate_component_rows")),
            "hrv_component_rows": int_value(stress.get("hrv_component_rows")),
            "hrv_scored_component_rows": int_value(stress.get("hrv_scored_component_rows")),
            "eda_component_rows": int_value(stress.get("eda_component_rows")),
        }
        baseline_maturity_rows = min(
            int_value(label_evidence["physiology_heart_rate_baseline_maturity"].get("count")),
            int_value(label_evidence["physiology_hrv_baseline_maturity"].get("count")),
        )
        evidence[label] = label_evidence
        if (
            not label_evidence["physiology_states"]
            or label_evidence["physiology_confidence_positive_rows"] <= 0
            or label_evidence["physiology_evidence_rows"] <= 0
            or label_evidence["physiology_fresh_signal_rows"] <= 0
            or label_evidence["physiology_component_score_rows"] <= 0
            or baseline_maturity_rows <= 0
        ):
            missing_physiology.append(label)
        if label_evidence["stress_rows"] <= 0 or label_evidence["heart_rate_component_rows"] <= 0:
            missing_stress.append(label)
        if family_by_label.get(label) == "samsung_watch5_pro" and label_evidence["hrv_scored_component_rows"] <= 0:
            watch5_missing_hrv_stress.append(label)
    status = combine_statuses(
        UNVERIFIED if missing_physiology or missing_stress else PASS,
        FAIL if watch5_missing_hrv_stress else PASS,
    )
    return requirement(
        "item_6_personal_physiology",
        "Item 6: personal physiology and HRV-aware stress engine",
        status,
        "Physiology executor evidence and Watch5 HRV-scored stress rows are proven."
        if status == PASS
        else "Stress/physiology evidence is missing or Watch5 stress is not HRV-scored.",
        {
            "missing_physiology": missing_physiology,
            "missing_stress": missing_stress,
            "watch5_missing_hrv_scored_stress": watch5_missing_hrv_stress,
            "watch_evidence": evidence,
        },
    )


def movement_cycling_requirement(context: dict[str, Any]) -> dict[str, Any]:
    movement = all_watch_checks(context, "movement_to_ability")
    missing_executor = []
    cycling_rows: dict[str, dict[str, int]] = {}
    any_cycling = False
    for label, summary in context_watch_summaries(context).items():
        executor = dict_value(summary.get("agent_executor"))
        movement_summary = dict_value(summary.get("movement"))
        if (
            not dict_value(executor.get("movement_modes"))
            or not dict_value(executor.get("movement_sources"))
            or int_value(executor.get("movement_evidence_rows")) <= 0
        ):
            missing_executor.append(label)
        rows = {
            "explicit_biking_rows": int_value(movement_summary.get("explicit_biking_rows")),
            "inferred_cycling_candidate_rows": int_value(
                movement_summary.get("inferred_cycling_candidate_rows")
            ),
            "cycling_inferred_evidence_rows": int_value(
                movement_summary.get("cycling_inferred_evidence_rows")
            ),
            "biking_face_rows": int_value(movement_summary.get("biking_face_rows")),
            "zone2_exact_heart_rate_rows": int_value(
                movement_summary.get("zone2_exact_heart_rate_rows")
            ),
            "zone2_target_band_rows": int_value(movement_summary.get("zone2_target_band_rows")),
            "zone2_guidance_rows": int_value(movement_summary.get("zone2_guidance_rows")),
            "zone2_payload_target_rows": int_value(
                movement_summary.get("zone2_payload_target_rows")
            ),
            "zone2_runtime_rows": int_value(movement_summary.get("zone2_runtime_rows")),
        }
        movement_modes = dict_value(executor.get("movement_modes"))
        rows["executor_cycling_modes"] = sum(
            int_value(count)
            for name, count in movement_modes.items()
            if "bik" in str(name).lower() or "cycl" in str(name).lower()
        )
        activity_states = dict_value(movement_summary.get("activity_states"))
        rows["activity_cycling_rows"] = sum(
            int_value(count)
            for name, count in activity_states.items()
            if "bik" in str(name).lower() or "cycl" in str(name).lower()
        )
        exercise_types = dict_value(movement_summary.get("exercise_types"))
        rows["exercise_cycling_rows"] = sum(
            int_value(count)
            for name, count in exercise_types.items()
            if "bik" in str(name).lower() or "cycl" in str(name).lower()
        )
        rows["trusted_cycling_context_rows"] = (
            rows["explicit_biking_rows"]
            + rows["cycling_inferred_evidence_rows"]
            + rows["executor_cycling_modes"]
            + rows["activity_cycling_rows"]
            + rows["exercise_cycling_rows"]
        )
        blockers = zone2_completion_blockers(rows)
        rows["zone2_completion_blockers"] = blockers
        if not blockers:
            any_cycling = True
        cycling_rows[label] = rows
    status = combine_statuses(
        movement["status"],
        UNVERIFIED if missing_executor else PASS,
        UNVERIFIED if not any_cycling else PASS,
    )
    return requirement(
        "item_7_movement_cycling",
        "Item 7: movement/cycling mode and Zone 2 overlay semantics",
        status,
        "Movement evidence and at least one cycling/Zone 2 runtime row are present."
        if status == PASS
        else "Movement evidence is incomplete or no cycling/Zone 2 runtime proof exists yet.",
        {
            "movement": movement,
            "missing_executor_movement_rows": missing_executor,
            "cycling_runtime_rows": cycling_rows,
        },
    )


def zone2_completion_blockers(rows: dict[str, int]) -> list[str]:
    blockers = []
    if rows["trusted_cycling_context_rows"] <= 0:
        blockers.append("trusted_cycling_context_missing")
    if rows["biking_face_rows"] <= 0:
        blockers.append("biking_face_rows_missing")
    if rows["zone2_exact_heart_rate_rows"] <= 0:
        blockers.append("zone2_exact_heart_rate_rows_missing")
    if rows["zone2_target_band_rows"] <= 0:
        blockers.append("zone2_target_band_rows_missing")
    if rows["zone2_guidance_rows"] <= 0:
        blockers.append("zone2_guidance_rows_missing")
    if rows["zone2_payload_target_rows"] <= 0:
        blockers.append("zone2_payload_target_rows_missing")
    if rows["zone2_runtime_rows"] <= 0:
        blockers.append("zone2_runtime_rows_missing")
    return blockers


def agent_feedback_loop_requirement(context: dict[str, Any]) -> dict[str, Any]:
    executor_contract = all_watch_checks(context, "agent_executor_contract")
    update_bundle = all_watch_checks(context, "agent_update_bundle")
    priority_feedback = all_watch_checks(context, "priority_feedback_learning")
    handoff = dict_value(context.get("handoff"))
    output_contract = dict_value(handoff.get("output_contract"))
    handoff_regular_cycle = agent_handoff.validate_regular_planning_cycle(
        dict_value(handoff.get("agent_regular_planning_cycle"))
    )
    authority_pack = agent_handoff.validate_decision_authority_pack(
        dict_value(handoff.get("agent_decision_authority_pack"))
    )
    skill_pack = agent_handoff.validate_agent_skill_pack(
        dict_value(handoff.get("agent_skill_pack"))
    )
    decision_brief = dict_value(handoff.get("agent_decision_brief"))
    brief_regular_cycle = agent_handoff.validate_regular_planning_cycle(
        dict_value(decision_brief.get("regular_planning_cycle"))
    )
    decision_boundary = dict_value(decision_brief.get("decision_boundary"))
    brief_planning = dict_value(decision_brief.get("planning_inputs"))
    brief_drive_guidance = dict_value(decision_brief.get("drive_payload_guidance"))
    must_include = set(str(item) for item in list_value(output_contract.get("must_include")))
    required_payload_contract = {
        "decision_authority=Agent",
        "watch_role=executor_only",
        "control_plane=Drive",
        "executor_boundary=execute_agent_with_jit_overlay_and_safety_feedback",
        "payload_schema_version=1",
        "decision_id",
        "decision_epoch_ms",
        "expires_at_ms",
        "payload_fingerprint",
        "priority_reason",
        "feedback_key",
        "watchface_lines",
        "standing_directives",
    }
    missing_payload_contract = sorted(required_payload_contract - must_include)
    integrity_contract = dict_value(output_contract.get("integrity"))
    preferred_ttl_ms = int_value(integrity_contract.get("preferred_ttl_ms"))
    max_ttl_ms = int_value(integrity_contract.get("max_ttl_ms"))
    integrity_contract_ok = (
        int_value(integrity_contract.get("payload_schema_version")) == 1
        and preferred_ttl_ms > 0
        and max_ttl_ms >= preferred_ttl_ms
    )
    output_standing_directives = standing_directive_guidance_check(
        dict_value(output_contract.get("standing_directives"))
    )
    required_agent_decides = {
        "primary_watchface_copy",
        "priority_and_tie_breaks",
        "drive_background_image_reference",
        "payload_expiry_and_feedback_key",
        "next_field_protocol_focus",
    }
    required_watch_executes = {
        "drive_agent_face_payload",
        "sensor_capture_and_upload",
        "complication_refresh",
        "drive_background_image_download",
    }
    required_watch_may_overlay = {
        "microphone_recorder_safety",
        "no_contact_or_stale_sensor_truth",
        "cycling_zone_2",
        "acute_physiology",
        "battery_survival",
        "delivery_integrity",
    }
    required_watch_must_not = {
        "invent_primary_display_plan",
        "stop_or_duty_cycle_microphone",
        "show_operational_chatter_as_primary_content",
        "replace_agent_priority_with_local_preference",
    }
    required_brief_payload_fields = {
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
    brief_payload_fields = set(
        str(item) for item in list_value(brief_drive_guidance.get("required_payload_fields"))
    ) | set(str(item) for item in list_value(brief_drive_guidance.get("required_integrity_fields")))
    missing_brief_payload_fields = sorted(required_brief_payload_fields - brief_payload_fields)
    brief_watchface_lines = dict_value(brief_drive_guidance.get("watchface_lines"))
    brief_background = dict_value(brief_drive_guidance.get("background_images"))
    brief_standing_directives = standing_directive_guidance_check(
        dict_value(brief_drive_guidance.get("standing_directives"))
    )
    brief_drive_guidance_ok = (
        brief_drive_guidance.get("drive_path") == "ClawHark/agent_face.json"
        and brief_drive_guidance.get("decision_authority") == "Agent"
        and brief_drive_guidance.get("watch_role") == "executor_only"
        and brief_drive_guidance.get("control_plane") == "Drive"
        and brief_drive_guidance.get("executor_boundary")
        == "execute_agent_with_jit_overlay_and_safety_feedback"
        and not missing_brief_payload_fields
        and int_value(brief_watchface_lines.get("min_distinct_lines")) >= 3
        and int_value(brief_watchface_lines.get("preferred_lines")) >= 4
        and brief_background.get("source") == "Drive only"
        and brief_background.get("field") == "background_image"
        and bool(brief_background.get("never_bundle_in_app"))
        and brief_standing_directives["ok"]
    )
    missing_decision_boundary = {
        "agent_decides": sorted(
            required_agent_decides
            - set(str(item) for item in list_value(decision_boundary.get("agent_decides")))
        ),
        "watch_executes": sorted(
            required_watch_executes
            - set(str(item) for item in list_value(decision_boundary.get("watch_executes")))
        ),
        "watch_may_overlay_only": sorted(
            required_watch_may_overlay
            - set(str(item) for item in list_value(decision_boundary.get("watch_may_overlay_only")))
        ),
        "watch_must_not": sorted(
            required_watch_must_not
            - set(str(item) for item in list_value(decision_boundary.get("watch_must_not")))
        ),
    }
    missing_decision_boundary = {
        key: value for key, value in missing_decision_boundary.items() if value
    }
    decision_brief_ok = (
        decision_brief.get("role") == "agent_decision_brief"
        and decision_brief.get("decision_authority") == "Agent"
        and decision_brief.get("watch_role") == "executor_only"
        and bool(brief_planning.get("intelligence_dashboard_present"))
        and bool(brief_planning.get("dashboard_ready_for_planning"))
        and bool(list_value(decision_brief.get("dashboard_item_reports")))
        and bool(list_value(decision_brief.get("watch_situation")))
        and brief_drive_guidance_ok
        and not missing_decision_boundary
        and brief_regular_cycle["ok"]
    )
    handoff_ok = (
        handoff.get("decision_authority") == "Agent"
        and handoff.get("watch_role") == "executor_only"
        and output_contract.get("drive_path") == "ClawHark/agent_face.json"
        and not missing_payload_contract
        and integrity_contract_ok
        and output_standing_directives["ok"]
        and handoff_regular_cycle["ok"]
        and authority_pack["ok"]
        and skill_pack["ok"]
    )
    missing_update_rows = []
    missing_overlay_audit = []
    missing_watchface_trace = []
    watchface_trace_contract_issues = {}
    missing_priority = []
    operational_chatter = {}
    missing_control_plane: dict[str, list[str]] = {}
    conflicting_control_plane: dict[str, dict[str, Any]] = {}
    feedback_packet_results = feedback_packet_completion_contracts(context)
    feedback_packet_failures = {
        label: result
        for label, result in feedback_packet_results.items()
        if not bool(dict_value(result).get("ok"))
    }
    for label, summary in context_watch_summaries(context).items():
        if int_value(dict_value(summary.get("agent_update_bundle")).get("rows")) <= 0:
            missing_update_rows.append(label)
        if int_value(dict_value(summary.get("agent_overlay_audit")).get("rows")) <= 0:
            missing_overlay_audit.append(label)
        trace_contract = agent_watchface_trace.contract_evidence(
            dict_value(summary.get("watchface_decision_trace"))
        )
        if int_value(trace_contract.get("rows")) <= 0:
            missing_watchface_trace.append(label)
        if list_value(trace_contract.get("contract_issues")):
            watchface_trace_contract_issues[label] = trace_contract
        priority = dict_value(summary.get("priority_feedback"))
        if int_value(priority.get("events")) <= 0 or int_value(priority.get("keys")) <= 0:
            missing_priority.append(label)
        chatter_rows = int_value(
            dict_value(summary.get("agent_executor")).get("operational_chatter_primary_rows")
        )
        if chatter_rows > 0:
            operational_chatter[label] = chatter_rows
        control = multi_watch_readiness.agent_face_control_plane_evidence(summary)
        conflicts = dict_value(control.get("conflicts"))
        missing = list_value(control.get("missing"))
        if conflicts:
            conflicting_control_plane[label] = conflicts
        if missing:
            missing_control_plane[label] = missing
    status = combine_statuses(
        executor_contract["status"],
        update_bundle["status"],
        priority_feedback["status"],
        PASS if handoff_ok else FAIL,
        PASS if decision_brief_ok else FAIL,
        FAIL if operational_chatter or conflicting_control_plane or missing_control_plane else PASS,
        FAIL if feedback_packet_failures else PASS,
        UNVERIFIED
        if (
            missing_update_rows
            or missing_overlay_audit
            or missing_watchface_trace
            or watchface_trace_contract_issues
            or missing_priority
        )
        else PASS,
    )
    return requirement(
        "item_8_agent_feedback_loop",
        "Item 8: Agent is boss and the watch feeds back executor truth",
        status,
        "Handoff, executor contract, update bundles, overlay audit, visible decision traces, and priority feedback are proven."
        if status == PASS
        else "Agent feedback loop evidence is missing or not boss/employee aligned.",
        {
            "executor_contract": executor_contract,
            "update_bundle": update_bundle,
            "priority_feedback": priority_feedback,
            "handoff_ok": handoff_ok,
            "agent_decision_brief_ok": decision_brief_ok,
            "decision_brief_role": decision_brief.get("role"),
            "decision_brief_planning_inputs": brief_planning,
            "missing_decision_boundary": missing_decision_boundary,
            "brief_drive_guidance_ok": brief_drive_guidance_ok,
            "missing_brief_payload_fields": missing_brief_payload_fields,
            "brief_standing_directives": brief_standing_directives,
            "decision_brief_drive_guidance": brief_drive_guidance,
            "handoff_regular_planning_cycle": handoff_regular_cycle,
            "handoff_authority_pack": authority_pack,
            "handoff_skill_pack": skill_pack,
            "brief_regular_planning_cycle": brief_regular_cycle,
            "decision_brief_watch_situation_rows": len(
                list_value(decision_brief.get("watch_situation"))
            ),
            "missing_handoff_payload_contract_fields": missing_payload_contract,
            "handoff_integrity_contract": integrity_contract,
            "handoff_standing_directives": output_standing_directives,
            "missing_update_rows": missing_update_rows,
            "missing_overlay_audit": missing_overlay_audit,
            "missing_watchface_decision_trace": missing_watchface_trace,
            "watchface_decision_trace_contract_issues": watchface_trace_contract_issues,
            "missing_priority_feedback": missing_priority,
            "operational_chatter_primary_rows": operational_chatter,
            "missing_agent_face_control_plane": missing_control_plane,
            "conflicting_agent_face_control_plane": conflicting_control_plane,
            "feedback_packet_contracts": feedback_packet_results,
            "feedback_packet_failures": feedback_packet_failures,
        },
    )


def feedback_packet_completion_contracts(context: dict[str, Any]) -> dict[str, Any]:
    summaries = context_watch_summaries(context)
    packets = context_watch_feedback_packets(context)
    family_by_label = {
        str(item.get("label")): clean_string(item.get("family"))
        for item in list_value(context.get("watch_reports"))
        if isinstance(item, dict)
    }
    results: dict[str, Any] = {}
    for label, summary in summaries.items():
        packet = packets.get(label)
        if packet is None:
            results[label] = {
                "ok": False,
                "issues": ["feedback_packet_missing"],
            }
            continue
        contract = agent_acceptance_verify.feedback_packet_contract(
            packet,
            family_by_label.get(label),
        )
        consistency = agent_acceptance_verify.summary_feedback_consistency(summary, packet)
        results[label] = {
            "ok": bool(contract.get("ok")) and bool(consistency.get("ok")),
            "contract": contract,
            "summary_consistency": consistency,
        }
    for label in sorted(set(packets) - set(summaries)):
        results[label] = {
            "ok": False,
            "issues": ["summary_missing_for_feedback_packet"],
        }
    return results


def standing_directive_guidance_check(guidance: dict[str, Any]) -> dict[str, Any]:
    canonical = agent_face_payload.default_standing_directives()
    required_names = set(agent_face_payload.REQUIRED_STANDING_DIRECTIVES)
    required_feedback_keys = {
        key
        for directive in canonical
        if (key := clean_string(directive.get("feedback_key"))) is not None
    }
    required_signals = {
        str(directive.get("name")): {
            signal
            for raw_signal in list_value(directive.get("required_signals"))
            if (signal := clean_string(raw_signal)) is not None
        }
        for directive in canonical
        if clean_string(directive.get("name"))
    }

    names = string_set(guidance.get("required_names"))
    feedback_keys = string_set(guidance.get("required_feedback_keys"))
    signals_by_name = dict_value(guidance.get("required_signals_by_name"))
    missing_signals = {
        name: sorted(expected - string_set(signals_by_name.get(name)))
        for name, expected in required_signals.items()
        if expected - string_set(signals_by_name.get(name))
    }
    missing = {
        "required_names": sorted(required_names - names),
        "required_feedback_keys": sorted(required_feedback_keys - feedback_keys),
        "required_signals_by_name": missing_signals,
    }
    missing = {key: value for key, value in missing.items() if value}
    canonical_rows = list_value(guidance.get("canonical_directives"))
    watch_reports = string_set(guidance.get("watch_reports"))
    missing_watch_reports = sorted(
        {
            "standing_directive_names",
            "standing_directive_required_signals",
            "standing_directive_feedback_keys",
        }
        - watch_reports
    )
    if missing_watch_reports:
        missing["watch_reports"] = missing_watch_reports
    if len(canonical_rows) < len(required_names):
        missing["canonical_directives"] = [
            f"expected_at_least_{len(required_names)}_rows",
            f"observed_{len(canonical_rows)}",
        ]
    return {
        "ok": not missing,
        "missing": missing,
        "required_names": sorted(required_names),
        "required_feedback_keys": sorted(required_feedback_keys),
        "required_signals_by_name": {
            name: sorted(signals) for name, signals in required_signals.items()
        },
        "provided_names": sorted(names),
        "provided_feedback_keys": sorted(feedback_keys),
        "provided_signals_by_name": signals_by_name,
        "canonical_directive_rows": len(canonical_rows),
    }


def tests_and_build_requirement(context: dict[str, Any]) -> dict[str, Any]:
    verification = dict_value(context.get("verification"))
    commands = list_value(verification.get("commands"))
    repo_states = [
        state for state in list_value(verification.get("repo_states")) if isinstance(state, dict)
    ]
    command_validations = [
        validation
        for validation in list_value(verification.get("command_evidence_validations"))
        if isinstance(validation, dict)
    ]
    valid_command_evidence = [
        validation for validation in command_validations if bool(validation.get("valid"))
    ]
    invalid_command_evidence = [
        {
            "path": validation.get("path"),
            "missing_required_commands": list_value(validation.get("missing_required_commands")),
            "noncanonical_required_commands": list_value(
                validation.get("noncanonical_required_commands")
            ),
            "failed_commands": list_value(validation.get("failed_commands")),
            "missing_repo_state": list_value(validation.get("missing_repo_state")),
            "current_repo_mismatches": list_value(validation.get("current_repo_mismatches")),
            "final_gate_preset_valid": bool(validation.get("final_gate_preset_valid")),
        }
        for validation in command_validations
        if not bool(validation.get("valid"))
    ]
    required = {
        "testDebugUnitTest": ["testDebugUnitTest"],
        "assembleDebug": ["assembleDebug"],
        "git diff --check": ["git diff --check", "git_diff_check"],
        "py_compile": ["py_compile", "compileall"],
    }
    missing = []
    failed = []
    matched: dict[str, str] = {}
    for name, patterns in required.items():
        match = matching_command(commands, patterns)
        if match is None:
            missing.append(name)
        elif command_passed(match):
            matched[name] = command_name(match)
        else:
            failed.append(name)
            matched[name] = command_name(match)
    current_repo = agent_command_evidence.repo_state(REPO_ROOT)
    current_head = clean_string(current_repo.get("git_head"))
    current_fingerprint = clean_string(current_repo.get("worktree_fingerprint"))
    repo_state_missing = not repo_states
    mismatched_repo_states = [
        {
            "path": state.get("path"),
            "git_head": state.get("git_head"),
            "worktree_fingerprint": state.get("worktree_fingerprint"),
            "dirty": state.get("dirty"),
        }
        for state in repo_states
        if clean_string(state.get("git_head")) != current_head
        or clean_string(state.get("worktree_fingerprint")) != current_fingerprint
    ]
    repo_state_unverified = repo_state_missing or current_head is None or current_fingerprint is None
    status = (
        FAIL
        if failed or mismatched_repo_states or invalid_command_evidence
        else UNVERIFIED
        if missing or repo_state_unverified or not valid_command_evidence
        else PASS
    )
    return requirement(
        "tests_and_build",
        "Focused scripts, full unit tests, assemble, and diff check have passed",
        status,
        "Canonical final-local command evidence has explicit passing proof for the current Git head."
        if status == PASS
        else "Verification command evidence is missing, stale, noncanonical, lacks repo provenance, or failed.",
        {
            "matched_commands": matched,
            "missing_commands": missing,
            "failed_commands": failed,
            "current_git_head": current_head,
            "current_worktree_fingerprint": current_fingerprint,
            "repo_state_missing": repo_state_missing,
            "repo_states": repo_states,
            "mismatched_repo_states": mismatched_repo_states,
            "valid_command_evidence_paths": [
                validation.get("path") for validation in valid_command_evidence
            ],
            "invalid_command_evidence": invalid_command_evidence,
        },
    )


def final_install_requirement(context: dict[str, Any]) -> dict[str, Any]:
    evidence = dict_value(context.get("install_evidence"))
    required = list_value(context.get("required_families"))
    expected_manifest = Path(context["pipeline_dir"]) / "manifest.json"
    if not evidence:
        return requirement(
            "final_install_validation",
            "Final install and post-install runtime validation are proven on both watches",
            UNVERIFIED,
            "No final install evidence JSON was supplied.",
            {"required_families": required},
        )
    devices = [item for item in list_value(evidence.get("devices")) if isinstance(item, dict)]
    by_family: dict[str, list[dict[str, Any]]] = {}
    for device in devices:
        by_family.setdefault(str(device.get("family")), []).append(device)
    missing = [family for family in required if family not in by_family]
    failed: dict[str, list[str]] = {}
    root_manifest_failures = completion_pipeline_manifest_failures(
        evidence.get("pipeline_manifest"),
        expected_manifest=expected_manifest,
        expected_sha256=clean_string(evidence.get("pipeline_manifest_sha256")),
    )
    if evidence.get("role") != "clawhark_final_install_evidence":
        root_manifest_failures.append("role")
    if evidence.get("app_package") != "ai.etti.clawhark":
        root_manifest_failures.append("app_package")
    if evidence.get("watchface_package") != "ai.etti.clawhark.face":
        root_manifest_failures.append("watchface_package")
    if not bool(evidence.get("pipeline_overall_ready")):
        root_manifest_failures.append("pipeline_overall_ready")
    if root_manifest_failures:
        failed["pipeline"] = sorted(set(root_manifest_failures))
    failed_blockers: dict[str, dict[str, list[str]]] = {}
    for family, family_devices in by_family.items():
        if family not in required:
            continue
        family_ok = False
        family_failures: list[str] = []
        family_blockers: dict[str, list[str]] = {}
        for device in family_devices:
            fact_checks = list(FINAL_INSTALL_FACT_CHECKS)
            matrix_watch = final_install_matrix_watch(device, context)
            checks = {
                "installed": bool(device.get("installed")),
                "watchface_package_installed": bool(device.get("watchface_package_installed")),
                "package_versions_current": bool(device.get("package_versions_current")),
                "watchface_selected": bool(device.get("watchface_selected")),
                "tested": bool(device.get("tested")),
                "mic_unsilenced": bool(device.get("mic_unsilenced")),
                "drive_upload_verified": bool(device.get("drive_upload_verified")),
                "watchface_opens_clawhark": bool(device.get("watchface_opens_clawhark")),
                "agent_executor_contract_verified": bool(
                    device.get("agent_executor_contract_verified")
                ),
                "watchface_decision_trace_verified": bool(
                    device.get("watchface_decision_trace_verified")
                ),
                "agent_drive_payload_verified": bool(device.get("agent_drive_payload_verified")),
                "agent_watchface_plan_verified": bool(
                    device.get("agent_watchface_plan_verified")
                ),
                "agent_drive_background_verified": bool(
                    device.get("agent_drive_background_verified")
                ),
                "rotation_locked": bool(device.get("rotation_locked")),
                "post_install_pipeline_manifest": bool(device.get("post_install_pipeline_manifest")),
                "post_install_pipeline_overall_ready": bool(
                    device.get("post_install_pipeline_overall_ready", evidence.get("pipeline_overall_ready"))
                ),
            }
            if family == "samsung_watch5_pro":
                checks["hrv_verified"] = bool(device.get("hrv_verified"))
                fact_checks.append("hrv_verified")
            missing_checks = [name for name, ok in checks.items() if not ok]
            missing_checks += final_install_adb_probe_failures(device)
            missing_checks += final_install_source_failures(device, fact_checks, matrix_watch)
            missing_checks += [
                f"post_install_pipeline_manifest:{issue}"
                for issue in completion_pipeline_manifest_failures(
                    device.get("post_install_pipeline_manifest"),
                    expected_manifest=expected_manifest,
                    expected_sha256=clean_string(device.get("post_install_pipeline_manifest_sha256")),
                )
            ]
            if not missing_checks:
                family_ok = True
                break
            device_blockers = final_install_probe_proof_blockers(device)
            if device_blockers:
                for check, blockers in device_blockers.items():
                    if check in missing_checks or any(
                        str(missing_check).startswith(f"{check}_") for missing_check in missing_checks
                    ):
                        family_blockers[check] = unique_strings(
                            family_blockers.get(check, []) + blockers
                        )
            family_failures.extend(missing_checks)
        if not family_ok:
            failed[family] = sorted(set(family_failures))
            if family_blockers:
                failed_blockers[family] = {
                    check: blockers
                    for check, blockers in sorted(family_blockers.items())
                    if blockers
                }
    status = FAIL if failed else UNVERIFIED if missing else PASS
    return requirement(
        "final_install_validation",
        "Final install and post-install runtime validation are proven on both watches",
        status,
        "Install evidence proves app/watchface install, selected WFF face, rotation lock, mic, Drive, face launch, live Agent executor contract and decision trace, live Drive payload integrity, live Agent watchface plan, live Drive background image cache, and Watch5 HRV after final install."
        if status == PASS
        else "Final install/runtime evidence is missing or incomplete.",
        {
            "required_families": required,
            "missing_families": missing,
            "failed_device_checks": failed,
            "failed_device_check_blockers": failed_blockers,
            "evidence_role": evidence.get("role"),
        },
    )


def final_install_adb_probe_failures(device: dict[str, Any]) -> list[str]:
    probe = dict_value(device.get("adb_probe"))
    if not probe:
        return []
    if probe.get("adb_reachable") is False:
        failures = ["adb_unreachable"]
        probe_error = clean_string(probe.get("probe_error"))
        if probe_error and probe_error != "adb_unreachable":
            failures.append(probe_error)
        return failures
    return []


def final_install_probe_proof_blockers(device: dict[str, Any]) -> dict[str, list[str]]:
    probe = dict_value(device.get("adb_probe"))
    if not probe:
        return {}
    blockers = {}
    probe_error = clean_string(probe.get("probe_error"))
    if probe_error == "adb_connect_failed":
        adb_blockers = adb_connect_probe_blockers(probe)
        if adb_blockers:
            blockers["adb_connect_failed"] = adb_blockers
    for check, probe_field in FINAL_INSTALL_PROOF_BLOCKER_FIELDS.items():
        values = [
            value
            for item in list_value(probe.get(probe_field))
            if (value := clean_string(item)) is not None
        ]
        if check == "agent_drive_payload_verified" and not (
            agent_final_install_evidence.adb_drive_payload_probe_details_verified(probe)
        ):
            values.extend(final_install_drive_payload_diagnostic_blockers(probe))
        if values:
            blockers[check] = unique_strings(values)
    return blockers


def final_install_drive_payload_diagnostic_blockers(probe: dict[str, Any]) -> list[str]:
    blockers: list[str] = []
    diagnostics = dict_value(probe.get("agent_drive_payload_diagnostics"))
    if not diagnostics:
        blockers.append("agent_drive_payload_diagnostics_missing")
    if not bool(probe.get("agent_face_file_readable")):
        blockers.append("agent_face_file_readable_missing")
    if diagnostics:
        if not bool(diagnostics.get("verified")):
            blockers.append("agent_drive_payload_diagnostics_not_verified")
        for field in (
            "drive_marker_sha_matches_agent_face_file",
            "drive_marker_bytes_match_agent_face_file",
        ):
            if diagnostics.get(field) is not True:
                blockers.append(field)
        if clean_string(diagnostics.get("agent_face_file_sha256")) is None:
            blockers.append("agent_face_file_sha256_missing")
        if not isinstance(diagnostics.get("agent_face_file_bytes"), int):
            blockers.append("agent_face_file_bytes_missing")
        for field in (
            "agent_face_file_standing_directive_missing_names",
            "agent_face_file_standing_directive_missing_feedback_keys",
            "agent_face_file_standing_directive_missing_required_signals",
        ):
            missing_values = [str(item) for item in list_value(diagnostics.get(field)) if str(item).strip()]
            blockers.extend(f"{field}:{item}" for item in missing_values)
    return unique_strings(blockers)


def adb_connect_probe_blockers(probe: dict[str, Any]) -> list[str]:
    blockers: list[str] = []
    for field in [
        "adb_connect_failure_kind",
        "adb_connect_recovery_action",
        "adb_connect_host",
        "adb_connect_port",
        "adb_connect_port_open",
    ]:
        value = probe.get(field)
        if isinstance(value, bool):
            blockers.append(f"{field}:{str(value).lower()}")
        elif isinstance(value, int):
            blockers.append(f"{field}:{value}")
        else:
            text = clean_string(value)
            if text is not None:
                blockers.append(f"{field}:{text}")
    return unique_strings(blockers)


def final_install_source_failures(
    device: dict[str, Any],
    fields: list[str],
    matrix_watch: dict[str, Any],
) -> list[str]:
    failures: list[str] = []
    external_source_used = False
    for field in fields:
        if not bool(device.get(field)):
            continue
        source = clean_string(device.get(f"{field}_source"))
        if not source:
            failures.append(f"{field}_source")
        elif source not in ALLOWED_FINAL_INSTALL_SOURCES:
            failures.append(f"{field}_source_invalid")
        elif field in REQUIRED_FINAL_INSTALL_SOURCES and source not in REQUIRED_FINAL_INSTALL_SOURCES[field]:
            failures.append(f"{field}_source_not_machine:{source}")
        elif source == "adb_probe" and not final_install_adb_probe_supports_field(device, field):
            failures.append(f"{field}_adb_probe_missing")
        elif source == "post_install_pipeline_matrix" and not final_install_matrix_supports_field(
            matrix_watch,
            field,
            device,
        ):
            failures.append(f"{field}_matrix_missing")
        elif source == "external_confirmation":
            external_source_used = True
    if external_source_used and not clean_string(device.get("external_confirmation_note")):
        failures.append("external_confirmation_note")
    return failures


def final_install_adb_probe_supports_field(device: dict[str, Any], field: str) -> bool:
    probe = dict_value(device.get("adb_probe"))
    mapping = {
        "installed": "installed",
        "watchface_package_installed": "watchface_package_installed",
        "package_versions_current": "package_versions_current",
        "watchface_selected": "watchface_selected",
        "tested": "tested",
        "mic_unsilenced": "mic_unsilenced",
        "watchface_opens_clawhark": "watchface_opens_clawhark",
        "agent_executor_contract_verified": "agent_executor_contract_verified",
        "watchface_decision_trace_verified": "watchface_decision_trace_verified",
        "agent_drive_payload_verified": "agent_drive_payload_verified",
        "agent_watchface_plan_verified": "agent_watchface_plan_verified",
        "agent_drive_background_verified": "agent_drive_background_verified",
        "rotation_locked": "rotation_locked",
        "hrv_verified": "hrv_verified",
    }
    key = mapping.get(field)
    if key is None:
        return False
    if field == "tested":
        return agent_final_install_evidence.adb_runtime_testing_verified(probe)
    if field == "installed" and not agent_final_install_evidence.adb_install_probe_details_verified(probe):
        return False
    if field == "watchface_package_installed" and (
        not agent_final_install_evidence.adb_watchface_package_install_probe_details_verified(probe)
    ):
        return False
    if field == "mic_unsilenced" and (
        not bool(probe.get("status_readable"))
        or not final_install_mic_probe_details_verified(probe)
    ):
        return False
    if field == "watchface_selected" and (
        not agent_final_install_evidence.adb_watchface_selection_probe_details_verified(probe)
    ):
        return False
    if field == "package_versions_current" and not final_install_package_version_probe_details_verified(probe):
        return False
    if field == "watchface_opens_clawhark" and (
        not agent_final_install_evidence.adb_watchface_tap_probe_details_verified(probe)
    ):
        return False
    if field == "agent_executor_contract_verified" and (
        not bool(probe.get("status_readable"))
        or not final_install_agent_execution_decision_verified(probe)
        or not agent_final_install_evidence.watchface_decision_trace_verified(probe)
    ):
        return False
    if field == "watchface_decision_trace_verified" and (
        not bool(probe.get("status_readable"))
        or not agent_final_install_evidence.watchface_decision_trace_verified(probe)
    ):
        return False
    if field == "agent_drive_payload_verified" and (
        not bool(probe.get("status_readable"))
        or not agent_final_install_evidence.adb_drive_payload_probe_details_verified(probe)
    ):
        return False
    if field == "agent_watchface_plan_verified" and (
        not bool(probe.get("status_readable"))
        or not agent_final_install_evidence.adb_watchface_plan_probe_details_verified(probe)
    ):
        return False
    if field == "agent_drive_background_verified" and (
        not bool(probe.get("status_readable"))
        or not bool(probe.get("background_metadata_readable"))
        or not bool(probe.get("background_file_present"))
        or not final_install_background_probe_details_verified(probe)
    ):
        return False
    if field == "rotation_locked" and not final_install_rotation_lock_probe_details_verified(probe):
        return False
    if field == "hrv_verified" and not bool(probe.get("health_readable")):
        return False
    return bool(probe.get(key))


def final_install_matrix_supports_field(
    matrix_watch: dict[str, Any],
    field: str,
    device: dict[str, Any] | None = None,
) -> bool:
    if field == "tested":
        return bool(matrix_watch.get("ready"))
    if field == "drive_upload_verified":
        return check_by_name(matrix_watch, "drive_manifest_integrity").get("status") == PASS
    if field == "hrv_verified":
        device = device or {}
        return (
            check_by_name(matrix_watch, "hrv_to_ability").get("status") == PASS
            and bool(matrix_watch.get("ready"))
            and bool(matrix_watch.get("_matrix_overall_ready"))
            and bool(device.get("post_install_pipeline_overall_ready"))
        )
    return False


def final_install_background_probe_details_verified(probe: dict[str, Any]) -> bool:
    requested_name = safe_background_file_name(probe.get("agent_face_background_drive_file_name"))
    metadata_name = safe_background_file_name(probe.get("background_metadata_drive_file_name"))
    local_size = positive_int_or_none(probe.get("background_file_bytes"))
    metadata_size = positive_int_or_none(probe.get("background_metadata_drive_size_bytes"))
    return (
        bool(probe.get("agent_drive_background_verified"))
        and requested_name is not None
        and metadata_name == requested_name
        and local_size is not None
        and metadata_size is not None
        and local_size == metadata_size
        and bool(probe.get("background_metadata_drive_file_id_present"))
        and bool(probe.get("background_metadata_drive_modified_time_present"))
        and positive_int_or_none(probe.get("background_metadata_cached_at_ms")) is not None
        and bool(probe.get("background_file_matches_drive_size"))
    )


def final_install_package_version_probe_details_verified(probe: dict[str, Any]) -> bool:
    return (
        bool(probe.get("package_versions_current"))
        and bool(probe.get("app_package_version_readable"))
        and bool(probe.get("watchface_package_version_readable"))
        and bool(probe.get("app_version_current"))
        and bool(probe.get("watchface_version_current"))
        and bool(probe.get("app_watchface_version_aligned"))
        and positive_int_or_none(probe.get("expected_app_version_code")) is not None
        and clean_string(probe.get("expected_app_version_name")) is not None
        and positive_int_or_none(probe.get("expected_watchface_version_code")) is not None
        and clean_string(probe.get("expected_watchface_version_name")) is not None
    )


def final_install_rotation_lock_probe_details_verified(probe: dict[str, Any]) -> bool:
    return (
        bool(probe.get("rotation_locked"))
        and bool(probe.get("rotation_settings_readable"))
        and bool(probe.get("rotation_accelerometer_disabled"))
        and bool(probe.get("rotation_user_rotation_zero"))
        and bool(probe.get("rotation_user_rotation_locked"))
    )


def final_install_agent_execution_decision_verified(probe: dict[str, Any]) -> bool:
    role = clean_string(probe.get("watch_executor_role"))
    expected = EXECUTOR_ROLE_DECISION_CONTRACT.get(role or "")
    evidence_present = (
        bool(probe.get("agent_execution_evidence_present"))
        or positive_int_or_none(probe.get("agent_execution_evidence_count")) is not None
        or bool(string_set(probe.get("agent_execution_evidence")))
    )
    return (
        bool(probe.get("agent_executor_contract_verified"))
        and expected is not None
        and probe.get("agent_execution_outcome") == expected[0]
        and probe.get("agent_execution_owner") == expected[1]
        and clean_string(probe.get("agent_execution_reason")) is not None
        and clean_string(probe.get("agent_executed_mode")) is not None
        and evidence_present
        and agent_final_install_evidence.watchface_decision_trace_verified(probe)
    )


def final_install_mic_probe_details_verified(probe: dict[str, Any]) -> bool:
    return (
        bool(probe.get("mic_unsilenced"))
        and bool(probe.get("mic_status_unsilenced"))
        and bool(probe.get("mic_status_recording"))
        and bool(probe.get("mic_status_audio_record_active"))
        and bool(probe.get("mic_status_hardware_active"))
        and bool(probe.get("mic_status_session_present"))
        and bool(probe.get("mic_status_session_active"))
        and bool(probe.get("mic_status_session_observable"))
        and positive_int_or_none(probe.get("mic_status_audio_session_id")) is not None
        and bool(probe.get("mic_audio_dumpsys_readable"))
        and bool(probe.get("mic_audio_dumpsys_exact_package"))
        and bool(probe.get("mic_audio_dumpsys_mic_source"))
        and bool(probe.get("mic_audio_dumpsys_unsilenced"))
        and bool(probe.get("mic_audio_dumpsys_verified"))
    )


def safe_background_file_name(value: Any) -> str | None:
    name = clean_string(value)
    if name is None:
        return None
    if "/" in name or "\\" in name or name in {".", ".."}:
        return None
    lowered = name.lower()
    return name if lowered.endswith((".png", ".jpg", ".jpeg")) else None


def positive_int_or_none(value: Any) -> int | None:
    if isinstance(value, bool):
        return None
    try:
        number = int(value)
    except (TypeError, ValueError):
        return None
    return number if number > 0 else None


def final_install_matrix_watch(device: dict[str, Any], context: dict[str, Any]) -> dict[str, Any]:
    label = clean_string(device.get("label"))
    family = clean_string(device.get("family"))
    fallback = {}
    for watch in list_value(context.get("watch_reports")):
        if not isinstance(watch, dict):
            continue
        if label and clean_string(watch.get("label")) == label:
            return watch
        if family and clean_string(watch.get("family")) == family:
            fallback = watch
    return fallback


def completion_pipeline_manifest_failures(
    value: Any,
    *,
    expected_manifest: Path | None = None,
    expected_sha256: str | None = None,
) -> list[str]:
    if not isinstance(value, str) or not value.strip():
        return ["missing"]
    path = Path(value)
    if not path.is_file():
        return ["file_missing"]
    if expected_manifest is not None and path.resolve() != expected_manifest.resolve():
        return ["path_mismatch"]
    actual_sha256 = file_sha256(path)
    try:
        manifest = json.loads(path.read_text())
    except json.JSONDecodeError:
        return ["invalid_json"]
    if not isinstance(manifest, dict):
        return ["not_object"]
    failures = []
    if expected_sha256 is None:
        failures.append("sha256_missing")
    elif not is_sha256(expected_sha256):
        failures.append("sha256_invalid")
    elif actual_sha256 != expected_sha256.lower():
        failures.append("sha256_mismatch")
    if manifest.get("role") != "agent_export_pipeline_manifest":
        failures.append("wrong_role")
    if not bool(manifest.get("overall_ready")):
        failures.append("overall_ready_false")
    return failures


def is_sha256(value: str) -> bool:
    return len(value) == 64 and all(char in "0123456789abcdef" for char in value.lower())


def file_sha256(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as handle:
        for chunk in iter(lambda: handle.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def all_watch_checks(
    context: dict[str, Any],
    name: str,
    *,
    allow_not_required: bool = False,
) -> dict[str, Any]:
    reports = list_value(context.get("watch_reports"))
    statuses: dict[str, str] = {}
    missing = []
    failing = []
    warning = []
    for report in reports:
        if not isinstance(report, dict):
            continue
        label = str(report.get("label"))
        check = check_by_name(report, name)
        status = check.get("status")
        if status is None:
            missing.append(label)
        elif status == FAIL:
            failing.append(label)
            statuses[label] = status
        elif status == PASS or (allow_not_required and status == NOT_REQUIRED):
            statuses[label] = status
        else:
            warning.append(label)
            statuses[label] = status
    overall = FAIL if failing else UNVERIFIED if missing or warning or not reports else PASS
    return {
        "status": overall,
        "check": name,
        "statuses": statuses,
        "missing": missing,
        "failing": failing,
        "warning_or_unverified": warning,
    }


def check_by_name(report: dict[str, Any], name: str) -> dict[str, Any]:
    for item in list_value(report.get("checks")):
        if isinstance(item, dict) and item.get("name") == name:
            return item
    return {}


def load_watch_summaries(pipeline_dir: Path, manifest: dict[str, Any] | None) -> dict[str, dict[str, Any]]:
    if not isinstance(manifest, dict):
        return {}
    summaries: dict[str, dict[str, Any]] = {}
    for watch in list_value(manifest.get("watches")):
        if not isinstance(watch, dict):
            continue
        label = str(watch.get("label"))
        path = resolve_artifact(pipeline_dir, watch.get("summary_json"))
        data = load_json_or_none(path)
        if isinstance(data, dict):
            summaries[label] = data
    return summaries


def load_watch_feedback_packets(
    pipeline_dir: Path,
    manifest: dict[str, Any] | None,
) -> dict[str, dict[str, Any]]:
    if not isinstance(manifest, dict):
        return {}
    packets: dict[str, dict[str, Any]] = {}
    for watch in list_value(manifest.get("watches")):
        if not isinstance(watch, dict):
            continue
        label = str(watch.get("label"))
        path = resolve_artifact(pipeline_dir, watch.get("feedback_json"))
        data = load_json_or_none(path)
        if isinstance(data, dict):
            packets[label] = data
    return packets


def load_verification(paths: list[Path]) -> dict[str, Any]:
    commands: list[dict[str, Any]] = []
    repo_states: list[dict[str, Any]] = []
    validations: list[dict[str, Any]] = []
    for path in paths:
        data = load_json_or_none(path)
        if not isinstance(data, dict):
            commands.append({"name": str(path), "status": "missing"})
            validations.append(
                {
                    "path": str(path),
                    "valid": False,
                    "missing_required_commands": list(
                        agent_command_evidence.REQUIRED_FINAL_GATE.keys()
                    ),
                    "failed_commands": [str(path)],
                    "missing_repo_state": [],
                    "current_repo_mismatches": [],
                    "final_gate_preset_valid": False,
                }
            )
            continue
        evidence = dict_value(data.get("evidence")) if isinstance(data.get("evidence"), dict) else data
        validation = agent_command_evidence.validate_evidence(evidence, require_final_gate=True)
        validation["path"] = str(path)
        validations.append(validation)
        repo_state = dict_value(evidence.get("repo_state"))
        if repo_state:
            tagged_repo_state = dict(repo_state)
            tagged_repo_state["path"] = str(path)
            repo_states.append(tagged_repo_state)
        if isinstance(evidence.get("commands"), list):
            for item in evidence["commands"]:
                if isinstance(item, dict):
                    commands.append(item)
        elif evidence:
            commands.append(evidence)
    return {
        "commands": commands,
        "repo_states": repo_states,
        "command_evidence_validations": validations,
    }


def matching_command(commands: list[Any], patterns: list[str]) -> dict[str, Any] | None:
    lowered_patterns = [pattern.lower() for pattern in patterns]
    for command in commands:
        if not isinstance(command, dict):
            continue
        name = command_name(command).lower()
        if any(pattern in name for pattern in lowered_patterns):
            return command
    return None


def command_name(command: dict[str, Any]) -> str:
    return str(command.get("name") or command.get("command") or command.get("id") or "")


def command_passed(command: dict[str, Any]) -> bool:
    if bool(command.get("timed_out")):
        return False
    exit_code = command.get("exit_code")
    if isinstance(exit_code, bool):
        return False
    if isinstance(exit_code, int):
        return exit_code == 0
    status = command.get("status")
    return isinstance(status, str) and status.lower() in {"pass", "passed", "ok", "success"}


def context_watch_summaries(context: dict[str, Any]) -> dict[str, dict[str, Any]]:
    return {
        label: summary
        for label, summary in dict_value(context.get("watch_summaries")).items()
        if isinstance(summary, dict)
    }


def context_watch_feedback_packets(context: dict[str, Any]) -> dict[str, dict[str, Any]]:
    return {
        label: packet
        for label, packet in dict_value(context.get("watch_feedback_packets")).items()
        if isinstance(packet, dict)
    }


def per_summary_executor(context: dict[str, Any]) -> dict[str, dict[str, Any]]:
    return {
        label: dict_value(summary.get("agent_executor"))
        for label, summary in context_watch_summaries(context).items()
    }


def requirement(
    req_id: str,
    title: str,
    status: str,
    detail: str,
    evidence: dict[str, Any],
) -> dict[str, Any]:
    return {
        "id": req_id,
        "title": title,
        "status": status,
        "detail": detail,
        "evidence": evidence,
    }


def combine_statuses(*statuses: str) -> str:
    if FAIL in statuses:
        return FAIL
    if UNVERIFIED in statuses:
        return UNVERIFIED
    return PASS


def resolve_artifact(pipeline_dir: Path, value: Any) -> Path:
    if not isinstance(value, str) or not value:
        return pipeline_dir / "__missing__"
    path = Path(value)
    if path.is_absolute():
        return path
    if path.exists():
        return path
    candidate = pipeline_dir / path
    if candidate.exists():
        return candidate
    basename_candidate = pipeline_dir / path.name
    if basename_candidate.exists():
        return basename_candidate
    return path


def render_markdown(audit: dict[str, Any]) -> str:
    lines = [
        "# Agent Executor Completion Audit",
        "",
        f"Overall complete: {'yes' if audit['overall_complete'] else 'no'}",
        f"Status: {audit['overall_status']}",
        f"Failed requirements: {', '.join(audit['failed_requirements']) or 'none'}",
        f"Unverified requirements: {', '.join(audit['unverified_requirements']) or 'none'}",
        "",
        "## Requirements",
        "",
    ]
    for item in list_value(audit.get("requirements")):
        if not isinstance(item, dict):
            continue
        lines.append(f"- {item['id']}: {item['status']} - {item['detail']}")
    return "\n".join(lines)


def load_json_or_none(path: Path | None) -> dict[str, Any] | None:
    if path is None or not path.is_file():
        return None
    return json.loads(path.read_text())


def dict_value(value: Any) -> dict[str, Any]:
    return value if isinstance(value, dict) else {}


def list_value(value: Any) -> list[Any]:
    return value if isinstance(value, list) else []


def string_set(value: Any) -> set[str]:
    return {
        text
        for item in list_value(value)
        if (text := clean_string(item)) is not None
    }


def unique_strings(values: list[str]) -> list[str]:
    unique = []
    seen = set()
    for value in values:
        if value in seen:
            continue
        seen.add(value)
        unique.append(value)
    return unique


def named_counter_count(counter: dict[str, Any], names: set[str]) -> int:
    normalized = {name.lower() for name in names}
    total = 0
    for raw_name, raw_count in counter.items():
        name = clean_string(raw_name)
        if name and name.lower() in normalized:
            total += int_value(raw_count)
    return total


def int_value(value: Any) -> int:
    if isinstance(value, bool):
        return int(value)
    if isinstance(value, int):
        return value
    if isinstance(value, float):
        return int(value)
    return 0


def clean_string(value: Any) -> str | None:
    if not isinstance(value, str):
        return None
    stripped = value.strip()
    return stripped or None


if __name__ == "__main__":
    raise SystemExit(main(sys.argv[1:]))
