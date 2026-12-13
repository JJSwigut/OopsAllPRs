#!/usr/bin/env bash
set -euo pipefail

repo_root="$(git rev-parse --show-toplevel)"
project="$repo_root/iosApp/OopsAllPRs.xcodeproj"
scheme="${IOS_SMOKE_SCHEME:-OopsAllPRs}"
bundle_id="${IOS_SMOKE_BUNDLE_ID:-com.jjswigut.oopsallprs.ios.debug}"
device_type="${IOS_SMOKE_DEVICE_TYPE:-com.apple.CoreSimulator.SimDeviceType.iPhone-18-Pro}"
runtime="${IOS_SMOKE_RUNTIME:-com.apple.CoreSimulator.SimRuntime.iOS-27-0}"
artifact_dir="${IOS_SMOKE_ARTIFACT_DIR:-$repo_root/build/smoke/ios}"
derived_data_path="${IOS_SMOKE_DERIVED_DATA_PATH:-$repo_root/build/ios-derived-debug-smoke}"
app_path="$derived_data_path/Build/Products/Debug-iphonesimulator/OopsAllPRs.app"
simulator_name="OopsAllPRs smoke $(date '+%Y%m%d%H%M%S')"
created_udid=""

usage() {
  cat <<'EOF'
Usage: tools/ios_simulator_smoke.sh

Builds the debug iOS simulator app, installs it on a disposable simulator,
launches it, and captures a settled screenshot.

Environment:
  IOS_SMOKE_DEVICE_TYPE=com.apple.CoreSimulator.SimDeviceType.iPhone-18-Pro
  IOS_SMOKE_RUNTIME=com.apple.CoreSimulator.SimRuntime.iOS-27-0
  IOS_SMOKE_ARTIFACT_DIR=build/smoke/ios
  IOS_SMOKE_DERIVED_DATA_PATH=build/ios-derived-debug-smoke
  IOS_SMOKE_RENDER_TIMEOUT_SECONDS=60
  IOS_SMOKE_RENDER_POLL_SECONDS=2
  IOS_SMOKE_KEEP_SIMULATOR=1

The script creates and deletes only the simulator it created. It never selects
or modifies a physical iOS device.
EOF
}

if [ "${1:-}" = "-h" ] || [ "${1:-}" = "--help" ]; then
  usage
  exit 0
fi

if [ ! -d "$project" ]; then
  echo "iOS project not found: $project" >&2
  exit 2
fi

cleanup() {
  local status="$?"
  if [ -n "$created_udid" ] && [ "${IOS_SMOKE_KEEP_SIMULATOR:-0}" != "1" ]; then
    xcrun simctl shutdown "$created_udid" >/dev/null 2>&1 || true
    xcrun simctl delete "$created_udid" >/dev/null 2>&1 || true
  fi
  exit "$status"
}

trap cleanup EXIT

mkdir -p "$artifact_dir"

if ! xcrun simctl list runtimes | grep -F -q "$runtime"; then
  echo "Required iOS simulator runtime is unavailable: $runtime" >&2
  echo "Install it from Xcode Settings > Components or set IOS_SMOKE_RUNTIME." >&2
  exit 3
fi

if ! xcrun simctl list devicetypes | grep -F -q "$device_type"; then
  echo "Required simulator device type is unavailable: $device_type" >&2
  echo "Set IOS_SMOKE_DEVICE_TYPE to an installed device type." >&2
  exit 3
fi

cd "$repo_root"

created_udid="$(xcrun simctl create "$simulator_name" "$device_type" "$runtime")"
if [ -z "$created_udid" ]; then
  echo "Could not create disposable iOS simulator." >&2
  exit 5
fi

xcodebuild build -quiet \
  -project "$project" \
  -scheme "$scheme" \
  -configuration Debug \
  -sdk iphonesimulator \
  -destination "id=$created_udid" \
  -derivedDataPath "$derived_data_path" \
  CODE_SIGNING_ALLOWED=NO

if [ ! -d "$app_path" ]; then
  echo "Expected simulator app was not built: $app_path" >&2
  exit 4
fi

xcrun simctl boot "$created_udid"
xcrun simctl bootstatus "$created_udid" -b
xcrun simctl install "$created_udid" "$app_path"

launch_output="$(xcrun simctl launch "$created_udid" "$bundle_id")"
screenshot_path="$artifact_dir/launch.png"
launch_path="$artifact_dir/launch.txt"
probe_path="$artifact_dir/.launch-probe.png"
printf '%s\n' "$launch_output" > "$launch_path"

render_timeout="${IOS_SMOKE_RENDER_TIMEOUT_SECONDS:-60}"
render_poll="${IOS_SMOKE_RENDER_POLL_SECONDS:-2}"
if [[ ! "$render_timeout" =~ ^[1-9][0-9]*$ ]] || [[ ! "$render_poll" =~ ^[1-9][0-9]*$ ]]; then
  echo "IOS_SMOKE_RENDER_TIMEOUT_SECONDS and IOS_SMOKE_RENDER_POLL_SECONDS must be positive integers." >&2
  exit 2
fi

# Debug can resume a seeded workout. Require controls from either usable screen.
screen_is_ready() {
  swift - "$1" <<'SWIFT'
import Foundation
import Vision

let path = CommandLine.arguments[1]
let request = VNRecognizeTextRequest()
// Bound Vision even when the simulator host is under load.
DispatchQueue.global().asyncAfter(deadline: .now() + 8) { exit(1) }
request.recognitionLevel = .fast
request.usesLanguageCorrection = false
do {
    try VNImageRequestHandler(url: URL(fileURLWithPath: path)).perform([request])
} catch {
    exit(1)
}
let lines = (request.results ?? []).compactMap { $0.topCandidates(1).first?.string }
let normalized = lines.map { $0.trimmingCharacters(in: .whitespacesAndNewlines).lowercased() }
let showsTrain = normalized.contains("train")
let showsStartAction = normalized.contains("start workout") ||
    normalized.contains("repeat workout") ||
    normalized.contains("repeat last workout")
let showsEditor = normalized.contains("log set") && normalized.contains("add exercise")
exit((showsTrain && showsStartAction) || showsEditor ? 0 : 1)
SWIFT
}

render_deadline=$((SECONDS + render_timeout))
rendered=0
while (( SECONDS <= render_deadline )); do
  xcrun simctl io "$created_udid" screenshot "$probe_path" >/dev/null
  if [ -s "$probe_path" ] && screen_is_ready "$probe_path"; then
    rendered=1
    break
  fi
  sleep "$render_poll"
done

if [ "$rendered" -ne 1 ]; then
  if [ -s "$probe_path" ]; then
    cp "$probe_path" "$screenshot_path"
  fi
  echo "iOS app did not render Train or the workout editor within ${render_timeout}s. Last screenshot: $screenshot_path" >&2
  exit 6
fi

xcrun simctl io "$created_udid" screenshot "$screenshot_path"
if [ ! -s "$screenshot_path" ] || ! screen_is_ready "$screenshot_path"; then
  echo "iOS app did not retain a usable workout screen in the final capture: $screenshot_path" >&2
  exit 6
fi

cat <<EOF
iOS simulator smoke passed.
Simulator: $created_udid ($simulator_name)
Runtime: $runtime
Device type: $device_type
Bundle: $bundle_id
App: $app_path
Screenshot: $screenshot_path
Launch output: $launch_path
EOF
