#!/usr/bin/env python3
"""Create or validate a ClawHark Agent Face JSON payload.

This helper is intentionally generic and safe for open-source use. It does not
know about any private goals, accounts, Drive IDs, or automation policy.
"""

from __future__ import annotations

import argparse
import hashlib
import json
import math
import re
import sys
import time
from pathlib import Path
from typing import Any

MAX_WATCHFACE_LINE_CHARS = 34
MIN_WATCHFACE_LINES = 3
PREFERRED_WATCHFACE_LINES = 4
MAX_WATCHFACE_LINES = 4
MAX_DYNAMIC_LARGE_TEXT_CHARS = 14
MAX_DYNAMIC_MESSAGE_CHARS = 120
MAX_DYNAMIC_EVIDENCE_LINES = 3
DEFAULT_AGENT_PRIORITY = 50
MIN_AGENT_TAKEOVER_PRIORITY = 25
DEFAULT_AGENT_FRESH_FOR_MS = 10 * 60 * 1000
MAX_AGENT_FRESH_FOR_MS = 4 * 60 * 60 * 1000
MIN_AGENT_DECAY_PER_HOUR = 1.0
DEFAULT_AGENT_DECAY_PER_HOUR = 12.0
MAX_AGENT_FUTURE_SKEW_MS = 5 * 60 * 1000
AGENT_FACE_DECISION_SIGNATURE_VERSION = 1
PRIORITY_FEEDBACK_SCHEMA_VERSION = 1
AGENT_FACE_PAYLOAD_SCHEMA_VERSION = 1
DEFAULT_AGENT_PAYLOAD_TTL_MS = 6 * 60 * 60 * 1000
MAX_AGENT_PAYLOAD_TTL_MS = 24 * 60 * 60 * 1000
REQUIRED_STANDING_DIRECTIVES = (
    "always_on_microphone",
    "sensor_quality_and_stress",
    "cycling_zone_2",
    "multi_watch_data_completeness",
    "battery_16h",
    "drive_control_plane_integrity",
)
LOCAL_HEART_RATE_ATTENTION_PRIORITY = 64
LOCAL_HEART_RATE_RISING_PRIORITY = 60
LOCAL_STRESS_ELEVATED_PRIORITY = 67
LOCAL_HRV_SUPPRESSED_PRIORITY = 68
LOCAL_RECENT_STRAIN_PRIORITY = 72
LOCAL_STRESS_MIXED_CAUTION_PRIORITY = 72
LOCAL_STRESS_HR_ATTENTION_PRIORITY = 74
LOCAL_BATTERY_LOW_PRIORITY = 74
LOCAL_MOVEMENT_HEART_RATE_ATTENTION_PRIORITY = 64
LOCAL_MOVEMENT_HEART_RATE_HIGH_PRIORITY = 90
LOCAL_MOVEMENT_HEART_RATE_CRITICAL_PRIORITY = 94
LOCAL_HEART_RATE_HIGH_PRIORITY = 90
LOCAL_HEART_RATE_CRITICAL_PRIORITY = 100
LOCAL_EXERCISE_HEART_RATE_WAITING_PRIORITY = 93
LOCAL_EXERCISE_HEART_RATE_PRIORITY = 94
LOCAL_BIKING_HEART_RATE_WAITING_PRIORITY = 95
LOCAL_BIKING_HEART_RATE_PRIORITY = 96
LOCAL_STRESS_HIGH_MIN_PRIORITY = 82
LOCAL_STRESS_HIGH_MAX_PRIORITY = 98
CYCLING_ZONE_2_MIN_BPM = 80
CYCLING_ZONE_2_MAX_BPM = 220
CYCLING_ZONE_2_MIN_WIDTH_BPM = 5
DEFAULT_CYCLING_ZONE_2_LOW_BPM = 120
DEFAULT_CYCLING_ZONE_2_HIGH_BPM = 140
PRIORITY_ALIAS_VALUES = {
    "debug": 1,
    "audit": 1,
    "background": 10,
    "info": 10,
    "nice_to_know": 10,
    "fyi": 10,
    "low": 25,
    "soft": 25,
    "normal": 50,
    "medium": 50,
    "high": 70,
    "important": 80,
    "urgent": 90,
    "critical": 100,
    "emergency": 100,
}
PRIORITY_ALIASES = set(PRIORITY_ALIAS_VALUES)
PRIORITY_RUBRIC = (
    "scale: 1=debug/audit only; 10=nice-to-know; 25=soft reminder; "
    "50=normal actionable; 80=important, beats mild HR 101 but loses to HR 110; "
    "90=urgent, local ties win; 100=critical companion, still loses to mic safety and protected activity/safety modes"
)
PRIORITY_HELP = "integer 1-100 or one of: " + ", ".join(
    f"{alias}={PRIORITY_ALIAS_VALUES[alias]}" for alias in sorted(PRIORITY_ALIASES)
) + f"; {PRIORITY_RUBRIC}"
ROOT_ALIAS_GROUPS = (
    ("headline", "title"),
    ("message", "body"),
    ("decision_authority", "decisionAuthority"),
    ("watch_role", "watchRole"),
    ("control_plane", "controlPlane"),
    ("executor_boundary", "executorBoundary"),
    ("payload_schema_version", "payloadSchemaVersion"),
    ("decision_id", "decisionId"),
    ("decision_epoch_ms", "decisionEpochMs"),
    ("payload_fingerprint", "payloadFingerprint"),
    ("theme", "background"),
    ("updated_at_ms", "updatedAtMs"),
    ("expires_at_ms", "expiresAtMs"),
    ("priority_fresh_for_ms", "priorityFreshForMs"),
    ("priority_decay_per_hour", "priorityDecayPerHour"),
    ("priority_reason", "priorityReason"),
    ("feedback_key", "feedbackKey", "priority_feedback_key", "priorityFeedbackKey"),
    ("background_color", "backgroundColor"),
    ("accent_color", "accentColor"),
    ("background_image", "backgroundImage", "background_image_file", "backgroundImageFile"),
    ("cycling_zone_2_low_bpm", "cyclingZone2LowBpm"),
    ("cycling_zone_2_high_bpm", "cyclingZone2HighBpm"),
    ("watchface_lines", "watch_face_lines", "watchFaceLines"),
    ("standing_directives", "standingDirectives"),
)
DYNAMIC_ALIAS_GROUPS = (
    ("headline", "title"),
    ("message", "body"),
    ("large_text", "largeText"),
    ("starts_at_ms", "startsAtMs"),
    ("expires_at_ms", "expiresAtMs"),
    ("priority_fresh_for_ms", "priorityFreshForMs"),
    ("priority_decay_per_hour", "priorityDecayPerHour"),
    ("priority_reason", "priorityReason"),
    ("feedback_key", "feedbackKey", "priority_feedback_key", "priorityFeedbackKey"),
    ("metric_scale", "metricScale"),
    ("accent_color", "accentColor"),
    ("background_color", "backgroundColor"),
    ("watchface_lines", "watch_face_lines", "watchFaceLines"),
)
WATCHFACE_CONTAINER_ALIAS_GROUP = ("watchface", "watch_face", "watchFace")
WATCHFACE_LINE_ALIAS_GROUP = ("watchface_lines", "watch_face_lines", "watchFaceLines")
WATCHFACE_NESTED_LINE_ALIAS_GROUP = ("lines", "watchface_lines", "watch_face_lines", "watchFaceLines")
ITEM_ALIAS_GROUPS = (("due_at_ms", "dueAtMs"),)
DIRECTIVE_ALIAS_GROUPS = (
    ("cadence_minutes", "cadenceMinutes"),
    ("expires_at_ms", "expiresAtMs"),
    ("required_signals", "requiredSignals"),
    ("feedback_key", "feedbackKey", "priority_feedback_key", "priorityFeedbackKey"),
)
WATCH5_PRIORITY_SMOKE_PHASES = ("selected", "lost")
PAYLOAD_FINGERPRINT_KEYS = {"payload_fingerprint", "payloadFingerprint"}
PAYLOAD_FINGERPRINT_RE = re.compile(r"^[0-9a-f]{64}$")
DECISION_ID_SAFE_RE = re.compile(r"[^a-zA-Z0-9._:-]+")
UTF8_BOM = "\ufeff"
MARKDOWN_FENCE = "```"
MAX_JSON_OBJECT_NORMALIZATION_DEPTH = 2
MAX_INVALID_JSON_PREVIEW_CHARS = 80


def priority_contract() -> dict[str, Any]:
    return {
        "schema": "clawhark_agent_face_priority_contract",
        "schema_version": 1,
        "priority": {
            "min": 1,
            "max": 100,
            "default": DEFAULT_AGENT_PRIORITY,
            "min_dynamic_takeover": MIN_AGENT_TAKEOVER_PRIORITY,
            "rubric": PRIORITY_RUBRIC,
            "aliases": PRIORITY_ALIAS_VALUES,
            "anchors": [
                {
                    "priority": 1,
                    "label": "debug",
                    "meaning": "Background/debug context; audit only.",
                },
                {
                    "priority": 10,
                    "label": "nice_to_know",
                    "meaning": "Useful context that should not interrupt local vitals.",
                },
                {
                    "priority": 25,
                    "label": "soft",
                    "meaning": "Soft reminder; eligible only when the watch is otherwise calm.",
                },
                {
                    "priority": 50,
                    "label": "normal",
                    "meaning": "Normal actionable companion context.",
                },
                {
                    "priority": 80,
                    "label": "important",
                    "meaning": "Important external context; beats mild HR attention, loses to HR 110 and protected activity/safety modes.",
                },
                {
                    "priority": 90,
                    "label": "urgent",
                    "meaning": "Urgent act-now context; ties lose to local data.",
                },
                {
                    "priority": 100,
                    "label": "critical",
                    "meaning": "Critical companion context; still loses to recorder/mic recovery and protected activity/safety modes.",
                },
            ],
        },
        "freshness": {
            "default_fresh_for_ms": DEFAULT_AGENT_FRESH_FOR_MS,
            "max_fresh_for_ms": MAX_AGENT_FRESH_FOR_MS,
            "min_decay_per_hour": MIN_AGENT_DECAY_PER_HOUR,
            "default_decay_per_hour": DEFAULT_AGENT_DECAY_PER_HOUR,
            "max_future_skew_ms": MAX_AGENT_FUTURE_SKEW_MS,
            "updated_at_source_fallback": "drive_sync_marker",
        },
        "standing_directives": {
            "required_names": list(REQUIRED_STANDING_DIRECTIVES),
            "purpose": (
                "Agent's regular non-just-in-time evidence plan; the watch executes "
                "and reports signals, then Agent changes the next payload."
            ),
        },
        "local_arbitration": {
            "strict_greater_priority_wins": True,
            "local_tie_wins": True,
            "battery_drain_visible": False,
            "battery_drain_audit_only": True,
            "cycling_zone_2": {
                "default_low_bpm": DEFAULT_CYCLING_ZONE_2_LOW_BPM,
                "default_high_bpm": DEFAULT_CYCLING_ZONE_2_HIGH_BPM,
                "min_bpm": CYCLING_ZONE_2_MIN_BPM,
                "max_bpm": CYCLING_ZONE_2_MAX_BPM,
                "min_width_bpm": CYCLING_ZONE_2_MIN_WIDTH_BPM,
                "root_fields": ["cycling_zone_2_low_bpm", "cycling_zone_2_high_bpm"],
                "camel_aliases": ["cyclingZone2LowBpm", "cyclingZone2HighBpm"],
                "requires_both_fields": True,
                "applies_to": "local biking_hr Zone 2 coaching when Drive-backed payload is present",
            },
            "protected_local_modes": [
                "mic_rearm_required",
                "mic_restarting",
                "recorder_disabled",
                "biking_hr",
                "exercise_hr",
                "heart_rate_critical",
                "battery_low",
            ],
            "protected_local_mode_conditions": [
                {"mode": "biking_hr", "protected": "always"},
                {"mode": "exercise_hr", "protected": "always"},
                {"mode": "heart_rate_critical", "protected": "always"},
                {"mode": "battery_low", "protected": "always"},
            ],
            "safety_preemption_competitors": [
                {
                    "mode": "mic_rearm_required",
                    "priority": 100,
                    "priority_source": "safety",
                    "protected": True,
                },
                {
                    "mode": "recording_upload_warning",
                    "priority": 96,
                    "priority_source": "safety",
                    "protected": True,
                },
                {
                    "mode": "health_upload_warning",
                    "priority": 96,
                    "priority_source": "safety",
                    "protected": True,
                },
            ],
            "anchors": [
                {
                    "mode": "heart_rate_rising",
                    "priority": LOCAL_HEART_RATE_RISING_PRIORITY,
                    "example": "recent HR rise without attention-grade absolute HR",
                    "companion_priority_80_result": "companion_wins",
                    "protected": False,
                },
                {
                    "mode": "heart_rate_attention",
                    "priority": LOCAL_HEART_RATE_ATTENTION_PRIORITY,
                    "example": "HR 101",
                    "companion_priority_80_result": "companion_wins",
                    "protected": False,
                },
                {
                    "mode": "stress_elevated",
                    "priority": LOCAL_STRESS_ELEVATED_PRIORITY,
                    "example": "elevated displayable stress",
                    "companion_priority_80_result": "companion_wins",
                    "protected": False,
                },
                {
                    "mode": "hrv_recent_drop",
                    "priority": LOCAL_HRV_SUPPRESSED_PRIORITY,
                    "example": "fresh RMSSD recent drop",
                    "companion_priority_80_result": "companion_wins",
                    "protected": False,
                },
                {
                    "mode": "hrv_suppressed",
                    "priority": LOCAL_HRV_SUPPRESSED_PRIORITY,
                    "example": "fresh low RMSSD or mature baseline drop",
                    "companion_priority_80_result": "companion_wins",
                    "protected": False,
                },
                {
                    "mode": "hr_hrv_strain",
                    "priority": LOCAL_RECENT_STRAIN_PRIORITY,
                    "example": "fresh aligned HR rise plus HRV drop",
                    "companion_priority_80_result": "companion_wins",
                    "protected": False,
                },
                {
                    "mode": "stress_mixed_hrv_high",
                    "priority_caution": LOCAL_STRESS_MIXED_CAUTION_PRIORITY,
                    "priority_high_min": LOCAL_STRESS_HIGH_MIN_PRIORITY,
                    "priority_high_max": LOCAL_STRESS_HIGH_MAX_PRIORITY,
                    "example": "mixed HR/HRV stress where HRV is high",
                    "companion_priority_80_result": "companion_wins_at_caution_local_wins_when_high_by_priority",
                    "companion_priority_100_result": "companion_wins",
                    "protected": False,
                },
                {
                    "mode": "stress_mixed_hr_high",
                    "priority_caution": LOCAL_STRESS_MIXED_CAUTION_PRIORITY,
                    "priority_high_min": LOCAL_STRESS_HIGH_MIN_PRIORITY,
                    "priority_high_max": LOCAL_STRESS_HIGH_MAX_PRIORITY,
                    "example": "mixed HR/HRV stress where HR is high",
                    "companion_priority_80_result": "companion_wins_at_caution_local_wins_when_high_by_priority",
                    "companion_priority_100_result": "companion_wins",
                    "protected": False,
                },
                {
                    "mode": "stress_hr_attention",
                    "priority": LOCAL_STRESS_HR_ATTENTION_PRIORITY,
                    "example": "elevated displayable stress with HR attention",
                    "companion_priority_80_result": "companion_wins",
                    "protected": False,
                },
                {
                    "mode": "battery_low",
                    "priority": LOCAL_BATTERY_LOW_PRIORITY,
                    "example": "battery <=15%, not charging",
                    "companion_priority_80_result": "local_wins",
                    "protected": True,
                },
                {
                    "mode": "movement_hr",
                    "priority_attention": LOCAL_MOVEMENT_HEART_RATE_ATTENTION_PRIORITY,
                    "priority_high_min": LOCAL_MOVEMENT_HEART_RATE_HIGH_PRIORITY,
                    "priority_critical_context": LOCAL_MOVEMENT_HEART_RATE_CRITICAL_PRIORITY,
                    "example": "fresh movement context with HR 100-144",
                    "companion_priority_80_result": "companion_wins_until_hr_110",
                    "protected": False,
                },
                {
                    "mode": "heart_rate_high",
                    "priority": LOCAL_HEART_RATE_HIGH_PRIORITY,
                    "example": "HR 110",
                    "companion_priority_80_result": "local_wins",
                    "protected": False,
                },
                {
                    "mode": "heart_rate_critical",
                    "priority": LOCAL_HEART_RATE_CRITICAL_PRIORITY,
                    "example": "HR 120",
                    "companion_priority_100_result": "local_wins",
                    "protected": True,
                },
                {
                    "mode": "exercise_hr",
                    "priority_without_fresh_hr": LOCAL_EXERCISE_HEART_RATE_WAITING_PRIORITY,
                    "priority_with_fresh_hr": LOCAL_EXERCISE_HEART_RATE_PRIORITY,
                    "priority_min": LOCAL_EXERCISE_HEART_RATE_WAITING_PRIORITY,
                    "priority_max": LOCAL_EXERCISE_HEART_RATE_PRIORITY,
                    "example": "fresh exercise context, with HR or HR waiting",
                    "companion_priority_100_result": "local_wins",
                    "protected": True,
                },
                {
                    "mode": "biking_hr",
                    "priority_without_fresh_hr": LOCAL_BIKING_HEART_RATE_WAITING_PRIORITY,
                    "priority_with_fresh_hr": LOCAL_BIKING_HEART_RATE_PRIORITY,
                    "priority_min": LOCAL_BIKING_HEART_RATE_WAITING_PRIORITY,
                    "priority_max": LOCAL_BIKING_HEART_RATE_PRIORITY,
                    "example": "fresh biking context, Zone 2 coaching with HR or Z2 -- waiting",
                    "companion_priority_100_result": "local_wins",
                    "protected": True,
                },
                {
                    "mode": "stress_high",
                    "priority_min": LOCAL_STRESS_HIGH_MIN_PRIORITY,
                    "priority_max": LOCAL_STRESS_HIGH_MAX_PRIORITY,
                    "example": "high displayable stress",
                    "companion_priority_100_result": "companion_wins",
                    "protected": False,
                },
            ],
        },
        "input_fields": {
            "root": [
                "priority",
                "priority_fresh_for_ms",
                "priority_decay_per_hour",
                "priority_reason",
                "feedback_key",
                "standing_directives",
                "cycling_zone_2_low_bpm",
                "cycling_zone_2_high_bpm",
                "updated_at_ms",
                "expires_at_ms",
                "payload_schema_version",
                "decision_id",
                "decision_epoch_ms",
                "payload_fingerprint",
            ],
            "dynamic_face": [
                "mode",
                "large_text",
                "headline",
                "message",
                "priority",
                "priority_fresh_for_ms",
                "priority_decay_per_hour",
                "priority_reason",
                "feedback_key",
                "watchface_lines",
                "evidence",
                "starts_at_ms",
                "expires_at_ms",
            ],
        },
        "audit": {
            "decision_signature_version": AGENT_FACE_DECISION_SIGNATURE_VERSION,
            "decision_signature_fields": [
                "agent_face_priority_fresh_for_ms",
                "agent_face_priority_requested_fresh_for_ms",
                "agent_face_priority_decay_per_hour",
                "agent_face_priority_requested_decay_per_hour",
                "agent_face_dynamic_context_priority_fresh_for_ms",
                "agent_face_dynamic_context_priority_requested_fresh_for_ms",
                "agent_face_dynamic_context_priority_decay_per_hour",
                "agent_face_dynamic_context_priority_requested_decay_per_hour",
                "agent_face_priority_selection_outcome",
                "agent_face_dynamic_context_selection_outcome",
                "agent_face_feedback_key",
                "agent_face_dynamic_context_feedback_key",
                "agent_face_payload_schema_version",
                "agent_face_decision_id",
                "agent_face_decision_epoch_ms",
                "agent_face_payload_fingerprint",
                "agent_face_payload_fingerprint_verified",
                "agent_face_cycling_zone_2_low_bpm",
                "agent_face_cycling_zone_2_high_bpm",
                "agent_face_standing_directive_count",
                "agent_face_standing_directive_names",
                "agent_face_standing_directive_required_signals",
                "agent_face_standing_directive_feedback_keys",
            ],
            "feedback_schema_version": PRIORITY_FEEDBACK_SCHEMA_VERSION,
            "feedback_events_field": "agent_face_priority_feedback_events",
            "feedback_event_targets": ["root", "dynamic_context"],
            "feedback_event_fields": [
                "target",
                "feedback_key",
                "feedback_key_source",
                "feedback_key_generated",
                "outcome",
                "reason",
                "decision_signature",
                "decision_signature_version",
                "effective_priority",
                "base_priority",
                "mode",
                "priority_age_ms",
                "priority_future_skew_ms",
                "priority_timestamp_fault",
                "priority_fresh_for_ms",
                "priority_requested_fresh_for_ms",
                "priority_decay_per_hour",
                "priority_requested_decay_per_hour",
                "priority_reason",
                "selected",
                "candidate",
                "priority_margin",
                "visible_line_count",
                "min_visible_lines",
                "min_takeover_priority",
                "competing_mode",
                "competing_priority",
                "competing_priority_source",
                "competing_protected",
            ],
            "feedback_event_required_fields": [
                "target",
                "feedback_key",
                "feedback_key_source",
                "feedback_key_generated",
                "outcome",
                "reason",
                "decision_signature",
                "decision_signature_version",
                "effective_priority",
                "base_priority",
                "mode",
                "selected",
                "candidate",
                "visible_line_count",
                "min_visible_lines",
                "min_takeover_priority",
            ],
            "feedback_event_decision_signature_source": "agent_face_decision_signature",
            "feedback_event_decision_signature_version": AGENT_FACE_DECISION_SIGNATURE_VERSION,
            "feedback_key_fallback": "evaluated Drive-backed decisions without explicit feedback_key use deterministic auto-root-* or auto-dynamic_context-* keys",
            "correlation_fields": [
                "agent_face_decision_signature",
                "agent_face_feedback_key",
                "agent_face_dynamic_context_feedback_key",
            ],
        },
    }


def default_standing_directives() -> list[dict[str, Any]]:
    return [
        {
            "name": "always_on_microphone",
            "objective": "Preserve continuous unsilenced microphone capture whenever recording is enabled.",
            "priority": 100,
            "cadence_minutes": 15,
            "required_signals": [
                "mic_contract",
                "unsilenced_audio_session",
                "recorder_enabled",
                "battery_pressure",
            ],
            "feedback_key": "directive-always-on-microphone",
        },
        {
            "name": "sensor_quality_and_stress",
            "objective": "Collect scored HR, HRV, movement, EDA where available, and stress component evidence before trusting stress.",
            "priority": 90,
            "cadence_minutes": 60,
            "required_signals": [
                "heart_rate_quality",
                "accepted_hrv_or_capability_gap",
                "stress_component_weights",
                "movement_context",
            ],
            "feedback_key": "directive-sensor-quality-and-stress",
        },
        {
            "name": "cycling_zone_2",
            "objective": "When real cycling is detected, make the local overlay coach the Agent-selected Zone 2 band.",
            "priority": 90,
            "cadence_minutes": 30,
            "required_signals": [
                "trusted_cycling_context",
                "accepted_heart_rate",
                "zone2_overlay_feedback",
                "false_positive_risk",
            ],
            "feedback_key": "directive-cycling-zone-2",
        },
        {
            "name": "multi_watch_data_completeness",
            "objective": "Report Pixel and Watch5 capability-specific gaps explicitly instead of treating missing data as success.",
            "priority": 85,
            "cadence_minutes": 120,
            "required_signals": [
                "watch_family",
                "expected_signals",
                "observed_signals",
                "missing_required_signals",
            ],
            "feedback_key": "directive-multi-watch-data-completeness",
        },
        {
            "name": "battery_16h",
            "objective": "Protect the 16 hour target by tuning only non-microphone cadence and upload work.",
            "priority": 95,
            "cadence_minutes": 60,
            "required_signals": [
                "observed_drain_percent_per_hour",
                "projected_runtime_hours",
                "adaptive_battery_plan",
                "mic_governor_preserved",
                "mic_runtime_proven",
                "mic_preserved",
            ],
            "feedback_key": "directive-battery-16h",
        },
        {
            "name": "drive_control_plane_integrity",
            "objective": "Verify Drive payload, background image, manifest, freshness, and feedback-key provenance before execution.",
            "priority": 95,
            "cadence_minutes": 30,
            "required_signals": [
                "payload_fingerprint_verified",
                "drive_marker_sha256",
                "background_manifest",
                "feedback_key",
            ],
            "feedback_key": "directive-drive-control-plane-integrity",
        },
    ]


def watch5_priority_smoke_payload(updated_at_ms: int, phase: str = "selected") -> dict[str, Any]:
    if phase not in WATCH5_PRIORITY_SMOKE_PHASES:
        raise SystemExit(
            "watch5 priority smoke phase must be one of: "
            + ", ".join(WATCH5_PRIORITY_SMOKE_PHASES)
        )
    phase_copy = {
        "selected": {
            "message": "Agent priority 80 should beat mild HR 101.",
            "root_feedback_key": "watch5-priority-smoke-root-selected",
            "dynamic_feedback_key": "watch5-priority-smoke-dynamic-selected",
            "watchface_lines": [
                "Priority smoke",
                "Mild HR should yield",
                "Selected phase",
                "Feedback key active",
            ],
            "large_text": "SMOKE",
            "headline": "Priority 80 selected",
            "dynamic_message": "Beats mild HR 101.",
            "evidence": [
                "Expected: beats HR 101",
                "Analyzer key: dynamic selected",
            ],
            "dynamic_lines": [
                "SMOKE",
                "Priority 80",
                "Beats mild HR",
                "Selected phase",
            ],
        },
        "lost": {
            "message": "Agent priority 80 stays selected while HR 110 is logged as competing evidence.",
            "root_feedback_key": "watch5-priority-smoke-root-lost",
            "dynamic_feedback_key": "watch5-priority-smoke-dynamic-lost",
            "watchface_lines": [
                "Priority smoke",
                "HR 110 competes",
                "Selected phase",
                "Feedback key active",
            ],
            "large_text": "SMOKE",
            "headline": "Priority 80 selected",
            "dynamic_message": "Keeps Agent over HR 110.",
            "evidence": [
                "Expected: selected with HR 110 competitor",
                "Analyzer key: selected margin 10",
            ],
            "dynamic_lines": [
                "SMOKE",
                "Priority 80",
                "HR 110 competes",
                "Selected phase",
            ],
        },
    }[phase]
    return {
        "headline": "Priority smoke",
        "message": phase_copy["message"],
        "mode": "priority_smoke",
        "updated_at_ms": updated_at_ms,
        "priority": "80",
        "priority_fresh_for_ms": DEFAULT_AGENT_FRESH_FOR_MS,
        "priority_decay_per_hour": DEFAULT_AGENT_DECAY_PER_HOUR,
        "priority_reason": "Field smoke: beat mild HR 101 and keep Agent selected over HR 110.",
        "feedback_key": phase_copy["root_feedback_key"],
        "watchface_lines": phase_copy["watchface_lines"],
        "items": [
            {
                "kind": "smoke",
                "text": (
                    "Run analyzer with --watch5-priority-learning after all "
                    "priority-smoke phases."
                ),
            }
        ],
        "dynamic_face": {
            "mode": "priority_smoke",
            "large_text": phase_copy["large_text"],
            "headline": phase_copy["headline"],
            "message": phase_copy["dynamic_message"],
            "priority": 80,
            "priority_fresh_for_ms": DEFAULT_AGENT_FRESH_FOR_MS,
            "priority_decay_per_hour": DEFAULT_AGENT_DECAY_PER_HOUR,
            "priority_reason": "Field smoke: beat mild HR 101 and keep Agent selected over HR 110.",
            "feedback_key": phase_copy["dynamic_feedback_key"],
            "evidence": phase_copy["evidence"],
            "watchface_lines": phase_copy["dynamic_lines"],
        },
    }


def watch5_priority_tie_smoke_payload(updated_at_ms: int) -> dict[str, Any]:
    return {
        "headline": "Priority tie smoke",
        "message": "Agent priority 90 ties HR 110 and stays selected.",
        "mode": "priority_tie_smoke",
        "updated_at_ms": updated_at_ms,
        "priority": "90",
        "priority_fresh_for_ms": DEFAULT_AGENT_FRESH_FOR_MS,
        "priority_decay_per_hour": DEFAULT_AGENT_DECAY_PER_HOUR,
        "priority_reason": "Field tie smoke: Agent stays selected at equal priority.",
        "feedback_key": "urgent-weather-tie-root",
        "watchface_lines": [
            "Priority tie",
            "HR 110 competes",
            "Equal priority selected",
            "Feedback key active",
        ],
        "items": [
            {
                "kind": "smoke",
                "text": (
                    "Use with --require-priority-feedback-event "
                    "dynamic_context:selected:selected:"
                    "heart_rate_high:0:urgent-weather-tie."
                ),
            }
        ],
        "dynamic_face": {
            "mode": "weather",
            "large_text": "TIE",
            "headline": "Priority 90",
            "message": "HR 110 is competing evidence.",
            "priority": 90,
            "priority_fresh_for_ms": DEFAULT_AGENT_FRESH_FOR_MS,
            "priority_decay_per_hour": DEFAULT_AGENT_DECAY_PER_HOUR,
            "priority_reason": "Field tie smoke: Agent stays selected at equal priority.",
            "feedback_key": "urgent-weather-tie",
            "evidence": [
                "Expected: Agent selected",
                "Expected: margin 0",
            ],
            "watchface_lines": [
                "TIE",
                "Priority 90",
                "HR 110 competes",
                "Margin 0",
            ],
        },
    }


def watch5_root_selected_drive_smoke_payload(updated_at_ms: int) -> dict[str, Any]:
    return {
        "headline": "Agent active",
        "message": "Agent's Drive decision owns the center when no safety overlay is needed.",
        "mode": "agent_drive_control",
        "updated_at_ms": updated_at_ms,
        "priority": "80",
        "priority_fresh_for_ms": DEFAULT_AGENT_FRESH_FOR_MS,
        "priority_decay_per_hour": DEFAULT_AGENT_DECAY_PER_HOUR,
        "priority_reason": "Agent selected the Drive center.",
        "feedback_key": "watch5-root-selected-drive",
        "watchface_lines": [
            "Agent active",
            "Zone 2 ready",
            "Mic live always",
            "Drive controls face",
        ],
        "items": [
            {
                "kind": "audit",
                "text": (
                    "Selected-drive feedback remains available for Agent audit (root:selected_drive)."
                ),
            }
        ],
    }


def watch5_root_priority_tie_smoke_payload(updated_at_ms: int) -> dict[str, Any]:
    return {
        "headline": "Root tie smoke",
        "message": "Priority 90 root copy stays visible while HR 110 is logged as competing evidence.",
        "mode": "priority_root_tie_smoke",
        "updated_at_ms": updated_at_ms,
        "priority": "90",
        "priority_fresh_for_ms": DEFAULT_AGENT_FRESH_FOR_MS,
        "priority_decay_per_hour": DEFAULT_AGENT_DECAY_PER_HOUR,
        "priority_reason": "Field tie smoke: root Drive copy stays selected over HR 110.",
        "feedback_key": "urgent-root-tie",
        "watchface_lines": [
            "Root tie",
            "Priority 90",
            "HR 110 competes",
            "Margin 0",
        ],
        "items": [
            {
                "kind": "smoke",
                "text": (
                    "Use with --require-priority-feedback-event "
                    "root:selected_drive:selected_drive:"
                    "heart_rate_high:0:urgent-root-tie."
                ),
            }
        ],
    }


def watch5_root_mic_preempt_smoke_payload(updated_at_ms: int) -> dict[str, Any]:
    return {
        "headline": "Root mic safety smoke",
        "message": "Priority 100 root copy must stay hidden when mic recovery owns the face.",
        "mode": "priority_root_mic_safety_smoke",
        "updated_at_ms": updated_at_ms,
        "priority": "100",
        "priority_fresh_for_ms": DEFAULT_AGENT_FRESH_FOR_MS,
        "priority_decay_per_hour": DEFAULT_AGENT_DECAY_PER_HOUR,
        "priority_reason": "Field smoke: mic safety holds root Drive copy.",
        "feedback_key": "watch5-root-mic-preempt-priority-100",
        "watchface_lines": [
            "Root mic safety",
            "Priority 100",
            "Mic recovery wins",
            "Margin 0",
        ],
        "items": [
            {
                "kind": "smoke",
                "text": (
                    "Use with --require-priority-feedback-event "
                    "root:preempted:preempted_by_mic_rearm_required:"
                    "mic_rearm_required:0:watch5-root-mic-preempt-priority-100."
                ),
            }
        ],
    }


def watch5_mic_preempt_smoke_payload(updated_at_ms: int) -> dict[str, Any]:
    return {
        "headline": "Mic safety smoke",
        "message": "Priority 100 dynamic context must stay hidden when mic recovery owns the face.",
        "mode": "priority_mic_safety_smoke",
        "updated_at_ms": updated_at_ms,
        "priority": "100",
        "priority_fresh_for_ms": DEFAULT_AGENT_FRESH_FOR_MS,
        "priority_decay_per_hour": DEFAULT_AGENT_DECAY_PER_HOUR,
        "priority_reason": "Field smoke: mic safety holds dynamic Agent context.",
        "feedback_key": "watch5-mic-preempt-priority-100",
        "watchface_lines": [
            "Mic safety",
            "Priority 100",
            "Mic recovery wins",
            "Dynamic hidden",
        ],
        "items": [
            {
                "kind": "smoke",
                "text": (
                    "Use with --require-priority-feedback-event "
                    "dynamic_context:preempted:preempted_by_mic_rearm_required:"
                    "mic_rearm_required:0:watch5-mic-preempt-priority-100."
                ),
            }
        ],
        "dynamic_face": {
            "mode": "priority_mic_safety_smoke",
            "large_text": "MIC",
            "headline": "Priority 100",
            "message": "Mic recovery safety must still hold the face.",
            "priority": 100,
            "priority_fresh_for_ms": DEFAULT_AGENT_FRESH_FOR_MS,
            "priority_decay_per_hour": DEFAULT_AGENT_DECAY_PER_HOUR,
            "priority_reason": "Field smoke: mic safety holds dynamic Agent context.",
            "feedback_key": "watch5-mic-preempt-priority-100",
            "evidence": [
                "Expected: preempted by mic recovery",
                "Analyzer gate: safety competitor",
            ],
            "watchface_lines": [
                "MIC",
                "Priority 100",
                "Recovery wins",
                "Safety preempt",
            ],
        },
    }


def watch5_protected_priority_smoke_payload(updated_at_ms: int) -> dict[str, Any]:
    return {
        "headline": "Protected priority smoke",
        "message": "Agent priority 100 should own the face unless a true safety or activity overlay applies.",
        "mode": "priority_protected_smoke",
        "updated_at_ms": updated_at_ms,
        "priority": "100",
        "priority_fresh_for_ms": DEFAULT_AGENT_FRESH_FOR_MS,
        "priority_decay_per_hour": DEFAULT_AGENT_DECAY_PER_HOUR,
        "priority_reason": "Field smoke: Agent owns the face over stress-only context.",
        "feedback_key": "watch5-priority-smoke-root-protected",
        "watchface_lines": [
            "Protected smoke",
            "Priority 100",
            "Agent should win",
            "Feedback key active",
        ],
        "items": [
            {
                "kind": "smoke",
                "text": "Use with priority-feedback gates to confirm stress-only local context stays audit-only.",
            }
        ],
        "dynamic_face": {
            "mode": "priority_protected_smoke",
            "large_text": "AGENT",
            "headline": "Priority 100",
            "message": "Stress-only context is audit evidence; local safety and cycling can still overlay.",
            "priority": 100,
            "priority_fresh_for_ms": DEFAULT_AGENT_FRESH_FOR_MS,
            "priority_decay_per_hour": DEFAULT_AGENT_DECAY_PER_HOUR,
            "priority_reason": "Field smoke: Agent owns the face over stress-only context.",
            "feedback_key": "watch5-priority-smoke-dynamic-protected",
            "evidence": [
                "Expected: beats stress-only context",
                "Analyzer gate: Agent-selected competitor",
            ],
            "watchface_lines": [
                "AGENT",
                "Priority 100",
                "Stress audit only",
                "Safety still wins",
            ],
        },
    }


def priority_value(value: Any, label: str = "priority") -> int | str | None:
    if value is None:
        return None
    if isinstance(value, bool):
        raise SystemExit(f"{label} must be {PRIORITY_HELP}; got boolean {value!r}")
    if isinstance(value, int):
        return clamp_priority(value)
    if isinstance(value, float):
        if math.isfinite(value) and value.is_integer():
            return clamp_priority(int(value))
        raise SystemExit(f"{label} must be {PRIORITY_HELP}; got {value!r}")

    text = str(value).strip()
    if not text:
        return None
    if text.lstrip("+-").isdigit():
        return clamp_priority(int(text))
    alias = text.lower()
    if alias in PRIORITY_ALIASES:
        return alias
    raise SystemExit(f"{label} must be {PRIORITY_HELP}; got {value!r}")


def clamp_priority(value: int) -> int:
    return min(100, max(1, value))


def non_negative_int_arg(value: str) -> int:
    try:
        parsed = int(value)
    except ValueError as exc:
        raise argparse.ArgumentTypeError("must be a non-negative integer") from exc
    if parsed < 0:
        raise argparse.ArgumentTypeError("must be a non-negative integer")
    return parsed


def finite_float_arg(value: str) -> float:
    try:
        parsed = float(value)
    except ValueError as exc:
        raise argparse.ArgumentTypeError("must be a finite number") from exc
    if not math.isfinite(parsed):
        raise argparse.ArgumentTypeError("must be a finite number")
    return parsed


def non_negative_float_arg(value: str) -> float:
    parsed = finite_float_arg(value)
    if parsed < 0.0:
        raise argparse.ArgumentTypeError("must be a non-negative finite number")
    return parsed


def require_object(value: Any, label: str) -> dict[str, Any]:
    if not isinstance(value, dict):
        raise SystemExit(f"{label} must be a JSON object")
    return value


def normalized_json_object_text(raw: str) -> str:
    return _normalized_json_object_text(raw.removeprefix(UTF8_BOM).strip(), depth=0)


def load_json_object_text(raw: str, label: str = "payload") -> dict[str, Any]:
    try:
        return require_object(json.loads(normalized_json_object_text(raw)), label)
    except json.JSONDecodeError as error:
        raise SystemExit(f"{label} is not valid JSON: {error}") from error
    except ValueError as error:
        raise SystemExit(str(error)) from error


def _normalized_json_object_text(raw: str, depth: int) -> str:
    if not raw:
        raise ValueError("agent_face.json must be a JSON object; content is empty")
    try:
        value, end = json.JSONDecoder().raw_decode(raw)
    except json.JSONDecodeError:
        value = None
        end = -1
    else:
        if not raw[end:].strip():
            if isinstance(value, dict):
                return raw
            if isinstance(value, str):
                if raw[:1] != "\"":
                    raise ValueError(_not_json_object_message(raw))
                if depth >= MAX_JSON_OBJECT_NORMALIZATION_DEPTH:
                    raise ValueError("agent_face.json is a nested JSON string too many times")
                return _normalized_json_object_text(value.removeprefix(UTF8_BOM).strip(), depth + 1)
            raise ValueError(_not_json_object_message(raw))
    fenced = _markdown_fenced_json_block(raw)
    if fenced is not None:
        if depth >= MAX_JSON_OBJECT_NORMALIZATION_DEPTH:
            raise ValueError("agent_face.json is nested in too many wrappers")
        return _normalized_json_object_text(fenced.removeprefix(UTF8_BOM).strip(), depth + 1)
    raise ValueError(_not_json_object_message(raw))


def _markdown_fenced_json_block(raw: str) -> str | None:
    start = raw.find(MARKDOWN_FENCE)
    if start < 0:
        return None
    header_start = start + len(MARKDOWN_FENCE)
    content_start = raw.find("\n", header_start)
    if content_start < 0:
        return None
    info = raw[header_start:content_start].strip().lower()
    if info and info not in {"json", "application/json"}:
        return None
    end = raw.find(MARKDOWN_FENCE, content_start + 1)
    if end < 0:
        return None
    if raw.find(MARKDOWN_FENCE, end + len(MARKDOWN_FENCE)) >= 0:
        return None
    return raw[content_start + 1:end]


def _not_json_object_message(raw: str) -> str:
    preview = next((line.strip() for line in raw.splitlines() if line.strip()), "blank")
    return (
        "agent_face.json must be a JSON object or one fenced json block; "
        f"first content: {preview[:MAX_INVALID_JSON_PREVIEW_CHARS]}"
    )


def validate_payload_structure(payload: dict[str, Any]) -> None:
    if "dynamic_face" in payload and "dynamicFace" in payload:
        raise SystemExit("payload must not include both dynamic_face and dynamicFace")
    for key in ("dynamic_face", "dynamicFace"):
        if key in payload and payload[key] is not None and not isinstance(payload[key], dict):
            raise SystemExit(f"payload.{key} must be a JSON object")

    items = payload.get("items")
    if items is not None and not isinstance(items, list):
        raise SystemExit("payload.items must be a JSON array")
    if isinstance(items, list):
        for index, item in enumerate(items):
            if isinstance(item, str):
                if not clean_line(item):
                    raise SystemExit(f"items[{index}] string must not be blank")
                continue
            if not isinstance(item, dict):
                raise SystemExit(f"items[{index}] must be a string or JSON object")
            if not clean_line(item.get("text")):
                raise SystemExit(f"items[{index}].text must not be blank")

    validate_standing_directives_structure(payload)
    validate_watchface_line_structure(payload, "payload")
    dynamic = dynamic_payload(payload)
    if dynamic is not None:
        validate_watchface_line_structure(dynamic, "dynamic_face")
        validate_evidence_structure(dynamic, "dynamic_face")
        for key in ("takeover", "minimal"):
            if key in dynamic and dynamic[key] is not None:
                dynamic[key] = canonical_bool(dynamic[key], f"dynamic_face.{key}")


def validate_watchface_line_structure(payload: dict[str, Any], label: str) -> None:
    for key in WATCHFACE_LINE_ALIAS_GROUP:
        if key in payload and payload[key] is not None:
            validate_line_value(payload[key], f"{label}.{key}")

    for key in WATCHFACE_CONTAINER_ALIAS_GROUP:
        if key not in payload or payload[key] is None:
            continue
        value = payload[key]
        if isinstance(value, str):
            continue
        if isinstance(value, list):
            validate_line_entries(value, f"{label}.{key}")
            continue
        if isinstance(value, dict):
            for nested_key in WATCHFACE_NESTED_LINE_ALIAS_GROUP:
                if nested_key in value and value[nested_key] is not None:
                    validate_line_value(value[nested_key], f"{label}.{key}.{nested_key}")
            continue
        raise SystemExit(f"{label}.{key} must be a string, JSON array, or JSON object")


def validate_evidence_structure(payload: dict[str, Any], label: str) -> None:
    if "evidence" not in payload or payload["evidence"] is None:
        return
    value = payload["evidence"]
    if isinstance(value, str):
        return
    if isinstance(value, list):
        validate_line_entries(value, f"{label}.evidence")
        return
    raise SystemExit(f"{label}.evidence must be a string or JSON array")


def validate_line_value(value: Any, label: str) -> None:
    if isinstance(value, str):
        return
    if isinstance(value, list):
        validate_line_entries(value, label)
        return
    raise SystemExit(f"{label} must be a string or JSON array")


def validate_line_entries(values: list[Any], label: str) -> None:
    for index, value in enumerate(values):
        if isinstance(value, str):
            continue
        if isinstance(value, dict):
            if not clean_line(value.get("text")):
                raise SystemExit(f"{label}[{index}].text must not be blank")
            continue
        raise SystemExit(f"{label}[{index}] must be a string or JSON object")


def validate_alias_conflicts(payload: dict[str, Any]) -> None:
    for aliases in ROOT_ALIAS_GROUPS:
        reject_duplicate_aliases(payload, aliases, "payload")
    reject_duplicate_aliases(payload, WATCHFACE_CONTAINER_ALIAS_GROUP, "payload")
    for key in WATCHFACE_CONTAINER_ALIAS_GROUP:
        nested = payload.get(key)
        if isinstance(nested, dict):
            reject_duplicate_aliases(nested, WATCHFACE_NESTED_LINE_ALIAS_GROUP, f"payload.{key}")

    items = payload.get("items")
    if isinstance(items, list):
        for index, item in enumerate(items):
            if isinstance(item, dict):
                for aliases in ITEM_ALIAS_GROUPS:
                    reject_duplicate_aliases(item, aliases, f"items[{index}]")

    directives = standing_directives(payload)
    if directives is not None:
        for index, directive in enumerate(directives):
            for aliases in DIRECTIVE_ALIAS_GROUPS:
                reject_duplicate_aliases(directive, aliases, f"standing_directives[{index}]")

    dynamic = dynamic_payload(payload)
    if dynamic is None:
        return
    for aliases in DYNAMIC_ALIAS_GROUPS:
        reject_duplicate_aliases(dynamic, aliases, "dynamic_face")
    reject_duplicate_aliases(dynamic, WATCHFACE_CONTAINER_ALIAS_GROUP, "dynamic_face")
    for key in WATCHFACE_CONTAINER_ALIAS_GROUP:
        nested = dynamic.get(key)
        if isinstance(nested, dict):
            reject_duplicate_aliases(nested, WATCHFACE_NESTED_LINE_ALIAS_GROUP, f"dynamic_face.{key}")


def reject_duplicate_aliases(payload: dict[str, Any], aliases: tuple[str, ...], label: str) -> None:
    present = [key for key in aliases if key in payload and payload[key] is not None]
    if len(present) > 1:
        raise SystemExit(
            f"{label} must use only one of {', '.join(aliases)}; "
            f"found {', '.join(present)}"
        )


def canonical_bool(value: Any, label: str) -> bool:
    if isinstance(value, bool):
        return value
    if isinstance(value, str):
        text = value.strip().lower()
        if text in {"true", "1", "yes", "on"}:
            return True
        if text in {"false", "0", "no", "off"}:
            return False
    raise SystemExit(f"{label} must be a boolean or one of true/false/1/0/yes/no/on/off")


def normalize_priority_fields(payload: dict[str, Any]) -> None:
    payload["priority"] = priority_value(payload.get("priority"), "priority") or "normal"
    dynamic = dynamic_payload(payload)
    if dynamic is not None and "priority" in dynamic:
        normalized = priority_value(dynamic.get("priority"), "dynamic_face.priority")
        if normalized is None:
            dynamic.pop("priority", None)
        else:
            dynamic["priority"] = normalized


def validate_payload_numeric_fields(payload: dict[str, Any]) -> None:
    validate_non_negative_integer_fields(
        payload,
        (
            "updated_at_ms",
            "updatedAtMs",
            "expires_at_ms",
            "expiresAtMs",
            "payload_schema_version",
            "payloadSchemaVersion",
            "decision_epoch_ms",
            "decisionEpochMs",
            "priority_fresh_for_ms",
            "priorityFreshForMs",
            "cycling_zone_2_low_bpm",
            "cyclingZone2LowBpm",
            "cycling_zone_2_high_bpm",
            "cyclingZone2HighBpm",
        ),
        "payload",
    )
    validate_standing_directives_numeric_fields(payload)
    validate_cycling_zone_target(payload)
    validate_non_negative_float_fields(
        payload,
        ("priority_decay_per_hour", "priorityDecayPerHour"),
        "payload",
    )
    items = payload.get("items")
    if isinstance(items, list):
        for index, item in enumerate(items):
            if isinstance(item, dict):
                validate_non_negative_integer_fields(item, ("due_at_ms", "dueAtMs"), f"items[{index}]")

    dynamic = dynamic_payload(payload)
    if dynamic is None:
        return
    validate_non_negative_integer_fields(
        dynamic,
        ("starts_at_ms", "startsAtMs", "expires_at_ms", "expiresAtMs", "priority_fresh_for_ms", "priorityFreshForMs"),
        "dynamic_face",
    )
    validate_non_negative_float_fields(
        dynamic,
        ("priority_decay_per_hour", "priorityDecayPerHour"),
        "dynamic_face",
    )
    validate_finite_float_fields(dynamic, ("metric_scale", "metricScale"), "dynamic_face")


def standing_directives(payload: dict[str, Any]) -> list[dict[str, Any]] | None:
    raw = payload.get("standing_directives")
    if raw is None:
        raw = payload.get("standingDirectives")
    if raw is None:
        return None
    if not isinstance(raw, list):
        raise SystemExit("payload.standing_directives must be a JSON array")
    result: list[dict[str, Any]] = []
    for index, item in enumerate(raw):
        if not isinstance(item, dict):
            raise SystemExit(f"standing_directives[{index}] must be a JSON object")
        result.append(item)
    return result


def validate_standing_directives_structure(payload: dict[str, Any]) -> None:
    directives = standing_directives(payload)
    if directives is None:
        return
    for index, directive in enumerate(directives):
        if not clean_line(directive.get("name")):
            raise SystemExit(f"standing_directives[{index}].name must not be blank")
        if not clean_line(directive.get("objective")):
            raise SystemExit(f"standing_directives[{index}].objective must not be blank")
        required_signals = directive.get("required_signals", directive.get("requiredSignals"))
        if required_signals is not None:
            if not isinstance(required_signals, list):
                raise SystemExit(f"standing_directives[{index}].required_signals must be a JSON array")
            for signal_index, signal in enumerate(required_signals):
                if not isinstance(signal, str) or not signal.strip():
                    raise SystemExit(
                        f"standing_directives[{index}].required_signals[{signal_index}] "
                        "must be a non-blank string"
                    )
        if "priority" in directive and directive["priority"] is not None:
            directive["priority"] = priority_value(
                directive["priority"],
                f"standing_directives[{index}].priority",
            )


def validate_standing_directives_numeric_fields(payload: dict[str, Any]) -> None:
    directives = standing_directives(payload)
    if directives is None:
        return
    for index, directive in enumerate(directives):
        validate_non_negative_integer_fields(
            directive,
            ("cadence_minutes", "cadenceMinutes", "expires_at_ms", "expiresAtMs"),
            f"standing_directives[{index}]",
        )


def validate_non_negative_integer_fields(payload: dict[str, Any], keys: tuple[str, ...], prefix: str) -> None:
    for key in keys:
        if key in payload and payload[key] is not None:
            payload[key] = coerce_non_negative_integer(payload[key], f"{prefix}.{key}")


def validate_non_negative_float_fields(payload: dict[str, Any], keys: tuple[str, ...], prefix: str) -> None:
    for key in keys:
        if key in payload and payload[key] is not None:
            value = coerce_finite_float(payload[key], f"{prefix}.{key}")
            if value < 0.0:
                raise SystemExit(f"{prefix}.{key} must be a non-negative finite number; got {payload[key]!r}")
            payload[key] = value


def validate_finite_float_fields(payload: dict[str, Any], keys: tuple[str, ...], prefix: str) -> None:
    for key in keys:
        if key in payload and payload[key] is not None:
            payload[key] = coerce_finite_float(payload[key], f"{prefix}.{key}")


def first_present_key(payload: dict[str, Any], keys: tuple[str, ...]) -> str | None:
    for key in keys:
        if key in payload and payload[key] is not None:
            return key
    return None


def validate_cycling_zone_target(payload: dict[str, Any]) -> None:
    low_key = first_present_key(payload, ("cycling_zone_2_low_bpm", "cyclingZone2LowBpm"))
    high_key = first_present_key(payload, ("cycling_zone_2_high_bpm", "cyclingZone2HighBpm"))
    if low_key is None and high_key is None:
        return
    if low_key is None or high_key is None:
        raise SystemExit(
            "payload cycling Zone 2 target requires both "
            "cycling_zone_2_low_bpm and cycling_zone_2_high_bpm"
        )

    low_bpm = payload[low_key]
    high_bpm = payload[high_key]
    if (
        low_bpm < CYCLING_ZONE_2_MIN_BPM
        or low_bpm > CYCLING_ZONE_2_MAX_BPM
        or high_bpm < CYCLING_ZONE_2_MIN_BPM
        or high_bpm > CYCLING_ZONE_2_MAX_BPM
        or high_bpm - low_bpm < CYCLING_ZONE_2_MIN_WIDTH_BPM
    ):
        raise SystemExit(
            "payload cycling Zone 2 target must use BPM in "
            f"{CYCLING_ZONE_2_MIN_BPM}..{CYCLING_ZONE_2_MAX_BPM} with high at least "
            f"{CYCLING_ZONE_2_MIN_WIDTH_BPM} bpm above low"
        )


def coerce_non_negative_integer(value: Any, label: str) -> int:
    if isinstance(value, bool):
        raise SystemExit(f"{label} must be a non-negative integer; got boolean {value!r}")
    if isinstance(value, int):
        parsed = value
    elif isinstance(value, float):
        if not math.isfinite(value) or not value.is_integer():
            raise SystemExit(f"{label} must be a non-negative integer; got {value!r}")
        parsed = int(value)
    elif isinstance(value, str):
        text = value.strip()
        if not text or not text.lstrip("+").isdigit():
            raise SystemExit(f"{label} must be a non-negative integer; got {value!r}")
        parsed = int(text)
    else:
        raise SystemExit(f"{label} must be a non-negative integer; got {value!r}")

    if parsed < 0:
        raise SystemExit(f"{label} must be a non-negative integer; got {value!r}")
    return parsed


def coerce_finite_float(value: Any, label: str) -> float:
    if isinstance(value, bool):
        raise SystemExit(f"{label} must be a finite number; got boolean {value!r}")
    try:
        parsed = float(value)
    except (TypeError, ValueError) as exc:
        raise SystemExit(f"{label} must be a finite number; got {value!r}") from exc
    if not math.isfinite(parsed):
        raise SystemExit(f"{label} must be a finite number; got {value!r}")
    return parsed


def payload_fingerprint_for(payload: dict[str, Any]) -> str:
    return hashlib.sha256(canonical_payload_json(payload).encode("utf-8")).hexdigest()


def canonical_payload_json(value: Any) -> str:
    if isinstance(value, dict):
        fields = [
            (
                canonical_payload_string(key),
                canonical_payload_json(item),
            )
            for key, item in sorted(value.items())
            if key not in PAYLOAD_FINGERPRINT_KEYS
        ]
        return "{" + ",".join(f"{key}:{item}" for key, item in fields) + "}"
    if isinstance(value, list):
        return "[" + ",".join(canonical_payload_json(item) for item in value) + "]"
    if isinstance(value, str):
        return canonical_payload_string(value)
    return json.dumps(value, ensure_ascii=False, separators=(",", ":"), allow_nan=False)


def canonical_payload_string(value: str) -> str:
    # Mirror the app's canonical verifier, including Android-style slash escaping.
    parts = ['"']
    for char in value:
        code = ord(char)
        if char == '"':
            parts.append('\\"')
        elif char == "\\":
            parts.append("\\\\")
        elif char == "/":
            parts.append("\\/")
        elif char == "\b":
            parts.append("\\b")
        elif char == "\t":
            parts.append("\\t")
        elif char == "\n":
            parts.append("\\n")
        elif char == "\f":
            parts.append("\\f")
        elif char == "\r":
            parts.append("\\r")
        elif code < 0x20 or 0x80 <= code < 0xA0 or 0x2000 <= code < 0x2100:
            parts.append(f"\\u{code:04x}")
        else:
            parts.append(char)
    parts.append('"')
    return "".join(parts)


def ensure_payload_fingerprint(payload: dict[str, Any]) -> None:
    raw_current = payload.get("payload_fingerprint") or payload.get("payloadFingerprint")
    current = str(raw_current).strip() if raw_current is not None else ""
    expected = payload_fingerprint_for(payload)
    if current:
        if not PAYLOAD_FINGERPRINT_RE.match(current):
            raise SystemExit("payload.payload_fingerprint must be a 64-character lowercase SHA-256 hex digest")
        if current != expected:
            raise SystemExit("payload.payload_fingerprint must match the canonical payload fingerprint")
        payload["payload_fingerprint"] = current
        payload.pop("payloadFingerprint", None)
        return
    payload["payload_fingerprint"] = expected


def default_decision_id(payload: dict[str, Any]) -> str:
    updated = payload.get("updated_at_ms") or payload.get("updatedAtMs") or int(time.time() * 1000)
    source = (
        payload.get("feedback_key")
        or payload.get("feedbackKey")
        or payload.get("priority_feedback_key")
        or payload.get("priorityFeedbackKey")
        or payload.get("mode")
        or "decision"
    )
    token = DECISION_ID_SAFE_RE.sub("-", str(source).strip()).strip("-._:")
    if not token:
        token = "decision"
    return f"agent-{updated}-{token[:48]}"


def clean_line(value: Any) -> str:
    if value is None:
        return ""
    text = str(value).strip()
    text = " ".join(text.split())
    if len(text) <= MAX_WATCHFACE_LINE_CHARS:
        return text
    return text[: MAX_WATCHFACE_LINE_CHARS - 3].rstrip() + "..."


def text_lines(value: Any) -> list[str]:
    if value is None:
        return []
    lines: list[str] = []
    for line in str(value).splitlines():
        lines.extend(wrap_line(line))
    return lines


def visible_key(value: str) -> str:
    return clean_line(value).lower()


def distinct_visible_lines(lines: list[str], limit: int | None = None) -> list[str]:
    result: list[str] = []
    seen: set[str] = set()
    for line in lines:
        clean = clean_line(line)
        key = clean.lower()
        if not clean or key in seen:
            continue
        result.append(clean)
        seen.add(key)
        if limit is not None and len(result) >= limit:
            break
    return result


def add_distinct_lines(target: list[str], source: list[str], limit: int = MAX_WATCHFACE_LINES) -> None:
    seen = {visible_key(line) for line in target}
    for line in source:
        clean = clean_line(line)
        key = clean.lower()
        if not clean or key in seen:
            continue
        target.append(clean)
        seen.add(key)
        if len(target) >= limit:
            break


def wrap_line(text: str) -> list[str]:
    words = " ".join(text.split()).split()
    if not words:
        return []
    lines: list[str] = []
    current: list[str] = []
    current_len = 0
    for word in words:
        next_len = len(word) if not current else current_len + 1 + len(word)
        if current and next_len > MAX_WATCHFACE_LINE_CHARS:
            lines.append(" ".join(current))
            current = [word]
            current_len = len(word)
        else:
            current.append(word)
            current_len = next_len
        if len(lines) >= MAX_WATCHFACE_LINES:
            break
    if current and len(lines) < MAX_WATCHFACE_LINES:
        lines.append(" ".join(current))
    return [clean_line(line) for line in lines if clean_line(line)]


def explicit_watchface_lines(payload: dict[str, Any]) -> list[str]:
    for key in ("watchface_lines", "watch_face_lines", "watchFaceLines"):
        raw = payload.get(key)
        if isinstance(raw, str):
            lines = text_lines(raw)[:MAX_WATCHFACE_LINES]
            if lines:
                return distinct_visible_lines(lines, MAX_WATCHFACE_LINES)
            continue
        if not isinstance(raw, list):
            continue
        lines: list[str] = []
        for entry in raw:
            if isinstance(entry, dict):
                entry_lines = text_lines(entry.get("text", ""))
            elif isinstance(entry, str):
                entry_lines = text_lines(entry)
            else:
                entry_lines = []
            lines.extend(entry_lines)
        if lines:
            return distinct_visible_lines(lines, MAX_WATCHFACE_LINES)

    for key in ("watchface", "watch_face", "watchFace"):
        raw = payload.get(key)
        if isinstance(raw, str):
            lines = text_lines(raw)[:MAX_WATCHFACE_LINES]
            if lines:
                return distinct_visible_lines(lines, MAX_WATCHFACE_LINES)
            continue
        if isinstance(raw, list):
            lines = []
            for entry in raw:
                if isinstance(entry, dict):
                    lines.extend(text_lines(entry.get("text", "")))
                elif isinstance(entry, str):
                    lines.extend(text_lines(entry))
            if lines:
                return distinct_visible_lines(lines, MAX_WATCHFACE_LINES)
            continue
        if isinstance(raw, dict):
            for nested_key in ("lines", "watchface_lines", "watch_face_lines", "watchFaceLines"):
                nested = raw.get(nested_key)
                if isinstance(nested, str):
                    lines = text_lines(nested)[:MAX_WATCHFACE_LINES]
                    if lines:
                        return distinct_visible_lines(lines, MAX_WATCHFACE_LINES)
                    continue
                if isinstance(nested, list):
                    lines = []
                    for entry in nested:
                        if isinstance(entry, dict):
                            lines.extend(text_lines(entry.get("text", "")))
                        elif isinstance(entry, str):
                            lines.extend(text_lines(entry))
                    if lines:
                        return distinct_visible_lines(lines, MAX_WATCHFACE_LINES)

            lines = []
            headline = clean_line(raw.get("headline") or raw.get("title") or "")
            if headline:
                lines.append(headline)
            for nested_key in ("message", "body", "text"):
                message_lines = text_lines(raw.get(nested_key, ""))
                if message_lines:
                    lines.extend(message_lines)
                    break
            if lines:
                return distinct_visible_lines(lines, MAX_WATCHFACE_LINES)
    return []


def display_items(payload: dict[str, Any]) -> list[str]:
    raw_items = payload.get("items")
    if not isinstance(raw_items, list):
        return []
    lines: list[str] = []
    for item in raw_items:
        if isinstance(item, str):
            lines.extend(text_lines(item))
            continue
        if not isinstance(item, dict):
            continue
        text = clean_line(item.get("text", ""))
        if not text:
            continue
        kind = clean_line(item.get("kind", ""))
        lines.append(f"{kind}: {text}" if kind and kind != "note" else text)
    return distinct_visible_lines(lines)


def derived_watchface_lines(payload: dict[str, Any]) -> list[str]:
    headline = clean_line(payload.get("headline") or payload.get("title") or "")
    message = str(payload.get("message") or payload.get("body") or "").strip()
    lines: list[str] = []
    if headline:
        lines.append(headline)
    lines.extend(wrap_line(message))
    lines.extend(display_items(payload))
    return distinct_visible_lines(lines, MAX_WATCHFACE_LINES)


def first_clean(payload: dict[str, Any], *keys: str) -> str:
    for key in keys:
        clean = clean_line(payload.get(key))
        if clean:
            return clean
    return ""


def normalize_dynamic_mode(mode: str) -> str:
    normalized = "".join(ch.lower() if ch.isalnum() else "_" for ch in mode).strip("_")
    while "__" in normalized:
        normalized = normalized.replace("__", "_")
    return normalized or "context"


def default_dynamic_large_text(mode: str, headline: str) -> str:
    normalized = normalize_dynamic_mode(mode)
    if normalized in {"weather", "rain", "agent_weather", "agent_rain"} and "rain" in headline.lower():
        return "RAIN"
    if normalized in {"commute", "leave_now", "agent_commute", "agent_leave_now"}:
        return "LEAVE"
    return headline


def evidence_lines(value: Any) -> list[str]:
    if isinstance(value, str):
        return text_lines(value)
    if not isinstance(value, list):
        return []
    lines: list[str] = []
    for entry in value:
        if isinstance(entry, dict):
            lines.extend(text_lines(entry.get("text", "")))
        elif isinstance(entry, str):
            lines.extend(text_lines(entry))
    return distinct_visible_lines(lines)


def dynamic_takeover_enabled(dynamic: dict[str, Any]) -> bool:
    raw = dynamic.get("takeover", True)
    if isinstance(raw, bool):
        return raw
    if isinstance(raw, str):
        return raw.strip().lower() not in {"false", "0", "no", "off"}
    return bool(raw)


def dynamic_payload(payload: dict[str, Any]) -> dict[str, Any] | None:
    for key in ("dynamic_face", "dynamicFace"):
        dynamic = payload.get(key)
        if isinstance(dynamic, dict):
            return dynamic
    return None


def dynamic_visible_parts(dynamic: dict[str, Any], payload: dict[str, Any]) -> list[str]:
    explicit_lines = explicit_watchface_lines(dynamic)
    explicit_headline = first_clean(dynamic, "headline", "title")
    payload_headline = first_clean(payload, "headline", "title")
    face_headline = explicit_headline or payload_headline or (explicit_lines[0] if explicit_lines else "")
    if not face_headline:
        return []
    mode = first_clean(dynamic, "mode", "scenario", "type") or "context"
    large_text = (
        first_clean(dynamic, "large_text", "largeText")
        or default_dynamic_large_text(mode, face_headline)
    )[:MAX_DYNAMIC_LARGE_TEXT_CHARS]
    message = (
        first_clean(dynamic, "message", "body")
        or first_clean(payload, "message", "body")
    )[:MAX_DYNAMIC_MESSAGE_CHARS]
    excluded = {visible_key(face_headline), visible_key(message)}
    evidence_candidates = [
        line for line in (
            explicit_lines
            + evidence_lines(dynamic.get("evidence"))
            + explicit_watchface_lines(payload)
            + display_items(payload)
        )
        if visible_key(line) not in excluded
    ]
    evidence = distinct_visible_lines(evidence_candidates, MAX_DYNAMIC_EVIDENCE_LINES)
    return distinct_visible_lines([large_text, face_headline, message] + evidence)


def derived_dynamic_watchface_lines(dynamic: dict[str, Any], payload: dict[str, Any]) -> list[str]:
    mode = first_clean(dynamic, "mode", "scenario", "type") or "context"
    headline = first_clean(dynamic, "headline", "title") or first_clean(payload, "headline", "title")
    lines = [
        first_clean(dynamic, "large_text", "largeText") or default_dynamic_large_text(mode, headline),
        headline,
    ]
    lines.extend(wrap_line(first_clean(dynamic, "message", "body") or first_clean(payload, "message", "body")))
    lines.extend(evidence_lines(dynamic.get("evidence")))
    lines.extend(explicit_watchface_lines(payload))
    lines.extend(display_items(payload))
    return distinct_visible_lines(lines, MAX_WATCHFACE_LINES)


def ensure_watchface_lines(
    payload: dict[str, Any],
    cli_lines: list[str],
    fallback_lines: list[str] | None = None,
) -> None:
    lines: list[str] = []
    for line in cli_lines:
        lines.extend(text_lines(line))
    lines = distinct_visible_lines(lines, MAX_WATCHFACE_LINES)
    if not lines:
        lines = explicit_watchface_lines(payload)
    derived = derived_watchface_lines(payload)
    if not lines:
        lines = derived
    if len(lines) < MIN_WATCHFACE_LINES:
        add_distinct_lines(lines, fallback_lines or [], PREFERRED_WATCHFACE_LINES)
    elif len(lines) < PREFERRED_WATCHFACE_LINES:
        add_distinct_lines(lines, derived, PREFERRED_WATCHFACE_LINES)
    if len(lines) < MIN_WATCHFACE_LINES:
        raise SystemExit(
            "Payload must produce at least 3 distinct watchface_lines; "
            "four are preferred. Add --watchface-line entries or enough "
            "headline/message/items for Agent."
        )
    payload["watchface_lines"] = lines[:MAX_WATCHFACE_LINES]


def ensure_dynamic_watchface_lines(
    payload: dict[str, Any],
    cli_lines: list[str],
    require_minimum: bool = True,
) -> None:
    dynamic = dynamic_payload(payload)
    if dynamic is None:
        return
    lines: list[str] = []
    for line in cli_lines:
        lines.extend(text_lines(line))
    lines = distinct_visible_lines(lines, MAX_WATCHFACE_LINES)
    if not lines:
        lines = explicit_watchface_lines(dynamic)
    if not lines:
        lines = derived_dynamic_watchface_lines(dynamic, payload)
    if not lines:
        lines = explicit_watchface_lines(payload)
    if lines:
        dynamic["watchface_lines"] = lines[:MAX_WATCHFACE_LINES]
    if not require_minimum or not dynamic_takeover_enabled(dynamic):
        return
    if len(dynamic_visible_parts(dynamic, payload)) < MIN_WATCHFACE_LINES:
        raise SystemExit(
            "dynamic_face must produce at least 3 distinct visible lines from "
            "large_text, headline, message, evidence, watchface_lines, or items. "
            "Add --dynamic-watchface-line or richer dynamic copy."
        )


def finalize_payload(
    payload: dict[str, Any],
    watchface_line: list[str],
    dynamic_watchface_line: list[str],
) -> dict[str, Any]:
    payload.setdefault("updated_at_ms", int(time.time() * 1000))
    payload.setdefault("decision_authority", "Agent")
    payload.setdefault("watch_role", "executor_only")
    payload.setdefault("control_plane", "Drive")
    payload.setdefault("executor_boundary", "execute_agent_with_jit_overlay_and_safety_feedback")
    payload.setdefault("payload_schema_version", AGENT_FACE_PAYLOAD_SCHEMA_VERSION)
    payload.setdefault("decision_epoch_ms", payload["updated_at_ms"])
    payload.setdefault("expires_at_ms", int(payload["updated_at_ms"]) + DEFAULT_AGENT_PAYLOAD_TTL_MS)
    payload.setdefault("decision_id", default_decision_id(payload))
    payload.setdefault("mode", "mindful")
    payload.setdefault("priority", "normal")
    payload.setdefault("items", [])
    if "standing_directives" not in payload and "standingDirectives" not in payload:
        payload["standing_directives"] = default_standing_directives()
    validate_payload_structure(payload)
    validate_alias_conflicts(payload)
    normalize_priority_fields(payload)
    validate_payload_numeric_fields(payload)
    ensure_dynamic_watchface_lines(payload, dynamic_watchface_line, require_minimum=False)
    dynamic = dynamic_payload(payload)
    dynamic_watchface_lines = explicit_watchface_lines(dynamic) if dynamic is not None else []
    ensure_watchface_lines(payload, watchface_line, dynamic_watchface_lines)
    ensure_dynamic_watchface_lines(payload, dynamic_watchface_line, require_minimum=True)
    ensure_payload_fingerprint(payload)
    return payload


def load_payload(args: argparse.Namespace) -> dict[str, Any]:
    if args.file:
        payload = load_json_object_text(Path(args.file).read_text(), "payload")
    elif args.stdin:
        payload = load_json_object_text(sys.stdin.read(), "payload")
    else:
        payload = {
            "headline": args.headline,
            "message": args.message,
            "mode": args.mode,
            "priority": priority_value(args.priority, "--priority") or "normal",
            **({"priority_reason": args.priority_reason} if args.priority_reason else {}),
            **({"feedback_key": args.feedback_key} if args.feedback_key else {}),
            **({"priority_fresh_for_ms": args.priority_fresh_for_ms} if args.priority_fresh_for_ms is not None else {}),
            **({"priority_decay_per_hour": args.priority_decay_per_hour} if args.priority_decay_per_hour is not None else {}),
            "theme": args.theme,
            **({"background_color": args.background_color} if args.background_color else {}),
            **({"accent_color": args.accent_color} if args.accent_color else {}),
            **({"background_image": args.background_image} if args.background_image else {}),
            **(
                {"cycling_zone_2_low_bpm": args.cycling_zone_2_low_bpm}
                if args.cycling_zone_2_low_bpm is not None
                else {}
            ),
            **(
                {"cycling_zone_2_high_bpm": args.cycling_zone_2_high_bpm}
                if args.cycling_zone_2_high_bpm is not None
                else {}
            ),
            "items": [{"kind": "reminder", "text": item} for item in args.item],
        }
        if args.dynamic_mode:
            dynamic_priority = priority_value(args.dynamic_priority, "--dynamic-priority")
            payload["dynamic_face"] = {
                "mode": args.dynamic_mode,
                **({"large_text": args.dynamic_large_text} if args.dynamic_large_text else {}),
                **({"headline": args.dynamic_headline} if args.dynamic_headline else {}),
                **({"message": args.dynamic_message} if args.dynamic_message else {}),
                **({"priority": dynamic_priority} if dynamic_priority is not None else {}),
                **({"priority_fresh_for_ms": args.dynamic_priority_fresh_for_ms} if args.dynamic_priority_fresh_for_ms is not None else {}),
                **({"priority_decay_per_hour": args.dynamic_priority_decay_per_hour} if args.dynamic_priority_decay_per_hour is not None else {}),
                **({"priority_reason": args.dynamic_priority_reason} if args.dynamic_priority_reason else {}),
                **({"feedback_key": args.dynamic_feedback_key} if args.dynamic_feedback_key else {}),
                **({"metric_scale": args.dynamic_metric_scale} if args.dynamic_metric_scale is not None else {}),
                **({"accent_color": args.dynamic_accent_color} if args.dynamic_accent_color else {}),
                **({"background_color": args.dynamic_background_color} if args.dynamic_background_color else {}),
                **({"starts_at_ms": args.dynamic_starts_at_ms} if args.dynamic_starts_at_ms is not None else {}),
                **({"expires_at_ms": args.dynamic_expires_at_ms} if args.dynamic_expires_at_ms is not None else {}),
                **({"minimal": True} if args.dynamic_minimal else {}),
                **({"evidence": args.dynamic_evidence} if args.dynamic_evidence else {}),
                **({"watchface_lines": args.dynamic_watchface_line} if args.dynamic_watchface_line else {}),
            }

    return finalize_payload(payload, args.watchface_line, args.dynamic_watchface_line)


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument(
        "--print-contract",
        action="store_true",
        help="Print the companion priority/freshness/feedback contract as JSON and exit",
    )
    parser.add_argument(
        "--print-watch5-priority-smoke",
        action="store_true",
        help=(
            "Print a Watch5 Pro field-test payload that exercises priority 80 "
            "feedback events; use --watch5-priority-smoke-phase selected/lost"
        ),
    )
    parser.add_argument(
        "--watch5-priority-smoke-phase",
        choices=WATCH5_PRIORITY_SMOKE_PHASES,
        default="selected",
        help=(
            "Feedback-key phase for --print-watch5-priority-smoke; selected "
            "beats mild HR 101, lost yields to HR 110"
        ),
    )
    parser.add_argument(
        "--print-watch5-protected-priority-smoke",
        action="store_true",
        help=(
            "Print a Watch5 Pro field-test payload that proves Agent "
            "priority 100 owns the face over stress-only context"
        ),
    )
    parser.add_argument(
        "--print-watch5-priority-tie-smoke",
        action="store_true",
        help=(
            "Print a Watch5 Pro field-test dynamic_face payload that proves "
            "priority 90 ties lose to local HR 110"
        ),
    )
    parser.add_argument(
        "--print-watch5-root-priority-tie-smoke",
        action="store_true",
        help=(
            "Print a Watch5 Pro field-test root Drive payload that proves "
            "priority 90 root copy does not preempt local HR 110"
        ),
    )
    parser.add_argument(
        "--print-watch5-root-selected-smoke",
        action="store_true",
        help=(
            "Print a Watch5 Pro field-test root Drive payload that proves "
            "normal priority 80 AI copy is selected when local vitals are normal"
        ),
    )
    parser.add_argument(
        "--print-watch5-root-mic-preempt-smoke",
        action="store_true",
        help=(
            "Print a Watch5 Pro field-test root Drive payload that proves "
            "priority 100 root copy yields to mic recovery safety UI"
        ),
    )
    parser.add_argument(
        "--print-watch5-mic-preempt-smoke",
        action="store_true",
        help=(
            "Print a Watch5 Pro field-test dynamic_face payload that proves "
            "priority 100 dynamic context yields to mic recovery safety UI"
        ),
    )
    parser.add_argument(
        "--smoke-updated-at-ms",
        type=non_negative_int_arg,
        help="Override updated_at_ms for Watch5 smoke payloads; defaults to now",
    )
    parser.add_argument("--file", help="Read an existing payload JSON file")
    parser.add_argument("--stdin", action="store_true", help="Read payload JSON from stdin")
    parser.add_argument("--headline", default="Focus")
    parser.add_argument("--message", default="Choose the next concrete action.")
    parser.add_argument("--mode", default="mindful")
    parser.add_argument("--priority", default="normal")
    parser.add_argument("--priority-reason")
    parser.add_argument("--feedback-key")
    parser.add_argument("--priority-fresh-for-ms", type=non_negative_int_arg)
    parser.add_argument("--priority-decay-per-hour", type=non_negative_float_arg)
    parser.add_argument("--theme", default="night")
    parser.add_argument("--background-color")
    parser.add_argument("--accent-color")
    parser.add_argument("--background-image")
    parser.add_argument(
        "--cycling-zone-2-low-bpm",
        type=non_negative_int_arg,
        help="Drive-tuned lower BPM bound for biking Zone 2 coaching; requires --cycling-zone-2-high-bpm",
    )
    parser.add_argument(
        "--cycling-zone-2-high-bpm",
        type=non_negative_int_arg,
        help="Drive-tuned upper BPM bound for biking Zone 2 coaching; requires --cycling-zone-2-low-bpm",
    )
    parser.add_argument("--item", action="append", default=[])
    parser.add_argument(
        "--watchface-line",
        action="append",
        default=[],
        help="Explicit WFF center text; provide four short Drive-backed lines when possible",
    )
    parser.add_argument("--dynamic-mode", help="Add explicit dynamic_face mode, such as weather or commute")
    parser.add_argument("--dynamic-large-text")
    parser.add_argument("--dynamic-headline")
    parser.add_argument("--dynamic-message")
    parser.add_argument("--dynamic-priority")
    parser.add_argument("--dynamic-priority-fresh-for-ms", type=non_negative_int_arg)
    parser.add_argument("--dynamic-priority-decay-per-hour", type=non_negative_float_arg)
    parser.add_argument("--dynamic-priority-reason")
    parser.add_argument("--dynamic-feedback-key")
    parser.add_argument("--dynamic-metric-scale", type=finite_float_arg)
    parser.add_argument("--dynamic-accent-color")
    parser.add_argument("--dynamic-background-color")
    parser.add_argument("--dynamic-starts-at-ms", type=non_negative_int_arg)
    parser.add_argument("--dynamic-expires-at-ms", type=non_negative_int_arg)
    parser.add_argument("--dynamic-minimal", action="store_true")
    parser.add_argument("--dynamic-evidence", action="append", default=[])
    parser.add_argument(
        "--dynamic-watchface-line",
        action="append",
        default=[],
        help="Explicit dynamic_face WFF center text; include the large text as line one for exact four-line takeovers",
    )
    args = parser.parse_args()

    if args.print_contract:
        print(json.dumps(priority_contract(), indent=2, ensure_ascii=False))
        return 0
    if args.print_watch5_priority_smoke:
        updated_at_ms = args.smoke_updated_at_ms
        if updated_at_ms is None:
            updated_at_ms = int(time.time() * 1000)
        payload = finalize_payload(
            watch5_priority_smoke_payload(updated_at_ms, args.watch5_priority_smoke_phase),
            [],
            [],
        )
        print(json.dumps(payload, indent=2, ensure_ascii=False))
        return 0
    if args.print_watch5_protected_priority_smoke:
        updated_at_ms = args.smoke_updated_at_ms
        if updated_at_ms is None:
            updated_at_ms = int(time.time() * 1000)
        payload = finalize_payload(watch5_protected_priority_smoke_payload(updated_at_ms), [], [])
        print(json.dumps(payload, indent=2, ensure_ascii=False))
        return 0
    if args.print_watch5_priority_tie_smoke:
        updated_at_ms = args.smoke_updated_at_ms
        if updated_at_ms is None:
            updated_at_ms = int(time.time() * 1000)
        payload = finalize_payload(watch5_priority_tie_smoke_payload(updated_at_ms), [], [])
        print(json.dumps(payload, indent=2, ensure_ascii=False))
        return 0
    if args.print_watch5_root_priority_tie_smoke:
        updated_at_ms = args.smoke_updated_at_ms
        if updated_at_ms is None:
            updated_at_ms = int(time.time() * 1000)
        payload = finalize_payload(watch5_root_priority_tie_smoke_payload(updated_at_ms), [], [])
        print(json.dumps(payload, indent=2, ensure_ascii=False))
        return 0
    if args.print_watch5_root_selected_smoke:
        updated_at_ms = args.smoke_updated_at_ms
        if updated_at_ms is None:
            updated_at_ms = int(time.time() * 1000)
        payload = finalize_payload(watch5_root_selected_drive_smoke_payload(updated_at_ms), [], [])
        print(json.dumps(payload, indent=2, ensure_ascii=False))
        return 0
    if args.print_watch5_root_mic_preempt_smoke:
        updated_at_ms = args.smoke_updated_at_ms
        if updated_at_ms is None:
            updated_at_ms = int(time.time() * 1000)
        payload = finalize_payload(watch5_root_mic_preempt_smoke_payload(updated_at_ms), [], [])
        print(json.dumps(payload, indent=2, ensure_ascii=False))
        return 0
    if args.print_watch5_mic_preempt_smoke:
        updated_at_ms = args.smoke_updated_at_ms
        if updated_at_ms is None:
            updated_at_ms = int(time.time() * 1000)
        payload = finalize_payload(watch5_mic_preempt_smoke_payload(updated_at_ms), [], [])
        print(json.dumps(payload, indent=2, ensure_ascii=False))
        return 0

    payload = load_payload(args)
    print(json.dumps(payload, indent=2, ensure_ascii=False))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
