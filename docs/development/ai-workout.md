# One workout from a file

On Train, choose **Ask AI** when there is no active workout. Choose **Prepare prompt** and preview the Markdown. Making the file requires no account, model, network or server. Share the file or copy its contents into an assistant you choose. Add any limits to the same message, for example “I have 30 minutes and dumbbells only.”

Return to **Ask AI → Enter AI response** even if the app restarted. Choose a JSON or plain text file, or paste the answer and choose **Review workout**. Check the exercises, weights, rest and reps. Cancel discards the draft. Save creates a routine. Save and start workout creates the routine and applies the regular workout limits. The targets are unlogged until confirmed.

## What leaves the app

The prompt contains an exercise catalog with equipment and logging modes, and up to 100 completed workouts within 90 days. Each includes at most 30 exercises and 20 logged sets per exercise. It excludes archived exercises, unused custom exercises, profile data, private notes, backup files and purchase information. Custom exercise names in the history are visible. Review before copying or sharing. Other apps and AI providers can retain data you send them.

Only built-in exercises have portable identifiers. Custom exercises require the original local catalog. The response describes a single new routine using weighted, bodyweight or timed targets. It cannot edit history, grant access, change settings or overwrite a routine. The app accepts UTF-8 JSON up to 128 KiB, optionally enclosed in one Markdown JSON fence. Follow the contract and example in the prompt. Unknown exercises, duplicate fields and incompatible targets must be corrected before review.

## Verification

Use the synthetic [.maestro/workout.json](../../.maestro/workout.json) for a bench press target of 7 reps at 135 lb. Confirm the result in pounds and kilograms. Try a second response with a missing exercise, repeat the import and cancel, then confirm history is unchanged. The hosted flow covers Android document selection and iPhone text entry. Check native share targets, cancellation, a cloud-backed Files location and a real assistant on physical devices with synthetic data before release.
