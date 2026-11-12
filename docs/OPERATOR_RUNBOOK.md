# ClawHark Operator Runbook

This is the operational source of truth for ClawHark watch recording, sync, transcription, and recovery.

For choosing new hardware, supported-device expectations, and HRV/stress API tradeoffs, see [Watch Support and Hardware Choice](WATCH_SUPPORT.md). For the dynamic watchface, Drive/Agent payload contract, local HR/HRV/stress/biking/battery rules, and face verification, see [Dynamic Watchface System](DYNAMIC_WATCHFACE.md).

## Invariants

- Real watch package: `ai.etti.clawhark`
- Real app label: `ClawHark`
- Do not leave `com.example.legacyrecorder` installed. It was a stale duplicate package from the May 16 repair.
- Watch recordings are not lost until both Drive and on-device `files/recordings` have been checked.
- Facts about current health come first from `files/status/clawhark_status.json`, then logs.
- Hardware microphone status must be checked as real audio capture, not just service state. Healthy capture requires bridge `recording=true` / `mic_hardware_active=true` plus `dumpsys audio` showing ClawHark's own MIC session as unsilenced. `mic_silenced_by_system=true` means Android has an active session but is not delivering microphone audio; `mic_session_observable=true` with `mic_session_present=false` means Android no longer reports a ClawHark MIC session, so the service must surface the foreground mic re-arm path instead of claiming REC or looping on invisible background restarts. A silenced or missing observable MIC session is a recorder attempt, not healthy recording: bridge `recording=false` is expected, but while the recorder setting is enabled, the face must still show `Mic muted` when `recorder_service_recording`, `audio_record_active`, or `mic_session_present` proves the recorder was trying to use the MIC. `mic_rearm_attempts` and `mic_rearm_in_flight` must be carried through bridge/latest presentation and JSONL evidence so Drive can distinguish an active foreground re-arm from a passive stopped-capture state. A foreground re-arm may write `mic-rearmed` only after `AudioRecord` is actually in `RECORDSTATE_RECORDING`; if creation/start fails, preserve the exact `audio-record-*` failure event for the watchface and Drive audit. If `recorder_enabled=false`, `Recorder off` stays authoritative.
- Once the hardware microphone is active, every positive `AudioRecord.read()` buffer must be encoded and retained for upload. Voice activity detection is telemetry for chunk stats and mic-health diagnostics only; it must not duty-cycle the microphone, drop silence, skip quiet chunks, or gate encoding on `hasVoiceInChunk`. `chunks_without_voice` means no voice was detected in the preserved chunk, not that the chunk was discarded. Battery optimization must preserve that invariant: 10-second blocking reads are allowed to reduce wakeups, read frame-aligned bytes directly from `AudioRecord` to avoid a hot-loop short-to-byte copy, delivered PCM must spool directly into a durable local WAV snapshot during each 30-minute chunk, must not block the `AudioRecord` read loop on AAC encoding or Drive upload, and encoding should stay serialized while Drive upload is interval-throttled so slow Drive or AAC work does not create concurrent CPU/network spikes. Mic-recovery and unexpected-destroy final chunks remain durable but do not bypass the upload interval while the recorder setting is still enabled; explicit stop and manual upload are the paths that force pending-file upload. If AAC encoding fails, keep the captured PCM as a raw 16kHz mono WAV fallback so retry/recovery still has the delivered microphone samples.
- `AudioRecord` startup failures must not sit invisible behind a foreground service notification. Startup failure events write bridge status, request complication refresh, and arm the fast watchdog retry while `recorder_enabled=true`; mic permission failure still refreshes the face but does not repeatedly retry until permission changes.
- Health telemetry for Claudia usage is written to `files/health/pending/*.jsonl`, summarized in `files/status/health_latest.json`, and uploaded to Drive under `ClawHark/YYYY-MM-DD/health/`.
- Drive status evidence includes `drive_account_email` / `drive_account_permission_id` when the OAuth token can read its Drive account identity, plus `drive_account_identity_error_kind` when that lookup is blocked, so “Drive connected?” can be answered from runtime logs instead of guessing which Google account owns the refresh token.
- `RecordingService` is both the microphone recorder and the long-running Health Services collector. Its manifest foreground-service declaration must keep `microphone|health` plus `FOREGROUND_SERVICE_MICROPHONE` and `FOREGROUND_SERVICE_HEALTH`; removing the health type risks future Android 14+ target-SDK failures for HR/activity tracking.
- Health batch filenames preserve the active batch's start timestamp when rotated for upload. Upload passes first rotate active `health_*_active.jsonl` batches, including orphan active batches, and only send rotated `health_*.jsonl` files; unrotated active files and non-health JSONL files remain local. Use `health_last_uploaded_path` / `health_last_failed_path`, or the filename timestamp, not the retry/upload time, when auditing which Drive day folder should contain the samples.
- Health upload status is part of the bridge contract. Check `health_upload_status`, `health_upload_running`, `health_last_uploaded_path`, `health_last_failed_path`, `health_last_upload_completed_ms`, `health_pending_batches`, `health_pending_bytes`, `health_oldest_pending_batch`, and `health_newest_pending_batch`; a `PARTIAL ... failed ...` status means earlier batches uploaded but a later batch is still local for retry.
- Drive operations are serialized process-wide. Health uploads, investigation log uploads, recording uploads, Drive tests, Agent Face JSON syncs, Agent Face background downloads, and UI-initiated Drive actions must wait behind one another instead of refreshing OAuth tokens, searching folders, or uploading files concurrently. This keeps upload evidence durable without creating network/CPU spikes beside the always-on microphone path.
- Health telemetry records low-duty Health Services passive `HEART_RATE_BPM`, throttled passive user activity, passive daily steps/calories/distance when permitted, and permission-independent one-minute accelerometer motion summaries so local high-HR, exercise, biking, movement, HR-only stress decisions, and all-day Drive reconstruction can still beat stale AI context. Passive activity labels keep the short movement freshness window, but derived daily-metric rates stay fresh across the 15-minute battery cadence so cycling inference and movement stress suppression do not flap between sparse callbacks. The default 16-hour profile is mic-first: continuous measure HR, raw HR/heartbeat, Samsung EDA, and raw Samsung PPG are disabled by policy while Samsung `HEART_RATE_CONTINUOUS` is enabled for IBI-derived HRV and raw HR/status/IBI/status evidence is logged on the 1-minute Samsung HRV cadence. Samsung stream diagnostics preserve both normalized `samsung_heart_rate_continuous_at_ms` and the SDK raw timestamp/mode (`samsung_heart_rate_continuous_raw_timestamp`, `samsung_heart_rate_continuous_timestamp_mode`); EDA diagnostics similarly preserve `eda_raw_timestamp` / `eda_timestamp_mode`, so Drive can audit timestamp-unit or stale-sample failures instead of guessing.
- Pixel Watch 3 reports Health Services passive capability names with spaces (`Daily Steps`, `Daily Calories`, `Daily Distance`); code and audits must normalize capability names instead of exact-string matching compact names only.
- HRV is best-effort only: `hrv_rmssd_ms` appears if the device exposes raw heartbeat sensor events and the most recent RR window has enough clean, confidence-gated intervals. The RMSSD window targets about 45 seconds of current beat coverage; older buffered beats must not rescue a current low-confidence or insufficient window. Otherwise the bridge and JSONL stream record HRV as unavailable or rejected. When RMSSD is present, also inspect `hrv_available`, `hrv_quality`, `hrv_sample_quality`, RR counts, low-confidence RR count, window duration, RR-derived mean HR, `hrv_sdnn_ms`, `hrv_pnn50_pct`, and rolling RMSSD fields. RMSSD remains the primary in-the-moment stress input; SDNN, pNN50, and rolling RMSSD summaries are accepted-window diagnostics for Agent/Drive interpretation. If a fresh accepted Health Services HR sample exists and the RR-derived mean HR is in extreme conflict with it, the window is rejected as `hrv_heart_rate_mismatch` with `hrv_rmssd_rejected_reference_heart_rate_bpm` / `hrv_rmssd_rejected_reference_heart_rate_at_ms` / `hrv_rmssd_rejected_reference_heart_rate_source`, and presentation copy should prefer `HRV vs HR <bpm>` or `HRV vs Sensor HR <bpm>` over a generic mismatch line. `hrv_available=false` clears accepted RMSSD/SDNN/pNN50 plus rolling RMSSD latest fields and must not be used as current stress/face evidence. Accepted RMSSD also needs a positive timestamp no more than 5 seconds in the future; low-quality, insufficient RR, raw heartbeat gap, non-monotonic heartbeat, and HR-mismatch current windows are logged as `hrv_rmssd_rejected` and surfaced through `hrv_rmssd_rejected_*`. Missing, future, and out-of-order timestamp attempts are also logged as rejected HRV diagnostics, but they preserve any still-fresh accepted RMSSD because they are not current windows. A raw-sensor gap reset keeps the current valid beat as the next anchor, but a non-monotonic timestamp reset drops the anchor so out-of-order queued beats cannot form a new RR window. A rejected current window clears the accepted `hrv_rmssd_ms`/`hrv_at_ms`, secondary HRV metrics, and rolling RMSSD latest fields while keeping `hrv_available=true` and rejected diagnostics, so current stress/face logic cannot fall back to an older accepted window. Insufficient windows can have no `hrv_rmssd_rejected_ms`, so use reason/counts/quality plus `hrv_rejected_fresh` to audit them. `hrv_rejected_fresh` is diagnostic-based, not reason-only: a fresh rejected RMSSD value, RR counts, quality, window, reference-HR, or previous-window diagnostic must still surface even if an older payload is missing the reason string. They are not current HRV.
- Noisy raw-heartbeat windows are not accepted just because enough clean beats remain. If the newest RR interval is low confidence or an RR artifact, or if more than 25% of the current RR window is low confidence or rejected as artifacts, the window is rejected as `current_low_confidence_rr`, `current_rr_artifact`, `excessive_low_confidence_rr`, or `excessive_rr_artifacts`; this clears current HRV and should surface as `HRV low confidence`, `HRV artifact`, or `HRV noisy <clean>/<raw>` in fallback copy rather than feeding stress. The newest-RR artifact guard must use exact-sample survival through cleaning, because repeated RR values are normal and an earlier equal interval must not rescue a rejected current beat.
- Availability diagnostics are part of the health contract. Check `heart_rate_availability_*`, `passive_heart_rate_availability_*`, `hrv_availability_*`, `daily_metrics_availability_*`, and `passive_activity_availability_*` before treating missing vitals/movement as a device or app failure. Accepted HR, RMSSD, daily metric, and passive activity samples refresh the matching availability diagnostic with the sample timestamp and `sample accepted`, so stale permission/off-body/waiting reasons should not survive after a source resumes; `sample accepted` stays audit-only and must not become `hrv_waiting_reason=sample_accepted` or a current HRV stress driver after a later rejected HRV window clears RMSSD. Primary/passive HR availability diagnostics use a longer freshness window than accepted HR samples because Pixel Watch can report off-wrist or permission state sparsely; do not collapse `UNAVAILABLE_DEVICE_OFF_BODY` to generic `HR unavailable` just because no new HR sample arrived for two minutes. Long-lived HRV availability/capability facts such as `waiting for beat events`, `sensor unavailable`, permission, and off-wrist use the separate HRV availability freshness window; accepted RMSSD still expires on the normal short HRV sample window, and transient registration failures stay short-lived. Fresh primary/passive HR and long-lived HRV availability diagnostics are also stress/no-score evidence: `stress_signal` and `stress_drivers` should choose the most specific available reason and source so Pixel Watch off-wrist, permission, waiting-beat, or no-raw-beat states are visible in Drive even when no score is displayable. On Pixel Watch raw-beat HRV, `hrv_available=false` with `hrv_availability_reason=waiting for beat events` means the raw listener registered but no beat event has arrived yet.
- Android sensor capability snapshots are authoritative for the raw-beat HRV path. If `raw_heart_beat_sensor_available=false`, latest/status and the `health_capabilities` JSONL event must also carry `hrv_available=false`, `hrv_availability_source=android_sensor_manager`, and `hrv_availability_reason=sensor unavailable`, clear accepted RMSSD fields, preserve compact `stress_signal`/`stress_drivers` beyond the accepted-RMSSD freshness window, and render `HRV no raw beats` / `sensor_unavailable` until a later capability snapshot proves a raw beat sensor exists.
- Raw-heartbeat reset diagnostics log the first gap/non-monotonic reset immediately after startup/reset; repeated reset diagnostics are throttled so unstable raw sensors stay auditable without flooding Drive. A reset also clears the accepted-RMSSD emission throttle, so the next rebuilt valid RR window can restore HRV evidence as soon as quality gates pass instead of waiting behind a pre-reset accepted sample.
- Accepted RMSSD must be finite and in the plausible 0-300 ms range before it can update latest HRV, baselines, stress, dynamic face, or complication decisions. Non-finite RMSSD attempts are logged as rejected HRV diagnostics without writing the invalid number to JSON; finite out-of-range attempts are logged as `outside_plausible_range`.
- HRV optional diagnostics are finite and bounded before they reach latest/bridge/Drive JSON: `hrv_quality` must be present and 0-1 for accepted current HRV evidence, `hrv_window_ms` non-negative, RR-derived `hrv_mean_heart_rate_bpm` plausible, `hrv_sdnn_ms` non-negative, and `hrv_pnn50_pct` 0-100. Accepted/rejected HRV evidence also carries `hrv_window_start_ms` / `hrv_window_end_ms` and `hrv_rmssd_rejected_window_start_ms` / `hrv_rmssd_rejected_window_end_ms` when raw-beat timing is available, so Agent can audit the exact RR window instead of inferring it. Invalid diagnostic numbers are omitted from accepted/rejected HRV JSON. Missing, invalid, or low quality is treated as unusable quality, so it cannot train baselines, feed stress, or make the face/complication interrupt. Latest/bridge readers require valid positive integer HRV window timestamps and rejected HR/HRV diagnostic timestamps before they can become fresh face, `stress_signal`, or Drive evidence.
- For rejected HRV, `hrv_rmssd_rejected_at_ms` is the decision timestamp used for freshness. `hrv_rmssd_rejected_sample_at_ms` preserves the raw heartbeat window timestamp when that differs, and out-of-order accepted RMSSD attempts also export `hrv_rmssd_rejected_previous_ms` / `hrv_rmssd_rejected_previous_at_ms` for the protected accepted window.
- Accepted HRV bridge/Drive evidence carries `hrv_source` so Agent can verify that RMSSD came from the raw beat path, and fresh rejected HRV evidence carries `hrv_rmssd_rejected_source`. A fresh accepted-looking RMSSD without source is a provenance fault, surfaces as `HRV source missing`, and logs `hrv_source_missing` instead of becoming current HRV evidence. Latest/status readers keep that source-missing RMSSD only as diagnostic presentation/audit state; accepted-only HRV quality, rolling windows, SDNN/pNN50, baseline updates, stress scoring, and dynamic HRV takeovers stay gated off until source provenance exists. The compact `stress_signal` mirrors usable accepted/rejected provenance as `hrv_source=<token>` and `hrv_rejected_source=<token>` when the accepted or rejected HRV diagnostic is fresh. HRV-vs-HR mismatch diagnostics also add `hrv_rejected_ref_hr=<rounded bpm>` and `hrv_rejected_ref_source=<token>` when a valid reference HR was available, so Agent can explain that the raw-beat RMSSD window disagreed with live sensor HR rather than treating it as generic noisy HRV.
- Timestamp-rejected HRV attempts are not current HRV windows. Missing, future, and out-of-order RMSSD attempts refresh rejected diagnostics but preserve any still-fresh accepted RMSSD until it naturally expires or a true current-window rejection/unavailability clears it. Rejected HRV JSONL carries `clears_accepted_hrv` so Drive can audit which rejected windows actually cleared current HRV evidence.
- Out-of-order HRV protection only protects a real accepted RMSSD window: `hrv_at_ms` is ignored as a previous-window guard unless the paired `hrv_rmssd_ms` is finite and plausible, `hrv_available=true`, `hrv_source` is nonblank, and `hrv_sample_quality` is absent or accepted. Unavailable, source-missing, rejected, low-quality, or otherwise malformed latest HRV state must be replaced by the next valid RMSSD or cleared by the next current rejected window instead of being preserved as accepted HRV.
- Accepted RMSSD keeps rolling 1-minute and 5-minute summaries: `hrv_1m_avg_ms`, `hrv_5m_avg_ms`, `hrv_trend_ms_per_min`, `hrv_1m_samples`, and `hrv_5m_samples`. These are accepted-HRV evidence for stress scoring and Drive audit only when the matching sample counts prove the rolling window exists: 1-minute averages require `*_1m_samples > 0`, 5-minute averages require `*_5m_samples > 0`, and trends require at least 3 samples in the 5-minute window. Missing or zero sample counts make rolling HR/HRV fields malformed/stale audit noise, so they are dropped from stress scoring, `stress_signal`, Drive evidence, watchface evidence, and complication evidence. Latest/status readers and Drive evidence writers also require a current accepted HR/RMSSD sample before accepting `accepted` sample quality, source, rolling averages/trends/counts, HRV quality/window, RR counts, SDNN, pNN50, or RR-derived mean HR; non-accepted sample-quality labels such as rejected or low-quality are kept out of accepted HR/RMSSD evidence and remain separate rejected/unavailable diagnostics when available. Current-window HRV rejection/unavailability clears them; timestamp-rejected HRV attempts preserve them with the protected accepted RMSSD.
- In-the-moment stress is a best-effort signal from recent HR, RMSSD HRV, adaptive baselines, movement/exercise context, and freshness. Always read `stress_confidence` with `stress_score`; watchface and complication surfaces only treat stress as current when `stress_at_ms` is positive, non-future, no more than 2 minutes old, and `stress_confidence >= 0.55`. Use `stress_display_blockers` to see the active display veto (`score_missing`, `timestamp_missing`, `timestamp_future`, `stale`, `confidence_below_0_55`, `producer_displayable_false`, `exercise_context`, `movement_context`, `hr_only_not_sustained`, `hr_only_sparse_short_window`, `hrv_only_not_sustained`, or `hrv_only_sparse_short_window`) instead of inferring it from multiple fields; the context, not-sustained, and sparse-window blockers mean the model intentionally suppressed stress display. Older producer rows may still include explicit `stress_signals_time_skewed` in `stress_display_blockers`, and readers must honor that explicit veto. `stress_model_version`, component scores, weights, maturity factors, `stress_hrv_quality_weight`, `stress_hrv_diagnostic_adjustment`, `stress_signal_alignment`, `stress_signal_confidence_adjustment`, `stress_signal_skew_ms`, `stress_hr_only_fallback`, and `stress_hrv_only_fallback` are the model audit record for the emitted decision. Fresh stress evidence with a known primary driver also carries `stress_insight_title`, `stress_insight_headline`, and `stress_insight_message`, derived from the same policy as the watchface copy, so Drive/Agent can read the user-facing stress explanation directly; when those fields are present in latest/bridge status, the dynamic face and Drive audit events prefer them over recomputing local copy, with local summary derivation only as fallback. Aligned HR/HRV evidence adds a small confidence boost only when the accepted HR and HRV samples are within 45 seconds; mixed HR-vs-HRV evidence reduces confidence. `time_offset` HR/HRV evidence at 45-90 seconds applies a smaller confidence penalty, stays auditable through `stress_signals_time_offset`, and can remain displayable if confidence still passes; `time_skewed` HR/HRV evidence beyond 90 seconds applies a stronger penalty, caps confidence at 0.62, records the gap, and can remain displayable only if the remaining evidence clears the normal gate. If mixed evidence remains displayable, the dynamic face uses `HRV MIX` / `HR MIX` modes instead of a corroborated `stress_high` alarm. Scores 55-74 stay caution-priority; scores 75+ keep mixed copy as high-priority audit evidence, but Agent can still own the face unless a true safety or activity overlay applies. Displayable elevated stress at score 55-74 can use `stress_elevated` when no stronger HR, HRV, movement/exercise, or battery safety mode is active, so corroborated stress below absolute HR attention still reaches the watchface and Drive audit. `stress_signal_skew_ms` is the accepted HR-vs-HRV sample timestamp gap in milliseconds and `stress_signal` mirrors it as `stress_skew_ms=<gap>` when known. `stress_signal_alignment` is limited to `aligned_high`, `aligned_low`, `aligned_moderate`, `mixed_hr_high`, `mixed_hrv_high`, `time_offset`, and `time_skewed`; unknown labels and orphan confidence/skew adjustments are omitted. Bridge consumers require explicit availability flags: HR-only display requires the conservative `hr_only_mature_sustained_signal` driver backed by elevated 1-minute and 5-minute rolling HR, and HRV-only display requires fresh RMSSD with mature baseline, at least 3 recent accepted HRV windows, `hrv_quality >= 0.85`, elevated 1-minute and 5-minute rolling RMSSD stress, no movement/exercise context, and `hrv_only_mature_sustained_signal`. Current-only RMSSD dips stay logged with `hrv_only_not_sustained`. Missing availability flags are treated as false, even if raw values are present.
- Single-signal stress fallback must prove the short window too. HR-only display requires at least 3 accepted HR samples in both the 1-minute and 5-minute windows; HRV-only display requires at least 2 accepted RMSSD windows in the 1-minute window and at least 3 in the 5-minute window. If the 1-minute rolling average exists but is too sparse, the model logs `hr_only_sparse_short_window` or `hrv_only_sparse_short_window`, adds the matching token to `stress_display_blockers`, and keeps the result below watchface/complication display while normal watchface copy says it needs the HR/HRV trend.
- Stress model v10 logs early in-session strain before personal baselines mature: a fresh accepted HR sample at least 12 bpm above a valid 5-minute HR window emits `hr_above_recent_<bpm>bpm`, adds `hr_recent_rise=<bpm>bpm` to compact `stress_signal`, writes `heart_rate_recent_rise_bpm` plus `heart_rate_recent_rise_reference_bpm`, and can render as `HR 104 (+26 vs 5m)` when no mature HR baseline exists. A fresh, quality-gated RMSSD sample with at least 3 accepted windows in the 5-minute RMSSD summary and a drop of at least 20% from `hrv_5m_avg_ms` emits `hrv_below_recent_<pct>pct`, adds `rmssd_recent_drop=<pct>pct` to compact `stress_signal`, writes `hrv_recent_drop_pct` plus `hrv_recent_drop_reference_ms`, and may raise the HRV component score. These scalar fields are present in `health_latest.json`, bridge-derived shared evidence, `stress`, `dynamic_face`, and `complication_insight` Drive events whenever their current accepted sample and rolling reference are fresh enough; they are removed when stale or invalid so Agent can consume magnitudes without parsing string tokens. In app code, derive typed access through `RecentStressEvidenceFields` helpers/extension properties instead of adding more primary-constructor fields to `ClawHarkStatus` or `HealthMetricsLatest`, which are already close to the JVM method-signature limit. These are corroborating signals, not HR-only or HRV-only display shortcuts; single-signal visible stress still requires mature sustained evidence, while fresh HR + HRV corroboration can become displayable when confidence and freshness pass. The separate `heart_rate_rising` face/complication mode is allowed before HR baseline maturity only for stronger rises (`heart_rate_recent_rise_bpm >= 24`) when rounded HR is 92-99 bpm and no fresh movement/exercise context exists. The separate `hrv_recent_drop` face/complication mode is allowed before HRV baseline maturity only for stronger drops (`hrv_recent_drop_pct >= 35`) with usable HRV quality and no fresh movement/exercise context. The paired `hr_hrv_strain` face/complication mode is allowed only while at least one of the HR/HRV baselines is still immature, both stronger signals are fresh together, no movement/exercise context exists, and accepted HR and HRV sample timestamps are within 45 seconds; it stays observational, renders `STRAIN` / `HR up + HRV down` / compact HR rise / compact HRV drop, and logs audit-only `HR/HRV sync Ns` evidence plus `dynamic_face_hr_hrv_signal_skew_ms`, `dynamic_face_hr_hrv_signal_aligned`, `dynamic_face_hr_hrv_signal_max_skew_ms`, `dynamic_face_hr_hrv_baseline_warmup`, baseline mature/sample-count fields, and matching `complication_*` fields. None of these early modes marks stress displayable by itself.
- Time-offset stress is lower-certainty but may remain model-displayable. If HR and quality-gated HRV are 45-90 seconds apart, the model emits `stress_signals_time_offset` and applies a small confidence penalty while keeping the score eligible if confidence still passes. Time-skewed stress is lower-certainty but no longer an automatic model display veto: if accepted sample timestamps are more than 90 seconds apart, the model emits `stress_signals_time_skewed`, caps `stress_confidence` at `0.62`, records `stress_signal_skew_ms`, and relies on the normal confidence/freshness/context gates. Treat explicit legacy `stress_signals_time_skewed` values in `stress_display_blockers` as hard vetoes.
- The current stress producer writes `stress_displayable=false` whenever `stress_display_blockers` is non-empty. Presentation and audit readers still treat non-empty sanitized `stress_display_blockers` and model blockers derived from fresh `stress_drivers` as hard display vetoes, even if an older producer left `stress_displayable=true`; status/bridge readers must freshness-gate model drivers with `stress_at_ms` before using them for blocker derivation or user-facing stress summaries.
- When a fresh stress score is logged but blocked from display, the normal watchface health fallback should name the blocker (`Stress low conf`, `Stress needs HR trend`, `Stress needs HRV trend`, `Stress time gap`, or `Stress suppressed`) instead of calling every blocked score low confidence.
- Bridge/latest-health numeric fields are finite-only, timestamp-coupled, and semantically bounded at read time. Malformed strings, `NaN`, infinite values, impossible accepted HR, accepted HR/RMSSD without valid positive integer sample timestamps, impossible accepted RMSSD, invalid HRV diagnostics, invalid stress component scores, invalid stress weights, out-of-range HRV diagnostic adjustment values, invalid signal confidence adjustments, and invalid signal skew values are treated as missing current evidence; parsed `movement_active`, `activity_state`, and `exercise_type` also require valid positive integer `movement_at_ms`/`activity_at_ms`; `stress_score` must parse as an integer from 0-100, `stress_confidence` must parse as finite 0-1, `stress_at_ms` and `stress_calculated_at_ms` must be positive integer timestamps when present, and `stress_signal_skew_ms` must be a non-negative bounded sample gap. Finite rejected audit values can stay visible for debugging, except `no_sensor_contact` HR rejections where `heart_rate_rejected_bpm` is omitted as a contact artifact; availability diagnostics and rejected passive diagnostics require valid positive integer timestamps before they can become fresh audit evidence; availability flags plus timestamps cannot make bad numeric evidence current.
- Dynamic face state is selected locally from health/activity data plus Agent `agent_face.json` context. Biking becomes the Zone 2 coaching face, and biking detection accepts Health Services names plus common prefixed/cycling aliases such as `EXERCISE_TYPE_BIKING`, `stationary bike`, and `indoor cycling`; if labels miss a ride, fresh accepted HR plus derived movement rates can infer cycling, while stale walking/running/still labels do not block fresh cycling evidence. Agent can provide commute/weather/rain takeovers. Agent dynamic context keeps routine recording/health upload and backlog state as audit evidence so the face is not spent on delivery bookkeeping; enabled-but-stopped recording shows `Recorder stopped` before Drive, health, HRV/stress, or Agent surfaces unless an audio-read restart is already in flight. Protected exercise/cycling, critical HR, and low-battery safety can preempt Agent; stress-only, mixed HR/HRV, and upload/backlog states stay logged for Agent unless they win normal numeric arbitration without hiding a protected surface.
- If Drive/Agent content is missing and the watchface falls back to health/vitals, and in the app/service health summary, the HRV line should explain unavailable or unusable RMSSD when diagnostics exist: `HRV waiting beats`, `HRV permission off`, `HRV no raw beats`, `HRV low quality qNN%`, `HRV q missing`, `HRV q invalid`, `HRV building clean/raw`, `HRV reset`, or `HRV stale`. Fresh rejected-window counts or quality diagnostics should still show `HRV building clean/raw`, `HRV low quality qNN%`, or `HRV q invalid` even if the producer omitted `hrv_rmssd_rejected_reason`.
- The same fallback and exercise HR-only and biking Zone 2 surfaces should explain missing HR when availability diagnostics exist: `HR permission off` or `HR off wrist` before generic waiting/unavailable text. They must consider both `heart_rate_availability_*` and `passive_heart_rate_availability_*`, because Pixel Watch 3 can report a fresher/more specific off-wrist or permission diagnostic through the passive Health Services path while the primary HR availability reason is generic. Fresh permission/off-wrist diagnostics from either source may override generic `HR waiting` even while another HR source reports available but has not produced a fresh accepted BPM; raw `Sensor.TYPE_HEART_RATE` waiting/unavailable/failure diagnostics are fallback-only and must not hide generic measure/passive waiting in that mixed state. Fresh rejected-HR diagnostics should also surface there; `no_sensor_contact` is reason-only and should not expose a rejected BPM, while older/partial payloads with a fresh finite `heart_rate_rejected_bpm` but no `heart_rate_rejected_reason` should show generic `HR rejected` / `HR rejected` title rather than `HR waiting`. The top-left HR complication should use matching visible text such as `HR permission`, `Off wrist`, `HR artifact`, or generic `HR rejected`, audited as `heart_rate_presentation_visible_text`, because the WFF slot paints `COMPLICATION.TEXT`.
- Fresh accepted HR is source-provenance gated. A plausible, fresh `heart_rate_bpm` may still drive the top-left HR slot, dynamic HR takeovers, stress scoring, latest age/stale markers, HRV-vs-HR mismatch checks, compact `stress_signal`, and Drive `heart_rate_fresh=true` when `heart_rate_available=false` only if it carries `heart_rate_source`; this prevents a lagging fallback-sensor `waiting` diagnostic from blanking real HR while still rejecting source-less unavailable numbers without accepted-sample age/stale markers. If `heart_rate_available=true` and a fresh plausible HR is missing `heart_rate_source`, the visible BPM remains usable, but presentation/audit copy must say `HR source missing` so Drive and Agent do not pretend the producer is known. Raw fallback HR suppression uses the same rule, so raw `Sensor.TYPE_HEART_RATE` or heartbeat-derived BPM cannot replace a fresh source-tagged Health Services HR just because availability briefly flipped false.
- Compact `stress_signal` accepted-HR diagnostics should include `hr_source=<token>` and `hr_accuracy=<token>` when fresh source/accuracy provenance exists, or `hr_source_missing` when a visible fresh HR sample is missing its producer, so Drive/Agent can distinguish passive, measure, raw-sensor, and provenance-fault HR from the compact signal. Fresh rejected-HR diagnostics should similarly include `hr_rejected_source=<token>` and `hr_rejected_accuracy=<token>` when source/accuracy provenance exists, without treating artifacts as accepted HR.
- Reasonless rejected-HR diagnostics require a finite `heart_rate_rejected_bpm`; non-finite rejected HR must carry a rejected reason such as `non_finite_value` to stay visible as `heart_rate_rejected_fresh`.

## Health Check

Use ADB when available:

```bash
SERIAL="$(adb devices | awk '/device$/{print $1; exit}')"

adb -s "$SERIAL" shell pm list packages | grep -E 'ai\.etti\.clawhark|com\.example\.legacyrecorder'
adb -s "$SERIAL" shell dumpsys package ai.etti.clawhark | grep -E 'versionName|RecordingComplicationService'
adb -s "$SERIAL" shell "run-as ai.etti.clawhark cat files/status/clawhark_status.json"
adb -s "$SERIAL" shell "run-as ai.etti.clawhark tail -n 120 files/logs/clawhark.log"
```

Healthy state normally looks like:

- only `package:ai.etti.clawhark`
- `recording: true`
- `mic_silenced_by_system: false` and `dumpsys audio` shows `silenced:false`
- `pending_local_chunks: 0` or a small number during normal upload delay
- `uploads_failed: 0`
- `last_drive_status: OK` after `TEST DRIVE`
- `read_errors: 0`
- `RecordingComplicationService` registered with `BIND_COMPLICATION_PROVIDER`

## Build Baseline

Current health builds use Gradle 8.9, Android Gradle Plugin 8.7.3, Kotlin 2.1.20, and AndroidX Health Services Client 1.1.0-rc02. Keep those versions aligned; Health Services 1.1.x uses Kotlin 2.1 metadata, so older Kotlin/AGP combinations can compile or lint unreliably.

## May 16 Recovery Pattern

The May 16 incident looked like data loss because Drive had almost nothing, but the watch had the full local backlog. Root cause was Drive upload auth failure, not recorder failure.

Always follow this sequence before saying anything is lost:

1. Check Drive/pull output.
2. Check bridge status.
3. Check on-device log.
4. Pull local watch backlog over ADB.
5. Only then classify missing audio.

ADB backlog pull:

```bash
DATE="$(date +%F)"
DEST="${CLAW_HARK_RECORDINGS_DIR:-$HOME/watch-recordings}/$DATE"
mkdir -p "$DEST"

adb -s "$SERIAL" exec-out \
  run-as ai.etti.clawhark tar -C files/recordings -cf - . \
  | tar -C "$DEST" -xf -
```

Then run transcription:

```bash
python3 "${CLAW_HARK_TRANSCRIBE_SCRIPT:-scripts/transcribe-wear-recordings.py}" "$DATE"
```

Expected final artifact:

```text
${CLAW_HARK_RECORDINGS_DIR:-$HOME/watch-recordings}/transcripts/YYYY-MM-DD-diarized.md
```

## Bridge File

Read:

```bash
adb -s "$SERIAL" shell "run-as ai.etti.clawhark cat files/status/clawhark_status.json"
```

Important fields:

- `event`
- `app_version_name`
- `app_version_code`
- `watchface_package_installed`
- `watchface_version_name`
- `watchface_version_code`
- `watchface_version_aligned`
- `recording`
- `audio_session_id`
- `recording_started_ms`
- `total_chunks`
- `chunks_with_voice`
- `chunks_without_voice`
- `uploads_attempted`
- `uploads_succeeded`
- `uploads_failed`
- `pending_local_chunks`
- `pending_local_bytes`
- `pending_upload_running`
- `force_rotate_requested`
- `last_upload_status`
- `last_drive_status`
- `last_unexpected_status`
- `mic_silenced_by_system`
- `mic_rearm_attempts`
- `mic_rearm_in_flight`
- `audio_read_restart_in_flight`
- `read_errors`
- `health_status`
- `health_upload_status`
- `health_upload_running`
- `health_last_uploaded_path`
- `health_last_failed_path`
- `health_last_upload_completed_ms`
- `health_pending_batches`
- `health_pending_bytes`
- `health_oldest_pending_batch`
- `health_newest_pending_batch`
- `battery_level`
- `battery_charging`
- `battery_window_start_ms`
- `battery_drain_percent`
- `battery_drain_percent_per_hour`
- optional `words_today`
- optional `agent_summary`
- `health_capabilities_at_ms`
- `android_sensor_capabilities_at_ms`
- `health_services_measure_data_types`
- `health_services_passive_data_types`
- `raw_heart_beat_sensor_available`
- `raw_heart_beat_sensor_name`
- `raw_heart_rate_sensor_available`
- `raw_heart_rate_sensor_name`
- `passive_heart_rate_available`
- `daily_metrics_available`
- `passive_activity_available`
- `heart_rate_available`
- `heart_rate_availability_at_ms`
- `heart_rate_availability_source`
- `heart_rate_availability_reason`
- `heart_rate_fresh`
- `heart_rate_rejected_fresh`
- `heart_rate_presentation_label`
- `heart_rate_presentation_visible_text`
- `heart_rate_presentation_title`
- `heart_rate_presentation_content_description`
- `heart_rate_presentation_state`
- `heart_rate_presentation_reason`
- `heart_rate_presentation_fresh_bpm`
- `heart_rate_bpm`
- `heart_rate_at_ms`
- `heart_rate_source`
- `heart_rate_accuracy`
- `heart_rate_baseline_bpm`
- `heart_rate_baseline_samples`
- `heart_rate_baseline_updated`
- `heart_rate_baseline_status`
- `heart_rate_1m_avg_bpm`
- `heart_rate_5m_avg_bpm`
- `heart_rate_trend_bpm_per_min`
- `heart_rate_1m_samples`
- `heart_rate_5m_samples`
- `heart_rate_sample_quality`
- `heart_rate_rejected_bpm`
- `heart_rate_rejected_at_ms`
- `heart_rate_rejected_sample_at_ms`
- `heart_rate_rejected_source`
- `heart_rate_rejected_accuracy`
- `heart_rate_rejected_reason`
- `heart_rate_rejected_previous_bpm`
- `heart_rate_rejected_previous_at_ms`
- `heart_rate_rejected_elapsed_ms`
- `hrv_available`
- `hrv_availability_at_ms`
- `hrv_availability_source`
- `hrv_availability_reason`
- `hrv_fresh`
- `hrv_presentation_line`
- `hrv_presentation_fresh_rmssd_ms`
- `hrv_rmssd_ms`
- `hrv_at_ms`
- `hrv_source`
- `hrv_quality`
- `hrv_window_ms`
- `hrv_window_start_ms`
- `hrv_window_end_ms`
- `hrv_mean_heart_rate_bpm`
- `hrv_sdnn_ms`
- `hrv_pnn50_pct`
- `hrv_1m_avg_ms`
- `hrv_5m_avg_ms`
- `hrv_trend_ms_per_min`
- `hrv_1m_samples`
- `hrv_5m_samples`
- `hrv_clean_rr_count`
- `hrv_raw_rr_count`
- `hrv_rejected_rr_count`
- `hrv_low_confidence_rr_count`
- `hrv_sample_quality`
- `hrv_rmssd_rejected_ms`
- `hrv_rmssd_rejected_at_ms`
- `hrv_rmssd_rejected_sample_at_ms`
- `hrv_rmssd_rejected_source`
- `hrv_rmssd_rejected_reason`
- `hrv_rmssd_rejected_quality`
- `hrv_rmssd_rejected_window_ms`
- `hrv_rmssd_rejected_window_start_ms`
- `hrv_rmssd_rejected_window_end_ms`
- `hrv_rmssd_rejected_mean_heart_rate_bpm`
- `hrv_rmssd_rejected_reference_heart_rate_bpm`
- `hrv_rmssd_rejected_reference_heart_rate_at_ms`
- `hrv_rmssd_rejected_reference_heart_rate_source`
- `hrv_rmssd_rejected_previous_ms`
- `hrv_rmssd_rejected_previous_at_ms`
- `hrv_rmssd_rejected_clean_rr_count`
- `hrv_rmssd_rejected_raw_rr_count`
- `hrv_rmssd_rejected_rr_count`
- `hrv_rmssd_rejected_low_confidence_rr_count`
- `hrv_baseline_rmssd_ms`
- `hrv_baseline_samples`
- `hrv_baseline_updated`
- `hrv_baseline_status`
- `daily_metrics_available`
- `passive_activity_available`
- `steps_daily`
- `steps_daily_at_ms`
- `steps_delta`
- `steps_delta_window_ms`
- `steps_per_min`
- `steps_per_min_at_ms`
- `calories_daily`
- `calories_daily_at_ms`
- `calories_delta`
- `calories_delta_window_ms`
- `calories_per_min`
- `calories_per_min_at_ms`
- `distance_daily_m`
- `distance_daily_m_at_ms`
- `distance_delta_m`
- `distance_delta_window_ms`
- `distance_m_per_min`
- `distance_m_per_min_at_ms`
- `movement_active`
- `movement_fresh`
- `movement_at_ms`
- `movement_source`
- `activity_state`
- `activity_fresh`
- `exercise_type`
- `exercise_fresh`
- `activity_at_ms`
- `daily_metric_rejected_fresh`
- `daily_metric_rejected_metric`
- `daily_metric_rejected_value`
- `daily_metric_rejected_at_ms`
- `daily_metric_rejected_sample_at_ms`
- `daily_metric_rejected_source`
- `daily_metric_rejected_reason`
- `user_activity_rejected_fresh`
- `user_activity_rejected_state`
- `user_activity_rejected_exercise_type`
- `user_activity_rejected_at_ms`
- `user_activity_rejected_sample_at_ms`
- `user_activity_rejected_source`
- `user_activity_rejected_reason`
- `stress_available`
- `stress_fresh`
- `hrv_rejected_fresh`
- `stress_score`
- `stress_level`
- `stress_confidence`
- `stress_displayable`
- `stress_confidence_tier`
- `stress_display_state`
- `stress_display_blockers`
- `stress_short_text`
- `stress_label`
- `stress_primary_driver`
- `stress_insight_title`
- `stress_insight_headline`
- `stress_insight_message`
- `stress_at_ms`
- `stress_stale_after_ms`
- `stress_drivers`
- `stress_signal`
- `stress_model_version`
- `stress_heart_rate_score`
- `stress_hrv_score`
- `stress_eda_score`
- `stress_heart_rate_weight`
- `stress_hrv_weight`
- `stress_eda_weight`
- `stress_heart_rate_baseline_maturity`
- `stress_hrv_baseline_maturity`
- `stress_hrv_quality_weight`
- `stress_hrv_diagnostic_adjustment`
- `stress_signal_alignment`
- `stress_signal_confidence_adjustment`
- `stress_signal_skew_ms`
- `stress_hr_only_fallback`
- `stress_hrv_only_fallback`
- `dynamic_face_at_ms`
- `dynamic_face_mode`
- `dynamic_face_signature`
- `dynamic_face_takeover`
- `dynamic_face_minimal`
- `dynamic_face_priority`
- `dynamic_face_priority_base`
- `dynamic_face_priority_source`
- `dynamic_face_priority_age_ms`
- `dynamic_face_priority_future_skew_ms`
- `dynamic_face_priority_timestamp_fault`
- `dynamic_face_priority_reason`
- `dynamic_face_feedback_key`
- `dynamic_face_competing_mode`
- `dynamic_face_competing_priority`
- `dynamic_face_competing_priority_source`
- `dynamic_face_competing_priority_margin`
- `dynamic_face_large_text`
- `dynamic_face_headline`
- `dynamic_face_message`
- `dynamic_face_metric_scale`
- `dynamic_face_accent_color`
- `dynamic_face_background_color`
- `dynamic_face_evidence`
- `dynamic_face_visible_lines`
- `dynamic_face_visible_line_count`
- `complication_at_ms`
- `complication_mode`
- `complication_signature`
- `complication_title`
- `complication_short_text`
- `complication_detail_text`
- `complication_visible_lines`
- `complication_visible_line_count`
- `complication_range_value`
- `complication_warning`
- `complication_evidence`

`health_status` is the local tracker state from `files/status/health_latest.json`; `health_upload_status` is Drive delivery state. Keep them separate when debugging Agent/Drive evidence, because tracking can be partial while upload is healthy, and upload can fail while tracking remains healthy.

Baseline audit fields (`heart_rate_baseline_*` and `hrv_baseline_*`) are model-readiness state, not current vital evidence. They should stay present in bridge/latest-health, `stress`, `dynamic_face`, and `complication_insight` records when known, even if `heart_rate_fresh=false` or `hrv_fresh=false`; current HR/RMSSD values remain freshness-gated separately.

`dynamic_face_visible_lines`, `dynamic_face_visible_line_count`, `complication_visible_lines`, and `complication_visible_line_count` are rendered WFF center audits from `WatchFaceCenterText`: health/stress detail is split on newline, middle-dot, and slash separators, capped to the actual four-line center, and fuller context remains in detail/evidence fields. Stress takeovers intentionally keep the score in the title, fold confidence/alignment into the driver headline when it fits, and order the remaining body evidence by primary driver, so HRV-driven stress keeps both confidence and an RMSSD line visible inside the four-line center. When both HR and HRV are fresh in a stress takeover, the visible WFF center should compact them into one paired line such as `HRV 22 -60% | HR 104 +32`; if that pair is missing, the four-line cap may be hiding one of the corroborating vitals. Mixed HR+HRV stress evidence must keep the atomic HRV and HR lines before any combined summary in the watchface evidence cap, or the paired visible line cannot be built. `dynamic_face_evidence` and `complication_evidence` are Drive audit evidence, not the four-line render cap: stress modes start with the compact visible evidence, then keep fuller rolling HR/HRV context and HR-only/HRV-only provenance so Drive does not lose the measurement that caused the warning. Normal health/vitals fallback should keep the visible center useful under time/HR/battery: when no fresh stress score exists, do not render `STR --`; reserve a compact HR plus battery plus recorder-state line such as `HR 88 | BAT 84% | REC` so battery and capture state remain visible in the capped center. Dynamic stress, HR, and HRV presentations use the actual metric severity/score for `rangeValue`; rule priority is only a fallback for non-health context. `dynamic_face_visible_lines` is empty when no dynamic mode was actually selected, such as when mic-muted, mic-restarting, recorder-disabled, or recorder-stopped safety UI preempted a candidate health takeover.

Write processed metrics for the complication/status bridge:

```bash
adb -s "$SERIAL" shell "run-as ai.etti.clawhark mkdir -p files/status"
adb -s "$SERIAL" shell "run-as ai.etti.clawhark sh -c 'cat > files/status/agent_metrics.json'" <<'JSON'
{"words_today":8421,"summary":"8.4k words processed today"}
JSON
```

## Agent Face Payload

The app registers an in-app Agent Face screen and app-rendered `ClawHark Agent Face`, but Pixel Watch 3 selects the resource-only Watch Face Format package. The main ClawHark surface on Pixel Watch 3 is `:watchface` / `ai.etti.clawhark.face`, labeled `ClawHark`.

The in-app screen reads assistant-pushed prompts from:

- Drive source: `ClawHark/agent_face.json`
- On-watch cache: `files/status/agent_face.json`

Minimal payload:

```json
{
  "updated_at_ms": 1779000000000,
  "expires_at_ms": 1779003600000,
  "headline": "Slow down",
  "message": "Before the next meeting: say the standard first.",
  "mode": "mindful",
  "priority": "high",
  "theme": "blueprint",
  "background_color": "#020A12",
  "accent_color": "#9FD6FF",
  "background_image": "agent_face_background.png",
  "items": [
    {"kind": "reminder", "text": "One clear next step"}
  ]
}
```

Agent context takeover payloads can add a `dynamic_face` object. Health/exercise modes still win first; this is for external companion context such as rain or commute timing:

```json
{
  "updated_at_ms": 1779000000000,
  "expires_at_ms": 1779003600000,
  "headline": "Bring umbrella",
  "message": "Rain starts near the commute.",
  "mode": "weather",
  "dynamic_face": {
    "mode": "weather",
    "large_text": "RAIN",
    "headline": "Rain by commute",
    "message": "Take the umbrella before leaving.",
    "starts_at_ms": 1779000000000,
    "expires_at_ms": 1779003600000,
    "evidence": ["Rain starts near departure", "Commute window overlaps rain"]
  }
}
```

ADB renderer smoke test only. This bypasses Drive to verify detail-screen parsing; it intentionally does not create the Drive-sync marker required for the normal watchface center. Acceptance still requires Agent-populated `ClawHark/agent_face.json` in Drive and a subsequent watch sync.

```bash
adb -s "$SERIAL" shell "run-as ai.etti.clawhark mkdir -p files/status"
adb -s "$SERIAL" shell "run-as ai.etti.clawhark sh -c 'cat > files/status/agent_face.json'" <<'JSON'
{"headline":"Slow down","message":"Say the standard first before the next meeting.","mode":"mindful","priority":"high","watchface_lines":["Slow down","Say the standard first","Open with one line","Keep the ask explicit"],"items":[{"kind":"next","text":"Open with the one-line summary"},{"kind":"guard","text":"Keep the ask explicit"}]}
JSON
adb -s "$SERIAL" shell am start -n ai.etti.clawhark/.AgentFaceActivity
```

The recorder service syncs the Drive payload automatically every 30 minutes while recording and requests complication refreshes; manual `Sync Drive` and upload actions still force a refresh. Complications and the app-rendered watch face only display current status during background renders: they never launch a microphone foreground service. A stale/denied recorder produces one latched, actionable rearm notification that routes through the existing foreground activity flow. The in-app screen has `Upload now`, `Test Drive`, and a persistent `Disable recorder` / `Enable recorder` control below the Drive buttons. The Agent Face detail screen has `Sync Drive` plus the same persistent recorder toggle directly below it, keeps those controls reachable even when the selected view is a dynamic health or Agent takeover, throttles automatic Drive sync to the same 30-minute Agent Face interval, and shows compact root/dynamic priority plus companion-provided or deterministic auto feedback-key lines so companion feedback can identify the exact decision. On disable, the service stops audio before writing the bridge so `recording=false` and `recorder_enabled=false` are visible to the watchface/Drive audit, then refreshes complications. That state forces a `Recorder off` center warning before Drive, HR, HRV, stress, or Agent takeovers. On open it attempts a Drive sync automatically when the 30-minute automatic-sync interval is due; if Drive is unavailable it keeps showing the last local payload in the detail surface, but the normal watchface center treats it as Drive-backed only when the cache has a matching `agent_face.drive_marker.json` written by `AgentFaceStore.save()` for the current payload hash. Drive payloads can set `theme`, `background_color`, `accent_color`, `background_image`, and explicit `dynamic_face` context for the Agent Face screen, app-rendered watch face, and selected WFF background slot. `background_image` must name a small `png`/`jpg`/`jpeg` file in the same `ClawHark/` Drive folder; unchanged Drive file id plus `modifiedTime` skips the media download, transient refresh failures keep a valid cache only for the same requested Drive image, and invalid, oversized, missing, or undecodable files fall back to the neutral black background and are never bundled into the app. The app-rendered watch face uses the 60-second profiled render cadence, not a one-second UI loop. The selected WFF watchface normal state shows time, app-backed Health Services HR, platform battery, an optional app-backed `PHOTO_IMAGE` background, and an app-backed ClawHark status slot; that center slot is the primary live ClawHark surface and must show Drive/Agent provider content from `agent_face.json` instead of static fallback copy. The WFF body is newline-separated and renders up to four larger Drive content lines as one autosized `[COMPLICATION.TEXT]` block, not a title/body split that shrinks the lower text area; Agent should send three or four watchface lines as top-level `watchface_lines`, `watch_face_lines`, `watchFaceLines`, or nested `watchface.lines`/`watch_face.lines`/`watchFace.lines`. The app also accepts nested watchface newline strings and arrays for the same Drive contract, and a single long Drive watchface string is wrapped into visible 3-4 line center content before any health fallback is considered. If Wear asks the provider for `SHORT_TEXT`, the same newline Drive body is preserved in the complication title rather than reduced to a one-line snippet. If explicit or nested watchface lines are absent or short, the app can derive from Drive `headline`, wrapped `message`, and `items`, but it only uses Drive mode when those content fields produce at least three distinct nonblank lines and the cache marker matches; case-only duplicates do not count. Audit fields `agent_face_visible_watchface_lines` and `agent_face_visible_watchface_line_count` show the exact 3-4 selected Drive lines after wrapping and fallback derivation. App-backed accepted HR uses the shared rounded display BPM for visible thresholds: rounded HR >=100 grows into an attention takeover and rounded HR >=110 replaces the center of the face; if Drive content is blank, too short, missing, unparsable, or not marker-verified as Drive-synced, the slot falls back to health/vitals status. Expired Drive-backed lines can remain visible as last-known Agent copy while expiration remains audit-only. Battery safety is split by urgency: `battery_low` appears when not charging at `<=15%` and can interrupt normal content, while high measured drain stays telemetry/audit-only through `battery_drain_percent_per_hour` and battery runtime JSONL so it cannot displace Drive, Agent, HR, HRV, stress context, add visible center copy, or raise visible severity. The WFF XML must not use platform `[HEART_RATE]` expressions; all HR display and HR-driven takeovers go through `HeartRatePresentation` / `DynamicFaceRules` so stale, low-accuracy, off-wrist, impossible, or rejected samples cannot bypass app policy. `mic_silenced_by_system=true` forces a `Mic muted` center warning before normal Drive content. App-side HRV/stress/Agent dynamic modes continue to render in the app/complication audit path and can be surfaced through the ClawHark status complication text; stress/HRV takeovers use evidence-first body lines so score/confidence and fresh HR/HRV drivers stay visible before generic action copy. Visible top-left HR text changes request complication refreshes with a 1-minute minimum and 15-minute keepalive, independent of stable center Drive content. Urgent center changes like high HR, HRV suppression, biking/exercise HR, low battery, recorder disabled, mic muted, or mic restarting bypass the normal center minimum interval; unchanged content still uses keepalive throttling. Provider data validity is also battery-profiled: the HR and stress slots are valid for 2 minutes and the center slot is valid for 15 minutes, with 15-minute WFF update periods, so stale data is bounded without sub-minute routine system wakeups. The bridge and JSONL audit also export `heart_rate_presentation_*` fields, including `heart_rate_presentation_visible_text`, so Drive can confirm the visible top-left HR text and why it may be blank.

Battery optimization must never duty-cycle or drop microphone audio while recording is enabled. Instead, non-audio work is batched for the 16-hour profile: Drive Agent Face sync is normally 30 minutes, recording uploads are capped at least once every 30 minutes with small budgeted batches, health uploads are normally every 30 minutes, investigation uploads are normally every 30 minutes, full status/health freshness snapshots are normally every 15 minutes, and battery telemetry is normally hourly after one post-mic startup proof row. The mic health and health-runtime recovery checks remain on the one-minute local service loop because always-on capture and live HR/HRV are non-negotiable; healthy watchdog alarms still use the 15-minute status cadence and do not request a Drive refresh, while failure recovery still uses the immediate watchdog path. Routine upload backlog below that cadence is expected and should stay audit-only; the watchface must not spend the center on routine upload/backlog bookkeeping. On service startup, the recorder starts the foreground session, opens `AudioRecord`, and launches the read loop before full bridge/health presentation, health tracker, Drive, or Agent Face work can run. Startup recording uploads and Agent Face syncs are deferred by default so reconnecting or restarting the service does not immediately wake the network; startup health upload remains enabled and now runs after the `recording-started` health snapshot so the first Drive batch can prove actual mic/runtime state rather than only foreground-service startup. Startup also emits one forced `battery_runtime` row after the microphone is live and before upload work, giving short ADB/install runs immediate battery attribution evidence without increasing the recurring hourly battery telemetry cadence. Mic-recovery final chunks also stay upload-throttled while the recorder setting remains enabled, and manual upload/explicit stop are the force paths. The `battery_runtime` JSONL event goes into `files/health/pending/*.jsonl` for Drive upload and records sample drain, observed average drain, the 16-hour target drain, projected remaining runtime, whether the projection meets target, Android-exposed battery status/plugged/voltage/temperature/current/charge/energy counters, wake-lock state, recorder/mic state, Android mic-silence diagnostics, capture constants, encode/upload in-flight state, audio chunk counts/bytes/read errors, local audio backlog, upload counters, health upload backlog, Health Services capability lists, raw Android sensor availability, current HR/HRV availability, daily metrics, and activity state. Drive diagnostics preserve the failing folder phase in `drive_last_stage` (`folder_search_root`, `folder_create_day`, `folder_create_health`, etc.) and the HTTP/exception cause in `drive_last_error_kind`, so a missing Drive batch can be traced to token refresh, root/day/health folder lookup, folder creation, or the final upload. The startup `health_capabilities` event also includes the Android `SensorManager` inventory with sensor type, name/vendor/version, string type, wake-up flag, FIFO/delay metadata, resolution, and power in mA, so Drive can compare watch hardware without polling those sensors continuously.

When a Drive Agent Face payload is available, `battery_runtime` also carries `agent_face_*` and `watchface_decision_trace_*` fields for the visible Agent lines, selected/local/competing dynamic candidates, execution owner/outcome, feedback key, and Drive-backed payload state. The analyzer exposes those rows under `watchface_decision_trace.battery_runtime_rows`, so hourly battery proof can be tied to the exact Agent decision the watch executed without adding another display or network loop.

The predeploy verifier also runs the Agent Face helper's machine-readable priority contract plus deterministic Watch5 priority-80 selected/lost and protected-priority smoke payloads locally, so helper drift is caught before install. After a Watch5 Pro soak, run the war-log analyzer against the collected bundle before calling the battery lane healthy:

```bash
python3 skills/clawhark-watch/scripts/analyze_war_logs.py "$BUNDLE" --watch5-16h-soak
python3 skills/clawhark-watch/scripts/analyze_war_logs.py "$BUNDLE" --watch5-16h-soak --watch5-priority-learning
python3 skills/clawhark-watch/scripts/analyze_war_logs.py "$BUNDLE" --preset watch5-pro-16h-soak --preset priority-learning
```

The analyzer reads `drive-health/**/*.jsonl`, summarizes drain, projected runtime, mic truth, event churn, per-event-type rates, chunk/read-buffer profile, full 16-hour battery-profile evidence, priority/dynamic-face evidence, HRV accepted/rejected windows, Samsung IBI packets, Samsung raw-sensor probes, stress model component weights/drivers/blockers, and companion-ready `priority_feedback` aggregates from `agent_face_priority_feedback_events`. The `--watch5-16h-soak` preset applies `--require-valid-jsonl`, requires continuous unsilenced mic evidence with no gap above 15 minutes, requires observed drain at or below 5.625%/h, requires the current 16-hour profile, requires periodic `health_snapshot` evidence with mic/runtime/Drive identity/Samsung `HEART_RATE_CONTINUOUS` stream fields, accepts the initial `recording-started` health snapshot as startup proof but still caps routine snapshots to the 15-minute cadence, requires Samsung SDK/Platform/IBI audit readiness, requires real Samsung IBI packets, requires at least one accepted HRV/RMSSD window, requires stress model audit evidence with scored HRV component evidence, applies the all-day `--min-hours 16` window, and fails old high-frequency profiles like the Pixel Watch 2026-05-23 bundle before they can be mistaken for all-day-ready. The churn gate explicitly rejects default-profile `daily_metric`, `daily_metric_rejected`, `heart_rate`, `heart_rate_rejected`, and `heart_rate_source_upgrade` rows, then caps `battery_runtime` to hourly telemetry slack, Samsung HRV and `samsung_heart_rate_continuous` evidence to the profiled 5-minute cadence, user activity rows to state-change cadence, rejected user activity rows to diagnostic cadence, stress rows to the 5-minute cadence, `health_snapshot` rows to the 15-minute status cadence plus startup slack, and dynamic/complication rows to 15-minute cadence. The IBI-ready gate expects a started Samsung `HEART_RATE_CONTINUOUS` tracker for default Watch5 HRV readiness. When the soak should prove Agent priority learning, generate Drive-ready smoke payloads with `python3 skills/clawhark-watch/scripts/agent_face_payload.py --print-watch5-root-selected-smoke`, `python3 skills/clawhark-watch/scripts/agent_face_payload.py --print-watch5-priority-smoke --watch5-priority-smoke-phase selected`, `python3 skills/clawhark-watch/scripts/agent_face_payload.py --print-watch5-priority-smoke --watch5-priority-smoke-phase lost`, `python3 skills/clawhark-watch/scripts/agent_face_payload.py --print-watch5-priority-tie-smoke`, `python3 skills/clawhark-watch/scripts/agent_face_payload.py --print-watch5-root-priority-tie-smoke`, `python3 skills/clawhark-watch/scripts/agent_face_payload.py --print-watch5-protected-priority-smoke`, and `python3 skills/clawhark-watch/scripts/agent_face_payload.py --print-watch5-root-mic-preempt-smoke`, upload the relevant one as `ClawHark/agent_face.json` during each phase, and add `--watch5-priority-learning`. The preset expands to `--require-priority-feedback --require-priority-feedback-signatures --require-priority-feedback-embedded-signatures --require-priority-feedback-freshness --require-priority-feedback-decay --require-priority-feedback-target root --require-priority-feedback-target dynamic_context --require-priority-feedback-target-outcome dynamic_context:selected --require-priority-feedback-target-outcome dynamic_context:lost_to_local --require-priority-feedback-target-outcome dynamic_context:preempted --require-priority-feedback-target-outcome root:selected_drive --require-priority-feedback-target-outcome root:preempted --require-priority-feedback-protected-competitor --require-priority-feedback-unprotected-competitor --require-priority-feedback-competitor-source local --require-priority-feedback-competitor-source safety --require-priority-feedback-event dynamic_context:lost_to_local:lost_to_local_heart_rate_high:heart_rate_high:10 --require-priority-feedback-event dynamic_context:selected:selected:heart_rate_high:0:urgent-weather-tie --require-priority-feedback-event root:selected_drive:selected_drive:heart_rate_high:0:urgent-root-tie --require-priority-feedback-event dynamic_context:selected:selected:stress_mixed_hrv_high:-17:watch5-priority-smoke-dynamic-protected --require-priority-feedback-event dynamic_context:preempted:preempted_by_mic_rearm_required:mic_rearm_required:0:watch5-mic-preempt-priority-100 --require-priority-feedback-event root:preempted:preempted_by_mic_rearm_required:mic_rearm_required:0:watch5-root-mic-preempt-priority-100 --require-priority-feedback-key watch5-root-selected-drive --require-priority-feedback-key watch5-priority-smoke-root-selected --require-priority-feedback-key watch5-priority-smoke-dynamic-selected --require-priority-feedback-key watch5-priority-smoke-root-lost --require-priority-feedback-key watch5-priority-smoke-dynamic-lost --require-priority-feedback-key urgent-weather-tie-root --require-priority-feedback-key urgent-weather-tie --require-priority-feedback-key urgent-root-tie --require-priority-feedback-key watch5-priority-smoke-root-protected --require-priority-feedback-key watch5-priority-smoke-dynamic-protected --require-priority-feedback-key watch5-mic-preempt-priority-100 --require-priority-feedback-key watch5-root-mic-preempt-priority-100 --min-priority-feedback-keys 12 --require-priority-feedback-schema-version 1 --require-priority-feedback-decision-signature-version 1 --require-priority-feedback-embedded-decision-signature-version 1` so missing, unsigned, non-self-contained, one-sided, schema-stale, decision-signature-stale, target/outcome-mispaired, event-mispaired, tie-boundary-missing, freshness-missing, decay-missing, safety-source-missing, or protected-competitor-missing learning events fail the run. Each emitted feedback event carries its own mode, effective/base priority, selected/candidate booleans, visible-line count, minimum visible lines, takeover threshold, optional age/freshness/requested-freshness/requested-decay/reason/margin/competitor/protected fields plus effective decay, `feedback_key_source`, `feedback_key_generated`, and `decision_signature` plus `decision_signature_version`, so exported learning rows remain usable even when only event samples are copied; evaluated Drive-backed decisions without explicit companion keys use deterministic `auto-root-*` or `auto-dynamic_context-*` feedback keys. The priority-80 selected/competing dynamic_face smokes should beat mild HR 101 and keep Agent selected while HR 110 is logged as competing evidence; the priority-90 tie smokes should produce zero-margin Agent-selected decisions with HR 110 as competing evidence; the protected-priority smoke is priority 100 and should beat stress-only context while logging `competing_protected=false`; true protected activity/safety context remains covered by protected competitor gates; the mic recovery safety phases should preempt priority-100 Agent context and priority-100 root Drive copy with `competing_priority_source=safety`. The analyzer reports `competing_protected_events`, `competing_unprotected_events`, `competing_modes`, `competing_priority_sources`, exact event-pattern counts, and per-feedback-key `feedback_key_summaries` with outcomes, margins, competitors, selected/candidate counts, and latest self-contained signature samples. The root selected smoke emits `root:selected_drive`; the root event from explicit dynamic_face smoke is correlation-only because root Drive presentation is not the selected surface when explicit dynamic context is active. The root mic safety phase requires `--require-priority-feedback-target-outcome root:preempted`.

Current builds also emit compact one-minute `mic_heartbeat` rows, plus a forced startup heartbeat, so mic continuity does not depend only on bulky 15-minute health snapshots.

Fresh builds also emit compact `drive_transfer_attribution` rows after Drive operations. Recording upload batches are grouped into one session so Agent can see bytes, upload/download split, success/failure counts, duration, battery start/end level, and estimated transfer-window drain without treating upload integrity rows as the energy model. The analyzer still totals legacy `drive_manifest_local_size_bytes` by kind and operation, which is how the 2026-05-29 export exposes the pre-fix 694,989,520-byte recording-upload burst.

Compacted stress/watchface/Agent rows should show `samsung_raw_sensor_probe_ref*` when a Samsung raw-probe snapshot was available. The full raw probe sample remains in dedicated `samsung_raw_sensor_probe` rows; the derived rows only carry the reference and small metadata needed for Agent joins.

The Samsung snapshot gate compares `samsung_heart_rate_continuous_at_ms` with periodic `health_snapshot` timestamps; stale repeated stream fields fail as HR/IBI liveness failures.

If the setting remains enabled but capture is stopped and no audio-read restart is in flight, the watchface uses `Recorder stopped` before the same Drive/health/dynamic surfaces; that state should be treated as a re-arm failure until a new bridge write proves `recording=true` and `dumpsys audio` shows an unsilenced ClawHark MIC session.

Watchface and complication background renders do not issue `ACTION_ENSURE_RECORDING`; they expose the persisted recorder heartbeat and one visible rearm path. If the watchface is selected but the system mic indicator is absent, inspect `event`, `mic_hardware_active`, `mic_session_present`, `mic_rearm_attempts`, `mic_rearm_in_flight`, `audio_read_restart_in_flight`, and `last_unexpected_status`; the bridge should move through `start-requested-mic-recovery` plus `missing-mic-session`, `mic-missing-foreground-rearm`, `mic-session-missing`, `audio-read-restart`, or `mic-silenced-by-system` instead of waiting up to 60 seconds for `periodic-status`. Generic `start-requested` is a success marker, not a replacement for hardware failures: if `AudioRecord` creation/start does not reach `RECORDSTATE_RECORDING`, the bridge must preserve the specific `audio-record-*` event and refresh the face. Stress takeover visible lines must keep confidence/alignment visible when fresh vitals are present by folding the badge into the headline if it fits, then showing compact HRV/HR evidence and the action line.

Fatal `AudioRecord` read failures are self-healing. `ERROR_DEAD_OBJECT` and `ERROR_INVALID_OPERATION` release the broken recorder instance, write `audio-read-restart`, set `audio_read_restart_in_flight=true`, and start a fresh recorder after a short delay while the foreground service remains active. The watchface uses a `mic_restarting` center warning before normal Drive content while this flag is true. A bridge value of `recording=true` still must be confirmed with `dumpsys audio`; a transient `audio_read_restart_in_flight=true` means the app is rebuilding hardware capture.

Agent Face timestamp fields (`updated_at_ms`, `expires_at_ms`, item `due_at_ms`, and dynamic `starts_at_ms`/`expires_at_ms`, including camelCase aliases) must be non-negative integer Unix epoch milliseconds. Malformed, fractional, negative, non-finite, or string noise values are treated as missing instead of epoch `0`, so a bad Agent timestamp cannot become an epoch-zero expiry or start gate. The app-rendered debug/non-WFF face must keep using `WatchFaceCenterText.body(presentation)` for minimal missing-metric states, so biking/exercise `HR --` renders the same one-line HR diagnostic as the WFF center instead of silently dropping the body copy.

Stress evidence token lists from latest/bridge JSON are sanitized before display blockers, signatures, Drive evidence, or Agent audit fields use them. `stress_drivers` and `stress_display_blockers` tokens are lowercased, must contain a letter, must be no longer than 96 characters, and must match lowercase underscore tokens with no repeated/edge underscores; blank, numeric-only, markup-like, duplicated, or malformed values are dropped. `stress_signature` includes the sanitized display-blocker list as well as display state, confidence tier, fresh drivers, capped `stress_signal` diagnostics, and fresh parsed `stress_insight_*` copy when present, so blocker-only transitions and explanation-only wording changes still produce Drive JSONL. Within that cap, rejected/invalid/availability diagnostic signal tokens are protected from truncation by verbose accepted HR context, so fresh HRV artifact or low-confidence-window diagnostics still emit a changed Drive stress event.

Complication refresh throttles and Drive event throttles must recover from wall-clock rollback. If the watch clock jumps earlier than the last requested/emitted timestamp, the next refresh/event is allowed immediately so the WFF face and JSONL audit streams cannot stay stale behind a future `last_*` value.

For the final Pixel + Watch5 Pro field-protocol install, prefer the generated
runner so the install remains dry-run until the actual deployment window:

```bash
python3 skills/clawhark-watch/scripts/agent_field_protocol_install.py \
  --field-protocol "$FIELD_PROTOCOL_DIR" \
  --pixel-serial "$PIXEL_SERIAL" \
  --watch5-serial "$WATCH5_SERIAL" \
  --strict

python3 skills/clawhark-watch/scripts/agent_field_protocol_install.py \
  --field-protocol "$FIELD_PROTOCOL_DIR" \
  --pixel-serial "$PIXEL_SERIAL" \
  --watch5-serial "$WATCH5_SERIAL" \
  --execute \
  --strict
```

The first command only validates and prints the plan. For `ip:port` wireless
serials, the runner plans a bounded `adb connect` and always checks
`adb get-state` before installing. The second command installs the Pixel
app/WFF, applies runtime grants, starts ClawHark, and routes Watch5 Pro through
`watch5_pro_predeploy.sh --install --require-hrv-runtime`.

For a single-watch manual pass, install both APKs, then select the WFF face:

```bash
adb -s "$SERIAL" install -r app/build/outputs/apk/debug/app-debug.apk
adb -s "$SERIAL" install -r watchface/build/outputs/apk/debug/watchface-debug.apk
adb -s "$SERIAL" shell am broadcast -a com.google.android.wearable.app.DEBUG_SURFACE \
  --es operation set-watchface \
  --es watchFaceId ai.etti.clawhark.face
adb -s "$SERIAL" shell dumpsys wallpaper | grep -E 'ai\.etti\.clawhark\.face|DeclarativeWatchFaceRuntime'
```

The package must display as `ClawHark`, not `Daily Prompt`. On Samsung WFF runtimes, a `DeclarativeWatchFaceRuntime*` wallpaper component is acceptable only with ClawHark WFF package/alignment proof and a valid screenshot. The app-rendered service can still be checked, but it is not the Pixel Watch 3 selector path:

```bash
adb -s "$SERIAL" shell dumpsys package ai.etti.clawhark | grep -E 'AgentWatchFaceService|BIND_WALLPAPER|WallpaperService'
adb -s "$SERIAL" shell dumpsys audio | sed -n '/## RecordActivityMonitor/,/### Recording Activity/p'
```

The audio dump must show an active `pack:ai.etti.clawhark` recorder with `silenced:false`, and the bridge should show `mic_hardware_active=true`. A service-only value such as `recorder_service_recording=true` or `audio_record_active=true` is not enough proof that Android is currently giving the app hardware microphone samples.

## Watch UI Controls

- `Upload now`: retries local pending chunks, forces current active chunk rotation/upload, and asks the recorder service to refresh the Drive-backed Agent Face payload/background immediately.
- `Test Drive`: clears cached Drive state, refreshes auth, verifies `ClawHark` folder, and writes `drive-test-ok` or `drive-test-failed` to the bridge.
- `Disable recorder` / `Enable recorder`: the only supported persistent user override for the always-on recorder. When enabled, app open and permitted boot/package recovery paths may re-arm the recorder; watchface and complication background renders only expose status and the visible rearm path. Boot/package/watchdog starts send an explicit ensure-recording action and request a Drive-backed face refresh. If Android denies the receiver's foreground-service start, or if the persistent setting is disabled, the receiver writes `files/status/clawhark_status.json` with `event=receiver-start-failed` or `event=recorder-disabled`, `boot_receiver_action`, recorder/mic inactive fields, and `last_unexpected_status`, then refreshes app-backed complications so the watchface does not keep showing stale recording state.
- `Agent face`: opens the assistant detail surface backed by `agent_face.json`; its `Sync Drive` button is followed by the same persistent `Disable recorder` / `Enable recorder` control used by the main app screen.
- `ClawHark` WFF face: primary Pixel Watch 3 surface with time, app-backed HR, battery, and live app-backed ClawHark center content. `ClawHark Agent Face` remains the app-rendered debug/non-WFF surface.

## Manual upload recovery

`Upload now` queues persistent WorkManager work independently of the microphone service. It seals the current capture, compresses raw recovery WAVs where possible, and drains recordings captured through the request, newest first. It bypasses routine file-count, charging, Wi-Fi-only and battery backoff policy. An offline request waits for a connected network; transfer failures retain local audio and retry. Explicit Settings disable queues the same work before stopping capture. Uploading does not re-enable a disabled recorder.

The upload screen reports queued, preparing, uploading, retrying or complete. Complete requires verified Drive uploads for the requested recordings. A later recording belongs to the next request. An unreadable artifact is kept for recovery while other eligible files are attempted. Authentication, available storage and connectivity can still require operator intervention; a queued request is not a successful upload.

New chunk names include milliseconds to prevent rapid rotations sharing an AAC filename. Recovery accepts both older second-resolution names and new names. Preserve raw WAVs when finalizing a header fails. Never delete a watch backlog simply because the routine ready-file count is zero: inspect both `.wav` and `.m4a` and the recovery count.

Hardware acceptance: back up files and installed APK first; request upload during recording and verify the new chunk reaches Drive while an unsilenced mic continues; disable recording and verify the final chunk arrives without re-enabling capture; queue while offline, reconnect, and verify retry; repeat a tap during upload; compare local files to verified Drive IDs and duration/hash evidence. Recheck hardware mic after testing. Preserve private backups outside tracked source.

## Drive Upload Failures

Evidence to collect:

```bash
adb -s "$SERIAL" shell "run-as ai.etti.clawhark cat files/status/clawhark_status.json"
adb -s "$SERIAL" shell "run-as ai.etti.clawhark tail -n 200 files/logs/clawhark.log"
<drive-cli> list --query "name contains 'ClawHark'"
```

When ADB is missing or intermittent, use `bash watch_pull.sh --day YYYY-MM-DD` from the repo root first. For a month or other range use `bash watch_pull.sh --from YYYY-MM-DD --to YYYY-MM-DD --require-complete`; the script recursively paginates health/investigation trees and fails the completeness gate on missing folders/downloads or diagnostic sequence/hash gaps. It creates a timestamped war-log bundle from Drive health JSONL, investigation logs, root audio files, and Agent Face assets, runs `analyze_war_logs.py`, and only uses ADB as a fallback for `files/status`, `files/health`, `files/logs`, and `files/recordings`; use `--no-recordings` only for a quick health/metadata smoke pull. Do not pass `--delete-after-download` unless root audio files have been verified locally and the goal is to clear already-pulled Drive audio.

Common causes:

- `invalid_grant`: embedded refresh token stale or revoked.
- HTTP 401: access token/cache issue; next refresh may fix unless refresh token is stale.
- HTTP 403: Drive quota/permission issue.
- connection timeout: watch network/power issue.

Never delete local chunks just because upload failed.

## Battery Drain Investigation

The service keeps a 60-second microphone guard, but full status/battery snapshots are throttled to the battery-profile interval and the drain summary is written hourly once enough non-charging runtime has elapsed.

Look for:

```bash
adb -s "$SERIAL" shell "run-as ai.etti.clawhark grep BATTERY_HOURLY_DRAIN files/logs/clawhark.log"
adb -s "$SERIAL" shell "run-as ai.etti.clawhark cat files/status/clawhark_status.json"
```

The hourly line includes:

- current battery level
- drain percentage over the active window
- estimated drain percentage per hour
- charging state
- wake-lock state
- recording state
- pending local backlog
- upload success/failure counts

Use this alongside upload failures, local backlog, wake-lock state, and audio-read errors to identify likely battery optimizations.

## Complication

Provider:

```text
ai.etti.clawhark/.RecordingComplicationService
```

Verify:

```bash
adb -s "$SERIAL" shell dumpsys package ai.etti.clawhark | grep -A20 RecordingComplicationService
```

Expected behavior:

- short text: `REC`, `OFF`, `CH n!`, fresh HR text such as `HR 118`/`HR 116!`, high-confidence fresh stress text such as `STR 84!`/`CALM`, fresh reliable suppressed-HRV text such as `HRV 16!`, or compact words such as `8.4k`
- long text: recording state, local chunk backlog, upload count, recording/health failures, HR evidence, stress evidence, suppressed-HRV evidence, optional words; displayable HR-only stress must be titled `HR stress` and include `HR-only` in detail text. Displayable stress evidence starts with stress short text and confidence, then optional HR-only source, fresh HR/rolling HR context, and fresh RMSSD/rolling HRV context.
- ranged value: recording upload/backlog health first, health upload/backlog health second, otherwise exercise/movement/high-HR severity, otherwise fresh stress score when `stress_displayable=true` and `stress_confidence >= 0.55`, otherwise fresh reliable suppressed-HRV severity, otherwise mild HR attention
- warning flag: upload/backlog warnings, urgent HR, fresh reliable suppressed HRV, and displayable high/elevated stress
- WFF tap behavior: the transparent full-face tap target opens ClawHark so Android gets a visible app path for recorder/mic re-arm; app-backed complications should not add separate tap actions or visible "open app" prompt copy.

Dynamic Agent Face rules:

- Biking exercise (`BIKING`, `MOUNTAIN_BIKING`, `BIKING_STATIONARY`): show the Zone 2 coaching face with compact zone/HR copy such as `Z1 118`, `Move up to Z2`, and `Target Z2 120-140`. The default target is `120-140`, and Drive-backed Agent payloads can tune it with root `cycling_zone_2_low_bpm` plus `cycling_zone_2_high_bpm` when both are valid. If HR is not fresh yet, keep the same biking surface with `Z2 --`, the target, and one HR diagnostic; do not fall through to stress, HRV, weather, or prompt copy during fresh biking context.
- Other fresh exercise context: show only time and large HR with the exercise label. If HR is not fresh yet, show `HR --` with the exercise label. This keeps exertion out of the stress-warning path.
- Fresh movement context from recent steps/distance/calorie rate or fresh non-exercise active activity state with rounded display HR 100-144: show a minimal moving HR face instead of a mental-stress/high-HR warning. Calorie-rate movement is conservative (`>=4 cal/min` and `<=40 cal/min`) so stationary biking can suppress false stress while normal resting burn cannot.
- Rounded display HR >= 120: critical HR takeover; rounded display HR >= 110: high HR takeover; rounded display HR 100-109 can enlarge the HR readout when no stronger stress/HRV mode is active. Rounded display HR 92-99 can use `heart_rate_rising` only before HR baseline maturity when the 5-minute window shows a stronger recent rise (`heart_rate_recent_rise_bpm >= 24`) and no fresh movement/exercise context exists. Raw accepted HR remains precise in JSON, but visible HR labels, dynamic HR evidence, compact Drive `stress_signal` HR tokens, and these thresholds all use the same rounded display BPM.
- Reliable fresh stress score >= 75: high-stress takeover; fresh score 55-74 can use `stress_elevated` even when rounded display HR is still below 100 if no stronger local health/safety mode is active; fresh score >= 55 with rounded display HR >= 100 uses the stronger rising-stress HR-attention takeover. Stress freshness requires `stress_at_ms` inside the 2-minute positive/non-future window.
- Available, accepted RMSSD < 18 ms or <= 60% of a mature baseline with explicit `hrv_quality >= 0.55`: HRV suppressed takeover. The absolute low path can take over before baseline maturity; the relative-to-baseline path requires `hrv_baseline_samples >= 8` plus a corroborating `hrv_1m_avg_ms` or `hrv_5m_avg_ms` with at least 2 samples and <= 70% of baseline. Missing-quality, low-quality, insufficient RR windows, current-only relative drops, and `hrv_available=false` are logged as diagnostics and should not refresh current HRV, take over the face, or feed the current stress score.
- Combined early strain can use `hr_hrv_strain` only while at least one of the HR/HRV baselines is still immature, rounded HR is at least 92 bpm, `heart_rate_recent_rise_bpm >= 24`, `hrv_recent_drop_pct >= 35`, accepted HR and HRV timestamps are within 45 seconds, and no fresh movement/exercise context exists. It is priority 72 and immediate-refreshes the center, but it is observational: the visible four lines are `STRAIN`, `HR up + HRV down`, compact HR rise, and compact HRV drop, while `HR/HRV sync Ns`, HRV quality, reference-window evidence, structured `*_hr_hrv_signal_*` fields, `*_hr_hrv_baseline_warmup`, and baseline mature/sample-count fields stay in Drive/latest audit evidence. Once both baselines are mature, recent HR+HRV movement must remain stress-model corroboration unless the normal displayable stress path qualifies.
- Agent explicit `dynamic_face` payloads in `ClawHark/agent_face.json`: context takeover when no stronger dynamic mode is active. Root Drive payloads also carry priority, so valid normal Drive center copy can beat a non-protected local candidate when its effective root priority is strictly higher and no upload warning is active; that path remains `dynamic_face_mode=normal` and is audited through `agent_face_priority_selection_*` with the hidden local competitor. `priority` is a 1-100 companion importance score with freshness decay from root `updated_at_ms`; `debug` / `audit` = 1, `background` / `info` / `nice_to_know` / `fyi` = 10, `low` / `soft` = 25, `normal` / `medium` = 50, `high` = 70, `important` = 80, `urgent` = 90, and `critical` / `emergency` = 100. Effective Agent priorities below 25 stay normal Drive/audit context and report `priority_below_takeover_threshold` when an explicit dynamic context was otherwise eligible. Local and Agent candidates compare effective priority, local wins ties, and protected local modes always win: biking/exercise HR, critical HR, low-battery safety. HR 110 has local priority 90 and beats Agent priority 80; mild HR 101 has local priority 64 and can yield to fresh Agent priority 80. The older keyword fallback still recognizes weather/rain/umbrella and high-priority commute text when no explicit context object exists, but it requires a Drive `headline` and must not invent local message/evidence copy.
- Agent Face timestamps must be non-negative integer Unix epoch milliseconds. Malformed, fractional, negative, non-finite, or noisy string values are ignored rather than coerced to epoch `0`, including top-level expiry/update fields, item due dates, and dynamic context start/expiry gates.
- Agent `dynamic_face.metric_scale` must be finite. Malformed, `NaN`, or infinite scale values are ignored and replaced by the selected mode default so external context cannot break watchface text sizing.

Dynamic face evidence is mode-specific. Stress takeover audit evidence must keep the score, confidence, and HR/HRV corroboration, but the four-line visible center should spend its capped space on the stress title, driver headline with confidence/alignment when it fits, compact HRV/HR evidence, and a short action line; the score already appears in the title. `stress_elevated` has priority 67: it is urgent enough to beat normal Drive/Agent copy and immediate-refresh the center, but it stays below `hrv_suppressed`, low battery, high/critical HR, and full `stress_high` alarms. HRV-suppressed and recent-HRV-drop takeovers must put RMSSD, rolling HRV, trend, and quality before any mild HR context. `hr_hrv_strain` must keep both paired vital lines visible and move pairing diagnostics such as `HR/HRV sync 0s` into audit evidence and structured paired-signal fields so the Pixel Watch 3 center never drops either reason. `HR-only sustained` and `HRV-only sustained` are stress-display evidence, so they require `hasFreshStressInsight(nowMs)` even when another mode such as high HR is selected. This keeps `dynamic_face_evidence` aligned with the reason the face changed while keeping `dynamic_face_visible_lines` actionable.

Health-driven takeovers require positive, non-future timestamps inside their freshness windows. If a bridge file has a metric value without `*_at_ms`, including `stress_at_ms`, the face should stay in normal/Agent mode rather than showing stale health warnings. Accepted HR/HRV samples in bridge and JSONL evidence also carry `heart_rate_age_ms`, `heart_rate_stale`, `heart_rate_stale_after_ms`, `hrv_age_ms`, `hrv_stale`, and `hrv_stale_after_ms`, so Agent can distinguish stale evidence from low-quality, unavailable, or rejected evidence. Exercise HR-only and stress suppression use a 20-minute exercise-context window; general activity evidence can remain fresh for 6 hours, but an old exercise event must not keep suppressing stress. The complication shares `HealthInsightPolicy` with the dynamic face: fresh biking/exercise HR and moving HR take the slot before stress/HRV copy, high/critical rounded display HR can take the slot before stress, and stale/unavailable/rejected HR cannot. Agent dynamic context is not capped below health anymore: local and Agent candidates compare effective 1-100 priority after Agent freshness decay, ties go to local, and protected local modes always win: biking/exercise HR, critical HR, low-battery safety. That means mild HR attention at priority 64 can yield to fresh Agent priority 80, HR 110 at priority 90 beats Agent priority 80, and `heart_rate_rising` remains lower priority unless Agent is stale or lower priority. Fresh step/distance/calorie movement rates are capped again at read/freshness time (`steps_per_min <= 260`, `distance_m_per_min <= 800`, `calories_per_min <= 40`, with calorie movement starting at `4 cal/min`), so malformed bridge/latest files cannot suppress stress or turn high HR into moving-HR mode after the store rejected an artifact. Stress is logged even at low confidence, but the watch face and complication should only treat it as displayable when `stress_displayable=true`; that requires a score, fresh `stress_at_ms`, and `stress_confidence >= 0.55`. Treat `stress_displayable=false` or a missing flag as a hard veto even when score/confidence/timestamp would otherwise pass; `stress_display_blockers` gives the explicit current veto list so Agent does not have to infer low confidence, stale/future/missing timestamp, missing score, producer veto, or fresh exercise/movement suppression from several fields. HR-only stress can cross that threshold only when HRV is unavailable/stale, HR has a mature baseline, at least 3 recent HR samples exist in the 5-minute window, the 1-minute and 5-minute rolling HR averages are both elevated against baseline, no fresh movement/exercise context is present, and `stress_drivers` contains `hr_only_mature_sustained_signal`; current-only spikes should stay logged with `hr_only_not_sustained`, not displayed as stress. HRV-only stress has the same sustained-evidence rule: fresh high-quality RMSSD alone is not enough unless 1-minute and 5-minute rolling RMSSD stress are also elevated; otherwise it stays logged with `hrv_only_not_sustained`. General stress confidence gets a rolling-evidence bump only from usable rolling HR/HRV averages, never from sample counts alone. When stress is not displayable, the complication may still show a fresh reliable suppressed-HRV recovery insight using the same RMSSD thresholds as the `hrv_suppressed` dynamic face, including the rolling confirmation requirement for mature-baseline relative drops; before HR baseline maturity it may show `heart_rate_rising` only for `heart_rate_recent_rise_bpm >= 24`, rounded HR 92-99, and no fresh movement/exercise context, before HRV baseline maturity it may show `hrv_recent_drop` only for `hrv_recent_drop_pct >= 35`, usable quality, and no fresh movement/exercise context, and before either baseline matures it may show `hr_hrv_strain` only when both stronger recent signals are fresh and aligned within 45 seconds. `stress_display_state` is the freshness-aware field for consumers (`invalid`, `unavailable`, `missing_timestamp`, `future`, `stale`, `low`, `logged`, `displayable`, `strong`), and `stress_stale_after_ms` gives the exact expiry for a computed score. `stress_confidence_tier` is confidence-only, so Agent can distinguish analysis evidence from something worth interrupting the watch face for without mistaking a stale high-confidence score for current stress. HRV evidence must carry `hrv_available` plus clean/raw/rejected/low-confidence RR counts and rolling RMSSD average/trend fields in latest, bridge, `stress`, `dynamic_face`, and `complication_insight` logs so unavailable or low-confidence RMSSD never looks more certain than it is. A fresh RMSSD with missing, invalid, or low unusable `hrv_quality` is not fresh evidence: `hrv_fresh=false`, `stress_signal` may include `hrv_q_rejected=missing`, `hrv_q_rejected=invalid`, or `hrv_q_rejected=0.xx`, and no `rmssd=*` evidence should be emitted. Fresh implausible current HR/RMSSD values are not evidence either; shared events set `heart_rate_invalid_value_fresh` or `hrv_invalid_value_fresh`, may include `hr_invalid_value` or `hrv_invalid_value` in `stress_signal`, and never emit `hr=*`, `rmssd=*`, or rolling evidence from those values. Malformed stress scores are not evidence either; fresh malformed scores set `stress_invalid_score_fresh`, emit `stress_invalid_score`, `stress_invalid_at_ms`, `stress_display_state=invalid`, `score_invalid`, and `stress_invalid_score=<raw>` diagnostics, and malformed stress scores never emit accepted `stress_score`, `stress_short_text`, `stress_label`, or `stress_at_ms` from that malformed score. `stress_signature` includes capped fresh `stress_signal` diagnostics as well as fresh `stress_drivers`, so rejected or invalid-vital evidence transitions emit promptly even when no score is available. Fresh HRV availability-only transitions can anchor no-score `stress_at_ms` so `hrv_unavailable_reason_*` / `hrv_waiting_reason_*` drivers remain visible in Drive while current; stale HRV availability reasons remain audit metadata only and must not remain current `stress_signal` or `stress_drivers`. Fresh rejected-HR diagnostics must also be present in bridge, `stress`, `dynamic_face`, and `complication_insight` evidence with `heart_rate_rejected_fresh=true`; this is diagnostic/timestamp based, so non-finite and no-contact rejected HR remain visible by reason even though `heart_rate_rejected_bpm` is omitted. Fresh rejected passive diagnostics must be present with `daily_metric_rejected_fresh` / `user_activity_rejected_fresh`, so ignored artifacts are auditable as seen-and-ignored, not silently absent. Health latest writes notify the recorder service to re-evaluate dynamic face and complication decisions immediately, so JSONL audit events do not wait for the periodic bridge write; events still emit on first decision, mode/content changes, and then 15-minute keepalives while stable. Local HR/stress copy changes update latest/bridge immediately, but the 16-hour battery profile collapses durable `dynamic_face` and `complication_insight` JSONL rows for local value churn until mode/selection changes or the keepalive is due. Complication refresh requests from health updates are throttled to keep Wear OS from being spammed. The bridge, latest health status, `stress` JSONL, `dynamic_face` JSONL, and `complication_insight` JSONL must use shared field writers for mode/signature, visible text, evidence fields, fresh `stress_drivers`, `stress_display_blockers`, movement rate/delta fields, freshness-gated `stress_signal`, rejected-vital/passive diagnostics, HR 1-minute/5-minute sample counts, HRV rolling average/trend fields, baseline status, and `agent_face_*` Drive payload context; normal mode must clear stale face text/colors and stale stress-driver arrays, and current Drive payload writes must clear stale optional `agent_face_*` latest fields when the new payload omits them. Fresh no-score stress suppression drivers, such as exercise or movement context, remain visible in those events but do not make stress displayable; when the model produced audit components, those fresh no-score events still carry sanitized stress model audit fields. `dynamic_face` and `complication_insight` events must also include health upload status/backlog fields (`health_upload_status`, `health_upload_running`, `health_upload_warning`, pending counts/bytes, and last uploaded/failed paths) so Drive can audit whether face decisions were being delivered or were stuck locally. Those events include fresh evidence only plus Agent payload context where applicable, so Drive can audit what the watch actually displayed.
Source-less unavailable HR and unavailable RMSSD must not emit accepted-sample age/stale fields (`heart_rate_age_ms`, `heart_rate_stale`, `heart_rate_stale_after_ms`, `hrv_age_ms`, `hrv_stale`, or `hrv_stale_after_ms`); reserve those markers for tracked accepted samples so Drive consumers do not mistake unavailable data for stale physiological evidence.
`stress_display_state=blocked` is emitted when the score itself is current but hard display blockers such as exercise, movement, `hr_only_not_sustained`, `hr_only_sparse_short_window`, `hrv_only_not_sustained`, `hrv_only_sparse_short_window`, or an explicit legacy `stress_signals_time_skewed` blocker suppress watchface/complication stress display. `stress_confidence_tier` remains confidence-only, so a high-confidence blocked score can still report `strong` there while `stress_display_state` reports `blocked`.
The Agent Face activity, app-rendered watch face, and complication provider merge `files/status/health_latest.json` over `files/status/clawhark_status.json` at read time. This keeps presentation decisions on the newest per-sample health evidence even when the bridge file is between periodic service writes, while preserving recording/upload/words fields from the bridge. When latest health exists, the merge first removes health-owned bridge fields and then overlays the latest file, so omitted latest fields clear stale bridge HR, HRV, stress, movement, activity, capability, and tracker-status values instead of letting old values survive. The raw bridge writer also compares latest health, the previous bridge, and `files/status/stress_latest.json` before writing retained stress, so direct ADB reads of `clawhark_status.json` should show the same newest known stress score as the watchface readers instead of regressing to `STR --`. The app-rendered watch face must honor the same `WatchFaceStatusPresentation` priority before using the full-screen dynamic renderer, so `mic_silenced_by_system=true`, `audio_read_restart_in_flight=true`, and `recorder_enabled=false` cannot be hidden behind HR/stress/Agent dynamic modes. `mic_silenced_by_system=true` must resolve to `Mic muted` even when bridge `recording=false`, as long as the recorder setting is enabled and recorder-attempt fields show the service was actively trying to capture. Use `WatchFaceDecisionSelector` in bridge/audit writers and renderers so, when a safety warning preempts a candidate dynamic face, the `dynamic_face` event logs normal/no takeover and `complication_insight` carries the visible warning.
Recorder safety priority covers both explicit disable and unexpected stopped capture: `recorder_enabled=false` forces `Recorder off`, while `recorder_enabled=true`, `recording=false`, and `audio_read_restart_in_flight=false` forces `Recorder stopped` so normal Drive/Agent copy cannot hide a capture gap.
Fresh HR/HRV availability-only transitions can anchor no-score `stress_at_ms` so unavailable-reason drivers remain visible in Drive while current. Stale HR/HRV availability reasons remain audit metadata only and must not remain current `stress_signal` or `stress_drivers`.
Bridge writes refresh `files/status/health_latest.json` accepted-sample `heart_rate_*stale*` and `hrv_*stale*` fields plus `heart_rate_presentation_*` / `hrv_presentation_*` fields without deleting the sample values, so local latest readers and Drive consumers see when a retained accepted sample has aged out. Accepted telemetry samples refresh their own availability diagnostic timestamps too, so Drive should not explain current recovered data with older unavailable reasons. If `raw_heart_beat_sensor_available=true` but no accepted RMSSD or current availability reason exists, `hrv_presentation_line` should be `HRV waiting beats` with `hrv_presentation_reason=waiting_for_beat_events`, not `no_hrv_path`. If `android_sensor_capabilities_at_ms` is fresh, the stress model and compact `stress_signal` may also use raw heartbeat support as current waiting-HRV evidence (`hrv_unavailable_reason_waiting_for_beat_events`, `hrv_availability_source_android_sensor_manager`, `hrv_unavailable_reason=waiting_for_beat_events`, and `hrv_availability_source=android_sensor_manager`); stale raw sensor snapshots remain audit metadata only and must not anchor current stress evidence, even when a later Health Services snapshot refreshed global `health_capabilities_at_ms`. Shared health evidence writers must clear health-owned optional evidence before writing the current snapshot, including stale availability diagnostics, accepted/rejected vital fields, movement/rate fields, baseline audit fields, stress score/copy fields, stress model audit fields, and optional fresh presentation fields (`heart_rate_presentation_fresh_bpm`, `hrv_presentation_fresh_rmssd_ms`) whenever those fields are not current. Dedicated `stress` events can re-add their own stale or missing-timestamp diagnostic score/copy after the shared writer, but dynamic-face and complication events must not leak stale scores. Dynamic-face and complication JSONL events must preserve runtime/upload fields from `ClawHarkStatus` while writing health evidence from current `HealthMetricsLatest` when available, so status-constructor limits do not drop latest-only Android sensor capability freshness. Dynamic-face bridge fields only serialize a selected takeover when the selected `WatchFaceStatusPresentation` mode matches the dynamic state; a mic, recorder, or other safety preempting presentation is logged as `dynamic_face_mode=normal` while `complication_insight` carries the visible warning.
Uploaded `health_capabilities` events, latest status, bridge status, and health evidence events carry normalized support flags (`heart_rate_measure_supported`, `heart_rate_passive_supported`, daily metric support, and raw heart sensor availability) in addition to raw Health Services type names and raw sensor names. `health_capabilities_at_ms` is a global capability audit timestamp; `android_sensor_capabilities_at_ms` refreshes only after successful Android sensor inventory and gates current raw-heartbeat stress diagnostics. A later successful Android sensor inventory that reports a raw heart sensor absent must clear that sensor's old name, so Drive evidence never combines `*_available=false` with stale hardware names. A failed Android sensor-manager inventory must preserve the previous raw heartbeat/heart-rate support flags and names, matching Health Services measure/passive error behavior, because a transient query failure is not proof of a capability downgrade. Use those flags first when deciding whether a Pixel Watch HR/HRV issue is a capability limit or an app failure, then use the raw sensor names to audit the exact Android sensor inventory.
`Sensor.TYPE_HEART_RATE` is a BPM fallback only. The tracker listens when core vitals permissions are present, writes accepted samples as `heart_rate_source=sensor_type_heart_rate`, and suppresses those samples while fresh Health Services measure/passive HR is current. It can recover from silent primary HR gaps, but it must not be treated as HRV evidence; RMSSD still requires `Sensor.TYPE_HEART_BEAT` beat events.
`Sensor.TYPE_HEART_BEAT` is disabled by default in the 16-hour battery profile; availability/capability evidence remains logged, but continuous raw-beat registration is reserved for explicit HRV experiments. If that experiment is enabled, use the centralized `RecorderBatteryLifePolicy` delay/report-latency values and inspect raw beat availability, rejected-window diagnostics, timestamp quality, and measured battery drain before increasing listener cadence.
While `hrv_available=false`, visible HRV copy should prefer the explicit availability state over malformed pre-beat rejected-window copy. A Pixel Watch in an explicit raw-heartbeat experiment that has registered the listener but has not produced a validated beat event should keep showing `HRV waiting beats`; `HRV timestamp` / `HRV invalid` from missing, future, or malformed raw-beat callbacks remains in `hrv_rmssd_rejected_*` and Drive audit diagnostics. The store must enforce this too: a direct rejected RMSSD write with a missing or future timestamp may preserve an existing accepted HRV window, but it must not upgrade waiting/unavailable HRV into `hrv_available=true`.
Raw fallback sources can replace older raw fallback HR with newer accepted raw HR, but neither raw source may override fresh Health Services measure/passive HR. When a higher-quality HR source reports the same near-duplicate timestamp/value, the store updates latest source/availability without emitting `heart_rate_source_upgrade` and without incrementing baselines or rolling HR sample counts; the analyzer keeps that deprecated event type as stale-build churn evidence. Presentation/audit copy should label `sensor_type_heart_rate` as `Sensor HR` and `sensor_type_heart_beat` as `Beat HR`.
Raw `TYPE_HEART_RATE` startup must be auditable in latest/bridge/Drive evidence through `heart_rate_availability_source=sensor_type_heart_rate` plus `heart_rate_availability_reason=sensor unavailable`, `registration failed`, or `waiting for heart-rate samples`. These diagnostics must not toggle `heart_rate_measure_available` or clear a current non-raw BPM.
The watchface, app health summary, biking Zone 2 mode, and HR complication should keep those raw `TYPE_HEART_RATE` startup states distinct: `waiting for heart-rate samples` displays as `Sensor HR waiting` / `Sensor HR wait`, `sensor unavailable` as `Sensor HR unavailable` / `Sensor HR off`, and `registration failed` as `Sensor HR failed` / `Sensor HR fail`.
Generic Health Services measure unavailability must not erase a current raw-sensor fallback BPM; clear accepted HR only when the current source is `health_services_measure` or legacy source-missing HR. Off-body/contact loss and permission loss still clear contact-dependent HR/HRV across sources.
Rejected raw-heartbeat HRV windows are throttled separately from accepted RMSSD emissions. A noisy/insufficient current window should log diagnostics without pushing out the next accepted RMSSD once enough clean beat intervals return.

Fresh Health Services `UNRELIABLE` or `ACCURACY_LOW` HR rejections clear accepted HR and the rolling HR window, but they do not clear accepted HRV. Only no-contact/off-body paths clear both HR and HRV; they also clear both measure and passive HR availability flags so a stale passive flag cannot mask the off-wrist state. This keeps stale BPM out of stress/watchface decisions while preserving still-valid RMSSD evidence.
If a higher-priority HR source reports the same timestamp/value as an already accepted lower-priority sample but fails accuracy, keep the accepted BPM current and log only the rejected duplicate diagnostics. The rejected duplicate must not overwrite `heart_rate_sample_quality`, baseline status, rolling HR, stress, dynamic face, or complication decisions. Likewise, a lower-priority rejected raw fallback sample that arrives while a higher-priority accepted HR sample is still fresh must refresh `heart_rate_rejected_*` diagnostics without clearing or marking the current accepted primary HR rejected. Only accepted same-or-lower-priority duplicate HR samples may be silently dropped; duplicate low-accuracy, unreliable, no-contact, non-finite, or otherwise rejected samples must still refresh `heart_rate_rejected_*` diagnostics so Drive and the watchface can explain why HR is waiting or stale.
HR JSONL uses Health Services sample timestamps, and daily steps/calories/distance use the Health Services interval end timestamp rather than callback receipt time. The stream includes `health_capabilities` events for Health Services measure/passive data types and Android sensor inventory, so later Drive analysis can distinguish an app failure from a watch/API capability limit. If a capability query throws before the async callback is registered, ClawHark records a `health_capabilities` failure snapshot instead of letting tracker startup die. Accepted HR records carry `heart_rate_source` (`health_services_measure` or `health_services_passive`) plus `heart_rate_accuracy` when Health Services supplies it; if measure and passive callbacks both deliver the same timestamp/value, the store de-duplicates it before it reaches baselines or stress scoring. Accepted HR must be 35-220 bpm with a positive timestamp that is not more than 5 seconds in the future, must not carry Health Services `NO_CONTACT`/`UNRELIABLE`/`ACCURACY_LOW` status, and `heart_rate_available=false` must clear accepted HR sample fields plus the rolling HR window after an unavailable/off-body callback so availability returning cannot resurrect an old HR value; missing availability flags are treated as false by bridge consumers. Finite impossible HR values from Health Services are forwarded to the store and logged as `heart_rate_rejected` rather than silently dropped, except `NO_CONTACT`/`no_sensor_contact` where the rejected BPM is omitted because the value is an off-wrist/contact artifact. Non-finite HR values are also logged as `heart_rate_rejected` with `non_finite_value`, but the invalid `heart_rate_rejected_bpm` number is omitted from JSON so Drive batches remain valid. A sudden jump/drop from the last accepted sample inside 20 seconds is rejected outside fresh exercise context when it exceeds the context-aware allowance; fresh non-exercise movement allows a moderate step so walking/stairs HR is not discarded, while extreme movement jumps are rejected as `abrupt_movement_step` and non-movement jumps remain `abrupt_non_exercise_step`. The non-movement guard tightens once either side is at least 110 bpm. Rejected samples are logged as `heart_rate_rejected` with source/accuracy/reason/previous-sample fields and must not update latest HR, rolling averages, baselines, stress, or dynamic face decisions. Fresh rejected samples are copied into bridge, `stress`, `dynamic_face`, and `complication_insight` evidence under `heart_rate_rejected_fresh`, `heart_rate_rejected_source`, and `heart_rate_rejected_accuracy` diagnostics; the freshness flag is diagnostic/timestamp based, so non-finite and no-contact rejected HR stay auditable by reason even without `heart_rate_rejected_bpm`. Core HR/HRV is permission-separated from passive activity: required recording/core-HR permissions are requested first, then optional `ACTIVITY_RECOGNITION` plus passive/background HR permissions are requested so optional denial cannot block audio or local HR. Missing `ACTIVITY_RECOGNITION` disables passive daily steps/calories/distance and user activity diagnostics, but it must not stop HR/HRV capability diagnostics; continuous measure/raw streams still follow the 16-hour battery policy; conversely, missing core HR permission must not change passive activity diagnostics when `ACTIVITY_RECOGNITION` is granted. If permissions are granted after service start, the app refreshes the newly available Health Services monitors without restarting audio capture. Passive background HR remains a separate diagnostic field (`passive_heart_rate_available`); passive Health Services HR is enabled by the default 16-hour profile and store-throttled for battery; continuous measure HR is an opt-in experiment. When passive HR goes unavailable, accepted HR fields are cleared only if the current accepted `heart_rate_source` is `health_services_passive`; current `health_services_measure` HR stays governed by the primary `heart_rate_available` path. The latest/bridge health payload carries `daily_metrics_available`, `passive_activity_available`, `heart_rate_source`, `heart_rate_accuracy`, `heart_rate_1m_avg_bpm`, `heart_rate_5m_avg_bpm`, `heart_rate_trend_bpm_per_min`, sample counts, `heart_rate_sample_quality`, `heart_rate_rejected_*`, dated daily totals (`steps_daily_at_ms`, `calories_daily_at_ms`, `distance_daily_m_at_ms`), recent `steps_delta`, `steps_delta_window_ms`, `steps_per_min`, `steps_per_min_at_ms`, `calories_delta`, `calories_delta_window_ms`, `calories_per_min`, `calories_per_min_at_ms`, `distance_delta_m`, `distance_delta_window_ms`, `distance_m_per_min`, `distance_m_per_min_at_ms`, movement context diagnostics, activity/exercise freshness (`activity_fresh`, `exercise_fresh`), and rejected passive diagnostics (`daily_metric_rejected_*`, `user_activity_rejected_*`) from a rolling 5-minute window. Fresh exercise context and fresh movement context do not train HR or HRV baselines, and missing-quality, low-quality, or suppressed HRV must not update the RMSSD baseline; workout, walking physiology, or acute stress should be logged without contaminating resting comparisons. Baseline decision and maturity fields (`*_baseline_updated`, `*_baseline_status`, `heart_rate_baseline_samples`, `hrv_baseline_samples`) are exported in latest/bridge status and HR/HRV events so Drive can audit accepted/rejected baseline training and whether personal comparisons are still warming up. Stress confidence and HR/HRV weighting ramp until 8 accepted resting baseline samples, with warmup drivers such as `hr_baseline_warming_1_of_8` or `hrv_baseline_warming_1_of_8` in the stress driver list. If raw-heartbeat HRV is explicitly enabled, listener registration alone is not HRV availability: successful registration writes `hrv_available=false` with `waiting for beat events` and clears accepted/rolling RMSSD; only an actual beat event writes `hrv_available=true`. Accepted HRV RMSSD events use the raw heartbeat sensor event timestamp converted from boot time to wall-clock time, require a positive timestamp no more than 5 seconds in the future, use the most recent RR window targeting about 45 seconds of current clean coverage, are quality-gated, require finite plausible RMSSD in the 0-300 ms range, and include explicit `hrv_quality >= 0.55`, `hrv_sample_quality=accepted`, `hrv_window_ms`, `hrv_window_start_ms`, `hrv_window_end_ms`, `hrv_mean_heart_rate_bpm`, `hrv_clean_rr_count`, `hrv_raw_rr_count`, `hrv_rejected_rr_count`, `hrv_low_confidence_rr_count`, and the RMSSD value. Non-finite RMSSD is logged as rejected diagnostics without writing the invalid number to JSON; finite out-of-range RMSSD is logged as `outside_plausible_range`. `hrv_available=false` must clear accepted RMSSD/SDNN/pNN50 plus rolling RMSSD fields so availability returning cannot resurrect older HRV evidence for HRV scoring, complication HRV evidence, or dynamic-face HRV takeovers; missing `hrv_available` is treated as false too. Low-confidence heartbeat intervals are rejected, older buffered beats must not rescue a current low-confidence or insufficient RR window, and long raw-sensor gaps or non-monotonic heartbeat timestamps are logged as rejected reset windows instead of silently leaving the previous RMSSD current. The first reset after startup/reset is logged immediately, while repeated reset diagnostics are throttled to avoid Drive spam. Gap resets keep the current valid beat as the next anchor; non-monotonic resets drop the anchor so out-of-order queued beats cannot form a new RR window. Missing-quality, low-quality, insufficient, gap-reset, non-monotonic, non-finite, out-of-range, and HR-mismatch current windows are logged as `hrv_rmssd_rejected` plus `hrv_rejected_fresh`/`hrv_rmssd_rejected_*` bridge diagnostics instead of becoming current HRV; these rejected current windows clear accepted `hrv_rmssd_ms`/`hrv_at_ms`, secondary HRV metrics, and rolling RMSSD latest fields. Missing, future, and out-of-order timestamp attempts use the rejected diagnostics path too, but preserve any still-fresh accepted RMSSD because they are not current windows. Stress scoring consumes rolling HR fields plus available accepted quality-gated RMSSD, rolling RMSSD summaries, movement context, `activity_state`, `exercise_type`, and timestamps; if HRV is unavailable, stale, or quality-rejected, only mature sustained HR evidence with `hr_only_mature_sustained_signal` can make the score displayable. Fresh 20-minute exercise context or 3-minute movement context marks stress unavailable rather than calling exertion “stress.” Bridge, `stress`, `dynamic_face`, and `complication_insight` JSONL events include `stress_available`, `heart_rate_available`, `heart_rate_fresh`, `heart_rate_rejected_fresh`, `hrv_available`, `hrv_fresh`, `hrv_rejected_fresh`, `daily_metric_rejected_fresh`, `user_activity_rejected_fresh`, `movement_fresh`, `activity_fresh`, `exercise_fresh`, `stress_fresh`, daily totals with their own `*_at_ms` timestamps, movement rate/delta fields when their own timestamps are fresh, rejected passive reason/source fields when fresh, and a freshness-gated `stress_signal` array; `movement_fresh=true` means either a fresh step/distance/calorie movement context or a fresh non-exercise active activity state, but step-rate, distance-rate, and calorie-rate fields are still included or omitted independently. `exercise_fresh=true` is the 20-minute workout/biking context that suppresses stress and drives either the biking Zone 2 face or the other-exercise HR face; `activity_fresh=true` can remain true for the longer passive activity audit window and must not be treated as stress suppression by itself. `stress_available=false` snapshots are intentional evidence when stress is suppressed or unscorable. Do not use stale, unavailable, missing-availability, rejected, movement-confounded, immature-baseline, low-quality, insufficient-window, or rejected-passive raw vitals to explain a current stress score.

Under the default 16-hour battery profile, passive daily steps/calories/distance are requested when Health Services and permissions support them; `daily_metrics_available=true` is the expected healthy state, and dated totals plus deltas are used for movement reconstruction and stress suppression. One-minute accelerometer `motion_summary` rows add low-cost magnitude/axis stats plus active streak count/duration, so Drive-only evening analysis can separate sustained movement blocks from isolated shakes even when Health Services activity labels are sparse. Passive user-activity callbacks remain enabled for exercise/movement context, but repeated identical states are store-throttled to the 15-minute battery cadence and repeated rejected activity diagnostics are throttled to 30 minutes. Repeated capability and availability diagnostics are throttled before they can produce per-step, per-beat, or repeated unavailable-state JSONL churn.

Biking/cycling activity-state aliases are exercise context, not generic movement. A fresh `activity_state` such as `USER_ACTIVITY_BIKING` or `USER_ACTIVITY_CYCLING` without an explicit `exercise_type` must still set `exercise_fresh=true`, suppress stress classification, and drive the Zone 2 `biking_hr` face.

Latest-health refresh logic must use exact positive integer timestamps from mutable local JSON before recomputing HR/HRV age, freshness flags, rejected/invalid flags, movement context, stress, presentation copy, and baseline suppression. `files/status/health_latest.json` must carry `heart_rate_fresh`, `heart_rate_invalid_value_fresh`, `heart_rate_rejected_fresh`, `hrv_fresh`, `hrv_invalid_value_fresh`, and `hrv_rejected_fresh` beside accepted-sample age/stale markers; `hrv_fresh` requires usable quality, so a low-quality current RMSSD remains auditable but not accepted HRV evidence. Malformed, fractional, negative, or zero local timestamps are not callback times and must not be coerced into fresh evidence during refresh.

Health Services measure/passive batches must be consumed chronologically before the store sees them: HR samples by `timeDurationFromBoot`, and daily steps/calories/distance by interval `endDurationFromBoot`. This protects rolling HR/stress inputs when a callback delivers multiple historical points out of order; samples that are genuinely delayed relative to an already accepted newer sample still go through the rejected diagnostics path below.

Accepted HR previous-sample memory must stay paired. For duplicate, source-priority, abrupt-step, and out-of-order decisions, SharedPreferences is usable only when its last accepted BPM is plausible, its timestamp is positive, and its source is nonblank; otherwise the store falls back to the complete accepted BPM/timestamp/source from `health_latest.json` only when `heart_rate_sample_quality` is absent or accepted. Never mix latest BPM with a stale or partial preference timestamp/source, and never treat a latest sample labeled rejected/unavailable/low-quality as previous accepted HR, because that can falsely reject a fresh Health Services sample as `out_of_order_timestamp` or defer it as lower priority.

HRV-only stress displayability deliberately treats the exact fallback quality floor as visible: when HR is missing/stale, movement and exercise are absent, RMSSD baseline is mature, rolling 1-minute and 5-minute HRV confirm a sustained drop, and `hrv_quality=0.85`, the score must reach `stress_confidence >= 0.55` and set `stress_displayable=true`. Lower quality, immature baselines, missing rolling HRV, movement, or exercise still keep HRV-only stress logged but blocked. Separately, stress model v10 can log `hr_above_recent_<bpm>bpm` / compact `hr_recent_rise=<bpm>bpm` and scalar `heart_rate_recent_rise_bpm` / `heart_rate_recent_rise_reference_bpm` when current accepted HR is at least 12 bpm above a valid 5-minute HR window with at least 3 samples, and `hrv_below_recent_<pct>pct` / compact `rmssd_recent_drop=<pct>pct` plus scalar `hrv_recent_drop_pct` / `hrv_recent_drop_reference_ms` when current RMSSD is at least 20% below a valid 5-minute RMSSD window with at least 3 samples. These recent-window signals can corroborate fresh HR/HRV before long-term personal baselines mature, but they do not bypass HR-only or HRV-only fallback requirements. A stronger current HR rise (`heart_rate_recent_rise_bpm >= 24`) can independently render `heart_rate_rising` as an early watchface/complication attention state only while rounded HR is 92-99, the HR baseline is immature, and movement/exercise context is absent. A stronger current RMSSD drop (`hrv_recent_drop_pct >= 35`) can independently render `hrv_recent_drop` as an early watchface/complication attention state only while HRV baseline is immature, HRV quality is usable, and movement/exercise context is absent. When both stronger recent signals occur together, `hr_hrv_strain` can render only if accepted HR and HRV samples are within 45 seconds and at least one of the two baselines is still immature; skewed samples must fall back to the strongest valid single-signal mode, and fully mature baselines must use the normal stress model path.

HRV heart-rate mismatch rejection should compare the raw-heartbeat window's mean HR against a fresh accepted HR sample near the HRV timestamp, whether the accepted HR sample is just before or just after the HRV window. A slightly later Health Services BPM is still valid provenance for rejecting an impossible RMSSD window; a stale or unavailable BPM is not. Independent raw `Sensor.TYPE_HEART_RATE` can also act as mismatch reference, but fallback HR derived from the same raw heartbeat RR window (`sensor_type_heart_beat`) must not be used as circular evidence against HRV. Source-less, unknown, rejected/unavailable, or low-quality HR sources also must not clear HRV; destructive RMSSD mismatch rejection requires a known independent source label (`health_services_measure`, `health_services_passive`, `health_services`, or `sensor_type_heart_rate`) and accepted `heart_rate_sample_quality` when that quality label is present, so Drive audit can name and trust the reference producer. The HRV window being cleared must also be a real accepted raw-beat window with `hrv_available=true`, nonblank `hrv_source`, and absent or accepted `hrv_sample_quality`; source-missing or low-quality HRV remnants are provenance faults, not mismatch candidates. The check is arrival-order independent: if the HRV window was accepted first and the nearby conflicting Health Services HR sample arrives later, the later HR sample must log `hrv_heart_rate_mismatch`, clear the accepted RMSSD/rolling HRV fields, and preserve the rejected HRV sample timestamp plus reference-HR timestamp for Drive audit.

When `movement_fresh=true`, consumers should read `movement_source` before using `movement_at_ms`: `steps_per_min` maps to `steps_per_min_at_ms`, `distance_m_per_min` maps to `distance_m_per_min_at_ms`, `calories_per_min` maps to `calories_per_min_at_ms`, `activity_state` maps to fresh reliable walking/running/cycling activity, and `summary` means only summary `movement_active`/`movement_at_ms` was available with no underlying rate/activity detail fields. Latest status now writes `movement_source` beside `movement_active`/`movement_at_ms` too, and clears it when movement becomes stale, so `health_latest.json` can be audited without waiting for a JSONL event. A fresh summary and generic `USER_ACTIVITY_ACTIVE` are audit-only; they must not hide stress or select moving-HR UI without corroborating rate/activity/exercise evidence. A fresh summary must not override stale detail fields.

Delayed/out-of-order Health Services HR callbacks with timestamps older than the last accepted HR sample are logged as `heart_rate_rejected` with `out_of_order_timestamp`. `heart_rate_rejected_at_ms` is the decision time used for freshness, while `heart_rate_rejected_sample_at_ms` preserves the original Health Services timestamp. Parsed rejected HR timestamps must be valid positive integers; malformed, fractional, negative, or zero timestamps keep the rejected reason/value audit-only and must not create rejected-HR copy, `heart_rate_rejected_fresh`, stress signal entries, Drive fields, or face decisions. With valid timestamps, delayed callbacks remain visible through rejected-HR diagnostics and `heart_rate_rejected_fresh`, but must not update latest HR, rolling averages, baselines, stress, dynamic face, or complication decisions.

Delayed/out-of-order accepted raw-heartbeat HRV windows older than the latest accepted RMSSD sample are logged as `hrv_rmssd_rejected` with `out_of_order_timestamp`. `hrv_rmssd_rejected_at_ms` is the decision time used for `hrv_rejected_fresh`, `hrv_rmssd_rejected_sample_at_ms` preserves the raw heartbeat window timestamp, and `hrv_rmssd_rejected_previous_ms` / `hrv_rmssd_rejected_previous_at_ms` identify the accepted RMSSD window that was protected. Parsed rejected HRV timestamps and window bounds must be valid positive integers; malformed, fractional, negative, or zero timestamps keep rejected HRV audit-only and must not create rejected-HRV copy, `hrv_rejected_fresh`, stress signal entries, Drive fields, or face decisions. With valid timestamps, delayed windows refresh only rejected diagnostics; they do not replace or clear the protected current HRV, rolling RMSSD summary, train baselines, feed stress, or drive the face.

Delayed/out-of-order daily steps/calories/distance or passive activity callbacks older than the latest accepted timestamp for that same metric/activity stream are logged as `daily_metric_rejected` / `user_activity_rejected` with `out_of_order_timestamp`. The original source timestamp remains in `daily_metric_rejected_sample_at_ms` / `user_activity_rejected_sample_at_ms`; these rejected callbacks must not roll back daily totals, movement/exercise context, baselines, stress, dynamic face, or complication decisions.

Accepted raw-heartbeat HRV events also include `hrv_sdnn_ms` and `hrv_pnn50_pct` from the same cleaned NN interval window, plus rolling RMSSD evidence (`hrv_1m_avg_ms`, `hrv_5m_avg_ms`, `hrv_trend_ms_per_min`, `hrv_1m_samples`, `hrv_5m_samples`). They are freshness-gated with RMSSD in bridge, `stress`, `dynamic_face`, and `complication_insight` evidence. Stress scoring treats SDNN/pNN50 only as small same-window corroborating signals around RMSSD, not as separate baselined primary metrics. Shared Drive audit evidence for stress includes the accepted HRV quality, SDNN, and pNN50 lines when they contributed to the same RMSSD window, even when the tiny WFF center caps the visible stress copy. Current-window HRV unavailability or rejection clears accepted RMSSD, secondary HRV metrics, and rolling RMSSD summaries together.

Daily step/distance/calorie counter resets clear the corresponding rate/delta fields. Implausible positive counter jumps also clear movement-rate evidence instead of being treated as current motion: `steps_per_min` is capped at 260, `distance_m_per_min` is capped at 800, and `calories_per_min` is capped at 40 with movement starting at 4 cal/min. Unknown daily metric names, non-finite values, negative totals, missing timestamps, and future timestamps are logged as `daily_metric_rejected`; blank passive activity states, missing timestamps, and future timestamps are logged as `user_activity_rejected`. Rejected passive samples do not update accepted latest vitals, movement context, exercise context, baselines, stress, dynamic face, or complication decisions; only `daily_metric_rejected_*` / `user_activity_rejected_*` diagnostics refresh, and bridge, `stress`, `dynamic_face`, and `complication_insight` events expose them behind `daily_metric_rejected_fresh` / `user_activity_rejected_fresh`. `daily_metrics_available=false` also clears step/distance/calorie rate and delta evidence while keeping dated daily totals for audit; `passive_activity_available=false` clears activity/exercise context. A previous fresh movement burst, counter artifact, rejected passive sample, or exercise state must not survive source unavailability and continue suppressing stress or explaining a dynamic face.

Latest/bridge readers and shared health evidence writers apply the same accepted-field bounds when parsing or serializing status: daily totals and movement rates without valid positive integer sample timestamps are dropped, negative or non-finite daily totals are dropped, movement rates outside accepted bounds (`steps_per_min <= 260`, `distance_m_per_min <= 800`, `calories_per_min <= 40`) are dropped, `calories_per_min < 4` remains valid telemetry but is not movement context, and dependent timestamps/deltas are cleared with the rejected value. A malformed status JSON or in-memory status object must not reintroduce an impossible counter artifact into Drive evidence or the live face.

`movement_at_ms` must be the selected movement audit timestamp named by `movement_source`: `steps_per_min_at_ms`, `distance_m_per_min_at_ms`, `calories_per_min_at_ms`, fresh reliable active `activity_at_ms`, or summary-only `movement_at_ms` when no underlying movement detail fields are present. Summary-only movement remains audit-only and must not suppress stress or select `movement_hr`. Do not refresh it to callback receipt time or an unrelated passive sample time, because that extends movement freshness and can make audit evidence look current after motion has expired.

## Screenshots

For UI work, verify actual watch pixels:

```bash
adb -s "$SERIAL" exec-out screencap -p > /tmp/clawhark-ui.png
```

Inspect the image before claiming visual success. First-screen requirements:

- title visible
- recording status visible
- primary recording control fully visible and tappable
- no text clipped
- scroll affordance present when secondary sections are below the fold

## Post-Transcription Review

After every successful transcription, confirm the expected transcript file exists and can be read. Any downstream action extraction, summarization, or routing is application-specific and should live outside this generic ClawHark repo.
