# Agent Executor Contract

This public document records the stable product contract. It intentionally contains no field diary, account identity, device address, local path, health observation, or user-specific evidence.

## Operating principles

- Agent owns the decision plan.
- The watch executes that plan.
- The microphone must remain always on while the recorder is enabled, subject to Android's explicit privacy and permission controls.
- End-to-end tests on Pixel Watch and Galaxy Watch5 Pro are required before field acceptance.

## Scope

| Item | Public contract |
| --- | --- |
| 2 | Consume a validated Drive decision payload while retaining the last valid payload when a candidate is rejected. |
| 3 | Preserve explicit decision authority, reason, mode, and evidence through the handoff. |
| 4 | Execute supported watch actions without replacing the continuous recorder or its safety controls. |
| 5 | Render compact, round-display-aware status and overlays without obscuring recorder state. |
| 6 | Export deterministic feedback and recovery evidence without credentials, audio contents, or personal data. |
| 7 | Enforce adaptive battery, health, network, and diagnostic cadences through executable verification. |
| 8 | Require replayable dual-watch installation and soak evidence before declaring field completion. |

This is a requirements tracker, not a claim that a particular private device run has passed. Runtime artifacts belong outside Git and are evaluated by the repository's audit tools.
