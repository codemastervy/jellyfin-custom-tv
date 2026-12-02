#!/usr/bin/env bash
# Build the app with a private branding folder (kept outside this repo), sign it and install it on a TV.
#
# usage: tools/build-family.sh [tv-address]     e.g. tools/build-family.sh 192.0.2.20
#   without an address it installs on the device adb already has (or only builds if there is none)
#
# environment (all optional):
#   BRANDING_DIR        private branding folder (default ~/Projects/family-tv-branding), see branding/README.md
#   KEYSTORE_FILE       signing keystore (default ~/.android-keys/homemedia-tv.jks)
#   SIGNING_KEY_ALIAS   key alias (default homemedia-tv)
#   KEYSTORE_PASSWORD, SIGNING_KEY_PASSWORD   read from <keystore>.password if present, else asked for
set -euo pipefail
cd "$(git rev-parse --show-toplevel)"

export BRANDING_DIR="${BRANDING_DIR:-$HOME/Projects/family-tv-branding}"
export KEYSTORE_FILE="${KEYSTORE_FILE:-$HOME/.android-keys/homemedia-tv.jks}"
export SIGNING_KEY_ALIAS="${SIGNING_KEY_ALIAS:-homemedia-tv}"
[ -f "$BRANDING_DIR/branding.properties" ] || { echo "no branding.properties in $BRANDING_DIR" >&2; exit 1; }
[ -f "$KEYSTORE_FILE" ] || { echo "keystore not found: $KEYSTORE_FILE (README › Releases › One-time setup)" >&2; exit 1; }
# password: KEYSTORE_PASSWORD, else a file next to the keystore (<name>.password, mode 600), else ask
pwfile="${KEYSTORE_FILE%.jks}.password"
if [ -z "${KEYSTORE_PASSWORD:-}" ] && [ -f "$pwfile" ]; then KEYSTORE_PASSWORD="$(cat "$pwfile")"; fi
if [ -z "${KEYSTORE_PASSWORD:-}" ]; then read -rsp "Keystore password: " KEYSTORE_PASSWORD; echo; fi
export KEYSTORE_PASSWORD
export SIGNING_KEY_PASSWORD="${SIGNING_KEY_PASSWORD:-$KEYSTORE_PASSWORD}"

# same version as the newest public release tag, so the TV app can tell when a newer one is out
tag="$(git describe --tags --abbrev=0 --match 'v*-homemedia.*' 2>/dev/null || true)"
[ -n "$tag" ] && export JELLYFIN_VERSION="${tag#v}"
echo "Building ${JELLYFIN_VERSION:-development version} with branding from $BRANDING_DIR"

./gradlew :app:assembleRelease
apk="$(ls -t app/build/outputs/apk/release/*-release.apk | head -1)"
echo "Built $apk"

adb="${ADB:-$(command -v adb || echo "$HOME/Library/Android/sdk/platform-tools/adb")}"
[ -n "${1:-}" ] && "$adb" connect "$1"
if "$adb" get-state >/dev/null 2>&1; then
  "$adb" install -r "$apk"
  echo "Installed on the TV."
else
  echo "No TV connected (adb). Install $apk with: adb connect <tv-address> && adb install -r $apk"
fi
