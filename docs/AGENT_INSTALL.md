# Agent Install Guide

This guide is for agents installing or repairing ClawHark on a Wear OS watch.

## Rules

- Real package: `ai.etti.clawhark`
- Never leave `com.example.legacyrecorder` installed.
- Always run tests before installing.
- Always verify on-watch state after installing.
- Back up before signature/package/storage changes.
- Do not print secrets or embedded OAuth refresh tokens.

## Build Gate

```bash
cd "${CLAW_HARK_REPO:-.}"
./gradlew testDebugUnitTest assembleDebug --console=plain
```

APK:

```text
app/build/outputs/apk/debug/app-debug.apk
```

## Install Agent Skill

Install the repo skill before operating the watch app so the agent has the current package, bridge, recovery, and verification contract.

```bash
cd "${CLAW_HARK_REPO:-.}"
AGENT_SKILLS_DIR="${AGENT_SKILLS_DIR:-$HOME/.codex/skills}"
mkdir -p "$AGENT_SKILLS_DIR"
cp -R skills/clawhark-watch "$AGENT_SKILLS_DIR/clawhark-watch"
test -f "$AGENT_SKILLS_DIR/clawhark-watch/SKILL.md"
```

If the agent runtime uses a different skills directory, set `AGENT_SKILLS_DIR` explicitly before running the commands.

## Connect ADB

Discover:

```bash
adb devices -l
adb mdns services
```

Pair if needed:

```bash
adb pair <watch-ip>:<pairing-port>
adb connect <watch-ip>:<debug-port>
```

Pick serial:

```bash
SERIAL="$(adb devices | awk '/device$/{print $1; exit}')"
```

## Preflight

```bash
adb -s "$SERIAL" shell pm list packages | grep -E 'ai\.etti\.clawhark|com\.example\.legacyrecorder' || true
adb -s "$SERIAL" shell dumpsys package ai.etti.clawhark | grep -E 'versionCode|versionName|lastUpdateTime|RecordingComplicationService' || true
adb -s "$SERIAL" shell "run-as ai.etti.clawhark cat files/status/clawhark_status.json" || true
```

For Watch5 Pro deployment readiness, run the repo verifier after the Gradle build. It fails if the Samsung SDK AAR required for IBI/RMSSD is missing or is not the Sensor SDK archive expected by ClawHark, can install both APKs when requested, requests `ai.etti.clawhark.face` through Wear `DEBUG_SURFACE`, and collects the bridge, health latest, audio-session evidence, package state, selected WFF state from `dumpsys wallpaper`, and screenshot into one pass. Samsung may expose the selected WFF through `com.samsung.wear.watchface.runtime/...DeclarativeWatchFaceRuntime*`; accept that only when the ClawHark WFF package is installed/aligned and screenshot capture succeeds. In strict device mode, an installed app must expose readable `clawhark_status.json` and `health_latest.json`, the selected face must not point at a different non-WFF package, and screenshot capture must produce valid PNG image bytes.
On a connected watch it also checks runtime grants with `cmd package check-permission`: missing `RECORD_AUDIO` or the target-SDK-specific core HR permission is a failure; missing notifications, passive/background health, or activity recognition is a warning. Health Services and Samsung checks are target-SDK aware: targetSdk 35 and lower must have `BODY_SENSORS` for core HR and Samsung Health Sensor HR/IBI/EDA on API 36 watches, while targetSdk 36+ uses `READ_HEART_RATE` for core HR and warns on missing Samsung `READ_ADDITIONAL_HEALTH_DATA` for advanced trackers.
When the bridge reports `recording=true` or `mic_hardware_active=true`, the verifier fails unless `dumpsys audio` proves the exact recorder package (`pack:ai.etti.clawhark`), MIC source, and `silenced:false`; the WFF face package is not microphone proof.
Final Watch5 Pro install is strict: do not combine `--install` with `--allow-missing-samsung-aar`. The permissive flag is only for local portable Health Services preflight, and the verifier skips install side effects when that degraded mode is requested. The install path also rejects non-Samsung-watch device identity and checks for the stale `com.example.legacyrecorder` package before installing anything; fix the selected serial or back up and uninstall that legacy package first if either blocker is present. Runtime grants, face selection, and app launch are attempted only after both APK installs succeed.

```bash
skills/clawhark-watch/scripts/watch5_pro_predeploy.sh --require-device
skills/clawhark-watch/scripts/watch5_pro_predeploy.sh --serial "$SERIAL" --install
```

If Samsung Health Platform is absent or too old, `files/status/health_latest.json` must show structured connection diagnostics: `samsung_health_connection_error_code`, `samsung_health_connection_error_name` (`health_platform_package_not_installed` or `health_platform_old_version` for the documented `HealthTrackerException` codes), and `samsung_health_connection_resolution_available`. Do not treat a Samsung watch as L4-ready when `samsung_health_platform_connected=false` without these fields.
Samsung permission diagnostics must also be present once the SDK probe has run: `app_target_sdk_int`, `samsung_health_sensor_core_permissions`, `samsung_health_sensor_advanced_permissions`, `samsung_health_sensor_missing_core_permissions`, and `samsung_health_sensor_missing_advanced_permissions`. These fields tell whether Watch5 Pro / Watch8 is using the targetSdk<=35 `BODY_SENSORS` route or the targetSdk 36+ `READ_HEART_RATE` / Samsung additional-data route.
For debug Watch5 Pro installs, also enable Samsung Health Platform developer mode on the watch if this APK/signature has not been registered through Samsung's SDK approval path. Without that operator-only developer-mode step, Samsung Health Platform may return `SDK_POLICY_ERROR`; that is a setup/policy failure, not proof that ClawHark's Samsung tracker bridge or AAR wiring is wrong.
Strict Watch5 installs must also prove the Samsung `HEART_RATE_CONTINUOUS` HRV path at runtime. `watch5_pro_predeploy.sh --install` fails when the watch only reports IBI support or diagnostics-only policy copy; it needs the tracker started plus HR/status/IBI stream fields before HRV is considered ready. Runtime Samsung HR/HRV stalls are logged as `health_runtime_recovery` JSONL and trigger bounded tracker refresh attempts, so field bundles can show whether the tracker stayed healthy after install.

## Back Up

Use this before package/signature changes or risky recorder/storage edits:

```bash
STAMP="$(date +%F-%H%M%S)"
BACKUP="${CLAW_HARK_BACKUP_DIR:-$HOME/clawhark-watch-backup}/$STAMP"
mkdir -p "$BACKUP/apks"

for pkg in ai.etti.clawhark ai.etti.clawhark.face com.example.legacyrecorder; do
  adb -s "$SERIAL" exec-out run-as "$pkg" tar -C files -cf - . > "$BACKUP/$pkg.files.tar" 2>/dev/null || true
  APK="$(adb -s "$SERIAL" shell pm path "$pkg" 2>/dev/null | head -1 | sed 's/package://;s/\r//')"
  [ -n "$APK" ] && adb -s "$SERIAL" pull "$APK" "$BACKUP/apks/$pkg.apk" >/dev/null || true
done
```

## Normal Install

```bash
adb -s "$SERIAL" install -r app/build/outputs/apk/debug/app-debug.apk
adb -s "$SERIAL" install -r watchface/build/outputs/apk/debug/watchface-debug.apk
adb -s "$SERIAL" shell pm grant ai.etti.clawhark android.permission.RECORD_AUDIO || true
adb -s "$SERIAL" shell pm grant ai.etti.clawhark android.permission.POST_NOTIFICATIONS || true
adb -s "$SERIAL" shell pm grant ai.etti.clawhark android.permission.BODY_SENSORS || true
adb -s "$SERIAL" shell pm grant ai.etti.clawhark android.permission.BODY_SENSORS_BACKGROUND || true
adb -s "$SERIAL" shell pm grant ai.etti.clawhark android.permission.ACTIVITY_RECOGNITION || true
adb -s "$SERIAL" shell pm grant ai.etti.clawhark android.permission.health.READ_HEART_RATE || true
adb -s "$SERIAL" shell pm grant ai.etti.clawhark android.permission.health.READ_HEALTH_DATA_IN_BACKGROUND || true
adb -s "$SERIAL" shell pm grant ai.etti.clawhark com.samsung.android.hardware.sensormanager.permission.READ_ADDITIONAL_HEALTH_DATA || true
adb -s "$SERIAL" shell am start -n ai.etti.clawhark/.MainActivity
```

## Signature Mismatch Recovery

If install fails with `INSTALL_FAILED_UPDATE_INCOMPATIBLE`:

1. Confirm backup exists.
2. Stop both possible packages.
3. Uninstall the old real package.
4. Install the new APK.
5. Grant permissions.
6. Launch and verify.
7. Remove stale duplicate package.

```bash
adb -s "$SERIAL" shell am force-stop ai.etti.clawhark || true
adb -s "$SERIAL" shell am force-stop ai.etti.clawhark.face || true
adb -s "$SERIAL" shell am force-stop com.example.legacyrecorder || true

adb -s "$SERIAL" uninstall ai.etti.clawhark
adb -s "$SERIAL" install app/build/outputs/apk/debug/app-debug.apk
adb -s "$SERIAL" install -r watchface/build/outputs/apk/debug/watchface-debug.apk

adb -s "$SERIAL" shell pm grant ai.etti.clawhark android.permission.RECORD_AUDIO || true
adb -s "$SERIAL" shell pm grant ai.etti.clawhark android.permission.POST_NOTIFICATIONS || true
adb -s "$SERIAL" shell pm grant ai.etti.clawhark android.permission.BODY_SENSORS || true
adb -s "$SERIAL" shell pm grant ai.etti.clawhark android.permission.BODY_SENSORS_BACKGROUND || true
adb -s "$SERIAL" shell pm grant ai.etti.clawhark android.permission.ACTIVITY_RECOGNITION || true
adb -s "$SERIAL" shell pm grant ai.etti.clawhark android.permission.health.READ_HEART_RATE || true
adb -s "$SERIAL" shell pm grant ai.etti.clawhark android.permission.health.READ_HEALTH_DATA_IN_BACKGROUND || true
adb -s "$SERIAL" shell pm grant ai.etti.clawhark com.samsung.android.hardware.sensormanager.permission.READ_ADDITIONAL_HEALTH_DATA || true
adb -s "$SERIAL" shell am start -n ai.etti.clawhark/.MainActivity

adb -s "$SERIAL" uninstall com.example.legacyrecorder || true
```

## Post-Install Verification

```bash
adb -s "$SERIAL" shell pm list packages | grep -E 'ai\.etti\.clawhark|com\.example\.legacyrecorder'
adb -s "$SERIAL" shell dumpsys package ai.etti.clawhark | grep -E 'versionCode|versionName|RecordingComplicationService'
adb -s "$SERIAL" shell dumpsys package ai.etti.clawhark.face | grep -E 'versionCode|versionName'
adb -s "$SERIAL" shell dumpsys activity activities | grep -E 'topResumedActivity|ai\.etti\.clawhark' | head -30
adb -s "$SERIAL" shell "run-as ai.etti.clawhark cat files/status/clawhark_status.json"
adb -s "$SERIAL" shell "run-as ai.etti.clawhark tail -n 120 files/logs/clawhark.log"
```

Visual verification:

```bash
adb -s "$SERIAL" exec-out screencap -p > /tmp/clawhark-ui.png
```

Functional verification:

- app launches
- recording starts
- bridge exists
- `TEST DRIVE` writes `drive-test-ok`
- `UPLOAD NOW` writes `manual-force-upload` or rotates/uploads current chunk
- `Disable recorder` / `Enable recorder` is visible below the Drive controls and persists the user override
- `Agent face` opens and can render `files/status/agent_face.json`
- `ClawHark` WFF package `ai.etti.clawhark.face` installs and selects on Pixel Watch 3
- selected WFF center shows current Drive-backed Agent provider content with 3-4 visible lines, not static `ClawHark live` / tap fallback text
- `ClawHark Agent Face` remains registered as the app-rendered debug/non-WFF renderer
- no stale recorder package remains
- complication provider is registered
- hardware microphone is active when recording is enabled: bridge `recording=true`, `mic_hardware_active=true`, `audio_record_active=true`, `audio_record_recording_state` is `AudioRecord.RECORDSTATE_RECORDING`, and `dumpsys audio` shows `pack:ai.etti.clawhark`, `source client=MIC`, and `silenced:false`; if `recorder_service_recording=true` or `audio_record_active=true` while `mic_hardware_active=false`, the app should rebuild the stale mic session instead of claiming REC
- bridge `mic_session_present` / `mic_session_active` / `mic_session_observable` are `AudioManager.activeRecordingConfigurations` diagnostics; use them with `dumpsys audio` when the hardware mic indicator is absent
- bridge health state is split correctly: `health_status` reflects local tracker state from `health_latest.json`, while `health_upload_status` reflects Drive delivery/backlog state

Agent face renderer smoke test only. This local write bypasses Drive and does not create the Drive-sync marker required for the normal watchface center; the accepted watchface path is Agent-populated `ClawHark/agent_face.json` synced into `files/status/agent_face.json`.

```bash
adb -s "$SERIAL" shell "run-as ai.etti.clawhark mkdir -p files/status"
adb -s "$SERIAL" shell "run-as ai.etti.clawhark sh -c 'cat > files/status/agent_face.json'" <<'JSON'
{"headline":"Slow down","message":"Say the standard first.","mode":"mindful","priority":"high","theme":"blueprint","background_color":"#020A12","accent_color":"#9FD6FF","background_image":"agent_face_background.png","watchface_lines":["Slow down","Say the standard first","Open with one line","Keep the ask explicit"],"items":[{"kind":"reminder","text":"One clear next step"}]}
JSON
adb -s "$SERIAL" shell am start -n ai.etti.clawhark/.AgentFaceActivity
```

Watch face registration check:

```bash
adb -s "$SERIAL" install -r watchface/build/outputs/apk/debug/watchface-debug.apk
adb -s "$SERIAL" shell am broadcast -a com.google.android.wearable.app.DEBUG_SURFACE --es operation set-watchface --es watchFaceId ai.etti.clawhark.face
adb -s "$SERIAL" shell dumpsys package ai.etti.clawhark | grep -E 'AgentWatchFaceService|BIND_WALLPAPER|WallpaperService'
adb -s "$SERIAL" shell dumpsys audio | sed -n '/## RecordActivityMonitor/,/### Recording Activity/p'
```

## Rollback

If the new build fails and backup APK exists:

```bash
adb -s "$SERIAL" uninstall ai.etti.clawhark || true
adb -s "$SERIAL" install "${CLAW_HARK_BACKUP_DIR:-$HOME/clawhark-watch-backup}/<stamp>/apks/ai.etti.clawhark.apk"
```

Restore data only when necessary and only after understanding overwrite risk.
