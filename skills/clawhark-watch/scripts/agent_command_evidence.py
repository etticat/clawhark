#!/usr/bin/env python3
"""Run or validate command evidence for the Agent completion audit."""

from __future__ import annotations

import argparse
import hashlib
import json
import subprocess
import sys
import time
from pathlib import Path
from typing import Any


SCRIPT_DIR = Path(__file__).resolve().parent
REPO_ROOT = SCRIPT_DIR.parents[2]
TAIL_CHARS = 12_000
REQUIRED_FINAL_GATE = {
    "py_compile": ["py_compile", "compileall"],
    "shell_syntax": ["bash -n", "shell_syntax"],
    "testDebugUnitTest": ["testDebugUnitTest"],
    "assembleDebug": ["assembleDebug"],
    "git diff --check": ["git diff --check", "git_diff_check"],
}
FINAL_LOCAL_GATE_PYTHON_SCRIPTS = [
    "skills/clawhark-watch/scripts/analyze_war_logs.py",
    "skills/clawhark-watch/scripts/agent_face_payload.py",
    "skills/clawhark-watch/scripts/agent_acceptance_run.py",
    "skills/clawhark-watch/scripts/agent_acceptance_verify.py",
    "skills/clawhark-watch/scripts/agent_adb_bundle.py",
    "skills/clawhark-watch/scripts/agent_battery_simulation.py",
    "skills/clawhark-watch/scripts/agent_command_evidence.py",
    "skills/clawhark-watch/scripts/agent_completion_audit.py",
    "skills/clawhark-watch/scripts/agent_export_pipeline.py",
    "skills/clawhark-watch/scripts/agent_feedback_packet.py",
    "skills/clawhark-watch/scripts/agent_field_proof_contract.py",
    "skills/clawhark-watch/scripts/agent_field_protocol.py",
    "skills/clawhark-watch/scripts/agent_field_protocol_install.py",
    "skills/clawhark-watch/scripts/agent_final_install_evidence.py",
    "skills/clawhark-watch/scripts/agent_galaxy_live_test.py",
    "skills/clawhark-watch/scripts/agent_handoff.py",
    "skills/clawhark-watch/scripts/agent_intelligence_dashboard.py",
    "skills/clawhark-watch/scripts/agent_live_test_contract.py",
    "skills/clawhark-watch/scripts/agent_payload_contract.py",
    "skills/clawhark-watch/scripts/agent_watchface_trace.py",
    "skills/clawhark-watch/scripts/multi_watch_readiness.py",
]
FINAL_LOCAL_GATE_SHELL_SCRIPTS = [
    "scripts/pull.sh",
    "scripts/publish_staged_agent_face_to_watch_drive.sh",
    "skills/clawhark-watch/scripts/watch5_pro_predeploy.sh",
]


def main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--repo-root", type=Path, default=REPO_ROOT)
    parser.add_argument(
        "--preset",
        choices=("final-local-gate",),
        help="Run the standard local command gate required by agent_completion_audit.py.",
    )
    parser.add_argument(
        "--command",
        action="append",
        default=[],
        metavar="NAME=COMMAND",
        help="Additional command to execute through the shell; repeatable.",
    )
    parser.add_argument("--output", type=Path, help="Write evidence JSON to this path.")
    parser.add_argument("--validate", type=Path, help="Validate an existing command evidence JSON.")
    parser.add_argument(
        "--require-final-local-gate",
        action="store_true",
        help=(
            "Require py_compile, shell syntax, testDebugUnitTest, assembleDebug, "
            "and git diff --check evidence."
        ),
    )
    parser.add_argument("--timeout-seconds", type=int, default=1_800)
    parser.add_argument("--format", choices=("json", "markdown"), default="json")
    parser.add_argument("--strict", action="store_true", help="Exit non-zero when evidence is incomplete or failed.")
    args = parser.parse_args(argv)

    if args.validate:
        evidence = json.loads(args.validate.read_text())
    else:
        specs = []
        if args.preset == "final-local-gate":
            specs.extend(final_local_gate_specs())
        specs.extend(parse_command_spec(spec) for spec in args.command)
        if not specs:
            parser.error("--preset, --command, or --validate is required")
        evidence = run_commands(args.repo_root.resolve(), specs, args.timeout_seconds, args.preset)
        if args.output:
            evidence["output_path"] = str(args.output.resolve())
            args.output.parent.mkdir(parents=True, exist_ok=True)
            args.output.write_text(json.dumps(evidence, indent=2, sort_keys=True) + "\n")

    validation = validate_evidence(evidence, require_final_gate=args.require_final_local_gate or args.preset == "final-local-gate")
    result = {"evidence": evidence, "validation": validation}
    if args.format == "markdown":
        print(render_markdown(result))
    else:
        print(json.dumps(result, indent=2, sort_keys=True))
    return 1 if args.strict and not validation["valid"] else 0


def final_local_gate_specs() -> list[dict[str, Any]]:
    return [
        {
            "name": "py_compile agent scripts",
            "argv": ["python3", "-m", "py_compile", *FINAL_LOCAL_GATE_PYTHON_SCRIPTS],
        },
        {
            "name": "bash -n agent shell scripts",
            "argv": ["bash", "-n", *FINAL_LOCAL_GATE_SHELL_SCRIPTS],
        },
        {
            "name": "./gradlew testDebugUnitTest --console=plain",
            "argv": ["./gradlew", "testDebugUnitTest", "--console=plain"],
        },
        {
            "name": "./gradlew assembleDebug --console=plain",
            "argv": ["./gradlew", "assembleDebug", "--console=plain"],
        },
        {
            "name": "git diff --check",
            "argv": ["git", "diff", "--check"],
        },
    ]


def parse_command_spec(spec: str) -> dict[str, Any]:
    if "=" not in spec:
        raise SystemExit(f"--command must use NAME=COMMAND: {spec}")
    name, command = spec.split("=", 1)
    name = name.strip()
    command = command.strip()
    if not name or not command:
        raise SystemExit(f"--command must use nonblank NAME=COMMAND: {spec}")
    return {"name": name, "shell": command}


def run_commands(
    repo_root: Path,
    specs: list[dict[str, Any]],
    timeout_seconds: int,
    preset: str | None,
) -> dict[str, Any]:
    started_at_ms = epoch_ms()
    commands = [run_command(repo_root, spec, timeout_seconds) for spec in specs]
    ended_at_ms = epoch_ms()
    return {
        "schema_version": 1,
        "role": "clawhark_command_evidence",
        "preset": preset,
        "repo_root": str(repo_root),
        "repo_state": repo_state(repo_root),
        "started_at_ms": started_at_ms,
        "ended_at_ms": ended_at_ms,
        "duration_ms": max(0, ended_at_ms - started_at_ms),
        "all_passed": all(command["exit_code"] == 0 for command in commands),
        "commands": commands,
    }


def repo_state(repo_root: Path) -> dict[str, Any]:
    head = git_output(repo_root, "rev-parse", "HEAD")
    branch = git_output(repo_root, "branch", "--show-current")
    status = git_output(repo_root, "status", "--short")
    unstaged_diff = git_output(repo_root, "diff", "--binary")
    staged_diff = git_output(repo_root, "diff", "--cached", "--binary")
    untracked_output = git_output(repo_root, "ls-files", "--others", "--exclude-standard", "-z")
    status_lines = [line for line in status.get("stdout", "").splitlines() if line.strip()]
    staged = [line for line in status_lines if len(line) >= 1 and line[0] != " " and line[0] != "?"]
    unstaged = [line for line in status_lines if len(line) >= 2 and line[1] != " "]
    untracked_entries = [line for line in status_lines if line.startswith("??")]
    fingerprint = worktree_fingerprint(
        repo_root=repo_root,
        git_head=clean_output(head.get("stdout")),
        status_lines=status_lines,
        unstaged_diff=unstaged_diff.get("stdout", ""),
        staged_diff=staged_diff.get("stdout", ""),
        untracked_paths=parse_nul_paths(untracked_output.get("stdout", "")),
    )
    return {
        "git_head": clean_output(head.get("stdout")),
        "git_branch": clean_output(branch.get("stdout")),
        "git_available": head["exit_code"] == 0,
        "git_status_short": status_lines,
        "dirty": bool(status_lines),
        "staged_entries": staged,
        "unstaged_entries": unstaged,
        "untracked_entries": untracked_entries,
        "worktree_fingerprint": fingerprint["sha256"],
        "worktree_fingerprint_inputs": fingerprint["inputs"],
        "git_errors": [
            item["stderr"]
            for item in (head, branch, status, unstaged_diff, staged_diff, untracked_output)
            if item["exit_code"] != 0 and item.get("stderr")
        ],
    }


def worktree_fingerprint(
    *,
    repo_root: Path,
    git_head: str | None,
    status_lines: list[str],
    unstaged_diff: str,
    staged_diff: str,
    untracked_paths: list[str],
) -> dict[str, Any]:
    digest = hashlib.sha256()
    update_text(digest, "git_head", git_head or "")
    update_text(digest, "status", "\n".join(status_lines))
    update_text(digest, "unstaged_diff", unstaged_diff)
    update_text(digest, "staged_diff", staged_diff)
    untracked_files = []
    untracked_errors = []
    untracked_bytes = 0
    for raw_path in sorted(path for path in untracked_paths if path):
        path = Path(raw_path)
        candidate = repo_root / path
        update_text(digest, "untracked_path", raw_path)
        try:
            if candidate.is_symlink():
                target = candidate.readlink()
                update_text(digest, "untracked_type", "symlink")
                update_text(digest, "untracked_target", str(target))
                untracked_files.append(raw_path)
                continue
            if not candidate.is_file():
                update_text(digest, "untracked_type", "non_file")
                untracked_files.append(raw_path)
                continue
            data = candidate.read_bytes()
            untracked_bytes += len(data)
            update_text(digest, "untracked_type", "file")
            update_text(digest, "untracked_size", str(len(data)))
            digest.update(data)
            untracked_files.append(raw_path)
        except OSError as error:
            update_text(digest, "untracked_error", str(error))
            untracked_errors.append({"path": raw_path, "error": str(error)})
    return {
        "sha256": digest.hexdigest(),
        "inputs": {
            "status_line_count": len(status_lines),
            "unstaged_diff_bytes": len(unstaged_diff.encode()),
            "staged_diff_bytes": len(staged_diff.encode()),
            "untracked_file_count": len(untracked_files),
            "untracked_bytes": untracked_bytes,
            "untracked_errors": untracked_errors,
        },
    }


def update_text(digest: Any, label: str, value: str) -> None:
    digest.update(label.encode())
    digest.update(b"\0")
    digest.update(value.encode())
    digest.update(b"\0")


def parse_nul_paths(value: str) -> list[str]:
    return [item for item in value.split("\0") if item]


def git_output(repo_root: Path, *args: str) -> dict[str, Any]:
    try:
        completed = subprocess.run(
            ["git", *args],
            cwd=repo_root,
            text=True,
            capture_output=True,
            timeout=15,
            check=False,
        )
        return {
            "exit_code": completed.returncode,
            "stdout": completed.stdout,
            "stderr": completed.stderr,
        }
    except (OSError, subprocess.TimeoutExpired) as error:
        return {"exit_code": 127, "stdout": "", "stderr": str(error)}


def run_command(repo_root: Path, spec: dict[str, Any], timeout_seconds: int) -> dict[str, Any]:
    started_at_ms = epoch_ms()
    timed_out = False
    try:
        if "argv" in spec:
            completed = subprocess.run(
                spec["argv"],
                cwd=repo_root,
                text=True,
                capture_output=True,
                timeout=timeout_seconds,
                check=False,
            )
            command_value: str | list[str] = list(spec["argv"])
            exit_code = completed.returncode
            stdout = completed.stdout
            stderr = completed.stderr
        else:
            completed = subprocess.run(
                spec["shell"],
                cwd=repo_root,
                text=True,
                shell=True,
                capture_output=True,
                timeout=timeout_seconds,
                check=False,
            )
            command_value = str(spec["shell"])
            exit_code = completed.returncode
            stdout = completed.stdout
            stderr = completed.stderr
    except subprocess.TimeoutExpired as error:
        timed_out = True
        command_value = list(spec["argv"]) if "argv" in spec else str(spec["shell"])
        exit_code = 124
        stdout = decode_process_text(error.stdout)
        stderr = decode_process_text(error.stderr) + f"\nTimed out after {timeout_seconds}s"
    except OSError as error:
        command_value = list(spec["argv"]) if "argv" in spec else str(spec.get("shell", ""))
        exit_code = 127
        stdout = ""
        stderr = str(error)
    ended_at_ms = epoch_ms()
    return {
        "name": str(spec["name"]),
        "command": command_value,
        "exit_code": exit_code,
        "status": "pass" if exit_code == 0 else "fail",
        "timed_out": timed_out,
        "started_at_ms": started_at_ms,
        "ended_at_ms": ended_at_ms,
        "duration_ms": max(0, ended_at_ms - started_at_ms),
        "stdout_tail": tail(stdout),
        "stderr_tail": tail(stderr),
    }


def validate_evidence(evidence: dict[str, Any], *, require_final_gate: bool) -> dict[str, Any]:
    commands = [item for item in list_value(evidence.get("commands")) if isinstance(item, dict)]
    failed = [command_name(item) for item in commands if not command_passed(item)]
    missing: list[str] = []
    noncanonical: list[str] = []
    matched: dict[str, str] = {}
    repo = dict_value(evidence.get("repo_state"))
    missing_repo_state = []
    if require_final_gate and not clean_output(evidence.get("repo_root")):
        missing_repo_state.append("repo_root")
    if not clean_output(repo.get("git_head")):
        missing_repo_state.append("git_head")
    if "dirty" not in repo:
        missing_repo_state.append("dirty")
    if not clean_output(repo.get("worktree_fingerprint")):
        missing_repo_state.append("worktree_fingerprint")
    repo_mismatches = current_repo_mismatches(evidence, repo)
    final_gate_preset_valid = not require_final_gate or evidence.get("preset") == "final-local-gate"
    if require_final_gate:
        for key, patterns in REQUIRED_FINAL_GATE.items():
            match = matching_command(commands, patterns)
            if match is None:
                missing.append(key)
            else:
                matched[key] = command_name(match)
                if not canonical_final_gate_command_matches(key, match):
                    noncanonical.append(key)
                if not command_passed(match) and key not in failed:
                    failed.append(key)
    valid = (
        evidence.get("role") == "clawhark_command_evidence"
        and final_gate_preset_valid
        and bool(commands)
        and not failed
        and not missing
        and not noncanonical
        and not missing_repo_state
        and not repo_mismatches
    )
    return {
        "valid": valid,
        "command_count": len(commands),
        "all_passed": not failed and bool(commands),
        "require_final_local_gate": require_final_gate,
        "matched_required_commands": matched,
        "missing_required_commands": missing,
        "noncanonical_required_commands": noncanonical,
        "failed_commands": failed,
        "repo_state_present": not missing_repo_state,
        "missing_repo_state": missing_repo_state,
        "current_repo_mismatches": repo_mismatches,
        "git_head": repo.get("git_head"),
        "worktree_fingerprint": repo.get("worktree_fingerprint"),
        "worktree_dirty": bool(repo.get("dirty")),
        "evidence_role": evidence.get("role"),
        "preset": evidence.get("preset"),
        "final_gate_preset_valid": final_gate_preset_valid,
    }


def current_repo_mismatches(evidence: dict[str, Any], recorded: dict[str, Any]) -> list[str]:
    root = clean_output(evidence.get("repo_root"))
    if not root:
        return []
    repo_root = Path(root)
    if not repo_root.is_dir():
        return ["repo_root_missing"]
    current = repo_state(repo_root)
    mismatches = []
    if clean_output(current.get("git_head")) != clean_output(recorded.get("git_head")):
        mismatches.append("git_head")
    if clean_output(current.get("worktree_fingerprint")) != clean_output(
        recorded.get("worktree_fingerprint")
    ):
        mismatches.append("worktree_fingerprint")
    return mismatches


def matching_command(commands: list[dict[str, Any]], patterns: list[str]) -> dict[str, Any] | None:
    lowered = [pattern.lower() for pattern in patterns]
    for command in commands:
        name = command_name(command).lower()
        if any(pattern in name for pattern in lowered):
            return command
    return None


def canonical_final_gate_command_matches(key: str, command: dict[str, Any]) -> bool:
    canonical = final_gate_commands_by_key().get(key)
    actual = command.get("command")
    if canonical is None or not isinstance(actual, list):
        return False
    return [str(item) for item in actual] == canonical


def final_gate_commands_by_key() -> dict[str, list[str]]:
    result: dict[str, list[str]] = {}
    for spec in final_local_gate_specs():
        key = final_gate_key_for_name(str(spec.get("name", "")))
        argv = spec.get("argv")
        if key and isinstance(argv, list):
            result[key] = [str(item) for item in argv]
    return result


def final_gate_key_for_name(name: str) -> str | None:
    lowered = name.lower()
    for key, patterns in REQUIRED_FINAL_GATE.items():
        if any(pattern.lower() in lowered for pattern in patterns):
            return key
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
    return str(command.get("status", "")).lower() in {"pass", "passed", "ok", "success"}


def render_markdown(result: dict[str, Any]) -> str:
    evidence = dict_value(result.get("evidence"))
    validation = dict_value(result.get("validation"))
    repo = dict_value(evidence.get("repo_state"))
    lines = [
        "# ClawHark Command Evidence",
        "",
        f"Valid: {'yes' if validation.get('valid') else 'no'}",
        f"All passed: {'yes' if validation.get('all_passed') else 'no'}",
        f"Git head: {repo.get('git_head') or 'unknown'}",
        f"Worktree dirty: {'yes' if repo.get('dirty') else 'no'}",
        f"Final-gate preset valid: {'yes' if validation.get('final_gate_preset_valid') else 'no'}",
        f"Missing required: {', '.join(list_value(validation.get('missing_required_commands'))) or 'none'}",
        f"Noncanonical required: {', '.join(list_value(validation.get('noncanonical_required_commands'))) or 'none'}",
        f"Missing repo state: {', '.join(list_value(validation.get('missing_repo_state'))) or 'none'}",
        f"Failed commands: {', '.join(list_value(validation.get('failed_commands'))) or 'none'}",
        "",
        "## Commands",
        "",
    ]
    for command in list_value(evidence.get("commands")):
        if not isinstance(command, dict):
            continue
        lines.append(
            f"- {command_name(command)}: {command.get('status')} "
            f"(exit {command.get('exit_code')}, {command.get('duration_ms')} ms)"
        )
    return "\n".join(lines)


def tail(text: str) -> str:
    return text[-TAIL_CHARS:] if len(text) > TAIL_CHARS else text


def decode_process_text(value: Any) -> str:
    if value is None:
        return ""
    if isinstance(value, bytes):
        return value.decode(errors="replace")
    return str(value)


def clean_output(value: Any) -> str | None:
    if not isinstance(value, str):
        return None
    stripped = value.strip()
    return stripped or None


def dict_value(value: Any) -> dict[str, Any]:
    return value if isinstance(value, dict) else {}


def list_value(value: Any) -> list[Any]:
    return value if isinstance(value, list) else []


def epoch_ms() -> int:
    return int(time.time() * 1000)


if __name__ == "__main__":
    raise SystemExit(main(sys.argv[1:]))
