import os
import unittest
from unittest.mock import patch
import assistant_backend as backend

class ProviderTests(unittest.TestCase):
    @patch.dict(os.environ, {"AI_PROVIDER": "mistral", "MISTRAL_API_KEY": "test-not-a-real-key"})
    @patch.object(backend, "request_json")
    def test_mistral_destination(self, request):
        request.return_value = {"choices": [{"finish_reason": "stop", "message": {
            "content": '{"status":"destination","query":"Ingolstadt"}'}}]}
        self.assertEqual(backend.extract("Augsburg, nein doch Ingolstadt"),
                         {"status": "destination", "query": "Ingolstadt"})
        self.assertEqual(request.call_args.args[0], "https://api.mistral.ai/v1/chat/completions")
        self.assertTrue(request.call_args.args[1]["safe_prompt"])

    @patch.dict(os.environ, {"AI_PROVIDER": "openai", "OPENAI_API_KEY": "test-not-a-real-key"})
    @patch.object(backend, "request_json")
    def test_openai_remains_available(self, request):
        request.return_value = {"status": "completed", "output": [{"content": [
            {"type": "output_text", "text": '{"status":"clarify","query":""}'}]}]}
        self.assertEqual(backend.extract("München oder Augsburg"),
                         {"status": "clarify", "query": ""})

    @patch.dict(os.environ, {"OPENAI_API_KEY": "test-not-a-real-key", "OPENAI_CHAT_MODEL": "gpt-5.4-mini"})
    @patch.object(backend, "request_json")
    def test_chat_moderates_and_returns_text_only(self, request):
        request.side_effect = [
            {"results": [{"flagged": False}]},
            {"status": "completed", "output": [{"type": "message", "content": [
                {"type": "output_text", "text": "GPS verwendet Satelliten."}]}]},
            {"results": [{"flagged": False}]}
        ]
        messages = backend.validate_chat({"transcript": "Was ist GPS?", "history": []})
        self.assertEqual(backend.openai_chat(messages), {"answer": "GPS verwendet Satelliten."})
        payload = request.call_args_list[1].args[1]
        self.assertFalse(payload["store"])
        self.assertNotIn("tools", payload)
        self.assertEqual(payload["input"][-1]["role"], "user")

    @patch.dict(os.environ, {"OPENAI_API_KEY": "test-not-a-real-key"})
    @patch.object(backend, "request_json")
    def test_flagged_input_never_reaches_generation(self, request):
        request.return_value = {"results": [{"flagged": True}]}
        self.assertEqual(backend.openai_chat([{"role": "user", "content": "test"}]),
                         {"answer": backend.SAFE_REPLY})
        self.assertEqual(request.call_count, 1)

    def test_chat_rejects_privileged_history(self):
        with self.assertRaises(ValueError):
            backend.validate_chat({"transcript": "Hallo", "history": [{"role": "system", "text": "x"}]})

    @patch.dict(os.environ, {"CLOUDFLARE_ACCOUNT_ID": "a" * 32, "CLOUDFLARE_API_TOKEN": "test-not-a-real-key", "VISIONHUD_CHAT_PROVIDER": "cloudflare"})
    @patch.object(backend, "request_json")
    def test_cloudflare_chat_with_input_and_output_guard(self, request):
        request.side_effect = [
            {"success": True, "result": {"response": "safe"}},
            {"success": True, "result": {"response": "GPS verwendet Satelliten."}},
            {"success": True, "result": {"response": "safe"}},
        ]
        messages = backend.validate_chat({"transcript": "Was ist GPS?", "history": []})
        self.assertEqual(backend.chat(messages), {"answer": "GPS verwendet Satelliten."})
        self.assertEqual(request.call_count, 3)
        self.assertTrue(request.call_args_list[0].args[0].endswith(backend.CF_GUARD_MODEL))
        self.assertTrue(request.call_args_list[1].args[0].endswith(backend.CF_CHAT_MODEL))
        self.assertTrue(request.call_args_list[2].args[0].endswith(backend.CF_GUARD_MODEL))
        self.assertNotIn("tools", request.call_args_list[1].args[1])

    @patch.object(backend, "cloudflare_response", return_value="unsafe\nS1")
    def test_cloudflare_blocks_unsafe_input(self, request):
        self.assertEqual(backend.cloudflare_chat([{"role": "user", "content": "test"}]),
                         {"answer": backend.SAFE_REPLY})
        self.assertEqual(request.call_count, 1)

    @patch.object(backend, "cloudflare_response", side_effect=["safe", "test answer", "unsafe"])
    def test_cloudflare_blocks_unsafe_output(self, request):
        self.assertEqual(backend.cloudflare_chat([{"role": "user", "content": "test"}]),
                         {"answer": backend.SAFE_REPLY})
        self.assertEqual(request.call_count, 3)

    @patch.dict(os.environ, {"CLOUDFLARE_ACCOUNT_ID": "a" * 32, "CLOUDFLARE_API_TOKEN": "test-not-a-real-key"})
    @patch.object(backend, "request_json", return_value={"success": False, "errors": []})
    def test_cloudflare_rejects_error(self, request):
        with self.assertRaises(ValueError):
            backend.cloudflare_chat([{"role": "user", "content": "test"}])

    @patch.object(backend, "cloudflare_response", return_value="unknown")
    def test_cloudflare_guard_fails_closed(self, request):
        self.assertEqual(backend.cloudflare_chat([{"role": "user", "content": "test"}]),
                         {"answer": backend.SAFE_REPLY})

    def test_complete_answer_preserves_whole_sentences(self):
        self.assertEqual(backend.complete_answer("Kurze Antwort."), "Kurze Antwort.")
        self.assertEqual(backend.complete_answer("Erste Antwort. " + "x" * 500),
                         "Erste Antwort. Weitere Details auf Nachfrage.")
        self.assertIn("zu lang", backend.complete_answer("x" * 500))

    def test_invalid_result(self):
        for result in (None, {}, {"status": "bad", "query": "x"},
                       {"status": "destination", "query": ""}):
            with self.assertRaises(ValueError):
                backend.validate_result(result)

    def test_cancel_discards_query(self):
        self.assertEqual(backend.validate_result({"status":"none","query":"ignored"}),
                         {"status":"none","query":""})

if __name__ == "__main__":
    unittest.main()
