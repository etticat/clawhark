# ClawHark Privacy Policy

**Last updated:** November 30, 2026

## Overview

ClawHark is an open-source app for Wear OS watches with an optional Android phone companion. The watch records audio continuously and, if you allow it, reads health and activity signals. Everything it records goes to your own Google Drive account. The developer of ClawHark operates no servers and receives none of your data.

## Data Collection

**ClawHark does not collect, store, or transmit personal data to the developer or to any third party.** Your data moves only between your own devices and your own Google Drive.

### What the app accesses

| Data | Purpose | Where it goes |
|------|---------|---------------|
| Microphone audio (watch) | Continuous recording while the recorder is on | Stored on the watch, then uploaded to your Google Drive, either directly or relayed through your own phone running the ClawHark companion |
| Microphone audio (phone, only while you run the phone recorder) | Fallback recording when the watch is unavailable. Phone calls are not recorded. | Stored on the phone, then uploaded to your Google Drive |
| Health and activity data (watch, only with your permission and while health monitoring is on) | Heart rate, heart-rate variability and beat intervals, stress estimates, movement/activity state, and on Samsung watches the Samsung Health Sensor readings, used for the watch face and for your own records | Stored on the watch, then uploaded to your Google Drive as JSONL files |
| Device diagnostics (watch, while diagnostics upload is on) | Battery level, recorder status and app logs for troubleshooting | Stored on the watch, then uploaded to your Google Drive |
| Google Drive files created by ClawHark | Upload recordings, health logs, diagnostics, and the Agent Face file your own assistant writes | Your personal Drive account only, in a `ClawHark` folder |

Health monitoring, diagnostics upload and the phone relay can each be switched off in the watch settings or from the phone companion. With health monitoring off, ClawHark reads no heart rate or other health measurements. If "Pause mic while asleep" is on (and activity recognition is allowed), the watch still reads its own asleep/awake state, only to pause the microphone on the watch.

### What we do not collect

- No analytics
- No crash reporting to external services
- No advertising identifiers or ads
- No location data
- No contact data
- No usage tracking

## Phone companion

The phone companion is optional. It links your Google Drive, talks to your watch over the Wear OS Data Layer (Bluetooth or Wi-Fi between your own devices), uploads recordings the watch hands to it, and checks your Drive about once a minute for a new Agent Face file to show on the watch. The watch deletes a relayed recording only after the phone confirms that exact file is in your Drive.

## Data Storage, Transfer and Retention

1. **On-device:** Audio, health/status files and app logs are stored in the app's private storage until they are uploaded.
2. **Google Drive:** Files are uploaded over HTTPS to a `ClawHark` folder in your Google Drive using the `drive.file` scope.
3. **Retention:** Local files are deleted after a successful upload. Files in your Drive stay until you delete them; ClawHark never deletes them unless you configure its optional pull scripts to.
4. **Auto-start:** If the recorder is on, the watch resumes recording after a reboot or app update, with its notification showing.

ClawHark does not encrypt files at rest on the watch, the phone or in Drive beyond the protection those platforms provide.

## Health data

Health data is used only to show readings on your watch and to save them to your own Drive. It is not used for advertising, not sold, not shared, and not used for any medical purpose. ClawHark is not a medical device.

## Google OAuth and Limited Use

ClawHark links your Google account with Google's OAuth device flow and requests only the `drive.file` scope, which limits access to files the app created or opened. ClawHark's use and transfer of information received from Google APIs adheres to the [Google API Services User Data Policy](https://developers.google.com/terms/api-services-user-data-policy), including the Limited Use requirements. You can revoke access at any time from your Google Account permissions.

## Recording other people

ClawHark records everyone within range of the microphone. In many places it is illegal to record a conversation without the consent of everyone in it. You are responsible for telling people and for following the law where you are. Android shows a microphone indicator and ClawHark shows a persistent notification whenever it records.

## Children

ClawHark is not directed at children and is intended for adults.

## Your Controls

- Stop or disable recording at any time from the watch settings or the phone companion.
- Turn off health monitoring, diagnostics upload or the phone relay.
- Relink or clear Drive access from the watch or phone.
- Delete recordings and other files from your Google Drive.
- Uninstall the app to remove all local app data.
- Revoke OAuth access from your Google Account.

ClawHark has no user accounts, so there is no account to delete.

## Changes

Changes to this policy are published in this file, with the date above updated.

## Open Source

ClawHark is MIT licensed. You can inspect the code at:
https://github.com/etticat/clawhark

## Contact

ClawHark is published by the Google Play developer "etticat". For questions about this policy or your data, open an issue at https://github.com/etticat/clawhark/issues or use the contact email shown on ClawHark's Google Play listing.
