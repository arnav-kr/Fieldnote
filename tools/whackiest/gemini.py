"""Minimal Gemini REST client (Python standard library only).

The API key is read from the GEMINI_API_KEY environment variable and is only
ever sent in a request header. It is never logged or written to disk.
"""

from __future__ import annotations

import json
import os
import re
import sys
import time
import urllib.error
import urllib.request

API_ROOT = "https://generativelanguage.googleapis.com/v1beta"

# Used when model discovery fails. Discovery normally finds newer models first.
STATIC_CANDIDATES = [
    "gemini-flash-latest",
    "gemini-flash-lite-latest",
]

_SKIP_WORDS = ("tts", "image", "audio", "live", "embedding", "vision", "computer-use",
               "robotics", "transcribe", "customtools", "thinking", "omni", "nano")


class GeminiError(RuntimeError):
    pass


def api_key() -> str | None:
    key = os.environ.get("GEMINI_API_KEY", "").strip()
    return key or None


def available() -> bool:
    return api_key() is not None and os.environ.get("WHACKIEST_OFFLINE", "") not in ("1", "true")


def _request(url: str, body: dict | None, timeout: float) -> dict:
    data = json.dumps(body).encode() if body is not None else None
    req = urllib.request.Request(url, data=data, method="POST" if data else "GET")
    req.add_header("x-goog-api-key", api_key() or "")
    req.add_header("Content-Type", "application/json")
    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            return json.loads(resp.read().decode())
    except urllib.error.HTTPError as exc:
        try:
            message = json.loads(exc.read().decode()).get("error", {}).get("message", "")
        except Exception:  # noqa: BLE001
            message = ""
        raise GeminiError(f"HTTP {exc.code}: {message[:200]}") from None
    except (urllib.error.URLError, TimeoutError, OSError) as exc:
        raise GeminiError(f"network error: {exc}") from None


def _version_key(name: str) -> tuple:
    nums = re.findall(r"(\d+(?:\.\d+)?)", name)
    version = float(nums[0]) if nums else 0.0
    lite = "lite" in name
    preview = "preview" in name or "exp" in name
    return (not lite, not preview, version)


def candidate_models(timeout: float = 8.0, prefer_lite: bool = False) -> list[str]:
    """Return text models to try, best first.

    WHACKIEST_GEMINI_MODEL pins a model. Otherwise the model list is fetched and
    stable flash models are ranked newest first, then lite models as backups.
    """
    pinned = os.environ.get("WHACKIEST_GEMINI_MODEL", "").strip()
    if pinned:
        return [pinned.removeprefix("models/")]
    try:
        listing = _request(f"{API_ROOT}/models?pageSize=200", None, timeout)
        names = []
        for model in listing.get("models", []):
            name = model.get("name", "").removeprefix("models/")
            methods = model.get("supportedGenerationMethods") or []
            if "generateContent" not in methods or "flash" not in name:
                continue
            if not name.startswith("gemini-") or any(w in name for w in _SKIP_WORDS):
                continue
            names.append(name)
        names.sort(key=_version_key, reverse=True)
        flash = [n for n in names if "lite" not in n][:4]
        lite = [n for n in names if "lite" in n][:3]
        ordered = lite + flash if prefer_lite else flash + lite
        for alias in STATIC_CANDIDATES:
            if alias not in ordered:
                ordered.append(alias)
        return ordered
    except GeminiError:
        return list(STATIC_CANDIDATES)


def generate(prompt: str, *, system: str | None = None, json_mode: bool = False,
             temperature: float = 0.3, budget_seconds: float = 25.0,
             request_timeout: float = 20.0, verbose: bool = False,
             prefer_lite: bool = False) -> tuple[str, str]:
    """Generate text. Returns (text, model). Raises GeminiError when every model fails.

    Busy or retired models are skipped, so the call keeps working as Google
    rotates model names. prefer_lite tries the faster lite models first, which
    suits short tasks such as commit messages.
    """
    if not available():
        raise GeminiError("GEMINI_API_KEY is not set")
    deadline = time.monotonic() + budget_seconds
    body: dict = {
        "contents": [{"role": "user", "parts": [{"text": prompt}]}],
        "generationConfig": {"temperature": temperature},
    }
    if system:
        body["systemInstruction"] = {"parts": [{"text": system}]}
    if json_mode:
        body["generationConfig"]["responseMimeType"] = "application/json"
    errors = []
    models = candidate_models(timeout=min(8.0, budget_seconds / 3), prefer_lite=prefer_lite)
    for attempt in range(2):
        for model in models:
            remaining = deadline - time.monotonic()
            if remaining < 2:
                break
            try:
                result = _request(f"{API_ROOT}/models/{model}:generateContent", body,
                                  min(request_timeout, remaining))
                parts = result["candidates"][0]["content"]["parts"]
                text = "".join(p.get("text", "") for p in parts if not p.get("thought"))
                if text.strip():
                    return text, model
                errors.append(f"{model}: empty response")
            except GeminiError as exc:
                errors.append(f"{model}: {exc}")
                if verbose:
                    print(f"[gemini] {model} unavailable ({exc})", file=sys.stderr)
            except (KeyError, IndexError, TypeError):
                errors.append(f"{model}: unexpected response")
        if time.monotonic() > deadline - 2:
            break
        time.sleep(min(3.0, max(0.0, deadline - time.monotonic() - 2)))
    raise GeminiError("; ".join(errors[-4:]) or "no model answered in time")


def parse_json(text: str) -> dict:
    text = text.strip()
    fenced = re.match(r"^```(?:json)?\s*(.*?)\s*```$", text, re.S)
    if fenced:
        text = fenced.group(1)
    start, end = text.find("{"), text.rfind("}")
    if start == -1 or end == -1:
        raise GeminiError("response was not JSON")
    return json.loads(text[start:end + 1])
