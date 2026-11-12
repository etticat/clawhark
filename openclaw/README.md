# ClawHark + OpenClaw

This folder contains the OpenClaw-facing pieces for ClawHark: a skill and the pull/transcription workflow hooks.

## What's here

```
openclaw/
├── skills/
│   └── clawhark/
│       └── SKILL.md     # OpenClaw skill for pull, transcribe, action extraction
└── README.md
```

## Quick Setup

### 1. Install the skill

**Option A: Copy directly**
```bash
cp -r openclaw/skills/clawhark ~/.openclaw/skills/
```

**Option B: Symlink from the repo**
```bash
ln -s $(pwd)/openclaw/skills/clawhark ~/.openclaw/skills/clawhark
```

**Option C: Via ClawHub** *(coming soon)*
```bash
clawhub install clawhark
```

### 2. Set up credentials

```bash
mkdir -p ~/.clawhark

# Create Mac-side Drive credentials for the same Google account linked on the watch.
# Do not try to extract the watch token; the watch stores its token encrypted.
cat > ~/.clawhark/credentials.json << 'EOF'
{
  "client_id": "YOUR_CLIENT_ID.apps.googleusercontent.com",
  "client_secret": "",
  "refresh_token": "YOUR_REFRESH_TOKEN"
}
EOF

# Set transcription API key
export ASSEMBLYAI_API_KEY="your-key"
# OR
export GEMINI_API_KEY="your-key"
```

### 3. Add automation

Add the pull cron:
```bash
openclaw cron create \
  --name "ClawHark Pull" \
  --cron "*/30 8-23 * * *" \
  --message "Run watch_pull.sh from the ClawHark repo for full bundles, or scripts/pull.sh for lightweight audio sync"
```

### 4. Start a new OpenClaw session

The skill will be picked up automatically. Try:
- *"Sync my watch recordings"*
- *"Transcribe today's audio"*
- *"What action items came from my meetings today?"*

## The Full Loop

```
You're in a meeting → watch records everything
  → ClawHark uploads to Drive (automatic)
  → OpenClaw pulls from Drive (cron, every 30min; non-destructive by default)
  → Whisper detects speech, segments conversations
  → AssemblyAI/Gemini produces speaker-diarized transcript
  → OpenClaw scans for action items
  → You get a notification: "You told Sarah you'd send the proposal by Friday"
```

## Links

- [ClawHark on Google Play](https://play.google.com/store/apps/details?id=ai.etti.clawhark)
- [ClawHark Source Code](https://github.com/etticat/clawhark)
