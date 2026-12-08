# Oops All PRs

Fresh Kotlin Multiplatform foundation for a local-first workout logger.

## Build

```bash
./gradlew :shared:build
./gradlew :androidApp:assembleDebug
./gradlew testDebugUnitTest
./gradlew check
```

Android is the first executable validation target. iOS remains first-class
through shared domain behavior and compileable platform adapter boundaries.

## Codex Workflow

Product and release workflow conventions live in `docs/development/codex-workflow.md`.

Common commands:

```bash
tools/create_feature_worktree.sh feature-name
FROM_ORIGIN=1 tools/create_feature_worktree.sh feature-name
tools/bootstrap_fastlane.sh
tools/fastlane.sh lanes
tools/android_emulator_smoke.sh
tools/release_gate.sh
tools/ios_release_package.sh
```

## Install on a Pixel over Wi-Fi

On the Mac mini, use the same macOS account for ADB and Codex. The installer
uses Python 3.8+ and your Android SDK. Update SDK Platform-Tools to 37.0.0 or
later for ADB Wi-Fi 2.0 on Android 17. If ADB lives in a custom location, set
`ADB=/absolute/path/to/adb`. Gradle uses your configured SDK if present.
Otherwise, the installer checks the SDK containing ADB and the default macOS
SDK location. That lets separate worktrees build without their own
`local.properties` on a standard Mac SDK installation.

1. On the Pixel, open **Developer options → Wireless debugging** while on home
   Wi-Fi. Allow that network and pair the Mac once if it is missing from
   **Paired devices**. You can add the Wireless debugging Quick Settings tile
   under **Developer options → Quick settings developer tiles**.
2. Run `adb devices -l` on the Mac mini. Enroll the Pixel using the first
   column of its row. Enrollment also works while the Pixel is connected by
   USB. Check that it is reachable wirelessly, then install a debug build.

   ```sh
   tools/install-pixel enroll ADB_TRANSPORT
   tools/install-pixel status
   tools/install-pixel install
   ```

3. Open **Remote** in ChatGPT on the Pixel, choose the Mac mini, and open a
   session for this repository. Ask it to install the current changes on the
   Pixel, or say "Install PR #123 on my Pixel." Leave the Mac awake and
   connected to the home network. The session needs access to the Mac's local
   ADB server and Gradle cache.

To build a PR from a different worktree, use the installer in a checkout that
has it and pass the path of the PR worktree. This also works for PRs that
predate the installer.

```sh
tools/install-pixel install --project-root /absolute/path/to/pr-worktree
```

The command installs **Oops All PRs Debug** and targets the enrolled Pixel.
It can rediscover the Pixel's current ADB port using the existing pairing. If
the script reports the Pixel is offline, turn on Wireless debugging from Quick
Settings and retry the same install command with `--skip-build`. If discovery
still fails, append `--connect IP:PORT` using the address on the main Wireless
debugging screen. Run `tools/install-pixel status` after switching Wi-Fi off and
back on to verify reconnecting.

[Android wireless debugging](https://developer.android.com/tools/adb) ·
[ChatGPT Remote setup](https://developers.openai.com/training/walkthroughs/working-on-your-phone)
