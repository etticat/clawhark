#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
APP_PACKAGE="ai.etti.clawhark"
DRIVE_FOLDER_NAME="ClawHark"
DAY="$(date +%F)"
FROM_DATE=""
TO_DATE=""
STAMP="$(date +%Y%m%d-%H%M%S)"
OUT_DIR="${HOME}/Downloads/clawhark-war-logs-${STAMP}"
SERIAL="${ADB_SERIAL:-}"
USE_ADB=true
DELETE_AFTER_DOWNLOAD=false
RUN_ANALYZER=true
REQUIRE_COMPLETE=false
COLLECTION_INCOMPLETE=false
DOWNLOAD_RECORDINGS=true
CREDS_FILE="${CLAWHARK_CREDENTIALS:-${CLAW_HARK_CREDENTIALS:-${HOME}/.clawhark/credentials.json}}"

usage() {
  cat <<'EOF'
Usage: bash watch_pull.sh [options]

Drive-first ClawHark collection for days when ADB is unreliable.

Options:
  --day YYYY-MM-DD          Pull one Drive day (default: today)
  --from YYYY-MM-DD         First Drive day to pull, inclusive
  --to YYYY-MM-DD           Last Drive day to pull, inclusive
  --require-complete        Fail on missing days or diagnostic sequence/hash gaps
  --out DIR                 Output bundle directory
  --serial SERIAL           ADB serial for fallback pull
  --no-adb                  Skip ADB fallback
  --delete-after-download   Delete downloaded root audio files from Drive after local file size is verified
  --no-recordings           Skip Drive root audio download
  --no-analyze              Skip analyze_war_logs.py summary generation
  -h, --help                Show this help

Credentials:
  Prefer CLAW_HARK_DRIVE_CLIENT_ID, optional CLAW_HARK_DRIVE_CLIENT_SECRET,
  and CLAW_HARK_DRIVE_REFRESH_TOKEN. If unset, the script reads
  CLAWHARK_CREDENTIALS or ~/.clawhark/credentials.json:
    {"client_id":"...","client_secret":"","refresh_token":"..."}
EOF
}

while [[ $# -gt 0 ]]; do
  case "$1" in
    --day)
      DAY="${2:?missing --day value}"
      FROM_DATE="$DAY"
      TO_DATE="$DAY"
      shift 2
      ;;
    --from)
      FROM_DATE="${2:?missing --from value}"
      shift 2
      ;;
    --to)
      TO_DATE="${2:?missing --to value}"
      shift 2
      ;;
    --require-complete)
      REQUIRE_COMPLETE=true
      shift
      ;;
    --out)
      OUT_DIR="${2:?missing --out value}"
      shift 2
      ;;
    --serial)
      SERIAL="${2:?missing --serial value}"
      shift 2
      ;;
    --no-adb)
      USE_ADB=false
      shift
      ;;
    --delete-after-download)
      DELETE_AFTER_DOWNLOAD=true
      shift
      ;;
    --no-recordings)
      DOWNLOAD_RECORDINGS=false
      shift
      ;;
    --no-analyze)
      RUN_ANALYZER=false
      shift
      ;;
    -h|--help)
      usage
      exit 0
      ;;
    *)
      echo "Unknown option: $1" >&2
      usage >&2
      exit 2
      ;;
  esac
done

FROM_DATE="${FROM_DATE:-$DAY}"
TO_DATE="${TO_DATE:-$FROM_DATE}"
if ! DATE_RANGE="$(python3 - "$FROM_DATE" "$TO_DATE" <<'PY'
import datetime as dt
import sys

try:
    start = dt.date.fromisoformat(sys.argv[1])
    end = dt.date.fromisoformat(sys.argv[2])
except ValueError as exc:
    print(f"invalid ISO date: {exc}", file=sys.stderr)
    raise SystemExit(2)
if end < start:
    print("--to must be on or after --from", file=sys.stderr)
    raise SystemExit(2)
while start <= end:
    print(start.isoformat())
    start += dt.timedelta(days=1)
PY
)"; then
  exit 2
fi
if [[ "$REQUIRE_COMPLETE" == true && "$RUN_ANALYZER" != true ]]; then
  echo "--require-complete cannot be combined with --no-analyze" >&2
  exit 2
fi

mkdir -p "$OUT_DIR"
MANIFEST="${OUT_DIR}/MANIFEST.txt"
: > "$MANIFEST"

log() {
  printf '%s\n' "$*"
  printf '%s\n' "$*" >> "$MANIFEST"
}

fail() {
  log "FAIL $*"
  exit 1
}

require_cmd() {
  command -v "$1" >/dev/null 2>&1 || fail "missing required command: $1"
}

require_cmd curl
require_cmd python3

json_value() {
  python3 - "$1" "$2" <<'PY'
import json, sys
path, key = sys.argv[1], sys.argv[2]
try:
    with open(path, "r", encoding="utf-8") as handle:
        value = json.load(handle)
    for part in key.split("."):
        if isinstance(value, list):
            value = value[int(part)]
        else:
            value = value[part]
    if value is None:
        sys.exit(1)
    print(value)
except Exception:
    sys.exit(1)
PY
}

json_file_ids() {
  python3 - "$1" <<'PY'
import json, sys
with open(sys.argv[1], "r", encoding="utf-8") as handle:
    data = json.load(handle)
for item in data.get("files", []):
    print("\t".join([
        item.get("id", ""),
        item.get("name", ""),
        item.get("mimeType", ""),
        item.get("modifiedTime", ""),
        str(item.get("size", "")),
        item.get("md5Checksum", ""),
    ]))
PY
}

urlencode() {
  python3 - "$1" <<'PY'
import sys, urllib.parse
print(urllib.parse.quote(sys.argv[1], safe=""))
PY
}

drive_literal() {
  python3 - "$1" <<'PY'
import sys
print(sys.argv[1].replace("\\", "\\\\").replace("'", "\\'"))
PY
}

safe_path_component() {
  python3 - "$1" <<'PY'
import re
import sys

value = re.sub(r"[\\/\x00-\x1f]+", "_", sys.argv[1]).strip()
if value in {"", ".", ".."}:
    value = "unnamed"
print(value[:180])
PY
}

CLIENT_ID="${CLAW_HARK_DRIVE_CLIENT_ID:-}"
CLIENT_SECRET="${CLAW_HARK_DRIVE_CLIENT_SECRET:-}"
REFRESH_TOKEN="${CLAW_HARK_DRIVE_REFRESH_TOKEN:-}"

if [[ -f "$CREDS_FILE" ]]; then
  if [[ -z "$CLIENT_ID" ]]; then CLIENT_ID="$(json_value "$CREDS_FILE" client_id || true)"; fi
  if [[ -z "$CLIENT_SECRET" ]]; then CLIENT_SECRET="$(json_value "$CREDS_FILE" client_secret || true)"; fi
  if [[ -z "$REFRESH_TOKEN" ]]; then REFRESH_TOKEN="$(json_value "$CREDS_FILE" refresh_token || true)"; fi
fi

ACCESS_TOKEN=""
if [[ -z "$CLIENT_ID" || -z "$REFRESH_TOKEN" ]]; then
  log "WARN Drive credentials unavailable; set CLAW_HARK_DRIVE_CLIENT_ID and CLAW_HARK_DRIVE_REFRESH_TOKEN"
  log "WARN or provide CLAWHARK_CREDENTIALS / ${HOME}/.clawhark/credentials.json"
  log "WARN skipping Drive pull and continuing to ADB fallback"
else
  TOKEN_JSON="${OUT_DIR}/drive-token-response.json"
  TOKEN_ARGS=(
    -sS -o "$TOKEN_JSON" -w '%{http_code}'
    -X POST 'https://oauth2.googleapis.com/token'
    --data-urlencode "client_id=${CLIENT_ID}"
    --data-urlencode "refresh_token=${REFRESH_TOKEN}"
    --data-urlencode 'grant_type=refresh_token'
  )
  if [[ -n "$CLIENT_SECRET" ]]; then
    TOKEN_ARGS+=(--data-urlencode "client_secret=${CLIENT_SECRET}")
  fi
  TOKEN_HTTP="$(curl "${TOKEN_ARGS[@]}")"

  if [[ "$TOKEN_HTTP" != "200" ]]; then
    rm -f "$TOKEN_JSON"
    log "WARN Drive token refresh failed HTTP ${TOKEN_HTTP}; continuing to ADB fallback"
  else
    ACCESS_TOKEN="$(json_value "$TOKEN_JSON" access_token)"
    rm -f "$TOKEN_JSON"
    log "Drive token refreshed"
  fi
fi

drive_get() {
  local url="$1"
  local out="$2"
  local code
  code="$(curl -sS -o "$out" -w '%{http_code}' -H "Authorization: Bearer ${ACCESS_TOKEN}" "$url")"
  if [[ "$code" != 2* ]]; then
    log "WARN Drive GET failed HTTP ${code}: ${url}"
    return 1
  fi
}

drive_query() {
  local query="$1"
  local out="$2"
  local fields="${3:-files(id,name,mimeType,modifiedTime,createdTime,size,md5Checksum)}"
  local encoded_query encoded_fields page_file page_token=""
  encoded_query="$(urlencode "$query")"
  encoded_fields="$(urlencode "nextPageToken,${fields}")"
  page_file="${out}.page"
  rm -f "$out" "$page_file"
  while true; do
    local page_arg=""
    if [[ -n "$page_token" ]]; then
      page_arg="&pageToken=$(urlencode "$page_token")"
    fi
    drive_get "https://www.googleapis.com/drive/v3/files?q=${encoded_query}&fields=${encoded_fields}&orderBy=modifiedTime%20desc&pageSize=1000${page_arg}" "$page_file" || return 1
    python3 - "$out" "$page_file" <<'PY'
import json
import pathlib
import sys

target = pathlib.Path(sys.argv[1])
page = json.loads(pathlib.Path(sys.argv[2]).read_text(encoding="utf-8"))
merged = {"files": []}
if target.is_file():
    merged = json.loads(target.read_text(encoding="utf-8"))
merged.setdefault("files", []).extend(page.get("files", []))
target.write_text(json.dumps(merged, separators=(",", ":")), encoding="utf-8")
PY
    page_token="$(json_value "$page_file" nextPageToken 2>/dev/null || true)"
    [[ -z "$page_token" ]] && break
  done
  rm -f "$page_file"
}

download_file() {
  local file_id="$1"
  local dest="$2"
  local expected_size="${3:-}"
  local expected_md5="${4:-}"
  local modified_time="${5:-}"
  local tmp="${dest}.partial"
  mkdir -p "$(dirname "$dest")"
  local code
  code="$(curl -sS -L -o "$tmp" -w '%{http_code}' -H "Authorization: Bearer ${ACCESS_TOKEN}" "https://www.googleapis.com/drive/v3/files/${file_id}?alt=media")"
  if [[ "$code" != 2* ]]; then
    rm -f "$tmp"
    log "WARN download failed HTTP ${code}: ${dest}"
    return 1
  fi
  if [[ -n "$expected_size" && "$expected_size" != "None" && "$expected_size" != "" ]]; then
    local actual_size
    actual_size="$(wc -c < "$tmp" | tr -d ' ')"
    if [[ "$actual_size" != "$expected_size" ]]; then
      rm -f "$tmp"
      log "WARN size mismatch for ${dest}: expected=${expected_size} actual=${actual_size}"
      return 1
    fi
  fi
  if [[ -n "$expected_md5" ]]; then
    local actual_md5
    actual_md5="$(python3 - "$tmp" <<'PY'
import hashlib
import pathlib
import sys

digest = hashlib.md5()
with pathlib.Path(sys.argv[1]).open("rb") as handle:
    for chunk in iter(lambda: handle.read(1024 * 1024), b""):
        digest.update(chunk)
print(digest.hexdigest())
PY
)"
    if [[ "$actual_md5" != "$expected_md5" ]]; then
      rm -f "$tmp"
      log "WARN checksum mismatch for ${dest}: expected=${expected_md5} actual=${actual_md5}"
      return 1
    fi
  fi
  mv "$tmp" "$dest"
  printf '%s\t%s\t%s\t%s\t%s\n' "$file_id" "$dest" "$expected_size" "$expected_md5" "$modified_time" >> "${OUT_DIR}/downloaded-drive-files.tsv"
  log "Downloaded ${dest}"
}

delete_drive_file() {
  local file_id="$1"
  local name="$2"
  local code
  code="$(curl -sS -o /dev/null -w '%{http_code}' -X DELETE -H "Authorization: Bearer ${ACCESS_TOKEN}" "https://www.googleapis.com/drive/v3/files/${file_id}")"
  if [[ "$code" == "204" || "$code" == "200" ]]; then
    log "Deleted Drive file after verified download: ${name}"
    printf '%s\t%s\n' "$file_id" "$name" >> "${OUT_DIR}/deleted-drive-files.txt"
  else
    log "WARN delete failed HTTP ${code}: ${name}"
  fi
}

find_folder_id() {
  local name="$1"
  local parent_id="${2:-}"
  local out="$3"
  local literal query
  literal="$(drive_literal "$name")"
  query="name='${literal}' and mimeType='application/vnd.google-apps.folder' and trashed=false"
  if [[ -n "$parent_id" ]]; then
    query="${query} and '${parent_id}' in parents"
  fi
  drive_query "$query" "$out" 'files(id,name,mimeType,modifiedTime,createdTime)' || return 1
  json_value "$out" files.0.id 2>/dev/null || true
}

download_children() {
  local parent_id="$1"
  local dest_dir="$2"
  local label="$3"
  local include_regex="${4:-.*}"
  local list_file="${OUT_DIR}/drive-${label}-search.json"
  local query="'${parent_id}' in parents and trashed=false"
  local downloaded=0
  drive_query "$query" "$list_file" || return 0
  while IFS=$'\t' read -r file_id name mime_type modified_time size md5_checksum; do
    [[ -z "$file_id" || -z "$name" ]] && continue
    [[ "$mime_type" == "application/vnd.google-apps.folder" ]] && continue
    if ! python3 - "$name" "$include_regex" <<'PY'
import re, sys
sys.exit(0 if re.search(sys.argv[2], sys.argv[1], re.I) else 1)
PY
    then
      continue
    fi
    local safe_name destination
    safe_name="$(safe_path_component "$name")"
    destination="${dest_dir}/${safe_name}"
    if [[ -e "$destination" ]]; then
      destination="${dest_dir}/${safe_name}__${file_id}"
    fi
    if download_file "$file_id" "$destination" "$size" "$md5_checksum" "$modified_time"; then
      downloaded=$((downloaded + 1))
      if [[ "$DELETE_AFTER_DOWNLOAD" == true && "$label" == "recordings" ]]; then
        delete_drive_file "$file_id" "$name"
      fi
    fi
  done < <(json_file_ids "$list_file")
  log "Drive ${label}: ${downloaded} file(s)"
}

download_tree_recursive() {
  local parent_id="$1"
  local dest_dir="$2"
  local label="$3"
  local children_file="${OUT_DIR}/drive-${label}-recursive-${parent_id}.json"
  drive_query "'${parent_id}' in parents and trashed=false" "$children_file" || return 0
  while IFS=$'\t' read -r item_id name mime_type modified_time size md5_checksum; do
    [[ -z "$item_id" || -z "$name" ]] && continue
    local safe_name
    safe_name="$(safe_path_component "$name")"
    if [[ "$mime_type" == "application/vnd.google-apps.folder" ]]; then
      download_tree_recursive "$item_id" "${dest_dir}/${safe_name}" "${label}-${item_id}"
      continue
    fi
    local destination="${dest_dir}/${safe_name}"
    if [[ -e "$destination" ]]; then
      destination="${dest_dir}/${safe_name}__${item_id}"
    fi
    download_file "$item_id" "$destination" "$size" "$md5_checksum" "$modified_time" || COLLECTION_INCOMPLETE=true
  done < <(json_file_ids "$children_file")
}

if [[ -n "$ACCESS_TOKEN" ]]; then
  ROOT_SEARCH="${OUT_DIR}/drive-root-search.json"
  ROOT_ID="$(find_folder_id "$DRIVE_FOLDER_NAME" "" "$ROOT_SEARCH")"
  if [[ -z "$ROOT_ID" ]]; then
    log "WARN Drive folder ${DRIVE_FOLDER_NAME} not found"
  else
    log "Drive folder ${DRIVE_FOLDER_NAME}: ${ROOT_ID}"

    ABOUT_JSON="${OUT_DIR}/drive-account.json"
    drive_get "https://www.googleapis.com/drive/v3/about?fields=$(urlencode 'user(emailAddress,displayName,permissionId)')" "$ABOUT_JSON" || true

    download_children "$ROOT_ID" "${OUT_DIR}/drive-root" "root-assets" '\.(json|png|jpg|jpeg)$'
    if [[ "$DOWNLOAD_RECORDINGS" == true ]]; then
      download_children "$ROOT_ID" "${OUT_DIR}/drive-recordings" "recordings" '\.(m4a|wav|aac)$'
    else
      log "Drive recordings: skipped by --no-recordings"
    fi

    while IFS= read -r RANGE_DAY; do
      [[ -z "$RANGE_DAY" ]] && continue
      DAY_SEARCH="${OUT_DIR}/drive-day-${RANGE_DAY}-search.json"
      DAY_ID="$(find_folder_id "$RANGE_DAY" "$ROOT_ID" "$DAY_SEARCH")"
      if [[ -z "$DAY_ID" ]]; then
        log "WARN Drive day folder ${DRIVE_FOLDER_NAME}/${RANGE_DAY} not found"
        COLLECTION_INCOMPLETE=true
        continue
      fi
      log "Drive day folder ${RANGE_DAY}: ${DAY_ID}"
      HEALTH_SEARCH="${OUT_DIR}/drive-health-${RANGE_DAY}-folder-search.json"
      HEALTH_ID="$(find_folder_id health "$DAY_ID" "$HEALTH_SEARCH")"
      if [[ -n "$HEALTH_ID" ]]; then
        download_children "$HEALTH_ID" "${OUT_DIR}/drive-health/${RANGE_DAY}" "health-${RANGE_DAY}" '\.jsonl$'
      else
        log "WARN Drive health folder missing for ${RANGE_DAY}"
        COLLECTION_INCOMPLETE=true
      fi

      INVESTIGATION_SEARCH="${OUT_DIR}/drive-investigations-${RANGE_DAY}-folder-search.json"
      INVESTIGATION_ID="$(find_folder_id investigations "$DAY_ID" "$INVESTIGATION_SEARCH")"
      if [[ -n "$INVESTIGATION_ID" ]]; then
        download_tree_recursive "$INVESTIGATION_ID" "${OUT_DIR}/drive-investigations/${RANGE_DAY}" "investigations-${RANGE_DAY}"
      else
        log "WARN Drive investigations folder missing for ${RANGE_DAY}"
        COLLECTION_INCOMPLETE=true
      fi
    done <<< "$DATE_RANGE"
  fi
fi

adb_serial() {
  if [[ -n "$SERIAL" ]]; then
    printf '%s\n' "$SERIAL"
    return 0
  fi
  adb devices | awk 'NR > 1 && $2 == "device" { print $1; exit }'
}

adb_pull_file() {
  local serial="$1"
  local remote="$2"
  local dest="$3"
  mkdir -p "$(dirname "$dest")"
  if adb -s "$serial" exec-out run-as "$APP_PACKAGE" cat "$remote" > "${dest}.partial" 2>/dev/null; then
    mv "${dest}.partial" "$dest"
    log "ADB pulled ${remote}"
  else
    rm -f "${dest}.partial"
    log "WARN ADB pull failed: ${remote}"
  fi
}

adb_pull_tree() {
  local serial="$1"
  local remote_dir="$2"
  local dest_dir="$3"
  local list_file="${OUT_DIR}/adb-$(basename "$remote_dir")-files.txt"
  mkdir -p "$dest_dir"
  if ! adb -s "$serial" shell "run-as ${APP_PACKAGE} sh -c 'find ${remote_dir} -type f 2>/dev/null'" > "$list_file" 2>/dev/null; then
    log "WARN ADB list failed: ${remote_dir}"
    return
  fi
  while IFS= read -r remote; do
    [[ -z "$remote" ]] && continue
    local relative="${remote#files/}"
    adb_pull_file "$serial" "$remote" "${dest_dir}/${relative}"
  done < "$list_file"
}

if [[ "$USE_ADB" == true ]]; then
  if command -v adb >/dev/null 2>&1; then
    adb devices -l > "${OUT_DIR}/adb-devices.txt" || true
    ADB_TARGET="$(adb_serial || true)"
    if [[ -n "$ADB_TARGET" ]]; then
      log "ADB fallback target: ${ADB_TARGET}"
      adb_pull_file "$ADB_TARGET" "files/status/clawhark_status.json" "${OUT_DIR}/adb/status/clawhark_status.json"
      adb_pull_file "$ADB_TARGET" "files/status/health_latest.json" "${OUT_DIR}/adb/status/health_latest.json"
      adb_pull_tree "$ADB_TARGET" "files/health" "${OUT_DIR}/adb"
      adb_pull_tree "$ADB_TARGET" "files/logs" "${OUT_DIR}/adb"
      if [[ "$DOWNLOAD_RECORDINGS" == true ]]; then
        adb_pull_tree "$ADB_TARGET" "files/recordings" "${OUT_DIR}/adb"
      else
        log "ADB recordings: skipped by --no-recordings"
      fi
    else
      log "WARN no ADB device connected for fallback"
    fi
  else
    log "WARN adb not found; fallback skipped"
  fi
fi

find "$OUT_DIR" -type f | sort > "${OUT_DIR}/file-list.txt"

ANALYZER_OK=true
if [[ "$RUN_ANALYZER" == true && -f "$ROOT_DIR/skills/clawhark-watch/scripts/analyze_war_logs.py" ]]; then
  ANALYZER_ARGS=("$OUT_DIR" --json)
  if [[ "$REQUIRE_COMPLETE" == true ]]; then
    ANALYZER_ARGS+=(--require-diagnostic-completeness)
  fi
  if python3 "$ROOT_DIR/skills/clawhark-watch/scripts/analyze_war_logs.py" "${ANALYZER_ARGS[@]}" > "${OUT_DIR}/drive-health-summary.json"; then
    python3 "$ROOT_DIR/skills/clawhark-watch/scripts/analyze_war_logs.py" "$OUT_DIR" > "${OUT_DIR}/drive-health-summary.txt" || true
    log "Analyzer summary written"
  else
    log "WARN analyzer failed for ${OUT_DIR}"
    ANALYZER_OK=false
  fi
fi

if [[ -n "${CLAW_HARK_TRANSCRIBE_COMMAND:-}" ]]; then
  log "Running CLAW_HARK_TRANSCRIBE_COMMAND"
  (cd "$OUT_DIR" && eval "$CLAW_HARK_TRANSCRIBE_COMMAND")
fi

log "Bundle ready: ${OUT_DIR}"
if [[ "$REQUIRE_COMPLETE" == true && ("$COLLECTION_INCOMPLETE" != false || "$ANALYZER_OK" != true) ]]; then
  fail "collection completeness gate failed; inspect MANIFEST.txt and drive-health-summary.json"
fi
