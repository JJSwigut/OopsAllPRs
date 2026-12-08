#!/usr/bin/env python3
"""Serve simulated or explicitly enabled live routine replies over loopback."""

import argparse
import json
import re
import secrets
import threading
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

from openai_routine_generation import GenerationError, MODEL, read_api_key, request_openai


HOST = "127.0.0.1"
PORT = 8769
PATH = "/v1/routine"
MAX_PROMPT_BYTES = 48_000 * 4


def simulated_reply(prompt):
    # The app puts a valid example for an eligible exercise at the end.
    _, separator, example = prompt.rpartition("\n{")
    if not separator:
        raise ValueError("missing routine example")
    template = json.loads("{" + example)
    if not isinstance(template, dict) or template.get("type") != "oopsallprs.routine" or template.get("version") != 1:
        raise ValueError("missing version 1 routine example")
    if not isinstance(template.get("exercises"), list) or len(template["exercises"]) != 1:
        raise ValueError("expected one exercise in the example")
    template["name"] = "Simulated routine"
    return json.dumps(template, ensure_ascii=False).encode("utf-8")


class RelayHandler(BaseHTTPRequestHandler):
    timeout = 5
    test_token = "1"
    generate = staticmethod(simulated_reply)

    def log_message(self, *_):
        # The simulator fixture has no request log or storage.
        pass

    def reply(self, status, body):
        self.send_response(status)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", "no-store")
        self.end_headers()
        self.wfile.write(body)

    def do_POST(self):
        if self.path != PATH:
            self.reply(404, b'{"error":"Unknown endpoint"}')
            return
        if (
            self.headers.get_all("Host") != [f"{HOST}:{self.server.server_port}"]
            or self.headers.get("Origin") is not None
            or not self.accepts_token()
        ):
            self.reply(403, b'{"error":"Local debug requests only"}')
            return
        if self.headers.get_content_type() != "text/plain" or self.headers.get("Transfer-Encoding") is not None:
            self.reply(415, b'{"error":"Expected a plain UTF-8 prompt"}')
            return
        lengths = self.headers.get_all("Content-Length", [])
        if len(lengths) != 1 or not lengths[0].isdigit() or len(lengths[0]) > 8:
            self.reply(411, b'{"error":"Expected a bounded request body"}')
            return
        length = int(lengths[0])
        if not 0 < length <= MAX_PROMPT_BYTES:
            self.reply(413, b'{"error":"Prompt exceeds the relay limit"}')
            return
        try:
            body = self.rfile.read(length)
            if len(body) != length:
                raise ValueError("incomplete prompt")
            response = self.generate(body.decode("utf-8"))
        except GenerationError as error:
            self.reply(502, json.dumps({"error": str(error)}).encode("utf-8"))
            return
        except (ValueError, RecursionError):
            self.reply(400, b'{"error":"Invalid template prompt"}')
            return
        except TimeoutError:
            self.reply(408, b'{"error":"Prompt timed out"}')
            return
        self.reply(200, response)

    def accepts_token(self):
        tokens = self.headers.get_all("X-OopsAllPRs-Local-Test", [])
        return len(tokens) == 1 and secrets.compare_digest(tokens[0].encode("latin-1"), self.test_token.encode())


def live_handler(api_key, token, max_requests):
    attempt_lock = threading.Lock()
    attempts = 0

    class LiveRoutineHandler(RelayHandler):
        test_token = token

        def generate(self, prompt):
            nonlocal attempts
            # Only forward complete planning prompts emitted by the app.
            simulated_reply(prompt)
            with attempt_lock:
                if attempts >= max_requests:
                    raise GenerationError("The live relay request limit was reached.")
                attempts += 1
                attempt = attempts
            try:
                reply, usage = request_openai(prompt, api_key)
            except GenerationError as error:
                print(f"Live request {attempt} failed: {error}", flush=True)
                raise
            print(
                f"Live request {attempt} completed with {MODEL}: "
                f"{usage.get('input_tokens', 'unknown')} input, "
                f"{usage.get('output_tokens', 'unknown')} output tokens.",
                flush=True,
            )
            return reply

    return LiveRoutineHandler


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--live-token-file", type=Path, help="Read an ephemeral debug token and use the OpenAI API.")
    parser.add_argument("--max-live-requests", type=int, default=1)
    args = parser.parse_args()
    handler = RelayHandler
    if args.live_token_file is not None:
        token = args.live_token_file.read_text().strip()
        if re.fullmatch(r"[A-Za-z0-9_-]{32,128}", token) is None or not 1 <= args.max_live_requests <= 10:
            parser.error("Live mode requires a valid debug token and a request limit between 1 and 10.")
        env_path = Path(__file__).resolve().parents[1] / ".env.local"
        handler = live_handler(read_api_key(env_path), token, args.max_live_requests)
    mode = "Live OpenAI" if args.live_token_file is not None else "Simulated"
    with ThreadingHTTPServer((HOST, PORT), handler) as relay:
        print(f"{mode} routine relay listening on http://{HOST}:{PORT}{PATH}", flush=True)
        try:
            relay.serve_forever()
        except KeyboardInterrupt:
            pass


if __name__ == "__main__":
    main()
