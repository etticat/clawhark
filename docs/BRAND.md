# ClawHark Brand

## Positioning

ClawHark turns a Wear OS watch into a private AI wearable.

Short line:

> Like Omi, Limitless, or Bee, but open source and running on hardware you already own.

## Principles

- Private: no ClawHark cloud, no analytics, no tracking.
- Open: MIT licensed and auditable.
- Owned data: watch to the user's Google Drive.
- AI-native: recordings, health/status evidence, and Agent Face payloads are built for downstream assistant workflows.
- Watch-first: useful directly on the watch, with status surfaces and complications.

## Names

- Product: `ClawHark`
- Android package: `ai.etti.clawhark`
- Drive root folder: `ClawHark`
- Status bridge: `files/status/clawhark_status.json`
- Legacy duplicate package to avoid: `com.example.legacyrecorder`

## Visual Assets

- Source logo: `icon.png`
- Launcher icons: `app/src/main/res/mipmap-*/ic_launcher.png`
- Store listing images: `store-listing/`
- Brand colors: `app/src/main/res/values/colors.xml`
- OpenClaw-facing brand/context: `openclaw/`
- Agent coding reference: `CLAUDE.md`

## Copy Guardrails

- Do not call the app Wear Recorder.
- Do not describe it as a simple VAD-only recorder.
- Do not imply data goes to a ClawHark server.
- Prefer "your Google Drive" over "the cloud" when describing storage.
- Keep the current power clear: always-on recorder, Drive sync, Agent Face, watchface complications, health/movement/stress/battery diagnostics, and assistant-ready bridge files.
