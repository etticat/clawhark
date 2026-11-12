#!/usr/bin/env python3
"""Build a capability-aware readiness matrix for multiple ClawHark watch exports."""

from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path
from typing import Any


SCRIPT_DIR = Path(__file__).resolve().parent
if str(SCRIPT_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPT_DIR))

import analyze_war_logs  # noqa: E402
import agent_face_payload  # noqa: E402
import agent_watchface_trace  # noqa: E402


PASS = "pass"
FAIL = "fail"
WARN = "warn"
NOT_REQUIRED = "not_required"
EXPECTED_AGENT_FACE_SCHEMA_VERSION = "1"
EXPECTED_AGENT_FACE_DECISION_AUTHORITY = "Agent"
EXPECTED_AGENT_FACE_WATCH_ROLE = "executor_only"
EXPECTED_AGENT_FACE_CONTROL_PLANE = "Drive"
EXPECTED_AGENT_FACE_EXECUTOR_BOUNDARY = "execute_agent_with_jit_overlay_and_safety_feedback"
AGENT_FACE_BACKGROUND_KIND_KEYS = ("agent_face_background", "AgentFaceBackground")
AGENT_FACE_BACKGROUND_DOWNLOAD_OPERATIONS = (
    "agent_face_background_download",
    "agent_face_file_download",
    "agent_face_download",
)


def main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--watch",
        action="append",
        default=[],
        metavar="LABEL=SOURCE",
        help="Watch label and war-log bundle or summary JSON path; repeat for each watch.",
    )
    parser.add_argument(
        "--summary-json",
        action="store_true",
        help="Treat every SOURCE as analyze_war_logs.py --json output.",
    )
    parser.add_argument(
        "--require-family",
        action="append",
        default=[],
        choices=("pixel_watch", "samsung_watch5_pro", "generic_wear_os"),
        help="Fail strict mode unless at least one watch from this family is present.",
    )
    parser.add_argument(
        "--format",
        choices=("json", "markdown"),
        default="json",
        help="Output machine JSON or a short human summary.",
    )
    parser.add_argument(
        "--strict",
        action="store_true",
        help="Exit non-zero when a required family is missing or any watch has a failed required check.",
    )
    args = parser.parse_args(argv)

    if not args.watch:
        parser.error("at least one --watch LABEL=SOURCE is required")

    watch_reports = []
    for spec in args.watch:
        label, source = parse_watch_spec(spec)
        summary = load_summary(source, args.summary_json)
        watch_reports.append(build_watch_report(label, source, summary))

    matrix = build_matrix(watch_reports, args.require_family)
    if args.format == "markdown":
        print(render_markdown(matrix))
    else:
        print(json.dumps(matrix, indent=2, sort_keys=True))
    return 1 if args.strict and not matrix["overall_ready"] else 0


def parse_watch_spec(spec: str) -> tuple[str, Path]:
    if "=" not in spec:
        path = Path(spec)
        return path.name, path
    label, raw_path = spec.split("=", 1)
    label = label.strip()
    if not label:
        raise SystemExit("--watch label must be nonblank")
    return label, Path(raw_path)


def load_summary(source: Path, summary_json: bool) -> dict[str, Any]:
    if summary_json or source.is_file():
        reject_stale_adb_bundle_summary(source)
        return json.loads(source.read_text())
    return analyze_war_logs.analyze(source)


def reject_stale_adb_bundle_summary(source: Path) -> None:
    if source.name != "summary.json":
        return
    current = source.with_name("summary.current.json")
    if not current.is_file():
        return
    raise SystemExit(
        f"{source} is stale because {current} exists; pass {current} or the "
        "ADB bundle directory so current analyzer proof is used"
    )


def build_matrix(watches: list[dict[str, Any]], required_families: list[str]) -> dict[str, Any]:
    families_present = sorted({watch["family"] for watch in watches})
    missing_families = [family for family in required_families if family not in families_present]
    failed_watches = [
        watch["label"]
        for watch in watches
        if any(check["status"] == FAIL for check in watch["checks"])
    ]
    return {
        "schema_version": 1,
        "role": "clawhark_multi_watch_readiness_matrix",
        "families_present": families_present,
        "required_families": required_families,
        "missing_required_families": missing_families,
        "overall_ready": not missing_families and not failed_watches,
        "failed_watches": failed_watches,
        "watches": watches,
    }


def build_watch_report(label: str, source: Path, summary: dict[str, Any]) -> dict[str, Any]:
    family = infer_family(label, summary)
    checks = [
        mic_check(summary),
        battery_check(summary),
        drive_account_check(summary),
        drive_manifest_check(summary),
        background_image_check(summary),
        heart_rate_check(summary),
        hrv_check(summary, family),
        movement_check(summary),
        executor_contract_check(summary),
        watchface_decision_trace_check(summary),
        agent_update_bundle_check(summary),
        priority_feedback_check(summary),
    ]
    return {
        "label": label,
        "family": family,
        "source": str(source),
        "models": dict_value(summary.get("watch_models")),
        "duration_hours": summary.get("duration_hours"),
        "ready": not any(check["status"] == FAIL for check in checks),
        "checks": checks,
    }


def infer_family(label: str, summary: dict[str, Any]) -> str:
    text = " ".join([label] + list(dict_value(summary.get("watch_models")).keys())).lower()
    if "sm-r" in text or "galaxy" in text or "samsung" in text:
        return "samsung_watch5_pro"
    if "pixel" in text or "google" in text:
        return "pixel_watch"
    return "generic_wear_os"


def mic_check(summary: dict[str, Any]) -> dict[str, Any]:
    mic = dict_value(summary.get("mic"))
    healthy = bool(mic.get("healthy"))
    continuous = bool(mic.get("continuous"))
    return check(
        "mic_always_on",
        PASS if healthy and continuous else FAIL,
        "microphone evidence is continuous and healthy"
        if healthy and continuous
        else "microphone continuity is not proven",
        {
            "rows": int_value(mic.get("rows")),
            "healthy": healthy,
            "continuous": continuous,
            "max_gap_ms": mic.get("max_evidence_gap_ms"),
            "recording_false": int_value(mic.get("recording_false")),
            "audio_record_false": int_value(mic.get("audio_record_false")),
            "mic_hardware_false": int_value(mic.get("mic_hardware_false")),
            "silenced_true": int_value(mic.get("mic_silenced_true")),
        },
    )


def battery_check(summary: dict[str, Any]) -> dict[str, Any]:
    battery = dict_value(summary.get("battery"))
    profile_counts = dict_value(dict_value(summary.get("battery_profile")).get("counts"))
    profile_names = dict_value(profile_counts.get("battery_profile_name"))
    meets = bool(battery.get("meets_16h_target"))
    has_profile = bool(profile_names.get("16h_mic_always_on"))
    status = PASS if meets and has_profile else FAIL if not meets else WARN
    return check(
        "battery_16h_profile",
        status,
        "16h battery projection and mic-always-on profile are proven"
        if status == PASS
        else "16h battery profile evidence is incomplete",
        {
            "meets_16h_target": meets,
            "observed_drain_percent_per_hour": battery.get("observed_drain_percent_per_hour"),
            "projected_runtime_hours": battery.get("projected_runtime_hours"),
            "profile_names": profile_names,
        },
    )


def drive_account_check(summary: dict[str, Any]) -> dict[str, Any]:
    drive = dict_value(summary.get("drive"))
    accounts = dict_value(drive.get("account_emails"))
    identity_errors = dict_value(drive.get("account_identity_error_kinds"))
    operation_errors = dict_value(drive.get("error_kinds"))
    status = PASS if accounts and not identity_errors else WARN if accounts else FAIL
    return check(
        "drive_account",
        status,
        "Drive account identity is connected" if accounts else "Drive account identity is missing",
        {
            "accounts": accounts,
            "identity_errors": identity_errors,
            "operation_errors": operation_errors,
        },
    )


def drive_manifest_check(summary: dict[str, Any]) -> dict[str, Any]:
    drive = dict_value(summary.get("drive"))
    verified = int_value(drive.get("manifest_verified_true"))
    failed = int_value(drive.get("manifest_success_false")) + int_value(drive.get("manifest_verified_false"))
    control_plane = agent_face_control_plane_evidence(summary)
    missing_control = list_value(control_plane.get("missing"))
    conflicting_control = dict_value(control_plane.get("conflicts"))
    ready = verified > 0 and failed == 0 and bool(control_plane.get("ready"))
    return check(
        "drive_manifest_integrity",
        PASS if ready else FAIL,
        "Drive manifest rows and Agent Face control-plane rows prove upload and payload integrity"
        if ready
        else "Drive manifest or Agent Face control-plane integrity evidence is missing or failed",
        {
            "manifest_rows": int_value(drive.get("manifest_rows")),
            "verified_true": verified,
            "failed_or_unverified": failed,
            "operations": dict_value(drive.get("manifest_operations")),
            "agent_face_control_plane": control_plane,
            "missing_control_plane_evidence": missing_control,
            "conflicting_control_plane_evidence": conflicting_control,
        },
    )


def agent_face_control_plane_evidence(summary: dict[str, Any]) -> dict[str, Any]:
    control = dict_value(summary.get("agent_face_control_plane"))
    rows = int_value(control.get("rows"))
    verified = int_value(control.get("control_plane_verified_true"))
    verification_false = int_value(control.get("control_plane_verified_false"))
    fingerprint_declared = int_value(control.get("payload_fingerprint_declared_true"))
    fingerprint_declared_false = int_value(control.get("payload_fingerprint_declared_false"))
    fingerprint_verified = int_value(control.get("payload_fingerprint_verified_true"))
    fingerprint_false = int_value(control.get("payload_fingerprint_verified_false"))
    marker_sha_rows = int_value(control.get("marker_payload_sha256_rows"))
    marker_bytes_rows = int_value(control.get("marker_payload_bytes_rows"))
    schema_versions = dict_value(control.get("payload_schema_versions"))
    decision_authorities = dict_value(control.get("decision_authorities"))
    watch_roles = dict_value(control.get("watch_roles"))
    control_planes = dict_value(control.get("control_planes"))
    executor_boundaries = dict_value(control.get("executor_boundaries"))
    decision_ids = dict_value(control.get("decision_ids"))
    unique_decision_ids = int_value(control.get("unique_decision_ids"))
    directive_rows = int_value(control.get("standing_directive_rows"))
    directive_names = dict_value(control.get("standing_directive_names"))
    directive_required_signals = dict_value(control.get("standing_directive_required_signals"))
    directive_feedback_keys = dict_value(control.get("standing_directive_feedback_keys"))
    missing: list[str] = []
    if rows <= 0:
        missing.append("agent_face_control_plane.rows")
    if verified <= 0:
        missing.append("control_plane_verified_true")
    if fingerprint_declared <= 0:
        missing.append("payload_fingerprint_declared_true")
    if fingerprint_verified <= 0:
        missing.append("payload_fingerprint_verified_true")
    if marker_sha_rows <= 0:
        missing.append("marker_payload_sha256_rows")
    if marker_bytes_rows <= 0:
        missing.append("marker_payload_bytes_rows")
    if not counter_has_positive(schema_versions, EXPECTED_AGENT_FACE_SCHEMA_VERSION):
        missing.append("payload_schema_versions.1")
    if not counter_has_positive(decision_authorities, EXPECTED_AGENT_FACE_DECISION_AUTHORITY):
        missing.append("decision_authorities.Agent")
    if not counter_has_positive(watch_roles, EXPECTED_AGENT_FACE_WATCH_ROLE):
        missing.append("watch_roles.executor_only")
    if not counter_has_positive(control_planes, EXPECTED_AGENT_FACE_CONTROL_PLANE):
        missing.append("control_planes.Drive")
    if not counter_has_positive(executor_boundaries, EXPECTED_AGENT_FACE_EXECUTOR_BOUNDARY):
        missing.append("executor_boundaries.executor_boundary")
    if unique_decision_ids <= 0 and not decision_ids:
        missing.append("decision_ids")
    if directive_rows <= 0:
        missing.append("standing_directive_rows")
    for name in agent_face_payload.REQUIRED_STANDING_DIRECTIVES:
        if not counter_has_positive(directive_names, name):
            missing.append(f"standing_directive_names.{name}")
    if not directive_required_signals:
        missing.append("standing_directive_required_signals")
    if not directive_feedback_keys:
        missing.append("standing_directive_feedback_keys")
    conflicts = {
        "control_plane_verified_false": verification_false,
        "payload_fingerprint_declared_false": fingerprint_declared_false,
        "payload_fingerprint_verified_false": fingerprint_false,
        "payload_schema_versions": unexpected_counter_values(
            schema_versions, {EXPECTED_AGENT_FACE_SCHEMA_VERSION}
        ),
        "decision_authorities": unexpected_counter_values(
            decision_authorities, {EXPECTED_AGENT_FACE_DECISION_AUTHORITY}
        ),
        "watch_roles": unexpected_counter_values(watch_roles, {EXPECTED_AGENT_FACE_WATCH_ROLE}),
        "control_planes": unexpected_counter_values(control_planes, {EXPECTED_AGENT_FACE_CONTROL_PLANE}),
        "executor_boundaries": unexpected_counter_values(
            executor_boundaries, {EXPECTED_AGENT_FACE_EXECUTOR_BOUNDARY}
        ),
    }
    conflicts = {
        key: value
        for key, value in conflicts.items()
        if (isinstance(value, int) and value > 0) or (isinstance(value, dict) and value)
    }
    return {
        "ready": not missing and not conflicts,
        "rows": rows,
        "control_plane_verified_true": verified,
        "payload_fingerprint_declared_true": fingerprint_declared,
        "payload_fingerprint_verified_true": fingerprint_verified,
        "marker_payload_sha256_rows": marker_sha_rows,
        "marker_payload_bytes_rows": marker_bytes_rows,
        "payload_schema_versions": schema_versions,
        "decision_authorities": decision_authorities,
        "watch_roles": watch_roles,
        "control_planes": control_planes,
        "executor_boundaries": executor_boundaries,
        "decision_ids": decision_ids,
        "unique_decision_ids": unique_decision_ids,
        "standing_directive_rows": directive_rows,
        "standing_directive_names": directive_names,
        "standing_directive_required_signals": directive_required_signals,
        "standing_directive_feedback_keys": directive_feedback_keys,
        "missing": missing,
        "conflicts": conflicts,
    }


def background_image_check(summary: dict[str, Any]) -> dict[str, Any]:
    drive = dict_value(summary.get("drive"))
    manifest_kinds = dict_value(drive.get("manifest_kinds"))
    operations = dict_value(drive.get("operations"))
    manifest_operations = dict_value(drive.get("manifest_operations"))
    background_status = dict_value(drive.get("background_status"))
    manifest_background = counter_sum(manifest_kinds, AGENT_FACE_BACKGROUND_KIND_KEYS)
    download_rows = counter_sum(
        operations,
        AGENT_FACE_BACKGROUND_DOWNLOAD_OPERATIONS,
    ) + counter_sum(
        manifest_operations,
        AGENT_FACE_BACKGROUND_DOWNLOAD_OPERATIONS,
    )
    verified_status_rows = 1 if bool(background_status.get("verified")) else 0
    status_rows = int_value(background_status.get("status_rows"))
    status = (
        PASS
        if manifest_background > 0 or verified_status_rows > 0
        else WARN
        if download_rows > 0 or status_rows > 0
        else FAIL
    )
    return check(
        "drive_background_image",
        status,
        "Drive background image is manifest-verified or status-background verified"
        if status == PASS
        else "Drive background image evidence is missing or not manifest-verified",
        {
            "manifest_background_rows": manifest_background,
            "background_download_rows": download_rows,
            "verified_status_rows": verified_status_rows,
            "background_status_rows": status_rows,
            "background_status": background_status,
        },
    )


def heart_rate_check(summary: dict[str, Any]) -> dict[str, Any]:
    event_rates = dict_value(summary.get("event_rates_per_hour"))
    heart_rate_rate = number_value(event_rates.get("heart_rate"))
    health_snapshot_rows = int_value(dict_value(summary.get("dynamic")).get("health_snapshot_rows"))
    has_hr = (heart_rate_rate is not None and heart_rate_rate > 0) or health_snapshot_rows > 0
    return check(
        "live_heart_rate",
        PASS if has_hr else FAIL,
        "live heart-rate evidence is present" if has_hr else "live heart-rate evidence is missing",
        {
            "heart_rate_events_per_hour": heart_rate_rate,
            "health_snapshot_rows": health_snapshot_rows,
        },
    )


def hrv_check(summary: dict[str, Any], family: str) -> dict[str, Any]:
    hrv = dict_value(summary.get("hrv"))
    samsung = dict_value(summary.get("samsung"))
    accepted = int_value(hrv.get("accepted_rows"))
    ibi_packets = int_value(samsung.get("heart_rate_continuous_ibi_packet_rows"))
    if family == "samsung_watch5_pro":
        status = PASS if accepted > 0 and ibi_packets > 0 else FAIL
        detail = "Samsung IBI-backed HRV is proven" if status == PASS else "Samsung HRV is required but not proven"
    elif accepted > 0:
        status = PASS
        detail = "HRV is proven on this watch"
    else:
        status = NOT_REQUIRED
        detail = "HRV is not required for this watch family unless a live path is proven"
    return check(
        "hrv_to_ability",
        status,
        detail,
        {
            "accepted_rmssd_windows": accepted,
            "samsung_ibi_packets": ibi_packets,
            "watch5_hrv_ready": bool(dict_value(summary.get("readiness")).get("watch5_hrv_ready")),
        },
    )


def movement_check(summary: dict[str, Any]) -> dict[str, Any]:
    movement = dict_value(summary.get("movement"))
    executor = dict_value(summary.get("agent_executor"))
    ordinary_rates = int_value(movement.get("observed_rate_rows"))
    explicit_biking = int_value(movement.get("explicit_biking_rows"))
    inferred_cycling = int_value(movement.get("inferred_cycling_candidate_rows"))
    inferred_evidence = int_value(movement.get("cycling_inferred_evidence_rows"))
    biking_face = int_value(movement.get("biking_face_rows"))
    zone2_exact_hr = int_value(movement.get("zone2_exact_heart_rate_rows"))
    zone2_target_band = int_value(movement.get("zone2_target_band_rows"))
    zone2_guidance = int_value(movement.get("zone2_guidance_rows"))
    zone2_payload_target = int_value(movement.get("zone2_payload_target_rows"))
    zone2_runtime = int_value(movement.get("zone2_runtime_rows"))
    activity_states = dict_value(movement.get("activity_states"))
    activity_cycling = sum(
        int_value(count)
        for name, count in activity_states.items()
        if "cycl" in str(name).lower() or "bik" in str(name).lower()
    )
    exercise_types = dict_value(movement.get("exercise_types"))
    exercise_cycling = sum(
        int_value(count)
        for name, count in exercise_types.items()
        if "cycl" in str(name).lower() or "bik" in str(name).lower()
    )
    executor_cycling = sum(
        int_value(count)
        for name, count in dict_value(executor.get("movement_modes")).items()
        if "cycl" in str(name).lower() or "bik" in str(name).lower()
    )
    trusted_cycling_rows = (
        explicit_biking
        + inferred_evidence
        + activity_cycling
        + exercise_cycling
        + executor_cycling
    )
    motion = int_value(movement.get("motion_summary_rows"))
    zone2_blockers = zone2_proof_blockers(
        trusted_cycling_rows=trusted_cycling_rows,
        face_rows=biking_face,
        exact_hr_rows=zone2_exact_hr,
        target_band_rows=zone2_target_band,
        guidance_rows=zone2_guidance,
        payload_target_rows=zone2_payload_target,
        runtime_rows=zone2_runtime,
    )
    zone2_proven = not zone2_blockers
    zone2_presentation_rows = (
        biking_face
        + zone2_exact_hr
        + zone2_target_band
        + zone2_guidance
        + zone2_payload_target
        + zone2_runtime
    )
    status = (
        PASS
        if zone2_proven
        else WARN
        if trusted_cycling_rows > 0
        or inferred_cycling > 0
        or zone2_presentation_rows > 0
        or ordinary_rates > 0
        or motion > 0
        else FAIL
    )
    if zone2_proven:
        detail = "cycling/Zone 2 evidence is present with trusted context, exact HR, target band, guidance, and Agent payload target"
    elif zone2_presentation_rows > 0 and trusted_cycling_rows <= 0:
        detail = "Zone 2 face proof is present, but trusted cycling context is missing"
    elif trusted_cycling_rows > 0:
        detail = "cycling-like evidence is present, but exact Zone 2 face proof is missing"
    elif ordinary_rates > 0:
        detail = "ordinary movement rates are present, but cycling/Zone 2 proof is missing"
    elif motion > 0:
        detail = "only wrist-motion audit evidence is present"
    else:
        detail = "movement evidence is missing"
    return check(
        "movement_to_ability",
        status,
        detail,
        {
            "ordinary_rate_rows": ordinary_rates,
            "trusted_cycling_rows": trusted_cycling_rows,
            "explicit_biking_rows": explicit_biking,
            "inferred_cycling_candidate_rows": inferred_cycling,
            "cycling_inferred_evidence_rows": inferred_evidence,
            "biking_face_rows": biking_face,
            "zone2_exact_heart_rate_rows": zone2_exact_hr,
            "zone2_target_band_rows": zone2_target_band,
            "zone2_guidance_rows": zone2_guidance,
            "zone2_payload_target_rows": zone2_payload_target,
            "zone2_runtime_rows": zone2_runtime,
            "zone2_runtime_proven": zone2_proven,
            "zone2_proof_blockers": zone2_blockers,
            "executor_cycling_mode_rows": executor_cycling,
            "activity_cycling_rows": activity_cycling,
            "exercise_cycling_rows": exercise_cycling,
            "motion_summary_rows": motion,
            "activity_states": activity_states,
            "exercise_types": exercise_types,
        },
    )


def zone2_proof_blockers(
    *,
    trusted_cycling_rows: int,
    face_rows: int,
    exact_hr_rows: int,
    target_band_rows: int,
    guidance_rows: int,
    payload_target_rows: int,
    runtime_rows: int,
) -> list[str]:
    blockers = []
    if trusted_cycling_rows <= 0:
        blockers.append("trusted_cycling_context_missing")
    if face_rows <= 0:
        blockers.append("biking_face_rows_missing")
    if exact_hr_rows <= 0:
        blockers.append("zone2_exact_heart_rate_rows_missing")
    if target_band_rows <= 0:
        blockers.append("zone2_target_band_rows_missing")
    if guidance_rows <= 0:
        blockers.append("zone2_guidance_rows_missing")
    if payload_target_rows <= 0:
        blockers.append("zone2_payload_target_rows_missing")
    if runtime_rows <= 0:
        blockers.append("zone2_runtime_rows_missing")
    return blockers


def executor_contract_check(summary: dict[str, Any]) -> dict[str, Any]:
    executor = dict_value(summary.get("agent_executor"))
    relationships = dict_value(executor.get("relationships"))
    operational_chatter = int_value(executor.get("operational_chatter_primary_rows"))
    ready = (
        int_value(executor.get("rows")) > 0
        and int_value(executor.get("authority_true")) > 0
        and int_value(executor.get("boss_true")) > 0
        and int_value(executor.get("employee_true")) > 0
        and int_value(relationships.get("boss_employee")) > 0
        and int_value(executor.get("allowed_autonomy_complete_rows")) > 0
        and int_value(executor.get("never_allowed_complete_rows")) > 0
        and int_value(executor.get("must_report_overlay_true")) > 0
        and operational_chatter == 0
    )
    return check(
        "agent_executor_contract",
        PASS if ready else FAIL,
        "Agent boss/watch employee executor contract is proven"
        if ready
        else "Agent executor contract evidence is missing, incomplete, or showing operational chatter",
        {
            "rows": int_value(executor.get("rows")),
            "authority_true": int_value(executor.get("authority_true")),
            "boss_true": int_value(executor.get("boss_true")),
            "employee_true": int_value(executor.get("employee_true")),
            "relationships": relationships,
            "allowed_autonomy_complete_rows": int_value(executor.get("allowed_autonomy_complete_rows")),
            "never_allowed_complete_rows": int_value(executor.get("never_allowed_complete_rows")),
            "must_report_overlay_true": int_value(executor.get("must_report_overlay_true")),
            "operational_chatter_primary_rows": operational_chatter,
            "operational_chatter_primary_modes": dict_value(
                executor.get("operational_chatter_primary_modes")
            ),
            "operational_chatter_primary_text_fields": dict_value(
                executor.get("operational_chatter_primary_text_fields")
            ),
        },
    )


def watchface_decision_trace_check(summary: dict[str, Any]) -> dict[str, Any]:
    trace = dict_value(summary.get("watchface_decision_trace"))
    evidence = agent_watchface_trace.contract_evidence(trace)
    ready = bool(evidence.get("contract_ready"))
    return check(
        "watchface_decision_trace_contract",
        PASS if ready else FAIL,
        "watchface traces prove fresh Drive-backed Agent decisions were visibly executed"
        if ready
        else "watchface traces do not yet prove a fresh Drive-backed Agent decision with visible execution evidence",
        evidence,
    )


def agent_update_bundle_check(summary: dict[str, Any]) -> dict[str, Any]:
    update = dict_value(summary.get("agent_update_bundle"))
    directive_names = dict_value(update.get("standing_directive_names"))
    directive_required_signals = dict_value(update.get("standing_directive_required_signals"))
    directive_feedback_keys = dict_value(update.get("standing_directive_feedback_keys"))
    missing_directives = [
        name
        for name in agent_face_payload.REQUIRED_STANDING_DIRECTIVES
        if not counter_has_positive(directive_names, name)
    ]
    ready = (
        int_value(update.get("rows")) > 0
        and int_value(update.get("authority_true")) > 0
        and "watch_executor_feedback" in dict_value(update.get("roles"))
        and "agent" in dict_value(update.get("targets"))
        and int_value(update.get("standing_directive_rows")) > 0
        and not missing_directives
        and bool(directive_required_signals)
        and bool(directive_feedback_keys)
    )
    return check(
        "agent_update_bundle",
        PASS if ready else FAIL,
        "regular Agent feedback bundle rows include standing directive learning context"
        if ready
        else "Agent update bundle rows are missing, incomplete, or lack standing directive signals/feedback keys",
        {
            "rows": int_value(update.get("rows")),
            "authority_true": int_value(update.get("authority_true")),
            "roles": dict_value(update.get("roles")),
            "targets": dict_value(update.get("targets")),
            "standing_directive_rows": int_value(update.get("standing_directive_rows")),
            "standing_directive_names": directive_names,
            "standing_directive_required_signals": directive_required_signals,
            "standing_directive_feedback_keys": directive_feedback_keys,
            "missing_standing_directives": missing_directives,
        },
    )


def priority_feedback_check(summary: dict[str, Any]) -> dict[str, Any]:
    feedback = dict_value(summary.get("priority_feedback"))
    events = int_value(feedback.get("events"))
    keys = int_value(feedback.get("keys"))
    return check(
        "priority_feedback_learning",
        PASS if events > 0 and keys > 0 else WARN,
        "priority feedback events are available for Agent learning"
        if events > 0 and keys > 0
        else "priority feedback evidence is not yet present",
        {"events": events, "keys": keys},
    )


def check(name: str, status: str, detail: str, evidence: dict[str, Any]) -> dict[str, Any]:
    return {"name": name, "status": status, "detail": detail, "evidence": evidence}


def counter_has_positive(counter: dict[str, Any], expected: str) -> bool:
    return any(str(key) == expected and int_value(value) > 0 for key, value in counter.items())


def unexpected_counter_values(counter: dict[str, Any], allowed: set[str]) -> dict[str, int]:
    return {
        str(key): int_value(value)
        for key, value in counter.items()
        if str(key) not in allowed and int_value(value) > 0
    }


def render_markdown(matrix: dict[str, Any]) -> str:
    lines = [
        "# ClawHark Multi-Watch Readiness",
        "",
        f"Overall ready: {'yes' if matrix['overall_ready'] else 'no'}",
        f"Families present: {', '.join(matrix['families_present']) or 'none'}",
        f"Missing required families: {', '.join(matrix['missing_required_families']) or 'none'}",
        "",
    ]
    for watch in matrix["watches"]:
        lines += [
            f"## {watch['label']} ({watch['family']})",
            "",
            f"Ready: {'yes' if watch['ready'] else 'no'}",
        ]
        lines.extend(
            f"- {item['name']}: {item['status']} - {item['detail']}"
            for item in watch["checks"]
        )
        lines.append("")
    return "\n".join(lines)


def dict_value(value: Any) -> dict[str, Any]:
    return value if isinstance(value, dict) else {}


def counter_sum(counter: dict[str, Any], keys: tuple[str, ...]) -> int:
    return sum(int_value(counter.get(key)) for key in keys)


def list_value(value: Any) -> list[Any]:
    return value if isinstance(value, list) else []


def int_value(value: Any) -> int:
    if isinstance(value, bool):
        return int(value)
    if isinstance(value, int):
        return value
    if isinstance(value, float):
        return int(value)
    return 0


def number_value(value: Any) -> float | None:
    if isinstance(value, bool):
        return None
    if isinstance(value, (int, float)):
        return float(value)
    return None


if __name__ == "__main__":
    raise SystemExit(main(sys.argv[1:]))
