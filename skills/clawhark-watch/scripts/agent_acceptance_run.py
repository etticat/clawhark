#!/usr/bin/env python3
"""Run the final Agent executor acceptance audit from explicit evidence."""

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

import agent_command_evidence  # noqa: E402
import agent_acceptance_verify  # noqa: E402
import agent_completion_audit  # noqa: E402
import agent_export_pipeline  # noqa: E402
import agent_field_proof_contract  # noqa: E402
import agent_field_protocol  # noqa: E402
import agent_final_install_evidence  # noqa: E402
from agent_live_test_contract import (  # noqa: E402
    live_test_bundle_summary_issues,
    live_test_command_issues,
    validate_live_test_report as validate_live_test_evidence,
)


DEFAULT_REQUIRED_FAMILIES = ["pixel_watch", "samsung_watch5_pro"]


def main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--pipeline-dir", type=Path, help="Existing agent_export_pipeline.py output directory.")
    parser.add_argument(
        "--watch",
        action="append",
        default=[],
        metavar="LABEL=SOURCE",
        help="Build a fresh pipeline from this watch bundle/summary; repeat for each watch.",
    )
    parser.add_argument("--summary-json", action="store_true", help="Treat --watch sources as analyzer summary JSON.")
    parser.add_argument(
        "--require-family",
        action="append",
        default=[],
        choices=("pixel_watch", "samsung_watch5_pro", "generic_wear_os"),
    )
    parser.add_argument("--primary", help="Primary watch label for generated pipeline handoff.")
    parser.add_argument("--command-evidence", type=Path, help="JSON from agent_command_evidence.py.")
    parser.add_argument("--field-protocol", type=Path, help="Directory or JSON from agent_field_protocol.py.")
    parser.add_argument(
        "--run-command-gate",
        action="store_true",
        help="Run agent_command_evidence.py final-local-gate into the acceptance output directory.",
    )
    parser.add_argument("--final-install-evidence", type=Path, help="JSON from agent_final_install_evidence.py.")
    parser.add_argument(
        "--live-test-evidence",
        type=Path,
        action="append",
        default=[],
        help="Optional JSON from agent_galaxy_live_test.py for the final live install/test attempt.",
    )
    parser.add_argument(
        "--require-live-test-evidence",
        action="store_true",
        help="Require live-test evidence covering every required watch family before completion.",
    )
    parser.add_argument("--output-dir", type=Path, default=Path("build/agent-acceptance"))
    parser.add_argument("--max-feedback-keys", type=int, default=8)
    parser.add_argument("--max-actions", type=int, default=8)
    parser.add_argument("--format", choices=("json", "markdown"), default="json")
    parser.add_argument("--strict", action="store_true", help="Exit non-zero unless the completion audit passes.")
    args = parser.parse_args(argv)

    if bool(args.pipeline_dir) == bool(args.watch):
        parser.error("provide either --pipeline-dir or at least one --watch, not both")
    if args.watch and args.final_install_evidence:
        parser.error(
            "--final-install-evidence is pinned to an existing pipeline manifest; "
            "run the export pipeline first and pass --pipeline-dir"
        )

    result = run_acceptance(
        pipeline_dir=args.pipeline_dir,
        watch_specs=args.watch,
        summary_json=args.summary_json,
        required_families=args.require_family or DEFAULT_REQUIRED_FAMILIES,
        primary_label=args.primary,
        command_evidence_path=args.command_evidence,
        field_protocol_path=args.field_protocol,
        run_command_gate=args.run_command_gate,
        final_install_evidence_path=args.final_install_evidence,
        live_test_evidence_paths=args.live_test_evidence,
        require_live_test_evidence=args.require_live_test_evidence,
        output_dir=args.output_dir,
        max_feedback_keys=args.max_feedback_keys,
        max_actions=args.max_actions,
    )
    if args.format == "markdown":
        print(render_markdown(result))
    else:
        print(json.dumps(result["manifest"], indent=2, sort_keys=True))
    return 1 if args.strict and not result["manifest"]["overall_complete"] else 0


def run_acceptance(
    *,
    pipeline_dir: Path | None,
    watch_specs: list[str],
    summary_json: bool,
    required_families: list[str],
    primary_label: str | None,
    command_evidence_path: Path | None,
    field_protocol_path: Path | None,
    run_command_gate: bool,
    final_install_evidence_path: Path | None,
    live_test_evidence_paths: list[Path],
    require_live_test_evidence: bool,
    output_dir: Path,
    max_feedback_keys: int,
    max_actions: int,
) -> dict[str, Any]:
    if watch_specs and final_install_evidence_path:
        raise SystemExit(
            "--final-install-evidence is pinned to an existing pipeline manifest; "
            "run the export pipeline first and pass --pipeline-dir"
        )
    output_dir.mkdir(parents=True, exist_ok=True)
    evidence_dir = output_dir / "evidence"
    evidence_dir.mkdir(exist_ok=True)
    command_path = command_evidence_path
    command_validation: dict[str, Any] | None = None
    if run_command_gate:
        command_path = evidence_dir / "command_evidence.json"
        command_evidence = agent_command_evidence.run_commands(
            Path.cwd(),
            agent_command_evidence.final_local_gate_specs(),
            timeout_seconds=1_800,
            preset="final-local-gate",
        )
        write_json(command_path, command_evidence)
    elif command_path and command_path.is_file():
        command_path = archive_file(command_path, evidence_dir / "command_evidence.json")

    final_install_path = final_install_evidence_path
    if final_install_path and final_install_path.is_file():
        final_install_path = archive_file(
            final_install_path,
            evidence_dir / "final_install_evidence.json",
        )
    live_test_paths = archive_live_test_evidence_paths(live_test_evidence_paths, evidence_dir)
    archived_field_protocol_path = (
        agent_export_pipeline.archive_field_protocol(
            field_protocol_path,
            output_dir / "field_protocol",
        )
        if field_protocol_path
        else None
    )

    if command_validation is None and command_path and command_path.is_file():
        command_validation = agent_command_evidence.validate_evidence(
            json.loads(command_path.read_text()),
            require_final_gate=True,
        )

    field_protocol_validation: dict[str, Any] | None = None
    if archived_field_protocol_path:
        protocol_path = agent_field_protocol.protocol_json_path(archived_field_protocol_path)
        if protocol_path.is_file():
            field_protocol_validation = agent_field_protocol.validate_protocol(
                json.loads(protocol_path.read_text()),
                archived_field_protocol_path
                if archived_field_protocol_path.is_dir()
                else protocol_path.parent,
                require_payload_files=True,
            )
        else:
            field_protocol_validation = {
                "valid": False,
                "failures": [f"{protocol_path} missing"],
                "warnings": [],
                "phase_count": 0,
                "payload_count": 0,
            }

    resolved_pipeline_dir = pipeline_dir
    pipeline_manifest: dict[str, Any] | None = None
    if watch_specs:
        resolved_pipeline_dir = output_dir / "pipeline"
        pipeline_result = agent_export_pipeline.run_pipeline(
            watch_specs=watch_specs,
            summary_json=summary_json,
            required_families=required_families,
            primary_label=primary_label,
            output_dir=resolved_pipeline_dir,
            max_feedback_keys=max_feedback_keys,
            max_actions=max_actions,
            verification_json_paths=[command_path] if command_path else [],
            install_evidence_path=final_install_path,
            field_protocol_path=archived_field_protocol_path,
        )
        pipeline_manifest = pipeline_result["manifest"]
    elif resolved_pipeline_dir:
        manifest_path = resolved_pipeline_dir / "manifest.json"
        if manifest_path.is_file():
            pipeline_manifest = json.loads(manifest_path.read_text())

    if resolved_pipeline_dir is None:
        raise SystemExit("pipeline directory was not resolved")

    pipeline_manifest_archive: Path | None = None
    pipeline_manifest_sha256: str | None = None
    pipeline_manifest_path = resolved_pipeline_dir / "manifest.json"
    if pipeline_manifest_path.is_file():
        pipeline_manifest_archive = archive_file(
            pipeline_manifest_path,
            evidence_dir / "pipeline_manifest.json",
        )
        pipeline_manifest_sha256 = file_sha256(pipeline_manifest_archive)
    pipeline_archive = archive_pipeline_artifacts(
        resolved_pipeline_dir,
        pipeline_manifest,
        evidence_dir / "pipeline_artifacts",
    )
    acceptance_input_archive = archive_acceptance_inputs(
        evidence_dir=evidence_dir,
        command_path=command_path,
        final_install_path=final_install_path,
        live_test_paths=live_test_paths,
        field_protocol_path=archived_field_protocol_path,
        pipeline_manifest_path=pipeline_manifest_archive,
        pipeline_archive=pipeline_archive,
    )

    install_validation: dict[str, Any] | None = None
    if final_install_path and final_install_path.is_file():
        install_validation = agent_final_install_evidence.validate_evidence(
            json.loads(final_install_path.read_text()),
            expected_manifest=resolved_pipeline_dir / "manifest.json",
        )
    live_test_reports = [
        load_json_or_empty(path) if path.is_file() else {}
        for path in live_test_paths
    ]
    live_test_validations = [
        validate_live_test_evidence(report) for report in live_test_reports
    ]
    live_test_validation = aggregate_live_test_validations(
        live_test_validations,
        required_families=required_families
        if require_live_test_evidence or live_test_paths
        else [],
    )

    completion_audit = agent_completion_audit.build_audit(
        pipeline_dir=resolved_pipeline_dir,
        required_families=required_families,
        verification_json_paths=[command_path] if command_path else [],
        install_evidence_path=final_install_path,
        field_protocol_path=archived_field_protocol_path,
    )
    completion_json = output_dir / "completion_audit.json"
    completion_md = output_dir / "completion_audit.md"
    write_json(completion_json, completion_audit)
    completion_md.write_text(agent_completion_audit.render_markdown(completion_audit))
    next_runtime_evidence = build_acceptance_next_runtime_evidence(
        acceptance_dir=output_dir,
        pipeline_dir=resolved_pipeline_dir,
        pipeline_manifest=pipeline_manifest,
        completion_audit=completion_audit,
        required_families=required_families,
        command_path=command_path,
        final_install_path=final_install_path,
        live_test_paths=live_test_paths,
        live_test_reports=live_test_reports,
        live_test_validation=live_test_validation,
        require_live_test_evidence=require_live_test_evidence,
        field_protocol_path=archived_field_protocol_path,
    )
    next_runtime_json = output_dir / "acceptance_next_runtime_evidence.json"
    next_runtime_md = output_dir / "acceptance_next_runtime_evidence.md"
    write_json(next_runtime_json, next_runtime_evidence)
    next_runtime_md.write_text(
        agent_export_pipeline.render_next_runtime_evidence_markdown(next_runtime_evidence)
    )
    live_test_gate_valid = (
        bool(live_test_validation and live_test_validation.get("valid"))
        if require_live_test_evidence or live_test_paths
        else True
    )
    overall_complete_without_replay = bool(completion_audit["overall_complete"]) and bool(
        command_validation and command_validation.get("valid")
    ) and bool(field_protocol_validation and field_protocol_validation.get("valid")) and bool(
        install_validation and install_validation.get("valid")
    ) and live_test_gate_valid and bool(pipeline_archive.get("valid")) and bool(
        acceptance_input_archive.get("valid")
    )

    manifest = {
        "schema_version": 1,
        "role": "agent_executor_acceptance_run",
        "decision_authority": "Agent",
        "watch_role": "executor_only",
        "overall_complete": overall_complete_without_replay,
        "overall_complete_without_replay_verification": overall_complete_without_replay,
        "completion_audit_complete": bool(completion_audit["overall_complete"]),
        "command_evidence_valid": bool(command_validation and command_validation.get("valid")),
        "field_protocol_valid": bool(
            field_protocol_validation and field_protocol_validation.get("valid")
        ),
        "final_install_evidence_valid": bool(install_validation and install_validation.get("valid")),
        "live_test_evidence_valid": bool(live_test_validation and live_test_validation.get("valid"))
        if require_live_test_evidence or live_test_paths
        else None,
        "live_test_evidence_required": bool(require_live_test_evidence),
        "pipeline_artifact_archive_valid": bool(pipeline_archive.get("valid")),
        "acceptance_input_archive_valid": bool(acceptance_input_archive.get("valid")),
        "failed_requirements": completion_audit["failed_requirements"],
        "unverified_requirements": completion_audit["unverified_requirements"],
        "output_dir": str(output_dir),
        "pipeline_dir": str(resolved_pipeline_dir),
        "required_families": required_families,
        "artifacts": {
            "acceptance_manifest_json": str(output_dir / "acceptance_manifest.json"),
            "completion_audit_json": str(completion_json),
            "completion_audit_markdown": str(completion_md),
            "acceptance_next_runtime_evidence_json": str(next_runtime_json),
            "acceptance_next_runtime_evidence_markdown": str(next_runtime_md),
            "acceptance_input_archive_json": str(
                dict_value(acceptance_input_archive.get("index")).get("path")
            )
            if dict_value(acceptance_input_archive.get("index")).get("path")
            else None,
            "pipeline_manifest_json": str(pipeline_manifest_archive)
            if pipeline_manifest_archive
            else None,
            "command_evidence_json": str(command_path) if command_path else None,
            "field_protocol_dir": str(archived_field_protocol_path)
            if archived_field_protocol_path
            else None,
            "final_install_evidence_json": str(final_install_path)
            if final_install_path
            else None,
            "live_test_evidence_json": str(live_test_paths[0])
            if len(live_test_paths) == 1
            else None,
            "live_test_evidence_jsons": [str(path) for path in live_test_paths],
        },
        "acceptance_input_archive": acceptance_input_archive,
        "pipeline_artifact_archive": pipeline_archive,
        "pipeline_manifest_sha256": pipeline_manifest_sha256,
        "pipeline_manifest_archive": {
            "path": str(pipeline_manifest_archive) if pipeline_manifest_archive else None,
            "sha256": pipeline_manifest_sha256,
        },
        "pipeline_manifest": pipeline_manifest,
        "command_evidence": {
            "path": str(command_path) if command_path else None,
            "validation": command_validation,
        },
        "field_protocol": {
            "path": str(archived_field_protocol_path) if archived_field_protocol_path else None,
            "validation": field_protocol_validation,
        },
        "final_install_evidence": {
            "path": str(final_install_path) if final_install_path else None,
            "validation": install_validation,
        },
        "live_test_evidence": {
            "path": str(live_test_paths[0]) if len(live_test_paths) == 1 else None,
            "paths": [str(path) for path in live_test_paths],
            "count": len(live_test_paths),
            "required": bool(require_live_test_evidence),
            "validation": live_test_validation,
            "validations": live_test_validations,
        },
        "next_runtime_evidence": {
            "path": str(next_runtime_json),
            "markdown_path": str(next_runtime_md),
            "status": next_runtime_evidence.get("overall_status"),
            "ready_for_completion_claim": bool(
                next_runtime_evidence.get("ready_for_completion_claim")
            ),
            "required_action_count": len(list_value(next_runtime_evidence.get("required_actions"))),
        },
        "next_runtime_evidence_status": next_runtime_evidence.get("overall_status"),
        "next_runtime_evidence_required_action_count": len(
            list_value(next_runtime_evidence.get("required_actions"))
        ),
    }
    manifest_path = output_dir / "acceptance_manifest.json"
    write_json(manifest_path, manifest)
    replay_path = output_dir / "acceptance_replay_verification.json"
    replay_verification = agent_acceptance_verify.verify_acceptance_manifest(manifest_path)
    write_json(replay_path, replay_verification)
    replay_valid = bool(replay_verification.get("valid"))
    manifest["acceptance_replay_verification_valid"] = replay_valid
    manifest["overall_complete"] = overall_complete_without_replay and replay_valid
    dict_value(manifest["artifacts"])["acceptance_replay_verification_json"] = str(replay_path)
    manifest["acceptance_replay_verification"] = {
        "path": str(replay_path),
        "valid": replay_valid,
        "failure_count": len(list_value(replay_verification.get("failures"))),
        "failures": list_value(replay_verification.get("failures")),
    }
    write_json(manifest_path, manifest)
    return {
        "manifest": manifest,
        "completion_audit": completion_audit,
        "next_runtime_evidence": next_runtime_evidence,
        "acceptance_replay_verification": replay_verification,
    }


def render_markdown(result: dict[str, Any]) -> str:
    manifest = result["manifest"]
    lines = [
        "# Agent Executor Acceptance Run",
        "",
        f"Overall complete: {'yes' if manifest['overall_complete'] else 'no'}",
        f"Completion audit complete: {'yes' if manifest['completion_audit_complete'] else 'no'}",
        f"Command evidence valid: {'yes' if manifest['command_evidence_valid'] else 'no'}",
        f"Field protocol valid: {'yes' if manifest['field_protocol_valid'] else 'no'}",
        f"Final install evidence valid: {'yes' if manifest['final_install_evidence_valid'] else 'no'}",
        f"Pipeline artifact archive valid: {'yes' if manifest['pipeline_artifact_archive_valid'] else 'no'}",
        f"Acceptance input archive valid: {'yes' if manifest['acceptance_input_archive_valid'] else 'no'}",
        f"Acceptance replay verification valid: {'yes' if manifest.get('acceptance_replay_verification_valid') else 'no'}",
        f"Failed requirements: {', '.join(manifest['failed_requirements']) or 'none'}",
        f"Unverified requirements: {', '.join(manifest['unverified_requirements']) or 'none'}",
    ]
    return "\n".join(lines)


def build_acceptance_next_runtime_evidence(
    *,
    acceptance_dir: Path,
    pipeline_dir: Path,
    pipeline_manifest: dict[str, Any] | None,
    completion_audit: dict[str, Any],
    required_families: list[str],
    command_path: Path | None,
    final_install_path: Path | None,
    live_test_paths: list[Path],
    live_test_reports: list[dict[str, Any]],
    live_test_validation: dict[str, Any] | None,
    require_live_test_evidence: bool,
    field_protocol_path: Path | None,
) -> dict[str, Any]:
    manifest = dict_value(pipeline_manifest)
    artifacts = dict_value(manifest.get("artifacts"))
    matrix = load_json_or_empty(pipeline_dir / "multi_watch_readiness.json")
    dashboard = load_json_or_empty(
        agent_completion_audit.resolve_artifact(
            pipeline_dir,
            artifacts.get("agent_intelligence_dashboard_json"),
        )
    )
    battery_simulation = load_json_or_empty(
        agent_completion_audit.resolve_artifact(
            pipeline_dir,
            artifacts.get("agent_battery_simulation_json"),
        )
    )
    plan = agent_export_pipeline.build_next_runtime_evidence_plan(
        output_dir=pipeline_dir,
        watches=[item for item in list_value(manifest.get("watches")) if isinstance(item, dict)],
        matrix=matrix,
        dashboard=dashboard,
        battery_simulation=battery_simulation,
        completion_audit=completion_audit,
        required_families=required_families,
        field_protocol_path=field_protocol_path,
        verification_json_paths=[command_path] if command_path else [],
        install_evidence_path=final_install_path,
    )
    plan["role"] = "agent_acceptance_next_runtime_evidence_plan"
    plan["source"] = {
        "kind": "acceptance_run",
        "path": str(acceptance_dir),
        "pipeline_dir": str(pipeline_dir),
    }
    required_artifacts = dict_value(
        dict_value(plan.get("artifact_readiness")).get("required_artifacts")
    )
    required_artifacts["acceptance_dir"] = str(acceptance_dir)
    if require_live_test_evidence or live_test_paths:
        required_artifacts["live_test_evidence"] = [str(path) for path in live_test_paths]
    dict_value(plan.get("artifact_readiness"))["required_artifacts"] = required_artifacts
    if require_live_test_evidence or live_test_paths:
        attach_live_test_evidence(
            plan,
            live_test_paths=live_test_paths,
            live_test_reports=live_test_reports,
            live_test_validation=dict_value(live_test_validation),
            required_families=required_families,
        )
    plan["agent_work_order"] = agent_export_pipeline.build_agent_work_order(plan)
    plan["agent_action_graph"] = agent_export_pipeline.build_agent_action_graph(plan)
    plan["agent_skill_execution_plan"] = agent_export_pipeline.build_agent_skill_execution_plan(plan)
    return plan


def attach_live_test_evidence(
    plan: dict[str, Any],
    *,
    live_test_paths: list[Path],
    live_test_reports: list[dict[str, Any]],
    live_test_validation: dict[str, Any],
    required_families: list[str],
) -> None:
    valid = bool(live_test_validation.get("valid"))
    validations = [
        validate_live_test_evidence(report)
        for report in live_test_reports
    ]
    items = [
        live_test_summary_item(path, report, validation)
        for path, report, validation in zip(live_test_paths, live_test_reports, validations)
    ]
    summary = {
        "schema_version": 1,
        "role": "agent_live_test_evidence_summary",
        "paths": [str(path) for path in live_test_paths],
        "count": len(live_test_paths),
        "required_families": required_families,
        "missing_required_families": string_list(
            live_test_validation.get("missing_required_families")
        ),
        "valid": valid,
        "shape_valid": bool(live_test_validation.get("shape_valid")),
        "valid_count": positive_int_value(live_test_validation.get("valid_count"))
        or sum(1 for item in items if item.get("valid")),
        "failed_count": positive_int_value(live_test_validation.get("failed_count"))
        or sum(1 for item in items if not item.get("valid")),
        "items": items,
    }
    if len(items) == 1:
        summary.update(
            {
                "path": items[0].get("path"),
                "label": items[0].get("label"),
                "family": items[0].get("family"),
                "adb_ready": items[0].get("adb_ready"),
                "install_requested": items[0].get("install_requested"),
                "install_attempted": items[0].get("install_attempted"),
                "blocking_condition": items[0].get("blocking_condition"),
                "recovery_action": items[0].get("recovery_action"),
                "validation_issues": items[0].get("validation_issues"),
            }
        )
    plan["live_test_evidence"] = summary
    artifact_readiness = dict_value(plan.get("artifact_readiness"))
    artifact_readiness["live_test_evidence_ready"] = bool(live_test_paths) and not summary[
        "missing_required_families"
    ]
    artifact_readiness["live_test_evidence_failed"] = not valid
    plan["artifact_readiness"] = artifact_readiness
    blockers = string_list(plan.get("blockers"))
    if valid:
        plan["blockers"] = sorted(set(blockers) - {"live_test_evidence_failed"})
    else:
        blockers = sorted(set(blockers) | {"live_test_evidence_failed"})
        plan["blockers"] = blockers
        actions = list_value(plan.get("required_actions"))
        for item in items:
            if item.get("valid"):
                continue
            actions.append(
                agent_export_pipeline.with_action_id(
                    live_test_failure_action(
                        label=clean_string(item.get("label")) or "watch",
                        family=clean_string(item.get("family")) or "unknown_watch",
                        blocking_condition=clean_string(item.get("blocking_condition"))
                        or "live_test_invalid",
                        recovery_action=clean_string(item.get("recovery_action")),
                        validation_issues=string_list(item.get("validation_issues")),
                    )
                )
            )
        for family in summary["missing_required_families"]:
            actions.append(
                agent_export_pipeline.with_action_id(
                    live_test_failure_action(
                        label=family,
                        family=family,
                        blocking_condition="missing_evidence",
                        recovery_action="run_live_test_for_required_family",
                        validation_issues=[f"missing_required_family:{family}"],
                    )
                )
            )
        required_actions = agent_export_pipeline.dedupe_actions(
            [action for action in actions if isinstance(action, dict)]
        )
        plan["required_actions"] = required_actions
        plan["required_action_count"] = len(required_actions)
        status = "ready" if not blockers and not required_actions else "needs_runtime_evidence"
        plan["status"] = status
        plan["overall_status"] = status
        plan["ready_for_completion_claim"] = status == "ready"
        plan["field_proof_requirements"] = agent_export_pipeline.build_field_proof_requirements(
            required_actions,
            status,
        )
        plan["field_proof_requirement_count"] = dict_value(
            plan.get("field_proof_requirements")
        ).get("requirement_count")
        plan["goal_status_table"] = agent_export_pipeline.build_goal_status_table(
            completion_requirement_plans=list_value(plan.get("completion_requirement_plans")),
            completion_failed=string_list(plan.get("completion_failed_requirements")),
            completion_unverified=string_list(plan.get("completion_unverified_requirements")),
            required_actions=required_actions,
        )
        plan["agent_runtime_schedule"] = agent_export_pipeline.build_agent_runtime_schedule(
            required_actions=required_actions,
            final_install_deferred=dict_value(plan.get("final_install_deferred_device_checks")),
            watch_plans=[
                item for item in list_value(plan.get("watch_plans")) if isinstance(item, dict)
            ],
            dashboard_items=[
                item for item in list_value(plan.get("dashboard_item_plans")) if isinstance(item, dict)
            ],
        )


def live_test_summary_item(
    path: Path,
    report: dict[str, Any],
    validation: dict[str, Any],
) -> dict[str, Any]:
    validation_issues = string_list(validation.get("issues"))
    validation_blocking = clean_string(validation.get("blocking_condition"))
    report_validation = dict_value(report.get("validation"))
    return {
        "schema_version": 1,
        "path": str(path),
        "valid": bool(validation.get("valid")),
        "shape_valid": bool(validation.get("shape_valid")),
        "label": clean_string(report.get("label")) or clean_string(validation.get("label")) or "watch",
        "family": clean_string(report.get("family")) or clean_string(validation.get("family")) or "unknown_watch",
        "adb_ready": bool(report.get("adb_ready")),
        "install_requested": bool(report.get("install_requested")),
        "install_attempted": bool(report.get("install_attempted")),
        "install_mode": clean_string(report.get("install_mode")),
        "selected_serial": clean_string(report.get("selected_serial")),
        "command_count": len([item for item in list_value(report.get("commands")) if isinstance(item, dict)]),
        "blocking_condition": (
            validation_blocking
            or clean_string(report.get("blocking_condition"))
            or clean_string(report_validation.get("blocking_condition"))
            or "live_test_invalid"
        ),
        "recovery_action": (
            clean_string(validation.get("recovery_action"))
            or clean_string(report.get("recovery_action"))
            or clean_string(report_validation.get("recovery_action"))
        ),
        "validation_issues": validation_issues,
    }


def live_test_failure_action(
    *,
    label: str,
    family: str,
    blocking_condition: str,
    recovery_action: str | None,
    validation_issues: list[str],
) -> dict[str, Any]:
    key = f"live_test_{blocking_condition}"
    proof_blockers = [
        f"live_test_blocking_condition:{blocking_condition}",
        "live_test_validation_valid:false",
    ]
    if recovery_action:
        proof_blockers.append(f"live_test_recovery_action:{recovery_action}")
    proof_blockers.extend(f"live_test_issue:{issue}" for issue in validation_issues)
    action = (
        f"Recover live ADB for {label} ({family}) and rerun "
        "agent_galaxy_live_test.py with install, HRV runtime, tap-to-open, Drive, "
        "background, mic, and field-proof checks until validation.valid=true."
    )
    return {
        "scope": f"final_install:{family}",
        "status": "failed",
        "key": key,
        "phase": "adb_preflight",
        "action": action,
        "proof_blockers": proof_blockers,
        "evidence_contract": {
            "schema_version": 1,
            "final_install_scope": family,
            "check": key,
            "status": "failed",
            "event_types": [
                "agent_galaxy_live_test",
                "adb_discovery",
                "adb_connect",
                "final_install_evidence",
            ],
            "required_fields": [
                "role",
                "schema_version",
                "label",
                "family",
                "adb_ready",
                "install_requested",
                "install_attempted",
                "blocking_condition",
                "recovery_action",
                "validation.valid",
            ],
            "success_criteria": [
                "live-test evidence has validation.valid=true",
                "wireless ADB is reachable for the current Galaxy port",
                "install and post-install runtime probes complete from the same live window",
                "proof blocker list is empty on the next live-test artifact",
            ],
            "proof_blockers": proof_blockers,
            "drive_target": "agent_galaxy_live_test.py JSON and archived acceptance evidence",
            "decision_authority": "Agent",
            "watch_role": "executor_only",
        },
    }


def aggregate_live_test_validations(
    validations: list[dict[str, Any]],
    *,
    required_families: list[str],
) -> dict[str, Any] | None:
    if not validations and not required_families:
        return None
    observed_families = sorted(
        {
            family
            for validation in validations
            for family in [clean_string(validation.get("family"))]
            if family
        }
    )
    missing_required_families = sorted(set(required_families) - set(observed_families))
    all_valid = all(bool(item.get("valid")) for item in validations)
    shape_valid = all(bool(item.get("shape_valid")) for item in validations)
    issues = [
        f"{clean_string(item.get('label')) or index}:{issue}"
        for index, item in enumerate(validations)
        for issue in string_list(item.get("issues"))
    ]
    issues.extend(f"missing_required_family:{family}" for family in missing_required_families)
    return {
        "valid": bool(validations) and all_valid and not missing_required_families,
        "shape_valid": bool(validations) and shape_valid and not missing_required_families,
        "reported_valid": bool(validations)
        and all(bool(item.get("reported_valid")) for item in validations),
        "count": len(validations),
        "valid_count": sum(1 for item in validations if item.get("valid")),
        "failed_count": sum(1 for item in validations if not item.get("valid")),
        "issues": issues,
        "labels": [item.get("label") for item in validations if item.get("label")],
        "families": observed_families,
        "required_families": required_families,
        "missing_required_families": missing_required_families,
        "blocking_conditions": [
            item.get("blocking_condition")
            for item in validations
            if item.get("blocking_condition")
        ],
        "recovery_actions": [
            item.get("recovery_action")
            for item in validations
            if item.get("recovery_action")
        ],
    }


def load_json_or_empty(path: Path) -> dict[str, Any]:
    if not path.is_file():
        return {}
    try:
        data = json.loads(path.read_text())
    except json.JSONDecodeError:
        return {}
    return data if isinstance(data, dict) else {}


def write_json(path: Path, data: dict[str, Any]) -> None:
    path.write_text(json.dumps(data, indent=2, sort_keys=True) + "\n")


def archive_file(source: Path, target: Path) -> Path:
    if source.resolve() == target.resolve():
        return target
    target.parent.mkdir(parents=True, exist_ok=True)
    shutil.copyfile(source, target)
    return target


def archive_live_test_evidence_paths(paths: list[Path], evidence_dir: Path) -> list[Path]:
    archived: list[Path] = []
    seen: set[str] = set()
    for index, source in enumerate(paths):
        if not source.is_file():
            archived.append(source)
            continue
        report = load_json_or_empty(source)
        label = clean_archive_label(
            clean_string(report.get("label"))
            or clean_string(report.get("family"))
            or f"live_test_{index + 1}"
        )
        target_name = f"live_test_evidence_{label}.json"
        counter = 2
        while target_name in seen:
            target_name = f"live_test_evidence_{label}_{counter}.json"
            counter += 1
        seen.add(target_name)
        archived.append(archive_file(source, evidence_dir / target_name))
    return archived


def archive_acceptance_inputs(
    *,
    evidence_dir: Path,
    command_path: Path | None,
    final_install_path: Path | None,
    live_test_paths: list[Path],
    field_protocol_path: Path | None,
    pipeline_manifest_path: Path | None,
    pipeline_archive: dict[str, Any],
) -> dict[str, Any]:
    files: list[dict[str, Any]] = []
    missing: list[dict[str, str]] = []

    def add_file(key: str, path: Path | None) -> None:
        if path is None:
            missing.append({"key": key, "source": ""})
            return
        if not path.is_file():
            missing.append({"key": key, "source": str(path)})
            return
        files.append(archive_file_record(key, path))

    def copy_and_add_file(key: str, source: Path, target: Path) -> None:
        if not source.is_file():
            missing.append({"key": key, "source": str(source)})
            return
        archive_file(source, target)
        files.append(
            {
                **archive_file_record(key, target),
                "source": str(source),
            }
        )

    add_file("command_evidence_json", command_path)
    add_file("final_install_evidence_json", final_install_path)
    for index, path in enumerate(live_test_paths):
        key = "live_test_evidence_json" if len(live_test_paths) == 1 else f"live_test_evidence_json_{index + 1}"
        add_file(key, path)
    archive_final_install_adb_bundles(
        final_install_path=final_install_path,
        evidence_dir=evidence_dir,
        copy_and_add_file=copy_and_add_file,
        missing=missing,
    )
    archive_live_test_adb_bundles(
        live_test_paths=live_test_paths,
        evidence_dir=evidence_dir,
        copy_and_add_file=copy_and_add_file,
        missing=missing,
    )
    archive_live_test_final_install_files(
        live_test_paths=live_test_paths,
        evidence_dir=evidence_dir,
        copy_and_add_file=copy_and_add_file,
        missing=missing,
    )
    add_file("pipeline_manifest_json", pipeline_manifest_path)
    add_file(
        "pipeline_artifact_archive_index",
        path_from_string(dict_value(pipeline_archive.get("index")).get("path")),
    )
    if field_protocol_path is None:
        missing.append({"key": "field_protocol", "source": ""})
    elif field_protocol_path.is_file():
        add_file("field_protocol", field_protocol_path)
    elif field_protocol_path.is_dir():
        protocol_files = sorted(path for path in field_protocol_path.rglob("*") if path.is_file())
        if not protocol_files:
            missing.append({"key": "field_protocol", "source": str(field_protocol_path)})
        for path in protocol_files:
            relative = path.relative_to(field_protocol_path)
            add_file(f"field_protocol.{relative.as_posix()}", path)
    else:
        missing.append({"key": "field_protocol", "source": str(field_protocol_path)})

    archive = {
        "schema_version": 1,
        "role": "agent_acceptance_input_archive",
        "path": str(evidence_dir),
        "valid": not missing and bool(files),
        "files": files,
        "missing": missing,
    }
    index_path = evidence_dir / "acceptance_inputs_manifest.json"
    archive_without_index = dict(archive)
    write_json(index_path, archive_without_index)
    archive["index"] = archive_file_record("acceptance_input_archive_index", index_path)
    return archive


def archive_final_install_adb_bundles(
    *,
    final_install_path: Path | None,
    evidence_dir: Path,
    copy_and_add_file: Any,
    missing: list[dict[str, str]],
) -> None:
    if final_install_path is None or not final_install_path.is_file():
        return
    final_install = load_json_or_empty(final_install_path)
    for device in list_value(final_install.get("devices")):
        if not isinstance(device, dict):
            continue
        probe = dict_value(device.get("adb_probe"))
        if probe.get("adb_probe_source_kind") != "adb_bundle":
            continue
        label = clean_archive_label(str(device.get("label") or device.get("family") or "device"))
        bundle_dir_value = probe.get("adb_bundle_dir")
        if not isinstance(bundle_dir_value, str) or not bundle_dir_value.strip():
            missing.append({"key": f"adb_bundle.{label}", "source": ""})
            continue
        bundle_dir = Path(bundle_dir_value)
        if not bundle_dir.is_dir():
            missing.append({"key": f"adb_bundle.{label}", "source": str(bundle_dir)})
            continue
        bundle_files = sorted(path for path in bundle_dir.rglob("*") if path.is_file())
        if not bundle_files:
            missing.append({"key": f"adb_bundle.{label}", "source": str(bundle_dir)})
            continue
        for path in bundle_files:
            relative = path.relative_to(bundle_dir)
            key = f"adb_bundle.{label}.{relative.as_posix()}"
            target = evidence_dir / "adb_bundles" / label / relative
            copy_and_add_file(key, path, target)


def archive_live_test_adb_bundles(
    *,
    live_test_paths: list[Path],
    evidence_dir: Path,
    copy_and_add_file: Any,
    missing: list[dict[str, str]],
) -> None:
    for live_path in live_test_paths:
        if not live_path.is_file():
            continue
        report = load_json_or_empty(live_path)
        validation = validate_live_test_evidence(report)
        if not validation.get("valid"):
            continue
        label = clean_archive_label(
            clean_string(report.get("label"))
            or clean_string(report.get("family"))
            or live_path.stem
        )
        bundle_dir_value = clean_string(report.get("adb_bundle_dir"))
        if bundle_dir_value is None:
            missing.append({"key": f"live_adb_bundle.{label}", "source": ""})
            continue
        bundle_dir = Path(bundle_dir_value)
        if not bundle_dir.is_dir():
            missing.append({"key": f"live_adb_bundle.{label}", "source": str(bundle_dir)})
            continue
        bundle_files = sorted(path for path in bundle_dir.rglob("*") if path.is_file())
        if not bundle_files:
            missing.append({"key": f"live_adb_bundle.{label}", "source": str(bundle_dir)})
            continue
        for path in bundle_files:
            relative = path.relative_to(bundle_dir)
            key = f"live_adb_bundle.{label}.{relative.as_posix()}"
            target = evidence_dir / "live_adb_bundles" / label / relative
            copy_and_add_file(key, path, target)


def archive_live_test_final_install_files(
    *,
    live_test_paths: list[Path],
    evidence_dir: Path,
    copy_and_add_file: Any,
    missing: list[dict[str, str]],
) -> None:
    for live_path in live_test_paths:
        if not live_path.is_file():
            continue
        report = load_json_or_empty(live_path)
        validation = validate_live_test_evidence(report)
        if not validation.get("valid"):
            continue
        label = clean_archive_label(
            clean_string(report.get("label"))
            or clean_string(report.get("family"))
            or live_path.stem
        )
        for field_name, file_name in (
            ("final_install_evidence", "final_install_evidence.json"),
            ("final_install_stdout", "final_install_stdout.json"),
        ):
            source_value = clean_string(report.get(field_name))
            key = f"live_final_install.{label}.{file_name}"
            if source_value is None:
                missing.append({"key": key, "source": ""})
                continue
            source = Path(source_value)
            target = evidence_dir / "live_final_install" / label / file_name
            copy_and_add_file(key, source, target)


def clean_archive_label(value: str) -> str:
    cleaned = "".join(char if char.isalnum() or char in "-_." else "_" for char in value.strip())
    return cleaned or "device"


def archive_file_record(key: str, path: Path) -> dict[str, Any]:
    return {
        "key": key,
        "path": str(path),
        "sha256": file_sha256(path),
        "bytes": path.stat().st_size,
    }


def archive_pipeline_artifacts(
    pipeline_dir: Path,
    manifest: dict[str, Any] | None,
    target_dir: Path,
) -> dict[str, Any]:
    target_dir.mkdir(parents=True, exist_ok=True)
    if not isinstance(manifest, dict):
        archive = {
            "schema_version": 1,
            "role": "agent_acceptance_pipeline_artifact_archive",
            "path": str(target_dir),
            "source_pipeline_dir": str(pipeline_dir),
            "valid": False,
            "files": [],
            "directories": [],
            "missing": [{"key": "pipeline_manifest", "source": str(pipeline_dir / "manifest.json")}],
        }
        return write_pipeline_archive_index(archive, target_dir)
    files: list[dict[str, Any]] = []
    directories: list[dict[str, str]] = []
    missing: list[dict[str, str]] = []
    seen_targets: set[str] = set()

    def add_path(key: str, value: Any) -> None:
        if not isinstance(value, str) or not value.strip():
            return
        source = resolve_pipeline_artifact_path(pipeline_dir, value)
        if not source.exists():
            missing.append({"key": key, "source": str(source)})
            return
        if source.is_dir():
            directories.append({"key": key, "source": str(source)})
            return
        target = target_dir / archive_file_name(key, source.suffix, seen_targets)
        shutil.copyfile(source, target)
        files.append(
            {
                "key": key,
                "source": str(source),
                "path": str(target),
                "sha256": file_sha256(target),
                "bytes": target.stat().st_size,
            }
        )

    for key, value in dict_value(manifest.get("artifacts")).items():
        if key == "manifest_json":
            continue
        add_path(f"artifacts.{key}", value)
    for index, watch in enumerate(list_value(manifest.get("watches"))):
        if not isinstance(watch, dict):
            continue
        label = clean_string(watch.get("label")) or str(index)
        for key in ("summary_json", "feedback_json", "feedback_markdown"):
            add_path(f"watch.{label}.{key}", watch.get(key))
    archive = {
        "schema_version": 1,
        "role": "agent_acceptance_pipeline_artifact_archive",
        "path": str(target_dir),
        "source_pipeline_dir": str(pipeline_dir),
        "valid": not missing and bool(files),
        "files": files,
        "directories": directories,
        "missing": missing,
    }
    return write_pipeline_archive_index(archive, target_dir)


def resolve_pipeline_artifact_path(pipeline_dir: Path, value: str) -> Path:
    source = Path(value).expanduser()
    if source.is_absolute():
        return source
    if source.exists():
        return source
    return pipeline_dir / source


def write_pipeline_archive_index(archive: dict[str, Any], target_dir: Path) -> dict[str, Any]:
    index_path = target_dir / "pipeline_artifacts_manifest.json"
    archive_without_index = dict(archive)
    archive_without_index.pop("index", None)
    write_json(index_path, archive_without_index)
    archive["index"] = {
        "path": str(index_path),
        "sha256": file_sha256(index_path),
        "bytes": index_path.stat().st_size,
    }
    return archive


def archive_file_name(key: str, suffix: str, seen_targets: set[str]) -> str:
    safe_key = "".join(char if char.isalnum() else "_" for char in key).strip("_")
    safe_key = safe_key or "artifact"
    safe_suffix = suffix if suffix and len(suffix) <= 16 else ".dat"
    candidate = f"{safe_key}{safe_suffix}"
    counter = 2
    while candidate in seen_targets:
        candidate = f"{safe_key}_{counter}{safe_suffix}"
        counter += 1
    seen_targets.add(candidate)
    return candidate


def dict_value(value: Any) -> dict[str, Any]:
    return value if isinstance(value, dict) else {}


def list_value(value: Any) -> list[Any]:
    return value if isinstance(value, list) else []


def string_list(value: Any) -> list[str]:
    return [str(item) for item in list_value(value) if isinstance(item, str) and item.strip()]


def clean_string(value: Any) -> str | None:
    if not isinstance(value, str):
        return None
    stripped = value.strip()
    return stripped or None


def positive_int_value(value: Any) -> int | None:
    if isinstance(value, bool):
        return None
    if isinstance(value, int):
        return value if value >= 0 else None
    if isinstance(value, float) and value.is_integer():
        return int(value) if value >= 0 else None
    return None


def path_from_string(value: Any) -> Path | None:
    cleaned = clean_string(value)
    return Path(cleaned) if cleaned is not None else None


def file_sha256(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as handle:
        for chunk in iter(lambda: handle.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def sha256_string_valid(value: str | None) -> bool:
    return value is not None and len(value) == 64 and all(char in "0123456789abcdef" for char in value)


if __name__ == "__main__":
    raise SystemExit(main(sys.argv[1:]))
