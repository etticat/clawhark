# ClawHark Watch Selection

Last researched: 2026-05-24 for Samsung SDK deploy-readiness facts; broader device research remains from 2026-05-21.

This document ranks watches for ClawHark, not for generic fitness use. ClawHark needs a Wear OS watch that can run the app, the Watch Face Format face, a long-lived foreground microphone recorder, AndroidX Health Services HR/daily metrics, and ideally raw Android heartbeat events for RMSSD HRV.

For the user-facing support matrix, support labels, and microphone battery buying model, see [Supported Devices](SUPPORTED_DEVICES.md). For the deeper verification procedure, see [Watch Support and Hardware Choice](WATCH_SUPPORT.md).

The 2026-05-24 Samsung SDK recheck and 2026-05-21 broader source recheck are recorded in [Supported Devices: Official Source Evidence Ledger](SUPPORTED_DEVICES.md#official-source-evidence-ledger). Use that ledger as the buyer-facing proof trail before changing this ranking; it separates official specs/API claims from ClawHark support evidence.

The same-day Round 2 and Round 3 source rechecks did not change the ranking. They sharpened the reason for the split recommendation: Pixel Watch 4 45 mm has the cleanest Google runtime and battery prior, Samsung has the only mainstream Wear OS public IBI/raw-PPG SDK path found, and Xiaomi Watch 5 / OPPO Watch X3 / OnePlus Watch 4 only become better ClawHark watches if their dual-chip battery savings preserve an unsilenced mic, fresh WFF face, Health Services HR/movement, Drive updates, and bounded local backlog under a 12-24 hour run.

## Recommendation

If buying today for ClawHark development and daily use, buy this order:

1. **Google Pixel Watch 4 45 mm** - best current Pixel target if replacing hardware. It keeps the Google-first Wear OS stack, has a larger battery than Pixel Watch 3, runs Wear OS 6, has a microphone, and Google rates it for up to 40 hours with AOD and 72 hours in Battery Saver. It is the best next primary target after Pixel Watch 3.
2. **Google Pixel Watch 3 45 mm** - current main ClawHark target. It is still a strong, known-compatible Pixel target with Wear OS 5, Health Services, microphone, multi-path optical HR, cEDA, skin temperature, and 45 mm battery headroom. Keep it as the primary validation device until Pixel Watch 4 is in hand.
3. **Samsung Galaxy Watch Ultra / Ultra 2025** - best Wear OS live-HRV/stress research target. It has the strongest Samsung battery headroom, and Samsung Health Sensor SDK publicly documents continuous IBI plus raw PPG paths on Galaxy Watch4+ devices. Use it to answer the RMSSD/stress question after L3 app/WFF/mic proof, not as the first correctness target.
4. **Samsung Galaxy Watch8 44 mm or Watch8 Classic** - good Wear OS HRV lab devices with Samsung BioActive sensors, current software, the same SDK IBI path, and the current EDA/MF-BIA research lane, but less attractive than Ultra for always-on recording plus SDK streams because of smaller battery.
5. **Samsung Galaxy Watch5 Pro** - best affordable Samsung choice if the goal is `HEART_RATE_CONTINUOUS` IBI/RMSSD rather than Watch8-only EDA/MF-BIA. It is older hardware, so firmware and used-battery health matter, but the 590 mAh class makes it a serious budget lab target.
6. **Xiaomi Watch 5** - strongest official Wear OS battery-prior experiment found in this pass, with Wear OS by Google, 930 mAh nominal battery, 6 days Smart Mode, 4 days AOD Smart Mode, 18 days Power Saver, microphone support, and Snapdragon W5 Gen 1 plus BES2800BP dual-chip architecture. Treat it as a battery experiment because dual-chip switching may change background service and WFF refresh behavior.
7. **OPPO Watch X3 / OnePlus Watch 4** - second current mainstream Wear OS battery experiment, with Wear OS 6, 646 mAh OPPO Watch X3 specs, 5 days Smart Mode / 3 days heavy use / 16 days power saver, and dual-engine Snapdragon W5 plus BES2800-class architecture. Treat it as a battery experiment for the same reason.
8. **OnePlus Watch 3 46 mm** - older battery experiment if already owned or discounted. It still has strong 5-day Smart Mode / 3-day heavy-use claims and Wear OS 5, but it is no longer the first new battery buy.
9. **Mobvoi TicWatch Pro 5 Enduro / Atlas** - strong battery hardware, but not a primary ClawHark buy because software/update confidence and ecosystem support are weaker.
10. **Garmin / Polar / Suunto / COROS / Amazfit / Huawei / Apple Watch / Fitbit-only devices** - excellent consumer HRV, sports metrics, or battery can be irrelevant for ClawHark because they cannot run the current Wear OS app, WFF face, Android foreground recorder, and Health Services bridge. Consider only for delayed Agent context or a future separate platform integration.

## 2026 Buyer Verdict

For ClawHark, the right device depends on the engineering question the buyer is trying to answer. Do not buy one watch hoping it will solve production compatibility, live HRV, and continuous-mic battery at the same time.

| Question | Best buy or action | Why this is the right purchase | What to verify before trusting it |
| --- | --- | --- | --- |
| I need the product to work today | Keep using Pixel Watch 3 45 mm | It is the repo acceptance target and the only current device that must stay correct for app install, WFF face, mic, HR, Drive, and Agent center content | After every install: unsilenced MIC, fresh app-backed HR, visible battery, 3-4 Drive lines, health batches, no stale duplicate package |
| I want a safer daily-driver upgrade | Pixel Watch 4 45 mm | It is the closest Google/Wear OS continuation with the best Pixel battery headroom found in official specs | It still needs full L1-L3 ClawHark proof and raw-heartbeat capability logging; do not assume it fixes HRV |
| I want real live HRV/stress research | Samsung Galaxy Watch Ultra first; Watch8 44 mm or Classic if current EDA/MF-BIA matters; Watch5 Pro if price matters and IBI/RMSSD is enough | Samsung Health Sensor SDK is the only mainstream Wear OS vendor path found with public IBI/raw PPG docs, and ClawHark now has an optional bridge for Samsung HR/IBI plus Watch8 EDA | App/WFF/mic first, then Samsung permission state, `HEART_RATE_CONTINUOUS` IBI, optional `PPG_CONTINUOUS`, accepted RMSSD, Watch8 `eda_*` where available, and battery drain |
| I want to know how long the microphone can run | Xiaomi Watch 5 first; OPPO Watch X3 / OnePlus Watch 4 next | Xiaomi has the strongest official battery prior found: 930 mAh, 6-day smart, 4-day AOD smart, and 18-day saver; OPPO/OnePlus remain strong 646 mAh-class Wear OS 6 battery experiments | The dual-chip path must not silence the mic, starve WFF refresh, delay Drive, or degrade Health Services cadence |
| I already own OnePlus Watch 3 or TicWatch Atlas | Test it only if convenient | They can answer compatibility or battery questions cheaply, but they are not the first new buy | Same L1-L3 evidence as Pixel, plus measured drain; no promotion for consumer HRV/stress labels |
| I already wear Garmin, Polar, Suunto, COROS, Oura, WHOOP, Fitbit, Amazfit, Huawei, or Apple Watch | Keep it as companion context or separate-platform research | These can provide recovery, HRV, stress, or sports context for Agent, but they cannot run the current Wear OS recorder/watchface | Source timestamps, sync latency, provenance, metric semantics, and a rule that companion data cannot interrupt the live face until proven current |

Regional caveat: Xiaomi Watch 5, OPPO Watch X3, and OnePlus Watch 4 availability, feature names, ECG certification, and Wear OS/GMS packaging vary by market. Treat the exact SKU, region firmware, and companion app as part of the test. A non-US or China-only model that lacks the expected global Wear OS/GMS behavior is not equivalent hardware for ClawHark.

OnePlus Watch 4 caveat: the global official page is useful source evidence for the dual-engine 5-day/16-day class, but it is not a support guarantee. Before buying, document the actual retail channel, region, software build, OHealth version, return window, and whether that unit has Google Play/Wear OS behavior equivalent to the page.

Permission caveat: Samsung's consumer health surface is not enough. `HEART_RATE_CONTINUOUS` IBI is the practical first HRV target and is the reason Watch5 Pro is viable. Raw `PPG_CONTINUOUS`, EDA, ECG, and MF-BIA depend on Samsung-specific tracker support and permissions; Watch8 is the better buy than Watch5 Pro when EDA/MF-BIA research matters. Buy Samsung as an SDK validation project, not as a guaranteed drop-in replacement.

Setup caveat: if Samsung Health Platform is not installed or is too old, the watch can fail before tracker discovery. ClawHark records that as `samsung_health_connection_error_code`, `samsung_health_connection_error_name`, and `samsung_health_connection_resolution_available` using Samsung `HealthTrackerException` diagnostics, so a Watch5 Pro / Watch8 return-window audit should include those fields.

Samsung pairing caveat: record the paired phone as part of the purchase decision. Samsung's own compatibility guidance allows non-Samsung Android pairing for many Galaxy watches but limits some Samsung-created health features, and Samsung Health Monitor ECG/IHRN/sleep apnea features are Samsung-phone-only. For a first serious ClawHark SDK audit, prefer a Samsung phone or treat a Pixel/non-Samsung pairing as part of the experiment instead of assuming identical SDK behavior.

For the exact artifact packet that promotes or rejects each lane, use the [device test run cards](WATCH_SUPPORT.md#device-test-run-cards). The cards keep purchase advice tied to the one technical question each watch can answer: Pixel for production runtime, Samsung for live IBI/HRV, Xiaomi/OPPO/OnePlus for continuous microphone battery, and companion devices for delayed recovery context.

## One-Purchase Hypothesis

Before buying hardware, write the single sentence the purchase is meant to prove. If the sentence mixes production runtime, HRV research, and microphone endurance, split it into separate tests or the result will be impossible to interpret.

| Hypothesis | Buy/test first | Success looks like | Stop condition |
| --- | --- | --- | --- |
| "The current product can be trusted on my wrist." | Pixel Watch 3 45 mm | L3 stays green after install/reboot: unsilenced mic, app-backed HR, visible battery, Drive-backed center lines, health JSONL | Any missing main-surface signal: HR `0`, no battery, local placeholder copy, stale Drive lines, or no ClawHark MIC session |
| "A Google upgrade improves daily use without changing the app strategy." | Pixel Watch 4 45 mm | Same L3 packet as Pixel Watch 3 plus equal or better 12-24h measured ClawHark drain | It fails any Pixel Watch 3 acceptance gate or only improves drain by stopping work |
| "We can get real live RMSSD/stress evidence." | Samsung Galaxy Watch Ultra; Watch8/Classic if EDA/MF-BIA or size matters; Watch5 Pro if affordability matters | L3 first, then Samsung SDK IBI/raw PPG permission, accepted RMSSD/SDNN/pNN50, optional Watch8 EDA, and rejection diagnostics under mic load | Only consumer Samsung Health stress/ECG/Energy Score is visible, or SDK streams break battery/mic/quality |
| "A larger battery can carry continuous audio longer." | Xiaomi Watch 5, then OPPO Watch X3 / OnePlus Watch 4 | L3 plus L5 battery run with continuous unsilenced mic, fresh HR/health, current Drive face, and bounded backlog | Battery is good because dual-engine behavior parks Wear OS, stales WFF, silences MIC, or starves Health Services |
| "Agent needs better recovery context." | Garmin, Polar, Suunto, COROS, Oura, WHOOP, Fitbit/Health Connect | Source timestamp, import timestamp, metric semantics, latency cap, and no live-face interruption from stale companion data | Data arrives without provenance or is treated as current wrist state |

This rule is why Pixel Watch 3 can remain the supported baseline while Samsung is the best HRV buy and Xiaomi/OPPO/OnePlus are the best battery experiments. They answer different questions.

## Buyer Risk Heatmap

This is the shortest support-and-buying answer. It weights the things that matter for ClawHark users: can the watch run the app and WFF face, can it keep the hardware microphone genuinely active, can it expose live HR and movement through Health Services, can it provide auditable HRV/stress inputs, and can it survive the continuous microphone workload.

| Device or source | User-facing support label | Microphone/battery prior | HRV/stress API reality | Best user action |
| --- | --- | --- | --- | --- |
| Pixel Watch 3 45 mm | **Primary supported baseline** after each install passes L3 | Moderate but known: 420 mAh class, Pixel foreground mic path already drives current fixes, still requires visible mic indicator and `dumpsys audio` proof after install/reboot | HR and movement are the baseline; Pixel/Fitbit HRV/body-response/cEDA labels do not promote it to live HRV unless ClawHark logs raw beat events | Keep it perfect first; buy another watch only to answer a specific question |
| Pixel Watch 3 41 mm | Supported baseline, battery-limited | Same software path, weaker 307 mAh battery margin | Same HRV limitation as 45 mm | Use only when small size matters or for UI checks |
| Pixel Watch 4 45 mm | Best Google daily-driver candidate | Best Google prior: 455 mAh and better official AOD/Battery Saver class, still subject to Android microphone rules | No public proof of third-party raw beat/IBI; treat as HR-first until ClawHark proves otherwise | First new production-style upgrade to test |
| Pixel Watch 4 41 mm | Google candidate, battery-limited | Better than Pixel Watch 3 41 mm on paper but still smaller 325 mAh class | Same unknown raw beat/IBI status | Buy only for size-driven validation |
| Samsung Galaxy Watch Ultra | Best HRV/stress research candidate | Strong Samsung battery prior: 590 mAh class, but mic plus Samsung SDK streams must be measured together | Best public Wear OS path: Samsung Health Sensor SDK IBI and raw PPG, with permission and package-signing caveats | Buy when the question is "can ClawHark do real live HRV/stress?" |
| Samsung Watch8 44 mm / Classic | Mainstream Samsung HRV lab | Good but smaller than Ultra: 435/445 mAh class and 30h AOD marketing | Same Samsung SDK IBI/raw PPG path; Watch8 generation matters for EDA/MF-BIA docs | Buy if Ultra is too large or daily wearability beats battery margin |
| Samsung Watch5 Pro | Affordable Samsung HRV lab | Strong older Samsung prior: 590 mAh class, but used-battery health and firmware state matter | Same implemented Samsung SDK IBI/RMSSD path; no Watch8 EDA/MF-BIA expectation | Buy if choosing between Watch5 Pro and Watch8 and the real goal is cheaper IBI/RMSSD |
| Xiaomi Watch 5 | Battery experiment only | Strongest official Wear OS battery prior found: 930 mAh, 6-day smart / 4-day AOD smart / 18-day saver, dual-chip risk | No public Xiaomi live IBI/raw PPG/stress developer API found; consumer Mi Fitness stress is context only | Buy only to measure continuous-mic endurance if the global Wear OS/GMS SKU is available |
| OPPO Watch X3 / OnePlus Watch 4 | Battery experiment only | Strong Wear OS battery prior: 646 mAh OPPO class, 5-day smart / 3-day heavy-use marketing, dual-engine risk | No public OPPO/OnePlus live IBI/raw PPG/stress developer API found; consumer OHealth/mind-body is context only | Buy only to measure continuous-mic endurance and dual-engine behavior |
| OnePlus Watch 3 46 mm | Older battery experiment | Strong older battery prior: 631 mAh / 5-day smart-mode class, still dual-engine risk | No public OnePlus live IBI/raw PPG developer API found | Test if already owned or deeply discounted; do not buy first now |
| TicWatch Atlas / Pro 5 Enduro | Secondary endurance sample | Large battery and dual-display marketing are useful priors; software/update confidence is weaker | No strong public live IBI/raw PPG path found | Borrow for regression or endurance smoke after higher-priority devices |
| Xiaomi Watch 2 Pro / Fossil / legacy Wear OS | Compatibility sample only | Older batteries and OS/update state make battery results hard to trust | No strong public HRV developer path found | Use only if already available |
| Garmin | Companion recovery/research source | Excellent device battery, irrelevant to current Wear OS mic recorder | Garmin SDK can expose rich HR/stress/beat-to-beat data, but through a separate approved integration | Use for future Agent context, not as the ClawHark watch |
| Polar / Suunto / COROS | Companion sports/recovery source | Excellent sports-watch battery is irrelevant to current Wear OS mic recorder | Polar and Suunto have post-sync API/export paths for HR/training/247 data; COROS has consumer HRV/stress features but no current ClawHark runtime | Use only as source-tagged Agent context after latency/provenance proof |
| Amazfit / Zepp / Huawei | Separate ecosystem | Long battery does not help this Android/Wear OS recorder | Zepp OS and Huawei Health Kit are separate app/platform paths, not WFF + AndroidX Health Services | Do not buy for this repo's primary watch |
| Oura Ring 4 | Companion overnight recovery source | Multi-day ring battery, no microphone/watchface | Strong sleep/recovery context after sync, not live watchface evidence | Use for Agent summaries with latency/provenance gates |
| WHOOP 5.0/MG | Companion recovery source | 14-day official band estimate, no Wear OS mic/watchface | Recovery API includes RMSSD/RHR after sync, not live control-loop evidence | Use for recovery context only |
| Apple Watch Ultra 3 | Out of scope for this repo | Strong Apple hardware, wrong platform | HealthKit HRV is SDNN and watchOS requires a separate product | Do not buy for this Android/Wear OS codebase |

Red flags that override every marketing claim:

- No ClawHark WFF face screenshot with time, app-backed HR, visible battery, and 3-4 Drive-sourced center lines.
- No unsilenced `pack:ai.etti.clawhark` MIC session while recorder is enabled.
- HR stuck at `0 bpm`, missing `heart_rate_source`, or missing freshness/availability diagnostics.
- Consumer HRV/stress/readiness labels without raw beat, IBI, raw PPG, timestamp, quality, and permission evidence.
- Low battery drain that coincides with a silenced microphone, stalled WFF refresh, stale Health Services data, or Drive backlog.

## Exact Purchase Defaults

Use these defaults when someone asks "which watch should I buy?" without a narrower constraint. The answer is intentionally split by ClawHark job because one watch should not be expected to solve app correctness, live HRV research, and continuous microphone endurance at the same time.

| Default question | Buy or keep | Do not buy first | Support target before trusting it | Why |
| --- | --- | --- | --- | --- |
| I want ClawHark to work now | Keep Pixel Watch 3 45 mm | Any replacement that has not passed L3 | L3 on Pixel Watch 3 after each install | This is the required acceptance watch for the app, WFF face, app-backed HR, recorder, Drive/Agent center, and health JSONL |
| I need a cleaner Google daily-driver upgrade | Pixel Watch 4 45 mm | Pixel Watch 4 41 mm unless size matters more than battery | L3 first, then 12-24h measured battery | It keeps the closest Pixel/Wear OS/Health Services path and has the best official Google battery class |
| I want to research live RMSSD/stress | Samsung Galaxy Watch Ultra; Watch8 Classic or 44 mm if EDA/MF-BIA matters; Watch5 Pro if budget matters | Pixel/OnePlus/TicWatch as the first HRV buy | L3 recorder/face first, then L4 Samsung IBI/raw PPG and optional Watch8 EDA | Samsung is the only mainstream Wear OS vendor found with public continuous IBI/raw PPG docs |
| I want to measure maximum always-on mic battery | Xiaomi Watch 5 first; OPPO Watch X3 / OnePlus Watch 4 next | OnePlus Watch 3 unless already owned or heavily discounted | L3 plus L5 battery run with no mic silence | Xiaomi's 930 mAh Wear OS class is the strongest official battery prior found; OPPO/OnePlus remain strong battery experiments; none are HRV API answers yet |
| I want a cheap extra Wear OS sample | Borrow/buy used Samsung Watch4+ for SDK proof, or used TicWatch/Xiaomi Watch 2 Pro only for compatibility | New legacy Wear OS hardware | L1-L3 smoke only unless it beats current devices | Older devices answer narrow regression questions; they should not displace Pixel/Samsung/Xiaomi/OPPO priorities |
| I already wear Garmin, Polar, Suunto, COROS, Oura, WHOOP, Fitbit, Amazfit, Huawei, or Apple Watch | Keep it as companion context or separate-platform research | Treating it as the ClawHark recorder | Companion import with source timestamp and latency, or a separate product plan | These can help Agent understand recovery, but they cannot run the current Wear OS recorder/watchface |

Deal-breaker rule: reject a primary ClawHark watch if it cannot show a real unsilenced ClawHark microphone session, fresh app-backed HR, visible battery, Drive-sourced 3-4 line center content, and health/latest artifacts on the watchface without opening a separate app. A good consumer health product that fails one of those checks is still only a companion or lab device.

## Shopping Cart Scenarios

Use these scenarios when the buyer is about to spend money. The correct answer is the cheapest watch that answers the current engineering question without pretending to answer the others.

| Scenario | Buy or keep | Why this is the right move | What to avoid |
| --- | --- | --- | --- |
| One watch, product must work today | Keep Pixel Watch 3 45 mm green | It is the required acceptance target and every release must pass L3 there | Buying a battery or HRV experiment before fixing Pixel face/HR/mic regressions |
| One watch, replacing daily hardware | Pixel Watch 4 45 mm | It is the lowest-risk continuation of the Pixel path with better official battery headroom | Buying Samsung/Xiaomi/OPPO because their health or battery marketing is stronger without first accepting higher runtime risk |
| One watch, specifically for live stress research | Samsung Galaxy Watch Ultra if size is acceptable; Watch8 Classic/44 mm if current EDA/MF-BIA matters; Watch5 Pro if affordability matters most | Samsung is the only mainstream Wear OS lane here with public IBI/raw PPG docs, and Watch5 Pro can answer the IBI/RMSSD question cheaply | Treating Samsung Health stress, Energy Score, ECG, or vascular load as ClawHark data before SDK artifacts exist |
| One watch, specifically for microphone endurance | Xiaomi Watch 5 first; OPPO Watch X3 / OnePlus Watch 4 next | These are the strongest official Wear OS battery priors for a foreground-mic experiment | Counting power-saver battery as a win if Wear OS, WFF, Drive, Health Services, or MIC stopped |
| One cheap extra device | Borrow Samsung Watch4+ for SDK proof, or use a discounted TicWatch/legacy Wear OS only for regression | It can answer narrow vendor-quirk questions cheaply | Letting old-device results move the primary support target |
| Already wearing Garmin/Polar/Suunto/COROS/Oura/WHOOP/Fitbit/Amazfit/Huawei | Keep as Agent companion context | Recovery, HRV, stress, and sports context can be useful when timestamped and latency-capped | Letting delayed recovery data interrupt the live watchface as current stress |
| Wants Apple Watch | Treat as a separate product idea | watchOS, HealthKit, face model, recorder, and upload path all differ | Buying Apple hardware for this Android/Wear OS repo |

The first 48 hours after purchase should be treated as an acceptance test: install, face selection, unsilenced mic, fresh HR, Drive-backed center lines, health JSONL, screen-off behavior, overnight behavior, reboot/package-replace recovery, and measured drain. If any of those fail, keep the watch in the lower support lane even if the vendor health app looks excellent.

Return-window rule: decide before the return deadline whether the watch answered the one question it was bought for. A Pixel replacement needs L3. A Samsung HRV buy needs L3 plus L4 IBI/raw-PPG evidence. A Xiaomi/OPPO/OnePlus battery buy needs L3 plus an L5 drain run with mic, face, HR, Drive, and uploads still healthy. Garmin/Polar/Suunto/COROS/Oura/WHOOP/Fitbit/Amazfit/Huawei purchases need companion provenance and latency, not recorder evidence. If that packet is missing, return the watch or document it as a lab-only device instead of quietly upgrading the recommendation.

## Support Scores For Buying

Scores are planning priors, not proof. A watch only becomes supported after the verification protocol later in this file produces ClawHark artifacts. The scale is 0-5, where 5 means "best known fit for this axis" and 0 means "not usable for that axis in the current product."

| Device family | Runtime/WFF | Continuous mic confidence | Health Services HR/daily metrics | Live HRV developer path | Battery headroom | Overall use |
| --- | ---: | ---: | ---: | ---: | ---: | --- |
| Pixel Watch 3 45 mm | 5 | 4 | 5 | 1 | 3 | Required acceptance baseline |
| Pixel Watch 4 45 mm | 5 | 4 | 5 | 1 | 4 | Safest Google daily-driver upgrade |
| Samsung Galaxy Watch Ultra | 4 | 3 | 4 | 5 | 4 | HRV/stress research first choice |
| Samsung Watch8 44 mm / Classic | 4 | 3 | 4 | 5 | 3 | Mainstream Samsung HRV lab |
| Samsung Watch5 Pro | 4 | 3 | 4 | 4 | 4 | Affordable Samsung IBI/RMSSD lab |
| Xiaomi Watch 5 | 4 | 2 | 3 | 1 | 5 | Highest battery-prior experiment only |
| OPPO Watch X3 / OnePlus Watch 4 | 4 | 2 | 3 | 1 | 5 | Battery experiment only |
| OnePlus Watch 3 46 mm | 4 | 2 | 3 | 1 | 4 | Older battery experiment |
| TicWatch Atlas / Pro 5 Enduro | 3 | 2 | 3 | 1 | 4 | Low-priority endurance sample |
| Xiaomi Watch 2 Pro / older Wear OS | 3 | 2 | 3 | 1 | 2 | Compatibility regression sample |
| Garmin | 0 | 0 | 0 | 4 | 5 | Companion recovery/source data only |
| Polar / Suunto / COROS | 0 | 0 | 0 | 2 | 5 | Companion sports/recovery data only |
| Amazfit / Zepp / Huawei | 0 | 0 | 0 | 1 | 5 | Separate ecosystem or companion-only research |
| Oura Ring 4 | 0 | 0 | 0 | 2 | 5 | Companion overnight recovery only |
| WHOOP 5.0/MG | 0 | 0 | 0 | 2 | 5 | Companion recovery only |
| Apple Watch Ultra 3 | 0 | 0 | 0 | 2 | 4 | Separate future product, not this repo |

Interpretation:

- **Runtime/WFF** measures whether the current APKs, Watch Face Format face, complications, Drive sync, and local files are plausible without a rewrite.
- **Continuous mic confidence** weights Android microphone restrictions plus vendor power-management risk. A high score still requires `dumpsys audio` with an unsilenced ClawHark `MIC` session.
- **Live HRV developer path** ignores consumer readiness/stress labels. It requires Android raw heartbeat events, Samsung IBI/raw PPG, or another auditable developer stream.
- **Battery headroom** is based on official hardware/marketing claims only. ClawHark's own `battery_drain_percent_per_hour` can override it immediately.

## Source-Backed Device Dossiers

Checked 2026-05-21. This is the buying table to read before spending money. It separates official facts, developer-accessible data, and the exact ClawHark proof that would change the recommendation.

| Device or family | Official facts that matter | Developer data reality | Continuous mic and battery risk | What would promote it | Buyer verdict |
| --- | --- | --- | --- | --- | --- |
| Pixel Watch 3 45 mm | Google specs list Wear OS 5, integrated mic/speaker, 420 mAh battery, up to 24h AOD / 36h Battery Saver, multi-path optical HR, ECG-compatible electrical sensors, cEDA, skin temperature, SpO2, and motion sensors | Health Services HR/daily metrics are the supported baseline; current ClawHark behavior treats HRV as unavailable unless Android `TYPE_HEART_BEAT` emits beat events | Known product target, but 420 mAh is only moderate for continuous microphone plus WFF plus Drive | Keep L3 green after every install: face screenshot, fresh app-backed HR, visible battery, Drive 3-4 line center, unsilenced MIC, health JSONL | Keep as acceptance baseline |
| Pixel Watch 4 45 mm | Google specs list Wear OS 6, integrated mic/speaker, 455 mAh battery, up to 40h AOD / 72h Battery Saver, Snapdragon W5 Gen 2, Cortex-M55, and Pixel/Fitbit sensor family | Expected Health Services path; no public proof of third-party raw beat/IBI access | Best Google battery prior, but still subject to Android foreground microphone restrictions and package-replacement re-arm behavior | Full Pixel Watch 3 L3 proof, raw-heartbeat capability log, and a 12-24h drain run that beats Pixel Watch 3 | First new Google daily-driver buy |
| Samsung Galaxy Watch Ultra / Ultra 2025 | Samsung pages list Wear OS powered by Samsung, 590 mAh battery, BioActive sensors, and up to 100h Power Saving / 48h Exercise Power Saving marketing | Samsung Health Sensor SDK is the strongest public Wear OS route: `HEART_RATE_CONTINUOUS` with IBI and `PPG_CONTINUOUS` raw green/IR/red; raw/advanced trackers are permission-gated | Strong battery prior, but Samsung power policy, SDK load, and mic behavior must be measured together | L3 recorder/face first, then Samsung tracker availability, permission state, IBI/raw PPG samples, accepted RMSSD/SDNN/pNN50, and drain under mic load | Best HRV/stress research purchase |
| Samsung Watch8 44 mm / Classic | Samsung specs list current Wear OS powered by Samsung hardware, 435 mAh Watch8 44 mm, 445 mAh Classic, and Watch8-series relevance for EDA/MF-BIA SDK docs | Same Samsung SDK IBI/raw PPG path as Ultra, with EDA/MF-BIA model gating | Less battery headroom than Ultra; still a serious SDK lab | L3 plus Samsung SDK proof under continuous microphone load | Buy if Ultra is too large |
| Samsung Watch5 Pro | Samsung launch specs list Wear OS powered by Samsung, BioActive optical/electrical/BIA sensors, and 590 mAh battery | Same Galaxy Watch4+ Samsung SDK IBI/RMSSD target as Watch8 for `HEART_RATE_CONTINUOUS`; no Watch8 EDA/MF-BIA expectation | Strong battery prior for the price, but used/refurb cell health and update state must be measured | L3 plus `samsung_health_sensor_ibi` accepted RMSSD/SDNN/pNN50 and drain under mic load | Best affordable Samsung buy when IBI/RMSSD is the goal |
| Xiaomi Watch 5 | Xiaomi global pages list Wear OS by Google, Snapdragon W5 Gen 1 plus BES2800BP, 930 mAh nominal battery, 6-day smart mode, 4-day AOD smart mode, 18-day saver mode, microphone/speaker support, PPG/EMG sensors, 2 GB RAM / 32 GB storage, and dual-band GNSS | No public Xiaomi raw PPG, IBI, or live stress developer API found; consumer all-day stress/health assessment labels do not promote it | Best official battery prior found, but dual-chip switching can starve foreground service, WFF refresh, Health Services, or Drive | L3 under normal, AOD, screen-off, overnight, and power-mode transitions, then L5 measured drain with no mic silence or stale face | Best raw battery-prior experiment if the global Wear OS/GMS SKU is available |
| OPPO Watch X3 / OnePlus Watch 4 | OPPO specs list Wear OS 6 class, Snapdragon W5 plus BES2800BP dual-engine design, 646 mAh, 5-day smart mode, 3-day heavy use, and 16-day power saver; OnePlus official material lists Snapdragon W5 plus BES2800 dual-engine design and 5-day smart / 16-day saver claims | No public OPPO/OnePlus/OHealth raw PPG, IBI, or live stress developer API found; consumer mind/body or wellness labels do not promote it | Best advertised Wear OS battery class, but dual-engine RTOS/Wear OS behavior can starve foreground service, WFF refresh, Health Services, or Drive | L3 under normal, AOD, screen-off, overnight, and power-mode transitions, then L5 measured drain with no mic silence or stale face | Battery experiment only |
| OnePlus Watch 3 46 mm | OnePlus lists Wear OS 5, 631 mAh, Snapdragon W5 plus BES efficiency chipset, 5-day smart mode, 3-day heavy use, and 16-day power saver | No public raw PPG/IBI developer API found | Same dual-engine risk, older platform than Watch 4/X3 | L3/L5 proof if already owned; do not buy new before Watch 4/X3 | Older owned/discounted battery sample |
| TicWatch Atlas / Pro 5 Enduro | Mobvoi documents Wear OS runtime, integrated mic, Snapdragon W5+ class, large batteries, dual display, and long smart/essential-mode claims | No strong public live IBI/raw PPG SDK found | Battery hardware is interesting, software/update confidence is weaker | Borrowed L1-L3 smoke and drain only after Pixel/Samsung/Xiaomi/OPPO questions | Low-priority endurance sample |
| Xiaomi Watch 2 Pro / Fossil / legacy Wear OS | Wear OS runtime may exist, but OS/update/battery age varies heavily | No strong public HRV developer path found | Useful for regression only; old batteries and OS versions can create misleading failures | L1-L3 compatibility evidence if already available | Do not buy first |
| Garmin | Garmin Health SDK documents real-time HR, stress, enhanced beat-to-beat intervals, and battery streams for approved integrations | Strong developer health story, but not the current Wear OS app/WFF runtime | Excellent device battery does not help the ClawHark microphone recorder | Separate Agent/Garmin integration with provenance and latency | Companion source only |
| Polar / Suunto / COROS | Polar AccessLink documents continuous HR and training-session HR/RR data after sync; Suunto API exposes workout FIT data and 24/7 steps/energy/continuous-HR/sleep/recovery; COROS documents HRV Index and Wellness Check HRV/stress on supported watches | Useful sports/recovery context where APIs or exports are available, but not the current Wear OS app/WFF runtime | Excellent sports-watch battery does not help the ClawHark microphone recorder | Companion import with source timestamp, import timestamp, metric semantics, and latency cap | Companion source only |
| Amazfit / Zepp / Huawei | Zepp OS developer docs cover Amazfit watch faces and mini programs; Huawei Health Kit is an HMS/HarmonyOS health ecosystem | Separate app/platform paths, not Android Wear OS + WFF + Health Services | Long battery is irrelevant until a separate product exists | Separate Zepp/Huawei product or delayed companion import with provenance | Do not buy for this repo's primary watch |
| Oura Ring 4 | Oura documents 5-8 day battery under Oura assumptions | Strong overnight recovery/RMSSD context through cloud/API paths, not live watchface data | No microphone, no watchface, no Wear OS app runtime | Source-tagged Agent import with sample time and measured sync delay | Companion recovery only |
| WHOOP 5.0/MG | WHOOP support lists a 14-day estimated battery for WHOOP 5.0/MG, and the API recovery path includes RMSSD and RHR | Useful post-hoc RMSSD recovery API, not live Wear OS control-loop evidence | No ClawHark runtime or microphone path | Recovery import with freshness limits and no live-face interruption | Companion recovery only |
| Fitbit / Health Connect | Health Connect has an RMSSD record type with timestamp, metadata, and a 1-200 ms valid value range | Record-store context after vendor sync, not Health Services live HRV | No separate recorder/watchface runtime for Fitbit-only hardware | Latency/provenance/source-package proof before Agent treats data as current | Companion/post-hoc only |
| Apple Watch Ultra 3 | Apple lists strong hardware, three-mic array, watchOS, and up to 42h normal / 72h Low Power Mode | HealthKit HRV is SDNN, not the current ClawHark RMSSD pipeline; wrong runtime | Excellent hardware, but requires a separate watchOS/iOS product | New product decision, not a Wear OS support promotion | Out of scope for this repo |

Promotion rule: device marketing can raise a testing priority, but only ClawHark artifacts can raise support level. A watch with no unsilenced `pack:ai.etti.clawhark` MIC session, no fresh app-backed HR, no visible battery, no Drive-backed 3-4 line face, or no local/Drive health JSONL remains unsupported as a primary ClawHark device.

## Supported-Device Deep Dive Register

Use this register when a user wants the full buying answer instead of the short ranking. The "support answer" is deliberately strict: it describes what ClawHark can prove or plausibly prove, not what the vendor's own health app can show.

| Device or source | Support answer | HRV/stress reality | Microphone and battery reality | Best next proof | Buy verdict |
| --- | --- | --- | --- | --- | --- |
| Pixel Watch 3 45 mm | Primary supported baseline after each install proves L3 | Treat as HR-only unless `Sensor.TYPE_HEART_BEAT` emits real beat events; Fitbit/Google body response and HRV labels are companion context only | Google specs show integrated mic and 420 mAh / 24h AOD class; ClawHark must still show unsilenced MIC and measured drain | Face screenshot, `dumpsys audio`, `clawhark_status.json`, `health_latest.json`, Drive health JSONL | Keep and optimize first |
| Pixel Watch 3 41 mm | Same runtime support, lower battery margin | Same HRV limitation as 45 mm | 307 mAh class makes continuous mic less forgiving | Same L3 proof plus separate drain run | Use only when size matters |
| Pixel Watch 4 45 mm | Best Google upgrade candidate, not yet a proven replacement | No public proof of third-party raw beat access; do not buy for guaranteed RMSSD | Official 455 mAh, 40h AOD / 72h saver, Wear OS 6, integrated mic; strong prior for runtime and battery | Full Pixel Watch 3 L3 proof, then raw beat capability log and 12-24h drain | First daily-driver upgrade buy |
| Pixel Watch 4 41 mm | Google upgrade candidate with smaller battery | Same unknown raw beat status | Official 325 mAh, 30h AOD / 48h saver; weaker for always-recording | L3 proof and drain; compare directly with 45 mm | Secondary, size-driven buy |
| Samsung Galaxy Watch Ultra / Ultra 2025 | HRV lab candidate after L3 recorder/face proof | Best public Wear OS path: Samsung SDK `HEART_RATE_CONTINUOUS` IBI and raw `PPG_CONTINUOUS`; consumer Energy Score/stress is not enough | 590 mAh class and 100h saver marketing are useful priors, but Samsung power policy and SDK load must be measured | L3 first, then Samsung permission state, IBI samples, accepted RMSSD/SDNN/pNN50, no mic silence | Best live-HRV research buy |
| Samsung Watch8 44 mm / Classic | Mainstream Samsung HRV lab | Same Samsung SDK IBI/raw PPG route; Watch8 generation matters for EDA/MF-BIA docs | 435/445 mAh class and 30h AOD marketing; less battery margin than Ultra | L3 plus SDK proof under mic load | Buy if Ultra is too large |
| Samsung Watch5 Pro | Affordable Samsung IBI/RMSSD lab | Same implemented Samsung SDK `HEART_RATE_CONTINUOUS` IBI route; no Watch8 EDA/MF-BIA expectation | 590 mAh official class is strong for a used price, but cell health and firmware matter | L3 plus `samsung_health_sensor_ibi` accepted HRV and drain under mic load | Buy if choosing Watch5 Pro vs Watch8 for cheaper IBI-only validation |
| Samsung Watch4-7 family | Borrowed Samsung SDK proof hardware | SDK compatibility can answer IBI/raw PPG questions cheaply, but age and battery vary | Useful for API discovery, not first new hardware | Tracker availability, permission grant, accepted RMSSD | Borrow or buy used only |
| Xiaomi Watch 5 | Battery experiment, not HRV support | No public Xiaomi developer IBI/raw PPG/stress API found | Official Wear OS by Google global class, 930 mAh, 6-day smart / 4-day AOD / 18-day saver, Snapdragon W5 Gen 1 + BES2800BP dual-chip; hybrid behavior may break background cadence | L3 under normal, AOD, low-power transition, and overnight drain; verify no WFF/Drive/Health stall | Best raw battery-prior purchase if global SKU is available |
| OPPO Watch X3 | Battery experiment, not HRV support | No public OPPO/OHealth developer IBI/raw PPG/stress API found | Official Wear OS 6, 646 mAh, 5-day smart / 3-day heavy / 16-day saver, Snapdragon W5 + BES2800BP dual-engine; hybrid behavior may break background cadence | L3 under normal, AOD, low-power transition, and overnight drain; verify no WFF/Drive/Health stall | Best battery-lab purchase |
| OnePlus Watch 4 | Same-class battery experiment | No public OnePlus developer IBI/raw PPG/stress API found | Official page says Snapdragon W5 + BES2800, 5-day smart / 16-day saver, Wear OS/OHealth constraints vary by market | Exact SKU/region check plus same L3/L5 drain proof as OPPO | Buy only for battery testing |
| OnePlus Watch 3 46 mm | Older battery experiment if owned/discounted | Consumer mind/body or HRV labels do not promote it | 631 mAh / 5-day smart-mode class is still useful, but it is superseded for a new battery buy | L3, no dual-engine mic silence, measured drain | Do not buy first now |
| TicWatch Atlas / Pro 5 Enduro | Secondary endurance sample | No strong public live IBI/raw PPG path found | Atlas official material shows Wear OS 4, integrated mic, 628 mAh, dual display, 90h smart-mode marketing; software support is the risk | L1-L3 smoke plus drain and update-state notes | Borrow after higher-priority tests |
| Xiaomi Watch 2 Pro | Low-priority compatibility sample | No strong public live HRV developer path found | Wear OS and Snapdragon W5+ class with 495 mAh / 65h BT marketing, but older platform priority | L1-L3 only unless it beats current drain | Do not buy first |
| Garmin watches | Companion only for this repo | Garmin Health SDK/API can expose real-time HR, stress, enhanced beat-to-beat intervals, and battery, but it is a separate approved integration | Excellent device battery, no Wear OS app/WFF/mic runtime | Separate Agent import with source timestamp and latency | Great companion, not recorder |
| Polar watches | Companion only for this repo | AccessLink continuous HR is post-sync and training/RR data is not the current live face loop | Sports-watch battery does not power the ClawHark mic | Companion import with source timestamps and sample cadence | Useful context, not recorder |
| Suunto watches | Companion only for this repo | Suunto API data is workout/247 context, not the current live Wear OS Health Services bridge | Sports-watch battery does not power the ClawHark mic | FIT/247 import with provenance and latency | Useful context, not recorder |
| COROS watches | Companion only for this repo | Consumer HRV/stress is useful context, but no public live ClawHark runtime/API path was found in this pass | Sports-watch battery does not power the ClawHark mic | Official API proof plus timestamped imports | Useful context, not recorder |
| Amazfit / Zepp / Huawei watches | Separate ecosystem only | Zepp OS and Huawei Health Kit are separate platform paths, not this Wear OS app/WFF | Long battery cannot be counted for ClawHark recording | Separate product plan or delayed companion import | Do not buy for this repo |
| Oura Ring 4 | Companion overnight recovery | Strong RMSSD/recovery context after sync; not live watchface evidence | 5-8 day ring battery class, no microphone, no watchface | API/Health Connect import with sample age and provenance | Use for Agent summaries |
| WHOOP 5.0/MG | Companion recovery | WHOOP API recovery scope includes HRV/RHR after sync; not live Wear OS evidence | 24/7 band, no ClawHark runtime or mic | Recovery import with timestamp and no live-face interrupts | Use for recovery context |
| Fitbit-only devices / Health Connect | Companion or Pixel ecosystem context | Health Connect RMSSD is a record store, not Health Services live HRV | No current recorder/watchface runtime on Fitbit-only hardware | Latency/provenance proof before Agent uses it | Context only |
| Apple Watch Ultra 3 | Out of scope for this repo | HealthKit HRV is SDNN and watchOS needs a separate product | Strong Apple battery/hardware, wrong app/runtime stack | Only a future watchOS/iOS project can promote it | Do not buy for ClawHark Wear OS |

Practical rule: a watch can be excellent and still unsupported for ClawHark. A primary ClawHark device must pass app/WFF, unsilenced mic, Health Services HR/daily data, Drive/Agent center content, and battery evidence on the exact model and firmware. HRV/stress support is an extra promotion, not a substitute for those basics.

## Supported-Device Score Rubric

Use this rubric when a user asks whether a watch is "supported." The answer must be ClawHark-specific, not a generic smartwatch verdict.

| Axis | 5 | 3 | 1 | 0 |
| --- | --- | --- | --- | --- |
| Runtime/WFF | Current app and WFF face are proven on-device | Wear OS path is plausible but not tested | Legacy/region/runtime uncertainty | Cannot run current Wear OS app/face |
| Continuous mic | Unsilenced ClawHark MIC session proven after visible start | Foreground mic path plausible but vendor power policy untested | Mic likely needs frequent manual recovery | No viable recorder path |
| Health Services baseline | Fresh HR plus daily movement metrics proven | HR likely, daily/activity cadence unknown | Only generic HR expectation | No Health Services path |
| Drive/Agent face | 3-4 Drive lines, HR, battery, and urgent takeovers proven | WFF likely but no face screenshot/evidence | App-only status, weak face proof | Cannot show the main ClawHark surface |
| Live HRV/stress inputs | Auditable IBI/raw PPG/raw beat with accepted RMSSD | Vendor developer path exists but not proven in ClawHark | Consumer HRV/stress only | No useful HRV/stress path |
| Battery under mic | 12-24h ClawHark run survives with healthy mic/upload/HR | Official large-battery prior only | Smaller battery or hybrid-mode risk | Battery/runtime unsuitable |

Support labels:

- **Primary supported** means Runtime/WFF, continuous mic, Health Services baseline, and Drive/Agent face all pass on the exact device. HRV can still be explicitly unavailable.
- **HRV research candidate** means the device has a credible developer IBI/raw PPG/raw beat path, but it is not promoted until the primary support gates pass first.
- **Battery experiment** means the device has strong battery priors but no proven live HRV path. It can only win after a measured ClawHark mic run.
- **Companion only** means the device can contribute delayed recovery/context to Agent but cannot run the current recorder/watchface stack.

This is why Pixel Watch 3 can be the primary supported baseline while Samsung can still be the better HRV research purchase and Xiaomi/OPPO/OnePlus can still be the better battery experiment.

## Buying Decision By Actual Goal

Do not collapse all watch decisions into one winner. ClawHark has four different hardware questions, and each points to a different buy:

| Goal | Best choice | Why | What would change the decision |
| --- | --- | --- | --- |
| Ship and debug the current product | Pixel Watch 3, preferably 45 mm | This is the required acceptance target; every face, recorder, Health Services, Drive, and HR fallback change must work here first | Only demote after another device reaches the same app/WFF/mic/HR/Drive pass level and the repo target changes |
| Replace daily hardware with the lowest risk | Pixel Watch 4 45 mm | It is the closest Google runtime upgrade with better official battery headroom, newer co-processor, Wear OS 6, and integrated mic/speaker | If ClawHark install/mic/Drive/HR validation fails or raw beat access remains worse than expected |
| Research live HRV and stress quality | Samsung Galaxy Watch Ultra first, Watch8/Classic second when EDA/MF-BIA or current firmware matters, Watch5 Pro when affordability matters | Samsung is the only mainstream Wear OS vendor found with public IBI/raw PPG developer docs; Ultra gives the most battery margin, Watch8 adds current EDA/MF-BIA relevance, and Watch5 Pro is the cheap IBI/RMSSD proof | If Samsung SDK permissions cannot be granted or `HEART_RATE_CONTINUOUS` IBI is too sparse/noisy under real recording load |
| Maximize continuous microphone battery | Xiaomi Watch 5 first; OPPO Watch X3 / OnePlus Watch 4 next | Xiaomi is now the strongest official battery-prior Wear OS class found, while OPPO/OnePlus remain strong dual-engine candidates; all are unknowns for our foreground service | If the service is silenced, the WFF data sources stop refreshing, Drive stalls, or Health Services cadence degrades under chip/RTOS switching |

For the current Pixel Watch 3 owner: do not buy a new device just to fix live HRV. Pixel Watch 4 is the cleanest runtime/battery upgrade, but it is not documented to expose third-party raw beat events. Samsung is the HRV research purchase, not a guaranteed production replacement.

## Support Status At A Glance

These scores are ClawHark-specific. A device with a better consumer health app can still score poorly if it cannot run the Wear OS app, keep the hardware microphone unsilenced, expose Health Services data, or provide auditable live beat/IBI evidence.

| Device class | Status | Runtime/app | Mic recorder risk | Health Services | Live HRV/stress API | Battery expectation for ClawHark | Buy decision |
| --- | --- | --- | --- | --- | --- | --- | --- |
| Pixel Watch 3 45 mm | Supported baseline | Proven target | Proven path, still must verify after install/reboot | Proven HR + daily metrics path | Tier 0 unless raw heartbeat appears; explicit `hrv_available=false` is correct | Medium; 420 mAh and 24h AOD marketing is not enough for mic-heavy use | Keep as acceptance target |
| Pixel Watch 4 45 mm | Best Google upgrade candidate | Expected close to Pixel Watch 3 | Must verify visible re-arm and `dumpsys audio` | Expected strong Health Services path | Unknown; do not assume raw beat access | Best Google headroom: 455 mAh, 40h AOD / 72h Battery Saver official rating | First new daily-driver buy |
| Samsung Galaxy Watch Ultra | HRV/stress research candidate | Wear OS powered by Samsung | Must verify Samsung power policy with ClawHark | Expected Health Services plus Samsung stack | Best public Wear OS path: Samsung SDK IBI + raw PPG, but permission/partner gates apply | Strong Samsung headroom: 590 mAh class, 100h power-saving marketing | Buy for live HRV research |
| Samsung Watch8 44 mm / Classic | Mainstream Samsung HRV lab | Wear OS powered by Samsung | Must verify | Expected Health Services plus Samsung stack | Same Samsung SDK path; Watch8 series also matters for EDA/MF-BIA docs | Moderate: 435/445 mAh class, 30h AOD marketing on Watch8 | Buy if Ultra is too large |
| Samsung Watch5 Pro | Affordable Samsung HRV lab | Wear OS powered by Samsung | Must verify older firmware/power behavior with ClawHark | Expected Health Services plus Samsung stack | Same implemented Samsung IBI/RMSSD path; no Watch8 EDA/MF-BIA expectation | Strong official 590 mAh class, but used/refurb health varies | Buy if the choice is Watch5 Pro vs Watch8 and EDA is not needed |
| Xiaomi Watch 5 | Battery experiment | Global Wear OS by Google SKU required | Must verify dual-chip behavior | Expected, but must prove cadence/source | No public Xiaomi raw PPG/IBI SDK found | Strongest official battery prior found: 930 mAh, 6-day smart / 4-day AOD / 18-day saver | Buy only for battery testing |
| OPPO Watch X3 / OnePlus Watch 4 | Battery experiment | Wear OS 6 class | Must verify dual-engine behavior | Expected, but must prove cadence/source | No public OPPO/OnePlus raw PPG/IBI SDK found | Strong 646 mAh / 5-day smart / 3-day heavy / 16-day saver battery marketing | Buy only for battery testing |
| OnePlus Watch 3 46 mm | Older battery experiment | Wear OS 5 | Must verify dual-engine behavior | Expected, but must prove cadence/source | No public OnePlus raw PPG/IBI SDK found | Still strong: 631 mAh, 5-day smart / 3-day heavy | Buy only if already owned/discounted |
| TicWatch Pro 5 Enduro / Atlas | Secondary battery experiment | Wear OS | Must verify | Expected, but source cadence unknown | No strong public live IBI/raw PPG path found | Good marketing due dual display, but software/support risk | Low-priority test |
| Xiaomi Watch 2 Pro | Compatibility curiosity | Wear OS | Must verify | Expected | No strong public live IBI/raw PPG path found | Older battery claim, less compelling than OnePlus/Samsung | Do not buy first |
| Garmin | Companion only | Not Wear OS | Cannot run this recorder | Garmin SDK/API, not ClawHark Health Services | Strong SDK/API IBI/stress ecosystem, approval gated | Excellent device battery, irrelevant to current recorder | Use for Agent context only |
| Oura Ring 4 | Companion only | No watch runtime | No microphone recorder | Cloud/API after sync | Strong night HRV/recovery context, not live watchface | 5-8 day ring battery official estimate | Use for recovery context only |
| WHOOP 5.0/MG | Companion only | No watch runtime | No microphone recorder | Cloud/API after sync | Recovery API exposes RMSSD HRV/RHR, not live Wear OS | 14-day official estimate for WHOOP 5.0/MG; charger and PowerPack change practical charging behavior | Use for recovery context only |
| Apple Watch Ultra 3 | Out of scope | watchOS, not Wear OS | Requires separate product | HealthKit/watchOS, not Android Health Services | HealthKit HRV is SDNN, not current RMSSD live path | Strong battery, wrong runtime | Do not buy for this repo |

## Buyer Profiles

Use this when the question is "which watch should I buy?" rather than "which watch has the best marketing sheet."

| Buyer need | Buy or keep | Avoid | Reasoning |
| --- | --- | --- | --- |
| I need ClawHark to work today | Keep Pixel Watch 3 45 mm | Any untested replacement | It is the current acceptance device for install, WFF face, Drive center, Health Services HR, and mic recovery |
| I want the safest upgrade from Pixel Watch 3 | Pixel Watch 4 45 mm | Pixel Watch 4 41 mm unless size forces it | Same Google/Wear OS path with much better official battery headroom in the 45 mm case |
| I want the best chance at real live HRV | Samsung Galaxy Watch Ultra, then Watch8/Classic; Watch5 Pro for the affordable IBI-only path | OnePlus, TicWatch, Pixel-only buys | Samsung is the only mainstream Wear OS vendor in this pass with public IBI/raw PPG developer docs |
| I want longest likely microphone battery | Xiaomi Watch 5 first; OPPO Watch X3 / OnePlus Watch 4 next as lab tests | Smaller cases, companion-only devices | The Xiaomi 930 mAh class is the strongest official battery prior found; OPPO/OnePlus remain compelling, but all dual-chip designs could still break ClawHark background behavior |
| I want smallest comfortable watch | Pixel Watch 3/4 41 mm or OnePlus 43 mm for UI checks | Treating small case as production recorder | Smaller batteries are a direct liability for continuous mic |
| I already wear Garmin/Polar/Suunto/COROS/Oura/WHOOP/Fitbit | Keep using it as companion context | Expecting it to run the recorder | These are useful for Agent recovery and sports summaries, not for the live Wear OS watchface/microphone path |
| I want Apple Watch | Treat as separate future product | Buying it for this repo | It needs a watchOS/iOS implementation and different HRV semantics |

The most important purchase rule is simple: **buy one watch per unanswered technical question.** Pixel answers production compatibility, Samsung answers live HRV feasibility, and Xiaomi/OPPO/OnePlus answer continuous microphone battery. No single untested watch answers all three.

## Buying Tiebreakers

Use this when two devices look plausible on paper.

| Tiebreaker | Prefer | Why |
| --- | --- | --- |
| Same family, two sizes | Larger case | Continuous microphone capture makes battery capacity more valuable than small-case comfort unless the user will not wear the larger watch |
| Google vs Samsung for daily ClawHark | Pixel first | Pixel is the repo acceptance target and lowest-risk app/WFF/Health Services path; Samsung becomes attractive only when live IBI/HRV is the explicit question |
| Samsung Ultra vs Watch8 Classic/44mm | Ultra for lab endurance, Watch8/Classic for daily wearability | Ultra gives more battery margin for mic plus SDK streams; Watch8/Classic may be easier to wear and is current for EDA/MF-BIA research |
| Samsung Watch5 Pro vs Watch8 | Watch5 Pro for cheaper IBI/RMSSD, Watch8 for current sensors and EDA/MF-BIA | ClawHark's implemented Samsung bridge should use `HEART_RATE_CONTINUOUS` on both, but only Watch8 is the current EDA/MF-BIA research lane |
| Pixel Watch 4 vs Xiaomi/OPPO/OnePlus | Pixel for production, Xiaomi/OPPO/OnePlus for battery research | Pixel has the safer Google runtime; Xiaomi/OPPO/OnePlus have stronger battery priors but higher dual-chip background risk |
| OnePlus Watch 4 vs OnePlus Watch 3 | Watch 4 / OPPO X3 if buying new | Watch 3 remains useful if already owned, but the newer Wear OS 6 class is the better battery experiment |
| Garmin/Polar/Suunto/COROS/Oura/WHOOP vs a Wear OS watch | Wear OS watch for recorder, companion for context | Companion devices can improve Agent recovery or sports summaries but cannot replace the microphone/watchface runtime |
| Apple Watch Ultra vs any Wear OS candidate | Wear OS for this repo | Apple would be a separate watchOS/iOS product with different HRV semantics |

Hard buyer failures:

- The face cannot show time, app-backed HR, visible battery, and 3-4 Drive-sourced Agent lines without opening the app.
- The recorder is enabled but Android does not show an unsilenced ClawHark MIC session.
- HR remains `0 bpm` or stale without a useful availability reason.
- A device advertises HRV/stress but provides no raw beat, IBI, raw PPG, quality, timestamp, or permission path to ClawHark.
- Battery looks good only while chunks stop rotating, Drive stalls, Health Services goes stale, or the face stops refreshing.

## What ClawHark Can Actually Use

This is the filter for product-page claims.

| Data or feature | Can ClawHark use it live today? | Best current path | Buyer implication |
| --- | --- | --- | --- |
| Time and battery | Yes | WFF/platform data sources plus app-rendered fallback labels | Any candidate must keep these visible while app-backed center content updates |
| Microphone audio | Yes, if user-visible foreground start keeps hardware MIC unsilenced | Android foreground service with `microphone` type and `RECORD_AUDIO` | Device is rejected if `dumpsys audio` shows no ClawHark MIC or a silenced session |
| Heart rate BPM | Yes | AndroidX Health Services Measure/Passive HR, with Android sensor fallback diagnostics | Pixel/Samsung/Xiaomi/OPPO/OnePlus/TicWatch should all prove this before any HRV work |
| Daily steps/calories/distance | Yes | Health Services passive daily metrics | Needed for movement context and false-stress suppression |
| Exercise/biking context | Yes, when Health Services reports it freshly | Health Services exercise/activity fields, including biking/cycling activity-state aliases | During biking, the face intentionally becomes Zone 2 coaching |
| RMSSD HRV from Pixel/Fitbit marketing | Not until raw beat events are proven | Android `Sensor.TYPE_HEART_BEAT`, if exposed | Pixel Watch 3/4 should be treated as HR-only until ClawHark logs raw beat events |
| RMSSD HRV from Samsung | Implemented as an optional ClawHark path, not yet device-promoted | Samsung Health Sensor SDK `HEART_RATE_CONTINUOUS` IBI; raw `PPG_CONTINUOUS` remains deeper capability-only research | Buy Samsung for an SDK validation project, not as an automatic replacement |
| Consumer stress/readiness/body response/energy score | No, not as primary evidence | Convert to Agent context only after provenance and latency are documented | Do not pay extra for a score unless its raw inputs are developer-accessible |
| Health Connect RMSSD | Not live watchface evidence | Post-hoc record with timestamp and metadata | Useful for recovery summaries, not immediate alerts unless latency proves near-real-time |
| Garmin/Polar/Suunto/COROS/Oura/WHOOP recovery | Not live watchface evidence | Cloud/API/export companion import | Strong recovery or sports context; no microphone/watchface runtime |

## What "Supported" Means

For ClawHark, support is not the same as "can pair to a phone" or "has a stress tile." A supported primary device must pass these checks with ClawHark artifacts:

- The app APK and WFF watchface APK install and the WFF face can be selected.
- `RecordingService` can be started from a visible path, then continue with a real unsilenced MIC session.
- `files/status/clawhark_status.json` shows `recording=true`, `mic_hardware_active=true`, and useful `audio_session_id` diagnostics.
- `dumpsys audio` shows ClawHark's own `source client=MIC` session and does not show it silenced.
- Health Services provides fresh accepted HR or explicit availability diagnostics, plus daily movement metrics or explicit unsupported diagnostics.
- The WFF face shows app-backed HR, platform battery, and the 3-4 line Drive/Agent center surface.
- HRV is either proven with raw beat/IBI evidence and accepted RMSSD diagnostics, or explicitly reported unavailable without stale carryover.
- Battery survives the intended wearing window under ClawHark's actual continuous mic + health + face + Drive workload.

That is why Pixel Watch 3 stays the acceptance baseline even though Samsung may be better for HRV research and Xiaomi/OPPO/OnePlus may be better for battery testing.

## The Non-Negotiables

### 1. It Must Run Wear OS Apps

ClawHark is a native Wear OS app plus a Wear OS watchface. The watch needs Google Play app support, Android permissions, foreground service behavior, complications, Health Services, and local files. Garmin, Fitbit-only, Oura, Whoop, and Apple Watch can be useful health devices, but they are not ClawHark runtime devices.

### 2. Health Services HR Is The Baseline

Android documents Wear OS Health Services as the standard path that configures watch sensors and provides computed metrics like heart rate, distance, calories, elevation, floors, speed, and pace. For passive monitoring, Wear OS devices are expected to support heart rate and daily step-like metrics, but Android explicitly says passive HR intervals vary by device and apps must adapt. That is why ClawHark logs both measure and passive source flags, sample timestamps, freshness, availability reasons, and source names.

Required ClawHark fields to inspect after installing any watch:

- `heart_rate_measure_supported`
- `heart_rate_passive_supported`
- `daily_steps_supported`
- `daily_calories_supported`
- `daily_distance_supported`
- `heart_rate_source`
- `heart_rate_accuracy`
- `heart_rate_at_ms`
- `heart_rate_presentation_visible_text`

### 3. HRV Requires Raw Beat Events, Not A Marketing HRV Feature

Health Services gives us HR and daily metrics; it does not give ClawHark a direct RMSSD/SDNN stream. ClawHark HRV depends on Android exposing `Sensor.TYPE_HEART_BEAT` as raw beat events. Android documents `TYPE_HEART_BEAT` separately from `TYPE_HEART_RATE`; `TYPE_HEART_RATE` reports BPM, while `TYPE_HEART_BEAT` is the only path we use for RR intervals and RMSSD.

Important consequence: a watch can advertise stress, sleep HRV, Energy Score, Body Battery, Daily Readiness, or emotional state and still not expose raw beat events to third-party Wear OS apps. ClawHark must treat HRV as unknown until the app records:

- `raw_heart_beat_sensor_available=true`
- fresh `android_sensor_capabilities_at_ms`
- actual raw beat events
- `hrv_available=true`
- accepted `hrv_rmssd_ms` with `hrv_quality`

If the watch does not expose raw beat events, the correct ClawHark behavior is explicit `hrv_available=false`, a clear reason such as `waiting_for_beat_events` or `sensor_unavailable`, and HR-only stress only when the sustained mature-HR rules are met.

### 4. Battery Must Be Judged Under ClawHark Load

Vendor battery numbers usually assume their own watchface, their own health stack, limited screen time, and no always-on microphone recorder. ClawHark load is harsher:

- Foreground microphone recording.
- Regular bridge writes.
- Health Services measure/passive HR.
- Raw sensor listeners where available.
- Complication refreshes.
- Watchface active as the main surface.
- Drive sync and Agent dynamic context.

Prefer 45 mm / Ultra-sized cases for real use. Smaller watches are valid for UI checks, but the bigger battery matters for always-recording reliability.

### 5. Stress APIs Are Usually Consumer Features

Treat "stress," "readiness," "body response," "energy score," "vascular load," "mind and body," and "body battery" as consumer feature names until proven otherwise. For ClawHark, useful stress inputs are:

- Fresh accepted HR from Health Services or a vendor SDK.
- Fresh accepted RMSSD/SDNN/pNN50 from Android raw beat events, Samsung IBI/raw PPG, or another auditable IBI path.
- Movement/exercise context to suppress false stress.
- Rejected/unavailable diagnostics that explain why a sensor should not drive the face.
- Companion recovery context from Oura/WHOOP/Garmin/Health Connect, clearly source-tagged and latency-tagged.

Samsung is the current exception worth testing because the Samsung Health Sensor SDK publicly documents IBI and raw PPG access. Even there, consumer Samsung Health stress/vascular/energy labels must not drive ClawHark until the underlying tracker, permission, timestamp, quality, and battery behavior are proven in ClawHark JSONL.

## Developer Data Versus Consumer Labels

Use this as the filter when reading any product page or review:

| Claim on product page | ClawHark interpretation | Evidence needed before it matters |
| --- | --- | --- |
| "Heart rate" | Useful only if Health Services or a vendor SDK emits fresh BPM with timestamps and quality | `heart_rate_available=true`, accepted `heart_rate_bpm`, source, accuracy, and freshness fields |
| "HRV", "readiness", "stress", "body response", "mind/body", or "energy score" | Consumer feature until proven otherwise | Raw `TYPE_HEART_BEAT`, vendor IBI/raw PPG, or post-hoc API data with timestamp/provenance |
| "ECG" | Usually on-demand and not a continuous ClawHark signal | Documented continuous stream or explicit on-demand-only limitation |
| "cEDA", "EDA", or skin conductance | Interesting stress context, but not portable through Android Health Services | Vendor SDK tracker availability, permission grant, sample timestamp, and battery impact |
| "5 day", "40 hour", or "100 hour" battery | Marketing prior, not a ClawHark result | Measured `battery_drain_percent_per_hour` while mic, face, HR, Drive, and relevant SDK streams are active |
| "Runs Wear OS" | Necessary but not sufficient | App APK install, WFF face selection, app-backed complications, Health Services, and foreground mic verification |

The most common buying mistake is over-valuing a first-party stress or HRV tile. ClawHark only treats it as live stress evidence after the raw inputs are auditable in `health_latest.json`, bridge status, and Drive JSONL.

## Support Levels

Use these levels when adding a new device to docs or issue notes:

| Level | Meaning | Minimum proof |
| --- | --- | --- |
| L0 Unsupported | Cannot run the current ClawHark watch app/watchface stack | Non-Wear OS, no Play/WFF path, or no viable recorder path |
| L1 Installable | APKs install and launch | App package, WFF face package, permissions, and no stale duplicate package |
| L2 Recording | Continuous unsilenced microphone works | `recording=true`, `mic_hardware_active=true`, visible mic indicator, and `dumpsys audio` unsilenced MIC session |
| L3 ClawHark baseline | Main product loop works | L2 plus fresh HR/availability, daily metric support or explicit diagnostics, Drive/Agent center lines, and face refresh |
| L4 Live HRV | Real current RMSSD/IBI path works | L3 plus raw beat/IBI/raw PPG samples, accepted RMSSD/quality fields, rejection diagnostics, and no stale carryover |
| L5 Daily driver | Battery and recovery are acceptable | L4 if HRV is the goal, or L3 if HR-only is expected, plus 12-24 hours of measured ClawHark drain with no manual mic recovery |

Pixel Watch 3 is currently the required L3 baseline. Samsung is not a better ClawHark watch until it reaches L3 and then proves L4. Xiaomi/OPPO/OnePlus are not better ClawHark watches until they reach L5 battery without breaking L2/L3.

## Buying Guidance By Capability

This table is the user-facing decision aid. It intentionally separates "supported by ClawHark today" from "promising hardware."

| Capability | Best current answer | Why | Do not confuse with |
| --- | --- | --- | --- |
| Known working ClawHark runtime | Pixel Watch 3 45 mm | It is the acceptance device for app install, WFF face, app-backed HR, Drive/Agent center, and recorder recovery | Pixel/Fitbit consumer readiness or cEDA labels |
| Lowest-risk upgrade | Pixel Watch 4 45 mm | It keeps the Google Wear OS path and improves official battery headroom to 455 mAh / 40h AOD marketing | A guaranteed HRV upgrade; raw beat access still must be proven |
| Best live HRV research | Samsung Galaxy Watch Ultra, then Watch8/Classic, with Watch5 Pro as the affordable IBI/RMSSD buy | Samsung publicly documents continuous HR with IBI and raw PPG through its Health Sensor SDK; ClawHark now logs Samsung SDK tracker support and `samsung_health_sensor_ibi` rows when the AAR/platform/permissions are present | Samsung Health stress, vascular load, or Energy Score labels |
| Best microphone endurance experiment | Xiaomi Watch 5 first; OPPO Watch X3 / OnePlus Watch 4 next | Xiaomi's 930 mAh / 6-day smart / 4-day AOD class is the highest battery prior found; OPPO/OnePlus remain strong 646 mAh-class Wear OS 6 experiments | Production proof; dual-chip Wear OS behavior can still break foreground recorder cadence |
| Best companion recovery source | Garmin/Polar/Suunto/COROS/Oura/WHOOP, depending on integration | They have strong recovery ecosystems and APIs/SDKs, but no current ClawHark watchface recorder runtime | Live watchface evidence; synced cloud data is delayed context unless proven otherwise |
| Best separate-ecosystem research | Amazfit/Zepp or Huawei only if building a separate product | They have their own watch runtimes and health ecosystems | Compatibility with this Wear OS app, WFF face, foreground mic service, or AndroidX Health Services |

### Xiaomi Watch 5

Highest raw battery-prior Wear OS experiment if the buyer can get the global Wear OS/GMS SKU. Xiaomi official pages list Wear OS by Google, a 930 mAh nominal battery, 6 days Smart Mode, 4 days AOD Smart Mode, 18 days Power Saver, Snapdragon W5 Gen 1 plus BES2800BP dual-chip architecture, microphone and speaker support, 2 GB RAM / 32 GB storage, PPG and EMG sensors, dual-band GNSS, and all-day HR/stress consumer monitoring.

ClawHark expectation:

- Best current battery-prior lab device for continuous microphone drain.
- Treat dual-chip switching as a risk until foreground MIC, WFF refresh, Health Services cadence, and Drive sync survive screen-off/AOD/overnight runs.
- Consumer all-day stress and one-tap health assessment do not prove raw beat access to ClawHark.
- Regional SKU matters; do not assume a China-only or non-GMS model is equivalent to the global Wear OS page.
- Not an HRV/stress API recommendation until a public developer IBI/raw PPG path and ClawHark artifacts prove it.

For users choosing hardware: buy a watch only for the capability it can actually prove. Pixel Watch 3/4 are the product path, Samsung is the HRV lab, Xiaomi/OPPO/OnePlus are the battery lab, Garmin/Polar/Suunto/COROS/Oura/WHOOP are Agent context sources, and Amazfit/Huawei are separate-ecosystem research.

## Continuous Microphone Battery Implications

The microphone dominates the buying decision. ClawHark now reduces avoidable overhead by using larger blocking `AudioRecord` reads, keeping voice activity as telemetry only, moving normal AAC/Drive work off the active capture loop, and writing a raw WAV fallback if AAC fails. Those changes reduce CPU wakeups and encode stalls, but they do not change the hard physics: the hardware microphone, foreground service, Health Services, WFF complications, and Drive networking all consume power.

Use these practical battery bands when evaluating a watch:

| Measured ClawHark drain | Meaning | Decision |
| --- | --- | --- |
| <=4%/h | Excellent for a primary recorder | 20+ hour theoretical window; still verify sleep/wake and upload behavior |
| 4-7%/h | Usable daily-driver range | Charge planning needed; prefer larger case/battery |
| 7-10%/h | Marginal | Good for daytime recording, weak for full day + night |
| >10%/h | Poor for primary use | Keep only if the device has unique HRV value or the mic can be duty-planned by user policy |

Do not compare vendor battery claims directly. A 5-day OnePlus claim, 40-hour Pixel claim, 6-day Xiaomi claim, or 100-hour Samsung power-saving claim is a prior, not a ClawHark result. A watch graduates only after ClawHark's own `battery_drain_percent_per_hour`, `mic_silenced_by_system`, `pending_local_chunks`, `health_upload_status`, HR freshness, and face refresh evidence stay healthy.

For battery shopping, assume every vendor profile is missing ClawHark's hardest load until proven otherwise:

| Claim class | What the official profile usually proves | What ClawHark still has to prove |
| --- | --- | --- |
| Google/Samsung AOD hour claims | Consumer watch use with vendor-managed sensors and display policy | Continuous third-party mic, visible ClawHark face, Health Services freshness, Drive uploads, and no hidden MIC silence |
| Xiaomi/OPPO/OnePlus multi-day smart-mode claims | Large batteries and dual-chip/dual-engine power management under bounded calls, app use, workouts, and sync | Wear OS stays awake enough for `AudioRecord`, WFF/complication refresh, Drive/Agent, and health JSONL while screen is off and overnight |
| Companion-device multi-day claims | The companion can collect its own recovery/sports context for days | It does not run this recorder; only timestamped imports with latency/provenance can help Agent |

## Current Watch Notes

### Google Pixel Watch 4 45 mm

Best new-buy candidate. Google lists Wear OS 6, Snapdragon W5 Gen 2 plus Cortex-M55 co-processor, 455 mAh battery, microphone/speaker, multi-path optical HR, ECG-compatible electrical sensors, cEDA, skin temperature, SpO2 sensors, barometer, compass, and dual-frequency GPS. Google rates the 45 mm model for up to 40 hours with AOD and up to 72 hours with Battery Saver.

ClawHark expectation:

- Best Google-first runtime for Health Services and WFF.
- Strongest Pixel battery choice.
- Must still validate raw `TYPE_HEART_BEAT`; official sensor lists do not prove third-party raw beat access.
- Use as the next primary once available.

### Google Pixel Watch 3 45 mm

Current main target. Google lists Wear OS 5, Snapdragon W5 Gen 1 plus Cortex-M33, 420 mAh battery, microphone/speaker, multi-path optical HR, ECG-compatible electrical sensors, cEDA, skin temperature, SpO2 sensors, barometer, compass, and 24 hours AOD / 36 hours Battery Saver. The 41 mm version has the same quoted runtime but a smaller 307 mAh battery, so use 45 mm for ClawHark when possible.

ClawHark expectation:

- Primary device for this repo until Pixel Watch 4 is installed and verified.
- Good default for HR, daily metrics, watchface, microphone, Drive, and Agent.
- HRV remains best-effort and must be proven by `raw_heart_beat_sensor_available` plus actual beat events.

### Samsung Galaxy Watch Ultra / Ultra 2025

Best battery comparison target among Wear OS watches. Samsung's current comparison page lists 590 mAh battery, Wear OS powered by Samsung, titanium case, 10 ATM/IP68/MIL-STD-810H, LTE, dual GPS, heart rate sensor, ECG electrical heart sensor, BIA, SpO2, temperature, accelerometer, gyroscope, alti-barometer, ambient light, and compass. Samsung's Ultra product page advertises 100 hours in Power Saving Mode and 48 hours in Exercise Power Saving Mode.

ClawHark expectation:

- Excellent endurance candidate.
- Good biking/workout comparison target.
- Must test foreground microphone persistence because Samsung power management can differ from Pixel.
- Must test Health Services source names and raw beat exposure; Samsung Health HRV/stress features do not prove ClawHark RMSSD access.

### Samsung Galaxy Watch8 44 mm / Classic

Good mainstream Samsung targets. Samsung lists Watch8 with 325 mAh small / 435 mAh large battery, Wear OS powered by Samsung, HR/ECG/BIA/SpO2/temperature sensors, dual GPS, and up to 30 hours in AOD mode. Classic adds 445 mAh, 64 GB storage, and the rotating bezel, but is heavier.

ClawHark expectation:

- Strong ecosystem/update option.
- Useful second-vendor compatibility target and the better choice than Watch5 Pro if EDA/MF-BIA research matters.
- The optional Samsung SDK bridge should log `HEART_RATE_CONTINUOUS` IBI as `samsung_health_sensor_ibi` and Watch8 `EDA_CONTINUOUS` as `eda_*` when the AAR/platform/permissions are present.
- Less compelling than Ultra for always-recording battery, so the mic plus Samsung tracker drain run decides whether it is daily-usable.
- Not promoted until ClawHark capability logs, accepted HRV JSONL, EDA provenance, and unsilenced-mic evidence prove it.

### Samsung Galaxy Watch5 Pro

Best affordable Samsung pick if the goal is live IBI/RMSSD rather than Watch8-only EDA/MF-BIA. It sits in the Galaxy Watch4+ SDK compatibility family and has better battery headroom than the small mainstream Samsung watches, but its age, firmware state, and used-battery health matter.

ClawHark expectation:

- Good cheap first Samsung SDK validation target.
- Should prove `HEART_RATE_CONTINUOUS` IBI, accepted RMSSD/SDNN/pNN50, Health Services HR/activity, WFF face freshness, and unsilenced microphone before it is kept.
- No Watch8 EDA/MF-BIA expectation; do not buy it if those stress-context channels are the point.

### OPPO Watch X3 / OnePlus Watch 4

Second battery challenger if we need non-Google/non-Samsung Wear OS endurance. OPPO Watch X3 official specs list ColorOS Watch 8.0 plus Wear OS 6.0, Google Play, Google Wallet, Google Maps, Bluetooth calls, a 646 mAh typical battery, up to 5 days Smart Mode, 3 days heavy use, 16 days power saver, Snapdragon W5 plus BES2800BP, 2 GB RAM / 32 GB storage, optical HR, SpO2, wrist temperature, dual-band GNSS, and 100+ sports modes. OnePlus Watch 4 official material describes the same 5-day smart / 16-day saver class and dual-engine Snapdragon W5/BES2800 architecture.

ClawHark expectation:

- Promising battery hardware.
- Treat the dual-engine architecture as a risk until we verify foreground service, WFF refresh, Health Services cadence, and Drive sync behavior.
- Consumer HRV claims do not prove raw beat access to ClawHark.
- Good battery experiment after Pixel and Samsung are solid, especially where Xiaomi Watch 5 is not available as a global Wear OS/GMS SKU.
- Not an HRV/stress API recommendation until a public developer IBI/raw PPG path and ClawHark artifacts prove it.

### OnePlus Watch 3 46 mm

Older battery challenger if one is already available. OnePlus says Watch 3 runs Wear OS 5, supports Google Play, and offers up to 5 days Smart Mode, 3 days heavy use, 16 days power saver, a 631 mAh battery, Snapdragon W5 plus a BES2800 efficiency chipset, continuous HR, SpO2, wrist temperature, and HRV-backed "360 Mind and Body" in its own health stack.

ClawHark expectation:

- Useful discounted/owned battery sample.
- Same dual-engine foreground-service risk as Watch X3/Watch4.
- Consumer HRV claims do not prove raw beat access to ClawHark.
- Do not buy first now that the Watch X3/Watch4 class exists.

### OnePlus Watch 3 43 mm

Better for smaller wrists, weaker for ClawHark endurance. OnePlus documents up to 60 hours smart mode, 36 hours heavy use, and 7 days power saver under specific test conditions. It is useful for UI and small-case battery testing, but Xiaomi Watch 5 and OPPO Watch X3 / OnePlus Watch 4 are the better new battery experiments.

### Mobvoi TicWatch Pro 5 Enduro / Atlas

Battery hardware is attractive. Mobvoi documents TicWatch Atlas with Wear OS 4, integrated microphone, 628 mAh battery, Snapdragon W5+ Gen 1, dual display, up to 90 hours Smart Mode, up to 45 days Essential Mode, PPG, SpO2, and skin-temperature sensors. The risk is software velocity, Wear OS version lag, and ecosystem confidence. Use only if we specifically need a long-battery Wear OS stress test and accept lower update confidence; do not buy it as an HRV/stress API answer unless ClawHark proves a live IBI/raw PPG path.

### Xiaomi Watch 2 Pro

Wear OS, Snapdragon W5+ Gen 1, dual-band GNSS, and up to 65 hours battery claims make it interesting, but it is older and not a recommended ClawHark primary. Use only as a low-priority compatibility check now that Xiaomi Watch 5 is the relevant Xiaomi battery experiment.

### Garmin Venu 4 / Forerunner / Fenix / Epix

Garmin is strong for native HRV, training readiness, Body Battery, and multi-day battery. Garmin Venu 4 includes HRV status and health features, and Garmin manuals document HRV status workflows. It is not a ClawHark watch because it cannot run the Wear OS app, WFF watchface, microphone foreground service, or Android Health Services collectors.

Use Garmin only if we later build a separate bridge that imports Garmin Connect/Health Connect data into Agent. It cannot replace the ClawHark watchface device.

### Polar / Suunto / COROS

Polar, Suunto, and COROS are useful sports-watch comparison ecosystems, not ClawHark recorder watches. Polar AccessLink exposes post-sync continuous HR and training-session HR/RR fields. Suunto's API exposes workout FIT files and 24/7 steps, energy, continuous HR, sleep, and recovery data. COROS documents HRV Index and Wellness Check HRV/stress for supported watches.

ClawHark expectation:

- Treat these as delayed Agent context sources only.
- Require source timestamp, import timestamp, metric semantics, sample cadence, and sync latency before using their data.
- Never use their delayed recovery or stress data as an urgent live watchface takeover unless latency is proven current enough.
- Do not buy them for the current Android Wear OS app, WFF face, foreground microphone recorder, Drive face loop, or AndroidX Health Services bridge.

### Amazfit / Zepp OS / Huawei

Amazfit and Huawei are separate-platform research, not current ClawHark hardware. Zepp OS supports its own watch faces and mini programs for Amazfit devices; Huawei Health Kit is an HMS/HarmonyOS health ecosystem. Both can be interesting if a separate product or companion import is planned, but neither is a drop-in Wear OS/WFF/Health Services target for this repo.

ClawHark expectation:

- Do not buy these to replace Pixel Watch 3 or Pixel Watch 4.
- Treat long battery life as irrelevant to ClawHark until a separate app can prove continuous audio capture.
- Treat consumer stress/HRV as Agent context only after an official API, timestamp, and latency path is documented.

### Apple Watch Ultra 3

Apple Watch Ultra 3 has strong battery and health hardware, but it cannot run this Android/Wear OS app. It is out of scope unless a separate Apple/watchOS recorder is built.

## Evaluation Protocol For Any Candidate

Run this before trusting a watch:

1. Install app and watchface with ADB.
2. Set ClawHark WFF as the active watchface.
3. Keep recorder enabled in app settings.
4. Wear the watch for 30 minutes, including 5 minutes still, 5 minutes walking, and if possible 5 minutes biking or exercise mode.
5. Pull `files/status/health_latest.json`.
6. Inspect uploaded Drive batches under `ClawHark/YYYY-MM-DD/health/`.
7. Confirm microphone hardware indicator appears while recording is enabled.
8. Confirm top-left HR updates on the watchface without opening the app.
9. Confirm center face uses 3-4 lines from Agent/Drive when available, and local health takeovers when urgent.
10. Confirm battery drain over a one-hour ClawHark-on-watchface window.

Pass criteria:

- `heart_rate_measure_supported=true` or a clear Health Services capability event explaining why not.
- Fresh accepted HR appears within 60 seconds while worn correctly.
- `heart_rate_source` is present on accepted HR.
- Rejected HR diagnostics do not wipe a fresh better source.
- Daily steps/calories/distance support flags are logged.
- HRV either produces accepted RMSSD from raw beat events or explicitly reports unavailable/waiting with no stale RMSSD.
- Drive health batches include the same evidence as local latest status.
- Watchface shows useful live state without tapping into the app.
- Recorder remains active while watchface is showing unless user disabled it.

## Source Links

- Google Pixel Watch 4 specs: https://store.google.com/product/pixel_watch_4_specs?hl=en-US
- Google Pixel Watch 3 specs: https://store.google.com/us/product/pixel_watch_3_specs
- Google Pixel Watch 2 specs: https://store.google.com/product/pixel_watch_2_specs
- Google Pixel Watch battery support: https://support.google.com/googlepixelwatch/answer/12742648
- Android Health Services overview: https://developer.android.com/health-and-fitness/health-services
- Android Health Services compatibility and required data types: https://developer.android.com/health-and-fitness/health-services/compatibility
- Android `Sensor.TYPE_HEART_BEAT` and `Sensor.TYPE_HEART_RATE`: https://developer.android.com/reference/android/hardware/Sensor
- Android foreground-service microphone type: https://developer.android.com/develop/background-work/services/fgs/service-types
- Android foreground-service while-in-use restrictions: https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start
- Android microphone privacy indicator: https://support.google.com/android/answer/13532937
- Samsung Health Sensor SDK introduction: https://developer.samsung.com/health/sensor/guide/introduction.html
- Samsung Health Sensor SDK data specifications: https://developer.samsung.com/health/sensor/guide/data-specifications.html
- Samsung Health Sensor SDK permissions: https://developer.samsung.com/health/sensor/guide/permission-request.html
- Samsung Health Sensor `HealthTrackerType`: https://developer.samsung.com/health/sensor/api-reference/com/samsung/android/service/health/tracking/data/HealthTrackerType.html
- Samsung Health Sensor `ValueKey.HeartRateSet`: https://developer.samsung.com/health/sensor/api-reference/com/samsung/android/service/health/tracking/data/ValueKey.HeartRateSet.html
- Samsung Galaxy Watch comparison: https://www.samsung.com/us/watches/compare/
- Samsung Galaxy Watch Ultra: https://www.samsung.com/us/watches/galaxy-watch-ultra/
- Samsung Galaxy Watch8: https://www.samsung.com/us/watches/galaxy-watch8/
- Samsung Galaxy Watch5 / Watch5 Pro launch specifications: https://news.samsung.com/global/samsung-leads-holistic-health-innovation-with-galaxy-watch5-and-galaxy-watch5-pro
- OPPO Watch X3 specs: https://www.oppo.com/en/accessories/watch-x3/specs/
- OPPO Watch X3 launch notes: https://www.oppo.com/en/newsroom/press/oppo-launches-watch-x3/
- OnePlus Watch 4: https://www.oneplus.com/global/oneplus-watch-4
- OnePlus Watch 3: https://www.oneplus.com/us/oneplus-watch-3
- OnePlus Watch 3 43 mm: https://www.oneplus.com/us/oneplus-watch-3-43mm
- OnePlus Watch 3 launch notes: https://www.oneplus.com/ee/press/press-release/oneplus-unveils-its-latest-flagship-smartwatch-oneplus-watch-3
- Mobvoi TicWatch Atlas: https://www.mobvoi.com/us/pages/ticwatchatlas
- Mobvoi TicWatch Pro 5 Enduro: https://www.mobvoi.com/pages/ticwatchpro5enduro
- Xiaomi Watch 5 global: https://www.mi.com/global/product/xiaomi-watch-5/?skupanel=1
- Xiaomi Watch 5 specs: https://www.mi.com/ae-en/product/xiaomi-watch-5/specs/
- Xiaomi Watch 2 Pro: https://www.mi.com/global/product/xiaomi-watch-2-pro/
- Fossil Gen 6 announcement: https://www.fossilgroup.com/fossil-announces-next-generation-of-wearables/
- Garmin Venu 4 announcement: https://www.garmin.com/en-US/newsroom/press-release/sports-fitness/take-steps-towards-a-healthier-lifestyle-with-the-venu-4-from-garmin/
- Garmin Health SDK overview: https://developer.garmin.com/health-sdk/overview/
- Health Connect RMSSD record: https://developer.android.com/reference/androidx/health/connect/client/records/HeartRateVariabilityRmssdRecord
- Polar AccessLink API: https://www.polar.com/accesslink-api/
- Suunto API portal: https://apizone.suunto.com/
- Suunto API list: https://apizone.suunto.com/apis
- COROS HRV support: https://support.coros.com/hc/en-us/articles/360058469472-Heart-Rate-Variability-HRV
- COROS Wellness Check: https://support.coros.com/hc/en-us/articles/22933466501012-Wellness-Check
- Zepp OS developer introduction: https://docs.zepp.com/docs/intro/
- Zepp OS device list: https://docs.zepp.com/docs/v2/reference/related-resources/device-list/
- Huawei Health Kit: https://developer.huawei.com/consumer/en/hms/huaweihealth/
- Oura Ring 4 battery life: https://support.ouraring.com/hc/en-us/articles/35694051065235-Oura-Ring-4-Battery-Life
- Oura API authentication/scopes: https://cloud.ouraring.com/docs/authentication
- WHOOP API: https://developer.whoop.com/api/
- WHOOP 5.0/MG charging and battery support: https://support.whoop.com/s/article/Battery-Pack-and-Charging-Common-Questions
- Apple Watch Ultra 3 specs: https://www.apple.com/apple-watch-ultra-3/specs/
- Apple HealthKit HRV SDNN type: https://developer.apple.com/documentation/healthkit/hkquantitytypeidentifier/heartratevariabilitysdnn
