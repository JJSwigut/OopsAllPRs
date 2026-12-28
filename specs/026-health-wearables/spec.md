# Optional workout sharing and wrist alerts

**Status** Deferred for future consideration. Outside the current Android and iOS release.
**Branch** `swiggy/026-health-wearables` · **Created** 2026-12-28

A lifter can finish a workout once and see it in compatible health apps. A separate wrist cue can signal the end of rest without picking up the phone. Both choices stay out of onboarding.

## User Scenarios & Testing

### 1. Share one finished workout (P1)

**Value** Save re-entry while keeping detailed training history private.
**Independent test** Use an Android phone with Health Connect and no watch.

1. With sharing off, log a workout. No permission request appears and nothing is shared.
2. Enable “Share finished workouts” in Settings. Show a sample summary, explain that authorized apps may retain copies, and request permission only to write exercise sessions.
3. Log five minutes on a bike, bench sets alternating with two minutes of jump rope, and a timed plank. Finish once. The phone retains every entry. Health Connect receives one strength workout with the actual start and end times, including rests. A bike-only session is cycling.
4. Inspect the summary. It contains no custom title, notes, set details, estimated calories or biometrics. Earlier, active and discarded workouts are absent.

### 2. Stay in control of copies (P1)

**Value** A failed handoff must never cost a workout.
**Independent test** Revoke access, finish offline, reopen the app and reconnect.

1. Denial, missing support or revoked access leaves logging, history, exports and progress usable. Show a quiet status on the saved workout with an explicit retry where applicable.
2. Retry twice after an interrupted confirmation. Only one copy exists. Edit its duration and confirm the same copy updates. Delete it while connected and confirm only the copy created by this app disappears.
3. Turn sharing off. Stop pending sends and future updates. Explain how to remove earlier copies. Reconnecting never silently replays past workouts.
4. Record the same session on Pixel Watch and enable Oura import. Inspect each source separately. Offer guidance to choose one recorder if duplicates occur. Never delete another app’s record.

### 3. Feel the interval end (P2, separate experiment)

**Value** Keep the phone in a pocket between sets.
**Independent test** Leave health sharing disabled. Pair a Pixel Watch and allow alerts.

1. With the phone locked, finish one rest and one timed activity. Verify one completion cue per interval on the watch under supported settings.
2. Cancel or restart a timer. No alert fires at its old deadline. With alerts muted or the watch disconnected, the phone timer still works and no stale cue plays on reconnection.

### Edge cases

- A workout crosses midnight or a time-zone change. Preserve elapsed time and both endpoints.
- If an edit or removal fails, identify the unsynced change and offer retry or manual removal. Never restore a deleted local workout.
- Restoring a backup on another device starts with sharing off. No restored session is automatically sent.

## Requirements

- **FR-01** Sharing and wrist cues are independent, optional and off by default. Neither requires an app account, subscription, server or extra step during logging.
- **FR-02** Share only new completed summaries with the fields and classification in scenario 1. Use a generic workout type for sessions without a clear category.
- **FR-03** Save locally first. Repeated sends, edits and removals affect only the corresponding app-created copy. Show failed actions without blocking the next workout.
- **FR-04** Honor disconnection immediately. Keep health sharing separate from backups and AI files. Never read health history or send wearable data to AI in this scope.
- **FR-05** Wrist cues must pass scenario 3 independently before being advertised. Do not promise live watch controls or delivery through Health Connect.
- **FR-06** Document observed behavior with watch-only, ring-only and overlapping recordings before naming a supported integration.

### Key entities

The local workout owns the full log. A shared summary represents one completed workout. Its sharing status describes the last confirmed action. An interval belongs to one running timer and expires on cancellation.

## Success Criteria

- Across ten mixed workouts with repeated retries, ten distinct summaries appear, each with the correct duration and zero private fields.
- Across permission denial, offline completion, revocation and restoration, all four local histories remain correct and no unexpected sharing occurs.
- Across five rests and five timed activities with wrist alerts enabled, each completed interval produces one timely cue. Five cancelled intervals produce none.
- With both features off, starting, logging and finishing require zero additional taps.

## Assumptions and dependencies

Health Connect shares records with compatible apps. Each recipient controls its display, copies and duplicate handling. Test Oura with an eligible membership and record import timing and overlap behavior. Oura membership must never gate this app. Validate permissions, data disclosures and device behavior again before implementation.

Future decisions include Apple Health parity, a dedicated watch app, live logging and optional recovery insights. Each requires separate scope and consent. No direct ring connection, readiness scoring, historical import or cloud service is included.

## Constitution Alignment

Local history stays authoritative and portable. The app remains usable offline for a one-time purchase. Test disclosures and controls with screen readers and large text. Require real-device evidence before making compatibility claims.

## References

[Health Connect availability](https://developer.android.com/health-and-fitness/health-connect/availability) · [Wear OS notification bridging](https://developer.android.com/training/wearables/notifications/bridger) · [Oura integration](https://support.ouraring.com/hc/en-us/articles/10786105824531-Health-Connect-by-Android-Integration) · [Oura activity detection](https://support.ouraring.com/hc/en-us/articles/360063022993-Automatic-Activity-Detection)
