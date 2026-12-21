# First-use checks

## Android

Build with `./gradlew :androidApp:assembleFieldTest`. The APK is in `androidApp/build/outputs/apk/fieldTest/androidApp-fieldTest.apk`. It installs as **Oops All PRs Test** with application ID `com.jjswigut.oopsallprs.android.fieldtest`. It is signed with the local debug key, runs without debug tools and has its own app data. It can run beside the ordinary debug and production apps. Keep this build for local usability checks. Store purchases need a separate store test build.

The hosted Linux workout artifact contains a fresh field APK and first-launch screenshot. Each runner uses its own temporary debug signing key. For a new group, use a clean test device or profile. An APK signed with another key cannot update a previous field installation in place.

Use the [offline scorecard](../product-research/first-five.html) in a browser on a second device. Begin each session with a new Test installation showing **Start workout**, with no history or paid access. Use made-up data only. Between participants, clear only the Test app’s synthetic data after recording the observations. Never reset a participant’s personal app.

## iOS

Run `tools/ios_simulator_smoke.sh` to create a disposable simulator and check for Train and Start workout. The script supplies `-skipDemoSeed` to the debug app. This suppresses developer tools and demo data for the launch. It leaves existing data in place. A previously seeded installation is unsuitable for first-use tests.

## Checks before wider testing

- Use store test accounts on the intended Android and iOS test channels. Verify the localized one-time price, cancel, purchase once, reopen, restore on a fresh test install with the same account, and revoke the test purchase. Keep personal payment methods and real workouts out of this exercise.
- With synthetic data on a physical phone, interrupt logging by locking the screen and switching apps. Confirm the workout, rest time, units and set count after returning. Check the primary controls using TalkBack or VoiceOver.
- Save a manual backup through Files and restore it into an empty test installation. Confirm counts and remaining allowance. The restore replaces local data after a safety copy.

## Hosted workout interaction test

The Workout interactions workflow uses clean hosted VMs and the debug build’s synthetic history. It repeats the latest workout and checks manual logging, the Voice dialog, rest, and editing. Review the before, voice, rest and editing images in the workflow artifacts. Check the relative button sizes and that neither button obscures the inputs. These fixtures exercise the unavailable speech path. Live capture, recognition accuracy and thumb reach still need physical testing.

Keep the five-person study separate. Ask about voice last to avoid giving away the primary action. Do not record participants. Use the optional voice note for reach and accidental taps.
