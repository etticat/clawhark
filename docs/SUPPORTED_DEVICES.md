# ClawHark Supported Devices

Last researched: 2026-05-24. Samsung Health Sensor SDK sources were re-opened on this date; broader device sources were re-opened on 2026-05-21.

This is the user-facing hardware support guide for ClawHark. It is stricter than a normal smartwatch compatibility list because ClawHark is not just a health widget. A primary device must run the Wear OS app, run the Watch Face Format face, keep the hardware microphone unsilenced, expose live HR and movement data, keep Drive/Agent face content fresh, and survive the continuous microphone battery load.

For the deeper operator test commands, see [Watch Support and Hardware Choice](WATCH_SUPPORT.md). For the shorter buy ranking, see [Watch Selection Research](WATCH_SELECTION.md).

## Executive Answer

Buy or test hardware by the engineering question it answers:

| Goal | Best current answer | Why | Do not assume |
| --- | --- | --- | --- |
| Ship ClawHark today | Pixel Watch 3 45mm | Required acceptance target for the current app, WFF face, Drive/Agent center, mic recorder, Health Services HR, and daily movement | That Pixel/Fitbit HRV or cEDA is a live third-party HRV API |
| Lowest-risk Google upgrade | Pixel Watch 4 45mm | Closest continuation of Pixel Watch 3 with Wear OS 6, integrated mic, and better official battery headroom | That it exposes raw beat/IBI data |
| Live HRV/stress research | Samsung Galaxy Watch Ultra, Watch8 Classic, Watch8 44mm, or Watch5 Pro as the affordable IBI buy | Samsung Health Sensor SDK publicly documents continuous heart-rate IBI and raw PPG on Galaxy Watch4+ Wear OS watches; Watch8 adds the current EDA/MF-BIA research lane | That Samsung Health stress, Energy Score, ECG, or vascular load can drive ClawHark without SDK evidence |
| Maximum microphone battery experiment | Xiaomi Watch 5 first; OPPO Watch X3 or OnePlus Watch 4 next | Strongest current Wear OS battery priors found: Xiaomi lists 930 mAh with 6-day smart / 4-day AOD smart / 18-day saver; OPPO/OnePlus list 646 mAh-class / 5-day smart / 16-day saver dual-engine devices | That dual-engine battery savings keep Wear OS, WFF, Health Services, Drive, and MIC capture alive |
| Cheap compatibility lab | Borrowed Samsung Watch4+, TicWatch, Xiaomi, or legacy Wear OS | Useful to discover vendor quirks and graceful fallbacks | That cheap hardware should replace the Pixel baseline |
| Recovery context for Agent | Garmin, Polar, Suunto, COROS, Oura, WHOOP, Fitbit/Health Connect | Strong companion HRV/recovery ecosystems | That companion data is live watchface evidence |
| Sports-watch battery or HRV | Garmin, Polar, Suunto, COROS, Amazfit/Zepp, Huawei | Useful comparison ecosystems and possible delayed imports | That non-Wear OS battery life helps ClawHark's microphone recorder |
| Apple Watch | Out of scope for this repo | Strong hardware, wrong runtime | That this Android/Wear OS app can run there |

The key buying rule: **buy one watch per unanswered question.** Pixel answers production compatibility. Samsung answers live HRV feasibility. Xiaomi/OPPO/OnePlus answer continuous microphone battery. Garmin/Polar/Suunto/COROS/Oura/WHOOP answer delayed recovery context.

## 2026-05-21 Source Audit Summary

This pass re-opened the primary device, platform, and SDK pages instead of relying on earlier notes. The recommendation did not promote any new primary-supported watch because no non-Pixel device has produced the required ClawHark artifact packet yet.

Round 2 recheck on 2026-05-21 focused on the purchase-sensitive facts that can change a buying decision: Pixel Watch 4 battery/runtime, Samsung live IBI/raw-PPG SDK access, Xiaomi Watch 5 battery-test assumptions, OPPO Watch X3 dual-engine assumptions, Android Health Services cadence rules, and Garmin companion SDK/API data paths. The result is still a test-priority update, not a support promotion: Pixel Watch 3 remains the required ClawHark acceptance target, Pixel Watch 4 45mm remains the safest Google upgrade candidate, Samsung remains the live HRV/stress research lane, and Xiaomi/OPPO/OnePlus remain battery experiments until L3/L5 ClawHark artifacts prove the mic, face, health, Drive, and backlog all stay healthy together.

Round 3 recheck on 2026-05-21 re-opened the current official Store/spec/API pages for Pixel Watch 4, Android Health Services compatibility, Samsung Health Sensor SDK, Samsung Galaxy Watch Ultra, Xiaomi Watch 5, OPPO Watch X3, and OnePlus Watch 4. No support promotion changed. The only source hygiene change is to prefer Google's Pixel Watch 4 Store specs URL in the ledger; the buying interpretation is unchanged because every multi-day battery claim still describes bounded consumer use, not continuous third-party `AudioRecord` plus WFF, Health Services, Drive, and upload load.

Round 4 recheck on 2026-05-22 re-opened Samsung Health Sensor SDK data specifications, permission guidance, `HealthTrackerType`, and `ValueKey.HeartRateSet` for Watch5 Pro deploy readiness. No support promotion changed because no physical Samsung watch has produced ClawHark L3/L4 artifacts yet. The source audit still supports the implemented optional Samsung bridge: `HEART_RATE_CONTINUOUS` carries HR plus IBI, `IBI_LIST` / `IBI_STATUS_LIST` are the RMSSD input fields, Android 16+ heart-rate permission applies to `HEART_RATE_CONTINUOUS`, and advanced/raw trackers remain permission-gated.

Round 5 recheck on 2026-05-22 re-opened Samsung's overview/download page, app-module import guide, permission guide, and `ValueKey.HeartRateSet` while adding the Watch5 Pro predeploy verifier. Samsung's page currently labels the SDK download as v1.4.1 and the app-module guide still names the local library `samsung-health-sensor-api.aar`. No support promotion changed: the Gradle/test artifacts can be verified locally, but a real Watch5 Pro L3/L4 packet still requires the locally licensed AAR, ADB install, granted Samsung permissions, tracker capability output, accepted `samsung_health_sensor_ibi` HRV rows, unsilenced MIC evidence, and a screenshot.

Round 6 recheck on 2026-05-22 re-opened Samsung `HealthTrackerException` connection diagnostics. No support promotion changed. The implementation now treats Samsung Health Platform missing/old as structured setup evidence: `samsung_health_connection_error_code`, `samsung_health_connection_error_name`, and `samsung_health_connection_resolution_available`, with the known names `health_platform_package_not_installed` and `health_platform_old_version`.

Round 7 recheck on 2026-05-24 re-opened Samsung's official overview/download, app-module import, data specifications, permission request, developer-mode, `HealthTrackerType`, and `ValueKey.HeartRateSet` pages immediately before Watch5 Pro install readiness. No support promotion changed because the watch has still not produced a ClawHark artifact packet. The implemented bridge and verifier remain aligned: Samsung still labels the Sensor SDK download as v1.4.1, still documents the local AAR as `samsung-health-sensor-api.aar`, still exposes `HEART_RATE_CONTINUOUS` with IBI fields, still permission-gates raw/advanced trackers with Samsung additional health-data permission on current Android targets, and still requires developer mode or Samsung approval/signature registration for unregistered debug SDK testing.

The most important source detail for battery shopping is that the strongest official multi-day profiles are not continuous-recorder profiles. Xiaomi's 6-day/4-day AOD tests include bounded notifications, calls, music, exercise, and daily app sync; OPPO's 5-day/3-day/16-day claims rely on dual-engine switching and bounded consumer use. Those are useful reasons to test the devices, but they do not prove a permanent third-party `AudioRecord` session, WFF/complication freshness, Health Services freshness, Drive upload movement, or local audio/health backlog control.

| Source family | Confirmed current evidence | ClawHark interpretation |
| --- | --- | --- |
| Google Pixel Watch 3 / Pixel Watch 4 | Google pages still support the Pixel runtime assumptions: Wear OS, integrated microphone/speaker, optical HR sensor family, and the current 41mm/45mm battery classes. Pixel Watch 4 45mm has better official battery headroom than Pixel Watch 3 45mm. | Pixel Watch 3 45mm remains the required acceptance target. Pixel Watch 4 45mm is the safest Google upgrade candidate, not a live-HRV guarantee. |
| Android Health Services | Health Services remains the portable Wear OS path for HR, exercise, passive HR, and daily movement, but passive HR cadence can vary by device and may be batched. | Every candidate must prove `heart_rate_source`, timestamps, freshness flags, availability diagnostics, and Drive health JSONL. Do not assume per-second passive HR. |
| Android microphone foreground services | Android still treats microphone access as a while-in-use foreground-service permission path. Background-started services can exist without trustworthy microphone access unless an allowed visible/exempt start path applies. | The watchface may ensure the service, but support requires a real unsilenced `pack:ai.etti.clawhark` MIC session, local chunk movement, and recorder bridge truth. |
| Samsung Health Sensor SDK | Samsung docs continue to expose the strongest mainstream Wear OS live-HRV route: `HEART_RATE_CONTINUOUS` with IBI and `PPG_CONTINUOUS` raw PPG, plus additional permission requirements for advanced/raw trackers on current Android targets. ClawHark now has an optional reflection bridge that logs SDK/platform/tracker availability and structured Samsung Health Platform connection failures; the default 16-hour profile starts Samsung `HEART_RATE_CONTINUOUS` for IBI-derived HRV on a 1-minute evidence cadence while keeping Samsung EDA/raw PPG capability-only unless a dedicated experiment enables those trackers. | Watch5 Pro is the cheaper IBI/RMSSD validation buy; Watch8/Classic is the better buy if EDA/MF-BIA and current Samsung firmware matter. Consumer Samsung stress, Energy Score, ECG, vascular load, or wellness screens do not count. |
| Xiaomi Watch 5 | Xiaomi's global/spec pages show Wear OS by Google, microphone support, 930 mAh, 6-day smart, 4-day AOD smart, 18-day power saver, and Snapdragon W5 Gen 1 plus BES2800BP dual-chip architecture. | Best current official Wear OS battery prior, but only a battery experiment until L3/L5 proves the mic, WFF face, Drive, Health Services, and uploads keep moving. |
| OPPO Watch X3 / OnePlus Watch 4 | OPPO/OnePlus official pages show the 646 mAh / 5-day smart / 16-day saver dual-engine class and Google app surface where sold globally. | Strong battery experiment class. Exact region/SKU/OHealth behavior matters, and no public OPPO/OnePlus live IBI/raw PPG developer path was found in this pass. |
| TicWatch Atlas | Mobvoi documents Wear OS 4, integrated mic, Snapdragon W5+ Gen 1, 628 mAh, dual display, and 90-hour smart-mode marketing. | Useful secondary endurance/compatibility sample; lower priority because software/support confidence and live-HRV API evidence are weaker. |
| Garmin / Oura / WHOOP / Health Connect | Garmin has approved SDK/API paths for real-time HR, stress, battery, and enhanced beat-to-beat intervals. Health Connect has timestamped RMSSD records. Oura and WHOOP provide useful cloud recovery context after sync. | Companion sources can inform Agent only with source timestamp, import timestamp, latency, provenance, and stale-data guards. They do not replace current wrist evidence. |
| Polar / Suunto / COROS / Amazfit / Huawei | Polar AccessLink exposes post-sync continuous HR and training data, Suunto's API exposes workout and 24/7 data, COROS exposes consumer HRV/stress features, Zepp OS supports its own watch faces/mini programs for Amazfit devices, and Huawei Health Kit is a separate HMS/HarmonyOS health ecosystem. | Treat as companion or separate-platform ecosystems. None replace the current Wear OS app, WFF face, Android foreground microphone service, Health Services bridge, or Drive/Agent face loop. |
| Apple Watch Ultra 3 | Apple hardware, microphones, and battery are strong, but it runs watchOS and HealthKit HRV is SDNN rather than ClawHark's live RMSSD path. | Out of scope for this Android/Wear OS/WFF repo unless a separate watchOS/iOS product is explicitly built. |

The key research result is unchanged: **support status comes from ClawHark artifacts, not product pages.** A new watch needs the exact model/size/SKU/region/firmware, app and face versions, face screenshot, `clawhark_status.json`, `health_latest.json`, Drive health JSONL, `dumpsys audio`, battery drain sheet, and disruption recovery notes before a support label moves up.

## Buyer-Grade Device Snapshot

Use this table when the user needs the shortest honest answer to "how good is this watch for ClawHark?" A high battery or health score does not make a device supported. The support label is only about ClawHark's own app, WFF face, unsilenced microphone, Health Services data, Drive/Agent center, HRV artifacts, and measured drain.

| Device or lane | Support now | ClawHark goodness | Mic battery outlook | HR/stress data quality | Buy decision |
| --- | --- | --- | --- | --- | --- |
| Pixel Watch 3 45mm | Primary baseline after every L3 pass | Best known runtime and debugging target | Medium: 420 mAh official class, must verify after each install/reboot | Strong HR/daily path; live HRV only if raw beat events appear | Keep perfect before buying anything else |
| Pixel Watch 4 45mm | Candidate upgrade | Best likely Google replacement | Better Pixel prior: 455 mAh and longer official AOD/saver ratings | Same HR-first assumption until raw beat evidence exists | Buy first only for safer daily-driver/runtime headroom |
| Samsung Galaxy Watch Ultra | HRV research candidate, not primary until L3 | Best public live IBI/raw PPG upside | Good Samsung prior: 590 mAh, but SDK plus mic must be measured | Best mainstream Wear OS stress-input path through Samsung SDK IBI/raw PPG | Buy for live RMSSD/stress research |
| Samsung Watch8 44mm / Classic | HRV research candidate | Same SDK upside in a more wearable body | Medium: 435/445 mAh class, less margin than Ultra | Same Samsung SDK route; Watch8 generation matters for EDA/MF-BIA experiments | Buy if Ultra is too large |
| Samsung Watch5 Pro | Affordable HRV research candidate | Same Galaxy Watch4+ Samsung SDK IBI lane, with older but large-battery hardware | Good used/refurb prior: 590 mAh official class, but cell health varies | Good for IBI/RMSSD; not the Watch8 EDA/MF-BIA lane | Buy if price matters more than current-generation sensors |
| Xiaomi Watch 5 | Battery experiment only | Biggest official Wear OS battery prior | Excellent on paper: 930 mAh, 6-day smart / 4-day AOD smart / 18-day saver | HR/daily via Health Services only until a developer IBI/raw PPG API is found | Buy to answer "can the mic run longer?" |
| OPPO Watch X3 / OnePlus Watch 4 | Battery experiment only | Strong dual-engine Wear OS battery lane | Excellent on paper: 646 mAh / 5-day smart / 16-day saver class | HR/daily via Health Services only; OHealth/mind-body labels are not API evidence | Buy only with exact region/SKU proof |
| OnePlus Watch 3 46mm | Older battery sample | Useful if owned or deeply discounted | Strong older 631 mAh / 5-day class, same dual-engine risk | No public developer IBI/raw PPG path found | Test opportunistically, do not buy first |
| TicWatch Atlas / Pro 5 Enduro | Secondary compatibility/endurance sample | Useful for vendor-quirk coverage | Good official battery priors, weaker software/update confidence | No strong public live HRV developer path found | Borrow after higher-priority lanes |
| Garmin | Companion only | Strong external recovery/research source | Device battery does not help ClawHark mic | Real SDK/API beat-to-beat and stress paths, but separate integration | Use for Agent context, not the recorder watch |
| Polar / Suunto / COROS | Companion only | Post-sync sports/recovery context | Device battery does not help ClawHark mic | Polar and Suunto have API paths for HR/training/247 data; COROS has consumer HRV/stress but no live ClawHark runtime | Import only with timestamps, latency, and metric semantics |
| Amazfit / Zepp / Huawei | Separate ecosystem only | Possible future companion or separate app research | Long battery is irrelevant to the Wear OS recorder | Zepp OS and Huawei Health Kit are not Android Wear OS/WFF/Health Services paths | Do not buy for this repo's primary watch |
| Oura / WHOOP / Fitbit / Health Connect | Companion only | Useful delayed recovery context | No Wear OS mic/face runtime | RMSSD/recovery records after sync, not live watchface evidence | Import only with timestamp/latency gates |
| Apple Watch Ultra 3 | Out of scope | Strong hardware for a different product | Good Apple battery and microphones, wrong runtime | HealthKit HRV is SDNN and watchOS-only | Do not buy for this repo |

The practical support rule is deliberately harsh: a watch that cannot show the main ClawHark face with app-backed HR, visible battery, 3-4 current Drive/Agent lines, and a real unsilenced MIC session is not primary supported, even if its vendor health app looks excellent.

## Buyer-Ready Device Cards

Use these cards before spending money. They intentionally separate "good wearable" from "good ClawHark watch." A device is allowed to be promising, useful, and still not supported as the main recorder until the ClawHark artifact packet proves it.

| Device or lane | Buy or keep for | What ClawHark can probably use first | HRV/stress reality | Continuous microphone risk | Promotion artifact |
| --- | --- | --- | --- | --- | --- |
| Pixel Watch 3 45mm | Current shipping baseline | App, WFF face, foreground microphone, Health Services HR/daily metrics, Drive/Agent center | Treat as HR-first; Fitbit HRV/body response/cEDA remains companion context unless raw beat events appear | Moderate 420 mAh class; every install still needs mic truth because Android can leave service state healthier than microphone state | L3 after every install: face screenshot, visible battery, app-backed HR, 3-4 Drive lines, unsilenced MIC, `health_latest.json`, Drive health JSONL |
| Pixel Watch 3 41mm | Same baseline when size forces it | Same software path as 45mm | Same HRV limitation | Smaller 307 mAh class makes all-day mic less forgiving | Separate L3 plus drain sheet; do not inherit 45mm battery confidence |
| Pixel Watch 4 45mm | Lowest-risk Google daily-driver upgrade | Closest Google/Wear OS path, expected Health Services, integrated mic, better Pixel battery prior | No public third-party raw beat/IBI proof; buy for runtime/battery, not guaranteed RMSSD | Better 455 mAh / 40h AOD prior, but still must survive ClawHark mic + WFF + Drive | L3 first, then 12-24h drain comparison against Pixel Watch 3 and raw-heartbeat capability log |
| Samsung Galaxy Watch Ultra | Best live HRV/stress research purchase | Wear OS runtime likely, Health Services baseline expected, Samsung SDK lane available | Best public Wear OS IBI/raw PPG path through Samsung Health Sensor SDK; consumer Energy Score/stress is not enough | Strong 590 mAh prior, but mic plus Samsung IBI/raw PPG stream can create battery/thermal cost | L3 first, then L4: Samsung permission state, `HEART_RATE_CONTINUOUS` IBI, optional `PPG_CONTINUOUS`, accepted RMSSD/SDNN/pNN50, rejection diagnostics |
| Samsung Watch8 44mm / Classic | Mainstream Samsung HRV lab if Ultra is too large | Same Samsung/Wear OS path, current sensor generation | Same SDK target; Watch8 generation matters for EDA/MF-BIA research | Less headroom than Ultra under continuous mic plus SDK streams | L3 plus L4 Samsung packet and drain under mic + tracker load |
| Samsung Watch8 40mm | Small Samsung SDK sample only | Same stack in smaller case | Same SDK target | 325 mAh class is a direct liability for all-day mic | Buy only when size beats battery; keep lower tier unless drain proves otherwise |
| Samsung Watch5 Pro | Affordable Samsung SDK validation target | Same Galaxy Watch4+ SDK family, with the official 590 mAh Watch5 Pro battery class | Best for `HEART_RATE_CONTINUOUS` IBI/RMSSD validation; do not expect Watch8 EDA/MF-BIA | Age, update state, used-battery health, and SDK permission behavior must be proven on the exact unit | L3 plus Samsung `samsung_health_sensor_ibi` HRV rows and drain under mic + tracker load |
| Xiaomi Watch 5 | Highest official Wear OS battery-prior experiment | Global Wear OS/GMS SKU should run app/WFF and Health Services, exact region still matters | No public Xiaomi live IBI/raw PPG/stress developer API found; Mi Fitness stress is consumer context | 930 mAh is excellent on paper, but dual-chip switching may park Wear OS, stale WFF, delay Drive, batch HR, or silence MIC | L3 under normal/AOD/screen-off/overnight/power-mode transitions, then L5 12-24h drain with no hidden mic silence |
| OPPO Watch X3 / OnePlus Watch 4 | Secondary long-battery Wear OS experiment | Wear OS 6 / Google Play path where sold globally; Health Services likely but must prove source/cadence | No public OPPO/OnePlus live IBI/raw PPG API found; OHealth/mind-body labels are not ClawHark stress inputs | Dual-engine 646 mAh-class devices may save power by moving work away from the Wear OS side | Same as Xiaomi: exact SKU proof, L3 under transitions, then L5 drain with fresh face/HR/Drive |
| OnePlus Watch 3 46mm | Older owned/discounted battery sample | Wear OS 5 path likely when already available | Consumer 360 Mind and Body is not a developer HRV API | Strong older 631 mAh prior, same dual-engine risk, superseded for a new buy | L3/L5 only if convenient; do not buy first unless discounted enough to answer a narrow battery question |
| OnePlus Watch 3 43mm | Small-case UI/battery comparison | Smaller Wear OS path | Same HRV gap as 46mm | 60h Smart Mode prior is much weaker than 46mm/Watch4/Xiaomi for ClawHark | Do not inherit 46mm endurance; require its own L3 and drain |
| TicWatch Atlas / Pro 5 Enduro | Low-priority compatibility or endurance smoke | Wear OS, mic, large battery, dual display | No strong public IBI/raw PPG developer path found | Dual-display/essential modes may not preserve app/WFF/Drive/Health behavior | Borrow after Pixel/Samsung/Xiaomi/OPPO questions; promote only from artifacts |
| Garmin | Future Agent recovery/research bridge | Not the Wear OS recorder; possible external API/SDK source | Strong approved SDK/API path for stress, HR, enhanced beat-to-beat intervals | Device battery is excellent but irrelevant to ClawHark microphone runtime | Companion packet with source timestamp, import timestamp, latency, metric semantics, and no live-face interrupt |
| Oura Ring 4 | Overnight recovery context | Cloud/API context after sync | Strong recovery/RMSSD-style context, not live watchface evidence | No microphone or watchface | Companion packet only; never replaces current wrist state without latency proof |
| WHOOP 5.0/MG | Recovery/strain context | Cloud/API context after sync | Recovery API context can include RMSSD/RHR after sync | No Wear OS runtime or microphone | Companion packet only; no live face interruption until freshness is proven |
| Fitbit / Health Connect | Pixel ecosystem or post-hoc context | Health Connect records after vendor sync | RMSSD records can be useful for Agent summaries, not Health Services live HRV; Health Connect's RMSSD record is timestamped metadata in the 1-200 ms range, not a live watch sensor stream | No separate Fitbit-only ClawHark runtime | Source-tagged companion import with latency caps |
| Apple Watch Ultra 3 | Benchmark or separate future product | Nothing in this repo; watchOS is a different product | HealthKit HRV is SDNN, not current Android RMSSD pipeline | Strong Apple hardware does not help the Wear OS recorder | Do not buy for this repo; only a new watchOS/iOS product can promote it |

The practical purchase default is therefore deliberately split:

| If the real question is | Buy or keep | Reject the purchase if |
| --- | --- | --- |
| "Can I trust ClawHark today?" | Keep Pixel Watch 3 45mm green | HR is stuck at 0, battery is invisible, Drive center is local fallback, or MIC is not visibly and diagnostically active |
| "Can I get a safer Google daily watch?" | Pixel Watch 4 45mm | It fails Pixel Watch 3 L3 or does not improve measured ClawHark drain |
| "Can I get real live HRV/stress?" | Samsung Ultra first; Watch8/Classic if current EDA/MF-BIA matters; Watch5 Pro if the budget goal is IBI/RMSSD only | Samsung SDK permission or IBI/raw PPG samples cannot be captured while ClawHark mic remains active |
| "Can I run the mic longer?" | Xiaomi Watch 5 first; OPPO Watch X3 / OnePlus Watch 4 next | Battery looks good only because Wear OS, WFF, Drive, Health Services, or MIC stopped doing work |
| "Can Agent know recovery better?" | Garmin/Polar/Suunto/COROS/Oura/WHOOP/Fitbit as companion sources | Data arrives without source timestamps, import latency, or metric semantics |

Shopping rule: write down one technical question before buying. If the question cannot be answered by a ClawHark artifact in `clawhark_status.json`, `health_latest.json`, Drive JSONL, a watchface screenshot, or an hourly battery sheet, the purchase is probably curiosity rather than support work.

## Evidence-Weighted Buying Scores

These scores are buyer guidance, not support certification. They combine the current primary-source research with ClawHark's own requirements. A high score only means "worth testing for this job"; promotion still requires the evidence packet later in this file.

| Device or source | Production recorder fit | Live HRV/stress upside | Continuous mic battery upside | Agent companion value | Main uncertainty |
| --- | ---: | ---: | ---: | ---: | --- |
| Pixel Watch 3 45mm | 5 | 1 | 3 | 3 | Raw heartbeat events may be absent; battery is moderate |
| Pixel Watch 4 45mm | 4 | 1 | 4 | 3 | Needs full ClawHark L3 proof and raw-beat capability log |
| Samsung Galaxy Watch Ultra | 3 | 5 | 4 | 3 | L3 recorder/face/mic must pass before SDK HRV matters |
| Samsung Watch8 44mm / Classic | 3 | 5 | 3 | 3 | Less battery headroom than Ultra under mic plus SDK streams |
| Samsung Watch5 Pro | 3 | 4 | 4 | 2 | Good affordable Samsung IBI/RMSSD target, but no Watch8 EDA/MF-BIA and used-battery state matters |
| Xiaomi Watch 5 | 2 | 1 | 5 | 2 | 930 mAh battery prior is excellent, but dual-chip switching may stall Wear OS, WFF, Health Services, Drive, or MIC |
| OPPO Watch X3 / OnePlus Watch 4 | 2 | 1 | 5 | 2 | Dual-engine savings may stall Wear OS, WFF, Health Services, Drive, or MIC |
| OnePlus Watch 3 46mm | 2 | 1 | 4 | 2 | Older platform; same dual-engine and no public IBI/raw PPG SDK |
| TicWatch Atlas / Pro 5 Enduro | 2 | 1 | 4 | 1 | Software/update confidence and HRV API story are weaker |
| Garmin | 0 | 4 | 0 | 5 | Separate approved integration, not Wear OS runtime |
| Oura Ring 4 | 0 | 2 | 0 | 5 | Overnight/cloud context, no live watchface or microphone |
| WHOOP 5.0/MG | 0 | 2 | 0 | 5 | Recovery API after sync, no live Wear OS control loop |
| Apple Watch Ultra 3 | 0 | 2 | 0 | 2 | Wrong runtime; HealthKit HRV is SDNN and needs a separate product |

Score interpretation:

- **Production recorder fit** weights Wear OS runtime, WFF, visible face behavior, microphone foreground-service viability, Health Services, Drive, and known ClawHark path.
- **Live HRV/stress upside** ignores consumer stress/readiness labels and scores only developer-accessible raw beat, IBI, or raw PPG evidence.
- **Continuous mic battery upside** is official hardware/battery prior only; ClawHark drain telemetry can override it immediately.
- **Agent companion value** scores delayed recovery/context value after timestamp, provenance, and latency are documented.

If a user can only buy one watch today, the answer is not the highest total score. The answer is the watch that answers the user's one missing question: Pixel for production, Samsung for HRV, Xiaomi/OPPO/OnePlus for battery, or a companion source for recovery context.

## Buyer-Grade Deep Dive

This is the long-form buying model for users who need to make an actual hardware decision. It deliberately scores devices by the ClawHark jobs that can fail in the field, not by the smartwatch feature list.

| Hardware question | Current best lane | Why it is the best lane | Primary risk | Evidence that would change the recommendation |
| --- | --- | --- | --- | --- |
| Which watch should ship the product today? | Pixel Watch 3 45mm | It is the required acceptance target and the known app/WFF/Drive/Health Services path | Continuous microphone battery is only moderate, and every package replacement can expose stale mic/session state | Another watch reaches L3 with the same face, mic, HR, battery, Drive, and health-upload evidence, then beats Pixel Watch 3 in a 12-24h measured run |
| Which watch should replace the daily Pixel if buying new? | Pixel Watch 4 45mm | It keeps the Google/Wear OS path and improves official battery headroom without changing the app strategy | Raw beat/IBI access is still not proven, so it is not an HRV purchase | Pixel Watch 4 L3 plus a raw-heartbeat capability log and equal or better ClawHark drain than Pixel Watch 3 |
| Which watch is most likely to improve live stress quality? | Samsung Galaxy Watch Ultra, then Watch8 Classic/44mm; Watch5 Pro if affordability beats current-generation sensors | Samsung Health Sensor SDK publicly documents continuous HR with IBI and raw PPG, unlike the other mainstream Wear OS lanes in this pass | Samsung permissions, SDK packaging, motion quality, heat, and battery under mic load can still fail | L3 recorder/face proof plus L4 Samsung IBI/raw PPG samples, accepted RMSSD/SDNN/pNN50, rejection diagnostics, and no mic silence |
| Which watch might run the microphone the longest? | Xiaomi Watch 5 first; OPPO Watch X3 / OnePlus Watch 4 next | They have the strongest official Wear OS battery priors, especially Xiaomi's 930 mAh class and OPPO/OnePlus dual-engine 5-day class | Long battery may come from parking Wear OS, stalling WFF, delaying Drive, starving Health Services, or silencing MIC | L5 12-24h run with `mic_hardware_active=true`, fresh HR, current Drive face, bounded backlog, and measured drain below Pixel |
| Which device gives Agent better recovery context? | Garmin first for approved live/research integrations; Oura/WHOOP/Fitbit for cloud recovery context | These ecosystems have strong recovery, HRV, stress, or beat-to-beat semantics outside Wear OS | They are delayed or separate runtimes and cannot replace the watchface recorder | Source timestamp, import timestamp, latency, metric semantics, and a rule preventing stale companion data from interrupting live face state |
| Should Apple Watch be considered? | Only as a separate future product | Hardware is strong, but the current app is Android/Wear OS/WFF and HealthKit HRV is SDNN | Wrong runtime, wrong face model, different upload architecture | A separate watchOS/iOS product decision with HealthKit semantics and recorder/upload design |

### Critical Buying Axes

Every candidate must be scored on these axes before calling it supported:

| Axis | What matters for ClawHark | Best current evidence | Buyer interpretation |
| --- | --- | --- | --- |
| Runtime and face | The app package, WFF face, app-owned complications, Drive sync, and local files must run together | Pixel Watch 3 is the baseline; Pixel Watch 4 and Samsung are plausible; Xiaomi/OPPO/OnePlus need exact global SKU proof | A watch is not primary supported if the main face is stale, local-only, or app-only |
| Microphone | Android must show an unsilenced ClawHark MIC session while the recorder is enabled | Pixel path exists but must be retested after install/reboot; every other vendor is unproven | Low battery is a failure if it comes with no visible mic indicator or no `pack:ai.etti.clawhark` MIC session |
| Health Services | Fresh HR and daily movement must populate local latest/status and Drive JSONL | Wear Health Services is mandatory on Wear OS 3+, but cadence and batching vary by device | Health Services support is expected, not trusted, until `health_latest.json` and Drive batches prove it |
| Live HRV | ClawHark needs raw beat events, IBI, or raw PPG with quality/timestamps | Samsung SDK is the strongest public Wear OS path; Android `TYPE_HEART_BEAT` is best if a watch exposes it | Consumer HRV, readiness, body response, stress, or mind/body screens do not count |
| Stress APIs | Useful only when ClawHark can audit producer, timestamp, permission, quality, and freshness | Samsung IBI/raw PPG can feed RMSSD research; Garmin/Polar/Suunto/COROS/Oura/WHOOP are companion paths | Consumer stress scores are clues for Agent, not live face interrupts |
| Battery | Continuous mic plus WFF plus Health Services plus Drive is heavier than vendor marketing profiles | Pixel Watch 4, Samsung Ultra, Xiaomi Watch 5, and OPPO/OnePlus have useful official priors | Vendor "days" claims are only priors; ClawHark drain telemetry wins |
| Region and firmware | Wear OS/GMS, companion apps, ECG/EDA permissions, and health features vary by market | OPPO/OnePlus/Xiaomi and Samsung advanced trackers need exact SKU notes | Do not generalize from one regional model to another |

### Device-Family Failure Modes

| Family | Likely failure | Why it matters | First diagnostic artifact |
| --- | --- | --- | --- |
| Pixel Watch 3 | HR stuck at `0`, battery hidden, local placeholder center, or mic session missing after package replacement | This is the production acceptance watch, so every regression blocks the release | Face screenshot plus `clawhark_status.json`, `health_latest.json`, and `dumpsys audio` |
| Pixel Watch 4 | Looks like a better Pixel but lacks measured ClawHark proof | Official battery/runtime claims do not prove recorder endurance or raw beat access | Pixel Watch 3 L3 packet repeated on Pixel Watch 4, then a direct drain sheet |
| Samsung Galaxy Watch | SDK HRV works in a sample app but breaks ClawHark mic, face, or battery | L4 HRV is useless if L3 recorder/face behavior is weaker than Pixel | Samsung tracker capability/permission logs beside ClawHark mic and face artifacts; include exact Watch5 Pro vs Watch8 model identity from capability snapshots |
| Xiaomi Watch 5 | Excellent battery because dual-chip behavior parks Wear OS work | ClawHark cannot lose audio, stale Drive lines, or delayed HR to save power | Hourly battery sheet with mic truth, WFF refresh age, HR age, Drive age, and backlog |
| OPPO/OnePlus | Smart/power-saver mode keeps consumer watch features alive but not third-party foreground capture | The long-battery claim may not apply to continuous AudioRecord plus WFF data sources | Same hourly battery sheet, plus exact region/SKU/OHealth version |
| TicWatch and legacy Wear OS | Installs but WFF, Health Services cadence, or updates are weak | Old or vendor-specific behavior can waste testing time | L1-L3 smoke only, with Wear OS version and update-state notes |
| Garmin/Polar/Suunto/COROS/Oura/WHOOP/Fitbit | Recovery or sports data is valuable but arrives too late for live state | Delayed context can create false stress takeovers if treated as current | Companion import record with source timestamp, import timestamp, and freshness cap |
| Apple Watch | Hardware is good but cannot run this app or WFF face | Buying it for this repo cannot validate the Android product | Separate product note only |

### First 48 Hours After Buying

Do not trust a new watch from a spec sheet. The first two days decide whether the purchase answered its question.

| Time window | What to do | Pass evidence | Fail evidence |
| --- | --- | --- | --- |
| First 15 minutes | Install app and WFF face, grant mic/health permissions, select ClawHark face, enable recorder | Face has time, app-backed HR or explicit HR diagnostic, visible battery, 3-4 Drive/Agent lines, unsilenced MIC | Face is app-only/local filler, battery is hidden, HR is `0` without useful reason, or MIC is absent |
| First hour | Leave the face selected through screen-on, screen-off, and normal idle | `health_latest.json` remains fresh or explicitly diagnostic, chunks rotate, Drive/Agent center is current | Health freshness stalls, Drive lines freeze, pending chunks grow, or recorder state lies about mic |
| First 6 hours | Use the watch normally with the recorder enabled | Battery drain is explainable, mic stays healthy, HR/Drive/health update after interactions | Battery looks good only because face/health/upload/mic stopped working |
| Overnight | Wear or idle in a realistic sleep/charging pattern | Recorder and health recover after doze/AOD/charger transitions; no stale accepted HRV/HR carryover | Dual-engine or power policy silently stops capture or returns stale health |
| 12-24 hours | Run the intended daily-driver scenario | Drain percent per hour is acceptable for the user's day, backlog is bounded, Drive uploads recover | Drain is too high for the wearing window or low drain correlates with hidden silence/staleness |
| 24-48 hours | Repeat after reboot/package update | Same L3 evidence survives reinstall/reboot/update | Mic re-arm, permissions, WFF selection, HR, or Drive freshness regress |

The purchase is successful only when the artifact packet answers the original question. A Samsung watch can pass HRV research and still not be the primary recorder. A Xiaomi or OPPO watch can pass battery research and still not be an HRV recommendation. A companion source can improve Agent and still be barred from live watchface takeovers.

### Return-Window Go/No-Go

Use this before keeping a new watch past its return window. The decision should be mechanical: keep the watch only if it answered the one ClawHark question it was bought to answer, with artifacts from the exact unit.

| Bought to answer | Keep it only if | Return or demote if |
| --- | --- | --- |
| Pixel replacement | It reaches L3: app and WFF installed, selected face shows time/app HR/battery/3-4 Drive lines, recorder has an unsilenced MIC session, health latest is fresh or diagnostic, and Drive health JSONL uploads | It is only better on specs, HR is `0` or source-less, battery is hidden, Drive center is local/stale, or mic health needs repeated manual recovery |
| Live HRV/stress | It reaches L3 first, then L4 with raw beat, Samsung IBI, or raw PPG samples producing accepted RMSSD/SDNN/pNN50 plus rejected-window diagnostics while the mic remains active | The only evidence is a vendor stress/HRV/readiness screen, the SDK permission cannot be granted, IBI/PPG is too sparse/noisy, or the sensor stream breaks mic/face/battery behavior |
| Continuous mic battery | It reaches L3 and then a 12-24h L5 run with materially better drain while chunks rotate, MIC is unsilenced, HR/Drive/health stay fresh, and backlog remains bounded | Battery looks good because Wear OS was parked, MIC was silenced, WFF/Drive/Health Services went stale, or uploads stopped |
| Companion recovery | It imports source-timestamped, provenance-tagged recovery/HRV data with measured latency and a rule that stale companion data cannot interrupt live watchface state | Data lacks sample timestamps, arrives too late for the intended use, mixes RMSSD/SDNN semantics, or is treated as current wrist stress |
| Separate platform | A scoped new product exists for watchOS, Garmin, or another runtime with its own recorder, face, permissions, upload path, and HRV semantics | The purchase is expected to run this Wear OS app, WFF face, Android foreground recorder, or Health Services bridge |

If the return-window packet is incomplete, the watch can still be kept as a lab device, but it should stay in the lower support lane. Do not call it primary supported, HRV supported, or battery-proven until the missing artifact exists.

## Failure-Mode Buying Matrix

This table is the practical "will this watch make ClawHark better?" check. It starts from the failure a user is trying to remove, not from the vendor's best marketing claim.

| User pain or missing feature | Best device lane to test | Why that lane is the right experiment | Evidence that passes | Evidence that rejects |
| --- | --- | --- | --- | --- |
| Watchface HR is stale, `0 bpm`, or source-missing too often | Pixel Watch 3 first, Pixel Watch 4 45mm next | Google/Pixels are the production runtime baseline and should expose the cleanest Health Services behavior for ClawHark | Fresh `heart_rate_bpm`, nonblank `heart_rate_source`, aligned WFF HR text, and clear availability/rejection fields when no current BPM is usable | HR value without source, HR stuck at `0`, no useful `heart_rate_availability_*`, or WFF HR that disagrees with `health_latest.json` |
| Live stress needs better HRV evidence | Samsung Galaxy Watch Ultra, Watch8/Classic, or Watch5 Pro | Samsung is the only mainstream Wear OS lane in this pass with public IBI/raw PPG developer documentation; Watch5 Pro is the affordable IBI/RMSSD route and Watch8 is the EDA/MF-BIA route | L3 recorder/face proof plus Samsung permission grant, `HEART_RATE_CONTINUOUS` IBI, optional `PPG_CONTINUOUS`, accepted RMSSD/SDNN/pNN50, Watch8 `eda_*` if available, and rejection diagnostics | Samsung Health stress/Energy Score/ECG screenshots without SDK samples, or IBI/raw PPG that breaks mic, battery, or quality gates |
| Continuous microphone kills battery | Xiaomi Watch 5 first; OPPO Watch X3 / OnePlus Watch 4 next | These have the strongest official Wear OS battery priors, but only as experiments | 12-24h run with `mic_hardware_active=true`, `mic_silenced_by_system=false`, fresh HR/Drive/health batches, and no growing backlog | Great battery life only because MIC is silenced, Wear OS is parked, WFF lines are stale, Health Services is starved, or Drive upload stops |
| Watchface center should show Agent/Drive context reliably | Pixel first, then any battery experiment that passed L3 | ClawHark's main surface is the WFF face, so Drive-backed 3-4 line freshness is a primary support gate | Face screenshot shows time, app-backed HR, visible battery, and 3-4 current Drive/Agent lines without opening the app | Local placeholder copy, old Agent lines, missing battery, app-only status, or face update throttled by vendor power mode |
| Long-term recovery or sports context is missing | Garmin, Polar, Suunto, COROS, Oura, WHOOP, Fitbit/Health Connect companion imports | These can improve Agent context without replacing the recorder watch | Imported record has source timestamp, import timestamp, metric semantics, latency, and a rule that it cannot interrupt live face state when stale | Cloud/export data arrives without provenance/latency, or a delayed recovery score is treated as current wrist stress |
| User wants Apple Watch because the hardware is strong | Separate future watchOS/iOS product only | The current app, WFF face, Health Services path, and Android foreground microphone assumptions do not run on watchOS | Explicit product decision with HealthKit SDNN semantics and a new recorder/upload architecture | Buying Apple hardware for this repo and expecting the Wear OS app to run |

The battery rows are intentionally strict. ClawHark records audio continuously, so "low drain" is not a success unless the local chunks, MIC session, face, health latest, and Drive/Agent loop all keep moving.

## Stress API Reality Matrix

Consumer stress features are useful clues, not ClawHark evidence. Treat every stress or recovery claim by asking which data path ClawHark can actually read.

| Ecosystem | Consumer-facing claim | Developer-accessible path that matters | ClawHark status |
| --- | --- | --- | --- |
| Google Pixel/Fitbit | HRV, body response, cEDA, readiness, ECG, sleep | Health Services HR/daily metrics today; Android `Sensor.TYPE_HEART_BEAT` only if the exact watch emits beat events | Production HR path, HRV unavailable unless raw beat events appear in artifacts |
| Samsung Health | Stress, Energy Score, ECG, body composition, vascular or wellness labels | Samsung Health Sensor SDK `HEART_RATE_CONTINUOUS` IBI and optional `PPG_CONTINUOUS` raw PPG after permissions; exact phone/watch pairing must be recorded because some Samsung consumer health features are Samsung-phone-only | Best live HRV/stress research lane after L3 recorder/face passes |
| Xiaomi/Mi Fitness | All-day stress, health assessment, PPG/EMG hardware labels | No public Xiaomi live IBI/raw PPG/stress developer API found in this pass | Battery experiment only; use Health Services HR/movement until a real API is proven |
| OPPO/OnePlus/OHealth | Mind/body, 60s wellness, HRV-like insights, ECG in selected markets | No public OPPO/OnePlus live IBI/raw PPG/stress developer API found in this pass | Battery experiment only; consumer labels cannot drive live watchface stress |
| Garmin | Body Battery, stress, HRV status, training readiness | Garmin Health SDK/API streams and logs HR, stress, enhanced beat-to-beat intervals, and battery for approved integrations | Strong companion or separate integration, not the Wear OS recorder |
| Oura | Readiness, sleep, night HRV | Oura cloud API after ring sync | Companion overnight context only |
| WHOOP | Recovery, strain, RMSSD HRV, RHR | WHOOP API recovery records after sync | Companion recovery context only |
| Apple HealthKit | HRV, training load, vitals | watchOS/HealthKit SDNN in a different runtime | Out of scope for this repo unless a new product is built |

## Official Source Evidence Ledger

Checked on 2026-05-24 for Samsung Health Sensor SDK facts and on 2026-05-21 for the broader device list. This ledger records the current primary-source facts that drive the support matrix. It is intentionally not a support certification: each row still needs the ClawHark evidence packet before a device can move up a support level.

| Device or source | Official source evidence rechecked | What ClawHark can infer | What ClawHark still must prove |
| --- | --- | --- | --- |
| Pixel Watch 3 45 mm | Google lists Wear OS 5.0, built-in microphone/speaker, 420 mAh typical battery, up to 24h AOD / 36h Battery Saver, multi-path optical HR, ECG-compatible electrical sensors, cEDA, skin temperature, SpO2, and motion sensors. Source: <https://store.google.com/us/product/pixel_watch_3_specs?hl=us> | This remains the required acceptance target for the current Wear OS app, WFF face, microphone recorder, Health Services HR/daily metrics, and Drive/Agent loop. | After every install: no stale package, app + face versions aligned, app-backed HR not stuck at 0, visible battery, 3-4 Drive lines, unsilenced MIC session, health JSONL upload, and explicit HRV availability/rejection. |
| Pixel Watch 4 45 mm | Google lists Wear OS 6.0, integrated microphone/speaker, Snapdragon W5 Gen 2 plus Cortex-M55, 455 mAh typical battery, up to 40h AOD / 72h Battery Saver, and the same Pixel/Fitbit sensor family. Source: <https://store.google.com/product/pixel_watch_4_specs?hl=en-US> | Best Google-first daily-driver upgrade candidate because the runtime path is closest to Pixel Watch 3 with better official battery headroom. | Full Pixel Watch 3 L3 proof plus a direct 12-24h ClawHark drain comparison. No raw beat/IBI promotion until `raw_heart_beat_sensor_available=true` and accepted RMSSD appear in ClawHark artifacts. |
| Android Health Services baseline | Android documents Health Services as the Wear OS API for health/fitness sensors and notes passive monitoring can batch MCU-stored data at device-dependent intervals; required passive data includes `HEART_RATE_BPM`. Sources: <https://developer.android.com/health-and-fitness/health-services>, <https://developer.android.com/health-and-fitness/health-services/compatibility> | Health Services is the portable path for HR, steps, distance, calories, activity, and exercise context across Wear OS candidates. | Device-specific cadence and availability reasons must be measured; batching means ClawHark cannot assume per-second HR or exact passive timing. |
| Android microphone service policy | Android documents foreground-service microphone type requirements and while-in-use restrictions: a background-started foreground service cannot be trusted to access microphone resources unless an exemption applies. Sources: <https://developer.android.com/develop/background-work/services/fgs/service-types>, <https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start> | A watchface can keep ensuring the recorder service, but ClawHark still needs a user-visible re-arm path and explicit mic truth in bridge/status. | Every device must prove an unsilenced `pack:ai.etti.clawhark` MIC session through bridge fields and `dumpsys audio`; service-running state is not enough. |
| Samsung Galaxy Watch Ultra / Watch8 / Watch5 Pro | Samsung docs show Galaxy Watch4+ Wear OS support for Samsung Health Sensor SDK; the current overview labels the SDK download v1.4.1, the app-module guide imports `samsung-health-sensor-api.aar`, continuous heart-rate includes IBI at 1 Hz, `ValueKey.HeartRateSet` exposes `HEART_RATE`, `HEART_RATE_STATUS`, `IBI_LIST`, and `IBI_STATUS_LIST`, raw PPG continuous includes green/IR/red at 25 Hz, and PPG/advanced trackers need Samsung additional health-data permission on Android 16+ targets. Samsung's developer-mode guide means unregistered debug APKs can hit `SDK_POLICY_ERROR` until Samsung Health Platform developer mode or Samsung approval/signature registration is in place. `HealthTrackerException` documents Platform install/update error codes and a resolution flag, which ClawHark maps to `samsung_health_connection_error_*` fields. Samsung's Watch5 Pro launch specs list Wear OS powered by Samsung, BioActive optical/electrical/BIA sensors, and a 590 mAh battery class. Samsung's phone compatibility page says non-Samsung Android phones can connect to Galaxy watches but some features are limited, and Samsung Health Monitor ECG/IHRN/sleep apnea features are Samsung-phone-only. Sources: <https://developer.samsung.com/health/sensor/overview.html>, <https://developer.samsung.com/health/sensor/guide/app-module.html>, <https://developer.samsung.com/health/sensor/guide/data-specifications.html>, <https://developer.samsung.com/health/sensor/guide/permission-request.html>, <https://developer.samsung.com/health/sensor/guide/developer-mode.html>, <https://developer.samsung.com/health/sensor/api-reference/com/samsung/android/service/health/tracking/data/HealthTrackerType.html>, <https://developer.samsung.com/health/sensor/api-reference/com/samsung/android/service/health/tracking/data/ValueKey.HeartRateSet.html>, <https://developer.samsung.com/health/sensor/api-reference/com/samsung/android/service/health/tracking/HealthTrackerException.html>, <https://news.samsung.com/global/samsung-leads-holistic-health-innovation-with-galaxy-watch5-and-galaxy-watch5-pro>, <https://www.samsung.com/us/support/answer/ANS10004668/> | Samsung is the best mainstream Wear OS live-HRV/stress research lane. Watch5 Pro is the affordable IBI/RMSSD route; Watch8/Classic is the current-sensor route with EDA/MF-BIA relevance; Ultra is the largest Samsung battery route. A Samsung phone is the safest pairing for the first SDK audit; a Pixel/non-Samsung phone can be tested only if the exact pairing is captured. | L3 first: app, WFF, Drive center, Health Services, and unsilenced MIC. Then L4: SDK permission, Samsung Health Platform developer mode or approval for unregistered debug builds, phone/watch pairing, IBI/raw PPG samples, accepted RMSSD/SDNN/pNN50, rejection diagnostics, optional Watch8 `eda_*`, structured Samsung Health Platform connection diagnostics, and battery under mic + SDK load. |
| Samsung battery priors | Samsung lists Galaxy Watch Ultra at 590 mAh with up to 60h AOD / 100h Power Saving; Watch8 44 mm at 435 mAh and Watch8 Classic at 445 mAh class with up to 30h AOD. Sources: <https://www.samsung.com/us/watches/galaxy-watch-ultra/>, <https://www.samsung.com/us/watches/galaxy-watch8/>, <https://www.samsung.com/us/watches/compare/> | Ultra is the Samsung HRV lab default when size is acceptable; Watch8 44 mm or Classic are smaller daily-wear lab options. | Vendor battery claims do not include ClawHark's continuous microphone plus Health Services plus Drive plus optional Samsung SDK stream. |
| Xiaomi Watch 5 | Xiaomi global pages list Wear OS by Google, Snapdragon W5 Gen 1 plus BES2800BP dual-chip architecture, 930 mAh nominal battery, 6-day smart mode, 4-day AOD smart mode, 18-day saver mode, 2 GB RAM / 32 GB storage, microphone/speaker support, PPG sensor, EMG sensor, dual-band GNSS, and all-day HR/stress monitoring. Sources: <https://www.mi.com/global/product/xiaomi-watch-5/?skupanel=1>, <https://www.mi.com/ae-en/product/xiaomi-watch-5/specs/> | This is now the largest official Wear OS battery prior in the matrix, but it is still a battery experiment, not an HRV recommendation. | Prove the exact regional SKU runs global Wear OS/GMS, installs the WFF face, keeps an unsilenced ClawHark MIC session, refreshes Drive/Agent and Health Services under screen-off/AOD/overnight conditions, and does not hide stale data behind long battery life. No public Xiaomi live IBI/raw PPG API was found in this pass. |
| OPPO Watch X3 / OnePlus Watch 4 | OPPO lists Watch X3 with Wear OS 6, Google Play/Wallet/Maps, 646 mAh typical battery, Snapdragon W5 plus BES2800BP, 2 GB RAM / 32 GB storage, optical HR/SpO2/wrist temperature, dual-band GNSS, up to 5 days smart / 3 days heavy / 16 days saver; OnePlus Watch 4 lists Snapdragon W5 + BES2800 and 5-day smart / 16-day saver class, but region, retail availability, release timing, and exact OHealth behavior must be checked before buying. Sources: <https://www.oppo.com/en/accessories/watch-x3/specs/>, <https://www.oppo.com/en/newsroom/press/oppo-launches-watch-x3/>, <https://www.oneplus.com/global/oneplus-watch-4> | This remains a high-priority Wear OS battery experiment, not an HRV recommendation. | Prove dual-engine behavior does not park Wear OS, silence the mic, stale the WFF center, starve Health Services, delay Drive, or hide a growing backlog. No public OPPO/OnePlus live IBI/raw PPG API was found in this pass. |
| OnePlus Watch 3 46 mm / 43 mm | OnePlus lists Watch 3 46 mm with Wear OS by Google, Google Play, 5-day Smart Mode, 3-day heavy-use, 16-day power saver, and dual-engine Snapdragon W5 + BES2800 behavior; OnePlus lists Watch 3 43 mm with Wear OS 5, Google Play/Wallet, and up to 60 hours Smart Mode. Sources: <https://www.oneplus.com/us/oneplus-watch-3>, <https://www.oneplus.com/us/oneplus-watch-3-43mm> | These are useful older or small-case battery/UI samples when already owned or discounted, but they are no longer first new purchases. | Exact size/SKU proof matters. The 43 mm model should not inherit the 46 mm battery assumption, and neither size should be promoted for HRV unless ClawHark captures a public developer IBI/raw PPG/beat path that was not found in this pass. |
| Mobvoi TicWatch Atlas | Mobvoi lists TicWatch Atlas with Wear OS 4, integrated mic/speaker, Snapdragon W5+ Gen 1, 2 GB RAM / 32 GB storage, dual display, 628 mAh typical battery, up to 90 hours Smart Mode, up to 45 days Essential Mode, PPG/SpO2/skin-temperature sensors, and Android 8+ companion compatibility. Source: <https://www.mobvoi.com/us/pages/ticwatchatlas> | This is a secondary endurance and compatibility sample, not a first purchase. | Prove WFF install, Google Play/Health Services behavior, unsilenced mic, Drive/Agent center refresh, and measured drain. No public Mobvoi live IBI/raw PPG developer path was found in this pass. |
| Garmin | Garmin Health SDK documents real-time streams and logging for heart rate, stress, device battery, accelerometer, and enhanced beat-to-beat intervals. Source: <https://developer.garmin.com/health-sdk/overview/> | Garmin can be a strong Agent recovery/research companion or a separate integration product. | It is not the ClawHark Wear OS recorder/watchface runtime and cannot replace the primary watch. |
| Polar / Suunto / COROS | Polar AccessLink documents continuous heart-rate records and training-session HR/RR fields after sync; Suunto API pages document workout FIT access and 24/7 steps/energy/continuous-HR/sleep/recovery data; COROS documents consumer HRV and wellness-check HRV/stress on supported watches. Sources: <https://www.polar.com/accesslink-api/>, <https://apizone.suunto.com/>, <https://apizone.suunto.com/apis>, <https://support.coros.com/hc/en-us/articles/360058469472-Heart-Rate-Variability-HRV>, <https://support.coros.com/hc/en-us/articles/22933466501012-Wellness-Check> | These can be useful Agent companion or research inputs if imported with provenance. | They are not Wear OS recorder watches for this repo. ClawHark still needs source timestamps, import timestamps, sample age, metric semantics, and a stale-data rule before using their data. |
| Amazfit / Zepp OS / Huawei | Zepp OS developer docs describe a separate Zepp OS runtime for Amazfit watch faces and mini programs; Huawei Health Kit documents a separate HMS/HarmonyOS health ecosystem with APIs for Huawei and partner health data. Sources: <https://docs.zepp.com/docs/intro/>, <https://docs.zepp.com/docs/v2/reference/related-resources/device-list/>, <https://developer.huawei.com/consumer/en/hms/huaweihealth/> | These ecosystems may become separate-platform or companion research projects. | They cannot run the current Wear OS app, WFF face, Android foreground microphone service, AndroidX Health Services bridge, or existing Drive/watchface loop without a separate product implementation. |
| Health Connect RMSSD | AndroidX Health Connect documents `HeartRateVariabilityRmssdRecord` with event time, metadata, and a valid RMSSD range of 1-200 ms. Source: <https://developer.android.com/reference/androidx/health/connect/client/records/HeartRateVariabilityRmssdRecord> | Health Connect can provide source-tagged recovery context after vendor sync. | It is a record store, not the live Wear OS Health Services sensor contract; Agent must measure source timestamp, import timestamp, latency, source package, and RMSSD semantics before using it. |
| Oura Ring 4 | Oura documents 5-8 days Ring 4 battery under its stated test assumptions and Oura API access through its cloud API. Sources: <https://support.ouraring.com/hc/en-us/articles/35694051065235-Oura-Ring-4-Battery-Life>, <https://cloud.ouraring.com/docs/> | Useful overnight recovery context and longer-horizon HRV for Agent. | Import latency, source timestamp, metric semantics, and freshness gates. It cannot run the recorder or live face. |
| WHOOP 5.0/MG | WHOOP support lists 14-day estimated battery for WHOOP 5.0 and MG with Basic Charger or Wireless PowerPack, and WHOOP API scopes include recovery data with heart-rate variability and resting heart rate. Sources: <https://support.whoop.com/s/article/Battery-Pack-and-Charging-Common-Questions>, <https://developer.whoop.com/api/> | Useful companion recovery source when API/provenance work exists. | No Wear OS runtime, no microphone recorder, no ClawHark face. Treat as delayed context only with source/import timestamps. |
| Apple Watch Ultra 3 | Apple lists watchOS, three microphones, optical/electrical heart sensors, up to 42h normal / 72h Low Power Mode, and HealthKit HRV as SDNN rather than RMSSD. Sources: <https://www.apple.com/apple-watch-ultra-3/specs/>, <https://developer.apple.com/documentation/healthkit/hkquantitytypeidentifier/heartratevariabilitysdnn> | Useful benchmark hardware, not a ClawHark Wear OS device. | Separate watchOS/iOS product, different Drive/upload design, and SDNN-to-RMSSD semantics decision. Do not buy for this repo. |

Buying implication: specs can only create a test priority. A device becomes "primary supported" only after its exact SKU, firmware, region, paired phone, companion app, app package, WFF package, microphone session, HR/daily metrics, Drive/Agent center, health JSONL, and battery run are captured in the evidence packet.

## Buyer Trap Notes

Use these notes before buying or returning hardware. They are the practical interpretation of the source ledger for users who want a watch that works for ClawHark instead of a watch that only looks strong on a spec sheet.

| Marketing signal | Why it sounds good | ClawHark trap | Buying decision |
| --- | --- | --- | --- |
| "Has stress, readiness, body response, or Energy Score" | The vendor app may show polished stress/recovery UI | Consumer labels do not prove a third-party, timestamped, developer-readable beat/IBI/raw-PPG stream | Buy Samsung for SDK IBI/raw PPG research; treat Pixel/Fitbit, Mi Fitness, OHealth, Oura, WHOOP, and Garmin consumer scores as companion context until provenance and latency are proven |
| "Huge battery" | Xiaomi Watch 5, OPPO Watch X3, OnePlus Watch 4, and TicWatch-class devices can advertise far longer battery than Pixel | Long battery may come from an RTOS/low-power mode that parks Wear OS work, stalls WFF/Drive refresh, batches Health Services, or silences the microphone | Buy these only for an L5 battery lab; reject the result if the mic, face, HR, Drive, or upload loop stopped |
| "Wear OS by Google" | The app and WFF face are plausible | Regional SKU, firmware, companion app, and Google Play availability can differ, especially for Xiaomi/OPPO/OnePlus | Record exact SKU/region/firmware before interpreting test results; do not transfer support status between regional variants |
| "Works with Android" | A non-Samsung phone may pair and run Play Store watch apps | Galaxy watches can limit Samsung-only health features, and Samsung SDK behavior still has to be proven on the exact paired phone/watch/signing setup | For Samsung HRV buys, record phone model, companion apps, SDK permission screens, and tracker output before the return window closes; use a Samsung phone for the first serious SDK audit if possible |
| "Has microphone and foreground service support" | The recorder can probably start | Android can show service state while the hardware MIC session is missing or silenced after background starts, package replacement, reboot, or power policy changes | Require visible mic privacy state where available plus `dumpsys audio` showing an unsilenced `pack:ai.etti.clawhark` MIC session |
| "Has HRV" | HRV is useful for stress and recovery | RMSSD, SDNN, proprietary scores, sleep-only aggregates, and current beat-to-beat data are different signals | ClawHark live takeovers need accepted RMSSD from raw heartbeat, IBI, or raw PPG with timestamp, quality, and rejection diagnostics; companion HRV must stay age-tagged |
| "Small case is more comfortable" | 40-43 mm watches may fit better | Smaller batteries have less margin for continuous microphone plus WFF plus Health Services plus Drive | Treat small watches as separate drain tests; do not inherit a 45/46/49 mm support result |
| "Power saver lasts days or weeks" | The vendor claim is impressive | Power saver may intentionally disable the exact app, face, network, or sensor behavior ClawHark needs | Only count drain measured in the intended real-world ClawHark mode with recorder enabled, WFF selected, Drive syncing, and Health Services fresh |

## Buyer Decision Map

This is the supported-device answer in plain terms. "Supported" always means ClawHark proof on the exact watch, not generic Wear OS compatibility or a consumer health feature.

| Buyer question | Current answer | What the watch is allowed to prove | Evidence that changes status |
| --- | --- | --- | --- |
| Which watch can I rely on for ClawHark now? | Pixel Watch 3 45mm | Shipping correctness for app, WFF face, microphone, HR, Drive/Agent center, and health upload | L3 packet after each install: face screenshot, unsilenced MIC, fresh HR/diagnostics, battery, Drive center lines, health JSONL |
| What should replace Pixel Watch 3 if I buy a daily watch? | Pixel Watch 4 45mm | Lower-risk Google runtime and better official battery headroom | It must pass the same L3 packet, then show equal or better 12-24h ClawHark drain |
| What should I buy to make HRV/stress much better? | Samsung Galaxy Watch Ultra first, Watch8 Classic or Watch8 44mm when EDA/MF-BIA matters, Watch5 Pro when price matters | Public Wear OS vendor IBI/raw PPG feasibility | L3 first, then Samsung SDK permission plus accepted RMSSD/SDNN/pNN50 from real IBI/raw PPG with quality/rejection diagnostics; Watch8 may also add `eda_*` |
| What should I buy to test all-day microphone battery? | Xiaomi Watch 5 first; OPPO Watch X3 or OnePlus Watch 4 next | Large dual-chip Wear OS battery under continuous MIC, WFF, Health Services, and Drive load | L3 plus 12-24h drain with no silenced mic, no stale face, no Health Services starvation, and no Drive backlog |
| What if I already own OnePlus Watch 3, TicWatch, Xiaomi, or old Wear OS? | Test as compatibility or endurance sample | Vendor quirks, graceful fallbacks, and cheap regression coverage | L1-L3 smoke only unless it produces better measured ClawHark battery without breaking mic/face/HR |
| What if I already wear Garmin, Polar, Suunto, COROS, Oura, WHOOP, Fitbit, Amazfit, Huawei, or Apple Watch? | Keep it as companion context or separate-platform research, not the recorder | Recovery summaries, longer-horizon baselines, sports context, and delayed HRV context for Agent | Source timestamp, import timestamp, metric semantics, and latency caps; no live face interruption until proven current |

The detailed run cards live in [Watch Support and Hardware Choice](WATCH_SUPPORT.md#device-test-run-cards). Use those cards before changing this table or recommending a purchase.

## Support Labels

| Label | Meaning | Minimum ClawHark proof |
| --- | --- | --- |
| Primary supported | Can be trusted as the main ClawHark watch on that exact model, firmware, region, and paired phone | App and WFF install, face selected, unsilenced ClawHark MIC, fresh app-backed HR or clear HR diagnostics, visible battery, 3-4 Drive-backed center lines, health JSONL upload |
| Candidate upgrade | Likely to become a good primary device, but not promoted yet | Same proof as primary supported, plus direct comparison against the current baseline |
| HRV research candidate | Has a credible live beat/IBI/raw PPG developer path | Primary support first, then accepted RMSSD/SDNN/pNN50 with quality, timestamps, rejection diagnostics, and no stale carryover |
| Battery experiment | Has strong official battery priors but no proven live HRV path | Primary support first, then 12-24h ClawHark drain with healthy mic, HR, WFF, Drive, and uploads |
| Compatibility sample | Useful for regression and vendor behavior checks | L1-L3 smoke evidence only |
| Companion context | Useful data source for Agent, not the recorder watch | Source timestamp, provenance, latency, and a rule that it cannot interrupt live face state until proven current |
| Out of scope | Needs a different app/runtime/product | Separate project decision |

Use explicit failures. Write "L2 only: mic silenced after background ensure", "L3 only: no raw beat/IBI path", "battery lab only: dual-engine delayed Drive refresh", or "companion only: RMSSD arrives after sleep sync".

## Current Support Matrix

| Device or family | Current ClawHark status | Runtime and watchface | Microphone battery outlook | HR and movement | HRV/stress API reality | Buy verdict |
| --- | --- | --- | --- | --- | --- | --- |
| Pixel Watch 3 45mm | Primary baseline after each install passes L3 | Required target for current app and WFF face | Moderate 420 mAh class; known path but must verify visible mic indicator and `dumpsys audio` after install/reboot | Health Services HR and daily metrics are the baseline | Treat as HR-only unless Android raw heartbeat events actually appear in ClawHark artifacts | Keep perfect first |
| Pixel Watch 3 41mm | Supported baseline, battery-limited | Same software path | Smaller 307 mAh class gives less recorder margin | Same as 45mm | Same HRV limitation | Use only when size matters |
| Pixel Watch 4 45mm | Best Google candidate | Expected closest Pixel upgrade; Wear OS 6 and integrated mic | Best Google prior: 455 mAh, up to 40h AOD / 72h Battery Saver | Expected Health Services baseline | No public proof of third-party raw beat/IBI | First production-style upgrade to test |
| Pixel Watch 4 41mm | Google candidate, battery-limited | Same Google path | 325 mAh, up to 30h AOD / 48h Battery Saver | Expected Health Services baseline | Same unknown raw beat status | Buy only for small-size validation |
| Samsung Galaxy Watch Ultra | Best HRV/stress lab | Wear OS powered by Samsung, plausible WFF/app path | Strong 590 mAh class, but mic plus SDK must be measured together | Health Services plus Samsung stack expected | Best public Wear OS path: Samsung Health Sensor SDK IBI and raw PPG | Buy when the question is live HRV |
| Samsung Watch8 Classic / Watch8 44mm | Mainstream Samsung HRV lab | Current Samsung Wear OS line | 445 mAh Classic or 435 mAh 44mm class, less headroom than Ultra | Health Services plus Samsung stack expected | Same SDK route; Watch8 generation matters for EDA/MF-BIA docs | Buy if Ultra is too large |
| Samsung Watch8 40mm | Small Samsung HRV lab only | Same current Samsung stack | 325 mAh class is a continuous-mic liability | Health Services plus Samsung stack expected | Same SDK route, but less battery for mic plus SDK | Buy only when size matters more than battery margin |
| Samsung Watch5 Pro | Affordable Samsung HRV lab | Galaxy Watch4+ Wear OS powered by Samsung path | Strong official 590 mAh class, but used/refurb battery health varies | Health Services plus Samsung stack expected | Direct SensorManager `com.samsung.sensor.hr_raw` packed raw counts are observable as diagnostics, but live HRV still requires Samsung SDK IBI/raw PPG or another beat-timing path; no Watch8 EDA/MF-BIA expectation | Best budget choice if choosing between Watch5 Pro and Watch8 for IBI-only work |
| Samsung Watch4-7 family | Borrowed/used SDK proof | Samsung SDK compatibility begins at Watch4+ | Battery and update state vary by generation | Useful for API discovery | Can test IBI/raw PPG cheaply | Borrow or buy used only for SDK work |
| Xiaomi Watch 5 | Battery experiment only | Wear OS by Google on global SKUs, exact region/SKU matters | Strongest official battery prior found: 930 mAh, 6-day smart / 4-day AOD / 18-day saver claims | Health Services likely, must prove cadence | No public Xiaomi live IBI/raw PPG API found | Best raw battery-prior purchase if global Wear OS/GMS SKU is available |
| OPPO Watch X3 | Battery experiment only | Wear OS 6 class with Google Play | Excellent prior: 646 mAh, 5-day smart / 3-day heavy / 16-day saver claims | Health Services likely, must prove cadence | No public OPPO/OHealth live IBI/raw PPG API found | Best battery-lab purchase |
| OnePlus Watch 4 | Battery experiment only | Wear OS 6 class, exact region/SKU matters | Same 5-day smart / 16-day saver class and dual-engine architecture | Health Services likely, must prove cadence | No public OnePlus live IBI/raw PPG API found | Buy only for battery testing |
| OnePlus Watch 3 46mm | Older battery experiment | Wear OS 5 | 631 mAh / 5-day smart-mode class, dual-engine risk | Health Services likely, must prove cadence | Consumer 360 Mind and Body is not a developer HRV API | Test if already owned or cheap |
| OnePlus Watch 3 43mm | Small-case older battery/UI experiment | Wear OS 5 class with Google Play/Wallet | Up to 60h Smart Mode, so do not inherit 46mm endurance | Health Services likely, must prove cadence | Consumer 360 Mind and Body is not a developer HRV API | Use only for small-case UI/battery comparison |
| TicWatch Atlas / Pro 5 Enduro | Secondary endurance sample | Wear OS runtime, WFF likely but must prove | Large battery and dual-display prior, weaker update confidence | Health Services likely | No strong public live IBI/raw PPG developer path found | Borrow after higher-priority tests |
| Xiaomi Watch 2 Pro / legacy Wear OS | Compatibility sample | Wear OS path plausible | Older battery/update state weakens buying case | Health Services likely | No strong public live HRV path found | Do not buy first |
| Garmin | Companion only | Cannot run current Wear OS app/WFF | Excellent device battery, irrelevant to ClawHark recorder | Garmin SDK/API, not Android Health Services | Strong BBI/stress SDK for a separate integration | Use for Agent recovery/research context |
| Polar / Suunto / COROS | Companion only | Cannot run current Wear OS app/WFF | Sports-watch battery is irrelevant to ClawHark recorder | Vendor API or export path, not Android Health Services | Useful delayed HR/training/HRV context where accessible | Import with timestamps and latency only |
| Amazfit / Zepp / Huawei | Separate ecosystem only | Zepp OS or HMS/HarmonyOS path, not Wear OS WFF | Long battery does not prove ClawHark mic capture | Vendor ecosystem APIs, not current Health Services bridge | Consumer stress/HRV can only inspire future imports | Do not buy as the recorder watch |
| Oura Ring 4 | Companion only | No watchface/runtime | 5-8 day ring battery, no microphone | Cloud/API after sync | Strong overnight recovery context, not live face state | Use for Agent summaries |
| WHOOP 5.0/MG | Companion only | No watchface/runtime | 14-day official band estimate, no microphone | Cloud/API after sync | Recovery API includes RMSSD HRV/RHR after sync | Use for recovery context |
| Fitbit-only / Health Connect | Companion only | No current ClawHark runtime unless on Pixel Watch | Varies | Post-hoc records | RMSSD can exist in Health Connect, but it is not live Health Services | Context only |
| Apple Watch Ultra 3 | Out of scope | watchOS, not Wear OS | Strong hardware, wrong app/runtime | HealthKit/watchOS | HealthKit HRV is SDNN, not this live Android RMSSD path | Do not buy for this repo |

## Device-Family Proof Checklist

Use this checklist when a user is deciding whether a watch is worth buying, returning, or promoting. It translates the research matrix into field evidence. A device can have excellent health hardware and still fail ClawHark if the face, microphone, Health Services, Drive, or battery evidence is missing.

| Device family | Buying question it answers | Minimum proof packet | Promote when | Reject or demote when |
| --- | --- | --- | --- | --- |
| Pixel Watch 3 | "Is the current product healthy?" | App and WFF package versions, selected ClawHark WFF face, visible time/HR/battery/3-4 Drive lines, unsilenced MIC proof, `clawhark_status.json`, `health_latest.json`, local/Drive health JSONL, one-hour drain note | L3 stays green after install, reboot, and face-only idle; HR is app-backed and sourced; HRV is either accepted from raw beat events or explicitly unavailable | HR is `0` or source-less, battery is hidden, center copy is local filler, stale package remains installed, or recorder state says healthy while Android shows no ClawHark MIC |
| Pixel Watch 4 | "Can a Google upgrade improve daily-driver headroom?" | Same Pixel Watch 3 L3 packet plus raw heartbeat capability log and 12-24h drain comparison | It matches Pixel Watch 3 L3 and beats or clearly matches measured ClawHark drain under the same recorder/WFF/Drive/Health settings | Better official battery only appears when mic, face, Drive, or Health Services stopped doing work; raw beat access is absent and the buyer expected HRV |
| Samsung Galaxy Watch Ultra / Watch8 / Watch5 Pro | "Can ClawHark get real live HRV/stress?" | L3 recorder/face packet first, then Samsung tracker availability, permission state, `HEART_RATE_CONTINUOUS` IBI rows, optional `PPG_CONTINUOUS`, accepted RMSSD/SDNN/pNN50, rejection diagnostics, mic-plus-SDK battery run | IBI/raw PPG produces timestamped quality-gated RMSSD while the WFF face, unsilenced MIC, Health Services, and Drive remain healthy; Watch8 may also add `eda_*` context | Only Samsung Health stress/Energy/ECG screens are available; SDK permission cannot be granted; IBI is too sparse/noisy; SDK load silences mic or makes battery unacceptable |
| Xiaomi Watch 5 | "Can the biggest Wear OS battery prior extend continuous mic runtime?" | Exact global Wear OS/GMS SKU, region firmware, Mi Fitness version, L3 packet across interactive/AOD/screen-off/overnight/power-mode transitions, hourly drain with mic truth/HR age/Drive age/backlog | L3 survives all transitions and L5 drain is materially better than Pixel without hidden mic silence, stale face lines, Health Services starvation, or Drive backlog | Long battery is caused by dual-chip behavior parking Wear OS, silencing MIC, staling WFF/Drive, delaying HR, or relying on power-saver modes that stop ClawHark work |
| OPPO Watch X3 / OnePlus Watch 4 | "Can dual-engine Wear OS improve mic endurance?" | Exact region/SKU/OHealth build, Google Play/Wear OS proof, L3 packet across normal/AOD/screen-off/overnight/power transitions, hourly drain with mic truth/HR/Drive/backlog | Same as Xiaomi: continuous unsilenced mic plus fresh WFF/Health/Drive and better measured drain | Dual-engine savings starve app code, complications, Drive, Health Services, or microphone capture; consumer OHealth mind-body labels are the only HRV evidence |
| OnePlus Watch 3 / TicWatch / legacy Wear OS | "Can cheap or owned hardware reveal a vendor quirk?" | L1-L3 smoke packet, OS/update state, battery note, exact model/size/firmware | It exposes a useful compatibility behavior or cheap endurance result without taking time away from Pixel/Samsung/battery-lab priorities | It fails L1-L3, relies on old software, or its battery result depends on modes that stop ClawHark |
| Garmin / Oura / WHOOP / Fitbit / Health Connect | "Can Agent get better recovery context?" | Source name, source sample timestamp, import timestamp, metric semantics, sync latency, API scope, freshness cap | Companion records improve summaries/baselines without interrupting live watchface state; stale records are visibly age-tagged | Delayed recovery is treated as current wrist stress, timestamps are missing, RMSSD/SDNN semantics are unclear, or API access depends on an unsupported account/subscription state |
| Apple Watch | "Should this become a different product?" | Product decision note for watchOS app, iOS companion, HealthKit permissions, upload path, and SDNN/RMSSD semantics | A separate watchOS/iOS project is explicitly funded and scoped | Anyone expects this Wear OS app, WFF face, Android foreground recorder, or Health Services bridge to run on Apple hardware |

Two rules override every row:

- A primary ClawHark watch must prove the main surface: time, app-backed HR, visible battery, 3-4 Drive/Agent lines, and local health takeovers on the watchface without opening the app.
- A battery result is invalid unless it is paired with microphone truth: visible privacy indicator where available, `mic_hardware_active=true`, `mic_silenced_by_system=false`, positive reads/chunk rotation, and `dumpsys audio` showing an unsilenced ClawHark `MIC` session.

## Device Family Deep Dive

### Google Pixel Watch

Pixel Watch is the product path. Pixel Watch 3 remains the acceptance target because every ClawHark behavior must work there: app install, WFF face, app-backed HR, visible battery, Drive/Agent center content, microphone re-arm, local latest files, JSONL health batches, and Drive uploads.

Pixel Watch 4 45mm is the best Google upgrade candidate because Google lists Wear OS 6, integrated mic/speaker, Snapdragon W5 Gen 2 plus Cortex-M55 co-processor, 455 mAh battery, up to 40 hours with AOD, and up to 72 hours in Battery Saver. It should be bought for runtime and battery headroom, not for guaranteed HRV.

Pixel HRV rule:

- Health Services HR is useful and expected.
- Daily movement through Health Services is useful and expected.
- Fitbit HRV, body response, cEDA, ECG, sleep, or readiness labels are consumer/companion context.
- Live ClawHark HRV requires `raw_heart_beat_sensor_available=true`, actual beat events, accepted `hrv_rmssd_ms`, quality, timestamps, and rejected-window diagnostics.
- If raw beat events are absent, `hrv_available=false` is the correct behavior.

Best Pixel purchase:

| Need | Buy or keep |
| --- | --- |
| Existing ClawHark user | Keep Pixel Watch 3 45mm working perfectly |
| New Google daily-driver test | Pixel Watch 4 45mm |
| Smallest Pixel validation | Pixel Watch 4 41mm or Pixel Watch 3 41mm, with battery caveat |
| HRV research | Do not buy Pixel only for this; buy Samsung instead |

### Samsung Galaxy Watch

Samsung is the HRV/stress research path. Samsung Health Sensor SDK is compatible with Galaxy Watch4 and later Wear OS powered by Samsung watches and publicly documents continuous heart-rate data with IBI plus raw PPG streams. That is the strongest mainstream Wear OS route found for ClawHark RMSSD work.

Samsung validation order:

1. Prove normal ClawHark L3 first: app, WFF face, Drive center, fresh HR, battery, and unsilenced MIC.
2. Prove Samsung SDK package and permission behavior on the exact watch.
3. Capture `HEART_RATE_CONTINUOUS` IBI with timestamps and quality/contact diagnostics.
4. Optionally capture `PPG_CONTINUOUS` raw green/IR/red for deeper validation, after Samsung additional health-data permission is proven.
5. Derive accepted RMSSD/SDNN/pNN50 and rejection diagnostics.
6. Run battery with mic plus Health Services plus Samsung tracker enabled.

Samsung-specific caveats:

- Consumer Samsung Health stress, Energy Score, vascular load, ECG, and body composition are not ClawHark live stress evidence.
- `HEART_RATE_CONTINUOUS` IBI is the first useful target.
- Raw `PPG_CONTINUOUS`, EDA, ECG, MF-BIA, and similar advanced trackers are permission and model gated.
- Watch8-series-or-later matters for current EDA/MF-BIA documentation.
- Ultra has the most battery headroom; Watch8 Classic and Watch8 44mm are more mainstream current-sensor daily-wear tests; Watch5 Pro is the cheaper large-battery IBI/RMSSD test when EDA/MF-BIA is not the goal.

Best Samsung purchase:

| Need | Buy or borrow |
| --- | --- |
| Highest HRV/stress chance with battery | Galaxy Watch Ultra |
| Smaller current Samsung lab | Watch8 Classic or Watch8 44mm |
| Affordable IBI/RMSSD lab | Watch5 Pro, ideally with known battery health and current firmware |
| Cheap SDK prototype | Borrowed/used Watch4+ |
| Small Samsung daily size | Watch8 40mm only if size beats battery |

### Xiaomi, OPPO, And OnePlus Dual-Engine Wear OS

Xiaomi Watch 5, OPPO Watch X3, and OnePlus Watch 4 are battery experiments. Xiaomi's current global specs list Wear OS by Google, Snapdragon W5 Gen 1 plus BES2800BP, 930 mAh, 6-day smart mode, 4-day AOD smart mode, 18-day power saver, microphone/speaker support, PPG, EMG, and dual-band GNSS. OPPO's current specs list Wear OS 6, Google Play, 646 mAh, 5-day smart mode, 3-day heavy use, 16-day power saver, Snapdragon W5 plus BES2800BP, 2 GB RAM, 32 GB storage, optical HR, SpO2, wrist temperature, and dual-band GNSS. OnePlus Watch 4 advertises the same 5-day smart / 16-day power-saver class and Snapdragon W5 plus BES2800 dual-engine story.

This is promising for microphone endurance, but risky for ClawHark because long battery depends on hybrid Wear OS/RTOS behavior. If the watch saves power by parking Wear OS, stalling WFF complications, delaying Drive, batching Health Services too aggressively, or silencing the microphone, it fails the ClawHark battery test.

Xiaomi/OPPO/OnePlus rules:

- Buy Xiaomi Watch 5, OPPO Watch X3, or OnePlus Watch 4 only to measure continuous microphone battery.
- Do not buy this family for HRV until a public developer IBI/raw PPG/stress API exists and ClawHark captures accepted samples.
- Treat Xiaomi/Mi Fitness and OHealth mind/body, HRV, ECG, vascular, stress, or wellness checks as consumer labels.
- Record exact region, SKU, firmware, companion app, and Google Play/GMS behavior before interpreting results.
- OnePlus Watch 3 is now an older owned/discounted sample, not the first new battery purchase.

Battery pass criteria:

- 12-24h run with recorder enabled.
- `mic_hardware_active=true`, `mic_silenced_by_system=false`, and `dumpsys audio` shows an unsilenced `pack:ai.etti.clawhark` MIC session.
- App-backed HR updates on the WFF face.
- Battery remains visible.
- Drive/Agent center lines refresh.
- `pending_local_chunks` and health upload backlog do not grow without recovery.

### Mobvoi, Fossil, And Legacy Wear OS

These are compatibility samples. Mobvoi TicWatch Atlas has attractive battery hardware on paper, including Wear OS, an integrated mic, 628 mAh, Snapdragon W5+ Gen 1, dual display, and long smart/essential-mode claims. Xiaomi Watch 2 Pro and older Fossil devices can be useful for regression or graceful unsupported diagnostics.

They should not be first buys because:

- Public live IBI/raw PPG developer paths are weak or absent.
- Wear OS version and update confidence are weaker.
- Battery claims may rely on modes that are not valid for a foreground mic recorder.
- Current Pixel/Samsung/Xiaomi/OPPO questions are more important.

Use only when the exact question is compatibility breadth, old-device behavior, or an extra endurance smoke test.

### Garmin, Polar, Suunto, COROS, Oura, WHOOP, Fitbit, And Health Connect

These can make Agent smarter but cannot replace the ClawHark watch.

Garmin is technically strong. Garmin Health SDK documents live streams such as heart rate, stress, accelerometer, device battery, and enhanced beat-to-beat intervals for approved integrations. It is still not Wear OS, so the current Android watch app, WFF face, and microphone recorder do not run there.

Oura Ring 4 is strong for overnight recovery and battery. It can provide useful API context after sync, but there is no live watchface or microphone.

WHOOP can provide recovery RMSSD and resting HR through API data after sync. It is companion-only because it has no Wear OS runtime or ClawHark recorder.

Fitbit and Health Connect can provide post-hoc RMSSD or recovery context. Health Connect RMSSD records include time and metadata, which is valuable for Agent, but Health Connect is not a live Health Services sensor stream.

Companion data rules:

- Always include source name, source timestamp, import timestamp, and sample age.
- Never let delayed recovery data interrupt the watchface as if it were current wrist state.
- Treat companion HRV as "longer-horizon recovery context" unless latency is proven low enough for the use case.
- Keep metric semantics visible: ClawHark live stress currently expects RMSSD from RR/IBI; Apple HealthKit HRV is SDNN.

### Polar, Suunto, COROS, Amazfit, And Huawei

These are common buying alternatives because their battery life, sports metrics, and recovery stories can be better than Wear OS. For ClawHark, they are not primary recorder watches unless a separate product is built.

Polar and Suunto are companion data candidates. Polar AccessLink exposes post-sync continuous heart-rate samples and training-session HR/RR fields; Suunto's API exposes workout FIT data and a 24/7 data API for steps, energy, continuous HR, sleep, and recovery. That can help Agent with source-tagged context, but it does not provide the current Wear OS app, WFF face, foreground microphone recorder, Health Services bridge, or Drive face loop.

COROS is a consumer-recovery candidate only. COROS documents HRV Index and Wellness Check HRV/stress on supported watches, but this pass did not find a public live API that would let ClawHark run the recorder/watchface or consume current wrist stress as live evidence. Treat COROS data as delayed context until an official API path, timestamps, and latency are proven.

Amazfit/Zepp and Huawei are separate ecosystems. Zepp OS supports Zepp watch faces and mini programs for Amazfit devices, and Huawei Health Kit is an HMS/HarmonyOS health platform. Those ecosystems may be useful future research, but they are not Android Wear OS + Watch Face Format + AndroidX Health Services targets for this repo.

Buying rule:

| Ecosystem | Useful for | Do not buy for | Promotion path |
| --- | --- | --- | --- |
| Polar | Post-sync HR/training/RR context | ClawHark recorder/watchface | Companion import with source timestamp, import timestamp, RR/RMSSD semantics, and latency |
| Suunto | Workout and 24/7 HR/recovery context | ClawHark recorder/watchface | Companion import with FIT/247 data provenance and no live-face interruption |
| COROS | Consumer HRV/stress comparison | Live ClawHark stress or microphone recording | Official API path plus timestamps/latency, otherwise companion-only |
| Amazfit / Zepp | Low-power watch ecosystem research | Wear OS app, WFF face, or Health Services support | Separate Zepp OS product or delayed companion import |
| Huawei | HMS/HarmonyOS health ecosystem research | Wear OS app, WFF face, or Health Services support | Separate Huawei integration or delayed companion import |

### Apple Watch

Apple Watch Ultra 3 is a strong wearable and a useful benchmark, but it is out of scope for this repo. It runs watchOS, not Wear OS, and would require a separate watchOS app, iOS companion, HealthKit permissions, Drive/upload design, and different HRV semantics. Apple HealthKit HRV is SDNN, while ClawHark's current live stress model uses RMSSD from raw RR/IBI.

Do not buy Apple Watch to run this codebase.

## Stress API Reality

Consumer stress and recovery labels are not enough. ClawHark needs an auditable producer, timestamp, freshness window, permission state, and quality signal.

| Signal path | Current treatment | Devices/sources | Promotion requirement |
| --- | --- | --- | --- |
| Health Services HR | Production baseline | Wear OS watches | Fresh accepted `heart_rate_bpm`, source, timestamp, availability diagnostics, visible WFF refresh |
| Health Services daily metrics | Production baseline | Wear OS watches | Steps/calories/distance support flags or explicit unavailable diagnostics, movement freshness |
| Android `Sensor.TYPE_HEART_RATE` | Fallback BPM/provenance | Wear OS watches exposing it | Accepted/rejected diagnostics that do not override better Health Services data |
| Android `Sensor.TYPE_HEART_BEAT` | Best native non-vendor HRV path | Any watch that exposes beat events | `raw_heart_beat_sensor_available=true`, real beat events, accepted RMSSD, quality, rejection diagnostics |
| Samsung SDK `HEART_RATE_CONTINUOUS` | Implemented optional ClawHark IBI path | Galaxy Watch4+, including Watch5 Pro and Watch8 | SDK AAR present, permission granted, `samsung_health_sensor_ibi` samples, accepted RMSSD/SDNN/pNN50, battery with mic |
| Samsung SDK `PPG_CONTINUOUS` | Capability-only deeper HRV/stress research | Galaxy Watch4+ where permission allows | Raw green/IR/red PPG enabled only for an explicit battery/quality experiment, quality gates, acceptable CPU/battery |
| Samsung EDA/MF-BIA | EDA logging implemented for Watch8; MF-BIA capability-only | Watch8-series-or-later per current docs | Fresh `eda_*` samples with permission/provenance, validation against HR/HRV/movement; MF-BIA tracker capability before any foreground on-demand experiment |
| Xiaomi/Mi Fitness stress | Consumer context | Xiaomi Watch 5 | Public developer API plus ClawHark samples; absent today |
| OPPO/OHealth mind-body | Consumer context | OPPO/OnePlus | Public developer API plus ClawHark samples; absent today |
| Garmin SDK/API | Companion or separate product | Garmin | Separate approved integration with timestamp/provenance |
| Polar AccessLink | Companion context | Polar | Post-sync HR/training/RR import with timestamps, latency, and no live face interruption |
| Suunto API | Companion context | Suunto | Workout/247 data import with timestamps, latency, and clear HRV/recovery semantics |
| COROS HRV/stress | Consumer context | COROS | Official developer API plus ClawHark timestamps/latency; absent from this pass |
| Zepp OS / Huawei Health Kit | Separate ecosystem | Amazfit, Huawei | Separate product or delayed import; not current Wear OS recorder support |
| Oura/WHOOP API | Companion recovery | Oura/WHOOP | Import latency and provenance gates |
| Health Connect RMSSD | Companion context | Android ecosystem | Source-tagged records and latency proof |
| Apple HealthKit HRV | Out of scope | Apple Watch | Separate watchOS/iOS product; SDNN semantics |

Face interruption rule: current local watchface takeovers can use fresh accepted HR, fresh movement/exercise context, accepted RMSSD, reliable stress model output, mic state, upload state, and low battery. Companion recovery can inform normal Agent copy, but it cannot replace live sensor evidence until it has measured low latency and provenance.

## Continuous Microphone Battery Model

The microphone dominates the hardware decision. ClawHark can reduce overhead around capture, but it must not lose information from the microphone. Battery optimization may not duty-cycle the mic, skip silence, or gate uploads on voice activity.

Valid optimizations:

- Larger blocking `AudioRecord` reads to reduce wakeups.
- Spool delivered PCM directly into durable chunks and encode/upload outside the active read loop.
- Serialize AAC/Drive work to avoid overlapping CPU/network spikes.
- Preserve a raw WAV fallback if AAC fails.
- Keep voice activity detection as telemetry only.
- Reduce unnecessary UI/notification churn and avoid per-second text rotation.

Invalid optimizations:

- Turning the mic off to save power while recorder is enabled.
- Dropping quiet chunks.
- Treating missing mic indicator or a silenced MIC session as success.
- Trusting a low drain number when the recorder is not really capturing audio.
- Using vendor power saver/RTOS mode if it stalls WFF, Drive, HR, or microphone.

Official battery profiles are not ClawHark profiles. They are useful for ranking what to test next, but the vendor assumptions usually include minutes of calls or workouts, not a third-party app holding `AudioRecord` all day while a WFF face, Health Services, local batching, and Drive upload keep running.

| Vendor claim | Official profile gap | ClawHark interpretation |
| --- | --- | --- |
| Pixel Watch 3/4 AOD ratings | Google's ratings are whole-watch consumer-use claims, not continuous third-party microphone capture claims | Good runtime priors for the Pixel path, but still require measured drain and mic-session truth after every install/reboot |
| Samsung Ultra / Watch8 / Watch5 Pro battery ratings | Samsung power-saving and AOD claims do not include ClawHark's continuous mic plus optional Samsung SDK IBI/raw PPG stream; Watch5 Pro used/refurb cell health is a separate variable | Ultra is the Samsung HRV lab default because of headroom, Watch8 is the current EDA/MF-BIA lab, and Watch5 Pro is the affordable IBI/RMSSD lab; none is battery-proven until mic + SDK + WFF + Drive run together |
| Xiaomi Watch 5 6-day / 4-day AOD / 18-day saver | Xiaomi's published AOD smart-mode profile includes messages, payments, workouts, limited Bluetooth calls/music, and all-day health monitoring, not continuous `AudioRecord` capture by a third-party app | Highest battery-prior experiment only; reject the result if dual-chip behavior keeps battery low by stalling MIC, WFF, Drive, or Health Services |
| OPPO Watch X3 / OnePlus Watch 4 5-day / 3-day / 16-day claims | OPPO's smart/heavy profiles include short daily Bluetooth calls, finite app/sync/navigation/music/exercise windows, and default health monitoring, not a permanent recorder | Strong battery-lab candidates only; measured drain counts only when the ClawHark MIC session is unsilenced and face/health/upload stay fresh |
| Oura, WHOOP, Garmin, Polar, Suunto, COROS battery claims | These devices do not run this Wear OS app, WFF face, Android foreground microphone service, or Health Services bridge | Battery can matter for companion context, but it does not answer the ClawHark recorder-watch buying question |

Battery bands for ClawHark field tests:

| Measured ClawHark drain | Meaning | Decision |
| --- | --- | --- |
| <=4%/h | Excellent primary recorder | Can plausibly cover a full waking day with buffer |
| 4-7%/h | Usable daily-driver range | Charge planning needed, larger cases preferred |
| 7-10%/h | Marginal | Daytime recording only unless the watch has unique HRV value |
| >10%/h | Poor | Lab-only or reject as primary |

Every battery result must be paired with mic truth:

- `mic_hardware_active=true`
- `mic_silenced_by_system=false`
- `audio_session_id` present
- `dumpsys audio` matches `pack:ai.etti.clawhark`
- session source is `MIC`
- session is not silenced
- positive reads continue into chunk rotation
- pending local chunks and health batches remain explainable

## Microphone Battery Risk Register

Use this register when a user asks whether a watch will last all day. It keeps "great battery" separate from "great ClawHark battery."

| Risk | Why it matters | Most exposed families | Required ClawHark proof |
| --- | --- | --- | --- |
| Foreground service exists but MIC is silenced | Android can leave the service running while microphone input is unavailable after background starts or OS policy changes | All Wear OS watches; especially after install, reboot, face-only ensure, or power policy transitions | Visible mic indicator plus `dumpsys audio` showing unsilenced `pack:ai.etti.clawhark` source `MIC` |
| Hybrid/dual-engine watch parks Wear OS work | The marketed battery life may rely on MCU/RTOS behavior that does not keep app code, complications, Drive, or Health Services fresh | Xiaomi Watch 5, OPPO Watch X3, OnePlus Watch 4/3, TicWatch dual-display modes | AOD, screen-off, overnight, and power-mode transition run with fresh face, HR, Drive sync, and health JSONL |
| Sensor SDK improves HRV but burns battery | Raw PPG/IBI streams can add CPU, sensor, thermal, and wakeup cost beside continuous audio | Samsung Galaxy Watch Ultra/Watch8/Watch4+ | Battery run with mic plus Health Services plus Samsung tracker enabled; accepted HRV without upload/face starvation |
| Low drain is false because capture stopped | A watch can look excellent if the mic is muted, chunks stop rotating, or uploads stall | Any candidate | Hourly drain sheet must include mic truth, chunk counts, pending bytes, HR freshness, and Drive/health status |
| Smaller case passes smoke but fails day use | 40/41/43mm devices may be comfortable and correct but lack continuous mic headroom | Pixel 41mm, Samsung 40mm, OnePlus 43mm | Same L3 proof plus separate drain; do not infer from larger model |
| Companion HRV looks current but arrives late | Oura/WHOOP/Garmin/Fitbit/Health Connect can provide useful context after sync, but not live wrist state | Companion sources | Source timestamp, import timestamp, sample age, and rule preventing live face interruption until latency is proven |

## Evidence Packet For A Supported Device

Do not call a device supported because of specs alone. Keep this packet for every promoted or rejected watch:

| Artifact | What it proves |
| --- | --- |
| Device identity | Exact model, size, LTE/Bluetooth SKU, region, firmware/build, Wear OS version, phone model, companion app |
| Install proof | `ai.etti.clawhark` app and `ai.etti.clawhark.face` WFF package installed, stale `com.example.legacyrecorder` absent |
| Face screenshot | Time, app-backed HR, visible battery, and 3-4 Drive/Agent center lines without opening the app |
| Hardware MIC proof | `dumpsys audio` shows unsilenced ClawHark `MIC` session while recorder is enabled |
| Bridge status | `files/status/clawhark_status.json` shows recorder, mic, upload, battery, app/watchface alignment, and Drive state |
| Health latest | `files/status/health_latest.json` shows fresh HR or explicit diagnostics, daily metrics, HRV availability/rejection, and freshness gates |
| Health JSONL | Local and Drive health batches include accepted, rejected, unavailable, and source fields |
| HRV packet | Raw heartbeat, Samsung IBI/raw PPG, or other beat evidence with accepted RMSSD and rejected-window diagnostics |
| Battery sheet | Hourly battery, drain percent per hour, mic state, HR freshness, pending chunks, upload status, thermal symptoms |

Promotion levels:

| Level | Meaning | Required evidence |
| --- | --- | --- |
| L0 Unsupported | Cannot run this product | Non-Wear OS, no WFF/app path, or no viable recorder path |
| L1 Installable | APKs install and launch | App package, WFF package, permissions, no stale duplicate |
| L2 Recording | Hardware mic works | Active unsilenced ClawHark MIC, chunks rotate/upload |
| L3 Primary baseline | Main product loop works | L2 plus fresh HR/diagnostics, movement/daily metrics, visible battery, Drive center, health JSONL |
| L4 Live HRV | Real current RMSSD/IBI works | L3 plus raw beat/IBI/raw PPG, accepted HRV metrics, quality, rejection diagnostics |
| L5 Daily driver | Battery and recovery are acceptable | L3 or L4 plus 12-24h measured run with no hidden mic silence or stale face |

Pixel Watch 3 is the required L3 acceptance target. Samsung is not better until it reaches L3 and then L4. Xiaomi/OPPO/OnePlus are not better until they reach L3 and then L5. Companion devices stay companion-only until a separate product/integration is built.

## Purchase Defaults

Use these defaults when a user asks what to buy:

| User situation | Recommendation |
| --- | --- |
| "I already have Pixel Watch 3" | Keep using it and make it perfect. Do not buy new hardware until the specific next question is clear. |
| "I want the safest replacement" | Pixel Watch 4 45mm. Test L3 first, then compare 12-24h drain against Pixel Watch 3. |
| "I want real HRV/stress" | Samsung Galaxy Watch Ultra if size is acceptable; Watch8 Classic or Watch8 44mm if current EDA/MF-BIA matters; Watch5 Pro if the price is much better and the real goal is IBI/RMSSD. Budget time for Samsung SDK permission and artifact proof. |
| "I want better battery for always-on mic" | Xiaomi Watch 5 first if a global Wear OS/GMS SKU is available; otherwise OPPO Watch X3 or OnePlus Watch 4. Treat all as battery labs and reject them if dual-engine behavior silences mic or stalls WFF/Drive/Health. |
| "I want small" | Use Pixel/Samsung 41/40mm only if comfort matters more than continuous microphone endurance. |
| "I already wear Garmin/Polar/Suunto/COROS/Oura/WHOOP" | Keep it for Agent recovery or sports context, not as the recorder. |
| "I want Apple Watch" | Treat as a separate future product, not a ClawHark Wear OS device. |

## Primary Sources

Sources checked or rechecked on 2026-05-24 for Samsung SDK facts and 2026-05-21 for broader device facts:

- Google Pixel Watch 4 specs: <https://store.google.com/product/pixel_watch_4_specs?hl=en-US>
- Google Pixel Watch 3 specs: <https://store.google.com/us/product/pixel_watch_3_specs>
- Android Health Services compatibility: <https://developer.android.com/health-and-fitness/health-services/compatibility>
- Android `Sensor.TYPE_HEART_BEAT` / `TYPE_HEART_RATE`: <https://developer.android.com/reference/android/hardware/Sensor>
- Android foreground-service microphone type: <https://developer.android.com/develop/background-work/services/fgs/service-types>
- Android foreground-service while-in-use restrictions: <https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start>
- Android microphone privacy indicator: <https://support.google.com/android/answer/13532937>
- Samsung Health Sensor SDK introduction: <https://developer.samsung.com/health/sensor/guide/introduction.html>
- Samsung Health Sensor data specifications: <https://developer.samsung.com/health/sensor/guide/data-specifications.html>
- Samsung Health Sensor permission guide: <https://developer.samsung.com/health/sensor/guide/permission-request.html>
- Samsung Health Sensor developer mode guide: <https://developer.samsung.com/health/sensor/guide/developer-mode.html>
- Samsung Health Sensor `HealthTrackerType`: <https://developer.samsung.com/health/sensor/api-reference/com/samsung/android/service/health/tracking/data/HealthTrackerType.html>
- Samsung Health Sensor `ValueKey.HeartRateSet`: <https://developer.samsung.com/health/sensor/api-reference/com/samsung/android/service/health/tracking/data/ValueKey.HeartRateSet.html>
- Samsung Health Sensor `HealthTrackerException`: <https://developer.samsung.com/health/sensor/api-reference/com/samsung/android/service/health/tracking/HealthTrackerException.html>
- Samsung Galaxy Watch5 / Watch5 Pro launch specifications: <https://news.samsung.com/global/samsung-leads-holistic-health-innovation-with-galaxy-watch5-and-galaxy-watch5-pro>
- Samsung Galaxy Watch Ultra: <https://www.samsung.com/us/watches/galaxy-watch-ultra/>
- Samsung Galaxy Watch8: <https://www.samsung.com/us/watches/galaxy-watch8/>
- Samsung watch comparison: <https://www.samsung.com/us/watches/compare/>
- OPPO Watch X3 specs: <https://www.oppo.com/en/accessories/watch-x3/specs/>
- OnePlus Watch 4: <https://www.oneplus.com/global/oneplus-watch-4>
- OnePlus Watch 3: <https://www.oneplus.com/us/oneplus-watch-3>
- Mobvoi TicWatch Atlas: <https://www.mobvoi.com/us/pages/ticwatchatlas>
- Xiaomi Watch 5 global: <https://www.mi.com/global/product/xiaomi-watch-5/?skupanel=1>
- Xiaomi Watch 5 specs: <https://www.mi.com/ae-en/product/xiaomi-watch-5/specs/>
- Xiaomi Watch 2 Pro: <https://www.mi.com/global/product/xiaomi-watch-2-pro/>
- Garmin Health SDK: <https://developer.garmin.com/health-sdk/overview/>
- Health Connect RMSSD record: <https://developer.android.com/reference/androidx/health/connect/client/records/HeartRateVariabilityRmssdRecord>
- Fitbit HRV help: <https://support.google.com/fitbit/answer/14237938>
- Polar AccessLink API: <https://www.polar.com/accesslink-api/>
- Suunto API portal: <https://apizone.suunto.com/>
- Suunto API list: <https://apizone.suunto.com/apis>
- COROS HRV support: <https://support.coros.com/hc/en-us/articles/360058469472-Heart-Rate-Variability-HRV>
- COROS Wellness Check: <https://support.coros.com/hc/en-us/articles/22933466501012-Wellness-Check>
- Zepp OS developer introduction: <https://docs.zepp.com/docs/intro/>
- Zepp OS device list: <https://docs.zepp.com/docs/v2/reference/related-resources/device-list/>
- Huawei Health Kit: <https://developer.huawei.com/consumer/en/hms/huaweihealth/>
- Oura Ring 4 battery: <https://support.ouraring.com/hc/en-us/articles/35694051065235-Oura-Ring-4-Battery-Life>
- Oura API authentication/scopes: <https://cloud.ouraring.com/docs/authentication>
- WHOOP API: <https://developer.whoop.com/api/>
- WHOOP 5.0/MG charging and battery support: <https://support.whoop.com/s/article/Battery-Pack-and-Charging-Common-Questions>
- Apple Watch Ultra 3 specs: <https://www.apple.com/apple-watch-ultra-3/specs/>
- Apple HealthKit HRV SDNN: <https://developer.apple.com/documentation/healthkit/hkquantitytypeidentifier/heartratevariabilitysdnn>
