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
