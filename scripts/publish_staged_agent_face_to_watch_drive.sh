#!/usr/bin/env bash
set -euo pipefail

SERIAL=""
PAYLOAD="build/agent_pipeline_current/field_protocol/drive_background_contract.json"
BACKGROUND=""
NO_BACKGROUND="false"
ALLOW_DIAGNOSTIC_COPY="false"
TIMEOUT_SECONDS=120
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "$SCRIPT_DIR/.." && pwd)"
PAYLOAD_CONTRACT="$REPO_ROOT/skills/clawhark-watch/scripts/agent_payload_contract.py"
AGENT_FACE_PAYLOAD_LIB="$REPO_ROOT/skills/clawhark-watch/scripts"

usage() {
  cat <<'USAGE'
Usage: scripts/publish_staged_agent_face_to_watch_drive.sh --serial SERIAL [--payload FILE] [--background FILE|--no-background] [--allow-diagnostic-watchface-copy] [--timeout SECONDS]

Stages a Agent agent_face.json payload inside the ClawHark app sandbox, asks
the watch app to publish it to the same Drive account already linked on the
watch, then waits until the normal Drive download cache contains the payload.

The payload is validated with agent_payload_contract.py before any ADB command.
When the payload references background_image, pass the matching local image with
--background or keep the image next to the payload under that exact file name.
By default, visible watchface copy that looks like a diagnostic/priority smoke
test is refused so a live watch does not get lab text as its main Agent face.
USAGE
}

while [[ $# -gt 0 ]]; do
  case "$1" in
    --serial)
      SERIAL="${2:-}"
      shift 2
      ;;
    --payload)
      PAYLOAD="${2:-}"
      shift 2
      ;;
    --background)
      BACKGROUND="${2:-}"
      shift 2
      ;;
    --no-background)
      NO_BACKGROUND="true"
      BACKGROUND=""
      shift
      ;;
    --allow-diagnostic-watchface-copy)
      ALLOW_DIAGNOSTIC_COPY="true"
      shift
      ;;
    --timeout)
      TIMEOUT_SECONDS="${2:-}"
      shift 2
      ;;
    -h|--help)
      usage
      exit 0
      ;;
    *)
      echo "Unknown argument: $1" >&2
      usage >&2
      exit 2
      ;;
  esac
done

if [[ -z "$SERIAL" ]]; then
  echo "--serial is required" >&2
  exit 2
fi
if [[ ! -s "$PAYLOAD" ]]; then
  echo "Payload file missing or empty: $PAYLOAD" >&2
  exit 2
fi
if [[ ! -s "$PAYLOAD_CONTRACT" ]]; then
  echo "Payload contract script missing: $PAYLOAD_CONTRACT" >&2
  exit 2
fi

VALIDATION_ROOT="$(mktemp -d)"
cleanup() {
  rm -rf "$VALIDATION_ROOT"
}
trap cleanup EXIT

NORMALIZED_PAYLOAD="$VALIDATION_ROOT/agent_face.json"
if ! NORMALIZE_OUTPUT="$(python3 - "$PAYLOAD" "$NORMALIZED_PAYLOAD" "$AGENT_FACE_PAYLOAD_LIB" <<'PY' 2>&1
import sys
from pathlib import Path

source = Path(sys.argv[1])
destination = Path(sys.argv[2])
sys.path.insert(0, sys.argv[3])

import agent_face_payload

destination.write_text(agent_face_payload.normalized_json_object_text(source.read_text()), encoding="utf-8")
PY
)"; then
  printf '%s\n' "$NORMALIZE_OUTPUT" >&2
  exit 2
fi

if [[ "$ALLOW_DIAGNOSTIC_COPY" != "true" ]]; then
  if ! WATCHFACE_COPY_OUTPUT="$(python3 - "$NORMALIZED_PAYLOAD" <<'PY' 2>&1
import json
import re
import sys

with open(sys.argv[1], encoding="utf-8") as handle:
    payload = json.load(handle)

patterns = [
    r"\bsmoke\b",
    r"\broot selected\b",
    r"\bdrive copy wins\b",
    r"\bnormal vitals\b",
    r"\bpriority\s*\d+\b",
    r"\bselected phase\b",
    r"\bfeedback key active\b",
    r"\bhr\s*110\s*competes\b",
]
compiled = [re.compile(pattern, re.IGNORECASE) for pattern in patterns]

def clean(value):
    return " ".join(str(value).split())

def add_text(values, label, value):
    if isinstance(value, str) and value.strip():
        values.append((label, clean(value)))
    elif isinstance(value, list):
        for index, item in enumerate(value):
            if isinstance(item, str) and item.strip():
                values.append((f"{label}[{index}]", clean(item)))

visible = []
for key in ("headline", "title", "message", "body", "mode", "priority_reason", "priorityReason"):
    add_text(visible, key, payload.get(key))
for key in ("watchface_lines", "watchFaceLines", "watch_face_lines"):
    add_text(visible, key, payload.get(key))
for key in ("watchface", "watch_face", "watchFace"):
    nested = payload.get(key)
    if isinstance(nested, dict):
        for nested_key in ("lines", "headline", "title", "message", "body", "text"):
            add_text(visible, f"{key}.{nested_key}", nested.get(nested_key))
    else:
        add_text(visible, key, nested)

dynamic = payload.get("dynamic_face") or payload.get("dynamicFace")
if isinstance(dynamic, dict):
    for key in (
        "large_text",
        "largeText",
        "headline",
        "title",
        "message",
        "body",
        "mode",
        "priority_reason",
        "priorityReason",
        "watchface_lines",
        "watchFaceLines",
        "watch_face_lines",
    ):
        add_text(visible, f"dynamic_face.{key}", dynamic.get(key))

violations = []
for label, text in visible:
    for pattern in compiled:
        if pattern.search(text):
            violations.append(f"{label}: {text}")
            break

if violations:
    print("diagnostic watchface copy refused; pass --allow-diagnostic-watchface-copy only for a controlled lab phase")
    for item in violations[:12]:
        print(f"- {item}")
    raise SystemExit(1)
PY
)"; then
    printf '%s\n' "$WATCHFACE_COPY_OUTPUT" >&2
    exit 2
  fi
fi

EXPECTED_SHA="$(shasum -a 256 "$NORMALIZED_PAYLOAD" | awk '{print $1}')"
PAYLOAD_BACKGROUND_NAME="$(
  python3 - "$NORMALIZED_PAYLOAD" <<'PY'
import json
import sys

with open(sys.argv[1], encoding="utf-8") as handle:
    payload = json.load(handle)
for key in ("background_image", "backgroundImage", "background_image_file", "backgroundImageFile"):
    value = payload.get(key)
    if isinstance(value, str) and value.strip():
        print(value.strip())
        break
PY
)"

if [[ -n "$PAYLOAD_BACKGROUND_NAME" ]]; then
  if ! python3 - "$PAYLOAD_BACKGROUND_NAME" <<'PY'
import re
import sys

name = sys.argv[1]
extension = name.rsplit(".", 1)[-1].lower() if "." in name else ""
safe = (
    bool(re.fullmatch(r"[A-Za-z0-9._ -]{1,96}", name))
    and name not in {".", ".."}
    and "/" not in name
    and "\\" not in name
    and extension in {"png", "jpg", "jpeg"}
)
raise SystemExit(0 if safe else 1)
PY
  then
    if ! CONTRACT_OUTPUT="$(python3 "$PAYLOAD_CONTRACT" --file "$PAYLOAD" --strict 2>&1)"; then
      printf '%s\n' "$CONTRACT_OUTPUT" >&2
    else
      echo "background_image must be a safe Drive image file name" >&2
    fi
    exit 2
  fi
fi

if [[ "$NO_BACKGROUND" == "true" && -n "$PAYLOAD_BACKGROUND_NAME" ]]; then
  echo "Payload references background_image '$PAYLOAD_BACKGROUND_NAME' but --no-background was requested" >&2
  exit 2
fi
if [[ -n "$PAYLOAD_BACKGROUND_NAME" && -z "$BACKGROUND" ]]; then
  payload_dir="$(cd "$(dirname "$PAYLOAD")" && pwd)"
  for candidate in \
    "$payload_dir/$PAYLOAD_BACKGROUND_NAME" \
    "$payload_dir/agent_face_background.png" \
    "$REPO_ROOT/build/agent_pipeline_current/field_protocol/$PAYLOAD_BACKGROUND_NAME" \
    "$REPO_ROOT/build/agent_pipeline_current/field_protocol/agent_face_background.png"; do
    if [[ -s "$candidate" ]]; then
      BACKGROUND="$candidate"
      break
    fi
  done
fi
if [[ -n "$PAYLOAD_BACKGROUND_NAME" && -z "$BACKGROUND" ]]; then
  echo "Payload references background_image '$PAYLOAD_BACKGROUND_NAME'; pass --background FILE or stage that file next to the payload" >&2
  exit 2
fi
if [[ -z "$PAYLOAD_BACKGROUND_NAME" && -n "$BACKGROUND" ]]; then
  echo "Payload has no background_image; omit --background or use --no-background for neutral fallback" >&2
  exit 2
fi
if [[ -n "$BACKGROUND" && ! -s "$BACKGROUND" ]]; then
  echo "Background file missing or empty: $BACKGROUND" >&2
  exit 2
fi

CONTRACT_ARGS=(--drive-root "$VALIDATION_ROOT" --strict)
if [[ -n "$PAYLOAD_BACKGROUND_NAME" ]]; then
  cp "$BACKGROUND" "$VALIDATION_ROOT/$PAYLOAD_BACKGROUND_NAME"
  CONTRACT_ARGS+=(--require-background)
fi
if ! CONTRACT_OUTPUT="$(python3 "$PAYLOAD_CONTRACT" "${CONTRACT_ARGS[@]}" 2>&1)"; then
  printf '%s\n' "$CONTRACT_OUTPUT" >&2
  exit 2
fi

remote_quote() {
  python3 - "$1" <<'PY'
import shlex
import sys

print(shlex.quote(sys.argv[1]))
PY
}

stage_file_to_watch() {
  local source_file="$1"
  local target_name="$2"
  local safe_target
  safe_target="$(basename "$target_name" | tr -c 'A-Za-z0-9._-' '_')"
  local tmp_file="/data/local/tmp/clawhark_stage_$$_$safe_target"
  local quoted_tmp
  local quoted_target
  quoted_tmp="$(remote_quote "$tmp_file")"
  quoted_target="$(remote_quote "files/field_control/$target_name")"

  adb -s "$SERIAL" push "$source_file" "$tmp_file" >/dev/null
  adb -s "$SERIAL" shell "run-as ai.etti.clawhark cp $quoted_tmp $quoted_target"
  adb -s "$SERIAL" shell "rm -f $quoted_tmp" >/dev/null 2>&1 || true
}

adb -s "$SERIAL" get-state >/dev/null
adb -s "$SERIAL" shell run-as ai.etti.clawhark rm -rf files/field_control
adb -s "$SERIAL" shell run-as ai.etti.clawhark mkdir -p files/field_control
stage_file_to_watch "$NORMALIZED_PAYLOAD" "agent_face.json"

if [[ -n "$PAYLOAD_BACKGROUND_NAME" ]]; then
  stage_file_to_watch "$BACKGROUND" "$PAYLOAD_BACKGROUND_NAME"
fi

adb -s "$SERIAL" shell am start \
  -n ai.etti.clawhark/.MainActivity \
  -a ai.etti.clawhark.PUBLISH_STAGED_AGENT_FACE \
  --ez publish_staged_agent_face true >/dev/null

deadline=$((SECONDS + TIMEOUT_SECONDS))
while (( SECONDS < deadline )); do
  CURRENT_SHA="$(
    adb -s "$SERIAL" shell run-as ai.etti.clawhark sha256sum files/status/agent_face.json \
      2>/dev/null | awk '{print $1}' | tr -d '\r' || true
  )"
  if [[ "$CURRENT_SHA" == "$EXPECTED_SHA" ]]; then
    echo "Agent Face Drive publish verified on watch: $EXPECTED_SHA"
    exit 0
  fi
  sleep 2
done

echo "Timed out waiting for watch Drive cache to match $EXPECTED_SHA" >&2
exit 1
