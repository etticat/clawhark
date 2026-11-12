# Releasing ClawHark to Google Play

ClawHark ships as three artifacts across two Play listings:

| Module | applicationId | Form factor | Output |
| --- | --- | --- | --- |
| `:app` | `ai.etti.clawhark` | Wear OS | `app/build/outputs/bundle/release/app-release.aab` |
| `:mobile` | `ai.etti.clawhark` | Phone | `mobile/build/outputs/bundle/release/mobile-release.aab` |
| `:watchface` | `ai.etti.clawhark.face` | Wear OS | `watchface/build/outputs/bundle/release/watchface-release.aab` |

The watch app and the phone companion share one application ID and one listing, and must be signed with the same key: the Wear OS Data Layer only connects apps that match on both.

## Versions

- `:app` and `:watchface` carry the same `versionCode` and `versionName`; the watch app checks at runtime that they match.
- `:mobile` uses `1_000_000 + <watch versionCode>`. Play requires version codes to be unique across every artifact of one application ID.
- A release that contains only one of the two `ai.etti.clawhark` bundles deactivates the other on that track. Always upload both together (`internal_with_phone` below).

Before the first phone release, confirm the current Play requirements for target SDK on phone apps and for shipping phone and Wear OS artifacts under one listing; the phone lane has not been used against Play yet.

## 1. Signing (one-time)

The release `signingConfig` reads a **gitignored** `keystore.properties` at the repo root (see `keystore.properties.example`). With no keystore present, `bundleRelease` produces an **unsigned** AAB: fine for local verification, rejected by Play.

With Play App Signing, Google holds the app signing key and you upload with an upload key:

- If you have the upload keystore, point `keystore.properties` at it.
- If it is lost, request an upload key reset in Play Console under *Setup → App integrity → App signing*, then generate a new one:

  ```sh
  keytool -genkeypair -v -keystore keystore/clawhark-upload.jks \
    -alias clawhark -keyalg RSA -keysize 2048 -validity 10000
  ```

```sh
cp keystore.properties.example keystore.properties   # then fill in real paths and passwords
```

If the phone companion uses Google sign-in (the optional `web_client_id` in `oauth_config.json`), register an *Android* OAuth client for `ai.etti.clawhark` with the SHA-1 of the **Play app signing** certificate, not just the upload key.

## 2. Play Developer API service account (one-time, for fastlane)

1. In the Google Cloud project you use for releases, create a service account and a JSON key.
2. Save the key as `fastlane/play-service-account.json` (gitignored) or set `SUPPLY_JSON_KEY_FILE`.
3. In Play Console under *Users and permissions*, invite the service-account email and grant **Release to testing tracks** (and **Release to production** to publish directly).

## 3. Cut a release

```sh
bundle install                       # one-time: installs fastlane
export JAVA_HOME=/path/to/jdk-17
export ANDROID_HOME=/path/to/android-sdk

./gradlew testDebugUnitTest          # gate: the full unit suite must be green
bundle exec fastlane validate        # build the signed watch AAB + dry-run upload
bundle exec fastlane internal_with_phone   # watch + phone to Internal testing, one release
# bundle exec fastlane internal      # watch only (deactivates a phone build on the track)
# bundle exec fastlane production    # promote to Production (Google review)
```

The watch face is a separate listing: build `:watchface:bundleRelease` and upload it with a `package_name` override or a dedicated Appfile.

## 4. After upload

Real-watch verification is required before promoting anything that touches audio, health, battery, or the watch face. See [CONTRIBUTING.md](CONTRIBUTING.md).
