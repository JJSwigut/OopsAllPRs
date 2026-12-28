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
    build=(./gradlew --no-daemon :androidApp:assembleDebug :androidApp:assembleFieldTest :shared:assembleDebugAndroidTest)
    if ! "${build[@]}" 2>&1 | tee "$RUNNER_TEMP/workout-gradle.log"; then
      # Only retry resolution failures, never task failures or test assertions.
      grep -Fq "could not resolve plugin artifact" "$RUNNER_TEMP/workout-gradle.log" || exit 1
      sleep 10
      "${build[@]}"
    fi
    image='system-images;android-35;default;x86_64'
    sdkmanager --install "$image" "emulator"
    # New SDK tools can default to a different user directory than the emulator.
    export ANDROID_AVD_HOME="$RUNNER_TEMP/avd"
    mkdir -p "$ANDROID_AVD_HOME"
    avdmanager create avd --name workout --device pixel_6 --package "$image" --path "$ANDROID_AVD_HOME/workout.avd" <<<no
    test -s "$ANDROID_AVD_HOME/workout.avd/config.ini"
    if [[ ! -s "$ANDROID_AVD_HOME/workout.ini" ]]; then
      printf 'avd.ini.encoding=UTF-8\npath=%s\ntarget=android-35\n' "$ANDROID_AVD_HOME/workout.avd" > "$ANDROID_AVD_HOME/workout.ini"
    fi
    emulator -list-avds | grep -Fx workout
    export ANDROID_SERIAL=emulator-5554
    device="$ANDROID_SERIAL"
    "$ANDROID_HOME/emulator/emulator" -avd workout -port 5554 -no-window -no-audio -no-boot-anim -no-snapshot -gpu swiftshader_indirect >build/workout-smoke/emulator.log 2>&1 &
    emulator_pid=$!
    trap 'adb emu kill || true' EXIT
    deadline=$((SECONDS + 240))
    until adb shell getprop sys.boot_completed 2>/dev/null | grep -q 1; do
      if ! kill -0 "$emulator_pid" 2>/dev/null || (( SECONDS > deadline )); then
        tail -60 build/workout-smoke/emulator.log
        exit 1
      fi
      sleep 2
    done
    adb shell input keyevent 82
    # Let the launcher finish initializing before exercising the app.
    adb shell am wait-for-broadcast-idle
    adb shell settings put global window_animation_scale 0
    adb shell settings put global transition_animation_scale 0
    adb shell settings put global animator_duration_scale 0
    adb install androidApp/build/outputs/apk/debug/androidApp-debug.apk
    # Index a synthetic model response for the system document picker.
    adb push .maestro/workout.json /sdcard/Download/workout.json
    adb shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE \
      -d file:///storage/emulated/0/Download/workout.json
    adb shell am start -W -n "$app_id/com.jjswigut.oopsallprs.MainActivity"
    sleep 5
    adb exec-out screencap -p > build/workout-smoke/launch.png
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
    xcrun simctl launch "$device" "$app_id" -offlineWorkoutDemo
    sleep 8
    xcrun simctl io "$device" screenshot build/workout-smoke/launch.png
    ;;
  *) exit 2 ;;
esac

cd build/workout-smoke
# Still run the native data or purchase checks if a UI assertion fails.
ui_status=0
"$maestro" --device "$device" test -e APP_ID="$app_id" -e VOICE_MESSAGE="$voice_message" \
  --debug-output "$PWD" "$root/.maestro/workout.yaml" || ui_status=$?
# Reopen without clearing data. Keep evidence for each independent probe even
# when an earlier assertion fails. Native tests below must still run.
probe() {
  local flow=$1 bundle=$2
  echo "::group::Readiness $flow"
  "$maestro" --device "$device" test -e APP_ID="$bundle" \
    --debug-output "$PWD/$flow" "$root/.maestro/$flow.yaml" || ui_status=1
  if [[ -d "$flow" ]]; then
    find "$flow" -type f \( -name '*.png' -o -name 'commands-*.json' \) -exec cp {} . \;
  fi
  echo "::endgroup::"
}
reopen() {
  if [[ "$RUNNER_OS" == Linux ]]; then
    adb shell am force-stop "$app_id"
    adb shell am start -W -n "$app_id/com.jjswigut.oopsallprs.MainActivity"
  else
    xcrun simctl terminate "$device" "$app_id"
    xcrun simctl launch "$device" "$app_id" -offlineWorkoutDemo
  fi
}
if (( ui_status == 0 )); then
  reopen
  probe restart "$app_id"
  if [[ "$RUNNER_OS" == Linux ]]; then
    # 320 x 568 dp, 130% text, on this disposable emulator only.
    adb shell wm density 320
    adb shell wm size 640x1136
    adb shell settings put system font_scale 1.30
  else
    # Prefer a compact phone on runtimes that still include the SE.
    compact=$(xcrun simctl list devices available -j | python3 -c '
import json, sys
devices = json.load(sys.stdin)["devices"]
print(next((d["udid"] for group in devices.values() for d in group
            if d["name"] == "iPhone SE (3rd generation)"), ""))')
    xcrun simctl ui "$device" content_size accessibility-medium
  fi
  reopen
  probe compact "$app_id"
  if [[ "$RUNNER_OS" == Linux ]]; then
    adb shell wm size reset
    adb shell wm density reset
    adb shell settings put system font_scale 1.0
  else
    xcrun simctl ui "$device" content_size large
  fi
fi
# Maestro nests failure screenshots under .maestro, which artifact uploads skip.
# Copy only screenshots and the command report, never raw driver logs.
if [[ -d .maestro ]]; then
  find .maestro -type f \( -name '*.png' -o -name 'commands-*.json' \) -exec cp {} . \;
fi
if (( ui_status != 0 )); then
  if [[ "$RUNNER_OS" == Linux ]]; then
    adb exec-out screencap -p > failure.png || true
    adb exec-out uiautomator dump /dev/tty > hierarchy.xml || true
  else
    xcrun simctl io "$device" screenshot failure.png || true
  fi
fi
cd "$root"
if [[ "$RUNNER_OS" == Linux ]]; then
  ./gradlew --no-daemon :shared:connectedDebugAndroidTest
  # Open a separate installation without debug history or developer access.
  field_apk=androidApp/build/outputs/apk/fieldTest/androidApp-fieldTest.apk
  adb install "$field_apk"
  adb shell am start -W -n com.jjswigut.oopsallprs.android.fieldtest/com.jjswigut.oopsallprs.MainActivity
  deadline=$((SECONDS + 60))
  until adb exec-out uiautomator dump /dev/tty > build/workout-smoke/first-use.xml &&
    grep -Fq 'text="Start workout"' build/workout-smoke/first-use.xml; do
    if (( SECONDS > deadline )); then
      adb exec-out screencap -p > build/workout-smoke/first-use-failure.png
      echo "Fresh field installation did not offer Start workout" >&2
      exit 1
    fi
    sleep 2
  done
  adb exec-out screencap -p > build/workout-smoke/first-use.png
  (cd build/workout-smoke && probe first-use com.jjswigut.oopsallprs.android.fieldtest && exit "$ui_status") || ui_status=1
  cp "$field_apk" build/workout-smoke/Oops-All-PRs-Test.apk
else
  # Reinstall with no demo history, developer access or store connection.
  xcrun simctl uninstall "$device" "$app_id"
  if [[ -n "${compact:-}" && "$device" != "$compact" ]]; then
    xcrun simctl shutdown "$device"
    device="$compact"
    xcrun simctl bootstatus "$device" -b
  fi
  xcrun simctl install "$device" "$RUNNER_TEMP/workout-build/Build/Products/Debug-iphonesimulator/OopsAllPRs.app"
  xcrun simctl launch "$device" "$app_id" -offlineWorkoutDemo -skipDemoSeed
  (cd build/workout-smoke && probe first-use "$app_id" && exit "$ui_status") || ui_status=1
  # The 26.5 StoreKit daemon rejects local SKTestSession purchases (see
  # docs/development/launch-integration-verification-2026-09.md). Keep the UI
  # on the latest runtime and run the same purchase assertions on a clean phone.
  xcrun simctl shutdown "$device"
  store_device=$(xcrun simctl list devices available -j | python3 -c '
import json, sys
devices = json.load(sys.stdin)["devices"]
print(next(d["udid"] for runtime in sorted(devices, reverse=True)
           if runtime.endswith("iOS-26-2")
           for d in devices[runtime] if d["name"] == "iPhone 17"))')
  xcrun simctl bootstatus "$store_device" -b
  IOS_STOREKIT_DESTINATION="platform=iOS Simulator,id=$store_device" tools/ios_storekit_smoke.sh
fi
exit "$ui_status"
