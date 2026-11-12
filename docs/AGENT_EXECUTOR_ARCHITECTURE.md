# Agent Executor Architecture

ClawHark should be understood as a watch-side executor for Agent, not as an independent planner.

## Control Model

Agent decides:

- what the watch should generally show;
- why that content matters;
- how important it is;
- how long it should remain fresh;
- what feedback key should be used for learning;
- what standing directives should apply, such as always-on microphone evidence, sensor quality, cycling Zone 2 targets, multi-watch completeness, 16-hour battery pressure, and Drive integrity.

The app executes:

- microphone capture;
- health and movement collection;
- Drive sync;
- watchface rendering;
- integrity checks;
- emergency local overlays when Agent cannot know the live state quickly enough.

## Local Overlay Rules

Local code can interrupt Agent only when the evidence is live and operationally important:

- microphone is silenced or not actively capturing;
- recorder is disabled/stopped despite expected capture;
- protected activity/safety evidence is live, such as cycling/exercise HR, critical HR, or low-battery safety;
- cycling is active and the standing task is to stay in Zone 2;
- battery pressure threatens the 16-hour always-on mic target;
- Drive-backed content is missing, invalid, expired, or not marker-verified.

All other content should prefer Agent. Routine upload status, normal backlog, normal sensor churn, stale stress labels, and local “interesting” data should be exported as context for Agent rather than taking the face. Stress and HRV can still be logged, scored, and priority-arbitrated, but stress-only context is not a protected watchface takeover.

## Feedback Loop

Every visible decision should produce a compact event:

- Agent requested state;
- watch-executed state;
- whether local overlay/preemption occurred;
- reason and evidence;
- Agent decision authority and watch executor role;
- feedback key;
- standing directive names, required signals, and feedback keys;
- current capability and battery context.

Agent can then update the next Drive payload with better priorities, better timing, and better standing directives.

## Standing Directives

`ClawHark/agent_face.json` now carries `standing_directives`. These are Agent's regular, non-just-in-time instructions for what evidence the watch should collect and report between payload refreshes. The required directive names are:

- `always_on_microphone`
- `sensor_quality_and_stress`
- `cycling_zone_2`
- `multi_watch_data_completeness`
- `battery_16h`
- `drive_control_plane_integrity`

Each directive includes an objective, priority, cadence, required signals, and feedback key. The watch does not turn these into a separate plan. It executes the directive by collecting and uploading local truth, reports the directive feedback keys in runtime evidence, then Agent uses the next dashboard/handoff packet to decide the next Drive payload.

## Implementation Direction

`WatchFaceDecisionSelector` now routes through `AgentExecutionPolicy`: normal Drive and Agent dynamic content stay primary, non-protected local states are exported as competing evidence, and protected local states become just-in-time overlays. The payload parser, audit fields, analyzer, readiness matrix, dashboard, and handoff now understand standing directives; the remaining integration step is live Pixel and Watch5 proof that the directives appear in exported rows together with mic, HR/HRV, movement, battery, and Drive evidence.
