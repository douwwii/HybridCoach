"""Single-profile HybridCoach API bridge. Expose behind a TLS reverse proxy."""

import base64
import hashlib
import hmac
import json
import os
import threading
import secrets
import time
import urllib.error
import urllib.request
from urllib.parse import parse_qs, urlencode, urlsplit
from pathlib import Path
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

INPUT_LIMIT = 400_000
OUTPUT_LIMIT = 350_000
MAX_IN_FLIGHT = 2

PROMPT = (Path(__file__).resolve().parents[1] / "app/src/main/assets/coach_prompt.txt").read_text(encoding="utf-8").strip()


class ProviderError(Exception):
    def __init__(self, status):
        self.status = status


def upstream(url, headers, body):
    request = urllib.request.Request(
        url, data=json.dumps(body).encode(), headers={"Content-Type": "application/json", **headers}
    )
    try:
        with urllib.request.urlopen(request, timeout=100) as response:
            result = response.read(OUTPUT_LIMIT + 1)
            if len(result) > OUTPUT_LIMIT:
                raise ProviderError(502)
            return json.loads(result)
    except urllib.error.HTTPError as error:
        raise ProviderError(429 if error.code == 429 else 502) from None
    except (OSError, ValueError, RecursionError):
        raise ProviderError(502) from None


def generate(provider, context, messages, linked_profile=None):
    transcript = [
        {"role": "user" if message["user"] else "assistant", "content": message["text"]}
        for message in messages
    ]
    system = f"{PROMPT}\n\nDonnées de l'application (JSON) :\n{json.dumps(context, ensure_ascii=False)}"
    if provider == "OpenAI":
        key = os.getenv("OPENAI_API_KEY")
        model = os.getenv("OPENAI_MODEL")
        if not key or not model:
            raise ProviderError(503)
        response = upstream(
            "https://api.openai.com/v1/responses", {"Authorization": f"Bearer {key}"},
            {"model": model, "store": False, "instructions": system, "input": transcript,
             "max_output_tokens": 18000, "text": {"format": {"type": "json_object"}}},
        )
        if response.get("status") != "completed":
            raise ProviderError(502)
        fragments = (
            block["text"]
            for item in response.get("output", [])
            if item.get("type") == "message"
            for block in item.get("content", [])
            if block.get("type") == "output_text"
        )
    else:
        key = os.getenv("ANTHROPIC_API_KEY")
        model = os.getenv("ANTHROPIC_MODEL")
        if not model or (not key and not linked_profile):
            raise ProviderError(503)
        headers = {"anthropic-version": "2023-06-01"}
        body = {"model": model, "max_tokens": 18000, "system": system, "messages": transcript}
        if linked_profile:
            headers.update({
                "Authorization": "Bearer " + credential_file("CLAUDE_OPERATOR_TOKEN_FILE"),
                "anthropic-beta": "user-profiles-billing-2026-10-01",
                "anthropic-user-profile-id": linked_profile,
            })
            body["billing_policy"] = {"type": "billing_policy", "bill_to": "user_profile"}
        else:
            headers["x-api-key"] = key
        response = upstream("https://api.anthropic.com/v1/messages", headers, body)
        if response.get("stop_reason") != "end_turn":
            raise ProviderError(502)
        fragments = (block["text"] for block in response.get("content", []) if block.get("type") == "text")
    text = "".join(fragments).strip()
    if text.startswith("```") and text.endswith("```"):
        text = text.partition("\n")[2][:-3].strip()
    reply = json.loads(text)
    if not isinstance(reply, dict) or not isinstance(reply.get("answer"), str):
        raise ProviderError(502)
    return reply


def credential_file(name):
    try:
        value = Path(os.environ[name]).read_text().strip()
        if value:
            return value
    except (OSError, KeyError):
        pass
    raise ProviderError(503)


class ClaudeBilling:
    def __init__(self):
        self.lock = threading.Lock()
        self.pending = None
        self.client = os.getenv("CLAUDE_LINK_CLIENT_ID")
        self.profile = os.getenv("CLAUDE_LINK_PROFILE_ID")
        self.redirect = os.getenv("CLAUDE_LINK_REDIRECT")
        self.record = Path(os.getenv("CLAUDE_LINK_RECORD", ".local/claude-link.json"))

    def credentials(self):
        if not self.client or not self.profile or not self.redirect or not self.redirect.startswith("https://"):
            raise ProviderError(503)
        return {
            "client_id": self.client, "redirect_uri": self.redirect,
            "client_assertion_type": "urn:ietf:params:oauth:client-assertion-type:jwt-bearer",
            "client_assertion": credential_file("CLAUDE_CLIENT_ASSERTION_FILE"),
        }

    def start(self):
        with self.lock:
            state = secrets.token_urlsafe(32)
            verifier = secrets.token_urlsafe(64)
            challenge = base64.urlsafe_b64encode(hashlib.sha256(verifier.encode()).digest()).decode().rstrip("=")
            response = upstream("https://auth.claude.com/v1/oauth/par", {}, {
                **self.credentials(),
                "response_type": "code", "scope": "billing:attribution",
                "connection_type": "organization_shared", "connection_auth_target": "platform",
                "user_profile_id": self.profile, "state": state,
                "code_challenge": challenge, "code_challenge_method": "S256",
            })
            self.pending = (state, verifier, time.monotonic() + 600)
            return "https://auth.claude.com/oauth/authorize?" + urlencode({
                "client_id": self.client, "request_uri": response["request_uri"],
            })

    def callback(self, query):
        with self.lock:
            if not self.pending:
                raise ProviderError(400)
            expected, verifier, expiry = self.pending
            state = query.get("state", [""])[0]
            issuer = query.get("iss", [""])[0]
            if expiry < time.monotonic() or not hmac.compare_digest(state.encode(), expected.encode()):
                raise ProviderError(400)
            if issuer != "https://identity.anthropic.com/users":
                raise ProviderError(400)
            self.pending = None
            if "error" in query or not query.get("code"):
                raise ProviderError(403)
            response = upstream("https://auth.claude.com/v1/oauth/token", {}, {
                **self.credentials(), "grant_type": "authorization_code",
                "code": query["code"][0], "code_verifier": verifier,
            })
            connection_id = response["connection_id"]
            self.record.parent.mkdir(mode=0o700, parents=True, exist_ok=True)
            tmp = self.record.with_suffix(".tmp")
            with os.fdopen(os.open(tmp, os.O_CREAT | os.O_TRUNC | os.O_WRONLY, 0o600), "w") as file:
                json.dump({"connection_id": connection_id, "profile": self.profile}, file)
            tmp.replace(self.record)

    def linked(self):
        try:
            record = json.loads(self.record.read_text())
            return bool(record.get("connection_id")) and record.get("profile") == self.profile
        except (OSError, ValueError):
            return False

    def forget(self):
        with self.lock:
            self.pending = None
            self.record.unlink(missing_ok=True)


class Handler(BaseHTTPRequestHandler):
    def log_message(self, *_):
        pass

    def send_json(self, status, data):
        body = json.dumps(data, ensure_ascii=False).encode()
        if len(body) > OUTPUT_LIMIT:
            status, body = 502, b'{"error":"response_too_large"}'
        self.send_response(status)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Cache-Control", "no-store")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self):
        parts = urlsplit(self.path)
        if parts.path != "/claude/billing/callback":
            self.send_json(404, {"error": "not_found"})
            return
        try:
            self.server.billing.callback(parse_qs(parts.query, max_num_fields=12))
        except ProviderError as error:
            self.send_json(error.status, {"message": "Connexion Claude interrompue. Retournez dans HybridCoach."})
        except (ValueError, KeyError, OSError):
            self.send_json(502, {"message": "Connexion Claude indisponible. Retournez dans HybridCoach."})
        else:
            self.send_json(200, {"message": "Claude Console connecté. Retournez dans HybridCoach."})

    def do_POST(self):
        if self.path not in ("/v1/coach", "/v1/claude/start", "/v1/claude/status", "/v1/claude/forget"):
            self.send_json(404, {"error": "not_found"})
            return
        expected = "Bearer " + self.server.access_token
        if not hmac.compare_digest(self.headers.get("Authorization", "").encode(), expected.encode()):
            self.send_json(401, {"error": "unauthorized"})
            return
        billing = self.server.billing
        if self.path != "/v1/coach":
            try:
                if self.path == "/v1/claude/start":
                    self.send_json(200, {"approvalUrl": billing.start()})
                elif self.path == "/v1/claude/status":
                    self.send_json(200, {"linked": billing.linked()})
                else:
                    billing.forget()
                    self.send_json(200, {"linked": False})
            except ProviderError as error:
                self.send_json(error.status, {"error": "claude_link_error"})
            except (OSError, ValueError, KeyError):
                self.send_json(502, {"error": "claude_link_error"})
            return
        try:
            length = int(self.headers.get("Content-Length", "0"))
        except ValueError:
            length = 0
        if not 0 < length <= INPUT_LIMIT:
            self.send_json(413, {"error": "invalid_size"})
            return
        try:
            payload = json.loads(self.rfile.read(length))
            provider, context, messages = (payload[key] for key in ("provider", "context", "messages"))
            if provider not in ("OpenAI", "Claude", "ClaudeConsole") or not isinstance(context, dict) or not isinstance(messages, list):
                raise ValueError()
            if not 1 <= len(messages) <= 12 or not all(
                type(m["user"]) is bool and isinstance(m["text"], str) and 0 < len(m["text"]) <= 18000
                for m in messages
            ) or not messages[-1]["user"]:
                raise ValueError()
        except (ValueError, KeyError, TypeError, RecursionError):
            self.send_json(400, {"error": "invalid_request"})
            return
        if not self.server.slots.acquire(blocking=False):
            self.send_json(429, {"error": "busy"})
            return
        try:
            if provider == "ClaudeConsole":
                if not billing.linked():
                    raise ProviderError(403)
                reply = generate(provider, context, messages, billing.profile)
            else:
                reply = generate(provider, context, messages)
        except ProviderError as error:
            self.send_json(error.status, {"error": "provider_error"})
        except (KeyError, ValueError, TypeError, RecursionError):
            self.send_json(502, {"error": "invalid_response"})
        else:
            self.send_json(200, reply)
        finally:
            self.server.slots.release()


def create_server(address, token):
    server = ThreadingHTTPServer(address, Handler)
    server.access_token = token
    server.billing = ClaudeBilling()
    server.slots = threading.BoundedSemaphore(MAX_IN_FLIGHT)
    return server


if __name__ == "__main__":
    token = os.environ.get("HYBRIDCOACH_GATEWAY_TOKEN", "")
    if len(token) < 24 or not token.isascii():
        raise SystemExit("Configurer HYBRIDCOACH_GATEWAY_TOKEN avec au moins 24 caractères ASCII.")
    with create_server(("127.0.0.1", int(os.getenv("HYBRIDCOACH_GATEWAY_PORT", "8787"))), token) as instance:
        instance.serve_forever()
