# ChatGPT plan usage on Oops All PRs

Reviewed December 6, 2026 against development commit `ff7e7e2`. The optional in-app connection is pending confirmation from OpenAI for the Android and iOS app with its Full Access purchase. The manual template exchange can proceed independently.

| Topic | Documented behavior and implications |
| --- | --- |
| Distribution and eligibility | OpenAI directs paid or remotely hosted apps to its interest form. The public repository and local-first architecture are relevant context, but the documented preview does not establish eligibility for this monetized store distribution. [Plan usage overview](https://developers.openai.com/siwc/token-sharing-open-source) |
| Native callbacks | The identity integration documents registered HTTPS app links and direct on-device exchange. The open-source plan-usage registration instead specifies an HTTP loopback callback. The documentation does not establish that the identity app-link flow can grant plan-usage scopes, or that the loopback flow is supported for a store-distributed mobile app. [Mobile identity](https://developers.openai.com/siwc/native-mobile) · [Plan usage registration](https://developers.openai.com/siwc/token-sharing-open-source/sign-in) |
| Registration and consent | The open-source flow dynamically issues a client ID for the user and workspace. It uses a stable opaque host ID and fresh state, nonce and PKCE. Direct inference requires the plan-usage scopes and user consent in addition to the identity grant. The approved registration route and scopes for this app still need confirmation. [Plan usage registration](https://developers.openai.com/siwc/token-sharing-open-source/sign-in) |
| Renewal and disconnect | The preview documents one-hour access tokens and rotating 30-day refresh tokens. Serialize renewal per session, store the newest replacement securely, and revoke the refresh token on disconnect. Verify Keychain and Keystore-backed storage, backup exclusion and revocation on the two platforms once a mobile route is approved. [Token reference](https://developers.openai.com/siwc/token-sharing-open-source/token-reference) · [Accounts and sessions](https://developers.openai.com/siwc/token-sharing-open-source/profiles-and-sessions) |
| Models and inference | The authorized account determines model availability. The documented public Responses API path requires streamed requests with `store: false` and an input array. Treat stream completion as necessary before validating and reviewing the response. Actual model access, structured-output support, usage accounting and limits remain unverified for this app. [Models and inference](https://developers.openai.com/siwc/token-sharing-open-source/models-and-inference) · [Preview limitations](https://developers.openai.com/siwc/token-sharing-open-source/preview-limitations) |

This was a documentation review. Live authorization, native callback delivery, token lifecycle and inference were untested on Android and iOS. No credentials or account access were used.

The owner approved the inquiry and OpenAI confirmed receipt of the interest form on December 6, 2026. The next step is provider confirmation of eligibility, native redirects and direct inference for the specific app. If confirmed, a prototype can verify consent, a streamed synthetic routine, account-specific usage and disconnect on both platforms before implementation.

## Separate API-key path

An OpenAI Platform project key can support a development test independently of the ChatGPT plan-usage preview. OpenAI directs mobile apps to keep API keys on a backend. A local relay on the developer's Mac could test real inference from the two simulators with synthetic prompts and a key held in the relay environment. A shipped connection would need a separate decision about who runs and authenticates the relay and whose Platform project pays for inference. [API authentication](https://developers.openai.com/api/reference/overview) · [API key safety](https://help.openai.com/en/articles/5112595-best-practices-for-api-key-safety)

Secure setup created a development project key in the owner-approved, Git-ignored `.env.local`. The normal debug app and simulated relay do not read it.

The owner approved a local-only simulated relay. It listens on `127.0.0.1:8769`, returns a deterministic template using the eligible exercise in the prompt's example, and has no upstream requests or credential configuration.

Run it from the repository root with `python3 tools/local_routine_relay.py`. After installing the debug app, opt in for the current launch:

```sh
adb -s <emulator> reverse tcp:8769 tcp:8769
adb -s <emulator> shell am start -S -n com.jjswigut.oopsallprs.android.debug/com.jjswigut.oopsallprs.MainActivity --ez local_routine_relay true
xcrun simctl terminate <simulator> com.jjswigut.oopsallprs.ios.debug
xcrun simctl launch <simulator> com.jjswigut.oopsallprs.ios.debug --local-routine-relay
```

In Train, prepare and preview a prompt with synthetic selections, then choose **Generate simulated template**. The reply goes through the same validator and editor as a pasted reply. Saving requires the usual Full Access check. Remove the Android port mapping with `adb -s <emulator> reverse --remove tcp:8769` and stop the relay when finished. The button appears only on opted-in debug launches. Run `python3 tools/test_local_routine_relay.py` to check the relay's HTTP contract.

On December 6, the Android emulator opened a simulated 30-second Plank in the editor. The iOS simulator opened a simulated draft from its Bench Press and Plank variation prompt. The database had zero saved simulated routines on either target before tapping Save. With the relay offline, iOS displayed the connection error and copied the same prompt successfully. An ordinary iOS launch offered prompt copying and hid simulated generation. The Android release manifest excluded the debug loopback setting. The relay HTTP tests and 708 shared unit tests passed.

On December 7, the local API smoke test sent one fixed synthetic prompt through the loopback relay to the OpenAI Responses API with streaming and `store: false`. GPT‑4.1 mini returned the expected 7-rep Bench Press with no load and a 25-second Plank. The API reported 150 input tokens and 138 output tokens. The smoke test opened a temporary loopback listener and stopped it on exit. The iOS simulator imported the returned template from Files and opened it in the routine editor. There was no saved routine before confirming Save. [Responses streaming guide](https://developers.openai.com/api/docs/guides/streaming-responses)

To repeat the terminal smoke test, run `python3 tools/live_routine_relay_smoke.py --output build/smoke/ios/openai-live-relay-reply.json`. It sends one fixed synthetic request, bounds output and waits for a completed response.

### Live generation from a debug build

Run these commands from the repository root. The token is an ephemeral relay credential. The OpenAI project key stays in `.env.local` on the Mac. Start the relay in a separate terminal after creating the token.

```sh
mkdir -p build/smoke/mobile-live
(umask 077; python3 -c 'import secrets; print(secrets.token_urlsafe(32))' > build/smoke/mobile-live/token)
python3 tools/local_routine_relay.py --live-token-file build/smoke/mobile-live/token --max-live-requests 2
```

Launch the installed debug app on each simulator with the token. Terminate an already running iOS app before relaunch.

```sh
adb -s <emulator> reverse tcp:8769 tcp:8769
adb -s <emulator> shell am start -S -n com.jjswigut.oopsallprs.android.debug/com.jjswigut.oopsallprs.MainActivity --es local_routine_relay_token "$(cat build/smoke/mobile-live/token)"
SIMCTL_CHILD_OOPS_LOCAL_ROUTINE_RELAY_TOKEN="$(cat build/smoke/mobile-live/token)" xcrun simctl launch <simulator> com.jjswigut.oopsallprs.ios.debug
```

Choose **Generate with OpenAI** after reviewing a synthetic preview. Each request counts against the relay's cap and uses the project API key. The relay logs token usage and status. The existing simulated launch instructions still work when starting the relay without the live token file. Stop the relay and remove the Android reverse mapping and temporary token after testing.

On December 7, both apps generated, reviewed and explicitly saved a template from a live response. iOS saved a 7-rep Bench Press with no weight. Android saved a 25-second Plank. SQLite confirmed the exact targets. GPT‑4.1 mini reported 784 input and 187 output tokens across the two calls. The simulator fixtures and temporary relay credential were cleaned up. Five relay tests and 708 shared tests passed.

Release verification compiled Android and built the unsigned iOS simulator bundle. The Android release activity bytecode excluded the relay launch extra and its merged manifest excluded the debug network rule. The iOS release app executable excluded the relay environment option, and the app bundle verifier passed.
