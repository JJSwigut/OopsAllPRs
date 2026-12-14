#!/usr/bin/env bash
# Run exclusively on clean hosted runners with demo data.
set -euo pipefail
[[ "${GITHUB_ACTIONS:-}" == true ]] || { echo "Requires a disposable Actions runner" >&2; exit 2; }
root="$(git rev-parse --show-toplevel)"
cd "$root"
mkdir -p build/workout-smoke
export MAESTRO_CLI_NO_ANALYTICS=1 MAESTRO_DRIVER_STARTUP_TIMEOUT=180000
archive="$RUNNER_TEMP/maestro.zip"
curl -fsSL --retry 3 https://github.com/mobile-dev-inc/Maestro/releases/download/cli-2.13.0/maestro.zip -o "$archive"
echo "ccc536679ed35e3a84b7e9e5c364f2371204c291fb331fec8c00e3e496dda5ff  $archive" | shasum -a 256 -c -
unzip -q "$archive" -d "$RUNNER_TEMP"
maestro="$RUNNER_TEMP/maestro/bin/maestro"
chmod +x "$maestro"

case "$RUNNER_OS" in
  Linux)
    export PATH="$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator:$PATH"
    app_id=com.jjswigut.oopsallprs.android.debug
    voice_message='.*unavailable.*'
    ./gradlew --no-daemon :androidApp:assembleDebug :shared:assembleDebugAndroidTest
    image='system-images;android-35;default;x86_64'
    sdkmanager --install "$image" "emulator"
    echo no | avdmanager create avd --name workout --package "$image"
    export ANDROID_SERIAL=emulator-5554
    device="$ANDROID_SERIAL"
    "$ANDROID_HOME/emulator/emulator" -avd workout -port 5554 -no-window -no-audio -no-boot-anim -no-snapshot -gpu swiftshader_indirect >build/workout-smoke/emulator.log 2>&1 &
    trap 'adb emu kill || true' EXIT
    timeout 240 bash -c 'until adb shell getprop sys.boot_completed 2>/dev/null | grep -q 1; do sleep 2; done'
    adb shell input keyevent 82
    adb install androidApp/build/outputs/apk/debug/androidApp-debug.apk
    ;;
  macOS)
    app_id=com.jjswigut.oopsallprs.ios.debug
    voice_message='.*physical iPhone or iPad.*'
    device=$(xcrun simctl list devices available -j | python3 -c '
import json, sys
devices = json.load(sys.stdin)["devices"]
print(next(d["udid"] for runtime in sorted(devices, reverse=True)
           if ".iOS-" in runtime for d in devices[runtime]
           if d["name"].startswith("iPhone") and "Pro Max" not in d["name"]))')
    xcodebuild build -quiet -project iosApp/OopsAllPRs.xcodeproj -scheme OopsAllPRs \
      -configuration Debug -sdk iphonesimulator -destination "id=$device" \
      -derivedDataPath "$RUNNER_TEMP/workout-build" CODE_SIGNING_ALLOWED=NO
    xcrun simctl bootstatus "$device" -b
    xcrun simctl install "$device" "$RUNNER_TEMP/workout-build/Build/Products/Debug-iphonesimulator/OopsAllPRs.app"
    ;;
  *) exit 2 ;;
esac

cd build/workout-smoke
# Still run the native data or purchase checks if a UI assertion fails.
ui_status=0
"$maestro" --device "$device" test -e APP_ID="$app_id" -e VOICE_MESSAGE="$voice_message" \
  --debug-output "$PWD" "$root/.maestro/workout.yaml" || ui_status=$?
cd "$root"
if [[ "$RUNNER_OS" == Linux ]]; then
  ./gradlew --no-daemon :shared:connectedDebugAndroidTest
else
  IOS_STOREKIT_DESTINATION="platform=iOS Simulator,id=$device" tools/ios_storekit_smoke.sh
fi
exit "$ui_status"
