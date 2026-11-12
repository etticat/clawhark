#!/usr/bin/env python3
"""Collect an analyzer-friendly ClawHark evidence bundle over ADB."""

from __future__ import annotations

import argparse
import hashlib
import json
import shlex
import subprocess
import sys
import time
from pathlib import Path
from typing import Any


SCRIPT_DIR = Path(__file__).resolve().parent
REPO_ROOT = SCRIPT_DIR.parents[2]
PACKAGE = "ai.etti.clawhark"
WATCHFACE_PACKAGE = "ai.etti.clawhark.face"
STATUS_FILES = (
    "clawhark_status.json",
    "health_latest.json",
    "stress_latest.json",
    "agent_face.json",
    "agent_face.drive_marker.json",
    "agent_face.rejection.json",
    "agent_face_background.meta.json",
)
BINARY_STATUS_FILES = (
    "agent_face_background",
)
LOG_FILES = (
    "clawhark.log",
    "clawhark.old.log",
)
RUNTIME_DUMPS = (
    (f"pm-path-{PACKAGE}.txt", f"pm path {PACKAGE}"),
    (f"pm-path-{WATCHFACE_PACKAGE}.txt", f"pm path {WATCHFACE_PACKAGE}"),
    ("dumpsys-battery.txt", "dumpsys battery"),
    ("dumpsys-audio.txt", "dumpsys audio"),
    ("dumpsys-wallpaper.txt", "dumpsys wallpaper"),
    (f"package-{PACKAGE}.txt", f"dumpsys package {PACKAGE}"),
    (f"package-{WATCHFACE_PACKAGE}.txt", f"dumpsys package {WATCHFACE_PACKAGE}"),
    ("settings-rotation.txt", "settings get system accelerometer_rotation; settings get system user_rotation"),
    ("cmd-window-user-rotation.txt", "cmd window user-rotation"),
    ("dumpsys-window-displays.txt", "dumpsys window displays"),
)


def main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--serial", required=True, help="ADB serial or IP:port")
    parser.add_argument("--adb", default="adb", help="ADB executable")
    parser.add_argument("--output-dir", required=True, help="Directory to write the bundle")
    parser.add_argument("--analyze", action="store_true", help="Run analyze_war_logs.py and write summary.json")
    parser.add_argument(
        "--tap-watchface",
        action="store_true",
        help="Wake the watch, tap the face center, and collect the resumed activity proof.",
    )
    parser.add_argument("--strict", action="store_true", help="Exit non-zero when core bundle proof is missing")
    args = parser.parse_args(argv)

    output_dir = Path(args.output_dir)
    output_dir.mkdir(parents=True, exist_ok=True)
    manifest = collect_bundle(args.adb, args.serial, output_dir, tap_watchface=args.tap_watchface)
    if args.analyze:
        manifest["analysis"] = run_analyzer(output_dir)
    validation = validate_manifest(manifest)
    manifest["validation"] = validation
    write_json(output_dir / "adb_bundle_manifest.json", manifest)
    print(json.dumps(manifest, indent=2, sort_keys=True))
    return 1 if args.strict and not validation["valid"] else 0


def collect_bundle(adb: str, serial: str, output_dir: Path, *, tap_watchface: bool) -> dict[str, Any]:
    manifest: dict[str, Any] = {
        "role": "clawhark_adb_bundle",
        "schema_version": 1,
        "serial": serial,
        "package": PACKAGE,
        "watchface_package": WATCHFACE_PACKAGE,
        "collected_at_ms": int(time.time() * 1000),
        "tap_watchface_requested": tap_watchface,
        "tap_watchface_collected": False,
        "health_jsonl_files": [],
        "synthetic_jsonl_files": [],
        "status_files": [],
        "binary_status_files": [],
        "log_files": [],
        "runtime_dumps": [],
        "collection_errors": [],
        "collection_warnings": [],
    }
    collect_health_jsonl(adb, serial, output_dir, manifest)
    for name in STATUS_FILES:
        collect_run_as_file(
            adb=adb,
            serial=serial,
            device_path=f"files/status/{name}",
            output_path=output_dir / "status" / name,
            manifest_key="status_files",
            manifest=manifest,
            optional=True,
        )
    for name in BINARY_STATUS_FILES:
        collect_run_as_file(
            adb=adb,
            serial=serial,
            device_path=f"files/status/{name}",
            output_path=output_dir / "status" / name,
            manifest_key="binary_status_files",
            manifest=manifest,
            optional=True,
        )
    synthesize_status_snapshot(output_dir, manifest)
    for name in LOG_FILES:
        collect_run_as_file(
            adb=adb,
            serial=serial,
            device_path=f"files/logs/{name}",
            output_path=output_dir / "logs" / name,
            manifest_key="log_files",
            manifest=manifest,
            optional=True,
        )
    for output_name, command in RUNTIME_DUMPS:
        collect_shell_command(
            adb=adb,
            serial=serial,
            command=command,
            output_path=output_dir / output_name,
            manifest=manifest,
            optional=True,
        )
    collect_exec_out(
        adb=adb,
        serial=serial,
        args=("screencap", "-p"),
        output_path=output_dir / "screencap.png",
        manifest=manifest,
        optional=True,
    )
    if tap_watchface:
        collect_watchface_tap(adb, serial, output_dir, manifest)
    return manifest


def collect_watchface_tap(adb: str, serial: str, output_dir: Path, manifest: dict[str, Any]) -> None:
    adb_shell(adb, serial, "input keyevent KEYCODE_WAKEUP")
    wm_size = adb_shell(adb, serial, "wm size")
    output_dir.mkdir(parents=True, exist_ok=True)
    wm_size_path = output_dir / "wm-size.txt"
    wm_size_path.write_bytes(wm_size.stdout)
    manifest["runtime_dumps"].append(
        {
            "command": "wm size",
            "bundle_path": wm_size_path.name,
            "bytes": wm_size_path.stat().st_size,
            "sha256": file_sha256(wm_size_path),
        }
    )
    width, height = parse_wm_size(clean_text(wm_size.stdout))
    adb_shell(adb, serial, f"input tap {width // 2} {height // 2}")
    time.sleep(1.5)
    collect_shell_command(
        adb=adb,
        serial=serial,
        command="dumpsys activity activities",
        output_path=output_dir / "watchface-tap-activity.txt",
        manifest=manifest,
        optional=False,
    )
    manifest["tap_watchface_collected"] = (output_dir / "watchface-tap-activity.txt").is_file()


def synthesize_status_snapshot(output_dir: Path, manifest: dict[str, Any]) -> None:
    status_path = output_dir / "status" / "clawhark_status.json"
    latest_path = output_dir / "status" / "health_latest.json"
    if not status_path.is_file():
        return
    status = read_json_object(status_path)
    if not status:
        manifest["collection_warnings"].append("clawhark_status_unreadable_for_synthetic_snapshot")
        return
    latest = read_json_object(latest_path)
    row: dict[str, Any] = {}
    if latest:
        row.update(latest)
    row.update(status)
    row["type"] = "health_snapshot"
    row["reason"] = "adb_bundle_status_snapshot"
    row["adb_bundle_status_snapshot"] = True
    row["timestamp_ms"] = positive_int(row.get("timestamp_ms")) or int(manifest["collected_at_ms"])
    output_path = output_dir / "drive-health" / "adb_status_snapshot.jsonl"
    output_path.parent.mkdir(parents=True, exist_ok=True)
    output_path.write_text(json.dumps(row, sort_keys=True) + "\n")
    manifest["synthetic_jsonl_files"].append(
        {
            "source": "status/clawhark_status.json",
            "merged_source": "status/health_latest.json" if latest else None,
            "bundle_path": str(output_path.relative_to(output_dir)),
            "bytes": output_path.stat().st_size,
            "sha256": file_sha256(output_path),
        }
    )
    if not manifest.get("health_jsonl_files"):
        manifest["collection_warnings"].append("pending_health_jsonl_missing_used_status_snapshot")


def collect_health_jsonl(adb: str, serial: str, output_dir: Path, manifest: dict[str, Any]) -> None:
    result = adb_shell(
        adb,
        serial,
        "run-as "
        + PACKAGE
        + " find files/health/pending -maxdepth 1 -type f -name '*.jsonl'",
    )
    if result.returncode != 0:
        manifest["collection_errors"].append(
            {
                "kind": "health_jsonl_list_failed",
                "stderr": clean_text(result.stderr),
            }
        )
        return
    paths = sorted(
        line.strip()
        for line in result.stdout.decode("utf-8", errors="replace").splitlines()
        if line.strip().endswith(".jsonl")
    )
    for device_path in paths:
        output_path = output_dir / "drive-health" / Path(device_path).name
        collect_run_as_file(
            adb=adb,
            serial=serial,
            device_path=device_path,
            output_path=output_path,
            manifest_key="health_jsonl_files",
            manifest=manifest,
            optional=False,
        )


def collect_run_as_file(
    adb: str,
    serial: str,
    device_path: str,
    output_path: Path,
    manifest_key: str,
    manifest: dict[str, Any],
    optional: bool,
) -> None:
    result = adb_shell(adb, serial, f"run-as {PACKAGE} cat {shlex.quote(device_path)}")
    if result.returncode != 0:
        if not optional:
            manifest["collection_errors"].append(
                {
                    "kind": "file_pull_failed",
                    "path": device_path,
                    "stderr": clean_text(result.stderr),
                }
            )
        return
    output_path.parent.mkdir(parents=True, exist_ok=True)
    output_path.write_bytes(result.stdout)
    manifest[manifest_key].append(
        {
            "device_path": device_path,
            "bundle_path": str(output_path.relative_to(output_path.parents[1])),
            "bytes": output_path.stat().st_size,
            "sha256": file_sha256(output_path),
        }
    )


def collect_shell_command(
    adb: str,
    serial: str,
    command: str,
    output_path: Path,
    manifest: dict[str, Any],
    optional: bool,
) -> None:
    result = adb_shell(adb, serial, command)
    if result.returncode != 0:
        if not optional:
            manifest["collection_errors"].append(
                {
                    "kind": "shell_command_failed",
                    "command": command,
                    "stderr": clean_text(result.stderr),
                }
            )
        return
    output_path.parent.mkdir(parents=True, exist_ok=True)
    output_path.write_bytes(result.stdout)
    manifest["runtime_dumps"].append(
        {
            "command": command,
            "bundle_path": output_path.name,
            "bytes": output_path.stat().st_size,
            "sha256": file_sha256(output_path),
        }
    )


def run_analyzer(output_dir: Path) -> dict[str, Any]:
    summary_path = output_dir / "summary.json"
    script = SCRIPT_DIR / "analyze_war_logs.py"
    result = subprocess.run(
        [sys.executable, str(script), str(output_dir), "--json"],
        cwd=REPO_ROOT,
        stdout=subprocess.PIPE,
        stderr=subprocess.PIPE,
        check=False,
    )
    if result.returncode == 0:
        summary_path.write_bytes(result.stdout)
    else:
        summary_path.write_text(
            json.dumps(
                {
                    "error": "analyze_war_logs_failed",
                    "stderr": clean_text(result.stderr),
                    "stdout": clean_text(result.stdout),
                },
                indent=2,
                sort_keys=True,
            )
        )
    result_payload = {
        "summary_path": str(summary_path.relative_to(output_dir)),
        "exit_code": result.returncode,
    }
    if summary_path.is_file():
        result_payload["summary_bytes"] = summary_path.stat().st_size
        result_payload["summary_sha256"] = file_sha256(summary_path)
    return result_payload


def validate_manifest(manifest: dict[str, Any]) -> dict[str, Any]:
    failures: list[str] = []
    if not manifest.get("health_jsonl_files") and not manifest.get("synthetic_jsonl_files"):
        failures.append("analyzer_health_jsonl_missing")
    status_names = {
        Path(item.get("bundle_path", "")).name
        for item in manifest.get("status_files", [])
        if isinstance(item, dict)
    }
    if "clawhark_status.json" not in status_names:
        failures.append("clawhark_status_missing")
    if "health_latest.json" not in status_names:
        failures.append("health_latest_missing")
    dump_names = {
        Path(item.get("bundle_path", "")).name
        for item in manifest.get("runtime_dumps", [])
        if isinstance(item, dict)
    }
    for required in (
        "dumpsys-audio.txt",
        "dumpsys-battery.txt",
        f"pm-path-{PACKAGE}.txt",
        f"pm-path-{WATCHFACE_PACKAGE}.txt",
        f"package-{PACKAGE}.txt",
        f"package-{WATCHFACE_PACKAGE}.txt",
        "dumpsys-wallpaper.txt",
        "settings-rotation.txt",
        "cmd-window-user-rotation.txt",
        "dumpsys-window-displays.txt",
    ):
        if required not in dump_names:
            failures.append(f"{required}_missing")
    if manifest.get("tap_watchface_requested") and not manifest.get("tap_watchface_collected"):
        failures.append("watchface_tap_activity_missing")
    for collection in (
        "health_jsonl_files",
        "synthetic_jsonl_files",
        "status_files",
        "binary_status_files",
        "log_files",
        "runtime_dumps",
    ):
        for item in manifest.get(collection, []):
            if not isinstance(item, dict):
                failures.append(f"{collection}_entry_malformed")
                continue
            bundle_path = item.get("bundle_path")
            if not isinstance(bundle_path, str) or not bundle_path:
                failures.append(f"{collection}_bundle_path_missing")
            if not isinstance(item.get("sha256"), str) or len(item.get("sha256", "")) != 64:
                failures.append(f"{collection}_sha256_missing:{bundle_path or 'unknown'}")
    return {
        "valid": not failures,
        "failures": failures,
    }


def read_json_object(path: Path) -> dict[str, Any]:
    try:
        value = json.loads(path.read_text())
    except (OSError, json.JSONDecodeError):
        return {}
    return value if isinstance(value, dict) else {}


def positive_int(value: Any) -> int | None:
    if isinstance(value, bool):
        return None
    if isinstance(value, int) and value > 0:
        return value
    if isinstance(value, float) and value.is_integer() and value > 0:
        return int(value)
    if isinstance(value, str):
        try:
            parsed = int(value.strip())
        except ValueError:
            return None
        return parsed if parsed > 0 else None
    return None


def adb_shell(adb: str, serial: str, command: str) -> subprocess.CompletedProcess[bytes]:
    return subprocess.run(
        [adb, "-s", serial, "shell", command],
        stdout=subprocess.PIPE,
        stderr=subprocess.PIPE,
        check=False,
    )


def collect_exec_out(
    adb: str,
    serial: str,
    args: tuple[str, ...],
    output_path: Path,
    manifest: dict[str, Any],
    optional: bool,
) -> None:
    result = subprocess.run(
        [adb, "-s", serial, "exec-out", *args],
        stdout=subprocess.PIPE,
        stderr=subprocess.PIPE,
        check=False,
    )
    if result.returncode != 0:
        if not optional:
            manifest["collection_errors"].append(
                {
                    "kind": "exec_out_failed",
                    "command": " ".join(args),
                    "stderr": clean_text(result.stderr),
                }
            )
        return
    output_path.parent.mkdir(parents=True, exist_ok=True)
    output_path.write_bytes(result.stdout)
    manifest["runtime_dumps"].append(
        {
            "command": "exec-out " + " ".join(args),
            "bundle_path": output_path.name,
            "bytes": output_path.stat().st_size,
            "sha256": file_sha256(output_path),
        }
    )


def parse_wm_size(output: str) -> tuple[int, int]:
    for token in output.replace("\n", " ").split():
        if "x" not in token:
            continue
        left, right = token.split("x", 1)
        if left.isdigit() and right.isdigit():
            return int(left), int(right)
    return 450, 450


def clean_text(value: bytes) -> str:
    return value.decode("utf-8", errors="replace").strip()


def write_json(path: Path, payload: dict[str, Any]) -> None:
    path.write_text(json.dumps(payload, indent=2, sort_keys=True) + "\n")


def file_sha256(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as handle:
        for chunk in iter(lambda: handle.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


if __name__ == "__main__":
    raise SystemExit(main(sys.argv[1:]))
