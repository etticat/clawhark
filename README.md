<p align="center">
  <img src="icon.png" width="112" height="112" alt="ClawHark logo" />
</p>

<h1 align="center">ClawHark</h1>

<p align="center">
  <strong>Turn any Wear OS watch into an AI wearable.</strong><br>
  Open source · No subscription · Your data stays yours
</p>

<p align="center">
  <a href="https://play.google.com/store/apps/details?id=ai.etti.clawhark"><img src="https://img.shields.io/badge/Google%20Play-Download-red.svg?logo=google-play" alt="Google Play" /></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-MIT-red.svg" alt="MIT License" /></a>
  <a href="https://developer.android.com/wear"><img src="https://img.shields.io/badge/platform-Wear%20OS%204%2B-green.svg" alt="Wear OS 4+" /></a>
  <img src="https://img.shields.io/badge/version-1.4.0-blue.svg" alt="Version 1.4.0" />
</p>

<p align="center">
  <img src="docs/images/phone-watch.png" width="240" alt="Phone app showing the watch recording" />
  <img src="docs/images/phone-record.png" width="240" alt="Phone recorder" />
  <img src="docs/images/phone-agent.png" width="240" alt="Agent hand-off prompt" />
</p>

---

Like [Omi](https://omi.me), [Limitless](https://limitless.ai), or [Bee](https://bee.computer), but open source and running on hardware you already own.

ClawHark records your day in the background, uploads to your own Google Drive, and hands the result to the AI agent you already use. No backend, no account, no analytics.

## 🔄 How it works

```
  your watch  ──────────►  your Google Drive  ◄──────────  your agent
  records all day           ClawHark/ folder               pulls, transcribes,
  (phone as fallback)       audio + health data            writes the watch face
```

There is no ClawHark server, account, or API. The watch uploads straight to a `ClawHark/` folder in your own Drive using Google's narrowest Drive permission (`drive.file`: the app can only see files it created). Your agent reads that folder from your computer. Nothing passes through us, and there is no analytics or tracking in any of the apps.

## 📦 What's in the box

| Piece | What it does |
| --- | --- |
| **Watch app** (`app/`) | Continuous 16 kHz recording in 30-minute AAC chunks, Drive upload with retry, optional heart rate / HRV / stress / movement sensing, status complications. Standalone: it never needs the phone. |
| **Watch face** (`watchface/`) | Watch Face Format face that shows time, live heart rate, and a centre block your agent can write to. |
| **Phone companion** (`mobile/`) | Setup tool: finds the watch, connects Drive, changes watch settings, and generates the prompt you hand to your agent. While it is nearby it also does the watch's uploading (the watch hands recordings over by Bluetooth, saving its battery), and it is a fallback recorder for when the watch is unavailable. |
| **Agent tools** (`scripts/`, `openclaw/`, `docs/AGENT_SETUP.md`) | Everything an agent needs to get its own Drive access, pull and transcribe recordings, read health data, and publish to the watch face. |

## 🤖 Agent-first

ClawHark has no assistant of its own. It gives yours ears.

The phone app produces one prompt. Paste it into OpenClaw, Hermes, Claude Code, Codex, Grok, Muse, or anything else that can run commands on your computer. The agent clones this repository, follows [docs/AGENT_SETUP.md](docs/AGENT_SETUP.md), asks you to approve a short Google code, and takes it from there:

- **Recordings**: pulls new audio from Drive on a schedule.
- **Transcripts**: local speech detection, then speaker-labelled transcripts with a provider you choose.
- **Watch face**: publishes reminders and context to the watch through one JSON file in Drive.
- **Health and status**: reads heart rate, HRV, stress, movement, battery, and recorder status.

The full loop, once your agent is set up:

```
Meeting happens → watch records it
  → Drive upload (automatic)
  → your agent pulls + transcribes (on a schedule)
  → it notices: "You told Sarah you'd send the proposal by Friday"
  → a reminder appears on your watch face
```

Using [OpenClaw](https://github.com/openclaw/openclaw)? There is a ready-made skill in [openclaw/](openclaw/).

## 🚀 Build it

You need JDK 17, the Android SDK (platforms 34 and 35), and your own Google OAuth client. ClawHark ships no credentials.

**1. Create a Google OAuth client.** In a Google Cloud project with the Drive API enabled, create an OAuth client of type *TVs and Limited Input devices*.

**2. Add it to the build.**

```bash
cp app/src/main/assets/oauth_config.json.example app/src/main/assets/oauth_config.json
# fill in client_id (and client_secret if Google issued one); the file is gitignored
```

**3. Build and test.**

```bash
export JAVA_HOME=/path/to/jdk-17
export ANDROID_HOME=/path/to/android-sdk
./gradlew testDebugUnitTest assembleDebug
```

| Output | Install on |
| --- | --- |
| `app/build/outputs/apk/debug/app-debug.apk` | watch |
| `watchface/build/outputs/apk/debug/watchface-debug.apk` | watch |
| `mobile/build/outputs/apk/debug/mobile-debug.apk` | phone |

The phone and watch apps share one application ID and only talk to each other when signed with the same key, so install builds from the same machine on both.

Optional extras:

- **Normal Google sign-in on the phone.** By default the phone links Drive with the same device-code page as the watch. Adding a *Web application* client (`web_client_id`, `web_client_secret` in `oauth_config.json`) plus an *Android* client for package `ai.etti.clawhark` and your signing certificate switches the phone to Android's account picker. This path is implemented but has not yet been exercised end to end.
- **Samsung sensor data.** Raw inter-beat intervals on Galaxy watches need Samsung's Health Sensor SDK, which is not redistributable. See [app/libs/README.md](app/libs/README.md).

## 🧭 Status and limits

ClawHark is a working personal project being opened up, not a finished product. Be aware:

- **Tested hardware.** Day-to-day use is on a Pixel Watch 3 and a Pixel 9. Other Wear OS watches should work; [docs/SUPPORTED_DEVICES.md](docs/SUPPORTED_DEVICES.md) has the detail.
- **Swap between watches.** Pair each watch to the same phone using its own setup app and install ClawHark on both. Use the watch selector on the companion's Watch and Settings tabs. Automatic follows the watch reporting live recording. Select either watch to change its settings or link it to the phone's Drive. Enable **Pause when switching watches** on each watch to stop its microphone on the charger, with off-wrist pause where the watch exposes a compatible wear sensor. Without that sensor, put the idle watch on its charger or turn its recorder off. Existing recordings remain eligible for upload while capture is paused.
- **Pause mic while asleep.** This is on by default and can be changed in ClawHark Settings on the watch. It pauses on a Wear OS sleep update and resumes after a wake update if the watch can record. The watch needs activity recognition permission for this signal. Broader ClawHark health monitoring can stay off. Sleep detection and delivery can lag, and a watch that does not report sleep will continue recording.
- **Phone calls are not recorded.** Android does not let ordinary apps capture call audio. The phone recorder pauses when a call silences the microphone, says so in a persistent notification, and resumes by itself afterwards.
- **Recording other people has legal consequences.** Many places require the consent of everyone in a conversation. That is your responsibility.
- **Health signals are wellness estimates,** not medical measurements.
- **Battery.** Always-on recording costs battery; the watch app is tuned for a 16-hour day on a Pixel Watch 3.

## 🤔 Why not Omi / Limitless / Bee?

| | ClawHark | Dedicated wearable |
|---|---|---|
| **Hardware** | Watch you already own | Extra device ($99-299) |
| **Subscription** | Free forever | $10-24/mo |
| **Data** | Your Drive, your computer | Their cloud |
| **Transcription** | Your choice (Whisper, AssemblyAI, Gemini, ...) | Their pipeline |
| **Customizable** | Fully open source | Closed |
| **AI integration** | Any agent you run | Their app only |

## 🔐 Privacy

- No ClawHark servers, accounts, analytics, ads, or tracking.
- Audio and health data go from your devices to your Google Drive over HTTPS, and nowhere else.
- Tokens are stored in encrypted preferences on the device.
- Your agent gets its own, separately revocable access to the same folder.

Full policy: [PRIVACY.md](PRIVACY.md). Security reports: [SECURITY.md](SECURITY.md).

## 📚 Documentation

| | |
| --- | --- |
| [Agent setup](docs/AGENT_SETUP.md) | What an agent does after you paste the prompt |
| [Watch face payloads](docs/DYNAMIC_WATCHFACE.md) | The `agent_face.json` contract and how the watch arbitrates content |
| [Supported devices](docs/SUPPORTED_DEVICES.md) | Watches, sensors, and what each can and cannot expose |
| [Watch app reference](docs/WATCH_APP_REFERENCE.md) | Features, install over adb, debugging, permissions |
| [All docs](docs/README.md) | Index, including the maintainer field-verification toolkit |

## 🤝 Contributing

Issues and pull requests are welcome. Start with [CONTRIBUTING.md](CONTRIBUTING.md); it covers the build, the test gates, and what needs checking on a real watch.

Good first contributions:

- Verifying and documenting more watches (Galaxy Watch, TicWatch, Xiaomi, OnePlus)
- Alternative upload targets alongside Drive (S3, WebDAV, a machine on your own network)
- On-device transcription
- Translations of the phone app

## 📄 License

[MIT](LICENSE). Do whatever you want with it.
