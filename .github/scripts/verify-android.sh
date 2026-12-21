#!/usr/bin/env bash
set -euo pipefail
# Only inspect existing outputs. Never sign, build or modify an APK here.
dir="${1:-app/build/outputs/apk/prod/debug}"
tools="${ANDROID_HOME:?Set ANDROID_HOME}/build-tools/35.0.0"
shopt -s nullglob
apks=("$dir"/*.apk)
(( ${#apks[@]} )) || { echo "No phone APKs found" >&2; exit 1; }
arm=0
for apk in "${apks[@]}"; do
  "$tools/apksigner" verify "$apk"
  manifest=$("$tools/aapt" dump xmltree "$apk" AndroidManifest.xml)
  if grep -Eq 'android:testOnly\([^)]*\)=\(type 0x12\)0x[0-9a-fA-F]*[1-9a-fA-F]' <<<"$manifest"; then
    echo "::error file=$apk::Test-only APK. Rebuild without IDE-injected Gradle flags." >&2
    exit 1
  fi
  meta=$("$tools/aapt" dump badging "$apk")
  grep -Fq "package: name='io.github.izalmakestuff.chordly'" <<<"$meta"
  if [[ $apk == *arm64-v8a*.apk ]]; then
    grep -q "^native-code:.*'arm64-v8a'" <<<"$meta"
    arm=1
  fi
  if [[ ${VERIFY_DISCORD:-0} == 1 ]]; then
    entries=$(unzip -Z1 "$apk")
    grep -Fxq 'assets/discord/License-Notices.txt' <<<"$entries"
    for abi in arm64-v8a armeabi-v7a x86_64; do
      if [[ "$apk" == *"$abi"* || "$apk" == *universal* ]]; then
        for lib in chordly_presence discord_partner_sdk; do
          grep -Fxq "lib/$abi/lib$lib.so" <<<"$entries" || { echo "Missing $lib for $abi"; exit 1; }
        done
      fi
    done
    grep -Fq 'com.discord.socialsdk.AuthenticationActivity' <<<"$manifest"
    grep -Fq "discord-${CHORDLY_DISCORD_APP_ID}" <<<"$manifest"
    if grep -E 'android\.permission\.(RECORD_AUDIO|FOREGROUND_SERVICE_MICROPHONE)|com\.discord\.socialsdk\.ForegroundService' <<<"$manifest"; then
      echo "::error::Unexpected voice components in the APK"
      exit 1
    fi
  fi
  echo "$(basename "$apk") — $(stat -c %s "$apk") bytes"
  sha256sum "$apk"
done
(( arm )) || { echo "Missing arm64-v8a phone APK" >&2; exit 1; }
