#!/usr/bin/env python3
"""Simulate Agent battery-governor behavior before a field deployment."""

from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path
from typing import Any


SCRIPT_DIR = Path(__file__).resolve().parent
if str(SCRIPT_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPT_DIR))

import multi_watch_readiness  # noqa: E402


PASS = "pass"
WARN = "warn"
FAIL = "fail"
TARGET_RUNTIME_HOURS = 16.0
TARGET_USABLE_BATTERY_PERCENT = 90.0
TARGET_MAX_DRAIN_PERCENT_PER_HOUR = TARGET_USABLE_BATTERY_PERCENT / TARGET_RUNTIME_HOURS
HIGH_AGENT_PRIORITY = 80
BASE_INTERVAL_MINUTES = {
    "recording_upload": 30,
    "health_upload": 30,
    "investigation_upload": 30,
    "agent_face_sync": 30,
    "health_presentation_refresh_min": 1,
}
MAX_DRIVE_UPLOAD_INTERVAL_MINUTES = 30
RECORDING_UPLOAD_MAX_FILES = {
    "charging": 4,
    "normal": 2,
    "elevated_drain": 1,
    "low_battery": 1,
    "critical_battery": 1,
}
REQUIRED_SCENARIOS = {
    "regular_agent_plan",
    "urgent_agent_plan",
    "elevated_drain_local_throttle",
    "critical_battery_survival",
    "charging_mic_only_sensor_suppression",
}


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
    parser.add_argument("--output", type=Path, help="Write simulation JSON to this path.")
    parser.add_argument("--format", choices=("json", "markdown"), default="json")
    parser.add_argument("--strict", action="store_true", help="Exit non-zero when simulation is not ready.")
    args = parser.parse_args(argv)

    if not args.watch:
        parser.error("at least one --watch LABEL=SOURCE is required")

    watches = []
    for spec in args.watch:
        label, source = multi_watch_readiness.parse_watch_spec(spec)
        summary = multi_watch_readiness.load_summary(source, args.summary_json)
        report = multi_watch_readiness.build_watch_report(label, source, summary)
        watches.append(
            {
                "label": label,
                "family": report["family"],
                "source": str(source),
                "ready": bool(report["ready"]),
                "summary": summary,
            }
        )
    simulation = build_simulation(watches=watches, source={"kind": "watch_specs", "watch_count": len(watches)})
    if args.output:
        args.output.parent.mkdir(parents=True, exist_ok=True)
        args.output.write_text(json.dumps(simulation, indent=2, sort_keys=True) + "\n")
    if args.format == "markdown":
        print(render_markdown(simulation))
    else:
        print(json.dumps(simulation, indent=2, sort_keys=True))
    return 1 if args.strict and not simulation["overall_ready_for_field_test"] else 0


def build_simulation(
    *,
    watches: list[dict[str, Any]],
    source: dict[str, Any],
) -> dict[str, Any]:
    watch_results = [simulate_watch(watch) for watch in watches]
    validation = validate_simulation(
        {
            "schema_version": 1,
            "role": "agent_battery_governor_simulation",
            "decision_authority": "Agent",
            "watch_role": "executor_only",
            "mic_policy": {
                "mic_never_disabled": True,
                "recorder_enabled_mic_always_on": True,
                "battery_governor_scope": "non_mic_work_only",
            },
            "watches": watch_results,
        }
    )
    failing = [
        item["label"]
        for item in watch_results
        if item["status"] == FAIL
    ]
    weak = [
        item["label"]
        for item in watch_results
        if item["status"] == WARN
    ]
    overall = FAIL if failing else WARN if weak else PASS
    result = {
        "schema_version": 1,
        "role": "agent_battery_governor_simulation",
        "target": "agent",
        "decision_authority": "Agent",
        "watch_role": "executor_only",
        "source": source,
        "target_runtime_hours": TARGET_RUNTIME_HOURS,
        "target_max_drain_percent_per_hour": TARGET_MAX_DRAIN_PERCENT_PER_HOUR,
        "overall_status": overall,
        "overall_ready_for_field_test": overall != FAIL and bool(validation["valid"]),
        "failing_watches": failing,
        "weak_watches": weak,
        "mic_policy": {
            "mic_never_disabled": True,
            "recorder_enabled_mic_always_on": True,
            "battery_governor_scope": "non_mic_work_only",
        },
        "agent_planning_contract": agent_planning_contract(),
        "watch_count": len(watch_results),
        "watches": watch_results,
        "validation": validation,
    }
    result["validation"] = validate_simulation(result)
    result["overall_ready_for_field_test"] = overall != FAIL and bool(result["validation"]["valid"])
    return result


def simulate_watch(watch: dict[str, Any]) -> dict[str, Any]:
    summary = dict_value(watch.get("summary"))
    battery = dict_value(summary.get("battery"))
    executor = dict_value(summary.get("agent_executor"))
    family = str(watch.get("family") or "generic_wear_os")
    label = str(watch.get("label") or "watch")
    observed = first_number(
        battery.get("observed_drain_percent_per_hour"),
        battery.get("latest_average_drain_percent_per_hour"),
        battery.get("latest_window_drain_percent_per_hour"),
    )
    projected = first_number(battery.get("projected_runtime_hours"))
    if projected is None and observed is not None and observed > 0:
        projected = 100.0 / observed
    evidence = evidence_summary(summary)
    evidence_missing = battery_evidence_missing(summary)
    mic_false_rows = int_value(executor.get("adaptive_battery_mic_always_on_false"))
    mic_governor_preserved = mic_false_rows == 0
    mic_runtime_blockers = mic_runtime_blockers_for_evidence(evidence)
    mic_runtime_proven = not mic_runtime_blockers
    mic_preserved = mic_governor_preserved and mic_runtime_proven
    charging_sensor_blockers = charging_sensor_suppression_blockers(evidence)
    charging_sensor_warnings = charging_sensor_suppression_warnings(evidence)
    charging_sensor_suppression_proven = not charging_sensor_blockers
    baseline_rate = observed or TARGET_MAX_DRAIN_PERCENT_PER_HOUR
    scenarios = [
        scenario(
            "regular_agent_plan",
            battery_level=80,
            drain_percent_per_hour=baseline_rate,
            agent_priority=60,
            family=family,
            mic_recovery=False,
        ),
        scenario(
            "urgent_agent_plan",
            battery_level=30,
            drain_percent_per_hour=baseline_rate,
            agent_priority=90,
            family=family,
            mic_recovery=False,
        ),
        scenario(
            "elevated_drain_local_throttle",
            battery_level=45,
            drain_percent_per_hour=max(baseline_rate, TARGET_MAX_DRAIN_PERCENT_PER_HOUR * 1.25),
            agent_priority=60,
            family=family,
            mic_recovery=False,
        ),
        scenario(
            "critical_battery_survival",
            battery_level=6,
            drain_percent_per_hour=max(baseline_rate, TARGET_MAX_DRAIN_PERCENT_PER_HOUR * 1.9),
            agent_priority=60,
            family=family,
            mic_recovery=False,
        ),
        scenario(
            "charging_mic_only_sensor_suppression",
            battery_level=70,
            drain_percent_per_hour=baseline_rate,
            agent_priority=60,
            family=family,
            mic_recovery=False,
            charging=True,
        ),
    ]
    if (
        not mic_preserved
        or charging_sensor_blockers
        or (projected is not None and projected < TARGET_RUNTIME_HOURS)
    ):
        status = FAIL
    elif evidence_missing or charging_sensor_warnings:
        status = WARN
    else:
        status = PASS
    return {
        "label": label,
        "family": family,
        "source": watch.get("source"),
        "status": status,
        "ready_for_field_test": status != FAIL,
        "observed_drain_percent_per_hour": round_or_none(observed),
        "projected_runtime_hours": round_or_none(projected),
        "target_runtime_hours": TARGET_RUNTIME_HOURS,
        "target_max_drain_percent_per_hour": TARGET_MAX_DRAIN_PERCENT_PER_HOUR,
        "meets_16h_target": bool(projected is not None and projected >= TARGET_RUNTIME_HOURS),
        "mic_governor_preserved": mic_governor_preserved,
        "mic_runtime_proven": mic_runtime_proven,
        "mic_runtime_blockers": mic_runtime_blockers,
        "mic_preserved": mic_preserved,
        "charging_sensor_suppression_proven": charging_sensor_suppression_proven,
        "charging_sensor_suppression_blockers": charging_sensor_blockers,
        "charging_sensor_suppression_warnings": charging_sensor_warnings,
        "mic_policy": {
            "battery_governor_scope": "non_mic_work_only",
            "mic_never_disabled_by_governor": mic_governor_preserved,
            "runtime_mic_required_for_field": True,
            "runtime_mic_proven": mic_runtime_proven,
            "runtime_mic_blockers": mic_runtime_blockers,
            "charging_suppresses_non_mic_sensors": charging_sensor_suppression_proven,
        },
        "mic_false_rows": mic_false_rows,
        "evidence": evidence,
        "missing": evidence_missing,
        "scenarios": scenarios,
        "agent_recommendations": agent_watch_recommendations(
            status,
            scenarios,
            evidence_missing,
            mic_governor_preserved=mic_governor_preserved,
            mic_runtime_blockers=mic_runtime_blockers,
            charging_sensor_blockers=charging_sensor_blockers,
            charging_sensor_warnings=charging_sensor_warnings,
        ),
    }


def scenario(
    name: str,
    *,
    battery_level: int,
    drain_percent_per_hour: float,
    agent_priority: int,
    family: str,
    mic_recovery: bool,
    charging: bool = False,
) -> dict[str, Any]:
    pressure = "charging" if charging else battery_pressure(battery_level, drain_percent_per_hour)
    multiplier = 4 if pressure == "critical_battery" else 2 if pressure in {"elevated_drain", "low_battery"} else 1
    agent_face_multiplier = 1
    agent_urgent = agent_priority >= HIGH_AGENT_PRIORITY
    critical = pressure == "critical_battery"
    survival_pressure = pressure in {"elevated_drain", "low_battery", "critical_battery"}
    keep_samsung_hrv = family == "samsung_watch5_pro" and not charging and (not critical or agent_urgent)
    keep_passive_movement = not charging and (not survival_pressure or agent_urgent)
    non_mic_sensor_tracking_enabled = not charging
    charging_sensor_suppressed = charging
    cadence = {
        "recording_upload_minutes": min(
            BASE_INTERVAL_MINUTES["recording_upload"] * multiplier,
            MAX_DRIVE_UPLOAD_INTERVAL_MINUTES,
        ),
        "recording_upload_max_files_per_window": RECORDING_UPLOAD_MAX_FILES.get(pressure, 1),
        "recording_upload_strategy": "trickle_budgeted",
        "health_upload_minutes": min(
            BASE_INTERVAL_MINUTES["health_upload"] * multiplier,
            MAX_DRIVE_UPLOAD_INTERVAL_MINUTES,
        ),
        "investigation_upload_minutes": min(
            BASE_INTERVAL_MINUTES["investigation_upload"] * multiplier,
            MAX_DRIVE_UPLOAD_INTERVAL_MINUTES,
        ),
        "agent_face_sync_minutes": min(
            BASE_INTERVAL_MINUTES["agent_face_sync"] * agent_face_multiplier,
            MAX_DRIVE_UPLOAD_INTERVAL_MINUTES,
        ),
        "health_presentation_refresh_min_minutes": (
            BASE_INTERVAL_MINUTES["health_presentation_refresh_min"] *
            (4 if critical else 2 if pressure in {"elevated_drain", "low_battery"} else 1)
        ),
    }
    return {
        "name": name,
        "pressure": pressure,
        "battery_level": battery_level,
        "input_drain_percent_per_hour": round_or_none(drain_percent_per_hour),
        "projected_runtime_hours": round_or_none(100.0 / drain_percent_per_hour if drain_percent_per_hour > 0 else None),
        "agent_effective_priority": agent_priority,
        "mic_recovery": mic_recovery,
        "mic_always_on": True,
        "non_mic_sensor_tracking_enabled": non_mic_sensor_tracking_enabled,
        "charging_sensor_suppressed": charging_sensor_suppressed,
        "charging_sensor_suppression_reason": "charging_mic_only" if charging else None,
        "keep_passive_movement_enabled": keep_passive_movement,
        "cadence_multiplier": multiplier,
        "agent_face_multiplier": agent_face_multiplier,
        "cadences": cadence,
        "keep_samsung_hrv_enabled": keep_samsung_hrv if family == "samsung_watch5_pro" else None,
        "local_executor_actions": local_executor_actions(
            pressure,
            agent_priority,
            family,
            keep_samsung_hrv,
            keep_passive_movement,
        ),
        "agent_allowed_knobs": agent_allowed_knobs(pressure, agent_priority),
    }


def battery_pressure(level: int | None, drain_percent_per_hour: float | None) -> str:
    if level is not None and level <= 8:
        return "critical_battery"
    if drain_percent_per_hour is not None and drain_percent_per_hour > TARGET_MAX_DRAIN_PERCENT_PER_HOUR * 1.8:
        return "critical_battery"
    if level is not None and level <= 20:
        return "low_battery"
    if drain_percent_per_hour is not None and drain_percent_per_hour > TARGET_MAX_DRAIN_PERCENT_PER_HOUR:
        return "elevated_drain"
    return "normal"


def evidence_summary(summary: dict[str, Any]) -> dict[str, Any]:
    battery = dict_value(summary.get("battery"))
    profile = dict_value(summary.get("battery_profile"))
    executor = dict_value(summary.get("agent_executor"))
    mic = dict_value(summary.get("mic"))
    profile_counts = dict_value(dict_value(profile.get("counts")).get("battery_profile_name"))
    return {
        "battery_rows": int_value(battery.get("rows")),
        "profile_16h_rows": int_value(profile_counts.get("16h_mic_always_on")),
        "adaptive_battery_interval_rows": int_value(executor.get("adaptive_battery_interval_rows")),
        "adaptive_battery_mic_always_on_true": int_value(
            executor.get("adaptive_battery_mic_always_on_true")
        ),
        "adaptive_battery_mic_always_on_false": int_value(
            executor.get("adaptive_battery_mic_always_on_false")
        ),
        "adaptive_battery_pressures": dict_value(executor.get("adaptive_battery_pressures")),
        "mic_rows": int_value(mic.get("rows")),
        "mic_healthy": bool(mic.get("healthy")),
        "mic_continuous": bool(mic.get("continuous")),
        "mic_silenced": int_value(mic.get("mic_silenced_true")) > 0,
        "adaptive_battery_charging_pressure_rows": pressure_count(
            dict_value(executor.get("adaptive_battery_pressures")),
            "charging",
        ),
        "adaptive_battery_non_mic_sensor_tracking_true": int_value(
            executor.get("adaptive_battery_non_mic_sensor_tracking_true")
        ),
        "adaptive_battery_non_mic_sensor_tracking_false": int_value(
            executor.get("adaptive_battery_non_mic_sensor_tracking_false")
        ),
        "adaptive_battery_charging_sensor_suppression_enabled_true": int_value(
            executor.get("adaptive_battery_charging_sensor_suppression_enabled_true")
        ),
        "adaptive_battery_charging_sensor_suppression_enabled_false": int_value(
            executor.get("adaptive_battery_charging_sensor_suppression_enabled_false")
        ),
        "adaptive_battery_charging_sensor_suppressed_true": int_value(
            executor.get("adaptive_battery_charging_sensor_suppressed_true")
        ),
        "adaptive_battery_charging_sensor_suppressed_false": int_value(
            executor.get("adaptive_battery_charging_sensor_suppressed_false")
        ),
        "adaptive_battery_charging_sensor_suppression_reasons": dict_value(
            executor.get("adaptive_battery_charging_sensor_suppression_reasons")
        ),
        "adaptive_battery_charging_policy_rows": int_value(
            executor.get("adaptive_battery_charging_policy_rows")
        ),
        "adaptive_battery_charging_mic_always_on_true": int_value(
            executor.get("adaptive_battery_charging_mic_always_on_true")
        ),
        "adaptive_battery_charging_mic_always_on_false": int_value(
            executor.get("adaptive_battery_charging_mic_always_on_false")
        ),
        "adaptive_battery_charging_non_mic_sensor_tracking_true": int_value(
            executor.get("adaptive_battery_charging_non_mic_sensor_tracking_true")
        ),
        "adaptive_battery_charging_non_mic_sensor_tracking_false": int_value(
            executor.get("adaptive_battery_charging_non_mic_sensor_tracking_false")
        ),
        "adaptive_battery_charging_sensor_policy_enabled_true": int_value(
            executor.get("adaptive_battery_charging_sensor_policy_enabled_true")
        ),
        "adaptive_battery_charging_sensor_policy_enabled_false": int_value(
            executor.get("adaptive_battery_charging_sensor_policy_enabled_false")
        ),
        "adaptive_battery_charging_sensor_suppressed_true_rows": int_value(
            executor.get("adaptive_battery_charging_sensor_suppressed_true_rows")
        ),
        "adaptive_battery_charging_sensor_suppressed_false_rows": int_value(
            executor.get("adaptive_battery_charging_sensor_suppressed_false_rows")
        ),
        "adaptive_battery_charging_policy_suppression_reasons": dict_value(
            executor.get("adaptive_battery_charging_policy_suppression_reasons")
        ),
    }


def battery_evidence_missing(summary: dict[str, Any]) -> list[str]:
    evidence = evidence_summary(summary)
    missing = []
    if evidence["battery_rows"] <= 0 and first_number(dict_value(summary.get("battery")).get("projected_runtime_hours")) is None:
        missing.append("battery_runtime_rows_or_projection")
    if evidence["profile_16h_rows"] <= 0:
        missing.append("battery_profile_16h_rows")
    if evidence["adaptive_battery_interval_rows"] <= 0:
        missing.append("adaptive_battery_interval_rows")
    if evidence["adaptive_battery_mic_always_on_true"] <= 0:
        missing.append("adaptive_battery_mic_always_on_true")
    if evidence["adaptive_battery_charging_sensor_policy_enabled_true"] <= 0:
        missing.append("adaptive_battery_charging_sensor_suppression_policy")
    if (
        evidence["adaptive_battery_charging_pressure_rows"] > 0
        and evidence["adaptive_battery_charging_policy_rows"] <= 0
    ):
        missing.append("adaptive_battery_charging_policy_rows")
    if (
        evidence["adaptive_battery_charging_pressure_rows"] > 0
        and evidence["adaptive_battery_charging_sensor_suppressed_true_rows"] <= 0
    ):
        missing.append("adaptive_battery_charging_sensor_suppressed_true")
    return missing


def charging_sensor_suppression_blockers(evidence: dict[str, Any]) -> list[str]:
    blockers = []
    charging_rows = int_value(evidence.get("adaptive_battery_charging_pressure_rows"))
    policy_rows = int_value(evidence.get("adaptive_battery_charging_policy_rows"))
    policy_enabled_rows = int_value(
        evidence.get("adaptive_battery_charging_sensor_policy_enabled_true")
    )
    policy_disabled_rows = int_value(
        evidence.get("adaptive_battery_charging_sensor_policy_enabled_false")
    )
    suppressed_rows = int_value(
        evidence.get("adaptive_battery_charging_sensor_suppressed_true_rows")
    )
    unsuppressed_rows = int_value(
        evidence.get("adaptive_battery_charging_sensor_suppressed_false_rows")
    )
    non_mic_enabled_rows = int_value(
        evidence.get("adaptive_battery_charging_non_mic_sensor_tracking_true")
    )
    non_mic_disabled_rows = int_value(
        evidence.get("adaptive_battery_charging_non_mic_sensor_tracking_false")
    )
    mic_always_on_rows = int_value(evidence.get("adaptive_battery_charging_mic_always_on_true"))
    mic_always_on_false_rows = int_value(
        evidence.get("adaptive_battery_charging_mic_always_on_false")
    )
    if charging_rows > 0 and policy_rows <= 0:
        blockers.append("charging_policy_rows_missing")
    if policy_disabled_rows > 0:
        blockers.append("charging_sensor_suppression_policy_disabled")
    if policy_rows > 0 and policy_enabled_rows <= 0:
        blockers.append("charging_sensor_suppression_policy_unproven")
    if policy_rows > 0 and policy_enabled_rows < policy_rows:
        blockers.append("charging_rows_without_suppression_policy_enabled")
    if charging_rows > 0 and suppressed_rows <= 0:
        blockers.append("charging_rows_without_non_mic_sensor_suppression")
    if unsuppressed_rows > 0:
        blockers.append("charging_sensor_unsuppressed_rows")
    if policy_rows > 0 and suppressed_rows < policy_rows:
        blockers.append("charging_rows_without_sensor_suppressed")
    if policy_rows > 0 and non_mic_disabled_rows <= 0:
        blockers.append("charging_non_mic_sensor_disabled_rows_missing")
    if non_mic_enabled_rows > 0:
        blockers.append("charging_non_mic_sensor_enabled_rows")
    if policy_rows > 0 and non_mic_disabled_rows < policy_rows:
        blockers.append("charging_rows_without_non_mic_sensor_disabled")
    if policy_rows > 0 and mic_always_on_rows <= 0:
        blockers.append("charging_mic_always_on_rows_missing")
    if mic_always_on_false_rows > 0:
        blockers.append("charging_mic_always_on_false_rows")
    if policy_rows > 0 and mic_always_on_rows < policy_rows:
        blockers.append("charging_rows_without_mic_always_on")
    return blockers


def charging_sensor_suppression_warnings(evidence: dict[str, Any]) -> list[str]:
    warnings = []
    if int_value(evidence.get("adaptive_battery_charging_sensor_policy_enabled_true")) <= 0:
        warnings.append("charging_sensor_suppression_policy_unproven")
    if int_value(evidence.get("adaptive_battery_charging_pressure_rows")) <= 0:
        warnings.append("charging_pressure_rows_missing")
    return warnings


def mic_runtime_blockers_for_evidence(evidence: dict[str, Any]) -> list[str]:
    blockers = []
    if int_value(evidence.get("mic_rows")) <= 0:
        blockers.append("mic_rows_missing")
    if not bool(evidence.get("mic_healthy")):
        blockers.append("mic_not_healthy")
    if not bool(evidence.get("mic_continuous")):
        blockers.append("mic_not_continuous")
    if bool(evidence.get("mic_silenced")):
        blockers.append("mic_silenced_by_system")
    return blockers


def local_executor_actions(
    pressure: str,
    agent_priority: int,
    family: str,
    keep_samsung_hrv: bool,
    keep_passive_movement: bool,
) -> list[str]:
    actions = ["keep_microphone_running"]
    actions.append("cap_recording_upload_batch_size")
    actions.append("keep_drive_upload_cadence_at_or_below_30m")
    actions.append("keep_agent_face_sync_at_or_below_30m")
    if pressure in {"elevated_drain", "low_battery"}:
        if not keep_passive_movement:
            actions.append("pause_passive_movement_until_drain_recovers_or_trusted_cycling")
    if pressure == "critical_battery":
        actions.append("slow_health_presentation_refresh")
        if not keep_passive_movement:
            actions.append("pause_passive_movement_until_drain_recovers_or_trusted_cycling")
        if family == "samsung_watch5_pro" and not keep_samsung_hrv:
            actions.append("pause_samsung_hrv_until_agent_priority_or_charge_recovers")
    if pressure == "charging":
        actions.extend([
            "suppress_non_mic_health_and_movement_sensors",
            "keep_microphone_running_while_charging",
        ])
    return actions


def agent_allowed_knobs(pressure: str, agent_priority: int) -> list[str]:
    knobs = [
        "set_drive_payload_priority_and_reason",
        "set_payload_expiry_and_feedback_key",
        "preserve_always_on_microphone_directive",
        "request_battery_16h_feedback_signal",
    ]
    if pressure in {"elevated_drain", "low_battery", "critical_battery"}:
        knobs.extend([
            "lower_nonurgent_payload_priority_below_80",
            "batch_nonurgent_copy_changes_until_next_regular_sync",
        ])
    if pressure == "critical_battery" and agent_priority < HIGH_AGENT_PRIORITY:
        knobs.append("reserve_priority_80_plus_for_true_time_sensitive_decisions")
    return knobs


def agent_watch_recommendations(
    status: str,
    scenarios: list[dict[str, Any]],
    missing: list[str],
    *,
    mic_governor_preserved: bool,
    mic_runtime_blockers: list[str],
    charging_sensor_blockers: list[str],
    charging_sensor_warnings: list[str],
) -> list[str]:
    recommendations = ["keep_always_on_microphone_directive"]
    if status == FAIL:
        recommendations.append("do_not_start_field_run_until_battery_or_mic_blocker_is_resolved")
    if not mic_governor_preserved:
        recommendations.append("fix_adaptive_battery_policy_before_field_run")
    if mic_runtime_blockers:
        recommendations.append("collect_or_repair_unsilenced_runtime_mic_evidence")
    if charging_sensor_blockers:
        recommendations.append("fix_charging_mic_only_sensor_suppression_before_field_run")
    if charging_sensor_warnings:
        recommendations.append("collect_charging_mic_only_sensor_suppression_evidence")
    if missing:
        recommendations.append("collect_missing_battery_governor_evidence")
    if any(item["pressure"] == "critical_battery" for item in scenarios):
        recommendations.append("tell_agent_critical_battery_may_pause_nonurgent_hrv_but_never_mic")
    recommendations.append("use_directive-battery-16h_feedback_key_for_next_payload")
    return recommendations


def agent_planning_contract() -> dict[str, Any]:
    return {
        "decision_authority": "Agent",
        "watch_role": "executor_only",
        "control_plane": "Drive",
        "regular_planning_cadence": "Agent can update plans regularly through Drive; the watch only overlays just-in-time local truth.",
        "agent_decides": [
            "Drive payload copy",
            "Drive payload priority and priority_reason",
            "payload freshness and expiry",
            "standing directive emphasis",
            "which battery feedback keys matter for the next plan",
        ],
        "watch_executes": [
            "preserve microphone capture",
            "throttle non-mic upload and sync cadence under battery pressure",
            "defer passive movement sensors under elevated drain unless Agent urgency or trusted cycling requires them",
            "disable non-mic health and movement sensors while charging",
            "apply Agent payloads at base 30-minute Agent Face sync cadence",
            "report battery pressure and local actions back to Agent",
        ],
        "watch_never_does": [
            "disable_microphone_for_battery",
            "replace_agent_plan_with_local_preference",
            "show_battery_plumbing_as_primary_content",
        ],
    }


def validate_simulation(simulation: dict[str, Any]) -> dict[str, Any]:
    failures: list[str] = []
    warnings: list[str] = []
    if simulation.get("schema_version") != 1:
        failures.append("schema_version")
    if simulation.get("role") != "agent_battery_governor_simulation":
        failures.append("role")
    if simulation.get("decision_authority") != "Agent":
        failures.append("decision_authority")
    if simulation.get("watch_role") != "executor_only":
        failures.append("watch_role")
    mic_policy = dict_value(simulation.get("mic_policy"))
    if not bool(mic_policy.get("mic_never_disabled")):
        failures.append("mic_policy.mic_never_disabled")
    watch_failures: dict[str, list[str]] = {}
    for watch in list_value(simulation.get("watches")):
        if not isinstance(watch, dict):
            continue
        label = str(watch.get("label") or "watch")
        issues = validate_watch_simulation(watch)
        if issues:
            watch_failures[label] = issues
    if not list_value(simulation.get("watches")):
        failures.append("watches")
    if watch_failures:
        failures.append("watch_simulation")
    if simulation.get("overall_status") == WARN:
        warnings.append("overall_status_warn")
    return {
        "valid": not failures,
        "failures": failures,
        "warnings": warnings,
        "watch_failures": watch_failures,
    }


def validate_watch_simulation(watch: dict[str, Any]) -> list[str]:
    issues: list[str] = []
    scenarios = [item for item in list_value(watch.get("scenarios")) if isinstance(item, dict)]
    scenario_names = {str(item.get("name")) for item in scenarios}
    missing = sorted(REQUIRED_SCENARIOS - scenario_names)
    if missing:
        issues.append("missing_scenarios:" + ",".join(missing))
    if not bool(watch.get("mic_governor_preserved")):
        issues.append("mic_governor_preserved")
    if not bool(watch.get("mic_runtime_proven")):
        blockers = [
            str(item)
            for item in list_value(watch.get("mic_runtime_blockers"))
            if isinstance(item, str) and item.strip()
        ]
        suffix = ":" + ",".join(sorted(blockers)) if blockers else ""
        issues.append("mic_runtime_proven" + suffix)
    if not bool(watch.get("mic_preserved")):
        issues.append("mic_preserved")
    if not bool(watch.get("charging_sensor_suppression_proven")):
        blockers = [
            str(item)
            for item in list_value(watch.get("charging_sensor_suppression_blockers"))
            if isinstance(item, str) and item.strip()
        ]
        suffix = ":" + ",".join(sorted(blockers)) if blockers else ""
        issues.append("charging_sensor_suppression_proven" + suffix)
    for item in scenarios:
        if not bool(item.get("mic_always_on")):
            issues.append(f"{item.get('name')}:mic_always_on")
        if item.get("pressure") == "charging":
            if bool(item.get("non_mic_sensor_tracking_enabled")):
                issues.append(f"{item.get('name')}:non_mic_sensor_tracking_enabled")
            if not bool(item.get("charging_sensor_suppressed")):
                issues.append(f"{item.get('name')}:charging_sensor_suppressed")
        cadences = dict_value(item.get("cadences"))
        for key in (
            "recording_upload_minutes",
            "recording_upload_max_files_per_window",
            "health_upload_minutes",
            "investigation_upload_minutes",
            "agent_face_sync_minutes",
            "health_presentation_refresh_min_minutes",
        ):
            value = number_value(cadences.get(key))
            if value is None:
                issues.append(f"{item.get('name')}:{key}")
                continue
            if key in {
                "recording_upload_minutes",
                "health_upload_minutes",
                "investigation_upload_minutes",
                "agent_face_sync_minutes",
            } and value > MAX_DRIVE_UPLOAD_INTERVAL_MINUTES:
                issues.append(f"{item.get('name')}:{key}_exceeds_{MAX_DRIVE_UPLOAD_INTERVAL_MINUTES}m")
    return issues


def render_markdown(simulation: dict[str, Any]) -> str:
    lines = [
        "# Agent Battery Governor Simulation",
        "",
        f"Status: {simulation.get('overall_status')}",
        f"Ready for field test: {'yes' if simulation.get('overall_ready_for_field_test') else 'no'}",
        f"Target: {simulation.get('target_runtime_hours')}h / <= {simulation.get('target_max_drain_percent_per_hour')}% per hour",
        "",
        "## Control Contract",
        "",
        f"- decision_authority: {simulation.get('decision_authority')}",
        f"- watch_role: {simulation.get('watch_role')}",
    ]
    contract = dict_value(simulation.get("agent_planning_contract"))
    mic_policy = dict_value(simulation.get("mic_policy"))
    lines.extend(
        [
            f"- control_plane: {contract.get('control_plane', 'Drive')}",
            f"- battery_governor_scope: {mic_policy.get('battery_governor_scope', 'non_mic_work_only')}",
            f"- mic_never_disabled: {str(bool(mic_policy.get('mic_never_disabled'))).lower()}",
            "- agent_decides: " + format_inline_list(list_value(contract.get("agent_decides"))),
            "- watch_executes: " + format_inline_list(list_value(contract.get("watch_executes"))),
            "- watch_never_does: " + format_inline_list(list_value(contract.get("watch_never_does"))),
            "",
            "## Watches",
        ]
    )
    for watch in list_value(simulation.get("watches")):
        if not isinstance(watch, dict):
            continue
        label = watch.get("label")
        lines.extend(
            [
                "",
                f"### {label} ({watch.get('family')})",
                "",
                f"- status: {watch.get('status')}",
                f"- ready_for_field_test: {str(bool(watch.get('ready_for_field_test'))).lower()}",
                f"- observed_drain_percent_per_hour: {watch.get('observed_drain_percent_per_hour')}",
                f"- projected_runtime_hours: {watch.get('projected_runtime_hours')}",
                f"- meets_16h_target: {str(bool(watch.get('meets_16h_target'))).lower()}",
                f"- mic_governor_preserved: {str(bool(watch.get('mic_governor_preserved'))).lower()}",
                f"- mic_runtime_proven: {str(bool(watch.get('mic_runtime_proven'))).lower()}",
                f"- mic_preserved: {str(bool(watch.get('mic_preserved'))).lower()}",
                f"- charging_sensor_suppression_proven: {str(bool(watch.get('charging_sensor_suppression_proven'))).lower()}",
            ]
        )
        missing = list_value(watch.get("missing"))
        blockers = list_value(watch.get("mic_runtime_blockers"))
        charging_blockers = list_value(watch.get("charging_sensor_suppression_blockers"))
        charging_warnings = list_value(watch.get("charging_sensor_suppression_warnings"))
        recommendations = list_value(watch.get("agent_recommendations"))
        if missing:
            lines.append("- missing_evidence: " + format_inline_list(missing))
        if blockers:
            lines.append("- mic_runtime_blockers: " + format_inline_list(blockers))
        if charging_blockers:
            lines.append("- charging_sensor_suppression_blockers: " + format_inline_list(charging_blockers))
        if charging_warnings:
            lines.append("- charging_sensor_suppression_warnings: " + format_inline_list(charging_warnings))
        if recommendations:
            lines.append("- agent_recommendations: " + format_inline_list(recommendations))
        lines.extend(["", "Scenarios:"])
        for item in list_value(watch.get("scenarios")):
            if not isinstance(item, dict):
                continue
            cadences = dict_value(item.get("cadences"))
            lines.extend(
                [
                    f"- {item.get('name')}: pressure={item.get('pressure')}, "
                    f"priority={item.get('agent_effective_priority')}, "
                    f"battery={item.get('battery_level')}%, "
                    f"projected={item.get('projected_runtime_hours')}h, "
                    f"mic_always_on={str(bool(item.get('mic_always_on'))).lower()}, "
                    f"non_mic_sensor_tracking_enabled={str(bool(item.get('non_mic_sensor_tracking_enabled'))).lower()}, "
                    f"charging_sensor_suppressed={str(bool(item.get('charging_sensor_suppressed'))).lower()}",
                    "  - agent_allowed_knobs: " + format_inline_list(list_value(item.get("agent_allowed_knobs"))),
                    "  - watch_executor_actions: " + format_inline_list(list_value(item.get("local_executor_actions"))),
                    "  - cadences: " + format_cadences(cadences),
                ]
            )
    return "\n".join(lines)


def format_inline_list(values: list[Any]) -> str:
    cleaned = [str(value) for value in values if isinstance(value, (str, int, float)) and str(value)]
    return ", ".join(cleaned) if cleaned else "none"


def format_cadences(cadences: dict[str, Any]) -> str:
    parts = []
    for key in (
        "recording_upload_minutes",
        "recording_upload_max_files_per_window",
        "health_upload_minutes",
        "investigation_upload_minutes",
        "agent_face_sync_minutes",
        "health_presentation_refresh_min_minutes",
    ):
        value = cadences.get(key)
        if value is not None:
            parts.append(f"{key}={value}")
    return ", ".join(parts) if parts else "none"


def dict_value(value: Any) -> dict[str, Any]:
    return value if isinstance(value, dict) else {}


def list_value(value: Any) -> list[Any]:
    return value if isinstance(value, list) else []


def pressure_count(pressures: dict[str, Any], name: str) -> int:
    expected = name.strip().lower()
    total = 0
    for key, value in pressures.items():
        if str(key).strip().lower() == expected:
            total += int_value(value)
    return total


def int_value(value: Any) -> int:
    if isinstance(value, bool):
        return 0
    if isinstance(value, int):
        return value
    if isinstance(value, float) and value.is_integer():
        return int(value)
    return 0


def number_value(value: Any) -> float | None:
    if isinstance(value, bool):
        return None
    if isinstance(value, (int, float)):
        parsed = float(value)
        if parsed == parsed and parsed not in {float("inf"), float("-inf")}:
            return parsed
    return None


def first_number(*values: Any) -> float | None:
    for value in values:
        parsed = number_value(value)
        if parsed is not None:
            return parsed
    return None


def round_or_none(value: float | None) -> float | None:
    return None if value is None else round(value, 3)


if __name__ == "__main__":
    raise SystemExit(main(sys.argv[1:]))
