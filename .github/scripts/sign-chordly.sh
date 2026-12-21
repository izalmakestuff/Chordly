#!/usr/bin/env bash
set -euo pipefail
umask 077
if [[ -z ${CHORDLY_SIGNING_P12:-} || -z ${CHORDLY_SIGNING_PASSWORD:-} ]]; then
  echo '::notice::Signing not configured. Run Setup-Chordly.ps1 once. No temporary-key APK will be uploaded.'
  exit 0
fi
key=$(mktemp "$RUNNER_TEMP/chordly.XXXXXXXX")
trap 'rm -f "$key"' EXIT
printf '%s' "$CHORDLY_SIGNING_P12" | base64 --decode >"$key"
unset CHORDLY_SIGNING_P12
tools="$ANDROID_HOME/build-tools/35.0.0"
dest="$RUNNER_TEMP/chordly-signed"
mkdir -p "$dest"
for apk in app/build/outputs/apk/prod/debug/*.apk; do
  meta=$("$tools/aapt" dump badging "$apk")
  version=$(sed -n "1s/.*versionName='\\([^']*\\)'.*/\\1/p" <<<"$meta")
  [[ $version =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]]
  case "$apk" in
    *-universal-*) suffix='' ;;
    *-arm64-v8a-*) suffix='_arm64-v8a' ;;
    *-armeabi-v7a-*) suffix='_armeabi-v7a' ;;
    *-x86_64-*) suffix='_x86_64' ;;
    *) echo 'Unexpected output name'; exit 1 ;;
  esac
  out="$dest/Chordly-v$version$suffix.apk"
  "$tools/apksigner" sign --ks "$key" --ks-type PKCS12 --ks-pass env:CHORDLY_SIGNING_PASSWORD \
    --key-pass env:CHORDLY_SIGNING_PASSWORD --v4-signing-enabled false --out "$out" "$apk"
  "$tools/apksigner" verify --print-certs "$out"
done
for suffix in '' _arm64-v8a _armeabi-v7a _x86_64; do
  test -s "$dest/Chordly-v$version$suffix.apk" || { echo "Missing signed Android build $suffix"; exit 1; }
done
unset CHORDLY_SIGNING_PASSWORD
bash .github/scripts/verify-android.sh "$dest"
echo "signed=true" >> "$GITHUB_OUTPUT"
