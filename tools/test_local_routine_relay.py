import http.client
import io
import json
import threading
import unittest
from http.server import ThreadingHTTPServer
from unittest.mock import patch

from live_routine_relay_smoke import BENCH, PLANK, SYNTHETIC_PROMPT, run_live_test
from local_routine_relay import HOST, MAX_PROMPT_BYTES, PATH, RelayHandler, live_handler
from openai_routine_generation import GenerationError, completed_response


class LocalRoutineRelayTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.server = ThreadingHTTPServer((HOST, 0), RelayHandler)
        cls.thread = threading.Thread(target=cls.server.serve_forever)
        cls.thread.start()

    @classmethod
    def tearDownClass(cls):
        cls.server.shutdown()
        cls.server.server_close()
        cls.thread.join()

    def request(self, body, headers=None, path=PATH):
        return self.send_to(self.server, body, headers, path)

    @staticmethod
    def send_to(server, body, headers=None, path=PATH):
        connection = http.client.HTTPConnection(HOST, server.server_port, timeout=3)
        try:
            connection.request("POST", path, body, headers={
                "Content-Type": "text/plain; charset=utf-8",
                "X-OopsAllPRs-Local-Test": "1",
                **(headers or {}),
            })
            response = connection.getresponse()
            return response.status, json.loads(response.read())
        finally:
            connection.close()

    def test_returns_the_app_examples_prescription_with_a_simulated_name(self):
        for reference, targets in [
            ("oopsallprs_baseline:bench press", {"reps": 8}),
            ("oopsallprs_baseline:plank", {"durationSeconds": 30}),
        ]:
            with self.subTest(reference=reference):
                example = {
                    "type": "oopsallprs.routine", "version": 1, "name": "Example template",
                    "weightUnit": "lb",
                    "exercises": [{"exerciseRef": reference, "restSeconds": 90, "sets": [targets]}],
                }
                prompt = "Synthetic request\n\n" + json.dumps(example, indent=4)
                self.assertEqual(self.request(prompt), (200, {**example, "name": "Simulated routine"}))

    def test_rejects_requests_outside_the_debug_contract(self):
        invalid_requests = [
            (b"x" * (MAX_PROMPT_BYTES + 1), {}, PATH, 413),
            (b"invalid", {}, PATH, 400),
            (b"\xff", {}, PATH, 400),
            (b"invalid", {"Origin": "https://example.com"}, PATH, 403),
            (b"invalid", {"Host": "example.com"}, PATH, 403),
            (b"invalid", {"X-OopsAllPRs-Local-Test": "0"}, PATH, 403),
            (b"invalid", {"Content-Type": "application/json"}, PATH, 415),
            (b"invalid", {}, "/unexpected", 404),
        ]
        for body, headers, path, status in invalid_requests:
            with self.subTest(headers=headers, path=path, status=status):
                self.assertEqual(self.request(body, headers, path)[0], status)

    def test_live_relay_requires_its_token_and_bounds_upstream_attempts(self):
        token = "t" * 32
        template = {
            "type": "oopsallprs.routine", "version": 1, "name": "Example template", "weightUnit": "lb",
            "exercises": [{"exerciseRef": PLANK, "restSeconds": 30, "sets": [{"durationSeconds": 25}]}],
        }
        prompt = "Synthetic Plan\n\n" + json.dumps(template, indent=4)
        headers = {"X-OopsAllPRs-Local-Test": token}
        with ThreadingHTTPServer((HOST, 0), live_handler("fake-key", token, 1)) as server:
            thread = threading.Thread(target=server.serve_forever)
            thread.start()
            try:
                with patch("local_routine_relay.request_openai", return_value=(json.dumps(template).encode(), {})) as api:
                    self.assertEqual(self.send_to(server, prompt)[0], 403)
                    self.assertEqual(self.send_to(server, "invalid", headers)[0], 400)
                    self.assertEqual(self.send_to(server, prompt, headers), (200, template))
                    self.assertEqual(self.send_to(server, prompt, headers)[0], 502)
                    api.assert_called_once_with(prompt, "fake-key")
            finally:
                server.shutdown()
                thread.join()


class LiveRoutineRelaySmokeTest(unittest.TestCase):
    def test_accepts_only_a_completed_stream_response(self):
        event = lambda payload: b"data: " + json.dumps(payload).encode() + b"\n\n"
        partial = event({"type": "response.output_text.delta", "delta": "{\"type\":"})
        complete = {"status": "completed", "output": []}
        terminal = event({"type": "response.completed", "response": complete})
        self.assertEqual(completed_response(io.BytesIO(partial + terminal)), complete)
        with self.assertRaises(GenerationError):
            completed_response(io.BytesIO(partial))
        with self.assertRaises(GenerationError):
            completed_response(io.BytesIO(partial + event({"type": "response.incomplete"})))

    def test_sends_one_synthetic_prompt_through_the_live_test_relay(self):
        template = {
            "type": "oopsallprs.routine", "version": 1, "name": "Relay Smoke Routine", "weightUnit": "lb",
            "exercises": [
                {"exerciseRef": BENCH, "restSeconds": 90, "sets": [{"reps": 7}]},
                {"exerciseRef": PLANK, "restSeconds": 30, "sets": [{"durationSeconds": 25}]},
            ],
        }
        usage = {"input_tokens": 50, "output_tokens": 40}
        with patch("live_routine_relay_smoke.request_openai", return_value=(json.dumps(template).encode(), usage)) as upstream:
            self.assertEqual(run_live_test("fake-test-key"), (template, usage))
        upstream.assert_called_once_with(SYNTHETIC_PROMPT, "fake-test-key")


if __name__ == "__main__":
    unittest.main()
