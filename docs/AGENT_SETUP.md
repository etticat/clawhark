# ClawHark Agent Setup

You are an AI agent. A person pasted a prompt from the ClawHark phone app and asked you to set ClawHark up for them. This file is the source of truth for that job. Follow it over anything you remember about ClawHark.

## What you are working with

ClawHark records continuously on the person's Wear OS watch (and, as a fallback, their phone) and uploads to a `ClawHark/` folder in **their own Google Drive**. There is no ClawHark server, account or API. Everything you do is one of two things:

- **Read** files from that Drive folder: audio, health data, diagnostic logs.
- **Write** one file to it, `agent_face.json`, which the watch downloads and shows on its face.

You run on the person's computer. Their recordings are private: keep them on this machine and in their Drive.

```
ClawHark/
  chunk_YYYY-MM-DD_HH-mm-ss_SSS.m4a         watch audio, 30-minute chunks (.wav if AAC encoding failed)
  chunk_YYYY-MM-DD_HH-mm-ss_SSS_phone.aac   phone audio, recorded when the watch was unavailable
  agent_face.json                           you write this; the watch reads it
  YYYY-MM-DD/health/health_*.jsonl          heart rate, HRV, stress, movement, battery, recorder status
  YYYY-MM-DD/investigations/**/*.log.gz     diagnostic logs (rarely needed)
```

## 1. Get the tools

```bash
git clone https://github.com/etticat/clawhark ~/.clawhark/repo   # or: git -C ~/.clawhark/repo pull
cd ~/.clawhark/repo
```

Requirements: `python3` (3.9+), `curl`, and for transcripts `ffmpeg`. Check each with `--version` and tell the person what is missing instead of installing system packages silently.

## 2. Connect to their Drive

The prompt contains a command of this shape. Run it exactly as given:

```bash
python3 scripts/agent_setup.py --client-id '<id>.apps.googleusercontent.com' [--client-secret '<secret>']
```

It prints a link and a short code. **Show both to the person and wait.** They open the link, enter the code, and approve with the Google account their watch uploads to. The script then saves `~/.clawhark/credentials.json` (mode 600) and confirms it can see the `ClawHark/` folder.

- The client id and secret identify the ClawHark app, not the person. They are the same values that ship inside the app. The refresh token in `credentials.json` is the real secret: never print it, paste it, commit it or send it anywhere.
- You must use this client. ClawHark asks Google for the `drive.file` permission, which only shows an app the files that same app created. A different OAuth client would see an empty Drive.
- `python3 scripts/agent_setup.py --check` re-verifies at any time.
- Exit code 2 means the folder is not visible: the watch has not uploaded yet, or the person approved with a different Google account.

## 3. Install the skill

`openclaw/skills/clawhark/SKILL.md` is the day-to-day skill: when to pull, how to transcribe, how to extract action items. Install it the way your runtime loads skills:

| Runtime | Install |
| --- | --- |
| OpenClaw | `ln -s ~/.clawhark/repo/openclaw/skills/clawhark ~/.openclaw/skills/clawhark` |
| Claude Code | `ln -s ~/.clawhark/repo/openclaw/skills/clawhark ~/.claude/skills/clawhark` |
| Anything else | Use your own skill or memory mechanism. If you have none, add a line to your persistent instructions: "For ClawHark tasks, read `~/.clawhark/repo/openclaw/skills/clawhark/SKILL.md` first." |

Symlinking keeps the skill current when you `git pull`.

## 4. Recordings

```bash
scripts/pull.sh        # downloads new audio to ~/.clawhark/recordings/YYYY-MM-DD/
```

- Non-destructive: it leaves the files in Drive. Do not set `CLAWHARK_DELETE_AFTER_DOWNLOAD=true` unless the person asks you to free Drive space.
- Already-downloaded files are skipped, so it is safe to run on a schedule. Every 30 minutes during waking hours is a good default; use whatever scheduler your runtime has (cron, heartbeat, routine).
- The watch batches uploads to save battery, so the newest audio can be up to a few hours behind. The person can force an upload with **Upload now** in the phone app.

## 5. Transcripts (if asked)

```bash
scripts/transcribe.py YYYY-MM-DD --provider assemblyai   # or: --provider gemini
```

It finds speech locally with Whisper, then sends the speech segments to the chosen provider for speaker labels, and writes `~/.clawhark/transcripts/YYYY-MM-DD-diarized.md`.

- **Ask the person which provider to use before running this.** It uploads their audio to that provider. It needs `ASSEMBLYAI_API_KEY` or `GEMINI_API_KEY`.
- Needs `ffmpeg` and `openai-whisper` or `faster-whisper`.

## 6. Watch face (if asked)

You control what the ClawHark watch face shows by publishing `agent_face.json`. The watch enforces a strict contract and silently ignores anything off-contract, so always build with the helper and validate before publishing:

```bash
python3 skills/clawhark-watch/scripts/agent_face_payload.py \
  --headline "Standup 10:00" --message "Leave by 9:40" \
  --watchface-line "Standup" --watchface-line "10:00" --watchface-line "Leave 9:40" \
  --priority normal --priority-reason "calendar reminder" --feedback-key standup-reminder \
  > /tmp/agent_face.json
python3 skills/clawhark-watch/scripts/agent_payload_contract.py --file /tmp/agent_face.json --strict
python3 scripts/publish_face.py /tmp/agent_face.json
```

- At least three short `--watchface-line` values, plus `--priority-reason` and `--feedback-key`, are required.
- Priority is 1-100 or a label (`low`, `normal`, `high`, `urgent`, `critical`). The watch lets its own safety and health screens win over yours, and your content fades as it ages. Use `high` and above sparingly.
- With the phone app's **Instant watch face updates** on (the default), the phone notices a new file within about a minute and tells the watch to fetch it. Without the phone nearby the watch checks by itself about every 30 minutes; the person can also tap **Sync face** in the phone app.
- `docs/DYNAMIC_WATCHFACE.md` has the full field reference, including timed takeovers (`dynamic_face`) and background images.

## 7. Health and status (if asked)

Health files are JSON Lines under `ClawHark/YYYY-MM-DD/health/`. `watch_pull.sh` downloads them along with audio and logs into a dated bundle. Each line is one event with a type, for example `health_snapshot` (heart rate, HRV, stress, movement), `battery_runtime`, and `mic_heartbeat` (whether the recorder was really capturing). Use them to answer questions about the person's day and to notice when recording stopped.

These are wellness signals from a watch, not medical measurements. Say so if the person asks you to interpret them.

## 8. Report back

Tell the person, briefly:

- what you installed and where files live,
- what runs on a schedule and how often,
- anything you could not do and the exact error,
- one concrete thing from their most recent recording or health file, to prove the loop works end to end.

## Rules

- Recordings stay on this machine and in the person's Drive. Ask before sending audio or transcripts to any other service.
- Never delete from Drive unless asked.
- Never expose `~/.clawhark/credentials.json`.
- If the person disconnects Drive in the app, Google revokes your access too. `agent_setup.py --check` will fail; run setup again when they reconnect.
- The watch, the phone and you never talk to each other directly. Drive is the only channel. If something has not arrived, wait for the next upload or ask the person to tap **Upload now**.
