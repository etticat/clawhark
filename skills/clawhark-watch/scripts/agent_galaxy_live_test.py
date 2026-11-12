#!/usr/bin/env python3
"""Run the Galaxy Watch5 Pro live install/test evidence loop when ADB is reachable."""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import socket
import subprocess
import sys
import time
from pathlib import Path
from typing import Any


SCRIPT_DIR = Path(__file__).resolve().parent
REPO_ROOT = SCRIPT_DIR.parents[2]
if str(SCRIPT_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPT_DIR))

import agent_field_proof_contract  # noqa: E402

DEFAULT_HOST_BY_FAMILY = {
    "samsung_watch5_pro": os.environ.get("CLAWHARK_SAMSUNG_WATCH_HOST", ""),
    "pixel_watch": os.environ.get("CLAWHARK_PIXEL_WATCH_HOST", ""),
}
DEFAULT_HOST = ""
DEFAULT_PORTS = (35967, 44763, 43913, 38939)
MIN_FINAL_FIELD_PROOF_HOURS = 16.0
MAX_FINAL_FIELD_PROOF_DRAIN_PERCENT_PER_HOUR = 100.0 / MIN_FINAL_FIELD_PROOF_HOURS


def main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--adb", default="adb", help="ADB executable")
    parser.add_argument(
        "--host",
        action="append",
        default=[],
        help=(
            "ADB host candidate; repeat to try multiple hosts. Without --host, discovery uses connected "
            "devices and mDNS. Optional family defaults can be supplied through CLAWHARK_SAMSUNG_WATCH_HOST "
            "or CLAWHARK_PIXEL_WATCH_HOST."
        ),
    )
    parser.add_argument("--port", action="append", type=int, default=[], help="Known ADB port candidate")
    parser.add_argument("--serial", help="Known ADB serial or IP:port; bypasses discovery when supplied")
    parser.add_argument("--label", default="watch5", help="Device label for final-install evidence")
    parser.add_argument("--family", default="samsung_watch5_pro", help="Device family for final-install evidence")
    parser.add_argument("--pipeline-dir", type=Path, default=REPO_ROOT / "build/agent_pipeline_current")
    parser.add_argument("--output-dir", type=Path, required=True)
    parser.add_argument("--install", action="store_true", help="Install app and WFF before collecting proof")
    parser.add_argument(
        "--install-mode",
        choices=("auto", "watch5_predeploy", "adb_apks"),
        default="auto",
        help="Install strategy. auto uses Watch5 predeploy for Samsung and direct APK installs otherwise.",
    )
    parser.add_argument("--app-apk", type=Path, default=REPO_ROOT / "app/build/outputs/apk/debug/app-debug.apk")
    parser.add_argument(
        "--watchface-apk",
        type=Path,
        default=REPO_ROOT / "watchface/build/outputs/apk/debug/watchface-debug.apk",
    )
    parser.add_argument("--require-hrv-runtime", action="store_true")
    parser.add_argument(
        "--force-upload",
        action=argparse.BooleanOptionalAction,
        default=True,
        help=(
            "Request the app's force-upload path before collecting the ADB bundle. "
            "This asks the watch to push health and audio backlog through its linked Drive account."
        ),
    )
    parser.add_argument(
        "--force-upload-wait-seconds",
        type=float,
        default=0.0,
        help="Optional delay after the force-upload request before bundle collection.",
    )
    parser.add_argument(
        "--require-field-proof",
        action="store_true",
        help=(
            "Require the analyzed Watch5 ADB bundle to satisfy the full field-proof checklist. "
            "Use this for the final Galaxy soak, not for a short install smoke."
        ),
    )
    parser.add_argument("--tap-watchface", action=argparse.BooleanOptionalAction, default=True)
    parser.add_argument("--wait-seconds", type=int, default=0)
    parser.add_argument("--poll-seconds", type=float, default=5.0)
    parser.add_argument("--connect-timeout-seconds", type=float, default=1.0)
    parser.add_argument("--skip-port-check", action="store_true", help="For test fakes or already proxied ADB")
    parser.add_argument("--strict", action="store_true", help="Exit non-zero unless the live smoke is valid")
    parser.add_argument("--predeploy-script", type=Path, default=SCRIPT_DIR / "watch5_pro_predeploy.sh")
    parser.add_argument("--adb-bundle-script", type=Path, default=SCRIPT_DIR / "agent_adb_bundle.py")
    parser.add_argument("--final-install-script", type=Path, default=SCRIPT_DIR / "agent_final_install_evidence.py")
    args = parser.parse_args(argv)

    result = run_live_test(args)
    args.output_dir.mkdir(parents=True, exist_ok=True)
    summary_path = args.output_dir / "galaxy_live_test.json"
    result["summary_path"] = str(summary_path.resolve())
    summary_path.write_text(json.dumps(result, indent=2, sort_keys=True) + "\n")
    print(json.dumps(result, indent=2, sort_keys=True))
    if args.strict and not result["validation"]["valid"]:
        return 2 if not result.get("adb_ready") else 1
    return 0


def run_live_test(args: argparse.Namespace) -> dict[str, Any]:
    started_at_ms = epoch_ms()
    output_dir = args.output_dir.resolve()
    hosts = live_test_host_candidates(args)
    result: dict[str, Any] = {
        "role": "agent_galaxy_live_test",
        "schema_version": 1,
        "started_at_ms": started_at_ms,
        "host": hosts[0] if hosts else None,
        "hosts": hosts,
        "known_ports": sorted(set([*DEFAULT_PORTS, *args.port])),
        "label": args.label,
        "family": args.family,
        "install_mode": resolve_install_mode(args),
        "install_requested": bool(args.install),
        "install_attempted": False,
        "force_upload_requested": bool(args.force_upload),
        "force_upload_attempted": False,
        "field_proof_required": bool(args.require_field_proof),
        "tap_watchface_requested": bool(args.tap_watchface),
        "commands": [],
        "discovery": {},
        "adb_ready": False,
        "selected_serial": None,
        "blocking_condition": None,
        "recovery_action": None,
    }
    discovery = discover_serial(args, result)
    result["discovery"] = discovery
    serial = discovery.get("selected_serial")
    if not serial:
        result["blocking_condition"] = discovery.get("blocking_condition", "adb_unavailable")
        result["recovery_action"] = discovery.get(
            "recovery_action",
            "re_enable_wireless_debugging_or_use_current_connect_port",
        )
        return finish_result(result)

    result["adb_ready"] = True
    result["selected_serial"] = serial
    if args.install:
        result["install_attempted"] = True
        predeploy = run_predeploy(args, serial)
        result["commands"].append(predeploy)
        if predeploy["exit_code"] != 0:
            result["blocking_condition"] = "predeploy_install_failed"
            return finish_result(result)
    else:
        predeploy = run_predeploy(args, serial)
        result["commands"].append(predeploy)
        if predeploy["exit_code"] != 0:
            result["blocking_condition"] = "predeploy_verification_failed"
            return finish_result(result)

    if args.force_upload:
        result["force_upload_attempted"] = True
        force_upload = run_force_upload(args, serial)
        result["commands"].append(force_upload)
        if force_upload["exit_code"] != 0:
            result["blocking_condition"] = "force_upload_request_failed"
            result["recovery_action"] = "reopen_clawhark_and_retry_force_upload_before_bundle"
            return finish_result(result)
        if args.force_upload_wait_seconds > 0:
            time.sleep(args.force_upload_wait_seconds)

    bundle_dir = output_dir / "adb_bundle"
    bundle = run_adb_bundle(args, serial, bundle_dir)
    result["commands"].append(bundle)
    result["adb_bundle_dir"] = str(bundle_dir)
    result["adb_bundle_manifest"] = str(bundle_dir / "adb_bundle_manifest.json")
    if (bundle_dir / "adb_bundle_manifest.json").is_file():
        result["adb_bundle_manifest_sha256"] = file_sha256(bundle_dir / "adb_bundle_manifest.json")
    bundle_manifest = read_json_object(bundle_dir / "adb_bundle_manifest.json")
    result["adb_bundle_valid"] = bool(bundle_manifest.get("validation", {}).get("valid"))
    bundle_summary = read_json_object(adb_bundle_summary_path(bundle_dir))
    result["adb_bundle_summary"] = galaxy_summary_report(bundle_summary, args.family)
    if bundle["exit_code"] != 0 or not result["adb_bundle_valid"]:
        result["blocking_condition"] = "adb_bundle_failed"
        return finish_result(result)
    if args.require_field_proof and list_value(
        result["adb_bundle_summary"].get("missing_perfection_proof")
    ):
        result["blocking_condition"] = "field_proof_incomplete"
        result["recovery_action"] = field_proof_recovery_action(args.family)

    final_install = run_final_install(args, serial, bundle_dir, output_dir)
    result["commands"].append(final_install)
    result["final_install_stdout"] = str(output_dir / "final_install_stdout.json")
    result["final_install_evidence"] = str(output_dir / "final_install_evidence.json")
    if (output_dir / "final_install_stdout.json").is_file():
        result["final_install_stdout_sha256"] = file_sha256(output_dir / "final_install_stdout.json")
    if (output_dir / "final_install_evidence.json").is_file():
        result["final_install_evidence_sha256"] = file_sha256(output_dir / "final_install_evidence.json")
    final_payload = parse_json_text(final_install.get("stdout", ""))
    validation = final_payload.get("validation", {}) if isinstance(final_payload, dict) else {}
    result["final_install_valid"] = bool(validation.get("valid"))
    result["final_install_component_valid"] = bool(validation.get("component_valid"))
    result["final_install_component_failures"] = validation.get("component_failed_device_checks", {})
    if final_install["exit_code"] != 0:
        result["blocking_condition"] = "final_install_evidence_failed"
    elif not result["final_install_component_valid"]:
        result["blocking_condition"] = "final_install_component_invalid"
    elif not result["final_install_valid"] and result.get("blocking_condition") is None:
        result["blocking_condition"] = "final_install_evidence_incomplete"
        result["recovery_action"] = "regenerate_final_install_evidence_after_pipeline_ready"
    return finish_result(result)


def discover_serial(args: argparse.Namespace, result: dict[str, Any]) -> dict[str, Any]:
    deadline = time.time() + max(0, args.wait_seconds)
    attempts: list[dict[str, Any]] = []
    while True:
        attempt = discovery_attempt(args)
        attempts.append(attempt)
        if attempt.get("selected_serial"):
            return {"attempts": attempts, **attempt}
        if time.time() >= deadline:
            return {"attempts": attempts, **attempt}
        time.sleep(max(0.2, args.poll_seconds))


def discovery_attempt(args: argparse.Namespace) -> dict[str, Any]:
    hosts = live_test_host_candidates(args)
    attempt: dict[str, Any] = {
        "candidate_hosts": hosts,
        "mdns_endpoints": [],
        "device_serials": [],
        "connect_attempts": [],
        "selected_serial": None,
    }
    if args.serial:
        serial_probe = ensure_serial_ready(args, args.serial)
        attempt["serial_probe"] = serial_probe
        if serial_probe["ready"]:
            attempt["selected_serial"] = args.serial
            return attempt
        attempt["blocking_condition"] = serial_probe.get("blocking_condition", "adb_unreachable")
        attempt["recovery_action"] = serial_probe.get("recovery_action")
        return attempt

    devices = run_command([args.adb, "devices", "-l"], cwd=REPO_ROOT)
    attempt["adb_devices"] = command_brief(devices)
    device_serials = parse_adb_devices(devices["stdout"])
    attempt["device_serials"] = device_serials
    if device_serials:
        connected_probes = [connected_device_family_probe(args, serial) for serial in device_serials]
        attempt["connected_device_probes"] = connected_probes
        for probe in connected_probes:
            if probe.get("ready") and probe.get("family_matches"):
                attempt["selected_serial"] = probe.get("serial")
                return attempt
        attempt["connected_device_mismatch"] = True

    mdns = run_command([args.adb, "mdns", "services"], cwd=REPO_ROOT)
    attempt["adb_mdns"] = command_brief(mdns)
    mdns_endpoints = parse_mdns_endpoints(mdns["stdout"])
    attempt["mdns_endpoints"] = [
        {"service": service, "host": host, "port": port}
        for service, host, port in mdns_endpoints
    ]
    candidates = endpoint_candidates(hosts, args.port, mdns_endpoints)
    attempt["candidate_endpoints"] = [
        {"serial": serial, "source": source}
        for serial, source in candidates
    ]
    for serial, source in candidates:
        connect_attempt = connect_network_serial(args, serial, source)
        attempt["connect_attempts"].append(connect_attempt)
        if connect_attempt.get("ready"):
            attempt["selected_serial"] = serial
            return attempt
    if any(not item.get("port_open", False) for item in attempt["connect_attempts"]):
        attempt["blocking_condition"] = "adb_port_closed"
        attempt["recovery_action"] = "re_enable_wireless_debugging_or_use_current_connect_port"
    else:
        attempt["blocking_condition"] = "adb_unavailable"
        attempt["recovery_action"] = "re_enable_wireless_debugging_or_pair_watch"
    return attempt


def connected_device_family_probe(args: argparse.Namespace, serial: str) -> dict[str, Any]:
    model_command = run_command([args.adb, "-s", serial, "shell", "getprop", "ro.product.model"], cwd=REPO_ROOT)
    manufacturer_command = run_command(
        [args.adb, "-s", serial, "shell", "getprop", "ro.product.manufacturer"],
        cwd=REPO_ROOT,
    )
    model = clean_string(model_command.get("stdout"))
    manufacturer = clean_string(manufacturer_command.get("stdout"))
    family = family_from_device_identity(model=model, manufacturer=manufacturer)
    return {
        "serial": serial,
        "ready": model_command.get("exit_code") == 0,
        "model": model,
        "manufacturer": manufacturer,
        "detected_family": family,
        "requested_family": args.family,
        "family_matches": device_family_matches(args.family, family, model, manufacturer),
        "model_probe": command_brief(model_command),
        "manufacturer_probe": command_brief(manufacturer_command),
    }


def family_from_device_identity(
    *,
    model: str | None,
    manufacturer: str | None,
) -> str | None:
    model_text = (model or "").lower()
    manufacturer_text = (manufacturer or "").lower()
    if "pixel watch" in model_text or ("google" in manufacturer_text and "watch" in model_text):
        return "pixel_watch"
    if model_text.startswith("sm-r92") or (
        "samsung" in manufacturer_text and ("watch5 pro" in model_text or model_text.startswith("sm-r92"))
    ):
        return "samsung_watch5_pro"
    return None


def device_family_matches(
    requested_family: str,
    detected_family: str | None,
    model: str | None,
    manufacturer: str | None,
) -> bool:
    if requested_family == detected_family:
        return True
    model_text = (model or "").lower()
    manufacturer_text = (manufacturer or "").lower()
    if requested_family == "pixel_watch":
        return "pixel watch" in model_text or ("google" in manufacturer_text and "watch" in model_text)
    if requested_family == "samsung_watch5_pro":
        return model_text.startswith("sm-r92") or (
            "samsung" in manufacturer_text and "watch5 pro" in model_text
        )
    return detected_family is None


def endpoint_candidates(
    hosts: list[str] | str | None,
    extra_ports: list[int],
    mdns_endpoints: list[tuple[str, str, int]],
) -> list[tuple[str, str]]:
    candidate_hosts = normalize_host_list(hosts)
    host_filter = set(candidate_hosts)
    candidates: list[tuple[str, str]] = []
    seen: set[str] = set()
    for service, endpoint_host, port in mdns_endpoints:
        if host_filter and endpoint_host not in host_filter:
            continue
        serial = f"{endpoint_host}:{port}"
        if serial not in seen:
            candidates.append((serial, f"mdns:{service}"))
            seen.add(serial)
    for host in candidate_hosts:
        for port in [*extra_ports, *DEFAULT_PORTS]:
            serial = f"{host}:{port}"
            if serial not in seen:
                candidates.append((serial, "known_port"))
                seen.add(serial)
    return candidates


def live_test_host_candidates(args: argparse.Namespace) -> list[str]:
    explicit_hosts = normalize_host_list(getattr(args, "host", []))
    if explicit_hosts:
        return explicit_hosts
    family = clean_string(getattr(args, "family", None)) or "samsung_watch5_pro"
    return normalize_host_list(DEFAULT_HOST_BY_FAMILY.get(family, DEFAULT_HOST))


def normalize_host_list(hosts: list[str] | str | None) -> list[str]:
    if hosts is None:
        raw_hosts: list[str] = []
    elif isinstance(hosts, str):
        raw_hosts = [hosts]
    else:
        raw_hosts = hosts
    normalized: list[str] = []
    seen: set[str] = set()
    for host in raw_hosts:
        clean = clean_string(host)
        if clean and clean not in seen:
            normalized.append(clean)
            seen.add(clean)
    return normalized


def connect_network_serial(args: argparse.Namespace, serial: str, source: str) -> dict[str, Any]:
    host, port = split_network_serial(serial)
    attempt: dict[str, Any] = {
        "serial": serial,
        "source": source,
        "host": host,
        "port": port,
        "port_open": False,
        "ready": False,
    }
    if not args.skip_port_check:
        attempt["port_open"] = is_port_open(host, port, args.connect_timeout_seconds)
        if not attempt["port_open"]:
            attempt["blocking_condition"] = "adb_port_closed"
            attempt["recovery_action"] = "re_enable_wireless_debugging_or_use_current_connect_port"
            return attempt
    else:
        attempt["port_open"] = True
    connect = run_command([args.adb, "connect", serial], cwd=REPO_ROOT)
    attempt["adb_connect"] = command_brief(connect)
    if connect["exit_code"] != 0 or adb_connect_failed(connect["stdout"], connect["stderr"]):
        attempt["blocking_condition"] = "adb_connect_failed"
        attempt["recovery_action"] = "re_enable_wireless_debugging_or_use_current_connect_port"
        return attempt
    state = adb_get_state(args.adb, serial)
    attempt["adb_get_state"] = command_brief(state)
    attempt["ready"] = state["exit_code"] == 0 and state["stdout"].strip().splitlines()[:1] == ["device"]
    if not attempt["ready"]:
        attempt["blocking_condition"] = "adb_unreachable"
        attempt["recovery_action"] = "re_enable_wireless_debugging_or_pair_watch"
        return attempt
    family_probe = connected_device_family_probe(args, serial)
    attempt["family_probe"] = family_probe
    if not family_probe.get("family_matches"):
        attempt["ready"] = False
        attempt["blocking_condition"] = "adb_family_mismatch"
        attempt["recovery_action"] = "use_serial_for_requested_watch_family"
    return attempt


def ensure_serial_ready(args: argparse.Namespace, serial: str) -> dict[str, Any]:
    if is_network_serial(serial):
        return connect_network_serial(args, serial, "explicit_serial")
    state = adb_get_state(args.adb, serial)
    ready = state["exit_code"] == 0 and state["stdout"].strip().splitlines()[:1] == ["device"]
    probe = {
        "serial": serial,
        "ready": ready,
        "adb_get_state": command_brief(state),
        "blocking_condition": None if ready else "adb_unreachable",
        "recovery_action": None if ready else "re_enable_wireless_debugging_or_pair_watch",
    }
    if ready:
        family_probe = connected_device_family_probe(args, serial)
        probe["family_probe"] = family_probe
        if not family_probe.get("family_matches"):
            probe["ready"] = False
            probe["blocking_condition"] = "adb_family_mismatch"
            probe["recovery_action"] = "use_serial_for_requested_watch_family"
    return probe


def run_predeploy(args: argparse.Namespace, serial: str) -> dict[str, Any]:
    install_mode = resolve_install_mode(args)
    if install_mode == "adb_apks":
        if not args.install:
            return run_command([args.adb, "-s", serial, "get-state"], cwd=REPO_ROOT)
        return run_command_sequence(
            f"adb direct APK install {serial}",
            [
                [args.adb, "-s", serial, "install", "-r", str(args.app_apk)],
                [args.adb, "-s", serial, "install", "-r", str(args.watchface_apk)],
            ],
            cwd=REPO_ROOT,
        )
    argv = ["bash", str(args.predeploy_script), "--serial", serial, "--require-device"]
    if args.install:
        argv.append("--install")
    if args.require_hrv_runtime:
        argv.append("--require-hrv-runtime")
    return run_command(argv, cwd=REPO_ROOT)


def run_adb_bundle(args: argparse.Namespace, serial: str, output_dir: Path) -> dict[str, Any]:
    argv = [
        sys.executable,
        str(args.adb_bundle_script),
        "--serial",
        serial,
        "--adb",
        args.adb,
        "--output-dir",
        str(output_dir),
        "--analyze",
        "--strict",
    ]
    if args.tap_watchface:
        argv.append("--tap-watchface")
    return run_command(argv, cwd=REPO_ROOT)


def run_force_upload(args: argparse.Namespace, serial: str) -> dict[str, Any]:
    return run_command(
        [
            args.adb,
            "-s",
            serial,
            "shell",
            "am",
            "start",
            "-n",
            "ai.etti.clawhark/.MainActivity",
            "-a",
            "ai.etti.clawhark.FORCE_UPLOAD",
        ],
        cwd=REPO_ROOT,
    )


def run_final_install(
    args: argparse.Namespace,
    serial: str,
    bundle_dir: Path,
    output_dir: Path,
) -> dict[str, Any]:
    evidence_path = output_dir / "final_install_evidence.json"
    argv = [
        sys.executable,
        str(args.final_install_script),
        "--pipeline-dir",
        str(args.pipeline_dir),
        "--device",
        f"{args.label}={args.family}",
        "--serial",
        f"{args.label}={serial}",
        "--adb",
        args.adb,
        "--probe-adb",
        "--adb-bundle",
        f"{args.label}={bundle_dir}",
        "--output",
        str(evidence_path),
        "--format",
        "json",
    ]
    if args.tap_watchface:
        argv.append("--tap-watchface")
    command = run_command(argv, cwd=REPO_ROOT)
    stdout_path = output_dir / "final_install_stdout.json"
    stdout_path.write_text(command["stdout"])
    return command


def resolve_install_mode(args: argparse.Namespace) -> str:
    requested = clean_string(getattr(args, "install_mode", None)) or "auto"
    if requested != "auto":
        return requested
    return "watch5_predeploy" if args.family == "samsung_watch5_pro" else "adb_apks"


def adb_bundle_summary_path(bundle_dir: Path) -> Path:
    current = bundle_dir / "summary.current.json"
    if current.is_file():
        return current
    return bundle_dir / "summary.json"


def galaxy_summary_report(summary: dict[str, Any], family: str) -> dict[str, Any]:
    field_proof = dict_value(summary.get("field_proof"))
    field_proof_validation = agent_field_proof_contract.validate_export_field_proof_status(
        field_proof
    )
    failing_requirements = string_list(field_proof_validation.get("failing_requirement_ids"))
    warning_requirements = string_list(field_proof_validation.get("warning_requirement_ids"))
    missing_requirements = string_list(field_proof_validation.get("missing_requirement_ids"))
    shape_issues = string_list(field_proof_validation.get("shape_issues"))
    field_proof_valid = clean_string(field_proof_validation.get("status")) == "pass"
    smoke_checks = galaxy_smoke_checks(summary, family)
    final_soak_checks = galaxy_final_soak_checks(summary)
    missing_smoke = sorted(name for name, ok in smoke_checks.items() if not ok)
    missing_final_soak = sorted(name for name, ok in final_soak_checks.items() if not ok)
    missing_perfection_proof = []
    missing_perfection_proof.extend(f"field_proof:{item}" for item in failing_requirements)
    missing_perfection_proof.extend(f"field_proof_warning:{item}" for item in warning_requirements)
    missing_perfection_proof.extend(f"field_proof_missing:{item}" for item in missing_requirements)
    missing_perfection_proof.extend(f"field_proof_shape:{item}" for item in shape_issues)
    missing_perfection_proof.extend(f"smoke:{item}" for item in missing_smoke)
    missing_perfection_proof.extend(f"soak:{item}" for item in missing_final_soak)
    return {
        "summary_present": bool(summary),
        "family": family,
        "duration_hours": summary.get("duration_hours"),
        "field_proof_valid": field_proof_valid,
        "field_proof_status": field_proof_validation.get("status"),
        "field_proof_reported_status": field_proof_validation.get("reported_status"),
        "field_proof_requirement_count": field_proof_validation.get("requirement_count"),
        "field_proof_expected_requirement_count": field_proof_validation.get("expected_requirement_count"),
        "field_proof_failing_requirement_ids": failing_requirements,
        "field_proof_warning_requirement_ids": warning_requirements,
        "field_proof_missing_requirement_ids": missing_requirements,
        "field_proof_shape_issues": shape_issues,
        "smoke_checks": smoke_checks,
        "smoke_valid": bool(summary) and not missing_smoke,
        "missing_smoke_checks": missing_smoke,
        "final_soak_checks": final_soak_checks,
        "final_soak_valid": bool(summary) and not missing_final_soak,
        "missing_final_soak_checks": missing_final_soak,
        "missing_perfection_proof": missing_perfection_proof,
    }


def galaxy_smoke_checks(summary: dict[str, Any], family: str) -> dict[str, bool]:
    drive = dict_value(summary.get("drive"))
    hrv = dict_value(summary.get("hrv"))
    mic = dict_value(summary.get("mic"))
    movement = dict_value(summary.get("movement"))
    package_versions = dict_value(summary.get("package_versions"))
    samsung = dict_value(summary.get("samsung"))
    stress = dict_value(summary.get("stress"))
    executor = dict_value(summary.get("agent_executor"))
    trace = dict_value(summary.get("watchface_decision_trace"))
    hrv_required = family == "samsung_watch5_pro"
    generic_active_rows = (
        positive_int(movement.get("generic_active_rows"))
        + positive_int(movement.get("activity_generic_active_rows"))
        + positive_int(movement.get("executor_generic_active_rows"))
    )
    return {
        "summary_present": bool(summary),
        "mic_always_on": bool(mic.get("healthy")) and bool(mic.get("continuous")),
        "drive_account": bool(drive.get("account_rows")) and not bool(drive.get("account_identity_error_kinds")),
        "drive_manifest": positive_int(drive.get("manifest_rows")) > 0
        and positive_int(drive.get("manifest_verified_false")) == 0,
        "drive_background": bool(dict_value(drive.get("background_status")).get("verified")),
        "live_heart_rate": positive_int(samsung.get("heart_rate_continuous_rows")) > 0
        or positive_number(dict_value(summary.get("heart_rate")).get("events_per_hour")) > 0
        or positive_int(dict_value(summary.get("heart_rate")).get("rows")) > 0
        or positive_int(dict_value(summary.get("heart_rate")).get("health_snapshot_rows")) > 0
        or positive_number(summary.get("heart_rate_events_per_hour")) > 0,
        "hrv_to_ability": (
            not hrv_required
            or (
                positive_int(hrv.get("accepted_rows")) > 0
                and positive_int(samsung.get("heart_rate_continuous_ibi_packet_rows")) > 0
            )
        ),
        "hrv_scored_stress": (
            not hrv_required
            or (
                positive_int(stress.get("hrv_scored_component_rows")) > 0
                and positive_int(stress.get("hr_only_fallback_rows")) == 0
            )
        ),
        "package_versions_current": bool(package_versions.get("current")),
        "agent_executor_contract": positive_int(executor.get("authority_true")) > 0
        and positive_int(executor.get("boss_true")) > 0
        and positive_int(executor.get("employee_true")) > 0,
        "watchface_decision_trace": bool(trace.get("contract_ready")),
        "movement_false_positive_audited": generic_active_rows == 0
        or bool(movement.get("false_positive_risk_reasons")),
    }


def galaxy_final_soak_checks(summary: dict[str, Any]) -> dict[str, bool]:
    battery = dict_value(summary.get("battery"))
    duration_hours = positive_number(summary.get("duration_hours"))
    observed_drain_percent_per_hour = positive_number(battery.get("observed_drain_percent_per_hour"))
    projected_runtime_hours = positive_number(battery.get("projected_runtime_hours"))
    target_runtime_hours = positive_number(battery.get("target_runtime_hours")) or MIN_FINAL_FIELD_PROOF_HOURS
    observed_runtime_hours = (
        100.0 / observed_drain_percent_per_hour
        if observed_drain_percent_per_hour > 0
        else 0.0
    )
    return {
        "duration_at_least_16h": duration_hours >= MIN_FINAL_FIELD_PROOF_HOURS,
        "battery_target_runtime_at_least_16h": target_runtime_hours >= MIN_FINAL_FIELD_PROOF_HOURS,
        "battery_observed_drain_present": observed_drain_percent_per_hour > 0,
        "battery_observed_drain_at_or_below_16h_max": (
            0 < observed_drain_percent_per_hour <= MAX_FINAL_FIELD_PROOF_DRAIN_PERCENT_PER_HOUR
        ),
        "battery_observed_runtime_at_least_target": observed_runtime_hours >= target_runtime_hours,
        "battery_meets_16h_target": battery.get("meets_16h_target") is True,
        "battery_projected_runtime_at_least_target": projected_runtime_hours >= target_runtime_hours,
    }


def field_proof_recovery_action(family: str) -> str:
    if family == "samsung_watch5_pro":
        return "run_full_watch5_field_soak_and_export_until_field_proof_passes"
    if family == "pixel_watch":
        return "run_full_pixel_field_soak_and_export_until_field_proof_passes"
    return "run_full_watch_field_soak_and_export_until_field_proof_passes"


def finish_result(result: dict[str, Any]) -> dict[str, Any]:
    result["ended_at_ms"] = epoch_ms()
    result["duration_ms"] = max(0, result["ended_at_ms"] - result["started_at_ms"])
    command_failures = [
        item["name"]
        for item in result.get("commands", [])
        if item.get("exit_code") != 0
    ]
    summary_report = dict_value(result.get("adb_bundle_summary"))
    smoke_valid = bool(summary_report.get("smoke_valid"))
    field_proof_valid = bool(summary_report.get("field_proof_valid"))
    perfection_valid = not list_value(summary_report.get("missing_perfection_proof"))
    valid = (
        bool(result.get("adb_ready"))
        and not command_failures
        and bool(result.get("adb_bundle_valid"))
        and smoke_valid
        and (field_proof_valid or not bool(result.get("field_proof_required")))
        and (perfection_valid or not bool(result.get("field_proof_required")))
        and bool(result.get("final_install_valid"))
        and bool(result.get("final_install_component_valid"))
    )
    result["validation"] = {
        "valid": valid,
        "adb_ready": bool(result.get("adb_ready")),
        "command_failures": command_failures,
        "install_requested": bool(result.get("install_requested")),
        "install_attempted": bool(result.get("install_attempted")),
        "force_upload_requested": bool(result.get("force_upload_requested")),
        "force_upload_attempted": bool(result.get("force_upload_attempted")),
        "adb_bundle_valid": bool(result.get("adb_bundle_valid")),
        "adb_bundle_smoke_valid": smoke_valid,
        "field_proof_required": bool(result.get("field_proof_required")),
        "field_proof_valid": field_proof_valid,
        "missing_perfection_proof": list_value(summary_report.get("missing_perfection_proof")),
        "final_install_valid": bool(result.get("final_install_valid")),
        "final_install_component_valid": bool(result.get("final_install_component_valid")),
        "blocking_condition": result.get("blocking_condition"),
        "recovery_action": result.get("recovery_action"),
    }
    return result


def run_command(argv: list[str], cwd: Path) -> dict[str, Any]:
    started_at_ms = epoch_ms()
    try:
        completed = subprocess.run(
            argv,
            cwd=cwd,
            text=True,
            stdout=subprocess.PIPE,
            stderr=subprocess.PIPE,
            check=False,
        )
        stdout = completed.stdout
        stderr = completed.stderr
        exit_code = completed.returncode
    except OSError as error:
        stdout = ""
        stderr = str(error)
        exit_code = 127
    ended_at_ms = epoch_ms()
    return {
        "name": " ".join(argv),
        "argv": argv,
        "exit_code": exit_code,
        "stdout": stdout,
        "stderr": stderr,
        "duration_ms": max(0, ended_at_ms - started_at_ms),
    }


def run_command_sequence(name: str, commands: list[list[str]], cwd: Path) -> dict[str, Any]:
    started_at_ms = epoch_ms()
    children = [run_command(command, cwd) for command in commands]
    ended_at_ms = epoch_ms()
    return {
        "name": name,
        "argv": [item for command in commands for item in command],
        "commands": children,
        "exit_code": next((child["exit_code"] for child in children if child["exit_code"] != 0), 0),
        "stdout": "\n".join(child.get("stdout", "") for child in children),
        "stderr": "\n".join(child.get("stderr", "") for child in children),
        "duration_ms": max(0, ended_at_ms - started_at_ms),
    }


def command_brief(command: dict[str, Any]) -> dict[str, Any]:
    return {
        "name": command.get("name"),
        "exit_code": command.get("exit_code"),
        "stdout": compact(command.get("stdout", "")),
        "stderr": compact(command.get("stderr", "")),
        "duration_ms": command.get("duration_ms"),
    }


def parse_adb_devices(output: str) -> list[str]:
    serials: list[str] = []
    for raw in output.splitlines():
        line = raw.strip()
        if not line or line.startswith("List of devices"):
            continue
        parts = line.split()
        if len(parts) >= 2 and parts[1] == "device":
            serials.append(parts[0])
    return serials


def parse_mdns_endpoints(output: str) -> list[tuple[str, str, int]]:
    endpoints: list[tuple[str, str, int]] = []
    for raw in output.splitlines():
        line = raw.strip()
        if "_adb-tls-connect._tcp" not in line:
            continue
        parts = line.split()
        if len(parts) < 3 or ":" not in parts[-1]:
            continue
        host, port_text = parts[-1].rsplit(":", 1)
        try:
            port = int(port_text)
        except ValueError:
            continue
        endpoints.append((parts[0], host, port))
    return endpoints


def adb_get_state(adb: str, serial: str) -> dict[str, Any]:
    return run_command([adb, "-s", serial, "get-state"], cwd=REPO_ROOT)


def is_network_serial(serial: str) -> bool:
    host, port = split_network_serial(serial)
    return bool(host) and port > 0


def split_network_serial(serial: str) -> tuple[str, int]:
    if ":" not in serial:
        return serial, 0
    host, port_text = serial.rsplit(":", 1)
    try:
        return host, int(port_text)
    except ValueError:
        return host, 0


def is_port_open(host: str, port: int, timeout_seconds: float) -> bool:
    if not host or port <= 0:
        return False
    try:
        with socket.create_connection((host, port), timeout=max(0.1, timeout_seconds)):
            return True
    except OSError:
        return False


def adb_connect_failed(stdout: str, stderr: str) -> bool:
    text = f"{stdout}\n{stderr}".lower()
    return any(
        token in text
        for token in (
            "failed to connect",
            "connection refused",
            "unable to connect",
            "cannot connect",
        )
    )


def read_json_object(path: Path) -> dict[str, Any]:
    try:
        value = json.loads(path.read_text())
    except (OSError, json.JSONDecodeError):
        return {}
    return value if isinstance(value, dict) else {}


def file_sha256(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as handle:
        for chunk in iter(lambda: handle.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def parse_json_text(text: str) -> dict[str, Any]:
    try:
        value = json.loads(text)
    except json.JSONDecodeError:
        return {}
    return value if isinstance(value, dict) else {}


def dict_value(value: Any) -> dict[str, Any]:
    return value if isinstance(value, dict) else {}


def list_value(value: Any) -> list[Any]:
    return value if isinstance(value, list) else []


def string_list(value: Any) -> list[str]:
    return [str(item) for item in list_value(value) if str(item).strip()]


def clean_string(value: Any) -> str | None:
    if value is None:
        return None
    text = str(value).strip()
    return text or None


def positive_int(value: Any) -> int:
    try:
        number = int(value)
    except (TypeError, ValueError):
        return 0
    return number if number > 0 else 0


def positive_number(value: Any) -> float:
    try:
        number = float(value)
    except (TypeError, ValueError):
        return 0.0
    return number if number > 0 else 0.0


def compact(text: str, limit: int = 2000) -> str:
    cleaned = text.strip()
    if len(cleaned) <= limit:
        return cleaned
    return cleaned[-limit:]


def epoch_ms() -> int:
    return int(time.time() * 1000)


if __name__ == "__main__":
    raise SystemExit(main(sys.argv[1:]))
