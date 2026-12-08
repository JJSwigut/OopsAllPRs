#!/usr/bin/env python3
"""Send one fixed synthetic routine prompt through the loopback relay."""

import argparse
import http.client
import json
import secrets
import threading
from http.server import ThreadingHTTPServer
from pathlib import Path

from local_routine_relay import HOST, PATH, RelayHandler
from openai_routine_generation import GenerationError, MODEL, read_api_key, request_openai


BENCH = "oopsallprs_baseline:bench press"
PLANK = "oopsallprs_baseline:plank"
SYNTHETIC_PROMPT = f"""Synthetic test. No personal data or workout history is included.
Create a template named Relay Smoke Routine in lb.
Use a single 7-rep set of Bench Press and omit its weight. Use 90 seconds of rest.
Then use one 25-second Plank with 30 seconds of rest.
Use these exact catalog references: {BENCH} and {PLANK}.
Return one JSON object with type oopsallprs.routine, version 1, name, weightUnit,
and exercises. Each exercise has exerciseRef, restSeconds, and sets.
Use reps for Bench Press and durationSeconds for Plank.
Return JSON only without a code fence.
"""


def check_template(template):
    if template != {
        "type": "oopsallprs.routine", "version": 1, "name": "Relay Smoke Routine", "weightUnit": "lb",
        "exercises": [
            {"exerciseRef": BENCH, "restSeconds": 90, "sets": [{"reps": 7}]},
            {"exerciseRef": PLANK, "restSeconds": 30, "sets": [{"durationSeconds": 25}]},
        ],
    }:
        raise GenerationError("The generated template did not match the synthetic exercise and target checks.")


def run_live_test(api_key):
    usage = {}
    attempt_lock = threading.Lock()
    attempted = False

    class LiveSmokeHandler(RelayHandler):
        test_token = secrets.token_urlsafe(24)

        def generate(self, prompt):
            nonlocal attempted
            if prompt != SYNTHETIC_PROMPT:
                raise GenerationError("This live relay only accepts the fixed synthetic test prompt.")
            with attempt_lock:
                if attempted:
                    raise GenerationError("The single live test request has already been attempted.")
                attempted = True
            reply, response_usage = request_openai(prompt, api_key)
            usage.update(response_usage)
            return reply

    with ThreadingHTTPServer((HOST, 0), LiveSmokeHandler) as relay:
        thread = threading.Thread(target=relay.serve_forever)
        thread.start()
        client = http.client.HTTPConnection(HOST, relay.server_port, timeout=40)
        try:
            client.request("POST", PATH, SYNTHETIC_PROMPT.encode(), {
                "Content-Type": "text/plain; charset=utf-8",
                "X-OopsAllPRs-Local-Test": LiveSmokeHandler.test_token,
            })
            with client.getresponse() as response:
                reply = json.load(response)
                if response.status != 200:
                    raise GenerationError(reply["error"])
            check_template(reply)
            return reply, usage
        finally:
            client.close()
            relay.shutdown()
            thread.join()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    env_path = Path(__file__).resolve().parents[1] / ".env.local"
    try:
        template, usage = run_live_test(read_api_key(env_path))
    except (GenerationError, OSError) as error:
        raise SystemExit(str(error)) from None
    args.output.write_text(json.dumps(template, indent=2) + "\n")
    print(f"One live loopback request completed with {MODEL}.")
    print(f"Tokens: {usage.get('input_tokens', 'unknown')} input, {usage.get('output_tokens', 'unknown')} output.")
    print(f"Verified reply written to {args.output}.")


if __name__ == "__main__":
    main()
