"""The bounded Responses API transport for the Mac-hosted development relay."""

import http.client
import json
import re
from time import monotonic


MODEL = "gpt-4.1-mini"
MAX_RESPONSE_BYTES = 128_000
MAX_OUTPUT_TOKENS = 360


class GenerationError(Exception):
    """A sanitized failure safe to return to the local caller."""


def read_api_key(path):
    assignment = re.compile(r'^OPENAI_API_KEY\s*=\s*["\x27]?(sk-[\w-]+)["\x27]?\s*$')
    for line in path.read_text().splitlines():
        match = assignment.fullmatch(line)
        if match:
            return match[1]
    raise SystemExit("No OpenAI API key was found in the approved relay env file.")


def completed_response(stream):
    remaining = MAX_RESPONSE_BYTES
    deadline = monotonic() + 30
    while remaining > 0 and monotonic() < deadline:
        line = stream.readline(remaining + 1)
        remaining -= len(line)
        if not line or remaining < 0:
            break
        if not line.startswith(b"data:"):
            continue
        event = json.loads(line[5:])
        if event.get("type") in {"error", "response.failed", "response.incomplete"}:
            raise GenerationError("OpenAI did not complete the template response.")
        if event.get("type") == "response.completed" and event["response"].get("status") == "completed":
            return event["response"]
    raise GenerationError("No completed response arrived within the relay bounds.")


def request_openai(prompt, api_key):
    request = {
        "model": MODEL,
        "input": [{"role": "user", "content": prompt}],
        "instructions": "This is the final generation request. Return only the routine JSON object requested by the prompt.",
        "store": False,
        "stream": True,
        "max_output_tokens": MAX_OUTPUT_TOKENS,
        "text": {"format": {"type": "json_object"}},
    }
    upstream = http.client.HTTPSConnection("api.openai.com", timeout=15)
    try:
        upstream.request("POST", "/v1/responses", json.dumps(request).encode(), {
            "Authorization": f"Bearer {api_key}",
            "Content-Type": "application/json",
            "Accept": "text/event-stream",
        })
        with upstream.getresponse() as response:
            if response.status != 200:
                raise GenerationError(f"OpenAI returned HTTP {response.status} for template generation.")
            completed = completed_response(response)
        text = "".join(
            part["text"]
            for item in completed.get("output", []) if item.get("type") == "message"
            for part in item.get("content", []) if part.get("type") == "output_text"
        )
        template = json.loads(text)
        if not isinstance(template, dict):
            raise GenerationError("OpenAI returned a reply that was not a JSON object.")
        return json.dumps(template, ensure_ascii=False).encode(), completed.get("usage") or {}
    except (OSError, http.client.HTTPException):
        raise GenerationError("The relay could not complete its secure connection to OpenAI.") from None
    except (ValueError, KeyError, TypeError, AttributeError):
        raise GenerationError("OpenAI returned an invalid template.") from None
    finally:
        upstream.close()
