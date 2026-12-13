# Training experience review · 13 December 2026

Starting point is development 75dfbbb. A clean Android API 35 walkthrough with developer seed data disabled reproduced an untouched 0 lb bench record, a stale next draft after a correction, three records on a single first set and a first-workout prompt after a saved session. A separate seeded run showed an estimated bench increase of 15.8% obscured by the overall median of zero across three lifts.

## Product decisions for this iteration

- Let someone start logging immediately, without an account, onboarding or routine. Repeat from Train and History with unlogged targets, never copied accomplishments.
- A required external load needs input. Keep bodyweight, time, distance and optional loads distinct. Correct untouched defaults without clobbering user edits.
- Show the actual effort prominently. Explain a first performance, a match or improvement before displaying a derived estimate. Retain the underlying evidence and access to source workouts.
- Keep CSV readable and available to everyone. Separate manual file recovery from paid linked sync. Purchase status stays on the device and a restore must never replenish spent trial workouts.
- Preserve the lifetime offer and keep AI work deferred. No new collection, hosted service or subscription.
- Take the workout records and Android notification routing from PR 35. Hold the proposed iOS completion notifications until authorization follows explicit user intent.

## Acceptance checks

| Journey | What to check |
| --- | --- |
| Empty history | Start opens the exercise picker. Back leaves a usable session. Required weight starts blank and a missing load cannot earn a record. |
| Edit | Correct the last set and verify the untouched next input. Repeat after manually editing the next input and confirm the edit survives. |
| Repeat | Start the previous workout in one tap. Check exercises and targets, blank timing and no logged sets. Open an older workout from History and try again. |
| Progress | Compare first, matched and improved performances. Check display units and the source workout behind each estimate. |
| Portability | On a free install create and restore a manual file. Check safety copy, local access state and counts. Check that paid automatic sync stays off. |
| Accessibility | Check small screens, large text, TalkBack and VoiceOver. Confirm controls have unique names and the latest logged set is visible. |

## Follow-up study

Use the first-session usability study kit with new participants. Measure unaided time to first logged set (target under 20 seconds), an identical set (one tap), and finding out which lift changed (under five seconds). Record confusion locally. Emulator timings are not evidence of human task completion.

## Related work

- [First-session study](first-session-usability-study-kit-2026-09.md)
- [Earlier commercial and recovery decisions](owner-decision-brief-2026-09.md)
- [Workout summary research](workout-summary-ux-2026-09.md)

## Local verification

- The shared Android test run passed 734 tests with zero skips. SQLDelight migration verification and debug APK assembly passed. Debug lint reported zero errors and 54 warnings across shared and Android app modules.
- A disposable API 35 emulator used a debug copy with developer seeding disabled. Starting from Train opened the suggested exercises. Tapping the Bench Press row worked. Zero was rejected, and returning to a session retained a 135 lb draft.
- A first set of 135 lb × 5 appeared as a baseline. Repeating from History opened a session with no logged sets and the prior target. Finishing an identical set showed “Matched last time”. Repeat from Train opened the same target. Raising the load to 140 lb, logging, and editing it to 145 lb updated the next draft and the Progress headline. The PR dialog showed the 135 lb best from completed sessions.
- Exported three workouts to JSON, cleared the disposable app, restored after confirming and saving a separate safety file, and verified all three rows in History, three free workouts used, and no linked file. A later preview compared three local workouts to an empty backup. Cancel retained the local session history.
- Physical gym use, accessibility services, store purchases, iOS file-provider round trips and cross-device transfers still need real-world checks. Optional backup encryption and voice improvements remain separate from this change.
- The iOS 27 debug build compiled. The first final simulator launch produced a blank 15-second capture. A fresh iPhone 18 Pro simulator running the same binary passed the same image check and showed the seeded Train screen. Investigate startup variance before release.
