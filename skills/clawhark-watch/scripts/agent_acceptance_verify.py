#!/usr/bin/env python3
"""Replay-verify a Agent executor acceptance manifest and archived evidence."""

from __future__ import annotations

import argparse
import hashlib
import json
import sys
from pathlib import Path
from typing import Any


SCRIPT_DIR = Path(__file__).resolve().parent
if str(SCRIPT_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPT_DIR))

import agent_command_evidence  # noqa: E402
import agent_battery_simulation  # noqa: E402
import agent_feedback_packet  # noqa: E402
import agent_field_proof_contract  # noqa: E402
import agent_field_protocol  # noqa: E402
import agent_final_install_evidence  # noqa: E402
import agent_galaxy_live_test  # noqa: E402
import agent_handoff  # noqa: E402
from agent_live_test_contract import (  # noqa: E402
    live_test_bundle_summary_issues,
    live_test_command_issues,
    validate_live_test_report,
)
import multi_watch_readiness  # noqa: E402


REQUIRED_TOP_LEVEL_TRUE = (
    "overall_complete",
    "completion_audit_complete",
    "command_evidence_valid",
    "field_protocol_valid",
    "final_install_evidence_valid",
    "pipeline_artifact_archive_valid",
    "acceptance_input_archive_valid",
)
REQUIRED_INPUT_KEYS = {
    "command_evidence_json",
    "final_install_evidence_json",
    "pipeline_manifest_json",
    "pipeline_artifact_archive_index",
    "field_protocol.field_protocol.json",
    "field_protocol.agent_decision_authority_pack.json",
    "field_protocol.agent_skill_pack.json",
    "field_protocol.agent_drive_dispatch_manifest.json",
    "field_protocol.agent_face_background.png",
}
REQUIRED_PIPELINE_ARTIFACT_KEYS = {
    "artifacts.multi_watch_readiness_json",
    "artifacts.agent_handoff_json",
    "artifacts.agent_intelligence_dashboard_json",
    "artifacts.agent_battery_simulation_json",
    "artifacts.agent_next_runtime_evidence_json",
}
ADB_BUNDLE_REQUIRED_ARCHIVE_SUFFIXES = (
    "adb_bundle_manifest.json",
    "status/clawhark_status.json",
    "status/health_latest.json",
    "status/agent_face_background.meta.json",
    "status/agent_face_background",
    "pm-path-ai.etti.clawhark.txt",
    "pm-path-ai.etti.clawhark.face.txt",
    "package-ai.etti.clawhark.txt",
    "package-ai.etti.clawhark.face.txt",
    "dumpsys-wallpaper.txt",
    "dumpsys-audio.txt",
    "settings-rotation.txt",
    "cmd-window-user-rotation.txt",
    "dumpsys-window-displays.txt",
    "screencap.png",
    "watchface-tap-activity.txt",
)
AGENT_FACE_BACKGROUND_KIND_KEYS = ("agent_face_background", "AgentFaceBackground")
AGENT_FACE_BACKGROUND_DOWNLOAD_OPERATIONS = (
    "agent_face_background_download",
    "agent_face_file_download",
    "agent_face_download",
)
VERIFIED_BACKGROUND_IMAGE_STATUSES = ("manifest_verified", "runtime_verified")
EXECUTOR_ROLE_DECISION_CONTRACT = {
    "DirectAgentExecutor": ("ExecuteAgent", "Agent"),
    "JustInTimeOverlay": ("ApplyLocalOverlay", "WatchOverlay"),
    "SafetyRecovery": ("SafetyPreempt", "WatchSafety"),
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
FIELD_PROOF_SOURCE_TRACKER = agent_field_proof_contract.FIELD_PROOF_SOURCE_TRACKER
EXPECTED_DASHBOARD_ITEM_IDS = (
    "item_2_feedback_dashboard",
    "item_3_personalized_physiology_baselines",
    "item_4_sensor_quality_scoring",
    "item_5_per_watch_battery_energy_model",
    "item_6_stronger_cycling_detection",
    "item_7_data_completeness_audit",
    "item_8_drive_control_plane_integrity",
)


def field_proof_expected_requirements() -> dict[str, dict[str, tuple[str, ...]]]:
    return agent_field_proof_contract.field_proof_expected_requirements()


def field_proof_expected_ids() -> tuple[str, ...]:
    return agent_field_proof_contract.FIELD_PROOF_REQUIREMENT_IDS


DRIVE_DISPATCH_FINAL_INSTALL_CHECKS = {
    "agent_drive_payload_verified",
    "agent_watchface_plan_verified",
    "agent_drive_background_verified",
}
FINAL_INSTALL_PREFLIGHT_CHECK_PRIORITY = (
    "missing_serial",
    "adb_connect_failed",
    "adb_unreachable",
)
NEXT_RUNTIME_REQUIRED_HARD_RULES = (
    "Do not stop or duty-cycle the microphone.",
    "Do not hard-code background images in the app.",
    "Do not treat stale exports as final proof.",
    "Agent decides Drive payloads; the watch executes and reports runtime truth.",
)
NEXT_RUNTIME_REQUIRED_FINAL_PHASES = (
    "Generate command evidence for the current Git HEAD.",
    "Run the field-protocol install commands once at the final deployment point.",
    "Upload the field-protocol Drive payloads for background, priority feedback, mic safety, and cycling Zone 2 phases.",
    "Collect fresh Pixel and Watch5 exports after install.",
    "Run the export pipeline on those fresh exports with command evidence and field protocol attached.",
    "Run final install evidence with ADB probe, tap-watchface, mic, Drive, background, and Watch5 HRV checks.",
    "Run acceptance and replay verification against the same pinned pipeline.",
)
GOAL_STATUS_REQUIREMENT_IDS = (
    "item_2_mic_contract",
    "item_3_adaptive_battery",
    "item_4_capability_layer",
    "item_5_drive_manifest",
    "item_6_personal_physiology",
    "item_7_movement_cycling",
    "item_8_agent_feedback_loop",
)


def main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--manifest", type=Path, required=True, help="acceptance_manifest.json")
    parser.add_argument("--format", choices=("json", "markdown"), default="json")
    parser.add_argument("--strict", action="store_true")
    args = parser.parse_args(argv)

    result = verify_acceptance_manifest(args.manifest)
    if args.format == "markdown":
        print(render_markdown(result))
    else:
        print(json.dumps(result, indent=2, sort_keys=True))
    return 1 if args.strict and not result["valid"] else 0


def verify_acceptance_manifest(path: Path) -> dict[str, Any]:
    failures: list[str] = []
    warnings: list[str] = []
    checks: dict[str, Any] = {}
    manifest_path = path.resolve()
    manifest = read_json(manifest_path, failures, "acceptance_manifest")
    if not isinstance(manifest, dict):
        return result(manifest_path, failures, warnings, checks)

    check(
        checks,
        failures,
        "acceptance_identity",
        manifest.get("schema_version") == 1
        and manifest.get("role") == "agent_executor_acceptance_run"
        and manifest.get("decision_authority") == "Agent"
        and manifest.get("watch_role") == "executor_only",
        "acceptance manifest must be a Agent executor acceptance run",
    )
    for key in REQUIRED_TOP_LEVEL_TRUE:
        check(
            checks,
            failures,
            f"{key}_true",
            bool(manifest.get(key)),
            f"acceptance manifest {key} must be true",
        )

    artifacts = dict_value(manifest.get("artifacts"))
    manifest_artifact = resolve_path(artifacts.get("acceptance_manifest_json"), manifest_path.parent)
    if manifest_artifact is not None:
        check(
            checks,
            failures,
            "acceptance_manifest_artifact_points_to_manifest",
            same_path(manifest_artifact, manifest_path),
            "artifacts.acceptance_manifest_json must point at the verified manifest",
        )
    if "acceptance_replay_verification_valid" in manifest:
        check(
            checks,
            failures,
            "acceptance_replay_verification_valid_true",
            bool(manifest.get("acceptance_replay_verification_valid")),
            "acceptance_replay_verification_valid must be true when present",
        )
    replay_report_path = resolve_path(
        artifacts.get("acceptance_replay_verification_json"),
        manifest_path.parent,
    )
    if replay_report_path is not None:
        replay_report = read_json(
            replay_report_path,
            failures,
            "acceptance_replay_verification_json",
        )
        check(
            checks,
            failures,
            "acceptance_replay_verification_artifact_valid",
            isinstance(replay_report, dict)
            and replay_report.get("role") == "agent_acceptance_replay_verification"
            and bool(replay_report.get("valid"))
            and same_path(
                resolve_path(replay_report.get("manifest_path"), manifest_path.parent)
                or Path(""),
                manifest_path,
            ),
            "acceptance replay verification artifact must be valid for this manifest",
        )

    pipeline_manifest_record = dict_value(manifest.get("pipeline_manifest_archive"))
    pipeline_manifest_check = verify_file_record(
        "pipeline_manifest_archive",
        pipeline_manifest_record,
        manifest_path.parent,
        failures,
        require_bytes=False,
    )
    checks["pipeline_manifest_archive_file"] = pipeline_manifest_check
    pipeline_manifest_sha = clean_string(manifest.get("pipeline_manifest_sha256"))
    check(
        checks,
        failures,
        "pipeline_manifest_sha256_matches_archive",
        pipeline_manifest_check.get("sha256") is not None
        and pipeline_manifest_sha == pipeline_manifest_check.get("sha256"),
        "pipeline_manifest_sha256 must match the archived accepted pipeline manifest",
    )

    pipeline_archive = verify_archive(
        "pipeline_artifact_archive",
        dict_value(manifest.get("pipeline_artifact_archive")),
        "agent_acceptance_pipeline_artifact_archive",
        manifest_path.parent,
        failures,
    )
    checks["pipeline_artifact_archive"] = pipeline_archive
    input_archive = verify_archive(
        "acceptance_input_archive",
        dict_value(manifest.get("acceptance_input_archive")),
        "agent_acceptance_input_archive",
        manifest_path.parent,
        failures,
    )
    checks["acceptance_input_archive"] = input_archive

    verify_cross_links(
        manifest=manifest,
        pipeline_manifest_sha=pipeline_manifest_sha,
        pipeline_archive=pipeline_archive,
        input_archive=input_archive,
        failures=failures,
        checks=checks,
    )
    verify_pipeline_manifest_content(manifest, manifest_path.parent, failures, checks)
    verify_pipeline_artifact_contents(manifest, manifest_path.parent, failures, checks)
    verify_command_evidence(manifest, manifest_path.parent, failures, checks)
    verify_final_install_evidence(
        manifest,
        manifest_path.parent,
        pipeline_manifest_sha,
        failures,
        checks,
    )
    verify_live_test_evidence(manifest, manifest_path.parent, failures, checks)
    verify_acceptance_next_runtime_evidence(manifest, manifest_path.parent, failures, checks)
    verify_field_protocol(manifest, manifest_path.parent, failures, checks)

    return result(manifest_path, failures, warnings, checks)


def verify_archive(
    name: str,
    archive: dict[str, Any],
    expected_role: str,
    manifest_dir: Path,
    failures: list[str],
) -> dict[str, Any]:
    checks: dict[str, Any] = {}
    check(
        checks,
        failures,
        "identity",
        archive.get("schema_version") == 1 and archive.get("role") == expected_role,
        f"{name} must have role {expected_role}",
    )
    check(checks, failures, "valid_flag", bool(archive.get("valid")), f"{name}.valid must be true")
    missing = list_value(archive.get("missing"))
    check(checks, failures, "no_missing", not missing, f"{name}.missing must be empty")

    files = [item for item in list_value(archive.get("files")) if isinstance(item, dict)]
    file_checks = [
        verify_file_record(f"{name}.files[{record.get('key')}]", record, manifest_dir, failures)
        for record in files
    ]
    checks["file_count"] = len(files)
    checks["files"] = file_checks

    index_record = dict_value(archive.get("index"))
    index_check = verify_file_record(f"{name}.index", index_record, manifest_dir, failures)
    checks["index"] = index_check
    index_path = index_check.get("path")
    index_json = read_json(Path(index_path), failures, f"{name}.index") if index_path else None
    if isinstance(index_json, dict):
        check(
            checks,
            failures,
            "index_identity",
            index_json.get("schema_version") == 1 and index_json.get("role") == expected_role,
            f"{name} index must have role {expected_role}",
        )
        index_missing = list_value(index_json.get("missing"))
        check(
            checks,
            failures,
            "index_no_missing",
            not index_missing,
            f"{name} index missing list must be empty",
        )
        index_files = [
            item for item in list_value(index_json.get("files")) if isinstance(item, dict)
        ]
        archive_file_map = file_map(files)
        index_file_map = file_map(index_files)
        check(
            checks,
            failures,
            "index_files_match_manifest",
            archive_file_map == index_file_map,
            f"{name} index files must match the acceptance manifest archive records",
        )
        checks["index_file_count"] = len(index_files)
        for record in index_files:
            verify_file_record(f"{name}.index.files[{record.get('key')}]", record, manifest_dir, failures)
    return checks


def verify_cross_links(
    *,
    manifest: dict[str, Any],
    pipeline_manifest_sha: str | None,
    pipeline_archive: dict[str, Any],
    input_archive: dict[str, Any],
    failures: list[str],
    checks: dict[str, Any],
) -> None:
    input_files = {
        str(item.get("key")): item
        for item in list_value(dict_value(manifest.get("acceptance_input_archive")).get("files"))
        if isinstance(item, dict)
    }
    pipeline_files = {
        str(item.get("key")): item
        for item in list_value(dict_value(manifest.get("pipeline_artifact_archive")).get("files"))
        if isinstance(item, dict)
    }
    missing_input_keys = sorted(REQUIRED_INPUT_KEYS - set(input_files))
    missing_pipeline_keys = sorted(REQUIRED_PIPELINE_ARTIFACT_KEYS - set(pipeline_files))
    check(
        checks,
        failures,
        "required_acceptance_input_keys",
        not missing_input_keys,
        "acceptance input archive missing required keys: " + ", ".join(missing_input_keys),
    )
    check(
        checks,
        failures,
        "required_pipeline_artifact_keys",
        not missing_pipeline_keys,
        "pipeline artifact archive missing required keys: " + ", ".join(missing_pipeline_keys),
    )

    pipeline_index_sha = clean_string(
        dict_value(dict_value(manifest.get("pipeline_artifact_archive")).get("index")).get("sha256")
    )
    input_pipeline_index_sha = clean_string(
        dict_value(input_files.get("pipeline_artifact_archive_index")).get("sha256")
    )
    check(
        checks,
        failures,
        "input_archive_pins_pipeline_artifact_index",
        pipeline_index_sha is not None and pipeline_index_sha == input_pipeline_index_sha,
        "acceptance input archive must pin the pipeline artifact index SHA-256",
    )
    input_pipeline_manifest_sha = clean_string(
        dict_value(input_files.get("pipeline_manifest_json")).get("sha256")
    )
    check(
        checks,
        failures,
        "input_archive_pins_pipeline_manifest",
        pipeline_manifest_sha is not None and pipeline_manifest_sha == input_pipeline_manifest_sha,
        "acceptance input archive must pin the accepted pipeline manifest SHA-256",
    )
    checks["cross_link_valid"] = not missing_input_keys and not missing_pipeline_keys
    checks["pipeline_archive_file_checks_seen"] = bool(pipeline_archive.get("files"))
    checks["input_archive_file_checks_seen"] = bool(input_archive.get("files"))


def verify_pipeline_manifest_content(
    manifest: dict[str, Any],
    manifest_dir: Path,
    failures: list[str],
    checks: dict[str, Any],
) -> None:
    path = resolve_path(dict_value(manifest.get("pipeline_manifest_archive")).get("path"), manifest_dir)
    pipeline = read_json(path, failures, "pipeline_manifest_archive") if path else None
    required = set(list_value(pipeline.get("required_families"))) if isinstance(pipeline, dict) else set()
    ok = (
        isinstance(pipeline, dict)
        and pipeline.get("schema_version") == 1
        and pipeline.get("role") == "agent_export_pipeline_manifest"
        and bool(pipeline.get("overall_ready"))
        and bool(pipeline.get("matrix_overall_ready"))
        and bool(pipeline.get("agent_intelligence_dashboard_ready"))
        and bool(pipeline.get("agent_battery_simulation_ready"))
        and {"pixel_watch", "samsung_watch5_pro"}.issubset(required)
        and not list_value(pipeline.get("missing_required_families"))
        and not list_value(pipeline.get("failed_watches"))
    )
    check(
        checks,
        failures,
        "pipeline_manifest_content_replay",
        ok,
        with_detail(
            "accepted pipeline manifest must replay as ready for Pixel and Watch5 Agent execution",
            {
                "overall_ready": dict_value(pipeline).get("overall_ready"),
                "matrix_overall_ready": dict_value(pipeline).get("matrix_overall_ready"),
                "dashboard_ready": dict_value(pipeline).get("agent_intelligence_dashboard_ready"),
                "failed_watches": list_value(dict_value(pipeline).get("failed_watches")),
                "missing_required_families": list_value(
                    dict_value(pipeline).get("missing_required_families")
                ),
            },
        ),
    )


def verify_pipeline_artifact_contents(
    manifest: dict[str, Any],
    manifest_dir: Path,
    failures: list[str],
    checks: dict[str, Any],
) -> None:
    pipeline_path = resolve_path(
        dict_value(manifest.get("pipeline_manifest_archive")).get("path"),
        manifest_dir,
    )
    pipeline = read_json(pipeline_path, failures, "pipeline_manifest_archive_for_handoff") if pipeline_path else None
    pipeline_value = dict_value(pipeline)
    primary_watch = clean_string(pipeline_value.get("primary_watch"))
    matrix = read_pipeline_artifact_json(
        manifest,
        manifest_dir,
        "artifacts.multi_watch_readiness_json",
        failures,
    )
    required = set(list_value(matrix.get("required_families"))) if isinstance(matrix, dict) else set()
    matrix_family_contract = artifact_family_contract(
        matrix,
        required={"pixel_watch", "samsung_watch5_pro"},
    )
    matrix_trace_contract = matrix_watchface_trace_contract(matrix)
    matrix_ok = (
        isinstance(matrix, dict)
        and matrix.get("schema_version") == 1
        and matrix.get("role") == "clawhark_multi_watch_readiness_matrix"
        and bool(matrix.get("overall_ready"))
        and {"pixel_watch", "samsung_watch5_pro"}.issubset(required)
        and not list_value(matrix.get("missing_required_families"))
        and not list_value(matrix.get("failed_watches"))
        and bool(list_value(matrix.get("watches")))
        and matrix_family_contract["ok"]
        and matrix_trace_contract["ok"]
    )
    checks["archived_multi_watch_family_contract"] = matrix_family_contract
    check(
        checks,
        failures,
        "archived_multi_watch_family_contract_valid",
        matrix_family_contract["ok"],
        "archived multi-watch readiness matrix must include Pixel and Watch5 watch rows",
    )
    checks["archived_multi_watch_watchface_trace_contract"] = matrix_trace_contract
    check(
        checks,
        failures,
        "archived_multi_watch_watchface_trace_contract_valid",
        matrix_trace_contract["ok"],
        with_detail(
            "archived multi-watch readiness matrix must include passing watchface trace contracts",
            matrix_trace_contract,
        ),
    )
    check(
        checks,
        failures,
        "archived_multi_watch_readiness_content",
        matrix_ok,
        with_detail(
            "archived multi-watch readiness matrix must be ready for required Pixel and Watch5 families",
            {
                "failed_watches": list_value(dict_value(matrix).get("failed_watches")),
                "missing_required_families": list_value(
                    dict_value(matrix).get("missing_required_families")
                ),
                "family_contract": matrix_family_contract,
                "watchface_trace_contract": matrix_trace_contract,
            },
        ),
    )

    pipeline_next_runtime = read_pipeline_artifact_json(
        manifest,
        manifest_dir,
        "artifacts.agent_next_runtime_evidence_json",
        failures,
    )
    next_runtime_work_order = dict_value(dict_value(pipeline_next_runtime).get("agent_work_order"))
    next_runtime_skill_execution_plan = dict_value(
        dict_value(pipeline_next_runtime).get("agent_skill_execution_plan")
    )

    handoff = read_pipeline_artifact_json(
        manifest,
        manifest_dir,
        "artifacts.agent_handoff_json",
        failures,
    )
    handoff_value = dict_value(handoff)
    must_include = set(list_value(dict_value(handoff_value.get("output_contract")).get("must_include")))
    handoff_cycle = agent_handoff.validate_regular_planning_cycle(
        dict_value(handoff_value.get("agent_regular_planning_cycle"))
    )
    brief_cycle = agent_handoff.validate_regular_planning_cycle(
        dict_value(dict_value(handoff_value.get("agent_decision_brief")).get("regular_planning_cycle"))
    )
    authority_pack = agent_handoff.validate_decision_authority_pack(
        dict_value(handoff_value.get("agent_decision_authority_pack"))
    )
    skill_pack = agent_handoff.validate_agent_skill_pack(
        dict_value(handoff_value.get("agent_skill_pack"))
    )
    handoff_work_order = dict_value(handoff_value.get("agent_work_order"))
    handoff_work_order_matches = bool(handoff_work_order) and handoff_work_order == next_runtime_work_order
    handoff_skill_execution_plan = dict_value(handoff_value.get("agent_skill_execution_plan"))
    handoff_skill_execution_plan_matches = (
        bool(handoff_skill_execution_plan)
        and handoff_skill_execution_plan == next_runtime_skill_execution_plan
    )
    primary_feedback = (
        read_pipeline_artifact_json(
            manifest,
            manifest_dir,
            f"watch.{primary_watch}.feedback_json",
            failures,
        )
        if primary_watch
        else None
    )
    handoff_feedback_report = validate_handoff_primary_feedback_contract(
        handoff_value,
        dict_value(primary_feedback),
        primary_watch,
    )
    handoff_ok = (
        isinstance(handoff, dict)
        and handoff.get("schema_version") == 1
        and handoff.get("role") == "agent_face_planning_handoff"
        and handoff.get("target") == "agent"
        and handoff.get("decision_authority") == "Agent"
        and handoff.get("watch_role") == "executor_only"
        and {
            "decision_authority=Agent",
            "watch_role=executor_only",
            "control_plane=Drive",
            "executor_boundary=execute_agent_with_jit_overlay_and_safety_feedback",
        }.issubset(must_include)
        and handoff_cycle["ok"]
        and brief_cycle["ok"]
        and authority_pack["ok"]
        and skill_pack["ok"]
    )
    checks["archived_agent_handoff_regular_planning_cycle"] = {
        "handoff": handoff_cycle,
        "decision_brief": brief_cycle,
    }
    checks["archived_agent_handoff_authority_pack"] = authority_pack
    checks["archived_agent_handoff_skill_pack"] = skill_pack
    checks["archived_agent_handoff_primary_feedback"] = handoff_feedback_report
    check(
        checks,
        failures,
        "archived_agent_handoff_content",
        handoff_ok,
        "archived Agent handoff must preserve Agent executor-only planning authority, authority pack, skill pack, and regular planning cycle",
    )
    check(
        checks,
        failures,
        "archived_agent_handoff_primary_feedback_valid",
        bool(handoff_feedback_report.get("valid")),
        "archived Agent handoff must preserve primary feedback packet actions and executor evidence",
    )
    checks["archived_agent_handoff_work_order"] = {
        "matches_next_runtime": handoff_work_order_matches,
        "handoff_action_task_count": handoff_work_order.get("action_task_count"),
        "next_runtime_action_task_count": next_runtime_work_order.get("action_task_count"),
        "handoff_source_plan_role": handoff_work_order.get("source_plan_role"),
        "next_runtime_source_plan_role": next_runtime_work_order.get("source_plan_role"),
    }
    check(
        checks,
        failures,
        "archived_agent_handoff_work_order_valid",
        handoff_work_order_matches,
        "archived Agent handoff must preserve the exact next-runtime regular-cycle work order",
    )
    checks["archived_agent_handoff_skill_execution_plan"] = {
        "matches_next_runtime": handoff_skill_execution_plan_matches,
        "handoff_skill_invocation_count": handoff_skill_execution_plan.get("skill_invocation_count"),
        "next_runtime_skill_invocation_count": next_runtime_skill_execution_plan.get("skill_invocation_count"),
        "handoff_covered_action_count": handoff_skill_execution_plan.get("covered_action_count"),
        "next_runtime_covered_action_count": next_runtime_skill_execution_plan.get("covered_action_count"),
    }
    check(
        checks,
        failures,
        "archived_agent_handoff_skill_execution_plan_valid",
        handoff_skill_execution_plan_matches,
        "archived Agent handoff must preserve the exact next-runtime skill execution plan",
    )

    dashboard = read_pipeline_artifact_json(
        manifest,
        manifest_dir,
        "artifacts.agent_intelligence_dashboard_json",
        failures,
    )
    dashboard_cycle = agent_handoff.validate_regular_planning_cycle(
        dict_value(dict_value(dashboard).get("agent_regular_planning_cycle"))
    )
    dashboard_skill_pack = agent_handoff.validate_agent_skill_pack(
        dict_value(dict_value(dashboard).get("agent_skill_pack"))
    )
    dashboard_family_contract = artifact_family_contract(
        dashboard,
        required={"pixel_watch", "samsung_watch5_pro"},
    )
    dashboard_trace_contract = dashboard_watchface_trace_contract(dashboard)
    dashboard_source_contract = validate_dashboard_source_watch_contract(
        dict_value(dashboard),
        pipeline_value,
        dict_value(matrix),
    )
    dashboard_ok = (
        isinstance(dashboard, dict)
        and dashboard.get("schema_version") == 1
        and dashboard.get("role") == "agent_intelligence_dashboard"
        and dashboard.get("target") == "agent"
        and dashboard.get("decision_authority") == "Agent"
        and dashboard.get("watch_role") == "executor_only"
        and bool(dashboard.get("overall_ready_for_agent_planning"))
        and dashboard.get("overall_status") != "fail"
        and bool(list_value(dashboard.get("item_reports")))
        and dashboard_cycle["ok"]
        and dashboard_skill_pack["ok"]
        and dashboard_family_contract["ok"]
        and dashboard_trace_contract["ok"]
        and dashboard_source_contract["valid"]
    )
    checks["archived_agent_dashboard_regular_planning_cycle"] = dashboard_cycle
    checks["archived_agent_dashboard_skill_pack"] = dashboard_skill_pack
    checks["archived_agent_dashboard_family_contract"] = dashboard_family_contract
    checks["archived_agent_dashboard_source_watch_contract"] = dashboard_source_contract
    check(
        checks,
        failures,
        "archived_agent_dashboard_family_contract_valid",
        dashboard_family_contract["ok"],
        "archived Agent dashboard must include Pixel and Watch5 watch cards",
    )
    check(
        checks,
        failures,
        "archived_agent_dashboard_source_watch_contract_valid",
        bool(dashboard_source_contract.get("valid")),
        "archived Agent dashboard watch rows must match the accepted pipeline watches and matrix",
    )
    checks["archived_agent_dashboard_watchface_trace_contract"] = dashboard_trace_contract
    check(
        checks,
        failures,
        "archived_agent_dashboard_watchface_trace_contract_valid",
        dashboard_trace_contract["ok"],
        with_detail(
            "archived Agent dashboard must include passing watchface trace contracts",
            dashboard_trace_contract,
        ),
    )
    check(
        checks,
        failures,
        "archived_agent_dashboard_content",
        dashboard_ok,
        with_detail(
            "archived Agent intelligence dashboard must be ready for Agent planning with a valid skill pack",
            dashboard_readiness_detail(
                dict_value(dashboard),
                dashboard_cycle,
                dashboard_skill_pack,
                dashboard_family_contract,
                dashboard_trace_contract,
                dashboard_source_contract,
            ),
        ),
    )

    battery_simulation = read_pipeline_artifact_json(
        manifest,
        manifest_dir,
        "artifacts.agent_battery_simulation_json",
        failures,
    )
    battery_validation = (
        agent_battery_simulation.validate_simulation(battery_simulation)
        if isinstance(battery_simulation, dict)
        else {"valid": False}
    )
    checks["archived_battery_simulation_validation"] = battery_validation
    battery_ok = (
        isinstance(battery_simulation, dict)
        and battery_simulation.get("schema_version") == 1
        and battery_simulation.get("role") == "agent_battery_governor_simulation"
        and battery_simulation.get("decision_authority") == "Agent"
        and battery_simulation.get("watch_role") == "executor_only"
        and bool(dict_value(battery_simulation.get("mic_policy")).get("mic_never_disabled"))
        and bool(battery_validation.get("valid"))
    )
    check(
        checks,
        failures,
        "archived_agent_battery_simulation_content",
        battery_ok,
        "archived Agent battery simulation must preserve mic-on executor-only governor semantics",
    )

    verify_archived_pipeline_next_runtime_evidence(manifest, manifest_dir, failures, checks)
    verify_archived_watch_artifacts(manifest, manifest_dir, failures, checks)


def validate_handoff_primary_feedback_contract(
    handoff: dict[str, Any],
    primary_feedback: dict[str, Any],
    primary_watch: str | None,
) -> dict[str, Any]:
    contract = dict_value(handoff.get("source_feedback_contract"))
    feedback_actions = list_value(primary_feedback.get("recommended_actions"))
    max_actions = positive_int_value(contract.get("max_actions"))
    expected_actions = feedback_actions[: max_actions] if max_actions is not None else []
    handoff_actions = list_value(handoff.get("recommended_actions_for_agent"))
    executor_evidence = dict_value(handoff.get("executor_evidence"))
    planning_inputs = dict_value(
        dict_value(handoff.get("agent_decision_brief")).get("planning_inputs")
    )
    invalid: list[str] = []
    if not primary_watch:
        invalid.append("primary_watch")
    if not primary_feedback:
        invalid.append("primary_feedback")
    if contract.get("schema_version") != 1:
        invalid.append("source_feedback_contract.schema_version")
    if contract.get("role") != "agent_primary_feedback_contract":
        invalid.append("source_feedback_contract.role")
    if clean_string(contract.get("decision_authority")) != "Agent":
        invalid.append("source_feedback_contract.decision_authority")
    if clean_string(contract.get("watch_role")) != "executor_only":
        invalid.append("source_feedback_contract.watch_role")
    if (
        clean_string(contract.get("selection_rule"))
        != "first_n_feedback_recommended_actions_after_feedback_packet_ordering"
    ):
        invalid.append("source_feedback_contract.selection_rule")
    if max_actions is None:
        invalid.append("source_feedback_contract.max_actions")
    if positive_int_value(contract.get("source_recommended_action_count")) != len(feedback_actions):
        invalid.append("source_feedback_contract.source_recommended_action_count")
    if positive_int_value(contract.get("selected_recommended_action_count")) != len(expected_actions):
        invalid.append("source_feedback_contract.selected_recommended_action_count")
    if handoff_actions != expected_actions:
        invalid.append("recommended_actions_for_agent")
    for field in ("readiness", "capabilities", "battery", "feedback_loop"):
        if dict_value(executor_evidence.get(field)) != dict_value(primary_feedback.get(field)):
            invalid.append(f"executor_evidence.{field}")
    if planning_inputs.get("feedback_packet_present") is not True:
        invalid.append("agent_decision_brief.planning_inputs.feedback_packet_present")
    feedback_readiness_status = dict_value(primary_feedback.get("readiness")).get("status")
    if planning_inputs.get("feedback_readiness_status") != feedback_readiness_status:
        invalid.append("agent_decision_brief.planning_inputs.feedback_readiness_status")
    if primary_watch and clean_string(planning_inputs.get("primary_watch")) not in {None, primary_watch}:
        invalid.append("agent_decision_brief.planning_inputs.primary_watch")
    return {
        "valid": not invalid,
        "primary_watch": primary_watch,
        "source_recommended_action_count": len(feedback_actions),
        "selected_recommended_action_count": len(expected_actions),
        "handoff_recommended_action_count": len(handoff_actions),
        "invalid": invalid,
    }


def validate_dashboard_source_watch_contract(
    dashboard: dict[str, Any],
    pipeline: dict[str, Any],
    matrix: dict[str, Any],
) -> dict[str, Any]:
    contract = dict_value(dashboard.get("source_watch_contract"))
    expected_refs = [
        {
            "label": str(watch.get("label") or f"watch_{index}"),
            "family": str(watch.get("family") or ""),
            "ready": bool(watch.get("ready")),
            "source": watch.get("source"),
        }
        for index, watch_value in enumerate(list_value(pipeline.get("watches")))
        if isinstance(watch_value, dict)
        for watch in [dict_value(watch_value)]
    ]
    dashboard_refs = [
        {
            "label": str(watch.get("label") or f"watch_{index}"),
            "family": str(watch.get("family") or ""),
            "ready": bool(watch.get("ready")),
            "source": watch.get("source"),
        }
        for index, watch_value in enumerate(list_value(dashboard.get("watches")))
        if isinstance(watch_value, dict)
        for watch in [dict_value(watch_value)]
    ]
    item_ids = [
        clean_string(item.get("id")) or ""
        for item in list_value(dashboard.get("item_reports"))
        if isinstance(item, dict)
    ]
    invalid: list[str] = []
    if contract.get("schema_version") != 1:
        invalid.append("source_watch_contract.schema_version")
    if contract.get("role") != "agent_dashboard_source_watch_contract":
        invalid.append("source_watch_contract.role")
    if clean_string(contract.get("decision_authority")) != "Agent":
        invalid.append("source_watch_contract.decision_authority")
    if clean_string(contract.get("watch_role")) != "executor_only":
        invalid.append("source_watch_contract.watch_role")
    if positive_int_value(contract.get("source_watch_count")) != len(expected_refs):
        invalid.append("source_watch_contract.source_watch_count")
    if positive_int_value(contract.get("dashboard_watch_count")) != len(dashboard_refs):
        invalid.append("source_watch_contract.dashboard_watch_count")
    if list_value(contract.get("source_watch_refs")) != expected_refs:
        invalid.append("source_watch_contract.source_watch_refs")
    if list_value(contract.get("dashboard_watch_refs")) != dashboard_refs:
        invalid.append("source_watch_contract.dashboard_watch_refs")
    if dashboard_refs != expected_refs:
        invalid.append("watches.source_refs")
    if positive_int_value(dashboard.get("watch_count")) != len(expected_refs):
        invalid.append("watch_count")
    if clean_string(dashboard.get("primary_watch")) != clean_string(pipeline.get("primary_watch")):
        invalid.append("primary_watch")
    if dict_value(dashboard.get("matrix")) != agent_handoff.matrix_summary(matrix):
        invalid.append("matrix")
    if item_ids != list(EXPECTED_DASHBOARD_ITEM_IDS):
        invalid.append("item_reports.ids")
    if len(item_ids) != len(set(item_ids)):
        invalid.append("item_reports.unique_ids")
    return {
        "valid": not invalid,
        "expected_watch_refs": expected_refs,
        "dashboard_watch_refs": dashboard_refs,
        "item_ids": item_ids,
        "invalid": invalid,
    }


def verify_archived_pipeline_next_runtime_evidence(
    manifest: dict[str, Any],
    manifest_dir: Path,
    failures: list[str],
    checks: dict[str, Any],
) -> None:
    pipeline_path = resolve_path(
        dict_value(manifest.get("pipeline_manifest_archive")).get("path"),
        manifest_dir,
    )
    pipeline = (
        read_json(pipeline_path, failures, "pipeline_manifest_archive_for_next_runtime")
        if pipeline_path
        else None
    )
    plan = read_pipeline_artifact_json(
        manifest,
        manifest_dir,
        "artifacts.agent_next_runtime_evidence_json",
        failures,
    )
    plan_value = dict_value(plan)
    source = dict_value(plan_value.get("source"))
    status = clean_string(plan_value.get("status")) or clean_string(plan_value.get("overall_status"))
    overall_status = clean_string(plan_value.get("overall_status"))
    actions = list_value(plan_value.get("required_actions"))
    blockers = string_list(plan_value.get("blockers"))
    plan_action_count = positive_int_value(plan_value.get("required_action_count"))
    pipeline_value = dict_value(pipeline)
    pipeline_status = clean_string(pipeline_value.get("next_runtime_evidence_status"))
    pipeline_action_count = positive_int_value(
        pipeline_value.get("next_runtime_evidence_required_action_count")
    )
    check(
        checks,
        failures,
        "archived_pipeline_next_runtime_identity",
        isinstance(plan, dict)
        and plan_value.get("schema_version") == 1
        and plan_value.get("role") == "agent_next_runtime_evidence_plan"
        and plan_value.get("decision_authority") == "Agent"
        and plan_value.get("watch_role") == "executor_only"
        and source.get("kind") == "pipeline",
        "archived pipeline next-runtime evidence must be a Agent pipeline evidence plan",
    )
    check(
        checks,
        failures,
        "archived_pipeline_next_runtime_status_alias_consistent",
        status is not None and overall_status is not None and status == overall_status,
        "archived pipeline next-runtime evidence status and overall_status must match",
    )
    check(
        checks,
        failures,
        "archived_pipeline_next_runtime_status_matches_manifest",
        pipeline_status is not None and pipeline_status == status,
        "archived pipeline next-runtime evidence status must match accepted pipeline manifest",
    )
    check(
        checks,
        failures,
        "archived_pipeline_next_runtime_action_count_alias_consistent",
        plan_action_count is not None and plan_action_count == len(actions),
        "archived pipeline next-runtime evidence required_action_count must match required_actions",
    )
    check(
        checks,
        failures,
        "archived_pipeline_next_runtime_action_count_matches_manifest",
        pipeline_action_count is not None and pipeline_action_count == len(actions),
        "archived pipeline next-runtime evidence action count must match accepted pipeline manifest",
    )
    expected_blockers = expected_pipeline_next_runtime_blockers(pipeline_value, plan_value)
    check(
        checks,
        failures,
        "archived_pipeline_next_runtime_blockers_match_manifest",
        sorted(blockers) == expected_blockers,
        "archived pipeline next-runtime evidence blockers must match accepted pipeline state",
    )
    check(
        checks,
        failures,
        "archived_pipeline_next_runtime_completion_requirements_match_manifest",
        plan_completion_requirements_match(
            plan_value,
            string_list(pipeline_value.get("completion_failed_requirements")),
            string_list(pipeline_value.get("completion_unverified_requirements")),
        ),
        "archived pipeline next-runtime completion requirements must match accepted pipeline manifest",
    )
    check(
        checks,
        failures,
        "archived_pipeline_next_runtime_watch_scope_matches_manifest",
        plan_watch_scope_matches_pipeline(plan_value, pipeline_value),
        "archived pipeline next-runtime watch scope must match accepted pipeline manifest",
    )
    goal_status_report = validate_next_runtime_goal_status_table(
        plan_value,
        string_list(pipeline_value.get("completion_failed_requirements")),
        string_list(pipeline_value.get("completion_unverified_requirements")),
    )
    check(
        checks,
        failures,
        "archived_pipeline_next_runtime_goal_status_table_valid",
        bool(goal_status_report.get("valid")),
        "archived pipeline next-runtime goal status table must match item 2-8 completion state and actions",
    )
    completion_audit = read_pipeline_artifact_json(
        manifest,
        manifest_dir,
        "artifacts.completion_audit_json",
        failures,
    )
    artifact_readiness_report = validate_pipeline_artifact_readiness(
        plan_value,
        pipeline_value,
        dict_value(completion_audit),
        manifest_dir,
    )
    check(
        checks,
        failures,
        "archived_pipeline_next_runtime_artifact_readiness_matches_inputs",
        bool(artifact_readiness_report.get("valid")),
        "archived pipeline next-runtime artifact readiness must match required artifacts and final-install state",
    )
    hard_rule_report = validate_next_runtime_hard_rules(plan_value)
    check(
        checks,
        failures,
        "archived_pipeline_next_runtime_hard_rules_valid",
        bool(hard_rule_report.get("valid")),
        "archived pipeline next-runtime hard rules must preserve mic, Drive, background, stale-export, and Agent authority constraints",
    )
    final_phase_report = validate_next_runtime_final_phases(plan_value)
    check(
        checks,
        failures,
        "archived_pipeline_next_runtime_final_phases_valid",
        bool(final_phase_report.get("valid")),
        "archived pipeline next-runtime final runtime phases must preserve the final evidence protocol",
    )
    contract_report = validate_next_runtime_contracts(plan_value, actions)
    check(
        checks,
        failures,
        "archived_pipeline_next_runtime_schedule_valid",
        bool(contract_report.get("schedule_valid")),
        "archived pipeline next-runtime schedule must be ordered, counted, and Agent-owned",
    )
    check(
        checks,
        failures,
        "archived_pipeline_next_runtime_action_contracts_valid",
        bool(contract_report.get("all_action_contracts_valid")),
        "archived pipeline next-runtime required actions must all carry valid evidence contracts",
    )
    check(
        checks,
        failures,
        "archived_pipeline_next_runtime_dashboard_contracts_valid",
        bool(contract_report.get("dashboard_contracts_valid")),
        "archived pipeline dashboard next-runtime actions must carry valid evidence contracts",
    )
    check(
        checks,
        failures,
        "archived_pipeline_next_runtime_completion_contracts_valid",
        bool(contract_report.get("completion_contracts_valid")),
        "archived pipeline completion next-runtime actions must carry valid evidence contracts",
    )
    check(
        checks,
        failures,
        "archived_pipeline_next_runtime_completion_plan_actions_valid",
        bool(contract_report.get("completion_plan_actions_valid")),
        "archived pipeline completion next-runtime plan actions must match required completion actions",
    )
    check(
        checks,
        failures,
        "archived_pipeline_next_runtime_completion_plan_statuses_valid",
        bool(contract_report.get("completion_plan_statuses_valid")),
        "archived pipeline completion next-runtime plans must match completion requirements",
    )
    check(
        checks,
        failures,
        "archived_pipeline_next_runtime_dashboard_plan_actions_valid",
        bool(contract_report.get("dashboard_plan_actions_valid")),
        "archived pipeline dashboard next-runtime plan actions must match required dashboard actions",
    )
    check(
        checks,
        failures,
        "archived_pipeline_next_runtime_watch_contracts_valid",
        bool(contract_report.get("watch_contracts_valid")),
        "archived pipeline watch next-runtime actions must carry valid evidence contracts",
    )
    check(
        checks,
        failures,
        "archived_pipeline_next_runtime_watch_plan_actions_valid",
        bool(contract_report.get("watch_plan_actions_valid")),
        "archived pipeline watch next-runtime plan actions must match required watch actions",
    )
    check(
        checks,
        failures,
        "archived_pipeline_next_runtime_schedule_contracts_valid",
        bool(contract_report.get("schedule_contracts_valid")),
        "archived pipeline runtime schedule actions must preserve all evidence contracts",
    )
    check(
        checks,
        failures,
        "archived_pipeline_next_runtime_work_order_valid",
        bool(contract_report.get("work_order_valid")),
        "archived pipeline next-runtime evidence must include a valid Agent regular-cycle work order",
    )
    check(
        checks,
        failures,
        "archived_pipeline_next_runtime_action_graph_valid",
        bool(contract_report.get("action_graph_valid")),
        "archived pipeline next-runtime action graph must match required actions and deferred dependencies",
    )
    check(
        checks,
        failures,
        "archived_pipeline_next_runtime_skill_execution_plan_valid",
        bool(contract_report.get("skill_execution_plan_valid")),
        "archived pipeline next-runtime skill execution plan must match Agent work-order routes and action graph",
    )
    check(
        checks,
        failures,
        "archived_pipeline_next_runtime_drive_dispatch_plan_valid",
        bool(contract_report.get("drive_dispatch_plan_valid")),
        "archived pipeline next-runtime Drive dispatch plan must match field-protocol upload manifest and final-install Drive proof contracts",
    )
    check(
        checks,
        failures,
        "archived_pipeline_next_runtime_field_proof_requirements_valid",
        bool(contract_report.get("field_proof_requirements_valid")),
        "archived pipeline next-runtime field-proof requirements must preserve every tracker field checklist for Agent",
    )
    check(
        checks,
        failures,
        "archived_pipeline_next_runtime_final_install_proof_blockers_valid",
        bool(contract_report.get("final_install_proof_blockers_valid")),
        "archived pipeline final-install proof blockers must match required actions and contracts",
    )
    check(
        checks,
        failures,
        "archived_pipeline_next_runtime_final_install_deferred_checks_valid",
        bool(contract_report.get("final_install_deferred_checks_valid")),
        "archived pipeline deferred final-install checks must match failed device checks",
    )
    checks["archived_pipeline_next_runtime_evidence"] = {
        "status": status,
        "blockers": blockers,
        "expected_blockers": expected_blockers,
        "completion_requirements_match_manifest": plan_completion_requirements_match(
            plan_value,
            string_list(pipeline_value.get("completion_failed_requirements")),
            string_list(pipeline_value.get("completion_unverified_requirements")),
        ),
        "goal_status_table": goal_status_report,
        "watch_scope_matches_manifest": plan_watch_scope_matches_pipeline(plan_value, pipeline_value),
        "artifact_readiness": artifact_readiness_report,
        "hard_rules": hard_rule_report,
        "final_runtime_phases": final_phase_report,
        "required_action_count": len(actions),
        "runtime_schedule": contract_report.get("schedule"),
        "completion_contract_count": contract_report.get("completion_contract_count"),
        "dashboard_contract_count": contract_report.get("dashboard_contract_count"),
        "watch_contract_count": contract_report.get("watch_contract_count"),
        "all_action_contract_count": contract_report.get("all_action_contract_count"),
        "schedule_contract_count": contract_report.get("schedule_contract_count"),
        "final_install_proof_blockers": contract_report.get("final_install_proof_blockers"),
        "final_install_deferred_checks": contract_report.get("final_install_deferred_checks"),
        "field_proof_requirements": contract_report.get("field_proof_requirements"),
        "action_graph": contract_report.get("action_graph"),
        "skill_execution_plan": contract_report.get("skill_execution_plan"),
        "drive_dispatch_plan": contract_report.get("drive_dispatch_plan"),
        "work_order": contract_report.get("work_order"),
    }


def verify_archived_watch_artifacts(
    manifest: dict[str, Any],
    manifest_dir: Path,
    failures: list[str],
    checks: dict[str, Any],
) -> None:
    pipeline_path = resolve_path(
        dict_value(manifest.get("pipeline_manifest_archive")).get("path"),
        manifest_dir,
    )
    pipeline = (
        read_json(pipeline_path, failures, "pipeline_manifest_archive_for_watch_artifacts")
        if pipeline_path
        else None
    )
    pipeline_watches = [
        dict_value(watch)
        for watch in list_value(dict_value(pipeline).get("watches"))
        if isinstance(watch, dict)
    ]

    missing_summaries: list[str] = []
    missing_feedback_packets: list[str] = []
    summary_results: dict[str, Any] = {}
    feedback_results: dict[str, Any] = {}
    summaries: dict[str, dict[str, Any]] = {}
    feedback_packets: dict[str, dict[str, Any]] = {}
    for index, watch in enumerate(pipeline_watches):
        label = clean_string(watch.get("label")) or str(index)
        expected_family = clean_string(watch.get("family"))
        summary_key = f"watch.{label}.summary_json"
        feedback_key = f"watch.{label}.feedback_json"

        summary_path = pipeline_archive_file_path(manifest, manifest_dir, summary_key)
        if summary_path is None:
            missing_summaries.append(summary_key)
        else:
            summary = read_json(summary_path, failures, summary_key)
            summary_results[label] = archived_summary_contract(
                label,
                summary_path,
                summary,
                expected_family,
            )
            if isinstance(summary, dict):
                summaries[label] = summary

        feedback_path = pipeline_archive_file_path(manifest, manifest_dir, feedback_key)
        if feedback_path is None:
            missing_feedback_packets.append(feedback_key)
        else:
            feedback = read_json(feedback_path, failures, feedback_key)
            feedback_results[label] = feedback_packet_contract(feedback, expected_family)
            if isinstance(feedback, dict):
                feedback_packets[label] = feedback

    summary_failures = {
        label: value
        for label, value in summary_results.items()
        if not bool(dict_value(value).get("ok"))
    }
    feedback_failures = {
        label: value
        for label, value in feedback_results.items()
        if not bool(dict_value(value).get("ok"))
    }
    missing_consistency_pairs: list[str] = []
    consistency_results: dict[str, Any] = {}
    for index, watch in enumerate(pipeline_watches):
        label = clean_string(watch.get("label")) or str(index)
        summary = summaries.get(label)
        feedback = feedback_packets.get(label)
        if summary is None or feedback is None:
            missing_consistency_pairs.append(label)
            continue
        consistency_results[label] = summary_feedback_consistency(summary, feedback)
    consistency_failures = {
        label: value
        for label, value in consistency_results.items()
        if not bool(dict_value(value).get("ok"))
    }
    summary_contract = {
        "ok": bool(pipeline_watches) and not missing_summaries and not summary_failures,
        "watch_count": len(pipeline_watches),
        "missing": missing_summaries,
        "failures": summary_failures,
        "watches": summary_results,
    }
    feedback_contract = {
        "ok": bool(pipeline_watches) and not missing_feedback_packets and not feedback_failures,
        "watch_count": len(pipeline_watches),
        "missing": missing_feedback_packets,
        "failures": feedback_failures,
        "watches": feedback_results,
    }
    consistency_contract = {
        "ok": bool(pipeline_watches)
        and not missing_consistency_pairs
        and not consistency_failures,
        "watch_count": len(pipeline_watches),
        "missing_pairs": missing_consistency_pairs,
        "failures": consistency_failures,
        "watches": consistency_results,
    }
    checks["archived_per_watch_summary_contract"] = summary_contract
    check(
        checks,
        failures,
        "archived_per_watch_summary_contract_valid",
        summary_contract["ok"],
        with_detail(
            "archived per-watch summaries must preserve Agent executor readiness semantics",
            contract_failure_detail(summary_contract),
        ),
    )
    checks["archived_per_watch_feedback_packet_contract"] = feedback_contract
    check(
        checks,
        failures,
        "archived_per_watch_feedback_packet_contract_valid",
        feedback_contract["ok"],
        with_detail(
            "archived per-watch feedback packets must preserve Agent handoff semantics",
            contract_failure_detail(feedback_contract),
        ),
    )
    checks["archived_per_watch_summary_feedback_consistency"] = consistency_contract
    check(
        checks,
        failures,
        "archived_per_watch_summary_feedback_consistency_valid",
        consistency_contract["ok"],
        with_detail(
            "archived per-watch summaries and feedback packets must agree on Agent evidence metrics",
            contract_failure_detail(consistency_contract),
        ),
    )


def archived_summary_contract(
    label: str,
    summary_path: Path,
    summary: Any,
    expected_family: str | None,
) -> dict[str, Any]:
    if not isinstance(summary, dict):
        return {
            "ok": False,
            "path": str(summary_path),
            "expected_family": expected_family,
            "family": None,
            "issues": ["invalid_summary_json"],
        }
    report = multi_watch_readiness.build_watch_report(label, summary_path, summary)
    required_pass_checks = {
        "mic_always_on",
        "battery_16h_profile",
        "drive_manifest_integrity",
        "drive_background_image",
        "live_heart_rate",
        "agent_executor_contract",
        "watchface_decision_trace_contract",
        "agent_update_bundle",
        "priority_feedback_learning",
    }
    if expected_family == "samsung_watch5_pro":
        required_pass_checks.add("hrv_to_ability")

    issues: list[str] = []
    if expected_family is not None and report.get("family") != expected_family:
        issues.append(f"family_mismatch:{report.get('family')}!={expected_family}")
    check_statuses: dict[str, str] = {}
    for check_value in list_value(report.get("checks")):
        check_record = dict_value(check_value)
        name = clean_string(check_record.get("name")) or "unknown"
        status = clean_string(check_record.get("status")) or "missing"
        check_statuses[name] = status
        if status == "fail" or (name in required_pass_checks and status != "pass"):
            issues.append(f"{name}:{status}")

    missing_required_checks = sorted(required_pass_checks - set(check_statuses))
    issues.extend(f"{name}:missing" for name in missing_required_checks)
    return {
        "ok": not issues,
        "path": str(summary_path),
        "expected_family": expected_family,
        "family": report.get("family"),
        "ready": bool(report.get("ready")),
        "issues": issues,
        "check_statuses": check_statuses,
    }


def feedback_packet_contract(packet: Any, expected_family: str | None) -> dict[str, Any]:
    value = dict_value(packet)
    readiness = dict_value(value.get("readiness"))
    executor = dict_value(value.get("executor_contract"))
    runtime = dict_value(executor.get("runtime_contract_evidence"))
    capabilities = dict_value(value.get("capabilities"))
    mic = dict_value(capabilities.get("microphone"))
    hrv = dict_value(capabilities.get("hrv"))
    drive = dict_value(capabilities.get("drive"))
    movement = dict_value(capabilities.get("movement"))
    background = dict_value(capabilities.get("background_images"))
    battery = dict_value(value.get("battery"))
    feedback_loop = dict_value(value.get("feedback_loop"))
    issues: list[str] = []

    if value.get("schema_version") != 1:
        issues.append("schema_version")
    if value.get("role") != "agent_watch_executor_feedback_packet":
        issues.append("role")
    if value.get("target") != "agent":
        issues.append("target")
    if value.get("decision_authority") != "Agent":
        issues.append("decision_authority")
    if value.get("watch_executor_role") != multi_watch_readiness.EXPECTED_AGENT_FACE_EXECUTOR_BOUNDARY:
        issues.append("watch_executor_role")

    if readiness.get("all_day_ready") is not True:
        issues.append("readiness.all_day_ready")
    if list_value(readiness.get("blockers")):
        issues.append("readiness.blockers")
    if expected_family == "samsung_watch5_pro" and readiness.get("watch5_hrv_ready") is not True:
        issues.append("readiness.watch5_hrv_ready")

    if executor.get("agent_is_boss") is not True:
        issues.append("executor_contract.agent_is_boss")
    if executor.get("watch_is_employee") is not True:
        issues.append("executor_contract.watch_is_employee")
    for field in (
        "boss_rows",
        "employee_rows",
        "boss_employee_relationship_rows",
        "allowed_autonomy_complete_rows",
        "never_allowed_complete_rows",
        "must_report_overlay_rows",
    ):
        if not positive_int(runtime.get(field)):
            issues.append(f"executor_contract.runtime_contract_evidence.{field}")

    if (
        mic.get("status") != "proven"
        or not positive_int(mic.get("rows"))
        or mic.get("healthy") is not True
    ):
        issues.append("capabilities.microphone")
    if drive.get("status") != "connected" or not dict_value(drive.get("account_emails")):
        issues.append("capabilities.drive")
    if dict_value(drive.get("errors")):
        issues.append("capabilities.drive.errors")
    if not positive_int(drive.get("manifest_rows")):
        issues.append("capabilities.drive.manifest_rows")
    if background.get("status") not in VERIFIED_BACKGROUND_IMAGE_STATUSES:
        issues.append("capabilities.background_images")
    if clean_string(movement.get("status")) in (None, "missing"):
        issues.append("capabilities.movement")
    if expected_family == "samsung_watch5_pro":
        if hrv.get("status") != "proven":
            issues.append("capabilities.hrv.status")
        if not positive_int(hrv.get("accepted_rmssd_windows")):
            issues.append("capabilities.hrv.accepted_rmssd_windows")
        if not positive_int(hrv.get("samsung_ibi_packets")):
            issues.append("capabilities.hrv.samsung_ibi_packets")

    if battery.get("meets_16h_target") is not True:
        issues.append("battery.meets_16h_target")
    projected_runtime = number_value(battery.get("projected_runtime_hours"))
    if projected_runtime is None or projected_runtime < 16.0:
        issues.append("battery.projected_runtime_hours")
    if number_value(battery.get("target_runtime_hours")) is None:
        issues.append("battery.target_runtime_hours")
    if number_value(battery.get("observed_drain_percent_per_hour")) is None:
        issues.append("battery.observed_drain_percent_per_hour")

    for field in (
        "executor_rows",
        "update_bundle_rows",
        "update_bundle_standing_directive_rows",
        "watchface_decision_trace_rows",
        "watchface_decision_trace_authority_rows",
        "priority_feedback_events",
        "priority_feedback_keys",
    ):
        if not positive_int(feedback_loop.get(field)):
            issues.append(f"feedback_loop.{field}")
    if not dict_value(feedback_loop.get("update_bundle_standing_directive_required_signals")):
        issues.append("feedback_loop.update_bundle_standing_directive_required_signals")
    if not dict_value(feedback_loop.get("update_bundle_standing_directive_feedback_keys")):
        issues.append("feedback_loop.update_bundle_standing_directive_feedback_keys")
    if not dict_value(feedback_loop.get("watchface_decision_trace_surfaces")):
        issues.append("feedback_loop.watchface_decision_trace_surfaces")
    skill_inputs = agent_feedback_packet.validate_agent_skill_inputs(
        dict_value(value.get("agent_skill_inputs"))
    )
    if not skill_inputs["ok"]:
        issues.append("agent_skill_inputs")
    if not list_value(value.get("recommended_actions")):
        issues.append("recommended_actions")

    return {
        "ok": not issues,
        "expected_family": expected_family,
        "issues": issues,
        "readiness_status": readiness.get("status"),
        "mic_status": mic.get("status"),
        "hrv_status": hrv.get("status"),
        "drive_status": drive.get("status"),
        "background_status": background.get("status"),
        "movement_status": movement.get("status"),
        "agent_skill_inputs": skill_inputs,
    }


def summary_feedback_consistency(
    summary: dict[str, Any],
    packet: dict[str, Any],
) -> dict[str, Any]:
    capabilities = dict_value(packet.get("capabilities"))
    packet_mic = dict_value(capabilities.get("microphone"))
    packet_hrv = dict_value(capabilities.get("hrv"))
    packet_drive = dict_value(capabilities.get("drive"))
    packet_movement = dict_value(capabilities.get("movement"))
    packet_background = dict_value(capabilities.get("background_images"))
    packet_battery = dict_value(packet.get("battery"))
    packet_loop = dict_value(packet.get("feedback_loop"))

    mic = dict_value(summary.get("mic"))
    hrv = dict_value(summary.get("hrv"))
    samsung = dict_value(summary.get("samsung"))
    drive = dict_value(summary.get("drive"))
    movement = dict_value(summary.get("movement"))
    battery = dict_value(summary.get("battery"))
    executor = dict_value(summary.get("agent_executor"))
    update = dict_value(summary.get("agent_update_bundle"))
    trace = dict_value(summary.get("watchface_decision_trace"))
    priority = dict_value(summary.get("priority_feedback"))

    comparisons = [
        ("mic.rows", mic.get("rows"), packet_mic.get("rows")),
        ("mic.healthy", mic.get("healthy"), packet_mic.get("healthy")),
        (
            "battery.observed_drain_percent_per_hour",
            battery.get("observed_drain_percent_per_hour"),
            packet_battery.get("observed_drain_percent_per_hour"),
        ),
        (
            "battery.projected_runtime_hours",
            battery.get("projected_runtime_hours"),
            packet_battery.get("projected_runtime_hours"),
        ),
        (
            "battery.target_runtime_hours",
            battery.get("target_runtime_hours"),
            packet_battery.get("target_runtime_hours"),
        ),
        (
            "battery.meets_16h_target",
            battery.get("meets_16h_target"),
            packet_battery.get("meets_16h_target"),
        ),
        ("drive.manifest_rows", drive.get("manifest_rows"), packet_drive.get("manifest_rows")),
        (
            "hrv.accepted_rmssd_windows",
            hrv.get("accepted_rows"),
            packet_hrv.get("accepted_rmssd_windows"),
        ),
        (
            "hrv.samsung_ibi_packets",
            samsung.get("heart_rate_continuous_ibi_packet_rows"),
            packet_hrv.get("samsung_ibi_packets"),
        ),
        (
            "movement.observed_rate_rows",
            movement.get("observed_rate_rows"),
            packet_movement.get("observed_rate_rows"),
        ),
        (
            "movement.motion_summary_rows",
            movement.get("motion_summary_rows"),
            packet_movement.get("motion_summary_rows"),
        ),
        (
            "movement.explicit_biking_rows",
            movement.get("explicit_biking_rows"),
            packet_movement.get("explicit_biking_rows"),
        ),
        (
            "feedback_loop.executor_rows",
            executor.get("rows"),
            packet_loop.get("executor_rows"),
        ),
        (
            "feedback_loop.update_bundle_rows",
            update.get("rows"),
            packet_loop.get("update_bundle_rows"),
        ),
        (
            "feedback_loop.watchface_decision_trace_rows",
            trace.get("rows"),
            packet_loop.get("watchface_decision_trace_rows"),
        ),
        (
            "feedback_loop.watchface_decision_trace_authority_rows",
            trace.get("authority_true"),
            packet_loop.get("watchface_decision_trace_authority_rows"),
        ),
        (
            "feedback_loop.priority_feedback_events",
            priority.get("events"),
            packet_loop.get("priority_feedback_events"),
        ),
        (
            "feedback_loop.priority_feedback_keys",
            priority.get("keys"),
            packet_loop.get("priority_feedback_keys"),
        ),
    ]

    issues = [
        field
        for field, summary_value, packet_value in comparisons
        if not same_scalar(summary_value, packet_value)
    ]
    expected_background_status = expected_background_image_status(drive)
    if packet_background.get("status") != expected_background_status:
        issues.append("capabilities.background_images.status")
    if dict_value(packet.get("agent_skill_inputs")) != agent_feedback_packet.agent_skill_inputs(
        summary
    ):
        issues.append("agent_skill_inputs")
    return {
        "ok": not issues,
        "issues": issues,
        "background_status": packet_background.get("status"),
        "expected_background_status": expected_background_status,
    }


def expected_background_image_status(drive: dict[str, Any]) -> str:
    manifest_background_rows = counter_sum(
        dict_value(drive.get("manifest_kinds")),
        AGENT_FACE_BACKGROUND_KIND_KEYS,
    )
    download_rows = counter_sum(
        dict_value(drive.get("operations")),
        AGENT_FACE_BACKGROUND_DOWNLOAD_OPERATIONS,
    ) + counter_sum(
        dict_value(drive.get("manifest_operations")),
        AGENT_FACE_BACKGROUND_DOWNLOAD_OPERATIONS,
    )
    background_status = dict_value(drive.get("background_status"))
    verified_status_rows = 1 if bool(background_status.get("verified")) else 0
    status_rows = positive_int_value(background_status.get("status_rows")) or 0
    if manifest_background_rows > 0:
        return "manifest_verified"
    if verified_status_rows > 0:
        return "runtime_verified"
    if download_rows > 0:
        return "download_seen"
    if status_rows > 0:
        return "status_seen"
    return "missing"


def matrix_watchface_trace_contract(matrix: Any) -> dict[str, Any]:
    watches = list_value(dict_value(matrix).get("watches"))
    missing = []
    failing: dict[str, Any] = {}
    for index, watch_value in enumerate(watches):
        watch = dict_value(watch_value)
        label = str(watch.get("label") or f"watch_{index}")
        trace_check = named_check(list_value(watch.get("checks")), "watchface_decision_trace_contract")
        if not trace_check:
            missing.append(label)
            continue
        evidence = dict_value(trace_check.get("evidence"))
        if trace_check.get("status") != "pass" or evidence.get("contract_ready") is not True:
            failing[label] = {
                "status": trace_check.get("status"),
                "contract_ready": evidence.get("contract_ready"),
                "contract_issues": list_value(evidence.get("contract_issues")),
            }
    return {
        "ok": bool(watches) and not missing and not failing,
        "watch_count": len(watches),
        "missing_watch_checks": missing,
        "failing_watch_checks": failing,
    }


def dashboard_watchface_trace_contract(dashboard: Any) -> dict[str, Any]:
    dashboard_value = dict_value(dashboard)
    item_2 = dashboard_item(dashboard_value, "item_2_feedback_dashboard")
    watches = list_value(dashboard_value.get("watches"))
    failing: dict[str, Any] = {}
    for index, watch_value in enumerate(watches):
        watch = dict_value(watch_value)
        label = str(watch.get("label") or f"watch_{index}")
        feedback = dict_value(watch.get("feedback"))
        issues = list_value(feedback.get("watchface_decision_trace_contract_issues"))
        fresh_rows = positive_int_value(
            feedback.get("watchface_decision_trace_fresh_drive_backed_payload_rows")
        ) or 0
        if feedback.get("watchface_decision_trace_contract_ready") is not True or issues or fresh_rows <= 0:
            failing[label] = {
                "contract_ready": feedback.get("watchface_decision_trace_contract_ready"),
                "contract_issues": issues,
                "fresh_drive_backed_payload_rows": fresh_rows,
            }
    item_issues = dict_value(dict_value(item_2).get("evidence")).get(
        "watchface_decision_trace_contract_issues"
    )
    return {
        "ok": (
            bool(watches)
            and dict_value(item_2).get("status") == "pass"
            and not dict_value(item_issues)
            and not failing
        ),
        "watch_count": len(watches),
        "item_2_status": dict_value(item_2).get("status"),
        "item_2_contract_issues": dict_value(item_issues),
        "failing_watches": failing,
    }


def named_check(checks: list[Any], name: str) -> dict[str, Any]:
    for check_value in checks:
        check = dict_value(check_value)
        if check.get("name") == name:
            return check
    return {}


def dashboard_item(dashboard: dict[str, Any], identifier: str) -> dict[str, Any]:
    for item_value in list_value(dashboard.get("item_reports")):
        item = dict_value(item_value)
        if item.get("id") == identifier:
            return item
    return {}


def artifact_family_contract(artifact: Any, required: set[str]) -> dict[str, Any]:
    watches = list_value(dict_value(artifact).get("watches"))
    family_counts: dict[str, int] = {}
    missing_label = []
    for index, watch_value in enumerate(watches):
        watch = dict_value(watch_value)
        family = clean_string(watch.get("family"))
        label = clean_string(watch.get("label"))
        if family is None:
            missing_label.append(label or f"watch_{index}")
            continue
        family_counts[family] = family_counts.get(family, 0) + 1
    missing_required = sorted(required - set(family_counts))
    return {
        "ok": bool(watches) and not missing_label and not missing_required,
        "watch_count": len(watches),
        "family_counts": family_counts,
        "missing_family_rows": missing_label,
        "missing_required_families": missing_required,
    }


def final_install_required_family_contract(devices: list[dict[str, Any]], required: set[str]) -> dict[str, Any]:
    family_counts: dict[str, int] = {}
    missing_family = []
    watch5_hrv_failures = []
    for index, device in enumerate(devices):
        label = clean_string(device.get("label")) or f"device_{index}"
        family = clean_string(device.get("family"))
        if family is None:
            missing_family.append(label)
            continue
        family_counts[family] = family_counts.get(family, 0) + 1
        if family == "samsung_watch5_pro" and not bool(device.get("hrv_verified")):
            watch5_hrv_failures.append(label)
    missing_required = sorted(required - set(family_counts))
    return {
        "ok": bool(devices) and not missing_family and not missing_required and not watch5_hrv_failures,
        "device_count": len(devices),
        "family_counts": family_counts,
        "missing_family_devices": missing_family,
        "missing_required_families": missing_required,
        "watch5_hrv_failures": watch5_hrv_failures,
    }


def read_pipeline_artifact_json(
    manifest: dict[str, Any],
    manifest_dir: Path,
    key: str,
    failures: list[str],
) -> Any:
    path = pipeline_archive_file_path(manifest, manifest_dir, key)
    return read_json(path, failures, key) if path else None


def pipeline_archive_file_path(
    manifest: dict[str, Any],
    manifest_dir: Path,
    key: str,
) -> Path | None:
    records = {
        str(item.get("key")): item
        for item in list_value(dict_value(manifest.get("pipeline_artifact_archive")).get("files"))
        if isinstance(item, dict)
    }
    record = dict_value(records.get(key))
    return resolve_path(record.get("path"), manifest_dir)


def verify_command_evidence(
    manifest: dict[str, Any],
    manifest_dir: Path,
    failures: list[str],
    checks: dict[str, Any],
) -> None:
    path = resolve_path(dict_value(manifest.get("command_evidence")).get("path"), manifest_dir)
    command = read_json(path, failures, "command_evidence") if path else None
    validation = (
        agent_command_evidence.validate_evidence(command, require_final_gate=True)
        if isinstance(command, dict)
        else {"valid": False}
    )
    checks["command_evidence_validation"] = validation
    check(
        checks,
        failures,
        "command_evidence_replay",
        bool(validation.get("valid")),
        "archived command evidence must pass canonical final-local-gate validation",
    )


def verify_final_install_evidence(
    manifest: dict[str, Any],
    manifest_dir: Path,
    pipeline_manifest_sha: str | None,
    failures: list[str],
    checks: dict[str, Any],
) -> None:
    path = resolve_path(dict_value(manifest.get("final_install_evidence")).get("path"), manifest_dir)
    install = read_json(path, failures, "final_install_evidence") if path else None
    if not isinstance(install, dict):
        check(checks, failures, "final_install_replay", False, "final install evidence is missing")
        return
    root_sha = clean_string(install.get("pipeline_manifest_sha256"))
    devices = [item for item in list_value(install.get("devices")) if isinstance(item, dict)]
    final_install_family_contract = final_install_required_family_contract(
        devices,
        required={"pixel_watch", "samsung_watch5_pro"},
    )
    check(
        checks,
        failures,
        "final_install_identity",
        install.get("schema_version") == 1
        and install.get("role") == "clawhark_final_install_evidence"
        and root_sha == pipeline_manifest_sha,
        "final install evidence must pin the same accepted pipeline manifest",
    )
    pipeline_archive_path = resolve_path(
        dict_value(manifest.get("pipeline_manifest_archive")).get("path"),
        manifest_dir,
    )
    pipeline_matrix_path = pipeline_archive_file_path(
        manifest,
        manifest_dir,
        "artifacts.multi_watch_readiness_json",
    )
    replay_install = replay_install_evidence_for_archive(
        install,
        pipeline_archive_path,
        pipeline_matrix_path,
    )
    validation = agent_final_install_evidence.validate_evidence(
        replay_install,
        expected_manifest=pipeline_archive_path,
    )
    checks["final_install_validation"] = validation
    check(
        checks,
        failures,
        "final_install_strict_replay",
        bool(validation.get("valid")),
        with_detail(
            "archived final install evidence must pass strict final-install validation against the archived pipeline manifest",
            {
                "failed_device_checks": dict_value(validation.get("failed_device_checks")),
                "component_failed_device_checks": dict_value(
                    validation.get("component_failed_device_checks")
                ),
                "component_root_failures": list_value(
                    validation.get("component_root_failures")
                ),
            },
        ),
    )
    verify_adb_bundle_source_archives(install, manifest, manifest_dir, failures, checks)
    checks["final_install_required_family_contract"] = final_install_family_contract
    check(
        checks,
        failures,
        "final_install_required_family_contract_valid",
        final_install_family_contract["ok"],
        with_detail(
            "final install evidence must include Pixel and Watch5 device proof, with Watch5 HRV verified",
            final_install_family_contract,
        ),
    )
    device_failures = []
    control_model_details = []
    for index, device in enumerate(devices):
        label = clean_string(device.get("label")) or str(index)
        device_sha = clean_string(device.get("post_install_pipeline_manifest_sha256"))
        adb_probe = dict_value(device.get("adb_probe"))
        role = clean_string(adb_probe.get("watch_executor_role"))
        expected = EXECUTOR_ROLE_DECISION_CONTRACT.get(role or "")
        coherent_execution = (
            expected is not None
            and adb_probe.get("agent_execution_outcome") == expected[0]
            and adb_probe.get("agent_execution_owner") == expected[1]
            and clean_string(adb_probe.get("agent_execution_reason")) is not None
            and clean_string(adb_probe.get("agent_executed_mode")) is not None
            and (
                bool(adb_probe.get("agent_execution_evidence_present"))
                or positive_int(adb_probe.get("agent_execution_evidence_count"))
            )
            and agent_final_install_evidence.watchface_decision_trace_verified(adb_probe)
        )
        drive_payload_details_verified = (
            agent_final_install_evidence.adb_drive_payload_probe_details_verified(adb_probe)
        )
        watchface_plan_details_verified = (
            agent_final_install_evidence.adb_watchface_plan_probe_details_verified(adb_probe)
        )
        control_model_details.append(
            {
                "label": label,
                "pipeline_manifest_sha256_matches": device_sha == pipeline_manifest_sha,
                "device_agent_executor_contract_verified": bool(
                    device.get("agent_executor_contract_verified")
                ),
                "device_watchface_decision_trace_verified": bool(
                    device.get("watchface_decision_trace_verified")
                ),
                "device_agent_drive_payload_verified": bool(
                    device.get("agent_drive_payload_verified")
                ),
                "adb_agent_executor_contract_verified": bool(
                    adb_probe.get("agent_executor_contract_verified")
                ),
                "adb_watchface_decision_trace_verified": bool(
                    adb_probe.get("watchface_decision_trace_verified")
                ),
                "adb_drive_payload_details_verified": drive_payload_details_verified,
                "adb_watchface_plan_details_verified": watchface_plan_details_verified,
                "coherent_execution": coherent_execution,
            }
        )
        ok = (
            device_sha == pipeline_manifest_sha
            and bool(device.get("agent_executor_contract_verified"))
            and bool(device.get("watchface_decision_trace_verified"))
            and bool(device.get("agent_drive_payload_verified"))
            and bool(device.get("agent_watchface_plan_verified"))
            and bool(adb_probe.get("agent_executor_contract_verified"))
            and bool(adb_probe.get("watchface_decision_trace_verified"))
            and drive_payload_details_verified
            and watchface_plan_details_verified
            and coherent_execution
        )
        if not ok:
            device_failures.append(label)
    checks["final_install_agent_control_model_details"] = control_model_details
    check(
        checks,
        failures,
        "final_install_agent_control_model",
        bool(devices) and not device_failures,
        "final install evidence must prove Agent authority, watchface decision trace, and coherent watch executor "
        f"execution for every device; failed: {', '.join(device_failures)}",
    )


def verify_adb_bundle_source_archives(
    install: dict[str, Any],
    manifest: dict[str, Any],
    manifest_dir: Path,
    failures: list[str],
    checks: dict[str, Any],
) -> None:
    input_files = {
        str(item.get("key")): item
        for item in list_value(dict_value(manifest.get("acceptance_input_archive")).get("files"))
        if isinstance(item, dict)
    }
    bundle_devices: dict[str, Any] = {}
    missing: dict[str, list[str]] = {}
    for device in list_value(install.get("devices")):
        if not isinstance(device, dict):
            continue
        probe = dict_value(device.get("adb_probe"))
        if probe.get("adb_probe_source_kind") != "adb_bundle":
            continue
        label = clean_archive_label(clean_string(device.get("label")) or clean_string(device.get("family")) or "device")
        bundle_devices[label] = {
            "manifest_sha256": clean_string(probe.get("adb_bundle_manifest_sha256")),
            "bundle_dir": clean_string(probe.get("adb_bundle_dir")),
        }
        issues = validate_adb_bundle_archive_content(
            label=label,
            key_prefix="adb_bundle",
            input_files=input_files,
            manifest_dir=manifest_dir,
            expected_manifest_sha=clean_string(probe.get("adb_bundle_manifest_sha256")),
            tap_watchface_required=bool(probe.get("watchface_tap_requested")),
        )
        if issues:
            missing[label] = issues
    checks["final_install_adb_bundle_source_archives"] = {
        "bundle_device_count": len(bundle_devices),
        "bundle_devices": bundle_devices,
        "missing": missing,
    }
    check(
        checks,
        failures,
        "final_install_adb_bundle_source_archives_valid",
        not missing,
        with_detail(
            "bundle-backed final install evidence must archive source ADB bundle files with matching manifest hash",
            {"bundle_devices": bundle_devices, "missing": missing},
        ),
    )


def clean_archive_label(value: str) -> str:
    cleaned = "".join(char if char.isalnum() or char in "-_." else "_" for char in value.strip())
    return cleaned or "device"


def verify_live_test_evidence(
    manifest: dict[str, Any],
    manifest_dir: Path,
    failures: list[str],
    checks: dict[str, Any],
) -> None:
    live_record = dict_value(manifest.get("live_test_evidence"))
    live_paths = live_test_paths_from_manifest(manifest, manifest_dir)
    artifact_paths = live_test_artifact_paths_from_manifest(manifest, manifest_dir)
    if not live_paths and not artifact_paths:
        if not bool(manifest.get("live_test_evidence_required")):
            return
        manifest_validation = dict_value(live_record.get("validation"))
        checks["live_test_evidence"] = manifest_validation
        check(
            checks,
            failures,
            "live_test_evidence_required_missing_blocks_completion",
            manifest.get("live_test_evidence_valid") is False
            and bool(manifest_validation)
            and not bool(manifest_validation.get("valid"))
            and bool(string_list(manifest_validation.get("missing_required_families"))),
            "required live-test evidence must block completion when Pixel/Galaxy artifacts are missing",
        )
        return
    if not live_paths:
        live_paths = artifact_paths
    path_match = (
        not artifact_paths
        or sorted(str(path.resolve()) for path in live_paths)
        == sorted(str(path.resolve()) for path in artifact_paths)
    )
    check(
        checks,
        failures,
        "live_test_artifact_path_matches_manifest",
        path_match,
        "live-test artifact paths must match manifest live_test_evidence paths",
    )
    item_reports = []
    live_items = []
    for index, live_path in enumerate(live_paths):
        live_json = read_json(live_path, failures, f"live_test_evidence[{index}]")
        validation = validate_live_test_report(dict_value(live_json))
        item_reports.append({"path": str(live_path), "validation": validation})
        live_items.append({"path": str(live_path), "report": dict_value(live_json), "validation": validation})
    aggregate = aggregate_live_test_reports(
        item_reports,
        required_families=string_list(manifest.get("required_families")),
    )
    manifest_validation = dict_value(live_record.get("validation"))
    checks["live_test_evidence"] = aggregate
    check(
        checks,
        failures,
        "live_test_evidence_shape",
        bool(aggregate.get("shape_valid")),
        "live-test evidence must be a replayable agent_galaxy_live_test JSON artifact",
    )
    check(
        checks,
        failures,
        "live_test_evidence_valid_matches_manifest",
        manifest.get("live_test_evidence_valid") == bool(aggregate.get("valid")),
        "live_test_evidence_valid must match the archived live-test result",
    )
    check(
        checks,
        failures,
        "live_test_validation_summary_matches_manifest",
        live_validation_summary_matches(manifest_validation, aggregate),
        "manifest live-test validation summary must match the archived live-test result",
    )
    input_files = {
        str(item.get("key")): item
        for item in list_value(dict_value(manifest.get("acceptance_input_archive")).get("files"))
        if isinstance(item, dict)
    }
    archived_paths = [
        path
        for record in input_files.values()
        if str(record.get("key", "")).startswith("live_test_evidence_json")
        for path in [resolve_path(dict_value(record).get("path"), manifest_dir)]
        if path is not None
    ]
    live_bundle_archive = validate_live_test_adb_bundle_archive(live_items, input_files, manifest_dir)
    checks["live_test_adb_bundle_archive_details"] = live_bundle_archive
    check(
        checks,
        failures,
        "live_test_adb_bundle_archive",
        bool(live_bundle_archive.get("valid")),
        with_detail(
            "acceptance input archive must preserve source live-test ADB bundle files for valid live evidence",
            live_bundle_archive,
        ),
    )
    live_final_install_archive = validate_live_test_final_install_archive(
        live_items,
        input_files,
        manifest_dir,
    )
    checks["live_test_final_install_archive_details"] = live_final_install_archive
    check(
        checks,
        failures,
        "live_test_final_install_archive",
        bool(live_final_install_archive.get("valid")),
        with_detail(
            "acceptance input archive must preserve source live final-install evidence files for valid live evidence",
            live_final_install_archive,
        ),
    )
    check(
        checks,
        failures,
        "live_test_evidence_archived",
        bool(archived_paths)
        and sorted(str(path.resolve()) for path in archived_paths)
        == sorted(str(path.resolve()) for path in live_paths),
        "acceptance input archive must pin live-test evidence when provided",
    )


def validate_live_test_adb_bundle_archive(
    live_items: list[dict[str, Any]],
    input_files: dict[str, dict[str, Any]],
    manifest_dir: Path,
) -> dict[str, Any]:
    required_labels: list[str] = []
    missing: dict[str, list[str]] = {}
    for item in live_items:
        validation = dict_value(item.get("validation"))
        if not validation.get("valid"):
            continue
        report = dict_value(item.get("report"))
        label = clean_archive_label(
            clean_string(report.get("label"))
            or clean_string(report.get("family"))
            or Path(str(item.get("path") or "live_test")).stem
        )
        required_labels.append(label)
        issues: list[str] = []
        issues.extend(
            validate_adb_bundle_archive_content(
                label=label,
                key_prefix="live_adb_bundle",
                input_files=input_files,
                manifest_dir=manifest_dir,
                expected_manifest_sha=clean_string(report.get("adb_bundle_manifest_sha256")),
                tap_watchface_required=bool(report.get("tap_watchface_requested")),
                family=clean_string(report.get("family")),
                expected_summary_report=dict_value(report.get("adb_bundle_summary")),
            )
        )
        if issues:
            missing[label] = issues
    return {
        "valid": not missing,
        "required_count": len(required_labels),
        "required_labels": required_labels,
        "missing": missing,
    }


def validate_adb_bundle_archive_content(
    *,
    label: str,
    key_prefix: str,
    input_files: dict[str, dict[str, Any]],
    manifest_dir: Path,
    expected_manifest_sha: str | None,
    tap_watchface_required: bool,
    family: str | None = None,
    expected_summary_report: dict[str, Any] | None = None,
) -> list[str]:
    issues: list[str] = []
    manifest_key = f"{key_prefix}.{label}.adb_bundle_manifest.json"
    manifest_record = input_files.get(manifest_key)
    if expected_manifest_sha is None:
        issues.append("adb_bundle_manifest_sha256_missing")
    elif clean_string(dict_value(manifest_record).get("sha256")) != expected_manifest_sha:
        issues.append("adb_bundle_manifest_sha256_mismatch")
    manifest_json, manifest_issue = read_archived_json_payload(manifest_record, manifest_dir)
    if manifest_issue is not None:
        issues.append(f"adb_bundle_manifest.json:{manifest_issue}")
        manifest_json = None
    if manifest_json is not None:
        issues.extend(
            adb_bundle_manifest_content_issues(
                manifest_json,
                tap_watchface_required=tap_watchface_required,
            )
        )
        manifest_records = adb_bundle_manifest_records_by_path(manifest_json)
    else:
        manifest_records = {}
    checked_manifest_paths: set[str] = set()
    for suffix in ADB_BUNDLE_REQUIRED_ARCHIVE_SUFFIXES:
        key = f"{key_prefix}.{label}.{suffix}"
        archive_record = input_files.get(key)
        if archive_record is None:
            issues.append(f"missing:{suffix}")
            continue
        if suffix == "adb_bundle_manifest.json":
            continue
        manifest_file = manifest_records.get(suffix)
        if manifest_json is not None and manifest_file is None:
            issues.append(f"manifest_missing:{suffix}")
            continue
        checked_manifest_paths.add(suffix)
        issues.extend(adb_bundle_archive_record_integrity_issues(suffix, manifest_file, archive_record))
    if manifest_json is not None:
        for suffix, manifest_file in sorted(manifest_records.items()):
            if suffix == "adb_bundle_manifest.json" or suffix in checked_manifest_paths:
                continue
            key = f"{key_prefix}.{label}.{suffix}"
            archive_record = input_files.get(key)
            issues.extend(adb_bundle_archive_record_integrity_issues(suffix, manifest_file, archive_record))
    if manifest_json is not None:
        issues.extend(
            validate_adb_bundle_summary_archive(
                label=label,
                key_prefix=key_prefix,
                input_files=input_files,
                manifest_dir=manifest_dir,
                manifest=manifest_json,
                family=family,
                expected_summary_report=expected_summary_report,
            )
        )
    return issues


def adb_bundle_archive_record_integrity_issues(
    suffix: str,
    manifest_file: dict[str, Any] | None,
    archive_record: dict[str, Any] | None,
) -> list[str]:
    issues: list[str] = []
    if archive_record is None:
        issues.append(f"manifest_archived_file_missing:{suffix}")
        return issues
    manifest_bytes = positive_int_value(dict_value(manifest_file).get("bytes"))
    archive_bytes = positive_int_value(dict_value(archive_record).get("bytes"))
    if manifest_bytes is not None and archive_bytes is not None and manifest_bytes != archive_bytes:
        issues.append(f"manifest_bytes_mismatch:{suffix}")
    manifest_sha = clean_string(dict_value(manifest_file).get("sha256"))
    archive_sha = clean_string(dict_value(archive_record).get("sha256"))
    if not sha256_string_valid(manifest_sha):
        issues.append(f"manifest_sha256_missing:{suffix}")
    elif archive_sha != manifest_sha:
        issues.append(f"manifest_sha256_mismatch:{suffix}")
    return issues


def validate_adb_bundle_summary_archive(
    *,
    label: str,
    key_prefix: str,
    input_files: dict[str, dict[str, Any]],
    manifest_dir: Path,
    manifest: dict[str, Any] | None,
    family: str | None,
    expected_summary_report: dict[str, Any] | None,
) -> list[str]:
    issues: list[str] = []
    summary_path = clean_string(dict_value(dict_value(manifest).get("analysis")).get("summary_path"))
    if summary_path is None:
        issues.append("summary.json:analysis.summary_path_missing")
        return issues
    summary_record = input_files.get(f"{key_prefix}.{label}.{summary_path}")
    analysis = dict_value(dict_value(manifest).get("analysis"))
    summary_sha = clean_string(analysis.get("summary_sha256"))
    archive_sha = clean_string(dict_value(summary_record).get("sha256"))
    if not sha256_string_valid(summary_sha):
        issues.append(f"{summary_path}:analysis.summary_sha256_missing")
    elif archive_sha != summary_sha:
        issues.append(f"{summary_path}:analysis.summary_sha256_mismatch")
    summary_bytes = positive_int_value(analysis.get("summary_bytes"))
    archive_bytes = positive_int_value(dict_value(summary_record).get("bytes"))
    if summary_bytes is not None and archive_bytes is not None and summary_bytes != archive_bytes:
        issues.append(f"{summary_path}:analysis.summary_bytes_mismatch")
    summary_json, summary_issue = read_archived_json_payload(summary_record, manifest_dir)
    if summary_issue is not None:
        issues.append(f"{summary_path}:{summary_issue}")
        return issues
    if not expected_summary_report:
        return issues
    derived = agent_galaxy_live_test.galaxy_summary_report(
        dict_value(summary_json),
        family or clean_string(expected_summary_report.get("family")) or "unknown_watch",
    )
    for issue in live_test_bundle_summary_issues({"adb_bundle_summary": derived}):
        issues.append(f"{summary_path}:derived:{issue}")
    if not adb_bundle_summary_matches_report(derived, expected_summary_report):
        issues.append(f"{summary_path}:live_report_mismatch")
    return issues


def adb_bundle_summary_matches_report(
    derived: dict[str, Any],
    expected: dict[str, Any],
) -> bool:
    scalar_keys = (
        "summary_present",
        "family",
        "field_proof_valid",
        "field_proof_status",
        "field_proof_reported_status",
        "field_proof_requirement_count",
        "field_proof_expected_requirement_count",
        "smoke_valid",
        "final_soak_valid",
    )
    for key in scalar_keys:
        if derived.get(key) != expected.get(key):
            return False
    list_keys = (
        "field_proof_failing_requirement_ids",
        "field_proof_warning_requirement_ids",
        "field_proof_missing_requirement_ids",
        "field_proof_shape_issues",
        "missing_smoke_checks",
        "missing_final_soak_checks",
        "missing_perfection_proof",
    )
    for key in list_keys:
        if string_list(derived.get(key)) != string_list(expected.get(key)):
            return False
    return dict_value(derived.get("smoke_checks")) == dict_value(
        expected.get("smoke_checks")
    ) and dict_value(derived.get("final_soak_checks")) == dict_value(
        expected.get("final_soak_checks")
    )


def adb_bundle_manifest_content_issues(
    manifest: dict[str, Any],
    *,
    tap_watchface_required: bool,
) -> list[str]:
    issues: list[str] = []
    if clean_string(manifest.get("role")) != "clawhark_adb_bundle":
        issues.append("adb_bundle_manifest.json:role")
    if manifest.get("schema_version") != 1:
        issues.append("adb_bundle_manifest.json:schema_version")
    if manifest.get("package") != agent_final_install_evidence.APP_PACKAGE:
        issues.append("adb_bundle_manifest.json:package")
    if manifest.get("watchface_package") != agent_final_install_evidence.FACE_PACKAGE:
        issues.append("adb_bundle_manifest.json:watchface_package")
    validation = dict_value(manifest.get("validation"))
    if not validation:
        issues.append("adb_bundle_manifest.json:validation_missing")
    elif not bool(validation.get("valid")):
        issues.append("adb_bundle_manifest.json:validation.valid")
    if list_value(manifest.get("collection_errors")):
        issues.append("adb_bundle_manifest.json:collection_errors")
    analysis = dict_value(manifest.get("analysis"))
    if analysis and analysis.get("exit_code") != 0:
        issues.append("adb_bundle_manifest.json:analysis.exit_code")
    if tap_watchface_required:
        if not bool(manifest.get("tap_watchface_requested")):
            issues.append("adb_bundle_manifest.json:tap_watchface_requested")
        if not bool(manifest.get("tap_watchface_collected")):
            issues.append("adb_bundle_manifest.json:tap_watchface_collected")
    return issues


def adb_bundle_manifest_records_by_path(manifest: dict[str, Any]) -> dict[str, dict[str, Any]]:
    records: dict[str, dict[str, Any]] = {}
    for collection in (
        "status_files",
        "binary_status_files",
        "runtime_dumps",
        "health_jsonl_files",
        "synthetic_jsonl_files",
        "log_files",
    ):
        for item in list_value(manifest.get(collection)):
            if not isinstance(item, dict):
                continue
            bundle_path = clean_string(item.get("bundle_path"))
            if bundle_path is not None:
                records[bundle_path] = item
    return records


def validate_live_test_final_install_archive(
    live_items: list[dict[str, Any]],
    input_files: dict[str, dict[str, Any]],
    manifest_dir: Path,
) -> dict[str, Any]:
    required_labels: list[str] = []
    missing: dict[str, list[str]] = {}
    for item in live_items:
        validation = dict_value(item.get("validation"))
        if not validation.get("valid"):
            continue
        report = dict_value(item.get("report"))
        label = clean_archive_label(
            clean_string(report.get("label"))
            or clean_string(report.get("family"))
            or Path(str(item.get("path") or "live_test")).stem
        )
        required_labels.append(label)
        issues: list[str] = []
        expected = {
            "final_install_evidence.json": clean_string(report.get("final_install_evidence_sha256")),
            "final_install_stdout.json": clean_string(report.get("final_install_stdout_sha256")),
        }
        archived_payloads: dict[str, dict[str, Any]] = {}
        for file_name, expected_sha in expected.items():
            record = input_files.get(f"live_final_install.{label}.{file_name}")
            if expected_sha is None:
                issues.append(f"{file_name}:sha256_missing")
            elif clean_string(dict_value(record).get("sha256")) != expected_sha:
                issues.append(f"{file_name}:sha256_mismatch")
            payload, payload_issue = read_archived_json_payload(
                record,
                manifest_dir,
            )
            if payload_issue is not None:
                issues.append(f"{file_name}:{payload_issue}")
            elif payload is not None:
                archived_payloads[file_name] = payload
        report_label = clean_string(report.get("label")) or label
        report_family = clean_string(report.get("family"))
        evidence = archived_payloads.get("final_install_evidence.json")
        stdout = archived_payloads.get("final_install_stdout.json")
        if evidence is not None:
            issues.extend(
                live_final_install_evidence_issues(
                    evidence,
                    file_name="final_install_evidence.json",
                    label=report_label,
                    family=report_family,
                )
            )
        if stdout is not None:
            stdout_evidence = dict_value(stdout.get("evidence"))
            stdout_validation = dict_value(stdout.get("validation"))
            if not stdout_evidence:
                issues.append("final_install_stdout.json:evidence_missing")
            if not stdout_validation:
                issues.append("final_install_stdout.json:validation_missing")
            if stdout_validation and not bool(stdout_validation.get("valid")):
                issues.append("final_install_stdout.json:validation.valid")
            if stdout_validation and not bool(stdout_validation.get("component_valid")):
                issues.append("final_install_stdout.json:validation.component_valid")
            if stdout_evidence:
                issues.extend(
                    live_final_install_evidence_issues(
                        stdout_evidence,
                        file_name="final_install_stdout.json",
                        label=report_label,
                        family=report_family,
                    )
                )
            if evidence is not None and stdout_evidence and stdout_evidence != evidence:
                issues.append("final_install_stdout.json:evidence_mismatch")
        if issues:
            missing[label] = issues
    return {
        "valid": not missing,
        "required_count": len(required_labels),
        "required_labels": required_labels,
        "missing": missing,
    }


def read_archived_json_payload(
    record: dict[str, Any] | None,
    manifest_dir: Path,
) -> tuple[dict[str, Any] | None, str | None]:
    path = resolve_path(dict_value(record).get("path"), manifest_dir)
    if path is None:
        return None, "path_missing"
    if not path.is_file():
        return None, "file_missing"
    try:
        payload = json.loads(path.read_text())
    except (OSError, json.JSONDecodeError):
        return None, "json_unreadable"
    if not isinstance(payload, dict):
        return None, "json_object_missing"
    return payload, None


def live_final_install_evidence_issues(
    evidence: dict[str, Any],
    *,
    file_name: str,
    label: str,
    family: str | None,
) -> list[str]:
    issues: list[str] = []
    if evidence.get("schema_version") != 1:
        issues.append(f"{file_name}:schema_version")
    if clean_string(evidence.get("role")) != "clawhark_final_install_evidence":
        issues.append(f"{file_name}:role")
    if evidence.get("app_package") != agent_final_install_evidence.APP_PACKAGE:
        issues.append(f"{file_name}:app_package")
    if evidence.get("watchface_package") != agent_final_install_evidence.FACE_PACKAGE:
        issues.append(f"{file_name}:watchface_package")
    devices = [device for device in list_value(evidence.get("devices")) if isinstance(device, dict)]
    matching = [
        device for device in devices
        if clean_string(device.get("label")) == label
        and (family is None or clean_string(device.get("family")) == family)
    ]
    if not matching:
        issues.append(f"{file_name}:device_missing")
        return issues
    device = matching[0]
    for field in live_final_install_required_component_fields(family):
        if not bool(device.get(field)):
            issues.append(f"{file_name}:device.component_field:{field}")
    component_validation = agent_final_install_evidence.validate_evidence(evidence)
    if not bool(component_validation.get("component_valid")):
        issues.append(f"{file_name}:component_validation.component_valid")
        for failure in string_list(component_validation.get("component_root_failures")):
            issues.append(f"{file_name}:component_validation.root:{failure}")
        component_failures = dict_value(component_validation.get("component_failed_device_checks"))
        matched_label = clean_string(device.get("label")) or label
        for failure in string_list(component_failures.get(matched_label)):
            issues.append(f"{file_name}:component_validation.{matched_label}:{failure}")
    return issues


def live_final_install_required_component_fields(family: str | None) -> tuple[str, ...]:
    fields = list(agent_final_install_evidence.FINAL_INSTALL_FACT_CHECKS)
    if family == "samsung_watch5_pro":
        fields.append("hrv_verified")
    return tuple(fields)


def live_test_paths_from_manifest(manifest: dict[str, Any], manifest_dir: Path) -> list[Path]:
    live_record = dict_value(manifest.get("live_test_evidence"))
    values = string_list(live_record.get("paths"))
    if not values and clean_string(live_record.get("path")):
        values = [clean_string(live_record.get("path")) or ""]
    return [
        path for value in values for path in [resolve_path(value, manifest_dir)] if path is not None
    ]


def live_test_artifact_paths_from_manifest(manifest: dict[str, Any], manifest_dir: Path) -> list[Path]:
    artifacts = dict_value(manifest.get("artifacts"))
    values = string_list(artifacts.get("live_test_evidence_jsons"))
    if not values and clean_string(artifacts.get("live_test_evidence_json")):
        values = [clean_string(artifacts.get("live_test_evidence_json")) or ""]
    return [
        path for value in values for path in [resolve_path(value, manifest_dir)] if path is not None
    ]


def aggregate_live_test_reports(
    item_reports: list[dict[str, Any]],
    *,
    required_families: list[str],
) -> dict[str, Any]:
    validations = [dict_value(item.get("validation")) for item in item_reports]
    observed_families = sorted(
        {
            family
            for validation in validations
            for family in [clean_string(validation.get("family"))]
            if family
        }
    )
    missing_required_families = sorted(set(required_families) - set(observed_families))
    return {
        "valid": bool(validations)
        and all(bool(item.get("valid")) for item in validations)
        and not missing_required_families,
        "shape_valid": bool(validations)
        and all(bool(item.get("shape_valid")) for item in validations)
        and not missing_required_families,
        "reported_valid": bool(validations)
        and all(bool(item.get("reported_valid")) for item in validations),
        "count": len(validations),
        "valid_count": sum(1 for item in validations if item.get("valid")),
        "failed_count": sum(1 for item in validations if not item.get("valid")),
        "issues": [
            f"{clean_string(item.get('label')) or index}:{issue}"
            for index, item in enumerate(validations)
            for issue in string_list(item.get("issues"))
        ]
        + [f"missing_required_family:{family}" for family in missing_required_families],
        "labels": [item.get("label") for item in validations if item.get("label")],
        "families": observed_families,
        "required_families": required_families,
        "missing_required_families": missing_required_families,
        "blocking_conditions": [
            item.get("blocking_condition") for item in validations if item.get("blocking_condition")
        ],
        "recovery_actions": [
            item.get("recovery_action") for item in validations if item.get("recovery_action")
        ],
        "items": item_reports,
    }


def live_validation_summary_matches(
    manifest_validation: dict[str, Any],
    validation: dict[str, Any],
) -> bool:
    if not manifest_validation:
        return False
    base_match = (
        bool(manifest_validation.get("valid")) == bool(validation.get("valid"))
        and bool(manifest_validation.get("shape_valid")) == bool(validation.get("shape_valid"))
        and string_list(manifest_validation.get("issues")) == string_list(validation.get("issues"))
    )
    if not base_match:
        return False
    if manifest_validation.get("count") is not None or validation.get("count") is not None:
        return (
            positive_int_value(manifest_validation.get("count")) == positive_int_value(validation.get("count"))
            and positive_int_value(manifest_validation.get("valid_count"))
            == positive_int_value(validation.get("valid_count"))
            and positive_int_value(manifest_validation.get("failed_count"))
            == positive_int_value(validation.get("failed_count"))
            and string_list(manifest_validation.get("labels")) == string_list(validation.get("labels"))
            and string_list(manifest_validation.get("families")) == string_list(validation.get("families"))
            and string_list(manifest_validation.get("required_families"))
            == string_list(validation.get("required_families"))
            and string_list(manifest_validation.get("missing_required_families"))
            == string_list(validation.get("missing_required_families"))
            and string_list(manifest_validation.get("blocking_conditions"))
            == string_list(validation.get("blocking_conditions"))
            and string_list(manifest_validation.get("recovery_actions"))
            == string_list(validation.get("recovery_actions"))
        )
    return (
        clean_string(manifest_validation.get("label")) == clean_string(validation.get("label"))
        and clean_string(manifest_validation.get("family")) == clean_string(validation.get("family"))
        and clean_string(manifest_validation.get("blocking_condition"))
        == clean_string(validation.get("blocking_condition"))
        and clean_string(manifest_validation.get("recovery_action"))
        == clean_string(validation.get("recovery_action"))
    )


def verify_acceptance_next_runtime_evidence(
    manifest: dict[str, Any],
    manifest_dir: Path,
    failures: list[str],
    checks: dict[str, Any],
) -> None:
    artifacts = dict_value(manifest.get("artifacts"))
    record = dict_value(manifest.get("next_runtime_evidence"))
    path = resolve_path(
        record.get("path") or artifacts.get("acceptance_next_runtime_evidence_json"),
        manifest_dir,
    )
    plan = read_json(path, failures, "acceptance_next_runtime_evidence") if path else None
    if not isinstance(plan, dict):
        check(
            checks,
            failures,
            "acceptance_next_runtime_evidence_present",
            False,
            "acceptance next-runtime evidence JSON is missing",
        )
        return
    markdown_path = resolve_path(
        record.get("markdown_path") or artifacts.get("acceptance_next_runtime_evidence_markdown"),
        manifest_dir,
    )
    check(
        checks,
        failures,
        "acceptance_next_runtime_markdown_present",
        markdown_path is not None and markdown_path.is_file(),
        "acceptance next-runtime evidence Markdown is missing",
    )
    status = clean_string(plan.get("status")) or clean_string(plan.get("overall_status"))
    overall_status = clean_string(plan.get("overall_status"))
    actions = list_value(plan.get("required_actions"))
    blockers = string_list(plan.get("blockers"))
    source = dict_value(plan.get("source"))
    final_install_failures = dict_value(plan.get("final_install_failed_device_checks"))
    final_install_failed_scopes = string_list(plan.get("final_install_failed_scopes"))
    plan_action_count = positive_int_value(plan.get("required_action_count"))
    record_action_count = positive_int_value(record.get("required_action_count"))
    if record_action_count is None:
        record_action_count = positive_int_value(manifest.get("next_runtime_evidence_required_action_count"))
    record_status = clean_string(record.get("status")) or clean_string(
        manifest.get("next_runtime_evidence_status")
    )
    check(
        checks,
        failures,
        "acceptance_next_runtime_identity",
        plan.get("schema_version") == 1
        and plan.get("role") == "agent_acceptance_next_runtime_evidence_plan"
        and plan.get("decision_authority") == "Agent"
        and plan.get("watch_role") == "executor_only"
        and source.get("kind") == "acceptance_run",
        "acceptance next-runtime evidence must be a Agent acceptance evidence plan",
    )
    check(
        checks,
        failures,
        "acceptance_next_runtime_status_matches_manifest",
        record_status is not None and record_status == status,
        "acceptance next-runtime evidence status must match the acceptance manifest",
    )
    check(
        checks,
        failures,
        "acceptance_next_runtime_status_alias_consistent",
        status is not None and overall_status is not None and status == overall_status,
        "acceptance next-runtime evidence status and overall_status must match",
    )
    check(
        checks,
        failures,
        "acceptance_next_runtime_action_count_matches_manifest",
        record_action_count is not None and record_action_count == len(actions),
        "acceptance next-runtime evidence action count must match the acceptance manifest",
    )
    check(
        checks,
        failures,
        "acceptance_next_runtime_action_count_alias_consistent",
        plan_action_count is not None and plan_action_count == len(actions),
        "acceptance next-runtime evidence required_action_count must match required_actions",
    )
    check(
        checks,
        failures,
        "acceptance_next_runtime_ready_matches_status",
        bool(plan.get("ready_for_completion_claim")) == (status == "ready"),
        "acceptance next-runtime evidence readiness must match its status",
    )
    if bool(manifest.get("overall_complete")):
        check(
            checks,
            failures,
            "acceptance_next_runtime_ready_when_complete",
            status == "ready" and not blockers and not actions,
            "complete acceptance must have ready next-runtime evidence with no blockers or actions",
        )
    else:
        expected_blockers = expected_acceptance_next_runtime_blockers(manifest)
        missing_blockers = sorted(set(expected_blockers) - set(blockers))
        check(
            checks,
            failures,
            "acceptance_next_runtime_carries_completion_blockers",
            not missing_blockers,
            "acceptance next-runtime evidence missing blockers: " + ", ".join(missing_blockers),
        )
        check(
            checks,
            failures,
            "acceptance_next_runtime_blockers_match_manifest",
            sorted(blockers) == expected_blockers,
            "acceptance next-runtime evidence blockers must match manifest state",
        )
        check(
            checks,
            failures,
            "acceptance_next_runtime_completion_requirements_match_manifest",
            plan_completion_requirements_match(
                plan,
                string_list(manifest.get("failed_requirements")),
                string_list(manifest.get("unverified_requirements")),
            ),
            "acceptance next-runtime completion requirements must match manifest state",
        )
        check(
            checks,
            failures,
            "acceptance_next_runtime_watch_scope_matches_manifest",
            plan_watch_scope_matches_pipeline(plan, dict_value(manifest.get("pipeline_manifest"))),
            "acceptance next-runtime watch scope must match accepted pipeline manifest",
        )
    goal_status_report = validate_next_runtime_goal_status_table(
        plan,
        string_list(manifest.get("failed_requirements")),
        string_list(manifest.get("unverified_requirements")),
    )
    check(
        checks,
        failures,
        "acceptance_next_runtime_goal_status_table_valid",
        bool(goal_status_report.get("valid")),
        "acceptance next-runtime goal status table must match item 2-8 completion state and actions",
    )
    artifact_readiness_report = validate_acceptance_artifact_readiness(
        plan,
        manifest,
        manifest_dir,
    )
    check(
        checks,
        failures,
        "acceptance_next_runtime_artifact_readiness_matches_manifest",
        bool(artifact_readiness_report.get("valid")),
        "acceptance next-runtime artifact readiness must match manifest artifacts and final-install state",
    )
    live_test_plan_report = validate_acceptance_live_test_plan(plan, manifest, manifest_dir)
    check(
        checks,
        failures,
        "acceptance_next_runtime_live_test_evidence_valid",
        bool(live_test_plan_report.get("valid")),
        "acceptance next-runtime evidence must preserve live-test blockers and recovery actions",
    )
    hard_rule_report = validate_next_runtime_hard_rules(plan)
    check(
        checks,
        failures,
        "acceptance_next_runtime_hard_rules_valid",
        bool(hard_rule_report.get("valid")),
        "acceptance next-runtime hard rules must preserve mic, Drive, background, stale-export, and Agent authority constraints",
    )
    final_phase_report = validate_next_runtime_final_phases(plan)
    check(
        checks,
        failures,
        "acceptance_next_runtime_final_phases_valid",
        bool(final_phase_report.get("valid")),
        "acceptance next-runtime final runtime phases must preserve the final evidence protocol",
    )
    if not bool(manifest.get("final_install_evidence_valid")) and final_install_failures:
        has_final_install_action = any(
            isinstance(action, dict) and str(action.get("scope", "")).startswith("final_install:")
            for action in actions
        )
        check(
            checks,
            failures,
            "acceptance_next_runtime_carries_final_install_actions",
            has_final_install_action,
            "acceptance next-runtime evidence must turn final-install failures into required actions",
        )
        check(
            checks,
            failures,
            "acceptance_next_runtime_final_install_scopes_match",
            final_install_failed_scopes == sorted(final_install_failures),
            "acceptance next-runtime evidence final-install failed scopes must match failed device checks",
        )
    contract_report = validate_next_runtime_contracts(plan, actions)
    check(
        checks,
        failures,
        "acceptance_next_runtime_schedule_valid",
        bool(contract_report.get("schedule_valid")),
        "acceptance next-runtime schedule must be ordered, counted, and Agent-owned",
    )
    check(
        checks,
        failures,
        "acceptance_next_runtime_action_contracts_valid",
        bool(contract_report.get("all_action_contracts_valid")),
        "acceptance next-runtime required actions must all carry valid evidence contracts",
    )
    check(
        checks,
        failures,
        "acceptance_next_runtime_dashboard_contracts_valid",
        bool(contract_report.get("dashboard_contracts_valid")),
        "dashboard next-runtime actions must carry valid evidence contracts",
    )
    check(
        checks,
        failures,
        "acceptance_next_runtime_completion_contracts_valid",
        bool(contract_report.get("completion_contracts_valid")),
        "completion next-runtime actions must carry valid evidence contracts",
    )
    check(
        checks,
        failures,
        "acceptance_next_runtime_completion_plan_actions_valid",
        bool(contract_report.get("completion_plan_actions_valid")),
        "completion next-runtime plan actions must match required completion actions",
    )
    check(
        checks,
        failures,
        "acceptance_next_runtime_completion_plan_statuses_valid",
        bool(contract_report.get("completion_plan_statuses_valid")),
        "completion next-runtime plans must match completion requirements",
    )
    check(
        checks,
        failures,
        "acceptance_next_runtime_dashboard_plan_actions_valid",
        bool(contract_report.get("dashboard_plan_actions_valid")),
        "dashboard next-runtime plan actions must match required dashboard actions",
    )
    check(
        checks,
        failures,
        "acceptance_next_runtime_watch_contracts_valid",
        bool(contract_report.get("watch_contracts_valid")),
        "watch next-runtime actions must carry valid evidence contracts",
    )
    check(
        checks,
        failures,
        "acceptance_next_runtime_watch_plan_actions_valid",
        bool(contract_report.get("watch_plan_actions_valid")),
        "watch next-runtime plan actions must match required watch actions",
    )
    check(
        checks,
        failures,
        "acceptance_next_runtime_schedule_contracts_valid",
        bool(contract_report.get("schedule_contracts_valid")),
        "runtime schedule actions must preserve all evidence contracts",
    )
    check(
        checks,
        failures,
        "acceptance_next_runtime_work_order_valid",
        bool(contract_report.get("work_order_valid")),
        "acceptance next-runtime evidence must include a valid Agent regular-cycle work order",
    )
    check(
        checks,
        failures,
        "acceptance_next_runtime_action_graph_valid",
        bool(contract_report.get("action_graph_valid")),
        "acceptance next-runtime action graph must match required actions and deferred dependencies",
    )
    check(
        checks,
        failures,
        "acceptance_next_runtime_skill_execution_plan_valid",
        bool(contract_report.get("skill_execution_plan_valid")),
        "acceptance next-runtime skill execution plan must match Agent work-order routes and action graph",
    )
    check(
        checks,
        failures,
        "acceptance_next_runtime_drive_dispatch_plan_valid",
        bool(contract_report.get("drive_dispatch_plan_valid")),
        "acceptance next-runtime Drive dispatch plan must match field-protocol upload manifest and final-install Drive proof contracts",
    )
    check(
        checks,
        failures,
        "acceptance_next_runtime_field_proof_requirements_valid",
        bool(contract_report.get("field_proof_requirements_valid")),
        "acceptance next-runtime field-proof requirements must preserve every tracker field checklist for Agent",
    )
    check(
        checks,
        failures,
        "acceptance_next_runtime_final_install_proof_blockers_valid",
        bool(contract_report.get("final_install_proof_blockers_valid")),
        "acceptance next-runtime final-install proof blockers must match required actions and contracts",
    )
    check(
        checks,
        failures,
        "acceptance_next_runtime_final_install_deferred_checks_valid",
        bool(contract_report.get("final_install_deferred_checks_valid")),
        "acceptance next-runtime deferred final-install checks must match failed device checks",
    )
    checks["acceptance_next_runtime_evidence"] = {
        "status": status,
        "blockers": blockers,
        "expected_blockers": expected_acceptance_next_runtime_blockers(manifest),
        "completion_requirements_match_manifest": plan_completion_requirements_match(
            plan,
            string_list(manifest.get("failed_requirements")),
            string_list(manifest.get("unverified_requirements")),
        ),
        "goal_status_table": goal_status_report,
        "watch_scope_matches_manifest": plan_watch_scope_matches_pipeline(
            plan,
            dict_value(manifest.get("pipeline_manifest")),
        ),
        "artifact_readiness": artifact_readiness_report,
        "live_test_evidence": live_test_plan_report,
        "hard_rules": hard_rule_report,
        "final_runtime_phases": final_phase_report,
        "required_action_count": len(actions),
        "final_install_failed_scopes": sorted(final_install_failures),
        "runtime_schedule": contract_report.get("schedule"),
        "completion_contract_count": contract_report.get("completion_contract_count"),
        "dashboard_contract_count": contract_report.get("dashboard_contract_count"),
        "watch_contract_count": contract_report.get("watch_contract_count"),
        "all_action_contract_count": contract_report.get("all_action_contract_count"),
        "schedule_contract_count": contract_report.get("schedule_contract_count"),
        "final_install_proof_blockers": contract_report.get("final_install_proof_blockers"),
        "final_install_deferred_checks": contract_report.get("final_install_deferred_checks"),
        "field_proof_requirements": contract_report.get("field_proof_requirements"),
        "action_graph": contract_report.get("action_graph"),
        "skill_execution_plan": contract_report.get("skill_execution_plan"),
        "drive_dispatch_plan": contract_report.get("drive_dispatch_plan"),
        "work_order": contract_report.get("work_order"),
    }


def validate_next_runtime_contracts(plan: dict[str, Any], actions: list[Any]) -> dict[str, Any]:
    schedule = dict_value(plan.get("agent_runtime_schedule"))
    batches = [batch for batch in list_value(schedule.get("batches")) if isinstance(batch, dict)]
    schedule_action_refs = [
        action
        for batch in batches
        for action in list_value(batch.get("actions"))
        if isinstance(action, dict)
    ]
    priorities = [positive_int_value(batch.get("priority")) for batch in batches]
    batch_ids = [clean_string(batch.get("id")) for batch in batches]
    batch_counts_match = all(
        positive_int_value(batch.get("action_count")) == len(list_value(batch.get("actions")))
        for batch in batches
    )
    typed_actions = [action for action in actions if isinstance(action, dict)]
    action_ids = [clean_string(action.get("action_id")) for action in typed_actions]
    action_ids_valid = (
        len(action_ids) == len(typed_actions)
        and None not in action_ids
        and len(set(action_ids)) == len(action_ids)
        and all(action_id_valid(action) for action in typed_actions)
    )
    schedule_action_ids = [
        clean_string(action.get("action_id"))
        for action in schedule_action_refs
        if isinstance(action, dict)
    ]
    schedule_action_ids_valid = (
        len(schedule_action_ids) == len(schedule_action_refs)
        and None not in schedule_action_ids
        and sorted(schedule_action_ids) == sorted(action_ids)
        and all(action_id_valid(action) for action in schedule_action_refs if isinstance(action, dict))
    )
    schedule_valid = (
        schedule.get("schema_version") == 1
        and schedule.get("role") == "agent_runtime_schedule"
        and schedule.get("decision_authority") == "Agent"
        and schedule.get("watch_role") == "executor_only"
        and bool(schedule.get("not_just_in_time"))
        and positive_int_value(schedule.get("batch_count")) == len(batches)
        and None not in priorities
        and priorities == sorted(priorities)
        and len([batch_id for batch_id in batch_ids if batch_id]) == len(set(batch_ids))
        and batch_counts_match
        and action_ids_valid
        and schedule_action_ids_valid
        and sorted(action_signature(action) for action in actions if isinstance(action, dict))
        == sorted(action_signature(action) for action in schedule_action_refs)
    )
    all_action_contract_count = sum(
        1
        for action in typed_actions
        if action_evidence_contract_valid(action)
    )
    all_action_contracts_valid = all(
        action_evidence_contract_valid(action)
        for action in typed_actions
    ) and action_ids_valid
    dashboard_contract_count = 0
    dashboard_contracts_valid = True
    dashboard_plan_action_refs = []
    for item in list_value(plan.get("dashboard_item_plans")):
        if not isinstance(item, dict):
            continue
        item_id = clean_string(item.get("id"))
        status = clean_string(item.get("status"))
        contract = dict_value(item.get("evidence_contract"))
        item_contract_valid = dashboard_contract_valid(contract, item_id, status)
        item_actions = [action for action in list_value(item.get("required_actions")) if isinstance(action, dict)]
        dashboard_plan_action_refs.extend(item_actions)
        action_contracts_valid = all(
            action_id_valid(action)
            and dashboard_contract_valid(dict_value(action.get("evidence_contract")), item_id, status)
            for action in item_actions
        )
        if item_contract_valid:
            dashboard_contract_count += 1
        dashboard_contracts_valid = dashboard_contracts_valid and item_contract_valid and action_contracts_valid
    dashboard_actions = [
        action
        for action in actions
        if isinstance(action, dict) and clean_string(action.get("scope")) == "dashboard"
    ]
    dashboard_plan_actions_valid = sorted(action_signature(action) for action in dashboard_actions) == sorted(
        action_signature(action) for action in dashboard_plan_action_refs
    )
    completion_contract_count = 0
    completion_contracts_valid = True
    completion_plan_action_refs = []
    completion_plan_statuses: dict[str, str] = {}
    duplicate_completion_plan_ids = False
    for item in list_value(plan.get("completion_requirement_plans")):
        if not isinstance(item, dict):
            continue
        requirement_id = clean_string(item.get("id"))
        status = clean_string(item.get("status"))
        contract = dict_value(item.get("evidence_contract"))
        item_contract_valid = completion_requirement_contract_valid(contract, requirement_id, status)
        item_actions = [action for action in list_value(item.get("required_actions")) if isinstance(action, dict)]
        completion_plan_action_refs.extend(item_actions)
        action_contracts_valid = all(
            action_id_valid(action)
            and completion_requirement_contract_valid(
                dict_value(action.get("evidence_contract")),
                clean_string(action.get("key")),
                clean_string(action.get("status")),
            )
            for action in item_actions
        )
        if item_contract_valid:
            completion_contract_count += 1
        completion_contracts_valid = completion_contracts_valid and item_contract_valid and action_contracts_valid
        if requirement_id and status:
            if requirement_id in completion_plan_statuses:
                duplicate_completion_plan_ids = True
            completion_plan_statuses[requirement_id] = status
    completion_actions = [
        action
        for action in actions
        if isinstance(action, dict) and clean_string(action.get("scope")) == "completion_audit"
    ]
    completion_plan_actions_valid = sorted(action_signature(action) for action in completion_actions) == sorted(
        action_signature(action) for action in completion_plan_action_refs
    )
    completion_plan_statuses_valid = (
        not duplicate_completion_plan_ids
        and completion_plan_statuses == expected_completion_plan_statuses(plan)
    )
    watch_contract_count = 0
    watch_contracts_valid = True
    watch_plan_action_refs = []
    for watch in list_value(plan.get("watch_plans")):
        if not isinstance(watch, dict):
            continue
        label = clean_string(watch.get("label"))
        family = clean_string(watch.get("family"))
        for action in list_value(watch.get("required_actions")):
            if not isinstance(action, dict):
                continue
            check_name = clean_string(action.get("key"))
            status = clean_string(action.get("status"))
            contract = dict_value(action.get("evidence_contract"))
            valid = action_id_valid(action) and watch_contract_valid(contract, check_name, label, family, status)
            watch_plan_action_refs.append(action)
            if valid:
                watch_contract_count += 1
            watch_contracts_valid = watch_contracts_valid and valid
    watch_actions = [
        action
        for action in actions
        if isinstance(action, dict) and (clean_string(action.get("scope")) or "").startswith("watch:")
    ]
    watch_plan_actions_valid = sorted(action_signature(action) for action in watch_actions) == sorted(
        action_signature(action) for action in watch_plan_action_refs
    )
    schedule_contract_count = 0
    schedule_contracts_valid = True
    for action in schedule_action_refs:
        valid = action_evidence_contract_valid(action)
        if valid:
            schedule_contract_count += 1
        schedule_contracts_valid = schedule_contracts_valid and valid
    schedule_contracts_match_actions = sorted(
        action_contract_signature(action) for action in typed_actions
    ) == sorted(action_contract_signature(action) for action in schedule_action_refs)
    work_order_report = validate_agent_work_order(plan, typed_actions, schedule)
    final_install_proof_blocker_report = validate_final_install_proof_blockers(
        plan,
        typed_actions,
        schedule_action_refs,
        dict_value(plan.get("agent_work_order")),
    )
    final_install_deferred_report = validate_final_install_deferred_checks(
        plan,
        schedule,
        dict_value(plan.get("agent_work_order")),
    )
    field_proof_report = validate_next_runtime_field_proof_requirements(plan, typed_actions)
    action_graph_report = validate_agent_action_graph(
        plan,
        typed_actions,
        schedule,
        dict_value(plan.get("agent_work_order")),
    )
    skill_execution_plan_report = validate_agent_skill_execution_plan(
        plan,
        typed_actions,
        dict_value(plan.get("agent_work_order")),
        dict_value(plan.get("agent_action_graph")),
    )
    drive_dispatch_report = validate_agent_drive_dispatch_plan(plan, typed_actions)
    return {
        "schedule_valid": schedule_valid,
        "all_action_contracts_valid": all_action_contracts_valid,
        "completion_contracts_valid": completion_contracts_valid,
        "completion_plan_actions_valid": completion_plan_actions_valid,
        "completion_plan_statuses_valid": completion_plan_statuses_valid,
        "dashboard_contracts_valid": dashboard_contracts_valid,
        "dashboard_plan_actions_valid": dashboard_plan_actions_valid,
        "watch_contracts_valid": watch_contracts_valid,
        "watch_plan_actions_valid": watch_plan_actions_valid,
        "schedule_contracts_valid": schedule_contracts_valid and schedule_contracts_match_actions,
        "work_order_valid": work_order_report.get("valid"),
        "final_install_proof_blockers_valid": final_install_proof_blocker_report.get("valid"),
        "final_install_deferred_checks_valid": final_install_deferred_report.get("valid"),
        "field_proof_requirements_valid": field_proof_report.get("valid"),
        "action_graph_valid": action_graph_report.get("valid"),
        "skill_execution_plan_valid": skill_execution_plan_report.get("valid"),
        "drive_dispatch_plan_valid": drive_dispatch_report.get("valid"),
        "all_action_contract_count": all_action_contract_count,
        "completion_contract_count": completion_contract_count,
        "dashboard_contract_count": dashboard_contract_count,
        "watch_contract_count": watch_contract_count,
        "schedule_contract_count": schedule_contract_count,
        "action_ids_valid": action_ids_valid,
        "schedule_action_ids_valid": schedule_action_ids_valid,
        "work_order": work_order_report,
        "final_install_proof_blockers": final_install_proof_blocker_report,
        "final_install_deferred_checks": final_install_deferred_report,
        "field_proof_requirements": field_proof_report,
        "action_graph": action_graph_report,
        "skill_execution_plan": skill_execution_plan_report,
        "drive_dispatch_plan": drive_dispatch_report,
        "schedule": {
            "batch_count": len(batches),
            "action_ref_count": len(schedule_action_refs),
            "batch_ids": batch_ids,
            "priorities": priorities,
        },
    }


def validate_next_runtime_field_proof_requirements(
    plan: dict[str, Any],
    actions: list[dict[str, Any]],
) -> dict[str, Any]:
    expected_requirements = field_proof_expected_requirements()
    expected_ids = tuple(expected_requirements.keys())
    field_proof = dict_value(plan.get("field_proof_requirements"))
    requirements = [
        requirement
        for requirement in list_value(field_proof.get("requirements"))
        if isinstance(requirement, dict)
    ]
    requirements_by_id = {
        clean_string(requirement.get("id")): requirement
        for requirement in requirements
        if clean_string(requirement.get("id"))
    }
    requirement_ids = string_list(field_proof.get("requirement_ids"))
    aggregate_event_types = sorted(
        {
            event
            for requirement in requirements
            for event in string_list(requirement.get("event_types"))
        }
    )
    aggregate_fields = sorted(
        {
            field
            for requirement in requirements
            for field in string_list(requirement.get("required_fields"))
        }
    )
    action_ids = {
        clean_string(action.get("action_id")) or action_id_for_action(action)
        for action in actions
    }
    invalid_requirements = []
    missing_requirement_ids = []
    extra_requirement_ids = sorted(set(requirements_by_id.keys()) - set(expected_ids))
    for requirement_id, expected in expected_requirements.items():
        requirement = dict_value(requirements_by_id.get(requirement_id))
        if not requirement:
            missing_requirement_ids.append(requirement_id)
            continue
        events = set(string_list(requirement.get("event_types")))
        fields = set(string_list(requirement.get("required_fields")))
        expected_events = set(expected["event_types"])
        expected_fields = set(expected["required_fields"])
        success_criteria = tuple(string_list(requirement.get("success_criteria")))
        contract_refs = normalized_contract_refs(requirement.get("contract_refs"))
        linked_action_ids = set(string_list(requirement.get("linked_action_ids")))
        expected_linked_action_ids = set(
            field_proof_action_ids_for_requirement(requirement, actions)
        )
        mismatches = []
        if clean_string(requirement.get("id")) != requirement_id:
            mismatches.append("id")
        if positive_int_value(requirement.get("goal_item")) != expected["goal_item"]:
            mismatches.append("goal_item")
        if clean_string(requirement.get("tracker_requirement")) != expected["tracker_requirement"]:
            mismatches.append("tracker_requirement")
        if tuple(sorted(events)) != tuple(sorted(expected_events)):
            mismatches.append("event_types")
        if tuple(sorted(fields)) != tuple(sorted(expected_fields)):
            mismatches.append("required_fields")
        if success_criteria != expected["success_criteria"]:
            mismatches.append("success_criteria")
        if contract_refs != expected["contract_refs"]:
            mismatches.append("contract_refs")
        requirement_valid = (
            requirement.get("schema_version") == 1
            and clean_string(requirement.get("decision_authority")) == "Agent"
            and clean_string(requirement.get("watch_role")) == "executor_only"
            and clean_string(requirement.get("source_tracker")) == FIELD_PROOF_SOURCE_TRACKER
            and clean_string(requirement.get("status"))
            == clean_string(plan.get("status") or plan.get("overall_status"))
            and not mismatches
            and linked_action_ids == expected_linked_action_ids
            and linked_action_ids.issubset(action_ids)
        )
        if not requirement_valid:
            invalid_requirements.append(
                {
                    "id": requirement_id,
                    "missing_event_types": sorted(expected_events - events),
                    "missing_required_fields": sorted(expected_fields - fields),
                    "linked_action_ids": sorted(linked_action_ids),
                    "expected_linked_action_ids": sorted(expected_linked_action_ids),
                    "mismatches": mismatches,
                }
            )

    regular_cycle = dict_value(
        dict_value(plan.get("agent_work_order")).get("regular_cycle_contract")
    )
    regular_field_ids = string_list(regular_cycle.get("field_proof_requirement_ids"))
    regular_field_events = sorted(string_list(regular_cycle.get("field_proof_event_types")))
    regular_required_fields = sorted(string_list(regular_cycle.get("field_proof_required_fields")))
    work_order_inputs = set(string_list(regular_cycle.get("inputs")))
    work_order = dict_value(plan.get("agent_work_order"))
    work_order_valid = (
        positive_int_value(work_order.get("field_proof_requirement_count")) == len(expected_ids)
        and positive_int_value(work_order.get("field_proof_required_field_count")) == len(aggregate_fields)
        and regular_field_ids == list(expected_ids)
        and regular_field_events == aggregate_event_types
        and regular_required_fields == aggregate_fields
        and set(aggregate_event_types).issubset(work_order_inputs)
    )
    top_level_valid = (
        field_proof.get("schema_version") == 1
        and clean_string(field_proof.get("role")) == "agent_field_proof_requirements"
        and clean_string(field_proof.get("decision_authority")) == "Agent"
        and clean_string(field_proof.get("watch_role")) == "executor_only"
        and clean_string(field_proof.get("control_plane")) == "Drive"
        and field_proof.get("not_just_in_time") is True
        and clean_string(field_proof.get("source_tracker")) == FIELD_PROOF_SOURCE_TRACKER
        and clean_string(field_proof.get("status"))
        == clean_string(plan.get("status") or plan.get("overall_status"))
        and positive_int_value(field_proof.get("requirement_count")) == len(expected_ids)
        and positive_int_value(plan.get("field_proof_requirement_count")) == len(expected_ids)
        and requirement_ids == list(expected_ids)
        and sorted(string_list(field_proof.get("event_types"))) == aggregate_event_types
        and sorted(string_list(field_proof.get("required_fields"))) == aggregate_fields
    )
    valid = (
        top_level_valid
        and not missing_requirement_ids
        and not extra_requirement_ids
        and not invalid_requirements
        and work_order_valid
    )
    return {
        "valid": valid,
        "requirement_count": len(requirements),
        "expected_requirement_count": len(expected_ids),
        "missing_requirement_ids": missing_requirement_ids,
        "extra_requirement_ids": extra_requirement_ids,
        "invalid_requirements": invalid_requirements,
        "aggregate_event_type_count": len(aggregate_event_types),
        "aggregate_required_field_count": len(aggregate_fields),
        "top_level_valid": top_level_valid,
        "work_order_valid": work_order_valid,
    }


def field_proof_action_ids_for_requirement(
    requirement: dict[str, Any],
    actions: list[dict[str, Any]],
) -> list[str]:
    return sorted(
        {
            clean_string(action.get("action_id")) or action_id_for_action(action)
            for action in actions
            if isinstance(action, dict) and field_proof_requirement_matches_action(requirement, action)
        }
    )


def field_proof_requirement_matches_action(
    requirement: dict[str, Any],
    action: dict[str, Any],
) -> bool:
    refs = dict_value(requirement.get("contract_refs"))
    scope = clean_string(action.get("scope")) or ""
    key = clean_string(action.get("key")) or ""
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


def normalized_contract_refs(value: Any) -> dict[str, tuple[str, ...]]:
    return {
        str(key): tuple(sorted(string_list(item)))
        for key, item in dict_value(value).items()
        if string_list(item)
    }


def validate_agent_drive_dispatch_plan(
    plan: dict[str, Any],
    actions: list[dict[str, Any]],
) -> dict[str, Any]:
    artifact_readiness = dict_value(plan.get("artifact_readiness"))
    required_artifacts = dict_value(artifact_readiness.get("required_artifacts"))
    field_ready = bool(artifact_readiness.get("field_protocol_ready"))
    dispatch = dict_value(plan.get("agent_drive_dispatch_plan"))
    work_order_inputs = string_list(
        dict_value(dict_value(plan.get("agent_work_order")).get("regular_cycle_contract")).get("inputs")
    )
    required_payload_keys = list(agent_field_protocol.REQUIRED_PAYLOAD_KEYS)
    payload_keys = string_list(dispatch.get("payload_keys"))
    required_paths = {
        agent_field_protocol.DRIVE_AGENT_FACE_PATH,
        agent_field_protocol.DRIVE_BACKGROUND_IMAGE_PATH,
    }
    drive_paths = set(string_list(dispatch.get("drive_paths")))
    background = dict_value(dispatch.get("background"))
    payload_entries = [entry for entry in list_value(dispatch.get("payloads")) if isinstance(entry, dict)]
    payload_entry_keys = [
        clean_string(entry.get("payload_key"))
        for entry in payload_entries
        if clean_string(entry.get("payload_key"))
    ]
    dispatch_actions = [
        action for action in actions
        if clean_string(action.get("key")) in DRIVE_DISPATCH_FINAL_INSTALL_CHECKS
        and (clean_string(action.get("scope")) or "").startswith("final_install:")
    ]
    dispatch_contracts = [
        dict_value(dict_value(action.get("evidence_contract")).get("drive_dispatch_contract"))
        for action in dispatch_actions
    ]
    dispatch_contracts_valid = all(
        drive_dispatch_action_contract_valid(contract, clean_string(action.get("key")))
        for action, contract in zip(dispatch_actions, dispatch_contracts)
    )
    report = {
        "field_protocol_ready": field_ready,
        "present": bool(dispatch),
        "valid_flag": bool(dispatch.get("valid")),
        "payload_keys": payload_keys,
        "required_payload_keys": required_payload_keys,
        "payload_entry_count": positive_int_value(dispatch.get("payload_entry_count")),
        "background_entry_count": positive_int_value(dispatch.get("background_entry_count")),
        "entry_count": positive_int_value(dispatch.get("entry_count")),
        "drive_paths": sorted(drive_paths),
        "dispatch_action_count": len(dispatch_actions),
        "dispatch_contract_count": sum(1 for contract in dispatch_contracts if contract),
        "work_order_has_dispatch_input": "agent_drive_dispatch_manifest" in work_order_inputs,
        "required_artifact_keys": sorted(required_artifacts),
    }
    if not field_ready:
        report["valid"] = not dispatch
        return report

    base_valid = (
        dispatch.get("schema_version") == 1
        and clean_string(dispatch.get("role")) == "agent_drive_dispatch_plan"
        and clean_string(dispatch.get("decision_authority")) == "Agent"
        and clean_string(dispatch.get("watch_role")) == "executor_only"
        and clean_string(dispatch.get("control_plane")) == "Drive"
        and dispatch.get("not_just_in_time") is True
        and dispatch.get("valid") is True
        and not string_list(dispatch.get("failures"))
        and clean_string(dispatch.get("source_role")) == "agent_drive_dispatch_manifest"
        and clean_string(dispatch.get("target_drive_account")) == "same_google_account_connected_on_watch"
        and clean_string(dispatch.get("upload_root")) == "ClawHark"
        and positive_int_value(dispatch.get("entry_count")) == len(required_payload_keys) + 1
        and positive_int_value(dispatch.get("payload_entry_count")) == len(required_payload_keys)
        and positive_int_value(dispatch.get("background_entry_count")) == 1
        and payload_keys == required_payload_keys
        and payload_entry_keys == required_payload_keys
        and required_paths.issubset(drive_paths)
        and clean_string(dispatch.get("manifest_file")) is not None
        and clean_string(dispatch.get("background_file")) is not None
        and sha256_string_valid(clean_string(dispatch.get("manifest_sha256")))
        and string_list(dispatch.get("required_for_final_install_checks"))
        == sorted(DRIVE_DISPATCH_FINAL_INSTALL_CHECKS)
    )
    background_valid = (
        clean_string(background.get("drive_path")) == agent_field_protocol.DRIVE_BACKGROUND_IMAGE_PATH
        and sha256_string_valid(clean_string(background.get("sha256")))
        and positive_int_value(background.get("byte_count")) is not None
        and "drive_background_contract" in string_list(background.get("required_before_payload_keys"))
    )
    payload_entries_valid = all(
        clean_string(entry.get("drive_path")) == agent_field_protocol.DRIVE_AGENT_FACE_PATH
        and clean_string(entry.get("source_file")) is not None
        and sha256_string_valid(clean_string(entry.get("sha256")))
        and positive_int_value(entry.get("byte_count")) is not None
        for entry in payload_entries
    )
    artifact_paths_valid = (
        clean_string(required_artifacts.get("field_protocol_drive_dispatch_manifest")) is not None
        and clean_string(required_artifacts.get("field_protocol_background_image")) is not None
    )
    action_contracts_valid = not dispatch_actions or dispatch_contracts_valid
    report["valid"] = (
        base_valid
        and background_valid
        and payload_entries_valid
        and artifact_paths_valid
        and action_contracts_valid
        and "agent_drive_dispatch_manifest" in work_order_inputs
    )
    report["base_valid"] = base_valid
    report["background_valid"] = background_valid
    report["payload_entries_valid"] = payload_entries_valid
    report["artifact_paths_valid"] = artifact_paths_valid
    report["action_contracts_valid"] = action_contracts_valid
    return report


def drive_dispatch_action_contract_valid(contract: dict[str, Any], check: str | None) -> bool:
    required_paths = {
        agent_field_protocol.DRIVE_AGENT_FACE_PATH,
        agent_field_protocol.DRIVE_BACKGROUND_IMAGE_PATH,
    }
    return (
        contract.get("schema_version") == 1
        and clean_string(contract.get("role")) == "agent_drive_dispatch_action_contract"
        and clean_string(contract.get("check")) == check
        and clean_string(contract.get("decision_authority")) == "Agent"
        and clean_string(contract.get("watch_role")) == "executor_only"
        and clean_string(contract.get("control_plane")) == "Drive"
        and contract.get("not_just_in_time") is True
        and clean_string(contract.get("target_drive_account")) == "same_google_account_connected_on_watch"
        and clean_string(contract.get("upload_root")) == "ClawHark"
        and set(string_list(contract.get("drive_paths"))).issuperset(required_paths)
        and string_list(contract.get("required_payload_keys")) == list(agent_field_protocol.REQUIRED_PAYLOAD_KEYS)
        and string_list(contract.get("payload_keys")) == list(agent_field_protocol.REQUIRED_PAYLOAD_KEYS)
        and positive_int_value(contract.get("payload_entry_count")) == len(agent_field_protocol.REQUIRED_PAYLOAD_KEYS)
        and positive_int_value(contract.get("background_entry_count")) == 1
        and clean_string(contract.get("background_drive_path")) == agent_field_protocol.DRIVE_BACKGROUND_IMAGE_PATH
        and sha256_string_valid(clean_string(contract.get("background_sha256")))
    )


def sha256_string_valid(value: str | None) -> bool:
    return isinstance(value, str) and len(value) == 64 and all(ch in "0123456789abcdef" for ch in value)


def expected_acceptance_next_runtime_blockers(manifest: dict[str, Any]) -> list[str]:
    pipeline = dict_value(manifest.get("pipeline_manifest"))
    blockers = base_next_runtime_blockers(
        matrix_ready=bool(pipeline.get("matrix_overall_ready")),
        dashboard_ready=bool(pipeline.get("agent_intelligence_dashboard_ready")),
        battery_ready=bool(pipeline.get("agent_battery_simulation_ready")),
        completion_complete=bool(manifest.get("completion_audit_complete")),
    )
    if not bool(manifest.get("final_install_evidence_valid")):
        final_install_path = clean_string(dict_value(manifest.get("final_install_evidence")).get("path"))
        blockers.append(
            "final_install_evidence_failed"
            if final_install_path is not None
            else "final_install_evidence_missing"
        )
    live_record = dict_value(manifest.get("live_test_evidence"))
    has_live = bool(string_list(live_record.get("paths"))) or clean_string(live_record.get("path")) is not None
    if (has_live or bool(manifest.get("live_test_evidence_required"))) and not bool(
        manifest.get("live_test_evidence_valid")
    ):
        blockers.append("live_test_evidence_failed")
    return sorted(blockers)


def expected_pipeline_next_runtime_blockers(
    pipeline: dict[str, Any],
    plan: dict[str, Any],
) -> list[str]:
    blockers = base_next_runtime_blockers(
        matrix_ready=bool(pipeline.get("matrix_overall_ready")),
        dashboard_ready=bool(pipeline.get("agent_intelligence_dashboard_ready")),
        battery_ready=bool(pipeline.get("agent_battery_simulation_ready")),
        completion_complete=bool(pipeline.get("completion_overall_complete")),
    )
    artifact_readiness = dict_value(plan.get("artifact_readiness"))
    final_install_failures = dict_value(plan.get("final_install_failed_device_checks"))
    if not bool(artifact_readiness.get("final_install_evidence_ready")):
        blockers.append("final_install_evidence_missing")
    elif bool(artifact_readiness.get("final_install_evidence_failed")) or final_install_failures:
        blockers.append("final_install_evidence_failed")
    return sorted(blockers)


def base_next_runtime_blockers(
    *,
    matrix_ready: bool,
    dashboard_ready: bool,
    battery_ready: bool,
    completion_complete: bool,
) -> list[str]:
    blockers = []
    if not matrix_ready:
        blockers.append("multi_watch_readiness_not_ready")
    if not dashboard_ready:
        blockers.append("agent_dashboard_not_ready")
    if not battery_ready:
        blockers.append("battery_simulation_not_ready")
    if not completion_complete:
        blockers.append("completion_audit_not_complete")
    return blockers


def plan_completion_requirements_match(
    plan: dict[str, Any],
    expected_failed: list[str],
    expected_unverified: list[str],
) -> bool:
    return (
        sorted(string_list(plan.get("completion_failed_requirements"))) == sorted(expected_failed)
        and sorted(string_list(plan.get("completion_unverified_requirements"))) == sorted(expected_unverified)
    )


def validate_next_runtime_goal_status_table(
    plan: dict[str, Any],
    expected_failed: list[str],
    expected_unverified: list[str],
) -> dict[str, Any]:
    table = dict_value(plan.get("goal_status_table"))
    items = [item for item in list_value(table.get("items")) if isinstance(item, dict)]
    actions = [action for action in list_value(plan.get("required_actions")) if isinstance(action, dict)]
    action_ids = {clean_string(action.get("action_id")) for action in actions}
    action_ids.discard(None)
    rows_by_requirement = {
        clean_string(item.get("requirement_id")): item
        for item in items
        if clean_string(item.get("requirement_id")) is not None
    }
    expected_failed_set = set(expected_failed)
    expected_unverified_set = set(expected_unverified)
    expected_statuses = {
        requirement_id: "fail"
        if requirement_id in expected_failed_set
        else "unverified"
        if requirement_id in expected_unverified_set
        else "pass"
        for requirement_id in GOAL_STATUS_REQUIREMENT_IDS
    }
    issues: list[str] = []
    if table.get("schema_version") != 1:
        issues.append("schema_version")
    if clean_string(table.get("role")) != "agent_goal_status_table":
        issues.append("role")
    if clean_string(table.get("decision_authority")) != "Agent":
        issues.append("decision_authority")
    if clean_string(table.get("watch_role")) != "executor_only":
        issues.append("watch_role")
    if positive_int_value(table.get("item_count")) != len(GOAL_STATUS_REQUIREMENT_IDS):
        issues.append("item_count")
    if sorted(rows_by_requirement) != sorted(GOAL_STATUS_REQUIREMENT_IDS):
        issues.append("requirement_ids")
    summary_counts = {"pass": 0, "fail": 0, "unverified": 0}
    row_reports: dict[str, Any] = {}
    for requirement_id, expected_status in expected_statuses.items():
        row = dict_value(rows_by_requirement.get(requirement_id))
        status = clean_string(row.get("status"))
        action_id_list = string_list(row.get("required_action_ids"))
        required_action_count = positive_int_value(row.get("required_action_count"))
        row_issues: list[str] = []
        if status != expected_status:
            row_issues.append("status")
        if clean_string(row.get("evidence_state")) != ("ready" if expected_status == "pass" else "needs_runtime_evidence"):
            row_issues.append("evidence_state")
        if required_action_count != len(action_id_list):
            row_issues.append("required_action_count")
        if any(action_id not in action_ids for action_id in action_id_list):
            row_issues.append("unknown_action_id")
        if expected_status != "pass" and not action_id_list:
            row_issues.append("missing_required_action")
        if expected_status != "pass" and not string_list(row.get("event_types")):
            row_issues.append("event_types")
        if expected_status != "pass" and not string_list(row.get("required_fields")):
            row_issues.append("required_fields")
        if clean_string(row.get("decision_authority")) != "Agent":
            row_issues.append("row_decision_authority")
        if clean_string(row.get("watch_role")) != "executor_only":
            row_issues.append("row_watch_role")
        if status in summary_counts:
            summary_counts[status] += 1
        if row_issues:
            issues.append(f"{requirement_id}:{','.join(row_issues)}")
        row_reports[requirement_id] = {
            "status": status,
            "expected_status": expected_status,
            "required_action_count": required_action_count,
            "issues": row_issues,
        }
    summary = dict_value(table.get("summary"))
    for status, expected_count in summary_counts.items():
        if positive_int_value(summary.get(status)) != expected_count:
            issues.append(f"summary.{status}")
    return {
        "valid": not issues,
        "issues": issues,
        "item_count": len(items),
        "expected_requirement_ids": list(GOAL_STATUS_REQUIREMENT_IDS),
        "row_reports": row_reports,
    }


def plan_watch_scope_matches_pipeline(plan: dict[str, Any], pipeline: dict[str, Any]) -> bool:
    return (
        sorted(string_list(plan.get("required_families"))) == sorted(string_list(pipeline.get("required_families")))
        and sorted(string_list(plan.get("missing_required_families")))
        == sorted(string_list(pipeline.get("missing_required_families")))
        and sorted(string_list(plan.get("failed_watches"))) == sorted(string_list(pipeline.get("failed_watches")))
    )


def expected_completion_plan_statuses(plan: dict[str, Any]) -> dict[str, str]:
    expected = {
        requirement_id: "fail"
        for requirement_id in string_list(plan.get("completion_failed_requirements"))
    }
    expected.update(
        {
            requirement_id: "unverified"
            for requirement_id in string_list(plan.get("completion_unverified_requirements"))
        }
    )
    return expected


def validate_acceptance_artifact_readiness(
    plan: dict[str, Any],
    manifest: dict[str, Any],
    manifest_dir: Path,
) -> dict[str, Any]:
    command_path = clean_string(dict_value(manifest.get("command_evidence")).get("path"))
    field_path = clean_string(dict_value(manifest.get("field_protocol")).get("path"))
    final_install_path = clean_string(dict_value(manifest.get("final_install_evidence")).get("path"))
    pipeline_dir = clean_string(dict_value(plan.get("source")).get("pipeline_dir")) or clean_string(
        dict_value(manifest.get("pipeline_manifest")).get("output_dir")
    )
    return validate_next_runtime_artifact_readiness(
        plan,
        manifest_dir,
        expected_command_paths=[command_path] if command_path else [],
        expected_field_protocol_path=field_path,
        expected_final_install_ready=final_install_path is not None,
        expected_final_install_failed=final_install_path is not None
        and not bool(manifest.get("final_install_evidence_valid")),
        expected_final_install_path=final_install_path,
        expected_pipeline_dir=pipeline_dir,
        expected_acceptance_dir=str(manifest_dir),
    )


def validate_acceptance_live_test_plan(
    plan: dict[str, Any],
    manifest: dict[str, Any],
    manifest_dir: Path,
) -> dict[str, Any]:
    live_record = dict_value(manifest.get("live_test_evidence"))
    live_paths = live_test_paths_from_manifest(manifest, manifest_dir)
    live_required = bool(manifest.get("live_test_evidence_required")) or bool(
        live_record.get("required")
    )
    if not live_paths and not live_required:
        return {"valid": True, "present": False, "issues": []}
    expected_valid = bool(manifest.get("live_test_evidence_valid"))
    aggregate_validation = dict_value(live_record.get("validation"))
    missing_required_families = string_list(aggregate_validation.get("missing_required_families"))
    validations = [item for item in list_value(live_record.get("validations")) if isinstance(item, dict)]
    if not validations:
        validations = [aggregate_validation] if aggregate_validation else []
    summary = dict_value(plan.get("live_test_evidence"))
    artifact_readiness = dict_value(plan.get("artifact_readiness"))
    required_artifacts = dict_value(artifact_readiness.get("required_artifacts"))
    blockers = string_list(plan.get("blockers"))
    actions = [action for action in list_value(plan.get("required_actions")) if isinstance(action, dict)]
    issues: list[str] = []
    summary_paths = normalized_path_strings(string_list(summary.get("paths")), manifest_dir)
    if not summary_paths and clean_string(summary.get("path")):
        summary_paths = normalized_path_strings([clean_string(summary.get("path")) or ""], manifest_dir)
    expected_path_strings = sorted(str(path.resolve()) for path in live_paths)
    if sorted(summary_paths) != expected_path_strings:
        issues.append("summary.paths")
    artifact_values = string_list(required_artifacts.get("live_test_evidence"))
    if not artifact_values and clean_string(required_artifacts.get("live_test_evidence")):
        artifact_values = [clean_string(required_artifacts.get("live_test_evidence")) or ""]
    if sorted(normalized_path_strings(artifact_values, manifest_dir)) != expected_path_strings:
        issues.append("required_artifacts.live_test_evidence")
    if bool(summary.get("valid")) != expected_valid:
        issues.append("summary.valid")
    if positive_int_value(summary.get("count")) != len(live_paths):
        issues.append("summary.count")
    if string_list(summary.get("missing_required_families")) != missing_required_families:
        issues.append("summary.missing_required_families")
    expected_ready = bool(live_paths) and not missing_required_families
    if bool(artifact_readiness.get("live_test_evidence_ready")) != expected_ready:
        issues.append("artifact_readiness.live_test_evidence_ready")
    if bool(artifact_readiness.get("live_test_evidence_failed")) != (not expected_valid):
        issues.append("artifact_readiness.live_test_evidence_failed")
    invalid_reports = [
        {
            "family": clean_string(validation.get("family")) or "unknown_watch",
            "blocking_condition": clean_string(validation.get("blocking_condition")) or "live_test_invalid",
        }
        for validation in validations
        if not bool(validation.get("valid"))
        and clean_string(validation.get("family")) is not None
    ]
    invalid_reports.extend(
        {
            "family": family,
            "blocking_condition": "missing_evidence",
        }
        for family in missing_required_families
    )
    matching_action_count = 0
    expected_action_keys: list[str] = []
    if expected_valid:
        if "live_test_evidence_failed" in blockers:
            issues.append("blocker_present_for_valid_live_test")
        live_actions = [
            action for action in actions if clean_string(action.get("key", "")).startswith("live_test_")
        ]
        if live_actions:
            issues.append("action_present_for_valid_live_test")
    else:
        if "live_test_evidence_failed" not in blockers:
            issues.append("blocker_missing")
        for report in invalid_reports:
            family = report["family"]
            blocking_condition = report["blocking_condition"]
            expected_action_key = f"live_test_{blocking_condition}"
            expected_action_keys.append(expected_action_key)
            matching_actions = [
                action
                for action in actions
                if clean_string(action.get("scope")) == f"final_install:{family}"
                and clean_string(action.get("key")) == expected_action_key
                and clean_string(action.get("status")) == "failed"
            ]
            matching_action_count += len(matching_actions)
            action = dict_value(matching_actions[0]) if matching_actions else {}
            proof_blockers = string_list(action.get("proof_blockers"))
            if not matching_actions:
                issues.append(f"{family}.{expected_action_key}.action_missing")
                continue
            if clean_string(action.get("phase")) != "adb_preflight":
                issues.append(f"{family}.{expected_action_key}.action.phase")
            if f"live_test_blocking_condition:{blocking_condition}" not in proof_blockers:
                issues.append(f"{family}.{expected_action_key}.action.proof_blockers.blocking_condition")
            if "live_test_validation_valid:false" not in proof_blockers:
                issues.append(f"{family}.{expected_action_key}.action.proof_blockers.validation")
            contract = dict_value(action.get("evidence_contract"))
            if not final_install_contract_valid(
                contract,
                f"final_install:{family}",
                expected_action_key,
                "failed",
            ):
                issues.append(f"{family}.{expected_action_key}.action.evidence_contract")
            if "agent_galaxy_live_test" not in string_list(contract.get("event_types")):
                issues.append(f"{family}.{expected_action_key}.contract.event_types")
    return {
        "valid": not issues,
        "present": True,
        "expected_valid": expected_valid,
        "expected_action_keys": expected_action_keys,
        "matching_action_count": matching_action_count,
        "live_test_count": len(live_paths),
        "issues": issues,
    }


def validate_pipeline_artifact_readiness(
    plan: dict[str, Any],
    pipeline: dict[str, Any],
    completion_audit: dict[str, Any],
    manifest_dir: Path,
) -> dict[str, Any]:
    tests_requirement = completion_requirement(completion_audit, "tests_and_build")
    field_requirement = completion_requirement(completion_audit, "field_protocol")
    final_install_requirement = completion_requirement(completion_audit, "final_install_validation")
    command_paths = string_list(
        dict_value(tests_requirement.get("evidence")).get("valid_command_evidence_paths")
    )
    field_path = clean_string(dict_value(field_requirement.get("evidence")).get("path"))
    if field_path is None:
        field_path = clean_string(dict_value(pipeline.get("artifacts")).get("field_protocol_dir"))
    final_status = clean_string(final_install_requirement.get("status"))
    final_evidence = dict_value(final_install_requirement.get("evidence"))
    final_failed_checks = dict_value(final_evidence.get("failed_device_checks"))
    final_ready = (
        clean_string(final_evidence.get("evidence_role")) is not None
        or bool(final_failed_checks)
        or final_status == "pass"
    )
    return validate_next_runtime_artifact_readiness(
        plan,
        manifest_dir,
        expected_command_paths=command_paths,
        expected_field_protocol_path=field_path,
        expected_final_install_ready=final_ready,
        expected_final_install_failed=final_ready and final_status != "pass",
        expected_final_install_path=None,
        expected_pipeline_dir=clean_string(pipeline.get("output_dir")),
        expected_acceptance_dir=None,
    )


def completion_requirement(completion_audit: dict[str, Any], requirement_id: str) -> dict[str, Any]:
    for requirement in list_value(completion_audit.get("requirements")):
        if isinstance(requirement, dict) and clean_string(requirement.get("id")) == requirement_id:
            return requirement
    return {}


def validate_next_runtime_hard_rules(plan: dict[str, Any]) -> dict[str, Any]:
    actual = string_list(plan.get("hard_rules"))
    expected = list(NEXT_RUNTIME_REQUIRED_HARD_RULES)
    return {
        "valid": sorted(actual) == sorted(expected),
        "actual": actual,
        "expected": expected,
        "missing": sorted(set(expected) - set(actual)),
        "extra": sorted(set(actual) - set(expected)),
    }


def validate_next_runtime_final_phases(plan: dict[str, Any]) -> dict[str, Any]:
    actual = string_list(plan.get("final_runtime_phases"))
    expected = list(NEXT_RUNTIME_REQUIRED_FINAL_PHASES)
    return {
        "valid": actual == expected,
        "actual": actual,
        "expected": expected,
        "missing": [phase for phase in expected if phase not in actual],
        "extra": [phase for phase in actual if phase not in expected],
        "order_valid": actual == expected,
    }


def validate_next_runtime_artifact_readiness(
    plan: dict[str, Any],
    manifest_dir: Path,
    *,
    expected_command_paths: list[str],
    expected_field_protocol_path: str | None,
    expected_final_install_ready: bool,
    expected_final_install_failed: bool,
    expected_final_install_path: str | None,
    expected_pipeline_dir: str | None,
    expected_acceptance_dir: str | None,
) -> dict[str, Any]:
    artifact_readiness = dict_value(plan.get("artifact_readiness"))
    required_artifacts = dict_value(artifact_readiness.get("required_artifacts"))
    actual_command_paths = string_list(required_artifacts.get("command_evidence"))
    expected_command_ready = bool(expected_command_paths)
    expected_field_ready = expected_field_protocol_path is not None
    report = {
        "field_protocol_ready": bool(artifact_readiness.get("field_protocol_ready")),
        "expected_field_protocol_ready": expected_field_ready,
        "command_evidence_ready": bool(artifact_readiness.get("command_evidence_ready")),
        "expected_command_evidence_ready": expected_command_ready,
        "final_install_evidence_ready": bool(artifact_readiness.get("final_install_evidence_ready")),
        "expected_final_install_evidence_ready": expected_final_install_ready,
        "final_install_evidence_failed": bool(artifact_readiness.get("final_install_evidence_failed")),
        "expected_final_install_evidence_failed": expected_final_install_failed,
        "required_artifact_keys": sorted(required_artifacts),
    }
    checks = {
        "command_ready_matches": bool(artifact_readiness.get("command_evidence_ready"))
        == expected_command_ready,
        "field_ready_matches": bool(artifact_readiness.get("field_protocol_ready"))
        == expected_field_ready,
        "final_ready_matches": bool(artifact_readiness.get("final_install_evidence_ready"))
        == expected_final_install_ready,
        "final_failed_matches": bool(artifact_readiness.get("final_install_evidence_failed"))
        == expected_final_install_failed,
        "command_paths_match": paths_match(
            actual_command_paths,
            expected_command_paths,
            manifest_dir,
        ),
        "field_protocol_path_matches": nullable_path_matches(
            required_artifacts.get("field_protocol"),
            expected_field_protocol_path,
            manifest_dir,
        ),
        "final_install_path_matches": final_install_artifact_path_matches(
            required_artifacts.get("final_install_evidence"),
            expected_final_install_ready,
            expected_final_install_path,
            manifest_dir,
        ),
        "pipeline_dir_matches": nullable_path_matches(
            required_artifacts.get("pipeline_dir"),
            expected_pipeline_dir,
            manifest_dir,
        ),
        "acceptance_dir_matches": nullable_path_matches(
            required_artifacts.get("acceptance_dir"),
            expected_acceptance_dir,
            manifest_dir,
        )
        if expected_acceptance_dir is not None
        else "acceptance_dir" not in required_artifacts,
    }
    report.update(checks)
    report["valid"] = all(bool(value) for value in checks.values())
    return report


def paths_match(actual_values: list[str], expected_values: list[str], manifest_dir: Path) -> bool:
    actual_paths = sorted(normalized_path_strings(actual_values, manifest_dir))
    expected_paths = sorted(normalized_path_strings(expected_values, manifest_dir))
    return actual_paths == expected_paths


def normalized_path_strings(values: list[str], manifest_dir: Path) -> list[str]:
    paths = []
    for value in values:
        path = resolve_path(value, manifest_dir)
        if path is not None:
            paths.append(str(path.resolve()))
    return paths


def nullable_path_matches(actual: Any, expected: str | None, manifest_dir: Path) -> bool:
    if expected is None:
        return clean_string(actual) is None
    actual_path = resolve_path(actual, manifest_dir)
    expected_path = resolve_path(expected, manifest_dir)
    return actual_path is not None and expected_path is not None and same_path(actual_path, expected_path)


def final_install_artifact_path_matches(
    actual: Any,
    expected_ready: bool,
    expected: str | None,
    manifest_dir: Path,
) -> bool:
    if expected is not None:
        return nullable_path_matches(actual, expected, manifest_dir)
    if expected_ready:
        return clean_string(actual) is not None
    return clean_string(actual) is None


def validate_final_install_proof_blockers(
    plan: dict[str, Any],
    actions: list[dict[str, Any]],
    schedule_action_refs: list[dict[str, Any]],
    work_order: dict[str, Any],
) -> dict[str, Any]:
    blockers = normalized_final_install_proof_blockers(
        plan.get("final_install_failed_device_check_blockers")
    )
    invalid: list[str] = []
    if not blockers:
        return {
            "valid": True,
            "blocker_count": 0,
            "invalid": invalid,
        }

    final_install_plan_blockers = {}
    for item in list_value(plan.get("completion_requirement_plans")):
        if isinstance(item, dict) and item.get("id") == "final_install_validation":
            final_install_plan_blockers = normalized_final_install_proof_blockers(
                item.get("failed_device_check_blockers")
            )
            break
    if final_install_plan_blockers != blockers:
        invalid.append("completion_requirement_plans.final_install_validation.failed_device_check_blockers")

    schedule_by_signature = {
        action_signature(action): action
        for action in schedule_action_refs
        if isinstance(action, dict)
    }
    task_by_signature = {
        action_signature(task): task
        for task in list_value(work_order.get("action_tasks"))
        if isinstance(task, dict)
    }
    for scope, checks in sorted(blockers.items()):
        action_scope = f"final_install:{scope}"
        for check_name, proof_blockers in sorted(checks.items()):
            action = first_action(actions, action_scope, check_name)
            if not action:
                invalid.append(f"{action_scope}.{check_name}.action_missing")
                continue
            if string_list(action.get("proof_blockers")) != proof_blockers:
                invalid.append(f"{action_scope}.{check_name}.action_proof_blockers")
            contract = dict_value(action.get("evidence_contract"))
            if string_list(contract.get("proof_blockers")) != proof_blockers:
                invalid.append(f"{action_scope}.{check_name}.contract_proof_blockers")
            diagnostic_field = FINAL_INSTALL_PROOF_BLOCKER_FIELDS.get(check_name)
            if diagnostic_field and diagnostic_field not in string_list(contract.get("required_fields")):
                invalid.append(f"{action_scope}.{check_name}.diagnostic_field")

            signature = action_signature(action)
            schedule_ref = schedule_by_signature.get(signature)
            schedule_contract = dict_value(dict_value(schedule_ref).get("evidence_contract"))
            if string_list(schedule_contract.get("proof_blockers")) != proof_blockers:
                invalid.append(f"{action_scope}.{check_name}.schedule_contract_proof_blockers")
            task = task_by_signature.get(signature)
            task_contract = dict_value(dict_value(task).get("contract"))
            if string_list(task_contract.get("proof_blockers")) != proof_blockers:
                invalid.append(f"{action_scope}.{check_name}.work_order_contract_proof_blockers")

    return {
        "valid": not invalid,
        "blocker_count": sum(len(checks) for checks in blockers.values()),
        "invalid": invalid,
    }


def validate_final_install_deferred_checks(
    plan: dict[str, Any],
    schedule: dict[str, Any],
    work_order: dict[str, Any],
) -> dict[str, Any]:
    failures = normalized_final_install_failed_device_checks(
        plan.get("final_install_failed_device_checks")
    )
    expected = expected_final_install_deferred_device_checks(failures)
    actual = normalized_final_install_deferred_device_checks(
        plan.get("final_install_deferred_device_checks")
    )
    schedule_deferred, schedule_invalid = normalized_schedule_deferred_device_checks(schedule)
    work_order_deferred = normalized_final_install_deferred_device_checks(
        work_order.get("final_install_deferred_device_checks")
    )
    preflight_action_report = validate_preflight_unblock_actions(
        expected,
        plan,
        schedule,
        work_order,
    )
    expected_check_count = sum(len(report["checks"]) for report in expected.values())
    invalid = list(schedule_invalid) + list(preflight_action_report.get("invalid", []))

    if actual != expected:
        invalid.append("final_install_deferred_device_checks")
    if schedule_deferred != expected:
        invalid.append("agent_runtime_schedule.deferred_device_checks")
    if work_order_deferred != expected:
        invalid.append("agent_work_order.final_install_deferred_device_checks")
    if positive_int_value(work_order.get("deferred_final_install_scope_count")) != len(expected):
        invalid.append("agent_work_order.deferred_final_install_scope_count")
    if positive_int_value(work_order.get("deferred_final_install_check_count")) != expected_check_count:
        invalid.append("agent_work_order.deferred_final_install_check_count")

    return {
        "valid": not invalid,
        "expected": expected,
        "actual": actual,
        "schedule": schedule_deferred,
        "work_order": work_order_deferred,
        "preflight_unblock_actions": preflight_action_report,
        "invalid": invalid,
    }


def validate_agent_action_graph(
    plan: dict[str, Any],
    actions: list[dict[str, Any]],
    schedule: dict[str, Any],
    work_order: dict[str, Any],
) -> dict[str, Any]:
    graph = dict_value(plan.get("agent_action_graph"))
    nodes = [node for node in list_value(graph.get("nodes")) if isinstance(node, dict)]
    edges = [edge for edge in list_value(graph.get("edges")) if isinstance(edge, dict)]
    node_by_id = {
        clean_string(node.get("action_id")): node
        for node in nodes
        if clean_string(node.get("action_id"))
    }
    actions_by_id = {
        clean_string(action.get("action_id")): action
        for action in actions
        if clean_string(action.get("action_id"))
    }
    schedule_by_id = {
        clean_string(action.get("action_id")): batch
        for batch in list_value(schedule.get("batches"))
        if isinstance(batch, dict)
        for action in list_value(batch.get("actions"))
        if isinstance(action, dict) and clean_string(action.get("action_id"))
    }
    task_by_id = {
        clean_string(task.get("action_id")): task
        for task in list_value(work_order.get("action_tasks"))
        if isinstance(task, dict) and clean_string(task.get("action_id"))
    }
    expected_deferred = expected_final_install_deferred_device_checks(
        normalized_final_install_failed_device_checks(plan.get("final_install_failed_device_checks"))
    )
    expected_deferred_by_id: dict[str, dict[str, str]] = {}
    expected_deferred_edges = []
    for scope, report in expected_deferred.items():
        blocked_by_action_id = clean_string(report.get("blocked_by_action_id"))
        checks = string_list(report.get("checks"))
        action_ids = string_list(report.get("deferred_action_ids"))
        for index, action_id in enumerate(action_ids):
            check_name = checks[index] if index < len(checks) else ""
            expected_deferred_by_id[action_id] = {
                "scope": f"final_install:{scope}",
                "key": check_name,
                "blocked_by_action_id": blocked_by_action_id or "",
            }
            expected_deferred_edges.append(
                (
                    blocked_by_action_id or "",
                    action_id,
                    "unblocks_after_adb_preflight",
                )
            )

    current_node_ids = {
        clean_string(node.get("action_id"))
        for node in nodes
        if clean_string(node.get("node_type")) == "current_action"
    }
    deferred_node_ids = {
        clean_string(node.get("action_id"))
        for node in nodes
        if clean_string(node.get("node_type")) == "deferred_final_install_check"
    }
    current_action_ids = set(actions_by_id)
    expected_deferred_ids = set(expected_deferred_by_id)
    edge_signatures = sorted(
        (
            clean_string(edge.get("from_action_id")) or "",
            clean_string(edge.get("to_action_id")) or "",
            clean_string(edge.get("edge_type")) or "",
        )
        for edge in edges
    )
    expected_edge_signatures = sorted(
        (
            action_id,
            to_action_id,
            "unblocks_after_adb_preflight",
        )
        for action_id, action in actions_by_id.items()
        for to_action_id in string_list(action.get("unblocks_action_ids"))
    )
    edge_records = sorted(
        (
            clean_string(edge.get("from_action_id")) or "",
            clean_string(edge.get("to_action_id")) or "",
            clean_string(edge.get("edge_type")) or "",
            clean_string(edge.get("scope")) or "",
            clean_string(edge.get("key")) or "",
        )
        for edge in edges
    )
    expected_edge_records = sorted(
        (
            action_id,
            to_action_id,
            "unblocks_after_adb_preflight",
            clean_string(action.get("scope")) or "",
            clean_string(action.get("key")) or "",
        )
        for action_id, action in actions_by_id.items()
        for to_action_id in string_list(action.get("unblocks_action_ids"))
    )
    missing_deferred_edges = [
        edge for edge in expected_deferred_edges if edge not in edge_signatures
    ]
    edge_node_ref_errors = [
        edge
        for edge in edge_signatures
        if edge[0] not in node_by_id or edge[1] not in node_by_id
    ]
    invalid: list[str] = []
    if graph.get("schema_version") != 1:
        invalid.append("schema_version")
    if graph.get("role") != "agent_action_dependency_graph":
        invalid.append("role")
    if clean_string(graph.get("decision_authority")) != "Agent":
        invalid.append("decision_authority")
    if clean_string(graph.get("watch_role")) != "executor_only":
        invalid.append("watch_role")
    if graph.get("not_just_in_time") is not True:
        invalid.append("not_just_in_time")
    if len(node_by_id) != len(nodes):
        invalid.append("nodes.unique_action_ids")
    if current_node_ids != current_action_ids:
        invalid.append("nodes.current_action_ids")
    if deferred_node_ids != expected_deferred_ids:
        invalid.append("nodes.deferred_action_ids")
    if positive_int_value(graph.get("current_action_count")) != len(current_action_ids):
        invalid.append("current_action_count")
    if positive_int_value(graph.get("deferred_action_count")) != len(expected_deferred_ids):
        invalid.append("deferred_action_count")
    if positive_int_value(graph.get("node_count")) != len(nodes):
        invalid.append("node_count")
    if positive_int_value(graph.get("edge_count")) != len(edges):
        invalid.append("edge_count")
    if edge_signatures != expected_edge_signatures:
        invalid.append("edges")
    if edge_records != expected_edge_records:
        invalid.append("edge_metadata")
    if missing_deferred_edges:
        invalid.append("deferred_edges")
    if edge_node_ref_errors:
        invalid.append("edge_node_refs")

    for action_id, action in actions_by_id.items():
        node = dict_value(node_by_id.get(action_id))
        batch = dict_value(schedule_by_id.get(action_id))
        task = dict_value(task_by_id.get(action_id))
        route = dict_value(task.get("agent_skill_route"))
        if not node:
            invalid.append(f"{action_id}.node_missing")
            continue
        if clean_string(node.get("scope")) != clean_string(action.get("scope")):
            invalid.append(f"{action_id}.scope")
        if clean_string(node.get("key")) != clean_string(action.get("key")):
            invalid.append(f"{action_id}.key")
        if clean_string(node.get("status")) != clean_string(action.get("status")):
            invalid.append(f"{action_id}.status")
        if clean_string(node.get("batch_id")) != clean_string(batch.get("id")):
            invalid.append(f"{action_id}.batch_id")
        if positive_int_value(node.get("batch_priority")) != positive_int_value(batch.get("priority")):
            invalid.append(f"{action_id}.batch_priority")
        if clean_string(node.get("cadence")) != clean_string(batch.get("cadence")):
            invalid.append(f"{action_id}.cadence")
        if sorted(string_list(node.get("skill_ids"))) != sorted(string_list(route.get("skill_ids"))):
            invalid.append(f"{action_id}.skill_ids")
        if sorted(string_list(node.get("directive_feedback_keys"))) != sorted(
            string_list(route.get("directive_feedback_keys"))
        ):
            invalid.append(f"{action_id}.directive_feedback_keys")
        if string_list(node.get("unblocks_action_ids")) != string_list(action.get("unblocks_action_ids")):
            invalid.append(f"{action_id}.unblocks_action_ids")

    for action_id, expected in expected_deferred_by_id.items():
        node = dict_value(node_by_id.get(action_id))
        if not node:
            invalid.append(f"{action_id}.deferred_node_missing")
            continue
        if clean_string(node.get("scope")) != expected["scope"]:
            invalid.append(f"{action_id}.deferred_scope")
        if clean_string(node.get("key")) != expected["key"]:
            invalid.append(f"{action_id}.deferred_key")
        if string_list(node.get("blocked_by_action_ids")) != [expected["blocked_by_action_id"]]:
            invalid.append(f"{action_id}.blocked_by_action_ids")
        if clean_string(node.get("status")) != "failed":
            invalid.append(f"{action_id}.deferred_status")
        if clean_string(node.get("batch_id")) != "final_install_runtime_proof":
            invalid.append(f"{action_id}.deferred_batch_id")
        if clean_string(node.get("cadence")) != "after_adb_preflight":
            invalid.append(f"{action_id}.deferred_cadence")

    return {
        "valid": not invalid,
        "node_count": len(nodes),
        "edge_count": len(edges),
        "current_action_count": len(current_action_ids),
        "deferred_action_count": len(expected_deferred_ids),
        "invalid": invalid,
    }


def validate_agent_skill_execution_plan(
    plan: dict[str, Any],
    actions: list[dict[str, Any]],
    work_order: dict[str, Any],
    graph: dict[str, Any],
) -> dict[str, Any]:
    skill_plan = dict_value(plan.get("agent_skill_execution_plan"))
    invocations = [
        invocation
        for invocation in list_value(skill_plan.get("skill_invocations"))
        if isinstance(invocation, dict)
    ]
    routes = [
        route for route in list_value(work_order.get("agent_skill_routes")) if isinstance(route, dict)
    ]
    tasks = [task for task in list_value(work_order.get("action_tasks")) if isinstance(task, dict)]
    graph_edges = [edge for edge in list_value(graph.get("edges")) if isinstance(edge, dict)]
    task_by_id = {
        clean_string(task.get("action_id")): task
        for task in tasks
        if clean_string(task.get("action_id"))
    }
    route_by_skill = {
        clean_string(route.get("skill_id")): route
        for route in routes
        if clean_string(route.get("skill_id"))
    }
    invocation_by_skill = {
        clean_string(invocation.get("skill_id")): invocation
        for invocation in invocations
        if clean_string(invocation.get("skill_id"))
    }
    invocation_skill_id_values = [
        clean_string(invocation.get("skill_id"))
        for invocation in invocations
    ]
    action_ids = {
        clean_string(action.get("action_id"))
        for action in actions
        if isinstance(action, dict) and clean_string(action.get("action_id"))
    }
    route_skill_ids = set(route_by_skill)
    invocation_skill_ids = set(invocation_by_skill)
    invocation_ids_unique = (
        len(invocation_skill_id_values) == len(invocations)
        and all(skill_id is not None for skill_id in invocation_skill_id_values)
        and len(invocation_skill_ids) == len(invocation_skill_id_values)
    )
    expected_covered_action_ids = sorted(
        {
            action_id
            for route in routes
            for action_id in string_list(route.get("action_ids"))
        }
    )
    expected_deferred_action_ids = sorted(
        {
            action_id
            for task in tasks
            for action_id in string_list(task.get("unblocks_action_ids"))
        } |
        {
            clean_string(edge.get("to_action_id")) or ""
            for edge in graph_edges
            if clean_string(edge.get("to_action_id"))
        }
    )
    expected_deferred_action_ids = [action_id for action_id in expected_deferred_action_ids if action_id]
    expected_action_ref_count = sum(
        len(string_list(route.get("action_ids")))
        for route in routes
    )
    expected_deferred_action_ref_count = 0
    for route in routes:
        route_action_ids = string_list(route.get("action_ids"))
        route_tasks = [dict_value(task_by_id.get(action_id)) for action_id in route_action_ids]
        route_edges = [
            edge for edge in graph_edges if clean_string(edge.get("from_action_id")) in route_action_ids
        ]
        route_deferred_ids = sorted(
            {
                action_id
                for task in route_tasks
                for action_id in string_list(task.get("unblocks_action_ids"))
            } |
            {
                clean_string(edge.get("to_action_id")) or ""
                for edge in route_edges
                if clean_string(edge.get("to_action_id"))
            }
        )
        expected_deferred_action_ref_count += len(
            [action_id for action_id in route_deferred_ids if action_id]
        )
    invalid: list[str] = []
    if skill_plan.get("schema_version") != 1:
        invalid.append("schema_version")
    if skill_plan.get("role") != "agent_skill_execution_plan":
        invalid.append("role")
    if clean_string(skill_plan.get("decision_authority")) != "Agent":
        invalid.append("decision_authority")
    if clean_string(skill_plan.get("watch_role")) != "executor_only":
        invalid.append("watch_role")
    if clean_string(skill_plan.get("control_plane")) != "Drive":
        invalid.append("control_plane")
    if skill_plan.get("not_just_in_time") is not True:
        invalid.append("not_just_in_time")
    if skill_plan.get("source_plan_role") != plan.get("role"):
        invalid.append("source_plan_role")
    if skill_plan.get("source_plan_status") != (plan.get("status") or plan.get("overall_status")):
        invalid.append("source_plan_status")
    if skill_plan.get("source_action_graph_role") != graph.get("role"):
        invalid.append("source_action_graph_role")
    if positive_int_value(skill_plan.get("source_action_graph_node_count")) != positive_int_value(graph.get("node_count")):
        invalid.append("source_action_graph_node_count")
    if positive_int_value(skill_plan.get("source_action_graph_edge_count")) != positive_int_value(graph.get("edge_count")):
        invalid.append("source_action_graph_edge_count")
    if route_skill_ids != invocation_skill_ids:
        invalid.append("skill_invocations.skill_ids")
    if not invocation_ids_unique:
        invalid.append("skill_invocations.unique_skill_ids")
    if positive_int_value(skill_plan.get("skill_invocation_count")) != len(invocations):
        invalid.append("skill_invocation_count")
    if len(invocations) != len(routes):
        invalid.append("skill_invocation_count.route_count")
    if sorted(string_list(skill_plan.get("skill_ids"))) != sorted(route_skill_ids):
        invalid.append("skill_ids")
    if string_list(skill_plan.get("covered_action_ids")) != expected_covered_action_ids:
        invalid.append("covered_action_ids")
    if positive_int_value(skill_plan.get("covered_action_count")) != len(expected_covered_action_ids):
        invalid.append("covered_action_count")
    if set(expected_covered_action_ids) != action_ids:
        invalid.append("covered_action_ids.required_actions")
    if string_list(skill_plan.get("deferred_action_ids")) != expected_deferred_action_ids:
        invalid.append("deferred_action_ids")
    if positive_int_value(skill_plan.get("deferred_action_count")) != len(expected_deferred_action_ids):
        invalid.append("deferred_action_count")
    if positive_int_value(skill_plan.get("action_ref_count")) != expected_action_ref_count:
        invalid.append("action_ref_count")
    if positive_int_value(skill_plan.get("deferred_action_ref_count")) != expected_deferred_action_ref_count:
        invalid.append("deferred_action_ref_count")

    for skill_id, route in route_by_skill.items():
        invocation = dict_value(invocation_by_skill.get(skill_id))
        if not invocation:
            invalid.append(f"{skill_id}.invocation_missing")
            continue
        route_action_ids = string_list(route.get("action_ids"))
        route_tasks = [dict_value(task_by_id.get(action_id)) for action_id in route_action_ids]
        expected_edges = [
            edge for edge in graph_edges if clean_string(edge.get("from_action_id")) in route_action_ids
        ]
        expected_edge_signatures = sorted(edge_signature(edge) for edge in expected_edges)
        invocation_edge_signatures = sorted(
            edge_signature(edge)
            for edge in list_value(invocation.get("dependency_edges"))
            if isinstance(edge, dict)
        )
        expected_deferred_ids = sorted(
            {
                action_id
                for task in route_tasks
                for action_id in string_list(task.get("unblocks_action_ids"))
            } |
            {
                clean_string(edge.get("to_action_id")) or ""
                for edge in expected_edges
                if clean_string(edge.get("to_action_id"))
            }
        )
        expected_deferred_ids = [action_id for action_id in expected_deferred_ids if action_id]
        expected_event_types = sorted(
            {
                event
                for task in route_tasks
                for event in string_list(dict_value(task.get("contract")).get("event_types"))
            }
        )
        expected_required_fields = sorted(
            {
                field
                for task in route_tasks
                for field in string_list(dict_value(task.get("contract")).get("required_fields"))
            }
        )
        expected_success_criteria = sorted(
            {
                criterion
                for task in route_tasks
                for criterion in string_list(dict_value(task.get("contract")).get("success_criteria"))
            }
        )
        expected_batch_ids = sorted(
            {
                clean_string(task.get("batch_id")) or ""
                for task in route_tasks
                if clean_string(task.get("batch_id"))
            }
        )
        expected_watch_labels = sorted(
            {
                str(dict_value(task.get("contract")).get("watch_label"))
                for task in route_tasks
                if dict_value(task.get("contract")).get("watch_label")
            } |
            {
                str(task.get("scope")).split(":", 1)[1]
                for task in route_tasks
                if str(task.get("scope") or "").startswith("watch:")
            }
        )
        if invocation.get("schema_version") != 1:
            invalid.append(f"{skill_id}.schema_version")
        if clean_string(invocation.get("decision_authority")) != "Agent":
            invalid.append(f"{skill_id}.decision_authority")
        if clean_string(invocation.get("watch_role")) != "executor_only":
            invalid.append(f"{skill_id}.watch_role")
        if clean_string(invocation.get("control_plane")) != "Drive":
            invalid.append(f"{skill_id}.control_plane")
        if clean_string(invocation.get("cadence")) != clean_string(route.get("cadence")):
            invalid.append(f"{skill_id}.cadence")
        if invocation.get("not_just_in_time") is not True:
            invalid.append(f"{skill_id}.not_just_in_time")
        if string_list(invocation.get("action_ids")) != route_action_ids:
            invalid.append(f"{skill_id}.action_ids")
        if positive_int_value(invocation.get("action_count")) != len(route_action_ids):
            invalid.append(f"{skill_id}.action_count")
        if string_list(invocation.get("deferred_action_ids")) != expected_deferred_ids:
            invalid.append(f"{skill_id}.deferred_action_ids")
        if invocation_edge_signatures != expected_edge_signatures:
            invalid.append(f"{skill_id}.dependency_edges")
        if string_list(invocation.get("batch_ids")) != expected_batch_ids:
            invalid.append(f"{skill_id}.batch_ids")
        if string_list(invocation.get("watch_labels")) != expected_watch_labels:
            invalid.append(f"{skill_id}.watch_labels")
        if string_list(invocation.get("scope_items")) != string_list(route.get("scope_items")):
            invalid.append(f"{skill_id}.scope_items")
        if string_list(invocation.get("directive_feedback_keys")) != string_list(route.get("directive_feedback_keys")):
            invalid.append(f"{skill_id}.directive_feedback_keys")
        if string_list(invocation.get("input_event_types")) != expected_event_types:
            invalid.append(f"{skill_id}.input_event_types")
        if string_list(invocation.get("required_fields")) != expected_required_fields:
            invalid.append(f"{skill_id}.required_fields")
        if string_list(invocation.get("success_criteria")) != expected_success_criteria:
            invalid.append(f"{skill_id}.success_criteria")
        if not skill_execution_output_contract_valid(dict_value(invocation.get("output_contract"))):
            invalid.append(f"{skill_id}.output_contract")
        if not skill_execution_action_tasks_match(invocation, route_tasks):
            invalid.append(f"{skill_id}.action_tasks")

    return {
        "valid": not invalid,
        "skill_invocation_count": len(invocations),
        "covered_action_count": len(expected_covered_action_ids),
        "deferred_action_count": len(expected_deferred_action_ids),
        "skill_ids": sorted(route_skill_ids),
        "invocation_ids_unique": invocation_ids_unique,
        "invalid": invalid,
    }


def edge_signature(edge: dict[str, Any]) -> tuple[str, str, str]:
    return (
        clean_string(edge.get("from_action_id")) or "",
        clean_string(edge.get("to_action_id")) or "",
        clean_string(edge.get("edge_type")) or "",
    )


def skill_execution_output_contract_valid(contract: dict[str, Any]) -> bool:
    payload_properties = set(string_list(contract.get("payload_properties")))
    must_emit = set(string_list(contract.get("must_emit")))
    must_not = set(string_list(contract.get("must_not")))
    limits = " ".join(string_list(contract.get("watch_executor_limits"))).lower()
    return (
        contract.get("schema_version") == 1
        and clean_string(contract.get("control_plane")) == "Drive"
        and clean_string(contract.get("decision_authority")) == "Agent"
        and clean_string(contract.get("watch_role")) == "executor_only"
        and clean_string(contract.get("executor_boundary")) == "execute_agent_with_jit_overlay_and_safety_feedback"
        and {
            "decision_authority=Agent",
            "watch_role=executor_only",
            "control_plane=Drive",
            "executor_boundary=execute_agent_with_jit_overlay_and_safety_feedback",
            "standing_directives",
            "feedback_key",
            "visible_watchface_lines",
        }.issubset(payload_properties)
        and {
            "agent_face_payload_or_evidence_request",
            "standing_directives",
            "feedback_key",
            "visible_watchface_lines_or_collection_focus",
        }.issubset(must_emit)
        and {
            "stop_or_duty_cycle_microphone",
            "hard_code_background_image",
            "treat_stale_export_as_final_proof",
        }.issubset(must_not)
        and "microphone" in limits
        and "duty" in limits
        and "background" in limits
        and "overlay" in limits
    )


def skill_execution_action_tasks_match(
    invocation: dict[str, Any],
    tasks: list[dict[str, Any]],
) -> bool:
    summaries = [
        summary for summary in list_value(invocation.get("action_tasks")) if isinstance(summary, dict)
    ]
    if [clean_string(summary.get("action_id")) for summary in summaries] != [
        clean_string(task.get("action_id")) for task in tasks
    ]:
        return False
    for summary, task in zip(summaries, tasks):
        contract = dict_value(task.get("contract"))
        if clean_string(summary.get("action_id")) != clean_string(task.get("action_id")):
            return False
        for key in ("scope", "key", "status", "batch_id", "cadence"):
            if clean_string(summary.get(key)) != clean_string(task.get(key)):
                return False
        for key in ("event_types", "required_fields", "success_criteria", "unblocks_action_ids"):
            if string_list(summary.get(key)) != string_list(contract.get(key) if key != "unblocks_action_ids" else task.get(key)):
                return False
        if task.get("phase") and clean_string(summary.get("phase")) != clean_string(task.get("phase")):
            return False
    return len(summaries) == len(tasks)


def validate_preflight_unblock_actions(
    expected_deferred: dict[str, dict[str, Any]],
    plan: dict[str, Any],
    schedule: dict[str, Any],
    work_order: dict[str, Any],
) -> dict[str, Any]:
    actions_by_id = {
        clean_string(action.get("action_id")): action
        for action in list_value(plan.get("required_actions"))
        if isinstance(action, dict)
    }
    schedule_by_id = {
        clean_string(action.get("action_id")): action
        for batch in list_value(schedule.get("batches"))
        if isinstance(batch, dict)
        for action in list_value(batch.get("actions"))
        if isinstance(action, dict)
    }
    task_by_id = {
        clean_string(task.get("action_id")): task
        for task in list_value(work_order.get("action_tasks"))
        if isinstance(task, dict)
    }
    invalid: list[str] = []
    for scope, report in expected_deferred.items():
        blocked_by_action_id = clean_string(report.get("blocked_by_action_id"))
        checks = string_list(report.get("checks"))
        deferred_action_ids = string_list(report.get("deferred_action_ids"))
        for source_name, source in (
            ("required_actions", actions_by_id.get(blocked_by_action_id)),
            ("agent_runtime_schedule", schedule_by_id.get(blocked_by_action_id)),
            ("agent_work_order", task_by_id.get(blocked_by_action_id)),
        ):
            source_value = dict_value(source)
            if not source_value:
                invalid.append(f"{scope}.{source_name}.preflight_action_missing")
                continue
            if string_list(source_value.get("unblocks_checks")) != checks:
                invalid.append(f"{scope}.{source_name}.unblocks_checks")
            if string_list(source_value.get("unblocks_action_ids")) != deferred_action_ids:
                invalid.append(f"{scope}.{source_name}.unblocks_action_ids")
            if positive_int_value(source_value.get("blocked_check_count")) != len(checks):
                invalid.append(f"{scope}.{source_name}.blocked_check_count")
    return {
        "valid": not invalid,
        "scope_count": len(expected_deferred),
        "invalid": invalid,
    }


def expected_final_install_deferred_device_checks(
    failures: dict[str, list[str]]
) -> dict[str, dict[str, Any]]:
    expected = {}
    for scope, checks in failures.items():
        if scope == "pipeline":
            continue
        preflight_blocker = final_install_preflight_blocker(checks)
        if not preflight_blocker:
            continue
        deferred_checks = final_install_deferred_checks(checks)
        if deferred_checks:
            expected[str(scope)] = {
                "blocked_by": preflight_blocker,
                "blocked_by_action_id": final_install_action_id(scope, preflight_blocker),
                "checks": deferred_checks,
                "deferred_action_ids": [
                    final_install_action_id(scope, check)
                    for check in deferred_checks
                ],
            }
    return expected


def normalized_final_install_failed_device_checks(value: Any) -> dict[str, list[str]]:
    return {
        str(scope): string_list(checks)
        for scope, checks in dict_value(value).items()
        if string_list(checks)
    }


def normalized_final_install_deferred_device_checks(value: Any) -> dict[str, dict[str, Any]]:
    normalized: dict[str, dict[str, Any]] = {}
    for scope, report_value in dict_value(value).items():
        report = dict_value(report_value)
        blocked_by = clean_string(report.get("blocked_by"))
        blocked_by_action_id = clean_string(report.get("blocked_by_action_id"))
        checks = string_list(report.get("checks"))
        deferred_action_ids = string_list(report.get("deferred_action_ids"))
        if blocked_by and blocked_by_action_id and checks and deferred_action_ids:
            normalized[str(scope)] = {
                "blocked_by": blocked_by,
                "blocked_by_action_id": blocked_by_action_id,
                "checks": checks,
                "deferred_action_ids": deferred_action_ids,
            }
    return normalized


def normalized_schedule_deferred_device_checks(
    schedule: dict[str, Any]
) -> tuple[dict[str, dict[str, Any]], list[str]]:
    normalized: dict[str, dict[str, Any]] = {}
    invalid: list[str] = []
    for batch in list_value(schedule.get("batches")):
        if not isinstance(batch, dict):
            continue
        batch_id = clean_string(batch.get("id"))
        for report in list_value(batch.get("deferred_device_checks")):
            if not isinstance(report, dict):
                invalid.append(f"{batch_id or 'unknown'}.deferred_device_checks.item")
                continue
            scope = clean_string(report.get("scope"))
            blocked_by = clean_string(report.get("blocked_by"))
            blocked_by_action_id = clean_string(report.get("blocked_by_action_id"))
            checks = string_list(report.get("checks"))
            deferred_action_ids = string_list(report.get("deferred_action_ids"))
            if not scope or not blocked_by or not blocked_by_action_id or not checks or not deferred_action_ids:
                invalid.append(f"{batch_id or 'unknown'}.deferred_device_checks.shape")
                continue
            if batch_id != "adb_preflight_recovery":
                invalid.append(f"{scope}.deferred_device_checks.batch")
            if scope in normalized:
                invalid.append(f"{scope}.deferred_device_checks.duplicate")
            if positive_int_value(report.get("deferred_check_count")) != len(checks):
                invalid.append(f"{scope}.deferred_device_checks.count")
            if len(deferred_action_ids) != len(checks):
                invalid.append(f"{scope}.deferred_device_checks.action_id_count")
            normalized[scope] = {
                "blocked_by": blocked_by,
                "blocked_by_action_id": blocked_by_action_id,
                "checks": checks,
                "deferred_action_ids": deferred_action_ids,
            }
    return normalized, invalid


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


def normalized_final_install_proof_blockers(value: Any) -> dict[str, dict[str, list[str]]]:
    normalized: dict[str, dict[str, list[str]]] = {}
    for scope, checks_value in dict_value(value).items():
        checks = {
            str(check): string_list(blockers)
            for check, blockers in dict_value(checks_value).items()
            if string_list(blockers)
        }
        if checks:
            normalized[str(scope)] = checks
    return normalized


def first_action(actions: list[dict[str, Any]], scope: str, key: str) -> dict[str, Any] | None:
    for action in actions:
        if clean_string(action.get("scope")) == scope and clean_string(action.get("key")) == key:
            return action
    return None


def validate_agent_work_order(
    plan: dict[str, Any],
    actions: list[dict[str, Any]],
    schedule: dict[str, Any],
) -> dict[str, Any]:
    work_order = dict_value(plan.get("agent_work_order"))
    tasks = [task for task in list_value(work_order.get("action_tasks")) if isinstance(task, dict)]
    batches = [batch for batch in list_value(schedule.get("batches")) if isinstance(batch, dict)]
    regular_cycle = dict_value(work_order.get("regular_cycle_contract"))
    task_actions_match = sorted(action_signature(task) for task in tasks) == sorted(
        action_signature(action) for action in actions
    )
    task_action_ids = [clean_string(task.get("action_id")) for task in tasks]
    action_ids = [clean_string(action.get("action_id")) for action in actions]
    task_action_ids_match = (
        len(task_action_ids) == len(tasks)
        and None not in task_action_ids
        and sorted(task_action_ids) == sorted(action_ids)
        and all(action_id_valid(task) for task in tasks)
    )
    task_contracts_valid = all(work_order_task_contract_valid(task) for task in tasks)
    action_batch = {
        action_signature(action): clean_string(batch.get("id"))
        for batch in batches
        for action in list_value(batch.get("actions"))
        if isinstance(action, dict)
    }
    task_batches_match = all(
        action_batch.get(action_signature(task)) == clean_string(task.get("batch_id"))
        for task in tasks
    )
    expected_event_types = sorted(
        {
            event
            for action in actions
            for event in string_list(dict_value(action.get("evidence_contract")).get("event_types"))
        }
    )
    if dict_value(plan.get("agent_drive_dispatch_plan")):
        expected_event_types = sorted(set(expected_event_types) | {"agent_drive_dispatch_manifest"})
    field_proof = dict_value(plan.get("field_proof_requirements"))
    expected_field_proof_event_types = sorted(string_list(field_proof.get("event_types")))
    expected_field_proof_ids = string_list(field_proof.get("requirement_ids"))
    expected_field_proof_required_fields = sorted(string_list(field_proof.get("required_fields")))
    expected_event_types = sorted(set(expected_event_types) | set(expected_field_proof_event_types))
    expected_feedback_keys = sorted(
        {
            key
            for action in actions
            for key in string_list(dict_value(action.get("evidence_contract")).get("feedback_keys"))
        }
    )
    payload_properties = set(string_list(regular_cycle.get("required_payload_properties")))
    watch_limits = " ".join(string_list(regular_cycle.get("watch_executor_limits"))).lower()
    batch_summary_match = positive_int_value(work_order.get("schedule_batch_count")) == len(batches)
    skill_route_report = validate_work_order_skill_routes(work_order, tasks)
    field_proof_summary_match = (
        positive_int_value(work_order.get("field_proof_requirement_count")) == len(expected_field_proof_ids)
        and positive_int_value(work_order.get("field_proof_required_field_count"))
        == len(expected_field_proof_required_fields)
        and string_list(regular_cycle.get("field_proof_requirement_ids")) == expected_field_proof_ids
        and sorted(string_list(regular_cycle.get("field_proof_event_types"))) == expected_field_proof_event_types
        and sorted(string_list(regular_cycle.get("field_proof_required_fields")))
        == expected_field_proof_required_fields
    )
    valid = (
        work_order.get("schema_version") == 1
        and work_order.get("role") == "agent_regular_cycle_work_order"
        and clean_string(work_order.get("decision_authority")) == "Agent"
        and clean_string(work_order.get("watch_role")) == "executor_only"
        and clean_string(work_order.get("control_plane")) == "Drive"
        and bool(work_order.get("not_just_in_time"))
        and work_order.get("source_plan_role") == plan.get("role")
        and work_order.get("source_plan_status") == (plan.get("status") or plan.get("overall_status"))
        and positive_int_value(work_order.get("source_required_action_count")) == len(actions)
        and positive_int_value(work_order.get("action_task_count")) == len(tasks)
        and task_actions_match
        and task_action_ids_match
        and task_contracts_valid
        and task_batches_match
        and batch_summary_match
        and field_proof_summary_match
        and clean_string(regular_cycle.get("output_control_plane")) == "Drive"
        and sorted(string_list(regular_cycle.get("inputs"))) == expected_event_types
        and sorted(string_list(regular_cycle.get("feedback_keys"))) == expected_feedback_keys
        and {
            "decision_authority=Agent",
            "watch_role=executor_only",
            "control_plane=Drive",
            "executor_boundary=execute_agent_with_jit_overlay_and_safety_feedback",
            "standing_directives",
            "feedback_key",
            "visible_watchface_lines",
        }.issubset(payload_properties)
        and "microphone" in watch_limits
        and "duty" in watch_limits
        and "overlay" in watch_limits
        and skill_route_report["valid"]
    )
    return {
        "valid": valid,
        "action_task_count": len(tasks),
        "source_required_action_count": work_order.get("source_required_action_count"),
        "schedule_batch_count": work_order.get("schedule_batch_count"),
        "task_actions_match": task_actions_match,
        "task_action_ids_match": task_action_ids_match,
        "task_contracts_valid": task_contracts_valid,
        "task_batches_match": task_batches_match,
        "event_type_count": len(expected_event_types),
        "feedback_key_count": len(expected_feedback_keys),
        "field_proof_summary_match": field_proof_summary_match,
        "field_proof_requirement_count": len(expected_field_proof_ids),
        "field_proof_required_field_count": len(expected_field_proof_required_fields),
        "skill_route": skill_route_report,
    }


def work_order_task_contract_valid(task: dict[str, Any]) -> bool:
    contract = dict_value(task.get("contract"))
    action = {
        "action_id": task.get("action_id"),
        "scope": task.get("scope"),
        "key": task.get("key"),
        "status": task.get("status"),
        "action": task.get("action"),
        "evidence_contract": contract,
    }
    return (
        clean_string(task.get("batch_id")) is not None
        and positive_int_value(task.get("batch_priority")) is not None
        and clean_string(task.get("cadence")) is not None
        and action_evidence_contract_valid(action)
    )


def validate_work_order_skill_routes(
    work_order: dict[str, Any],
    tasks: list[dict[str, Any]],
) -> dict[str, Any]:
    valid_skill_ids = set(agent_handoff.REQUIRED_AGENT_SKILL_IDS)
    valid_scope_items = set(agent_handoff.REQUIRED_AGENT_SCOPE_ITEMS)
    task_skill_ids: set[str] = set()
    task_directive_keys: set[str] = set()
    task_route_counts: dict[str, int] = {}
    task_route_action_ids: dict[str, set[str]] = {}
    task_route_scope_items: dict[str, set[str]] = {}
    task_route_directive_keys: dict[str, set[str]] = {}
    invalid_tasks = []
    for task in tasks:
        route = dict_value(task.get("agent_skill_route"))
        skill_ids = set(string_list(route.get("skill_ids")))
        scope_items = set(string_list(route.get("scope_items")))
        directive_keys = set(string_list(route.get("directive_feedback_keys")))
        action_id = clean_string(task.get("action_id"))
        task_valid = (
            route.get("schema_version") == 1
            and clean_string(route.get("decision_authority")) == "Agent"
            and clean_string(route.get("watch_role")) == "executor_only"
            and clean_string(route.get("cadence")) == "regular_drive_payload_cycle"
            and route.get("not_just_in_time") is True
            and action_id is not None
            and bool(skill_ids)
            and not (skill_ids - valid_skill_ids)
            and bool(scope_items)
            and not (scope_items - valid_scope_items)
            and bool(directive_keys)
            and all(key.startswith("directive-") for key in directive_keys)
        )
        if not task_valid:
            invalid_tasks.append(action_signature(task))
        task_skill_ids.update(skill_ids)
        task_directive_keys.update(directive_keys)
        for skill_id in skill_ids:
            task_route_counts[skill_id] = task_route_counts.get(skill_id, 0) + 1
            if action_id is not None:
                task_route_action_ids.setdefault(skill_id, set()).add(action_id)
            task_route_scope_items.setdefault(skill_id, set()).update(scope_items)
            task_route_directive_keys.setdefault(skill_id, set()).update(directive_keys)

    aggregate_skill_ids = set(string_list(dict_value(work_order.get("regular_cycle_contract")).get("skill_ids")))
    aggregate_directive_keys = set(
        string_list(dict_value(work_order.get("regular_cycle_contract")).get("directive_feedback_keys"))
    )
    skill_routes = [
        route for route in list_value(work_order.get("agent_skill_routes")) if isinstance(route, dict)
    ]
    route_id_values = [clean_string(route.get("skill_id")) for route in skill_routes]
    route_ids = {skill_id for skill_id in route_id_values if skill_id}
    route_ids_unique = (
        len(route_id_values) == len(skill_routes)
        and all(skill_id is not None for skill_id in route_id_values)
        and len(route_ids) == len(route_id_values)
    )
    route_counts_match = True
    invalid_aggregate_routes = []
    for route in skill_routes:
        skill_id = clean_string(route.get("skill_id"))
        scope_items = set(string_list(route.get("scope_items")))
        directive_keys = set(string_list(route.get("directive_feedback_keys")))
        action_ids = set(string_list(route.get("action_ids")))
        expected_scope_items = task_route_scope_items.get(skill_id or "", set())
        expected_directive_keys = task_route_directive_keys.get(skill_id or "", set())
        route_valid = (
            skill_id in task_skill_ids
            and clean_string(route.get("decision_authority")) == "Agent"
            and clean_string(route.get("watch_role")) == "executor_only"
            and clean_string(route.get("cadence")) == "regular_drive_payload_cycle"
            and route.get("not_just_in_time") is True
            and positive_int_value(route.get("action_task_count")) == task_route_counts.get(skill_id)
            and action_ids == task_route_action_ids.get(skill_id, set())
            and scope_items == expected_scope_items
            and not (scope_items - valid_scope_items)
            and directive_keys == expected_directive_keys
            and all(key.startswith("directive-") for key in directive_keys)
        )
        if not route_valid:
            invalid_aggregate_routes.append(skill_id or "missing")
            route_counts_match = False

    aggregate_match = (
        aggregate_skill_ids == task_skill_ids
        and aggregate_directive_keys == task_directive_keys
        and route_ids == task_skill_ids
        and route_ids_unique
        and len(skill_routes) == len(task_skill_ids)
        and positive_int_value(work_order.get("skill_route_count")) == len(task_skill_ids)
    )
    valid = (
        not invalid_tasks
        and aggregate_match
        and route_counts_match
        and not (aggregate_skill_ids - valid_skill_ids)
    )
    return {
        "valid": valid,
        "task_skill_ids": sorted(task_skill_ids),
        "task_directive_feedback_keys": sorted(task_directive_keys),
        "aggregate_skill_ids": sorted(aggregate_skill_ids),
        "aggregate_directive_feedback_keys": sorted(aggregate_directive_keys),
        "skill_route_count": work_order.get("skill_route_count"),
        "invalid_task_count": len(invalid_tasks),
        "invalid_aggregate_routes": invalid_aggregate_routes,
        "aggregate_match": aggregate_match,
        "route_counts_match": route_counts_match,
        "route_action_ids_match": not invalid_aggregate_routes,
        "route_ids_unique": route_ids_unique,
    }


def action_signature(action: dict[str, Any]) -> tuple[str, str, str, str]:
    return (
        str(action.get("scope") or ""),
        str(action.get("key") or ""),
        str(action.get("status") or ""),
        str(action.get("action") or ""),
    )


def action_id_valid(action: dict[str, Any]) -> bool:
    action_id = clean_string(action.get("action_id"))
    return action_id is not None and action_id == action_id_for_action(action)


def action_id_for_action(action: dict[str, Any]) -> str:
    return "action__" + "__".join(
        slug_component(action.get(key))
        for key in ("scope", "key", "status")
    )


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


def action_contract_signature(action: dict[str, Any]) -> tuple[str, str, str, str, str]:
    contract = dict_value(action.get("evidence_contract"))
    return action_signature(action) + (
        json.dumps(contract, sort_keys=True, separators=(",", ":")),
    )


def action_evidence_contract_valid(action: dict[str, Any]) -> bool:
    if not action_id_valid(action):
        return False
    scope = clean_string(action.get("scope")) or ""
    key = clean_string(action.get("key"))
    status = clean_string(action.get("status"))
    contract = dict_value(action.get("evidence_contract"))
    if scope == "dashboard":
        return dashboard_contract_valid(contract, key, status)
    if scope.startswith("watch:"):
        expected_label = scope.split(":", 1)[1]
        return watch_contract_valid(
            contract,
            key,
            expected_label,
            clean_string(contract.get("watch_family")),
            status,
        )
    if scope.startswith("final_install:"):
        return final_install_contract_valid(contract, scope, key, status)
    if scope == "completion_audit":
        return completion_requirement_contract_valid(contract, key, status)
    return (
        base_evidence_contract_valid(contract)
        and clean_string(contract.get("scope")) == scope
        and clean_string(contract.get("key")) == key
        and clean_string(contract.get("status")) == status
    )


def dashboard_contract_valid(
    contract: dict[str, Any],
    item_id: str | None,
    status: str | None,
) -> bool:
    return (
        base_evidence_contract_valid(contract)
        and clean_string(contract.get("item_id")) == item_id
        and clean_string(contract.get("status")) == status
        and bool(string_list(contract.get("affected_watches")))
        and bool(string_list(contract.get("feedback_keys")))
    )


def completion_requirement_contract_valid(
    contract: dict[str, Any],
    requirement_id: str | None,
    status: str | None,
) -> bool:
    return (
        base_evidence_contract_valid(contract)
        and clean_string(contract.get("requirement_id")) == requirement_id
        and clean_string(contract.get("status")) == status
    )


def final_install_contract_valid(
    contract: dict[str, Any],
    scope: str | None,
    check_name: str | None,
    status: str | None,
) -> bool:
    expected_scope = scope.split(":", 1)[1] if scope and ":" in scope else scope
    return (
        base_evidence_contract_valid(contract)
        and clean_string(contract.get("final_install_scope")) == expected_scope
        and clean_string(contract.get("check")) == check_name
        and clean_string(contract.get("status")) == status
    )


def watch_contract_valid(
    contract: dict[str, Any],
    check_name: str | None,
    label: str | None,
    family: str | None,
    status: str | None,
) -> bool:
    return (
        base_evidence_contract_valid(contract)
        and clean_string(contract.get("check")) == check_name
        and clean_string(contract.get("status")) == status
        and clean_string(contract.get("watch_label")) == label
        and clean_string(contract.get("watch_family")) == family
    )


def base_evidence_contract_valid(contract: dict[str, Any]) -> bool:
    return (
        contract.get("schema_version") == 1
        and clean_string(contract.get("decision_authority")) == "Agent"
        and clean_string(contract.get("watch_role")) == "executor_only"
        and clean_string(contract.get("drive_target")) is not None
        and bool(string_list(contract.get("event_types")))
        and bool(string_list(contract.get("required_fields")))
        and bool(string_list(contract.get("success_criteria")))
    )


def verify_field_protocol(
    manifest: dict[str, Any],
    manifest_dir: Path,
    failures: list[str],
    checks: dict[str, Any],
) -> None:
    path = resolve_path(dict_value(manifest.get("field_protocol")).get("path"), manifest_dir)
    protocol_path = None
    protocol_base = None
    if path is not None:
        protocol_path = agent_field_protocol.protocol_json_path(path)
        protocol_base = path if path.is_dir() else path.parent
    protocol = read_json(protocol_path, failures, "field_protocol") if protocol_path else None
    validation = (
        agent_field_protocol.validate_protocol(
            protocol,
            protocol_base,
            require_payload_files=True,
        )
        if isinstance(protocol, dict)
        else {"valid": False, "failures": ["field_protocol missing"], "warnings": []}
    )
    checks["field_protocol_validation"] = validation
    check(
        checks,
        failures,
        "field_protocol_replay",
        bool(validation.get("valid")),
        "field protocol must pass strict Agent field protocol validation with payload files",
    )


def replay_install_evidence_for_archive(
    install: dict[str, Any],
    pipeline_archive_path: Path | None,
    pipeline_matrix_path: Path | None,
) -> dict[str, Any]:
    if pipeline_archive_path is None and pipeline_matrix_path is None:
        return install
    replay = json.loads(json.dumps(install))
    if pipeline_archive_path is not None:
        replay["pipeline_manifest"] = str(pipeline_archive_path)
    for device in list_value(replay.get("devices")):
        if isinstance(device, dict):
            if pipeline_archive_path is not None:
                device["post_install_pipeline_manifest"] = str(pipeline_archive_path)
            if pipeline_matrix_path is not None:
                device["post_install_pipeline_matrix"] = str(pipeline_matrix_path)
    return replay


def verify_file_record(
    label: str,
    record: dict[str, Any],
    manifest_dir: Path,
    failures: list[str],
    *,
    require_bytes: bool = True,
) -> dict[str, Any]:
    path = resolve_path(record.get("path"), manifest_dir)
    expected_sha = clean_string(record.get("sha256"))
    expected_bytes = positive_int_value(record.get("bytes"))
    result_record: dict[str, Any] = {
        "label": label,
        "path": str(path) if path else None,
        "exists": bool(path and path.is_file()),
        "expected_sha256": expected_sha,
        "expected_bytes": expected_bytes,
    }
    if not path or not path.is_file():
        failures.append(f"{label}: file missing at {record.get('path')}")
        return result_record
    actual_sha = file_sha256(path)
    actual_bytes = path.stat().st_size
    result_record.update({"sha256": actual_sha, "bytes": actual_bytes})
    if expected_sha != actual_sha:
        failures.append(f"{label}: sha256 mismatch for {path}")
    if require_bytes and expected_bytes != actual_bytes:
        failures.append(f"{label}: byte count mismatch for {path}")
    return result_record


def read_json(path: Path | None, failures: list[str], label: str) -> Any:
    if path is None:
        failures.append(f"{label}: path missing")
        return None
    if not path.is_file():
        failures.append(f"{label}: file missing at {path}")
        return None
    try:
        return json.loads(path.read_text())
    except (OSError, json.JSONDecodeError) as error:
        failures.append(f"{label}: cannot read JSON at {path}: {error}")
        return None


def with_detail(message: str, detail: Any) -> str:
    detail_value = detail if isinstance(detail, (dict, list, tuple)) else {"detail": detail}
    if not detail_value:
        return message
    return f"{message}; detail={json.dumps(detail_value, sort_keys=True, default=str)}"


def contract_failure_detail(contract: dict[str, Any]) -> dict[str, Any]:
    failures = dict_value(contract.get("failures"))
    return {
        "watch_count": contract.get("watch_count"),
        "missing": list_value(contract.get("missing")),
        "missing_pairs": list_value(contract.get("missing_pairs")),
        "failure_labels": sorted(failures.keys()),
        "failures": {
            label: summarized_watch_contract_failure(value)
            for label, value in sorted(failures.items())
        },
    }


def summarized_watch_contract_failure(value: Any) -> dict[str, Any]:
    failure = dict_value(value)
    keys = (
        "ok",
        "family",
        "expected_family",
        "ready",
        "readiness_status",
        "issues",
        "check_statuses",
        "mic_status",
        "drive_status",
        "background_status",
        "hrv_status",
        "movement_status",
    )
    return {key: failure.get(key) for key in keys if key in failure}


def dashboard_readiness_detail(
    dashboard: dict[str, Any],
    regular_cycle: dict[str, Any],
    skill_pack: dict[str, Any],
    family_contract: dict[str, Any],
    trace_contract: dict[str, Any],
    source_contract: dict[str, Any],
) -> dict[str, Any]:
    return {
        "overall_ready_for_agent_planning": dashboard.get("overall_ready_for_agent_planning"),
        "overall_status": dashboard.get("overall_status"),
        "regular_planning_cycle_ok": regular_cycle.get("ok"),
        "skill_pack_ok": skill_pack.get("ok"),
        "family_contract": family_contract,
        "watchface_trace_contract": trace_contract,
        "source_watch_contract_valid": source_contract.get("valid"),
        "item_statuses": {
            clean_string(dict_value(item).get("id")) or f"item_{index}": dict_value(item).get("status")
            for index, item in enumerate(list_value(dashboard.get("item_reports")))
        },
    }


def check(
    checks: dict[str, Any],
    failures: list[str],
    name: str,
    ok: bool,
    failure: str,
) -> None:
    checks[name] = bool(ok)
    if not ok:
        failures.append(failure)


def file_map(records: list[dict[str, Any]]) -> dict[str, tuple[str, str, int | None]]:
    mapped: dict[str, tuple[str, str, int | None]] = {}
    for record in records:
        key = clean_string(record.get("key"))
        path = clean_string(record.get("path"))
        sha = clean_string(record.get("sha256"))
        if key is None or path is None or sha is None:
            continue
        mapped[key] = (path, sha, positive_int_value(record.get("bytes")))
    return mapped


def result(
    manifest_path: Path,
    failures: list[str],
    warnings: list[str],
    checks: dict[str, Any],
) -> dict[str, Any]:
    return {
        "schema_version": 1,
        "role": "agent_acceptance_replay_verification",
        "manifest_path": str(manifest_path),
        "valid": not failures,
        "failures": failures,
        "warnings": warnings,
        "checks": checks,
    }


def render_markdown(report: dict[str, Any]) -> str:
    lines = [
        "# Agent Acceptance Replay Verification",
        "",
        f"Valid: {'yes' if report['valid'] else 'no'}",
        f"Manifest: {report['manifest_path']}",
        "",
        "Failures:",
    ]
    failures = list_value(report.get("failures"))
    lines.extend([f"- {failure}" for failure in failures] or ["- none"])
    return "\n".join(lines)


def resolve_path(value: Any, manifest_dir: Path) -> Path | None:
    cleaned = clean_string(value)
    if cleaned is None:
        return None
    path = Path(cleaned)
    if path.is_absolute():
        return path
    candidates = [(Path.cwd() / path).resolve()]
    candidates.extend((base / path).resolve() for base in [manifest_dir, *manifest_dir.parents])
    for candidate in candidates:
        if candidate.exists():
            return candidate
    return candidates[0]


def same_path(left: Path, right: Path) -> bool:
    try:
        return left.resolve() == right.resolve()
    except OSError:
        return False


def dict_value(value: Any) -> dict[str, Any]:
    return value if isinstance(value, dict) else {}


def counter_sum(counter: dict[str, Any], keys: tuple[str, ...]) -> int:
    return sum(positive_int_value(counter.get(key)) or 0 for key in keys)


def list_value(value: Any) -> list[Any]:
    return value if isinstance(value, list) else []


def string_list(value: Any) -> list[str]:
    return [item.strip() for item in list_value(value) if isinstance(item, str) and item.strip()]


def clean_string(value: Any) -> str | None:
    if not isinstance(value, str):
        return None
    stripped = value.strip()
    return stripped or None


def positive_int(value: Any) -> bool:
    parsed = positive_int_value(value)
    return parsed is not None and parsed > 0


def positive_int_value(value: Any) -> int | None:
    if isinstance(value, bool):
        return None
    if isinstance(value, int):
        return value if value >= 0 else None
    if isinstance(value, float) and value.is_integer():
        return int(value) if value >= 0 else None
    return None


def number_value(value: Any) -> float | None:
    if isinstance(value, bool):
        return None
    if isinstance(value, (int, float)):
        return float(value)
    if isinstance(value, str):
        try:
            return float(value)
        except ValueError:
            return None
    return None


def same_scalar(left: Any, right: Any) -> bool:
    left_number = number_value(left)
    right_number = number_value(right)
    if left_number is not None and right_number is not None:
        return abs(left_number - right_number) < 0.000001
    return left == right


def file_sha256(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as handle:
        for chunk in iter(lambda: handle.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


if __name__ == "__main__":
    raise SystemExit(main(sys.argv[1:]))
