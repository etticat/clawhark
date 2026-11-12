# Contributing to ClawHark

Thanks for helping. ClawHark records audio and health data for real people all day, so the bar for changes is "it keeps recording, and it never leaks". This page is the short version of how to get a change merged.

## Before you start

- For anything larger than a bug fix, open an issue first so we can agree on the approach.
- Never include credentials, recordings, health exports, device identifiers, or diagnostic bundles in an issue, a pull request, or a test fixture. See [SECURITY.md](SECURITY.md).

## Set up

You need JDK 17 and the Android SDK (platforms 34 and 35).

```bash
export JAVA_HOME=/path/to/jdk-17
export ANDROID_HOME=/path/to/android-sdk
./gradlew testDebugUnitTest assembleDebug
```

Building does not need a Google OAuth client; running the apps against Drive does. See "Build it" in the [README](README.md).

## Layout

| Path | What lives there |
| --- | --- |
| `app/` | Wear OS watch app |
| `watchface/` | Watch Face Format watch face (resources only) |
| `mobile/` | Phone companion (Jetpack Compose) |
| `link/` | Pure-Kotlin wire protocol shared by watch and phone |
| `scripts/`, `openclaw/` | Agent-side tools and skill |
| `skills/clawhark-watch/` | Maintainer field-verification toolkit |
| `docs/` | Documentation ([index](docs/README.md)) |

## Rules of the road

1. **No backend, no analytics, no crash SDKs.** Data goes from the user's devices to the user's Google Drive and nowhere else. A change that adds any other network destination will not be merged.
2. **No secrets in the repository.** OAuth clients, tokens, keystores and service-account keys stay in their gitignored paths. Do not log tokens, client secrets, or audio content.
3. **Delivered audio is never dropped.** Voice activity is measured for diagnostics only.
4. **The watch stays standalone.** The phone companion is optional; the watch must never depend on it.
5. **Put decisions in pure Kotlin** (state machines, policies, parsers) and unit test them. Keep Android framework code thin.
6. **Be honest in the UI.** If something is not recorded, not uploaded, or not possible on Android, the app says so plainly.

## Tests

Every pull request must pass:

```bash
./gradlew testDebugUnitTest assembleDebug
```

Add or update unit tests for any logic you touch. Some tests assert that documentation and scripts stay in step with the code; if you change behaviour those tests describe, update the document in the same pull request.

## Changes that need a real device

Unit tests cannot prove these. Say in the pull request what you ran and on which device:

- foreground service, boot, and watchdog behaviour
- microphone capture, chunking, and recovery
- Drive authorization and upload
- permissions, manifest, package, or signing changes
- watch UI, complications, and the watch face
- the watch-phone link

For watch changes, run the predeploy verifier:

```bash
skills/clawhark-watch/scripts/watch5_pro_predeploy.sh --require-device
```

For UI changes, attach a screenshot. Check that nothing clips on a round watch and that the main control is fully visible.

`scripts/pull_device_logs.sh` collects logs and state from connected devices if you need to investigate something. The bundle is private; do not attach it to a public issue.

## Pull requests

- Keep each pull request to one change.
- Describe what changed, why, and how you verified it, including what you could not verify.
- Update the relevant docs when behaviour, setup steps, or file formats change.

## Reporting security problems

Do not open a public issue. Follow [SECURITY.md](SECURITY.md).

## Conduct

This project follows the [Contributor Covenant](CODE_OF_CONDUCT.md).
