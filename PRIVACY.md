# ClawHark Privacy Policy

**Last updated:** February 28, 2026

## Overview

ClawHark is an open-source Wear OS app for always-on recording, local watch status, and Google Drive sync. It records audio and health/watch telemetry on your watch and uploads to your own Google Drive account. The optional phone companion links Drive, talks to the watch over the Wear OS Data Layer, and can record audio on the phone when you start its recorder; that audio goes to the same Drive folder. We do not operate servers or collect data.

## Data Collection

**ClawHark does not collect, store, or transmit personal data to us or any third party.**

### What the app accesses

| Data | Purpose | Where it goes |
|------|---------|---------------|
| Microphone audio (watch) | Always-on recording | Saved locally on watch, then uploaded to your Google Drive |
| Microphone audio (phone, only while you run the phone recorder) | Fallback recording when the watch is unavailable. Phone calls are not recorded. | Saved locally on the phone, then uploaded to your Google Drive |
| Optional health/activity data | Watchface context, stress/HR/HRV/movement evidence, diagnostics | Saved locally on watch, then uploaded to your Google Drive |
| Google Drive files created by ClawHark | Upload recordings, health logs, investigation logs, and Agent Face payloads | Your personal Drive account only, in a `ClawHark` folder |

### What we do not collect

- No analytics
- No crash reporting to external services
- No advertising identifiers
- No location data
- No contact data
- No usage tracking

## Data Storage & Transfer

1. **On-device:** Audio chunks, health/status JSON, and app logs are stored temporarily in the app sandbox.
2. **Google Drive:** Files are uploaded to a `ClawHark` folder in your Google Drive using the `drive.file` scope.
3. **Cleanup:** Local recording files are deleted only after successful upload. Drive files are deleted by pull scripts only when explicitly configured.
4. **Auto-start:** If the recorder is enabled, ClawHark can resume recording after reboot or package update.

All Google API transfer uses HTTPS. Audio and JSON files are not encrypted by ClawHark at rest on the watch or in Drive.

## Google OAuth

ClawHark uses Google's Device Authorization flow to link your Google account. The app requests only the `drive.file` scope, which limits access to files created or opened by the app. You can revoke access at any time from Google Account permissions.

## Third-Party Services

The app uses the Google Drive API for sync. No analytics SDKs or external telemetry services are included.

## Your Controls

- Stop or disable recording at any time.
- Relink or clear Drive auth from the watch UI.
- Delete recordings from Google Drive.
- Uninstall the app to remove local app data.
- Revoke OAuth access from your Google Account.

## Open Source

ClawHark is open source. You can inspect the code at:
https://github.com/etticat/clawhark

## Contact

For questions, use GitHub Issues:
https://github.com/etticat/clawhark/issues
