# Local AARs

Place Samsung Health Sensor SDK here when building the Samsung Watch5 Pro / Watch8 sensor bridge:

```text
app/libs/samsung-health-sensor-api.aar
```

Samsung's official Sensor SDK overview was rechecked on 2026-05-24 and still lists Samsung Health Sensor SDK v1.4.1, and its app-module guide still names the local library as `samsung-health-sensor-api.aar`. Download it from Samsung Developer only after accepting Samsung's SDK license, then keep it local:

```bash
mkdir -p app/libs
cp /path/to/samsung-health-sensor-api.aar app/libs/samsung-health-sensor-api.aar
./gradlew assembleDebug
```

Before copying it into the build, you can preflight a downloaded candidate with `skills/clawhark-watch/scripts/watch5_pro_predeploy.sh --samsung-aar /path/to/samsung-health-sensor-api.aar` or by setting `SAMSUNG_AAR_CANDIDATE=/path/to/samsung-health-sensor-api.aar`.

For debug Watch5 Pro installs whose package/signature is not registered with Samsung's Health Sensor SDK program, enable Health Platform developer mode on the watch before interpreting Samsung tracker failures. Otherwise the platform can reject the debug build with `SDK_POLICY_ERROR` even when the AAR, permissions, and ClawHark reflection bridge are correct. This is an internal/operator testing requirement, not user-facing app guidance.

Run the Watch5 Pro verifier after placing the AAR. It checks that the archive is readable, that `classes.jar` contains the Sensor SDK classes ClawHark reflects at runtime, and that the rebuilt app APK actually packages Samsung SDK class references. Required classes include `HealthTrackingService`, `HealthTrackerException`, `HealthTrackerType`, and `ValueKey$HeartRateSet`. This catches the common mistakes of dropping Samsung Health Data SDK instead of Samsung Health Sensor SDK, or adding the correct AAR without rebuilding the APK. On-watch readiness also requires `samsung_health_sensor_started_tracker_types`, `samsung_heart_rate_tracker_started`, and `samsung_health_sensor_tracker_start_errors` in latest/Drive evidence so tracker-start failures or runtime tracker errors are not confused with supported-but-running Samsung IBI.

The AAR is not committed. Without it, ClawHark still builds and runs through the portable Health Services path, and Samsung watches write an explicit `samsung-health-sensor-api.aar missing` capability snapshot instead of pretending Samsung IBI/EDA data is available.

If the AAR is present but Samsung Health Platform is missing or too old on the watch, the SDK surfaces a `HealthTrackerException` with `getErrorCode()` and `hasResolution()`. ClawHark maps those into latest/Drive fields such as `samsung_health_connection_error_code`, `samsung_health_connection_error_name`, and `samsung_health_connection_resolution_available` so Watch5 Pro / Watch8 setup can distinguish `health_platform_package_not_installed` from `health_platform_old_version`.
