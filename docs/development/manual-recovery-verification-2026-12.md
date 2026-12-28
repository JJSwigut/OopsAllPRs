# Manual recovery and trial usage

This feature branch keeps manual backup, manual restore and export free. The lifetime unlock covers unlimited logging and linked backup. The September owner decision brief described a stricter alternative for imports. This branch uses the following behavior for review.

## Recovery rules

- Restore replaces local workout history after a safety copy. It preserves the highest of the local usage, the usage carried by the backup and the number of completed workouts in the file, capped at ten. Repeated restores of the same history do not add its count again.
- Backup JSON carries an optional `trialWorkoutsUsed` value from zero through ten. Earlier files rely on history and the existing local allowance. The app checks purchase status separately.
- Deleting history does not refund used slots. After the trial, an active workout can be reviewed, discarded or finished with its logged sets. Additional sets and edits require an unlock. Restoring an already completed active session cannot reopen it for free logging.
- Files are user-controlled and readable. A clean installation cannot know about usage missing from an edited or older file, or from a previous installation when no file is restored. The app has no account or central trial ledger.

## Verification on synthetic data

1. Start with a clean Android installation without the debug demo seed. Log a Bench Press workout and save a backup. Complete nine more workouts. Attempt another repeat and verify the unlock prompt.
2. Restore the first file through the iOS simulator's native SQL repository, check the completed workout for equality and usage for one, and export it again. Restore that file on the exhausted Android installation. Confirm that one workout is visible, ten slots remain used, and starting another workout is blocked.
3. Clear the disposable Android installation's app data and restore the ten-workout safety copy created in step 2. Verify ten completed workouts, ten slots used, no paid entitlement and the unlock prompt on Repeat.
4. Check Train at 1080 × 2400 and 840 × 1600 with 200% text. Verify both actions and all tab labels remain visible.

The native transfer used a temporary Kotlin test harness. Android exercised the document picker. iOS Files, live store accounts, physical-device accessibility and notification delivery still need separate checks.
