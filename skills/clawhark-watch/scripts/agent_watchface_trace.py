#!/usr/bin/env python3
"""Shared checks for proving Agent watchface decisions were executed."""

from __future__ import annotations

from typing import Any


VISIBLE_DECISION_SURFACES = {
    "complication",
    "complication_latest",
    "dynamic_face",
    "status_bridge",
}


def contract_counts(trace: dict[str, Any] | None) -> dict[str, int]:
    source = trace if isinstance(trace, dict) else {}
    payload_drive_backed_rows = int_value(source.get("payload_drive_backed_rows"))
    payload_expired_rows = int_value(source.get("payload_expired_rows"))
    dynamic_face_rows = int_value(source.get("dynamic_face_rows"))
    complication_rows = int_value(source.get("complication_insight_rows"))
    visible_surface_rows = max(
        dynamic_face_rows + complication_rows,
        visible_surface_count(source.get("surfaces")),
    )
    return {
        "rows": int_value(source.get("rows")),
        "authority_true": int_value(source.get("authority_true")),
        "authority_false": int_value(source.get("authority_false")),
        "feedback_rows": int_value(source.get("feedback_rows")),
        "evidence_rows": int_value(source.get("evidence_rows")),
        "visible_line_rows": int_value(source.get("visible_line_rows")),
        "agent_present_rows": int_value(source.get("agent_present_rows")),
        "local_dynamic_present_rows": int_value(source.get("local_dynamic_present_rows")),
        "local_overlay_present_rows": int_value(source.get("local_overlay_present_rows")),
        "payload_drive_backed_rows": payload_drive_backed_rows,
        "payload_expired_rows": payload_expired_rows,
        "fresh_drive_backed_payload_rows": max(0, payload_drive_backed_rows - payload_expired_rows),
        "dynamic_face_rows": dynamic_face_rows,
        "complication_insight_rows": complication_rows,
        "overlay_audit_rows": int_value(source.get("overlay_audit_rows")),
        "visible_surface_rows": visible_surface_rows,
    }


def contract_issues(trace: dict[str, Any] | None) -> list[str]:
    counts = contract_counts(trace)
    issues: list[str] = []
    if counts["rows"] <= 0:
        issues.append("missing_rows")
    if counts["authority_true"] <= 0:
        issues.append("missing_agent_authority")
    if counts["authority_false"] > 0:
        issues.append("non_agent_authority_rows")
    if counts["feedback_rows"] <= 0:
        issues.append("missing_feedback_key")
    if counts["evidence_rows"] <= 0:
        issues.append("missing_decision_evidence")
    if counts["visible_line_rows"] <= 0:
        issues.append("missing_visible_lines")
    if counts["agent_present_rows"] <= 0:
        issues.append("missing_agent_payload_candidate")
    if counts["payload_drive_backed_rows"] <= 0:
        issues.append("missing_drive_backed_payload")
    elif counts["fresh_drive_backed_payload_rows"] <= 0:
        issues.append("no_fresh_drive_backed_payload")
    if counts["visible_surface_rows"] <= 0:
        issues.append("missing_visible_surface_trace")
    return issues


def contract_evidence(trace: dict[str, Any] | None) -> dict[str, Any]:
    counts = contract_counts(trace)
    issues = contract_issues(trace)
    return {
        **counts,
        "contract_ready": not issues,
        "contract_issues": issues,
    }


def int_value(value: Any) -> int:
    if isinstance(value, bool):
        return int(value)
    if isinstance(value, int):
        return value
    if isinstance(value, float):
        return int(value) if value.is_integer() else 0
    if isinstance(value, str):
        try:
            return int(float(value))
        except ValueError:
            return 0
    return 0


def visible_surface_count(value: Any) -> int:
    if not isinstance(value, dict):
        return 0
    return sum(
        int_value(count)
        for surface, count in value.items()
        if str(surface) in VISIBLE_DECISION_SURFACES
    )
