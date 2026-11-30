# ClawHark - Definitive Reference

> Last updated: 2026-11-12
> Package: `ai.etti.clawhark` | Watch version: 1.4.0 (versionCode 28) | Phone companion versionCode: 1000028
> Play Store package: `ai.etti.clawhark`

## What ClawHark Is

ClawHark turns a Wear OS watch into a private AI wearable. It records continuously, preserves delivered microphone buffers, uploads to the user's own Google Drive, and exposes watch/health/status evidence for downstream assistant workflows.

The current app is not the older simple VAD recorder. Keep the present power: foreground recording, 30-minute AAC/M4A chunks with WAV fallback, Drive sync, Agent Face, WFF watchface, complication/status bridge, health/HR/HRV/stress/movement/battery diagnostics, investigation logs, and Watch5 Pro verification tooling.

Positioning line: "Like Omi, Limitless, or Bee, but open source and running on hardware you already own."

## Architecture

Core watch package: `app/src/main/java/ai/etti/clawhark/`

- `RecordingService.kt` - foreground mic service, chunking, local status, upload scheduling, health integration hooks
- `DriveUploader.kt` - Google Drive REST upload/download, folder/account diagnostics, Agent Face sync
- `AuthManager.kt` - device-code OAuth and encrypted token storage
- `MainActivity.kt` - Wear UI for status, Drive linking, upload/test controls, recorder enablement
- `AgentFaceActivity.kt`, `AgentFacePayload.kt`, `AgentFaceStore.kt` - Agent/Drive context surface
- `RecordingComplicationService.kt` and watchface modules - app-backed status and dynamic center content
- `HealthMetrics*`, `WatchFace*`, and analyzer scripts - HR/HRV/stress/movement/battery evidence model

Phone companion: `mobile/src/main/java/ai/etti/clawhark/companion/` (Jetpack Compose, same applicationId as the watch app)

- `:link` - pure-Kotlin wire protocol (`WatchRequest`, `WatchReply`, `WatchSnapshot`) shared by watch and phone
- `PhoneLinkService.kt` / `PhoneLinkHandler.kt` (watch) - answers phone requests over the Wear Data Layer; request-driven only, never polls
- `data/DriveAuth.kt`, `data/WatchClient.kt` (phone) - device-code OAuth with the watch's client, token hand-off to the watch
- `agent/AgentPrompt.kt` (phone) - the prompt users paste into their agent; it points at `docs/AGENT_SETUP.md`
- `recorder/` (phone) - emergency phone recorder for when the watch is unavailable: foreground mic service, crash-safe ADTS `.aac` chunks named `chunk_<ts>_phone.aac`, uploaded to the same `ClawHark/` root. It does not and cannot record phone calls; it marks the gap and resumes.
- Recording relay: with the phone nearby, the watch hands finished recordings to it over the Data Layer instead of uploading itself (`PhoneRelay.kt`, `RelayAacEncoder.kt` on the watch; `relay/` on the phone; wire format in `link/RelayLink.kt`). The watch compresses first with the lean encoder (raw is 58 MB per chunk and Bluetooth carries about 125 KB/s), sends in resumable 1 MB segments, and deletes its copy only when the phone reports that exact file (name, size, SHA-256) verified in Drive. No phone in range, or a phone without Drive: the watch's own upload path runs unchanged.
- Recording-only controls: `RecorderSettings` has `health_monitoring_enabled`, `diagnostics_upload_enabled` (health/status JSONL and investigation logs to Drive) and `phone_relay_enabled`, all settable from the phone. With health sensing off the heart rate and stress complications return `NoDataComplicationData`, so the face shows nothing there.
- Watch face delivery: `face/FaceWatchService.kt` (phone, connected-device foreground service, debug builds only; Play builds use the 15-minute `FaceWatchWorker`) checks Drive for a new `agent_face.json` every minute and sends the watch `RefreshAgentFace`; the watch still validates through its normal Drive sync. The WFF face is time / text block / one bottom line (heart rate, battery, stress); several tests and the predeploy verifier pin those coordinates.
- The phone is optional. Never make the watch depend on it, and never add a backend, analytics, or crash SDK to either app.

Audio path:

1. `AudioRecord` drains 16 kHz mono PCM continuously.
2. Voice activity is measured for diagnostics only; delivered buffers are retained.
3. 30-minute durable WAV snapshots are encoded to 32 kbps AAC/M4A off the capture loop.
4. AAC failures keep raw 16 kHz mono WAV fallback files.
5. Routine recording uploads are batched for the 16-hour battery profile; manual upload forces rotation/upload.

Drive path:

- Watch OAuth client config lives in ignored `app/src/main/assets/oauth_config.json`.
- Watch refresh/access tokens live only in encrypted preferences.
- The app uses `drive.file` and the Drive folder `ClawHark/`.
- Mac-side pull credentials are separate and live in `CLAWHARK_CREDENTIALS` or `~/.clawhark/credentials.json`.
- Do not hardcode Drive client IDs, secrets, or refresh tokens in Kotlin, shell, docs, or tests.

## Scripts

- `watch_pull.sh` - full field bundle pull: Drive health JSONL, investigation logs, root audio, Agent Face files, analyzer run, and ADB fallback.
- `scripts/pull.sh` - lightweight root-audio pull for transcription pipelines; non-destructive unless `CLAWHARK_DELETE_AFTER_DOWNLOAD=true`.
- `scripts/transcribe.py` - local Whisper speech pass, timestamp segmentation, ffmpeg concatenation, AssemblyAI/Gemini diarization.
- `skills/clawhark-watch/scripts/watch5_pro_predeploy.sh` - strict Watch5 Pro predeploy verifier.
- `skills/clawhark-watch/scripts/analyze_war_logs.py` - soak/war-log analyzer.
- `scripts/agent_setup.py`, `scripts/publish_face.py`, `scripts/clawhark_drive.py` - agent-side Drive credential setup and Agent Face publish, driven by `docs/AGENT_SETUP.md`.
- `scripts/pull_device_logs.sh` - read-only adb pull of everything needed to investigate a problem from phone and watch (persistent app logs, status files, logcat, service/battery state) into `~/.clawhark/device-logs/<timestamp>/`. Phone logs live in `files/logs/phone_<date>.log` (`PhoneLog`), watch logs in `files/logs/` (`AppLog`). Never log tokens or client secrets.
- `openclaw/` - OpenClaw skill for pull/transcribe/action extraction workflows.

## Build And Test

```bash
export JAVA_HOME=/opt/homebrew/opt/openjdk@17   # any JDK 17; the build reads JAVA_HOME, nothing is hardcoded
export ANDROID_HOME=~/Library/Android/sdk
./gradlew testDebugUnitTest assembleDebug --console=plain
```

Outputs:

- `app/build/outputs/apk/debug/app-debug.apk`
- `watchface/build/outputs/apk/debug/watchface-debug.apk`
- `mobile/build/outputs/apk/debug/mobile-debug.apk` (phone companion; debug builds accept `--es demo connected|fresh|nowatch|appmissing|linking|away|onboarding` on `MainActivity` to preview states without a watch)

For final Watch5 Pro readiness, run the verifier before install:

```bash
skills/clawhark-watch/scripts/watch5_pro_predeploy.sh --require-device
skills/clawhark-watch/scripts/watch5_pro_predeploy.sh --serial "$SERIAL" --install
```

## Docs

- `README.md` is the short public overview. The long watch-app reference that unit tests assert against lives in `docs/WATCH_APP_REFERENCE.md`; `docs/README.md` is the index.
- Many tests in `RecorderConfigurationTest` read docs and scripts and assert exact strings. Moving or rewording those documents means updating the tests in the same change.

## Codebase Rules

1. Keep the product name `ClawHark`; do not reintroduce "Wear Recorder" except when identifying the stale duplicate package `com.example.legacyrecorder`.
2. Preserve the current recorder/watchface/health implementation unless the task explicitly narrows it.
3. Never add hardcoded OAuth credentials or committed local secret files.
4. Use existing presentation, status, Drive, and health helper APIs before adding new abstractions.
5. Test changes with focused unit tests first; run `assembleDebug` when Gradle, manifest, resources, auth, or runtime code changes.
6. Treat real watch verification as required for deployment-sensitive audio, health, battery, and watchface changes.
