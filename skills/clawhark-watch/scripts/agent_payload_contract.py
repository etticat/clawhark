#!/usr/bin/env python3
"""Validate Agent Drive payloads for the watch-executor contract."""

from __future__ import annotations

import argparse
import hashlib
import json
import re
import sys
from pathlib import Path
from typing import Any


SCRIPT_DIR = Path(__file__).resolve().parent
if str(SCRIPT_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPT_DIR))

import agent_face_payload  # noqa: E402


CONTROL_FIELDS = {
    "decision_authority": "Agent",
    "watch_role": "executor_only",
    "control_plane": "Drive",
    "executor_boundary": "execute_agent_with_jit_overlay_and_safety_feedback",
}
SAFE_BACKGROUND_FILE_NAME = re.compile(r"^[A-Za-z0-9._ -]{1,96}$")
SUPPORTED_BACKGROUND_EXTENSIONS = {"png", "jpg", "jpeg"}
SAFE_DECISION_ID = re.compile(r"^[A-Za-z0-9._:-]{3,96}$")
PAYLOAD_FINGERPRINT = re.compile(r"^[0-9a-f]{64}$")
MAX_BACKGROUND_BYTES = 1_048_576
CANONICAL_STANDING_DIRECTIVES = {
    directive["name"]: directive
    for directive in agent_face_payload.default_standing_directives()
    if isinstance(directive.get("name"), str) and directive["name"].strip()
}


def main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--file",
        action="append",
        default=[],
        type=Path,
        help="Validate one Agent agent_face.json payload file; repeatable.",
    )
    parser.add_argument(
        "--protocol",
        type=Path,
        help="Validate every payload embedded in a agent_field_protocol.py output directory or JSON file.",
    )
    parser.add_argument(
        "--drive-root",
        type=Path,
        help=(
            "Validate a pre-publish ClawHark Drive root folder containing agent_face.json "
            "and optional Drive background images."
        ),
    )
    parser.add_argument(
        "--drive-root-search",
        type=Path,
        help=(
            "Optional Drive files.list JSON for the same root. If omitted, a sibling "
            "drive-root-search.json next to --drive-root is used when present."
        ),
    )
    parser.add_argument(
        "--background-max-bytes",
        type=int,
        default=MAX_BACKGROUND_BYTES,
        help=f"Maximum Drive background image size accepted by the watch. Default: {MAX_BACKGROUND_BYTES}.",
    )
    parser.add_argument(
        "--require-background",
        action="store_true",
        help="Fail pre-publish validation unless agent_face.json references a valid Drive background image.",
    )
    parser.add_argument(
        "--allow-missing-control",
        action="store_true",
        help="Validate payload mechanics without requiring Agent control-plane fields.",
    )
    parser.add_argument("--format", choices=("json", "markdown"), default="json")
    parser.add_argument("--strict", action="store_true", help="Exit non-zero when validation fails.")
    args = parser.parse_args(argv)

    if not args.file and not args.protocol and not args.drive_root:
        parser.error("provide --file, --protocol, or --drive-root")

    payloads: list[tuple[str, dict[str, Any]]] = []
    for path in args.file:
        payloads.append((str(path), load_payload(path)))
    if args.protocol:
        payloads.extend(load_protocol_payloads(args.protocol))
    drive_root_report = None
    if args.drive_root:
        drive_root_report = validate_drive_root_preflight(
            args.drive_root,
            drive_root_search=args.drive_root_search,
            require_control=not args.allow_missing_control,
            max_background_bytes=args.background_max_bytes,
            require_background=args.require_background,
        )

    result = validate_payloads(
        payloads,
        require_control=not args.allow_missing_control,
        drive_root_report=drive_root_report,
    )
    if args.format == "markdown":
        print(render_markdown(result))
    else:
        print(json.dumps(result, indent=2, sort_keys=True))
    return 1 if args.strict and not result["valid"] else 0


def validate_payloads(
    payloads: list[tuple[str, dict[str, Any]]],
    *,
    require_control: bool = True,
    drive_root_report: dict[str, Any] | None = None,
) -> dict[str, Any]:
    reports = [
        validate_payload_contract(payload, label=label, require_control=require_control)
        for label, payload in payloads
    ]
    valid = bool(reports or drive_root_report) and all(report["valid"] for report in reports)
    if drive_root_report is not None:
        valid = valid and bool(drive_root_report.get("valid"))
    return {
        "schema_version": 1,
        "role": "agent_payload_contract_validation",
        "valid": valid,
        "payload_count": len(reports),
        "failed_payloads": [report["label"] for report in reports if not report["valid"]],
        "required_control_fields": CONTROL_FIELDS if require_control else {},
        "payloads": reports,
        "drive_root_preflight": drive_root_report,
    }


def validate_drive_root_preflight(
    root: Path,
    *,
    drive_root_search: Path | None = None,
    require_control: bool = True,
    max_background_bytes: int = MAX_BACKGROUND_BYTES,
    require_background: bool = False,
) -> dict[str, Any]:
    failures: list[str] = []
    warnings: list[str] = []
    actions: list[str] = []
    root = root.resolve()
    payload_path = root / "agent_face.json"
    listing_report = drive_root_listing_report(root, drive_root_search)
    duplicate_names = listing_report.get("duplicate_names", [])
    agent_face_search_count = positive_int_value(listing_report.get("agent_face_json_count")) or 0
    local_agent_face_bytes = None
    local_agent_face_sha256 = None
    agent_face_size_matches_latest_drive_search = None
    payload: dict[str, Any] = {}
    payload_report: dict[str, Any] | None = None
    if not root.is_dir():
        failures.append(f"{root} is not a directory")
    elif not payload_path.is_file():
        failures.append("agent_face.json is missing")
    else:
        try:
            payload = load_payload(payload_path)
        except SystemExit as error:
            failures.append(str(error))
        else:
            try:
                local_agent_face_bytes = payload_path.stat().st_size
                local_agent_face_sha256 = hashlib.sha256(payload_path.read_bytes()).hexdigest()
            except OSError:
                local_agent_face_bytes = None
                local_agent_face_sha256 = None
            payload_report = validate_payload_contract(
                payload,
                label=str(payload_path),
                require_control=require_control,
            )
            if not payload_report["valid"]:
                failures.extend(
                    f"agent_face.json contract {failure}"
                    for failure in payload_report["failures"]
                )
    if listing_report.get("present"):
        duplicate_agent_face = next(
            (
                item for item in duplicate_names
                if isinstance(item, dict) and item.get("name") == "agent_face.json"
            ),
            None,
        )
        if duplicate_agent_face is not None:
            failures.append(
                "Drive root must contain exactly one active agent_face.json; found "
                f"{duplicate_agent_face.get('count')} Drive files with that name"
            )
        duplicate_backgrounds = [
            str(item.get("name"))
            for item in duplicate_names
            if isinstance(item, dict)
            and safe_background_file_name(str(item.get("name") or ""))
        ]
        if duplicate_backgrounds:
            failures.append(
                "Drive background filenames must be unique before publish: "
                + ", ".join(duplicate_backgrounds)
            )
        latest_agent_face_size = positive_int_value(
            listing_report.get("latest_agent_face_json_size_bytes")
        )
        if payload_path.is_file() and latest_agent_face_size is not None:
            local_agent_face_bytes = payload_path.stat().st_size
            agent_face_size_matches_latest_drive_search = (
                local_agent_face_bytes == latest_agent_face_size
            )
            listing_report["local_agent_face_json_bytes"] = local_agent_face_bytes
            listing_report["agent_face_json_size_matches_latest_drive_search"] = (
                agent_face_size_matches_latest_drive_search
            )
            if not agent_face_size_matches_latest_drive_search and agent_face_search_count > 0:
                failures.append(
                    "local agent_face.json does not match the newest Drive listing "
                    "candidate by size: "
                    f"local={local_agent_face_bytes}, latest_drive={latest_agent_face_size}"
                )
    elif listing_report.get("parse_error"):
        failures.append(f"Drive root search listing is invalid: {listing_report['parse_error']}")

    background_name = background_image_name(payload)
    background_files = background_file_reports(root, max_background_bytes) if root.is_dir() else []
    referenced_background_drive_search_count = 0
    local_referenced_background_bytes = None
    latest_referenced_background_drive_file_id = None
    latest_referenced_background_drive_modified_time = None
    latest_referenced_background_drive_size_bytes = None
    referenced_background_size_matches_latest_drive_search = None
    oversize_backgrounds = [
        item["name"]
        for item in background_files
        if int(item.get("bytes") or 0) > max_background_bytes
    ]
    if oversize_backgrounds:
        failures.append(
            "Drive background files must be resized or replaced before publish: "
            + ", ".join(oversize_backgrounds)
        )
    invalid_backgrounds = [
        item["name"]
        for item in background_files
        if not bool(item.get("safe_drive_file_name")) or int(item.get("bytes") or 0) <= 0
    ]
    if invalid_backgrounds:
        failures.append(
            "Drive background files must use safe non-empty image files before publish: "
            + ", ".join(invalid_backgrounds)
        )

    referenced_background = None
    if background_name:
        if not safe_background_file_name(background_name):
            failures.append("background_image must be a safe Drive image file name")
        else:
            referenced_background = next(
                (item for item in background_files if item.get("name") == background_name),
                None,
            )
            if referenced_background is None:
                failures.append(f"referenced background_image {background_name} is missing from Drive root")
            elif not bool(referenced_background.get("usable_by_size")):
                failures.append(
                    f"referenced background_image {background_name} exceeds {max_background_bytes} bytes"
                )
            if listing_report.get("present"):
                candidate_counts = dict_value(listing_report.get("candidate_counts_by_name"))
                latest_ids = dict_value(listing_report.get("latest_file_id_by_name"))
                latest_modified_times = dict_value(
                    listing_report.get("latest_modified_time_by_name")
                )
                latest_sizes = dict_value(listing_report.get("latest_size_bytes_by_name"))
                referenced_background_drive_search_count = (
                    positive_int_value(candidate_counts.get(background_name)) or 0
                )
                latest_referenced_background_drive_file_id = clean_string(
                    latest_ids.get(background_name)
                )
                latest_referenced_background_drive_modified_time = clean_string(
                    latest_modified_times.get(background_name)
                )
                latest_referenced_background_drive_size_bytes = positive_int_value(
                    latest_sizes.get(background_name)
                )
                if referenced_background_drive_search_count == 0:
                    failures.append(
                        f"referenced background_image {background_name} is missing from Drive root search listing"
                    )
                if referenced_background is not None:
                    local_referenced_background_bytes = positive_int_value(
                        referenced_background.get("bytes")
                    )
                    if (
                        local_referenced_background_bytes is not None
                        and latest_referenced_background_drive_size_bytes is not None
                    ):
                        referenced_background_size_matches_latest_drive_search = (
                            local_referenced_background_bytes
                            == latest_referenced_background_drive_size_bytes
                        )
                        if not referenced_background_size_matches_latest_drive_search:
                            failures.append(
                                f"local referenced background_image {background_name} does not match the newest "
                                "Drive listing candidate by size: "
                                f"local={local_referenced_background_bytes}, "
                                f"latest_drive={latest_referenced_background_drive_size_bytes}"
                            )
    elif require_background:
        failures.append("background_image is required for this pre-publish check")
    else:
        warnings.append("agent_face.json has no background_image; the watch will use the neutral fallback")

    usable_unreferenced = [
        str(item["name"])
        for item in background_files
        if bool(item.get("usable_by_size")) and item.get("name") != background_name
    ]
    if payload_report is not None and not payload_report["valid"]:
        actions.append("repair_agent_face_payload_before_publish")
    if oversize_backgrounds:
        actions.append("resize_or_replace_oversize_drive_backgrounds_before_publish")
    if invalid_backgrounds:
        actions.append("replace_invalid_drive_background_files_before_publish")
    if duplicate_names:
        actions.append("remove_or_archive_duplicate_drive_root_names_before_publish")
    if background_name and referenced_background is None:
        actions.append("upload_referenced_background_before_publish")
    if (
        background_name
        and listing_report.get("present")
        and referenced_background_drive_search_count == 0
    ):
        actions.append("publish_referenced_background_to_drive_before_payload_activation")
    if referenced_background_size_matches_latest_drive_search is False:
        actions.append("refresh_local_referenced_background_from_newest_drive_candidate")
    if not background_name and usable_unreferenced:
        preferred = next(
            (name for name in usable_unreferenced if name.lower() == "pineapple.png"),
            usable_unreferenced[0],
        )
        actions.append(f"set_background_image_to_available_drive_file:{preferred}")
    if not failures:
        actions.append("publish_allowed_after_upload_to_watch_google_account")

    report = {
        "schema_version": 1,
        "role": "agent_drive_root_prepublish_validation",
        "path": str(root),
        "valid": not failures,
        "safe_to_publish": not failures,
        "failures": failures,
        "warnings": warnings,
        "agent_actions": actions,
        "payload_file": str(payload_path),
        "payload_contract": payload_report,
        "drive_root_search": listing_report,
        "drive_root_search_present": bool(listing_report.get("present")),
        "drive_root_duplicate_names": duplicate_names,
        "drive_root_duplicate_name_count": len(duplicate_names),
        "agent_face_json_drive_search_count": agent_face_search_count,
        "local_agent_face_json_bytes": local_agent_face_bytes,
        "local_agent_face_json_sha256": local_agent_face_sha256,
        "agent_face_json_size_matches_latest_drive_search": (
            agent_face_size_matches_latest_drive_search
        ),
        "latest_agent_face_json_drive_file_id": listing_report.get(
            "latest_agent_face_json_file_id"
        ),
        "latest_agent_face_json_drive_modified_time": listing_report.get(
            "latest_agent_face_json_modified_time"
        ),
        "latest_agent_face_json_drive_size_bytes": listing_report.get(
            "latest_agent_face_json_size_bytes"
        ),
        "background_max_bytes": max_background_bytes,
        "require_background": require_background,
        "referenced_background_file": background_name,
        "referenced_background_present": referenced_background is not None,
        "referenced_background_usable_by_size": (
            bool(referenced_background.get("usable_by_size"))
            if isinstance(referenced_background, dict)
            else False
        ),
        "referenced_background_drive_search_count": referenced_background_drive_search_count,
        "local_referenced_background_bytes": local_referenced_background_bytes,
        "latest_referenced_background_drive_file_id": (
            latest_referenced_background_drive_file_id
        ),
        "latest_referenced_background_drive_modified_time": (
            latest_referenced_background_drive_modified_time
        ),
        "latest_referenced_background_drive_size_bytes": (
            latest_referenced_background_drive_size_bytes
        ),
        "referenced_background_size_matches_latest_drive_search": (
            referenced_background_size_matches_latest_drive_search
        ),
        "oversize_background_files": oversize_backgrounds,
        "invalid_background_files": invalid_backgrounds,
        "unreferenced_usable_background_files": usable_unreferenced,
        "background_files": background_files,
    }
    report["drive_root_cleanup_plan"] = drive_root_cleanup_plan(report)
    report["active_command_manifest"] = drive_root_active_command_manifest(
        report,
        payload=payload,
        payload_sha256=local_agent_face_sha256,
    )
    return report


def drive_root_listing_report(root: Path, explicit_search_path: Path | None = None) -> dict[str, Any]:
    search_path = explicit_search_path
    if search_path is None:
        candidate = root.parent / "drive-root-search.json"
        search_path = candidate if candidate.is_file() else None
    result: dict[str, Any] = {
        "present": search_path is not None and search_path.is_file(),
        "path": str(search_path.resolve()) if search_path is not None else None,
        "duplicate_names": [],
        "duplicate_name_count": 0,
        "agent_face_json_count": 0,
        "latest_agent_face_json_file_id": None,
        "latest_agent_face_json_modified_time": None,
        "latest_agent_face_json_size_bytes": None,
        "candidate_counts_by_name": {},
        "candidates_by_name": {},
        "latest_file_id_by_name": {},
        "latest_modified_time_by_name": {},
        "latest_size_bytes_by_name": {},
    }
    if search_path is None:
        return result
    if not search_path.is_file():
        result["present"] = False
        result["parse_error"] = f"{search_path} is not a file"
        return result
    try:
        payload = json.loads(search_path.read_text())
    except (OSError, json.JSONDecodeError) as error:
        result["parse_error"] = str(error)
        return result
    files = payload.get("files") if isinstance(payload, dict) else None
    if not isinstance(files, list):
        result["parse_error"] = "Drive root search listing must contain a files array"
        return result

    by_name: dict[str, list[dict[str, Any]]] = {}
    for item in files:
        if not isinstance(item, dict):
            continue
        name = clean_string(item.get("name"))
        if name is None:
            continue
        by_name.setdefault(name, []).append(item)

    duplicate_names: list[dict[str, Any]] = []
    candidates_by_name: dict[str, list[dict[str, Any]]] = {}
    latest_file_id_by_name: dict[str, Any] = {}
    latest_modified_time_by_name: dict[str, Any] = {}
    latest_size_bytes_by_name: dict[str, Any] = {}
    for name, candidates in sorted(by_name.items()):
        latest = latest_drive_listing_candidate(candidates)
        normalized_candidates = [
            drive_listing_candidate_info(candidate)
            for candidate in sorted_drive_listing_candidates(candidates)
        ]
        candidates_by_name[name] = normalized_candidates
        if latest is not None:
            latest_file_id_by_name[name] = clean_string(latest.get("id"))
            latest_modified_time_by_name[name] = clean_string(latest.get("modifiedTime"))
            latest_size_bytes_by_name[name] = positive_int_value(latest.get("size"))
        if len(candidates) <= 1:
            continue
        stale_candidates = normalized_candidates[1:]
        duplicate_names.append(
            {
                "name": name,
                "count": len(candidates),
                "latest_file_id": clean_string(latest.get("id")) if latest else None,
                "latest_modified_time": clean_string(latest.get("modifiedTime")) if latest else None,
                "stale_file_ids": [
                    item["id"] for item in stale_candidates if clean_string(item.get("id")) is not None
                ],
                "stale_candidates": stale_candidates,
            }
        )
    result["duplicate_names"] = duplicate_names
    result["duplicate_name_count"] = len(duplicate_names)
    result["candidate_counts_by_name"] = {
        name: len(candidates) for name, candidates in sorted(by_name.items())
    }
    result["candidates_by_name"] = candidates_by_name
    result["latest_file_id_by_name"] = latest_file_id_by_name
    result["latest_modified_time_by_name"] = latest_modified_time_by_name
    result["latest_size_bytes_by_name"] = latest_size_bytes_by_name

    agent_face_candidates = by_name.get("agent_face.json", [])
    result["agent_face_json_count"] = len(agent_face_candidates)
    latest_agent_face = latest_drive_listing_candidate(agent_face_candidates)
    if latest_agent_face is not None:
        result["latest_agent_face_json_file_id"] = clean_string(latest_agent_face.get("id"))
        result["latest_agent_face_json_modified_time"] = clean_string(
            latest_agent_face.get("modifiedTime")
        )
        result["latest_agent_face_json_size_bytes"] = positive_int_value(
            latest_agent_face.get("size")
        )
    return result


def drive_listing_candidate_info(item: dict[str, Any]) -> dict[str, Any]:
    return {
        key: value
        for key, value in {
            "name": clean_string(item.get("name")),
            "id": clean_string(item.get("id")),
            "modified_time": clean_string(item.get("modifiedTime")),
            "size_bytes": positive_int_value(item.get("size")),
            "mime_type": clean_string(item.get("mimeType")),
        }.items()
        if value is not None
    }


def sorted_drive_listing_candidates(candidates: list[dict[str, Any]]) -> list[dict[str, Any]]:
    return sorted(
        candidates,
        key=lambda item: (
            clean_string(item.get("modifiedTime")) or "",
            clean_string(item.get("id")) or "",
        ),
        reverse=True,
    )


def drive_root_cleanup_plan(preflight: dict[str, Any]) -> dict[str, Any]:
    listing_report = dict_value(preflight.get("drive_root_search"))
    candidates_by_name = dict_value(listing_report.get("candidates_by_name"))
    duplicate_actions: list[dict[str, Any]] = []
    for duplicate_value in list_value(preflight.get("drive_root_duplicate_names")):
        duplicate = dict_value(duplicate_value)
        name = clean_string(duplicate.get("name"))
        if name is None:
            continue
        candidates = [dict_value(item) for item in list_value(candidates_by_name.get(name))]
        keep = candidates[0] if candidates else {
            "name": name,
            "id": clean_string(duplicate.get("latest_file_id")),
            "modified_time": clean_string(duplicate.get("latest_modified_time")),
        }
        archive = (
            candidates[1:]
            if candidates
            else [dict_value(item) for item in list_value(duplicate.get("stale_candidates"))]
        )
        duplicate_actions.append(
            {
                "name": name,
                "reason": "duplicate_active_drive_root_name",
                "keep": {key: value for key, value in keep.items() if value is not None},
                "archive_count": len(archive),
                "archive": archive,
            }
        )

    required_actions: list[str] = []
    if duplicate_actions:
        required_actions.append("archive_duplicate_drive_root_files_except_keep_candidates")
    if preflight.get("payload_contract") is not None and preflight.get("safe_to_publish") is False:
        if any(str(failure).startswith("agent_face.json contract") for failure in list_value(preflight.get("failures"))):
            required_actions.append("repair_agent_face_payload_before_publish")
    if preflight.get("agent_face_json_size_matches_latest_drive_search") is False:
        required_actions.append("refresh_local_agent_face_json_from_newest_drive_candidate")
    if preflight.get("referenced_background_present") is False:
        required_actions.append("upload_referenced_background_file")
    if preflight.get("referenced_background_usable_by_size") is False and clean_string(preflight.get("referenced_background_file")) is not None:
        required_actions.append("resize_or_replace_referenced_background_file")
    referenced_background_count = whole_int_value(
        preflight.get("referenced_background_drive_search_count")
    )
    if referenced_background_count == 0 and clean_string(preflight.get("referenced_background_file")) is not None:
        required_actions.append("publish_referenced_background_to_drive_root")
    if referenced_background_count is not None and referenced_background_count > 1:
        required_actions.append("archive_duplicate_referenced_background_files")
    if preflight.get("referenced_background_size_matches_latest_drive_search") is False:
        required_actions.append("refresh_local_referenced_background_from_newest_drive_candidate")
    oversize_backgrounds = clean_string_list(preflight.get("oversize_background_files"))
    if oversize_backgrounds:
        required_actions.append("resize_or_archive_oversize_background_files")
    usable_unreferenced = clean_string_list(preflight.get("unreferenced_usable_background_files"))
    suggested_background = None
    if clean_string(preflight.get("referenced_background_file")) is None and usable_unreferenced:
        suggested_background = next(
            (name for name in usable_unreferenced if name.lower() == "pineapple.png"),
            usable_unreferenced[0],
        )
        required_actions.append(f"set_background_image_to_available_drive_file:{suggested_background}")

    canonical_agent_face = {
        key: value
        for key, value in {
            "name": "agent_face.json",
            "id": preflight.get("latest_agent_face_json_drive_file_id"),
            "modified_time": preflight.get("latest_agent_face_json_drive_modified_time"),
            "size_bytes": positive_int_value(preflight.get("latest_agent_face_json_drive_size_bytes")),
            "local_size_matches": preflight.get("agent_face_json_size_matches_latest_drive_search"),
        }.items()
        if value is not None
    }
    referenced_background = {
        key: value
        for key, value in {
            "name": preflight.get("referenced_background_file"),
            "id": preflight.get("latest_referenced_background_drive_file_id"),
            "modified_time": preflight.get("latest_referenced_background_drive_modified_time"),
            "size_bytes": positive_int_value(preflight.get("latest_referenced_background_drive_size_bytes")),
            "local_size_matches": preflight.get("referenced_background_size_matches_latest_drive_search"),
            "candidate_count": whole_int_value(preflight.get("referenced_background_drive_search_count")),
        }.items()
        if value is not None
    }
    required_actions = list(dict.fromkeys(required_actions))
    return {
        "status": "clean" if not required_actions else "cleanup_required",
        "required_actions": required_actions,
        "duplicate_name_actions": duplicate_actions,
        "canonical_agent_face_json": canonical_agent_face,
        "referenced_background": referenced_background,
        "oversize_background_files": oversize_backgrounds,
        "unreferenced_usable_background_files": usable_unreferenced,
        "suggested_background_image": suggested_background,
        "prepublish_command": (
            "python3 skills/clawhark-watch/scripts/agent_payload_contract.py "
            "--drive-root <drive-root> --drive-root-search <drive-root-search.json> --strict"
        ),
    }


def drive_root_active_command_manifest(
    preflight: dict[str, Any],
    *,
    payload: dict[str, Any] | None = None,
    payload_sha256: str | None = None,
) -> dict[str, Any]:
    cleanup = dict_value(preflight.get("drive_root_cleanup_plan"))
    payload_contract = dict_value(preflight.get("payload_contract"))
    integrity = dict_value(payload_contract.get("control_plane_integrity"))
    directives = dict_value(payload_contract.get("standing_directives"))
    referenced_background_name = clean_string(preflight.get("referenced_background_file"))
    cleanup_actions = clean_string_list(cleanup.get("required_actions"))
    status = "ready"
    if clean_string(cleanup.get("status")) != "clean" or cleanup_actions:
        status = "cleanup_required"
    elif not bool(preflight.get("drive_root_search_present")):
        status = "drive_listing_required"
    elif whole_int_value(preflight.get("agent_face_json_drive_search_count")) != 1:
        status = "cleanup_required"
    elif preflight.get("agent_face_json_size_matches_latest_drive_search") is not True:
        status = "stale_local_copy"
    elif referenced_background_name is not None:
        background_count = whole_int_value(preflight.get("referenced_background_drive_search_count"))
        if background_count != 1:
            status = "background_drive_listing_required"
        elif preflight.get("referenced_background_size_matches_latest_drive_search") is not True:
            status = "background_stale_local_copy"

    payload = payload if isinstance(payload, dict) else {}
    agent_face_json = {
        key: value
        for key, value in {
            "drive_path": "ClawHark/agent_face.json",
            "file_name": "agent_face.json",
            "drive_file_id": preflight.get("latest_agent_face_json_drive_file_id"),
            "drive_modified_time": preflight.get("latest_agent_face_json_drive_modified_time"),
            "drive_size_bytes": positive_int_value(
                preflight.get("latest_agent_face_json_drive_size_bytes")
            ),
            "local_size_bytes": positive_int_value(preflight.get("local_agent_face_json_bytes")),
            "local_sha256": payload_sha256 or clean_string(preflight.get("local_agent_face_json_sha256")),
            "local_size_matches_drive_listing": preflight.get(
                "agent_face_json_size_matches_latest_drive_search"
            ),
            "drive_search_candidate_count": whole_int_value(
                preflight.get("agent_face_json_drive_search_count")
            ),
            "payload_schema_version": integrity.get("payload_schema_version"),
            "decision_id": integrity.get("decision_id"),
            "decision_epoch_ms": integrity.get("decision_epoch_ms"),
            "expires_at_ms": integrity.get("expires_at_ms"),
            "payload_fingerprint": integrity.get("payload_fingerprint"),
            "payload_fingerprint_verified": integrity.get("payload_fingerprint_verified"),
            "root_visible_line_count": payload_contract.get("root_visible_line_count"),
            "feedback_key": payload_contract.get("feedback_key") or payload.get("feedback_key"),
            "priority": payload_contract.get("priority") or payload.get("priority"),
        }.items()
        if value is not None
    }

    referenced_background = {
        key: value
        for key, value in {
            "drive_path": (
                f"ClawHark/{referenced_background_name}"
                if referenced_background_name is not None
                else None
            ),
            "file_name": referenced_background_name,
            "drive_file_id": preflight.get("latest_referenced_background_drive_file_id"),
            "drive_modified_time": preflight.get(
                "latest_referenced_background_drive_modified_time"
            ),
            "drive_size_bytes": positive_int_value(
                preflight.get("latest_referenced_background_drive_size_bytes")
            ),
            "local_size_bytes": positive_int_value(
                preflight.get("local_referenced_background_bytes")
            ),
            "local_size_matches_drive_listing": preflight.get(
                "referenced_background_size_matches_latest_drive_search"
            ),
            "drive_search_candidate_count": whole_int_value(
                preflight.get("referenced_background_drive_search_count")
            ),
        }.items()
        if value is not None
    }

    manifest = {
        "schema_version": 1,
        "role": "agent_active_drive_command_manifest",
        "status": status,
        "ready": status == "ready",
        "decision_authority": CONTROL_FIELDS["decision_authority"],
        "watch_role": CONTROL_FIELDS["watch_role"],
        "control_plane": CONTROL_FIELDS["control_plane"],
        "executor_boundary": CONTROL_FIELDS["executor_boundary"],
        "drive_folder": "ClawHark",
        "agent_face_json": agent_face_json,
        "referenced_background": referenced_background,
        "standing_directives": {
            "names": list_value(directives.get("names")),
            "feedback_keys": list_value(directives.get("feedback_keys")),
            "required_signals_by_name": dict_value(directives.get("required_signals_by_name")),
        },
        "cleanup_required_actions": cleanup_actions,
        "prepublish_command": cleanup.get(
            "prepublish_command",
            "python3 skills/clawhark-watch/scripts/agent_payload_contract.py "
            "--drive-root <drive-root> --drive-root-search <drive-root-search.json> --strict",
        ),
    }
    if referenced_background_name is None:
        manifest["referenced_background"] = {}
    return manifest


def latest_drive_listing_candidate(candidates: list[dict[str, Any]]) -> dict[str, Any] | None:
    if not candidates:
        return None
    return max(
        candidates,
        key=lambda item: (
            clean_string(item.get("modifiedTime")) or "",
            clean_string(item.get("id")) or "",
        ),
    )


def validate_payload_contract(
    payload: dict[str, Any],
    *,
    label: str = "payload",
    require_control: bool = True,
) -> dict[str, Any]:
    failures: list[str] = []
    warnings: list[str] = []
    normalized: dict[str, Any] = {}
    try:
        normalized = agent_face_payload.finalize_payload(copy_json_object(payload), [], [])
    except SystemExit as error:
        failures.append(f"base_payload_invalid:{error}")

    if require_control:
        for key, expected in CONTROL_FIELDS.items():
            if clean_string(payload.get(key)) != expected:
                failures.append(f"{key} must be {expected}")

    if positive_int_value(payload.get("updated_at_ms")) is None:
        failures.append("updated_at_ms must be a positive integer")
    control_integrity = validate_control_plane_integrity(payload)
    failures.extend(control_integrity["failures"])
    warnings.extend(control_integrity["warnings"])
    standing_directives = validate_standing_directives(payload)
    failures.extend(standing_directives["failures"])
    warnings.extend(standing_directives["warnings"])
    if not clean_string(payload.get("feedback_key")):
        failures.append("feedback_key is required")
    if not clean_string(payload.get("priority_reason")):
        failures.append("priority_reason is required")
    if "priority" not in payload:
        failures.append("priority is required")

    root_lines = agent_face_payload.explicit_watchface_lines(payload)
    if len(root_lines) < agent_face_payload.MIN_WATCHFACE_LINES:
        failures.append("watchface_lines must contain at least 3 distinct visible lines")

    background = clean_string(payload.get("background_image"))
    if background and not safe_background_file_name(background):
        failures.append("background_image must be a Drive file name ending in png, jpg, or jpeg")

    dynamic = agent_face_payload.dynamic_payload(payload)
    dynamic_report = None
    if dynamic is not None:
        dynamic_report = validate_dynamic_contract(dynamic)
        failures.extend(f"dynamic_face:{failure}" for failure in dynamic_report["failures"])
        warnings.extend(f"dynamic_face:{warning}" for warning in dynamic_report["warnings"])

    if normalized and normalized.get("priority") == "debug":
        warnings.append("debug priority is audit-only and should not be used for user-visible plans")

    return {
        "label": label,
        "valid": not failures,
        "failures": failures,
        "warnings": warnings,
        "root_visible_line_count": len(root_lines),
        "feedback_key": payload.get("feedback_key"),
        "priority": normalized.get("priority") if normalized else payload.get("priority"),
        "control_plane_integrity": control_integrity,
        "standing_directives": standing_directives,
        "dynamic_face": dynamic_report,
    }


def validate_control_plane_integrity(payload: dict[str, Any]) -> dict[str, Any]:
    failures: list[str] = []
    warnings: list[str] = []
    updated_at_ms = positive_int_value(payload.get("updated_at_ms"))
    schema_version = positive_int_value(
        payload.get("payload_schema_version", payload.get("payloadSchemaVersion"))
    )
    if schema_version != agent_face_payload.AGENT_FACE_PAYLOAD_SCHEMA_VERSION:
        failures.append(
            "payload_schema_version must be "
            f"{agent_face_payload.AGENT_FACE_PAYLOAD_SCHEMA_VERSION}"
        )

    decision_id = clean_string(payload.get("decision_id") or payload.get("decisionId"))
    if not decision_id:
        failures.append("decision_id is required")
    elif not SAFE_DECISION_ID.match(decision_id):
        failures.append("decision_id must use 3-96 safe characters [A-Za-z0-9._:-]")

    decision_epoch_ms = positive_int_value(
        payload.get("decision_epoch_ms", payload.get("decisionEpochMs"))
    )
    if decision_epoch_ms is None:
        failures.append("decision_epoch_ms must be a positive integer")
    elif updated_at_ms is not None and decision_epoch_ms > updated_at_ms + agent_face_payload.MAX_AGENT_FUTURE_SKEW_MS:
        failures.append("decision_epoch_ms must not be more than 5 minutes after updated_at_ms")

    expires_at_ms = positive_int_value(payload.get("expires_at_ms", payload.get("expiresAtMs")))
    ttl_ms = None
    if expires_at_ms is None:
        failures.append("expires_at_ms must be a positive integer")
    elif updated_at_ms is not None:
        ttl_ms = expires_at_ms - updated_at_ms
        if ttl_ms <= 0:
            failures.append("expires_at_ms must be after updated_at_ms")
        elif ttl_ms > agent_face_payload.MAX_AGENT_PAYLOAD_TTL_MS:
            failures.append(
                "expires_at_ms must be within "
                f"{agent_face_payload.MAX_AGENT_PAYLOAD_TTL_MS}ms of updated_at_ms"
            )
        elif ttl_ms > agent_face_payload.DEFAULT_AGENT_PAYLOAD_TTL_MS:
            warnings.append("expires_at_ms exceeds the preferred 6 hour Agent payload TTL")

    fingerprint = clean_string(payload.get("payload_fingerprint") or payload.get("payloadFingerprint"))
    expected_fingerprint = agent_face_payload.payload_fingerprint_for(payload)
    if not fingerprint:
        failures.append("payload_fingerprint is required")
    elif not PAYLOAD_FINGERPRINT.match(fingerprint):
        failures.append("payload_fingerprint must be a 64-character lowercase SHA-256 hex digest")
    elif fingerprint != expected_fingerprint:
        failures.append("payload_fingerprint must match the canonical payload fingerprint")

    return {
        "valid": not failures,
        "failures": failures,
        "warnings": warnings,
        "payload_schema_version": schema_version,
        "decision_id": decision_id,
        "decision_epoch_ms": decision_epoch_ms,
        "expires_at_ms": expires_at_ms,
        "ttl_ms": ttl_ms,
        "payload_fingerprint": fingerprint,
        "expected_payload_fingerprint": expected_fingerprint,
        "payload_fingerprint_verified": bool(fingerprint and fingerprint == expected_fingerprint),
    }


def validate_dynamic_contract(dynamic: dict[str, Any]) -> dict[str, Any]:
    failures: list[str] = []
    warnings: list[str] = []
    if not clean_string(dynamic.get("mode")):
        failures.append("mode is required")
    if "priority" not in dynamic:
        failures.append("priority is required")
    if not clean_string(dynamic.get("priority_reason")):
        failures.append("priority_reason is required")
    if not clean_string(dynamic.get("feedback_key")):
        failures.append("feedback_key is required")
    lines = agent_face_payload.explicit_watchface_lines(dynamic)
    if agent_face_payload.dynamic_takeover_enabled(dynamic) and len(lines) < agent_face_payload.MIN_WATCHFACE_LINES:
        failures.append("watchface_lines must contain at least 3 distinct visible lines")
    if clean_string(dynamic.get("message")) is None and clean_string(dynamic.get("headline")) is None:
        warnings.append("headline/message missing; visible copy depends entirely on watchface_lines")
    return {
        "valid": not failures,
        "failures": failures,
        "warnings": warnings,
        "visible_line_count": len(lines),
        "feedback_key": dynamic.get("feedback_key"),
        "priority": dynamic.get("priority"),
    }


def validate_standing_directives(payload: dict[str, Any]) -> dict[str, Any]:
    failures: list[str] = []
    warnings: list[str] = []
    directives_raw = payload.get("standing_directives", payload.get("standingDirectives"))
    if not isinstance(directives_raw, list):
        return {
            "valid": False,
            "failures": ["standing_directives is required"],
            "warnings": [],
            "count": 0,
            "names": [],
            "missing_required_directives": list(agent_face_payload.REQUIRED_STANDING_DIRECTIVES),
        }

    names: list[str] = []
    feedback_keys: list[str] = []
    required_signals_by_name: dict[str, list[str]] = {}
    signal_count = 0
    for index, item in enumerate(directives_raw):
        if not isinstance(item, dict):
            failures.append(f"standing_directives[{index}] must be an object")
            continue
        name = clean_string(item.get("name"))
        objective = clean_string(item.get("objective"))
        priority = positive_int_value(item.get("priority"))
        cadence = positive_int_value(item.get("cadence_minutes", item.get("cadenceMinutes")))
        feedback_key = clean_string(
            item.get("feedback_key")
            or item.get("feedbackKey")
            or item.get("priority_feedback_key")
            or item.get("priorityFeedbackKey")
        )
        signals = item.get("required_signals", item.get("requiredSignals"))
        if name:
            names.append(name)
        else:
            failures.append(f"standing_directives[{index}].name is required")
        if not objective:
            failures.append(f"standing_directives[{index}].objective is required")
        if priority is None or priority < 1 or priority > 100:
            failures.append(f"standing_directives[{index}].priority must be an integer 1-100")
        if cadence is None:
            failures.append(f"standing_directives[{index}].cadence_minutes is required")
        if not feedback_key:
            failures.append(f"standing_directives[{index}].feedback_key is required")
        else:
            feedback_keys.append(feedback_key)
            canonical = CANONICAL_STANDING_DIRECTIVES.get(name or "")
            expected_feedback_key = clean_string(canonical.get("feedback_key")) if canonical else None
            if expected_feedback_key and feedback_key != expected_feedback_key:
                failures.append(
                    f"standing_directives[{index}].feedback_key must be "
                    f"{expected_feedback_key} for {name}"
                )
        if not isinstance(signals, list) or not signals:
            failures.append(f"standing_directives[{index}].required_signals must be a non-empty array")
        else:
            non_blank = [signal for signal in signals if clean_string(signal)]
            signal_count += len(non_blank)
            if name:
                required_signals_by_name[name] = non_blank
            canonical = CANONICAL_STANDING_DIRECTIVES.get(name or "")
            expected_signals = {
                signal
                for signal in canonical.get("required_signals", [])
                if clean_string(signal)
            } if canonical else set()
            missing_signals = sorted(expected_signals - set(non_blank))
            if missing_signals:
                failures.append(
                    f"standing_directives[{index}].required_signals missing canonical "
                    f"signals for {name}: " + ", ".join(missing_signals)
                )
            if len(non_blank) != len(signals):
                failures.append(f"standing_directives[{index}].required_signals must contain only non-blank strings")

    missing = [
        name for name in agent_face_payload.REQUIRED_STANDING_DIRECTIVES if name not in set(names)
    ]
    if missing:
        failures.append("standing_directives missing required Agent directives: " + ", ".join(missing))
    if len(set(names)) != len(names):
        failures.append("standing_directives names must be unique")
    if len(set(feedback_keys)) != len(feedback_keys):
        failures.append("standing_directives feedback_keys must be unique")
    if signal_count < len(agent_face_payload.REQUIRED_STANDING_DIRECTIVES):
        warnings.append("standing_directives should name concrete required signals for every directive")

    return {
        "valid": not failures,
        "failures": failures,
        "warnings": warnings,
        "count": len(directives_raw),
        "names": names,
        "feedback_keys": feedback_keys,
        "canonical_feedback_keys": [
            directive["feedback_key"]
            for directive in CANONICAL_STANDING_DIRECTIVES.values()
            if clean_string(directive.get("feedback_key"))
        ],
        "required_signals_by_name": required_signals_by_name,
        "missing_required_directives": missing,
        "required_signal_count": signal_count,
    }


def load_protocol_payloads(path: Path) -> list[tuple[str, dict[str, Any]]]:
    protocol_path = path / "field_protocol.json" if path.is_dir() else path
    protocol = load_payload(protocol_path)
    payloads = protocol.get("payloads")
    if not isinstance(payloads, dict):
        raise SystemExit(f"{protocol_path} has no payloads object")
    result: list[tuple[str, dict[str, Any]]] = []
    for key, value in payloads.items():
        if not isinstance(value, dict):
            raise SystemExit(f"{protocol_path} payload {key} must be an object")
        result.append((str(key), value))
    return result


def load_payload(path: Path) -> dict[str, Any]:
    return agent_face_payload.load_json_object_text(path.read_text(), str(path))


def background_image_name(payload: dict[str, Any]) -> str | None:
    return clean_string(
        payload.get("background_image")
        or payload.get("backgroundImage")
        or payload.get("background_image_file")
        or payload.get("backgroundImageFile")
    )


def background_file_reports(root: Path, max_background_bytes: int) -> list[dict[str, Any]]:
    reports: list[dict[str, Any]] = []
    for path in sorted(root.iterdir()):
        if not path.is_file():
            continue
        extension = path.name.rsplit(".", 1)[-1].lower() if "." in path.name else ""
        if extension not in SUPPORTED_BACKGROUND_EXTENSIONS:
            continue
        size = path.stat().st_size
        reports.append(
            {
                "name": path.name,
                "bytes": size,
                "safe_drive_file_name": safe_background_file_name(path.name),
                "usable_by_size": 0 < size <= max_background_bytes,
            }
        )
    return reports


def safe_background_file_name(value: str) -> bool:
    if not SAFE_BACKGROUND_FILE_NAME.match(value):
        return False
    if value in {".", ".."} or "/" in value or "\\" in value:
        return False
    extension = value.rsplit(".", 1)[-1].lower() if "." in value else ""
    return extension in SUPPORTED_BACKGROUND_EXTENSIONS


def positive_int_value(value: Any) -> int | None:
    if isinstance(value, bool):
        return None
    if isinstance(value, int):
        parsed = value
    elif isinstance(value, float) and value.is_integer():
        parsed = int(value)
    elif isinstance(value, str) and value.strip().isdigit():
        parsed = int(value.strip())
    else:
        return None
    return parsed if parsed > 0 else None


def whole_int_value(value: Any) -> int | None:
    if isinstance(value, bool):
        return None
    if isinstance(value, int):
        parsed = value
    elif isinstance(value, float) and value.is_integer():
        parsed = int(value)
    elif isinstance(value, str) and value.strip().isdigit():
        parsed = int(value.strip())
    else:
        return None
    return parsed if parsed >= 0 else None


def clean_string(value: Any) -> str | None:
    if not isinstance(value, str):
        return None
    stripped = value.strip()
    return stripped if stripped else None


def clean_string_list(value: Any) -> list[str]:
    if isinstance(value, list):
        return [item for item in (clean_string(item) for item in value) if item is not None]
    item = clean_string(value)
    return [item] if item is not None else []


def dict_value(value: Any) -> dict[str, Any]:
    return value if isinstance(value, dict) else {}


def list_value(value: Any) -> list[Any]:
    return value if isinstance(value, list) else []


def copy_json_object(value: dict[str, Any]) -> dict[str, Any]:
    return json.loads(json.dumps(value))


def render_markdown(result: dict[str, Any]) -> str:
    lines = [
        "# Agent Payload Contract",
        "",
        f"Valid: {'yes' if result['valid'] else 'no'}",
        f"Payloads: {result['payload_count']}",
        f"Failed payloads: {', '.join(result['failed_payloads']) or 'none'}",
    ]
    for report in result["payloads"]:
        lines += [
            "",
            f"## {report['label']}",
            "",
            f"- Valid: {'yes' if report['valid'] else 'no'}",
            f"- Failures: {', '.join(report['failures']) or 'none'}",
            f"- Warnings: {', '.join(report['warnings']) or 'none'}",
            f"- Standing directives: {report['standing_directives']['count']}",
        ]
    drive_root = result.get("drive_root_preflight")
    if isinstance(drive_root, dict):
        lines += [
            "",
            "## Drive Root Preflight",
            "",
            f"- Safe to publish: {'yes' if drive_root.get('safe_to_publish') else 'no'}",
            f"- Drive listing present: {'yes' if drive_root.get('drive_root_search_present') else 'no'}",
            f"- Duplicate root names: {drive_root.get('drive_root_duplicate_name_count') or 0}",
            f"- Agent Face candidates: {drive_root.get('agent_face_json_drive_search_count') or 0}",
            f"- Referenced background: {drive_root.get('referenced_background_file') or 'none'}",
            f"- Oversize backgrounds: {', '.join(drive_root.get('oversize_background_files') or []) or 'none'}",
            f"- Invalid backgrounds: {', '.join(drive_root.get('invalid_background_files') or []) or 'none'}",
            f"- Actions: {', '.join(drive_root.get('agent_actions') or []) or 'none'}",
        ]
    return "\n".join(lines)


if __name__ == "__main__":
    raise SystemExit(main(sys.argv[1:]))
