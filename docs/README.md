# ClawHark Documentation

Start with the [project README](../README.md). This page maps everything else.

## Using ClawHark

| Doc | Read it when |
| --- | --- |
| [Agent setup](AGENT_SETUP.md) | You are an agent (or its human) setting up Drive access, pulling recordings, transcribing, and publishing to the watch face. |
| [Supported devices](SUPPORTED_DEVICES.md) | You want to know which watches work and what each can expose. |
| [Watch selection](WATCH_SELECTION.md) | You are deciding which watch to buy for ClawHark. |
| [Privacy policy](../PRIVACY.md) | You want to know exactly what is stored and where. |

## Building and changing ClawHark

| Doc | Read it when |
| --- | --- |
| [Contributing](../CONTRIBUTING.md) | Before opening a pull request. |
| [Watch app reference](WATCH_APP_REFERENCE.md) | You need the watch app's features, adb install steps, debugging commands, or permissions in detail. |
| [Watch face payloads](DYNAMIC_WATCHFACE.md) | You are writing `agent_face.json` or changing how the watch decides what to show. |
| [Watch support and hardware](WATCH_SUPPORT.md) | You are working on heart rate, HRV, stress, or battery behaviour on a specific watch. |
| [Releasing](../RELEASE.md) | You are publishing a build to Google Play. |
| [Brand](BRAND.md) | You are writing copy or using the logo. |

## Maintainer field-verification toolkit

ClawHark is developed against real watches worn all day, so it carries an unusually heavy verification toolkit: scripts that install a build, pull evidence from Drive and adb, and check that a multi-hour soak really recorded, uploaded, and stayed within its battery budget. You do not need any of it to use or build ClawHark. It matters if you change recording, upload, sensing, or the watch face.

| Doc | What it is |
| --- | --- |
| [Operator runbook](OPERATOR_RUNBOOK.md) | Sync, debug, and recovery procedures for a watch in daily use. |
| [Agent install guide](AGENT_INSTALL.md) | adb pairing, backup, install, signature-mismatch recovery, and rollback, written for an agent to follow. |
| [`skills/clawhark-watch/`](../skills/clawhark-watch/SKILL.md) | The agent skill and scripts behind the above: predeploy verifier, payload builder and validator, soak-log analyzer. |
| [Executor architecture](AGENT_EXECUTOR_ARCHITECTURE.md), [executor tracker](AGENT_EXECUTOR_TRACKER.md), [field-proof tracker](AGENT_ITEMS_2_8_GOAL_TRACKER.md) | The contract between the watch and the agent that drives it, and what still needs proving on hardware. |

Many unit tests assert that these documents and scripts stay in step with the code. If you change behaviour they describe, update them in the same pull request.
