#!/usr/bin/env bash
# Collect everything needed to investigate a ClawHark problem from the phone and the watch
# over adb, into one dated folder. Read-only: it changes nothing on either device.
#
#   scripts/pull_device_logs.sh                 # every connected adb device
#   scripts/pull_device_logs.sh SERIAL [SERIAL] # only these
#
# Output: ${CLAWHARK_DEVICE_LOGS:-~/.clawhark/device-logs}/<timestamp>/<model>_<serial>/
# The bundle is private (it contains your Google account email and watch status). It never
# contains audio or tokens: recordings and the encrypted auth preferences are not pulled.
#
# Needs a debuggable build (the debug APKs) for the app-private files; on other builds you
# still get logcat and system state.

set -uo pipefail

ADB="${ADB:-${ANDROID_HOME:-$HOME/Library/Android/sdk}/platform-tools/adb}"
PKG="ai.etti.clawhark"
OUT_ROOT="${CLAWHARK_DEVICE_LOGS:-$HOME/.clawhark/device-logs}/$(date +%Y-%m-%d_%H-%M-%S)"

if ! command -v "$ADB" >/dev/null 2>&1 && [[ ! -x "$ADB" ]]; then
  echo "adb not found at $ADB (set ADB or ANDROID_HOME)" >&2
  exit 1
fi

if [[ $# -gt 0 ]]; then
  SERIALS=("$@")
else
  SERIALS=()
  while IFS= read -r line; do SERIALS+=("$line"); done < <("$ADB" devices | awk 'NR>1 && $2=="device" {print $1}')
fi
if [[ ${#SERIALS[@]} -eq 0 ]]; then
  echo "No adb devices connected. Pair/connect wireless debugging first (adb pair, adb connect)." >&2
  exit 1
fi

seen_ids=""
for serial in "${SERIALS[@]}"; do
  a() { "$ADB" -s "$serial" "$@"; }
  # The same device often shows up twice (ip:port and mDNS name); pull it once.
  hw="$(a shell getprop ro.serialno 2>/dev/null | tr -d '\r')"
  [[ -z "$hw" ]] && { echo "skip $serial (not responding)"; continue; }
  case " $seen_ids " in *" $hw "*) continue ;; esac
  seen_ids="$seen_ids $hw"

  model="$(a shell getprop ro.product.model | tr -d '\r' | tr ' ' '_')"
  kind=phone
  a shell getprop ro.build.characteristics | grep -q watch && kind=watch
  dir="$OUT_ROOT/${kind}_${model}_${hw}"
  mkdir -p "$dir"
  echo "== $kind $model ($serial) -> $dir"

  {
    echo "pulled_at=$(date -u +%Y-%m-%dT%H:%M:%SZ)"
    echo "serial=$serial hw=$hw model=$model kind=$kind"
    echo "android=$(a shell getprop ro.build.version.release | tr -d '\r') sdk=$(a shell getprop ro.build.version.sdk | tr -d '\r')"
    echo "device_time=$(a shell date '+%Y-%m-%d\ %H:%M:%S\ %z' | tr -d '\r')"
  } > "$dir/device.txt"

  # Volatile first: logcat is a ring buffer and is the first thing to be lost.
  a logcat -d -v threadtime > "$dir/logcat_all.txt" 2>&1
  grep -E "CH\.|WR\.|$PKG|AndroidRuntime|WearRemoteIntent|ActivityManager.*(clawhark|FGS)" "$dir/logcat_all.txt" > "$dir/logcat_clawhark.txt" || true
  a logcat -d -b crash -v threadtime > "$dir/logcat_crash.txt" 2>&1

  a shell dumpsys package "$PKG" > "$dir/dumpsys_package.txt" 2>&1
  a shell dumpsys activity services "$PKG" > "$dir/dumpsys_services.txt" 2>&1
  a shell dumpsys battery > "$dir/dumpsys_battery.txt" 2>&1
  a shell dumpsys deviceidle whitelist > "$dir/dumpsys_deviceidle_whitelist.txt" 2>&1
  a shell cmd appops get "$PKG" > "$dir/appops.txt" 2>&1
  a shell dumpsys activity exit-info "$PKG" > "$dir/exit_info.txt" 2>&1
  a shell dumpsys notification --noredact 2>/dev/null | grep -A12 "pkg=$PKG" > "$dir/notifications.txt" || true
  if [[ "$kind" == phone ]]; then
    a shell dumpsys activity service com.google.android.gms/.wearable.service.WearableService 2>/dev/null \
      | grep -i -E "clawhark|NodeInfo|IsConnected=true" > "$dir/wearable_link.txt" || true
    a shell dumpsys jobscheduler 2>/dev/null | grep -A8 "$PKG" > "$dir/jobs.txt" || true
  fi

  if ! a shell run-as "$PKG" true 2>/dev/null; then
    echo "   app-private files skipped: $PKG is not installed or not a debuggable build" | tee "$dir/PRIVATE_FILES_SKIPPED.txt"
    continue
  fi

  a shell run-as "$PKG" ls -laR files > "$dir/files_listing.txt" 2>&1
  # Persistent logs, status and small metadata only. Never recordings/ or the *.aac/*.m4a
  # audio, and never the encrypted auth preferences.
  if [[ "$kind" == watch ]]; then
    a exec-out run-as "$PKG" tar -cf - files/logs files/status 2>/dev/null | tar -xf - -C "$dir" 2>/dev/null
    a exec-out run-as "$PKG" sh -c 'cd shared_prefs 2>/dev/null && tar -cf - recorder_settings.xml recorder_recovery_state.xml drive_retry_backoff.xml manual_recording_upload.xml upload_continuity.xml runtime_continuity.xml 2>/dev/null' \
      | tar -xf - -C "$dir" 2>/dev/null
  else
    a exec-out run-as "$PKG" tar -cf - files/logs 2>/dev/null | tar -xf - -C "$dir" 2>/dev/null
    a exec-out run-as "$PKG" sh -c 'cd shared_prefs 2>/dev/null && tar -cf - clawhark_companion.xml 2>/dev/null' | tar -xf - -C "$dir" 2>/dev/null
    # Recorder chunk metadata (session, cause, gap) without the audio itself.
    a exec-out run-as "$PKG" sh -c 'find files/recorder -name "*.json" 2>/dev/null | tar -cf - -T - 2>/dev/null' | tar -xf - -C "$dir" 2>/dev/null
  fi
  echo "   $(find "$dir" -type f | wc -l | tr -d ' ') files, $(du -sh "$dir" | cut -f1)"
done

echo
echo "Bundle: $OUT_ROOT"
