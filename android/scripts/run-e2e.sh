#!/usr/bin/env bash
# Builds the debug app, starts the mock providers and an emulator if none is running, and runs the
# Maestro flows in android/maestro (or the flow given as the first argument).
set -euo pipefail
cd "$(dirname "$0")/.."
export JAVA_HOME="${JAVA_HOME:-/opt/homebrew/opt/openjdk/libexec/openjdk.jdk/Contents/Home}"
export ANDROID_HOME="${ANDROID_HOME:-/opt/homebrew/share/android-commandlinetools}"
ADB="$ANDROID_HOME/platform-tools/adb"
AVD="${ANDROID_AVD:-ShoppingList37}"
command -v maestro >/dev/null 2>&1 || { echo "Maestro is required: brew install maestro" >&2; exit 1; }
node ../mocks/provider-server.mjs --port "${MOCK_PORT:-8787}" &
MOCK_PID=$!
trap 'kill "$MOCK_PID" 2>/dev/null || true' EXIT
if ! "$ADB" devices | grep -q "emulator-"; then
  "$ANDROID_HOME/emulator/emulator" -avd "$AVD" -no-snapshot-save -no-boot-anim -no-window >/dev/null 2>&1 &
  "$ADB" wait-for-device
  until [[ "$("$ADB" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" == 1 ]]; do sleep 2; done
fi
./gradlew installDebug --console=plain -q
maestro test "${1:-maestro}"
