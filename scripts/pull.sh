#!/usr/bin/env bash
# Lightweight ClawHark audio pull for transcription pipelines.
# For full field bundles, health JSONL, investigation logs, and ADB fallback, use ../watch_pull.sh.

set -euo pipefail

CREDS_FILE="${CLAWHARK_CREDENTIALS:-$HOME/.clawhark/credentials.json}"
OUTPUT_DIR="${CLAWHARK_OUTPUT:-$HOME/.clawhark/recordings}"
DELETE_AFTER_DOWNLOAD="${CLAWHARK_DELETE_AFTER_DOWNLOAD:-false}"

if [[ ! -f "$CREDS_FILE" ]]; then
  echo "Error: credentials file not found at $CREDS_FILE" >&2
  echo 'Create it with {"client_id":"...","client_secret":"","refresh_token":"..."}' >&2
  exit 1
fi

json_value() {
  python3 - "$CREDS_FILE" "$1" <<'PY'
import json, sys
path, key = sys.argv[1], sys.argv[2]
try:
    value = json.load(open(path, encoding="utf-8")).get(key, "")
    print(value if value is not None else "")
except Exception:
    sys.exit(1)
PY
}

urlencode() {
  python3 - "$1" <<'PY'
import sys, urllib.parse
print(urllib.parse.quote(sys.argv[1], safe=""))
PY
}

CLIENT_ID="$(json_value client_id)"
CLIENT_SECRET="$(json_value client_secret)"
REFRESH_TOKEN="$(json_value refresh_token)"

if [[ -z "$CLIENT_ID" || -z "$REFRESH_TOKEN" ]]; then
  echo "Error: credentials require client_id and refresh_token" >&2
  exit 1
fi

TOKEN_ARGS=(
  -sf -X POST https://oauth2.googleapis.com/token
  --data-urlencode "client_id=$CLIENT_ID"
  --data-urlencode "refresh_token=$REFRESH_TOKEN"
  --data-urlencode "grant_type=refresh_token"
)
if [[ -n "$CLIENT_SECRET" ]]; then
  TOKEN_ARGS+=(--data-urlencode "client_secret=$CLIENT_SECRET")
fi

ACCESS_TOKEN="$(curl "${TOKEN_ARGS[@]}" | python3 -c "import sys,json; print(json.load(sys.stdin)['access_token'])")"
if [[ -z "$ACCESS_TOKEN" ]]; then
  echo "Error: failed to get access token" >&2
  exit 1
fi

folder_query="name='ClawHark' and mimeType='application/vnd.google-apps.folder' and trashed=false"
FOLDER_ID="$(curl -sf -H "Authorization: Bearer $ACCESS_TOKEN" \
  "https://www.googleapis.com/drive/v3/files?q=$(urlencode "$folder_query")&fields=files(id)" \
  | python3 -c "import sys,json; f=json.load(sys.stdin).get('files',[]); print(f[0]['id'] if f else '')")"

if [[ -z "$FOLDER_ID" ]]; then
  echo "No ClawHark folder found in Drive"
  exit 0
fi

children_query="'$FOLDER_ID' in parents and trashed=false"
FILES_JSON="$(curl -sf -H "Authorization: Bearer $ACCESS_TOKEN" \
  "https://www.googleapis.com/drive/v3/files?q=$(urlencode "$children_query")&fields=files(id,name,size,mimeType)&orderBy=name&pageSize=1000")"

FILE_COUNT="$(printf '%s' "$FILES_JSON" | python3 -c "import sys,json; print(len(json.load(sys.stdin).get('files',[])))")"
echo "Found $FILE_COUNT item(s) in Drive root"

emit_drive_files() {
  python3 - "$FILES_JSON" <<'PY'
import json, sys
for f in json.loads(sys.argv[1]).get("files", []):
    print("\t".join([
        f.get("id", ""),
        f.get("name", ""),
        f.get("mimeType", ""),
        str(f.get("size", "")),
    ]))
PY
}

while IFS=$'\t' read -r FILE_ID FILENAME MIME_TYPE SIZE; do
  [[ -z "$FILE_ID" || -z "$FILENAME" ]] && continue
  [[ "$MIME_TYPE" == "application/vnd.google-apps.folder" ]] && continue
  if [[ ! "$FILENAME" =~ \.(m4a|wav|aac)$ ]]; then
    continue
  fi

  DATE="$(grep -oE '[0-9]{4}-[0-9]{2}-[0-9]{2}' <<<"$FILENAME" | head -1 || true)"
  [[ -n "$DATE" ]] || DATE="unknown"
  DATE_DIR="$OUTPUT_DIR/$DATE"
  DEST="$DATE_DIR/$FILENAME"
  TMP="$DEST.partial"
  mkdir -p "$DATE_DIR"

  if [[ -f "$DEST" ]]; then
    echo "  Skip existing: $FILENAME"
    continue
  fi

  echo "  Downloading: $FILENAME ($SIZE bytes) -> $DATE_DIR/"
  curl -sf -H "Authorization: Bearer $ACCESS_TOKEN" \
    "https://www.googleapis.com/drive/v3/files/$FILE_ID?alt=media" \
    -o "$TMP"

  if [[ -n "$SIZE" ]]; then
    ACTUAL_SIZE="$(wc -c < "$TMP" | tr -d ' ')"
    if [[ "$ACTUAL_SIZE" != "$SIZE" ]]; then
      rm -f "$TMP"
      echo "  Size mismatch: $FILENAME expected=$SIZE actual=$ACTUAL_SIZE" >&2
      continue
    fi
  fi

  mv "$TMP" "$DEST"
  if [[ "$DELETE_AFTER_DOWNLOAD" == "true" ]]; then
    curl -sf -X DELETE -H "Authorization: Bearer $ACCESS_TOKEN" \
      "https://www.googleapis.com/drive/v3/files/$FILE_ID" >/dev/null
    echo "  Deleted from Drive: $FILENAME"
  fi
done < <(emit_drive_files)

echo "Done. Recordings in: $OUTPUT_DIR"
