#!/usr/bin/env python3
"""Create or validate final install evidence for the Agent completion audit."""

from __future__ import annotations

import argparse
import hashlib
import json
import math
import re
import subprocess
import sys
import time
from pathlib import Path
from typing import Any


SCRIPT_DIR = Path(__file__).resolve().parent
REPO_ROOT = SCRIPT_DIR.parents[2]
APP_PACKAGE = "ai.etti.clawhark"
FACE_PACKAGE = "ai.etti.clawhark.face"
REQUIRED_COMMON_CHECKS = [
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
    "post_install_pipeline_manifest",
]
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
ALLOWED_FACT_SOURCES = {
    "adb_probe",
    "post_install_pipeline_matrix",
    "external_confirmation",
}
REQUIRED_FACT_SOURCES = {
    "installed": {"adb_probe"},
    "watchface_package_installed": {"adb_probe"},
    "package_versions_current": {"adb_probe"},
    "watchface_selected": {"adb_probe"},
    "tested": {"adb_probe", "post_install_pipeline_matrix"},
    "mic_unsilenced": {"adb_probe"},
    "drive_upload_verified": {"adb_probe", "post_install_pipeline_matrix"},
    "watchface_opens_clawhark": {"adb_probe"},
    "agent_executor_contract_verified": {"adb_probe"},
    "watchface_decision_trace_verified": {"adb_probe"},
    "agent_drive_payload_verified": {"adb_probe"},
    "agent_watchface_plan_verified": {"adb_probe"},
    "agent_drive_background_verified": {"adb_probe"},
    "rotation_locked": {"adb_probe"},
    "hrv_verified": {"adb_probe", "post_install_pipeline_matrix"},
}
SHA256_RE = re.compile(r"^[0-9a-fA-F]{64}$")
MD5_RE = re.compile(r"^[0-9a-fA-F]{32}$")
BACKGROUND_FILE_RE = re.compile(r"^[A-Za-z0-9._ -]{1,96}\.(png|jpg|jpeg)$", re.IGNORECASE)
GRADLE_VERSION_CODE_RE = re.compile(r"\bversionCode\s*=\s*(\d+)")
GRADLE_VERSION_NAME_RE = re.compile(r'\bversionName\s*=\s*"([^"]+)"')
PACKAGE_VERSION_CODE_RE = re.compile(r"\bversionCode\s*=?\s*'?(\d+)")
PACKAGE_VERSION_NAME_RE = re.compile(r"\bversionName\s*=?\s*'?([^'\s]+)")
FACE_PACKAGE_RE = re.compile(r"(?:^|[^A-Za-z0-9_.])ai\.etti\.clawhark\.face(?:[^A-Za-z0-9_.]|$)")
GENERIC_WFF_RUNTIME_RE = re.compile(
    r"com\.(?:samsung|google)\.wear\.watchface\.runtime/.+DeclarativeWatchFaceRuntime\d*"
)
AUDIO_PACK_RE = re.compile(r"(?:^|\s)pack:ai\.etti\.clawhark(?:\s|$)")
MIC_SOURCE_RE = re.compile(r"\bsource(?:\s+client)?=MIC\b", re.IGNORECASE)
UNSILENCED_RE = re.compile(r"\bsilenced\s*:\s*false\b|\bnot\s+silenced\b", re.IGNORECASE)
MIN_AGENT_WATCHFACE_LINES = 3
MAX_BACKGROUND_BYTES = 1_048_576
REQUIRED_STANDING_DIRECTIVES = (
    "always_on_microphone",
    "sensor_quality_and_stress",
    "cycling_zone_2",
    "multi_watch_data_completeness",
    "battery_16h",
    "drive_control_plane_integrity",
)
EXECUTOR_ROLE_DECISION_CONTRACT = {
    "DirectAgentExecutor": ("ExecuteAgent", "Agent"),
    "JustInTimeOverlay": ("ApplyLocalOverlay", "WatchOverlay"),
    "SafetyRecovery": ("SafetyPreempt", "WatchSafety"),
}
WATCHFACE_DECISION_TRACE_PROBE_FIELDS = (
    "watchface_decision_trace_schema_version",
    "watchface_decision_trace_surface",
    "watchface_decision_trace_presentation_mode",
    "watchface_decision_trace_owner",
    "watchface_decision_trace_outcome",
    "watchface_decision_trace_reason",
    "watchface_decision_trace_why",
    "watchface_decision_trace_decision_authority",
    "watchface_decision_trace_agent_is_authority",
    "watchface_decision_trace_executor_role",
    "watchface_decision_trace_requested_mode",
    "watchface_decision_trace_executed_mode",
    "watchface_decision_trace_feedback_key",
    "watchface_decision_trace_evidence",
    "watchface_decision_trace_evidence_count",
    "watchface_decision_trace_evidence_present",
    "watchface_decision_trace_visible_lines",
    "watchface_decision_trace_visible_line_count",
    "watchface_decision_trace_payload_drive_backed",
    "watchface_decision_trace_payload_expired",
    "watchface_decision_trace_payload_decision_id",
    "watchface_decision_trace_payload_updated_at_ms",
    "watchface_decision_trace_payload_expires_at_ms",
    "watchface_decision_trace_agent_present",
    "watchface_decision_trace_local_dynamic_present",
    "watchface_decision_trace_local_overlay_present",
    "watchface_decision_trace_agent_can_learn",
    "watchface_decision_trace_candidate_dynamic_present",
    "watchface_decision_trace_candidate_dynamic_mode",
    "watchface_decision_trace_candidate_dynamic_priority",
    "watchface_decision_trace_candidate_dynamic_priority_base",
    "watchface_decision_trace_candidate_dynamic_priority_source",
    "watchface_decision_trace_candidate_dynamic_priority_reason",
    "watchface_decision_trace_candidate_dynamic_feedback_key",
    "watchface_decision_trace_selected_dynamic_present",
    "watchface_decision_trace_selected_dynamic_mode",
    "watchface_decision_trace_selected_dynamic_priority",
    "watchface_decision_trace_selected_dynamic_priority_base",
    "watchface_decision_trace_selected_dynamic_priority_source",
    "watchface_decision_trace_selected_dynamic_priority_reason",
    "watchface_decision_trace_selected_dynamic_feedback_key",
    "watchface_decision_trace_competing_dynamic_present",
    "watchface_decision_trace_competing_dynamic_mode",
    "watchface_decision_trace_competing_dynamic_priority",
    "watchface_decision_trace_competing_dynamic_priority_base",
    "watchface_decision_trace_competing_dynamic_priority_source",
    "watchface_decision_trace_competing_dynamic_priority_reason",
    "watchface_decision_trace_competing_dynamic_feedback_key",
    "watchface_decision_trace_local_dynamic_mode",
    "watchface_decision_trace_local_dynamic_priority",
    "watchface_decision_trace_local_dynamic_priority_base",
    "watchface_decision_trace_local_dynamic_priority_source",
    "watchface_decision_trace_local_dynamic_priority_reason",
    "watchface_decision_trace_local_dynamic_feedback_key",
    "watchface_decision_trace_agent_dynamic_present",
    "watchface_decision_trace_agent_dynamic_mode",
    "watchface_decision_trace_agent_dynamic_priority",
    "watchface_decision_trace_agent_dynamic_priority_base",
    "watchface_decision_trace_agent_dynamic_priority_source",
    "watchface_decision_trace_agent_dynamic_priority_reason",
    "watchface_decision_trace_agent_dynamic_feedback_key",
)


def main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--pipeline-dir", type=Path, help="Output directory from agent_export_pipeline.py")
    parser.add_argument(
        "--device",
        action="append",
        default=[],
        metavar="LABEL=FAMILY",
        help="Device label and family, e.g. pixel=pixel_watch; repeat for each watch.",
    )
    parser.add_argument(
        "--serial",
        action="append",
        default=[],
        metavar="LABEL=ADB_SERIAL",
        help="ADB serial for a device label; repeat when --probe-adb is used.",
    )
    parser.add_argument(
        "--adb-bundle",
        action="append",
        default=[],
        metavar="LABEL=DIR",
        help=(
            "Use a fresh agent_adb_bundle.py output directory as ADB probe evidence for a label. "
            "Live --probe-adb evidence wins when reachable; otherwise the bundle can prove the same checks."
        ),
    )
    parser.add_argument(
        "--adb-bundle-max-age-minutes",
        type=int,
        default=120,
        help="Maximum accepted age for --adb-bundle evidence when creating final install proof.",
    )
    parser.add_argument("--probe-adb", action="store_true", help="Probe packages/status files over ADB.")
    parser.add_argument(
        "--tap-watchface",
        action="store_true",
        help="With --probe-adb, tap the screen center and check ClawHark becomes the top activity.",
    )
    parser.add_argument("--adb", default="adb", help="ADB executable path.")
    parser.add_argument(
        "--confirm-installed",
        action="append",
        default=[],
        metavar="LABEL",
        help="Mark app/watchface install as externally verified for this label.",
    )
    parser.add_argument(
        "--confirm-tested",
        action="append",
        default=[],
        metavar="LABEL",
        help="Mark post-install runtime testing as externally verified for this label.",
    )
    parser.add_argument(
        "--confirm-mic-unsilenced",
        action="append",
        default=[],
        metavar="LABEL",
        help="Mark unsilenced ClawHark MIC evidence as externally verified for this label.",
    )
    parser.add_argument(
        "--confirm-drive-upload",
        action="append",
        default=[],
        metavar="LABEL",
        help="Mark Drive upload/manifest success as externally verified for this label.",
    )
    parser.add_argument(
        "--confirm-watchface-opens",
        action="append",
        default=[],
        metavar="LABEL",
        help="Mark watchface tap launching ClawHark as externally verified for this label.",
    )
    parser.add_argument(
        "--confirm-hrv",
        action="append",
        default=[],
        metavar="LABEL",
        help="Mark HRV as externally verified for this label; required for Samsung Watch5 Pro.",
    )
    parser.add_argument(
        "--confirm-source",
        action="append",
        default=[],
        metavar="LABEL=NOTE",
        help="Required note when any --confirm-* flag is used for a label; name the external evidence source.",
    )
    parser.add_argument("--output", type=Path, help="Write evidence JSON to this path.")
    parser.add_argument("--validate", type=Path, help="Validate an existing final install evidence JSON.")
    parser.add_argument("--format", choices=("json", "markdown"), default="json")
    parser.add_argument("--strict", action="store_true", help="Exit non-zero when evidence is incomplete.")
    args = parser.parse_args(argv)

    if args.validate:
        evidence = json.loads(args.validate.read_text())
    else:
        if not args.pipeline_dir:
            parser.error("--pipeline-dir is required unless --validate is used")
        if not args.device:
            parser.error("at least one --device LABEL=FAMILY is required unless --validate is used")
        evidence = build_evidence(
            pipeline_dir=args.pipeline_dir,
            device_specs=args.device,
            serial_specs=args.serial,
            adb=args.adb,
            probe_adb=args.probe_adb,
            tap_watchface=args.tap_watchface,
            adb_bundle_specs=args.adb_bundle,
            adb_bundle_max_age_minutes=args.adb_bundle_max_age_minutes,
            confirmations={
                "installed": set(args.confirm_installed),
                "tested": set(args.confirm_tested),
                "mic_unsilenced": set(args.confirm_mic_unsilenced),
                "drive_upload_verified": set(args.confirm_drive_upload),
                "watchface_opens_clawhark": set(args.confirm_watchface_opens),
                "hrv_verified": set(args.confirm_hrv),
                "source": dict(parse_key_value(spec, "--confirm-source") for spec in args.confirm_source),
            },
        )
        if args.output:
            args.output.parent.mkdir(parents=True, exist_ok=True)
            args.output.write_text(json.dumps(evidence, indent=2, sort_keys=True) + "\n")

    validation = validate_evidence(evidence)
    result = {"evidence": evidence, "validation": validation}
    if args.format == "markdown":
        print(render_markdown(result))
    else:
        print(json.dumps(result, indent=2, sort_keys=True))
    return 1 if args.strict and not validation["valid"] else 0


def build_evidence(
    *,
    pipeline_dir: Path,
    device_specs: list[str],
    serial_specs: list[str],
    adb: str,
    probe_adb: bool,
    tap_watchface: bool,
    adb_bundle_specs: list[str],
    adb_bundle_max_age_minutes: int,
    confirmations: dict[str, set[str]],
) -> dict[str, Any]:
    pipeline_dir = pipeline_dir.resolve()
    manifest_path = pipeline_dir / "manifest.json"
    matrix_path = pipeline_dir / "multi_watch_readiness.json"
    manifest_sha256 = file_sha256(manifest_path)
    manifest = load_json(manifest_path)
    matrix = load_json(matrix_path)
    expected_package_versions = expected_package_versions_from_repo()
    matrix_by_label = {
        str(watch.get("label")): watch
        for watch in list_value(matrix.get("watches"))
        if isinstance(watch, dict)
    }
    serials = dict(parse_key_value(spec, "--serial") for spec in serial_specs)
    adb_bundles = {
        label: Path(path).resolve()
        for label, path in (parse_key_value(spec, "--adb-bundle") for spec in adb_bundle_specs)
    }
    devices = []
    for spec in device_specs:
        label, family = parse_key_value(spec, "--device")
        matrix_watch = matrix_by_label.get(label, {})
        live_probe = (
            probe_device(adb, serials.get(label), tap_watchface, expected_package_versions)
            if probe_adb
            else {}
        )
        bundle_probe = (
            probe_device_from_adb_bundle(
                adb_bundles[label],
                tap_watchface=tap_watchface,
                expected_package_versions=expected_package_versions,
                max_age_minutes=adb_bundle_max_age_minutes,
            )
            if label in adb_bundles
            else {}
        )
        probe = select_adb_probe(live_probe, bundle_probe)
        installed, installed_source = first_true_source(
            (adb_install_probe_details_verified(probe), "adb_probe"),
            (label in confirmations["installed"], "external_confirmation"),
        )
        watchface_package_installed, watchface_package_source = first_true_source(
            (adb_watchface_package_install_probe_details_verified(probe), "adb_probe"),
            (label in confirmations["installed"], "external_confirmation"),
        )
        package_versions_current, package_versions_source = first_true_source(
            (package_version_probe_details_verified(probe), "adb_probe"),
        )
        watchface_selected, watchface_selected_source = first_true_source(
            (adb_watchface_selection_probe_details_verified(probe), "adb_probe"),
        )
        tested, tested_source = first_true_source(
            (adb_runtime_testing_verified(probe), "adb_probe"),
            (bool(matrix_watch.get("ready")), "post_install_pipeline_matrix"),
            (label in confirmations["tested"], "external_confirmation"),
        )
        mic_unsilenced_value, mic_unsilenced_source = first_true_source(
            (adb_mic_probe_details_verified(probe), "adb_probe"),
            (label in confirmations["mic_unsilenced"], "external_confirmation"),
        )
        drive_upload_verified, drive_source = first_true_source(
            (check_status(matrix_watch, "drive_manifest_integrity") == "pass", "post_install_pipeline_matrix"),
            (adb_drive_upload_probe_details_verified(probe), "adb_probe"),
            (label in confirmations["drive_upload_verified"], "external_confirmation"),
        )
        watchface_opens_clawhark, watchface_opens_source = first_true_source(
            (adb_watchface_tap_probe_details_verified(probe), "adb_probe"),
            (label in confirmations["watchface_opens_clawhark"], "external_confirmation"),
        )
        agent_executor_contract_verified, agent_executor_source = first_true_source(
            (adb_agent_executor_contract_probe_details_verified(probe), "adb_probe"),
        )
        watchface_trace_value, watchface_trace_source = first_true_source(
            (adb_watchface_decision_trace_probe_details_verified(probe), "adb_probe"),
        )
        agent_drive_payload_verified, agent_drive_payload_source = first_true_source(
            (adb_drive_payload_probe_details_verified(probe), "adb_probe"),
        )
        agent_watchface_plan_verified, agent_watchface_plan_source = first_true_source(
            (adb_watchface_plan_probe_details_verified(probe), "adb_probe"),
        )
        agent_drive_background_verified, agent_drive_background_source = first_true_source(
            (adb_background_probe_details_verified(probe), "adb_probe"),
        )
        rotation_locked, rotation_source = first_true_source(
            (adb_rotation_lock_probe_details_verified(probe), "adb_probe"),
        )
        device = {
            "label": label,
            "family": family,
            "serial": serials.get(label),
            "app_package": APP_PACKAGE,
            "watchface_package": FACE_PACKAGE,
            "installed": installed,
            "watchface_package_installed": watchface_package_installed,
            "package_versions_current": package_versions_current,
            "watchface_selected": watchface_selected,
            "tested": tested,
            "mic_unsilenced": mic_unsilenced_value,
            "drive_upload_verified": drive_upload_verified,
            "watchface_opens_clawhark": watchface_opens_clawhark,
            "agent_executor_contract_verified": agent_executor_contract_verified,
            "watchface_decision_trace_verified": watchface_trace_value,
            "agent_drive_payload_verified": agent_drive_payload_verified,
            "agent_watchface_plan_verified": agent_watchface_plan_verified,
            "agent_drive_background_verified": agent_drive_background_verified,
            "rotation_locked": rotation_locked,
            "post_install_pipeline_manifest": str(manifest_path),
            "post_install_pipeline_manifest_sha256": manifest_sha256,
            "post_install_pipeline_matrix": str(matrix_path),
            "post_install_pipeline_overall_ready": bool(manifest.get("overall_ready")),
            "adb_probe": probe,
        }
        add_source_fields(
            device,
            {
                "installed": installed_source,
                "watchface_package_installed": watchface_package_source,
                "package_versions_current": package_versions_source,
                "watchface_selected": watchface_selected_source,
                "tested": tested_source,
                "mic_unsilenced": mic_unsilenced_source,
                "drive_upload_verified": drive_source,
                "watchface_opens_clawhark": watchface_opens_source,
                "agent_executor_contract_verified": agent_executor_source,
                "watchface_decision_trace_verified": watchface_trace_source,
                "agent_drive_payload_verified": agent_drive_payload_source,
                "agent_watchface_plan_verified": agent_watchface_plan_source,
                "agent_drive_background_verified": agent_drive_background_source,
                "rotation_locked": rotation_source,
            },
        )
        confirmation_note = dict_value(confirmations).get("source", {}).get(label)
        if confirmation_note:
            device["external_confirmation_note"] = confirmation_note
        if family == "samsung_watch5_pro":
            hrv_matrix_component_verified = check_status(matrix_watch, "hrv_to_ability") == "pass"
            hrv_matrix_watch_ready = bool(matrix_watch.get("ready"))
            hrv_matrix_overall_ready = bool(matrix.get("overall_ready"))
            hrv_pipeline_overall_ready = bool(manifest.get("overall_ready"))
            hrv_matrix_final_ready = (
                hrv_matrix_component_verified
                and hrv_matrix_watch_ready
                and hrv_matrix_overall_ready
                and hrv_pipeline_overall_ready
            )
            hrv_verified_value, hrv_source = first_true_source(
                (hrv_matrix_final_ready, "post_install_pipeline_matrix"),
                (bool(probe.get("hrv_verified")), "adb_probe"),
                (label in confirmations["hrv_verified"], "external_confirmation"),
            )
            device["hrv_verified"] = hrv_verified_value
            device["hrv_matrix_component_verified"] = hrv_matrix_component_verified
            device["hrv_matrix_watch_ready"] = hrv_matrix_watch_ready
            device["hrv_matrix_overall_ready"] = hrv_matrix_overall_ready
            device["hrv_pipeline_overall_ready"] = hrv_pipeline_overall_ready
            if hrv_source:
                device["hrv_verified_source"] = hrv_source
        devices.append(device)
    return {
        "schema_version": 1,
        "role": "clawhark_final_install_evidence",
        "app_package": APP_PACKAGE,
        "watchface_package": FACE_PACKAGE,
        "expected_package_versions": expected_package_versions,
        "pipeline_manifest": str(manifest_path),
        "pipeline_manifest_sha256": manifest_sha256,
        "pipeline_overall_ready": bool(manifest.get("overall_ready")),
        "devices": devices,
    }


def probe_device(
    adb: str,
    serial: str | None,
    tap_watchface: bool,
    expected_package_versions: dict[str, Any],
) -> dict[str, Any]:
    if not serial:
        return {"adb_reachable": False, "probe_error": "missing_serial"}
    probe: dict[str, Any] = {"adb_serial": serial}
    if is_network_serial(serial):
        host, port = split_network_serial(serial)
        if host is not None:
            probe["adb_connect_host"] = host
        if port is not None:
            probe["adb_connect_port"] = port
        connection = adb_connect(adb, serial)
        probe["adb_connect_exit_code"] = connection["exit_code"]
        connect_stdout = clean_string(connection.get("stdout"))
        connect_stderr = clean_string(connection.get("stderr"))
        if connect_stdout is not None:
            probe["adb_connect_stdout"] = compact_error(connect_stdout)
        connect_error = connect_stderr or (
            connect_stdout if adb_connect_reported_failure(connect_stdout or "", connect_stderr or "") else None
        )
        if connect_error is not None:
            probe["adb_connect_error"] = compact_error(connect_error)
        if connection["exit_code"] != 0 or adb_connect_reported_failure(connect_stdout or "", connect_stderr or ""):
            failure_kind = adb_connect_failure_kind(connect_stdout or "", connect_stderr or "")
            probe["adb_connect_failure_kind"] = failure_kind
            probe["adb_connect_recovery_action"] = adb_connect_recovery_action(failure_kind)
            if failure_kind == "connection_refused":
                probe["adb_connect_port_open"] = False
            probe["adb_reachable"] = False
            probe["probe_error"] = "adb_connect_failed"
            return probe
    reachability = adb_get_state(adb, serial)
    probe["adb_get_state_exit_code"] = reachability["exit_code"]
    adb_state = clean_string(reachability.get("stdout"))
    if adb_state is not None:
        probe["adb_state"] = adb_state.splitlines()[0].strip()
    error = clean_string(reachability.get("stderr")) or (
        clean_string(reachability.get("stdout")) if reachability["exit_code"] != 0 else None
    )
    if error is not None:
        probe["adb_get_state_error"] = compact_error(error)
    probe["adb_reachable"] = reachability["exit_code"] == 0 and probe.get("adb_state") == "device"
    if not probe["adb_reachable"]:
        probe["probe_error"] = "adb_unreachable"
        return probe
    probe.update(rotation_lock_probe_details(adb, serial))
    app_path = adb_shell(adb, serial, "pm", "path", APP_PACKAGE)
    face_path = adb_shell(adb, serial, "pm", "path", FACE_PACKAGE)
    app_installed = app_path["exit_code"] == 0 and APP_PACKAGE in app_path["stdout"]
    face_installed = face_path["exit_code"] == 0 and FACE_PACKAGE in face_path["stdout"]
    probe["app_package_path_readable"] = app_path["exit_code"] == 0 and bool(app_path["stdout"].strip())
    probe["app_package_path_exact_package"] = app_installed
    probe["watchface_package_path_readable"] = (
        face_path["exit_code"] == 0 and bool(face_path["stdout"].strip())
    )
    probe["watchface_package_path_exact_package"] = face_installed
    probe["app_package_installed"] = app_installed
    probe["watchface_package_installed"] = face_installed
    probe["installed"] = app_installed and face_installed
    probe.update(package_version_probe_details(adb, serial, expected_package_versions))
    wallpaper = adb_shell(adb, serial, "dumpsys", "wallpaper")
    probe["watchface_selection_readable"] = bool(wallpaper["stdout"].strip()) if wallpaper["exit_code"] == 0 else False
    selection_kind = watchface_selection_kind(wallpaper["stdout"]) if wallpaper["exit_code"] == 0 else None
    if selection_kind is not None:
        probe["watchface_selection_kind"] = selection_kind
    if selection_kind == "generic_wff_runtime":
        runtime_component = generic_wff_runtime_component(wallpaper["stdout"])
        if runtime_component is not None:
            probe["watchface_selected_runtime_component"] = runtime_component
    status = adb_shell(adb, serial, "run-as", APP_PACKAGE, "cat", "files/status/clawhark_status.json")
    status_json = parse_json_or_empty(status["stdout"]) if status["exit_code"] == 0 else {}
    agent_face_file = adb_exec_out(
        adb,
        serial,
        "run-as",
        APP_PACKAGE,
        "cat",
        "files/status/agent_face.json",
    )
    agent_face_file_details = agent_face_payload_file_details(
        agent_face_file["stdout"] if agent_face_file["exit_code"] == 0 else None
    )
    status_json.update(agent_face_file_details)
    health = adb_shell(adb, serial, "run-as", APP_PACKAGE, "cat", "files/status/health_latest.json")
    health_json = parse_json_or_empty(health["stdout"]) if health["exit_code"] == 0 else {}
    background_metadata = adb_shell(
        adb,
        serial,
        "run-as",
        APP_PACKAGE,
        "cat",
        "files/status/agent_face_background.meta.json",
    )
    background_metadata_json = (
        parse_json_or_empty(background_metadata["stdout"])
        if background_metadata["exit_code"] == 0
        else {}
    )
    background_file = adb_shell(
        adb,
        serial,
        "run-as",
        APP_PACKAGE,
        "ls",
        "-l",
        "files/status/agent_face_background",
    )
    background_file_bytes = parse_ls_size(background_file["stdout"]) if background_file["exit_code"] == 0 else None
    probe["status_readable"] = bool(status_json)
    probe.update(agent_face_file_details)
    probe["health_readable"] = bool(health_json)
    probe["background_metadata_readable"] = bool(background_metadata_json)
    probe["background_file_present"] = background_file_bytes is not None
    probe["watchface_status_package_installed"] = bool(status_json.get("watchface_package_installed"))
    probe["watchface_status_version_aligned"] = bool(status_json.get("watchface_version_aligned"))
    screenshot_probe: dict[str, Any] = {}
    if selection_kind == "generic_wff_runtime":
        screenshot_probe = capture_screenshot_probe(adb, serial)
        for key, value in screenshot_probe.items():
            probe[f"watchface_screenshot_{key}"] = value
    probe["watchface_selected"] = watchface_selection_verified(
        selection_kind=selection_kind,
        face_installed=face_installed,
        status=status_json,
        screenshot_probe=screenshot_probe,
    )
    if probe["watchface_selected"]:
        probe["watchface_selected_package"] = FACE_PACKAGE
    if background_file_bytes is not None:
        probe["background_file_bytes"] = background_file_bytes
    requested_background = normalized_background_file_name(
        status_json.get("agent_face_background_drive_file_name")
    ) or normalized_background_file_name(status_json.get("agent_face_background_image"))
    metadata_background = normalized_background_file_name(
        background_metadata_json.get("drive_file_name")
    )
    if requested_background is not None:
        probe["agent_face_background_drive_file_name"] = requested_background
    if metadata_background is not None:
        probe["background_metadata_drive_file_name"] = metadata_background
    metadata_drive_size = positive_int_value(background_metadata_json.get("drive_size_bytes"))
    metadata_cached_at_ms = positive_int_value(background_metadata_json.get("cached_at_ms"))
    if metadata_drive_size is not None:
        probe["background_metadata_drive_size_bytes"] = metadata_drive_size
    if metadata_cached_at_ms is not None:
        probe["background_metadata_cached_at_ms"] = metadata_cached_at_ms
    probe["background_metadata_drive_file_id_present"] = (
        clean_string(background_metadata_json.get("drive_file_id")) is not None
    )
    probe["background_metadata_drive_modified_time_present"] = (
        clean_string(background_metadata_json.get("drive_modified_time")) is not None
    )
    probe["background_file_matches_drive_size"] = (
        background_file_bytes is not None
        and metadata_drive_size is not None
        and background_file_bytes == metadata_drive_size
    )
    audio_dump = adb_shell(adb, serial, "dumpsys", "audio")
    probe["mic_audio_dumpsys_exit_code"] = audio_dump["exit_code"]
    audio_error = clean_string(audio_dump.get("stderr")) or (
        clean_string(audio_dump.get("stdout")) if audio_dump["exit_code"] != 0 else None
    )
    if audio_error is not None:
        probe["mic_audio_dumpsys_error"] = compact_error(audio_error)
    audio_evidence = (
        mic_audio_dumpsys_evidence(audio_dump["stdout"])
        if audio_dump["exit_code"] == 0
        else {
            "readable": False,
            "exact_package": False,
            "mic_source": False,
            "unsilenced": False,
            "verified": False,
        }
    )
    mic_status_ok = mic_unsilenced(status_json)
    probe["mic_status_unsilenced"] = mic_status_ok
    probe["mic_status_recording"] = (
        bool(status_json.get("recording")) or bool(status_json.get("recorder_service_recording"))
    )
    probe["mic_status_audio_record_active"] = bool(status_json.get("audio_record_active"))
    probe["mic_status_hardware_active"] = bool(status_json.get("mic_hardware_active"))
    probe["mic_status_session_present"] = bool(status_json.get("mic_session_present"))
    probe["mic_status_session_active"] = bool(status_json.get("mic_session_active"))
    probe["mic_status_session_observable"] = bool(status_json.get("mic_session_observable"))
    audio_session_id = positive_int_value(status_json.get("audio_session_id"))
    if audio_session_id is not None:
        probe["mic_status_audio_session_id"] = audio_session_id
    probe["mic_audio_dumpsys_readable"] = bool(audio_evidence["readable"])
    probe["mic_audio_dumpsys_exact_package"] = bool(audio_evidence["exact_package"])
    probe["mic_audio_dumpsys_mic_source"] = bool(audio_evidence["mic_source"])
    probe["mic_audio_dumpsys_unsilenced"] = bool(audio_evidence["unsilenced"])
    probe["mic_audio_dumpsys_verified"] = bool(audio_evidence["verified"])
    probe["mic_unsilenced"] = mic_status_ok and bool(audio_evidence["verified"])
    drive_details = drive_upload_probe_details(status_json)
    probe.update(drive_details)
    for key in (
        "watch_executor_role",
        "agent_execution_owner",
        "agent_execution_outcome",
        "agent_execution_reason",
        "agent_executed_mode",
        "agent_execution_feedback_key",
    ):
        value = clean_string(status_json.get(key))
        if value is not None:
            probe[key] = value
    for key in WATCHFACE_DECISION_TRACE_PROBE_FIELDS:
        if key in status_json:
            probe[key] = status_json[key]
    execution_evidence = string_list(status_json.get("agent_execution_evidence"))
    probe["agent_execution_evidence_present"] = bool(execution_evidence)
    if execution_evidence:
        probe["agent_execution_evidence_count"] = len(execution_evidence)
    executor_diagnostics = agent_executor_contract_diagnostics(status_json)
    watchface_trace_diagnostics = watchface_decision_trace_diagnostics(status_json)
    drive_payload_diagnostics = agent_drive_payload_diagnostics(status_json)
    watchface_plan_diagnostics = agent_watchface_plan_diagnostics(status_json)
    drive_background_diagnostics = agent_drive_background_diagnostics(
        status_json,
        background_metadata_json,
        background_file_bytes,
    )
    probe["agent_executor_contract_diagnostics"] = executor_diagnostics
    probe["agent_executor_contract_blockers"] = executor_diagnostics["failures"]
    probe["agent_executor_contract_verified"] = bool(executor_diagnostics["verified"])
    probe["watchface_decision_trace_diagnostics"] = watchface_trace_diagnostics
    probe["watchface_decision_trace_blockers"] = watchface_trace_diagnostics["failures"]
    probe["watchface_decision_trace_verified"] = bool(watchface_trace_diagnostics["verified"])
    probe["agent_drive_payload_diagnostics"] = drive_payload_diagnostics
    probe["agent_drive_payload_blockers"] = drive_payload_diagnostics["failures"]
    probe["agent_drive_payload_verified"] = bool(drive_payload_diagnostics["verified"])
    probe["agent_watchface_plan_diagnostics"] = watchface_plan_diagnostics
    probe["agent_watchface_plan_blockers"] = watchface_plan_diagnostics["failures"]
    probe["agent_watchface_plan_verified"] = bool(watchface_plan_diagnostics["verified"])
    probe["agent_drive_background_diagnostics"] = drive_background_diagnostics
    probe["agent_drive_background_blockers"] = drive_background_diagnostics["failures"]
    probe["agent_drive_background_verified"] = bool(drive_background_diagnostics["verified"])
    probe.update(hrv_probe_details(health_json, status_json))
    if tap_watchface:
        probe.update(tap_face_activity_evidence(adb, serial))
    return probe


def select_adb_probe(live_probe: dict[str, Any], bundle_probe: dict[str, Any]) -> dict[str, Any]:
    if live_probe and live_probe.get("adb_reachable") is True:
        if bundle_probe:
            live_probe["adb_bundle_fallback_available"] = True
            if "adb_bundle_manifest_sha256" in bundle_probe:
                live_probe["adb_bundle_fallback_manifest_sha256"] = bundle_probe[
                    "adb_bundle_manifest_sha256"
                ]
        return live_probe
    if bundle_probe:
        if live_probe:
            bundle_probe["live_adb_probe_attempted"] = True
            for key in (
                "adb_serial",
                "adb_connect_failure_kind",
                "adb_connect_recovery_action",
                "probe_error",
            ):
                if key in live_probe:
                    bundle_probe[f"live_{key}"] = live_probe[key]
        return bundle_probe
    return live_probe


def probe_device_from_adb_bundle(
    bundle_dir: Path,
    *,
    tap_watchface: bool,
    expected_package_versions: dict[str, Any],
    max_age_minutes: int,
) -> dict[str, Any]:
    manifest_path = bundle_dir / "adb_bundle_manifest.json"
    manifest = load_json_or_empty(manifest_path)
    collected_at_ms = positive_int_value(manifest.get("collected_at_ms"))
    now_ms = int(time.time() * 1000)
    max_age_ms = max(1, max_age_minutes) * 60 * 1000
    age_ms = (now_ms - collected_at_ms) if collected_at_ms is not None else None
    manifest_validation = dict_value(manifest.get("validation"))
    failures: list[str] = []
    if not manifest_path.is_file():
        failures.append("adb_bundle_manifest_missing")
    if manifest.get("role") != "clawhark_adb_bundle":
        failures.append("adb_bundle_role")
    if manifest.get("package") != APP_PACKAGE:
        failures.append("adb_bundle_app_package")
    if manifest.get("watchface_package") != FACE_PACKAGE:
        failures.append("adb_bundle_watchface_package")
    if manifest_validation and not bool(manifest_validation.get("valid")):
        failures += [f"adb_bundle_validation:{item}" for item in string_list(manifest_validation.get("failures"))]
    elif not manifest_validation:
        failures.append("adb_bundle_validation_missing")
    if collected_at_ms is None:
        failures.append("adb_bundle_collected_at_ms")
    elif age_ms is not None and age_ms > max_age_ms:
        failures.append("adb_bundle_stale")
    if tap_watchface and not bool(manifest.get("tap_watchface_collected")):
        failures.append("adb_bundle_tap_watchface_missing")

    probe: dict[str, Any] = {
        "adb_reachable": not failures,
        "adb_probe_source_kind": "adb_bundle",
        "adb_bundle_dir": str(bundle_dir),
        "adb_bundle_manifest": str(manifest_path),
        "adb_bundle_manifest_readable": bool(manifest),
        "adb_bundle_manifest_valid": bool(manifest_validation.get("valid")),
        "adb_bundle_fresh": not any(item == "adb_bundle_stale" for item in failures),
        "adb_bundle_max_age_minutes": max_age_minutes,
    }
    if manifest_path.is_file():
        probe["adb_bundle_manifest_sha256"] = file_sha256(manifest_path)
    if collected_at_ms is not None:
        probe["adb_bundle_collected_at_ms"] = collected_at_ms
    if age_ms is not None:
        probe["adb_bundle_age_ms"] = max(0, age_ms)
    serial = clean_string(manifest.get("serial"))
    if serial is not None:
        probe["adb_serial"] = serial
    if failures:
        probe["probe_error"] = "adb_bundle_stale" if "adb_bundle_stale" in failures else "adb_bundle_invalid"
        probe["adb_bundle_failures"] = sorted(set(failures))
        return probe

    status_json = load_json_or_empty(bundle_dir / "status" / "clawhark_status.json")
    agent_face_file_details = agent_face_payload_file_details_from_path(
        bundle_dir / "status" / "agent_face.json"
    )
    status_json.update(agent_face_file_details)
    health_json = load_json_or_empty(bundle_dir / "status" / "health_latest.json")
    background_metadata_json = load_json_or_empty(
        bundle_dir / "status" / "agent_face_background.meta.json"
    )
    background_path = bundle_dir / "status" / "agent_face_background"
    background_file_bytes = background_path.stat().st_size if background_path.is_file() else None
    app_path_stdout = read_text_or_empty(bundle_dir / f"pm-path-{APP_PACKAGE}.txt")
    face_path_stdout = read_text_or_empty(bundle_dir / f"pm-path-{FACE_PACKAGE}.txt")
    app_dump_stdout = read_text_or_empty(bundle_dir / f"package-{APP_PACKAGE}.txt")
    face_dump_stdout = read_text_or_empty(bundle_dir / f"package-{FACE_PACKAGE}.txt")
    wallpaper_stdout = read_text_or_empty(bundle_dir / "dumpsys-wallpaper.txt")
    audio_stdout = read_text_or_empty(bundle_dir / "dumpsys-audio.txt")
    activity_stdout = read_text_or_empty(bundle_dir / "watchface-tap-activity.txt")
    screenshot_probe = screenshot_probe_from_file(bundle_dir / "screencap.png")

    probe.update(rotation_lock_probe_details_from_bundle(bundle_dir))
    app_installed = APP_PACKAGE in app_path_stdout
    face_installed = FACE_PACKAGE in face_path_stdout
    probe["app_package_path_readable"] = bool(app_path_stdout.strip())
    probe["app_package_path_exact_package"] = app_installed
    probe["watchface_package_path_readable"] = bool(face_path_stdout.strip())
    probe["watchface_package_path_exact_package"] = face_installed
    probe["app_package_installed"] = app_installed
    probe["watchface_package_installed"] = face_installed
    probe["installed"] = app_installed and face_installed
    probe.update(
        package_version_probe_details_from_outputs(
            app_dump_stdout=app_dump_stdout,
            watchface_dump_stdout=face_dump_stdout,
            app_dump_ok=bool(app_dump_stdout.strip()),
            watchface_dump_ok=bool(face_dump_stdout.strip()),
            expected_package_versions=expected_package_versions,
        )
    )
    probe["watchface_selection_readable"] = bool(wallpaper_stdout.strip())
    selection_kind = watchface_selection_kind(wallpaper_stdout)
    if selection_kind is not None:
        probe["watchface_selection_kind"] = selection_kind
    if selection_kind == "generic_wff_runtime":
        runtime_component = generic_wff_runtime_component(wallpaper_stdout)
        if runtime_component is not None:
            probe["watchface_selected_runtime_component"] = runtime_component
        for key, value in screenshot_probe.items():
            probe[f"watchface_screenshot_{key}"] = value
    probe["status_readable"] = bool(status_json)
    probe.update(agent_face_file_details)
    probe["health_readable"] = bool(health_json)
    probe["background_metadata_readable"] = bool(background_metadata_json)
    probe["background_file_present"] = background_file_bytes is not None
    probe["watchface_status_package_installed"] = bool(status_json.get("watchface_package_installed"))
    probe["watchface_status_version_aligned"] = bool(status_json.get("watchface_version_aligned"))
    probe["watchface_selected"] = watchface_selection_verified(
        selection_kind=selection_kind,
        face_installed=face_installed,
        status=status_json,
        screenshot_probe=screenshot_probe,
    )
    if probe["watchface_selected"]:
        probe["watchface_selected_package"] = FACE_PACKAGE
    if background_file_bytes is not None:
        probe["background_file_bytes"] = background_file_bytes
    requested_background = normalized_background_file_name(
        status_json.get("agent_face_background_drive_file_name")
    ) or normalized_background_file_name(status_json.get("agent_face_background_image"))
    metadata_background = normalized_background_file_name(
        background_metadata_json.get("drive_file_name")
    )
    if requested_background is not None:
        probe["agent_face_background_drive_file_name"] = requested_background
    if metadata_background is not None:
        probe["background_metadata_drive_file_name"] = metadata_background
    metadata_drive_size = positive_int_value(background_metadata_json.get("drive_size_bytes"))
    metadata_cached_at_ms = positive_int_value(background_metadata_json.get("cached_at_ms"))
    if metadata_drive_size is not None:
        probe["background_metadata_drive_size_bytes"] = metadata_drive_size
    if metadata_cached_at_ms is not None:
        probe["background_metadata_cached_at_ms"] = metadata_cached_at_ms
    probe["background_metadata_drive_file_id_present"] = (
        clean_string(background_metadata_json.get("drive_file_id")) is not None
    )
    probe["background_metadata_drive_modified_time_present"] = (
        clean_string(background_metadata_json.get("drive_modified_time")) is not None
    )
    probe["background_file_matches_drive_size"] = (
        background_file_bytes is not None
        and metadata_drive_size is not None
        and background_file_bytes == metadata_drive_size
    )

    audio_evidence = mic_audio_dumpsys_evidence(audio_stdout)
    probe["mic_audio_dumpsys_exit_code"] = 0 if audio_stdout.strip() else 1
    probe["mic_status_unsilenced"] = mic_unsilenced(status_json)
    probe["mic_status_recording"] = (
        bool(status_json.get("recording")) or bool(status_json.get("recorder_service_recording"))
    )
    probe["mic_status_audio_record_active"] = bool(status_json.get("audio_record_active"))
    probe["mic_status_hardware_active"] = bool(status_json.get("mic_hardware_active"))
    probe["mic_status_session_present"] = bool(status_json.get("mic_session_present"))
    probe["mic_status_session_active"] = bool(status_json.get("mic_session_active"))
    probe["mic_status_session_observable"] = bool(status_json.get("mic_session_observable"))
    audio_session_id = positive_int_value(status_json.get("audio_session_id"))
    if audio_session_id is not None:
        probe["mic_status_audio_session_id"] = audio_session_id
    probe["mic_audio_dumpsys_readable"] = bool(audio_evidence["readable"])
    probe["mic_audio_dumpsys_exact_package"] = bool(audio_evidence["exact_package"])
    probe["mic_audio_dumpsys_mic_source"] = bool(audio_evidence["mic_source"])
    probe["mic_audio_dumpsys_unsilenced"] = bool(audio_evidence["unsilenced"])
    probe["mic_audio_dumpsys_verified"] = bool(audio_evidence["verified"])
    probe["mic_unsilenced"] = probe["mic_status_unsilenced"] and bool(audio_evidence["verified"])
    probe.update(drive_upload_probe_details(status_json))
    for key in (
        "watch_executor_role",
        "agent_execution_owner",
        "agent_execution_outcome",
        "agent_execution_reason",
        "agent_executed_mode",
        "agent_execution_feedback_key",
    ):
        value = clean_string(status_json.get(key))
        if value is not None:
            probe[key] = value
    for key in WATCHFACE_DECISION_TRACE_PROBE_FIELDS:
        if key in status_json:
            probe[key] = status_json[key]
    execution_evidence = string_list(status_json.get("agent_execution_evidence"))
    probe["agent_execution_evidence_present"] = bool(execution_evidence)
    if execution_evidence:
        probe["agent_execution_evidence_count"] = len(execution_evidence)
    executor_diagnostics = agent_executor_contract_diagnostics(status_json)
    watchface_trace_diagnostics = watchface_decision_trace_diagnostics(status_json)
    drive_payload_diagnostics = agent_drive_payload_diagnostics(status_json)
    watchface_plan_diagnostics = agent_watchface_plan_diagnostics(status_json)
    drive_background_diagnostics = agent_drive_background_diagnostics(
        status_json,
        background_metadata_json,
        background_file_bytes,
    )
    probe["agent_executor_contract_diagnostics"] = executor_diagnostics
    probe["agent_executor_contract_blockers"] = executor_diagnostics["failures"]
    probe["agent_executor_contract_verified"] = bool(executor_diagnostics["verified"])
    probe["watchface_decision_trace_diagnostics"] = watchface_trace_diagnostics
    probe["watchface_decision_trace_blockers"] = watchface_trace_diagnostics["failures"]
    probe["watchface_decision_trace_verified"] = bool(watchface_trace_diagnostics["verified"])
    probe["agent_drive_payload_diagnostics"] = drive_payload_diagnostics
    probe["agent_drive_payload_blockers"] = drive_payload_diagnostics["failures"]
    probe["agent_drive_payload_verified"] = bool(drive_payload_diagnostics["verified"])
    probe["agent_watchface_plan_diagnostics"] = watchface_plan_diagnostics
    probe["agent_watchface_plan_blockers"] = watchface_plan_diagnostics["failures"]
    probe["agent_watchface_plan_verified"] = bool(watchface_plan_diagnostics["verified"])
    probe["agent_drive_background_diagnostics"] = drive_background_diagnostics
    probe["agent_drive_background_blockers"] = drive_background_diagnostics["failures"]
    probe["agent_drive_background_verified"] = bool(drive_background_diagnostics["verified"])
    probe.update(hrv_probe_details(health_json, status_json))
    if tap_watchface:
        probe.update(watchface_tap_activity_details(activity_stdout, exit_code=0))
    return probe


def tap_face_activity_evidence(adb: str, serial: str) -> dict[str, Any]:
    evidence: dict[str, Any] = {}
    wake = adb_shell(adb, serial, "input", "keyevent", "KEYCODE_WAKEUP")
    evidence["watchface_tap_wakeup_exit_code"] = wake["exit_code"]
    size = adb_shell(adb, serial, "wm", "size")
    evidence["watchface_tap_wm_size_exit_code"] = size["exit_code"]
    width, height = parse_wm_size(size["stdout"])
    evidence["watchface_tap_x"] = width // 2
    evidence["watchface_tap_y"] = height // 2
    tap = adb_shell(adb, serial, "input", "tap", str(width // 2), str(height // 2))
    evidence["watchface_tap_input_exit_code"] = tap["exit_code"]
    time.sleep(1.5)
    activities = adb_shell(adb, serial, "dumpsys", "activity", "activities")
    evidence["watchface_tap_activity_exit_code"] = activities["exit_code"]
    activity_error = clean_string(activities.get("stderr")) or (
        clean_string(activities.get("stdout")) if activities["exit_code"] != 0 else None
    )
    if activity_error is not None:
        evidence["watchface_tap_activity_error"] = compact_error(activity_error)
    evidence.update(
        watchface_tap_activity_details(
            activities["stdout"] if activities["exit_code"] == 0 else "",
            exit_code=activities["exit_code"],
        )
    )
    return evidence


def watchface_tap_activity_details(stdout: str, *, exit_code: int) -> dict[str, Any]:
    lines = [line.strip() for line in stdout.splitlines() if line.strip()]
    activity_lines = [
        line
        for line in lines
        if "ResumedActivity" in line or "mResumedActivity" in line or "topResumedActivity" in line
    ]
    package_lines = [line for line in activity_lines if APP_PACKAGE in line]
    exact_package = bool(package_lines)
    return {
        "watchface_tap_activity_readable": exit_code == 0 and bool(lines),
        "watchface_tap_activity_exact_package": exact_package,
        "watchface_tap_activity_resumed_marker": bool(activity_lines),
        "watchface_tap_activity_line_count": len(activity_lines),
        "watchface_opens_clawhark": exit_code == 0 and exact_package,
    }


def validate_evidence(
    evidence: dict[str, Any],
    *,
    expected_manifest: Path | None = None,
) -> dict[str, Any]:
    devices = [item for item in list_value(evidence.get("devices")) if isinstance(item, dict)]
    failures: dict[str, list[str]] = {}
    component_failures: dict[str, list[str]] = {}
    root_identity_failures: list[str] = []
    root_manifest_path = path_value(evidence.get("pipeline_manifest"))
    root_failures = validate_pipeline_manifest_reference(
        root_manifest_path,
        expected_manifest=expected_manifest,
        expected_sha256=clean_string(evidence.get("pipeline_manifest_sha256")),
    )
    if evidence.get("role") != "clawhark_final_install_evidence":
        root_identity_failures.append("role")
        root_failures.append("role")
    if evidence.get("app_package") != APP_PACKAGE:
        root_identity_failures.append("app_package")
        root_failures.append("app_package")
    if evidence.get("watchface_package") != FACE_PACKAGE:
        root_identity_failures.append("watchface_package")
        root_failures.append("watchface_package")
    if not bool(evidence.get("pipeline_overall_ready")):
        root_failures.append("pipeline_overall_ready")
    if root_failures:
        failures["pipeline"] = root_failures
    expected_device_manifest = expected_manifest if expected_manifest is not None else root_manifest_path
    for device in devices:
        label = str(device.get("label") or device.get("family") or "unknown")
        matrix_watch = matrix_watch_for_device(device)
        component_missing = component_failures_for_device(device, matrix_watch)
        if component_missing:
            component_failures[label] = component_missing
        missing = list(component_missing)
        if not bool(device.get("post_install_pipeline_manifest")):
            missing.append("post_install_pipeline_manifest")
        missing += [
            f"post_install_pipeline_manifest:{issue}"
            for issue in validate_pipeline_manifest_reference(
                path_value(device.get("post_install_pipeline_manifest")),
                expected_manifest=expected_device_manifest,
                expected_sha256=clean_string(device.get("post_install_pipeline_manifest_sha256")),
            )
        ]
        if not bool(device.get("post_install_pipeline_overall_ready", evidence.get("pipeline_overall_ready"))):
            missing.append("post_install_pipeline_overall_ready")
        if missing:
            failures[label] = missing
    valid = (
        evidence.get("role") == "clawhark_final_install_evidence"
        and bool(devices)
        and not failures
    )
    component_valid = bool(devices) and not root_identity_failures and not component_failures
    return {
        "valid": valid,
        "component_valid": component_valid,
        "device_count": len(devices),
        "failed_device_checks": failures,
        "component_failed_device_checks": component_failures,
        "component_root_failures": root_identity_failures,
        "evidence_role": evidence.get("role"),
    }


def first_true_source(*options: tuple[bool, str]) -> tuple[bool, str | None]:
    for ok, source in options:
        if ok:
            return True, source
    return False, None


def add_source_fields(device: dict[str, Any], sources: dict[str, str | None]) -> None:
    for field, source in sources.items():
        if source:
            device[f"{field}_source"] = source


def required_component_checks(device: dict[str, Any]) -> list[str]:
    required = list(FINAL_INSTALL_FACT_CHECKS)
    if device.get("family") == "samsung_watch5_pro":
        required.append("hrv_verified")
    return required


def component_failures_for_device(
    device: dict[str, Any],
    matrix_watch: dict[str, Any],
) -> list[str]:
    required = required_component_checks(device)
    failures = [field for field in required if not bool(device.get(field))]
    probe = dict_value(device.get("adb_probe"))
    if probe and probe.get("adb_reachable") is False:
        failures.append("adb_unreachable")
        probe_error = clean_string(probe.get("probe_error"))
        if probe_error and probe_error != "adb_unreachable":
            failures.append(probe_error)
    failures.extend(device_source_failures(device, required, matrix_watch))
    return failures


def device_source_failures(
    device: dict[str, Any],
    required: list[str],
    matrix_watch: dict[str, Any],
) -> list[str]:
    failures: list[str] = []
    external_source_used = False
    for field in required:
        if field == "post_install_pipeline_manifest" or not bool(device.get(field)):
            continue
        source = clean_string(device.get(f"{field}_source"))
        if not source:
            failures.append(f"{field}_source")
        elif source not in ALLOWED_FACT_SOURCES:
            failures.append(f"{field}_source_invalid")
        elif field in REQUIRED_FACT_SOURCES and source not in REQUIRED_FACT_SOURCES[field]:
            failures.append(f"{field}_source_not_machine:{source}")
        elif source == "adb_probe" and not adb_probe_supports_field(device, field):
            failures.append(f"{field}_adb_probe_missing")
        elif source == "post_install_pipeline_matrix" and not matrix_supports_field(matrix_watch, field, device):
            failures.append(f"{field}_matrix_missing")
        elif source == "external_confirmation":
            external_source_used = True
    if external_source_used and not clean_string(device.get("external_confirmation_note")):
        failures.append("external_confirmation_note")
    return failures


def adb_probe_supports_field(device: dict[str, Any], field: str) -> bool:
    probe = dict_value(device.get("adb_probe"))
    mapping = {
        "installed": "installed",
        "watchface_package_installed": "watchface_package_installed",
        "package_versions_current": "package_versions_current",
        "watchface_selected": "watchface_selected",
        "tested": "tested",
        "mic_unsilenced": "mic_unsilenced",
        "drive_upload_verified": "drive_upload_verified",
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
        return adb_runtime_testing_verified(probe)
    if field == "installed" and not adb_install_probe_details_verified(probe):
        return False
    if field == "watchface_package_installed" and (
        not adb_watchface_package_install_probe_details_verified(probe)
    ):
        return False
    if field == "mic_unsilenced" and (
        not bool(probe.get("status_readable"))
        or not adb_mic_probe_details_verified(probe)
    ):
        return False
    if field == "watchface_selected" and not adb_watchface_selection_probe_details_verified(probe):
        return False
    if field == "package_versions_current" and not package_version_probe_details_verified(probe):
        return False
    if field == "drive_upload_verified" and (
        not bool(probe.get("status_readable"))
        or not adb_drive_upload_probe_details_verified(probe)
    ):
        return False
    if field == "watchface_opens_clawhark" and not adb_watchface_tap_probe_details_verified(probe):
        return False
    if field == "agent_executor_contract_verified" and (
        not adb_agent_executor_contract_probe_details_verified(probe)
    ):
        return False
    if field == "watchface_decision_trace_verified" and (
        not adb_watchface_decision_trace_probe_details_verified(probe)
    ):
        return False
    if field == "agent_drive_payload_verified" and (
        not bool(probe.get("status_readable"))
        or not adb_drive_payload_probe_details_verified(probe)
    ):
        return False
    if field == "agent_watchface_plan_verified" and (
        not bool(probe.get("status_readable"))
        or not adb_watchface_plan_probe_details_verified(probe)
    ):
        return False
    if field == "agent_drive_background_verified" and (
        not adb_background_probe_details_verified(probe)
    ):
        return False
    if field == "rotation_locked" and not adb_rotation_lock_probe_details_verified(probe):
        return False
    if field == "hrv_verified" and not bool(probe.get("health_readable")):
        return False
    return bool(probe.get(key))


def adb_runtime_testing_verified(probe: dict[str, Any]) -> bool:
    if not probe:
        return False
    required = (
        adb_install_probe_details_verified(probe),
        adb_watchface_package_install_probe_details_verified(probe),
        package_version_probe_details_verified(probe),
        adb_watchface_selection_probe_details_verified(probe),
        bool(probe.get("mic_unsilenced")),
        adb_mic_probe_details_verified(probe),
        adb_drive_upload_probe_details_verified(probe),
        adb_watchface_tap_probe_details_verified(probe),
        adb_agent_executor_contract_probe_details_verified(probe),
        adb_watchface_decision_trace_probe_details_verified(probe),
        adb_drive_payload_probe_details_verified(probe),
        adb_watchface_plan_probe_details_verified(probe),
        adb_background_probe_details_verified(probe),
        adb_rotation_lock_probe_details_verified(probe),
    )
    return all(required)


def adb_agent_executor_contract_probe_details_verified(probe: dict[str, Any]) -> bool:
    return (
        bool(probe.get("agent_executor_contract_verified"))
        and bool(probe.get("status_readable"))
        and agent_execution_decision_verified(probe)
        and watchface_decision_trace_verified(probe)
    )


def adb_watchface_decision_trace_probe_details_verified(probe: dict[str, Any]) -> bool:
    return (
        bool(probe.get("watchface_decision_trace_verified"))
        and bool(probe.get("status_readable"))
        and watchface_decision_trace_verified(probe)
    )


def adb_drive_payload_probe_details_verified(probe: dict[str, Any]) -> bool:
    diagnostics = dict_value(probe.get("agent_drive_payload_diagnostics"))
    blockers = list_value(probe.get("agent_drive_payload_blockers"))
    missing_names = list_value(diagnostics.get("agent_face_file_standing_directive_missing_names"))
    missing_feedback_keys = list_value(
        diagnostics.get("agent_face_file_standing_directive_missing_feedback_keys")
    )
    missing_required_signals = list_value(
        diagnostics.get("agent_face_file_standing_directive_missing_required_signals")
    )
    return (
        bool(probe.get("agent_drive_payload_verified"))
        and bool(probe.get("agent_face_file_readable"))
        and not blockers
        and bool(diagnostics.get("verified"))
        and bool(diagnostics.get("drive_marker_sha_matches_agent_face_file"))
        and bool(diagnostics.get("drive_marker_bytes_match_agent_face_file"))
        and clean_string(diagnostics.get("agent_face_file_sha256")) is not None
        and positive_int_value(diagnostics.get("agent_face_file_bytes")) is not None
        and not missing_names
        and not missing_feedback_keys
        and not missing_required_signals
    )


def adb_watchface_plan_probe_details_verified(probe: dict[str, Any]) -> bool:
    diagnostics = dict_value(probe.get("agent_watchface_plan_diagnostics"))
    blockers = list_value(probe.get("agent_watchface_plan_blockers"))
    visible_line_count = positive_int_value(diagnostics.get("visible_line_count"))
    visible_lines_count = positive_int_value(diagnostics.get("visible_lines_count"))
    explicit_lines_count = positive_int_value(diagnostics.get("explicit_watchface_lines_count"))
    return (
        bool(probe.get("agent_watchface_plan_verified"))
        and not blockers
        and bool(diagnostics.get("verified"))
        and adb_drive_payload_probe_details_verified(probe)
        and bool(diagnostics.get("visible_line_count_minimum"))
        and bool(diagnostics.get("visible_lines_minimum"))
        and bool(diagnostics.get("explicit_watchface_lines_minimum"))
        and visible_line_count is not None
        and visible_line_count >= MIN_AGENT_WATCHFACE_LINES
        and visible_lines_count is not None
        and visible_lines_count >= MIN_AGENT_WATCHFACE_LINES
        and explicit_lines_count is not None
        and explicit_lines_count >= MIN_AGENT_WATCHFACE_LINES
    )


def adb_drive_upload_probe_details_verified(probe: dict[str, Any]) -> bool:
    account_known = bool(probe.get("drive_account_present"))
    operation = clean_string(probe.get("drive_last_operation"))
    stage = clean_string(probe.get("drive_last_stage"))
    health_status = clean_string(probe.get("health_upload_status"))
    health_path = clean_string(probe.get("health_last_uploaded_path"))
    health_upload_ok = (
        bool(probe.get("drive_health_upload_ok"))
        and health_status is not None
        and health_status.startswith("OK")
        and health_path is not None
    )
    current_drive_success = (
        bool(probe.get("drive_last_success"))
        and operation is not None
        and stage is not None
    )
    legacy_drive_success = bool(probe.get("drive_upload_legacy_status_ok"))
    return (
        bool(probe.get("drive_upload_verified"))
        and account_known
        and (health_upload_ok or current_drive_success or legacy_drive_success)
    )


def adb_watchface_tap_probe_details_verified(probe: dict[str, Any]) -> bool:
    return (
        bool(probe.get("watchface_opens_clawhark"))
        and bool(probe.get("watchface_tap_activity_readable"))
        and bool(probe.get("watchface_tap_activity_exact_package"))
        and bool(probe.get("watchface_tap_activity_resumed_marker"))
    )


def adb_app_package_install_probe_details_verified(probe: dict[str, Any]) -> bool:
    return (
        bool(probe.get("app_package_installed"))
        and bool(probe.get("app_package_path_readable"))
        and bool(probe.get("app_package_path_exact_package"))
    )


def adb_watchface_package_install_probe_details_verified(probe: dict[str, Any]) -> bool:
    return (
        bool(probe.get("watchface_package_installed"))
        and bool(probe.get("watchface_package_path_readable"))
        and bool(probe.get("watchface_package_path_exact_package"))
    )


def adb_install_probe_details_verified(probe: dict[str, Any]) -> bool:
    return (
        bool(probe.get("installed"))
        and adb_app_package_install_probe_details_verified(probe)
        and adb_watchface_package_install_probe_details_verified(probe)
    )


def adb_watchface_selection_probe_details_verified(probe: dict[str, Any]) -> bool:
    if not bool(probe.get("watchface_selected")):
        return False
    if not bool(probe.get("watchface_selection_readable")):
        return False
    selection_kind = clean_string(probe.get("watchface_selection_kind"))
    selected_package = clean_string(probe.get("watchface_selected_package"))
    if selected_package != FACE_PACKAGE:
        return False
    if selection_kind == "clawhark_package":
        return adb_watchface_package_install_probe_details_verified(probe)
    if selection_kind != "generic_wff_runtime":
        return False
    screenshot_probe = {
        "readable": bool(probe.get("watchface_screenshot_readable")),
        "valid_png": bool(probe.get("watchface_screenshot_valid_png")),
        "bytes": positive_int_value(probe.get("watchface_screenshot_bytes")),
    }
    return watchface_selection_verified(
        selection_kind=selection_kind,
        face_installed=adb_watchface_package_install_probe_details_verified(probe),
        status={
            "watchface_package_installed": bool(probe.get("watchface_status_package_installed")),
            "watchface_version_aligned": bool(probe.get("watchface_status_version_aligned")),
        },
        screenshot_probe=screenshot_probe,
    )


def matrix_supports_field(
    matrix_watch: dict[str, Any],
    field: str,
    device: dict[str, Any] | None = None,
) -> bool:
    if field == "tested":
        return bool(matrix_watch.get("ready"))
    if field == "drive_upload_verified":
        return check_status(matrix_watch, "drive_manifest_integrity") == "pass"
    if field == "hrv_verified":
        device = device or {}
        return (
            check_status(matrix_watch, "hrv_to_ability") == "pass"
            and bool(matrix_watch.get("ready"))
            and bool(matrix_watch.get("_matrix_overall_ready"))
            and bool(device.get("post_install_pipeline_overall_ready"))
        )
    return False


def adb_background_probe_details_verified(probe: dict[str, Any]) -> bool:
    requested_name = normalized_background_file_name(
        probe.get("agent_face_background_drive_file_name")
    )
    metadata_name = normalized_background_file_name(
        probe.get("background_metadata_drive_file_name")
    )
    local_size = positive_int_value(probe.get("background_file_bytes"))
    metadata_size = positive_int_value(probe.get("background_metadata_drive_size_bytes"))
    return (
        bool(probe.get("agent_drive_background_verified"))
        and bool(probe.get("status_readable"))
        and bool(probe.get("background_metadata_readable"))
        and bool(probe.get("background_file_present"))
        and requested_name is not None
        and metadata_name == requested_name
        and local_size is not None
        and metadata_size is not None
        and 0 < local_size <= MAX_BACKGROUND_BYTES
        and local_size == metadata_size
        and bool(probe.get("background_metadata_drive_file_id_present"))
        and bool(probe.get("background_metadata_drive_modified_time_present"))
        and positive_int(probe.get("background_metadata_cached_at_ms"))
        and bool(probe.get("background_file_matches_drive_size"))
    )


def package_version_probe_details_verified(probe: dict[str, Any]) -> bool:
    return (
        bool(probe.get("package_versions_current"))
        and bool(probe.get("app_package_version_readable"))
        and bool(probe.get("watchface_package_version_readable"))
        and bool(probe.get("app_version_current"))
        and bool(probe.get("watchface_version_current"))
        and bool(probe.get("app_watchface_version_aligned"))
        and positive_int_value(probe.get("expected_app_version_code")) is not None
        and clean_string(probe.get("expected_app_version_name")) is not None
        and positive_int_value(probe.get("expected_watchface_version_code")) is not None
        and clean_string(probe.get("expected_watchface_version_name")) is not None
    )


def expected_package_versions_from_repo(repo_root: Path = REPO_ROOT) -> dict[str, Any]:
    return {
        "app": gradle_package_version(repo_root / "app" / "build.gradle.kts"),
        "watchface": gradle_package_version(repo_root / "watchface" / "build.gradle.kts"),
    }


def gradle_package_version(path: Path) -> dict[str, Any]:
    try:
        text = path.read_text()
    except OSError:
        return {"version_code": None, "version_name": None, "source": str(path)}
    code_match = GRADLE_VERSION_CODE_RE.search(text)
    name_match = GRADLE_VERSION_NAME_RE.search(text)
    return {
        "version_code": int(code_match.group(1)) if code_match else None,
        "version_name": name_match.group(1) if name_match else None,
        "source": str(path),
    }


def package_version_probe_details(
    adb: str,
    serial: str,
    expected_package_versions: dict[str, Any],
) -> dict[str, Any]:
    app_dump = adb_shell(adb, serial, "dumpsys", "package", APP_PACKAGE)
    watchface_dump = adb_shell(adb, serial, "dumpsys", "package", FACE_PACKAGE)
    return package_version_probe_details_from_outputs(
        app_dump_stdout=app_dump.get("stdout", ""),
        watchface_dump_stdout=watchface_dump.get("stdout", ""),
        app_dump_ok=app_dump.get("exit_code") == 0,
        watchface_dump_ok=watchface_dump.get("exit_code") == 0,
        expected_package_versions=expected_package_versions,
    )


def package_version_probe_details_from_outputs(
    *,
    app_dump_stdout: str,
    watchface_dump_stdout: str,
    app_dump_ok: bool,
    watchface_dump_ok: bool,
    expected_package_versions: dict[str, Any],
) -> dict[str, Any]:
    app_expected = dict_value(expected_package_versions.get("app"))
    watchface_expected = dict_value(expected_package_versions.get("watchface"))
    app_info = parse_package_version_info(app_dump_stdout)
    watchface_info = parse_package_version_info(watchface_dump_stdout)
    app_expected_code = positive_int_value(app_expected.get("version_code"))
    app_expected_name = clean_string(app_expected.get("version_name"))
    watchface_expected_code = positive_int_value(watchface_expected.get("version_code"))
    watchface_expected_name = clean_string(watchface_expected.get("version_name"))
    app_code = positive_int_value(app_info.get("version_code"))
    app_name = clean_string(app_info.get("version_name"))
    watchface_code = positive_int_value(watchface_info.get("version_code"))
    watchface_name = clean_string(watchface_info.get("version_name"))
    app_current = (
        app_dump_ok
        and app_code is not None
        and app_expected_code is not None
        and app_code == app_expected_code
        and app_name is not None
        and app_expected_name is not None
        and app_name == app_expected_name
    )
    watchface_current = (
        watchface_dump_ok
        and watchface_code is not None
        and watchface_expected_code is not None
        and watchface_code == watchface_expected_code
        and watchface_name is not None
        and watchface_expected_name is not None
        and watchface_name == watchface_expected_name
    )
    aligned = (
        app_code is not None
        and watchface_code is not None
        and app_code == watchface_code
        and app_name is not None
        and watchface_name is not None
        and app_name == watchface_name
    )
    blockers: list[str] = []
    if not app_dump_ok or app_code is None or app_name is None:
        blockers.append("app_package_version_unreadable")
    if not watchface_dump_ok or watchface_code is None or watchface_name is None:
        blockers.append("watchface_package_version_unreadable")
    if app_expected_code is None or app_expected_name is None:
        blockers.append("expected_app_version_unreadable")
    if watchface_expected_code is None or watchface_expected_name is None:
        blockers.append("expected_watchface_version_unreadable")
    if app_code is not None and app_expected_code is not None and app_code != app_expected_code:
        blockers.append(f"app_version_code_stale:{app_code}!={app_expected_code}")
    if app_name is not None and app_expected_name is not None and app_name != app_expected_name:
        blockers.append(f"app_version_name_stale:{app_name}!={app_expected_name}")
    if (
        watchface_code is not None
        and watchface_expected_code is not None
        and watchface_code != watchface_expected_code
    ):
        blockers.append(f"watchface_version_code_stale:{watchface_code}!={watchface_expected_code}")
    if (
        watchface_name is not None
        and watchface_expected_name is not None
        and watchface_name != watchface_expected_name
    ):
        blockers.append(f"watchface_version_name_stale:{watchface_name}!={watchface_expected_name}")
    if not aligned:
        blockers.append("app_watchface_version_misaligned")
    details: dict[str, Any] = {
        "app_package_version_readable": app_dump_ok and app_code is not None and app_name is not None,
        "watchface_package_version_readable": (
            watchface_dump_ok
            and watchface_code is not None
            and watchface_name is not None
        ),
        "app_version_current": app_current,
        "watchface_version_current": watchface_current,
        "app_watchface_version_aligned": aligned,
        "package_versions_current": app_current and watchface_current and aligned,
        "package_version_blockers": blockers,
    }
    for key, value in (
        ("app_version_code", app_code),
        ("app_version_name", app_name),
        ("watchface_version_code", watchface_code),
        ("watchface_version_name", watchface_name),
        ("expected_app_version_code", app_expected_code),
        ("expected_app_version_name", app_expected_name),
        ("expected_watchface_version_code", watchface_expected_code),
        ("expected_watchface_version_name", watchface_expected_name),
    ):
        if value is not None:
            details[key] = value
    return details


def parse_package_version_info(output: str) -> dict[str, Any]:
    code_match = PACKAGE_VERSION_CODE_RE.search(output)
    name_match = PACKAGE_VERSION_NAME_RE.search(output)
    return {
        "version_code": int(code_match.group(1)) if code_match else None,
        "version_name": name_match.group(1) if name_match else None,
    }


def adb_rotation_lock_probe_details_verified(probe: dict[str, Any]) -> bool:
    return (
        bool(probe.get("rotation_locked"))
        and bool(probe.get("rotation_settings_readable"))
        and bool(probe.get("rotation_accelerometer_disabled"))
        and bool(probe.get("rotation_user_rotation_zero"))
        and bool(probe.get("rotation_user_rotation_locked"))
    )


def adb_mic_probe_details_verified(probe: dict[str, Any]) -> bool:
    return (
        bool(probe.get("mic_unsilenced"))
        and bool(probe.get("status_readable"))
        and bool(probe.get("mic_status_unsilenced"))
        and bool(probe.get("mic_status_recording"))
        and bool(probe.get("mic_status_audio_record_active"))
        and bool(probe.get("mic_status_hardware_active"))
        and bool(probe.get("mic_status_session_present"))
        and bool(probe.get("mic_status_session_active"))
        and bool(probe.get("mic_status_session_observable"))
        and positive_int(probe.get("mic_status_audio_session_id"))
        and bool(probe.get("mic_audio_dumpsys_readable"))
        and bool(probe.get("mic_audio_dumpsys_exact_package"))
        and bool(probe.get("mic_audio_dumpsys_mic_source"))
        and bool(probe.get("mic_audio_dumpsys_unsilenced"))
        and bool(probe.get("mic_audio_dumpsys_verified"))
    )


def watchface_selected(output: str) -> bool:
    return watchface_selection_kind(output) is not None


def watchface_selection_kind(output: str) -> str | None:
    if FACE_PACKAGE_RE.search(output) is not None:
        return "clawhark_package"
    if GENERIC_WFF_RUNTIME_RE.search(output) is not None:
        return "generic_wff_runtime"
    return None


def generic_wff_runtime_component(output: str) -> str | None:
    match = GENERIC_WFF_RUNTIME_RE.search(output)
    return match.group(0) if match else None


def watchface_selection_verified(
    *,
    selection_kind: str | None,
    face_installed: bool,
    status: dict[str, Any],
    screenshot_probe: dict[str, Any],
) -> bool:
    if selection_kind == "clawhark_package":
        return True
    if selection_kind != "generic_wff_runtime":
        return False
    return (
        face_installed
        and bool(status.get("watchface_package_installed"))
        and bool(status.get("watchface_version_aligned"))
        and bool(screenshot_probe.get("valid_png"))
        and positive_int(screenshot_probe.get("bytes"))
    )


def matrix_watch_for_device(device: dict[str, Any]) -> dict[str, Any]:
    matrix_path = path_value(device.get("post_install_pipeline_matrix"))
    if matrix_path is None:
        manifest_path = path_value(device.get("post_install_pipeline_manifest"))
        if manifest_path is None:
            return {}
        matrix_path = manifest_path.parent / "multi_watch_readiness.json"
    if not matrix_path.is_file():
        return {}
    try:
        matrix = json.loads(matrix_path.read_text())
    except json.JSONDecodeError:
        return {}
    matrix_overall_ready = bool(dict_value(matrix).get("overall_ready"))
    label = clean_string(device.get("label"))
    family = clean_string(device.get("family"))
    fallback = {}
    for watch in list_value(dict_value(matrix).get("watches")):
        if not isinstance(watch, dict):
            continue
        annotated_watch = {**watch, "_matrix_overall_ready": matrix_overall_ready}
        if label and clean_string(watch.get("label")) == label:
            return annotated_watch
        if family and clean_string(watch.get("family")) == family:
            fallback = annotated_watch
    return fallback


def validate_pipeline_manifest_reference(
    path: Path | None,
    *,
    expected_manifest: Path | None = None,
    expected_sha256: str | None = None,
) -> list[str]:
    if path is None:
        return ["missing"]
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
    elif not SHA256_RE.match(expected_sha256):
        failures.append("sha256_invalid")
    elif actual_sha256 != expected_sha256.lower():
        failures.append("sha256_mismatch")
    if manifest.get("role") != "agent_export_pipeline_manifest":
        failures.append("wrong_role")
    if not bool(manifest.get("overall_ready")):
        failures.append("overall_ready_false")
    return failures


def file_sha256(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as handle:
        for chunk in iter(lambda: handle.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def agent_face_payload_file_details_from_path(path: Path) -> dict[str, Any]:
    if not path.is_file():
        return {"agent_face_file_readable": False}
    return agent_face_payload_file_details(path.read_bytes())


def agent_face_payload_file_details(raw: bytes | None) -> dict[str, Any]:
    if raw is None:
        return {"agent_face_file_readable": False}
    details: dict[str, Any] = {
        "agent_face_file_readable": True,
        "agent_face_file_bytes": len(raw),
        "agent_face_file_sha256": hashlib.sha256(raw).hexdigest(),
    }
    try:
        payload = json.loads(raw.decode("utf-8"))
    except (UnicodeDecodeError, json.JSONDecodeError):
        details["agent_face_file_json_valid"] = False
        return details
    if not isinstance(payload, dict):
        details["agent_face_file_json_valid"] = False
        return details

    directives = [
        directive
        for directive in list_value(payload.get("standing_directives", payload.get("standingDirectives")))
        if isinstance(directive, dict)
    ]
    directive_names = [
        name
        for name in (clean_string(directive.get("name")) for directive in directives)
        if name is not None
    ]
    directive_feedback_keys = [
        key
        for key in (
            clean_string(
                directive.get("feedback_key")
                or directive.get("feedbackKey")
                or directive.get("priority_feedback_key")
                or directive.get("priorityFeedbackKey")
            )
            for directive in directives
        )
        if key is not None
    ]
    directive_required_signals = sorted(
        {
            signal
            for directive in directives
            for signal in string_list(
                directive.get("required_signals", directive.get("requiredSignals"))
            )
        }
    )
    details.update(
        {
            "agent_face_file_json_valid": True,
            "agent_face_file_payload_schema_version": payload.get("payload_schema_version")
            or payload.get("payloadSchemaVersion")
            or payload.get("schema_version"),
            "agent_face_file_decision_authority": payload.get("decision_authority")
            or payload.get("decisionAuthority"),
            "agent_face_file_watch_role": payload.get("watch_role") or payload.get("watchRole"),
            "agent_face_file_control_plane": payload.get("control_plane") or payload.get("controlPlane"),
            "agent_face_file_executor_boundary": payload.get("executor_boundary")
            or payload.get("executorBoundary"),
            "agent_face_file_decision_id": payload.get("decision_id") or payload.get("decisionId"),
            "agent_face_file_standing_directive_count": len(directives),
            "agent_face_file_standing_directive_names": directive_names,
            "agent_face_file_standing_directive_feedback_keys": directive_feedback_keys,
            "agent_face_file_standing_directive_required_signals": directive_required_signals,
            "agent_face_file_standing_directives": directives,
        }
    )
    return details


def path_value(value: Any) -> Path | None:
    if not isinstance(value, str) or not value.strip():
        return None
    return Path(value)


def check_status(watch: dict[str, Any], name: str) -> str | None:
    for check in list_value(watch.get("checks")):
        if isinstance(check, dict) and check.get("name") == name:
            return str(check.get("status"))
    return None


def mic_unsilenced(status: dict[str, Any]) -> bool:
    silenced = bool(status.get("mic_silenced_by_system")) or bool(status.get("mic_session_silenced"))
    return (
        (bool(status.get("recording")) or bool(status.get("recorder_service_recording")))
        and bool(status.get("audio_record_active"))
        and bool(status.get("mic_hardware_active"))
        and bool(status.get("mic_session_present"))
        and bool(status.get("mic_session_active"))
        and bool(status.get("mic_session_observable"))
        and positive_int(status.get("audio_session_id"))
        and not silenced
    )


def drive_upload_probe_details(status: dict[str, Any]) -> dict[str, Any]:
    last_drive_status = clean_string(status.get("last_drive_status"))
    drive_last_operation = clean_string(status.get("drive_last_operation"))
    drive_last_stage = clean_string(status.get("drive_last_stage"))
    health_upload_status = clean_string(status.get("health_upload_status"))
    health_last_uploaded_path = clean_string(status.get("health_last_uploaded_path"))
    drive_account_email = clean_string(status.get("drive_account_email"))
    legacy_ok = last_drive_status == "OK"
    drive_success = (
        status.get("drive_last_success") is True
        and drive_last_operation is not None
        and drive_last_stage is not None
    )
    health_upload_ok = (
        health_upload_status is not None
        and health_upload_status.startswith("OK")
        and health_last_uploaded_path is not None
    )
    account_known = drive_account_email is not None or status.get("drive_folder_known") is True
    details: dict[str, Any] = {
        "drive_upload_verified": legacy_ok or (drive_success and (account_known or health_upload_ok)) or health_upload_ok,
        "drive_upload_legacy_status_ok": legacy_ok,
        "drive_last_success": status.get("drive_last_success") is True,
        "drive_account_present": account_known,
        "drive_health_upload_ok": health_upload_ok,
    }
    for key, value in (
        ("last_drive_status", last_drive_status),
        ("drive_last_operation", drive_last_operation),
        ("drive_last_stage", drive_last_stage),
        ("health_upload_status", health_upload_status),
        ("health_last_uploaded_path", health_last_uploaded_path),
        ("drive_account_email", drive_account_email),
    ):
        if value is not None:
            details[key] = value
    return details


def hrv_verified(health: dict[str, Any]) -> bool:
    return bool(hrv_probe_details(health)["hrv_verified"])


def hrv_probe_details(health: dict[str, Any], status: dict[str, Any] | None = None) -> dict[str, Any]:
    status = status or {}

    def first_value(key: str) -> Any:
        if key in health:
            return health.get(key)
        return status.get(key)

    rmssd_ms = positive_number_value(health.get("hrv_rmssd_ms"))
    presentation_rmssd_ms = positive_number_value(health.get("hrv_presentation_fresh_rmssd_ms"))
    accepted_rmssd_ms = rmssd_ms if rmssd_ms is not None else presentation_rmssd_ms
    started_types = [str(item) for item in list_value(health.get("samsung_health_sensor_started_tracker_types"))]
    tracker_started = (
        bool(health.get("samsung_heart_rate_tracker_started"))
        or "HEART_RATE_CONTINUOUS" in started_types
        or bool(health.get("samsung_heart_rate_continuous_hrv_ready"))
    )
    ibi_seen = (
        positive_int(health.get("samsung_heart_rate_continuous_ibi_count"))
        or positive_int(health.get("samsung_heart_rate_continuous_clean_ibi_count"))
        or positive_int(health.get("samsung_heart_rate_continuous_ibi_samples_seen"))
        or bool(list_value(health.get("samsung_heart_rate_continuous_ibi_ms")))
    )
    continuous_stream_seen = (
        positive_int(health.get("samsung_heart_rate_continuous_at_ms"))
        or positive_int(health.get("samsung_heart_rate_continuous_samples_seen"))
        or ibi_seen
    )
    tracker_started = tracker_started or continuous_stream_seen
    charging = (
        first_value("battery_charging") is True
        or str(first_value("adaptive_battery_pressure") or "").lower() == "charging"
    )
    charging_suppression_reason = clean_string(
        first_value("adaptive_battery_charging_sensor_suppression_reason")
    )
    start_errors = " ".join(
        str(item).lower()
        for item in list_value(first_value("samsung_health_sensor_tracker_start_errors"))
    )
    hrv_availability_reason = clean_string(first_value("hrv_availability_reason"))
    hrv_availability_source = clean_string(first_value("hrv_availability_source"))
    non_mic_disabled = first_value("adaptive_battery_non_mic_sensor_tracking_enabled") is False
    samsung_hrv_disabled = first_value("adaptive_battery_keep_samsung_hrv_enabled") is False
    charging_suppressed = first_value("adaptive_battery_charging_sensor_suppressed") is True
    charging_mic_only_policy = (
        charging_suppression_reason == "charging_mic_only"
        or "charging_mic_only" in start_errors
        or hrv_availability_reason == "charging_mic_only"
        or hrv_availability_source == "battery_policy"
    )
    hrv_deferred_by_charging = (
        health.get("hrv_available") is False
        and charging
        and charging_mic_only_policy
        and (non_mic_disabled or samsung_hrv_disabled or charging_suppressed)
    )
    blockers: list[str] = []
    if accepted_rmssd_ms is None:
        blockers.append("accepted_rmssd_missing")
    if not tracker_started:
        blockers.append("samsung_heart_rate_continuous_tracker_not_started")
    if not ibi_seen:
        blockers.append("samsung_ibi_samples_missing")
    if health.get("hrv_available") is False:
        blockers.append(
            "hrv_deferred_by_charging_mic_only"
            if hrv_deferred_by_charging
            else "hrv_available_false"
        )
    details: dict[str, Any] = {
        "hrv_accepted_rmssd_present": accepted_rmssd_ms is not None,
        "hrv_tracker_started": tracker_started,
        "hrv_continuous_stream_seen": continuous_stream_seen,
        "hrv_ibi_seen": ibi_seen,
        "hrv_available_false": health.get("hrv_available") is False,
        "hrv_deferred_by_charging_mic_only": hrv_deferred_by_charging,
        "hrv_blockers": blockers,
    }
    if charging:
        details["hrv_battery_charging"] = True
    if non_mic_disabled:
        details["hrv_non_mic_sensor_tracking_disabled"] = True
    if samsung_hrv_disabled:
        details["hrv_samsung_tracking_disabled_by_battery_policy"] = True
    if charging_suppressed:
        details["hrv_charging_sensor_suppressed"] = True
    if charging_suppression_reason is not None:
        details["hrv_charging_sensor_suppression_reason"] = charging_suppression_reason
    if hrv_availability_reason is not None:
        details["hrv_availability_reason"] = hrv_availability_reason
    if hrv_availability_source is not None:
        details["hrv_availability_source"] = hrv_availability_source
    if hrv_deferred_by_charging:
        details["hrv_required_runtime_condition"] = "off_charger_on_wrist_non_mic_sensors_enabled"
    if isinstance(health.get("hrv_available"), bool):
        details["hrv_available_flag"] = bool(health.get("hrv_available"))
    if rmssd_ms is not None:
        details["hrv_rmssd_ms"] = rmssd_ms
    if presentation_rmssd_ms is not None:
        details["hrv_presentation_fresh_rmssd_ms"] = presentation_rmssd_ms
    if accepted_rmssd_ms is not None:
        details["hrv_accepted_rmssd_ms"] = accepted_rmssd_ms
    hrv_source = clean_string(health.get("hrv_source"))
    if hrv_source is not None:
        details["hrv_source"] = hrv_source
    for source_key, output_key in (
        ("samsung_heart_rate_continuous_ibi_count", "hrv_samsung_ibi_count"),
        ("samsung_heart_rate_continuous_clean_ibi_count", "hrv_samsung_clean_ibi_count"),
        ("samsung_heart_rate_continuous_ibi_samples_seen", "hrv_samsung_ibi_samples_seen"),
    ):
        value = positive_int_value(health.get(source_key))
        if value is not None:
            details[output_key] = value
    details["hrv_verified"] = (
        accepted_rmssd_ms is not None
        and health.get("hrv_available") is not False
        and tracker_started
        and ibi_seen
    )
    return details


def rotation_lock_probe_details(adb: str, serial: str) -> dict[str, Any]:
    accelerometer = adb_shell(adb, serial, "settings", "get", "system", "accelerometer_rotation")
    user_rotation = adb_shell(adb, serial, "settings", "get", "system", "user_rotation")
    user_rotation_lock = adb_shell(adb, serial, "cmd", "window", "user-rotation")
    display_rotation = adb_shell(adb, serial, "dumpsys", "window", "displays")
    accelerometer_value = first_stdout_line(accelerometer)
    user_rotation_value = first_stdout_line(user_rotation)
    user_rotation_command = clean_string(user_rotation_lock.get("stdout"))
    display_rotation_output = clean_string(display_rotation.get("stdout"))
    accelerometer_disabled = accelerometer["exit_code"] == 0 and accelerometer_value == "0"
    user_rotation_zero = user_rotation["exit_code"] == 0 and user_rotation_value == "0"
    user_rotation_locked = (
        user_rotation_lock["exit_code"] == 0
        and user_rotation_command is not None
        and "lock 0" in user_rotation_command
    )
    details: dict[str, Any] = {
        "rotation_accelerometer_exit_code": accelerometer["exit_code"],
        "rotation_user_rotation_exit_code": user_rotation["exit_code"],
        "rotation_user_rotation_lock_exit_code": user_rotation_lock["exit_code"],
        "rotation_display_probe_exit_code": display_rotation["exit_code"],
        "rotation_settings_readable": accelerometer["exit_code"] == 0 and user_rotation["exit_code"] == 0,
        "rotation_accelerometer_disabled": accelerometer_disabled,
        "rotation_user_rotation_zero": user_rotation_zero,
        "rotation_user_rotation_locked": user_rotation_locked,
        "rotation_locked": accelerometer_disabled and user_rotation_zero and user_rotation_locked,
    }
    if accelerometer_value is not None:
        details["rotation_accelerometer_rotation"] = accelerometer_value
    if user_rotation_value is not None:
        details["rotation_user_rotation"] = user_rotation_value
    if user_rotation_command is not None:
        details["rotation_user_rotation_command"] = compact_error(user_rotation_command)
    details["rotation_display_rotation_zero"] = display_rotation_output is not None and (
        "mDisplayRotation=ROTATION_0" in display_rotation_output
        or "mRotation=ROTATION_0" in display_rotation_output
    )
    if display_rotation_output is not None:
        details["rotation_display_rotation_summary"] = compact_error(
            "\n".join(
                line.strip()
                for line in display_rotation_output.splitlines()
                if "ROTATION_" in line
            )
        )
    for key, result in (
        ("rotation_accelerometer_error", accelerometer),
        ("rotation_user_rotation_error", user_rotation),
        ("rotation_user_rotation_lock_error", user_rotation_lock),
        ("rotation_display_probe_error", display_rotation),
    ):
        error = clean_string(result.get("stderr")) or (
            clean_string(result.get("stdout")) if result["exit_code"] != 0 else None
        )
        if error is not None:
            details[key] = compact_error(error)
    return details


def rotation_lock_probe_details_from_bundle(bundle_dir: Path) -> dict[str, Any]:
    settings_lines = [
        line.strip()
        for line in read_text_or_empty(bundle_dir / "settings-rotation.txt").splitlines()
        if line.strip()
    ]
    accelerometer_value = settings_lines[0] if settings_lines else None
    user_rotation_value = settings_lines[1] if len(settings_lines) > 1 else None
    user_rotation_command = clean_string(read_text_or_empty(bundle_dir / "cmd-window-user-rotation.txt"))
    display_rotation_output = clean_string(read_text_or_empty(bundle_dir / "dumpsys-window-displays.txt"))
    accelerometer_disabled = accelerometer_value == "0"
    user_rotation_zero = user_rotation_value == "0"
    user_rotation_locked = user_rotation_command is not None and "lock 0" in user_rotation_command
    details: dict[str, Any] = {
        "rotation_accelerometer_exit_code": 0 if accelerometer_value is not None else 1,
        "rotation_user_rotation_exit_code": 0 if user_rotation_value is not None else 1,
        "rotation_user_rotation_lock_exit_code": 0 if user_rotation_command is not None else 1,
        "rotation_display_probe_exit_code": 0 if display_rotation_output is not None else 1,
        "rotation_settings_readable": accelerometer_value is not None and user_rotation_value is not None,
        "rotation_accelerometer_disabled": accelerometer_disabled,
        "rotation_user_rotation_zero": user_rotation_zero,
        "rotation_user_rotation_locked": user_rotation_locked,
        "rotation_locked": accelerometer_disabled and user_rotation_zero and user_rotation_locked,
        "rotation_display_rotation_zero": display_rotation_output is not None and (
            "mDisplayRotation=ROTATION_0" in display_rotation_output
            or "mRotation=ROTATION_0" in display_rotation_output
        ),
    }
    if accelerometer_value is not None:
        details["rotation_accelerometer_rotation"] = accelerometer_value
    if user_rotation_value is not None:
        details["rotation_user_rotation"] = user_rotation_value
    if user_rotation_command is not None:
        details["rotation_user_rotation_command"] = compact_error(user_rotation_command)
    if display_rotation_output is not None:
        details["rotation_display_rotation_summary"] = compact_error(
            "\n".join(
                line.strip()
                for line in display_rotation_output.splitlines()
                if "ROTATION_" in line
            )
        )
    return details


def diagnostic_result(checks: dict[str, bool]) -> dict[str, Any]:
    failures = [name for name, ok in checks.items() if not ok]
    return {
        "verified": not failures,
        "failures": failures,
    }


def agent_executor_contract_verified(status: dict[str, Any]) -> bool:
    return bool(agent_executor_contract_diagnostics(status)["verified"])


def agent_executor_contract_diagnostics(status: dict[str, Any]) -> dict[str, Any]:
    allowed_autonomy = set(string_list(status.get("watch_executor_allowed_autonomy")))
    never_allowed = set(string_list(status.get("watch_executor_never_allowed")))
    required_allowed = {
        "mic_recorder_safety",
        "no_contact_or_stale_sensor_truth",
        "cycling_zone_2",
        "acute_physiology",
        "battery_survival",
        "delivery_integrity",
    }
    required_never_allowed = {
        "watch_invents_non_safety_plan",
        "watch_optimizes_by_stopping_microphone",
        "watch_shows_operational_chatter_as_primary_content",
    }
    return diagnostic_result({
        "schema_version": status.get("agent_executor_schema_version") == 1,
        "decision_authority": status.get("agent_decision_authority") == "Agent",
        "is_decision_authority": bool(status.get("agent_is_decision_authority")),
        "boss_employee_relationship": status.get("agent_watch_relationship") == "boss_employee",
        "agent_is_boss": bool(status.get("agent_is_boss")),
        "watch_is_employee": bool(status.get("watch_is_employee")),
        "executor_boundary": status.get("watch_executor_boundary")
        == "execute_agent_with_jit_overlay_and_safety_feedback",
        "executor_role": status.get("watch_executor_role") in {
            "DirectAgentExecutor",
            "JustInTimeOverlay",
            "SafetyRecovery",
        },
        "execution_decision": agent_execution_decision_verified(status),
        "watchface_decision_trace": watchface_decision_trace_verified(status),
        "must_report_overlay": bool(status.get("watch_executor_must_report_overlay")),
        "allowed_autonomy": required_allowed.issubset(allowed_autonomy),
        "never_allowed": required_never_allowed.issubset(never_allowed),
    })


def agent_execution_decision_verified(record: dict[str, Any]) -> bool:
    return bool(agent_execution_decision_diagnostics(record)["verified"])


def agent_execution_decision_diagnostics(record: dict[str, Any]) -> dict[str, Any]:
    role = clean_string(record.get("watch_executor_role"))
    expected = EXECUTOR_ROLE_DECISION_CONTRACT.get(role or "")
    evidence_present = (
        bool(record.get("agent_execution_evidence_present"))
        or positive_int(record.get("agent_execution_evidence_count"))
        or bool(string_list(record.get("agent_execution_evidence")))
    )
    return diagnostic_result({
        "executor_role_known": expected is not None,
        "outcome_matches_role": expected is not None and record.get("agent_execution_outcome") == expected[0],
        "owner_matches_role": expected is not None and record.get("agent_execution_owner") == expected[1],
        "reason_present": clean_string(record.get("agent_execution_reason")) is not None,
        "executed_mode_present": clean_string(record.get("agent_executed_mode")) is not None,
        "evidence_present": evidence_present,
    })


def watchface_decision_trace_verified(record: dict[str, Any]) -> bool:
    return bool(watchface_decision_trace_diagnostics(record)["verified"])


def watchface_decision_trace_diagnostics(record: dict[str, Any]) -> dict[str, Any]:
    role = clean_string(record.get("watchface_decision_trace_executor_role"))
    expected = EXECUTOR_ROLE_DECISION_CONTRACT.get(role or "")
    evidence_present = (
        bool(record.get("watchface_decision_trace_evidence_present"))
        or positive_int(record.get("watchface_decision_trace_evidence_count"))
        or bool(string_list(record.get("watchface_decision_trace_evidence")))
    )
    visible_lines_present = (
        positive_int(record.get("watchface_decision_trace_visible_line_count"))
        or bool(string_list(record.get("watchface_decision_trace_visible_lines")))
    )
    feedback_key = clean_string(record.get("agent_execution_feedback_key"))
    trace_feedback_key = clean_string(record.get("watchface_decision_trace_feedback_key"))
    feedback_key_matches = feedback_key is None or feedback_key == trace_feedback_key
    payload_updated_at_ms = positive_int_value(record.get("watchface_decision_trace_payload_updated_at_ms"))
    payload_expires_at_ms = positive_int_value(record.get("watchface_decision_trace_payload_expires_at_ms"))
    dynamic_summaries_present = all(
        isinstance(record.get(field), bool)
        for field in (
            "watchface_decision_trace_candidate_dynamic_present",
            "watchface_decision_trace_selected_dynamic_present",
            "watchface_decision_trace_competing_dynamic_present",
            "watchface_decision_trace_local_dynamic_present",
            "watchface_decision_trace_agent_dynamic_present",
        )
    )
    dynamic_summaries_coherent = all(
        watchface_dynamic_trace_summary_verified(record, prefix)
        for prefix in (
            "watchface_decision_trace_candidate_dynamic",
            "watchface_decision_trace_selected_dynamic",
            "watchface_decision_trace_competing_dynamic",
            "watchface_decision_trace_local_dynamic",
            "watchface_decision_trace_agent_dynamic",
        )
    )
    local_overlay_matches_outcome = (
        record.get("watchface_decision_trace_outcome") != "ApplyLocalOverlay"
        or record.get("watchface_decision_trace_local_overlay_present") is True
    )
    return diagnostic_result({
        "schema_version": record.get("watchface_decision_trace_schema_version") == 1,
        "executor_role_known": expected is not None,
        "surface_present": clean_string(record.get("watchface_decision_trace_surface")) is not None,
        "reason_present": clean_string(record.get("watchface_decision_trace_reason")) is not None,
        "why_present": clean_string(record.get("watchface_decision_trace_why")) is not None,
        "executed_mode_present": clean_string(record.get("watchface_decision_trace_executed_mode")) is not None,
        "payload_drive_backed": record.get("watchface_decision_trace_payload_drive_backed") is True,
        "payload_not_expired": record.get("watchface_decision_trace_payload_expired") is False,
        "payload_decision_id": clean_string(record.get("watchface_decision_trace_payload_decision_id")) is not None,
        "payload_updated_at_ms": payload_updated_at_ms is not None,
        "payload_expires_at_ms": payload_expires_at_ms is not None,
        "payload_time_window": (
            payload_updated_at_ms is not None
            and payload_expires_at_ms is not None
            and payload_expires_at_ms > payload_updated_at_ms
        ),
        "agent_present_bool": isinstance(record.get("watchface_decision_trace_agent_present"), bool),
        "local_overlay_present_bool": isinstance(
            record.get("watchface_decision_trace_local_overlay_present"),
            bool,
        ),
        "agent_can_learn": record.get("watchface_decision_trace_agent_can_learn") is True,
        "decision_authority": record.get("watchface_decision_trace_decision_authority") == "Agent",
        "agent_is_authority": record.get("watchface_decision_trace_agent_is_authority") is True,
        "outcome_matches_role": expected is not None and record.get("watchface_decision_trace_outcome") == expected[0],
        "owner_matches_role": expected is not None and record.get("watchface_decision_trace_owner") == expected[1],
        "executor_role_matches_status": (
            record.get("watchface_decision_trace_executor_role") == record.get("watch_executor_role")
        ),
        "owner_matches_status": (
            record.get("watchface_decision_trace_owner") == record.get("agent_execution_owner")
        ),
        "outcome_matches_status": (
            record.get("watchface_decision_trace_outcome") == record.get("agent_execution_outcome")
        ),
        "reason_matches_status": (
            record.get("watchface_decision_trace_reason") == record.get("agent_execution_reason")
        ),
        "executed_mode_matches_status": (
            record.get("watchface_decision_trace_executed_mode") == record.get("agent_executed_mode")
        ),
        "evidence_present": evidence_present,
        "visible_lines_present": visible_lines_present,
        "feedback_key_matches": feedback_key_matches,
        "dynamic_summaries_present": dynamic_summaries_present,
        "dynamic_summaries_coherent": dynamic_summaries_coherent,
        "local_overlay_matches_outcome": local_overlay_matches_outcome,
    })


def watchface_dynamic_trace_summary_verified(record: dict[str, Any], prefix: str) -> bool:
    present = record.get(f"{prefix}_present")
    if not isinstance(present, bool):
        return False
    if not present:
        return True
    return (
        clean_string(record.get(f"{prefix}_mode")) is not None
        and clean_string(record.get(f"{prefix}_priority_source")) is not None
        and positive_int_value(record.get(f"{prefix}_priority")) is not None
    )


def agent_drive_payload_verified(status: dict[str, Any]) -> bool:
    return bool(agent_drive_payload_diagnostics(status)["verified"])


def agent_drive_payload_diagnostics(status: dict[str, Any]) -> dict[str, Any]:
    fingerprint = clean_string(status.get("agent_face_payload_fingerprint"))
    computed = clean_string(status.get("agent_face_computed_payload_fingerprint"))
    drive_sha = clean_string(status.get("agent_face_drive_marker_payload_sha256"))
    file_sha = clean_string(status.get("agent_face_file_sha256"))
    drive_bytes = positive_int_value(status.get("agent_face_drive_marker_payload_bytes"))
    file_bytes = positive_int_value(status.get("agent_face_file_bytes"))
    file_directive_diagnostics = agent_face_file_standing_directive_diagnostics(status)
    checks = {
        "drive_backed": bool(status.get("agent_face_drive_backed")),
        "not_expired": status.get("agent_face_expired") is False,
        "control_plane_verified": bool(status.get("agent_face_control_plane_verified")),
        "decision_authority": status.get("agent_face_decision_authority") == "Agent",
        "watch_role": status.get("agent_face_watch_role") == "executor_only",
        "control_plane": status.get("agent_face_control_plane") == "Drive",
        "executor_boundary": status.get("agent_face_executor_boundary")
        == "execute_agent_with_jit_overlay_and_safety_feedback",
        "payload_schema_version": status.get("agent_face_payload_schema_version") == 1,
        "decision_id": clean_string(status.get("agent_face_decision_id")) is not None,
        "decision_epoch_ms": positive_int(status.get("agent_face_decision_epoch_ms")),
        "fingerprint_declared": bool(status.get("agent_face_payload_fingerprint_declared")),
        "fingerprint_verified": bool(status.get("agent_face_payload_fingerprint_verified")),
        "fingerprint_present": fingerprint is not None,
        "computed_fingerprint_present": computed is not None,
        "fingerprint_sha256": fingerprint is not None and SHA256_RE.match(fingerprint) is not None,
        "fingerprint_matches_computed": fingerprint is not None and computed is not None and fingerprint == computed,
        "drive_marker_sha256_present": drive_sha is not None,
        "drive_marker_sha256_valid": drive_sha is not None and SHA256_RE.match(drive_sha) is not None,
        "drive_marker_payload_bytes": drive_bytes is not None,
        "agent_face_file_readable": bool(status.get("agent_face_file_readable")),
        "agent_face_file_json_valid": bool(status.get("agent_face_file_json_valid")),
        "agent_face_file_decision_authority": (
            status.get("agent_face_file_decision_authority") == "Agent"
        ),
        "agent_face_file_watch_role": status.get("agent_face_file_watch_role") == "executor_only",
        "agent_face_file_control_plane": status.get("agent_face_file_control_plane") == "Drive",
        "agent_face_file_payload_schema_version": (
            status.get("agent_face_file_payload_schema_version") == 1
        ),
        "agent_face_file_decision_id": clean_string(status.get("agent_face_file_decision_id")) is not None,
        "agent_face_file_sha256_present": file_sha is not None,
        "agent_face_file_sha256_valid": file_sha is not None and SHA256_RE.match(file_sha) is not None,
        "agent_face_file_bytes": file_bytes is not None,
        "agent_face_file_standing_directives_present": bool(
            file_directive_diagnostics["present"]
        ),
        "agent_face_file_standing_directive_required_names": bool(
            file_directive_diagnostics["required_names_present"]
        ),
        "agent_face_file_standing_directive_feedback_keys": bool(
            file_directive_diagnostics["required_feedback_keys_present"]
        ),
        "agent_face_file_standing_directive_required_signals": bool(
            file_directive_diagnostics["required_signals_present"]
        ),
        "agent_face_file_standing_directive_feedback_keys_unique": bool(
            file_directive_diagnostics["feedback_keys_unique"]
        ),
        "drive_marker_sha_matches_agent_face_file": (
            drive_sha is not None
            and file_sha is not None
            and drive_sha.lower() == file_sha.lower()
        ),
        "drive_marker_bytes_match_agent_face_file": (
            drive_bytes is not None
            and file_bytes is not None
            and drive_bytes == file_bytes
        ),
    }
    result = diagnostic_result(checks)
    result["drive_marker_sha_matches_agent_face_file"] = checks[
        "drive_marker_sha_matches_agent_face_file"
    ]
    result["drive_marker_bytes_match_agent_face_file"] = checks[
        "drive_marker_bytes_match_agent_face_file"
    ]
    if file_sha is not None:
        result["agent_face_file_sha256"] = file_sha
    if file_bytes is not None:
        result["agent_face_file_bytes"] = file_bytes
    result["agent_face_file_standing_directive_names"] = file_directive_diagnostics["names"]
    result["agent_face_file_standing_directive_feedback_keys"] = file_directive_diagnostics[
        "feedback_keys"
    ]
    result["agent_face_file_standing_directive_missing_names"] = file_directive_diagnostics[
        "missing_names"
    ]
    result["agent_face_file_standing_directive_missing_feedback_keys"] = (
        file_directive_diagnostics["missing_feedback_keys"]
    )
    result["agent_face_file_standing_directive_missing_required_signals"] = (
        file_directive_diagnostics["missing_required_signals"]
    )
    last_rejection_reason = clean_string(status.get("agent_face_last_rejection_reason"))
    last_rejection_at_ms = positive_int_value(status.get("agent_face_last_rejection_at_ms"))
    last_rejection_flag = status.get("agent_face_last_payload_rejected") is True
    if last_rejection_flag or last_rejection_reason is not None or last_rejection_at_ms is not None:
        result["verified"] = False
        if "agent_face_last_payload_rejected" not in result["failures"]:
            result["failures"].append("agent_face_last_payload_rejected")
        result["agent_face_last_payload_rejected"] = True
        if last_rejection_reason is not None:
            result["agent_face_last_rejection_reason"] = last_rejection_reason
        if last_rejection_at_ms is not None:
            result["agent_face_last_rejection_at_ms"] = last_rejection_at_ms
        last_rejection_sha = clean_string(status.get("agent_face_last_rejection_payload_sha256"))
        if last_rejection_sha is not None:
            result["agent_face_last_rejection_payload_sha256"] = last_rejection_sha
        last_rejection_bytes = positive_int_value(status.get("agent_face_last_rejection_payload_bytes"))
        if last_rejection_bytes is not None:
            result["agent_face_last_rejection_payload_bytes"] = last_rejection_bytes
        action_required = clean_string(status.get("agent_face_last_rejection_action_required"))
        if action_required is not None:
            result["agent_face_last_rejection_action_required"] = action_required
    return result


def agent_face_file_standing_directive_diagnostics(status: dict[str, Any]) -> dict[str, Any]:
    directives = [
        dict_value(item)
        for item in list_value(status.get("agent_face_file_standing_directives"))
        if isinstance(item, dict)
    ]
    by_name: dict[str, dict[str, Any]] = {}
    for directive in directives:
        name = clean_string(directive.get("name"))
        if name is not None:
            by_name[name] = directive
    names = sorted(by_name)
    missing_names = [name for name in REQUIRED_STANDING_DIRECTIVES if name not in by_name]
    missing_feedback_keys = [
        name
        for name in REQUIRED_STANDING_DIRECTIVES
        if name in by_name
        and clean_string(
            by_name[name].get("feedback_key")
            or by_name[name].get("feedbackKey")
            or by_name[name].get("priority_feedback_key")
            or by_name[name].get("priorityFeedbackKey")
        )
        is None
    ]
    missing_required_signals = [
        name
        for name in REQUIRED_STANDING_DIRECTIVES
        if name in by_name
        and not string_list(
            by_name[name].get("required_signals", by_name[name].get("requiredSignals"))
        )
    ]
    feedback_keys = [
        key
        for key in (
            clean_string(
                directive.get("feedback_key")
                or directive.get("feedbackKey")
                or directive.get("priority_feedback_key")
                or directive.get("priorityFeedbackKey")
            )
            for directive in directives
        )
        if key is not None
    ]
    return {
        "present": len(directives) >= len(REQUIRED_STANDING_DIRECTIVES),
        "required_names_present": not missing_names,
        "required_feedback_keys_present": not missing_names and not missing_feedback_keys,
        "required_signals_present": not missing_names and not missing_required_signals,
        "feedback_keys_unique": len(feedback_keys) == len(set(feedback_keys)),
        "names": names,
        "feedback_keys": sorted(feedback_keys),
        "missing_names": missing_names,
        "missing_feedback_keys": missing_feedback_keys,
        "missing_required_signals": missing_required_signals,
    }


def agent_watchface_plan_verified(status: dict[str, Any]) -> bool:
    return bool(agent_watchface_plan_diagnostics(status)["verified"])


def agent_watchface_plan_diagnostics(status: dict[str, Any]) -> dict[str, Any]:
    visible_lines = string_list(status.get("agent_face_visible_watchface_lines"))
    explicit_lines = string_list(status.get("agent_face_watchface_lines"))
    visible_count = positive_int_value(status.get("agent_face_visible_watchface_line_count"))
    checks = {
        "drive_payload_verified": agent_drive_payload_verified(status),
        "visible_line_count_present": visible_count is not None,
        "visible_line_count_minimum": (
            visible_count is not None and visible_count >= MIN_AGENT_WATCHFACE_LINES
        ),
        "visible_lines_minimum": len(visible_lines) >= MIN_AGENT_WATCHFACE_LINES,
        "explicit_watchface_lines_minimum": len(explicit_lines) >= MIN_AGENT_WATCHFACE_LINES,
    }
    result = diagnostic_result(checks)
    result["minimum_required_lines"] = MIN_AGENT_WATCHFACE_LINES
    result["visible_line_count"] = visible_count
    result["visible_lines_count"] = len(visible_lines)
    result["explicit_watchface_lines_count"] = len(explicit_lines)
    result["visible_line_count_minimum"] = checks["visible_line_count_minimum"]
    result["visible_lines_minimum"] = checks["visible_lines_minimum"]
    result["explicit_watchface_lines_minimum"] = checks["explicit_watchface_lines_minimum"]
    return result


def agent_drive_background_verified(
    status: dict[str, Any],
    metadata: dict[str, Any],
    background_file_bytes: int | None,
) -> bool:
    return bool(agent_drive_background_diagnostics(status, metadata, background_file_bytes)["verified"])


def agent_drive_background_diagnostics(
    status: dict[str, Any],
    metadata: dict[str, Any],
    background_file_bytes: int | None,
) -> dict[str, Any]:
    requested_name = normalized_background_file_name(
        status.get("agent_face_background_drive_file_name")
    ) or normalized_background_file_name(status.get("agent_face_background_image"))
    metadata_name = normalized_background_file_name(metadata.get("drive_file_name"))
    remote_size = positive_int_value(metadata.get("drive_size_bytes"))
    local_size = background_file_bytes if isinstance(background_file_bytes, int) else None
    checksum = clean_string(metadata.get("drive_md5_checksum"))
    return diagnostic_result({
        "drive_payload_verified": agent_drive_payload_verified(status),
        "requested_background_name": requested_name is not None,
        "valid_drive_name": bool(status.get("agent_face_background_image_valid_drive_name")),
        "background_source_drive": status.get("agent_face_background_source") == "Drive",
        "metadata_name_matches_request": metadata_name == requested_name,
        "metadata_drive_file_id": clean_string(metadata.get("drive_file_id")) is not None,
        "metadata_modified_time": clean_string(metadata.get("drive_modified_time")) is not None,
        "metadata_cached_at_ms": positive_int(metadata.get("cached_at_ms")),
        "metadata_drive_size": remote_size is not None,
        "metadata_drive_size_within_limit": remote_size is not None and 0 < remote_size <= MAX_BACKGROUND_BYTES,
        "local_background_size": local_size is not None,
        "local_background_size_within_limit": local_size is not None and 0 < local_size <= MAX_BACKGROUND_BYTES,
        "local_size_matches_drive_size": local_size is not None and remote_size is not None and local_size == remote_size,
        "metadata_md5_valid": checksum is None or MD5_RE.match(checksum) is not None,
    })


def string_list(value: Any) -> list[str]:
    return [str(item) for item in list_value(value) if isinstance(item, str) and item.strip()]


def positive_int_value(value: Any) -> int | None:
    if isinstance(value, bool):
        return None
    try:
        number = int(value)
    except (TypeError, ValueError):
        return None
    return number if number > 0 else None


def positive_number(value: Any) -> bool:
    return positive_number_value(value) is not None


def positive_number_value(value: Any) -> float | None:
    if isinstance(value, bool):
        return None
    try:
        number = float(value)
    except (TypeError, ValueError):
        return None
    return number if math.isfinite(number) and number > 0 else None


def positive_int(value: Any) -> bool:
    if isinstance(value, bool):
        return False
    try:
        number = int(value)
    except (TypeError, ValueError):
        return False
    return number > 0


def adb_shell(adb: str, serial: str, *args: str) -> dict[str, Any]:
    command = [adb, "-s", serial, "shell", *args]
    try:
        completed = subprocess.run(command, text=True, capture_output=True, timeout=8, check=False)
    except (OSError, subprocess.TimeoutExpired) as error:
        return {"command": command, "exit_code": 124, "stdout": "", "stderr": str(error)}
    return {
        "command": command,
        "exit_code": completed.returncode,
        "stdout": completed.stdout,
        "stderr": completed.stderr,
    }


def adb_connect(adb: str, serial: str) -> dict[str, Any]:
    command = [adb, "connect", serial]
    try:
        completed = subprocess.run(command, text=True, capture_output=True, timeout=8, check=False)
    except (OSError, subprocess.TimeoutExpired) as error:
        return {"command": command, "exit_code": 124, "stdout": "", "stderr": str(error)}
    return {
        "command": command,
        "exit_code": completed.returncode,
        "stdout": completed.stdout,
        "stderr": completed.stderr,
    }


def adb_get_state(adb: str, serial: str) -> dict[str, Any]:
    command = [adb, "-s", serial, "get-state"]
    try:
        completed = subprocess.run(command, text=True, capture_output=True, timeout=4, check=False)
    except (OSError, subprocess.TimeoutExpired) as error:
        return {"command": command, "exit_code": 124, "stdout": "", "stderr": str(error)}
    return {
        "command": command,
        "exit_code": completed.returncode,
        "stdout": completed.stdout,
        "stderr": completed.stderr,
    }


def adb_exec_out(adb: str, serial: str, *args: str) -> dict[str, Any]:
    command = [adb, "-s", serial, "exec-out", *args]
    try:
        completed = subprocess.run(command, capture_output=True, timeout=8, check=False)
    except (OSError, subprocess.TimeoutExpired) as error:
        return {"command": command, "exit_code": 124, "stdout": b"", "stderr": str(error)}
    return {
        "command": command,
        "exit_code": completed.returncode,
        "stdout": completed.stdout,
        "stderr": completed.stderr.decode("utf-8", errors="replace"),
    }


def is_network_serial(serial: str) -> bool:
    host, port = split_network_serial(serial)
    return bool(host and port is not None)


def split_network_serial(serial: str) -> tuple[str | None, int | None]:
    host, sep, port = serial.rpartition(":")
    if not sep or not host or not port.isdigit():
        return None, None
    return host, int(port)


def adb_connect_reported_failure(stdout: str, stderr: str) -> bool:
    output = f"{stdout}\n{stderr}".lower()
    failure_markers = [
        "failed to connect",
        "unable to connect",
        "cannot connect",
        "connection refused",
        "no route to host",
        "timed out",
    ]
    return any(marker in output for marker in failure_markers)


def adb_connect_failure_kind(stdout: str, stderr: str) -> str:
    output = f"{stdout}\n{stderr}".lower()
    if "connection refused" in output:
        return "connection_refused"
    if "timed out" in output or "timeout" in output:
        return "timeout"
    if "no route to host" in output:
        return "no_route_to_host"
    if "unauthorized" in output:
        return "unauthorized"
    if "offline" in output:
        return "offline"
    if "could not resolve" in output or "unknown host" in output or "nodename nor servname" in output:
        return "host_unresolved"
    if "failed to connect" in output or "unable to connect" in output or "cannot connect" in output:
        return "connection_failed"
    return "unknown"


def adb_connect_recovery_action(failure_kind: str) -> str:
    actions = {
        "connection_refused": "re_enable_wireless_debugging_or_use_current_connect_port",
        "timeout": "confirm_same_wifi_and_re_enable_wireless_debugging",
        "no_route_to_host": "confirm_watch_ip_and_same_network",
        "unauthorized": "accept_debugging_prompt_or_repair_device",
        "offline": "reconnect_adb_until_get_state_device",
        "host_unresolved": "use_numeric_watch_ip_and_current_connect_port",
        "connection_failed": "refresh_wireless_debugging_connect_port",
    }
    return actions.get(failure_kind, "capture_new_pairing_or_connect_port_and_retry")


def capture_screenshot_probe(adb: str, serial: str) -> dict[str, Any]:
    adb_shell(adb, serial, "input", "keyevent", "KEYCODE_WAKEUP")
    screenshot = adb_exec_out(adb, serial, "screencap", "-p")
    data = screenshot["stdout"] if isinstance(screenshot.get("stdout"), bytes) else b""
    valid_png = data.startswith(b"\x89PNG\r\n\x1a\n")
    return {
        "readable": screenshot["exit_code"] == 0 and bool(data),
        "valid_png": valid_png,
        "bytes": len(data),
    }


def screenshot_probe_from_file(path: Path) -> dict[str, Any]:
    try:
        data = path.read_bytes()
    except OSError:
        data = b""
    valid_png = data.startswith(b"\x89PNG\r\n\x1a\n")
    return {
        "readable": bool(data),
        "valid_png": valid_png,
        "bytes": len(data),
    }


def mic_audio_dumpsys_evidence(output: str) -> dict[str, bool]:
    context = mic_audio_context(output)
    exact_package = bool(context)
    mic_source = bool(MIC_SOURCE_RE.search(context))
    unsilenced = bool(UNSILENCED_RE.search(context))
    return {
        "readable": bool(output.strip()),
        "exact_package": exact_package,
        "mic_source": mic_source,
        "unsilenced": unsilenced,
        "verified": exact_package and mic_source and unsilenced,
    }


def mic_audio_context(output: str) -> str:
    lines = output.splitlines()
    for index, line in enumerate(lines):
        if AUDIO_PACK_RE.search(line):
            start = max(0, index - 4)
            end = min(len(lines), index + 9)
            return "\n".join(lines[start:end])
    return ""


def parse_ls_size(output: str) -> int | None:
    for line in output.splitlines():
        if "agent_face_background" not in line:
            continue
        tokens = line.split()
        candidates = [int(token) for token in tokens if token.isdigit()]
        candidates = [value for value in candidates if value > 0]
        if candidates:
            return max(candidates)
    return None


def parse_wm_size(output: str) -> tuple[int, int]:
    for token in output.replace("\n", " ").split():
        if "x" in token:
            left, right = token.split("x", 1)
            if left.isdigit() and right.isdigit():
                return int(left), int(right)
    return 450, 450


def parse_key_value(spec: str, flag: str) -> tuple[str, str]:
    if "=" not in spec:
        raise SystemExit(f"{flag} must use LABEL=VALUE: {spec}")
    key, value = spec.split("=", 1)
    key = key.strip()
    value = value.strip()
    if not key or not value:
        raise SystemExit(f"{flag} must use nonblank LABEL=VALUE: {spec}")
    return key, value


def parse_json_or_empty(text: str) -> dict[str, Any]:
    try:
        value = json.loads(text)
    except json.JSONDecodeError:
        return {}
    return value if isinstance(value, dict) else {}


def load_json_or_empty(path: Path) -> dict[str, Any]:
    try:
        value = json.loads(path.read_text())
    except (OSError, json.JSONDecodeError):
        return {}
    return value if isinstance(value, dict) else {}


def read_text_or_empty(path: Path) -> str:
    try:
        return path.read_text()
    except OSError:
        return ""


def clean_string(value: Any) -> str | None:
    if not isinstance(value, str):
        return None
    stripped = value.strip()
    return stripped or None


def first_stdout_line(result: dict[str, Any]) -> str | None:
    text = clean_string(result.get("stdout"))
    if text is None:
        return None
    for line in text.splitlines():
        stripped = line.strip()
        if stripped:
            return stripped
    return None


def compact_error(value: str, limit: int = 240) -> str:
    text = " ".join(value.split())
    return text if len(text) <= limit else text[: limit - 3] + "..."


def normalized_background_file_name(value: Any) -> str | None:
    name = clean_string(value)
    if name is None:
        return None
    if "/" in name or "\\" in name or name in {".", ".."}:
        return None
    return name if BACKGROUND_FILE_RE.match(name) is not None else None


def render_markdown(result: dict[str, Any]) -> str:
    evidence = dict_value(result.get("evidence"))
    validation = dict_value(result.get("validation"))
    lines = [
        "# ClawHark Final Install Evidence",
        "",
        f"Valid: {'yes' if validation.get('valid') else 'no'}",
        f"Component valid: {'yes' if validation.get('component_valid') else 'no'}",
        f"Pipeline ready: {'yes' if evidence.get('pipeline_overall_ready') else 'no'}",
        "",
    ]
    for device in list_value(evidence.get("devices")):
        if not isinstance(device, dict):
            continue
        label = device.get("label")
        failures = dict_value(validation.get("failed_device_checks")).get(label, [])
        component_failures = dict_value(validation.get("component_failed_device_checks")).get(label, [])
        probe = dict_value(device.get("adb_probe"))
        lines += [
            f"## {label} ({device.get('family')})",
            "",
            f"- ADB reachable: {'yes' if probe.get('adb_reachable') else 'no'}",
            f"- ADB probe error: {probe.get('probe_error', 'none')}",
        ]
        connect_failure_kind = clean_string(probe.get("adb_connect_failure_kind"))
        if connect_failure_kind is not None:
            lines.append(f"- ADB connect failure kind: {connect_failure_kind}")
        recovery_action = clean_string(probe.get("adb_connect_recovery_action"))
        if recovery_action is not None:
            lines.append(f"- ADB recovery action: {recovery_action}")
        lines += [
            f"- Installed: {'yes' if device.get('installed') else 'no'}",
            f"- Package versions current: {'yes' if device.get('package_versions_current') else 'no'}",
            f"- WFF selected: {'yes' if device.get('watchface_selected') else 'no'}",
            f"- MIC unsilenced: {'yes' if device.get('mic_unsilenced') else 'no'}",
            f"- Drive upload verified: {'yes' if device.get('drive_upload_verified') else 'no'}",
            f"- Watchface opens ClawHark: {'yes' if device.get('watchface_opens_clawhark') else 'no'}",
            f"- Rotation locked: {'yes' if device.get('rotation_locked') else 'no'}",
            f"- Agent executor contract: {'yes' if device.get('agent_executor_contract_verified') else 'no'}",
            f"- Watchface decision trace verified: {'yes' if device.get('watchface_decision_trace_verified') else 'no'}",
            f"- Agent Drive payload verified: {'yes' if device.get('agent_drive_payload_verified') else 'no'}",
            f"- Agent watchface plan verified: {'yes' if device.get('agent_watchface_plan_verified') else 'no'}",
            f"- Agent Drive background verified: {'yes' if device.get('agent_drive_background_verified') else 'no'}",
        ]
        for label_text, probe_key in (
            ("Executor blockers", "agent_executor_contract_blockers"),
            ("Trace blockers", "watchface_decision_trace_blockers"),
            ("Drive payload blockers", "agent_drive_payload_blockers"),
            ("Watchface plan blockers", "agent_watchface_plan_blockers"),
            ("Background blockers", "agent_drive_background_blockers"),
            ("Package version blockers", "package_version_blockers"),
            ("HRV blockers", "hrv_blockers"),
        ):
            blockers = string_list(probe.get(probe_key))
            if blockers:
                lines.append(f"- {label_text}: {', '.join(blockers)}")
        if device.get("family") == "samsung_watch5_pro":
            rmssd = probe.get("hrv_accepted_rmssd_ms")
            rmssd_text = f"yes ({rmssd:g} ms)" if isinstance(rmssd, (int, float)) else (
                "yes" if probe.get("hrv_accepted_rmssd_present") else "no"
            )
            hrv_verified_source = clean_string(device.get("hrv_verified_source")) or "none"
            lines += [
                f"- Watch5 HRV verified: {'yes' if device.get('hrv_verified') else 'no'} ({hrv_verified_source})",
                f"- ADB HRV accepted RMSSD: {rmssd_text}",
                f"- ADB HRV tracker started: {'yes' if probe.get('hrv_tracker_started') else 'no'}",
                f"- ADB HRV IBI seen: {'yes' if probe.get('hrv_ibi_seen') else 'no'}",
                f"- ADB HRV availability blocker: {'yes' if probe.get('hrv_available_false') else 'no'}",
                f"- ADB HRV deferred by charging policy: {'yes' if probe.get('hrv_deferred_by_charging_mic_only') else 'no'}",
            ]
            runtime_condition = clean_string(probe.get("hrv_required_runtime_condition"))
            if runtime_condition is not None:
                lines.append(f"- ADB HRV required runtime condition: {runtime_condition}")
            hrv_source = clean_string(probe.get("hrv_source"))
            if hrv_source is not None:
                lines.append(f"- ADB HRV source: {hrv_source}")
            ibi_samples = positive_int_value(probe.get("hrv_samsung_ibi_samples_seen"))
            if ibi_samples is not None:
                lines.append(f"- ADB HRV Samsung IBI samples seen: {ibi_samples}")
        lines += [
            f"- Component missing: {', '.join(component_failures) if component_failures else 'none'}",
            f"- Missing: {', '.join(failures) if failures else 'none'}",
            "",
        ]
    return "\n".join(lines)


def load_json(path: Path) -> dict[str, Any]:
    value = json.loads(path.read_text())
    return value if isinstance(value, dict) else {}


def dict_value(value: Any) -> dict[str, Any]:
    return value if isinstance(value, dict) else {}


def list_value(value: Any) -> list[Any]:
    return value if isinstance(value, list) else []


if __name__ == "__main__":
    raise SystemExit(main(sys.argv[1:]))
