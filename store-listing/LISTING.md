# Google Play Store Listing

## App Name

ClawHark

## Short Description

Turn a Wear OS watch into a private AI wearable with always-on Drive sync.

## Full Description

ClawHark turns your existing Wear OS watch into a private AI wearable: always-on audio recording, Google Drive sync, health-aware watch context, and an agent-ready status bridge.

It runs on hardware you already own, with no ClawHark server in between.

ALWAYS-ON RECORDING

ClawHark runs as a Wear OS foreground service and keeps the microphone session alive for continuous capture. It preserves delivered microphone buffers, writes durable local chunks, and retries safely when calls, OS mic interruptions, or network failures happen.

PRIVATE GOOGLE DRIVE SYNC

Recordings, health JSONL, investigation logs, and Agent Face payloads sync to your own Google Drive under `ClawHark/`. No ClawHark server is involved.

WATCHFACE AND AGENT CONTEXT

ClawHark includes status complications and an Agent Face surface for Drive-pushed reminders, context, and local health takeovers. The app writes `files/status/clawhark_status.json` for assistant-side debugging and automation.

HEALTH-AWARE SIGNALS

On supported watches, ClawHark can record passive heart rate, HRV evidence, movement/activity context, stress diagnostics, battery drain telemetry, and Samsung Health Sensor SDK evidence for field validation.

KEY FEATURES

- Always-on Wear OS recording
- Durable local audio chunks with upload retry
- Google Drive `drive.file` sync
- On-watch Drive device-code linking
- Local status bridge for AI agents
- Watch complications for recording status, heart rate and stress, plus an Agent Face for your assistant
- Health, movement, stress, HR/HRV, and battery diagnostics
- Boot/package-update restart path
- Optional phone companion for setup, Drive linking, and handing off to your agent (the watch also works standalone)
- Phone fallback recorder for when the watch is unavailable (ambient audio only; phone calls are not recorded)
- No analytics, no ads, no tracking

PRIVACY FIRST

- No ClawHark cloud
- No analytics SDKs
- No tracking
- Audio and telemetry go from your watch (or phone, when you record there) to your Google Drive
- Scoped OAuth: `drive.file`
- A persistent notification shows whenever ClawHark records

RECORDING RESPONSIBLY

ClawHark records everyone within range of the microphone. In many places recording a conversation requires the consent of everyone in it. Telling people and following the law where you are is your responsibility.

## Category

Tools / Utilities (Wear OS)

## Tags

recorder, audio, wearable, AI, voice recorder, always-on, Google Drive, transcription, open source, Wear OS

## Content Rating

Everyone

## Data Safety Notes

- Audio recorded: yes, stored on device and in the user's Google Drive.
- Health/activity data: optional, stored on device and in the user's Google Drive.
- Data shared with third parties: no ClawHark-operated third-party sharing.
- Data encrypted in transit: yes, HTTPS.
- Data deletable by user: yes, uninstall app and delete Drive files.
- Analytics/ads/tracking: none.
