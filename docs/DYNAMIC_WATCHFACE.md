# Dynamic Watchface System

Last reviewed: 2026-05-28

This document explains how ClawHark decides what the Pixel Watch face should show. The watchface is the main product surface: time, live HR, battery, recorder health, and the 3-4 line center message are expected to be useful without opening the app.

The system is intentionally split:

- **Agent / OpenClaw companion content** writes `ClawHark/agent_face.json` in Drive and owns the intended watchface plan: what to show, priority, freshness, and feedback key.
- **On-watch executor rules** execute Agent's plan and add just-in-time overlays only for local facts Agent cannot know quickly enough: microphone/recorder safety, package mismatch, fresh cycling/exercise state, acute physiology, severe delivery failure, or battery survival.
- **Drive audit JSONL** records why the face changed so later analysis can verify that the watch did not hide mic, HR, HRV, stress, upload, or battery problems.

There is no on-watch LLM. The watch is an executor, not a second decision maker: deterministic rules keep execution low-latency, battery-aware, and safe while recording continuously, then report local overlays back to Agent.

## Data Sources

| Source | Local file or service | Used for |
| --- | --- | --- |
| Recorder service | `files/status/clawhark_status.json` | Mic truth, recorder setting, upload backlog, battery drain, app/watchface version alignment |
| Health latest | `files/status/health_latest.json` | Accepted HR, HRV, stress score, movement, activity, daily steps/calories/distance, availability diagnostics |
| Health batches | `files/health/pending/*.jsonl` and Drive `ClawHark/YYYY-MM-DD/health/*.jsonl` | Audit trail for HR, HRV, stress, dynamic face, and complications |
| Agent Drive payload | Drive `ClawHark/agent_face.json`, synced to `files/status/agent_face.json` | Normal center copy and Agent dynamic contexts |
| WFF face | `ai.etti.clawhark.face` | Time, battery, HR complication, and the main ClawHark center complication |
| App package | `ai.etti.clawhark` | Foreground mic service, Health Services collector, Drive sync, complication providers |

The status reader treats `health_latest.json` as authoritative for health-owned fields. If latest health omits HR, HRV, stress, movement, activity, capability, or tracker fields, older bridge values are cleared before presentation selection.

## Selection Order

The watchface executes Agent first, then applies narrow local overlays. Internally it still builds local and Agent candidates with comparable 1-100 priorities so every employee-side exception is explainable and can be fed back to Agent.

1. **Mic silenced / recorder recovery**
   - `mic_silenced_by_system`, missing ClawHark MIC session, inactive `AudioRecord`, active audio restart, recorder stopped while enabled, or recorder disabled.
   - These states always beat Drive, HR, HRV, stress, battery, and Agent.
2. **App/watchface package mismatch**
   - If the bridge reports a known app version but the WFF package is missing or the installed face version is not aligned, show an install/reinstall instruction.
   - This is operational, but it is user-visible because stale app/WFF packages can make the face lie about recorder and health state.
3. **Dynamic candidate arbitration**
   - Local candidates are executor overlays, not independent plans. They include biking/exercise HR, elevated HR, HR/HRV strain, HRV drop, stress, and low battery. High battery drain is telemetry/audit only and does not become a dynamic center candidate.
   - Agent candidates come from Drive `dynamic_face`.
   - Agent remains the authority when local data is ordinary or low confidence; local priority only describes why a just-in-time overlay was justified.
   - Protected local overlays always win only for biking/exercise HR, critical HR, and low-battery safety. Stress and mixed HR/HRV strain remain audit evidence for Agent, but stress-only context does not own the watchface. Reliable walking/cycling/exercise evidence can suppress mental-stress presentation because movement can explain HR/HRV load; generic active or wrist-motion summaries are audit evidence only and must not show `MOVE` or hide stress by themselves.
   - Example: HR 110 has local priority 90, so it beats a fresh Agent priority 80. A mild HR 101 state has priority 64, so a fresh Agent priority 80 can take over.
4. **Upload/backlog audit**
   - Routine upload progress, recent uploads, normal sync, and local backlogs are audit/status data for Agent, not watch-face content.
   - Drive or health delivery failures and severe backlog must be exported in decision evidence and Agent update bundles so the next Drive payload can respond.
   - The face should spend attention on Agent content, mic/recorder safety, and protected activity/safety overlays, not delivery bookkeeping.
5. **Selected Agent dynamic context**
   - Drive-provided `dynamic_face` for weather, commute, attention, or other companion context when it survived arbitration and Drive-backed content validation.
6. **Normal Drive center**
   - 3-4 Drive-backed lines from `agent_face.json`.
   - Because routine upload/backlog state is audit-only, the root Drive priority can also beat a non-protected local candidate even without an explicit `dynamic_face`; this keeps generic focus/reminder priorities real while preserving `dynamic_face_mode=normal` and auditing the hidden local competitor in `agent_face_priority_selection_*`.
7. **Health/vitals fallback**
   - Used only when Drive content is missing, invalid, too sparse, or local fallback payloads are not Drive-backed. Expired but Drive-backed content can remain as last-known Agent copy while expiration stays audit-only.

The practical rule is: Agent decides the plan; the watch executes it; local truth may temporarily overlay it only when waiting for Agent would make the face unsafe, stale, or materially misleading.

The full-screen Agent Face app view must use the same final `WatchFaceDecisionSelector` result as the WFF center and complications. It may use the large dynamic layout only for the selected visible dynamic state; hidden local/Agent candidates are audit evidence, not alternate app-screen truth. The app view must render selected `WatchFaceCenterText` lines from the final presentation for both normal Drive and dynamic takeovers, so explicit `watchface_lines` or curated local diagnostic footers shown on the WFF center cannot be replaced by fallback payload headline/message copy or raw dynamic state copy on the app screen. The detail screen must also respect Wear's normal display timeout; it must not hold `FLAG_KEEP_SCREEN_ON` or call `setTurnScreenOn(true)` as part of the 16-hour battery profile. Sync Drive and the recorder toggle must remain reachable on dynamic screens, and the detail status should expose compact root/dynamic priority plus companion-provided or deterministic auto feedback-key lines so companion feedback can identify the exact decision.

## Priority Scale

All dynamic takeover priorities are integers from 1 to 100. The score means "how strongly should this replace the normal 3-4 line center right now?"

| Priority | Meaning | Expected behavior |
| --- | --- | --- |
| 1 | Background/debug context | Audit only; never worth a takeover. |
| 10 | Nice-to-know | Can be normal Drive copy, but should not interrupt protected local safety/body overlays. |
| 25 | Soft reminder | Useful if the watch is otherwise calm; loses to almost any fresh local signal. |
| 50 | Normal actionable context | Good Agent prompt when health and delivery are normal. |
| 64 | Mild local body attention | Current local baseline for HR 100+ at rest. Fresh Agent above 64 can override it. |
| 74 | Warning gate | Local body threshold for stronger local candidates; routine upload/backlog state is still audit-only. |
| 80 | Important external context | Beats mild HR/HRV attention, loses to HR 110, critical HR, and biking/exercise HR. |
| 90 | Urgent act-now context | Ties lose to local. HR 110 is also 90, so an external context needs 91+ to beat it. |
| 100 | Emergency/critical external context | Highest Agent score, but still loses to mic/recorder recovery, biking/exercise HR, critical HR, and low-battery safety. Stress-only context is not protected. |

Agent priority is freshness-adjusted. Root payload `priority` and `dynamic_face.priority` are full strength for 10 minutes after payload `updated_at_ms` by default, then decay by 12 points per hour. Agent can override this with root or dynamic `priority_fresh_for_ms` and `priority_decay_per_hour` when an hourly item should stay relevant or a short-lived alert should decay faster, but the fresh window is capped at 4 hours and effective decay is never allowed below 1 point per hour, so old companion copy cannot remain full-strength indefinitely. If `updated_at_ms` is missing on a Drive-synced payload, ClawHark uses the Drive sync marker time as a fallback freshness anchor and exports `agent_face_updated_at_source=drive_sync_marker`; Agent should still send `updated_at_ms` so decisions age from the companion's semantic production time rather than the watch's sync time. Small future clock skew up to 5 minutes is treated as fresh; larger future skew is treated as a timestamp fault and decays by the excess skew after the active freshness window, so a bad companion clock cannot preserve a high-priority takeover indefinitely even when Agent requested a long fresh window.

## Normal Drive Center

Normal mode is Drive-first. Agent should write `ClawHark/agent_face.json`; the watch syncs it roughly every 30 minutes in the default all-day battery profile, manual sync/upload actions can force an immediate refresh, and the local copy is stored at `files/status/agent_face.json`.

Drive-backed backgrounds are optional and never bundled in the app. If the payload sets `background_image`, the watch downloads that `png`/`jpg`/`jpeg` file from the same `ClawHark/` Drive folder, validates the file name, byte size, and bitmap dimensions, then caches it as `files/status/agent_face_background` with `files/status/agent_face_background.meta.json`. Later syncs compare Drive file id plus `modifiedTime` first and skip the media download when unchanged. If the same requested Drive image has a valid local cache, transient refresh failures keep that cached image; invalid, unsupported, missing, or disabled images clear the cache and fall back to the neutral black background. The WFF face renders the cached Drive image through the app-backed full-screen `PHOTO_IMAGE` complication behind the normal black/scrim layers.

Preferred payload shape:

```json
{
  "updated_at_ms": 1779000000000,
  "expires_at_ms": 1779003600000,
  "headline": "Focus",
  "message": "Choose the next concrete action.",
  "mode": "mindful",
  "priority": "normal",
  "priority_reason": "Normal planning prompt",
  "feedback_key": "focus-2026-05-22-am",
  "priority_fresh_for_ms": 3600000,
  "priority_decay_per_hour": 6,
  "cycling_zone_2_low_bpm": 125,
  "cycling_zone_2_high_bpm": 145,
  "watchface_lines": [
    "Focus",
    "Choose the next action",
    "Review the next step",
    "Keep the ask explicit"
  ],
  "items": [
    {"kind": "reminder", "text": "Review the next step"}
  ]
}
```

Rules:

- Four short `watchface_lines` are ideal.
- Three distinct nonblank lines are the minimum for normal Agent center copy.
- Case-only duplicates do not count.
- `watchface_lines` can be an array or newline-separated string.
- Nested `watchface`, `watch_face`, or `watchFace` can be an array, newline string, or object with `lines`.
- If no explicit lines exist, the renderer can derive lines from Drive `headline`, wrapped `message`, and up to three `items`.
- Missing, unparsable, local-only, or too-short content must not pad with local metadata. It falls through to health/vitals status. Expired Drive-backed lines may remain visible as last-known Agent copy while expiration stays audit-only.
- Do not use this surface for operational chatter such as `uploading`, `recently uploaded`, routine Drive sync, normal backlog, or recorder bookkeeping. Mic/recorder recovery and protected activity/safety overlays may interrupt; Drive/upload failures, health upload failures/partial states, and severe backlog belong in audit evidence and Agent update bundles rather than routine center copy.
- App/WFF package install or version mismatch is also allowed to interrupt because the face may otherwise be stale or using the wrong renderer.
- When a valid normal Drive payload has a higher effective root priority than a non-protected local candidate, it can remain the visible center even though the local candidate is logged. This applies to generic focus/reminder copy as well as weather/commute copy. Protected local modes and recorder/mic warnings still win; routine upload/backlog state remains audit-only.
- Biking Zone 2 defaults to `120-140`, but Agent may tune it per user/session with root `cycling_zone_2_low_bpm` and `cycling_zone_2_high_bpm` fields. Both fields are required together, each must be an integer BPM in `80..220`, and the high bound must be at least `5` bpm above the low bound. The tuned target affects the deterministic local `biking_hr` face and audit signature; it never weakens mic, upload, critical HR, or protected local safety rules.
- The WFF center body receives one autosized newline block. Do not reintroduce `Tap for ClawHark`, `Open app`, `ClawHark live`, or local prompt filler.

Audit fields:

- `agent_face_drive_backed`
- `agent_face_watchface_lines`
- `agent_face_visible_watchface_lines`
- `agent_face_visible_watchface_line_count`
- `agent_face_headline`
- `agent_face_message`
- `agent_face_priority_fresh_for_ms` effective freshness window after the 4-hour cap
- `agent_face_priority_requested_fresh_for_ms` when Agent requested a longer-than-cap freshness window
- `agent_face_priority_decay_per_hour`
- `agent_face_priority_reason`
- `agent_face_feedback_key`
- `agent_face_cycling_zone_2_low_bpm`
- `agent_face_cycling_zone_2_high_bpm`
- `agent_face_items`

## Agent Dynamic Context

Use `dynamic_face` when Agent has timely external context the watch cannot infer by itself: rain near departure, leave-now windows, appointment risk, or a short attention message.

Example rain/commute payload:

```json
{
  "updated_at_ms": 1779000000000,
  "expires_at_ms": 1779003600000,
  "headline": "Bring umbrella",
  "message": "Rain starts near the commute.",
  "mode": "weather",
  "watchface_lines": [
    "Bring umbrella",
    "Rain starts soon",
    "Leave with shell",
    "Check train before 07:40"
  ],
  "dynamic_face": {
    "mode": "weather",
    "large_text": "RAIN",
    "headline": "Rain by commute",
    "message": "Take the umbrella before leaving.",
    "priority": 80,
    "priority_reason": "Rain overlaps commute window",
    "feedback_key": "weather-commute-2026-05-22-am",
    "starts_at_ms": 1779000000000,
    "expires_at_ms": 1779003600000,
    "accent_color": "#7EC8FF",
    "background_color": "#03111C",
    "watchface_lines": [
      "RAIN",
      "Rain by commute",
      "Take umbrella",
      "Leave by 07:40"
    ],
    "evidence": [
      "Rain starts near departure",
      "Commute window overlaps rain"
    ]
  }
}
```

Supported dynamic fields:

| Field | Meaning |
| --- | --- |
| `mode` | Context name. Common values: `weather`, `rain`, `commute`, `attention`; rendered/audited as `agent_<mode>`. |
| `large_text` | Glance token such as `RAIN`, `LEAVE`, or `CALL`. |
| `headline` | Short reason for the takeover. |
| `message` | One compact instruction. |
| `priority` | 1-100 importance score using the scale above. Ties lose to local data. |
| `priority_fresh_for_ms` | Optional non-negative milliseconds before freshness decay starts. Default is 10 minutes. |
| `priority_decay_per_hour` | Optional non-negative priority points removed per hour after the fresh window. Default is 12; effective decay is clamped to at least 1. |
| `priority_reason` | Optional short reason for audit and Agent feedback learning. |
| `feedback_key` | Optional stable ID that Agent can use to connect later user feedback to the priority decision. |
| `starts_at_ms`, `expires_at_ms` | Optional non-negative integer Unix epoch milliseconds. Invalid values are payload errors; valid future/expired windows suppress takeover. |
| `takeover` | Defaults true. False keeps normal Drive mode. |
| `minimal` | Optional compact rendering hint. |
| `metric_scale` | Optional finite scale, clamped by renderer. |
| `accent_color`, `background_color` | Optional hex colors. |
| `watchface_lines` | Exact 3-4 line center copy for the dynamic takeover. Include `large_text` as line one when exact center copy matters. |
| `evidence` | 1-3 short audit reasons. |

Root payloads and `dynamic_face` accept camelCase priority metadata aliases (`priorityFreshForMs`, `priorityDecayPerHour`, `priorityReason`, `feedbackKey`, `priorityFeedbackKey`); `dynamic_face` also accepts `dynamicFace`, `largeText`, and the matching time/color aliases. Use one spelling for each logical field; duplicate alias spellings such as `priority_fresh_for_ms` plus `priorityFreshForMs` are rejected by the helper and the watch parser so precedence cannot hide a companion payload conflict. String priority aliases are supported for compact Agent payloads: `debug` / `audit` = 1, `background` / `info` / `nice_to_know` / `fyi` = 10, `low` / `soft` = 25, `normal` / `medium` = 50, `high` = 70, `important` = 80, `urgent` = 90, and `critical` / `emergency` = 100. Numeric priorities must be integers and are clamped to the same 1-100 scale. Missing priorities use the normal Agent default priority of 50, but fractional or non-finite numbers, unknown labels, booleans, objects, and other malformed priority values are rejected as payload errors by both the helper and the watch parser. Effective Agent priorities below 25 never become dynamic takeovers; they stay normal Drive/audit context and report `priority_below_takeover_threshold` when an explicit dynamic context was otherwise eligible.

Dynamic Agent takeovers must produce at least three distinct visible lines using `large_text`, `headline`, `message`, `watchface_lines`, `evidence`, or root `items`. Otherwise the takeover is rejected and normal selection continues. The bundled `skills/clawhark-watch/scripts/agent_face_payload.py` helper enforces the same distinct-line minimum for `dynamic_face` and `dynamicFace`, rejects duplicate alias spellings, rejects malformed root or dynamic priority values, rejects negative freshness/timestamp values and non-finite numeric hints, rejects malformed payload structure such as non-object `dynamic_face`, non-array `items`, blank item strings, object items without nonblank `text`, or non-object/non-string item entries, canonicalizes valid numeric strings to JSON numbers and takeover/minimal strings to booleans, de-duplicates case-only repeats, and fills missing dynamic `watchface_lines` from dynamic-specific payload copy before falling back to root Drive lines, so sparse or malformed dynamic payloads fail before they reach the watch. Run `python3 skills/clawhark-watch/scripts/agent_face_payload.py --print-contract` when the companion needs a machine-readable priority scale, freshness defaults, and `agent_face_priority_feedback_events` schema. For final Agent-controlled field payloads, run `python3 skills/clawhark-watch/scripts/agent_payload_contract.py --file agent_face.json --strict`; it adds the stricter acceptance contract that payloads must declare `decision_authority=Agent`, `watch_role=executor_only`, `control_plane=Drive`, `executor_boundary=execute_agent_with_jit_overlay_and_safety_feedback`, `payload_schema_version=1`, `decision_id`, `decision_epoch_ms`, bounded `expires_at_ms`, canonical `payload_fingerprint`, explicit root center lines, stable feedback keys, and priority reasons. The final field protocol also emits `expected_priority_feedback`, which mirrors the Watch5 priority-learning analyzer preset and proves each required root/dynamic feedback key, target/outcome, competitor source, and exact event string is backed by a matching Drive payload. If an ambiguous or malformed Drive payload still reaches the watch, the runtime parser treats duplicate aliases, conflicting Agent authority metadata, invalid payload fingerprints, malformed root or dynamic priority fields, malformed root or dynamic timing/decay/metric numeric fields, non-object `dynamic_face` / `dynamicFace`, non-array `items`, blank item strings, non-object/non-string item entries, and malformed `takeover` / `minimal` values as a payload error, then the normal Drive center falls through instead of preserving stale Agent copy; service sync failures request an immediate complication refresh and write `agent-face-sync-failed` into the bridge, and the Agent Face detail `Sync Drive` failure path also requests a complication refresh before rendering the fallback.

Legacy root-level weather/commute keyword takeovers use the same priority parser as `dynamic_face` and the same `updated_at_ms` freshness decay, including root `priority_fresh_for_ms` and `priority_decay_per_hour` overrides, with Drive sync time as a fallback only when that timestamp is absent. They read takeover intent from root mode/headline/message/items, still require a Drive headline and at least three distinct visible Drive lines, can use `watchface_lines` as visible evidence once intent is established, and never invent local filler copy. Root `priority:"high"`, `"urgent"`, `"critical"`, or integer strings can still produce a takeover when no explicit `dynamic_face` is present; root commute context below effective priority 70 stays normal Drive copy. Normal Drive/Agent summary range and warning state also use the effective decayed root priority, so root `priority:"80"`, `urgent`, or `"90"` works without explicit `dynamic_face`, and stale hourly AI copy fades out of warning styling unless Agent explicitly gave it a longer fresh window within the 4-hour cap.

Priority audit fields written to Drive/latest include `agent_face_decision_signature`, `agent_face_decision_signature_version`, root payload `agent_face_priority`, `agent_face_priority_base`, `agent_face_effective_priority`, `agent_face_priority_age_ms`, effective `agent_face_priority_fresh_for_ms`, optional over-cap `agent_face_priority_requested_fresh_for_ms`, effective `agent_face_priority_decay_per_hour`, optional `agent_face_priority_requested_decay_per_hour` when Agent requested a sub-minimum decay, optional `agent_face_priority_reason`, optional `agent_face_feedback_key`, optional `agent_face_updated_at_source`, optional `agent_face_priority_future_skew_ms`, and optional `agent_face_priority_timestamp_fault`, so normal Drive copy without explicit `dynamic_face` is learnable too. `agent_face_decision_signature` is the stable correlation key for later AI companion feedback; it captures the compact priority/selection/visible-line decision without wall-clock churn, including raw requested freshness/decay overrides when present so auto feedback keys distinguish over-cap or sub-floor tuning attempts even when effective cap/floor values are unchanged, while `feedback_key` names Agent's semantic prompt or experiment. `agent_face_priority_feedback_schema_version` and `agent_face_priority_feedback_events` also provide structured root/dynamic outcome records keyed by `feedback_key`; when Agent omits an explicit key, evaluated Drive-backed root/dynamic decisions emit deterministic `auto-root-*` / `auto-dynamic_context-*` keys with `feedback_key_source=auto_decision_signature` and `feedback_key_generated=true`. Each event is self-contained with target mode, effective/base priority, selected/candidate booleans, visible-line count, minimum visible lines, takeover threshold, effective decay, optional age/freshness/requested-freshness/requested-decay/reason/margin/competitor/protected fields, and embedded decision signature/version. The post-soak `analyze_war_logs.py --json` output aggregates those records under `priority_feedback` both globally and as per-feedback-key `feedback_key_summaries`, with target/outcome counts, reasons, competing modes/sources, priority margins, effective/requested freshness-window summaries, effective/requested decay summaries, exact event patterns, selected/candidate counts, protected/unprotected competitor counts, auto-vs-companion feedback-key counts, latest decision signature sample, and decision-signature version. Use `--require-priority-feedback`, `--require-priority-feedback-signatures`, `--require-priority-feedback-freshness`, `--require-priority-feedback-decay`, repeatable `--require-priority-feedback-target`, repeatable `--require-priority-feedback-outcome`, repeatable `--require-priority-feedback-event TARGET:OUTCOME:REASON:COMPETING_MODE:MARGIN[:FEEDBACK_KEY]`, repeatable `--require-priority-feedback-competitor-source`, `--require-priority-feedback-protected-competitor`, `--require-priority-feedback-unprotected-competitor`, `--min-priority-feedback-keys`, `--require-priority-feedback-schema-version`, and `--require-priority-feedback-decision-signature-version` to gate a feedback-keyed field test that must prove selected companion content, normal local-health wins, protected local safety wins, local-tie-wins boundaries, and safety-source preemptions on the current learning contract. For payloads without explicit `dynamic_face`, root selection fields `agent_face_priority_selection_candidate`, `agent_face_priority_selection_selected`, `agent_face_priority_selection_reason`, `agent_face_priority_selection_outcome`, optional `agent_face_priority_selection_mode`, optional `agent_face_priority_selection_margin`, and optional competing mode/priority/source/protected fields explain whether root priority selected normal Drive copy, selected a legacy takeover, beat a non-protected local dynamic candidate as normal Drive, lost to local health, was preempted by safety UI, or failed visible-line eligibility. Visible dynamic events also include optional `dynamic_face_competing_mode`, `dynamic_face_competing_priority`, `dynamic_face_competing_priority_source`, and `dynamic_face_competing_priority_margin` whenever the selected visible dynamic state beat another local/Agent candidate; this covers root weather/commute takeovers as well as explicit `dynamic_face`. Complication insight/latest writes mirror the arbitration with `complication_dynamic_candidate_*`, `complication_dynamic_selected_*`, and optional `complication_dynamic_competing_*` fields; the competing margin is measured against the selected dynamic state, or against the hidden candidate when safety UI preempts it. Explicit context fields include `agent_face_dynamic_context_priority`, `agent_face_dynamic_context_effective_priority`, `agent_face_dynamic_context_min_takeover_priority`, `agent_face_dynamic_context_priority_age_ms`, optional `agent_face_dynamic_context_priority_future_skew_ms`, optional `agent_face_dynamic_context_priority_timestamp_fault`, effective `agent_face_dynamic_context_priority_fresh_for_ms`, optional over-cap `agent_face_dynamic_context_priority_requested_fresh_for_ms`, effective `agent_face_dynamic_context_priority_decay_per_hour`, optional `agent_face_dynamic_context_priority_requested_decay_per_hour`, optional `agent_face_dynamic_context_priority_reason`, optional `agent_face_dynamic_context_feedback_key`, and the selected `dynamic_face_priority*` fields. They also include `agent_face_dynamic_context_active`, `agent_face_dynamic_context_eligible`, `agent_face_dynamic_context_eligibility_reason`, `agent_face_dynamic_context_visible_line_count`, `agent_face_dynamic_context_min_visible_lines`, `agent_face_dynamic_context_candidate`, `agent_face_dynamic_context_selected`, `agent_face_dynamic_context_selection_reason`, compact `agent_face_dynamic_context_selection_outcome`, optional `agent_face_dynamic_context_priority_margin`, and competing local or safety mode/priority/source/protected fields when local data wins, when safety UI preempts Agent, or when Agent wins over a lower-priority local signal. Inactive payloads name the exact blocker (`payload_expired`, `takeover_false`, `starts_in_future`, or `context_expired`). An active payload that fails the three-line requirement reports `agent_face_dynamic_context_selection_reason=ineligible_insufficient_visible_lines`, so Agent can add exact center copy instead of raising priority; an active, eligible payload below the threshold reports `priority_below_takeover_threshold`, so Agent can distinguish "not important enough" from "copy was malformed." `agent_face_dynamic_context_competing_protected` and compact feedback-event `competing_protected` explicitly mark protected local or safety wins, including cycling/exercise HR, critical HR, low-battery safety, and recorder/mic safety surfaces that preempt by policy. `agent_face_dynamic_context_priority_margin` is competing local or safety priority minus effective Agent priority when a competitor exists: positive means Agent was short, negative means Agent cleared the numeric threshold while a lower-priority competitor remained audit evidence, and zero means selected/tied/equal-priority preempted or no competitor. Future-skew fields let Agent distinguish "priority too high" from "companion timestamp is wrong," while `agent_face_updated_at_source=drive_sync_marker` tells Agent it omitted a semantic production timestamp. Root and dynamic `feedback_key` fields let Agent connect later companion feedback to the exact priority decision. Agent should use those fields plus later user feedback to tune future priorities instead of hardcoding every scenario.

Dynamic-face and complication-insight JSONL emission key off the visible presentation, hidden candidate/selection/competitor decision, and compact Agent Face audit signature. If a safety surface such as `mic_restarting` or `recorder_stopped` keeps the visible dynamic mode at `normal`, a changed hidden Agent candidate still emits a fresh audit record instead of waiting for the normal one-minute stable interval. Normal Drive presentation signature is included too, so unchanged Drive center lines still emit when root priority changes the effective range/warning state. Rejected explicit `dynamic_face` audit changes such as priority below threshold, eligibility, reason, or feedback key also emit even when visible Drive copy is unchanged.

## Faster Delivery Through The Phone

The watch's own Drive check runs about every 30 minutes to protect its battery. The phone companion removes that wait without a backend: with **Instant watch face updates** on, the phone asks Drive about `agent_face.json` once a minute (file id, checksum and modified time only) and, when a new version appears, sends the watch a refresh request over the Wear Data Layer. The watch then downloads and validates the payload through exactly the same path as its periodic sync, so nothing about the contract or its safety checks changes. If the watch is out of range the phone retries each minute until it answers. A 15-minute background check covers the case where Android stops the phone's watcher.

## Face Layout

The Watch Face Format face has three bands: the time at the top, one text block that owns everything beneath it (a title line plus up to eight auto-sized body lines), and a single small line at the very bottom with heart rate on the left, battery in the centre and stress on the right. When health sensing is turned off the heart rate and stress providers return no data, so those two labels disappear and only the battery percentage remains (shown as `LOW n%` when the system reports low battery).

## Local Dynamic Modes

Local modes are selected from current watch data. They can completely change the face when that is more useful than normal text.

| Mode family | Trigger idea | Visible behavior | Key audit fields |
| --- | --- | --- | --- |
| `biking_hr` / exercise HR | Current activity/exercise indicates biking or exercise, or fresh movement rates infer cycling-like movement | Biking shows a Zone 2 coaching surface such as `Z1 118`, `Move up to Z2`, `Target Z2 120-140`; Drive can tune the target via `cycling_zone_2_low_bpm` / `cycling_zone_2_high_bpm`, otherwise the default remains `120-140`. If HR is missing, explicit biking still shows `Z2 --`, the target, and one HR diagnostic such as `Sensor HR waiting`. Biking/cycling state changes remain valid for a longer ride window so Zone 2 mode does not disappear mid-ride. Inferred cycling requires fresh accepted HR, fast distance, low-step or energy corroboration, and no fresh walking/running/still contradiction; daily metric-derived rates stay fresh across the 15-minute battery cadence so Zone 2 does not flap between sparse callbacks. Other exercise shows exercise label plus HR. | `activity_state`, `exercise_type`, `movement_*`, `heart_rate_presentation_*`, `agent_face_cycling_zone_2_*`, `dynamic_face_evidence` |
| `movement_hr` | Fresh ordinary movement plus accepted HR | Minimal HR face with the classified movement label (`Walking`, `Active`, or another specific mode) rather than generic `MOVE`; HR 100-109 uses mild priority 64 so important Agent context can still win, while HR 110+ uses high local priority. Summary-only wrist motion and generic `USER_ACTIVITY_ACTIVE` without rates are audit-only and fall back to ordinary HR/stress handling. | `movement_*`, `heart_rate_bpm`, `dynamic_face_priority`, competing priority fields |
| `heart_rate_*` | Fresh accepted display HR reaches attention thresholds, including 100+ and stronger 110+ / 120+ bands | Larger HR-focused face, increasing metric scale for higher HR | `heart_rate_bpm`, `heart_rate_presentation_fresh_bpm`, `heart_rate_source`, `heart_rate_accuracy` |
| `stress_high` / `stress_elevated` | Fresh displayable stress with enough confidence and no display blockers | Stress headline, compact vitals, confidence/alignment, and action line; ordinary movement/exercise suppresses stress presentation and routes biking to Zone 2 coaching instead | `stress_score`, `stress_confidence`, `stress_display_blockers`, `stress_primary_driver`, `stress_signal` |
| `stress_mixed_hrv_high` / `stress_mixed_hr_high` | HR and HRV disagree but stress remains displayable | Scores 55-74 stay caution-priority; scores 75+ keep mixed copy and high-stress priority for audit/arbitration, but stress-only context is not protected from Agent | `stress_signal_alignment`, `stress_signal_badge`, `stress_signal_skew_ms` |
| `hrv_recent_drop` / `hrv_suppressed` | Fresh accepted RMSSD drop or suppressed HRV context | HRV attention face when quality and freshness allow | `hrv_rmssd_ms`, `hrv_quality`, `hrv_recent_drop_pct`, `hrv_sample_quality` |
| `hr_hrv_strain` | HR rises and HRV drops together before mature baselines | `STRAIN` style observational takeover | `heart_rate_recent_rise_bpm`, `hrv_recent_drop_pct`, signal skew/alignment fields |
| `battery_low` | Low battery warning while recording | Low battery can interrupt; high drain is logged through battery telemetry and audit fields but does not fill the center, add a visible line, or boost visible severity | `battery_level`, `battery_drain_percent_per_hour`, `recording` |
| Recorder/mic states | Recorder disabled, stopped, inactive, restart in flight, or silenced by Android | Four-line recovery state, not app-open copy | `recorder_enabled`, `recording`, `mic_hardware_active`, `mic_silenced_by_system`, `mic_session_*`, `audio_read_restart_in_flight` |
| App/WFF mismatch | App version is known and the face package is missing or version-misaligned | Install/reinstall instruction before normal Drive or local health copy | `app_version_*`, `watchface_package_installed`, `watchface_version_*`, `watchface_version_aligned` |

### HR Rules

- Waiting HR is `HR --`, never `0 bpm`.
- Accepted HR JSON can keep raw finite BPM, but visible surfaces use the shared rounded display BPM.
- Dynamic HR thresholds use the same rounded display BPM as the top-left HR complication.
- Cycling/biking mode is optimized for Zone 2 rides. It uses rounded display BPM and currently treats `120-140` as the target Zone 2 band: below target shows `Z1 <bpm>` / `Move up to Z2`, target shows `Z2 <bpm>` / `Hold Z2`, and above target shows tempo/threshold/peak guidance to ease back down. Biking and cycling activity are treated as long-lived state-change contexts, not one short freshness sample, so the face keeps Zone 2 coaching through normal long rides unless a newer non-biking activity state arrives or the long-ride window expires. When activity labels miss a ride, fresh distance of at least 120 m/min, fresh accepted HR at least 90 bpm, and low-step or calorie corroboration can infer cycling; inferred cycling is audit-labeled `Cycling inferred`, suppresses stress presentation, ignores stale contradictory activity labels, and does not show `Z2 --` without fresh HR.
- Fresh rejected HR diagnostics can show `No contact`, `HR low accuracy`, `HR artifact`, `HR timestamp`, `HR invalid`, `HR permission`, `Off wrist`, or `Sensor HR fail`.
- Accepted HR must be source-provenance gated. A plausible BPM without a usable timestamp/source is not current evidence when HR availability is false. If HR availability is true but the accepted sample lacks `heart_rate_source`, keep the BPM visible and audit the title as `HR source missing`; compact evidence should add `hr_source_missing` rather than silently defaulting it to Health Services.

### HRV Rules

- HRV is best-effort. On Pixel Watch 3, live RMSSD depends on whether Android exposes raw heartbeat events.
- `hrv_available=false` is explicit and should be shown/audited instead of pretending HRV exists.
- Accepted RMSSD must be finite, plausible, fresh, quality-gated, and timestamp-valid.
- Rejected HRV should explain why: waiting for beat events, no raw beats, source missing, low quality, artifact/noisy RR, insufficient clean beats, HR mismatch, timestamp fault, or stale sample.
- Rejected/unavailable current HRV clears accepted RMSSD for visible/stress evidence unless it is only a timestamp rejection protecting a still-fresh accepted window.

### Stress Rules

- Stress is displayed only when `StressDisplayPolicy.displayDecision` says it is displayable.
- Minimum display requirements include fresh timestamp, confidence at least 0.55, no hard display blocker, and enough signal maturity.
- HR-only stress requires accepted HR in both 1-minute and 5-minute rolling windows.
- HRV-only stress requires enough accepted RMSSD windows in both 1-minute and 5-minute summaries.
- Movement/exercise context suppresses false stress. Passive activity labels keep the short movement freshness window, while daily metric-derived steps/distance/calorie rates use the 15-minute battery-profile rate window so stress suppression and cycling inference survive sparse Health Services callbacks without making old activity labels linger.
- Time-offset HR/HRV evidence can be cautious; time-skewed evidence is audit-only.
- Watchface stress copy must keep the actual primary evidence: HR evidence first for HR-primary, RMSSD/HRV evidence first for HRV-primary.

## Battery Policy

The microphone remains continuous unless the user disables the recorder. Battery optimization is allowed only around the capture path:

- Use blocking `AudioRecord` reads to reduce wakeups.
- The default all-day profile uses 10-second blocking reads, 30-minute chunks, 30-minute budgeted recording uploads, 30-minute health/investigation uploads, passive Health Services HR for local takeovers, throttled passive user activity, enabled passive daily movement metrics, 15-minute freshness for derived movement rates, and capability-only continuous health diagnostics unless a specific HRV/health experiment opts in.
- Read frame-aligned PCM bytes directly from `AudioRecord` so the always-on loop does not copy every sample through a `ShortArray` before writing the durable snapshot.
- Preserve every positive read buffer.
- Do not duty-cycle the mic.
- Do not drop quiet chunks.
- Use voice activity only for telemetry and mic-health diagnostics.
- Spool delivered PCM directly into a durable local WAV snapshot and encode/upload outside the active read loop.
- Encode/upload off the active read loop.
- Serialize encode/upload work to avoid overlapping CPU/network spikes.
- If AAC fails, preserve raw WAV fallback.

Measured battery data comes from bridge fields:

- `battery_level`
- `battery_charging`
- `battery_window_start_ms`
- `battery_drain_percent`
- `battery_drain_percent_per_hour`
- `battery_current_now_ua`
- `battery_current_average_ua`
- `battery_charge_counter_uah`
- `battery_energy_counter_nwh`
- `battery_voltage_mv`
- `battery_temperature_c`

Low drain while `mic_hardware_active=false`, `mic_silenced_by_system=true`, stale Drive, or abnormal upload backlog is a failure, not a battery success. For the default mic-first profile, missing live HR is acceptable only when the runtime battery profile proves passive/continuous health tracking was intentionally disabled.

## Recorder Setting

The recorder is enabled by default. Users can disable it in:

- Main app: `Disable recorder` / `Enable recorder`
- Agent detail screen: the same control directly below `Sync Drive`; the detail screen uses the normal Wear display timeout, must not keep the screen awake, keeps both controls reachable on dynamic takeovers, and shows priority/feedback-key audit lines for companion feedback, including auto-generated decision keys when Agent omitted explicit keys

When disabled, boot receivers, watchface ensure paths, complication ensure paths, and mic re-arm activities must not restart the recorder. When enabled, the watchface and app-backed complications are part of the always-on recovery loop and should re-ensure the foreground service.

## WFF Rendering Contract

Pixel Watch 3 uses the WFF package `ai.etti.clawhark.face`.

Expected WFF composition:

- Time from platform WFF data.
- Battery from platform WFF data.
- Top-left HR from `HeartRateComplicationService`.
- Center from `RecordingComplicationService`.
- Center text is one newline block, up to four visible lines.
- App-backed complication providers must not attach tap/open-app actions.
- The face must not show static `ClawHark live`, `Open app`, `Tap for ClawHark`, or local prompt filler.
- The selected watchface is operational: its app-backed providers and fallback renderer help keep the recorder alive unless the recorder setting is disabled.

The app-rendered fallback face uses the same `WatchFaceCenterText` presentation model for debug parity.

## Verification

Use this after any dynamic face, health, recorder, or WFF change:

```bash
./gradlew testDebugUnitTest assembleDebug --console=plain
```

On a connected watch:

```bash
SERIAL="$(adb devices | awk '/device$/{print $1; exit}')"

adb -s "$SERIAL" install -r app/build/outputs/apk/debug/app-debug.apk
adb -s "$SERIAL" install -r watchface/build/outputs/apk/debug/watchface-debug.apk
adb -s "$SERIAL" shell pm grant ai.etti.clawhark android.permission.RECORD_AUDIO || true
adb -s "$SERIAL" shell pm grant ai.etti.clawhark android.permission.BODY_SENSORS || true
adb -s "$SERIAL" shell pm grant ai.etti.clawhark android.permission.ACTIVITY_RECOGNITION || true
adb -s "$SERIAL" shell am start -n ai.etti.clawhark/.MainActivity
```

Then collect:

```bash
adb -s "$SERIAL" shell pm list packages | grep -E 'ai\.etti\.clawhark|com\.example\.legacyrecorder'
adb -s "$SERIAL" shell dumpsys package ai.etti.clawhark | grep -E 'versionName|RecordingComplicationService'
adb -s "$SERIAL" shell dumpsys package ai.etti.clawhark.face | grep -E 'versionName'
adb -s "$SERIAL" shell "run-as ai.etti.clawhark cat files/status/clawhark_status.json"
adb -s "$SERIAL" shell "run-as ai.etti.clawhark cat files/status/health_latest.json"
adb -s "$SERIAL" shell "run-as ai.etti.clawhark tail -n 120 files/logs/clawhark.log"
adb -s "$SERIAL" shell dumpsys audio | grep -A8 -B4 -E 'ai\.etti\.clawhark|source client=MIC|silenced'
```

For Watch5 Pro deployment readiness, run the consolidated verifier after building:

```bash
skills/clawhark-watch/scripts/watch5_pro_predeploy.sh --serial "$SERIAL" --install
```

It checks the Samsung SDK AAR filename and Sensor SDK class contents, app/watchface APKs, package state, selected WFF state from `dumpsys wallpaper`, runtime grants, stale duplicate package, bridge mic truth, health latest Samsung/HR fields, `dumpsys audio`, and saves a screenshot for visual inspection. With `--install`, it requests `ai.etti.clawhark.face` through Wear `DEBUG_SURFACE` after installing the WFF package. In strict device mode, an installed app must expose readable `clawhark_status.json` and `health_latest.json`, the selected face must not point at a different non-WFF package, and screenshot capture must produce valid PNG image bytes. Samsung may report the selected WFF through `com.samsung.wear.watchface.runtime/...DeclarativeWatchFaceRuntime*`; accept that only with ClawHark WFF install/alignment proof plus screenshot proof. Missing `RECORD_AUDIO` or core HR permission fails because the mic or live HR cannot be trusted; missing notification, passive/background health, activity recognition, or Samsung advanced sensor grants is reported as a warning so optional HRV/EDA/movement gaps are visible before field testing. When Samsung Health Platform is disconnected, health latest should include `samsung_health_connection_error_name` and `samsung_health_connection_resolution_available` so a missing Platform app is distinguishable from an old Platform app.

Acceptance checks:

- Only `ai.etti.clawhark` is installed as the recorder package.
- `ai.etti.clawhark.face` is installed and selected for WFF validation; Samsung generic WFF runtime selection requires ClawHark package/alignment plus screenshot proof.
- Battery is visible.
- HR is not stuck at `0 bpm`; waiting is `HR --` or a diagnostic.
- `recording=true`, `mic_hardware_active=true`, and `mic_silenced_by_system=false` when recording should be healthy.
- `dumpsys audio` shows ClawHark's own MIC session unsilenced.
- Normal center shows 3-4 Drive-backed lines from `agent_face.json`.
- Biking center shows Zone 2 coaching; other exercise center shows time plus HR.
- Fresh warning-grade HR/stress/HRV/low-battery states can replace normal copy only through normal priority arbitration or protected safety rules; ordinary movement suppresses stress presentation, high battery drain remains audit-only, biking routes to Zone 2 coaching, and other exercise remains HR-only.
- Routine upload/backlog state stays audit-only and does not become primary center copy.
- Drive JSONL includes `dynamic_face_*`, `complication_*`, `agent_face_*`, and health evidence explaining the selected state.

## Test Coverage Map

Relevant JVM tests include:

- `DynamicFaceRulesTest` for local health, Agent, weather, battery, and priority selection.
- `WatchFaceStatusPresentationTest` for center copy, Drive minimum line rules, biking HR, stress, and fallback behavior.
- `AgentFacePayloadTest` and `AgentFaceStoreTest` for Drive payload parsing and Drive-backed marking.
- `DynamicFaceEventTest`, `ComplicationInsightEventTest`, and `AgentFaceAuditFieldsTest` for Drive audit fields.
- `NotificationTextPolicyTest` for multi-hour notification phrase stability.
- `RecorderConfigurationTest` for static contracts that protect recorder, watchface, Drive, and no-loss microphone behavior.

When adding a new dynamic scenario, add or update the pure Kotlin selection/presentation tests first, then verify on Pixel Watch 3 when ADB is available.
