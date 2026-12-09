import http.client
import json
import os
import tempfile
import threading
import unittest
from pathlib import Path
from unittest.mock import patch
from urllib.parse import parse_qs, urlsplit

import server


class GatewayTest(unittest.TestCase):
    def setUp(self):
        self.instance = server.create_server(("127.0.0.1", 0), "test-token")
        self.thread = threading.Thread(target=self.instance.serve_forever)
        self.thread.start()

    def tearDown(self):
        self.instance.shutdown()
        self.thread.join()
        self.instance.server_close()

    def send(self, path, body=None, token="test-token"):
        connection = http.client.HTTPConnection(*self.instance.server_address)
        try:
            headers = {"Authorization": f"Bearer {token}"}
            if body is None and path.startswith("/claude/billing/callback"):
                connection.request("GET", path)
            else:
                connection.request("POST", path, json.dumps(body) if body else None, headers)
            response = connection.getresponse()
            return response.status, json.loads(response.read())
        finally:
            connection.close()

    def test_api_round_trip(self):
        payload = {"provider": "OpenAI", "context": {"today": "2026-12-02"},
                   "messages": [{"user": True, "text": "Prépare ma semaine."}]}
        with patch.object(server, "generate", return_value={"answer": "Voici la semaine."}) as generate:
            self.assertEqual(self.send("/v1/coach", payload, "wrong")[0], 401)
            self.assertEqual(self.send("/v1/coach", payload), (200, {"answer": "Voici la semaine."}))
            generate.assert_called_once_with("OpenAI", payload["context"], payload["messages"])

    def test_linked_billing_validates_state_and_attributes_to_profile(self):
        billing = self.instance.billing
        with tempfile.TemporaryDirectory() as directory:
            billing.record = Path(directory) / "link.json"
            billing.client = "clid_test"
            billing.profile = "uprof_test"
            billing.redirect = "https://example.test/claude/billing/callback"
            with patch.object(server, "credential_file", return_value="fixture"), patch.object(
                server, "upstream", side_effect=[{"request_uri": "test"}, {"connection_id": "conn_test"}]
            ) as upstream:
                status, result = self.send("/v1/claude/start")
                self.assertEqual(status, 200)
                self.assertEqual(parse_qs(urlsplit(result["approvalUrl"]).query)["client_id"], ["clid_test"])
                state = upstream.call_args.args[2]["state"]
                self.assertEqual(self.send("/claude/billing/callback?state=wrong&code=test")[0], 400)
                callback = f"/claude/billing/callback?state={state}&code=test&iss=https://identity.anthropic.com/users"
                self.assertEqual(self.send(callback)[0], 200)
            self.assertEqual(self.send("/v1/claude/status"), (200, {"linked": True}))
            with patch.dict(os.environ, {"ANTHROPIC_MODEL": "model-fixture"}), patch.object(
                server, "credential_file", return_value="fixture"
            ), patch.object(server, "upstream", return_value={
                "stop_reason": "end_turn", "content": [{"type": "text", "text": '{"answer":"Bonjour"}'}],
            }) as upstream:
                payload = {"provider": "ClaudeConsole", "context": {},
                           "messages": [{"user": True, "text": "Bonjour"}]}
                self.assertEqual(self.send("/v1/coach", payload), (200, {"answer": "Bonjour"}))
                _, headers, body = upstream.call_args.args
                self.assertEqual(headers["anthropic-user-profile-id"], "uprof_test")
                self.assertEqual(body["billing_policy"]["bill_to"], "user_profile")
            self.assertEqual(self.send("/v1/claude/forget"), (200, {"linked": False}))
            self.assertEqual(self.send("/v1/coach", payload)[0], 403)


if __name__ == "__main__":
    unittest.main()
