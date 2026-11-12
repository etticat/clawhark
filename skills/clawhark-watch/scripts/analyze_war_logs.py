#!/usr/bin/env python3
"""Summarize ClawHark watch war-log bundles for battery and mic readiness."""

from __future__ import annotations

import argparse
import gzip
import hashlib
import json
import math
import re
import sys
from collections import Counter
from pathlib import Path
from typing import Any

import agent_watchface_trace
import agent_field_proof_contract

try:
    import agent_payload_contract
except ModuleNotFoundError:
    agent_payload_contract = None


TARGET_RUNTIME_HOURS = 16.0
TARGET_USABLE_BATTERY_PERCENT = 90.0
SCRIPT_DIR = Path(__file__).resolve().parent
REPO_ROOT = SCRIPT_DIR.parents[2]
TARGET_MAX_DRAIN_PERCENT_PER_HOUR = TARGET_USABLE_BATTERY_PERCENT / TARGET_RUNTIME_HOURS
DEFAULT_MAX_MIC_EVIDENCE_GAP_MS = 15 * 60 * 1000
EXPECTED_CHUNK_DURATION_MS = 30 * 60 * 1000
EXPECTED_AUDIO_READ_BUFFER_MS = 10 * 1000
EXPECTED_SAMPLE_RATE_HZ = 16_000
EXPECTED_AAC_BIT_RATE_BPS = 32_000
SAMSUNG_TRACKERS_DISABLED_BY_POLICY = "continuous trackers disabled by 16h battery policy"
HEART_RATE_FRESH_MS = 2 * 60 * 1000
SAMSUNG_CONTINUOUS_STREAM_FRESH_MS = 90 * 1000
MOVEMENT_CONTEXT_MS = 3 * 60 * 1000
MOVEMENT_RATE_CONTEXT_MS = 15 * 60 * 1000
BIKING_CONTEXT_MS = 2 * 60 * 60 * 1000
HEALTH_SNAPSHOT_STARTUP_REASONS = {"recording-started"}
HEALTH_SNAPSHOT_PERIODIC_REASONS = {"periodic-status"}
MIN_MOVEMENT_STEPS_PER_MIN = 15.0
MAX_DAILY_STEPS_PER_MIN = 260.0
MIN_MOVEMENT_DISTANCE_M_PER_MIN = 12.0
MAX_DAILY_DISTANCE_M_PER_MIN = 800.0
MIN_MOVEMENT_CALORIES_PER_MIN = 4.0
MAX_DAILY_CALORIES_PER_MIN = 40.0
INFERRED_CYCLING_MIN_DISTANCE_M_PER_MIN = 120.0
INFERRED_CYCLING_MAX_DISTANCE_M_PER_MIN = 650.0
INFERRED_CYCLING_MAX_STEPS_PER_MIN = 65.0
INFERRED_CYCLING_MIN_HEART_RATE_BPM = 90.0
INFERRED_CYCLING_MIN_CALORIES_PER_MIN_WITHOUT_DISTANCE = 5.5
SAMSUNG_IBI_PACKET_MIN_CLEAN_RR_INTERVALS = 4
SAMSUNG_IBI_PACKET_MIN_WINDOW_MS = 2_500.0
SAMSUNG_IBI_PACKET_MIN_RR_MS = 300.0
SAMSUNG_IBI_PACKET_MAX_RR_MS = 2_000.0
SAMSUNG_IBI_PACKET_MAX_RR_STEP_MS = 350.0
SAMSUNG_IBI_PACKET_MAX_RR_STEP_RATIO = 0.30
WATCH5_16H_SOAK_MIN_HOURS = 16.0
WATCH5_16H_SOAK_MAX_HEALTH_EVENTS_PER_HOUR = 300.0
WATCH5_MAX_HEALTH_BYTES_PER_HOUR = 1_000_000.0
WATCH5_16H_SOAK_EVENT_RATE_LIMITS: tuple[tuple[str, float], ...] = (
    ("battery_runtime", 1.5),
    ("daily_metric", 4.5),
    ("daily_metric_rejected", 0.0),
    ("heart_rate", 72.0),
    ("heart_rate_rejected", 2.0),
    ("heart_rate_source_upgrade", 0.0),
    ("hrv_rmssd", 12.5),
    ("hrv_rmssd_rejected", 12.5),
    ("samsung_heart_rate_continuous", 12.5),
    ("motion_summary", 12.5),
    ("user_activity", 4.5),
    ("user_activity_rejected", 1.0),
    ("stress", 12.5),
    ("mic_heartbeat", 72.0),
    ("runtime_gap_diagnostic", 4.5),
    ("health_snapshot", 4.5),
    ("dynamic_face", 4.5),
    ("agent_overlay_audit", 4.5),
    ("agent_update_bundle", 4.5),
    ("complication_insight", 4.5),
    ("drive_manifest", 4.5),
    ("drive_transfer_attribution", 4.5),
)
WATCH5_PRIORITY_LEARNING_MIN_KEYS = 12
WATCH5_PRIORITY_LEARNING_KEYS: tuple[str, ...] = (
    "watch5-root-selected-drive",
    "watch5-priority-smoke-root-selected",
    "watch5-priority-smoke-dynamic-selected",
    "watch5-priority-smoke-root-lost",
    "watch5-priority-smoke-dynamic-lost",
    "urgent-weather-tie-root",
    "urgent-weather-tie",
    "urgent-root-tie",
    "watch5-priority-smoke-root-protected",
    "watch5-priority-smoke-dynamic-protected",
    "watch5-mic-preempt-priority-100",
    "watch5-root-mic-preempt-priority-100",
)
WATCH5_PRIORITY_LEARNING_TARGETS: tuple[str, ...] = (
    "root",
    "dynamic_context",
)
GRADLE_VERSION_CODE_RE = re.compile(r"\bversionCode\s*=\s*(\d+)")
GRADLE_VERSION_NAME_RE = re.compile(r'\bversionName\s*=\s*"([^"]+)"')
WATCH5_PRIORITY_LEARNING_TARGET_OUTCOMES: tuple[str, ...] = (
    "root:selected_drive",
    "dynamic_context:selected",
    "dynamic_context:lost_to_local",
    "dynamic_context:preempted",
    "root:preempted",
)
WATCH5_PRIORITY_LEARNING_COMPETITOR_SOURCES: tuple[str, ...] = (
    "local",
    "safety",
)
WATCH5_PRIORITY_LEARNING_EVENTS: tuple[str, ...] = (
    "dynamic_context:lost_to_local:lost_to_local_heart_rate_high:"
    "heart_rate_high:10:watch5-priority-smoke-dynamic-lost",
    "dynamic_context:lost_to_local:lost_to_local_heart_rate_high:"
    "heart_rate_high:0:urgent-weather-tie",
    "root:preempted_by_local:preempted_by_local_heart_rate_high:"
    "heart_rate_high:0:urgent-root-tie",
    "dynamic_context:selected:selected:"
    "stress_mixed_hrv_high:-17:watch5-priority-smoke-dynamic-protected",
    "dynamic_context:preempted:preempted_by_mic_rearm_required:"
    "mic_rearm_required:0:watch5-mic-preempt-priority-100",
    "root:preempted:preempted_by_mic_rearm_required:"
    "mic_rearm_required:0:watch5-root-mic-preempt-priority-100",
)
WATCH_EXECUTOR_REQUIRED_ALLOWED_AUTONOMY = {
    "mic_recorder_safety",
    "no_contact_or_stale_sensor_truth",
    "cycling_zone_2",
    "acute_physiology",
    "battery_survival",
    "delivery_integrity",
}
WATCH_EXECUTOR_REQUIRED_NEVER_ALLOWED = {
    "watch_invents_non_safety_plan",
    "watch_optimizes_by_stopping_microphone",
    "watch_shows_operational_chatter_as_primary_content",
}
FIELD_PROOF_SOURCE_TRACKER = agent_field_proof_contract.FIELD_PROOF_SOURCE_TRACKER
FIELD_PROOF_REQUIREMENT_IDS = agent_field_proof_contract.FIELD_PROOF_REQUIREMENT_IDS
FIELD_PROOF_REQUIREMENTS_BY_ID = agent_field_proof_contract.FIELD_PROOF_REQUIREMENTS_BY_ID
WATCHFACE_OPERATIONAL_PRIMARY_MODES = {
    "recording_upload_warning",
    "health_upload_warning",
}
AGENT_FACE_PAYLOAD_COMPACTION_EVENT_TYPES = (
    "agent_update_bundle",
    "dynamic_face",
    "complication_insight",
)
WATCHFACE_OPERATIONAL_PRIMARY_TEXT_FIELDS = (
    "dynamic_face_large_text",
    "dynamic_face_headline",
    "dynamic_face_message",
    "dynamic_face_visible_lines",
    "complication_title",
    "complication_short_text",
    "complication_detail_text",
    "complication_visible_lines",
)
WATCHFACE_OPERATIONAL_PRIMARY_TEXT_PATTERNS = (
    re.compile(r"\b(?:REC|OFF)\s*(?:\u00b7|\|)\s*\d+\s+local\b", re.IGNORECASE),
    re.compile(r"\b\d+\s+local\s*(?:\u00b7|\|)\s*\d+\s+up\b", re.IGNORECASE),
    re.compile(r"\b\d+\s+up\s*(?:\u00b7|\|)\s*\d+\s+fail\b", re.IGNORECASE),
    re.compile(r"^\s*REC\s*$", re.IGNORECASE),
    re.compile(r"^\s*\d+\s+local\s*$", re.IGNORECASE),
    re.compile(r"^\s*\d+\s+up\s*$", re.IGNORECASE),
    re.compile(r"^\s*\d+\s+fail\s*$", re.IGNORECASE),
    re.compile(r"\bhealth\s+\d+\s+pending\b", re.IGNORECASE),
    re.compile(r"\bhealth\s+backlog\b", re.IGNORECASE),
    re.compile(r"\bhealth\s+upload\s+(?:stuck|failed|warning|backlog)\b", re.IGNORECASE),
    re.compile(r"\brecording\s+upload\s+(?:stuck|failed|warning|backlog)\b", re.IGNORECASE),
    re.compile(r"\bpending\s+(?:local\s+)?chunks?\b", re.IGNORECASE),
)
CYCLING_ZONE_HR_TEXT = re.compile(r"\bZ[1-5]\s+\d{2,3}\b", re.IGNORECASE)
CYCLING_ZONE_TARGET_TEXT = re.compile(r"\bTarget\s+Z2\s+\d{2,3}\s*[-\u2013]\s*\d{2,3}\b", re.IGNORECASE)
CYCLING_ZONE_GUIDANCE_TEXT = re.compile(
    r"\b(?:Hold|Move up to|Ease down to|Back down to)\s+Z2\b",
    re.IGNORECASE,
)
DRIVE_MANIFEST_KIND_ALIASES = {
    "AudioChunk": "audio_chunk",
    "audio_chunk": "audio_chunk",
    "HealthBatch": "health_batch",
    "health_batch": "health_batch",
    "InvestigationLog": "investigation_log",
    "investigation_log": "investigation_log",
    "AgentFaceJson": "agent_face_json",
    "agent_face_json": "agent_face_json",
    "AgentFaceBackground": "agent_face_background",
    "agent_face_background": "agent_face_background",
}
DRIVE_ROOT_DIR_NAME = "drive-root"
DRIVE_ROOT_AGENT_FACE_JSON = "agent_face.json"
DRIVE_ROOT_BACKGROUND_EXTENSIONS = {".png", ".jpg", ".jpeg"}
DRIVE_ROOT_SAFE_BACKGROUND_FILE_NAME = re.compile(r"^[A-Za-z0-9._ -]{1,96}$")
DRIVE_ROOT_CONTROL_FIELDS = {
    "decision_authority": "Agent",
    "watch_role": "executor_only",
    "control_plane": "Drive",
    "executor_boundary": "execute_agent_with_jit_overlay_and_safety_feedback",
}
AGENT_FACE_BACKGROUND_MAX_BYTES = 1_048_576
EXPECTED_BATTERY_PROFILE_FIELDS: tuple[tuple[str, str, Any, bool], ...] = (
    ("profile name", "battery_profile_name", "16h_mic_always_on", True),
    ("target runtime", "battery_target_runtime_ms", 16 * 60 * 60 * 1000, True),
    ("target drain", "battery_target_max_drain_percent_per_hour", TARGET_MAX_DRAIN_PERCENT_PER_HOUR, True),
    ("recording upload interval", "recording_upload_interval_ms", 30 * 60 * 1000, True),
    ("recording upload policy", "recording_upload_policy", "drive_first_backlog_drain", True),
    ("recording upload strategy", "recording_upload_strategy", "trickle_budgeted", True),
    ("recording upload trickle interval", "recording_upload_trickle_interval_ms", 30 * 60 * 1000, True),
    ("recording upload backlog drain retry", "recording_upload_backlog_drain_retry_ms", 60 * 1000, True),
    ("recording upload normal max files", "recording_upload_normal_max_files_per_window", 24, True),
    ("recording upload charging max files", "recording_upload_charging_max_files_per_window", 96, True),
    ("recording upload pressure max files", "recording_upload_pressure_max_files_per_window", 1, True),
    ("recording upload critical max files", "recording_upload_critical_max_files_per_window", 0, True),
    ("recording upload force max files", "recording_upload_force_max_files_per_window", 128, True),
    ("recording upload force critical max files", "recording_upload_force_critical_max_files_per_window", 4, True),
    ("health upload interval", "health_upload_interval_ms", 30 * 60 * 1000, True),
    ("investigation upload interval", "investigation_upload_interval_ms", 30 * 60 * 1000, True),
    ("Agent Face sync interval", "agent_face_sync_interval_ms", 30 * 60 * 1000, True),
    ("Agent Face render interval", "agent_face_render_interval_ms", 60 * 1000, True),
    ("main activity refresh interval", "main_activity_refresh_ms", 60 * 1000, True),
    ("startup recording upload", "startup_recording_upload_enabled", True, True),
    ("startup health upload", "startup_health_upload_enabled", True, True),
    ("startup Agent Face sync", "startup_agent_face_sync_enabled", True, True),
    ("startup battery telemetry", "startup_battery_telemetry_enabled", True, True),
    ("battery telemetry interval", "battery_telemetry_interval_ms", 60 * 60 * 1000, True),
    ("mic health check interval", "mic_health_check_interval_ms", 15 * 1000, True),
    ("mic heartbeat interval", "mic_heartbeat_interval_ms", 5 * 60 * 1000, True),
    ("routine maintenance interval", "routine_maintenance_interval_ms", 5 * 60 * 1000, True),
    ("status snapshot interval", "status_snapshot_interval_ms", 15 * 60 * 1000, True),
    ("audio progress log interval", "audio_progress_log_interval_ms", 30 * 60 * 1000, True),
    ("watchdog healthy restart interval", "watchdog_healthy_restart_interval_ms", 10 * 60 * 1000, True),
    ("watchdog immediate restart delay", "watchdog_immediate_restart_delay_ms", 15 * 1000, True),
    ("health presentation min refresh", "health_presentation_refresh_min_ms", 60 * 1000, True),
    ("health presentation keepalive", "health_presentation_refresh_keepalive_ms", 15 * 60 * 1000, True),
    ("heart-rate complication min refresh", "heart_rate_complication_refresh_min_ms", 60 * 1000, True),
    (
        "heart-rate complication keepalive",
        "heart_rate_complication_refresh_keepalive_ms",
        15 * 60 * 1000,
        True,
    ),
    ("dynamic-face event interval", "dynamic_face_event_emit_interval_ms", 15 * 60 * 1000, True),
    ("complication event interval", "complication_event_emit_interval_ms", 15 * 60 * 1000, True),
    ("stress event interval", "stress_event_emit_interval_ms", 5 * 60 * 1000, True),
    ("stress event keepalive", "stress_event_keepalive_interval_ms", 15 * 60 * 1000, True),
    ("continuous Health Services measure", "continuous_health_services_measure_enabled", False, True),
    ("raw heart-rate fallback", "raw_heart_rate_sensor_fallback_enabled", False, True),
    ("raw heartbeat HRV", "raw_heartbeat_hrv_enabled", False, True),
    (
        "Samsung HEART_RATE_CONTINUOUS HRV",
        "samsung_heart_rate_continuous_hrv_enabled",
        True,
        True,
    ),
    (
        "Samsung EDA continuous tracking",
        "samsung_eda_continuous_tracking_enabled",
        False,
        True,
    ),
    (
        "continuous Samsung Health Sensor tracking",
        "continuous_samsung_health_sensor_tracking_enabled",
        True,
        True,
    ),
    (
        "Samsung HEART_RATE_CONTINUOUS HRV emit interval",
        "samsung_heart_rate_continuous_hrv_emit_interval_ms",
        5 * 60 * 1000,
        True,
    ),
    (
        "Samsung HEART_RATE_CONTINUOUS diagnostic interval",
        "samsung_heart_rate_continuous_diagnostic_interval_ms",
        5 * 60 * 1000,
        True,
    ),
    ("passive heart-rate", "passive_heart_rate_enabled", True, True),
    ("passive user activity", "passive_user_activity_enabled", True, True),
    ("passive activity min update interval", "passive_activity_min_update_interval_ms", 15 * 60 * 1000, True),
    (
        "rejected activity diagnostic min interval",
        "rejected_activity_diagnostic_min_interval_ms",
        30 * 60 * 1000,
        True,
    ),
    ("passive daily metrics", "passive_daily_metrics_enabled", True, True),
)


def finite_number(value: Any) -> float | None:
    if isinstance(value, bool):
        return None
    if isinstance(value, (int, float)) and math.isfinite(value):
        return float(value)
    return None


def finite_int(value: Any) -> int | None:
    number = finite_number(value)
    if number is None:
        return None
    return int(number)


def bool_value(value: Any) -> bool | None:
    if isinstance(value, bool):
        return value
    return None


def clean_string(value: Any) -> str | None:
    if not isinstance(value, str):
        return None
    stripped = value.strip()
    return stripped or None


def clean_string_list(value: Any) -> list[str]:
    if isinstance(value, list):
        return [item for item in (clean_string(item) for item in value) if item is not None]
    text = clean_string(value)
    return [text] if text is not None else []


def dict_value(value: Any) -> dict[str, Any]:
    return value if isinstance(value, dict) else {}


def list_value(value: Any) -> list[Any]:
    return value if isinstance(value, list) else []


def agent_face_payload_compaction_expected_for(
    summary: dict[str, Any],
    top_event_type_bytes: list[Any],
    compacted_rows: int,
) -> bool:
    if compacted_rows > 0:
        return True
    for field in ("event_rates_per_hour", "event_bytes_by_type", "event_bytes_per_hour"):
        values = dict_value(summary.get(field))
        if any(
            (finite_number(values.get(event_type)) or 0.0) > 0.0
            for event_type in AGENT_FACE_PAYLOAD_COMPACTION_EVENT_TYPES
        ):
            return True
    for item in list_value(summary.get("top_event_types")) + top_event_type_bytes:
        row = dict_value(item)
        if clean_string(row.get("type")) in AGENT_FACE_PAYLOAD_COMPACTION_EVENT_TYPES:
            return True
    return False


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


def package_versions_summary(
    *,
    rows: int,
    app_version_names: Counter[str],
    app_version_codes: Counter[str],
    watchface_version_names: Counter[str],
    watchface_version_codes: Counter[str],
    watchface_version_aligned_true: int,
    watchface_version_aligned_false: int,
    latest: dict[str, Any],
) -> dict[str, Any]:
    expected = expected_package_versions_from_repo()
    app_expected = dict_value(expected.get("app"))
    watchface_expected = dict_value(expected.get("watchface"))
    expected_app_name = clean_string(app_expected.get("version_name"))
    expected_app_code = finite_int(app_expected.get("version_code"))
    expected_watchface_name = clean_string(watchface_expected.get("version_name"))
    expected_watchface_code = finite_int(watchface_expected.get("version_code"))
    latest_app_name = clean_string(latest.get("app_version_name"))
    latest_app_code = finite_int(latest.get("app_version_code"))
    latest_watchface_name = clean_string(latest.get("watchface_version_name"))
    latest_watchface_code = finite_int(latest.get("watchface_version_code"))
    latest_aligned_flag = bool_value(latest.get("watchface_version_aligned"))
    app_current = (
        latest_app_name is not None
        and expected_app_name is not None
        and latest_app_name == expected_app_name
        and latest_app_code is not None
        and expected_app_code is not None
        and latest_app_code == expected_app_code
    )
    watchface_current = (
        latest_watchface_name is not None
        and expected_watchface_name is not None
        and latest_watchface_name == expected_watchface_name
        and latest_watchface_code is not None
        and expected_watchface_code is not None
        and latest_watchface_code == expected_watchface_code
    )
    app_watchface_aligned = (
        latest_aligned_flag is True
        and latest_app_name is not None
        and latest_watchface_name is not None
        and latest_app_name == latest_watchface_name
        and latest_app_code is not None
        and latest_watchface_code is not None
        and latest_app_code == latest_watchface_code
    )
    blockers: list[str] = []
    if rows <= 0:
        blockers.append("package_version_rows_missing")
    if latest_app_name is None:
        blockers.append("app_version_name_missing")
    if latest_app_code is None:
        blockers.append("app_version_code_missing")
    if latest_watchface_name is None:
        blockers.append("watchface_version_name_missing")
    if latest_watchface_code is None:
        blockers.append("watchface_version_code_missing")
    if latest_aligned_flag is not True:
        blockers.append("watchface_version_aligned_missing_or_false")
    if expected_app_name is None or expected_app_code is None:
        blockers.append("expected_app_version_unreadable")
    if expected_watchface_name is None or expected_watchface_code is None:
        blockers.append("expected_watchface_version_unreadable")
    if (
        latest_app_name is not None
        and expected_app_name is not None
        and latest_app_name != expected_app_name
    ):
        blockers.append(f"app_version_name_stale:{latest_app_name}!={expected_app_name}")
    if (
        latest_app_code is not None
        and expected_app_code is not None
        and latest_app_code != expected_app_code
    ):
        blockers.append(f"app_version_code_stale:{latest_app_code}!={expected_app_code}")
    if (
        latest_watchface_name is not None
        and expected_watchface_name is not None
        and latest_watchface_name != expected_watchface_name
    ):
        blockers.append(
            f"watchface_version_name_stale:{latest_watchface_name}!={expected_watchface_name}"
        )
    if (
        latest_watchface_code is not None
        and expected_watchface_code is not None
        and latest_watchface_code != expected_watchface_code
    ):
        blockers.append(
            f"watchface_version_code_stale:{latest_watchface_code}!={expected_watchface_code}"
        )
    if not app_watchface_aligned:
        blockers.append("app_watchface_version_misaligned")
    current = rows > 0 and app_current and watchface_current and app_watchface_aligned and not blockers
    return {
        "status": "pass" if current else "fail",
        "rows": rows,
        "current": current,
        "package_versions_current": current,
        "app_current": app_current,
        "watchface_current": watchface_current,
        "app_watchface_version_aligned": app_watchface_aligned,
        "blockers": blockers,
        "latest": latest,
        "expected": expected,
        "observed_counts": {
            "app_version_names": dict(app_version_names.most_common()),
            "app_version_codes": dict(app_version_codes.most_common()),
            "watchface_version_names": dict(watchface_version_names.most_common()),
            "watchface_version_codes": dict(watchface_version_codes.most_common()),
            "watchface_version_aligned_true": watchface_version_aligned_true,
            "watchface_version_aligned_false": watchface_version_aligned_false,
        },
    }


def normalized_drive_manifest_kind(value: Any) -> str | None:
    text = clean_string(value)
    if text is None:
        return None
    return DRIVE_MANIFEST_KIND_ALIASES.get(text, text)


def normalized_text(value: Any) -> str:
    text = clean_string(value)
    return text.upper() if text is not None else ""


def string_contains_any(value: Any, needles: tuple[str, ...]) -> bool:
    haystack = normalized_text(value)
    return any(needle in haystack for needle in needles)


def is_biking_label(value: Any) -> bool:
    return string_contains_any(value, ("BIK", "CYCL"))


def activity_contradicts_cycling(value: Any) -> bool:
    return string_contains_any(
        value,
        (
            "WALK",
            "RUN",
            "FOOT",
            "STAIR",
            "VEHICLE",
            "DRIV",
            "CAR",
            "BUS",
            "TRAIN",
            "TRANSIT",
            "STILL",
            "ASLEEP",
        ),
    )


def activity_supports_ride_like_energy(row: dict[str, Any], timestamp: int | None) -> bool:
    activity_at_ms = finite_int(row.get("activity_at_ms"))
    if not is_fresh_at(activity_at_ms, timestamp, MOVEMENT_CONTEXT_MS):
        return False
    activity_state = clean_string(row.get("activity_state"))
    if activity_state is None or activity_contradicts_cycling(activity_state):
        return False
    return string_contains_any(activity_state, ("ACTIVE", "BIK", "CYCL"))


def is_fresh_at(at_ms: int | None, now_ms: int | None, window_ms: int) -> bool:
    if at_ms is None or now_ms is None:
        return False
    age_ms = now_ms - at_ms
    return at_ms > 0 and 0 <= age_ms <= window_ms


def is_fresh_movement_rate_at(row: dict[str, Any], key: str, now_ms: int | None) -> bool:
    timestamp = finite_int(row.get(f"{key}_at_ms"))
    if timestamp is None:
        timestamp = finite_int(row.get("movement_at_ms"))
    return is_fresh_at(timestamp, now_ms, MOVEMENT_RATE_CONTEXT_MS)


def fresh_activity_contradicts_cycling(row: dict[str, Any], timestamp: int | None) -> bool:
    activity_at_ms = finite_int(row.get("activity_at_ms"))
    return (
        is_fresh_at(activity_at_ms, timestamp, MOVEMENT_CONTEXT_MS)
        and activity_contradicts_cycling(row.get("activity_state"))
    )


def accepted_sample_quality(value: Any) -> bool:
    text = clean_string(value)
    if text is None:
        return True
    normalized = text.lower()
    return normalized == "accepted" or normalized.startswith("accepted_")


def plausible_heart_rate_bpm(value: Any) -> float | None:
    bpm = finite_number(value)
    if bpm is None or bpm < 35.0 or bpm > 220.0:
        return None
    return bpm


def plausible_steps_per_min(value: Any) -> float | None:
    rate = finite_number(value)
    if rate is None or rate < 0.0 or rate > MAX_DAILY_STEPS_PER_MIN:
        return None
    return rate


def plausible_distance_m_per_min(value: Any) -> float | None:
    rate = finite_number(value)
    if rate is None or rate < MIN_MOVEMENT_DISTANCE_M_PER_MIN or rate > MAX_DAILY_DISTANCE_M_PER_MIN:
        return None
    return rate


def plausible_calories_per_min(value: Any) -> float | None:
    rate = finite_number(value)
    if rate is None or rate < MIN_MOVEMENT_CALORIES_PER_MIN or rate > MAX_DAILY_CALORIES_PER_MIN:
        return None
    return rate


def row_heart_rate_for_cycling(row: dict[str, Any], timestamp: int | None) -> float | None:
    if not accepted_sample_quality(row.get("heart_rate_sample_quality")):
        return None
    bpm = plausible_heart_rate_bpm(row.get("heart_rate_bpm"))
    if bpm is None:
        return None
    heart_rate_at_ms = finite_int(row.get("heart_rate_at_ms"))
    if heart_rate_at_ms is None and timestamp is not None:
        heart_rate_at_ms = timestamp
    if not is_fresh_at(heart_rate_at_ms, timestamp, HEART_RATE_FRESH_MS):
        return None
    return round(bpm)


def row_inferred_cycling_candidate(row: dict[str, Any], timestamp: int | None) -> bool:
    if timestamp is None:
        return False
    if fresh_activity_contradicts_cycling(row, timestamp):
        return False
    display_bpm = row_heart_rate_for_cycling(row, timestamp)
    if display_bpm is None or display_bpm < INFERRED_CYCLING_MIN_HEART_RATE_BPM:
        return False
    distance = plausible_distance_m_per_min(row.get("distance_m_per_min"))
    if distance is not None and not is_fresh_movement_rate_at(row, "distance_m_per_min", timestamp):
        distance = None
    distance_matches = (
        distance is not None
        and INFERRED_CYCLING_MIN_DISTANCE_M_PER_MIN <= distance <= INFERRED_CYCLING_MAX_DISTANCE_M_PER_MIN
    )
    steps = plausible_steps_per_min(row.get("steps_per_min"))
    if steps is not None and not is_fresh_movement_rate_at(row, "steps_per_min", timestamp):
        steps = None
    if steps is not None and steps > INFERRED_CYCLING_MAX_STEPS_PER_MIN:
        return False
    calories = plausible_calories_per_min(row.get("calories_per_min"))
    if calories is not None and not is_fresh_movement_rate_at(row, "calories_per_min", timestamp):
        calories = None
    if distance_matches:
        return True
    return (
        calories is not None
        and calories >= INFERRED_CYCLING_MIN_CALORIES_PER_MIN_WITHOUT_DISTANCE
        and (steps is not None or activity_supports_ride_like_energy(row, timestamp))
    )


def row_text_values(row: dict[str, Any], keys: tuple[str, ...]) -> list[str]:
    values: list[str] = []
    for key in keys:
        values.extend(clean_string_list(row.get(key)))
    return values


def operational_primary_modes(row: dict[str, Any]) -> list[str]:
    modes: list[str] = []
    for key in ("dynamic_face_mode", "complication_mode"):
        mode = clean_string(row.get(key))
        if mode in WATCHFACE_OPERATIONAL_PRIMARY_MODES:
            modes.append(f"{key}:{mode}")
    return modes


def operational_primary_text_fields(row: dict[str, Any]) -> list[str]:
    fields: list[str] = []
    for key in WATCHFACE_OPERATIONAL_PRIMARY_TEXT_FIELDS:
        values = row_text_values(row, (key,))
        if any(operational_primary_text(value) for value in values):
            fields.append(key)
    return fields


def operational_primary_text(value: str) -> bool:
    return any(pattern.search(value) for pattern in WATCHFACE_OPERATIONAL_PRIMARY_TEXT_PATTERNS)


def battery_profile_value(value: Any, expected: Any) -> Any:
    if isinstance(expected, bool):
        return bool_value(value)
    if isinstance(expected, int):
        return finite_int(value)
    if isinstance(expected, float):
        return finite_number(value)
    if isinstance(expected, str):
        return clean_string(value)
    return None


def battery_profile_count_key(value: Any) -> str:
    if isinstance(value, bool):
        return str(value).lower()
    return str(value)


def battery_profile_values_match(current: Any, expected: Any) -> bool:
    if isinstance(expected, float):
        return isinstance(current, (int, float)) and math.isclose(
            float(current),
            expected,
            rel_tol=0.0,
            abs_tol=0.000001,
        )
    return current == expected


def battery_profile_message_value(value: Any) -> str:
    if isinstance(value, bool):
        return str(value).lower()
    return str(value)


def field_proof_failure_messages(summary: dict[str, Any]) -> list[str]:
    field_proof = dict_value(summary.get("field_proof"))
    validation = agent_field_proof_contract.validate_export_field_proof_status(field_proof)
    if validation.get("status") == "pass":
        return []

    result: list[str] = []
    for issue in list_value(validation.get("shape_issues")):
        result.append(f"field proof shape invalid: {issue}")

    requirements_by_id = dict_value(field_proof.get("requirements_by_id"))
    for requirement_id in list_value(validation.get("failing_requirement_ids")):
        requirement = dict_value(requirements_by_id.get(requirement_id))
        blockers = list_value(requirement.get("blockers"))
        suffix = ": " + ",".join(str(item) for item in blockers) if blockers else ""
        result.append(f"field proof requirement failed: {requirement_id}{suffix}")
    for requirement_id in list_value(validation.get("warning_requirement_ids")):
        requirement = dict_value(requirements_by_id.get(requirement_id))
        warnings = list_value(requirement.get("warnings"))
        suffix = ": " + ",".join(str(item) for item in warnings) if warnings else ""
        result.append(f"field proof requirement warned: {requirement_id}{suffix}")
    return result


def readiness_assessment(summary: dict[str, Any]) -> dict[str, Any]:
    blockers: list[str] = []
    warnings: list[str] = []

    if summary.get("parse_error_count", 0) > 0:
        blockers.append("jsonl_parse_errors")

    battery = summary["battery"]
    if battery["observed_drain_percent_per_hour"] is None:
        warnings.append("battery_drain_not_observed")
    elif not battery["meets_16h_target"]:
        blockers.append("battery_runtime_below_16h")

    audio = summary["audio"]
    if audio["latest_chunk_duration_ms"] != audio["expected_chunk_duration_ms"]:
        blockers.append("audio_chunk_duration_not_16h_profile")
    if audio["latest_audio_read_buffer_ms"] != audio["expected_audio_read_buffer_ms"]:
        blockers.append("audio_read_buffer_not_16h_profile")
    if audio["latest_sample_rate_hz"] != audio["expected_sample_rate_hz"]:
        blockers.append("audio_sample_rate_unexpected")
    if audio["latest_aac_bit_rate_bps"] != audio["expected_aac_bit_rate_bps"]:
        blockers.append("audio_aac_bitrate_unexpected")

    mic = summary["mic"]
    if not mic["healthy"]:
        blockers.append("mic_not_continuously_healthy")

    profile = summary["battery_profile"]["latest"]
    if not profile:
        warnings.append("battery_profile_telemetry_missing")

    dynamic = summary["dynamic"]
    if dynamic["health_snapshot_periodic_rows"] == 0:
        warnings.append("periodic_health_snapshot_missing")
    if dynamic["health_snapshot_startup_rows"] == 0:
        warnings.append("startup_health_snapshot_missing")
    if dynamic["dynamic_face_rows"] == 0:
        warnings.append("dynamic_face_audit_missing")
    if dynamic["complication_insight_rows"] == 0:
        warnings.append("complication_audit_missing")

    drive = summary["drive"]
    if drive["diagnostic_rows"] == 0:
        warnings.append("drive_operation_diagnostics_missing")
    if drive["account_rows"] == 0:
        warnings.append("drive_account_identity_missing")
    if drive["manifest_rows"] == 0:
        warnings.append("drive_manifest_evidence_missing")
    elif drive["manifest_verified_true"] == 0:
        blockers.append("drive_manifest_verified_upload_missing")
    if drive["health_failed_paths"]:
        warnings.append("health_upload_failures_seen")

    executor = summary["agent_executor"]
    if executor["rows"] == 0:
        warnings.append("agent_executor_evidence_missing")
    elif executor["authority_true"] == 0:
        blockers.append("agent_executor_authority_missing")
    trace = summary.get("watchface_decision_trace", {})
    if dynamic["dynamic_face_rows"] > 0 and trace.get("dynamic_face_rows", 0) == 0:
        warnings.append("watchface_decision_trace_dynamic_face_missing")
    if dynamic["complication_insight_rows"] > 0 and trace.get("complication_insight_rows", 0) == 0:
        warnings.append("watchface_decision_trace_complication_missing")
    if trace.get("rows", 0) > 0 and trace.get("authority_true", 0) == 0:
        warnings.append("watchface_decision_trace_authority_missing")
    for issue in agent_watchface_trace.contract_issues(trace):
        warnings.append(f"watchface_decision_trace_{issue}")

    movement = summary["movement"]
    if movement["rows"] == 0:
        warnings.append("movement_evidence_missing")
    if (
        movement["steps_per_min"]["count"] == 0
        and movement["distance_m_per_min"]["count"] == 0
        and movement["calories_per_min"]["count"] == 0
    ):
        if movement.get("observed_rate_rows", 0) > 0:
            warnings.append("movement_rate_evidence_observed_only")
        else:
            warnings.append("movement_rate_evidence_missing")

    hrv = summary["hrv"]
    samsung = summary["samsung"]
    samsung_watch_bundle = any(
        "Samsung" in name for name in summary.get("watch_models", {})
    ) or any(
        samsung[key] > 0
        for key in (
            "sdk_audited_rows",
            "sdk_available_rows",
            "platform_connected_rows",
            "ibi_supported_rows",
            "heart_rate_tracker_started_rows",
            "heart_rate_continuous_rows",
        )
    )
    if samsung_watch_bundle:
        if not samsung["heart_rate_tracker_started"]:
            blockers.append("samsung_heart_rate_continuous_tracker_not_started")
        if samsung["heart_rate_continuous_ibi_packet_rows"] == 0:
            blockers.append("samsung_ibi_packets_missing")
        if hrv["accepted_rows"] == 0:
            blockers.append("accepted_hrv_missing")
    elif hrv["accepted_rows"] == 0:
        warnings.append("hrv_not_available_in_bundle")

    stress = summary["stress"]
    if stress["rows"] == 0:
        warnings.append("stress_rows_missing")
    elif stress["score"]["count"] == 0:
        warnings.append("stress_scores_missing")
    if stress["hrv_scored_component_rows"] == 0:
        warnings.append("stress_hrv_scored_component_missing")
    if stress["model_versions"] and "clawhark-stress-v15" not in stress["model_versions"]:
        warnings.append("stress_model_not_current")

    event_rate = summary.get("event_rate_per_hour_exact")
    if event_rate is not None and event_rate > WATCH5_16H_SOAK_MAX_HEALTH_EVENTS_PER_HOUR:
        warnings.append("health_jsonl_churn_above_watch5_soak_limit")

    duration = summary.get("duration_hours")
    all_day_duration_proven = duration is not None and duration >= WATCH5_16H_SOAK_MIN_HOURS
    if not all_day_duration_proven:
        warnings.append("duration_below_16h_soak")

    return {
        "all_day_ready": not blockers and all_day_duration_proven,
        "watch5_hrv_ready": (
            samsung["heart_rate_tracker_started"]
            and samsung["heart_rate_continuous_ibi_packet_rows"] > 0
            and hrv["accepted_rows"] > 0
        ),
        "blockers": blockers,
        "warnings": warnings,
    }


SAMSUNG_HEART_RATE_CONTINUOUS_RUNTIME_KEYS = (
    "samsung_heart_rate_continuous_at_ms",
    "samsung_heart_rate_continuous_raw_timestamp",
    "samsung_heart_rate_continuous_timestamp_mode",
    "samsung_heart_rate_continuous_capture_reason",
    "samsung_heart_rate_continuous_samples_seen",
    "samsung_heart_rate_continuous_ibi_samples_seen",
    "samsung_heart_rate_continuous_heart_rate_bpm",
    "samsung_heart_rate_continuous_heart_rate_status",
    "samsung_heart_rate_continuous_heart_rate_status_label",
    "samsung_heart_rate_continuous_ibi_ms",
    "samsung_heart_rate_continuous_ibi_status",
    "samsung_heart_rate_continuous_ibi_count",
    "samsung_heart_rate_continuous_ibi_status_count",
    "samsung_heart_rate_continuous_clean_ibi_count",
    "samsung_heart_rate_continuous_low_confidence_ibi_count",
    "samsung_heart_rate_continuous_non_positive_ibi_count",
    "samsung_heart_rate_continuous_ibi_status_mismatch",
)


def has_samsung_heart_rate_continuous_runtime_evidence(row: dict[str, Any]) -> bool:
    return any(key in row for key in SAMSUNG_HEART_RATE_CONTINUOUS_RUNTIME_KEYS)


def has_fresh_samsung_heart_rate_continuous_runtime_evidence(
    row: dict[str, Any],
    timestamp: int | None,
) -> bool:
    if timestamp is None:
        return False
    if not has_samsung_heart_rate_continuous_runtime_evidence(row):
        return False
    stream_at_ms = finite_int(row.get("samsung_heart_rate_continuous_at_ms"))
    if stream_at_ms is None:
        return False
    return 0 <= timestamp - stream_at_ms <= SAMSUNG_CONTINUOUS_STREAM_FRESH_MS


def has_scored_stress_hrv_component(
    hrv_score: float | int | None,
    primary_driver: str | None,
    drivers: list[str],
) -> bool:
    if hrv_score is not None:
        return True
    driver_tokens = [driver.lower() for driver in drivers]
    if primary_driver:
        driver_tokens.append(primary_driver.lower())
    scored_prefixes = (
        "hrv_below_",
        "hrv_above_",
        "hrv_recent_",
        "hrv_1m_avg_",
        "hrv_5m_avg_",
        "hrv_trend_",
        "hrv_sdnn_",
        "hrv_pnn50_",
        "hrv_only_mature_sustained_signal",
        "stress_signals_mixed_hrv_high",
        "stress_signals_aligned_",
    )
    return any(token.startswith(scored_prefixes) for token in driver_tokens)


def jsonl_files(root: Path) -> list[Path]:
    candidates = [
        path
        for path in root.rglob("*.jsonl")
        if path.name != "diagnostic_ledger.jsonl" and ".partial" not in path.name
    ]
    return sorted(set(candidates))


def file_sha256(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as handle:
        for chunk in iter(lambda: handle.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def diagnostic_segment_files(root: Path) -> list[Path]:
    return sorted(
        path
        for path in root.rglob("*.log.gz")
        if path.is_file() and ".partial" not in path.name
    )


def parse_segment_marker(line: bytes, prefix: bytes) -> dict[str, Any] | None:
    if not line.startswith(prefix):
        return None
    try:
        value = json.loads(line[len(prefix):].decode("utf-8"))
    except (UnicodeDecodeError, json.JSONDecodeError):
        return None
    return value if isinstance(value, dict) else None


DIAGNOSTIC_LOG_LINE_RE = re.compile(
    r"^(?P<timestamp>\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2}\.\d{3}) "
    r"(?P<level>[A-Z])/(?P<tag>[^:]+): (?P<message>.*)$"
)
DIAGNOSTIC_TIMELINE_KEYWORDS: dict[str, tuple[str, ...]] = {
    "battery": ("battery", "charging", "drain"),
    "microphone": ("microphone", "mic ", "mic-", "audiorecord", "audio record"),
    "codec": ("aac", "codec", "muxer", "encoding", "encoded"),
    "upload": ("upload", "drive", "network", "backoff"),
    "health": ("health", "samsung", "heart rate", "hrv", "stress"),
    "foreground_service": ("foreground", "fgs", "startforeground", "service start denied"),
    "recovery": ("recovery", "recover", "rearm", "watchdog", "restart", "latched"),
}


def diagnostic_timeline_categories(value: str) -> list[str]:
    normalized = value.lower()
    return [
        category
        for category, keywords in DIAGNOSTIC_TIMELINE_KEYWORDS.items()
        if any(keyword in normalized for keyword in keywords)
    ]


def analyze_diagnostic_segments(root: Path) -> dict[str, Any]:
    """Deduplicate immutable logs and verify their internal and cross-segment chains."""
    candidates = diagnostic_segment_files(root)
    by_hash: dict[str, list[Path]] = {}
    hashing_errors: list[str] = []
    for path in candidates:
        try:
            by_hash.setdefault(file_sha256(path), []).append(path)
        except OSError as exc:
            hashing_errors.append(f"{path}: {type(exc).__name__}")

    segments: list[dict[str, Any]] = []
    parse_errors = list(hashing_errors)
    legacy_segments = 0
    ledger_events: list[dict[str, Any]] = []
    timeline_counts: Counter[str] = Counter()
    timeline_items: dict[str, list[dict[str, Any]]] = {
        category: [] for category in DIAGNOSTIC_TIMELINE_KEYWORDS
    }
    for payload_sha256, paths in sorted(by_hash.items(), key=lambda item: str(item[1][0])):
        path = paths[0]
        try:
            payload = gzip.decompress(path.read_bytes())
        except (OSError, EOFError) as exc:
            parse_errors.append(f"{path}: invalid gzip: {type(exc).__name__}")
            continue
        lines = payload.splitlines(keepends=True)
        markers: list[tuple[int, dict[str, Any]]] = []
        for index, line in enumerate(lines):
            decoded_line = line.decode("utf-8", errors="replace").rstrip("\r\n")
            marker = parse_segment_marker(line.rstrip(b"\r\n"), b"# CLAWHARK_SEGMENT ")
            if marker is not None:
                markers.append((index, marker))
            ledger = parse_segment_marker(line.rstrip(b"\r\n"), b"# CLAWHARK_LEDGER ")
            if ledger is not None:
                ledger_events.append(ledger)
            match = DIAGNOSTIC_LOG_LINE_RE.match(decoded_line)
            if match is not None:
                message = match.group("message")
                categories = diagnostic_timeline_categories(
                    f"{match.group('tag')} {message}"
                )
                for category in categories:
                    timeline_counts[category] += 1
                    if len(timeline_items[category]) < 500:
                        timeline_items[category].append(
                            {
                                "timestamp": match.group("timestamp"),
                                "level": match.group("level"),
                                "tag": match.group("tag"),
                                "message": message[:500],
                                "segment_sha256": payload_sha256,
                            }
                        )
        header_pair = next(
            ((index, marker) for index, marker in markers if marker.get("type") == "segment_header"),
            None,
        )
        footer_pair = next(
            (
                (index, marker)
                for index, marker in reversed(markers)
                if marker.get("type") == "segment_footer"
            ),
            None,
        )
        recovered = any(marker.get("type") == "crash_recovery_footer" for _, marker in markers)
        if header_pair is None:
            legacy_segments += 1
            continue
        header_index, header = header_pair
        content_hash_valid: bool | None = None
        footer: dict[str, Any] | None = None
        if footer_pair is not None:
            footer_index, footer = footer_pair
            declared_content_sha = footer.get("content_sha256")
            content_before_footer = b"".join(lines[:footer_index])
            actual_content_sha = hashlib.sha256(content_before_footer).hexdigest()
            content_hash_valid = declared_content_sha == actual_content_sha
        segment = {
            "path": str(path),
            "file_name": path.name,
            "payload_sha256": payload_sha256,
            "duplicate_paths": [str(item) for item in paths[1:]],
            "session_id": header.get("session_id"),
            "process_id": header.get("process_id"),
            "sequence": finite_int(header.get("sequence")),
            "started_at_ms": finite_int(header.get("started_at_ms")),
            "previous_segment_sha256": clean_string(header.get("previous_segment_sha256")),
            "first_event_at_ms": finite_int((footer or {}).get("first_event_at_ms")),
            "last_event_at_ms": finite_int((footer or {}).get("last_event_at_ms")),
            "sealed_at_ms": finite_int((footer or {}).get("sealed_at_ms")),
            "dropped_writes": finite_int((footer or {}).get("dropped_writes")) or 0,
            "content_hash_valid": content_hash_valid,
            "recovered_after_crash": recovered,
            "has_footer": footer is not None,
        }
        if header_index != 0:
            parse_errors.append(f"{path}: segment header is not first line")
        segments.append(segment)

    standalone_ledger_files = sorted(root.rglob("diagnostic_ledger.jsonl"))
    for path in standalone_ledger_files:
        try:
            for line_number, line in enumerate(path.read_text(encoding="utf-8").splitlines(), 1):
                if not line.strip():
                    continue
                value = json.loads(line)
                if isinstance(value, dict):
                    ledger_events.append(value)
                else:
                    parse_errors.append(f"{path}:{line_number}: ledger row is not an object")
        except (OSError, UnicodeDecodeError, json.JSONDecodeError) as exc:
            parse_errors.append(f"{path}: invalid ledger: {type(exc).__name__}")

    # Embedded and standalone ledger copies are intentionally redundant.
    unique_ledger: dict[str, dict[str, Any]] = {}
    for event in ledger_events:
        encoded = json.dumps(event, sort_keys=True, separators=(",", ":"))
        unique_ledger[hashlib.sha256(encoded.encode("utf-8")).hexdigest()] = event
    ledger_events = list(unique_ledger.values())
    for event in ledger_events:
        event_name = clean_string(event.get("event")) or "ledger_event"
        details = event.get("details") if isinstance(event.get("details"), dict) else {}
        categories = diagnostic_timeline_categories(
            event_name + " " + json.dumps(details, sort_keys=True)
        )
        for category in categories:
            timeline_counts[category] += 1
            if len(timeline_items[category]) < 500:
                timeline_items[category].append(
                    {
                        "timestamp_ms": finite_int(event.get("timestamp_ms")),
                        "level": "EVIDENCE",
                        "event": event_name,
                        "details": details,
                    }
                )

    missing_sequences: list[dict[str, Any]] = []
    chain_breaks: list[dict[str, Any]] = []
    sessions: dict[tuple[str, int], list[dict[str, Any]]] = {}
    for segment in segments:
        session_id = clean_string(segment.get("session_id"))
        process_id = finite_int(segment.get("process_id"))
        sequence = finite_int(segment.get("sequence"))
        if session_id is None or process_id is None or sequence is None:
            parse_errors.append(f"{segment['path']}: incomplete segment identity")
            continue
        sessions.setdefault((session_id, process_id), []).append(segment)
    for (session_id, process_id), items in sorted(sessions.items()):
        items.sort(key=lambda item: item["sequence"])
        for previous, current in zip(items, items[1:]):
            expected_sequence = previous["sequence"] + 1
            if current["sequence"] != expected_sequence:
                missing_sequences.append(
                    {
                        "session_id": session_id,
                        "process_id": process_id,
                        "after_sequence": previous["sequence"],
                        "before_sequence": current["sequence"],
                    }
                )
                continue
            if current.get("previous_segment_sha256") != previous.get("payload_sha256"):
                chain_breaks.append(
                    {
                        "session_id": session_id,
                        "process_id": process_id,
                        "sequence": current["sequence"],
                        "expected_previous_sha256": previous.get("payload_sha256"),
                        "actual_previous_sha256": current.get("previous_segment_sha256"),
                    }
                )

    invalid_content_hashes = [
        segment["path"] for segment in segments if segment.get("content_hash_valid") is False
    ]
    unsealed_segments = [
        segment["path"]
        for segment in segments
        if not segment.get("has_footer") and not segment.get("recovered_after_crash")
    ]
    open_segments = [str(path) for path in root.rglob("*.open") if path.is_file()]
    dropped_writes = sum(int(segment.get("dropped_writes") or 0) for segment in segments)
    eviction_events = [event for event in ledger_events if event.get("event") == "segment_evicted_for_quota"]
    upload_ack_events = [event for event in ledger_events if event.get("event") == "segment_upload_verified"]
    crash_recovery_events = [event for event in ledger_events if event.get("event") == "segment_crash_recovered"]
    duplicate_groups = [
        {"sha256": digest, "paths": [str(path) for path in paths]}
        for digest, paths in sorted(by_hash.items())
        if len(paths) > 1
    ]
    complete = bool(segments) and not any(
        (
            parse_errors,
            missing_sequences,
            chain_breaks,
            invalid_content_hashes,
            unsealed_segments,
            open_segments,
            dropped_writes,
        )
    )
    return {
        "candidate_files": len(candidates),
        "unique_segments": len(segments),
        "legacy_segments": legacy_segments,
        "duplicate_segment_files": sum(len(group["paths"]) - 1 for group in duplicate_groups),
        "duplicate_groups": duplicate_groups,
        "sessions": len(sessions),
        "parse_errors": parse_errors,
        "missing_sequences": missing_sequences,
        "chain_breaks": chain_breaks,
        "invalid_content_hashes": invalid_content_hashes,
        "unsealed_segments": unsealed_segments,
        "open_segments": open_segments,
        "dropped_writes": dropped_writes,
        "evicted_intervals": eviction_events,
        "upload_acknowledgements": len(upload_ack_events),
        "crash_recoveries": len(crash_recovery_events),
        "timelines": {
            category: {
                "event_count": timeline_counts.get(category, 0),
                "items": items,
                "truncated": timeline_counts.get(category, 0) > len(items),
            }
            for category, items in timeline_items.items()
        },
        "first_timestamp_ms": min(
            (value for segment in segments for value in [segment.get("first_event_at_ms")] if value),
            default=None,
        ),
        "last_timestamp_ms": max(
            (value for segment in segments for value in [segment.get("last_event_at_ms")] if value),
            default=None,
        ),
        "complete": complete,
    }


def analyze_drive_root(root: Path, export_end_ms: int | None) -> dict[str, Any]:
    drive_root = root / DRIVE_ROOT_DIR_NAME
    drive_root_search = analyze_drive_root_search(root)
    result: dict[str, Any] = {
        "present": drive_root.is_dir(),
        "drive_root_search": drive_root_search,
        "drive_root_search_present": bool(drive_root_search.get("present")),
        "drive_root_duplicate_names": drive_root_search.get("duplicate_names", []),
        "drive_root_duplicate_name_count": drive_root_search.get("duplicate_name_count", 0),
        "agent_face_json_drive_search_count": drive_root_search.get("agent_face_json_count", 0),
        "latest_agent_face_json_drive_file_id": drive_root_search.get("latest_agent_face_json_file_id"),
        "latest_agent_face_json_drive_modified_time": drive_root_search.get(
            "latest_agent_face_json_modified_time"
        ),
        "latest_agent_face_json_drive_size_bytes": drive_root_search.get(
            "latest_agent_face_json_size_bytes"
        ),
        "agent_face_json_present": False,
        "background_max_bytes": AGENT_FACE_BACKGROUND_MAX_BYTES,
        "files": [],
        "background_files": [],
        "oversize_background_files": [],
        "unreferenced_usable_background_files": [],
    }
    if not drive_root.is_dir():
        return finalize_drive_root_control_plane(result)

    background_files: list[dict[str, Any]] = []
    for path in sorted(item for item in drive_root.iterdir() if item.is_file()):
        size = path.stat().st_size
        file_info: dict[str, Any] = {
            "name": path.name,
            "bytes": size,
        }
        if path.suffix.lower() in DRIVE_ROOT_BACKGROUND_EXTENSIONS:
            file_info.update(
                {
                    "background_candidate": True,
                    "usable_by_size": 0 < size <= AGENT_FACE_BACKGROUND_MAX_BYTES,
                    "sha256": sha256_file(path),
                }
            )
            background_files.append(file_info)
        result["files"].append(file_info)

    result["background_files"] = background_files
    result["background_file_count"] = len(background_files)
    result["oversize_background_files"] = [
        item["name"] for item in background_files if not item.get("usable_by_size")
    ]

    payload_path = drive_root / DRIVE_ROOT_AGENT_FACE_JSON
    if not payload_path.is_file():
        return finalize_drive_root_control_plane(result)

    result["agent_face_json_present"] = True
    raw = payload_path.read_text(encoding="utf-8", errors="replace")
    result["agent_face_json_bytes"] = len(raw.encode("utf-8"))
    result["agent_face_json_sha256"] = hashlib.sha256(raw.encode("utf-8")).hexdigest()
    latest_search_size = finite_int(result.get("latest_agent_face_json_drive_size_bytes"))
    if latest_search_size is not None:
        result["agent_face_json_size_matches_latest_drive_search"] = (
            result["agent_face_json_bytes"] == latest_search_size
        )
    try:
        payload = json.loads(raw)
    except json.JSONDecodeError as error:
        result["agent_face_json_parse_error"] = str(error)
        result["agent_face_contract_valid"] = False
        result["agent_face_contract_failures"] = [f"agent_face.json parse error: {error}"]
        return finalize_drive_root_control_plane(result)
    if not isinstance(payload, dict):
        result["agent_face_contract_valid"] = False
        result["agent_face_contract_failures"] = ["agent_face.json must be a JSON object"]
        return finalize_drive_root_control_plane(result)

    updated_at_ms = drive_root_positive_int_value(
        payload.get("updated_at_ms", payload.get("updatedAtMs"))
    )
    expires_at_ms = drive_root_positive_int_value(
        payload.get("expires_at_ms", payload.get("expiresAtMs"))
    )
    result["agent_face_updated_at_ms"] = updated_at_ms
    result["agent_face_expires_at_ms"] = expires_at_ms
    if updated_at_ms is not None and export_end_ms is not None:
        result["agent_face_age_ms_at_export_end"] = max(0, export_end_ms - updated_at_ms)
    if updated_at_ms is not None and expires_at_ms is not None:
        result["agent_face_ttl_ms"] = expires_at_ms - updated_at_ms
    result["agent_face_payload_expired_at_export_end"] = (
        expires_at_ms is not None and export_end_ms is not None and expires_at_ms <= export_end_ms
    )

    contract = validate_drive_root_payload_contract(payload)
    result["agent_face_contract"] = contract
    result["agent_face_contract_valid"] = bool(contract.get("valid"))
    result["agent_face_contract_failures"] = contract.get("failures", [])
    result["agent_face_contract_warnings"] = contract.get("warnings", [])
    result["agent_face_root_visible_line_count"] = contract.get("root_visible_line_count")

    background_name = first_background_file_name(payload)
    result["referenced_background_file"] = background_name
    if background_name:
        safe_name = drive_root_safe_background_file_name(background_name)
        result["referenced_background_safe_name"] = safe_name
        matched = next((item for item in background_files if item["name"] == background_name), None)
        result["referenced_background_present"] = matched is not None
        result["referenced_background_usable_by_size"] = (
            bool(matched.get("usable_by_size")) if matched is not None else False
        )
        result["referenced_background_bytes"] = matched.get("bytes") if matched is not None else None
        candidate_counts = dict_value(drive_root_search.get("candidate_counts_by_name"))
        latest_ids = dict_value(drive_root_search.get("latest_file_id_by_name"))
        latest_modified_times = dict_value(drive_root_search.get("latest_modified_time_by_name"))
        latest_sizes = dict_value(drive_root_search.get("latest_size_bytes_by_name"))
        referenced_search_count = finite_int(candidate_counts.get(background_name)) or 0
        latest_referenced_size = finite_int(latest_sizes.get(background_name))
        result["referenced_background_drive_search_count"] = referenced_search_count
        result["latest_referenced_background_drive_file_id"] = latest_ids.get(background_name)
        result["latest_referenced_background_drive_modified_time"] = latest_modified_times.get(
            background_name
        )
        result["latest_referenced_background_drive_size_bytes"] = latest_referenced_size
        if matched is not None and latest_referenced_size is not None:
            result["referenced_background_size_matches_latest_drive_search"] = (
                matched.get("bytes") == latest_referenced_size
            )
    result["unreferenced_usable_background_files"] = [
        item["name"]
        for item in background_files
        if item.get("usable_by_size") and item["name"] != background_name
    ]
    return finalize_drive_root_control_plane(result, payload=payload)


def analyze_drive_root_search(root: Path) -> dict[str, Any]:
    search_path = root / "drive-root-search.json"
    result: dict[str, Any] = {
        "present": search_path.is_file(),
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
    if not search_path.is_file():
        return result
    try:
        payload = json.loads(search_path.read_text(encoding="utf-8", errors="replace"))
    except (OSError, json.JSONDecodeError) as error:
        result["parse_error"] = str(error)
        return result
    files = payload.get("files") if isinstance(payload, dict) else None
    if not isinstance(files, list):
        result["parse_error"] = "drive-root-search.json files must be a list"
        return result

    by_name: dict[str, list[dict[str, Any]]] = {}
    for item in files:
        if not isinstance(item, dict):
            continue
        name = clean_string(item.get("name"))
        if name is None:
            continue
        by_name.setdefault(name, []).append(item)

    duplicates: list[dict[str, Any]] = []
    candidates_by_name: dict[str, list[dict[str, Any]]] = {}
    latest_file_id_by_name: dict[str, Any] = {}
    latest_modified_time_by_name: dict[str, Any] = {}
    latest_size_bytes_by_name: dict[str, Any] = {}
    for name, candidates in sorted(by_name.items()):
        latest = latest_drive_search_candidate(candidates)
        normalized_candidates = [
            drive_search_candidate_info(candidate)
            for candidate in sorted_drive_search_candidates(candidates)
        ]
        candidates_by_name[name] = normalized_candidates
        if latest is not None:
            latest_file_id_by_name[name] = clean_string(latest.get("id"))
            latest_modified_time_by_name[name] = clean_string(latest.get("modifiedTime"))
            latest_size_bytes_by_name[name] = drive_search_int_value(latest.get("size"))
        if len(candidates) <= 1:
            continue
        stale_candidates = normalized_candidates[1:]
        duplicates.append(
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
    result["duplicate_names"] = duplicates
    result["duplicate_name_count"] = len(duplicates)
    result["candidate_counts_by_name"] = {
        name: len(candidates) for name, candidates in sorted(by_name.items())
    }
    result["candidates_by_name"] = candidates_by_name
    result["latest_file_id_by_name"] = latest_file_id_by_name
    result["latest_modified_time_by_name"] = latest_modified_time_by_name
    result["latest_size_bytes_by_name"] = latest_size_bytes_by_name

    agent_face_candidates = by_name.get(DRIVE_ROOT_AGENT_FACE_JSON, [])
    result["agent_face_json_count"] = len(agent_face_candidates)
    latest_agent_face = latest_drive_search_candidate(agent_face_candidates)
    if latest_agent_face is not None:
        result["latest_agent_face_json_file_id"] = clean_string(latest_agent_face.get("id"))
        result["latest_agent_face_json_modified_time"] = clean_string(
            latest_agent_face.get("modifiedTime")
        )
        result["latest_agent_face_json_size_bytes"] = drive_search_int_value(
            latest_agent_face.get("size")
        )
    return result


def drive_search_candidate_info(item: dict[str, Any]) -> dict[str, Any]:
    return {
        key: value
        for key, value in {
            "name": clean_string(item.get("name")),
            "id": clean_string(item.get("id")),
            "modified_time": clean_string(item.get("modifiedTime")),
            "size_bytes": drive_search_int_value(item.get("size")),
            "mime_type": clean_string(item.get("mimeType")),
        }.items()
        if value is not None
    }


def sorted_drive_search_candidates(candidates: list[dict[str, Any]]) -> list[dict[str, Any]]:
    return sorted(
        candidates,
        key=lambda item: (
            clean_string(item.get("modifiedTime")) or "",
            clean_string(item.get("id")) or "",
        ),
        reverse=True,
    )


def drive_root_cleanup_plan(drive_root: dict[str, Any]) -> dict[str, Any]:
    drive_root_search = dict_value(drive_root.get("drive_root_search"))
    candidates_by_name = dict_value(drive_root_search.get("candidates_by_name"))
    duplicate_actions: list[dict[str, Any]] = []
    for duplicate_value in list_value(drive_root.get("drive_root_duplicate_names")):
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
    if not bool(drive_root.get("present")):
        required_actions.append("export_or_create_clawhark_drive_root")
    if duplicate_actions:
        required_actions.append("archive_duplicate_drive_root_files_except_keep_candidates")
    if bool(drive_root.get("agent_face_json_present")) is False:
        required_actions.append("publish_signed_agent_face_json")
    if drive_root.get("agent_face_contract_valid") is False:
        required_actions.append("replace_agent_face_json_with_signed_agent_control_payload")
    if bool(drive_root.get("agent_face_payload_expired_at_export_end")):
        required_actions.append("refresh_expired_agent_face_json")
    if drive_root.get("agent_face_json_size_matches_latest_drive_search") is False:
        required_actions.append("refresh_local_agent_face_json_from_newest_drive_candidate")
    if clean_string(drive_root.get("referenced_background_file")) is not None:
        referenced_background_count = finite_int(
            drive_root.get("referenced_background_drive_search_count")
        )
        if drive_root.get("referenced_background_present") is False:
            required_actions.append("upload_referenced_background_file")
        if drive_root.get("referenced_background_usable_by_size") is False:
            required_actions.append("resize_or_replace_referenced_background_file")
        if referenced_background_count == 0:
            required_actions.append("publish_referenced_background_to_drive_root")
        if referenced_background_count is not None and referenced_background_count > 1:
            required_actions.append("archive_duplicate_referenced_background_files")
        if drive_root.get("referenced_background_size_matches_latest_drive_search") is False:
            required_actions.append("refresh_local_referenced_background_from_newest_drive_candidate")
    oversize_backgrounds = clean_string_list(drive_root.get("oversize_background_files"))
    if oversize_backgrounds:
        required_actions.append("resize_or_archive_oversize_background_files")
    usable_unreferenced = clean_string_list(drive_root.get("unreferenced_usable_background_files"))
    suggested_background = None
    if clean_string(drive_root.get("referenced_background_file")) is None and usable_unreferenced:
        suggested_background = next(
            (name for name in usable_unreferenced if name.lower() == "pineapple.png"),
            usable_unreferenced[0],
        )
        required_actions.append(f"set_background_image_to_available_drive_file:{suggested_background}")

    latest_agent_face = {
        key: value
        for key, value in {
            "name": DRIVE_ROOT_AGENT_FACE_JSON,
            "id": drive_root.get("latest_agent_face_json_drive_file_id"),
            "modified_time": drive_root.get("latest_agent_face_json_drive_modified_time"),
            "size_bytes": finite_int(drive_root.get("latest_agent_face_json_drive_size_bytes")),
            "local_size_matches": drive_root.get("agent_face_json_size_matches_latest_drive_search"),
        }.items()
        if value is not None
    }
    referenced_background = {
        key: value
        for key, value in {
            "name": drive_root.get("referenced_background_file"),
            "id": drive_root.get("latest_referenced_background_drive_file_id"),
            "modified_time": drive_root.get("latest_referenced_background_drive_modified_time"),
            "size_bytes": finite_int(drive_root.get("latest_referenced_background_drive_size_bytes")),
            "local_size_matches": drive_root.get("referenced_background_size_matches_latest_drive_search"),
            "candidate_count": finite_int(drive_root.get("referenced_background_drive_search_count")),
        }.items()
        if value is not None
    }
    required_actions = list(dict.fromkeys(required_actions))
    return {
        "status": "clean" if not required_actions else "cleanup_required",
        "required_actions": required_actions,
        "duplicate_name_actions": duplicate_actions,
        "canonical_agent_face_json": latest_agent_face,
        "referenced_background": referenced_background,
        "oversize_background_files": oversize_backgrounds,
        "unreferenced_usable_background_files": usable_unreferenced,
        "suggested_background_image": suggested_background,
        "prepublish_command": (
            "python3 skills/clawhark-watch/scripts/agent_payload_contract.py "
            "--drive-root <drive-root> --drive-root-search <drive-root-search.json> --strict"
        ),
    }


def finalize_drive_root_control_plane(
    drive_root: dict[str, Any],
    *,
    payload: dict[str, Any] | None = None,
) -> dict[str, Any]:
    drive_root["drive_root_cleanup_plan"] = drive_root_cleanup_plan(drive_root)
    drive_root["active_command_manifest"] = drive_root_active_command_manifest(
        drive_root,
        payload=payload,
    )
    return drive_root


def analyze_agent_face_rejection_marker(root: Path) -> dict[str, Any]:
    candidates = [
        root / "status" / "agent_face.rejection.json",
        root / "files" / "status" / "agent_face.rejection.json",
        root / "agent_face.rejection.json",
    ]
    marker_path = next((path for path in candidates if path.is_file()), None)
    if marker_path is None:
        return {"present": False}
    result: dict[str, Any] = {
        "present": True,
        "path": str(marker_path.relative_to(root)),
    }
    try:
        marker = json.loads(marker_path.read_text(encoding="utf-8", errors="replace"))
    except Exception as error:
        result["parse_error"] = str(error)
        return result
    if not isinstance(marker, dict):
        result["parse_error"] = "agent_face.rejection.json must be a JSON object"
        return result
    result.update(
        {
            "rejected_at_ms": finite_int(marker.get("rejected_at_ms")),
            "payload_sha256": clean_string(marker.get("payload_sha256")),
            "payload_bytes": finite_int(marker.get("payload_bytes")),
            "reason": clean_string(marker.get("reason")),
            "json_object_valid": bool_value(marker.get("json_object_valid")),
            "top_level_keys": clean_string_list(marker.get("top_level_keys")),
            "action_required": clean_string(marker.get("action_required")),
        }
    )
    return result


def drive_root_active_command_manifest(
    drive_root: dict[str, Any],
    *,
    payload: dict[str, Any] | None = None,
) -> dict[str, Any]:
    if agent_payload_contract is not None:
        preflight = dict(drive_root)
        preflight.setdefault("payload_contract", drive_root.get("agent_face_contract"))
        preflight.setdefault("local_agent_face_json_bytes", drive_root.get("agent_face_json_bytes"))
        preflight.setdefault("local_agent_face_json_sha256", drive_root.get("agent_face_json_sha256"))
        preflight.setdefault(
            "local_referenced_background_bytes",
            drive_root.get("referenced_background_bytes"),
        )
        return agent_payload_contract.drive_root_active_command_manifest(
            preflight,
            payload=payload,
            payload_sha256=clean_string(drive_root.get("agent_face_json_sha256")),
        )

    cleanup = dict_value(drive_root.get("drive_root_cleanup_plan"))
    status = "ready"
    if clean_string(cleanup.get("status")) != "clean":
        status = "cleanup_required"
    elif not bool(drive_root.get("drive_root_search_present")):
        status = "drive_listing_required"
    elif finite_int(drive_root.get("agent_face_json_drive_search_count")) != 1:
        status = "cleanup_required"
    elif drive_root.get("agent_face_json_size_matches_latest_drive_search") is not True:
        status = "stale_local_copy"

    return {
        "schema_version": 1,
        "role": "agent_active_drive_command_manifest",
        "status": status,
        "ready": status == "ready",
        "decision_authority": "Agent",
        "watch_role": "executor_only",
        "control_plane": "Drive",
        "executor_boundary": "execute_agent_with_jit_overlay_and_safety_feedback",
        "drive_folder": "ClawHark",
        "agent_face_json": {
            key: value
            for key, value in {
                "drive_path": "ClawHark/agent_face.json",
                "file_name": DRIVE_ROOT_AGENT_FACE_JSON,
                "drive_file_id": drive_root.get("latest_agent_face_json_drive_file_id"),
                "drive_modified_time": drive_root.get("latest_agent_face_json_drive_modified_time"),
                "drive_size_bytes": finite_int(
                    drive_root.get("latest_agent_face_json_drive_size_bytes")
                ),
                "local_size_bytes": finite_int(drive_root.get("agent_face_json_bytes")),
                "local_sha256": clean_string(drive_root.get("agent_face_json_sha256")),
                "local_size_matches_drive_listing": drive_root.get(
                    "agent_face_json_size_matches_latest_drive_search"
                ),
                "drive_search_candidate_count": finite_int(
                    drive_root.get("agent_face_json_drive_search_count")
                ),
            }.items()
            if value is not None
        },
        "referenced_background": {},
        "standing_directives": {},
        "cleanup_required_actions": list_value(cleanup.get("required_actions")),
        "prepublish_command": cleanup.get(
            "prepublish_command",
            "python3 skills/clawhark-watch/scripts/agent_payload_contract.py "
            "--drive-root <drive-root> --drive-root-search <drive-root-search.json> --strict",
        ),
    }


def drive_search_int_value(value: Any) -> int | None:
    if isinstance(value, str):
        stripped = value.strip()
        if stripped.isdigit():
            return int(stripped)
    return finite_int(value)


def latest_drive_search_candidate(candidates: list[dict[str, Any]]) -> dict[str, Any] | None:
    if not candidates:
        return None
    return max(
        candidates,
        key=lambda item: (
            clean_string(item.get("modifiedTime")) or "",
            clean_string(item.get("id")) or "",
        ),
    )


def validate_drive_root_payload_contract(payload: dict[str, Any]) -> dict[str, Any]:
    if agent_payload_contract is not None:
        return agent_payload_contract.validate_payload_contract(
            payload,
            label=f"{DRIVE_ROOT_DIR_NAME}/{DRIVE_ROOT_AGENT_FACE_JSON}",
            require_control=True,
        )

    failures: list[str] = []
    for key, expected in DRIVE_ROOT_CONTROL_FIELDS.items():
        if clean_string(payload.get(key)) != expected:
            failures.append(f"{key} must be {expected}")
    if drive_root_positive_int_value(payload.get("updated_at_ms", payload.get("updatedAtMs"))) is None:
        failures.append("updated_at_ms must be a positive integer")
    if drive_root_positive_int_value(payload.get("expires_at_ms", payload.get("expiresAtMs"))) is None:
        failures.append("expires_at_ms must be a positive integer")
    lines = payload.get("watchface_lines", payload.get("watchFaceLines"))
    line_count = len([item for item in lines if clean_string(item)]) if isinstance(lines, list) else 0
    if line_count < 3:
        failures.append("watchface_lines must contain at least 3 distinct visible lines")
    if not clean_string(payload.get("payload_fingerprint", payload.get("payloadFingerprint"))):
        failures.append("payload_fingerprint is required")
    return {
        "label": f"{DRIVE_ROOT_DIR_NAME}/{DRIVE_ROOT_AGENT_FACE_JSON}",
        "valid": not failures,
        "failures": failures,
        "warnings": ["agent_payload_contract.py unavailable; fallback validation used"],
        "root_visible_line_count": line_count,
    }


def drive_root_positive_int_value(value: Any) -> int | None:
    if agent_payload_contract is not None:
        return agent_payload_contract.positive_int_value(value)
    if isinstance(value, bool):
        return None
    if isinstance(value, int):
        parsed = value
    elif isinstance(value, float) and math.isfinite(value) and value.is_integer():
        parsed = int(value)
    elif isinstance(value, str) and value.strip().isdigit():
        parsed = int(value.strip())
    else:
        return None
    return parsed if parsed > 0 else None


def drive_root_safe_background_file_name(value: str) -> bool:
    if agent_payload_contract is not None:
        return agent_payload_contract.safe_background_file_name(value)
    if not DRIVE_ROOT_SAFE_BACKGROUND_FILE_NAME.match(value):
        return False
    if value in {".", ".."} or "/" in value or "\\" in value:
        return False
    return Path(value).suffix.lower() in DRIVE_ROOT_BACKGROUND_EXTENSIONS


def first_background_file_name(payload: dict[str, Any]) -> str | None:
    return (
        clean_string(payload.get("background_image"))
        or clean_string(payload.get("backgroundImage"))
        or clean_string(payload.get("background_image_file"))
        or clean_string(payload.get("backgroundImageFile"))
    )


def sha256_file(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as handle:
        for chunk in iter(lambda: handle.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def iter_json_rows(files: list[Path]):
    for path in files:
        with path.open("r", encoding="utf-8", errors="replace") as handle:
            for line_number, line in enumerate(handle, start=1):
                stripped = line.strip()
                if not stripped:
                    continue
                row_bytes = len(line.encode("utf-8"))
                try:
                    value = json.loads(stripped)
                except json.JSONDecodeError as exc:
                    yield path, line_number, row_bytes, {"_parse_error": str(exc)}
                    continue
                if not isinstance(value, dict):
                    yield path, line_number, row_bytes, {
                        "_parse_error": f"expected JSON object, got {type(value).__name__}"
                    }
                    continue
                yield path, line_number, row_bytes, value


def read_json_object(path: Path) -> dict[str, Any]:
    try:
        value = json.loads(path.read_text(encoding="utf-8", errors="replace"))
    except (OSError, json.JSONDecodeError):
        return {}
    return value if isinstance(value, dict) else {}


def analyze_agent_face_background_status(root: Path) -> dict[str, Any]:
    status_dir = root / "status"
    status = read_json_object(status_dir / "clawhark_status.json")
    health = read_json_object(status_dir / "health_latest.json")
    payload = read_json_object(status_dir / "agent_face.json")
    metadata = read_json_object(status_dir / "agent_face_background.meta.json")
    background_path = status_dir / "agent_face_background"
    background_file_bytes = background_path.stat().st_size if background_path.is_file() else None
    request_sources = [status, health, payload]
    requested_name = next(
        (
            name
            for item in request_sources
            for name in (
                clean_string(item.get("agent_face_background_drive_file_name")),
                clean_string(item.get("agent_face_background_image")),
                clean_string(item.get("background_image")),
                clean_string(item.get("backgroundImage")),
                clean_string(item.get("background_image_file")),
                clean_string(item.get("backgroundImageFile")),
            )
            if name is not None
        ),
        None,
    )
    metadata_name = clean_string(metadata.get("drive_file_name"))
    metadata_size = finite_int(metadata.get("drive_size_bytes"))
    valid_drive_name = any(
        bool_value(item.get("agent_face_background_image_valid_drive_name")) is True
        for item in request_sources
    )
    source_drive = any(
        clean_string(item.get("agent_face_background_source")) == "Drive"
        for item in request_sources
    )
    metadata_drive_file_id_present = clean_string(metadata.get("drive_file_id")) is not None
    metadata_modified_time_present = clean_string(metadata.get("drive_modified_time")) is not None
    background_file_matches_drive_size = (
        background_file_bytes is not None
        and metadata_size is not None
        and background_file_bytes == metadata_size
    )
    verified = (
        requested_name is not None
        and valid_drive_name
        and source_drive
        and metadata_name == requested_name
        and metadata_size is not None
        and 0 < metadata_size <= AGENT_FACE_BACKGROUND_MAX_BYTES
        and background_file_bytes is not None
        and 0 < background_file_bytes <= AGENT_FACE_BACKGROUND_MAX_BYTES
        and background_file_matches_drive_size
        and metadata_drive_file_id_present
        and metadata_modified_time_present
    )
    return {
        "verified": verified,
        "status_rows": sum(1 for item in request_sources if item),
        "metadata_readable": bool(metadata),
        "background_file_present": background_file_bytes is not None,
        "requested_name": requested_name,
        "metadata_name": metadata_name,
        "metadata_size_bytes": metadata_size,
        "background_file_bytes": background_file_bytes,
        "valid_drive_name": valid_drive_name,
        "source_drive": source_drive,
        "metadata_drive_file_id_present": metadata_drive_file_id_present,
        "metadata_modified_time_present": metadata_modified_time_present,
        "background_file_matches_drive_size": background_file_matches_drive_size,
    }


def rate_per_hour(count: float, duration_hours: float | None) -> float | None:
    if duration_hours is None or duration_hours <= 0:
        return None
    return count / duration_hours


def round_or_none(value: float | None, digits: int = 3) -> float | None:
    if value is None or not math.isfinite(value):
        return None
    return round(value, digits)


def numeric_summary(values: list[float]) -> dict[str, Any]:
    return {
        "count": len(values),
        "min": round_or_none(min(values) if values else None),
        "max": round_or_none(max(values) if values else None),
        "average": round_or_none(
            sum(values) / len(values)
            if values
            else None
        ),
    }


def stats_count(stats: Any) -> int:
    return int(finite_number(dict_value(stats).get("count")) or 0)


def stats_max(stats: Any) -> float | None:
    return finite_number(dict_value(stats).get("max"))


def counter_count(counter: Any, key: str) -> int:
    return int(finite_number(dict_value(counter).get(key)) or 0)


def generic_active_label(value: Any) -> bool:
    text = clean_string(value)
    if text is None:
        return False
    normalized = text.lower().replace("-", "_").replace(" ", "_")
    return normalized in {
        "active",
        "activeunknown",
        "active_unknown",
        "user_activity_active",
        "user_activity_active_unknown",
        "generic_active",
        "move",
        "movement_active",
    }


def movement_false_positive_summary(summary: dict[str, Any]) -> dict[str, Any]:
    movement = dict_value(summary.get("movement"))
    executor = dict_value(summary.get("agent_executor"))
    executor_generic_active = sum(
        int(finite_number(value) or 0)
        for key, value in dict_value(executor.get("movement_modes")).items()
        if generic_active_label(key)
    )
    activity_generic_active = sum(
        int(finite_number(value) or 0)
        for key, value in dict_value(movement.get("activity_states")).items()
        if generic_active_label(key)
    )
    active_true = int(finite_number(movement.get("active_true")) or 0)
    explicit = int(finite_number(movement.get("explicit_biking_rows")) or 0)
    inferred = int(finite_number(movement.get("cycling_inferred_evidence_rows")) or 0)
    face = int(finite_number(movement.get("biking_face_rows")) or 0)
    zone2_runtime = int(finite_number(movement.get("zone2_runtime_rows")) or 0)
    zone2_exact = int(finite_number(movement.get("zone2_exact_heart_rate_rows")) or 0)
    zone2_target = int(finite_number(movement.get("zone2_target_band_rows")) or 0)
    zone2_payload = int(finite_number(movement.get("zone2_payload_target_rows")) or 0)
    observed_rate_rows = int(finite_number(movement.get("observed_rate_rows")) or 0)
    calories_count = stats_count(movement.get("calories_per_min_observed")) or stats_count(
        movement.get("calories_per_min")
    )
    distance_count = stats_count(movement.get("distance_m_per_min_observed")) or stats_count(
        movement.get("distance_m_per_min")
    )
    steps_count = stats_count(movement.get("steps_per_min_observed")) or stats_count(
        movement.get("steps_per_min")
    )
    trusted_cycling_context_rows = explicit + inferred
    trusted_cycling_rows = trusted_cycling_context_rows + face
    zone2_proven = zone2_runtime > 0 and zone2_exact > 0 and zone2_target > 0 and zone2_payload > 0
    generic_active_rows = active_true + executor_generic_active + activity_generic_active
    reasons: list[str] = []
    risk = "low"
    if executor_generic_active > 0:
        reasons.append("executor_generic_active_rows")
    if activity_generic_active > 0:
        reasons.append("activity_generic_active_rows")
    if active_true > 0 and observed_rate_rows == 0 and trusted_cycling_rows == 0:
        risk = "medium"
        reasons.append("active_rows_without_rate_or_zone2")
    if calories_count > 0 and distance_count == 0 and steps_count == 0 and trusted_cycling_rows == 0:
        risk = "medium"
        reasons.append("calories_only_movement")
    if generic_active_rows > 0 and trusted_cycling_rows == 0 and not zone2_proven:
        risk = "high"
        reasons.append("active_unknown_without_trusted_cycling")
    return {
        "trusted_cycling_rows": trusted_cycling_rows,
        "trusted_cycling_context_rows": trusted_cycling_context_rows,
        "zone2_runtime_proven": zone2_proven,
        "executor_generic_active_rows": executor_generic_active,
        "activity_generic_active_rows": activity_generic_active,
        "generic_active_rows": generic_active_rows,
        "false_positive_risk": risk,
        "false_positive_risk_reasons": sorted(set(reasons)),
    }


def field_proof_summary(summary: dict[str, Any]) -> dict[str, Any]:
    movement = dict_value(summary.get("movement"))
    movement_fp = movement_false_positive_summary(summary)
    movement.update(movement_fp)
    battery = dict_value(summary.get("battery"))
    battery_profile = dict_value(summary.get("battery_profile"))
    profile = dict_value(battery_profile.get("latest"))
    profile_counts = dict_value(battery_profile.get("counts"))
    drive = dict_value(summary.get("drive"))
    drive_root = dict_value(summary.get("drive_root"))
    agent_face_rejection = dict_value(summary.get("agent_face_rejection"))
    active_command_manifest = dict_value(drive_root.get("active_command_manifest"))
    active_command_agent_face = dict_value(active_command_manifest.get("agent_face_json"))
    active_command_payload_sha = clean_string(active_command_agent_face.get("local_sha256"))
    drive_root_payload_sha = clean_string(drive_root.get("agent_face_json_sha256"))
    hrv = dict_value(summary.get("hrv"))
    stress = dict_value(summary.get("stress"))
    compaction = dict_value(summary.get("health_evidence_compaction"))
    executor = dict_value(summary.get("agent_executor"))
    control = dict_value(summary.get("agent_face_control_plane"))
    dynamic = dict_value(summary.get("dynamic"))
    trace = dict_value(summary.get("watchface_decision_trace"))
    samsung = dict_value(summary.get("samsung"))
    runtime_gaps = dict_value(summary.get("runtime_gaps"))
    mic = dict_value(summary.get("mic"))
    package_versions = dict_value(summary.get("package_versions"))
    duration_hours = finite_number(summary.get("duration_hours")) or 0.0

    def status(blockers: list[str], warnings: list[str] | None = None) -> str:
        warnings = warnings or []
        return "fail" if blockers else "warn" if warnings else "pass"

    def item(
        requirement_id: str,
        blockers: list[str],
        observed: dict[str, Any],
        warnings: list[str] | None = None,
    ) -> dict[str, Any]:
        contract = FIELD_PROOF_REQUIREMENTS_BY_ID.get(requirement_id, {})
        return {
            "id": requirement_id,
            "goal_item": contract.get("goal_item"),
            "source_tracker": FIELD_PROOF_SOURCE_TRACKER,
            "tracker_requirement": contract.get("tracker_requirement"),
            "event_types": list(contract.get("event_types", ())),
            "required_fields": list(contract.get("required_fields", ())),
            "success_criteria": list(contract.get("success_criteria", ())),
            "contract_refs": dict_value(contract.get("contract_refs")),
            "status": status(blockers, warnings),
            "blockers": blockers,
            "warnings": warnings or [],
            "observed": observed,
        }

    def profile_count(key: str, value: Any) -> int:
        return int(
            finite_number(dict_value(profile_counts.get(key)).get(battery_profile_count_key(value)))
            or 0
        )

    def profile_total_count(key: str) -> int:
        return sum(
            int(finite_number(count) or 0)
            for count in dict_value(profile_counts.get(key)).values()
        )

    runtime_rows = int(finite_number(battery.get("runtime_rows")) or 0)
    attribution_rows = int(finite_number(battery.get("attribution_rows")) or 0)
    attribution_complete_rows = int(finite_number(battery.get("attribution_complete_rows")) or 0)
    recording_upload_budget_rows = int(finite_number(drive.get("recording_upload_budget_rows")) or 0)
    drive_transfer_upload_rows = int(finite_number(drive.get("drive_transfer_recording_upload_rows")) or 0)
    upload_manifest_rows = counter_count(drive.get("manifest_operations"), "recording_upload")
    max_batch_limit = stats_max(drive.get("recording_upload_batch_limit"))
    max_batch_attempted = stats_max(drive.get("recording_upload_last_batch_attempted"))
    upload_ceiling_fields = {
        "recording_upload_trickle_interval_ms": 30 * 60 * 1000,
        "health_upload_interval_ms": 30 * 60 * 1000,
        "investigation_upload_interval_ms": 30 * 60 * 1000,
        "agent_face_sync_interval_ms": 30 * 60 * 1000,
    }
    upload_ceiling_blockers: list[str] = []
    upload_ceiling_observed: dict[str, Any] = {}
    for key, target in upload_ceiling_fields.items():
        value = finite_number(profile.get(key))
        count_map = dict_value(profile_counts.get(key))
        observed_values = sorted(
            int(str(raw_value))
            for raw_value in count_map.keys()
            if str(raw_value).lstrip("-").isdigit()
        )
        upload_ceiling_observed[key] = {
            "target_max_ms": target,
            "latest_ms": value,
            "counts": count_map,
            "observed_values_ms": observed_values,
        }
        if value is None:
            upload_ceiling_blockers.append(f"{key}_missing")
        elif value > target:
            upload_ceiling_blockers.append(f"{key}_latest_{int(value)}_exceeds_{target}")
        for observed in (item for item in observed_values if item > target):
            upload_ceiling_blockers.append(f"{key}_observed_{observed}_exceeds_{target}")
        if value is not None and not count_map:
            upload_ceiling_blockers.append(f"{key}_count_evidence_missing")
    sensor_gap_reset_count = counter_count(hrv.get("rejection_reasons"), "sensor_gap_reset")
    hrv_rejected = int(finite_number(hrv.get("rejected_rows")) or 0)
    accepted_hrv_rows = int(finite_number(hrv.get("accepted_rows")) or 0)
    hrv_clear_accepted_rows = int(finite_number(hrv.get("clears_accepted_rows")) or 0)
    hrv_clear_with_previous_rows = int(finite_number(hrv.get("clears_accepted_with_previous_rows")) or 0)
    hrv_preserved_accepted_rows = int(finite_number(hrv.get("preserved_accepted_rows")) or 0)
    hrv_reset_share = (
        round_or_none(sensor_gap_reset_count / hrv_rejected, 6)
        if hrv_rejected > 0
        else 0.0
    )
    hrv_quality_count = stats_count(hrv.get("quality"))
    hrv_clean_rr_count_rows = stats_count(hrv.get("clean_rr_count"))
    hrv_raw_rr_count_rows = stats_count(hrv.get("raw_rr_count"))
    hrv_low_confidence_rr_count_rows = stats_count(hrv.get("low_confidence_rr_count"))
    hrv_sample_quality_rows = sum(int(finite_number(value) or 0) for value in dict_value(hrv.get("sample_qualities")).values())
    stress_hrv_quality_weight_rows = stats_count(stress.get("hrv_quality_weight"))
    stress_hrv_diagnostic_adjustment_rows = stats_count(stress.get("hrv_diagnostic_adjustment"))
    stress_hrv_score_rows = stats_count(stress.get("hrv_score"))
    stress_hrv_scored_component_rows = int(finite_number(stress.get("hrv_scored_component_rows")) or 0)
    stress_prior_rows = int(finite_number(stress.get("prior_rows")) or 0)
    stress_prior_score_rows = stats_count(stress.get("prior_score"))
    stress_prior_weight_rows = stats_count(stress.get("prior_weight"))
    stress_prior_age_rows = stats_count(stress.get("prior_age_ms"))
    stress_prior_source_rows = sum(int(finite_number(value) or 0) for value in dict_value(stress.get("prior_sources")).values())
    stress_prior_blended_true = int(finite_number(stress.get("prior_blended_true")) or 0)
    stress_prior_requires_fresh_true = int(finite_number(stress.get("prior_requires_fresh_true")) or 0)
    stress_prior_contributes_true = int(finite_number(stress.get("prior_contributes_true")) or 0)
    physiology_fresh_signal_rows = int(finite_number(executor.get("physiology_fresh_signal_rows")) or 0)
    physiology_stress_prior_rows = int(finite_number(executor.get("physiology_stress_prior_rows")) or 0)
    raw_probe_rows = int(finite_number(samsung.get("raw_sensor_probe_rows")) or 0)
    raw_probe_budget = max(2, int(math.ceil(duration_hours / 6.0)) + 1) if duration_hours else 2
    compacted_rows = int(finite_number(compaction.get("compacted_rows")) or 0)
    compaction_event_types = dict_value(compaction.get("event_types"))
    compaction_versions = dict_value(compaction.get("compaction_versions"))
    compaction_omitted_sources = dict_value(compaction.get("omitted_sources"))
    agent_face_compaction = dict_value(summary.get("agent_face_payload_compaction"))
    agent_face_payload_compacted_rows = int(
        finite_number(agent_face_compaction.get("compacted_rows")) or 0
    )
    agent_face_payload_compaction_event_types = dict_value(
        agent_face_compaction.get("event_types")
    )
    agent_face_payload_compaction_markers = dict_value(
        agent_face_compaction.get("markers")
    )
    agent_face_payload_compaction_versions = dict_value(
        agent_face_compaction.get("compaction_versions")
    )
    agent_face_payload_omitted_sources = dict_value(
        agent_face_compaction.get("omitted_sources")
    )
    top_event_types = list_value(summary.get("top_event_types"))
    top_event_type_bytes = list_value(summary.get("top_event_type_bytes"))
    event_bytes_by_type = dict_value(summary.get("event_bytes_by_type"))
    event_bytes_per_hour = dict_value(summary.get("event_bytes_per_hour"))
    agent_face_payload_compaction_expected = agent_face_payload_compaction_expected_for(
        summary,
        top_event_type_bytes,
        agent_face_payload_compacted_rows,
    )
    event_byte_top_metric_blockers: list[str] = []
    for item_index, top_item in enumerate(top_event_type_bytes[:5]):
        row = dict_value(top_item)
        event_type = clean_string(row.get("type"))
        top_bytes = finite_number(row.get("bytes"))
        top_count = finite_number(row.get("count"))
        top_bytes_per_hour = finite_number(row.get("bytes_per_hour_exact"))
        if event_type is None or top_bytes is None or top_bytes <= 0 or top_count is None or top_count <= 0:
            event_byte_top_metric_blockers.append(f"top_event_type_bytes_{item_index}_metrics_missing")
            continue
        typed_bytes = finite_number(event_bytes_by_type.get(event_type))
        typed_bytes_per_hour = finite_number(event_bytes_per_hour.get(event_type))
        if typed_bytes is None:
            event_byte_top_metric_blockers.append(f"event_bytes_by_type_missing_{event_type}")
        elif int(typed_bytes) != int(top_bytes):
            event_byte_top_metric_blockers.append(f"event_bytes_by_type_mismatch_{event_type}")
        if typed_bytes_per_hour is None or top_bytes_per_hour is None:
            event_byte_top_metric_blockers.append(f"event_bytes_per_hour_missing_{event_type}")
    mic_max_gap = finite_number(dict_value(runtime_gaps.get("mic")).get("max_gap_ms"))
    if mic_max_gap is None:
        mic_max_gap = finite_number(mic.get("max_evidence_gap_ms"))
    global_max_gap = finite_number(dict_value(runtime_gaps.get("global")).get("max_gap_ms"))
    long_gap_observed = any(
        gap is not None and gap > DEFAULT_MAX_MIC_EVIDENCE_GAP_MS
        for gap in (mic_max_gap, global_max_gap)
    )
    mic_gap_exceeds_limit = mic_max_gap is not None and mic_max_gap > DEFAULT_MAX_MIC_EVIDENCE_GAP_MS
    diagnostic_rows = int(finite_number(runtime_gaps.get("diagnostic_rows")) or 0)
    diagnostic_channels = dict_value(runtime_gaps.get("diagnostic_channels"))
    diagnostic_reasons = dict_value(runtime_gaps.get("diagnostic_reasons"))
    diagnostic_exceeds_mic_limit_true = int(
        finite_number(runtime_gaps.get("diagnostic_exceeds_mic_continuity_limit_true")) or 0
    )
    diagnostic_exceeds_mic_limit_false = int(
        finite_number(runtime_gaps.get("diagnostic_exceeds_mic_continuity_limit_false")) or 0
    )
    charging_pressure_rows = counter_count(executor.get("adaptive_battery_pressures"), "Charging")
    charging_policy_rows = int(
        finite_number(executor.get("adaptive_battery_charging_policy_rows")) or 0
    )
    charging_policy_enabled_true = int(
        finite_number(executor.get("adaptive_battery_charging_sensor_policy_enabled_true")) or 0
    )
    charging_policy_enabled_false = int(
        finite_number(executor.get("adaptive_battery_charging_sensor_policy_enabled_false")) or 0
    )
    charging_suppressed_true = int(
        finite_number(executor.get("adaptive_battery_charging_sensor_suppressed_true_rows")) or 0
    )
    charging_suppressed_false = int(
        finite_number(executor.get("adaptive_battery_charging_sensor_suppressed_false_rows")) or 0
    )
    charging_non_mic_true = int(
        finite_number(executor.get("adaptive_battery_charging_non_mic_sensor_tracking_true")) or 0
    )
    charging_non_mic_false = int(
        finite_number(executor.get("adaptive_battery_charging_non_mic_sensor_tracking_false")) or 0
    )
    charging_mic_true = int(
        finite_number(executor.get("adaptive_battery_charging_mic_always_on_true")) or 0
    )
    charging_mic_false = int(
        finite_number(executor.get("adaptive_battery_charging_mic_always_on_false")) or 0
    )

    requirements = [
        item(
            "battery_attribution_every_runtime_row",
            [
                reason
                for reason, failed in (
                    ("battery_runtime_rows_missing", runtime_rows <= 0),
                    ("battery_attribution_rows_missing", attribution_rows <= 0),
                    (
                        "battery_attribution_missing_for_some_runtime_rows",
                        runtime_rows > 0 and attribution_rows < runtime_rows,
                    ),
                    (
                        "battery_attribution_complete_rows_missing",
                        attribution_rows > 0 and attribution_complete_rows <= 0,
                    ),
                    (
                        "battery_attribution_incomplete_rows",
                        runtime_rows > 0 and attribution_complete_rows < runtime_rows,
                    ),
                )
                if failed
            ],
            {
                "battery_runtime_rows": runtime_rows,
                "battery_attribution_rows": attribution_rows,
                "battery_attribution_complete_rows": attribution_complete_rows,
                "battery_attribution_missing_fields": battery.get("attribution_missing_fields"),
                "attribution_total_drain_percent_per_hour": battery.get(
                    "attribution_total_drain_percent_per_hour"
                ),
            },
        ),
        item(
            "display_cadence_60s",
            [
                reason
                for reason, failed in (
                    (
                        "agent_face_render_interval_ms_not_60000",
                        profile.get("agent_face_render_interval_ms") != 60_000,
                    ),
                    (
                        "main_activity_refresh_ms_not_60000",
                        profile.get("main_activity_refresh_ms") != 60_000,
                    ),
                    (
                        "agent_face_render_interval_ms_60000_count_missing",
                        profile_count("agent_face_render_interval_ms", 60_000) <= 0,
                    ),
                    (
                        "main_activity_refresh_ms_60000_count_missing",
                        profile_count("main_activity_refresh_ms", 60_000) <= 0,
                    ),
                    (
                        "agent_face_render_interval_ms_mixed_count_history",
                        profile_total_count("agent_face_render_interval_ms")
                        > profile_count("agent_face_render_interval_ms", 60_000),
                    ),
                    (
                        "main_activity_refresh_ms_mixed_count_history",
                        profile_total_count("main_activity_refresh_ms")
                        > profile_count("main_activity_refresh_ms", 60_000),
                    ),
                )
                if failed
            ],
            {
                "agent_face_render_interval_ms": profile.get("agent_face_render_interval_ms"),
                "main_activity_refresh_ms": profile.get("main_activity_refresh_ms"),
                "agent_face_render_interval_ms_counts": profile_counts.get(
                    "agent_face_render_interval_ms"
                ),
                "main_activity_refresh_ms_counts": profile_counts.get("main_activity_refresh_ms"),
            },
        ),
        item(
            "recording_upload_trickle_attributed",
            upload_ceiling_blockers
            + [
                reason
                for reason, failed in (
                    (
                        "recording_upload_budget_rows_missing",
                        recording_upload_budget_rows <= 0,
                    ),
                    (
                        "recording_upload_strategy_not_trickle_budgeted",
                        counter_count(drive.get("recording_upload_strategies"), "trickle_budgeted") <= 0,
                    ),
                    (
                        "recording_upload_batch_limit_missing",
                        recording_upload_budget_rows > 0 and max_batch_limit is None,
                    ),
                    (
                        "recording_upload_last_batch_attempted_missing",
                        recording_upload_budget_rows > 0 and max_batch_attempted is None,
                    ),
                    (
                        "recording_upload_batch_attempted_exceeds_limit",
                        max_batch_limit is not None
                        and max_batch_attempted is not None
                        and max_batch_attempted > max_batch_limit,
                    ),
                    (
                        "recording_upload_transfer_attribution_missing_for_uploads",
                        upload_manifest_rows > 0
                        and drive_transfer_upload_rows <= 0,
                    ),
                    (
                        "recording_upload_transfer_rows_less_than_manifests",
                        upload_manifest_rows > 0
                        and drive_transfer_upload_rows > 0
                        and drive_transfer_upload_rows < upload_manifest_rows,
                    ),
                )
                if failed
            ],
            {
                "upload_ceiling": {
                    "status": "pass" if not upload_ceiling_blockers else "fail",
                    "target_max_ms": 30 * 60 * 1000,
                    "fields": upload_ceiling_observed,
                    "proven_30m_upload_ceiling": not upload_ceiling_blockers,
                    "blockers": upload_ceiling_blockers,
                },
                "recording_upload_trickle_interval_ms": profile.get("recording_upload_trickle_interval_ms"),
                "health_upload_interval_ms": profile.get("health_upload_interval_ms"),
                "investigation_upload_interval_ms": profile.get("investigation_upload_interval_ms"),
                "agent_face_sync_interval_ms": profile.get("agent_face_sync_interval_ms"),
                "recording_upload_budget_rows": drive.get("recording_upload_budget_rows"),
                "recording_upload_strategies": drive.get("recording_upload_strategies"),
                "recording_upload_batch_limit": drive.get("recording_upload_batch_limit"),
                "recording_upload_last_batch_attempted": drive.get("recording_upload_last_batch_attempted"),
                "drive_transfer_recording_upload_rows": drive.get("drive_transfer_recording_upload_rows"),
                "recording_upload_manifest_rows": upload_manifest_rows,
            },
            ["recording_upload_transfer_not_observed"] if upload_manifest_rows == 0 else [],
        ),
        item(
            "health_jsonl_budget_compaction",
            [
                reason
                for reason, failed in (
                    ("health_jsonl_events_per_hour_missing", finite_number(summary.get("event_rate_per_hour_exact")) is None),
                    (
                        "health_jsonl_events_per_hour_over_budget",
                        (finite_number(summary.get("event_rate_per_hour_exact")) or 0.0)
                        > WATCH5_16H_SOAK_MAX_HEALTH_EVENTS_PER_HOUR,
                    ),
                    ("health_jsonl_bytes_per_hour_missing", finite_number(summary.get("bytes_per_hour_exact")) is None),
                    (
                        "health_jsonl_bytes_per_hour_over_budget",
                        (finite_number(summary.get("bytes_per_hour_exact")) or 0.0)
                        > WATCH5_MAX_HEALTH_BYTES_PER_HOUR,
                    ),
                    (
                        "health_evidence_compaction_rows_missing",
                        compacted_rows <= 0,
                    ),
                    (
                        "health_jsonl_top_event_rates_missing",
                        not top_event_types,
                    ),
                    (
                        "health_jsonl_top_event_bytes_missing",
                        not top_event_type_bytes,
                    ),
                    (
                        "health_evidence_compaction_event_types_missing",
                        compacted_rows > 0 and not compaction_event_types,
                    ),
                    (
                        "health_evidence_compaction_version_missing",
                        compacted_rows > 0 and not compaction_versions,
                    ),
                    (
                        "health_evidence_compaction_omitted_sources_missing",
                        not compaction_omitted_sources,
                    ),
                    (
                        "agent_face_payload_compaction_missing",
                        agent_face_payload_compaction_expected
                        and agent_face_payload_compacted_rows <= 0,
                    ),
                    (
                        "agent_face_payload_compaction_event_types_missing",
                        agent_face_payload_compacted_rows > 0
                        and not agent_face_payload_compaction_event_types,
                    ),
                    (
                        "agent_face_payload_compaction_markers_missing",
                        agent_face_payload_compacted_rows > 0
                        and not agent_face_payload_compaction_markers,
                    ),
                    (
                        "agent_face_payload_compaction_version_missing",
                        agent_face_payload_compacted_rows > 0
                        and not agent_face_payload_compaction_versions,
                    ),
                    (
                        "agent_face_payload_compaction_omitted_sources_missing",
                        agent_face_payload_compacted_rows > 0
                        and not agent_face_payload_omitted_sources,
                    ),
                )
                if failed
            ],
            {
                "health_jsonl_events_per_hour": summary.get("event_rate_per_hour_exact"),
                "health_jsonl_bytes_per_hour": summary.get("bytes_per_hour_exact"),
                "health_jsonl_top_event_rates": top_event_types[:5],
                "health_jsonl_top_event_bytes": top_event_type_bytes[:5],
                "compacted_rows": compacted_rows,
                "compaction_event_types": compaction_event_types,
                "compaction_versions": compaction_versions,
                "omitted_sources": compaction_omitted_sources,
                "agent_face_payload_compaction_expected": agent_face_payload_compaction_expected,
                "agent_face_payload_compacted_rows": agent_face_payload_compacted_rows,
                "agent_face_payload_compaction_event_types": agent_face_payload_compaction_event_types,
                "agent_face_payload_compaction_markers": agent_face_payload_compaction_markers,
                "agent_face_payload_compaction_versions": agent_face_payload_compaction_versions,
                "agent_face_payload_omitted_sources": agent_face_payload_omitted_sources,
            },
        ),
        item(
            "event_byte_family_attribution",
            [
                reason
                for reason, failed in (
                    ("event_bytes_by_type_missing", not event_bytes_by_type),
                    ("event_bytes_per_hour_missing", not event_bytes_per_hour),
                    ("top_event_type_bytes_missing", not top_event_type_bytes),
                    (
                        "top_event_type_bytes_have_no_positive_bytes",
                        bool(top_event_type_bytes)
                        and not any(
                            (finite_number(dict_value(row).get("bytes")) or 0.0) > 0
                            for row in top_event_type_bytes
                        ),
                    ),
                )
                if failed
            ] + event_byte_top_metric_blockers,
            {
                "top_event_type_bytes": top_event_type_bytes[:5],
                "event_bytes_by_type_count": len(event_bytes_by_type),
                "event_bytes_per_hour_count": len(event_bytes_per_hour),
            },
        ),
        item(
            "hrv_reset_churn_control",
            [
                reason
                for reason, failed in (
                    ("hrv_rows_missing", int(finite_number(hrv.get("rows")) or 0) <= 0),
                    ("accepted_hrv_rows_missing", accepted_hrv_rows <= 0),
                    (
                        "samsung_clean_ibi_count_rows_missing",
                        stats_count(samsung.get("heart_rate_continuous_clean_ibi_count")) <= 0,
                    ),
                    (
                        "hrv_rejection_reasons_missing",
                        hrv_rejected > 0 and not dict_value(hrv.get("rejection_reasons")),
                    ),
                    ("sensor_gap_reset_share_above_25pct", (hrv_reset_share or 0.0) > 0.25),
                    (
                        "legacy_reset_clears_without_previous_hrv",
                        int(finite_number(hrv.get("clears_accepted_without_previous_rows")) or 0) > 0,
                    ),
                    (
                        "sensor_gap_reset_previous_hrv_context_missing",
                        sensor_gap_reset_count > 0
                        and accepted_hrv_rows > 0
                        and hrv_clear_with_previous_rows + hrv_preserved_accepted_rows <= 0,
                    ),
                )
                if failed
            ],
            {
                "sensor_gap_reset_rejections": sensor_gap_reset_count,
                "sensor_gap_reset_rejection_share": hrv_reset_share,
                "accepted_rows": accepted_hrv_rows,
                "rejection_reasons": hrv.get("rejection_reasons"),
                "samsung_heart_rate_continuous_clean_ibi_count": samsung.get("heart_rate_continuous_clean_ibi_count"),
                "clears_accepted_rows": hrv_clear_accepted_rows,
                "clears_accepted_with_previous_rows": hrv_clear_with_previous_rows,
                "clears_accepted_without_previous_rows": hrv.get("clears_accepted_without_previous_rows"),
                "preserved_accepted_rows": hrv_preserved_accepted_rows,
            },
        ),
        item(
            "hrv_quality_weighted_stress",
            [
                reason
                for reason, failed in (
                    ("accepted_hrv_rows_missing", accepted_hrv_rows <= 0),
                    ("hrv_sample_quality_rows_missing", hrv_sample_quality_rows <= 0),
                    ("hrv_quality_rows_missing", hrv_quality_count <= 0),
                    ("hrv_quality_rows_less_than_accepted", 0 < hrv_quality_count < accepted_hrv_rows),
                    ("hrv_clean_rr_count_rows_missing", hrv_clean_rr_count_rows <= 0),
                    (
                        "hrv_clean_rr_count_rows_less_than_accepted",
                        0 < hrv_clean_rr_count_rows < accepted_hrv_rows,
                    ),
                    ("hrv_raw_rr_count_rows_missing", hrv_raw_rr_count_rows <= 0),
                    (
                        "hrv_raw_rr_count_rows_less_than_accepted",
                        0 < hrv_raw_rr_count_rows < accepted_hrv_rows,
                    ),
                    ("hrv_low_confidence_rr_count_rows_missing", hrv_low_confidence_rr_count_rows <= 0),
                    (
                        "hrv_low_confidence_rr_count_rows_less_than_accepted",
                        0 < hrv_low_confidence_rr_count_rows < accepted_hrv_rows,
                    ),
                    ("stress_hrv_score_rows_missing", stress_hrv_score_rows <= 0),
                    ("stress_hrv_scored_component_rows_missing", stress_hrv_scored_component_rows <= 0),
                    ("stress_hrv_quality_weight_rows_missing", stress_hrv_quality_weight_rows <= 0),
                    (
                        "stress_hrv_diagnostic_adjustment_rows_missing",
                        stress_hrv_diagnostic_adjustment_rows <= 0,
                    ),
                )
                if failed
            ],
            {
                "accepted_hrv_rows": accepted_hrv_rows,
                "hrv_sample_qualities": hrv.get("sample_qualities"),
                "hrv_quality": hrv.get("quality"),
                "hrv_clean_rr_count": hrv.get("clean_rr_count"),
                "hrv_raw_rr_count": hrv.get("raw_rr_count"),
                "hrv_low_confidence_rr_count": hrv.get("low_confidence_rr_count"),
                "stress_hrv_score": stress.get("hrv_score"),
                "stress_hrv_scored_component_rows": stress.get("hrv_scored_component_rows"),
                "stress_hrv_quality_weight": stress.get("hrv_quality_weight"),
                "stress_hrv_diagnostic_adjustment": stress.get("hrv_diagnostic_adjustment"),
            },
        ),
        item(
            "charging_mic_only_sensor_suppression",
            [
                reason
                for reason, failed in (
                    ("charging_pressure_rows_missing", charging_pressure_rows <= 0),
                    ("charging_policy_rows_missing", charging_policy_rows <= 0),
                    (
                        "charging_sensor_suppression_policy_missing",
                        charging_policy_enabled_true <= 0,
                    ),
                    (
                        "charging_sensor_suppression_policy_false_rows",
                        charging_policy_enabled_false > 0,
                    ),
                    (
                        "charging_rows_without_suppression_policy_enabled",
                        charging_policy_rows > 0
                        and charging_policy_enabled_true < charging_policy_rows,
                    ),
                    (
                        "charging_sensor_suppressed_rows_missing",
                        charging_suppressed_true <= 0,
                    ),
                    (
                        "charging_sensor_unsuppressed_rows",
                        charging_suppressed_false > 0,
                    ),
                    (
                        "charging_rows_without_sensor_suppressed",
                        charging_policy_rows > 0
                        and charging_suppressed_true < charging_policy_rows,
                    ),
                    (
                        "non_mic_sensor_disabled_rows_missing",
                        charging_non_mic_false <= 0,
                    ),
                    (
                        "charging_non_mic_sensor_enabled_rows",
                        charging_non_mic_true > 0,
                    ),
                    (
                        "charging_rows_without_non_mic_sensor_disabled",
                        charging_policy_rows > 0
                        and charging_non_mic_false < charging_policy_rows,
                    ),
                    (
                        "adaptive_battery_mic_always_on_rows_missing",
                        charging_mic_true <= 0,
                    ),
                    (
                        "charging_mic_always_on_false_rows",
                        charging_mic_false > 0,
                    ),
                    (
                        "charging_rows_without_mic_always_on",
                        charging_policy_rows > 0
                        and charging_mic_true < charging_policy_rows,
                    ),
                    ("mic_runtime_rows_missing", int(finite_number(mic.get("rows")) or 0) <= 0),
                    ("mic_latest_not_healthy", not bool(mic.get("latest_healthy"))),
                )
                if failed
            ],
            {
                "charging_pressure_rows": charging_pressure_rows,
                "charging_policy_rows": charging_policy_rows,
                "suppression_enabled_rows": executor.get("adaptive_battery_charging_sensor_suppression_enabled_true"),
                "suppressed_rows": executor.get("adaptive_battery_charging_sensor_suppressed_true"),
                "non_mic_sensor_tracking_false_rows": executor.get("adaptive_battery_non_mic_sensor_tracking_false"),
                "adaptive_battery_mic_always_on_true": executor.get("adaptive_battery_mic_always_on_true"),
                "charging_sensor_policy_enabled_true": charging_policy_enabled_true,
                "charging_sensor_policy_enabled_false": charging_policy_enabled_false,
                "charging_sensor_suppressed_true": charging_suppressed_true,
                "charging_sensor_suppressed_false": charging_suppressed_false,
                "charging_non_mic_sensor_tracking_true": charging_non_mic_true,
                "charging_non_mic_sensor_tracking_false": charging_non_mic_false,
                "charging_mic_always_on_true": charging_mic_true,
                "charging_mic_always_on_false": charging_mic_false,
                "charging_suppression_reasons": executor.get(
                    "adaptive_battery_charging_policy_suppression_reasons"
                ),
                "mic_healthy": mic.get("healthy"),
                "mic_latest_healthy": mic.get("latest_healthy"),
                "mic_latest_event_type": mic.get("latest_event_type"),
                "mic_recovered_to_latest_healthy": mic.get("recovered_to_latest_healthy"),
                "mic_false_rows": {
                    "recording_false": mic.get("recording_false"),
                    "audio_record_false": mic.get("audio_record_false"),
                    "mic_hardware_false": mic.get("mic_hardware_false"),
                    "mic_silenced_true": mic.get("mic_silenced_true"),
                },
            },
            warnings=[
                reason
                for reason, warned in (
                    (
                        "mic_recovered_from_silenced_rows",
                        bool(mic.get("latest_healthy"))
                        and int(finite_number(mic.get("mic_silenced_true")) or 0) > 0,
                    ),
                )
                if warned
            ],
        ),
        item(
            "generic_active_hidden_from_face",
            [
                reason
                for reason, failed in (
                    (
                        "visible_surface_rows_missing",
                        int(finite_number(dynamic.get("dynamic_face_rows")) or 0) <= 0
                        and int(finite_number(trace.get("rows")) or 0) <= 0,
                    ),
                    (
                        "generic_active_rows_present_without_false_positive_classification",
                        movement_fp["generic_active_rows"] > 0 and not movement_fp["false_positive_risk_reasons"],
                    ),
                )
                if failed
            ],
            {
                **movement_fp,
                "dynamic_face_rows": dynamic.get("dynamic_face_rows"),
                "watchface_decision_trace_rows": trace.get("rows"),
            },
        ),
        item(
            "generic_active_false_positive_audit",
            [
                reason
                for reason, failed in (
                    (
                        "movement_rows_missing",
                        int(finite_number(movement.get("rows")) or 0) <= 0
                        and int(finite_number(movement.get("motion_summary_rows")) or 0) <= 0,
                    ),
                    (
                        "generic_active_rows_missing_false_positive_risk",
                        movement_fp["generic_active_rows"] > 0 and movement_fp["false_positive_risk"] == "low",
                    ),
                )
                if failed
            ],
            movement_fp,
        ),
        item(
            "zone2_trusted_cycling_only",
            [
                reason
                for reason, failed in (
                    ("trusted_cycling_rows_missing", movement_fp["trusted_cycling_rows"] <= 0),
                    (
                        "trusted_cycling_context_rows_missing",
                        movement_fp["trusted_cycling_context_rows"] <= 0,
                    ),
                    ("zone2_runtime_rows_missing", int(finite_number(movement.get("zone2_runtime_rows")) or 0) <= 0),
                    (
                        "stress_exercise_blocked_rows_missing",
                        int(finite_number(movement.get("stress_exercise_blocked_rows")) or 0) <= 0,
                    ),
                )
                if failed
            ],
            {
                **movement_fp,
                "explicit_biking_rows": movement.get("explicit_biking_rows"),
                "cycling_inferred_evidence_rows": movement.get("cycling_inferred_evidence_rows"),
                "trusted_cycling_context_rows": movement_fp["trusted_cycling_context_rows"],
                "zone2_runtime_rows": movement.get("zone2_runtime_rows"),
                "stress_exercise_blocked_rows": movement.get("stress_exercise_blocked_rows"),
            },
        ),
        item(
            "zone2_face_exact_target",
            [
                reason
                for reason, failed in (
                    ("biking_hr_face_rows_missing", int(finite_number(movement.get("biking_face_rows")) or 0) <= 0),
                    (
                        "zone2_exact_heart_rate_rows_missing",
                        int(finite_number(movement.get("zone2_exact_heart_rate_rows")) or 0) <= 0,
                    ),
                    (
                        "zone2_target_band_rows_missing",
                        int(finite_number(movement.get("zone2_target_band_rows")) or 0) <= 0,
                    ),
                    (
                        "zone2_payload_target_rows_missing",
                        int(finite_number(movement.get("zone2_payload_target_rows")) or 0) <= 0,
                    ),
                    (
                        "zone2_runtime_rows_missing",
                        int(finite_number(movement.get("zone2_runtime_rows")) or 0) <= 0,
                    ),
                    (
                        "zone2_guidance_rows_missing",
                        int(finite_number(movement.get("zone2_guidance_rows")) or 0) <= 0,
                    ),
                    (
                        "trusted_cycling_context_rows_missing",
                        movement_fp["trusted_cycling_context_rows"] <= 0,
                    ),
                )
                if failed
            ],
            {
                "biking_face_rows": movement.get("biking_face_rows"),
                "zone2_exact_heart_rate_rows": movement.get("zone2_exact_heart_rate_rows"),
                "zone2_target_band_rows": movement.get("zone2_target_band_rows"),
                "zone2_guidance_rows": movement.get("zone2_guidance_rows"),
                "zone2_payload_target_rows": movement.get("zone2_payload_target_rows"),
                "zone2_runtime_rows": movement.get("zone2_runtime_rows"),
                "trusted_cycling_context_rows": movement_fp["trusted_cycling_context_rows"],
            },
        ),
        item(
            "drive_payload_reject_legacy_unsigned",
            [
                reason
                for reason, failed in (
                    (
                        "agent_face_control_plane_verified_rows_missing",
                        int(finite_number(control.get("control_plane_verified_true")) or 0) <= 0,
                    ),
                    (
                        "payload_fingerprint_declared_rows_missing",
                        int(finite_number(control.get("payload_fingerprint_declared_true")) or 0) <= 0,
                    ),
                    (
                        "payload_fingerprint_verified_rows_missing",
                        int(finite_number(control.get("payload_fingerprint_verified_true")) or 0) <= 0,
                    ),
                    (
                        "marker_payload_sha256_rows_missing",
                        int(finite_number(control.get("marker_payload_sha256_rows")) or 0) <= 0,
                    ),
                    ("decision_authority_agent_missing", counter_count(control.get("decision_authorities"), "Agent") <= 0),
                    ("watch_role_executor_only_missing", counter_count(control.get("watch_roles"), "executor_only") <= 0),
                    ("control_plane_drive_missing", counter_count(control.get("control_planes"), "Drive") <= 0),
                )
                if failed
            ],
            {
                "control_plane_verified_true": control.get("control_plane_verified_true"),
                "payload_fingerprint_declared_true": control.get("payload_fingerprint_declared_true"),
                "payload_fingerprint_verified_true": control.get("payload_fingerprint_verified_true"),
                "marker_payload_sha256_rows": control.get("marker_payload_sha256_rows"),
                "decision_authorities": control.get("decision_authorities"),
                "watch_roles": control.get("watch_roles"),
                "control_planes": control.get("control_planes"),
            },
        ),
        item(
            "drive_root_cleanup_clean",
            [
                reason
                for reason, failed in (
                    ("drive_root_search_missing", not bool(drive_root.get("drive_root_search_present"))),
                    (
                        "drive_root_duplicate_names_present",
                        int(finite_number(drive_root.get("drive_root_duplicate_name_count")) or 0) != 0,
                    ),
                    (
                        "drive_root_cleanup_plan_not_clean",
                        clean_string(dict_value(drive_root.get("drive_root_cleanup_plan")).get("status")) != "clean",
                    ),
                    (
                        "single_agent_face_json_drive_candidate_missing",
                        int(finite_number(drive_root.get("agent_face_json_drive_search_count")) or 0) != 1,
                    ),
                    (
                        "latest_agent_face_json_drive_file_id_missing",
                        clean_string(drive_root.get("latest_agent_face_json_drive_file_id")) is None,
                    ),
                    (
                        "active_command_manifest_missing",
                        not active_command_manifest,
                    ),
                    (
                        "active_command_manifest_status_not_ready",
                        clean_string(active_command_manifest.get("status")) != "ready",
                    ),
                    (
                        "active_command_manifest_ready_false",
                        active_command_manifest.get("ready") is not True,
                    ),
                    (
                        "active_command_manifest_payload_sha_missing",
                        active_command_payload_sha is None,
                    ),
                    (
                        "active_command_manifest_payload_sha_mismatch",
                        drive_root_payload_sha is not None
                        and active_command_payload_sha is not None
                        and active_command_payload_sha != drive_root_payload_sha,
                    ),
                    (
                        "agent_face_payload_rejected_on_watch",
                        bool(agent_face_rejection.get("present")),
                    ),
                )
                if failed
            ],
            {
                "drive_root_search_present": drive_root.get("drive_root_search_present"),
                "drive_root_duplicate_name_count": drive_root.get("drive_root_duplicate_name_count"),
                "drive_root_cleanup_plan": drive_root.get("drive_root_cleanup_plan"),
                "active_command_manifest": active_command_manifest,
                "agent_face_json_drive_search_count": drive_root.get("agent_face_json_drive_search_count"),
                "latest_agent_face_json_drive_file_id": drive_root.get("latest_agent_face_json_drive_file_id"),
                "agent_face_json_sha256": drive_root.get("agent_face_json_sha256"),
                "agent_face_rejection": agent_face_rejection,
            },
        ),
        item(
            "raw_probe_cooldown_soak",
            [
                reason
                for reason, failed in (
                    ("multi_hour_soak_missing", duration_hours < 6.0),
                    (
                        "raw_probe_reference_rows_missing",
                        int(finite_number(compaction.get("raw_probe_reference_rows")) or 0) <= 0,
                    ),
                    (
                        "health_evidence_compaction_omitted_sources_missing",
                        not dict_value(compaction.get("omitted_sources")),
                    ),
                    ("raw_probe_rows_above_cooldown_budget", raw_probe_rows > raw_probe_budget),
                    (
                        "health_jsonl_events_per_hour_over_budget",
                        (finite_number(summary.get("event_rate_per_hour_exact")) or 0.0)
                        > WATCH5_16H_SOAK_MAX_HEALTH_EVENTS_PER_HOUR,
                    ),
                    (
                        "health_jsonl_bytes_per_hour_over_budget",
                        (finite_number(summary.get("bytes_per_hour_exact")) or 0.0)
                        > WATCH5_MAX_HEALTH_BYTES_PER_HOUR,
                    ),
                )
                if failed
            ],
            {
                "duration_hours": summary.get("duration_hours"),
                "raw_sensor_probe_rows": raw_probe_rows,
                "raw_probe_row_budget": raw_probe_budget,
                "raw_probe_reference_rows": compaction.get("raw_probe_reference_rows"),
                "raw_probe_reference_event_types": compaction.get("raw_probe_reference_event_types"),
            },
        ),
        item(
            "stress_prior_blending",
            [
                reason
                for reason, failed in (
                    ("stress_prior_rows_missing", stress_prior_rows <= 0),
                    ("stress_score_blended_with_prior_rows_missing", stress_prior_blended_true <= 0),
                    ("stress_prior_score_rows_missing", stress_prior_score_rows <= 0),
                    (
                        "stress_prior_score_rows_less_than_prior_rows",
                        0 < stress_prior_score_rows < stress_prior_rows,
                    ),
                    ("stress_prior_weight_rows_missing", stress_prior_weight_rows <= 0),
                    (
                        "stress_prior_weight_rows_less_than_prior_rows",
                        0 < stress_prior_weight_rows < stress_prior_rows,
                    ),
                    ("stress_prior_age_rows_missing", stress_prior_age_rows <= 0),
                    (
                        "stress_prior_age_rows_less_than_prior_rows",
                        0 < stress_prior_age_rows < stress_prior_rows,
                    ),
                    ("stress_prior_sources_missing", stress_prior_source_rows <= 0),
                    (
                        "stress_prior_sources_less_than_prior_rows",
                        0 < stress_prior_source_rows < stress_prior_rows,
                    ),
                    (
                        "stress_prior_requires_fresh_physiology_missing",
                        stress_prior_requires_fresh_true <= 0,
                    ),
                    (
                        "stress_prior_contributes_to_physiology_missing",
                        stress_prior_contributes_true <= 0,
                    ),
                    (
                        "physiology_fresh_signal_rows_missing",
                        physiology_fresh_signal_rows <= 0,
                    ),
                    (
                        "physiology_fresh_signal_count_rows_missing",
                        stats_count(executor.get("physiology_fresh_signal_count")) <= 0,
                    ),
                    (
                        "physiology_stress_prior_rows_missing",
                        physiology_stress_prior_rows <= 0,
                    ),
                    (
                        "physiology_stress_prior_weight_rows_missing",
                        stats_count(executor.get("physiology_stress_prior_weight_pct")) <= 0,
                    ),
                    (
                        "physiology_stress_prior_age_rows_missing",
                        stats_count(executor.get("physiology_stress_prior_age_min")) <= 0,
                    ),
                )
                if failed
            ],
            {
                "stress_prior_rows": stress_prior_rows,
                "stress_score_blended_with_prior_rows": stress_prior_blended_true,
                "stress_prior_requires_fresh_physiology_rows": stress_prior_requires_fresh_true,
                "stress_prior_contributes_to_physiology_rows": stress_prior_contributes_true,
                "stress_prior_score": stress.get("prior_score"),
                "stress_prior_weight": stress.get("prior_weight"),
                "stress_prior_age_ms": stress.get("prior_age_ms"),
                "stress_prior_sources": stress.get("prior_sources"),
                "physiology_fresh_signal_rows": physiology_fresh_signal_rows,
                "physiology_fresh_signal_count": executor.get("physiology_fresh_signal_count"),
                "physiology_stress_prior_rows": physiology_stress_prior_rows,
                "physiology_stress_prior_weight_pct": executor.get("physiology_stress_prior_weight_pct"),
                "physiology_stress_prior_age_min": executor.get("physiology_stress_prior_age_min"),
            },
        ),
        item(
            "runtime_gap_diagnostic",
            [
                reason
                for reason, failed in (
                    (
                        "long_runtime_gap_without_runtime_gap_diagnostic",
                        long_gap_observed
                        and diagnostic_rows <= 0,
                    ),
                    (
                        "runtime_gap_diagnostic_channels_missing",
                        diagnostic_rows > 0 and not diagnostic_channels,
                    ),
                    (
                        "runtime_gap_diagnostic_reasons_missing",
                        diagnostic_rows > 0 and not diagnostic_reasons,
                    ),
                    (
                        "runtime_gap_diagnostic_gap_ms_missing",
                        diagnostic_rows > 0 and stats_count(runtime_gaps.get("diagnostic_gap_ms")) <= 0,
                    ),
                    (
                        "runtime_gap_expected_intervals_missed_missing",
                        diagnostic_rows > 0
                        and stats_count(runtime_gaps.get("diagnostic_expected_intervals_missed")) <= 0,
                    ),
                    (
                        "runtime_gap_exceeds_mic_limit_evidence_missing",
                        diagnostic_rows > 0
                        and diagnostic_exceeds_mic_limit_true + diagnostic_exceeds_mic_limit_false <= 0,
                    ),
                    (
                        "runtime_gap_exceeds_mic_limit_true_missing",
                        mic_gap_exceeds_limit and diagnostic_rows > 0 and diagnostic_exceeds_mic_limit_true <= 0,
                    ),
                    ("mic_gap_summary_missing", mic_max_gap is None),
                    ("global_gap_summary_missing", global_max_gap is None),
                )
                if failed
            ],
            {
                "diagnostic_rows": diagnostic_rows,
                "diagnostic_channels": diagnostic_channels,
                "diagnostic_reasons": diagnostic_reasons,
                "diagnostic_gap_ms": runtime_gaps.get("diagnostic_gap_ms"),
                "diagnostic_expected_intervals_missed": runtime_gaps.get("diagnostic_expected_intervals_missed"),
                "diagnostic_exceeds_mic_continuity_limit_true": diagnostic_exceeds_mic_limit_true,
                "diagnostic_exceeds_mic_continuity_limit_false": diagnostic_exceeds_mic_limit_false,
                "mic_max_gap_ms": mic_max_gap,
                "global_max_gap_ms": global_max_gap,
                "long_gap_observed": long_gap_observed,
                "event_type_gap_count": len(list_value(runtime_gaps.get("event_types"))),
            },
        ),
        item(
            "package_versions_current_export_and_adb",
            [
                reason
                for reason, failed in (
                    ("package_version_rows_missing", int(finite_number(package_versions.get("rows")) or 0) <= 0),
                    (
                        "package_versions_not_current",
                        not bool(package_versions.get("current"))
                        and not bool(package_versions.get("package_versions_current")),
                    ),
                    ("app_version_not_current", not bool(package_versions.get("app_current"))),
                    ("watchface_version_not_current", not bool(package_versions.get("watchface_current"))),
                    (
                        "app_watchface_versions_not_aligned",
                        not bool(package_versions.get("app_watchface_version_aligned")),
                    ),
                )
                if failed
            ],
            {
                "rows": package_versions.get("rows"),
                "current": package_versions.get("current"),
                "package_versions_current": package_versions.get("package_versions_current"),
                "latest": package_versions.get("latest"),
                "blockers": package_versions.get("blockers"),
                "adb_final_install_proof_required": True,
            },
        ),
    ]
    by_id = {requirement["id"]: requirement for requirement in requirements}
    missing_ids = [item_id for item_id in FIELD_PROOF_REQUIREMENT_IDS if item_id not in by_id]
    extra_ids = [item_id for item_id in by_id if item_id not in FIELD_PROOF_REQUIREMENT_IDS]
    status_counts = Counter(requirement["status"] for requirement in requirements)
    failing_ids = [requirement["id"] for requirement in requirements if requirement["status"] == "fail"]
    warning_ids = [requirement["id"] for requirement in requirements if requirement["status"] == "warn"]
    overall = "fail" if failing_ids or missing_ids or extra_ids else "warn" if warning_ids else "pass"
    return {
        "schema_version": 1,
        "role": "agent_export_field_proof_status",
        "source_tracker": FIELD_PROOF_SOURCE_TRACKER,
        "status": overall,
        "requirement_count": len(requirements),
        "expected_requirement_count": len(FIELD_PROOF_REQUIREMENT_IDS),
        "status_counts": dict(status_counts),
        "requirement_ids": [requirement["id"] for requirement in requirements],
        "missing_requirement_ids": missing_ids,
        "extra_requirement_ids": extra_ids,
        "failing_requirement_ids": failing_ids,
        "warning_requirement_ids": warning_ids,
        "requirements": requirements,
        "requirements_by_id": by_id,
    }


def evidence_gap_summary(
    points: list[tuple[int, int, str, str]],
    first_ts: int | None = None,
    last_ts: int | None = None,
    limit: int = 8,
    min_report_gap_ms: int = DEFAULT_MAX_MIC_EVIDENCE_GAP_MS,
) -> dict[str, Any]:
    ordered = sorted(points, key=lambda item: (item[0], item[1]))
    gaps: list[dict[str, Any]] = []

    def add_gap(
        kind: str,
        start_ms: int,
        end_ms: int,
        before_type: str,
        after_type: str,
        before_file: str | None = None,
        after_file: str | None = None,
    ) -> None:
        gap_ms = end_ms - start_ms
        if gap_ms <= 0:
            return
        gap: dict[str, Any] = {
            "kind": kind,
            "start_ms": start_ms,
            "end_ms": end_ms,
            "gap_ms": gap_ms,
            "before_type": before_type,
            "after_type": after_type,
        }
        if before_file is not None:
            gap["before_file"] = before_file
        if after_file is not None:
            gap["after_file"] = after_file
        gaps.append(gap)

    if ordered:
        first_point = ordered[0]
        last_point = ordered[-1]
        if first_ts is not None and first_point[0] >= first_ts:
            add_gap(
                "coverage_start",
                first_ts,
                first_point[0],
                "export_start",
                first_point[2],
                None,
                first_point[3],
            )
        for left, right in zip(ordered, ordered[1:]):
            add_gap(
                "between_events",
                left[0],
                right[0],
                left[2],
                right[2],
                left[3],
                right[3],
            )
        if last_ts is not None and last_ts >= last_point[0]:
            add_gap(
                "coverage_end",
                last_point[0],
                last_ts,
                last_point[2],
                "export_end",
                last_point[3],
                None,
            )
    elif first_ts is not None and last_ts is not None and last_ts > first_ts:
        add_gap("missing_channel", first_ts, last_ts, "export_start", "export_end")

    gaps.sort(key=lambda item: item["gap_ms"], reverse=True)
    reported = [gap for gap in gaps if gap["gap_ms"] >= min_report_gap_ms]
    return {
        "points": len(ordered),
        "max_gap_ms": gaps[0]["gap_ms"] if gaps else (0 if ordered else None),
        "top_gaps": reported[:limit],
    }


def event_type_gap_summary(
    points_by_type: dict[str, list[tuple[int, int, str, str]]],
    limit: int = 12,
    min_report_gap_ms: int = DEFAULT_MAX_MIC_EVIDENCE_GAP_MS,
) -> list[dict[str, Any]]:
    summaries: list[dict[str, Any]] = []
    for event_type, points in points_by_type.items():
        if len(points) < 2:
            continue
        summary = evidence_gap_summary(
            points,
            limit=1,
            min_report_gap_ms=0,
        )
        max_gap_ms = summary.get("max_gap_ms")
        if not isinstance(max_gap_ms, int) or max_gap_ms < min_report_gap_ms:
            continue
        top_gap = summary.get("top_gaps", [{}])[0]
        summaries.append(
            {
                "type": event_type,
                "points": len(points),
                "max_gap_ms": max_gap_ms,
                "start_ms": top_gap.get("start_ms"),
                "end_ms": top_gap.get("end_ms"),
                "before_file": top_gap.get("before_file"),
                "after_file": top_gap.get("after_file"),
            }
        )
    summaries.sort(key=lambda item: item["max_gap_ms"], reverse=True)
    return summaries[:limit]


def append_finite(values: list[float], value: Any) -> None:
    number = finite_number(value)
    if number is not None:
        values.append(number)


def first_present(row: dict[str, Any], *keys: str) -> Any:
    for key in keys:
        if key in row:
            return row.get(key)
    return None


def motion_summary_value(row: dict[str, Any], event_type: str | None, event_key: str, snapshot_key: str) -> Any:
    if event_type == "motion_summary" and event_key in row:
        return row.get(event_key)
    return row.get(snapshot_key)


def append_non_negative_count(values: list[float], value: Any) -> None:
    number = finite_int(value)
    if number is not None and number >= 0:
        values.append(float(number))


def number_list(value: Any) -> list[float]:
    if not isinstance(value, list):
        return []
    return [number for number in (finite_number(item) for item in value) if number is not None]


def int_list(value: Any) -> list[int]:
    if not isinstance(value, list):
        return []
    return [number for number in (finite_int(item) for item in value) if number is not None]


def rr_step_artifact(rr_ms: float, previous_rr_ms: float) -> bool:
    if previous_rr_ms <= 0:
        return False
    return (
        abs(rr_ms - previous_rr_ms) > SAMSUNG_IBI_PACKET_MAX_RR_STEP_MS
        and abs(rr_ms - previous_rr_ms) / previous_rr_ms > SAMSUNG_IBI_PACKET_MAX_RR_STEP_RATIO
    )


def rmssd_ms(values: list[float]) -> float | None:
    if len(values) < 2:
        return None
    squared_diffs = [(current - previous) ** 2 for previous, current in zip(values, values[1:])]
    return math.sqrt(sum(squared_diffs) / len(squared_diffs))


def samsung_ibi_short_clean_run_candidate(row: dict[str, Any]) -> dict[str, float] | None:
    ibi_values = number_list(row.get("samsung_heart_rate_continuous_ibi_ms"))
    ibi_status = int_list(row.get("samsung_heart_rate_continuous_ibi_status"))
    if not ibi_values:
        return None
    best: list[float] = []
    current: list[float] = []

    def qualifies(run: list[float]) -> bool:
        return (
            len(run) >= SAMSUNG_IBI_PACKET_MIN_CLEAN_RR_INTERVALS
            and sum(run) >= SAMSUNG_IBI_PACKET_MIN_WINDOW_MS
        )

    def finish_run() -> None:
        nonlocal best, current
        if qualifies(current):
            best = list(current)
        current = []

    for index, rr_ms in enumerate(ibi_values):
        status = ibi_status[index] if index < len(ibi_status) else 0
        usable = (
            status == 0
            and SAMSUNG_IBI_PACKET_MIN_RR_MS <= rr_ms <= SAMSUNG_IBI_PACKET_MAX_RR_MS
        )
        if not usable:
            finish_run()
            continue
        if current and rr_step_artifact(rr_ms, current[-1]):
            finish_run()
        current.append(rr_ms)
    finish_run()
    if not best:
        return None
    rmssd = rmssd_ms(best)
    if rmssd is None:
        return None
    return {
        "clean_rr_count": float(len(best)),
        "window_ms": float(sum(best)),
        "rmssd_ms": rmssd,
    }


def number_for_message(value: float | None) -> str:
    if value is None or not math.isfinite(value):
        return str(value)
    formatted = f"{value:.6f}".rstrip("0").rstrip(".")
    return formatted if "." in formatted else f"{formatted}.0"


def parse_event_type_rate(value: str) -> tuple[str, float]:
    if ":" not in value:
        raise argparse.ArgumentTypeError("expected TYPE:RATE")
    event_type, rate_text = (part.strip() for part in value.split(":", 1))
    if not event_type:
        raise argparse.ArgumentTypeError("event type must be nonblank")
    try:
        rate = float(rate_text)
    except ValueError as exc:
        raise argparse.ArgumentTypeError("rate must be numeric") from exc
    if not math.isfinite(rate) or rate < 0:
        raise argparse.ArgumentTypeError("rate must be finite and non-negative")
    return event_type, rate


def feedback_number_key(value: float) -> str:
    formatted = f"{value:.6f}".rstrip("0").rstrip(".")
    return formatted or "0"


def parse_priority_feedback_event_requirement(value: str) -> str:
    parts = [part.strip() for part in value.split(":")]
    if len(parts) not in (5, 6):
        raise argparse.ArgumentTypeError(
            "expected TARGET:OUTCOME:REASON:COMPETING_MODE:MARGIN[:FEEDBACK_KEY]"
        )
    for label, part in zip(
        ("target", "outcome", "reason", "competing mode"),
        parts[:4],
    ):
        if not part:
            raise argparse.ArgumentTypeError(f"{label} must be nonblank")
    try:
        margin = float(parts[4])
    except ValueError as exc:
        raise argparse.ArgumentTypeError("margin must be numeric") from exc
    if not math.isfinite(margin):
        raise argparse.ArgumentTypeError("margin must be finite")
    parts[4] = feedback_number_key(margin)
    if len(parts) == 6 and not parts[5]:
        raise argparse.ArgumentTypeError("feedback key must be nonblank")
    return ":".join(parts)


def apply_watch5_16h_soak_preset(args: argparse.Namespace) -> None:
    if not args.watch5_16h_soak and not preset_enabled(args, "watch5-16h-soak"):
        return

    args.require_valid_jsonl = True
    args.require_mic = True
    args.require_16h = True
    args.require_battery_rows = True
    args.require_current_battery_profile = True
    args.require_samsung_sdk_audit = True
    args.require_samsung_sdk_available = True
    args.require_samsung_platform_connected = True
    args.require_samsung_ibi_ready = True
    args.require_samsung_heart_rate_tracker_started = True
    args.require_samsung_ibi_packets = True
    args.require_hrv_evidence = True
    args.require_accepted_hrv = True
    args.require_movement_evidence = True
    args.require_stress_model_evidence = True
    args.require_stress_hrv_evidence = True
    args.require_health_snapshots = True
    args.require_recording_started_health_snapshot = True
    args.require_health_snapshot_runtime_evidence = True
    args.require_health_snapshot_samsung_stream_evidence = True
    args.require_drive_account_evidence = True
    args.require_drive_manifest_evidence = True
    args.require_drive_manifest_clean = True
    args.require_agent_executor_evidence = True
    args.require_agent_executor_health_snapshot = True
    args.require_agent_executor_dynamic_face = True
    args.require_agent_executor_complication = True
    args.require_agent_overlay_audit = True
    args.require_agent_update_bundle = True
    args.require_mic_contract_executor_evidence = True
    args.require_adaptive_battery_executor_evidence = True
    args.require_capability_profile_executor_evidence = True
    args.require_physiology_executor_evidence = True
    args.require_movement_mode_executor_evidence = True

    if args.min_hours is None or args.min_hours < WATCH5_16H_SOAK_MIN_HOURS:
        args.min_hours = WATCH5_16H_SOAK_MIN_HOURS
    if (
        args.max_health_events_per_hour is None
        or args.max_health_events_per_hour > WATCH5_16H_SOAK_MAX_HEALTH_EVENTS_PER_HOUR
    ):
        args.max_health_events_per_hour = WATCH5_16H_SOAK_MAX_HEALTH_EVENTS_PER_HOUR

    event_rate_caps: dict[str, float] = {}
    for event_type, limit in args.max_event_type_rate:
        event_rate_caps[event_type] = min(event_rate_caps.get(event_type, limit), limit)
    for event_type, limit in WATCH5_16H_SOAK_EVENT_RATE_LIMITS:
        event_rate_caps[event_type] = min(event_rate_caps.get(event_type, limit), limit)
    args.max_event_type_rate = list(event_rate_caps.items())


def append_missing(values: list[str], required: tuple[str, ...]) -> None:
    seen = set(values)
    for item in required:
        if item not in seen:
            values.append(item)
            seen.add(item)


def apply_watch5_priority_learning_preset(args: argparse.Namespace) -> None:
    if not args.watch5_priority_learning and not preset_enabled(args, "watch5-priority-learning"):
        return

    args.require_priority_feedback = True
    args.require_priority_feedback_signatures = True
    args.require_priority_feedback_embedded_signatures = True
    args.require_priority_feedback_freshness = True
    args.require_priority_feedback_decay = True
    args.require_priority_feedback_protected_competitor = True
    args.require_priority_feedback_unprotected_competitor = True
    args.require_priority_feedback_schema_version = 1
    args.require_priority_feedback_decision_signature_version = 1
    args.require_priority_feedback_embedded_decision_signature_version = 1
    args.min_priority_feedback_keys = max(
        args.min_priority_feedback_keys or 0,
        WATCH5_PRIORITY_LEARNING_MIN_KEYS,
    )
    append_missing(args.require_priority_feedback_target, WATCH5_PRIORITY_LEARNING_TARGETS)
    append_missing(args.require_priority_feedback_target_outcome, WATCH5_PRIORITY_LEARNING_TARGET_OUTCOMES)
    append_missing(args.require_priority_feedback_competitor_source, WATCH5_PRIORITY_LEARNING_COMPETITOR_SOURCES)
    append_missing(args.require_priority_feedback_key, WATCH5_PRIORITY_LEARNING_KEYS)
    append_missing(args.require_priority_feedback_event, WATCH5_PRIORITY_LEARNING_EVENTS)


def normalize_preset(value: str) -> str:
    normalized = value.strip().lower().replace("_", "-")
    aliases = {
        "watch5-pro-16h-soak": "watch5-16h-soak",
        "watch5pro-16h-soak": "watch5-16h-soak",
        "watch5-soak": "watch5-16h-soak",
        "16h-soak": "watch5-16h-soak",
        "priority-learning": "watch5-priority-learning",
        "watch5-pro-priority-learning": "watch5-priority-learning",
        "watch5pro-priority-learning": "watch5-priority-learning",
    }
    normalized = aliases.get(normalized, normalized)
    if normalized not in {"watch5-16h-soak", "watch5-priority-learning"}:
        raise argparse.ArgumentTypeError(
            "expected one of: watch5-16h-soak, watch5-pro-16h-soak, "
            "watch5-priority-learning, priority-learning"
        )
    return normalized


def preset_enabled(args: argparse.Namespace, preset: str) -> bool:
    return preset in set(args.preset or [])


def newer_observation(
    current: tuple[int, int, int] | None,
    timestamp: int | None,
    sequence: int,
) -> tuple[int, int, int]:
    candidate = (1 if timestamp is not None else 0, timestamp or 0, sequence)
    if current is None or candidate > current:
        return candidate
    return current


def priority_feedback_sample(
    row: dict[str, Any],
    event: dict[str, Any],
    event_type: str,
    timestamp: int | None,
) -> dict[str, Any]:
    result: dict[str, Any] = {}
    if timestamp is not None:
        result["timestamp_ms"] = timestamp
    result["type"] = event_type
    for source_key, target_key in (
        ("target", "target"),
        ("feedback_key", "feedback_key"),
        ("feedback_key_source", "feedback_key_source"),
        ("feedback_key_generated", "feedback_key_generated"),
        ("outcome", "outcome"),
        ("reason", "reason"),
        ("effective_priority", "effective_priority"),
        ("base_priority", "base_priority"),
        ("mode", "mode"),
        ("priority_age_ms", "priority_age_ms"),
        ("priority_future_skew_ms", "priority_future_skew_ms"),
        ("priority_timestamp_fault", "priority_timestamp_fault"),
        ("priority_fresh_for_ms", "priority_fresh_for_ms"),
        ("priority_requested_fresh_for_ms", "priority_requested_fresh_for_ms"),
        ("priority_decay_per_hour", "priority_decay_per_hour"),
        ("priority_requested_decay_per_hour", "priority_requested_decay_per_hour"),
        ("priority_reason", "priority_reason"),
        ("priority_margin", "priority_margin"),
        ("selected", "selected"),
        ("candidate", "candidate"),
        ("visible_line_count", "visible_line_count"),
        ("min_visible_lines", "min_visible_lines"),
        ("min_takeover_priority", "min_takeover_priority"),
        ("competing_mode", "competing_mode"),
        ("competing_priority", "competing_priority"),
        ("competing_priority_source", "competing_priority_source"),
        ("competing_protected", "competing_protected"),
    ):
        value = event.get(source_key)
        if value is not None:
            result[target_key] = value
    signature = clean_string(event.get("decision_signature"))
    if signature is None:
        signature = clean_string(row.get("agent_face_decision_signature"))
    if signature is not None:
        result["decision_signature"] = signature
    signature_version = finite_int(event.get("decision_signature_version"))
    if signature_version is None:
        signature_version = finite_int(row.get("agent_face_decision_signature_version"))
    if signature_version is not None:
        result["decision_signature_version"] = signature_version
    return result


def new_priority_feedback_key_state(feedback_key: str) -> dict[str, Any]:
    return {
        "feedback_key": feedback_key,
        "events": 0,
        "targets": Counter(),
        "outcomes": Counter(),
        "target_outcomes": Counter(),
        "reasons": Counter(),
        "competing_modes": Counter(),
        "competing_priority_sources": Counter(),
        "selected_events": 0,
        "candidate_events": 0,
        "competing_protected_events": 0,
        "competing_unprotected_events": 0,
        "priority_margins": [],
        "effective_priorities": [],
        "base_priorities": [],
        "priority_freshness_ms": [],
        "priority_requested_freshness_ms": [],
        "priority_decay_per_hour": [],
        "priority_requested_decay_per_hour": [],
        "decision_signature_versions": Counter(),
        "embedded_decision_signature_versions": Counter(),
        "latest_observation": None,
        "latest_event": None,
    }


def priority_feedback_key_summary(state: dict[str, Any]) -> dict[str, Any]:
    result: dict[str, Any] = {
        "feedback_key": state["feedback_key"],
        "events": state["events"],
        "targets": dict(state["targets"].most_common()),
        "outcomes": dict(state["outcomes"].most_common()),
        "target_outcomes": dict(state["target_outcomes"].most_common()),
        "reasons": dict(state["reasons"].most_common()),
        "competing_modes": dict(state["competing_modes"].most_common()),
        "competing_priority_sources": dict(state["competing_priority_sources"].most_common()),
        "selected_events": state["selected_events"],
        "candidate_events": state["candidate_events"],
        "competing_protected_events": state["competing_protected_events"],
        "competing_unprotected_events": state["competing_unprotected_events"],
        "priority_margin": numeric_summary(state["priority_margins"]),
        "effective_priority": numeric_summary(state["effective_priorities"]),
        "base_priority": numeric_summary(state["base_priorities"]),
        "priority_fresh_for_ms": numeric_summary(state["priority_freshness_ms"]),
        "priority_requested_fresh_for_ms": numeric_summary(state["priority_requested_freshness_ms"]),
        "priority_decay_per_hour": numeric_summary(state["priority_decay_per_hour"]),
        "priority_requested_decay_per_hour": numeric_summary(state["priority_requested_decay_per_hour"]),
        "decision_signature_versions": dict(state["decision_signature_versions"].most_common()),
        "embedded_decision_signature_versions": dict(
            state["embedded_decision_signature_versions"].most_common()
        ),
    }
    latest_event = state.get("latest_event")
    if latest_event is not None:
        result["latest_event"] = latest_event
    return result


def analyze(root: Path) -> dict[str, Any]:
    files = jsonl_files(root)
    diagnostic_segments = analyze_diagnostic_segments(root)
    drive_background_status = analyze_agent_face_background_status(root)
    type_counts: Counter[str] = Counter()
    type_bytes: Counter[str] = Counter()
    watch_models: Counter[str] = Counter()
    app_version_names: Counter[str] = Counter()
    app_version_codes: Counter[str] = Counter()
    watchface_version_names: Counter[str] = Counter()
    watchface_version_codes: Counter[str] = Counter()
    watchface_version_aligned_true = 0
    watchface_version_aligned_false = 0
    package_version_rows = 0
    latest_package_version_observation: tuple[int, int] | None = None
    latest_package_versions: dict[str, Any] = {}
    chunk_durations: Counter[int] = Counter()
    audio_read_buffers: Counter[int] = Counter()
    sample_rates: Counter[int] = Counter()
    aac_bit_rates: Counter[int] = Counter()
    latest_chunk_duration_ms: int | None = None
    latest_audio_read_buffer_ms: int | None = None
    latest_sample_rate_hz: int | None = None
    latest_aac_bit_rate_bps: int | None = None
    latest_chunk_duration_observation: tuple[int, int, int] | None = None
    latest_audio_read_buffer_observation: tuple[int, int, int] | None = None
    latest_sample_rate_observation: tuple[int, int, int] | None = None
    latest_aac_bit_rate_observation: tuple[int, int, int] | None = None
    battery_profile_latest: dict[str, Any] = {}
    battery_profile_counts: dict[str, Counter[str]] = {
        key: Counter()
        for _, key, _, _ in EXPECTED_BATTERY_PROFILE_FIELDS
    }
    battery_profile_observations: dict[str, tuple[int, int, int] | None] = {
        key: None
        for _, key, _, _ in EXPECTED_BATTERY_PROFILE_FIELDS
    }
    battery_rows: list[dict[str, Any]] = []
    parse_errors: list[str] = []

    total_events = 0
    total_bytes = sum(path.stat().st_size for path in files)
    first_ts: int | None = None
    last_ts: int | None = None

    mic_rows = 0
    recording_false = 0
    audio_record_false = 0
    mic_hardware_false = 0
    mic_silenced_true = 0
    mic_timestamps: list[int] = []
    mic_heartbeat_rows = 0
    mic_heartbeat_reasons: Counter[str] = Counter()
    mic_heartbeat_intervals: list[float] = []
    latest_mic_observation: dict[str, Any] = {}
    latest_mic_observation_key: tuple[int, int] | None = None
    movement_rows = 0
    movement_active_true = 0
    movement_active_false = 0
    movement_timestamps: list[int] = []
    movement_sources: Counter[str] = Counter()
    movement_activity_states: Counter[str] = Counter()
    movement_exercise_types: Counter[str] = Counter()
    movement_daily_metrics: Counter[str] = Counter()
    movement_stress_display_blockers: Counter[str] = Counter()
    movement_steps_rates: list[float] = []
    movement_distance_rates: list[float] = []
    movement_calorie_rates: list[float] = []
    motion_summary_sample_counts: list[float] = []
    motion_summary_sample_rates: list[float] = []
    motion_summary_mean_magnitudes: list[float] = []
    motion_summary_std_magnitudes: list[float] = []
    motion_summary_min_magnitudes: list[float] = []
    motion_summary_max_magnitudes: list[float] = []
    motion_summary_max_deltas: list[float] = []
    motion_summary_std_x: list[float] = []
    motion_summary_std_y: list[float] = []
    motion_summary_std_z: list[float] = []
    motion_summary_active_counts: list[float] = []
    motion_summary_active_streak_durations: list[float] = []
    motion_summary_active_reasons: Counter[str] = Counter()
    movement_observed_rate_rows = 0
    movement_observed_rate_stale_true = 0
    movement_observed_rate_reasons: Counter[str] = Counter()
    movement_steps_rates_observed: list[float] = []
    movement_distance_rates_observed: list[float] = []
    movement_calorie_rates_observed: list[float] = []
    explicit_biking_rows = 0
    inferred_cycling_candidate_rows = 0
    cycling_inferred_evidence_rows = 0
    biking_face_rows = 0
    zone2_exact_heart_rate_rows = 0
    zone2_target_band_rows = 0
    zone2_guidance_rows = 0
    zone2_payload_target_rows = 0
    zone2_runtime_rows = 0
    stress_movement_blocked_rows = 0
    stress_exercise_blocked_rows = 0
    drive_statuses: Counter[str] = Counter()
    drive_operations: Counter[str] = Counter()
    drive_stages: Counter[str] = Counter()
    drive_failed_stages: Counter[str] = Counter()
    drive_error_kinds: Counter[str] = Counter()
    drive_http_codes: Counter[str] = Counter()
    drive_success_true = 0
    drive_success_false = 0
    drive_diagnostic_rows = 0
    drive_consecutive_failures: list[float] = []
    drive_token_refresh_counts: list[float] = []
    drive_folder_known_true = 0
    drive_folder_known_false = 0
    drive_account_rows = 0
    drive_account_emails: Counter[str] = Counter()
    drive_account_permission_ids: Counter[str] = Counter()
    drive_account_identity_error_kinds: Counter[str] = Counter()
    drive_manifest_rows = 0
    drive_manifest_success_true = 0
    drive_manifest_success_false = 0
    drive_manifest_verified_true = 0
    drive_manifest_verified_false = 0
    drive_manifest_operations: Counter[str] = Counter()
    drive_manifest_statuses: Counter[str] = Counter()
    drive_manifest_kinds: Counter[str] = Counter()
    drive_manifest_actions: Counter[str] = Counter()
    drive_manifest_reasons: Counter[str] = Counter()
    drive_manifest_error_kinds: Counter[str] = Counter()
    drive_manifest_local_size_bytes: list[float] = []
    drive_manifest_remote_size_bytes: list[float] = []
    drive_manifest_local_bytes_by_kind: Counter[str] = Counter()
    drive_manifest_local_bytes_by_operation: Counter[str] = Counter()
    recording_upload_budget_rows = 0
    recording_upload_strategies: Counter[str] = Counter()
    recording_upload_budget_reasons: Counter[str] = Counter()
    recording_upload_batch_limits: list[float] = []
    recording_upload_pending_at_decision: list[float] = []
    recording_upload_expected_remaining_after_batch: list[float] = []
    recording_upload_last_batch_attempted: list[float] = []
    recording_upload_last_batch_succeeded: list[float] = []
    recording_upload_last_batch_failed: list[float] = []
    recording_upload_last_batch_remaining: list[float] = []
    drive_transfer_attribution_rows = 0
    drive_transfer_session_operations: Counter[str] = Counter()
    drive_transfer_session_reasons: Counter[str] = Counter()
    drive_transfer_last_directions: Counter[str] = Counter()
    drive_transfer_last_kinds: Counter[str] = Counter()
    drive_transfer_recording_upload_rows = 0
    drive_transfer_session_file_counts: list[float] = []
    drive_transfer_session_success_counts: list[float] = []
    drive_transfer_session_failure_counts: list[float] = []
    drive_transfer_session_verified_counts: list[float] = []
    drive_transfer_session_bytes: list[float] = []
    drive_transfer_session_uploaded_bytes: list[float] = []
    drive_transfer_session_downloaded_bytes: list[float] = []
    drive_transfer_session_succeeded_bytes: list[float] = []
    drive_transfer_session_failed_bytes: list[float] = []
    drive_transfer_session_duration_ms: list[float] = []
    drive_transfer_session_average_bytes_per_second: list[float] = []
    drive_transfer_session_battery_delta_percent: list[float] = []
    drive_transfer_session_battery_drain_percent_per_hour: list[float] = []
    agent_face_control_plane_rows = 0
    agent_face_control_plane_verified_true = 0
    agent_face_control_plane_verified_false = 0
    agent_face_payload_fingerprint_declared_true = 0
    agent_face_payload_fingerprint_declared_false = 0
    agent_face_payload_fingerprint_verified_true = 0
    agent_face_payload_fingerprint_verified_false = 0
    agent_face_marker_payload_sha256_rows = 0
    agent_face_marker_payload_bytes_rows = 0
    agent_face_payload_schema_versions: Counter[str] = Counter()
    agent_face_decision_authorities: Counter[str] = Counter()
    agent_face_watch_roles: Counter[str] = Counter()
    agent_face_control_planes: Counter[str] = Counter()
    agent_face_executor_boundaries: Counter[str] = Counter()
    agent_face_decision_ids: Counter[str] = Counter()
    agent_face_standing_directive_rows = 0
    agent_face_standing_directive_names: Counter[str] = Counter()
    agent_face_standing_directive_required_signals: Counter[str] = Counter()
    agent_face_standing_directive_feedback_keys: Counter[str] = Counter()
    agent_face_rejection_rows = 0
    agent_face_rejection_reasons: Counter[str] = Counter()
    agent_face_rejection_actions: Counter[str] = Counter()
    agent_face_rejection_top_level_keys: Counter[str] = Counter()
    agent_face_rejection_payload_sha256: Counter[str] = Counter()
    agent_face_rejection_json_object_valid_true = 0
    agent_face_rejection_json_object_valid_false = 0
    latest_agent_face_rejection: dict[str, Any] = {}
    health_upload_statuses: Counter[str] = Counter()
    health_uploaded_paths: Counter[str] = Counter()
    health_failed_paths: Counter[str] = Counter()
    hrv_rows = 0
    hrv_accepted_rows = 0
    hrv_rejected_rows = 0
    hrv_latest_evidence_rows = 0
    hrv_available_true = 0
    hrv_available_false = 0
    hrv_sources: Counter[str] = Counter()
    hrv_sample_qualities: Counter[str] = Counter()
    hrv_rejection_reasons: Counter[str] = Counter()
    hrv_rmssd_values: list[float] = []
    hrv_rejected_rmssd_values: list[float] = []
    hrv_quality_values: list[float] = []
    hrv_rejected_quality_values: list[float] = []
    hrv_window_values: list[float] = []
    hrv_sdnn_values: list[float] = []
    hrv_pnn50_values: list[float] = []
    hrv_mean_heart_rate_values: list[float] = []
    hrv_clean_rr_counts: list[float] = []
    hrv_raw_rr_counts: list[float] = []
    hrv_rejected_rr_counts: list[float] = []
    hrv_low_confidence_rr_counts: list[float] = []
    hrv_clear_accepted_rows = 0
    hrv_clear_accepted_with_previous_rows = 0
    hrv_clear_accepted_without_previous_rows = 0
    hrv_preserved_accepted_rows = 0
    hrv_clear_accepted_reasons: Counter[str] = Counter()
    hrv_preserved_accepted_reasons: Counter[str] = Counter()
    stress_rows = 0
    stress_available_true = 0
    stress_available_false = 0
    stress_displayable_true = 0
    stress_displayable_false = 0
    stress_scores: list[float] = []
    stress_confidences: list[float] = []
    stress_model_versions: Counter[str] = Counter()
    stress_primary_drivers: Counter[str] = Counter()
    stress_drivers: Counter[str] = Counter()
    stress_display_blockers: Counter[str] = Counter()
    stress_signal_alignments: Counter[str] = Counter()
    stress_hr_score_values: list[float] = []
    stress_hrv_score_values: list[float] = []
    stress_eda_score_values: list[float] = []
    stress_hr_weight_values: list[float] = []
    stress_hrv_weight_values: list[float] = []
    stress_eda_weight_values: list[float] = []
    stress_hrv_quality_weight_values: list[float] = []
    stress_hrv_diagnostic_adjustments: list[float] = []
    stress_signal_confidence_adjustments: list[float] = []
    stress_signal_skews: list[float] = []
    stress_prior_rows = 0
    stress_prior_blended_true = 0
    stress_prior_blended_false = 0
    stress_prior_requires_fresh_true = 0
    stress_prior_requires_fresh_false = 0
    stress_prior_contributes_true = 0
    stress_prior_contributes_false = 0
    stress_prior_scores: list[float] = []
    stress_prior_weights: list[float] = []
    stress_prior_ages_ms: list[float] = []
    stress_prior_original_confidences: list[float] = []
    stress_prior_sources: Counter[str] = Counter()
    stress_hr_only_fallback_rows = 0
    stress_hrv_only_fallback_rows = 0
    stress_hr_component_rows = 0
    stress_hrv_component_rows = 0
    stress_hrv_scored_component_rows = 0
    stress_eda_component_rows = 0
    stress_compacted_rows = 0
    stress_compaction_versions: Counter[str] = Counter()
    stress_omitted_sources: Counter[str] = Counter()
    stress_raw_probe_reference_rows = 0
    health_evidence_compacted_rows = 0
    health_evidence_compacted_event_types: Counter[str] = Counter()
    health_evidence_compaction_versions: Counter[str] = Counter()
    health_evidence_omitted_sources: Counter[str] = Counter()
    health_evidence_raw_probe_reference_rows = 0
    health_evidence_raw_probe_reference_event_types: Counter[str] = Counter()
    agent_face_payload_compacted_rows = 0
    agent_face_payload_compacted_event_types: Counter[str] = Counter()
    agent_face_payload_compaction_markers: Counter[str] = Counter()
    agent_face_payload_compaction_versions: Counter[str] = Counter()
    agent_face_payload_omitted_sources: Counter[str] = Counter()
    battery_runtime_rows = 0
    battery_attribution_rows = 0
    battery_attribution_complete_rows = 0
    battery_attribution_missing_fields: Counter[str] = Counter()
    battery_attribution_confidences: Counter[str] = Counter()
    battery_attribution_active: Counter[str] = Counter()
    battery_attribution_audio_rates: list[float] = []
    battery_attribution_upload_rates: list[float] = []
    battery_attribution_health_sensor_rates: list[float] = []
    battery_attribution_render_rates: list[float] = []
    battery_attribution_idle_rates: list[float] = []
    battery_attribution_total_rates: list[float] = []
    health_snapshot_rows = 0
    health_snapshot_reasons: Counter[str] = Counter()
    health_snapshot_startup_rows = 0
    health_snapshot_startup_runtime_rows = 0
    health_snapshot_periodic_rows = 0
    health_snapshot_periodic_runtime_rows = 0
    health_snapshot_periodic_samsung_stream_rows = 0
    health_snapshot_periodic_samsung_stream_fresh_rows = 0
    health_snapshot_other_rows = 0
    health_snapshot_runtime_rows = 0
    health_snapshot_drive_account_rows = 0
    health_snapshot_samsung_stream_rows = 0
    health_snapshot_samsung_stream_fresh_rows = 0
    agent_executor_rows = 0
    agent_executor_authority_true = 0
    agent_executor_authority_false = 0
    agent_executor_boss_true = 0
    agent_executor_boss_false = 0
    agent_executor_employee_true = 0
    agent_executor_employee_false = 0
    agent_executor_relationships: Counter[str] = Counter()
    agent_executor_allowed_autonomy_rows = 0
    agent_executor_allowed_autonomy_complete_rows = 0
    agent_executor_never_allowed_rows = 0
    agent_executor_never_allowed_complete_rows = 0
    agent_executor_must_report_overlay_true = 0
    agent_executor_must_report_overlay_false = 0
    agent_executor_event_types: Counter[str] = Counter()
    agent_executor_schema_versions: Counter[str] = Counter()
    agent_executor_decision_authorities: Counter[str] = Counter()
    agent_executor_roles: Counter[str] = Counter()
    agent_executor_outcomes: Counter[str] = Counter()
    agent_executor_mic_states: Counter[str] = Counter()
    agent_executor_mic_actions: Counter[str] = Counter()
    agent_executor_mic_capturing_true = 0
    agent_executor_mic_capturing_false = 0
    agent_executor_mic_blocks_true = 0
    agent_executor_mic_blocks_false = 0
    agent_executor_battery_pressures: Counter[str] = Counter()
    agent_executor_battery_mic_always_on_true = 0
    agent_executor_battery_mic_always_on_false = 0
    agent_executor_battery_non_mic_sensor_tracking_true = 0
    agent_executor_battery_non_mic_sensor_tracking_false = 0
    agent_executor_battery_charging_sensor_suppression_enabled_true = 0
    agent_executor_battery_charging_sensor_suppression_enabled_false = 0
    agent_executor_battery_charging_sensor_suppressed_true = 0
    agent_executor_battery_charging_sensor_suppressed_false = 0
    agent_executor_battery_charging_sensor_suppression_reasons: Counter[str] = Counter()
    agent_executor_charging_policy_rows = 0
    agent_executor_charging_mic_always_on_true = 0
    agent_executor_charging_mic_always_on_false = 0
    agent_executor_charging_non_mic_sensor_tracking_true = 0
    agent_executor_charging_non_mic_sensor_tracking_false = 0
    agent_executor_charging_sensor_suppression_enabled_true = 0
    agent_executor_charging_sensor_suppression_enabled_false = 0
    agent_executor_charging_sensor_suppressed_true = 0
    agent_executor_charging_sensor_suppressed_false = 0
    agent_executor_charging_sensor_suppression_reasons: Counter[str] = Counter()
    agent_executor_battery_interval_rows = 0
    agent_executor_capability_watch_families: Counter[str] = Counter()
    agent_executor_capability_microphones: Counter[str] = Counter()
    agent_executor_capability_drive_sync: Counter[str] = Counter()
    agent_executor_capability_live_hr: Counter[str] = Counter()
    agent_executor_capability_live_hrv: Counter[str] = Counter()
    agent_executor_capability_movement: Counter[str] = Counter()
    agent_executor_capability_background_images: Counter[str] = Counter()
    agent_executor_capability_blocker_rows = 0
    agent_executor_physiology_states: Counter[str] = Counter()
    agent_executor_physiology_drivers: Counter[str] = Counter()
    agent_executor_physiology_confidence_positive_rows = 0
    agent_executor_physiology_evidence_rows = 0
    agent_executor_physiology_fresh_signal_rows = 0
    agent_executor_physiology_fresh_signal_counts: list[float] = []
    agent_executor_physiology_component_score_rows = 0
    agent_executor_physiology_heart_rate_score_rows = 0
    agent_executor_physiology_hrv_score_rows = 0
    agent_executor_physiology_stress_model_score_rows = 0
    agent_executor_physiology_stress_prior_rows = 0
    agent_executor_physiology_stress_prior_weights: list[float] = []
    agent_executor_physiology_stress_prior_ages_min: list[float] = []
    agent_executor_physiology_heart_rate_baseline_maturity_values: list[float] = []
    agent_executor_physiology_hrv_baseline_maturity_values: list[float] = []
    agent_executor_movement_modes: Counter[str] = Counter()
    agent_executor_movement_sources: Counter[str] = Counter()
    agent_executor_standing_directive_rows = 0
    agent_executor_standing_directive_names: Counter[str] = Counter()
    agent_executor_standing_directive_required_signals: Counter[str] = Counter()
    agent_executor_standing_directive_feedback_keys: Counter[str] = Counter()
    agent_executor_movement_suppresses_true = 0
    agent_executor_movement_suppresses_false = 0
    agent_executor_movement_evidence_rows = 0
    agent_executor_health_snapshot_rows = 0
    agent_executor_dynamic_face_rows = 0
    agent_executor_complication_rows = 0
    agent_executor_operational_chatter_primary_rows = 0
    agent_executor_operational_chatter_primary_mode_rows = 0
    agent_executor_operational_chatter_primary_text_rows = 0
    agent_executor_operational_chatter_primary_modes: Counter[str] = Counter()
    agent_executor_operational_chatter_primary_text_fields: Counter[str] = Counter()
    agent_overlay_audit_rows = 0
    agent_overlay_required_true = 0
    agent_overlay_authority_true = 0
    agent_overlay_schema_versions: Counter[str] = Counter()
    agent_overlay_outcomes: Counter[str] = Counter()
    agent_overlay_roles: Counter[str] = Counter()
    agent_overlay_reasons: Counter[str] = Counter()
    agent_overlay_local_modes: Counter[str] = Counter()
    agent_overlay_agent_modes: Counter[str] = Counter()
    agent_overlay_dynamic_face_non_direct_rows = 0
    watchface_decision_trace_rows = 0
    watchface_decision_trace_authority_true = 0
    watchface_decision_trace_authority_false = 0
    watchface_decision_trace_feedback_rows = 0
    watchface_decision_trace_evidence_rows = 0
    watchface_decision_trace_visible_line_rows = 0
    watchface_decision_trace_agent_present_rows = 0
    watchface_decision_trace_local_dynamic_present_rows = 0
    watchface_decision_trace_local_overlay_present_rows = 0
    watchface_decision_trace_payload_drive_backed_rows = 0
    watchface_decision_trace_payload_expired_rows = 0
    watchface_decision_trace_battery_runtime_rows = 0
    watchface_decision_trace_dynamic_face_rows = 0
    watchface_decision_trace_complication_rows = 0
    watchface_decision_trace_overlay_audit_rows = 0
    watchface_decision_trace_schema_versions: Counter[str] = Counter()
    watchface_decision_trace_surfaces: Counter[str] = Counter()
    watchface_decision_trace_owners: Counter[str] = Counter()
    watchface_decision_trace_outcomes: Counter[str] = Counter()
    watchface_decision_trace_reasons: Counter[str] = Counter()
    watchface_decision_trace_whys: Counter[str] = Counter()
    watchface_decision_trace_authorities: Counter[str] = Counter()
    watchface_decision_trace_executor_roles: Counter[str] = Counter()
    watchface_decision_trace_executed_modes: Counter[str] = Counter()
    agent_update_bundle_rows = 0
    agent_update_bundle_schema_versions: Counter[str] = Counter()
    agent_update_bundle_roles: Counter[str] = Counter()
    agent_update_bundle_targets: Counter[str] = Counter()
    agent_update_bundle_outcomes: Counter[str] = Counter()
    agent_update_bundle_executor_roles: Counter[str] = Counter()
    agent_update_bundle_authority_true = 0
    agent_update_bundle_overlay_true = 0
    agent_update_bundle_standing_directive_rows = 0
    agent_update_bundle_standing_directive_names: Counter[str] = Counter()
    agent_update_bundle_standing_directive_required_signals: Counter[str] = Counter()
    agent_update_bundle_standing_directive_feedback_keys: Counter[str] = Counter()
    priority_rows = 0
    priority_feedback_rows = 0
    priority_feedback_events = 0
    priority_feedback_keys: Counter[str] = Counter()
    priority_feedback_key_sources: Counter[str] = Counter()
    priority_feedback_generated_keys = 0
    priority_feedback_companion_keys = 0
    priority_feedback_outcomes: Counter[str] = Counter()
    priority_feedback_targets: Counter[str] = Counter()
    priority_feedback_target_outcomes: Counter[str] = Counter()
    priority_feedback_reasons: Counter[str] = Counter()
    priority_feedback_competing_modes: Counter[str] = Counter()
    priority_feedback_competing_priority_sources: Counter[str] = Counter()
    priority_feedback_event_patterns: Counter[str] = Counter()
    priority_feedback_keyed_event_patterns: Counter[str] = Counter()
    priority_feedback_schema_versions: Counter[str] = Counter()
    priority_feedback_decision_signature_versions: Counter[str] = Counter()
    priority_feedback_embedded_decision_signature_versions: Counter[str] = Counter()
    priority_feedback_key_states: dict[str, dict[str, Any]] = {}
    priority_feedback_margins: list[float] = []
    priority_feedback_freshness_ms: list[float] = []
    priority_feedback_requested_freshness_ms: list[float] = []
    priority_feedback_decay_per_hour: list[float] = []
    priority_feedback_requested_decay_per_hour: list[float] = []
    priority_feedback_selected = 0
    priority_feedback_candidate = 0
    priority_feedback_competing_protected = 0
    priority_feedback_competing_unprotected = 0
    priority_feedback_events_with_signature = 0
    priority_feedback_events_with_signature_version = 0
    priority_feedback_events_with_embedded_signature = 0
    priority_feedback_events_with_embedded_signature_version = 0
    priority_feedback_events_with_freshness = 0
    priority_feedback_events_with_requested_freshness = 0
    priority_feedback_events_with_decay = 0
    priority_feedback_samples: list[dict[str, Any]] = []
    samsung_rows = 0
    samsung_sdk_audited_rows = 0
    samsung_sdk_available_rows = 0
    samsung_sdk_unavailable_rows = 0
    samsung_platform_connected_rows = 0
    samsung_platform_disconnected_rows = 0
    samsung_ibi_supported_rows = 0
    samsung_ibi_unsupported_rows = 0
    samsung_hr_tracker_started_rows = 0
    samsung_hr_tracker_stopped_rows = 0
    samsung_hr_tracker_disabled_by_policy_rows = 0
    samsung_tracker_types: Counter[str] = Counter()
    samsung_started_tracker_types: Counter[str] = Counter()
    samsung_tracker_start_errors: Counter[str] = Counter()
    samsung_connection_errors: Counter[str] = Counter()
    samsung_missing_core_permissions: Counter[str] = Counter()
    samsung_missing_advanced_permissions: Counter[str] = Counter()
    samsung_hr_continuous_rows = 0
    samsung_hr_continuous_ibi_packet_rows = 0
    samsung_hr_continuous_capture_reasons: Counter[str] = Counter()
    samsung_hr_continuous_status_labels: Counter[str] = Counter()
    samsung_hr_continuous_heart_rates: list[float] = []
    samsung_hr_continuous_ibi_counts: list[float] = []
    samsung_hr_continuous_clean_ibi_counts: list[float] = []
    samsung_hr_continuous_low_confidence_ibi_counts: list[float] = []
    samsung_hr_continuous_non_positive_ibi_counts: list[float] = []
    samsung_hr_continuous_short_clean_candidate_rows = 0
    samsung_hr_continuous_short_clean_candidate_counts: list[float] = []
    samsung_hr_continuous_short_clean_candidate_windows: list[float] = []
    samsung_hr_continuous_short_clean_candidate_rmssd: list[float] = []
    samsung_hr_continuous_samples_seen_values: list[float] = []
    samsung_hr_continuous_ibi_samples_seen_values: list[float] = []
    samsung_hr_continuous_status_mismatch_rows = 0
    samsung_hr_continuous_timestamp_modes: Counter[str] = Counter()
    samsung_hr_continuous_raw_timestamps: list[float] = []
    samsung_eda_timestamp_modes: Counter[str] = Counter()
    samsung_eda_raw_timestamps: list[float] = []
    samsung_eda_rejected_timestamp_modes: Counter[str] = Counter()
    samsung_eda_rejected_raw_timestamps: list[float] = []
    samsung_raw_sensor_probe_rows = 0
    samsung_raw_sensor_probe_sample_rows = 0
    samsung_raw_sensor_probe_registered_rows = 0
    samsung_raw_sensor_probe_blocked_rows = 0
    samsung_raw_sensor_probe_value_rows = 0
    samsung_raw_sensor_probe_sensors: Counter[str] = Counter()
    samsung_raw_sensor_probe_string_types: Counter[str] = Counter()
    samsung_raw_sensor_probe_required_permissions: Counter[str] = Counter()
    samsung_raw_sensor_probe_registration_blockers: Counter[str] = Counter()
    samsung_raw_sensor_probe_errors: Counter[str] = Counter()
    samsung_raw_sensor_probe_decoded_kinds: Counter[str] = Counter()
    samsung_raw_sensor_probe_value_sensors: Counter[str] = Counter()
    samsung_raw_sensor_probe_value_counts: list[float] = []
    samsung_raw_sensor_probe_packed24_nonzero_counts: list[float] = []
    samsung_raw_sensor_probe_reference_rows = 0
    samsung_raw_sensor_probe_reference_event_types: Counter[str] = Counter()
    samsung_raw_sensor_probe_reference_value_sensors: Counter[str] = Counter()
    health_runtime_recovery_rows = 0
    health_runtime_recovery_reasons: Counter[str] = Counter()
    health_runtime_recovery_stale_values: list[float] = []
    runtime_gap_diagnostic_rows = 0
    runtime_gap_diagnostic_channels: Counter[str] = Counter()
    runtime_gap_diagnostic_reasons: Counter[str] = Counter()
    runtime_gap_diagnostic_values: list[float] = []
    runtime_gap_diagnostic_expected_intervals_missed: list[float] = []
    runtime_gap_diagnostic_exceeds_mic_limit_true = 0
    runtime_gap_diagnostic_exceeds_mic_limit_false = 0
    event_gap_points: list[tuple[int, int, str, str]] = []
    event_gap_points_by_type: dict[str, list[tuple[int, int, str, str]]] = {}
    mic_gap_points: list[tuple[int, int, str, str]] = []
    movement_gap_points: list[tuple[int, int, str, str]] = []

    for path, line_number, row_bytes, row in iter_json_rows(files):
        if "_parse_error" in row:
            parse_errors.append(f"{path.name}:{line_number}: {row['_parse_error']}")
            continue
        total_events += 1
        row_sequence = total_events
        event_type = str(row.get("type") or "unknown")
        type_counts[event_type] += 1
        type_bytes[event_type] += row_bytes
        if bool_value(row.get("health_evidence_compacted")) is True:
            health_evidence_compacted_rows += 1
            health_evidence_compacted_event_types.update([event_type])
            compaction_version = clean_string(row.get("health_evidence_compaction_version"))
            if compaction_version is None:
                finite_version = finite_int(row.get("health_evidence_compaction_version"))
                if finite_version is not None:
                    compaction_version = str(finite_version)
            if compaction_version is not None:
                health_evidence_compaction_versions.update([compaction_version])
            health_evidence_omitted_sources.update(
                clean_string_list(row.get("health_evidence_omitted_sources"))
            )
            if finite_int(row.get("samsung_raw_sensor_probe_ref_at_ms")) is not None:
                health_evidence_raw_probe_reference_rows += 1
                health_evidence_raw_probe_reference_event_types.update([event_type])
        agent_face_payload_compacted = False
        for marker_prefix in (
            "agent_update_bundle",
            "dynamic_face_payload",
            "complication_payload",
        ):
            if bool_value(row.get(f"{marker_prefix}_compacted")) is not True:
                continue
            agent_face_payload_compacted = True
            agent_face_payload_compaction_markers.update([marker_prefix])
            compaction_version = clean_string(row.get(f"{marker_prefix}_compaction_version"))
            if compaction_version is None:
                finite_version = finite_int(row.get(f"{marker_prefix}_compaction_version"))
                if finite_version is not None:
                    compaction_version = str(finite_version)
            if compaction_version is not None:
                agent_face_payload_compaction_versions.update([compaction_version])
            agent_face_payload_omitted_sources.update(
                clean_string_list(row.get(f"{marker_prefix}_omitted_sources"))
            )
        if agent_face_payload_compacted:
            agent_face_payload_compacted_rows += 1
            agent_face_payload_compacted_event_types.update([event_type])

        timestamp = finite_int(row.get("timestamp_ms"))
        if timestamp is not None:
            first_ts = timestamp if first_ts is None else min(first_ts, timestamp)
            last_ts = timestamp if last_ts is None else max(last_ts, timestamp)
            gap_point = (timestamp, row_sequence, event_type, path.name)
            event_gap_points.append(gap_point)
            event_gap_points_by_type.setdefault(event_type, []).append(gap_point)

        samsung_timestamp_mode = clean_string(row.get("samsung_heart_rate_continuous_timestamp_mode"))
        if samsung_timestamp_mode is not None:
            samsung_hr_continuous_timestamp_modes.update([samsung_timestamp_mode])
        append_finite(
            samsung_hr_continuous_raw_timestamps,
            row.get("samsung_heart_rate_continuous_raw_timestamp"),
        )
        if event_type == "eda_rejected":
            eda_rejected_timestamp_mode = clean_string(row.get("eda_timestamp_mode"))
            if eda_rejected_timestamp_mode is not None:
                samsung_eda_rejected_timestamp_modes.update([eda_rejected_timestamp_mode])
            append_finite(samsung_eda_rejected_raw_timestamps, row.get("eda_raw_timestamp"))
        else:
            eda_timestamp_mode = clean_string(row.get("eda_timestamp_mode"))
            if eda_timestamp_mode is not None:
                samsung_eda_timestamp_modes.update([eda_timestamp_mode])
            append_finite(samsung_eda_raw_timestamps, row.get("eda_raw_timestamp"))
        eda_rejected_timestamp_mode = clean_string(row.get("eda_rejected_timestamp_mode"))
        if eda_rejected_timestamp_mode is not None:
            samsung_eda_rejected_timestamp_modes.update([eda_rejected_timestamp_mode])
        append_finite(samsung_eda_rejected_raw_timestamps, row.get("eda_rejected_raw_timestamp"))

        model = row.get("watch_model")
        if isinstance(model, str) and model.strip():
            watch_models[model.strip()] += 1
        package_version_observed = False
        app_version_name = clean_string(row.get("app_version_name"))
        if app_version_name is not None:
            app_version_names.update([app_version_name])
            package_version_observed = True
        app_version_code = finite_int(row.get("app_version_code"))
        if app_version_code is not None:
            app_version_codes.update([str(app_version_code)])
            package_version_observed = True
        watchface_version_name = clean_string(row.get("watchface_version_name"))
        if watchface_version_name is not None:
            watchface_version_names.update([watchface_version_name])
            package_version_observed = True
        watchface_version_code = finite_int(row.get("watchface_version_code"))
        if watchface_version_code is not None:
            watchface_version_codes.update([str(watchface_version_code)])
            package_version_observed = True
        watchface_aligned = bool_value(row.get("watchface_version_aligned"))
        if watchface_aligned is True:
            watchface_version_aligned_true += 1
            package_version_observed = True
        elif watchface_aligned is False:
            watchface_version_aligned_false += 1
            package_version_observed = True
        if package_version_observed:
            package_version_rows += 1
            observation_key = (timestamp if timestamp is not None else -1, row_sequence)
            if latest_package_version_observation is None or observation_key > latest_package_version_observation:
                latest_package_version_observation = observation_key
                latest_package_versions = {
                    key: value
                    for key, value in {
                        "timestamp_ms": timestamp,
                        "event_type": event_type,
                        "app_version_name": app_version_name,
                        "app_version_code": app_version_code,
                        "watchface_version_name": watchface_version_name,
                        "watchface_version_code": watchface_version_code,
                        "watchface_version_aligned": watchface_aligned,
                    }.items()
                    if value is not None
                }

        if event_type == "drive_manifest" or "drive_manifest_operation" in row:
            drive_manifest_rows += 1
            if bool_value(row.get("drive_manifest_success")) is True:
                drive_manifest_success_true += 1
            if bool_value(row.get("drive_manifest_success")) is False:
                drive_manifest_success_false += 1
            if bool_value(row.get("drive_manifest_verified")) is True:
                drive_manifest_verified_true += 1
            if bool_value(row.get("drive_manifest_verified")) is False:
                drive_manifest_verified_false += 1
            for key, counter in (
                ("drive_manifest_operation", drive_manifest_operations),
                ("drive_manifest_status", drive_manifest_statuses),
                ("drive_manifest_kind", drive_manifest_kinds),
                ("drive_manifest_action", drive_manifest_actions),
                ("drive_manifest_reason", drive_manifest_reasons),
                ("drive_manifest_error_kind", drive_manifest_error_kinds),
            ):
                value = (
                    normalized_drive_manifest_kind(row.get(key))
                    if key == "drive_manifest_kind"
                    else clean_string(row.get(key))
                )
                if value is not None:
                    counter.update([value])
            manifest_local_size = finite_int(row.get("drive_manifest_local_size_bytes"))
            manifest_remote_size = finite_int(row.get("drive_manifest_remote_size_bytes"))
            append_non_negative_count(drive_manifest_local_size_bytes, manifest_local_size)
            append_non_negative_count(drive_manifest_remote_size_bytes, manifest_remote_size)
            if manifest_local_size is not None and manifest_local_size >= 0:
                manifest_kind = normalized_drive_manifest_kind(row.get("drive_manifest_kind")) or "unknown"
                manifest_operation = clean_string(row.get("drive_manifest_operation")) or "unknown"
                drive_manifest_local_bytes_by_kind[manifest_kind] += manifest_local_size
                drive_manifest_local_bytes_by_operation[manifest_operation] += manifest_local_size

        if (
            "agent_face_decision_id" in row
            or "agent_face_payload_fingerprint" in row
            or "agent_face_control_plane_verified" in row
            or "agent_face_drive_marker_payload_sha256" in row
            or "agent_face_standing_directive_count" in row
        ):
            agent_face_control_plane_rows += 1
            if bool_value(row.get("agent_face_control_plane_verified")) is True:
                agent_face_control_plane_verified_true += 1
            if bool_value(row.get("agent_face_control_plane_verified")) is False:
                agent_face_control_plane_verified_false += 1
            if bool_value(row.get("agent_face_payload_fingerprint_declared")) is True:
                agent_face_payload_fingerprint_declared_true += 1
            if bool_value(row.get("agent_face_payload_fingerprint_declared")) is False:
                agent_face_payload_fingerprint_declared_false += 1
            if bool_value(row.get("agent_face_payload_fingerprint_verified")) is True:
                agent_face_payload_fingerprint_verified_true += 1
            if bool_value(row.get("agent_face_payload_fingerprint_verified")) is False:
                agent_face_payload_fingerprint_verified_false += 1
            if clean_string(row.get("agent_face_drive_marker_payload_sha256")) is not None:
                agent_face_marker_payload_sha256_rows += 1
            if finite_int(row.get("agent_face_drive_marker_payload_bytes")) is not None:
                agent_face_marker_payload_bytes_rows += 1
            schema_version = finite_int(row.get("agent_face_payload_schema_version"))
            if schema_version is not None:
                agent_face_payload_schema_versions.update([str(schema_version)])
            for key, counter in (
                ("agent_face_decision_authority", agent_face_decision_authorities),
                ("agent_face_watch_role", agent_face_watch_roles),
                ("agent_face_control_plane", agent_face_control_planes),
                ("agent_face_executor_boundary", agent_face_executor_boundaries),
                ("agent_face_decision_id", agent_face_decision_ids),
            ):
                value = clean_string(row.get(key))
                if value is not None:
                    counter.update([value])
            directive_count = finite_int(row.get("agent_face_standing_directive_count"))
            if directive_count is not None and directive_count > 0:
                agent_face_standing_directive_rows += 1
            agent_face_standing_directive_names.update(
                clean_string_list(row.get("agent_face_standing_directive_names"))
            )
            agent_face_standing_directive_required_signals.update(
                clean_string_list(row.get("agent_face_standing_directive_required_signals"))
            )
            agent_face_standing_directive_feedback_keys.update(
                clean_string_list(row.get("agent_face_standing_directive_feedback_keys"))
            )

        has_agent_face_rejection = (
            bool_value(row.get("agent_face_last_payload_rejected")) is True
            or any(key.startswith("agent_face_last_rejection_") for key in row)
        )
        if has_agent_face_rejection:
            agent_face_rejection_rows += 1
            rejection_reason = clean_string(row.get("agent_face_last_rejection_reason"))
            if rejection_reason is not None:
                agent_face_rejection_reasons.update([rejection_reason])
            rejection_action = clean_string(row.get("agent_face_last_rejection_action_required"))
            if rejection_action is not None:
                agent_face_rejection_actions.update([rejection_action])
            agent_face_rejection_top_level_keys.update(
                clean_string_list(row.get("agent_face_last_rejection_top_level_keys"))
            )
            rejection_sha = clean_string(row.get("agent_face_last_rejection_payload_sha256"))
            if rejection_sha is not None:
                agent_face_rejection_payload_sha256.update([rejection_sha])
            json_object_valid = bool_value(row.get("agent_face_last_rejection_json_object_valid"))
            if json_object_valid is True:
                agent_face_rejection_json_object_valid_true += 1
            elif json_object_valid is False:
                agent_face_rejection_json_object_valid_false += 1
            rejected_at_ms = finite_int(row.get("agent_face_last_rejection_at_ms"))
            age_ms = finite_int(row.get("agent_face_last_rejection_age_ms"))
            payload_bytes = finite_int(row.get("agent_face_last_rejection_payload_bytes"))
            rejection_observed_at = rejected_at_ms or timestamp or 0
            if rejection_observed_at >= int(latest_agent_face_rejection.get("observed_at_ms", -1)):
                latest_agent_face_rejection = {
                    key: value
                    for key, value in {
                        "observed_at_ms": rejection_observed_at if rejection_observed_at > 0 else None,
                        "rejected_at_ms": rejected_at_ms,
                        "age_ms": age_ms,
                        "reason": rejection_reason,
                        "action_required": rejection_action,
                        "payload_sha256": rejection_sha,
                        "payload_bytes": payload_bytes,
                        "json_object_valid": json_object_valid,
                        "top_level_keys": clean_string_list(
                            row.get("agent_face_last_rejection_top_level_keys")
                        ),
                        "event_type": event_type,
                    }.items()
                    if value is not None
                }

        if "agent_executor_schema_version" in row:
            agent_executor_rows += 1
            agent_executor_event_types.update([event_type])
            if event_type == "health_snapshot":
                agent_executor_health_snapshot_rows += 1
            if event_type == "dynamic_face":
                agent_executor_dynamic_face_rows += 1
            if event_type == "complication_insight":
                agent_executor_complication_rows += 1
            schema_version = finite_int(row.get("agent_executor_schema_version"))
            if schema_version is not None:
                agent_executor_schema_versions.update([str(schema_version)])
            if bool_value(row.get("agent_is_decision_authority")) is True:
                agent_executor_authority_true += 1
            if bool_value(row.get("agent_is_decision_authority")) is False:
                agent_executor_authority_false += 1
            if bool_value(row.get("agent_is_boss")) is True:
                agent_executor_boss_true += 1
            if bool_value(row.get("agent_is_boss")) is False:
                agent_executor_boss_false += 1
            if bool_value(row.get("watch_is_employee")) is True:
                agent_executor_employee_true += 1
            if bool_value(row.get("watch_is_employee")) is False:
                agent_executor_employee_false += 1
            if bool_value(row.get("watch_executor_must_report_overlay")) is True:
                agent_executor_must_report_overlay_true += 1
            if bool_value(row.get("watch_executor_must_report_overlay")) is False:
                agent_executor_must_report_overlay_false += 1
            relationship = clean_string(row.get("agent_watch_relationship"))
            if relationship is not None:
                agent_executor_relationships.update([relationship])
            allowed_autonomy = set(clean_string_list(row.get("watch_executor_allowed_autonomy")))
            if allowed_autonomy:
                agent_executor_allowed_autonomy_rows += 1
                if WATCH_EXECUTOR_REQUIRED_ALLOWED_AUTONOMY.issubset(allowed_autonomy):
                    agent_executor_allowed_autonomy_complete_rows += 1
            never_allowed = set(clean_string_list(row.get("watch_executor_never_allowed")))
            if never_allowed:
                agent_executor_never_allowed_rows += 1
                if WATCH_EXECUTOR_REQUIRED_NEVER_ALLOWED.issubset(never_allowed):
                    agent_executor_never_allowed_complete_rows += 1
            for key, counter in (
                ("agent_decision_authority", agent_executor_decision_authorities),
                ("watch_executor_role", agent_executor_roles),
                ("agent_execution_outcome", agent_executor_outcomes),
                ("mic_contract_state", agent_executor_mic_states),
                ("mic_contract_action", agent_executor_mic_actions),
                ("adaptive_battery_pressure", agent_executor_battery_pressures),
                ("watch_family", agent_executor_capability_watch_families),
                ("capability_microphone", agent_executor_capability_microphones),
                ("capability_drive_sync", agent_executor_capability_drive_sync),
                ("capability_live_heart_rate", agent_executor_capability_live_hr),
                ("capability_live_hrv", agent_executor_capability_live_hrv),
                ("capability_movement", agent_executor_capability_movement),
                (
                    "capability_drive_background_images",
                    agent_executor_capability_background_images,
                ),
                ("physiology_state", agent_executor_physiology_states),
                ("physiology_primary_driver", agent_executor_physiology_drivers),
                ("movement_mode", agent_executor_movement_modes),
                ("movement_mode_source", agent_executor_movement_sources),
            ):
                value = clean_string(row.get(key))
                if value is not None:
                    counter.update([value])
            if bool_value(row.get("mic_contract_capturing")) is True:
                agent_executor_mic_capturing_true += 1
            if bool_value(row.get("mic_contract_capturing")) is False:
                agent_executor_mic_capturing_false += 1
            if bool_value(row.get("mic_contract_blocks_agent")) is True:
                agent_executor_mic_blocks_true += 1
            if bool_value(row.get("mic_contract_blocks_agent")) is False:
                agent_executor_mic_blocks_false += 1
            battery_pressure = clean_string(row.get("adaptive_battery_pressure"))
            mic_always_on = bool_value(row.get("adaptive_battery_mic_always_on"))
            non_mic_tracking = bool_value(
                row.get("adaptive_battery_non_mic_sensor_tracking_enabled")
            )
            charging_suppression_enabled = bool_value(
                row.get("adaptive_battery_charging_sensor_suppression_enabled")
            )
            charging_suppressed = bool_value(
                row.get("adaptive_battery_charging_sensor_suppressed")
            )
            if mic_always_on is True:
                agent_executor_battery_mic_always_on_true += 1
            if mic_always_on is False:
                agent_executor_battery_mic_always_on_false += 1
            if non_mic_tracking is True:
                agent_executor_battery_non_mic_sensor_tracking_true += 1
            if non_mic_tracking is False:
                agent_executor_battery_non_mic_sensor_tracking_false += 1
            if charging_suppression_enabled is True:
                agent_executor_battery_charging_sensor_suppression_enabled_true += 1
            if charging_suppression_enabled is False:
                agent_executor_battery_charging_sensor_suppression_enabled_false += 1
            if charging_suppressed is True:
                agent_executor_battery_charging_sensor_suppressed_true += 1
            if charging_suppressed is False:
                agent_executor_battery_charging_sensor_suppressed_false += 1
            charging_reason = clean_string(
                row.get("adaptive_battery_charging_sensor_suppression_reason")
            )
            if charging_reason is not None:
                agent_executor_battery_charging_sensor_suppression_reasons.update(
                    [charging_reason]
                )
            if battery_pressure == "Charging":
                agent_executor_charging_policy_rows += 1
                if mic_always_on is True:
                    agent_executor_charging_mic_always_on_true += 1
                if mic_always_on is False:
                    agent_executor_charging_mic_always_on_false += 1
                if non_mic_tracking is True:
                    agent_executor_charging_non_mic_sensor_tracking_true += 1
                if non_mic_tracking is False:
                    agent_executor_charging_non_mic_sensor_tracking_false += 1
                if charging_suppression_enabled is True:
                    agent_executor_charging_sensor_suppression_enabled_true += 1
                if charging_suppression_enabled is False:
                    agent_executor_charging_sensor_suppression_enabled_false += 1
                if charging_suppressed is True:
                    agent_executor_charging_sensor_suppressed_true += 1
                if charging_suppressed is False:
                    agent_executor_charging_sensor_suppressed_false += 1
                if charging_reason is not None:
                    agent_executor_charging_sensor_suppression_reasons.update(
                        [charging_reason]
                    )
            adaptive_intervals = [
                finite_int(row.get("adaptive_battery_recording_upload_interval_ms")),
                finite_int(row.get("adaptive_battery_health_upload_interval_ms")),
                finite_int(row.get("adaptive_battery_investigation_upload_interval_ms")),
                finite_int(row.get("adaptive_battery_agent_face_sync_interval_ms")),
                finite_int(row.get("adaptive_battery_health_presentation_refresh_min_ms")),
            ]
            if all(value is not None and value > 0 for value in adaptive_intervals):
                agent_executor_battery_interval_rows += 1
            if clean_string_list(row.get("capability_blockers")):
                agent_executor_capability_blocker_rows += 1
            physiology_confidence = finite_number(row.get("physiology_confidence"))
            if physiology_confidence is not None and physiology_confidence > 0:
                agent_executor_physiology_confidence_positive_rows += 1
            physiology_evidence = clean_string_list(row.get("physiology_evidence"))
            if physiology_evidence:
                agent_executor_physiology_evidence_rows += 1
                if any(
                    token == "stress_prior" or token.startswith("stress_prior=")
                    for token in physiology_evidence
                ):
                    agent_executor_physiology_stress_prior_rows += 1
                for token in physiology_evidence:
                    if token.startswith("stress_prior_weight=") and token.endswith("pct"):
                        try:
                            agent_executor_physiology_stress_prior_weights.append(
                                float(token.removeprefix("stress_prior_weight=").removesuffix("pct"))
                            )
                        except ValueError:
                            pass
                    elif token.startswith("stress_prior_age=") and token.endswith("m"):
                        try:
                            agent_executor_physiology_stress_prior_ages_min.append(
                                float(token.removeprefix("stress_prior_age=").removesuffix("m"))
                            )
                        except ValueError:
                            pass
            physiology_fresh_signal_count = finite_int(row.get("physiology_fresh_signal_count"))
            if physiology_fresh_signal_count is not None:
                agent_executor_physiology_fresh_signal_counts.append(
                    float(physiology_fresh_signal_count)
                )
                if physiology_fresh_signal_count > 0:
                    agent_executor_physiology_fresh_signal_rows += 1
            physiology_component_present = False
            if finite_number(row.get("physiology_heart_rate_score")) is not None:
                agent_executor_physiology_heart_rate_score_rows += 1
                physiology_component_present = True
            if finite_number(row.get("physiology_hrv_score")) is not None:
                agent_executor_physiology_hrv_score_rows += 1
                physiology_component_present = True
            if finite_int(row.get("physiology_stress_model_score")) is not None:
                agent_executor_physiology_stress_model_score_rows += 1
                physiology_component_present = True
            if physiology_component_present:
                agent_executor_physiology_component_score_rows += 1
            append_finite(
                agent_executor_physiology_heart_rate_baseline_maturity_values,
                row.get("physiology_heart_rate_baseline_maturity"),
            )
            append_finite(
                agent_executor_physiology_hrv_baseline_maturity_values,
                row.get("physiology_hrv_baseline_maturity"),
            )
            if bool_value(row.get("movement_suppresses_mental_stress")) is True:
                agent_executor_movement_suppresses_true += 1
            if bool_value(row.get("movement_suppresses_mental_stress")) is False:
                agent_executor_movement_suppresses_false += 1
            if clean_string_list(row.get("movement_mode_evidence")):
                agent_executor_movement_evidence_rows += 1
            directive_count = finite_int(row.get("agent_standing_directive_count"))
            if directive_count is not None and directive_count > 0:
                agent_executor_standing_directive_rows += 1
            agent_executor_standing_directive_names.update(
                clean_string_list(row.get("agent_standing_directive_names"))
            )
            agent_executor_standing_directive_required_signals.update(
                clean_string_list(row.get("agent_standing_directive_required_signals"))
            )
            agent_executor_standing_directive_feedback_keys.update(
                clean_string_list(row.get("agent_standing_directive_feedback_keys"))
            )

        primary_operational_modes = operational_primary_modes(row)
        primary_operational_text_fields = operational_primary_text_fields(row)
        if primary_operational_modes or primary_operational_text_fields:
            agent_executor_operational_chatter_primary_rows += 1
            if primary_operational_modes:
                agent_executor_operational_chatter_primary_mode_rows += 1
                agent_executor_operational_chatter_primary_modes.update(primary_operational_modes)
            if primary_operational_text_fields:
                agent_executor_operational_chatter_primary_text_rows += 1
                agent_executor_operational_chatter_primary_text_fields.update(
                    primary_operational_text_fields
                )

        if event_type == "dynamic_face":
            dynamic_outcome = clean_string(row.get("agent_execution_outcome"))
            if dynamic_outcome in {
                "ApplyLocalOverlay",
                "SafetyPreempt",
                "FallbackNoAgent",
                "RejectStaleAgent",
            }:
                agent_overlay_dynamic_face_non_direct_rows += 1

        if event_type == "agent_overlay_audit":
            agent_overlay_audit_rows += 1
            schema_version = finite_int(row.get("agent_overlay_audit_schema_version"))
            if schema_version is not None:
                agent_overlay_schema_versions.update([str(schema_version)])
            if bool_value(row.get("agent_overlay_required")) is True:
                agent_overlay_required_true += 1
            if bool_value(row.get("agent_overlay_agent_is_authority")) is True:
                agent_overlay_authority_true += 1
            for key, counter in (
                ("agent_overlay_outcome", agent_overlay_outcomes),
                ("agent_overlay_executor_role", agent_overlay_roles),
                ("agent_overlay_reason", agent_overlay_reasons),
                ("agent_overlay_local_mode", agent_overlay_local_modes),
                ("agent_overlay_agent_mode", agent_overlay_agent_modes),
            ):
                value = clean_string(row.get(key))
                if value is not None:
                    counter.update([value])

        if "watchface_decision_trace_schema_version" in row:
            watchface_decision_trace_rows += 1
            schema_version = finite_int(row.get("watchface_decision_trace_schema_version"))
            if schema_version is not None:
                watchface_decision_trace_schema_versions.update([str(schema_version)])
            surface = clean_string(row.get("watchface_decision_trace_surface"))
            if surface is not None:
                watchface_decision_trace_surfaces.update([surface])
            if event_type == "battery_runtime":
                watchface_decision_trace_battery_runtime_rows += 1
            if event_type == "dynamic_face":
                watchface_decision_trace_dynamic_face_rows += 1
            if event_type == "complication_insight":
                watchface_decision_trace_complication_rows += 1
            if event_type == "agent_overlay_audit":
                watchface_decision_trace_overlay_audit_rows += 1
            if bool_value(row.get("watchface_decision_trace_agent_is_authority")) is True:
                watchface_decision_trace_authority_true += 1
            if bool_value(row.get("watchface_decision_trace_agent_is_authority")) is False:
                watchface_decision_trace_authority_false += 1
            if clean_string(row.get("watchface_decision_trace_feedback_key")) is not None:
                watchface_decision_trace_feedback_rows += 1
            evidence_count = finite_int(row.get("watchface_decision_trace_evidence_count"))
            if evidence_count is not None and evidence_count > 0:
                watchface_decision_trace_evidence_rows += 1
            elif clean_string_list(row.get("watchface_decision_trace_evidence")):
                watchface_decision_trace_evidence_rows += 1
            visible_line_count = finite_int(row.get("watchface_decision_trace_visible_line_count"))
            if visible_line_count is not None and visible_line_count > 0:
                watchface_decision_trace_visible_line_rows += 1
            elif clean_string_list(row.get("watchface_decision_trace_visible_lines")):
                watchface_decision_trace_visible_line_rows += 1
            if bool_value(row.get("watchface_decision_trace_agent_present")) is True:
                watchface_decision_trace_agent_present_rows += 1
            if bool_value(row.get("watchface_decision_trace_local_dynamic_present")) is True:
                watchface_decision_trace_local_dynamic_present_rows += 1
            if bool_value(row.get("watchface_decision_trace_local_overlay_present")) is True:
                watchface_decision_trace_local_overlay_present_rows += 1
            if bool_value(row.get("watchface_decision_trace_payload_drive_backed")) is True:
                watchface_decision_trace_payload_drive_backed_rows += 1
            if bool_value(row.get("watchface_decision_trace_payload_expired")) is True:
                watchface_decision_trace_payload_expired_rows += 1
            for key, counter in (
                ("watchface_decision_trace_owner", watchface_decision_trace_owners),
                ("watchface_decision_trace_outcome", watchface_decision_trace_outcomes),
                ("watchface_decision_trace_reason", watchface_decision_trace_reasons),
                ("watchface_decision_trace_why", watchface_decision_trace_whys),
                (
                    "watchface_decision_trace_decision_authority",
                    watchface_decision_trace_authorities,
                ),
                ("watchface_decision_trace_executor_role", watchface_decision_trace_executor_roles),
                ("watchface_decision_trace_executed_mode", watchface_decision_trace_executed_modes),
            ):
                value = clean_string(row.get(key))
                if value is not None:
                    counter.update([value])

        if event_type == "agent_update_bundle":
            agent_update_bundle_rows += 1
            schema_version = finite_int(row.get("agent_update_bundle_schema_version"))
            if schema_version is not None:
                agent_update_bundle_schema_versions.update([str(schema_version)])
            if bool_value(row.get("agent_is_decision_authority")) is True:
                agent_update_bundle_authority_true += 1
            if bool_value(row.get("agent_update_bundle_contains_overlay")) is True:
                agent_update_bundle_overlay_true += 1
            for key, counter in (
                ("agent_update_bundle_role", agent_update_bundle_roles),
                ("agent_update_bundle_target", agent_update_bundle_targets),
                ("agent_execution_outcome", agent_update_bundle_outcomes),
                ("watch_executor_role", agent_update_bundle_executor_roles),
            ):
                value = clean_string(row.get(key))
                if value is not None:
                    counter.update([value])
            directive_count = finite_int(row.get("agent_update_bundle_standing_directive_count"))
            if directive_count is not None and directive_count > 0:
                agent_update_bundle_standing_directive_rows += 1
            agent_update_bundle_standing_directive_names.update(
                clean_string_list(row.get("agent_update_bundle_standing_directive_names"))
            )
            agent_update_bundle_standing_directive_required_signals.update(
                clean_string_list(
                    row.get("agent_update_bundle_standing_directive_required_signals")
                )
            )
            agent_update_bundle_standing_directive_feedback_keys.update(
                clean_string_list(row.get("agent_update_bundle_standing_directive_feedback_keys"))
            )

        chunk_ms = finite_int(row.get("chunk_duration_ms"))
        if chunk_ms is not None and chunk_ms > 0:
            chunk_durations[chunk_ms] += 1
            observation = newer_observation(
                latest_chunk_duration_observation,
                timestamp,
                row_sequence,
            )
            if observation != latest_chunk_duration_observation:
                latest_chunk_duration_observation = observation
                latest_chunk_duration_ms = chunk_ms
        audio_read_buffer_ms = finite_int(row.get("audio_read_buffer_ms"))
        if audio_read_buffer_ms is not None and audio_read_buffer_ms > 0:
            audio_read_buffers[audio_read_buffer_ms] += 1
            observation = newer_observation(
                latest_audio_read_buffer_observation,
                timestamp,
                row_sequence,
            )
            if observation != latest_audio_read_buffer_observation:
                latest_audio_read_buffer_observation = observation
                latest_audio_read_buffer_ms = audio_read_buffer_ms
        has_audio_sample_rate_context = (
            event_type in {"battery_runtime", "health_snapshot", "status_snapshot"} or
            "chunk_duration_ms" in row or
            "audio_read_buffer_ms" in row or
            "aac_bit_rate_bps" in row
        )
        sample_rate_hz = finite_int(row.get("sample_rate_hz")) if has_audio_sample_rate_context else None
        if sample_rate_hz is not None and sample_rate_hz > 0:
            sample_rates[sample_rate_hz] += 1
            observation = newer_observation(
                latest_sample_rate_observation,
                timestamp,
                row_sequence,
            )
            if observation != latest_sample_rate_observation:
                latest_sample_rate_observation = observation
                latest_sample_rate_hz = sample_rate_hz
        aac_bit_rate_bps = finite_int(row.get("aac_bit_rate_bps"))
        if aac_bit_rate_bps is not None and aac_bit_rate_bps > 0:
            aac_bit_rates[aac_bit_rate_bps] += 1
            observation = newer_observation(
                latest_aac_bit_rate_observation,
                timestamp,
                row_sequence,
            )
            if observation != latest_aac_bit_rate_observation:
                latest_aac_bit_rate_observation = observation
                latest_aac_bit_rate_bps = aac_bit_rate_bps
        for _, key, expected, _ in EXPECTED_BATTERY_PROFILE_FIELDS:
            value = battery_profile_value(row.get(key), expected)
            if value is None:
                continue
            battery_profile_counts[key][battery_profile_count_key(value)] += 1
            observation = newer_observation(
                battery_profile_observations[key],
                timestamp,
                row_sequence,
            )
            if observation != battery_profile_observations[key]:
                battery_profile_observations[key] = observation
                battery_profile_latest[key] = value

        recording_upload_strategy = clean_string(row.get("recording_upload_strategy"))
        recording_upload_batch_limit = finite_int(row.get("recording_upload_batch_limit"))
        if recording_upload_strategy is not None or recording_upload_batch_limit is not None:
            recording_upload_budget_rows += 1
            if recording_upload_strategy is not None:
                recording_upload_strategies.update([recording_upload_strategy])
            recording_upload_reason = clean_string(row.get("recording_upload_budget_reason"))
            if recording_upload_reason is not None:
                recording_upload_budget_reasons.update([recording_upload_reason])
            append_non_negative_count(recording_upload_batch_limits, recording_upload_batch_limit)
            append_non_negative_count(
                recording_upload_pending_at_decision,
                row.get("recording_upload_pending_at_decision"),
            )
            append_non_negative_count(
                recording_upload_expected_remaining_after_batch,
                row.get("recording_upload_expected_remaining_after_batch"),
            )
            append_non_negative_count(
                recording_upload_last_batch_attempted,
                row.get("recording_upload_last_batch_attempted"),
            )
            append_non_negative_count(
                recording_upload_last_batch_succeeded,
                row.get("recording_upload_last_batch_succeeded"),
            )
            append_non_negative_count(
                recording_upload_last_batch_failed,
                row.get("recording_upload_last_batch_failed"),
            )
            append_non_negative_count(
                recording_upload_last_batch_remaining,
                row.get("recording_upload_last_batch_remaining"),
            )

        if event_type == "drive_transfer_attribution" or "drive_transfer_session_id" in row:
            drive_transfer_attribution_rows += 1
            transfer_operation = clean_string(row.get("drive_transfer_session_operation"))
            if transfer_operation is not None:
                drive_transfer_session_operations.update([transfer_operation])
                if transfer_operation == "recording_upload":
                    drive_transfer_recording_upload_rows += 1
            transfer_reason = clean_string(row.get("drive_transfer_session_reason"))
            if transfer_reason is not None:
                drive_transfer_session_reasons.update([transfer_reason])
            transfer_direction = clean_string(row.get("drive_transfer_last_direction"))
            if transfer_direction is not None:
                drive_transfer_last_directions.update([transfer_direction])
            transfer_kind = clean_string(row.get("drive_transfer_last_kind"))
            if transfer_kind is not None:
                drive_transfer_last_kinds.update([transfer_kind])
            append_non_negative_count(
                drive_transfer_session_file_counts,
                row.get("drive_transfer_session_file_count"),
            )
            append_non_negative_count(
                drive_transfer_session_success_counts,
                row.get("drive_transfer_session_success_count"),
            )
            append_non_negative_count(
                drive_transfer_session_failure_counts,
                row.get("drive_transfer_session_failure_count"),
            )
            append_non_negative_count(
                drive_transfer_session_verified_counts,
                row.get("drive_transfer_session_verified_count"),
            )
            append_non_negative_count(
                drive_transfer_session_bytes,
                row.get("drive_transfer_session_bytes"),
            )
            append_non_negative_count(
                drive_transfer_session_uploaded_bytes,
                row.get("drive_transfer_session_uploaded_bytes"),
            )
            append_non_negative_count(
                drive_transfer_session_downloaded_bytes,
                row.get("drive_transfer_session_downloaded_bytes"),
            )
            append_non_negative_count(
                drive_transfer_session_succeeded_bytes,
                row.get("drive_transfer_session_succeeded_bytes"),
            )
            append_non_negative_count(
                drive_transfer_session_failed_bytes,
                row.get("drive_transfer_session_failed_bytes"),
            )
            append_non_negative_count(
                drive_transfer_session_duration_ms,
                row.get("drive_transfer_session_duration_ms"),
            )
            append_finite(
                drive_transfer_session_average_bytes_per_second,
                row.get("drive_transfer_session_average_bytes_per_second"),
            )
            append_non_negative_count(
                drive_transfer_session_battery_delta_percent,
                row.get("drive_transfer_session_battery_delta_percent"),
            )
            append_finite(
                drive_transfer_session_battery_drain_percent_per_hour,
                row.get("drive_transfer_session_battery_drain_percent_per_hour"),
            )

        if event_type == "battery_runtime":
            battery_runtime_rows += 1
            if row.get("battery_attribution_schema_version") is not None:
                battery_attribution_rows += 1
                missing_attribution_fields = [
                    field
                    for field in (
                        "battery_attribution_confidence",
                        "battery_attribution_total_drain_percent_per_hour",
                        "battery_attribution_audio_percent_per_hour",
                        "battery_attribution_upload_percent_per_hour",
                        "battery_attribution_health_sensors_percent_per_hour",
                        "battery_attribution_render_percent_per_hour",
                        "battery_attribution_idle_percent_per_hour",
                    )
                    if (
                        clean_string(row.get(field)) is None
                        if field == "battery_attribution_confidence"
                        else finite_number(row.get(field)) is None
                    )
                ]
                if not list_value(row.get("battery_attribution_evidence")):
                    missing_attribution_fields.append("battery_attribution_evidence")
                if missing_attribution_fields:
                    battery_attribution_missing_fields.update(missing_attribution_fields)
                else:
                    battery_attribution_complete_rows += 1
                confidence = clean_string(row.get("battery_attribution_confidence"))
                if confidence is not None:
                    battery_attribution_confidences.update([confidence])
                for name in ("audio", "upload", "health_sensors", "render"):
                    if row.get(f"battery_attribution_{name}_active") is True:
                        battery_attribution_active.update([name])
                append_finite(
                    battery_attribution_total_rates,
                    row.get("battery_attribution_total_drain_percent_per_hour"),
                )
                append_finite(
                    battery_attribution_audio_rates,
                    row.get("battery_attribution_audio_percent_per_hour"),
                )
                append_finite(
                    battery_attribution_upload_rates,
                    row.get("battery_attribution_upload_percent_per_hour"),
                )
                append_finite(
                    battery_attribution_health_sensor_rates,
                    row.get("battery_attribution_health_sensors_percent_per_hour"),
                )
                append_finite(
                    battery_attribution_render_rates,
                    row.get("battery_attribution_render_percent_per_hour"),
                )
                append_finite(
                    battery_attribution_idle_rates,
                    row.get("battery_attribution_idle_percent_per_hour"),
                )
        if event_type == "mic_heartbeat":
            mic_heartbeat_rows += 1
            reason = clean_string(row.get("mic_heartbeat_reason"))
            if reason is not None:
                mic_heartbeat_reasons.update([reason])
            append_finite(mic_heartbeat_intervals, row.get("mic_heartbeat_interval_ms"))
        has_mic_evidence = (
            "recording" in row
            or "audio_record_active" in row
            or "mic_hardware_active" in row
            or "mic_silenced_by_system" in row
        )
        drive_account_email = clean_string(row.get("drive_account_email"))
        drive_account_permission_id = clean_string(row.get("drive_account_permission_id"))
        drive_account_error = clean_string(row.get("drive_account_identity_error_kind"))
        has_drive_account_evidence = (
            drive_account_email is not None
            or drive_account_permission_id is not None
            or drive_account_error is not None
        )
        if has_drive_account_evidence:
            drive_account_rows += 1
        if drive_account_email is not None:
            drive_account_emails.update([drive_account_email])
        if drive_account_permission_id is not None:
            drive_account_permission_ids.update([drive_account_permission_id])
        if drive_account_error is not None:
            drive_account_identity_error_kinds.update([drive_account_error])
        if event_type == "health_snapshot":
            health_snapshot_rows += 1
            health_snapshot_reason = clean_string(row.get("health_snapshot_reason"))
            if health_snapshot_reason is not None:
                health_snapshot_reasons.update([health_snapshot_reason])
            is_startup_snapshot = (
                health_snapshot_reason in HEALTH_SNAPSHOT_STARTUP_REASONS
            )
            is_periodic_snapshot = (
                health_snapshot_reason in HEALTH_SNAPSHOT_PERIODIC_REASONS
            )
            if is_startup_snapshot:
                health_snapshot_startup_rows += 1
            elif is_periodic_snapshot:
                health_snapshot_periodic_rows += 1
            else:
                health_snapshot_other_rows += 1
            has_runtime_evidence = (
                has_mic_evidence
                or "last_drive_status" in row
                or "health_upload_status" in row
            )
            has_samsung_stream_evidence = (
                has_samsung_heart_rate_continuous_runtime_evidence(row)
            )
            has_fresh_samsung_stream_evidence = (
                has_fresh_samsung_heart_rate_continuous_runtime_evidence(row, timestamp)
            )
            if has_runtime_evidence:
                health_snapshot_runtime_rows += 1
                if is_startup_snapshot:
                    health_snapshot_startup_runtime_rows += 1
                if is_periodic_snapshot:
                    health_snapshot_periodic_runtime_rows += 1
            if has_drive_account_evidence:
                health_snapshot_drive_account_rows += 1
            if has_samsung_stream_evidence:
                health_snapshot_samsung_stream_rows += 1
                if is_periodic_snapshot:
                    health_snapshot_periodic_samsung_stream_rows += 1
            if has_fresh_samsung_stream_evidence:
                health_snapshot_samsung_stream_fresh_rows += 1
                if is_periodic_snapshot:
                    health_snapshot_periodic_samsung_stream_fresh_rows += 1
        if event_type == "health_runtime_recovery" or "health_runtime_recovery_reason" in row:
            health_runtime_recovery_rows += 1
            reason = clean_string(row.get("health_runtime_recovery_reason"))
            if reason is not None:
                health_runtime_recovery_reasons.update([reason])
            append_finite(
                health_runtime_recovery_stale_values,
                row.get("health_runtime_recovery_stale_ms"),
            )
        if event_type == "runtime_gap_diagnostic" or "runtime_gap_ms" in row:
            runtime_gap_diagnostic_rows += 1
            channel = clean_string(row.get("runtime_gap_channel"))
            if channel is not None:
                runtime_gap_diagnostic_channels.update([channel])
            reason = clean_string(row.get("runtime_gap_reason"))
            if reason is not None:
                runtime_gap_diagnostic_reasons.update([reason])
            append_finite(runtime_gap_diagnostic_values, row.get("runtime_gap_ms"))
            append_finite(
                runtime_gap_diagnostic_expected_intervals_missed,
                row.get("runtime_gap_expected_intervals_missed"),
            )
            exceeds_mic_limit = bool_value(row.get("runtime_gap_exceeds_mic_continuity_limit"))
            if exceeds_mic_limit is True:
                runtime_gap_diagnostic_exceeds_mic_limit_true += 1
            elif exceeds_mic_limit is False:
                runtime_gap_diagnostic_exceeds_mic_limit_false += 1

        if has_mic_evidence:
            mic_rows += 1
            observation_key = (timestamp if timestamp is not None else -1, row_sequence)
            if latest_mic_observation_key is None or observation_key >= latest_mic_observation_key:
                latest_mic_observation_key = observation_key
                latest_mic_observation = {
                    "timestamp_ms": timestamp,
                    "event_type": event_type,
                    "recording": bool_value(row.get("recording")),
                    "audio_record_active": bool_value(row.get("audio_record_active")),
                    "mic_hardware_active": bool_value(row.get("mic_hardware_active")),
                    "mic_silenced_by_system": bool_value(row.get("mic_silenced_by_system")),
                    "mic_contract_state": clean_string(row.get("mic_contract_state")),
                    "mic_contract_capturing": bool_value(row.get("mic_contract_capturing")),
                }
            if timestamp is not None:
                mic_timestamps.append(timestamp)
                mic_gap_points.append((timestamp, row_sequence, event_type, path.name))
            if bool_value(row.get("recording")) is False:
                recording_false += 1
            if bool_value(row.get("audio_record_active")) is False:
                audio_record_false += 1
            if bool_value(row.get("mic_hardware_active")) is False:
                mic_hardware_false += 1
            if bool_value(row.get("mic_silenced_by_system")) is True:
                mic_silenced_true += 1

        movement_keys = (
            "movement_active",
            "movement_at_ms",
            "movement_source",
            "steps_per_min",
            "steps_per_min_at_ms",
            "steps_per_min_observed",
            "steps_per_min_observed_at_ms",
            "distance_m_per_min",
            "distance_m_per_min_at_ms",
            "distance_m_per_min_observed",
            "distance_m_per_min_observed_at_ms",
            "calories_per_min",
            "calories_per_min_at_ms",
            "calories_per_min_observed",
            "calories_per_min_observed_at_ms",
            "activity_state",
            "activity_at_ms",
            "exercise_type",
            "motion_summary_active",
            "motion_summary_at_ms",
            "motion_summary_sample_count",
            "motion_summary_sample_rate_hz",
            "motion_summary_mean_magnitude_g",
            "motion_summary_std_magnitude_g",
            "motion_summary_min_magnitude_g",
            "motion_summary_max_magnitude_g",
            "motion_summary_max_delta_g",
            "motion_summary_mean_x_g",
            "motion_summary_mean_y_g",
            "motion_summary_mean_z_g",
            "motion_summary_std_x_g",
            "motion_summary_std_y_g",
            "motion_summary_std_z_g",
            "motion_summary_active_reason",
        )
        has_movement_evidence = (
            event_type in {"daily_metric", "user_activity"}
            or any(key in row for key in movement_keys)
        )
        if has_movement_evidence:
            movement_rows += 1
            if timestamp is not None:
                movement_gap_points.append((timestamp, row_sequence, event_type, path.name))
            movement_active = bool_value(row.get("movement_active"))
            if movement_active is True:
                movement_active_true += 1
            elif movement_active is False:
                movement_active_false += 1
            movement_source = clean_string(row.get("movement_source"))
            if movement_source is not None:
                movement_sources.update([movement_source])
            activity_state = clean_string(row.get("activity_state"))
            if activity_state is not None:
                movement_activity_states.update([activity_state])
            exercise_type = clean_string(row.get("exercise_type"))
            if exercise_type is not None:
                movement_exercise_types.update([exercise_type])
            daily_metric = clean_string(row.get("metric"))
            if event_type == "daily_metric" and daily_metric is not None:
                movement_daily_metrics.update([daily_metric])
            for timestamp_key in (
                "movement_at_ms",
                "steps_per_min_at_ms",
                "steps_per_min_observed_at_ms",
                "distance_m_per_min_at_ms",
                "distance_m_per_min_observed_at_ms",
                "calories_per_min_at_ms",
                "calories_per_min_observed_at_ms",
                "activity_at_ms",
            ):
                movement_timestamp = finite_int(row.get(timestamp_key))
                if movement_timestamp is not None and movement_timestamp > 0:
                    movement_timestamps.append(movement_timestamp)
            if timestamp is not None and event_type in {"daily_metric", "user_activity", "motion_summary"}:
                movement_timestamps.append(timestamp)
            steps_rate = plausible_steps_per_min(row.get("steps_per_min"))
            if steps_rate is not None:
                movement_steps_rates.append(steps_rate)
            distance_rate = plausible_distance_m_per_min(row.get("distance_m_per_min"))
            if distance_rate is not None:
                movement_distance_rates.append(distance_rate)
            calorie_rate = plausible_calories_per_min(row.get("calories_per_min"))
            if calorie_rate is not None:
                movement_calorie_rates.append(calorie_rate)
            if event_type == "motion_summary" or "motion_summary_at_ms" in row:
                append_non_negative_count(
                    motion_summary_sample_counts,
                    motion_summary_value(row, event_type, "sample_count", "motion_summary_sample_count"),
                )
                append_finite(
                    motion_summary_sample_rates,
                    motion_summary_value(row, event_type, "sample_rate_hz", "motion_summary_sample_rate_hz"),
                )
                append_finite(
                    motion_summary_mean_magnitudes,
                    motion_summary_value(row, event_type, "mean_magnitude_g", "motion_summary_mean_magnitude_g"),
                )
                append_finite(
                    motion_summary_std_magnitudes,
                    motion_summary_value(row, event_type, "std_magnitude_g", "motion_summary_std_magnitude_g"),
                )
                append_finite(
                    motion_summary_min_magnitudes,
                    motion_summary_value(row, event_type, "min_magnitude_g", "motion_summary_min_magnitude_g"),
                )
                append_finite(
                    motion_summary_max_magnitudes,
                    motion_summary_value(row, event_type, "max_magnitude_g", "motion_summary_max_magnitude_g"),
                )
                append_finite(
                    motion_summary_max_deltas,
                    motion_summary_value(row, event_type, "max_delta_g", "motion_summary_max_delta_g"),
                )
                append_finite(
                    motion_summary_std_x,
                    motion_summary_value(row, event_type, "std_x_g", "motion_summary_std_x_g"),
                )
                append_finite(
                    motion_summary_std_y,
                    motion_summary_value(row, event_type, "std_y_g", "motion_summary_std_y_g"),
                )
                append_finite(
                    motion_summary_std_z,
                    motion_summary_value(row, event_type, "std_z_g", "motion_summary_std_z_g"),
                )
                append_finite(
                    motion_summary_active_counts,
                    first_present(row, "motion_summary_active_count", "motion_active_summary_count"),
                )
                append_finite(
                    motion_summary_active_streak_durations,
                    first_present(
                        row,
                        "motion_summary_active_streak_duration_ms",
                        "motion_active_streak_duration_ms",
                    ),
                )
                active_reason = clean_string(
                    motion_summary_value(row, event_type, "active_reason", "motion_summary_active_reason")
                )
                if active_reason is not None:
                    motion_summary_active_reasons.update([active_reason])
            observed_rate_seen = False
            for observed_key, observed_values in (
                ("steps_per_min_observed", movement_steps_rates_observed),
                ("distance_m_per_min_observed", movement_distance_rates_observed),
                ("calories_per_min_observed", movement_calorie_rates_observed),
            ):
                observed_rate = finite_number(row.get(observed_key))
                if observed_rate is None:
                    continue
                observed_rate_seen = True
                observed_values.append(observed_rate)
                reason = clean_string(row.get(f"{observed_key}_reason"))
                if reason is not None:
                    movement_observed_rate_reasons.update([reason])
                if bool_value(row.get(f"{observed_key}_stale")) is True:
                    movement_observed_rate_stale_true += 1
            if observed_rate_seen:
                movement_observed_rate_rows += 1
            if (
                is_biking_label(activity_state)
                or is_biking_label(exercise_type)
            ) and is_fresh_at(finite_int(row.get("activity_at_ms")) or timestamp, timestamp, BIKING_CONTEXT_MS):
                explicit_biking_rows += 1
            elif row_inferred_cycling_candidate(row, timestamp):
                inferred_cycling_candidate_rows += 1

        drive_status = clean_string(row.get("last_drive_status"))
        if drive_status is not None:
            drive_statuses.update([drive_status])
        health_upload_status = clean_string(row.get("health_upload_status"))
        if health_upload_status is not None:
            health_upload_statuses.update([health_upload_status])
        uploaded_path = clean_string(row.get("health_last_uploaded_path"))
        if uploaded_path is not None:
            health_uploaded_paths.update([uploaded_path])
        failed_path = clean_string(row.get("health_last_failed_path"))
        if failed_path is not None:
            health_failed_paths.update([failed_path])
        drive_operation = clean_string(row.get("drive_last_operation"))
        drive_stage = clean_string(row.get("drive_last_stage"))
        if drive_operation is not None or drive_stage is not None:
            drive_diagnostic_rows += 1
            if drive_operation is not None:
                drive_operations.update([drive_operation])
            if drive_stage is not None:
                drive_stages.update([drive_stage])
            drive_success = bool_value(row.get("drive_last_success"))
            if drive_success is True:
                drive_success_true += 1
            elif drive_success is False:
                drive_success_false += 1
                if drive_stage is not None:
                    drive_failed_stages.update([drive_stage])
            drive_error_kind = clean_string(row.get("drive_last_error_kind"))
            if drive_error_kind is not None:
                drive_error_kinds.update([drive_error_kind])
            drive_http_code = finite_int(row.get("drive_last_http_code"))
            if drive_http_code is not None:
                drive_http_codes.update([str(drive_http_code)])
            failures = finite_number(row.get("drive_consecutive_failures"))
            if failures is not None:
                drive_consecutive_failures.append(failures)
            token_refreshes = finite_number(row.get("drive_token_refresh_count"))
            if token_refreshes is not None:
                drive_token_refresh_counts.append(token_refreshes)
            folder_known = bool_value(row.get("drive_folder_known"))
            if folder_known is True:
                drive_folder_known_true += 1
            elif folder_known is False:
                drive_folder_known_false += 1

        cycling_text_values = row_text_values(
            row,
            (
                "dynamic_face_visible_lines",
                "dynamic_face_large_text",
                "dynamic_face_headline",
                "dynamic_face_message",
                "dynamic_face_evidence",
                "complication_visible_lines",
                "complication_short_text",
                "complication_title",
                "complication_detail_text",
                "complication_evidence",
                "heart_rate_presentation_evidence",
            ),
        )
        evidence_text = "\n".join(cycling_text_values)
        if "Cycling inferred" in evidence_text:
            cycling_inferred_evidence_rows += 1
        cycling_face_row = clean_string(row.get("dynamic_face_mode")) == "biking_hr" or clean_string(
            row.get("complication_mode")
        ) == "biking_hr"
        if cycling_face_row:
            biking_face_rows += 1
            has_zone_hr = any(CYCLING_ZONE_HR_TEXT.search(value) for value in cycling_text_values)
            has_target_band = any(CYCLING_ZONE_TARGET_TEXT.search(value) for value in cycling_text_values)
            has_guidance = any(CYCLING_ZONE_GUIDANCE_TEXT.search(value) for value in cycling_text_values)
            has_payload_target = (
                finite_int(first_present(row, "agent_face_cycling_zone_2_low_bpm", "cycling_zone_2_low_bpm"))
                is not None
                and finite_int(first_present(row, "agent_face_cycling_zone_2_high_bpm", "cycling_zone_2_high_bpm"))
                is not None
            )
            if has_zone_hr:
                zone2_exact_heart_rate_rows += 1
            if has_target_band:
                zone2_target_band_rows += 1
            if has_guidance:
                zone2_guidance_rows += 1
            if has_payload_target:
                zone2_payload_target_rows += 1
            if has_zone_hr and has_target_band and has_payload_target:
                zone2_runtime_rows += 1

        stress_blockers = clean_string_list(row.get("stress_display_blockers"))
        if stress_blockers:
            stress_display_blockers.update(stress_blockers)
            movement_stress_display_blockers.update(stress_blockers)
            if "movement_context" in stress_blockers:
                stress_movement_blocked_rows += 1
            if "exercise_context" in stress_blockers:
                stress_exercise_blocked_rows += 1

        hrv_keys = (
            "hrv_available",
            "hrv_rmssd_ms",
            "hrv_at_ms",
            "hrv_source",
            "hrv_quality",
            "hrv_window_ms",
            "hrv_sdnn_ms",
            "hrv_pnn50_pct",
            "hrv_sample_quality",
            "hrv_rmssd_rejected_ms",
            "hrv_rmssd_rejected_at_ms",
            "hrv_rmssd_rejected_reason",
            "hrv_rmssd_rejected_quality",
            "rr_interval_count",
            "raw_rr_interval_count",
            "rejected_rr_interval_count",
            "low_confidence_rr_interval_count",
            "hrv_clean_rr_count",
            "hrv_raw_rr_count",
            "hrv_rejected_rr_count",
            "hrv_low_confidence_rr_count",
            "hrv_rmssd_rejected_clean_rr_count",
            "hrv_rmssd_rejected_raw_rr_count",
            "hrv_rmssd_rejected_rr_count",
            "hrv_rmssd_rejected_low_confidence_rr_count",
        )
        if event_type in {"hrv_rmssd", "hrv_rmssd_rejected"} or any(key in row for key in hrv_keys):
            hrv_rows += 1
            if event_type not in {"hrv_rmssd", "hrv_rmssd_rejected"}:
                hrv_latest_evidence_rows += 1
            hrv_available = bool_value(row.get("hrv_available"))
            if hrv_available is True:
                hrv_available_true += 1
            elif hrv_available is False:
                hrv_available_false += 1
            hrv_source = (
                clean_string(row.get("hrv_source"))
                or clean_string(row.get("hrv_rmssd_rejected_source"))
                or clean_string(row.get("source"))
            )
            if hrv_source is not None:
                hrv_sources.update([hrv_source])
            hrv_sample_quality = clean_string(row.get("hrv_sample_quality"))
            if hrv_sample_quality is not None:
                hrv_sample_qualities.update([hrv_sample_quality])
            if event_type == "hrv_rmssd":
                hrv_accepted_rows += 1
                append_finite(hrv_rmssd_values, row.get("hrv_rmssd_ms"))
                append_finite(hrv_quality_values, row.get("hrv_quality"))
                append_finite(hrv_window_values, row.get("hrv_window_ms"))
                append_finite(hrv_sdnn_values, row.get("hrv_sdnn_ms"))
                append_finite(hrv_pnn50_values, row.get("hrv_pnn50_pct"))
                append_finite(hrv_mean_heart_rate_values, row.get("hrv_mean_heart_rate_bpm"))
                append_non_negative_count(
                    hrv_clean_rr_counts,
                    first_present(row, "hrv_clean_rr_count", "rr_interval_count"),
                )
                append_non_negative_count(
                    hrv_raw_rr_counts,
                    first_present(row, "hrv_raw_rr_count", "raw_rr_interval_count"),
                )
                append_non_negative_count(
                    hrv_rejected_rr_counts,
                    first_present(row, "hrv_rejected_rr_count", "rejected_rr_interval_count"),
                )
                append_non_negative_count(
                    hrv_low_confidence_rr_counts,
                    first_present(row, "hrv_low_confidence_rr_count", "low_confidence_rr_interval_count"),
                )
            elif event_type == "hrv_rmssd_rejected" or "hrv_rmssd_rejected_at_ms" in row:
                hrv_rejected_rows += 1
                append_finite(
                    hrv_rejected_rmssd_values,
                    row.get("hrv_rmssd_rejected_ms")
                    if "hrv_rmssd_rejected_ms" in row
                    else row.get("hrv_rmssd_ms"),
                )
                append_finite(
                    hrv_rejected_quality_values,
                    row.get("hrv_rmssd_rejected_quality")
                    if "hrv_rmssd_rejected_quality" in row
                    else row.get("hrv_quality"),
                )
                rejection_reason = (
                    clean_string(row.get("hrv_rmssd_rejected_reason"))
                    or clean_string(row.get("reason"))
                    or hrv_sample_quality
                )
                if rejection_reason is not None:
                    hrv_rejection_reasons.update([rejection_reason])
                append_non_negative_count(
                    hrv_clean_rr_counts,
                    row.get("hrv_rmssd_rejected_clean_rr_count")
                    if "hrv_rmssd_rejected_clean_rr_count" in row
                    else row.get("rr_interval_count"),
                )
                append_non_negative_count(
                    hrv_raw_rr_counts,
                    row.get("hrv_rmssd_rejected_raw_rr_count")
                    if "hrv_rmssd_rejected_raw_rr_count" in row
                    else row.get("raw_rr_interval_count"),
                )
                append_non_negative_count(
                    hrv_rejected_rr_counts,
                    row.get("hrv_rmssd_rejected_rr_count")
                    if "hrv_rmssd_rejected_rr_count" in row
                    else row.get("rejected_rr_interval_count"),
                )
                append_non_negative_count(
                    hrv_low_confidence_rr_counts,
                    row.get("hrv_rmssd_rejected_low_confidence_rr_count")
                    if "hrv_rmssd_rejected_low_confidence_rr_count" in row
                    else row.get("low_confidence_rr_interval_count"),
                )
                previous_hrv_present = (
                    finite_number(row.get("previous_hrv_rmssd_ms")) is not None
                    or finite_number(row.get("hrv_rmssd_rejected_previous_ms")) is not None
                )
                clears_accepted = bool_value(row.get("clears_accepted_hrv"))
                if clears_accepted is True:
                    hrv_clear_accepted_rows += 1
                    if previous_hrv_present:
                        hrv_clear_accepted_with_previous_rows += 1
                    else:
                        hrv_clear_accepted_without_previous_rows += 1
                    if rejection_reason is not None:
                        hrv_clear_accepted_reasons.update([rejection_reason])
                elif clears_accepted is False and previous_hrv_present:
                    hrv_preserved_accepted_rows += 1
                    if rejection_reason is not None:
                        hrv_preserved_accepted_reasons.update([rejection_reason])

        stress_keys = (
            "stress_available",
            "stress_score",
            "stress_confidence",
            "stress_at_ms",
            "stress_model_version",
            "stress_primary_driver",
            "stress_drivers",
            "stress_displayable",
            "stress_display_blockers",
            "stress_heart_rate_score",
            "stress_hrv_score",
            "stress_eda_score",
            "stress_heart_rate_weight",
            "stress_hrv_weight",
            "stress_eda_weight",
            "stress_signal_alignment",
            "stress_signal_skew_ms",
            "stress_hr_only_fallback",
            "stress_hrv_only_fallback",
        )
        if event_type == "stress" or any(key in row for key in stress_keys):
            stress_rows += 1
            stress_available = bool_value(row.get("stress_available"))
            if stress_available is True:
                stress_available_true += 1
            elif stress_available is False:
                stress_available_false += 1
            stress_displayable = bool_value(row.get("stress_displayable"))
            if stress_displayable is True:
                stress_displayable_true += 1
            elif stress_displayable is False:
                stress_displayable_false += 1
            append_finite(stress_scores, row.get("stress_score"))
            append_finite(stress_confidences, row.get("stress_confidence"))
            model_version = clean_string(row.get("stress_model_version"))
            if model_version is None and finite_int(row.get("stress_model_version")) is not None:
                model_version = str(finite_int(row.get("stress_model_version")))
            if model_version is not None:
                stress_model_versions.update([model_version])
            primary_driver = clean_string(row.get("stress_primary_driver"))
            if primary_driver is not None:
                stress_primary_drivers.update([primary_driver])
            row_stress_drivers = clean_string_list(row.get("stress_drivers"))
            stress_drivers.update(row_stress_drivers)
            signal_alignment = clean_string(row.get("stress_signal_alignment"))
            if signal_alignment is not None:
                stress_signal_alignments.update([signal_alignment])
            append_finite(stress_hr_score_values, row.get("stress_heart_rate_score"))
            append_finite(stress_hrv_score_values, row.get("stress_hrv_score"))
            append_finite(stress_eda_score_values, row.get("stress_eda_score"))
            append_finite(stress_hr_weight_values, row.get("stress_heart_rate_weight"))
            append_finite(stress_hrv_weight_values, row.get("stress_hrv_weight"))
            append_finite(stress_eda_weight_values, row.get("stress_eda_weight"))
            append_finite(stress_hrv_quality_weight_values, row.get("stress_hrv_quality_weight"))
            append_finite(
                stress_hrv_diagnostic_adjustments,
                row.get("stress_hrv_diagnostic_adjustment"),
            )
            append_finite(
                stress_signal_confidence_adjustments,
                row.get("stress_signal_confidence_adjustment"),
            )
            append_finite(stress_signal_skews, row.get("stress_signal_skew_ms"))
            blended_with_prior = bool_value(row.get("stress_score_blended_with_prior"))
            if blended_with_prior is True:
                stress_prior_blended_true += 1
            elif blended_with_prior is False:
                stress_prior_blended_false += 1
            prior_requires_fresh = bool_value(row.get("stress_prior_requires_fresh_physiology"))
            if prior_requires_fresh is True:
                stress_prior_requires_fresh_true += 1
            elif prior_requires_fresh is False:
                stress_prior_requires_fresh_false += 1
            prior_contributes = bool_value(row.get("stress_prior_contributes_to_physiology"))
            if prior_contributes is True:
                stress_prior_contributes_true += 1
            elif prior_contributes is False:
                stress_prior_contributes_false += 1
            if finite_int(row.get("stress_prior_score")) is not None:
                stress_prior_rows += 1
                append_finite(stress_prior_scores, row.get("stress_prior_score"))
                append_finite(stress_prior_weights, row.get("stress_prior_weight"))
                append_finite(stress_prior_ages_ms, row.get("stress_prior_age_ms"))
                append_finite(
                    stress_prior_original_confidences,
                    row.get("stress_prior_original_confidence"),
                )
                stress_prior_source = clean_string(row.get("stress_prior_source"))
                if stress_prior_source is not None:
                    stress_prior_sources.update([stress_prior_source])
            if bool_value(row.get("stress_hr_only_fallback")) is True:
                stress_hr_only_fallback_rows += 1
            if bool_value(row.get("stress_hrv_only_fallback")) is True:
                stress_hrv_only_fallback_rows += 1
            driver_text = " ".join(row_stress_drivers + ([primary_driver] if primary_driver else [])).lower()
            stress_hrv_score = finite_number(row.get("stress_hrv_score"))
            if finite_number(row.get("stress_heart_rate_score")) is not None or "hr_" in driver_text or "heart_rate" in driver_text:
                stress_hr_component_rows += 1
            if stress_hrv_score is not None or "hrv" in driver_text or "rmssd" in driver_text:
                stress_hrv_component_rows += 1
            if has_scored_stress_hrv_component(
                stress_hrv_score,
                primary_driver,
                row_stress_drivers,
            ):
                stress_hrv_scored_component_rows += 1
            if (
                finite_number(row.get("stress_eda_score")) is not None
                or finite_number(row.get("stress_eda_weight")) is not None
                or "eda" in driver_text
                or "skin_conductance" in driver_text
            ):
                stress_eda_component_rows += 1
            if bool_value(row.get("stress_evidence_compacted")) is True:
                stress_compacted_rows += 1
                compaction_version = clean_string(row.get("stress_evidence_compaction_version"))
                if compaction_version is None:
                    finite_version = finite_int(row.get("stress_evidence_compaction_version"))
                    if finite_version is not None:
                        compaction_version = str(finite_version)
                if compaction_version is not None:
                    stress_compaction_versions.update([compaction_version])
                stress_omitted_sources.update(
                    clean_string_list(row.get("stress_evidence_omitted_sources"))
                )
                if finite_int(row.get("samsung_raw_sensor_probe_ref_at_ms")) is not None:
                    stress_raw_probe_reference_rows += 1

        if event_type == "samsung_heart_rate_continuous":
            samsung_hr_continuous_rows += 1
            capture_reason = clean_string(row.get("samsung_heart_rate_continuous_capture_reason"))
            if capture_reason is not None:
                samsung_hr_continuous_capture_reasons.update([capture_reason])
            status_label = clean_string(row.get("samsung_heart_rate_continuous_heart_rate_status_label"))
            if status_label is not None:
                samsung_hr_continuous_status_labels.update([status_label])
            append_finite(
                samsung_hr_continuous_heart_rates,
                row.get("samsung_heart_rate_continuous_heart_rate_bpm"),
            )
            append_non_negative_count(
                samsung_hr_continuous_samples_seen_values,
                row.get("samsung_heart_rate_continuous_samples_seen"),
            )
            append_non_negative_count(
                samsung_hr_continuous_ibi_samples_seen_values,
                row.get("samsung_heart_rate_continuous_ibi_samples_seen"),
            )
            ibi_count = finite_int(row.get("samsung_heart_rate_continuous_ibi_count"))
            if ibi_count is None and isinstance(row.get("samsung_heart_rate_continuous_ibi_ms"), list):
                ibi_count = len(row["samsung_heart_rate_continuous_ibi_ms"])
            clean_ibi_count = finite_int(row.get("samsung_heart_rate_continuous_clean_ibi_count"))
            low_confidence_ibi_count = finite_int(
                row.get("samsung_heart_rate_continuous_low_confidence_ibi_count")
            )
            non_positive_ibi_count = finite_int(
                row.get("samsung_heart_rate_continuous_non_positive_ibi_count")
            )
            append_non_negative_count(samsung_hr_continuous_ibi_counts, ibi_count)
            append_non_negative_count(samsung_hr_continuous_clean_ibi_counts, clean_ibi_count)
            append_non_negative_count(
                samsung_hr_continuous_low_confidence_ibi_counts,
                low_confidence_ibi_count,
            )
            append_non_negative_count(
                samsung_hr_continuous_non_positive_ibi_counts,
                non_positive_ibi_count,
            )
            if (ibi_count or 0) > 0:
                samsung_hr_continuous_ibi_packet_rows += 1
                short_candidate = samsung_ibi_short_clean_run_candidate(row)
                if short_candidate is not None:
                    samsung_hr_continuous_short_clean_candidate_rows += 1
                    samsung_hr_continuous_short_clean_candidate_counts.append(
                        short_candidate["clean_rr_count"]
                    )
                    samsung_hr_continuous_short_clean_candidate_windows.append(
                        short_candidate["window_ms"]
                    )
                    samsung_hr_continuous_short_clean_candidate_rmssd.append(
                        short_candidate["rmssd_ms"]
                    )
            if bool_value(row.get("samsung_heart_rate_continuous_ibi_status_mismatch")) is True:
                samsung_hr_continuous_status_mismatch_rows += 1

        raw_probe_samples: list[dict[str, Any]] = []
        if event_type == "samsung_raw_sensor_probe" and isinstance(row.get("sample"), dict):
            raw_probe_samples.append(row["sample"])
        raw_probe_history = row.get("samsung_raw_sensor_probe_samples")
        if isinstance(raw_probe_history, list):
            raw_probe_samples.extend(
                sample for sample in raw_probe_history if isinstance(sample, dict)
            )
        elif isinstance(row.get("samsung_raw_sensor_probe_last"), dict):
            raw_probe_samples.append(row["samsung_raw_sensor_probe_last"])
        raw_probe_value_sensors = clean_string_list(row.get("samsung_raw_sensor_probe_value_sensors"))
        raw_probe_ref_at_ms = finite_int(row.get("samsung_raw_sensor_probe_ref_at_ms"))
        raw_probe_ref_value_sensors = clean_string_list(row.get("samsung_raw_sensor_probe_ref_value_sensors"))
        if raw_probe_ref_at_ms is not None:
            samsung_raw_sensor_probe_reference_rows += 1
            samsung_raw_sensor_probe_reference_event_types.update([event_type])
            samsung_raw_sensor_probe_reference_value_sensors.update(raw_probe_ref_value_sensors)
        if (
            raw_probe_samples
            or finite_int(row.get("samsung_raw_sensor_probe_at_ms")) is not None
            or raw_probe_value_sensors
        ):
            samsung_raw_sensor_probe_rows += 1
            samsung_raw_sensor_probe_value_sensors.update(raw_probe_value_sensors)
        for sample in raw_probe_samples:
            samsung_raw_sensor_probe_sample_rows += 1
            sensor_name = clean_string(sample.get("sensor_name"))
            if sensor_name is not None:
                samsung_raw_sensor_probe_sensors.update([sensor_name])
            string_type = clean_string(sample.get("sensor_string_type"))
            if string_type is not None:
                samsung_raw_sensor_probe_string_types.update([string_type])
            required_permission = clean_string(sample.get("sensor_required_permission"))
            if required_permission is not None:
                samsung_raw_sensor_probe_required_permissions.update([required_permission])
            registration_blocker = clean_string(sample.get("registration_blocker"))
            if registration_blocker is not None:
                samsung_raw_sensor_probe_registration_blockers.update([registration_blocker])
            error = clean_string(sample.get("error"))
            if error is not None:
                samsung_raw_sensor_probe_errors.update([error])
            decoded_kind = clean_string(sample.get("value_decoded_kind"))
            if decoded_kind is not None:
                samsung_raw_sensor_probe_decoded_kinds.update([decoded_kind])
            registered = bool_value(sample.get("registered"))
            if registered is True:
                samsung_raw_sensor_probe_registered_rows += 1
            value_count = finite_int(sample.get("value_count"))
            has_values = (
                (value_count is not None and value_count > 0)
                or bool(sample.get("values"))
                or bool(sample.get("value_raw_ints"))
                or bool(sample.get("value_packed_24bit_counts"))
            )
            if has_values:
                samsung_raw_sensor_probe_value_rows += 1
                if sensor_name is not None:
                    samsung_raw_sensor_probe_value_sensors.update([sensor_name])
            append_non_negative_count(samsung_raw_sensor_probe_value_counts, value_count)
            append_non_negative_count(
                samsung_raw_sensor_probe_packed24_nonzero_counts,
                sample.get("value_packed_24bit_nonzero_count"),
            )
            if registered is False or registration_blocker is not None:
                samsung_raw_sensor_probe_blocked_rows += 1

        level = finite_int(row.get("battery_level"))
        if level is not None and timestamp is not None and 0 <= level <= 100:
            battery_rows.append(
                {
                    "timestamp_ms": timestamp,
                    "level": level,
                    "charging": bool_value(row.get("battery_charging")),
                    "drain_percent_per_hour": finite_number(row.get("battery_drain_percent_per_hour")),
                    "average_drain_percent_per_hour": finite_number(
                        row.get("battery_average_drain_percent_per_hour")
                    ),
                }
            )

        if "agent_face_priority_selection_outcome" in row or "dynamic_face_priority" in row:
            priority_rows += 1

        samsung_keys = (
            "samsung_health_sensor_sdk_available",
            "samsung_health_platform_connected",
            "samsung_heart_rate_ibi_supported",
            "samsung_heart_rate_tracker_started",
            "samsung_health_sensor_tracker_types",
            "samsung_health_sensor_started_tracker_types",
            "samsung_health_sensor_tracker_start_errors",
            "samsung_health_sensor_sdk_tracker_types",
            "samsung_health_sensor_sdk_value_keys",
            "samsung_heart_rate_continuous_value_keys",
            "samsung_health_connection_error_name",
            "samsung_raw_sensor_probe_at_ms",
            "samsung_raw_sensor_probe_last",
            "samsung_raw_sensor_probe_samples",
            "samsung_raw_sensor_probe_value_sensors",
            "samsung_raw_sensor_probe_ref_at_ms",
            "samsung_raw_sensor_probe_ref_value_sensors",
        )
        if event_type == "samsung_raw_sensor_probe" or any(key in row for key in samsung_keys):
            samsung_rows += 1
            sdk_available = bool_value(row.get("samsung_health_sensor_sdk_available"))
            if sdk_available is not None:
                samsung_sdk_audited_rows += 1
                if sdk_available:
                    samsung_sdk_available_rows += 1
                else:
                    samsung_sdk_unavailable_rows += 1
            platform_connected = bool_value(row.get("samsung_health_platform_connected"))
            if platform_connected is True:
                samsung_platform_connected_rows += 1
            elif platform_connected is False:
                samsung_platform_disconnected_rows += 1
            ibi_supported = bool_value(row.get("samsung_heart_rate_ibi_supported"))
            if ibi_supported is True:
                samsung_ibi_supported_rows += 1
            elif ibi_supported is False:
                samsung_ibi_unsupported_rows += 1
            hr_tracker_started = bool_value(row.get("samsung_heart_rate_tracker_started"))
            if hr_tracker_started is True:
                samsung_hr_tracker_started_rows += 1
            elif hr_tracker_started is False:
                samsung_hr_tracker_stopped_rows += 1
            tracker_errors = clean_string_list(row.get("samsung_health_sensor_tracker_start_errors"))
            if any(SAMSUNG_TRACKERS_DISABLED_BY_POLICY in error for error in tracker_errors):
                samsung_hr_tracker_disabled_by_policy_rows += 1
            samsung_tracker_start_errors.update(tracker_errors)
            samsung_tracker_types.update(clean_string_list(row.get("samsung_health_sensor_tracker_types")))
            samsung_started_tracker_types.update(
                clean_string_list(row.get("samsung_health_sensor_started_tracker_types"))
            )
            connection_error = clean_string(row.get("samsung_health_connection_error_name"))
            if connection_error is not None:
                samsung_connection_errors.update([connection_error])
            samsung_missing_core_permissions.update(
                clean_string_list(row.get("samsung_health_sensor_missing_core_permissions"))
            )
            samsung_missing_advanced_permissions.update(
                clean_string_list(row.get("samsung_health_sensor_missing_advanced_permissions"))
            )

        schema_version = finite_int(row.get("agent_face_priority_feedback_schema_version"))
        if schema_version is not None:
            priority_feedback_schema_versions[str(schema_version)] += 1
        feedback_events = row.get("agent_face_priority_feedback_events")
        if isinstance(feedback_events, list):
            valid_events = [event for event in feedback_events if isinstance(event, dict)]
            if valid_events:
                priority_feedback_rows += 1
            for event in valid_events:
                priority_feedback_events += 1
                feedback_event_sequence = priority_feedback_events
                feedback_key = clean_string(event.get("feedback_key"))
                feedback_key_source = clean_string(event.get("feedback_key_source"))
                outcome = clean_string(event.get("outcome"))
                target = clean_string(event.get("target"))
                reason = clean_string(event.get("reason"))
                if feedback_key is not None:
                    priority_feedback_keys.update([feedback_key])
                if feedback_key_source is not None:
                    priority_feedback_key_sources.update([feedback_key_source])
                if feedback_key_source == "auto_decision_signature" or bool_value(
                    event.get("feedback_key_generated")
                ) is True:
                    priority_feedback_generated_keys += 1
                elif feedback_key_source == "companion":
                    priority_feedback_companion_keys += 1
                if outcome is not None:
                    priority_feedback_outcomes.update([outcome])
                if target is not None:
                    priority_feedback_targets.update([target])
                if target is not None and outcome is not None:
                    priority_feedback_target_outcomes.update([f"{target}:{outcome}"])
                if reason is not None:
                    priority_feedback_reasons.update([reason])
                competing_mode = clean_string(event.get("competing_mode"))
                if competing_mode is not None:
                    priority_feedback_competing_modes.update([competing_mode])
                competing_priority_source = clean_string(event.get("competing_priority_source"))
                if competing_priority_source is not None:
                    priority_feedback_competing_priority_sources.update([competing_priority_source])
                if bool_value(event.get("selected")) is True:
                    priority_feedback_selected += 1
                if bool_value(event.get("candidate")) is True:
                    priority_feedback_candidate += 1
                competing_protected = bool_value(event.get("competing_protected"))
                if competing_protected is True:
                    priority_feedback_competing_protected += 1
                elif competing_protected is False:
                    priority_feedback_competing_unprotected += 1
                margin = finite_number(event.get("priority_margin"))
                if margin is not None:
                    priority_feedback_margins.append(margin)
                effective_priority = finite_number(event.get("effective_priority"))
                base_priority = finite_number(event.get("base_priority"))
                priority_freshness = finite_number(event.get("priority_fresh_for_ms"))
                if priority_freshness is not None:
                    priority_feedback_events_with_freshness += 1
                    priority_feedback_freshness_ms.append(priority_freshness)
                priority_requested_freshness = finite_number(
                    event.get("priority_requested_fresh_for_ms")
                )
                if priority_requested_freshness is not None:
                    priority_feedback_events_with_requested_freshness += 1
                    priority_feedback_requested_freshness_ms.append(
                        priority_requested_freshness
                    )
                priority_decay = finite_number(event.get("priority_decay_per_hour"))
                if priority_decay is not None:
                    priority_feedback_events_with_decay += 1
                    priority_feedback_decay_per_hour.append(priority_decay)
                priority_requested_decay = finite_number(
                    event.get("priority_requested_decay_per_hour")
                )
                if priority_requested_decay is not None:
                    priority_feedback_requested_decay_per_hour.append(priority_requested_decay)
                if (
                    target is not None
                    and outcome is not None
                    and reason is not None
                    and competing_mode is not None
                    and margin is not None
                ):
                    event_pattern = ":".join(
                        (
                            target,
                            outcome,
                            reason,
                            competing_mode,
                            feedback_number_key(margin),
                        )
                    )
                    priority_feedback_event_patterns.update([event_pattern])
                    if feedback_key is not None:
                        priority_feedback_keyed_event_patterns.update(
                            [f"{event_pattern}:{feedback_key}"]
                        )
                embedded_signature = clean_string(event.get("decision_signature"))
                if embedded_signature is not None:
                    priority_feedback_events_with_embedded_signature += 1
                embedded_signature_version = finite_int(event.get("decision_signature_version"))
                if embedded_signature_version is not None:
                    priority_feedback_events_with_embedded_signature_version += 1
                    priority_feedback_embedded_decision_signature_versions.update(
                        [str(embedded_signature_version)]
                    )
                sample = priority_feedback_sample(
                    row=row,
                    event=event,
                    event_type=event_type,
                    timestamp=timestamp,
                )
                if "decision_signature" in sample:
                    priority_feedback_events_with_signature += 1
                decision_signature_version = finite_int(sample.get("decision_signature_version"))
                if decision_signature_version is not None:
                    priority_feedback_events_with_signature_version += 1
                    priority_feedback_decision_signature_versions.update(
                        [str(decision_signature_version)]
                    )
                if feedback_key is not None:
                    key_state = priority_feedback_key_states.setdefault(
                        feedback_key,
                        new_priority_feedback_key_state(feedback_key),
                    )
                    key_state["events"] += 1
                    if target is not None:
                        key_state["targets"].update([target])
                    if outcome is not None:
                        key_state["outcomes"].update([outcome])
                    if target is not None and outcome is not None:
                        key_state["target_outcomes"].update([f"{target}:{outcome}"])
                    if reason is not None:
                        key_state["reasons"].update([reason])
                    if competing_mode is not None:
                        key_state["competing_modes"].update([competing_mode])
                    if competing_priority_source is not None:
                        key_state["competing_priority_sources"].update([competing_priority_source])
                    if bool_value(event.get("selected")) is True:
                        key_state["selected_events"] += 1
                    if bool_value(event.get("candidate")) is True:
                        key_state["candidate_events"] += 1
                    if competing_protected is True:
                        key_state["competing_protected_events"] += 1
                    elif competing_protected is False:
                        key_state["competing_unprotected_events"] += 1
                    if margin is not None:
                        key_state["priority_margins"].append(margin)
                    if effective_priority is not None:
                        key_state["effective_priorities"].append(effective_priority)
                    if base_priority is not None:
                        key_state["base_priorities"].append(base_priority)
                    if priority_freshness is not None:
                        key_state["priority_freshness_ms"].append(priority_freshness)
                    if priority_requested_freshness is not None:
                        key_state["priority_requested_freshness_ms"].append(
                            priority_requested_freshness
                        )
                    if priority_decay is not None:
                        key_state["priority_decay_per_hour"].append(priority_decay)
                    if priority_requested_decay is not None:
                        key_state["priority_requested_decay_per_hour"].append(
                            priority_requested_decay
                        )
                    if decision_signature_version is not None:
                        key_state["decision_signature_versions"].update(
                            [str(decision_signature_version)]
                        )
                    if embedded_signature_version is not None:
                        key_state["embedded_decision_signature_versions"].update(
                            [str(embedded_signature_version)]
                        )
                    observation = newer_observation(
                        key_state["latest_observation"],
                        timestamp,
                        feedback_event_sequence,
                    )
                    if observation != key_state["latest_observation"]:
                        key_state["latest_observation"] = observation
                        key_state["latest_event"] = sample
                priority_feedback_samples.append(sample)

    duration_ms = (last_ts - first_ts) if first_ts is not None and last_ts is not None else None
    duration_hours = duration_ms / 3_600_000.0 if duration_ms is not None and duration_ms > 0 else None

    battery_rows.sort(key=lambda item: item["timestamp_ms"])
    discharge_rows = [row for row in battery_rows if row.get("charging") is not True]
    first_battery = discharge_rows[0] if discharge_rows else None
    last_battery = discharge_rows[-1] if discharge_rows else None
    observed_drain_rate = None
    projected_runtime_hours = None
    if first_battery is not None and last_battery is not None:
        elapsed_ms = last_battery["timestamp_ms"] - first_battery["timestamp_ms"]
        drain_percent = max(0, first_battery["level"] - last_battery["level"])
        if elapsed_ms > 0 and drain_percent > 0:
            observed_drain_rate = drain_percent * 3_600_000.0 / elapsed_ms
            projected_runtime_hours = TARGET_USABLE_BATTERY_PERCENT / observed_drain_rate

    latest_average_rate = next(
        (
            row["average_drain_percent_per_hour"]
            for row in reversed(discharge_rows)
            if row.get("average_drain_percent_per_hour") is not None
        ),
        None,
    )
    latest_window_rate = next(
        (
            row["drain_percent_per_hour"]
            for row in reversed(discharge_rows)
            if row.get("drain_percent_per_hour") is not None
        ),
        None,
    )

    mic_timestamps.sort()
    first_mic_ts = mic_timestamps[0] if mic_timestamps else None
    last_mic_ts = mic_timestamps[-1] if mic_timestamps else None
    max_mic_evidence_gap_ms = max(
        (right - left for left, right in zip(mic_timestamps, mic_timestamps[1:])),
        default=0 if mic_timestamps else None,
    )
    mic_coverage_start_gap_ms = (
        first_mic_ts - first_ts
        if first_mic_ts is not None and first_ts is not None and first_mic_ts >= first_ts
        else None
    )
    mic_coverage_end_gap_ms = (
        last_ts - last_mic_ts
        if last_mic_ts is not None and last_ts is not None and last_ts >= last_mic_ts
        else None
    )
    mic_continuity_gap_ms = max(
        (
            gap
            for gap in (
                max_mic_evidence_gap_ms,
                mic_coverage_start_gap_ms,
                mic_coverage_end_gap_ms,
            )
            if gap is not None
        ),
        default=None,
    )
    mic_continuous = (
        mic_rows > 0
        and mic_continuity_gap_ms is not None
        and mic_continuity_gap_ms <= DEFAULT_MAX_MIC_EVIDENCE_GAP_MS
    )
    latest_mic_recording = latest_mic_observation.get("recording")
    latest_mic_audio_record_active = latest_mic_observation.get("audio_record_active")
    latest_mic_hardware_active = latest_mic_observation.get("mic_hardware_active")
    latest_mic_silenced = latest_mic_observation.get("mic_silenced_by_system")
    latest_mic_healthy = (
        latest_mic_recording is True
        and latest_mic_audio_record_active is True
        and latest_mic_hardware_active is True
        and latest_mic_silenced is not True
    )

    movement_timestamps.sort()
    first_movement_ts = movement_timestamps[0] if movement_timestamps else None
    last_movement_ts = movement_timestamps[-1] if movement_timestamps else None
    max_movement_evidence_gap_ms = max(
        (right - left for left, right in zip(movement_timestamps, movement_timestamps[1:])),
        default=0 if movement_timestamps else None,
    )
    movement_coverage_start_gap_ms = (
        first_movement_ts - first_ts
        if first_movement_ts is not None and first_ts is not None and first_movement_ts >= first_ts
        else None
    )
    movement_coverage_end_gap_ms = (
        last_ts - last_movement_ts
        if last_movement_ts is not None and last_ts is not None and last_ts >= last_movement_ts
        else None
    )
    runtime_gap_summary = {
        "diagnostic_rows": runtime_gap_diagnostic_rows,
        "diagnostic_channels": dict(runtime_gap_diagnostic_channels.most_common()),
        "diagnostic_reasons": dict(runtime_gap_diagnostic_reasons.most_common()),
        "diagnostic_gap_ms": numeric_summary(runtime_gap_diagnostic_values),
        "diagnostic_expected_intervals_missed": numeric_summary(
            runtime_gap_diagnostic_expected_intervals_missed
        ),
        "diagnostic_exceeds_mic_continuity_limit_true": (
            runtime_gap_diagnostic_exceeds_mic_limit_true
        ),
        "diagnostic_exceeds_mic_continuity_limit_false": (
            runtime_gap_diagnostic_exceeds_mic_limit_false
        ),
        "global": evidence_gap_summary(event_gap_points, first_ts, last_ts),
        "mic": evidence_gap_summary(mic_gap_points, first_ts, last_ts),
        "movement": evidence_gap_summary(movement_gap_points, first_ts, last_ts),
        "event_types": event_type_gap_summary(event_gap_points_by_type),
    }
    package_version_summary = package_versions_summary(
        rows=package_version_rows,
        app_version_names=app_version_names,
        app_version_codes=app_version_codes,
        watchface_version_names=watchface_version_names,
        watchface_version_codes=watchface_version_codes,
        watchface_version_aligned_true=watchface_version_aligned_true,
        watchface_version_aligned_false=watchface_version_aligned_false,
        latest=latest_package_versions,
    )

    event_rate = rate_per_hour(total_events, duration_hours)
    byte_rate = rate_per_hour(total_bytes, duration_hours)
    event_rates = {
        key: round_or_none(rate_per_hour(value, duration_hours), 6)
        for key, value in type_counts.items()
    }
    event_bytes_per_hour = {
        key: round_or_none(rate_per_hour(value, duration_hours), 3)
        for key, value in type_bytes.items()
    }
    top_types = [
        {
            "type": key,
            "count": value,
            "rate_per_hour": round_or_none(rate_per_hour(value, duration_hours), 1),
            "rate_per_hour_exact": event_rates.get(key),
        }
        for key, value in type_counts.most_common(12)
    ]
    top_type_bytes = [
        {
            "type": key,
            "bytes": value,
            "bytes_per_hour": round_or_none(rate_per_hour(value, duration_hours), 1),
            "bytes_per_hour_exact": event_bytes_per_hour.get(key),
            "count": type_counts.get(key, 0),
            "average_bytes": round_or_none(value / type_counts[key], 1) if type_counts.get(key) else None,
        }
        for key, value in type_bytes.most_common(12)
    ]
    priority_feedback_samples.sort(key=lambda item: item.get("timestamp_ms", -1))
    priority_feedback_margin_summary = numeric_summary(priority_feedback_margins)
    priority_feedback_freshness_summary = numeric_summary(priority_feedback_freshness_ms)
    priority_feedback_requested_freshness_summary = numeric_summary(
        priority_feedback_requested_freshness_ms
    )
    priority_feedback_decay_summary = numeric_summary(priority_feedback_decay_per_hour)
    priority_feedback_requested_decay_summary = numeric_summary(
        priority_feedback_requested_decay_per_hour
    )
    priority_feedback_key_summary_items = sorted(
        (
            priority_feedback_key_summary(state)
            for state in priority_feedback_key_states.values()
        ),
        key=lambda item: (-item["events"], item["feedback_key"]),
    )
    samsung_ibi_ready = samsung_ibi_supported_rows > 0 and samsung_hr_tracker_started_rows > 0

    agent_face_rejection_marker = analyze_agent_face_rejection_marker(root)
    summary = {
        "root": str(root),
        "jsonl_files": len(files),
        "diagnostic_segments": diagnostic_segments,
        "bytes": total_bytes,
        "events": total_events,
        "duration_hours": round_or_none(duration_hours),
        "event_rate_per_hour": round_or_none(event_rate, 1),
        "event_rate_per_hour_exact": round_or_none(event_rate, 6),
        "event_rates_per_hour": dict(sorted(event_rates.items())),
        "event_bytes_by_type": dict(sorted(type_bytes.items())),
        "event_bytes_per_hour": dict(sorted(event_bytes_per_hour.items())),
        "bytes_per_hour": round_or_none(byte_rate, 1),
        "bytes_per_hour_exact": round_or_none(byte_rate, 3),
        "first_timestamp_ms": first_ts,
        "last_timestamp_ms": last_ts,
        "top_event_types": top_types,
        "top_event_type_bytes": top_type_bytes,
        "watch_models": dict(watch_models.most_common()),
        "package_versions": package_version_summary,
        "parse_error_count": len(parse_errors),
        "parse_errors": parse_errors[:20],
        "drive_root": analyze_drive_root(root, last_ts),
        "agent_face_rejection": {
            "present": agent_face_rejection_rows > 0 or bool(agent_face_rejection_marker.get("present")),
            "rows": agent_face_rejection_rows,
            "marker_present": bool(agent_face_rejection_marker.get("present")),
            "marker": agent_face_rejection_marker,
            "latest": latest_agent_face_rejection,
            "reasons": dict(agent_face_rejection_reasons.most_common(8)),
            "actions_required": dict(agent_face_rejection_actions.most_common(8)),
            "top_level_keys": dict(agent_face_rejection_top_level_keys.most_common()),
            "payload_sha256": dict(agent_face_rejection_payload_sha256.most_common(5)),
            "json_object_valid_true": agent_face_rejection_json_object_valid_true,
            "json_object_valid_false": agent_face_rejection_json_object_valid_false,
        },
        "battery": {
            "rows": len(battery_rows),
            "runtime_rows": battery_runtime_rows,
            "first_level": first_battery["level"] if first_battery else None,
            "last_level": last_battery["level"] if last_battery else None,
            "observed_drain_percent_per_hour": round_or_none(observed_drain_rate),
            "latest_average_drain_percent_per_hour": round_or_none(latest_average_rate),
            "latest_window_drain_percent_per_hour": round_or_none(latest_window_rate),
            "projected_runtime_hours": round_or_none(projected_runtime_hours),
            "target_runtime_hours": TARGET_RUNTIME_HOURS,
            "target_max_drain_percent_per_hour": TARGET_MAX_DRAIN_PERCENT_PER_HOUR,
            "meets_16h_target": (
                observed_drain_rate is not None
                and observed_drain_rate <= TARGET_MAX_DRAIN_PERCENT_PER_HOUR
            ),
            "attribution_rows": battery_attribution_rows,
            "attribution_complete_rows": battery_attribution_complete_rows,
            "attribution_missing_fields": dict(battery_attribution_missing_fields.most_common()),
            "attribution_confidences": dict(battery_attribution_confidences.most_common()),
            "attribution_active": dict(battery_attribution_active.most_common()),
            "attribution_total_drain_percent_per_hour": numeric_summary(battery_attribution_total_rates),
            "attribution_audio_percent_per_hour": numeric_summary(battery_attribution_audio_rates),
            "attribution_upload_percent_per_hour": numeric_summary(battery_attribution_upload_rates),
            "attribution_health_sensors_percent_per_hour": numeric_summary(battery_attribution_health_sensor_rates),
            "attribution_render_percent_per_hour": numeric_summary(battery_attribution_render_rates),
            "attribution_idle_percent_per_hour": numeric_summary(battery_attribution_idle_rates),
        },
        "mic": {
            "rows": mic_rows,
            "recording_false": recording_false,
            "audio_record_false": audio_record_false,
            "mic_hardware_false": mic_hardware_false,
            "mic_silenced_true": mic_silenced_true,
            "latest_timestamp_ms": latest_mic_observation.get("timestamp_ms"),
            "latest_event_type": latest_mic_observation.get("event_type"),
            "latest_recording": latest_mic_recording,
            "latest_audio_record_active": latest_mic_audio_record_active,
            "latest_mic_hardware_active": latest_mic_hardware_active,
            "latest_mic_silenced_by_system": latest_mic_silenced,
            "latest_mic_contract_state": latest_mic_observation.get("mic_contract_state"),
            "latest_mic_contract_capturing": latest_mic_observation.get("mic_contract_capturing"),
            "latest_healthy": latest_mic_healthy,
            "recovered_to_latest_healthy": (
                latest_mic_healthy
                and (
                    recording_false > 0
                    or audio_record_false > 0
                    or mic_hardware_false > 0
                    or mic_silenced_true > 0
                )
            ),
            "heartbeat_rows": mic_heartbeat_rows,
            "heartbeat_reasons": dict(mic_heartbeat_reasons.most_common()),
            "heartbeat_interval_ms": numeric_summary(mic_heartbeat_intervals),
            "first_timestamp_ms": first_mic_ts,
            "last_timestamp_ms": last_mic_ts,
            "max_evidence_gap_ms": max_mic_evidence_gap_ms,
            "coverage_start_gap_ms": mic_coverage_start_gap_ms,
            "coverage_end_gap_ms": mic_coverage_end_gap_ms,
            "max_continuity_gap_ms": mic_continuity_gap_ms,
            "max_allowed_evidence_gap_ms": DEFAULT_MAX_MIC_EVIDENCE_GAP_MS,
            "continuous": mic_continuous,
            "healthy": (
                mic_rows > 0
                and mic_continuous
                and recording_false == 0
                and audio_record_false == 0
                and mic_hardware_false == 0
                and mic_silenced_true == 0
            ),
        },
        "movement": {
            "rows": movement_rows,
            "active_true": movement_active_true,
            "active_false": movement_active_false,
            "first_timestamp_ms": first_movement_ts,
            "last_timestamp_ms": last_movement_ts,
            "max_evidence_gap_ms": max_movement_evidence_gap_ms,
            "coverage_start_gap_ms": movement_coverage_start_gap_ms,
            "coverage_end_gap_ms": movement_coverage_end_gap_ms,
            "daily_metric_rows": type_counts.get("daily_metric", 0),
            "motion_summary_rows": type_counts.get("motion_summary", 0),
            "user_activity_rows": type_counts.get("user_activity", 0),
            "daily_metric_rejected_rows": type_counts.get("daily_metric_rejected", 0),
            "user_activity_rejected_rows": type_counts.get("user_activity_rejected", 0),
            "movement_sources": dict(movement_sources.most_common()),
            "activity_states": dict(movement_activity_states.most_common()),
            "exercise_types": dict(movement_exercise_types.most_common()),
            "daily_metrics": dict(movement_daily_metrics.most_common()),
            "steps_per_min": numeric_summary(movement_steps_rates),
            "distance_m_per_min": numeric_summary(movement_distance_rates),
            "calories_per_min": numeric_summary(movement_calorie_rates),
            "motion_summary_sample_count": numeric_summary(motion_summary_sample_counts),
            "motion_summary_sample_rate_hz": numeric_summary(motion_summary_sample_rates),
            "motion_summary_mean_magnitude_g": numeric_summary(motion_summary_mean_magnitudes),
            "motion_summary_std_magnitude_g": numeric_summary(motion_summary_std_magnitudes),
            "motion_summary_min_magnitude_g": numeric_summary(motion_summary_min_magnitudes),
            "motion_summary_max_magnitude_g": numeric_summary(motion_summary_max_magnitudes),
            "motion_summary_max_delta_g": numeric_summary(motion_summary_max_deltas),
            "motion_summary_std_x_g": numeric_summary(motion_summary_std_x),
            "motion_summary_std_y_g": numeric_summary(motion_summary_std_y),
            "motion_summary_std_z_g": numeric_summary(motion_summary_std_z),
            "motion_summary_active_count": numeric_summary(motion_summary_active_counts),
            "motion_summary_active_streak_duration_ms": numeric_summary(motion_summary_active_streak_durations),
            "motion_summary_active_reasons": dict(motion_summary_active_reasons.most_common()),
            "observed_rate_rows": movement_observed_rate_rows,
            "observed_rate_stale_true": movement_observed_rate_stale_true,
            "observed_rate_reasons": dict(movement_observed_rate_reasons.most_common()),
            "steps_per_min_observed": numeric_summary(movement_steps_rates_observed),
            "distance_m_per_min_observed": numeric_summary(movement_distance_rates_observed),
            "calories_per_min_observed": numeric_summary(movement_calorie_rates_observed),
            "explicit_biking_rows": explicit_biking_rows,
            "inferred_cycling_candidate_rows": inferred_cycling_candidate_rows,
            "cycling_inferred_evidence_rows": cycling_inferred_evidence_rows,
            "biking_face_rows": biking_face_rows,
            "zone2_exact_heart_rate_rows": zone2_exact_heart_rate_rows,
            "zone2_target_band_rows": zone2_target_band_rows,
            "zone2_guidance_rows": zone2_guidance_rows,
            "zone2_payload_target_rows": zone2_payload_target_rows,
            "zone2_runtime_rows": zone2_runtime_rows,
            "stress_movement_blocked_rows": stress_movement_blocked_rows,
            "stress_exercise_blocked_rows": stress_exercise_blocked_rows,
            "stress_display_blockers": dict(movement_stress_display_blockers.most_common()),
        },
        "drive": {
            "last_drive_statuses": dict(drive_statuses.most_common()),
            "health_upload_statuses": dict(health_upload_statuses.most_common()),
            "diagnostic_rows": drive_diagnostic_rows,
            "operations": dict(drive_operations.most_common()),
            "stages": dict(drive_stages.most_common()),
            "failed_stages": dict(drive_failed_stages.most_common()),
            "success_true": drive_success_true,
            "success_false": drive_success_false,
            "error_kinds": dict(drive_error_kinds.most_common()),
            "http_codes": dict(drive_http_codes.most_common()),
            "consecutive_failures": numeric_summary(drive_consecutive_failures),
            "token_refresh_count": numeric_summary(drive_token_refresh_counts),
            "folder_known_true": drive_folder_known_true,
            "folder_known_false": drive_folder_known_false,
            "account_rows": drive_account_rows,
            "account_emails": dict(drive_account_emails.most_common()),
            "account_permission_ids": dict(drive_account_permission_ids.most_common()),
            "account_identity_error_kinds": dict(drive_account_identity_error_kinds.most_common()),
            "health_uploaded_paths": dict(health_uploaded_paths.most_common(5)),
            "health_failed_paths": dict(health_failed_paths.most_common(5)),
            "manifest_rows": drive_manifest_rows,
            "manifest_success_true": drive_manifest_success_true,
            "manifest_success_false": drive_manifest_success_false,
            "manifest_verified_true": drive_manifest_verified_true,
            "manifest_verified_false": drive_manifest_verified_false,
            "manifest_operations": dict(drive_manifest_operations.most_common()),
            "manifest_statuses": dict(drive_manifest_statuses.most_common()),
            "manifest_kinds": dict(drive_manifest_kinds.most_common()),
            "manifest_actions": dict(drive_manifest_actions.most_common()),
            "manifest_reasons": dict(drive_manifest_reasons.most_common()),
            "manifest_error_kinds": dict(drive_manifest_error_kinds.most_common()),
            "manifest_local_size_bytes": numeric_summary(drive_manifest_local_size_bytes),
            "manifest_remote_size_bytes": numeric_summary(drive_manifest_remote_size_bytes),
            "manifest_local_bytes_by_kind": dict(drive_manifest_local_bytes_by_kind.most_common()),
            "manifest_local_bytes_by_operation": dict(drive_manifest_local_bytes_by_operation.most_common()),
            "background_status": drive_background_status,
            "recording_upload_budget_rows": recording_upload_budget_rows,
            "recording_upload_strategies": dict(recording_upload_strategies.most_common()),
            "recording_upload_budget_reasons": dict(recording_upload_budget_reasons.most_common(8)),
            "recording_upload_batch_limit": numeric_summary(recording_upload_batch_limits),
            "recording_upload_pending_at_decision": numeric_summary(recording_upload_pending_at_decision),
            "recording_upload_expected_remaining_after_batch": (
                numeric_summary(recording_upload_expected_remaining_after_batch)
            ),
            "recording_upload_last_batch_attempted": numeric_summary(recording_upload_last_batch_attempted),
            "recording_upload_last_batch_succeeded": numeric_summary(recording_upload_last_batch_succeeded),
            "recording_upload_last_batch_failed": numeric_summary(recording_upload_last_batch_failed),
            "recording_upload_last_batch_remaining": numeric_summary(recording_upload_last_batch_remaining),
            "drive_transfer_attribution_rows": drive_transfer_attribution_rows,
            "drive_transfer_session_operations": dict(drive_transfer_session_operations.most_common()),
            "drive_transfer_session_reasons": dict(drive_transfer_session_reasons.most_common(8)),
            "drive_transfer_last_directions": dict(drive_transfer_last_directions.most_common()),
            "drive_transfer_last_kinds": dict(drive_transfer_last_kinds.most_common()),
            "drive_transfer_recording_upload_rows": drive_transfer_recording_upload_rows,
            "drive_transfer_session_file_count": numeric_summary(drive_transfer_session_file_counts),
            "drive_transfer_session_success_count": numeric_summary(drive_transfer_session_success_counts),
            "drive_transfer_session_failure_count": numeric_summary(drive_transfer_session_failure_counts),
            "drive_transfer_session_verified_count": numeric_summary(drive_transfer_session_verified_counts),
            "drive_transfer_session_bytes": numeric_summary(drive_transfer_session_bytes),
            "drive_transfer_session_uploaded_bytes": numeric_summary(drive_transfer_session_uploaded_bytes),
            "drive_transfer_session_downloaded_bytes": numeric_summary(drive_transfer_session_downloaded_bytes),
            "drive_transfer_session_succeeded_bytes": numeric_summary(drive_transfer_session_succeeded_bytes),
            "drive_transfer_session_failed_bytes": numeric_summary(drive_transfer_session_failed_bytes),
            "drive_transfer_session_duration_ms": numeric_summary(drive_transfer_session_duration_ms),
            "drive_transfer_session_average_bytes_per_second": (
                numeric_summary(drive_transfer_session_average_bytes_per_second)
            ),
            "drive_transfer_session_battery_delta_percent": (
                numeric_summary(drive_transfer_session_battery_delta_percent)
            ),
            "drive_transfer_session_battery_drain_percent_per_hour": (
                numeric_summary(drive_transfer_session_battery_drain_percent_per_hour)
            ),
        },
        "agent_face_control_plane": {
            "rows": agent_face_control_plane_rows,
            "control_plane_verified_true": agent_face_control_plane_verified_true,
            "control_plane_verified_false": agent_face_control_plane_verified_false,
            "payload_fingerprint_declared_true": agent_face_payload_fingerprint_declared_true,
            "payload_fingerprint_declared_false": agent_face_payload_fingerprint_declared_false,
            "payload_fingerprint_verified_true": agent_face_payload_fingerprint_verified_true,
            "payload_fingerprint_verified_false": agent_face_payload_fingerprint_verified_false,
            "marker_payload_sha256_rows": agent_face_marker_payload_sha256_rows,
            "marker_payload_bytes_rows": agent_face_marker_payload_bytes_rows,
            "payload_schema_versions": dict(agent_face_payload_schema_versions.most_common()),
            "decision_authorities": dict(agent_face_decision_authorities.most_common()),
            "watch_roles": dict(agent_face_watch_roles.most_common()),
            "control_planes": dict(agent_face_control_planes.most_common()),
            "executor_boundaries": dict(agent_face_executor_boundaries.most_common()),
            "decision_ids": dict(agent_face_decision_ids.most_common(12)),
            "unique_decision_ids": len(agent_face_decision_ids),
            "standing_directive_rows": agent_face_standing_directive_rows,
            "standing_directive_names": dict(agent_face_standing_directive_names.most_common()),
            "standing_directive_required_signals": dict(
                agent_face_standing_directive_required_signals.most_common()
            ),
            "standing_directive_feedback_keys": dict(
                agent_face_standing_directive_feedback_keys.most_common()
            ),
        },
        "hrv": {
            "rows": hrv_rows,
            "accepted_rows": hrv_accepted_rows,
            "rejected_rows": hrv_rejected_rows,
            "latest_evidence_rows": hrv_latest_evidence_rows,
            "available_true": hrv_available_true,
            "available_false": hrv_available_false,
            "sources": dict(hrv_sources.most_common()),
            "sample_qualities": dict(hrv_sample_qualities.most_common()),
            "rejection_reasons": dict(hrv_rejection_reasons.most_common(12)),
            "rmssd_ms": numeric_summary(hrv_rmssd_values),
            "rejected_rmssd_ms": numeric_summary(hrv_rejected_rmssd_values),
            "quality": numeric_summary(hrv_quality_values),
            "rejected_quality": numeric_summary(hrv_rejected_quality_values),
            "window_ms": numeric_summary(hrv_window_values),
            "sdnn_ms": numeric_summary(hrv_sdnn_values),
            "pnn50_pct": numeric_summary(hrv_pnn50_values),
            "mean_heart_rate_bpm": numeric_summary(hrv_mean_heart_rate_values),
            "clean_rr_count": numeric_summary(hrv_clean_rr_counts),
            "raw_rr_count": numeric_summary(hrv_raw_rr_counts),
            "rejected_rr_count": numeric_summary(hrv_rejected_rr_counts),
            "low_confidence_rr_count": numeric_summary(hrv_low_confidence_rr_counts),
            "clears_accepted_rows": hrv_clear_accepted_rows,
            "clears_accepted_with_previous_rows": hrv_clear_accepted_with_previous_rows,
            "clears_accepted_without_previous_rows": hrv_clear_accepted_without_previous_rows,
            "preserved_accepted_rows": hrv_preserved_accepted_rows,
            "clear_accepted_reasons": dict(hrv_clear_accepted_reasons.most_common(12)),
            "preserved_accepted_reasons": dict(hrv_preserved_accepted_reasons.most_common(12)),
        },
        "stress": {
            "rows": stress_rows,
            "available_true": stress_available_true,
            "available_false": stress_available_false,
            "displayable_true": stress_displayable_true,
            "displayable_false": stress_displayable_false,
            "score": numeric_summary(stress_scores),
            "confidence": numeric_summary(stress_confidences),
            "model_versions": dict(stress_model_versions.most_common()),
            "primary_drivers": dict(stress_primary_drivers.most_common(12)),
            "drivers": dict(stress_drivers.most_common(18)),
            "display_blockers": dict(stress_display_blockers.most_common(12)),
            "signal_alignments": dict(stress_signal_alignments.most_common()),
            "heart_rate_score": numeric_summary(stress_hr_score_values),
            "hrv_score": numeric_summary(stress_hrv_score_values),
            "eda_score": numeric_summary(stress_eda_score_values),
            "heart_rate_weight": numeric_summary(stress_hr_weight_values),
            "hrv_weight": numeric_summary(stress_hrv_weight_values),
            "eda_weight": numeric_summary(stress_eda_weight_values),
            "hrv_quality_weight": numeric_summary(stress_hrv_quality_weight_values),
            "hrv_diagnostic_adjustment": numeric_summary(stress_hrv_diagnostic_adjustments),
            "signal_confidence_adjustment": numeric_summary(stress_signal_confidence_adjustments),
            "signal_skew_ms": numeric_summary(stress_signal_skews),
            "prior_rows": stress_prior_rows,
            "prior_blended_true": stress_prior_blended_true,
            "prior_blended_false": stress_prior_blended_false,
            "prior_requires_fresh_true": stress_prior_requires_fresh_true,
            "prior_requires_fresh_false": stress_prior_requires_fresh_false,
            "prior_contributes_true": stress_prior_contributes_true,
            "prior_contributes_false": stress_prior_contributes_false,
            "prior_score": numeric_summary(stress_prior_scores),
            "prior_weight": numeric_summary(stress_prior_weights),
            "prior_age_ms": numeric_summary(stress_prior_ages_ms),
            "prior_original_confidence": numeric_summary(stress_prior_original_confidences),
            "prior_sources": dict(stress_prior_sources.most_common()),
            "hr_only_fallback_rows": stress_hr_only_fallback_rows,
            "hrv_only_fallback_rows": stress_hrv_only_fallback_rows,
            "heart_rate_component_rows": stress_hr_component_rows,
            "hrv_component_rows": stress_hrv_component_rows,
            "hrv_scored_component_rows": stress_hrv_scored_component_rows,
            "eda_component_rows": stress_eda_component_rows,
            "compacted_rows": stress_compacted_rows,
            "compaction_versions": dict(stress_compaction_versions.most_common()),
            "omitted_sources": dict(stress_omitted_sources.most_common(12)),
            "raw_probe_reference_rows": stress_raw_probe_reference_rows,
        },
        "health_evidence_compaction": {
            "compacted_rows": health_evidence_compacted_rows,
            "event_types": dict(health_evidence_compacted_event_types.most_common()),
            "compaction_versions": dict(health_evidence_compaction_versions.most_common()),
            "omitted_sources": dict(health_evidence_omitted_sources.most_common(12)),
            "raw_probe_reference_rows": health_evidence_raw_probe_reference_rows,
            "raw_probe_reference_event_types": dict(
                health_evidence_raw_probe_reference_event_types.most_common()
            ),
        },
        "agent_face_payload_compaction": {
            "compacted_rows": agent_face_payload_compacted_rows,
            "event_types": dict(agent_face_payload_compacted_event_types.most_common()),
            "markers": dict(agent_face_payload_compaction_markers.most_common()),
            "compaction_versions": dict(agent_face_payload_compaction_versions.most_common()),
            "omitted_sources": dict(agent_face_payload_omitted_sources.most_common(12)),
        },
        "dynamic": {
            "priority_rows": priority_rows,
            "health_snapshot_rows": health_snapshot_rows,
            "health_snapshot_reasons": dict(health_snapshot_reasons.most_common()),
            "health_snapshot_startup_rows": health_snapshot_startup_rows,
            "health_snapshot_startup_runtime_rows": health_snapshot_startup_runtime_rows,
            "health_snapshot_periodic_rows": health_snapshot_periodic_rows,
            "health_snapshot_periodic_runtime_rows": health_snapshot_periodic_runtime_rows,
            "health_snapshot_periodic_samsung_stream_rows": (
                health_snapshot_periodic_samsung_stream_rows
            ),
            "health_snapshot_periodic_samsung_stream_fresh_rows": (
                health_snapshot_periodic_samsung_stream_fresh_rows
            ),
            "health_snapshot_other_rows": health_snapshot_other_rows,
            "health_snapshot_runtime_rows": health_snapshot_runtime_rows,
            "health_snapshot_drive_account_rows": health_snapshot_drive_account_rows,
            "health_snapshot_samsung_stream_rows": health_snapshot_samsung_stream_rows,
            "health_snapshot_samsung_stream_fresh_rows": health_snapshot_samsung_stream_fresh_rows,
            "dynamic_face_rows": type_counts.get("dynamic_face", 0),
            "complication_insight_rows": type_counts.get("complication_insight", 0),
        },
        "agent_executor": {
            "rows": agent_executor_rows,
            "authority_true": agent_executor_authority_true,
            "authority_false": agent_executor_authority_false,
            "boss_true": agent_executor_boss_true,
            "boss_false": agent_executor_boss_false,
            "employee_true": agent_executor_employee_true,
            "employee_false": agent_executor_employee_false,
            "relationships": dict(agent_executor_relationships.most_common()),
            "allowed_autonomy_rows": agent_executor_allowed_autonomy_rows,
            "allowed_autonomy_complete_rows": agent_executor_allowed_autonomy_complete_rows,
            "never_allowed_rows": agent_executor_never_allowed_rows,
            "never_allowed_complete_rows": agent_executor_never_allowed_complete_rows,
            "must_report_overlay_true": agent_executor_must_report_overlay_true,
            "must_report_overlay_false": agent_executor_must_report_overlay_false,
            "event_types": dict(agent_executor_event_types.most_common()),
            "schema_versions": dict(agent_executor_schema_versions.most_common()),
            "decision_authorities": dict(agent_executor_decision_authorities.most_common()),
            "executor_roles": dict(agent_executor_roles.most_common()),
            "execution_outcomes": dict(agent_executor_outcomes.most_common()),
            "mic_contract_states": dict(agent_executor_mic_states.most_common()),
            "mic_contract_actions": dict(agent_executor_mic_actions.most_common()),
            "mic_contract_capturing_true": agent_executor_mic_capturing_true,
            "mic_contract_capturing_false": agent_executor_mic_capturing_false,
            "mic_contract_blocks_true": agent_executor_mic_blocks_true,
            "mic_contract_blocks_false": agent_executor_mic_blocks_false,
            "adaptive_battery_pressures": dict(agent_executor_battery_pressures.most_common()),
            "adaptive_battery_mic_always_on_true": agent_executor_battery_mic_always_on_true,
            "adaptive_battery_mic_always_on_false": agent_executor_battery_mic_always_on_false,
            "adaptive_battery_non_mic_sensor_tracking_true": (
                agent_executor_battery_non_mic_sensor_tracking_true
            ),
            "adaptive_battery_non_mic_sensor_tracking_false": (
                agent_executor_battery_non_mic_sensor_tracking_false
            ),
            "adaptive_battery_charging_sensor_suppression_enabled_true": (
                agent_executor_battery_charging_sensor_suppression_enabled_true
            ),
            "adaptive_battery_charging_sensor_suppression_enabled_false": (
                agent_executor_battery_charging_sensor_suppression_enabled_false
            ),
            "adaptive_battery_charging_sensor_suppressed_true": (
                agent_executor_battery_charging_sensor_suppressed_true
            ),
            "adaptive_battery_charging_sensor_suppressed_false": (
                agent_executor_battery_charging_sensor_suppressed_false
            ),
            "adaptive_battery_charging_sensor_suppression_reasons": dict(
                agent_executor_battery_charging_sensor_suppression_reasons.most_common()
            ),
            "adaptive_battery_charging_policy_rows": agent_executor_charging_policy_rows,
            "adaptive_battery_charging_mic_always_on_true": (
                agent_executor_charging_mic_always_on_true
            ),
            "adaptive_battery_charging_mic_always_on_false": (
                agent_executor_charging_mic_always_on_false
            ),
            "adaptive_battery_charging_non_mic_sensor_tracking_true": (
                agent_executor_charging_non_mic_sensor_tracking_true
            ),
            "adaptive_battery_charging_non_mic_sensor_tracking_false": (
                agent_executor_charging_non_mic_sensor_tracking_false
            ),
            "adaptive_battery_charging_sensor_policy_enabled_true": (
                agent_executor_charging_sensor_suppression_enabled_true
            ),
            "adaptive_battery_charging_sensor_policy_enabled_false": (
                agent_executor_charging_sensor_suppression_enabled_false
            ),
            "adaptive_battery_charging_sensor_suppressed_true_rows": (
                agent_executor_charging_sensor_suppressed_true
            ),
            "adaptive_battery_charging_sensor_suppressed_false_rows": (
                agent_executor_charging_sensor_suppressed_false
            ),
            "adaptive_battery_charging_policy_suppression_reasons": dict(
                agent_executor_charging_sensor_suppression_reasons.most_common()
            ),
            "adaptive_battery_interval_rows": agent_executor_battery_interval_rows,
            "capability_watch_families": dict(
                agent_executor_capability_watch_families.most_common()
            ),
            "capability_microphones": dict(agent_executor_capability_microphones.most_common()),
            "capability_drive_sync": dict(agent_executor_capability_drive_sync.most_common()),
            "capability_live_heart_rate": dict(agent_executor_capability_live_hr.most_common()),
            "capability_live_hrv": dict(agent_executor_capability_live_hrv.most_common()),
            "capability_movement": dict(agent_executor_capability_movement.most_common()),
            "capability_drive_background_images": dict(
                agent_executor_capability_background_images.most_common()
            ),
            "capability_blocker_rows": agent_executor_capability_blocker_rows,
            "physiology_states": dict(agent_executor_physiology_states.most_common()),
            "physiology_primary_drivers": dict(agent_executor_physiology_drivers.most_common()),
            "physiology_confidence_positive_rows": (
                agent_executor_physiology_confidence_positive_rows
            ),
            "physiology_evidence_rows": agent_executor_physiology_evidence_rows,
            "physiology_fresh_signal_rows": agent_executor_physiology_fresh_signal_rows,
            "physiology_fresh_signal_count": numeric_summary(
                agent_executor_physiology_fresh_signal_counts
            ),
            "physiology_component_score_rows": (
                agent_executor_physiology_component_score_rows
            ),
            "physiology_heart_rate_score_rows": (
                agent_executor_physiology_heart_rate_score_rows
            ),
            "physiology_hrv_score_rows": agent_executor_physiology_hrv_score_rows,
            "physiology_stress_model_score_rows": (
                agent_executor_physiology_stress_model_score_rows
            ),
            "physiology_stress_prior_rows": (
                agent_executor_physiology_stress_prior_rows
            ),
            "physiology_stress_prior_weight_pct": numeric_summary(
                agent_executor_physiology_stress_prior_weights
            ),
            "physiology_stress_prior_age_min": numeric_summary(
                agent_executor_physiology_stress_prior_ages_min
            ),
            "physiology_heart_rate_baseline_maturity": numeric_summary(
                agent_executor_physiology_heart_rate_baseline_maturity_values
            ),
            "physiology_hrv_baseline_maturity": numeric_summary(
                agent_executor_physiology_hrv_baseline_maturity_values
            ),
            "movement_modes": dict(agent_executor_movement_modes.most_common()),
            "movement_sources": dict(agent_executor_movement_sources.most_common()),
            "movement_suppresses_true": agent_executor_movement_suppresses_true,
            "movement_suppresses_false": agent_executor_movement_suppresses_false,
            "movement_evidence_rows": agent_executor_movement_evidence_rows,
            "standing_directive_rows": agent_executor_standing_directive_rows,
            "standing_directive_names": dict(
                agent_executor_standing_directive_names.most_common()
            ),
            "standing_directive_required_signals": dict(
                agent_executor_standing_directive_required_signals.most_common()
            ),
            "standing_directive_feedback_keys": dict(
                agent_executor_standing_directive_feedback_keys.most_common()
            ),
            "health_snapshot_rows": agent_executor_health_snapshot_rows,
            "dynamic_face_rows": agent_executor_dynamic_face_rows,
            "complication_insight_rows": agent_executor_complication_rows,
            "operational_chatter_primary_rows": (
                agent_executor_operational_chatter_primary_rows
            ),
            "operational_chatter_primary_mode_rows": (
                agent_executor_operational_chatter_primary_mode_rows
            ),
            "operational_chatter_primary_text_rows": (
                agent_executor_operational_chatter_primary_text_rows
            ),
            "operational_chatter_primary_modes": dict(
                agent_executor_operational_chatter_primary_modes.most_common()
            ),
            "operational_chatter_primary_text_fields": dict(
                agent_executor_operational_chatter_primary_text_fields.most_common()
            ),
        },
        "agent_overlay_audit": {
            "rows": agent_overlay_audit_rows,
            "required_true": agent_overlay_required_true,
            "authority_true": agent_overlay_authority_true,
            "schema_versions": dict(agent_overlay_schema_versions.most_common()),
            "outcomes": dict(agent_overlay_outcomes.most_common()),
            "executor_roles": dict(agent_overlay_roles.most_common()),
            "reasons": dict(agent_overlay_reasons.most_common()),
            "local_modes": dict(agent_overlay_local_modes.most_common()),
            "agent_modes": dict(agent_overlay_agent_modes.most_common()),
            "dynamic_face_non_direct_rows": agent_overlay_dynamic_face_non_direct_rows,
        },
        "watchface_decision_trace": {
            "rows": watchface_decision_trace_rows,
            "authority_true": watchface_decision_trace_authority_true,
            "authority_false": watchface_decision_trace_authority_false,
            "feedback_rows": watchface_decision_trace_feedback_rows,
            "evidence_rows": watchface_decision_trace_evidence_rows,
            "visible_line_rows": watchface_decision_trace_visible_line_rows,
            "agent_present_rows": watchface_decision_trace_agent_present_rows,
            "local_dynamic_present_rows": watchface_decision_trace_local_dynamic_present_rows,
            "local_overlay_present_rows": watchface_decision_trace_local_overlay_present_rows,
            "payload_drive_backed_rows": watchface_decision_trace_payload_drive_backed_rows,
            "payload_expired_rows": watchface_decision_trace_payload_expired_rows,
            "battery_runtime_rows": watchface_decision_trace_battery_runtime_rows,
            "dynamic_face_rows": watchface_decision_trace_dynamic_face_rows,
            "complication_insight_rows": watchface_decision_trace_complication_rows,
            "overlay_audit_rows": watchface_decision_trace_overlay_audit_rows,
            "schema_versions": dict(watchface_decision_trace_schema_versions.most_common()),
            "surfaces": dict(watchface_decision_trace_surfaces.most_common()),
            "owners": dict(watchface_decision_trace_owners.most_common()),
            "outcomes": dict(watchface_decision_trace_outcomes.most_common()),
            "reasons": dict(watchface_decision_trace_reasons.most_common()),
            "why": dict(watchface_decision_trace_whys.most_common()),
            "decision_authorities": dict(watchface_decision_trace_authorities.most_common()),
            "executor_roles": dict(watchface_decision_trace_executor_roles.most_common()),
            "executed_modes": dict(watchface_decision_trace_executed_modes.most_common()),
        },
        "agent_update_bundle": {
            "rows": agent_update_bundle_rows,
            "authority_true": agent_update_bundle_authority_true,
            "overlay_true": agent_update_bundle_overlay_true,
            "schema_versions": dict(agent_update_bundle_schema_versions.most_common()),
            "roles": dict(agent_update_bundle_roles.most_common()),
            "targets": dict(agent_update_bundle_targets.most_common()),
            "execution_outcomes": dict(agent_update_bundle_outcomes.most_common()),
            "executor_roles": dict(agent_update_bundle_executor_roles.most_common()),
            "standing_directive_rows": agent_update_bundle_standing_directive_rows,
            "standing_directive_names": dict(
                agent_update_bundle_standing_directive_names.most_common()
            ),
            "standing_directive_required_signals": dict(
                agent_update_bundle_standing_directive_required_signals.most_common()
            ),
            "standing_directive_feedback_keys": dict(
                agent_update_bundle_standing_directive_feedback_keys.most_common()
            ),
        },
        "runtime_recovery": {
            "rows": health_runtime_recovery_rows,
            "reasons": dict(health_runtime_recovery_reasons.most_common()),
            "stale_ms": numeric_summary(health_runtime_recovery_stale_values),
        },
        "runtime_gaps": runtime_gap_summary,
        "priority_feedback": {
            "rows": priority_feedback_rows,
            "events": priority_feedback_events,
            "events_with_decision_signature": priority_feedback_events_with_signature,
            "events_with_decision_signature_version": (
                priority_feedback_events_with_signature_version
            ),
            "events_with_embedded_decision_signature": (
                priority_feedback_events_with_embedded_signature
            ),
            "events_with_embedded_decision_signature_version": (
                priority_feedback_events_with_embedded_signature_version
            ),
            "events_with_priority_freshness": priority_feedback_events_with_freshness,
            "events_with_requested_freshness": (
                priority_feedback_events_with_requested_freshness
            ),
            "events_with_priority_decay": priority_feedback_events_with_decay,
            "selected_events": priority_feedback_selected,
            "candidate_events": priority_feedback_candidate,
            "competing_protected_events": priority_feedback_competing_protected,
            "competing_unprotected_events": priority_feedback_competing_unprotected,
            "keys": len(priority_feedback_keys),
            "generated_keys": priority_feedback_generated_keys,
            "companion_keys": priority_feedback_companion_keys,
            "feedback_key_sources": dict(priority_feedback_key_sources.most_common()),
            "feedback_key_summary_count": len(priority_feedback_key_summary_items),
            "top_feedback_keys": [
                {"feedback_key": key, "count": value}
                for key, value in priority_feedback_keys.most_common(12)
            ],
            "feedback_key_summaries": priority_feedback_key_summary_items,
            "outcomes": dict(priority_feedback_outcomes.most_common()),
            "targets": dict(priority_feedback_targets.most_common()),
            "target_outcomes": dict(priority_feedback_target_outcomes.most_common()),
            "reasons": dict(priority_feedback_reasons.most_common(12)),
            "competing_modes": dict(priority_feedback_competing_modes.most_common()),
            "competing_priority_sources": dict(
                priority_feedback_competing_priority_sources.most_common()
            ),
            "event_patterns": dict(priority_feedback_event_patterns.most_common()),
            "keyed_event_patterns": dict(
                priority_feedback_keyed_event_patterns.most_common()
            ),
            "schema_versions": dict(priority_feedback_schema_versions.most_common()),
            "decision_signature_versions": dict(
                priority_feedback_decision_signature_versions.most_common()
            ),
            "embedded_decision_signature_versions": dict(
                priority_feedback_embedded_decision_signature_versions.most_common()
            ),
            "priority_margin": priority_feedback_margin_summary,
            "priority_fresh_for_ms": priority_feedback_freshness_summary,
            "priority_requested_fresh_for_ms": priority_feedback_requested_freshness_summary,
            "priority_decay_per_hour": priority_feedback_decay_summary,
            "priority_requested_decay_per_hour": priority_feedback_requested_decay_summary,
            "recent_events": priority_feedback_samples[-12:],
        },
        "samsung": {
            "rows": samsung_rows,
            "sdk_audited_rows": samsung_sdk_audited_rows,
            "sdk_available_rows": samsung_sdk_available_rows,
            "sdk_unavailable_rows": samsung_sdk_unavailable_rows,
            "platform_connected_rows": samsung_platform_connected_rows,
            "platform_disconnected_rows": samsung_platform_disconnected_rows,
            "ibi_supported_rows": samsung_ibi_supported_rows,
            "ibi_unsupported_rows": samsung_ibi_unsupported_rows,
            "heart_rate_tracker_started_rows": samsung_hr_tracker_started_rows,
            "heart_rate_tracker_stopped_rows": samsung_hr_tracker_stopped_rows,
            "heart_rate_tracker_disabled_by_policy_rows": (
                samsung_hr_tracker_disabled_by_policy_rows
            ),
            "ibi_ready": samsung_ibi_ready,
            "heart_rate_tracker_started": samsung_hr_tracker_started_rows > 0,
            "tracker_types": dict(samsung_tracker_types.most_common()),
            "started_tracker_types": dict(samsung_started_tracker_types.most_common()),
            "tracker_start_errors": dict(samsung_tracker_start_errors.most_common(12)),
            "connection_errors": dict(samsung_connection_errors.most_common()),
            "missing_core_permissions": dict(samsung_missing_core_permissions.most_common()),
            "missing_advanced_permissions": dict(
                samsung_missing_advanced_permissions.most_common()
            ),
            "heart_rate_continuous_rows": samsung_hr_continuous_rows,
            "heart_rate_continuous_ibi_packet_rows": samsung_hr_continuous_ibi_packet_rows,
            "heart_rate_continuous_capture_reasons": dict(
                samsung_hr_continuous_capture_reasons.most_common()
            ),
            "heart_rate_continuous_status_labels": dict(
                samsung_hr_continuous_status_labels.most_common()
            ),
            "heart_rate_continuous_heart_rate_bpm": numeric_summary(
                samsung_hr_continuous_heart_rates
            ),
            "heart_rate_continuous_ibi_count": numeric_summary(
                samsung_hr_continuous_ibi_counts
            ),
            "heart_rate_continuous_clean_ibi_count": numeric_summary(
                samsung_hr_continuous_clean_ibi_counts
            ),
            "heart_rate_continuous_low_confidence_ibi_count": numeric_summary(
                samsung_hr_continuous_low_confidence_ibi_counts
            ),
            "heart_rate_continuous_non_positive_ibi_count": numeric_summary(
                samsung_hr_continuous_non_positive_ibi_counts
            ),
            "heart_rate_continuous_short_clean_hrv_candidate_rows": (
                samsung_hr_continuous_short_clean_candidate_rows
            ),
            "heart_rate_continuous_short_clean_hrv_candidate_clean_rr_count": numeric_summary(
                samsung_hr_continuous_short_clean_candidate_counts
            ),
            "heart_rate_continuous_short_clean_hrv_candidate_window_ms": numeric_summary(
                samsung_hr_continuous_short_clean_candidate_windows
            ),
            "heart_rate_continuous_short_clean_hrv_candidate_rmssd_ms": numeric_summary(
                samsung_hr_continuous_short_clean_candidate_rmssd
            ),
            "heart_rate_continuous_samples_seen": numeric_summary(
                samsung_hr_continuous_samples_seen_values
            ),
            "heart_rate_continuous_ibi_samples_seen": numeric_summary(
                samsung_hr_continuous_ibi_samples_seen_values
            ),
            "heart_rate_continuous_status_mismatch_rows": (
                samsung_hr_continuous_status_mismatch_rows
            ),
            "heart_rate_continuous_timestamp_modes": dict(
                samsung_hr_continuous_timestamp_modes.most_common()
            ),
            "heart_rate_continuous_raw_timestamp": numeric_summary(
                samsung_hr_continuous_raw_timestamps
            ),
            "eda_timestamp_modes": dict(samsung_eda_timestamp_modes.most_common()),
            "eda_raw_timestamp": numeric_summary(samsung_eda_raw_timestamps),
            "eda_rejected_timestamp_modes": dict(
                samsung_eda_rejected_timestamp_modes.most_common()
            ),
            "eda_rejected_raw_timestamp": numeric_summary(samsung_eda_rejected_raw_timestamps),
            "raw_sensor_probe_rows": samsung_raw_sensor_probe_rows,
            "raw_sensor_probe_sample_rows": samsung_raw_sensor_probe_sample_rows,
            "raw_sensor_probe_registered_rows": samsung_raw_sensor_probe_registered_rows,
            "raw_sensor_probe_blocked_rows": samsung_raw_sensor_probe_blocked_rows,
            "raw_sensor_probe_value_rows": samsung_raw_sensor_probe_value_rows,
            "raw_sensor_probe_sensors": dict(samsung_raw_sensor_probe_sensors.most_common(12)),
            "raw_sensor_probe_string_types": dict(
                samsung_raw_sensor_probe_string_types.most_common(12)
            ),
            "raw_sensor_probe_required_permissions": dict(
                samsung_raw_sensor_probe_required_permissions.most_common(12)
            ),
            "raw_sensor_probe_registration_blockers": dict(
                samsung_raw_sensor_probe_registration_blockers.most_common(12)
            ),
            "raw_sensor_probe_errors": dict(samsung_raw_sensor_probe_errors.most_common(12)),
            "raw_sensor_probe_decoded_kinds": dict(
                samsung_raw_sensor_probe_decoded_kinds.most_common(12)
            ),
            "raw_sensor_probe_value_sensors": dict(
                samsung_raw_sensor_probe_value_sensors.most_common(12)
            ),
            "raw_sensor_probe_value_count": numeric_summary(
                samsung_raw_sensor_probe_value_counts
            ),
            "raw_sensor_probe_packed24_nonzero_count": numeric_summary(
                samsung_raw_sensor_probe_packed24_nonzero_counts
            ),
            "raw_sensor_probe_reference_rows": samsung_raw_sensor_probe_reference_rows,
            "raw_sensor_probe_reference_event_types": dict(
                samsung_raw_sensor_probe_reference_event_types.most_common()
            ),
            "raw_sensor_probe_reference_value_sensors": dict(
                samsung_raw_sensor_probe_reference_value_sensors.most_common(12)
            ),
        },
        "audio": {
            "latest_chunk_duration_ms": latest_chunk_duration_ms,
            "expected_chunk_duration_ms": EXPECTED_CHUNK_DURATION_MS,
            "chunk_duration_counts": dict(chunk_durations.most_common()),
            "latest_audio_read_buffer_ms": latest_audio_read_buffer_ms,
            "expected_audio_read_buffer_ms": EXPECTED_AUDIO_READ_BUFFER_MS,
            "audio_read_buffer_counts": dict(audio_read_buffers.most_common()),
            "latest_sample_rate_hz": latest_sample_rate_hz,
            "expected_sample_rate_hz": EXPECTED_SAMPLE_RATE_HZ,
            "sample_rate_counts": dict(sample_rates.most_common()),
            "latest_aac_bit_rate_bps": latest_aac_bit_rate_bps,
            "expected_aac_bit_rate_bps": EXPECTED_AAC_BIT_RATE_BPS,
            "aac_bit_rate_counts": dict(aac_bit_rates.most_common()),
        },
        "battery_profile": {
            "latest": battery_profile_latest,
            "expected": {
                key: expected
                for _, key, expected, _ in EXPECTED_BATTERY_PROFILE_FIELDS
            },
            "counts": {
                key: dict(counter.most_common())
                for key, counter in battery_profile_counts.items()
                if counter
            },
        },
    }
    summary["movement"].update(movement_false_positive_summary(summary))
    summary["field_proof"] = field_proof_summary(summary)
    summary["readiness"] = readiness_assessment(summary)
    return summary


def failures(summary: dict[str, Any], args: argparse.Namespace) -> list[str]:
    result: list[str] = []
    dynamic = summary["dynamic"]
    if args.require_diagnostic_completeness:
        diagnostics = summary.get("diagnostic_segments", {})
        if not diagnostics.get("complete"):
            result.append(
                "diagnostic segment history is incomplete: "
                f"segments={diagnostics.get('unique_segments', 0)}, "
                f"parse_errors={len(diagnostics.get('parse_errors', []))}, "
                f"sequence_gaps={len(diagnostics.get('missing_sequences', []))}, "
                f"chain_breaks={len(diagnostics.get('chain_breaks', []))}, "
                f"open_segments={len(diagnostics.get('open_segments', []))}, "
                f"dropped_writes={diagnostics.get('dropped_writes', 0)}"
            )
    if args.require_valid_jsonl and summary.get("parse_error_count", 0) > 0:
        result.append(f"JSONL parse errors present: {summary['parse_error_count']}")
    if args.require_mic and not summary["mic"]["healthy"]:
        mic = summary["mic"]
        if mic["rows"] == 0:
            result.append("mic evidence is missing")
        elif (
            mic["recording_false"] > 0
            or mic["audio_record_false"] > 0
            or mic["mic_hardware_false"] > 0
            or mic["mic_silenced_true"] > 0
        ):
            result.append("mic evidence contains inactive or system-silenced rows")
        else:
            result.append(
                "mic evidence gap exceeds always-on limit: "
                f"{mic['max_continuity_gap_ms']}ms > {mic['max_allowed_evidence_gap_ms']}ms"
            )
    if args.require_16h and not summary["battery"]["meets_16h_target"]:
        result.append("battery drain does not meet 16h target")
    if args.min_hours is not None:
        duration = summary.get("duration_hours")
        if duration is None or duration < args.min_hours:
            result.append(f"duration below required soak window: {duration}h < {args.min_hours}h")
    if args.max_health_events_per_hour is not None:
        rate = summary.get("event_rate_per_hour_exact")
        if rate is None or rate > args.max_health_events_per_hour:
            result.append(
                "health JSONL churn above limit: "
                f"{number_for_message(rate)} events/h > {args.max_health_events_per_hour} events/h"
            )
    for event_type, limit in args.max_event_type_rate:
        rate = summary.get("event_rates_per_hour", {}).get(event_type, 0.0)
        if rate is None or rate > limit:
            result.append(
                "event type churn above limit: "
                f"{event_type} {number_for_message(rate)} events/h > {limit} events/h"
            )
    if args.require_battery_rows and summary["battery"]["rows"] == 0:
        result.append("battery rows are missing")
    if args.require_health_snapshots:
        if dynamic["health_snapshot_rows"] == 0:
            result.append("health snapshot rows are missing")
        elif dynamic["health_snapshot_periodic_rows"] == 0:
            result.append("periodic health snapshot rows are missing")
    if (
        args.require_recording_started_health_snapshot
        and dynamic["health_snapshot_startup_rows"] == 0
    ):
        result.append("recording-started health snapshot is missing")
    if (
        args.require_health_snapshot_runtime_evidence
        and dynamic["health_snapshot_runtime_rows"] < dynamic["health_snapshot_rows"]
    ):
        result.append(
            "health snapshot runtime evidence incomplete: "
            f"{dynamic['health_snapshot_runtime_rows']}/"
            f"{dynamic['health_snapshot_rows']}"
        )
    if (
        args.require_recording_started_health_snapshot
        and dynamic["health_snapshot_startup_runtime_rows"]
        < dynamic["health_snapshot_startup_rows"]
    ):
        result.append(
            "recording-started health snapshot runtime evidence incomplete: "
            f"{dynamic['health_snapshot_startup_runtime_rows']}/"
            f"{dynamic['health_snapshot_startup_rows']}"
        )
    samsung_stream_target_rows = dynamic["health_snapshot_periodic_rows"]
    if samsung_stream_target_rows == 0:
        samsung_stream_target_rows = dynamic["health_snapshot_rows"]
    if (
        args.require_health_snapshot_samsung_stream_evidence
        and dynamic["health_snapshot_periodic_samsung_stream_rows"]
        < samsung_stream_target_rows
    ):
        result.append(
            "periodic health snapshot Samsung stream evidence incomplete: "
            f"{dynamic['health_snapshot_periodic_samsung_stream_rows']}/"
            f"{samsung_stream_target_rows}"
        )
    if (
        args.require_health_snapshot_samsung_stream_evidence
        and dynamic["health_snapshot_periodic_samsung_stream_fresh_rows"]
        < samsung_stream_target_rows
    ):
        result.append(
            "periodic health snapshot Samsung stream freshness incomplete: "
            f"{dynamic['health_snapshot_periodic_samsung_stream_fresh_rows']}/"
            f"{samsung_stream_target_rows}"
        )
    if args.require_drive_account_evidence and summary["drive"]["account_rows"] == 0:
        result.append("Drive account identity evidence is missing")
    if args.require_drive_manifest_evidence:
        if summary["drive"]["manifest_rows"] == 0:
            result.append("Drive manifest evidence is missing")
        elif summary["drive"]["manifest_verified_true"] == 0:
            result.append("Drive manifest verified operation evidence is missing")
    if args.require_drive_manifest_clean:
        if summary["drive"]["manifest_success_false"] > 0:
            result.append(
                "Drive manifest contains failed operations: "
                f"{summary['drive']['manifest_success_false']}"
            )
        if summary["drive"]["manifest_verified_false"] > 0:
            result.append(
                "Drive manifest contains unverified operations: "
                f"{summary['drive']['manifest_verified_false']}"
            )
    executor = summary["agent_executor"]
    if args.require_agent_executor_evidence:
        if executor["rows"] == 0:
            result.append("Agent executor evidence is missing")
        elif executor["authority_true"] == 0:
            result.append("Agent executor authority evidence is missing")
        elif (
            executor["boss_false"] > 0
            or executor["employee_false"] > 0
            or executor["must_report_overlay_false"] > 0
        ):
            result.append("Agent boss/watch employee contract contains false evidence")
        elif (
            executor["boss_true"] == 0
            or executor["employee_true"] == 0
            or "boss_employee" not in executor["relationships"]
        ):
            result.append("Agent boss/watch employee contract evidence is missing")
        elif executor["allowed_autonomy_complete_rows"] == 0:
            result.append("watch executor allowed-autonomy contract is incomplete")
        elif executor["never_allowed_complete_rows"] == 0:
            result.append("watch executor never-allowed contract is incomplete")
        elif executor["must_report_overlay_true"] == 0:
            result.append("watch executor overlay-reporting contract evidence is missing")
        if executor["operational_chatter_primary_rows"] > 0:
            result.append(
                "watchface showed operational chatter as primary content: "
                f"{executor['operational_chatter_primary_rows']}"
            )
    if (
        args.require_agent_executor_health_snapshot
        and executor["health_snapshot_rows"] == 0
    ):
        result.append("Agent executor health_snapshot evidence is missing")
    if (
        args.require_agent_executor_dynamic_face
        and executor["dynamic_face_rows"] == 0
    ):
        result.append("Agent executor dynamic_face evidence is missing")
    if (
        args.require_agent_executor_complication
        and executor["complication_insight_rows"] == 0
    ):
        result.append("Agent executor complication_insight evidence is missing")
    if args.require_mic_contract_executor_evidence:
        if not executor["mic_contract_states"]:
            result.append("mic contract executor evidence is missing")
        if executor["mic_contract_capturing_true"] == 0:
            result.append("mic contract never proves active capture")
    if args.require_adaptive_battery_executor_evidence:
        if not executor["adaptive_battery_pressures"]:
            result.append("adaptive battery executor evidence is missing")
        if executor["adaptive_battery_mic_always_on_true"] == 0:
            result.append("adaptive battery evidence never preserves always-on mic")
        if executor["adaptive_battery_mic_always_on_false"] > 0:
            result.append("adaptive battery evidence disables mic")
        if executor["adaptive_battery_interval_rows"] == 0:
            result.append("adaptive battery cadence interval evidence is missing")
        charging_rows = finite_int(
            executor["adaptive_battery_pressures"].get("Charging")
        ) or 0
        charging_policy_rows = finite_int(
            executor.get("adaptive_battery_charging_policy_rows")
        ) or 0
        charging_clean_rows = min(
            finite_int(
                executor.get("adaptive_battery_charging_sensor_policy_enabled_true")
            ) or 0,
            finite_int(
                executor.get("adaptive_battery_charging_sensor_suppressed_true_rows")
            ) or 0,
            finite_int(
                executor.get("adaptive_battery_charging_non_mic_sensor_tracking_false")
            ) or 0,
            finite_int(
                executor.get("adaptive_battery_charging_mic_always_on_true")
            ) or 0,
        )
        charging_bad_rows = max(
            finite_int(
                executor.get("adaptive_battery_charging_sensor_policy_enabled_false")
            ) or 0,
            finite_int(
                executor.get("adaptive_battery_charging_sensor_suppressed_false_rows")
            ) or 0,
            finite_int(
                executor.get("adaptive_battery_charging_non_mic_sensor_tracking_true")
            ) or 0,
            finite_int(
                executor.get("adaptive_battery_charging_mic_always_on_false")
            ) or 0,
        )
        if charging_rows > 0 and (
            charging_policy_rows == 0
            or charging_clean_rows < charging_policy_rows
            or charging_bad_rows > 0
        ):
            result.append(
                "adaptive battery charging rows are not all mic-only"
            )
    if args.require_capability_profile_executor_evidence:
        capability_keys = (
            "capability_watch_families",
            "capability_microphones",
            "capability_drive_sync",
            "capability_live_heart_rate",
            "capability_live_hrv",
            "capability_movement",
            "capability_drive_background_images",
        )
        missing = [key for key in capability_keys if not executor[key]]
        if missing:
            result.append(
                "capability profile executor evidence is incomplete: "
                + ",".join(missing)
            )
    if args.require_physiology_executor_evidence:
        if not executor["physiology_states"]:
            result.append("personal physiology executor evidence is missing")
        if executor["physiology_confidence_positive_rows"] == 0:
            result.append("personal physiology confidence evidence is missing")
        if executor["physiology_evidence_rows"] == 0:
            result.append("personal physiology evidence list is missing")
        if executor["physiology_fresh_signal_rows"] == 0:
            result.append("personal physiology fresh signal evidence is missing")
        if executor["physiology_component_score_rows"] == 0:
            result.append("personal physiology component score evidence is missing")
        if (
            executor["physiology_heart_rate_baseline_maturity"]["count"] == 0
            or executor["physiology_hrv_baseline_maturity"]["count"] == 0
        ):
            result.append("personal physiology baseline maturity evidence is missing")
    if args.require_movement_mode_executor_evidence:
        if not executor["movement_modes"]:
            result.append("movement mode executor evidence is missing")
        if not executor["movement_sources"]:
            result.append("movement mode source evidence is missing")
    overlay_audit = summary["agent_overlay_audit"]
    if args.require_agent_overlay_audit:
        if (
            overlay_audit["dynamic_face_non_direct_rows"] > 0
            and overlay_audit["rows"] == 0
        ):
            result.append("Agent overlay audit evidence is missing for non-direct watch execution")
        if overlay_audit["rows"] > 0 and overlay_audit["authority_true"] == 0:
            result.append("Agent overlay audit authority evidence is missing")
    update_bundle = summary["agent_update_bundle"]
    if args.require_agent_update_bundle:
        duration_hours = summary.get("duration_hours")
        target_rows = 1
        if isinstance(duration_hours, (int, float)) and duration_hours > 0:
            target_rows = max(1, int(duration_hours / 0.5) - 1)
        if update_bundle["rows"] < target_rows:
            result.append(
                "Agent update bundle cadence incomplete: "
                f"{update_bundle['rows']}/{target_rows}"
            )
        if update_bundle["rows"] > 0 and update_bundle["authority_true"] == 0:
            result.append("Agent update bundle authority evidence is missing")
        if update_bundle["rows"] > 0 and update_bundle["standing_directive_rows"] == 0:
            result.append("Agent update bundle standing directive evidence is missing")
        if update_bundle["rows"] > 0 and not update_bundle["standing_directive_required_signals"]:
            result.append(
                "Agent update bundle standing directive required signals are missing"
            )
        if update_bundle["rows"] > 0 and not update_bundle["standing_directive_feedback_keys"]:
            result.append("Agent update bundle standing directive feedback keys are missing")
    if args.require_movement_evidence and summary["movement"]["rows"] == 0:
        result.append("movement evidence is missing")
    if (
        args.require_movement_rate_evidence
        and summary["movement"]["steps_per_min"]["count"] == 0
        and summary["movement"]["distance_m_per_min"]["count"] == 0
        and summary["movement"]["calories_per_min"]["count"] == 0
    ):
        result.append("movement rate evidence is missing")
    if (
        args.require_cycling_evidence
        and summary["movement"]["explicit_biking_rows"] == 0
        and summary["movement"]["inferred_cycling_candidate_rows"] == 0
        and summary["movement"]["cycling_inferred_evidence_rows"] == 0
        and summary["movement"]["biking_face_rows"] == 0
    ):
        result.append("cycling evidence is missing")
    if args.require_hrv_evidence and summary["hrv"]["rows"] == 0:
        result.append("HRV evidence is missing")
    if args.require_accepted_hrv and summary["hrv"]["accepted_rows"] == 0:
        result.append("accepted HRV RMSSD evidence is missing")
    if (
        args.require_samsung_ibi_packets
        and summary["samsung"]["heart_rate_continuous_ibi_packet_rows"] == 0
    ):
        result.append("Samsung HEART_RATE_CONTINUOUS IBI packets are missing")
    if args.require_stress_model_evidence:
        stress = summary["stress"]
        if stress["rows"] == 0:
            result.append("stress evidence is missing")
        elif (
            not stress["model_versions"]
            and stress["heart_rate_score"]["count"] == 0
            and stress["hrv_score"]["count"] == 0
            and stress["eda_score"]["count"] == 0
        ):
            result.append("stress model audit evidence is missing")
    if args.require_stress_hrv_evidence and summary["stress"]["hrv_scored_component_rows"] == 0:
        result.append("scored stress HRV component evidence is missing")
    if args.require_stress_eda_evidence and summary["stress"]["eda_component_rows"] == 0:
        result.append("stress EDA component evidence is missing")
    if args.require_priority_feedback and summary["priority_feedback"]["events"] == 0:
        result.append("priority feedback events are missing")
    if (
        args.require_priority_feedback_protected_competitor
        and summary["priority_feedback"]["competing_protected_events"] == 0
    ):
        result.append("priority feedback protected competitor is missing")
    if (
        args.require_priority_feedback_unprotected_competitor
        and summary["priority_feedback"]["competing_unprotected_events"] == 0
    ):
        result.append("priority feedback unprotected competitor is missing")
    if args.require_priority_feedback_signatures:
        feedback = summary["priority_feedback"]
        events = feedback["events"]
        signed_events = feedback["events_with_decision_signature"]
        if events == 0:
            if not args.require_priority_feedback:
                result.append("priority feedback events are missing")
        elif signed_events < events:
            result.append(
                "priority feedback events missing decision signatures: "
                f"{signed_events}/{events}"
            )
    if args.require_priority_feedback_embedded_signatures:
        feedback = summary["priority_feedback"]
        events = feedback["events"]
        signed_events = feedback["events_with_embedded_decision_signature"]
        if events == 0:
            if not args.require_priority_feedback:
                result.append("priority feedback events are missing")
        elif signed_events < events:
            result.append(
                "priority feedback events missing embedded decision signatures: "
                f"{signed_events}/{events}"
            )
    if args.require_priority_feedback_freshness:
        feedback = summary["priority_feedback"]
        events = feedback["events"]
        freshness_events = feedback["events_with_priority_freshness"]
        if events == 0:
            if not args.require_priority_feedback:
                result.append("priority feedback events are missing")
        elif freshness_events < events:
            result.append(
                "priority feedback events missing effective freshness windows: "
                f"{freshness_events}/{events}"
            )
    if (
        args.require_priority_feedback_requested_freshness
        and summary["priority_feedback"]["events_with_requested_freshness"] == 0
    ):
        result.append("priority feedback requested freshness evidence is missing")
    if args.require_priority_feedback_decay:
        feedback = summary["priority_feedback"]
        events = feedback["events"]
        decay_events = feedback["events_with_priority_decay"]
        if events == 0:
            if not args.require_priority_feedback:
                result.append("priority feedback events are missing")
        elif decay_events < events:
            result.append(
                "priority feedback events missing effective decay rates: "
                f"{decay_events}/{events}"
            )
    if args.min_priority_feedback_keys is not None:
        keys = summary["priority_feedback"]["keys"]
        if keys < args.min_priority_feedback_keys:
            result.append(
                "priority feedback keys below required: "
                f"{keys} < {args.min_priority_feedback_keys}"
            )
    feedback_key_names = {
        item.get("feedback_key")
        for item in summary["priority_feedback"].get("feedback_key_summaries", [])
        if isinstance(item, dict)
    }
    for feedback_key in args.require_priority_feedback_key:
        if feedback_key not in feedback_key_names:
            result.append(f"priority feedback key missing: {feedback_key}")
    if args.require_priority_feedback_schema_version is not None:
        version = str(args.require_priority_feedback_schema_version)
        schema_versions = summary["priority_feedback"]["schema_versions"]
        if schema_versions.get(version, 0) == 0:
            result.append(f"priority feedback schema version missing: {version}")
    if args.require_priority_feedback_decision_signature_version is not None:
        feedback = summary["priority_feedback"]
        events = feedback["events"]
        version = str(args.require_priority_feedback_decision_signature_version)
        matching = feedback["decision_signature_versions"].get(version, 0)
        if events == 0:
            if not args.require_priority_feedback:
                result.append("priority feedback events are missing")
        elif matching < events:
            result.append(
                "priority feedback events missing decision signature version "
                f"{version}: {matching}/{events}"
            )
    if args.require_priority_feedback_embedded_decision_signature_version is not None:
        feedback = summary["priority_feedback"]
        events = feedback["events"]
        version = str(args.require_priority_feedback_embedded_decision_signature_version)
        matching = feedback["embedded_decision_signature_versions"].get(version, 0)
        if events == 0:
            if not args.require_priority_feedback:
                result.append("priority feedback events are missing")
        elif matching < events:
            result.append(
                "priority feedback events missing embedded decision signature version "
                f"{version}: {matching}/{events}"
            )
    for target in args.require_priority_feedback_target:
        if summary["priority_feedback"]["targets"].get(target, 0) == 0:
            result.append(f"priority feedback target missing: {target}")
    for outcome in args.require_priority_feedback_outcome:
        if summary["priority_feedback"]["outcomes"].get(outcome, 0) == 0:
            result.append(f"priority feedback outcome missing: {outcome}")
    for target_outcome in args.require_priority_feedback_target_outcome:
        if ":" not in target_outcome:
            result.append(f"priority feedback target/outcome requirement invalid: {target_outcome}")
            continue
        target, outcome = (part.strip() for part in target_outcome.split(":", 1))
        if not target or not outcome:
            result.append(f"priority feedback target/outcome requirement invalid: {target_outcome}")
            continue
        key = f"{target}:{outcome}"
        if summary["priority_feedback"]["target_outcomes"].get(key, 0) == 0:
            result.append(f"priority feedback target/outcome missing: {key}")
    for event_pattern in args.require_priority_feedback_event:
        parts = event_pattern.split(":")
        counter_key = "keyed_event_patterns" if len(parts) == 6 else "event_patterns"
        if summary["priority_feedback"][counter_key].get(event_pattern, 0) == 0:
            result.append(f"priority feedback event missing: {event_pattern}")
    for source in args.require_priority_feedback_competitor_source:
        if summary["priority_feedback"]["competing_priority_sources"].get(source, 0) == 0:
            result.append(f"priority feedback competitor source missing: {source}")
    if args.require_samsung_sdk_audit and summary["samsung"]["sdk_audited_rows"] == 0:
        result.append("Samsung SDK audit rows are missing")
    if args.require_samsung_sdk_available and summary["samsung"]["sdk_available_rows"] == 0:
        result.append("Samsung SDK availability was not observed")
    if (
        args.require_samsung_platform_connected
        and summary["samsung"]["platform_connected_rows"] == 0
    ):
        result.append("Samsung Health Platform connection was not observed")
    if args.require_samsung_ibi_ready and not summary["samsung"]["ibi_ready"]:
        result.append(
            "Samsung IBI readiness missing: need IBI support plus "
            "HEART_RATE_CONTINUOUS tracker started"
        )
    if (
        args.require_samsung_heart_rate_tracker_started
        and summary["samsung"]["heart_rate_tracker_started_rows"] == 0
    ):
        result.append("Samsung HEART_RATE_CONTINUOUS tracker start was not observed")
    if args.require_current_battery_profile:
        audio = summary["audio"]
        checks = (
            ("chunk duration", "latest_chunk_duration_ms", "expected_chunk_duration_ms", True),
            ("audio read buffer", "latest_audio_read_buffer_ms", "expected_audio_read_buffer_ms", True),
            ("sample rate", "latest_sample_rate_hz", "expected_sample_rate_hz", False),
            ("AAC bitrate", "latest_aac_bit_rate_bps", "expected_aac_bit_rate_bps", False),
        )
        for label, current_key, expected_key, required in checks:
            current = audio.get(current_key)
            expected = audio.get(expected_key)
            if current is None:
                if required:
                    result.append(f"current battery profile evidence missing {label}")
            elif current != expected:
                result.append(
                    f"current battery profile mismatch: {label} {current} != {expected}"
                )
        latest_profile = summary["battery_profile"]["latest"]
        for label, key, expected, required in EXPECTED_BATTERY_PROFILE_FIELDS:
            current = latest_profile.get(key)
            if current is None:
                if required:
                    result.append(f"current battery profile evidence missing {label}")
            elif not battery_profile_values_match(current, expected):
                result.append(
                    "current battery profile mismatch: "
                    f"{label} {battery_profile_message_value(current)} != "
                    f"{battery_profile_message_value(expected)}"
                )
    if args.require_field_proof:
        result.extend(field_proof_failure_messages(summary))
    return result


def print_text(summary: dict[str, Any], result_failures: list[str]) -> None:
    battery = summary["battery"]
    mic = summary["mic"]
    runtime_gaps = summary.get("runtime_gaps", {})
    movement = summary["movement"]
    hrv = summary["hrv"]
    stress = summary["stress"]
    audio = summary["audio"]
    drive = summary["drive"]
    drive_root = summary.get("drive_root") if isinstance(summary.get("drive_root"), dict) else {}
    package_versions = summary.get("package_versions")
    if not isinstance(package_versions, dict):
        package_versions = {}
    feedback = summary["priority_feedback"]
    samsung = summary["samsung"]
    readiness = summary["readiness"]
    print("ClawHark war-log analysis")
    print(f"root: {summary['root']}")
    print(
        "jsonl: "
        f"{summary['jsonl_files']} files, {summary['events']} events, "
        f"{summary['bytes']} bytes, duration={summary['duration_hours']}h"
    )
    diagnostics = summary.get("diagnostic_segments", {})
    print(
        "diagnostics: "
        f"segments={diagnostics.get('unique_segments', 0)}, "
        f"duplicates={diagnostics.get('duplicate_segment_files', 0)}, "
        f"sessions={diagnostics.get('sessions', 0)}, "
        f"sequence_gaps={len(diagnostics.get('missing_sequences', []))}, "
        f"chain_breaks={len(diagnostics.get('chain_breaks', []))}, "
        f"evictions={len(diagnostics.get('evicted_intervals', []))}, "
        f"upload_acks={diagnostics.get('upload_acknowledgements', 0)}, "
        f"complete={diagnostics.get('complete', False)}"
    )
    print(
        "battery: "
        f"{battery['first_level']}% -> {battery['last_level']}%, "
        f"observed={battery['observed_drain_percent_per_hour']}%/h, "
        f"latest_avg={battery['latest_average_drain_percent_per_hour']}%/h, "
        f"projected={battery['projected_runtime_hours']}h, "
        f"target<={battery['target_max_drain_percent_per_hour']:.2f}%/h, "
        f"attribution_rows={battery['attribution_rows']}"
    )
    print(
        "mic: "
        f"rows={mic['rows']}, recording_false={mic['recording_false']}, "
        f"heartbeats={mic['heartbeat_rows']}, "
        f"audio_record_false={mic['audio_record_false']}, "
        f"mic_hardware_false={mic['mic_hardware_false']}, "
        f"silenced={mic['mic_silenced_true']}, "
        f"max_gap_ms={mic['max_continuity_gap_ms']}, "
        f"healthy={mic['healthy']}"
    )
    print(
        "runtime_gaps: "
        f"diagnostics={runtime_gaps.get('diagnostic_rows', 0)}, "
        f"diagnostic_reasons={runtime_gaps.get('diagnostic_reasons', {})}, "
        f"global_max_ms={runtime_gaps.get('global', {}).get('max_gap_ms')}, "
        f"mic_max_ms={runtime_gaps.get('mic', {}).get('max_gap_ms')}, "
        f"movement_max_ms={runtime_gaps.get('movement', {}).get('max_gap_ms')}, "
        "event_type_max="
        + ", ".join(
            f"{item.get('type')}:{item.get('max_gap_ms')}"
            for item in runtime_gaps.get("event_types", [])[:5]
        )
    )
    print(
        "movement: "
        f"rows={movement['rows']}, active_true={movement['active_true']}, "
        f"active_false={movement['active_false']}, "
        f"daily_metric={movement['daily_metric_rows']}, "
        f"user_activity={movement['user_activity_rows']}, "
        f"max_gap_ms={movement['max_evidence_gap_ms']}, "
        f"steps={movement['steps_per_min']['count']}, "
        f"distance={movement['distance_m_per_min']['count']}, "
        f"calories={movement['calories_per_min']['count']}, "
        f"observed_rates={movement['observed_rate_rows']}, "
        f"observed_rate_reasons={movement['observed_rate_reasons']}, "
        f"explicit_biking={movement['explicit_biking_rows']}, "
        f"inferred_cycling_candidates={movement['inferred_cycling_candidate_rows']}, "
        f"cycling_inferred_evidence={movement['cycling_inferred_evidence_rows']}, "
        f"biking_face={movement['biking_face_rows']}, "
        f"zone2_runtime={movement['zone2_runtime_rows']}, "
        f"stress_blockers={movement['stress_display_blockers']}"
    )
    print(
        "motion: "
        f"rows={movement['motion_summary_rows']}, "
        f"samples={movement['motion_summary_sample_count']['count']}, "
        f"sample_rate={movement['motion_summary_sample_rate_hz']}, "
        f"std_mag={movement['motion_summary_std_magnitude_g']}, "
        f"max_delta={movement['motion_summary_max_delta_g']}, "
        f"std_axes="
        f"x{movement['motion_summary_std_x_g']}/"
        f"y{movement['motion_summary_std_y_g']}/"
        f"z{movement['motion_summary_std_z_g']}, "
        f"active_count={movement['motion_summary_active_count']}, "
        f"active_streak_ms={movement['motion_summary_active_streak_duration_ms']}, "
        f"active_reasons={movement['motion_summary_active_reasons']}"
    )
    print(
        "drive: "
        f"statuses={drive['last_drive_statuses']}, "
        f"health_upload={drive['health_upload_statuses']}, "
        f"diagnostics={drive['diagnostic_rows']}, "
        f"accounts={drive['account_emails'] or drive['account_identity_error_kinds']}, "
        f"manifest_rows={drive['manifest_rows']}, "
        f"manifest_verified={drive['manifest_verified_true']}, "
        f"manifest_failed={drive['manifest_success_false']}, "
        f"manifest_kinds={drive['manifest_kinds']}, "
        f"manifest_bytes_by_kind={drive['manifest_local_bytes_by_kind']}, "
        f"operations={drive['operations']}, "
        f"stages={drive['stages']}, "
        f"failed_stages={drive['failed_stages']}, "
        f"errors={drive['error_kinds']}, "
        f"http={drive['http_codes']}"
    )
    latest_versions = package_versions.get("latest")
    if not isinstance(latest_versions, dict):
        latest_versions = {}
    print(
        "package_versions: "
        f"rows={package_versions.get('rows', 0)}, "
        f"current={package_versions.get('current', False)}, "
        f"latest_app={latest_versions.get('app_version_name')}/"
        f"{latest_versions.get('app_version_code')}, "
        f"latest_wff={latest_versions.get('watchface_version_name')}/"
        f"{latest_versions.get('watchface_version_code')}, "
        f"aligned={package_versions.get('app_watchface_version_aligned', False)}, "
        f"blockers={package_versions.get('blockers', [])}"
    )
    print(
        "recording_upload_budget: "
        f"rows={drive['recording_upload_budget_rows']}, "
        f"strategies={drive['recording_upload_strategies']}, "
        f"batch_limit={drive['recording_upload_batch_limit']}, "
        f"last_attempted={drive['recording_upload_last_batch_attempted']}, "
        f"last_remaining={drive['recording_upload_last_batch_remaining']}"
    )
    print(
        "drive_transfer_attribution: "
        f"rows={drive['drive_transfer_attribution_rows']}, "
        f"operations={drive['drive_transfer_session_operations']}, "
        f"bytes={drive['drive_transfer_session_bytes']}, "
        f"uploaded={drive['drive_transfer_session_uploaded_bytes']}, "
        f"downloaded={drive['drive_transfer_session_downloaded_bytes']}, "
        f"battery_delta={drive['drive_transfer_session_battery_delta_percent']}, "
        f"transfer_drain={drive['drive_transfer_session_battery_drain_percent_per_hour']}"
    )
    if drive_root.get("present"):
        print(
            "drive_root: "
            f"agent_face_json={drive_root.get('agent_face_json_present')}, "
            f"contract_valid={drive_root.get('agent_face_contract_valid')}, "
            f"expired_at_export_end={drive_root.get('agent_face_payload_expired_at_export_end')}, "
            f"duplicates={drive_root.get('drive_root_duplicate_names')}, "
            f"latest_agent_face_size_match={drive_root.get('agent_face_json_size_matches_latest_drive_search')}, "
            f"backgrounds={drive_root.get('background_file_count')}, "
            f"referenced_background={drive_root.get('referenced_background_file')}, "
            f"oversize_backgrounds={drive_root.get('oversize_background_files')}, "
            f"failures={drive_root.get('agent_face_contract_failures')}"
        )
    print(
        "hrv: "
        f"rows={hrv['rows']}, accepted={hrv['accepted_rows']}, "
        f"rejected={hrv['rejected_rows']}, "
        f"latest_evidence={hrv['latest_evidence_rows']}, "
        f"rmssd={hrv['rmssd_ms']['count']}, "
        f"quality={hrv['quality']['count']}, "
        f"sdnn={hrv['sdnn_ms']['count']}, "
        f"pnn50={hrv['pnn50_pct']['count']}, "
        f"clean_rr={hrv['clean_rr_count']['count']}, "
        f"clears={hrv['clears_accepted_rows']}, "
        f"clears_with_previous={hrv['clears_accepted_with_previous_rows']}, "
        f"legacy_clears_without_previous={hrv['clears_accepted_without_previous_rows']}, "
        f"preserved={hrv['preserved_accepted_rows']}, "
        f"sources={hrv['sources']}, "
        f"rejection_reasons={hrv['rejection_reasons']}"
    )
    print(
        "stress: "
        f"rows={stress['rows']}, scores={stress['score']['count']}, "
        f"confidence={stress['confidence']['count']}, "
        f"model_versions={stress['model_versions']}, "
        f"hr_components={stress['heart_rate_component_rows']}, "
        f"hrv_components={stress['hrv_component_rows']}, "
        f"hrv_scored_components={stress['hrv_scored_component_rows']}, "
        f"eda_components={stress['eda_component_rows']}, "
        f"compacted={stress['compacted_rows']}, "
        f"raw_probe_refs={stress['raw_probe_reference_rows']}, "
        f"omitted_sources={stress['omitted_sources']}, "
        f"hr_only_fallback={stress['hr_only_fallback_rows']}, "
        f"hrv_only_fallback={stress['hrv_only_fallback_rows']}, "
        f"priors={stress['prior_rows']}, "
        f"alignments={stress['signal_alignments']}, "
        f"blockers={stress['display_blockers']}"
    )
    compaction = summary.get("health_evidence_compaction", {})
    print(
        "health_evidence_compaction: "
        f"compacted={compaction.get('compacted_rows', 0)}, "
        f"event_types={compaction.get('event_types', {})}, "
        f"raw_probe_refs={compaction.get('raw_probe_reference_rows', 0)}, "
        f"omitted_sources={compaction.get('omitted_sources', {})}"
    )
    agent_face_compaction = summary.get("agent_face_payload_compaction", {})
    print(
        "agent_face_payload_compaction: "
        f"compacted={agent_face_compaction.get('compacted_rows', 0)}, "
        f"event_types={agent_face_compaction.get('event_types', {})}, "
        f"markers={agent_face_compaction.get('markers', {})}, "
        f"omitted_sources={agent_face_compaction.get('omitted_sources', {})}"
    )
    print(
        "churn: "
        f"events_per_hour={summary['event_rate_per_hour']}, "
        f"bytes_per_hour={summary['bytes_per_hour']}, "
        "top="
        + ", ".join(f"{item['type']}:{item['count']}" for item in summary["top_event_types"][:6])
    )
    print(
        "jsonl_bytes: "
        + ", ".join(
            f"{item['type']}:{item['bytes']}"
            for item in summary.get("top_event_type_bytes", [])[:6]
        )
    )
    field_proof = dict_value(summary.get("field_proof"))
    print(
        "field_proof: "
        f"status={field_proof.get('status')}, "
        f"pass={dict_value(field_proof.get('status_counts')).get('pass', 0)}, "
        f"warn={dict_value(field_proof.get('status_counts')).get('warn', 0)}, "
        f"fail={dict_value(field_proof.get('status_counts')).get('fail', 0)}, "
        f"failing={list_value(field_proof.get('failing_requirement_ids'))[:6]}"
    )
    print(
        "dynamic: "
        f"priority_rows={summary['dynamic']['priority_rows']}, "
        f"health_snapshots={summary['dynamic']['health_snapshot_rows']}, "
        f"health_snapshot_reasons={summary['dynamic']['health_snapshot_reasons']}, "
        f"health_snapshot_startup={summary['dynamic']['health_snapshot_startup_rows']}, "
        f"health_snapshot_periodic={summary['dynamic']['health_snapshot_periodic_rows']}, "
        f"health_snapshot_runtime={summary['dynamic']['health_snapshot_runtime_rows']}, "
        f"health_snapshot_drive_account={summary['dynamic']['health_snapshot_drive_account_rows']}, "
        f"health_snapshot_samsung_stream={summary['dynamic']['health_snapshot_samsung_stream_rows']}, "
        f"health_snapshot_samsung_stream_fresh={summary['dynamic']['health_snapshot_samsung_stream_fresh_rows']}, "
        "health_snapshot_periodic_samsung_stream="
        f"{summary['dynamic']['health_snapshot_periodic_samsung_stream_rows']}, "
        "health_snapshot_periodic_samsung_stream_fresh="
        f"{summary['dynamic']['health_snapshot_periodic_samsung_stream_fresh_rows']}, "
        f"dynamic_face={summary['dynamic']['dynamic_face_rows']}, "
        f"complication_insight={summary['dynamic']['complication_insight_rows']}"
    )
    executor = summary["agent_executor"]
    print(
        "agent_executor: "
        f"rows={executor['rows']}, "
        f"authority_true={executor['authority_true']}, "
        f"boss_true={executor['boss_true']}, "
        f"employee_true={executor['employee_true']}, "
        f"event_types={executor['event_types']}, "
        f"roles={executor['executor_roles']}, "
        f"outcomes={executor['execution_outcomes']}, "
        f"mic_states={executor['mic_contract_states']}, "
        f"mic_capturing={executor['mic_contract_capturing_true']}, "
        f"battery_pressures={executor['adaptive_battery_pressures']}, "
        f"capabilities={executor['capability_watch_families']}, "
        f"physiology={executor['physiology_states']}, "
        f"movement_modes={executor['movement_modes']}, "
        f"operational_chatter_primary={executor['operational_chatter_primary_rows']}"
    )
    overlay_audit = summary["agent_overlay_audit"]
    print(
        "agent_overlay_audit: "
        f"rows={overlay_audit['rows']}, "
        f"non_direct_dynamic_face={overlay_audit['dynamic_face_non_direct_rows']}, "
        f"outcomes={overlay_audit['outcomes']}, "
        f"roles={overlay_audit['executor_roles']}, "
        f"reasons={overlay_audit['reasons']}"
    )
    update_bundle = summary["agent_update_bundle"]
    print(
        "agent_update_bundle: "
        f"rows={update_bundle['rows']}, "
        f"roles={update_bundle['roles']}, "
        f"targets={update_bundle['targets']}, "
        f"outcomes={update_bundle['execution_outcomes']}"
    )
    print(
        "priority_feedback: "
        f"events={feedback['events']}, keys={feedback['keys']}, "
        f"auto_keys={feedback['generated_keys']}, "
        f"companion_keys={feedback['companion_keys']}, "
        f"feedback_key_summaries={feedback['feedback_key_summary_count']}, "
        f"signed_events={feedback['events_with_decision_signature']}, "
        f"embedded_signed_events={feedback['events_with_embedded_decision_signature']}, "
        f"freshness_events={feedback['events_with_priority_freshness']}, "
        f"requested_freshness_events={feedback['events_with_requested_freshness']}, "
        f"decay_events={feedback['events_with_priority_decay']}, "
        f"protected_competitors={feedback['competing_protected_events']}, "
        f"unprotected_competitors={feedback['competing_unprotected_events']}, "
        f"signature_versions={feedback['decision_signature_versions']}, "
        f"embedded_signature_versions={feedback['embedded_decision_signature_versions']}, "
        f"outcomes={feedback['outcomes']}, "
        f"target_outcomes={feedback['target_outcomes']}, "
        f"competing_modes={feedback['competing_modes']}, "
        f"competing_sources={feedback['competing_priority_sources']}"
    )
    print(
        "samsung: "
        f"rows={samsung['rows']}, sdk_audited_rows={samsung['sdk_audited_rows']}, "
        f"sdk_available_rows={samsung['sdk_available_rows']}, "
        f"platform_connected_rows={samsung['platform_connected_rows']}, "
        f"ibi_supported_rows={samsung['ibi_supported_rows']}, "
        f"hr_tracker_started_rows={samsung['heart_rate_tracker_started_rows']}, "
        f"disabled_by_policy_rows={samsung['heart_rate_tracker_disabled_by_policy_rows']}, "
        f"ibi_ready={samsung['ibi_ready']}, "
        f"hr_continuous={samsung['heart_rate_continuous_rows']}, "
        f"ibi_packets={samsung['heart_rate_continuous_ibi_packet_rows']}, "
        f"short_clean_hrv_candidates="
        f"{samsung['heart_rate_continuous_short_clean_hrv_candidate_rows']}, "
        f"timestamp_modes={samsung['heart_rate_continuous_timestamp_modes']}, "
        f"eda_timestamp_modes={samsung['eda_timestamp_modes']}, "
        f"eda_rejected_timestamp_modes={samsung['eda_rejected_timestamp_modes']}, "
        f"raw_probe_rows={samsung['raw_sensor_probe_rows']}, "
        f"raw_probe_value_rows={samsung['raw_sensor_probe_value_rows']}, "
        f"raw_probe_refs={samsung['raw_sensor_probe_reference_rows']}, "
        f"raw_probe_value_sensors={samsung['raw_sensor_probe_value_sensors']}, "
        f"capture_reasons={samsung['heart_rate_continuous_capture_reasons']}"
    )
    print(
        "audio: "
        f"latest_chunk_duration_ms={audio['latest_chunk_duration_ms']}, "
        f"audio_read_buffer_ms={audio['latest_audio_read_buffer_ms']}, "
        f"sample_rate_hz={audio['latest_sample_rate_hz']}, "
        f"aac_bit_rate_bps={audio['latest_aac_bit_rate_bps']}"
    )
    profile = summary["battery_profile"]["latest"]
    if profile:
        print(
            "battery_profile: "
            f"name={profile.get('battery_profile_name')}, "
            f"recording_upload_ms={profile.get('recording_upload_interval_ms')}, "
            f"recording_upload_trickle_ms={profile.get('recording_upload_trickle_interval_ms')}, "
            f"health_upload_ms={profile.get('health_upload_interval_ms')}, "
            f"continuous_measure={profile.get('continuous_health_services_measure_enabled')}, "
            f"passive_activity={profile.get('passive_user_activity_enabled')}, "
            f"passive_daily_metrics={profile.get('passive_daily_metrics_enabled')}"
        )
    print(
        "readiness: "
        f"all_day_ready={readiness['all_day_ready']}, "
        f"watch5_hrv_ready={readiness['watch5_hrv_ready']}, "
        f"blockers={readiness['blockers']}, "
        f"warnings={readiness['warnings']}"
    )
    if summary["parse_errors"]:
        print("parse_errors: " + "; ".join(summary["parse_errors"]))
    if result_failures:
        print("result: FAIL")
        for failure in result_failures:
            print(f"- {failure}")
    else:
        print("result: OK")


def main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("bundle", type=Path, help="War-log bundle directory")
    parser.add_argument("--json", action="store_true", help="Print machine-readable JSON")
    parser.add_argument("--summary", action="store_true", help="Print the human-readable summary output")
    parser.add_argument(
        "--preset",
        action="append",
        default=[],
        type=normalize_preset,
        metavar="NAME",
        help=(
            "Apply a named gate preset; repeatable. Supported names: "
            "watch5-16h-soak, watch5-pro-16h-soak, watch5-priority-learning"
        ),
    )
    parser.add_argument(
        "--watch5-16h-soak",
        action="store_true",
        help=(
            "Apply the full Watch5 Pro 16-hour soak gates: valid JSONL, always-on mic, "
            "16h drain, battery rows, current battery profile, Samsung SDK/IBI audit, "
            "low churn event caps, and min-hours 16"
        ),
    )
    parser.add_argument(
        "--watch5-priority-learning",
        action="store_true",
        help=(
            "Apply the Watch5 companion priority-learning gates: signed embedded "
            "root/dynamic feedback, selected/lost/preempted/tie/protected outcomes, "
            "current schema/signature versions, protected and unprotected competitors, "
            "local/safety competitor sources, and at least 12 feedback keys"
        ),
    )
    parser.add_argument(
        "--require-mic",
        "--require-mic-always-on",
        dest="require_mic",
        action="store_true",
        help="Fail unless mic evidence is continuously healthy",
    )
    parser.add_argument(
        "--require-16h",
        "--require-16h-battery-profile",
        dest="require_16h",
        action="store_true",
        help="Fail unless observed drain meets the 16h target",
    )
    parser.add_argument("--require-battery-rows", action="store_true", help="Fail if battery rows are missing")
    parser.add_argument("--require-valid-jsonl", action="store_true", help="Fail if any JSONL row cannot be parsed")
    parser.add_argument(
        "--require-diagnostic-completeness",
        action="store_true",
        help=(
            "Fail unless immutable diagnostic segments are present, parse cleanly, "
            "and have continuous per-session sequence/hash chains with no dropped writes"
        ),
    )
    parser.add_argument(
        "--require-health-snapshots",
        action="store_true",
        help="Fail unless periodic health_snapshot rows appear in the health JSONL stream",
    )
    parser.add_argument(
        "--require-recording-started-health-snapshot",
        action="store_true",
        help="Fail unless the startup recording-started health_snapshot row is present",
    )
    parser.add_argument(
        "--require-health-snapshot-runtime-evidence",
        action="store_true",
        help="Fail unless health_snapshot rows carry mic/upload runtime evidence",
    )
    parser.add_argument(
        "--require-health-snapshot-samsung-stream-evidence",
        action="store_true",
        help="Fail unless periodic health_snapshot rows carry Samsung HEART_RATE_CONTINUOUS stream evidence",
    )
    parser.add_argument(
        "--require-drive-account-evidence",
        action="store_true",
        help="Fail unless Drive account identity or identity-lookup error evidence appears",
    )
    parser.add_argument(
        "--require-drive-manifest-evidence",
        action="store_true",
        help="Fail unless Drive manifest rows include at least one verified upload",
    )
    parser.add_argument(
        "--require-drive-manifest-clean",
        action="store_true",
        help="Fail if Drive manifest rows contain failed or unverified operations",
    )
    parser.add_argument(
        "--require-agent-executor-evidence",
        action="store_true",
        help="Fail unless Agent executor evidence rows appear",
    )
    parser.add_argument(
        "--require-agent-executor-health-snapshot",
        action="store_true",
        help="Fail unless health_snapshot rows carry Agent executor evidence",
    )
    parser.add_argument(
        "--require-agent-executor-dynamic-face",
        action="store_true",
        help="Fail unless dynamic_face rows carry Agent executor evidence",
    )
    parser.add_argument(
        "--require-agent-executor-complication",
        action="store_true",
        help="Fail unless complication_insight rows carry Agent executor evidence",
    )
    parser.add_argument(
        "--require-agent-overlay-audit",
        action="store_true",
        help="Fail when non-direct watch execution lacks dedicated Agent overlay audit rows",
    )
    parser.add_argument(
        "--require-agent-update-bundle",
        action="store_true",
        help="Fail unless regular Agent update bundle rows summarize executor feedback",
    )
    parser.add_argument(
        "--require-mic-contract-executor-evidence",
        action="store_true",
        help="Fail unless executor rows prove the always-on microphone contract",
    )
    parser.add_argument(
        "--require-adaptive-battery-executor-evidence",
        action="store_true",
        help="Fail unless executor rows include adaptive battery cadence and mic-always-on evidence",
    )
    parser.add_argument(
        "--require-capability-profile-executor-evidence",
        action="store_true",
        help="Fail unless executor rows include per-watch capability profile evidence",
    )
    parser.add_argument(
        "--require-physiology-executor-evidence",
        action="store_true",
        help="Fail unless executor rows include personal physiology assessment evidence",
    )
    parser.add_argument(
        "--require-movement-mode-executor-evidence",
        action="store_true",
        help="Fail unless executor rows include movement mode and source evidence",
    )
    parser.add_argument(
        "--require-movement-evidence",
        action="store_true",
        help="Fail unless movement/activity/rate evidence appears in the logs",
    )
    parser.add_argument(
        "--require-movement-rate-evidence",
        action="store_true",
        help="Fail unless step, distance, or calorie movement rates appear in the logs",
    )
    parser.add_argument(
        "--require-cycling-evidence",
        action="store_true",
        help=(
            "Fail unless explicit biking, inferred cycling, or selected biking_hr "
            "watchface evidence appears in the logs"
        ),
    )
    parser.add_argument(
        "--require-hrv-evidence",
        action="store_true",
        help="Fail unless accepted or rejected HRV/RMSSD evidence appears in the logs",
    )
    parser.add_argument(
        "--require-accepted-hrv",
        action="store_true",
        help="Fail unless at least one accepted HRV RMSSD window appears in the logs",
    )
    parser.add_argument(
        "--require-samsung-ibi-packets",
        action="store_true",
        help="Fail unless Samsung HEART_RATE_CONTINUOUS emits at least one IBI packet",
    )
    parser.add_argument(
        "--require-stress-model-evidence",
        action="store_true",
        help="Fail unless stress rows include model-version or component audit evidence",
    )
    parser.add_argument(
        "--require-stress-hrv-evidence",
        action="store_true",
        help="Fail unless stress rows include scored HRV component evidence",
    )
    parser.add_argument(
        "--require-stress-eda-evidence",
        action="store_true",
        help="Fail unless stress rows include EDA component/driver evidence",
    )
    parser.add_argument(
        "--require-priority-feedback",
        action="store_true",
        help="Fail if structured Agent Face priority feedback events are missing",
    )
    parser.add_argument(
        "--require-priority-feedback-signatures",
        action="store_true",
        help="Fail unless every priority feedback event has an Agent Face decision signature",
    )
    parser.add_argument(
        "--require-priority-feedback-embedded-signatures",
        action="store_true",
        help=(
            "Fail unless every priority feedback event embeds its own Agent Face "
            "decision signature"
        ),
    )
    parser.add_argument(
        "--require-priority-feedback-freshness",
        action="store_true",
        help=(
            "Fail unless every priority feedback event includes the effective "
            "priority_fresh_for_ms used by watch arbitration"
        ),
    )
    parser.add_argument(
        "--require-priority-feedback-requested-freshness",
        action="store_true",
        help=(
            "Fail unless at least one priority feedback event includes an over-cap "
            "priority_requested_fresh_for_ms companion request"
        ),
    )
    parser.add_argument(
        "--require-priority-feedback-decay",
        action="store_true",
        help=(
            "Fail unless every priority feedback event includes the effective "
            "priority_decay_per_hour used by watch arbitration"
        ),
    )
    parser.add_argument(
        "--require-priority-feedback-target",
        action="append",
        default=[],
        metavar="TARGET",
        help="Fail unless priority feedback includes TARGET, e.g. root or dynamic_context; repeatable",
    )
    parser.add_argument(
        "--require-priority-feedback-outcome",
        action="append",
        default=[],
        metavar="OUTCOME",
        help=(
            "Fail unless priority feedback includes OUTCOME, e.g. selected, "
            "selected_drive, or lost_to_local; repeatable"
        ),
    )
    parser.add_argument(
        "--require-priority-feedback-target-outcome",
        action="append",
        default=[],
        metavar="TARGET:OUTCOME",
        help=(
            "Fail unless priority feedback includes OUTCOME on TARGET, "
            "e.g. dynamic_context:selected; repeatable"
        ),
    )
    parser.add_argument(
        "--require-priority-feedback-event",
        action="append",
        default=[],
        type=parse_priority_feedback_event_requirement,
        metavar="TARGET:OUTCOME:REASON:COMPETING_MODE:MARGIN[:FEEDBACK_KEY]",
        help=(
            "Fail unless one priority feedback event exactly matches the target, "
            "outcome, reason, competing mode, priority margin, and optional feedback key; "
            "repeatable"
        ),
    )
    parser.add_argument(
        "--require-priority-feedback-protected-competitor",
        action="store_true",
        help=(
            "Fail unless priority feedback includes a competitor explicitly marked "
            "competing_protected=true"
        ),
    )
    parser.add_argument(
        "--require-priority-feedback-unprotected-competitor",
        action="store_true",
        help=(
            "Fail unless priority feedback includes a competitor explicitly marked "
            "competing_protected=false"
        ),
    )
    parser.add_argument(
        "--require-priority-feedback-competitor-source",
        action="append",
        default=[],
        metavar="SOURCE",
        help=(
            "Fail unless priority feedback includes a competitor with "
            "competing_priority_source=SOURCE, e.g. local or safety; repeatable"
        ),
    )
    parser.add_argument(
        "--min-priority-feedback-keys",
        type=int,
        help="Fail unless priority feedback includes at least this many distinct feedback_key values",
    )
    parser.add_argument(
        "--require-priority-feedback-key",
        action="append",
        default=[],
        metavar="KEY",
        help="Fail unless priority feedback includes feedback_key=KEY; repeatable",
    )
    parser.add_argument(
        "--require-priority-feedback-schema-version",
        type=int,
        help="Fail unless priority feedback includes this schema version",
    )
    parser.add_argument(
        "--require-priority-feedback-decision-signature-version",
        type=int,
        help="Fail unless every priority feedback event has this Agent Face signature version",
    )
    parser.add_argument(
        "--require-priority-feedback-embedded-decision-signature-version",
        type=int,
        help=(
            "Fail unless every priority feedback event embeds this Agent Face "
            "signature version"
        ),
    )
    parser.add_argument(
        "--require-samsung-sdk-audit",
        action="store_true",
        help="Fail unless Samsung Health Sensor SDK audit fields appear in the logs",
    )
    parser.add_argument(
        "--require-samsung-sdk-available",
        action="store_true",
        help="Fail unless Samsung Health Sensor SDK availability is observed",
    )
    parser.add_argument(
        "--require-samsung-platform-connected",
        action="store_true",
        help="Fail unless Samsung Health Platform connection is observed",
    )
    parser.add_argument(
        "--require-samsung-ibi-ready",
        action="store_true",
        help=(
            "Fail unless Samsung IBI support is observed and the "
            "HEART_RATE_CONTINUOUS tracker is started"
        ),
    )
    parser.add_argument(
        "--require-samsung-heart-rate-tracker-started",
        action="store_true",
        help="Fail unless HEART_RATE_CONTINUOUS tracker start is observed",
    )
    parser.add_argument(
        "--require-current-battery-profile",
        action="store_true",
        help="Fail unless logs show the current 16h capture constants",
    )
    parser.add_argument(
        "--require-field-proof",
        action="store_true",
        help="Fail unless the analyzer field_proof checklist passes for all Agent item 2-8 proof requirements",
    )
    parser.add_argument("--min-hours", type=float, help="Fail if log duration is shorter than this many hours")
    parser.add_argument(
        "--max-health-events-per-hour",
        type=float,
        help="Fail if JSONL event churn exceeds this hourly rate",
    )
    parser.add_argument(
        "--max-event-type-rate",
        action="append",
        default=[],
        type=parse_event_type_rate,
        metavar="TYPE:RATE",
        help=(
            "Fail if a specific JSONL event type exceeds RATE events/hour; "
            "repeatable, e.g. daily_metric:0 or dynamic_face:8"
        ),
    )
    args = parser.parse_args(argv)
    apply_watch5_16h_soak_preset(args)
    apply_watch5_priority_learning_preset(args)

    if not args.bundle.exists() or not args.bundle.is_dir():
        print(f"Bundle directory not found: {args.bundle}", file=sys.stderr)
        return 2

    summary = analyze(args.bundle)
    result_failures = failures(summary, args)
    summary["failures"] = result_failures
    if args.json:
        print(json.dumps(summary, indent=2, sort_keys=True))
    else:
        print_text(summary, result_failures)
    return 1 if result_failures else 0


if __name__ == "__main__":
    raise SystemExit(main(sys.argv[1:]))
