# Chordly for Android

Chordly is a music player maintained by IZAL. Find music, queue tracks, follow timed lyrics and share listening parties. The player supports local files, offline playback, an equalizer, home screen widgets and optional Discord Rich Presence.

[Download Chordly](https://chordly.duckdns.org/) · [Report a bug](https://forms.gle/92KX3wMaGvuN7hUB9) · [Maintainer](https://github.com/izalmakestuff)

## Build the Android app

Use JDK 17 and install the Android SDK platforms, build tools and CMake versions listed in [.github/workflows/chordly.yml](.github/workflows/chordly.yml). Set ANDROID_HOME or configure sdk.dir in local.properties. Run the wrapper from the repository root.

```sh
./gradlew :app:assembleProdDebug
./gradlew :app:testProdDebugUnitTest :shared:jvmTest :sharedUi:jvmTest
```

Look in `app/build/outputs/apk/prod/debug/`. A local debug build uses your own debug certificate. Android only accepts an in-place update signed by a compatible key for the installed application ID.

The default build works without the optional Discord SDK. The maintainer workflow stages a separately licensed archive before compiling. Do not commit the SDK, signing files or service credentials.

## Find the code

- `app` contains Android activities, the media service, widgets and native audio processing.
- `shared` contains the data models, network clients, lyrics and playback logic.
- `sharedUi` contains Compose screens, player controls and resources.
- [Development notes](ADDITIONAL.md) cover testing, configuration and reporting.

## Licensing

See [LICENSE](LICENSE), [font licenses](licenses/) and [native dependencies](native/third_party/README.md). Preserve component notices and supply the corresponding source when distributing builds. Audio, artwork and lyrics belong to their respective rights holders.

## Notifications

Android asks once at startup on versions that require notification permission. Manage alerts in Android’s notification settings. Background checks cover announcements, updates, suggestions and releases. Listen Together requests require notifications and an active Discord presence. Names come from guests and are unverified.

## Playback configuration

Set `CHORDLY_GOOGLE_API_KEY` and `CHORDLY_REQUEST_KEY` as Actions repository secrets for main builds. Use only authorized values. For local development use environment variables. Client configuration can be recovered from an APK. Keep server credentials out of Android builds. Moving a value out of source leaves it in earlier commits.

See [upstream changes](licenses/UPSTREAM.md) for source provenance.
