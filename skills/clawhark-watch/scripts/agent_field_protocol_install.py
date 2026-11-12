#!/usr/bin/env python3
"""Plan or execute the Agent field-protocol install commands."""

from __future__ import annotations

import argparse
import json
import subprocess
import sys
import time
from pathlib import Path
from typing import Any


SCRIPT_DIR = Path(__file__).resolve().parent
REPO_ROOT = SCRIPT_DIR.parents[2]
if str(SCRIPT_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPT_DIR))

import agent_field_protocol  # noqa: E402


APP_APK = Path("app/build/outputs/apk/debug/app-debug.apk")
WATCHFACE_APK = Path("watchface/build/outputs/apk/debug/watchface-debug.apk")
SAMSUNG_AAR = Path("app/libs/samsung-health-sensor-api.aar")
CORE_RUNTIME_PERMISSIONS = [
    "android.permission.RECORD_AUDIO",
    "android.permission.POST_NOTIFICATIONS",
    "android.permission.BODY_SENSORS",
    "android.permission.BODY_SENSORS_BACKGROUND",
    "android.permission.ACTIVITY_RECOGNITION",
    "android.permission.health.READ_HEART_RATE",
    "android.permission.health.READ_HEALTH_DATA_IN_BACKGROUND",
]
SAMSUNG_RUNTIME_PERMISSIONS = [
    "com.samsung.android.hardware.sensormanager.permission.READ_ADDITIONAL_HEALTH_DATA",
]
TAIL_CHARS = 4_000
ADB_CONNECT_TIMEOUT_SECONDS = 35
ADB_STATE_TIMEOUT_SECONDS = 12
ROTATION_LOCK_TIMEOUT_SECONDS = 8


def main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--field-protocol", type=Path, required=True, help="field protocol directory or field_protocol.json")
    parser.add_argument("--repo-root", type=Path, default=REPO_ROOT)
    parser.add_argument("--adb", default="adb")
    parser.add_argument("--pixel-serial", default=None, help="ADB serial for the Pixel Watch target")
    parser.add_argument("--watch5-serial", default=None, help="ADB serial for the Galaxy Watch5 Pro target")
    parser.add_argument(
        "--device",
        action="append",
        choices=("pixel", "watch5"),
        help="Limit the plan to one device family. Defaults to both.",
    )
    parser.add_argument("--execute", action="store_true", help="Run the planned commands. Default is dry-run only.")
    parser.add_argument("--timeout-seconds", type=int, default=900)
    parser.add_argument("--output", type=Path, help="Write the runner evidence JSON.")
    parser.add_argument("--format", choices=("json", "markdown"), default="json")
    parser.add_argument("--strict", action="store_true")
    args = parser.parse_args(argv)

    result = run_install_plan(
        field_protocol=args.field_protocol,
        repo_root=args.repo_root.resolve(),
        adb=args.adb,
        pixel_serial=args.pixel_serial,
        watch5_serial=args.watch5_serial,
        devices=args.device or ["pixel", "watch5"],
        execute=args.execute,
        timeout_seconds=args.timeout_seconds,
    )
    if args.output:
        args.output.parent.mkdir(parents=True, exist_ok=True)
        args.output.write_text(json.dumps(result, indent=2, sort_keys=True) + "\n")
    if args.format == "markdown":
        print(render_markdown(result))
    else:
        print(json.dumps(result, indent=2, sort_keys=True))
    return 1 if args.strict and not result["valid"] else 0


def run_install_plan(
    *,
    field_protocol: Path,
    repo_root: Path,
    adb: str,
    pixel_serial: str | None,
    watch5_serial: str | None,
    devices: list[str],
    execute: bool,
    timeout_seconds: int,
) -> dict[str, Any]:
    protocol_path = agent_field_protocol.protocol_json_path(field_protocol)
    protocol = json.loads(protocol_path.read_text())
    protocol_base = field_protocol if field_protocol.is_dir() else protocol_path.parent
    protocol_validation = agent_field_protocol.validate_protocol(
        protocol,
        protocol_base,
        require_payload_files=True,
    )
    selected_devices = sorted(set(devices), key=lambda item: ["pixel", "watch5"].index(item))
    serials = {
        "pixel": clean_serial(pixel_serial),
        "watch5": clean_serial(watch5_serial),
    }
    artifact_checks = local_artifact_checks(repo_root, selected_devices)
    missing_serials = [
        device for device in selected_devices
        if serials.get(device) is None
    ]
    commands = planned_commands(
        repo_root=repo_root,
        adb=adb,
        devices=selected_devices,
        serials=serials,
    )
    ready_to_execute = (
        bool(protocol_validation.get("valid"))
        and not missing_serials
        and all(check["ok"] for check in artifact_checks if check["required"])
    )
    if execute and ready_to_execute:
        command_results = execute_commands(commands, repo_root, timeout_seconds)
    else:
        command_results = [
            {
                **command,
                "status": "planned" if ready_to_execute else "blocked",
                "exit_code": None,
                "duration_ms": 0,
                "stdout_tail": "",
                "stderr_tail": "",
                "timed_out": False,
            }
            for command in commands
        ]
    required_failures = [
        command for command in command_results
        if command["required"] and command["status"] not in {"pass", "planned"}
    ]
    failed_devices = sorted({command["device"] for command in required_failures})
    valid = ready_to_execute and (
        not execute or not required_failures
    )
    return {
        "schema_version": 1,
        "role": "agent_field_protocol_install_runner",
        "decision_authority": "Agent",
        "watch_role": "executor_only",
        "mode": "execute" if execute else "dry_run",
        "valid": valid,
        "ready_to_execute": ready_to_execute,
        "executed": execute and ready_to_execute,
        "protocol_path": str(protocol_path),
        "protocol_validation": protocol_validation,
        "selected_devices": selected_devices,
        "serials": serials,
        "missing_serials": missing_serials,
        "artifact_checks": artifact_checks,
        "commands": command_results,
        "command_count": len(command_results),
        "required_command_count": sum(1 for command in command_results if command["required"]),
        "failed_required_commands": [command["name"] for command in required_failures],
        "failed_devices": failed_devices,
        "hard_rules": [
            "Dry-run by default; installs run only with --execute.",
            "Do not stop or duty-cycle the microphone.",
            "Lock system rotation to user rotation 0 before final watchface proof.",
            "Watch5 install must go through watch5_pro_predeploy.sh --install --require-hrv-runtime.",
            "Final completion still requires fresh post-install exports and final install evidence.",
        ],
    }


def local_artifact_checks(repo_root: Path, devices: list[str]) -> list[dict[str, Any]]:
    checks = [
        artifact_check(repo_root, APP_APK, required=True),
        artifact_check(repo_root, WATCHFACE_APK, required=True),
    ]
    if "watch5" in devices:
        checks.append(artifact_check(repo_root, SAMSUNG_AAR, required=True))
    return checks


def artifact_check(repo_root: Path, relative_path: Path, required: bool) -> dict[str, Any]:
    path = repo_root / relative_path
    return {
        "path": str(relative_path),
        "absolute_path": str(path),
        "required": required,
        "ok": path.is_file(),
        "size_bytes": path.stat().st_size if path.is_file() else 0,
    }


def planned_commands(
    *,
    repo_root: Path,
    adb: str,
    devices: list[str],
    serials: dict[str, str | None],
) -> list[dict[str, Any]]:
    commands: list[dict[str, Any]] = []
    if "pixel" in devices:
        pixel = serials.get("pixel") or "$PIXEL_SERIAL"
        commands += adb_preflight_commands(adb, "pixel", pixel)
        commands += rotation_lock_commands(adb, "pixel", pixel)
        commands += [
            command("pixel_app_install", "pixel", [adb, "-s", pixel, "install", "-r", str(APP_APK)]),
            command("pixel_watchface_install", "pixel", [adb, "-s", pixel, "install", "-r", str(WATCHFACE_APK)]),
        ]
        for permission in CORE_RUNTIME_PERMISSIONS:
            commands.append(
                command(
                    f"pixel_grant_{permission.split('.')[-1]}",
                    "pixel",
                    [adb, "-s", pixel, "shell", "pm", "grant", "ai.etti.clawhark", permission],
                    required=False,
                    allow_failure=True,
                )
            )
        commands.append(
            command(
                "pixel_start_main_activity",
                "pixel",
                [adb, "-s", pixel, "shell", "am", "start", "-n", "ai.etti.clawhark/.MainActivity"],
            )
        )
    if "watch5" in devices:
        watch5 = serials.get("watch5") or "$WATCH5_SERIAL"
        commands += adb_preflight_commands(adb, "watch5", watch5)
        commands += rotation_lock_commands(adb, "watch5", watch5)
        commands.append(
            command(
                "watch5_predeploy_install",
                "watch5",
                [
                    str(repo_root / "skills/clawhark-watch/scripts/watch5_pro_predeploy.sh"),
                    "--serial",
                    watch5,
                    "--install",
                    "--require-hrv-runtime",
                ],
            )
        )
        for permission in SAMSUNG_RUNTIME_PERMISSIONS:
            commands.append(
                command(
                    f"watch5_grant_{permission.split('.')[-1]}",
                    "watch5",
                    [adb, "-s", watch5, "shell", "pm", "grant", "ai.etti.clawhark", permission],
                    required=False,
                    allow_failure=True,
                )
            )
    return commands


def rotation_lock_commands(adb: str, device: str, serial: str) -> list[dict[str, Any]]:
    return [
        command(
            f"{device}_disable_auto_rotation",
            device,
            [adb, "-s", serial, "shell", "settings", "put", "system", "accelerometer_rotation", "0"],
            timeout_seconds=ROTATION_LOCK_TIMEOUT_SECONDS,
        ),
        command(
            f"{device}_set_user_rotation_0",
            device,
            [adb, "-s", serial, "shell", "settings", "put", "system", "user_rotation", "0"],
            timeout_seconds=ROTATION_LOCK_TIMEOUT_SECONDS,
        ),
        command(
            f"{device}_lock_user_rotation_0",
            device,
            [adb, "-s", serial, "shell", "cmd", "window", "user-rotation", "lock", "0"],
            timeout_seconds=ROTATION_LOCK_TIMEOUT_SECONDS,
        ),
        command(
            f"{device}_verify_auto_rotation_disabled",
            device,
            [adb, "-s", serial, "shell", "settings", "get", "system", "accelerometer_rotation"],
            timeout_seconds=ROTATION_LOCK_TIMEOUT_SECONDS,
            expected_stdout_equals="0",
        ),
        command(
            f"{device}_verify_user_rotation_0",
            device,
            [adb, "-s", serial, "shell", "settings", "get", "system", "user_rotation"],
            timeout_seconds=ROTATION_LOCK_TIMEOUT_SECONDS,
            expected_stdout_equals="0",
        ),
        command(
            f"{device}_verify_user_rotation_locked",
            device,
            [adb, "-s", serial, "shell", "cmd", "window", "user-rotation"],
            timeout_seconds=ROTATION_LOCK_TIMEOUT_SECONDS,
            expected_stdout_contains="lock 0",
        ),
    ]


def adb_preflight_commands(adb: str, device: str, serial: str) -> list[dict[str, Any]]:
    commands = []
    if is_network_serial(serial):
        commands.append(
            command(
                f"{device}_adb_connect",
                device,
                [adb, "connect", serial],
                timeout_seconds=ADB_CONNECT_TIMEOUT_SECONDS,
            )
        )
    commands.append(
        command(
            f"{device}_adb_get_state",
            device,
            [adb, "-s", serial, "get-state"],
            timeout_seconds=ADB_STATE_TIMEOUT_SECONDS,
        )
    )
    return commands


def is_network_serial(serial: str) -> bool:
    host, sep, port = serial.rpartition(":")
    return bool(sep and host and port.isdigit())


def command(
    name: str,
    device: str,
    argv: list[str],
    *,
    required: bool = True,
    allow_failure: bool = False,
    timeout_seconds: int | None = None,
    expected_stdout_equals: str | None = None,
    expected_stdout_contains: str | None = None,
) -> dict[str, Any]:
    result = {
        "name": name,
        "device": device,
        "argv": argv,
        "required": required,
        "allow_failure": allow_failure,
    }
    if timeout_seconds is not None:
        result["timeout_seconds"] = timeout_seconds
    if expected_stdout_equals is not None:
        result["expected_stdout_equals"] = expected_stdout_equals
    if expected_stdout_contains is not None:
        result["expected_stdout_contains"] = expected_stdout_contains
    return result


def execute_commands(commands: list[dict[str, Any]], repo_root: Path, timeout_seconds: int) -> list[dict[str, Any]]:
    results = []
    failed_devices = set()
    for item in commands:
        if item["device"] in failed_devices:
            results.append(
                {
                    **item,
                    "status": "skipped",
                    "exit_code": None,
                    "duration_ms": 0,
                    "stdout_tail": "",
                    "stderr_tail": "",
                    "timed_out": False,
                    "skipped_reason": "device_required_command_failed",
                }
            )
            continue
        started = epoch_ms()
        command_timeout_seconds = int(item.get("timeout_seconds") or timeout_seconds)
        try:
            completed = subprocess.run(
                item["argv"],
                cwd=repo_root,
                text=True,
                stdout=subprocess.PIPE,
                stderr=subprocess.PIPE,
                timeout=command_timeout_seconds,
            )
            status = completed_command_status(item, completed)
            result = {
                **item,
                "status": status,
                "exit_code": completed.returncode,
                "duration_ms": epoch_ms() - started,
                "stdout_tail": completed.stdout[-TAIL_CHARS:],
                "stderr_tail": completed.stderr[-TAIL_CHARS:],
                "timed_out": False,
            }
        except subprocess.TimeoutExpired as exc:
            result = {
                **item,
                "status": "fail",
                "exit_code": None,
                "duration_ms": epoch_ms() - started,
                "stdout_tail": tail(exc.stdout),
                "stderr_tail": tail(exc.stderr),
                "timed_out": True,
            }
        results.append(result)
        if result["status"] == "fail" and item["required"]:
            failed_devices.add(item["device"])
    return results


def completed_command_status(item: dict[str, Any], completed: subprocess.CompletedProcess[str]) -> str:
    if adb_connect_reported_failure(item, completed.stdout, completed.stderr):
        return "pass" if item["allow_failure"] else "fail"
    if completed.returncode != 0:
        return "pass" if item["allow_failure"] else "fail"
    if not expected_stdout_matches(item, completed.stdout):
        return "pass" if item["allow_failure"] else "fail"
    return "pass"


def expected_stdout_matches(item: dict[str, Any], stdout: str) -> bool:
    expected_equals = item.get("expected_stdout_equals")
    if expected_equals is not None and stdout.strip() != str(expected_equals):
        return False
    expected_contains = item.get("expected_stdout_contains")
    if expected_contains is not None and str(expected_contains) not in stdout:
        return False
    return True


def adb_connect_reported_failure(item: dict[str, Any], stdout: str, stderr: str) -> bool:
    argv = item.get("argv") or []
    if len(argv) < 3 or argv[1] != "connect":
        return False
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


def render_markdown(result: dict[str, Any]) -> str:
    lines = [
        "# Agent Field Protocol Install Runner",
        "",
        f"Mode: {result.get('mode')}",
        f"Valid: {'yes' if result.get('valid') else 'no'}",
        f"Ready to execute: {'yes' if result.get('ready_to_execute') else 'no'}",
        f"Selected devices: {', '.join(result.get('selected_devices', []))}",
        "",
        "## Commands",
        "",
    ]
    for command_result in result.get("commands", []):
        if not isinstance(command_result, dict):
            continue
        argv = " ".join(command_result.get("argv", []))
        lines.append(
            f"- {command_result.get('name')} [{command_result.get('status')}]: `{argv}`"
        )
    if result.get("missing_serials"):
        lines += ["", "## Missing Serials", ""]
        lines.extend(f"- {item}" for item in result["missing_serials"])
    return "\n".join(lines)


def clean_serial(value: str | None) -> str | None:
    if value is None:
        return None
    value = value.strip()
    return value or None


def tail(value: str | bytes | None) -> str:
    if value is None:
        return ""
    if isinstance(value, bytes):
        value = value.decode("utf-8", errors="replace")
    return value[-TAIL_CHARS:]


def epoch_ms() -> int:
    return int(time.time() * 1000)


if __name__ == "__main__":
    raise SystemExit(main(sys.argv[1:]))
