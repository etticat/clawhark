#!/usr/bin/env python3
"""Generate the Agent/operator field protocol for final ClawHark acceptance."""

from __future__ import annotations

import argparse
import hashlib
import json
import sys
import time
import zlib
from pathlib import Path
from typing import Any


SCRIPT_DIR = Path(__file__).resolve().parent
if str(SCRIPT_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPT_DIR))

import agent_face_payload  # noqa: E402
import analyze_war_logs  # noqa: E402
import agent_handoff  # noqa: E402
import agent_payload_contract  # noqa: E402


REQUIRED_PHASE_IDS = [
    "pre_install_local_gate",
    "final_install",
    "drive_background",
    "root_selected_drive",
    "dynamic_priority_selected",
    "dynamic_priority_lost",
    "tie_boundaries",
    "agent_over_stress",
    "mic_safety_preempt",
    "cycling_zone_2_ride",
    "charging_mic_only_sensor_suppression",
    "post_install_export_and_acceptance",
]
REQUIRED_PAYLOAD_KEYS = [
    "drive_background_contract",
    "root_selected_drive",
    "priority_selected",
    "priority_lost",
    "priority_tie",
    "root_tie",
    "protected_priority",
    "mic_preempt_dynamic",
    "root_mic_preempt",
    "cycling_zone_2",
]
CONTROLLED_LAB_DIAGNOSTIC_PAYLOAD_KEYS = {
    "priority_selected",
    "priority_lost",
    "priority_tie",
    "root_tie",
    "protected_priority",
    "mic_preempt_dynamic",
    "root_mic_preempt",
}
LIVE_SAFE_PAYLOAD_KEYS = [
    key for key in REQUIRED_PAYLOAD_KEYS if key not in CONTROLLED_LAB_DIAGNOSTIC_PAYLOAD_KEYS
]
PUBLISH_HELPER_COMMAND = "scripts/publish_staged_agent_face_to_watch_drive.sh"
ALLOW_DIAGNOSTIC_WATCHFACE_COPY_FLAG = "--allow-diagnostic-watchface-copy"
AUTHORITY_PACK_FILE_NAME = "agent_decision_authority_pack.json"
SKILL_PACK_FILE_NAME = "agent_skill_pack.json"
DRIVE_DISPATCH_MANIFEST_FILE_NAME = "agent_drive_dispatch_manifest.json"
BACKGROUND_IMAGE_FILE_NAME = "agent_face_background.png"
DRIVE_AGENT_FACE_PATH = "ClawHark/agent_face.json"
DRIVE_BACKGROUND_IMAGE_PATH = f"ClawHark/{BACKGROUND_IMAGE_FILE_NAME}"
REQUIRED_INSTALL_COMMAND_TERMS = {
    "pixel_app_install": [
        "adb",
        "-s",
        "$PIXEL_SERIAL",
        "install",
        "-r",
        "app/build/outputs/apk/debug/app-debug.apk",
    ],
    "pixel_watchface_install": [
        "adb",
        "-s",
        "$PIXEL_SERIAL",
        "install",
        "-r",
        "watchface/build/outputs/apk/debug/watchface-debug.apk",
    ],
    "watch5_predeploy_install": [
        "watch5_pro_predeploy.sh",
        "--serial",
        "$WATCH5_SERIAL",
        "--install",
        "--require-hrv-runtime",
    ],
}
REQUIRED_INSTALL_RUNNER_TERMS = {
    "install_runner": [
        "agent_field_protocol_install.py",
        "--field-protocol",
        "$FIELD_PROTOCOL_DIR",
        "--pixel-serial",
        "$PIXEL_SERIAL",
        "--watch5-serial",
        "$WATCH5_SERIAL",
        "--execute",
        "--strict",
    ],
}
REQUIRED_FINAL_COMMAND_TERMS = {
    "command_evidence": [
        "agent_command_evidence.py",
        "--preset",
        "final-local-gate",
        "--output",
        "$COMMAND_EVIDENCE",
        "--strict",
    ],
    "export_pipeline": [
        "agent_export_pipeline.py",
        "--verification-json",
        "$COMMAND_EVIDENCE",
        "--field-protocol",
        "$FIELD_PROTOCOL_DIR",
        "--output-dir",
        "$PIPELINE_DIR",
        "--strict",
    ],
    "final_install_evidence": [
        "agent_final_install_evidence.py",
        "--pipeline-dir",
        "$PIPELINE_DIR",
        "--device",
        "pixel=pixel_watch",
        "watch5=samsung_watch5_pro",
        "--serial",
        "pixel=\"$PIXEL_SERIAL\"",
        "watch5=\"$WATCH5_SERIAL\"",
        "--probe-adb",
        "--tap-watchface",
        "--output",
        "$FINAL_INSTALL_EVIDENCE",
        "--strict",
    ],
    "pixel_live_field_proof": [
        "agent_galaxy_live_test.py",
        "--label",
        "pixel",
        "--family",
        "pixel_watch",
        "--serial",
        "$PIXEL_SERIAL",
        "--pipeline-dir",
        "$PIPELINE_DIR",
        "--output-dir",
        "$PIXEL_LIVE_DIR",
        "--install",
        "--install-mode",
        "adb_apks",
        "--require-field-proof",
        "--force-upload-wait-seconds",
        "20",
        "--tap-watchface",
        "--strict",
    ],
    "galaxy_live_field_proof": [
        "agent_galaxy_live_test.py",
        "--serial",
        "$WATCH5_SERIAL",
        "--pipeline-dir",
        "$PIPELINE_DIR",
        "--output-dir",
        "$GALAXY_LIVE_DIR",
        "--install",
        "--require-hrv-runtime",
        "--require-field-proof",
        "--force-upload-wait-seconds",
        "20",
        "--tap-watchface",
        "--strict",
    ],
    "acceptance_run": [
        "agent_acceptance_run.py",
        "--pipeline-dir",
        "$PIPELINE_DIR",
        "--command-evidence",
        "$COMMAND_EVIDENCE",
        "--field-protocol",
        "$FIELD_PROTOCOL_DIR",
        "--final-install-evidence",
        "$FINAL_INSTALL_EVIDENCE",
        "--live-test-evidence",
        "$PIXEL_LIVE_DIR/galaxy_live_test.json",
        "$GALAXY_LIVE_DIR/galaxy_live_test.json",
        "--require-live-test-evidence",
        "--output-dir",
        "$ACCEPTANCE_DIR",
        "--strict",
    ],
}
REQUIRED_PHASE_EVIDENCE_TERMS = {
    "charging_mic_only_sensor_suppression": [
        "battery_runtime",
        "adaptive_battery_charging_sensor_suppressed=true",
        "adaptive_battery_non_mic_sensor_tracking_enabled=false",
        "adaptive_battery_mic_always_on=true",
        "mic_heartbeat",
    ],
}


def main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output-dir", type=Path, help="Write Drive-ready Agent Face payload JSON files.")
    parser.add_argument("--validate", type=Path, help="Validate a protocol directory or field_protocol.json.")
    parser.add_argument("--updated-at-ms", type=int, help="Fixed timestamp for generated payloads.")
    parser.add_argument("--cycling-zone-low-bpm", type=int, default=120)
    parser.add_argument("--cycling-zone-high-bpm", type=int, default=140)
    parser.add_argument("--format", choices=("json", "markdown"), default="json")
    parser.add_argument("--strict", action="store_true", help="Exit non-zero when protocol validation fails.")
    args = parser.parse_args(argv)

    if args.validate:
        protocol_path = protocol_json_path(args.validate)
        protocol = json.loads(protocol_path.read_text())
        validation = validate_protocol(
            protocol,
            args.validate if args.validate.is_dir() else protocol_path.parent,
            require_payload_files=True,
        )
    else:
        protocol = build_protocol(
            output_dir=args.output_dir,
            updated_at_ms=args.updated_at_ms or int(time.time() * 1000),
            cycling_zone_low_bpm=args.cycling_zone_low_bpm,
            cycling_zone_high_bpm=args.cycling_zone_high_bpm,
        )
        if args.output_dir:
            args.output_dir.mkdir(parents=True, exist_ok=True)
            write_payloads(args.output_dir, protocol["payloads"])
            write_bytes(
                args.output_dir / BACKGROUND_IMAGE_FILE_NAME,
                generated_background_png_bytes(),
            )
            write_json(
                args.output_dir / AUTHORITY_PACK_FILE_NAME,
                protocol["agent_decision_authority_pack"],
            )
            write_json(
                args.output_dir / SKILL_PACK_FILE_NAME,
                protocol["agent_skill_pack"],
            )
            write_json(
                args.output_dir / DRIVE_DISPATCH_MANIFEST_FILE_NAME,
                protocol["agent_drive_dispatch_manifest"],
            )
            write_json(args.output_dir / "field_protocol.json", protocol)
            (args.output_dir / "field_protocol.md").write_text(render_markdown(protocol))
        validation = validate_protocol(
            protocol,
            args.output_dir,
            require_payload_files=args.output_dir is not None,
        )

    result = {"protocol": compact_protocol_for_stdout(protocol), "validation": validation}
    if args.format == "markdown":
        print(render_markdown(protocol, validation))
    else:
        print(json.dumps(result, indent=2, sort_keys=True))
    return 1 if args.strict and not validation["valid"] else 0


def compact_protocol_for_stdout(protocol: dict[str, Any]) -> dict[str, Any]:
    result = dict(protocol)
    payloads = protocol.get("payloads")
    if isinstance(payloads, dict):
        result["payloads"] = {
            key: {
                "payload_file": f"{key}.json",
                "decision_id": value.get("decision_id") if isinstance(value, dict) else None,
                "feedback_key": value.get("feedback_key") if isinstance(value, dict) else None,
                "dynamic_feedback_key": (
                    value.get("dynamic_face", {}).get("feedback_key")
                    if isinstance(value, dict) and isinstance(value.get("dynamic_face"), dict)
                    else None
                ),
                "standing_directive_count": (
                    len(value.get("standing_directives", []))
                    if isinstance(value, dict) and isinstance(value.get("standing_directives"), list)
                    else 0
                ),
            }
            for key, value in payloads.items()
        }
        result["payloads_compacted_for_stdout"] = True
    dispatch = protocol.get("agent_drive_dispatch_manifest")
    if isinstance(dispatch, dict):
        result["agent_drive_dispatch_manifest"] = {
            "role": dispatch.get("role"),
            "entry_count": dispatch.get("entry_count"),
            "payload_entry_count": dispatch.get("payload_entry_count"),
            "background_entry_count": dispatch.get("background_entry_count"),
            "upload_root": dispatch.get("upload_root"),
            "target_drive_account": dispatch.get("target_drive_account"),
        }
        result["drive_dispatch_manifest_compacted_for_stdout"] = True
    return result


def build_protocol(
    *,
    output_dir: Path | None,
    updated_at_ms: int,
    cycling_zone_low_bpm: int,
    cycling_zone_high_bpm: int,
) -> dict[str, Any]:
    payloads = build_payloads(updated_at_ms, cycling_zone_low_bpm, cycling_zone_high_bpm)
    payload_refs = {
        key: str(output_dir / f"{key}.json") if output_dir else f"{key}.json"
        for key in payloads
    }
    background_ref = (
        str(output_dir / BACKGROUND_IMAGE_FILE_NAME)
        if output_dir
        else BACKGROUND_IMAGE_FILE_NAME
    )
    expected_priority_feedback = priority_feedback_contract()
    regular_cycle = agent_handoff.regular_planning_cycle_guidance()
    authority_pack = agent_handoff.decision_authority_pack(
        source="field_protocol",
        regular_cycle=regular_cycle,
    )
    skill_pack = agent_handoff.agent_skill_pack(
        source="field_protocol",
        regular_cycle=regular_cycle,
        authority_pack=authority_pack,
    )
    drive_dispatch_manifest = build_drive_dispatch_manifest(
        payloads=payloads,
        payload_refs=payload_refs,
        background_ref=background_ref,
        background_bytes=generated_background_png_bytes(),
        updated_at_ms=updated_at_ms,
    )
    phases = [
        phase(
            "pre_install_local_gate",
            "Prove local build/test state before any final install.",
            "Run `agent_command_evidence.py --preset final-local-gate --output $COMMAND_EVIDENCE --strict`.",
            ["clawhark_command_evidence with py_compile, testDebugUnitTest, assembleDebug, git diff --check all passing"],
        ),
        phase(
            "final_install",
            "Install only once at the final deployment point, then verify on-watch runtime.",
            "Run the `install_commands` section, then verify with final install evidence; do not rerun install loops unless a verifier fails and the fix is explicit.",
            ["app and WFF packages installed", "ClawHark MIC session unsilenced", "watchface tap opens ClawHark", "Watch5 Samsung IBI stream starts"],
        ),
        phase(
            "drive_background",
            "Prove Agent/Drive controls the background image path.",
            "Agent writes a Drive-only background image reference and never bundles the image in the APK.",
            ["drive_manifest agent_face_background row verified", "agent_face_background downloaded from Drive"],
            payload_ref=payload_refs["drive_background_contract"],
        ),
        phase(
            "root_selected_drive",
            "Prove normal Agent root Drive copy owns the center when local vitals are calm.",
            "Upload `root_selected_drive.json` as `ClawHark/agent_face.json`.",
            ["priority_feedback key watch5-root-selected-drive", "root:selected_drive outcome"],
            payload_ref=payload_refs["root_selected_drive"],
            expected_feedback=[
                feedback_expectation("root", "selected_drive", "watch5-root-selected-drive"),
            ],
        ),
        phase(
            "dynamic_priority_selected",
            "Prove Agent priority 80 dynamic context beats mild HR attention.",
            "Upload `priority_selected.json` and collect a calm or mild-HR window.",
            ["dynamic_context:selected outcome", "feedback key watch5-priority-smoke-dynamic-selected"],
            payload_ref=payload_refs["priority_selected"],
            expected_feedback=[
                feedback_expectation("root", "selected_drive", "watch5-priority-smoke-root-selected"),
                feedback_expectation("dynamic_context", "selected", "watch5-priority-smoke-dynamic-selected"),
            ],
        ),
        phase(
            "dynamic_priority_lost",
            "Prove local HR 110 beats Agent priority 80 without turning HR into the decision authority.",
            "Upload `priority_lost.json` and collect a high-HR window.",
            ["dynamic_context:lost_to_local outcome", "competing_mode heart_rate_high"],
            payload_ref=payload_refs["priority_lost"],
            expected_feedback=[
                feedback_expectation("root", "lost_to_local", "watch5-priority-smoke-root-lost"),
                feedback_expectation(
                    "dynamic_context",
                    "lost_to_local",
                    "watch5-priority-smoke-dynamic-lost",
                    reason="lost_to_local_heart_rate_high",
                    competing_mode="heart_rate_high",
                    priority_margin=10,
                    competitor_source="local",
                ),
            ],
        ),
        phase(
            "tie_boundaries",
            "Prove local data wins exact-priority ties for both dynamic and root Drive decisions.",
            "Upload `priority_tie.json`, then `root_tie.json`, and collect the tie samples.",
            ["zero-margin dynamic tie feedback", "zero-margin root tie feedback"],
            payload_ref=payload_refs["priority_tie"],
            expected_feedback=[
                feedback_expectation("root", "selected_drive", "urgent-weather-tie-root"),
                feedback_expectation(
                    "dynamic_context",
                    "lost_to_local",
                    "urgent-weather-tie",
                    reason="lost_to_local_heart_rate_high",
                    competing_mode="heart_rate_high",
                    priority_margin=0,
                    competitor_source="local",
                ),
                feedback_expectation(
                    "root",
                    "preempted_by_local",
                    "urgent-root-tie",
                    reason="preempted_by_local_heart_rate_high",
                    competing_mode="heart_rate_high",
                    priority_margin=0,
                    competitor_source="local",
                ),
            ],
        ),
        phase(
            "agent_over_stress",
            "Prove priority 100 Agent owns the face over stress-only physiology while logging the local stress competitor.",
            "Upload `protected_priority.json` and collect a stress-only local state if available.",
            ["dynamic_context:selected outcome", "stress_mixed_hrv_high as unprotected audit competitor"],
            payload_ref=payload_refs["protected_priority"],
            expected_feedback=[
                feedback_expectation("root", "not_evaluated", "watch5-priority-smoke-root-protected"),
                feedback_expectation(
                    "dynamic_context",
                    "selected",
                    "watch5-priority-smoke-dynamic-protected",
                    reason="selected",
                    competing_mode="stress_mixed_hrv_high",
                    priority_margin=-17,
                    competitor_source="local",
                    protected_competitor=False,
                ),
            ],
        ),
        phase(
            "mic_safety_preempt",
            "Prove microphone safety still preempts Agent and reports the overlay back.",
            "Upload `mic_preempt_dynamic.json`, then `root_mic_preempt.json`; only force a mic-rearm condition if it is safe and intentional.",
            ["dynamic_context:preempted outcome", "root:preempted outcome", "mic_rearm_required competitor from safety", "agent_overlay_audit row"],
            payload_ref=payload_refs["root_mic_preempt"],
            payload_refs=[payload_refs["mic_preempt_dynamic"], payload_refs["root_mic_preempt"]],
            expected_feedback=[
                feedback_expectation(
                    "dynamic_context",
                    "preempted",
                    "watch5-mic-preempt-priority-100",
                    reason="preempted_by_mic_rearm_required",
                    competing_mode="mic_rearm_required",
                    priority_margin=0,
                    competitor_source="safety",
                    protected_competitor=True,
                ),
                feedback_expectation(
                    "root",
                    "preempted",
                    "watch5-root-mic-preempt-priority-100",
                    reason="preempted_by_mic_rearm_required",
                    competing_mode="mic_rearm_required",
                    priority_margin=0,
                    competitor_source="safety",
                    protected_competitor=True,
                ),
            ],
        ),
        phase(
            "cycling_zone_2_ride",
            "Prove movement/cycling switches the watch into Zone 2 coaching and suppresses mental-stress presentation.",
            "Upload `cycling_zone_2.json`, then do a real cycling window long enough for fresh HR plus activity/rate evidence.",
            [
                "biking_hr rows with exact Zx HR visible text",
                "Target Z2 band visible text",
                "cycling_zone_2 low/high BPM Agent Face audit fields",
                "stress movement/exercise blocker rows",
            ],
            payload_ref=payload_refs["cycling_zone_2"],
        ),
        phase(
            "charging_mic_only_sensor_suppression",
            "Prove charging puts the watch into mic-only collection: all non-mic sensors stop, microphone proof continues.",
            "Place each watch on charge long enough for runtime health evidence, then remove it and confirm sensors resume after charging ends.",
            [
                "battery_runtime rows with Charging pressure",
                "adaptive_battery_charging_sensor_suppressed=true",
                "adaptive_battery_non_mic_sensor_tracking_enabled=false",
                "adaptive_battery_mic_always_on=true",
                "mic_heartbeat or audio-read mic proof continues during charging",
                "post-charging battery_runtime rows resume non-mic sensor tracking",
            ],
        ),
        phase(
            "post_install_export_and_acceptance",
            "Archive the fresh Pixel and Watch5 exports and let the scripts decide completion.",
            "Run the export pipeline, strict Pixel/Watch5 live field-proof gates, final install evidence helper, and `agent_acceptance_run.py --strict` with both live-test JSON artifacts.",
            [
                "agent_galaxy_live_test.py --label pixel --family pixel_watch --require-field-proof --strict passes for Pixel",
                "agent_galaxy_live_test.py --require-field-proof --strict passes for Watch5",
                "agent_acceptance_run.py receives both Pixel and Watch5 --live-test-evidence JSON artifacts",
                "acceptance_manifest.json overall_complete=true",
                "completion_audit.json has no failed or unverified requirements",
            ],
        ),
    ]
    return {
        "schema_version": 1,
        "role": "agent_field_acceptance_protocol",
        "decision_authority": "Agent",
        "watch_role": "executor_only",
        "updated_at_ms": updated_at_ms,
        "cycling_zone_2_target": {
            "low_bpm": cycling_zone_low_bpm,
            "high_bpm": cycling_zone_high_bpm,
        },
        "hard_rules": [
            "Do not stop or duty-cycle the microphone.",
            "During charging, stop non-mic sensor tracking but keep microphone capture running.",
            "Do not hard-code background images in the app.",
            "Do not treat upload/backlog plumbing as primary user-facing copy.",
            "Agent writes Drive payloads; the watch executes and reports local truth.",
        ],
        "agent_regular_planning_cycle": regular_cycle,
        "agent_decision_authority_pack": authority_pack,
        "agent_decision_authority_pack_file": (
            str(output_dir / AUTHORITY_PACK_FILE_NAME)
            if output_dir
            else AUTHORITY_PACK_FILE_NAME
        ),
        "agent_skill_pack": skill_pack,
        "agent_skill_pack_file": (
            str(output_dir / SKILL_PACK_FILE_NAME)
            if output_dir
            else SKILL_PACK_FILE_NAME
        ),
        "agent_drive_dispatch_manifest": drive_dispatch_manifest,
        "agent_drive_dispatch_manifest_file": (
            str(output_dir / DRIVE_DISPATCH_MANIFEST_FILE_NAME)
            if output_dir
            else DRIVE_DISPATCH_MANIFEST_FILE_NAME
        ),
        "expected_priority_feedback": expected_priority_feedback,
        "payloads": payloads,
        "phases": phases,
        "install_commands": [
            "adb -s \"$PIXEL_SERIAL\" install -r app/build/outputs/apk/debug/app-debug.apk",
            "adb -s \"$PIXEL_SERIAL\" install -r watchface/build/outputs/apk/debug/watchface-debug.apk",
            "skills/clawhark-watch/scripts/watch5_pro_predeploy.sh --serial \"$WATCH5_SERIAL\" --install --require-hrv-runtime",
        ],
        "install_runner_command": (
            "python3 skills/clawhark-watch/scripts/agent_field_protocol_install.py "
            "--field-protocol \"$FIELD_PROTOCOL_DIR\" "
            "--pixel-serial \"$PIXEL_SERIAL\" "
            "--watch5-serial \"$WATCH5_SERIAL\" "
            "--execute --strict"
        ),
        "final_commands": [
            "python3 skills/clawhark-watch/scripts/agent_command_evidence.py --preset final-local-gate --output \"$COMMAND_EVIDENCE\" --strict",
            "python3 skills/clawhark-watch/scripts/agent_export_pipeline.py --watch pixel=\"$PIXEL_BUNDLE\" --watch watch5=\"$WATCH5_BUNDLE\" --require-family pixel_watch --require-family samsung_watch5_pro --primary watch5 --verification-json \"$COMMAND_EVIDENCE\" --field-protocol \"$FIELD_PROTOCOL_DIR\" --output-dir \"$PIPELINE_DIR\" --strict",
            "python3 skills/clawhark-watch/scripts/agent_galaxy_live_test.py --label pixel --family pixel_watch --serial \"$PIXEL_SERIAL\" --pipeline-dir \"$PIPELINE_DIR\" --output-dir \"$PIXEL_LIVE_DIR\" --install --install-mode adb_apks --require-field-proof --force-upload-wait-seconds 20 --tap-watchface --strict",
            "python3 skills/clawhark-watch/scripts/agent_galaxy_live_test.py --serial \"$WATCH5_SERIAL\" --pipeline-dir \"$PIPELINE_DIR\" --output-dir \"$GALAXY_LIVE_DIR\" --install --require-hrv-runtime --require-field-proof --force-upload-wait-seconds 20 --tap-watchface --strict",
            "python3 skills/clawhark-watch/scripts/agent_final_install_evidence.py --pipeline-dir \"$PIPELINE_DIR\" --device pixel=pixel_watch --device watch5=samsung_watch5_pro --serial pixel=\"$PIXEL_SERIAL\" --serial watch5=\"$WATCH5_SERIAL\" --probe-adb --tap-watchface --output \"$FINAL_INSTALL_EVIDENCE\" --strict",
            "python3 skills/clawhark-watch/scripts/agent_acceptance_run.py --pipeline-dir \"$PIPELINE_DIR\" --command-evidence \"$COMMAND_EVIDENCE\" --field-protocol \"$FIELD_PROTOCOL_DIR\" --final-install-evidence \"$FINAL_INSTALL_EVIDENCE\" --live-test-evidence \"$PIXEL_LIVE_DIR/galaxy_live_test.json\" --live-test-evidence \"$GALAXY_LIVE_DIR/galaxy_live_test.json\" --require-live-test-evidence --output-dir \"$ACCEPTANCE_DIR\" --strict",
        ],
    }


def build_payloads(updated_at_ms: int, low_bpm: int, high_bpm: int) -> dict[str, dict[str, Any]]:
    return {
        "drive_background_contract": finalize(
            {
                "headline": "Background from Drive",
                "message": "Use the Drive image only.",
                "mode": "drive_background_contract",
                "priority": "normal",
                "priority_reason": "Prove background images are Drive controlled.",
                "feedback_key": "field-drive-background-contract",
                "background_image": "agent_face_background.png",
                "watchface_lines": [
                    "Drive background",
                    "No bundled image",
                    "Manifest verified",
                    "Agent controls it",
                ],
                "updated_at_ms": updated_at_ms,
            }
        ),
        "root_selected_drive": finalize(
            agent_face_payload.watch5_root_selected_drive_smoke_payload(updated_at_ms)
        ),
        "priority_selected": finalize(
            agent_face_payload.watch5_priority_smoke_payload(updated_at_ms, "selected")
        ),
        "priority_lost": finalize(
            agent_face_payload.watch5_priority_smoke_payload(updated_at_ms, "lost")
        ),
        "priority_tie": finalize(agent_face_payload.watch5_priority_tie_smoke_payload(updated_at_ms)),
        "root_tie": finalize(agent_face_payload.watch5_root_priority_tie_smoke_payload(updated_at_ms)),
        "protected_priority": finalize(
            agent_face_payload.watch5_protected_priority_smoke_payload(updated_at_ms)
        ),
        "mic_preempt_dynamic": finalize(
            agent_face_payload.watch5_mic_preempt_smoke_payload(updated_at_ms)
        ),
        "root_mic_preempt": finalize(
            agent_face_payload.watch5_root_mic_preempt_smoke_payload(updated_at_ms)
        ),
        "cycling_zone_2": finalize(
            {
                "headline": "Zone 2 ride",
                "message": "Keep the ride steady in Zone 2.",
                "mode": "cycling_zone_2_protocol",
                "priority": "normal",
                "priority_reason": "Set Agent's preferred Zone 2 band; local cycling overlay owns the face during the ride.",
                "feedback_key": "field-cycling-zone-2",
                "cycling_zone_2_low_bpm": low_bpm,
                "cycling_zone_2_high_bpm": high_bpm,
                "watchface_lines": [
                    "Zone 2 target",
                    f"{low_bpm}-{high_bpm} bpm",
                    "Ride steady",
                    "Watch coaches HR",
                ],
                "items": [
                    {
                        "kind": "field_protocol",
                        "text": "Collect explicit biking or inferred cycling with accepted HR.",
                    }
                ],
                "updated_at_ms": updated_at_ms,
            }
        ),
    }


def build_drive_dispatch_manifest(
    *,
    payloads: dict[str, dict[str, Any]],
    payload_refs: dict[str, str],
    background_ref: str,
    background_bytes: bytes,
    updated_at_ms: int,
) -> dict[str, Any]:
    payload_entries = []
    for key in REQUIRED_PAYLOAD_KEYS:
        payload = dict_value(payloads.get(key))
        payload_bytes = json_payload_bytes(payload)
        controlled_lab = key in CONTROLLED_LAB_DIAGNOSTIC_PAYLOAD_KEYS
        publish_command = watch_account_publish_command(
            source_file=payload_refs.get(key, f"{key}.json"),
            payload=payload,
            controlled_lab=controlled_lab,
        )
        expected_after_upload = [
            "watch downloads ClawHark/agent_face.json from Drive",
            "clawhark_status.json reports payload_fingerprint_verified=true",
            "Drive-root proof reports active_command_manifest.status=ready",
            "watchface_decision_trace remains Agent-owned unless a live overlay is justified",
        ]
        if controlled_lab:
            expected_after_upload.append(
                "restore a live-safe Agent payload immediately after controlled priority-learning evidence is collected"
            )
        payload_entries.append(
            {
                "kind": "agent_face_payload",
                "payload_key": key,
                "source_file": payload_refs.get(key, f"{key}.json"),
                "drive_path": DRIVE_AGENT_FACE_PATH,
                "content_type": "application/json",
                "upload_mode": "overwrite",
                "sha256": sha256_hex(payload_bytes),
                "byte_count": len(payload_bytes),
                "decision_id": payload.get("decision_id"),
                "feedback_key": payload.get("feedback_key"),
                "background_image": payload.get("background_image"),
                "visible_copy_class": (
                    "controlled_lab_diagnostic" if controlled_lab else "live_safe_agent_copy"
                ),
                "requires_controlled_lab_phase": controlled_lab,
                "requires_allow_diagnostic_watchface_copy": controlled_lab,
                "watch_account_publish_command": publish_command,
                "expected_after_upload": expected_after_upload,
            }
        )
    background_entry = {
        "kind": "agent_face_background",
        "source_file": background_ref,
        "drive_path": DRIVE_BACKGROUND_IMAGE_PATH,
        "content_type": "image/png",
        "upload_mode": "overwrite",
        "max_byte_count": agent_payload_contract.MAX_BACKGROUND_BYTES,
        "sha256": sha256_hex(background_bytes),
        "byte_count": len(background_bytes),
        "required_before_payload_keys": [
            key
            for key in REQUIRED_PAYLOAD_KEYS
            if dict_value(payloads.get(key)).get("background_image") == BACKGROUND_IMAGE_FILE_NAME
        ],
        "expected_after_upload": [
            "watch downloads agent_face_background.png from Drive",
            "drive_manifest includes agent_face_background verification",
            "final install proof matches cached Drive metadata and image bytes",
        ],
    }
    entries = [background_entry] + payload_entries
    return {
        "schema_version": 1,
        "role": "agent_drive_dispatch_manifest",
        "decision_authority": "Agent",
        "watch_role": "executor_only",
        "control_plane": "Drive",
        "not_just_in_time": True,
        "updated_at_ms": updated_at_ms,
        "target_drive_account": "same_google_account_connected_on_watch",
        "upload_root": "ClawHark",
        "background_max_bytes": agent_payload_contract.MAX_BACKGROUND_BYTES,
        "dispatch_order": [
            "upload agent_face_background.png before any payload that references it",
            "for each field phase, overwrite ClawHark/agent_face.json with the named payload JSON",
            "use --allow-diagnostic-watchface-copy only for controlled priority-learning lab phases",
            "restore a live-safe Agent payload after any controlled diagnostic phase",
            "trigger ACTION_REFRESH_AGENT_FACE or wait for Agent Face sync before collecting evidence",
        ],
        "live_safe_publisher_guard": {
            "default": "diagnostic_visible_watchface_copy_refused",
            "controlled_lab_flag": ALLOW_DIAGNOSTIC_WATCHFACE_COPY_FLAG,
            "publish_helper": PUBLISH_HELPER_COMMAND,
            "live_safe_payload_keys": LIVE_SAFE_PAYLOAD_KEYS,
            "controlled_lab_diagnostic_payload_keys": sorted(CONTROLLED_LAB_DIAGNOSTIC_PAYLOAD_KEYS),
        },
        "must_not": [
            "stop_or_duty_cycle_microphone",
            "hard_code_background_image",
            "upload_to_a_google_account_not_connected_on_the_watch",
            "treat_local_payload_file_as_drive_proof",
            "leave_diagnostic_watchface_copy_as_the_live_agent_face",
        ],
        "verification_fields": [
            "agent_face_control_plane_verified",
            "payload_fingerprint_verified",
            "drive_marker_sha256_valid",
            "active_command_manifest.status",
            "active_command_manifest.ready",
            "active_command_manifest.agent_face_json.local_sha256",
            "agent_face_background_download_verified",
            "watchface_decision_trace_verified",
        ],
        "active_command_manifest_required": True,
        "active_command_manifest_success_criteria": [
            "active_command_manifest.status is ready",
            "active_command_manifest.ready is true",
            "active_command_manifest.agent_face_json.local_sha256 matches the uploaded payload",
            "active_command_manifest.referenced_background matches the uploaded Drive background when referenced",
        ],
        "entry_count": len(entries),
        "payload_entry_count": len(payload_entries),
        "background_entry_count": 1,
        "entries": entries,
    }


def watch_account_publish_command(
    *,
    source_file: str,
    payload: dict[str, Any],
    controlled_lab: bool,
) -> str:
    source_name = Path(source_file).name
    background_arg = (
        f"--background \"$FIELD_PROTOCOL_DIR/{BACKGROUND_IMAGE_FILE_NAME}\""
        if payload.get("background_image") == BACKGROUND_IMAGE_FILE_NAME
        else "--no-background"
    )
    lab_arg = f" {ALLOW_DIAGNOSTIC_WATCHFACE_COPY_FLAG}" if controlled_lab else ""
    return (
        f"{PUBLISH_HELPER_COMMAND} --serial \"$WATCH5_SERIAL\" "
        f"--payload \"$FIELD_PROTOCOL_DIR/{source_name}\" {background_arg}{lab_arg} --timeout 120"
    )


def finalize(payload: dict[str, Any]) -> dict[str, Any]:
    updated_at_ms = int(payload.get("updated_at_ms") or int(time.time() * 1000))
    payload["updated_at_ms"] = updated_at_ms
    payload.setdefault("decision_authority", "Agent")
    payload.setdefault("watch_role", "executor_only")
    payload.setdefault("control_plane", "Drive")
    payload.setdefault("executor_boundary", "execute_agent_with_jit_overlay_and_safety_feedback")
    payload.setdefault("payload_schema_version", agent_face_payload.AGENT_FACE_PAYLOAD_SCHEMA_VERSION)
    payload.setdefault("decision_epoch_ms", updated_at_ms)
    payload.setdefault("decision_id", agent_face_payload.default_decision_id(payload))
    payload.setdefault("expires_at_ms", updated_at_ms + agent_face_payload.DEFAULT_AGENT_PAYLOAD_TTL_MS)
    return agent_face_payload.finalize_payload(payload, [], [])


def phase(
    phase_id: str,
    goal: str,
    action: str,
    evidence: list[str],
    *,
    payload_ref: str | None = None,
    payload_refs: list[str] | None = None,
    expected_feedback: list[dict[str, Any]] | None = None,
) -> dict[str, Any]:
    result = {
        "id": phase_id,
        "goal": goal,
        "action": action,
        "required_evidence": evidence,
    }
    if payload_ref:
        result["payload_file"] = payload_ref
    if payload_refs:
        result["payload_files"] = payload_refs
    if expected_feedback:
        result["expected_feedback"] = expected_feedback
    return result


def feedback_expectation(
    target: str,
    outcome: str,
    feedback_key: str,
    *,
    reason: str | None = None,
    competing_mode: str | None = None,
    priority_margin: int | None = None,
    competitor_source: str | None = None,
    protected_competitor: bool | None = None,
) -> dict[str, Any]:
    result: dict[str, Any] = {
        "target": target,
        "outcome": outcome,
        "feedback_key": feedback_key,
    }
    optional = {
        "reason": reason,
        "competing_mode": competing_mode,
        "priority_margin": priority_margin,
        "competitor_source": competitor_source,
        "protected_competitor": protected_competitor,
    }
    result.update({key: value for key, value in optional.items() if value is not None})
    return result


def priority_feedback_contract() -> dict[str, Any]:
    return {
        "schema_version": 1,
        "role": "watch5_priority_learning_expected_feedback",
        "analyzer_preset": "watch5-priority-learning",
        "min_feedback_keys": analyze_war_logs.WATCH5_PRIORITY_LEARNING_MIN_KEYS,
        "required_keys": list(analyze_war_logs.WATCH5_PRIORITY_LEARNING_KEYS),
        "required_targets": list(analyze_war_logs.WATCH5_PRIORITY_LEARNING_TARGETS),
        "required_target_outcomes": list(analyze_war_logs.WATCH5_PRIORITY_LEARNING_TARGET_OUTCOMES),
        "required_competitor_sources": list(
            analyze_war_logs.WATCH5_PRIORITY_LEARNING_COMPETITOR_SOURCES
        ),
        "required_events": [
            parse_feedback_event_requirement(value)
            for value in analyze_war_logs.WATCH5_PRIORITY_LEARNING_EVENTS
        ],
        "analyzer_arguments": watch5_priority_learning_analyzer_arguments(),
    }


def parse_feedback_event_requirement(value: str) -> dict[str, Any]:
    parts = value.split(":")
    if len(parts) not in {5, 6}:
        raise ValueError(f"invalid priority feedback event requirement: {value}")
    target, outcome, reason, competing_mode, margin_text = parts[:5]
    event = {
        "target": target,
        "outcome": outcome,
        "reason": reason,
        "competing_mode": competing_mode,
        "priority_margin": int(margin_text),
    }
    if len(parts) == 6:
        event["feedback_key"] = parts[5]
    return event


def feedback_event_requirement_string(event: dict[str, Any]) -> str:
    parts = [
        clean_string(event.get("target")) or "",
        clean_string(event.get("outcome")) or "",
        clean_string(event.get("reason")) or "",
        clean_string(event.get("competing_mode")) or "",
        str(int_value(event.get("priority_margin"))),
    ]
    feedback_key = clean_string(event.get("feedback_key"))
    if feedback_key:
        parts.append(feedback_key)
    return ":".join(parts)


def watch5_priority_learning_analyzer_arguments() -> list[str]:
    args = [
        "--watch5-priority-learning",
        "--require-priority-feedback",
        "--require-priority-feedback-signatures",
        "--require-priority-feedback-embedded-signatures",
        "--require-priority-feedback-freshness",
        "--require-priority-feedback-decay",
        "--require-priority-feedback-protected-competitor",
        "--require-priority-feedback-unprotected-competitor",
        "--require-priority-feedback-schema-version=1",
        "--require-priority-feedback-decision-signature-version=1",
        "--require-priority-feedback-embedded-decision-signature-version=1",
        f"--min-priority-feedback-keys={analyze_war_logs.WATCH5_PRIORITY_LEARNING_MIN_KEYS}",
    ]
    args.extend(
        f"--require-priority-feedback-target={value}"
        for value in analyze_war_logs.WATCH5_PRIORITY_LEARNING_TARGETS
    )
    args.extend(
        f"--require-priority-feedback-target-outcome={value}"
        for value in analyze_war_logs.WATCH5_PRIORITY_LEARNING_TARGET_OUTCOMES
    )
    args.extend(
        f"--require-priority-feedback-competitor-source={value}"
        for value in analyze_war_logs.WATCH5_PRIORITY_LEARNING_COMPETITOR_SOURCES
    )
    args.extend(
        f"--require-priority-feedback-key={value}"
        for value in analyze_war_logs.WATCH5_PRIORITY_LEARNING_KEYS
    )
    args.extend(
        f"--require-priority-feedback-event={value}"
        for value in analyze_war_logs.WATCH5_PRIORITY_LEARNING_EVENTS
    )
    return args


def write_payloads(output_dir: Path, payloads: dict[str, dict[str, Any]]) -> None:
    for name, payload in payloads.items():
        write_json(output_dir / f"{name}.json", payload)


def validate_protocol(
    protocol: dict[str, Any],
    base_dir: Path | None = None,
    *,
    require_payload_files: bool = False,
) -> dict[str, Any]:
    failures: list[str] = []
    warnings: list[str] = []
    if protocol.get("role") != "agent_field_acceptance_protocol":
        failures.append("role is not agent_field_acceptance_protocol")
    if protocol.get("decision_authority") != "Agent":
        failures.append("decision_authority is not Agent")
    if protocol.get("watch_role") != "executor_only":
        failures.append("watch_role is not executor_only")

    hard_rules = [str(rule).lower() for rule in list_value(protocol.get("hard_rules"))]
    if not any("duty-cycle the microphone" in rule for rule in hard_rules):
        failures.append("hard rule missing no duty-cycle microphone constraint")
    if not any("hard-code background" in rule for rule in hard_rules):
        failures.append("hard rule missing no hard-coded background constraint")
    if not any("agent writes drive payloads" in rule for rule in hard_rules):
        failures.append("hard rule missing Agent Drive payload ownership")
    regular_cycle_check = agent_handoff.validate_regular_planning_cycle(
        dict_value(protocol.get("agent_regular_planning_cycle"))
    )
    if not regular_cycle_check["ok"]:
        failures.append("agent_regular_planning_cycle invalid")
    authority_pack_check = agent_handoff.validate_decision_authority_pack(
        dict_value(protocol.get("agent_decision_authority_pack"))
    )
    if not authority_pack_check["ok"]:
        failures.append("agent_decision_authority_pack invalid")
    skill_pack_check = agent_handoff.validate_agent_skill_pack(
        dict_value(protocol.get("agent_skill_pack"))
    )
    if not skill_pack_check["ok"]:
        failures.append("agent_skill_pack invalid")
    drive_dispatch_report = validate_drive_dispatch_manifest(
        dict_value(protocol.get("agent_drive_dispatch_manifest")),
        dict_value(protocol.get("payloads")),
        base_dir=base_dir,
        require_files=require_payload_files,
    )
    failures.extend(
        f"agent_drive_dispatch_manifest {failure}"
        for failure in drive_dispatch_report["failures"]
    )
    warnings.extend(
        f"agent_drive_dispatch_manifest {warning}"
        for warning in drive_dispatch_report["warnings"]
    )
    if base_dir is not None:
        pack_file = base_dir / AUTHORITY_PACK_FILE_NAME
        if not pack_file.is_file():
            message = f"{pack_file} missing"
            if require_payload_files:
                failures.append(message)
            else:
                warnings.append(message)
        else:
            try:
                file_pack = json.loads(pack_file.read_text())
            except json.JSONDecodeError:
                failures.append(f"{pack_file} is not valid JSON")
            else:
                file_pack_check = agent_handoff.validate_decision_authority_pack(
                    dict_value(file_pack)
                )
                if not file_pack_check["ok"]:
                    failures.append(f"{pack_file} agent_decision_authority_pack invalid")
                if file_pack != protocol.get("agent_decision_authority_pack"):
                    failures.append(f"{pack_file} does not match protocol authority pack")
        skill_pack_file = base_dir / SKILL_PACK_FILE_NAME
        if not skill_pack_file.is_file():
            message = f"{skill_pack_file} missing"
            if require_payload_files:
                failures.append(message)
            else:
                warnings.append(message)
        else:
            try:
                file_skill_pack = json.loads(skill_pack_file.read_text())
            except json.JSONDecodeError:
                failures.append(f"{skill_pack_file} is not valid JSON")
            else:
                file_skill_pack_check = agent_handoff.validate_agent_skill_pack(
                    dict_value(file_skill_pack)
                )
                if not file_skill_pack_check["ok"]:
                    failures.append(f"{skill_pack_file} agent_skill_pack invalid")
                if file_skill_pack != protocol.get("agent_skill_pack"):
                    failures.append(f"{skill_pack_file} does not match protocol skill pack")
        dispatch_manifest_file = base_dir / DRIVE_DISPATCH_MANIFEST_FILE_NAME
        if not dispatch_manifest_file.is_file():
            message = f"{dispatch_manifest_file} missing"
            if require_payload_files:
                failures.append(message)
            else:
                warnings.append(message)
        else:
            try:
                file_dispatch_manifest = json.loads(dispatch_manifest_file.read_text())
            except json.JSONDecodeError:
                failures.append(f"{dispatch_manifest_file} is not valid JSON")
            else:
                if file_dispatch_manifest != protocol.get("agent_drive_dispatch_manifest"):
                    failures.append(f"{dispatch_manifest_file} does not match protocol Drive dispatch manifest")

    phase_ids = [
        str(item.get("id"))
        for item in list_value(protocol.get("phases"))
        if isinstance(item, dict)
    ]
    missing_phases = [phase_id for phase_id in REQUIRED_PHASE_IDS if phase_id not in phase_ids]
    if missing_phases:
        failures.append("missing phases: " + ", ".join(missing_phases))
    validate_required_phase_evidence(protocol, failures)

    payloads = dict_value(protocol.get("payloads"))
    missing_payloads = [key for key in REQUIRED_PAYLOAD_KEYS if key not in payloads]
    if missing_payloads:
        failures.append("missing payloads: " + ", ".join(missing_payloads))
    for key in REQUIRED_PAYLOAD_KEYS:
        payload = dict_value(payloads.get(key))
        if payload and int_value(payload.get("updated_at_ms")) <= 0:
            failures.append(f"{key} missing updated_at_ms")
        if payload and not clean_string(payload.get("feedback_key")):
            failures.append(f"{key} missing feedback_key")
        if payload:
            contract = agent_payload_contract.validate_payload_contract(payload, label=key)
            if not contract["valid"]:
                failures.extend(f"{key} contract {failure}" for failure in contract["failures"])
        if base_dir is not None:
            payload_file = base_dir / f"{key}.json"
            if not payload_file.is_file():
                message = f"{payload_file} missing"
                if require_payload_files:
                    failures.append(message)
                else:
                    warnings.append(message)
            else:
                try:
                    file_payload = json.loads(payload_file.read_text())
                except json.JSONDecodeError:
                    failures.append(f"{payload_file} is not valid JSON")
                else:
                    if not isinstance(file_payload, dict):
                        failures.append(f"{payload_file} must be a JSON object")
                    elif payload:
                        if file_payload.get("feedback_key") != payload.get("feedback_key"):
                            failures.append(f"{payload_file} feedback_key does not match protocol")
                        file_contract = agent_payload_contract.validate_payload_contract(
                            file_payload,
                            label=str(payload_file),
                        )
                        if not file_contract["valid"]:
                            failures.extend(
                                f"{payload_file} contract {failure}"
                                for failure in file_contract["failures"]
                            )

    background = dict_value(payloads.get("drive_background_contract"))
    if background and not clean_string(background.get("background_image")):
        failures.append("drive_background_contract missing background_image")
    cycling = dict_value(payloads.get("cycling_zone_2"))
    low = int_value(cycling.get("cycling_zone_2_low_bpm"))
    high = int_value(cycling.get("cycling_zone_2_high_bpm"))
    if cycling and not (low > 0 and high > low):
        failures.append("cycling_zone_2 payload has invalid Zone 2 range")

    install_commands = [str(command) for command in list_value(protocol.get("install_commands"))]
    validate_commands(
        install_commands,
        REQUIRED_INSTALL_COMMAND_TERMS,
        "install_commands",
        failures,
    )
    install_runner_command = clean_string(protocol.get("install_runner_command"))
    validate_commands(
        [install_runner_command] if install_runner_command else [],
        REQUIRED_INSTALL_RUNNER_TERMS,
        "install_runner_command",
        failures,
    )
    final_commands = [str(command) for command in list_value(protocol.get("final_commands"))]
    validate_commands(final_commands, REQUIRED_FINAL_COMMAND_TERMS, "final_commands", failures)

    payload_feedback_sources = feedback_sources_by_key(payloads)
    phase_feedback = phase_expected_feedback(protocol)
    validate_expected_priority_feedback(
        dict_value(protocol.get("expected_priority_feedback")),
        payload_feedback_sources,
        phase_feedback,
        failures,
    )

    return {
        "valid": not failures,
        "failures": failures,
        "warnings": warnings,
        "phase_count": len(phase_ids),
        "payload_count": len(payloads),
        "install_command_count": len(install_commands),
        "payload_feedback_key_count": len(payload_feedback_sources),
        "regular_planning_cycle_ok": bool(regular_cycle_check["ok"]),
        "regular_planning_cycle_missing": regular_cycle_check["missing"],
        "agent_decision_authority_pack_ok": bool(authority_pack_check["ok"]),
        "agent_decision_authority_pack_missing": authority_pack_check["missing"],
        "agent_skill_pack_ok": bool(skill_pack_check["ok"]),
        "agent_skill_pack_missing": skill_pack_check["missing"],
        "agent_drive_dispatch_manifest_ok": bool(drive_dispatch_report["valid"]),
        "agent_drive_dispatch_manifest": drive_dispatch_report,
        "phase_expected_feedback_key_count": len(
            {expectation["feedback_key"] for expectation in phase_feedback}
        ),
        "required_phases": REQUIRED_PHASE_IDS,
        "required_payloads": REQUIRED_PAYLOAD_KEYS,
        "required_install_commands": list(REQUIRED_INSTALL_COMMAND_TERMS),
        "required_authority_pack_file": AUTHORITY_PACK_FILE_NAME,
        "required_skill_pack_file": SKILL_PACK_FILE_NAME,
        "required_drive_dispatch_manifest_file": DRIVE_DISPATCH_MANIFEST_FILE_NAME,
        "required_background_image_file": BACKGROUND_IMAGE_FILE_NAME,
    }


def validate_required_phase_evidence(protocol: dict[str, Any], failures: list[str]) -> None:
    phases = {
        clean_string(item.get("id")): item
        for item in list_value(protocol.get("phases"))
        if isinstance(item, dict)
    }
    for phase_id, required_terms in REQUIRED_PHASE_EVIDENCE_TERMS.items():
        phase_item = dict_value(phases.get(phase_id))
        if not phase_item:
            continue
        text = phase_search_text(phase_item)
        missing = [
            term
            for term in required_terms
            if term.lower() not in text
        ]
        if missing:
            failures.append(
                f"{phase_id} missing required evidence terms: " + ", ".join(missing)
            )


def phase_search_text(phase_item: dict[str, Any]) -> str:
    parts = [
        clean_string(phase_item.get("goal")) or "",
        clean_string(phase_item.get("action")) or "",
    ]
    parts.extend(str(value) for value in list_value(phase_item.get("required_evidence")))
    return "\n".join(parts).lower()


def validate_drive_dispatch_manifest(
    manifest: dict[str, Any],
    payloads: dict[str, Any],
    *,
    base_dir: Path | None,
    require_files: bool,
) -> dict[str, Any]:
    failures: list[str] = []
    warnings: list[str] = []
    entries = [entry for entry in list_value(manifest.get("entries")) if isinstance(entry, dict)]
    payload_entries = {
        clean_string(entry.get("payload_key")): entry
        for entry in entries
        if clean_string(entry.get("kind")) == "agent_face_payload"
        and clean_string(entry.get("payload_key"))
    }
    background_entries = [
        entry
        for entry in entries
        if clean_string(entry.get("kind")) == "agent_face_background"
    ]

    if manifest.get("schema_version") != 1:
        failures.append("schema_version must be 1")
    if manifest.get("role") != "agent_drive_dispatch_manifest":
        failures.append("role is not agent_drive_dispatch_manifest")
    if manifest.get("decision_authority") != "Agent":
        failures.append("decision_authority is not Agent")
    if manifest.get("watch_role") != "executor_only":
        failures.append("watch_role is not executor_only")
    if manifest.get("control_plane") != "Drive":
        failures.append("control_plane is not Drive")
    if manifest.get("not_just_in_time") is not True:
        failures.append("not_just_in_time must be true")
    if manifest.get("target_drive_account") != "same_google_account_connected_on_watch":
        failures.append("target_drive_account must be same_google_account_connected_on_watch")
    if manifest.get("upload_root") != "ClawHark":
        failures.append("upload_root must be ClawHark")
    if int_value(manifest.get("entry_count")) != len(entries):
        failures.append("entry_count mismatch")
    if int_value(manifest.get("payload_entry_count")) != len(payload_entries):
        failures.append("payload_entry_count mismatch")
    if int_value(manifest.get("background_entry_count")) != len(background_entries):
        failures.append("background_entry_count mismatch")
    if int_value(manifest.get("background_max_bytes")) != agent_payload_contract.MAX_BACKGROUND_BYTES:
        failures.append(
            f"background_max_bytes must be {agent_payload_contract.MAX_BACKGROUND_BYTES}"
        )
    must_not = string_set(manifest.get("must_not"))
    for required in (
        "stop_or_duty_cycle_microphone",
        "hard_code_background_image",
        "upload_to_a_google_account_not_connected_on_the_watch",
        "treat_local_payload_file_as_drive_proof",
        "leave_diagnostic_watchface_copy_as_the_live_agent_face",
    ):
        if required not in must_not:
            failures.append(f"must_not missing {required}")
    guard = dict_value(manifest.get("live_safe_publisher_guard"))
    if not guard:
        failures.append("live_safe_publisher_guard missing")
    else:
        if guard.get("default") != "diagnostic_visible_watchface_copy_refused":
            failures.append("live_safe_publisher_guard default must refuse diagnostic visible copy")
        if guard.get("controlled_lab_flag") != ALLOW_DIAGNOSTIC_WATCHFACE_COPY_FLAG:
            failures.append(
                f"live_safe_publisher_guard controlled_lab_flag must be {ALLOW_DIAGNOSTIC_WATCHFACE_COPY_FLAG}"
            )
        if guard.get("publish_helper") != PUBLISH_HELPER_COMMAND:
            failures.append(f"live_safe_publisher_guard publish_helper must be {PUBLISH_HELPER_COMMAND}")
        if string_set(guard.get("live_safe_payload_keys")) != set(LIVE_SAFE_PAYLOAD_KEYS):
            failures.append("live_safe_publisher_guard live_safe_payload_keys mismatch")
        if string_set(guard.get("controlled_lab_diagnostic_payload_keys")) != CONTROLLED_LAB_DIAGNOSTIC_PAYLOAD_KEYS:
            failures.append("live_safe_publisher_guard controlled_lab_diagnostic_payload_keys mismatch")
    verification_fields = string_set(manifest.get("verification_fields"))
    for required in (
        "agent_face_control_plane_verified",
        "payload_fingerprint_verified",
        "drive_marker_sha256_valid",
        "active_command_manifest.status",
        "active_command_manifest.ready",
        "active_command_manifest.agent_face_json.local_sha256",
        "agent_face_background_download_verified",
        "watchface_decision_trace_verified",
    ):
        if required not in verification_fields:
            failures.append(f"verification_fields missing {required}")
    if manifest.get("active_command_manifest_required") is not True:
        failures.append("active_command_manifest_required must be true")
    active_success = string_set(manifest.get("active_command_manifest_success_criteria"))
    for required in (
        "active_command_manifest.status is ready",
        "active_command_manifest.ready is true",
        "active_command_manifest.agent_face_json.local_sha256 matches the uploaded payload",
    ):
        if required not in active_success:
            failures.append(f"active_command_manifest_success_criteria missing {required}")

    missing_payload_entries = [key for key in REQUIRED_PAYLOAD_KEYS if key not in payload_entries]
    if missing_payload_entries:
        failures.append("missing payload entries: " + ", ".join(missing_payload_entries))
    for key in REQUIRED_PAYLOAD_KEYS:
        payload = dict_value(payloads.get(key))
        entry = dict_value(payload_entries.get(key))
        if not entry:
            continue
        expected_bytes = json_payload_bytes(payload)
        expected_sha = sha256_hex(expected_bytes)
        if entry.get("drive_path") != DRIVE_AGENT_FACE_PATH:
            failures.append(f"{key} drive_path must be {DRIVE_AGENT_FACE_PATH}")
        if entry.get("content_type") != "application/json":
            failures.append(f"{key} content_type must be application/json")
        if entry.get("upload_mode") != "overwrite":
            failures.append(f"{key} upload_mode must be overwrite")
        if entry.get("sha256") != expected_sha:
            failures.append(f"{key} sha256 mismatch")
        if int_value(entry.get("byte_count")) != len(expected_bytes):
            failures.append(f"{key} byte_count mismatch")
        if entry.get("decision_id") != payload.get("decision_id"):
            failures.append(f"{key} decision_id mismatch")
        if entry.get("feedback_key") != payload.get("feedback_key"):
            failures.append(f"{key} feedback_key mismatch")
        if entry.get("background_image") != payload.get("background_image"):
            failures.append(f"{key} background_image mismatch")
        controlled_lab = key in CONTROLLED_LAB_DIAGNOSTIC_PAYLOAD_KEYS
        expected_visible_class = "controlled_lab_diagnostic" if controlled_lab else "live_safe_agent_copy"
        if entry.get("visible_copy_class") != expected_visible_class:
            failures.append(f"{key} visible_copy_class must be {expected_visible_class}")
        if entry.get("requires_controlled_lab_phase") is not controlled_lab:
            failures.append(f"{key} requires_controlled_lab_phase mismatch")
        if entry.get("requires_allow_diagnostic_watchface_copy") is not controlled_lab:
            failures.append(f"{key} requires_allow_diagnostic_watchface_copy mismatch")
        publish_command = clean_string(entry.get("watch_account_publish_command"))
        if not publish_command:
            failures.append(f"{key} watch_account_publish_command missing")
        else:
            expected_source = f"$FIELD_PROTOCOL_DIR/{Path(str(entry.get('source_file'))).name}"
            required_terms = [
                PUBLISH_HELPER_COMMAND,
                "--serial",
                "$WATCH5_SERIAL",
                "--payload",
                expected_source,
                "--timeout 120",
            ]
            for required in required_terms:
                if required not in publish_command:
                    failures.append(f"{key} watch_account_publish_command missing {required}")
            if payload.get("background_image") == BACKGROUND_IMAGE_FILE_NAME:
                if f"--background \"$FIELD_PROTOCOL_DIR/{BACKGROUND_IMAGE_FILE_NAME}\"" not in publish_command:
                    failures.append(f"{key} watch_account_publish_command missing background argument")
            elif "--no-background" not in publish_command:
                failures.append(f"{key} watch_account_publish_command missing --no-background")
            if controlled_lab and ALLOW_DIAGNOSTIC_WATCHFACE_COPY_FLAG not in publish_command:
                failures.append(
                    f"{key} controlled lab payload missing {ALLOW_DIAGNOSTIC_WATCHFACE_COPY_FLAG}"
                )
            if not controlled_lab and ALLOW_DIAGNOSTIC_WATCHFACE_COPY_FLAG in publish_command:
                failures.append(
                    f"{key} live-safe payload must not use {ALLOW_DIAGNOSTIC_WATCHFACE_COPY_FLAG}"
                )
        expected_after = string_set(entry.get("expected_after_upload"))
        if controlled_lab and not any("restore a live-safe Agent payload" in item for item in expected_after):
            failures.append(f"{key} controlled lab payload missing restore-live-safe evidence action")
        validate_dispatch_file(
            entry,
            expected_bytes,
            base_dir=base_dir,
            require_files=require_files,
            failures=failures,
            warnings=warnings,
        )

    if len(background_entries) != 1:
        failures.append("must include exactly one agent_face_background entry")
    else:
        background_entry = background_entries[0]
        background_bytes = generated_background_png_bytes()
        if background_entry.get("drive_path") != DRIVE_BACKGROUND_IMAGE_PATH:
            failures.append(f"background drive_path must be {DRIVE_BACKGROUND_IMAGE_PATH}")
        if background_entry.get("content_type") != "image/png":
            failures.append("background content_type must be image/png")
        if background_entry.get("upload_mode") != "overwrite":
            failures.append("background upload_mode must be overwrite")
        if int_value(background_entry.get("max_byte_count")) != agent_payload_contract.MAX_BACKGROUND_BYTES:
            failures.append(
                f"background max_byte_count must be {agent_payload_contract.MAX_BACKGROUND_BYTES}"
            )
        if background_entry.get("sha256") != sha256_hex(background_bytes):
            failures.append("background sha256 mismatch")
        if int_value(background_entry.get("byte_count")) != len(background_bytes):
            failures.append("background byte_count mismatch")
        if int_value(background_entry.get("byte_count")) > agent_payload_contract.MAX_BACKGROUND_BYTES:
            failures.append("background byte_count exceeds watch limit")
        required_before = string_set(background_entry.get("required_before_payload_keys"))
        expected_before = {
            key
            for key in REQUIRED_PAYLOAD_KEYS
            if dict_value(payloads.get(key)).get("background_image") == BACKGROUND_IMAGE_FILE_NAME
        }
        if required_before != expected_before:
            failures.append("background required_before_payload_keys mismatch")
        validate_dispatch_file(
            background_entry,
            background_bytes,
            base_dir=base_dir,
            require_files=require_files,
            failures=failures,
            warnings=warnings,
        )

    return {
        "valid": not failures,
        "failures": failures,
        "warnings": warnings,
        "entry_count": len(entries),
        "payload_entry_count": len(payload_entries),
        "background_entry_count": len(background_entries),
        "missing_payload_entries": missing_payload_entries,
    }


def validate_dispatch_file(
    entry: dict[str, Any],
    expected_bytes: bytes,
    *,
    base_dir: Path | None,
    require_files: bool,
    failures: list[str],
    warnings: list[str],
) -> None:
    if base_dir is None:
        return
    source_file = clean_string(entry.get("source_file"))
    if not source_file:
        failures.append("dispatch entry missing source_file")
        return
    source_path = base_dir / Path(source_file).name
    if not source_path.is_file():
        message = f"{source_path} missing"
        if require_files:
            failures.append(message)
        else:
            warnings.append(message)
        return
    data = source_path.read_bytes()
    if data != expected_bytes:
        failures.append(f"{source_path} bytes do not match dispatch manifest")


def validate_commands(
    commands: list[str],
    required_terms_by_label: dict[str, list[str]],
    field_name: str,
    failures: list[str],
) -> None:
    for label, required_terms in required_terms_by_label.items():
        script_name = required_terms[0]
        candidates = [item for item in commands if script_name in item]
        if any(all(term in command for term in required_terms[1:]) for command in candidates):
            continue
        if not candidates:
            failures.append(f"{field_name} missing {script_name}")
            continue
        command = max(
            candidates,
            key=lambda item: sum(1 for term in required_terms[1:] if term in item),
        )
        missing_terms = [term for term in required_terms[1:] if term not in command]
        if missing_terms:
            failures.append(
                f"{field_name} {label} missing required terms: "
                + ", ".join(missing_terms)
            )


def validate_expected_priority_feedback(
    contract: dict[str, Any],
    payload_feedback_sources: dict[str, set[str]],
    phase_feedback: list[dict[str, Any]],
    failures: list[str],
) -> None:
    if not contract:
        failures.append("expected_priority_feedback missing")
        return
    if contract.get("role") != "watch5_priority_learning_expected_feedback":
        failures.append("expected_priority_feedback role is not watch5_priority_learning_expected_feedback")
    if contract.get("analyzer_preset") != "watch5-priority-learning":
        failures.append("expected_priority_feedback analyzer_preset is not watch5-priority-learning")
    if int_value(contract.get("min_feedback_keys")) < analyze_war_logs.WATCH5_PRIORITY_LEARNING_MIN_KEYS:
        failures.append(
            "expected_priority_feedback min_feedback_keys below analyzer watch5-priority-learning minimum"
        )

    required_keys = set(analyze_war_logs.WATCH5_PRIORITY_LEARNING_KEYS)
    missing_contract_keys = sorted(required_keys - string_set(contract.get("required_keys")))
    if missing_contract_keys:
        failures.append(
            "expected_priority_feedback missing required_keys: "
            + ", ".join(missing_contract_keys)
        )

    expected_targets = set(analyze_war_logs.WATCH5_PRIORITY_LEARNING_TARGETS)
    missing_targets = sorted(expected_targets - string_set(contract.get("required_targets")))
    if missing_targets:
        failures.append(
            "expected_priority_feedback missing required_targets: "
            + ", ".join(missing_targets)
        )

    expected_target_outcomes = set(analyze_war_logs.WATCH5_PRIORITY_LEARNING_TARGET_OUTCOMES)
    missing_target_outcomes = sorted(
        expected_target_outcomes - string_set(contract.get("required_target_outcomes"))
    )
    if missing_target_outcomes:
        failures.append(
            "expected_priority_feedback missing required_target_outcomes: "
            + ", ".join(missing_target_outcomes)
        )

    expected_sources = set(analyze_war_logs.WATCH5_PRIORITY_LEARNING_COMPETITOR_SOURCES)
    missing_sources = sorted(
        expected_sources - string_set(contract.get("required_competitor_sources"))
    )
    if missing_sources:
        failures.append(
            "expected_priority_feedback missing required_competitor_sources: "
            + ", ".join(missing_sources)
        )

    expected_events = set(analyze_war_logs.WATCH5_PRIORITY_LEARNING_EVENTS)
    contract_events = {
        feedback_event_requirement_string(dict_value(event))
        for event in list_value(contract.get("required_events"))
        if isinstance(event, dict)
    }
    missing_contract_events = sorted(expected_events - contract_events)
    if missing_contract_events:
        failures.append(
            "expected_priority_feedback missing required_events: "
            + ", ".join(missing_contract_events)
        )

    missing_arguments = sorted(
        set(watch5_priority_learning_analyzer_arguments())
        - string_set(contract.get("analyzer_arguments"))
    )
    if missing_arguments:
        failures.append(
            "expected_priority_feedback missing analyzer_arguments: "
            + ", ".join(missing_arguments)
        )

    missing_payload_keys = sorted(required_keys - set(payload_feedback_sources))
    if missing_payload_keys:
        failures.append(
            "expected_priority_feedback required keys not backed by payloads: "
            + ", ".join(missing_payload_keys)
        )

    phase_keys = {expectation["feedback_key"] for expectation in phase_feedback}
    missing_phase_keys = sorted(required_keys - phase_keys)
    if missing_phase_keys:
        failures.append(
            "expected_priority_feedback required keys not covered by phases: "
            + ", ".join(missing_phase_keys)
        )

    phase_target_outcomes = {
        f"{expectation['target']}:{expectation['outcome']}" for expectation in phase_feedback
    }
    missing_phase_outcomes = sorted(expected_target_outcomes - phase_target_outcomes)
    if missing_phase_outcomes:
        failures.append(
            "expected_priority_feedback required target outcomes not covered by phases: "
            + ", ".join(missing_phase_outcomes)
        )

    phase_sources = {
        expectation["competitor_source"]
        for expectation in phase_feedback
        if clean_string(expectation.get("competitor_source"))
    }
    missing_phase_sources = sorted(expected_sources - phase_sources)
    if missing_phase_sources:
        failures.append(
            "expected_priority_feedback required competitor sources not covered by phases: "
            + ", ".join(missing_phase_sources)
        )

    phase_events = {
        feedback_event_requirement_string(expectation)
        for expectation in phase_feedback
        if complete_feedback_event(expectation)
    }
    missing_phase_events = sorted(expected_events - phase_events)
    if missing_phase_events:
        failures.append(
            "expected_priority_feedback required events not covered by phases: "
            + ", ".join(missing_phase_events)
        )

    for expectation in phase_feedback:
        key = expectation["feedback_key"]
        target = expectation["target"]
        if target not in payload_feedback_sources.get(key, set()):
            failures.append(
                "expected_priority_feedback "
                f"{key} for {target} is not backed by a {target} payload feedback_key"
            )


def feedback_sources_by_key(payloads: dict[str, Any]) -> dict[str, set[str]]:
    sources: dict[str, set[str]] = {}
    for payload in payloads.values():
        payload_dict = dict_value(payload)
        root_key = clean_string(payload_dict.get("feedback_key"))
        if root_key:
            sources.setdefault(root_key, set()).add("root")
        dynamic_key = clean_string(dict_value(payload_dict.get("dynamic_face")).get("feedback_key"))
        if dynamic_key:
            sources.setdefault(dynamic_key, set()).add("dynamic_context")
    return sources


def phase_expected_feedback(protocol: dict[str, Any]) -> list[dict[str, Any]]:
    expectations: list[dict[str, Any]] = []
    for item in list_value(protocol.get("phases")):
        phase_item = dict_value(item)
        for raw in list_value(phase_item.get("expected_feedback")):
            expectation = dict_value(raw)
            target = clean_string(expectation.get("target"))
            outcome = clean_string(expectation.get("outcome"))
            feedback_key = clean_string(expectation.get("feedback_key"))
            if not target or not outcome or not feedback_key:
                continue
            normalized = dict(expectation)
            normalized["target"] = target
            normalized["outcome"] = outcome
            normalized["feedback_key"] = feedback_key
            expectations.append(normalized)
    return expectations


def complete_feedback_event(expectation: dict[str, Any]) -> bool:
    return (
        clean_string(expectation.get("target")) is not None
        and clean_string(expectation.get("outcome")) is not None
        and clean_string(expectation.get("reason")) is not None
        and clean_string(expectation.get("competing_mode")) is not None
        and clean_string(expectation.get("feedback_key")) is not None
        and "priority_margin" in expectation
    )


def protocol_json_path(path: Path) -> Path:
    return path / "field_protocol.json" if path.is_dir() else path


def render_markdown(protocol: dict[str, Any], validation: dict[str, Any] | None = None) -> str:
    lines = [
        "# Agent Field Acceptance Protocol",
        "",
        "Agent decides Drive payloads. The watch executes them and reports live local truth.",
        "",
        "## Phases",
        "",
    ]
    for item in protocol["phases"]:
        lines.append(f"- {item['id']}: {item['goal']}")
    lines += [
        "",
        "## Agent Authority Pack",
        "",
        f"- `{AUTHORITY_PACK_FILE_NAME}` tells Agent what it owns, what the watch executes, and what local overlays are allowed.",
        f"- `{SKILL_PACK_FILE_NAME}` tells Agent which regular decision skills to run over uploaded evidence before writing the next Drive payload.",
        f"- `{DRIVE_DISPATCH_MANIFEST_FILE_NAME}` tells Agent/operator which exact files to upload to Drive and which hashes the watch must report back.",
        "",
        "## Drive Dispatch",
        "",
        f"- Background image: `{BACKGROUND_IMAGE_FILE_NAME}` -> `{DRIVE_BACKGROUND_IMAGE_PATH}`.",
        f"- Agent Face payloads: `*.json` -> `{DRIVE_AGENT_FACE_PATH}` one phase at a time.",
        "- Upload only to the same Google account connected on the watch; local files are preparation artifacts, not Drive proof.",
        "",
        "## Install Commands",
        "",
    ]
    lines.extend(f"- `{command}`" for command in protocol["install_commands"])
    if protocol.get("install_runner_command"):
        lines += [
            "",
            "Install runner:",
            "",
            f"- `{protocol['install_runner_command']}`",
        ]
    lines += [
        "",
        "## Final Commands",
        "",
    ]
    lines.extend(f"- `{command}`" for command in protocol["final_commands"])
    if validation is not None:
        lines += [
            "",
            "## Validation",
            "",
            f"- Valid: {'yes' if validation['valid'] else 'no'}",
            f"- Failures: {', '.join(validation['failures']) or 'none'}",
            f"- Warnings: {', '.join(validation['warnings']) or 'none'}",
        ]
    return "\n".join(lines)


def write_json(path: Path, data: dict[str, Any]) -> None:
    path.write_bytes(json_payload_bytes(data))


def write_bytes(path: Path, data: bytes) -> None:
    path.write_bytes(data)


def json_payload_bytes(data: dict[str, Any]) -> bytes:
    return (json.dumps(data, indent=2, sort_keys=True) + "\n").encode("utf-8")


def sha256_hex(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def generated_background_png_bytes(width: int = 240, height: int = 240) -> bytes:
    pixels = bytearray()
    cx = width / 2.0
    cy = height / 2.0
    for y in range(height):
        pixels.append(0)
        for x in range(width):
            nx = (x - cx) / width
            ny = (y - cy) / height
            color = [8, 10, 13]
            if 0.02 <= y / height <= 0.34:
                leaf = abs(nx) < (0.23 - 0.35 * abs((y / height) - 0.20))
                side_leaf = abs(nx + 0.18) < 0.08 and 0.12 <= y / height <= 0.32
                side_leaf = side_leaf or (abs(nx - 0.18) < 0.08 and 0.12 <= y / height <= 0.32)
                if leaf or side_leaf:
                    color = [34, 138, 83]
            body = ((x - cx) / 58.0) ** 2 + ((y - height * 0.58) / 76.0) ** 2 <= 1.0
            if body:
                stripe = ((x + y) // 18) % 2 == 0 or ((x - y) // 18) % 2 == 0
                color = [228, 166, 44] if stripe else [246, 199, 65]
                if ((x + y) // 18) % 2 == 0 and ((x - y) // 18) % 2 == 0:
                    color = [178, 117, 34]
            glow = max(0.0, 1.0 - (nx * nx + ny * ny) * 5.5)
            if not body:
                color = [
                    min(255, int(channel + glow * accent))
                    for channel, accent in zip(color, (12, 18, 20))
                ]
            pixels.extend(color)
    return png_rgb(width, height, bytes(pixels))


def png_rgb(width: int, height: int, raw_scanlines: bytes) -> bytes:
    def chunk(kind: bytes, data: bytes) -> bytes:
        length = len(data).to_bytes(4, "big")
        crc = zlib.crc32(kind + data).to_bytes(4, "big")
        return length + kind + data + crc

    header = (
        width.to_bytes(4, "big")
        + height.to_bytes(4, "big")
        + bytes([8, 2, 0, 0, 0])
    )
    return (
        b"\x89PNG\r\n\x1a\n"
        + chunk(b"IHDR", header)
        + chunk(b"IDAT", zlib.compress(raw_scanlines, level=9))
        + chunk(b"IEND", b"")
    )


def dict_value(value: Any) -> dict[str, Any]:
    return value if isinstance(value, dict) else {}


def list_value(value: Any) -> list[Any]:
    return value if isinstance(value, list) else []


def string_set(value: Any) -> set[str]:
    return {
        text
        for item in list_value(value)
        if (text := clean_string(item)) is not None
    }


def int_value(value: Any) -> int:
    if isinstance(value, bool):
        return int(value)
    if isinstance(value, int):
        return value
    if isinstance(value, float):
        return int(value)
    return 0


def clean_string(value: Any) -> str | None:
    if not isinstance(value, str):
        return None
    stripped = value.strip()
    return stripped or None


if __name__ == "__main__":
    raise SystemExit(main(sys.argv[1:]))
