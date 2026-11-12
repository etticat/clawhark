# Watch Support and Hardware Choice

Last researched: 2026-05-24. Samsung Health Sensor SDK sources rechecked on 2026-05-24; broader device sources were rechecked on 2026-05-21.

This document is for choosing watches for ClawHark. ClawHark is not just a health dashboard: it needs a Wear OS app runtime, an always-on microphone foreground service, Health Services heart-rate/activity data, reliable Google Drive sync, and preferably real inter-beat intervals for HRV.

For a user-facing supported-device matrix and buying defaults, see [Supported Devices](SUPPORTED_DEVICES.md). For a shorter buying-oriented shortlist, see [Watch Selection Research](WATCH_SELECTION.md). This file remains the deeper support and verification reference.

The current official-source proof trail is in [Supported Devices: Official Source Evidence Ledger](SUPPORTED_DEVICES.md#official-source-evidence-ledger). When a vendor page changes, update that ledger first, then adjust the support tiers and run cards here only if the ClawHark evidence requirements change.

The 2026-05-21 Round 2 and Round 3 source rechecks reopened the purchase-critical official pages for Pixel Watch 4, Android Health Services, Samsung Health Sensor SDK, Samsung Galaxy Watch Ultra, Xiaomi Watch 5, OPPO Watch X3, OnePlus Watch 4, and Garmin Health SDK. No support level changed because no new watch produced ClawHark artifacts. Treat the official source pages as test-priority evidence only; L3/L4/L5 support still comes from the exact watch's installed app, selected WFF face, unsilenced microphone, `health_latest.json`, Drive JSONL, watchface screenshot, and measured battery run.

The 2026-05-22 Round 4 source recheck reopened Samsung Health Sensor SDK data specs, permissions, `HealthTrackerType`, and `ValueKey.HeartRateSet` for the Watch5 Pro deploy-readiness pass. No support promotion changed. The implementation remains aligned with Samsung's documented `HEART_RATE_CONTINUOUS` IBI fields and permission split, but Watch5 Pro still needs a physical L3/L4 artifact packet before it becomes more than an affordable Samsung IBI/RMSSD lab target.

The 2026-05-22 Round 5 source recheck reopened Samsung's overview/download page, app-module import guide, permission guide, developer-mode guide, and `ValueKey.HeartRateSet` during the Watch5 Pro predeploy verifier pass. Samsung's page currently labels the SDK download v1.4.1, the app-module guide still names the local library `samsung-health-sensor-api.aar`, and Samsung's developer-mode guidance means unregistered debug APKs can hit `SDK_POLICY_ERROR` until Samsung Health Platform developer mode or Samsung approval/signature registration is in place. No support promotion changed. The verifier now makes the remaining proof explicit: locally licensed Samsung AAR present, ADB watch connected, package/watchface installed, permissions granted, Samsung tracker flags emitted, accepted IBI/RMSSD rows written, mic unsilenced in `dumpsys audio`, and screenshot inspected.

The 2026-05-24 Round 7 source recheck re-opened Samsung's official overview/download, app-module import, data-specification, permission, developer-mode, `HealthTrackerType`, and `ValueKey.HeartRateSet` pages for the final Watch5 Pro install-readiness pass. No implementation change or support promotion was needed: Samsung still labels the Sensor SDK download v1.4.1, the imported library is still `samsung-health-sensor-api.aar`, `HEART_RATE_CONTINUOUS` still carries HR plus IBI, raw/advanced trackers still require Samsung additional health-data permission on current Android targets, and unregistered debug installs still need Samsung Health Platform developer mode or approval/signature registration before `SDK_POLICY_ERROR` can be blamed on ClawHark.

The 2026-05-23 Pixel Watch war-log bundle (`~/Downloads/clawhark-war-logs-20260523-155423/`) showed the microphone path stayed healthy while non-audio telemetry dominated drain: observed drain was about 22-23%/h, projecting roughly 4.5 hours instead of the 16-hour target; health JSONL contained 12,735 daily metric rows, 5,831 stress rows, 3,129 accepted HR rows, and 3,829 rejected HR rows over about 2.3 hours; audio chunks were still rotating every 5 minutes. The current 16-hour profile responds by keeping continuous mic capture, but moving audio chunks to 30 minutes, blocking mic reads to 10 seconds, capping recording uploads at least once every 30 minutes with small budgeted batches, health JSONL and investigation log uploads plus Agent Face sync to 30 minutes, full status snapshots to 15 minutes, battery telemetry to 1 hour, deferring startup audio uploads, disabling continuous Health Services measure, raw Android HR/heartbeat, Samsung EDA, and raw Samsung PPG by default, enabling Samsung IBI-derived HRV where supported, keeping passive Health Services HR plus passive user activity and passive daily movement metrics enabled for local dynamic takeovers and exercise/movement context, keeping one-minute accelerometer motion summaries independent of optional health permissions, keeping derived movement rates fresh across the 15-minute battery cadence, throttling repeated rejected health diagnostics, and collapsing local dynamic-face/complication value churn into 15-minute durable-event keepalives while latest/bridge evidence stays current.

## Bottom Line

Use **Pixel Watch 3** as the required baseline because it is the active target in this repo and is already proven with the current ClawHark install path. If buying new hardware today, **Pixel Watch 4 45mm** is the lowest-risk Google/Wear OS daily-driver upgrade because it keeps the same Google ecosystem while improving battery headroom, microphone/runtime compatibility, and Wear OS 6 support. For true HRV/stress research, **Samsung Galaxy Watch Ultra** is the best battery-first Samsung lab, **Galaxy Watch8/Watch8 Classic** is the current-sensor Samsung lab, and **Galaxy Watch5 Pro** is the affordable IBI/RMSSD lab. Samsung publicly documents inter-beat interval, raw PPG, ECG, EDA, and other sensor access through Samsung Health Sensor SDK, but Watch8 is the current EDA/MF-BIA lane while Watch5 Pro is an IBI-focused buy. For a pure continuous-microphone battery experiment, **Xiaomi Watch 5** is now the strongest official Wear OS battery prior found; **OPPO Watch X3 / OnePlus Watch 4** remains the next battery-lab class. All still need ClawHark L3/L5 proof and have no public live IBI/raw PPG developer path comparable to Samsung.

Do not buy Xiaomi/OnePlus/OPPO, TicWatch, Garmin, Polar, Suunto, COROS, Amazfit/Zepp, Huawei, Fitbit, Oura, WHOOP, or Apple Watch expecting them to replace the ClawHark recorder/watchface path without proof. Xiaomi/OnePlus/OPPO watches are legitimate Wear OS battery experiments; Garmin/Polar/Suunto/COROS/Oura/WHOOP/Fitbit can be useful companion data sources; Amazfit/Zepp, Huawei, and Apple are separate-platform research paths. Each still fails or has not proven one of the core production requirements: current ClawHark app/WFF runtime, public real-time IBI/HRV access, or always-on microphone recording under our app.

## Purchase Shortlist

Use this table when the decision is "what should we actually put on a wrist next?" Scores are ClawHark-specific, not generic smartwatch rankings.

| Rank | Device | Buy/test for | Why | Blocking proof before promotion |
| --- | --- | --- | --- | --- |
| 1 | Pixel Watch 3 | Shipping baseline | Current target for app install, WFF face, Drive/Agent center, microphone recorder, Health Services HR, and daily metrics | Keep proving active unsilenced MIC, fresh HR, visible battery, and 3-4 Drive-sourced center lines after every install |
| 2 | Pixel Watch 4 45mm | Lowest-risk daily-driver upgrade | Same Google/Wear OS path, Wear OS 6, integrated mic, 455 mAh battery, and official 40h AOD / 72h Battery Saver rating | Must reach Pixel Watch 3 L3: app + face + Drive center + mic + Health Services artifacts |
| 3 | Galaxy Watch Ultra | HRV/stress lab with battery headroom | Samsung Health Sensor SDK documents continuous IBI and raw PPG, and Ultra has the strongest Samsung battery class: 590 mAh plus 100h Power Saving / 48h Exercise Power Saving marketing | Must prove ClawHark install/watchface, unsilenced mic, SDK permission grant, IBI/raw PPG samples, accepted HRV JSONL, and acceptable battery drain |
| 4 | Galaxy Watch8 44mm or Watch8 Classic | Mainstream Samsung HRV lab | Current Samsung Wear OS line; Watch8 44mm is 435 mAh, Classic is 445 mAh, and Samsung docs put EDA/MF-BIA on Watch8-series-or-later | Same Samsung SDK proof as Ultra; do not promote from consumer Samsung Health stress/HRV labels |
| 5 | Galaxy Watch5 Pro | Affordable Samsung IBI/RMSSD lab | Same Galaxy Watch4+ SDK IBI path, official 590 mAh battery class, and usually lower used/refurb price than current Samsung watches | No Watch8 EDA/MF-BIA expectation; must prove firmware, used-battery health, SDK permission grant, `samsung_health_sensor_ibi`, and mic-plus-SDK drain |
| 6 | Xiaomi Watch 5 | Battery experiment only | Global Wear OS by Google class with 930 mAh hardware, 6-day smart / 4-day AOD smart / 18-day saver claims, microphone support, and Snapdragon W5 Gen 1 + BES2800BP dual-chip architecture | No public Xiaomi raw PPG/IBI developer path found; must prove foreground mic, WFF refresh, Health Services cadence, Drive sync, and exact global SKU behavior |
| 7 | OPPO Watch X3 / OnePlus Watch 4 | Battery experiment only | 2026 Wear OS 6 dual-engine class with OPPO-verified 646 mAh hardware and official 5-day smart / 3-day heavy-use / 16-day power-saver claims | No public OPPO/OnePlus raw PPG/IBI developer path found; must prove foreground mic, WFF refresh, Health Services cadence, and Drive sync under dual-engine behavior |
| 8 | OnePlus Watch 3 | Older battery experiment | Wear OS 5 and official 5-day smart / 3-day heavy-use claims still make it useful if discounted or already owned | Superseded as first battery buy by Xiaomi Watch 5 and OPPO Watch X3 / OnePlus Watch 4; still no public OnePlus raw PPG/IBI developer path |
| Companion | Garmin, Polar, Suunto, COROS, Oura, WHOOP, Fitbit | Agent recovery context | Strong post-hoc recovery/HRV/sports ecosystems, but not the current Wear OS recorder/watchface runtime | Treat as delayed/provenance-tagged context; do not let companion HRV interrupt the live face until latency is measured |
| Separate platform | Amazfit/Zepp, Huawei, Apple Watch | Future product research | Strong batteries or health ecosystems can be useful, but they use different runtimes and app models | Do not promote without a separate app/runtime/upload design |

## 2026 Research Snapshot

ClawHark has a narrower hardware target than a generic health app. A good device must satisfy five constraints at once:

1. **Wear OS app + WFF watchface runtime:** needed for the ClawHark app package, WFF face, complications, and Google Drive sync.
2. **Foreground microphone behavior:** the watch must allow an unsilenced microphone foreground service after user-visible re-arm.
3. **Health Services baseline:** portable HR, daily steps/calories/distance, activity, and exercise context should come through AndroidX Health Services.
4. **Real HRV path:** either Android `Sensor.TYPE_HEART_BEAT`, a vendor SDK with IBI/raw PPG, or a post-hoc API with clear latency/provenance.
5. **Battery headroom:** continuous mic + health + WFF face is harsher than normal smartwatch use.

Current source-backed findings:

- Google Pixel Watch 4 official specs list Wear OS 6, integrated mic/speaker, 41mm 325 mAh with up to 30h AOD / 48h Battery Saver, and 45mm 455 mAh with up to 40h AOD / 72h Battery Saver. It also keeps the same Pixel/Fitbit sensor family: multi-path optical HR, ECG-compatible electrical sensors, cEDA, skin temperature, SpO2, accelerometer/gyro/barometer/magnetometer, dual-frequency GPS, Snapdragon W5 Gen 2, and the Cortex-M55 co-processor. Source: <https://store.google.com/product/pixel_watch_4_specs?hl=en-US>
- Pixel Watch 3 remains the code baseline because this repo targets it directly. Google specs list Wear OS, integrated mic, multi-path optical HR, ECG-compatible electrical sensors, cEDA, skin temperature, SpO2, accelerometer/gyro/barometer/magnetometer, 41mm 307 mAh, 45mm 420 mAh, and up to 24h AOD / 36h Battery Saver for both sizes. Source: <https://store.google.com/us/product/pixel_watch_3_specs>
- Android Health Services is still the portable Wear OS data contract for heart rate, passive/daily metrics, and exercise/activity evidence; it does not guarantee beat-to-beat intervals or vendor stress scores. Source: <https://developer.android.com/health-and-fitness/health-services/compatibility>
- Samsung Health Sensor SDK is the only mainstream Wear OS vendor path found with public docs for raw PPG plus heart rate including inter-beat intervals. It supports Galaxy Watch4 and later Samsung Wear OS watches, exposes `HEART_RATE_CONTINUOUS` with IBI at 1 Hz and `PPG_CONTINUOUS` green/IR/red PPG at 25 Hz, and uses a continuous tracker designed to reduce CPU wakeups. ClawHark now has an optional reflection-based Samsung path: add `samsung-health-sensor-api.aar` under `app/libs/`, install on a Samsung watch, and the app logs SDK availability, Health Platform connection state, tracker types, started tracker types, tracker start errors, `samsung_heart_rate_ibi_supported`, `samsung_heart_rate_tracker_started`, `samsung_ppg_continuous_supported`, `samsung_eda_continuous_supported`, `samsung_eda_tracker_started`, and `samsung_mf_bia_on_demand_supported` in latest/bridge/Drive evidence. Under the default 16-hour battery profile ClawHark starts `HEART_RATE_CONTINUOUS` for Samsung IBI-derived HRV, keeps Watch8 `EDA_CONTINUOUS` and raw `PPG_CONTINUOUS` off, logs full Samsung HR/status/IBI/status stream samples as `samsung_heart_rate_continuous` evidence on the profiled 1-minute cadence, and records `samsung_heart_rate_continuous_hrv_enabled`, `samsung_eda_continuous_tracking_enabled`, `continuous_samsung_health_sensor_tracking_enabled`, `samsung_heart_rate_continuous_hrv_emit_interval_ms`, and `samsung_heart_rate_continuous_diagnostic_interval_ms` in battery-profile evidence. Raw PPG/MF-BIA remain capability-only by default for battery and on-demand-measurement reasons. On current Android targets, Samsung documents `HEART_RATE_CONTINUOUS` under the platform heart-rate permission, while raw `PPG_CONTINUOUS`, EDA, MF-BIA, ECG, and related advanced trackers require Samsung's `com.samsung.android.hardware.sensormanager.permission.READ_ADDITIONAL_HEALTH_DATA`; treat raw-PPG research as gated until permission grant and real SDK output are proven in ClawHark artifacts. For unregistered debug APKs, enable Samsung Health Platform developer mode or complete Samsung approval/signature registration before treating `SDK_POLICY_ERROR` as a ClawHark tracker failure. EDA and multi-frequency BIA are Watch8-series-or-later capabilities in the current SDK docs. Sources: <https://developer.samsung.com/health/sensor/guide/introduction.html>, <https://developer.samsung.com/health/sensor/guide/data-specifications.html>, <https://developer.samsung.com/health/sensor/guide/permission-request.html>, <https://developer.samsung.com/health/sensor/guide/developer-mode.html>, <https://developer.samsung.com/health/sensor/api-reference/com/samsung/android/service/health/tracking/data/HealthTrackerType.html>, <https://developer.samsung.com/health/sensor/api-reference/com/samsung/android/service/health/tracking/data/ValueKey.HeartRateSet.html>, <https://developer.samsung.com/health/sensor/api-reference/com/samsung/android/service/health/tracking/data/ValueKey.EdaSet.html>
- Samsung Watch8 gives a current mainstream Samsung Wear OS 6 device path with 325 mAh / 435 mAh battery classes and up to 30h AOD; Watch8 Classic is a 445 mAh class device, Watch Ultra is the large-battery current Samsung path at 590 mAh with up to 100h Power Saving / 48h Exercise Power Saving marketing, and Watch5 Pro is the affordable older 590 mAh Samsung IBI/RMSSD option. Samsung's support guidance also says non-Samsung Android pairing can have limited Samsung-created features, and Samsung Health Monitor ECG/IHRN/sleep apnea features are Samsung-phone-only, so the paired phone is part of the evidence packet for any Samsung HRV buy. Sources: <https://www.samsung.com/us/watches/compare/>, <https://www.samsung.com/us/watches/galaxy-watch8/>, <https://www.samsung.com/us/watches/galaxy-watch-ultra/>, <https://news.samsung.com/global/samsung-leads-holistic-health-innovation-with-galaxy-watch5-and-galaxy-watch5-pro>, <https://www.samsung.com/us/support/answer/ANS10004668/>
- Xiaomi Watch 5 is now the largest official Wear OS battery prior found. Xiaomi's global pages list Wear OS by Google, a 930 mAh nominal battery, Snapdragon W5 Gen 1 plus BES2800BP dual-chip architecture, 2 GB RAM / 32 GB storage, microphone and speaker support, PPG and EMG sensors, dual-band GNSS, 6 days smart mode, 4 days AOD smart mode, and 18 days power saver. No comparable public Xiaomi raw PPG/IBI SDK was found, so this is a battery experiment, not an HRV answer. Sources: <https://www.mi.com/global/product/xiaomi-watch-5/?skupanel=1>, <https://www.mi.com/ae-en/product/xiaomi-watch-5/specs/>
- OPPO Watch X3 / OnePlus Watch 4 is the next Wear OS battery outlier class. OPPO's Watch X3 specs list Wear OS 6, 646 mAh battery, Snapdragon W5 plus BES2800BP dual-engine architecture, 2 GB RAM / 32 GB storage, Google Play, Google Wallet, Google Maps, Bluetooth calling, optical HR and SpO2, wrist temperature, dual-band GNSS, and up to 5 days smart mode / 3 days heavy use / 16 days power saver. OnePlus's Watch 4 page presents the same 5-day smart / 16-day power-saver battery class and dual-engine Snapdragon W5/BES2800 architecture. No comparable public OPPO/OnePlus raw PPG/IBI SDK was found, so this class is a battery experiment, not an HRV answer. Sources: <https://www.oppo.com/en/accessories/watch-x3/specs/>, <https://www.oppo.com/en/newsroom/press/oppo-launches-watch-x3/>, <https://www.oneplus.com/global/oneplus-watch-4>
- OnePlus Watch 3 remains a useful older battery experiment if already owned or deeply discounted: OnePlus advertises Wear OS 5, 5-day smart-mode battery, 3-day heavy use, 16-day power saver, and dual-engine behavior. No comparable public raw PPG/IBI SDK was found. Sources: <https://www.oneplus.com/us/oneplus-watch-3>, <https://www.oneplus.com/us/oneplus-watch-3-43mm>
- Mobvoi TicWatch Atlas documents Wear OS 4, an integrated microphone, 628 mAh battery, Snapdragon W5+ Gen 1, dual display, up to 90 hours Smart Mode, up to 45 days Essential Mode, and typical PPG/SpO2/skin-temperature sensors. It is a plausible endurance/compatibility loaner, but no public Mobvoi live IBI/raw PPG developer path was found, and software-support confidence is lower than Pixel/Samsung. Source: <https://www.mobvoi.com/us/pages/ticwatchatlas>
- Garmin is excellent for health research but not for the ClawHark watchface/mic runtime. Garmin Health SDK documents real-time streams including heart rate, stress, accelerometer, enhanced beat-to-beat intervals, and battery percentage, but this is a separate Garmin integration path. Source: <https://developer.garmin.com/health-sdk/overview/>
- Polar, Suunto, and COROS are companion sports/recovery candidates, not recorder watches. Polar AccessLink documents post-sync continuous HR and training HR/RR data; Suunto API pages document workout FIT and 24/7 data; COROS documents consumer HRV Index and Wellness Check HRV/stress. None provide the current Wear OS app, WFF face, Android foreground microphone service, Health Services bridge, or Drive face loop. Sources: <https://www.polar.com/accesslink-api/>, <https://apizone.suunto.com/>, <https://apizone.suunto.com/apis>, <https://support.coros.com/hc/en-us/articles/360058469472-Heart-Rate-Variability-HRV>, <https://support.coros.com/hc/en-us/articles/22933466501012-Wellness-Check>
- Amazfit/Zepp and Huawei are separate ecosystems. Zepp OS supports its own watch faces and mini programs for Amazfit devices, while Huawei Health Kit is an HMS/HarmonyOS health ecosystem. They are not drop-in Android Wear OS + WFF + Health Services targets for this repo. Sources: <https://docs.zepp.com/docs/intro/>, <https://docs.zepp.com/docs/v2/reference/related-resources/device-list/>, <https://developer.huawei.com/consumer/en/hms/huaweihealth/>
- Oura Ring 4 is strong for recovery context and battery, with Oura documenting 5-8 days depending on use. Oura API scopes include daily summaries and time-series heart rate, but it is cloud/post-hoc and not a live watchface recorder. Sources: <https://support.ouraring.com/hc/en-us/articles/35694051065235-Oura-Ring-4-Battery-Life>, <https://cloud.ouraring.com/docs/authentication>
- WHOOP is also companion-only for Agent: WHOOP support lists a 14-day estimated battery for WHOOP 5.0/MG, and the API includes recovery data with RMSSD HRV and resting HR, but there is no Wear OS ClawHark runtime. Sources: <https://support.whoop.com/s/article/Battery-Pack-and-Charging-Common-Questions>, <https://developer.whoop.com/api/>
- Apple Watch Ultra 3 is a strong wearable but the wrong platform for this repo. Apple lists up to 42h normal use / 72h Low Power Mode, and HealthKit exposes HRV as SDNN, not ClawHark's Android/Wear OS RMSSD pipeline. Sources: <https://www.apple.com/apple-watch-ultra-3/specs/>, <https://developer.apple.com/documentation/healthkit/hkquantitytypeidentifier/heartratevariabilitysdnn>

Interpretation: **Pixel Watch 3 remains the acceptance target, Pixel Watch 4 45mm is the safest Google daily-driver upgrade, Samsung Galaxy Watch Ultra / Watch8 are the justified current HRV research purchases, Watch5 Pro is the affordable Samsung IBI/RMSSD buy, and Xiaomi Watch 5 / OPPO Watch X3 / OnePlus Watch 4 are battery experiments until ClawHark L3/L5 recorder/face behavior is proven.**

## Current Recheck Outcome

Primary sources were re-opened on 2026-05-21 during this ClawHark pass. The main change versus 2026-05-20 is that Xiaomi Watch 5 now has the highest official Wear OS battery prior, with OPPO Watch X3 / OnePlus Watch 4 still ahead of OnePlus Watch 3 as the next battery-only experiment.

- **Pixel Watch 3 remains the required acceptance target.** Google's Pixel Watch 3 specs still support the repo baseline assumptions: Wear OS 5, integrated mic/speaker, optical HR sensor family, 307 mAh / 420 mAh battery classes, 24h AOD rating, and 36h Battery Saver. This does not prove live HRV; ClawHark artifacts still decide whether Android exposes raw heartbeat events. Source: <https://store.google.com/us/product/pixel_watch_3_specs?hl=us>
- **Pixel Watch 4 45mm remains the safest Google upgrade.** Google's Pixel Watch 4 specs still list Wear OS 6, integrated mic/speaker, Snapdragon W5 Gen 2, Cortex-M55, and the larger 45mm 455 mAh class with 40h AOD / 72h Battery Saver. It is an upgrade candidate for battery/runtime headroom, not an HRV promotion until ClawHark sees raw beat/IBI evidence. Source: <https://store.google.com/product/pixel_watch_4_specs?hl=en-US>
- **Samsung remains the only mainstream Wear OS HRV research path with public vendor docs.** Samsung Health Sensor SDK still documents `HEART_RATE_CONTINUOUS` with IBI at 1 Hz and `PPG_CONTINUOUS` raw green/IR/red PPG at 25 Hz; the permission page still separates platform `READ_HEART_RATE` from Samsung `READ_ADDITIONAL_HEALTH_DATA` for raw/advanced trackers on current Android targets. Sources: <https://developer.samsung.com/health/sensor/guide/data-specifications.html>, <https://developer.samsung.com/health/sensor/guide/permission-request.html>
- **Samsung Watch8, Watch5 Pro, and Ultra remain lab candidates, not automatic replacements.** Samsung's Watch8 page still lists 325 mAh / 435 mAh with up to 30h AOD, Ultra still advertises up to 100h Power Saving plus up to 48h Exercise Power Saving, and Watch5 Pro launch specs list a 590 mAh battery class. Those are useful priors, but ClawHark still needs app install, WFF face, unsilenced mic, SDK permission, and accepted HRV JSONL before promotion. Sources: <https://www.samsung.com/us/watches/galaxy-watch8/>, <https://www.samsung.com/us/watches/galaxy-watch-ultra/>, <https://news.samsung.com/global/samsung-leads-holistic-health-innovation-with-galaxy-watch5-and-galaxy-watch5-pro>
- **Xiaomi Watch 5 is the current highest battery-prior experiment only.** Xiaomi's official global/spec pages list Wear OS by Google, 930 mAh nominal capacity, 6-day smart mode, 4-day AOD smart mode, 18-day saver mode, microphone support, and Snapdragon W5 Gen 1 plus BES2800BP dual-chip architecture. No public Xiaomi raw PPG/IBI developer path was found. Sources: <https://www.mi.com/global/product/xiaomi-watch-5/?skupanel=1>, <https://www.mi.com/ae-en/product/xiaomi-watch-5/specs/>
- **OPPO Watch X3 / OnePlus Watch 4 remains a current battery experiment only.** OPPO's official specs list Wear OS 6, a 646 mAh battery, 5-day smart-mode, 3-day heavy-use, 16-day power-saver, Google Play, and dual-engine Snapdragon W5/BES2800BP architecture. OnePlus's official Watch 4 page lists the same 5-day/16-day endurance class and dual-engine story. No public OPPO/OnePlus raw PPG/IBI developer path was found. Sources: <https://www.oppo.com/en/accessories/watch-x3/specs/>, <https://www.oppo.com/en/newsroom/press/oppo-launches-watch-x3/>, <https://www.oneplus.com/global/oneplus-watch-4>
- **OnePlus Watch 3 is now the older battery experiment.** The official page still advertises Wear OS by Google and 5-day Smart Mode under first-party assumptions, but no public OnePlus raw PPG/IBI developer path was found. Source: <https://www.oneplus.com/us/oneplus-watch-3>
- **Garmin/Polar/Suunto/COROS/Oura/WHOOP remain companion paths; Amazfit/Huawei/Apple remain separate-platform paths.** Garmin's SDK can stream enhanced beat-to-beat intervals, Polar and Suunto expose useful post-sync sports data, COROS documents consumer HRV/stress, and Oura/WHOOP expose recovery context after sync. None run the current Android/WFF recorder stack. Sources: <https://developer.garmin.com/health-sdk/overview/>, <https://www.polar.com/accesslink-api/>, <https://apizone.suunto.com/apis>, <https://support.coros.com/hc/en-us/articles/360058469472-Heart-Rate-Variability-HRV>, <https://docs.zepp.com/docs/intro/>, <https://developer.huawei.com/consumer/en/hms/huaweihealth/>, <https://support.ouraring.com/hc/en-us/articles/360025441974-Heart-Rate-Variability>, <https://developer.whoop.com/api/>, <https://www.apple.com/apple-watch-ultra-3/specs/>

## Research Method

This document deliberately weights ClawHark runtime evidence above consumer wearable features. The question is not "which watch has the best health app"; it is "which watch can run this recorder, face, Drive loop, and live health control loop without lying about the microphone, HR, HRV, or battery."

Use these rules when updating the recommendation:

1. Prefer official platform/API/vendor documentation. Reviews and forum reports can suggest what to test, but they cannot promote a watch by themselves.
2. Separate consumer health features from developer-accessible data. A watch may show stress, ECG, recovery, cEDA, HRV, or readiness in its first-party app while exposing only BPM to a third-party Wear OS app.
3. Treat Health Services as the portable Wear OS baseline for HR, passive activity, and daily metrics. Treat real-time HRV as a separate capability that must be proven by Android `TYPE_HEART_BEAT`, Samsung Health Sensor SDK IBI/raw PPG, or another documented live stream.
4. Treat Health Connect, Oura, WHOOP, Garmin Connect, Polar, Suunto, COROS, Fitbit, and Apple Health as post-hoc companion stores unless timestamp latency and provenance prove they are current enough for the watchface.
5. Treat battery marketing as a prior, not a result. ClawHark's own `battery_drain_percent_per_hour`, mic state, health freshness, and upload backlog decide whether the watch is usable.
6. Reject any candidate that cannot keep the hardware microphone active after a visible user start. Android can allow a foreground service object to exist while denying microphone input after background starts; this must be checked through `dumpsys audio`, not inferred from the app state.

## Purchase Decision Protocol

Use this protocol when turning device research into an actual recommendation. It keeps support status tied to ClawHark evidence instead of a product-page feature list.

| Step | Output | Required evidence | Failure meaning |
| --- | --- | --- | --- |
| 1. Name the job | Shipping baseline, Google upgrade, live HRV lab, battery lab, compatibility sample, or companion context | User goal plus exact device model, size, region, LTE/Bluetooth SKU, firmware, phone pairing, and companion app | If the job is unclear, do not recommend a purchase |
| 2. Source the device | Official OS, battery, mic/audio, sensor, and compatibility claims | Official vendor specs plus Android/Samsung/Garmin/Polar/Suunto/COROS/Zepp/Huawei/Oura/WHOOP/Apple/API docs where relevant | Reviews and consumer app screenshots can only create test ideas |
| 3. Assign starting tier | L0-L5 candidate level | Wear OS/runtime path, microphone path, Health Services expectation, HRV path, and battery prior | A consumer HRV/stress label never creates L4 |
| 4. Run ClawHark L1-L3 | App install, WFF selection, visible face content, recorder, Health Services, Drive/Agent | `clawhark_status.json`, `health_latest.json`, Drive JSONL, face screenshot, and `dumpsys audio` unsilenced MIC | Without L3, the watch is not a primary ClawHark device |
| 5. Run HRV/stress proof if needed | L4 promotion or explicit unavailable result | Raw Android heartbeat, Samsung IBI/raw PPG, accepted RMSSD/SDNN/pNN50, quality, rejection diagnostics, and no stale carryover | Consumer stress/HRV remains Agent context only |
| 6. Run battery proof | L5 daily-driver result or battery rejection | 12-24h drain, `battery_drain_percent_per_hour`, mic state, HR freshness, upload backlog, and WFF refresh | Low drain with a silenced mic is a failure, not a success |
| 7. Record the buying verdict | Buy, keep, borrow, companion-only, or avoid | Updated support table with checked date and source links | Any missing proof must stay visible in the recommendation |

For Pixel Watch 3 specifically, L3 is not optional: every release must keep the main watchface surface fresh with HR, battery, recorder status, and 3-4 Drive-sourced Agent lines. For Samsung, L4 is the reason to buy but L3 must pass first. For Xiaomi/OPPO/OnePlus, L5 battery is the reason to buy but L3 must pass first. For Garmin/Polar/Suunto/COROS/Oura/WHOOP/Fitbit, the correct target is companion provenance and latency, not primary watch support. For Amazfit/Zepp, Huawei, and Apple, the correct target is a separate product decision.

## Device Test Run Cards

Use these run cards when deciding what to buy, borrow, or reject. Each card names the one technical question the device can answer for ClawHark; do not let a watch change lanes because its consumer health app has a better looking stress or recovery tile. All sources in this section were rechecked on 2026-05-21, and the proof still has to come from ClawHark artifacts on the exact watch.

| Device lane | Technical question it answers | Minimum run | Evidence to collect | Promotion threshold | Rejection threshold |
| --- | --- | --- | --- | --- | --- |
| Pixel Watch 3 45mm | Can the shipping target still run the full product loop? | Every install plus a 1 hour smoke run | Face screenshot, `dumpsys audio`, `clawhark_status.json`, `health_latest.json`, pending audio chunks, health JSONL, Drive health path | L3 stays green: app and WFF installed, unsilenced ClawHark MIC, fresh HR or explicit HR diagnostics, visible battery, 3-4 Drive-backed center lines, health upload evidence | HR stuck at `0 bpm`, battery invisible, local placeholder center copy, no ClawHark MIC session, growing upload backlog, or stale `health_latest.json` |
| Pixel Watch 4 45mm | Can a Google upgrade improve runtime and battery without changing the product architecture? | Same L3 smoke as Pixel Watch 3, then 12-24h drain comparison | Same Pixel Watch 3 packet plus raw-heartbeat capability log and hourly battery/mic/HR/Drive rows | L3 first, then measured drain beats or clearly matches Pixel Watch 3 under the same recorder, WFF, Health Services, Drive, and AOD settings | Better official battery but any weaker L3 behavior, no visible mic re-arm path, or no real drain improvement |
| Samsung Galaxy Watch Ultra / Watch8 / Classic / Watch5 Pro | Can ClawHark get real live HRV from public Wear OS vendor IBI/raw PPG APIs? | L3 smoke first, then 30-60 minute low-motion IBI session, then 6-12h mic plus SDK drain | L3 packet, Samsung tracker availability, permission state, `HEART_RATE_CONTINUOUS` IBI rows, optional `PPG_CONTINUOUS`, accepted RMSSD/SDNN/pNN50, rejected-window diagnostics, battery/thermal notes, and Watch8 `eda_*` if available | L3 plus L4: current IBI/raw PPG data with timestamps and quality, accepted HRV metrics, no stale carryover, and no mic silence while the SDK is active | Samsung Health stress, Energy Score, ECG, vascular load, or HRV screenshots without auditable IBI/raw PPG; SDK permission cannot be granted; mic is silenced under SDK load |
| Xiaomi Watch 5 | Can the largest official Wear OS battery prior materially extend continuous microphone battery? | L3 smoke under normal use, screen off, AOD, overnight, and power-mode transitions; then 12-24h drain | L3 packet, exact region/SKU/firmware/Mi Fitness app, hourly battery, mic truth, WFF refresh age, HR freshness, Drive refresh age, pending audio/health backlog | L3 plus L5 battery: <=7%/h measured drain while MIC, HR, WFF, Drive, and health uploads remain healthy; <=4%/h is excellent | Low drain caused by chip switching parking Wear OS, no ClawHark MIC session, stale WFF center, starved Health Services, delayed Drive, or no public IBI/raw PPG path for HRV claims |
| OPPO Watch X3 / OnePlus Watch 4 | Can a dual-engine Wear OS watch materially extend continuous microphone battery? | L3 smoke under normal use, screen off, AOD, overnight, and power-mode transitions; then 12-24h drain | L3 packet, exact region/SKU/firmware/OHealth app, hourly battery, mic truth, WFF refresh age, HR freshness, Drive refresh age, pending audio/health backlog | L3 plus L5 battery: <=7%/h measured drain while MIC, HR, WFF, Drive, and health uploads remain healthy; <=4%/h is excellent | Low drain caused by Wear OS parking the app, no ClawHark MIC session, stale WFF center, starved Health Services, delayed Drive, or no public IBI/raw PPG path for HRV claims |
| OnePlus Watch 3 / TicWatch / Xiaomi Watch 2 Pro / legacy Wear OS | Can cheap or owned hardware expose a vendor quirk or endurance clue? | L1-L3 smoke only unless already promising | Install proof, face screenshot, mic truth, HR/daily diagnostics, Wear OS version, update state, battery notes | Useful regression sample after it passes L1-L3 and explains one vendor behavior we cannot see on Pixel/Samsung/Xiaomi/OPPO | Any missing L1-L3 gate, old update state that blocks WFF/Health Services, or battery numbers that depend on low-power modes that stop ClawHark |
| Garmin / Polar / Suunto / COROS / Oura / WHOOP / Fitbit / Health Connect | Can Agent gain delayed recovery or sports context with provenance? | One import cycle plus latency measurement | Source name, source sample time, import time, metric semantics, RMSSD vs SDNN vs RR, API scope, sync delay, freshness cap | Companion context only: source-tagged data can inform summaries or baselines without interrupting live face state | Any attempt to treat delayed recovery as current wrist state, missing sample timestamps, or unclear metric semantics |
| Amazfit / Zepp / Huawei | Is a separate watch ecosystem worth considering later? | No ClawHark Wear OS run | Product decision notes only: Zepp OS/Huawei runtime, app model, microphone feasibility, upload design, health API semantics | Separate product proposal, not a support promotion for this repo | Any expectation that this Android/Wear OS app or WFF face runs on Zepp OS, HarmonyOS, or HMS-only hardware |
| Apple Watch Ultra | Is a separate watchOS/iOS product worth considering later? | No ClawHark Wear OS run | Product decision notes only: HealthKit, watchOS app, iOS companion, Drive/upload design, SDNN semantics | Separate project proposal, not a support promotion for this repo | Any expectation that this Android/Wear OS app or WFF face runs on watchOS |

The promotion order matters. A Samsung watch with real IBI still is not primary supported if it cannot keep the ClawHark face, microphone, Health Services baseline, and Drive loop healthy. An OPPO or OnePlus watch with excellent battery still is not primary supported if the long battery comes from suspending Wear OS, starving the face, or silencing the microphone. A companion source with excellent HRV still cannot drive urgent face takeovers until latency and provenance prove it is current enough for that use case.

## First 48-Hour Buying Audit

Run this audit on any newly bought, borrowed, or firmware-updated watch before changing support labels. It is stricter than a normal smoke test because ClawHark's main product surface is the watchface and the recorder must preserve continuous microphone input.

| Phase | Duration | Required actions | Required artifacts | Promotion blocker |
| --- | --- | --- | --- | --- |
| Install and identity | 15 minutes | Install `ai.etti.clawhark` and `ai.etti.clawhark.face`, remove stale package if present, grant mic/health/activity permissions, select the ClawHark WFF face | `pm list packages`, package version dumps, face screenshot | Two recorder packages installed, wrong face selected, missing permissions, or battery/HR not visible |
| Mic truth | 15-30 minutes | Enable recorder from settings or main app, foreground ClawHark once, let watchface ensure recording | `clawhark_status.json`, `dumpsys audio`, local pending chunk count, status event | `recording=true` without an unsilenced `pack:ai.etti.clawhark` MIC session |
| Face freshness | 1-3 hours | Leave the WFF face selected through interactive, ambient/AOD, and screen-off periods | Screenshot, `agent_face.json`/Drive line age, complication validity fields, HR presentation timestamps | Center lines are local placeholders, stale, too short, or hidden behind app-only text |
| Health baseline | 1-3 hours | Walk, idle, and test off-wrist/no-contact behavior | `health_latest.json`, health JSONL, Health Services capability fields, HR availability diagnostics | HR stuck at `0`, no source/freshness diagnostics, stale accepted HR/HRV carried forward, or no daily metric capability result |
| Vendor HRV lane | 30-60 minutes plus battery follow-up | For Samsung or any HRV candidate, enable SDK/raw heartbeat path under low motion before trying motion | Capability/permission state, IBI/raw PPG/raw beat rows, accepted RMSSD/SDNN/pNN50, rejection diagnostics | Consumer stress/HRV screens only, no raw data, no permission, poor quality, or stale HRV reuse |
| Battery lane | 12-24 hours | Run intended real-world use with recorder enabled, WFF selected, Drive sync active, and normal connectivity | Hourly battery, mic truth with no evidence gap above 15 minutes, Drive age, pending audio/health, thermal notes; `python3 skills/clawhark-watch/scripts/analyze_war_logs.py "$BUNDLE" --require-mic --require-16h --require-battery-rows --require-current-battery-profile --max-health-events-per-hour 30 --max-event-type-rate daily_metric:4.5 --max-event-type-rate heart_rate:0 --max-event-type-rate heart_rate_rejected:0 --max-event-type-rate stress:2 --max-event-type-rate dynamic_face:8 --max-event-type-rate complication_insight:8 --min-hours 2` | Good drain caused by silent mic, parked Wear OS, stale face, stale capture profile or policy toggles, unintended Health Services sampling, health JSONL churn, or upload backlog |
| Recovery after disruption | 24-48 hours | Reboot, charge/disconnect, update package if relevant, and re-check face/mic/health | Same L3 packet after disruption | Any manual-only recovery path for mic, face, HR, or Drive |

Promotion requires the phase that matches the purchase goal. Pixel and daily-driver candidates need L3. Samsung HRV candidates need L3 before L4. Xiaomi/OPPO/OnePlus battery candidates need L3 before L5. Companion sources need provenance and latency only; they do not become recorder watches.

Keep the failure text precise. Write "L2 only: mic silenced after AOD idle", "L3 only: no raw beat/IBI path", "L4 failed: Samsung permission missing", "L5 failed: Drive stale during low drain", or "companion only: Oura RMSSD imported next morning" rather than broad "partially supported" language.

## ClawHark Capability Scorecard

Use this scorecard before spending time on a watch. A device must pass the first four rows to be a primary ClawHark watch.

| Axis | Required evidence | Why it matters | Current best candidates |
| --- | --- | --- | --- |
| App/runtime | Wear OS app install, WFF selectable face, app-backed complications, Drive OAuth working | Without this, the existing recorder/watchface cannot run | Pixel Watch 3 baseline; Pixel Watch 4 45mm expected; Samsung Watch8/Ultra plausible |
| Microphone | `dumpsys audio` shows `pack:ai.etti.clawhark`, MIC source, and not silenced after visible re-arm | The watchface can keep ensuring the service, but Android still protects mic access when started from background | Pixel Watch 3 verified path; every new watch must retest |
| Live HR | Health Services `MeasureClient` or passive HR produces fresh accepted `heart_rate_bpm` with availability/freshness flags | HR is the main exercise/stress takeover signal and the primary biking display | Pixel Watch 3; expected on modern Wear OS devices through Health Services |
| Drive/Agent face | Normal face center shows 3-4 Drive `watchface_lines` from `ClawHark/agent_face.json`, not local filler, and urgent local takeovers still override | The watchface is the main ClawHark surface, so stale prompt copy is a failure | Pixel Watch 3 WFF path with 414x260 center slot |
| Daily movement | Health Services activity/exercise context populates bridge/health JSON; daily steps/calories/distance are capability/diagnostic signals unless explicitly enabled | Activity context suppresses false stress and helps biking/exercise routing without per-step wake/write churn | Wear OS Health Services baseline; verify per device |
| Live HRV | Fresh RMSSD from raw heartbeat/IBI/raw PPG with quality, timestamp, contact, and rejection diagnostics | Stress should not be driven by stale or inferred HRV | Samsung Health Sensor SDK is strongest public Wear OS path, but raw PPG has Samsung-specific permission gates; Pixel Watch 3 currently Tier 0 |
| Battery | 12-24h ClawHark run with acceptable drain, no mic silence, no stuck upload backlog | Continuous mic + health + WFF is heavier than normal smartwatch use | Pixel Watch 4 45mm and Samsung Ultra have good production priors; Xiaomi Watch 5 and OPPO Watch X3 / OnePlus Watch 4 are the battery experiments |
| Companion recovery/sports | Post-hoc RMSSD/resting HR/sleep/recovery/training data with timestamps and source names | Useful for Agent context, not a live watchface interrupt | Garmin, Polar, Suunto, COROS, Oura, WHOOP, Fitbit/Health Connect |

## API And Sensor Risk Register

This table separates portable APIs, vendor APIs, consumer labels, and companion stores. Use it before changing a support level or buying hardware.

| Signal path | Current ClawHark status | Watches/sources | Blocking risk | Evidence that promotes it |
| --- | --- | --- | --- | --- |
| Health Services `HEART_RATE_BPM` | Production baseline | Pixel Watch 3 now; expected on modern Wear OS candidates | Sampling cadence varies by device; off-wrist/permission/no-contact can look like "waiting" | Fresh accepted `heart_rate_bpm`, source, timestamp, availability fields, and visible WFF HR refresh |
| Health Services daily metrics | Capability/diagnostics by default under the 16h profile | Wear OS candidates | Per-step/passive counter churn can dominate battery; enable only for a focused movement experiment | `daily_steps_supported`, `daily_calories_supported`, `daily_distance_supported`, explicit availability diagnostics, acceptable drain |
| Android `Sensor.TYPE_HEART_RATE` | Fallback/provenance path | Any Android/Wear OS watch exposing it | BPM only; unreliable/no-contact statuses must be discarded | Accepted/rejected raw sensor diagnostics never overriding better Health Services data |
| Samsung SensorManager `com.samsung.sensor.hr_raw` probe | Diagnostic raw-count path, not HRV yet | Galaxy Watch5 Pro observed; other Samsung watches need proof | Values arrive as packed raw-count floats and do not include beat timing/IBI by themselves; ECG/BIA/facial raw sensors may require Samsung signature-only `com.samsung.permission.SSENSOR` | `samsung_raw_sensor_probe_last` / samples with `sensor_required_permission`, `value_raw_hex`, `value_packed_24bit_counts`, and `registration_blocker` for SSENSOR-gated sensors |
| Android `Sensor.TYPE_HEART_BEAT` | Best native Pixel-style HRV path, currently not proven on Pixel Watch 3 | Any Wear OS watch that exposes beat events | Many watches with HR hardware do not expose beat events to third-party apps | `raw_heart_beat_sensor_available=true`, beat events, accepted RMSSD, quality, rejection diagnostics |
| Samsung SDK `HEART_RATE_CONTINUOUS` IBI | Implemented optional ClawHark path, not yet device-promoted | Galaxy Watch4+ Samsung Wear OS devices, including Watch5 Pro and Watch8 | SDK AAR/Health Platform availability, permission behavior, IBI quality under motion and microphone load | `samsung_health_sensor_sdk_available=true`, tracker list includes `HEART_RATE_CONTINUOUS`, source `samsung_health_sensor_ibi`, accepted RMSSD/SDNN/pNN50, battery/mic run |
| Samsung SDK raw `PPG_CONTINUOUS` | Capability-only by default | Samsung watches with required SDK/platform support | Samsung additional health-data permission, 25 Hz data volume, battery/thermal cost | Raw green/IR/red PPG samples after an explicit experiment, quality gates, derived IBI/RMSSD agrees with HR, acceptable drain |
| Samsung EDA/MF-BIA | EDA logging implemented for Watch8; MF-BIA capability-only | Watch8-series-or-later per current SDK docs | Model gating, additional permission, stress-model validation, MF-BIA is on-demand only | Fresh `eda_*` samples with provenance and no false watchface interrupts; MF-BIA tracker capability before any foreground on-demand experiment |
| OnePlus/OPPO/OHealth stress or mind-body | Consumer context only | OPPO Watch X3, OnePlus Watch 4, OnePlus Watch 3 | No public developer IBI/raw PPG/stress API found in this pass | Documented developer API plus ClawHark artifacts; until then, battery experiment only |
| Health Connect RMSSD | Companion context | Fitbit/Pixel Fitbit stack and Android ecosystem sync | Store/sync latency; not a live sensor contract | Source-tagged records with measured latency low enough for intended use |
| Garmin Health SDK/API | Companion or separate product | Garmin watches | Not Wear OS; approval/business integration; no current WFF/mic runtime | Separate integration with source timestamps and Agent-only influence |
| Oura API | Companion recovery | Oura Ring 4 | Sleep/night focus and cloud latency; no mic/watchface | Daily/sleep/recovery context with sample time and age in Agent payload |
| WHOOP API | Companion recovery | WHOOP 5.0/MG | Recovery/cycle latency; no mic/watchface | Recovery RMSSD/RHR imported with timestamps and never treated as live face trigger |
| Apple HealthKit HRV | Out of scope | Apple Watch | watchOS runtime and SDNN semantics, not Android RMSSD | Separate watchOS/iOS product decision |

Promotion rule: do not move a device above L3 because of a consumer score. L4 requires raw beat/IBI/raw PPG samples and accepted ClawHark HRV fields. L5 requires measured battery and microphone survival under the actual recorder/watchface workload.

## Supported Device Catalog

This catalog is intentionally stricter than normal smartwatch compatibility lists. "Supported" means the current ClawHark recorder, WFF face, Health Services bridge, Drive/Agent center, and microphone health diagnostics can run and be audited on the watch.

| Device | Support tier | What works or should work | What is not proven | Main buying reason | Main rejection reason |
| --- | --- | --- | --- | --- | --- |
| Pixel Watch 3 45mm | Required baseline | Current app/face target; Health Services HR/daily metrics; Drive/Agent face; mic re-arm path | Live HRV raw beat path on the current device | Known-good acceptance hardware | Battery is only moderate for 24/7 mic |
| Pixel Watch 3 41mm | Supported, not preferred | Same software path as 45mm | Same HRV limitation; lower battery class | Small-wrist validation | Smaller 307 mAh battery gives less ClawHark margin |
| Pixel Watch 4 45mm | Best Google candidate | Expected closest upgrade to Pixel Watch 3; Wear OS 6; integrated mic; larger battery | Needs ClawHark L1-L5 validation; no proof of raw beat exposure | Lowest-risk daily-driver upgrade | Do not buy solely for HRV |
| Pixel Watch 4 41mm | Google candidate, battery-limited | Same Google/Wear OS path | Needs ClawHark validation; smaller battery | UI/small wrist test | Not first choice for continuous mic |
| Samsung Galaxy Watch Ultra | HRV lab candidate | Wear OS powered by Samsung; large battery; Samsung SDK IBI/raw PPG route | ClawHark mic behavior, SDK permissions, battery with mic+SDK | Best live-HRV research target | Not promoted until L3 recorder/face and L4 HRV pass |
| Samsung Watch8 44mm | HRV lab candidate | Current mainstream Samsung Wear OS; expected SDK path; Watch8 generation for EDA/MF-BIA docs | Same SDK/permission/mic validation | Smaller Samsung HRV test than Ultra | Battery may be marginal under mic+SDK |
| Samsung Watch8 Classic | HRV lab candidate | Larger 445 mAh class; rotating bezel; current Samsung stack | Same SDK/permission/mic validation | Samsung SDK test with larger mainstream case | Heavier and still not Ultra battery |
| Samsung Watch5 Pro | Affordable Samsung SDK candidate | Galaxy Watch5 Pro is a Galaxy Watch4+ Wear OS Samsung target with the public SDK IBI path and stronger battery than smaller Watch5/6/7 models | No Watch8 EDA/MF-BIA; age/update state and used-battery health vary | Good cheaper first purchase when the question is IBI/RMSSD from Samsung, not EDA | Return/keep only after L3 plus `HEART_RATE_CONTINUOUS` IBI artifacts |
| Samsung Watch7 / Watch6 / Watch5 / Watch4 | Older Samsung SDK candidates | Samsung SDK compatibility begins at Watch4 series; Wear OS runtime | Battery/update level varies; raw permission behavior must be retested | Borrow for SDK proof-of-concept | Do not buy new unless cheap lab hardware |
| Xiaomi Watch 5 | Current battery experiment | Global Wear OS by Google SKU; 930 mAh battery; 6-day smart / 4-day AOD / 18-day saver claims; microphone and speaker; Snapdragon W5 Gen 1 + BES2800BP dual-chip; PPG/EMG sensors; dual-band GNSS | No public raw PPG/IBI SDK found; dual-chip behavior unknown for mic and WFF refresh | Best raw battery-prior drain test | Not an HRV/stress API recommendation |
| OPPO Watch X3 | Current battery experiment | Wear OS 6; Google Play; 646 mAh battery; 5-day smart / 3-day heavy / 16-day saver claims; Bluetooth calls; optical HR/SpO2/wrist temperature; dual-band GNSS | No public raw PPG/IBI SDK found; dual-engine RTOS/Wear OS background behavior unknown for mic and WFF refresh | Strong Wear OS battery drain test | Not an HRV/stress API recommendation |
| OnePlus Watch 4 | Current battery experiment | Official OnePlus page lists dual-engine Snapdragon W5/BES2800 architecture and 5-day smart / 16-day saver class; sibling to OPPO Watch X3 class | Availability/spec pages vary by region; no public raw PPG/IBI SDK found; needs exact-region purchase check | Battery drain test if available locally | Not first HRV/stress target |
| OnePlus Watch 3 46mm | Older battery experiment | Wear OS 5; official 631 mAh / 5-day smart-mode class claim | No public raw PPG/IBI SDK found; dual-engine background behavior unknown | Long-battery Wear OS drain test if already owned/discounted | Superseded by Watch X3/Watch4 for a new battery buy |
| OnePlus Watch 3 43mm | Battery/UI experiment | Smaller Wear OS variant | Lower official endurance than 46mm; same HRV gap | Small-case comparison | Not first choice for ClawHark battery |
| TicWatch Atlas | Secondary battery experiment | Wear OS 4, integrated mic, 628 mAh battery, dual display, and long-battery marketing | Software/update confidence; no proven live IBI/raw PPG API | Dual-display endurance curiosity | Lower confidence than Pixel/Samsung/OnePlus |
| TicWatch Pro 5 Enduro | Secondary battery experiment | Wear OS runtime and long-battery marketing | Software/update confidence; no proven live IBI/raw PPG API | Dual-display battery curiosity | Lower confidence than Pixel/Samsung/OnePlus |
| Xiaomi Watch 2 Pro | Low-priority compatibility check | Wear OS runtime | Older platform; no proven live HRV API | Cheap compatibility sample | Not a recommended buy |
| Garmin watches | Companion only | Garmin SDK/API can expose rich health, stress, BBI, battery | Cannot run current Wear OS app/WFF/mic recorder | Best external recovery/research source | Not a primary ClawHark watch |
| Oura Ring 4 | Companion only | Strong night recovery and 5-8 day battery class; API source possible | No live watchface, no mic, cloud latency | Recovery context for Agent | Cannot be the recorder |
| WHOOP 5.0/MG | Companion only | Recovery API includes RMSSD HRV/RHR; 24/7 band | No Wear OS runtime, no recorder, recovery latency | Recovery context for Agent | Cannot be the recorder |
| Fitbit-only devices | Companion only | Fitbit/Health Connect recovery context | No current ClawHark runtime | Post-hoc context | Not a Wear OS recorder target |
| Apple Watch Ultra 3 | Out of scope | Strong hardware/battery; HealthKit SDNN HRV | Wrong platform and HRV semantics; requires new product | Benchmark only | Cannot run this repo's app/face |

## Device-Family Proof Checklist

Use this checklist to turn device research into a support decision. Every row assumes the exact SKU, region, firmware, paired phone, companion app version, and Wear OS/build version are written down. A different regional OPPO/OnePlus or Samsung firmware can change the answer.

| Family | Minimum support proof | HRV/stress proof | Battery proof | Failure that keeps it unsupported |
| --- | --- | --- | --- | --- |
| Pixel Watch 3 | App and WFF packages installed, ClawHark face selected, HR and battery visible, 3-4 Drive lines visible, `recording=true`, `mic_hardware_active=true`, Health Services HR/daily flags present, health JSONL uploaded | `Sensor.TYPE_HEART_BEAT` capability plus real beat events and accepted RMSSD, or explicit `hrv_available=false` with no stale carryover | One-hour smoke drain after install; 12-24h daily-driver drain before changing purchase guidance | HR stuck at `0 bpm`, battery invisible, center text from local placeholder only, no mic indicator/session, or raw beat marketing without events |
| Pixel Watch 4 | Same proof as Pixel Watch 3 before it can replace the baseline | Same raw-beat proof as Pixel Watch 3; Pixel/Fitbit HRV labels are not enough | Direct drain comparison against Pixel Watch 3 under mic, WFF, Health Services, Drive, and AOD settings | Better official battery but missing app/WFF/mic/Drive proof |
| Samsung Galaxy Watch | L3 proof first: app/WFF/mic/Health Services/Drive must work before the Samsung SDK matters | Samsung SDK capability and permission state, `HEART_RATE_CONTINUOUS` IBI samples, optional `PPG_CONTINUOUS`, accepted RMSSD/SDNN/pNN50, contact/quality/rejection diagnostics | Drain with mic plus Health Services plus Samsung tracker enabled; no thermal or SDK restart loop | Samsung Health stress, vascular load, Energy Score, ECG, or HRV screenshots without auditable IBI/raw PPG |
| Xiaomi/OPPO/OnePlus dual-engine Wear OS | L3 under normal use, display on/off, AOD, overnight idle, and after power-mode transitions | No promotion unless a public developer IBI/raw PPG/stress API is found and ClawHark captures accepted samples | Main proof target: 12-24h run with no silenced mic, no stalled WFF refresh, no Health Services starvation, and no Drive backlog | Low drain because Wear OS was parked, microphone was silenced, or Drive/Health updates stopped |
| TicWatch/Xiaomi Watch 2 Pro/legacy Wear OS | L1-L3 smoke only, with explicit Wear OS version and update state | Raw heartbeat/IBI only if ClawHark artifacts prove it; no consumer score promotion | Borrowed-device drain comparison after Pixel/Samsung/Xiaomi/OPPO questions | Older software, weak update state, missing WFF support, or no hardware mic session |
| Garmin/Polar/Suunto/COROS/Oura/WHOOP/Fitbit | Never primary for the current Wear OS recorder | Companion import only with source timestamp, provenance, RMSSD/SDNN/RR semantics, latency, and freshness gates | Device battery can be documented, but it does not count toward ClawHark recorder runtime | Any attempt to let delayed companion recovery interrupt the live watchface as if it were current wrist data |
| Amazfit/Zepp/Huawei/Apple | Never primary for the current Wear OS recorder | Separate product or companion import only | Device battery can be documented, but it does not count toward ClawHark recorder runtime | Any expectation that the current Wear OS app, WFF face, foreground mic service, or Health Services bridge runs there |

The quickest rejection test is still the watchface: if the main ClawHark face cannot show app-backed HR, platform battery, Drive/Agent center lines, and a real mic session without opening a separate app, the device is not primary supported no matter how good its consumer health app is.

## Device Family Deep Dive

This section is the "should a user buy it?" layer. It intentionally separates devices that are viable for the current Wear OS recorder from devices that are only useful as external recovery context.

### Google Pixel Watch Family

| Device | ClawHark posture | Rationale |
| --- | --- | --- |
| Pixel Watch 4 45mm | Best Google upgrade candidate | Closest continuation of the Pixel Watch 3 path with Wear OS 6, integrated mic, Health Services baseline expectation, 455 mAh battery, and 40h AOD / 72h Battery Saver marketing. Buy for runtime and battery headroom, not guaranteed live HRV. |
| Pixel Watch 4 41mm | Small-case Google candidate | Same software expectation with smaller 325 mAh battery and 30h AOD / 48h Battery Saver marketing. Useful if size matters; not the first continuous-mic choice. |
| Pixel Watch 3 45mm | Required acceptance baseline | The repo's main target. Keep app install, WFF face, top-left app-backed HR, battery line, 3-4 Drive center lines, mic health, and Health Services evidence perfect here before broadening. |
| Pixel Watch 3 41mm | Supported but battery-limited | Same product path as 45mm but smaller 307 mAh battery. Good UI/compatibility check, weaker all-day recorder. |
| Pixel Watch 2 | Legacy compatibility only | Wear OS 4 and built-in mic make it plausible for app smoke tests, but it is older, smaller-battery hardware and not a new ClawHark buy. Use only if already available. |
| Pixel Watch 1 | Do not buy for ClawHark | Oldest Pixel watch, weaker battery/support position. Keep as regression curiosity only if already owned. |

Pixel-specific rule: Fitbit/Google consumer HRV, body response, cEDA, ECG, or readiness labels do not promote a Pixel watch to live HRV. Promotion requires `raw_heart_beat_sensor_available=true`, actual beat events, accepted RMSSD, quality, and no stale carryover in ClawHark JSON.

### Samsung Galaxy Watch Family

| Device | ClawHark posture | Rationale |
| --- | --- | --- |
| Galaxy Watch Ultra / Ultra 2025 | Best HRV/stress research purchase | Largest Samsung battery class, Wear OS powered by Samsung, and the best public third-party live-HRV path through Samsung Health Sensor SDK IBI/raw PPG. Still must prove app/WFF/mic before HRV matters. |
| Galaxy Watch8 Classic | Strong Samsung lab option | Current Samsung stack, 445 mAh class, Watch8-generation EDA/MF-BIA relevance, and likely better wearability than Ultra for some users. |
| Galaxy Watch8 44mm | Mainstream Samsung lab option | Current mainstream Samsung path with 435 mAh class and the same Samsung SDK research target. Battery margin is lower than Ultra. |
| Galaxy Watch8 40mm | Small Samsung lab only | Use only if size is decisive. Smaller 325 mAh battery is a direct liability for continuous mic plus SDK experiments. |
| Galaxy Watch7 / Watch6 / Watch5 / Watch4 | Borrowed SDK proof devices | Samsung SDK compatibility begins at Watch4-series-or-later, so older watches can answer API questions cheaply. Do not buy first unless the goal is a low-cost Samsung SDK prototype. |
| Galaxy Watch FE | Avoid for primary ClawHark | Lower-cost/smaller-battery class; use only for compatibility regression if already present. |

Samsung-specific rule: Samsung Health stress, Energy Score, vascular load, ECG, and consumer HRV are not ClawHark live signals. The useful implemented path is `HEART_RATE_CONTINUOUS` IBI through the optional Samsung Health Sensor SDK bridge, and the deeper research path is `PPG_CONTINUOUS` raw green/IR/red if permission/shipping constraints allow. `READ_ADDITIONAL_HEALTH_DATA`, `samsung_health_sensor_tracker_types`, `samsung_health_platform_connected`, structured `samsung_health_connection_error_*` diagnostics when the Platform is unavailable, and accepted `samsung_health_sensor_ibi` HRV JSONL must be proven on the target watch.

### Long-Battery Wear OS Experiments

| Device | ClawHark posture | Rationale |
| --- | --- | --- |
| Xiaomi Watch 5 | Highest battery-prior experiment | Official global/spec pages show Wear OS by Google, 930 mAh, 6-day smart / 4-day AOD / 18-day saver claims, microphone support, and Snapdragon W5 Gen 1 plus BES2800BP dual-chip design. Test battery, not HRV. |
| OPPO Watch X3 | Strong battery experiment | Official specs show Wear OS 6, Google Play, integrated calling path, 646 mAh battery, 5-day smart / 3-day heavy / 16-day saver claims, and Snapdragon W5 plus BES2800BP dual-engine design. Test battery, not HRV. |
| OnePlus Watch 4 | Same-class battery experiment | Public OnePlus material points to the same Wear OS 6 / dual-engine / 5-day class. Buy only if locally available and the question is continuous-mic endurance. |
| OnePlus Watch 3 46mm | Older battery experiment | Still useful if owned/discounted: Wear OS 5, 631 mAh, 5-day smart-mode marketing. Superseded as a new buy by Watch X3/Watch4. |
| OnePlus Watch 3 43mm | Small-case battery/UI test | Useful only when small case matters; lower endurance class than 46mm. |
| TicWatch Atlas / Pro 5 Enduro | Secondary endurance sample | Large battery and dual-display design are interesting, but update/software confidence and developer-HRV story are weaker than Pixel/Samsung/Xiaomi/OPPO/OnePlus. |

Battery-experiment rule: if vendor hybrid/dual-engine behavior parks Wear OS, suspends WFF refresh, starves Health Services, delays Drive sync, or creates a silenced mic session, the long battery claim is irrelevant for ClawHark.

### Low-Priority Wear OS Compatibility Samples

| Device | ClawHark posture | Rationale |
| --- | --- | --- |
| Xiaomi Watch 2 Pro | Compatibility curiosity | Wear OS and Snapdragon W5+ make it plausible, but it is not current enough or sensor-open enough to beat Pixel/Samsung/OPPO for a purchase. |
| Fossil Gen 6 / Wellness | Legacy only | Wear OS 3-era hardware with speaker/mic. Useful only for old-device regression if already in a drawer; not a new buy because platform support and battery are weak. |
| Other legacy Wear OS watches | Avoid new purchases | They can be useful to prove graceful unsupported diagnostics, but continuous mic, WFF, Health Services cadence, and battery are unlikely to beat current devices. |

### Companion And Non-Wear OS Sources

| Device/source | ClawHark posture | Rationale |
| --- | --- | --- |
| Garmin | Best external research/recovery source | Garmin SDK/API can expose strong stress, BBI, HR, and battery data, but this is a separate approved integration path and cannot run the ClawHark watchface or mic recorder. |
| Polar | Companion sports/recovery source | AccessLink can expose post-sync continuous HR and training HR/RR fields, but it is not Wear OS and cannot run the recorder/watchface. |
| Suunto | Companion sports/recovery source | Suunto API can expose workout FIT and 24/7 data, but it is not the current Wear OS runtime or Health Services bridge. |
| COROS | Companion recovery comparison source | COROS HRV/stress features are useful context, but this pass found no current ClawHark runtime or public live API path. |
| Amazfit / Zepp | Separate ecosystem research | Zepp OS has its own watch-face and mini-program model, not the current Wear OS WFF app path. |
| Huawei | Separate ecosystem research | Huawei Health Kit/HMS is separate from the current Wear OS/WFF/Health Services architecture. |
| Oura Ring 4 | Overnight recovery context | 5-8 day ring battery and good sleep/recovery context. Use for Agent summaries, not live face alerts. |
| WHOOP 5.0/MG | Recovery context | API exposes recovery RMSSD and RHR, and hardware has strong wearable battery. It is still a cloud/post-hoc source, not the live recorder. |
| Fitbit / Health Connect | Post-hoc Pixel/Fitbit context | Health Connect RMSSD can enrich Agent when timestamp/provenance/latency are known. It is not Health Services and not a live watch sensor stream. |
| Apple Watch Ultra 3 | Out of scope | Excellent hardware and battery, but watchOS/HealthKit requires a separate product and HealthKit HRV uses SDNN semantics. |

## Promotion Evidence By Device Family

| Family | Minimum evidence before saying "supported" | Extra evidence before recommending purchase |
| --- | --- | --- |
| Pixel Watch | L3 evidence: app/WFF install, unsilenced MIC after visible start, app-backed HR, visible battery, Drive 3-4 line center, health upload | 12-24h drain run; raw-heartbeat capability check for L4; Pixel Watch 4 must beat Pixel Watch 3 on measured drain before replacing it |
| Samsung Galaxy Watch | L3 evidence first, then Samsung SDK tracker availability and permission state | IBI/raw PPG samples, accepted RMSSD/SDNN/pNN50, no mic silence, and acceptable drain with SDK stream enabled |
| Xiaomi/OPPO/OnePlus dual-engine | L3 evidence under normal and low-power transitions | Measured <=7%/h drain while mic, WFF, Health Services, and Drive remain healthy; no RTOS mode that hides stale data |
| TicWatch/Xiaomi Watch 2 Pro/legacy Wear OS | L1-L3 smoke test only | Only promote if it beats current candidates on measured ClawHark battery without losing WFF/mic/health behavior |
| Garmin/Polar/Suunto/COROS/Oura/WHOOP/Fitbit | Never primary for current app | Separate Agent integration with source timestamps, latency, and no live-face interruption until proven |
| Amazfit/Zepp/Huawei/Apple | Never primary for current app | Separate product plan or companion import with source timestamps, latency, and explicit runtime boundaries |

## Battery Interpretation For Continuous Mic

Battery marketing is useful only as a prior. ClawHark should accept or reject hardware based on its own drain telemetry because the workload is unusual: continuous microphone capture, foreground service, wake lock, Health Services HR/activity, WFF complications, Drive sync, and occasional AAC/Drive bursts.

Use these bands for field notes and purchase decisions:

| ClawHark measured drain | Operational meaning | Suitable devices if proven |
| --- | --- | --- |
| <=4%/h | Strong primary recorder; can plausibly cover a full waking day with buffer | Pixel Watch 4 45mm, Samsung Ultra, Xiaomi Watch 5, OPPO Watch X3 / OnePlus Watch 4 if ClawHark verifies it |
| 4-7%/h | Usable daily driver; charge planning required | Pixel Watch 3 45mm class or good Samsung mainstream result |
| 7-10%/h | Marginal; daytime recording only unless charging opportunities are predictable | Smaller cases or SDK-heavy runs |
| >10%/h | Not acceptable as the only primary recorder | Lab-only unless the user deliberately trades battery for a unique sensor |

Optimization rules:

1. Never duty-cycle the mic or drop quiet samples for battery.
2. Reduce overhead around capture: blocking reads, fewer read-loop allocations, chunk encode/upload off the active read loop, and raw WAV fallback if AAC fails.
3. Prefer larger cases when the user can wear them. For ClawHark, the extra battery usually matters more than size elegance.
4. Treat vendor low-power modes carefully. If Battery Saver or RTOS/hybrid modes suspend the Wear OS app, WFF provider, Health Services, Drive sync, or microphone access, they are not valid ClawHark operating modes.
5. Always pair battery notes with microphone truth: a low drain number is bad if `mic_silenced_by_system=true` or no active ClawHark MIC session exists.

Vendor test profiles must be translated before purchase decisions:

| Device lane | Official battery profile is useful because | Why it is still not a ClawHark proof |
| --- | --- | --- |
| Pixel Watch 3/4 | It gives the closest Google runtime/battery prior for the current app strategy | It does not guarantee a continuous third-party MIC session after background/watchface starts, package replacement, or reboot |
| Samsung Ultra / Watch8 / Watch5 Pro | It gives enough headroom to justify Samsung SDK IBI/raw PPG experiments; Watch5 Pro is the affordable IBI/RMSSD option | The SDK stream, Health Services, microphone, WFF face, and Drive uploader have to run together before battery claims matter |
| Xiaomi Watch 5 | It shows the largest current official Wear OS battery prior, including AOD smart-mode and power-saver claims | The dual-chip profile can be a failure if Wear OS work, WFF refresh, Drive sync, Health Services, or MIC capture is parked |
| OPPO Watch X3 / OnePlus Watch 4 | It shows a strong Wear OS 6 dual-engine battery class with bounded official call/app/sync/exercise assumptions | Bounded Bluetooth-call profiles are not the same as all-day `AudioRecord`; prove unsilenced MIC plus fresh face/health/upload over 12-24h |
| Companion devices | It shows the companion can survive long recovery/sports collection windows | It does not power or validate the Wear OS recorder; use only source-timestamped, latency-gated Agent imports |

## Graduation Levels

A candidate watch graduates only when ClawHark's own artifacts prove the level:

| Level | Meaning | Required ClawHark evidence |
| --- | --- | --- |
| L0: Installs | APKs install and the face is selectable | `adb install` succeeds for app and WFF package; screenshot shows `ClawHark` face |
| L1: Recorder | Always-on recorder works after visible start | `recording=true`, active MIC session not silenced, chunks rotate/upload |
| L2: Health baseline | Portable live health is useful | Fresh accepted HR, daily metrics or explicit unavailable diagnostics, health JSONL uploads |
| L3: Watchface primary | The face is the real surface | HR/battery visible, center shows 3-4 Drive lines from `ClawHark/agent_face.json`, local urgent takeovers work |
| L4: HRV research | Real beat evidence is captured | `hrv_available=true`, accepted RMSSD/SDNN/pNN50, quality and rejection diagnostics, no stale carryover |
| L5: Production daily driver | Survives normal day/night usage | 12-24h battery/mic/health/upload run with no manual recovery except expected charging |

Pixel Watch 3 is the required L3 acceptance target. A Samsung watch is not "better" until it reaches L3 for the recorder/face and then L4 for vendor IBI/raw PPG. Xiaomi Watch 5 / OPPO Watch X3 / OnePlus Watch 4 are not "better" unless they reach L5 on battery while still keeping L1-L3 intact.

## Current Support Level By Device

This table is the clearest "what is supported" answer for users. A device can have excellent sensors and still be a poor ClawHark buy if it cannot keep the app, watchface, microphone, Drive center, and Health Services loop alive together.

| Device | Current ClawHark level | Why | Next proof needed |
| --- | --- | --- | --- |
| Pixel Watch 3 45mm | L3 required baseline | Current target for install, app-backed HR, WFF center, Drive/Agent, and foreground recorder recovery | Keep verifying unsilenced MIC, live HR, battery line, and 3-4 Drive lines after every install |
| Pixel Watch 3 41mm | L3-compatible but battery-limited | Same software path as 45mm with smaller battery | Use only when small case matters; measure drain separately |
| Pixel Watch 4 45mm | L3 candidate, best Google upgrade | Official specs improve Google battery headroom while preserving Wear OS/Pixel runtime expectations | Install and prove L1-L3, then check raw heartbeat capability; do not assume L4 |
| Samsung Galaxy Watch Ultra | L3/L4 candidate | Best public Wear OS HRV research path through Samsung SDK plus strongest Samsung battery class | Prove app/WFF/mic first, then Samsung IBI/raw PPG permissions, accepted RMSSD, and battery drain |
| Samsung Watch8 / Classic | L3/L4 candidate | Current Samsung SDK generation and Watch8-series EDA/MF-BIA docs | Same SDK proof as Ultra; use 44mm/Classic for battery headroom |
| Samsung Watch5 Pro | L3/L4 affordable IBI candidate | Same Galaxy Watch4+ Samsung SDK IBI family with 590 mAh launch battery class | Same SDK proof as Ultra; no Watch8 EDA/MF-BIA expectation and used-battery health must be measured |
| Xiaomi Watch 5 | L3/L5 battery candidate only | Strongest official Wear OS battery prior found but no public raw IBI/PPG SDK found | Prove exact global SKU, foreground mic, WFF refresh, Health Services cadence, Drive sync, and measured <=7%/h drain |
| OPPO Watch X3 / OnePlus Watch 4 | L3/L5 battery candidate only | Strong 2026 Wear OS 6 battery marketing but no public raw IBI/PPG SDK found | Prove foreground mic, WFF refresh, Health Services cadence, Drive sync, and measured <=7%/h drain |
| OnePlus Watch 3 46mm | L3/L5 older battery candidate only | Strong Wear OS 5 battery marketing but superseded as a new buy by Watch X3/Watch4 | Prove foreground mic, WFF refresh, Health Services cadence, and measured <=7%/h drain |
| TicWatch Atlas / Pro 5 Enduro | L1-L3 battery curiosity | Wear OS runtime, integrated mic, large battery, and dual display are plausible for endurance testing | Borrow only after Pixel/Samsung/OnePlus questions are answered; prove app/WFF/mic because software/update confidence is weaker |
| Xiaomi Watch 2 Pro and legacy Wear OS watches | L1-L3 compatibility curiosity | Wear OS runtime is plausible, but HRV API/update confidence is weaker | Do not buy first; use only for regression coverage |
| Garmin/Polar/Suunto/COROS/Oura/WHOOP/Fitbit | L0 for current watch app; companion context only | Strong recovery or sports ecosystems cannot run this Wear OS recorder/watchface | Build separate Agent integrations with latency/provenance before using as live context |
| Amazfit/Zepp/Huawei/Apple | L0 for current watch app; separate platform only | They use different watch runtimes and app models | Build a separate product before treating battery, mic, or HRV claims as ClawHark support |

## Purchase Decision By Goal

Use this order when buying or borrowing hardware. Do not treat consumer HRV or stress labels as equivalent to developer-accessible beat evidence.

1. **Keep shipping ClawHark on Pixel Watch 3 first.** This remains the acceptance target for the app, WFF face, microphone recorder, Health Services HR, daily movement, Drive upload, and Agent watchface surface.
2. **Buy Pixel Watch 4 45mm for the least risky daily-driver upgrade.** It keeps the Google Wear OS path, official WFF/runtime expectations, integrated mic, Health Services baseline, and Pixel/Fitbit ecosystem, while adding the best Google battery headroom found: 455 mAh and up to 40 hours with AOD / 72 hours Battery Saver. The 41mm Pixel Watch 4 is not the first choice for ClawHark because its battery class is smaller.
3. **Buy Samsung Galaxy Watch Ultra, Galaxy Watch8/Classic, or Watch5 Pro only if the goal is live HRV/stress research.** Samsung Health Sensor SDK is the strongest public Wear OS path because it documents IBI through continuous heart-rate tracking and raw green/IR/red PPG. Budget this as an SDK/permission validation project, not just a hardware swap: IBI must be proven through `HEART_RATE_CONTINUOUS`, and raw PPG/EDA/MF-BIA require Samsung's additional health-data permission on current Android targets. Ultra is the battery-first Samsung choice; Watch8/Classic is the current mainstream Samsung SDK/EDA/MF-BIA generation; Watch5 Pro is the affordable IBI/RMSSD-only choice.
4. **Buy Xiaomi Watch 5 first, or OPPO Watch X3 / OnePlus Watch 4 second, only to answer a battery question.** Xiaomi Watch 5 is now the strongest official Wear OS battery prior found; OPPO/OnePlus remain strong battery experiments. No public Xiaomi/OPPO/OnePlus developer IBI/raw PPG/stress SDK comparable to Samsung's was found. Treat any consumer Mi Fitness or OHealth HRV/stress output as companion context until a developer API is proven. Use OnePlus Watch 3 only if already owned or discounted enough to justify testing older hardware.
5. **Use Garmin, Polar, Suunto, COROS, Oura, WHOOP, and Fitbit as companion/recovery sources, not as the main recorder.** They may provide better post-hoc recovery, HRV, sports, or stress context than Pixel Watch, but they do not run the current ClawHark Wear OS recorder/watchface package. Their data can inform Agent summaries after sync; it must not interrupt the live watchface unless latency and provenance are measured. Treat Amazfit/Zepp, Huawei, and Apple Watch as separate-platform product decisions, not support promotions for this repo.

## Primary Source Verification Notes

Sources checked on 2026-05-21:

- **Google Pixel Watch 3 official specs:** Pixel Watch 3 lists 307 mAh for 41mm and 420 mAh for 45mm, both rated up to 24h with AOD / 36h Battery Saver. It lists Wear OS 5.0, integrated mic/speaker, multi-path optical HR, ECG-compatible electrical sensors, cEDA, skin temperature, SpO2 sensors, accelerometer/gyro/barometer/magnetometer, Snapdragon W5 Gen 1, and Cortex-M33. Source: <https://store.google.com/us/product/pixel_watch_3_specs>
- **Google Pixel Watch 4 official specs:** Pixel Watch 4 lists 325 mAh for 41mm with up to 30h AOD / 48h Battery Saver, and 455 mAh for 45mm with up to 40h AOD / 72h Battery Saver. It lists Wear OS 6.0, integrated mic/speaker, Snapdragon W5 Gen 2, Cortex-M55 co-processor, and the same relevant sensor family. Sources: <https://store.google.com/product/pixel_watch_4_specs?hl=en-US>, <https://cdn.uc.assets.prezly.com/080a6836-6d23-4f4b-b0ad-82bb50dbfb5a/-/inline/no/Pixel%2520Watch%25204%2520-%2520enUS%2520-%2520Tech%2520Specs.pdf>
- **Older Pixel and legacy Wear OS sanity checks:** Pixel Watch 2 specs still show Wear OS 4 and a built-in microphone, so it can be a regression device if already owned, but it is not a new buy. Fossil's Gen 6 material documents Wear OS, speaker/microphone, and continuous HR, but that generation is a legacy compatibility sample only. Sources: <https://store.google.com/product/pixel_watch_2_specs>, <https://www.fossilgroup.com/fossil-announces-next-generation-of-wearables/>
- **Android Health Services compatibility:** Wear OS passive monitoring requires support for heart rate, daily steps, daily distance, calories, and related data types, but passive batches arrive at system-dependent intervals. MeasureClient gives point heart-rate availability. Therefore ClawHark must keep timestamp/freshness gates and cannot assume uniform HR cadence. Source: <https://developer.android.com/health-and-fitness/health-services/compatibility>
- **Android microphone/background constraints:** Android foreground services that use microphone require the microphone foreground service type, and Android's while-in-use restrictions mean a foreground service started from the background cannot be trusted to access the microphone. For ClawHark, the watchface can keep ensuring the recorder, but user-visible re-arm remains the correct recovery when the OS silences mic capture. Sources: <https://developer.android.com/develop/background-work/services/fgs/service-types>, <https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start>
- **Samsung Health Sensor SDK:** Samsung documents compatibility with Galaxy Watch4 and later Wear OS powered by Samsung watches. The SDK exposes raw accelerometer, raw ECG, raw PPG, and heart-rate data including inter-beat intervals. Continuous tracker specs list `HEART_RATE_CONTINUOUS` with IBI at 1 Hz and `PPG_CONTINUOUS` raw green/IR/red PPG at 25 Hz; EDA and MF-BIA are Watch8-series-or-later. ClawHark now probes the SDK at runtime without a hard compile dependency, starts `HEART_RATE_CONTINUOUS` under the default 16-hour profile for Samsung IBI-derived HRV, keeps EDA/raw PPG capability-only by default, and records explicit unavailable snapshots when the AAR/platform/permission/tracker start or runtime tracker callback fails. Accepted Samsung IBI windows are emitted on the profiled 1-minute cadence, and the latest raw Samsung HR/status/IBI/status payload is logged as `samsung_heart_rate_continuous` so the derived HRV and stress inputs remain auditable without a 1 Hz JSONL write loop. The proof fields distinguish supported trackers from running trackers: `samsung_health_sensor_tracker_types`, `samsung_health_sensor_started_tracker_types`, `samsung_health_sensor_tracker_start_errors`, `samsung_heart_rate_tracker_started`, and `samsung_eda_tracker_started`. Runtime tracker errors also clear current Samsung-owned HR/IBI/EDA availability without erasing a fresh Health Services/passive HR sample from another source. Charging suppression clears running Samsung tracker evidence too: while `adaptive_battery_charging_sensor_suppressed=true`, latest/status evidence should show `samsung_health_sensor_started_tracker_types=[]`, `samsung_heart_rate_tracker_started=false`, `adaptive_battery_non_mic_sensor_tracking_enabled=false`, and active microphone proof. The permission guide and `HealthTrackerType` API distinguish the IBI and raw-sensor routes by target SDK: targetSdk 36+ uses `android.permission.health.READ_HEART_RATE` for `HEART_RATE_CONTINUOUS` and Samsung `com.samsung.android.hardware.sensormanager.permission.READ_ADDITIONAL_HEALTH_DATA` for PPG/EDA/MF-BIA/other advanced trackers, while targetSdk 35 and lower uses `BODY_SENSORS` for those Samsung tracker families even on API 36 watches. ClawHark writes `app_target_sdk_int`, `samsung_health_sensor_core_permissions`, `samsung_health_sensor_advanced_permissions`, and the matching missing-permission arrays into latest/status/Drive evidence so target-SDK permission failures are auditable. The Watch5 Pro verifier checks this target-SDK boundary so an API 36 Samsung watch cannot pass with Samsung permission/capability failures silently blocked; it still audits explicit policy-disabled snapshots for disabled tracker families such as EDA. `HealthTrackerException` documents resolution-oriented Platform install/update failures; ClawHark surfaces those as `samsung_health_connection_error_code`, `samsung_health_connection_error_name`, and `samsung_health_connection_resolution_available`, including `health_platform_package_not_installed` and `health_platform_old_version`. Sources: <https://developer.samsung.com/health/sensor/guide/introduction.html>, <https://developer.samsung.com/health/sensor/guide/data-specifications.html>, <https://developer.samsung.com/health/sensor/guide/permission-request.html>, <https://developer.samsung.com/health/sensor/api-reference/com/samsung/android/service/health/tracking/data/HealthTrackerType.html>, <https://developer.samsung.com/health/sensor/api-reference/com/samsung/android/service/health/tracking/HealthTrackerException.html>
- **Samsung watch hardware:** Samsung's comparison page lists Galaxy Watch Ultra at 590 mAh, Watch8 Classic at 445 mAh, and Watch8 at 325 mAh / 435 mAh. The Ultra product page advertises up to 100 hours in Power Saving Mode and up to 48 hours in Exercise Power Saving Mode, while Watch8 material states up to 30 hours in AOD mode. Samsung's Watch5 Pro launch specs list Wear OS powered by Samsung, BioActive optical/electrical/BIA sensors, and a 590 mAh battery class, making it the affordable Samsung IBI/RMSSD candidate when used-battery health is acceptable. Watch7/older Galaxy Watch devices remain borrowed SDK proof hardware rather than first new buys. Sources: <https://www.samsung.com/us/watches/compare/>, <https://www.samsung.com/us/watches/galaxy-watch-ultra/>, <https://www.samsung.com/us/watches/galaxy-watch8/>, <https://news.samsung.com/global/samsung-leads-holistic-health-innovation-with-galaxy-watch5-and-galaxy-watch5-pro>, <https://www.samsung.com/uk/watches/galaxy-watch/galaxy-watch7-44mm-green-bluetooth-sm-l310nzgaeua/>
- **Xiaomi Watch 5:** Xiaomi official global/spec pages list Wear OS by Google, 930 mAh nominal battery, 6-day smart mode, 4-day AOD smart mode, 18-day saver mode, 2 GB RAM / 32 GB storage, Snapdragon W5 Gen 1 plus BES2800BP, microphone and speaker support, PPG and EMG sensors, dual-band L1+L5 GNSS, and all-day HR/stress consumer monitoring. No public raw PPG/IBI developer API was found. Sources: <https://www.mi.com/global/product/xiaomi-watch-5/?skupanel=1>, <https://www.mi.com/ae-en/product/xiaomi-watch-5/specs/>
- **OPPO Watch X3 / OnePlus Watch 4:** OPPO Watch X3 official specs list ColorOS Watch 8.0 + Wear OS 6.0, 646 mAh typical battery, 5-day smart mode, 3-day heavy use, 16-day power saver, 2 GB RAM / 32 GB storage, Snapdragon W5 plus BES2800BP, Google Play, Google Wallet, Google Maps, Bluetooth calling, optical HR, SpO2, wrist temperature, and dual-band L1+L5 GNSS. OPPO's launch note and OnePlus's Watch 4 page both describe the 5-day smart / 16-day saver battery class and dual-engine architecture. The OnePlus Watch 4 page is official source evidence for the class, but buying guidance still needs the actual region, retail channel, firmware, OHealth version, and return window because availability and software packaging can vary. No public raw PPG/IBI developer API was found. Sources: <https://www.oppo.com/en/accessories/watch-x3/specs/>, <https://www.oppo.com/en/newsroom/press/oppo-launches-watch-x3/>, <https://www.oneplus.com/global/oneplus-watch-4>
- **OnePlus Watch 3:** OnePlus advertises Wear OS 5, 5-day Smart Mode, 3-day heavy use, 16-day Power Saver, dual-engine Snapdragon W5/BES architecture, and health features, but no public raw PPG/IBI developer API was found. Source: <https://www.oneplus.com/us/oneplus-watch-3>
- **Mobvoi TicWatch Atlas and Xiaomi Watch 2 Pro:** Mobvoi documents Wear OS 4, microphone, 628 mAh battery, Snapdragon W5+ Gen 1, dual display, up to 90 hours Smart Mode, up to 45 days Essential Mode, and PPG/SpO2/skin-temperature sensors. Xiaomi Watch 2 Pro is also a Wear OS compatibility sample with Snapdragon W5+ class hardware. No public Mobvoi or Xiaomi raw PPG/IBI developer API was found, so both remain secondary compatibility tests rather than HRV/stress recommendations. Sources: <https://www.mobvoi.com/us/pages/ticwatchatlas>, <https://www.mi.com/global/product/xiaomi-watch-2-pro/specs/>
- **Garmin:** Garmin Health SDK is excellent technically and documents real-time heart rate, stress, accelerometer, device battery, and enhanced beat-to-beat interval streams, but it is an enterprise/approved integration path for Garmin devices, not a Wear OS ClawHark app/watchface runtime. Source: <https://developer.garmin.com/health-sdk/overview/>
- **Polar / Suunto / COROS:** Polar AccessLink documents continuous HR samples and training-session HR/RR fields after sync; Suunto's API portal documents workout FIT and 24/7 data APIs; COROS documents consumer HRV Index and Wellness Check HRV/stress. These are companion or research inputs only because they do not run the current Wear OS app, WFF face, foreground mic recorder, or Health Services bridge. Sources: <https://www.polar.com/accesslink-api/>, <https://apizone.suunto.com/>, <https://apizone.suunto.com/apis>, <https://support.coros.com/hc/en-us/articles/360058469472-Heart-Rate-Variability-HRV>, <https://support.coros.com/hc/en-us/articles/22933466501012-Wellness-Check>
- **Amazfit / Zepp / Huawei:** Zepp OS developer docs describe watch faces and mini programs for Zepp OS devices such as Amazfit watches, and Huawei Health Kit documents an HMS/HarmonyOS health ecosystem. These may be future separate-platform or companion projects, but they are not Wear OS/WFF/Health Services support for this repo. Sources: <https://docs.zepp.com/docs/intro/>, <https://docs.zepp.com/docs/v2/reference/related-resources/device-list/>, <https://developer.huawei.com/consumer/en/hms/huaweihealth/>
- **Health Connect, Oura, WHOOP, Fitbit, Apple:** Health Connect has an RMSSD record type with event time, metadata, and a valid 1-200 ms value range, but it is a record store, not the live watch sensor contract. Oura Ring 4 official battery estimate is 5-8 days and its API exposes daily summaries plus time-series HR scopes. WHOOP API exposes recovery with RMSSD HRV and RHR, while WHOOP support lists a 14-day estimated battery for WHOOP 5.0/MG. Apple Watch Ultra 3 has excellent hardware and 42h/72h battery claims, but it is the wrong runtime and HealthKit's HRV type is SDNN, not ClawHark's live RMSSD path. Sources: <https://developer.android.com/reference/androidx/health/connect/client/records/HeartRateVariabilityRmssdRecord>, <https://support.ouraring.com/hc/en-us/articles/35694051065235-Oura-Ring-4-Battery-Life>, <https://cloud.ouraring.com/docs/authentication>, <https://developer.whoop.com/api/>, <https://support.whoop.com/s/article/Battery-Pack-and-Charging-Common-Questions>, <https://support.google.com/fitbit/answer/14237938>, <https://www.apple.com/apple-watch-ultra-3/specs/>, <https://developer.apple.com/documentation/healthkit/hkquantitytypeidentifier/heartratevariabilitysdnn>

Do not update this table from memory. Before changing a recommendation, re-open the official device/spec/API pages, record the checked date, and keep the conclusion tied to ClawHark evidence: Wear OS runtime, WFF face, unsilenced microphone, Health Services baseline data, Drive/Agent center content, live HRV/IBI path, and measured ClawHark battery drain.

## Hard Gates

Use these gates before comparing marketing features.

1. **Main ClawHark watch must run Wear OS.** Without Wear OS, the current Android app, Watch Face Format package, complications, foreground recorder, and Drive sync do not run.
2. **Main ClawHark watch must support a user-visible microphone re-arm path.** Android's microphone foreground-service type can continue capture from the background, but `RECORD_AUDIO` is while-in-use restricted: a background/boot start cannot be trusted to create a working mic service. A watch can be a great health device and still fail ClawHark if it cannot keep the hardware microphone unsilenced after visible start. Sources: <https://developer.android.com/develop/background-work/services/fgs/service-types>, <https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start>
3. **Portable live HR/activity must come through Health Services first.** Health Services is the Wear OS portability layer for HR, passive/daily metrics, exercise, and activity evidence. Do not build the baseline around vendor consumer apps. Source: <https://developer.android.com/health-and-fitness/health-services/compatibility>
4. **Live HRV requires real beat/IBI/raw PPG evidence.** A product page that says "heart rate", "stress", "ECG", or "HRV" is not enough. ClawHark needs Android `Sensor.TYPE_HEART_BEAT`, Samsung Health Sensor SDK IBI/raw PPG, or another documented developer-accessible stream. Android `TYPE_HEART_BEAT` is a beat-peak event with a confidence value; if the watch does not expose it, ClawHark must report `hrv_available=false`. For Samsung, prove both the tracker capability and the relevant permission grant because raw PPG has an additional Samsung permission beyond normal heart-rate access on current Android targets. Sources: <https://developer.android.com/reference/android/hardware/SensorEvent>, <https://developer.samsung.com/health/sensor/guide/data-specifications.html>, <https://developer.samsung.com/health/sensor/guide/permission-request.html>
5. **Post-hoc HRV and sports data are companion context, not live face triggers.** Health Connect RMSSD, Oura, WHOOP, Garmin Connect, Polar, Suunto, COROS, Fitbit, and Apple Health are valuable for Agent summaries and recovery baselines, but they should not interrupt the watchface unless latency, sample time, and source provenance are proven. Health Connect RMSSD is a valid record type, but it is still a record store, not a real-time watch sensor contract. Source: <https://developer.android.com/reference/androidx/health/connect/client/records/HeartRateVariabilityRmssdRecord>
6. **Battery claims are only a starting prior.** Continuous microphone + Health Services + WFF complications + Drive sync is outside the normal "smartwatch use" profile. Prefer larger batteries, but accept a watch only after ClawHark's own `battery_drain_percent_per_hour`, `mic_silenced_by_system`, health freshness, and upload backlog survive a 12-24 hour run.

## HRV Capability Tiers

| Tier | Evidence | ClawHark meaning | Devices/sources |
| --- | --- | --- | --- |
| Tier 0 | No live HRV/IBI/raw beat path | HR only; explicit `hrv_available=false`; stress can only use conservative HR-only fallback | Pixel Watch 3 in current testing |
| Tier 1 | Health Connect/cloud/vendor HRV or RR after sync | Agent recovery context only until latency/provenance is measured | Fitbit/Pixel Fitbit stack, Oura, WHOOP, Garmin Connect, Polar, Suunto, COROS |
| Tier 2 | Android `Sensor.TYPE_HEART_BEAT` beat events | Native RMSSD/SDNN/pNN50 path if confidence, contact, timestamp, and HR mismatch gates pass | Any Wear OS watch that actually exposes the sensor |
| Tier 3 | Vendor developer IBI or raw PPG stream on Wear OS | Best route for live stress research; can compute/validate HRV with richer diagnostics | Samsung Health Sensor SDK on Galaxy Watch4+ |
| Tier 4 | Vendor stress/recovery score only | Useful as external context, not a primary ClawHark signal unless raw inputs and timing are auditable | Consumer Samsung/OnePlus/Garmin/Polar/Suunto/COROS/Oura/WHOOP/Amazfit/Huawei app scores |

Samsung is the only mainstream Wear OS path found with public docs for Tier 3: `HEART_RATE_CONTINUOUS` includes IBI at 1 Hz and `PPG_CONTINUOUS` exposes green/IR/red PPG at 25 Hz; the same docs note continuous trackers are designed for low battery consumption, while EDA is Watch8-series-or-later. This does not automatically make Samsung the production daily driver, but it makes it the strongest HRV/stress research watch. Treat Samsung Tier 3 as incomplete until ClawHark records `health_capabilities`, accepted HRV JSONL, permission state, and stress/watchface evidence from the actual watch; do not assume raw PPG is usable in production just because the watch has the hardware.

## Stress API Reality Matrix

This matrix is the rule for supported-device documentation. Stress, readiness, body response, body battery, vascular load, and mind/body labels are consumer features until ClawHark can audit the producer, timestamp, quality, permission state, and sample freshness.

| Device family or source | Consumer stress/recovery feature | Developer-accessible path found | Live watchface treatment | Buying implication |
| --- | --- | --- | --- | --- |
| Pixel Watch 3 / Pixel Watch 4 | Fitbit HRV, readiness, body response, cEDA, ECG, sleep/recovery views | Portable Health Services HR/daily metrics; Android raw `TYPE_HEART_BEAT` only if exposed by the watch | Primary path is HR + movement context; HRV remains `hrv_available=false` or `waiting_for_beat_events` until raw beat events appear in ClawHark artifacts | Best production/runtime path, not an HRV purchase |
| Samsung Galaxy Watch4+ / Watch5 Pro / Watch8 / Ultra | Samsung Health stress, Energy Score, vascular load, ECG, sleep coaching, body composition | Samsung Health Sensor SDK: `HEART_RATE_CONTINUOUS` IBI; `PPG_CONTINUOUS` raw green/IR/red; advanced trackers behind Samsung permissions; Watch8-series EDA/MF-BIA | Candidate for live RMSSD/stress only after L3 app/face/mic passes, SDK permission is granted, and accepted HRV JSONL proves quality | Best HRV/stress research purchase; Watch5 Pro is the cheaper IBI/RMSSD route |
| Xiaomi Watch 5 | Mi Fitness all-day stress, one-tap health assessment, HR/SpO2/sleep views | No public Xiaomi raw IBI/raw PPG/stress developer API found in this pass | Treat as HR + movement + battery test through Health Services until a real API appears | Battery experiment only |
| OPPO Watch X3 / OnePlus Watch 4 / OnePlus Watch 3 | OHealth mind/body, HRV-backed health insights, ECG in some regions, 60s overview | No public OPPO/OnePlus raw IBI/raw PPG/stress developer API found in this pass | Treat as HR + movement + battery test through Health Services until a real API appears | Battery experiment only |
| Mobvoi / Xiaomi Watch 2 Pro / legacy Wear OS | Vendor health dashboards and standard optical HR features | No strong public raw IBI/raw PPG developer API found | Compatibility or battery smoke test only; HRV unavailable unless Android raw beat events are actually logged | Borrow/test, do not buy first |
| Garmin | Body Battery, stress, HRV status, training readiness | Garmin Health SDK can stream HR, stress, enhanced beat-to-beat intervals, accelerometer, and battery for approved integrations | Not a Wear OS ClawHark runtime; useful only through a future external Agent bridge with latency/provenance | Best external recovery/research ecosystem, not the recorder watch |
| Polar | Continuous HR, training load, sleep/recovery features | AccessLink post-sync continuous HR and training-session HR/RR fields | Companion context only; not the Wear OS recorder/watchface runtime | Useful sports/recovery source, not the recorder watch |
| Suunto | Training/recovery and sports metrics | Suunto API workout FIT and 24/7 data APIs | Companion context only; not the Wear OS recorder/watchface runtime | Useful sports/recovery source, not the recorder watch |
| COROS | HRV Index, Wellness Check HRV/stress, training metrics | No public live ClawHark runtime/API path found in this pass | Consumer context only until official API + timestamps + latency are proven | Useful comparison ecosystem, not the recorder watch |
| Amazfit / Zepp / Huawei | Vendor stress/HRV/health features and long battery | Zepp OS and Huawei Health Kit are separate platform ecosystems | Separate product or delayed companion import only | Do not buy for this repo's primary watch |
| Oura Ring 4 | Readiness, sleep, night HRV, recovery | Oura API scopes for daily summaries and time-series HR; cloud/post-hoc sync | Agent companion context only; never a live watchface interrupt until latency is measured | Good overnight context, no microphone/watchface |
| WHOOP 5.0/MG | Recovery score, RMSSD HRV, RHR, strain | WHOOP API recovery records include RMSSD HRV and RHR after sync | Agent companion context only | Good recovery context, no Wear OS runtime |
| Apple Watch / HealthKit | HRV, training load, vitals, watchOS health features | HealthKit HRV is SDNN and Apple Watch runs watchOS, not Wear OS | Out of scope for this repo unless a separate watchOS/iOS product is built | Benchmark only |

Promotion rule: a consumer stress or HRV label can make a device interesting, but it cannot make the watch supported. Support status changes only after ClawHark artifacts show the exact live data path that drove the face or the exact companion timestamp that Agent summarized.

## Source Weighting

Rank evidence in this order:

1. Current ClawHark device dump from `health_capabilities`, `health_latest.json`, and JSONL batches.
2. Official platform/API docs from Android, Samsung, Garmin, Apple, Oura, WHOOP, or the watch vendor.
3. Official product specs for battery, OS, microphone, sensors, and compatibility.
4. Controlled ClawHark battery/thermal/mic tests on the exact watch.
5. Reviews, forums, and consumer app screenshots only as leads for what to verify. They are not enough to change support status.

## Documentation Maintenance Rules

Update the hardware docs as a matched set so buyers do not get conflicting guidance.

| Research change | Files to update | Required wording |
| --- | --- | --- |
| A watch becomes a better production buy | `SUPPORTED_DEVICES.md`, `WATCH_SELECTION.md`, and this file | Exact model/size/SKU plus the ClawHark L3 evidence that beat Pixel Watch 3 |
| A watch becomes a better HRV/stress buy | All three docs plus SDK implementation notes | Exact live data path: Android raw heartbeat, Samsung IBI/raw PPG, or another developer stream; consumer scores are not enough |
| A watch becomes a better battery buy | All three docs | Measured `battery_drain_percent_per_hour`, mic truth, HR freshness, Drive/health backlog, and face refresh state |
| A companion source becomes useful | Supported/selection docs and Agent ingestion docs | Source timestamp, import timestamp, latency, metric semantics, and whether it may ever interrupt the live face |
| A device fails | Support matrix and run card | Exact blocker: mic silenced, stale WFF, no Health Services, no IBI permission, Drive backlog, poor drain, or wrong runtime |

Do not write bare "supported." Use explicit support language: "L2 only: recording works but face/Drive not proven", "L3 primary baseline", "L4 HRV research passed", "L5 battery passed", "battery experiment only", "companion only", or "out of scope."

## Decision Matrix

| Device | ClawHark app/watchface runtime | Always-on mic path | Battery outlook | Live HR/activity | Real-time HRV/IBI outlook | Recommendation |
| --- | --- | --- | --- | --- | --- | --- |
| Pixel Watch 3 | Excellent; current target | Proven, but Android can silence mic if restarted from background after package replace | Moderate; 307/420 mAh, Google rates 24h AOD / 36h Battery Saver | Health Services HR/passive/daily metrics works in ClawHark | Weak; current device exposes HR but not Android `TYPE_HEART_BEAT` | Required baseline |
| Pixel Watch 4 45mm | Excellent Google Wear OS baseline | Expected same app path; must verify background mic after install | Best Google path; 455 mAh, up to 40h AOD / 72h Battery Saver | Expected Health Services support | Still unproven for raw beat/IBI; verify on device | Best Google baseline if buying now |
| Samsung Galaxy Watch Ultra | Excellent Wear OS runtime | Must verify with recorder | Strongest Samsung battery; 590 mAh, up to 100h Power Saving / 48h Exercise Power Saving marketing | Health Services plus Samsung stack | Strongest public path: Samsung Health Sensor SDK lists HR with IBI and raw PPG; raw PPG remains permission-gated | Best HRV/stress research target |
| Samsung Galaxy Watch8 / Classic | Excellent Wear OS runtime | Must verify with recorder | Moderate to good; Watch8 325/435 mAh, Classic 445 mAh, Watch8 up to 30h AOD | Health Services plus Samsung stack | Same Samsung SDK path; EDA/MF-BIA docs favor Watch8-series-or-later | Best mainstream Samsung SDK test |
| Samsung Galaxy Watch5 Pro | Excellent Wear OS runtime if current firmware is healthy | Must verify with recorder | Strong older Samsung class: 590 mAh, but used/refurb cell health varies | Health Services plus Samsung stack | Same `HEART_RATE_CONTINUOUS` IBI/RMSSD path; no Watch8 EDA/MF-BIA expectation | Best affordable Samsung IBI/RMSSD test |
| Xiaomi Watch 5 | Global Wear OS by Google SKU required | Must verify dual-chip behavior | Strongest official battery prior found: 930 mAh, 6-day smart / 4-day AOD / 18-day saver | Health Services likely | Weak public SDK story; consumer Mi Fitness stress is not a live third-party watch API | Battery experiment only |
| OPPO Watch X3 / OnePlus Watch 4 | Wear OS runtime | Must verify dual-engine behavior | Strong 646 mAh / 5-day smart / 16-day saver class | Health Services likely | Weak public SDK story; consumer OHealth HRV/stress is not a live third-party watch API | Battery experiment only |
| OnePlus Watch 3 | Wear OS runtime | Must verify | Older strong advertised battery | Health Services likely | Weak public SDK story; consumer OHealth HRV/stress is not a live third-party watch API | Battery experiment only if already owned/discounted |
| TicWatch Pro 5 Enduro | Wear OS runtime | Must verify | Strong advertised battery | Health Services likely | No strong public IBI/raw PPG SDK found | Fallback battery experiment |
| Garmin | Not Wear OS app runtime | Not a ClawHark recorder | Excellent device battery | Garmin cloud/SDK data, not our watch app | Strong health/IBI ecosystem, but outside our Wear OS recorder | Companion source only |
| Fitbit / Pixel Fitbit stack | Not a separate ClawHark watch runtime | Not better than Pixel Watch | Varies | Fitbit/Health Connect after sync | Useful post-hoc RMSSD, not live ClawHark control-loop data | Companion/post-hoc only |
| Oura | No watch app runtime | No recorder | Excellent ring battery | Cloud API after sync | Strong night HRV/readiness; not live watchface/mic data | Companion/post-hoc only |
| WHOOP | No watch app runtime | No recorder | Excellent band battery | Cloud API after sync | Recovery API includes RMSSD HRV; not live ClawHark watch data | Companion/post-hoc only |
| Apple Watch Ultra 3 | Wrong platform | Requires a new iOS/watchOS app stack | Good; Apple claims 42h normal / 72h Low Power | HealthKit/watchOS, not ClawHark Android path | HealthKit HRV is SDNN and post-hoc; wrong runtime | Out of scope |

## User-Facing Support Labels

Use these labels in issues, release notes, support docs, and buying advice. They keep "supported" tied to ClawHark proof instead of consumer smartwatch reputation.

| Label | Meaning for a buyer | Required evidence | Examples today |
| --- | --- | --- | --- |
| Primary supported | The current app and WFF face can be trusted as the main ClawHark surface on that exact model/firmware | L3 evidence: installed app and face, unsilenced ClawHark MIC, fresh HR or clear HR diagnostics, battery visible, Drive-backed 3-4 line center, health JSONL uploads | Pixel Watch 3 45mm after each install verification |
| Candidate upgrade | The hardware is likely to run ClawHark well, but it has not replaced the baseline until artifacts prove it | Same L3 evidence plus direct comparison against the current baseline | Pixel Watch 4 45mm |
| HRV research candidate | The watch has a credible live IBI/raw PPG/raw beat developer path, but support still starts at L3 | L3 first, then L4 accepted RMSSD/SDNN/pNN50, quality, rejection diagnostics, and no stale carryover | Samsung Galaxy Watch Ultra, Watch8/Classic, Watch5 Pro |
| Battery experiment | The watch has strong battery priors, but no proven live HRV path and no primary support until measured under ClawHark load | L3 plus L5 12-24h run with mic, Health Services, WFF, and Drive healthy | OPPO Watch X3, OnePlus Watch 4 |
| Compatibility sample | Useful to catch regressions or vendor quirks, not a recommended buy | L1-L3 smoke evidence only | Used Samsung Watch4+, TicWatch, Xiaomi, legacy Wear OS |
| Companion context | Useful health/recovery/sports data source for Agent, but not the recorder/watchface device | Source timestamp, provenance, latency, and a rule that it cannot interrupt the live face until proven current | Garmin, Polar, Suunto, COROS, Oura, WHOOP, Fitbit, Health Connect |
| Out of scope | Requires a different app/runtime/product | Separate project decision | Amazfit/Zepp, Huawei, Apple Watch for this Wear OS repo |

Rejection examples should be explicit. Write "L2 only: mic silenced after background ensure", "L3 only: no raw beat/IBI path", "battery lab only: dual-engine delayed Drive refresh", or "companion only: RMSSD arrives after sleep sync" instead of vague statements like "partially supported."

## Core API Reality

### Wear OS Health Services

Health Services is the portable Wear OS baseline. Android documents Wear Health Services as mandatory for Wear OS 3+ devices and lists required/expected data types including `HEART_RATE_BPM`, daily distance, and passive health data. ClawHark should continue to treat it as the default path for HR, steps, calories, distance, movement, and exercise context. Health Services permissions are target-SDK aware on Wear OS 6/API 36: apps targeting SDK 35 and lower keep the legacy `BODY_SENSORS` / `BODY_SENSORS_BACKGROUND` route, while targetSdk 36+ uses `android.permission.health.READ_HEART_RATE` and `android.permission.health.READ_HEALTH_DATA_IN_BACKGROUND`.

Limits:

- Health Services heart rate is BPM, not guaranteed beat-to-beat intervals.
- Health Services does not make vendor stress scores portable.
- Real HRV still requires raw heartbeat/IBI access, a vendor SDK, or a verified Health Connect/post-hoc source.

Sources: Android Health Services compatibility and permissions docs: <https://developer.android.com/health-and-fitness/health-services/compatibility>, <https://developer.android.com/health-and-fitness/health-services/permissions>

### Android Raw Sensors

ClawHark checks Android sensors because `Sensor.TYPE_HEART_BEAT` can support beat-event style HRV if exposed. Pixel Watch 3 currently exposes Health Services HR and Android heart-rate sensor capability, but not raw heartbeat events in our testing, so `hrv_available=false` is the correct behavior.

Do not infer HRV from a product page that lists a heart-rate sensor. A watch can have optical HR hardware and still not expose IBI or raw beat events to third-party apps.

Source: Android `SensorEvent` docs for `Sensor.TYPE_HEART_BEAT`: <https://developer.android.com/reference/android/hardware/SensorEvent>

### Health Connect

Health Connect has an RMSSD record type, which is useful for analysis after vendor sync. It is not a substitute for live watchface behavior unless latency and provenance are proven. Treat Health Connect HRV as Agent context, not current stress evidence, until a device proves same-day/near-real-time writes.

Source: Android `HeartRateVariabilityRmssdRecord`: <https://developer.android.com/reference/androidx/health/connect/client/records/HeartRateVariabilityRmssdRecord>

### Android Microphone Constraint

Android foreground-service microphone access is subject to while-in-use/background restrictions. If the recorder service is started or restarted from the background, Android may create an active `AudioRecord` session but mark it `silenced=true`, or the service may retain a started `AudioRecord` while Android no longer reports an active ClawHark MIC session. Both states mean the hardware microphone is not delivering audio. ClawHark verifies mic state after watchface/background ensure-starts, surfaces `mic_silenced_by_system`, `mic_session_present`, `mic_session_active`, `mic_session_observable`, and `mic_hardware_active` on the bridge, restarts stale missing-session `AudioRecord` instances, and makes the watchface show a mic takeover instead of quietly displaying normal content.

The Android microphone privacy indicator is a useful human sanity check, especially on Pixel Watch: if ClawHark says it is recording and no mic indicator appears while the service is actively trying to capture, treat that as failed capture until `dumpsys audio` proves otherwise. The reverse is also true: an indicator only proves that some app is accessing the mic, so the acceptance check must still match `pack:ai.etti.clawhark`, source `MIC`, and an unsilenced session.

Operational rule: after install/package replacement or any OS-muted mic state, foreground ClawHark once from the face/app/notification to re-arm. Once started from a visible app path, the foreground microphone service can continue in the background.

Sources: Android foreground-service restrictions, microphone service type docs, and microphone privacy indicator docs: <https://developer.android.com/about/versions/12/foreground-services>, <https://developer.android.com/develop/background-work/services/fgs/service-types>, <https://support.google.com/android/answer/13532937>

## Device Notes

### Pixel Watch 3

Current status: supported baseline and the main target.

Known from current ClawHark verification:

- App and WFF face install on Pixel Watch 3.
- Health Services HR and daily metrics are available.
- Local health stream writes to `files/status/health_latest.json` and `files/health/pending/*.jsonl`.
- Drive health uploads target `ClawHark/YYYY-MM-DD/health/*.jsonl`.
- Raw heartbeat events for HRV are not exposed on the current device, so HRV is explicitly unavailable instead of fabricated.

Use this to keep the generic Google Wear OS path healthy. Keep all watchface changes verified on Pixel Watch 3 first.

Source: Pixel Watch 3 specs list Wear OS, optical HR, ECG-compatible electrical sensors, cEDA, skin temperature, and other sensors: <https://store.google.com/us/product/pixel_watch_3_specs>

Battery note: the 45mm model's 420 mAh cell is materially better than the 41mm model's 307 mAh cell, even though Google rates both sizes at up to 24h with AOD and up to 36h in Battery Saver. For ClawHark, prefer the 45mm Pixel Watch 3 when buying or testing replacement baseline hardware.

### Pixel Watch 4

Current status: best Google baseline upgrade candidate, not yet proven in this repo.

Why it matters:

- It keeps the Pixel/Wear OS app model closest to Pixel Watch 3.
- Google lists Wear OS 6, integrated microphone/speaker, the same general sensor family ClawHark already understands, and faster charging.
- Google specs show improved battery classes versus Pixel Watch 3: 41mm is 325 mAh with up to 30h AOD / 48h Battery Saver, while 45mm is 455 mAh with up to 40h AOD / 72h Battery Saver.
- The 45mm model also upgrades the Google baseline to Snapdragon W5 Gen 2 plus the Cortex-M55 co-processor, giving it the best chance of absorbing ClawHark's mic + health + WFF load without vendor SDK complexity.
- It should be the first "buy new Google watch" candidate if the goal is production-like daily use with minimal vendor SDK complexity.

Risks:

- No public evidence yet that it exposes raw heartbeat/IBI to third-party apps.
- The Android microphone while-in-use constraint still applies.
- All claims must be verified on-device with ClawHark capability dumps.
- The 41mm model is likely the wrong choice for always-on recording unless wrist size forces it; the 45mm battery is materially better.

Source: Pixel Watch 4 specs: <https://store.google.com/product/pixel_watch_4_specs?hl=en-US>

### Samsung Galaxy Watch Ultra

Current status: best HRV/stress research target.

Why it is the serious next test:

- It remains Wear OS, so the ClawHark app/watchface path is plausible.
- Samsung Health Sensor SDK is compatible with Galaxy Watch4 and later Wear OS powered by Samsung watches.
- Samsung documents heart rate including inter-beat intervals, raw PPG continuous data, ECG, EDA, SpO2, skin temperature, BIA/MF-BIA, accelerometer, and other data.
- The SDK docs explicitly call out continuous tracking and lower battery consumption through Samsung's sensor stack.
- Samsung markets the Ultra as the long-battery rugged path; current Samsung pages put the Ultra class at 590 mAh with up to 100h Power Saving and up to 48h Exercise Power Saving. Treat that as battery headroom, not proof that continuous ClawHark mic + health + SDK streams will be safe.

Risks:

- Production access may require Samsung approval or partner constraints, especially for raw PPG and other trackers behind `READ_ADDITIONAL_HEALTH_DATA`.
- IBI and raw PPG are separate validation targets: `HEART_RATE_CONTINUOUS` may be enough for RMSSD if IBI quality is good, while `PPG_CONTINUOUS` adds richer diagnostics but also adds Samsung-specific permission and packaging risk.
- EDA availability differs by model/generation; Samsung's data-spec page notes EDA measurement availability for Watch8 series or later, so verify exact Ultra model and SDK behavior.
- Continuous sensor plus continuous microphone is still an unknown battery/thermal test.

Sources: Samsung Galaxy Watch Ultra specs and Samsung Health Sensor SDK docs: <https://www.samsung.com/us/watches/galaxy-watch-ultra/>, <https://developer.samsung.com/health/sensor/guide/introduction.html>, <https://developer.samsung.com/health/sensor/guide/data-specifications.html>, <https://developer.samsung.com/health/sensor/guide/permission-request.html>, <https://developer.samsung.com/health/sensor/api-reference/com/samsung/android/service/health/tracking/data/HealthTrackerType.html>

### Samsung Galaxy Watch8 / Watch8 Classic

Current status: best mainstream Samsung SDK test.

Why it matters:

- Watch8 is current-generation Samsung Wear OS hardware and ships with Samsung's current One UI Watch / Wear OS stack.
- Samsung lists 325 mAh for the 40mm Watch8 and 435 mAh for the 44mm Watch8 with up to 30h AOD; Watch8 Classic is a 445 mAh class device.
- It should expose the Samsung Health Sensor SDK path if Samsung's compatibility promises hold for Galaxy Watch4 and later; Watch8-series-or-later is also the current SDK line for EDA and multi-frequency BIA.
- It may be a more realistic daily-wear Samsung test than Ultra if size/weight matters.

Risks:

- Samsung-phone dependencies can affect consumer health features; ClawHark must verify what Health Services and Samsung SDK expose to our app on the exact phone/watch pairing.
- For first-party Samsung health features, non-Samsung Android pairings are not equivalent to Samsung-phone pairings. If the test phone is a Pixel or other non-Samsung phone, the result must say whether the Samsung SDK permission flow, tracker availability, and IBI/raw PPG data matched the expected Samsung-phone path.
- Battery is not OnePlus/Garmin-class. Continuous mic plus sensor SDK streams may still be too aggressive.
- HRV/IBI is only useful if the SDK can be shipped and run under the app's production signing/distribution constraints.
- Raw PPG/EDA/MF-BIA research must prove Samsung `READ_ADDITIONAL_HEALTH_DATA` grant in addition to tracker support; do not treat consumer Samsung Health data as a substitute.

Sources: Samsung Watch8 specs and Samsung Health Sensor SDK: <https://www.samsung.com/us/watches/galaxy-watch8/>, <https://developer.samsung.com/health/sensor/guide/introduction.html>, <https://developer.samsung.com/health/sensor/guide/permission-request.html>, <https://developer.samsung.com/health/sensor/api-reference/com/samsung/android/service/health/tracking/data/HealthTrackerType.html>

### Samsung Galaxy Watch5 Pro

Current status: best affordable Samsung IBI/RMSSD test when EDA/MF-BIA is not required.

Why it matters:

- Watch5 Pro is a Galaxy Watch4+ Wear OS powered by Samsung device, so it belongs in the public Samsung Health Sensor SDK compatibility family.
- Samsung's Watch5 Pro launch specs list BioActive optical heart-rate, electrical heart-signal, and BIA sensors, plus a 590 mAh battery class.
- The implemented ClawHark Samsung bridge should probe SDK/platform/tracker availability, start `HEART_RATE_CONTINUOUS`, log HR as `samsung_health_sensor_hr`, and derive RMSSD/SDNN/pNN50 from IBI as `samsung_health_sensor_ibi`.
- It is usually the better value than Watch8 if the only question is whether Samsung IBI can produce accepted ClawHark RMSSD under continuous microphone load.

Risks:

- Used/refurb battery health can erase the paper battery advantage.
- Firmware/One UI Watch state and paired-phone behavior must be recorded with the test packet.
- No Watch8 EDA/MF-BIA expectation: if those stress-context channels matter, buy Watch8/Classic instead.
- It is not promoted until L3 app/face/mic proof and L4 accepted IBI-derived HRV artifacts exist.

Sources: Samsung Watch5 Pro launch specifications and Samsung Health Sensor SDK: <https://news.samsung.com/global/samsung-leads-holistic-health-innovation-with-galaxy-watch5-and-galaxy-watch5-pro>, <https://developer.samsung.com/health/sensor/guide/introduction.html>, <https://developer.samsung.com/health/sensor/guide/data-specifications.html>, <https://developer.samsung.com/health/sensor/guide/developer-mode.html>

### Xiaomi Watch 5

Current status: current highest battery-prior experiment, not HRV API target.

What looks good:

- Xiaomi official pages list Wear OS by Google, a 930 mAh nominal battery, 6-day smart mode, 4-day AOD smart mode, 18-day power saver, and Snapdragon W5 Gen 1 + BES2800BP dual-chip architecture.
- The specs page lists microphone and speaker support, 2 GB RAM / 32 GB storage, PPG and EMG sensors, dual-band GNSS, NFC, and Bluetooth calling.
- The health page advertises all-day HR, all-day stress, SpO2, sleep, and one-tap health assessment, which are useful consumer clues for what to validate.

What is missing:

- No public Xiaomi/Mi Fitness developer SDK found for raw PPG, IBI, live HRV, ECG, vascular checks, or stress scores.
- Consumer all-day stress does not equal a third-party real-time watch API.
- Long battery depends on dual-chip behavior; verify whether ClawHark's foreground microphone service, WFF complication refresh, Drive sync, and Health Services cadence stay alive during screen-off, AOD, overnight, and power-saving transitions.
- Exact regional SKU matters. Buy/test only a global Wear OS/GMS model unless the test is explicitly about regional failure modes.

Use it only if the test question is "can the largest official Wear OS battery prior keep ClawHark's mic plus Health Services alive?"

Sources: Xiaomi Watch 5 global and specs pages: <https://www.mi.com/global/product/xiaomi-watch-5/?skupanel=1>, <https://www.mi.com/ae-en/product/xiaomi-watch-5/specs/>

### OPPO Watch X3 / OnePlus Watch 4

Current status: current battery experiment, not HRV API target.

What looks good:

- OPPO Watch X3 official specs list Wear OS 6.0, Google Play, Google Wallet, Google Maps, Bluetooth calls, 646 mAh typical battery, 5-day smart mode, 3-day heavy use, 16-day power saver, and a Snapdragon W5 + BES2800BP dual-engine architecture.
- OnePlus Watch 4 official material advertises the same 5-day smart / 16-day saver class and dual-engine Snapdragon W5/BES2800 architecture.
- The class has consumer health features such as HR, blood oxygen, wrist temperature, sleep, mind/body, ECG in selected markets, and OHealth/OPPO health views.

What is missing:

- No public OPPO/OnePlus/OHealth developer SDK found for raw PPG, IBI, live HRV, ECG, vascular checks, or stress scores.
- Consumer HRV/stress in OHealth does not equal a third-party real-time watch API.
- Long battery depends on dual-engine Wear OS/RTOS architecture; verify whether ClawHark's foreground microphone service, WFF complication refresh, Drive sync, and Health Services cadence stay alive when the watch shifts low-power work to the MCU/RTOS side.

Use it only if the test question is "how long can ClawHark's mic plus Health Services run on a long-battery Wear OS watch?"

Sources: OPPO Watch X3 specs and launch note, plus OnePlus Watch 4 product page: <https://www.oppo.com/en/accessories/watch-x3/specs/>, <https://www.oppo.com/en/newsroom/press/oppo-launches-watch-x3/>, <https://www.oneplus.com/global/oneplus-watch-4>

### OnePlus Watch 3

Current status: older battery experiment, not HRV API target.

OnePlus Watch 3 still matters if it is already available: OnePlus advertises Wear OS 5, 5-day smart mode, 3-day heavy use, 16-day power saver, and dual-engine behavior. For a new purchase, it is no longer the first battery experiment because Xiaomi Watch 5 has a much larger official battery prior, and OPPO Watch X3 / OnePlus Watch 4 move the class to Wear OS 6 with a newer 5-day/16-day dual-engine story. The same blockers apply: no public OnePlus/OHealth raw PPG/IBI developer SDK was found, and consumer stress/mind-body/HRV labels must not drive ClawHark without auditable raw evidence.

Sources: <https://www.oneplus.com/us/oneplus-watch-3>, <https://www.oneplus.com/us/oneplus-watch-3-43mm>

### TicWatch Atlas / Pro 5 Enduro

Current status: fallback battery experiment.

Strengths:

- Wear OS runtime.
- Strong battery marketing and dual-display design. Atlas is documented with Wear OS 4, integrated microphone, 628 mAh battery, up to 90 hours Smart Mode, up to 45 days Essential Mode, Snapdragon W5+ Gen 1, and typical health sensors.
- Typical wearable sensors and Mobvoi Health companion path.

Weakness:

- No strong public developer evidence for raw PPG, IBI, or live HRV/stress API access by ClawHark.
- Mobvoi health features should be treated as consumer-app features until a developer API is proven.
- Software/update confidence is lower than Pixel and Samsung, so do not choose this as the first non-Pixel production target.

Sources: Mobvoi TicWatch Atlas and Pro 5 Enduro pages: <https://www.mobvoi.com/us/pages/ticwatchatlas>, <https://www.mobvoi.com/pages/ticwatchpro5enduro>

### Garmin

Current status: excellent companion ecosystem, not a ClawHark watch recorder.

Garmin has strong health/stress/HRV infrastructure. Garmin Health API includes all-day metrics such as steps, HR, sleep, stress, Body Battery, and enhanced beat-to-beat interval options after device sync. Garmin Health SDK advertises live streams such as HR, stress, accelerometer, and enhanced beat-to-beat intervals for approved integrations.

Why it is not primary:

- It is not Wear OS, so our Android watch app, WFF face, and microphone recorder do not run as-is.
- API access is approval/business-program dependent.
- It may become the best Agent recovery companion if we want high-quality HRV/stress without demanding live watchface control.

Best use: companion Agent data source for recovery/stress, not the main recorder.

Sources: Garmin Health API and Health SDK: <https://developer.garmin.com/gc-developer-program/health-api/>, <https://developer.garmin.com/health-sdk/overview/>

### Fitbit / Pixel Fitbit Stack

Current status: post-hoc health context only.

Fitbit explains HRV as RMSSD from heart-rate data, and Fitbit/Google can provide useful sleep/recovery context. But Fitbit HRV is not a direct live ClawHark watchface/control-loop source. On Pixel Watch, the ClawHark app should use Health Services directly for live HR and daily metrics, then let Agent consume Fitbit/Health Connect data separately if available.

Source: Fitbit HRV help: <https://support.google.com/fitbit/answer/14237938>

### Oura

Current status: strong night recovery context, not a watch recorder.

Oura Ring 4 battery is documented at 5-8 days under Oura's assumptions. Oura documents HRV as night-focused, with sleep/recovery summaries and API access through OAuth/PAT scopes such as daily summaries and time-series heart rate. This is valuable for Agent's longer-horizon recovery model, but it cannot replace live watchface HR/stress or microphone recording.

Sources: Oura HRV, battery, and API docs: <https://support.ouraring.com/hc/en-us/articles/360025441974-Heart-Rate-Variability>, <https://support.ouraring.com/hc/en-us/articles/35694051065235-Oura-Ring-4-Battery-Life>, <https://cloud.ouraring.com/docs/authentication>

### WHOOP

Current status: strong recovery API, not a watch recorder.

WHOOP support lists a 14-day estimated battery for WHOOP 5.0/MG with either Basic Charger or Wireless PowerPack charging. WHOOP's developer API includes recovery scope with HRV RMSSD and resting HR. That is useful context after sync, but WHOOP has no Wear OS watchface/app runtime for this recorder.

Sources: WHOOP battery support and API docs: <https://support.whoop.com/s/article/Battery-Pack-and-Charging-Common-Questions>, <https://developer.whoop.com/api>

### Apple Watch Ultra 3

Current status: excellent non-Android watch, out of scope for this repo.

Apple Watch Ultra 3 is relevant only as a benchmark for what a mature wearable platform can do. Apple lists up to 42 hours normal use and 72 hours Low Power Mode. HealthKit exposes HRV as SDNN samples that Apple Watch records automatically, and watchOS workout sessions can stream high-frequency HR during workouts.

Why it is not primary:

- It cannot run the ClawHark Android app, Wear OS WFF face, or our current Drive/recorder stack.
- Reusing Apple Watch would mean a separate watchOS app, iOS companion, HealthKit sync path, and different HRV semantics.
- HealthKit HRV is SDNN, while ClawHark's current stress model expects RMSSD from raw RR/IBI.

Sources: Apple Watch Ultra 3 specs and HealthKit HRV docs: <https://www.apple.com/apple-watch-ultra-3/specs/>, <https://developer.apple.com/documentation/healthkit/hkquantitytypeidentifier/heartratevariabilitysdnn>

## New Watch Verification Plan

Run this before trusting any candidate.

### 1. Install App And WFF

```bash
./gradlew testDebugUnitTest assembleDebug :watchface:assembleDebug --console=plain
adb -s "$SERIAL" install -r app/build/outputs/apk/debug/app-debug.apk
adb -s "$SERIAL" install -r watchface/build/outputs/apk/debug/watchface-debug.apk
adb -s "$SERIAL" shell pm grant ai.etti.clawhark android.permission.RECORD_AUDIO || true
adb -s "$SERIAL" shell pm grant ai.etti.clawhark android.permission.POST_NOTIFICATIONS || true
adb -s "$SERIAL" shell pm grant ai.etti.clawhark android.permission.BODY_SENSORS || true
adb -s "$SERIAL" shell pm grant ai.etti.clawhark android.permission.BODY_SENSORS_BACKGROUND || true
adb -s "$SERIAL" shell pm grant ai.etti.clawhark android.permission.ACTIVITY_RECOGNITION || true
adb -s "$SERIAL" shell pm grant ai.etti.clawhark android.permission.health.READ_HEART_RATE || true
adb -s "$SERIAL" shell pm grant ai.etti.clawhark android.permission.health.READ_HEALTH_DATA_IN_BACKGROUND || true
adb -s "$SERIAL" shell am start -n ai.etti.clawhark/.MainActivity
```

### 2. Select And Screenshot The Face

```bash
adb -s "$SERIAL" shell am broadcast \
  -a com.google.android.wearable.app.DEBUG_SURFACE \
  --es operation set-watchface \
  --es watchFaceId ai.etti.clawhark.face

adb -s "$SERIAL" shell dumpsys wallpaper | grep -E 'ai\.etti\.clawhark\.face|DeclarativeWatchFaceRuntime'
adb -s "$SERIAL" exec-out screencap -p > /tmp/clawhark-watchface.png
```

On Samsung WFF runtimes, `dumpsys wallpaper` may name `DeclarativeWatchFaceRuntime*` instead of `ai.etti.clawhark.face`; accept that only if the ClawHark WFF package is installed/aligned and the screenshot shows the ClawHark face.

Pass criteria:

- Time visible.
- Top-left HR comes from ClawHark's `HeartRateComplicationService`, not a misleading WFF `HR 0`.
- Top-left HR refreshes from the app-backed HR provider when accepted fresh HR changes, even if the center Drive/Agent text is stable.
- Top-left HR requests an immediate refresh when HR reaches the attention band (`>=100 bpm`) or a fresh no-contact/low-accuracy/invalid/timestamp/permission/off-wrist/raw-sensor-failed diagnostic appears.
- Battery visible.
- Center card shows 3-4 newline-separated Drive/Agent content lines from `ClawHark/agent_face.json` in normal mode. Four explicit `watchface_lines` are preferred; three is the minimum accepted payload. A single long Drive `watchface` / `watchface_lines` string is wrapped into visible 3-4 line center content before falling back to vitals. On Pixel Watch 3, the WFF center slot is the main below-time surface at `414x260`; the `LONG_TEXT` body receives the full selected 3-4 line block so Drive copy fills the lower center instead of being split into a small title and shortened body. Audit `agent_face_visible_watchface_lines` for the exact selected Drive lines after wrapping, truncation, and derived fallback.
- `files/status/clawhark_status.json`, `files/status/health_latest.json`, `dynamic_face`, and `complication_insight` evidence all expose `agent_face_drive_backed`, `agent_face_visible_watchface_lines`, and `agent_face_visible_watchface_line_count`, so Agent can verify the visible center came from Drive rather than local fallback copy. Dynamic Agent takeovers additionally expose exact source copy through `agent_face_dynamic_context_watchface_lines`, and visible dynamic events mirror it as `dynamic_face_watchface_lines` with those lines included in `dynamic_face_signature`.
- The local cache must have the matching `agent_face.drive_marker.json` written by the Drive sync path for the current payload hash. Manual/local `files/status/agent_face.json` writes can smoke-test parsing screens but must not satisfy normal Drive watchface mode.
- The recorder/watchface loop refreshes the Drive payload on a 30 minute throttle in the all-day battery profile, so Agent should update `ClawHark/agent_face.json` rather than relying on local app text or static prompt copy; manual `Sync Drive` and upload actions still force a refresh.
- Center/status watchface complication requests include a throttled Agent Face refresh hint so active faces keep pulling Agent's Drive payload through the recorder service; HR-only complication requests just ensure recording and avoid Drive refresh hints.
- If Wear requests `SHORT_TEXT` for the center slot, the provider still preserves the newline Drive body instead of truncating it to a one-line snippet.
- Missing, too-short, unparsable, or unmarked Drive content falls through to health/vitals status instead of fake local prompt copy or local metadata padding. Expired Drive-backed lines may remain visible as last-known Agent copy, but expiration is audit-only and must not become stale/stress/backlog center text.
- Mic/recorder recovery overrides normal Drive content. Routine upload/backlog state remains audit-only for Agent and must not own the center. Agent dynamic takeovers are priority-arbitrated against local health dynamic modes on the documented 1-100 scale: HR 110 beats Agent priority 80, mild HR 101 can yield to fresh Agent priority 80, and protected local modes still always win only for biking/exercise HR, critical HR, and low-battery safety. Stress remains logged for Agent and Drive, but stress-only context no longer owns the watchface.
- During biking/cycling exercise, the center face intentionally becomes Zone 2 coaching. This applies both to explicit biking `exercise_type` values and biking/cycling `activity_state` aliases such as `USER_ACTIVITY_BIKING`. Fresh HR shows the zone and rounded BPM, with guidance to hold, move up, or ease down toward `120-140` BPM; missing HR shows `Z2 --` plus one diagnostic line such as `Sensor HR waiting`. Biking/cycling is a long-lived state-change context so a normal ride does not age out after the generic short exercise window. The app-rendered debug/non-WFF face gets that diagnostic from the same `WatchFaceCenterText.body(presentation)` path as the WFF center. Exercise labels stay in Drive audit evidence but are not visible center copy.

### 3. Confirm The Hardware Mic Is Really Active

```bash
adb -s "$SERIAL" shell dumpsys audio \
  | grep -A4 -B2 'pack:ai.etti.clawhark'
```

Pass criteria:

- Active recording session for `pack:ai.etti.clawhark`.
- `source client=MIC`.
- `silenced:false` or `not silenced`.

If the session is `silenced:true`, foreground ClawHark once from the watchface/app/notification. Then repeat the dump. The watchface should also show `Mic muted` when the bridge reports `mic_silenced_by_system=true`.

### 4. Dump Health Capability And Latest Health

```bash
adb -s "$SERIAL" shell "run-as ai.etti.clawhark cat files/status/clawhark_status.json"
adb -s "$SERIAL" shell "run-as ai.etti.clawhark cat files/status/health_latest.json"
adb -s "$SERIAL" shell "run-as ai.etti.clawhark tail -n 160 files/logs/clawhark.log"
```

Pass criteria for generic ClawHark:

- `heart_rate_available=true` with fresh `heart_rate_bpm` after wearing the watch.
- `heart_rate_presentation_visible_text` matches the visible top-left WFF HR text; `heart_rate_presentation_label`, `heart_rate_presentation_title`, `heart_rate_presentation_state`, and `heart_rate_presentation_reason` remain available for numeric label/title and machine-readable diagnostic audit.
- New accepted/rejected HR or HRV samples update `heart_rate_presentation_*` / `hrv_presentation_*` in `files/status/health_latest.json` immediately; they must not rely only on the periodic bridge freshness refresh. HR and HRV presentation audit must include `*_presentation_state` plus `*_presentation_reason` for non-accepted states so Pixel Watch 3 can say `no_sensor_contact`, `waiting_for_heart_rate_samples`, `waiting_for_beat_events`, `sensor_unavailable`, or `no_hrv_path` explicitly instead of making Agent parse display lines.
- `passive_heart_rate_available=true` or clear `passive_heart_rate_availability_*` diagnostics.
- `daily_metrics_available=true` on supported watches by default, with dated daily step/calorie/distance totals throttled into movement-rate evidence for Drive and stress suppression; missing permission or platform support must still emit `daily_metrics_available=false` plus a reason.
- `passive_activity_available=true` when Health Services activity callbacks are available, or clear `passive_activity_availability_*` diagnostics.
- passive activity/exercise context updates; steps/calories/distance remain optional under the 16-hour profile.
- `health_upload_status` progresses to success or an explainable retry state.

Pass criteria for HRV-capable ClawHark:

- `raw_heart_beat_sensor_available=true`, or vendor SDK IBI support is implemented and verified.
- `hrv_available=true` with fresh `hrv_rmssd_ms` under low-motion/contact conditions.
- rejected HRV windows include useful `hrv_rmssd_rejected_*` diagnostics instead of stale accepted values.

### 5. Battery Drain Test

Minimum useful tests:

- 6 hours for first screen.
- 12 hours for serious candidates.
- 24 hours for production confidence.

Record:

- `battery_level`
- `battery_charging`
- `battery_drain_percent_per_hour`
- `recording`
- `audio_session_id`
- `mic_silenced_by_system`
- `pending_local_chunks`
- `uploads_failed`
- `health_upload_status`
- watch temperature/thermal symptoms if visible

Reject a watch as primary hardware if it cannot keep microphone capture unsilenced and health telemetry active for the intended wearing window.

### Microphone Battery Lab Protocol

Use this protocol for Xiaomi Watch 5, OPPO Watch X3, OnePlus Watch 4, OnePlus Watch 3, TicWatch, and any future long-battery Wear OS candidate. The goal is not to prove that the vendor battery claim is true; the goal is to prove the watch can keep ClawHark's exact workload alive.

| Phase | Duration | What to do | Required proof | Failure meaning |
| --- | --- | --- | --- | --- |
| Install smoke | 15 minutes | Install app and WFF face, select the face, enable recorder, foreground ClawHark once, grant health/mic permissions | Face screenshot; `recording=true`; app-backed HR or explicit HR diagnostic; visible battery; 3-4 Drive/Agent lines; unsilenced `pack:ai.etti.clawhark` MIC session | L2 only if packages install but face, MIC, HR, battery, or Drive evidence is missing |
| Screen-off capture | 60 minutes | Wear the watch normally with the display mostly off; do not open the app except for required checks | Positive chunk rotation; `mic_hardware_active=true`; `mic_silenced_by_system=false`; fresh HR or availability diagnostics; no unexpected backlog growth | Vendor power policy may be parking the recorder or Health Services |
| AOD/face freshness | 2-3 hours | Keep the ClawHark face selected with typical AOD setting for that device | WFF center lines remain current, HR and battery remain visible, Drive-backed content refreshes, `dynamic_face_valid_until_ms` and complication validity do not imply stale forever | Battery savings are invalid for ClawHark if WFF/Drive/complication data stalls |
| Overnight idle | 6-8 hours | Wear it overnight or leave it in a realistic idle state with recorder enabled | Recorder chunks continue, mic session remains observable when checked, health latest does not carry stale accepted HR/HRV, pending chunks recover after network returns | Dual-engine or sleep mode is incompatible if it silently stops MIC, HR, or uploads |
| Daily-driver run | 12-24 hours | Normal day with recorder, Health Services, Drive, and face active | Hourly drain sheet plus final status showing healthy MIC, bounded backlog, fresh HR diagnostics, and no stale Drive/Agent face | Keep the device as battery-lab only or reject if success depends on stopped capture |

For each phase, record a row with timestamp, model/SKU/firmware, Wear OS version, companion app, battery level, `battery_drain_percent_per_hour`, `recording`, `audio_record_active`, `mic_hardware_active`, `mic_silenced_by_system`, `pending_local_chunks`, `health_upload_status`, `heart_rate_presentation_state`, and `dynamic_face_mode`.

Do not optimize microphone battery by duty-cycling capture, dropping silence, delaying chunks, or letting uploads erase queued audio. Battery optimizations are allowed around serialization/upload overhead only; `AudioRecord.READ_BLOCKING` capture must resume immediately and preserved PCM/WAV fallback must exist if encoding fails.

## Evidence Packet For Buying Decisions

Every candidate should leave behind a small evidence packet before the docs call it supported, promoted, or rejected. This keeps buying decisions grounded in ClawHark behavior rather than product-page claims.

| Artifact | Command or source | What it proves |
| --- | --- | --- |
| Install/runtime proof | `adb -s "$SERIAL" shell pm list packages | grep -E 'ai\.etti\.clawhark|clawhark\.face|com\.example\.legacyrecorder'` | Correct packages are installed, stale recorder package is absent, and app/WFF split is present |
| Face screenshot | `adb -s "$SERIAL" exec-out screencap -p > /tmp/clawhark-watchface.png` | Time, app-backed HR, battery, and 3-4 Drive/Agent center lines are visible without opening the app |
| Hardware microphone truth | `adb -s "$SERIAL" shell dumpsys audio | grep -A4 -B2 'pack:ai.etti.clawhark'` | ClawHark has an active unsilenced `MIC` session, not merely a running foreground service |
| Bridge status | `run-as ai.etti.clawhark cat files/status/clawhark_status.json` | Recorder setting, mic health, upload state, battery drain, app/watchface version alignment, and Drive/Agent refresh state |
| Health latest | `run-as ai.etti.clawhark cat files/status/health_latest.json` | Fresh accepted HR, availability diagnostics, raw sensor capability, HRV availability, and daily metric freshness |
| Health JSONL batch | `run-as ai.etti.clawhark ls -l files/health/pending` plus Drive `ClawHark/YYYY-MM-DD/health/*.jsonl` | Local and uploaded evidence events match, including source flags and rejected/unavailable diagnostics |
| Samsung raw sensor probe | `health_latest.json` fields `samsung_raw_sensor_probe_last`, `samsung_raw_sensor_probe_samples`, and `samsung_raw_sensor_probe_value_sensors` | Direct Samsung raw HR counts are visible when available, and Samsung-signature-only raw sensors are recorded as permission blockers rather than silent HRV failures |
| Samsung SDK proof | Samsung tracker capability logs plus accepted ClawHark HRV fields | IBI/raw PPG permission and data are real on the exact Galaxy Watch; consumer Samsung Health labels are not enough |
| Battery run sheet | Hourly `battery_level`, `battery_drain_percent_per_hour`, `recording`, `mic_silenced_by_system`, HR freshness, pending chunks, and upload state | The watch survives the actual continuous microphone + Health Services + WFF + Drive workload |

Promotion rule:

- **L3 primary support** requires install/runtime proof, a live face screenshot, an unsilenced ClawHark MIC session, fresh HR or explicit HR diagnostics, Drive-backed center content, and health upload evidence.
- **L4 live HRV support** additionally requires raw `TYPE_HEART_BEAT`, Samsung IBI/raw PPG, or another auditable developer stream with accepted RMSSD/quality fields and rejected-window diagnostics.
- **L5 daily-driver support** requires a 12-24 hour battery run with no hidden microphone silence, no stuck health/upload backlog, and no stale watchface center content.

When a test fails, keep the device in the lower tier and document the exact blocker. Examples: "L2 only: mic silenced after background ensure", "L3 only: Samsung IBI not integrated", "battery lab only: OPPO dual-engine delayed Drive refresh", or "companion only: Oura RMSSD sync latency not live."

## Purchase Priority

1. Keep Pixel Watch 3 working perfectly. It is the acceptance baseline for every ClawHark behavior.
2. If buying one production daily-driver upgrade, buy/test Pixel Watch 4 45mm first. It is the least risky ClawHark runtime upgrade.
3. If buying one HRV/stress research watch, buy/test Samsung Galaxy Watch Ultra, Watch8/Classic, or Watch5 Pro next. Use Watch5 Pro when the budget goal is IBI/RMSSD only; use Watch8/Classic when current EDA/MF-BIA matters; use Ultra when battery headroom matters most. The key variables are Samsung Health Sensor SDK access, raw-PPG permission viability, and ClawHark battery behavior, not the consumer Samsung Health UI.
4. If buying one battery experiment, test Xiaomi Watch 5 first if a global Wear OS/GMS SKU is available; otherwise test OPPO Watch X3 / OnePlus Watch 4. Treat success as battery data only unless a real developer IBI/raw PPG path is proven; use OnePlus Watch 3 only as an older discounted/owned sample.
5. Use Garmin/Polar/Suunto/COROS/Oura/WHOOP/Fitbit as Agent companion sources only. They are useful for overnight recovery, sports, and longer-term context, not for the live ClawHark watchface/microphone recorder.
6. Do not start Amazfit/Zepp, Huawei, or Apple Watch work unless the project explicitly accepts a separate platform product.
