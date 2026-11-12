#!/usr/bin/env python3
"""Shared validators for replayable Agent live-test artifacts."""

from __future__ import annotations

from typing import Any

import agent_field_proof_contract


def validate_live_test_report(report: dict[str, Any]) -> dict[str, Any]:
    validation = dict_value(report.get("validation"))
    summary = dict_value(report.get("adb_bundle_summary"))
    issues: list[str] = []
    if report.get("schema_version") != 1:
        issues.append("schema_version")
    if clean_string(report.get("role")) != "agent_galaxy_live_test":
        issues.append("role")
    if clean_string(report.get("label")) is None:
        issues.append("label")
    if clean_string(report.get("family")) is None:
        issues.append("family")
    if not validation:
        issues.append("validation")
    if "valid" not in validation:
        issues.append("validation.valid")
    reported_valid = bool(validation.get("valid"))
    command_issues = live_test_command_issues(report)
    bundle_summary_issues = live_test_bundle_summary_issues(report)
    if reported_valid and not bool(report.get("adb_ready")):
        issues.append("valid_without_adb_ready")
    if reported_valid and not bool(report.get("install_requested")):
        issues.append("valid_without_install_requested")
    if reported_valid and not bool(report.get("install_attempted")):
        issues.append("valid_without_install_attempted")
    if reported_valid and not (bool(report.get("adb_bundle_valid")) or bool(validation.get("adb_bundle_valid"))):
        issues.append("valid_without_adb_bundle_proof")
    if reported_valid and not (
        bool(validation.get("adb_bundle_smoke_valid")) or bool(summary.get("smoke_valid"))
    ):
        issues.append("valid_without_adb_bundle_smoke")
    if reported_valid and clean_string(report.get("adb_bundle_dir")) is None:
        issues.append("valid_without_adb_bundle_dir")
    if reported_valid and clean_string(report.get("adb_bundle_manifest")) is None:
        issues.append("valid_without_adb_bundle_manifest")
    if reported_valid and not sha256_string_valid(clean_string(report.get("adb_bundle_manifest_sha256"))):
        issues.append("valid_without_adb_bundle_manifest_sha256")
    if reported_valid and not bool(report.get("tap_watchface_requested")):
        issues.append("valid_without_tap_watchface_requested")
    if reported_valid and not bool(report.get("force_upload_requested")):
        issues.append("valid_without_force_upload_requested")
    if reported_valid and bool(report.get("force_upload_requested")) and not bool(
        report.get("force_upload_attempted")
    ):
        issues.append("valid_without_force_upload_attempted")
    if reported_valid and not bool(report.get("field_proof_required")):
        issues.append("valid_without_required_field_proof")
    if reported_valid and not (
        bool(validation.get("field_proof_valid")) or bool(summary.get("field_proof_valid"))
    ):
        issues.append("valid_without_field_proof")
    if reported_valid and not bool(report.get("final_install_component_valid")):
        issues.append("valid_without_component_proof")
    if reported_valid and not (
        bool(report.get("final_install_valid")) or bool(validation.get("final_install_valid"))
    ):
        issues.append("valid_without_final_install_proof")
    if reported_valid and clean_string(report.get("final_install_evidence")) is None:
        issues.append("valid_without_live_final_install_evidence")
    if reported_valid and not sha256_string_valid(clean_string(report.get("final_install_evidence_sha256"))):
        issues.append("valid_without_live_final_install_evidence_sha256")
    if reported_valid and clean_string(report.get("final_install_stdout")) is None:
        issues.append("valid_without_live_final_install_stdout")
    if reported_valid and not sha256_string_valid(clean_string(report.get("final_install_stdout_sha256"))):
        issues.append("valid_without_live_final_install_stdout_sha256")
    if reported_valid:
        issues.extend(command_issues)
        issues.extend(bundle_summary_issues)
    shape_valid = not issues
    return {
        "valid": shape_valid and reported_valid,
        "shape_valid": shape_valid,
        "reported_valid": reported_valid,
        "issues": issues,
        "label": clean_string(report.get("label")),
        "family": clean_string(report.get("family")),
        "adb_ready": bool(report.get("adb_ready")),
        "install_requested": bool(report.get("install_requested")),
        "install_attempted": bool(report.get("install_attempted")),
        "force_upload_requested": bool(report.get("force_upload_requested")),
        "force_upload_attempted": bool(report.get("force_upload_attempted")),
        "install_mode": clean_string(report.get("install_mode")),
        "selected_serial": clean_string(report.get("selected_serial")),
        "command_count": len([item for item in list_value(report.get("commands")) if isinstance(item, dict)]),
        "adb_bundle_dir": clean_string(report.get("adb_bundle_dir")),
        "adb_bundle_manifest": clean_string(report.get("adb_bundle_manifest")),
        "adb_bundle_manifest_sha256": clean_string(report.get("adb_bundle_manifest_sha256")),
        "final_install_evidence": clean_string(report.get("final_install_evidence")),
        "final_install_evidence_sha256": clean_string(report.get("final_install_evidence_sha256")),
        "final_install_stdout": clean_string(report.get("final_install_stdout")),
        "final_install_stdout_sha256": clean_string(report.get("final_install_stdout_sha256")),
        "tap_watchface_requested": bool(report.get("tap_watchface_requested")),
        "field_proof_required": bool(report.get("field_proof_required")),
        "field_proof_valid": bool(validation.get("field_proof_valid")) or bool(summary.get("field_proof_valid")),
        "final_install_valid": bool(report.get("final_install_valid")) or bool(validation.get("final_install_valid")),
        "command_issues": command_issues,
        "bundle_summary_issues": bundle_summary_issues,
        "blocking_condition": clean_string(report.get("blocking_condition"))
        or clean_string(validation.get("blocking_condition")),
        "recovery_action": clean_string(report.get("recovery_action"))
        or clean_string(validation.get("recovery_action")),
    }


def live_test_command_issues(report: dict[str, Any]) -> list[str]:
    family = clean_string(report.get("family")) or "unknown_watch"
    commands = [item for item in list_value(report.get("commands")) if isinstance(item, dict)]
    issues: list[str] = []
    if not commands:
        return ["commands_missing"]
    if any(item.get("exit_code") != 0 for item in command_tree_commands(commands)):
        issues.append("command_exit_code_nonzero")
    if clean_string(report.get("selected_serial")) is None:
        issues.append("selected_serial_missing")
    if not command_contract_contains(commands, "agent_adb_bundle.py", "--analyze", "--strict"):
        issues.append("adb_bundle_command_missing")
    if bool(report.get("tap_watchface_requested")) and not command_contract_contains(
        commands,
        "agent_adb_bundle.py",
        "--tap-watchface",
    ):
        issues.append("adb_bundle_tap_watchface_missing")
    if not command_contract_contains(
        commands,
        "agent_final_install_evidence.py",
        "--probe-adb",
        "--adb-bundle",
        "--format",
        "json",
    ):
        issues.append("final_install_command_missing")
    if bool(report.get("tap_watchface_requested")) and not command_contract_contains(
        commands,
        "agent_final_install_evidence.py",
        "--tap-watchface",
    ):
        issues.append("final_install_tap_watchface_missing")
    if bool(report.get("force_upload_requested")) and not command_contract_contains(
        commands,
        "am",
        "start",
        "ai.etti.clawhark/.MainActivity",
        "ai.etti.clawhark.FORCE_UPLOAD",
    ):
        issues.append("force_upload_command_missing")
    install_mode = clean_string(report.get("install_mode"))
    if family == "samsung_watch5_pro":
        if install_mode != "watch5_predeploy":
            issues.append("watch5_install_mode")
        if not command_contract_contains(
            commands,
            "watch5_pro_predeploy.sh",
            "--install",
            "--require-device",
            "--require-hrv-runtime",
        ):
            issues.append("watch5_predeploy_command_missing")
    elif family == "pixel_watch":
        if install_mode != "adb_apks":
            issues.append("pixel_install_mode")
        app_install_present = command_leaf_contract_contains(
            commands,
            "adb",
            "install",
            "-r",
            "app-debug.apk",
        )
        watchface_install_present = command_leaf_contract_contains(
            commands,
            "adb",
            "install",
            "-r",
            "watchface-debug.apk",
        )
        if not app_install_present:
            issues.append("pixel_app_apk_install_command_missing")
        if not watchface_install_present:
            issues.append("pixel_watchface_apk_install_command_missing")
        if not (app_install_present and watchface_install_present):
            issues.append("pixel_direct_apk_install_command_missing")
    return issues


def live_test_bundle_summary_issues(report: dict[str, Any]) -> list[str]:
    summary = dict_value(report.get("adb_bundle_summary"))
    if not summary:
        return ["adb_bundle_summary_missing"]
    issues: list[str] = []
    expected_count = len(agent_field_proof_contract.FIELD_PROOF_REQUIREMENT_IDS)
    if not bool(summary.get("summary_present")):
        issues.append("adb_bundle_summary_not_present")
    if not bool(summary.get("field_proof_valid")):
        issues.append("field_proof_summary_not_valid")
    if clean_string(summary.get("field_proof_status")) != "pass":
        issues.append("field_proof_summary_not_pass")
    if positive_int_value(summary.get("field_proof_requirement_count")) != expected_count:
        issues.append("field_proof_requirement_count_mismatch")
    if positive_int_value(summary.get("field_proof_expected_requirement_count")) != expected_count:
        issues.append("field_proof_expected_requirement_count_mismatch")
    if string_list(summary.get("field_proof_failing_requirement_ids")):
        issues.append("field_proof_summary_has_failures")
    if string_list(summary.get("field_proof_warning_requirement_ids")):
        issues.append("field_proof_summary_has_warnings")
    if string_list(summary.get("field_proof_missing_requirement_ids")):
        issues.append("field_proof_summary_has_missing")
    if string_list(summary.get("field_proof_shape_issues")):
        issues.append("field_proof_summary_shape_issues")
    if not bool(summary.get("smoke_valid")):
        issues.append("adb_bundle_smoke_summary_not_valid")
    if not bool(summary.get("final_soak_valid")):
        issues.append("adb_bundle_final_soak_not_valid")
    smoke_checks = dict_value(summary.get("smoke_checks"))
    if not smoke_checks:
        issues.append("adb_bundle_smoke_checks_missing")
    elif any(value is not True for value in smoke_checks.values()):
        issues.append("adb_bundle_smoke_check_failed")
    if string_list(summary.get("missing_smoke_checks")):
        issues.append("adb_bundle_missing_smoke_checks")
    final_soak_checks = dict_value(summary.get("final_soak_checks"))
    if not final_soak_checks:
        issues.append("adb_bundle_final_soak_checks_missing")
    elif any(value is not True for value in final_soak_checks.values()):
        issues.append("adb_bundle_final_soak_check_failed")
    if string_list(summary.get("missing_final_soak_checks")):
        issues.append("adb_bundle_missing_final_soak_checks")
    if list_value(summary.get("missing_perfection_proof")):
        issues.append("adb_bundle_missing_perfection_proof")
    return issues


def command_contract_contains(commands: list[dict[str, Any]], *needles: str) -> bool:
    wanted = tuple(needle.lower() for needle in needles)
    for command in command_tree_commands(commands):
        haystack = " ".join(command_tokens(command)).lower()
        if all(needle in haystack for needle in wanted):
            return True
    return False


def command_leaf_contract_contains(commands: list[dict[str, Any]], *needles: str) -> bool:
    wanted = tuple(needle.lower() for needle in needles)
    for command in command_leaf_commands(commands):
        haystack = " ".join(command_tokens(command)).lower()
        if all(needle in haystack for needle in wanted):
            return True
    return False


def command_tokens(command: dict[str, Any]) -> list[str]:
    tokens = [str(item) for item in list_value(command.get("argv"))]
    tokens.extend(str(item) for item in list_value(command.get("command")))
    return tokens


def command_leaf_commands(commands: list[dict[str, Any]]) -> list[dict[str, Any]]:
    leaves: list[dict[str, Any]] = []
    for command in commands:
        children = [child for child in list_value(command.get("commands")) if isinstance(child, dict)]
        if children:
            leaves.extend(command_leaf_commands(children))
        else:
            leaves.append(command)
    return leaves


def command_tree_commands(commands: list[dict[str, Any]]) -> list[dict[str, Any]]:
    tree: list[dict[str, Any]] = []
    for command in commands:
        tree.append(command)
        children = [child for child in list_value(command.get("commands")) if isinstance(child, dict)]
        if children:
            tree.extend(command_tree_commands(children))
    return tree


def dict_value(value: Any) -> dict[str, Any]:
    return value if isinstance(value, dict) else {}


def list_value(value: Any) -> list[Any]:
    return value if isinstance(value, list) else []


def string_list(value: Any) -> list[str]:
    return [str(item) for item in value] if isinstance(value, list) else []


def clean_string(value: Any) -> str | None:
    if not isinstance(value, str):
        return None
    text = value.strip()
    return text or None


def positive_int_value(value: Any) -> int | None:
    if isinstance(value, bool):
        return None
    if isinstance(value, int) and value > 0:
        return value
    return None


def sha256_string_valid(value: str | None) -> bool:
    return isinstance(value, str) and len(value) == 64 and all(
        char in "0123456789abcdef" for char in value.lower()
    )
