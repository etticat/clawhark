#!/usr/bin/env bash
set -u

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="${CLAW_HARK_REPO:-$(cd "$SCRIPT_DIR/../../.." && pwd)}"
SERIAL="${SERIAL:-}"
REQUIRE_DEVICE=false
REQUIRE_SAMSUNG_AAR=true
RUN_INSTALL=false
SCREENSHOT_PATH="${SCREENSHOT_PATH:-/tmp/clawhark-watch5-predeploy.png}"
SAMSUNG_AAR="app/libs/samsung-health-sensor-api.aar"
SAMSUNG_AAR_CANDIDATE="${SAMSUNG_AAR_CANDIDATE:-}"
CLAW_HARK_AUDIO_PACK_PATTERN='(^|[[:space:];,])pack:ai\.etti\.clawhark($|[[:space:];,])'
WATCH5_RUNTIME_READY_TIMEOUT_SECONDS="${WATCH5_RUNTIME_READY_TIMEOUT_SECONDS:-120}"
WATCH5_HRV_STREAM_TIMEOUT_SECONDS="${WATCH5_HRV_STREAM_TIMEOUT_SECONDS:-360}"
WATCH5_REQUIRE_HRV_RUNTIME="${WATCH5_REQUIRE_HRV_RUNTIME:-false}"
WATCH5_REQUIRE_DRIVE_BACKGROUND="${WATCH5_REQUIRE_DRIVE_BACKGROUND:-false}"
WATCH5_REQUIRE_STRESS_RUNTIME="${WATCH5_REQUIRE_STRESS_RUNTIME:-false}"
EXPECTED_AGENT_FACE_BACKGROUND_IMAGE="${EXPECTED_AGENT_FACE_BACKGROUND_IMAGE:-}"
LEGACY_RECORDER_PACKAGE="${CLAWHARK_LEGACY_RECORDER_PACKAGE:-com.example.legacyrecorder}"

usage() {
  cat <<'USAGE'
Usage: watch5_pro_predeploy.sh [options]

Checks local artifacts and, when an ADB watch is visible, verifies the exact
on-watch state needed before trusting a Watch5 Pro deployment.

Options:
  --serial SERIAL                  ADB serial to use. Defaults to first device.
  --require-device                 Fail if no ADB device is connected.
  --allow-missing-samsung-aar      Warn instead of fail when Samsung SDK AAR is absent.
                                   Local/preflight only; --install remains strict.
  --samsung-aar PATH               Validate a downloaded candidate AAR before copying it into app/libs.
                                   May also be set with SAMSUNG_AAR_CANDIDATE.
  --install                        Install app + watchface before verification.
  --require-hrv-runtime            Fail unless Samsung HEART_RATE_CONTINUOUS starts
                                   and exposes HR/status/IBI stream evidence.
  --screenshot PATH                Screenshot output path. Default: /tmp/clawhark-watch5-predeploy.png
  WATCH5_RUNTIME_READY_TIMEOUT_SECONDS=SECONDS
                                   Wait budget for recorder + health_latest readiness. Default: 120.
  WATCH5_HRV_STREAM_TIMEOUT_SECONDS=SECONDS
                                   Wait budget for Samsung HEART_RATE_CONTINUOUS samples. Default: 360.
  CLAWHARK_LEGACY_RECORDER_PACKAGE=PACKAGE
                                   Optional private package ID to reject during migration checks.
  -h, --help                       Show this help.
USAGE
}

while [[ $# -gt 0 ]]; do
  case "$1" in
    --serial)
      SERIAL="${2:-}"
      shift 2
      ;;
    --require-device)
      REQUIRE_DEVICE=true
      shift
      ;;
    --allow-missing-samsung-aar)
      REQUIRE_SAMSUNG_AAR=false
      shift
      ;;
    --samsung-aar)
      SAMSUNG_AAR_CANDIDATE="${2:-}"
      shift 2
      ;;
    --install)
      RUN_INSTALL=true
      REQUIRE_DEVICE=true
      shift
      ;;
    --require-hrv-runtime)
      WATCH5_REQUIRE_HRV_RUNTIME=true
      shift
      ;;
    --screenshot)
      SCREENSHOT_PATH="${2:-}"
      shift 2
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

failures=0
warnings=0
bridge_claims_healthy_mic=false

ok() { printf 'OK   %s\n' "$*"; }
warn() { printf 'WARN %s\n' "$*"; warnings=$((warnings + 1)); }
fail() { printf 'FAIL %s\n' "$*"; failures=$((failures + 1)); }
mic_fail_or_warn() {
  if $bridge_claims_healthy_mic; then
    fail "$*"
  else
    warn "$*"
  fi
}
watchface_selection_fail_or_warn() {
  if $REQUIRE_DEVICE && ${watchface_installed:-false}; then
    fail "$*"
  else
    warn "$*"
  fi
}
runtime_artifact_fail_or_warn() {
  if $REQUIRE_DEVICE && ${app_installed:-false}; then
    fail "$*"
  else
    warn "$*"
  fi
}
watch5_require_hrv_runtime() {
  [[ "$WATCH5_REQUIRE_HRV_RUNTIME" == "true" ]] ||
    { [[ "$RUN_INSTALL" == "true" ]] && [[ "${install_stage_ok:-false}" == "true" ]]; }
}
samsung_aar_missing_message() {
  printf '%s missing; Watch5 Pro IBI/RMSSD bridge will degrade to portable Health Services. Download Samsung Health Sensor SDK v1.4.1 after accepting Samsung'\''s SDK license, then run: mkdir -p app/libs && cp /path/to/samsung-health-sensor-api.aar %s && ./gradlew assembleDebug. You may preflight the downloaded file first with --samsung-aar PATH or SAMSUNG_AAR_CANDIDATE=PATH. Do not substitute Samsung Health Data SDK.\n' "$SAMSUNG_AAR" "$SAMSUNG_AAR"
}

screenshot_png_signature_valid() {
  local file="$1"
  local signature
  signature="$(od -An -tx1 -N8 "$file" 2>/dev/null | tr -d ' \n')"
  [[ "$signature" == "89504e470d0a1a0a" ]]
}

need_file() {
  if [[ -f "$1" ]]; then
    ok "$1"
  else
    fail "$1 missing"
  fi
}

source_must_contain() {
  local file="$1"
  local needle="$2"
  local label="$3"
  if [[ ! -f "$file" ]]; then
    fail "$file missing; cannot verify $label"
    return 1
  fi
  if grep -Fq "$needle" "$file"; then
    ok "$label"
  else
    fail "$file missing expected source contract for $label"
    return 1
  fi
}

source_must_not_contain() {
  local file="$1"
  local needle="$2"
  local label="$3"
  if [[ ! -f "$file" ]]; then
    fail "$file missing; cannot verify $label"
    return 1
  fi
  if grep -Fq "$needle" "$file"; then
    fail "$file still contains forbidden source contract for $label"
    return 1
  else
    ok "$label"
  fi
}

source_must_order() {
  local file="$1"
  local first="$2"
  local second="$3"
  local label="$4"
  if [[ ! -f "$file" ]]; then
    fail "$file missing; cannot verify $label"
    return 1
  fi
  local first_line second_line
  first_line="$(grep -nF "$first" "$file" | head -1 | cut -d: -f1)"
  second_line="$(grep -nF "$second" "$file" | head -1 | cut -d: -f1)"
  if [[ -z "$first_line" || -z "$second_line" ]]; then
    fail "$file missing source ordering contract for $label"
    return 1
  fi
  if (( first_line < second_line )); then
    ok "$label"
  else
    fail "$file has source order violation for $label"
    return 1
  fi
}

resolve_aapt() {
  if command -v aapt >/dev/null 2>&1; then
    command -v aapt
    return
  fi

  local sdk_root="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
  if [[ -n "$sdk_root" && -d "$sdk_root/build-tools" ]]; then
    find "$sdk_root/build-tools" -type f -name aapt 2>/dev/null | sort | tail -1
  fi
}

validate_apk_zip_entry() {
  local listing="$1"
  local apk="$2"
  local entry="$3"
  local label="$4"
  if printf '%s\n' "$listing" | grep -qx "$entry"; then
    ok "$label"
  else
    fail "$apk missing $entry"
  fi
}

validate_app_apk_identity_and_icons() {
  local apk="app/build/outputs/apk/debug/app-debug.apk"
  if [[ ! -f "$apk" ]]; then
    return
  fi

  source_must_contain "app/build.gradle.kts" 'applicationId = "ai.etti.clawhark"' "app source applicationId ai.etti.clawhark"
  source_must_contain "app/src/main/AndroidManifest.xml" 'android:label="ClawHark"' "app source label ClawHark"
  source_must_contain "app/src/main/AndroidManifest.xml" 'android:icon="@mipmap/ic_launcher"' "app source launcher icon @mipmap/ic_launcher"
  source_must_contain "app/src/main/AndroidManifest.xml" 'android:name=".MainActivity"' "app source MainActivity present"
  source_must_contain "app/src/main/AndroidManifest.xml" '<category android:name="android.intent.category.LAUNCHER" />' "app source launcher category present"
  source_must_contain "app/src/main/AndroidManifest.xml" '<uses-feature android:name="android.hardware.microphone" android:required="true" />' "app source requires microphone hardware"
  source_must_contain "app/src/main/AndroidManifest.xml" '<uses-permission android:name="android.permission.RECORD_AUDIO" />' "app source RECORD_AUDIO permission"
  source_must_contain "app/src/main/AndroidManifest.xml" '<uses-permission android:name="android.permission.BODY_SENSORS" />' "app source BODY_SENSORS permission"
  source_must_contain "app/src/main/AndroidManifest.xml" '<uses-permission android:name="android.permission.BODY_SENSORS_BACKGROUND" />' "app source BODY_SENSORS_BACKGROUND permission"
  source_must_contain "app/src/main/AndroidManifest.xml" '<uses-permission android:name="android.permission.health.READ_HEART_RATE" />' "app source READ_HEART_RATE permission"
  source_must_contain "app/src/main/AndroidManifest.xml" '<uses-permission android:name="android.permission.health.READ_HEALTH_DATA_IN_BACKGROUND" />' "app source READ_HEALTH_DATA_IN_BACKGROUND permission"
  source_must_contain "app/src/main/AndroidManifest.xml" '<uses-permission android:name="com.samsung.android.hardware.sensormanager.permission.READ_ADDITIONAL_HEALTH_DATA" />' "app source Samsung additional health data permission"
  source_must_contain "app/src/main/AndroidManifest.xml" '<uses-permission android:name="android.permission.ACTIVITY_RECOGNITION" />' "app source ACTIVITY_RECOGNITION permission"
  source_must_contain "app/src/main/AndroidManifest.xml" '<uses-permission android:name="android.permission.FOREGROUND_SERVICE_MICROPHONE" />' "app source foreground microphone service permission"
  source_must_contain "app/src/main/AndroidManifest.xml" '<uses-permission android:name="android.permission.FOREGROUND_SERVICE_HEALTH" />' "app source foreground health service permission"
  source_must_contain "app/src/main/AndroidManifest.xml" 'android:foregroundServiceType="microphone|health"' "app source recorder foreground service type microphone|health"
  source_must_contain "app/src/main/AndroidManifest.xml" 'SHORT_TEXT,LONG_TEXT,RANGED_VALUE,LARGE_IMAGE' "app source center provider large-image background support"
  source_must_contain "app/src/main/AndroidManifest.xml" 'SHORT_TEXT,LONG_TEXT,PHOTO_IMAGE' "app source safe WFF photo background support"
  source_must_contain "app/src/main/AndroidManifest.xml" 'android:value="900"' "app source center complication 15 minute battery cadence"
  source_must_contain "app/src/main/AndroidManifest.xml" 'android:value="900"' "app source heart-rate complication 15 minute battery cadence"

  local density
  for density in mdpi hdpi xhdpi xxhdpi xxxhdpi; do
    need_file "app/src/main/res/mipmap-$density/ic_launcher.png"
  done

  if ! command -v unzip >/dev/null 2>&1; then
    warn "unzip not found; cannot inspect packaged APK icon resources"
    return
  fi
  if ! unzip -tqq "$apk" >/dev/null 2>&1; then
    fail "$apk is not a readable APK/ZIP"
    return
  fi

  local apk_listing
  apk_listing="$(unzip -Z1 "$apk" 2>/dev/null || true)"
  validate_apk_zip_entry "$apk_listing" "$apk" "AndroidManifest.xml" "$apk contains compiled manifest"
  validate_apk_zip_entry "$apk_listing" "$apk" "resources.arsc" "$apk contains compiled resources"
  validate_apk_zip_entry "$apk_listing" "$apk" "classes.dex" "$apk contains app dex"

  for density in mdpi hdpi xhdpi xxhdpi xxxhdpi; do
    if printf '%s\n' "$apk_listing" | grep -Eq "^res/mipmap-${density}(-v[0-9]+)?/ic_launcher\\.png$"; then
      ok "$apk packaged launcher icon: $density"
    else
      fail "$apk missing packaged launcher icon for $density"
    fi
  done

  local aapt_bin
  aapt_bin="$(resolve_aapt)"
  if [[ -z "$aapt_bin" ]]; then
    warn "aapt not found; APK identity verified from source manifest/build.gradle and packaged icon ZIP entries"
    return
  fi

  local badging
  badging="$("$aapt_bin" dump badging "$apk" 2>/dev/null || true)"
  if [[ -z "$badging" ]]; then
    fail "aapt could not dump badging for $apk"
    return
  fi
  printf '%s\n' "$badging" | grep -q "package: name='ai.etti.clawhark'" &&
    ok "aapt package name ai.etti.clawhark" ||
    fail "aapt package name is not ai.etti.clawhark"
  printf '%s\n' "$badging" | grep -Eq "application-label:'ClawHark'|application: label='ClawHark'" &&
    ok "aapt application label ClawHark" ||
    fail "aapt application label is not ClawHark"
  printf '%s\n' "$badging" | grep -q "launchable-activity: name='ai.etti.clawhark.MainActivity'" &&
    ok "aapt launchable activity ai.etti.clawhark.MainActivity" ||
    fail "aapt launchable activity is not ai.etti.clawhark.MainActivity"
  local density dpi density_pair
  for density_pair in mdpi:160 hdpi:240 xhdpi:320 xxhdpi:480 xxxhdpi:640; do
    density="${density_pair%:*}"
    dpi="${density_pair#*:}"
    printf '%s\n' "$badging" | grep -Eq "application-icon-(${density}|${dpi}):" &&
      ok "aapt launcher icon density: $density" ||
      fail "aapt missing launcher icon density $density"
  done
}

validate_watchface_apk_identity() {
  local apk="watchface/build/outputs/apk/debug/watchface-debug.apk"
  if [[ ! -f "$apk" ]]; then
    return
  fi

  source_must_contain "watchface/build.gradle.kts" 'applicationId = "ai.etti.clawhark.face"' "watchface source applicationId ai.etti.clawhark.face"
  source_must_contain "watchface/src/main/AndroidManifest.xml" 'android:hasCode="false"' "watchface source WFF manifest has no app code"
  source_must_contain "watchface/src/main/AndroidManifest.xml" 'com.google.wear.watchface.format.version' "watchface source declares WFF version"
  source_must_contain "watchface/src/main/AndroidManifest.xml" 'android:label="ClawHark"' "watchface source label ClawHark"
  source_must_contain "watchface/src/main/res/raw/watchface.xml" 'RecordingComplicationService' "watchface source center complication"
  source_must_contain "watchface/src/main/res/raw/watchface.xml" 'HeartRateComplicationService' "watchface source heart-rate complication"
  source_must_contain "watchface/src/main/res/raw/watchface.xml" 'StressComplicationService' "watchface source average-stress complication"
  source_must_contain "watchface/src/main/res/raw/watchface.xml" 'x="40" y="104" width="370" height="284"' "watchface source round-safe center slot"
  source_must_contain "watchface/src/main/res/raw/watchface.xml" '<PartText x="28" y="50" width="314" height="228">' "watchface source round-safe centered long text body"
  source_must_contain "watchface/src/main/res/raw/watchface.xml" '<Launch target="ai.etti.clawhark/ai.etti.clawhark.AgentFaceActivity" />' "watchface source tap opens ClawHark Agent Face"
  source_must_contain "watchface/src/main/res/raw/watchface.xml" '<Fill color="#01000000" />' "watchface source non-empty full-face tap target"
  source_must_contain "watchface/src/main/res/raw/watchface.xml" 'name="ClawHarkBackground"' "watchface source Drive background slot"
  source_must_contain "watchface/src/main/res/raw/watchface.xml" 'supportedTypes="PHOTO_IMAGE"' "watchface source PHOTO_IMAGE background type"
  source_must_contain "watchface/src/main/res/raw/watchface.xml" '<Image resource="[COMPLICATION.PHOTO_IMAGE]" />' "watchface source Drive background image expression"
  source_must_contain "watchface/src/main/res/raw/watchface.xml" 'name="NeutralBackground"' "watchface source neutral fallback background"

  if ! command -v unzip >/dev/null 2>&1; then
    warn "unzip not found; cannot inspect packaged watchface APK resources"
    return
  fi
  if ! unzip -tqq "$apk" >/dev/null 2>&1; then
    fail "$apk is not a readable APK/ZIP"
    return
  fi

  local apk_listing
  apk_listing="$(unzip -Z1 "$apk" 2>/dev/null || true)"
  validate_apk_zip_entry "$apk_listing" "$apk" "AndroidManifest.xml" "$apk contains compiled manifest"
  validate_apk_zip_entry "$apk_listing" "$apk" "resources.arsc" "$apk contains compiled resources"
  validate_apk_zip_entry "$apk_listing" "$apk" "res/drawable/preview.xml" "$apk contains WFF preview resource"
}

validate_battery_life_policy_contract() {
  local policy_source="app/src/main/java/ai/etti/clawhark/RecorderBatteryLifePolicy.kt"
  local keep_alive_source="app/src/main/java/ai/etti/clawhark/RecorderKeepAlivePolicy.kt"
  local complication_freshness_source="app/src/main/java/ai/etti/clawhark/ComplicationFreshnessPolicy.kt"
  local recording_service_source="app/src/main/java/ai/etti/clawhark/RecordingService.kt"
  local app_watchface_source="app/src/main/java/ai/etti/clawhark/AgentWatchFaceService.kt"
  local recording_complication_source="app/src/main/java/ai/etti/clawhark/RecordingComplicationService.kt"
  local heart_rate_complication_source="app/src/main/java/ai/etti/clawhark/HeartRateComplicationService.kt"
  local stress_complication_source="app/src/main/java/ai/etti/clawhark/StressComplicationService.kt"
  local main_activity_source="app/src/main/java/ai/etti/clawhark/MainActivity.kt"
  local agent_face_activity_source="app/src/main/java/ai/etti/clawhark/AgentFaceActivity.kt"
  local status_source="app/src/main/java/ai/etti/clawhark/ClawHarkStatus.kt"
  local battery_event_source="app/src/main/java/ai/etti/clawhark/BatteryTelemetryEvent.kt"
  local drive_uploader_source="app/src/main/java/ai/etti/clawhark/DriveUploader.kt"
  local agent_face_background_source="app/src/main/java/ai/etti/clawhark/AgentFaceBackgroundImage.kt"
  local dynamic_rules_source="app/src/main/java/ai/etti/clawhark/DynamicFaceRules.kt"
  local dynamic_event_source="app/src/main/java/ai/etti/clawhark/DynamicFaceEvent.kt"
  local complication_event_source="app/src/main/java/ai/etti/clawhark/ComplicationInsightEvent.kt"
  local health_tracker_source="app/src/main/java/ai/etti/clawhark/HealthMetricsTracker.kt"
  local health_store_source="app/src/main/java/ai/etti/clawhark/HealthMetricsStore.kt"
  local health_evidence_source="app/src/main/java/ai/etti/clawhark/HealthEvidenceEventFields.kt"
  local health_freshness_source="app/src/main/java/ai/etti/clawhark/HealthSignalFreshness.kt"
  local cycling_zone_source="app/src/main/java/ai/etti/clawhark/CyclingHeartRateZonePolicy.kt"
  local watch_metric_source="app/src/main/java/ai/etti/clawhark/WatchFaceMetricLabels.kt"
  local stress_display_policy_source="app/src/main/java/ai/etti/clawhark/StressDisplayPolicy.kt"
  local contract_missing=0
  local needle

  for needle in \
    "const val TARGET_RUNTIME_MS = 16 * 60 * 60 * 1000L" \
    "const val TARGET_USABLE_BATTERY_PERCENT = 90.0" \
    "const val TARGET_MAX_DRAIN_PERCENT_PER_HOUR = TARGET_USABLE_BATTERY_PERCENT / 16.0" \
    "const val AUDIO_CHUNK_DURATION_MS = 30 * 60 * 1000L" \
    "const val AUDIO_READ_BUFFER_MS = 10 * 1000L" \
	    "const val ZERO_AUDIO_REARM_READS = 3" \
	    "const val RECORDING_UPLOAD_INTERVAL_MS = MAX_DRIVE_UPLOAD_INTERVAL_MS" \
	    "const val MAX_DRIVE_UPLOAD_INTERVAL_MS = 30 * 60 * 1000L" \
		    "const val RECORDING_UPLOAD_TRICKLE_INTERVAL_MS = MAX_DRIVE_UPLOAD_INTERVAL_MS" \
			    "const val RECORDING_UPLOAD_NORMAL_MAX_FILES_PER_WINDOW = 24" \
			    "const val RECORDING_UPLOAD_CHARGING_MAX_FILES_PER_WINDOW = 96" \
			    "const val RECORDING_UPLOAD_PRESSURE_MAX_FILES_PER_WINDOW = 1" \
			    "const val RECORDING_UPLOAD_CRITICAL_MAX_FILES_PER_WINDOW = 0" \
			    "const val RECORDING_UPLOAD_FORCE_MAX_FILES_PER_WINDOW = 128" \
			    "const val RECORDING_UPLOAD_FORCE_CRITICAL_MAX_FILES_PER_WINDOW = 4" \
	    "const val HEALTH_UPLOAD_INTERVAL_MS = MAX_DRIVE_UPLOAD_INTERVAL_MS" \
    "const val INVESTIGATION_UPLOAD_INTERVAL_MS = MAX_DRIVE_UPLOAD_INTERVAL_MS" \
    "const val AGENT_FACE_SYNC_INTERVAL_MS = 30 * 60 * 1000L" \
    "const val AGENT_FACE_RENDER_INTERVAL_MS = 60 * 1000L" \
    "const val MAIN_ACTIVITY_REFRESH_MS = 60 * 1000L" \
    "const val BATTERY_TELEMETRY_INTERVAL_MS = 60 * 60 * 1000L" \
    "const val RECORDING_UPLOAD_WARNING_PENDING_CHUNKS = 72" \
    "const val RECORDING_UPLOAD_VISIBLE_WARNING_PENDING_CHUNKS = 96" \
    "const val HEALTH_UPLOAD_WARNING_PENDING_BATCHES = 24" \
	    "const val HEALTH_UPLOAD_VISIBLE_WARNING_PENDING_BATCHES = 36" \
	    "const val RECORDING_UPLOAD_BACKLOG_DRAIN_RETRY_MS = 60 * 1000L" \
	    "const val STARTUP_RECORDING_UPLOAD_ENABLED = true" \
    "const val STARTUP_HEALTH_UPLOAD_ENABLED = true" \
    "const val STARTUP_AGENT_FACE_SYNC_ENABLED = true" \
    "const val STARTUP_BATTERY_TELEMETRY_ENABLED = true" \
	    "const val AGENT_FACE_BACKGROUND_IMAGES_ENABLED = true" \
	    "const val MIC_HEALTH_CHECK_INTERVAL_MS = 15 * 1000L" \
	    "const val MIC_HEARTBEAT_INTERVAL_MS = 5 * 60 * 1000L" \
	    "const val ROUTINE_MAINTENANCE_INTERVAL_MS = 5 * 60 * 1000L" \
	    "const val STATUS_SNAPSHOT_INTERVAL_MS = 15 * 60 * 1000L" \
    "const val AUDIO_PROGRESS_LOG_INTERVAL_MS = 30 * 60 * 1000L" \
    "const val WATCHDOG_HEALTHY_RESTART_INTERVAL_MS = 10 * 60 * 1000L" \
    "const val WATCHDOG_IMMEDIATE_RESTART_DELAY_MS = 15 * 1000L" \
    "const val HEALTH_PRESENTATION_REFRESH_MIN_MS = 60 * 1000L" \
    "const val HEALTH_PRESENTATION_REFRESH_KEEPALIVE_MS = 15 * 60 * 1000L" \
    "const val CENTER_COMPLICATION_UPDATE_PERIOD_SECONDS = 15 * 60" \
    "const val HEART_RATE_COMPLICATION_REFRESH_MIN_MS = 60 * 1000L" \
    "const val HEART_RATE_COMPLICATION_REFRESH_KEEPALIVE_MS = 15 * 60 * 1000L" \
    "const val HEART_RATE_COMPLICATION_UPDATE_PERIOD_SECONDS = 15 * 60" \
    "const val DYNAMIC_FACE_EVENT_EMIT_INTERVAL_MS = 15 * 60 * 1000L" \
    "const val COMPLICATION_EVENT_EMIT_INTERVAL_MS = 15 * 60 * 1000L" \
    "const val STRESS_EVENT_EMIT_INTERVAL_MS = 5 * 60 * 1000L" \
    "const val STRESS_EVENT_KEEPALIVE_INTERVAL_MS = 15 * 60 * 1000L" \
    "const val CONTINUOUS_HEALTH_SERVICES_MEASURE_ENABLED = false" \
    "const val RAW_HEART_RATE_SENSOR_FALLBACK_ENABLED = false" \
    "const val RAW_HEARTBEAT_HRV_ENABLED = false" \
    "const val SAMSUNG_HEART_RATE_CONTINUOUS_HRV_ENABLED = true" \
    "const val SAMSUNG_EDA_CONTINUOUS_TRACKING_ENABLED = false" \
    "const val CONTINUOUS_SAMSUNG_HEALTH_SENSOR_TRACKING_ENABLED =" \
    "SAMSUNG_HEART_RATE_CONTINUOUS_HRV_ENABLED || SAMSUNG_EDA_CONTINUOUS_TRACKING_ENABLED" \
    "const val SAMSUNG_HEART_RATE_CONTINUOUS_HRV_EMIT_INTERVAL_MS = 5 * 60 * 1000L" \
    "SAMSUNG_HEART_RATE_CONTINUOUS_DIAGNOSTIC_INTERVAL_MS =" \
    "const val ACCELEROMETER_MOVEMENT_SUMMARY_ENABLED = true" \
    "const val ACCELEROMETER_MOVEMENT_SUMMARY_INTERVAL_MS = 5 * 60 * 1000L" \
    "const val ACCELEROMETER_MOVEMENT_ACTIVE_STD_G = 0.045" \
    "const val PASSIVE_HEART_RATE_ENABLED = true" \
    "const val PASSIVE_USER_ACTIVITY_ENABLED = true" \
    "const val PASSIVE_DAILY_METRICS_ENABLED = true" \
    "const val PASSIVE_ACTIVITY_MIN_UPDATE_INTERVAL_MS = 15 * 60 * 1000L" \
    "const val REJECTED_HEART_RATE_DIAGNOSTIC_MIN_INTERVAL_MS = 30 * 60 * 1000L" \
    "const val REJECTED_ACTIVITY_DIAGNOSTIC_MIN_INTERVAL_MS = 30 * 60 * 1000L" \
    "const val REJECTED_DAILY_METRIC_DIAGNOSTIC_MIN_INTERVAL_MS = 60 * 60 * 1000L" \
    "const val AVAILABILITY_DIAGNOSTIC_MIN_INTERVAL_MS = 30 * 60 * 1000L"; do
	  if ! source_must_contain "$policy_source" "$needle" "16-hour battery policy: $needle"; then
	    contract_missing=1
	  fi
	done

  for needle in \
    "const val CENTER_STATUS_VALID_MS = 15 * 60 * 1000L"; do
    if ! source_must_contain "$complication_freshness_source" "$needle" "center complication battery cadence: $needle"; then
      contract_missing=1
    fi
  done

	  for needle in \
	    "deferOrRunStartupRecordingUpload()" \
	    "deferOrRunStartupHealthUpload()" \
    "deferOrRunStartupAgentFaceSync()" \
    "RecorderBatteryLifePolicy.STARTUP_AGENT_FACE_SYNC_ENABLED" \
	    "maybeRestartInactiveAudioRecord(\"periodic-status\")" \
	    "RecorderBatteryLifePolicy.MIC_HEALTH_CHECK_INTERVAL_MS" \
	    "RecorderBatteryLifePolicy.MIC_HEARTBEAT_INTERVAL_MS" \
	    "RecorderBatteryLifePolicy.STATUS_SNAPSHOT_INTERVAL_MS" \
    "RecorderBatteryLifePolicy.WATCHDOG_HEALTHY_RESTART_INTERVAL_MS" \
    "RecorderBatteryLifePolicy.WATCHDOG_IMMEDIATE_RESTART_DELAY_MS" \
    "recorderForegroundServiceType()" \
    "ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE" \
    "ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH" \
    "RecorderBatteryLifePolicy.AUDIO_PROGRESS_LOG_INTERVAL_MS" \
    "RecorderBatteryLifePolicy.AUDIO_READ_BUFFER_MS" \
    "RecorderBatteryLifePolicy.ZERO_AUDIO_REARM_READS" \
	    "RecorderBatteryLifePolicy.RECORDING_UPLOAD_INTERVAL_MS" \
    "RecorderBatteryLifePolicy.HEALTH_UPLOAD_INTERVAL_MS" \
	    "RecorderBatteryLifePolicy.INVESTIGATION_UPLOAD_INTERVAL_MS" \
	    "RecorderBatteryLifePolicy.BATTERY_TELEMETRY_INTERVAL_MS" \
	    "healthMetricsStore.appendHealthSnapshot(" \
	    "healthMetricsStore.appendMicHeartbeat(" \
	    "maybeAppendMicHeartbeat(\"recording-started\", force = true)" \
	    "maybeAppendMicHeartbeat(\"periodic-status\", now)" \
	    "appendRuntimeHealthSnapshot(\"recording-started\")" \
    "logBatteryStatus(\"recording-started\", forceTelemetry = true)" \
    "RecorderBatteryLifePolicy.STARTUP_BATTERY_TELEMETRY_ENABLED" \
    "force = forceTelemetry || snapshot.shouldLogHourly" \
    "appendRuntimeHealthSnapshot(\"periodic-status\", now, latestHealth)" \
    "healthMetricsStore.appendHealthSnapshot(reason, latestHealth, now, snapshotStatus, snapshotPayload)" \
    "HealthRuntimeRecoveryPolicy.shouldEnablePortableHeartRateFallback(decision)" \
    "healthMetricsTracker.refreshRuntime(" \
    "enablePortableHeartRateFallback = enablePortableHeartRateFallback" \
    "val snapshotStatus = healthPresentationStatus(" \
    "driveDiagnostic = driveUploader.diagnosticSnapshot()" \
    "private val driveOperationMutex = Mutex()" \
    "private suspend fun <T> withSerializedDriveOperation(" \
    "withSerializedDriveOperation(\"drive-test\")" \
    "withSerializedDriveOperation(\"health-upload\")" \
    "withSerializedDriveOperation(\"agent-face-sync\")" \
    "withSerializedDriveOperation(\"agent-face-background\")" \
    "withSerializedDriveOperation(\"investigation-upload\")" \
    "withSerializedDriveOperation(\"recording-upload\")" \
    "put(\"battery_profile_name\", \"16h_mic_always_on\")" \
	    "put(\"battery_target_runtime_ms\", RecorderBatteryLifePolicy.TARGET_RUNTIME_MS)" \
			    "\"battery_target_max_drain_percent_per_hour\"" \
					    "put(\"recording_upload_interval_ms\", RECORDING_UPLOAD_INTERVAL_MS)" \
		    "put(\"recording_upload_policy\", RecordingUploadBudgetPolicy.POLICY)" \
		    "put(\"recording_upload_strategy\", RecordingUploadBudgetPolicy.STRATEGY)" \
		    "\"recording_upload_backlog_drain_retry_ms\"" \
	    "put(\"recording_upload_batch_limit\", recordingUploadBudget.maxFiles)" \
	    "put(\"agent_face_render_interval_ms\", RecorderBatteryLifePolicy.AGENT_FACE_RENDER_INTERVAL_MS)" \
    "put(\"main_activity_refresh_ms\", RecorderBatteryLifePolicy.MAIN_ACTIVITY_REFRESH_MS)" \
	    "put(\"startup_recording_upload_enabled\", RecorderBatteryLifePolicy.STARTUP_RECORDING_UPLOAD_ENABLED)" \
	    "put(\"startup_health_upload_enabled\", RecorderBatteryLifePolicy.STARTUP_HEALTH_UPLOAD_ENABLED)" \
	    "put(\"startup_agent_face_sync_enabled\", RecorderBatteryLifePolicy.STARTUP_AGENT_FACE_SYNC_ENABLED)" \
	    "put(\"startup_battery_telemetry_enabled\", RecorderBatteryLifePolicy.STARTUP_BATTERY_TELEMETRY_ENABLED)" \
    "\"samsung_heart_rate_continuous_hrv_emit_interval_ms\"" \
    "\"samsung_heart_rate_continuous_diagnostic_interval_ms\"" \
    "put(\"passive_daily_metrics_enabled\", RecorderBatteryLifePolicy.PASSIVE_DAILY_METRICS_ENABLED)" \
    "maybeUploadInvestigationLogs(\"periodic-status\")" \
	    "audioRecord?.read(" \
	    "byteBuffer.size" \
	    "AudioPcmReadPolicy.alignedByteCount(readBytes)" \
	    "AudioPcmReadPolicy.hasPartialFrame(readBytes)" \
	    "output.write(byteBuffer, 0, byteCount)" \
	    "inFlightDurableChunkSnapshots.remove(rawFallback.absolutePath)" \
    "val recordings = storedAudioArtifacts()" \
    "recordings.forEach { it.delete() }" \
    "queueDurablePcmChunkForEncoding(" \
    "createDurablePcmSnapshot(" \
    "finalizeDurablePcmSnapshot(" \
    "ManualRecordingUploadWorker.enqueue(this)" \
    "queueBufferedChunk(finalChunk = true)" \
    "force = forceUpload," \
	    "encodePcmWavToAac("; do
	    if ! source_must_contain "$recording_service_source" "$needle" "recorder battery contract: $needle"; then
	      contract_missing=1
	    fi
		  done
  if ! source_must_contain "$recording_service_source" "AgentFaceBackgroundImage.syncFromDrive" "recorder service bounds Drive background images"; then
    contract_missing=1
  fi

  local service_on_create_block
  service_on_create_block="$(awk '/override fun onCreate\(\)/,/override fun onStartCommand/' "$recording_service_source" 2>/dev/null || true)"
  if [[ -z "$service_on_create_block" ]]; then
    fail "recorder battery contract: cannot verify service onCreate startup sync policy"
    contract_missing=1
  elif grep -Fq "syncAgentFaceFromDrive(" <<<"$service_on_create_block"; then
    fail "recorder battery contract: service onCreate must not force Drive Agent Face sync before the start action"
    contract_missing=1
  elif grep -Fq "writeBridgeStatus(\"service-created\")" <<<"$service_on_create_block"; then
    fail "recorder battery contract: service onCreate must not run full bridge/health presentation before mic start"
    contract_missing=1
	  else
	    ok "recorder battery contract: service onCreate keeps startup work behind mic start"
  fi
  local ensure_foreground_session_block
  ensure_foreground_session_block="$(awk '
    /private fun ensureForegroundSession\(\)/ { in_block=1 }
    in_block && /private fun deferOrRunStartupRecordingUpload\(\)/ { exit }
    in_block { print }
  ' "$recording_service_source" 2>/dev/null || true)"
  if [[ -z "$ensure_foreground_session_block" ]]; then
    fail "recorder battery contract: cannot verify foreground start mic-first policy"
    contract_missing=1
  elif grep -Fq "healthMetricsTracker.start(" <<<"$ensure_foreground_session_block" ||
      grep -Fq "deferOrRunStartupRecordingUpload()" <<<"$ensure_foreground_session_block" ||
      grep -Fq "deferOrRunStartupHealthUpload()" <<<"$ensure_foreground_session_block" ||
      grep -Fq "deferOrRunStartupAgentFaceSync()" <<<"$ensure_foreground_session_block"; then
    fail "recorder battery contract: ensureForegroundSession must not start health/upload/sync before AudioRecord"
    contract_missing=1
  else
    ok "recorder battery contract: foreground session starts before health/upload/sync"
  fi
  if ! source_must_order \
      "$recording_service_source" \
      "recordLoop(bufferConfig.readBufferSamples" \
      "writeBridgeStatus(\"recording-started\")" \
      "mic read loop starts before recording-started bridge/status work"; then
    contract_missing=1
  fi
  if ! source_must_order \
      "$recording_service_source" \
      "        healthMetricsTracker.start(currentAdaptiveBatteryPlan())" \
      "        writeBridgeStatus(\"recording-started\")" \
      "post-mic health collection starts before recording-started bridge/status work"; then
    contract_missing=1
  fi
  if ! source_must_order \
      "$recording_service_source" \
      "        writeBridgeStatus(\"recording-started\")" \
      "        appendRuntimeHealthSnapshot(\"recording-started\")" \
      "recording-started bridge writes before startup health snapshot"; then
    contract_missing=1
  fi
  if ! source_must_order \
      "$recording_service_source" \
      "        appendRuntimeHealthSnapshot(\"recording-started\")" \
      "        deferOrRunStartupHealthUpload()" \
      "startup health upload runs after recording-started health snapshot"; then
    contract_missing=1
  fi
  if ! source_must_order \
      "$recording_service_source" \
      "        healthMetricsTracker.start(currentAdaptiveBatteryPlan())" \
      "        deferOrRunStartupRecordingUpload()" \
      "post-mic health collection starts before startup upload/sync work"; then
    contract_missing=1
  fi
	  if ! source_must_order \
	      "$recording_service_source" \
	      "maybeAppendMicHeartbeat(\"periodic-status\", now)" \
	      "lastAtMs = lastPeriodicStatusSnapshotMs" \
	      "mic heartbeat proof runs before 15 minute status snapshot throttle"; then
	    contract_missing=1
	  fi
	  if ! source_must_order \
	      "$recording_service_source" \
	      "maybeRefreshHealthTrackersForRuntime(latestHealth, now)" \
	      "lastAtMs = lastPeriodicStatusSnapshotMs" \
	      "health runtime recovery runs before 15 minute status snapshot throttle"; then
    contract_missing=1
  fi

  local permission_refresh_block
  permission_refresh_block="$(awk '/fun refreshHealthTrackingPermissions\(\)/,/fun getUploadSummary/' "$recording_service_source" 2>/dev/null || true)"
  if [[ -z "$permission_refresh_block" ]]; then
    fail "recorder battery contract: cannot verify health permission refresh upload policy"
    contract_missing=1
  elif grep -Fq "force = true" <<<"$permission_refresh_block"; then
    fail "recorder battery contract: health permission refresh must not bypass routine health upload interval"
    contract_missing=1
  else
    ok "recorder battery contract: health permission refresh follows routine health upload interval"
  fi

	  if grep -Fq "forceUpload || finalChunk" "$recording_service_source"; then
    fail "recorder battery contract: final chunks must not bypass the 16-hour upload interval during mic recovery"
    contract_missing=1
  else
    ok "recorder battery contract: final recovery chunks stay upload-throttled"
  fi

  if grep -Fq "ShortArray(readBufferSamples)" "$recording_service_source"; then
    fail "recorder battery contract: mic hot loop must read PCM bytes directly instead of copying ShortArray samples"
    contract_missing=1
  else
    ok "recorder battery contract: mic hot loop reads direct PCM bytes"
  fi

		  for needle in \
	    "const val HEALTHY_BRIDGE_STALE_MS = RecorderBatteryLifePolicy.STATUS_SNAPSHOT_INTERVAL_MS + 2 * 60 * 1000L" \
    "currentMicSilencedBySystem: Boolean = false" \
    "currentMicSilencedBySystem ||" \
    "status.micSilencedBySystem ||" \
    "status.micRearmInFlight ||" \
    "status.audioReadRestartInFlight" \
    "!status.audioRecordActive || !status.micHardwareActive" \
    "ageMs > HEALTHY_BRIDGE_STALE_MS"; do
    if ! source_must_contain "$keep_alive_source" "$needle" "recorder keepalive battery gate: $needle"; then
      contract_missing=1
	    fi
	  done

  for needle in \
    "delay(RecorderBatteryLifePolicy.MAIN_ACTIVITY_REFRESH_MS)" \
    "private fun mainMicRearmNeeded(status: ClawHarkStatus): Boolean" \
    "val status = readStatus()" \
    "forceRearm || (rearmExisting && mainMicRearmNeeded(status))" \
    "status.micSilencedBySystem ||" \
    "status.micRearmInFlight ||" \
    "status.audioReadRestartInFlight ||" \
    "(status.recorderServiceRecording && (!status.audioRecordActive || !status.micHardwareActive))" \
    "if (!shouldRearm) foregroundMicRearmRequested = false" \
    "requestForegroundServiceMicRearm(reason)" \
    "delay(VISIBLE_MIC_REARM_LAUNCH_DELAY_MS)" \
    "putExtra(RecordingService.EXTRA_REFRESH_AGENT_FACE, true)" \
    "ClawHarkStatusReader.read(filesDir, fallbackChunks)" \
    "AgentFaceBackgroundImage.syncFromDrive"; do
    if ! source_must_contain "$main_activity_source" "$needle" "main activity 16-hour visible keepalive: $needle"; then
      contract_missing=1
    fi
  done
  if ! source_must_contain "$main_activity_source" "AgentFaceBackgroundImage.syncFromDrive" "main activity bounds Drive background images"; then
    contract_missing=1
  fi

  for needle in \
    "private var driveSyncRunning = false" \
    "private var lastAutomaticDriveSyncAtMs = 0L" \
    "AUTOMATIC_DRIVE_SYNC_MIN_INTERVAL_MS =" \
    "RecorderBatteryLifePolicy.AGENT_FACE_SYNC_INTERVAL_MS" \
    "delay(RecorderBatteryLifePolicy.AGENT_FACE_RENDER_INTERVAL_MS)" \
    "if (driveSyncRunning)" \
    "syncFromDrive(force = false)" \
    "RecordingService.ACTION_ENSURE_RECORDING" \
    "RecordingService.ACTION_REARM_MIC" \
    "private fun agentFaceMicRearmNeeded(status: ClawHarkStatus): Boolean" \
    "status.micSilencedBySystem ||" \
    "status.micRearmInFlight ||" \
    "status.audioReadRestartInFlight ||" \
    "(status.recorderServiceRecording && (!status.audioRecordActive || !status.micHardwareActive))" \
    "if (!shouldRearm) foregroundMicRearmRequested = false" \
    "requestForegroundServiceMicRearm(reason)" \
    "delay(VISIBLE_MIC_REARM_LAUNCH_DELAY_MS)" \
    "putExtra(RecordingService.EXTRA_REFRESH_AGENT_FACE, true)" \
    "AgentFaceBackgroundImage.syncFromDrive"; do
    if ! source_must_contain "$agent_face_activity_source" "$needle" "agent face activity 16-hour visible keepalive: $needle"; then
      contract_missing=1
    fi
  done
  if ! source_must_contain "$agent_face_activity_source" "AgentFaceBackgroundImage.syncFromDrive" "agent face bounds Drive background images"; then
    contract_missing=1
  fi

	  if ! source_must_contain "$app_watchface_source" "RecorderBatteryLifePolicy.AGENT_FACE_RENDER_INTERVAL_MS" "app-rendered watchface battery cadence"; then
	    contract_missing=1
	  fi
	  if ! source_must_not_contain "$app_watchface_source" "RecorderRecoveryState" "app-rendered watchface never latches recorder recovery from stale display state"; then
	    contract_missing=1
	  fi
  if ! source_must_not_contain "$app_watchface_source" "startForegroundService" "app-rendered watchface never launches a background microphone FGS"; then
    contract_missing=1
  fi
  if grep -Fq "    1_000L," "$app_watchface_source"; then
    fail "$app_watchface_source still requests sub-minute app-rendered watchface renders"
    contract_missing=1
  fi

  for source in "$recording_complication_source" "$heart_rate_complication_source" "$stress_complication_source"; do
    if ! source_must_not_contain "$source" "RecorderRecoveryState" "complication never latches recovery from stale display state: $source"; then
      contract_missing=1
    fi
    if ! source_must_not_contain "$source" "startForegroundService" "complication never launches a background microphone FGS: $source"; then
      contract_missing=1
    fi
  done
  if ! source_must_contain "$recording_complication_source" "PhotoImageComplicationData.Builder" "center complication serves Drive background images"; then
    contract_missing=1
  fi

  for needle in \
    "val decision = StressDisplayPolicy.displayDecision(status, nowMs)" \
    "if (decision.displayable && score != null)" \
    "\"STR --\""; do
    if ! source_must_contain "$watch_metric_source" "$needle" "watch metric stress display policy: $needle"; then
      contract_missing=1
    fi
  done
  for needle in \
    "currentContextDisplayBlockers(status, nowMs)" \
    "currentContextDisplayBlockers(latest, nowMs)" \
    "HealthSignalFreshness.hasFreshExerciseContext(status, nowMs)" \
    "latestHasReliableMovementContext(latest, nowMs)" \
    "MovementModePolicy.classify(status, nowMs).suppressesMentalStress" \
    "HealthSignalFreshness.freshUnderlyingMovementContext("; do
    if ! source_must_contain "$stress_display_policy_source" "$needle" "stress display current movement veto: $needle"; then
      contract_missing=1
    fi
  done

  for needle in \
    "val timestampMs: Long = 0L" \
    "timestampMs = json.optNonNegativeLongOrNull(\"timestamp_ms\") ?: 0L" \
    "driveLastOperation = json.optCleanString(\"drive_last_operation\")" \
    "driveLastErrorKind = json.optCleanString(\"drive_last_error_kind\")" \
    "driveAccountEmail = json.optCleanString(\"drive_account_email\")"; do
    if ! source_must_contain "$status_source" "$needle" "status bridge timestamp keepalive contract: $needle"; then
      contract_missing=1
    fi
  done

  for needle in \
    "data class DriveDiagnosticSnapshot" \
    "fun diagnosticSnapshot()" \
    "DRIVE_ACCOUNT_FIELDS" \
    "fun driveAccountAboutUrl()" \
    "private val driveNetworkMutex = Mutex()" \
    "private suspend fun <T> withDriveNetworkSlot(" \
    "withDriveNetworkSlot(\"test_connection\")" \
    "withDriveNetworkSlot(\"recording_upload\")" \
    "withDriveNetworkSlot(\"health_upload\")" \
    "withDriveNetworkSlot(\"agent_face_download\")" \
    "withDriveNetworkSlot(\"agent_face_file_download\")" \
    "withDriveNetworkSlot(\"investigation_upload\")" \
    "data class DriveFileDownloadResult" \
    "cachedFileId: String? = null" \
    "cachedModifiedTime: String? = null" \
    "fields=files(id,name,modifiedTime,size,md5Checksum)" \
    "DriveFileDownloadStatus.NOT_MODIFIED" \
    "markDiagnostic(\"agent_face_file_download\", \"not_modified\"" \
    "accountEmail" \
    "driveFolderDiagnosticStage(" \
    "driveHttpErrorKind(" \
    "markDiagnostic(\"health_upload\"" \
    "markDiagnostic(operation, \"upload\""; do
    if ! source_must_contain "$drive_uploader_source" "$needle" "Drive upload diagnostics contract: $needle"; then
      contract_missing=1
    fi
  done

  for needle in \
    "const val METADATA_FILE_NAME = \"agent_face_background.meta.json\"" \
    "cachedMetadataForRequest(" \
    "readCachedMetadata(filesDir)" \
    "cachedFileId = cachedMetadata?.driveFileId" \
    "cachedModifiedTime = cachedMetadata?.driveModifiedTime" \
    "DriveFileDownloadStatus.NOT_MODIFIED" \
    "writeCachedMetadata(filesDir, imageName, result)"; do
    if ! source_must_contain "$agent_face_background_source" "$needle" "Agent Face background cache contract: $needle"; then
      contract_missing=1
    fi
  done

  for needle in \
    "fun emissionSignature(state: DynamicFaceState?)" \
    "fun decisionEmissionSignature("; do
    if ! source_must_contain "$dynamic_event_source" "$needle" "dynamic face event battery emission cap: $needle"; then
      contract_missing=1
    fi
  done

  for needle in \
    "fun emissionSignature(presentation: ClawHarkPresentation)" \
    "fun decisionEmissionSignature("; do
    if ! source_must_contain "$complication_event_source" "$needle" "complication event battery emission cap: $needle"; then
      contract_missing=1
    fi
  done

  for needle in \
	    "putBatteryProfile()" \
	    "\"battery_profile_name\", \"16h_mic_always_on\"" \
		    "\"battery_target_runtime_ms\", RecorderBatteryLifePolicy.TARGET_RUNTIME_MS" \
		    "\"battery_target_max_drain_percent_per_hour\", RecorderBatteryLifePolicy.TARGET_MAX_DRAIN_PERCENT_PER_HOUR" \
			    "\"recording_upload_interval_ms\", RecorderBatteryLifePolicy.RECORDING_UPLOAD_INTERVAL_MS" \
		    "\"recording_upload_policy\", RecordingUploadBudgetPolicy.POLICY" \
		    "\"recording_upload_strategy\", RecordingUploadBudgetPolicy.STRATEGY" \
		    "\"recording_upload_trickle_interval_ms\", RecorderBatteryLifePolicy.RECORDING_UPLOAD_TRICKLE_INTERVAL_MS" \
		    "\"recording_upload_backlog_drain_retry_ms\"" \
        "RecorderBatteryLifePolicy.RECORDING_UPLOAD_BACKLOG_DRAIN_RETRY_MS" \
	    "\"health_upload_interval_ms\", RecorderBatteryLifePolicy.HEALTH_UPLOAD_INTERVAL_MS" \
    "\"agent_face_sync_interval_ms\", RecorderBatteryLifePolicy.AGENT_FACE_SYNC_INTERVAL_MS" \
    "\"agent_face_render_interval_ms\", RecorderBatteryLifePolicy.AGENT_FACE_RENDER_INTERVAL_MS" \
    "\"main_activity_refresh_ms\", RecorderBatteryLifePolicy.MAIN_ACTIVITY_REFRESH_MS" \
		    "\"startup_recording_upload_enabled\", RecorderBatteryLifePolicy.STARTUP_RECORDING_UPLOAD_ENABLED" \
		    "\"startup_health_upload_enabled\", RecorderBatteryLifePolicy.STARTUP_HEALTH_UPLOAD_ENABLED" \
		    "\"startup_agent_face_sync_enabled\", RecorderBatteryLifePolicy.STARTUP_AGENT_FACE_SYNC_ENABLED" \
		    "\"startup_battery_telemetry_enabled\", RecorderBatteryLifePolicy.STARTUP_BATTERY_TELEMETRY_ENABLED" \
	    "\"mic_health_check_interval_ms\", RecorderBatteryLifePolicy.MIC_HEALTH_CHECK_INTERVAL_MS" \
	    "\"mic_heartbeat_interval_ms\", RecorderBatteryLifePolicy.MIC_HEARTBEAT_INTERVAL_MS" \
	    "\"watchdog_healthy_restart_interval_ms\"," \
    "\"watchdog_immediate_restart_delay_ms\", RecorderBatteryLifePolicy.WATCHDOG_IMMEDIATE_RESTART_DELAY_MS" \
    "\"dynamic_face_event_emit_interval_ms\", RecorderBatteryLifePolicy.DYNAMIC_FACE_EVENT_EMIT_INTERVAL_MS" \
    "\"continuous_health_services_measure_enabled\", RecorderBatteryLifePolicy.CONTINUOUS_HEALTH_SERVICES_MEASURE_ENABLED" \
    "\"samsung_heart_rate_continuous_hrv_enabled\"," \
    "\"samsung_eda_continuous_tracking_enabled\"," \
    "\"continuous_samsung_health_sensor_tracking_enabled\"," \
    "\"passive_activity_min_update_interval_ms\", RecorderBatteryLifePolicy.PASSIVE_ACTIVITY_MIN_UPDATE_INTERVAL_MS" \
    "\"rejected_activity_diagnostic_min_interval_ms\"," \
    "\"passive_daily_metrics_enabled\", RecorderBatteryLifePolicy.PASSIVE_DAILY_METRICS_ENABLED" \
    "accelerometer_movement_summary_enabled" \
    "accelerometer_movement_summary_interval_ms" \
    "drive_last_operation" \
    "drive_last_error_kind" \
    "drive_account_email" \
    "DriveTransferAttributionFields.putInto"; do
    if ! source_must_contain "$battery_event_source" "$needle" "battery profile telemetry: $needle"; then
      contract_missing=1
    fi
  done

  for needle in \
    "RecorderBatteryLifePolicy.CONTINUOUS_HEALTH_SERVICES_MEASURE_ENABLED" \
    "RecorderBatteryLifePolicy.RAW_HEART_RATE_SENSOR_FALLBACK_ENABLED" \
    "RecorderBatteryLifePolicy.RAW_HEARTBEAT_HRV_ENABLED" \
    "RecorderBatteryLifePolicy.CONTINUOUS_SAMSUNG_HEALTH_SENSOR_TRACKING_ENABLED" \
    "RecorderBatteryLifePolicy.PASSIVE_HEART_RATE_ENABLED" \
    "RecorderBatteryLifePolicy.PASSIVE_USER_ACTIVITY_ENABLED" \
    "RecorderBatteryLifePolicy.PASSIVE_DAILY_METRICS_ENABLED" \
    "RecorderBatteryLifePolicy.ACCELEROMETER_MOVEMENT_SUMMARY_ENABLED" \
    "startAccelerometerMovementSummary()" \
    "appendAccelerometerMovementSample(" \
    "accelerometerSampleG(" \
    "accelerometerMovementActiveReason(" \
    "samsungContinuousHeartRateOwnsPrimary" \
    "SamsungHealthSensorPolicy.isLikelySamsungDevice()" \
    "passiveHealthMonitoringConfig(" \
    "superseded by Samsung HEART_RATE_CONTINUOUS for 16h battery policy" \
    "currentPassiveMonitoringConfig() == passiveConfig" \
    "Passive Health Services listener already matches 16h battery config" \
    "fun refreshRuntime(" \
    "adaptivePlan: AdaptiveBatteryPlan = runtimeAdaptiveBatteryPlan" \
    "refreshAdaptiveBatteryPlan(adaptivePlan: AdaptiveBatteryPlan)" \
    "keepPassiveMovementEnabled = runtimeAdaptiveBatteryPlan.keepPassiveMovementEnabled" \
    "startHealthServicesHeartRate(forceFallback = true)" \
    "startRawHeartRateSensorFallback(forceFallback = true)" \
    "samsungHealthSensorTracker.restart(" \
    "samsungHealthSensorTracker.appendUnsupportedDeviceSnapshot()" \
    "disabled by 16h battery policy" \
    "store.appendAvailability(\"passive_activity\","; do
    if ! source_must_contain "$health_tracker_source" "$needle" "health tracker battery contract: $needle"; then
      contract_missing=1
    fi
  done

  if ! source_must_order "$health_tracker_source" "startAccelerometerMovementSummary()" "if (!permissionPlan.canTrackAnyTelemetry && !shouldProbeSamsung)" "health tracker starts accelerometer movement before health permission gates"; then
    contract_missing=1
  fi
  for needle in \
    "running = accelerometerMovementRequested" \
    "stopVitalMonitoring(stopMovement = false)" \
    "stopPortableVitalMonitoring(stopMovement = false)" \
    "if (stopMovement) stopAccelerometerMovementSummary()"; do
    if ! source_must_contain "$health_tracker_source" "$needle" "health tracker movement-only runtime contract: $needle"; then
      contract_missing=1
    fi
  done

		  for needle in \
		    "shouldSkipBatteryProfileHeartRateUpdate" \
		    "shouldSkipBatteryProfileActivityUpdate" \
		    "heartRateBatteryProfilePresentationBand" \
	    "HealthInsightPolicy.HR_HIGH_BPM" \
	    "HealthInsightPolicy.HR_CRITICAL_BPM" \
	    "shouldSkipBatteryProfileDailyMetricUpdate" \
	    "shouldSkipBatteryProfileRejectedHeartRateDiagnostic" \
	    "shouldSkipBatteryProfileDeferredHeartRateDiagnostic" \
	    "shouldSkipBatteryProfileRejectedActivityDiagnostic" \
	    "shouldSkipBatteryProfileRejectedDailyMetricDiagnostic" \
	    "shouldSkipBatteryProfileAvailabilityDiagnostic" \
	    "fun appendMotionSummary(" \
	    "\"motion_summary\"" \
	    "\"sample_rate_hz\"" \
	    "\"active_reason\"" \
	    "\"motion_summary_active_count\"" \
	    "\"motion_summary_active_streak_duration_ms\"" \
	    "isBatteryProfileSourceOnlyAvailability" \
		    "putBatteryProfileSourceOnlyAvailabilityLatestFields" \
		    "androidRawHeartbeatCapabilityOwnsPrimaryHrv" \
		    "RecorderBatteryLifePolicy.PASSIVE_ACTIVITY_MIN_UPDATE_INTERVAL_MS" \
		    "RecorderBatteryLifePolicy.REJECTED_HEART_RATE_DIAGNOSTIC_MIN_INTERVAL_MS" \
		    "RecorderBatteryLifePolicy.REJECTED_ACTIVITY_DIAGNOSTIC_MIN_INTERVAL_MS" \
		    "RecorderBatteryLifePolicy.REJECTED_DAILY_METRIC_DIAGNOSTIC_MIN_INTERVAL_MS" \
	    "RecorderBatteryLifePolicy.AVAILABILITY_DIAGNOSTIC_MIN_INTERVAL_MS" \
	    "DynamicFaceEvent.decisionEmissionSignature" \
	    "ComplicationInsightEvent.decisionEmissionSignature" \
		    "fun appendHealthSnapshot(" \
		    "fun appendDriveTransferAttribution(" \
		    "fun appendMicHeartbeat(" \
		    "status: ClawHarkStatus? = null" \
		    "HealthEvidenceEventFields.putInto(this, status, latestHealth, atMs)" \
		    "\"health_snapshot\"" \
		    "\"mic_heartbeat\""; do
	    if ! source_must_contain "$health_store_source" "$needle" "health store battery throttle: $needle"; then
	      contract_missing=1
	    fi
  done

	  for needle in \
	    "const val MOVEMENT_RATE_CONTEXT_MS = 15 * 60 * 1000L" \
	    "fun isMovementRateContextFresh(" \
	    "isMovementRateContextFresh(stepsPerMinAtMs, nowMs)" \
	    "isMovementRateContextFresh(distanceMPerMinAtMs, nowMs)" \
	    "isMovementRateContextFresh(caloriesPerMinAtMs, nowMs)" \
	    "const val BIKING_CONTEXT_MS = 2 * 60 * 60 * 1000L" \
	    "fun isBikingContextFresh(" \
	    "if (isBikingContextFresh(activityState, exerciseType, activityAtMs, nowMs)) return true"; do
	    if ! source_must_contain "$health_freshness_source" "$needle" "movement/biking freshness contract: $needle"; then
	      contract_missing=1
	    fi
	  done

	  for needle in \
	    "putObservedMovementRate(" \
	    "\"\${prefix}_observed\"" \
	    "\"\${prefix}_observed_reason\"" \
	    "HealthSignalFreshness.MOVEMENT_RATE_CONTEXT_MS" \
	    "\"below_movement_threshold\"" \
	    "\"motion_summary_at_ms\"" \
	    "\"motion_summary_sample_count\"" \
	    "\"motion_summary_active_streak_duration_ms\""; do
	    if ! source_must_contain "$health_evidence_source" "$needle" "movement rate observed diagnostics contract: $needle"; then
	      contract_missing=1
	    fi
	  done

	  if ! source_must_contain "$cycling_zone_source" "HealthSignalFreshness.isBikingContextFresh(" "cycling Zone 2 uses long-ride freshness"; then
	    contract_missing=1
	  fi
	  if ! source_must_contain "$cycling_zone_source" "freshActivityContradictsCycling(status, nowMs)" "cycling inference ignores stale contradictory activity labels"; then
	    contract_missing=1
	  fi
	  if ! source_must_contain "$cycling_zone_source" "HealthSignalFreshness.isMovementRateContextFresh(status.stepsPerMinAtMs, nowMs)" "cycling inference uses battery-cadence movement-rate freshness"; then
	    contract_missing=1
	  fi

	  for needle in \
    "INFERRED_CYCLING_MIN_DISTANCE_M_PER_MIN" \
    "INFERRED_CYCLING_MIN_CALORIES_PER_MIN_WITHOUT_DISTANCE" \
    "fun isInferredCyclingContext(" \
    "Cycling inferred"; do
    if ! source_must_contain "$cycling_zone_source" "$needle" "cycling inference contract: $needle"; then
      contract_missing=1
    fi
  done

  if ! source_must_contain "$dynamic_rules_source" "CyclingHeartRateZonePolicy.dynamicState(status, nowMs, cyclingZoneTarget)?.let { return it }" "dynamic face routes explicit/inferred cycling before generic exercise"; then
    contract_missing=1
  fi

  if [[ "$contract_missing" -eq 0 ]]; then
    ok "16-hour battery-life source contract present"
  fi
}

validate_samsung_raw_sensor_probe_contract() {
  local policy_source="app/src/main/java/ai/etti/clawhark/RecorderBatteryLifePolicy.kt"
  local tracker_source="app/src/main/java/ai/etti/clawhark/HealthMetricsTracker.kt"
  local samsung_source="app/src/main/java/ai/etti/clawhark/SamsungHealthSensorSupport.kt"
  local store_source="app/src/main/java/ai/etti/clawhark/HealthMetricsStore.kt"
  local evidence_source="app/src/main/java/ai/etti/clawhark/HealthEvidenceEventFields.kt"
  local compaction_source="app/src/main/java/ai/etti/clawhark/HealthEvidenceCompaction.kt"
  local status_source="app/src/main/java/ai/etti/clawhark/ClawHarkStatus.kt"
  local capability_source="app/src/main/java/ai/etti/clawhark/HealthCapabilitySnapshot.kt"
  local decoder_source="app/src/main/java/ai/etti/clawhark/SamsungRawSensorValueDecoder.kt"
  local contract_missing=0
  local needle

  for needle in \
    "const val SAMSUNG_RAW_SENSOR_DIAGNOSTIC_ENABLED = true" \
    "const val SAMSUNG_RAW_SENSOR_DIAGNOSTIC_DELAY_US = SensorManager.SENSOR_DELAY_NORMAL" \
    "const val SAMSUNG_RAW_SENSOR_DIAGNOSTIC_MAX_REPORT_LATENCY_US = 5 * 1000 * 1000" \
    "const val SAMSUNG_RAW_SENSOR_DIAGNOSTIC_WINDOW_MS = 15 * 1000L" \
    "const val SAMSUNG_HEART_RATE_CONTINUOUS_HRV_EMIT_INTERVAL_MS = 5 * 60 * 1000L"; do
    if ! source_must_contain "$policy_source" "$needle" "Samsung raw sensor probe battery gate: $needle"; then
      contract_missing=1
    fi
  done

  for needle in \
    "startSamsungRawSensorDiagnosticProbe()" \
    "SamsungHealthSensorPolicy.isLikelySamsungDevice()" \
    "samsungRawDiagnosticSensors()" \
    "RecorderBatteryLifePolicy.SAMSUNG_RAW_SENSOR_DIAGNOSTIC_WINDOW_MS" \
    "requiredPermission = requiredPermissionOrNull()" \
    "javaClass.getMethod(\"getRequiredPermission\")" \
    "\"hr_raw\" in identity" \
    "\"ppg\" in identity"; do
    if ! source_must_contain "$tracker_source" "$needle" "Samsung raw sensor probe tracker contract: $needle"; then
      contract_missing=1
    fi
  done

	  for needle in \
	    "val requiredPermission: String? = null" \
	    "samsungSdkTrackerTypes" \
	    "samsungSdkValueKeys" \
	    "samsungHeartRateContinuousValueKeys" \
	    "samsungEdaContinuousValueKeys" \
	    "\"samsung_health_sensor_sdk_tracker_types\"" \
	    "\"samsung_health_sensor_sdk_value_keys\"" \
	    "\"samsung_heart_rate_continuous_value_keys\"" \
	    "\"samsung_eda_continuous_value_keys\"" \
	    "put(\"required_permission\", it)"; do
	    if ! source_must_contain "$capability_source" "$needle" "Samsung raw sensor permission capability contract: $needle"; then
	      contract_missing=1
	    fi
	  done

	  for needle in \
	    "ValueKey\\\$AccelerometerSet" \
	    "ValueKey\\\$BiaSet" \
	    "ValueKey\\\$EcgSet" \
	    "ValueKey\\\$EdaSet" \
	    "ValueKey\\\$HeartRateSet" \
	    "ValueKey\\\$MfBiaSet" \
	    "ValueKey\\\$PpgGreenSet" \
	    "ValueKey\\\$PpgIrSet" \
	    "ValueKey\\\$PpgRedSet" \
	    "ValueKey\\\$PpgSet" \
	    "ValueKey\\\$SkinTemperatureSet" \
	    "ValueKey\\\$SpO2Set" \
	    "ValueKey\\\$SweatLossSet" \
	    "staticValueKeyNames(" \
	    "sdkValueKeys = allSdkValueKeys.sorted()" \
	    "heartRateContinuousValueKeys = heartRateContinuousValueKeys.sorted()" \
	    "return SamsungHealthSensorPolicy.isLikelySamsungDevice()" \
	    "fun appendUnsupportedDeviceSnapshot()" \
	    "not_samsung_device" \
	    "val classes = if (sdkAvailable) SamsungReflectionClasses.load() else null"; do
	    if ! source_must_contain "$samsung_source" "$needle" "Samsung SDK value-key audit contract: $needle"; then
	      contract_missing=1
	    fi
	  done

	  for needle in \
    "appendSamsungRawSensorProbe(" \
    "sensor.requiredPermission" \
    "SamsungRawSensorValueDecoder.decode" \
    "\"sensor_required_permission\"" \
    "\"registration_blocker\"" \
    "\"value_raw_ints\"" \
    "\"value_raw_u32\"" \
    "\"value_raw_hex\"" \
    "\"value_decoded_kind\"" \
    "\"value_packed_24bit_counts\"" \
    "\"samsung_raw_sensor_probe_last\"" \
    "\"samsung_raw_sensor_probe_samples\"" \
    "\"samsung_raw_sensor_probe_value_sensors\""; do
    if ! source_must_contain "$store_source" "$needle" "Samsung raw sensor probe store contract: $needle"; then
      contract_missing=1
    fi
  done

	  for needle in \
    "\"samsung_raw_sensor_probe_at_ms\"" \
    "\"samsung_raw_sensor_probe_last\"" \
    "\"samsung_raw_sensor_probe_samples\"" \
    "\"samsung_raw_sensor_probe_value_sensors\""; do
	    if ! source_must_contain "$evidence_source" "$needle" "Samsung raw sensor probe health evidence contract: $needle"; then
      contract_missing=1
    fi
  done

	  for needle in \
    "\"samsung_raw_sensor_probe_ref\"" \
    "\"samsung_raw_sensor_probe_ref_at_ms\"" \
    "\"samsung_raw_sensor_probe_ref_sample_count\"" \
    "\"samsung_raw_sensor_probe_ref_value_sensors\"" \
    "\"samsung_raw_sensor_probe_ref_last_sensor_name\"" \
    "\"samsung_raw_sensor_probe_ref_last_decoded_kind\""; do
	    if ! source_must_contain "$compaction_source" "$needle" "Samsung raw sensor compact reference contract: $needle"; then
      contract_missing=1
    fi
  done

	  for needle in \
	    "appendHeartRateContinuousDiagnosticSample(" \
	    "fun restart(" \
	    "RecorderBatteryLifePolicy.SAMSUNG_HEART_RATE_CONTINUOUS_DIAGNOSTIC_INTERVAL_MS" \
	    "SamsungHeartRateContinuousCapturePolicy.captureReason(" \
	    "hasIbiPacket = ibiList.isNotEmpty()" \
	    "diagnosticDue = diagnosticDue" \
	    ") ?: return" \
	    "store.appendSamsungHeartRateContinuousSample(" \
	    "rawTimestamp = timestamp.rawTimestamp" \
	    "timestampMode = timestamp.mode" \
	    "heartRateContinuousSamplesSeen" \
	    "heartRateContinuousIbiSamplesSeen"; do
    if ! source_must_contain "$samsung_source" "$needle" "Samsung HEART_RATE_CONTINUOUS tracker stream logging contract: $needle"; then
      contract_missing=1
    fi
  done

  for needle in \
    "fun appendSamsungHeartRateContinuousSample(" \
    "\"samsung_heart_rate_continuous\"" \
	    "\"samsung_heart_rate_continuous_raw_timestamp\"" \
	    "\"samsung_heart_rate_continuous_timestamp_mode\"" \
	    "\"samsung_heart_rate_continuous_heart_rate_bpm\"" \
	    "\"samsung_heart_rate_continuous_heart_rate_status\"" \
	    "\"samsung_heart_rate_continuous_heart_rate_status_label\"" \
	    "\"samsung_heart_rate_continuous_capture_reason\"" \
	    "\"samsung_heart_rate_continuous_ibi_ms\"" \
    "\"samsung_heart_rate_continuous_ibi_status\"" \
    "\"samsung_heart_rate_continuous_clean_ibi_count\"" \
    "\"samsung_heart_rate_continuous_low_confidence_ibi_count\"" \
    "\"samsung_heart_rate_continuous_non_positive_ibi_count\"" \
    "\"samsung_heart_rate_continuous_ibi_status_mismatch\""; do
    if ! source_must_contain "$store_source" "$needle" "Samsung HEART_RATE_CONTINUOUS store stream logging contract: $needle"; then
      contract_missing=1
    fi
  done

  for needle in \
    "val edaRawTimestamp: Long? = null" \
    "val edaTimestampMode: String? = null" \
    "json.optNonNegativeLongOrNull(\"eda_raw_timestamp\")" \
    "json.optCleanString(\"eda_timestamp_mode\")" \
    "rawTimestamp?.let { latest.put(\"eda_raw_timestamp\", it) }" \
    "safeTimestampMode?.let { latest.put(\"eda_timestamp_mode\", it) }" \
    "latest.remove(\"eda_raw_timestamp\")" \
    "latest.remove(\"eda_timestamp_mode\")" \
    "latest.remove(\"eda_sample_quality\")"; do
    if ! source_must_contain "$store_source" "$needle" "Samsung EDA provenance latest-store contract: $needle"; then
      contract_missing=1
    fi
  done

  for needle in \
    "edaRawTimestamp = status.edaRawTimestamp" \
    "edaTimestampMode = status.edaTimestampMode" \
    "json.put(\"eda_raw_timestamp\", it)" \
    "json.put(\"eda_timestamp_mode\", it)" \
    "add(\"eda_raw_timestamp\")" \
    "add(\"eda_timestamp_mode\")"; do
    if ! source_must_contain "$evidence_source" "$needle" "Samsung EDA provenance evidence contract: $needle"; then
      contract_missing=1
    fi
  done

  for needle in \
    "val edaRawTimestamp: Long? = null" \
    "val edaTimestampMode: String? = null" \
    "get() = extendedHealthFields.edaRawTimestamp" \
    "get() = extendedHealthFields.edaTimestampMode" \
    "edaRawTimestamp = json.optNonNegativeLongOrNull(\"eda_raw_timestamp\")" \
    "edaTimestampMode = json.optCleanString(\"eda_timestamp_mode\")"; do
    if ! source_must_contain "$status_source" "$needle" "Samsung EDA provenance status contract: $needle"; then
      contract_missing=1
    fi
  done

	  for needle in \
	    "SamsungRawSensorValueDecoder" \
	    "java.lang.Float.floatToRawIntBits" \
	    "\"packed_raw_24bit_counts\"" \
	    "\"hr_raw\" !in type && \"ppg\" !in type" \
	    "PACKED_24_BIT_MASK = 0x00ffffff"; do
	    if ! source_must_contain "$decoder_source" "$needle" "Samsung raw sensor value decoder contract: $needle"; then
	      contract_missing=1
	    fi
	  done

  local drive_source="app/src/main/java/ai/etti/clawhark/DriveUploader.kt"
  for needle in \
    "DRIVE_FOLDER_SEARCH_FIELDS = \"files(id,name,modifiedTime,createdTime)\"" \
    "DRIVE_FOLDER_SEARCH_ORDER_BY = \"modifiedTime desc\"" \
    "DRIVE_FOLDER_SEARCH_PAGE_SIZE = 10" \
    "fun driveFolderSearchUrl(" \
    "driveFolderSearchUrl(name, parentId)" \
    "Found \${files.length()} Drive folders named"; do
    if ! source_must_contain "$drive_source" "$needle" "Drive folder duplicate selection contract: $needle"; then
      contract_missing=1
    fi
  done

	  if [[ "$contract_missing" -eq 0 ]]; then
	    ok "Samsung raw sensor diagnostic probe and Drive folder selection contracts present in source"
	  fi
}

validate_samsung_sensor_aar() {
  local aar="$1"
  if ! command -v unzip >/dev/null 2>&1; then
    warn "unzip not found; cannot inspect Samsung Health Sensor SDK AAR contents"
    return
  fi
  if ! unzip -tqq "$aar" >/dev/null 2>&1; then
    fail "$aar is not a readable AAR/ZIP"
    return
  fi

  local aar_listing
  aar_listing="$(unzip -Z1 "$aar" 2>/dev/null || true)"
  if ! printf '%s\n' "$aar_listing" | grep -qx 'classes.jar'; then
    fail "$aar missing classes.jar"
    return
  fi

  if ! command -v jar >/dev/null 2>&1; then
    warn "jar not found; cannot verify Samsung Sensor SDK class names inside classes.jar"
    return
  fi

  local tmpdir class_listing
  tmpdir="$(mktemp -d "${TMPDIR:-/tmp}/clawhark-samsung-aar.XXXXXX")" || {
    warn "could not create temp dir for Samsung AAR inspection"
    return
  }
  if ! unzip -p "$aar" classes.jar > "$tmpdir/classes.jar" 2>/dev/null; then
    rm -rf "$tmpdir"
    fail "$aar classes.jar could not be extracted"
    return
  fi

  class_listing="$(jar tf "$tmpdir/classes.jar" 2>/dev/null || true)"
  rm -rf "$tmpdir"

  local required_classes=(
    'com/samsung/android/service/health/tracking/HealthTrackingService.class'
    'com/samsung/android/service/health/tracking/HealthTracker.class'
	    'com/samsung/android/service/health/tracking/HealthTrackerException.class'
	    'com/samsung/android/service/health/tracking/data/HealthTrackerType.class'
	    'com/samsung/android/service/health/tracking/data/ValueKey$AccelerometerSet.class'
	    'com/samsung/android/service/health/tracking/data/ValueKey$BiaSet.class'
	    'com/samsung/android/service/health/tracking/data/ValueKey$EcgSet.class'
	    'com/samsung/android/service/health/tracking/data/ValueKey$EdaSet.class'
	    'com/samsung/android/service/health/tracking/data/ValueKey$HeartRateSet.class'
	    'com/samsung/android/service/health/tracking/data/ValueKey$MfBiaSet.class'
	    'com/samsung/android/service/health/tracking/data/ValueKey$PpgGreenSet.class'
	    'com/samsung/android/service/health/tracking/data/ValueKey$PpgIrSet.class'
	    'com/samsung/android/service/health/tracking/data/ValueKey$PpgRedSet.class'
	    'com/samsung/android/service/health/tracking/data/ValueKey$PpgSet.class'
	    'com/samsung/android/service/health/tracking/data/ValueKey$SkinTemperatureSet.class'
	    'com/samsung/android/service/health/tracking/data/ValueKey$SpO2Set.class'
	    'com/samsung/android/service/health/tracking/data/ValueKey$SweatLossSet.class'
	  )
  local class_name
  for class_name in "${required_classes[@]}"; do
    if ! printf '%s\n' "$class_listing" | grep -Fxq "$class_name"; then
      fail "$aar does not look like Samsung Health Sensor SDK; missing $class_name"
      return
    fi
  done
	  ok "Samsung Health Sensor SDK AAR contents verified"
}

validate_samsung_sdk_packaged_in_apk() {
  local apk="app/build/outputs/apk/debug/app-debug.apk"
  if [[ ! -f "$apk" ]]; then
    return
  fi
  if ! command -v unzip >/dev/null 2>&1; then
    warn "unzip not found; cannot verify Samsung Sensor SDK classes were packaged into app APK"
    return
  fi

  local apk_listing dex_entries
  apk_listing="$(unzip -Z1 "$apk" 2>/dev/null || true)"
  dex_entries="$(printf '%s\n' "$apk_listing" | grep -E '^classes[0-9]*\.dex$' || true)"
  if [[ -z "$dex_entries" ]]; then
    fail "$apk has no dex entries; cannot verify Samsung Sensor SDK packaging"
    return
  fi

  local required_strings=(
	    'com/samsung/android/service/health/tracking/HealthTrackingService'
	    'com/samsung/android/service/health/tracking/data/HealthTrackerType'
	    'com/samsung/android/service/health/tracking/data/ValueKey$AccelerometerSet'
	    'com/samsung/android/service/health/tracking/data/ValueKey$EdaSet'
	    'com/samsung/android/service/health/tracking/data/ValueKey$HeartRateSet'
	    'com/samsung/android/service/health/tracking/data/ValueKey$PpgSet'
	    'com/samsung/android/service/health/tracking/data/ValueKey$SpO2Set'
	  )
  local required dex found
  for required in "${required_strings[@]}"; do
    found=false
    while IFS= read -r dex; do
      if unzip -p "$apk" "$dex" 2>/dev/null | grep -aFq "$required"; then
        found=true
        break
      fi
    done <<< "$dex_entries"
    if $found; then
      ok "$apk packages Samsung SDK class reference: $required"
    else
      fail "$apk missing packaged Samsung SDK class reference $required; rebuild after adding $SAMSUNG_AAR"
    fi
  done
}

json_has() {
  local json="$1"
  local pattern="$2"
  [[ "$json" == *"$pattern"* ]]
}

package_list_has() {
  local packages="$1"
  local package_name="$2"
  printf '%s\n' "$packages" | grep -Fxq "package:$package_name"
}

check_selected_watchface() {
  local wallpaper_dump="$1"
  if [[ -z "$wallpaper_dump" ]]; then
    warn "could not read current watch face from dumpsys wallpaper; select ai.etti.clawhark.face and inspect screenshot"
    return
  fi

  if printf '%s\n' "$wallpaper_dump" | grep -Fq "ai.etti.clawhark.face"; then
    ok "dumpsys wallpaper reports ClawHark WFF face selected"
    return
  fi

  if printf '%s\n' "$wallpaper_dump" | grep -Eq "com\\.(samsung|google)\\.wear\\.watchface\\.runtime/.+DeclarativeWatchFaceRuntime"; then
    ok "dumpsys wallpaper reports generic WFF runtime active; inspect screenshot for ClawHark WFF content"
    return
  fi

  if printf '%s\n' "$wallpaper_dump" | grep -Eiq 'ComponentInfo|mWallpaperComponent|WallpaperComponent|mCurrentWallpaper|serviceName|mName='; then
    watchface_selection_fail_or_warn "selected watch face is not ai.etti.clawhark.face; run DEBUG_SURFACE set-watchface and inspect screenshot"
  else
    warn "dumpsys wallpaper did not expose a selected watch face component; inspect screenshot for ClawHark WFF face"
  fi
}

clawhark_audio_context() {
  local audio_dump="$1"
  printf '%s\n' "$audio_dump" | grep -E -A8 -B4 "$CLAW_HARK_AUDIO_PACK_PATTERN" || true
}

json_field_present() {
  local json="$1"
  local key="$2"
  printf '%s' "$json" | grep -Eq "\"$key\"[[:space:]]*:"
}

json_bool_true() {
  local json="$1"
  local key="$2"
  printf '%s' "$json" | grep -Eq "\"$key\"[[:space:]]*:[[:space:]]*true"
}

json_bool_false() {
  local json="$1"
  local key="$2"
  printf '%s' "$json" | grep -Eq "\"$key\"[[:space:]]*:[[:space:]]*false"
}

json_int_equals() {
  local json="$1"
  local key="$2"
  local expected="$3"
  printf '%s' "$json" | grep -Eq "\"$key\"[[:space:]]*:[[:space:]]*$expected([^0-9]|$)"
}

json_number_equals() {
  local json="$1"
  local key="$2"
  local expected="$3"
  JSON_INPUT="$json" python3 - "$key" "$expected" <<'PY'
import json
import math
import os
import sys

key = sys.argv[1]
expected = float(sys.argv[2])
try:
    value = json.loads(os.environ["JSON_INPUT"]).get(key)
except Exception:
    sys.exit(1)
if isinstance(value, bool) or not isinstance(value, (int, float)):
    sys.exit(1)
sys.exit(0 if math.isclose(float(value), expected, rel_tol=0.0, abs_tol=0.000001) else 1)
PY
}

json_string_equals() {
  local json="$1"
  local key="$2"
  local expected="$3"
  printf '%s' "$json" | grep -Fq "\"$key\":\"$expected\"" ||
    printf '%s' "$json" | grep -Fq "\"$key\": \"$expected\""
}

read_status_json() {
  adb -s "$SERIAL" shell "run-as ai.etti.clawhark cat files/status/clawhark_status.json" 2>/dev/null | tr -d '\r' || true
}

read_health_json() {
  adb -s "$SERIAL" shell "run-as ai.etti.clawhark cat files/status/health_latest.json" 2>/dev/null | tr -d '\r' || true
}

read_agent_face_json() {
  adb -s "$SERIAL" shell "run-as ai.etti.clawhark cat files/status/agent_face.json" 2>/dev/null | tr -d '\r' || true
}

read_agent_face_payload_size_bytes() {
  adb -s "$SERIAL" shell "run-as ai.etti.clawhark sh -c 'wc -c < files/status/agent_face.json 2>/dev/null'" 2>/dev/null | tr -d '\r\n ' || true
}

read_agent_face_payload_sha256() {
  adb -s "$SERIAL" shell "run-as ai.etti.clawhark sha256sum files/status/agent_face.json" 2>/dev/null | awk '{print $1}' | tr -d '\r\n ' || true
}

read_agent_face_marker_json() {
  adb -s "$SERIAL" shell "run-as ai.etti.clawhark cat files/status/agent_face.drive_marker.json" 2>/dev/null | tr -d '\r' || true
}

read_agent_face_background_size_bytes() {
  adb -s "$SERIAL" shell "run-as ai.etti.clawhark sh -c 'wc -c < files/status/agent_face_background 2>/dev/null'" 2>/dev/null | tr -d '\r\n ' || true
}

kick_clawhark_runtime() {
  adb -s "$SERIAL" shell input keyevent KEYCODE_WAKEUP >/dev/null 2>&1 || true
  adb -s "$SERIAL" shell input keyevent KEYCODE_MENU >/dev/null 2>&1 || true
  adb -s "$SERIAL" shell am start -n ai.etti.clawhark/.MainActivity \
    -a ai.etti.clawhark.REFRESH_AGENT_FACE \
    --ez refresh_agent_face true >/dev/null 2>&1 &&
    ok "launched MainActivity to start recorder and refresh Agent Face" ||
    fail "MainActivity launch failed"

  # Starting the microphone FGS from the background can leave the session
  # silenced on Wear OS. MainActivity is foreground here, so use service
  # re-arm only as a fallback after the activity has had a chance to start it.
  local deadline=$((SECONDS + 20))
  local status_json=""
  while (( SECONDS <= deadline )); do
    status_json="$(read_status_json)"
    if [[ -n "$status_json" ]] &&
       json_bool_true "$status_json" "recording" &&
       json_bool_true "$status_json" "audio_record_active" &&
       json_bool_true "$status_json" "mic_hardware_active" &&
       json_bool_false "$status_json" "mic_silenced_by_system"; then
      ok "MainActivity foreground start produced unsilenced mic capture"
      return
    fi
    sleep 2
  done

  adb -s "$SERIAL" shell am start-foreground-service \
    -n ai.etti.clawhark/.RecordingService \
    -a ai.etti.clawhark.REARM_MIC \
    --es reason predeploy-foreground-rearm \
    --ez refresh_agent_face true >/dev/null 2>&1 &&
    ok "requested RecordingService foreground mic re-arm" ||
    warn "could not directly request RecordingService foreground mic re-arm"
}

wait_for_runtime_ready() {
  local timeout_seconds="$1"
  local deadline=$((SECONDS + timeout_seconds))
  local status_ready=false
  local health_ready=false

  while (( SECONDS <= deadline )); do
    status_json="$(read_status_json)"
    health_json="$(read_health_json)"
    status_ready=false
    health_ready=false
    if [[ -n "$status_json" ]] &&
       json_bool_true "$status_json" "recording" &&
       json_bool_true "$status_json" "audio_record_active" &&
       json_bool_true "$status_json" "mic_hardware_active" &&
       json_bool_false "$status_json" "mic_silenced_by_system"; then
      status_ready=true
    fi
    if [[ -n "$health_json" ]] &&
       json_field_present "$health_json" "watch_model" &&
       json_field_present "$health_json" "samsung_health_sensor_sdk_available"; then
      health_ready=true
    fi
    if $status_ready && $health_ready; then
      ok "runtime recorder and health latest became ready"
      return
    fi
    local remaining=$((deadline - SECONDS))
    (( remaining <= 0 )) && break
    sleep "$(( remaining < 5 ? remaining : 5 ))"
  done

  if ! $status_ready; then
    warn "runtime recorder did not become fully active within ${timeout_seconds}s"
  fi
  if ! $health_ready; then
    warn "health_latest did not become ready within ${timeout_seconds}s"
  fi
}

wait_for_samsung_heart_rate_stream() {
  local timeout_seconds="$1"
  local deadline=$((SECONDS + timeout_seconds))

  health_json="$(read_health_json)"
  if [[ -z "$health_json" ]]; then
    return
  fi
  if ! watch5_require_hrv_runtime && ! json_bool_true "$health_json" "samsung_heart_rate_tracker_started"; then
    return
  fi
  while (( SECONDS <= deadline )); do
    health_json="$(read_health_json)"
    if json_bool_true "$health_json" "samsung_heart_rate_tracker_started" &&
       json_field_present "$health_json" "samsung_heart_rate_continuous_at_ms"; then
      ok "Samsung HEART_RATE_CONTINUOUS stream sample became ready"
      return
    fi
    local remaining=$((deadline - SECONDS))
    (( remaining <= 0 )) && break
    sleep "$(( remaining < 10 ? remaining : 10 ))"
  done
  if watch5_require_hrv_runtime; then
    warn "Samsung HEART_RATE_CONTINUOUS stream did not become ready within ${timeout_seconds}s"
  fi
}

samsung_continuous_trackers_disabled_by_policy() {
  local json="$1"
  json_has "$json" "continuous trackers disabled by 16h battery policy"
}

check_samsung_continuous_tracker_runtime() {
  local health_json="$1"
  local supported_key="$2"
  local started_key="$3"
  local tracker_label="$4"

  if ! json_bool_true "$health_json" "$supported_key"; then
    return
  fi
  if json_bool_true "$health_json" "$started_key"; then
    ok "Samsung $tracker_label tracker started"
  elif [[ "$tracker_label" == "HEART_RATE_CONTINUOUS" ]] && watch5_require_hrv_runtime; then
    runtime_artifact_fail_or_warn "Samsung HEART_RATE_CONTINUOUS is required for Watch5 HRV but $started_key is not true"
  elif samsung_continuous_trackers_disabled_by_policy "$health_json"; then
    ok "Samsung $tracker_label intentionally disabled by 16h battery policy"
  else
    warn "Samsung $tracker_label is supported but $started_key is not true"
  fi
}

check_samsung_heart_rate_continuous_stream_runtime() {
  local health_json="$1"
  local label="$2"
  local validation

  if ! json_bool_true "$health_json" "samsung_heart_rate_tracker_started"; then
    if watch5_require_hrv_runtime; then
      runtime_artifact_fail_or_warn "$label missing required Samsung HEART_RATE_CONTINUOUS tracker start for HRV"
    fi
    return
  fi
  if ! json_field_present "$health_json" "samsung_heart_rate_continuous_at_ms"; then
    runtime_artifact_fail_or_warn "$label missing Samsung HEART_RATE_CONTINUOUS stream sample"
    return
  fi

  if ! command -v python3 >/dev/null 2>&1; then
    warn "python3 not found; cannot validate Samsung HEART_RATE_CONTINUOUS stream payload"
    return
  fi

  validation="$(JSON_INPUT="$health_json" python3 - <<'PY'
import json
import math
import os

try:
    data = json.loads(os.environ["JSON_INPUT"])
except Exception as exc:
    print(f"invalid JSON: {exc}")
    raise SystemExit(0)

issues = []

def number_or_none(key):
    value = data.get(key)
    if isinstance(value, bool) or not isinstance(value, (int, float)):
        return None
    if not math.isfinite(float(value)):
        return None
    return value

def require_int(key, minimum=0):
    value = data.get(key)
    if isinstance(value, bool) or not isinstance(value, int) or value < minimum:
        issues.append(f"{key} missing or invalid")
        return None
    return value

def require_list(key):
    value = data.get(key)
    if not isinstance(value, list):
        issues.append(f"{key} missing or not a list")
        return []
    return value

require_int("samsung_heart_rate_continuous_at_ms", 1)
require_int("samsung_heart_rate_continuous_raw_timestamp", 0)
timestamp_mode = data.get("samsung_heart_rate_continuous_timestamp_mode")
if not isinstance(timestamp_mode, str) or not timestamp_mode.strip():
    issues.append("samsung_heart_rate_continuous_timestamp_mode missing")
require_int("samsung_heart_rate_continuous_samples_seen", 1)
require_int("samsung_heart_rate_continuous_ibi_samples_seen", 0)
heart_rate = number_or_none("samsung_heart_rate_continuous_heart_rate_bpm")
if heart_rate is None or heart_rate <= 0:
    issues.append("samsung_heart_rate_continuous_heart_rate_bpm missing or invalid")
status = data.get("samsung_heart_rate_continuous_heart_rate_status")
if not isinstance(status, int):
    issues.append("samsung_heart_rate_continuous_heart_rate_status missing or invalid")
status_label = data.get("samsung_heart_rate_continuous_heart_rate_status_label")
if not isinstance(status_label, str) or not status_label.strip():
    issues.append("samsung_heart_rate_continuous_heart_rate_status_label missing")

ibi = require_list("samsung_heart_rate_continuous_ibi_ms")
ibi_status = require_list("samsung_heart_rate_continuous_ibi_status")
ibi_count = require_int("samsung_heart_rate_continuous_ibi_count", 0)
status_count = require_int("samsung_heart_rate_continuous_ibi_status_count", 0)
clean_count = require_int("samsung_heart_rate_continuous_clean_ibi_count", 0)
low_confidence_count = require_int("samsung_heart_rate_continuous_low_confidence_ibi_count", 0)
non_positive_count = require_int("samsung_heart_rate_continuous_non_positive_ibi_count", 0)
status_mismatch = data.get("samsung_heart_rate_continuous_ibi_status_mismatch")
if not isinstance(status_mismatch, bool):
    issues.append("samsung_heart_rate_continuous_ibi_status_mismatch missing or invalid")

if ibi_count is not None and ibi_count != len(ibi):
    issues.append("samsung_heart_rate_continuous_ibi_count does not match IBI list length")
if status_count is not None and status_count != len(ibi_status):
    issues.append("samsung_heart_rate_continuous_ibi_status_count does not match status list length")
if ibi_count == 0:
    issues.append("Samsung HEART_RATE_CONTINUOUS stream has no IBI values yet")
if clean_count is not None and low_confidence_count is not None and non_positive_count is not None and ibi_count is not None:
    if clean_count + low_confidence_count + non_positive_count != ibi_count:
        issues.append("Samsung HEART_RATE_CONTINUOUS IBI quality counts do not sum to IBI count")

print("\n".join(issues))
PY
)"

  if [[ -n "$validation" ]]; then
    while IFS= read -r issue; do
      [[ -z "$issue" ]] && continue
      runtime_artifact_fail_or_warn "$label Samsung HEART_RATE_CONTINUOUS stream invalid: $issue"
    done <<< "$validation"
  else
    ok "$label includes Samsung HEART_RATE_CONTINUOUS HR/status/IBI/status stream sample"
  fi
}

check_agent_face_drive_background_runtime() {
  local payload_json
  local marker_json
  local payload_size
  local payload_sha256
  local background_size
  local validation

  payload_json="$(read_agent_face_json)"
  marker_json="$(read_agent_face_marker_json)"
  payload_size="$(read_agent_face_payload_size_bytes)"
  payload_sha256="$(read_agent_face_payload_sha256)"
  background_size="$(read_agent_face_background_size_bytes)"

  if [[ -z "$payload_json" ]]; then
    runtime_artifact_fail_or_warn "Drive-backed Agent Face payload is missing on watch"
    return
  fi

  if ! command -v python3 >/dev/null 2>&1; then
    warn "python3 not found; cannot validate Drive-backed Agent Face background payload"
    return
  fi

  validation="$(
    AGENT_FACE_PAYLOAD="$payload_json" \
    AGENT_FACE_MARKER="$marker_json" \
    AGENT_FACE_PAYLOAD_BYTES="$payload_size" \
    AGENT_FACE_PAYLOAD_SHA256="$payload_sha256" \
    AGENT_FACE_BACKGROUND_SIZE="$background_size" \
    EXPECTED_AGENT_FACE_BACKGROUND_IMAGE="$EXPECTED_AGENT_FACE_BACKGROUND_IMAGE" \
    python3 - <<'PY'
import hashlib
import json
import os
import re

issues = []

raw_payload = os.environ.get("AGENT_FACE_PAYLOAD", "")
raw_marker = os.environ.get("AGENT_FACE_MARKER", "")
raw_payload_bytes = os.environ.get("AGENT_FACE_PAYLOAD_BYTES", "").strip()
raw_payload_sha256 = os.environ.get("AGENT_FACE_PAYLOAD_SHA256", "").strip()
raw_size = os.environ.get("AGENT_FACE_BACKGROUND_SIZE", "")
expected = os.environ.get("EXPECTED_AGENT_FACE_BACKGROUND_IMAGE", "").strip()

try:
    payload = json.loads(raw_payload)
except Exception as exc:
    print(f"Drive Agent Face payload is not valid JSON: {exc}")
    raise SystemExit(0)

background = (
    payload.get("background_image")
    or payload.get("backgroundImage")
    or payload.get("background_image_file")
    or payload.get("backgroundImageFile")
)

if not isinstance(background, str) or not background.strip():
    if expected:
        issues.append(f"Drive Agent Face payload missing expected background image {expected}")
    else:
        print("WARN Drive Agent Face payload has no background_image")
        raise SystemExit(0)
else:
    background = background.strip()
    if expected and background != expected:
        issues.append(f"Drive Agent Face payload background_image {background!r} != expected {expected!r}")
    allowed_name = re.compile(r"^[A-Za-z0-9._ -]{1,96}$")
    lower = background.lower()
    if background in {".", ".."} or "/" in background or "\\" in background:
        issues.append("Drive Agent Face background_image is not a local filename")
    if not allowed_name.fullmatch(background):
        issues.append("Drive Agent Face background_image contains unsupported characters")
    if not lower.endswith((".png", ".jpg", ".jpeg")):
        issues.append("Drive Agent Face background_image extension is not png/jpg/jpeg")

try:
    marker = json.loads(raw_marker)
except Exception as exc:
    issues.append(f"Drive Agent Face marker is missing or invalid JSON: {exc}")
else:
    payload_bytes = raw_payload.encode("utf-8")
    try:
        exact_payload_bytes = int(raw_payload_bytes)
    except Exception:
        exact_payload_bytes = 0
    if exact_payload_bytes <= 0:
        exact_payload_bytes = len(payload_bytes)
    if not re.fullmatch(r"[0-9a-fA-F]{64}", raw_payload_sha256 or ""):
        raw_payload_sha256 = hashlib.sha256(payload_bytes).hexdigest()
    if marker.get("source") != "drive":
        issues.append("Drive Agent Face marker source is not drive")
    if marker.get("payload_bytes") != exact_payload_bytes:
        issues.append("Drive Agent Face marker payload_bytes does not match payload")
    if marker.get("payload_sha256") != raw_payload_sha256.lower():
        issues.append("Drive Agent Face marker payload_sha256 does not match payload")
    if not isinstance(marker.get("synced_at_ms"), int) or marker.get("synced_at_ms") <= 0:
        issues.append("Drive Agent Face marker synced_at_ms missing or invalid")

try:
    size = int(raw_size)
except Exception:
    size = 0
if size <= 0:
    issues.append("Drive Agent Face background file is missing or empty")
elif size > 1048576:
    issues.append("Drive Agent Face background file exceeds 1 MiB bound")

print("\n".join(issues))
PY
  )"

  if [[ -n "$validation" ]]; then
    while IFS= read -r issue; do
      [[ -z "$issue" ]] && continue
      if [[ "$issue" == WARN\ * ]]; then
        warn "${issue#WARN }"
      else
        runtime_artifact_fail_or_warn "$issue"
      fi
    done <<< "$validation"
  else
    ok "Drive-backed Agent Face payload, marker, and background image verified"
  fi
}

check_stress_estimation_runtime() {
  local health_json="$1"
  local label="$2"
  local validation

  if ! command -v python3 >/dev/null 2>&1; then
    warn "python3 not found; cannot validate stress estimation runtime evidence"
    return
  fi

  validation="$(JSON_INPUT="$health_json" python3 - <<'PY'
import json
import math
import os

try:
    data = json.loads(os.environ["JSON_INPUT"])
except Exception as exc:
    print(f"invalid JSON: {exc}")
    raise SystemExit(0)

issues = []

def number(key, minimum=None, maximum=None, required=True):
    value = data.get(key)
    if isinstance(value, bool) or not isinstance(value, (int, float)) or not math.isfinite(float(value)):
        if required:
            issues.append(f"{key} missing or invalid")
        return None
    value = float(value)
    if minimum is not None and value < minimum:
        issues.append(f"{key} below {minimum}")
    if maximum is not None and value > maximum:
        issues.append(f"{key} above {maximum}")
    return value

def integer(key, minimum=None, required=True):
    value = data.get(key)
    if isinstance(value, bool) or not isinstance(value, int):
        if required:
            issues.append(f"{key} missing or invalid")
        return None
    if minimum is not None and value < minimum:
        issues.append(f"{key} below {minimum}")
    return value

def string(key, required=True):
    value = data.get(key)
    if not isinstance(value, str) or not value.strip():
        if required:
            issues.append(f"{key} missing or blank")
        return None
    return value

def boolean(key, required=True):
    value = data.get(key)
    if not isinstance(value, bool):
        if required:
            issues.append(f"{key} missing or invalid")
        return None
    return value

if string("stress_model_version") != "clawhark-stress-v15":
    issues.append("stress_model_version is not clawhark-stress-v15")
boolean("stress_available")
number("stress_score", 0, 100)
number("stress_confidence", 0, 1)
string("stress_confidence_tier")
integer("stress_at_ms", 1)
integer("stress_calculated_at_ms", 1)
string("stress_primary_driver")
drivers = data.get("stress_drivers")
if not isinstance(drivers, list) or not drivers:
    issues.append("stress_drivers missing or empty")

hr_score = number("stress_heart_rate_score", 0, 100)
hrv_score = number("stress_hrv_score", 0, 100)
hr_weight = number("stress_heart_rate_weight", 0, 1)
hrv_weight = number("stress_hrv_weight", 0, 1)
number("stress_signal_confidence_adjustment", -1, 1, required=False)
integer("stress_signal_skew_ms", 0, required=False)
string("stress_signal_alignment", required=False)

if hrv_weight is not None and hrv_weight <= 0:
    issues.append("stress_hrv_weight is not contributing")
if hrv_score is None:
    issues.append("stress_hrv_score missing; stress is not using HRV evidence")

clean_ibi_packet_count = integer("samsung_heart_rate_continuous_clean_ibi_count", 0, required=False)
hrv_rmssd = number("hrv_rmssd_ms", 1, 300)
integer("hrv_at_ms", 1)
hrv_source = string("hrv_source")
hrv_clean_rr_count = integer("hrv_clean_rr_count", 1)
hrv_raw_rr_count = integer("hrv_raw_rr_count", 1)
number("hrv_quality", 0, 1, required=False)
accepted_samsung_hrv = (
    hrv_rmssd is not None
    and hrv_source is not None
    and "samsung_health_sensor" in hrv_source
    and (hrv_clean_rr_count or 0) > 0
    and (hrv_raw_rr_count or 0) > 0
)
if data.get("samsung_heart_rate_tracker_started") is True and (
    (clean_ibi_packet_count or 0) > 0 or accepted_samsung_hrv
):
    boolean("hrv_available")
    if hrv_source and "samsung_health_sensor" not in hrv_source:
        issues.append("hrv_source is not the Samsung Health Sensor IBI bridge")
else:
    issues.append("Samsung HEART_RATE_CONTINUOUS did not provide accepted clean RR evidence for HRV")

print("\n".join(dict.fromkeys(issues)))
PY
)"

  if [[ -n "$validation" ]]; then
    while IFS= read -r issue; do
      [[ -z "$issue" ]] && continue
      runtime_artifact_fail_or_warn "$label stress runtime invalid: $issue"
    done <<< "$validation"
  else
    ok "$label includes Samsung HRV-backed stress model v11 runtime evidence"
  fi
}

permission_check_granted() {
  local result="$1"
  local normalized
  normalized="$(printf '%s' "$result" | tr '[:upper:]' '[:lower:]' | sed 's/^[[:space:]]*//;s/[[:space:]]*$//')"
  [[ "$normalized" == "granted" || "$normalized" == "true" || "$normalized" == "0" ]]
}

package_dump_permission_granted() {
  local permission="$1"
  local dump="${package_dump:-}"
  [[ -n "$dump" ]] || return 1
  printf '%s\n' "$dump" | awk -v permission="$permission" '
    index($0, permission ":") && index($0, "granted=true") { found = 1 }
    END { exit(found ? 0 : 1) }
  '
}

readonly DYNAMIC_CONTEXT_AUDIT_FIELDS=(
  "agent_face_dynamic_context_active"
  "agent_face_dynamic_context_eligible"
  "agent_face_dynamic_context_eligibility_reason"
  "agent_face_dynamic_context_priority_fresh_for_ms"
  "agent_face_dynamic_context_priority_decay_per_hour"
  "agent_face_dynamic_context_visible_line_count"
  "agent_face_dynamic_context_min_visible_lines"
  "agent_face_dynamic_context_candidate"
  "agent_face_dynamic_context_selected"
  "agent_face_dynamic_context_selection_reason"
  "agent_face_dynamic_context_selection_outcome"
  "agent_face_dynamic_context_min_takeover_priority"
)

readonly ROOT_PRIORITY_FEEDBACK_AUDIT_FIELDS=(
  "agent_face_priority_fresh_for_ms"
  "agent_face_priority_requested_fresh_for_ms"
  "agent_face_priority_decay_per_hour"
  "agent_face_priority_requested_decay_per_hour"
  "agent_face_priority_reason"
  "agent_face_feedback_key"
  "agent_face_priority_selection_candidate"
  "agent_face_priority_selection_selected"
  "agent_face_priority_selection_reason"
  "agent_face_priority_selection_outcome"
  "agent_face_priority_selection_mode"
  "agent_face_priority_selection_visible_line_count"
  "agent_face_priority_selection_min_visible_lines"
  "agent_face_priority_min_takeover_priority"
  "agent_face_priority_selection_margin"
  "agent_face_priority_selection_competing_mode"
  "agent_face_priority_selection_competing_priority"
  "agent_face_priority_selection_competing_priority_source"
  "agent_face_priority_selection_competing_protected"
  "agent_face_priority_feedback_schema_version"
  "agent_face_priority_feedback_events"
)

readonly AGENT_FACE_SIGNATURE_AUDIT_FIELDS=(
  "agent_face_decision_signature"
  "agent_face_decision_signature_version"
  "agent_face_priority_selection_reason"
  "agent_face_priority_selection_outcome"
  "agent_face_priority_selection_competing_priority_source"
  "agent_face_priority_selection_competing_protected"
  "agent_face_dynamic_context_effective_priority"
  "agent_face_dynamic_context_selection_reason"
  "agent_face_dynamic_context_selection_outcome"
  "agent_face_dynamic_context_priority_margin"
  "agent_face_dynamic_context_feedback_key"
  "agent_face_dynamic_context_competing_protected"
)

readonly ROOT_PRIORITY_RUNTIME_AUDIT_FIELDS=(
  "agent_face_decision_signature"
  "agent_face_decision_signature_version"
  "agent_face_priority_base"
  "agent_face_effective_priority"
  "agent_face_priority_fresh_for_ms"
  "agent_face_priority_decay_per_hour"
  "agent_face_priority_selection_candidate"
  "agent_face_priority_selection_selected"
  "agent_face_priority_selection_reason"
  "agent_face_priority_selection_outcome"
  "agent_face_priority_selection_visible_line_count"
  "agent_face_priority_selection_min_visible_lines"
  "agent_face_priority_min_takeover_priority"
)

validate_dynamic_context_audit_contract() {
  local context_contract_source="app/src/main/java/ai/etti/clawhark/AgentDynamicContextContract.kt"
  local audit_source="app/src/main/java/ai/etti/clawhark/AgentFaceAuditFields.kt"
  local dynamic_rules_source="app/src/main/java/ai/etti/clawhark/DynamicFaceRules.kt"
  local dynamic_event_source="app/src/main/java/ai/etti/clawhark/DynamicFaceEvent.kt"
  local complication_event_source="app/src/main/java/ai/etti/clawhark/ComplicationInsightEvent.kt"
  local payload_source="app/src/main/java/ai/etti/clawhark/AgentFacePayload.kt"
  local dynamic_priority_source="app/src/main/java/ai/etti/clawhark/DynamicFacePriority.kt"
  local presentation_source="app/src/main/java/ai/etti/clawhark/WatchFaceStatusPresentation.kt"
  local watch5_scenario_test="app/src/test/java/ai/etti/clawhark/Watch5ProDeploymentScenarioTest.kt"
  local agent_face_screen_source="app/src/main/java/ai/etti/clawhark/AgentFaceScreenContent.kt"
  local agent_face_activity_source="app/src/main/java/ai/etti/clawhark/AgentFaceActivity.kt"
  local health_store_source="app/src/main/java/ai/etti/clawhark/HealthMetricsStore.kt"
  local recording_service_source="app/src/main/java/ai/etti/clawhark/RecordingService.kt"
  local contract_missing=0
  local key needle

  if [[ ! -f "$context_contract_source" ]]; then
    fail "$context_contract_source missing; selector/audit visible-line contract can drift"
    contract_missing=1
  else
    for needle in \
      "const val MIN_VISIBLE_LINES = 3" \
      "fun normalizeMode" \
      "fun evidenceLines" \
      "fun visibleLineCount"; do
      if ! grep -Fq "$needle" "$context_contract_source"; then
        fail "$context_contract_source missing $needle"
        contract_missing=1
      fi
    done
  fi

  if [[ ! -f "$audit_source" ]]; then
    fail "$audit_source missing; cannot verify Agent dynamic-context audit contract"
    return
  fi
  for key in "${DYNAMIC_CONTEXT_AUDIT_FIELDS[@]}"; do
    if ! grep -Fq "\"$key\"" "$audit_source"; then
      fail "$audit_source missing $key"
      contract_missing=1
    fi
  done
  for key in "${ROOT_PRIORITY_FEEDBACK_AUDIT_FIELDS[@]}"; do
    if ! grep -Fq "\"$key\"" "$audit_source"; then
      fail "$audit_source missing root priority feedback audit field $key"
      contract_missing=1
    fi
  done
  for needle in "payload.priorityFreshForMs" "payload.priorityDecayPerHour" "payload.priorityReason" "payload.feedbackKey"; do
    if ! grep -Fq "$needle" "$audit_source"; then
      fail "$audit_source missing root priority feedback source $needle"
      contract_missing=1
    fi
  done
  for needle in "DynamicFacePriority.effectiveDecayPerHour(requested)" "json.put(effectiveKey, effective)"; do
    if ! grep -Fq "$needle" "$audit_source"; then
      fail "$audit_source missing effective priority-decay audit source $needle"
      contract_missing=1
    fi
  done
  for needle in "rootPrioritySelectionReason" "rootPrioritySelectionOutcome" "preempted_by_local" "AgentFaceVisibleLines.MIN_LINES"; do
    if ! grep -Fq "$needle" "$audit_source"; then
      fail "$audit_source missing root priority selection audit source $needle"
      contract_missing=1
    fi
  done
  for needle in \
    'val preemptedByPresentation = contextCandidate' \
    'val contextSelected = selectedDynamicState?.prioritySource == "agent" &&' \
    '!preemptedByPresentation' \
	    'val rootSelected = selectedDynamicState?.prioritySource == "agent" &&' \
	    'val safetyCompetitor = safetyPresentationCompetitorOrNull(' \
	    'candidateDynamicState' \
	    'val legacyRootSafetyCompetitor = safetyPresentationCompetitorOrNull(' \
	    'rootCandidateState' \
	    'safetyPresentationCompetitorForModeOrNull(presentationMode)' \
	    'drivePreemptedBySafety' \
	    '"preempted_by_$safetyToken"'; do
    if ! grep -Fq "$needle" "$audit_source"; then
      fail "$audit_source missing safety-preemption priority audit source $needle"
      contract_missing=1
    fi
  done
  for needle in "fun decisionSignature(" "SIGNATURE_FIELDS.joinToString" "private val SIGNATURE_FIELDS = listOf(" "signatureFrom(json)" "DECISION_SIGNATURE_VERSION"; do
    if ! grep -Fq "$needle" "$audit_source"; then
      fail "$audit_source missing Agent Face decision signature source $needle"
      contract_missing=1
    fi
  done
  for key in "${AGENT_FACE_SIGNATURE_AUDIT_FIELDS[@]}"; do
    if ! grep -Fq "\"$key\"" "$audit_source"; then
      fail "$audit_source missing Agent Face decision signature audit field $key"
      contract_missing=1
    fi
  done
  if ! grep -Fq "ineligible_\${eligibility.reason}" "$audit_source"; then
    fail "$audit_source missing ineligible dynamic-context selection reason"
    contract_missing=1
  fi
  if ! grep -Fq '"agent_face_dynamic_context_priority_margin"' "$audit_source"; then
    fail "$audit_source missing dynamic-context priority margin for Agent learning"
    contract_missing=1
  fi
  if ! grep -Fq '"agent_face_dynamic_context_priority_future_skew_ms"' "$audit_source"; then
    fail "$audit_source missing dynamic-context future timestamp skew for Agent learning"
    contract_missing=1
  fi
  if ! grep -Fq '"agent_face_dynamic_context_priority_timestamp_fault"' "$audit_source"; then
    fail "$audit_source missing dynamic-context future timestamp fault flag for Agent learning"
    contract_missing=1
  fi
  if ! grep -Fq '"agent_face_dynamic_context_priority_requested_fresh_for_ms"' "$audit_source"; then
    fail "$audit_source missing dynamic-context requested freshness audit field for over-cap Agent learning"
    contract_missing=1
  fi
  if ! grep -Fq '"agent_face_dynamic_context_priority_requested_decay_per_hour"' "$audit_source"; then
    fail "$audit_source missing dynamic-context requested decay audit field for sub-minimum Agent learning"
    contract_missing=1
  fi
  if ! grep -Fq "AgentDynamicContextContract.visibleLineCount" "$audit_source"; then
    fail "$audit_source does not use shared Agent visible-line contract"
    contract_missing=1
  fi
  for key in \
    "agent_face_dynamic_context_competing_mode" \
    "agent_face_dynamic_context_competing_priority" \
    "agent_face_dynamic_context_competing_priority_source" \
    "agent_face_dynamic_context_competing_protected"; do
    if ! grep -Fq "\"$key\"" "$audit_source"; then
      fail "$audit_source missing Agent/local competitor audit field $key"
      contract_missing=1
    fi
  done

  if [[ ! -f "$dynamic_rules_source" ]]; then
    fail "$dynamic_rules_source missing; cannot verify Agent selector contract"
    contract_missing=1
  else
    for needle in \
      "AgentDynamicContextContract.normalizeMode" \
      "AgentDynamicContextContract.evidenceLines" \
      "AgentDynamicContextContract.hasMinimumVisibleLines" \
      "fun isProtectedLocalDynamicState" \
      "priority = movementHeartRatePriority(freshHrBpm)" \
      "const val MOVEMENT_HEART_RATE_ATTENTION_PRIORITY = 64" \
      "const val MOVEMENT_HEART_RATE_HIGH_PRIORITY = 90" \
      "const val MOVEMENT_HEART_RATE_CRITICAL_PRIORITY = 94"; do
      if ! grep -Fq "$needle" "$dynamic_rules_source"; then
        fail "$dynamic_rules_source missing $needle"
        contract_missing=1
      fi
    done
  fi

  if [[ ! -f "$dynamic_priority_source" ]]; then
    fail "$dynamic_priority_source missing; cannot verify Agent priority default"
    contract_missing=1
  elif ! grep -Fq "const val DEFAULT_AGENT_PRIORITY = 50" "$dynamic_priority_source"; then
    fail "$dynamic_priority_source must keep missing Agent priority at normal priority 50"
    contract_missing=1
  fi
  if ! grep -Fq "isValidCompanionPriorityValue" "$dynamic_priority_source"; then
    fail "$dynamic_priority_source missing strict companion priority validation"
    contract_missing=1
  fi
  if [[ ! -f "$payload_source" ]]; then
    fail "$payload_source missing; cannot verify strict Drive priority parsing"
    contract_missing=1
  else
    for needle in \
      'validatePriorityField("payload", "priority")' \
      'validatePriorityField("dynamic_face", "priority")' \
      "DynamicFacePriority.isValidCompanionPriorityValue(value)"; do
      if ! grep -Fq "$needle" "$payload_source"; then
        fail "$payload_source missing strict priority parse guard $needle"
        contract_missing=1
      fi
    done
  fi
  if ! grep -Fq "const val MAX_AGENT_FRESH_FOR_MS = 4 * 60 * 60 * 1000L" "$dynamic_priority_source"; then
    fail "$dynamic_priority_source must cap Agent freshness overrides at 4 hours"
    contract_missing=1
  fi
	  if ! grep -Fq "coerceAtMost(MAX_AGENT_FRESH_FOR_MS)" "$dynamic_priority_source"; then
	    fail "$dynamic_priority_source must apply the Agent freshness cap before priority decay"
	    contract_missing=1
	  fi
	  if ! grep -Fq "const val MIN_AGENT_DECAY_PER_HOUR = 1.0" "$dynamic_priority_source"; then
	    fail "$dynamic_priority_source must keep stale Agent copy fading after the fresh-window cap"
	    contract_missing=1
	  fi
	  if ! grep -Fq "coerceAtLeast(MIN_AGENT_DECAY_PER_HOUR)" "$dynamic_priority_source"; then
	    fail "$dynamic_priority_source must apply the Agent minimum decay after the fresh-window cap"
	    contract_missing=1
	  fi
	  if ! grep -Fq "const val MIN_AGENT_TAKEOVER_PRIORITY = SOFT_REMINDER_PRIORITY" "$dynamic_priority_source"; then
	    fail "$dynamic_priority_source must keep low-priority Agent context below takeover threshold"
	    contract_missing=1
  fi
  if ! grep -Fq "priority_below_takeover_threshold" "$audit_source"; then
    fail "$audit_source missing low-priority Agent dynamic-context selection reason"
    contract_missing=1
  fi

  if [[ ! -f "$watch5_scenario_test" ]]; then
    fail "$watch5_scenario_test missing; cannot verify Watch5 Pro priority tie deployment scenarios"
    contract_missing=1
  else
    for needle in \
      "watch5ProUrgentDynamicContextTieLosesToFreshLocalHighHr" \
      "watch5ProUrgentRootDriveTieDoesNotPreemptFreshLocalHighHr" \
      "urgent-weather-tie" \
      "urgent-root-tie" \
      "assertEquals(\"selected\", event.getString(\"agent_face_dynamic_context_selection_outcome\"))" \
      "assertEquals(\"selected_drive\", event.getString(\"agent_face_priority_selection_outcome\"))" \
      "agent_face_dynamic_context_priority_margin" \
      "agent_face_priority_selection_margin" \
      "assertEquals(0, event.getInt(\"dynamic_face_competing_priority_margin\"))" \
      "assertEquals(0, event.getInt(\"agent_face_dynamic_context_priority_margin\"))" \
      "assertEquals(0, event.getInt(\"agent_face_priority_selection_margin\"))"; do
      if ! grep -Fq "$needle" "$watch5_scenario_test"; then
        fail "$watch5_scenario_test missing Watch5 Pro local-tie-wins scenario proof $needle"
        contract_missing=1
      fi
    done
  fi

  if [[ ! -f "$dynamic_event_source" ]]; then
    fail "$dynamic_event_source missing; cannot verify selected-vs-competing dynamic audit"
    contract_missing=1
  else
    for key in \
      "dynamic_face_competing_mode" \
      "dynamic_face_competing_priority" \
      "dynamic_face_competing_priority_source" \
      "dynamic_face_competing_priority_margin"; do
      if ! grep -Fq "\"$key\"" "$dynamic_event_source"; then
        fail "$dynamic_event_source missing selected-vs-competing audit field $key"
        contract_missing=1
      fi
    done
    for needle in 'agentFaceSignature: String? = null' '"agent_face=${agentFaceSignature.orEmpty()}"'; do
      if ! grep -Fq "$needle" "$dynamic_event_source"; then
        fail "$dynamic_event_source missing Agent Face decision signature source $needle"
        contract_missing=1
      fi
    done
  fi

  if [[ ! -f "$complication_event_source" ]]; then
    fail "$complication_event_source missing; cannot verify complication dynamic arbitration audit"
    contract_missing=1
  else
    for key in \
      "complication_dynamic_candidate_mode" \
      "complication_dynamic_candidate_priority" \
      "complication_dynamic_candidate_priority_source" \
      "complication_dynamic_selected_mode" \
      "complication_dynamic_selected_priority" \
      "complication_dynamic_selected_priority_source" \
      "complication_dynamic_competing_mode" \
      "complication_dynamic_competing_priority" \
      "complication_dynamic_competing_priority_source" \
      "complication_dynamic_competing_priority_margin"; do
      if ! grep -Fq "\"$key\"" "$complication_event_source"; then
        fail "$complication_event_source missing complication dynamic arbitration field $key"
        contract_missing=1
      fi
    done
    for needle in 'agentFaceSignature: String? = null' '"agent_face=${agentFaceSignature.orEmpty()}"'; do
      if ! grep -Fq "$needle" "$complication_event_source"; then
        fail "$complication_event_source missing Agent Face decision signature source $needle"
        contract_missing=1
      fi
    done
  fi

  if [[ ! -f "$presentation_source" ]]; then
    fail "$presentation_source missing; cannot verify WFF visible-line minimum"
    contract_missing=1
  else
    for needle in \
      "AgentDynamicContextContract.MIN_VISIBLE_LINES" \
      "preemptsNonProtectedLocal" \
      "DynamicFaceRules.isProtectedLocalDynamicState"; do
      if ! grep -Fq "$needle" "$presentation_source"; then
        fail "$presentation_source missing $needle"
        contract_missing=1
      fi
    done
  fi

  if [[ ! -f "$agent_face_screen_source" ]]; then
    fail "$agent_face_screen_source missing; cannot verify Agent Face app uses final watchface decision"
    contract_missing=1
  else
    for needle in \
      "WatchFaceDecisionSelector.select" \
      "object AgentFaceScreenText" \
      "fun dynamic(" \
      "WatchFaceCenterText.lines(presentation)" \
      "AgentFaceScreenContent.Dynamic" \
      "AgentFaceScreenContent.Drive" \
      "AgentFaceScreenContent.Presentation"; do
      if ! grep -Fq "$needle" "$agent_face_screen_source"; then
        fail "$agent_face_screen_source missing $needle"
        contract_missing=1
      fi
    done
  fi

  if [[ ! -f "$agent_face_activity_source" ]]; then
    fail "$agent_face_activity_source missing; cannot verify Agent Face screen presentation alignment"
    contract_missing=1
  else
    for needle in \
      "AgentFaceScreenSelector.select" \
      "renderDynamicState(screen.state, screen.presentation, payload, status, now)" \
      "renderDrivePayload(screen.payload, screen.presentation" \
      "AgentFaceScreenText.drive" \
      "AgentFaceScreenText.dynamic" \
      "renderDrivePayload" \
      "renderPresentation"; do
      if ! grep -Fq "$needle" "$agent_face_activity_source"; then
        fail "$agent_face_activity_source missing $needle"
        contract_missing=1
      fi
    done
    for needle in \
      "priorityAuditText(payload, status, nowMs, presentation)" \
      "AgentFaceAuditFields.putInto" \
      "feedbackAuditByTarget" \
      "rootPriorityAuditLine" \
      "dynamicPriorityAuditLine" \
      "feedbackKey" \
      "auto feedback"; do
      if ! grep -Fq "$needle" "$agent_face_screen_source"; then
        fail "$agent_face_screen_source missing Agent Face priority feedback detail source $needle"
        contract_missing=1
      fi
    done
    local dynamic_render_body
    dynamic_render_body="$(sed -n '/private fun renderDynamicState(/,/private fun applyBackgroundImage/p' "$agent_face_activity_source")"
    for needle in \
      "syncButton.visibility = View.VISIBLE" \
      "recorderToggleButton.visibility = View.VISIBLE" \
      "RecorderTogglePolicy.buttonLabel"; do
      if ! grep -Fq "$needle" <<<"$dynamic_render_body"; then
        fail "$agent_face_activity_source dynamic screen hides Agent Face operational control $needle"
        contract_missing=1
      fi
    done
    if grep -Fq "syncButton.visibility = View.GONE" <<<"$dynamic_render_body" ||
       grep -Fq "recorderToggleButton.visibility = View.GONE" <<<"$dynamic_render_body"; then
      fail "$agent_face_activity_source dynamic screen must keep Sync Drive and recorder toggle reachable"
      contract_missing=1
    fi
    if grep -Fq "FLAG_KEEP_SCREEN_ON" "$agent_face_activity_source" || grep -Fq "setTurnScreenOn(true)" "$agent_face_activity_source"; then
      fail "$agent_face_activity_source must not keep the Agent Face detail screen awake under the 16h battery profile"
      contract_missing=1
    fi
    if grep -Fq "DynamicFaceRules.select(status, payload, now)" "$agent_face_activity_source"; then
      fail "$agent_face_activity_source still bypasses final WatchFaceDecisionSelector presentation"
      contract_missing=1
    fi
  fi

  if [[ ! -f "$health_store_source" ]]; then
    fail "$health_store_source missing; cannot verify health_latest dynamic-context audit wiring"
    contract_missing=1
  else
    for needle in \
      "candidateDynamicState = state" \
      "selectedDynamicState = visibleState" \
	      "competingDynamicState = competingDynamicState" \
	      "competingState = competingDynamicState" \
	      "presentationMode = presentation?.mode ?: dynamicPresentation?.mode" \
	      "DynamicFaceEvent.decisionEmissionSignature(" \
	      "ComplicationInsightEvent.decisionEmissionSignature(" \
	      "AgentFaceAuditFields.decisionSignature(" \
	      "agentFaceSignature = agentFaceSignature" \
	      "presentation = presentation ?: dynamicPresentation"; do
      if ! grep -Fq "$needle" "$health_store_source"; then
        fail "$health_store_source missing $needle"
        contract_missing=1
      fi
    done
  fi

  if [[ ! -f "$recording_service_source" ]]; then
    fail "$recording_service_source missing; cannot verify bridge dynamic-context audit wiring"
    contract_missing=1
  else
    for needle in \
      "candidateDynamicState = watchFaceDecision.dynamicCandidate" \
      "selectedDynamicState = watchFaceDecision.selectedDynamicFace" \
      "competingDynamicState = watchFaceDecision.competingDynamicCandidate" \
      "state = watchFaceDecision.dynamicCandidate"; do
      if ! grep -Fq "$needle" "$recording_service_source"; then
        fail "$recording_service_source missing $needle"
        contract_missing=1
      fi
    done
    local bridge_complication_put
    bridge_complication_put="$(sed -n '/ComplicationInsightBridgeFields.putInto(/,/healthMetricsStore.recordComplicationInsight(/p' "$recording_service_source")"
    for needle in \
      "candidateDynamicState = watchFaceDecision.dynamicCandidate" \
      "selectedDynamicState = watchFaceDecision.selectedDynamicFace" \
      "competingDynamicState = watchFaceDecision.competingDynamicCandidate"; do
      if ! grep -Fq "$needle" <<<"$bridge_complication_put"; then
        fail "$recording_service_source bridge status complication fields missing $needle"
        contract_missing=1
      fi
    done
  fi

  if [[ "$contract_missing" -eq 0 ]]; then
    ok "Agent dynamic-context selection audit contract present in source"
  fi
}

validate_agent_face_payload_helper_contract() {
  local helper="skills/clawhark-watch/scripts/agent_face_payload.py"
  local contract_json
  local smoke_json
  local validation

  if [[ ! -f "$helper" ]]; then
    fail "$helper missing; cannot verify companion priority payload helper"
    return
  fi
  if ! command -v python3 >/dev/null 2>&1; then
    fail "python3 not found; cannot verify companion priority payload helper"
    return
  fi

  if ! contract_json="$(python3 "$helper" --print-contract 2>&1)"; then
    fail "$helper --print-contract failed: $contract_json"
    return
  fi
  validation="$(printf '%s' "$contract_json" | python3 -c '
import json
import sys

issues = []
try:
    data = json.load(sys.stdin)
except Exception as exc:
    print(f"invalid contract JSON: {exc}")
    raise SystemExit(0)

priority = data.get("priority", {})
aliases = priority.get("aliases", {})
freshness = data.get("freshness", {})
local = data.get("local_arbitration", {})
local_anchors = {
    item.get("mode"): item
    for item in local.get("anchors", [])
    if isinstance(item, dict) and item.get("mode")
}
protected_conditions = {
    item.get("mode"): item
    for item in local.get("protected_local_mode_conditions", [])
    if isinstance(item, dict) and item.get("mode")
}
audit = data.get("audit", {})
expected = {
    "schema": "clawhark_agent_face_priority_contract",
    "schema_version": 1,
    "priority.min": 1,
    "priority.max": 100,
    "priority.default": 50,
    "priority.min_dynamic_takeover": 25,
    "aliases.important": 80,
    "aliases.urgent": 90,
    "aliases.critical": 100,
    "freshness.default_fresh_for_ms": 600000,
    "freshness.max_fresh_for_ms": 14400000,
    "freshness.min_decay_per_hour": 1.0,
    "freshness.default_decay_per_hour": 12.0,
    "audit.decision_signature_version": 1,
    "audit.feedback_schema_version": 1,
    "audit.feedback_events_field": "agent_face_priority_feedback_events",
}
actual = {
    "schema": data.get("schema"),
    "schema_version": data.get("schema_version"),
    "priority.min": priority.get("min"),
    "priority.max": priority.get("max"),
    "priority.default": priority.get("default"),
    "priority.min_dynamic_takeover": priority.get("min_dynamic_takeover"),
    "aliases.important": aliases.get("important"),
    "aliases.urgent": aliases.get("urgent"),
    "aliases.critical": aliases.get("critical"),
    "freshness.default_fresh_for_ms": freshness.get("default_fresh_for_ms"),
    "freshness.max_fresh_for_ms": freshness.get("max_fresh_for_ms"),
    "freshness.min_decay_per_hour": freshness.get("min_decay_per_hour"),
    "freshness.default_decay_per_hour": freshness.get("default_decay_per_hour"),
    "audit.decision_signature_version": audit.get("decision_signature_version"),
    "audit.feedback_schema_version": audit.get("feedback_schema_version"),
    "audit.feedback_events_field": audit.get("feedback_events_field"),
}
for key, expected_value in expected.items():
    if actual.get(key) != expected_value:
        issues.append(f"{key} != {expected_value!r}")
for key, expected_value in {
    "strict_greater_priority_wins": True,
    "local_tie_wins": True,
    "battery_drain_visible": False,
    "battery_drain_audit_only": True,
}.items():
    if local.get(key) != expected_value:
        issues.append(f"local_arbitration.{key} != {expected_value!r}")
protected_modes = local.get("protected_local_modes")
for mode in ("biking_hr", "exercise_hr", "heart_rate_critical", "battery_low"):
    if not isinstance(protected_modes, list) or mode not in protected_modes:
        issues.append(f"local_arbitration.protected_local_modes missing {mode}")
for mode in ("stress_high", "stress_mixed_hr_high", "stress_mixed_hrv_high"):
    if isinstance(protected_modes, list) and mode in protected_modes:
        issues.append(f"local_arbitration.protected_local_modes should not include {mode}")
for mode in ("biking_hr", "exercise_hr", "heart_rate_critical", "battery_low"):
    condition = protected_conditions.get(mode)
    if not isinstance(condition, dict) or condition.get("protected") != "always":
        issues.append(f"local_arbitration.protected_local_mode_conditions.{mode} != always")
anchor_expected = {
    "heart_rate_rising": {"priority": 60, "companion_priority_80_result": "companion_wins", "protected": False},
    "heart_rate_attention": {"priority": 64, "example": "HR 101", "companion_priority_80_result": "companion_wins"},
    "stress_elevated": {"priority": 67, "companion_priority_80_result": "companion_wins", "protected": False},
    "hrv_recent_drop": {"priority": 68, "companion_priority_80_result": "companion_wins", "protected": False},
    "hrv_suppressed": {"priority": 68, "companion_priority_80_result": "companion_wins", "protected": False},
    "hr_hrv_strain": {"priority": 72, "companion_priority_80_result": "companion_wins", "protected": False},
    "stress_mixed_hrv_high": {
        "priority_caution": 72,
        "priority_high_min": 82,
        "priority_high_max": 98,
        "protected": False,
        "companion_priority_80_result": "companion_wins_at_caution_local_wins_when_high_by_priority",
        "companion_priority_100_result": "companion_wins",
    },
    "stress_mixed_hr_high": {
        "priority_caution": 72,
        "priority_high_min": 82,
        "priority_high_max": 98,
        "protected": False,
        "companion_priority_80_result": "companion_wins_at_caution_local_wins_when_high_by_priority",
        "companion_priority_100_result": "companion_wins",
    },
    "stress_hr_attention": {"priority": 74, "companion_priority_80_result": "companion_wins", "protected": False},
    "battery_low": {
        "priority": 74,
        "example": "battery <=15%, not charging",
        "companion_priority_80_result": "local_wins",
        "protected": True,
    },
    "movement_hr": {
        "priority_attention": 64,
        "priority_high_min": 90,
        "priority_critical_context": 94,
        "companion_priority_80_result": "companion_wins_until_hr_110",
        "protected": False,
    },
    "heart_rate_high": {"priority": 90, "example": "HR 110", "companion_priority_80_result": "local_wins"},
    "exercise_hr": {
        "priority_without_fresh_hr": 93,
        "priority_with_fresh_hr": 94,
        "priority_min": 93,
        "priority_max": 94,
        "protected": True,
    },
    "biking_hr": {
        "priority_without_fresh_hr": 95,
        "priority_with_fresh_hr": 96,
        "priority_min": 95,
        "priority_max": 96,
        "protected": True,
    },
    "heart_rate_critical": {"priority": 100, "protected": True},
    "stress_high": {
        "priority_min": 82,
        "priority_max": 98,
        "protected": False,
        "companion_priority_100_result": "companion_wins",
    },
}
for mode, expected_anchor in anchor_expected.items():
    anchor = local_anchors.get(mode)
    if not isinstance(anchor, dict):
        issues.append(f"local_arbitration.anchors missing {mode}")
        continue
    for key, expected_value in expected_anchor.items():
        if anchor.get(key) != expected_value:
            issues.append(f"local_arbitration.anchors.{mode}.{key} != {expected_value!r}")
targets = audit.get("feedback_event_targets")
if targets != ["root", "dynamic_context"]:
    issues.append("audit.feedback_event_targets != root,dynamic_context")
signature_fields = audit.get("decision_signature_fields")
for field in (
    "agent_face_priority_requested_fresh_for_ms",
    "agent_face_dynamic_context_priority_requested_fresh_for_ms",
    "agent_face_priority_requested_decay_per_hour",
    "agent_face_dynamic_context_priority_requested_decay_per_hour",
):
    if not isinstance(signature_fields, list) or field not in signature_fields:
        issues.append(f"audit.decision_signature_fields missing {field}")
fields = audit.get("feedback_event_fields")
for field in (
    "feedback_key",
    "feedback_key_source",
    "feedback_key_generated",
    "outcome",
    "decision_signature",
    "decision_signature_version",
    "effective_priority",
    "mode",
    "visible_line_count",
    "min_visible_lines",
    "min_takeover_priority",
    "priority_requested_decay_per_hour",
    "priority_margin",
    "competing_protected",
):
    if not isinstance(fields, list) or field not in fields:
        issues.append(f"audit.feedback_event_fields missing {field}")
required = audit.get("feedback_event_required_fields")
for field in (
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
):
    if not isinstance(required, list) or field not in required:
        issues.append(f"audit.feedback_event_required_fields missing {field}")
if audit.get("feedback_event_decision_signature_source") != "agent_face_decision_signature":
    issues.append("audit.feedback_event_decision_signature_source mismatch")
if audit.get("feedback_event_decision_signature_version") != 1:
    issues.append("audit.feedback_event_decision_signature_version != 1")
print("\n".join(issues))
')"
  if [[ -n "$validation" ]]; then
    while IFS= read -r issue; do
      [[ -n "$issue" ]] || continue
      fail "$helper priority contract invalid: $issue"
    done <<< "$validation"
    return
  fi

  if ! smoke_json="$(python3 "$helper" --print-watch5-priority-smoke --watch5-priority-smoke-phase selected --smoke-updated-at-ms 1000000 2>&1)"; then
    fail "$helper --print-watch5-priority-smoke selected failed: $smoke_json"
    return
  fi
  validation="$(printf '%s' "$smoke_json" | python3 -c '
import json
import sys

issues = []
try:
    data = json.load(sys.stdin)
except Exception as exc:
    print(f"invalid smoke JSON: {exc}")
    raise SystemExit(0)

dynamic = data.get("dynamic_face")
if not isinstance(dynamic, dict):
    issues.append("dynamic_face missing or not object")
    dynamic = {}
if data.get("updated_at_ms") != 1000000:
    issues.append("updated_at_ms != 1000000")
if data.get("priority") != 80:
    issues.append("root priority != 80")
if data.get("feedback_key") != "watch5-priority-smoke-root-selected":
    issues.append("root feedback_key mismatch")
if dynamic.get("mode") != "priority_smoke":
    issues.append("dynamic_face.mode mismatch")
if dynamic.get("priority") != 80:
    issues.append("dynamic_face.priority != 80")
if dynamic.get("feedback_key") != "watch5-priority-smoke-dynamic-selected":
    issues.append("dynamic_face feedback_key mismatch")

def visible_lines(value):
    if not isinstance(value, list):
        return []
    lines = []
    seen = set()
    for item in value:
        if not isinstance(item, str):
            continue
        text = " ".join(item.split())
        key = text.lower()
        if text and key not in seen:
            lines.append(text)
            seen.add(key)
    return lines

root_lines = visible_lines(data.get("watchface_lines"))
dynamic_lines = visible_lines(dynamic.get("watchface_lines"))
if len(root_lines) < 3:
    issues.append("root watchface_lines has fewer than 3 distinct lines")
if len(dynamic_lines) < 3:
    issues.append("dynamic_face watchface_lines has fewer than 3 distinct lines")
if dynamic_lines[:4] != ["SMOKE", "Priority 80", "Beats mild HR", "Selected phase"]:
    issues.append("dynamic_face smoke lines do not match expected priority proof")
print("\n".join(issues))
')"
  if [[ -n "$validation" ]]; then
    while IFS= read -r issue; do
      [[ -n "$issue" ]] || continue
      fail "$helper Watch5 priority selected smoke invalid: $issue"
    done <<< "$validation"
    return
  fi

  if ! smoke_json="$(python3 "$helper" --print-watch5-priority-smoke --watch5-priority-smoke-phase lost --smoke-updated-at-ms 1000000 2>&1)"; then
    fail "$helper --print-watch5-priority-smoke lost failed: $smoke_json"
    return
  fi
  validation="$(printf '%s' "$smoke_json" | python3 -c '
import json
import sys

issues = []
try:
    data = json.load(sys.stdin)
except Exception as exc:
    print(f"invalid smoke JSON: {exc}")
    raise SystemExit(0)

dynamic = data.get("dynamic_face")
if not isinstance(dynamic, dict):
    issues.append("dynamic_face missing or not object")
    dynamic = {}
if data.get("updated_at_ms") != 1000000:
    issues.append("updated_at_ms != 1000000")
if data.get("priority") != 80:
    issues.append("root priority != 80")
if data.get("feedback_key") != "watch5-priority-smoke-root-lost":
    issues.append("root feedback_key mismatch")
if dynamic.get("mode") != "priority_smoke":
    issues.append("dynamic_face.mode mismatch")
if dynamic.get("priority") != 80:
    issues.append("dynamic_face.priority != 80")
if dynamic.get("feedback_key") != "watch5-priority-smoke-dynamic-lost":
    issues.append("dynamic_face feedback_key mismatch")

def visible_lines(value):
    if not isinstance(value, list):
        return []
    lines = []
    seen = set()
    for item in value:
        if not isinstance(item, str):
            continue
        text = " ".join(item.split())
        key = text.lower()
        if text and key not in seen:
            lines.append(text)
            seen.add(key)
    return lines

root_lines = visible_lines(data.get("watchface_lines"))
dynamic_lines = visible_lines(dynamic.get("watchface_lines"))
if len(root_lines) < 3:
    issues.append("root watchface_lines has fewer than 3 distinct lines")
if len(dynamic_lines) < 3:
    issues.append("dynamic_face watchface_lines has fewer than 3 distinct lines")
if dynamic_lines[:4] != ["SMOKE", "Priority 80", "HR 110 competes", "Selected phase"]:
    issues.append("dynamic_face lost smoke lines do not match expected priority proof")
print("\n".join(issues))
')"
  if [[ -n "$validation" ]]; then
    while IFS= read -r issue; do
      [[ -n "$issue" ]] || continue
      fail "$helper Watch5 priority lost smoke invalid: $issue"
    done <<< "$validation"
    return
  fi

  if ! smoke_json="$(python3 "$helper" --print-watch5-protected-priority-smoke --smoke-updated-at-ms 1000000 2>&1)"; then
    fail "$helper --print-watch5-protected-priority-smoke failed: $smoke_json"
    return
  fi
  validation="$(printf '%s' "$smoke_json" | python3 -c '
import json
import sys

issues = []
try:
    data = json.load(sys.stdin)
except Exception as exc:
    print(f"invalid protected smoke JSON: {exc}")
    raise SystemExit(0)

dynamic = data.get("dynamic_face")
if not isinstance(dynamic, dict):
    issues.append("dynamic_face missing or not object")
    dynamic = {}
if data.get("updated_at_ms") != 1000000:
    issues.append("updated_at_ms != 1000000")
if data.get("priority") != 100:
    issues.append("root priority != 100")
if data.get("feedback_key") != "watch5-priority-smoke-root-protected":
    issues.append("root feedback_key mismatch")
if dynamic.get("mode") != "priority_protected_smoke":
    issues.append("dynamic_face.mode mismatch")
if dynamic.get("priority") != 100:
    issues.append("dynamic_face.priority != 100")
if dynamic.get("feedback_key") != "watch5-priority-smoke-dynamic-protected":
    issues.append("dynamic_face feedback_key mismatch")

def visible_lines(value):
    if not isinstance(value, list):
        return []
    lines = []
    seen = set()
    for item in value:
        if not isinstance(item, str):
            continue
        text = " ".join(item.split())
        key = text.lower()
        if text and key not in seen:
            lines.append(text)
            seen.add(key)
    return lines

root_lines = visible_lines(data.get("watchface_lines"))
dynamic_lines = visible_lines(dynamic.get("watchface_lines"))
if len(root_lines) < 3:
    issues.append("root watchface_lines has fewer than 3 distinct lines")
if len(dynamic_lines) < 3:
    issues.append("dynamic_face watchface_lines has fewer than 3 distinct lines")
if dynamic_lines[:4] != ["AGENT", "Priority 100", "Stress audit only", "Safety still wins"]:
    issues.append("dynamic_face protected smoke lines do not match expected Agent-first priority proof")
print("\n".join(issues))
')"
  if [[ -n "$validation" ]]; then
    while IFS= read -r issue; do
      [[ -n "$issue" ]] || continue
      fail "$helper Watch5 protected priority smoke invalid: $issue"
    done <<< "$validation"
    return
  fi

  if ! smoke_json="$(python3 "$helper" --print-watch5-priority-tie-smoke --smoke-updated-at-ms 1000000 2>&1)"; then
    fail "$helper --print-watch5-priority-tie-smoke failed: $smoke_json"
    return
  fi
  validation="$(printf '%s' "$smoke_json" | python3 -c '
import json
import sys

issues = []
try:
    data = json.load(sys.stdin)
except Exception as exc:
    print(f"invalid tie smoke JSON: {exc}")
    raise SystemExit(0)

dynamic = data.get("dynamic_face")
if not isinstance(dynamic, dict):
    issues.append("dynamic_face missing or not object")
    dynamic = {}
if data.get("updated_at_ms") != 1000000:
    issues.append("updated_at_ms != 1000000")
if data.get("priority") != 90:
    issues.append("root priority != 90")
if data.get("feedback_key") != "urgent-weather-tie-root":
    issues.append("root feedback_key mismatch")
if dynamic.get("mode") != "weather":
    issues.append("dynamic_face.mode mismatch")
if dynamic.get("priority") != 90:
    issues.append("dynamic_face.priority != 90")
if dynamic.get("feedback_key") != "urgent-weather-tie":
    issues.append("dynamic_face feedback_key mismatch")

def visible_lines(value):
    if not isinstance(value, list):
        return []
    lines = []
    seen = set()
    for item in value:
        if not isinstance(item, str):
            continue
        text = " ".join(item.split())
        key = text.lower()
        if text and key not in seen:
            lines.append(text)
            seen.add(key)
    return lines

root_lines = visible_lines(data.get("watchface_lines"))
dynamic_lines = visible_lines(dynamic.get("watchface_lines"))
if len(root_lines) < 3:
    issues.append("root watchface_lines has fewer than 3 distinct lines")
if len(dynamic_lines) < 3:
    issues.append("dynamic_face watchface_lines has fewer than 3 distinct lines")
if dynamic_lines[:4] != ["TIE", "Priority 90", "HR 110 competes", "Margin 0"]:
    issues.append("dynamic_face tie smoke lines do not match expected priority proof")
print("\n".join(issues))
')"
  if [[ -n "$validation" ]]; then
    while IFS= read -r issue; do
      [[ -n "$issue" ]] || continue
      fail "$helper Watch5 priority tie smoke invalid: $issue"
    done <<< "$validation"
    return
  fi

  if ! smoke_json="$(python3 "$helper" --print-watch5-root-selected-smoke --smoke-updated-at-ms 1000000 2>&1)"; then
    fail "$helper --print-watch5-root-selected-smoke failed: $smoke_json"
    return
  fi
  validation="$(printf '%s' "$smoke_json" | python3 -c '
import json
import sys

issues = []
try:
    data = json.load(sys.stdin)
except Exception as exc:
    print(f"invalid root selected smoke JSON: {exc}")
    raise SystemExit(0)

if data.get("updated_at_ms") != 1000000:
    issues.append("updated_at_ms != 1000000")
if data.get("priority") != 80:
    issues.append("root priority != 80")
if data.get("feedback_key") != "watch5-root-selected-drive":
    issues.append("root feedback_key mismatch")
if "dynamic_face" in data:
    issues.append("root selected smoke must not include dynamic_face")

def visible_lines(value):
    if not isinstance(value, list):
        return []
    lines = []
    seen = set()
    for item in value:
        if not isinstance(item, str):
            continue
        text = " ".join(item.split())
        key = text.lower()
        if text and key not in seen:
            lines.append(text)
            seen.add(key)
    return lines

root_lines = visible_lines(data.get("watchface_lines"))
items = data.get("items")
item_text = "\n".join(
    item.get("text", "")
    for item in items
    if isinstance(item, dict) and isinstance(item.get("text"), str)
) if isinstance(items, list) else ""
if len(root_lines) < 3:
    issues.append("root watchface_lines has fewer than 3 distinct lines")
if root_lines[:4] != ["Agent active", "Zone 2 ready", "Mic live always", "Drive controls face"]:
    issues.append("root selected smoke lines do not match expected visibility proof")
if "root:selected_drive" not in item_text:
    issues.append("root selected smoke item missing required target outcome")
print("\n".join(issues))
')"
  if [[ -n "$validation" ]]; then
    while IFS= read -r issue; do
      [[ -n "$issue" ]] || continue
      fail "$helper Watch5 root selected smoke invalid: $issue"
    done <<< "$validation"
    return
  fi

  if ! smoke_json="$(python3 "$helper" --print-watch5-root-priority-tie-smoke --smoke-updated-at-ms 1000000 2>&1)"; then
    fail "$helper --print-watch5-root-priority-tie-smoke failed: $smoke_json"
    return
  fi
  validation="$(printf '%s' "$smoke_json" | python3 -c '
import json
import sys

issues = []
try:
    data = json.load(sys.stdin)
except Exception as exc:
    print(f"invalid root tie smoke JSON: {exc}")
    raise SystemExit(0)

if data.get("updated_at_ms") != 1000000:
    issues.append("updated_at_ms != 1000000")
if data.get("priority") != 90:
    issues.append("root priority != 90")
if data.get("feedback_key") != "urgent-root-tie":
    issues.append("root feedback_key mismatch")
if "dynamic_face" in data:
    issues.append("root tie smoke must not include dynamic_face")

def visible_lines(value):
    if not isinstance(value, list):
        return []
    lines = []
    seen = set()
    for item in value:
        if not isinstance(item, str):
            continue
        text = " ".join(item.split())
        key = text.lower()
        if text and key not in seen:
            lines.append(text)
            seen.add(key)
    return lines

root_lines = visible_lines(data.get("watchface_lines"))
if len(root_lines) < 3:
    issues.append("root watchface_lines has fewer than 3 distinct lines")
if root_lines[:4] != ["Root tie", "Priority 90", "HR 110 competes", "Margin 0"]:
    issues.append("root tie smoke lines do not match expected priority proof")
print("\n".join(issues))
')"
  if [[ -n "$validation" ]]; then
    while IFS= read -r issue; do
      [[ -n "$issue" ]] || continue
      fail "$helper Watch5 root priority tie smoke invalid: $issue"
    done <<< "$validation"
    return
  fi

  if ! smoke_json="$(python3 "$helper" --print-watch5-root-mic-preempt-smoke --smoke-updated-at-ms 1000000 2>&1)"; then
    fail "$helper --print-watch5-root-mic-preempt-smoke failed: $smoke_json"
    return
  fi
  validation="$(printf '%s' "$smoke_json" | python3 -c '
import json
import sys

issues = []
try:
    data = json.load(sys.stdin)
except Exception as exc:
    print(f"invalid root mic preempt smoke JSON: {exc}")
    raise SystemExit(0)

if data.get("updated_at_ms") != 1000000:
    issues.append("updated_at_ms != 1000000")
if data.get("priority") != 100:
    issues.append("root priority != 100")
if data.get("feedback_key") != "watch5-root-mic-preempt-priority-100":
    issues.append("root feedback_key mismatch")
if "dynamic_face" in data:
    issues.append("root mic preempt smoke must not include dynamic_face")

def visible_lines(value):
    if not isinstance(value, list):
        return []
    lines = []
    seen = set()
    for item in value:
        if not isinstance(item, str):
            continue
        text = " ".join(item.split())
        key = text.lower()
        if text and key not in seen:
            lines.append(text)
            seen.add(key)
    return lines

root_lines = visible_lines(data.get("watchface_lines"))
items = data.get("items")
item_text = "\n".join(
    item.get("text", "")
    for item in items
    if isinstance(item, dict) and isinstance(item.get("text"), str)
) if isinstance(items, list) else ""
if len(root_lines) < 3:
    issues.append("root watchface_lines has fewer than 3 distinct lines")
if root_lines[:4] != ["Root mic safety", "Priority 100", "Mic recovery wins", "Margin 0"]:
    issues.append("root mic preempt smoke lines do not match expected safety proof")
if "root:preempted:preempted_by_mic_rearm_required:mic_rearm_required:0:watch5-root-mic-preempt-priority-100" not in item_text:
    issues.append("root mic preempt smoke item missing required analyzer event")
print("\n".join(issues))
')"
  if [[ -n "$validation" ]]; then
    while IFS= read -r issue; do
      [[ -n "$issue" ]] || continue
      fail "$helper Watch5 root mic preempt smoke invalid: $issue"
    done <<< "$validation"
    return
  fi

  ok "Agent Face companion priority helper emits valid contract and Watch5 priority smoke/tie payloads, including root selected and mic safety"
}

validate_war_log_analyzer_contract() {
  local analyzer="skills/clawhark-watch/scripts/analyze_war_logs.py"
  local missing=0
  local needle

  if [[ ! -f "$analyzer" ]]; then
    fail "$analyzer missing; cannot verify Watch5 soak analyzer presets"
    return
  fi

  for needle in \
    "WATCH5_16H_SOAK_MIN_HOURS = 16.0" \
    "WATCH5_16H_SOAK_MAX_HEALTH_EVENTS_PER_HOUR = 300.0" \
    "WATCH5_16H_SOAK_EVENT_RATE_LIMITS" \
    "\"battery_runtime\", 1.5" \
	    "\"daily_metric\", 4.5" \
	    "\"daily_metric_rejected\", 0.0" \
	    "\"heart_rate_source_upgrade\", 0.0" \
	    "\"hrv_rmssd\", 12.5" \
	    "\"samsung_heart_rate_continuous\", 12.5" \
	    "\"motion_summary\", 12.5" \
	    "\"stress\", 12.5" \
	    "\"user_activity\", 4.5" \
		    "\"user_activity_rejected\", 1.0" \
		    "\"mic_heartbeat\", 72.0" \
		    "\"health_snapshot\", 4.5" \
		    "\"drive_transfer_attribution\", 4.5" \
	    "health_snapshot_reasons" \
	    "health_snapshot_startup_rows" \
	    "health_snapshot_periodic_rows" \
	    "failed_stages" \
	    "motion_summary_sample_rate_hz" \
	    "motion_summary_active_streak_duration_ms" \
	    "motion_summary_active_reasons" \
	    "passive_activity_min_update_interval_ms" \
	    "rejected_activity_diagnostic_min_interval_ms" \
	    "\"dynamic_face\", 4.5" \
	    "\"complication_insight\", 4.5" \
	    "WATCH5_PRIORITY_LEARNING_MIN_KEYS = 12" \
	    "WATCH5_PRIORITY_LEARNING_KEYS" \
	    "WATCH5_PRIORITY_LEARNING_TARGETS" \
	    "WATCH5_PRIORITY_LEARNING_TARGET_OUTCOMES" \
	    "WATCH5_PRIORITY_LEARNING_COMPETITOR_SOURCES" \
	    "WATCH5_PRIORITY_LEARNING_EVENTS" \
    "normalize_preset" \
    "--preset" \
    "watch5-pro-16h-soak" \
    "priority-learning" \
    "apply_watch5_16h_soak_preset(args)" \
    "apply_watch5_priority_learning_preset(args)" \
    "args.require_current_battery_profile = True" \
    "args.require_samsung_sdk_audit = True" \
    "args.require_samsung_sdk_available = True" \
    "args.require_samsung_platform_connected = True" \
    "args.require_samsung_ibi_ready = True" \
    "args.require_samsung_ibi_packets = True" \
    "args.require_hrv_evidence = True" \
    "args.require_health_snapshots = True" \
    "args.require_recording_started_health_snapshot = True" \
    "args.require_health_snapshot_runtime_evidence = True" \
    "args.require_drive_account_evidence = True" \
    "--require-health-snapshots" \
    "--require-recording-started-health-snapshot" \
    "--require-health-snapshot-runtime-evidence" \
    "--require-drive-account-evidence" \
    "args.require_accepted_hrv = True" \
    "args.require_stress_model_evidence = True" \
    "args.require_stress_hrv_evidence = True" \
    "inferred_cycling_candidate_rows" \
    "stress_movement_blocked_rows" \
    "health_snapshot_runtime_rows" \
    "hrv_scored_component_rows" \
    "hrv_component_rows" \
    "raw_sensor_probe_rows" \
    "raw_sensor_probe_value_sensors" \
    "heart_rate_continuous_ibi_packet_rows" \
    "require_movement_evidence" \
    "require_cycling_evidence" \
    "require_accepted_hrv" \
    "require_stress_hrv_evidence" \
    "args.require_priority_feedback = True" \
    "args.require_priority_feedback_signatures = True" \
    "args.require_priority_feedback_embedded_signatures = True" \
    "args.require_priority_feedback_decay = True" \
    "args.require_priority_feedback_protected_competitor = True" \
    "args.require_priority_feedback_unprotected_competitor = True" \
    "args.require_priority_feedback_key" \
    "args.require_priority_feedback_competitor_source" \
    "watch5-root-selected-drive" \
    "watch5-priority-smoke-root-selected" \
    "watch5-priority-smoke-root-lost" \
    "watch5-priority-smoke-root-protected" \
    "watch5-priority-smoke-dynamic-lost" \
    "urgent-weather-tie" \
    "urgent-root-tie" \
    "watch5-priority-smoke-dynamic-protected" \
    "watch5-mic-preempt-priority-100" \
    "root:selected_drive" \
    "root:preempted" \
    "watch5-root-mic-preempt-priority-100" \
    "priority feedback key missing" \
    "priority feedback event missing" \
    "priority feedback events missing effective decay rates" \
    "priority feedback competitor source missing" \
    "priority feedback protected competitor is missing" \
    "priority feedback unprotected competitor is missing"; do
    if ! grep -Fq -- "$needle" "$analyzer"; then
      fail "$analyzer missing Watch5 analyzer contract source: $needle"
      missing=1
    fi
  done

  if ! command -v python3 >/dev/null 2>&1; then
    fail "python3 not found; cannot verify Watch5 war-log analyzer help"
    missing=1
  else
    local help_text
    if ! help_text="$(python3 "$analyzer" --help 2>&1)"; then
      fail "$analyzer --help failed: $help_text"
      missing=1
    else
      for needle in \
        "--preset" \
        "watch5-pro-16h-soak" \
        "priority-learning" \
        "--watch5-16h-soak" \
        "--watch5-priority-learning" \
        "--require-current-battery-profile" \
        "--require-movement-evidence" \
        "--require-movement-rate-evidence" \
        "--require-cycling-evidence" \
        "--require-hrv-evidence" \
        "--require-accepted-hrv" \
        "--require-samsung-ibi-packets" \
        "--require-stress-model-evidence" \
        "--require-stress-hrv-evidence" \
        "--require-stress-eda-evidence" \
        "--require-priority-feedback-decay" \
        "--require-priority-feedback-key" \
        "--require-priority-feedback-event" \
        "--require-priority-feedback-competitor-source"; do
        if ! printf '%s\n' "$help_text" | grep -Fq -- "$needle"; then
          fail "$analyzer --help missing $needle"
          missing=1
        fi
      done
    fi
  fi

  if [[ "$missing" -eq 0 ]]; then
    ok "Watch5 war-log analyzer presets cover 16h soak and priority learning"
  fi
}

check_dynamic_context_runtime_audit() {
  local json="$1"
  local label="$2"
  local missing=0
  local key

  if ! json_field_present "$json" "agent_face_dynamic_context_mode"; then
    warn "$label has no Drive-backed Agent dynamic-context audit yet"
    return
  fi

  for key in "${DYNAMIC_CONTEXT_AUDIT_FIELDS[@]}"; do
    if ! json_field_present "$json" "$key"; then
      warn "$label dynamic context missing $key"
      missing=1
    fi
  done

  if [[ "$missing" -eq 0 ]]; then
    ok "$label includes Agent dynamic-context selection audit"
  fi
}

check_root_priority_runtime_audit() {
  local json="$1"
  local label="$2"
  local missing=0
  local key

  if ! json_field_present "$json" "agent_face_priority_base"; then
    return
  fi

  for key in "${ROOT_PRIORITY_RUNTIME_AUDIT_FIELDS[@]}"; do
    if ! json_field_present "$json" "$key"; then
      warn "$label root priority audit missing $key"
      missing=1
    fi
  done

  if [[ "$missing" -eq 0 ]]; then
    ok "$label includes Agent Face root-priority decision audit"
  fi
}

check_priority_feedback_runtime_audit() {
  local json="$1"
  local label="$2"
  local missing=0
  local validation

  if ! json_field_present "$json" "agent_face_feedback_key" &&
     ! json_field_present "$json" "agent_face_dynamic_context_feedback_key" &&
     ! json_field_present "$json" "agent_face_priority_base" &&
     ! json_field_present "$json" "agent_face_dynamic_context_mode" &&
     ! json_bool_true "$json" "agent_face_drive_backed"; then
    return
  fi

  for key in \
    "agent_face_decision_signature" \
    "agent_face_decision_signature_version" \
    "agent_face_priority_feedback_schema_version" \
    "agent_face_priority_feedback_events"; do
    if ! json_field_present "$json" "$key"; then
      runtime_artifact_fail_or_warn "$label priority feedback audit missing $key"
      missing=1
    fi
  done

  if [[ "$missing" -eq 0 ]]; then
    validation="$(validate_priority_feedback_runtime_payload "$json" 2>&1)"
    if [[ -n "$validation" ]]; then
      while IFS= read -r issue; do
        [[ -n "$issue" ]] || continue
        runtime_artifact_fail_or_warn "$label priority feedback audit invalid: $issue"
      done <<< "$validation"
      missing=1
    fi
  fi

  if [[ "$missing" -eq 0 ]]; then
    ok "$label includes Agent Face priority feedback event audit"
  fi
}

validate_priority_feedback_runtime_payload() {
  local json="$1"
  if ! command -v python3 >/dev/null 2>&1; then
    printf '%s\n' "python3 not found; cannot validate structured priority feedback events"
    return
  fi
  printf '%s' "$json" | python3 -c '
import json
import sys

try:
    data = json.load(sys.stdin)
except Exception as exc:
    print(f"invalid JSON: {exc}")
    raise SystemExit(0)

issues = []

def require_int(event, index, key, *, minimum=None, maximum=None):
    value = event.get(key)
    if isinstance(value, bool) or not isinstance(value, int):
        issues.append(f"event {index} missing integer {key}")
        return
    if minimum is not None and value < minimum:
        issues.append(f"event {index} {key} below {minimum}")
    if maximum is not None and value > maximum:
        issues.append(f"event {index} {key} above {maximum}")

def optional_int(event, index, key, *, minimum=None, maximum=None):
    if key not in event:
        return
    value = event.get(key)
    if isinstance(value, bool) or not isinstance(value, int):
        issues.append(f"event {index} malformed integer {key}")
        return
    if minimum is not None and value < minimum:
        issues.append(f"event {index} {key} below {minimum}")
    if maximum is not None and value > maximum:
        issues.append(f"event {index} {key} above {maximum}")

def optional_number(event, index, key, *, minimum=None):
    if key not in event:
        return
    value = event.get(key)
    if isinstance(value, bool) or not isinstance(value, (int, float)):
        issues.append(f"event {index} malformed numeric {key}")
        return
    if minimum is not None and value < minimum:
        issues.append(f"event {index} {key} below {minimum}")

def optional_bool(event, index, key):
    if key in event and not isinstance(event.get(key), bool):
        issues.append(f"event {index} malformed boolean {key}")

def optional_string(event, index, key):
    if key not in event:
        return
    value = event.get(key)
    if not isinstance(value, str) or not value.strip():
        issues.append(f"event {index} malformed string {key}")

def optional_priority_source(event, index, key):
    if key not in event:
        return
    value = event.get(key)
    if not isinstance(value, str) or not value.strip():
        issues.append(f"event {index} malformed string {key}")
    elif value not in {"local", "safety", "agent"}:
        issues.append(f"event {index} unknown {key} {value}")

if data.get("agent_face_decision_signature_version") != 1:
    issues.append("agent_face_decision_signature_version != 1")

if data.get("agent_face_priority_feedback_schema_version") != 1:
    issues.append("agent_face_priority_feedback_schema_version != 1")

signature = data.get("agent_face_decision_signature")
if not isinstance(signature, str) or not signature.strip():
    issues.append("agent_face_decision_signature is blank")

events = data.get("agent_face_priority_feedback_events")
if not isinstance(events, list) or not events:
    issues.append("agent_face_priority_feedback_events is empty or not an array")
else:
    for index, event in enumerate(events):
        if not isinstance(event, dict):
            issues.append(f"event {index} is not an object")
            continue
        for key in ("target", "feedback_key", "feedback_key_source", "outcome", "reason", "mode"):
            value = event.get(key)
            if not isinstance(value, str) or not value.strip():
                issues.append(f"event {index} missing {key}")
        target = event.get("target")
        feedback_key = event.get("feedback_key")
        feedback_key_source = event.get("feedback_key_source")
        if isinstance(target, str) and target.strip() and target not in {"root", "dynamic_context"}:
            issues.append(f"event {index} unknown target {target}")
        if (
            isinstance(feedback_key_source, str)
            and feedback_key_source.strip()
            and feedback_key_source not in {"companion", "auto_decision_signature"}
        ):
            issues.append(f"event {index} unknown feedback_key_source {feedback_key_source}")
        if not isinstance(event.get("feedback_key_generated"), bool):
            issues.append(f"event {index} missing boolean feedback_key_generated")
        else:
            generated = event.get("feedback_key_generated")
            if feedback_key_source == "auto_decision_signature" and not generated:
                issues.append(f"event {index} feedback_key_generated false for auto_decision_signature")
            if feedback_key_source == "companion" and generated:
                issues.append(f"event {index} feedback_key_generated true for companion")
            if generated and isinstance(target, str) and target in {"root", "dynamic_context"}:
                expected_prefix = f"auto-{target}-"
                if not isinstance(feedback_key, str) or not feedback_key.startswith(expected_prefix):
                    issues.append(f"event {index} generated feedback_key missing {expected_prefix} prefix")
        event_signature = event.get("decision_signature")
        if not isinstance(event_signature, str) or not event_signature.strip():
            issues.append(f"event {index} missing decision_signature")
        elif event_signature != signature:
            issues.append(f"event {index} decision_signature does not match agent_face_decision_signature")
        if event.get("decision_signature_version") != 1:
            issues.append(f"event {index} decision_signature_version != 1")
        for key in ("effective_priority", "base_priority", "min_takeover_priority"):
            require_int(event, index, key, minimum=1, maximum=100)
        for key in ("visible_line_count", "min_visible_lines"):
            require_int(event, index, key, minimum=0)
        require_int(event, index, "priority_fresh_for_ms", minimum=0, maximum=14400000)
        decay = event.get("priority_decay_per_hour")
        if isinstance(decay, bool) or not isinstance(decay, (int, float)):
            issues.append(f"event {index} missing numeric priority_decay_per_hour")
        elif decay < 1:
            issues.append(f"event {index} priority_decay_per_hour below 1")
        for key in ("selected", "candidate"):
            if not isinstance(event.get(key), bool):
                issues.append(f"event {index} missing boolean {key}")
        for key in ("priority_age_ms", "priority_future_skew_ms", "priority_requested_fresh_for_ms"):
            optional_int(event, index, key, minimum=0)
        optional_number(event, index, "priority_requested_decay_per_hour", minimum=0)
        optional_bool(event, index, "priority_timestamp_fault")
        optional_bool(event, index, "competing_protected")
        optional_int(event, index, "priority_margin")
        optional_int(event, index, "competing_priority", minimum=1, maximum=100)
        optional_string(event, index, "priority_reason")
        optional_string(event, index, "competing_mode")
        optional_priority_source(event, index, "competing_priority_source")

print("\n".join(issues))
	'
}

check_runtime_battery_profile() {
  local json="$1"
  local label="$2"
  local missing=0
  local mismatch=0

  for key in \
    "sample_rate_hz" \
    "audio_read_buffer_ms" \
	    "chunk_duration_ms" \
	    "aac_bit_rate_bps" \
	    "battery_profile_name" \
	    "battery_target_runtime_ms" \
	    "battery_target_max_drain_percent_per_hour" \
			    "recording_upload_interval_ms" \
			    "recording_upload_policy" \
			    "recording_upload_strategy" \
			    "recording_upload_trickle_interval_ms" \
			    "recording_upload_backlog_drain_retry_ms" \
			    "recording_upload_normal_max_files_per_window" \
			    "recording_upload_charging_max_files_per_window" \
			    "recording_upload_pressure_max_files_per_window" \
			    "recording_upload_critical_max_files_per_window" \
			    "recording_upload_force_max_files_per_window" \
			    "recording_upload_force_critical_max_files_per_window" \
	    "health_upload_interval_ms" \
    "investigation_upload_interval_ms" \
			    "agent_face_sync_interval_ms" \
			    "agent_face_render_interval_ms" \
			    "main_activity_refresh_ms" \
	    "startup_recording_upload_enabled" \
	    "startup_health_upload_enabled" \
	    "startup_agent_face_sync_enabled" \
	    "startup_battery_telemetry_enabled" \
		    "battery_telemetry_interval_ms" \
	    "mic_health_check_interval_ms" \
	    "mic_heartbeat_interval_ms" \
	    "routine_maintenance_interval_ms" \
	    "status_snapshot_interval_ms" \
	    "audio_progress_log_interval_ms" \
	    "watchdog_healthy_restart_interval_ms" \
	    "watchdog_immediate_restart_delay_ms" \
	    "health_presentation_refresh_min_ms" \
	    "health_presentation_refresh_keepalive_ms" \
	    "heart_rate_complication_refresh_min_ms" \
	    "heart_rate_complication_refresh_keepalive_ms" \
	    "dynamic_face_event_emit_interval_ms" \
	    "complication_event_emit_interval_ms" \
	    "stress_event_emit_interval_ms" \
	    "stress_event_keepalive_interval_ms" \
    "continuous_health_services_measure_enabled" \
    "raw_heart_rate_sensor_fallback_enabled" \
    "raw_heartbeat_hrv_enabled" \
    "samsung_heart_rate_continuous_hrv_enabled" \
    "samsung_eda_continuous_tracking_enabled" \
    "continuous_samsung_health_sensor_tracking_enabled" \
    "samsung_heart_rate_continuous_hrv_emit_interval_ms" \
    "samsung_heart_rate_continuous_diagnostic_interval_ms" \
    "passive_heart_rate_enabled" \
    "passive_user_activity_enabled" \
    "passive_activity_min_update_interval_ms" \
    "rejected_activity_diagnostic_min_interval_ms" \
    "passive_daily_metrics_enabled"; do
    if ! json_field_present "$json" "$key"; then
      runtime_artifact_fail_or_warn "$label missing runtime battery profile field $key"
      missing=1
    fi
  done

  if json_field_present "$json" "sample_rate_hz" &&
     ! json_int_equals "$json" "sample_rate_hz" "16000"; then
    runtime_artifact_fail_or_warn "$label runtime capture profile mismatch sample_rate_hz != 16000"
    mismatch=1
  fi
  if json_field_present "$json" "audio_read_buffer_ms" &&
     ! json_int_equals "$json" "audio_read_buffer_ms" "10000"; then
    runtime_artifact_fail_or_warn "$label runtime capture profile mismatch audio_read_buffer_ms != 10000"
    mismatch=1
  fi
  if json_field_present "$json" "chunk_duration_ms" &&
     ! json_int_equals "$json" "chunk_duration_ms" "1800000"; then
    runtime_artifact_fail_or_warn "$label runtime capture profile mismatch chunk_duration_ms != 1800000"
    mismatch=1
  fi
  if json_field_present "$json" "aac_bit_rate_bps" &&
     ! json_int_equals "$json" "aac_bit_rate_bps" "32000"; then
    runtime_artifact_fail_or_warn "$label runtime capture profile mismatch aac_bit_rate_bps != 32000"
    mismatch=1
  fi
	  if json_field_present "$json" "battery_profile_name" &&
	     ! json_string_equals "$json" "battery_profile_name" "16h_mic_always_on"; then
	    runtime_artifact_fail_or_warn "$label runtime battery profile mismatch battery_profile_name != 16h_mic_always_on"
	    mismatch=1
	  fi
	  if json_field_present "$json" "battery_target_runtime_ms" &&
	     ! json_int_equals "$json" "battery_target_runtime_ms" "57600000"; then
	    runtime_artifact_fail_or_warn "$label runtime battery profile mismatch battery_target_runtime_ms != 57600000"
	    mismatch=1
	  fi
		  if json_field_present "$json" "battery_target_max_drain_percent_per_hour" &&
		     ! json_number_equals "$json" "battery_target_max_drain_percent_per_hour" "5.625"; then
		    runtime_artifact_fail_or_warn "$label runtime battery profile mismatch battery_target_max_drain_percent_per_hour != 5.625"
		    mismatch=1
		  fi
		  if json_field_present "$json" "recording_upload_policy" &&
		     ! json_string_equals "$json" "recording_upload_policy" "drive_first_backlog_drain"; then
		    runtime_artifact_fail_or_warn "$label runtime battery profile mismatch recording_upload_policy != drive_first_backlog_drain"
		    mismatch=1
		  fi
		  if json_field_present "$json" "recording_upload_strategy" &&
		     ! json_string_equals "$json" "recording_upload_strategy" "trickle_budgeted"; then
		    runtime_artifact_fail_or_warn "$label runtime battery profile mismatch recording_upload_strategy != trickle_budgeted"
		    mismatch=1
		  fi
		  for key_expected in \
		    "recording_upload_interval_ms:1800000" \
			    "recording_upload_backlog_drain_retry_ms:60000" \
			    "recording_upload_trickle_interval_ms:1800000" \
			    "recording_upload_normal_max_files_per_window:24" \
			    "recording_upload_charging_max_files_per_window:96" \
			    "recording_upload_pressure_max_files_per_window:1" \
			    "recording_upload_critical_max_files_per_window:0" \
			    "recording_upload_force_max_files_per_window:128" \
			    "recording_upload_force_critical_max_files_per_window:4" \
			    "health_upload_interval_ms:1800000" \
		    "investigation_upload_interval_ms:1800000" \
	    "agent_face_sync_interval_ms:1800000" \
	    "agent_face_render_interval_ms:60000" \
	    "main_activity_refresh_ms:60000" \
	    "battery_telemetry_interval_ms:3600000" \
	    "mic_health_check_interval_ms:15000" \
	    "mic_heartbeat_interval_ms:300000" \
	    "routine_maintenance_interval_ms:300000" \
	    "status_snapshot_interval_ms:900000" \
	    "audio_progress_log_interval_ms:1800000" \
	    "watchdog_healthy_restart_interval_ms:600000" \
	    "watchdog_immediate_restart_delay_ms:15000" \
		    "health_presentation_refresh_min_ms:60000" \
	    "health_presentation_refresh_keepalive_ms:900000" \
		    "heart_rate_complication_refresh_min_ms:60000" \
	    "heart_rate_complication_refresh_keepalive_ms:900000" \
	    "dynamic_face_event_emit_interval_ms:900000" \
	    "complication_event_emit_interval_ms:900000" \
    "samsung_heart_rate_continuous_hrv_emit_interval_ms:300000" \
    "samsung_heart_rate_continuous_diagnostic_interval_ms:300000" \
	    "passive_activity_min_update_interval_ms:900000" \
	    "rejected_activity_diagnostic_min_interval_ms:1800000" \
    "stress_event_emit_interval_ms:300000" \
    "stress_event_keepalive_interval_ms:900000"; do
    local key="${key_expected%%:*}"
    local expected="${key_expected##*:}"
    if json_field_present "$json" "$key" && ! json_int_equals "$json" "$key" "$expected"; then
      runtime_artifact_fail_or_warn "$label runtime battery profile mismatch $key != $expected"
      mismatch=1
    fi
  done
  for key in \
    "continuous_health_services_measure_enabled" \
    "raw_heart_rate_sensor_fallback_enabled" \
	    "raw_heartbeat_hrv_enabled" \
	    "samsung_eda_continuous_tracking_enabled"; do
    if json_field_present "$json" "$key" && ! json_bool_false "$json" "$key"; then
      runtime_artifact_fail_or_warn "$label runtime battery profile mismatch $key != false"
      mismatch=1
    fi
  done
  if json_field_present "$json" "passive_heart_rate_enabled" &&
     ! json_bool_true "$json" "passive_heart_rate_enabled"; then
    runtime_artifact_fail_or_warn "$label runtime battery profile mismatch passive_heart_rate_enabled != true"
    mismatch=1
  fi
  if json_field_present "$json" "samsung_heart_rate_continuous_hrv_enabled" &&
     ! json_bool_true "$json" "samsung_heart_rate_continuous_hrv_enabled"; then
    runtime_artifact_fail_or_warn "$label runtime battery profile mismatch samsung_heart_rate_continuous_hrv_enabled != true"
    mismatch=1
  fi
  if json_field_present "$json" "continuous_samsung_health_sensor_tracking_enabled" &&
     ! json_bool_true "$json" "continuous_samsung_health_sensor_tracking_enabled"; then
    runtime_artifact_fail_or_warn "$label runtime battery profile mismatch continuous_samsung_health_sensor_tracking_enabled != true"
    mismatch=1
  fi
	  for key in \
	    "startup_recording_upload_enabled" \
	    "startup_health_upload_enabled" \
	    "startup_agent_face_sync_enabled" \
	    "startup_battery_telemetry_enabled"; do
	    if json_field_present "$json" "$key" && ! json_bool_true "$json" "$key"; then
	      runtime_artifact_fail_or_warn "$label runtime battery profile mismatch $key != true"
	      mismatch=1
	    fi
	  done
	  for key in "passive_user_activity_enabled" "passive_daily_metrics_enabled"; do
	    if json_field_present "$json" "$key" && ! json_bool_true "$json" "$key"; then
	      runtime_artifact_fail_or_warn "$label runtime battery profile mismatch $key != true"
      mismatch=1
    fi
  done

  if [[ "$missing" -eq 0 && "$mismatch" -eq 0 ]]; then
    ok "$label includes current 16h runtime battery profile"
  fi
}

check_samsung_raw_sensor_probe_runtime() {
  local json="$1"
  local label="$2"
  local validation

  if ! json_field_present "$json" "samsung_raw_sensor_probe_at_ms"; then
    warn "$label has no Samsung raw sensor diagnostic probe yet"
    return
  fi

  if ! command -v python3 >/dev/null 2>&1; then
    warn "python3 not found; cannot validate Samsung raw sensor probe payload"
    return
  fi

  validation="$(printf '%s' "$json" | python3 -c '
import json
import sys

try:
    data = json.load(sys.stdin)
except Exception as exc:
    print(f"invalid JSON: {exc}")
    raise SystemExit(0)

issues = []

def is_nonempty_list(value):
    return isinstance(value, list) and len(value) > 0

at_ms = data.get("samsung_raw_sensor_probe_at_ms")
if isinstance(at_ms, bool) or not isinstance(at_ms, int) or at_ms <= 0:
    issues.append("samsung_raw_sensor_probe_at_ms missing positive integer timestamp")

last = data.get("samsung_raw_sensor_probe_last")
if not isinstance(last, dict):
    issues.append("samsung_raw_sensor_probe_last missing object")

samples = data.get("samsung_raw_sensor_probe_samples")
if not is_nonempty_list(samples):
    issues.append("samsung_raw_sensor_probe_samples missing nonempty array")
    samples = [last] if isinstance(last, dict) else []

value_sensors = data.get("samsung_raw_sensor_probe_value_sensors")
if value_sensors is not None and not isinstance(value_sensors, list):
    issues.append("samsung_raw_sensor_probe_value_sensors malformed")

value_samples = []
for index, sample in enumerate(samples):
    if not isinstance(sample, dict):
        issues.append(f"sample {index} is not an object")
        continue
    if not isinstance(sample.get("sensor_name"), str) or not sample.get("sensor_name").strip():
        issues.append(f"sample {index} missing sensor_name")
    if isinstance(sample.get("sensor_type"), bool) or not isinstance(sample.get("sensor_type"), int):
        issues.append(f"sample {index} missing integer sensor_type")
    if not isinstance(sample.get("registered"), bool):
        issues.append(f"sample {index} missing boolean registered")
    if sample.get("registered") is False and sample.get("sensor_required_permission") == "com.samsung.permission.SSENSOR":
        if sample.get("registration_blocker") != "requires_samsung_signature_ssensor_permission":
            issues.append(f"sample {index} missing SSENSOR registration_blocker")
    has_values = isinstance(sample.get("value_count"), int) and sample.get("value_count") > 0
    if has_values:
        value_samples.append((index, sample))

if not value_samples:
    issues.append("no value-bearing Samsung raw sensor probe sample yet")

for index, sample in value_samples:
    for key in ("values", "value_raw_ints", "value_raw_u32", "value_raw_hex"):
        if not is_nonempty_list(sample.get(key)):
            issues.append(f"sample {index} missing nonempty {key}")
    string_type = str(sample.get("sensor_string_type", "")).lower()
    if "hr_raw" in string_type or "ppg" in string_type:
        if sample.get("value_decoded_kind") != "packed_raw_24bit_counts":
            issues.append(f"sample {index} missing packed_raw_24bit_counts decoded kind")
        packed = sample.get("value_packed_24bit_counts")
        if not is_nonempty_list(packed):
            issues.append(f"sample {index} missing value_packed_24bit_counts")
        nonzero = sample.get("value_packed_24bit_nonzero_count")
        if isinstance(nonzero, bool) or not isinstance(nonzero, int) or nonzero <= 0:
            issues.append(f"sample {index} has no nonzero packed raw counts")

for issue in issues:
    print(issue)
  ' 2>&1)"

  if [[ -n "$validation" ]]; then
    while IFS= read -r issue; do
      [[ -n "$issue" ]] || continue
      runtime_artifact_fail_or_warn "$label Samsung raw sensor probe invalid: $issue"
    done <<< "$validation"
    return
  fi

  ok "$label includes Samsung raw sensor diagnostic probe"
}

check_runtime_permission() {
  local permission="$1"
  local label="$2"
  local severity="$3"
  local result

  result="$(adb -s "$SERIAL" shell "cmd package check-permission $permission ai.etti.clawhark" 2>/dev/null | tr -d '\r' || true)"
  if permission_check_granted "$result" || package_dump_permission_granted "$permission"; then
    ok "$label granted"
    return
  fi

  if [[ "$severity" == "required" ]]; then
    fail "$label not granted ($permission)"
  else
    warn "$label not granted ($permission)"
  fi
}

detect_app_target_sdk() {
  local package_dump="$1"
  local target_sdk

  target_sdk="$(printf '%s' "$package_dump" | sed -nE 's/.*targetSdk=([0-9]+).*/\1/p' | head -1)"
  if [[ -z "$target_sdk" && -f "app/build.gradle.kts" ]]; then
    target_sdk="$(sed -nE 's/.*targetSdk[[:space:]]*=[[:space:]]*([0-9]+).*/\1/p' app/build.gradle.kts | head -1)"
  fi
  printf '%s' "$target_sdk"
}

check_runtime_permissions() {
  local sdk_int="$1"
  local device_label="$2"
  local app_target_sdk="$3"
  local samsung_watch=false
  local platform_body_sensors_required=false
  if ! [[ "$sdk_int" =~ ^[0-9]+$ ]]; then
    warn "unknown watch SDK; cannot verify SDK-specific health permissions"
    sdk_int=0
  fi
  if ! [[ "$app_target_sdk" =~ ^[0-9]+$ ]]; then
    warn "unknown app targetSdk; Samsung API36 permission checks may be incomplete"
    app_target_sdk=0
  else
    ok "app targetSdk: $app_target_sdk"
  fi
  if echo "$device_label" | grep -Eiq 'samsung|galaxy watch'; then
    samsung_watch=true
  fi

  check_runtime_permission "android.permission.RECORD_AUDIO" "RECORD_AUDIO" "required"
  if (( sdk_int >= 33 )); then
    check_runtime_permission "android.permission.POST_NOTIFICATIONS" "POST_NOTIFICATIONS" "optional"
  fi
  if (( sdk_int >= 36 && app_target_sdk >= 36 )); then
    check_runtime_permission "android.permission.health.READ_HEART_RATE" "READ_HEART_RATE" "required"
    check_runtime_permission "android.permission.health.READ_HEALTH_DATA_IN_BACKGROUND" "READ_HEALTH_DATA_IN_BACKGROUND" "optional"
    ok "Health Services targetSdk>=36 path uses READ_HEART_RATE"
  elif (( sdk_int >= 36 && app_target_sdk == 0 )); then
    check_runtime_permission "android.permission.health.READ_HEART_RATE" "READ_HEART_RATE" "optional"
    check_runtime_permission "android.permission.BODY_SENSORS" "BODY_SENSORS" "optional"
    check_runtime_permission "android.permission.health.READ_HEALTH_DATA_IN_BACKGROUND" "READ_HEALTH_DATA_IN_BACKGROUND" "optional"
    check_runtime_permission "android.permission.BODY_SENSORS_BACKGROUND" "BODY_SENSORS_BACKGROUND" "optional"
  else
    platform_body_sensors_required=true
    check_runtime_permission "android.permission.BODY_SENSORS" "BODY_SENSORS" "required"
    if (( sdk_int >= 33 )); then
      check_runtime_permission "android.permission.BODY_SENSORS_BACKGROUND" "BODY_SENSORS_BACKGROUND" "optional"
    fi
    if (( sdk_int >= 36 )); then
      ok "Health Services targetSdk<36 path uses BODY_SENSORS"
    fi
  fi
  check_runtime_permission "android.permission.ACTIVITY_RECOGNITION" "ACTIVITY_RECOGNITION" "optional"
  if $samsung_watch; then
    if (( sdk_int >= 36 && app_target_sdk > 0 && app_target_sdk < 36 )); then
      if ! $platform_body_sensors_required; then
        check_runtime_permission "android.permission.BODY_SENSORS" "Samsung BODY_SENSORS" "required"
      fi
      ok "Samsung Health Sensor targetSdk<36 trackers use BODY_SENSORS"
    elif (( sdk_int >= 36 && app_target_sdk >= 36 )); then
      check_runtime_permission \
        "com.samsung.android.hardware.sensormanager.permission.READ_ADDITIONAL_HEALTH_DATA" \
        "Samsung READ_ADDITIONAL_HEALTH_DATA" \
        "optional"
    elif (( sdk_int >= 36 )); then
      check_runtime_permission "android.permission.BODY_SENSORS" "Samsung BODY_SENSORS" "optional"
      check_runtime_permission \
        "com.samsung.android.hardware.sensormanager.permission.READ_ADDITIONAL_HEALTH_DATA" \
        "Samsung READ_ADDITIONAL_HEALTH_DATA" \
        "optional"
    else
      ok "Samsung Health Sensor trackers use BODY_SENSORS on SDK $sdk_int"
    fi
  fi
}

cd "$REPO_ROOT" || exit 2

echo "ClawHark Watch5 Pro predeploy check"
echo "repo: $REPO_ROOT"

if $RUN_INSTALL && ! $REQUIRE_SAMSUNG_AAR; then
  fail "--install requires a packaged Samsung Health Sensor SDK AAR; remove --allow-missing-samsung-aar for final Watch5 Pro deploy"
fi

need_file "app/build/outputs/apk/debug/app-debug.apk"
need_file "watchface/build/outputs/apk/debug/watchface-debug.apk"
validate_app_apk_identity_and_icons
validate_watchface_apk_identity

if [[ -f "$SAMSUNG_AAR" ]]; then
  ok "Samsung Health Sensor SDK AAR present"
  validate_samsung_sensor_aar "$SAMSUNG_AAR"
  validate_samsung_sdk_packaged_in_apk
else
  if [[ -n "$SAMSUNG_AAR_CANDIDATE" ]]; then
    if [[ -f "$SAMSUNG_AAR_CANDIDATE" ]]; then
      ok "Samsung Health Sensor SDK candidate AAR present: $SAMSUNG_AAR_CANDIDATE"
      validate_samsung_sensor_aar "$SAMSUNG_AAR_CANDIDATE"
      warn "candidate AAR is not packaged yet; run: mkdir -p app/libs && cp \"$SAMSUNG_AAR_CANDIDATE\" $SAMSUNG_AAR && ./gradlew assembleDebug"
    else
      if $REQUIRE_SAMSUNG_AAR; then
        fail "candidate Samsung AAR not found: $SAMSUNG_AAR_CANDIDATE"
      else
        warn "candidate Samsung AAR not found: $SAMSUNG_AAR_CANDIDATE"
      fi
    fi
  fi
  if $REQUIRE_SAMSUNG_AAR; then
    fail "$(samsung_aar_missing_message)"
  else
    warn "$(samsung_aar_missing_message) Samsung IBI/EDA checks will be capability diagnostics only."
  fi
fi

validate_dynamic_context_audit_contract
validate_agent_face_payload_helper_contract
validate_war_log_analyzer_contract
validate_battery_life_policy_contract
validate_samsung_raw_sensor_probe_contract

if ! command -v adb >/dev/null 2>&1; then
  if $REQUIRE_DEVICE; then
    fail "adb not found"
  else
    warn "adb not found; local artifact checks only"
  fi
else
  if [[ -z "$SERIAL" ]]; then
    SERIAL="$(adb devices | awk '/device$/{print $1; exit}')"
  fi

  if [[ -z "$SERIAL" ]]; then
    if $REQUIRE_DEVICE; then
      fail "no ADB device connected"
    else
      warn "no ADB device connected; skipping on-watch checks"
    fi
  else
    ok "ADB device: $SERIAL"
    adb_state="$(adb -s "$SERIAL" get-state 2>/dev/null | tr -d '\r' || true)"
    if [[ "$adb_state" != "device" ]]; then
      if $REQUIRE_DEVICE; then
        fail "ADB device is not online: ${adb_state:-unreachable}"
      else
        warn "ADB device is not online: ${adb_state:-unreachable}; skipping on-watch checks"
      fi
      SERIAL=""
    fi

    if [[ -n "$SERIAL" ]]; then
      manufacturer="$(adb -s "$SERIAL" shell getprop ro.product.manufacturer 2>/dev/null | tr -d '\r')"
      brand="$(adb -s "$SERIAL" shell getprop ro.product.brand 2>/dev/null | tr -d '\r')"
      model="$(adb -s "$SERIAL" shell getprop ro.product.model 2>/dev/null | tr -d '\r')"
	      sdk="$(adb -s "$SERIAL" shell getprop ro.build.version.sdk 2>/dev/null | tr -d '\r')"
	      device_label="$manufacturer $brand $model"
	      samsungish=false
	      watchish=false
	      if echo "$device_label" | grep -Eiq 'samsung|galaxy watch'; then
	        samsungish=true
	      fi
	      if echo "$device_label" | grep -Eiq 'galaxy watch|watch[0-9 ]|SM-R[0-9]'; then
	        watchish=true
	      fi
	      if $samsungish && $watchish; then
	        ok "Samsung watch detected: $device_label (SDK $sdk)"
	      else
	        if $RUN_INSTALL; then
	          fail "connected device is not a Samsung watch for final Watch5 Pro install: $device_label (SDK $sdk)"
	        else
	          warn "Connected watch does not look Samsung: $device_label (SDK $sdk)"
	        fi
	      fi

      if $RUN_INSTALL; then
        install_stage_ok=false
        preinstall_packages="$(adb -s "$SERIAL" shell pm list packages 2>/dev/null | tr -d '\r')"
        if package_list_has "$preinstall_packages" "$LEGACY_RECORDER_PACKAGE"; then
          fail "stale $LEGACY_RECORDER_PACKAGE package installed before deploy; back up and uninstall it before final Watch5 Pro install"
        fi
        if [[ "$failures" -gt 0 ]]; then
          fail "install skipped because pre-install verification has $failures failure(s)"
        else
          install_stage_ok=true
          if adb -s "$SERIAL" install -r app/build/outputs/apk/debug/app-debug.apk; then
            ok "app install succeeded"
          else
            fail "app install failed"
            install_stage_ok=false
          fi
          if $install_stage_ok; then
            if adb -s "$SERIAL" install -r watchface/build/outputs/apk/debug/watchface-debug.apk; then
              ok "watchface install succeeded"
            else
              fail "watchface install failed"
              install_stage_ok=false
            fi
          else
            fail "watchface install skipped because app install failed"
          fi
          if $install_stage_ok; then
            adb -s "$SERIAL" shell pm grant ai.etti.clawhark android.permission.RECORD_AUDIO >/dev/null 2>&1 || true
            adb -s "$SERIAL" shell pm grant ai.etti.clawhark android.permission.POST_NOTIFICATIONS >/dev/null 2>&1 || true
            adb -s "$SERIAL" shell pm grant ai.etti.clawhark android.permission.BODY_SENSORS >/dev/null 2>&1 || true
            adb -s "$SERIAL" shell pm grant ai.etti.clawhark android.permission.BODY_SENSORS_BACKGROUND >/dev/null 2>&1 || true
            adb -s "$SERIAL" shell pm grant ai.etti.clawhark android.permission.ACTIVITY_RECOGNITION >/dev/null 2>&1 || true
            adb -s "$SERIAL" shell pm grant ai.etti.clawhark android.permission.health.READ_HEART_RATE >/dev/null 2>&1 || true
            adb -s "$SERIAL" shell pm grant ai.etti.clawhark android.permission.health.READ_HEALTH_DATA_IN_BACKGROUND >/dev/null 2>&1 || true
            adb -s "$SERIAL" shell pm grant ai.etti.clawhark com.samsung.android.hardware.sensormanager.permission.READ_ADDITIONAL_HEALTH_DATA >/dev/null 2>&1 || true
            ok "requested runtime permission grants"
            adb -s "$SERIAL" shell am broadcast -a com.google.android.wearable.app.DEBUG_SURFACE --es operation set-watchface --es watchFaceId ai.etti.clawhark.face >/dev/null 2>&1 &&
              ok "requested ClawHark WFF face selection" ||
              warn "could not request ClawHark WFF face selection with Wear DEBUG_SURFACE; select ClawHark manually"
            kick_clawhark_runtime
          else
            fail "post-install actions skipped because APK install stage failed"
          fi
        fi
      fi

      packages="$(adb -s "$SERIAL" shell pm list packages 2>/dev/null | tr -d '\r')"
      app_installed=false
      watchface_installed=false
      if package_list_has "$packages" "ai.etti.clawhark"; then
        ok "ai.etti.clawhark installed"
        app_installed=true
      else
        fail "ai.etti.clawhark not installed"
      fi
      if package_list_has "$packages" "ai.etti.clawhark.face"; then
        ok "ai.etti.clawhark.face installed"
        watchface_installed=true
      else
        fail "ai.etti.clawhark.face not installed"
      fi
      package_list_has "$packages" "$LEGACY_RECORDER_PACKAGE" && fail "stale $LEGACY_RECORDER_PACKAGE package still installed" || ok "no stale recorder package"
      if $watchface_installed; then
        wallpaper_dump="$(adb -s "$SERIAL" shell dumpsys wallpaper 2>/dev/null | tr -d '\r' || true)"
        check_selected_watchface "$wallpaper_dump"
      fi
      if $app_installed; then
        package_dump="$(adb -s "$SERIAL" shell dumpsys package ai.etti.clawhark 2>/dev/null | tr -d '\r')"
        target_sdk="$(detect_app_target_sdk "$package_dump")"
        check_runtime_permissions "$sdk" "$device_label" "$target_sdk"
      fi

      if $RUN_INSTALL && [[ "${install_stage_ok:-false}" == "true" ]] && $app_installed; then
        wait_for_runtime_ready "$WATCH5_RUNTIME_READY_TIMEOUT_SECONDS"
        wait_for_samsung_heart_rate_stream "$WATCH5_HRV_STREAM_TIMEOUT_SECONDS"
      fi

      status_json="$(read_status_json)"
      if [[ -n "$status_json" ]]; then
        json_bool_true "$status_json" "recorder_enabled" && ok "recorder setting enabled" || warn "recorder_enabled is not true in bridge"
        json_bool_true "$status_json" "recording" && ok "bridge recording=true" || warn "bridge recording is not true"
        json_bool_true "$status_json" "audio_record_active" && ok "audio_record_active=true" || warn "audio_record_active is not true"
        json_bool_true "$status_json" "mic_hardware_active" && ok "mic_hardware_active=true" || warn "mic_hardware_active is not true"
        json_bool_false "$status_json" "mic_silenced_by_system" && ok "mic not silenced by system" || warn "mic_silenced_by_system is not false"
        json_bool_true "$status_json" "watchface_package_installed" && ok "bridge sees WFF package" || warn "bridge does not report watchface_package_installed=true"
        json_bool_true "$status_json" "watchface_version_aligned" && ok "app/watchface version aligned" || warn "watchface_version_aligned is not true"
        if json_bool_true "$status_json" "recording" || json_bool_true "$status_json" "mic_hardware_active"; then
          bridge_claims_healthy_mic=true
        fi
        check_dynamic_context_runtime_audit "$status_json" "bridge status"
        check_root_priority_runtime_audit "$status_json" "bridge status"
        check_priority_feedback_runtime_audit "$status_json" "bridge status"
        check_runtime_battery_profile "$status_json" "bridge status"
      else
        runtime_artifact_fail_or_warn "could not read files/status/clawhark_status.json"
      fi

      health_json="$(read_health_json)"
      if [[ -n "$health_json" ]]; then
        json_field_present "$health_json" "watch_model" && ok "health latest includes watch identity" || warn "health latest missing watch identity"
        json_field_present "$health_json" "heart_rate_presentation_visible_text" && ok "health latest includes visible HR presentation" || warn "health latest missing HR presentation"
        json_field_present "$health_json" "samsung_health_sensor_sdk_available" && ok "Samsung SDK availability is audited" || warn "Samsung SDK availability not audited yet"
        json_field_present "$health_json" "samsung_heart_rate_ibi_supported" && ok "Samsung IBI support flag is audited" || warn "Samsung IBI support flag not audited yet"
	        json_field_present "$health_json" "samsung_health_sensor_started_tracker_types" && ok "Samsung started tracker list is audited" || warn "Samsung started tracker list not audited yet"
	        json_field_present "$health_json" "samsung_health_sensor_tracker_start_errors" && ok "Samsung tracker start errors are audited" || warn "Samsung tracker start errors not audited yet"
	        json_field_present "$health_json" "samsung_health_sensor_sdk_tracker_types" &&
	          ok "Samsung SDK tracker type contract is audited" ||
	          warn "Samsung SDK tracker type contract not audited yet"
	        json_field_present "$health_json" "samsung_health_sensor_sdk_value_keys" &&
	          ok "Samsung SDK value-key contract is audited" ||
	          warn "Samsung SDK value-key contract not audited yet"
	        json_field_present "$health_json" "samsung_heart_rate_continuous_value_keys" &&
	          ok "Samsung HEART_RATE_CONTINUOUS value-key contract is audited" ||
	          warn "Samsung HEART_RATE_CONTINUOUS value-key contract not audited yet"
	        if json_field_present "$health_json" "samsung_health_sensor_sdk_available"; then
	          json_field_present "$health_json" "app_target_sdk_int" &&
	            ok "Samsung health latest includes app target SDK" ||
            warn "Samsung health latest missing app_target_sdk_int"
          json_field_present "$health_json" "samsung_health_sensor_core_permissions" &&
            ok "Samsung core permission branch is audited" ||
            warn "Samsung core permission branch not audited yet"
          json_field_present "$health_json" "samsung_health_sensor_advanced_permissions" &&
            ok "Samsung advanced permission branch is audited" ||
            warn "Samsung advanced permission branch not audited yet"
          json_field_present "$health_json" "samsung_health_sensor_missing_core_permissions" &&
            ok "Samsung missing core permissions are audited" ||
            warn "Samsung missing core permissions not audited yet"
	          json_field_present "$health_json" "samsung_health_sensor_missing_advanced_permissions" &&
	            ok "Samsung missing advanced permissions are audited" ||
	            warn "Samsung missing advanced permissions not audited yet"
	          json_has "$health_json" "HeartRateSet.IBI_LIST" &&
	            ok "Samsung SDK value-key audit includes IBI_LIST" ||
	            warn "Samsung SDK value-key audit missing HeartRateSet.IBI_LIST"
	          json_has "$health_json" "HeartRateSet.HEART_RATE_STATUS" &&
	            ok "Samsung SDK value-key audit includes HEART_RATE_STATUS" ||
	            warn "Samsung SDK value-key audit missing HeartRateSet.HEART_RATE_STATUS"
	        fi
        check_samsung_continuous_tracker_runtime \
          "$health_json" \
          "samsung_heart_rate_ibi_supported" \
          "samsung_heart_rate_tracker_started" \
          "HEART_RATE_CONTINUOUS"
        check_samsung_heart_rate_continuous_stream_runtime "$health_json" "health latest"
        check_samsung_continuous_tracker_runtime \
          "$health_json" \
          "samsung_eda_continuous_supported" \
          "samsung_eda_tracker_started" \
          "EDA_CONTINUOUS"
        if json_bool_false "$health_json" "samsung_health_platform_connected"; then
          json_field_present "$health_json" "samsung_health_connection_error_name" &&
            ok "Samsung Health Platform connection failure name is audited" ||
            warn "Samsung Health Platform is disconnected but samsung_health_connection_error_name is missing"
          json_field_present "$health_json" "samsung_health_connection_resolution_available" &&
            ok "Samsung Health Platform resolution availability is audited" ||
            warn "Samsung Health Platform is disconnected but samsung_health_connection_resolution_available is missing"
        fi
        check_samsung_raw_sensor_probe_runtime "$health_json" "health latest"
        if [[ "$WATCH5_REQUIRE_STRESS_RUNTIME" == "true" ]]; then
          check_stress_estimation_runtime "$health_json" "health latest"
        fi
        check_dynamic_context_runtime_audit "$health_json" "health latest"
        check_root_priority_runtime_audit "$health_json" "health latest"
        check_priority_feedback_runtime_audit "$health_json" "health latest"
      else
        runtime_artifact_fail_or_warn "could not read files/status/health_latest.json"
      fi

      if [[ "$WATCH5_REQUIRE_DRIVE_BACKGROUND" == "true" || -n "$EXPECTED_AGENT_FACE_BACKGROUND_IMAGE" ]]; then
        check_agent_face_drive_background_runtime
      fi

      audio_dump="$(adb -s "$SERIAL" shell dumpsys audio 2>/dev/null | tr -d '\r')"
      audio_context="$(clawhark_audio_context "$audio_dump")"
      if [[ -n "$audio_context" ]]; then
        ok "dumpsys audio contains exact ClawHark recording client"
        if printf '%s\n' "$audio_context" | grep -Eq 'source client=MIC|source=MIC'; then
          ok "dumpsys audio exact ClawHark MIC source confirmed"
        else
          mic_fail_or_warn "ClawHark audio client found but MIC source was not confirmed"
        fi
        if printf '%s\n' "$audio_context" | grep -q 'silenced:false'; then
          ok "ClawHark MIC session unsilenced"
        else
          mic_fail_or_warn "ClawHark MIC session found but silenced:false was not confirmed"
        fi
      else
        mic_fail_or_warn "dumpsys audio does not show exact ClawHark MIC client"
      fi

      if adb -s "$SERIAL" exec-out screencap -p > "$SCREENSHOT_PATH" 2>/dev/null; then
        if [[ -s "$SCREENSHOT_PATH" ]]; then
          if screenshot_png_signature_valid "$SCREENSHOT_PATH"; then
            ok "screenshot saved to $SCREENSHOT_PATH"
          else
            runtime_artifact_fail_or_warn "screenshot capture did not produce a PNG image"
          fi
        else
          runtime_artifact_fail_or_warn "screenshot capture produced no image bytes"
        fi
      else
        runtime_artifact_fail_or_warn "screenshot capture failed"
      fi
    fi
  fi
fi

echo "summary: $failures failure(s), $warnings warning(s)"
if [[ "$failures" -gt 0 ]]; then
  exit 1
fi
exit 0
